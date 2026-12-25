package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EventNote
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.VmsTab
import com.example.ui.CctvUiState
import com.example.ui.CctvViewModel
import com.example.ui.components.AutoScanSheet
import com.example.ui.components.ManualAddSheet
import com.example.ui.screens.CameraWallScreen
import com.example.ui.screens.DigitalTwinScreen
import com.example.ui.screens.ForensicScreen
import com.example.ui.screens.LiveCameraScreen
import com.example.ui.screens.NetworkHealthScreen
import com.example.ui.screens.SystemSecurityScreen
import com.example.ui.theme.CarbonCard
import com.example.ui.theme.CctvAppTheme
import com.example.ui.theme.TacticalCyan
import com.example.ui.theme.TacticalCyanDim
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary

private data class NavTabItem(
    val tab: VmsTab,
    val label: String,
    val icon: ImageVector,
)

private val vmsNavItems = listOf(
    NavTabItem(VmsTab.WALL, "Tường cam", Icons.Default.GridView),
    NavTabItem(VmsTab.EVENTS, "Sự kiện", Icons.Default.EventNote),
    NavTabItem(VmsTab.TWIN, "Bản đồ 2D", Icons.Default.Layers),
    NavTabItem(VmsTab.HEALTH, "Sức khỏe", Icons.Default.NetworkCheck),
    NavTabItem(VmsTab.SYSTEM, "Bảo mật", Icons.Default.Shield),
)

class MainActivity : ComponentActivity() {

