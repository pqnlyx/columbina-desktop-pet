package com.columbina.pet.ui

import android.Manifest
import android.annotation.SuppressLint
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.columbina.pet.data.PetAssetManifest
import com.columbina.pet.data.PetConfig
import com.columbina.pet.data.PetConfigRepository
import com.columbina.pet.data.SemanticPetAction
import com.columbina.pet.service.PetForegroundService
import com.columbina.pet.service.PetServiceState
import com.columbina.pet.ui.theme.MoonBg
import com.columbina.pet.ui.theme.MoonBorder
import com.columbina.pet.ui.theme.MoonDangerBg
import com.columbina.pet.ui.theme.MoonDangerBorder
import com.columbina.pet.ui.theme.MoonDangerText
import com.columbina.pet.ui.theme.MoonOnPrimary
import com.columbina.pet.ui.theme.MoonPrimary
import com.columbina.pet.ui.theme.MoonRowBg
import com.columbina.pet.ui.theme.MoonSelectedBg
import com.columbina.pet.ui.theme.MoonSelectedBorder
import com.columbina.pet.ui.theme.MoonSelectedText
import com.columbina.pet.ui.theme.MoonSurface
import com.columbina.pet.ui.theme.MoonSurfaceAlt
import com.columbina.pet.ui.theme.MoonTextPrimary
import com.columbina.pet.ui.theme.MoonTextSecondary
import com.columbina.pet.ui.theme.MoonUnselectedBorder
import com.columbina.pet.ui.theme.MoonlightTheme
import com.columbina.pet.update.ReleaseInfo
import com.columbina.pet.update.UpdateCheckResult
import com.columbina.pet.update.UpdateChecker
import com.columbina.pet.widget.ColumbinaWidgetProvider
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        setContent {
            MoonlightTheme {
                MoonlightControlPanel()
            }
        }
    }
}

