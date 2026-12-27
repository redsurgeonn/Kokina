pub mod layout;

#[cfg(windows)]
mod win32_d2d;

use crate::domain::{
    is_personal_one_time_stale, is_shared_item_visible_today, resolve_shared_items,
    today_date_key, SHARED_ITEM_TYPE_ROUTINE, SHARED_ITEM_TYPE_TASK,
};
use crate::models::{DesktopLocalState, LogStatus, TaskType, ThemeMode, WidgetLayerMode};
use std::collections::{HashMap, HashSet};
use std::sync::{Arc, Mutex};

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum NativeWidgetKind {
    Tasks,
    Routines,
}

#[derive(Debug, Clone)]
pub struct NativeWidgetRow {
    pub task_id: i64,
    pub title: String,
    pub completed: bool,
    pub skipped: bool,
    pub is_shared: bool,
    pub badge_text: String,
    pub shared_item_id: Option<String>,
    pub shared_item_type: Option<String>,
    pub partner_completed: bool,
}

#[derive(Debug, Clone)]
pub struct NativeWidgetSnapshot {
    pub visible: bool,
    pub x: Option<i32>,
    pub y: Option<i32>,
    pub locked: bool,
    pub layer_mode: WidgetLayerMode,
    pub theme: ThemeMode,
    pub is_off_day: bool,
    pub rows: Vec<NativeWidgetRow>,
}

#[derive(Debug, Clone)]
pub enum NativeWidgetAction {
    ToggleTask(i64),
    SkipTask(i64),
    ToggleSharedItem(String, String),
    SkipSharedItem(String, String),
    ToggleLock(NativeWidgetKind),
    ToggleLayer(NativeWidgetKind),
    SavePosition(NativeWidgetKind, i32, i32),
    OpenPopover,
}

#[derive(Debug, Clone)]
pub struct SharedWidgetSnapshots {
    pub tasks: NativeWidgetSnapshot,
    pub routines: NativeWidgetSnapshot,
}

pub fn build_snapshots_from_state(
    state: &DesktopLocalState,
) -> (NativeWidgetSnapshot, NativeWidgetSnapshot) {
    build_snapshots_for_date(state, &today_date_key())
}

