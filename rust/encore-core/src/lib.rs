//! encore's native core: the byte and text work the app used to do in Java (and, for animated covers and
//! artist logos, in the WebView's JavaScript). Pure functions, no I/O: the Kotlin side downloads and decodes,
//! this side reads and rewrites. The JNI glue lives in the `encore-jni` crate.

pub mod b64;
pub mod cenc;
pub mod clip;
pub mod field;
pub mod hls;
pub mod logo;
pub mod url;
