//! Downloaded broadcast orbits for a session: which files to fetch, where they go, and reading them back.
//! The app (live) and `just orbits` (offline) both follow [`fetch_plan`] and only do the HTTP requests,
//! and the app's fusion and `ride gnss`/`ride map` read the same files with [`read_session_orbits`].

use std::io::Read;
use std::path::{Path, PathBuf};

use crate::ephemeris::Ephemeris;
use crate::rinex::read_nav;

/// Where a session keeps downloaded orbits, relative to its directory.
pub const SESSION_ORBITS_DIR: &str = "orbits";
const BKG_BRDC: &str = "https://igs.bkg.bund.de/root_ftp/IGS/BRDC";
const DAY_MS: i64 = 86_400_000;
/// How far back from now the live fusion needs orbits: broadcast ephemerides are good for up to 4 hours.
pub const LIVE_LOOKBACK_MS: i64 = 4 * 3_600_000;

/// How often the app follows [`fetch_plan`] again while recording: BKG updates `BRDC00WRD` every 15 minutes.
pub const LIVE_REFRESH_MS: i64 = 15 * 60_000;

/// One file to try: download `url` to a temporary file, then [`keep_download`] it as `path`.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct OrbitFile {
    pub url: String,
    pub path: PathBuf,
}

/// For each UTC day overlapping `start_ms..=end_ms` (Unix ms), the files to try in order, stopping at the first
/// that downloads: the day's complete merged file (`BRDM00DLR`, published the day after), else BKG's file
/// updated every 15 minutes (`BRDC00WRD`), which is fetched again each time, since it only grows.
/// Days whose complete file is already there are left out.
pub fn fetch_plan(session_dir: &Path, start_ms: i64, end_ms: i64) -> Vec<Vec<OrbitFile>> {
    let dir = session_dir.join(SESSION_ORBITS_DIR);
    (start_ms.div_euclid(DAY_MS)..=end_ms.div_euclid(DAY_MS))
        .filter_map(|day| {
            let (year, doy) = year_and_day(day);
            let file = |name: &str| OrbitFile {
                url: format!("{BKG_BRDC}/{year}/{doy:03}/{name}"),
                path: dir.join(name),
            };
            let complete = file(&format!("BRDM00DLR_S_{year}{doy:03}0000_01D_MN.rnx.gz"));
            if complete.path.exists() {
                return None;
            }
            Some(vec![
                complete,
                file(&format!("BRDC00WRD_S_{year}{doy:03}0000_01D_MN.rnx.gz")),
            ])
        })
        .collect()
}

/// Moves a finished download from `part` to `path` if it reads whole, else leaves both as they are:
/// a connection or server can cut a file short without an error,
/// and it mustn't replace the good one from the last refresh.
pub fn keep_download(part: &Path, path: &Path) -> std::io::Result<()> {
    let bytes = std::fs::read(part)?;
    let gzipped = path.extension().is_some_and(|e| e == "gz");
    if gzipped && !bytes.starts_with(&GZIP_MAGIC) {
        // Such as a Wi-Fi login page in its place.
        return Err(std::io::Error::other(format!(
            "{}: not a gzip file",
            part.display()
        )));
    }
    parse_orbits(bytes).map_err(|e| in_file(part, &e))?;
    std::fs::rename(part, path)
}

/// What a session's downloaded orbits hold.
#[derive(Default)]
pub struct SessionOrbits {
    pub ephemerides: Vec<Ephemeris>,
    /// Why each file that couldn't be read was left out, with its path.
    pub problems: Vec<String>,
}

/// Every ephemeris in a session's [`SESSION_ORBITS_DIR`] (`*.rnx` and `*.rnx.gz`), if it has one.
/// A file that can't be read is left out and reported in [`SessionOrbits::problems`]; the rest still count.
pub fn read_session_orbits(session_dir: &Path) -> std::io::Result<SessionOrbits> {
    let dir = session_dir.join(SESSION_ORBITS_DIR);
    let mut out = SessionOrbits::default();
    if !dir.is_dir() {
        return Ok(out);
    }
    let mut paths: Vec<_> = std::fs::read_dir(&dir)?
        .filter_map(|e| Some(e.ok()?.path()))
        .filter(|p| is_orbit_file(p))
        .collect();
    paths.sort();
    for p in paths {
        match read_orbit_file(&p) {
            Ok(ephemerides) => out.ephemerides.extend(ephemerides),
            Err(e) => out.problems.push(e.to_string()),
        }
    }
    Ok(out)
}

fn is_orbit_file(p: &Path) -> bool {
    let name = p.file_name().and_then(|n| n.to_str()).unwrap_or("");
    name.ends_with(".rnx") || name.ends_with(".rnx.gz")
}

/// The ephemerides in one RINEX navigation file, gzipped (as downloaded) or not.
pub fn read_orbit_file(path: &Path) -> std::io::Result<Vec<Ephemeris>> {
    std::fs::read(path)
        .and_then(parse_orbits)
        .map_err(|e| in_file(path, &e))
}

const GZIP_MAGIC: [u8; 2] = [0x1f, 0x8b];