pub fn build_snapshots_for_date(
    state: &DesktopLocalState,
    today: &str,
) -> (NativeWidgetSnapshot, NativeWidgetSnapshot) {
    let today = today.to_string();
    let is_off_day = state.payload.preferences.is_off_day_mode;
    let theme = state.payload.preferences.theme_mode;

    let mut completed_today: HashSet<i64> = HashSet::new();
    let mut skipped_today: HashSet<i64> = HashSet::new();
    let mut routine_completed_days: HashMap<i64, HashSet<String>> = HashMap::new();

    for log in &state.payload.task_logs {
        if log.date_key == today {
            match log.status {
                LogStatus::Completed => {
                    completed_today.insert(log.task_id);
                    skipped_today.remove(&log.task_id);
                }
                LogStatus::Skipped => {
                    skipped_today.insert(log.task_id);
                    completed_today.remove(&log.task_id);
                }
            }
        }
        if log.status == LogStatus::Completed && log.task_type_snapshot == TaskType::DailyRoutine {
            routine_completed_days
                .entry(log.task_id)
                .or_default()
                .insert(log.date_key.clone());
        }
    }

    let mut task_rows = Vec::new();
    let mut routine_rows = Vec::new();

    if state.supabase_config.is_authenticated() {
        let uid = &state.supabase_config.user_id;
        for shared in resolve_shared_items(&state.social, uid, SHARED_ITEM_TYPE_TASK, &today) {
            if !is_shared_item_visible_today(&shared, &today) {
                continue;
            }
            task_rows.push(NativeWidgetRow {
                task_id: 0,
                title: shared.item.title,
                completed: shared.my_completed,
                skipped: shared.my_skipped,
                is_shared: true,
                badge_text: String::new(),
                shared_item_id: Some(shared.item.id),
                shared_item_type: Some(SHARED_ITEM_TYPE_TASK.to_string()),
                partner_completed: shared.partner_completed,
            });
        }
        for shared in resolve_shared_items(&state.social, uid, SHARED_ITEM_TYPE_ROUTINE, &today) {
            routine_rows.push(NativeWidgetRow {
                task_id: 0,
                title: shared.item.title,
                completed: shared.my_completed,
                skipped: shared.my_skipped,
                is_shared: true,
                badge_text: String::new(),
                shared_item_id: Some(shared.item.id),
                shared_item_type: Some(SHARED_ITEM_TYPE_ROUTINE.to_string()),
                partner_completed: shared.partner_completed,
            });
        }
    }

    for task in &state.payload.tasks {
        if task.is_archived {
            continue;
        }
        if is_off_day && !task.is_off_day_task {
            continue;
        }
        let completed = completed_today.contains(&task.id);
        let skipped = skipped_today.contains(&task.id);
        match task.task_type {
            TaskType::OneTime => {
                if is_personal_one_time_stale(&state.payload.task_logs, task.id, &today) {
                    continue;
                }
                task_rows.push(NativeWidgetRow {
                    task_id: task.id,
                    title: task.title.clone(),
                    completed,
                    skipped,
                    is_shared: false,
                    badge_text: task.resistance_score.to_string(),
                    shared_item_id: None,
                    shared_item_type: None,
                    partner_completed: false,
                });
            }
            TaskType::DailyRoutine => {
                let days = routine_completed_days
                    .get(&task.id)
                    .map(|s| s.len())
                    .unwrap_or(0);
                let badge = if days > 0 {
                    format!("{days}g")
                } else {
                    task.resistance_score.to_string()
                };
                routine_rows.push(NativeWidgetRow {
                    task_id: task.id,
                    title: task.title.clone(),
                    completed,
                    skipped,
                    is_shared: false,
                    badge_text: badge,
                    shared_item_id: None,
                    shared_item_type: None,
                    partner_completed: false,
                });
            }
        }
    }

    let tasks_snapshot = NativeWidgetSnapshot {
        visible: state.widget_tasks.visible,
        x: state.widget_tasks.x,
        y: state.widget_tasks.y,
        locked: state.widget_tasks.locked,
        layer_mode: state.widget_tasks.layer_mode,
        theme,
        is_off_day,
        rows: task_rows,
    };

    let routines_snapshot = NativeWidgetSnapshot {
        visible: state.widget_routines.visible,
        x: state.widget_routines.x,
        y: state.widget_routines.y,
        locked: state.widget_routines.locked,
        layer_mode: state.widget_routines.layer_mode,
        theme,
        is_off_day,
        rows: routine_rows,
    };

    (tasks_snapshot, routines_snapshot)
}

pub struct NativeWidgetManager {
    snapshots: Arc<Mutex<SharedWidgetSnapshots>>,
    #[cfg(windows)]
    handle: Option<win32_d2d::NativeWidgetThreadHandle>,
}

impl NativeWidgetManager {
    pub fn start(
        initial_state: &DesktopLocalState,
        on_action: Arc<dyn Fn(NativeWidgetAction) + Send + Sync>,
    ) -> Self {
        let (tasks, routines) = build_snapshots_from_state(initial_state);
        let snapshots = Arc::new(Mutex::new(SharedWidgetSnapshots { tasks, routines }));

        #[cfg(windows)]
        let handle = win32_d2d::spawn_widget_thread(Arc::clone(&snapshots), on_action);

        #[cfg(not(windows))]
        let _ = on_action;

        Self {
            snapshots,
            #[cfg(windows)]
            handle,
        }
    }

    pub fn update(&self, state: &DesktopLocalState) {
        let (tasks, routines) = build_snapshots_from_state(state);
        if let Ok(mut guard) = self.snapshots.lock() {
            guard.tasks = tasks;
            guard.routines = routines;
        }
        #[cfg(windows)]
        if let Some(ref h) = self.handle {
            h.notify_sync();
        }
    }

