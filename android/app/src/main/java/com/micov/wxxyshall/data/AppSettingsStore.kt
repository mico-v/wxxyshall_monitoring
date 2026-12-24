package com.micov.wxxyshall.data

import android.content.Context
import com.micov.wxxyshall.domain.DAILY_USAGE_DAYS_OPTIONS
import com.micov.wxxyshall.domain.DEFAULT_CUSTOM_THEME_HEX
import com.micov.wxxyshall.domain.DEFAULT_DAILY_USAGE_DAYS
import com.micov.wxxyshall.domain.DEFAULT_RECENT_READING_LIMIT
import com.micov.wxxyshall.domain.RECENT_READING_LIMIT_OPTIONS
import com.micov.wxxyshall.domain.ThemeAppearance
import com.micov.wxxyshall.domain.ThemeMode
import com.micov.wxxyshall.domain.ThemePalette
import com.micov.wxxyshall.domain.normalizeHexColor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class AppSettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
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
    private val _themePalette =
        MutableStateFlow(ThemePalette.fromWire(prefs.getString(KEY_THEME_PALETTE, null)))
    val themePalette: StateFlow<ThemePalette> = _themePalette.asStateFlow()
    private val _customThemeHex =
        MutableStateFlow(
            normalizeHexColor(prefs.getString(KEY_CUSTOM_THEME_HEX, null))
                ?: DEFAULT_CUSTOM_THEME_HEX
        )
    val customThemeHex: StateFlow<String> = _customThemeHex.asStateFlow()
    private val _pureBlackDark =
        MutableStateFlow(prefs.getBoolean(KEY_PURE_BLACK_DARK, false))
    val pureBlackDark: StateFlow<Boolean> = _pureBlackDark.asStateFlow()
    private val _recentReadingLimit =
        MutableStateFlow(
            normalizeRecentReadingLimit(
                prefs.getInt(KEY_RECENT_READING_LIMIT, DEFAULT_RECENT_READING_LIMIT)
            )
        )
    val recentReadingLimit: StateFlow<Int> = _recentReadingLimit.asStateFlow()
    private val _dailyUsageDays =
        MutableStateFlow(
            normalizeDailyUsageDays(
                prefs.getInt(KEY_DAILY_USAGE_DAYS, DEFAULT_DAILY_USAGE_DAYS)
            )
        )
    val dailyUsageDays: StateFlow<Int> = _dailyUsageDays.asStateFlow()
    private val _dashboardGridMode =
        MutableStateFlow(prefs.getBoolean(KEY_DASHBOARD_GRID_MODE, true))
    val dashboardGridMode: StateFlow<Boolean> = _dashboardGridMode.asStateFlow()

    fun setBiometricPaymentsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BIOMETRIC_PAYMENTS, enabled).apply()
        _biometricPaymentsEnabled.value = enabled
    }

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.wireValue).apply()
        _themeMode.value = mode
    }

    fun setThemePalette(palette: ThemePalette) {
        prefs.edit().putString(KEY_THEME_PALETTE, palette.wireValue).apply()
        _themePalette.value = palette
    }

    fun setCustomThemeHex(hex: String) {
        val normalized = normalizeHexColor(hex) ?: return
        prefs.edit().putString(KEY_CUSTOM_THEME_HEX, normalized).apply()
        _customThemeHex.value = normalized
    }

    fun setPureBlackDark(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PURE_BLACK_DARK, enabled).apply()
        _pureBlackDark.value = enabled
    }

    fun setRecentReadingLimit(limit: Int) {
        val normalized = normalizeRecentReadingLimit(limit)
        prefs.edit().putInt(KEY_RECENT_READING_LIMIT, normalized).apply()
        _recentReadingLimit.value = normalized
    }

    fun setDailyUsageDays(days: Int) {
        val normalized = normalizeDailyUsageDays(days)
        prefs.edit().putInt(KEY_DAILY_USAGE_DAYS, normalized).apply()
        _dailyUsageDays.value = normalized
    }

    fun setDashboardGridMode(gridMode: Boolean) {
        prefs.edit().putBoolean(KEY_DASHBOARD_GRID_MODE, gridMode).apply()
        _dashboardGridMode.value = gridMode
    }

    companion object {
        internal const val PREFS_NAME = "app-settings"
        private const val KEY_BIOMETRIC_PAYMENTS = "biometric_payments_enabled"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_THEME_PALETTE = "theme_palette"
        private const val KEY_CUSTOM_THEME_HEX = "custom_theme_hex"
        private const val KEY_PURE_BLACK_DARK = "pure_black_dark"
        private const val KEY_RECENT_READING_LIMIT = "recent_reading_limit"
        private const val KEY_DAILY_USAGE_DAYS = "daily_usage_days"
        private const val KEY_DASHBOARD_GRID_MODE = "dashboard_grid_mode"

        fun readAppearance(context: Context): ThemeAppearance {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return ThemeAppearance(
                mode = ThemeMode.fromWire(prefs.getString(KEY_THEME_MODE, null)),
                palette = ThemePalette.fromWire(prefs.getString(KEY_THEME_PALETTE, null)),
                customHex =
                    normalizeHexColor(prefs.getString(KEY_CUSTOM_THEME_HEX, null))
                        ?: DEFAULT_CUSTOM_THEME_HEX,
                pureBlackDark = prefs.getBoolean(KEY_PURE_BLACK_DARK, false),
            )
        }
    }
}

fun normalizeRecentReadingLimit(limit: Int): Int =
    limit.takeIf { it in RECENT_READING_LIMIT_OPTIONS } ?: DEFAULT_RECENT_READING_LIMIT

fun normalizeDailyUsageDays(days: Int): Int =
    days.takeIf { it in DAILY_USAGE_DAYS_OPTIONS } ?: DEFAULT_DAILY_USAGE_DAYS
