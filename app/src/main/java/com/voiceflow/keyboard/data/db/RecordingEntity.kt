package com.voiceflow.keyboard.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.voiceflow.keyboard.data.model.RecordingStatus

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
    val whisperBoostUsed: Boolean = false
)
