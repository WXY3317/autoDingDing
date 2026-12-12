# 小助手（AutoDing）

用于定时或远程打开钉钉，并通过邮件反馈运行状态和识别到的打卡通知。B 手机可通过云服务器 WebSocket 长连接、网易邮箱大师通知或来电响铃接收指令；反馈邮件由 B 直接发送（已移除极光推送依赖）。

仓库：<https://github.com/WXY3317/autoDingDing>

当前应用名称为 **日常笔记**，安装包名（`applicationId`）与源码命名空间（`namespace`）均已统一为 `com.wxy.dailynote`（后台保活进程为 `:sync`）。邮件指令主题仍兼容 `打卡`、`检测running`、`唤醒小助手`。

> 打开钉钉不等于打卡成功。实际结果取决于钉钉登录状态、考勤规则、极速打卡设置、网络及手机运行状态，请以钉钉记录为准。
>
> **拉起钉钉时间限制**：通过本应用拉起钉钉仅允许在 **早上 08:20–09:00** 与 **晚上 20:20–20:45** 两个时段执行；其余时段所有途径（云端指令、邮件「打卡」、来电触发、应用内定时、测试打开钉钉与实验功能）均会拦截，并向网页返回具体拦截原因；电量查询、运行检测和邮件唤醒全天正常可用。

## 功能

| 功能 | 行为 |
| --- | --- |
| 定时打开 | 按应用内设置的时间打开钉钉 |
| 云端 WebSocket 长连接 | 与云服务器保持实时长连接，接收网页/云端定时下发的打开钉钉与电量查询指令 |
| 防休眠加固 | 前台服务 + `WifiLock` + 网络恢复自动重连 + 每 3 分钟 `AlarmManager` 巡检 |
| 打卡通知监听 | 识别钉钉通知中包含“考勤打卡”的内容，记录并发送邮件 |
| 邮件通知指令 | B 的网易邮箱大师收到主题为“打卡”的新邮件通知时，尝试打开钉钉 |
| 邮件唤醒应用 | B 收到主题为“唤醒小助手”的通知时，拉起保活服务并立即重连云端 WebSocket |
| 邮件运行检测 | B 收到主题为“检测running”的通知时，回复一封运行确认邮件 |
| 来电唤醒 | 开启后，任意来电响铃时唤醒小助手保活服务并立即重连云端 WebSocket（不打开钉钉，无需接通） |
| 运行诊断 | 在设置页查看设备 ID、云端连接/报备、执行进度、邮件通知和来电触发记录，并支持一键重连云端 |

## 编译与安装

### 环境

当前项目使用：

- JDK 17
- Gradle Wrapper 8.6
- Android Gradle Plugin 8.4.2
- Kotlin 1.9.0
- Android SDK Platform 33、Build Tools 34.0.0
- 最低 Android 6.0（API 23），targetSdk 33

Linux x86_64 可使用环境安装脚本。需要联网下载组件，并预先具备 `bash`、`curl`、`tar`，以及 `bsdtar`、`unzip` 或 `python3` 中的一种解压工具。

```bash
git clone git@github.com:WXY3317/autoDingDing.git
cd autoDingDing
bash setup-build-env.sh
```

脚本默认安装目录：

```text
JDK:         ~/opt/android-build/jdk-17
Android SDK: ~/Android/Sdk
```

`setup-build-env.sh` 负责安装环境；`build.sh` 设置环境变量并调用项目的 Gradle Wrapper。可通过 `JAVA_HOME`、`ANDROID_HOME` 指定已有环境，安装脚本另支持 `BUILD_ROOT`。

### 可选：预填邮箱与云端连接

普通构建无需任何第三方推送凭据，安装后即可使用。私用构建可在项目根目录创建 `mail.local.properties`（可选，预填邮箱默认配置）和 `heartbeat.local.properties`（可选，配置云端 WebSocket/HTTP 地址与令牌）：

```properties
sender.email=your_account@163.com
sender.auth=your_smtp_authorization_code
receiver.email=your_receiver@example.com
```

省略 `receiver.email` 时，收件邮箱默认与发件邮箱相同。默认值会在启动时填充手机上尚未配置的字段；已有非空配置会保留。因此，更新本地授权码并覆盖安装后，若手机保存的是旧值，仍需在应用内替换并保存。

`mail.local.properties`、`heartbeat.local.properties`、`local.properties` 和 APK 构建产物均已加入 Git 忽略规则。不要把真实凭据写进源码、README 或示例配置。**这些凭据会进入相应 APK，Git 忽略不代表 APK 中的凭据不可提取，请勿公开分发带有私人授权码或令牌的安装包。**

### 打包

```bash
./build.sh                            # 默认只生成 Debug 包
./build.sh assembleRelease            # 生成 Release 包
./build.sh assembleDebug assembleRelease # 同时生成两个包
```

环境尚未安装时，也可使用 `./build.sh --install assembleRelease`。依赖已完整缓存后，可附加 `--offline` 离线构建。

