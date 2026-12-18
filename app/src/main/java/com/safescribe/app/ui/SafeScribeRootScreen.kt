package com.safescribe.app.ui

import android.app.Activity
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.safescribe.app.R
import com.safescribe.app.ui.screens.LibraryScreen
import com.safescribe.app.ui.screens.OnboardingDialog
import com.safescribe.app.ui.screens.PaywallBottomSheet
import com.safescribe.app.ui.screens.RecordScreen
import com.safescribe.app.ui.screens.SessionDetailScreen
import com.safescribe.app.ui.screens.SettingsScreen
import com.safescribe.app.ui.theme.ObsidianBg
import com.safescribe.app.ui.theme.SurfaceDark
import com.safescribe.app.ui.theme.TealPrimary
import com.safescribe.app.ui.theme.TealSoft
import com.safescribe.app.ui.theme.TextSecondary

@Composable
fun SafeScribeRootScreen(
    viewModel: SafeScribeViewModel,
    activity: Activity,
    topSafeInsetPx: Int,
    bottomSafeInsetPx: Int,
    onEnsureMicPermission: (onGranted: () -> Unit) -> Unit,
    onPickExternalAudio: () -> Unit,
    onShareIntent: (Intent) -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    val telemetry by viewModel.recorderTelemetry.collectAsState()
    val playback by viewModel.playbackState.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val subscription by viewModel.subscription.collectAsState()

    var currentTab by remember { mutableIntStateOf(0) }
    val snackbarHostState = remember { SnackbarHostState() }

    val density = LocalDensity.current
    val topPaddingDp = with(density) { topSafeInsetPx.toDp() }
    val bottomPaddingDp = with(density) { bottomSafeInsetPx.toDp() }

    LaunchedEffect(uiState.statusBanner) {
        val msg = uiState.statusBanner ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearBanner()
    }

    LaunchedEffect(subscription.lastMessage) {
        val msg = subscription.lastMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.billingManager.clearMessage()
    }

    val selectedSession = remember(uiState.sessions, uiState.selectedSessionId) {
        uiState.sessions.firstOrNull { it.id == uiState.selectedSessionId }
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg),
        containerColor = ObsidianBg,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            if (selectedSession == null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = topPaddingDp + 8.dp, start = 20.dp, end = 20.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = stringResource(R.string.app_subtitle),
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary
                        )
                    }

                    Surface(
                        onClick = { viewModel.openPaywall() },
                        color = if (subscription.isPro) TealSoft else SurfaceDark,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, TealPrimary.copy(alpha = 0.5f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WorkspacePremium,
                                contentDescription = null,
                                tint = TealPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (subscription.isPro) {
                                    stringResource(R.string.badge_pro)
                                } else {
                                    stringResource(R.string.badge_try_pro)
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = TealPrimary,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        },
        bottomBar = {
            if (selectedSession == null) {
                NavigationBar(
                    containerColor = SurfaceDark,
                    modifier = Modifier.padding(bottom = bottomPaddingDp)
                ) {
                    NavigationBarItem(
                        selected = currentTab == 0,
                        onClick = { currentTab = 0 },
                        icon = { Icon(Icons.Rounded.Mic, contentDescription = null) },
                        label = { Text(stringResource(R.string.tab_record)) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = TealPrimary,
                            selectedTextColor = TealPrimary,
                            indicatorColor = TealSoft
                        )
                    )
                    NavigationBarItem(
                        selected = currentTab == 1,
                        onClick = { currentTab = 1 },
                        icon = { Icon(Icons.Rounded.FolderCopy, contentDescription = null) },
                        label = { Text(stringResource(R.string.tab_library)) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = TealPrimary,
                            selectedTextColor = TealPrimary,
                            indicatorColor = TealSoft
                        )
                    )
                    NavigationBarItem(
                        selected = currentTab == 2,
                        onClick = { currentTab = 2 },
                        icon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                        label = { Text(stringResource(R.string.tab_settings)) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = TealPrimary,
                            selectedTextColor = TealPrimary,
                            indicatorColor = TealSoft
                        )
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .then(
                    if (selectedSession != null) {
                        Modifier.padding(top = topPaddingDp, bottom = bottomPaddingDp)
                    } else {
                        Modifier
                    }
                )
        ) {
            if (selectedSession != null) {
                SessionDetailScreen(
                    session = selectedSession,
                    transcript = uiState.selectedTranscript,
                    playback = playback,
                    transcription = uiState.transcription,
                    isGeneratingByok = uiState.isGeneratingByokSummary,
                    byokEnabled = settings.byok.enabled,
                    isPro = subscription.isPro,
                    onBack = { viewModel.closeSessionDetail() },
                    onPlayToggle = { viewModel.playOrToggleSession(selectedSession) },
                    onSeekTo = { viewModel.audioPlayer.seekTo(it) },
                    onSkipBy = { viewModel.audioPlayer.skipBy(it) },
                    onCycleSpeed = { viewModel.audioPlayer.cycleSpeed() },
                    onPlayFrom = { ts -> viewModel.playSessionFrom(selectedSession, ts) },
                    onStartTranscribe = { viewModel.transcribeSession(selectedSession) },
                    onCancelTranscribe = { viewModel.cancelTranscription() },
                    onGenerateByokSummary = { viewModel.generateByokSummary(selectedSession) },
                    onAddBookmark = { ts, label -> viewModel.addBookmarkToSession(selectedSession, ts, label) },
                    onDeleteBookmark = { bmId -> viewModel.deleteBookmarkFromSession(selectedSession, bmId) },
                    onRenameSession = { title, cat -> viewModel.renameSession(selectedSession, title, cat) },
                    onExportFormat = { fmt ->
                        viewModel.exportAndShare(selectedSession, fmt)?.let(onShareIntent)
                    },
                    onShareAudio = {
                        viewModel.shareRawAudio(selectedSession)?.let(onShareIntent)
                    },
                    onCopiedNotice = { viewModel.showBanner(it) }
                )
            } else {
                when (currentTab) {
                    0 -> RecordScreen(
                        telemetry = telemetry,
                        defaultCategory = settings.defaultCategory,
                        liveBookmarks = uiState.liveBookmarks,
                        isImportingAudio = uiState.isImportingAudio,
                        isPro = subscription.isPro,
                        freeUsedMinutes = subscription.freeUsedMinutes,
                        freeLimitMinutes = subscription.freeLimitMinutes,
                        onStartRecording = { title, cat ->
                            onEnsureMicPermission {
                                viewModel.startRecording(title, cat)
                            }
                        },
                        onTogglePause = { viewModel.togglePauseRecording() },
                        onStopRecording = { viewModel.stopRecording() },
                        onAddLiveBookmark = { label -> viewModel.addLiveBookmark(label) },
                        onPickExternalAudio = onPickExternalAudio,
                        onOpenPaywall = { viewModel.openPaywall() }
                    )

                    1 -> LibraryScreen(
                        sessions = uiState.sessions,
                        categoryFilter = uiState.categoryFilter,
                        searchQuery = uiState.searchQuery,
                        searchHits = uiState.searchHits,
                        isPro = subscription.isPro,
                        onCategoryFilterChanged = { viewModel.setCategoryFilter(it) },
                        onSearchQueryChanged = { viewModel.setSearchQuery(it) },
                        onOpenSession = { id, seekMs -> viewModel.openSession(id, seekMs) },
                        onDeleteSession = { viewModel.deleteSession(it) }
                    )

                    2 -> SettingsScreen(
                        settings = settings,
                        subscription = subscription,
                        onLanguageSelected = { viewModel.settingsRepo.setLanguageCode(it) },
                        onAutoTranscribeChanged = { viewModel.settingsRepo.setAutoTranscribeOnStop(it) },
                        onSaveByok = { viewModel.updateByokConfig(it) },
                        onOpenPaywall = { viewModel.openPaywall() },
                        onRestorePurchases = { viewModel.billingManager.restorePurchases(silent = false) },
                        onToggleDebugPro = { viewModel.billingManager.setDebugProOverride(it) }
                    )
                }
            }
        }
    }

    if (!settings.hasCompletedOnboarding) {
        OnboardingDialog(
            onFinish = { viewModel.settingsRepo.markOnboardingCompleted() }
        )
    }

    if (uiState.showPaywall) {
        PaywallBottomSheet(
            state = subscription,
            reason = uiState.paywallReason,
            onDismiss = { viewModel.closePaywall() },
            onPurchase = { option ->
                viewModel.billingManager.launchPurchaseFlow(activity, option)
            },
            onRestore = {
                viewModel.billingManager.restorePurchases(silent = false)
            }
        )
    }
}
