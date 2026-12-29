# PadFlow

在 Android 平板上，把正在用的应用缩成小窗，拖到边缘收好，需要时再点回来。PadFlow 操作的是系统任务，不是应用截图。它是独立开发的实验项目，非小米官方软件。

[**观看高清演示 · 24 秒**](media/padflow.mp4) · [使用指南](GUIDE.md) · [版本记录](CHANGELOG.md) · [构建](#环境与构建)

[![PadFlow 操作示意：从侧栏打开手记和音乐，将两窗收纳到右边，单独还原并缩成迷你窗](media/preview.gif)](media/padflow.mp4)

**演示说明**　手记、音乐和背景均为自制示例。窗口轨迹由 0.383.2 的 `SideTap`、`Motion` 和 `CloseTrack` 计算，触点和画面为演示绘制。没有使用个人录屏或音频。MP4 为 1080p / 60 fps，动图为精简预览；视频帧率不代表真机性能。

## 上手

当前验证环境是 **MI PAD 4（clover）· Android 17 / API 37 · Trebuchet**。应用选择器最低支持 API 36，但不等于小窗模块能在该系统加载。

1. 安装自行构建并签名的 APK。在 LSPosed 中启用 PadFlow，作用域选「系统界面」(`com.android.systemui`) 和 Trebuchet (`com.android.launcher3`)。不要同时启用其他接管同一窗口的小窗模块。
2. 重启设备，打开支持调整大小的全屏应用。轻点右侧短柄，选择另一个应用。也可在最近任务中点卡片上方的应用图标，选「小窗」。
3. 想隐藏侧栏或全屏顶部三点，在 PadFlow →「入口设置」里修改并点「完成」。如果宿主异常，停用模块并重启。

## 常用手势

| 想做什么 | 怎么操作 |
| --- | --- |
| 并排使用两个应用 | 横屏打开第一个小窗，再从侧栏点另一个应用。空间足够时，原窗口会让位。 |
| 移动或收纳 | 拖动顶部三点移窗。继续拖到边缘并向外甩，窗口会收成侧签。点侧签还原。 |
| 缩放或变成迷你窗 | 拖动任一下角调整大小，向内缩到迷你状态后松手停靠。点迷你窗恢复。 |
| 全屏或关闭 | 从底部中柄下拉预览全屏，快速上甩关闭。 |
| 从全屏快速开窗 | 从底部中央短斜滑，看到左上或右上区域选中后松手。拖回中间可取消。 |
| 从通知开窗 | 解锁后从支持的悬浮通知中间向下拉。并非所有通知或应用都支持。 |

## 0.383.2 的双窗修复

- 划掉还原的小窗时，另一枚侧签留在原处，仍可点开。
- 两个窗口让位后重新确认圆角。还原时，圆角与缩放使用同一帧的数据。
- 侧栏连开两窗后，上滑回桌面以实际收起的全屏任务查找桌面图标。找不到时使用系统默认动画，不借用小窗图标。

在上述设备上已横屏测试双窗让位、交替收纳和还原、单窗关闭、无对应桌面图标时回桌面。尚未验证所有应用、已有对应快捷方式时的落点或高负载表现。更多操作见[使用指南](GUIDE.md)。

## 环境与构建

需要 JDK 17 或 21、Android SDK Platform 36 和可用的 Gradle 依赖源。首次构建通过 Gradle Wrapper 下载 Gradle 8.11.1 和相应依赖。Windows 使用 `gradlew.bat`。

```sh
git clone https://github.com/E7G/PadFlow-Open.git
cd PadFlow-Open
./gradlew :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease
```

产物在 `app/build/outputs/apk/release/`，默认未签名。开发调试可运行 `:app:assembleDebug`。自行签名，不要提交密钥。

Release 不嵌入当前 Git 提交号。比较两次构建时，请使用相同版本的源码和工具链，对比未签名的 `app/build/outputs/apk/release/app-release-unsigned.apk`；签名后的文件包含额外签名数据。

## 源码导航

- `app/src/main/java/dev/e7g/padflow/`：`ShellEntry` 是模块入口，`Picker` 是应用选择器，`TaskWindow` 管理任务和触摸生命周期。
- `Motion`、`ResizeGrid`、`VeilPose` 处理几何、回弹与遮罩；`EdgeSlots` 管理迷你窗与侧签。
- `app/src/test/java/dev/e7g/padflow/`：纯 JVM 回归测试。通过单元测试不等于所有 ROM 均可正常运行。

报告问题请附 ROM / API、屏幕方向、触发步骤、预期与实际结果。请勿上传含个人内容、设备标识、账号信息的日志或截图。

## 许可证

Copyright 2026 E7G

PadFlow 的原创代码采用 [Apache License 2.0](LICENSE)。Gradle Wrapper 保留原许可与声明，见 [GRADLE-LICENSE.txt](GRADLE-LICENSE.txt) 和 [GRADLE-NOTICE.txt](GRADLE-NOTICE.txt)。Xposed API 仅作为编译依赖。
