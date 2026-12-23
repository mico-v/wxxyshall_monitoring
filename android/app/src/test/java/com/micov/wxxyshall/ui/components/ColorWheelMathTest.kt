package com.micov.wxxyshall.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorWheelMathTest {
    @Test
    fun hsvAndHexConversionsRoundTripAccurately() {
        val samples = listOf("0B6B4F", "315E8A", "9A6579", "FF0000", "00FF00", "0000FF", "FFFFFF", "222222")
        for (hex in samples) {
            val orig = hex6ToArgb(hex)
            val hsv = argbToHsv(orig)
            val rebuilt = hsvToArgb(hsv[0], hsv[1], hsv[2])
            val dr = kotlin.math.abs(((orig ushr 16) and 0xFF) - ((rebuilt ushr 16) and 0xFF))
            val dg = kotlin.math.abs(((orig ushr 8) and 0xFF) - ((rebuilt ushr 8) and 0xFF))
            val db = kotlin.math.abs((orig and 0xFF) - (rebuilt and 0xFF))
            assertTrue("Channel drift too large for $hex: ($dr, $dg, $db)", dr <= 1 && dg <= 1 && db <= 1)
            assertEquals(6, argbToHex6(rebuilt).length)
        }
    }
}
