# 红果助手

适配国内版红果免费短剧 `com.phoenix.read` `7.4.7.32`（`74732`）的 LSPosed 模块，包含广告过滤、底栏商城隐藏、播放器备案水印隐藏和打开剧集时默认清屏。

## 构建

使用 JDK 17 和 Android SDK Platform 37。设置 `JAVA_HOME` 和 `ANDROID_HOME` 后运行以下命令。

```sh
./gradlew :app:assembleDebug :app:lintDebug
```

模块 APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。

## GitHub 更新

助手从私有仓库的 GitHub Releases 检查并下载更新。首次使用时，在 GitHub 创建细粒度个人访问令牌，只选 `LeonardoNorskog/hongguo-assistant` 仓库并授予 `Contents: Read-only`。在助手的「版本与更新 → GitHub 授权」填入令牌。令牌经 Android Keystore 加密后保存在手机内，可在同一入口清除或更换。

配置授权后，打开助手会定期检查，也可以点「检查更新」。发现新版时点「下载并安装」。首次安装时 Android 会要求为红果助手开启安装应用的权限，之后由系统安装器确认覆盖安装。

使用 `vX.Y.Z` 发布标签，上传名为 `HongguoAssistant-X.Y.Z.apk` 的构建产物。后续发布沿用相同签名，递增 `versionCode`。助手在打开系统安装器前校验发布附件的 SHA-256、包名、版本和签名。

## Root Pixel 测试

1. 确认设备运行支持 libxposed API 102 的框架，例如 Vector 2.2，并确认红果版本号为 `7.4.7.32`。
2. 安装模块 APK。在框架管理器里启用 **红果助手**，作用域勾选 **红果免费短剧**。
3. 强制停止红果并重新打开。点推荐页或播放器的分享按钮，在「不感兴趣」那排工具中点 **红果助手**。同排有「下载」和「投屏」时，助手入口位于两者之间。系统桌面图标也可以打开同一个设置页，可切换广告过滤总开关和三个子开关，也可查看最近的运行日志。首次安装默认开启过滤。旧版本的开关状态会在升级后首次启动红果时读入。
4. 在推荐页上下滑动，检查普通推荐是否正常播放，并核对信息流日志。在横屏和竖屏分别验证自动切集和手动选集。做中插对照时用同一部剧和同一集数范围。
5. 助手的「界面」分组可以独立控制商城入口和播放器备案水印。保存后重启红果。隐藏商城后由红果布局均分底栏。备案水印开关作用于播放器叠加的备案文字和随附的 AI 图标。两个开关默认开启。
6. 「打开剧集时默认清屏」默认开启。开启后，进入一部剧的播放页并开始播放时自动使用红果的清屏模式。可以在播放器里手动退出清屏，继续切集会沿用手动选择。更改助手里的开关后重启红果。

## ShizuPosed 配置和热重载

本地另外维护的 `ShizuPosed/` 基于上游 `1.5.1`。使用 JDK 21、Gradle 9.8.2 和 Android SDK Platform 37。将 JDK 21 的 `bin` 加入 `PATH` 后，在该目录运行以下命令。

```sh
gradle :app:testDebugUnitTest :app:assembleDebug
```

1. 安装调试版 ShizuPosed 和红果助手 `0.1.8`。在 ShizuPosed 启用红果助手，将官方红果显式加入作用域并启动红果。
2. 从桌面打开红果助手，可以通过 libxposed 远程配置更新过滤开关。切换推荐流开关后，在同一红果进程里检查 `PASS` 和 `BLOCK` 日志。配置保存在本机。模块界面可以写入配置，作用域内的宿主可以读取并订阅变更。
3. 测试模块代码热重载时，先让旧版初始化并看到 `RELOAD_READY`。保持红果运行，安装签名一致、`versionCode` 更高的模块 APK。在 **ShizuPosed → 红果助手模块详情 → 热重载模块** 里选中当前进程。用 PID 和 `RELOAD_OK` 确认切换。

当前热重载支持替换已有 Hook 的回调。新版需保留旧版的 Hook ID、目标方法、优先级及异常模式，并通过 libxposed 的热重载生命周期交接。新增或删除 Hook，以及升级签名或分包结构变更时，需要重启宿主。红果助手 `0.1.8` 起提供热重载基线。

```sh
adb shell am force-stop com.phoenix.read
adb logcat -v time -s HgMidroll:I ShizuPosed:I
```

| 日志 | 含义 |
| --- | --- |
| `LOAD process=...` | 框架已在进程中加载模块 |
| `READY bootstrap` | 已挂载应用启动入口 |
| `HOST version=7.4.7.32 code=74732` | 已确认宿主版本 |
| `SUMMARY installed=8/8` | 四个广告过滤入口和四个界面入口已挂载 |
| `SHOW share-settings` | 已生成带助手入口的分享工具列表 |
| `TAP share-settings id=... route=...` | 工具项收到点击，并记录此次点击的编号和分享面板路径 |
| `REQUEST share-settings id=...` | 已发出打开助手设置的请求 |
| `OPEN share-settings id=...` | 同一编号的请求已在助手设置页进入前台时确认 |
| `FAIL share-settings id=... reason=...` | 请求未能发出，原因见 `reason` |
| `HIDE bottom-mall` | 已隐藏底栏商城入口 |
| `HIDE player-record-overlay` | 已隐藏本次客户端叠加的备案提示 |
| `APPLY default-clear-screen` | 已为新打开的剧集启用红果自带的清屏模式 |
| `ORIGINAL_OFF app-portrait` / `ORIGINAL_OFF app-landscape` | 应用侧原判断返回关闭 |
| `BLOCK app-portrait` / `BLOCK app-landscape` | 应用侧原判断返回开启，模块将它改为关闭 |
| `BLOCK sdk-portrait` / `BLOCK sdk-landscape` | 模块为对应中插场景返回了 SDK 的关闭结果。此路径只记录替换动作 |
| `BLOCK recommendation-feed` | 已跳过一次推荐页广告调度入口 |
| `FEED_CACHE removed=N` | 本次从推荐流缓存移除的广告条数 |
| `PASS recommendation-feed filter_disabled` | 信息流过滤关闭后，已放行一次推荐页广告调度 |
| `SKIP` / `FALLBACK` | 规则未挂载或本次执行退回原逻辑，详情见同行日志 |
| `RELOAD_READY` | 当前进程已向 ShizuPosed 登记可热重载版本 |
| `RELOAD_OK` / `RELOAD_FAILED` | 新版回调已接管，或新版交接失败并保留旧回调 |

从 `0.1.15` 起，每次分享入口点击都会记录，用 `id` 匹配同一次点击的各条日志。其他计数类日志记录前五次，之后每一百次记录一次。运行日志保留最近 80 条，也可以用 `adb logcat` 实时抓取。规则仅在 `com.phoenix.read` 主进程及 `74732` 上启用。应用侧拦截两个专用布尔判断。SDK 侧仅匹配 `PORTRAIT_INSTREAM` 和 `LANDSCAPE_INSTREAM`，返回该版本 SDK 自己使用的 `SWITCH_DISABLED` 结果。