    pub fn shutdown(&self) {
        #[cfg(windows)]
        if let Some(ref h) = self.handle {
            h.shutdown();
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::domain::{
        SHARED_ITEM_TYPE_ROUTINE, SHARED_ITEM_TYPE_TASK, SHARED_STATUS_DONE,
        SHARED_TASK_SENTINEL_DATE,
    };
    use crate::models::{
        FriendshipRecord, SharedCompletionRecord, SharedItemRecord, SupabaseConfig, TaskDto,
        TaskLogDto, UserProfile,
    };

    fn authed_state_with_shared_task(logged: &str, status: &str) -> DesktopLocalState {
        let mut state = DesktopLocalState::default();
        state.supabase_config = SupabaseConfig {
            project_url: "https://example.supabase.co".to_string(),
            publishable_key: "k".to_string(),
            user_id: "u1".to_string(),
            access_token: "jwt".to_string(),
            ..Default::default()
        };
        state.social.friendships.push(FriendshipRecord {
            id: "f1".to_string(),
            requester_id: "u1".to_string(),
            addressee_id: "u2".to_string(),
            status: "accepted".to_string(),
            created_at: String::new(),
        });
        state.social.shared_items.push(SharedItemRecord {
            id: "st1".to_string(),
            owner_id: "u1".to_string(),
            partner_id: "u2".to_string(),
            friendship_id: "f1".to_string(),
            title: "Eski ortak".to_string(),
            item_type: SHARED_ITEM_TYPE_TASK.to_string(),
            is_archived: false,
            created_at: String::new(),
        });
        for uid in ["u1", "u2"] {
            state.social.shared_completions.push(SharedCompletionRecord {
                id: format!("c-{uid}"),
                item_id: "st1".to_string(),
                user_id: uid.to_string(),
                completion_date: SHARED_TASK_SENTINEL_DATE.to_string(),
                status: status.to_string(),
                logged_date_key: logged.to_string(),
            });
        }
        state
    }

    fn one_time(id: i64) -> TaskDto {
        TaskDto {
            id,
            title: format!("G{id}"),
            task_type: TaskType::OneTime,
            resistance_score: 5,
            smallest_first_step: None,
            is_off_day_task: false,
            is_weekly_focus: false,
            is_archived: false,
            created_at: 1,
            updated_at: 1,
        }
    }

    fn log(id: i64, task_id: i64, date: &str, task_type: TaskType) -> TaskLogDto {
        TaskLogDto {
            id,
            task_id,
            task_title_snapshot: String::new(),
            task_type_snapshot: task_type,
            date_key: date.to_string(),
            status: LogStatus::Completed,
            pre_tension_score: Some(5),
            post_difficulty_score: Some(3),
            used_timer_minutes: None,
            skip_reason: None,
            logged_at: 1,
        }
    }

    #[test]
    fn previous_day_completed_personal_task_is_hidden_from_tasks_widget() {
        let mut state = DesktopLocalState::default();
        state.payload.tasks.push(one_time(1));
        state.payload.tasks.push(one_time(2));
        state.payload.task_logs.push(log(1, 1, "2026-12-26", TaskType::OneTime));
        state.payload.task_logs.push(log(2, 2, "2026-12-27", TaskType::OneTime));
        let (tasks, _) = build_snapshots_for_date(&state, "2026-12-27");
        assert_eq!(tasks.rows.len(), 1);
        assert_eq!(tasks.rows[0].task_id, 2);
        assert!(tasks.rows[0].completed);
    }

    #[test]
    fn previous_day_completed_shared_task_is_hidden_from_tasks_widget() {
        let state = authed_state_with_shared_task("2026-12-26", SHARED_STATUS_DONE);
        let (tasks, _) = build_snapshots_for_date(&state, "2026-12-27");
        assert!(tasks.rows.is_empty());
        let (tasks_same_day, _) = build_snapshots_for_date(&state, "2026-12-26");
        assert_eq!(tasks_same_day.rows.len(), 1);
        let missing = authed_state_with_shared_task("", SHARED_STATUS_DONE);
        let (tasks_missing, _) = build_snapshots_for_date(&missing, "2026-12-27");
        assert!(tasks_missing.rows.is_empty());
    }

    #[test]
    fn date_rollover_drops_old_done_tasks_and_resets_routines() {
        let mut state = DesktopLocalState::default();
        let mut routine = one_time(5);
        routine.task_type = TaskType::DailyRoutine;
        state.payload.tasks.push(one_time(1));
        state.payload.tasks.push(routine);
        state.payload.task_logs.push(log(1, 1, "2026-12-26", TaskType::OneTime));
        state.payload.task_logs.push(log(2, 5, "2026-12-26", TaskType::DailyRoutine));
        let (t0, r0) = build_snapshots_for_date(&state, "2026-12-26");
        assert!(t0.rows[0].completed);
        assert!(r0.rows[0].completed);
        let (t1, r1) = build_snapshots_for_date(&state, "2026-12-27");
        assert!(t1.rows.is_empty());
        assert_eq!(r1.rows.len(), 1);
        assert!(!r1.rows[0].completed);
    }

    #[test]
    fn widget_snapshot_includes_shared_items_and_grows_dynamic_height() {
        let mut state = DesktopLocalState::default();
        state.supabase_config = SupabaseConfig {
            project_url: "https://example.supabase.co".to_string(),
            publishable_key: "sb_publishable_test".to_string(),
            user_id: "u1".to_string(),
            access_token: "jwt".to_string(),
            ..Default::default()
        };
        state.social.profiles_by_id.insert(
            "u2".to_string(),
            UserProfile {
                id: "u2".to_string(),
                display_name: "Ece".to_string(),
                friend_code: "AA1-BB2".to_string(),
                ..Default::default()
            },
        );
        state.social.friendships.push(FriendshipRecord {
            id: "f1".to_string(),
            requester_id: "u1".to_string(),
            addressee_id: "u2".to_string(),
            status: "accepted".to_string(),
            created_at: String::new(),
        });
        state.social.shared_items.push(SharedItemRecord {
            id: "st1".to_string(),
            owner_id: "u1".to_string(),
            partner_id: "u2".to_string(),
            friendship_id: "f1".to_string(),
            title: "Ortak rapor".to_string(),
            item_type: SHARED_ITEM_TYPE_TASK.to_string(),
            is_archived: false,
            created_at: String::new(),
        });
        state.social.shared_items.push(SharedItemRecord {
            id: "sr1".to_string(),
            owner_id: "u2".to_string(),
            partner_id: "u1".to_string(),
            friendship_id: "f1".to_string(),
            title: "Sabah esneme".to_string(),
            item_type: SHARED_ITEM_TYPE_ROUTINE.to_string(),
            is_archived: false,
            created_at: String::new(),
        });
        state.social.shared_completions.push(SharedCompletionRecord {
            id: "c1".to_string(),
            item_id: "st1".to_string(),
            user_id: "u2".to_string(),
            completion_date: SHARED_TASK_SENTINEL_DATE.to_string(),
            status: SHARED_STATUS_DONE.to_string(),
            logged_date_key: today_date_key(),
        });
        state.payload.tasks.push(TaskDto {
            id: 1,
            title: "Kişisel görev".to_string(),
            task_type: TaskType::OneTime,
            resistance_score: 5,
            smallest_first_step: None,
            is_off_day_task: false,
            is_weekly_focus: false,
            is_archived: false,
            created_at: 100,
            updated_at: 100,
        });

        let (tasks_snap, routines_snap) = build_snapshots_from_state(&state);
        assert_eq!(tasks_snap.rows.len(), 2);
        assert_eq!(tasks_snap.rows[0].shared_item_id.as_deref(), Some("st1"));
        assert!(tasks_snap.rows[0].is_shared);
        assert!(!tasks_snap.rows[0].completed);
        assert!(tasks_snap.rows[0].partner_completed);
        assert!(tasks_snap.rows[1].shared_item_id.is_none());

        assert_eq!(routines_snap.rows.len(), 1);
        assert_eq!(routines_snap.rows[0].shared_item_id.as_deref(), Some("sr1"));
        assert!(routines_snap.rows[0].is_shared);
        assert!(!routines_snap.rows[0].partner_completed);

        let metrics = layout::compute_widget_layout(tasks_snap.rows.len(), 1040.0);
        // 38 + 4 + (2 * 34) + 10 = 120.0
        assert_eq!(metrics.height_dip, 120.0);
    }
}