    private val viewModel: CctvViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        setContent {
            CctvAppTheme {
                val state by viewModel.uiState.collectAsStateWithLifecycle()
                val snackbarHostState = remember { SnackbarHostState() }

                LaunchedEffect(state.snackbarMessage) {
                    val msg = state.snackbarMessage ?: return@LaunchedEffect
                    snackbarHostState.showSnackbar(msg)
                    viewModel.clearSnackbar()
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    val activeCam = state.cameras.firstOrNull { it.id == state.activeCameraId }
                    if (activeCam != null) {
                        LiveCameraScreen(
                            camera = activeCam,
                            canEdit = state.activeRole.canEdit,
                            canOperatePtz = state.activeRole.canPtz,
                            isPatrolRunning = state.isPatrolRunning,
                            ptzStatus = state.ptzStatus,
                            ptzStatusSuccess = state.ptzStatusSuccess,
                            presets = state.presets,
                            onBack = viewModel::closeLiveCamera,
                            onEdit = { viewModel.openEditCamera(activeCam) },
                            onToggleTransport = { viewModel.toggleCameraTransport(activeCam) },
                            onMovePtz = { p, t, z -> viewModel.movePtz(activeCam, p, t, z) },
                            onStopPtz = { viewModel.stopPtz(activeCam) },
                            onHome = { viewModel.gotoHome(activeCam) },
                            onSetAutoReturn = { sec -> viewModel.setAutoReturnHome(activeCam, sec) },
                            onTogglePatrol = { viewModel.toggleSmartPatrol(activeCam) },
                            onRefreshPresets = { viewModel.loadPresets(activeCam) },
                            onGotoPreset = { preset -> viewModel.gotoPreset(activeCam, preset) },
                            onSavePreset = { name -> viewModel.savePreset(activeCam, name) },
                            onStreamState = { online, stalled ->
                                viewModel.reportStreamState(activeCam, online, stalled)
                            },
                            onSelfHealStep = { action ->
                                viewModel.reportSelfHealAction(activeCam, action)
                            },
                            onVisionMetrics = { metrics ->
                                viewModel.reportVisionMetrics(activeCam, metrics)
                            },
                            onMessage = viewModel::showMessage,
                        )
                    } else {
                        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                            val useRail = maxWidth >= 600.dp
                            if (useRail) {
                                Row(modifier = Modifier.fillMaxSize()) {
                                    VmsNavigationRail(
                                        activeTab = state.activeTab,
                                        onSelect = viewModel::setTab,
                                    )
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight(),
                                    ) {
                                        VmsTabContent(state = state, viewModel = viewModel)
                                    }
                                }
                            } else {
                                Column(modifier = Modifier.fillMaxSize()) {
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxSize(),
                                    ) {
                                        VmsTabContent(state = state, viewModel = viewModel)
                                    }
                                    VmsNavigationBar(
                                        activeTab = state.activeTab,
                                        onSelect = viewModel::setTab,
                                    )
                                }
                            }
                        }
                    }

                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(bottom = if (activeCam != null) 16.dp else 88.dp, start = 16.dp, end = 16.dp),
                    )

                    if (state.showScanSheet) {
                        AutoScanSheet(
                            discovery = state.discoveryState,
                            onStartScan = viewModel::startLanScan,
                            onStopScan = viewModel::stopLanScan,
                            onSelectDevice = { discovered -> viewModel.openManualAdd(discovered) },
                            onOpenManualAdd = { viewModel.openManualAdd(null) },
                            onDismiss = viewModel::closeScanSheet,
                        )
                    }

                    if (state.showAddDialog) {
                        ManualAddSheet(
                            editingCamera = state.editingCamera,
                            prefillDiscovered = state.prefillDiscovered,
                            isProbingOnvif = state.isProbingOnvif,
                            probeResult = state.probeResult,
                            onProbeOnvif = viewModel::probeOnvif,
                            onSave = viewModel::saveCamera,
                            onDismiss = viewModel::closeAddDialog,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VmsTabContent(
    state: CctvUiState,
    viewModel: CctvViewModel,
) {
    when (state.activeTab) {
        VmsTab.WALL -> CameraWallScreen(
            state = state,
            onOpenScan = viewModel::openScanSheet,
            onOpenManualAdd = { viewModel.openManualAdd(null) },
            onLayoutChange = viewModel::setLayoutMode,
            onSearchChange = viewModel::setSearchQuery,
            onBrandFilterChange = viewModel::setBrandFilter,
            onGroupFilterChange = viewModel::setGroupFilter,
            onOpenCamera = viewModel::openCamera,
            onEditCamera = viewModel::openEditCamera,
            onDeleteCamera = viewModel::deleteCamera,
            onMoveOrder = viewModel::moveCameraOrder,
            onStreamState = viewModel::reportStreamState,
            onSelfHealStep = viewModel::reportSelfHealAction,
        )

        VmsTab.EVENTS -> ForensicScreen(
            events = state.events,
            cameras = state.cameras,
            canExport = state.activeRole.canExport,
            canEdit = state.activeRole.canEdit,
            onOpenCamera = viewModel::openCamera,
            onExportCsv = viewModel::logExportReport,
            onClearEvents = viewModel::clearEvents,
            onMessage = viewModel::showMessage,
        )

        VmsTab.TWIN -> DigitalTwinScreen(
            cameras = state.cameras,
            analysis = state.digitalTwinAnalysis,
            canEdit = state.activeRole.canEdit,
            onUpdatePlacement = viewModel::updateTwinPlacement,
            onMessage = viewModel::showMessage,
        )

        VmsTab.HEALTH -> NetworkHealthScreen(
            cameras = state.cameras,
            healthMap = state.healthMap,
            topology = state.topology,
            isBenchmarking = state.isBenchmarking,
            onRunBenchmark = viewModel::runHealthBenchmarkAll,
            onOpenCamera = viewModel::openCamera,
        )

        VmsTab.SYSTEM -> SystemSecurityScreen(
            activeRole = state.activeRole,
            adminPinSet = state.adminPinHash.isNotEmpty(),
            keystoreReady = state.keystoreReady,
            auditLogs = state.auditLogs,
            onSwitchRole = viewModel::switchRole,
            onSetAdminPin = viewModel::setAdminPin,
            onClearAuditLogs = viewModel::clearAuditLogs,
        )
    }
}

@Composable
private fun VmsNavigationBar(
    activeTab: VmsTab,
    onSelect: (VmsTab) -> Unit,
) {
    NavigationBar(
        containerColor = CarbonCard,
        windowInsets = WindowInsets.navigationBars,
    ) {
        vmsNavItems.forEach { item ->
            val selected = item.tab == activeTab
            NavigationBarItem(
                selected = selected,
                onClick = { onSelect(item.tab) },
                icon = {
                    Icon(
                        imageVector = item.icon,
                        contentDescription = item.label,
                    )
                },
                label = {
                    Text(
                        text = item.label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = TacticalCyan,
                    selectedTextColor = TacticalCyan,
                    indicatorColor = TacticalCyanDim,
                    unselectedIconColor = TextMuted,
                    unselectedTextColor = TextMuted,
                ),
                modifier = Modifier.testTag("nav_tab_${item.tab.name.lowercase()}"),
            )
        }
    }
}

@Composable
private fun VmsNavigationRail(
    activeTab: VmsTab,
    onSelect: (VmsTab) -> Unit,
) {
    NavigationRail(
        containerColor = CarbonCard,
        windowInsets = WindowInsets.statusBars,
    ) {
        vmsNavItems.forEach { item ->
            val selected = item.tab == activeTab
            NavigationRailItem(
                selected = selected,
                onClick = { onSelect(item.tab) },
                icon = {
                    Icon(
                        imageVector = item.icon,
                        contentDescription = item.label,
                    )
                },
                label = {
                    Text(
                        text = item.label,
                        maxLines = 1,
                        color = if (selected) TacticalCyan else TextPrimary,
                    )
                },
                colors = NavigationRailItemDefaults.colors(
                    selectedIconColor = TacticalCyan,
                    selectedTextColor = TacticalCyan,
                    indicatorColor = TacticalCyanDim,
                    unselectedIconColor = TextMuted,
                    unselectedTextColor = TextMuted,
                ),
                modifier = Modifier.testTag("nav_rail_${item.tab.name.lowercase()}"),
            )
        }
    }
}
