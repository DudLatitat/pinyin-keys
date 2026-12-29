package com.pinyinkeys.ime

/**
 * Pure-Kotlin, on-device extractor for 2FA / verification codes from notification text.
 * Requires strong OTP context keywords (English or Chinese) so ordinary numbers like
 * prices, timestamps, or phone numbers are never falsely captured.
 */
object OtpExtractor {
    private val KEYWORD = Regex(
        """(?i)\b(code|verification|verify|otp|passcode|one[- ]time|2fa|mfa|pin|token|confirm(?:ation)?|sign[- ]?in|log[- ]?in|auth(?:entication)?|security)\b|验证码|校验码|动态码|安全码|确认码|登录码|一次性密码""",
    )

    // Prefixed codes like "G-482910" or "C-123456".
    private val PREFIXED = Regex("""\b[A-Za-z]-(\d{4,8})\b""")

    // Grouped 6- or 8-digit codes like "482-910", "482 910", "1234-5678" (not 10-digit phone numbers).
    private val GROUPED_6 = Regex("""(?<![\d:.$£€¥+#-])(\d{3})[-\s](\d{3})(?![\d-])""")
    private val GROUPED_8 = Regex("""(?<![\d:.$£€¥+#-])(\d{4})[-\s](\d{4})(?![\d-])""")

    // Contiguous 4–8 digit codes, avoiding currency, decimals, timestamps, percentages, and phone numbers.
    private val CONTIGUOUS = Regex("""(?<![\d:.$£€¥+#/-])(\d{4,8})(?![\d:%/-]|\.\d|\s*(?:am|pm)\b)""", RegexOption.IGNORE_CASE)

    /**
     * Extracts a verification code from notification text fields, or null if the message
     * does not look like a verification/OTP notification.
     */
    fun extract(vararg parts: CharSequence?): String? {
        val combined = parts.mapNotNull { it?.toString()?.trim()?.takeIf(String::isNotEmpty) }
            .joinToString("\n")
        if (combined.isEmpty() || combined.length > 2000) return null
        val kwMatch = KEYWORD.find(combined) ?: return null
        val kwCenter = (kwMatch.range.first + kwMatch.range.last) / 2

        // 1. Explicit prefixed code (e.g. G-482910) is highest confidence.
        PREFIXED.find(combined)?.let { return it.groupValues[1] }

        data class Candidate(val digits: String, val pos: Int, val bonus: Int)
        val candidates = ArrayList<Candidate>()

        GROUPED_6.findAll(combined).forEach { m ->
            candidates += Candidate(m.groupValues[1] + m.groupValues[2], m.range.first, bonus = 40)
        }
        GROUPED_8.findAll(combined).forEach { m ->
            candidates += Candidate(m.groupValues[1] + m.groupValues[2], m.range.first, bonus = 30)
        }
        CONTIGUOUS.findAll(combined).forEach { m ->
            val d = m.groupValues[1]
            // Penalize likely calendar years (e.g. 2026) when a better code exists.
            val looksLikeYear = d.length == 4 && (d.toIntOrNull() in 1990..2035)
            val lenBonus = when (d.length) {
                6 -> 35
                5, 7, 8 -> 20
                4 -> if (looksLikeYear) -40 else 10
                else -> 0
            }
            candidates += Candidate(d, m.range.first, bonus = lenBonus)
        }

        if (candidates.isEmpty()) return null
        // Pick the best candidate: prefer 6-digit / grouped codes and closest to the keyword.
        return candidates.maxByOrNull { c ->
            val dist = kotlin.math.abs(c.pos - kwCenter).coerceAtMost(200)
            c.bonus * 4 - dist
        }?.digits
    }
}
