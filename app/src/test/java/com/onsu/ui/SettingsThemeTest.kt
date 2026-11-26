package com.onsu.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.onsu.i18n.AppLanguage
import com.onsu.ui.screens.SettingsScreen
import com.onsu.ui.theme.AppThemeMode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The theme picker used to offer a third "System" choice. Following the system
 * wallpaper meant the app could flip appearance without the user asking, so the
 * option is gone: Settings may only ever expose dark and light.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
class SettingsThemeTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `theme picker exposes only dark and light`() {
        val picks = mutableListOf<AppThemeMode>()

        composeRule.setContent {
            var mode by remember { mutableStateOf(AppThemeMode.DARK) }
            SettingsScreen(
                user = null,
                themeMode = mode,
                language = AppLanguage.ENGLISH,
                onSelectTheme = {
                    mode = it
                    picks += it
                },
                onSelectLanguage = {},
                onOpenProfile = {},
                onOpenLocalMusic = {},
                onResetOnboarding = {}
            )
        }

        composeRule.onNodeWithTag("screen_settings")
            .performScrollToNode(hasTestTag("theme_light"))

        composeRule.onNodeWithTag("theme_dark").assertExists()
        composeRule.onNodeWithTag("theme_light").assertExists()
        composeRule.onNodeWithTag("theme_system").assertDoesNotExist()
        composeRule.onNodeWithText("System").assertDoesNotExist()

        composeRule.onNodeWithTag("theme_light").performClick()
        assertEquals(listOf(AppThemeMode.LIGHT), picks)

        composeRule.onNodeWithTag("theme_dark").performClick()
        assertEquals(listOf(AppThemeMode.LIGHT, AppThemeMode.DARK), picks)
    }

    @Test
    fun `enum has no system entry left`() {
        assertEquals(
            listOf(AppThemeMode.DARK, AppThemeMode.LIGHT),
            AppThemeMode.entries.toList()
        )
    }
}
