use jni::sys::{jobject, JNIEnv};
use std::{
    ffi::{c_char, c_void},
    slice,
};

#[link(name = "android")]
extern "C" {
    fn AAssetManager_fromJava(env: *mut JNIEnv, manager: jobject) -> *mut c_void;
    fn AAssetManager_open(manager: *mut c_void, name: *const c_char, mode: i32) -> *mut c_void;
    fn AAsset_getLength64(asset: *mut c_void) -> i64;
    fn AAsset_getBuffer(asset: *mut c_void) -> *const u8;
    fn AAsset_close(asset: *mut c_void);
}

struct Asset(*mut c_void);
impl Drop for Asset {
    fn drop(&mut self) {
        unsafe { AAsset_close(self.0) }
    }
}

/// Compressed station artwork: header-stripped ASTC payload plus its dimensions.
pub struct Background {
    pub width: i32,
    pub height: i32,
    pub block_x: u32,
    pub block_y: u32,
    pub payload: Vec<u8>,
}

pub struct Assets {
    pub station: Background,
    pub water_normal: Vec<u8>,
    pub caustics: Vec<u8>,
    pub clouds: Vec<u8>,
}

const LUT_SIZE: usize = 256;

unsafe fn read_asset(manager: *mut c_void, name: &str) -> Result<Vec<u8>, String> {
    let c_name = std::ffi::CString::new(name).map_err(|_| format!("Bad asset name {name}"))?;
    const AASSET_MODE_BUFFER: i32 = 3;
    let raw = AAssetManager_open(manager, c_name.as_ptr(), AASSET_MODE_BUFFER);
    if raw.is_null() {
        return Err(format!("Missing asset {name}"));
    }
    let asset = Asset(raw);
    let len = AAsset_getLength64(asset.0);
    let ptr = AAsset_getBuffer(asset.0);
    if ptr.is_null() || len <= 0 {
        return Err(format!("Cannot read asset {name}"));
    }
    Ok(slice::from_raw_parts(ptr, len as usize).to_vec())
}

fn parse_astc(bytes: &[u8]) -> Result<Background, String> {
    if bytes.len() < 16 {
        return Err("station_bg.astc shorter than its 16-byte header".into());
    }
    const MAGIC: [u8; 4] = [0x13, 0xAB, 0xA1, 0x5C];
    if bytes[0..4] != MAGIC {
        return Err("station_bg.astc has a bad ASTC magic".into());
    }
    let (bx, by, bz) = (bytes[4] as u32, bytes[5] as u32, bytes[6] as u32);
    if bx == 0 || by == 0 || bz != 1 {
        return Err(format!("station_bg.astc unsupported block size {bx}x{by}x{bz}"));
    }
    let dim = |i: usize| -> u32 {
        bytes[7 + i * 3] as u32
            + ((bytes[8 + i * 3] as u32) << 8)
            + ((bytes[9 + i * 3] as u32) << 16)
    };
    let (w, h) = (dim(0), dim(1));
    if w == 0 || h == 0 {
        return Err("station_bg.astc decoded with zero dimensions".into());
    }
    let blocks_x = w.div_ceil(bx);
    let blocks_y = h.div_ceil(by);
    let expected = (blocks_x as usize)
        .checked_mul(blocks_y as usize)
        .and_then(|n| n.checked_mul(16))
        .ok_or("station_bg.astc size overflow")?;
    if bytes.len() - 16 != expected {
        return Err(format!(
            "station_bg.astc payload length {} != expected {expected}",
            bytes.len() - 16
        ));
    }
    Ok(Background {
        width: w as i32,
        height: h as i32,
        block_x: bx,
        block_y: by,
        payload: bytes[16..].to_vec(),
    })
}

fn expect_len(name: &str, data: Vec<u8>, expected: usize) -> Result<Vec<u8>, String> {
    if data.len() != expected {
        return Err(format!("{name} length {} != expected {expected}", data.len()));
    }
    Ok(data)
}

pub unsafe fn load(env: *mut JNIEnv, manager: jobject) -> Result<Assets, String> {
    let manager = AAssetManager_fromJava(env, manager);
    if manager.is_null() {
        return Err("No Android asset manager".into());
    }
    let station = parse_astc(&read_asset(manager, "station_bg.astc")?)?;
    let water_normal = expect_len(
        "water_normal.raw",
        read_asset(manager, "water_normal.raw")?,
        LUT_SIZE * LUT_SIZE * 2,
    )?;
    let caustics = expect_len(
        "caustics.raw",
        read_asset(manager, "caustics.raw")?,
        LUT_SIZE * LUT_SIZE,
    )?;
    let clouds = expect_len(
        "clouds.raw",
        read_asset(manager, "clouds.raw")?,
        LUT_SIZE * LUT_SIZE,
    )?;
    Ok(Assets {
        station,
        water_normal,
        caustics,
        clouds,
    })
}
