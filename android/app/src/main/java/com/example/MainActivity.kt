package com.example

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.GppMaybe
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.GppMaybe
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.UiState
import com.example.firebase.attemptAutoSignIn
import com.example.firebase.authStateFlow
import com.example.firebase.configureAppCheck
import com.example.firebase.onGoogleSignInClicked
import com.example.firebase.signOutUser
import com.example.ui.screens.ApprovalsScreen
import com.example.ui.screens.CoreHudScreen
import com.example.ui.screens.LocalAmberHudScreen
import com.example.ui.screens.ProtocolScreen
import com.example.ui.screens.SecurityGateScreen
import com.example.ui.screens.StudioScreen
import com.example.ui.screens.WorkflowsScreen
import com.example.ui.theme.JarvisTheme
import com.example.viewmodel.CompanionV9ViewModel
import com.example.viewmodel.JarvisViewModel
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth

private enum class HudTab(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    CORE("core", R.string.nav_core, Icons.Filled.GraphicEq, Icons.Outlined.GraphicEq),
    WORKFLOWS("workflows", R.string.nav_workflows, Icons.Filled.Schedule, Icons.Outlined.Schedule),
    APPROVALS("approvals", R.string.nav_approvals, Icons.Filled.GppMaybe, Icons.Outlined.GppMaybe),
    STUDIO("studio", R.string.nav_studio, Icons.Filled.Build, Icons.Outlined.Build),
    PROTOCOL("protocol", R.string.nav_protocol, Icons.Filled.Tune, Icons.Outlined.Tune)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Required: wire Firebase App Check from launch Intent before Compose UI, ViewModels, or AI calls.
        configureAppCheck(this, intent)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )

        setContent {
            JarvisTheme {
                JarvisRootApp()
            }
        }
    }
}

@Composable
private fun JarvisRootApp() {
    val context = LocalContext.current
    val firebaseAvailable = remember(context) {
        runCatching { FirebaseApp.getApps(context).isNotEmpty() }.getOrDefault(false)
    }

    if (!firebaseAvailable) {
        LocalAmberHudScreen()
        return
    }

    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val authUser by remember { Firebase.auth.authStateFlow() }
        .collectAsStateWithLifecycle(initialValue = Firebase.auth.currentUser)

    var autoSignInChecking by remember { mutableStateOf(Firebase.auth.currentUser == null) }
    var signInLoading by remember { mutableStateOf(false) }
    var authError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        if (Firebase.auth.currentUser == null) {
            attemptAutoSignIn(
                context = context,
                credentialManager = credentialManager,
                onAuthSuccess = {
                    autoSignInChecking = false
                    authError = null
                },
                onUnauthenticated = {
                    autoSignInChecking = false
                },
                scope = scope
            )
        } else {
            autoSignInChecking = false
        }
    }

    val currentUser = authUser
    when {
        currentUser != null -> {
            val uid = currentUser.uid
            key(uid) {
                AuthenticatedJarvisShell(
                    user = currentUser,
                    onSignOut = { prepareCleanup ->
                        signOutUser(
                            credentialManager = credentialManager,
                            scope = scope,
                            beforeSignOut = prepareCleanup
                        )
                    }
                )
            }
        }
        autoSignInChecking -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
        }
        else -> {
            SecurityGateScreen(
                isLoading = signInLoading,
                errorMessage = authError,
                onGoogleSignInClick = {
                    signInLoading = true
                    authError = null
                    onGoogleSignInClicked(
                        context = context,
                        credentialManager = credentialManager,
                        onAuthSuccess = {
                            signInLoading = false
                            authError = null
                        },
                        onAuthError = { msg ->
                            signInLoading = false
                            authError = msg
                        },
                        onAuthCancelled = {
                            signInLoading = false
                        },
                        scope = scope
                    )
                }
            )
        }
    }
}

