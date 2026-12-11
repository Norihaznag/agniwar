use axum::{
    body::Body,
    extract::{
        ws::{Message, WebSocket, WebSocketUpgrade},
        ConnectInfo, DefaultBodyLimit, Multipart, Path, State,
    },
    http::{
        header::{self, HeaderMap, HeaderValue, CONTENT_DISPOSITION, CONTENT_LENGTH, CONTENT_TYPE, SET_COOKIE},
        StatusCode,
    },
    response::{Html, IntoResponse, Response},
    routing::{get, post},
    Json, Router,
};
use jni::{
    objects::{JClass, JString},
    sys::{jboolean, jint, jlong, jstring},
    JNIEnv,
};
use percent_encoding::{utf8_percent_encode, NON_ALPHANUMERIC};
use rand::{distributions::Alphanumeric, Rng};
use serde::{Deserialize, Serialize};
use serde_json::json;
use std::{
    collections::{HashMap, HashSet, VecDeque},
    fs,
    net::{IpAddr, SocketAddr, TcpListener},
    path::{Path as FsPath, PathBuf},
    sync::{
        atomic::{AtomicU64, Ordering},
        Arc, Mutex, OnceLock,
    },
    thread::{self, JoinHandle},
    time::{Instant, SystemTime, UNIX_EPOCH},
};
use tokio::{
    io::AsyncWriteExt,
    sync::{broadcast, oneshot},
};
use tokio_util::io::ReaderStream;

const MAX_FILE_BYTES: u64 = 20 * 1024 * 1024 * 1024;
const MAX_MESSAGE_BYTES: usize = 1024 * 1024;
const EVENT_LIMIT: usize = 500;
const DEFAULT_PORT: u16 = 38889;

#[derive(Clone, Serialize)]
#[serde(rename_all = "camelCase")]
struct ServerEvent {
    id: u64,
    kind: String,
    text: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    file_name: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    size: Option<u64>,
    #[serde(skip_serializing_if = "Option::is_none")]
    sender: Option<String>,
    timestamp: u64,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct SharedFile {
    name: String,
    size: u64,
    modified: u64,
}

#[derive(Deserialize)]
struct PairRequest {
    code: String,
}

#[derive(Deserialize)]
struct ClientMessage {
    kind: String,
    text: Option<String>,
}

struct AppState {
    receive_dir: PathBuf,
    share_dir: PathBuf,
    pairing_code: String,
    sessions: Mutex<HashSet<String>>,
    pair_attempts: Mutex<HashMap<IpAddr, (u32, Instant)>>,
    events: Mutex<VecDeque<ServerEvent>>,
    next_event_id: AtomicU64,
    broadcast: broadcast::Sender<ServerEvent>,
}

impl AppState {
    fn record_event(
        &self,
        kind: &str,
        text: String,
        file_name: Option<String>,
        size: Option<u64>,
        sender: Option<String>,
    ) {
        let event = ServerEvent {
            id: self.next_event_id.fetch_add(1, Ordering::Relaxed),
            kind: kind.to_string(),
            text,
            file_name,
            size,
            sender,
            timestamp: now_millis(),
        };

        {
            let mut events = self.events.lock().unwrap_or_else(|p| p.into_inner());
            events.push_back(event.clone());
            while events.len() > EVENT_LIMIT {
                events.pop_front();
            }
        }
        let _ = self.broadcast.send(event);
    }

    fn events_since(&self, cursor: u64) -> Vec<ServerEvent> {
        self.events
            .lock()
            .unwrap_or_else(|p| p.into_inner())
            .iter()
            .filter(|event| event.id > cursor)
            .cloned()
            .collect()
    }

    fn is_authorized(&self, headers: &HeaderMap) -> bool {
        let Some(cookie) = headers.get(header::COOKIE).and_then(|v| v.to_str().ok()) else {
            return false;
        };
        let Some(token) = cookie.split(';').find_map(|part| {
            part.trim().strip_prefix("agniwar_session=")
        }) else {
            return false;
        };

        self.sessions
            .lock()
            .unwrap_or_else(|p| p.into_inner())
            .contains(token)
    }
}

struct ServerRuntime {
    port: u16,
    state: Arc<AppState>,
    shutdown: Option<oneshot::Sender<()>>,
    thread: Option<JoinHandle<()>>,
}

static SERVER: OnceLock<Mutex<Option<ServerRuntime>>> = OnceLock::new();

fn server_slot() -> &'static Mutex<Option<ServerRuntime>> {
    SERVER.get_or_init(|| Mutex::new(None))
}

