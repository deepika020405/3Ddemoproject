package com.example.a3ddemoproject.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.a3ddemoproject.community.CustomRequestHelper
import com.example.a3ddemoproject.community.CustomWallpaperRequest

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomRequestSheet(
    isSignedIn: Boolean,
    onDismiss: () -> Unit,
    onSendRequest: (CustomWallpaperRequest) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var idea by remember { mutableStateOf("") }
    var style by remember { mutableStateOf(CustomRequestHelper.STYLES.first()) }
    var styleExpanded by remember { mutableStateOf(false) }
    var referenceNotes by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Request a custom wallpaper",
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

            Text(
                text = "Opens WhatsApp with your request prefilled. Your email and phone number are not added automatically.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            OutlinedTextField(
                value = idea,
                onValueChange = {
                    if (it.length <= CustomRequestHelper.MAX_IDEA_LENGTH) {
                        idea = it
                        errorText = null
                    }
                },
                label = { Text("Idea / theme *") },
                placeholder = { Text("e.g. Rainy Tokyo rooftop at midnight") },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier.fillMaxWidth(),
            )

            ExposedDropdownMenuBox(
                expanded = styleExpanded,
                onExpandedChange = { styleExpanded = it },
                modifier = Modifier.fillMaxWidth(),
            ) {
                OutlinedTextField(
                    value = style,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Style") },
                    trailingIcon = {
                        ExposedDropdownMenuDefaults.TrailingIcon(expanded = styleExpanded)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
                )
                ExposedDropdownMenu(
                    expanded = styleExpanded,
                    onDismissRequest = { styleExpanded = false },
                ) {
                    CustomRequestHelper.STYLES.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(option) },
                            onClick = {
                                style = option
                                styleExpanded = false
                            },
                        )
                    }
                }
            }

            OutlinedTextField(
                value = referenceNotes,
                onValueChange = {
                    if (it.length <= CustomRequestHelper.MAX_NOTES_LENGTH) {
                        referenceNotes = it
                        errorText = null
                    }
                },
                label = { Text("Reference notes (optional)") },
                placeholder = { Text("Colors, mood, objects to highlight...") },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = name,
                onValueChange = {
                    if (it.length <= CustomRequestHelper.MAX_NAME_LENGTH) {
                        name = it
                        errorText = null
                    }
                },
                label = { Text("Your name (optional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            if (!errorText.isNullOrBlank()) {
                Text(
                    text = errorText.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            Button(
                enabled = idea.trim().isNotEmpty(),
                onClick = {
                    val request = CustomWallpaperRequest(
                        idea = idea,
                        style = style,
                        referenceNotes = referenceNotes,
                        name = name,
                    )
                    val validationError = CustomRequestHelper.validate(request)
                    if (validationError != null) {
                        errorText = validationError
                    } else {
                        onSendRequest(request)
                    }
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                Text("Continue on WhatsApp")
            }

            TextButton(
                onClick = onDismiss,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                Text("Cancel")
            }
        }
    }
}
