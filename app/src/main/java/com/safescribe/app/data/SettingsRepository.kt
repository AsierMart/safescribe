package com.safescribe.app.data

import android.content.Context
import com.safescribe.app.storage.SessionCategory
import com.safescribe.app.summary.ByokConfig
import com.safescribe.app.summary.ByokProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class AppSettings(
    val languageCode: String = "auto",
    val autoTranscribeOnStop: Boolean = true,
    val defaultCategory: SessionCategory = SessionCategory.MEETING,
    val hasCompletedOnboarding: Boolean = false,
    val byok: ByokConfig = ByokConfig()
)

class SettingsRepository(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun load(): AppSettings {
        val provider = ByokProvider.fromId(prefs.getString(KEY_BYOK_PROVIDER, ByokProvider.OPENAI.id))
        return AppSettings(
            languageCode = prefs.getString(KEY_LANG, "auto") ?: "auto",
            autoTranscribeOnStop = prefs.getBoolean(KEY_AUTO_TRANSCRIBE, true),
            defaultCategory = SessionCategory.fromCode(prefs.getString(KEY_DEFAULT_CATEGORY, SessionCategory.MEETING.code)),
            hasCompletedOnboarding = prefs.getBoolean(KEY_ONBOARDING_DONE, false),
            byok = ByokConfig(
                enabled = prefs.getBoolean(KEY_BYOK_ENABLED, false),
                provider = provider,
                apiKey = prefs.getString(KEY_BYOK_API_KEY, "") ?: "",
                model = prefs.getString(KEY_BYOK_MODEL, provider.defaultModel) ?: provider.defaultModel,
                customEndpoint = prefs.getString(KEY_BYOK_ENDPOINT, ByokProvider.CUSTOM_OPENAI.defaultEndpoint)
                    ?: ByokProvider.CUSTOM_OPENAI.defaultEndpoint
            )
        )
    }

    fun setLanguageCode(code: String) {
        prefs.edit().putString(KEY_LANG, code).apply()
        _settings.update { it.copy(languageCode = code) }
    }

    fun setAutoTranscribeOnStop(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_TRANSCRIBE, enabled).apply()
        _settings.update { it.copy(autoTranscribeOnStop = enabled) }
    }

    fun setDefaultCategory(category: SessionCategory) {
        prefs.edit().putString(KEY_DEFAULT_CATEGORY, category.code).apply()
        _settings.update { it.copy(defaultCategory = category) }
    }

    fun markOnboardingCompleted() {
        prefs.edit().putBoolean(KEY_ONBOARDING_DONE, true).apply()
        _settings.update { it.copy(hasCompletedOnboarding = true) }
    }

    fun updateByok(config: ByokConfig) {
        prefs.edit()
            .putBoolean(KEY_BYOK_ENABLED, config.enabled)
            .putString(KEY_BYOK_PROVIDER, config.provider.id)
            .putString(KEY_BYOK_API_KEY, config.apiKey)
            .putString(KEY_BYOK_MODEL, config.model)
            .putString(KEY_BYOK_ENDPOINT, config.customEndpoint)
            .apply()
        _settings.update { it.copy(byok = config) }
    }

    companion object {
        private const val PREFS_NAME = "safescribe_settings"
        private const val KEY_LANG = "whisper_language"
        private const val KEY_AUTO_TRANSCRIBE = "auto_transcribe_on_stop"
        private const val KEY_DEFAULT_CATEGORY = "default_category"
        private const val KEY_ONBOARDING_DONE = "onboarding_completed"
        private const val KEY_BYOK_ENABLED = "byok_enabled"
        private const val KEY_BYOK_PROVIDER = "byok_provider"
        private const val KEY_BYOK_API_KEY = "byok_api_key"
        private const val KEY_BYOK_MODEL = "byok_model"
        private const val KEY_BYOK_ENDPOINT = "byok_endpoint"

        val SUPPORTED_LANGUAGES = listOf(
            "auto" to "Auto (99 languages)",
            "es" to "Español",
            "en" to "English",
            "de" to "Deutsch",
            "fr" to "Français",
            "nl" to "Nederlands",
            "it" to "Italiano",
            "pt" to "Português",
            "ja" to "日本語",
            "ko" to "한국어",
            "zh" to "中文",
            "ca" to "Català",
            "eu" to "Euskara",
            "gl" to "Galego"
        )
    }
}
