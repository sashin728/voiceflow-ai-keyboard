package com.voiceflow.keyboard.ui.screens

import android.content.Intent
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.voiceflow.keyboard.data.db.RecordingEntity
import com.voiceflow.keyboard.data.model.OutputModes
import com.voiceflow.keyboard.data.model.OutputTone
import com.voiceflow.keyboard.data.model.RecordingStatus
import com.voiceflow.keyboard.ui.audio.AudioPlaybackState
import com.voiceflow.keyboard.ui.theme.VfAccentCyan
import com.voiceflow.keyboard.ui.theme.VfBorder
import com.voiceflow.keyboard.ui.theme.VfPrimary
import com.voiceflow.keyboard.ui.theme.VfPrimaryDim
import com.voiceflow.keyboard.ui.theme.VfRecordingRed
import com.voiceflow.keyboard.ui.theme.VfSuccess
import com.voiceflow.keyboard.ui.theme.VfSurface
import com.voiceflow.keyboard.ui.theme.VfSurfaceElevated
import com.voiceflow.keyboard.ui.theme.VfTextMuted
import com.voiceflow.keyboard.ui.theme.VfTextSecondary
import com.voiceflow.keyboard.ui.theme.VfWarning
import com.voiceflow.keyboard.util.ClipboardHelper
import com.voiceflow.keyboard.util.FormatUtils
import java.io.File

private enum class HistoryFilter(val label: String) {
    ALL("All"),
    COMPLETED("Completed"),
    FAILED("Failed"),
    PENDING("Pending")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    recordings: List<RecordingEntity>,
    playbackState: AudioPlaybackState,
    onTogglePlay: (RecordingEntity) -> Unit,
    onSeek: (Long, Int) -> Unit,
    onRetry: (RecordingEntity) -> Unit,
    onRetryAllFailed: () -> Unit,
    onReconvert: (RecordingEntity, String, String) -> Unit,
    onDelete: (RecordingEntity) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    var activeFilter by remember { mutableStateOf(HistoryFilter.ALL) }
    var reconvertTarget by remember { mutableStateOf<RecordingEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<RecordingEntity?>(null) }

    val failedCount = remember(recordings) {
        recordings.count { it.status == RecordingStatus.FAILED || it.status == RecordingStatus.PENDING }
    }
    val totalDurationMs = remember(recordings) { recordings.sumOf { it.durationMs } }
    val totalBytes = remember(recordings) {
        recordings.sumOf { runCatching { File(it.audioFilePath).length() }.getOrDefault(0L) }
    }

    val filteredRecordings = remember(recordings, activeFilter) {
        when (activeFilter) {
            HistoryFilter.ALL -> recordings
            HistoryFilter.COMPLETED -> recordings.filter { it.status == RecordingStatus.COMPLETED }
            HistoryFilter.FAILED -> recordings.filter { it.status == RecordingStatus.FAILED }
            HistoryFilter.PENDING -> recordings.filter {
                it.status == RecordingStatus.PENDING ||
                    it.status == RecordingStatus.PROCESSING ||
                    it.status == RecordingStatus.RECORDING
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Summary strip
        Surface(
            color = VfSurface,
            border = BorderStroke(1.dp, VfBorder),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                SummaryStat(label = "Saved", value = "${recordings.size}")
                SummaryStat(label = "Duration", value = FormatUtils.formatDuration(totalDurationMs))
                SummaryStat(label = "Audio Backup", value = FormatUtils.formatFileSize(totalBytes))
            }
        }

        // Filter chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            HistoryFilter.entries.forEach { filter ->
                FilterChip(
                    selected = activeFilter == filter,
                    onClick = { activeFilter = filter },
                    label = {
                        val labelText = if (filter == HistoryFilter.FAILED) {
                            val count = recordings.count { it.status == RecordingStatus.FAILED }
                            if (count > 0) "${filter.label} ($count)" else filter.label
                        } else {
                            filter.label
                        }
                        Text(labelText)
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = VfPrimary,
                        selectedLabelColor = Color.White
                    )
                )
            }
        }

