# AutoDing agent notes

## Scope and companion project

- This repository is the Android app in `G:\AutoDing`. The related Flask control panel is a separate directory, `G:\autoding_web`; read its `AGENTS.md` before changing its API or UI.
- The app label is 日常笔记. Android `applicationId` and Kotlin/Java namespace are both `com.wxy.dailynote` (GreenDAO package `com.wxy.dailynote.greendao`). Keep manifest components, process names (`:sync`), and imports consistent with this identity.
- `README.md` has user-facing build and usage instructions. Keep it in sync when changing configuration or behavior.

## Build and local configuration

- JDK 17, Gradle Wrapper 8.6, Android SDK Platform 33, Build Tools 34.0.0. On this Windows machine, JDK 17 is under `%LOCALAPPDATA%\Programs\JDK\jdk-17.0.21.1+2`; `JAVA_HOME` is also set at user scope.
- Build with `./gradlew.bat :app:assembleDebug` on Windows or `./build.sh` on Linux. Output: `app/build/outputs/apk/debug/app-debug.apk`.
- JPush has been removed; no `jpush.local.properties` or JPush keys are required at build time. `mail.local.properties` optionally seeds private SMTP defaults. `heartbeat.local.properties` optionally supplies the cloud heartbeat URL and token; see its `.example` file. If either heartbeat value is blank, cloud WebSocket/HTTP reporting is disabled in that APK.
- These local property files and `local.properties` are ignored by Git. Never copy their values into docs, tests, logs, or committed source. BuildConfig values are extractable from an APK; do not publicly distribute a private build.
- Preserve existing unrelated working-tree edits. Some build scripts and IDE files may already be modified by the user.

## Runtime paths

- `utils/DingLaunchPolicy.kt`: enforces allowed DingTalk launch windows across all DingTalk-launch triggers (`HeartbeatReporter`, `MainActivity`, `NotificationMonitorService`, `Utils.openDingDing`, `SettingsFragment`, `DingSignAction`). Allowed: `08:20–09:00` and `20:20–20:45` inclusive; disabled at all other times, returning `reason` in cloud ack payloads when rejected. Battery checks, running checks, wake-up mails, and incoming-call wake-ups remain allowed 24/7.
- `service/IncomingCallReceiver.kt`: when enabled in Settings, wakes `PushKeepAliveService` (`ACTION_WAKE_RECONNECT`, falling back to `MainActivity` `ACTION_WAKE_ONLY`) on incoming call ringing to immediately reconnect cloud WebSocket without opening DingTalk.
- `ui/fragment/ScheduleFragment.kt`: in-app time picker and `CountDownTimer` scheduling. This is process-local, not Android system scheduling; it stops if the process is killed.
- `service/PushKeepAliveService.kt`: foreground service (`:sync`) started from `MainActivity`; maintains a persistent cloud WebSocket via `CloudWebSocketManager` (`/ws/device`), holds a `WifiLock`, listens to `ConnectivityManager.NetworkCallback` for instant reconnect on network changes, and schedules a 3-minute `AlarmManager` Doze watchdog (`KeepAliveAlarmReceiver`). Falls back to `HeartbeatReporter.report()` HTTP polling when WebSocket is disconnected. `START_STICKY` and foreground notifications still do not guarantee survival under aggressive vendor ROM restrictions.
- `utils/CloudWebSocketManager.kt` & `utils/HeartbeatReporter.kt`: derives `ws(s)://<host>/ws/device` from `HEARTBEAT_URL` with `X-Heartbeat-Token`, sends `hello` and periodic `ping` heartbeats, receives real-time `launch_ding` or `battery` commands, and replies via WebSocket `ack` (falling back to HTTP `POST /api/command/ack`). Launch acknowledgement means the app submitted an activity launch request, not that DingTalk opened or a check-in succeeded.
- WebSocket `hello` includes `connect_reason` to let the Web panel show what triggered recovery. The server persists outage timelines in `connection_history.json`; an older APK without this field remains compatible.
- `service/NotificationMonitorService.kt`: observes DingTalk notifications and NetEase Mail Master subjects. Mail subject `打卡` opens DingTalk, `检测running` replies a confirmation mail, and `唤醒小助手` wakes `PushKeepAliveService` (falling back to `MainActivity` `ACTION_WAKE_ONLY`) to immediately reconnect WebSocket. `MainActivity` dispatches launch, wake, and mail actions.
- When WebSocket is used, cloud detects offline timeout after 180 seconds (configurable via `WS_HEARTBEAT_TIMEOUT_SECONDS`) and sends a `唤醒小助手` wake-up email (with 30-minute cooldown, up to 3 times per outage) to revive the app. If a `launch_ding` or `battery` command is queued while offline (or unacknowledged after 60 seconds), cloud sends a `唤醒小助手` email and executes the pending command as soon as WebSocket reconnects (expiring as `timeout` after 10 minutes); `打卡` mail is manual-only.

## Coordination and verification

- If you change the heartbeat JSON schema, command names, acknowledgement behavior, or authentication headers, update both repositories together.
- Verify Android changes with `:app:assembleDebug`. Verify Flask changes using its test client and `python -m py_compile app.py`; verify Web JavaScript with `node --check static/app.js`.
- Do not interpret a cloud acknowledgement or opening DingTalk as proof of a successful attendance check-in. DingTalk's own record is authoritative.

- DingTalk launch entries use utils/DesktopDingLauncher.kt and BaseAccessibilityService.instance to click the desktop icon. No Intent fallback for DingTalk; failures appear in PushDiagnostics. Preserve launch policy and lock-screen checks.

Launch windows are configurable via Web GET/POST /api/launch-windows (session + CSRF). Persist launch_windows.json on server. WS welcome/pong/policy and HTTP heartbeat responses include launch_windows as minute-of-day pairs (inclusive, overnight supported). Updated APK caches policy in filesDir/launch_windows.json across processes; defaults apply until first sync. Requires updated APK; server save is not confirmation of device application.

DingTalk notifications: Android notification listener queues non-summary DingTalk title/text/post time and SHA-256 event ID in private preferences (200 pending), uploads via POST /api/device/notifications with X-Heartbeat-Token, retries every 60s while listener process runs. Server deduplicates and persists 500 items in device_notifications.json. GET requires browser login; Web refreshes every 5s. Includes chat notifications, not only attendance. Requires notification access and updated APK. Preserve runtime data on deployment.
