package com.micov.wxxyshall.data

import android.content.Context
import com.micov.wxxyshall.domain.DEFAULT_RECENT_READING_LIMIT
import com.micov.wxxyshall.domain.RECENT_READING_LIMIT_OPTIONS
import com.micov.wxxyshall.domain.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class AppSettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("app-settings", Context.MODE_PRIVATE)
    private val _notificationPromptShown =
        MutableStateFlow(prefs.getBoolean("notification_prompt_shown", false))
    val notificationPromptShown = _notificationPromptShown.asStateFlow()

    fun markNotificationPromptShown() {
        prefs.edit().putBoolean("notification_prompt_shown", true).apply()
        _notificationPromptShown.value = true
    }

    private val _biometricPaymentsEnabled =
        MutableStateFlow(prefs.getBoolean(KEY_BIOMETRIC_PAYMENTS, false))
    val biometricPaymentsEnabled: StateFlow<Boolean> = _biometricPaymentsEnabled.asStateFlow()
    private val _themeMode =
        MutableStateFlow(ThemeMode.fromWire(prefs.getString(KEY_THEME_MODE, null)))
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()
    private val _recentReadingLimit =
        MutableStateFlow(
            normalizeRecentReadingLimit(
                prefs.getInt(KEY_RECENT_READING_LIMIT, DEFAULT_RECENT_READING_LIMIT)
            )
        )
    val recentReadingLimit: StateFlow<Int> = _recentReadingLimit.asStateFlow()

    fun setBiometricPaymentsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BIOMETRIC_PAYMENTS, enabled).apply()
        _biometricPaymentsEnabled.value = enabled
    }

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.wireValue).apply()
        _themeMode.value = mode
    }

    fun setRecentReadingLimit(limit: Int) {
        val normalized = normalizeRecentReadingLimit(limit)
        prefs.edit().putInt(KEY_RECENT_READING_LIMIT, normalized).apply()
        _recentReadingLimit.value = normalized
    }

    private companion object {
        const val KEY_BIOMETRIC_PAYMENTS = "biometric_payments_enabled"
        const val KEY_THEME_MODE = "theme_mode"
        const val KEY_RECENT_READING_LIMIT = "recent_reading_limit"
    }
}

fun normalizeRecentReadingLimit(limit: Int): Int =
    limit.takeIf { it in RECENT_READING_LIMIT_OPTIONS } ?: DEFAULT_RECENT_READING_LIMIT
