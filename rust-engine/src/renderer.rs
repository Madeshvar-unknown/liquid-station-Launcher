use crate::{asset::Background, governor::Governor};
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
        return Err(format!(
            "Link: {}",
            String::from_utf8_lossy(&log[..len as usize])
        ));
    }
    Ok(id)
}

pub struct Renderer {
    display: *mut c_void,
    surface: *mut c_void,
    background: u32,
    petals: u32,
    texture: u32,
    aspect: f32,
    water_time: i32,
    petal_time: i32,
    scroll: i32,
    time: f64,
    pub governor: Governor,
}

impl Renderer {
    // All GL calls run on the engine's own thread, with its private EGL context current.
    pub unsafe fn new(image: Background, width: i32, height: i32) -> Result<Self, String> {
        let background = program(include_str!("background.vert"), include_str!("water.frag"))?;
        let petals = program(include_str!("petals.vert"), include_str!("petals.frag"))?;
        // Clear any stale GL error before uploading the station texture.
        while gl::GetError() != gl::NO_ERROR {}
        let mut texture = 0;
        gl::GenTextures(1, &mut texture);
        gl::ActiveTexture(gl::TEXTURE0);
        gl::BindTexture(gl::TEXTURE_2D, texture);
        for key in [gl::TEXTURE_WRAP_S, gl::TEXTURE_WRAP_T] {
            gl::TexParameteri(gl::TEXTURE_2D, key, gl::CLAMP_TO_EDGE as i32);
        }
        for key in [gl::TEXTURE_MIN_FILTER, gl::TEXTURE_MAG_FILTER] {
            gl::TexParameteri(gl::TEXTURE_2D, key, gl::LINEAR as i32);
        }
        gl::PixelStorei(gl::UNPACK_ALIGNMENT, 1);
        let format = if image.rgba { gl::RGBA } else { gl::RGB };
        gl::TexImage2D(
            gl::TEXTURE_2D,
            0,
            format as i32,
            image.width,
            image.height,
            0,
            format,
            gl::UNSIGNED_BYTE,
            image.pixels.as_ptr().cast(),
        );
        let upload_error = gl::GetError();
        if upload_error != gl::NO_ERROR {
            gl::DeleteTextures(1, &texture);
            gl::DeleteProgram(background);
            gl::DeleteProgram(petals);
            return Err(format!("Texture upload error {upload_error:#x}"));
        }
        gl::UseProgram(background);
        let station_loc = gl::GetUniformLocation(background, c"station".as_ptr());
        if station_loc >= 0 {
            gl::Uniform1i(station_loc, 0);
        }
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
            background,
            petals,
            texture,
            aspect: image.width as f32 / image.height as f32,
            water_time: gl::GetUniformLocation(background, c"time".as_ptr()),
            petal_time: gl::GetUniformLocation(petals, c"time".as_ptr()),
            scroll: gl::GetUniformLocation(background, c"scroll".as_ptr()),
            time: 0.0,
            governor: Governor::default(),
        };
        renderer.resize(width, height);
        let error = gl::GetError();
        if error != gl::NO_ERROR {
            return Err(format!("GL initialization error {error:#x}"));
        }
        Ok(renderer)
    }

    pub unsafe fn resize(&self, width: i32, height: i32) {
        gl::Viewport(0, 0, width, height);
        let (w, h) = (width as f32, height as f32);
        let ratio = w / h / self.aspect;
        let x = ratio.min(0.976);
        gl::UseProgram(self.background);
        gl::Uniform2f(
            gl::GetUniformLocation(self.background, c"crop".as_ptr()),
            x,
            x / ratio,
        );
        gl::UseProgram(self.petals);
        gl::Uniform2f(
            gl::GetUniformLocation(self.petals, c"viewport".as_ptr()),
            w,
            h,
        );
    }

    pub unsafe fn render(&mut self, delta: f32, offset: f32) -> Result<(), String> {
        self.time += delta.min(0.1) as f64;
        if !self.governor.due(Instant::now(), delta, offset) {
            return Ok(());
        }
        gl::ActiveTexture(gl::TEXTURE0);
        gl::BindTexture(gl::TEXTURE_2D, self.texture);
        gl::UseProgram(self.background);
        gl::Uniform1f(self.water_time, self.time as f32);
        gl::Uniform1f(self.scroll, offset);
        gl::DrawArrays(gl::TRIANGLES, 0, 3);
        gl::Enable(gl::BLEND);
        gl::UseProgram(self.petals);
        gl::Uniform1f(self.petal_time, self.time as f32);
        gl::DrawArraysInstanced(gl::TRIANGLE_STRIP, 0, 4, 28);
        gl::Disable(gl::BLEND);
        // Swap here so the existing void JNI contract never presents skipped vsyncs.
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
            gl::DeleteTextures(1, &self.texture);
            gl::DeleteProgram(self.background);
            gl::DeleteProgram(self.petals);
        }
    }
}
