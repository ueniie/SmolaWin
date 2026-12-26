package com.smolawin.lsposed.ui.screens

import android.content.pm.PackageManager
import android.util.LruCache
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DoNotTouch
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.ScreenshotMonitor
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Splitscreen
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.smolawin.lsposed.config.DpiMode
import com.smolawin.lsposed.config.SizeSpecMode
import com.smolawin.lsposed.config.WindowConfig
import com.smolawin.lsposed.config.WindowMode
import com.smolawin.lsposed.config.WindowSizeCalculator
import com.smolawin.lsposed.ui.components.ExactNumberInputDialog
import com.smolawin.lsposed.ui.components.ExpressiveConnectedSelector
import com.smolawin.lsposed.ui.components.ExpressiveScreenPreview
import com.smolawin.lsposed.ui.components.ExpressiveSliderNumberControl
import com.smolawin.lsposed.ui.components.ExpressiveSwitchRow
import com.smolawin.lsposed.ui.theme.TabularNumericStyle
import com.smolawin.lsposed.ui.theme.rememberExpressiveSpatialSpring
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

@Immutable
data class InstalledAppItem(
    val appName: String,
    val packageName: String,
    val isSystem: Boolean
)

/**
 * Saves an optional [WindowConfig] draft to JSON ONLY when Compose persists state
 * (e.g. rotation / background), keeping live slider & preview dragging completely JSON-free.
 */
private val NullableWindowConfigSaver: Saver<WindowConfig?, String> = Saver(
    save = { cfg -> cfg?.toJson()?.toString() ?: "" },
    restore = { raw ->
        if (raw.isEmpty()) null
        else runCatching { WindowConfig.fromJson(JSONObject(raw)).copy(enabled = true) }.getOrNull()
    }
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppListScreen(
    isModuleActive: Boolean,
    apps: List<InstalledAppItem>,
    isLoading: Boolean,
    overrides: Map<String, WindowConfig>,
    globalConfig: WindowConfig,
    physicalWidth: Int,
    physicalHeight: Int,
    onOpenGlobalConfig: () -> Unit,
    onSaveOverride: (packageName: String, config: WindowConfig) -> Unit,
    onRemoveOverride: (packageName: String) -> Unit,
    onOpenAppSettings: (packageName: String) -> Unit
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current

    var query by rememberSaveable { mutableStateOf("") }
    var showSystem by rememberSaveable { mutableStateOf(false) }
    var onlyCustom by rememberSaveable { mutableStateOf(false) }
    var editingPkg by rememberSaveable { mutableStateOf<String?>(null) }
    var editingDraft by rememberSaveable(stateSaver = NullableWindowConfigSaver) {
        mutableStateOf<WindowConfig?>(null)
    }
    val editingApp = remember(apps, editingPkg) {
        val pkg = editingPkg ?: return@remember null
        apps.firstOrNull { it.packageName == pkg }
    }

    // Async bounded LRU icon cache to maintain 120Hz scrolling across 300+ installed apps
    val iconCache = remember { LruCache<String, ImageBitmap>(120) }

    val filteredApps by remember(apps, overrides, query, showSystem, onlyCustom) {
        derivedStateOf {
            val q = query.trim().lowercase()
            apps
                .asSequence()
                .filter { item ->
                    val hasOverride = overrides.containsKey(item.packageName)
                    val passCustom = !onlyCustom || hasOverride
                    val passSys = showSystem || !item.isSystem || hasOverride
                    val passQuery = q.isEmpty() ||
                        item.appName.lowercase().contains(q) ||
                        item.packageName.lowercase().contains(q)
                    passCustom && passSys && passQuery
                }
                .sortedWith(
                    compareByDescending<InstalledAppItem> { overrides.containsKey(it.packageName) }
                        .thenBy { it.appName.lowercase() }
                )
                .toList()
        }
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            LargeTopAppBar(
                title = { Text("SmolaWin", style = MaterialTheme.typography.headlineLarge) },
                actions = {
                    FilledTonalButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onOpenGlobalConfig()
                        },
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier.padding(end = 12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("全局配置", style = MaterialTheme.typography.labelLarge)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ),
                scrollBehavior = scrollBehavior
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (!isModuleActive) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "模块未激活或配置不可共享，请在 LSPosed 中启用并勾选目标应用",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }
            // Pill Search Field + Filter Chips
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                shape = CircleShape,
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = "清空")
                        }
                    }
                },
                placeholder = { Text("搜索应用名称或包名") },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            )

            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 8.dp)
            ) {
                item {
                    FilterChip(
                        selected = onlyCustom,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onlyCustom = !onlyCustom
                        },
                        label = { Text("仅看已自定义 (${overrides.size})") }
                    )
                }
                item {
                    FilterChip(
                        selected = showSystem,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            showSystem = !showSystem
                        },
                        label = { Text("显示系统应用") }
                    )
                }
            }

            if (isLoading) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(filteredApps, key = { it.packageName }) { item ->
                        AppOverrideRowCard(
                            item = item,
                            override = overrides[item.packageName],
                            packageManager = context.packageManager,
                            iconCache = iconCache,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                editingDraft = null
                                editingPkg = item.packageName
                            }
                        )
                    }
                    item { Spacer(modifier = Modifier.height(24.dp)) }
                }
            }
        }
    }

    // Per-App Expressive ModalBottomSheet
    editingApp?.let { app ->
        val existing = overrides[app.packageName]
        val baseConfig = (existing ?: globalConfig).copy(enabled = true)
        val draftConfig = editingDraft ?: baseConfig
        PerAppConfigBottomSheet(
            app = app,
            cfg = draftConfig,
            hasExistingOverride = existing != null,
            physicalWidth = physicalWidth,
            physicalHeight = physicalHeight,
            onConfigChange = { next ->
                editingDraft = next.copy(enabled = true)
            },
            onDismiss = {
                editingPkg = null
                editingDraft = null
            },
            onOpenSystemSettings = { onOpenAppSettings(app.packageName) },
            onResetToGlobal = {
                onRemoveOverride(app.packageName)
                editingPkg = null
                editingDraft = null
                scope.launch { snackbarHostState.showSnackbar("已恢复跟随全局：${app.appName}") }
            },
            onSave = { updated ->
                onSaveOverride(app.packageName, updated.copy(enabled = true))
                editingPkg = null
                editingDraft = null
                scope.launch { snackbarHostState.showSnackbar("已保存 ${app.appName}，重启应用生效") }
            }
        )
    }
}

