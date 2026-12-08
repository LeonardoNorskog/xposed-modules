# 车点点

适配车来了 `com.ygkj.chelaile.standard` 7.7.2（439）和 libxposed API 102。设置界面使用仓库的 [共享 UI 库](../../shared/module-ui/)，可以从桌面或 LSPosed 的「模块设置」打开。

在框架中启用模块并勾选「车来了」。在设置页可以独立控制去广告、隐藏底栏「发现」、隐藏线路详情底部推荐和隐藏意见反馈。四项默认开启，改动在彻底关闭并重新打开车来了后生效。

主页的「隐藏桌面图标」立即生效。隐藏后可通过 LSPosed 的「模块设置」打开同一界面并恢复图标。

使用 JDK 17 和 Android SDK 37，从仓库根目录运行以下命令构建测试包。

```sh
./modules/hongguo-assistant/gradlew -p modules/chelaile-cleanui :app:assembleDebug
```

发布时构建 `:app:assembleRelease`。发布包关闭调试，并核对本地密钥库的签名证书，以便覆盖安装此前分发的模块。密钥库保存在仓库外。

## GitHub 更新

「关于 → 检查更新」优先从 GitHub Raw 读取公开的 `updates/chelaile-cleanui.json`，读取失败时通过 jsDelivr 读取同一份清单。APK 从 GitHub Releases 直链下载。浏览器入口在找到新版时打开对应 APK，检查失败或备用清单显示暂无新版时打开仓库的发布列表。检查和下载均无需 REST API 或令牌。

发布时先为同签名 APK 建立 `chelaile-cleanui-v<版本>` 标签和发布页，添加 `chelaile-cleanui-<版本>.apk` 附件，再提交清单。清单使用 `version`、`size`（字节）、`sha256`（小写十六进制）和可选的 `notes`。
