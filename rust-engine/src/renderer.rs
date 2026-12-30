use crate::{
    android_log,
    asset::Assets,
    governor::Governor,
};
use std::{ffi::c_void, time::Instant};

#[allow(
    unused_imports,
    dead_code,
    non_upper_case_globals,
    clippy::upper_case_acronyms
)]
mod gl {
    include!(concat!(env!("OUT_DIR"), "/gles.rs"));
}

#[link(name = "EGL")]
extern "C" {
    fn eglGetCurrentDisplay() -> *mut c_void;
    fn eglGetCurrentSurface(which: i32) -> *mut c_void;
    fn eglSwapBuffers(display: *mut c_void, surface: *mut c_void) -> u32;
    fn eglGetError() -> i32;
}

// Linear RGBA ASTC formats.
const GL_COMPRESSED_RGBA_ASTC_4X4_KHR: u32 = 0x93B0;
const GL_COMPRESSED_RGBA_ASTC_6X6_KHR: u32 = 0x93B4;
const LUT_SIZE: i32 = 256;
// Small signed coastline distance band, baked from the fixed station artwork.
const WATER_MASK: &[u8; 540 * 128] = include_bytes!("water_mask.raw");

unsafe fn shader(kind: u32, source: &str) -> Result<u32, String> {
    let id = gl::CreateShader(kind);
    gl::ShaderSource(id, 1, &source.as_ptr().cast(), &(source.len() as i32));
    gl::CompileShader(id);
    let mut ok = 0;
    gl::GetShaderiv(id, gl::COMPILE_STATUS, &mut ok);
    if ok == 0 {
        let mut log = [0u8; 1024];
        let mut len = 0;
        gl::GetShaderInfoLog(id, log.len() as i32, &mut len, log.as_mut_ptr().cast());
        gl::DeleteShader(id);
        return Err(format!(
            "Compile: {}",
            String::from_utf8_lossy(&log[..len as usize])
        ));
    }
    Ok(id)
}

unsafe fn program(vertex: &str, fragment: &str) -> Result<u32, String> {
    let id = gl::CreateProgram();
    for stage in [
        shader(gl::VERTEX_SHADER, vertex)?,
        shader(gl::FRAGMENT_SHADER, fragment)?,
    ] {
        gl::AttachShader(id, stage);
        gl::DeleteShader(stage);
    }
    gl::LinkProgram(id);
    let mut ok = 0;
    gl::GetProgramiv(id, gl::LINK_STATUS, &mut ok);
    if ok == 0 {
        let mut log = [0u8; 1024];
        let mut len = 0;
        gl::GetProgramInfoLog(id, log.len() as i32, &mut len, log.as_mut_ptr().cast());
        gl::DeleteProgram(id);
        return Err(format!(
            "Link: {}",
            String::from_utf8_lossy(&log[..len as usize])
        ));
    }
    Ok(id)
}

unsafe fn loc(prog: u32, name: &std::ffi::CStr) -> i32 {
    gl::GetUniformLocation(prog, name.as_ptr())
}

unsafe fn set_sampler(prog: u32, name: &std::ffi::CStr, unit: i32) {
    let location = loc(prog, name);
    if location >= 0 {
        gl::Uniform1i(location, unit);
    }
}

unsafe fn check_error(context: &str) -> Result<(), String> {
    let error = gl::GetError();
    if error != gl::NO_ERROR {
        android_log::error(&format!("{context}: GL error {error:#x}"));
        return Err(format!("{context}: GL error {error:#x}"));
    }
    Ok(())
}

unsafe fn bind_unit(unit: u32, texture: u32) {
    gl::ActiveTexture(gl::TEXTURE0 + unit);
    gl::BindTexture(gl::TEXTURE_2D, texture);
}

unsafe fn make_texture(unit: u32, wrap: u32) -> u32 {
    let mut texture = 0;
    gl::GenTextures(1, &mut texture);
    bind_unit(unit, texture);
    for key in [gl::TEXTURE_WRAP_S, gl::TEXTURE_WRAP_T] {
        gl::TexParameteri(gl::TEXTURE_2D, key, wrap as i32);
    }
    for key in [gl::TEXTURE_MIN_FILTER, gl::TEXTURE_MAG_FILTER] {
        gl::TexParameteri(gl::TEXTURE_2D, key, gl::LINEAR as i32);
    }
    gl::TexParameteri(gl::TEXTURE_2D, gl::TEXTURE_MAX_LEVEL, 0);
    gl::PixelStorei(gl::UNPACK_ALIGNMENT, 1);
    texture
}

