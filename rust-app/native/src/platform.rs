#[cfg(target_os = "android")]
mod android {
    use crate::{controller, finance as f, store::Store};
    use anyhow::{Context, Result};
    use jni::{
        objects::{GlobalRef, JByteArray, JClass, JObject, JString, JValue},
        sys::{jboolean, jint, jlong},
        JNIEnv, JavaVM,
    };
    use serde_json::{json, Value};
    use std::{
        path::{Path, PathBuf},
        sync::{Mutex, OnceLock},
    };

    struct Android {
        vm: JavaVM,
        class: GlobalRef,
    }

    static PLATFORM: OnceLock<Android> = OnceLock::new();
    static ALERT_UPDATES: Mutex<()> = Mutex::new(());
    const REVIEW_CHANNEL: &str = "transaction_review_alerts";
    const REVIEW_ALERT_ID: i32 = 506;
    const BILL_ALERT_ID: i32 = 507;
    const BUDGET_ALERT_ID: i32 = 508;
    const FEATURE_ALERT_IDS: [i32; 3] = [REVIEW_ALERT_ID, BILL_ALERT_ID, BUDGET_ALERT_ID];
    static CAN_GO_BACK: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(false);
    type Events = std::collections::HashMap<(String, String), (String, i64, i64)>;
    static EVENTS: std::sync::LazyLock<std::sync::Mutex<Events>> =
        std::sync::LazyLock::new(Default::default);

    #[no_mangle]
    pub fn android_main(app: slint::android::AndroidApp) {
        let result = (|| -> Result<()> {
            let vm = unsafe { JavaVM::from_raw(app.vm_as_ptr().cast())? };
            let class = {
                let mut env = vm.attach_current_thread()?;
                // NativeActivity owns this reference for the lifetime of android_main.
                let activity = unsafe { JObject::from_raw(app.activity_as_ptr().cast()) };
                let loader = env
                    .call_method(
                        &activity,
                        "getClassLoader",
                        "()Ljava/lang/ClassLoader;",
                        &[],
                    )?
                    .l()?;
                let name = env.new_string("vn.namtran.chitieu.AndroidBridge")?;
                let class = env
                    .call_method(
                        loader,
                        "loadClass",
                        "(Ljava/lang/String;)Ljava/lang/Class;",
                        &[JValue::Object(name.as_ref())],
                    )?
                    .l()?;
                env.new_global_ref(class)?
            };
            let _ = PLATFORM.set(Android { vm, class });
            let path = database_path(&call_string("databasesDir"))
                .context("Android database directory unavailable")?;
            std::fs::create_dir_all(path.parent().expect("database directory"))?;
            slint::android::init(app)?;
            controller::run(&path)
        })();
        if let Err(e) = result {
            eprintln!("Expense Rust: {e:#}");
        }
    }

    fn with_bridge<T>(
        operation: impl FnOnce(&mut JNIEnv<'_>, &JClass<'_>) -> jni::errors::Result<T>,
    ) -> Option<T> {
        let platform = PLATFORM.get()?;
        let mut env = platform.vm.attach_current_thread().ok()?;
        env.with_local_frame(32, |env| {
            let class = <&JClass>::from(platform.class.as_obj());
            let result = operation(env, class);
            if result.is_err() && env.exception_check().unwrap_or(false) {
                let _ = env.exception_clear();
            }
            result
        })
        .ok()
    }

    fn call_string(method: &str) -> String {
        with_bridge(|env, class| {
            let value = JString::from(
                env.call_static_method(class, method, "()Ljava/lang/String;", &[])?
                    .l()?,
            );
            string(env, &value)
        })
        .unwrap_or_default()
    }

    fn call_bool(method: &str) -> bool {
        with_bridge(|env, class| env.call_static_method(class, method, "()Z", &[])?.z())
            .unwrap_or(false)
    }

    fn call_void(method: &str) {
        let _ = with_bridge(|env, class| {
            env.call_static_method(class, method, "()V", &[])
                .map(|_| ())
        });
    }

    fn string(env: &mut JNIEnv<'_>, value: &JString<'_>) -> jni::errors::Result<String> {
        if value.is_null() {
            Ok(String::new())
        } else {
            Ok(env.get_string(value)?.into())
        }
    }

    fn database_path(dir: &str) -> Option<PathBuf> {
        if dir.is_empty() {
            None
        } else {
            Some(Path::new(dir).join("chi-tieu.db"))
        }
    }

