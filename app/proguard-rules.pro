# Keep Room entities and WorkManager workers
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-keep class com.voiceflow.keyboard.worker.RetryPendingRecordingsWorker { *; }

# OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
