# PadFlow

**PadFlow 是为 Android 平板设计的 LSPosed 小窗模块。** 从屏幕底边斜滑，把正在使用的应用缩到角落；需要更多空间时，拖到侧边收成图标。再点一下，就能接着操作原来的任务。

项目基于 Android 原生自由窗口，扩展系统界面与桌面，让全屏、小窗、迷你窗和贴边收纳之间的切换可以直接用手势完成。交互参考澎湃 OS 的平板小窗，独立开发，非小米官方软件。

[安装与启用](#安装与启用) · [使用指南](GUIDE.md) · [版本记录](CHANGELOG.md) · [源码构建](#源码构建)

## 能做什么

| 场景 | 操作 |
| --- | --- |
| 在当前应用旁打开另一个应用 | 轻点侧边短柄，从侧栏选择应用。横屏空间足够时，已有小窗会让位并排。 |
| 把当前应用缩到角落 | 从底边中央向左上或右上短滑，提示变绿后松手。拖回中间可取消。 |
| 临时查看一条通知 | 解锁后，从支持的悬浮通知中间向下拉，或在通知列表点「小窗」。 |
| 调整布局 | 拖动顶部三点移窗，拉左下角或右下角缩放。轻点三点可切换全屏、迷你窗或使用系统分屏。 |
| 暂时让出屏幕 | 向内缩成迷你窗，保留实时画面；或把窗口向侧边甩出，收成侧签。点一下即可还原。 |

**注意上甩的位置**：上甩迷你窗是最小化，可以从最近任务找回；从普通小窗的底部横条快速上甩则是关闭当前任务。想恢复全屏，可以从横条向下拉。

## 兼容性

- **实测环境**：小米平板 4（`clover`），Android 17 / API 37，Trebuchet 桌面。
- **版本要求**：APK 最低支持 API 36，但当前 LSPosed 模块只在 **API 37** 加载。仅安装 APK 可以使用应用选择器，能否打开自由窗口取决于系统。
- **适配范围**：手势和任务视图依赖桌面与系统界面的具体实现。其他 ROM 即使 API 相同，也不保证可用。分屏、多实例和通知开窗还取决于目标应用。

## 安装与启用

1. 按[源码构建](#源码构建)生成并签名 APK，安装到平板。停用会同时接管这些窗口的其他模块。
2. 在 LSPosed 中启用 **PadFlow**，勾选下面两个作用域，然后重启平板。

   | 作用域 | 包名 | 提供的功能 |
   | --- | --- | --- |
   | 系统界面 | `com.android.systemui` | 小窗手柄、侧栏、全屏三点、通知小窗 |
   | Trebuchet 桌面 | `com.android.launcher3` | 上滑开窗、最近任务菜单、图标长按、任务栏拖出 |

3. 打开一个支持调整大小的应用，轻点右侧短柄，点侧栏顶部的「转小窗」。也可进入最近任务，点卡片上方的应用图标，选择「小窗」。

在 **PadFlow → 入口设置** 中，可以分别控制侧边栏、全屏顶部三点，以及进入任务视图时是否保留可操作的悬浮窗。点「完成」保存，无需重启。

如果只有应用选择器可用，先核对 API 版本、作用域和当前默认桌面。若系统界面或桌面异常，请在 LSPosed 中停用 PadFlow 并重启。

## 项目进展

[0.383.2](CHANGELOG.md) 主要修复双窗收纳时另一枚侧签跳位、还原圆角不一致，以及连续从侧栏开窗后回桌面动画关联错应用的问题。快速切换时仍可能出现长帧。

更多操作见[使用指南](GUIDE.md)，也可查看[交互演示](GUIDE.md#演示索引)。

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
