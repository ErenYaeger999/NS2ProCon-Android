# 从源码构建

需要 JDK 21 和 Android SDK。项目提供 Gradle 9.3.1 Wrapper，已记录发行包 SHA-256。首次构建需要网络下载 Gradle 与依赖。

| 工具 | 版本 |
| --- | --- |
| Android SDK | compileSdk / targetSdk 36，minSdk 30 |
| Android Build Tools | 36.0.0 |
| Android Gradle Plugin | 9.1.1，内置 Kotlin |
| Compose 编译器插件 | 2.2.10 |
| Android NDK | 28.2.13676358 |
| CMake | 3.22.1 |

将 `JAVA_HOME` 指向 JDK，`ANDROID_HOME` 指向 SDK。在 SDK Manager 或 `sdkmanager` 中安装以下组件，并阅读、接受适用的许可。

```sh
sdkmanager "platform-tools" "platforms;android-36" "build-tools;36.0.0" "ndk;28.2.13676358" "cmake;3.22.1"
```

## 构建与检查

从仓库根目录执行。Windows PowerShell 使用 `.\gradlew.bat`，Linux 和 macOS 使用 `./gradlew`。

```sh
./gradlew :protocol:test :app:assembleDebug :app:lintDebug
```

- 调试 APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。
- JVM 测试报告位于 `protocol/build/reports/tests/test/index.html`。
- Windows 也可运行 `.\verify.ps1`，自动检查测试结果、签名、对齐、包名、SDK、四种 ABI 和许可文件。依赖缓存齐全后可加 `-Offline`。

## 发布构建

```sh
./gradlew :protocol:test :app:assembleRelease :app:lintRelease
```

输出为 `app/build/outputs/apk/release/app-release-unsigned.apk`。请使用自己的签名密钥并按 [Android 签名文档](https://developer.android.com/studio/publish/app-signing)完成签名。在 Windows 上可以运行 `.\verify.ps1 -ReleaseApk <已签名的APK路径>`，使用已有 JVM 测试报告检查发布包。签名密钥不会随仓库分发。

## 模块与测试入口

- [protocol](../protocol/src/main/kotlin/io/github/ns2pro/protocol) 是纯 Kotlin 模块，处理报告解析、映射、录入、超时、震动编码、体感和 DSU。
- [app](../app/src/main/kotlin/io/github/ns2pro/android) 管理 Compose、蓝牙 GATT、前台服务和可选的 Shizuku 输出。[pad.c](../app/src/main/cpp/pad.c) 仅处理 uinput 设备与力反馈。
- [androidTest](../app/src/androidTest) 包含独立布局检查和跨应用接收页。运行布局检查会重启目标进程。若主应用正连接手柄，请使用独立测试包名。

```sh
./gradlew -PisolatedLayout=true :app:assembleDebug :app:assembleDebugAndroidTest
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w io.github.ns2pro.android.preview.test/io.github.ns2pro.android.LayoutCheck
```

测试在私有显示窗口中渲染手机和平板布局，图片写入目标应用缓存，文件名以 `layout-` 开头。使用 `adb shell run-as io.github.ns2pro.android.preview ls cache` 查看文件列表。测试完成后可卸载两个临时包 `io.github.ns2pro.android.preview.test` 和 `io.github.ns2pro.android.preview`。发布构建应移除 `-PisolatedLayout=true` 参数。
