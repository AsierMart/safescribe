package com.safescribe.app

import android.app.Application
import com.safescribe.app.billing.SubscriptionBillingManager
import com.safescribe.app.data.SettingsRepository
import com.safescribe.app.storage.RecordingRepository
import com.safescribe.app.whisper.WhisperAssetRepository
import java.io.File

class SafeScribeApp : Application() {

    lateinit var recordingRepository: RecordingRepository
        private set

    lateinit var whisperAssetRepository: WhisperAssetRepository
        private set

    lateinit var settingsRepository: SettingsRepository
        private set

    lateinit var billingManager: SubscriptionBillingManager
        private set

    override fun onCreate() {
        super.onCreate()
        recordingRepository = RecordingRepository(
            recordingsRootDir = File(filesDir, "recordings"),
            exportCacheDir = File(cacheDir, "exports")
        )
        whisperAssetRepository = WhisperAssetRepository(this)
        settingsRepository = SettingsRepository(this)
        billingManager = SubscriptionBillingManager(this).apply {
            startConnection()
        }
    }
}
