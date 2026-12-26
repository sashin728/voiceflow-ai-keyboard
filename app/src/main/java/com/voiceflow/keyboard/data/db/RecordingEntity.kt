package com.voiceflow.keyboard.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.voiceflow.keyboard.data.model.RecordingStatus
import com.voiceflow.keyboard.data.model.RecordingType

@Entity(tableName = "recordings")
data class RecordingEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val audioFilePath: String,
    val createdAt: Long,
    val durationMs: Long = 0L,
    val targetLanguage: String,
    val tone: String,
    val status: String = RecordingStatus.RECORDING,
    val transcriptText: String? = null,
    val errorMessage: String? = null,
    val whisperBoostUsed: Boolean = false,
    val entryType: String = RecordingType.DICTATION,
    val meetingTitle: String? = null,
    val summaryText: String? = null,
    val keyPointsText: String? = null,
    val actionItemsText: String? = null
)
