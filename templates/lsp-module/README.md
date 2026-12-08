# LSPosed 模块模板

模板包含一个可运行的独立设置 App、API 102 模块入口和三个页面。蓝色来自 App 自己覆盖的 `module_ui_accent`。示例开关与底部单选面板会保存说明的显示状态和长度。

## 构建模板

从仓库根目录运行以下命令。环境要求为 JDK 17 和 Android SDK 37。

```sh
./modules/hongguo-assistant/gradlew -p templates/lsp-module :app:assembleDebug
```

安装包在 `templates/lsp-module/app/build/outputs/apk/debug/app-debug.apk`。

## 开始写新模块

```sh
mkdir -p modules/my-module/app
cp templates/lsp-module/{settings.gradle.kts,gradle.properties} modules/my-module/
cp -R templates/lsp-module/app/{build.gradle.kts,src} modules/my-module/app/
```

1. 在新模块中替换 `local.xposed.sample`，同步修改 `namespace`、`applicationId`、Java 包名和 `META-INF/xposed/java_init.list`。按新包名移动 Java 源文件，替换 `scope.list` 里的目标应用包名。
2. 在资源里设置模块名称、图标和 `module_ui_accent`。默认的三页布局、组件和动画来自共享库。
3. 将示例设置换成模块自己的功能，在模块入口接入对应逻辑。按需在关于页添加该模块的更新入口与发布地址。
4. 用 `./modules/hongguo-assistant/gradlew -p modules/my-module :app:assembleDebug` 构建测试包。发布时为该模块配置长期签名并独立发布。
