pub mod domain;
pub mod eco_qos;
pub mod models;
pub mod native_widgets;
pub mod popover_lifecycle;
pub mod supabase;
pub mod supabase_config;
pub mod sync;
pub mod updater;
pub mod win_widget;

use crate::domain::{
    build_scientific_feedback, compute_today_total_score, eval_meta_key, evaluate_habit_graduation,
    execute_day_rollover, log_meta_key, merge_sync_payloads, now_millis, parse_shared_status,
    score_for_log, set_local_shared_status, shared_completion_date_for, should_ask_difficulty,
    task_meta_key, today_date_key, update_local_shared_item, SharedCompletionStatus,
    SHARED_STATUS_DONE, SHARED_STATUS_SKIPPED,
};
use crate::models::{
    ActionFeedbackResponse, ActiveFocusSession, AuthSignUpResponse, DesktopLocalState, FocusPhase,
    FocusPreferences, HabitTrackingMode, KokinaSyncPayload, LogStatus, PendingEvaluationItem,
    RoutineReminderConfig, SkipReason, SocialCacheState, SupabaseConfig, SupabaseSyncEnvelope,
    TaskDto, TaskLogDto, TaskType, ThemeMode, WidgetLayerMode,
};
use crate::native_widgets::{NativeWidgetAction, NativeWidgetKind, NativeWidgetManager};
use crate::popover_lifecycle::{
    PopoverIdleTracker, POPOVER_IDLE_DESTROY_MS, POPOVER_IDLE_DESTROY_SECS,
};
use crate::supabase::{
    normalize_supabase_root_url, to_realtime_ws_url, SignUpOutcome, SupabaseAuthSession,
    SupabaseRestClient,
};
use crate::sync::{FetchOutcome, GitHubGistClient};
use crate::updater::check_github_release;
use chrono::{Local, Timelike, Utc};
use futures_util::{SinkExt, StreamExt};
use serde::Deserialize;
use serde_json::{json, Value};
use std::collections::HashMap;
use std::fs;
use std::path::PathBuf;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use tauri::image::Image;
use tauri::menu::{Menu, MenuItem, PredefinedMenuItem};
use tauri::tray::{MouseButton, MouseButtonState, TrayIconBuilder, TrayIconEvent};
use tauri::{AppHandle, Emitter, Manager, State, WebviewUrl, WebviewWindow, WebviewWindowBuilder, WindowEvent};
use tauri_plugin_autostart::ManagerExt;
use tauri_plugin_notification::NotificationExt;
use tauri_plugin_opener::OpenerExt;
use tokio::sync::Notify;
use tokio_tungstenite::tungstenite::Message;

pub struct AppRuntime {
    pub state: Arc<Mutex<DesktopLocalState>>,
    pub state_path: PathBuf,
    pub sync_client: Arc<GitHubGistClient>,
    pub supabase_client: Arc<SupabaseRestClient>,
    pub push_notify: Arc<Notify>,
    pub profile_sync_notify: Arc<Notify>,
    pub activity_sync_notify: Arc<Notify>,
    pub last_activity_pushed_ms: Arc<Mutex<i64>>,
    pub realtime_wake: Arc<Notify>,
    pub last_synced_profile_sig: Arc<Mutex<Option<String>>>,
    pub sync_lock: Arc<tokio::sync::Mutex<()>>,
    pub native_widgets: Arc<Mutex<Option<NativeWidgetManager>>>,
    pub popover_idle: Arc<Mutex<PopoverIdleTracker>>,
    pub is_quitting: Arc<AtomicBool>,
}

const ACTIVITY_PUSH_DEBOUNCE_MS: i64 = 30_000;

impl AppRuntime {
    fn touch_last_active(&self) {
        let now_ms = now_millis();
        let now_iso = Utc::now().to_rfc3339();
        let is_auth = {
            let mut s = self.state.lock().unwrap();
            if !s.supabase_config.is_authenticated() {
                false
            } else {
                let uid = s.supabase_config.user_id.clone();
                if let Some(ref mut mp) = s.social.my_profile {
                    mp.last_active_at = Some(now_iso.clone());
                    let updated = mp.clone();
                    s.social.profiles_by_id.insert(uid, updated);
                }
                true
            }
        };
        if !is_auth {
            return;
        }
        let should_push = self
            .last_activity_pushed_ms
            .lock()
            .map(|last| *last == 0 || now_ms.saturating_sub(*last) >= ACTIVITY_PUSH_DEBOUNCE_MS)
            .unwrap_or(false);
        if should_push {
            self.activity_sync_notify.notify_one();
        }
    }

    fn sync_local_focus_ends_at_from_session(&self) -> Option<String> {
        let now_ms = now_millis();
        let mut s = self.state.lock().unwrap();
        let focus_ends_at = s
            .active_focus_session
            .as_ref()
            .filter(|sess| {
                sess.phase == FocusPhase::Focus
                    && !sess.is_paused
                    && !sess.completed_triggered
                    && sess.end_time_millis > now_ms
            })
            .and_then(|sess| {
                chrono::DateTime::from_timestamp_millis(sess.end_time_millis)
                    .map(|dt| dt.to_rfc3339())
            });
        let uid = s.supabase_config.user_id.clone();
        if let Some(ref mut mp) = s.social.my_profile {
            mp.focus_ends_at = focus_ends_at.clone();
            let updated = mp.clone();
            if !uid.is_empty() {
                s.social.profiles_by_id.insert(uid, updated);
            }
        }
        focus_ends_at
    }

    fn save_to_disk(&self, snapshot: &DesktopLocalState) {
        if let Some(parent) = self.state_path.parent() {
            let _ = fs::create_dir_all(parent);
        }
        if let Ok(json) = serde_json::to_string_pretty(snapshot) {
            let _ = fs::write(&self.state_path, json);
        }
    }

    fn refresh_native_widgets(&self, snapshot: &DesktopLocalState) {
        if let Ok(guard) = self.native_widgets.lock() {
            if let Some(ref mgr) = *guard {
                mgr.update(snapshot);
            }
        }
    }

    fn persist_and_broadcast(&self, app: &AppHandle, trigger_push: bool) -> DesktopLocalState {
        let snapshot = {
            let guard = self.state.lock().unwrap();
            guard.clone()
        };
        self.save_to_disk(&snapshot);
        self.refresh_native_widgets(&snapshot);
        let _ = app.emit("kokina-state-updated", &snapshot);
        if snapshot.supabase_config.is_authenticated() {
            self.profile_sync_notify.notify_one();
        }
        if trigger_push
            && (snapshot.supabase_config.is_authenticated()
                || !snapshot.sync_config.token.trim().is_empty())
        {
            self.push_notify.notify_one();
        }
        snapshot
    }
}

fn resolve_state_path() -> PathBuf {
    let base = dirs::data_dir().unwrap_or_else(|| PathBuf::from("."));
    base.join("Kokina").join("kokina-state.json")
}

fn load_state_from_disk(path: &PathBuf) -> DesktopLocalState {
    if let Ok(raw) = fs::read_to_string(path) {
        if let Ok(mut parsed) = serde_json::from_str::<DesktopLocalState>(&raw) {
            parsed.app_version = crate::updater::CURRENT_APP_VERSION.to_string();
            parsed.payload.app_version_name = crate::updater::CURRENT_APP_VERSION.to_string();
            crate::updater::sanitize_update_cache(
                &mut parsed.update_cache,
                crate::updater::CURRENT_APP_VERSION,
            );
            return parsed;
        }
    }
    DesktopLocalState::default()
}

fn next_id_from_tasks(tasks: &[TaskDto]) -> i64 {
    tasks.iter().map(|t| t.id).max().unwrap_or(0) + 1
}

fn next_id_from_logs(logs: &[TaskLogDto]) -> i64 {
    logs.iter().map(|l| l.id).max().unwrap_or(0) + 1
}

fn schedule_popover_idle_destroy(app: &AppHandle) {
    let runtime = app.state::<AppRuntime>();
    let pinned = runtime.state.lock().unwrap().popover_pinned;
    let maybe_gen = runtime
        .popover_idle
        .lock()
        .unwrap()
        .on_hidden(now_millis(), pinned);

    if let Some(expected_gen) = maybe_gen {
        let app_clone = app.clone();
        tauri::async_runtime::spawn(async move {
            tokio::time::sleep(std::time::Duration::from_secs(POPOVER_IDLE_DESTROY_SECS)).await;
            let rt = app_clone.state::<AppRuntime>();
            let pinned_now = rt.state.lock().unwrap().popover_pinned;
            let is_vis = app_clone
                .get_webview_window("main-popover")
                .and_then(|w| w.is_visible().ok())
                .unwrap_or(false);
            let should_destroy = rt.popover_idle.lock().unwrap().should_destroy(
                expected_gen,
                now_millis(),
                pinned_now,
                is_vis,
                POPOVER_IDLE_DESTROY_MS,
            );
            if should_destroy {
                if let Some(win) = app_clone.get_webview_window("main-popover") {
                    let _ = win.destroy();
                }
            }
        });
    }
}

fn ensure_popover_window(app: &AppHandle) -> Option<WebviewWindow> {
    if let Some(existing) = app.get_webview_window("main-popover") {
        return Some(existing);
    }

    let win = WebviewWindowBuilder::new(
        app,
        "main-popover",
        WebviewUrl::App("index.html?view=popover".into()),
    )
    .title("Kokina")
    .inner_size(380.0, 640.0)
    .resizable(false)
    .decorations(false)
    .skip_taskbar(true)
    .visible(false)
    .always_on_top(true)
    .transparent(true)
    .shadow(false)
    .build()
    .ok()?;

    win_widget::disable_dwm_rounding_and_border(&win);

    let h = app.clone();
    win.on_window_event(move |event| {
        if let WindowEvent::Focused(false) = event {
            let pinned = h.state::<AppRuntime>().state.lock().unwrap().popover_pinned;
            if !pinned {
                let _ = h.emit("kokina-popover-hiding", ());
                let _ = h.emit("kokina-popover-visibility", false);
                if let Some(w) = h.get_webview_window("main-popover") {
                    let _ = w.hide();
                }
                schedule_popover_idle_destroy(&h);
            }
        }
    });

    Some(win)
}

fn toggle_popover(app: &AppHandle, force_show: bool) {
    let existing = app.get_webview_window("main-popover");
    let is_vis = existing
        .as_ref()
        .and_then(|w| w.is_visible().ok())
        .unwrap_or(false);

    if is_vis && !force_show {
        if let Some(win) = existing {
            let _ = app.emit("kokina-popover-hiding", ());
            let _ = app.emit("kokina-popover-visibility", false);
            let _ = win.hide();
            schedule_popover_idle_destroy(app);
        }
    } else if let Some(win) = ensure_popover_window(app) {
        let runtime = app.state::<AppRuntime>();
        runtime.popover_idle.lock().unwrap().on_shown();
        runtime.touch_last_active();
        win_widget::position_popover_near_tray(&win, 380, 640);
        let _ = win.show();
        let _ = win.set_focus();
        let _ = app.emit("kokina-popover-visibility", true);
        // Popover açıldığında son kontrolden 30+ dk geçtiyse ETag ile kontrol et
        let app_clone = app.clone();
        tauri::async_runtime::spawn(async move {
            let _ = run_update_check_internal(&app_clone, false).await;
        });
    }
}

async fn run_update_check_internal(app: &AppHandle, force: bool) -> Result<String, String> {
    let runtime = app.state::<AppRuntime>();
    let current_cache = {
        let s = runtime.state.lock().unwrap();
        s.update_cache.clone()
    };

    let outcome = check_github_release(&current_cache, force).await?;
    let notify_tag = outcome.updated_cache.latest_release_tag.clone();

    {
        let mut s = runtime.state.lock().unwrap();
        s.update_cache = outcome.updated_cache;
    }
    runtime.persist_and_broadcast(app, false);

    if outcome.should_notify && !notify_tag.is_empty() {
        let _ = app
            .notification()
            .builder()
            .title("Kokina")
            .body(format!("Yeni Kokina sürümü hazır ({notify_tag}) — Kokina'nı güncelle"))
            .show();
    }

    Ok(outcome.message)
}

fn ensure_device_id(state: &mut DesktopLocalState) -> String {
    if !state.supabase_config.device_id.trim().is_empty() {
        return state.supabase_config.device_id.clone();
    }
    let id = format!("win-{:x}", now_millis());
    state.supabase_config.device_id = id.clone();
    id
}

async fn ensure_fresh_supabase_config(
    app: &AppHandle,
    runtime: &AppRuntime,
) -> Option<SupabaseConfig> {
    let mut current = {
        let s = runtime.state.lock().unwrap();
        s.supabase_config.clone()
    };
    current.project_url = normalize_supabase_root_url(supabase_config::PROJECT_URL);
    current.publishable_key = supabase_config::PUBLISHABLE_KEY.to_string();
    if !current.is_authenticated() {
        return None;
    }
    let now = now_millis();
    let needs_refresh = current.access_token.trim().is_empty()
        || (current.access_token_expires_at_millis > 0
            && now >= current.access_token_expires_at_millis - 120_000);

    if !needs_refresh || current.refresh_token.trim().is_empty() {
        return Some(current);
    }

    if let Ok(refreshed) = runtime
        .supabase_client
        .refresh_session(
            &current.project_url,
            &current.publishable_key,
            &current.refresh_token,
            &current.email,
        )
        .await
    {
        let updated = {
            let mut s = runtime.state.lock().unwrap();
            s.supabase_config.access_token = refreshed.access_token;
            if !refreshed.refresh_token.is_empty() {
                s.supabase_config.refresh_token = refreshed.refresh_token;
            }
            s.supabase_config.access_token_expires_at_millis = refreshed.expires_at_millis;
            if !refreshed.user_id.is_empty() {
                s.supabase_config.user_id = refreshed.user_id;
            }
            s.supabase_config.clone()
        };
        runtime.persist_and_broadcast(app, false);
        return Some(updated);
    }

    Some(current)
}

