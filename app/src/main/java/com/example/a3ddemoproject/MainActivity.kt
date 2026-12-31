package com.example.a3ddemoproject

import android.Manifest
import android.app.WallpaperManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.a3ddemoproject.BuildConfig
import com.example.a3ddemoproject.auth.AuthResult
import com.example.a3ddemoproject.auth.AuthStore
import com.example.a3ddemoproject.auth.SupabaseAuthClient
import com.example.a3ddemoproject.community.CommunityResult
import com.example.a3ddemoproject.community.CustomRequestHelper
import com.example.a3ddemoproject.community.FeedbackSubmission
import com.example.a3ddemoproject.community.FeedbackValidator
import com.example.a3ddemoproject.community.Reaction
import com.example.a3ddemoproject.community.ReactionCounts
import com.example.a3ddemoproject.community.ReactionLogic
import com.example.a3ddemoproject.community.ReactionSnapshot
import com.example.a3ddemoproject.community.SupabaseCommunityClient
import com.example.a3ddemoproject.ui.AuthScreen
import com.example.a3ddemoproject.ui.CustomRequestSheet
import com.example.a3ddemoproject.ui.FeedbackScreen
import com.example.a3ddemoproject.ui.FeedbackSheet
import com.example.a3ddemoproject.ui.GalleryScreen
import com.example.a3ddemoproject.ui.PollsScreen
import com.example.a3ddemoproject.ui.PreviewScreen
import com.example.a3ddemoproject.ui.ProfileScreen
import com.example.a3ddemoproject.ui.RedeemCodeScreen
import com.example.a3ddemoproject.ui.theme._3DdemoprojectTheme
import com.example.a3ddemoproject.update.ApkUpdateInstaller
import com.example.a3ddemoproject.update.AppUpdateChecker
import com.example.a3ddemoproject.update.AppUpdateInfo
import com.example.a3ddemoproject.update.SyncStateChecker
import com.example.a3ddemoproject.update.SyncStateResult
import com.example.a3ddemoproject.update.UpdateCheckWorker
import java.io.File
import kotlinx.coroutines.delay
import com.example.a3ddemoproject.wallpaper.DepthWallpaperService
import com.example.a3ddemoproject.wallpaper.PackSyncManager
import com.example.a3ddemoproject.wallpaper.ShaderSyncManager
import com.example.a3ddemoproject.wallpaper.UnlockCodeManager
import com.example.a3ddemoproject.wallpaper.WallpaperClearHelper
import com.example.a3ddemoproject.wallpaper.WallpaperConfig
import com.example.a3ddemoproject.wallpaper.WallpaperPack
import com.example.a3ddemoproject.wallpaper.WallpaperPacks
import com.example.a3ddemoproject.wallpaper.WallpaperStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private var pendingOAuthCallbackUri by mutableStateOf<Uri?>(null)
    private var openUpdateDialogRequest by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Block screenshots, screen recording, and recents thumbnail previews.
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE,
        )
        enableEdgeToEdge()
        captureIncomingIntent(intent)
        UpdateCheckWorker.ensureChannel(this)
        UpdateCheckWorker.enqueue(this)
        val store = WallpaperStore(this)
        val authStore = AuthStore(this)
        val authClient = SupabaseAuthClient()
        setContent {
            val isDarkTheme = isSystemInDarkTheme()
            _3DdemoprojectTheme(darkTheme = isDarkTheme) {
                DepthWallpaperApp(
                    store = store,
                    authStore = authStore,
                    authClient = authClient,
                    isDarkTheme = isDarkTheme,
                    pendingOAuthCallbackUri = pendingOAuthCallbackUri,
                    onConsumeOAuthCallback = { pendingOAuthCallbackUri = null },
                    openUpdateDialogRequest = openUpdateDialogRequest,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureIncomingIntent(intent)
    }

    private fun captureIncomingIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(UpdateCheckWorker.EXTRA_OPEN_UPDATE_DIALOG, false)) {
            openUpdateDialogRequest += 1
            intent.removeExtra(UpdateCheckWorker.EXTRA_OPEN_UPDATE_DIALOG)
        }
        val data = intent.data ?: return
        if (data.scheme == SupabaseAuthClient.REDIRECT_SCHEME &&
            data.host == SupabaseAuthClient.REDIRECT_HOST
        ) {
            pendingOAuthCallbackUri = data
            intent.data = null
        }
    }
}

