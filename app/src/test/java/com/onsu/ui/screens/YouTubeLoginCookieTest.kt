package com.onsu.ui.screens

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Hai quyết định trong màn đăng nhập quyết định người dùng có phải gõ lại mật khẩu hay
 * không: khi nào cookie được coi là "có tài khoản", và khi nào thì không nên điền sẵn
 * email. Cả hai đều là logic thuần chuỗi — khoá lại ở đây.
 */
class YouTubeLoginCookieTest {

    @Test
    fun `SAPISID means a real account`() {
        assertTrue(hasAccountCookie("VISITOR_INFO1_LIVE=abc; SAPISID=secret_value"))
    }

    @Test
    fun `SID also means a real account`() {
        assertTrue(hasAccountCookie("SID=abc123; PREF=xyz"))
    }

    @Test
    fun `anonymous session cookie is not an account`() {
        // Đây đúng là cookie mà YouTube cấp cho khách: có VISITOR_INFO1_LIVE nhưng
        // không có SAPISID/SID. Coi nó là "đã đăng nhập" sẽ khiến màn hình tự đóng
        // mà app không có tài khoản nào.
        assertFalse(hasAccountCookie("VISITOR_INFO1_LIVE=abc; PREF=f6=400"))
    }

    @Test
    fun `blank cookie is not an account`() {
        assertFalse(hasAccountCookie(""))
        assertFalse(hasAccountCookie("   "))
    }

    @Test
    fun `empty value for SAPISID is not an account`() {
        // `SAPISID=` (rỗng) là dấu hiệu cookie đã bị xoá giá trị, không phải tài khoản.
        assertFalse(hasAccountCookie("SAPISID=; SID="))
    }

    @Test
    fun `name matching is exact so a lookalike does not count`() {
        // "XSAPISID" không phải SAPISID — nếu so bằng contains() thì đây là lỗi bảo mật.
        assertFalse(hasAccountCookie("XSAPISID=value; MY_SID=value"))
    }
}
