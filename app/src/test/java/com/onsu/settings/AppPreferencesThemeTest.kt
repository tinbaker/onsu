package com.onsu.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.onsu.ui.theme.AppThemeMode
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Older builds stored "SYSTEM" for the follow-the-system theme. That choice no
 * longer exists, so the first read after the update has to resolve it to a
 * concrete mode instead of silently jumping to the default.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AppPreferencesThemeTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun storedTheme(): String? = context
        .getSharedPreferences("onsu_ui_settings", Context.MODE_PRIVATE)
        .getString("theme", null)

    private fun storeLegacySystem() {
        context.getSharedPreferences("onsu_ui_settings", Context.MODE_PRIVATE)
            .edit()
            .putString("theme", "SYSTEM")
            .commit()
    }

    @Test
    @Config(qualifiers = "night")
    fun `legacy system choice becomes dark on a dark device`() {
        storeLegacySystem()

        assertEquals(AppThemeMode.DARK, AppPreferences(context).themeMode)
        assertEquals("DARK", storedTheme())
    }

    @Test
    @Config(qualifiers = "notnight")
    fun `legacy system choice becomes light on a light device`() {
        storeLegacySystem()

        assertEquals(AppThemeMode.LIGHT, AppPreferences(context).themeMode)
        assertEquals("LIGHT", storedTheme())
    }

    @Test
    fun `explicit choice round trips`() {
        val prefs = AppPreferences(context)

        prefs.themeMode = AppThemeMode.LIGHT
        assertEquals(AppThemeMode.LIGHT, prefs.themeMode)

        prefs.themeMode = AppThemeMode.DARK
        assertEquals(AppThemeMode.DARK, prefs.themeMode)
    }
}
