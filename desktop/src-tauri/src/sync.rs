use reqwest::header::{ACCEPT, AUTHORIZATION, ETAG, IF_NONE_MATCH, USER_AGENT};
use serde_json::{json, Value};

pub const SYNC_FILE_NAME: &str = "kokina-sync.json";

pub enum FetchOutcome {
    NotModified,
    Updated { content: Option<String>, etag: Option<String> },
}

pub struct GitHubGistClient {
    http: reqwest::Client,
}

impl GitHubGistClient {
    pub fn new() -> Self {
        let http = reqwest::Client::builder()
            .timeout(std::time::Duration::from_secs(15))
            .build()
            .unwrap_or_else(|_| reqwest::Client::new());
        Self { http }
    }

    pub async fn fetch_gist_with_etag(
        &self,
        token: &str,
        gist_id: &str,
        last_etag: Option<&str>,
    ) -> Result<FetchOutcome, String> {
        let url = format!("https://api.github.com/gists/{}", gist_id.trim());
        let mut req = self
            .http
            .get(&url)
            .header(AUTHORIZATION, format!("Bearer {}", token.trim()))
            .header(ACCEPT, "application/vnd.github+json")
            .header(USER_AGENT, "Kokina-Windows");

        if let Some(etag) = last_etag.filter(|s| !s.is_empty()) {
            req = req.header(IF_NONE_MATCH, etag);
        }

        let resp = req
            .send()
            .await
            .map_err(|e| format!("Bağlantı hatası: {e}"))?;

        if resp.status().as_u16() == 304 {
            return Ok(FetchOutcome::NotModified);
        }

        let new_etag = resp
            .headers()
            .get(ETAG)
            .and_then(|v| v.to_str().ok())
            .map(|s| s.to_string());

        if !resp.status().is_success() {
            let status = resp.status();
            let err = resp.text().await.unwrap_or_default();
            return Err(format!("Gist okunamadı (HTTP {status}): {}", &err[..err.len().min(120)]));
        }

        let root: Value = resp
            .json()
            .await
            .map_err(|e| format!("JSON çözümlenemedi: {e}"))?;

        let content = root
            .get("files")
            .and_then(|f| f.get(SYNC_FILE_NAME))
            .and_then(|f| f.get("content"))
            .and_then(|c| c.as_str())
            .map(|s| s.to_string());

        Ok(FetchOutcome::Updated {
            content,
            etag: new_etag,
        })
    }

    pub async fn create_private_gist(
        &self,
        token: &str,
        content_json: &str,
    ) -> Result<(String, Option<String>), String> {
        let body = json!({
            "description": "Kokina Offline-First Sync",
            "public": false,
            "files": {
                SYNC_FILE_NAME: {
                    "content": content_json
                }
            }
        });

        let resp = self
            .http
            .post("https://api.github.com/gists")
            .header(AUTHORIZATION, format!("Bearer {}", token.trim()))
            .header(ACCEPT, "application/vnd.github+json")
            .header(USER_AGENT, "Kokina-Windows")
            .json(&body)
            .send()
            .await
            .map_err(|e| format!("Bağlantı hatası: {e}"))?;

        let etag = resp
            .headers()
            .get(ETAG)
            .and_then(|v| v.to_str().ok())
            .map(|s| s.to_string());

        if !resp.status().is_success() {
            let status = resp.status();
            let err = resp.text().await.unwrap_or_default();
            return Err(format!("Gist oluşturulamadı (HTTP {status}): {}", &err[..err.len().min(120)]));
        }

        let root: Value = resp
            .json()
            .await
            .map_err(|e| format!("JSON çözümlenemedi: {e}"))?;

        let id = root
            .get("id")
            .and_then(|v| v.as_str())
            .filter(|s| !s.is_empty())
            .ok_or_else(|| "Gist ID alınamadı.".to_string())?
            .to_string();

        Ok((id, etag))
    }

    pub async fn update_gist(
        &self,
        token: &str,
        gist_id: &str,
        content_json: &str,
    ) -> Result<Option<String>, String> {
        let url = format!("https://api.github.com/gists/{}", gist_id.trim());
        let body = json!({
            "files": {
                SYNC_FILE_NAME: {
                    "content": content_json
                }
            }
        });

        let resp = self
            .http
            .patch(&url)
            .header(AUTHORIZATION, format!("Bearer {}", token.trim()))
            .header(ACCEPT, "application/vnd.github+json")
            .header(USER_AGENT, "Kokina-Windows")
            .json(&body)
            .send()
            .await
            .map_err(|e| format!("Bağlantı hatası: {e}"))?;

        let etag = resp
            .headers()
            .get(ETAG)
            .and_then(|v| v.to_str().ok())
            .map(|s| s.to_string());

        if !resp.status().is_success() {
            let status = resp.status();
            let err = resp.text().await.unwrap_or_default();
            return Err(format!("Gist güncellenemedi (HTTP {status}): {}", &err[..err.len().min(120)]));
        }

        Ok(etag)
    }
}
