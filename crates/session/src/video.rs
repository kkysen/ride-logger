//! The video clips filmed during a ride: the `camera` stream's records joined to the clips' files,
//! with each frame's time on the session's clock.
//! See `VideoClipStart` in `proto/ride/v1/session.proto`.

use std::collections::BTreeMap;
use std::io;

use anyhow::Context;
use sha2::{Digest, Sha256};

use crate::proto::record::Payload;
use crate::proto::{ClockReading, FrameCapture, RecordChunk, VideoClipEnd, VideoClipStart};
use crate::read::Session;

/// The stream's name.
pub const STREAM: &str = "camera";

/// `CameraMetadata.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME`.
const TIMESTAMP_SOURCE_REALTIME: i32 = 1;

#[derive(Clone, Debug, PartialEq)]
pub struct Clip {
    pub start: VideoClipStart,
    /// The frames that are whole in the file, in the order encoded.
    pub frames: Vec<Frame>,
    /// Frames recorded but not whole in the file, as after the phone lost power.
    pub missing_frames: usize,
    pub file_bytes: u64,
    /// None if the app or the phone stopped during the clip.
    pub end: Option<VideoClipEnd>,
}

#[derive(Clone, Debug, PartialEq)]
pub struct Frame {
    /// When the first row started its exposure, on `elapsedRealtimeNanos` like every other stream.
    /// Without a `capture`, it's only to the microsecond.
    pub elapsed_realtime_ns: i64,
    /// The frame's bytes in the clip's file.
    pub offset: u64,
    pub size: u32,
    pub key_frame: bool,
    /// None if Android didn't deliver the frame's capture result.
    pub capture: Option<FrameCapture>,
}

#[derive(Default)]
struct Parts {
    start: Option<VideoClipStart>,
    frames: Vec<crate::proto::VideoFrame>,
    captures: BTreeMap<i64, FrameCapture>,
    clocks: Vec<ClockReading>,
    end: Option<VideoClipEnd>,
}

/// Every clip, in order. A session without any has no `camera` stream.
pub fn clips(session: &Session) -> anyhow::Result<Vec<Clip>> {
    if !session.stream_path(STREAM).exists() {
        return Ok(Vec::new());
    }
    let mut parts = BTreeMap::<i32, Parts>::new();
    let chunks: Vec<RecordChunk> = session.read_records(STREAM)?.chunks;
    for record in chunks.into_iter().flat_map(|c| c.records) {
        match record.payload {
            Some(Payload::VideoClipStart(s)) => {
                let clip = parts.entry(s.clip).or_default();
                clip.start = Some(s);
            }
            Some(Payload::VideoFrames(f)) => {
                let clip = parts.entry(f.clip).or_default();
                clip.frames.extend(f.frames);
                clip.captures.extend(
                    f.captures
                        .into_iter()
                        .map(|c| (c.sensor_timestamp_ns / 1000, c)),
                );
                clip.clocks.extend(f.clocks);
            }
            Some(Payload::VideoClipEnd(e)) => {
                let clip = parts.entry(e.clip).or_default();
                clip.end = Some(e);
            }
            _ => {}
        }
    }
    parts
        .into_values()
        .filter_map(|p| Some((p.start.clone()?, p)))
        .map(|(start, p)| join(session, start, p))
        .collect()
}

