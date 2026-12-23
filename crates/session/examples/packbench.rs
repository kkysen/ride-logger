//! Packs a sample of every session's audio chunks (`EVERY=15`) with `audio_codec`, checks that each comes back exactly,
//! and compares its size with the chunk's FLAC. Reads only.
use ride_session::audio_codec::{Encoder, decode};
use ride_session::{AudioChunk, Pcm, audio_pack};
use std::time::{Duration, Instant};

fn main() -> anyhow::Result<()> {
    let every: usize = std::env::var("EVERY").map_or(15, |e| e.parse().unwrap());
    let (mut all_flac, mut all_packed, mut bad) = (0, 0, 0);
    for dir in std::env::args().skip(1) {
        let Ok(s) = ride_session::read::Session::open(&dir) else {
            continue;
        };
        let Some(a) = s
            .info
            .streams
            .iter()
            .find(|s| s.name == "audio")
            .and_then(|s| s.audio.as_ref())
        else {
            continue;
        };
        let (channels, rate) = (a.channels as usize, a.sample_rate_hz);
        if !s.stream_path("audio").exists() {
            continue;
        }
        let (mut flac, mut packed, mut n, mut kept, mut samples) = (0, 0, 0, 0, 0);
        let (mut encoding, mut decoding) = (Duration::ZERO, Duration::ZERO);
        let mut bits = 0;
        for chunk in s.stream_chunks::<AudioChunk>("audio")?.step_by(every) {
            let Ok(mut c) = chunk else { break };
            let was = c.flac.len();
            if !audio_pack::restore(&mut c) {
                continue;
            }
            n += 1;
            let x: Option<Vec<i32>> = match c.pcm() {
                Pcm::S16(b) => {
                    bits = 16;
                    Some(
                        b.as_chunks::<2>()
                            .0
                            .iter()
                            .map(|&b| i32::from(i16::from_le_bytes(b)))
                            .collect(),
                    )
                }
                Pcm::F32(b) => {
                    bits = 24;
                    b.as_chunks::<4>()
                        .0
                        .iter()
                        .map(|&b| {
                            let k = f32::from_le_bytes(b) * 8_388_608.0;
                            (k.fract() == 0.0 && (-8_388_608.0..8_388_608.0).contains(&k))
                                .then_some(k as i32)
                        })
                        .collect()
                }
            };
            let start = Instant::now();
            let p = x
                .as_ref()
                .and_then(|x| Encoder::default().encode(x, channels, bits, c.first_frame));
            encoding += start.elapsed();
            let (Some(x), Some(p)) = (x, p) else {
                kept += 1;
                continue;
            };
            let start = Instant::now();
            let back = decode(&p);
            decoding += start.elapsed();
            if back.is_none_or(|b| b.samples != x) {
                bad += 1;
                println!("BAD {dir} chunk at {}", c.first_frame);
            }
            samples += x.len();
            if was > 0 {
                flac += was;
                packed += p.len();
            }
        }
        all_flac += flac;
        all_packed += packed;
        let secs = samples as f64 / channels as f64 / f64::from(rate);
        println!(
            "{} {bits} bit {channels} ch {rate} Hz: {n} chunks, {kept} not packed, {flac} -> {packed} ({:.3}), encode {:.0}x, decode {:.0}x",
            s.dir.file_name().unwrap().to_string_lossy(),
            packed as f64 / flac.max(1) as f64,
            secs / encoding.as_secs_f64(),
            secs / decoding.as_secs_f64(),
        );
    }
    println!(
        "all: {all_flac} -> {all_packed} ({:.4}), {bad} bad",
        all_packed as f64 / all_flac.max(1) as f64
    );
    Ok(())
}
