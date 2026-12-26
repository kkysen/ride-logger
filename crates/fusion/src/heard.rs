//! What the door detector hears in a ride's audio, kept in a file:
//! decompressing, decoding, and listening to it is about half of a replay,
//! and comes out the same until the detector changes. For replaying many rides again and again.

use std::hash::{DefaultHasher, Hash, Hasher};
use std::io::{BufReader, BufWriter, Read, Write};
use std::path::{Path, PathBuf};

use anyhow::Context;

use crate::doors::{ChimeCars, DoorCycle, DoorDetector};
use crate::fusion::AudioSamples;

/// What one read of audio told: the latest chime, if it's new, and the door cycles completed.
#[derive(Clone, Debug, Default, PartialEq)]
pub struct Heard {
    pub chime: Option<(i64, ChimeCars)>,
    pub cycles: Vec<DoorCycle>,
}

impl Heard {
    /// Hears the next read of audio. `last` is the last chime heard before it.
    pub fn new(
        doors: &mut DoorDetector,
        audio: &AudioSamples,
        last: Option<(i64, ChimeCars)>,
    ) -> Self {
        let cycles = doors.on_audio(audio.first_frame, &audio.samples, &audio.timestamps);
        let chime = doors.last_chime().filter(|&c| last != Some(c));
        Self { chime, cycles }
    }
}

/// The file in `dir` for a session's audio (`path`) with these stretches cut out: another for another detector.
pub fn cache_path(dir: &Path, path: &Path, cuts: &[(i64, i64)]) -> anyhow::Result<PathBuf> {
    let mut h = DefaultHasher::new();
    include_str!("doors.rs").hash(&mut h);
    include_str!("heard.rs").hash(&mut h);
    path.hash(&mut h);
    path.metadata()?.len().hash(&mut h);
    cuts.hash(&mut h);
    Ok(dir.join(format!("{:016x}.heard", h.finish())))
}

/// Hears all of `reads` (when each arrived, its rate, and its samples) and keeps it at `path`.
/// It's only there once it's whole, so one being written is never read.
pub fn write(
    path: &Path,
    reads: impl Iterator<Item = anyhow::Result<(i64, u32, AudioSamples)>>,
) -> anyhow::Result<()> {
    std::fs::create_dir_all(path.parent().context("no folder")?)?;
    let partial = path.with_extension(format!("{}.partial", std::process::id()));
    let mut out = BufWriter::new(std::fs::File::create(&partial)?);
    let mut doors: Option<DoorDetector> = None;
    let mut last = None;
    for read in reads {
        let (t, rate, audio) = read?;
        let doors = doors.get_or_insert_with(|| DoorDetector::new(rate));
        let heard = Heard::new(doors, &audio, last);
        last = heard.chime.or(last);
        out.write_all(&t.to_le_bytes())?;
        let chime = match heard.chime {
            None => 0,
            Some((_, ChimeCars::Ntt)) => 1,
            Some((_, ChimeCars::R62)) => 2,
        };
        out.write_all(&[chime, u8::try_from(heard.cycles.len())?])?;
        if let Some((t, _)) = heard.chime {
            out.write_all(&t.to_le_bytes())?;
        }
        for c in heard.cycles {
            out.write_all(&c.open_ns.to_le_bytes())?;
            out.write_all(&c.close_ns.to_le_bytes())?;
        }
    }
    out.into_inner()?.sync_all()?;
    std::fs::rename(&partial, path)?;
    Ok(())
}

/// What [`write`] kept: when each read arrived, and what it told.
pub fn read(path: &Path) -> anyhow::Result<Vec<(i64, Heard)>> {
    let mut bytes = Vec::new();
    BufReader::new(std::fs::File::open(path)?).read_to_end(&mut bytes)?;
    let mut rest = bytes.as_slice();
    let mut out = Vec::new();
    while !rest.is_empty() {
        let t = i64::from_le_bytes(take(&mut rest)?);
        let [chime, cycles] = take(&mut rest)?;
        let cars = match chime {
            0 => None,
            1 => Some(ChimeCars::Ntt),
            2 => Some(ChimeCars::R62),
            _ => anyhow::bail!("{}: no such chime: {chime}", path.display()),
        };
        let mut heard = Heard::default();
        if let Some(cars) = cars {
            heard.chime = Some((i64::from_le_bytes(take(&mut rest)?), cars));
        }
        for _ in 0..cycles {
            heard.cycles.push(DoorCycle {
                open_ns: i64::from_le_bytes(take(&mut rest)?),
                close_ns: i64::from_le_bytes(take(&mut rest)?),
            });
        }
        out.push((t, heard));
    }
    Ok(out)
}

fn take<const N: usize>(rest: &mut &[u8]) -> anyhow::Result<[u8; N]> {
    let (first, after) = rest.split_first_chunk().context("cut short")?;
    *rest = after;
    Ok(*first)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn whats_heard_is_read_back() {
        let dir = std::env::temp_dir().join(format!("heard-{}", std::process::id()));
        let path = dir.join("a.heard");
        // Silence tells nothing, but each read's time is kept.
        let reads = (0..5).map(|i| {
            let audio = AudioSamples {
                first_frame: i * 1600,
                samples: vec![0; 1600],
                timestamps: vec![(i * 1600, i * 100_000_000)],
            };
            Ok((i * 100_000_000, 16_000, audio))
        });
        write(&path, reads).unwrap();
        let heard = read(&path).unwrap();
        assert_eq!(heard.len(), 5);
        assert_eq!(heard[3], (300_000_000, Heard::default()));
        let mut bytes = std::fs::read(&path).unwrap();
        bytes[8] = 2;
        bytes[9] = 1;
        for (i, t) in [7_i64, 8, 9].into_iter().enumerate() {
            let at = 10 + 8 * i;
            bytes.splice(at..at, t.to_le_bytes());
        }
        std::fs::write(&path, &bytes).unwrap();
        let first = &read(&path).unwrap()[0].1;
        assert_eq!(first.chime, Some((7, ChimeCars::R62)));
        let cycle = DoorCycle {
            open_ns: 8,
            close_ns: 9,
        };
        assert_eq!(first.cycles, [cycle]);
        std::fs::write(&path, &bytes[..bytes.len() - 1]).unwrap();
        assert!(read(&path).is_err());
        std::fs::remove_file(&path).unwrap();
        std::fs::remove_dir(&dir).unwrap();
    }
}
