use base64::{engine::general_purpose::URL_SAFE_NO_PAD, Engine as _};
use rand::RngCore;
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use std::time::Duration;
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::TcpListener;
use url::Url;

#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct GoogleOAuthTokens {
    pub id_token: String,
    pub access_token: Option<String>,
}

#[derive(Debug, Deserialize)]
struct GoogleTokenResponse {
    id_token: Option<String>,
    access_token: Option<String>,
    error: Option<String>,
    error_description: Option<String>,
}

fn generate_random_url_safe(byte_len: usize) -> String {
    let mut bytes = vec![0u8; byte_len];
    rand::thread_rng().fill_bytes(&mut bytes);
    URL_SAFE_NO_PAD.encode(bytes)
}

fn open_system_browser(target_url: &str) -> Result<(), String> {
    #[cfg(target_os = "linux")]
    {
        std::process::Command::new("xdg-open")
            .arg(target_url)
            .spawn()
            .map_err(|e| format!("Не удалось открыть браузер (xdg-open): {e}"))?;
        return Ok(());
    }

    #[cfg(target_os = "windows")]
    {
        use std::os::windows::process::CommandExt;
        const CREATE_NO_WINDOW: u32 = 0x08000000;
        std::process::Command::new("rundll32")
            .args(["url.dll,FileProtocolHandler", target_url])
            .creation_flags(CREATE_NO_WINDOW)
            .spawn()
            .map_err(|e| format!("Не удалось открыть браузер: {e}"))?;
        return Ok(());
    }

    #[cfg(target_os = "macos")]
    {
        std::process::Command::new("open")
            .arg(target_url)
            .spawn()
            .map_err(|e| format!("Не удалось открыть браузер: {e}"))?;
        return Ok(());
    }

    #[allow(unreachable_code)]
    Err("Неподдерживаемая ОС для открытия браузера".to_string())
}