    fn service_path(files: &str) -> Option<PathBuf> {
        database_path(
            &Path::new(files)
                .parent()?
                .join("databases")
                .to_string_lossy(),
        )
    }

    pub fn migrate_legacy_preferences(store: &mut Store) -> Result<()> {
        with_bridge(|env, class| Ok(migrate_preferences(env, class, store)))
            .context("Không đọc được cài đặt cũ trên Android")?
    }

    fn migrate_preferences(
        env: &mut JNIEnv<'_>,
        class: &JClass<'_>,
        store: &mut Store,
    ) -> Result<()> {
        let raw = JString::from(
            env.call_static_method(class, "legacyPreferences", "()Ljava/lang/String;", &[])?
                .l()?,
        );
        store.import_preferences(&preferences(&string(env, &raw)?))
    }

    fn preferences(raw: &str) -> Vec<(String, String)> {
        let prefs: Value = serde_json::from_str(raw).unwrap_or_default();
        ["bankMb", "bankVcb", "floating", "themeColor"]
            .into_iter()
            .filter_map(|key| {
                let value = &prefs[key];
                if value.is_null() {
                    None
                } else if key == "themeColor" {
                    value
                        .as_i64()
                        .map(|n| format!("{:06X}", (n as u32) & 0x00ff_ffff))
                        .or_else(|| value.as_str().map(str::to_owned))
                        .map(|s| (key.into(), s))
                } else {
                    Some((key.into(), value.to_string()))
                }
            })
            .collect()
    }

    pub fn debug_sample_enabled() -> bool {
        call_bool("isDebug")
    }
    pub fn sample() {
        let _ = with_bridge(|env, class| {
            notify(
                env,
                class,
                "debug_expense_sample_silent_badge",
                "Giao dịch +25.367 VND",
                &format!("TK **7788. Mã GD: T{}", f::now()),
            );
            Ok(())
        });
    }
    pub fn document_ui_ready() {
        call_void("documentUiReady");
    }

    pub fn can_go_back(value: bool) {
        CAN_GO_BACK.store(value, std::sync::atomic::Ordering::Relaxed);
    }

    #[no_mangle]
    pub extern "system" fn Java_vn_namtran_chitieu_AndroidBridge_nativeBack(
        _env: JNIEnv<'_>,
        _class: JClass<'_>,
    ) -> jni::sys::jboolean {
        u8::from(
            CAN_GO_BACK.load(std::sync::atomic::Ordering::Relaxed)
                && slint::invoke_from_event_loop(controller::back).is_ok(),
        )
    }

    pub fn animations_enabled() -> bool {
        call_bool("animationsEnabled")
    }

    pub fn notifications_enabled() -> bool {
        call_bool("notificationsEnabled")
    }

    pub fn has_access() -> bool {
        call_bool("notificationAccessEnabled")
    }
    pub fn has_background_access() -> bool {
        call_bool("backgroundAccessEnabled")
    }
    pub fn background_access() {
        call_void("openBackgroundAccess");
    }
    pub fn recover_bank_notifications() {
        call_void("recoverBankNotifications");
    }
    pub fn launch_action() -> String {
        call_string("takeLaunchAction")
    }
    pub fn notification_access() {
        call_void("openNotificationAccess");
    }
    pub fn scan_notifications() {
        call_void("scanBankNotifications");
    }
    pub fn notification_permission() {
        call_void("requestNotificationPermission");
    }
    pub fn notification_settings() {
        call_void("openAppNotificationSettings");
    }

    pub fn open(request: i32, mimes: &str) {
        let _ = with_bridge(|env, class| {
            let mimes = env.new_string(mimes)?;
            env.call_static_method(
                class,
                "openDocument",
                "(ILjava/lang/String;)V",
                &[JValue::Int(request), JValue::Object(mimes.as_ref())],
            )
            .map(|_| ())
        });
    }

    pub fn save(request: i32, mime: &str, name: &str, bytes: &[u8]) {
        let _ = with_bridge(|env, class| {
            let mime = env.new_string(mime)?;
            let name = env.new_string(name)?;
            let bytes = env.byte_array_from_slice(bytes)?;
            env.call_static_method(
                class,
                "createDocument",
                "(ILjava/lang/String;Ljava/lang/String;[B)V",
                &[
                    JValue::Int(request),
                    JValue::Object(mime.as_ref()),
                    JValue::Object(name.as_ref()),
                    JValue::Object(bytes.as_ref()),
                ],
            )
            .map(|_| ())
        });
    }

