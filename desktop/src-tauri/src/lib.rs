pub mod domain;
pub mod models;
pub mod sync;
pub mod win_widget;

use crate::domain::{
    build_scientific_feedback, evaluate_habit_graduation, execute_day_rollover, log_meta_key,
    merge_sync_payloads, now_millis, score_for_log, should_ask_difficulty, task_meta_key,
    today_date_key,
};
use crate::models::{
    ActionFeedbackResponse, ActiveFocusSession, DesktopLocalState, FocusPhase, FocusPreferences,
    HabitTrackingMode, KokinaSyncPayload, LogStatus, PendingEvaluationItem, RoutineReminderConfig,
    SkipReason, TaskDto, TaskLogDto, TaskType, ThemeMode, WidgetLayerMode,
};
use crate::sync::{FetchOutcome, GitHubGistClient};
use chrono::{Local, Timelike};
use serde::Deserialize;
use std::collections::HashMap;
use std::fs;
use std::path::PathBuf;
use std::sync::{Arc, Mutex};
use tauri::image::Image;
use tauri::menu::{Menu, MenuItem, PredefinedMenuItem};
use tauri::tray::{MouseButton, MouseButtonState, TrayIconBuilder, TrayIconEvent};
use tauri::{AppHandle, Emitter, Manager, State, WindowEvent};
use tauri_plugin_autostart::ManagerExt;
use tauri_plugin_notification::NotificationExt;
use tokio::sync::Notify;

pub struct AppRuntime {
    pub state: Arc<Mutex<DesktopLocalState>>,
    pub state_path: PathBuf,
    pub sync_client: Arc<GitHubGistClient>,
    pub push_notify: Arc<Notify>,
    pub sync_lock: Arc<tokio::sync::Mutex<()>>,
}

impl AppRuntime {
    fn save_to_disk(&self, snapshot: &DesktopLocalState) {
        if let Some(parent) = self.state_path.parent() {
            let _ = fs::create_dir_all(parent);
        }
        if let Ok(json) = serde_json::to_string_pretty(snapshot) {
            let _ = fs::write(&self.state_path, json);
        }
    }

