package com.example.a3ddemoproject.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.a3ddemoproject.community.Reaction
import com.example.a3ddemoproject.ui.theme.AuraCyan
import com.example.a3ddemoproject.ui.theme.OnScrim
import com.example.a3ddemoproject.wallpaper.DepthPreviewView
import com.example.a3ddemoproject.wallpaper.WallpaperConfig
import com.example.a3ddemoproject.wallpaper.WallpaperPack

/**
 * Full-screen live preview of one pack, with the same sliders as the web preview.
 * The values are applied to the running shader as you drag them.
 */
@Composable
fun PreviewScreen(
    pack: WallpaperPack,
    initialConfig: WallpaperConfig,
    shippedConfig: WallpaperConfig,
    isLive: Boolean,
    isTuned: Boolean,
    onBack: () -> Unit,
    onApply: (WallpaperConfig) -> Unit,
    onRemoveWallpaper: () -> Unit,
    onSaveTuning: (WallpaperConfig) -> Unit,
    onReset: () -> Unit,
    reaction: Reaction,
    likeCount: Long,
    onToggleReaction: (Reaction) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Saved as JSON so in-progress tuning survives rotation. Reuses the same round-trip
    // WallpaperStore uses for overrides; `shippedConfig` is the base for any missing key.
    val configSaver = remember(shippedConfig) {
        Saver<WallpaperConfig, String>(
            save = { it.toJson().toString() },
            restore = { WallpaperConfig.parse(it, shippedConfig) },
        )
    }
    var config by rememberSaveable(pack.id, stateSaver = configSaver) {
        mutableStateOf(initialConfig)
    }
    var showControls by rememberSaveable { mutableStateOf(false) }

    Box(modifier = modifier.fillMaxSize()) {
        // Recreated only when the pack changes, so dragging a slider doesn't restart the view.
        key(pack.id) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context ->
                    DepthPreviewView(context).apply {
                        setPack(pack.id)
                        setConfig(config)
                    }
                },
                update = { view -> view.setConfig(config) },
            )
        }

        TopBar(
            title = pack.title,
            subtitle = buildList {
                add("${pack.width}x${pack.height}")
                if (isLive) add("live")
                if (isTuned) add("tuned")
            }.joinToString(" · "),
            controlsShown = showControls,
            onBack = onBack,
            onToggleControls = { showControls = !showControls },
            modifier = Modifier.align(Alignment.TopStart),
        )

        if (showControls) {
            TuningPanel(
                config = config,
                isLive = isLive,
                onConfigChange = { config = it },
                onApply = { onApply(config) },
                onRemoveWallpaper = onRemoveWallpaper,
                onSaveTuning = { onSaveTuning(config) },
                onReset = {
                    config = shippedConfig
                    onReset()
                },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        } else {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f),
                    contentColor = OnScrim,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val liked = reaction == Reaction.LIKE
                        val disliked = reaction == Reaction.DISLIKE
                        TextButton(
                            onClick = { onToggleReaction(Reaction.LIKE) },
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = if (liked) AuraCyan else OnScrim,
                            ),
                        ) {
                            Icon(
                                imageVector = if (liked) ThumbUpFilledIcon else ThumbUpOutlineIcon,
                                contentDescription = "Like wallpaper",
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(text = likeCount.toString())
                        }
                        TextButton(
                            onClick = { onToggleReaction(Reaction.DISLIKE) },
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = if (disliked) MaterialTheme.colorScheme.error else OnScrim,
                            ),
                        ) {
                            Icon(
                                imageVector = if (disliked) ThumbDownFilledIcon else ThumbDownOutlineIcon,
                                contentDescription = "Dislike wallpaper",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(onClick = { onApply(config) }) {
                        Text(text = if (isLive) "Re-apply wallpaper" else "Set as wallpaper")
                    }
                    if (isLive) {
                        OutlinedButton(
                            onClick = onRemoveWallpaper,
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f),
                                contentColor = OnScrim,
                            ),
                        ) {
                            Text("Remove")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TopBar(
    title: String,
    subtitle: String,
    controlsShown: Boolean,
    onBack: () -> Unit,
    onToggleControls: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.5f),
        contentColor = OnScrim,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Buttons take their content colour from ButtonDefaults, not from the Surface,
            // so they need OnScrim too — `primary` is washed out over a scrimmed photo.
            val onScrimButton = ButtonDefaults.textButtonColors(contentColor = OnScrim)
            BackButton(onClick = onBack, tint = OnScrim)
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleMedium)
                Text(text = subtitle, style = MaterialTheme.typography.labelSmall)
            }
            TextButton(onClick = onToggleControls, colors = onScrimButton) {
                Text(if (controlsShown) "Hide" else "Tune")
            }
        }
    }
}

