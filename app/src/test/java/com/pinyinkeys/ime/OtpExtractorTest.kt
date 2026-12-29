package com.pinyinkeys.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OtpExtractorTest {

    @Test fun extractsStandardEnglishAndPrefixedCodes() {
        assertEquals("482910", OtpExtractor.extract("Your verification code is 482910."))
        assertEquals("619042", OtpExtractor.extract("Google", "G-619042 is your Google verification code."))
        assertEquals("738291", OtpExtractor.extract("Bank Alert", "Use one-time passcode 738-291 to sign in."))
        assertEquals("551098", OtpExtractor.extract("Security", "Your 2FA code: 551 098 (expires in 10 min)"))
        assertEquals("4920", OtpExtractor.extract("Login PIN: 4920"))
    }

    @Test fun extractsChineseVerificationCodes() {
        assertEquals("849201", OtpExtractor.extract("【微信】您的验证码是849201，5分钟内有效。"))
        assertEquals("305918", OtpExtractor.extract("支付宝", "校验码：305918，请勿泄露给他人"))
        assertEquals("192837", OtpExtractor.extract("登录动态码 192837"))
    }

    @Test fun prefersActualCodeOverYearOrDuration() {
        assertEquals(
            "918273",
            OtpExtractor.extract("Notice 2026", "Your verification code is 918273. Valid for 10 minutes."),
        )
    }

    @Test fun ignoresOrdinaryMessagesPricesTimesAndPhoneNumbers() {
        assertNull(OtpExtractor.extract("Mom", "See you at 1030 tonight!"))
        assertNull(OtpExtractor.extract("Receipt", "Total paid: \$1299 at 14:22"))
        assertNull(OtpExtractor.extract("Calendar", "Meeting in room 4820 tomorrow"))
        assertNull(OtpExtractor.extract("Missed call", "Call back 555-123-4567"))
        assertNull(OtpExtractor.extract("", null))
    }
}
