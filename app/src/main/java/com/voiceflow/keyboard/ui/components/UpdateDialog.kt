package com.voiceflow.keyboard.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.voiceflow.keyboard.BuildConfig
import com.voiceflow.keyboard.ui.theme.VfAccentCyan
import com.voiceflow.keyboard.ui.theme.VfBorder
import com.voiceflow.keyboard.ui.theme.VfPrimary
import com.voiceflow.keyboard.ui.theme.VfRecordingRed
import com.voiceflow.keyboard.ui.theme.VfSuccess
import com.voiceflow.keyboard.ui.theme.VfSurface
import com.voiceflow.keyboard.ui.theme.VfSurfaceElevated
import com.voiceflow.keyboard.ui.theme.VfTextPrimary
import com.voiceflow.keyboard.ui.theme.VfTextSecondary
import com.voiceflow.keyboard.updater.AppUpdateInfo
import com.voiceflow.keyboard.util.FormatUtils

sealed class UpdateDownloadState {
    data object Idle : UpdateDownloadState()
    data class Downloading(val downloadedBytes: Long, val totalBytes: Long) : UpdateDownloadState()
    data object ReadyToInstall : UpdateDownloadState()
    data object NeedsInstallPermission : UpdateDownloadState()
    data class Failed(val message: String) : UpdateDownloadState()
}

@Composable
fun UpdateDialog(
    info: AppUpdateInfo,
    downloadState: UpdateDownloadState,
    onUpdateNow: () -> Unit,
    onOpenInstallSettings: () -> Unit,
    onInstallDownloaded: () -> Unit,
    onDismiss: () -> Unit
) {
    val isDownloading = downloadState is UpdateDownloadState.Downloading

    AlertDialog(
        onDismissRequest = { if (!isDownloading) onDismiss() },
        containerColor = VfSurface,
        shape = RoundedCornerShape(22.dp),
        title = {
            Text(
                text = "Update Available — v${info.versionName}",
                fontWeight = FontWeight.SemiBold,
                color = VfTextPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = VfSurfaceElevated,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(
                                text = "Current",
                                style = MaterialTheme.typography.labelSmall,
                                color = VfTextSecondary
                            )
                            Text(
                                text = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = VfTextPrimary
                            )
                        }
                        Column {
                            Text(
                                text = "New",
                                style = MaterialTheme.typography.labelSmall,
                                color = VfAccentCyan
                            )
                            Text(
                                text = "v${info.versionName} (${info.versionCode})",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = VfAccentCyan
                            )
                        }
                    }
                }

                Text(
                    text = "What's new",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    color = VfTextPrimary
                )
                Text(
                    text = info.changelog,
                    style = MaterialTheme.typography.bodySmall,
                    color = VfTextSecondary
                )
                Text(
                    text = "Updates in place — your Gemini API key, settings, and history stay safe.",
                    style = MaterialTheme.typography.labelSmall,
                    color = VfSuccess
                )

                when (downloadState) {
                    is UpdateDownloadState.Downloading -> {
                        val hasTotal = downloadState.totalBytes > 0L
                        val progress = if (hasTotal) {
                            (downloadState.downloadedBytes.toFloat() / downloadState.totalBytes.toFloat())
                                .coerceIn(0f, 1f)
                        } else {
                            0f
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        if (hasTotal) {
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth(),
                                color = VfAccentCyan,
                                trackColor = VfBorder
                            )
                            val pct = (progress * 100f).toInt()
                            Text(
                                text = "Downloading… $pct% (${FormatUtils.formatFileSize(downloadState.downloadedBytes)} / ${FormatUtils.formatFileSize(downloadState.totalBytes)})",
                                style = MaterialTheme.typography.labelSmall,
                                color = VfTextSecondary
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth(),
                                color = VfAccentCyan,
                                trackColor = VfBorder
                            )
                            Text(
                                text = "Downloading… ${FormatUtils.formatFileSize(downloadState.downloadedBytes)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = VfTextSecondary
                            )
                        }
                    }

                    is UpdateDownloadState.NeedsInstallPermission -> {
                        Text(
                            text = "Allow \"Install unknown apps\" for VaaniFlow, then return and tap Install.",
                            style = MaterialTheme.typography.bodySmall,
                            color = VfAccentCyan
                        )
                    }

                    is UpdateDownloadState.ReadyToInstall -> {
                        Text(
                            text = "Download complete. Tap Install to finish updating.",
                            style = MaterialTheme.typography.bodySmall,
                            color = VfSuccess
                        )
                    }

                    is UpdateDownloadState.Failed -> {
                        Text(
                            text = downloadState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = VfRecordingRed
                        )
                    }

                    UpdateDownloadState.Idle -> Unit
                }
            }
        },
        dismissButton = {
            if (!isDownloading) {
                TextButton(onClick = onDismiss) {
                    Text("Later", color = VfTextSecondary)
                }
            }
        },
        confirmButton = {
            when (downloadState) {
                is UpdateDownloadState.Downloading -> Unit
                is UpdateDownloadState.NeedsInstallPermission -> {
                    Button(
                        onClick = onOpenInstallSettings,
                        colors = ButtonDefaults.buttonColors(containerColor = VfPrimary)
                    ) {
                        Text("Allow Installs", color = Color.White)
                    }
                }
                is UpdateDownloadState.ReadyToInstall -> {
                    Button(
                        onClick = onInstallDownloaded,
                        colors = ButtonDefaults.buttonColors(containerColor = VfPrimary)
                    ) {
                        Text("Install", color = Color.White)
                    }
                }
                else -> {
                    Button(
                        onClick = onUpdateNow,
                        colors = ButtonDefaults.buttonColors(containerColor = VfPrimary)
                    ) {
                        Text(
                            text = if (downloadState is UpdateDownloadState.Failed) "Retry Download" else "Update Now",
                            color = Color.White
                        )
                    }
                }
            }
        }
    )
}
