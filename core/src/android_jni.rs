use std::sync::{Arc, Mutex, OnceLock};

use jni::objects::{GlobalRef, JByteArray, JClass, JObject, JString, JValue};
use jni::sys::{jboolean, jint, jstring, JNI_FALSE, JNI_TRUE};
use jni::{JNIEnv, JavaVM};
use log::LevelFilter;
use tokio::runtime::Runtime;

use crate::bypass::PlatformCallback;
use crate::config::DpiConfig;
use crate::engine::VpnEngine;
use crate::tester::{run_diagnostics, run_fast_auto_tune};

static LOGGER_INIT: OnceLock<()> = OnceLock::new();
static RUNTIME: OnceLock<Runtime> = OnceLock::new();
static ENGINE: OnceLock<Mutex<Option<Arc<VpnEngine>>>> = OnceLock::new();

fn ensure_logger() {
    LOGGER_INIT.get_or_init(|| {
        android_logger::init_once(
            android_logger::Config::default()
                .with_max_level(LevelFilter::Info)
                .with_tag("Kostebek-Core"),
        );
    });
}

fn runtime() -> &'static Runtime {
    RUNTIME.get_or_init(|| {
        tokio::runtime::Builder::new_multi_thread()
            .worker_threads(4)
            .enable_all()
            .build()
            .expect("tokio runtime")
    })
}

fn engine_slot() -> &'static Mutex<Option<Arc<VpnEngine>>> {
    ENGINE.get_or_init(|| Mutex::new(None))
}

struct JniCallback {
    jvm: JavaVM,
    obj: GlobalRef,
}

impl PlatformCallback for JniCallback {
    fn protect_socket(&self, fd: i32) -> bool {
        let mut env = match self.jvm.attach_current_thread() {
            Ok(e) => e,
            Err(_) => return false,
        };
        match env.call_method(&self.obj, "protectSocket", "(I)Z", &[JValue::Int(fd)]) {
            Ok(v) => v.z().unwrap_or(false),
            Err(_) => {
                let _ = env.exception_clear();
                false
            }
        }
    }

    fn resolve_doh(&self, query: &[u8], provider_url: &str) -> Option<Vec<u8>> {
        let mut env = self.jvm.attach_current_thread().ok()?;
        let j_bytes = env.byte_array_from_slice(query).ok()?;
        let j_url = env.new_string(provider_url).ok()?;
        let val = env
            .call_method(
                &self.obj,
                "resolveDoh",
                "([BLjava/lang/String;)[B",
                &[JValue::Object(&j_bytes), JValue::Object(&j_url)],
            )
            .ok();
        let val = match val {
            Some(v) => v,
            None => {
                let _ = env.exception_clear();
                return None;
            }
        };
        let obj = val.l().ok()?;
        if obj.is_null() {
            return None;
        }
        let arr: JByteArray = obj.into();
        env.convert_byte_array(arr).ok()
    }
}

fn read_jstring(env: &mut JNIEnv, s: JString) -> Option<String> {
    if s.is_null() {
        return None;
    }
    env.get_string(&s).ok().map(|js| js.into())
}

fn make_platform_cb(env: &mut JNIEnv, callback: JObject) -> Option<Arc<dyn PlatformCallback>> {
    let jvm = env.get_java_vm().ok()?;
    let global_cb = env.new_global_ref(callback).ok()?;
    Some(Arc::new(JniCallback { jvm, obj: global_cb }))
}

