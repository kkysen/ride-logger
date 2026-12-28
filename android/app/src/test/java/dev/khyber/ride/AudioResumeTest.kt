package dev.khyber.ride

import org.junit.Assert.assertEquals
import org.junit.Test

class AudioResumeTest {
    @Test
    fun theStreamStartsAtZero() {
        assertEquals(0L, resumedFrame(0, null, 5_000_000_000L, 48_000))
    }

    @Test
    fun framesCountTheTimeAudioWasOff() {
        // Frame 48,000 was at 10 s; audio came back at 70 s.
        assertEquals(48_000L * 61, resumedFrame(52_800, 48_000L to 10_000_000_000L, 70_000_000_000L, 48_000))
    }

    @Test
    fun neverReusesAFrame() {
        assertEquals(52_800L, resumedFrame(52_800, 48_000L to 10_000_000_000L, 10_050_000_000L, 48_000))
    }
}