@Composable
private fun AppOverrideRowCard(
    item: InstalledAppItem,
    override: WindowConfig?,
    packageManager: PackageManager,
    iconCache: LruCache<String, ImageBitmap>,
    onClick: () -> Unit
) {
    val iconBitmap by produceState<ImageBitmap?>(
        initialValue = iconCache.get(item.packageName),
        key1 = item.packageName
    ) {
        if (value == null) {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    packageManager.getApplicationIcon(item.packageName)
                        .toBitmap(width = 96, height = 96)
                        .asImageBitmap()
                }.getOrNull()
            }
            if (loaded != null) {
                iconCache.put(item.packageName, loaded)
                value = loaded
            }
        }
    }

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (iconBitmap != null) {
                Image(
                    bitmap = iconBitmap!!,
                    contentDescription = null,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(14.dp))
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Apps,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.appName,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = item.packageName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            val (badgeBg, badgeFg, badgeText) = if (override == null) {
                Triple(
                    MaterialTheme.colorScheme.surfaceContainerHighest,
                    MaterialTheme.colorScheme.onSurfaceVariant,
                    "跟随全局"
                )
            } else {
                Triple(
                    MaterialTheme.colorScheme.primaryContainer,
                    MaterialTheme.colorScheme.onPrimaryContainer,
                    override.shortSummary()
                )
            }

            Surface(shape = CircleShape, color = badgeBg) {
                Text(
                    text = badgeText,
                    style = if (override != null) TabularNumericStyle.copy(fontSize = 11.5.sp)
                    else MaterialTheme.typography.labelMedium,
                    color = badgeFg,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PerAppConfigBottomSheet(
    app: InstalledAppItem,
    cfg: WindowConfig,
    hasExistingOverride: Boolean,
    physicalWidth: Int,
    physicalHeight: Int,
    onConfigChange: (WindowConfig) -> Unit,
    onDismiss: () -> Unit,
    onOpenSystemSettings: () -> Unit,
    onResetToGlobal: () -> Unit,
    onSave: (WindowConfig) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val haptic = LocalHapticFeedback.current
    fun updateCfg(next: WindowConfig) {
        onConfigChange(next)
    }
    var editingAspect by rememberSaveable(app.packageName) { mutableStateOf<String?>(null) }

    val maxDim = maxOf(physicalWidth, physicalHeight).coerceAtLeast(WindowConfig.MIN_DIMENSION_PX + 100)
    val liveGeo = remember(physicalWidth, physicalHeight, cfg) {
        WindowSizeCalculator.calculate(physicalWidth, physicalHeight, cfg)
    }
    val maxOffsetX = if (liveGeo != null) ((physicalWidth - liveGeo.targetWidth) / 2).coerceAtLeast(0) else 0
    val maxOffsetY = if (liveGeo != null) ((physicalHeight - liveGeo.targetHeight) / 2).coerceAtLeast(0) else 0
    val springIntSize = rememberExpressiveSpatialSpring<androidx.compose.ui.unit.IntSize>()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = app.appName,
                        style = MaterialTheme.typography.headlineMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = app.packageName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onOpenSystemSettings) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "打开应用详情")
                }
            }

            // Live mini preview for this specific app
            ExpressiveScreenPreview(
                physicalWidth = physicalWidth,
                physicalHeight = physicalHeight,
                config = cfg,
                onOffsetChanged = { ox, oy -> updateCfg(cfg.copy(offsetXPx = ox, offsetYPx = oy)) },
                canvasHeight = 168.dp
            )

            ExpressiveConnectedSelector(
                options = listOf("精确像素", "屏幕百分比", "比例+缩放"),
                selectedIndex = cfg.sizeMode.id,
                onSelected = { idx -> updateCfg(cfg.copy(sizeMode = SizeSpecMode.fromId(idx))) }
            )

            AnimatedContent(
                targetState = cfg.sizeMode,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "appSizeMode"
            ) { mode ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (mode) {
                        SizeSpecMode.EXACT_PX -> {
                            ExpressiveSliderNumberControl(
                                label = "目标宽度",
                                value = cfg.widthPx,
                                valueRange = WindowConfig.MIN_DIMENSION_PX..maxDim,
                                unit = "px",
                                onValueChange = { updateCfg(cfg.copy(widthPx = it)) }
                            )
                            ExpressiveSliderNumberControl(
                                label = "目标高度",
                                value = cfg.heightPx,
                                valueRange = WindowConfig.MIN_DIMENSION_PX..maxDim,
                                unit = "px",
                                onValueChange = { updateCfg(cfg.copy(heightPx = it)) }
                            )
                        }

                        SizeSpecMode.PERCENTAGE -> {
                            ExpressiveSliderNumberControl(
                                label = "宽度占比",
                                value = cfg.widthPercent,
                                valueRange = WindowConfig.MIN_PERCENT..WindowConfig.MAX_PERCENT,
                                unit = "%",
                                onValueChange = { updateCfg(cfg.copy(widthPercent = it)) }
                            )
                            ExpressiveSliderNumberControl(
                                label = "高度占比",
                                value = cfg.heightPercent,
                                valueRange = WindowConfig.MIN_PERCENT..WindowConfig.MAX_PERCENT,
                                unit = "%",
                                onValueChange = { updateCfg(cfg.copy(heightPercent = it)) }
                            )
                        }

                        SizeSpecMode.ASPECT_SCALE -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                FilledTonalButton(
                                    onClick = { editingAspect = "W" },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.weight(1f)
                                ) { Text("宽比 ${cfg.aspectW}", style = TabularNumericStyle) }
                                Text(":", style = MaterialTheme.typography.titleMedium)
                                FilledTonalButton(
                                    onClick = { editingAspect = "H" },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.weight(1f)
                                ) { Text("高比 ${cfg.aspectH}", style = TabularNumericStyle) }
                            }
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(listOf(16 to 9, 4 to 3, 1 to 1, 21 to 9)) { (rw, rh) ->
                                    AssistChip(
                                        onClick = { updateCfg(cfg.copy(aspectW = rw, aspectH = rh)) },
                                        label = { Text("$rw:$rh", style = TabularNumericStyle) }
                                    )
                                }
                            }
                            ExpressiveSliderNumberControl(
                                label = "整体缩放",
                                value = cfg.aspectScalePercent,
                                valueRange = WindowConfig.MIN_PERCENT..WindowConfig.MAX_PERCENT,
                                unit = "%",
                                onValueChange = { updateCfg(cfg.copy(aspectScalePercent = it)) }
                            )
                        }
                    }
                }
            }

            ExpressiveSliderNumberControl(
                label = "水平偏移 X",
                value = cfg.offsetXPx,
                valueRange = -maxOffsetX..maxOffsetX,
                unit = "px",
                allowNegative = true,
                snapZeroThreshold = 12,
                onValueChange = { updateCfg(cfg.copy(offsetXPx = it)) }
            )
            ExpressiveSliderNumberControl(
                label = "垂直偏移 Y",
                value = cfg.offsetYPx,
                valueRange = -maxOffsetY..maxOffsetY,
                unit = "px",
                allowNegative = true,
                snapZeroThreshold = 12,
                onValueChange = { updateCfg(cfg.copy(offsetYPx = it)) }
            )

            ExpressiveConnectedSelector(
                options = listOf("窗口尺寸（推荐）", "黑边容器（兼容）"),
                selectedIndex = cfg.mode.id,
                onSelected = { idx -> updateCfg(cfg.copy(mode = WindowMode.fromId(idx))) }
            )

            ExpressiveConnectedSelector(
                options = listOf("原样 DPI", "等比缩放", "自定义"),
                selectedIndex = cfg.dpiMode.id,
                onSelected = { idx -> updateCfg(cfg.copy(dpiMode = DpiMode.fromId(idx))) }
            )

            AnimatedVisibility(
                visible = cfg.dpiMode == DpiMode.CUSTOM_DPI,
                enter = fadeIn() + expandVertically(springIntSize),
                exit = fadeOut() + shrinkVertically(springIntSize)
            ) {
                ExpressiveSliderNumberControl(
                    label = "自定义 DPI",
                    value = cfg.customDpi,
                    valueRange = WindowConfig.MIN_DPI..WindowConfig.MAX_DPI,
                    unit = "dpi",
                    onValueChange = { updateCfg(cfg.copy(customDpi = it)) }
                )
            }

            ExpressiveSwitchRow(
                title = "四周黑边防误触",
                subtitle = "独立过滤黑边指针并钳位滑动边缘",
                icon = Icons.Rounded.DoNotTouch,
                checked = cfg.blockBorderTouch,
                onCheckedChange = { updateCfg(cfg.copy(blockBorderTouch = it)) }
            )
            ExpressiveSwitchRow(
                title = "随横竖屏自动交换宽高",
                subtitle = "旋转屏幕时自动匹配方向",
                icon = Icons.Rounded.ScreenRotation,
                checked = cfg.autoSwapOrientation,
                onCheckedChange = { updateCfg(cfg.copy(autoSwapOrientation = it)) }
            )
            ExpressiveSwitchRow(
                title = "沉浸式纯黑边",
                subtitle = "隐藏状态栏与导航栏",
                icon = Icons.Rounded.Fullscreen,
                checked = cfg.immersiveMode,
                onCheckedChange = { updateCfg(cfg.copy(immersiveMode = it)) }
            )
            ExpressiveSwitchRow(
                title = "约束全屏弹窗 Dialog",
                subtitle = "同步限制应用内全屏覆盖弹窗",
                icon = Icons.Rounded.Layers,
                checked = cfg.constrainFullscreenDialogs,
                onCheckedChange = { updateCfg(cfg.copy(constrainFullscreenDialogs = it)) }
            )
            ExpressiveSwitchRow(
                title = "分屏/小窗自动暂停",
                subtitle = "进入多窗口模式时自动退让",
                icon = Icons.Rounded.Splitscreen,
                checked = cfg.pauseInMultiWindow,
                onCheckedChange = { updateCfg(cfg.copy(pauseInMultiWindow = it)) }
            )
            ExpressiveSwitchRow(
                title = "伪装应用内屏幕分辨率",
                subtitle = "仅个别排版异常的应用需开启",
                icon = Icons.Rounded.ScreenshotMonitor,
                checked = cfg.spoofDisplayMetrics,
                onCheckedChange = { updateCfg(cfg.copy(spoofDisplayMetrics = it)) }
            )

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (hasExistingOverride) {
                    OutlinedButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onResetToGlobal()
                        },
                        shape = CircleShape,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Text("恢复跟随全局")
                    }
                }
                Button(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onSave(cfg)
                    },
                    shape = CircleShape,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                ) {
                    Text("保存应用配置")
                }
            }
        }
    }

    if (editingAspect != null) {
        val isW = editingAspect == "W"
        ExactNumberInputDialog(
            title = if (isW) "宽比" else "高比",
            initialValue = if (isW) cfg.aspectW else cfg.aspectH,
            minValue = 1,
            maxValue = 100,
            unit = "",
            allowNegative = false,
            onDismiss = { editingAspect = null },
            onConfirm = { v ->
                updateCfg(if (isW) cfg.copy(aspectW = v) else cfg.copy(aspectH = v))
                editingAspect = null
            }
        )
    }
}
