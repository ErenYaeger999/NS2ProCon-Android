# 从源码构建

需要 JDK 21、Android SDK 和带 Cargo 的稳定版 Rust。项目提供 Gradle 9.3.1 Wrapper，已记录发行包 SHA-256。首次构建需要网络下载 Gradle 与依赖。

| 工具 | 版本 |
| --- | --- |
| Android SDK | compileSdk / targetSdk 36，minSdk 30 |
| Android Build Tools | 36.0.0 |
| Android Gradle Plugin | 9.1.1，内置 Kotlin |
| Compose 编译器插件 | 2.2.10 |
| Android NDK | 28.2.13676358 |
| CMake | 3.22.1 |
| Rust | 本次验证使用 1.100.1，编译主机 JNI 库及四种 Android 目标 |

将 `JAVA_HOME` 指向 JDK，`ANDROID_HOME` 指向 SDK。在 SDK Manager 或 `sdkmanager` 中安装以下组件，并阅读、接受适用的许可。

```sh
sdkmanager "platform-tools" "platforms;android-36" "build-tools;36.0.0" "ndk;28.2.13676358" "cmake;3.22.1"
```

安装主机 Rust 工具链，再添加目标并下载锁定的 JNI 依赖。Windows 主机也需有对应工具链的链接器。工程已经包含 Windows 版使用的核心快照，Gradle 负责调用 NDK 链接 Android 动态库。

```sh
rustup target add aarch64-linux-android armv7-linux-androideabi i686-linux-android x86_64-linux-android
cargo fetch --manifest-path native/bridge/Cargo.toml --locked
cargo test --manifest-path native/NS2ProCore/Cargo.toml --locked
```

## 构建与检查

从仓库根目录执行。Windows PowerShell 使用 `.\gradlew.bat`，Linux 和 macOS 使用 `./gradlew`。

```sh
./gradlew :verifyCore :protocol:test :app:assembleDebug :app:lintDebug
```

- 调试 APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。
- JVM 测试报告位于 `protocol/build/reports/tests/test/index.html`。
- Windows 也可运行 `.\verify.ps1`，自动检查测试结果、签名、对齐、包名、SDK、四种 ABI 和许可文件。依赖缓存齐全后可加 `-Offline`。

### 内置安装包与配对库

`:app:prepareSetup` 在首次构建时按 [app/build.gradle.kts](../app/build.gradle.kts) 中固定的地址和 SHA-256 下载原版 Shizuku 13.6.0、libadb-android、spake2-android、Conscrypt 和 Bouncy Castle。缓存位于 `.gradle/controller-setup`。离线构建前须备齐这些文件及常规 Gradle 和 Cargo 依赖。更换版本需同时核对签名、安装路径、许可、四种 ABI 和验包脚本。对应的[第三方声明](../app/src/main/assets/Setup-NOTICES.txt)随 APK 打包。

应用使用系统安装器，需要 `REQUEST_INSTALL_PACKAGES`，用户主动点击后才会请求允许安装。此构建面向直接分发 APK。安装后不会替换已有的 Shizuku。无线调试客户端只连接本机回环地址，只运行经签名和路径检查的 Shizuku 启动程序。客户端使用 libadb-android 自带的 TLS 行为，不能将此路径扩展为连接任意主机。

### Windows 安卓手柄助手

先运行 `.\\gradlew.bat :app:prepareSetup`，再用 Windows PowerShell 执行 `.\\tools\\build-helper.ps1`。输出为 `work/NS2ProCon-Android-Helper.exe`。它使用系统 .NET Framework，内置同一份原版安装包。优先使用已安装的 Android SDK。缺少工具时先提示[阅读和接受许可](https://developer.android.com/studio/terms)，再下载校验过的 [Google 平台工具](https://developer.android.com/tools/releases/platform-tools)。

只连接一台已授权的 USB 设备。助手跳过已运行的服务，遇到不匹配的已安装版本会保留原应用。传入 `--check` 仅检查本地依赖、内置安装包、已安装版本、启动路径和运行状态，全部通过时退出码为 0。

## 发布构建

```sh
./gradlew :protocol:test :app:assembleRelease :app:lintRelease
```

输出为 `app/build/outputs/apk/release/app-release-unsigned.apk`。请使用自己的签名密钥并按 [Android 签名文档](https://developer.android.com/studio/publish/app-signing)完成签名。在 Windows 上可以运行 `.\verify.ps1 -ReleaseApk <已签名的APK路径>`，使用已有 JVM 测试报告检查发布包。签名密钥不会随仓库分发。

## 模块与测试入口

- [protocol](../protocol/src/main/kotlin/io/github/ns2pro/protocol) 管理会话状态、背键录入、超时和 DSU。JVM 测试加载主机版 JNI 库。
- [Rust 共享核心](../native/NS2ProCore) 处理报告、左右合并、校准、映射、体感和震动编码。[JNI 桥](../native/bridge) 处理安卓数据格式。更新 Cargo 依赖后，用 PowerShell 运行 `./native/update-notices.ps1` 刷新许可。详细设计见[接入说明](android-core.md)。
- [app](../app/src/main/kotlin/io/github/ns2pro/android) 管理 Compose、蓝牙 GATT、前台服务和可选的 Shizuku 输出。[pad.c](../app/src/main/cpp/pad.c) 仅处理 uinput 设备与力反馈。
- [androidTest](../app/src/androidTest) 包含独立布局检查和跨应用接收页。运行布局检查会重启目标进程。若主应用正连接手柄，请使用独立测试包名。

```sh
./gradlew -PisolatedLayout=true :app:assembleDebug :app:assembleDebugAndroidTest
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w io.github.ns2pro.android.preview.test/io.github.ns2pro.android.LayoutCheck
```

测试在私有显示窗口中渲染手机和平板布局，图片写入目标应用缓存，文件名以 `layout-` 开头。使用 `adb shell run-as io.github.ns2pro.android.preview ls cache` 查看文件列表。测试完成后可卸载两个临时包 `io.github.ns2pro.android.preview.test` 和 `io.github.ns2pro.android.preview`。发布构建应移除 `-PisolatedLayout=true` 参数。

已安装同签名调试版并授权 Shizuku 的设备还可以验证系统手柄。用默认包名构建并安装 Debug 和 AndroidTest 两个 APK。先断开手柄，打开 Shizuku 管理器确认服务正在运行。以下测试会重启目标进程，在前台创建并释放一个中立手柄。按键和六轴样本只发往临时的本机 DSU 端口。

```sh
adb shell am instrument -w -e coreOnly true -e verifyPad true io.github.ns2pro.android.test/io.github.ns2pro.android.LayoutCheck
```

可额外传入 `-e verifyTls true` 验证 Android Keystore 与本机 TLS 握手。`-e verifyReply true` 需要已安装官方 Shizuku 并允许通知，用无效文本验证重发和取消，不与系统配对。只有机主主动参与时才单独运行 `-e verifyPair true`，这会打开开发者设置并等待机主在通知中输入配对码，成功后系统会记住连接器的本机调试授权。

通过时返回 `INSTRUMENTATION_CODE: -1`，并分别列出协议和系统手柄结果。去掉 `-e coreOnly true` 可一并生成布局截图。
