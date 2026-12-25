package com.smolawin.lsposed.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DoNotTouch
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.ImportExport
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.ScreenshotMonitor
import androidx.compose.material.icons.rounded.Splitscreen
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smolawin.lsposed.config.DpiMode
import com.smolawin.lsposed.config.PresetProfile
import com.smolawin.lsposed.config.SizeSpecMode
import com.smolawin.lsposed.config.WindowConfig
import com.smolawin.lsposed.config.WindowMode
import com.smolawin.lsposed.config.WindowSizeCalculator
import com.smolawin.lsposed.ui.components.ExactNumberInputDialog
import com.smolawin.lsposed.ui.components.ExpressiveConnectedSelector
import com.smolawin.lsposed.ui.components.ExpressiveScreenPreview
import com.smolawin.lsposed.ui.components.ExpressiveSectionCard
import com.smolawin.lsposed.ui.components.ExpressiveSliderNumberControl
import com.smolawin.lsposed.ui.components.ExpressiveSwitchRow
import com.smolawin.lsposed.ui.theme.TabularNumericStyle
import com.smolawin.lsposed.ui.theme.rememberExpressiveSpatialSpring
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun MainScreen(
    isModuleActive: Boolean,
    physicalWidth: Int,
    physicalHeight: Int,
    systemDpi: Int,
    config: WindowConfig,
    savedConfig: WindowConfig,
    profiles: List<PresetProfile>,
    onConfigChange: (WindowConfig) -> Unit,
    onSaveConfig: (WindowConfig) -> Unit,
    onSaveProfile: (name: String, config: WindowConfig) -> Unit,
    onDeleteProfile: (profileId: String) -> Unit,
    onOpenPerApp: () -> Unit,
    onLaunchTouchTest: (WindowConfig) -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    var showBackupDialog by remember { mutableStateOf(false) }
    var showSaveProfileDialog by remember { mutableStateOf(false) }
    var profileToDelete by remember { mutableStateOf<PresetProfile?>(null) }
    var editingAspectField by remember { mutableStateOf<String?>(null) }

    val hasUnsavedChanges = config != savedConfig
    val maxScreenDim = maxOf(physicalWidth, physicalHeight).coerceAtLeast(WindowConfig.MIN_DIMENSION_PX + 100)
    val liveGeo = remember(physicalWidth, physicalHeight, config) {
        WindowSizeCalculator.calculate(physicalWidth, physicalHeight, config)
    }
    val maxOffsetX = if (liveGeo != null) ((physicalWidth - liveGeo.targetWidth) / 2).coerceAtLeast(0) else 0
    val maxOffsetY = if (liveGeo != null) ((physicalHeight - liveGeo.targetHeight) / 2).coerceAtLeast(0) else 0
    val springIntSize = rememberExpressiveSpatialSpring<androidx.compose.ui.unit.IntSize>()

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            LargeTopAppBar(
                title = {
                    Column {
                        Text(
                            text = "SmolaWin",
                            style = MaterialTheme.typography.headlineLarge
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showBackupDialog = true }) {
                        Icon(
                            imageVector = Icons.Rounded.ImportExport,
                            contentDescription = "备份与恢复"
                        )
                    }
                    FilledTonalButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onOpenPerApp()
                        },
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier.padding(end = 12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Apps,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("应用配置", style = MaterialTheme.typography.labelLarge)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ),
                scrollBehavior = scrollBehavior
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onSaveConfig(config)
                    scope.launch {
                        snackbarHostState.showSnackbar("配置已保存，切回或重启目标应用即可生效")
                    }
                },
                shape = CircleShape,
                containerColor = if (hasUnsavedChanges) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = if (hasUnsavedChanges) MaterialTheme.colorScheme.onPrimary
                else MaterialTheme.colorScheme.onSurface,
                icon = { Icon(Icons.Rounded.Save, contentDescription = null) },
                text = {
                    Text(
                        text = if (hasUnsavedChanges) "保存更改" else "已保存",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 8.dp,
                bottom = 104.dp
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. Module Status Hero Banner
            item(key = "status") {
                StatusHeroCard(
                    isActive = isModuleActive,
                    physicalWidth = physicalWidth,
                    physicalHeight = physicalHeight,
                    systemDpi = systemDpi
                )
            }

            // 2. Interactive Expressive Preview + Touch Sandbox
            item(key = "preview") {
                ExpressiveSectionCard(
                    title = "交互式黑边预览",
                    subtitle = "拖动蓝框微调位置（居中磁吸），双击复归居中"
                ) {
                    ExpressiveScreenPreview(
                        physicalWidth = physicalWidth,
                        physicalHeight = physicalHeight,
                        config = config,
                        onOffsetChanged = { ox, oy ->
                            onConfigChange(config.copy(offsetXPx = ox, offsetYPx = oy))
                        }
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    FilledTonalButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onLaunchTouchTest(config)
                        },
                        shape = CircleShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.TouchApp,
                            contentDescription = null,
                            modifier = Modifier.size(19.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("实机黑边触控测试", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            // 3. Preset Profiles Carousel
            item(key = "profiles") {
                ExpressiveSectionCard(
                    title = "快捷预设方案",
                    subtitle = "点击一键载入，长按自定义预设可删除",
                    trailing = {
                        FilledTonalButton(
                            onClick = { showSaveProfileDialog = true },
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("存为预设", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                ) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(profiles, key = { it.id }) { profile ->
                            Surface(
                                shape = CircleShape,
                                color = if (profile.builtIn) MaterialTheme.colorScheme.surfaceContainerHigh
                                else MaterialTheme.colorScheme.tertiaryContainer,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .combinedClickable(
                                        onClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onConfigChange(profile.config)
                                            scope.launch {
                                                snackbarHostState.showSnackbar("已载入预设：${profile.name}")
                                            }
                                        },
                                        onLongClick = {
                                            if (!profile.builtIn) {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                profileToDelete = profile
                                            }
                                        }
                                    )
                            ) {
                                Text(
                                    text = profile.name,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (profile.builtIn) MaterialTheme.colorScheme.onSurface
                                    else MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                                )
                            }
                        }
                    }
                }
            }

            // 4. Size & Position Configuration
            item(key = "size") {
                ExpressiveSectionCard(
                    title = "全局默认尺寸与位置",
                    subtitle = "滑动微调，点击数值胶囊可精确输入"
                ) {
                    ExpressiveConnectedSelector(
                        options = listOf("精确像素", "屏幕百分比", "比例+缩放"),
                        selectedIndex = config.sizeMode.id,
                        onSelected = { idx ->
                            onConfigChange(config.copy(sizeMode = SizeSpecMode.fromId(idx)))
                        }
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    AnimatedContent(
                        targetState = config.sizeMode,
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "sizeModeContent"
                    ) { mode ->
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            when (mode) {
                                SizeSpecMode.EXACT_PX -> {
                                    ExpressiveSliderNumberControl(
                                        label = "目标宽度",
                                        value = config.widthPx,
                                        valueRange = WindowConfig.MIN_DIMENSION_PX..maxScreenDim,
                                        unit = "px",
                                        onValueChange = { onConfigChange(config.copy(widthPx = it)) }
                                    )
                                    ExpressiveSliderNumberControl(
                                        label = "目标高度",
                                        value = config.heightPx,
                                        valueRange = WindowConfig.MIN_DIMENSION_PX..maxScreenDim,
                                        unit = "px",
                                        onValueChange = { onConfigChange(config.copy(heightPx = it)) }
                                    )
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        item {
                                            AssistChip(
                                                onClick = {
                                                    val (w, h) = fitAspect(physicalWidth, physicalHeight, 16.0, 9.0)
                                                    onConfigChange(config.copy(widthPx = w, heightPx = h))
                                                },
                                                label = { Text("16:9", style = TabularNumericStyle) }
                                            )
                                        }
                                        item {
                                            AssistChip(
                                                onClick = {
                                                    val (w, h) = fitAspect(physicalWidth, physicalHeight, 4.0, 3.0)
                                                    onConfigChange(config.copy(widthPx = w, heightPx = h))
                                                },
                                                label = { Text("4:3", style = TabularNumericStyle) }
                                            )
                                        }
                                        item {
                                            AssistChip(
                                                onClick = {
                                                    val (w, h) = fitAspect(physicalWidth, physicalHeight, 1.0, 1.0)
                                                    onConfigChange(config.copy(widthPx = w, heightPx = h))
                                                },
                                                label = { Text("1:1", style = TabularNumericStyle) }
                                            )
                                        }
                                        listOf(85, 75, 65).forEach { pct ->
                                            item {
                                                AssistChip(
                                                    onClick = {
                                                        val w = (physicalWidth * pct / 100.0).roundToInt()
                                                            .coerceAtLeast(WindowConfig.MIN_DIMENSION_PX)
                                                        val h = (physicalHeight * pct / 100.0).roundToInt()
                                                            .coerceAtLeast(WindowConfig.MIN_DIMENSION_PX)
                                                        onConfigChange(config.copy(widthPx = w, heightPx = h))
                                                    },
                                                    label = { Text("$pct%", style = TabularNumericStyle) }
                                                )
                                            }
                                        }
                                    }
                                }

                                SizeSpecMode.PERCENTAGE -> {
                                    ExpressiveSliderNumberControl(
                                        label = "宽度占比",
                                        value = config.widthPercent,
                                        valueRange = WindowConfig.MIN_PERCENT..WindowConfig.MAX_PERCENT,
                                        unit = "%",
                                        onValueChange = { onConfigChange(config.copy(widthPercent = it)) }
                                    )
                                    ExpressiveSliderNumberControl(
                                        label = "高度占比",
                                        value = config.heightPercent,
                                        valueRange = WindowConfig.MIN_PERCENT..WindowConfig.MAX_PERCENT,
                                        unit = "%",
                                        onValueChange = { onConfigChange(config.copy(heightPercent = it)) }
                                    )
                                }

                                SizeSpecMode.ASPECT_SCALE -> {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        FilledTonalButton(
                                            onClick = { editingAspectField = "W" },
                                            shape = RoundedCornerShape(16.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text("宽比 ${config.aspectW}", style = TabularNumericStyle)
                                        }
                                        Text(":", style = MaterialTheme.typography.titleLarge)
                                        FilledTonalButton(
                                            onClick = { editingAspectField = "H" },
                                            shape = RoundedCornerShape(16.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text("高比 ${config.aspectH}", style = TabularNumericStyle)
                                        }
                                    }
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        val ratios = listOf(16 to 9, 16 to 10, 4 to 3, 3 to 2, 1 to 1, 21 to 9)
                                        items(ratios) { (rw, rh) ->
                                            AssistChip(
                                                onClick = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    onConfigChange(config.copy(aspectW = rw, aspectH = rh))
                                                },
                                                label = { Text("$rw:$rh", style = TabularNumericStyle) }
                                            )
                                        }
                                    }
                                    ExpressiveSliderNumberControl(
                                        label = "整体缩放倍率",
                                        value = config.aspectScalePercent,
                                        valueRange = WindowConfig.MIN_PERCENT..WindowConfig.MAX_PERCENT,
                                        unit = "%",
                                        onValueChange = { onConfigChange(config.copy(aspectScalePercent = it)) }
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // Position Offsets + Deadzone Margin
                    AnimatedVisibility(
                        visible = config.offsetXPx != 0 || config.offsetYPx != 0,
                        enter = fadeIn() + expandVertically(springIntSize),
                        exit = fadeOut() + shrinkVertically(springIntSize)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onConfigChange(config.copy(offsetXPx = 0, offsetYPx = 0))
                                }
                            ) {
                                Icon(Icons.Rounded.CenterFocusStrong, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("偏移归零居中")
                            }
                        }
                    }

                    ExpressiveSliderNumberControl(
                        label = "水平偏移 X",
                        value = config.offsetXPx,
                        valueRange = -maxOffsetX..maxOffsetX,
                        unit = "px",
                        allowNegative = true,
                        snapZeroThreshold = 12,
                        onValueChange = { onConfigChange(config.copy(offsetXPx = it)) }
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    ExpressiveSliderNumberControl(
                        label = "垂直偏移 Y",
                        value = config.offsetYPx,
                        valueRange = -maxOffsetY..maxOffsetY,
                        unit = "px",
                        allowNegative = true,
                        snapZeroThreshold = 12,
                        onValueChange = { onConfigChange(config.copy(offsetYPx = it)) }
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    ExpressiveSliderNumberControl(
                        label = "边缘额外防误触内缩",
                        value = config.deadzoneMarginPx,
                        valueRange = 0..160,
                        unit = "px",
                        onValueChange = { onConfigChange(config.copy(deadzoneMarginPx = it)) }
                    )
                }
            }

            // 5. Rendering Mode, DPI & Switches
            item(key = "behavior") {
                ExpressiveSectionCard(
                    title = "渲染模式、DPI 与兼容选项"
                ) {
                    Text(
                        text = "窗口渲染模式",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    ExpressiveConnectedSelector(
                        options = listOf("窗口尺寸（推荐）", "黑边容器（兼容）"),
                        selectedIndex = config.mode.id,
                        onSelected = { idx ->
                            onConfigChange(config.copy(mode = WindowMode.fromId(idx)))
                        }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (config.mode == WindowMode.WINDOW_LAYOUT) {
                                "直接调整主窗口大小并用纯黑遮罩填充四周，兼容普通应用、Unity、SurfaceView 及 NativeActivity。"
                            } else {
                                "保持全屏纯黑 DecorView 并锁定内边距，智能透传软键盘高度，可保住厂商全屏高触控采样率且无小窗圆角。"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(12.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = "应用内 DPI 策略",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    ExpressiveConnectedSelector(
                        options = listOf("保持原 DPI", "等比缩放", "自定义"),
                        selectedIndex = config.dpiMode.id,
                        onSelected = { idx ->
                            onConfigChange(config.copy(dpiMode = DpiMode.fromId(idx)))
                        }
                    )

                    AnimatedVisibility(
                        visible = config.dpiMode == DpiMode.CUSTOM_DPI,
                        enter = fadeIn() + expandVertically(springIntSize),
                        exit = fadeOut() + shrinkVertically(springIntSize)
                    ) {
                        ExpressiveSliderNumberControl(
                            label = "自定义 DPI",
                            value = config.customDpi,
                            valueRange = WindowConfig.MIN_DPI..WindowConfig.MAX_DPI,
                            unit = "dpi",
                            onValueChange = { onConfigChange(config.copy(customDpi = it)) },
                            modifier = Modifier.padding(top = 12.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    ExpressiveSwitchRow(
                        title = "启用全局默认缩放",
                        subtitle = "作用于 LSPosed 中勾选且未单独配置的所有应用",
                        icon = Icons.Rounded.PowerSettingsNew,
                        checked = config.enabled,
                        onCheckedChange = { onConfigChange(config.copy(enabled = it)) }
                    )
                    ExpressiveSwitchRow(
                        title = "四周黑边防误触",
                        subtitle = "零 GC 位掩码多指隔离，边缘滑动自动钳位不卡轮盘",
                        icon = Icons.Rounded.DoNotTouch,
                        checked = config.blockBorderTouch,
                        onCheckedChange = { onConfigChange(config.copy(blockBorderTouch = it)) }
                    )
                    ExpressiveSwitchRow(
                        title = "随横竖屏自动交换宽高",
                        subtitle = "旋转屏幕时自动匹配长短边方向",
                        icon = Icons.Rounded.ScreenRotation,
                        checked = config.autoSwapOrientation,
                        onCheckedChange = { onConfigChange(config.copy(autoSwapOrientation = it)) }
                    )
                    ExpressiveSwitchRow(
                        title = "沉浸式纯黑边",
                        subtitle = "隐藏状态栏与导航栏，延伸黑边至挖孔区域",
                        icon = Icons.Rounded.Fullscreen,
                        checked = config.immersiveMode,
                        onCheckedChange = { onConfigChange(config.copy(immersiveMode = it)) }
                    )
                    ExpressiveSwitchRow(
                        title = "约束全屏弹窗 Dialog",
                        subtitle = "同步缩放应用内全屏公告/登录弹窗，不影响普通弹窗",
                        icon = Icons.Rounded.Layers,
                        checked = config.constrainFullscreenDialogs,
                        onCheckedChange = { onConfigChange(config.copy(constrainFullscreenDialogs = it)) }
                    )
                    ExpressiveSwitchRow(
                        title = "系统分屏/小窗自动暂停",
                        subtitle = "进入多窗口模式时自动退让，回到全屏后恢复",
                        icon = Icons.Rounded.Splitscreen,
                        checked = config.pauseInMultiWindow,
                        onCheckedChange = { onConfigChange(config.copy(pauseInMultiWindow = it)) }
                    )
                    ExpressiveSwitchRow(
                        title = "伪装应用内屏幕分辨率",
                        subtitle = "仅在个别按 DisplayMetrics 排版错乱的应用中按需开启",
                        icon = Icons.Rounded.ScreenshotMonitor,
                        checked = config.spoofDisplayMetrics,
                        onCheckedChange = { onConfigChange(config.copy(spoofDisplayMetrics = it)) }
                    )
                    ExpressiveSwitchRow(
                        title = "输出 LSPosed 调试日志",
                        subtitle = "默认关闭保持零日志开销，排查顽固游戏时再开启",
                        icon = Icons.Rounded.BugReport,
                        checked = config.debugLogging,
                        onCheckedChange = { onConfigChange(config.copy(debugLogging = it)) }
                    )
                }
            }

            // 6. Quick Usage Guide
            item(key = "usage") {
                ExpressiveSectionCard(title = "使用步骤") {
                    Text(
                        text = "1. 在 LSPosed 管理器中启用 SmolaWin 并勾选目标应用（无需勾选系统框架）。\n" +
                            "2. 调节宽高与偏移，可点「实机黑边触控测试」立刻验证手掌压黑边效果。\n" +
                            "3. 点右下角「保存更改」，重启或切回目标应用即可生效。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 22.sp
                    )
                }
            }
        }
    }

    // Dialog: Backup / Restore
    if (showBackupDialog) {
        AlertDialog(
            onDismissRequest = { showBackupDialog = false },
            shape = MaterialTheme.shapes.large,
            icon = { Icon(Icons.Rounded.ImportExport, contentDescription = null) },
            title = { Text("配置备份与恢复", style = MaterialTheme.typography.titleLarge) },
            text = {
                Text(
                    "将全局配置、所有单应用覆盖项和自定义预设导出为 JSON 文件，或从备份文件一键恢复。",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showBackupDialog = false
                        onExportBackup()
                    }
                ) { Text("导出 JSON") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showBackupDialog = false
                        onImportBackup()
                    }
                ) { Text("导入 JSON") }
            }
        )
    }

    // Dialog: Save Custom Profile
    if (showSaveProfileDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSaveProfileDialog = false },
            shape = MaterialTheme.shapes.large,
            icon = { Icon(Icons.Rounded.AspectRatio, contentDescription = null) },
            title = { Text("保存为自定义预设", style = MaterialTheme.typography.titleLarge) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    label = { Text("预设名称（如：音游窄屏）") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val trimmed = name.trim()
                        if (trimmed.isNotEmpty()) {
                            onSaveProfile(trimmed, config)
                            showSaveProfileDialog = false
                            scope.launch { snackbarHostState.showSnackbar("预设已保存：$trimmed") }
                        }
                    }
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showSaveProfileDialog = false }) { Text("取消") }
            }
        )
    }

    // Dialog: Delete Custom Profile
    profileToDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { profileToDelete = null },
            shape = MaterialTheme.shapes.large,
            title = { Text("删除预设", style = MaterialTheme.typography.titleLarge) },
            text = { Text("确定要删除自定义预设「${target.name}」吗？") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteProfile(target.id)
                        profileToDelete = null
                    }
                ) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { profileToDelete = null }) { Text("取消") }
            }
        )
    }

    // Dialog: Exact Aspect W / H
    if (editingAspectField != null) {
        val isW = editingAspectField == "W"
        ExactNumberInputDialog(
            title = if (isW) "宽比" else "高比",
            initialValue = if (isW) config.aspectW else config.aspectH,
            minValue = 1,
            maxValue = 100,
            unit = "",
            allowNegative = false,
            onDismiss = { editingAspectField = null },
            onConfirm = { v ->
                onConfigChange(if (isW) config.copy(aspectW = v) else config.copy(aspectH = v))
                editingAspectField = null
            }
        )
    }
}

@Composable
private fun StatusHeroCard(
    isActive: Boolean,
    physicalWidth: Int,
    physicalHeight: Int,
    systemDpi: Int
) {
    val containerColor = if (isActive) MaterialTheme.colorScheme.secondaryContainer
    else MaterialTheme.colorScheme.errorContainer
    val contentColor = if (isActive) MaterialTheme.colorScheme.onSecondaryContainer
    else MaterialTheme.colorScheme.onErrorContainer

    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = containerColor,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(contentColor.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isActive) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    modifier = Modifier.size(28.dp),
                    tint = contentColor
                )
            }
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isActive) "模块已激活" else "模块未激活或配置不可共享",
                    style = MaterialTheme.typography.titleLarge,
                    color = contentColor
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = if (isActive) {
                        "LSPosed 与配置共享正常，勾选目标应用即可生效"
                    } else {
                        "请在 LSPosed 管理器中启用 SmolaWin 并勾选目标应用（API 93+）"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = contentColor.copy(alpha = 0.88f)
                )
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    shape = CircleShape,
                    color = contentColor.copy(alpha = 0.12f)
                ) {
                    Text(
                        text = "屏幕 $physicalWidth × $physicalHeight px · DPI $systemDpi",
                        style = TabularNumericStyle.copy(fontSize = 11.5.sp),
                        color = contentColor,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}

private fun fitAspect(physW: Int, physH: Int, longRatio: Double, shortRatio: Double): Pair<Int, Int> {
    val isLandscape = physW >= physH
    return if (isLandscape) {
        val ratio = longRatio / shortRatio
        val fitW = (physH * ratio).roundToInt()
        if (fitW <= physW) fitW to physH else physW to (physW / ratio).roundToInt()
    } else {
        val ratio = shortRatio / longRatio
        val fitH = (physW / ratio).roundToInt()
        if (fitH <= physH) physW to fitH else (physH * ratio).roundToInt() to physH
    }
}