fn now_millis() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .unwrap_or_default()
        .as_millis() as u64
}

fn sanitize_filename(input: &str) -> String {
    let filtered: String = input
        .chars()
        .filter(|ch| {
            ch.is_alphanumeric()
                || " ._-()[]".contains(*ch)
        })
        .take(140)
        .collect();
    let cleaned = filtered.trim().trim_matches('.').trim();
    if cleaned.is_empty() {
        "file".to_string()
    } else {
        cleaned.to_string()
    }
}

fn route_filename(input: &str) -> Option<String> {
    if input.is_empty() || input.len() > 512 || input.contains('/') || input.contains('\\') {
        return None;
    }
    let clean = sanitize_filename(input);
    if clean == input {
        Some(clean)
    } else {
        None
    }
}

async fn create_unique_file(
    directory: &FsPath,
    original_name: &str,
) -> Result<(PathBuf, tokio::fs::File), std::io::Error> {
    let safe_name = sanitize_filename(original_name);
    let dot = safe_name.rfind('.').filter(|index| *index > 0).unwrap_or(safe_name.len());
    let base = &safe_name[..dot];
    let extension = &safe_name[dot..];

    for index in 1..=10_000u32 {
        let candidate_name = if index == 1 {
            safe_name.clone()
        } else {
            format!("{base} ({index}){extension}")
        };
        let path = directory.join(candidate_name);
        match tokio::fs::OpenOptions::new()
            .write(true)
            .create_new(true)
            .open(&path)
            .await
        {
            Ok(file) => return Ok((path, file)),
            Err(error) if error.kind() == std::io::ErrorKind::AlreadyExists => continue,
            Err(error) => return Err(error),
        }
    }

    Err(std::io::Error::new(
        std::io::ErrorKind::AlreadyExists,
        "Could not create a unique file name",
    ))
}

fn json_error(status: StatusCode, message: &str) -> Response {
    (status, Json(json!({ "ok": false, "error": message }))).into_response()
}

async fn index() -> Html<&'static str> {
    Html(include_str!("../web/index.html"))
}

async fn pair(
    ConnectInfo(peer): ConnectInfo<SocketAddr>,
    State(state): State<Arc<AppState>>,
    Json(request): Json<PairRequest>,
) -> Response {
    {
        let mut attempts = state.pair_attempts.lock().unwrap_or_else(|p| p.into_inner());
        let entry = attempts.entry(peer.ip()).or_insert((0, Instant::now()));
        if entry.1.elapsed().as_secs() >= 60 {
            *entry = (0, Instant::now());
        }
        if entry.0 >= 8 {
            return json_error(StatusCode::TOO_MANY_REQUESTS, "Too many attempts. Wait one minute and try again.");
        }
        entry.0 += 1;
    }

    if request.code.len() != 6
        || !request.code.bytes().all(|b| b.is_ascii_digit())
        || request.code != state.pairing_code
    {
        return json_error(StatusCode::UNAUTHORIZED, "That pairing code is incorrect.");
    }

    state
        .pair_attempts
        .lock()
        .unwrap_or_else(|p| p.into_inner())
        .remove(&peer.ip());

    let token: String = rand::thread_rng()
        .sample_iter(&Alphanumeric)
        .take(40)
        .map(char::from)
        .collect();

    state
        .sessions
        .lock()
        .unwrap_or_else(|p| p.into_inner())
        .insert(token.clone());

    let cookie = format!(
        "agniwar_session={token}; HttpOnly; Path=/; SameSite=Strict; Max-Age=43200"
    );
    let mut response = Json(json!({ "ok": true })).into_response();
    if let Ok(value) = HeaderValue::from_str(&cookie) {
        response.headers_mut().insert(SET_COOKIE, value);
    }
    response
}

