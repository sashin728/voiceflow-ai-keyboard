package com.voiceflow.keyboard.ui.screens

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.voiceflow.keyboard.ui.theme.VfAccentCyan
import com.voiceflow.keyboard.ui.theme.VfBorder
import com.voiceflow.keyboard.ui.theme.VfPrimary
import com.voiceflow.keyboard.ui.theme.VfPrimaryDim
import com.voiceflow.keyboard.ui.theme.VfSuccess
import com.voiceflow.keyboard.ui.theme.VfSurface
import com.voiceflow.keyboard.ui.theme.VfSurfaceElevated
import com.voiceflow.keyboard.ui.theme.VfTextSecondary
import com.voiceflow.keyboard.ui.theme.VfWarning

data class SetupStatus(
    val micGranted: Boolean,
    val notificationGranted: Boolean,
    val imeEnabled: Boolean,
    val imeSelected: Boolean,
    val apiKeyConfigured: Boolean
) {
    val completedCount: Int
        get() = listOf(micGranted, notificationGranted, imeEnabled, imeSelected).count { it }
}

@Composable
fun SetupScreen(
    status: SetupStatus,
    onRequestMic: () -> Unit,
    onRequestNotifications: () -> Unit,
    onOpenKeyboardSettings: () -> Unit,
    onOpenInputMethodPicker: () -> Unit,
    onGoToSettings: () -> Unit
) {
    var testText by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Hero progress header
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = VfSurface,
            border = BorderStroke(1.dp, VfBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .background(
                        Brush.linearGradient(
                            colors = listOf(VfPrimaryDim.copy(alpha = 0.65f), VfSurface)
                        )
                    )
                    .padding(18.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "VoiceFlow AI Keyboard",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Hands-free 60+ min voice dictation in Hinglish, English, Marathi, Hindi & any language.",
                            style = MaterialTheme.typography.bodySmall,
                            color = VfTextSecondary
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(listOf(VfPrimary, VfAccentCyan))
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "${status.completedCount}/4",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
                LinearProgressIndicator(
                    progress = { status.completedCount / 4f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(6.dp)),
                    color = if (status.completedCount == 4) VfSuccess else VfAccentCyan,
                    trackColor = VfSurfaceElevated
                )
            }
        }

        // API key warning banner if not configured
        if (!status.apiKeyConfigured) {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF281F10)),
                border = BorderStroke(1.dp, VfWarning.copy(alpha = 0.55f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Key,
                        contentDescription = null,
                        tint = VfWarning,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Gemini API Key Needed",
                            style = MaterialTheme.typography.labelLarge,
                            color = Color(0xFFFDE68A),
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Add your key in Settings to start converting voice notes.",
                            style = MaterialTheme.typography.bodySmall,
                            color = VfTextSecondary
                        )
                    }
                    OutlinedButton(
                        onClick = onGoToSettings,
                        border = BorderStroke(1.dp, VfWarning.copy(alpha = 0.6f))
                    ) {
                        Text("Settings", color = Color(0xFFFDE68A))
                    }
                }
            }
        }

        SetupStepCard(
            stepNumber = "1",
            title = "Grant Microphone Permission",
            subtitle = "Required for hands-free voice capture inside the foreground service.",
            icon = Icons.Rounded.Mic,
            isDone = status.micGranted,
            buttonLabel = if (status.micGranted) "Granted" else "Grant Mic",
            onClick = onRequestMic
        )

        SetupStepCard(
            stepNumber = "2",
            title = "Grant Notification Permission",
            subtitle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                "Shows the live recording timer, Stop button, and clipboard-ready alerts."
            } else {
                "Automatically allowed on Android 12 and below."
            },
            icon = Icons.Rounded.Notifications,
            isDone = status.notificationGranted,
            buttonLabel = if (status.notificationGranted) "Granted" else "Allow Alerts",
            onClick = onRequestNotifications
        )

        SetupStepCard(
            stepNumber = "3",
            title = "Enable Keyboard in System Settings",
            subtitle = "Turn on \"VoiceFlow AI Keyboard\" under On-screen keyboards.",
            icon = Icons.Rounded.Settings,
            isDone = status.imeEnabled,
            buttonLabel = if (status.imeEnabled) "Enabled" else "Open Settings",
            onClick = onOpenKeyboardSettings
        )

        SetupStepCard(
            stepNumber = "4",
            title = "Select VoiceFlow Keyboard",
            subtitle = "Switch your active input method to VoiceFlow AI Keyboard.",
            icon = Icons.Rounded.SwapHoriz,
            isDone = status.imeSelected,
            buttonLabel = if (status.imeSelected) "Selected" else "Select Now",
            onClick = onOpenInputMethodPicker
        )

        // Interactive scratchpad for testing right inside Onboarding
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = VfSurface,
            border = BorderStroke(1.dp, VfBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Keyboard,
                        contentDescription = null,
                        tint = VfAccentCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Try VoiceFlow Keyboard",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Tap the field below, tap the mic once, speak naturally in Hindi/Marathi/English, then tap Stop.",
                    style = MaterialTheme.typography.bodySmall,
                    color = VfTextSecondary
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = testText,
                    onValueChange = { testText = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(104.dp),
                    placeholder = { Text("Your voice transcription will appear here…") },
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = VfPrimary,
                        unfocusedBorderColor = VfBorder,
                        focusedContainerColor = VfSurfaceElevated,
                        unfocusedContainerColor = VfSurfaceElevated
                    )
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun SetupStepCard(
    stepNumber: String,
    title: String,
    subtitle: String,
    icon: ImageVector,
    isDone: Boolean,
    buttonLabel: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = VfSurface,
        border = BorderStroke(
            1.dp,
            if (isDone) VfSuccess.copy(alpha = 0.45f) else VfBorder
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (isDone) VfSuccess.copy(alpha = 0.16f) else VfSurfaceElevated
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isDone) Icons.Rounded.CheckCircle else icon,
                    contentDescription = null,
                    tint = if (isDone) VfSuccess else VfAccentCyan,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "$stepNumber. $title",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = VfTextSecondary
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            if (isDone) {
                OutlinedButton(
                    onClick = onClick,
                    border = BorderStroke(1.dp, VfSuccess.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        text = buttonLabel,
                        color = VfSuccess,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            } else {
                Button(
                    onClick = onClick,
                    colors = ButtonDefaults.buttonColors(containerColor = VfPrimary),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        text = buttonLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White
                    )
                }
            }
        }
    }
}
