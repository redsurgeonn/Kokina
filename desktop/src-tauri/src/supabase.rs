use crate::domain::now_millis;
use crate::models::SupabaseSyncEnvelope;
use reqwest::header::{ACCEPT, AUTHORIZATION, CONTENT_TYPE};
use serde_json::{json, Value};

pub struct SupabaseAuthSession {
    pub access_token: String,
    pub refresh_token: String,
    pub expires_at_millis: i64,
    pub user_id: String,
    pub email: String,
}

/// Kullanıcının girdiği Supabase URL'sinden `/rest/v1`, `/auth/v1` ve sondaki `/` karakterlerini temizler.
pub fn normalize_supabase_root_url(raw: &str) -> String {
    let mut cleaned = raw.trim().to_string();
    if cleaned.is_empty() {
        return String::new();
    }
    let lower_init = cleaned.to_lowercase();
    if !lower_init.starts_with("http://") && !lower_init.starts_with("https://") {
        cleaned = format!("https://{cleaned}");
    }
    cleaned = cleaned.trim_end_matches('/').to_string();

    let suffixes = ["/rest/v1", "/auth/v1", "/realtime/v1", "/storage/v1"];
    let mut changed = true;
    while changed {
        changed = false;
        let lower = cleaned.to_lowercase();
        for suffix in suffixes {
            if lower.ends_with(suffix) {
                let new_len = cleaned.len() - suffix.len();
                cleaned.truncate(new_len);
                cleaned = cleaned.trim_end_matches('/').to_string();
                changed = true;
                break;
            }
        }
    }
    cleaned
}

pub fn to_realtime_ws_url(raw_root: &str, publishable_key: &str) -> String {
    let root = normalize_supabase_root_url(raw_root);
    if root.is_empty() {
        return String::new();
    }
    let ws_root = if let Some(rest) = root.strip_prefix("https://") {
        format!("wss://{rest}")
    } else if let Some(rest) = root.strip_prefix("http://") {
        format!("ws://{rest}")
    } else {
        format!("wss://{root}")
    };
    let encoded_key: String = publishable_key
        .trim()
        .bytes()
        .map(|b| match b {
            b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'-' | b'_' | b'.' | b'~' => {
                (b as char).to_string()
            }
            _ => format!("%{b:02X}"),
        })
        .collect();
    format!("{ws_root}/realtime/v1/websocket?apikey={encoded_key}&vsn=1.0.0")
}

/// KRİTİK: `sb_publishable_...` anahtarı YALNIZCA `apikey` başlığında gönderilir.
/// `Authorization: Bearer` başlığına KESİNLİKLE yalnızca girişten dönen JWT `access_token` konur.
pub struct SupabaseRestClient {
    http: reqwest::Client,
}

impl SupabaseRestClient {
    pub fn new() -> Self {
        let http = reqwest::Client::builder()
            .timeout(std::time::Duration::from_secs(15))
            .build()
            .unwrap_or_else(|_| reqwest::Client::new());
        Self { http }
    }

    pub async fn sign_in_with_password(
        &self,
        raw_url: &str,
        publishable_key: &str,
        email: &str,
        password: &str,
    ) -> Result<SupabaseAuthSession, String> {
        let root = normalize_supabase_root_url(raw_url);
        if root.is_empty() {
            return Err("Supabase Project URL boş olamaz.".to_string());
        }
        let url = format!("{root}/auth/v1/token?grant_type=password");
        let resp = self
            .http
            .post(&url)
            .header("apikey", publishable_key.trim())
            .header(CONTENT_TYPE, "application/json")
            .json(&json!({
                "email": email.trim(),
                "password": password
            }))
            .send()
            .await
            .map_err(|e| format!("Bağlantı hatası: {e}"))?;

        let status = resp.status();
        let body = resp.text().await.unwrap_or_default();
        if !status.is_success() {
            return Err(extract_error(&body, &format!("Giriş başarısız (HTTP {status})")));
        }
        parse_auth_session(&body, email.trim())
    }

    pub async fn refresh_session(
        &self,
        raw_url: &str,
        publishable_key: &str,
        refresh_token: &str,
        fallback_email: &str,
    ) -> Result<SupabaseAuthSession, String> {
        let root = normalize_supabase_root_url(raw_url);
        let url = format!("{root}/auth/v1/token?grant_type=refresh_token");
        let resp = self
            .http
            .post(&url)
            .header("apikey", publishable_key.trim())
            .header(CONTENT_TYPE, "application/json")
            .json(&json!({ "refresh_token": refresh_token }))
            .send()
            .await
            .map_err(|e| format!("Bağlantı hatası: {e}"))?;

        let status = resp.status();
        let body = resp.text().await.unwrap_or_default();
        if !status.is_success() {
            return Err(extract_error(&body, &format!("Oturum yenilenemedi (HTTP {status})")));
        }
        parse_auth_session(&body, fallback_email)
    }

