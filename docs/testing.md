# Android 验证范围

## v0.4.0

本轮实测使用调试版和联想 TB323FU 平板（Android 16，arm64-v8a）。发布包单独进行签名、文件和构建检查，平板保留调试版及已有配对。

发布 APK 的包名为 `io.github.ns2pro.android`，versionCode 为 6。与 v0.3.1 的发布证书一致。已验证 APK v3 签名、16 KiB ZIP 对齐、四种 ABI 的原生库和内置 Shizuku 的 SHA-256。Release 构建已关闭调试。

| 范围 | 已验证 |
| --- | --- |
| 真实 Joy-Con 2 | 左右两只同时连接。左侧 0x07，右侧切至 FD2，MTU 512。合并后观察到约 66–67 次更新/秒。左侧电量和右侧切换前的电量均为 80% |
| 真实系统手柄 | Shizuku 创建一个 NS2ProCon Virtual Pad。Android 报告 GAMEPAD、JOYSTICK、VIBRATOR。观察到双摇杆四个轴、面键和左右肩键事件。主动断开后虚拟设备和蓝牙服务均已移除 |
| 设备上回放 | 在平板上通过 ARM64 JNI 解码 Pro 和 Joy-Con 2 样本，向本机 UDP 客户端验证 DSU 槽位 0 的按键、扳机、体感和超时释放。独立检查中立虚拟设备的创建和回收 |
| 自动测试 | 13 项 Rust 测试和 34 项使用主机 JNI 的 JVM 测试。覆盖校准、短包、错序、单边断流、左右合并、背键、六轴切换、分侧震动及会话隔离 |
| 引导与通知 | 核对内置 Shizuku 的包名、版本、签名、文件摘要和系统安装 URI。平板上通过 Android Keystore 的本机 TLS 1.3 握手。在真实通知中提交非数字测试文本，确认生成新的单次回复操作并能取消。机主随后使用系统配对码完成首次配对，连接器成功建立本机无线调试连接并确认 Shizuku 已就绪 |
| Windows 助手 | `--check` 只读核对 USB 设备、内置和已装 Shizuku 的摘要、启动文件与服务状态 |
| 界面 | 通过平板私有显示窗口检查手机竖屏和平板横屏。双电量、按键高亮、安装、启动与授权步骤使用样本输入和模拟权限状态 |

平板已装有运行中的 Shizuku，实测期间保留了原有服务和授权。配对后关闭无线调试，确认服务仍在运行。未验证新设备从零安装、重启后通过无线调试启动或电脑助手冷启动。

Debug 和 Release Lint 均报告 libadb-android 3.1.1 中两处 `TrustAllX509TrustManager` 警告。调试客户端固定连接 `127.0.0.1`，并限制可执行的启动程序。该库未校验对端证书，无线启动仍属实验功能。也可选择 USB 助手或自行启动 Shizuku。

合并更新率包含两侧触发的有效状态更新，不能作为单侧蓝牙回报率。还需复测真实 Pro 手柄、游戏内震动手感、实际模拟器中的 DSU 体感方向、意外掉线重连和长时间后台运行。发布 APK 的校验值见 [v0.4.0 发布页](https://github.com/ErenYaeger999/NS2ProCon-Android/releases/tag/v0.4.0)。

## v0.3.1 历史记录

### 构建结果

- 包名 `io.github.ns2pro.android`，版本号 0.3.1，versionCode 5。最低 Android 11，目标 Android 16。
- 执行 `:protocol:test :app:assembleRelease :app:lintRelease`，26 项 JVM 测试通过，Release Lint 未报告问题。
- 发布 APK 关闭调试，使用 APK Signature Scheme v3 签名，已通过 `apksigner verify` 和 `zipalign -c -P 16 4`。已核对 4 种 ABI 的原生库和两份项目许可。
- 发布证书 SHA-256 为 `BC23FCB3796BE98F9D801476D07F96112C0A1FD65A8D835AF24C008152F95FB4`。每个 APK 自身的 SHA-256 见 [Release 附件](https://github.com/ErenYaeger999/NS2ProCon-Android/releases/tag/v0.3.1)。

### 哪些功能已在设备上验证？

以下记录来自联想 TB323FU（Android 16）上的开发版本。正式签名的 v0.3.1 APK 做了构建与文件校验，未在该设备上覆盖已安装的调试版。

| 范围 | 实际观察 | 版本 |
| --- | --- | --- |
| 蓝牙与输入 | 实连 Switch 2 Pro，MTU 512。收到 0x09 报告、方向键、GL、摇杆、电量及手柄校准数据 | 0.1.0 |
| 直接震动 | 左侧、右侧、三连均有实际震感 | 0.1.0 |
| DSU | 本机 UDP 客户端收到 35 份连续有效数据，CRC 正确 | 0.1.0 |
| 体感 | 0x05 / FD2 通道产生真实角速度和加速度读数 | 0.2.0 |
| Shizuku 系统手柄 | 使用 Shizuku 13.6.0 授权后，Android 识别出 GAMEPAD 和 JOYSTICK。应用检查 12 个按键及 6 个轴，收到系统回送的按键与摇杆事件。切到其他应用后，设备仍在线 | 0.3.0 |
| 界面引导 | 在平板私有显示窗口内检查 3040 × 1904 和 1080 × 2400 两种布局，模拟 Shizuku 未安装、未启动、待授权、手动管理授权和已授权状态 | 0.3.1 |

## 测试覆盖与限制

[自动化测试](../protocol/src/test/kotlin/io/github/ns2pro/protocol)覆盖短包及错误报文、摇杆边界、背键组合释放、过期回调、短按、校准、震动编码、DSU 回环和输出状态切换。合成输入测试无法衡量实际蓝牙延迟。

以下项目仍需更多实测。

- 不同厂商系统的 BLE 行为、意外断线恢复、长时间息屏、权限撤销及原主机配对保留。
- 实际游戏中的按键兼容、热插拔和 FF_RUMBLE 回传。Android 声明支持震动，并不保证每个游戏都会发送效果。
- 各模拟器的 DSU 适配、体感方向及校准精度。手机窄屏是模拟尺寸，仍需独立手机验证。

如果你在其他设备上测试，欢迎在 [Issues](https://github.com/ErenYaeger999/NS2ProCon-Android/issues) 中附上设备型号、系统版本、游戏或模拟器版本、输入方式和复现步骤。请先遮盖设备标识和蓝牙地址。
