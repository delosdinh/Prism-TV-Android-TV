//! Prism TV's Dolby Vision bridge (Trung, 13 Dec 2026: "work on the playback things like pass through and Dolby
//! vision"). Android's Dolby Vision decoders on boxes such as the NVIDIA Shield take profiles 5 and 8 but not 7, the
//! UHD Blu-ray remuxes' profile: Media3 then plays only their HDR10 picture. This rewrites each access unit on its way
//! to the decoder, as dovi_tool's `convert --discard -m 2` does to a file: the RPU (HEVC NAL type 62) becomes
//! profile 8.1 and the enhancement layer (NAL type 63) is left out. Uses quietvoid's libdovi (MIT).

use dolby_vision::rpu::dovi_rpu::DoviRpu;
use dolby_vision::rpu::ConversionMode;

/// HEVC NAL unit types: Dolby Vision's RPU and enhancement layer travel as the two "unspecified" types.
const NAL_RPU: u8 = 62;
const NAL_EL: u8 = 63;

fn nal_type(nal: &[u8]) -> Option<u8> {
    nal.first().map(|b| (b >> 1) & 0x3F)
}

/// The NAL units of an Annex B access unit (start codes 00 00 01 or 00 00 00 01), without their start codes and
/// trailing zero bytes.
fn nal_units(data: &[u8]) -> Vec<&[u8]> {
    let mut starts = Vec::new();
    let mut i = 0;
    while i + 3 <= data.len() {
        if data[i] == 0 && data[i + 1] == 0 && data[i + 2] == 1 {
            starts.push(i + 3);
            i += 3;
        } else {
            i += 1;
        }
    }
    let mut out = Vec::with_capacity(starts.len());
    for (n, &s) in starts.iter().enumerate() {
        let mut end = if n + 1 < starts.len() { starts[n + 1] - 3 } else { data.len() };
        while end > s && data[end - 1] == 0 {
            end -= 1;
        }
        if end > s {
            out.push(&data[s..end]);
        }
    }
    out
}

/// One RPU NAL (with its two-byte header) as profile 8.1, or None when it can't be read or converted.
pub fn rpu_to_81(nal: &[u8]) -> Option<Vec<u8>> {
    let mut rpu = DoviRpu::parse_unspec62_nalu(nal).ok()?;
    if rpu.dovi_profile == 8 {
        return None;
    }
    rpu.convert_with_mode(ConversionMode::To81).ok()?;
    rpu.write_hevc_unspec62_nalu().ok()
}

/// The access unit rewritten (RPU as 8.1, enhancement layer dropped when `drop_el`), or None when it holds neither
/// (then it goes to the decoder as it is). An RPU that can't be converted is kept as it was.
pub fn rewrite_access_unit(data: &[u8], drop_el: bool) -> Option<Vec<u8>> {
    let nals = nal_units(data);
    if !nals.iter().any(|n| matches!(nal_type(n), Some(NAL_RPU) | Some(NAL_EL))) {
        return None;
    }
    let mut out = Vec::with_capacity(data.len());
    for nal in nals {
        match nal_type(nal) {
            Some(NAL_EL) if drop_el => continue,
            Some(NAL_RPU) => {
                out.extend_from_slice(&[0, 0, 0, 1]);
                match rpu_to_81(nal) {
                    Some(converted) => out.extend_from_slice(&converted),
                    None => out.extend_from_slice(nal),
                }
            }
            _ => {
                out.extend_from_slice(&[0, 0, 0, 1]);
                out.extend_from_slice(nal);
            }
        }
    }
    Some(out)
}

#[cfg(target_os = "android")]
mod android {
    use jni::objects::{JByteBuffer, JClass};
    use jni::sys::{jboolean, jint, JNI_TRUE};
    use jni::JNIEnv;

