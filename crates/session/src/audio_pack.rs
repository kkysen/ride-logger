//! Packing of audio chunks: post-ride recompression moves each chunk's PCM into [`crate::audio_codec`]'s format,
//! and readers move it back. Sessions recompressed before that have FLAC, which readers still take.
//!
//! A chunk is converted only if converting it back gives the original message byte for byte,
//! so a chunk that can't be (an odd byte count, a field the round trip would drop,
//! a float that isn't exactly a 24-bit sample) stays as PCM, under the stream's zstd.

use prost::Message;

use crate::audio_codec::{self, Encoder};
use crate::{AudioChunk, Pcm};

/// The scale of 24-bit samples given as float: Android gives a 24-bit input's sample k as k / 2^23.
const F32_SCALE: f32 = 8_388_608.0;

/// The 24-bit integer a float sample is exactly, if it is one: k / 2^23 for k in [-2^23, 2^23),
/// and not negative zero, which the integer can't tell from zero.
fn f32_as_i24(v: f32) -> Option<i32> {
    let k = v * F32_SCALE;
    (k.fract() == 0.0
        && (-F32_SCALE..F32_SCALE).contains(&k)
        && !(v == 0.0 && v.is_sign_negative()))
    .then_some(k as i32)
}

/// The chunk's samples and their bits: 16-bit PCM as it is, float as 24-bit if every sample is exactly
/// a 24-bit integer.
fn samples(pcm: Pcm<'_>) -> Option<(Vec<i32>, u8)> {
    if !pcm.bytes().len().is_multiple_of(pcm.bytes_per_sample()) {
        return None;
    }
    Some(match pcm {
        Pcm::S16(b) => (
            b.as_chunks::<2>()
                .0
                .iter()
                .map(|&b| i32::from(i16::from_le_bytes(b)))
                .collect(),
            16,
        ),
        Pcm::F32(b) => (
            b.as_chunks::<4>()
                .0
                .iter()
                .map(|&b| f32_as_i24(f32::from_le_bytes(b)))
                .collect::<Option<_>>()?,
            24,
        ),
    })
}

/// The PCM of samples of `bits` bits: 16-bit little-endian (`false`), or of 24, 32-bit little-endian float (`true`).
fn pcm_of(samples: impl Iterator<Item = Option<i32>>, bits: u32) -> Option<(Vec<u8>, bool)> {
    let float = match bits {
        16 => false,
        24 => true,
        _ => return None,
    };
    let mut pcm = Vec::with_capacity(samples.size_hint().0 * 4);
    for s in samples {
        let s = s?;
        if float {
            pcm.extend_from_slice(&(s as f32 / F32_SCALE).to_le_bytes());
        } else {
            pcm.extend_from_slice(&i16::try_from(s).ok()?.to_le_bytes());
        }
    }
    Some((pcm, float))
}

/// The PCM a FLAC stream decodes to.
fn decode_flac(flac: &[u8]) -> Option<(Vec<u8>, bool)> {
    let mut reader = claxon::FlacReader::new(std::io::Cursor::new(flac)).ok()?;
    let bits = reader.streaminfo().bits_per_sample;
    pcm_of(reader.samples().map(Result::ok), bits)
}

/// The PCM a packed chunk decodes to.
fn decode_packed(packed: &[u8]) -> Option<(Vec<u8>, bool)> {
    let decoded = audio_codec::decode(packed)?;
    pcm_of(
        decoded.samples.into_iter().map(Some),
        u32::from(decoded.bits),
    )
}

/// Packs a stream's chunks, in order: each follows on from the last one's gain.
#[derive(Default)]
pub struct Packer {
    encoder: Encoder,
}

