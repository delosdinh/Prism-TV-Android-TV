//! Prism TV's Dolby Vision bridge (Trung, 13 Dec 2026: "work on the playback things like pass through and Dolby
//! vision"). Android's Dolby Vision decoders on boxes such as the NVIDIA Shield take profiles 5 and 8 but not 7, the
//! UHD Blu-ray remuxes' profile: Media3 then plays only their HDR10 picture. This rewrites each access unit on its way
//! to the decoder, as dovi_tool's `convert --discard -m 2` does to a file: the RPU (HEVC NAL type 62) becomes
//! profile 8.1 and the enhancement layer (NAL type 63) is left out. Uses quietvoid's libdovi (MIT).
//!
//! It also makes HDR10+ video Dolby Vision 8.1 (Trung, 9 Dec 2026: a setting "convert HDR10+ to DV 8.1", for a TV
//! with Dolby Vision but no HDR10+, such as most on an NVIDIA Shield, which can't send HDR10+): each frame's HDR10+
//! scene data (SMPTE ST 2094-40, in an SEI) becomes a profile 8.1 RPU's level 1 (the scene's peak and average), as
//! dovi_tool's `generate --hdr10plus-json` does to a file, and the RPU is added to the frame. The picture itself is
//! the HDR10 base layer as before. Uses quietvoid's hdr10plus (MIT) to read the SEI.
//!
//! And the other way (Trung, 14 Dec 2026): Dolby Vision profile 8.1 or 7 as HDR10+ for a TV with HDR10+ but no Dolby
//! Vision: each frame's RPU level 1 becomes an HDR10+ SEI (hdr10plus writes it).

use std::sync::Mutex;

use dolby_vision::rpu::dovi_rpu::DoviRpu;
use dolby_vision::rpu::extension_metadata::blocks::{ExtMetadataBlock, ExtMetadataBlockLevel1, ExtMetadataBlockLevel6};
use dolby_vision::rpu::generate::{GenerateConfig, GenerateProfile, VideoShot};
use dolby_vision::rpu::vdr_dm_data::CmVersion;
use dolby_vision::rpu::ConversionMode;
use dolby_vision::utils::{clear_start_code_emulation_prevention_3_byte, nits_to_pq_12_bit};
use hdr10plus::metadata::{Hdr10PlusMetadata, PeakBrightnessSource, VariablePeakBrightness};

/// HEVC NAL unit types: Dolby Vision's RPU and enhancement layer travel as the two "unspecified" types.
const NAL_RPU: u8 = 62;
const NAL_EL: u8 = 63;
/// A prefix SEI, where HDR10+ travels.
const NAL_SEI_PREFIX: u8 = 39;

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

/// One RPU NAL (with its two-byte header) as profile 8.1, or None when it can't be read or converted. With
/// `keep_mapping` the reshaping (mapping) curves stay as made also for a full enhancement layer (libdovi's
/// To81MappingPreserved, dovi_tool's mode 5, Nuvio's "Preserve DV mapping"); without, a full enhancement layer's
/// curves are set to do nothing (To81, dovi_tool's mode 2, as Kodi does). A minimal enhancement layer's curves are kept
/// either way: the two differ only for discs with a full enhancement layer.
pub fn rpu_to_81(nal: &[u8], keep_mapping: bool) -> Option<Vec<u8>> {
    let mut rpu = DoviRpu::parse_unspec62_nalu(nal).ok()?;
    if rpu.dovi_profile == 8 {
        return None;
    }
    let mode = if keep_mapping { ConversionMode::To81MappingPreserved } else { ConversionMode::To81 };
    rpu.convert_with_mode(mode).ok()?;
    rpu.write_hevc_unspec62_nalu().ok()
}