| 类型 | 输出位置 |
| --- | --- |
| Debug | `app/build/outputs/apk/debug/app-debug.apk` |
| Release | `app/build/outputs/apk/release/app-release.apk` |

**默认执行 `./build.sh` 不会更新 Release APK。** 安装前请确认文件类型和更新时间，避免把旧 Release 包当成新包安装。

构建完成后，`build.sh` 会打印 APK 的绝对路径、文件时间和 SHA-256。若任务全部显示 `UP-TO-DATE`，说明输入没有变化，Gradle 复用已有 APK，文件时间不会更新；版本号也不会自动递增，由 `app/build.gradle` 中的 `versionCode` 和 `versionName` 决定。

需要强制重新执行打包任务时，可使用：

```bash
./build.sh assembleRelease --rerun-tasks
```

签名配置位于 `app/build.gradle`。自行分发时应使用自己的签名；覆盖更新同一应用需要保持签名一致。


## B 手机设置

按手机实际提供的选项允许自启动、后台运行、后台弹出界面和锁屏显示，并检查电池优化限制。在“小助手 → 设置”中确认通知监听已开启，在“权限检查”中确认后台弹出界面权限。通知监听用于识别钉钉打卡通知及网易邮箱大师通知（包含“打卡”、“检测running”、“唤醒小助手”）；辅助操作需要对应无障碍权限。

打开小助手后，应用会在后台进程启动带常驻通知的前台服务并维持云端 WebSocket 长连接。Android 13 及以上首次启动时请允许通知权限；退到桌面后确认通知“小助手正在保持云端长连接”仍在。安装更新或重启手机后先打开一次小助手。该服务只能降低进程被清理的概率，强行停止应用后需手动重新打开。

应用可请求亮屏和解除非安全锁屏，但无法自动绕过密码、图案等身份验证。不同品牌和系统版本的后台限制不同，需在目标手机实测。

已由使用者验证：荣耀 90 Pro、MagicOS 9、无锁屏密码且允许相关后台权限时，可以接收指令并从熄屏状态打开钉钉。此结果不代表所有设备都能稳定执行。

使用钉钉极速打卡时，还需确保已登录、考勤时段及位置等条件满足要求。

## 云端 WebSocket 长连接与超时邮件唤醒

B 手机运行小助手的前台服务时，会自动根据 `heartbeat.local.properties` 中的云端地址推导 `/ws/device`（`http` 对应 `ws`，`https` 对应 `wss`），与云服务器建立 WebSocket 长连接并每 30~40 秒发送心跳。同时启用防休眠加固：`WifiLock`、`ConnectivityManager.NetworkCallback` 网络恢复自动重连，以及每 3 分钟的 `AlarmManager` 巡检（`KeepAliveAlarmReceiver`，兼容 Android Doze）；若长连接断开，会指数退避重连并在巡检时回退 HTTP `/api/heartbeat` 报备。

在云端为 `autoding.service` 安装依赖（包含 `flask-sock`）并配置环境变量 `HEARTBEAT_TOKEN`（使用足够长的随机字符串）后重启服务。Android 项目根目录复制 `heartbeat.local.properties.example` 为 `heartbeat.local.properties`，填写云端 `/api/heartbeat` 的完整 URL 和同一个令牌，然后重新构建并安装 B 手机的 APK。令牌会进入 APK，请只私下分发；建议通过 HTTPS/WSS 反向代理访问云端（Nginx 需放行 `/ws/device` 的 WebSocket Upgrade）。未配置 URL 或令牌时，云端连接功能保持关闭。

云端接口支持 `WS /ws/device`（实时长连接，优先）以及兼容旧版的 `POST /api/heartbeat` / `POST /api/command/ack`（请求头 `X-Heartbeat-Token`）；网页通过 `GET /api/heartbeat` 查看实时连接状态。

每次 WebSocket 握手的 `hello` 消息还会报告 `connect_reason`（如网络恢复、看门狗、邮件唤醒或自动退避重试），供云端“断线与重连记录”显示恢复方式。云端在连接中断时记录断线，在收到新的握手或 HTTP 备用心跳时记录恢复。

- **实时指令下发与离线唤醒**：网页点击“打开钉钉”或“查看电量”，或定时任务触发时，若 WebSocket 在线则秒级推送到手机并即时回传结果；若设备离线（或超过 60 秒未响应），云端会自动发送主题为**“唤醒小助手”**的邮件拉起应用重连，重连后立即执行排队中的指令并返回回执（10 分钟未响应则标记为超时，不再自动发送“打卡”邮件；网页上的“发送打卡邮件”保留作为手动备用）。
- **平时超时自动邮件唤醒**：云服务器检测到手机长连接离线超过 3 分钟后，也会自动发送“唤醒小助手”邮件（默认 30 分钟冷却、单次断线最多发 3 次）让小助手重连云端（不会误打开钉钉）。网页设备卡片也支持手动点击“唤醒设备”。