fn join(session: &Session, start: VideoClipStart, mut parts: Parts) -> anyhow::Result<Clip> {
    let path = session.dir.join(&start.file);
    let file_bytes = match std::fs::metadata(&path) {
        Ok(m) => m.len(),
        Err(e) if e.kind() == io::ErrorKind::NotFound => 0,
        Err(e) => return Err(e).with_context(|| format!("reading {}", path.display())),
    };
    let recorded = parts.frames.len();
    let mut frames = Vec::with_capacity(recorded);
    for f in parts.frames {
        let (offset, size) = (u64::try_from(f.offset)?, u32::try_from(f.size)?);
        if offset + u64::from(size) > file_bytes {
            continue;
        }
        let capture = parts.captures.remove(&f.presentation_time_us);
        let sensor_ns = capture
            .as_ref()
            .map_or(f.presentation_time_us * 1000, |c| c.sensor_timestamp_ns);
        let elapsed_realtime_ns = if start.timestamp_source == TIMESTAMP_SOURCE_REALTIME {
            sensor_ns
        } else {
            monotonic_to_elapsed(sensor_ns, &parts.clocks).with_context(|| {
                format!("{}: no clock readings to time its frames by", start.file)
            })?
        };
        frames.push(Frame {
            elapsed_realtime_ns,
            offset,
            size,
            key_frame: f.key_frame,
            capture,
        });
    }
    Ok(Clip {
        missing_frames: recorded - frames.len(),
        frames,
        file_bytes,
        end: parts.end,
        start,
    })
}

/// A `System.nanoTime()` time on `elapsedRealtimeNanos`, by the reading nearest it; `clocks` are in time order.
/// The two differ by a constant except across deep sleep, which the recording's wake lock prevents.
fn monotonic_to_elapsed(monotonic_ns: i64, clocks: &[ClockReading]) -> Option<i64> {
    let after = clocks.partition_point(|c| c.monotonic_ns < monotonic_ns);
    let nearest = clocks[after.saturating_sub(1)..clocks.len().min(after + 1)]
        .iter()
        .min_by_key(|c| (c.monotonic_ns - monotonic_ns).abs())?;
    Some(monotonic_ns + nearest.elapsed_realtime_ns - nearest.monotonic_ns)
}