impl Packer {
    /// The encoded chunk with its PCM (or FLAC) packed, or `None` to keep it as it is: `pcm`, the chunk as recorded,
    /// is what it must give back.
    pub fn pack(&mut self, pcm: &[u8], channels: usize) -> Option<Vec<u8>> {
        let mut chunk = AudioChunk::decode(pcm).ok()?;
        if !chunk.pcm_s16le.is_empty() && !chunk.pcm_f32le.is_empty() {
            return None;
        }
        let (samples, bits) = samples(chunk.pcm())?;
        chunk.packed = self
            .encoder
            .encode(&samples, channels, bits, chunk.first_frame)?;
        chunk.pcm_s16le.clear();
        chunk.pcm_f32le.clear();
        let packed = chunk.encode_to_vec();
        (packed.len() < pcm.len() && to_pcm(&packed).as_deref() == Some(pcm)).then_some(packed)
    }
}

/// The encoded chunk with what's packed (or FLAC) moved back into PCM, as recorded; `None` if it has neither
/// or it doesn't decode.
pub fn to_pcm(message: &[u8]) -> Option<Vec<u8>> {
    let mut chunk = AudioChunk::decode(message).ok()?;
    if chunk.packed.is_empty() && chunk.flac.is_empty() {
        return None;
    }
    restore(&mut chunk).then(|| chunk.encode_to_vec())
}

/// How many frames the chunk has, without decoding it: 0 if its header doesn't say.
pub fn frames(chunk: &AudioChunk, channels: usize) -> usize {
    if !chunk.packed.is_empty() {
        return audio_codec::frames(&chunk.packed).unwrap_or(0);
    }
    if chunk.flac.is_empty() {
        let pcm = chunk.pcm();
        return pcm.bytes().len() / (pcm.bytes_per_sample() * channels);
    }
    // The stream's info comes first, after `fLaC` and its 4-byte header; its total is the low 36 bits
    // of the 8 bytes after the block and frame sizes.
    chunk
        .flac
        .get(18..26)
        .filter(|_| chunk.flac.starts_with(b"fLaC"))
        .and_then(|b| b.try_into().ok())
        .map_or(0, |b| (u64::from_be_bytes(b) & ((1 << 36) - 1)) as usize)
}

