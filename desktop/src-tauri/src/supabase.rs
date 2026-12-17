use crate::domain::{
    format_friend_code, normalize_friend_code, normalize_shared_item_type, now_millis,
    SHARED_STATUS_DONE, SHARED_TASK_SENTINEL_DATE,
};
use crate::models::{
    FriendshipRecord, SharedCompletionRecord, SharedItemRecord, SupabaseSyncEnvelope, UserProfile,
};
use chrono::{DateTime, Local};
use reqwest::header::{ACCEPT, AUTHORIZATION, CONTENT_TYPE};
use serde_json::{json, Value};
use std::sync::Mutex;

pub struct SupabaseAuthSession {
    pub access_token: String,
    pub refresh_token: String,
    pub expires_at_millis: i64,
    pub user_id: String,
    pub email: String,
}

pub enum SignUpOutcome {
    Authenticated(SupabaseAuthSession),
    OtpPending(String),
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
    completion_item_col: Mutex<String>,
}

impl SupabaseRestClient {
    pub fn new() -> Self {
        let http = reqwest::Client::builder()
            .timeout(std::time::Duration::from_secs(15))
            .build()
            .unwrap_or_else(|_| reqwest::Client::new());
        Self {
            http,
            completion_item_col: Mutex::new("item_id".to_string()),
        }
    }

    pub async fn sign_up_with_email(
        &self,
        raw_url: &str,
        publishable_key: &str,
        display_name: &str,
        email: &str,
        password: &str,
    ) -> Result<SignUpOutcome, String> {
        let root = normalize_supabase_root_url(raw_url);
        if root.is_empty() {
            return Err("Supabase Project URL boş olamaz.".to_string());
        }
        let url = format!("{root}/auth/v1/signup");
        let resp = self
            .http
            .post(&url)
            .header("apikey", publishable_key.trim())
            .header(CONTENT_TYPE, "application/json")
            .json(&json!({
                "email": email.trim(),
                "password": password,
                "data": { "display_name": display_name.trim() }
            }))
            .send()
            .await
            .map_err(|e| format!("Bağlantı hatası: {e}"))?;

        let status = resp.status();
        let body = resp.text().await.unwrap_or_default();
        if !status.is_success() {
            return Err(extract_error(&body, &format!("Kayıt başarısız (HTTP {status})")));
        }
        parse_sign_up_response(&body, email.trim())
    }

    pub async fn verify_sign_up_otp(
        &self,
        raw_url: &str,
        publishable_key: &str,
        email: &str,
        token: &str,
    ) -> Result<SupabaseAuthSession, String> {
        let root = normalize_supabase_root_url(raw_url);
        let clean: String = token.chars().filter(|c| c.is_ascii_digit()).collect();
        if clean.len() != 6 {
            return Err("6 haneli doğrulama kodunu eksiksiz gir.".to_string());
        }
        let url = format!("{root}/auth/v1/verify");
        let resp = self
            .http
            .post(&url)
            .header("apikey", publishable_key.trim())
            .header(CONTENT_TYPE, "application/json")
            .json(&json!({
                "email": email.trim(),
                "token": clean,
                "type": "signup"
            }))
            .send()
            .await
            .map_err(|e| format!("Bağlantı hatası: {e}"))?;

        let status = resp.status();
        let body = resp.text().await.unwrap_or_default();
        if !status.is_success() {
            return Err(extract_error(&body, &format!("Doğrulama başarısız (HTTP {status})")));
        }
        parse_auth_session(&body, email.trim())
    }

