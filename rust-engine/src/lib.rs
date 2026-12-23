mod asset;
mod governor;
mod renderer;

use jni::{
    objects::{JClass, JObject},
    sys::{jfloat, jint},
    JNIEnv,
};
use renderer::Renderer;
use std::{
    cell::RefCell,
    panic::{catch_unwind, AssertUnwindSafe},
    time::Instant,
};

#[cfg(target_os = "android")]
mod android_log {
    use std::ffi::{c_char, c_int, CString};

    const ANDROID_LOG_INFO: c_int = 4;
    const ANDROID_LOG_ERROR: c_int = 6;
    const TAG: &[u8] = b"StationGL\0";

    #[link(name = "log")]
    extern "C" {
        fn __android_log_write(prio: c_int, tag: *const c_char, text: *const c_char) -> c_int;
    }

    pub fn info(message: &str) {
        if let Ok(text) = CString::new(message.replace('\0', " ")) {
            unsafe {
                __android_log_write(ANDROID_LOG_INFO, TAG.as_ptr().cast(), text.as_ptr());
            }
        }
    }

    pub fn error(message: &str) {
        if let Ok(text) = CString::new(message.replace('\0', " ")) {
            unsafe {
                __android_log_write(ANDROID_LOG_ERROR, TAG.as_ptr().cast(), text.as_ptr());
            }
        }
    }
}

#[cfg(not(target_os = "android"))]
mod android_log {
    pub fn info(_message: &str) {}
    pub fn error(_message: &str) {}
}

// Wallpaper preview and the installed engine can coexist on separate EGL threads.
thread_local! {
    static ENGINE: RefCell<Option<Renderer>> = const { RefCell::new(None) };
}

#[no_mangle]
pub extern "system" fn Java_com_liquidstation_engine_NativeBridge_nativeInit(
    mut env: JNIEnv,
    _class: JClass,
    asset_manager: JObject,
    width: jint,
    height: jint,
) {
    let guarded = catch_unwind(AssertUnwindSafe(|| {
        let result = unsafe {
            asset::load(env.get_raw(), asset_manager.as_raw()).and_then(|image| {
                let fmt = if image.rgba { "RGBA" } else { "RGB" };
                let (w, h) = (image.width, image.height);
                let renderer = Renderer::new(image, width, height)?;
                android_log::info(&format!(
                    "Loaded and bound station_bg.png ({w}x{h} {fmt}) for viewport {width}x{height}"
                ));
                Ok(renderer)
            })
        };
        match result {
            Ok(renderer) => ENGINE.with(|slot| *slot.borrow_mut() = Some(renderer)),
            Err(message) => {
                android_log::error(&format!("nativeInit failed: {message}"));
                let _ = env.throw_new("java/lang/IllegalStateException", message);
            }
        }
    }));
    if guarded.is_err() {
        android_log::error("nativeInit panicked");
        let _ = env.throw_new("java/lang/IllegalStateException", "nativeInit panicked");
    }
}

#[no_mangle]
pub extern "system" fn Java_com_liquidstation_engine_NativeBridge_nativeResize(
    _env: JNIEnv,
    _class: JClass,
    width: jint,
    height: jint,
) {
    if catch_unwind(AssertUnwindSafe(|| {
        ENGINE.with(|slot| {
            if let Some(engine) = slot.borrow().as_ref() {
                unsafe { engine.resize(width, height) }
            }
        });
    }))
    .is_err()
    {
        android_log::error("nativeResize panicked");
    }
}

#[no_mangle]
pub extern "system" fn Java_com_liquidstation_engine_NativeBridge_nativeRender(
    mut env: JNIEnv,
    _class: JClass,
    delta_time_sec: jfloat,
    scroll_offset: jfloat,
    _drawer_progress: jfloat,
) {
    let guarded = catch_unwind(AssertUnwindSafe(|| {
        ENGINE.with(|slot| {
            if let Some(engine) = slot.borrow_mut().as_mut() {
                if let Err(message) = unsafe { engine.render(delta_time_sec, scroll_offset) } {
                    android_log::error(&format!("nativeRender failed: {message}"));
                    let _ = env.throw_new("java/lang/IllegalStateException", message);
                }
            }
        });
    }));
    if guarded.is_err() {
        android_log::error("nativeRender panicked");
        let _ = env.throw_new("java/lang/IllegalStateException", "nativeRender panicked");
    }
}

#[no_mangle]
pub extern "system" fn Java_com_liquidstation_engine_NativeBridge_nativeOnTouch(
    _env: JNIEnv,
    _class: JClass,
    _x: jfloat,
    _y: jfloat,
    _action: jint,
) {
    if catch_unwind(AssertUnwindSafe(|| {
        ENGINE.with(|slot| {
            if let Some(engine) = slot.borrow_mut().as_mut() {
                engine.governor.input(Instant::now());
            }
        });
    }))
    .is_err()
    {
        android_log::error("nativeOnTouch panicked");
    }
}

#[no_mangle]
pub extern "system" fn Java_com_liquidstation_engine_NativeBridge_nativeDestroy(
    _env: JNIEnv,
    _class: JClass,
) {
    if catch_unwind(AssertUnwindSafe(|| {
        ENGINE.with(|slot| {
            slot.borrow_mut().take();
        });
    }))
    .is_err()
    {
        android_log::error("nativeDestroy panicked");
    }
}