/// Moves what's packed in a decoded chunk (or its FLAC) back into `pcm_s16le` or `pcm_f32le`;
/// false if it doesn't decode.
pub fn restore(chunk: &mut AudioChunk) -> bool {
    let decoded = if !chunk.packed.is_empty() {
        decode_packed(&chunk.packed)
    } else if !chunk.flac.is_empty() {
        decode_flac(&chunk.flac)
    } else {
        return true;
    };
    let Some((pcm, float)) = decoded else {
        return false;
    };
    if float {
        chunk.pcm_f32le = pcm;
    } else {
        chunk.pcm_s16le = pcm;
    }
    chunk.packed.clear();
    chunk.flac.clear();
    true
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::proto::AudioTimestamp;

    fn chunk(pcm: Vec<u8>) -> Vec<u8> {
        AudioChunk {
            first_frame: 32_000,
            pcm_s16le: pcm,
            pcm_f32le: Vec::new(),
            timestamps: vec![AudioTimestamp {
                frame_position: 32_100,
                boottime_ns: 123_456_789,
            }],
            written_elapsed_realtime_ns: 987_654_321,
            flac: Vec::new(),
            packed: Vec::new(),
        }
        .encode_to_vec()
    }

    fn pack(message: &[u8], channels: usize) -> Option<Vec<u8>> {
        Packer::default().pack(message, channels)
    }

    /// The chunk with its PCM as FLAC, as sessions were recompressed before.
    fn to_flac(message: &[u8], channels: usize, sample_rate_hz: usize) -> Vec<u8> {
        use flacenc::component::BitRepr;
        use flacenc::error::Verify;
        let mut chunk = AudioChunk::decode(message).unwrap();
        let (samples, bits) = samples(chunk.pcm()).unwrap();
        let config = flacenc::config::Encoder::default().into_verified().unwrap();
        let source = flacenc::source::MemSource::from_samples(
            &samples,
            channels,
            usize::from(bits),
            sample_rate_hz,
        );
        let stream =
            flacenc::encode_with_fixed_block_size(&config, source, config.block_size).unwrap();
        let mut sink = flacenc::bitsink::ByteSink::new();
        stream.write(&mut sink).unwrap();
        chunk.flac = sink.as_slice().to_vec();
        chunk.pcm_s16le.clear();
        chunk.pcm_f32le.clear();
        chunk.encode_to_vec()
    }

    #[test]
    fn round_trips_bit_exact_and_smaller() {
        // A tone with noise and the extremes, 2 s at 16 kHz.
        let mut x: u32 = 1;
        let pcm: Vec<u8> = (0..32_000)
            .flat_map(|i| {
                x = x.wrapping_mul(1_664_525).wrapping_add(1_013_904_223);
                let noise = (x >> 24) as f64 - 128.0;
                let s = match i {
                    100 => i16::MIN,
                    101 => i16::MAX,
                    _ => ((i as f64 * 0.2).sin() * 8000.0 + noise) as i16,
                };
                s.to_le_bytes()
            })
            .collect();
        let original = chunk(pcm);
        let packed = pack(&original, 1).expect("converted");
        assert!(
            packed.len() < original.len() * 3 / 4,
            "{} of {}",
            packed.len(),
            original.len()
        );
        assert_eq!(to_pcm(&packed).unwrap(), original);
        // As FLAC, it still reads.
        let flac = to_flac(&original, 1, 16_000);
        assert_eq!(to_pcm(&flac).unwrap(), original);
    }

    #[test]
    fn keeps_what_it_cant_convert() {
        // An odd byte count isn't whole samples.
        assert_eq!(pack(&chunk(vec![1, 2, 3]), 1), None);
        assert_eq!(pack(&chunk(Vec::new()), 1), None);
    }

    fn float_chunk(samples: impl IntoIterator<Item = f32>) -> Vec<u8> {
        let mut c = AudioChunk::decode(chunk(Vec::new()).as_slice()).unwrap();
        c.pcm_f32le = samples.into_iter().flat_map(f32::to_le_bytes).collect();
        c.encode_to_vec()
    }

    #[test]
    fn round_trips_24_bit_floats() {
        let mut x: u32 = 1;
        let samples: Vec<f32> = (0..64_000)
            .map(|i| {
                x = x.wrapping_mul(1_664_525).wrapping_add(1_013_904_223);
                let k = match i {
                    100 => -(1 << 23),
                    101 => (1 << 23) - 1,
                    _ => ((i as f64 * 0.2).sin() * 2e6) as i32 + (x >> 20) as i32 - 2048,
                };
                k as f32 / F32_SCALE
            })
            .collect();
        let original = float_chunk(samples);
        let packed = pack(&original, 2).expect("converted");
        assert!(
            packed.len() < original.len() * 3 / 4,
            "{} of {}",
            packed.len(),
            original.len()
        );
        assert_eq!(to_pcm(&packed).unwrap(), original);
        // As FLAC, it still reads.
        let flac = to_flac(&original, 2, 48_000);
        assert_eq!(to_pcm(&flac).unwrap(), original);
        for message in [packed, flac] {
            let mut c = AudioChunk::decode(message.as_slice()).unwrap();
            assert_eq!(frames(&c, 2), 32_000);
            assert!(restore(&mut c));
            assert_eq!(frames(&c, 2), 32_000);
            assert!(c.pcm_s16le.is_empty() && !c.pcm_f32le.is_empty());
        }
    }

    #[test]
    fn keeps_floats_finer_than_24_bits() {
        let finer = (0..4000).map(|i| (i as f32 * 0.01).sin() * 0.3);
        assert_eq!(pack(&float_chunk(finer), 2), None);
        // Negative zero, out of range, and NaN aren't 24-bit samples either.
        for odd in [-0.0, 1.0, -1.5, f32::NAN] {
            let samples = (0..4000).map(|i| if i == 7 { odd } else { 0.25 });
            assert_eq!(pack(&float_chunk(samples), 2), None, "{odd}");
        }
    }
}