    pub async fn resend_sign_up_otp(
        &self,
        raw_url: &str,
        publishable_key: &str,
        email: &str,
    ) -> Result<(), String> {
        let root = normalize_supabase_root_url(raw_url);
        let url = format!("{root}/auth/v1/resend");
        let resp = self
            .http
            .post(&url)
            .header("apikey", publishable_key.trim())
            .header(CONTENT_TYPE, "application/json")
            .json(&json!({
                "type": "signup",
                "email": email.trim()
            }))
            .send()
            .await
            .map_err(|e| format!("Bağlantı hatası: {e}"))?;

        let status = resp.status();
        if !status.is_success() {
            let body = resp.text().await.unwrap_or_default();
            return Err(extract_error(&body, &format!("Kod gönderilemedi (HTTP {status})")));
        }
        Ok(())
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

    pub async fn request_password_recovery(
        &self,
        raw_url: &str,
        publishable_key: &str,
        email: &str,
    ) -> Result<(), String> {
        let root = normalize_supabase_root_url(raw_url);
        if root.is_empty() {
            return Err("Supabase Project URL boş olamaz.".to_string());
        }
        let url = format!("{root}/auth/v1/recover");
        let resp = self
            .http
            .post(&url)
            .header("apikey", publishable_key.trim())
            .header(CONTENT_TYPE, "application/json")
            .json(&json!({
                "email": email.trim(),
            }))
            .send()
            .await
            .map_err(|e| format!("Kurtarma kodu gönderilemedi: {e}"))?;

        let status = resp.status();
        if !status.is_success() {
            let body = resp.text().await.unwrap_or_default();
            return Err(extract_error(
                &body,
                &format!("Kurtarma kodu gönderilemedi (HTTP {status})"),
            ));
        }
        Ok(())
    }

    pub async fn verify_recovery_otp(
        &self,
        raw_url: &str,
        publishable_key: &str,
        email: &str,
        token: &str,
    ) -> Result<SupabaseAuthSession, String> {
        let root = normalize_supabase_root_url(raw_url);
        if root.is_empty() {
            return Err("Supabase Project URL boş olamaz.".to_string());
        }
        let url = format!("{root}/auth/v1/verify");
        let resp = self
            .http
            .post(&url)
            .header("apikey", publishable_key.trim())
            .header(CONTENT_TYPE, "application/json")
            .json(&json!({
                "email": email.trim(),
                "token": token.trim(),
                "type": "recovery"
            }))
            .send()
            .await
            .map_err(|e| format!("Bağlantı hatası: {e}"))?;

        let status = resp.status();
        let body = resp.text().await.unwrap_or_default();
        if !status.is_success() {
            return Err(extract_error(&body, &format!("Kod doğrulanamadı (HTTP {status})")));
        }
        parse_auth_session(&body, email.trim())
    }

    pub async fn update_user_password(
        &self,
        raw_url: &str,
        publishable_key: &str,
        access_token: &str,
        new_password: &str,
    ) -> Result<(), String> {
        let root = normalize_supabase_root_url(raw_url);
        let url = format!("{root}/auth/v1/user");
        let resp = self
            .http
            .put(&url)
            .header("apikey", publishable_key.trim())
            .header(AUTHORIZATION, format!("Bearer {access_token}"))
            .header(CONTENT_TYPE, "application/json")
            .json(&json!({
                "password": new_password
            }))
            .send()
            .await
            .map_err(|e| format!("Şifre güncellenemedi: {e}"))?;

        let status = resp.status();
        if !status.is_success() {
            let body = resp.text().await.unwrap_or_default();
            return Err(extract_error(&body, &format!("Şifre güncellenemedi (HTTP {status})")));
        }
        Ok(())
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

    pub async fn fetch_own_profile(
        &self,
        raw_url: &str,
        publishable_key: &str,
        access_token: &str,
        user_id: &str,
    ) -> Result<Option<UserProfile>, String> {
        let root = normalize_supabase_root_url(raw_url);
        let url = format!("{root}/rest/v1/profiles?id=eq.{user_id}&select=*");
        let body = self.get_rest(&url, publishable_key, access_token).await?;
        Ok(parse_profiles_list(&body).into_iter().next())
    }

    pub async fn update_own_profile_stats(
        &self,
        raw_url: &str,
        publishable_key: &str,
        access_token: &str,
        user_id: &str,
        daily_points: i32,
        daily_target: i32,
        is_off_day: bool,
        stats_date: &str,
        updated_at_iso: &str,
        last_active_at_iso: Option<&str>,
    ) -> Result<(), String> {
        let root = normalize_supabase_root_url(raw_url);
        let url = format!("{root}/rest/v1/profiles?id=eq.{user_id}");
        let mut base = serde_json::Map::new();
        base.insert("daily_points".to_string(), json!(daily_points.max(0)));
        base.insert("daily_target".to_string(), json!(daily_target.max(1)));
        base.insert("is_off_day".to_string(), json!(is_off_day));
        base.insert("stats_date".to_string(), json!(stats_date));
        base.insert("updated_at".to_string(), json!(updated_at_iso));

        let mut payloads = Vec::with_capacity(2);
        if let Some(active_iso) = last_active_at_iso {
            let mut with_active = base.clone();
            with_active.insert("last_active_at".to_string(), json!(active_iso));
            payloads.push(Value::Object(with_active));
        }
        payloads.push(Value::Object(base));

        let mut last_err = "Profil istatistikleri güncellenemedi.".to_string();
        for payload in payloads {
            let resp = self
                .http
                .patch(&url)
                .header("apikey", publishable_key.trim())
                .header(AUTHORIZATION, format!("Bearer {access_token}"))
                .header(CONTENT_TYPE, "application/json")
                .header("Prefer", "return=minimal")
                .json(&payload)
                .send()
                .await
                .map_err(|e| format!("Profil istatistikleri güncellenemedi: {e}"))?;

            let status = resp.status();
            if status.is_success() {
                return Ok(());
            }
            let body = resp.text().await.unwrap_or_default();
            last_err = extract_error(
                &body,
                &format!("Profil istatistikleri güncellenemedi (HTTP {status})"),
            );
            if !body.contains("PGRST204") && !body.contains("42703") {
                return Err(last_err);
            }
        }
        Err(last_err)
    }

    pub async fn update_own_profile_presence(
        &self,
        raw_url: &str,
        publishable_key: &str,
        access_token: &str,
        user_id: &str,
        last_active_at_iso: Option<&str>,
        focus_ends_at_iso: Option<Option<&str>>,
    ) -> Result<(), String> {
        let mut patch = serde_json::Map::new();
        if let Some(ts) = last_active_at_iso {
            patch.insert("last_active_at".to_string(), json!(ts));
        }
        if let Some(opt_focus) = focus_ends_at_iso {
            patch.insert(
                "focus_ends_at".to_string(),
                match opt_focus {
                    Some(ts) => json!(ts),
                    None => Value::Null,
                },
            );
        }
        if patch.is_empty() {
            return Ok(());
        }

        let root = normalize_supabase_root_url(raw_url);
        let url = format!("{root}/rest/v1/profiles?id=eq.{user_id}");
        let resp = self
            .http
            .patch(&url)
            .header("apikey", publishable_key.trim())
            .header(AUTHORIZATION, format!("Bearer {access_token}"))
            .header(CONTENT_TYPE, "application/json")
            .header("Prefer", "return=minimal")
            .json(&Value::Object(patch))
            .send()
            .await
            .map_err(|e| format!("Durum güncellenemedi: {e}"))?;

        let status = resp.status();
        if !status.is_success() {
            let body = resp.text().await.unwrap_or_default();
            return Err(extract_error(&body, &format!("Durum güncellenemedi (HTTP {status})")));
        }
        Ok(())
    }

    pub async fn fetch_profiles_by_ids(
        &self,
        raw_url: &str,
        publishable_key: &str,
        access_token: &str,
        ids: &[String],
    ) -> Result<Vec<UserProfile>, String> {
        let cleaned: Vec<&str> = ids
            .iter()
            .map(|s| s.trim())
            .filter(|s| !s.is_empty())
            .collect();
        if cleaned.is_empty() {
            return Ok(Vec::new());
        }
        let root = normalize_supabase_root_url(raw_url);
        let url = format!("{root}/rest/v1/profiles?id=in.({})&select=*", cleaned.join(","));
        let body = self.get_rest(&url, publishable_key, access_token).await?;
        Ok(parse_profiles_list(&body))
    }

    pub async fn lookup_profile_by_code(
        &self,
        raw_url: &str,
        publishable_key: &str,
        access_token: &str,
        raw_code: &str,
    ) -> Result<Option<UserProfile>, String> {
        let root = normalize_supabase_root_url(raw_url);
        let compact = normalize_friend_code(raw_code);
        if compact.len() != 6 {
            return Err("6 haneli geçerli bir Kokina Kodu gir.".to_string());
        }
        let formatted = format_friend_code(&compact);
        let url = format!("{root}/rest/v1/rpc/lookup_profile_by_code");

        let mut last_err = None;
        for param in ["code", "p_code", "friend_code"] {
            let mut param_matched = false;
            for candidate in [&formatted, &compact] {
                let mut payload = serde_json::Map::new();
                payload.insert(param.to_string(), Value::String(candidate.clone()));
                let resp = self
                    .http
                    .post(&url)
                    .header("apikey", publishable_key.trim())
                    .header(AUTHORIZATION, format!("Bearer {access_token}"))
                    .header(CONTENT_TYPE, "application/json")
                    .header(ACCEPT, "application/json")
                    .json(&Value::Object(payload))
                    .send()
                    .await
                    .map_err(|e| format!("Kod sorgulanamadı: {e}"))?;

                let status = resp.status();
                let body = resp.text().await.unwrap_or_default();
                if status.is_success() {
                    param_matched = true;
                    if let Some(found) = parse_profiles_list(&body).into_iter().next() {
                        return Ok(Some(found));
                    }
                } else if body.contains("PGRST202") {
                    last_err = Some(extract_error(&body, &format!("Kod sorgulanamadı (HTTP {status})")));
                    break;
                } else {
                    return Err(extract_error(&body, &format!("Kod sorgulanamadı (HTTP {status})")));
                }
            }
            if param_matched {
                return Ok(None);
            }
        }
        if let Some(err) = last_err {
            return Err(err);
        }
        Ok(None)
    }

    pub async fn fetch_friendships(
        &self,
        raw_url: &str,
        publishable_key: &str,
        access_token: &str,
    ) -> Result<Vec<FriendshipRecord>, String> {
        let root = normalize_supabase_root_url(raw_url);
        let url = format!("{root}/rest/v1/friendships?select=*&order=created_at.desc");
        let body = self.get_rest(&url, publishable_key, access_token).await?;
        Ok(parse_friendships_list(&body))
    }

    pub async fn send_friend_request(
        &self,
        raw_url: &str,
        publishable_key: &str,
        access_token: &str,
        my_user_id: &str,
        target_user_id: &str,
    ) -> Result<(), String> {
        let root = normalize_supabase_root_url(raw_url);
        let url = format!("{root}/rest/v1/friendships");
        let resp = self
            .http
            .post(&url)
            .header("apikey", publishable_key.trim())
            .header(AUTHORIZATION, format!("Bearer {access_token}"))
            .header(CONTENT_TYPE, "application/json")
            .header("Prefer", "return=minimal")
            .json(&json!({
                "requester_id": my_user_id,
                "addressee_id": target_user_id,
                "status": "pending"
            }))
            .send()
            .await
            .map_err(|e| format!("İstek gönderilemedi: {e}"))?;

        let status = resp.status();
        if !status.is_success() {
            let body = resp.text().await.unwrap_or_default();
            if status.as_u16() == 409 || body.contains("23505") {
                return Err("Bu kişiyle zaten bekleyen veya aktif bir arkadaşlık var.".to_string());
            }
            return Err(extract_error(&body, &format!("İstek gönderilemedi (HTTP {status})")));
        }
        Ok(())
    }

    pub async fn accept_friend_request(
        &self,
        raw_url: &str,
        publishable_key: &str,
        access_token: &str,
        friendship_id: &str,
    ) -> Result<(), String> {
        let root = normalize_supabase_root_url(raw_url);
        let url = format!("{root}/rest/v1/friendships?id=eq.{friendship_id}");
        let resp = self
            .http
            .patch(&url)
            .header("apikey", publishable_key.trim())
            .header(AUTHORIZATION, format!("Bearer {access_token}"))
            .header(CONTENT_TYPE, "application/json")
            .header("Prefer", "return=minimal")
            .json(&json!({ "status": "accepted" }))
            .send()
            .await
            .map_err(|e| format!("İstek kabul edilemedi: {e}"))?;

        let status = resp.status();
        if !status.is_success() {
            let body = resp.text().await.unwrap_or_default();
            return Err(extract_error(&body, &format!("İstek kabul edilemedi (HTTP {status})")));
        }
        Ok(())
    }

    pub async fn delete_friendship(
        &self,
        raw_url: &str,
        publishable_key: &str,
        access_token: &str,
        friendship_id: &str,
    ) -> Result<(), String> {
        let root = normalize_supabase_root_url(raw_url);
        let url = format!("{root}/rest/v1/friendships?id=eq.{friendship_id}");
        let resp = self
            .http
            .delete(&url)
            .header("apikey", publishable_key.trim())
            .header(AUTHORIZATION, format!("Bearer {access_token}"))
            .send()
            .await
            .map_err(|e| format!("İşlem tamamlanamadı: {e}"))?;

        let status = resp.status();
        if !status.is_success() {
            let body = resp.text().await.unwrap_or_default();
            return Err(extract_error(&body, &format!("İşlem tamamlanamadı (HTTP {status})")));
        }
        Ok(())
    }

    pub async fn fetch_shared_items(
        &self,
        raw_url: &str,
        publishable_key: &str,
        access_token: &str,
    ) -> Result<Vec<SharedItemRecord>, String> {
        let root = normalize_supabase_root_url(raw_url);
        let url = format!("{root}/rest/v1/shared_items?select=*&order=created_at.desc");
        let body = self.get_rest(&url, publishable_key, access_token).await?;
        Ok(parse_shared_items_list(&body))
    }

    pub async fn create_shared_item(
        &self,
        raw_url: &str,
        publishable_key: &str,
        access_token: &str,
        owner_id: &str,
        partner_id: &str,
        friendship_id: &str,
        title: &str,
        item_type: &str,
    ) -> Result<(), String> {
        let root = normalize_supabase_root_url(raw_url);
        let url = format!("{root}/rest/v1/shared_items");
        let mut payloads = vec![
            json!({
                "owner_id": owner_id,
                "partner_id": partner_id,
                "title": title.trim(),
                "item_type": item_type
            }),
            json!({
                "creator_id": owner_id,
                "partner_id": partner_id,
                "title": title.trim(),
                "item_type": item_type
            }),
        ];
        if !friendship_id.is_empty() {
            payloads.push(json!({
                "friendship_id": friendship_id,
                "created_by": owner_id,
                "title": title.trim(),
                "item_type": item_type
            }));
            payloads.push(json!({
                "friendship_id": friendship_id,
                "owner_id": owner_id,
                "title": title.trim(),
                "item_type": item_type
            }));
        }

        let mut last_err = "Ortak görev oluşturulamadı.".to_string();
        for payload in payloads {
            let resp = self
                .http
                .post(&url)
                .header("apikey", publishable_key.trim())
                .header(AUTHORIZATION, format!("Bearer {access_token}"))
                .header(CONTENT_TYPE, "application/json")
                .header("Prefer", "return=minimal")
                .json(&payload)
                .send()
                .await
                .map_err(|e| format!("Ortak görev oluşturulamadı: {e}"))?;

            let status = resp.status();
            if status.is_success() {
                return Ok(());
            }
            let body = resp.text().await.unwrap_or_default();
            last_err = extract_error(&body, &format!("Ortak görev oluşturulamadı (HTTP {status})"));
            if !body.contains("PGRST204") && !body.contains("42703") {
                return Err(last_err);
            }
        }
        Err(last_err)
    }

    pub async fn update_shared_item(
        &self,
        raw_url: &str,
        publishable_key: &str,
        access_token: &str,
        item_id: &str,
        title: &str,
        item_type: Option<&str>,
    ) -> Result<(), String> {
        let trimmed_title = title.trim();
        if trimmed_title.is_empty() {
            return Err("Başlık boş olamaz.".to_string());
        }
        let normalized_type = item_type
            .map(|t| t.trim().to_ascii_lowercase())
            .filter(|t| t == "task" || t == "routine");

        let mut payloads = Vec::new();
        if let Some(ref ty) = normalized_type {
            payloads.push(json!({
                "title": trimmed_title,
                "item_type": ty,
            }));
            payloads.push(json!({
                "title": trimmed_title,
                "type": ty,
            }));
        }
        payloads.push(json!({
            "title": trimmed_title,
        }));

        let root = normalize_supabase_root_url(raw_url);
        let url = format!("{root}/rest/v1/shared_items?id=eq.{item_id}");
        let mut last_err = "Ortak öğe güncellenemedi.".to_string();
        for payload in payloads {
            let resp = self
                .http
                .patch(&url)
                .header("apikey", publishable_key.trim())
                .header(AUTHORIZATION, format!("Bearer {access_token}"))
                .header(CONTENT_TYPE, "application/json")
                .header("Prefer", "return=minimal")
                .json(&payload)
                .send()
                .await
                .map_err(|e| format!("Ortak öğe güncellenemedi: {e}"))?;

            let status = resp.status();
            if status.is_success() {
                return Ok(());
            }
            let body = resp.text().await.unwrap_or_default();
            last_err = extract_error(&body, &format!("Ortak öğe güncellenemedi (HTTP {status})"));
            if !body.contains("PGRST204") && !body.contains("42703") {
                return Err(last_err);
            }
        }
        Err(last_err)
    }

    pub async fn delete_shared_item(
        &self,
        raw_url: &str,
        publishable_key: &str,
        access_token: &str,
        item_id: &str,
    ) -> Result<(), String> {
        let root = normalize_supabase_root_url(raw_url);
        let url = format!("{root}/rest/v1/shared_items?id=eq.{item_id}");
        let resp = self
            .http
            .delete(&url)
            .header("apikey", publishable_key.trim())
            .header(AUTHORIZATION, format!("Bearer {access_token}"))
            .send()
            .await
            .map_err(|e| format!("Ortak öğe silinemedi: {e}"))?;

        let status = resp.status();
        if !status.is_success() {
            let body = resp.text().await.unwrap_or_default();
            return Err(extract_error(&body, &format!("Ortak öğe silinemedi (HTTP {status})")));
        }
        Ok(())
    }

    pub async fn fetch_shared_completions(
        &self,
        raw_url: &str,
        publishable_key: &str,
        access_token: &str,
    ) -> Result<Vec<SharedCompletionRecord>, String> {
        let root = normalize_supabase_root_url(raw_url);
        let url = format!("{root}/rest/v1/shared_completions?select=*");
        let body = self.get_rest(&url, publishable_key, access_token).await?;
        if body.contains("\"shared_item_id\"") {
            if let Ok(mut col) = self.completion_item_col.lock() {
                *col = "shared_item_id".to_string();
            }
        } else if body.contains("\"item_id\"") {
            if let Ok(mut col) = self.completion_item_col.lock() {
                *col = "item_id".to_string();
            }
        }
        Ok(parse_shared_completions_list(&body))
    }

    pub async fn upsert_shared_completion(
        &self,
        raw_url: &str,
        publishable_key: &str,
        access_token: &str,
        item_id: &str,
        user_id: &str,
        completion_date: &str,
        status_val: &str,
    ) -> Result<(), String> {
        let root = normalize_supabase_root_url(raw_url);
        let primary = self
            .completion_item_col
            .lock()
            .map(|c| c.clone())
            .unwrap_or_else(|_| "item_id".to_string());
        let fallback = if primary == "item_id" {
            "shared_item_id".to_string()
        } else {
            "item_id".to_string()
        };

        let mut last_err = "Ortak tik kaydedilemedi.".to_string();
        for col in [primary, fallback] {
            let mut obj = serde_json::Map::new();
            obj.insert(col.clone(), Value::String(item_id.to_string()));
            obj.insert("user_id".to_string(), Value::String(user_id.to_string()));
            obj.insert("completion_date".to_string(), Value::String(completion_date.to_string()));
            obj.insert("status".to_string(), Value::String(status_val.to_string()));

            let upsert_url = format!("{root}/rest/v1/shared_completions?on_conflict={col},user_id,completion_date");
            let resp = self
                .http
                .post(&upsert_url)
                .header("apikey", publishable_key.trim())
                .header(AUTHORIZATION, format!("Bearer {access_token}"))
                .header(CONTENT_TYPE, "application/json")
                .header("Prefer", "resolution=merge-duplicates,return=minimal")
                .json(&Value::Object(obj.clone()))
                .send()
                .await
                .map_err(|e| format!("Ortak tik kaydedilemedi: {e}"))?;

            let status = resp.status();
            let body = resp.text().await.unwrap_or_default();
            if status.is_success() {
                if let Ok(mut saved) = self.completion_item_col.lock() {
                    *saved = col;
                }
                return Ok(());
            }

            if status.as_u16() == 409 || body.contains("23505") {
                let patch_url = format!(
                    "{root}/rest/v1/shared_completions?{col}=eq.{item_id}&user_id=eq.{user_id}&completion_date=eq.{completion_date}"
                );
                if let Ok(patch_resp) = self
                    .http
                    .patch(&patch_url)
                    .header("apikey", publishable_key.trim())
                    .header(AUTHORIZATION, format!("Bearer {access_token}"))
                    .header(CONTENT_TYPE, "application/json")
                    .header("Prefer", "return=minimal")
                    .json(&json!({ "status": status_val }))
                    .send()
                    .await
                {
                    if patch_resp.status().is_success() {
                        if let Ok(mut saved) = self.completion_item_col.lock() {
                            *saved = col;
                        }
                        return Ok(());
                    }
                }
            } else if body.contains("42P10") {
                let patch_url = format!(
                    "{root}/rest/v1/shared_completions?{col}=eq.{item_id}&user_id=eq.{user_id}&completion_date=eq.{completion_date}"
                );
                let patched_any = match self
                    .http
                    .patch(&patch_url)
                    .header("apikey", publishable_key.trim())
                    .header(AUTHORIZATION, format!("Bearer {access_token}"))
                    .header(CONTENT_TYPE, "application/json")
                    .header("Prefer", "return=representation")
                    .json(&json!({ "status": status_val }))
                    .send()
                    .await
                {
                    Ok(pr) if pr.status().is_success() => {
                        let pb = pr.text().await.unwrap_or_default();
                        let trimmed = pb.trim();
                        trimmed.starts_with('[') && trimmed != "[]"
                    }
                    _ => false,
                };
                if patched_any {
                    if let Ok(mut saved) = self.completion_item_col.lock() {
                        *saved = col;
                    }
                    return Ok(());
                }
                let plain_url = format!("{root}/rest/v1/shared_completions");
                if let Ok(post_resp) = self
                    .http
                    .post(&plain_url)
                    .header("apikey", publishable_key.trim())
                    .header(AUTHORIZATION, format!("Bearer {access_token}"))
                    .header(CONTENT_TYPE, "application/json")
                    .header("Prefer", "return=minimal")
                    .json(&Value::Object(obj))
                    .send()
                    .await
                {
                    if post_resp.status().is_success() || post_resp.status().as_u16() == 409 {
                        if let Ok(mut saved) = self.completion_item_col.lock() {
                            *saved = col;
                        }
                        return Ok(());
                    }
                }
            }

            last_err = extract_error(&body, &format!("Ortak tik kaydedilemedi (HTTP {status})"));
            if !body.contains("PGRST204") && !body.contains("42703") {
                return Err(last_err);
            }
        }
        Err(last_err)
    }

    pub async fn delete_shared_completion(
        &self,
        raw_url: &str,
        publishable_key: &str,
        access_token: &str,
        item_id: &str,
        user_id: &str,
        completion_date: &str,
    ) -> Result<(), String> {
        let root = normalize_supabase_root_url(raw_url);
        let primary = self
            .completion_item_col
            .lock()
            .map(|c| c.clone())
            .unwrap_or_else(|_| "item_id".to_string());
        let fallback = if primary == "item_id" {
            "shared_item_id".to_string()
        } else {
            "item_id".to_string()
        };

        let mut last_err = "Ortak tik geri alınamadı.".to_string();
        for col in [primary, fallback] {
            let url = format!(
                "{root}/rest/v1/shared_completions?{col}=eq.{item_id}&user_id=eq.{user_id}&completion_date=eq.{completion_date}"
            );
            let resp = self
                .http
                .delete(&url)
                .header("apikey", publishable_key.trim())
                .header(AUTHORIZATION, format!("Bearer {access_token}"))
                .send()
                .await
                .map_err(|e| format!("Ortak tik geri alınamadı: {e}"))?;

            let status = resp.status();
            if status.is_success() {
                if let Ok(mut saved) = self.completion_item_col.lock() {
                    *saved = col;
                }
                return Ok(());
            }
            let body = resp.text().await.unwrap_or_default();
            last_err = extract_error(&body, &format!("Ortak tik geri alınamadı (HTTP {status})"));
            if !body.contains("PGRST204") && !body.contains("42703") {
                return Err(last_err);
            }
        }
        Err(last_err)
    }

    async fn get_rest(
        &self,
        url: &str,
        publishable_key: &str,
        access_token: &str,
    ) -> Result<String, String> {
        let resp = self
            .http
            .get(url)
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
        Ok(body)
    }
}

pub fn parse_sign_up_response(body: &str, fallback_email: &str) -> Result<SignUpOutcome, String> {
    let root: Value = serde_json::from_str(body).map_err(|e| format!("JSON hatası: {e}"))?;
    if let Some(session) = extract_session_opt(&root, fallback_email) {
        return Ok(SignUpOutcome::Authenticated(session));
    }
    let user_obj = root.get("user").unwrap_or(&root);
    if let Some(arr) = user_obj.get("identities").and_then(|v| v.as_array()) {
        if arr.is_empty() {
            return Err("Bu e-posta adresi zaten kayıtlı. Giriş Yap sekmesini kullanabilirsin.".to_string());
        }
    }
    let email = user_obj
        .get("email")
        .and_then(|v| v.as_str())
        .filter(|s| !s.is_empty())
        .unwrap_or(fallback_email)
        .to_string();
    Ok(SignUpOutcome::OtpPending(email))
}

fn extract_session_opt(root: &Value, fallback_email: &str) -> Option<SupabaseAuthSession> {
    let session_obj = root.get("session").filter(|v| v.is_object()).unwrap_or(root);
    let access_token = session_obj
        .get("access_token")
        .and_then(|v| v.as_str())
        .unwrap_or_default()
        .to_string();
    if access_token.is_empty() {
        return None;
    }
    let refresh_token = session_obj
        .get("refresh_token")
        .and_then(|v| v.as_str())
        .unwrap_or_default()
        .to_string();
    let expires_in = session_obj
        .get("expires_in")
        .and_then(|v| v.as_i64())
        .unwrap_or(3600);
    let user_obj = session_obj.get("user").or_else(|| root.get("user"));
    let user_id = user_obj
        .and_then(|u| u.get("id"))
        .and_then(|v| v.as_str())
        .unwrap_or_default()
        .to_string();
    if user_id.is_empty() {
        return None;
    }
    let email = user_obj
        .and_then(|u| u.get("email"))
        .and_then(|v| v.as_str())
        .filter(|s| !s.is_empty())
        .unwrap_or(fallback_email)
        .to_string();

    Some(SupabaseAuthSession {
        access_token,
        refresh_token,
        expires_at_millis: now_millis() + expires_in * 1000,
        user_id,
        email,
    })
}

fn parse_auth_session(body: &str, fallback_email: &str) -> Result<SupabaseAuthSession, String> {
    let root: Value = serde_json::from_str(body).map_err(|e| format!("JSON hatası: {e}"))?;
    extract_session_opt(&root, fallback_email)
        .ok_or_else(|| "Geçersiz Supabase oturum yanıtı.".to_string())
}

fn parse_profile_obj(obj: &Value) -> Option<UserProfile> {
    let id = obj.get("id")?.as_str()?.to_string();
    if id.is_empty() {
        return None;
    }
    let display_name = obj
        .get("display_name")
        .or_else(|| obj.get("displayName"))
        .and_then(|v| v.as_str())
        .unwrap_or_default()
        .to_string();
    let friend_code = obj
        .get("friend_code")
        .or_else(|| obj.get("friendCode"))
        .and_then(|v| v.as_str())
        .map(format_friend_code)
        .unwrap_or_default();
    let daily_points = obj
        .get("daily_points")
        .or_else(|| obj.get("dailyPoints"))
        .and_then(|v| v.as_i64())
        .unwrap_or(0)
        .max(0) as i32;
    let daily_target = (obj
        .get("daily_target")
        .or_else(|| obj.get("dailyTarget"))
        .and_then(|v| v.as_i64())
        .unwrap_or(150)
        .max(1)) as i32;
    let is_off_day = obj
        .get("is_off_day")
        .or_else(|| obj.get("isOffDay"))
        .and_then(|v| v.as_bool())
        .unwrap_or(false);
    let stats_date = obj
        .get("stats_date")
        .or_else(|| obj.get("statsDate"))
        .and_then(|v| v.as_str())
        .unwrap_or_default()
        .to_string();
    let updated_at = obj
        .get("updated_at")
        .or_else(|| obj.get("updatedAt"))
        .and_then(|v| v.as_str())
        .unwrap_or_default()
        .to_string();
    let last_active_at = obj
        .get("last_active_at")
        .or_else(|| obj.get("lastActiveAt"))
        .and_then(|v| v.as_str())
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(str::to_string);
    let focus_ends_at = obj
        .get("focus_ends_at")
        .or_else(|| obj.get("focusEndsAt"))
        .and_then(|v| v.as_str())
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(str::to_string);
    let mascot_config = match obj.get("mascot_config").or_else(|| obj.get("mascotConfig")) {
        Some(Value::String(raw)) => serde_json::from_str::<Value>(raw).unwrap_or(Value::Null),
        Some(v) if !v.is_null() => v.clone(),
        _ => Value::Null,
    };

    Some(UserProfile {
        id,
        display_name,
        friend_code,
        daily_points,
        daily_target,
        is_off_day,
        stats_date,
        updated_at,
        last_active_at,
        focus_ends_at,
        mascot_config,
    })
}

fn parse_profiles_list(body: &str) -> Vec<UserProfile> {
    let Ok(val) = serde_json::from_str::<Value>(body) else {
        return Vec::new();
    };
    match val {
        Value::Array(arr) => arr.iter().filter_map(parse_profile_obj).collect(),
        Value::Object(_) => parse_profile_obj(&val).into_iter().collect(),
        _ => Vec::new(),
    }
}

fn parse_friendships_list(body: &str) -> Vec<FriendshipRecord> {
    let Ok(Value::Array(arr)) = serde_json::from_str::<Value>(body) else {
        return Vec::new();
    };
    arr.iter()
        .filter_map(|obj| {
            let id = obj.get("id")?.as_str()?.to_string();
            let requester_id = obj
                .get("requester_id")
                .or_else(|| obj.get("user_id"))
                .or_else(|| obj.get("sender_id"))
                .and_then(|v| v.as_str())
                .unwrap_or_default()
                .to_string();
            let addressee_id = obj
                .get("addressee_id")
                .or_else(|| obj.get("friend_id"))
                .or_else(|| obj.get("receiver_id"))
                .and_then(|v| v.as_str())
                .unwrap_or_default()
                .to_string();
            if id.is_empty() || requester_id.is_empty() || addressee_id.is_empty() {
                return None;
            }
            let status = obj
                .get("status")
                .and_then(|v| v.as_str())
                .unwrap_or("pending")
                .to_string();
            let created_at = obj
                .get("created_at")
                .and_then(|v| v.as_str())
                .unwrap_or_default()
                .to_string();
            Some(FriendshipRecord {
                id,
                requester_id,
                addressee_id,
                status,
                created_at,
            })
        })
        .collect()
}

fn parse_shared_items_list(body: &str) -> Vec<SharedItemRecord> {
    let Ok(Value::Array(arr)) = serde_json::from_str::<Value>(body) else {
        return Vec::new();
    };
    arr.iter()
        .filter_map(|obj| {
            let id = obj.get("id")?.as_str()?.to_string();
            let title = obj.get("title")?.as_str()?.to_string();
            if id.is_empty() || title.is_empty() {
                return None;
            }
            let owner_id = obj
                .get("owner_id")
                .or_else(|| obj.get("creator_id"))
                .or_else(|| obj.get("created_by"))
                .and_then(|v| v.as_str())
                .unwrap_or_default()
                .to_string();
            let partner_id = obj
                .get("partner_id")
                .or_else(|| obj.get("assignee_id"))
                .or_else(|| obj.get("friend_id"))
                .or_else(|| obj.get("recipient_id"))
                .and_then(|v| v.as_str())
                .unwrap_or_default()
                .to_string();
            let friendship_id = obj
                .get("friendship_id")
                .and_then(|v| v.as_str())
                .unwrap_or_default()
                .to_string();
            let item_type = obj
                .get("item_type")
                .and_then(|v| v.as_str())
                .map(normalize_shared_item_type)
                .unwrap_or("task")
                .to_string();
            let is_archived = obj
                .get("is_archived")
                .and_then(|v| v.as_bool())
                .unwrap_or(false);
            let created_at = obj
                .get("created_at")
                .and_then(|v| v.as_str())
                .unwrap_or_default()
                .to_string();
            Some(SharedItemRecord {
                id,
                owner_id,
                partner_id,
                friendship_id,
                title,
                item_type,
                is_archived,
                created_at,
            })
        })
        .collect()
}

fn parse_shared_completions_list(body: &str) -> Vec<SharedCompletionRecord> {
    let Ok(Value::Array(arr)) = serde_json::from_str::<Value>(body) else {
        return Vec::new();
    };
    arr.iter()
        .filter_map(|obj| {
            let id = obj
                .get("id")
                .and_then(|v| v.as_str())
                .unwrap_or_default()
                .to_string();
            let item_id = obj
                .get("item_id")
                .or_else(|| obj.get("shared_item_id"))
                .and_then(|v| v.as_str())
                .unwrap_or_default()
                .to_string();
            let user_id = obj
                .get("user_id")
                .and_then(|v| v.as_str())
                .unwrap_or_default()
                .to_string();
            let completion_date = obj
                .get("completion_date")
                .and_then(|v| v.as_str())
                .unwrap_or_default()
                .to_string();
            if item_id.is_empty() || user_id.is_empty() || completion_date.is_empty() {
                return None;
            }
            let status = obj
                .get("status")
                .and_then(|v| v.as_str())
                .map(str::trim)
                .filter(|s| !s.is_empty())
                .unwrap_or(SHARED_STATUS_DONE)
                .to_string();
            let logged_date_key = if completion_date != SHARED_TASK_SENTINEL_DATE {
                completion_date.clone()
            } else {
                let ts = obj
                    .get("updated_at")
                    .or_else(|| obj.get("completed_at"))
                    .or_else(|| obj.get("created_at"))
                    .and_then(|v| v.as_str())
                    .unwrap_or_default();
                if let Ok(dt) = DateTime::parse_from_rfc3339(ts) {
                    dt.with_timezone(&Local).format("%Y-%m-%d").to_string()
                } else if ts.len() >= 10 && ts.as_bytes()[4] == b'-' && ts.as_bytes()[7] == b'-' {
                    ts[..10].to_string()
                } else {
                    String::new()
                }
            };
            Some(SharedCompletionRecord {
                id,
                item_id,
                user_id,
                completion_date,
                status,
                logged_date_key,
            })
        })
        .collect()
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

    #[test]
    fn parse_profiles_list_extracts_presence_fields() {
        let body = r#"[
          {
            "id": "u1",
            "display_name": "Ada",
            "friend_code": "K12-M34",
            "daily_points": 90,
            "daily_target": 120,
            "is_off_day": false,
            "stats_date": "2026-12-17",
            "updated_at": "2026-12-17T22:00:00Z",
            "last_active_at": "2026-12-17T22:15:00Z",
            "focus_ends_at": "2026-12-17T22:45:00Z"
          },
          {
            "id": "u2",
            "display_name": "Efe",
            "friend_code": "K56-M78",
            "last_active_at": "",
            "focus_ends_at": null
          }
        ]"#;
        let profiles = parse_profiles_list(body);
        assert_eq!(profiles.len(), 2);
        assert_eq!(
            profiles[0].last_active_at.as_deref(),
            Some("2026-12-17T22:15:00Z")
        );
        assert_eq!(
            profiles[0].focus_ends_at.as_deref(),
            Some("2026-12-17T22:45:00Z")
        );
        assert_eq!(profiles[1].last_active_at, None);
        assert_eq!(profiles[1].focus_ends_at, None);
    }
}
