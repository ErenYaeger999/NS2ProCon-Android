# NS2ProCon Android

用蓝牙把 **Nintendo Switch 2 Pro 手柄** 连到 Android 手机或平板。可以直接检查按键和摇杆，用 Shizuku 让安卓游戏识别系统手柄，或通过 DSU 向模拟器发送按键和六轴体感。

**[下载最新版 APK](https://github.com/ErenYaeger999/NS2ProCon-Android/releases/latest)**　·　[安装与连接](#安装与连接)　·　[常见问题](#常见问题)　·　[Windows 版](https://github.com/ErenYaeger999/NS2ProCon)

<p align="center">
  <img src="docs/images/phone.png" width="21%" alt="手机竖屏的连接总览，包含本机测试、安卓游戏和模拟器三个入口">
  &nbsp;
  <img src="docs/images/controller.png" width="75%" alt="平板横屏的手柄测试，包含手柄示意图、实时输入和按键映射">
  <br><sub>v0.3.1 · 手机与平板布局预览，截图为未连接状态</sub>
</p>

## 我该选哪种方式？

| 你想做什么 | 在首页点哪里 | 需要什么 |
| --- | --- | --- |
| 检查按键、背键、摇杆漂移、震动或体感 | **本机测试** | 只需蓝牙，无需 Root 或 Shizuku |
| 玩支持外接手柄的安卓游戏 | **安卓游戏** | Shizuku 授权，系统允许创建虚拟手柄 |
| 在支持 DSU / Cemuhook 的模拟器中使用按键、摇杆或体感 | **模拟器 DSU** | 在同一台设备上配置模拟器，无需 Shizuku |

**蓝牙连上后，先看右上角的状态。**「仅本机测试」表示只有 NS2ProCon 收到输入。「游戏手柄就绪」表示 Android 已识别系统手柄，可以切到游戏。只支持触屏的游戏无法通过本应用模拟点击。

## 安装与连接

适用于 Android 11 及以上版本，需要设备支持蓝牙 LE。当前主要在联想 TB323FU 平板（Android 16）上测试。其他机型、系统和游戏的兼容性可能不同。

1. 打开 [Releases](https://github.com/ErenYaeger999/NS2ProCon-Android/releases)，在 **Assets** 中下载以 `.apk` 结尾的文件并安装。一个安装包包含 arm64-v8a、armeabi-v7a、x86 和 x86_64。
2. 打开蓝牙，拔掉手柄 USB 线，点「连接手柄」。Android 12 及以上允许「附近的设备」。Android 11 需要定位权限并打开系统定位。通知权限可选。
3. **长按手柄顶部充电口旁的 SYNC 小圆键**，直到指示灯循环闪烁。无需在系统蓝牙设置中手动配对。
4. 当「累计报告」持续增加时，打开「手柄测试」，按下 A、拨动双摇杆，确认按键高亮和轨迹随操作变化。

> 若装过同包名的本地 Debug 版，签名不同会阻止覆盖安装。请先记下按键映射和校准设置，再卸载调试版并安装发布版。卸载会清除应用数据。首次安装可忽略此提示。

## 在安卓游戏中使用

[Shizuku](https://shizuku.rikka.app/zh-hans/introduction/) 是一个权限工具。NS2ProCon 借助它创建 Android 系统手柄，让支持外接手柄的游戏收到输入。使用无线调试或电脑 ADB 启动时无需 Root。

1. 在「安卓游戏」查看当前步骤。未安装时，点「打开 Shizuku 官网下载」，从[官方渠道](https://shizuku.rikka.app/zh-hans/download/)安装。若选择 GitHub Release，在附件中找 APK。
2. 打开 Shizuku，按[启动教程](https://shizuku.rikka.app/zh-hans/guide/setup/)使用无线调试或电脑启动服务。设备重启后，请检查服务是否仍在运行。
3. 返回 NS2ProCon，点「请求 Shizuku 授权」。确认弹窗中的应用名称后决定是否允许。可以随时在 Shizuku 中撤销授权。
4. 连接实体手柄，点「启用游戏手柄」。看到绿色「游戏手柄已就绪」后，保持应用在后台运行，进入游戏。如果游戏要求选择设备，选 **NS2ProCon Virtual Pad**。

虚拟手柄仅在本次连接中启用。断开后会移除，再次连接时需要重新启用。部分系统会拒绝访问 `/dev/uinput`，此时仍可使用本机测试和 DSU。

<details>
<summary>查看 Shizuku 安装和授权引导</summary>

![Shizuku 未安装时的三步引导](docs/images/shizuku.png)

</details>

## 在模拟器中使用 DSU

[DSU / Cemuhook](https://v1993.github.io/cemuhook-protocol/) 是模拟器读取手柄数据的协议。NS2ProCon 在本机提供数据，模拟器主动连接。DSU 不会创建系统手柄。

1. 若需要体感，先断开手柄，在「设置与诊断」中启用六轴，重新连接后到「手柄测试 → 六轴」静置校准约两秒。
2. 打开「模拟器 DSU」，点「开启 DSU」。在模拟器的输入设置里添加 DSU 或 Cemuhook 数据源。

   | 服务器地址 | UDP 端口 | 手柄槽位 |
   | --- | --- | --- |
   | `127.0.0.1` | `26760` | `0`（第一只手柄） |

3. 返回应用查看客户端数量。大于 0 表示有应用订阅了输入。如果同时启用系统手柄，请避免给同一按键绑定两种输入来源。

DSU 默认关闭，只监听本机回环地址。开启后，同一设备上的其他应用也可以订阅手柄数据。用完可在原页关闭。

<details>
<summary>查看模拟器设置页</summary>

![DSU 地址、端口和手柄槽位](docs/images/dsu.png)

</details>

## 按键映射与手感

- **GL / GR 背键**　分别选择目标或点「按键录入」。松开所有按键后，单独按下并松开目标键。支持 16 个目标，两枚背键可绑定同一个键。录入时暂停对外输出。
- **ABXY 布局**　「按字母」保留 A → A，「按位置」将 A 映射到 B。背键跟随布局。HOME、截图和 C 键只做检测。
- **双摇杆死区**　默认 6%，可调范围 0–30%。测试页红点表示原始位置，黑圈表示死区处理后的输出。
- **震动**　可分左右侧和高低频测试。「测试系统震动回传」需要系统开放手柄震动，游戏还需要支持力反馈。

<details>
<summary>查看背键和布局设置</summary>

![GL、GR 背键设置和两种 ABXY 布局](docs/images/mapping.png)

</details>

## 常见问题

**已经连上，游戏为什么没反应？**

确认状态为「游戏手柄就绪」，在「安卓游戏」检查「Android 收到的输入」。有些游戏只在启动时查找手柄，可以先启用手柄，再重新进入游戏。

**连接中断了怎么办？**

意外断开后默认最多重新搜索三次。让同一只手柄重新进入 SYNC 状态。若仍无法连接，在「设置与诊断」查看最近事件，并确认蓝牙权限没有被撤销。

**会改动手柄或主机上的设置吗？**

映射和校准设置保存在 Android 设备上。应用不会写入手柄固件、闪存或主机配对资料。原主机配对保留情况仍需在更多设备上验证。

## 测试、反馈与开发

- [v0.3.1 验证范围](docs/testing.md) · [从源码构建](docs/build.md) · [协议与技术参考](docs/references.md)
- [提交问题](https://github.com/ErenYaeger999/NS2ProCon-Android/issues) 时，请说明 Android 版本、设备型号、手柄固件、应用版本、使用的输入方式和复现步骤。截图或日志请遮盖蓝牙地址、序列号等个人信息。

## 许可与致谢

本项目由 [ErenYaeger999 / NS2ProCon](https://github.com/ErenYaeger999/NS2ProCon) 的 Windows 版移植而来，使用 Kotlin、Jetpack Compose 和小型 NDK 辅助层。感谢原项目、[joycon2android](https://github.com/JoeGeC/joycon2android)、[Shizuku](https://github.com/RikkaApps/Shizuku) 及手柄协议研究者。各项目的具体用途、图形素材来源和许可见[参考与致谢](docs/references.md)。

项目代码采用 [MIT 许可证](LICENSE)。第三方组件、标志及商标归各自权利人所有。本项目是独立工具，与任天堂无隶属关系。
