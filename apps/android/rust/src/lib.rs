use jni::objects::{JClass, JString};
use jni::sys::{jint, jstring};
use jni::JNIEnv;
use std::fs::File;
use std::io::{Read, Write};
use std::net::TcpStream;
use std::time::Duration;

fn send_packet(host: String, port: jint, kind: u8, name: String, mut source: impl Read, size: u64) -> Result<(), String> {
    if port <= 0 || port > u16::MAX as jint { return Err("Invalid receiver port".into()); }
    let mut stream = TcpStream::connect((host.as_str(), port as u16)).map_err(|e| format!("Connection failed: {e}"))?;
    stream.set_nodelay(true).map_err(|e| e.to_string())?;
    stream.set_write_timeout(Some(Duration::from_secs(120))).map_err(|e| e.to_string())?;
    let name_bytes = name.as_bytes();
    if name_bytes.len() > u16::MAX as usize { return Err("File name is too long".into()); }
    stream.write_all(b"AGNW").map_err(|e| e.to_string())?;
    stream.write_all(&[kind]).map_err(|e| e.to_string())?;
    stream.write_all(&(name_bytes.len() as u16).to_be_bytes()).map_err(|e| e.to_string())?;
    stream.write_all(&size.to_be_bytes()).map_err(|e| e.to_string())?;
    stream.write_all(name_bytes).map_err(|e| e.to_string())?;
    let mut remaining = size;
    let mut buffer = vec![0u8; 256 * 1024];
    while remaining > 0 {
        let wanted = remaining.min(buffer.len() as u64) as usize;
        let count = source.read(&mut buffer[..wanted]).map_err(|e| e.to_string())?;
        if count == 0 { return Err("Source file ended before transfer completed".into()); }
        stream.write_all(&buffer[..count]).map_err(|e| e.to_string())?;
        remaining -= count as u64;
    }
    stream.flush().map_err(|e| e.to_string())
}

fn jstr(env: &mut JNIEnv, value: JString) -> Result<String, String> {
    env.get_string(&value).map(|s| s.into()).map_err(|e| e.to_string())
}
fn result_string(env: &mut JNIEnv, result: Result<(), String>) -> jstring {
    let message = result.err().unwrap_or_default();
    env.new_string(message).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_agniwar_app_NativeTransfer_sendFile(
    mut env: JNIEnv, _class: JClass, host: JString, port: jint, path: JString, name: JString
) -> jstring {
    let result = (|| {
        let host = jstr(&mut env, host)?;
        let path = jstr(&mut env, path)?;
        let name = jstr(&mut env, name)?;
        let mut file = File::open(&path).map_err(|e| format!("Cannot open file: {e}"))?;
        let size = file.metadata().map_err(|e| e.to_string())?.len();
        send_packet(host, port, 1, name, &mut file, size)
    })();
    result_string(&mut env, result)
}

#[no_mangle]
pub extern "system" fn Java_com_agniwar_app_NativeTransfer_sendMessage(
    mut env: JNIEnv, _class: JClass, host: JString, port: jint, message: JString
) -> jstring {
    let result = (|| {
        let host = jstr(&mut env, host)?;
        let message = jstr(&mut env, message)?;
        let bytes = message.into_bytes();
        send_packet(host, port, 2, String::new(), bytes.as_slice(), bytes.len() as u64)
    })();
    result_string(&mut env, result)
}