fn html_response(status_line: &str, title: &str, message: &str) -> String {
    let body = format!(
        r#"<!doctype html>
<html lang="ru">
<head>
  <meta charset="utf-8" />
  <title>{title}</title>
  <style>
    body {{ font-family: system-ui, -apple-system, sans-serif; background: #0f1117; color: #f1f5f9;
           display: flex; align-items: center; justify-content: center; min-height: 100vh; margin: 0; }}
    .card {{ background: #181c26; border: 1px solid #2a3142; border-radius: 16px; padding: 32px;
             max-width: 420px; text-align: center; box-shadow: 0 20px 50px rgba(0,0,0,0.4); }}
    h1 {{ font-size: 20px; margin: 0 0 10px; }}
    p {{ color: #94a3b8; font-size: 14px; line-height: 1.5; margin: 0; }}
  </style>
</head>
<body>
  <div class="card">
    <h1>{title}</h1>
    <p>{message}</p>
  </div>
</body>
</html>"#
    );
    format!(
        "HTTP/1.1 {status_line}\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{body}",
        body.as_bytes().len()
    )
}

#[tauri::command]
pub async fn start_google_oauth_pkce(
    client_id: String,
    client_secret: Option<String>,
) -> Result<GoogleOAuthTokens, String> {
    let clean_client_id = client_id.trim().to_string();
    if clean_client_id.is_empty() {
        return Err("Не задан VITE_GOOGLE_OAUTH_CLIENT_ID в .env".to_string());
    }

    let listener = TcpListener::bind("127.0.0.1:0")
        .await
        .map_err(|e| format!("Не удалось открыть локальный порт для OAuth: {e}"))?;
    let port = listener
        .local_addr()
        .map_err(|e| format!("Ошибка получения порта OAuth: {e}"))?
        .port();

    let redirect_uri = format!("http://127.0.0.1:{port}/callback");
    let code_verifier = generate_random_url_safe(48);
    let state = generate_random_url_safe(24);

    let mut hasher = Sha256::new();
    hasher.update(code_verifier.as_bytes());
    let code_challenge = URL_SAFE_NO_PAD.encode(hasher.finalize());

    let mut auth_url = Url::parse("https://accounts.google.com/o/oauth2/v2/auth")
        .map_err(|e| e.to_string())?;
    auth_url
        .query_pairs_mut()
        .append_pair("client_id", &clean_client_id)
        .append_pair("redirect_uri", &redirect_uri)
        .append_pair("response_type", "code")
        .append_pair("scope", "openid email profile")
        .append_pair("code_challenge", &code_challenge)
        .append_pair("code_challenge_method", "S256")
        .append_pair("state", &state)
        .append_pair("prompt", "select_account");

    open_system_browser(auth_url.as_str())?;

    let (code, returned_state) = tokio::time::timeout(Duration::from_secs(180), async {
        loop {
            let (mut socket, _) = listener
                .accept()
                .await
                .map_err(|e| format!("Ошибка ожидания ответа браузера: {e}"))?;

            let mut buf = [0u8; 8192];
            let n = socket
                .read(&mut buf)
                .await
                .map_err(|e| format!("Ошибка чтения HTTP-запроса OAuth: {e}"))?;
            if n == 0 {
                continue;
            }

            let req_text = String::from_utf8_lossy(&buf[..n]);
            let first_line = req_text.lines().next().unwrap_or("");
            let path = first_line.split_whitespace().nth(1).unwrap_or("/");

            if !path.starts_with("/callback") {
                let not_found = html_response("404 Not Found", "PureTube OAuth", "Ожидание авторизации...");
                let _ = socket.write_all(not_found.as_bytes()).await;
                let _ = socket.shutdown().await;
                continue;
            }

            let full_url = Url::parse(&format!("http://127.0.0.1{path}"))
                .map_err(|e| format!("Некорректный callback URL: {e}"))?;

            let mut auth_code: Option<String> = None;
            let mut auth_state: Option<String> = None;
            let mut auth_error: Option<String> = None;

            for (k, v) in full_url.query_pairs() {
                match k.as_ref() {
                    "code" => auth_code = Some(v.into_owned()),
                    "state" => auth_state = Some(v.into_owned()),
                    "error" => auth_error = Some(v.into_owned()),
                    _ => {}
                }
            }

            if let Some(err) = auth_error {
                let resp = html_response(
                    "400 Bad Request",
                    "Вход отменён",
                    "Авторизация Google была отклонена. Можно закрыть эту вкладку.",
                );
                let _ = socket.write_all(resp.as_bytes()).await;
                let _ = socket.shutdown().await;
                return Err(format!("Google OAuth вернул ошибку: {err}"));
            }

            let resp = html_response(
                "200 OK",
                "Вход в PureTube выполнен",
                "Аккаунт Google успешно подключён. Эту вкладку браузера можно закрыть и вернуться в приложение.",
            );
            let _ = socket.write_all(resp.as_bytes()).await;
            let _ = socket.shutdown().await;

            if let Some(code_val) = auth_code {
                return Ok((code_val, auth_state.unwrap_or_default()));
            }
            return Err("Google OAuth не вернул код авторизации".to_string());
        }
    })
    .await
    .map_err(|_| "Время ожидания входа через браузер истекло (180 сек)".to_string())??;

    if returned_state != state {
        return Err("Несовпадение параметра state (защита от CSRF)".to_string());
    }

    let mut form_params = vec![
        ("code", code),
        ("client_id", clean_client_id),
        ("redirect_uri", redirect_uri),
        ("grant_type", "authorization_code".to_string()),
        ("code_verifier", code_verifier),
    ];

    if let Some(secret) = client_secret.map(|s| s.trim().to_string()).filter(|s| !s.is_empty()) {
        form_params.push(("client_secret", secret));
    }

    let client = reqwest::Client::new();
    let token_res = client
        .post("https://oauth2.googleapis.com/token")
        .form(&form_params)
        .send()
        .await
        .map_err(|e| format!("Ошибка обмена токена Google: {e}"))?;

    let payload: GoogleTokenResponse = token_res
        .json()
        .await
        .map_err(|e| format!("Ошибка разбора ответа Google Token API: {e}"))?;

    if let Some(err) = payload.error {
        let desc = payload.error_description.unwrap_or_default();
        return Err(format!("Google Token API: {err} {desc}").trim().to_string());
    }

    let id_token = payload
        .id_token
        .ok_or_else(|| "Google не вернул id_token. Проверьте scope 'openid'.".to_string())?;

    Ok(GoogleOAuthTokens {
        id_token,
        access_token: payload.access_token,
    })
}