async fn list_files(headers: HeaderMap, State(state): State<Arc<AppState>>) -> Response {
    if !state.is_authorized(&headers) {
        return json_error(StatusCode::UNAUTHORIZED, "Pair this browser with your phone first.");
    }

    let mut files = Vec::new();
    let mut directory = match tokio::fs::read_dir(&state.share_dir).await {
        Ok(directory) => directory,
        Err(_) => return json_error(StatusCode::INTERNAL_SERVER_ERROR, "Could not read shared files."),
    };

    loop {
        let entry = match directory.next_entry().await {
            Ok(Some(entry)) => entry,
            Ok(None) => break,
            Err(_) => return json_error(StatusCode::INTERNAL_SERVER_ERROR, "Could not list shared files."),
        };

        let file_type = match entry.file_type().await {
            Ok(value) => value,
            Err(_) => continue,
        };
        if !file_type.is_file() {
            continue;
        }

        let metadata = match entry.metadata().await {
            Ok(value) => value,
            Err(_) => continue,
        };
        let modified = metadata
            .modified()
            .ok()
            .and_then(|time| time.duration_since(UNIX_EPOCH).ok())
            .map(|duration| duration.as_secs())
            .unwrap_or_default();

        files.push(SharedFile {
            name: entry.file_name().to_string_lossy().to_string(),
            size: metadata.len(),
            modified,
        });
    }

    files.sort_by(|a, b| a.name.to_lowercase().cmp(&b.name.to_lowercase()));
    Json(files).into_response()
}

async fn download_file(
    Path(name): Path<String>,
    headers: HeaderMap,
    State(state): State<Arc<AppState>>,
) -> Response {
    if !state.is_authorized(&headers) {
        return json_error(StatusCode::UNAUTHORIZED, "Pair this browser with your phone first.");
    }
    let Some(name) = route_filename(&name) else {
        return json_error(StatusCode::BAD_REQUEST, "Invalid file name.");
    };
    let path = state.share_dir.join(&name);

    let file = match tokio::fs::File::open(&path).await {
        Ok(file) => file,
        Err(error) if error.kind() == std::io::ErrorKind::NotFound => {
            return json_error(StatusCode::NOT_FOUND, "That file is no longer available.");
        }
        Err(_) => return json_error(StatusCode::INTERNAL_SERVER_ERROR, "Could not open the file."),
    };
    let metadata = match file.metadata().await {
        Ok(metadata) => metadata,
        Err(_) => return json_error(StatusCode::INTERNAL_SERVER_ERROR, "Could not read file details."),
    };

    let fallback: String = name
        .chars()
        .map(|ch| if ch.is_ascii_alphanumeric() || " ._-()".contains(ch) { ch } else { '_' })
        .collect();
    let encoded = utf8_percent_encode(&name, NON_ALPHANUMERIC).to_string();
    let disposition = format!(
        "attachment; filename=\"{}\"; filename*=UTF-8''{}",
        fallback.replace('"', "_"),
        encoded
    );

    let mut response = Response::new(Body::from_stream(ReaderStream::new(file)));
    response.headers_mut().insert(
        CONTENT_TYPE,
        HeaderValue::from_static("application/octet-stream"),
    );
    if let Ok(value) = HeaderValue::from_str(&disposition) {
        response.headers_mut().insert(CONTENT_DISPOSITION, value);
    }
    if let Ok(value) = HeaderValue::from_str(&metadata.len().to_string()) {
        response.headers_mut().insert(CONTENT_LENGTH, value);
    }
    response
}

