use gl_generator::{Api, Fallbacks, Profile, Registry, StaticGenerator};
use std::{env, fs::File, path::PathBuf};

fn main() {
    let path = PathBuf::from(env::var_os("OUT_DIR").unwrap()).join("gles.rs");
    Registry::new(Api::Gles2, (3, 0), Profile::Core, Fallbacks::None, [])
        .write_bindings(StaticGenerator, &mut File::create(path).unwrap())
        .unwrap();
    println!("cargo:rustc-link-lib=GLESv3");
    println!("cargo:rerun-if-changed=build.rs");
}
