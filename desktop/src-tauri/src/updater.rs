use crate::domain::now_millis;
use crate::models::UpdateCacheState;
use reqwest::header::{ACCEPT, ETAG, IF_NONE_MATCH, USER_AGENT};
use reqwest::StatusCode;
use serde_json::Value;
use std::cmp::Ordering;
use std::sync::OnceLock;

pub const LATEST_RELEASE_URL: &str = "https://github.com/redsurgeonn/Kokina/releases/latest";
pub const RELEASES_API_URL: &str =
    "https://api.github.com/repos/redsurgeonn/Kokina/releases?per_page=10";
pub const CURRENT_APP_VERSION: &str = env!("CARGO_PKG_VERSION");
pub const UPDATER_USER_AGENT: &str = concat!("Kokina-Desktop/", env!("CARGO_PKG_VERSION"));
const GITHUB_HOST: &str = "https://github.com";
const RELEASES_TAG_SEGMENT: &str = "/releases/tag/";
pub const THROTTLE_MS: i64 = 30 * 60 * 1000;

static UPDATE_HTTP_CLIENT: OnceLock<reqwest::Client> = OnceLock::new();

fn shared_update_client() -> &'static reqwest::Client {
    UPDATE_HTTP_CLIENT.get_or_init(|| {
        reqwest::Client::builder()
            .timeout(std::time::Duration::from_secs(10))
            .user_agent(UPDATER_USER_AGENT)
            .build()
            .unwrap_or_else(|_| reqwest::Client::new())
    })
}

pub fn parse_release_from_location(location: &str) -> Option<(String, String)> {
    let raw = location.trim();
    if raw.is_empty() {
        return None;
    }
    let without_query_or_frag = raw
        .split('?')
        .next()
        .unwrap_or("")
        .split('#')
        .next()
        .unwrap_or("")
        .trim_end_matches('/');

    let normalized_url = if without_query_or_frag.starts_with('/') {
        format!("{GITHUB_HOST}{without_query_or_frag}")
    } else {
        without_query_or_frag.to_string()
    };

    let marker_idx = normalized_url.find(RELEASES_TAG_SEGMENT)?;
    let tag = &normalized_url[marker_idx + RELEASES_TAG_SEGMENT.len()..];
    if tag.trim().is_empty() || tag.contains('/') {
        return None;
    }
    Some((tag.to_string(), normalized_url))
}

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

/// Önceki sürümlerden kalan önbellekteki sürüm etiketi mevcut veya daha eskiyse temizler.
pub fn sanitize_update_cache(cache: &mut UpdateCacheState, current_version: &str) {
    if !cache.latest_release_tag.is_empty()
        && !is_newer_version(&cache.latest_release_tag, current_version)
    {
        cache.latest_release_tag.clear();
        cache.latest_release_url.clear();
        cache.last_notified_release_tag.clear();
    }
}