// The wave origins stay in artwork coordinates as the launcher scrolls.
#[derive(Clone, Copy)]
struct Splash {
    origin: [f32; 2],
    start: Instant,
    strength: f32,
}

pub struct Renderer {
    display: *mut c_void,
    surface: *mut c_void,
    static_prog: u32,
    glass_count: i32,
    glass_rects: i32,
    glass_radii: i32,
    viewport: i32,
    ripple_origin: i32,
    ripple_t: i32,
    ripple_start: Option<Instant>,
    viewport_size: [f32; 2],
    crop: [f32; 2],
    scroll: f32,
    splash_count: i32,
    splash_data: i32,
    splashes: [Option<Splash>; 4],
    petals: u32,
    station_tex: u32,
    water_tex: u32,
    caustics_tex: u32,
    clouds_tex: u32,
    water_mask_tex: u32,
    aspect: f32,
    s_time: i32,
    s_scroll: i32,
    s_crop: i32,
    petal_time: i32,
    petal_viewport: i32,
    time: f64,
    time_frames: u32,
    pub governor: Governor,
}

impl Renderer {
    // All GL calls run on the engine's own thread, with its private EGL context current.
    pub unsafe fn new(assets: Assets, width: i32, height: i32) -> Result<Self, String> {
        let station = &assets.station;
        let station_format = match (station.block_x, station.block_y) {
            (4, 4) => GL_COMPRESSED_RGBA_ASTC_4X4_KHR,
            (6, 6) => GL_COMPRESSED_RGBA_ASTC_6X6_KHR,
            (x, y) => return Err(format!("Unsupported station ASTC block size {x}x{y}")),
        };
        let vert = include_str!("background.vert");
        let fragment = concat!(
            include_str!("static.frag"), "\n",
            include_str!("water.frag"), "\n",
            include_str!("glass.glsl")
        );
        let static_prog = program(vert, fragment)?;
        let petals = match program(include_str!("petals.vert"), include_str!("petals.frag")) {
            Ok(p) => p,
            Err(e) => {
                gl::DeleteProgram(static_prog);
                return Err(e);
            }
        };
        while gl::GetError() != gl::NO_ERROR {}

        // Station artwork: direct ASTC upload, no mipmaps.
        let station_tex = make_texture(0, gl::CLAMP_TO_EDGE);
        gl::CompressedTexImage2D(
            gl::TEXTURE_2D,
            0,
            station_format,
            station.width,
            station.height,
            0,
            station.payload.len() as i32,
            station.payload.as_ptr().cast(),
        );
        if let Err(e) = check_error("station_bg.astc upload") {
            gl::DeleteTextures(1, &station_tex);
            gl::DeleteProgram(static_prog);
            gl::DeleteProgram(petals);
            return Err(e);
        }

        // Baked LUTs: tight-packed rows, repeat-wrapped for tileable scrolling.
        let water_tex = make_texture(1, gl::REPEAT);
        gl::TexImage2D(
            gl::TEXTURE_2D, 0, gl::RG8 as i32, LUT_SIZE, LUT_SIZE, 0,
            gl::RG, gl::UNSIGNED_BYTE, assets.water_normal.as_ptr().cast(),
        );
        check_error("water_normal.raw upload")?;
        let caustics_tex = make_texture(2, gl::REPEAT);
        gl::TexImage2D(
            gl::TEXTURE_2D, 0, gl::R8 as i32, LUT_SIZE, LUT_SIZE, 0,
            gl::RED, gl::UNSIGNED_BYTE, assets.caustics.as_ptr().cast(),
        );
        check_error("caustics.raw upload")?;
        let clouds_tex = make_texture(3, gl::REPEAT);
        gl::TexImage2D(
            gl::TEXTURE_2D, 0, gl::R8 as i32, LUT_SIZE, LUT_SIZE, 0,
            gl::RED, gl::UNSIGNED_BYTE, assets.clouds.as_ptr().cast(),
        );
        check_error("clouds.raw upload")?;
        // LOW RAM NEAR ZERO BATTERY: a single 67.5 KiB, read-only R8 mask.
        // No extra render pass, dynamic simulation buffer or per-frame upload.
        let water_mask_tex = make_texture(4, gl::CLAMP_TO_EDGE);
        gl::TexImage2D(
            gl::TEXTURE_2D, 0, gl::R8 as i32, 540, 128, 0,
            gl::RED, gl::UNSIGNED_BYTE, WATER_MASK.as_ptr().cast(),
        );
        check_error("water_mask.raw upload")?;

        gl::UseProgram(static_prog);
        set_sampler(static_prog, c"station", 0);
        set_sampler(static_prog, c"clouds", 3);
        set_sampler(static_prog, c"water_normal", 1);
        set_sampler(static_prog, c"caustics", 2);
        set_sampler(static_prog, c"water_mask", 4);
        gl::BlendFuncSeparate(
            gl::SRC_ALPHA,
            gl::ONE_MINUS_SRC_ALPHA,
            gl::ONE,
            gl::ONE_MINUS_SRC_ALPHA,
        );

        const EGL_DRAW: i32 = 0x3059;
        let mut renderer = Self {
            display: eglGetCurrentDisplay(),
            surface: eglGetCurrentSurface(EGL_DRAW),
            static_prog,
            glass_count: loc(static_prog, c"u_glass_count"),
            glass_rects: loc(static_prog, c"u_glass_rects[0]"),
            glass_radii: loc(static_prog, c"u_glass_radii[0]"),
            viewport: loc(static_prog, c"u_viewport"),
            ripple_origin: loc(static_prog, c"u_ripple_origin"),
            ripple_t: loc(static_prog, c"u_ripple_t"),
            ripple_start: None,
            viewport_size: [1.0; 2],
            crop: [1.0; 2],
            scroll: 0.5,
            splash_count: loc(static_prog, c"u_splash_count"),
            splash_data: loc(static_prog, c"u_splashes[0]"),
            splashes: [None; 4],
            petals,
            station_tex,
            water_tex,
            caustics_tex,
            clouds_tex,
            water_mask_tex,
            aspect: station.width as f32 / station.height as f32,
            s_time: loc(static_prog, c"time"),
            s_scroll: loc(static_prog, c"scroll"),
            s_crop: loc(static_prog, c"crop"),
            petal_time: loc(petals, c"time"),
            petal_viewport: loc(petals, c"viewport"),
            time: 0.0,
            time_frames: 0,
            governor: Governor::default(),
        };
        renderer.resize(width, height);
        check_error("GL initialization")?;
        Ok(renderer)
    }

