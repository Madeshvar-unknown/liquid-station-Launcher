use jni::sys::{jobject, JNIEnv};
use std::{
    ffi::{c_char, c_void},
    io::Cursor,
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

pub struct Background {
    pub width: i32,
    pub height: i32,
    pub rgba: bool,
    pub pixels: Vec<u8>,
}

pub unsafe fn load(env: *mut JNIEnv, manager: jobject) -> Result<Background, String> {
    let manager = AAssetManager_fromJava(env, manager);
    if manager.is_null() {
        return Err("No Android asset manager".into());
    }
    const AASSET_MODE_BUFFER: i32 = 3;
    let raw = AAssetManager_open(manager, c"station_bg.png".as_ptr(), AASSET_MODE_BUFFER);
    if raw.is_null() {
        return Err("Missing station_bg.png".into());
    }
    let asset = Asset(raw);
    let len = AAsset_getLength64(asset.0);
    let ptr = AAsset_getBuffer(asset.0);
    if ptr.is_null() || len <= 0 {
        return Err("Cannot read station_bg.png".into());
    }
    // The Java local reference and native asset both outlive PNG decoding.
    decode(slice::from_raw_parts(ptr, len as usize))
}

fn decode(bytes: &[u8]) -> Result<Background, String> {
    let mut decoder = png::Decoder::new(Cursor::new(bytes));
    decoder.set_transformations(png::Transformations::normalize_to_color8());
    let mut reader = decoder.read_info().map_err(|e| format!("PNG header error: {e}"))?;
    let mut pixels = vec![0; reader.output_buffer_size().ok_or("Invalid PNG size")?];
    let info = reader.next_frame(&mut pixels).map_err(|e| format!("PNG decode error: {e}"))?;
    if info.width == 0 || info.height == 0 {
        return Err("station_bg.png decoded with zero dimensions".into());
    }
    pixels.truncate(info.buffer_size());
    let rgba = match info.color_type {
        png::ColorType::Rgb => false,
        png::ColorType::Rgba => true,
        _ => return Err("Expected RGB or RGBA station artwork".into()),
    };
    Ok(Background {
        width: info.width as i32,
        height: info.height as i32,
        rgba,
        pixels,
    })
}
