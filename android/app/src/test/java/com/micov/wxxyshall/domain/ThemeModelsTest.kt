package com.micov.wxxyshall.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class ThemeModelsTest {
    @Test
    fun normalizeHexColorAcceptsValidSixDigitHexAndRejectsInvalidInputs() {
        assertEquals("0B6B4F", normalizeHexColor("#0b6b4f"))
        assertEquals("AABBCC", normalizeHexColor("  aabbcc "))
        assertEquals("FFFFFF", normalizeHexColor("#FFFFFF"))
        assertEquals("000000", normalizeHexColor("000000"))

        assertNull(normalizeHexColor(null))
        assertNull(normalizeHexColor(""))
        assertNull(normalizeHexColor("#FFF"))
        assertNull(normalizeHexColor("#12345G"))
        assertNull(normalizeHexColor("FF00FF00"))
    }

    @Test
    fun themeModeAndPaletteRoundTripAndDefaultGracefully() {
        ThemeMode.entries.forEach { mode ->
            assertEquals(mode, ThemeMode.fromWire(mode.wireValue))
        }
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromWire(null))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromWire("unknown"))

        ThemePalette.entries.forEach { palette ->
            assertEquals(palette, ThemePalette.fromWire(palette.wireValue))
        }
        assertEquals(ThemePalette.EMERALD, ThemePalette.fromWire(null))
        assertEquals(ThemePalette.EMERALD, ThemePalette.fromWire("legacy"))

        val defaultAppearance = ThemeAppearance()
        assertEquals(ThemeMode.SYSTEM, defaultAppearance.mode)
        assertEquals(ThemePalette.EMERALD, defaultAppearance.palette)
        assertEquals(DEFAULT_CUSTOM_THEME_HEX, defaultAppearance.customHex)
        assertFalse(defaultAppearance.pureBlackDark)
    }
}