@Composable
private fun MoonlightControlPanel() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val configRepo = remember { PetConfigRepository(context.applicationContext) }
    val semanticActions = remember { PetAssetManifest.SEMANTIC_ACTIONS }
    val config by configRepo.configFlow.collectAsState(initial = PetConfig())
    val serviceState by PetForegroundService.state.collectAsState()

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    var hasOverlayPermission by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var hasNotifPermission by remember { mutableStateOf(checkNotifPermission(context)) }
    var hasBatteryOptIgnored by remember { mutableStateOf(checkBatteryOptimizationIgnored(context)) }
    val allPermissionsGranted = hasOverlayPermission && hasNotifPermission && hasBatteryOptIgnored
    var permissionsExpanded by remember(allPermissionsGranted) { mutableStateOf(!allPermissionsGranted) }
    var actionsExpanded by remember { mutableStateOf(true) }

    var showQuoteDialog by remember { mutableStateOf(false) }
    var editingQuoteIndex by remember { mutableStateOf<Int?>(null) }
    var quoteDraft by remember { mutableStateOf("") }

    var isCheckingUpdate by remember { mutableStateOf(false) }
    var pendingRelease by remember { mutableStateOf<ReleaseInfo?>(null) }
    var updateStatusText by remember { mutableStateOf<String?>(null) }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotifPermission = granted
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasOverlayPermission = Settings.canDrawOverlays(context)
                hasNotifPermission = checkNotifPermission(context)
                hasBatteryOptIgnored = checkBatteryOptimizationIgnored(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold(
        containerColor = MoonBg,
        bottomBar = {
            NavigationBar(
                containerColor = MoonSurface,
                tonalElevation = 0.dp
            ) {
                val navColors = NavigationBarItemDefaults.colors(
                    selectedIconColor = MoonSelectedBorder,
                    selectedTextColor = MoonSelectedText,
                    indicatorColor = MoonSelectedBg,
                    unselectedIconColor = MoonTextSecondary,
                    unselectedTextColor = MoonTextSecondary
                )
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Rounded.Favorite, contentDescription = "陪伴") },
                    label = { Text("陪伴", fontSize = 12.sp) },
                    colors = navColors
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Rounded.Settings, contentDescription = "定制") },
                    label = { Text("定制", fontSize = 12.sp) },
                    colors = navColors
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Rounded.Info, contentDescription = "更多") },
                    label = { Text("更多", fontSize = 12.sp) },
                    colors = navColors
                )
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MoonBg)
                .statusBarsPadding()
                .padding(innerPadding)
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column {
                Text(
                    text = "哥伦比娅 · 月光控制面板",
                    color = MoonTextPrimary,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "桌面悬浮陪伴控制中心",
                    color = MoonTextSecondary,
                    fontSize = 12.sp
                )
            }

            when (selectedTab) {
                0 -> CompanionTab(
                    context = context,
                    hasOverlayPermission = hasOverlayPermission,
                    hasNotifPermission = hasNotifPermission,
                    hasBatteryOptIgnored = hasBatteryOptIgnored,
                    allPermissionsGranted = allPermissionsGranted,
                    permissionsExpanded = permissionsExpanded,
                    onTogglePermissions = { permissionsExpanded = !permissionsExpanded },
                    onRequestNotif = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                    serviceState = serviceState,
                    semanticActions = semanticActions,
                    actionsExpanded = actionsExpanded,
                    onToggleActions = { actionsExpanded = !actionsExpanded }
                )

                1 -> CustomizeTab(
                    config = config,
                    onScaleChange = { scope.launch { configRepo.setScaleFactor(it) } },
                    onDockDepthChange = { scope.launch { configRepo.setDockTuckedRatio(it) } },
                    onOpacityChange = { scope.launch { configRepo.setOpacity(it) } },
                    onVolumeChange = { scope.launch { configRepo.setSoundVolume(it) } },
                    onEdgeDockChange = { scope.launch { configRepo.setEdgeDockEnabled(it) } },
                    onRoamChange = { scope.launch { configRepo.setRoamEnabled(it) } },
                    onAutoSpiritChange = { scope.launch { configRepo.setAutoSpiritEnabled(it) } },
                    onLandscapeAutoHideChange = { scope.launch { configRepo.setLandscapeAutoHide(it) } },
                    onLandscapeTranslucentChange = { scope.launch { configRepo.setLandscapeTranslucentEnabled(it) } },
                    onClickThroughChange = { scope.launch { configRepo.setClickThrough(it) } },
                    onSquishChange = { scope.launch { configRepo.setSquishEnabled(it) } },
                    onSoundChange = { scope.launch { configRepo.setSoundEnabled(it) } },
                    onSpeechChange = { scope.launch { configRepo.setSpeechEnabled(it) } }
                )

                else -> MoreTab(
                    quotes = config.customQuotes,
                    isCheckingUpdate = isCheckingUpdate,
                    updateStatusText = updateStatusText,
                    onAddQuote = {
                        editingQuoteIndex = null
                        quoteDraft = ""
                        showQuoteDialog = true
                    },
                    onResetQuotes = { scope.launch { configRepo.resetDefaultQuotes() } },
                    onEditQuote = { idx, quote ->
                        editingQuoteIndex = idx
                        quoteDraft = quote
                        showQuoteDialog = true
                    },
                    onDeleteQuote = { idx -> scope.launch { configRepo.deleteQuote(idx) } },
                    onCheckUpdate = {
                        if (!isCheckingUpdate) {
                            isCheckingUpdate = true
                            updateStatusText = null
                            scope.launch {
                                when (val res = UpdateChecker.checkLatestRelease()) {
                                    is UpdateCheckResult.UpdateAvailable -> {
                                        pendingRelease = res.info
                                        updateStatusText = "发现新版本 v${res.info.version}"
                                    }
                                    is UpdateCheckResult.UpToDate -> {
                                        updateStatusText = "当前已是最新版本（v${res.currentVersion}）"
                                        Toast.makeText(
                                            context,
                                            "当前已是最新版本（v${res.currentVersion}）",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                    is UpdateCheckResult.Failed -> {
                                        updateStatusText = res.message
                                        Toast.makeText(context, res.message, Toast.LENGTH_SHORT).show()
                                    }
                                }
                                isCheckingUpdate = false
                            }
                        }
                    }
                )
            }
        }
    }

    if (showQuoteDialog) {
        AlertDialog(
            onDismissRequest = { showQuoteDialog = false },
            containerColor = MoonSurface,
            title = {
                Text(
                    text = if (editingQuoteIndex == null) "新增台词" else "编辑台词",
                    color = MoonTextPrimary
                )
            },
            text = {
                OutlinedTextField(
                    value = quoteDraft,
                    onValueChange = { quoteDraft = it },
                    placeholder = { Text("输入哥伦比娅想说的话…", color = MoonTextSecondary) },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 4
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val trimmed = quoteDraft.trim()
                        if (trimmed.isNotEmpty()) {
                            val idx = editingQuoteIndex
                            scope.launch {
                                if (idx == null) configRepo.addQuote(trimmed)
                                else configRepo.updateQuote(idx, trimmed)
                            }
                        }
                        showQuoteDialog = false
                    }
                ) {
                    Text("保存", color = MoonPrimary)
                }
            },
            dismissButton = {
                TextButton(onClick = { showQuoteDialog = false }) {
                    Text("取消", color = MoonTextSecondary)
                }
            }
        )
    }

    pendingRelease?.let { info ->
        AlertDialog(
            onDismissRequest = { pendingRelease = null },
            containerColor = MoonSurface,
            title = {
                Text(
                    text = "☾ 发现新版本 v${info.version}",
                    color = MoonTextPrimary,
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "当前版本：v${UpdateChecker.APP_VERSION} → 最新版本：v${info.version}",
                        color = MoonPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = info.body,
                        color = MoonTextPrimary,
                        fontSize = 13.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MoonRowBg, RoundedCornerShape(10.dp))
                            .padding(10.dp)
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(info.apkDownloadUrl))
                        runCatching { context.startActivity(intent) }
                        pendingRelease = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MoonPrimary,
                        contentColor = MoonOnPrimary
                    ),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("前往下载更新")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRelease = null }) {
                    Text("暂不更新", color = MoonTextSecondary)
                }
            }
        )
    }
}

