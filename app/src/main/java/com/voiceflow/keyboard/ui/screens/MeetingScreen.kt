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
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.voiceflow.keyboard.data.db.RecordingEntity
import com.voiceflow.keyboard.data.gemini.MeetingNotesParser
import com.voiceflow.keyboard.data.model.OutputModes
import com.voiceflow.keyboard.data.model.RecordingStatus
import com.voiceflow.keyboard.data.model.RecordingType
import com.voiceflow.keyboard.service.VoiceUiState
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

private val MEETING_LANG_QUICK_CHIPS = listOf("Hinglish", "English", "Hindi", "Marathi")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MeetingScreen(
    meetings: List<RecordingEntity>,
    voiceState: VoiceUiState,
    defaultWhisperBoost: Boolean,
    playbackState: AudioPlaybackState,
    onStartMeeting: (title: String?, language: String, whisperBoost: Boolean) -> Unit,
    onPauseMeeting: () -> Unit,
    onResumeMeeting: () -> Unit,
    onStopMeeting: () -> Unit,
    onCancelMeeting: () -> Unit,
    onTogglePlay: (RecordingEntity) -> Unit,
    onSeek: (Long, Int) -> Unit,
    onRetry: (RecordingEntity) -> Unit,
    onRegenerate: (RecordingEntity, String) -> Unit,
    onDelete: (RecordingEntity) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current

    var meetingTitleInput by remember { mutableStateOf("") }
    var selectedLanguage by remember { mutableStateOf(OutputModes.DEFAULT_LANGUAGE) }
    var customLanguageInput by remember { mutableStateOf("") }
    var showCustomLangDialog by remember { mutableStateOf(false) }
    var whisperBoost by remember(defaultWhisperBoost) { mutableStateOf(defaultWhisperBoost) }

    var regenerateTarget by remember { mutableStateOf<RecordingEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<RecordingEntity?>(null) }

    val activeMeetingRec = (voiceState as? VoiceUiState.Recording)?.takeIf {
        it.entryType == RecordingType.MEETING
    }
    val activeDictationRec = (voiceState as? VoiceUiState.Recording)?.takeIf {
        it.entryType == RecordingType.DICTATION
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Recorder Control Card
        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = VfSurface,
                border = BorderStroke(
                    1.dp,
                    if (activeMeetingRec != null) VfRecordingRed.copy(alpha = 0.6f) else VfBorder
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    if (activeMeetingRec != null) VfRecordingRed.copy(alpha = 0.12f)
                                    else VfPrimaryDim.copy(alpha = 0.45f),
                                    VfSurface
                                )
                            )
                        )
                        .padding(16.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Groups,
                                contentDescription = null,
                                tint = if (activeMeetingRec != null) VfRecordingRed else VfAccentCyan,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Meeting Recorder",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        if (activeMeetingRec != null) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (activeMeetingRec.isPaused) {
                                    VfWarning.copy(alpha = 0.2f)
                                } else {
                                    VfRecordingRed.copy(alpha = 0.2f)
                                }
                            ) {
                                Text(
                                    text = if (activeMeetingRec.isPaused) "PAUSED" else "LIVE",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (activeMeetingRec.isPaused) VfWarning else VfRecordingRed,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Records 30–60+ min safely in the background. Automatically creates Summary, Key Points, Action Items & Clean Transcript.",
                        style = MaterialTheme.typography.bodySmall,
                        color = VfTextSecondary
                    )

                    if (activeMeetingRec == null) {
                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedTextField(
                            value = meetingTitleInput,
                            onValueChange = { meetingTitleInput = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("Optional title (auto-generated if blank)") },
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
                        Text(
                            text = "Summary & Notes Language",
                            style = MaterialTheme.typography.labelMedium,
                            color = VfTextSecondary
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            MEETING_LANG_QUICK_CHIPS.forEach { lang ->
                                FilterChip(
                                    selected = selectedLanguage.equals(lang, true),
                                    onClick = { selectedLanguage = lang },
                                    label = { Text(lang) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = VfPrimary,
                                        selectedLabelColor = Color.White
                                    )
                                )
                            }
                            FilterChip(
                                selected = MEETING_LANG_QUICK_CHIPS.none { it.equals(selectedLanguage, true) },
                                onClick = { showCustomLangDialog = true },
                                label = {
                                    Text(
                                        if (MEETING_LANG_QUICK_CHIPS.none { it.equals(selectedLanguage, true) }) {
                                            "🌐 $selectedLanguage"
                                        } else {
                                            "🌐 Other"
                                        }
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = VfPrimary,
                                    selectedLabelColor = Color.White
                                )
                            )
                        }

                        Spacer(modifier = Modifier.height(6.dp))
                        FilterChip(
                            selected = whisperBoost,
                            onClick = { whisperBoost = !whisperBoost },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.GraphicEq,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = {
                                Text(if (whisperBoost) "Whisper Boost ON" else "Whisper Boost (Soft Audio)")
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = Color(0xFF102C44),
                                selectedLabelColor = VfAccentCyan,
                                selectedLeadingIconColor = VfAccentCyan
                            )
                        )

                        Spacer(modifier = Modifier.height(12.dp))
                        if (activeDictationRec != null) {
                            Text(
                                text = "Keyboard dictation is currently active. Stop it before starting a meeting.",
                                style = MaterialTheme.typography.bodySmall,
                                color = VfWarning
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                        Button(
                            onClick = {
                                val title = meetingTitleInput.trim().takeIf { it.isNotEmpty() }
                                onStartMeeting(title, selectedLanguage, whisperBoost)
                                meetingTitleInput = ""
                            },
                            enabled = activeDictationRec == null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = VfPrimary)
                        ) {
                            Icon(Icons.Rounded.Mic, contentDescription = null, tint = Color.White)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Start Meeting",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    } else {
                        // Live Meeting Recording Controls (Timer + Pause/Resume + Stop + Cancel)
                        Spacer(modifier = Modifier.height(16.dp))
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = FormatUtils.formatDuration(activeMeetingRec.elapsedMs),
                                    style = MaterialTheme.typography.displaySmall,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    color = if (activeMeetingRec.isPaused) VfWarning else VfRecordingRed
                                )
                                Text(
                                    text = "${activeMeetingRec.targetLanguage} • ${if (activeMeetingRec.isPaused) "Paused" else "Recording in background…"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = VfTextSecondary
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    if (activeMeetingRec.isPaused) onResumeMeeting() else onPauseMeeting()
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, VfWarning.copy(alpha = 0.7f))
                            ) {
                                Icon(
                                    imageVector = if (activeMeetingRec.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                    contentDescription = null,
                                    tint = VfWarning
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (activeMeetingRec.isPaused) "Resume" else "Pause",
                                    color = VfWarning,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Button(
                                onClick = onStopMeeting,
                                modifier = Modifier
                                    .weight(1.2f)
                                    .height(48.dp),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = VfRecordingRed)
                            ) {
                                Icon(Icons.Rounded.Stop, contentDescription = null, tint = Color.White)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Stop & Summarize", color = Color.White, fontWeight = FontWeight.Bold)
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            TextButton(onClick = onCancelMeeting) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = null,
                                    tint = VfTextSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Discard Meeting", color = VfTextSecondary)
                            }
                        }
                    }
                }
            }
        }

        // 2. Saved Meetings Header
        item {
            Text(
                text = "Saved Meetings (${meetings.size})",
                style = MaterialTheme.typography.titleSmall,
                color = VfTextSecondary,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 4.dp, start = 2.dp)
            )
        }

        if (meetings.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = VfSurface,
                    border = BorderStroke(1.dp, VfBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Groups,
                            contentDescription = null,
                            tint = VfTextMuted,
                            modifier = Modifier.size(42.dp)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "No meetings recorded yet",
                            style = MaterialTheme.typography.titleSmall,
                            color = VfTextSecondary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Tap Start Meeting above. Audio is always saved first before calling Gemini.",
                            style = MaterialTheme.typography.bodySmall,
                            color = VfTextMuted
                        )
                    }
                }
            }
        } else {
            items(meetings, key = { it.id }) { meeting ->
                val isPlayingThis = playbackState.recordingId == meeting.id
                MeetingNoteCard(
                    item = meeting,
                    playbackState = if (isPlayingThis) playbackState else null,
                    onTogglePlay = { onTogglePlay(meeting) },
                    onSeek = { pos -> onSeek(meeting.id, pos) },
                    onCopySummary = {
                        val keyPoints = parseLines(meeting.keyPointsText)
                        val actionItems = parseLines(meeting.actionItemsText)
                        val formatted = MeetingNotesParser.formatShareText(
                            title = meeting.meetingTitle ?: "VaaniFlow Meeting",
                            summary = meeting.summaryText.orEmpty(),
                            keyPoints = keyPoints,
                            actionItems = actionItems,
                            transcript = ""
                        )
                        if (formatted.isNotBlank() && ClipboardHelper.copyText(context, formatted, "Meeting Summary")) {
                            onShowMessage("Summary copied to clipboard")
                        }
                    },
                    onCopyTranscript = {
                        val transcript = meeting.transcriptText.orEmpty()
                        if (transcript.isNotBlank() && ClipboardHelper.copyText(context, transcript, "Meeting Transcript")) {
                            onShowMessage("Full transcript copied")
                        }
                    },
                    onShare = {
                        val shared = MeetingNotesParser.formatShareText(
                            title = meeting.meetingTitle ?: "VaaniFlow Meeting Notes",
                            summary = meeting.summaryText.orEmpty(),
                            keyPoints = parseLines(meeting.keyPointsText),
                            actionItems = parseLines(meeting.actionItemsText),
                            transcript = meeting.transcriptText.orEmpty()
                        )
                        if (shared.isNotBlank()) {
                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, shared)
                            }
                            context.startActivity(Intent.createChooser(sendIntent, "Share Meeting Notes"))
                        }
                    },
                    onRetry = { onRetry(meeting) },
                    onRegenerate = { regenerateTarget = meeting },
                    onDelete = { deleteTarget = meeting }
                )
            }
        }

        item { Spacer(modifier = Modifier.height(12.dp)) }
    }

    if (showCustomLangDialog) {
        AlertDialog(
            onDismissRequest = { showCustomLangDialog = false },
            containerColor = VfSurface,
            title = { Text("Custom Output Language") },
            text = {
                OutlinedTextField(
                    value = customLanguageInput,
                    onValueChange = { customLanguageInput = it },
                    placeholder = { Text("e.g. Gujarati, Tamil, Spanish") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (customLanguageInput.isNotBlank()) {
                            selectedLanguage = customLanguageInput.trim()
                        }
                        showCustomLangDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VfPrimary)
                ) {
                    Text("Select", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCustomLangDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    regenerateTarget?.let { target ->
        MeetingLanguageSheet(
            meeting = target,
            onDismiss = { regenerateTarget = null },
            onConfirm = { newLang ->
                regenerateTarget = null
                onRegenerate(target, newLang)
            }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = VfSurface,
            title = { Text("Delete Meeting?") },
            text = {
                Text(
                    "This permanently deletes the saved meeting audio, summary, and transcript.",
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
private fun MeetingNoteCard(
    item: RecordingEntity,
    playbackState: AudioPlaybackState?,
    onTogglePlay: () -> Unit,
    onSeek: (Int) -> Unit,
    onCopySummary: () -> Unit,
    onCopyTranscript: () -> Unit,
    onShare: () -> Unit,
    onRetry: () -> Unit,
    onRegenerate: () -> Unit,
    onDelete: () -> Unit
) {
    var transcriptExpanded by remember(item.id) { mutableStateOf(false) }
    val keyPoints = remember(item.keyPointsText) { parseLines(item.keyPointsText) }
    val actionItems = remember(item.actionItemsText) { parseLines(item.actionItemsText) }
    val fileSize = remember(item.audioFilePath) {
        runCatching { File(item.audioFilePath).length() }.getOrDefault(0L)
    }

    val (statusLabel, statusColor) = when (item.status) {
        RecordingStatus.COMPLETED -> "Completed" to VfSuccess
        RecordingStatus.FAILED -> "Failed" to VfWarning
        RecordingStatus.PROCESSING -> "Summarizing…" to VfAccentCyan
        RecordingStatus.RECORDING -> "Recording" to VfRecordingRed
        else -> "Pending" to VfPrimary
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = VfSurface,
        border = BorderStroke(1.dp, VfBorder),
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.meetingTitle?.takeIf { it.isNotBlank() } ?: "Meeting Notes",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = "${FormatUtils.formatTimestamp(item.createdAt)} • ${FormatUtils.formatDuration(item.durationMs)} • ${FormatUtils.formatFileSize(fileSize)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = VfTextMuted
                    )
                    Spacer(modifier = Modifier.height(5.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Surface(shape = RoundedCornerShape(8.dp), color = VfPrimaryDim) {
                            Text(
                                text = item.targetLanguage,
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

            if (!item.errorMessage.isNullOrBlank() && item.status != RecordingStatus.COMPLETED) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = item.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFFDE68A)
                )
            }

            // 1. Summary
            if (!item.summaryText.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(12.dp))
                SectionHeading("Summary")
                Spacer(modifier = Modifier.height(4.dp))
                SelectionContainer {
                    Text(
                        text = item.summaryText,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }

            // 2. Key Points
            if (keyPoints.isNotEmpty()) {
                Spacer(modifier = Modifier.height(12.dp))
                SectionHeading("Key Points")
                Spacer(modifier = Modifier.height(4.dp))
                keyPoints.forEach { point ->
                    Row(
                        modifier = Modifier.padding(vertical = 2.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text("•", color = VfAccentCyan, modifier = Modifier.padding(end = 6.dp))
                        Text(point, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    }
                }
            }

            // 3. Action Items
            if (actionItems.isNotEmpty()) {
                Spacer(modifier = Modifier.height(12.dp))
                SectionHeading("Action Items / Next Steps")
                Spacer(modifier = Modifier.height(4.dp))
                actionItems.forEach { action ->
                    Row(
                        modifier = Modifier.padding(vertical = 2.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckBoxOutlineBlank,
                            contentDescription = null,
                            tint = VfSuccess,
                            modifier = Modifier
                                .padding(top = 1.dp, end = 6.dp)
                                .size(15.dp)
                        )
                        Text(action, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    }
                }
            }

            // 4. Expandable Full Clean Transcript
            if (!item.transcriptText.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(VfSurfaceElevated)
                        .clickable { transcriptExpanded = !transcriptExpanded }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Full Clean Transcript",
                        style = MaterialTheme.typography.labelMedium,
                        color = VfAccentCyan,
                        fontWeight = FontWeight.SemiBold
                    )
                    Icon(
                        imageVector = if (transcriptExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = VfAccentCyan,
                        modifier = Modifier.size(18.dp)
                    )
                }
                if (transcriptExpanded) {
                    Spacer(modifier = Modifier.height(6.dp))
                    SelectionContainer {
                        Text(
                            text = item.transcriptText,
                            style = MaterialTheme.typography.bodySmall,
                            color = VfTextSecondary
                        )
                    }
                }
            }

            // Inline audio player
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
                        imageVector = if (playbackState?.isPlaying == true) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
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
                        text = playbackState?.error ?: "Play saved meeting audio",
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
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (item.status == RecordingStatus.FAILED || item.status == RecordingStatus.PENDING) {
                    Button(
                        onClick = onRetry,
                        colors = ButtonDefaults.buttonColors(containerColor = VfWarning),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, tint = Color.Black, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Retry", color = Color.Black, style = MaterialTheme.typography.labelMedium)
                    }
                }

                if (!item.summaryText.isNullOrBlank()) {
                    OutlinedButton(
                        onClick = onCopySummary,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, VfBorder)
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = VfAccentCyan, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Copy Summary", style = MaterialTheme.typography.labelSmall, color = VfAccentCyan)
                    }
                }

                if (!item.transcriptText.isNullOrBlank()) {
                    OutlinedButton(
                        onClick = onCopyTranscript,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, VfBorder)
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = VfTextSecondary, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Copy Transcript", style = MaterialTheme.typography.labelSmall, color = VfTextSecondary)
                    }
                }

                OutlinedButton(
                    onClick = onRegenerate,
                    border = BorderStroke(1.dp, VfPrimary.copy(alpha = 0.55f)),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Rounded.Translate, contentDescription = null, tint = VfPrimary, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Re-generate", style = MaterialTheme.typography.labelSmall, color = Color(0xFFC7D2FE))
                }

                if (!item.summaryText.isNullOrBlank() || !item.transcriptText.isNullOrBlank()) {
                    IconButton(onClick = onShare) {
                        Icon(Icons.Rounded.Share, contentDescription = "Share notes", tint = VfTextSecondary, modifier = Modifier.size(19.dp))
                    }
                }

                IconButton(onClick = onDelete) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete meeting", tint = VfRecordingRed.copy(alpha = 0.85f), modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

@Composable
private fun SectionHeading(text: String) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = VfAccentCyan,
        fontWeight = FontWeight.Bold
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun MeetingLanguageSheet(
    meeting: RecordingEntity,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedLanguage by remember { mutableStateOf(meeting.targetLanguage) }
    var customLanguage by remember { mutableStateOf("") }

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
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = VfAccentCyan, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Re-generate Meeting Notes", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Reuses the saved ${FormatUtils.formatDuration(meeting.durationMs)} audio to regenerate Summary, Key Points, Action Items & Transcript.",
                style = MaterialTheme.typography.bodySmall,
                color = VfTextSecondary
            )
            Spacer(modifier = Modifier.height(12.dp))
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
                onClick = { onConfirm(customLanguage.trim().ifEmpty { selectedLanguage }) },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = VfPrimary),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(
                    text = "Re-generate in ${customLanguage.trim().ifEmpty { selectedLanguage }}",
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

private fun parseLines(raw: String?): List<String> =
    raw?.lines()?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
