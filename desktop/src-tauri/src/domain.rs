use crate::models::{
    DesktopLocalState, FriendshipRecord, HabitGraduationStatus, HabitTrackingMode,
    KokinaSyncPayload, LogStatus, PendingEvaluationItem, SharedCompletionRecord, SharedItemRecord,
    SocialCacheState, TaskDto, TaskLogDto, TaskType, UserProfile,
};
use chrono::{Local, NaiveDate};
use std::collections::{HashMap, HashSet};

pub fn today_date_key() -> String {
    Local::now().format("%Y-%m-%d").to_string()
}

pub fn now_millis() -> i64 {
    chrono::Utc::now().timestamp_millis()
}

pub const NIGHT_SLEEP_INACTIVITY_MS: i64 = 2 * 60 * 60 * 1000;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum KokinaMood {
    Calm,
    Proud,
    Focused,
    Sleepy,
    Sleeping,
    NightTired,
    MorningFresh,
}

pub fn parse_iso_timestamp_millis(raw: Option<&str>) -> Option<i64> {
    let trimmed = raw?.trim();
    if trimmed.is_empty() {
        return None;
    }
    chrono::DateTime::parse_from_rfc3339(trimmed)
        .ok()
        .map(|dt| dt.timestamp_millis())
}

pub fn is_focus_active_at(focus_ends_at: Option<&str>, now_ms: i64) -> bool {
    parse_iso_timestamp_millis(focus_ends_at)
        .map(|ends_ms| ends_ms > now_ms)
        .unwrap_or(false)
}

pub fn is_inactive_for_at_least(
    last_active_at: Option<&str>,
    now_ms: i64,
    threshold_ms: i64,
) -> bool {
    let Some(last_ms) = parse_iso_timestamp_millis(last_active_at) else {
        return false;
    };
    now_ms.saturating_sub(last_ms) >= threshold_ms
}

pub fn resolve_kokina_mood(
    hour_of_day: u32,
    daily_points: i32,
    daily_target: i32,
    is_off_day: bool,
    is_focus_active: bool,
    last_active_at: Option<&str>,
    focus_ends_at: Option<&str>,
    now_ms: i64,
) -> KokinaMood {
    if is_off_day {
        return KokinaMood::Sleepy;
    }
    if is_focus_active || is_focus_active_at(focus_ends_at, now_ms) {
        return KokinaMood::Focused;
    }
    let hour = hour_of_day.rem_euclid(24);
    if hour >= 23 || hour <= 4 {
        if is_inactive_for_at_least(last_active_at, now_ms, NIGHT_SLEEP_INACTIVITY_MS) {
            return KokinaMood::Sleeping;
        }
        return KokinaMood::NightTired;
    }
    let pct = if daily_target > 0 {
        (daily_points.max(0) * 100) / daily_target
    } else {
        0
    };
    if pct >= 80 {
        return KokinaMood::Proud;
    }
    if pct >= 30 {
        return KokinaMood::Focused;
    }
    if (5..=11).contains(&hour) {
        KokinaMood::MorningFresh
    } else {
        KokinaMood::Calm
    }
}

pub fn task_meta_key(task_id: i64) -> String {
    format!("task:{task_id}")
}

pub fn log_meta_key(task_id: i64, date_key: &str) -> String {
    format!("log:{task_id}:{date_key}")
}

pub fn eval_meta_key(task_id: i64, date_key: &str) -> String {
    format!("eval:{task_id}:{date_key}")
}

/// Android `ScoreCalculator.scoreForLog` ile birebir aynı formül:
/// `10 + 4*R_önce + 3*Z_sonra + 2*max(0, R_önce - Z_sonra)`
pub fn score_for_log(log: &TaskLogDto, tasks_by_id: &HashMap<i64, &TaskDto>) -> i32 {
    if log.status != LogStatus::Completed {
        return 0;
    }
    let fallback = tasks_by_id
        .get(&log.task_id)
        .map(|t| t.resistance_score)
        .unwrap_or(5)
        .clamp(1, 10);
    let pre = log.pre_tension_score.unwrap_or(fallback).clamp(1, 10);
    let post = log.post_difficulty_score.unwrap_or(pre).clamp(1, 10);
    let expectation_bonus = 2 * (pre - post).max(0);
    10 + (4 * pre) + (3 * post) + expectation_bonus
}

/// Android `HabitGraduationEvaluator.evaluate` ile birebir aynı kurallar:
/// 1) completed_days >= 14
/// 2) days_since_first >= 21
/// 3) son 7 ort <= 4.0 ve son 7'de >= 6 sıçrama yok
pub fn evaluate_habit_graduation(
    logs: &[TaskLogDto],
    task_id: i64,
    fallback_resistance: i32,
    today: NaiveDate,
) -> HabitGraduationStatus {
    let mut latest_by_date: HashMap<&str, &TaskLogDto> = HashMap::new();
    for log in logs {
        if log.task_id != task_id || log.status != LogStatus::Completed {
            continue;
        }
        latest_by_date
            .entry(log.date_key.as_str())
            .and_modify(|existing| {
                if log.logged_at >= existing.logged_at {
                    *existing = log;
                }
            })
            .or_insert(log);
    }

    let mut daily: Vec<(&str, &TaskLogDto)> = latest_by_date.into_iter().collect();
    daily.sort_by_key(|(k, _)| *k);

    let completed_days_count = daily.len() as i32;
    if completed_days_count == 0 {
        return HabitGraduationStatus {
            completed_days_count: 0,
            days_since_first_completion: 0,
            recent7_average: None,
            has_recent_spike: false,
            is_auto_graduated: false,
            settled_difficulty_score: fallback_resistance.clamp(1, 10),
        };
    }

    let first_date = NaiveDate::parse_from_str(daily[0].0, "%Y-%m-%d").unwrap_or(today);
    let days_since_first = (today - first_date).num_days().max(0) as i32;

    let recent_slice = if daily.len() > 7 {
        &daily[daily.len() - 7..]
    } else {
        &daily[..]
    };

    let recent_scores: Vec<i32> = recent_slice
        .iter()
        .map(|(_, l)| {
            l.post_difficulty_score
                .or(l.pre_tension_score)
                .unwrap_or(fallback_resistance)
                .clamp(1, 10)
        })
        .collect();

    let sum: i32 = recent_scores.iter().sum();
    let recent_avg = sum as f64 / recent_scores.len() as f64;
    let has_spike = recent_scores.iter().any(|&s| s >= 6);

    let is_graduated = completed_days_count >= 14
        && days_since_first >= 21
        && recent_scores.len() >= 7
        && recent_avg <= 4.0
        && !has_spike;

    HabitGraduationStatus {
        completed_days_count,
        days_since_first_completion: days_since_first,
        recent7_average: Some(recent_avg),
        has_recent_spike: has_spike,
        is_auto_graduated: is_graduated,
        settled_difficulty_score: (recent_avg.round() as i32).clamp(1, 10),
    }
}

