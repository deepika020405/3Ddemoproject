package com.example.a3ddemoproject.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.a3ddemoproject.community.FeedbackSubmission
import com.example.a3ddemoproject.community.FeedbackValidator
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedbackSheet(
    isSignedIn: Boolean,
    wallpaperId: String?,
    wallpaperTitle: String?,
    lastSentAtMs: Long,
    onDismiss: () -> Unit,
    onSubmit: (submission: FeedbackSubmission, onDone: (error: String?) -> Unit) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var rating by remember(wallpaperId) { mutableStateOf<Int?>(null) }
    var message by remember(wallpaperId) { mutableStateOf("") }
    var isSending by remember { mutableStateOf(false) }
    var submitted by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var cooldownSeconds by remember(lastSentAtMs) {
        mutableIntStateOf(
            FeedbackValidator.cooldownSecondsLeft(lastSentAtMs, System.currentTimeMillis())
        )
    }

    LaunchedEffect(lastSentAtMs, cooldownSeconds > 0) {
        while (cooldownSeconds > 0) {
            delay(1_000L)
            cooldownSeconds = FeedbackValidator.cooldownSecondsLeft(
                lastSentAtMs = lastSentAtMs,
                nowMs = System.currentTimeMillis(),
            )
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!isSending) onDismiss() },
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Send feedback",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )

            if (!isSignedIn) {
                Text(
                    text = "Sign in to continue.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Close")
                }
                return@Column
            }

            if (submitted) {
                Text(
                    text = "Thanks! Your feedback was received.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium,
                )
                Button(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                ) {
                    Text("Done")
                }
                return@Column
            }

            if (!wallpaperTitle.isNullOrBlank()) {
                Text(
                    text = "About: $wallpaperTitle",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            } else {
                Text(
                    text = "Rate your experience or share an idea or bug report.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // Optional 1-5 star rating (tap selected star again to clear)
            val currentRating = rating
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                for (star in 1..5) {
                    val filled = currentRating != null && star <= currentRating
                    IconButton(
                        enabled = !isSending,
                        onClick = {
                            rating = if (currentRating == star) null else star
                            errorText = null
                        },
                    ) {
                        Icon(
                            imageVector = if (filled) StarFilledIcon else StarOutlineIcon,
                            contentDescription = "$star star${if (star > 1) "s" else ""}",
                            tint = if (filled) {
                                Color(0xFFFFC107)
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(30.dp),
                        )
                    }
                }
                if (currentRating != null) {
                    Text(
                        text = "$currentRating / 5",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            OutlinedTextField(
                value = message,
                onValueChange = {
                    if (it.length <= FeedbackValidator.MAX_MESSAGE_LENGTH) {
                        message = it
                        errorText = null
                    }
                },
                label = { Text("Message (optional)") },
                placeholder = { Text("Tell us what you think or what went wrong...") },
                minLines = 3,
                maxLines = 6,
                enabled = !isSending,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (cooldownSeconds > 0) {
                        "Please wait ${cooldownSeconds}s before sending again."
                    } else {
                        "Rating or message required"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (cooldownSeconds > 0) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                Text(
                    text = "${message.length} / ${FeedbackValidator.MAX_MESSAGE_LENGTH}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (!errorText.isNullOrBlank()) {
                Text(
                    text = errorText.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            val canSend = !isSending &&
                cooldownSeconds == 0 &&
                FeedbackValidator.canSubmit(rating, message)

            Button(
                enabled = canSend,
                onClick = {
                    val submission = FeedbackSubmission(
                        wallpaperId = wallpaperId,
                        rating = rating,
                        message = message.trim().ifEmpty { null },
                    )
                    isSending = true
                    errorText = null
                    onSubmit(submission) { err ->
                        isSending = false
                        if (err == null) {
                            submitted = true
                        } else {
                            errorText = err
                        }
                    }
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                if (isSending) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    Text("Submit")
                }
            }

            TextButton(
                onClick = onDismiss,
                enabled = !isSending,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                Text("Cancel")
            }
        }
    }
}

internal val StarFilledIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "StarFilled",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(12f, 17.27f)
            lineTo(18.18f, 21f)
            lineToRelative(-1.64f, -7.03f)
            lineTo(22f, 9.24f)
            lineToRelative(-7.19f, -0.61f)
            lineTo(12f, 2f)
            lineTo(9.19f, 8.63f)
            lineTo(2f, 9.24f)
            lineToRelative(5.46f, 4.73f)
            lineTo(5.82f, 21f)
            close()
        }
    }.build()
}

internal val StarOutlineIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "StarOutline",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(22f, 9.24f)
            lineToRelative(-7.19f, -0.62f)
            lineTo(12f, 2f)
            lineTo(9.19f, 8.63f)
            lineTo(2f, 9.24f)
            lineToRelative(5.46f, 4.73f)
            lineTo(5.82f, 21f)
            lineTo(12f, 17.27f)
            lineTo(18.18f, 21f)
            lineToRelative(-1.63f, -7.03f)
            lineTo(22f, 9.24f)
            close()
            moveTo(12f, 15.4f)
            lineToRelative(-3.76f, 2.27f)
            lineToRelative(1f, -4.28f)
            lineToRelative(-3.32f, -2.88f)
            lineToRelative(4.38f, -0.38f)
            lineTo(12f, 6.1f)
            lineToRelative(1.71f, 4.04f)
            lineToRelative(4.38f, 0.38f)
            lineToRelative(-3.32f, 2.88f)
            lineToRelative(1f, 4.28f)
            lineTo(12f, 15.4f)
            close()
        }
    }.build()
}
