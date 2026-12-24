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

// GL_COMPRESSED_RGBA_ASTC_6x6_KHR (not in the GLES 3.0 registry bindings).
const GL_COMPRESSED_RGBA_ASTC_6X6_KHR: u32 = 0x93B4;
const LUT_SIZE: i32 = 256;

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

pub struct Renderer {
    display: *mut c_void,
    surface: *mut c_void,
    static_prog: u32,
    water_prog: u32,
    branch_prog: u32,
    petals: u32,
    station_tex: u32,
    water_tex: u32,
    caustics_tex: u32,
    clouds_tex: u32,
    aspect: f32,
    s_time: i32,
    s_mode: i32,
    s_scroll: i32,
    s_crop: i32,
    w_time: i32,
    w_mode: i32,
    w_scroll: i32,
    w_crop: i32,
    b_time: i32,
    b_mode: i32,
    b_scroll: i32,
    b_crop: i32,
    b_cluster: i32,
    petal_time: i32,
    petal_viewport: i32,
    time: f64,
    pub governor: Governor,
}

impl Renderer {
    // All GL calls run on the engine's own thread, with its private EGL context current.
    pub unsafe fn new(assets: Assets, width: i32, height: i32) -> Result<Self, String> {
        let vert = include_str!("background.vert");
        let static_prog = program(vert, include_str!("static.frag"))?;
        let water_prog = match program(vert, include_str!("water.frag")) {
            Ok(p) => p,
            Err(e) => {
                gl::DeleteProgram(static_prog);
                return Err(e);
            }
        };
        let branch_prog = match program(vert, include_str!("branch.frag")) {
            Ok(p) => p,
            Err(e) => {
                gl::DeleteProgram(static_prog);
                gl::DeleteProgram(water_prog);
                return Err(e);
            }
        };
        let petals = match program(include_str!("petals.vert"), include_str!("petals.frag")) {
            Ok(p) => p,
            Err(e) => {
                gl::DeleteProgram(static_prog);
                gl::DeleteProgram(water_prog);
                gl::DeleteProgram(branch_prog);
                return Err(e);
            }
        };
        while gl::GetError() != gl::NO_ERROR {}

        // Station artwork: direct ASTC 6x6 upload, no mipmaps.
        let station = &assets.station;
        let station_tex = make_texture(0, gl::CLAMP_TO_EDGE);
        gl::CompressedTexImage2D(
            gl::TEXTURE_2D,
            0,
            GL_COMPRESSED_RGBA_ASTC_6X6_KHR,
            station.width,
            station.height,
            0,
            station.payload.len() as i32,
            station.payload.as_ptr().cast(),
        );
        if let Err(e) = check_error("station_bg.astc upload") {
            gl::DeleteTextures(1, &station_tex);
            gl::DeleteProgram(static_prog);
            gl::DeleteProgram(water_prog);
            gl::DeleteProgram(branch_prog);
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

        gl::UseProgram(static_prog);
        set_sampler(static_prog, c"station", 0);
        set_sampler(static_prog, c"clouds", 3);
        gl::UseProgram(water_prog);
        set_sampler(water_prog, c"station", 0);
        set_sampler(water_prog, c"water_normal", 1);
        set_sampler(water_prog, c"caustics", 2);
        gl::UseProgram(branch_prog);
        set_sampler(branch_prog, c"station", 0);
        gl::BlendFuncSeparate(
            gl::SRC_ALPHA,
            gl::ONE_MINUS_SRC_ALPHA,
            gl::ONE,
            gl::ONE_MINUS_SRC_ALPHA,
        );

        const EGL_DRAW: i32 = 0x3059;
        let renderer = Self {
            display: eglGetCurrentDisplay(),
            surface: eglGetCurrentSurface(EGL_DRAW),
            static_prog,
            water_prog,
            branch_prog,
            petals,
            station_tex,
            water_tex,
            caustics_tex,
            clouds_tex,
            aspect: station.width as f32 / station.height as f32,
            s_time: loc(static_prog, c"time"),
            s_mode: loc(static_prog, c"u_mode"),
            s_scroll: loc(static_prog, c"scroll"),
            s_crop: loc(static_prog, c"crop"),
            w_time: loc(water_prog, c"time"),
            w_mode: loc(water_prog, c"u_mode"),
            w_scroll: loc(water_prog, c"scroll"),
            w_crop: loc(water_prog, c"crop"),
            b_time: loc(branch_prog, c"time"),
            b_mode: loc(branch_prog, c"u_mode"),
            b_scroll: loc(branch_prog, c"scroll"),
            b_crop: loc(branch_prog, c"crop"),
            b_cluster: loc(branch_prog, c"u_cluster"),
            petal_time: loc(petals, c"time"),
            petal_viewport: loc(petals, c"viewport"),
            time: 0.0,
            governor: Governor::default(),
        };
        renderer.resize(width, height);
        check_error("GL initialization")?;
        Ok(renderer)
    }

    pub unsafe fn resize(&self, width: i32, height: i32) {
        gl::Viewport(0, 0, width, height);
        let (w, h) = (width as f32, height as f32);
        let ratio = w / h / self.aspect;
        let x = ratio.min(0.976);
        for (prog, crop_loc) in [
            (self.static_prog, self.s_crop),
            (self.water_prog, self.w_crop),
            (self.branch_prog, self.b_crop),
        ] {
            gl::UseProgram(prog);
            gl::Uniform2f(crop_loc, x, x / ratio);
        }
        gl::UseProgram(self.petals);
        gl::Uniform2f(self.petal_viewport, w, h);
    }

    pub unsafe fn render(&mut self, delta: f32, offset: f32, reduced: bool) -> Result<(), String> {
        let dt = delta.clamp(0.0, 0.1);
        self.time += dt as f64;
        if !self.governor.due(Instant::now(), dt, offset, reduced) {
            return Ok(());
        }
        let t = self.time as f32;

        // 1. Static station + drifting sky clouds (full quad, cheapest fragment).
        bind_unit(0, self.station_tex);
        gl::UseProgram(self.static_prog);
        gl::Uniform1f(self.s_time, t);
        gl::Uniform1i(self.s_mode, 0);
        gl::Uniform1f(self.s_scroll, offset);
        gl::DrawArrays(gl::TRIANGLES, 0, 3);

        gl::Enable(gl::BLEND);
        // 2. Contoured water strip with dual-scroll LUT ripples + caustics.
        bind_unit(1, self.water_tex);
        bind_unit(2, self.caustics_tex);
        bind_unit(0, self.station_tex);
        gl::UseProgram(self.water_prog);
        gl::Uniform1f(self.w_time, t);
        gl::Uniform1i(self.w_mode, 1);
        gl::Uniform1f(self.w_scroll, offset);
        gl::DrawArrays(gl::TRIANGLES, 0, 6);

        // 3. Five small branch sway meshes over the canopy.
        gl::UseProgram(self.branch_prog);
        gl::Uniform1f(self.b_time, t);
        gl::Uniform1i(self.b_mode, 2);
        gl::Uniform1f(self.b_scroll, offset);
        for cluster in 0..5 {
            gl::Uniform1i(self.b_cluster, cluster);
            gl::DrawArrays(gl::TRIANGLES, 0, 6);
        }

        // 4. Instanced falling petals.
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
            for tex in [self.station_tex, self.water_tex, self.caustics_tex, self.clouds_tex] {
                gl::DeleteTextures(1, &tex);
            }
            gl::DeleteProgram(self.static_prog);
            gl::DeleteProgram(self.water_prog);
            gl::DeleteProgram(self.branch_prog);
            gl::DeleteProgram(self.petals);
        }
    }
}