pub fn should_ask_difficulty(status: &HabitGraduationStatus, mode: HabitTrackingMode) -> bool {
    match mode {
        HabitTrackingMode::AlwaysAsk => true,
        HabitTrackingMode::Off => false,
        HabitTrackingMode::Auto => !status.is_auto_graduated,
    }
}

pub fn build_scientific_feedback(pre_resistance: i32, post_difficulty: i32, seed: i64) -> String {
    let pre = pre_resistance.clamp(1, 10);
    let post = post_difficulty.clamp(1, 10);
    let diff = post - pre;

    let much_easier = [
        "Zihnin olduğundan ağır öngörmüş; eşiği geçince direnç hızla düşüyor.",
        "Başlamadan önceki tahmin gerçektekinden yüksekti; beyin bunu yeni kanıt olarak kaydeder.",
        "Beklenti ihlali oluştu; erteleme eşiğini geçmek düşündüğünden daha hafifmiş.",
        "Korkulan ağırlık gerçekte yoktu; bir dahaki başlangıçta bu deneyim işini kolaylaştırır.",
    ];
    let slightly_easier = [
        "Başlamak en zor kısımdı, girdikten sonra biraz daha hafifledi.",
        "Eşiği geçince yük hafifçe azaldı; ivme böyle kazanılır.",
        "Tahmininden bir kademe daha kolay aktı; küçük farklar alışkanlık güvenini büyütür.",
    ];
    let as_expected = [
        "Beklediğin kadar zorladı ama ertelemeden bitirdin; alışkanlık kanıtı böyle yazılır.",
        "Tahminin isabetliydi ve buna rağmen tamamladın; öz-yeterlik tam olarak budur.",
        "Zorluk beklediğin düzeydeydi ama geri çekilmedin; tutarlılık kaydı güçlendi.",
    ];
    let harder = [
        "Tahmininden ağır çıktı ama bırakmadın; en güçlü öz-yeterlik kaydı budur.",
        "Beklediğinden daha çok efor istedi yine de tamamladın; dayanıklılık böyle inşa edilir.",
        "Yük tahminini aştı ama yarıda kalmadı; zorlu günde bitirmek en değerli kanıttır.",
    ];

    let (header, pool): (String, &[&str]) = if post <= pre - 2 {
        (format!("Beklenti {pre} → Gerçek {post} ({diff})"), &much_easier)
    } else if post == pre - 1 {
        (format!("Beklenti {pre} → Gerçek {post} (-1)"), &slightly_easier)
    } else if post == pre {
        (format!("Beklenti {pre} → Gerçek {post}"), &as_expected)
    } else {
        (format!("Beklenti {pre} → Gerçek {post} (+{diff})"), &harder)
    };

    let idx = (seed.unsigned_abs() as usize) % pool.len();
    format!("{header} • {}", pool[idx])
}

/// Gece 00:00 gün devri: önceki günlerden kalan COMPLETED tek seferlik görevleri arşivler,
/// Off-Day modunu kapatır. İlk kurulumda (`None`) Off-Day'e dokunmaz.
pub fn execute_day_rollover(state: &mut DesktopLocalState, current_date_key: &str, now_ms: i64) -> bool {
    match state.last_active_date_key.as_deref() {
        None | Some("") => {
            state.last_active_date_key = Some(current_date_key.to_string());
            false
        }
        Some(last) if last >= current_date_key => false,
        Some(_) => {
            let completed_before_ids: HashSet<i64> = state
                .payload
                .task_logs
                .iter()
                .filter(|l| l.status == LogStatus::Completed && l.date_key.as_str() < current_date_key)
                .map(|l| l.task_id)
                .collect();

            for task in &mut state.payload.tasks {
                if task.task_type == TaskType::OneTime
                    && !task.is_archived
                    && completed_before_ids.contains(&task.id)
                {
                    task.is_archived = true;
                    task.is_weekly_focus = false;
                    task.updated_at = now_ms;
                    state
                        .payload
                        .item_updated_at_millis
                        .insert(task_meta_key(task.id), now_ms);
                }
            }

            if state.payload.preferences.is_off_day_mode {
                state.payload.preferences.is_off_day_mode = false;
                state.payload.preferences.updated_at_millis = now_ms;
            }
            state.last_active_date_key = Some(current_date_key.to_string());
            true
        }
    }
}

