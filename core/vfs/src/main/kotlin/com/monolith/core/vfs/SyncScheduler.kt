package com.monolith.core.vfs

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.monolith.core.model.SyncRule
import com.monolith.core.model.SyncScheduleInterval
import java.util.concurrent.TimeUnit

object SyncScheduler {

    private fun workName(ruleId: String): String = "monolith_sync_$ruleId"

    fun reschedule(context: Context, rule: SyncRule) {
        val wm = WorkManager.getInstance(context.applicationContext)
        if (!rule.enabled || rule.scheduleInterval == SyncScheduleInterval.MANUAL) {
            wm.cancelUniqueWork(workName(rule.id))
            return
        }
        val hours = when (rule.scheduleInterval) {
            SyncScheduleInterval.HOURLY -> 1L
            SyncScheduleInterval.EVERY_6_HOURS -> 6L
            SyncScheduleInterval.DAILY -> 24L
            SyncScheduleInterval.MANUAL -> return
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (rule.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequestBuilder<SyncWorker>(hours, TimeUnit.HOURS)
            .setConstraints(constraints)
            .setInputData(workDataOf(SyncWorker.KEY_RULE_ID to rule.id))
            .build()
        wm.enqueueUniquePeriodicWork(
            workName(rule.id),
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }

    fun cancel(context: Context, ruleId: String) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(workName(ruleId))
    }

    fun cancelAll(context: Context, rules: List<SyncRule>) {
        val wm = WorkManager.getInstance(context.applicationContext)
        rules.forEach { wm.cancelUniqueWork(workName(it.id)) }
    }
}