    fn persist_and_broadcast(&self, app: &AppHandle, trigger_push: bool) -> DesktopLocalState {
        let snapshot = {
            let guard = self.state.lock().unwrap();
            guard.clone()
        };
        self.save_to_disk(&snapshot);
        let _ = app.emit("kokina-state-updated", &snapshot);
        if trigger_push && !snapshot.sync_config.token.trim().is_empty() {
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
        if let Ok(parsed) = serde_json::from_str::<DesktopLocalState>(&raw) {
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

fn toggle_popover(app: &AppHandle, force_show: bool) {
    if let Some(win) = app.get_webview_window("main-popover") {
        let is_vis = win.is_visible().unwrap_or(false);
        if is_vis && !force_show {
            let _ = app.emit("kokina-popover-hiding", ());
            let _ = win.hide();
        } else {
            win_widget::position_popover_near_tray(&win, 380, 640);
            let _ = win.show();
            let _ = win.set_focus();
        }
    }
}

fn apply_widget_visibility(app: &AppHandle, label: &str, visible: bool) {
    let runtime = app.state::<AppRuntime>();
    let cfg = {
        let mut guard = runtime.state.lock().unwrap();
        let w = if label == "widget-tasks" {
            &mut guard.widget_tasks
        } else {
            &mut guard.widget_routines
        };
        w.visible = visible;
        w.clone()
    };
    runtime.persist_and_broadcast(app, false);

    if let Some(win) = app.get_webview_window(label) {
        if cfg.visible {
            if let (Some(x), Some(y)) = (cfg.x, cfg.y) {
                let _ = win.set_position(tauri::Position::Physical(tauri::PhysicalPosition { x, y }));
            }
            let _ = win.show();
            win_widget::apply_widget_window_style(&win, cfg.layer_mode);
        } else {
            let _ = win.hide();
        }
    }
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
        s.payload
            .item_updated_at_millis
            .insert(log_meta_key(task.id, &date_key), now);
        s.payload
            .pending_evaluations
            .retain(|p| !(p.task_id == task.id && p.date_key == date_key));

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
        s.payload
            .item_updated_at_millis
            .insert(log_meta_key(task.id, &date_key), now);

        Some(format!("Tamamlandı • +{earned}p"))
    };

    let state = runtime.persist_and_broadcast(&app, true);
    Ok(ActionFeedbackResponse {
        state,
        island_message,
        graduated_now: false,
    })
}

#[tauri::command]
fn toggle_widget_task(
    app: AppHandle,
    runtime: State<'_, AppRuntime>,
    task_id: i64,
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
                .retain(|p| !(p.task_id == task_id && p.date_key == date_key));
        } else {
            let pre = task.resistance_score.clamp(1, 10);
            let mut should_enqueue = true;
            let mut post = pre;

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
                    post = status.settled_difficulty_score;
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
                post_difficulty_score: Some(post),
                used_timer_minutes: None,
                skip_reason: None,
                logged_at: now,
            });
            s.payload
                .item_updated_at_millis
                .insert(log_meta_key(task.id, &date_key), now);

            if should_enqueue {
                s.payload
                    .pending_evaluations
                    .retain(|p| !(p.task_id == task.id && p.date_key == date_key));
                s.payload.pending_evaluations.push(PendingEvaluationItem {
                    task_id: task.id,
                    completed_at_millis: now,
                    pre_resistance_snapshot: pre,
                    date_key,
                });
            }
        }
    }

    Ok(runtime.persist_and_broadcast(&app, true))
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

    let (island_message, graduated_now) = {
        let mut s = runtime.state.lock().unwrap();
        let item = s
            .payload
            .pending_evaluations
            .iter()
            .find(|p| p.task_id == task_id && p.completed_at_millis == completed_at_millis)
            .cloned()
            .ok_or_else(|| "Kuyruk öğesi bulunamadı.".to_string())?;

        let target_date = if item.date_key.is_empty() {
            today_date_key()
        } else {
            item.date_key.clone()
        };

        if let Some(log) = s
            .payload
            .task_logs
            .iter_mut()
            .rev()
            .find(|l| l.task_id == task_id && l.date_key == target_date && l.status == LogStatus::Completed)
        {
            log.post_difficulty_score = Some(post);
        }
        s.payload
            .item_updated_at_millis
            .insert(log_meta_key(task_id, &target_date), now);
        s.payload
            .pending_evaluations
            .retain(|p| !(p.task_id == task_id && p.completed_at_millis == completed_at_millis));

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
                        s.payload.preferences.updated_at_millis = now;
                        just_graduated = true;
                    }
                }
            }
        }

        let msg = if just_graduated {
            "Alışkanlık oturdu • Artık tek tıkla tamamlanacak".to_string()
        } else {
            build_scientific_feedback(item.pre_resistance_snapshot, post, now)
        };
        (Some(msg), just_graduated)
    };

    let state = runtime.persist_and_broadcast(&app, true);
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
        s.payload
            .item_updated_at_millis
            .insert(log_meta_key(task.id, &date_key), now);
    }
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
    runtime.persist_and_broadcast(&app, false)
}

#[tauri::command]
fn stop_focus_session(app: AppHandle, runtime: State<'_, AppRuntime>) -> DesktopLocalState {
    {
        let mut s = runtime.state.lock().unwrap();
        s.active_focus_session = None;
    }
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
    let updated_cfg = {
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
        w.clone()
    };

    if let Some(win) = app.get_webview_window(&label) {
        if updated_cfg.visible {
            let _ = win.show();
            win_widget::apply_widget_window_style(&win, updated_cfg.layer_mode);
        } else {
            let _ = win.hide();
        }
    }

    runtime.persist_and_broadcast(&app, false)
}

