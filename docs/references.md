# 参考与致谢

## 共享核心

v0.4.0 使用与 Windows v1.2.0 同源的 [NS2ProCore](../native/NS2ProCore)，通过 [Rust JNI 桥](../native/bridge) 接入 Kotlin。源码版本和校验值见[锁定清单](../native/NS2ProCore.lock.json)，APK 随附 [Rust 依赖的版权与许可](../app/src/main/assets/Rust-NOTICES.txt)。下表记录早期移植时参考的 Windows 实现。

## Windows 原版

Android 版基于 [ErenYaeger999 / NS2ProCon](https://github.com/ErenYaeger999/NS2ProCon) 移植。对照版本为 [9973611](https://github.com/ErenYaeger999/NS2ProCon/commit/99736112a024bab599b470e6b69f07484accead1)。感谢 ErenYaeger999 和 NS2ProCon 贡献者。项目根目录和 APK 资源中均保留 [MIT 许可与版权声明](../LICENSE)。

| 原版来源 | Android 版如何使用 |
| --- | --- |
| [ControllerProtocol](https://github.com/ErenYaeger999/NS2ProCon/blob/99736112a024bab599b470e6b69f07484accead1/src/NS2Pro.Core/ControllerProtocol.cs) · [InputStreamSession](https://github.com/ErenYaeger999/NS2ProCon/blob/99736112a024bab599b470e6b69f07484accead1/src/NS2Pro.Core/InputStreamSession.cs) | 对照广播筛选、输入报告、校准数据、超时及归零逻辑，以 Kotlin 实现 |
| [RearButtonMapping](https://github.com/ErenYaeger999/NS2ProCon/blob/99736112a024bab599b470e6b69f07484accead1/src/NS2Pro.Core/RearButtonMapping.cs) | 移植 GL / GR 目标、布局顺序和多来源按键释放规则 |
| [HapticProtocol](https://github.com/ErenYaeger999/NS2ProCon/blob/99736112a024bab599b470e6b69f07484accead1/src/NS2Pro.Core/HapticProtocol.cs) · [MotionProtocol](https://github.com/ErenYaeger999/NS2ProCon/blob/99736112a024bab599b470e6b69f07484accead1/src/NS2Pro.Core/MotionProtocol.cs) | 对照震动编码、六轴采样与坐标转换 |
| [ControllerInputPump](https://github.com/ErenYaeger999/NS2ProCon/blob/99736112a024bab599b470e6b69f07484accead1/src/NS2Pro.App/Services/ControllerInputPump.cs) · [核心测试](https://github.com/ErenYaeger999/NS2ProCon/tree/99736112a024bab599b470e6b69f07484accead1/tests/NS2Pro.Core.Tests) | 对照事件顺序、输入与显示刷新分离，移植部分录制向量和边界用例 |
| [ControllerFaceView](https://github.com/ErenYaeger999/NS2ProCon/blob/99736112a024bab599b470e6b69f07484accead1/src/NS2Pro.App/Controls/ControllerFaceView.cs) · [Switch2Mark](https://github.com/ErenYaeger999/NS2ProCon/blob/99736112a024bab599b470e6b69f07484accead1/src/NS2Pro.App/Controls/Switch2Mark.cs) · [App.svg](https://github.com/ErenYaeger999/NS2ProCon/blob/99736112a024bab599b470e6b69f07484accead1/src/NS2Pro.App/Assets/App.svg) | 复用手柄与标志的矢量路径、按键坐标和应用图标，在 Compose 和 Android Canvas 中绘制 |

系统输出层按 Android 输入设备接口实现。Android 包中不包含 Windows 驱动、虚拟 Xbox 客户端或桌面音频切换组件。

## 协议研究和技术资料

| 作者或项目 | 用途 |
| --- | --- |
| [JoeGeC / joycon2android](https://github.com/JoeGeC/joycon2android) 的[协议说明](https://github.com/JoeGeC/joycon2android/blob/main/docs/protocol.md)和[虚拟手柄说明](https://github.com/JoeGeC/joycon2android/blob/main/docs/virtual-gamepad.md) | 核对 Android 蓝牙和虚拟手柄方案。参考公开文档，未引入该项目的源码或二进制文件 |
| [ndeadly / switch2_controller_research](https://github.com/ndeadly/switch2_controller_research) | Windows 原版列出的广播、输入报告、校准和电源状态研究 |
| [ZX8592 / Switch2ProWirelessViiper](https://github.com/ZX8592/Switch2ProWirelessViiper) | Windows 原版有关 FD2 体感通道与报告布局的参考 |
| [SDL](https://github.com/libsdl-org/SDL) · [Jacques Gagnon / BlueRetro](https://github.com/darthcloud/BlueRetro) | Windows 原版有关手柄震动与体感坐标的研究来源 |
| [V1993 / Cemuhook protocol](https://v1993.github.io/cemuhook-protocol/) | DSU 报文、CRC、手柄槽位、订阅和输入数据布局 |
| [Linux 内核 uinput 文档](https://www.kernel.org/doc/html/latest/input/uinput.html) · [Android 手柄事件](https://developer.android.com/games/sdk/game-controller/controller-input) | 虚拟设备创建、按键及轴定义、Android 输入事件检查 |
| [Android 蓝牙权限](https://developer.android.com/develop/connectivity/bluetooth/bt-permissions) · [BLE 后台通信](https://developer.android.com/develop/connectivity/bluetooth/ble/background) · [前台服务类型](https://developer.android.com/develop/background-work/services/fgs/service-types) | 扫描、连接、权限与后台会话管理 |

## 依赖和许可

- [RikkaApps / Shizuku](https://github.com/RikkaApps/Shizuku) 的 [v13.6.0](https://github.com/RikkaApps/Shizuku/releases/tag/v13.6.0) 原版签名 APK 随包提供，经用户确认后独立安装。启动方式参考[官方启动器](https://github.com/RikkaApps/Shizuku/blob/master/manager/src/main/java/moe/shizuku/manager/starter/Starter.kt)。应用集成 [Shizuku API 和 Provider](https://github.com/RikkaApps/Shizuku-API) 13.1.5，使用 UserService 运行虚拟手柄辅助层，随 APK 附带 [MIT 许可](../app/src/main/assets/Shizuku-API-LICENSE.txt)。
- 本机无线配对使用 [libadb-android](https://github.com/MuntashirAkon/libadb-android)、[spake2-android](https://github.com/MuntashirAkon/spake2-java)、[Conscrypt](https://github.com/google/conscrypt) 和 [Bouncy Castle](https://www.bouncycastle.org/)。[随包许可与来源](../app/src/main/assets/Setup-NOTICES.txt)中列出了版本和重新构建方式。Windows 助手按需使用 [Google 平台工具](https://developer.android.com/tools/releases/platform-tools)。
- [Kotlin](https://github.com/JetBrains/kotlin)、[kotlinx.coroutines](https://github.com/Kotlin/kotlinx.coroutines)、[AndroidX 和 Jetpack Compose](https://android.googlesource.com/platform/frameworks/support/) 用于语言运行时、异步处理及界面。[Gradle](https://github.com/gradle/gradle) 用于构建。[JUnit 4](https://github.com/junit-team/junit4) 仅用于测试。版本见[应用依赖](../app/build.gradle.kts)和[协议模块](../protocol/build.gradle.kts)。
- 原版手柄示意图参考[任天堂手柄正面图](https://www.nintendo.com/hk/hardware/switch2/accessories/assets/img/top/controller_switcher_img01.png)，标志参考 [Wikimedia Commons 矢量资料](https://commons.wikimedia.org/wiki/File:Nintendo_Switch_2_logo_transparent_black.svg)。更完整的上游参考列表见 [Windows 版致谢](https://github.com/ErenYaeger999/NS2ProCon/blob/99736112a024bab599b470e6b69f07484accead1/README.md#许可证与致谢)。

Nintendo、Nintendo Switch 及相关标志的权利归各自权利人所有。项目使用这些名称和图形帮助用户识别兼容设备，并非任天堂官方产品。
