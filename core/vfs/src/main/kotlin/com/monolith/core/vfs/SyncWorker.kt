package com.monolith.core.vfs

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

class SyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val ruleId = inputData.getString(KEY_RULE_ID) ?: return Result.failure()
        val rule = SyncRuleStore.getRule(applicationContext, ruleId) ?: return Result.success()
        if (!rule.enabled) return Result.success()
        if (SyncEngine.isRuleRunning(ruleId)) return Result.success()
        val engine = SyncEngine(applicationContext)
        return engine.runSync(rule).fold(
            onSuccess = { Result.success() },
            onFailure = { err ->
                if (err is SyncAlreadyRunningException) Result.success() else Result.retry()
            },
        )
    }

    companion object {
        const val KEY_RULE_ID = "rule_id"
    }
}