/// The access unit rewritten (RPU as 8.1, enhancement layer dropped when `drop_el`), or None when it holds neither
/// (then it goes to the decoder as it is). An RPU that can't be converted is kept as it was.
pub fn rewrite_access_unit(data: &[u8], drop_el: bool, keep_mapping: bool) -> Option<Vec<u8>> {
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
                match rpu_to_81(nal, keep_mapping) {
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

/// The HDR10+ metadata in a prefix SEI NAL (with its two-byte header): an ITU-T T.35 message (payload type 4) from
/// Samsung's code (country B5, provider 003C, oriented code 0001, application 4). None when it holds none.
pub fn hdr10plus_of(nal: &[u8]) -> Option<Hdr10PlusMetadata> {
    if nal_type(nal) != Some(NAL_SEI_PREFIX) || nal.len() < 3 {
        return None;
    }
    let raw = clear_start_code_emulation_prevention_3_byte(&nal[2..]);
    let mut i = 0;
    // each SEI message: its type and size, each as a run of 0xFF bytes plus a last byte, then its payload
    while i + 2 <= raw.len() {
        if raw[i] == 0x80 && i + 1 == raw.len() {
            break;
        }
        let mut kind = 0usize;
        while *raw.get(i)? == 0xFF {
            kind += 255;
            i += 1;
        }
        kind += *raw.get(i)? as usize;
        i += 1;
        let mut size = 0usize;
        while *raw.get(i)? == 0xFF {
            size += 255;
            i += 1;
        }
        size += *raw.get(i)? as usize;
        i += 1;
        let payload = raw.get(i..i + size)?;
        if kind == 4 && payload.len() > 6 && payload[..6] == [0xB5, 0x00, 0x3C, 0x00, 0x01, 0x04] {
            return Hdr10PlusMetadata::parse(payload).ok();
        }
        i += size;
    }
    None
}

/// The messages of an SEI NAL's payload (emulation prevention bytes taken out): each one's type and payload. None
/// when it can't be read to its end.
fn sei_messages(raw: &[u8]) -> Option<Vec<(usize, &[u8])>> {
    let mut out = Vec::new();
    let mut i = 0;
    while i < raw.len() {
        // the RBSP's stop bit (0x80) ends it
        if raw[i] == 0x80 && i + 1 == raw.len() {
            return Some(out);
        }
        let mut kind = 0usize;
        while *raw.get(i)? == 0xFF {
            kind += 255;
            i += 1;
        }
        kind += *raw.get(i)? as usize;
        i += 1;
        let mut size = 0usize;
        while *raw.get(i)? == 0xFF {
            size += 255;
            i += 1;
        }
        size += *raw.get(i)? as usize;
        i += 1;
        out.push((kind, raw.get(i..i + size)?));
        i += size;
    }
    Some(out)
}

fn is_hdr10plus(kind: usize, payload: &[u8]) -> bool {
    kind == 4 && payload.len() > 6 && payload[..6] == [0xB5, 0x00, 0x3C, 0x00, 0x01, 0x04]
}

/// Emulation prevention put back: a 03 after every two zero bytes that come before a byte of 03 or less.
fn add_emulation_prevention(raw: &[u8]) -> Vec<u8> {
    let mut out = Vec::with_capacity(raw.len() + raw.len() / 64 + 4);
    let mut zeros = 0;
    for &b in raw {
        if zeros >= 2 && b <= 3 {
            out.push(3);
            zeros = 0;
        }
        out.push(b);
        zeros = if b == 0 { zeros + 1 } else { 0 };
    }
    out
}

/// A prefix SEI NAL without its HDR10+ message: Some(None) when that was its only message (the NAL goes), Some(new
/// NAL) when it held others too, None when it holds no HDR10+ (or can't be read: then it is kept as it is).
fn sei_without_hdr10plus(nal: &[u8]) -> Option<Option<Vec<u8>>> {
    if nal_type(nal) != Some(NAL_SEI_PREFIX) || nal.len() < 3 {
        return None;
    }
    let raw = clear_start_code_emulation_prevention_3_byte(&nal[2..]);
    let messages = sei_messages(&raw)?;
    if !messages.iter().any(|(k, p)| is_hdr10plus(*k, p)) {
        return None;
    }
    let kept: Vec<_> = messages.into_iter().filter(|(k, p)| !is_hdr10plus(*k, p)).collect();
    if kept.is_empty() {
        return Some(None);
    }
    let mut body = Vec::new();
    // each message as it was read: its type and size as runs of 0xFF plus a last byte, then its payload
    for (kind, payload) in kept {
        for mut v in [kind, payload.len()] {
            while v >= 255 {
                body.push(0xFF);
                v -= 255;
            }
            body.push(v as u8);
        }
        body.extend_from_slice(payload);
    }
    body.push(0x80);
    let mut out = nal[..2].to_vec();
    out.extend_from_slice(&add_emulation_prevention(&body));
    Some(Some(out))
}

/// The access unit without HDR10+ (Nuvio's "Strip HDR10+ metadata": for a TV or box that does HDR10+ badly), or None
/// when it holds none (then it goes to the decoder as it is). The HDR10 picture and its static light levels stay.
pub fn strip_hdr10plus(data: &[u8]) -> Option<Vec<u8>> {
    let nals = nal_units(data);
    let mut changed = false;
    let mut out = Vec::with_capacity(data.len());
    for nal in nals {
        match sei_without_hdr10plus(nal) {
            Some(None) => changed = true,
            Some(Some(sei)) => {
                changed = true;
                out.extend_from_slice(&[0, 0, 0, 1]);
                out.extend_from_slice(&sei);
            }
            None => {
                out.extend_from_slice(&[0, 0, 0, 1]);
                out.extend_from_slice(nal);
            }
        }
    }
    if changed { Some(out) } else { None }
}

/// The HDR10 picture's own light levels (its static metadata, nits; min in 1/10000 nit), for level 6 and for frames
/// with no HDR10+ data. Zero: not given.
#[derive(Clone, Copy, Debug, Default, PartialEq)]
pub struct StaticLight {
    pub max_display: u16,
    pub min_display: u16,
    pub max_cll: u16,
    pub max_fall: u16,
}

impl StaticLight {
    fn level6(&self) -> ExtMetadataBlockLevel6 {
        ExtMetadataBlockLevel6 {
            max_display_mastering_luminance: if self.max_display > 0 { self.max_display.min(10_000) } else { 1000 },
            min_display_mastering_luminance: self.min_display.min(10_000),
            max_content_light_level: self.max_cll.min(10_000),
            max_frame_average_light_level: self.max_fall.min(10_000),
        }
    }

    /// Level 1 for a frame with no HDR10+ data: its peak the brightest pixel the video says it has (else the mastering
    /// display's peak), its average the brightest frame average (else a quarter of that peak).
    fn level1(&self) -> (u16, u16, u16) {
        let peak = if self.max_cll > 0 { self.max_cll } else if self.max_display > 0 { self.max_display } else { 1000 } as f64;
        let avg = if self.max_fall > 0 { self.max_fall as f64 } else { peak / 4.0 };
        (0, nits_to_pq_12_bit(peak), nits_to_pq_12_bit(avg.min(peak)))
    }
}

/// Level 1 (min, max, average as 12-bit PQ) from a frame's HDR10+ metadata, as dovi_tool takes it: the peak from the
/// brightness histogram (else MaxSCL), the average from the average maxRGB; both are in tenths of a nit.
pub fn level1_of(meta: &Hdr10PlusMetadata) -> (u16, u16, u16) {
    let peak = meta
        .peak_brightness_nits(PeakBrightnessSource::Histogram)
        .filter(|p| *p > 0.0)
        .or_else(|| meta.peak_brightness_nits(PeakBrightnessSource::MaxScl))
        .unwrap_or(1000.0);
    let avg = meta.average_maxrgb as f64 / 10.0;
    (0, nits_to_pq_12_bit(peak), nits_to_pq_12_bit(avg.min(peak)))
}

/// A profile 8.1 RPU NAL (with its header, emulation prevention in place) carrying [l1]; a scene cut when [cut].
pub fn rpu_81(l1: (u16, u16, u16), light: &StaticLight, cut: bool) -> Option<Vec<u8>> {
    let cm = CmVersion::V29;
    let block = ExtMetadataBlockLevel1::from_stats_cm_version(l1.0, l1.1, l1.2, cm);
    let config = GenerateConfig {
        cm_version: cm,
        profile: GenerateProfile::Profile81,
        long_play_mode: false,
        length: 1,
        source_min_pq: None,
        source_max_pq: None,
        l1_avg_pq_cm_version: None,
        level5: Default::default(),
        level6: Some(light.level6()),
        level254: None,
        default_metadata_blocks: Vec::new(),
        shots: vec![VideoShot { start: 0, duration: 1, metadata_blocks: vec![ExtMetadataBlock::Level1(block)], ..Default::default() }],
    };
    let mut rpu = config.generate_rpu_list().ok()?.pop()?;
    if let Some(dm) = rpu.vdr_dm_data.as_mut() {
        dm.set_scene_cut(cut);
    }
    rpu.write_hevc_unspec62_nalu().ok()
}

/// What the HDR10+ conversion keeps between frames: the last frame's level 1 (a scene cut is told when it changes).
#[derive(Default)]
pub struct Hdr10PlusToDv {
    last: Option<(u16, u16, u16)>,
}

impl Hdr10PlusToDv {
    /// The access unit with a profile 8.1 RPU added at its end (from its HDR10+ data, else the last frame's, else the
    /// static light levels), or None when it already carries an RPU or nothing could be made.
    pub fn add_rpu(&mut self, data: &[u8], light: &StaticLight) -> Option<Vec<u8>> {
        let nals = nal_units(data);
        if nals.is_empty() || nals.iter().any(|n| nal_type(n) == Some(NAL_RPU)) {
            return None;
        }
        let l1 = nals.iter().find_map(|n| hdr10plus_of(n)).map(|m| level1_of(&m)).or(self.last).unwrap_or_else(|| light.level1());
        let cut = self.last != Some(l1);
        self.last = Some(l1);
        let rpu = rpu_81(l1, light, cut)?;
        let mut out = Vec::with_capacity(data.len() + rpu.len() + 4);
        out.extend_from_slice(data);
        while out.last() == Some(&0) {
            out.pop();
        }
        out.extend_from_slice(&[0, 0, 0, 1]);
        out.extend_from_slice(&rpu);
        Some(out)
    }
}

/// One video at a time goes through the conversion (the player's own renderer).
static HDR10PLUS: Mutex<Option<Hdr10PlusToDv>> = Mutex::new(None);

/// The conversion for the next access unit; [fresh] starts again (a new video, or a seek: the next frame is a cut).
pub fn hdr10plus_add_rpu(data: &[u8], light: &StaticLight, fresh: bool) -> Option<Vec<u8>> {
    let mut state = HDR10PLUS.lock().ok()?;
    if fresh || state.is_none() {
        *state = Some(Hdr10PlusToDv::default());
    }
    state.as_mut()?.add_rpu(data, light)
}

// -- Dolby Vision as HDR10+ (Trung, 14 Dec 2026: "Could also do the revers for tvs that can only HDR+?") ----------------
// For a TV that shows HDR10+ but not Dolby Vision (many Samsung TVs): a profile 8.1 or 7 video's base layer is HDR10,
// and its RPU's level 1 (each shot's darkest, brightest and average maxRGB, 12-bit PQ) is the same kind of scene data
// HDR10+ carries. Each frame gets an HDR10+ SEI made from it (profile A: no Bezier curve, the TV's own tone mapping
// from the scene's figures), as a real HDR10+ file has it, and the RPU and enhancement layer are left out. The inverse
// of the HDR10+ to Dolby Vision conversion above: the peak (MaxSCL) and the average maxRGB in tenths of a nit.

/// The HDR10+ percentiles (ST 2094-40's distribution_maxrgb, as Samsung's tools write them).
const PERCENTILES: [u8; 9] = [1, 5, 10, 25, 50, 75, 90, 95, 99];

/// Where each percentile stands between the shot's darkest and average (below 50) or average and brightest (above),
/// in PQ: a guess at the shape of a frame's light, as level 1 has only the three figures. The last (in real HDR10+
/// the 99.98th) is the peak, as HDR10+ readers (dovi_tool's "histogram" peak, ours above) take the peak from it.
const PERCENTILE_AT: [f64; 9] = [0.0, 0.25, 0.5, 0.8, 1.0, 0.3, 0.6, 0.8, 1.0];

fn tenths_of_nit(pq_12: f64) -> u32 {
    (dolby_vision::utils::pq_to_nits((pq_12 / 4095.0).clamp(0.0, 1.0)) * 10.0).round().clamp(0.0, 100_000.0) as u32
}

/// HDR10+ metadata (profile A, one window) from a shot's level 1 (min, max, average as 12-bit PQ).
pub fn hdr10plus_from_level1(l1: (u16, u16, u16)) -> Hdr10PlusMetadata {
    let (min, max, avg) = (l1.0 as f64, l1.1.max(l1.0) as f64, (l1.2 as f64).clamp(l1.0 as f64, l1.1.max(l1.0) as f64));
    let peak = tenths_of_nit(max);
    let distribution = PERCENTILES
        .iter()
        .zip(PERCENTILE_AT)
        .enumerate()
        .map(|(i, (&percentage, at))| {
            let pq = if i < 4 { min + (avg - min) * at } else if i == 4 { avg } else { avg + (max - avg) * at };
            hdr10plus::metadata::DistributionMaxRgb { percentage, percentile: tenths_of_nit(pq).min(peak) }
        })
        .collect();
    let mut meta = Hdr10PlusMetadata {
        itu_t_t35_country_code: 0xB5,
        itu_t_t35_terminal_provider_code: 0x003C,
        itu_t_t35_terminal_provider_oriented_code: 0x0001,
        application_identifier: 4,
        application_version: 1,
        num_windows: 1,
        maxscl: [peak, peak, peak],
        average_maxrgb: tenths_of_nit(avg).min(peak),
        num_distribution_maxrgb_percentiles: PERCENTILES.len() as u8,
        distribution_maxrgb: distribution,
        ..Default::default()
    };
    meta.profile = "A".to_string();
    meta
}

/// A prefix SEI NAL (with its two-byte header, emulation prevention in place) carrying [meta] as an ITU-T T.35
/// message, or None when it can't be written.
pub fn hdr10plus_sei(meta: &Hdr10PlusMetadata) -> Option<Vec<u8>> {
    let opts = hdr10plus::metadata::Hdr10PlusMetadataEncOpts { validate: true, ..Default::default() };
    let payload = meta.encode_with_opts(&opts).ok()?;
    let mut body = Vec::with_capacity(payload.len() + 8);
    // the message's type (4: user data registered by ITU-T T.35) and size, each as runs of 0xFF plus a last byte
    for mut v in [4usize, payload.len()] {
        while v >= 255 {
            body.push(0xFF);
            v -= 255;
        }
        body.push(v as u8);
    }
    body.extend_from_slice(&payload);
    body.push(0x80);
    let mut out = vec![NAL_SEI_PREFIX << 1, 1];
    out.extend_from_slice(&add_emulation_prevention(&body));
    Some(out)
}

/// A frame's level 1 from its RPU NAL (profile 7 or 8 only: profile 5's picture is not HDR10).
fn level1_of_rpu(nal: &[u8]) -> Option<(u16, u16, u16)> {
    let rpu = DoviRpu::parse_unspec62_nalu(nal).ok()?;
    if rpu.dovi_profile != 7 && rpu.dovi_profile != 8 {
        return None;
    }
    match rpu.vdr_dm_data.as_ref()?.get_block(1)? {
        ExtMetadataBlock::Level1(b) => Some((b.min_pq, b.max_pq, b.avg_pq)),
        _ => None,
    }
}

/// What the Dolby Vision to HDR10+ conversion keeps between frames: the last frame's level 1.
#[derive(Default)]
pub struct DvToHdr10Plus {
    last: Option<(u16, u16, u16)>,
}

impl DvToHdr10Plus {
    /// The access unit with an HDR10+ SEI before its first slice (from its RPU's level 1, else the last frame's, else
    /// the static light levels) and without the RPU and enhancement layer; None when it has no RPU and no frame before
    /// had one (a video with no Dolby Vision: it goes to the decoder as it is), or it already carries HDR10+.
    pub fn add_sei(&mut self, data: &[u8], light: &StaticLight) -> Option<Vec<u8>> {
        let nals = nal_units(data);
        if nals.is_empty() || nals.iter().any(|n| hdr10plus_of(n).is_some()) {
            return None;
        }
        let rpu = nals.iter().find(|n| nal_type(n) == Some(NAL_RPU));
        if rpu.is_none() && self.last.is_none() {
            return None;
        }
        let l1 = rpu.and_then(|n| level1_of_rpu(n)).or(self.last).unwrap_or_else(|| light.level1());
        self.last = Some(l1);
        let sei = hdr10plus_sei(&hdr10plus_from_level1(l1))?;
        let mut out = Vec::with_capacity(data.len() + sei.len() + 8);
        let mut placed = false;
        for nal in nals {
            let kind = nal_type(nal).unwrap_or(0);
            if kind == NAL_RPU || kind == NAL_EL {
                continue;
            }
            // before the first slice (VCL NAL types 0..31), after the parameter sets and other SEI
            if !placed && kind < 32 {
                out.extend_from_slice(&[0, 0, 0, 1]);
                out.extend_from_slice(&sei);
                placed = true;
            }
            out.extend_from_slice(&[0, 0, 0, 1]);
            out.extend_from_slice(nal);
        }
        if !placed {
            out.extend_from_slice(&[0, 0, 0, 1]);
            out.extend_from_slice(&sei);
        }
        Some(out)
    }
}

static DV_HDR10PLUS: Mutex<Option<DvToHdr10Plus>> = Mutex::new(None);

/// The Dolby Vision to HDR10+ conversion for the next access unit; [fresh] starts again (a new video, or a seek).
pub fn dv_add_hdr10plus(data: &[u8], light: &StaticLight, fresh: bool) -> Option<Vec<u8>> {
    let mut state = DV_HDR10PLUS.lock().ok()?;
    if fresh || state.is_none() {
        *state = Some(DvToHdr10Plus::default());
    }
    state.as_mut()?.add_sei(data, light)
}

#[cfg(target_os = "android")]
mod android {
    use jni::objects::{JByteBuffer, JClass};
    use jni::sys::{jboolean, jint, JNI_TRUE};
    use jni::JNIEnv;

    /// `Dovi.rewrite(buffer, offset, length, dropEnhancement, keepMapping)`: rewrites the access unit in the direct buffer in place.
    /// Returns its new length, or -1 when it is left as it is (nothing to change, no room, or anything went wrong).
    #[no_mangle]
    pub extern "system" fn Java_com_prismtv_player_Dovi_rewrite(
        env: JNIEnv,
        _class: JClass,
        buffer: JByteBuffer,
        offset: jint,
        length: jint,
        drop_el: jboolean,
        keep_mapping: jboolean,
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
            match super::rewrite_access_unit(unit, drop_el == JNI_TRUE, keep_mapping == JNI_TRUE) {
                Some(out) if start + out.len() <= capacity => {
                    all[start..start + out.len()].copy_from_slice(&out);
                    out.len() as jint
                }
                _ => -1,
            }
        })
        .unwrap_or(-1)
    }

    /// `Dovi.stripHdr10Plus(buffer, offset, length)`: takes the HDR10+ messages out of the access unit in the direct
    /// buffer, in place. Returns its new length, or -1 when it is left as it is (none there, or anything went wrong).
    #[no_mangle]
    pub extern "system" fn Java_com_prismtv_player_Dovi_stripHdr10Plus(
        env: JNIEnv,
        _class: JClass,
        buffer: JByteBuffer,
        offset: jint,
        length: jint,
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
            match super::strip_hdr10plus(unit) {
                Some(out) if start + out.len() <= capacity => {
                    all[start..start + out.len()].copy_from_slice(&out);
                    out.len() as jint
                }
                _ => -1,
            }
        })
        .unwrap_or(-1)
    }

    /// `Dovi.hdr10Plus(buffer, offset, length, maxDisplay, minDisplay, maxCll, maxFall, fresh)`: adds a profile 8.1 RPU
    /// to the access unit in the direct buffer, in place. Returns its new length, or -1 when it is left as it is.
    #[no_mangle]
    #[allow(clippy::too_many_arguments)]
    pub extern "system" fn Java_com_prismtv_player_Dovi_hdr10Plus(
        env: JNIEnv,
        _class: JClass,
        buffer: JByteBuffer,
        offset: jint,
        length: jint,
        max_display: jint,
        min_display: jint,
        max_cll: jint,
        max_fall: jint,
        fresh: jboolean,
    ) -> jint {
        std::panic::catch_unwind(|| {
            let (Ok(address), Ok(capacity)) = (env.get_direct_buffer_address(&buffer), env.get_direct_buffer_capacity(&buffer)) else {
                return -1;
            };
            if address.is_null() || offset < 0 || length <= 0 || offset as usize + length as usize > capacity {
                return -1;
            }
            let clamp = |v: jint| v.clamp(0, u16::MAX as jint) as u16;
            let light = super::StaticLight { max_display: clamp(max_display), min_display: clamp(min_display), max_cll: clamp(max_cll), max_fall: clamp(max_fall) };
            // SAFETY: the buffer is a direct ByteBuffer of `capacity` bytes, owned by MediaCodec for this call
            let all = unsafe { std::slice::from_raw_parts_mut(address, capacity) };
            let start = offset as usize;
            let unit = &all[start..start + length as usize];
            match super::hdr10plus_add_rpu(unit, &light, fresh == JNI_TRUE) {
                Some(out) if start + out.len() <= capacity => {
                    all[start..start + out.len()].copy_from_slice(&out);
                    out.len() as jint
                }
                _ => -1,
            }
        })
        .unwrap_or(-1)
    }

    /// `Dovi.toHdr10Plus(buffer, offset, length, maxDisplay, minDisplay, maxCll, maxFall, fresh)`: the access unit in
    /// the direct buffer as HDR10+ (an SEI from its RPU's level 1; RPU and enhancement layer left out), in place.
    /// Returns its new length, or -1 when it is left as it is.
    #[no_mangle]
    #[allow(clippy::too_many_arguments)]
    pub extern "system" fn Java_com_prismtv_player_Dovi_toHdr10Plus(
        env: JNIEnv,
        _class: JClass,
        buffer: JByteBuffer,
        offset: jint,
        length: jint,
        max_display: jint,
        min_display: jint,
        max_cll: jint,
        max_fall: jint,
        fresh: jboolean,
    ) -> jint {
        std::panic::catch_unwind(|| {
            let (Ok(address), Ok(capacity)) = (env.get_direct_buffer_address(&buffer), env.get_direct_buffer_capacity(&buffer)) else {
                return -1;
            };
            if address.is_null() || offset < 0 || length <= 0 || offset as usize + length as usize > capacity {
                return -1;
            }
            let clamp = |v: jint| v.clamp(0, u16::MAX as jint) as u16;
            let light = super::StaticLight { max_display: clamp(max_display), min_display: clamp(min_display), max_cll: clamp(max_cll), max_fall: clamp(max_fall) };
            // SAFETY: the buffer is a direct ByteBuffer of `capacity` bytes, owned by MediaCodec for this call
            let all = unsafe { std::slice::from_raw_parts_mut(address, capacity) };
            let start = offset as usize;
            let unit = &all[start..start + length as usize];
            match super::dv_add_hdr10plus(unit, &light, fresh == JNI_TRUE) {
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
            let out = rewrite_access_unit(&au, true, false).expect("rewritten");
            let nals = nal_units(&out);
            assert_eq!(nals.len(), 2);
            assert_eq!(nals[0], SLICE);
            assert_eq!(nal_type(nals[1]), Some(NAL_RPU));
            let back = DoviRpu::parse_unspec62_nalu(nals[1]).unwrap();
            assert_eq!(back.dovi_profile, 8);
        }
    }

    #[test]
    fn keeping_the_mapping_changes_only_a_full_enhancement_layer() {
        let fel = rpu_nal(include_bytes!("../tests/data/fel_orig.bin"));
        let mel = rpu_nal(include_bytes!("../tests/data/mel_orig.bin"));
        let (fel_plain, fel_kept) = (rpu_to_81(&fel, false).unwrap(), rpu_to_81(&fel, true).unwrap());
        assert_ne!(fel_plain, fel_kept);
        assert_eq!(DoviRpu::parse_unspec62_nalu(&fel_kept).unwrap().dovi_profile, 8);
        assert_eq!(rpu_to_81(&mel, false).unwrap(), rpu_to_81(&mel, true).unwrap());
    }

    #[test]
    fn hdr10plus_is_stripped_and_other_sei_messages_stay() {
        let sei = hdr10plus_sei(4000, 1200);
        assert!(hdr10plus_of(&sei).is_some());
        // an SEI with only HDR10+ goes
        let out = strip_hdr10plus(&unit(&[SLICE, &sei])).expect("stripped");
        assert_eq!(nal_units(&out), vec![SLICE]);
        // one with another message too keeps that message (a user data message whose payload needs emulation bytes)
        let other: Vec<u8> = vec![0x05, 0x14, 0, 0, 0, 1, 0xAB, 0, 0, 2, 9, 8, 7, 6, 5, 4, 3, 2, 1, 0, 0, 0];
        let raw = clear_start_code_emulation_prevention_3_byte(&sei[2..]);
        let mut both = raw[..raw.len() - 1].to_vec();
        both.extend_from_slice(&other);
        both.push(0x80);
        let mut nal = sei[..2].to_vec();
        nal.extend_from_slice(&add_emulation_prevention(&both));
        let out = strip_hdr10plus(&unit(&[SLICE, &nal])).expect("stripped");
        let nals = nal_units(&out);
        assert_eq!(nals.len(), 2);
        assert!(hdr10plus_of(nals[1]).is_none());
        let back = clear_start_code_emulation_prevention_3_byte(&nals[1][2..]);
        let messages = sei_messages(&back).unwrap();
        assert_eq!(messages, vec![(5usize, &other[2..])]);
        // nothing to strip: left alone
        assert!(strip_hdr10plus(&unit(&[SLICE, SLICE])).is_none());
    }

    #[test]
    fn plain_hevc_is_left_alone() {
        assert!(rewrite_access_unit(&unit(&[SLICE, SLICE]), true, false).is_none());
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
        let out = rewrite_access_unit(&unit(&[SLICE, broken]), true, false).unwrap();
        assert_eq!(nal_units(&out), vec![SLICE, broken]);
        // the enhancement layer stays when asked to
        let kept = rewrite_access_unit(&unit(&[SLICE, EL]), false, false).unwrap();
        assert_eq!(nal_units(&kept).len(), 2);
    }

    /// A frame's HDR10+ SEI: one window, MaxSCL [peak, peak/2, peak/4] and the average, in tenths of a nit, with a
    /// nine-step histogram whose last step is the peak.
    fn hdr10plus_sei(peak_tenths: u32, avg_tenths: u32) -> Vec<u8> {
        use hdr10plus::metadata::{DistributionMaxRgb, Hdr10PlusMetadataEncOpts};
        let percentages = [1u8, 5, 10, 25, 50, 75, 90, 95, 99];
        let meta = Hdr10PlusMetadata {
            itu_t_t35_country_code: 0xB5,
            itu_t_t35_terminal_provider_code: 0x003C,
            itu_t_t35_terminal_provider_oriented_code: 0x0001,
            application_identifier: 4,
            application_version: 1,
            num_windows: 1,
            maxscl: [peak_tenths, peak_tenths / 2, peak_tenths / 4],
            average_maxrgb: avg_tenths,
            num_distribution_maxrgb_percentiles: 9,
            distribution_maxrgb: percentages
                .iter()
                .enumerate()
                .map(|(i, &p)| DistributionMaxRgb { percentage: p, percentile: if i == 8 { peak_tenths } else { avg_tenths / 2 } })
                .collect(),
            ..Default::default()
        };
        let payload = meta.encode_with_opts(&Hdr10PlusMetadataEncOpts { validate: false, with_country_code: true }).unwrap();
        let mut rbsp = vec![4u8];
        let mut size = payload.len();
        while size >= 255 {
            rbsp.push(0xFF);
            size -= 255;
        }
        rbsp.push(size as u8);
        rbsp.extend_from_slice(&payload);
        rbsp.push(0x80);
        let mut nal = vec![0x4E, 0x01];
        dolby_vision::utils::add_start_code_emulation_prevention_3_byte(&mut rbsp);
        nal.extend_from_slice(&rbsp);
        nal
    }

    fn l1_of(rpu: &DoviRpu) -> (u16, u16, u16) {
        match rpu.vdr_dm_data.as_ref().unwrap().get_block(1) {
            Some(ExtMetadataBlock::Level1(b)) => (b.min_pq, b.max_pq, b.avg_pq),
            _ => panic!("no level 1"),
        }
    }

    #[test]
    fn hdr10plus_is_read_from_its_sei() {
        let sei = hdr10plus_sei(10_000, 1_200);
        let meta = hdr10plus_of(&sei).expect("read");
        assert_eq!(meta.maxscl[0], 10_000);
        assert_eq!(meta.average_maxrgb, 1_200);
        let (min, max, avg) = level1_of(&meta);
        assert_eq!(min, 0);
        assert_eq!(max, nits_to_pq_12_bit(1000.0));
        assert_eq!(avg, nits_to_pq_12_bit(120.0));
        assert!(hdr10plus_of(SLICE).is_none());
    }

    #[test]
    fn an_hdr10plus_frame_gets_a_profile_8_1_rpu_with_its_scene_data() {
        let light = StaticLight { max_display: 1000, min_display: 50, max_cll: 900, max_fall: 300 };
        let mut conv = Hdr10PlusToDv::default();
        let first = conv.add_rpu(&unit(&[&hdr10plus_sei(4_000, 600), SLICE]), &light).expect("added");
        let nals = nal_units(&first);
        assert_eq!(nals.len(), 3);
        assert_eq!(nal_type(nals[2]), Some(NAL_RPU));
        let rpu = DoviRpu::parse_unspec62_nalu(nals[2]).unwrap();
        assert_eq!(rpu.dovi_profile, 8);
        assert_eq!(l1_of(&rpu), (0, nits_to_pq_12_bit(400.0), nits_to_pq_12_bit(60.0)));
        assert_eq!(rpu.vdr_dm_data.as_ref().unwrap().scene_refresh_flag, 1);
        match rpu.vdr_dm_data.as_ref().unwrap().get_block(6) {
            Some(ExtMetadataBlock::Level6(b)) => assert_eq!((b.max_content_light_level, b.max_frame_average_light_level), (900, 300)),
            _ => panic!("no level 6"),
        }
        // the same scene's next frame (no SEI) keeps the scene's data, with no cut
        let next = conv.add_rpu(&unit(&[SLICE]), &light).unwrap();
        let rpu = DoviRpu::parse_unspec62_nalu(nal_units(&next)[1]).unwrap();
        assert_eq!(l1_of(&rpu).1, nits_to_pq_12_bit(400.0));
        assert_eq!(rpu.vdr_dm_data.as_ref().unwrap().scene_refresh_flag, 0);
        // a new scene is a cut
        let cut = conv.add_rpu(&unit(&[&hdr10plus_sei(8_000, 900), SLICE]), &light).unwrap();
        let rpu = DoviRpu::parse_unspec62_nalu(nal_units(&cut)[2]).unwrap();
        assert_eq!(rpu.vdr_dm_data.as_ref().unwrap().scene_refresh_flag, 1);
        // a frame that has an RPU already is left alone
        assert!(conv.add_rpu(&cut, &light).is_none());
    }

    #[test]
    fn plain_hdr10_frames_get_the_static_light_levels() {
        let light = StaticLight { max_display: 4000, min_display: 50, max_cll: 0, max_fall: 0 };
        let out = Hdr10PlusToDv::default().add_rpu(&unit(&[SLICE]), &light).unwrap();
        let rpu = DoviRpu::parse_unspec62_nalu(nal_units(&out)[1]).unwrap();
        assert_eq!(l1_of(&rpu), (0, nits_to_pq_12_bit(4000.0), nits_to_pq_12_bit(1000.0)));
    }
    #[test]
    fn dolby_vision_frames_get_an_hdr10plus_sei_from_their_level_1() {
        let light = StaticLight { max_display: 1000, min_display: 50, max_cll: 900, max_fall: 300 };
        let file = &include_bytes!("../tests/data/fel_orig.bin")[..];
        let rpu = rpu_nal(file);
        let l1 = l1_of(&DoviRpu::parse_unspec62_nalu(&rpu).unwrap());
        let mut conv = DvToHdr10Plus::default();
        let out = conv.add_sei(&unit(&[SLICE, EL, &rpu]), &light).expect("converted");
        let nals = nal_units(&out);
        // the SEI before the slice; the RPU and the enhancement layer gone
        assert_eq!(nals.len(), 2);
        assert_eq!(nal_type(nals[0]), Some(NAL_SEI_PREFIX));
        assert_eq!(nals[1], SLICE);
        let meta = hdr10plus_of(nals[0]).expect("HDR10+ read back");
        meta.validate().expect("valid HDR10+");
        let peak = (dolby_vision::utils::pq_to_nits(l1.1 as f64 / 4095.0) * 10.0).round() as u32;
        assert_eq!(meta.maxscl, [peak, peak, peak]);
        assert!(meta.average_maxrgb <= peak);
        let values = hdr10plus::metadata::DistributionMaxRgb::distribution_values(&meta.distribution_maxrgb);
        assert!(values.windows(2).all(|w| w[0] <= w[1]), "percentiles rise: {values:?}");
        assert!(!meta.tone_mapping_flag);
        // and back: the same scene's level 1 within a code or two
        let (_, max, avg) = level1_of(&meta);
        assert!((max as i32 - l1.1 as i32).abs() <= 2 && (avg as i32 - l1.2.clamp(l1.0, l1.1) as i32).abs() <= 2, "{:?} vs {:?}", (max, avg), l1);
        // the next frame with no RPU keeps the shot's data; a frame with HDR10+ already, and plain HEVC, are left alone
        let next = conv.add_sei(&unit(&[SLICE]), &light).unwrap();
        assert_eq!(hdr10plus_of(nal_units(&next)[0]).unwrap().maxscl[0], peak);
        assert!(conv.add_sei(&out, &light).is_none());
        assert!(DvToHdr10Plus::default().add_sei(&unit(&[SLICE]), &light).is_none());
    }

    #[test]
    fn hdr10plus_from_level_1_is_valid_for_any_shot() {
        for l1 in [(0, 0, 0), (0, 4095, 4095), (62, 3079, 1229), (100, 50, 3000), (0, 2081, 0)] {
            let meta = hdr10plus_from_level1(l1);
            meta.validate().unwrap_or_else(|e| panic!("{l1:?}: {e}"));
            let sei = super::hdr10plus_sei(&meta).expect("written");
            assert_eq!(hdr10plus_of(&sei).unwrap().maxscl, meta.maxscl);
        }
    }
}