async fn perform_supabase_sync(
    app: &AppHandle,
    runtime: &AppRuntime,
    silent: bool,
) -> Result<String, String> {
    let _guard = runtime.sync_lock.lock().await;
    let Some(cfg) = ensure_fresh_supabase_config(app, runtime).await else {
        return Err("Supabase oturumu yapılandırılmadı.".to_string());
    };

    let now = now_millis();
    let (local_payload, device_id) = {
        let mut s = runtime.state.lock().unwrap();
        let did = ensure_device_id(&mut s);
        (s.payload.clone(), did)
    };

    let remote_row = match runtime
        .supabase_client
        .fetch_sync_row(
            &cfg.project_url,
            &cfg.publishable_key,
            &cfg.access_token,
            &cfg.user_id,
        )
        .await
    {
        Ok(row) => row,
        Err(err) => {
            if !silent {
                let mut s = runtime.state.lock().unwrap();
                s.supabase_config.last_sync_status = err.clone();
                drop(s);
                runtime.persist_and_broadcast(app, false);
            }
            return Err(err);
        }
    };

    let merged = if let Some(env) = remote_row {
        merge_sync_payloads(&local_payload, &env.payload, now)
    } else {
        local_payload
    };

    let outgoing = SupabaseSyncEnvelope {
        user_id: cfg.user_id.clone(),
        payload: merged.clone(),
        updated_at: Utc::now().to_rfc3339(),
        device_id,
    };

    if let Err(err) = runtime
        .supabase_client
        .upsert_sync_row(
            &cfg.project_url,
            &cfg.publishable_key,
            &cfg.access_token,
            &outgoing,
        )
        .await
    {
        if !silent {
            let mut s = runtime.state.lock().unwrap();
            s.supabase_config.last_sync_status = err.clone();
            drop(s);
            runtime.persist_and_broadcast(app, false);
        }
        return Err(err);
    }

    let msg = format!(
        "Supabase eşitlendi ({} görev, {} kayıt).",
        merged.tasks.len(),
        merged.task_logs.len()
    );
    {
        let mut s = runtime.state.lock().unwrap();
        s.payload = merge_sync_payloads(&s.payload, &merged, now);
        s.supabase_config.last_synced_at_millis = now;
        s.supabase_config.last_sync_status = msg.clone();
    }
    runtime.persist_and_broadcast(app, false);
    Ok(msg)
}

async fn apply_realtime_remote_envelope(
    app: &AppHandle,
    runtime: &AppRuntime,
    remote_env: SupabaseSyncEnvelope,
) {
    let _guard = runtime.sync_lock.lock().await;
    let now = now_millis();
    {
        let mut s = runtime.state.lock().unwrap();
        let local_device_id = ensure_device_id(&mut s);
        if !remote_env.device_id.is_empty() && remote_env.device_id == local_device_id {
            return;
        }
        let merged = merge_sync_payloads(&s.payload, &remote_env.payload, now);
        s.supabase_config.last_synced_at_millis = now;
        s.supabase_config.last_sync_status = format!("Anlık güncelleme alındı ({} görev).", merged.tasks.len());
        s.payload = merged;
    }
    runtime.persist_and_broadcast(app, false);
}

fn apply_widget_visibility(app: &AppHandle, label: &str, visible: bool) {
    let runtime = app.state::<AppRuntime>();
    {
        let mut guard = runtime.state.lock().unwrap();
        let w = if label == "widget-tasks" {
            &mut guard.widget_tasks
        } else {
            &mut guard.widget_routines
        };
        w.visible = visible;
    }
    runtime.persist_and_broadcast(app, false);
}

async fn perform_sync_now(
    app: &AppHandle,
    runtime: &AppRuntime,
    use_etag_pull_only: bool,
    silent: bool,
) -> Result<String, String> {
    let _guard = runtime.sync_lock.lock().await;

    let (token, gist_id, last_etag, local_payload) = {
        let s = runtime.state.lock().unwrap();
        (
            s.sync_config.token.trim().to_string(),
            s.sync_config.gist_id.trim().to_string(),
            s.sync_config.last_etag.clone(),
            s.payload.clone(),
        )
    };

    if token.is_empty() {
        return Err("Token yapılandırılmadı.".to_string());
    }

    let now = now_millis();

    if gist_id.is_empty() {
        if use_etag_pull_only {
            return Ok("Gist henüz oluşturulmadı.".to_string());
        }
        let encoded = serde_json::to_string_pretty(&local_payload)
            .map_err(|e| format!("JSON hatası: {e}"))?;
        let (new_id, etag) = runtime
            .sync_client
            .create_private_gist(&token, &encoded)
            .await?;

        {
            let mut s = runtime.state.lock().unwrap();
            s.sync_config.gist_id = new_id.clone();
            s.sync_config.last_synced_at_millis = now;
            s.sync_config.last_etag = etag;
            s.sync_config.last_sync_status = "Gizli Gist oluşturuldu ve eşitlendi.".to_string();
        }
        runtime.persist_and_broadcast(app, false);
        return Ok(format!("Gizli Gist oluşturuldu ({new_id})."));
    }

    let fetch = runtime
        .sync_client
        .fetch_gist_with_etag(
            &token,
            &gist_id,
            if use_etag_pull_only {
                last_etag.as_deref()
            } else {
                None
            },
        )
        .await;

    match fetch {
        Ok(FetchOutcome::NotModified) => Ok("Değişiklik yok (304).".to_string()),
        Ok(FetchOutcome::Updated { content, etag }) => {
            let merged = if let Some(raw) = content {
                if let Ok(remote_payload) = serde_json::from_str::<KokinaSyncPayload>(&raw) {
                    merge_sync_payloads(&local_payload, &remote_payload, now)
                } else {
                    local_payload.clone()
                }
            } else {
                local_payload.clone()
            };

            let encoded = serde_json::to_string_pretty(&merged)
                .map_err(|e| format!("JSON hatası: {e}"))?;

            let upload_etag = if !use_etag_pull_only {
                runtime
                    .sync_client
                    .update_gist(&token, &gist_id, &encoded)
                    .await?
            } else {
                etag
            };

            let msg = format!(
                "Eşitleme başarılı ({} görev, {} kayıt).",
                merged.tasks.len(),
                merged.task_logs.len()
            );
            {
                let mut s = runtime.state.lock().unwrap();
                s.payload = merged;
                s.sync_config.last_synced_at_millis = now;
                if upload_etag.is_some() {
                    s.sync_config.last_etag = upload_etag;
                }
                s.sync_config.last_sync_status = msg.clone();
            }
            runtime.persist_and_broadcast(app, false);
            Ok(msg)
        }
        Err(err) => {
            if !silent {
                let mut s = runtime.state.lock().unwrap();
                s.sync_config.last_sync_status = err.clone();
                drop(s);
                runtime.persist_and_broadcast(app, false);
            }
            Err(err)
        }
    }
}

// ==================== TAURI COMMANDS ====================

