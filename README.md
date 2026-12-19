# NS2ProCon Android

把 **Switch 2 Pro** 或 **左右两只 Joy-Con 2** 连到 Android 手机和平板。支持本机测试、Shizuku 系统手柄和 DSU 模拟器转发。

**[下载安卓 APK · v0.4.0](https://github.com/ErenYaeger999/NS2ProCon-Android/releases/download/v0.4.0/NS2ProCon-Android-v0.4.0.apk)**　·　[最新发布](https://github.com/ErenYaeger999/NS2ProCon-Android/releases/latest)　·　[安装与连接](#安装与连接)　·　[常见问题](#常见问题)　·　[Windows 版](https://github.com/ErenYaeger999/NS2ProCon)

<p align="center">
  <img src="docs/images/phone.png" width="21%" alt="手机竖屏的连接总览，包含本机测试、安卓游戏引导和模拟器入口">
  &nbsp;
  <img src="docs/images/joycon2.png" width="75%" alt="平板上的 Joy-Con 2 左右合并入口">
  <br><sub>v0.4.0 · 手机与平板布局预览，截图为未连接状态</sub>
</p>

## 我该选哪种方式？

| 你想做什么 | 在首页点哪里 | 需要什么 |
| --- | --- | --- |
| 检查按键、背键、摇杆漂移、震动或体感 | **本机测试** | 只需蓝牙，无需 Root 或 Shizuku |
| 玩支持外接手柄的安卓游戏 | **连接手柄**，跟随首页提示 | 已内置 Shizuku 安装包，需确认授权并允许创建虚拟手柄 |
| 在支持 DSU / Cemuhook 的模拟器中使用按键、摇杆或体感 | **模拟器 DSU** | 在同一台设备上配置模拟器，无需 Shizuku |

看到「游戏手柄就绪」即可进入游戏。「蓝牙已连接」表示连接器收到了输入，还需在首页启用游戏手柄。仅支持触屏的游戏无法通过本应用模拟点击。

## 安装与连接

适用于 Android 11 及以上版本，需要设备支持蓝牙 LE。当前主要在联想 TB323FU 平板（Android 16）上测试。其他机型、系统和游戏的兼容性可能不同。

1. 在安卓设备上[下载并安装 APK](https://github.com/ErenYaeger999/NS2ProCon-Android/releases/download/v0.4.0/NS2ProCon-Android-v0.4.0.apk)。从 v0.3.1 正式版升级可直接覆盖安装。一个安装包包含 arm64-v8a、armeabi-v7a、x86 和 x86_64。
2. 打开蓝牙，在「连接总览」选择手柄类型。Android 12 及以上需要「附近的设备」权限。Android 11 需要定位权限并打开系统定位。
3. 让手柄进入配对状态，点「连接手柄」，无需在系统蓝牙里手动配对。

   | 手柄 | 如何进入配对状态 |
   | --- | --- |
   | **Switch 2 Pro** | 拔下 USB 线，长按顶部充电口旁的 SYNC 小圆键，直到指示灯滚动 |
   | **Joy-Con 2 · 左右合并** | 取下左右手柄，分别长按内侧 SL 和 SR 之间的 SYNC 键，直到两边都滚灯 |

4. 玩安卓游戏请继续看首页的下一步。只想测试按键，直接打开「本机测试」。Joy-Con 2 仅支持左右合成一名玩家。

> 若装过同包名的本地 Debug 版，签名不同会阻止覆盖安装。请先记下按键映射和校准设置，再卸载调试版并安装发布版。卸载会清除应用数据，换签后需重新授权和配对。首次安装可忽略此提示。

## 在安卓游戏中使用

**全程跟着首页操作**，已完成的步骤会自动跳过。无需 Root，也无需另找 Shizuku 安装包。

1. **安装 Shizuku**　点首页按钮，按系统提示允许安装、确认安装，完成后回到连接器。安装包来自 [Shizuku 官方发布页](https://github.com/RikkaApps/Shizuku/releases/tag/v13.6.0)。
2. **配对并启动**　连上 Wi-Fi，允许通知。在开发者选项中打开「无线调试」，点「使用配对码配对设备」。保持弹窗打开，下拉通知栏，在 NS2ProCon 的通知中输入 6 位配对码。连接器会尝试启动 Shizuku。
3. **授权并启用**　允许 NS2ProCon 使用 Shizuku。已授权时点「启用游戏手柄」。看到「游戏手柄就绪」后，保持连接器在后台运行。游戏要求选择设备时选 **NS2ProCon Virtual Pad**。

不方便无线配对时，可用 [Windows 安卓手柄助手](https://github.com/ErenYaeger999/NS2ProCon-Android/releases/download/v0.4.0/NS2ProCon-Android-Helper.exe)。用 USB 数据线连接一台打开 USB 调试的设备，确认电脑授权，点「一键准备 Shizuku」。完成后回到安卓端确认授权。助手未做 Windows 代码签名，可在[发布页](https://github.com/ErenYaeger999/NS2ProCon-Android/releases/tag/v0.4.0)核对 SHA-256。

<details>
<summary>配对失败、重启设备或撤销授权</summary>

- 输错后看新的通知。超时可点「重发配对通知」。也能在「设置与诊断 → 安卓游戏 → 无线配对」主动发起。找不到开发者选项时，参阅[官方启动说明](https://shizuku.rikka.app/zh-hans/guide/setup/)。
- 配对会给连接器本机调试权限。仅在自己信任的设备和网络上操作，配对码只填在本机通知里。启动成功后可以关闭无线调试。可在无线调试的已配对设备中忘记 NS2ProCon，在 Shizuku 中撤销应用授权。
- 重启手机可能需要重新打开无线调试，点「启动 Shizuku」。断开手柄会移除虚拟设备，下次连接需重新启用。
- 服务响应超时时先打开一次 Shizuku，再回连接器重试。部分系统限制访问 `/dev/uinput`，仍可使用本机测试和 DSU。

![内置 Shizuku 安装引导，使用样本输入展示](docs/images/shizuku.png)

</details>

## 在模拟器中使用 DSU

[DSU / Cemuhook](https://v1993.github.io/cemuhook-protocol/) 是模拟器读取手柄数据的协议。NS2ProCon 在本机提供数据，模拟器主动连接。DSU 不会创建系统手柄。

1. 若需要体感，先断开手柄，在「设置与诊断」中启用六轴，重新连接后到「手柄测试 → 六轴」静置校准约两秒。Joy-Con 2 使用右手柄的六轴，校准时将右手柄放平。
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

- **Joy-Con 2**　两侧的 SL / SR 分别输出 L / R，左右电量独立显示。切换到 FD2 后，右侧保留最近一次电量读数。
- **Pro 的 GL / GR 背键**　分别选择目标或点「按键录入」。松开所有按键后，单独按下并松开目标键。支持 16 个目标，两枚背键可绑定同一个键。录入时暂停对外输出。
- **ABXY 布局**　「按字母」保留 A → A，「按位置」将 A 映射到 B。背键跟随布局。HOME、截图和 C 键只做检测。
- **双摇杆死区**　默认 6%，可调范围 0–30%。测试页红点表示原始位置，黑圈表示死区处理后的输出。
- **震动**　可分左右侧和高低频测试。「测试系统震动回传」需要系统开放手柄震动，游戏还需要支持力反馈。

<details>
<summary>查看背键和布局设置</summary>

![GL、GR 背键设置和两种 ABXY 布局](docs/images/mapping.png)

</details>

## 常见问题

**已经连上，游戏为什么没反应？**

确认状态为「游戏手柄就绪」，在首页检查「Android 收到的输入」。有些游戏只在启动时查找手柄，可以先启用手柄，再重新进入游戏。

**连接中断了怎么办？**

意外断开后默认最多重新搜索三次。让原手柄重新进入 SYNC 状态，Joy-Con 2 需要两只都重新滚灯。若平板只发现一只，请检查另一只是否被电脑或主机连走。若仍无法连接，在「设置与诊断」查看最近事件，并确认蓝牙权限没有被撤销。

**会改动手柄或主机上的设置吗？**

映射和校准设置保存在 Android 设备上。应用不会写入手柄固件、闪存或主机配对资料。原主机配对保留情况仍需在更多设备上验证。

## 测试、反馈与开发

- [真机验证范围](docs/testing.md) · [共享核心与连接设计](docs/android-core.md) · [从源码构建](docs/build.md) · [协议与技术参考](docs/references.md)
- [提交问题](https://github.com/ErenYaeger999/NS2ProCon-Android/issues) 时，请说明 Android 版本、设备型号、手柄固件、应用版本、使用的输入方式和复现步骤。截图或日志请遮盖蓝牙地址、序列号等个人信息。

## 许可与致谢

本项目由 [ErenYaeger999 / NS2ProCon](https://github.com/ErenYaeger999/NS2ProCon) 的 Windows 版移植而来，与 Windows 版共享 Rust 协议核心，使用 Kotlin、Jetpack Compose 和 NDK。感谢原项目、[joycon2android](https://github.com/JoeGeC/joycon2android)、[Shizuku](https://github.com/RikkaApps/Shizuku) 及手柄协议研究者。各项目的具体用途、图形素材来源和许可见[参考与致谢](docs/references.md)。

项目代码采用 [MIT 许可证](LICENSE)。第三方组件、标志及商标归各自权利人所有。本项目是独立工具，与任天堂无隶属关系。