    pub fn schedule(snapshot: &Value) {
        let upcoming = f::rows(snapshot, "bills")
            .iter()
            .filter_map(|r| f::at(f::fld(r, "date")))
            .min()
            .map(|date| (date + 9 * 3_600_000).max(f::now() + 1_000));
        let _ = with_bridge(|env, class| match upcoming {
            Some(at) => env
                .call_static_method(
                    class,
                    "scheduleBillReminder",
                    "(JJ)Z",
                    &[JValue::Long(0), JValue::Long(at)],
                )
                .map(|_| ()),
            None => env
                .call_static_method(class, "cancelBillReminder", "(J)V", &[JValue::Long(0)])
                .map(|_| ()),
        });
    }

    fn notify(env: &mut JNIEnv<'_>, class: &JClass<'_>, channel: &str, title: &str, text: &str) -> bool {
        let result = (|| -> jni::errors::Result<bool> {
            let id = match channel {
                "debug_expense_sample_silent_badge" => 901,
                "recurring_bill_alerts" => BILL_ALERT_ID,
                "budget_threshold_alerts" => BUDGET_ALERT_ID,
                _ => REVIEW_ALERT_ID,
            };
            let channel = env.new_string(channel)?;
            let title = env.new_string(title)?;
            let text = env.new_string(text)?;
            env.call_static_method(
                class,
                "postNotification",
                "(Ljava/lang/String;ILjava/lang/String;Ljava/lang/String;)Z",
                &[
                    JValue::Object(channel.as_ref()),
                    JValue::Int(id),
                    JValue::Object(title.as_ref()),
                    JValue::Object(text.as_ref()),
                ],
            )?
            .z()
        })();
        if result.is_err() && env.exception_check().unwrap_or(false) {
            let _ = env.exception_clear();
        }
        result.unwrap_or(false)
    }

    fn floating_enabled(store: &Store) -> Result<bool> {
        Ok(store.setting("floating")?.as_deref() != Some("false"))
    }

    fn sync_alerts(env: &mut JNIEnv<'_>, class: &JClass<'_>, store: &Store) -> Result<()> {
        let _guard = ALERT_UPDATES.lock().map_err(|_| anyhow::anyhow!("alert updates"))?;
        let ids: &[i32] = if !floating_enabled(store)? {
            &FEATURE_ALERT_IDS
        } else if !store.has_entries_for_review()? {
            &FEATURE_ALERT_IDS[..1]
        } else {
            return Ok(());
        };
        for id in ids {
            env.call_static_method(class, "cancelNotification", "(I)V", &[JValue::Int(*id)])?;
        }
        Ok(())
    }

    pub fn reconcile_alerts(store: &Store) {
        let _ = with_bridge(|env, class| {
            if let Err(error) = sync_alerts(env, class, store) {
                eprintln!("Expense Rust: {error}");
            }
            if env.exception_check()? {
                env.exception_clear()?;
            }
            Ok(())
        });
    }

    fn post_feature_alert(
        env: &mut JNIEnv<'_>,
        class: &JClass<'_>,
        store: &Store,
        channel: &str,
        title: &str,
        text: &str,
    ) -> bool {
        let Ok(_guard) = ALERT_UPDATES.lock() else {
            return false;
        };
        floating_enabled(store).unwrap_or(false)
            && (channel != REVIEW_CHANNEL || store.has_entries_for_review().unwrap_or(false))
            && notify(env, class, channel, title, text)
    }

    fn post_due_bills(env: &mut JNIEnv<'_>, class: &JClass<'_>, store: &Store, count: usize) {
        if count != 0 {
            post_feature_alert(
                env,
                class,
                store,
                "recurring_bill_alerts",
                "Hóa đơn đến hạn",
                &format!("{count} khoản đến hạn. Chạm để mở Cần xem lại."),
            );
        }
    }

    pub fn bill_notice(store: &Store, count: usize) {
        if count != 0 {
            let _ = with_bridge(|env, class| {
                post_due_bills(env, class, store, count);
                Ok(())
            });
        }
    }