    pub async fn fetch_sync_row(
        &self,
        raw_url: &str,
        publishable_key: &str,
        access_token: &str,
        user_id: &str,
    ) -> Result<Option<SupabaseSyncEnvelope>, String> {
        let root = normalize_supabase_root_url(raw_url);
        let url = format!("{root}/rest/v1/kokina_sync?user_id=eq.{user_id}&select=*");
        let resp = self
            .http
            .get(&url)
            .header("apikey", publishable_key.trim())
            .header(AUTHORIZATION, format!("Bearer {access_token}"))
            .header(ACCEPT, "application/json")
            .send()
            .await
            .map_err(|e| format!("Sunucu erişim hatası: {e}"))?;

        let status = resp.status();
        let body = resp.text().await.unwrap_or_default();
        if !status.is_success() {
            return Err(extract_error(&body, &format!("Veri okunamadı (HTTP {status})")));
        }
        let rows: Vec<SupabaseSyncEnvelope> =
            serde_json::from_str(&body).map_err(|e| format!("JSON çözümlenemedi: {e}"))?;
        Ok(rows.into_iter().next())
    }

    pub async fn upsert_sync_row(
        &self,
        raw_url: &str,
        publishable_key: &str,
        access_token: &str,
        envelope: &SupabaseSyncEnvelope,
    ) -> Result<(), String> {
        let root = normalize_supabase_root_url(raw_url);
        let url = format!("{root}/rest/v1/kokina_sync");
        let resp = self
            .http
            .post(&url)
            .header("apikey", publishable_key.trim())
            .header(AUTHORIZATION, format!("Bearer {access_token}"))
            .header(CONTENT_TYPE, "application/json")
            .header("Prefer", "resolution=merge-duplicates,return=minimal")
            .json(envelope)
            .send()
            .await
            .map_err(|e| format!("Sunucuya yazılamadı: {e}"))?;

        let status = resp.status();
        if !status.is_success() {
            let body = resp.text().await.unwrap_or_default();
            return Err(extract_error(&body, &format!("Sunucuya yazılamadı (HTTP {status})")));
        }
        Ok(())
    }
}

fn parse_auth_session(body: &str, fallback_email: &str) -> Result<SupabaseAuthSession, String> {
    let root: Value = serde_json::from_str(body).map_err(|e| format!("JSON hatası: {e}"))?;
    let access_token = root
        .get("access_token")
        .and_then(|v| v.as_str())
        .unwrap_or_default()
        .to_string();
    let refresh_token = root
        .get("refresh_token")
        .and_then(|v| v.as_str())
        .unwrap_or_default()
        .to_string();
    let expires_in = root
        .get("expires_in")
        .and_then(|v| v.as_i64())
        .unwrap_or(3600);
    let user_id = root
        .get("user")
        .and_then(|u| u.get("id"))
        .and_then(|v| v.as_str())
        .unwrap_or_default()
        .to_string();
    let email = root
        .get("user")
        .and_then(|u| u.get("email"))
        .and_then(|v| v.as_str())
        .unwrap_or(fallback_email)
        .to_string();

    if access_token.is_empty() || user_id.is_empty() {
        return Err("Geçersiz Supabase oturum yanıtı.".to_string());
    }

    Ok(SupabaseAuthSession {
        access_token,
        refresh_token,
        expires_at_millis: now_millis() + expires_in * 1000,
        user_id,
        email,
    })
}

fn extract_error(body: &str, fallback: &str) -> String {
    if let Ok(v) = serde_json::from_str::<Value>(body) {
        for key in ["error_description", "msg", "message"] {
            if let Some(s) = v.get(key).and_then(|x| x.as_str()) {
                if !s.is_empty() {
                    return s.to_string();
                }
            }
        }
    }
    fallback.to_string()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn normalizer_cleans_rest_v1_and_trailing_slashes() {
        assert_eq!(
            normalize_supabase_root_url("https://proj.supabase.co/rest/v1/"),
            "https://proj.supabase.co"
        );
        assert_eq!(
            normalize_supabase_root_url("proj.supabase.co/rest/v1"),
            "https://proj.supabase.co"
        );
        assert_eq!(
            to_realtime_ws_url("https://proj.supabase.co/rest/v1/", "sb_publishable_abc"),
            "wss://proj.supabase.co/realtime/v1/websocket?apikey=sb_publishable_abc&vsn=1.0.0"
        );
    }
}
