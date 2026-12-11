package com.example.a3ddemoproject

import android.app.WallpaperManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.a3ddemoproject.ui.GalleryScreen
import com.example.a3ddemoproject.ui.PreviewScreen
import com.example.a3ddemoproject.ui.theme._3DdemoprojectTheme
import com.example.a3ddemoproject.wallpaper.DepthWallpaperService
import com.example.a3ddemoproject.wallpaper.WallpaperConfig
import com.example.a3ddemoproject.wallpaper.WallpaperPack
import com.example.a3ddemoproject.wallpaper.WallpaperPacks
import com.example.a3ddemoproject.wallpaper.WallpaperStore

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val store = WallpaperStore(this)
        setContent {
            _3DdemoprojectTheme {
                DepthWallpaperApp(store)
            }
        }
    }
}

@Composable
private fun DepthWallpaperApp(store: WallpaperStore) {
    val context = LocalContext.current
    val packs = remember { WallpaperPacks.all(context.assets) }
    val categories = remember(packs) { WallpaperPacks.groupedByCategory(packs) }

    var selectedPackId by remember { mutableStateOf(store.selectedPackId) }
    var tunedPackIds by remember {
        mutableStateOf(packs.filter { store.hasOverride(it.id) }.map { it.id }.toSet())
    }
    // Saveable, so rotating the phone doesn't throw you back to the folder list.
    var openCategoryId by rememberSaveable { mutableStateOf<String?>(null) }
    var openPackId by rememberSaveable { mutableStateOf<String?>(null) }

    if (packs.isEmpty()) {
        Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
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
        }
        return

    }

    val pack = packs.firstOrNull { it.id == openPackId }
    if (pack == null) {
        val openCategory = categories.firstOrNull { it.id == openCategoryId }
        if (openCategory != null) {
            BackHandler { openCategoryId = null }
        }
        Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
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
        return
    }

    BackHandler { openPackId = null }

    val initialConfig = remember(pack.id, tunedPackIds) { store.configFor(pack.id) }
    val shippedConfig = remember(pack.id) { store.shippedConfigFor(pack.id) }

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
