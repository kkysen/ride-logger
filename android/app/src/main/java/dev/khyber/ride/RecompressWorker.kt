package dev.khyber.ride

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uniffi.ride_ffi.recompressSession
import uniffi.ride_ffi.sessionNeedsRecompression

/**
 * Recompresses finished sessions with the Rust recompressor (`crates/session/src/recompress.rs`),
 * then hands off to [UploadWorker].
 * Any failure keeps the original files; a session left unmarked is retried next time and not uploaded until then.
 *
 * Runs in the foreground, since Android stops a background job after about 10 minutes and a ride cut off starts over.
 * Where Android refuses that (started without the app open), it does what it can in the background.
 * It stops between rides when recording starts, whose end queues it again.
 */
class RecompressWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            val current = RecorderService.state.value.sessionId
            val sessions = RecorderService.sessionsDir().listFiles().orEmpty()
                .filter { it.isDirectory && it.name != current && sessionNeedsRecompression(it.path) }
                .sortedBy { it.name }
            for ((i, session) in sessions.withIndex()) {
                if (isStopped || RecorderService.state.value.recording) break
                showProgress(i + 1, sessions.size)
                try {
                    for (r in recompressSession(session.path)) Log.i(TAG, "${session.name}/${r.fileName}: ${r.summary}")
                } catch (e: Throwable) {
                    Log.e(TAG, "recompressing ${session.name} failed; originals kept", e)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // E.g. the Rust library failed to load: nothing was touched.
            Log.e(TAG, "recompression unavailable; originals kept", e)
        }
        Result.success()
    }

    /** Moves the work to the foreground, or updates its notification. */
    private suspend fun showProgress(n: Int, total: Int) {
        try {
            setForeground(foregroundInfo(n, total))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "not allowed in the foreground; going on in the background", e)
        }
    }

    private fun foregroundInfo(n: Int, total: Int): ForegroundInfo {
        applicationContext.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL_ID, "Saving space", NotificationManager.IMPORTANCE_LOW))
        val notification = Notification.Builder(applicationContext, CHANNEL_ID)
            .setContentTitle("Compressing rides")
            .setContentText("Compressing ride $n of $total")
            .setSmallIcon(R.drawable.ic_notification)
            .setOngoing(true)
            .build()
        return ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
    }

    companion object {
        private const val TAG = "RecompressWorker"
        private const val CHANNEL_ID = "recompressing"
        private const val NOTIFICATION_ID = 4

        /** Recompression, then upload, as one chain, so a session is never uploaded and then replaced. */
        fun enqueueThenUpload(context: Context) {
            val recompress = OneTimeWorkRequestBuilder<RecompressWorker>()
                .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                .build()
            WorkManager.getInstance(context)
                .beginUniqueWork("recompress", ExistingWorkPolicy.APPEND_OR_REPLACE, recompress)
                .then(UploadWorker.request())
                .enqueue()
        }
    }
}
