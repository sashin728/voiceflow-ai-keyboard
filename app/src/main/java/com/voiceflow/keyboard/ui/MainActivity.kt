package com.voiceflow.keyboard.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.voiceflow.keyboard.BuildConfig
import com.voiceflow.keyboard.data.db.VoiceFlowDatabase
import com.voiceflow.keyboard.data.model.RecordingType
import com.voiceflow.keyboard.data.prefs.AppPreferences
import com.voiceflow.keyboard.service.TranscriptionCoordinator
import com.voiceflow.keyboard.service.VoiceFlowController
import com.voiceflow.keyboard.service.VoiceRecordingService
import com.voiceflow.keyboard.translator.FloatingTranslateBubbleService
import com.voiceflow.keyboard.ui.audio.AudioPlayerManager
import com.voiceflow.keyboard.ui.components.UpdateDialog
import com.voiceflow.keyboard.ui.components.UpdateDownloadState
import com.voiceflow.keyboard.ui.screens.HistoryScreen
import com.voiceflow.keyboard.ui.screens.MeetingScreen
import com.voiceflow.keyboard.ui.screens.SettingsScreen
import com.voiceflow.keyboard.ui.screens.SetupScreen
import com.voiceflow.keyboard.ui.screens.SetupStatus
import com.voiceflow.keyboard.ui.screens.TranslatorPermissionStatus
import com.voiceflow.keyboard.ui.theme.VfAccentCyan
import com.voiceflow.keyboard.ui.theme.VfBgObsidian
import com.voiceflow.keyboard.ui.theme.VfPrimaryDim
import com.voiceflow.keyboard.ui.theme.VfSurface
import com.voiceflow.keyboard.ui.theme.VfTextPrimary
import com.voiceflow.keyboard.ui.theme.VfTextSecondary
import com.voiceflow.keyboard.ui.theme.VoiceFlowTheme
import com.voiceflow.keyboard.updater.ApkInstaller
import com.voiceflow.keyboard.updater.UpdateCheckResult
import com.voiceflow.keyboard.updater.UpdateChecker
import com.voiceflow.keyboard.updater.UpdatePolicy
import com.voiceflow.keyboard.util.PermissionHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : ComponentActivity() {

    private var requestedTab by mutableStateOf(TAB_SETUP)
    private var openUpdateDialogRequested by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIntentExtras(intent)

        setContent {
            VoiceFlowTheme {
                VaaniFlowCompanionApp(
                    selectedTab = requestedTab,
                    onTabSelected = { requestedTab = it },
                    openUpdateDialogRequested = openUpdateDialogRequested,
                    onConsumeOpenUpdateDialog = { openUpdateDialogRequested = false }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntentExtras(intent)
    }

    private fun handleIntentExtras(intent: Intent?) {
        intent?.getStringExtra(EXTRA_OPEN_TAB)?.let { tab ->
            if (tab in ALL_TABS) requestedTab = tab
        }
        if (intent?.getBooleanExtra(EXTRA_OPEN_UPDATE_DIALOG, false) == true) {
            openUpdateDialogRequested = true
        }
    }

    companion object {
        const val EXTRA_OPEN_TAB = "extra_open_tab"
        const val EXTRA_OPEN_UPDATE_DIALOG = "extra_open_update_dialog"
        const val TAB_SETUP = "setup"
        const val TAB_MEETING = "meeting"
        const val TAB_HISTORY = "history"
        const val TAB_SETTINGS = "settings"
        val ALL_TABS = setOf(TAB_SETUP, TAB_MEETING, TAB_HISTORY, TAB_SETTINGS)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VaaniFlowCompanionApp(
    selectedTab: String,
    onTabSelected: (String) -> Unit,
    openUpdateDialogRequested: Boolean,
    onConsumeOpenUpdateDialog: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val prefs = remember { AppPreferences.getInstance(context) }
    val dao = remember { VoiceFlowDatabase.getInstance(context).recordingDao() }
    val coordinator = remember { TranscriptionCoordinator.getInstance(context) }
    val playerManager = remember { AudioPlayerManager() }
    val updateChecker = remember { UpdateChecker() }

    val settings by prefs.settingsFlow.collectAsState()
    val dictations by dao.observeByType(RecordingType.DICTATION).collectAsState(initial = emptyList())
    val meetings by dao.observeByType(RecordingType.MEETING).collectAsState(initial = emptyList())
    val voiceState by VoiceFlowController.uiState.collectAsState()
    val playbackState by playerManager.state.collectAsState()

    var setupStatus by remember {
        mutableStateOf(readSetupStatus(context, settings.apiKeyConfigured))
    }
    var translatorStatus by remember {
        mutableStateOf(readTranslatorStatus(context))
    }

    var showUpdateDialog by remember { mutableStateOf(false) }
    var isCheckingUpdate by remember { mutableStateOf(false) }
    var updateStatusMessage by remember { mutableStateOf<String?>(null) }
    var downloadState by remember { mutableStateOf<UpdateDownloadState>(UpdateDownloadState.Idle) }
    var pendingApkFile by remember { mutableStateOf<File?>(null) }

    fun showMessage(msg: String) {
        scope.launch { snackbarHostState.showSnackbar(msg) }
    }

    fun checkForUpdates(manual: Boolean) {
        if (isCheckingUpdate) return
        val now = System.currentTimeMillis()
        if (!manual && UpdatePolicy.shouldThrottleCheck(prefs.getLastUpdateCheckMs(), now)) {
            return
        }
        isCheckingUpdate = true
        scope.launch {
            val result = updateChecker.checkForUpdate(BuildConfig.VERSION_CODE)
            isCheckingUpdate = false
            prefs.setLastUpdateCheckMs(System.currentTimeMillis())
            when (result) {
                is UpdateCheckResult.Available -> {
                    prefs.saveAvailableUpdate(result.info)
                    updateStatusMessage = "Update v${result.info.versionName} is available."
                    if (manual || result.info.versionCode > prefs.getDismissedUpdateVersionCode()) {
                        showUpdateDialog = true
                    }
                }
                is UpdateCheckResult.UpToDate -> {
                    prefs.clearAvailableUpdate()
                    updateStatusMessage = "You're up to date (v${BuildConfig.VERSION_NAME})."
                    if (manual) showMessage("VaaniFlow v${BuildConfig.VERSION_NAME} is up to date.")
                }
                is UpdateCheckResult.Error -> {
                    updateStatusMessage = result.message
                    if (manual) showMessage(result.message)
                }
            }
        }
    }

    fun launchInstallerOrRequestPermission(apkFile: File) {
        if (ApkInstaller.canRequestPackageInstalls(context)) {
            downloadState = UpdateDownloadState.ReadyToInstall
            try {
                ApkInstaller.launchPackageInstaller(context, apkFile)
            } catch (e: Exception) {
                downloadState = UpdateDownloadState.Failed("Could not open installer: ${e.message ?: "Error"}")
            }
        } else {
            downloadState = UpdateDownloadState.NeedsInstallPermission
        }
    }

    fun refreshSetupStatus() {
        prefs.refreshSnapshot()
        // Clear cached update metadata once the user has installed the newer build.
        val cachedUpdate = prefs.getAvailableUpdate()
        if (cachedUpdate != null && !UpdatePolicy.isUpdateAvailable(cachedUpdate.versionCode, BuildConfig.VERSION_CODE)) {
            prefs.clearAvailableUpdate()
        }
        setupStatus = readSetupStatus(context, prefs.getApiKey().isNotBlank())
        translatorStatus = readTranslatorStatus(context)
        if (prefs.isScreenTranslateBubbleEnabled() && translatorStatus.overlayGranted) {
            FloatingTranslateBubbleService.show(context)
        }
        if (downloadState is UpdateDownloadState.NeedsInstallPermission &&
            ApkInstaller.canRequestPackageInstalls(context)
        ) {
            pendingApkFile?.takeIf { it.exists() }?.let { launchInstallerOrRequestPermission(it) }
        }
    }

    LaunchedEffect(Unit) {
        checkForUpdates(manual = false)
    }

    LaunchedEffect(openUpdateDialogRequested, settings.availableUpdate) {
        if (openUpdateDialogRequested) {
            onConsumeOpenUpdateDialog()
            val known = prefs.getAvailableUpdate()
            if (known != null && UpdatePolicy.isUpdateAvailable(known.versionCode, BuildConfig.VERSION_CODE)) {
                showUpdateDialog = true
            } else {
                checkForUpdates(manual = true)
            }
        }
    }

    LaunchedEffect(settings.apiKeyConfigured) {
        setupStatus = readSetupStatus(context, settings.apiKeyConfigured)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshSetupStatus()
            } else if (event == Lifecycle.Event.ON_STOP) {
                playerManager.pause()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            playerManager.stopAndRelease()
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        refreshSetupStatus()
        scope.launch {
            snackbarHostState.showSnackbar(
                if (granted) "Microphone permission granted." else "Microphone permission is required for recording."
            )
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        refreshSetupStatus()
        scope.launch {
            snackbarHostState.showSnackbar(
                if (granted) "Notifications enabled." else "Notifications show the live timer and controls."
            )
        }
    }

    Scaffold(
        containerColor = VfBgObsidian,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = when (selectedTab) {
                            MainActivity.TAB_MEETING -> "Meeting Notes"
                            MainActivity.TAB_HISTORY -> "History & Backup"
                            MainActivity.TAB_SETTINGS -> "Settings"
                            else -> "VaaniFlow"
                        },
                        fontWeight = FontWeight.SemiBold,
                        color = VfTextPrimary
                    )
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = VfBgObsidian
                )
            )
        },
        bottomBar = {
            NavigationBar(containerColor = VfSurface) {
                NavigationBarItem(
                    selected = selectedTab == MainActivity.TAB_SETUP,
                    onClick = { onTabSelected(MainActivity.TAB_SETUP) },
                    icon = { Icon(Icons.Rounded.CheckCircleOutline, contentDescription = "Setup") },
                    label = { Text("Setup") },
                    colors = navItemColors()
                )
                NavigationBarItem(
                    selected = selectedTab == MainActivity.TAB_MEETING,
                    onClick = { onTabSelected(MainActivity.TAB_MEETING) },
                    icon = { Icon(Icons.Rounded.Groups, contentDescription = "Meeting") },
                    label = { Text("Meeting") },
                    colors = navItemColors()
                )
                NavigationBarItem(
                    selected = selectedTab == MainActivity.TAB_HISTORY,
                    onClick = { onTabSelected(MainActivity.TAB_HISTORY) },
                    icon = { Icon(Icons.Rounded.History, contentDescription = "History") },
                    label = { Text("History") },
                    colors = navItemColors()
                )
                NavigationBarItem(
                    selected = selectedTab == MainActivity.TAB_SETTINGS,
                    onClick = { onTabSelected(MainActivity.TAB_SETTINGS) },
                    icon = { Icon(Icons.Rounded.Settings, contentDescription = "Settings") },
                    label = { Text("Settings") },
                    colors = navItemColors()
                )
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.padding(innerPadding)) {
            when (selectedTab) {
                MainActivity.TAB_MEETING -> {
                    MeetingScreen(
                        meetings = meetings,
                        voiceState = voiceState,
                        defaultWhisperBoost = settings.defaultWhisperBoost,
                        playbackState = playbackState,
                        onStartMeeting = { title, language, whisperBoost ->
                            if (!PermissionHelper.hasRecordAudioPermission(context)) {
                                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                return@MeetingScreen
                            }
                            if (prefs.getApiKey().isBlank()) {
                                showMessage("Add your Gemini API key in Settings first.")
                                onTabSelected(MainActivity.TAB_SETTINGS)
                                return@MeetingScreen
                            }
                            VoiceRecordingService.start(
                                context = context,
                                language = language,
                                tone = "Clean",
                                whisperBoost = whisperBoost,
                                entryType = RecordingType.MEETING,
                                meetingTitle = title
                            )
                        },
                        onPauseMeeting = { VoiceRecordingService.pause(context) },
                        onResumeMeeting = { VoiceRecordingService.resume(context) },
                        onStopMeeting = {
                            VoiceRecordingService.stop(context)
                            showMessage("Saving & summarizing meeting…")
                        },
                        onCancelMeeting = {
                            VoiceRecordingService.cancel(context)
                            showMessage("Meeting discarded")
                        },
                        onTogglePlay = { item ->
                            playerManager.togglePlayPause(item.id, item.audioFilePath)
                        },
                        onSeek = { id, pos -> playerManager.seekTo(id, pos) },
                        onRetry = { item ->
                            coordinator.startTranscriptionAsync(
                                recordingId = item.id,
                                deliverToIme = false,
                                updateKeyboardUi = false,
                                notifyWhenCopiedOutsideIme = true
                            )
                            showMessage("Retrying meeting summary…")
                        },
                        onRegenerate = { item, newLang ->
                            showMessage("Re-generating notes in $newLang…")
                            coordinator.reconvertAsync(item.id, newLang, "Clean") { result ->
                                showMessage(
                                    if (result.isSuccess) "Meeting notes updated ($newLang)"
                                    else "Failed: ${result.exceptionOrNull()?.message ?: "Error"}"
                                )
                            }
                        },
                        onDelete = { item ->
                            playerManager.stopIfPlaying(item.id)
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    dao.deleteById(item.id)
                                    runCatching { File(item.audioFilePath).delete() }
                                }
                                showMessage("Meeting deleted")
                            }
                        },
                        onShowMessage = ::showMessage
                    )
                }

                MainActivity.TAB_HISTORY -> {
                    HistoryScreen(
                        recordings = dictations,
                        playbackState = playbackState,
                        onTogglePlay = { item ->
                            playerManager.togglePlayPause(item.id, item.audioFilePath)
                        },
                        onSeek = { id, pos -> playerManager.seekTo(id, pos) },
                        onRetry = { item ->
                            coordinator.startTranscriptionAsync(
                                recordingId = item.id,
                                deliverToIme = false,
                                updateKeyboardUi = false,
                                notifyWhenCopiedOutsideIme = true
                            )
                            showMessage("Retrying conversion…")
                        },
                        onRetryAllFailed = {
                            coordinator.retryAllFailedAsync()
                            showMessage("Retrying saved recordings…")
                        },
                        onReconvert = { item, newLang, newTone ->
                            showMessage("Re-converting to $newLang ($newTone)…")
                            coordinator.reconvertAsync(item.id, newLang, newTone) { result ->
                                showMessage(
                                    if (result.isSuccess) "Converted to $newLang ($newTone)"
                                    else "Failed: ${result.exceptionOrNull()?.message ?: "Error"}"
                                )
                            }
                        },
                        onDelete = { item ->
                            playerManager.stopIfPlaying(item.id)
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    dao.deleteById(item.id)
                                    runCatching { File(item.audioFilePath).delete() }
                                }
                                showMessage("Recording deleted")
                            }
                        },
                        onShowMessage = ::showMessage
                    )
                }

                MainActivity.TAB_SETTINGS -> {
                    SettingsScreen(
                        prefs = prefs,
                        settings = settings,
                        translatorStatus = translatorStatus,
                        isCheckingUpdate = isCheckingUpdate,
                        updateStatusMessage = updateStatusMessage,
                        onCheckForUpdates = { checkForUpdates(manual = true) },
                        onOpenUpdateDialog = {
                            downloadState = UpdateDownloadState.Idle
                            showUpdateDialog = true
                        },
                        onRequestOverlayPermission = {
                            val intent = Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:${context.packageName}")
                            )
                            context.startActivity(intent)
                        },
                        onOpenAccessibilitySettings = {
                            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        },
                        onOpenNotificationListenerSettings = {
                            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                        },
                        onToggleFloatingBubble = { enable ->
                            if (enable) {
                                if (!PermissionHelper.canDrawOverlays(context)) {
                                    prefs.setScreenTranslateBubbleEnabled(true)
                                    showMessage("Grant Overlay permission to display the floating bubble.")
                                    context.startActivity(
                                        Intent(
                                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                            Uri.parse("package:${context.packageName}")
                                        )
                                    )
                                } else {
                                    prefs.setScreenTranslateBubbleEnabled(true)
                                    FloatingTranslateBubbleService.show(context)
                                    if (!PermissionHelper.isAccessibilityServiceEnabled(context)) {
                                        showMessage("Tip: enable Accessibility to read screen text on tap.")
                                    } else {
                                        showMessage("Floating Translate Bubble enabled.")
                                    }
                                }
                            } else {
                                prefs.setScreenTranslateBubbleEnabled(false)
                                FloatingTranslateBubbleService.hide(context)
                                showMessage("Floating Translate Bubble hidden.")
                            }
                        },
                        onShowMessage = ::showMessage
                    )
                }

                else -> {
                    SetupScreen(
                        status = setupStatus,
                        onRequestMic = {
                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        },
                        onRequestNotifications = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                showMessage("Notifications are already enabled on this Android version.")
                            }
                        },
                        onOpenKeyboardSettings = {
                            context.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
                        },
                        onOpenInputMethodPicker = {
                            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                            imm?.showInputMethodPicker()
                        },
                        onGoToSettings = { onTabSelected(MainActivity.TAB_SETTINGS) }
                    )
                }
            }
        }
    }

    val dialogInfo = settings.availableUpdate?.takeIf {
        UpdatePolicy.isUpdateAvailable(it.versionCode, BuildConfig.VERSION_CODE)
    }
    if (showUpdateDialog && dialogInfo != null) {
        UpdateDialog(
            info = dialogInfo,
            downloadState = downloadState,
            onUpdateNow = {
                scope.launch {
                    val destFile = ApkInstaller.getUpdateApkFile(context)
                    pendingApkFile = destFile
                    downloadState = UpdateDownloadState.Downloading(0L, -1L)
                    try {
                        updateChecker.downloadApk(dialogInfo.downloadUrl, destFile) { done, total ->
                            scope.launch {
                                if (downloadState is UpdateDownloadState.Downloading) {
                                    downloadState = UpdateDownloadState.Downloading(done, total)
                                }
                            }
                        }
                        launchInstallerOrRequestPermission(destFile)
                    } catch (e: Exception) {
                        downloadState = UpdateDownloadState.Failed(
                            e.message ?: "Download failed. Please check your connection and try again."
                        )
                    }
                }
            },
            onOpenInstallSettings = {
                try {
                    ApkInstaller.openInstallUnknownAppsSettings(context)
                } catch (e: Exception) {
                    showMessage("Open app info and enable \"Install unknown apps\".")
                }
            },
            onInstallDownloaded = {
                pendingApkFile?.takeIf { it.exists() }?.let { launchInstallerOrRequestPermission(it) }
                    ?: run { downloadState = UpdateDownloadState.Failed("Downloaded APK not found. Retry download.") }
            },
            onDismiss = {
                prefs.setDismissedUpdateVersionCode(dialogInfo.versionCode)
                showUpdateDialog = false
                downloadState = UpdateDownloadState.Idle
            }
        )
    }
}

@Composable
private fun navItemColors() = NavigationBarItemDefaults.colors(
    selectedIconColor = VfAccentCyan,
    selectedTextColor = VfAccentCyan,
    indicatorColor = VfPrimaryDim,
    unselectedIconColor = VfTextSecondary,
    unselectedTextColor = VfTextSecondary
)

private fun readSetupStatus(context: Context, apiKeyConfigured: Boolean): SetupStatus = SetupStatus(
    micGranted = PermissionHelper.hasRecordAudioPermission(context),
    notificationGranted = PermissionHelper.hasNotificationPermission(context),
    imeEnabled = PermissionHelper.isVoiceFlowImeEnabled(context),
    imeSelected = PermissionHelper.isVoiceFlowImeSelected(context),
    apiKeyConfigured = apiKeyConfigured
)

private fun readTranslatorStatus(context: Context): TranslatorPermissionStatus =
    TranslatorPermissionStatus(
        overlayGranted = PermissionHelper.canDrawOverlays(context),
        accessibilityGranted = PermissionHelper.isAccessibilityServiceEnabled(context),
        notificationListenerGranted = PermissionHelper.isNotificationListenerEnabled(context)
    )