/// Android `KokinaSyncMerger.merge` ile birebir aynı çakışma çözümleme mantığı.
pub fn merge_sync_payloads(
    local: &KokinaSyncPayload,
    remote: &KokinaSyncPayload,
    now_ms: i64,
) -> KokinaSyncPayload {
    let mut merged_deleted: HashMap<String, i64> = HashMap::new();
    for (k, &v) in &local.deleted_task_ids {
        merged_deleted.insert(k.clone(), v);
    }
    for (k, &v) in &remote.deleted_task_ids {
        merged_deleted
            .entry(k.clone())
            .and_modify(|e| *e = (*e).max(v))
            .or_insert(v);
    }

    let mut merged_updated: HashMap<String, i64> = HashMap::new();
    for (k, &v) in &local.item_updated_at_millis {
        merged_updated.insert(k.clone(), v);
    }
    for (k, &v) in &remote.item_updated_at_millis {
        merged_updated
            .entry(k.clone())
            .and_modify(|e| *e = (*e).max(v))
            .or_insert(v);
    }

    let local_tasks: HashMap<i64, &TaskDto> = local.tasks.iter().map(|t| (t.id, t)).collect();
    let remote_tasks: HashMap<i64, &TaskDto> = remote.tasks.iter().map(|t| (t.id, t)).collect();
    let mut all_ids: Vec<i64> = local_tasks
        .keys()
        .chain(remote_tasks.keys())
        .copied()
        .collect::<HashSet<_>>()
        .into_iter()
        .collect();
    all_ids.sort_unstable();

    let mut merged_tasks = Vec::new();
    for id in all_ids {
        let l_task = local_tasks.get(&id).copied();
        let r_task = remote_tasks.get(&id).copied();
        let key = task_meta_key(id);

        let l_ts = l_task
            .map(|t| t.updated_at)
            .unwrap_or(0)
            .max(*local.item_updated_at_millis.get(&key).unwrap_or(&0));
        let r_ts = r_task
            .map(|t| t.updated_at)
            .unwrap_or(0)
            .max(*remote.item_updated_at_millis.get(&key).unwrap_or(&0));

        let (winner, winner_ts) = match (l_task, r_task) {
            (Some(lt), None) => (lt.clone(), l_ts),
            (None, Some(rt)) => (rt.clone(), r_ts),
            (Some(lt), Some(rt)) => {
                if r_ts > l_ts {
                    (rt.clone(), r_ts)
                } else {
                    (lt.clone(), l_ts)
                }
            }
            (None, None) => continue,
        };

        if let Some(&del_ts) = merged_deleted.get(&id.to_string()) {
            if del_ts >= winner_ts {
                continue;
            }
        }

        merged_updated
            .entry(key)
            .and_modify(|e| *e = (*e).max(winner_ts))
            .or_insert(winner_ts);
        merged_tasks.push(winner);
    }

    let surviving_ids: HashSet<i64> = merged_tasks.iter().map(|t| t.id).collect();

    let mut local_logs: HashMap<(i64, String), &TaskLogDto> = HashMap::new();
    for l in &local.task_logs {
        if !surviving_ids.contains(&l.task_id) {
            continue;
        }
        local_logs
            .entry((l.task_id, l.date_key.clone()))
            .and_modify(|e| {
                if l.logged_at >= e.logged_at {
                    *e = l;
                }
            })
            .or_insert(l);
    }

    let mut remote_logs: HashMap<(i64, String), &TaskLogDto> = HashMap::new();
    for l in &remote.task_logs {
        if !surviving_ids.contains(&l.task_id) {
            continue;
        }
        remote_logs
            .entry((l.task_id, l.date_key.clone()))
            .and_modify(|e| {
                if l.logged_at >= e.logged_at {
                    *e = l;
                }
            })
            .or_insert(l);
    }

    let mut log_pairs: Vec<(i64, String)> = local_logs
        .keys()
        .chain(remote_logs.keys())
        .cloned()
        .collect::<HashSet<_>>()
        .into_iter()
        .collect();
    log_pairs.sort_by(|a, b| a.1.cmp(&b.1).then_with(|| a.0.cmp(&b.0)));

    let mut merged_logs = Vec::new();
    for pair in log_pairs {
        let l_log = local_logs.get(&pair).copied();
        let r_log = remote_logs.get(&pair).copied();
        let key = log_meta_key(pair.0, &pair.1);
        let l_meta = *local.item_updated_at_millis.get(&key).unwrap_or(&0);
        let r_meta = *remote.item_updated_at_millis.get(&key).unwrap_or(&0);

        let chosen = match (l_log, r_log) {
            (Some(ll), None) => ll.clone(),
            (None, Some(rl)) => rl.clone(),
            (Some(ll), Some(rl)) => {
                if ll.status == LogStatus::Completed && rl.status == LogStatus::Completed {
                    if ll.post_difficulty_score.is_some() && rl.post_difficulty_score.is_none() {
                        ll.clone()
                    } else if rl.post_difficulty_score.is_some()
                        && ll.post_difficulty_score.is_none()
                    {
                        rl.clone()
                    } else {
                        let l_eff = ll.logged_at.max(l_meta);
                        let r_eff = rl.logged_at.max(r_meta);
                        if r_eff > l_eff {
                            rl.clone()
                        } else {
                            ll.clone()
                        }
                    }
                } else {
                    let l_eff = ll.logged_at.max(l_meta);
                    let r_eff = rl.logged_at.max(r_meta);
                    if r_eff > l_eff {
                        rl.clone()
                    } else if l_eff > r_eff {
                        ll.clone()
                    } else if rl.status == LogStatus::Completed && ll.status != LogStatus::Completed
                    {
                        rl.clone()
                    } else if ll.status == LogStatus::Completed && rl.status != LogStatus::Completed
                    {
                        ll.clone()
                    } else if rl.post_difficulty_score.is_some()
                        && ll.post_difficulty_score.is_none()
                    {
                        rl.clone()
                    } else {
                        ll.clone()
                    }
                }
            }
            (None, None) => continue,
        };
        merged_logs.push(chosen);
    }

    for log in &merged_logs {
        let l_key = log_meta_key(log.task_id, &log.date_key);
        let l_ts = merged_updated
            .get(&l_key)
            .copied()
            .unwrap_or(0)
            .max(log.logged_at);
        merged_updated.insert(l_key, l_ts);
        if log.status == LogStatus::Completed && log.post_difficulty_score.is_some() {
            let e_key = eval_meta_key(log.task_id, &log.date_key);
            merged_updated
                .entry(e_key)
                .and_modify(|e| *e = (*e).max(l_ts))
                .or_insert(l_ts);
        }
    }

    let merged_prefs = if remote.preferences.updated_at_millis > local.preferences.updated_at_millis
    {
        remote.preferences.clone()
    } else {
        local.preferences.clone()
    };

    let surviving_tasks_by_id: HashMap<i64, &TaskDto> =
        merged_tasks.iter().map(|t| (t.id, t)).collect();
    let merged_logs_by_pair: HashMap<(i64, String), &TaskLogDto> = merged_logs
        .iter()
        .map(|l| ((l.task_id, l.date_key.clone()), l))
        .collect();

    let synthesized_pending: Vec<PendingEvaluationItem> = merged_logs
        .iter()
        .filter_map(|log| {
            if log.status != LogStatus::Completed || log.post_difficulty_score.is_some() {
                return None;
            }
            let task = surviving_tasks_by_id.get(&log.task_id)?;
            if task.is_archived {
                return None;
            }
            let e_ts = merged_updated
                .get(&eval_meta_key(log.task_id, &log.date_key))
                .copied()
                .unwrap_or(0);
            if e_ts >= log.logged_at {
                return None;
            }
            Some(PendingEvaluationItem {
                task_id: log.task_id,
                completed_at_millis: log.logged_at,
                pre_resistance_snapshot: log
                    .pre_tension_score
                    .unwrap_or(task.resistance_score)
                    .clamp(1, 10),
                date_key: log.date_key.clone(),
            })
        })
        .collect();

    let mut pending_seen: HashSet<(i64, String)> = HashSet::new();
    let mut merged_pending = Vec::new();
    for item in local
        .pending_evaluations
        .iter()
        .chain(remote.pending_evaluations.iter())
        .chain(synthesized_pending.iter())
    {
        let Some(task) = surviving_tasks_by_id.get(&item.task_id) else {
            continue;
        };
        if task.is_archived {
            continue;
        }
        let e_ts = merged_updated
            .get(&eval_meta_key(item.task_id, &item.date_key))
            .copied()
            .unwrap_or(0);
        if e_ts >= item.completed_at_millis {
            continue;
        }
        if let Some(matching_log) = merged_logs_by_pair.get(&(item.task_id, item.date_key.clone()))
        {
            if matching_log.status == LogStatus::Skipped
                || (matching_log.status == LogStatus::Completed
                    && matching_log.post_difficulty_score.is_some())
            {
                continue;
            }
        }
        if pending_seen.insert((item.task_id, item.date_key.clone())) {
            merged_pending.push(item.clone());
        }
    }
    merged_pending.sort_by_key(|p| p.completed_at_millis);

    KokinaSyncPayload {
        schema_version: local.schema_version.max(remote.schema_version).max(1),
        exported_at_epoch_ms: now_ms,
        app_version_name: local.app_version_name.clone(),
        tasks: merged_tasks,
        task_logs: merged_logs,
        preferences: merged_prefs,
        pending_evaluations: merged_pending,
        item_updated_at_millis: merged_updated,
        deleted_task_ids: merged_deleted,
    }
}

