# 红果助手

适配国内版红果免费短剧 `com.phoenix.read` `7.4.7.32`（`74732`）的 LSPosed 模块，包含广告过滤、播放偏好和界面设置。

源码、安装包和后续更新统一放在 [Xposed／LSPosed 模块合集](https://github.com/LeonardoNorskog/xposed-modules)。

## 构建

使用 JDK 17 和 Android SDK Platform 37。设置 `JAVA_HOME` 和 `ANDROID_HOME` 后运行以下命令。

```sh
./gradlew :app:assembleDebug :app:lintDebug
```

本机调试 APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。

从 `0.1.25` 起，GitHub Releases 使用 Release 构建。

```sh
./gradlew :app:assembleRelease :app:lintRelease
```

发布 APK 位于 `app/build/outputs/apk/release/app-release.apk`。Release 关闭调试，沿用旧版的签名证书和包名，已安装的 Debug 版可覆盖升级。Release 构建会核对本机构建密钥的证书。迁移构建环境时，请一起迁移原密钥库，并将其保存在 Git 仓库之外。

## GitHub 更新

从 `0.1.22` 起，红果助手直接读取合集中的公开版本信息，下载无需登录或令牌。新版界面的入口在「关于 → 检查更新」，旧版在「版本与更新」。发现新版时点「下载并安装」。首次从助手发起安装时，Android 会要求开启安装应用的权限，之后由系统安装器确认覆盖安装。

从 `0.1.29` 起，App 通过公开清单检查更新，并使用 GitHub Release 附件直链下载。从 `0.1.34` 起，检查更新和更新说明使用暖橙色弹窗。GitHub Raw 无法读取时，通过 jsDelivr 读取同一份公开清单。发现新版时「浏览器下载」打开对应 APK，检查失败时打开合集的发布列表。

更早的版本可从 [合集发布页](https://github.com/LeonardoNorskog/xposed-modules/releases) 下载 APK 并覆盖安装一次。助手在打开系统安装器前校验安装包大小、SHA-256、包名、版本和签名。

## Root Pixel 测试

1. 确认设备运行支持 libxposed API 102 的框架。Pixel 使用 LSPosed `2.2.2 (7958)`，红果版本号为 `7.4.7.32`。
2. 安装模块 APK。在框架管理器里启用 **红果助手**，作用域勾选 **红果免费短剧**。
3. 强制停止红果并重新打开。之后从系统桌面打开 **红果助手**。主页显示模块连接、红果适配版本和模块总开关。切换模块总开关后重开红果，原有各项设置会保留。隐藏桌面图标后，可在 LSPosed 的模块列表长按红果助手，选择「模块设置」。各类广告开关位于「设置 → 广告过滤」，运行日志位于「关于 → 诊断」。开屏广告过滤默认关闭，可单独启用。旧版本的开关状态会在升级后首次启动红果时读入。
4. 在推荐页上下滑动，检查普通推荐是否正常播放，并核对信息流日志。在横屏和竖屏分别验证自动切集和手动选集。做中插对照时用同一部剧和同一集数范围。
5. 助手的「界面」分组可以独立控制商城入口和播放器备案水印。商城开关保存后回到红果即可显隐，其余入口由红果重新均分。备案水印开关保存后重启红果，作用于播放器叠加的备案文字和随附的 AI 图标。两个开关默认开启。
6. 「打开剧集时默认清屏」在打开剧集播放页时读取设置。可以在播放器里手动退出清屏，继续切集会沿用手动选择。可另外启用「清屏时暂停后显示控件」，在剧集播放页暂停时临时恢复原生控件，继续播放时自动回到清屏。「清屏时显示弹幕」默认关闭，开启后在支持弹幕的竖屏剧集里切集或重新进入清屏即可看到弹幕。横屏全屏播放使用红果自己的弹幕开关。
7. 「播放」里的默认倍速和画质在下一次播放选择时读取。画质仅在剧集提供且红果支持的档位中选择，离线播放沿用红果的画质。开启「按剧记忆播放设置」后，播放器里手动选择的倍速、画质和清屏状态会按剧集保存在本机。
8. 「剧集互动控件」可调整体透明度，也可分别隐藏或单独调节收藏、评论、点赞和分享。打开竖屏剧集后，切回助手修改，再返回当前播放页查看。
9. 「配置备份」用系统文件选择器导出或导入 JSON 设置。导入时先显示将更改的项目。备份包含助手设置，按剧记忆和日志留在本机。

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
| `SUMMARY installed=13/13` | 广告过滤、界面和播放偏好的十三项规则已挂载 |
| `SKIP_REQUEST splash-ad` | 已让本次开屏广告请求走红果的无广告分支 |
| `APPLY default-speed` / `MANUAL default-speed` | 已返回设定的初始倍速，或播放器接管了手动倍速 |
| `REMEMBERED default-speed` / `REMEMBERED default-quality` / `REMEMBERED default-clear-screen` | 已采用该剧保存的播放设置 |
| `SELECT default-quality` / `PRELOAD default-quality` | 播放或预加载的原生画质选择已采用助手设置的档位 |
| `HIDE bottom-mall` / `RESTORE bottom-mall` | 已隐藏或恢复底栏商城入口 |
| `SHOW pause-clear-screen` / `RESTORE pause-clear-screen` | 清屏时已显示暂停控件，或续播时已恢复清屏 |
| `SHOW clear-screen-danmaku` | 当前竖屏剧集的清屏弹幕渲染层已显示 |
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

每个命中类型记录前五次，之后每一百次记录一次。规则仅在 `com.phoenix.read` 主进程及 `74732` 上启用。应用侧拦截两个专用布尔判断。SDK 侧仅匹配 `PORTRAIT_INSTREAM` 和 `LANDSCAPE_INSTREAM`，返回该版本 SDK 自己使用的 `SWITCH_DISABLED` 结果。

