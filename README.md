# PadFlow

**PadFlow 是一款以 Android 平板为主、也适配小米 MIX 2 的 LSPosed 小窗模块。** 它基于 Android 原生自由窗口，让你在全屏、小窗和迷你窗之间切换，保留正在使用的应用和当前进度。

交互参考澎湃 OS 的平板小窗。项目独立开发，非小米官方软件。

[兼容性](#兼容性) · [安装与启用](#安装与启用) · [使用指南](GUIDE.md) · [版本记录](CHANGELOG.md) · [源码构建](#源码构建)

## 核心功能

以下为平板功能。MIX 2 先看[手机用法](GUIDE.md#mix-2)。

- **随手开窗**：从底边向左上或右上短滑，让当前应用停靠到角落。也可以从最近任务菜单或悬浮通知开窗。
- **多窗并排**：从侧栏打开另一个应用。横屏空间足够时，已有小窗会自动让位；需要固定布局时可切换到系统分屏。
- **自由缩放**：拖动顶部三点移动窗口，拉任一底角调整大小。缩成迷你窗后，仍能看到应用画面。
- **贴边收纳**：把小窗甩向屏幕边缘，收成侧边图标。多个窗口可以分别收起，点哪个就还原哪个。

<p align="center">
  <a href="media/padflow.mp4"><img src="media/preview.gif" width="560" alt="PadFlow 操作预览：斜滑开窗、侧栏分屏、双窗收纳、缩放与通知并排"></a>
  <br>
  <a href="media/padflow.mp4">完整演示（3:44）</a> · <a href="GUIDE.md#演示索引">按功能查找</a> · 交互示意，非实机录屏
</p>

## 兼容性

- **实测环境**：小米平板 4（`clover`），Android 17 / API 37，Trebuchet 桌面。
- **手机适配**：小米 MIX 2（`chiron`），Android 15 / API 35，Launcher3 Quickstep。开启开发者选项「启用自由窗口」并重启。可从底边斜滑、最近任务菜单、横幅通知、全屏三点、侧栏或选择器开窗。[手机操作与限制](GUIDE.md#mix-2)
- **版本要求**：APK 最低 API 35。模块只在 API 37 或上述 MIX 2 环境加载，其他设备仅能尝试系统允许的选择器开窗。
- **适配范围**：手势和任务视图依赖桌面与系统界面的具体实现。其他 ROM 即使 API 相同，也不保证可用。分屏、多实例和通知开窗还取决于目标应用。

## 安装与启用

1. 按[源码构建](#源码构建)生成并签名 APK，安装到设备。停用会同时接管这些窗口的其他模块。
2. 在 LSPosed 中启用 **PadFlow**，勾选下面两个作用域，然后重启设备。下表为平板功能。

   | 作用域 | 包名 | 提供的功能 |
   | --- | --- | --- |
   | 系统界面 | `com.android.systemui` | 小窗手柄、侧栏、全屏三点、通知小窗 |
   | Trebuchet 桌面 | `com.android.launcher3` | 上滑开窗、最近任务菜单、图标长按、任务栏拖出 |

3. 打开一个支持调整大小的应用，轻点右侧短柄，点侧栏顶部的「转小窗」。也可进入最近任务，点卡片上方的应用图标，选择「小窗」。

在 **PadFlow → 入口设置** 中，可以分别控制侧边栏、全屏顶部三点，以及进入任务视图时是否保留可操作的悬浮窗。点「完成」保存，无需重启。

如果只有应用选择器可用，先核对 API 版本、作用域和当前默认桌面。若系统界面或桌面异常，请在 LSPosed 中停用 PadFlow 并重启。

## 常用手势

| 操作 | 手势 |
| --- | --- |
| 从全屏缩到角落 | 从底边中央斜向上滑，提示变绿后松手。拖回中间可取消。 |
| 从通知开窗 | 解锁后，从支持的悬浮通知中间下拉，或在通知列表点「小窗」。 |
| 还原或全屏 | 单击迷你窗还原，双击全屏。普通窗也可以从底部横条下拉全屏。 |
| 最小化或关闭 | 上甩迷你窗是最小化，可从最近任务找回。从普通窗的底部横条快速上甩则会关闭任务。 |

更多操作见[使用指南](GUIDE.md)。

## 项目进展

[MIX 2](GUIDE.md#mix-2) 从屏幕底部向左上或右上斜滑，看到「松手小窗」后松开即可开窗。轻点顶部三点可选全屏、迷你或关闭，按住可拖动。分屏在[全屏顶部三点](GUIDE.md#手机分屏)里。[0.549.0](CHANGELOG.md) 修复了竖屏小窗转到横屏后往里拖又弹回原大小的问题。

## 源码构建

需要 JDK 17 或 21、Android SDK Platform 36。项目使用 Gradle Wrapper，首次构建需下载依赖。Windows 请将 `./gradlew` 换成 `.\gradlew.bat`。

```sh
git clone https://github.com/E7G/PadFlow-Open.git
cd PadFlow-Open
./gradlew :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease
```

Release 产物为 `app/build/outputs/apk/release/app-release-unsigned.apk`，安装前需自行签名。开发调试可用 `:app:assembleDebug`。不要提交签名密钥。

Release 不嵌入 Git 提交号。复现构建时，请使用相同源码和工具链，对比签名前 APK 的 SHA-256。

## 参与开发

- [ShellEntry](app/src/main/java/dev/e7g/padflow/ShellEntry.java) 挂载系统界面和桌面入口，[Picker](app/src/main/java/dev/e7g/padflow/Picker.java) 提供应用选择器和侧栏。
- [TaskWindow](app/src/main/java/dev/e7g/padflow/TaskWindow.java) 管理任务与触摸，[Motion](app/src/main/java/dev/e7g/padflow/Motion.java) 处理拖动、缩放和回弹，[EdgeSlots](app/src/main/java/dev/e7g/padflow/EdgeSlots.java) 管理边缘停靠。
- [JVM 回归测试](app/src/test/java/dev/e7g/padflow/) 用于检查手势和布局逻辑。系统转场、触区与实际流畅度仍需在设备上验证。

[反馈问题](https://github.com/E7G/PadFlow-Open/issues)时，请附设备、ROM、API 版本、默认桌面、屏幕方向和复现步骤，并说明预期与实际结果。请勿上传个人通知、设备标识或未经脱敏的截图和日志。

## 许可证

Copyright 2026 E7G

PadFlow 的原创代码采用 [Apache License 2.0](LICENSE)。Gradle Wrapper 保留原许可与声明，见 [GRADLE-LICENSE.txt](GRADLE-LICENSE.txt) 和 [GRADLE-NOTICE.txt](GRADLE-NOTICE.txt)。Xposed API 仅作为编译依赖。