pub const SHARED_TASK_SENTINEL_DATE: &str = "1970-01-01";
pub const SHARED_ITEM_TYPE_TASK: &str = "task";
pub const SHARED_ITEM_TYPE_ROUTINE: &str = "routine";
pub const SHARED_STATUS_DONE: &str = "done";
pub const SHARED_STATUS_SKIPPED: &str = "skipped";
pub const DEFAULT_SHARED_ITEM_SCORE: i32 = 45;

pub fn normalize_shared_item_type(raw: &str) -> &'static str {
    let lower = raw.trim().to_ascii_lowercase();
    match lower.as_str() {
        "routine" | "daily_routine" | "dailyroutine" | "rutin" => SHARED_ITEM_TYPE_ROUTINE,
        _ => SHARED_ITEM_TYPE_TASK,
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum SharedCompletionStatus {
    Pending,
    Done,
    Skipped,
}

pub fn parse_shared_status(raw: Option<&str>) -> SharedCompletionStatus {
    match raw {
        None => SharedCompletionStatus::Pending,
        Some(s) => {
            if s.trim().eq_ignore_ascii_case(SHARED_STATUS_SKIPPED) {
                SharedCompletionStatus::Skipped
            } else {
                SharedCompletionStatus::Done
            }
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct EffectiveDailyStats {
    pub daily_points: i32,
    pub daily_target: i32,
    pub is_off_day: bool,
    pub is_current_day: bool,
}

pub fn effective_profile_stats_for_date(
    profile: Option<&UserProfile>,
    local_today: &str,
) -> EffectiveDailyStats {
    let target = profile.map(|p| p.daily_target.max(1)).unwrap_or(150);
    let today = local_today.trim();
    if let Some(p) = profile {
        if !today.is_empty() && p.stats_date.trim() == today {
            return EffectiveDailyStats {
                daily_points: p.daily_points.max(0),
                daily_target: target,
                is_off_day: p.is_off_day,
                is_current_day: true,
            };
        }
    }
    EffectiveDailyStats {
        daily_points: 0,
        daily_target: target,
        is_off_day: false,
        is_current_day: false,
    }
}

pub fn normalize_friend_code(raw: &str) -> String {
    raw.trim()
        .chars()
        .filter(|c| c.is_ascii_alphanumeric())
        .map(|c| c.to_ascii_uppercase())
        .take(6)
        .collect()
}

pub fn format_friend_code(raw: &str) -> String {
    let norm = normalize_friend_code(raw);
    if norm.len() <= 3 {
        norm
    } else {
        format!("{}-{}", &norm[..3], &norm[3..])
    }
}

pub fn extract_initial(name: &str) -> String {
    let trimmed = name.trim();
    match trimmed.chars().next() {
        None => "?".to_string(),
        Some('i') => "İ".to_string(),
        Some('ı') => "I".to_string(),
        Some(c) => c.to_uppercase().collect(),
    }
}

pub fn shared_completion_date_for(item_type: &str, local_today: &str) -> String {
    if normalize_shared_item_type(item_type) == SHARED_ITEM_TYPE_ROUTINE {
        local_today.to_string()
    } else {
        SHARED_TASK_SENTINEL_DATE.to_string()
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ResolvedSharedItem {
    pub item: SharedItemRecord,
    pub partner_id: String,
    pub partner_display_name: String,
    pub partner_initial: String,
    pub completion_date_key: String,
    pub my_status: SharedCompletionStatus,
    pub partner_status: SharedCompletionStatus,
    pub my_completed: bool,
    pub my_skipped: bool,
    pub my_handled: bool,
    pub partner_completed: bool,
    pub my_logged_date_key: String,
}

pub fn partner_id_for_shared_item(
    item: &SharedItemRecord,
    friendships: &[FriendshipRecord],
    my_user_id: &str,
) -> String {
    if item.owner_id == my_user_id && !item.partner_id.is_empty() && item.partner_id != my_user_id {
        return item.partner_id.clone();
    }
    if item.partner_id == my_user_id && !item.owner_id.is_empty() && item.owner_id != my_user_id {
        return item.owner_id.clone();
    }
    if !item.friendship_id.is_empty() {
        if let Some(f) = friendships.iter().find(|f| f.id == item.friendship_id) {
            return if f.requester_id == my_user_id {
                f.addressee_id.clone()
            } else {
                f.requester_id.clone()
            };
        }
    }
    if item.owner_id != my_user_id && !item.owner_id.is_empty() {
        item.owner_id.clone()
    } else if !item.partner_id.is_empty() && item.partner_id != my_user_id {
        item.partner_id.clone()
    } else {
        String::new()
    }
}

pub fn resolve_shared_items(
    social: &SocialCacheState,
    my_user_id: &str,
    item_type: &str,
    local_today: &str,
) -> Vec<ResolvedSharedItem> {
    if my_user_id.trim().is_empty() {
        return Vec::new();
    }
    let want_type = normalize_shared_item_type(item_type);
    let mut out = Vec::new();
    for item in &social.shared_items {
        if item.is_archived || normalize_shared_item_type(&item.item_type) != want_type {
            continue;
        }
        let partner_id = partner_id_for_shared_item(item, &social.friendships, my_user_id);
        if partner_id.is_empty() {
            continue;
        }
        let date_key = shared_completion_date_for(want_type, local_today);
        let my_row = social.shared_completions.iter().rfind(|c| {
            c.item_id == item.id && c.user_id == my_user_id && c.completion_date == date_key
        });
        let partner_row = social.shared_completions.iter().rfind(|c| {
            c.item_id == item.id && c.user_id == partner_id && c.completion_date == date_key
        });
        let my_status = parse_shared_status(my_row.map(|r| r.status.as_str()));
        let partner_status = parse_shared_status(partner_row.map(|r| r.status.as_str()));
        let partner_display_name = social
            .profiles_by_id
            .get(&partner_id)
            .map(|p| p.display_name.trim())
            .filter(|s| !s.is_empty())
            .unwrap_or("Arkadaş")
            .to_string();
        let partner_initial = extract_initial(&partner_display_name);

        out.push(ResolvedSharedItem {
            item: item.clone(),
            partner_id,
            partner_display_name,
            partner_initial,
            completion_date_key: date_key,
            my_status,
            partner_status,
            my_completed: my_status == SharedCompletionStatus::Done,
            my_skipped: my_status == SharedCompletionStatus::Skipped,
            my_handled: my_status != SharedCompletionStatus::Pending,
            partner_completed: partner_status == SharedCompletionStatus::Done,
            my_logged_date_key: my_row.map(|r| r.logged_date_key.clone()).unwrap_or_default(),
        });
    }
    out
}

/// Popover `handledShared` kuralı ile aynı: önceki günde işlenmiş (done/skipped) ortak görev gizlenir.
/// Tarih bilgisi hiç olmayan işlenmiş ortak görev de takılı kalmaması için gizlenir.
pub fn is_shared_item_visible_today(shared: &ResolvedSharedItem, local_today: &str) -> bool {
    if !shared.my_handled {
        return true;
    }
    if normalize_shared_item_type(&shared.item.item_type) == SHARED_ITEM_TYPE_ROUTINE {
        return true;
    }
    let logged = shared.my_logged_date_key.trim();
    !logged.is_empty() && logged == local_today
}

/// Önceki günlerde tamamlanmış tek seferlik kişisel görev (gün devri arşivlemesi gecikse de) gizlenir.
pub fn is_personal_one_time_stale(logs: &[TaskLogDto], task_id: i64, local_today: &str) -> bool {
    logs.iter().any(|l| {
        l.task_id == task_id && l.status == LogStatus::Completed && l.date_key.as_str() < local_today
    })
}

pub fn set_local_shared_status(
    completions: &mut Vec<SharedCompletionRecord>,
    item_id: &str,
    user_id: &str,
    completion_date: &str,
    status: Option<&str>,
    logged_date_key: &str,
) {
    completions.retain(|c| {
        !(c.item_id == item_id && c.user_id == user_id && c.completion_date == completion_date)
    });
    if let Some(st) = status {
        completions.push(SharedCompletionRecord {
            id: String::new(),
            item_id: item_id.to_string(),
            user_id: user_id.to_string(),
            completion_date: completion_date.to_string(),
            status: st.to_string(),
            logged_date_key: logged_date_key.to_string(),
        });
    }
}

pub fn toggle_local_shared_completion(
    completions: &mut Vec<SharedCompletionRecord>,
    item_id: &str,
    user_id: &str,
    completion_date: &str,
) -> bool {
    let exists_done = completions.iter().any(|c| {
        c.item_id == item_id
            && c.user_id == user_id
            && c.completion_date == completion_date
            && parse_shared_status(Some(c.status.as_str())) == SharedCompletionStatus::Done
    });
    if exists_done {
        set_local_shared_status(completions, item_id, user_id, completion_date, None, "");
        false
    } else {
        set_local_shared_status(
            completions,
            item_id,
            user_id,
            completion_date,
            Some(SHARED_STATUS_DONE),
            completion_date,
        );
        true
    }
}

pub fn daily_score_for_shared_completions(
    social: &SocialCacheState,
    my_user_id: &str,
    local_today: &str,
) -> i32 {
    if my_user_id.trim().is_empty() || local_today.trim().is_empty() {
        return 0;
    }
    let mut score = 0;
    for item in &social.shared_items {
        if item.is_archived {
            continue;
        }
        let norm_type = normalize_shared_item_type(&item.item_type);
        let date_key = shared_completion_date_for(norm_type, local_today);
        let Some(my_row) = social.shared_completions.iter().rfind(|c| {
            c.item_id == item.id && c.user_id == my_user_id && c.completion_date == date_key
        }) else {
            continue;
        };
        if parse_shared_status(Some(my_row.status.as_str())) != SharedCompletionStatus::Done {
            continue;
        }
        let counts_today = norm_type == SHARED_ITEM_TYPE_ROUTINE
            || my_row.logged_date_key.trim() == local_today.trim();
        if counts_today {
            score += DEFAULT_SHARED_ITEM_SCORE;
        }
    }
    score
}

pub fn update_local_shared_item(
    social: &mut SocialCacheState,
    item_id: &str,
    title: &str,
    item_type: Option<&str>,
) -> bool {
    let trimmed_title = title.trim();
    if trimmed_title.is_empty() {
        return false;
    }
    let Some(item) = social.shared_items.iter_mut().find(|i| i.id == item_id) else {
        return false;
    };
    item.title = trimmed_title.to_string();
    if let Some(raw_type) = item_type {
        let normalized = raw_type.trim().to_ascii_lowercase();
        if normalized == "task" || normalized == "routine" {
            item.item_type = normalized;
        }
    }
    true
}

pub fn compute_today_total_score(state: &DesktopLocalState, local_today: &str) -> i32 {
    let tasks_by_id: HashMap<i64, &TaskDto> = state.payload.tasks.iter().map(|t| (t.id, t)).collect();
    let personal_score: i32 = state
        .payload
        .task_logs
        .iter()
        .filter(|l| l.date_key == local_today)
        .map(|l| score_for_log(l, &tasks_by_id))
        .sum();
    let shared_score = if state.supabase_config.is_authenticated() {
        daily_score_for_shared_completions(&state.social, &state.supabase_config.user_id, local_today)
    } else {
        0
    };
    personal_score + shared_score
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::models::{KokinaSyncPreferencesDto, ThemeMode};

    fn mk_task(id: i64, title: &str, task_type: TaskType, updated_at: i64) -> TaskDto {
        TaskDto {
            id,
            title: title.to_string(),
            task_type,
            resistance_score: 7,
            smallest_first_step: None,
            is_off_day_task: false,
            is_weekly_focus: false,
            is_archived: false,
            created_at: 1000,
            updated_at,
        }
    }

    fn mk_log(id: i64, task_id: i64, date_key: &str, pre: i32, post: i32, logged_at: i64) -> TaskLogDto {
        TaskLogDto {
            id,
            task_id,
            task_title_snapshot: "Test".to_string(),
            task_type_snapshot: TaskType::DailyRoutine,
            date_key: date_key.to_string(),
            status: LogStatus::Completed,
            pre_tension_score: Some(pre),
            post_difficulty_score: Some(post),
            used_timer_minutes: None,
            skip_reason: None,
            logged_at,
        }
    }

    #[test]
    fn score_formula_matches_android_exactly() {
        let t = mk_task(1, "Ders", TaskType::OneTime, 1000);
        let map = HashMap::from([(1, &t)]);
        // pre=8, post=3 -> 10 + 32 + 9 + 2*(5) = 61
        let l1 = mk_log(1, 1, "2026-12-08", 8, 3, 1000);
        assert_eq!(score_for_log(&l1, &map), 61);
        // pre=5, post=7 -> 10 + 20 + 21 + 0 = 51
        let l2 = mk_log(2, 1, "2026-12-08", 5, 7, 1000);
        assert_eq!(score_for_log(&l2, &map), 51);
    }

    #[test]
    fn habit_graduation_checks_14_days_21_span_avg_and_no_spike() {
        let today = NaiveDate::from_ymd_opt(2026, 12, 8).unwrap();
        let mut logs = Vec::new();
        for i in 0..7 {
            let d = today - chrono::Duration::days(25 - i * 2);
            logs.push(mk_log(i, 10, &d.format("%Y-%m-%d").to_string(), 6, 5, i * 1000));
        }
        let recent_days = [10, 8, 6, 4, 3, 1, 0];
        for (idx, &ago) in recent_days.iter().enumerate() {
            let d = today - chrono::Duration::days(ago);
            logs.push(mk_log(
                100 + idx as i64,
                10,
                &d.format("%Y-%m-%d").to_string(),
                6,
                3,
                100_000 + idx as i64,
            ));
        }

        let status = evaluate_habit_graduation(&logs, 10, 6, today);
        assert!(status.is_auto_graduated);
        assert!(!should_ask_difficulty(&status, HabitTrackingMode::Auto));
        assert!(should_ask_difficulty(&status, HabitTrackingMode::AlwaysAsk));

        // Sıçrama (>=6) eklenirse mezun olmaz
        logs.last_mut().unwrap().post_difficulty_score = Some(6);
        let spiked = evaluate_habit_graduation(&logs, 10, 6, today);
        assert!(spiked.has_recent_spike);
        assert!(!spiked.is_auto_graduated);
    }

    #[test]
    fn day_rollover_archives_completed_one_time_and_resets_off_day() {
        let mut state = DesktopLocalState::default();
        state.last_active_date_key = Some("2026-12-07".to_string());
        state.payload.preferences.is_off_day_mode = true;
        state.payload.tasks.push(mk_task(1, "Tek Seferlik", TaskType::OneTime, 1000));
        state.payload.tasks.push(mk_task(2, "Rutin", TaskType::DailyRoutine, 1000));
        state.payload.task_logs.push(mk_log(1, 1, "2026-12-07", 7, 4, 2000));
        state.payload.task_logs.push(mk_log(2, 2, "2026-12-07", 5, 3, 2000));

        let rolled = execute_day_rollover(&mut state, "2026-12-08", 5000);
        assert!(rolled);
        assert!(!state.payload.preferences.is_off_day_mode);
        assert!(state.payload.tasks[0].is_archived);
        assert!(!state.payload.tasks[1].is_archived);
    }

    #[test]
    fn sync_merger_resolves_lww_tombstones_and_logs() {
        let mut local = KokinaSyncPayload::default();
        local.tasks.push(mk_task(1, "Eski", TaskType::DailyRoutine, 10_000));
        local.tasks.push(mk_task(2, "Silinecek", TaskType::OneTime, 12_000));
        local.task_logs.push(mk_log(1, 1, "2026-12-08", 7, 6, 15_000));
        local.task_logs.push(mk_log(2, 2, "2026-12-08", 5, 5, 12_000));
        local.preferences = KokinaSyncPreferencesDto {
            theme_mode: ThemeMode::Dark,
            updated_at_millis: 10_000,
            ..Default::default()
        };

        let mut remote = KokinaSyncPayload::default();
        remote.tasks.push(mk_task(1, "Güncel Android", TaskType::DailyRoutine, 20_000));
        remote.deleted_task_ids.insert("2".to_string(), 25_000);
        remote.task_logs.push(mk_log(9, 1, "2026-12-08", 7, 3, 22_000));
        remote.preferences = KokinaSyncPreferencesDto {
            theme_mode: ThemeMode::Light,
            updated_at_millis: 20_000,
            ..Default::default()
        };

        let merged = merge_sync_payloads(&local, &remote, 30_000);
        assert_eq!(merged.tasks.len(), 1);
        assert_eq!(merged.tasks[0].title, "Güncel Android");
        assert_eq!(merged.task_logs.len(), 1);
        assert_eq!(merged.task_logs[0].post_difficulty_score, Some(3));
        assert_eq!(merged.preferences.theme_mode, ThemeMode::Light);
    }

    #[test]
    fn scored_post_difficulty_is_not_reverted_to_null_by_echo_snapshot() {
        let mut local = KokinaSyncPayload::default();
        local
            .tasks
            .push(mk_task(7, "Maruz Kalma", TaskType::OneTime, 20_000));
        local
            .task_logs
            .push(mk_log(1, 7, "2026-12-09", 6, 4, 20_000));
        local
            .item_updated_at_millis
            .insert(eval_meta_key(7, "2026-12-09"), 20_000);

        let mut remote = KokinaSyncPayload::default();
        remote
            .tasks
            .push(mk_task(7, "Maruz Kalma", TaskType::OneTime, 25_000));
        remote.task_logs.push(TaskLogDto {
            id: 2,
            task_id: 7,
            task_title_snapshot: "Maruz Kalma".to_string(),
            task_type_snapshot: TaskType::OneTime,
            date_key: "2026-12-09".to_string(),
            status: LogStatus::Completed,
            pre_tension_score: Some(6),
            post_difficulty_score: None,
            used_timer_minutes: None,
            skip_reason: None,
            logged_at: 25_000,
        });
        remote.pending_evaluations.push(PendingEvaluationItem {
            task_id: 7,
            completed_at_millis: 18_000,
            pre_resistance_snapshot: 6,
            date_key: "2026-12-09".to_string(),
        });

        let merged = merge_sync_payloads(&local, &remote, 30_000);
        assert_eq!(merged.task_logs.len(), 1);
        assert_eq!(merged.task_logs[0].post_difficulty_score, Some(4));
        assert!(merged.pending_evaluations.is_empty());
    }

    #[test]
    fn remote_completed_without_post_difficulty_synthesizes_pending_evaluation() {
        let mut local = KokinaSyncPayload::default();
        local
            .tasks
            .push(mk_task(8, "Telefon Aç", TaskType::OneTime, 10_000));

        let mut remote = KokinaSyncPayload::default();
        remote
            .tasks
            .push(mk_task(8, "Telefon Aç", TaskType::OneTime, 20_000));
        remote.task_logs.push(TaskLogDto {
            id: 3,
            task_id: 8,
            task_title_snapshot: "Telefon Aç".to_string(),
            task_type_snapshot: TaskType::OneTime,
            date_key: "2026-12-09".to_string(),
            status: LogStatus::Completed,
            pre_tension_score: Some(7),
            post_difficulty_score: None,
            used_timer_minutes: None,
            skip_reason: None,
            logged_at: 20_000,
        });

        let merged = merge_sync_payloads(&local, &remote, 25_000);
        assert_eq!(merged.pending_evaluations.len(), 1);
        assert_eq!(merged.pending_evaluations[0].task_id, 8);
        assert_eq!(merged.pending_evaluations[0].date_key, "2026-12-09");
        assert_eq!(merged.pending_evaluations[0].pre_resistance_snapshot, 7);
    }

    #[test]
    fn shared_completion_date_uses_sentinel_for_tasks_and_local_date_for_routines() {
        assert_eq!(
            shared_completion_date_for(SHARED_ITEM_TYPE_TASK, "2026-12-11"),
            "1970-01-01"
        );
        assert_eq!(
            shared_completion_date_for(SHARED_ITEM_TYPE_ROUTINE, "2026-12-11"),
            "2026-12-11"
        );
        assert_eq!(format_friend_code("ab12cd"), "AB1-2CD");
        assert_eq!(extract_initial("irem"), "İ");
    }

    #[test]
    fn dual_check_matching_keeps_own_and_partner_ticks_independent() {
        use crate::models::UserProfile;

        let me = "u-me";
        let partner = "u-partner";
        let mut social = SocialCacheState::default();
        social.profiles_by_id.insert(
            partner.to_string(),
            UserProfile {
                id: partner.to_string(),
                display_name: "Deniz".to_string(),
                friend_code: "K7M-4P2".to_string(),
                ..Default::default()
            },
        );
        social.friendships.push(FriendshipRecord {
            id: "f-1".to_string(),
            requester_id: me.to_string(),
            addressee_id: partner.to_string(),
            status: "accepted".to_string(),
            created_at: String::new(),
        });
        social.shared_items.push(SharedItemRecord {
            id: "s-task".to_string(),
            owner_id: me.to_string(),
            partner_id: partner.to_string(),
            friendship_id: "f-1".to_string(),
            title: "Ortak alışveriş".to_string(),
            item_type: SHARED_ITEM_TYPE_TASK.to_string(),
            is_archived: false,
            created_at: String::new(),
        });
        social.shared_items.push(SharedItemRecord {
            id: "s-routine".to_string(),
            owner_id: partner.to_string(),
            partner_id: me.to_string(),
            friendship_id: "f-1".to_string(),
            title: "Akşam yürüyüşü".to_string(),
            item_type: SHARED_ITEM_TYPE_ROUTINE.to_string(),
            is_archived: false,
            created_at: String::new(),
        });
        social.shared_completions.push(SharedCompletionRecord {
            id: "c1".to_string(),
            item_id: "s-task".to_string(),
            user_id: partner.to_string(),
            completion_date: SHARED_TASK_SENTINEL_DATE.to_string(),
            status: SHARED_STATUS_DONE.to_string(),
            logged_date_key: "2026-12-11".to_string(),
        });
        social.shared_completions.push(SharedCompletionRecord {
            id: "c2".to_string(),
            item_id: "s-routine".to_string(),
            user_id: partner.to_string(),
            completion_date: "2026-12-10".to_string(),
            status: SHARED_STATUS_DONE.to_string(),
            logged_date_key: "2026-12-10".to_string(),
        });
        social.shared_completions.push(SharedCompletionRecord {
            id: "c3".to_string(),
            item_id: "s-routine".to_string(),
            user_id: me.to_string(),
            completion_date: "2026-12-11".to_string(),
            status: SHARED_STATUS_DONE.to_string(),
            logged_date_key: "2026-12-11".to_string(),
        });

        let tasks = resolve_shared_items(&social, me, SHARED_ITEM_TYPE_TASK, "2026-12-11");
        assert_eq!(tasks.len(), 1);
        assert!(!tasks[0].my_completed);
        assert!(tasks[0].partner_completed);
        assert_eq!(tasks[0].partner_initial, "D");

        let routines = resolve_shared_items(&social, me, SHARED_ITEM_TYPE_ROUTINE, "2026-12-11");
        assert_eq!(routines.len(), 1);
        assert!(routines[0].my_completed);
        assert!(!routines[0].partner_completed);

        let now_checked = toggle_local_shared_completion(
            &mut social.shared_completions,
            "s-task",
            me,
            SHARED_TASK_SENTINEL_DATE,
        );
        assert!(now_checked);
        let tasks_after = resolve_shared_items(&social, me, SHARED_ITEM_TYPE_TASK, "2026-12-11");
        assert!(tasks_after[0].my_completed);
        assert!(tasks_after[0].partner_completed);

        let now_unchecked = toggle_local_shared_completion(
            &mut social.shared_completions,
            "s-task",
            me,
            SHARED_TASK_SENTINEL_DATE,
        );
        assert!(!now_unchecked);
        let tasks_final = resolve_shared_items(&social, me, SHARED_ITEM_TYPE_TASK, "2026-12-11");
        assert!(!tasks_final[0].my_completed);
        assert!(tasks_final[0].partner_completed);
    }

    #[test]
    fn shared_item_distribution_skip_status_and_score_work_consistently() {
        let me = "u-me";
        let partner = "u-partner";
        let mut social = SocialCacheState::default();
        social.shared_items.push(SharedItemRecord {
            id: "r1".to_string(),
            owner_id: me.to_string(),
            partner_id: partner.to_string(),
            friendship_id: String::new(),
            title: "Su iç".to_string(),
            item_type: "DAILY_ROUTINE".to_string(),
            is_archived: false,
            created_at: String::new(),
        });
        social.shared_items.push(SharedItemRecord {
            id: "t1".to_string(),
            owner_id: partner.to_string(),
            partner_id: me.to_string(),
            friendship_id: String::new(),
            title: "Fatura öde".to_string(),
            item_type: "task".to_string(),
            is_archived: false,
            created_at: String::new(),
        });

        // Partner skipped routine -> must NOT mark partner_completed as true
        set_local_shared_status(
            &mut social.shared_completions,
            "r1",
            partner,
            "2026-12-14",
            Some(SHARED_STATUS_SKIPPED),
            "2026-12-14",
        );
        // My routine done today -> adds DEFAULT_SHARED_ITEM_SCORE
        set_local_shared_status(
            &mut social.shared_completions,
            "r1",
            me,
            "2026-12-14",
            Some(SHARED_STATUS_DONE),
            "2026-12-14",
        );
        // My task skipped today -> adds 0
        set_local_shared_status(
            &mut social.shared_completions,
            "t1",
            me,
            SHARED_TASK_SENTINEL_DATE,
            Some(SHARED_STATUS_SKIPPED),
            "2026-12-14",
        );

        let routines = resolve_shared_items(&social, me, SHARED_ITEM_TYPE_ROUTINE, "2026-12-14");
        assert_eq!(routines.len(), 1);
        assert!(routines[0].my_completed);
        assert!(!routines[0].partner_completed);
        assert_eq!(routines[0].partner_status, SharedCompletionStatus::Skipped);

        let tasks = resolve_shared_items(&social, me, SHARED_ITEM_TYPE_TASK, "2026-12-14");
        assert_eq!(tasks.len(), 1);
        assert!(tasks[0].my_skipped);
        assert!(tasks[0].my_handled);
        assert!(!tasks[0].my_completed);
        assert_eq!(
            daily_score_for_shared_completions(&social, me, "2026-12-14"),
            DEFAULT_SHARED_ITEM_SCORE
        );
    }

    #[test]
    fn stale_stats_date_resets_points_and_off_day_while_preserving_target() {
        let profile = UserProfile {
            id: "u2".to_string(),
            display_name: "Ada".to_string(),
            friend_code: "AA1-BB2".to_string(),
            daily_points: 135,
            daily_target: 200,
            is_off_day: true,
            stats_date: "2026-12-13".to_string(),
            updated_at: String::new(),
            last_active_at: None,
            focus_ends_at: None,
            mascot_config: serde_json::json!({ "hat": "beanie" }),
        };
        let stale = effective_profile_stats_for_date(Some(&profile), "2026-12-14");
        assert_eq!(stale.daily_points, 0);
        assert_eq!(stale.daily_target, 200);
        assert!(!stale.is_off_day);
        assert!(!stale.is_current_day);

        let current = effective_profile_stats_for_date(Some(&profile), "2026-12-13");
        assert_eq!(current.daily_points, 135);
        assert_eq!(current.daily_target, 200);
        assert!(current.is_off_day);
        assert!(current.is_current_day);
    }

    #[test]
    fn update_local_shared_item_updates_title_and_type_in_place() {
        let mut social = SocialCacheState {
            shared_items: vec![SharedItemRecord {
                id: "item-1".to_string(),
                owner_id: "u1".to_string(),
                partner_id: "u2".to_string(),
                friendship_id: "f1".to_string(),
                title: "Eski gorev".to_string(),
                item_type: "task".to_string(),
                is_archived: false,
                created_at: "2026-12-17T08:00:00Z".to_string(),
            }],
            ..Default::default()
        };

        assert!(update_local_shared_item(
            &mut social,
            "item-1",
            "  Yeni ortak rutin  ",
            Some("ROUTINE"),
        ));
        assert_eq!(social.shared_items[0].title, "Yeni ortak rutin");
        assert_eq!(social.shared_items[0].item_type, "routine");
        assert!(!update_local_shared_item(
            &mut social,
            "missing",
            "x",
            None
        ));
    }

    #[test]
    fn resolve_kokina_mood_prioritizes_focus_and_night_inactivity() {
        let now_ms = parse_iso_timestamp_millis(Some("2026-12-17T23:30:00Z")).unwrap();

        // Off-day overrides active focus and night hours.
        assert_eq!(
            resolve_kokina_mood(
                23,
                100,
                100,
                true,
                true,
                Some("2026-12-17T20:00:00Z"),
                Some("2026-12-17T23:55:00Z"),
                now_ms
            ),
            KokinaMood::Sleepy
        );

        // Active focus wins over late night hours.
        assert_eq!(
            resolve_kokina_mood(
                23,
                10,
                100,
                false,
                false,
                Some("2026-12-17T20:00:00Z"),
                Some("2026-12-17T23:50:00Z"),
                now_ms
            ),
            KokinaMood::Focused
        );

        // At 23:00-04:59 with >= 2h inactivity -> Sleeping.
        assert_eq!(
            resolve_kokina_mood(
                23,
                100,
                100,
                false,
                false,
                Some("2026-12-17T21:30:00Z"),
                None,
                now_ms
            ),
            KokinaMood::Sleeping
        );

        // At 23:00-04:59 with recent activity (< 2h) -> NightTired.
        assert_eq!(
            resolve_kokina_mood(
                23,
                100,
                100,
                false,
                false,
                Some("2026-12-17T22:15:00Z"),
                None,
                now_ms
            ),
            KokinaMood::NightTired
        );

        // Daytime thresholds.
        assert_eq!(
            resolve_kokina_mood(14, 80, 100, false, false, None, None, now_ms),
            KokinaMood::Proud
        );
        assert_eq!(
            resolve_kokina_mood(14, 30, 100, false, false, None, None, now_ms),
            KokinaMood::Focused
        );
        assert_eq!(
            resolve_kokina_mood(8, 10, 100, false, false, None, None, now_ms),
            KokinaMood::MorningFresh
        );
        assert_eq!(
            resolve_kokina_mood(14, 10, 100, false, false, None, None, now_ms),
            KokinaMood::Calm
        );
    }
}
