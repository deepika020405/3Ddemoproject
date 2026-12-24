package com.example.a3ddemoproject.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.a3ddemoproject.community.FeedbackSubmission
import com.example.a3ddemoproject.community.FeedbackValidator
import kotlinx.coroutines.delay

/**
 * Dedicated Feedback tab in the bottom navigation bar.
 * Hosts the inline app feedback form and the custom wallpaper request shortcut.
 */
@Composable
fun FeedbackScreen(
    isSignedIn: Boolean,
    lastSentAtMs: Long,
    onSubmit: (submission: FeedbackSubmission, onDone: (error: String?) -> Unit) -> Unit,
    onOpenCustomRequest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var rating by remember { mutableStateOf<Int?>(null) }
    var message by remember { mutableStateOf("") }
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

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "Feedback",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Help us improve Auradepth or request a new 3D wallpaper.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Send feedback",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )

                if (!isSignedIn) {
                    Text(
                        text = "Sign in to continue.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else if (submitted) {
                    Text(
                        text = "Thanks! Your feedback was received.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = if (cooldownSeconds > 0) {
                            "You can send another message in ${cooldownSeconds}s."
                        } else {
                            "Want to share something else?"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = {
                            submitted = false
                            rating = null
                            message = ""
                            errorText = null
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp),
                    ) {
                        Text("Send another")
                    }
                } else {
                    Text(
                        text = "Rate your experience or share an idea or bug report.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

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

                    val canSend = !isSending &&
                        cooldownSeconds == 0 &&
                        FeedbackValidator.canSubmit(rating, message)

                    Button(
                        enabled = canSend,
                        onClick = {
                            val submission = FeedbackSubmission(
                                wallpaperId = null,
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
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Request a custom wallpaper",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Have a theme or scene in mind? Send it straight to us on WhatsApp.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(
                    onClick = onOpenCustomRequest,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp),
                ) {
                    Text("Request on WhatsApp")
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}
