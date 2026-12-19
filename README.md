# PadFlow

Android 平板上的原生自由窗口实验，使用 Android 任务与 SurfaceControl 实现拖动、缩放和停靠。独立项目，非小米官方软件。当前验证目标为 MI PAD 4（clover）上的 Android 17 / API 37、Trebuchet 与系统界面。

## 使用

- 打开 PadFlow 点选支持调整大小的应用，或在桌面应用抽屉长按应用图标选择「小窗打开」。最近任务的单应用卡片可点「小窗」，也可长按缩略图拖到目标区域。
- 拖动顶部三点移窗，点按三点打开窗口菜单。拖向角落可变为迷你窗；甩向侧边收纳，向内拉出恢复。迷你窗单击还原、双击全屏。
- 按住左下或右下角调整大小。支持自由布局的应用可斜拉到 9:16、3:4、4:3，拉回即可取消吸附。底部中柄快速上甩关闭，下拉可预览全屏。
- 在支持调整大小的全屏应用中，点按或向内拉右侧短柄。侧边栏支持搜索；点应用居中开窗，向左拖出约 64 dp 出现落点预览，松手开窗，拉回可取消。预览是请求位置，系统或多窗避让可能调整它。
- 上述全屏应用仍在小窗下方可见时，右侧短柄可继续拉出。迷你窗和侧签停靠会避开短柄；旋转或空间变化时，短柄会让位，放不下时暂时隐藏。桌面不显示该短柄。
- 全屏应用持有焦点时，长按侧栏中的另一个应用，选择分屏方向或置顶。小窗持有焦点时只提供置顶操作。方向以系统提供的分屏轴为准。只在原应用仍可用时配对，不能与自己分屏。侧栏打开超过 90 秒或屏幕转向后，请重新拉出。
- 解锁后，在刚弹出的悬浮通知中间向下拉，横幅会稍微拉伸，超过阈值即可开窗，也可短距离向下快甩。普通点击、横划和通知列表滚动仍由系统处理。没有横幅时，展开通知栏，长按通知点「小窗」。
- 新开第 2–4 个普通窗时，尝试利用空位或联动平移，不缩小应用。空间不足仍可重叠，此时尽量露出其他窗口的三点。单纯切换焦点不重新排窗。
- 键盘弹出时，焦点窗口、下方手柄、迷你窗和侧栏短柄会临时让位。兼容的系统会把位置变化和键盘动画一起提交，其他情况单独更新。调整的是可见区域，不是在应用中自动滚动到光标。键盘打开时旋转屏幕，普通窗位置仍可能变化。
- 只支持当前用户、由通知应用自身创建的活动型操作，不接管全屏提醒和分组摘要。模块不读取消息正文，不主动清除通知。应用或系统仍可能选择全屏启动。
- 最近任务卡片可跟随匹配的桌面窗口动画。桌面任务栏、分屏与手势入口取决于宿主 ROM。不同桌面、SystemUI 和固定方向应用不保证兼容。

## 环境与构建

需要 JDK 17 或 21、Android SDK Platform 36 和可用的 Gradle 依赖源。首次构建通过 Gradle Wrapper 下载 Gradle 8.11.1 和相应依赖。Windows 使用 `gradlew.bat`。

```sh
git clone https://github.com/E7G/PadFlow-Open.git
cd PadFlow-Open
./gradlew :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease
```

产物在 `app/build/outputs/apk/release/`，默认未签名。开发调试可运行 `:app:assembleDebug`。自行签名，不要提交密钥。应用启动器最低 API 36；**小窗模块只在 API 37 的指定进程加载**。使用 LSPosed 时启用系统界面（`com.android.systemui`），桌面相关功能另启用 Trebuchet（`com.android.launcher3`），重新加载宿主后生效。不要同时启用其他接管同一窗口的小窗模块。宿主异常时停用本模块并重启。

## 源码导航

- `app/src/main/java/dev/e7g/padflow/`：`ShellEntry` 是模块入口，`Picker` 是应用选择器，`TaskWindow` 管理任务和触摸生命周期。
- `Motion`、`ResizeGrid`、`VeilPose` 处理几何、回弹与遮罩；`EdgeSlots` 管理迷你窗与侧签。
- `app/src/test/java/dev/e7g/padflow/`：纯 JVM 回归测试。通过单元测试不等于所有 ROM 均可正常运行。

报告问题请附 ROM / API、屏幕方向、触发步骤、预期与实际结果。请勿上传含个人内容、设备标识、账号信息的日志或截图。

## 许可证

Copyright 2026 E7G

PadFlow 的原创代码采用 [Apache License 2.0](LICENSE)。Gradle Wrapper 保留原许可与声明，见 [GRADLE-LICENSE.txt](GRADLE-LICENSE.txt) 和 [GRADLE-NOTICE.txt](GRADLE-NOTICE.txt)。Xposed API 仅作为编译依赖。
