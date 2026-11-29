package com.onsu.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest

/**
 * These three helpers are the whole authentication surface of the app, so they are
 * pinned down here. All pure string/crypto logic — no Android, no network.
 */
class YouTubeAuthHeadersTest {

    // ---- mergeCookies ----

    @Test
    fun `account cookies win over session cookies with the same name`() {
        val merged = YouTubeMusicSource.mergeCookies(
            accountCookie = "SAPISID=account_secret; SID=account_sid",
            sessionCookie = "VISITOR_INFO1_LIVE=visitor123; SAPISID=anonymous"
        )

        assertTrue(merged.contains("SAPISID=account_secret"))
        // The anonymous SAPISID must be dropped, not appended after the real one.
        assertFalse(merged.contains("SAPISID=anonymous"))
        // Session-only cookies still survive.
        assertTrue(merged.contains("VISITOR_INFO1_LIVE=visitor123"))
    }

    @Test
    fun `no account cookie means the session cookie is used unchanged`() {
        val merged = YouTubeMusicSource.mergeCookies(null, "A=1; B=2")

        assertEquals("A=1; B=2", merged)
    }

    @Test
    fun `no session cookie means the account cookie is used unchanged`() {
        val merged = YouTubeMusicSource.mergeCookies("SAPISID=secret", null)

        assertEquals("SAPISID=secret", merged)
    }

    @Test
    fun `both empty yields empty`() {
        assertEquals("", YouTubeMusicSource.mergeCookies(null, null))
        assertEquals("", YouTubeMusicSource.mergeCookies("", ""))
    }

    @Test
    fun `stray whitespace and empty segments do not produce empty cookie pairs`() {
        val merged = YouTubeMusicSource.mergeCookies(" SAPISID=secret ;; ", " ; VISITOR=1 ; ")

        assertFalse(merged.contains(";;"))
        assertFalse(merged.startsWith(";"))
        assertFalse(merged.endsWith(";"))
        assertTrue(merged.contains("SAPISID=secret"))
        assertTrue(merged.contains("VISITOR=1"))
    }

    // ---- sapisidHash ----

    @Test
    fun `sapisid hash has the expected shape`() {
        val hash = YouTubeMusicSource.sapisidHash(
            "SAPISID=abc123; SID=def",
            "https://music.youtube.com"
        )

        requireNotNull(hash)
        assertTrue(hash.startsWith("SAPISIDHASH "))
        // "<timestamp>_<40 hex chars>"
        val payload = hash.removePrefix("SAPISIDHASH ")
        val timestamp = payload.substringBefore('_')
        val digest = payload.substringAfter('_')
        assertTrue(timestamp.toLongOrNull() != null)
        assertEquals(40, digest.length)
        assertTrue(digest.all { it in "0123456789abcdef" })
    }

    /**
     * The digest must be SHA-1 of `"<ts> <SAPISID> <origin>"`. Recomputing it here with
     * an independent implementation is the only way to catch a wrong concatenation
     * order (a bug that would fail silently — YouTube would just ignore the header and
     * serve anonymously).
     */
    @Test
    fun `digest is sha1 of timestamp space sapisid space origin`() {
        val sapisid = "abc123"
        val hash = YouTubeMusicSource.sapisidHash("SAPISID=$sapisid; OTHER=x", "https://music.youtube.com")!!

        val payload = hash.removePrefix("SAPISIDHASH ")
        val timestamp = payload.substringBefore('_')
        val digest = payload.substringAfter('_')

        val expected = MessageDigest.getInstance("SHA-1")
            .digest("$timestamp $sapisid https://music.youtube.com".toByteArray())
            .joinToString("") { "%02x".format(it) }

        assertEquals(expected, digest)
    }

    /**
     * Origin trong chữ ký phải theo host của request: request tới www.youtube.com
     * (endpoint `account/account_menu`, client `WEB`) ký bằng origin music.youtube.com
     * là lệch Origin mà Google đối chiếu — chính là lỗi làm bản trước trả 401 khi đã
     * đăng nhập.
     */
    @Test
    fun `digest depends on the origin passed in`() {
        val cookie = "SAPISID=abc123"

        val musicHash = YouTubeMusicSource.sapisidHash(cookie, "https://music.youtube.com")!!
        val webHash = YouTubeMusicSource.sapisidHash(cookie, "https://www.youtube.com")!!

        val musicDigest = musicHash.substringAfter('_')
        val webDigest = webHash.substringAfter('_')
        // Cùng timestamp là không đảm bảo (hai lần gọi chớp nhau qua ranh giới giây),
        // nên đối chiếu bằng cách tính lại chứ không so trực tiếp hai digest.
        fun expected(ts: String, origin: String) = MessageDigest.getInstance("SHA-1")
            .digest("$ts abc123 $origin".toByteArray())
            .joinToString("") { "%02x".format(it) }

        assertEquals(
            expected(musicHash.removePrefix("SAPISIDHASH ").substringBefore('_'), "https://music.youtube.com"),
            musicDigest
        )
        assertEquals(
            expected(webHash.removePrefix("SAPISIDHASH ").substringBefore('_'), "https://www.youtube.com"),
            webDigest
        )
    }

    @Test
    fun `returns null without a sapisid cookie`() {
        assertNull(YouTubeMusicSource.sapisidHash("SID=only", "https://music.youtube.com"))
        assertNull(YouTubeMusicSource.sapisidHash("", "https://music.youtube.com"))
    }

    @Test
    fun `returns null when sapisid is present but empty`() {
        // A cookie header from a half-finished login can look like this. Signing with an
        // empty secret would produce a valid-looking hash that authenticates nothing.
        assertNull(YouTubeMusicSource.sapisidHash("SAPISID=; SID=x", "https://music.youtube.com"))
    }

    // ---- absorbSetCookies ----

    @Test
    fun `rotated cookie replaces the same-named one in place`() {
        val merged = YouTubeMusicSource.absorbSetCookies(
            "SAPISID=secret; __Secure-1PSIDTS=old; SID=sid",
            listOf("__Secure-1PSIDTS=new; Path=/; Secure; HttpOnly")
        )

        assertTrue(merged.contains("__Secure-1PSIDTS=new"))
        assertFalse(merged.contains("old"))
        // Cookie không bị xoay vòng vẫn giữ nguyên.
        assertTrue(merged.contains("SAPISID=secret"))
        assertTrue(merged.contains("SID=sid"))
    }

    @Test
    fun `set-cookie attributes do not leak into the cookie header`() {
        val merged = YouTubeMusicSource.absorbSetCookies(
            "SAPISID=secret",
            listOf("VISITOR_INFO1_LIVE=v1; Max-Age=3600; Secure")
        )

        assertTrue(merged.contains("VISITOR_INFO1_LIVE=v1"))
        assertFalse(merged.contains("Max-Age"))
        assertFalse(merged.contains("Secure"))
    }

    @Test
    fun `unparsable set-cookie lines are ignored`() {
        val merged = YouTubeMusicSource.absorbSetCookies(
            "SAPISID=secret",
            listOf("   ", "novalue", "=noname")
        )

        assertEquals("SAPISID=secret", merged)
    }
}
