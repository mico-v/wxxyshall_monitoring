package com.micov.wxxyshall.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.widget.RemoteViews
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import com.micov.wxxyshall.R
import com.micov.wxxyshall.data.AppSettingsStore
import com.micov.wxxyshall.domain.ThemeAppearance
import com.micov.wxxyshall.ui.theme.resolveColorScheme

/**
 * Recolors home screen AppWidgets in place when the user changes theme mode, palette, custom HEX,
 * or pure-black dark mode, without querying the network or duplicating sensitive readings in prefs.
 */
object DormWidgetAppearance {
    const val NORMAL = "normal"
    const val WARNING = "warning"
    const val ERROR = "error"
    const val LOADING = "loading"

    private const val KEY_STATUS_ROLE_PREFIX = "status_role_"
    private const val KEY_VALUE_ROLE_PREFIX = "value_role_"
    private const val KEY_DORM_HEX_PREFIX = "dorm_hex_"

    data class Swatch(val foreground: Int, val container: Int)

    internal fun currentScheme(
        context: Context,
        appearance: ThemeAppearance = AppSettingsStore.readAppearance(context),
    ): ColorScheme {
        val systemDark =
            (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        return resolveColorScheme(context, appearance, systemDark)
    }

    internal fun swatch(
        context: Context,
        role: String,
        appearance: ThemeAppearance = AppSettingsStore.readAppearance(context),
    ): Swatch = swatch(currentScheme(context, appearance), role)

    internal fun swatch(scheme: ColorScheme, role: String): Swatch {
        val surfaceArgb = scheme.surfaceContainer.toArgb()
        val darkSurface = ColorUtils.calculateLuminance(surfaceArgb) < 0.5
        val accent =
            when (role) {
                WARNING,
                LOADING -> if (darkSurface) 0xFFEDC070.toInt() else 0xFF865918.toInt()
                ERROR -> scheme.error.toArgb()
                else -> scheme.primary.toArgb()
            }
        val container = blendOpaque(surfaceArgb, accent, 0.09f)
        val readable = ensureWcagContrast(accent, container, minRatio = 4.5)
        return Swatch(foreground = readable, container = container)
    }

    internal fun ensureWcagContrast(foreground: Int, background: Int, minRatio: Double = 4.5): Int {
        if (ColorUtils.calculateContrast(foreground, background) >= minRatio) {
            return foreground
        }
        // 0.1791 is the exact WCAG relative-luminance crossover where both WHITE and BLACK exceed 4.5:1.
        val target =
            if (ColorUtils.calculateLuminance(background) < 0.179) AndroidColor.WHITE
            else AndroidColor.BLACK
        var low = 0f
        var high = 1f
        repeat(16) {
            val mid = (low + high) * 0.5f
            if (ColorUtils.calculateContrast(blendOpaque(foreground, target, mid), background) >= minRatio) {
                high = mid
            } else {
                low = mid
            }
        }
        return blendOpaque(foreground, target, high)
    }

    private fun blendOpaque(from: Int, to: Int, ratio: Float): Int =
        ColorUtils.setAlphaComponent(ColorUtils.blendARGB(from, to, ratio), 255)

    fun applyBase(
        context: Context,
        views: RemoteViews,
        recolorRemaining: Boolean = true,
        appearance: ThemeAppearance = AppSettingsStore.readAppearance(context),
    ) {
        val scheme = currentScheme(context, appearance)
        val cardBg = scheme.surfaceContainer.toArgb()
        val primary = ensureWcagContrast(scheme.primary.toArgb(), cardBg, minRatio = 3.2)
        val titleColor = ensureWcagContrast(scheme.onSurface.toArgb(), cardBg, minRatio = 4.5)
        val mutedColor = ensureWcagContrast(scheme.onSurfaceVariant.toArgb(), cardBg, minRatio = 4.5)

        views.setInt(R.id.widget_background_tint, "setColorFilter", cardBg)
        views.setInt(R.id.widget_icon, "setColorFilter", primary)
        views.setTextColor(R.id.widget_title, titleColor)
        views.setTextColor(R.id.widget_location, mutedColor)
        views.setTextColor(R.id.widget_unit, mutedColor)
        views.setTextColor(R.id.widget_updated, mutedColor)
        views.setTextColor(R.id.widget_refresh, primary)
        applyPill(scheme, views, NORMAL)
        if (recolorRemaining) {
            views.setTextColor(R.id.widget_remaining, swatch(scheme, NORMAL).foreground)
        }
    }

    private fun applyPill(scheme: ColorScheme, views: RemoteViews, role: String) {
        val colors = swatch(scheme, role)
        views.setInt(R.id.widget_status_background, "setColorFilter", colors.container)
        views.setTextColor(R.id.widget_status, colors.foreground)
        views.setTextColor(R.id.widget_status_dot, colors.foreground)
    }

    fun setStatus(
        context: Context,
        views: RemoteViews,
        widgetId: Int,
        role: String,
        updateValueColor: Boolean = true,
        appearance: ThemeAppearance = AppSettingsStore.readAppearance(context),
    ) {
        val scheme = currentScheme(context, appearance)
        applyPill(scheme, views, role)
        val valueRole = if (role == LOADING) NORMAL else role
        if (updateValueColor) {
            val cardBg = scheme.surfaceContainer.toArgb()
            val valueColor =
                ensureWcagContrast(swatch(scheme, valueRole).foreground, cardBg, minRatio = 4.5)
            views.setTextColor(R.id.widget_remaining, valueColor)
        }
        context.getSharedPreferences(DormWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .apply {
                putString(KEY_STATUS_ROLE_PREFIX + widgetId, role)
                if (updateValueColor) {
                    putString(KEY_VALUE_ROLE_PREFIX + widgetId, valueRole)
                }
            }
            .apply()
    }

    fun setDormColorOverride(context: Context, widgetId: Int, colorHex: String?) {
        val valid = com.micov.wxxyshall.domain.normalizeHexColor(colorHex).orEmpty()
        context.getSharedPreferences(DormWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_DORM_HEX_PREFIX + widgetId, valid)
            .apply()
    }

    fun resolveWidgetAppearance(
        context: Context,
        widgetId: Int,
        baseAppearance: ThemeAppearance = AppSettingsStore.readAppearance(context),
        explicitDormHex: String? = null,
    ): ThemeAppearance {
        val storedHex =
            explicitDormHex
                ?: context
                    .getSharedPreferences(DormWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
                    .getString(KEY_DORM_HEX_PREFIX + widgetId, null)
        val validDormHex = com.micov.wxxyshall.domain.normalizeHexColor(storedHex)
        return if (validDormHex != null) {
            baseAppearance.copy(
                palette = com.micov.wxxyshall.domain.ThemePalette.CUSTOM,
                customHex = validDormHex,
            )
        } else {
            baseAppearance
        }
    }

    fun forgetWidget(context: Context, widgetId: Int) {
        context.getSharedPreferences(DormWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_STATUS_ROLE_PREFIX + widgetId)
            .remove(KEY_VALUE_ROLE_PREFIX + widgetId)
            .remove(KEY_DORM_HEX_PREFIX + widgetId)
            .remove(DormWidgetProvider.PREF_TARGET_KEY_PREFIX + widgetId)
            .apply()
    }

    internal fun recolor(
        context: Context,
        views: RemoteViews,
        widgetId: Int,
        appearance: ThemeAppearance = resolveWidgetAppearance(context, widgetId),
    ) {
        val prefs =
            context.getSharedPreferences(DormWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
        val scheme = currentScheme(context, appearance)
        val statusRole = prefs.getString(KEY_STATUS_ROLE_PREFIX + widgetId, NORMAL) ?: NORMAL
        val valueRole = prefs.getString(KEY_VALUE_ROLE_PREFIX + widgetId, NORMAL) ?: NORMAL
        applyBase(context, views, recolorRemaining = false, appearance = appearance)
        applyPill(scheme, views, statusRole)
        val cardBg = scheme.surfaceContainer.toArgb()
        val valueColor =
            ensureWcagContrast(swatch(scheme, valueRole).foreground, cardBg, minRatio = 4.5)
        views.setTextColor(R.id.widget_remaining, valueColor)
    }

    fun recolorAll(context: Context) {
        val appContext = context.applicationContext
        val manager = AppWidgetManager.getInstance(appContext)
        val ids =
            manager.getAppWidgetIds(ComponentName(appContext, DormWidgetProvider::class.java))
        val globalAppearance = AppSettingsStore.readAppearance(appContext)
        for (id in ids) {
            val patch = RemoteViews(appContext.packageName, R.layout.widget_dorm_balance)
            recolor(
                appContext,
                patch,
                id,
                resolveWidgetAppearance(appContext, id, globalAppearance),
            )
            manager.partiallyUpdateAppWidget(id, patch)
        }
    }
}