async fn upload_files(
    headers: HeaderMap,
    State(state): State<Arc<AppState>>,
    mut multipart: Multipart,
) -> Response {
    if !state.is_authorized(&headers) {
        return json_error(StatusCode::UNAUTHORIZED, "Pair this browser with your phone first.");
    }

    let mut uploaded = Vec::new();
    loop {
        let field = match multipart.next_field().await {
            Ok(Some(field)) => field,
            Ok(None) => break,
            Err(_) => return json_error(StatusCode::BAD_REQUEST, "The upload form was invalid."),
        };

        if field.name() != Some("files") && field.name() != Some("file") {
            continue;
        }
        let original_name = field.file_name().unwrap_or("file").to_string();
        let safe_name = sanitize_filename(&original_name);
        let (path, mut output) = match create_unique_file(&state.receive_dir, &safe_name).await {
            Ok(value) => value,
            Err(_) => return json_error(StatusCode::INTERNAL_SERVER_ERROR, "Could not create a destination file."),
        };

        let mut total = 0u64;
        let mut write_error: Option<String> = None;
        let mut field = field;
        loop {
            let chunk = match field.chunk().await {
                Ok(Some(chunk)) => chunk,
                Ok(None) => break,
                Err(_) => {
                    write_error = Some("The upload connection was interrupted.".to_string());
                    break;
                }
            };

            total = total.saturating_add(chunk.len() as u64);
            if total > MAX_FILE_BYTES {
                write_error = Some("Files are limited to 20 GB each.".to_string());
                break;
            }
            if output.write_all(&chunk).await.is_err() {
                write_error = Some("Could not write the uploaded file.".to_string());
                break;
            }
        }

        if let Some(error) = write_error {
            drop(output);
            let _ = tokio::fs::remove_file(&path).await;
            return json_error(StatusCode::BAD_REQUEST, &error);
        }
        if output.flush().await.is_err() {
            drop(output);
            let _ = tokio::fs::remove_file(&path).await;
            return json_error(StatusCode::INTERNAL_SERVER_ERROR, "Could not finish saving the file.");
        }
        drop(output);

        let filename = path.file_name().unwrap_or_default().to_string_lossy().to_string();
        state.record_event(
            "file_received",
            format!("Received {filename} from the computer."),
            Some(filename.clone()),
            Some(total),
            None,
        );
        uploaded.push(json!({ "name": filename, "size": total }));
    }

    if uploaded.is_empty() {
        return json_error(StatusCode::BAD_REQUEST, "Choose at least one file to upload.");
    }
    Json(json!({ "ok": true, "files": uploaded })).into_response()
}

async fn websocket_handler(
    ws: WebSocketUpgrade,
    headers: HeaderMap,
    State(state): State<Arc<AppState>>,
) -> Response {
    if !state.is_authorized(&headers) {
        return json_error(StatusCode::UNAUTHORIZED, "Pair this browser with your phone first.");
    }
    ws.max_message_size(MAX_MESSAGE_BYTES)
        .max_frame_size(MAX_MESSAGE_BYTES)
        .on_upgrade(move |socket| handle_websocket(socket, state))
}

async fn handle_websocket(mut socket: WebSocket, state: Arc<AppState>) {
    let mut receiver = state.broadcast.subscribe();

    loop {
        tokio::select! {
            incoming = socket.recv() => {
                match incoming {
                    Some(Ok(Message::Text(text))) => {
                        if let Ok(message) = serde_json::from_str::<ClientMessage>(text.as_str()) {
                            if message.kind == "message" {
                                if let Some(text) = message.text {
                                    let cleaned = text.trim();
                                    if !cleaned.is_empty() && cleaned.len() <= MAX_MESSAGE_BYTES {
                                        state.record_event("message", cleaned.to_string(), None, None, Some("Computer".to_string()));
                                    }
                                }
                            }
                        }
                    }
                    Some(Ok(Message::Close(_))) | None => return,
                    Some(Ok(_)) => {}
                    Some(Err(_)) => return,
                }
            }
            event = receiver.recv() => {
                match event {
                    Ok(event) => {
                        let is_stopping = event.kind == "server_stopping";
                        let Ok(payload) = serde_json::to_string(&event) else { continue; };
                        if socket.send(Message::Text(payload.into())).await.is_err() {
                            return;
                        }
                        if is_stopping {
                            let _ = socket.send(Message::Close(None)).await;
                            return;
                        }
                    }
                    Err(broadcast::error::RecvError::Lagged(_)) => continue,
                    Err(broadcast::error::RecvError::Closed) => return,
                }
            }
        }
    }
}

fn make_router(state: Arc<AppState>) -> Router {
    Router::new()
        .route("/", get(index))
        .route("/api/pair", post(pair))
        .route("/api/files", get(list_files))
        .route("/api/upload", post(upload_files))
        .route("/api/download/{name}", get(download_file))
        .route("/ws", get(websocket_handler))
        .layer(DefaultBodyLimit::disable())
        .with_state(state)
}

