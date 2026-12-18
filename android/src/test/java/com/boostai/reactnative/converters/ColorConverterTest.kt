// Plain JVM. ColorConverter parses hex itself (no android.graphics.Color); only the warning for an
// invalid colour goes through android.util.Log, which is stubbed (testutil/BridgeFixtures.kt).
//
// Contract: the JS colour format is CSS order on both platforms — `#RRGGBB`, or `#RRGGBBAA` when the
// colour is not fully opaque; `#RGB`/`#RGBA` shorthands are accepted on input. Android's own
// `#AARRGGBB` order never crosses the bridge. An unparseable colour yields null plus a warning
// (same degradation as the SDK's HexColorSerializer), it never throws.
package com.boostai.reactnative.converters

import com.boostai.reactnative.testutil.stubAndroidLog
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ColorConverterTest {

    private lateinit var logs: MutableList<String>

    @Before
    fun setUp() {
        logs = stubAndroidLog()
    }

    @After
    fun tearDown() = unmockkAll()

    @Test
    fun hexToColorInt_nullOrBlank_isNull_withoutWarning() {
        assertNull(ColorConverter.hexToColorInt(null))
        assertNull(ColorConverter.hexToColorInt(""))
        assertNull(ColorConverter.hexToColorInt("   "))
        assertTrue(logs.isEmpty())
    }

    @Test
    fun hexToColorInt_sixDigit_isOpaque_caseInsensitive_trimmed() {
        assertEquals(0xFFFF5733.toInt(), ColorConverter.hexToColorInt("#FF5733"))
        assertEquals(0xFFFF5733.toInt(), ColorConverter.hexToColorInt("#ff5733"))
        assertEquals(0xFFFF5733.toInt(), ColorConverter.hexToColorInt("  #FF5733 "))
    }

    @Test
    fun hexToColorInt_eightDigit_isCssOrderRRGGBBAA() {
        // #112233 at 50% alpha
        assertEquals(0x80112233.toInt(), ColorConverter.hexToColorInt("#11223380"))
        assertEquals(0x00FFFFFF, ColorConverter.hexToColorInt("#FFFFFF00"))
    }

    @Test
    fun hexToColorInt_cssShorthand_isExpanded() {
        assertEquals(0xFFFFFFFF.toInt(), ColorConverter.hexToColorInt("#fff"))
        // #RGBA: #0f08 -> #00ff0088 -> alpha 0x88
        assertEquals(0x8800FF00.toInt(), ColorConverter.hexToColorInt("#0f08"))
    }

    @Test
    fun hexToColorInt_invalid_isNull_withWarning_notThrow() {
        val bad = listOf("rgb(1,2,3)", "#12345", "not-a-color", "#GGGGGG", "FF5733", "#1234567", "#")
        bad.forEach { assertNull("expected null for '$it'", ColorConverter.hexToColorInt(it)) }
        assertEquals(bad.size, logs.size)
        assertTrue(logs.all { it.startsWith("BoostAIColorConverter: ") })
        assertTrue(logs[0].contains("rgb(1,2,3)"))
    }

    @Test
    fun colorIntToHex_opaqueIsRRGGBB_translucentIsRRGGBBAA_uppercase() {
        assertEquals("#FF5733", ColorConverter.colorIntToHex(0xFFFF5733.toInt()))
        assertEquals("#11223380", ColorConverter.colorIntToHex(0x80112233.toInt()))
        assertEquals("#00000000", ColorConverter.colorIntToHex(0))
        assertEquals("#ABCDEF", ColorConverter.colorIntToHex(0xFFabcdef.toInt()))
        assertNull(ColorConverter.colorIntToHex(null))
    }

    @Test
    fun canonicalJsFormat_roundTripsStringIdentical() {
        listOf("#000000", "#FFFFFF", "#11223380", "#ABCDEF", "#FFFFFF00", "#00000001").forEach { hex ->
            assertEquals(hex, ColorConverter.colorIntToHex(ColorConverter.hexToColorInt(hex)))
        }
    }

    @Test
    fun nonCanonicalInput_isNormalisedOnReadBack() {
        // Opaque 8-digit input comes back as 6 digits; shorthand and lowercase are expanded/uppercased.
        assertEquals("#112233", ColorConverter.colorIntToHex(ColorConverter.hexToColorInt("#112233FF")))
        assertEquals("#FFFFFF", ColorConverter.colorIntToHex(ColorConverter.hexToColorInt("#fff")))
        assertEquals("#00FF0088", ColorConverter.colorIntToHex(ColorConverter.hexToColorInt("#0f08")))
    }
}
