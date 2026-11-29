package com.onsu.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Recent searches are stored as a newline-joined string rather than JSON, because
 * the search field is `singleLine`: a query cannot contain a newline, so the format
 * cannot be corrupted by user input. These tests pin that contract down — the
 * de-duplication, the cap, and the "most recent first" ordering.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RecentSearchesTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun prefs() = AppPreferences(context)

    @Test
    fun `empty by default`() {
        assertEquals(emptyList<String>(), prefs().recentSearches)
    }

    @Test
    fun `newest query comes first`() {
        val prefs = prefs()
        prefs.rememberSearch("lofi")
        prefs.rememberSearch("son tung")

        assertEquals(listOf("son tung", "lofi"), prefs.recentSearches)
    }

    @Test
    fun `repeating a query moves it to the front instead of duplicating`() {
        val prefs = prefs()
        prefs.rememberSearch("lofi")
        prefs.rememberSearch("son tung")
        prefs.rememberSearch("lofi")

        assertEquals(listOf("lofi", "son tung"), prefs.recentSearches)
    }

    @Test
    fun `repeat detection ignores case`() {
        val prefs = prefs()
        prefs.rememberSearch("Lofi")
        prefs.rememberSearch("lofi")

        assertEquals(listOf("lofi"), prefs.recentSearches)
    }

    @Test
    fun `blank queries are ignored`() {
        val prefs = prefs()
        prefs.rememberSearch("   ")
        prefs.rememberSearch("")

        assertEquals(emptyList<String>(), prefs.recentSearches)
    }

    @Test
    fun `list is capped so it cannot grow forever`() {
        val prefs = prefs()
        repeat(20) { index -> prefs.rememberSearch("query " + index) }

        assertEquals(8, prefs.recentSearches.size)
        // The newest eight survive, in reverse order of insertion.
        assertEquals("query 19", prefs.recentSearches.first())
    }

    @Test
    fun `survives a new instance`() {
        prefs().rememberSearch("nhac viet")

        // A separate instance reads the same file — this is what happens on relaunch.
        assertEquals(listOf("nhac viet"), AppPreferences(context).recentSearches)
    }

    @Test
    fun `clearing empties the list`() {
        val prefs = prefs()
        prefs.rememberSearch("lofi")
        prefs.recentSearches = emptyList()

        assertEquals(emptyList<String>(), AppPreferences(context).recentSearches)
    }

    /**
     * The stored format is newline-joined. If someone ever switches to JSON, a query
     * containing a comma must still survive intact — otherwise "son tung, mtp" would
     * come back split in two.
     */
    @Test
    fun `queries with punctuation round trip unchanged`() {
        val prefs = prefs()
        val tricky = "son tung, mtp"
        prefs.rememberSearch(tricky)

        assertEquals(listOf(tricky), AppPreferences(context).recentSearches)
    }

    /**
     * A newline in a query is impossible through the UI, but the setter is public.
     * It must sanitise rather than write a value that would split into two rows.
     */
    @Test
    fun `setter flattens embedded newlines`() {
        val prefs = prefs()
        prefs.recentSearches = listOf("two\nlines")

        val stored = prefs.recentSearches
        assertEquals(1, stored.size)
        assertTrue(stored.single().contains("two"))
    }
}
