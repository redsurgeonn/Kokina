use crate::models::{
    DesktopLocalState, HabitGraduationStatus, HabitTrackingMode, KokinaSyncPayload, LogStatus,
    PendingEvaluationItem, TaskDto, TaskLogDto, TaskType,
};
use chrono::{Local, NaiveDate};
use std::collections::{HashMap, HashSet};

pub fn today_date_key() -> String {
    Local::now().format("%Y-%m-%d").to_string()
}

pub fn now_millis() -> i64 {
    chrono::Utc::now().timestamp_millis()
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
}
