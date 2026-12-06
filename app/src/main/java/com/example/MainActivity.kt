package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.FolderCopy
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.ui.MonitorViewModel
import com.example.ui.ScheduleDraft
import com.example.ui.SubscriptionViewModel
import com.example.ui.TelePulseViewModel
import com.example.ui.screens.AdminPanelScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.BotSetupScreen
import com.example.ui.screens.BroadcastScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.LogsScreen
import com.example.ui.screens.MonitorScreen
import com.example.ui.screens.ReportsScreen
import com.example.ui.screens.ScheduleEditorScreen
import com.example.ui.screens.SchedulesScreen
import com.example.ui.screens.SubscriptionScreen
import com.example.ui.screens.WebPanelScreen
import com.example.ui.screens.performSignOut
import com.example.ui.theme.TelePulseTheme
import com.example.worker.MonitorNotificationHelper
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

private enum class TelePulseDestination(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTagName: String
) {
    SCHEDULES(
        labelRes = R.string.nav_schedules,
        selectedIcon = Icons.Filled.Schedule,
        unselectedIcon = Icons.Outlined.Schedule,
        testTagName = "nav_schedules"
    ),
    REPORTS(
        labelRes = R.string.nav_reports,
        selectedIcon = Icons.Filled.Assessment,
        unselectedIcon = Icons.Outlined.Assessment,
        testTagName = "nav_reports"
    ),
    LIBRARY(
        labelRes = R.string.nav_library,
        selectedIcon = Icons.Filled.FolderCopy,
        unselectedIcon = Icons.Outlined.FolderCopy,
        testTagName = "nav_library"
    ),
    LOGS(
        labelRes = R.string.nav_logs,
        selectedIcon = Icons.Filled.History,
        unselectedIcon = Icons.Outlined.History,
        testTagName = "nav_logs"
    ),
    BOT_SETUP(
        labelRes = R.string.nav_bot_setup,
        selectedIcon = Icons.Filled.SmartToy,
        unselectedIcon = Icons.Outlined.SmartToy,
        testTagName = "nav_bot_setup"
    )
}

class MainActivity : ComponentActivity() {
    private val openMonitorTrigger = mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (intent?.getBooleanExtra(MonitorNotificationHelper.EXTRA_OPEN_MONITOR, false) == true) {
            openMonitorTrigger.value += 1
        }
        val appContainer = (application as TelePulseApplication).container
        setContent {
            TelePulseTheme {
                TelePulseAuthRoot(
                    appContainer = appContainer,
                    openMonitorSignal = openMonitorTrigger.value
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(MonitorNotificationHelper.EXTRA_OPEN_MONITOR, false)) {
            openMonitorTrigger.value += 1
        }
    }
}

@Composable
private fun TelePulseAuthRoot(
    appContainer: AppContainer,
    openMonitorSignal: Int
) {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose {
            Firebase.auth.removeAuthStateListener(listener)
        }
    }

    val signedInUser = currentUser
    if (signedInUser == null) {
        AuthScreen(
            onAuthSuccess = {
                currentUser = Firebase.auth.currentUser
            }
        )
    } else {
        key(signedInUser.uid) {
            AuthenticatedTelePulseApp(
                appContainer = appContainer,
                firebaseUser = signedInUser,
                openMonitorSignal = openMonitorSignal
            )
        }
    }
}

