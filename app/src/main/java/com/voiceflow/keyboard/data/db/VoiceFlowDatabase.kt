package com.voiceflow.keyboard.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [RecordingEntity::class],
    version = 3,
    exportSchema = true
)
abstract class VoiceFlowDatabase : RoomDatabase() {
    abstract fun recordingDao(): RecordingDao

    companion object {
        @Volatile
        private var INSTANCE: VoiceFlowDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE recordings ADD COLUMN whisperBoostUsed INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE recordings ADD COLUMN entryType TEXT NOT NULL DEFAULT 'DICTATION'"
                )
                db.execSQL("ALTER TABLE recordings ADD COLUMN meetingTitle TEXT")
                db.execSQL("ALTER TABLE recordings ADD COLUMN summaryText TEXT")
                db.execSQL("ALTER TABLE recordings ADD COLUMN keyPointsText TEXT")
                db.execSQL("ALTER TABLE recordings ADD COLUMN actionItemsText TEXT")
            }
        }

        fun getInstance(context: Context): VoiceFlowDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    VoiceFlowDatabase::class.java,
                    "voiceflow_recordings.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
