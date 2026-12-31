package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ControlCamera
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.TrackChanges
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ai.configureAppCheck
import com.example.network.LocalNetworkHelper
import com.example.ui.VmsRoute
import com.example.ui.VmsViewModel
import com.example.ui.screens.AiTrackingScreen
import com.example.ui.screens.AnalyticsScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.DevicesScreen
import com.example.ui.screens.EventsScreen
import com.example.ui.screens.LiveViewScreen
import com.example.ui.screens.LockScreen
import com.example.ui.screens.ModelProfilesScreen
import com.example.ui.screens.MoreHubScreen
import com.example.ui.screens.NetworkScreen
import com.example.ui.screens.PlaybackScreen
import com.example.ui.screens.PtzControlScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.StorageScreen
import com.example.ui.theme.MyApplicationTheme

private data class NavDestination(
    val route: VmsRoute,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

class MainActivity : ComponentActivity() {
    private var activeVm: VmsViewModel? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Initialize local network routing helper before any socket/probe calls.
        LocalNetworkHelper.init(this)
        // Configure App Check with launch intent before Compose UI, ViewModels, or Firebase AI calls.
        configureAppCheck(this, intent)
        enableEdgeToEdge()
        setContent {
            MyApplicationTheme {
                val vm: VmsViewModel = viewModel()
                activeVm = vm
                CctvVmsApp(vm)
            }
        }
    }

    override fun onPause() {
        super.onPause()
        activeVm?.onAppPaused()
    }

    override fun onResume() {
        super.onResume()
        activeVm?.onAppResumed()
    }
}