#[tauri::command]
fn get_state(runtime: State<'_, AppRuntime>) -> DesktopLocalState {
    runtime.state.lock().unwrap().clone()
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct SaveTaskInput {
    editing_task_id: Option<i64>,
    title: String,
    task_type: TaskType,
    resistance_score: i32,
    smallest_first_step: Option<String>,
    is_off_day_task: bool,
    is_weekly_focus: bool,
    tracking_mode: HabitTrackingMode,
    reminder_config: RoutineReminderConfig,
}

#[tauri::command]
fn save_task(
    app: AppHandle,
    runtime: State<'_, AppRuntime>,
    input: SaveTaskInput,
) -> Result<DesktopLocalState, String> {
    let clean_title = input.title.trim().to_string();
    if clean_title.is_empty() {
        return Err("Görev başlığı boş olamaz.".to_string());
    }
    let now = now_millis();

    {
        let mut s = runtime.state.lock().unwrap();
        if input.is_weekly_focus {
            for t in &mut s.payload.tasks {
                if t.is_weekly_focus {
                    t.is_weekly_focus = false;
                    t.updated_at = now;
                }
            }
        }

        let task_id = if let Some(eid) = input.editing_task_id {
            if let Some(existing) = s.payload.tasks.iter_mut().find(|t| t.id == eid) {
                existing.title = clean_title;
                existing.task_type = input.task_type;
                existing.resistance_score = input.resistance_score.clamp(1, 10);
                existing.smallest_first_step = input
                    .smallest_first_step
                    .map(|v| v.trim().to_string())
                    .filter(|v| !v.is_empty());
                existing.is_off_day_task = input.is_off_day_task;
                existing.is_weekly_focus = input.is_weekly_focus;
                existing.updated_at = now;
            }
            eid
        } else {
            let new_id = next_id_from_tasks(&s.payload.tasks);
            s.payload.tasks.push(TaskDto {
                id: new_id,
                title: clean_title,
                task_type: input.task_type,
                resistance_score: input.resistance_score.clamp(1, 10),
                smallest_first_step: input
                    .smallest_first_step
                    .map(|v| v.trim().to_string())
                    .filter(|v| !v.is_empty()),
                is_off_day_task: input.is_off_day_task,
                is_weekly_focus: input.is_weekly_focus,
                is_archived: false,
                created_at: now,
                updated_at: now,
            });
            new_id
        };

        s.payload
            .item_updated_at_millis
            .insert(task_meta_key(task_id), now);

        let key_str = task_id.to_string();
        if input.task_type == TaskType::DailyRoutine {
            if input.tracking_mode == HabitTrackingMode::Auto {
                s.payload.preferences.routine_tracking_modes.remove(&key_str);
            } else {
                s.payload
                    .preferences
                    .routine_tracking_modes
                    .insert(key_str.clone(), input.tracking_mode);
            }
            s.payload
                .preferences
                .routine_reminders
                .insert(key_str, input.reminder_config);
        } else {
            s.payload.preferences.routine_reminders.remove(&key_str);
        }
        s.payload.preferences.updated_at_millis = now;
    }

    runtime.touch_last_active();
    Ok(runtime.persist_and_broadcast(&app, true))
}

#[tauri::command]
fn archive_task(
    app: AppHandle,
    runtime: State<'_, AppRuntime>,
    task_id: i64,
) -> DesktopLocalState {
    let now = now_millis();
    {
        let mut s = runtime.state.lock().unwrap();
        if let Some(task) = s.payload.tasks.iter_mut().find(|t| t.id == task_id) {
            task.is_archived = true;
            task.is_weekly_focus = false;
            task.updated_at = now;
        }
        let key_str = task_id.to_string();
        s.payload.deleted_task_ids.insert(key_str.clone(), now);
        s.payload.preferences.routine_reminders.remove(&key_str);
        s.payload.preferences.routine_tracking_modes.remove(&key_str);
        s.payload
            .pending_evaluations
            .retain(|p| p.task_id != task_id);
        s.payload.preferences.updated_at_millis = now;
    }
    runtime.touch_last_active();
    runtime.persist_and_broadcast(&app, true)
}

#[tauri::command]
fn complete_task(
    app: AppHandle,
    runtime: State<'_, AppRuntime>,
    task_id: i64,
    locked_pre_resistance: i32,
    post_difficulty_score: i32,
    used_timer_minutes: Option<i32>,
) -> Result<ActionFeedbackResponse, String> {
    let now = now_millis();
    let date_key = today_date_key();
    let pre = locked_pre_resistance.clamp(1, 10);
    let post = post_difficulty_score.clamp(1, 10);

    let (island_message, graduated_now) = {
        let mut s = runtime.state.lock().unwrap();
        let task = s
            .payload
            .tasks
            .iter()
            .find(|t| t.id == task_id)
            .cloned()
            .ok_or_else(|| "Görev bulunamadı.".to_string())?;

        let new_log_id = next_id_from_logs(&s.payload.task_logs);
        s.payload.task_logs.push(TaskLogDto {
            id: new_log_id,
            task_id: task.id,
            task_title_snapshot: task.title.clone(),
            task_type_snapshot: task.task_type,
            date_key: date_key.clone(),
            status: LogStatus::Completed,
            pre_tension_score: Some(pre),
            post_difficulty_score: Some(post),
            used_timer_minutes,
            skip_reason: None,
            logged_at: now,
        });
        if let Some(t) = s.payload.tasks.iter_mut().find(|t| t.id == task.id) {
            t.updated_at = now;
        }
        s.payload
            .item_updated_at_millis
            .insert(task_meta_key(task.id), now);
        if let Some(t) = s.payload.tasks.iter_mut().find(|t| t.id == task.id) {
            t.updated_at = now;
        }
        s.payload
            .item_updated_at_millis
            .insert(task_meta_key(task.id), now);
        s.payload
            .item_updated_at_millis
            .insert(log_meta_key(task.id, &date_key), now);
        s.payload
            .item_updated_at_millis
            .insert(eval_meta_key(task.id, &date_key), now);
        s.payload
            .pending_evaluations
            .retain(|p| !(p.task_id == task.id && (p.date_key.is_empty() || p.date_key == date_key)));
        s.payload
            .item_updated_at_millis
            .insert(eval_meta_key(task.id, &date_key), now);
        s.payload
            .pending_evaluations
            .retain(|p| !(p.task_id == task.id && (p.date_key.is_empty() || p.date_key == date_key)));

        let mut just_graduated = false;
        if task.task_type == TaskType::DailyRoutine {
            let mode = s
                .payload
                .preferences
                .routine_tracking_modes
                .get(&task.id.to_string())
                .copied()
                .unwrap_or(HabitTrackingMode::Auto);
            if mode == HabitTrackingMode::Auto
                && !s
                    .payload
                    .preferences
                    .graduated_notified_task_ids
                    .contains(&task.id)
            {
                let status = evaluate_habit_graduation(
                    &s.payload.task_logs,
                    task.id,
                    task.resistance_score,
                    Local::now().date_naive(),
                );
                if status.is_auto_graduated {
                    s.payload
                        .preferences
                        .graduated_notified_task_ids
                        .push(task.id);
                    s.payload.preferences.updated_at_millis = now;
                    just_graduated = true;
                }
            }
        }

        let msg = if just_graduated {
            "Alışkanlık oturdu • Artık tek tıkla tamamlanacak".to_string()
        } else {
            build_scientific_feedback(pre, post, now)
        };
        (Some(msg), just_graduated)
    };

    runtime.touch_last_active();
    let state = runtime.persist_and_broadcast(&app, true);
    Ok(ActionFeedbackResponse {
        state,
        island_message,
        graduated_now,
    })
}

#[tauri::command]
fn quick_complete_graduated(
    app: AppHandle,
    runtime: State<'_, AppRuntime>,
    task_id: i64,
) -> Result<ActionFeedbackResponse, String> {
    let now = now_millis();
    let date_key = today_date_key();

    let island_message = {
        let mut s = runtime.state.lock().unwrap();
        let task = s
            .payload
            .tasks
            .iter()
            .find(|t| t.id == task_id)
            .cloned()
            .ok_or_else(|| "Görev bulunamadı.".to_string())?;

        let status = evaluate_habit_graduation(
            &s.payload.task_logs,
            task.id,
            task.resistance_score,
            Local::now().date_naive(),
        );
        let pre = task.resistance_score.clamp(1, 10);
        let post = status.settled_difficulty_score.clamp(1, 10);

        let log = TaskLogDto {
            id: next_id_from_logs(&s.payload.task_logs),
            task_id: task.id,
            task_title_snapshot: task.title.clone(),
            task_type_snapshot: task.task_type,
            date_key: date_key.clone(),
            status: LogStatus::Completed,
            pre_tension_score: Some(pre),
            post_difficulty_score: Some(post),
            used_timer_minutes: None,
            skip_reason: None,
            logged_at: now,
        };
        let tasks_map: HashMap<i64, &TaskDto> = HashMap::from([(task.id, &task)]);
        let earned = score_for_log(&log, &tasks_map);
        s.payload.task_logs.push(log);
        if let Some(t) = s.payload.tasks.iter_mut().find(|t| t.id == task.id) {
            t.updated_at = now;
        }
        s.payload
            .item_updated_at_millis
            .insert(task_meta_key(task.id), now);
        s.payload
            .item_updated_at_millis
            .insert(log_meta_key(task.id, &date_key), now);
        s.payload
            .item_updated_at_millis
            .insert(eval_meta_key(task.id, &date_key), now);
        s.payload
            .pending_evaluations
            .retain(|p| !(p.task_id == task.id && (p.date_key.is_empty() || p.date_key == date_key)));

        Some(format!("Tamamlandı • +{earned}p"))
    };

    runtime.touch_last_active();
    let state = runtime.persist_and_broadcast(&app, true);
    Ok(ActionFeedbackResponse {
        state,
        island_message,
        graduated_now: false,
    })
}

fn toggle_widget_task_internal(
    app: &AppHandle,
    runtime: &AppRuntime,
    task_id: i64,
) -> Result<DesktopLocalState, String> {
    let now = now_millis();
    let date_key = today_date_key();

    let use_supabase = {
        let mut s = runtime.state.lock().unwrap();
        let task = s
            .payload
            .tasks
            .iter()
            .find(|t| t.id == task_id)
            .cloned()
            .ok_or_else(|| "Görev bulunamadı.".to_string())?;

        let already_completed = s
            .payload
            .task_logs
            .iter()
            .any(|l| l.task_id == task_id && l.date_key == date_key && l.status == LogStatus::Completed);

        if already_completed {
            s.payload.task_logs.retain(|l| {
                !(l.task_id == task_id && l.date_key == date_key && l.status == LogStatus::Completed)
            });
            s.payload
                .pending_evaluations
                .retain(|p| !(p.task_id == task_id && (p.date_key.is_empty() || p.date_key == date_key)));
            if let Some(t) = s.payload.tasks.iter_mut().find(|t| t.id == task_id) {
                t.updated_at = now;
            }
            s.payload
                .item_updated_at_millis
                .insert(task_meta_key(task_id), now);
            s.payload
                .item_updated_at_millis
                .insert(log_meta_key(task_id, &date_key), now);
            s.payload
                .item_updated_at_millis
                .insert(eval_meta_key(task_id, &date_key), now);
        } else {
            let pre = task.resistance_score.clamp(1, 10);
            let mut should_enqueue = true;
            let mut post: Option<i32> = None;

            if task.task_type == TaskType::DailyRoutine {
                let mode = s
                    .payload
                    .preferences
                    .routine_tracking_modes
                    .get(&task.id.to_string())
                    .copied()
                    .unwrap_or(HabitTrackingMode::Auto);
                let status = evaluate_habit_graduation(
                    &s.payload.task_logs,
                    task.id,
                    pre,
                    Local::now().date_naive(),
                );
                if !should_ask_difficulty(&status, mode) {
                    should_enqueue = false;
                    post = Some(status.settled_difficulty_score);
                }
            }

            let new_log_id = next_id_from_logs(&s.payload.task_logs);
            s.payload.task_logs.push(TaskLogDto {
                id: new_log_id,
                task_id: task.id,
                task_title_snapshot: task.title.clone(),
                task_type_snapshot: task.task_type,
                date_key: date_key.clone(),
                status: LogStatus::Completed,
                pre_tension_score: Some(pre),
                post_difficulty_score: post,
                used_timer_minutes: None,
                skip_reason: None,
                logged_at: now,
            });
            if let Some(t) = s.payload.tasks.iter_mut().find(|t| t.id == task.id) {
                t.updated_at = now;
            }
            s.payload
                .item_updated_at_millis
                .insert(task_meta_key(task.id), now);
            s.payload
                .item_updated_at_millis
                .insert(log_meta_key(task.id, &date_key), now);
            if !should_enqueue {
                s.payload
                    .item_updated_at_millis
                    .insert(eval_meta_key(task.id, &date_key), now);
            }

            if should_enqueue {
                s.payload
                    .pending_evaluations
                    .retain(|p| !(p.task_id == task.id && (p.date_key.is_empty() || p.date_key == date_key)));
                s.payload.pending_evaluations.push(PendingEvaluationItem {
                    task_id: task.id,
                    completed_at_millis: now,
                    pre_resistance_snapshot: pre,
                    date_key,
                });
            }
        }
        s.supabase_config.is_authenticated()
    };

    runtime.touch_last_active();
    let state = runtime.persist_and_broadcast(app, !use_supabase);
    if use_supabase {
        let app_clone = app.clone();
        tauri::async_runtime::spawn(async move {
            let rt = app_clone.state::<AppRuntime>();
            let _ = perform_supabase_sync(&app_clone, &rt, true).await;
        });
    }
    Ok(state)
}

#[tauri::command]
fn toggle_widget_task(
    app: AppHandle,
    runtime: State<'_, AppRuntime>,
    task_id: i64,
) -> Result<DesktopLocalState, String> {
    toggle_widget_task_internal(&app, &runtime, task_id)
}

#[tauri::command]
fn submit_pending_evaluation(
    app: AppHandle,
    runtime: State<'_, AppRuntime>,
    task_id: i64,
    completed_at_millis: i64,
    post_difficulty_score: i32,
) -> Result<ActionFeedbackResponse, String> {
    let now = now_millis();
    let post = post_difficulty_score.clamp(1, 10);

    let (island_message, graduated_now, use_supabase) = {
        let mut s = runtime.state.lock().unwrap();
        let item = s
            .payload
            .pending_evaluations
            .iter()
            .find(|p| p.task_id == task_id && p.completed_at_millis == completed_at_millis)
            .or_else(|| s.payload.pending_evaluations.iter().find(|p| p.task_id == task_id))
            .cloned()
            .ok_or_else(|| "Kuyruk öğesi bulunamadı.".to_string())?;

        let target_date = if item.date_key.is_empty() {
            today_date_key()
        } else {
            item.date_key.clone()
        };

        let mut eval_ts = now;
        if let Some(log) = s
            .payload
            .task_logs
            .iter_mut()
            .rev()
            .find(|l| l.task_id == task_id && l.date_key == target_date && l.status == LogStatus::Completed)
        {
            eval_ts = eval_ts.max(log.logged_at + 1);
            log.post_difficulty_score = Some(post);
            log.logged_at = eval_ts;
        }
        if let Some(task) = s.payload.tasks.iter_mut().find(|t| t.id == task_id) {
            eval_ts = eval_ts.max(task.updated_at + 1);
            task.updated_at = eval_ts;
        }

        s.payload
            .item_updated_at_millis
            .insert(task_meta_key(task_id), eval_ts);
        s.payload
            .item_updated_at_millis
            .insert(log_meta_key(task_id, &target_date), eval_ts);
        s.payload
            .item_updated_at_millis
            .insert(eval_meta_key(task_id, &target_date), eval_ts);
        s.payload.pending_evaluations.retain(|p| {
            !(p.task_id == task_id && (p.date_key.is_empty() || p.date_key == target_date))
        });

        let mut just_graduated = false;
        if let Some(task) = s.payload.tasks.iter().find(|t| t.id == task_id).cloned() {
            if task.task_type == TaskType::DailyRoutine {
                let mode = s
                    .payload
                    .preferences
                    .routine_tracking_modes
                    .get(&task.id.to_string())
                    .copied()
                    .unwrap_or(HabitTrackingMode::Auto);
                if mode == HabitTrackingMode::Auto
                    && !s
                        .payload
                        .preferences
                        .graduated_notified_task_ids
                        .contains(&task.id)
                {
                    let status = evaluate_habit_graduation(
                        &s.payload.task_logs,
                        task.id,
                        task.resistance_score,
                        Local::now().date_naive(),
                    );
                    if status.is_auto_graduated {
                        s.payload
                            .preferences
                            .graduated_notified_task_ids
                            .push(task.id);
                        s.payload.preferences.updated_at_millis = eval_ts;
                        just_graduated = true;
                    }
                }
            }
        }

        let msg = if just_graduated {
            "Alışkanlık oturdu • Artık tek tıkla tamamlanacak".to_string()
        } else {
            build_scientific_feedback(item.pre_resistance_snapshot, post, eval_ts)
        };
        (Some(msg), just_graduated, s.supabase_config.is_authenticated())
    };

    runtime.touch_last_active();
    let state = runtime.persist_and_broadcast(&app, !use_supabase);
    if use_supabase {
        let app_clone = app.clone();
        tauri::async_runtime::spawn(async move {
            let rt = app_clone.state::<AppRuntime>();
            let _ = perform_supabase_sync(&app_clone, &rt, true).await;
        });
    }

    Ok(ActionFeedbackResponse {
        state,
        island_message,
        graduated_now,
    })
}

#[tauri::command]
fn skip_task(
    app: AppHandle,
    runtime: State<'_, AppRuntime>,
    task_id: i64,
    reason: SkipReason,
) -> Result<DesktopLocalState, String> {
    let now = now_millis();
    let date_key = today_date_key();
    {
        let mut s = runtime.state.lock().unwrap();
        let task = s
            .payload
            .tasks
            .iter()
            .find(|t| t.id == task_id)
            .cloned()
            .ok_or_else(|| "Görev bulunamadı.".to_string())?;
        let new_id = next_id_from_logs(&s.payload.task_logs);
        s.payload.task_logs.push(TaskLogDto {
            id: new_id,
            task_id: task.id,
            task_title_snapshot: task.title,
            task_type_snapshot: task.task_type,
            date_key: date_key.clone(),
            status: LogStatus::Skipped,
            pre_tension_score: Some(task.resistance_score),
            post_difficulty_score: None,
            used_timer_minutes: None,
            skip_reason: Some(reason),
            logged_at: now,
        });
        if let Some(t) = s.payload.tasks.iter_mut().find(|t| t.id == task.id) {
            t.updated_at = now;
        }
        s.payload
            .item_updated_at_millis
            .insert(task_meta_key(task.id), now);
        s.payload
            .item_updated_at_millis
            .insert(log_meta_key(task.id, &date_key), now);
        s.payload
            .item_updated_at_millis
            .insert(eval_meta_key(task.id, &date_key), now);
        s.payload
            .pending_evaluations
            .retain(|p| !(p.task_id == task.id && (p.date_key.is_empty() || p.date_key == date_key)));
    }
    runtime.touch_last_active();
    Ok(runtime.persist_and_broadcast(&app, true))
}

#[tauri::command]
fn set_off_day_mode(
    app: AppHandle,
    runtime: State<'_, AppRuntime>,
    enabled: bool,
) -> DesktopLocalState {
    let now = now_millis();
    {
        let mut s = runtime.state.lock().unwrap();
        s.payload.preferences.is_off_day_mode = enabled;
        s.payload.preferences.updated_at_millis = now;
    }
    runtime.persist_and_broadcast(&app, true)
}

#[tauri::command]
fn set_theme_mode(
    app: AppHandle,
    runtime: State<'_, AppRuntime>,
    mode: ThemeMode,
) -> DesktopLocalState {
    let now = now_millis();
    {
        let mut s = runtime.state.lock().unwrap();
        s.payload.preferences.theme_mode = mode;
        s.payload.preferences.updated_at_millis = now;
    }
    runtime.persist_and_broadcast(&app, true)
}

#[tauri::command]
fn update_score_targets(
    app: AppHandle,
    runtime: State<'_, AppRuntime>,
    daily: i32,
    weekly: i32,
    monthly: i32,
    yearly: i32,
) -> DesktopLocalState {
    let now = now_millis();
    {
        let mut s = runtime.state.lock().unwrap();
        s.payload.preferences.daily_score_target = daily.clamp(50, 1000);
        s.payload.preferences.weekly_score_target = weekly.clamp(100, 10000);
        s.payload.preferences.monthly_score_target = monthly.clamp(500, 50000);
        s.payload.preferences.yearly_score_target = yearly.clamp(1000, 500000);
        s.payload.preferences.updated_at_millis = now;
    }
    runtime.persist_and_broadcast(&app, true)
}

#[tauri::command]
fn update_focus_preferences(
    app: AppHandle,
    runtime: State<'_, AppRuntime>,
    prefs: FocusPreferences,
) -> DesktopLocalState {
    let now = now_millis();
    {
        let mut s = runtime.state.lock().unwrap();
        s.payload.preferences.focus_preferences = prefs;
        s.payload.preferences.updated_at_millis = now;
    }
    runtime.persist_and_broadcast(&app, true)
}

fn spawn_sync_focus_ends_at(app: &AppHandle, ends_at_iso: Option<String>) {
    let app_clone = app.clone();
    tauri::async_runtime::spawn(async move {
        let rt = app_clone.state::<AppRuntime>();
        let Some(cfg) = ensure_fresh_supabase_config(&app_clone, &rt).await else {
            return;
        };
        let active_iso = Utc::now().to_rfc3339();
        let _ = rt
            .supabase_client
            .update_own_profile_presence(
                &cfg.project_url,
                &cfg.publishable_key,
                &cfg.access_token,
                &cfg.user_id,
                Some(&active_iso),
                Some(ends_at_iso.as_deref()),
            )
            .await;
    });
}

#[tauri::command]
fn start_focus_session(
    app: AppHandle,
    runtime: State<'_, AppRuntime>,
    focus_minutes: i32,
    break_minutes: i32,
    total_cycles: i32,
    task_id: Option<i64>,
    task_title: Option<String>,
    pre_tension_score: Option<i32>,
) -> DesktopLocalState {
    let safe_focus = focus_minutes.clamp(1, 240);
    let safe_break = break_minutes.clamp(0, 60);
    let safe_cycles = total_cycles.clamp(1, 12);
    let now = now_millis();
    {
        let mut s = runtime.state.lock().unwrap();
        s.active_focus_session = Some(ActiveFocusSession {
            task_id,
            task_title,
            pre_tension_score,
            focus_minutes: safe_focus,
            break_minutes: safe_break,
            total_cycles: safe_cycles,
            current_cycle: 1,
            phase: FocusPhase::Focus,
            end_time_millis: now + (safe_focus as i64) * 60_000,
            is_paused: false,
            paused_remaining_seconds: safe_focus * 60,
            completed_triggered: false,
        });
    }
    runtime.touch_last_active();
    let ends_at = runtime.sync_local_focus_ends_at_from_session();
    spawn_sync_focus_ends_at(&app, ends_at);
    runtime.persist_and_broadcast(&app, false)
}

#[tauri::command]
fn toggle_focus_pause(app: AppHandle, runtime: State<'_, AppRuntime>) -> DesktopLocalState {
    let now = now_millis();
    {
        let mut s = runtime.state.lock().unwrap();
        if let Some(ref mut session) = s.active_focus_session {
            if session.is_paused {
                session.is_paused = false;
                session.end_time_millis =
                    now + (session.paused_remaining_seconds.max(1) as i64) * 1000;
            } else {
                session.paused_remaining_seconds =
                    ((session.end_time_millis - now) / 1000).max(0) as i32;
                session.is_paused = true;
            }
        }
    }
    runtime.touch_last_active();
    let ends_at = runtime.sync_local_focus_ends_at_from_session();
    spawn_sync_focus_ends_at(&app, ends_at);
    runtime.persist_and_broadcast(&app, false)
}

#[tauri::command]
fn advance_focus_phase(app: AppHandle, runtime: State<'_, AppRuntime>) -> DesktopLocalState {
    let now = now_millis();
    {
        let mut s = runtime.state.lock().unwrap();
        let next = match s.active_focus_session.clone() {
            Some(cur) if cur.phase == FocusPhase::Focus && cur.break_minutes > 0 => {
                Some(ActiveFocusSession {
                    phase: FocusPhase::Break,
                    end_time_millis: now + (cur.break_minutes as i64) * 60_000,
                    is_paused: false,
                    paused_remaining_seconds: cur.break_minutes * 60,
                    completed_triggered: false,
                    ..cur
                })
            }
            Some(cur) if cur.phase == FocusPhase::Break && cur.current_cycle < cur.total_cycles => {
                Some(ActiveFocusSession {
                    phase: FocusPhase::Focus,
                    current_cycle: cur.current_cycle + 1,
                    end_time_millis: now + (cur.focus_minutes as i64) * 60_000,
                    is_paused: false,
                    paused_remaining_seconds: cur.focus_minutes * 60,
                    completed_triggered: false,
                    ..cur
                })
            }
            _ => None,
        };
        s.active_focus_session = next;
    }
    runtime.touch_last_active();
    let ends_at = runtime.sync_local_focus_ends_at_from_session();
    spawn_sync_focus_ends_at(&app, ends_at);
    runtime.persist_and_broadcast(&app, false)
}

#[tauri::command]
fn stop_focus_session(app: AppHandle, runtime: State<'_, AppRuntime>) -> DesktopLocalState {
    {
        let mut s = runtime.state.lock().unwrap();
        s.active_focus_session = None;
    }
    runtime.touch_last_active();
    let ends_at = runtime.sync_local_focus_ends_at_from_session();
    spawn_sync_focus_ends_at(&app, ends_at);
    runtime.persist_and_broadcast(&app, false)
}

#[tauri::command]
fn set_popover_pinned(
    app: AppHandle,
    runtime: State<'_, AppRuntime>,
    pinned: bool,
) -> DesktopLocalState {
    {
        let mut s = runtime.state.lock().unwrap();
        s.popover_pinned = pinned;
    }
    let is_vis = app
        .get_webview_window("main-popover")
        .and_then(|w| w.is_visible().ok())
        .unwrap_or(false);
    let maybe_gen = runtime
        .popover_idle
        .lock()
        .unwrap()
        .on_pin_changed(pinned, is_vis, now_millis());
    if let Some(expected_gen) = maybe_gen {
        let app_clone = app.clone();
        tauri::async_runtime::spawn(async move {
            tokio::time::sleep(std::time::Duration::from_secs(POPOVER_IDLE_DESTROY_SECS)).await;
            let rt = app_clone.state::<AppRuntime>();
            let pinned_now = rt.state.lock().unwrap().popover_pinned;
            let vis_now = app_clone
                .get_webview_window("main-popover")
                .and_then(|w| w.is_visible().ok())
                .unwrap_or(false);
            let should_destroy = rt.popover_idle.lock().unwrap().should_destroy(
                expected_gen,
                now_millis(),
                pinned_now,
                vis_now,
                POPOVER_IDLE_DESTROY_MS,
            );
            if should_destroy {
                if let Some(win) = app_clone.get_webview_window("main-popover") {
                    let _ = win.destroy();
                }
            }
        });
    }
    runtime.persist_and_broadcast(&app, false)
}

#[tauri::command]
fn set_winter_snow_enabled(
    app: AppHandle,
    runtime: State<'_, AppRuntime>,
    enabled: bool,
) -> DesktopLocalState {
    {
        let mut s = runtime.state.lock().unwrap();
        s.winter_snow_enabled = Some(enabled);
    }
    runtime.persist_and_broadcast(&app, false)
}

pub fn reconcile_autostart_on_launch(state: &mut DesktopLocalState) -> Option<bool> {
    if !state.autostart_initialized {
        state.autostart_initialized = true;
        return Some(state.launch_on_startup);
    }
    None
}

#[tauri::command]
fn set_autostart_enabled(
    app: AppHandle,
    runtime: State<'_, AppRuntime>,
    enabled: bool,
) -> DesktopLocalState {
    let autolaunch = app.autolaunch();
    if enabled {
        let _ = autolaunch.enable();
    } else {
        let _ = autolaunch.disable();
    }
    let actual = autolaunch.is_enabled().unwrap_or(enabled);
    {
        let mut s = runtime.state.lock().unwrap();
        s.autostart_initialized = true;
        s.launch_on_startup = actual;
    }
    runtime.persist_and_broadcast(&app, false)
}

#[tauri::command]
fn set_widget_options(
    app: AppHandle,
    runtime: State<'_, AppRuntime>,
    label: String,
    locked: Option<bool>,
    layer_mode: Option<WidgetLayerMode>,
    visible: Option<bool>,
) -> DesktopLocalState {
    {
        let mut s = runtime.state.lock().unwrap();
        let w = if label == "widget-tasks" {
            &mut s.widget_tasks
        } else {
            &mut s.widget_routines
        };
        if let Some(l) = locked {
            w.locked = l;
        }
        if let Some(m) = layer_mode {
            w.layer_mode = m;
        }
        if let Some(v) = visible {
            w.visible = v;
        }
    }

    runtime.persist_and_broadcast(&app, false)
}

#[tauri::command]
fn open_popover_from_widget(app: AppHandle) {
    toggle_popover(&app, true);
}

async fn refresh_social_state(app: &AppHandle, runtime: &AppRuntime) -> Result<(), String> {
    let Some(cfg) = ensure_fresh_supabase_config(app, runtime).await else {
        return Err("Oturum açık değil.".to_string());
    };

    let own_profile = runtime
        .supabase_client
        .fetch_own_profile(&cfg.project_url, &cfg.publishable_key, &cfg.access_token, &cfg.user_id)
        .await
        .ok()
        .flatten();

    let friendships = runtime
        .supabase_client
        .fetch_friendships(&cfg.project_url, &cfg.publishable_key, &cfg.access_token)
        .await;
    let shared_items = runtime
        .supabase_client
        .fetch_shared_items(&cfg.project_url, &cfg.publishable_key, &cfg.access_token)
        .await;
    let shared_completions = runtime
        .supabase_client
        .fetch_shared_completions(&cfg.project_url, &cfg.publishable_key, &cfg.access_token)
        .await;

    let (prev_social, uid) = {
        let s = runtime.state.lock().unwrap();
        (s.social.clone(), cfg.user_id.clone())
    };

    let friendships_val = friendships.unwrap_or(prev_social.friendships);
    let items_val = shared_items.unwrap_or(prev_social.shared_items);
    let prev_logged_map: HashMap<(String, String, String), String> = prev_social
        .shared_completions
        .iter()
        .filter(|c| !c.logged_date_key.is_empty())
        .map(|c| {
            (
                (c.item_id.clone(), c.user_id.clone(), c.completion_date.clone()),
                c.logged_date_key.clone(),
            )
        })
        .collect();
    let completions_val: Vec<_> = shared_completions
        .unwrap_or(prev_social.shared_completions)
        .into_iter()
        .map(|mut c| {
            if c.logged_date_key.is_empty() {
                if let Some(prev_key) = prev_logged_map.get(&(
                    c.item_id.clone(),
                    c.user_id.clone(),
                    c.completion_date.clone(),
                )) {
                    c.logged_date_key = prev_key.clone();
                }
            }
            c
        })
        .collect();

    let mut related_ids: std::collections::HashSet<String> = std::collections::HashSet::new();
    related_ids.insert(uid.clone());
    for f in &friendships_val {
        if !f.requester_id.is_empty() {
            related_ids.insert(f.requester_id.clone());
        }
        if !f.addressee_id.is_empty() {
            related_ids.insert(f.addressee_id.clone());
        }
    }
    for it in &items_val {
        if !it.owner_id.is_empty() {
            related_ids.insert(it.owner_id.clone());
        }
        if !it.partner_id.is_empty() {
            related_ids.insert(it.partner_id.clone());
        }
    }
    let id_vec: Vec<String> = related_ids.into_iter().collect();
    let fetched_profiles = runtime
        .supabase_client
        .fetch_profiles_by_ids(&cfg.project_url, &cfg.publishable_key, &cfg.access_token, &id_vec)
        .await
        .unwrap_or_default();

    let mut profiles_by_id = prev_social.profiles_by_id;
    if let Some(ref p) = own_profile {
        if !p.id.is_empty() {
            profiles_by_id.insert(p.id.clone(), p.clone());
        }
    }
    for p in fetched_profiles {
        if !p.id.is_empty() {
            profiles_by_id.insert(p.id.clone(), p);
        }
    }

    let my_profile = own_profile
        .or_else(|| profiles_by_id.get(&uid).cloned())
        .or(prev_social.my_profile);

    {
        let mut s = runtime.state.lock().unwrap();
        s.social = SocialCacheState {
            my_profile,
            profiles_by_id,
            friendships: friendships_val,
            shared_items: items_val,
            shared_completions: completions_val,
            last_synced_at_millis: now_millis(),
        };
    }
    runtime.persist_and_broadcast(app, false);
    Ok(())
}

async fn finalize_authenticated_session(
    app: &AppHandle,
    runtime: &AppRuntime,
    session: SupabaseAuthSession,
) -> Result<String, String> {
    let normalized = normalize_supabase_root_url(supabase_config::PROJECT_URL);
    let publishable_key = supabase_config::PUBLISHABLE_KEY;
    {
        let mut s = runtime.state.lock().unwrap();
        let device_id = ensure_device_id(&mut s);
        s.supabase_config = SupabaseConfig {
            project_url: normalized,
            publishable_key: publishable_key.to_string(),
            email: session.email,
            access_token: session.access_token,
            refresh_token: session.refresh_token,
            access_token_expires_at_millis: session.expires_at_millis,
            user_id: session.user_id,
            device_id,
            last_synced_at_millis: 0,
            last_sync_status: "Giriş başarılı, yerel verilerin korunarak eşitleniyor...".to_string(),
        };
    }
    runtime.persist_and_broadcast(app, false);
    runtime.realtime_wake.notify_one();
    let sync_msg = perform_supabase_sync(app, runtime, false).await?;
    let _ = refresh_social_state(app, runtime).await;
    Ok(sync_msg)
}

async fn set_shared_item_status_internal(
    app: &AppHandle,
    runtime: &AppRuntime,
    item_id: String,
    item_type: String,
    status: Option<String>,
) -> Result<DesktopLocalState, String> {
    let Some(cfg) = ensure_fresh_supabase_config(app, runtime).await else {
        return Err("Oturum açık değil.".to_string());
    };
    let local_today = today_date_key();
    let date_key = shared_completion_date_for(&item_type, &local_today);
    let normalized_status = status.as_deref().map(|s| {
        if s.trim().eq_ignore_ascii_case(SHARED_STATUS_SKIPPED) {
            SHARED_STATUS_SKIPPED
        } else {
            SHARED_STATUS_DONE
        }
    });

    let prev_completions = {
        let mut s = runtime.state.lock().unwrap();
        let prev = s.social.shared_completions.clone();
        set_local_shared_status(
            &mut s.social.shared_completions,
            &item_id,
            &cfg.user_id,
            &date_key,
            normalized_status,
            &local_today,
        );
        prev
    };
    let optimistic_state = {
        runtime.touch_last_active();
        runtime.persist_and_broadcast(app, false)
    };

    let push_res = if let Some(st) = normalized_status {
        runtime
            .supabase_client
            .upsert_shared_completion(
                &cfg.project_url,
                &cfg.publishable_key,
                &cfg.access_token,
                &item_id,
                &cfg.user_id,
                &date_key,
                st,
            )
            .await
    } else {
        runtime
            .supabase_client
            .delete_shared_completion(
                &cfg.project_url,
                &cfg.publishable_key,
                &cfg.access_token,
                &item_id,
                &cfg.user_id,
                &date_key,
            )
            .await
    };

    if let Err(err) = push_res {
        {
            let mut s = runtime.state.lock().unwrap();
            s.social.shared_completions = prev_completions;
        }
        runtime.persist_and_broadcast(app, false);
        return Err(err);
    }

    Ok(optimistic_state)
}

async fn toggle_shared_completion_internal(
    app: &AppHandle,
    runtime: &AppRuntime,
    item_id: String,
    item_type: String,
) -> Result<DesktopLocalState, String> {
    let local_today = today_date_key();
    let date_key = shared_completion_date_for(&item_type, &local_today);
    let next_status = {
        let s = runtime.state.lock().unwrap();
        let uid = &s.supabase_config.user_id;
        let already_done = s.social.shared_completions.iter().any(|c| {
            c.item_id == item_id
                && c.user_id == *uid
                && c.completion_date == date_key
                && parse_shared_status(Some(c.status.as_str())) == SharedCompletionStatus::Done
        });
        if already_done {
            None
        } else {
            Some(SHARED_STATUS_DONE.to_string())
        }
    };
    set_shared_item_status_internal(app, runtime, item_id, item_type, next_status).await
}

async fn toggle_shared_skip_internal(
    app: &AppHandle,
    runtime: &AppRuntime,
    item_id: String,
    item_type: String,
) -> Result<DesktopLocalState, String> {
    let local_today = today_date_key();
    let date_key = shared_completion_date_for(&item_type, &local_today);
    let next_status = {
        let s = runtime.state.lock().unwrap();
        let uid = &s.supabase_config.user_id;
        let already_skipped = s.social.shared_completions.iter().any(|c| {
            c.item_id == item_id
                && c.user_id == *uid
                && c.completion_date == date_key
                && parse_shared_status(Some(c.status.as_str())) == SharedCompletionStatus::Skipped
        });
        if already_skipped {
            None
        } else {
            Some(SHARED_STATUS_SKIPPED.to_string())
        }
    };
    set_shared_item_status_internal(app, runtime, item_id, item_type, next_status).await
}

fn toggle_widget_skip_task_internal(
    app: &AppHandle,
    runtime: &AppRuntime,
    task_id: i64,
) -> Result<DesktopLocalState, String> {
    let now = now_millis();
    let date_key = today_date_key();
    let use_supabase = {
        let mut s = runtime.state.lock().unwrap();
        let task = s
            .payload
            .tasks
            .iter()
            .find(|t| t.id == task_id)
            .cloned()
            .ok_or_else(|| "Görev bulunamadı.".to_string())?;

        let already_skipped = s
            .payload
            .task_logs
            .iter()
            .any(|l| l.task_id == task_id && l.date_key == date_key && l.status == LogStatus::Skipped);

        if already_skipped {
            s.payload.task_logs.retain(|l| {
                !(l.task_id == task_id && l.date_key == date_key && l.status == LogStatus::Skipped)
            });
        } else {
            s.payload
                .task_logs
                .retain(|l| !(l.task_id == task_id && l.date_key == date_key));
            let new_id = next_id_from_logs(&s.payload.task_logs);
            s.payload.task_logs.push(TaskLogDto {
                id: new_id,
                task_id: task.id,
                task_title_snapshot: task.title,
                task_type_snapshot: task.task_type,
                date_key: date_key.clone(),
                status: LogStatus::Skipped,
                pre_tension_score: Some(task.resistance_score),
                post_difficulty_score: None,
                used_timer_minutes: None,
                skip_reason: Some(SkipReason::Fatigue),
                logged_at: now,
            });
        }
        if let Some(t) = s.payload.tasks.iter_mut().find(|t| t.id == task_id) {
            t.updated_at = now;
        }
        s.payload
            .item_updated_at_millis
            .insert(task_meta_key(task_id), now);
        s.payload
            .item_updated_at_millis
            .insert(log_meta_key(task_id, &date_key), now);
        s.payload
            .item_updated_at_millis
            .insert(eval_meta_key(task_id, &date_key), now);
        s.payload
            .pending_evaluations
            .retain(|p| !(p.task_id == task_id && (p.date_key.is_empty() || p.date_key == date_key)));
        s.supabase_config.is_authenticated()
    };

    runtime.touch_last_active();
    let state = runtime.persist_and_broadcast(app, !use_supabase);
    if use_supabase {
        let app_clone = app.clone();
        tauri::async_runtime::spawn(async move {
            let rt = app_clone.state::<AppRuntime>();
            let _ = perform_supabase_sync(&app_clone, &rt, true).await;
        });
    }
    Ok(state)
}

#[tauri::command]
async fn connect_supabase_and_sync(
    app: AppHandle,
    runtime: State<'_, AppRuntime>,
    email: String,
    password: String,
) -> Result<String, String> {
    auth_sign_in(app, runtime, email, password).await
}

#[tauri::command]
async fn auth_sign_in(
    app: AppHandle,
    runtime: State<'_, AppRuntime>,
    email: String,
    password: String,
) -> Result<String, String> {
    let normalized = normalize_supabase_root_url(supabase_config::PROJECT_URL);
    let publishable_key = supabase_config::PUBLISHABLE_KEY;
    if email.trim().is_empty() || password.is_empty() {
        return Err("E-posta ve şifre gereklidir.".to_string());
    }

    let session = runtime
        .supabase_client
        .sign_in_with_password(&normalized, publishable_key, &email, &password)
        .await?;

    finalize_authenticated_session(&app, &runtime, session).await
}

#[tauri::command]
async fn auth_sign_up(
    app: AppHandle,
    runtime: State<'_, AppRuntime>,
    display_name: String,
    email: String,
    password: String,
) -> Result<AuthSignUpResponse, String> {
    let normalized = normalize_supabase_root_url(supabase_config::PROJECT_URL);
    let publishable_key = supabase_config::PUBLISHABLE_KEY;
    if display_name.trim().is_empty() || email.trim().is_empty() || password.len() < 6 {
        return Err("Ad, e-posta ve en az 6 karakterlik şifre gereklidir.".to_string());
    }

    let outcome = runtime
        .supabase_client
        .sign_up_with_email(&normalized, publishable_key, &display_name, &email, &password)
        .await?;

    match outcome {
        SignUpOutcome::Authenticated(session) => {
            let email_out = session.email.clone();
            let msg = finalize_authenticated_session(&app, &runtime, session).await?;
            Ok(AuthSignUpResponse {
                status: "authenticated".to_string(),
                email: email_out,
                message: msg,
            })
        }
        SignUpOutcome::OtpPending(pending_email) => Ok(AuthSignUpResponse {
            status: "otp_pending".to_string(),
            email: pending_email,
            message: "E-postana 6 haneli doğrulama kodu gönderildi.".to_string(),
        }),
    }
}

#[tauri::command]
async fn auth_verify_otp(
    app: AppHandle,
    runtime: State<'_, AppRuntime>,
    email: String,
    token: String,
) -> Result<String, String> {
    let normalized = normalize_supabase_root_url(supabase_config::PROJECT_URL);
    let publishable_key = supabase_config::PUBLISHABLE_KEY;
    let session = runtime
        .supabase_client
        .verify_sign_up_otp(&normalized, publishable_key, &email, &token)
        .await?;
    finalize_authenticated_session(&app, &runtime, session).await
}

#[tauri::command]
async fn auth_resend_otp(
    runtime: State<'_, AppRuntime>,
    email: String,
) -> Result<String, String> {
    let normalized = normalize_supabase_root_url(supabase_config::PROJECT_URL);
    let publishable_key = supabase_config::PUBLISHABLE_KEY;
    runtime
        .supabase_client
        .resend_sign_up_otp(&normalized, publishable_key, &email)
        .await?;
    Ok("6 haneli doğrulama kodu tekrar gönderildi.".to_string())
}

#[tauri::command]
async fn auth_send_password_reset(
    runtime: State<'_, AppRuntime>,
    email: String,
) -> Result<String, String> {
    let normalized = normalize_supabase_root_url(supabase_config::PROJECT_URL);
    let publishable_key = supabase_config::PUBLISHABLE_KEY;
    runtime
        .supabase_client
        .request_password_recovery(&normalized, publishable_key, &email)
        .await?;
    Ok("E-postana 6 haneli şifre sıfırlama kodu gönderildi.".to_string())
}

#[tauri::command]
async fn auth_confirm_password_reset(
    app: AppHandle,
    runtime: State<'_, AppRuntime>,
    email: String,
    token: String,
    new_password: String,
) -> Result<String, String> {
    if new_password.chars().count() < 6 {
        return Err("Yeni şifre en az 6 karakter olmalı.".to_string());
    }
    let normalized = normalize_supabase_root_url(supabase_config::PROJECT_URL);
    let publishable_key = supabase_config::PUBLISHABLE_KEY;
    let session = runtime
        .supabase_client
        .verify_recovery_otp(&normalized, publishable_key, &email, &token)
        .await?;
    runtime
        .supabase_client
        .update_user_password(
            &normalized,
            publishable_key,
            &session.access_token,
            &new_password,
        )
        .await?;
    finalize_authenticated_session(&app, &runtime, session).await
}

#[tauri::command]
fn sign_out_supabase(
    app: AppHandle,
    runtime: State<'_, AppRuntime>,
) -> DesktopLocalState {
    auth_sign_out(app, runtime)
}

#[tauri::command]
fn auth_sign_out(
    app: AppHandle,
    runtime: State<'_, AppRuntime>,
) -> DesktopLocalState {
    {
        let mut s = runtime.state.lock().unwrap();
        let device_id = ensure_device_id(&mut s);
        s.supabase_config = SupabaseConfig {
            device_id,
            ..Default::default()
        };
        s.social = SocialCacheState::default();
        s.realtime_connected = false;
    }
    if let Ok(mut sig) = runtime.last_synced_profile_sig.lock() {
        *sig = None;
    }
    if let Ok(mut pushed) = runtime.last_activity_pushed_ms.lock() {
        *pushed = 0;
    }
    runtime.persist_and_broadcast(&app, false)
}

#[tauri::command]
async fn add_friend_by_code(
    app: AppHandle,
    runtime: State<'_, AppRuntime>,
    code: String,
) -> Result<String, String> {
    let Some(cfg) = ensure_fresh_supabase_config(&app, &runtime).await else {
        return Err("Önce hesabına giriş yap.".to_string());
    };
    let target = runtime
        .supabase_client
        .lookup_profile_by_code(&cfg.project_url, &cfg.publishable_key, &cfg.access_token, &code)
        .await?
        .ok_or_else(|| "Bu Kokina Koduna ait kullanıcı bulunamadı.".to_string())?;

    if target.id == cfg.user_id {
        return Err("Kendi Kokina Kodunu ekleyemezsin.".to_string());
    }

    runtime
        .supabase_client
        .send_friend_request(
            &cfg.project_url,
            &cfg.publishable_key,
            &cfg.access_token,
            &cfg.user_id,
            &target.id,
        )
        .await?;
    let _ = refresh_social_state(&app, &runtime).await;
    let label = if target.display_name.is_empty() {
        target.friend_code
    } else {
        target.display_name
    };
    Ok(format!("{label} kişisine arkadaşlık isteği gönderildi."))
}

#[tauri::command]
async fn respond_friend_request(
    app: AppHandle,
    runtime: State<'_, AppRuntime>,
    friendship_id: String,
    accept: bool,
) -> Result<DesktopLocalState, String> {
    let Some(cfg) = ensure_fresh_supabase_config(&app, &runtime).await else {
        return Err("Oturum açık değil.".to_string());
    };
    if accept {
        runtime
            .supabase_client
            .accept_friend_request(
                &cfg.project_url,
                &cfg.publishable_key,
                &cfg.access_token,
                &friendship_id,
            )
            .await?;
    } else {
        runtime
            .supabase_client
            .delete_friendship(
                &cfg.project_url,
                &cfg.publishable_key,
                &cfg.access_token,
                &friendship_id,
            )
            .await?;
    }
    let _ = refresh_social_state(&app, &runtime).await;
    Ok(runtime.state.lock().unwrap().clone())
}

#[tauri::command]
async fn remove_friend(
    app: AppHandle,
    runtime: State<'_, AppRuntime>,
    friendship_id: String,
) -> Result<DesktopLocalState, String> {
    respond_friend_request(app, runtime, friendship_id, false).await
}

#[tauri::command]
async fn create_shared_item(
    app: AppHandle,
    runtime: State<'_, AppRuntime>,
    title: String,
    item_type: String,
    partner_id: String,
    friendship_id: Option<String>,
) -> Result<DesktopLocalState, String> {
    let cleaned = title.trim().to_string();
    if cleaned.is_empty() {
        return Err("Başlık boş olamaz.".to_string());
    }
    let Some(cfg) = ensure_fresh_supabase_config(&app, &runtime).await else {
        return Err("Ortak öğe eklemek için giriş yap.".to_string());
    };
    let fid = friendship_id.unwrap_or_default();
    runtime
        .supabase_client
        .create_shared_item(
            &cfg.project_url,
            &cfg.publishable_key,
            &cfg.access_token,
            &cfg.user_id,
            &partner_id,
            &fid,
            &cleaned,
            &item_type,
        )
        .await?;
    runtime.touch_last_active();
    let _ = refresh_social_state(&app, &runtime).await;
    Ok(runtime.state.lock().unwrap().clone())
}

#[tauri::command]
async fn update_shared_item(
    app: AppHandle,
    runtime: State<'_, AppRuntime>,
    item_id: String,
    title: String,
    item_type: Option<String>,
) -> Result<DesktopLocalState, String> {
    let cleaned = title.trim().to_string();
    if cleaned.is_empty() {
        return Err("Başlık boş olamaz.".to_string());
    }
    let Some(cfg) = ensure_fresh_supabase_config(&app, &runtime).await else {
        return Err("Ortak öğe düzenlemek için giriş yap.".to_string());
    };
    runtime
        .supabase_client
        .update_shared_item(
            &cfg.project_url,
            &cfg.publishable_key,
            &cfg.access_token,
            &item_id,
            &cleaned,
            item_type.as_deref(),
        )
        .await?;
    {
        let mut s = runtime.state.lock().unwrap();
        update_local_shared_item(
            &mut s.social,
            &item_id,
            &cleaned,
            item_type.as_deref(),
        );
    }
    runtime.touch_last_active();
    let _ = runtime.persist_and_broadcast(&app, false);
    let _ = refresh_social_state(&app, &runtime).await;
    Ok(runtime.state.lock().unwrap().clone())
}

#[tauri::command]
async fn toggle_shared_completion(
    app: AppHandle,
    runtime: State<'_, AppRuntime>,
    item_id: String,
    item_type: String,
) -> Result<DesktopLocalState, String> {
    toggle_shared_completion_internal(&app, &runtime, item_id, item_type).await
}

#[tauri::command]
async fn set_shared_item_status(
    app: AppHandle,
    runtime: State<'_, AppRuntime>,
    item_id: String,
    item_type: String,
    status: Option<String>,
) -> Result<DesktopLocalState, String> {
    set_shared_item_status_internal(&app, &runtime, item_id, item_type, status).await
}

#[tauri::command]
async fn delete_shared_item(
    app: AppHandle,
    runtime: State<'_, AppRuntime>,
    item_id: String,
) -> Result<DesktopLocalState, String> {
    let Some(cfg) = ensure_fresh_supabase_config(&app, &runtime).await else {
        return Err("Oturum açık değil.".to_string());
    };
    runtime
        .supabase_client
        .delete_shared_item(
            &cfg.project_url,
            &cfg.publishable_key,
            &cfg.access_token,
            &item_id,
        )
        .await?;
    runtime.touch_last_active();
    let _ = refresh_social_state(&app, &runtime).await;
    Ok(runtime.state.lock().unwrap().clone())
}

#[tauri::command]
async fn sync_primary_now(
    app: AppHandle,
    runtime: State<'_, AppRuntime>,
) -> Result<String, String> {
    let has_supabase = runtime
        .state
        .lock()
        .unwrap()
        .supabase_config
        .is_authenticated();
    if has_supabase {
        let msg = perform_supabase_sync(&app, &runtime, false).await?;
        let _ = refresh_social_state(&app, &runtime).await;
        Ok(msg)
    } else {
        perform_sync_now(&app, &runtime, false, false).await
    }
}

#[tauri::command]
async fn check_updates_now(
    window: tauri::WebviewWindow,
    app: AppHandle,
    force: bool,
) -> Result<String, String> {
    if window.label() != "main-popover" {
        return Err("Güncelleme kontrolü yalnızca ana pencereden yapılabilir.".to_string());
    }
    run_update_check_internal(&app, force).await
}

#[tauri::command]
fn open_external_url(app: AppHandle, url: String) -> Result<(), String> {
    app.opener()
        .open_url(url, None::<&str>)
        .map_err(|e| format!("Tarayıcı açılamadı: {e}"))
}

#[tauri::command]
async fn save_and_sync_now(
    app: AppHandle,
    runtime: State<'_, AppRuntime>,
    token: String,
    gist_id: String,
) -> Result<String, String> {
    {
        let mut s = runtime.state.lock().unwrap();
        s.sync_config.token = token.trim().to_string();
        s.sync_config.gist_id = gist_id.trim().to_string();
        s.sync_config.last_etag = None;
    }
    runtime.persist_and_broadcast(&app, false);
    perform_sync_now(&app, &runtime, false, false).await
}

#[tauri::command]
fn export_backup_json(runtime: State<'_, AppRuntime>, file_path: String) -> Result<String, String> {
    let payload = {
        let s = runtime.state.lock().unwrap();
        let mut p = s.payload.clone();
        p.exported_at_epoch_ms = now_millis();
        p
    };
    let raw = serde_json::to_string_pretty(&payload).map_err(|e| format!("JSON hatası: {e}"))?;
    fs::write(&file_path, raw).map_err(|e| format!("Dosya yazılamadı: {e}"))?;
    Ok(format!(
        "Yedekleme tamamlandı ({} görev, {} kayıt).",
        payload.tasks.len(),
        payload.task_logs.len()
    ))
}

#[tauri::command]
fn import_backup_json(
    app: AppHandle,
    runtime: State<'_, AppRuntime>,
    file_path: String,
) -> Result<String, String> {
    let raw = fs::read_to_string(&file_path).map_err(|e| format!("Dosya okunamadı: {e}"))?;
    let imported: KokinaSyncPayload =
        serde_json::from_str(&raw).map_err(|e| format!("Geçersiz yedek formatı: {e}"))?;
    if imported.schema_version <= 0 || imported.schema_version > 1 {
        return Err(format!("Desteklenmeyen şema sürümü: {}", imported.schema_version));
    }
    let count_tasks = imported.tasks.len();
    let count_logs = imported.task_logs.len();
    {
        let mut s = runtime.state.lock().unwrap();
        s.payload = imported;
    }
    runtime.persist_and_broadcast(&app, true);
    Ok(format!(
        "Geri yükleme tamamlandı ({count_tasks} görev, {count_logs} kayıt)."
    ))
}

#[tauri::command]
fn read_audio_file_base64(file_path: String) -> Result<String, String> {
    let bytes = fs::read(&file_path).map_err(|e| format!("Ses dosyası okunamadı: {e}"))?;
    let ext = std::path::Path::new(&file_path)
        .extension()
        .and_then(|e| e.to_str())
        .unwrap_or("mp3")
        .to_lowercase();
    let mime = match ext.as_str() {
        "wav" => "audio/wav",
        "ogg" => "audio/ogg",
        "m4a" => "audio/mp4",
        _ => "audio/mpeg",
    };
    // Hafif base64 kodlayıcı (ek crate gerektirmez)
    const TABLE: &[u8; 64] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    let mut out = String::with_capacity((bytes.len() + 2) / 3 * 4);
    for chunk in bytes.chunks(3) {
        let b0 = chunk[0] as u32;
        let b1 = if chunk.len() > 1 { chunk[1] as u32 } else { 0 };
        let b2 = if chunk.len() > 2 { chunk[2] as u32 } else { 0 };
        let triple = (b0 << 16) | (b1 << 8) | b2;
        out.push(TABLE[((triple >> 18) & 0x3F) as usize] as char);
        out.push(TABLE[((triple >> 12) & 0x3F) as usize] as char);
        out.push(if chunk.len() > 1 {
            TABLE[((triple >> 6) & 0x3F) as usize] as char
        } else {
            '='
        });
        out.push(if chunk.len() > 2 {
            TABLE[(triple & 0x3F) as usize] as char
        } else {
            '='
        });
    }
    Ok(format!("data:{mime};base64,{out}"))
}

// ==================== BACKGROUND SCHEDULER ====================

fn spawn_background_loops(app: AppHandle) {
    // 1) Debounced push döngüsü (Supabase 1.5 sn, Gist 3 sn)
    let app_push = app.clone();
    tauri::async_runtime::spawn(async move {
        let runtime = app_push.state::<AppRuntime>();
        loop {
            runtime.push_notify.notified().await;
            let use_supabase = runtime
                .state
                .lock()
                .unwrap()
                .supabase_config
                .is_authenticated();
            let wait_ms = if use_supabase { 1500 } else { 3000 };
            tokio::time::sleep(std::time::Duration::from_millis(wait_ms)).await;
            if use_supabase {
                let _ = perform_supabase_sync(&app_push, &runtime, true).await;
            } else {
                let _ = perform_sync_now(&app_push, &runtime, false, true).await;
            }
        }
    });

    // 1.5) Debounced profil puan / hedef / Off-Day senkronu (1.2 sn)
    let app_prof = app.clone();
    tauri::async_runtime::spawn(async move {
        let runtime = app_prof.state::<AppRuntime>();
        loop {
            runtime.profile_sync_notify.notified().await;
            tokio::time::sleep(std::time::Duration::from_millis(1200)).await;
            let Some(cfg) = ensure_fresh_supabase_config(&app_prof, &runtime).await else {
                continue;
            };
            let today = today_date_key();
            let (points, target, off_day) = {
                let s = runtime.state.lock().unwrap();
                let pts = compute_today_total_score(&s, &today).max(0);
                let tgt = s.payload.preferences.daily_score_target.max(1);
                let od = s.payload.preferences.is_off_day_mode;
                (pts, tgt, od)
            };
            let sig = format!("{points}|{target}|{off_day}|{today}");
            let already = runtime
                .last_synced_profile_sig
                .lock()
                .map(|g| g.as_deref() == Some(sig.as_str()))
                .unwrap_or(false);
            if already {
                continue;
            }
            let updated_at_iso = Utc::now().to_rfc3339();
            if runtime
                .supabase_client
                .update_own_profile_stats(
                    &cfg.project_url,
                    &cfg.publishable_key,
                    &cfg.access_token,
                    &cfg.user_id,
                    points,
                    target,
                    off_day,
                    &today,
                    &updated_at_iso,
                    Some(&updated_at_iso),
                )
                .await
                .is_ok()
            {
                if let Ok(mut g) = runtime.last_synced_profile_sig.lock() {
                    *g = Some(sig);
                }
                if let Ok(mut pushed) = runtime.last_activity_pushed_ms.lock() {
                    *pushed = now_millis();
                }
                let mut changed = false;
                {
                    let mut s = runtime.state.lock().unwrap();
                    if let Some(ref mut mp) = s.social.my_profile {
                        mp.daily_points = points;
                        mp.daily_target = target;
                        mp.is_off_day = off_day;
                        mp.stats_date = today.clone();
                        mp.updated_at = updated_at_iso.clone();
                        mp.last_active_at = Some(updated_at_iso.clone());
                        let updated = mp.clone();
                        s.social.profiles_by_id.insert(cfg.user_id.clone(), updated);
                        changed = true;
                    }
                }
                if changed {
                    let snap = runtime.state.lock().unwrap().clone();
                    runtime.save_to_disk(&snap);
                    runtime.refresh_native_widgets(&snap);
                    let _ = app_prof.emit("kokina-state-updated", &snap);
                }
            }
        }
    });

    // 1.6) Debounced last_active_at presence senkronu (2.5 sn)
    let app_act = app.clone();
    tauri::async_runtime::spawn(async move {
        let runtime = app_act.state::<AppRuntime>();
        loop {
            runtime.activity_sync_notify.notified().await;
            tokio::time::sleep(std::time::Duration::from_millis(2500)).await;
            let now_ms = now_millis();
            let last_ms = runtime
                .last_activity_pushed_ms
                .lock()
                .map(|g| *g)
                .unwrap_or(0);
            if last_ms > 0 && now_ms.saturating_sub(last_ms) < ACTIVITY_PUSH_DEBOUNCE_MS {
                continue;
            }
            let Some(cfg) = ensure_fresh_supabase_config(&app_act, &runtime).await else {
                continue;
            };
            let active_iso = {
                let s = runtime.state.lock().unwrap();
                s.social
                    .my_profile
                    .as_ref()
                    .and_then(|mp| mp.last_active_at.clone())
            }
            .unwrap_or_else(|| Utc::now().to_rfc3339());
            if runtime
                .supabase_client
                .update_own_profile_presence(
                    &cfg.project_url,
                    &cfg.publishable_key,
                    &cfg.access_token,
                    &cfg.user_id,
                    Some(&active_iso),
                    None,
                )
                .await
                .is_ok()
            {
                if let Ok(mut g) = runtime.last_activity_pushed_ms.lock() {
                    *g = now_millis();
                }
            }
        }
    });

    // 2) Supabase Realtime WebSocket dinleyicisi (25 sn heartbeat + üstel geri çekilme)
    let app_rt = app.clone();
    tauri::async_runtime::spawn(async move {
        let runtime = app_rt.state::<AppRuntime>();
        let mut backoff_secs: u64 = 2;

        loop {
            let Some(cfg) = ensure_fresh_supabase_config(&app_rt, &runtime).await else {
                runtime.realtime_wake.notified().await;
                backoff_secs = 2;
                continue;
            };

            let ws_url = to_realtime_ws_url(&cfg.project_url, &cfg.publishable_key);
            if ws_url.is_empty() {
                runtime.realtime_wake.notified().await;
                continue;
            }

            let local_device_id = {
                let mut s = runtime.state.lock().unwrap();
                ensure_device_id(&mut s)
            };

            match tokio_tungstenite::connect_async(&ws_url).await {
                Ok((ws_stream, _)) => {
                    backoff_secs = 2;
                    {
                        let mut s = runtime.state.lock().unwrap();
                        s.realtime_connected = true;
                    }
                    runtime.persist_and_broadcast(&app_rt, false);

                    let (mut write, mut read) = ws_stream.split();
                    let join_payload = json!({
                        "topic": "realtime:public:kokina_sync",
                        "event": "phx_join",
                        "payload": {
                            "config": {
                                "broadcast": { "self": false },
                                "presence": { "key": "" },
                                "postgres_changes": [{
                                    "event": "*",
                                    "schema": "public",
                                    "table": "kokina_sync",
                                    "filter": format!("user_id=eq.{}", cfg.user_id)
                                }]
                            },
                            "access_token": cfg.access_token
                        },
                        "ref": "1"
                    });
                    let _ = write.send(Message::Text(join_payload.to_string())).await;

                    let join_social = json!({
                        "topic": "realtime:public:kokina_social",
                        "event": "phx_join",
                        "payload": {
                            "config": {
                                "broadcast": { "self": false },
                                "presence": { "key": "" },
                                "postgres_changes": [
                                    { "event": "*", "schema": "public", "table": "friendships" },
                                    { "event": "*", "schema": "public", "table": "shared_items" },
                                    { "event": "*", "schema": "public", "table": "shared_completions" },
                                    { "event": "*", "schema": "public", "table": "profiles" }
                                ]
                            },
                            "access_token": cfg.access_token
                        },
                        "ref": "2"
                    });
                    let _ = write.send(Message::Text(join_social.to_string())).await;

                    // İlk bağlantıda sosyal veriyi anında tazele (main-popover kapalı olsa bile widget güncellenir)
                    let app_init_social = app_rt.clone();
                    tauri::async_runtime::spawn(async move {
                        let rt_inner = app_init_social.state::<AppRuntime>();
                        let _ = refresh_social_state(&app_init_social, &rt_inner).await;
                    });
                    runtime.profile_sync_notify.notify_one();

                    let mut hb = tokio::time::interval(std::time::Duration::from_secs(25));
                    hb.tick().await;
                    let mut ref_num: u64 = 3;

                    loop {
                        tokio::select! {
                            _ = hb.tick() => {
                                let hb_msg = json!({
                                    "topic": "phoenix",
                                    "event": "heartbeat",
                                    "payload": {},
                                    "ref": ref_num.to_string()
                                });
                                ref_num += 1;
                                if write.send(Message::Text(hb_msg.to_string())).await.is_err() {
                                    break;
                                }
                            }
                            msg_opt = read.next() => {
                                match msg_opt {
                                    Some(Ok(Message::Text(txt))) => {
                                        if let Ok(v) = serde_json::from_str::<Value>(&txt) {
                                            if v.get("event").and_then(|e| e.as_str()) == Some("postgres_changes") {
                                                let data_obj = v.get("payload").and_then(|p| p.get("data"));
                                                let table_name = data_obj
                                                    .and_then(|d| d.get("table"))
                                                    .and_then(|t| t.as_str())
                                                    .unwrap_or_default();
                                                if matches!(
                                                    table_name,
                                                    "friendships" | "shared_items" | "shared_completions" | "profiles"
                                                ) {
                                                    let _ = refresh_social_state(&app_rt, &runtime).await;
                                                } else if let Some(rec) = data_obj.and_then(|d| d.get("record")) {
                                                    if let Ok(env) = serde_json::from_value::<SupabaseSyncEnvelope>(rec.clone()) {
                                                        if env.device_id != local_device_id {
                                                            apply_realtime_remote_envelope(&app_rt, &runtime, env).await;
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    Some(Ok(Message::Close(_))) | Some(Err(_)) | None => break,
                                    _ => {}
                                }
                            }
                        }
                    }

                    {
                        let mut s = runtime.state.lock().unwrap();
                        s.realtime_connected = false;
                    }
                    runtime.persist_and_broadcast(&app_rt, false);
                }
                Err(_) => {
                    let mut s = runtime.state.lock().unwrap();
                    s.realtime_connected = false;
                    drop(s);
                    runtime.persist_and_broadcast(&app_rt, false);
                }
            }

            tokio::time::sleep(std::time::Duration::from_secs(backoff_secs)).await;
            backoff_secs = (backoff_secs * 2).min(30);
        }
    });

    // 3) Gist yedek modu için 45 sn ETag pull kontrolü (yalnızca Supabase kapalıyken)
    let app_pull = app.clone();
    tauri::async_runtime::spawn(async move {
        let runtime = app_pull.state::<AppRuntime>();
        let mut interval = tokio::time::interval(std::time::Duration::from_secs(45));
        interval.tick().await;
        loop {
            interval.tick().await;
            let should_gist_pull = {
                let s = runtime.state.lock().unwrap();
                !s.supabase_config.is_authenticated()
                    && !s.sync_config.token.trim().is_empty()
                    && !s.sync_config.gist_id.trim().is_empty()
            };
            if should_gist_pull {
                let _ = perform_sync_now(&app_pull, &runtime, true, true).await;
            }
        }
    });

    // 4) Uygulama ilk açılışında tek seferlik GitHub güncelleme kontrolü (arka planda periyodik kontrol YOK)
    let app_upd = app.clone();
    tauri::async_runtime::spawn(async move {
        let _ = run_update_check_internal(&app_upd, false).await;
    });

    // 3) Gece yarısı gün devri, 2 aşamalı rutin bildirimleri ve odak bitiş kontrolü
    let app_sched = app.clone();
    tauri::async_runtime::spawn(async move {
        let runtime = app_sched.state::<AppRuntime>();
        let mut focus_interval = tokio::time::interval(std::time::Duration::from_secs(1));
        let mut tick_count: u64 = 0;
        let mut last_widget_date = today_date_key();

        loop {
            focus_interval.tick().await;
            tick_count += 1;

            // A) Odak oturumu bitiş kontrolü (SystemTime tabanlı, sıfır iş yükü)
            let focus_done = {
                let mut s = runtime.state.lock().unwrap();
                let now = now_millis();
                if let Some(ref mut session) = s.active_focus_session {
                    if !session.is_paused && !session.completed_triggered && now >= session.end_time_millis {
                        session.completed_triggered = true;
                        Some(session.clone())
                    } else {
                        None
                    }
                } else {
                    None
                }
            };

            if let Some(finished) = focus_done {
                let ends_at = runtime.sync_local_focus_ends_at_from_session();
                spawn_sync_focus_ends_at(&app_sched, ends_at);
                runtime.persist_and_broadcast(&app_sched, false);
                let title = if finished.phase == FocusPhase::Break {
                    "Kokina • Mola Bitti"
                } else {
                    "Kokina • Odak Tamamlandı"
                };
                let body = finished
                    .task_title
                    .clone()
                    .unwrap_or_else(|| "Odak oturumun tamamlandı.".to_string());
                let _ = app_sched
                    .notification()
                    .builder()
                    .title(title)
                    .body(&body)
                    .show();
                toggle_popover(&app_sched, true);
                let _ = app_sched.emit("kokina-focus-completed", &finished);
            }

            // B) Her 30 saniyede bir gece devri + 2 aşamalı rutin hatırlatıcı kontrolü
            if tick_count % 30 == 1 {
                let now_local = Local::now();
                let date_key = now_local.format("%Y-%m-%d").to_string();
                let now_ms = now_millis();
                let current_minutes = (now_local.hour() * 60 + now_local.minute()) as i32;

                let mut state_changed = false;
                let mut toasts: Vec<(String, String)> = Vec::new();

                {
                    let mut s = runtime.state.lock().unwrap();
                    if execute_day_rollover(&mut s, &date_key, now_ms) {
                        state_changed = true;
                    }
                    // Yerel tarih değiştiyse (uyku sonrası dahil) widget snapshot'ı yeniden oluştur
                    if last_widget_date != date_key {
                        last_widget_date = date_key.clone();
                        state_changed = true;
                    }

                    let is_off_day = s.payload.preferences.is_off_day_mode;
                    let reminders = s.payload.preferences.routine_reminders.clone();
                    let tasks = s.payload.tasks.clone();

                    for task in tasks
                        .iter()
                        .filter(|t| !t.is_archived && t.task_type == TaskType::DailyRoutine)
                    {
                        let Some(cfg) = reminders.get(&task.id.to_string()) else {
                            continue;
                        };
                        if !cfg.enabled {
                            continue;
                        }
                        if is_off_day && !task.is_off_day_task {
                            continue;
                        }

                        let already_handled = s
                            .payload
                            .task_logs
                            .iter()
                            .any(|l| l.task_id == task.id && l.date_key == date_key);

                        if already_handled {
                            continue;
                        }

                        let primary_min = cfg.hour * 60 + cfg.minute;
                        let primary_key = format!("primary:{}:{date_key}", task.id);
                        if current_minutes >= primary_min
                            && current_minutes <= primary_min + 15
                            && !s.sent_reminder_keys.contains_key(&primary_key)
                        {
                            s.sent_reminder_keys.insert(primary_key, now_ms);
                            state_changed = true;
                            toasts.push((
                                "Kokina".to_string(),
                                format!("Bugün {} zamanın geldi", task.title),
                            ));
                        }

                        if cfg.follow_up_offset_hours > 0 {
                            let follow_min = primary_min + cfg.follow_up_offset_hours * 60;
                            let follow_key = format!("followup:{}:{date_key}", task.id);
                            if current_minutes >= follow_min
                                && current_minutes <= follow_min + 15
                                && !s.sent_reminder_keys.contains_key(&follow_key)
                            {
                                s.sent_reminder_keys.insert(follow_key, now_ms);
                                state_changed = true;
                                toasts.push((
                                    "Kokina".to_string(),
                                    format!("Bugün {} yaptın mı?", task.title),
                                ));
                            }
                        }
                    }
                }

                if state_changed {
                    runtime.persist_and_broadcast(&app_sched, false);
                }
                for (title, body) in toasts {
                    let _ = app_sched
                        .notification()
                        .builder()
                        .title(&title)
                        .body(&body)
                        .show();
                }
            }
        }
    });
}

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    eco_qos::enable_eco_qos();
    let state_path = resolve_state_path();
    let mut initial = load_state_from_disk(&state_path);
    execute_day_rollover(&mut initial, &today_date_key(), now_millis());

    let initial_snapshot = initial.clone();
    let runtime = AppRuntime {
        state: Arc::new(Mutex::new(initial)),
        state_path,
        sync_client: Arc::new(GitHubGistClient::new()),
        supabase_client: Arc::new(SupabaseRestClient::new()),
        push_notify: Arc::new(Notify::new()),
        profile_sync_notify: Arc::new(Notify::new()),
        activity_sync_notify: Arc::new(Notify::new()),
        last_activity_pushed_ms: Arc::new(Mutex::new(0)),
        realtime_wake: Arc::new(Notify::new()),
        last_synced_profile_sig: Arc::new(Mutex::new(None)),
        sync_lock: Arc::new(tokio::sync::Mutex::new(())),
        native_widgets: Arc::new(Mutex::new(None)),
        popover_idle: Arc::new(Mutex::new(PopoverIdleTracker::new())),
        is_quitting: Arc::new(AtomicBool::new(false)),
    };

    let app = tauri::Builder::default()
        .manage(runtime)
        .plugin(tauri_plugin_single_instance::init(|app, _args, _cwd| {
            toggle_popover(app, true);
        }))
        .plugin(tauri_plugin_autostart::init(
            tauri_plugin_autostart::MacosLauncher::LaunchAgent,
            None,
        ))
        .plugin(tauri_plugin_notification::init())
        .plugin(tauri_plugin_dialog::init())
        .plugin(tauri_plugin_opener::init())
        .setup(move |app| {
            let handle = app.handle().clone();

            // İlk açılışta (veya kullanıcı elle kapatmadıysa) Windows ile başlat kaydını sessizce etkinleştir
            let autostart_action = {
                let rt = app.state::<AppRuntime>();
                let mut guard = rt.state.lock().unwrap();
                reconcile_autostart_on_launch(&mut guard)
            };
            if let Some(enable) = autostart_action {
                let autolaunch = app.autolaunch();
                if enable {
                    let _ = autolaunch.enable();
                } else {
                    let _ = autolaunch.disable();
                }
                app.state::<AppRuntime>().persist_and_broadcast(&handle, false);
            }

            // Sistem tepsisi menüsü
            let open_item = MenuItem::with_id(app, "tray_open", "Kokina'yı Aç", true, None::<&str>)?;
            let tasks_widget_item =
                MenuItem::with_id(app, "tray_widget_tasks", "Görevler Widget'ı", true, None::<&str>)?;
            let routines_widget_item = MenuItem::with_id(
                app,
                "tray_widget_routines",
                "Rutinler Widget'ı",
                true,
                None::<&str>,
            )?;
            let sync_item =
                MenuItem::with_id(app, "tray_sync_now", "Şimdi Eşitle", true, None::<&str>)?;
            let autostart_item = MenuItem::with_id(
                app,
                "tray_autostart",
                "Windows ile Başlat",
                true,
                None::<&str>,
            )?;
            let sep = PredefinedMenuItem::separator(app)?;
            let quit_item = MenuItem::with_id(app, "tray_quit", "Çıkış", true, None::<&str>)?;

            let tray_menu = Menu::with_items(
                app,
                &[
                    &open_item,
                    &tasks_widget_item,
                    &routines_widget_item,
                    &sync_item,
                    &autostart_item,
                    &sep,
                    &quit_item,
                ],
            )?;

            let tray_icon = Image::from_bytes(include_bytes!("../icons/32x32.png"))
                .expect("Kokina tray icon bytes");

            TrayIconBuilder::with_id("kokina-tray")
                .icon(tray_icon)
                .tooltip("Kokina")
                .menu(&tray_menu)
                .show_menu_on_left_click(false)
                .on_tray_icon_event(|tray, event| {
                    if let TrayIconEvent::Click {
                        button: MouseButton::Left,
                        button_state: MouseButtonState::Up,
                        ..
                    } = event
                    {
                        toggle_popover(tray.app_handle(), false);
                    }
                })
                .on_menu_event(|app, event| match event.id.as_ref() {
                    "tray_open" => toggle_popover(app, true),
                    "tray_widget_tasks" => {
                        let next_vis = !app.state::<AppRuntime>().state.lock().unwrap().widget_tasks.visible;
                        apply_widget_visibility(app, "widget-tasks", next_vis);
                    }
                    "tray_widget_routines" => {
                        let next_vis = !app.state::<AppRuntime>().state.lock().unwrap().widget_routines.visible;
                        apply_widget_visibility(app, "widget-routines", next_vis);
                    }
                    "tray_sync_now" => {
                        let app_clone = app.clone();
                        tauri::async_runtime::spawn(async move {
                            let rt = app_clone.state::<AppRuntime>();
                            let use_sb = rt.state.lock().unwrap().supabase_config.is_authenticated();
                            if use_sb {
                                let _ = perform_supabase_sync(&app_clone, &rt, false).await;
                                let _ = refresh_social_state(&app_clone, &rt).await;
                            } else {
                                let _ = perform_sync_now(&app_clone, &rt, false, false).await;
                            }
                        });
                    }
                    "tray_autostart" => {
                        let autolaunch = app.autolaunch();
                        let want = !autolaunch.is_enabled().unwrap_or(false);
                        if want {
                            let _ = autolaunch.enable();
                        } else {
                            let _ = autolaunch.disable();
                        }
                        let actual = autolaunch.is_enabled().unwrap_or(want);
                        let rt = app.state::<AppRuntime>();
                        {
                            let mut s = rt.state.lock().unwrap();
                            s.autostart_initialized = true;
                            s.launch_on_startup = actual;
                        }
                        rt.persist_and_broadcast(app, false);
                    }
                    "tray_quit" => {
                        app.state::<AppRuntime>()
                            .is_quitting
                            .store(true, Ordering::SeqCst);
                        if let Ok(guard) = app.state::<AppRuntime>().native_widgets.lock() {
                            if let Some(ref mgr) = *guard {
                                mgr.shutdown();
                            }
                        }
                        app.exit(0);
                    }
                    _ => {}
                })
                .build(app)?;

            // Saf Rust Win32 + Direct2D native widget'ları başlat (açılışta zero WebView2!)
            let action_app = handle.clone();
            let widget_mgr = NativeWidgetManager::start(
                &initial_snapshot,
                Arc::new(move |action| {
                    let app_h = action_app.clone();
                    match action {
                        NativeWidgetAction::OpenPopover => {
                            let app_inner = app_h.clone();
                            let _ = app_h.run_on_main_thread(move || {
                                toggle_popover(&app_inner, true);
                            });
                        }
                        NativeWidgetAction::ToggleTask(task_id) => {
                            let rt = app_h.state::<AppRuntime>();
                            let _ = toggle_widget_task_internal(&app_h, &rt, task_id);
                        }
                        NativeWidgetAction::SkipTask(task_id) => {
                            let rt = app_h.state::<AppRuntime>();
                            let _ = toggle_widget_skip_task_internal(&app_h, &rt, task_id);
                        }
                        NativeWidgetAction::ToggleSharedItem(item_id, item_type) => {
                            let app_async = app_h.clone();
                            tauri::async_runtime::spawn(async move {
                                let rt = app_async.state::<AppRuntime>();
                                let _ = toggle_shared_completion_internal(
                                    &app_async,
                                    &rt,
                                    item_id,
                                    item_type,
                                )
                                .await;
                            });
                        }
                        NativeWidgetAction::SkipSharedItem(item_id, item_type) => {
                            let app_async = app_h.clone();
                            tauri::async_runtime::spawn(async move {
                                let rt = app_async.state::<AppRuntime>();
                                let _ = toggle_shared_skip_internal(
                                    &app_async,
                                    &rt,
                                    item_id,
                                    item_type,
                                )
                                .await;
                            });
                        }
                        NativeWidgetAction::ToggleLock(kind) => {
                            let rt = app_h.state::<AppRuntime>();
                            {
                                let mut s = rt.state.lock().unwrap();
                                let w = match kind {
                                    NativeWidgetKind::Tasks => &mut s.widget_tasks,
                                    NativeWidgetKind::Routines => &mut s.widget_routines,
                                };
                                w.locked = !w.locked;
                            }
                            rt.persist_and_broadcast(&app_h, false);
                        }
                        NativeWidgetAction::ToggleLayer(kind) => {
                            let rt = app_h.state::<AppRuntime>();
                            {
                                let mut s = rt.state.lock().unwrap();
                                let w = match kind {
                                    NativeWidgetKind::Tasks => &mut s.widget_tasks,
                                    NativeWidgetKind::Routines => &mut s.widget_routines,
                                };
                                w.layer_mode = match w.layer_mode {
                                    WidgetLayerMode::DesktopPinned => WidgetLayerMode::AlwaysOnTop,
                                    WidgetLayerMode::AlwaysOnTop => WidgetLayerMode::DesktopPinned,
                                };
                            }
                            rt.persist_and_broadcast(&app_h, false);
                        }
                        NativeWidgetAction::SavePosition(kind, x, y) => {
                            let rt = app_h.state::<AppRuntime>();
                            let snapshot = {
                                let mut s = rt.state.lock().unwrap();
                                let w = match kind {
                                    NativeWidgetKind::Tasks => &mut s.widget_tasks,
                                    NativeWidgetKind::Routines => &mut s.widget_routines,
                                };
                                w.x = Some(x);
                                w.y = Some(y);
                                s.clone()
                            };
                            rt.save_to_disk(&snapshot);
                            rt.refresh_native_widgets(&snapshot);
                        }
                    }
                }),
            );
            *app.state::<AppRuntime>().native_widgets.lock().unwrap() = Some(widget_mgr);

            spawn_background_loops(handle);
            Ok(())
        })
        .invoke_handler(tauri::generate_handler![
            get_state,
            save_task,
            archive_task,
            complete_task,
            quick_complete_graduated,
            toggle_widget_task,
            submit_pending_evaluation,
            skip_task,
            set_off_day_mode,
            set_theme_mode,
            update_score_targets,
            update_focus_preferences,
            start_focus_session,
            toggle_focus_pause,
            advance_focus_phase,
            stop_focus_session,
            set_popover_pinned,
            set_winter_snow_enabled,
            set_autostart_enabled,
            set_widget_options,
            open_popover_from_widget,
            connect_supabase_and_sync,
            sign_out_supabase,
            auth_sign_up,
            auth_verify_otp,
            auth_resend_otp,
            auth_send_password_reset,
            auth_confirm_password_reset,
            auth_sign_in,
            auth_sign_out,
            add_friend_by_code,
            respond_friend_request,
            remove_friend,
            create_shared_item,
            update_shared_item,
            toggle_shared_completion,
            set_shared_item_status,
            delete_shared_item,
            sync_primary_now,
            check_updates_now,
            open_external_url,
            save_and_sync_now,
            export_backup_json,
            import_backup_json,
            read_audio_file_base64,
        ])
        .build(tauri::generate_context!())
        .expect("Kokina Windows derlenirken hata oluştu");

    app.run(|app_handle, event| {
        if let tauri::RunEvent::ExitRequested { api, .. } = event {
            if !app_handle
                .state::<AppRuntime>()
                .is_quitting
                .load(Ordering::SeqCst)
            {
                api.prevent_exit();
            }
        }
    });
}

#[cfg(test)]
mod icon_tests {
    use tauri::image::Image;

    fn assert_transparent_corners(bytes: &[u8], expected_size: u32) {
        let img = Image::from_bytes(bytes).expect("PNG decode failed");
        assert_eq!(img.width(), expected_size);
        assert_eq!(img.height(), expected_size);
        let w = img.width() as usize;
        let h = img.height() as usize;
        let rgba = img.rgba();
        let corners = [(0, 0), (w - 1, 0), (0, h - 1), (w - 1, h - 1)];
        for (x, y) in corners {
            let alpha = rgba[(y * w + x) * 4 + 3];
            assert_eq!(alpha, 0, "corner ({x}, {y}) alpha must be 0");
        }
    }

    #[test]
    fn icons_have_transparent_corners() {
        assert_transparent_corners(include_bytes!("../icons/32x32.png"), 32);
        assert_transparent_corners(include_bytes!("../icons/128x128.png"), 128);
    }
}

#[cfg(test)]
mod autostart_tests {
    use super::*;

    #[test]
    fn default_launch_on_startup_is_true_and_initializes_once() {
        let mut state = DesktopLocalState::default();
        assert!(state.launch_on_startup);
        assert!(!state.autostart_initialized);

        // İlk açılışta etkinleştirme sinyali döner
        assert_eq!(reconcile_autostart_on_launch(&mut state), Some(true));
        assert!(state.autostart_initialized);

        // Kullanıcı kapattıktan sonra sonraki açılışlarda zorla geri açılmaz
        state.launch_on_startup = false;
        assert_eq!(reconcile_autostart_on_launch(&mut state), None);
        assert!(!state.launch_on_startup);
    }

    #[test]
    fn legacy_state_without_autostart_fields_defaults_to_enabled_once() {
        let mut state: DesktopLocalState = serde_json::from_str("{}").unwrap();
        assert!(state.launch_on_startup);
        assert!(!state.autostart_initialized);
        assert_eq!(reconcile_autostart_on_launch(&mut state), Some(true));
        assert_eq!(reconcile_autostart_on_launch(&mut state), None);
    }
}