    pub unsafe fn resize(&mut self, width: i32, height: i32) {
        gl::Viewport(0, 0, width, height);
        let (w, h) = (width as f32, height as f32);
        self.viewport_size = [w, h];
        let ratio = w / h / self.aspect;
        let x = ratio.min(0.976);
        gl::UseProgram(self.static_prog);
        gl::Uniform2f(self.viewport, w, h);
        self.crop = [x, x / ratio];
        gl::Uniform2f(self.s_crop, self.crop[0], self.crop[1]);
        gl::UseProgram(self.petals);
        gl::Uniform2f(self.petal_viewport, w, h);
    }

    pub unsafe fn set_glass(&self, zones: &[f32; 20]) {
        // Empty rectangles terminate the packed list. The last four values are radii.
        let count = zones[..16].chunks_exact(4)
            .take_while(|r| r[2] > r[0] && r[3] > r[1]).count() as i32;
        gl::UseProgram(self.static_prog);
        gl::Uniform1i(self.glass_count, count);
        if count > 0 {
            gl::Uniform4fv(self.glass_rects, count, zones.as_ptr());
            gl::Uniform1fv(self.glass_radii, count, zones[16..].as_ptr());
        }
    }

    fn splash(&mut self, x: f32, y: f32, now: Instant, dragging: bool) {
        // Match background.vert's screen-to-art transform with Android's top-left origin.
        let u = 0.5 + (x - 0.5) * self.crop[0] + (self.scroll - 0.5) * 0.024;
        let v = 0.5 + (y - 0.5) * self.crop[1];
        if !(0.0..=1.0).contains(&u) || !(1250.0 / 2400.0..=1.0).contains(&v) {
            return;
        }
        if dragging {
            if let Some(last) = self.splashes[0] {
                let dx = u - last.origin[0];
                let dy = (v - last.origin[1]) / self.aspect;
                if now.duration_since(last.start).as_millis() < 125 || dx * dx + dy * dy < 0.0016 {
                    return;
                }
            }
        }
        self.splashes.rotate_right(1);
        self.splashes[0] = Some(Splash {
            origin: [u, v],
            start: now,
            strength: if dragging { 0.44 } else { 1.0 },
        });
    }

