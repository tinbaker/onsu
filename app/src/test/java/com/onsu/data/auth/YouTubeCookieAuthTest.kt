package com.onsu.data.auth

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `looksAuthenticated` decides whether a captured cookie is worth storing. Getting it
 * wrong in the permissive direction is the bad one: an anonymous visitor cookie saved
 * as a "login" makes the app claim a connection that does not personalise anything,
 * and the user has no way to tell.
 */
class YouTubeCookieAuthTest {

    @Test
    fun `sapisid makes a cookie authenticated`() {
        assertTrue(
            YouTubeCredentialStore.looksAuthenticated(
                "VISITOR_INFO1_LIVE=x; SAPISID=abc; __Secure-3PSID=y"
            )
        )
    }

    @Test
    fun `sid alone makes a cookie authenticated`() {
        // Older web sessions expose SID without SAPISID.
        assertTrue(YouTubeCredentialStore.looksAuthenticated("SID=abc; HSID=def"))
    }

    @Test
    fun `anonymous visitor cookie is rejected`() {
        assertFalse(
            YouTubeCredentialStore.looksAuthenticated(
                "VISITOR_INFO1_LIVE=abc; YSC=def; PREF=tz=Asia.Ho_Chi_Minh"
            )
        )
    }

    @Test
    fun `blank and garbage are rejected`() {
        assertFalse(YouTubeCredentialStore.looksAuthenticated(""))
        assertFalse(YouTubeCredentialStore.looksAuthenticated("   "))
        assertFalse(YouTubeCredentialStore.looksAuthenticated("not a cookie header"))
    }

    /**
     * A half-finished login can leave `SAPISID=` with no value. Treating that as a
     * login would store a session that authenticates nothing.
     */
    @Test
    fun `empty sapisid value is not a login`() {
        assertFalse(YouTubeCredentialStore.looksAuthenticated("SAPISID=; SID="))
    }

    /**
     * `__Secure-3PSID` must not be mistaken for `SID` — the check has to compare the
     * whole cookie name, not a substring.
     */
    @Test
    fun `prefixed cookie names are not matched as sid`() {
        assertFalse(
            YouTubeCredentialStore.looksAuthenticated("__Secure-3PSID=abc; __Secure-1PAPISID=def")
        )
    }

    @Test
    fun `names are matched case sensitively`() {
        // YouTube always emits upper case; a lower-case lookalike is not the real cookie.
        assertFalse(YouTubeCredentialStore.looksAuthenticated("sapisid=abc"))
    }
}
