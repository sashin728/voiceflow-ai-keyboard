package com.voiceflow.keyboard.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface RecordingDao {

    @Query("SELECT * FROM recordings ORDER BY createdAt DESC, id DESC")
    fun observeAll(): Flow<List<RecordingEntity>>

    @Query("SELECT * FROM recordings WHERE entryType = :entryType ORDER BY createdAt DESC, id DESC")
    fun observeByType(entryType: String): Flow<List<RecordingEntity>>

    @Query(
        "SELECT * FROM recordings WHERE entryType = 'DICTATION' AND status IN ('FAILED', 'PENDING') " +
            "ORDER BY createdAt DESC, id DESC LIMIT 1"
    )
    fun observeLatestRetryable(): Flow<RecordingEntity?>

    @Query("SELECT * FROM recordings WHERE status IN ('FAILED', 'PENDING') ORDER BY createdAt ASC")
    suspend fun getPendingAndFailed(): List<RecordingEntity>

    @Query("SELECT * FROM recordings WHERE status = 'RECORDING'")
    suspend fun getStaleRecordings(): List<RecordingEntity>

    @Query("SELECT * FROM recordings WHERE status = 'PROCESSING'")
    suspend fun getStaleProcessing(): List<RecordingEntity>

    @Query("SELECT * FROM recordings WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): RecordingEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: RecordingEntity): Long

    @Query("UPDATE recordings SET durationMs = :durationMs, status = :status, errorMessage = :errorMessage WHERE id = :id")
    suspend fun updateAfterStop(id: Long, durationMs: Long, status: String, errorMessage: String? = null)

    @Query("UPDATE recordings SET status = :status, errorMessage = :errorMessage WHERE id = :id")
    suspend fun updateStatus(id: Long, status: String, errorMessage: String? = null)

    @Query(
        "UPDATE recordings SET status = 'COMPLETED', transcriptText = :transcript, errorMessage = NULL, " +
            "targetLanguage = :targetLanguage, tone = :tone WHERE id = :id"
    )
    suspend fun markCompleted(id: Long, transcript: String, targetLanguage: String, tone: String)

    @Query(
        "UPDATE recordings SET status = 'COMPLETED', meetingTitle = :meetingTitle, summaryText = :summary, " +
            "keyPointsText = :keyPoints, actionItemsText = :actionItems, transcriptText = :transcript, " +
            "errorMessage = NULL, targetLanguage = :targetLanguage WHERE id = :id"
    )
    suspend fun markMeetingCompleted(
        id: Long,
        meetingTitle: String,
        summary: String,
        keyPoints: String,
        actionItems: String,
        transcript: String,
        targetLanguage: String
    )

    @Query(
        "UPDATE recordings SET targetLanguage = :targetLanguage, tone = :tone, status = 'PENDING', errorMessage = NULL " +
            "WHERE id = :id"
    )
    suspend fun prepareForReconvert(id: Long, targetLanguage: String, tone: String)

    @Query("DELETE FROM recordings WHERE id = :id")
    suspend fun deleteById(id: Long)
}
