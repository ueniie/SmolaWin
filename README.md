# SmolaWin (LSPosed 自定义应用宽高 + 四周纯黑边零延迟防误触模块)

SmolaWin 是一款面向 **LSPosed (API 93+)** 的高性能 Android 模块，可让被勾选的应用按你设定的尺寸打开，四周以纯黑边填充，并从输入通道底层做 **零 GC 位掩码级多指触控隔离**——即使手掌或手指持续误触黑边，也完全不影响应用内的单指与多指操作。

## 核心能力与极致优化

### 1. 零 GC、超低延迟多指防误触引擎
- Hook `android.view.InputEventReceiver#dispatchInputEvent` 与 `ViewRootImpl$WindowInputEventReceiver#onInputEvent`（位于 View、SurfaceView、UnityPlayer、NativeActivity 之前）。
- **32 位位掩码状态机 + 预分配复用缓冲区**：高频 120Hz~360Hz 触控下热路径零装箱、零对象分配；所有手指都在应用内移动时走 O(1) 零坐标查询快通道。
- **全场景多指隔离**：
  - 单指点黑边：静默丢弃并正确调用 `finishInputEvent(event, true)` 应答系统（零 ANR，不穿透桌面）。
  - 手掌先压黑边 + 另一指点应用内：剥离黑边指针，重映射为全新 `ACTION_DOWN` 并修正 `downTime`；内区最后一指抬起时精准重映射为 `ACTION_UP`（若携带 Android 13+ `FLAG_CANCELED` 则重映射为 `ACTION_CANCEL`）。
  - 应用内操作时另一指误触黑边：剥离黑边指针、修正多指索引、保留完整高刷历史采样点（`historySize`/`addBatch`）及屏幕 `rawX/rawY` 偏移量。
  - 黑边滑入应用内全程屏蔽；应用内起手滑出黑边（摇杆/拖拽）自然不断触。
  - 失焦 / `onPause` 自动重置触控状态机，永不卡死。

### 2. 三合一尺寸定义 + 预设方案 + 交互式测试
- **精确像素（px）**、**屏幕百分比（%）**（折叠屏友好）、**宽高比 + 缩放倍率**（如 `16:9 @ 90%`）三种模式，全局与应用单独配置均支持。
- **可拖动实时预览**：直接用手指拖动蓝框微调 X/Y 偏移（居中磁吸），双击复归居中。
- **内置全屏实机测试靶场**：一键打开与 Hook 同源引擎的全屏黑边测试页，直观验证“手掌压黑边 + 内区多指划线/连点”。
- **快捷预设方案** + **JSON 全量备份/导入**。

### 3. 双渲染模式 + ROM/应用深度兼容
- **窗口尺寸模式（推荐）**：拦截 `ViewRootImpl#setView/setLayoutParams` 及 `Window#setLayout/setAttributes/setFlags` 防止游戏/Unity 改回全屏闪烁；使用硬件合成 `FLAG_DIM_BEHIND (1.0)` 纯黑背景，移除 ROM 小窗阴影与圆角，禁用 `setFinishOnTouchOutside`。
- **黑边容器模式（兼容）**：锁定全屏纯黑 `DecorView` 的 `setPadding` 与 `setPaddingRelative`，并**智能透传超出底部黑边高度的软键盘（IME）Insets**，确保输入法 `adjustResize` 正常顶起输入框。
- **全屏弹窗约束**：可选同步约束 `TYPE_APPLICATION` 全屏覆盖型 Dialog（不破坏普通弹窗、BottomSheet 与输入法）。
- **分屏/小窗自动暂停**：检测到 `isInMultiWindowMode` 自动退让，回到全屏自动恢复。
- **DPI 策略 & 分辨率伪装**：支持 `保持原 DPI` / `随窗口等比自动缩放 DPI` / `自定义固定 DPI` 与可选 `DisplayMetrics` / `WindowMetrics` / `getWindowVisibleDisplayFrame` 伪装（带防重入保护和原始系统 DPI 缓存）。
- **零开销配置热读取**：Hook 端 `@Volatile` 快照缓存 + 节流检查 + `onResume` 即时刷新。

## 使用步骤

1. 构建并安装 APK。
2. 打开 **LSPosed 管理器** -> 启用 **SmolaWin** -> 勾选目标应用（**无需**勾选系统框架 `android` 或 SystemUI）。
3. 打开 **SmolaWin** 设置想要的尺寸与选项，可先点「实机黑边触控测试」体验手感，再保存配置。
4. 重启目标应用（或切回前台触发热刷新）即可生效。

## 编译与测试

- **Android Studio**：直接打开项目根目录（需 JDK 17、Android SDK 35），Sync 后即可构建 APK 或运行单元测试。
- **命令行**：
  ```bash
  gradle testDebugUnitTest assembleDebug assembleRelease
  ```
- **GitHub Actions**：内置 `.github/workflows/build.yml`，自动运行包含 20,000 步多指模糊压力测试在内的全部单元测试并产出 Debug / Release APK。
