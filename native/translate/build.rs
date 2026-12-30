//! On Android nothing may be left for the box to find: a name missing from the library (one of the C++ library's, say)
//! fails the build here instead of the app's loading of it there.
fn main() {
    println!("cargo::rerun-if-changed=build.rs");
    if std::env::var("CARGO_CFG_TARGET_OS").as_deref() == Ok("android") {
        println!("cargo::rustc-link-arg-cdylib=-Wl,--no-undefined");
    }
}
