package com.voiceflow.keyboard.ime

/**
 * Stylish Unicode font styles that transform Latin letters (A-Z, a-z) and digits (0-9)
 * directly in committed text while leaving Devanagari (Hindi/Marathi), emojis, punctuation,
 * and URLs completely untouched.
 */
enum class UnicodeFontStyle(
    val key: String,
    val previewLabel: String
) {
    NORMAL("normal", "Normal"),
    BOLD("bold", "𝐁𝐨𝐥𝐝"),
    ITALIC("italic", "𝐼𝑡𝑎𝑙𝑖𝑐"),
    BOLD_ITALIC("bold_italic", "𝑩𝒐𝒍𝒅 𝑰𝒕𝒂𝒍𝒊𝒄"),
    SCRIPT("script", "𝓢𝓬𝓻𝓲𝓹𝓽"),
    GOTHIC("gothic", "𝔊𝔬𝔱𝔥𝔦𝔠"),
    MONOSPACE("monospace", "𝙼𝚘𝚗𝚘𝚜𝚙𝚊𝚌𝚎"),
    CIRCLED("circled", "Ⓒⓘⓡⓒⓛⓔⓓ"),
    SMALL_CAPS("small_caps", "Sᴍᴀʟʟ Cᴀᴘs"),
    STRUCK("struck", "𝕊𝕥𝕣𝕦𝕔𝕜"),
    WIDE("wide", "Ｗｉｄｅ");

    companion object {
        fun fromKey(key: String?): UnicodeFontStyle =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: NORMAL
    }
}

object UnicodeFontTransformer {

    private val URL_REGEX = Regex("""https?://\S+|www\.\S+""", RegexOption.IGNORE_CASE)

    private val SMALL_CAPS_MAP: Map<Char, String> = mapOf(
        'a' to "ᴀ", 'b' to "ʙ", 'c' to "ᴄ", 'd' to "ᴅ", 'e' to "ᴇ",
        'f' to "ғ", 'g' to "ɢ", 'h' to "ʜ", 'i' to "ɪ", 'j' to "ᴊ",
        'k' to "ᴋ", 'l' to "ʟ", 'm' to "ᴍ", 'n' to "ɴ", 'o' to "ᴏ",
        'p' to "ᴘ", 'q' to "ǫ", 'r' to "ʀ", 's' to "s", 't' to "ᴛ",
        'u' to "ᴜ", 'v' to "ᴠ", 'w' to "ᴡ", 'x' to "x", 'y' to "ʏ",
        'z' to "ᴢ"
    )

    fun transform(input: String, style: UnicodeFontStyle): String {
        if (style == UnicodeFontStyle.NORMAL || input.isEmpty()) return input

        // Preserve URLs intact while transforming surrounding Latin text.
        val matches = URL_REGEX.findAll(input).toList()
        if (matches.isEmpty()) {
            return transformSegment(input, style)
        }

        val result = StringBuilder(input.length + 16)
        var cursor = 0
        for (match in matches) {
            if (match.range.first > cursor) {
                result.append(transformSegment(input.substring(cursor, match.range.first), style))
            }
            result.append(match.value)
            cursor = match.range.last + 1
        }
        if (cursor < input.length) {
            result.append(transformSegment(input.substring(cursor), style))
        }
        return result.toString()
    }

    private fun transformSegment(segment: String, style: UnicodeFontStyle): String {
        val sb = StringBuilder(segment.length * 2)
        var i = 0
        while (i < segment.length) {
            val cp = segment.codePointAt(i)
            val charCount = Character.charCount(cp)
            if (charCount == 1) {
                val ch = segment[i]
                sb.append(mapChar(ch, style))
            } else {
                // Keep emojis and supplementary Unicode characters completely untouched.
                sb.appendCodePoint(cp)
            }
            i += charCount
        }
        return sb.toString()
    }

