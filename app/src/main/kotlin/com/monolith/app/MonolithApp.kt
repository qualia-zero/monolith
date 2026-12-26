package com.monolith.app

import android.app.Application
import com.monolith.core.common.FileAccessHistoryStore
import com.monolith.core.common.MonolithDiagnostics
import com.monolith.core.media.MpvEngine
import com.monolith.core.media.PlayerSettingsStore
import com.monolith.core.vfs.GoogleDriveAuthManager
import com.monolith.core.vfs.GoogleDriveStreamProxy
import kotlinx.coroutines.runBlocking

class MonolithApp : Application() {
    override fun onCreate() {
        super.onCreate()
        MonolithDiagnostics.init(this)
        FileAccessHistoryStore.init(this)
        PlayerSettingsStore.init(this)
        MpvEngine.bearerTokenProvider = { _ ->
            runBlocking { GoogleDriveAuthManager.getAccessToken(applicationContext) }
        }
        GoogleDriveStreamProxy.maxPrefetchBytesProvider = {
            val settings = PlayerSettingsStore.settings.value
            when {
                !settings.preloadEnabled -> 0L
                settings.preloadLimitMb == 0 -> Long.MAX_VALUE
                else -> settings.preloadLimitMb.toLong() * 1024L * 1024L
            }
        }
    }
}
