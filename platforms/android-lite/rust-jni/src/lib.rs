// MSIME Lite - JNI entrypoints for `io.github.penghuichou.msime.lite.engine.NativeEngine`.
// Licensed under GPL-3.0-only.

#![allow(non_snake_case)]

pub mod contacts_lexicon;
pub mod engine_bridge;
pub mod misread_lexicon;
pub mod mixed_lexicon;
pub mod s2t;
pub mod shuangpin_jianpin;

use jni::objects::{JClass, JString};
use jni::sys::{jboolean, jfloat, jint, jstring, JNI_TRUE};
use jni::JNIEnv;

use crate::engine_bridge::{EngineManager, EngineResponse};

static ENGINE: EngineManager = EngineManager::new();

fn to_jstring(env: &mut JNIEnv, resp: &EngineResponse) -> jstring {
    let json = serde_json::to_string(resp).unwrap_or_else(|e| {
        format!(
            "{{\"ok\":false,\"handled\":false,\"error\":\"json serialize error: {}\",\"state\":{{\"composing\":false,\"preedit\":\"\",\"editingText\":\"\",\"dedicatedEnglish\":false,\"scheme\":\"\",\"localMode\":\"none\",\"spellingSymbols\":\"\",\"rawAlnumJoinHint\":false,\"candidates\":[]}}}}",
            e
        )
    });
    match env.new_string(json) {
        Ok(s) => s.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

fn get_string(env: &mut JNIEnv, s: &JString) -> Result<String, String> {
    env.get_string(s)
        .map(|js| js.into())
        .map_err(|e| format!("invalid JNI string: {e}"))
}

#[no_mangle]
pub extern "system" fn Java_io_github_penghuichou_msime_lite_engine_NativeEngine_nativeInit(
    mut env: JNIEnv,
    _class: JClass,
    resources_dir: JString,
    user_data_dir: JString,
    cache_dir: JString,
    content_id: JString,
    config_json: JString,
) -> jstring {
    let resp = (|| -> Result<EngineResponse, String> {
        let res = get_string(&mut env, &resources_dir)?;
        let user = get_string(&mut env, &user_data_dir)?;
        let cache = get_string(&mut env, &cache_dir)?;
        let cid = get_string(&mut env, &content_id)?;
        let cfg = get_string(&mut env, &config_json)?;
        Ok(ENGINE.init(&res, &user, &cache, &cid, &cfg))
    })()
    .unwrap_or_else(|e| EngineResponse {
        ok: false,
        handled: false,
        commit: None,
        error: Some(e),
        state: Default::default(),
    });
    to_jstring(&mut env, &resp)
}

#[no_mangle]
pub extern "system" fn Java_io_github_penghuichou_msime_lite_engine_NativeEngine_nativeReconfigure(
    mut env: JNIEnv,
    _class: JClass,
    config_json: JString,
) -> jstring {
    let resp = match get_string(&mut env, &config_json) {
        Ok(cfg) => ENGINE.reconfigure(&cfg),
        Err(e) => EngineResponse {
            ok: false,
            handled: false,
            commit: None,
            error: Some(e),
            state: Default::default(),
        },
    };
    to_jstring(&mut env, &resp)
}

#[no_mangle]
pub extern "system" fn Java_io_github_penghuichou_msime_lite_engine_NativeEngine_nativeInputChar(
    mut env: JNIEnv,
    _class: JClass,
    ch: jint,
    shift_only: jboolean,
) -> jstring {
    let byte = (ch & 0x7f) as u8;
    let resp = ENGINE.input_char(byte, shift_only == JNI_TRUE);
    to_jstring(&mut env, &resp)
}

#[no_mangle]
pub extern "system" fn Java_io_github_penghuichou_msime_lite_engine_NativeEngine_nativeInputTouchChar(
    mut env: JNIEnv,
    _class: JClass,
    ch: jint,
    shift_only: jboolean,
    x: jfloat,
    y: jfloat,
) -> jstring {
    let byte = (ch & 0x7f) as u8;
    let resp = ENGINE.input_touch_char(byte, shift_only == JNI_TRUE, x, y);
    to_jstring(&mut env, &resp)
}

#[no_mangle]
pub extern "system" fn Java_io_github_penghuichou_msime_lite_engine_NativeEngine_nativeSetKeyGeometry(
    mut env: JNIEnv,
    _class: JClass,
    geometry_json: JString,
) -> jstring {
    let resp = match get_string(&mut env, &geometry_json) {
        Ok(json) => ENGINE.set_key_geometry(&json),
        Err(e) => EngineResponse {
            ok: false,
            handled: false,
            commit: None,
            error: Some(e),
            state: Default::default(),
        },
    };
    to_jstring(&mut env, &resp)
}

#[no_mangle]
pub extern "system" fn Java_io_github_penghuichou_msime_lite_engine_NativeEngine_nativePinCandidate(
    mut env: JNIEnv,
    _class: JClass,
    index: jint,
) -> jstring {
    let resp = if index < 0 {
        EngineResponse {
            ok: false,
            handled: false,
            commit: None,
            error: Some("negative candidate index".to_owned()),
            state: Default::default(),
        }
    } else {
        ENGINE.pin_candidate(index as usize)
    };
    to_jstring(&mut env, &resp)
}

#[no_mangle]
pub extern "system" fn Java_io_github_penghuichou_msime_lite_engine_NativeEngine_nativeRemoveCandidate(
    mut env: JNIEnv,
    _class: JClass,
    index: jint,
) -> jstring {
    let resp = if index < 0 {
        EngineResponse {
            ok: false,
            handled: false,
            commit: None,
            error: Some("negative candidate index".to_owned()),
            state: Default::default(),
        }
    } else {
        ENGINE.remove_candidate(index as usize)
    };
    to_jstring(&mut env, &resp)
}

#[no_mangle]
pub extern "system" fn Java_io_github_penghuichou_msime_lite_engine_NativeEngine_nativeBalancePairedPunctuation(
    _env: JNIEnv,
    _class: JClass,
    opening: jint,
) {
    ENGINE.balance_paired_punctuation((opening & 0x7f) as u8);
}

#[no_mangle]
pub extern "system" fn Java_io_github_penghuichou_msime_lite_engine_NativeEngine_nativeInputPunctuation(
    mut env: JNIEnv,
    _class: JClass,
    ch: jint,
) -> jstring {
    let byte = (ch & 0x7f) as u8;
    let resp = ENGINE.input_punctuation(byte);
    to_jstring(&mut env, &resp)
}

#[no_mangle]
pub extern "system" fn Java_io_github_penghuichou_msime_lite_engine_NativeEngine_nativeCommand(
    mut env: JNIEnv,
    _class: JClass,
    cmd_id: jint,
) -> jstring {
    let resp = ENGINE.command(cmd_id);
    to_jstring(&mut env, &resp)
}

#[no_mangle]
pub extern "system" fn Java_io_github_penghuichou_msime_lite_engine_NativeEngine_nativeSelectCandidate(
    mut env: JNIEnv,
    _class: JClass,
    index: jint,
) -> jstring {
    let resp = if index < 0 {
        EngineResponse {
            ok: false,
            handled: false,
            commit: None,
            error: Some("negative candidate index".to_owned()),
            state: Default::default(),
        }
    } else {
        ENGINE.select_candidate(index as usize)
    };
    to_jstring(&mut env, &resp)
}

#[no_mangle]
pub extern "system" fn Java_io_github_penghuichou_msime_lite_engine_NativeEngine_nativeSelectEdge(
    mut env: JNIEnv,
    _class: JClass,
    index: jint,
    first_char: jboolean,
) -> jstring {
    let resp = if index < 0 {
        EngineResponse {
            ok: false,
            handled: false,
            commit: None,
            error: Some("negative candidate index".to_owned()),
            state: Default::default(),
        }
    } else {
        ENGINE.select_edge(index as usize, first_char == JNI_TRUE)
    };
    to_jstring(&mut env, &resp)
}

#[no_mangle]
pub extern "system" fn Java_io_github_penghuichou_msime_lite_engine_NativeEngine_nativeFinishComposition(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    let resp = ENGINE.finish_composition();
    to_jstring(&mut env, &resp)
}

#[no_mangle]
pub extern "system" fn Java_io_github_penghuichou_msime_lite_engine_NativeEngine_nativeSetDedicatedEnglish(
    mut env: JNIEnv,
    _class: JClass,
    enabled: jboolean,
) -> jstring {
    let resp = ENGINE.set_dedicated_english(enabled == JNI_TRUE);
    to_jstring(&mut env, &resp)
}

#[no_mangle]
pub extern "system" fn Java_io_github_penghuichou_msime_lite_engine_NativeEngine_nativeEnterLocalMode(
    mut env: JNIEnv,
    _class: JClass,
    mode: JString,
) -> jstring {
    let resp = match get_string(&mut env, &mode) {
        Ok(m) => ENGINE.enter_local_mode(&m),
        Err(e) => EngineResponse {
            ok: false,
            handled: false,
            commit: None,
            error: Some(e),
            state: Default::default(),
        },
    };
    to_jstring(&mut env, &resp)
}

#[no_mangle]
pub extern "system" fn Java_io_github_penghuichou_msime_lite_engine_NativeEngine_nativeSyncContacts(
    mut env: JNIEnv,
    _class: JClass,
    names_json: JString,
) -> jstring {
    let resp = match get_string(&mut env, &names_json) {
        Ok(json) => ENGINE.sync_contacts(&json),
        Err(e) => EngineResponse {
            ok: false,
            handled: false,
            commit: None,
            error: Some(e),
            state: Default::default(),
        },
    };
    to_jstring(&mut env, &resp)
}

#[no_mangle]
pub extern "system" fn Java_io_github_penghuichou_msime_lite_engine_NativeEngine_nativeClearContacts(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    let resp = ENGINE.clear_contacts();
    to_jstring(&mut env, &resp)
}

#[no_mangle]
pub extern "system" fn Java_io_github_penghuichou_msime_lite_engine_NativeEngine_nativeResetContext(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    let resp = ENGINE.reset_context();
    to_jstring(&mut env, &resp)
}

#[no_mangle]
pub extern "system" fn Java_io_github_penghuichou_msime_lite_engine_NativeEngine_nativeGetState(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    let resp = ENGINE.get_state();
    to_jstring(&mut env, &resp)
}

#[no_mangle]
pub extern "system" fn Java_io_github_penghuichou_msime_lite_engine_NativeEngine_nativeExportUserDictionary(
    mut env: JNIEnv,
    _class: JClass,
    dest_path: JString,
) -> jstring {
    let resp = match get_string(&mut env, &dest_path) {
        Ok(dest) => ENGINE.export_user_dictionary(&dest),
        Err(e) => EngineResponse {
            ok: false,
            handled: false,
            commit: None,
            error: Some(e),
            state: Default::default(),
        },
    };
    to_jstring(&mut env, &resp)
}

#[no_mangle]
pub extern "system" fn Java_io_github_penghuichou_msime_lite_engine_NativeEngine_nativeImportUserDictionary(
    mut env: JNIEnv,
    _class: JClass,
    src_path: JString,
) -> jstring {
    let resp = match get_string(&mut env, &src_path) {
        Ok(src) => ENGINE.import_user_dictionary(&src),
        Err(e) => EngineResponse {
            ok: false,
            handled: false,
            commit: None,
            error: Some(e),
            state: Default::default(),
        },
    };
    to_jstring(&mut env, &resp)
}

#[no_mangle]
pub extern "system" fn Java_io_github_penghuichou_msime_lite_engine_NativeEngine_nativeShutdown(
    _env: JNIEnv,
    _class: JClass,
) {
    ENGINE.shutdown();
}

#[cfg(test)]
mod tests {
    use super::engine_bridge::LiteConfig;

    #[test]
    fn default_config_uses_xiaohe_shuangpin_and_direct_helpcode() {
        let cfg = LiteConfig::default();
        assert_eq!(cfg.scheme, "shuangpin");
        assert!(cfg.helpcode_enabled);
        assert_eq!(cfg.helpcode_schema, "xiaohe");
        assert!(cfg.direct_helpcode);
        assert!(cfg.direct_helpcode_slash);
        assert!(cfg.learning);
        assert!(cfg.mixed_emoji);
        assert!(cfg.mixed_symbol);
        assert!(cfg.misread_correction);
    }

    #[test]
    fn config_round_trips_camel_case_json() {
        let json = r#"{"scheme":"quanpin","helpcodeEnabled":true,"helpcodeSchema":"ziranma","directHelpcode":false,"mixedEmoji":false,"mixedSymbol":true,"misreadCorrection":false}"#;
        let cfg: LiteConfig = serde_json::from_str(json).expect("valid config json");
        assert_eq!(cfg.scheme, "quanpin");
        assert_eq!(cfg.helpcode_schema, "ziranma");
        assert!(!cfg.direct_helpcode);
        assert!(cfg.direct_helpcode_slash);
        assert!(!cfg.mixed_emoji);
        assert!(cfg.mixed_symbol);
        assert!(!cfg.misread_correction);
    }
}