fn in_file(path: &Path, e: &std::io::Error) -> std::io::Error {
    std::io::Error::new(e.kind(), format!("{}: {e}", path.display()))
}

fn parse_orbits(bytes: Vec<u8>) -> std::io::Result<Vec<Ephemeris>> {
    let text = if bytes.starts_with(&GZIP_MAGIC) {
        let mut s = String::new();
        flate2::read::MultiGzDecoder::new(&bytes[..]).read_to_string(&mut s)?;
        s
    } else {
        String::from_utf8(bytes).map_err(std::io::Error::other)?
    };
    Ok(read_nav(&text))
}

/// Days since 1970-01-01 as a year and day of the year (1 to 366).
pub fn year_and_day(days: i64) -> (i64, i64) {
    let mut year = 1970;
    let mut d = days;
    loop {
        let len = if (year % 4 == 0 && year % 100 != 0) || year % 400 == 0 {
            366
        } else {
            365
        };
        if d < len {
            return (year, d + 1);
        }
        d -= len;
        year += 1;
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn days_of_year() {
        assert_eq!(year_and_day(0), (1970, 1));
        // 2021-04-08, and the last day of leap year 2024.
        assert_eq!(year_and_day(18_725), (2021, 98));
        assert_eq!(year_and_day(20_088), (2024, 366));
    }

    #[test]
    fn plan_covers_each_day_and_skips_complete_ones() {
        let dir = tempfile::tempdir().unwrap();
        // 2021-04-08 23:00 to 2021-04-09 01:00 UTC.
        let start = 18_725 * DAY_MS + 23 * 3_600_000;
        let plan = fetch_plan(dir.path(), start, start + 2 * 3_600_000);
        assert_eq!(plan.len(), 2);
        assert_eq!(
            plan[0][0].url,
            "https://igs.bkg.bund.de/root_ftp/IGS/BRDC/2021/098/BRDM00DLR_S_20210980000_01D_MN.rnx.gz"
        );
        assert!(
            plan[0][1]
                .url
                .ends_with("/2021/098/BRDC00WRD_S_20210980000_01D_MN.rnx.gz")
        );
        assert!(plan[1][0].url.contains("/2021/099/"));
        std::fs::create_dir_all(plan[0][0].path.parent().unwrap()).unwrap();
        std::fs::write(&plan[0][0].path, b"").unwrap();
        let plan = fetch_plan(dir.path(), start, start + 2 * 3_600_000);
        assert_eq!(plan.len(), 1);
        assert!(plan[0][0].url.contains("/2021/099/"));
    }

    #[test]
    fn reads_gzipped_and_plain_files() {
        use std::io::Write;
        let text = include_str!("../tests/data/brdc1820.10n");
        let dir = tempfile::tempdir().unwrap();
        let orbits = dir.path().join(SESSION_ORBITS_DIR);
        std::fs::create_dir_all(&orbits).unwrap();
        std::fs::write(orbits.join("a.rnx"), text).unwrap();
        let mut gz = flate2::write::GzEncoder::new(Vec::new(), flate2::Compression::default());
        gz.write_all(text.as_bytes()).unwrap();
        let gz = gz.finish().unwrap();
        std::fs::write(orbits.join("b.rnx.gz"), &gz).unwrap();
        std::fs::write(orbits.join("b.rnx.gz.part"), b"partial download").unwrap();
        let n = read_nav(text).len();
        let read = read_session_orbits(dir.path()).unwrap();
        assert_eq!(read.ephemerides.len(), 2 * n);
        assert!(read.problems.is_empty());

        // One cut short is reported and left out; the others still count.
        std::fs::write(orbits.join("a-cut.rnx.gz"), &gz[..gz.len() / 2]).unwrap();
        let read = read_session_orbits(dir.path()).unwrap();
        assert_eq!(read.ephemerides.len(), 2 * n);
        assert_eq!(read.problems.len(), 1);
        assert!(read.problems[0].contains("a-cut.rnx.gz"));
    }

    #[test]
    fn keeps_only_whole_downloads() {
        use std::io::Write;
        let text = include_str!("../tests/data/brdc1820.10n");
        let dir = tempfile::tempdir().unwrap();
        let (part, to) = (
            dir.path().join("a.rnx.gz.part"),
            dir.path().join("a.rnx.gz"),
        );
        let mut gz = flate2::write::GzEncoder::new(Vec::new(), flate2::Compression::default());
        gz.write_all(text.as_bytes()).unwrap();
        let gz = gz.finish().unwrap();
        std::fs::write(&part, &gz).unwrap();
        keep_download(&part, &to).unwrap();
        assert!(!part.exists());
        assert_eq!(std::fs::read(&to).unwrap(), gz);
        // A bad one leaves the last good one: cut short (even in the checksum at the end), empty, or a web page.
        for bad in [&gz[..gz.len() / 2], &gz[..gz.len() - 1], b"", b"<html>"] {
            std::fs::write(&part, bad).unwrap();
            assert!(keep_download(&part, &to).is_err());
            assert_eq!(std::fs::read(&to).unwrap(), gz);
        }
    }
}
