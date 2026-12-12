# v0.3.1 验证范围

## 构建结果

- 包名 `io.github.ns2pro.android`，版本号 0.3.1，versionCode 5。最低 Android 11，目标 Android 16。
- 执行 `:protocol:test :app:assembleRelease :app:lintRelease`，26 项 JVM 测试通过，Release Lint 未报告问题。
- 发布 APK 关闭调试，使用 APK Signature Scheme v3 签名，已通过 `apksigner verify` 和 `zipalign -c -P 16 4`。已核对 4 种 ABI 的原生库和两份项目许可。
- 发布证书 SHA-256 为 `BC23FCB3796BE98F9D801476D07F96112C0A1FD65A8D835AF24C008152F95FB4`。每个 APK 自身的 SHA-256 见 [Release 附件](https://github.com/ErenYaeger999/NS2ProCon-Android/releases/tag/v0.3.1)。

## 哪些功能已在设备上验证？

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