> 前台服务、WebSocket 与防休眠巡检只能显著提升稳定性，仍无法保证极端厂商杀进程下永不断联；回执也只表示系统接受了打开页面请求，不代表实际打卡成功。

## 邮箱通知

在 **B 的“设置 → 邮箱设置”** 中填写：

- 发件邮箱：自己的 163 邮箱完整地址。
- 授权码：该发件邮箱开启 SMTP 服务后生成的授权码，**不是邮箱登录密码**。
- 收件邮箱：接收通知的邮箱，可与发件邮箱相同，也可使用其他邮箱服务。

点击“保存”，再点击“发送测试邮件”，确认收件箱或垃圾箱中能收到测试邮件。

当前发件服务器固定为 `smtp.163.com`，端口 `465`，使用 SSL。B 手机直接通过 SMTP 发信，不经过任何第三方中转。

测试邮件、运行确认回复和识别到的打卡通知均可能触发邮件。打卡成功邮件依赖通知监听及代码能识别的钉钉通知，未收到邮件不能直接判定打卡失败。

## 邮件通知指令

B 安装并登录网易邮箱大师，允许它显示新邮件通知，同时为小助手开启通知监听权限。向 B 的邮箱发送一封**主题恰好为“打卡”**的测试邮件。小助手只检查网易邮箱大师通知中显示主题的文字是否恰好为“打卡”；发件人姓名、邮箱地址和邮件正文都不参与判断。匹配后会尝试亮屏、打开小助手，再打开钉钉。

测试后在“小助手 → 设置 → 查看运行诊断”查看“最近邮件通知”和“最近执行进度”。如果网易邮箱大师没有发出通知，小助手就不会收到邮件指令；通知预览隐藏主题或格式变化时也可能无法匹配。

任何发件人只要让 B 的网易邮箱大师显示主题为“打卡”的通知，都可能触发此操作。此方式依赖网易邮箱大师及时同步和 Android 允许后台打开界面，不能保证息屏或长时间闲置后每次都执行。邮件通知指令**不读取邮箱收件箱**，与上文小助手使用 163 SMTP 发送反馈邮件是两项独立功能。

### 一键检测 B 是否处理邮件

在“设置 → 邮件运行检测”页面，填写 **B 上网易邮箱大师接收邮件的邮箱地址**，点击“发送‘检测running’测试邮件”。发信使用在“邮箱设置”中保存的 163 发件邮箱和 SMTP 授权码。

B 的网易邮箱大师显示主题恰好为“检测running”的新邮件通知后，小助手会用 B 的邮箱设置向其收件邮箱发送主题为“小助手运行确认”的回复，正文包含 B 的处理时间。此指令也不检查发件人。“运行确认”只能说明 B 在该时间收到并处理了通知、SMTP 发信成功；未收到回复可能是邮件未同步、通知监听未触发、应用被系统限制或发信失败。可在 B 的“查看运行诊断”中查看“最近邮件通知”。

## 来电唤醒

在 B 的“小助手 → 设置”中打开“来电响铃时唤醒小助手并重连”，并允许读取电话状态。B 有任意来电响铃时，小助手会立即拉起保活服务并重连云端 WebSocket（不会打开钉钉，不受拉起钉钉时段限制，全天可用），无需接通，也不读取来电号码或通话记录。第一次测试时请确认开关已勾选，再拨打电话；可在“查看运行诊断”中查看“最近来电触发”和“最近云端连接/报备”。

任意来电（包括骚扰电话）都可能触发唤醒重连，应用不会接听或挂断电话。它不依赖 Wi-Fi 即可由蜂窝来电信令唤醒进程，但如果系统强行停止应用或权限被收回，仍可能无法执行。云端 WebSocket 和邮件通知指令继续独立工作。

### Desktop icon launch
DingTalk launch requests now use the enabled BaseAccessibilityService to return Home and click the exact DingTalk icon text. Keep the icon on the current home screen, keep the phone unlocked, and enable accessibility. Missing icons or unavailable accessibility stop the request and are recorded in runtime diagnostics. Existing launch windows still apply. A cloud acknowledgement confirms request submission, not a successful icon click or attendance.

Launch windows are configurable via Web GET/POST /api/launch-windows (session + CSRF). Persist launch_windows.json on server. WS welcome/pong/policy and HTTP heartbeat responses include launch_windows as minute-of-day pairs (inclusive, overnight supported). Updated APK caches policy in filesDir/launch_windows.json across processes; defaults apply until first sync. Requires updated APK; server save is not confirmation of device application.

DingTalk notifications: Android notification listener queues non-summary DingTalk title/text/post time and SHA-256 event ID in private preferences (200 pending), uploads via POST /api/device/notifications with X-Heartbeat-Token, retries every 60s while listener process runs. Server deduplicates and persists 500 items in device_notifications.json. GET requires browser login; Web refreshes every 5s. Includes chat notifications, not only attendance. Requires notification access and updated APK. Preserve runtime data on deployment.