fn start_server(
    receive_dir: String,
    share_dir: String,
    pairing_code: String,
) -> Result<u16, String> {
    if pairing_code.len() != 6 || !pairing_code.bytes().all(|b| b.is_ascii_digit()) {
        return Err("Pairing code must contain six digits.".to_string());
    }

    let mut running = server_slot().lock().unwrap_or_else(|p| p.into_inner());
    if let Some(server) = running.as_ref() {
        return Ok(server.port);
    }

    let receive_dir = PathBuf::from(receive_dir);
    let share_dir = PathBuf::from(share_dir);
    fs::create_dir_all(&receive_dir).map_err(|e| format!("Cannot create receive folder: {e}"))?;
    fs::create_dir_all(&share_dir).map_err(|e| format!("Cannot create share folder: {e}"))?;

    let mut listener = None;
    let mut port = DEFAULT_PORT;
    for candidate in DEFAULT_PORT..DEFAULT_PORT + 16 {
        match TcpListener::bind(("0.0.0.0", candidate)) {
            Ok(bound) => {
                listener = Some(bound);
                port = candidate;
                break;
            }
            Err(error) if error.kind() == std::io::ErrorKind::AddrInUse => continue,
            Err(error) => return Err(format!("Cannot start the local server: {error}")),
        }
    }
    let listener = listener.ok_or_else(|| "All Agniwar local ports are busy. Close another sharing session and try again.".to_string())?;
    listener
        .set_nonblocking(true)
        .map_err(|e| format!("Cannot prepare the local server: {e}"))?;

    let (broadcast, _) = broadcast::channel(128);
    let state = Arc::new(AppState {
        receive_dir,
        share_dir,
        pairing_code,
        sessions: Mutex::new(HashSet::new()),
        pair_attempts: Mutex::new(HashMap::new()),
        events: Mutex::new(VecDeque::new()),
        next_event_id: AtomicU64::new(1),
        broadcast,
    });

    let app = make_router(state.clone());
    let (shutdown_tx, shutdown_rx) = oneshot::channel::<()>();
    let runtime = tokio::runtime::Builder::new_multi_thread()
        .worker_threads(2)
        .enable_all()
        .build()
        .map_err(|e| format!("Cannot create the local server runtime: {e}"))?;

    let thread = thread::Builder::new()
        .name("agniwar-http".to_string())
        .spawn(move || {
            runtime.block_on(async move {
                let listener = match tokio::net::TcpListener::from_std(listener) {
                    Ok(listener) => listener,
                    Err(_) => return,
                };
                let service = app.into_make_service_with_connect_info::<SocketAddr>();
                let _ = axum::serve(listener, service)
                    .with_graceful_shutdown(async {
                        let _ = shutdown_rx.await;
                    })
                    .await;
            });
        })
        .map_err(|e| format!("Cannot start server thread: {e}"))?;

    *running = Some(ServerRuntime {
        port,
        state,
        shutdown: Some(shutdown_tx),
        thread: Some(thread),
    });
    Ok(port)
}

fn stop_server() {
    let server = server_slot()
        .lock()
        .unwrap_or_else(|p| p.into_inner())
        .take();

    if let Some(mut server) = server {
        server.state.record_event(
            "server_stopping",
            "The phone stopped its sharing session.".to_string(),
            None,
            None,
            None,
        );
        if let Some(shutdown) = server.shutdown.take() {
            let _ = shutdown.send(());
        }
        // Detach the server thread so stopping from Android's main lifecycle never waits
        // for a large in-flight download to finish. Graceful shutdown stops new requests;
        // active streams are allowed to finish in the background.
        let _ = server.thread.take();
    }
}

fn jstring_to_rust(env: &mut JNIEnv, value: JString) -> Result<String, String> {
    env.get_string(&value)
        .map(|value| value.into())
        .map_err(|error| error.to_string())
}