pub struct UpdateCheckOutcome {
    pub updated_cache: UpdateCacheState,
    pub should_notify: bool,
    pub message: String,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ResolvedDesktopRelease {
    pub tag_name: String,
    pub release_url: String,
    pub exe_asset_name: String,
}

pub fn select_latest_windows_release(json_body: &str) -> Result<Option<ResolvedDesktopRelease>, String> {
    let releases: Vec<Value> = serde_json::from_str(json_body)
        .map_err(|e| format!("Sürüm listesi ayrıştırılamadı: {e}"))?;

    let mut best: Option<ResolvedDesktopRelease> = None;
    for release in releases {
        let Some(obj) = release.as_object() else {
            continue;
        };
        if obj.get("draft").and_then(|v| v.as_bool()).unwrap_or(false) {
            continue;
        }
        if obj.get("prerelease").and_then(|v| v.as_bool()).unwrap_or(false) {
            continue;
        }
        let tag_name = obj
            .get("tag_name")
            .and_then(|v| v.as_str())
            .map(str::trim)
            .unwrap_or_default();
        if tag_name.is_empty() {
            continue;
        }
        let Some(assets) = obj.get("assets").and_then(|v| v.as_array()) else {
            continue;
        };
        let exe_asset = assets.iter().find_map(|asset| {
            let name = asset.get("name").and_then(|v| v.as_str()).map(str::trim)?;
            if name.to_ascii_lowercase().ends_with(".exe") {
                Some(name.to_string())
            } else {
                None
            }
        });
        let Some(exe_asset_name) = exe_asset else {
            continue;
        };

        let release_url = obj
            .get("html_url")
            .and_then(|v| v.as_str())
            .map(str::trim)
            .filter(|s| !s.is_empty())
            .map(|s| s.to_string())
            .unwrap_or_else(|| format!("{GITHUB_HOST}/redsurgeonn/Kokina{RELEASES_TAG_SEGMENT}{tag_name}"));

        let candidate = ResolvedDesktopRelease {
            tag_name: tag_name.to_string(),
            release_url,
            exe_asset_name,
        };
        let replace = match &best {
            None => true,
            Some(current) => compare_versions(&candidate.tag_name, &current.tag_name) == Ordering::Greater,
        };
        if replace {
            best = Some(candidate);
        }
    }
    Ok(best)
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

    let client = shared_update_client();
    let mut req = client
        .get(RELEASES_API_URL)
        .header(USER_AGENT, UPDATER_USER_AGENT)
        .header(ACCEPT, "application/vnd.github+json");
    if !force && !cache.release_etag.trim().is_empty() {
        req = req.header(IF_NONE_MATCH, cache.release_etag.trim());
    }
    let resp = req
        .send()
        .await
        .map_err(|e| format!("Çevrimdışı veya sunucuya erişilemedi: {e}"))?;

    if resp.status() == StatusCode::NOT_MODIFIED {
        let newer = is_newer_version(&cache.latest_release_tag, CURRENT_APP_VERSION)
            && !cache.latest_release_url.is_empty();
        let mut updated_cache = cache.clone();
        updated_cache.last_update_check_millis = now;
        let msg = if newer {
            format!("Yeni sürüm hazır: {}", cache.latest_release_tag)
        } else {
            format!("Kokina güncel (v{CURRENT_APP_VERSION}).")
        };
        return Ok(UpdateCheckOutcome {
            updated_cache,
            should_notify: false,
            message: msg,
        });
    }

    if !resp.status().is_success() {
        let status = resp.status();
        eprintln!("[Kokina Updater] GitHub releases API failed: HTTP {status}");
        return Err(format!("Güncelleme kontrolü başarısız (HTTP {status})."));
    }

    let next_etag = resp
        .headers()
        .get(ETAG)
        .and_then(|v| v.to_str().ok())
        .map(|s| s.trim().to_string())
        .unwrap_or_default();
    let body = resp
        .text()
        .await
        .map_err(|e| format!("Sürüm yanıtı okunamadı: {e}"))?;

    let selected = select_latest_windows_release(&body)?;
    let (tag, url) = match selected {
        Some(rel) => (rel.tag_name, rel.release_url),
        None => (String::new(), String::new()),
    };

    let newer = !tag.is_empty() && is_newer_version(&tag, CURRENT_APP_VERSION) && !url.is_empty();
    let should_notify = newer && cache.last_notified_release_tag != tag;

    let updated_cache = UpdateCacheState {
        last_update_check_millis: now,
        latest_release_tag: if newer { tag.clone() } else { String::new() },
        latest_release_url: if newer { url } else { String::new() },
        last_notified_release_tag: if should_notify {
            tag.clone()
        } else {
            cache.last_notified_release_tag.clone()
        },
        release_etag: next_etag,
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
        assert_eq!(compare_versions("v1.2", "1.2.0"), Ordering::Equal);
        assert_eq!(compare_versions("v1.3", "1.3.0"), Ordering::Equal);
        assert!(is_newer_version("v1.4", "1.3.0"));
        assert!(!is_newer_version("1.5.3", "1.5.3"));
        assert!(!is_newer_version("v1.5.3", "1.5.3"));
        assert!(!is_newer_version("1.5.2", "1.5.3"));
        assert!(is_newer_version("1.6.0", "1.5.3"));
        assert!(is_newer_version("v1.6.0", "1.5.3"));
    }

    #[test]
    fn sanitize_update_cache_clears_stale_or_equal_entries() {
        let mut stale = UpdateCacheState {
            last_update_check_millis: 1000,
            latest_release_tag: "v1.5.2".to_string(),
            latest_release_url: "https://github.com/redsurgeonn/Kokina/releases/tag/v1.5.2".to_string(),
            last_notified_release_tag: "v1.5.2".to_string(),
            release_etag: String::new(),
        };
        sanitize_update_cache(&mut stale, "1.5.3");
        assert!(stale.latest_release_tag.is_empty());
        assert!(stale.latest_release_url.is_empty());
        assert!(stale.last_notified_release_tag.is_empty());

        let mut same = UpdateCacheState {
            last_update_check_millis: 1000,
            latest_release_tag: "v1.5.3".to_string(),
            latest_release_url: "https://github.com/redsurgeonn/Kokina/releases/tag/v1.5.3".to_string(),
            last_notified_release_tag: "v1.5.3".to_string(),
            release_etag: String::new(),
        };
        sanitize_update_cache(&mut same, "1.5.3");
        assert!(same.latest_release_tag.is_empty());
        assert!(same.latest_release_url.is_empty());

        let mut newer = UpdateCacheState {
            last_update_check_millis: 1000,
            latest_release_tag: "v1.6.0".to_string(),
            latest_release_url: "https://github.com/redsurgeonn/Kokina/releases/tag/v1.6.0".to_string(),
            last_notified_release_tag: String::new(),
            release_etag: String::new(),
        };
        sanitize_update_cache(&mut newer, "1.5.3");
        assert_eq!(newer.latest_release_tag, "v1.6.0");
        assert!(!newer.latest_release_url.is_empty());
    }

    #[test]
    fn release_url_points_to_kokina_repo() {
        assert_eq!(
            LATEST_RELEASE_URL,
            "https://github.com/redsurgeonn/Kokina/releases/latest"
        );
    }

    #[test]
    fn parse_release_from_location_handles_full_relative_and_invalid_urls() {
        assert_eq!(
            parse_release_from_location("https://github.com/redsurgeonn/Kokina/releases/tag/v1.2"),
            Some((
                "v1.2".to_string(),
                "https://github.com/redsurgeonn/Kokina/releases/tag/v1.2".to_string()
            ))
        );
        assert_eq!(
            parse_release_from_location("/redsurgeonn/Kokina/releases/tag/v1.2/?ref=1#top"),
            Some((
                "v1.2".to_string(),
                "https://github.com/redsurgeonn/Kokina/releases/tag/v1.2".to_string()
            ))
        );
        assert_eq!(parse_release_from_location(""), None);
        assert_eq!(
            parse_release_from_location("https://github.com/redsurgeonn/Kokina/releases"),
            None
        );
        assert_eq!(
            parse_release_from_location("https://github.com/redsurgeonn/Kokina/releases/tag/"),
            None
        );
        assert_eq!(
            parse_release_from_location("https://github.com/redsurgeonn/Kokina/releases/tag/v1.2/extra"),
            None
        );
    }

    #[test]
    fn select_latest_windows_release_skips_android_only_and_draft_releases() {
        let payload = r#"[
          {
            "tag_name": "v2.0.0",
            "draft": true,
            "prerelease": false,
            "html_url": "https://github.com/redsurgeonn/Kokina/releases/tag/v2.0.0",
            "assets": [{ "name": "Kokina-v2.0-windows-setup.exe" }]
          },
          {
            "tag_name": "v1.9.1",
            "draft": false,
            "prerelease": false,
            "html_url": "https://github.com/redsurgeonn/Kokina/releases/tag/v1.9.1",
            "assets": [{ "name": "app-release.apk" }]
          },
          {
            "tag_name": "v1.9.0",
            "draft": false,
            "prerelease": false,
            "html_url": "https://github.com/redsurgeonn/Kokina/releases/tag/v1.9.0",
            "assets": [
              { "name": "app-release.apk" },
              { "name": "Kokina-v1.9-windows-setup.EXE" }
            ]
          },
          {
            "tag_name": "v1.8.0",
            "draft": false,
            "prerelease": false,
            "html_url": "https://github.com/redsurgeonn/Kokina/releases/tag/v1.8.0",
            "assets": [{ "name": "Kokina-v1.8-windows-setup.exe" }]
          }
        ]"#;

        let selected = select_latest_windows_release(payload)
            .expect("valid json")
            .expect("matching windows release");
        assert_eq!(selected.tag_name, "v1.9.0");
        assert_eq!(
            selected.release_url,
            "https://github.com/redsurgeonn/Kokina/releases/tag/v1.9.0"
        );
        assert_eq!(selected.exe_asset_name, "Kokina-v1.9-windows-setup.EXE");
    }

    #[test]
    fn select_latest_windows_release_returns_none_when_only_apk_exists() {
        let payload = r#"[
          {
            "tag_name": "v1.8.2",
            "draft": false,
            "prerelease": false,
            "html_url": "https://github.com/redsurgeonn/Kokina/releases/tag/v1.8.2",
            "assets": [{ "name": "app-release.apk" }]
          }
        ]"#;
        assert_eq!(select_latest_windows_release(payload).unwrap(), None);
    }
}
