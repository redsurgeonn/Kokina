use crate::domain::now_millis;
use crate::models::UpdateCacheState;
use reqwest::header::{ACCEPT, ETAG, IF_NONE_MATCH, USER_AGENT};
use serde_json::Value;
use std::cmp::Ordering;

pub const LATEST_RELEASE_URL: &str = "https://api.github.com/repos/redsurgeonn/Doable/releases/latest";
pub const CURRENT_APP_VERSION: &str = "1.0.0";
pub const THROTTLE_MS: i64 = 30 * 60 * 1000;

pub fn parse_version_parts(raw: &str) -> Vec<u32> {
    let cleaned = raw
        .trim()
        .trim_start_matches('v')
        .trim_start_matches('V')
        .split('-')
        .next()
        .unwrap_or("")
        .split('+')
        .next()
        .unwrap_or("")
        .trim();

    if cleaned.is_empty() {
        return vec![0];
    }

    cleaned
        .split('.')
        .map(|part| {
            let digits: String = part.chars().filter(|c| c.is_ascii_digit()).collect();
            digits.parse::<u32>().unwrap_or(0)
        })
        .collect()
}

pub fn compare_versions(a: &str, b: &str) -> Ordering {
    let pa = parse_version_parts(a);
    let pb = parse_version_parts(b);
    let max_len = pa.len().max(pb.len());
    for i in 0..max_len {
        let va = *pa.get(i).unwrap_or(&0);
        let vb = *pb.get(i).unwrap_or(&0);
        if va != vb {
            return va.cmp(&vb);
        }
    }
    Ordering::Equal
}

pub fn is_newer_version(candidate_tag: &str, current_version: &str) -> bool {
    if candidate_tag.trim().is_empty() {
        return false;
    }
    compare_versions(candidate_tag, current_version) == Ordering::Greater
}

pub struct UpdateCheckOutcome {
    pub updated_cache: UpdateCacheState,
    pub should_notify: bool,
    pub message: String,
}

pub async fn check_github_release(
    cache: &UpdateCacheState,
    force: bool,
) -> Result<UpdateCheckOutcome, String> {
    let now = now_millis();
    if !force && cache.last_update_check_millis > 0 && (now - cache.last_update_check_millis) < THROTTLE_MS {
        let msg = if is_newer_version(&cache.latest_release_tag, CURRENT_APP_VERSION) {
            format!("Yeni sürüm hazır: {}", cache.latest_release_tag)
        } else {
            format!("Kokina güncel (v{CURRENT_APP_VERSION}).")
        };
        return Ok(UpdateCheckOutcome {
            updated_cache: cache.clone(),
            should_notify: false,
            message: msg,
        });
    }

    let client = reqwest::Client::builder()
        .timeout(std::time::Duration::from_secs(10))
        .user_agent("Kokina-Desktop/1.0")
        .build()
        .unwrap_or_else(|_| reqwest::Client::new());

    let mut req = client
        .get(LATEST_RELEASE_URL)
        .header(USER_AGENT, "Kokina-Desktop/1.0")
        .header(ACCEPT, "application/vnd.github+json")
        .header("X-GitHub-Api-Version", "2022-11-28");

    if !cache.release_etag.trim().is_empty() {
        req = req.header(IF_NONE_MATCH, cache.release_etag.trim());
    }

    let resp = req.send().await.map_err(|e| format!("Ağ hatası: {e}"))?;

    if resp.status().as_u16() == 304 {
        let mut updated = cache.clone();
        updated.last_update_check_millis = now;
        let msg = if is_newer_version(&updated.latest_release_tag, CURRENT_APP_VERSION) {
            format!("Yeni sürüm hazır: {}", updated.latest_release_tag)
        } else {
            format!("Kokina güncel (v{CURRENT_APP_VERSION}).")
        };
        return Ok(UpdateCheckOutcome {
            updated_cache: updated,
            should_notify: false,
            message: msg,
        });
    }

    if resp.status().as_u16() == 403 {
        let rate_limited = is_rate_limit_exhausted(
            resp.headers()
                .get("x-ratelimit-remaining")
                .and_then(|v| v.to_str().ok()),
        );
        let status = resp.status();
        let body = resp.text().await.unwrap_or_default();
        if rate_limited {
            eprintln!("[Kokina Updater] GitHub rate limit reached (403): {body}");
            return Err(
                "GitHub saatlik kontrol sınırına ulaşıldı, biraz sonra tekrar dene".to_string(),
            );
        }
        eprintln!("[Kokina Updater] GitHub API {status}: {body}");
        return Err(format!("Güncelleme kontrolü başarısız (HTTP {status})."));
    }

    if !resp.status().is_success() {
        let status = resp.status();
        let body = resp.text().await.unwrap_or_default();
        eprintln!("[Kokina Updater] GitHub API {status}: {body}");
        return Err(format!("Güncelleme kontrolü başarısız (HTTP {status})."));
    }

    let new_etag = resp
        .headers()
        .get(ETAG)
        .and_then(|v| v.to_str().ok())
        .map(|s| s.to_string())
        .unwrap_or_else(|| cache.release_etag.clone());

    let root: Value = resp.json().await.map_err(|e| format!("JSON hatası: {e}"))?;
    let tag = root
        .get("tag_name")
        .and_then(|v| v.as_str())
        .unwrap_or_default()
        .trim()
        .to_string();
    let url = root
        .get("html_url")
        .and_then(|v| v.as_str())
        .unwrap_or_default()
        .trim()
        .to_string();

    let newer = is_newer_version(&tag, CURRENT_APP_VERSION) && !url.is_empty();
    let should_notify = newer && cache.last_notified_release_tag != tag;

    let updated_cache = UpdateCacheState {
        last_update_check_millis: now,
        latest_release_tag: tag.clone(),
        latest_release_url: url,
        last_notified_release_tag: if should_notify {
            tag.clone()
        } else {
            cache.last_notified_release_tag.clone()
        },
        release_etag: new_etag,
    };

    let message = if newer {
        format!("Yeni sürüm hazır: {tag}")
    } else {
        format!("Kokina güncel (v{CURRENT_APP_VERSION}).")
    };

    Ok(UpdateCheckOutcome {
        updated_cache,
        should_notify,
        message,
    })
}

fn is_rate_limit_exhausted(remaining_header: Option<&str>) -> bool {
    remaining_header
        .map(|v| v.trim() == "0")
        .unwrap_or(false)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn semantic_version_comparison_works() {
        assert!(is_newer_version("v0.10", "0.9"));
        assert!(is_newer_version("v0.9.1", "0.9"));
        assert!(!is_newer_version("v0.9", "0.9"));
        assert!(!is_newer_version("v0.8.9", "0.9"));
        assert_eq!(compare_versions("v0.9.0", "0.9"), Ordering::Equal);
    }

    #[test]
    fn rate_limit_header_detection_works() {
        assert!(is_rate_limit_exhausted(Some("0")));
        assert!(is_rate_limit_exhausted(Some(" 0 ")));
        assert!(!is_rate_limit_exhausted(Some("59")));
        assert!(!is_rate_limit_exhausted(None));
    }
}