@Composable
private fun CctvVmsApp(viewModel: VmsViewModel) {
    val isLocked by viewModel.isLocked.collectAsStateWithLifecycle()
    val cameras by viewModel.cameras.collectAsStateWithLifecycle()
    val layouts by viewModel.layouts.collectAsStateWithLifecycle()
    val events by viewModel.events.collectAsStateWithLifecycle()
    val logs by viewModel.connectionLogs.collectAsStateWithLifecycle()
    val recordings by viewModel.recordings.collectAsStateWithLifecycle()
    val aiHistory by viewModel.aiHistory.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val modelProfiles by viewModel.modelProfiles.collectAsStateWithLifecycle()
    val analytics by viewModel.analytics.collectAsStateWithLifecycle()
    val network by viewModel.networkSnapshot.collectAsStateWithLifecycle()
    val storage by viewModel.storageStats.collectAsStateWithLifecycle()
    val banner by viewModel.statusBanner.collectAsStateWithLifecycle()

    val gridMode by viewModel.gridMode.collectAsStateWithLifecycle()
    val streamQuality by viewModel.streamQuality.collectAsStateWithLifecycle()
    val orderedIds by viewModel.orderedCameraIds.collectAsStateWithLifecycle()
    val rotationPage by viewModel.rotationPage.collectAsStateWithLifecycle()
    val rotationSeconds by viewModel.rotationSeconds.collectAsStateWithLifecycle()
    val isFullscreen by viewModel.isFullscreen.collectAsStateWithLifecycle()
    val isCompareMode by viewModel.isCompareMode.collectAsStateWithLifecycle()
    val privacyMaskPreview by viewModel.privacyMaskPreview.collectAsStateWithLifecycle()
    val recordingCameraId by viewModel.isRecordingCameraId.collectAsStateWithLifecycle()

    val isScanningOnvif by viewModel.isScanningOnvif.collectAsStateWithLifecycle()
    val onvifDevices by viewModel.onvifDevices.collectAsStateWithLifecycle()
    val isScanningLan by viewModel.isScanningLan.collectAsStateWithLifecycle()
    val lanScanProgress by viewModel.lanScanProgress.collectAsStateWithLifecycle()
    val lanHosts by viewModel.lanHosts.collectAsStateWithLifecycle()
    val probeInProgress by viewModel.probeInProgress.collectAsStateWithLifecycle()
    val lastProbeMetrics by viewModel.lastProbeMetrics.collectAsStateWithLifecycle()

    val selectedPtzId by viewModel.selectedPtzCameraId.collectAsStateWithLifecycle()
    val ptzSpeed by viewModel.ptzSpeed.collectAsStateWithLifecycle()
    val ptzStatus by viewModel.ptzStatus.collectAsStateWithLifecycle()
    val ptzFeedback by viewModel.ptzFeedback.collectAsStateWithLifecycle()
    val isPatrolling by viewModel.isPatrolling.collectAsStateWithLifecycle()

    val context = LocalContext.current
    var currentRoute by remember { mutableStateOf(VmsRoute.DASHBOARD) }
    var openAddCameraFlag by remember { mutableStateOf(false) }
    var localPermRequestedOnce by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    val localNetworkPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.refreshSystemStats()
        if (granted) {
            viewModel.showMessage("Đã cấp quyền Mạng cục bộ (LAN) — sẵn sàng kết nối camera.")
        } else {
            viewModel.showMessage("Chưa cấp quyền Mạng cục bộ. Camera trong Wi-Fi/LAN sẽ bị Android chặn.")
        }
    }

    val requestLocalNetworkPermission: () -> Unit = {
        if (LocalNetworkHelper.requiresRuntimePermission()) {
            localNetworkPermissionLauncher.launch(LocalNetworkHelper.PERMISSION_ACCESS_LOCAL_NETWORK)
        } else {
            viewModel.refreshSystemStats()
        }
    }

    LaunchedEffect(Unit) {
        if (!localPermRequestedOnce && LocalNetworkHelper.requiresRuntimePermission() && !LocalNetworkHelper.hasPermission(context)) {
            localPermRequestedOnce = true
            localNetworkPermissionLauncher.launch(LocalNetworkHelper.PERMISSION_ACCESS_LOCAL_NETWORK)
        }
    }

    LaunchedEffect(banner) {
        banner?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessage()
        }
    }

    if (isLocked && settings.pinEnabled) {
        LockScreen(onVerifyPin = { pin -> viewModel.unlockWithPin(pin) })
        return
    }

    val unreadAlerts = events.count { !it.acknowledged && (it.severity == "CRITICAL" || it.severity == "WARNING") }

    val primaryBottomNav = listOf(
        NavDestination(VmsRoute.DASHBOARD, "Tổng quan", Icons.Filled.Dashboard, Icons.Outlined.Dashboard),
        NavDestination(VmsRoute.LIVE, "Trực tiếp", Icons.Filled.GridView, Icons.Outlined.GridView),
        NavDestination(VmsRoute.DEVICES, "Thiết bị", Icons.Filled.Devices, Icons.Outlined.Devices),
        NavDestination(VmsRoute.EVENTS, "Sự kiện", Icons.Filled.Notifications, Icons.Outlined.Notifications),
        NavDestination(VmsRoute.MORE, "Mô-đun", Icons.Filled.Apps, Icons.Outlined.Apps)
    )

    val secondaryRoutes = setOf(
        VmsRoute.AI_TRACKING, VmsRoute.MODEL_PROFILES, VmsRoute.PTZ, VmsRoute.PLAYBACK, VmsRoute.NETWORK,
        VmsRoute.ANALYTICS, VmsRoute.STORAGE, VmsRoute.SETTINGS
    )

    if (currentRoute != VmsRoute.DASHBOARD) {
        BackHandler {
            if (currentRoute in secondaryRoutes) {
                currentRoute = VmsRoute.MORE
            } else if (isFullscreen) {
                viewModel.setFullscreen(false)
            } else {
                currentRoute = VmsRoute.DASHBOARD
            }
        }
    }

    val openAddCamera: () -> Unit = {
        openAddCameraFlag = true
        currentRoute = VmsRoute.DEVICES
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 700.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!useRail && !isFullscreen) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                        primaryBottomNav.forEach { dest ->
                            val selected = currentRoute == dest.route ||
                                (dest.route == VmsRoute.MORE && currentRoute in secondaryRoutes)
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentRoute = dest.route },
                                icon = {
                                    if (dest.route == VmsRoute.EVENTS && unreadAlerts > 0) {
                                        BadgedBox(badge = { Badge { Text("$unreadAlerts") } }) {
                                            Icon(
                                                if (selected) dest.selectedIcon else dest.unselectedIcon,
                                                contentDescription = dest.label
                                            )
                                        }
                                    } else {
                                        Icon(
                                            if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = dest.label
                                        )
                                    }
                                },
                                label = { Text(dest.label, maxLines = 1) },
                                modifier = Modifier.testTag("nav_${dest.route.route}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail && !isFullscreen) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.windowInsetsPadding(WindowInsets(0))
                    ) {
                        val railItems = listOf(
                            VmsRoute.DASHBOARD to Icons.Filled.Dashboard,
                            VmsRoute.LIVE to Icons.Filled.GridView,
                            VmsRoute.DEVICES to Icons.Filled.Devices,
                            VmsRoute.AI_TRACKING to Icons.Filled.TrackChanges,
                            VmsRoute.MODEL_PROFILES to Icons.Filled.Memory,
                            VmsRoute.PTZ to Icons.Filled.ControlCamera,
                            VmsRoute.PLAYBACK to Icons.Filled.History,
                            VmsRoute.EVENTS to Icons.Filled.Notifications,
                            VmsRoute.NETWORK to Icons.Filled.Router,
                            VmsRoute.ANALYTICS to Icons.Filled.Analytics,
                            VmsRoute.STORAGE to Icons.Filled.Storage,
                            VmsRoute.SETTINGS to Icons.Filled.Settings
                        )
                        railItems.forEach { (r, icon) ->
                            NavigationRailItem(
                                selected = currentRoute == r,
                                onClick = { currentRoute = r },
                                icon = { Icon(icon, contentDescription = r.route) },
                                label = { Text(r.route.replaceFirstChar(Char::uppercase), maxLines = 1) }
                            )
                        }
                    }
                }

                Column(modifier = Modifier.weight(1f).fillMaxSize()) {
                    if (LocalNetworkHelper.requiresRuntimePermission() &&
                        !network.hasLocalNetworkPermission &&
                        currentRoute != VmsRoute.NETWORK
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Security,
                                    contentDescription = stringResource(R.string.lan_perm_title),
                                    tint = MaterialTheme.colorScheme.onErrorContainer
                                )
                                Text(
                                    text = stringResource(R.string.lan_perm_title),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = requestLocalNetworkPermission,
                                    colors = ButtonDefaults.textButtonColors(
                                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                                    ),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("grant_local_network_banner_button")
                                ) {
                                    Text(stringResource(R.string.action_grant_lan))
                                }
                            }
                        }
                    }
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        AnimatedContent(
                            targetState = currentRoute,
                            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
                            label = "vms_screen_transition"
                        ) { target ->
                        when (target) {
                            VmsRoute.DASHBOARD -> DashboardScreen(
                                cameras = cameras,
                                analytics = analytics,
                                events = events,
                                network = network,
                                storage = storage,
                                pinEnabled = settings.pinEnabled,
                                onNavigate = { currentRoute = it },
                                onRefreshAll = {
                                    viewModel.refreshSystemStats()
                                    cameras.forEach { viewModel.checkCameraNow(it.id) }
                                },
                                onOpenAddCamera = openAddCamera
                            )
                            VmsRoute.LIVE -> LiveViewScreen(
                                viewModel = viewModel,
                                cameras = cameras,
                                layouts = layouts,
                                gridMode = gridMode,
                                streamQuality = streamQuality,
                                orderedIds = orderedIds,
                                rotationPage = rotationPage,
                                rotationSeconds = rotationSeconds,
                                isFullscreen = isFullscreen,
                                isCompareMode = isCompareMode,
                                privacyMaskPreview = privacyMaskPreview,
                                lowBandwidth = settings.lowBandwidthMode,
                                preferTcpRtsp = settings.preferTcpRtsp,
                                recordingCameraId = recordingCameraId,
                                onOpenAddCamera = openAddCamera,
                                onNavigateNetwork = { currentRoute = VmsRoute.NETWORK }
                            )
                            VmsRoute.DEVICES -> DevicesScreen(
                                viewModel = viewModel,
                                cameras = cameras,
                                openAddDialogInitially = openAddCameraFlag,
                                onConsumeAddDialogFlag = { openAddCameraFlag = false },
                                onNavigateNetwork = { currentRoute = VmsRoute.NETWORK }
                            )
                            VmsRoute.PTZ -> PtzControlScreen(
                                viewModel = viewModel,
                                cameras = cameras,
                                selectedCameraId = selectedPtzId,
                                ptzSpeed = ptzSpeed,
                                ptzStatus = ptzStatus,
                                ptzFeedback = ptzFeedback,
                                isPatrolling = isPatrolling
                            )
                            VmsRoute.PLAYBACK -> PlaybackScreen(
                                viewModel = viewModel,
                                recordings = recordings
                            )
                            VmsRoute.EVENTS -> EventsScreen(
                                viewModel = viewModel,
                                cameras = cameras,
                                events = events,
                                logs = logs
                            )
                            VmsRoute.NETWORK -> NetworkScreen(
                                viewModel = viewModel,
                                cameras = cameras,
                                network = network,
                                isScanningOnvif = isScanningOnvif,
                                onvifDevices = onvifDevices,
                                isScanningLan = isScanningLan,
                                lanScanProgress = lanScanProgress,
                                lanHosts = lanHosts,
                                probeInProgress = probeInProgress,
                                lastProbeMetrics = lastProbeMetrics,
                                onRequestLocalNetworkPermission = requestLocalNetworkPermission,
                                onOpenAppSettings = { LocalNetworkHelper.openAppSettings(context) }
                            )
                            VmsRoute.ANALYTICS -> AnalyticsScreen(
                                cameras = cameras,
                                analytics = analytics,
                                bandwidth = viewModel.bandwidthRecommendation()
                            )
                            VmsRoute.AI_TRACKING -> AiTrackingScreen(
                                viewModel = viewModel,
                                cameras = cameras,
                                settings = settings,
                                aiHistory = aiHistory
                            )
                            VmsRoute.STORAGE -> StorageScreen(
                                viewModel = viewModel,
                                storage = storage,
                                settings = settings
                            )
                            VmsRoute.SETTINGS -> SettingsScreen(
                                viewModel = viewModel,
                                settings = settings
                            )
                            VmsRoute.MODEL_PROFILES -> ModelProfilesScreen(
                                viewModel = viewModel,
                                profiles = modelProfiles
                            )
                            VmsRoute.MORE -> MoreHubScreen(
                                onNavigate = { currentRoute = it }
                            )
                            }
                        }
                    }
                }
            }
        }
    }
}