    /// `Dovi.rewrite(buffer, offset, length, dropEnhancement)`: rewrites the access unit in the direct buffer in place.
    /// Returns its new length, or -1 when it is left as it is (nothing to change, no room, or anything went wrong).
    #[no_mangle]
    pub extern "system" fn Java_com_prismtv_player_Dovi_rewrite(
        env: JNIEnv,
        _class: JClass,
        buffer: JByteBuffer,
        offset: jint,
        length: jint,
        drop_el: jboolean,
    ) -> jint {
        std::panic::catch_unwind(|| {
            let (Ok(address), Ok(capacity)) = (env.get_direct_buffer_address(&buffer), env.get_direct_buffer_capacity(&buffer)) else {
                return -1;
            };
            if address.is_null() || offset < 0 || length <= 0 || offset as usize + length as usize > capacity {
                return -1;
            }
            // SAFETY: the buffer is a direct ByteBuffer of `capacity` bytes, owned by MediaCodec for this call
            let all = unsafe { std::slice::from_raw_parts_mut(address, capacity) };
            let start = offset as usize;
            let unit = &all[start..start + length as usize];
            match super::rewrite_access_unit(unit, drop_el == JNI_TRUE) {
                Some(out) if start + out.len() <= capacity => {
                    all[start..start + out.len()].copy_from_slice(&out);
                    out.len() as jint
                }
                _ => -1,
            }
        })
        .unwrap_or(-1)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// dovi_tool's test RPUs (MIT, quietvoid; tests/data): start code then the RPU, emulation prevention in place.
    fn rpu_nal(file: &[u8]) -> Vec<u8> {
        let mut nal = vec![0x7C, 0x01];
        nal.extend_from_slice(&file[4..]);
        nal
    }

    fn unit(parts: &[&[u8]]) -> Vec<u8> {
        let mut out = Vec::new();
        for p in parts {
            out.extend_from_slice(&[0, 0, 0, 1]);
            out.extend_from_slice(p);
        }
        out
    }

    const SLICE: &[u8] = &[0x02, 0x01, 0xD0, 0x11, 0x22, 0x33];
    // an enhancement-layer NAL: type 63, then the layer's own NAL inside
    const EL: &[u8] = &[0x7E, 0x01, 0x02, 0x01, 0xAA, 0xBB];

    #[test]
    fn profile_7_becomes_8_1_and_the_enhancement_layer_goes() {
        for file in [&include_bytes!("../tests/data/fel_orig.bin")[..], &include_bytes!("../tests/data/mel_orig.bin")[..]] {
            let rpu = rpu_nal(file);
            assert_eq!(DoviRpu::parse_unspec62_nalu(&rpu).unwrap().dovi_profile, 7);
            let au = unit(&[SLICE, EL, &rpu]);
            let out = rewrite_access_unit(&au, true).expect("rewritten");
            let nals = nal_units(&out);
            assert_eq!(nals.len(), 2);
            assert_eq!(nals[0], SLICE);
            assert_eq!(nal_type(nals[1]), Some(NAL_RPU));
            let back = DoviRpu::parse_unspec62_nalu(nals[1]).unwrap();
            assert_eq!(back.dovi_profile, 8);
        }
    }

    #[test]
    fn plain_hevc_is_left_alone() {
        assert!(rewrite_access_unit(&unit(&[SLICE, SLICE]), true).is_none());
        // three-byte start codes and trailing zeros
        let mut au = vec![0, 0, 1];
        au.extend_from_slice(SLICE);
        au.extend_from_slice(&[0, 0, 0, 0, 1]);
        au.extend_from_slice(SLICE);
        assert_eq!(nal_units(&au), vec![SLICE, SLICE]);
    }

    #[test]
    fn a_broken_rpu_is_kept_as_it_was() {
        let broken: &[u8] = &[0x7C, 0x01, 0x19, 0x08, 0x09, 0x55];
        let out = rewrite_access_unit(&unit(&[SLICE, broken]), true).unwrap();
        assert_eq!(nal_units(&out), vec![SLICE, broken]);
        // the enhancement layer stays when asked to
        let kept = rewrite_access_unit(&unit(&[SLICE, EL]), false).unwrap();
        assert_eq!(nal_units(&kept).len(), 2);
    }
}