    pub fn budget_notice(store: &mut Store, snapshot: &Value) {
        let _ = (|| -> Result<()> {
            if store.setting("floating")?.as_deref() == Some("false") || !notifications_enabled() {
                return Ok(());
            }
            let today = f::day(f::now());
            let Some(month) = today.get(..7) else { return Ok(()) };
            let period = format!("{month}:");
            let mut changed = Vec::new();
            for (category, level) in f::budget_alerts(snapshot, month) {
                let key = format!("budgetAlert:{category}");
                let old_level = store.setting(&key)?
                    .and_then(|value| value.strip_prefix(&period)?.parse::<u8>().ok())
                    .unwrap_or(0);
                if level > old_level {
                    changed.push((key, category, level));
                }
            }
            let Some(level) = changed.iter().map(|(_, _, level)| *level).max() else {
                return Ok(());
            };
            let title = if level == 100 { "Đã chạm giới hạn ngân sách" } else { "Sắp chạm giới hạn ngân sách" };
            let text = if let [(_, category, level)] = changed.as_slice() {
                format!("{category} đã dùng ít nhất {level}% ngân sách tháng.")
            } else {
                format!("{} danh mục đã đạt ngưỡng cảnh báo. Chạm để xem ngân sách.", changed.len())
            };
            let posted = with_bridge(|env, class| {
                Ok(post_feature_alert(env, class, store, "budget_threshold_alerts", title, &text))
            }).unwrap_or(false);
            if posted {
                for (key, _, level) in changed {
                    store.set_setting(&key, &format!("{period}{level}"))?;
                }
            }
            Ok(())
        })();
    }

    #[no_mangle]
    pub extern "system" fn Java_vn_namtran_chitieu_AndroidBridge_nativeResume(
        _env: JNIEnv<'_>,
        _class: JClass<'_>,
    ) {
        let _ = slint::invoke_from_event_loop(|| controller::refresh(true));
    }

    #[no_mangle]
    pub extern "system" fn Java_vn_namtran_chitieu_AndroidBridge_nativeDocumentResult(
        mut env: JNIEnv<'_>,
        _class: JClass<'_>,
        request: jint,
        _name: JString<'_>,
        bytes: JByteArray<'_>,
        error: JString<'_>,
    ) {
        let bytes = if bytes.is_null() {
            Vec::new()
        } else {
            env.convert_byte_array(bytes).unwrap_or_default()
        };
        let error = string(&mut env, &error).unwrap_or_default();
        let _ = slint::invoke_from_event_loop(move || controller::document(request, bytes, error));
    }

    #[no_mangle]
    pub extern "system" fn Java_vn_namtran_chitieu_AndroidBridge_nativeNotification(
        mut env: JNIEnv<'_>,
        class: JClass<'_>,
        files: JString<'_>,
        package: JString<'_>,
        key: JString<'_>,
        time: jlong,
        title: JString<'_>,
        text: JString<'_>,
        big: JString<'_>,
        lines: JString<'_>,
        remind: jboolean,
    ) -> jboolean {
        let did_import = (|| -> Result<bool> {
            let files = string(&mut env, &files)?;
            let package = string(&mut env, &package)?;
            let prefs_key = match package.as_str() {
                "com.mbmobile" => Some("bankMb"),
                "com.VCB" => Some("bankVcb"),
                "vn.namtran.chitieu" | "vn.namtran.chitieu.preview" => None,
                _ => return Ok(false),
            };
            let mut store = Store::open(&service_path(&files).context("missing app files path")?)?;
            if store.setting("floating")?.is_none()
                || prefs_key.map(|key| store.setting(key)).transpose()?.is_some_and(|value| value.is_none())
            {
                migrate_preferences(&mut env, &class, &mut store)?;
            }
            if let Some(prefs_key) = prefs_key {
                if store.setting(prefs_key)?.as_deref() != Some("true") {
                    return Ok(false);
                }
            }
            let title = string(&mut env, &title)?;
            let body = string(&mut env, &text)?;
            let expanded = string(&mut env, &big)?;
            let lines = string(&mut env, &lines)?;
            let parts: Vec<&str> = [body.as_str(), expanded.as_str()]
                .into_iter()
                .chain(lines.lines())
                .filter(|part| !part.trim().is_empty())
                .collect();
            let before = store.snapshot()?;
            let key = string(&mut env, &key)?;
            let Some(mut entry) = f::bank_entry(&package, &key, time, &title, &parts, &before)
            else {
                return Ok(false);
            };
            let event_time = {
                let mut events = EVENTS.lock().map_err(|_| anyhow::anyhow!("event cache"))?;
                if events.len() > 2048 {
                    events.clear();
                }
                let state = events
                    .entry((package.clone(), key.clone()))
                    .or_insert_with(|| {
                        (
                            f::fld(&entry, "type").into(),
                            f::num(&entry, "amount"),
                            time,
                        )
                    });
                if state.0 != f::fld(&entry, "type") || state.1 != f::num(&entry, "amount") {
                    *state = (
                        f::fld(&entry, "type").into(),
                        f::num(&entry, "amount"),
                        time,
                    );
                }
                state.2
            };
            if event_time != time {
                entry = f::bank_entry(&package, &key, event_time, &title, &parts, &before)
                    .context("cached event")?;
            }
            let fingerprint = f::fld(&entry, "fingerprint");
            if f::rows(&before, "entries")
                .iter()
                .any(|row| f::fld(row, "fingerprint") == fingerprint)
            {
                return Ok(false);
            }
            store.action("insert_entries", &json!({"entries":[entry]}))?;
            if remind != 0 {
                post_feature_alert(
                    &mut env,
                    &class,
                    &store,
                    REVIEW_CHANNEL,
                    "Giao dịch cần xác nhận",
                    "Mở ứng dụng để kiểm tra và phân loại giao dịch mới.",
                );
            }
            Ok(true)
        })()
        .unwrap_or(false);
        if did_import {
            let _ = slint::invoke_from_event_loop(|| controller::refresh(false));
        }
        u8::from(did_import)
    }