        if (failedCount > 0) {
            Surface(
                color = Color(0xFF2B2010),
                border = BorderStroke(1.dp, VfWarning.copy(alpha = 0.55f)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "$failedCount recording(s) safely saved — retry anytime.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFFDE68A),
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onRetryAllFailed) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            tint = VfWarning,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Retry All", color = VfWarning)
                    }
                }
            }
        }

        if (filteredRecordings.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = null,
                        tint = VfTextMuted,
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = if (recordings.isEmpty()) "No recordings yet" else "No matching recordings",
                        style = MaterialTheme.typography.titleMedium,
                        color = VfTextSecondary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Every voice note is saved locally here before calling Gemini.",
                        style = MaterialTheme.typography.bodySmall,
                        color = VfTextMuted
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(filteredRecordings, key = { it.id }) { item ->
                    val isPlayingThis = playbackState.recordingId == item.id
                    RecordingHistoryCard(
                        item = item,
                        playbackState = if (isPlayingThis) playbackState else null,
                        onTogglePlay = { onTogglePlay(item) },
                        onSeek = { pos -> onSeek(item.id, pos) },
                        onCopy = {
                            val text = item.transcriptText.orEmpty()
                            if (text.isNotBlank() && ClipboardHelper.copyText(context, text)) {
                                onShowMessage("Copied to clipboard")
                            }
                        },
                        onShare = {
                            val text = item.transcriptText.orEmpty()
                            if (text.isNotBlank()) {
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, text)
                                }
                                context.startActivity(Intent.createChooser(sendIntent, "Share transcript"))
                            }
                        },
                        onRetry = { onRetry(item) },
                        onReconvert = { reconvertTarget = item },
                        onDelete = { deleteTarget = item }
                    )
                }
                item { Spacer(modifier = Modifier.height(12.dp)) }
            }
        }
    }

    reconvertTarget?.let { target ->
        ReconvertBottomSheet(
            recording = target,
            onDismiss = { reconvertTarget = null },
            onConfirm = { newLang, newTone ->
                reconvertTarget = null
                onReconvert(target, newLang, newTone)
            }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = VfSurface,
            title = { Text("Delete Recording?") },
            text = {
                Text(
                    "This permanently deletes the saved audio backup and transcript from your device.",
                    color = VfTextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        deleteTarget = null
                        onDelete(target)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VfRecordingRed)
                ) {
                    Text("Delete", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun SummaryStat(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            color = VfAccentCyan
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = VfTextSecondary
        )
    }
}

@Composable
private fun RecordingHistoryCard(
    item: RecordingEntity,
    playbackState: AudioPlaybackState?,
    onTogglePlay: () -> Unit,
    onSeek: (Int) -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onRetry: () -> Unit,
    onReconvert: () -> Unit,
    onDelete: () -> Unit
) {
    var expanded by remember(item.id) { mutableStateOf(false) }
    val fileSize = remember(item.audioFilePath) {
        runCatching { File(item.audioFilePath).length() }.getOrDefault(0L)
    }

    val (statusLabel, statusColor) = when (item.status) {
        RecordingStatus.COMPLETED -> "Completed" to VfSuccess
        RecordingStatus.FAILED -> "Failed" to VfWarning
        RecordingStatus.PROCESSING -> "Converting…" to VfAccentCyan
        RecordingStatus.RECORDING -> "Recording" to VfRecordingRed
        else -> "Pending" to VfPrimary
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = VfSurface,
        border = BorderStroke(1.dp, VfBorder),
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            // Top metadata row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = FormatUtils.formatTimestamp(item.createdAt),
                        style = MaterialTheme.typography.labelMedium,
                        color = VfTextSecondary
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "${FormatUtils.formatDuration(item.durationMs)} • ${FormatUtils.formatFileSize(fileSize)}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = VfTextMuted
                        )
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = VfPrimaryDim
                        ) {
                            Text(
                                text = "${item.targetLanguage} • ${item.tone}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFFC7D2FE),
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                        if (item.whisperBoostUsed) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = Color(0xFF102C44),
                                border = BorderStroke(1.dp, VfAccentCyan.copy(alpha = 0.5f))
                            ) {
                                Text(
                                    text = "Whisper",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = VfAccentCyan,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = statusColor.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, statusColor.copy(alpha = 0.45f))
                ) {
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            // Transcript text or Error message
            if (!item.transcriptText.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(10.dp))
                SelectionContainer {
                    Text(
                        text = item.transcriptText,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = if (expanded) Int.MAX_VALUE else 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable { expanded = !expanded }
                    )
                }
                if (item.transcriptText.length > 160) {
                    Text(
                        text = if (expanded) "Show less" else "Tap to expand full text",
                        style = MaterialTheme.typography.labelSmall,
                        color = VfAccentCyan,
                        modifier = Modifier
                            .padding(top = 4.dp)
                            .clickable { expanded = !expanded }
                    )
                }
            } else if (!item.errorMessage.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = item.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFFDE68A)
                )
            }

            // Inline audio player row
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(VfSurfaceElevated)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onTogglePlay,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(VfPrimary.copy(alpha = 0.2f))
                ) {
                    Icon(
                        imageVector = if (playbackState?.isPlaying == true) {
                            Icons.Rounded.Pause
                        } else {
                            Icons.Rounded.PlayArrow
                        },
                        contentDescription = if (playbackState?.isPlaying == true) "Pause" else "Play",
                        tint = VfAccentCyan,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                if (playbackState != null && playbackState.error == null) {
                    Slider(
                        value = playbackState.positionMs.toFloat(),
                        onValueChange = { onSeek(it.toInt()) },
                        valueRange = 0f..playbackState.durationMs.coerceAtLeast(1).toFloat(),
                        modifier = Modifier.weight(1f),
                        colors = SliderDefaults.colors(
                            thumbColor = VfAccentCyan,
                            activeTrackColor = VfAccentCyan,
                            inactiveTrackColor = VfBorder
                        )
                    )
                    Text(
                        text = FormatUtils.formatDuration(playbackState.positionMs.toLong()),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = VfTextSecondary
                    )
                } else {
                    Text(
                        text = playbackState?.error ?: "Tap to play saved audio",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (playbackState?.error != null) VfWarning else VfTextSecondary,
                        modifier = Modifier.padding(start = 6.dp)
                    )
                }
            }

            // Action row
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (item.status == RecordingStatus.FAILED || item.status == RecordingStatus.PENDING) {
                    Button(
                        onClick = onRetry,
                        colors = ButtonDefaults.buttonColors(containerColor = VfWarning),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            tint = Color.Black,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Retry", color = Color.Black, style = MaterialTheme.typography.labelMedium)
                    }
                }

                OutlinedButton(
                    onClick = onReconvert,
                    border = BorderStroke(1.dp, VfPrimary.copy(alpha = 0.55f)),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Translate,
                        contentDescription = null,
                        tint = VfPrimary,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Re-convert", style = MaterialTheme.typography.labelMedium, color = Color(0xFFC7D2FE))
                }

                if (!item.transcriptText.isNullOrBlank()) {
                    IconButton(onClick = onCopy) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "Copy text",
                            tint = VfTextSecondary,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    IconButton(onClick = onShare) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = "Share text",
                            tint = VfTextSecondary,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }

                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete recording",
                        tint = VfRecordingRed.copy(alpha = 0.85f),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ReconvertBottomSheet(
    recording: RecordingEntity,
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedLanguage by remember { mutableStateOf(recording.targetLanguage) }
    var customLanguage by remember { mutableStateOf("") }
    var selectedTone by remember { mutableStateOf(recording.tone) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = VfSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = VfAccentCyan,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Re-convert Saved Audio",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Reuses the saved ${FormatUtils.formatDuration(recording.durationMs)} M4A recording without speaking again.",
                style = MaterialTheme.typography.bodySmall,
                color = VfTextSecondary
            )

            Spacer(modifier = Modifier.height(14.dp))
            Text("Tone", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutputTone.entries.forEach { tone ->
                    FilterChip(
                        selected = selectedTone.equals(tone.key, true),
                        onClick = { selectedTone = tone.key },
                        label = { Text(tone.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = VfAccentCyan.copy(alpha = 0.25f),
                            selectedLabelColor = VfAccentCyan
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            Text("Target Language", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            Spacer(modifier = Modifier.height(6.dp))
            OutlinedTextField(
                value = customLanguage,
                onValueChange = {
                    customLanguage = it
                    if (it.isNotBlank()) selectedLanguage = it.trim()
                },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Or type any custom language…") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = VfPrimary,
                    unfocusedBorderColor = VfBorder,
                    focusedContainerColor = VfSurfaceElevated,
                    unfocusedContainerColor = VfSurfaceElevated
                )
            )
            Spacer(modifier = Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutputModes.ALL_PRESETS.forEach { option ->
                    FilterChip(
                        selected = customLanguage.isBlank() && selectedLanguage.equals(option.id, true),
                        onClick = {
                            customLanguage = ""
                            selectedLanguage = option.id
                        },
                        label = { Text(option.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = VfPrimary,
                            selectedLabelColor = Color.White
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))
            Button(
                onClick = {
                    val target = customLanguage.trim().ifEmpty { selectedLanguage }
                    onConfirm(target, selectedTone)
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = VfPrimary),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(
                    text = "Convert to ${customLanguage.trim().ifEmpty { selectedLanguage }} ($selectedTone)",
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}