#[no_mangle]
pub extern "system" fn Java_com_kostebek_dpi_net_NativeBridge_nativeStart(
    mut env: JNIEnv,
    _class: JClass,
    tun_fd: jint,
    config_json: JString,
    network_type: jint,
    callback: JObject,
) -> jboolean {
    ensure_logger();

    let cfg_str = read_jstring(&mut env, config_json).unwrap_or_default();
    let cfg: DpiConfig = serde_json::from_str(&cfg_str).unwrap_or_default();

    let platform_cb = match make_platform_cb(&mut env, callback) {
        Some(cb) => cb,
        None => return JNI_FALSE,
    };

    let prev = engine_slot().lock().ok().and_then(|mut g| g.take());
    if let Some(old) = prev {
        runtime().block_on(old.stop());
    }

    let net_u8 = network_type.clamp(0, 255) as u8;
    match runtime().block_on(VpnEngine::start(tun_fd, cfg, net_u8, platform_cb)) {
        Ok(engine) => {
            if let Ok(mut g) = engine_slot().lock() {
                *g = Some(engine);
            }
            JNI_TRUE
        }
        Err(err) => {
            log::error!("Failed to start VpnEngine: {err}");
            JNI_FALSE
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_kostebek_dpi_net_NativeBridge_nativeStop(
    _env: JNIEnv,
    _class: JClass,
) {
    let existing = engine_slot().lock().ok().and_then(|mut g| g.take());
    if let Some(engine) = existing {
        runtime().block_on(engine.stop());
    }
}

#[no_mangle]
pub extern "system" fn Java_com_kostebek_dpi_net_NativeBridge_nativeUpdateConfig(
    mut env: JNIEnv,
    _class: JClass,
    config_json: JString,
    network_type: jint,
) {
    let cfg_str = read_jstring(&mut env, config_json).unwrap_or_default();
    let cfg: DpiConfig = serde_json::from_str(&cfg_str).unwrap_or_default();
    let net_u8 = network_type.clamp(0, 255) as u8;
    if let Ok(g) = engine_slot().lock() {
        if let Some(ref engine) = *g {
            engine.update_config(cfg, net_u8);
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_kostebek_dpi_net_NativeBridge_nativeOnNetworkChanged(
    mut env: JNIEnv,
    _class: JClass,
    config_json: JString,
    network_type: jint,
) {
    let cfg_str = read_jstring(&mut env, config_json).unwrap_or_default();
    let cfg: DpiConfig = serde_json::from_str(&cfg_str).unwrap_or_default();
    let net_u8 = network_type.clamp(0, 255) as u8;
    if let Ok(g) = engine_slot().lock() {
        if let Some(ref engine) = *g {
            engine.on_network_changed(cfg, net_u8);
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_kostebek_dpi_net_NativeBridge_nativeGetStatsJson(
    env: JNIEnv,
    _class: JClass,
) -> jstring {
    let json = engine_slot()
        .lock()
        .ok()
        .and_then(|g| g.as_ref().map(|e| e.stats().to_json()))
        .unwrap_or_else(|| "{}".to_string());
    env.new_string(json)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_kostebek_dpi_net_NativeBridge_nativeRunDiagnostics(
    mut env: JNIEnv,
    _class: JClass,
    targets_json: JString,
    config_json: JString,
    callback: JObject,
) -> jstring {
    ensure_logger();

    let targets_str = read_jstring(&mut env, targets_json).unwrap_or_else(|| "[]".to_string());
    let targets: Vec<String> = serde_json::from_str(&targets_str).unwrap_or_default();
    let cfg_str = read_jstring(&mut env, config_json).unwrap_or_default();
    let cfg: DpiConfig = serde_json::from_str(&cfg_str).unwrap_or_default();

    let platform_cb = match make_platform_cb(&mut env, callback) {
        Some(cb) => cb,
        None => return std::ptr::null_mut(),
    };

    let report = runtime().block_on(run_diagnostics(targets, cfg, platform_cb));
    let json = serde_json::to_string(&report).unwrap_or_else(|_| "{}".to_string());
    env.new_string(json)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_kostebek_dpi_net_NativeBridge_nativeAutoTune(
    mut env: JNIEnv,
    _class: JClass,
    config_json: JString,
    callback: JObject,
) -> jstring {
    ensure_logger();

    let cfg_str = read_jstring(&mut env, config_json).unwrap_or_default();
    let cfg: DpiConfig = serde_json::from_str(&cfg_str).unwrap_or_default();

    let platform_cb = match make_platform_cb(&mut env, callback) {
        Some(cb) => cb,
        None => return std::ptr::null_mut(),
    };

    let result = runtime().block_on(run_fast_auto_tune(cfg, platform_cb));
    let json = serde_json::to_string(&result).unwrap_or_else(|_| "{}".to_string());
    env.new_string(json)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}
