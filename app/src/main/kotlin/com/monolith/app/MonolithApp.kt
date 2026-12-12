package com.monolith.app

import android.app.Application
import com.monolith.core.common.FileAccessHistoryStore
import com.monolith.core.common.MonolithDiagnostics
import com.monolith.core.media.MpvEngine
import com.monolith.core.vfs.GoogleDriveAuthManager
import kotlinx.coroutines.runBlocking

class MonolithApp : Application() {
    override fun onCreate() {
        super.onCreate()
        MonolithDiagnostics.init(this)
        FileAccessHistoryStore.init(this)
        MpvEngine.bearerTokenProvider = { _ ->
            runBlocking { GoogleDriveAuthManager.getAccessToken(applicationContext) }
        }
    }
}