@Composable
private fun AuthenticatedJarvisShell(
    user: FirebaseUser,
    onSignOut: (prepareCleanup: () -> Unit) -> Unit
) {
    val context = LocalContext.current
    val uid = user.uid
    val vm: JarvisViewModel = viewModel(
        key = "jarvis_$uid",
        factory = viewModelFactory {
            initializer { JarvisViewModel(userId = uid, context = context.applicationContext) }
        }
    )
    val v9Vm: CompanionV9ViewModel = viewModel(
        key = "v9_$uid",
        factory = viewModelFactory {
            initializer { CompanionV9ViewModel(userId = uid, context = context.applicationContext) }
        }
    )

    // Wire cross-ViewModel hooks for zero-trust approval gating & Project Memory reuse
    LaunchedEffect(vm, v9Vm) {
        vm.projectMemoriesProvider = { v9Vm.memories.value }
        vm.stageDeviceActionApproval = { aiResponse, rawInput ->
            v9Vm.stageDeviceActionApproval(aiResponse, rawInput)
        }
    }

    val messagesState by vm.messagesState.collectAsStateWithLifecycle()
    val tasksState by vm.tasksState.collectAsStateWithLifecycle()
    val notesState by vm.notesState.collectAsStateWithLifecycle()
    val preferences by vm.preferencesState.collectAsStateWithLifecycle()
    val voiceState by vm.voiceState.collectAsStateWithLifecycle()
    val sentinelRunning by vm.sentinelRunning.collectAsStateWithLifecycle()
    val telemetry by vm.telemetry.collectAsStateWithLifecycle()
    val lastTelemetryEpochMs by vm.lastTelemetryEpochMs.collectAsStateWithLifecycle()
    val briefingState by vm.briefingState.collectAsStateWithLifecycle()
    val statusBanner by vm.statusBanner.collectAsStateWithLifecycle()

    val nowEpochMs by v9Vm.nowEpochMs.collectAsStateWithLifecycle()
    val approvals by v9Vm.approvals.collectAsStateWithLifecycle()
    val pendingApprovalsCount by v9Vm.pendingApprovalsCount.collectAsStateWithLifecycle()
    val workflows by v9Vm.workflows.collectAsStateWithLifecycle()
    val workflowRuns by v9Vm.workflowRuns.collectAsStateWithLifecycle()
    val draftWorkflow by v9Vm.draftWorkflow.collectAsStateWithLifecycle()
    val isDraftingWorkflow by v9Vm.isDraftingWorkflow.collectAsStateWithLifecycle()
    val builds by v9Vm.builds.collectAsStateWithLifecycle()
    val isBuildingArtifact by v9Vm.isBuildingArtifact.collectAsStateWithLifecycle()
    val researchEntries by v9Vm.researchEntries.collectAsStateWithLifecycle()
    val isResearching by v9Vm.isResearching.collectAsStateWithLifecycle()
    val memories by v9Vm.memories.collectAsStateWithLifecycle()
    val conversations by v9Vm.conversations.collectAsStateWithLifecycle()
    val recorderState by v9Vm.recorderState.collectAsStateWithLifecycle()
    val unlockedSearch by v9Vm.unlockedSearch.collectAsStateWithLifecycle()
    val pairedDevices by v9Vm.devices.collectAsStateWithLifecycle()
    val handoffs by v9Vm.handoffs.collectAsStateWithLifecycle()
    val activeHandoff by v9Vm.activeValidHandoff.collectAsStateWithLifecycle()
    val v9StatusBanner by v9Vm.statusMessage.collectAsStateWithLifecycle()

    var selectedTabIndex by rememberSaveable { mutableIntStateOf(0) }
    val selectedTab = HudTab.entries.getOrElse(selectedTabIndex) { HudTab.CORE }

    BackHandler(enabled = selectedTab != HudTab.CORE) {
        selectedTabIndex = HudTab.CORE.ordinal
    }

    var hasMicPermission by remember { mutableStateOf(hasPermission(context, Manifest.permission.RECORD_AUDIO)) }
    var hasNotifPermission by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                hasPermission(context, Manifest.permission.POST_NOTIFICATIONS)
        )
    }
    var pendingSentinelAfterGrant by remember { mutableStateOf(false) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMicPermission = granted
        if (granted) {
            if (pendingSentinelAfterGrant) {
                pendingSentinelAfterGrant = false
                vm.setSentinelEnabled(true)
            } else {
                vm.handleArcCoreTap(hasRecordAudioPermission = true, onRequestMicPermission = {})
            }
        } else {
            pendingSentinelAfterGrant = false
        }
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotifPermission = granted
    }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(statusBanner) {
        val message = statusBanner
        if (!message.isNullOrBlank()) {
            snackbarHostState.showSnackbar(message)
            vm.dismissBanner()
        }
    }
    LaunchedEffect(v9StatusBanner) {
        val message = v9StatusBanner
        if (!message.isNullOrBlank()) {
            snackbarHostState.showSnackbar(message)
            v9Vm.dismissStatus()
        }
    }

    val requestSentinelToggle: (Boolean) -> Unit = { enable ->
        if (!enable) {
            vm.setSentinelEnabled(false)
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotifPermission) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            if (hasMicPermission) {
                vm.setSentinelEnabled(true)
            } else {
                pendingSentinelAfterGrant = true
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    val colorScheme = MaterialTheme.colorScheme
    val currentTasks = (tasksState as? UiState.Success)?.data.orEmpty()
    val currentNotes = (notesState as? UiState.Success)?.data.orEmpty()
    val subsystemStatuses = remember(
        telemetry, lastTelemetryEpochMs, sentinelRunning, hasMicPermission, hasNotifPermission, nowEpochMs, pendingApprovalsCount, pairedDevices
    ) {
        v9Vm.computeSubsystemStatuses(
            telemetry = telemetry,
            lastTelemetryEpochMs = lastTelemetryEpochMs,
            sentinelRunning = sentinelRunning,
            hasMicPermission = hasMicPermission,
            hasNotifPermission = hasNotifPermission,
            nowMs = nowEpochMs
        )
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavigationRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useNavigationRail) {
                    NavigationBar(
                        containerColor = colorScheme.surface,
                        windowInsets = WindowInsets.navigationBars,
                        tonalElevation = 0.dp
                    ) {
                        HudTab.entries.forEachIndexed { index, tab ->
                            val selected = selectedTabIndex == index
                            val label = stringResource(tab.labelRes)
                            NavigationBarItem(
                                selected = selected,
                                onClick = { selectedTabIndex = index },
                                icon = {
                                    TabIconWithBadge(
                                        tab = tab,
                                        selected = selected,
                                        label = label,
                                        pendingApprovalsCount = pendingApprovalsCount
                                    )
                                },
                                label = {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = colorScheme.primary,
                                    selectedTextColor = colorScheme.primary,
                                    indicatorColor = colorScheme.primaryContainer,
                                    unselectedIconColor = colorScheme.onSurfaceVariant,
                                    unselectedTextColor = colorScheme.onSurfaceVariant
                                ),
                                modifier = Modifier.testTag("nav_tab_${tab.route}")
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
                if (useNavigationRail) {
                    NavigationRail(
                        containerColor = colorScheme.surface,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        HudTab.entries.forEachIndexed { index, tab ->
                            val selected = selectedTabIndex == index
                            val label = stringResource(tab.labelRes)
                            NavigationRailItem(
                                selected = selected,
                                onClick = { selectedTabIndex = index },
                                icon = {
                                    TabIconWithBadge(
                                        tab = tab,
                                        selected = selected,
                                        label = label,
                                        pendingApprovalsCount = pendingApprovalsCount
                                    )
                                },
                                label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = colorScheme.primary,
                                    selectedTextColor = colorScheme.primary,
                                    indicatorColor = colorScheme.primaryContainer,
                                    unselectedIconColor = colorScheme.onSurfaceVariant,
                                    unselectedTextColor = colorScheme.onSurfaceVariant
                                ),
                                modifier = Modifier.testTag("nav_rail_${tab.route}")
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    when (selectedTab) {
                        HudTab.CORE -> CoreHudScreen(
                            messagesState = messagesState,
                            voiceState = voiceState,
                            telemetry = telemetry,
                            sentinelRunning = sentinelRunning,
                            pendingApprovalsCount = pendingApprovalsCount,
                            activeHandoff = activeHandoff,
                            onOpenApprovals = { selectedTabIndex = HudTab.APPROVALS.ordinal },
                            onResumeHandoff = { ho ->
                                v9Vm.resumeHandoff(ho) { summary ->
                                    vm.logSystemTranscriptNote(
                                        text = "Resumed session handoff: $summary",
                                        tag = "SESSION_HANDOFF",
                                        summary = "Resumed from ${ho.sourceDevice}"
                                    )
                                }
                            },
                            onArcCoreTap = {
                                hasMicPermission = hasPermission(context, Manifest.permission.RECORD_AUDIO)
                                vm.handleArcCoreTap(
                                    hasRecordAudioPermission = hasMicPermission,
                                    onRequestMicPermission = {
                                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                )
                            },
                            onToggleSentinel = requestSentinelToggle,
                            onSendText = { vm.sendCommand(it, speakReply = true) },
                            onAnalyzePhoto = { uri, prompt -> vm.analyzePhoto(uri, prompt) },
                            onClearConversation = { vm.clearTranscript() }
                        )

                        HudTab.WORKFLOWS -> WorkflowsScreen(
                            workflows = workflows,
                            workflowRuns = workflowRuns,
                            draftWorkflow = draftWorkflow,
                            isDraftingWorkflow = isDraftingWorkflow,
                            tasksState = tasksState,
                            notesState = notesState,
                            briefingState = briefingState,
                            onDraftWorkflow = { v9Vm.draftWorkflowFromText(it) },
                            onConfirmWorkflow = { v9Vm.confirmCreateWorkflow(it) },
                            onDiscardDraft = { v9Vm.clearDraftWorkflow() },
                            onTriggerWorkflowRun = { v9Vm.triggerWorkflowRun(it) },
                            onToggleWorkflowPause = { v9Vm.toggleWorkflowPause(it) },
                            onDeleteWorkflow = { v9Vm.deleteWorkflow(it) },
                            onCancelWorkflowRun = { v9Vm.cancelWorkflowRun(it) },
                            onOpenApprovals = { selectedTabIndex = HudTab.APPROVALS.ordinal },
                            onGenerateBriefing = { speak -> vm.generateDailyBriefing(speak) },
                            onAddTask = { title, priority, due -> vm.addTaskManual(title, priority, due) },
                            onToggleTask = { vm.toggleTaskManual(it) },
                            onDeleteTask = { vm.deleteTaskManual(it) },
                            onAddNote = { title, body, category -> vm.addNoteManual(title, body, category) },
                            onDeleteNote = { vm.deleteNoteManual(it) }
                        )

                        HudTab.APPROVALS -> ApprovalsScreen(
                            approvals = approvals,
                            nowEpochMs = nowEpochMs,
                            onAllowOnce = { req ->
                                v9Vm.allowApprovalOnce(
                                    approval = req,
                                    notes = currentNotes,
                                    tasks = currentTasks,
                                    executeDeviceAction = { payload -> vm.executeApprovedDeviceAction(payload) }
                                )
                            },
                            onDeny = { v9Vm.denyApproval(it) },
                            onPauseAndRevokeAll = { v9Vm.pauseAndRevokeAllUnused() }
                        )

                        HudTab.STUDIO -> StudioScreen(
                            builds = builds,
                            isBuilding = isBuildingArtifact,
                            subsystemStatuses = subsystemStatuses,
                            telemetry = telemetry,
                            researchEntries = researchEntries,
                            isResearching = isResearching,
                            memories = memories,
                            conversations = conversations,
                            recorderState = recorderState,
                            unlockedSearch = unlockedSearch,
                            onGenerateOrReviseBuild = { brief, existing -> v9Vm.generateOrReviseBuild(brief, existing) },
                            onDeleteBuild = { v9Vm.deleteBuild(it) },
                            onRefreshTelemetry = { vm.refreshTelemetry() },
                            onToggleFlashlight = { vm.toggleFlashlightManual() },
                            onAdjustVolume = { vm.adjustVolumeManual(it) },
                            onQuickTimer = { secs, label -> vm.setQuickTimerManual(secs, label) },
                            onQuickAlarm = { h, m, label -> vm.setQuickAlarmManual(h, m, label) },
                            onOpenSettings = { vm.openSettingsManual(it) },
                            onOpenApp = { vm.openAppManual(it) },
                            onRunDiagnosticsVoice = {
                                selectedTabIndex = HudTab.CORE.ordinal
                                vm.sendCommand("Run a full diagnostic report on my phone", speakReply = true)
                            },
                            onCreateResearch = { topic, inputs -> v9Vm.createResearchEntry(topic, inputs) },
                            onSetResearchGate = { id, status -> v9Vm.setResearchGate(id, status) },
                            onDeleteResearch = { v9Vm.deleteResearch(it) },
                            onAddMemory = { label, fact, scope -> v9Vm.addMemory(label, fact, scope) },
                            onDeleteMemory = { v9Vm.deleteMemory(it) },
                            onUpdateRecorderDraft = { t, p, c, d -> v9Vm.updateRecorderDraft(t, p, c, d) },
                            onStartRecording = { v9Vm.startConsentedRecording() },
                            onAppendLine = { speaker, line -> v9Vm.appendConsentedTranscriptLine(speaker, line) },
                            onStopAndSaveRecording = { v9Vm.stopAndSaveConsentedConversation() },
                            onCancelRecording = { v9Vm.cancelConsentedRecording() },
                            onDeleteConversation = { v9Vm.deleteConversation(it) },
                            onRequestPrivateSearch = { v9Vm.requestPrivateConversationSearch(it) },
                            onClearUnlockedSearch = { v9Vm.clearUnlockedSearch() },
                            onOpenApprovals = { selectedTabIndex = HudTab.APPROVALS.ordinal }
                        )

                        HudTab.PROTOCOL -> ProtocolScreen(
                            userDisplayName = user.displayName,
                            userEmail = user.email,
                            preferences = preferences,
                            sentinelRunning = sentinelRunning,
                            hasMicPermission = hasMicPermission,
                            hasNotificationPermission = hasNotifPermission,
                            pairedDevices = pairedDevices,
                            handoffs = handoffs,
                            nowEpochMs = nowEpochMs,
                            onRequestMicPermission = {
                                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            },
                            onRequestNotificationPermission = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            },
                            onToggleSentinel = requestSentinelToggle,
                            onUpdatePreferences = { cont, sent, wit, rate, pitch ->
                                vm.updatePreferences(cont, sent, wit, rate, pitch)
                            },
                            onTestVoice = { vm.testButlerVoice() },
                            onEnrollCurrentDevice = { v9Vm.enrollCurrentDevice() },
                            onRevokeDevice = { v9Vm.revokeDevice(it) },
                            onCreateHandoff = { summary ->
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotifPermission) {
                                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                                v9Vm.createSessionHandoff(summary)
                            },
                            onResumeHandoff = { ho ->
                                v9Vm.resumeHandoff(ho) { summary ->
                                    selectedTabIndex = HudTab.CORE.ordinal
                                    vm.logSystemTranscriptNote(
                                        text = "Resumed session handoff: $summary",
                                        tag = "SESSION_HANDOFF",
                                        summary = "Resumed from ${ho.sourceDevice}"
                                    )
                                }
                            },
                            onSignOut = {
                                onSignOut { vm.prepareForSignOut() }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TabIconWithBadge(
    tab: HudTab,
    selected: Boolean,
    label: String,
    pendingApprovalsCount: Int
) {
    val iconVector = if (selected) tab.selectedIcon else tab.unselectedIcon
    if (tab == HudTab.APPROVALS && pendingApprovalsCount > 0) {
        BadgedBox(
            badge = {
                Badge(
                    containerColor = MaterialTheme.colorScheme.tertiary,
                    contentColor = MaterialTheme.colorScheme.onTertiary
                ) {
                    Text(if (pendingApprovalsCount > 9) "9+" else pendingApprovalsCount.toString())
                }
            }
        ) {
            Icon(imageVector = iconVector, contentDescription = label)
        }
    } else {
        Icon(imageVector = iconVector, contentDescription = label)
    }
}

private fun hasPermission(context: Context, permission: String): Boolean =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