@Composable
private fun AuthenticatedTelePulseApp(
    appContainer: AppContainer,
    firebaseUser: FirebaseUser,
    openMonitorSignal: Int
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: TelePulseViewModel = viewModel(
        factory = TelePulseViewModel.Factory(appContainer)
    )
    val subscriptionViewModel: SubscriptionViewModel = viewModel(
        key = firebaseUser.uid,
        factory = viewModelFactory {
            initializer {
                SubscriptionViewModel(
                    repository = appContainer.subscriptionRepository,
                    gatewayManager = appContainer.paymentGatewayManager,
                    currentUserId = firebaseUser.uid,
                    userEmail = firebaseUser.email.orEmpty(),
                    userDisplayName = firebaseUser.displayName.orEmpty(),
                    emailVerified = firebaseUser.isEmailVerified
                )
            }
        }
    )

    val monitorViewModel: MonitorViewModel = viewModel(
        key = "monitor_${firebaseUser.uid}",
        factory = MonitorViewModel.Factory(
            application = appContainer.application,
            repository = appContainer.monitorRepository
        )
    )

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val subState by subscriptionViewModel.uiState.collectAsStateWithLifecycle()
    val monitorState by monitorViewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var currentTab by rememberSaveable { mutableStateOf(TelePulseDestination.SCHEDULES) }
    var activeEditorDraft by remember { mutableStateOf<ScheduleDraft?>(null) }
    var showWebPanel by rememberSaveable { mutableStateOf(false) }
    var showBroadcast by rememberSaveable { mutableStateOf(false) }
    var showMonitor by rememberSaveable { mutableStateOf(openMonitorSignal > 0) }
    var showSubscription by rememberSaveable { mutableStateOf(false) }
    var showAdminPanel by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(openMonitorSignal) {
        if (openMonitorSignal > 0) {
            showMonitor = true
        }
    }

    LaunchedEffect(Unit) {
        viewModel.snackbarEvents.collectLatest { message ->
            snackbarHostState.showSnackbar(message)
        }
    }
    LaunchedEffect(Unit) {
        subscriptionViewModel.events.collectLatest { message ->
            snackbarHostState.showSnackbar(message)
        }
    }
    LaunchedEffect(Unit) {
        monitorViewModel.events.collectLatest { message ->
            snackbarHostState.showSnackbar(message)
        }
    }
    LaunchedEffect(firebaseUser.uid) {
        viewModel.startRealtimeCloudSync(firebaseUser.uid)
        monitorViewModel.refreshOverview(silent = true)
    }

    fun requestNewSchedule(draft: ScheduleDraft) {
        if (!subState.canUseMobileApp()) {
            scope.launch {
                snackbarHostState.showSnackbar("Your subscription has expired or is suspended. Renew to create schedules.")
            }
            showSubscription = true
            return
        }
        val maxAllowed = subState.maxAllowedSchedules()
        if (!subState.isAdmin && draft.id == null && uiState.schedules.size >= maxAllowed) {
            scope.launch {
                snackbarHostState.showSnackbar("Your ${subState.subscription?.planName ?: "Starter Trial"} plan allows up to $maxAllowed schedules. Upgrade for more.")
            }
            showSubscription = true
            return
        }
        activeEditorDraft = draft
    }

    fun handleSignOut() {
        performSignOut(
            credentialManager = credentialManager,
            scope = scope,
            onBeforeSignOut = {
                subscriptionViewModel.cancelStreamsForSignOut()
                monitorViewModel.clearForSignOut()
                viewModel.stopRealtimeCloudSync()
                viewModel.stopWebPanel()
            }
        )
    }

    if (
        currentTab != TelePulseDestination.SCHEDULES &&
        activeEditorDraft == null &&
        !showWebPanel &&
        !showBroadcast &&
        !showMonitor &&
        !showSubscription &&
        !showAdminPanel
    ) {
        BackHandler {
            currentTab = TelePulseDestination.SCHEDULES
        }
    }

    if (showAdminPanel && subState.isAdmin) {
        AdminPanelScreen(
            subState = subState,
            webPanelState = uiState.webPanel,
            onStartWebPanel = viewModel::startWebPanel,
            onRegenerateAdminPin = viewModel::regenerateWebPanelAdminPin,
            onApprovePayment = subscriptionViewModel::adminApprovePayment,
            onRejectPayment = subscriptionViewModel::adminRejectPayment,
            onVerifyRazorpayOrder = subscriptionViewModel::adminVerifyRazorpayOrder,
            onUpdateSubscriber = subscriptionViewModel::adminUpdateSubscriber,
            onExtendSubscriberDays = subscriptionViewModel::adminExtendSubscriberDays,
            onSaveUserGroup = subscriptionViewModel::adminSaveUserGroup,
            onDeleteUserGroup = subscriptionViewModel::adminDeleteUserGroup,
            onAssignUserGroup = subscriptionViewModel::adminAssignUserGroupToClient,
            onApplyGroupToAllMembers = subscriptionViewModel::adminApplyGroupToAllMembers,
            onSavePlan = subscriptionViewModel::adminSavePlan,
            onDeletePlan = subscriptionViewModel::adminDeletePlan,
            onSaveBillingConfig = subscriptionViewModel::adminSaveBillingConfig,
            onBack = { showAdminPanel = false }
        )
        return
    }

    if (showSubscription) {
        SubscriptionScreen(
            subState = subState,
            onStartCheckout = subscriptionViewModel::startCheckout,
            onSubmitPaymentReference = subscriptionViewModel::submitPaymentReference,
            onCheckRazorpayStatus = subscriptionViewModel::checkMyRazorpayOrder,
            onClearActiveCheckout = subscriptionViewModel::clearActiveCheckout,
            onBuildPayuHtml = subscriptionViewModel::buildPayuAutoPostHtml,
            onOpenAdminPanel = {
                if (subState.isAdmin) {
                    showSubscription = false
                    showAdminPanel = true
                }
            },
            onBack = { showSubscription = false }
        )
        return
    }

    if (showWebPanel) {
        WebPanelScreen(
            webPanelState = uiState.webPanel,
            subState = subState,
            onStart = viewModel::startWebPanel,
            onStop = viewModel::stopWebPanel,
            onRegeneratePin = viewModel::regenerateWebPanelPin,
            onDisconnectAll = viewModel::disconnectAllWebPanelSessions,
            onOpenSubscription = {
                showWebPanel = false
                showSubscription = true
            },
            onOpenAdminPanel = {
                if (subState.isAdmin) {
                    showWebPanel = false
                    showAdminPanel = true
                }
            },
            onBack = { showWebPanel = false }
        )
        return
    }

    if (showBroadcast) {
        BroadcastScreen(
            broadcastState = uiState.broadcast,
            savedRecipients = uiState.groups,
            savedTemplates = uiState.templates,
            defaultChatId = uiState.botConfig.defaultChatId,
            onSendBroadcast = viewModel::sendBroadcast,
            onClearOutcome = viewModel::clearBroadcastOutcome,
            onBack = { showBroadcast = false }
        )
        return
    }

    if (showMonitor) {
        MonitorScreen(
            uiState = monitorState,
            snackbarHostState = snackbarHostState,
            onStartLiveSync = monitorViewModel::startLiveSync,
            onStopLiveSync = monitorViewModel::stopLiveSync,
            onSelectSection = monitorViewModel::selectSection,
            onSetStatusFilter = monitorViewModel::setStatusFilter,
            onSetZoneFilter = monitorViewModel::setZoneFilter,
            onSetReportRange = monitorViewModel::setReportRange,
            onRefresh = { monitorViewModel.refreshOverview(silent = false) },
            onRunCheckNow = monitorViewModel::runCheckNow,
            onAcknowledge = monitorViewModel::acknowledgeIncident,
            onSnooze = monitorViewModel::snoozeEntity,
            onClearSnooze = monitorViewModel::clearSnooze,
            onFlushOfflineQueue = monitorViewModel::flushOfflineQueueNow,
            onLoadReportSummary = monitorViewModel::loadReportSummary,
            onSaveBaseUrl = monitorViewModel::saveMonitorBaseUrl,
            onSaveSettings = monitorViewModel::saveSettings,
            onTestTone = monitorViewModel::triggerTestToneNotification,
            onBack = { showMonitor = false }
        )
        return
    }

    if (activeEditorDraft != null) {
        ScheduleEditorScreen(
            initialDraft = activeEditorDraft!!,
            defaultChatId = uiState.botConfig.defaultChatId,
            savedGroups = uiState.groups,
            savedTemplates = uiState.templates,
            onDismiss = { activeEditorDraft = null },
            onSave = { draft ->
                viewModel.saveSchedule(draft)
                activeEditorDraft = null
                currentTab = TelePulseDestination.SCHEDULES
            },
            onSaveAsTemplate = { name, body, parseMode ->
                viewModel.saveTemplate(null, name, "Custom", body, parseMode)
            }
        )
        return
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavigationRail = maxWidth >= 600.dp

            Row(modifier = Modifier.fillMaxSize()) {
                if (useNavigationRail) {
                    NavigationRail(
                        modifier = Modifier.fillMaxHeight(),
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        TelePulseDestination.entries.forEach { destination ->
                            val selected = currentTab == destination
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = destination },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) destination.selectedIcon else destination.unselectedIcon,
                                        contentDescription = stringResource(destination.labelRes)
                                    )
                                },
                                label = { Text(stringResource(destination.labelRes)) },
                                modifier = Modifier.testTag(destination.testTagName)
                            )
                        }
                    }
                }

                Scaffold(
                    modifier = Modifier.weight(1f),
                    contentWindowInsets = WindowInsets.safeDrawing,
                    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                    floatingActionButton = {
                        if (currentTab == TelePulseDestination.SCHEDULES) {
                            ExtendedFloatingActionButton(
                                onClick = { requestNewSchedule(ScheduleDraft()) },
                                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                                text = { Text(stringResource(R.string.new_schedule)) },
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.testTag("fab_new_schedule")
                            )
                        }
                    },
                    bottomBar = {
                        if (!useNavigationRail) {
                            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                                TelePulseDestination.entries.forEach { destination ->
                                    val selected = currentTab == destination
                                    NavigationBarItem(
                                        selected = selected,
                                        onClick = { currentTab = destination },
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) destination.selectedIcon else destination.unselectedIcon,
                                                contentDescription = stringResource(destination.labelRes)
                                            )
                                        },
                                        label = { Text(stringResource(destination.labelRes)) },
                                        modifier = Modifier.testTag(destination.testTagName)
                                    )
                                }
                            }
                        }
                    }
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        val constrainedModifier = Modifier.widthIn(max = 760.dp)
                        when (currentTab) {
                            TelePulseDestination.SCHEDULES -> {
                                SchedulesScreen(
                                    uiState = uiState,
                                    subState = subState,
                                    onOpenBotSetup = { currentTab = TelePulseDestination.BOT_SETUP },
                                    onOpenWebPanel = { showWebPanel = true },
                                    onOpenBroadcast = {
                                        if (subState.canUseBroadcast()) {
                                            showBroadcast = true
                                        } else {
                                            scope.launch {
                                                snackbarHostState.showSnackbar("Multi-Group Broadcast is disabled for your User Group (${subState.subscription?.userGroupName ?: "Starter Clients"}). Upgrade or contact Admin.")
                                            }
                                            showSubscription = true
                                        }
                                    },
                                    onOpenMonitor = { showMonitor = true },
                                    monitorDownCount = monitorState.overview.allEntities.count {
                                        it.displayStatus.equals("DOWN", ignoreCase = true)
                                    },
                                    monitorTotalCount = monitorState.overview.allEntities.size,
                                    onOpenSubscription = { showSubscription = true },
                                    onOpenAdminPanel = {
                                        if (subState.isAdmin) showAdminPanel = true
                                    },
                                    onSyncCloudSchedules = {
                                        viewModel.syncSchedulesFromCloud(showToast = true)
                                    },
                                    onOpenLogs = { currentTab = TelePulseDestination.LOGS },
                                    onOpenLibrary = { currentTab = TelePulseDestination.LIBRARY },
                                    onToggleGlobalPause = viewModel::setGlobalSchedulerPaused,
                                    onSelectTemplate = { tpl ->
                                        requestNewSchedule(viewModel.draftFromTemplate(tpl))
                                    },
                                    onEditSchedule = { entity ->
                                        activeEditorDraft = viewModel.draftFromEntity(entity)
                                    },
                                    onToggleSchedule = viewModel::toggleSchedule,
                                    onToggleSkipNextRun = viewModel::toggleSkipNextRun,
                                    onDeleteSchedule = viewModel::deleteSchedule,
                                    onTriggerNow = viewModel::triggerNow,
                                    modifier = constrainedModifier
                                )
                            }

                            TelePulseDestination.REPORTS -> {
                                if (!subState.canUseReportsPolls()) {
                                    LaunchedEffect(Unit) {
                                        snackbarHostState.showSnackbar("Reports & Polls are disabled for your User Group (${subState.subscription?.userGroupName ?: "Starter Clients"}). Upgrade or contact Admin.")
                                        showSubscription = true
                                        currentTab = TelePulseDestination.SCHEDULES
                                    }
                                } else {
                                    ReportsScreen(
                                        uiState = uiState,
                                        onSyncRepliesAndPolls = viewModel::syncRepliesAndPolls,
                                        onNudgeMissingMembers = viewModel::nudgeMissingMembersNow,
                                        onSendManagerSummary = viewModel::sendManagerSummaryNow,
                                        onExportReportsCsv = viewModel::exportCollectedReportsCsv,
                                        onClearReports = viewModel::clearCollectedReports,
                                        onCreateReportCollector = {
                                            requestNewSchedule(viewModel.draftReportCollector())
                                        },
                                        onCreatePollFromPreset = { preset ->
                                            requestNewSchedule(viewModel.draftFromPollPreset(preset))
                                        },
                                        onDeletePollRecord = viewModel::deletePollRecord,
                                        onSaveTeamMember = viewModel::saveTeamMember,
                                        onImportIndividualsToRoster = viewModel::importIndividualsToTeamRoster,
                                        onToggleTeamMemberActive = viewModel::toggleTeamMemberActive,
                                        onDeleteTeamMember = viewModel::deleteTeamMember,
                                        onClearAckRecords = viewModel::clearAckRecords,
                                        modifier = constrainedModifier
                                    )
                                }
                            }

                            TelePulseDestination.LIBRARY -> {
                                LibraryScreen(
                                    uiState = uiState,
                                    onSaveRecipient = viewModel::saveRecipient,
                                    onDeleteRecipient = viewModel::deleteRecipient,
                                    onSaveTemplate = viewModel::saveTemplate,
                                    onDeleteTemplate = viewModel::deleteTemplate,
                                    onUseTemplateInSchedule = { tpl ->
                                        requestNewSchedule(viewModel.draftFromTemplate(tpl))
                                    },
                                    onAddHoliday = viewModel::addHoliday,
                                    onDeleteHoliday = viewModel::deleteHoliday,
                                    modifier = constrainedModifier
                                )
                            }

                            TelePulseDestination.LOGS -> {
                                LogsScreen(
                                    logs = uiState.logs,
                                    onClearLogs = viewModel::clearLogs,
                                    onExportLogsCsv = viewModel::exportLogsCsv,
                                    modifier = constrainedModifier
                                )
                            }

                            TelePulseDestination.BOT_SETUP -> {
                                BotSetupScreen(
                                    uiState = uiState,
                                    subState = subState,
                                    onSaveCredentials = viewModel::saveBotCredentials,
                                    onVerifyBot = viewModel::verifyBotConnection,
                                    onTestConnection = viewModel::testConnection,
                                    onDetectChats = viewModel::detectRecentChats,
                                    onSaveDetectedToDirectory = viewModel::saveDetectedChatToDirectory,
                                    onToggleNotify = viewModel::setNotifyOnSend,
                                    onExportBackupJson = viewModel::exportBackupJson,
                                    onImportBackupJson = viewModel::importBackupJson,
                                    onExportLogsCsv = viewModel::exportLogsCsv,
                                    onExportUserManualPdf = viewModel::exportUserManualPdf,
                                    onClearCredentials = viewModel::clearBotCredentials,
                                    onOpenWebPanel = { showWebPanel = true },
                                    onOpenSubscription = { showSubscription = true },
                                    onOpenAdminPanel = {
                                        if (subState.isAdmin) showAdminPanel = true
                                    },
                                    onSignOut = ::handleSignOut,
                                    modifier = constrainedModifier
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
