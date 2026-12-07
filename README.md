# Xposed／LSPosed 模块合集

在这里维护模块源码并发布 APK。安装包可直接从 GitHub Releases 下载。

| 模块 | 适配 | 源码 | 下载 |
| --- | --- | --- | --- |
| 红果助手 | 红果免费短剧 7.4.7.32，LSPosed API 102 | [源码与说明](modules/hongguo-assistant/) | [发布记录](https://github.com/LeonardoNorskog/xposed-modules/releases?q=hongguo-assistant&expanded=true) |

红果助手 `0.1.20` 起可在 App 的「版本与更新」里直接检查和下载。较早的版本可以从上表下载 APK 并覆盖安装一次。[迁移前的版本记录](https://github.com/LeonardoNorskog/hongguo-assistant/releases)仍可访问。

## 开发与发布

- 每个模块在 `modules/<模块标识>/` 下维护源码和构建说明。新增模块时，在上表补上对应入口。
- 各模块使用独立的 `<模块标识>-v<版本>` 标签，同一模块保持 APK 签名一致，并递增 Android `versionCode`。
- 如果模块支持应用内更新，先发布 APK，再更新 `updates/<模块标识>.json`。红果助手的清单记录 `version`、APK 的字节数 `size`、小写十六进制 `sha256` 和发布说明 `notes`。