    private fun mapChar(ch: Char, style: UnicodeFontStyle): String {
        // Leave Devanagari and all non-ASCII characters strictly untouched.
        if (ch.code > 0x7F) return ch.toString()

        return when (style) {
            UnicodeFontStyle.NORMAL -> ch.toString()
            UnicodeFontStyle.BOLD -> when (ch) {
                in 'A'..'Z' -> cp(0x1D400 + (ch - 'A'))
                in 'a'..'z' -> cp(0x1D41A + (ch - 'a'))
                in '0'..'9' -> cp(0x1D7CE + (ch - '0'))
                else -> ch.toString()
            }
            UnicodeFontStyle.ITALIC -> when (ch) {
                in 'A'..'Z' -> cp(0x1D434 + (ch - 'A'))
                'h' -> cp(0x210E) // Planck constant fills italic 'h' hole in Unicode
                in 'a'..'z' -> cp(0x1D44E + (ch - 'a'))
                else -> ch.toString()
            }
            UnicodeFontStyle.BOLD_ITALIC -> when (ch) {
                in 'A'..'Z' -> cp(0x1D468 + (ch - 'A'))
                in 'a'..'z' -> cp(0x1D482 + (ch - 'a'))
                in '0'..'9' -> cp(0x1D7CE + (ch - '0'))
                else -> ch.toString()
            }
            UnicodeFontStyle.SCRIPT -> when (ch) {
                // Mathematical Bold Script is fully contiguous without BMP holes.
                in 'A'..'Z' -> cp(0x1D4D0 + (ch - 'A'))
                in 'a'..'z' -> cp(0x1D4EA + (ch - 'a'))
                in '0'..'9' -> cp(0x1D7CE + (ch - '0'))
                else -> ch.toString()
            }
            UnicodeFontStyle.GOTHIC -> when (ch) {
                'C' -> cp(0x212D)
                'H' -> cp(0x210C)
                'I' -> cp(0x2111)
                'R' -> cp(0x211C)
                'Z' -> cp(0x2128)
                in 'A'..'Z' -> cp(0x1D504 + (ch - 'A'))
                in 'a'..'z' -> cp(0x1D51E + (ch - 'a'))
                else -> ch.toString()
            }
            UnicodeFontStyle.MONOSPACE -> when (ch) {
                in 'A'..'Z' -> cp(0x1D670 + (ch - 'A'))
                in 'a'..'z' -> cp(0x1D68A + (ch - 'a'))
                in '0'..'9' -> cp(0x1D7F6 + (ch - '0'))
                else -> ch.toString()
            }
            UnicodeFontStyle.CIRCLED -> when (ch) {
                in 'A'..'Z' -> cp(0x24B6 + (ch - 'A'))
                in 'a'..'z' -> cp(0x24D0 + (ch - 'a'))
                '0' -> cp(0x24EA)
                in '1'..'9' -> cp(0x2460 + (ch - '1'))
                else -> ch.toString()
            }
            UnicodeFontStyle.SMALL_CAPS -> when (ch) {
                in 'a'..'z' -> SMALL_CAPS_MAP[ch] ?: ch.toString()
                else -> ch.toString()
            }
            UnicodeFontStyle.STRUCK -> when (ch) {
                'C' -> cp(0x2102)
                'H' -> cp(0x210D)
                'N' -> cp(0x2115)
                'P' -> cp(0x2119)
                'Q' -> cp(0x211A)
                'R' -> cp(0x211D)
                'Z' -> cp(0x2124)
                in 'A'..'Z' -> cp(0x1D538 + (ch - 'A'))
                in 'a'..'z' -> cp(0x1D552 + (ch - 'a'))
                in '0'..'9' -> cp(0x1D7D8 + (ch - '0'))
                else -> ch.toString()
            }
            UnicodeFontStyle.WIDE -> when (ch) {
                in 'A'..'Z' -> cp(0xFF21 + (ch - 'A'))
                in 'a'..'z' -> cp(0xFF41 + (ch - 'a'))
                in '0'..'9' -> cp(0xFF10 + (ch - '0'))
                else -> ch.toString()
            }
        }
    }

    private fun cp(codePoint: Int): String = String(Character.toChars(codePoint))
}
