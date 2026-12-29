package com.voiceflow.keyboard.updater

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.voiceflow.keyboard.BuildConfig
import com.voiceflow.keyboard.data.prefs.AppPreferences
import com.voiceflow.keyboard.util.NotificationHelper
import java.util.concurrent.TimeUnit

class UpdateCheckWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val prefs = AppPreferences.getInstance(applicationContext)
        val checker = UpdateChecker()
        val now = System.currentTimeMillis()

        return when (val result = checker.checkForUpdate(BuildConfig.VERSION_CODE)) {
            is UpdateCheckResult.Available -> {
                val info = result.info
                prefs.setLastUpdateCheckMs(now)
                prefs.saveAvailableUpdate(info)

                if (UpdatePolicy.shouldNotify(
                        remoteVersionCode = info.versionCode,
                        currentVersionCode = BuildConfig.VERSION_CODE,
                        lastNotifiedVersionCode = prefs.getNotifiedUpdateVersionCode()
                    )
                ) {
                    NotificationHelper.showUpdateAvailableNotification(applicationContext, info)
                    prefs.setNotifiedUpdateVersionCode(info.versionCode)
                }
                Result.success()
            }

            is UpdateCheckResult.UpToDate -> {
                prefs.setLastUpdateCheckMs(now)
                prefs.clearAvailableUpdate()
                Result.success()
            }

            is UpdateCheckResult.Error -> Result.retry()
        }
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "vaaniflow_periodic_update_check"

        fun schedulePeriodic(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(24, TimeUnit.HOURS)
                .setConstraints(constraints)
                .setInitialDelay(15, TimeUnit.MINUTES)
                .build()

            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }
}