@Composable
private fun DepthWallpaperApp(
    store: WallpaperStore,
    authStore: AuthStore,
    authClient: SupabaseAuthClient,
    isDarkTheme: Boolean,
    pendingOAuthCallbackUri: Uri?,
    onConsumeOAuthCallback: () -> Unit,
    openUpdateDialogRequest: Int,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var session by remember { mutableStateOf(authStore.loadSession()) }
    var blockedMessage by rememberSaveable { mutableStateOf<String?>(null) }
    var blockedEmail by rememberSaveable { mutableStateOf("") }
    var resumeCheckTick by remember { mutableIntStateOf(0) }
    var packs by remember { mutableStateOf(WallpaperPacks.all(context)) }
    var pendingUpdate by remember { mutableStateOf<AppUpdateInfo?>(null) }
    var dismissedUpdateCode by rememberSaveable { mutableIntStateOf(-1) }
    val communityClient = remember { SupabaseCommunityClient() }
    var showFeedbackSheet by rememberSaveable { mutableStateOf(false) }
    var feedbackWallpaperId by rememberSaveable { mutableStateOf<String?>(null) }
    var feedbackWallpaperTitle by rememberSaveable { mutableStateOf<String?>(null) }
    var lastFeedbackSentAtMs by rememberSaveable { mutableLongStateOf(0L) }
    var showCustomRequestSheet by rememberSaveable { mutableStateOf(false) }
    var showPollsScreen by rememberSaveable { mutableStateOf(false) }
    var showRedeemCodeScreen by rememberSaveable { mutableStateOf(false) }
    var reactionSnapshot by remember(session?.userId) { mutableStateOf(ReactionSnapshot()) }
    var reactionCountsInFlight by remember(session?.userId) { mutableStateOf(false) }
    var inFlightReactionPacks by remember(session?.userId) { mutableStateOf(emptySet<String>()) }
    var lastReactionTapMs by remember(session?.userId) { mutableStateOf(emptyMap<String, Long>()) }

    // Fetch the signed-in user's reactions + aggregate counts in two single calls (cached ~5 min).
    LaunchedEffect(session?.userId) {
        val activeSession = session ?: return@LaunchedEffect
        val nowMs = System.currentTimeMillis()
        if (reactionSnapshot.isFresh(nowMs) || reactionCountsInFlight) return@LaunchedEffect
        reactionCountsInFlight = true
        val onRefreshed: (com.example.a3ddemoproject.auth.AuthSession) -> Unit = { refreshed ->
            authStore.saveSession(refreshed)
            session = refreshed
        }
        val myRes = communityClient.fetchMyReactions(activeSession, onRefreshed)
        val countsRes = communityClient.fetchReactionCounts(activeSession, onRefreshed)
        reactionCountsInFlight = false
        if (session?.userId != activeSession.userId) return@LaunchedEffect
        if (myRes is CommunityResult.Success || countsRes is CommunityResult.Success) {
            reactionSnapshot = ReactionSnapshot(
                userReactions = (myRes as? CommunityResult.Success)?.value
                    ?: reactionSnapshot.userReactions,
                counts = (countsRes as? CommunityResult.Success)?.value
                    ?: reactionSnapshot.counts,
                fetchedAtMs = System.currentTimeMillis(),
            )
        }
    }

    fun toggleReaction(wallpaperId: String, tapped: Reaction) {
        val activeSession = session
        if (activeSession == null) {
            toast(context, "Sign in to continue")
            return
        }
        val nowMs = System.currentTimeMillis()
        val prevTap = lastReactionTapMs[wallpaperId] ?: 0L
        if (ReactionLogic.shouldDebounce(prevTap, nowMs) || wallpaperId in inFlightReactionPacks) {
            return
        }
        lastReactionTapMs = lastReactionTapMs + (wallpaperId to nowMs)

        val prevReaction = reactionSnapshot.userReactions[wallpaperId] ?: Reaction.NONE
        val prevCounts = reactionSnapshot.counts[wallpaperId] ?: ReactionCounts()
        val (nextReaction, nextCounts) = ReactionLogic.applyTransition(prevReaction, prevCounts, tapped)

        // Optimistic UI update
        val updatedUserMap = if (nextReaction == Reaction.NONE) {
            reactionSnapshot.userReactions - wallpaperId
        } else {
            reactionSnapshot.userReactions + (wallpaperId to nextReaction)
        }
        reactionSnapshot = reactionSnapshot.copy(
            userReactions = updatedUserMap,
            counts = reactionSnapshot.counts + (wallpaperId to nextCounts),
        )
        inFlightReactionPacks = inFlightReactionPacks + wallpaperId

        scope.launch {
            val result = communityClient.setReaction(
                session = activeSession,
                wallpaperId = wallpaperId,
                reaction = nextReaction,
                onSessionRefreshed = { refreshed ->
                    authStore.saveSession(refreshed)
                    session = refreshed
                },
            )
            inFlightReactionPacks = inFlightReactionPacks - wallpaperId
            if (result !is CommunityResult.Success) {
                // Roll back optimistic change for this wallpaper on failure
                val rollbackUserMap = if (prevReaction == Reaction.NONE) {
                    reactionSnapshot.userReactions - wallpaperId
                } else {
                    reactionSnapshot.userReactions + (wallpaperId to prevReaction)
                }
                reactionSnapshot = reactionSnapshot.copy(
                    userReactions = rollbackUserMap,
                    counts = reactionSnapshot.counts + (wallpaperId to prevCounts),
                )
                val errorMessage = when (result) {
                    is CommunityResult.Unauthorized -> result.message
                    is CommunityResult.Error -> result.message
                    is CommunityResult.Success -> ""
                }
                if (errorMessage.isNotBlank()) {
                    Toast.makeText(context, errorMessage, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { }

    // Ask for notification permission after the user signs in so they have context.
    LaunchedEffect(session?.userId) {
        if (session == null) return@LaunchedEffect
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            UpdateCheckWorker.shouldRequestNotificationPermission(context)
        ) {
            UpdateCheckWorker.markNotificationPermissionRequested(context)
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // Foreground check throttled to once every 30 min; uses /api/sync-state first when available.
    LaunchedEffect(Unit) {
        val savedAppVersion = UpdateCheckWorker.savedAppVersionCode(context)
        val appUpgraded = savedAppVersion in 1 until BuildConfig.VERSION_CODE
        if (appUpgraded) {
            // Re-evaluate minAppVersionCode pack visibility immediately after an app update.
            val refreshed = withContext(Dispatchers.IO) {
                WallpaperPacks.invalidateCache()
                WallpaperPacks.all(context)
            }
            packs = refreshed
        }
        if (!appUpgraded && !UpdateCheckWorker.shouldRunForegroundCheck(context)) return@LaunchedEffect

        val savedEtag = if (appUpgraded) null else UpdateCheckWorker.savedSyncStateEtag(context)
        val savedPacksVersion = UpdateCheckWorker.savedPacksVersion(context)
        val savedShaderVersion = UpdateCheckWorker.savedShaderVersion(context)
        var shouldCheckPacks = true
        var shouldCheckShader = true
        var shouldCheckUpdate = true
        var etagToSave: String? = null
        var packsVersionToSave: String? = null
        var shaderVersionToSave: String? = null
        var fallbackNotBeforeMs: Long? = null

        when (val stateResult = SyncStateChecker.fetch(etag = savedEtag)) {
            is SyncStateResult.NotConfigured -> {
                UpdateCheckWorker.markForegroundCheckCompleted(context)
                return@LaunchedEffect
            }
            is SyncStateResult.NotModified -> {
                if (!appUpgraded) {
                    UpdateCheckWorker.markForegroundCheckCompleted(context)
                    return@LaunchedEffect
                }
                shouldCheckShader = true
                shouldCheckPacks = true
                shouldCheckUpdate = false
            }
            is SyncStateResult.Updated -> {
                val state = stateResult.state
                etagToSave = stateResult.etag
                packsVersionToSave = state.packsVersion
                shaderVersionToSave = state.shaderVersion
                fallbackNotBeforeMs = state.notBeforeMs
                shouldCheckPacks = appUpgraded || state.packsVersion == null || state.packsVersion != savedPacksVersion
                shouldCheckShader = appUpgraded || (state.shaderVersion != null && state.shaderVersion != savedShaderVersion)
                shouldCheckUpdate = state.appVersionCode != null &&
                    state.appVersionCode > BuildConfig.VERSION_CODE
            }
            is SyncStateResult.Unavailable -> {
                // Fallback when /api/sync-state isn't deployed yet or is temporarily unreachable.
            }
        }

        // Only advance the shared sync-state ETag after all checked branches succeed so
        // foreground checks never swallow notifications or mask a failed sync.
        var packsOk = !shouldCheckPacks
        var shaderOk = !shouldCheckShader
        var updateOk = !shouldCheckUpdate
        var newPacksNotified = false
        var updatedPackIdsForNotify: List<String> = emptyList()
        var syncedPacksVersionForNotify: String? = packsVersionToSave
        var shaderUpdatedForNotify = false
        var syncedShaderVersionForNotify: String? = shaderVersionToSave

        val packsJob = if (shouldCheckPacks) {
            launch {
                val syncResult = PackSyncManager.sync(context)
                packsOk = syncResult.status != PackSyncManager.SyncStatus.ERROR &&
                    syncResult.status != PackSyncManager.SyncStatus.PARTIAL_FAILURE
                updatedPackIdsForNotify = syncResult.updatedPackIds
                syncedPacksVersionForNotify = packsVersionToSave ?: syncResult.version
                if (syncResult.newPackIds.isNotEmpty()) {
                    newPacksNotified = true
                    UpdateCheckWorker.notifyNewPacks(
                        context = context,
                        newPackIds = syncResult.newPackIds,
                        packsVersion = syncedPacksVersionForNotify,
                    )
                }
                if (syncResult.changed || appUpgraded) {
                    val refreshed = withContext(Dispatchers.IO) {
                        WallpaperPacks.invalidateCache()
                        WallpaperPacks.all(context)
                    }
                    packs = refreshed
                }
                if (packsOk && packsVersionToSave != null) {
                    UpdateCheckWorker.saveSyncStateSnapshot(
                        context = context,
                        etag = null,
                        packsVersion = packsVersionToSave,
                    )
                }
            }
        } else {
            null
        }
        val shaderJob = if (shouldCheckShader) {
            launch {
                val shaderResult = ShaderSyncManager.sync(context)
                shaderOk = shaderResult.status != ShaderSyncManager.SyncStatus.ERROR &&
                    shaderResult.status != ShaderSyncManager.SyncStatus.HASH_MISMATCH
                shaderUpdatedForNotify = shaderResult.updated
                syncedShaderVersionForNotify = shaderResult.version ?: shaderVersionToSave
                if (shaderOk && shaderVersionToSave != null) {
                    UpdateCheckWorker.saveSyncStateSnapshot(
                        context = context,
                        etag = null,
                        packsVersion = null,
                        shaderVersion = shaderVersionToSave,
                    )
                }
            }
        } else {
            null
        }
        val updateJob = if (shouldCheckUpdate) {
            launch {
                val info = AppUpdateChecker.check()
                val nowMs = System.currentTimeMillis()
                if (info != null) {
                    val effectiveNotBefore = info.notBeforeMs ?: fallbackNotBeforeMs
                    if (SyncStateChecker.isPastNotBefore(effectiveNotBefore, nowMs)) {
                        UpdateCheckWorker.markUpdateVersionNotified(context, info.versionCode)
                        if (info.forceUpdate || info.versionCode != dismissedUpdateCode) {
                            pendingUpdate = info
                        }
                    } else if (effectiveNotBefore != null) {
                        UpdateCheckWorker.recordPendingUpdateNotBefore(context, effectiveNotBefore)
                        UpdateCheckWorker.scheduleDeferredNotify(
                            context = context,
                            delayMs = (effectiveNotBefore - nowMs).coerceAtLeast(1_000L),
                        )
                    }
                    updateOk = true
                } else if (fallbackNotBeforeMs != null && !SyncStateChecker.isPastNotBefore(fallbackNotBeforeMs, nowMs)) {
                    UpdateCheckWorker.recordPendingUpdateNotBefore(context, fallbackNotBeforeMs)
                    UpdateCheckWorker.scheduleDeferredNotify(
                        context = context,
                        delayMs = (fallbackNotBeforeMs - nowMs).coerceAtLeast(1_000L),
                    )
                    updateOk = true
                } else {
                    updateOk = false
                }
            }
        } else {
            null
        }
        packsJob?.join()
        shaderJob?.join()
        updateJob?.join()
        if (shaderUpdatedForNotify || updatedPackIdsForNotify.isNotEmpty()) {
            UpdateCheckWorker.notifyEffectsUpdated(
                context = context,
                updatedPackIds = updatedPackIdsForNotify,
                packsVersion = syncedPacksVersionForNotify,
                shaderUpdated = shaderUpdatedForNotify,
                shaderVersion = syncedShaderVersionForNotify,
                newPacksAlreadyNotified = newPacksNotified,
            )
        }
        if (packsOk && shaderOk && updateOk) {
            UpdateCheckWorker.saveSyncStateSnapshot(
                context = context,
                etag = etagToSave,
                packsVersion = null,
            )
        }
        UpdateCheckWorker.markForegroundCheckCompleted(context)
    }

    // Re-open the update dialog when the user taps an app update notification.
    LaunchedEffect(openUpdateDialogRequest) {
        if (openUpdateDialogRequest <= 0) return@LaunchedEffect
        dismissedUpdateCode = -1
        val info = AppUpdateChecker.check()
        if (info != null && SyncStateChecker.isPastNotBefore(info.notBeforeMs, System.currentTimeMillis())) {
            pendingUpdate = info
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                resumeCheckTick += 1
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Re-check stored sessions on startup and resume so device removals take effect immediately.
    LaunchedEffect(session?.userId, resumeCheckTick) {
        val active = session ?: return@LaunchedEffect
        val result = authClient.verifyStoredSession(
            session = active,
            deviceId = authStore.deviceId(),
            deviceName = authStore.deviceName(),
        )
        when (result) {
            is AuthResult.Success -> {
                if (result.session != active) {
                    authStore.saveSession(result.session)
                    session = result.session
                }
            }
            is AuthResult.DeviceLimitBlocked -> {
                authStore.clearSession()
                blockedEmail = result.email
                blockedMessage = result.message
                session = null
                scope.launch(Dispatchers.IO) {
                    WallpaperClearHelper.clearIfAuradepth(context)
                }
            }
            is AuthResult.Error -> {
                authStore.clearSession()
                session = null
                scope.launch(Dispatchers.IO) {
                    WallpaperClearHelper.clearIfAuradepth(context)
                }
            }
            else -> Unit
        }
    }

    val updateDialog: @Composable () -> Unit = {
        val info = pendingUpdate
        if (info != null) {
            AppUpdateDialog(
                info = info,
                onDismiss = {
                    if (!info.forceUpdate) {
                        dismissedUpdateCode = info.versionCode
                        pendingUpdate = null
                    }
                },
            )
        }
    }

    fun submitFeedbackRequest(
        submission: FeedbackSubmission,
        onDone: (error: String?) -> Unit,
    ) {
        val activeSession = session
        if (activeSession == null) {
            onDone("Sign in to continue.")
            return
        }
        val waitSeconds = FeedbackValidator.cooldownSecondsLeft(
            lastSentAtMs = lastFeedbackSentAtMs,
            nowMs = System.currentTimeMillis(),
        )
        if (waitSeconds > 0) {
            onDone("Please wait ${waitSeconds}s before sending again.")
            return
        }
        scope.launch {
            when (
                val res = communityClient.submitFeedback(
                    session = activeSession,
                    submission = submission,
                    onSessionRefreshed = { refreshed ->
                        authStore.saveSession(refreshed)
                        session = refreshed
                    },
                )
            ) {
                is CommunityResult.Success -> {
                    lastFeedbackSentAtMs = System.currentTimeMillis()
                    onDone(null)
                }
                is CommunityResult.Unauthorized -> onDone(res.message)
                is CommunityResult.Error -> onDone(res.message)
            }
        }
    }

    val feedbackSheet: @Composable () -> Unit = {
        if (showFeedbackSheet) {
            FeedbackSheet(
                isSignedIn = session != null,
                wallpaperId = feedbackWallpaperId,
                wallpaperTitle = feedbackWallpaperTitle,
                lastSentAtMs = lastFeedbackSentAtMs,
                onDismiss = { showFeedbackSheet = false },
                onSubmit = ::submitFeedbackRequest,
            )
        }
    }

    val currentSession = session
    if (currentSession == null) {
        AuthScreen(
            authClient = authClient,
            authStore = authStore,
            initialBlockedMessage = blockedMessage,
            initialBlockedEmail = blockedEmail,
            pendingOAuthCallbackUri = pendingOAuthCallbackUri,
            onConsumeOAuthCallback = onConsumeOAuthCallback,
            isDarkTheme = isDarkTheme,
            onAuthenticated = { newSession ->
                blockedMessage = null
                blockedEmail = ""
                session = newSession
            },
        )
        updateDialog()
        return
    }

    val categories = remember(packs) { WallpaperPacks.groupedByCategory(packs) }

    // Saveable, so rotating the phone doesn't throw you back to the folder list.
    var openCategoryId by rememberSaveable { mutableStateOf<String?>(null) }
    var openPackId by rememberSaveable { mutableStateOf<String?>(null) }
    var activeTabName by rememberSaveable { mutableStateOf(MainTab.WALLPAPERS.name) }
    val activeTab = MainTab.valueOf(activeTabName)

    var selectedPackId by remember { mutableStateOf(store.selectedPackId) }
    var isAuradepthLive by remember { mutableStateOf(false) }
    // Refresh unlocked custom wallpapers on every app launch/resume (not behind the 30-min sync throttle),
    // so deleting/revoking a code in /admin removes it from My wallpapers right away.
    var lastUnlockedCheckMs by remember { mutableStateOf(0L) }
    LaunchedEffect(resumeCheckTick) {
        val nowMs = System.currentTimeMillis()
        if (lastUnlockedCheckMs > 0L && nowMs - lastUnlockedCheckMs < 15_000L) return@LaunchedEffect
        lastUnlockedCheckMs = nowMs
        UnlockCodeManager.refreshUnlockedPacks(context)
        // Always sync UI state from manifest after refresh, even if UpdateCheckWorker removed the pack first.
        val refreshed = withContext(Dispatchers.IO) {
            WallpaperPacks.invalidateCache()
            WallpaperPacks.all(context)
        }
        if (refreshed != packs) {
            packs = refreshed
        }
    }

    LaunchedEffect(resumeCheckTick, openPackId) {
        val activeNow = withContext(Dispatchers.IO) {
            WallpaperClearHelper.isAuradepthActive(context)
        }
        isAuradepthLive = activeNow
        // Some OEM wallpaper pickers commit the new wallpaper shortly after returning to the app.
        if (!activeNow) {
            kotlinx.coroutines.delay(500L)
            isAuradepthLive = withContext(Dispatchers.IO) {
                WallpaperClearHelper.isAuradepthActive(context)
            }
        }
    }
    val livePackId = if (isAuradepthLive) selectedPackId else null
    var tunedPackIds by remember(packs) {
        mutableStateOf(packs.filter { store.hasOverride(it.id) }.map { it.id }.toSet())
    }

    fun handleSignOut() {
        val toSignOut = currentSession
        val currentDeviceId = authStore.deviceId()
        activeTabName = MainTab.WALLPAPERS.name
        showPollsScreen = false
        showRedeemCodeScreen = false
        authStore.clearSession()
        session = null
        scope.launch(Dispatchers.IO) {
            WallpaperClearHelper.clearIfAuradepth(context)
            authClient.signOut(toSignOut, currentDeviceId)
        }
    }

    val pack = packs.firstOrNull { it.id == openPackId }
    if (showRedeemCodeScreen && pack == null) {
        BackHandler { showRedeemCodeScreen = false }
        RedeemCodeScreen(
            onBack = { showRedeemCodeScreen = false },
            onUnlocked = { unlockedPack ->
                showRedeemCodeScreen = false
                scope.launch {
                    val refreshed = withContext(Dispatchers.IO) {
                        WallpaperPacks.invalidateCache()
                        WallpaperPacks.all(context)
                    }
                    packs = refreshed
                    openCategoryId = WallpaperPacks.MY_WALLPAPERS_CATEGORY_ID
                    openPackId = unlockedPack.id
                    toast(context, "Wallpaper unlocked!")
                }
            },
        )
        updateDialog()
        return
    }
    if (showPollsScreen && pack == null) {
        BackHandler { showPollsScreen = false }
        PollsScreen(
            session = session,
            communityClient = communityClient,
            onSessionRefreshed = { refreshed ->
                authStore.saveSession(refreshed)
                session = refreshed
            },
            onBack = { showPollsScreen = false },
        )
        updateDialog()
        return
    }
    if (pack == null) {
        if (activeTab == MainTab.PROFILE || activeTab == MainTab.FEEDBACK) {
            BackHandler { activeTabName = MainTab.WALLPAPERS.name }
        } else {
            val openCategory = categories.firstOrNull { it.id == openCategoryId }
            if (openCategory != null) {
                BackHandler { openCategoryId = null }
            }
        }

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            bottomBar = {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                ) {
                    NavigationBarItem(
                        selected = activeTab == MainTab.WALLPAPERS,
                        onClick = { activeTabName = MainTab.WALLPAPERS.name },
                        icon = {
                            Icon(
                                imageVector = WallpapersTabIcon,
                                contentDescription = "Wallpapers",
                            )
                        },
                        label = { Text("Wallpapers") },
                    )
                    NavigationBarItem(
                        selected = activeTab == MainTab.FEEDBACK,
                        onClick = { activeTabName = MainTab.FEEDBACK.name },
                        icon = {
                            Icon(
                                imageVector = FeedbackTabIcon,
                                contentDescription = "Feedback",
                            )
                        },
                        label = { Text("Feedback") },
                    )
                    NavigationBarItem(
                        selected = activeTab == MainTab.PROFILE,
                        onClick = { activeTabName = MainTab.PROFILE.name },
                        icon = {
                            Icon(
                                imageVector = ProfileTabIcon,
                                contentDescription = "Profile",
                            )
                        },
                        label = { Text("Profile") },
                    )
                }
            },
        ) { innerPadding ->
            if (activeTab == MainTab.PROFILE) {
                ProfileScreen(
                    session = currentSession,
                    currentDeviceId = authStore.deviceId(),
                    currentDeviceName = authStore.deviceName(),
                    authClient = authClient,
                    onSignOut = ::handleSignOut,
                    modifier = Modifier.padding(innerPadding),
                )
            } else if (activeTab == MainTab.FEEDBACK) {
                FeedbackScreen(
                    isSignedIn = session != null,
                    lastSentAtMs = lastFeedbackSentAtMs,
                    onSubmit = ::submitFeedbackRequest,
                    onOpenCustomRequest = { showCustomRequestSheet = true },
                    modifier = Modifier.padding(innerPadding),
                )
            } else if (packs.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "No wallpaper packs found in assets/wallpapers.",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            } else {
                val openCategory = categories.firstOrNull { it.id == openCategoryId }
                val likeCounts = remember(reactionSnapshot.counts) {
                    reactionSnapshot.counts.mapValues { it.value.likes }
                }
                GalleryScreen(
                    categories = categories,
                    openCategory = openCategory,
                    selectedPackId = livePackId,
                    tunedPackIds = tunedPackIds,
                    likeCounts = likeCounts,
                    userReactions = reactionSnapshot.userReactions,
                    onOpenCategory = { openCategoryId = it.id },
                    onCloseCategory = { openCategoryId = null },
                    onOpenPack = { openPackId = it.id },
                    onOpenPolls = { showPollsScreen = true },
                    onOpenRedeemCode = { showRedeemCodeScreen = true },
                    modifier = Modifier.padding(innerPadding),
                )
            }
        }
        updateDialog()
        feedbackSheet()
        if (showCustomRequestSheet) {
            CustomRequestSheet(
                isSignedIn = session != null,
                onDismiss = { showCustomRequestSheet = false },
                onSendRequest = { request ->
                    showCustomRequestSheet = false
                    openWhatsAppCustomRequest(
                        context = context,
                        rawPhoneNumber = BuildConfig.WHATSAPP_NUMBER,
                        message = CustomRequestHelper.buildMessage(request),
                    )
                },
            )
        }
        return
    }

    BackHandler { openPackId = null }

    val initialConfig = remember(pack.id, tunedPackIds, pack.updatedAt) { store.configFor(pack.id) }
    val shippedConfig = remember(pack.id, pack.updatedAt) { store.shippedConfigFor(pack.id) }

    PreviewScreen(
        pack = pack,
        initialConfig = initialConfig,
        shippedConfig = shippedConfig,
        isLive = pack.id == livePackId,
        isTuned = pack.id in tunedPackIds,
        onBack = { openPackId = null },
        onApply = { config ->
            persist(store, pack.id, config, shippedConfig)
            // The service reads this, so the wallpaper switches even without the picker.
            store.selectedPackId = pack.id
            selectedPackId = pack.id
            tunedPackIds = refreshTuned(store, packs)
            openLiveWallpaperPicker(context)
        },
        onRemoveWallpaper = {
            scope.launch {
                when (withContext(Dispatchers.IO) { WallpaperClearHelper.clearBothScreens(context) }) {
                    WallpaperClearHelper.ClearResult.CLEARED -> {
                        isAuradepthLive = false
                        toast(context, "Wallpaper removed from Home and Lock screens")
                    }
                    WallpaperClearHelper.ClearResult.NOT_ACTIVE -> {
                        isAuradepthLive = false
                        toast(context, "Auradepth is not currently set on your screen")
                    }
                    WallpaperClearHelper.ClearResult.FAILED -> {
                        toast(context, "Could not remove wallpaper. Change it in system settings.")
                    }
                }
            }
        },
        onSaveTuning = { config ->
            persist(store, pack.id, config, shippedConfig)
            tunedPackIds = refreshTuned(store, packs)
            toast(context, "Tuning saved")
        },
        onReset = {
            store.clearOverride(pack.id)
            tunedPackIds = refreshTuned(store, packs)
            toast(context, "Back to the shipped config")
        },
        reaction = reactionSnapshot.userReactions[pack.id] ?: Reaction.NONE,
        likeCount = reactionSnapshot.counts[pack.id]?.likes ?: 0L,
        onToggleReaction = { tapped -> toggleReaction(pack.id, tapped) },
    )
    updateDialog()
    feedbackSheet()
}

private sealed class UpdateDialogUiState {
    data object Idle : UpdateDialogUiState()
    data class Downloading(val progressPercent: Int?, val isPending: Boolean = false) : UpdateDialogUiState()
    data class Paused(val progressPercent: Int?, val reason: String) : UpdateDialogUiState()
    data class Verifying(val file: File, val expectedSha256: String?) : UpdateDialogUiState()
    data class NeedsInstallPermission(val file: File) : UpdateDialogUiState()
    data class ReadyToInstall(val file: File) : UpdateDialogUiState()
    data class Error(val message: String, val allowBrowserFallback: Boolean) : UpdateDialogUiState()
}

@Composable
private fun AppUpdateDialog(
    info: AppUpdateInfo,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var uiState by remember(info.versionCode) {
        mutableStateOf<UpdateDialogUiState>(UpdateDialogUiState.Idle)
    }
    var resumeTick by remember(info.versionCode) { mutableIntStateOf(0) }

    // Run SHA-256 verification in its own LaunchedEffect keyed on the Verifying target so
    // stopping the DownloadManager poll loop (`shouldPoll` -> false) can never cancel it.
    val verifyingState = uiState as? UpdateDialogUiState.Verifying
    LaunchedEffect(info.versionCode, verifyingState?.file?.absolutePath, verifyingState?.expectedSha256) {
        val target = verifyingState ?: return@LaunchedEffect
        when (val result = ApkUpdateInstaller.verifyFileSha256Async(target.file, target.expectedSha256)) {
            is ApkUpdateInstaller.Sha256Result.Verified -> {
                if (ApkUpdateInstaller.canRequestPackageInstalls(context)) {
                    uiState = UpdateDialogUiState.ReadyToInstall(target.file)
                    if (!ApkUpdateInstaller.launchInstall(context, target.file)) {
                        uiState = UpdateDialogUiState.Error(
                            message = "Could not open the Android installer for this APK.",
                            allowBrowserFallback = true,
                        )
                    }
                } else {
                    uiState = UpdateDialogUiState.NeedsInstallPermission(target.file)
                }
            }
            is ApkUpdateInstaller.Sha256Result.Mismatch -> {
                withContext(Dispatchers.IO) { ApkUpdateInstaller.clearDownload(context) }
                uiState = UpdateDialogUiState.Error(
                    message = "SHA-256 verification failed. The downloaded APK was removed for safety.",
                    allowBrowserFallback = false,
                )
            }
            is ApkUpdateInstaller.Sha256Result.FileMissing -> {
                withContext(Dispatchers.IO) { ApkUpdateInstaller.clearDownload(context) }
                uiState = UpdateDialogUiState.Error(
                    message = "Downloaded APK file is missing. Please try again.",
                    allowBrowserFallback = true,
                )
            }
            is ApkUpdateInstaller.Sha256Result.ReadError -> {
                withContext(Dispatchers.IO) { ApkUpdateInstaller.clearDownload(context) }
                uiState = UpdateDialogUiState.Error(
                    message = result.message,
                    allowBrowserFallback = true,
                )
            }
        }
    }

    DisposableEffect(lifecycleOwner, info.versionCode) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                resumeTick += 1
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Resume an in-flight download or finish install right after the user toggles Install unknown apps.
    LaunchedEffect(info.versionCode, resumeTick) {
        val current = uiState
        if (current is UpdateDialogUiState.NeedsInstallPermission) {
            if (ApkUpdateInstaller.canRequestPackageInstalls(context)) {
                uiState = UpdateDialogUiState.ReadyToInstall(current.file)
                ApkUpdateInstaller.launchInstall(context, current.file)
            }
            return@LaunchedEffect
        }
        if (current is UpdateDialogUiState.Verifying || current is UpdateDialogUiState.ReadyToInstall) {
            return@LaunchedEffect
        }
        when (val status = withContext(Dispatchers.IO) { ApkUpdateInstaller.queryStatus(context, info.versionCode) }) {
            is ApkUpdateInstaller.DownloadStatus.Downloading -> {
                uiState = UpdateDialogUiState.Downloading(status.progressPercent, status.isPending)
            }
            is ApkUpdateInstaller.DownloadStatus.Paused -> {
                uiState = UpdateDialogUiState.Paused(status.progressPercent, status.reason)
            }
            is ApkUpdateInstaller.DownloadStatus.Complete -> {
                uiState = UpdateDialogUiState.Verifying(status.file, info.apkSha256 ?: status.expectedSha256)
            }
            is ApkUpdateInstaller.DownloadStatus.Failed -> {
                if (current is UpdateDialogUiState.Downloading || current is UpdateDialogUiState.Paused) {
                    uiState = UpdateDialogUiState.Error(
                        message = status.message,
                        allowBrowserFallback = true,
                    )
                }
            }
            is ApkUpdateInstaller.DownloadStatus.Idle -> Unit
        }
    }

    // Poll DownloadManager on Dispatchers.IO while downloading or paused so UI stays responsive.
    val shouldPoll = uiState is UpdateDialogUiState.Downloading || uiState is UpdateDialogUiState.Paused
    LaunchedEffect(info.versionCode, shouldPoll) {
        if (!shouldPoll) return@LaunchedEffect
        while (true) {
            delay(500L)
            when (val status = withContext(Dispatchers.IO) { ApkUpdateInstaller.queryStatus(context, info.versionCode) }) {
                is ApkUpdateInstaller.DownloadStatus.Downloading -> {
                    uiState = UpdateDialogUiState.Downloading(status.progressPercent, status.isPending)
                }
                is ApkUpdateInstaller.DownloadStatus.Paused -> {
                    uiState = UpdateDialogUiState.Paused(status.progressPercent, status.reason)
                }
                is ApkUpdateInstaller.DownloadStatus.Complete -> {
                    uiState = UpdateDialogUiState.Verifying(status.file, info.apkSha256 ?: status.expectedSha256)
                    break
                }
                is ApkUpdateInstaller.DownloadStatus.Failed -> {
                    uiState = UpdateDialogUiState.Error(
                        message = status.message,
                        allowBrowserFallback = true,
                    )
                    break
                }
                is ApkUpdateInstaller.DownloadStatus.Idle -> {
                    uiState = UpdateDialogUiState.Idle
                    break
                }
            }
        }
    }

    fun startUpdateDownload() {
        val id = ApkUpdateInstaller.startDownload(context, info)
        if (id != null) {
            uiState = UpdateDialogUiState.Downloading(progressPercent = null, isPending = true)
        } else {
            openUpdateUrl(context, info.apkUrl)
            if (!info.forceUpdate) onDismiss()
        }
    }

    val state = uiState
    val allowDismiss = !info.forceUpdate && state !is UpdateDialogUiState.Verifying

    AlertDialog(
        onDismissRequest = { if (allowDismiss) onDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = allowDismiss,
            dismissOnClickOutside = allowDismiss,
        ),
        title = { Text("Update available (${info.versionName})") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!info.apkSize.isNullOrBlank()) {
                    Text(
                        text = "Download size: ${info.apkSize}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = info.releaseNotes ?: "A newer version of Auradepth is ready to install.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                when (state) {
                    is UpdateDialogUiState.Downloading -> {
                        val label = when {
                            state.isPending -> "Starting download..."
                            state.progressPercent != null -> "Downloading... ${state.progressPercent}%"
                            else -> "Downloading..."
                        }
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        if (state.progressPercent != null) {
                            LinearProgressIndicator(
                                progress = { state.progressPercent / 100f },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                    is UpdateDialogUiState.Paused -> {
                        val prefix = state.progressPercent?.let { "Paused at $it%: " } ?: "Paused: "
                        Text(
                            text = "$prefix${state.reason}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                        if (state.progressPercent != null) {
                            LinearProgressIndicator(
                                progress = { state.progressPercent / 100f },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    is UpdateDialogUiState.Verifying -> {
                        Text(
                            text = "Verifying download integrity (SHA-256)...",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    is UpdateDialogUiState.NeedsInstallPermission -> {
                        Text(
                            text = "Allow \"Install unknown apps\" for Auradepth to install this update.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    is UpdateDialogUiState.ReadyToInstall -> {
                        Text(
                            text = "Download verified. Tap Install update to finish.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    is UpdateDialogUiState.Error -> {
                        Text(
                            text = state.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    is UpdateDialogUiState.Idle -> Unit
                }
            }
        },
        confirmButton = {
            when (state) {
                is UpdateDialogUiState.Idle -> {
                    Button(onClick = ::startUpdateDownload) {
                        Text("Update now")
                    }
                }
                is UpdateDialogUiState.Downloading -> {
                    Button(onClick = {}, enabled = false) {
                        Text(
                            when {
                                state.isPending -> "Starting"
                                state.progressPercent != null -> "${state.progressPercent}%"
                                else -> "Downloading"
                            },
                        )
                    }
                }
                is UpdateDialogUiState.Paused -> {
                    Button(onClick = ::startUpdateDownload) {
                        Text("Restart")
                    }
                }
                is UpdateDialogUiState.Verifying -> {
                    Button(onClick = {}, enabled = false) {
                        Text("Verifying")
                    }
                }
                is UpdateDialogUiState.NeedsInstallPermission -> {
                    Button(
                        onClick = {
                            if (!ApkUpdateInstaller.openUnknownAppsSettings(context)) {
                                uiState = UpdateDialogUiState.Error(
                                    message = "Open Settings > Apps > Auradepth > Install unknown apps.",
                                    allowBrowserFallback = true,
                                )
                            }
                        },
                    ) {
                        Text("Allow installs")
                    }
                }
                is UpdateDialogUiState.ReadyToInstall -> {
                    Button(
                        onClick = {
                            uiState = UpdateDialogUiState.Verifying(state.file, info.apkSha256)
                        },
                    ) {
                        Text("Install update")
                    }
                }
                is UpdateDialogUiState.Error -> {
                    Button(onClick = ::startUpdateDownload) {
                        Text("Try again")
                    }
                }
            }
        },
        dismissButton = when {
            state is UpdateDialogUiState.Paused ||
                (state is UpdateDialogUiState.Error && state.allowBrowserFallback) -> {
                {
                    TextButton(onClick = { openUpdateUrl(context, info.apkUrl) }) {
                        Text("Browser")
                    }
                }
            }
            info.forceUpdate || state is UpdateDialogUiState.Verifying -> null
            else -> {
                {
                    TextButton(onClick = onDismiss) {
                        Text("Later")
                    }
                }
            }
        },
    )
}

private fun openUpdateUrl(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, "No browser available to open the download link", Toast.LENGTH_LONG).show()
    }
}

private fun openWhatsAppCustomRequest(
    context: Context,
    rawPhoneNumber: String,
    message: String,
) {
    val url = CustomRequestHelper.buildWhatsAppUrl(rawPhoneNumber, message)
    if (url == null) {
        copyMessageToClipboard(context, message, "WhatsApp number not set — message copied to clipboard")
        return
    }
    val uri = Uri.parse(url)
    val packages = listOf("com.whatsapp", "com.whatsapp.w4b")
    for (pkg in packages) {
        val intent = Intent(Intent.ACTION_VIEW, uri).apply { setPackage(pkg) }
        if (runCatching { context.startActivity(intent) }.isSuccess) return
    }
    // Fallback 1: open wa.me link in browser.
    if (runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }.isSuccess) return
    // Fallback 2: copy message to clipboard with toast.
    copyMessageToClipboard(context, message, "WhatsApp unavailable — request copied to clipboard")
}

private fun copyMessageToClipboard(
    context: Context,
    message: String,
    toastMessage: String,
) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    clipboard?.setPrimaryClip(ClipData.newPlainText("Auradepth custom request", message))
    Toast.makeText(context, toastMessage, Toast.LENGTH_LONG).show()
}

/** Only stores an override when the values actually differ from what shipped. */
private fun persist(
    store: WallpaperStore,
    packId: String,
    config: WallpaperConfig,
    shipped: WallpaperConfig,
) {
    if (config == shipped) store.clearOverride(packId) else store.saveOverride(packId, config)
}

private fun refreshTuned(store: WallpaperStore, packs: List<WallpaperPack>): Set<String> =
    packs.filter { store.hasOverride(it.id) }.map { it.id }.toSet()

private fun toast(context: Context, message: String) {
    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
}

/**
 * Opens the system preview for this wallpaper. Some launchers don't handle the
 * direct-preview intent, so fall back to the plain live wallpaper list.
 */
private fun openLiveWallpaperPicker(context: Context) {
    val preview = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
        putExtra(
            WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
            ComponentName(context, DepthWallpaperService::class.java),
        )
    }
    try {
        context.startActivity(preview)
        return
    } catch (e: ActivityNotFoundException) {
        // Fall through to the chooser.
    }
    try {
        context.startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, "No live wallpaper picker on this device", Toast.LENGTH_LONG).show()
    }
}

private enum class MainTab {
    WALLPAPERS,
    FEEDBACK,
    PROFILE,
}

private val FeedbackTabIcon: ImageVector by lazy {
    ImageVector.Builder("Feedback", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(20f, 2f)
            horizontalLineTo(4f)
            curveTo(2.9f, 2f, 2f, 2.9f, 2f, 4f)
            verticalLineTo(22f)
            lineTo(6f, 18f)
            horizontalLineTo(20f)
            curveTo(21.1f, 18f, 22f, 17.1f, 22f, 16f)
            verticalLineTo(4f)
            curveTo(22f, 2.9f, 21.1f, 2f, 20f, 2f)
            close()
            moveTo(13f, 14f)
            horizontalLineTo(11f)
            verticalLineTo(12f)
            horizontalLineTo(13f)
            verticalLineTo(14f)
            close()
            moveTo(13f, 10f)
            horizontalLineTo(11f)
            verticalLineTo(6f)
            horizontalLineTo(13f)
            verticalLineTo(10f)
            close()
        }
    }.build()
}

private val WallpapersTabIcon: ImageVector by lazy {
    ImageVector.Builder("Wallpapers", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(3f, 3f)
            horizontalLineTo(11f)
            verticalLineTo(11f)
            horizontalLineTo(3f)
            close()
            moveTo(13f, 3f)
            horizontalLineTo(21f)
            verticalLineTo(11f)
            horizontalLineTo(13f)
            close()
            moveTo(3f, 13f)
            horizontalLineTo(11f)
            verticalLineTo(21f)
            horizontalLineTo(3f)
            close()
            moveTo(13f, 13f)
            horizontalLineTo(21f)
            verticalLineTo(21f)
            horizontalLineTo(13f)
            close()
        }
    }.build()
}

private val ProfileTabIcon: ImageVector by lazy {
    ImageVector.Builder("Profile", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(12f, 12f)
            curveTo(14.21f, 12f, 16f, 10.21f, 16f, 8f)
            reflectiveCurveTo(14.21f, 4f, 12f, 4f)
            reflectiveCurveTo(8f, 5.79f, 8f, 8f)
            reflectiveCurveTo(9.79f, 12f, 12f, 12f)
            close()
            moveTo(12f, 14f)
            curveTo(9.33f, 14f, 4f, 15.34f, 4f, 18f)
            verticalLineTo(20f)
            horizontalLineTo(20f)
            verticalLineTo(18f)
            curveTo(20f, 15.34f, 14.67f, 14f, 12f, 14f)
            close()
        }
    }.build()
}