#[tauri::command]
fn open_popover_from_widget(app: AppHandle) {
    toggle_popover(&app, true);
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
    // 1) 3 saniye debounced push döngüsü
    let app_push = app.clone();
    tauri::async_runtime::spawn(async move {
        let runtime = app_push.state::<AppRuntime>();
        loop {
            runtime.push_notify.notified().await;
            tokio::time::sleep(std::time::Duration::from_secs(3)).await;
            let _ = perform_sync_now(&app_push, &runtime, false, true).await;
        }
    });

    // 2) 45 saniyede bir hafif ETag pull kontrolü
    let app_pull = app.clone();
    tauri::async_runtime::spawn(async move {
        let runtime = app_pull.state::<AppRuntime>();
        let mut interval = tokio::time::interval(std::time::Duration::from_secs(45));
        interval.tick().await;
        loop {
            interval.tick().await;
            let has_token = {
                let s = runtime.state.lock().unwrap();
                !s.sync_config.token.trim().is_empty() && !s.sync_config.gist_id.trim().is_empty()
            };
            if has_token {
                let _ = perform_sync_now(&app_pull, &runtime, true, true).await;
            }
        }
    });

    // 3) Gece yarısı gün devri, 2 aşamalı rutin bildirimleri ve odak bitiş kontrolü
    let app_sched = app.clone();
    tauri::async_runtime::spawn(async move {
        let runtime = app_sched.state::<AppRuntime>();
        let mut focus_interval = tokio::time::interval(std::time::Duration::from_secs(1));
        let mut tick_count: u64 = 0;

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
    let state_path = resolve_state_path();
    let mut initial = load_state_from_disk(&state_path);
    execute_day_rollover(&mut initial, &today_date_key(), now_millis());

    let runtime = AppRuntime {
        state: Arc::new(Mutex::new(initial)),
        state_path,
        sync_client: Arc::new(GitHubGistClient::new()),
        push_notify: Arc::new(Notify::new()),
        sync_lock: Arc::new(tokio::sync::Mutex::new(())),
    };

    tauri::Builder::default()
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
        .setup(|app| {
            let handle = app.handle().clone();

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
                            let _ = perform_sync_now(&app_clone, &rt, false, false).await;
                        });
                    }
                    "tray_autostart" => {
                        let autolaunch = app.autolaunch();
                        if autolaunch.is_enabled().unwrap_or(false) {
                            let _ = autolaunch.disable();
                        } else {
                            let _ = autolaunch.enable();
                        }
                    }
                    "tray_quit" => {
                        app.exit(0);
                    }
                    _ => {}
                })
                .build(app)?;

            // Popover odak kaybında otomatik gizle (iğneli değilse)
            if let Some(popover) = app.get_webview_window("main-popover") {
                let h = handle.clone();
                popover.on_window_event(move |event| {
                    if let WindowEvent::Focused(false) = event {
                        let pinned = h.state::<AppRuntime>().state.lock().unwrap().popover_pinned;
                        if !pinned {
                            let _ = h.emit("kokina-popover-hiding", ());
                            if let Some(w) = h.get_webview_window("main-popover") {
                                let _ = w.hide();
                            }
                        }
                    }
                });
            }

            // 2 masaüstü widget'ının konum ve görünürlüğünü geri yükle + sürüklemede konum kaydet
            for label in ["widget-tasks", "widget-routines"] {
                let cfg = {
                    let rt = app.state::<AppRuntime>();
                    let s = rt.state.lock().unwrap();
                    if label == "widget-tasks" {
                        s.widget_tasks.clone()
                    } else {
                        s.widget_routines.clone()
                    }
                };
                if let Some(win) = app.get_webview_window(label) {
                    if let (Some(x), Some(y)) = (cfg.x, cfg.y) {
                        let _ = win.set_position(tauri::Position::Physical(tauri::PhysicalPosition { x, y }));
                    }
                    win_widget::apply_widget_window_style(&win, cfg.layer_mode);
                    if cfg.visible {
                        let _ = win.show();
                    }

                    let h = handle.clone();
                    let lbl = label.to_string();
                    win.on_window_event(move |event| {
                        if let WindowEvent::Moved(pos) = event {
                            let rt = h.state::<AppRuntime>();
                            {
                                let mut s = rt.state.lock().unwrap();
                                let w = if lbl == "widget-tasks" {
                                    &mut s.widget_tasks
                                } else {
                                    &mut s.widget_routines
                                };
                                w.x = Some(pos.x);
                                w.y = Some(pos.y);
                            }
                            let snapshot = rt.state.lock().unwrap().clone();
                            rt.save_to_disk(&snapshot);
                        }
                    });
                }
            }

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
            set_widget_options,
            open_popover_from_widget,
            save_and_sync_now,
            export_backup_json,
            import_backup_json,
            read_audio_file_base64,
        ])
        .run(tauri::generate_context!())
        .expect("Kokina Windows çalıştırılırken hata oluştu");
}