@Composable
private fun CompanionTab(
    context: Context,
    hasOverlayPermission: Boolean,
    hasNotifPermission: Boolean,
    hasBatteryOptIgnored: Boolean,
    allPermissionsGranted: Boolean,
    permissionsExpanded: Boolean,
    onTogglePermissions: () -> Unit,
    onRequestNotif: () -> Unit,
    serviceState: PetServiceState,
    semanticActions: List<SemanticPetAction>,
    actionsExpanded: Boolean,
    onToggleActions: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Collapsible Permissions Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MoonSurface),
            border = BorderStroke(1.dp, MoonBorder),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onTogglePermissions() },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (allPermissionsGranted) "权限已就绪" else "权限引导（请先完成授权）",
                        color = if (allPermissionsGranted) MoonPrimary else MoonTextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = if (permissionsExpanded) "收起" else "展开",
                        color = MoonTextSecondary,
                        fontSize = 12.sp
                    )
                }

                AnimatedVisibility(visible = permissionsExpanded) {
                    Column(
                        modifier = Modifier.padding(top = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PermissionRow(
                            label = "悬浮窗权限 (SYSTEM_ALERT_WINDOW)",
                            granted = hasOverlayPermission,
                            onRequest = {
                                context.startActivity(
                                    Intent(
                                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        Uri.parse("package:${context.packageName}")
                                    )
                                )
                            }
                        )
                        PermissionRow(
                            label = "通知栏权限 (POST_NOTIFICATIONS)",
                            granted = hasNotifPermission,
                            onRequest = onRequestNotif
                        )
                        PermissionRow(
                            label = "忽略电池优化（后台保活）",
                            granted = hasBatteryOptIgnored,
                            onRequest = { requestIgnoreBatteryOptimizations(context) }
                        )
                        Text(
                            text = "提示：国产系统建议同时开启「自启动 / 允许后台高耗电」，避免锁屏后清理桌宠服务。",
                            color = MoonTextSecondary,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }

        // Master Control Card
        MoonCard(title = "桌宠陪伴控制") {
            val statusText = when {
                !serviceState.isRunning -> "当前状态：休息中（未启动）"
                !serviceState.isVisible -> "当前状态：运行中（已隐身）"
                serviceState.isSleeping -> "当前状态：弯月安睡中"
                serviceState.isClickThrough -> "当前状态：桌面陪伴中（穿透模式）"
                else -> "当前状态：桌面陪伴中"
            }
            Text(text = statusText, color = MoonPrimary, fontSize = 14.sp)
            Spacer(modifier = Modifier.height(12.dp))

            Button(
                onClick = {
                    if (!hasOverlayPermission) {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:${context.packageName}")
                            )
                        )
                    } else if (serviceState.isRunning) {
                        PetForegroundService.sendAction(context, PetForegroundService.ACTION_STOP)
                    } else {
                        PetForegroundService.start(context)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (serviceState.isRunning && hasOverlayPermission) MoonDangerBg else MoonPrimary,
                    contentColor = if (serviceState.isRunning && hasOverlayPermission) MoonDangerText else MoonOnPrimary
                ),
                border = if (serviceState.isRunning && hasOverlayPermission) BorderStroke(1.dp, MoonDangerBorder) else null,
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(
                    text = when {
                        !hasOverlayPermission -> "请先授予悬浮窗权限"
                        serviceState.isRunning -> "停止哥伦比娅桌宠"
                        else -> "唤醒哥伦比娅到桌面"
                    },
                    fontWeight = FontWeight.Medium
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = { requestPinDesktopWidget(context) },
                modifier = Modifier.fillMaxWidth(),
                border = BorderStroke(1.dp, MoonBorder),
                colors = ButtonDefaults.outlinedButtonColors(containerColor = MoonRowBg),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(
                    text = "一键添加桌面小窝",
                    color = MoonTextPrimary,
                    fontWeight = FontWeight.Medium
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MoonSurfaceAlt),
                border = BorderStroke(1.dp, MoonBorder),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = "无法一键添加？开启方法：",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MoonTextPrimary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "• 方式 1（开启权限）：点击下方「前往应用权限」→ 权限管理 → 允许「桌面快捷方式」，再回来点一键添加",
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = MoonTextSecondary
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "• 方式 2（手动添加）：返回手机桌面长按空白处 → 添加小组件 → 找到「哥伦比娅桌宠」拖到桌面",
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = MoonTextSecondary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(
                            onClick = { openAppDetailsSettings(context) }
                        ) {
                            Text(
                                text = "前往应用权限",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MoonPrimary
                            )
                        }
                    }
                }
            }
        }

        // 11 Semantic Actions Panel
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MoonSurface),
            border = BorderStroke(1.dp, MoonBorder),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onToggleActions() },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "动作姿态面板（${semanticActions.size} 项）",
                        color = MoonTextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = if (actionsExpanded) "收起" else "展开",
                        color = MoonTextSecondary,
                        fontSize = 12.sp
                    )
                }

                AnimatedVisibility(visible = actionsExpanded) {
                    val gridActions = semanticActions.dropLast(1)
                    val bottomAction = semanticActions.last()
                    Column(
                        modifier = Modifier.padding(top = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (!serviceState.isRunning) {
                            Text(
                                text = "唤醒哥伦比娅到桌面后，点击即可切换对应完整动作姿态。",
                                color = MoonTextSecondary,
                                fontSize = 12.sp
                            )
                        }
                        gridActions.chunked(2).forEach { rowActions ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                rowActions.forEach { action ->
                                    val isSelected = serviceState.isRunning && (
                                        serviceState.activeTestClip == action.id ||
                                            (action.id == "idle_float" && serviceState.activeTestClip == null && !serviceState.isSleeping)
                                        )
                                    SemanticActionPill(
                                        label = action.label,
                                        selected = isSelected,
                                        enabled = serviceState.isRunning,
                                        modifier = Modifier.weight(1f),
                                        onClick = { PetForegroundService.playTestClip(context, action.id) }
                                    )
                                }
                            }
                        }
                        val isSleepSelected = serviceState.isRunning &&
                            (serviceState.isSleeping || serviceState.activeTestClip == bottomAction.id)
                        SemanticActionPill(
                            label = if (serviceState.isSleeping) "弯月安睡 · 点击唤醒" else bottomAction.label,
                            selected = isSleepSelected,
                            enabled = serviceState.isRunning,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { PetForegroundService.playTestClip(context, bottomAction.id) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CustomizeTab(
    config: PetConfig,
    onScaleChange: (Float) -> Unit,
    onDockDepthChange: (Float) -> Unit,
    onOpacityChange: (Float) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onEdgeDockChange: (Boolean) -> Unit,
    onRoamChange: (Boolean) -> Unit,
    onAutoSpiritChange: (Boolean) -> Unit,
    onLandscapeAutoHideChange: (Boolean) -> Unit,
    onLandscapeTranslucentChange: (Boolean) -> Unit,
    onClickThroughChange: (Boolean) -> Unit,
    onSquishChange: (Boolean) -> Unit,
    onSoundChange: (Boolean) -> Unit,
    onSpeechChange: (Boolean) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        MoonCard(title = "外观与音量调节") {
            MoonSliderRow(
                label = "角色大小缩放",
                valueText = "${((config.scaleFactor * 10).roundToInt() / 10f)}x",
                value = config.scaleFactor,
                valueRange = 0.6f..1.5f,
                onValueChange = onScaleChange
            )
            MoonSliderRow(
                label = "贴边收纳深度",
                valueText = "${(config.dockTuckedRatio * 100).roundToInt()}%",
                value = config.dockTuckedRatio,
                valueRange = 0.30f..0.65f,
                enabled = config.edgeDockEnabled,
                onValueChange = onDockDepthChange
            )
            MoonSliderRow(
                label = "悬浮窗透明度",
                valueText = "${(config.opacity * 100).roundToInt()}%",
                value = config.opacity,
                valueRange = 0.30f..1.0f,
                onValueChange = onOpacityChange
            )
            MoonSliderRow(
                label = "轻点音效音量",
                valueText = "${(config.soundVolume * 100).roundToInt()}%",
                value = config.soundVolume,
                valueRange = 0f..1f,
                enabled = config.soundEnabled,
                onValueChange = onVolumeChange
            )
        }

        MoonCard(title = "行为与交互开关") {
            MoonSwitchRow(
                title = "贴边 2 秒斜探头收纳",
                subtitle = "停靠屏幕左右边缘 2 秒后自动倾斜探头藏身",
                checked = config.edgeDockEnabled,
                onCheckedChange = onEdgeDockChange
            )
            MoonSwitchRow(
                title = "6 向自由漫步",
                subtitle = "关闭后仅保持待机小动作，不再自主走动",
                checked = config.roamEnabled,
                onCheckedChange = onRoamChange
            )
            MoonSwitchRow(
                title = "自动月灵互动",
                subtitle = "关闭后仅通过面板手动触发月灵互动",
                checked = config.autoSpiritEnabled,
                onCheckedChange = onAutoSpiritChange
            )
            MoonSwitchRow(
                title = "横屏自动退让",
                subtitle = "开启后横屏将贴边暂停漫步与随机动作，平板建议关闭",
                checked = config.landscapeAutoHide,
                onCheckedChange = onLandscapeAutoHideChange
            )
            MoonSwitchRow(
                title = "横屏时半透明",
                subtitle = "横屏状态下自动降低角色透明度，平板或横屏设备建议关闭",
                checked = config.landscapeTranslucentEnabled,
                onCheckedChange = onLandscapeTranslucentChange
            )
            MoonSwitchRow(
                title = "点击穿透模式",
                subtitle = "开启后悬浮窗不拦截屏幕触摸（可在通知栏关闭）",
                checked = config.clickThroughEnabled,
                onCheckedChange = onClickThroughChange
            )
            MoonSwitchRow(
                title = "轻点 Q 弹缩放",
                subtitle = "轻点角色时播放弹性果冻缩放效果",
                checked = config.squishEnabled,
                onCheckedChange = onSquishChange
            )
            MoonSwitchRow(
                title = "轻点音效",
                subtitle = "轻点角色时播放清脆提示音",
                checked = config.soundEnabled,
                onCheckedChange = onSoundChange
            )
            MoonSwitchRow(
                title = "头顶台词气泡",
                subtitle = "轻点或触发互动时显示月光台词气泡",
                checked = config.speechEnabled,
                onCheckedChange = onSpeechChange
            )
        }
    }
}

@Composable
private fun MoreTab(
    quotes: List<String>,
    isCheckingUpdate: Boolean,
    updateStatusText: String?,
    onAddQuote: () -> Unit,
    onResetQuotes: () -> Unit,
    onEditQuote: (Int, String) -> Unit,
    onDeleteQuote: (Int) -> Unit,
    onCheckUpdate: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        MoonCard(title = "版本与更新") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "当前版本：v${UpdateChecker.APP_VERSION}",
                        color = MoonTextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = updateStatusText ?: "点击检查 GitHub Releases 最新版本（非强制更新）",
                        color = MoonTextSecondary,
                        fontSize = 12.sp
                    )
                }
                OutlinedButton(
                    onClick = onCheckUpdate,
                    enabled = !isCheckingUpdate,
                    border = BorderStroke(1.dp, MoonBorder),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = MoonRowBg),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    if (isCheckingUpdate) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MoonPrimary
                        )
                    } else {
                        Text("检查更新", color = MoonTextPrimary, fontSize = 12.sp)
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "哥伦比娅动态桌宠（Columbina Desktop Pet）· 开源免费项目",
                color = MoonTextSecondary,
                fontSize = 11.sp
            )
        }

        MoonCard(title = "自定义台词（共 ${quotes.size} 条）") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onAddQuote,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MoonPrimary,
                        contentColor = MoonOnPrimary
                    ),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("新增台词", fontSize = 13.sp)
                }
                OutlinedButton(
                    onClick = onResetQuotes,
                    modifier = Modifier.weight(1f),
                    border = BorderStroke(1.dp, MoonBorder),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("恢复默认", color = MoonTextPrimary, fontSize = 13.sp)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                quotes.forEachIndexed { idx, quote ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MoonRowBg, RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = quote,
                            color = MoonTextPrimary,
                            fontSize = 13.sp,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { onEditQuote(idx, quote) }) {
                            Text("编辑", color = MoonPrimary, fontSize = 12.sp)
                        }
                        TextButton(
                            enabled = quotes.size > 1,
                            onClick = { onDeleteQuote(idx) }
                        ) {
                            Text(
                                "删除",
                                color = if (quotes.size > 1) MoonTextSecondary else MoonBorder,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SemanticActionPill(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) MoonSelectedBorder else MoonUnselectedBorder
        ),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (selected) MoonSelectedBg else Color.White,
            disabledContainerColor = MoonSurface
        )
    ) {
        Text(
            text = label,
            color = when {
                !enabled -> MoonTextSecondary
                selected -> MoonSelectedText
                else -> MoonTextPrimary
            },
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1
        )
    }
}

