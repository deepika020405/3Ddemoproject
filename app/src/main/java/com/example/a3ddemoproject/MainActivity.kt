package com.example.a3ddemoproject

import android.Manifest
import android.app.WallpaperManager
import android.content.ActivityNotFoundException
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
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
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
import com.example.a3ddemoproject.auth.AuthResult
import com.example.a3ddemoproject.auth.AuthStore
import com.example.a3ddemoproject.auth.SupabaseAuthClient
import com.example.a3ddemoproject.ui.AuthScreen
import com.example.a3ddemoproject.ui.GalleryScreen
import com.example.a3ddemoproject.ui.PreviewScreen
import com.example.a3ddemoproject.ui.ProfileScreen
import com.example.a3ddemoproject.ui.theme._3DdemoprojectTheme
import com.example.a3ddemoproject.update.AppUpdateChecker
import com.example.a3ddemoproject.update.AppUpdateInfo
import com.example.a3ddemoproject.update.UpdateCheckWorker
import com.example.a3ddemoproject.wallpaper.DepthWallpaperService
import com.example.a3ddemoproject.wallpaper.PackSyncManager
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Block screenshots, screen recording, and recents thumbnail previews.
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE,
        )
        enableEdgeToEdge()
        captureOAuthCallback(intent)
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
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureOAuthCallback(intent)
    }

    private fun captureOAuthCallback(intent: Intent?) {
        val data = intent?.data ?: return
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

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            UpdateCheckWorker.shouldRequestNotificationPermission(context)
        ) {
            UpdateCheckWorker.markNotificationPermissionRequested(context)
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    LaunchedEffect(Unit) {
        launch {
            val syncResult = PackSyncManager.sync(context)
            if (syncResult.changed) {
                val refreshed = withContext(Dispatchers.IO) {
                    WallpaperPacks.invalidateCache()
                    WallpaperPacks.all(context)
                }
                packs = refreshed
            }
        }
        launch {
            val info = AppUpdateChecker.check()
            if (info != null && (info.forceUpdate || info.versionCode != dismissedUpdateCode)) {
                pendingUpdate = info
            }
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
                onUpdateNow = {
                    openUpdateUrl(context, info.apkUrl)
                    if (!info.forceUpdate) {
                        dismissedUpdateCode = info.versionCode
                        pendingUpdate = null
                    }
                },
                onDismiss = {
                    if (!info.forceUpdate) {
                        dismissedUpdateCode = info.versionCode
                        pendingUpdate = null
                    }
                },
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

    var selectedPackId by remember { mutableStateOf(store.selectedPackId) }
    var tunedPackIds by remember(packs) {
        mutableStateOf(packs.filter { store.hasOverride(it.id) }.map { it.id }.toSet())
    }
    // Saveable, so rotating the phone doesn't throw you back to the folder list.
    var openCategoryId by rememberSaveable { mutableStateOf<String?>(null) }
    var openPackId by rememberSaveable { mutableStateOf<String?>(null) }
    var activeTabName by rememberSaveable { mutableStateOf(MainTab.WALLPAPERS.name) }
    val activeTab = MainTab.valueOf(activeTabName)

    fun handleSignOut() {
        val toSignOut = currentSession
        activeTabName = MainTab.WALLPAPERS.name
        authStore.clearSession()
        session = null
        scope.launch(Dispatchers.IO) {
            WallpaperClearHelper.clearIfAuradepth(context)
            authClient.signOut(toSignOut)
        }
    }

    val pack = packs.firstOrNull { it.id == openPackId }
    if (pack == null) {
        if (activeTab == MainTab.PROFILE) {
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
                GalleryScreen(
                    categories = categories,
                    openCategory = openCategory,
                    selectedPackId = selectedPackId,
                    tunedPackIds = tunedPackIds,
                    onOpenCategory = { openCategoryId = it.id },
                    onCloseCategory = { openCategoryId = null },
                    onOpenPack = { openPackId = it.id },
                    modifier = Modifier.padding(innerPadding),
                )
            }
        }
        updateDialog()
        return
    }

    BackHandler { openPackId = null }

    val initialConfig = remember(pack.id, tunedPackIds, pack.updatedAt) { store.configFor(pack.id) }
    val shippedConfig = remember(pack.id, pack.updatedAt) { store.shippedConfigFor(pack.id) }

    PreviewScreen(
        pack = pack,
        initialConfig = initialConfig,
        shippedConfig = shippedConfig,
        isLive = pack.id == selectedPackId,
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
    )
    updateDialog()
}

@Composable
private fun AppUpdateDialog(
    info: AppUpdateInfo,
    onUpdateNow: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = !info.forceUpdate,
            dismissOnClickOutside = !info.forceUpdate,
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
            }
        },
        confirmButton = {
            Button(onClick = onUpdateNow) {
                Text("Update now")
            }
        },
        dismissButton = if (info.forceUpdate) {
            null
        } else {
            {
                TextButton(onClick = onDismiss) {
                    Text("Later")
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
    PROFILE,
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
