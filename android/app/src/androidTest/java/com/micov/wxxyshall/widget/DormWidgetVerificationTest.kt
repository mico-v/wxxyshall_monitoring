package com.micov.wxxyshall.widget

import android.view.View
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.micov.wxxyshall.R
import com.micov.wxxyshall.domain.Reading
import com.micov.wxxyshall.domain.Target
import com.micov.wxxyshall.domain.ThemeAppearance
import com.micov.wxxyshall.domain.ThemeMode
import com.micov.wxxyshall.domain.ThemePalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DormWidgetVerificationTest {
    @Test
    fun widgetSwatchesMeetWcagContrastAcrossAllPalettesAndExtremeCustomColors() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val appearances =
            buildList {
                for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
                    for (pureBlack in listOf(false, true)) {
                        if (pureBlack && mode != ThemeMode.DARK) continue
                        for (palette in ThemePalette.entries) {
                            if (palette == ThemePalette.CUSTOM) continue
                            add(ThemeAppearance(mode = mode, palette = palette, pureBlackDark = pureBlack))
                        }
                        for (extremeHex in listOf("FFFFFF", "000000", "FFFF00", "00FF00", "FF00FF")) {
                            add(
                                ThemeAppearance(
                                    mode = mode,
                                    palette = ThemePalette.CUSTOM,
                                    customHex = extremeHex,
                                    pureBlackDark = pureBlack,
                                )
                            )
                        }
                    }
                }
            }
        val roles =
            listOf(
                DormWidgetAppearance.NORMAL,
                DormWidgetAppearance.WARNING,
                DormWidgetAppearance.ERROR,
                DormWidgetAppearance.LOADING,
            )

        for (appearance in appearances) {
            val scheme = DormWidgetAppearance.currentScheme(context, appearance)
            if (appearance.mode == ThemeMode.DARK && appearance.pureBlackDark) {
                assertEquals(Color.Black, scheme.background)
                assertEquals(Color.Black, scheme.surface)
            }
            val cardBg = scheme.surfaceContainer.toArgb()
            for (role in roles) {
                val swatch = DormWidgetAppearance.swatch(scheme, role)
                val pillContrast = ColorUtils.calculateContrast(swatch.foreground, swatch.container)
                assertTrue(
                    "Pill contrast $pillContrast < 4.5 for $appearance / $role",
                    pillContrast >= 4.5,
                )
                val cardValueColor =
                    DormWidgetAppearance.ensureWcagContrast(swatch.foreground, cardBg, minRatio = 4.5)
                val cardContrast = ColorUtils.calculateContrast(cardValueColor, cardBg)
                assertTrue(
                    "Card value contrast $cardContrast < 4.5 for $appearance / $role",
                    cardContrast >= 4.5,
                )
            }
        }
    }

    @Test
    fun offscreenRemoteViewsRenderLocalBalanceAndPreserveContentOnThemeRecolor() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val widgetId = 98_765
        val target =
            Target(
                key = "石湖校区|6号楼|302",
                campus = "石湖校区",
                building = "6号楼",
                room = "302",
                label = "主卧302",
                lowBalanceThreshold = 15.0,
            )
        val lowReading =
            Reading(
                surplusCharge = 8.45,
                show = emptyMap(),
                raw = emptyMap(),
                epoch = 1_765_000_000L,
            )
        val lightAppearance =
            ThemeAppearance(mode = ThemeMode.LIGHT, palette = ThemePalette.EMERALD)
        val darkOledAppearance =
            ThemeAppearance(
                mode = ThemeMode.DARK,
                palette = ThemePalette.ROSE,
                pureBlackDark = true,
            )

        try {
            instrumentation.runOnMainSync {
                val host = FrameLayout(context)
                val roomViews =
                    DormWidgetUpdater.buildRoomViews(
                        context = context,
                        widgetId = widgetId,
                        target = target,
                        latest = lowReading,
                        estimatedDaysLeft = 2.6,
                        nowEpochSec = 1_765_000_600L,
                        appearance = lightAppearance,
                    )
                val inflated = roomViews.apply(context, host)
                val titleView = inflated.findViewById<TextView>(R.id.widget_title)
                val locationView = inflated.findViewById<TextView>(R.id.widget_location)
                val remainingView = inflated.findViewById<TextView>(R.id.widget_remaining)
                val unitView = inflated.findViewById<TextView>(R.id.widget_unit)
                val statusView = inflated.findViewById<TextView>(R.id.widget_status)
                val updatedView = inflated.findViewById<TextView>(R.id.widget_updated)

                assertEquals("主卧302", titleView.text.toString())
                assertEquals("石湖校区 · 6号楼 302", locationView.text.toString())
                assertEquals("8.45", remainingView.text.toString())
                assertEquals(View.VISIBLE, unitView.visibility)
                assertEquals("余额偏低", statusView.text.toString())
                assertTrue(updatedView.text.toString().contains("约剩 3 天"))

                val lightTitleColor = titleView.currentTextColor

                val patch = RemoteViews(context.packageName, R.layout.widget_dorm_balance)
                DormWidgetAppearance.recolor(context, patch, widgetId, darkOledAppearance)
                patch.reapply(context, inflated)

                assertEquals("8.45", remainingView.text.toString())
                assertEquals("余额偏低", statusView.text.toString())
                assertNotEquals(lightTitleColor, titleView.currentTextColor)

                val emptyViews = DormWidgetUpdater.buildEmptyViews(context, widgetId, lightAppearance)
                val emptyInflated = emptyViews.apply(context, host)
                assertEquals("未配置", emptyInflated.findViewById<TextView>(R.id.widget_status).text.toString())
                assertEquals(
                    View.GONE,
                    emptyInflated.findViewById<TextView>(R.id.widget_unit).visibility,
                )
            }
        } finally {
            DormWidgetAppearance.forgetWidget(context, widgetId)
        }
    }
}