@Composable
private fun TuningPanel(
    config: WallpaperConfig,
    isLive: Boolean,
    onConfigChange: (WallpaperConfig) -> Unit,
    onApply: () -> Unit,
    onRemoveWallpaper: () -> Unit,
    onSaveTuning: () -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
        // Must be explicit: `copy(alpha = ...)` stops the colour matching a scheme role, so
        // Surface's default `contentColorFor` lookup misses and falls back to black text.
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight(0.55f)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (!config.edgeSafe) {
                Text(
                    text = "Edges will stretch at full tilt — raise zoom to " +
                        "${"%.3f".format(config.minZoom)} or lower movement.",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }

            Text("Motion", style = MaterialTheme.typography.titleSmall)
            TunedSlider("movement", config.movement, 0f, 0.2f) {
                onConfigChange(config.copy(movement = it))
            }
            TunedSlider("zoom", config.zoom, 1f, 1.3f) {
                onConfigChange(config.copy(zoom = it))
            }
            TunedSlider("smoothing", config.smoothing, 0.01f, 1f) {
                onConfigChange(config.copy(smoothing = it))
            }
            TunedSlider("spring", config.spring, 0f, 1f) {
                onConfigChange(config.copy(spring = it))
            }
            TunedSlider("vertical", config.vertical, 0f, 1f) {
                onConfigChange(config.copy(vertical = it))
            }
            TunedSlider("sensitivity", config.sensitivity, 0.5f, 3f) {
                onConfigChange(config.copy(sensitivity = it))
            }
            TunedSlider("focusDepth", config.focusDepth, 0f, 1f) {
                onConfigChange(config.copy(focusDepth = it))
            }
            TunedSlider("unlockZoom", config.unlockZoom, 0f, 0.5f) {
                onConfigChange(config.copy(unlockZoom = it))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "autoSway",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = config.autoSway,
                    onCheckedChange = { onConfigChange(config.copy(autoSway = it)) },
                )
            }

            Spacer(Modifier.height(8.dp))
            Text("Effects", style = MaterialTheme.typography.titleSmall)
            TunedSlider("dof", config.dof, 0f, 1f) {
                onConfigChange(config.copy(dof = it))
            }
            TunedSlider("sheen", config.sheen, 0f, 1f) {
                onConfigChange(config.copy(sheen = it))
            }
            TunedSlider("light", config.light, 0f, 1f) {
                onConfigChange(config.copy(light = it))
            }
            TunedSlider("flare", config.flare, 0f, 1f) {
                onConfigChange(config.copy(flare = it))
            }
            TunedSlider("glow", config.glow, 0f, 1f) {
                onConfigChange(config.copy(glow = it))
            }
            TunedSlider("fog", config.fog, 0f, 1f) {
                onConfigChange(config.copy(fog = it))
            }
            TunedSlider("rain", config.rain, 0f, 1f) {
                onConfigChange(config.copy(rain = it))
            }
            TunedSlider("surf", config.surf, 0f, 1f) {
                onConfigChange(config.copy(surf = it))
            }
            TunedSlider("sparkle", config.sparkle, 0f, 1f) {
                onConfigChange(config.copy(sparkle = it))
            }
            TunedSlider("leaves", config.leaves, 0f, 1f) {
                onConfigChange(config.copy(leaves = it))
            }
            TunedSlider("fireflies", config.fireflies, 0f, 1f) {
                onConfigChange(config.copy(fireflies = it))
            }
            TunedSlider("stars", config.stars, 0f, 1f) {
                onConfigChange(config.copy(stars = it))
            }
            TunedSlider("ripple", config.ripple, 0f, 1f) {
                onConfigChange(config.copy(ripple = it))
            }
            TunedSlider("dust", config.dust, 0f, 1f) {
                onConfigChange(config.copy(dust = it))
            }
            TunedSlider("drift", config.drift, 0f, 1f) {
                onConfigChange(config.copy(drift = it))
            }
            TunedSlider("spin", config.spin, 0f, 1f) {
                onConfigChange(config.copy(spin = it))
            }
            TunedSlider("spinAngle", config.spinAngle, -90f, 90f) {
                onConfigChange(config.copy(spinAngle = it))
            }
            TunedSlider("fall", config.fall, 0f, 1f) {
                onConfigChange(config.copy(fall = it))
            }
            TunedSlider("flicker", config.flicker, 0f, 1f) {
                onConfigChange(config.copy(flicker = it))
            }
            TunedSlider("traffic", config.traffic, 0f, 1f) {
                onConfigChange(config.copy(traffic = it))
            }
            TunedSlider("glass", config.glass, 0f, 1f) {
                onConfigChange(config.copy(glass = it))
            }
            TunedSlider("wind", config.wind, 0f, 1f) {
                onConfigChange(config.copy(wind = it))
            }
            TunedSlider("petals", config.petals, 0f, 1f) {
                onConfigChange(config.copy(petals = it))
            }
            TunedSlider("snow", config.snow, 0f, 1f) {
                onConfigChange(config.copy(snow = it))
            }
            TunedSlider("snowFront", config.snowFront, 0f, 1f) {
                onConfigChange(config.copy(snowFront = it))
            }
            TunedSlider("frost", config.frost, 0f, 1f) {
                onConfigChange(config.copy(frost = it))
            }
            TunedSlider("fireworks", config.fireworks, 0f, 1f) {
                onConfigChange(config.copy(fireworks = it))
            }
            TunedSlider("midnight", config.midnight, 0f, 1f) {
                onConfigChange(config.copy(midnight = it))
            }
            TunedSlider("clock", config.clock, 0f, 1f) {
                onConfigChange(config.copy(clock = it))
            }

            if (config.hasAnimatedEffect) {
                Text(
                    text = "An animated effect is on, so every frame is drawn. Only sheen, light, " +
                        "flare and dof stay still at rest for the least battery use.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(12.dp))
            Button(onClick = onApply, modifier = Modifier.fillMaxWidth()) {
                Text(if (isLive) "Re-apply wallpaper" else "Set as wallpaper")
            }
            if (isLive) {
                OutlinedButton(onClick = onRemoveWallpaper, modifier = Modifier.fillMaxWidth()) {
                    Text("Remove wallpaper")
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(onClick = onSaveTuning, modifier = Modifier.weight(1f)) {
                    Text("Save tuning")
                }
                OutlinedButton(onClick = onReset, modifier = Modifier.weight(1f)) {
                    Text("Reset")
                }
            }
        }
    }
}

@Composable
private fun TunedSlider(
    label: String,
    value: Float,
    min: Float,
    max: Float,
    onChange: (Float) -> Unit,
) {
    Column {
        Row {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "%.3f".format(value),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Slider(
            value = value.coerceIn(min, max),
            onValueChange = onChange,
            valueRange = min..max,
        )
    }
}
