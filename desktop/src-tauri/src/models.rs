use serde::{Deserialize, Serialize};
use std::collections::HashMap;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum TaskType {
    #[serde(rename = "ONE_TIME")]
    OneTime,
    #[serde(rename = "DAILY_ROUTINE")]
    DailyRoutine,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum LogStatus {
    #[serde(rename = "COMPLETED")]
    Completed,
    #[serde(rename = "SKIPPED")]
    Skipped,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum SkipReason {
    #[serde(rename = "FATIGUE")]
    Fatigue,
    #[serde(rename = "ANXIETY_TENSION")]
    AnxietyTension,
    #[serde(rename = "OVERWHELMED")]
    Overwhelmed,
    #[serde(rename = "NO_TIME")]
    NoTime,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum ThemeMode {
    #[serde(rename = "DARK")]
    Dark,
    #[serde(rename = "LIGHT")]
    Light,
}

impl Default for ThemeMode {
    fn default() -> Self {
        Self::Dark
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum HabitTrackingMode {
    #[serde(rename = "AUTO")]
    Auto,
    #[serde(rename = "ALWAYS_ASK")]
    AlwaysAsk,
    #[serde(rename = "OFF")]
    Off,
}

impl Default for HabitTrackingMode {
    fn default() -> Self {
        Self::Auto
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum FocusPhase {
    #[serde(rename = "FOCUS")]
    Focus,
    #[serde(rename = "BREAK")]
    Break,
}

impl Default for FocusPhase {
    fn default() -> Self {
        Self::Focus
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct TaskDto {
    pub id: i64,
    pub title: String,
    #[serde(rename = "type")]
    pub task_type: TaskType,
    pub resistance_score: i32,
    #[serde(default)]
    pub smallest_first_step: Option<String>,
    #[serde(default)]
    pub is_off_day_task: bool,
    #[serde(default)]
    pub is_weekly_focus: bool,
    #[serde(default)]
    pub is_archived: bool,
    pub created_at: i64,
    pub updated_at: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct TaskLogDto {
    pub id: i64,
    pub task_id: i64,
    pub task_title_snapshot: String,
    pub task_type_snapshot: TaskType,
    pub date_key: String,
    pub status: LogStatus,
    #[serde(default)]
    pub pre_tension_score: Option<i32>,
    #[serde(default)]
    pub post_difficulty_score: Option<i32>,
    #[serde(default)]
    pub used_timer_minutes: Option<i32>,
    #[serde(default)]
    pub skip_reason: Option<SkipReason>,
    pub logged_at: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PendingEvaluationItem {
    pub task_id: i64,
    pub completed_at_millis: i64,
    pub pre_resistance_snapshot: i32,
    #[serde(default)]
    pub date_key: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct RoutineReminderConfig {
    #[serde(default)]
    pub enabled: bool,
    #[serde(default = "default_reminder_hour")]
    pub hour: i32,
    #[serde(default)]
    pub minute: i32,
    #[serde(default = "default_followup_hours")]
    pub follow_up_offset_hours: i32,
}

fn default_reminder_hour() -> i32 {
    19
}

fn default_followup_hours() -> i32 {
    2
}

impl Default for RoutineReminderConfig {
    fn default() -> Self {
        Self {
            enabled: false,
            hour: 19,
            minute: 0,
            follow_up_offset_hours: 2,
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct FocusPreferences {
    #[serde(default = "default_focus_min")]
    pub default_focus_minutes: i32,
    #[serde(default = "default_break_min")]
    pub default_break_minutes: i32,
    #[serde(default = "default_cycles")]
    pub default_cycles: i32,
    #[serde(default = "default_true")]
    pub vibration_enabled: bool,
    #[serde(default)]
    pub custom_sound_uri: Option<String>,
    #[serde(default)]
    pub custom_sound_label: Option<String>,
}

fn default_focus_min() -> i32 {
    25
}
fn default_break_min() -> i32 {
    5
}
fn default_cycles() -> i32 {
    1
}
fn default_true() -> bool {
    true
}

impl Default for FocusPreferences {
    fn default() -> Self {
        Self {
            default_focus_minutes: 25,
            default_break_minutes: 5,
            default_cycles: 1,
            vibration_enabled: true,
            custom_sound_uri: None,
            custom_sound_label: None,
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ActiveFocusSession {
    #[serde(default)]
    pub task_id: Option<i64>,
    #[serde(default)]
    pub task_title: Option<String>,
    #[serde(default)]
    pub pre_tension_score: Option<i32>,
    pub focus_minutes: i32,
    pub break_minutes: i32,
    pub total_cycles: i32,
    pub current_cycle: i32,
    pub phase: FocusPhase,
    pub end_time_millis: i64,
    pub is_paused: bool,
    pub paused_remaining_seconds: i32,
    #[serde(default)]
    pub completed_triggered: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct KokinaSyncPreferencesDto {
    #[serde(default)]
    pub theme_mode: ThemeMode,
    #[serde(default)]
    pub is_off_day_mode: bool,
    #[serde(default = "default_daily_target")]
    pub daily_score_target: i32,
    #[serde(default = "default_weekly_target")]
    pub weekly_score_target: i32,
    #[serde(default = "default_monthly_target")]
    pub monthly_score_target: i32,
    #[serde(default = "default_yearly_target")]
    pub yearly_score_target: i32,
    #[serde(default)]
    pub routine_reminders: HashMap<String, RoutineReminderConfig>,
    #[serde(default)]
    pub routine_tracking_modes: HashMap<String, HabitTrackingMode>,
    #[serde(default)]
    pub graduated_notified_task_ids: Vec<i64>,
    #[serde(default)]
    pub focus_preferences: FocusPreferences,
    #[serde(default)]
    pub updated_at_millis: i64,
}

fn default_daily_target() -> i32 {
    150
}
fn default_weekly_target() -> i32 {
    850
}
fn default_monthly_target() -> i32 {
    3500
}
fn default_yearly_target() -> i32 {
    40000
}

impl Default for KokinaSyncPreferencesDto {
    fn default() -> Self {
        Self {
            theme_mode: ThemeMode::Dark,
            is_off_day_mode: false,
            daily_score_target: 150,
            weekly_score_target: 850,
            monthly_score_target: 3500,
            yearly_score_target: 40000,
            routine_reminders: HashMap::new(),
            routine_tracking_modes: HashMap::new(),
            graduated_notified_task_ids: Vec::new(),
            focus_preferences: FocusPreferences::default(),
            updated_at_millis: 0,
        }
    }
}

/// Android v0.8 ile birebir uyumlu senkronizasyon zarfı (`kokina-sync.json`).
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct KokinaSyncPayload {
    #[serde(default = "default_schema_version")]
    pub schema_version: i32,
    #[serde(default)]
    pub exported_at_epoch_ms: i64,
    #[serde(default = "default_app_version")]
    pub app_version_name: String,
    #[serde(default)]
    pub tasks: Vec<TaskDto>,
    #[serde(default)]
    pub task_logs: Vec<TaskLogDto>,
    #[serde(default)]
    pub preferences: KokinaSyncPreferencesDto,
    #[serde(default)]
    pub pending_evaluations: Vec<PendingEvaluationItem>,
    #[serde(default)]
    pub item_updated_at_millis: HashMap<String, i64>,
    #[serde(default)]
    pub deleted_task_ids: HashMap<String, i64>,
}

fn default_schema_version() -> i32 {
    1
}
fn default_app_version() -> String {
    env!("CARGO_PKG_VERSION").to_string()
}

impl Default for KokinaSyncPayload {
    fn default() -> Self {
        Self {
            schema_version: 1,
            exported_at_epoch_ms: 0,
            app_version_name: default_app_version(),
            tasks: Vec::new(),
            task_logs: Vec::new(),
            preferences: KokinaSyncPreferencesDto::default(),
            pending_evaluations: Vec::new(),
            item_updated_at_millis: HashMap::new(),
            deleted_task_ids: HashMap::new(),
        }
    }
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SyncConfig {
    #[serde(default)]
    pub token: String,
    #[serde(default)]
    pub gist_id: String,
    #[serde(default)]
    pub last_synced_at_millis: i64,
    #[serde(default)]
    pub last_sync_status: String,
    #[serde(default)]
    pub last_etag: Option<String>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum WidgetLayerMode {
    #[serde(rename = "DESKTOP_PINNED")]
    DesktopPinned,
    #[serde(rename = "ALWAYS_ON_TOP")]
    AlwaysOnTop,
}

impl Default for WidgetLayerMode {
    fn default() -> Self {
        Self::DesktopPinned
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct WidgetWindowConfig {
    #[serde(default)]
    pub visible: bool,
    #[serde(default)]
    pub x: Option<i32>,
    #[serde(default)]
    pub y: Option<i32>,
    #[serde(default)]
    pub locked: bool,
    #[serde(default)]
    pub layer_mode: WidgetLayerMode,
}

impl Default for WidgetWindowConfig {
    fn default() -> Self {
        Self {
            visible: false,
            x: None,
            y: None,
            locked: false,
            layer_mode: WidgetLayerMode::DesktopPinned,
        }
    }
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SupabaseConfig {
    #[serde(default)]
    pub project_url: String,
    #[serde(default)]
    pub publishable_key: String,
    #[serde(default)]
    pub email: String,
    #[serde(default)]
    pub access_token: String,
    #[serde(default)]
    pub refresh_token: String,
    #[serde(default)]
    pub access_token_expires_at_millis: i64,
    #[serde(default)]
    pub user_id: String,
    #[serde(default)]
    pub device_id: String,
    #[serde(default)]
    pub last_synced_at_millis: i64,
    #[serde(default)]
    pub last_sync_status: String,
}

impl SupabaseConfig {
    pub fn is_authenticated(&self) -> bool {
        !self.project_url.trim().is_empty()
            && !self.publishable_key.trim().is_empty()
            && !self.user_id.trim().is_empty()
            && (!self.access_token.trim().is_empty() || !self.refresh_token.trim().is_empty())
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SupabaseSyncEnvelope {
    pub user_id: String,
    pub payload: KokinaSyncPayload,
    pub updated_at: String,
    pub device_id: String,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct UpdateCacheState {
    #[serde(default)]
    pub last_update_check_millis: i64,
    #[serde(default)]
    pub latest_release_tag: String,
    #[serde(default)]
    pub latest_release_url: String,
    #[serde(default)]
    pub last_notified_release_tag: String,
    #[serde(default)]
    pub release_etag: String,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct UserProfile {
    #[serde(default)]
    pub id: String,
    #[serde(default)]
    pub display_name: String,
    #[serde(default)]
    pub friend_code: String,
    #[serde(default)]
    pub daily_points: i32,
    #[serde(default = "default_daily_target")]
    pub daily_target: i32,
    #[serde(default)]
    pub is_off_day: bool,
    #[serde(default)]
    pub stats_date: String,
    #[serde(default)]
    pub updated_at: String,
    #[serde(default)]
    pub last_active_at: Option<String>,
    #[serde(default)]
    pub focus_ends_at: Option<String>,
    #[serde(default)]
    pub mascot_config: serde_json::Value,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct FriendshipRecord {
    #[serde(default)]
    pub id: String,
    #[serde(default)]
    pub requester_id: String,
    #[serde(default)]
    pub addressee_id: String,
    #[serde(default)]
    pub status: String,
    #[serde(default)]
    pub created_at: String,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct SharedItemRecord {
    #[serde(default)]
    pub id: String,
    #[serde(default)]
    pub owner_id: String,
    #[serde(default)]
    pub partner_id: String,
    #[serde(default)]
    pub friendship_id: String,
    #[serde(default)]
    pub title: String,
    #[serde(default)]
    pub item_type: String,
    #[serde(default)]
    pub is_archived: bool,
    #[serde(default)]
    pub created_at: String,
}

fn default_shared_status_done() -> String {
    "done".to_string()
}

#[derive(Debug, Clone, Default, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct SharedCompletionRecord {
    #[serde(default)]
    pub id: String,
    #[serde(default)]
    pub item_id: String,
    #[serde(default)]
    pub user_id: String,
    #[serde(default)]
    pub completion_date: String,
    #[serde(default = "default_shared_status_done")]
    pub status: String,
    #[serde(default)]
    pub logged_date_key: String,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SocialCacheState {
    #[serde(default)]
    pub my_profile: Option<UserProfile>,
    #[serde(default)]
    pub profiles_by_id: HashMap<String, UserProfile>,
    #[serde(default)]
    pub friendships: Vec<FriendshipRecord>,
    #[serde(default)]
    pub shared_items: Vec<SharedItemRecord>,
    #[serde(default)]
    pub shared_completions: Vec<SharedCompletionRecord>,
    #[serde(default)]
    pub last_synced_at_millis: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct AuthSignUpResponse {
    pub status: String,
    pub email: String,
    pub message: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct DesktopLocalState {
    #[serde(default)]
    pub payload: KokinaSyncPayload,
    #[serde(default)]
    pub last_active_date_key: Option<String>,
    #[serde(default)]
    pub sync_config: SyncConfig,
    #[serde(default)]
    pub supabase_config: SupabaseConfig,
    #[serde(default)]
    pub social: SocialCacheState,
    #[serde(default)]
    pub realtime_connected: bool,
    #[serde(default)]
    pub update_cache: UpdateCacheState,
    #[serde(default)]
    pub active_focus_session: Option<ActiveFocusSession>,
    #[serde(default)]
    pub popover_pinned: bool,
    #[serde(default)]
    pub winter_snow_enabled: Option<bool>,
    #[serde(default)]
    pub widget_tasks: WidgetWindowConfig,
    #[serde(default)]
    pub widget_routines: WidgetWindowConfig,
    /// `"primary:{taskId}:{dateKey}"` veya `"followup:{taskId}:{dateKey}"` -> gönderildi mi
    #[serde(default)]
    pub sent_reminder_keys: HashMap<String, i64>,
    #[serde(default = "default_app_version")]
    pub app_version: String,
    #[serde(default = "default_true")]
    pub launch_on_startup: bool,
    #[serde(default)]
    pub autostart_initialized: bool,
}

impl Default for DesktopLocalState {
    fn default() -> Self {
        Self {
            payload: KokinaSyncPayload::default(),
            last_active_date_key: None,
            sync_config: SyncConfig::default(),
            supabase_config: SupabaseConfig::default(),
            social: SocialCacheState::default(),
            realtime_connected: false,
            update_cache: UpdateCacheState::default(),
            active_focus_session: None,
            popover_pinned: false,
            winter_snow_enabled: None,
            widget_tasks: WidgetWindowConfig::default(),
            widget_routines: WidgetWindowConfig::default(),
            sent_reminder_keys: HashMap::new(),
            app_version: default_app_version(),
            launch_on_startup: true,
            autostart_initialized: false,
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct HabitGraduationStatus {
    pub completed_days_count: i32,
    pub days_since_first_completion: i32,
    pub recent7_average: Option<f64>,
    pub has_recent_spike: bool,
    pub is_auto_graduated: bool,
    pub settled_difficulty_score: i32,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ActionFeedbackResponse {
    pub state: DesktopLocalState,
    pub island_message: Option<String>,
    pub graduated_now: bool,
}
