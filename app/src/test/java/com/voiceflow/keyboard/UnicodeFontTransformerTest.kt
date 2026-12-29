package com.voiceflow.keyboard

import com.voiceflow.keyboard.ime.UnicodeFontStyle
import com.voiceflow.keyboard.ime.UnicodeFontTransformer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UnicodeFontTransformerTest {

    @Test
    fun normalStyleReturnsInputUnchanged() {
        val sample = "Hello 123 नमस्ते 🙏 https://example.com/test"
        assertEquals(sample, UnicodeFontTransformer.transform(sample, UnicodeFontStyle.NORMAL))
    }

    @Test
    fun fromKeyFallsBackToNormalForUnknownOrNull() {
        assertEquals(UnicodeFontStyle.NORMAL, UnicodeFontStyle.fromKey(null))
        assertEquals(UnicodeFontStyle.NORMAL, UnicodeFontStyle.fromKey("unknown_style"))
        assertEquals(UnicodeFontStyle.BOLD_ITALIC, UnicodeFontStyle.fromKey("bold_italic"))
        assertEquals(UnicodeFontStyle.STRUCK, UnicodeFontStyle.fromKey("STRUCK"))
    }

    @Test
    fun allElevenStylesTransformLatinLettersWithoutCrashing() {
        assertEquals(11, UnicodeFontStyle.entries.size)
        val input = "AaBbZz"
        for (style in UnicodeFontStyle.entries) {
            val out = UnicodeFontTransformer.transform(input, style)
            if (style == UnicodeFontStyle.NORMAL) {
                assertEquals(input, out)
            } else {
                assertNotEquals("Style $style should transform ASCII text", input, out)
                assertTrue("Style $style produced empty text", out.isNotBlank())
            }
        }
    }

    @Test
    fun boldItalicScriptMonospaceCircledStruckWideTransformAccurately() {
        assertEquals("𝐇𝐞𝐥𝐥𝐨 𝟏𝟐𝟑", UnicodeFontTransformer.transform("Hello 123", UnicodeFontStyle.BOLD))
        assertEquals("ℎ𝑖", UnicodeFontTransformer.transform("hi", UnicodeFontStyle.ITALIC)) // U+210E hole check
        assertEquals("𝑩𝒐𝒍𝒅 𝟗", UnicodeFontTransformer.transform("Bold 9", UnicodeFontStyle.BOLD_ITALIC))
        assertEquals("𝓢𝓬𝓻𝓲𝓹𝓽 𝟎", UnicodeFontTransformer.transform("Script 0", UnicodeFontStyle.SCRIPT))
        assertEquals("𝙼𝚘𝚗𝚘 𝟺𝟸", UnicodeFontTransformer.transform("Mono 42", UnicodeFontStyle.MONOSPACE))
        assertEquals("Ⓐⓐ⓪①⑨", UnicodeFontTransformer.transform("Aa019", UnicodeFontStyle.CIRCLED))
        assertEquals("𝔸𝕒𝟘𝟙𝟡", UnicodeFontTransformer.transform("Aa019", UnicodeFontStyle.STRUCK))
        assertEquals("Ｗｉｄｅ ０９", UnicodeFontTransformer.transform("Wide 09", UnicodeFontStyle.WIDE))
    }

    @Test
    fun gothicAndStruckUseStandardBmpExceptionCodepoints() {
        val gothic = UnicodeFontTransformer.transform("CHIRZ", UnicodeFontStyle.GOTHIC)
        assertEquals("\u212D\u210C\u2111\u211C\u2128", gothic)

        val struck = UnicodeFontTransformer.transform("CHNPQRZ", UnicodeFontStyle.STRUCK)
        assertEquals("\u2102\u210D\u2115\u2119\u211A\u211D\u2124", struck)
    }

    @Test
    fun smallCapsTransformsLowercaseAndKeepsUppercase() {
        assertEquals("Sᴍᴀʟʟ Cᴀᴘs 123", UnicodeFontTransformer.transform("Small Caps 123", UnicodeFontStyle.SMALL_CAPS))
    }

    @Test
    fun devanagariEmojisAndUrlsAreCompletelyPreserved() {
        val input = "Namaste नमस्ते! तुम्ही आत्ता कुठे आहात? Check https://example.com/Path123 and www.vaaniflow.app/docs 🙏🔥"
        val expectedTransformed = "𝐍𝐚𝐦𝐚𝐬𝐭𝐞 नमस्ते! तुम्ही आत्ता कुठे आहात? 𝐂𝐡𝐞𝐜𝐤 https://example.com/Path123 𝐚𝐧𝐝 www.vaaniflow.app/docs 🙏🔥"
        assertEquals(expectedTransformed, UnicodeFontTransformer.transform(input, UnicodeFontStyle.BOLD))

        // Verify pure Devanagari is strictly identical under every single font style.
        val marathi = "तुम्ही आत्ता कुठे आहात? नमस्कार!"
        for (style in UnicodeFontStyle.entries) {
            assertEquals(marathi, UnicodeFontTransformer.transform(marathi, style))
        }
    }
}