@Composable
private fun MoonCard(title: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MoonSurface),
        border = BorderStroke(1.dp, MoonBorder),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                color = MoonTextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(modifier = Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun MoonSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, color = MoonTextPrimary, fontSize = 14.sp)
            Text(text = subtitle, color = MoonTextSecondary, fontSize = 11.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = MoonOnPrimary,
                checkedTrackColor = MoonPrimary,
                uncheckedTrackColor = MoonSurfaceAlt,
                uncheckedBorderColor = MoonBorder
            )
        )
    }
}

@Composable
private fun MoonSliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    enabled: Boolean = true,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                color = if (enabled) MoonTextPrimary else MoonTextSecondary,
                fontSize = 13.sp
            )
            Text(
                text = valueText,
                color = if (enabled) MoonPrimary else MoonTextSecondary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            enabled = enabled,
            colors = SliderDefaults.colors(
                thumbColor = MoonPrimary,
                activeTrackColor = MoonPrimary,
                inactiveTrackColor = MoonSurfaceAlt
            )
        )
    }
}

@Composable
private fun PermissionRow(label: String, granted: Boolean, onRequest: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MoonRowBg, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = label, color = MoonTextPrimary, fontSize = 13.sp)
            Text(
                text = if (granted) "已授权" else "未授权",
                color = if (granted) MoonPrimary else MoonTextSecondary,
                fontSize = 12.sp
            )
        }
        if (!granted) {
            OutlinedButton(
                onClick = onRequest,
                border = BorderStroke(1.dp, MoonPrimary),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text("去授权", color = MoonPrimary, fontSize = 12.sp)
            }
        }
    }
}