fn rust_string_to_jstring(env: &mut JNIEnv, value: String) -> jstring {
    env.new_string(value)
        .map(|value| value.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_agniwar_app_NativeTransfer_startServer(
    mut env: JNIEnv,
    _class: JClass,
    receive_dir: JString,
    share_dir: JString,
    pairing_code: JString,
) -> jstring {
    let result = (|| {
        let receive_dir = jstring_to_rust(&mut env, receive_dir)?;
        let share_dir = jstring_to_rust(&mut env, share_dir)?;
        let pairing_code = jstring_to_rust(&mut env, pairing_code)?;
        start_server(receive_dir, share_dir, pairing_code).map(|port| port.to_string())
    })();

    match result {
        Ok(port) => rust_string_to_jstring(&mut env, port),
        Err(error) => rust_string_to_jstring(&mut env, format!("ERROR:{error}")),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_agniwar_app_NativeTransfer_stopServer(
    _env: JNIEnv,
    _class: JClass,
) {
    stop_server();
}

#[no_mangle]
pub extern "system" fn Java_com_agniwar_app_NativeTransfer_isServerRunning(
    _env: JNIEnv,
    _class: JClass,
) -> jboolean {
    let running = server_slot()
        .lock()
        .unwrap_or_else(|p| p.into_inner())
        .is_some();
    if running { 1 } else { 0 }
}

#[no_mangle]
pub extern "system" fn Java_com_agniwar_app_NativeTransfer_getServerPort(
    _env: JNIEnv,
    _class: JClass,
) -> jint {
    server_slot()
        .lock()
        .unwrap_or_else(|p| p.into_inner())
        .as_ref()
        .map(|server| server.port as jint)
        .unwrap_or(0)
}

#[no_mangle]
pub extern "system" fn Java_com_agniwar_app_NativeTransfer_pollEvents(
    mut env: JNIEnv,
    _class: JClass,
    cursor: jlong,
) -> jstring {
    let events = server_slot()
        .lock()
        .unwrap_or_else(|p| p.into_inner())
        .as_ref()
        .map(|server| server.state.events_since(cursor.max(0) as u64))
        .unwrap_or_default();

    let payload = serde_json::to_string(&events).unwrap_or_else(|_| "[]".to_string());
    rust_string_to_jstring(&mut env, payload)
}

#[no_mangle]
pub extern "system" fn Java_com_agniwar_app_NativeTransfer_sendPhoneMessage(
    mut env: JNIEnv,
    _class: JClass,
    message: JString,
) {
    let Ok(message) = jstring_to_rust(&mut env, message) else {
        return;
    };
    let clean = message.trim();
    if clean.is_empty() || clean.len() > MAX_MESSAGE_BYTES {
        return;
    }

    if let Some(server) = server_slot()
        .lock()
        .unwrap_or_else(|p| p.into_inner())
        .as_ref()
    {
        server
            .state
            .record_event("message", clean.to_string(), None, None, Some("Phone".to_string()));
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn sanitizes_path_traversal_and_keeps_unicode() {
        assert_eq!(sanitize_filename("../../hello.txt"), "hello.txt");
        assert_eq!(sanitize_filename("report final.pdf"), "report final.pdf");
        assert_eq!(sanitize_filename("صورة.jpg"), "صورة.jpg");
    }

    #[test]
    fn route_name_rejects_path_separators() {
        assert!(route_filename("../private.txt").is_none());
        assert!(route_filename("folder/file.txt").is_none());
        assert_eq!(route_filename("photo (1).jpg").as_deref(), Some("photo (1).jpg"));
    }

    #[test]
    fn server_events_receive_increasing_ids() {
        let (sender, _) = broadcast::channel(8);
        let state = AppState {
            receive_dir: PathBuf::new(),
            share_dir: PathBuf::new(),
            pairing_code: "123456".to_string(),
            sessions: Mutex::new(HashSet::new()),
            pair_attempts: Mutex::new(HashMap::new()),
            events: Mutex::new(VecDeque::new()),
            next_event_id: AtomicU64::new(1),
            broadcast: sender,
        };
        state.record_event("message", "hello".to_string(), None, None, None);
        state.record_event("message", "world".to_string(), None, None, None);
        let events = state.events_since(1);
        assert_eq!(events.len(), 1);
        assert_eq!(events[0].id, 2);
    }
}