    pub fn touch(&mut self, x: f32, y: f32, action: i32) {
        let now = Instant::now();
        self.governor.input(now);
        // ACTION_DOWN is already delivered by nativeRipple. Sample the drag separately.
        if action == 2 {
            self.splash(x / self.viewport_size[0], y / self.viewport_size[1], now, true);
        }
    }

    pub unsafe fn ripple(&mut self, x: f32, y: f32) {
        let now = Instant::now();
        self.governor.input(now);
        self.splash(x, y, now, false);
        self.ripple_start = Some(now);
        gl::UseProgram(self.static_prog);
        gl::Uniform2f(self.ripple_origin, x, y);
    }

    pub unsafe fn render(&mut self, delta: f32, offset: f32, reduced: bool) -> Result<(), String> {
        let dt = delta.clamp(0.0, 0.1);
        let prev_time = self.time;
        self.time = (self.time + dt as f64) % 3600.0;
        let now = Instant::now();
        if !self.governor.due(now, dt, offset, reduced) {
            return Ok(());
        }
        if dt > 0.0 {
            self.time_frames += 1;
            if self.time_frames == 1 || self.time_frames == 20 {
                android_log::info(&format!(
                    "u_time shared by static/water/petals += dt.clamp(0,0.1) = {dt:.4}s (raw {delta:.4}s); rendered frame {}: {prev_time:.4}s -> {:.4}s",
                    self.time_frames, self.time
                ));
            }
        }
        let t = self.time as f32;

        // Composite the entire wallpaper in one pass. Textures stay bound between frames.
        gl::UseProgram(self.static_prog);
        gl::Uniform1f(self.s_time, t);
        self.scroll = offset;
        gl::Uniform1f(self.s_scroll, offset);
        // Pack active disturbances on the stack. Idle frames skip the wave packet loop.
        let mut waves = [[0.0f32; 4]; 4];
        let mut count = 0;
        for splash in self.splashes.iter().flatten() {
            let age = now.duration_since(splash.start).as_secs_f32();
            if age >= 2.0 {
                break;
            }
            waves[count] = [splash.origin[0], splash.origin[1], age, splash.strength];
            count += 1;
        }
        gl::Uniform1i(self.splash_count, count as i32);
        if count > 0 {
            gl::Uniform4fv(self.splash_data, count as i32, waves[0].as_ptr());
        }
        if let Some(start) = self.ripple_start {
            let progress = now.duration_since(start).as_secs_f32() / 0.8;
            if progress >= 1.0 {
                self.ripple_start = None;
                gl::Uniform1f(self.ripple_t, 0.0);
            } else {
                gl::Uniform1f(self.ripple_t, progress.max(0.001));
            }
        }
        gl::DrawArrays(gl::TRIANGLES, 0, 3);

        gl::Enable(gl::BLEND);
        gl::UseProgram(self.petals);
        gl::Uniform1f(self.petal_time, t);
        gl::DrawArraysInstanced(gl::TRIANGLE_STRIP, 0, 4, 28);
        gl::Disable(gl::BLEND);

        if let Err(e) = check_error("frame draw") {
            android_log::error(&e);
        }
        if eglSwapBuffers(self.display, self.surface) == 0 {
            return Err(format!("EGL swap failed: {:#x}", eglGetError()));
        }
        Ok(())
    }
}

impl Drop for Renderer {
    fn drop(&mut self) {
        unsafe {
            gl::UseProgram(0);
            for tex in [self.station_tex, self.water_tex, self.caustics_tex, self.clouds_tex, self.water_mask_tex] {
                gl::DeleteTextures(1, &tex);
            }
            gl::DeleteProgram(self.static_prog);
            gl::DeleteProgram(self.petals);
        }
    }
}