    #[no_mangle]
    pub extern "system" fn Java_vn_namtran_chitieu_AndroidBridge_nativeNotificationRemoved(
        mut env: JNIEnv<'_>,
        _class: JClass<'_>,
        package: JString<'_>,
        key: JString<'_>,
    ) {
        if let (Ok(package), Ok(key), Ok(mut events)) = (
            string(&mut env, &package),
            string(&mut env, &key),
            EVENTS.lock(),
        ) {
            events.remove(&(package, key));
        }
    }

    #[no_mangle]
    pub extern "system" fn Java_vn_namtran_chitieu_AndroidBridge_nativeAlarm(
        mut env: JNIEnv<'_>,
        class: JClass<'_>,
        files: JString<'_>,
        _id: jlong,
    ) {
        let _ = (|| -> Result<()> {
            let files = string(&mut env, &files)?;
            let mut store = Store::open(&service_path(&files).context("missing app files path")?)?;
            if store.setting("floating")?.is_none() {
                migrate_preferences(&mut env, &class, &mut store)?;
            }
            let count = store.materialize_due_bills()?;
            sync_alerts(&mut env, &class, &store)?;
            post_due_bills(&mut env, &class, &store, count);
            let after = store.snapshot()?;
            let next = f::rows(&after, "bills")
                .iter()
                .filter_map(|r| f::at(f::fld(r, "date")))
                .min()
                .map(|date| (date + 9 * 3_600_000).max(f::now() + 60_000));
            if let Some(next) = next {
                env.call_static_method(
                    &class,
                    "scheduleBillReminder",
                    "(JJ)Z",
                    &[JValue::Long(0), JValue::Long(next)],
                )?;
            }
            let _ = slint::invoke_from_event_loop(|| controller::refresh(false));
            Ok(())
        })();
    }
}

#[cfg(target_os = "android")]
pub use android::*;

#[cfg(not(target_os = "android"))]
mod desktop {
    pub fn notifications_enabled() -> bool {
        true
    }
    pub fn animations_enabled() -> bool {
        true
    }
    use serde_json::Value;
    pub fn can_go_back(_: bool) {}
    pub fn migrate_legacy_preferences(_: &mut crate::store::Store) -> anyhow::Result<()> {
        Ok(())
    }
    pub fn reconcile_alerts(_: &crate::store::Store) {}
    pub fn document_ui_ready() {}
    pub fn has_access() -> bool {
        false
    }
    pub fn debug_sample_enabled() -> bool {
        false
    }
    pub fn sample() {}
    pub fn launch_action() -> String {
        String::new()
    }
    pub fn has_background_access() -> bool {
        false
    }
    pub fn background_access() {}
    pub fn recover_bank_notifications() {}
    pub fn notification_access() {}
    pub fn scan_notifications() {}
    pub fn notification_settings() {}
    pub fn notification_permission() {}
    pub fn open(_: i32, _: &str) {}
    pub fn save(_: i32, _: &str, _: &str, _: &[u8]) {}
    pub fn schedule(_: &Value) {}
    pub fn bill_notice(_: &crate::store::Store, _: usize) {}
    pub fn budget_notice(_: &mut crate::store::Store, _: &Value) {}
}

#[cfg(not(target_os = "android"))]
pub use desktop::*;