impl Clip {
    /// Whether the file is still what the app wrote; None if the clip was cut off, so there's nothing to check by.
    /// Reads the whole file.
    pub fn matches_recorded_hash(&self, session: &Session) -> anyhow::Result<Option<bool>> {
        let Some(end) = self.end.as_ref().filter(|e| !e.sha256.is_empty()) else {
            return Ok(None);
        };
        if u64::try_from(end.bytes).ok() != Some(self.file_bytes) {
            return Ok(Some(false));
        }
        let path = session.dir.join(&self.start.file);
        let mut file =
            std::fs::File::open(&path).with_context(|| format!("reading {}", path.display()))?;
        let mut hash = Sha256::new();
        let mut buffer = vec![0; 1 << 16];
        loop {
            match io::Read::read(&mut file, &mut buffer)? {
                0 => break,
                n => hash.update(&buffer[..n]),
            }
        }
        Ok(Some(hash.finalize().as_slice() == end.sha256))
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::proto::{
        Record, SessionInfo, StreamInfo, StreamKind, VideoFrame, VideoFrames, video_clip_end,
    };
    use crate::write::{StreamWriter, write_session_info};

    const VIDEO: &[u8] = b"PSfirstsecond";

    fn record(payload: Payload) -> Record {
        Record {
            payload: Some(payload),
            ..Default::default()
        }
    }

    fn session(source: i32, clocks: Vec<ClockReading>, file: &[u8]) -> tempfile::TempDir {
        let dir = tempfile::tempdir().unwrap();
        let info = SessionInfo {
            format_version: crate::FORMAT_VERSION,
            streams: vec![StreamInfo {
                name: STREAM.into(),
                kind: StreamKind::Records.into(),
                ..Default::default()
            }],
            ..Default::default()
        };
        write_session_info(dir.path(), &info).unwrap();
        std::fs::write(dir.path().join("clip-1.h265"), file).unwrap();
        let mut writer = StreamWriter::create(dir.path(), STREAM).unwrap();
        let frame = |presentation_time_us, offset, size| VideoFrame {
            presentation_time_us,
            offset,
            size,
            key_frame: offset == 2,
        };
        let capture = |sensor_timestamp_ns| FrameCapture {
            sensor_timestamp_ns,
            exposure_time_ns: Some(2_000_000),
            iso: Some(3200),
            ..Default::default()
        };
        writer
            .append(&RecordChunk {
                records: vec![
                    record(Payload::VideoClipStart(VideoClipStart {
                        clip: 1,
                        file: "clip-1.h265".into(),
                        timestamp_source: source,
                        ..Default::default()
                    })),
                    // The capture of the second frame comes before the frame does, and one has no frame.
                    record(Payload::VideoFrames(VideoFrames {
                        clip: 1,
                        frames: vec![frame(1_000, 2, 5)],
                        captures: vec![capture(1_000_123), capture(5_000_000), capture(9_000_456)],
                        clocks,
                    })),
                    record(Payload::VideoFrames(VideoFrames {
                        clip: 1,
                        frames: vec![frame(9_000, 7, 6)],
                        ..Default::default()
                    })),
                    record(Payload::VideoClipEnd(VideoClipEnd {
                        clip: 1,
                        reason: video_clip_end::Reason::Stopped.into(),
                        bytes: VIDEO.len() as i64,
                        sha256: Sha256::digest(VIDEO).to_vec(),
                    })),
                ],
                ..Default::default()
            })
            .unwrap();
        dir
    }

    fn times(clip: &Clip) -> Vec<i64> {
        clip.frames.iter().map(|f| f.elapsed_realtime_ns).collect()
    }

    #[test]
    fn frames_get_their_captures_and_exact_times() {
        let dir = session(TIMESTAMP_SOURCE_REALTIME, vec![], VIDEO);
        let session = Session::open(dir.path()).unwrap();
        let clips = clips(&session).unwrap();
        assert_eq!(clips.len(), 1);
        assert_eq!(times(&clips[0]), [1_000_123, 9_000_456]);
        assert!(clips[0].frames.iter().all(|f| f.capture.is_some()));
        assert_eq!(
            clips[0].matches_recorded_hash(&session).unwrap(),
            Some(true)
        );
    }

    #[test]
    fn another_clock_is_converted_by_the_nearest_reading() {
        let reading = |monotonic_ns, ahead| ClockReading {
            monotonic_ns,
            elapsed_realtime_ns: monotonic_ns + ahead,
        };
        let clocks = vec![reading(900_000, 50), reading(8_900_000, 70)];
        let dir = session(0, clocks, VIDEO);
        let clips = clips(&Session::open(dir.path()).unwrap()).unwrap();
        assert_eq!(times(&clips[0]), [1_000_173, 9_000_526]);
        // A time on another clock can't pass for one on the session's.
        let dir = session(0, vec![], VIDEO);
        assert!(super::clips(&Session::open(dir.path()).unwrap()).is_err());
    }

    #[test]
    fn a_cut_off_file_keeps_its_whole_frames() {
        let dir = session(TIMESTAMP_SOURCE_REALTIME, vec![], &VIDEO[..10]);
        let session = Session::open(dir.path()).unwrap();
        let clips = clips(&session).unwrap();
        assert_eq!(times(&clips[0]), [1_000_123]);
        assert_eq!(clips[0].missing_frames, 1);
        assert_eq!(
            clips[0].matches_recorded_hash(&session).unwrap(),
            Some(false)
        );
    }

    #[test]
    fn recompression_leaves_the_video_as_it_is() {
        let dir = session(TIMESTAMP_SOURCE_REALTIME, vec![], VIDEO);
        let before = clips(&Session::open(dir.path()).unwrap()).unwrap();
        crate::recompress::recompress_session(dir.path(), 3).unwrap();
        assert!(!crate::recompress::needs_recompression(dir.path()));
        assert_eq!(
            std::fs::read(dir.path().join("clip-1.h265")).unwrap(),
            VIDEO
        );
        assert_eq!(clips(&Session::open(dir.path()).unwrap()).unwrap(), before);
    }
}
