pub mod layout;

#[cfg(windows)]
mod win32_d2d;

use crate::domain::today_date_key;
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
    pub badge_text: String,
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

#[derive(Debug, Clone, Copy)]
pub enum NativeWidgetAction {
    ToggleTask(i64),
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
    let today = today_date_key();
    let is_off_day = state.payload.preferences.is_off_day_mode;
    let theme = state.payload.preferences.theme_mode;

    let mut completed_today: HashSet<i64> = HashSet::new();
    let mut routine_completed_days: HashMap<i64, HashSet<String>> = HashMap::new();

    for log in &state.payload.task_logs {
        if log.status == LogStatus::Completed {
            if log.date_key == today {
                completed_today.insert(log.task_id);
            }
            if log.task_type_snapshot == TaskType::DailyRoutine {
                routine_completed_days
                    .entry(log.task_id)
                    .or_default()
                    .insert(log.date_key.clone());
            }
        }
    }

    let mut task_rows = Vec::new();
    let mut routine_rows = Vec::new();

    for task in &state.payload.tasks {
        if task.is_archived {
            continue;
        }
        if is_off_day && !task.is_off_day_task {
            continue;
        }
        let completed = completed_today.contains(&task.id);
        match task.task_type {
            TaskType::OneTime => {
                task_rows.push(NativeWidgetRow {
                    task_id: task.id,
                    title: task.title.clone(),
                    completed,
                    badge_text: task.resistance_score.to_string(),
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
                    badge_text: badge,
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
