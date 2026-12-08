# Xposed／LSPosed 模块合集

在这里维护模块源码并发布 APK。安装包可直接从 GitHub Releases 下载。

| 模块 | 适配 | 源码 | 下载 |
| --- | --- | --- | --- |
| 红果助手 | 红果免费短剧 7.4.7.32，LSPosed API 102 | [源码与说明](modules/hongguo-assistant/) | [发布记录](https://github.com/LeonardoNorskog/xposed-modules/releases) |
| 车点点 | 车来了 7.7.2（439），LSPosed API 102 | [源码与说明](modules/chelaile-cleanui/) | [首发安装包](https://github.com/LeonardoNorskog/xposed-modules/releases/tag/chelaile-cleanui-v1.1.5) |

红果助手 `0.1.22` 起支持 App 内更新。新版入口在「关于 → 检查更新」，旧版在「版本与更新」。较早的版本可从上表下载 APK 并覆盖安装一次，历史版本也可在发布记录中下载。

## 共享界面

新模块的独立设置界面统一从 [LSPosed 模块模板](templates/lsp-module/) 起步。模板与红果助手使用同一个 [共享 Android UI 库](shared/module-ui/)，复用「主页 / 设置 / 关于」、浮动底栏动画、玻璃卡片、开关和选择面板。模块只需在自己的资源里覆盖 `module_ui_accent` 就能换色。

## 开发与发布

- 每个模块在 `modules/<模块标识>/` 下维护源码和构建说明。新增模块时，在上表补上对应入口。
- 各模块使用独立的 `<模块标识>-v<版本>` 标签，同一模块保持 APK 签名一致，并递增 Android `versionCode`。
- 如果模块支持应用内更新，先发布 APK，再更新 `updates/<模块标识>.json`。清单记录 `version`、APK 的字节数 `size`、小写十六进制 `sha256` 和发布说明 `notes`。