private fun checkNotifPermission(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }
}

private fun checkBatteryOptimizationIgnored(context: Context): Boolean {
    val pm = context.getSystemService(PowerManager::class.java)
    return pm?.isIgnoringBatteryOptimizations(context.packageName) ?: true
}

@SuppressLint("BatteryLife")
private fun requestIgnoreBatteryOptimizations(context: Context) {
    val intent = Intent(
        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
        Uri.parse("package:${context.packageName}")
    )
    runCatching { context.startActivity(intent) }.onFailure {
        context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
    }
}

private fun requestPinDesktopWidget(context: Context) {
    val manager = AppWidgetManager.getInstance(context)
    val provider = ComponentName(context, ColumbinaWidgetProvider::class.java)
    val pinned = manager.isRequestPinAppWidgetSupported &&
        runCatching { manager.requestPinAppWidget(provider, null, null) }.getOrDefault(false)
    if (pinned) {
        Toast.makeText(
            context,
            "已发起添加请求，未弹出请看下方指引",
            Toast.LENGTH_SHORT
        ).show()
    } else {
        Toast.makeText(
            context,
            "当前桌面不支持一键添加，请长按桌面空白处 → 小组件 → 添加「哥伦比娅桌宠」",
            Toast.LENGTH_LONG
        ).show()
    }
}

private fun openAppDetailsSettings(context: Context) {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.parse("package:${context.packageName}")
    )
    runCatching { context.startActivity(intent) }.onFailure {
        context.startActivity(Intent(Settings.ACTION_SETTINGS))
    }
}
