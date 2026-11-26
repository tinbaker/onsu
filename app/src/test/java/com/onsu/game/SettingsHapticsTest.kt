package com.onsu.game

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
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

/** The BEAT vibration switch lives in Settings and must drive the stored value. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
class SettingsHapticsTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `haptics toggle reflects the value and reports every change`() {
        val changes = mutableListOf<Boolean>()

        composeRule.setContent {
            var enabled by remember { mutableStateOf(true) }
            SettingsScreen(
                user = null,
                themeMode = AppThemeMode.DARK,
                language = AppLanguage.ENGLISH,
                onSelectTheme = {},
                onSelectLanguage = {},
                onOpenProfile = {},
                onOpenLocalMusic = {},
                onResetOnboarding = {},
                hapticsEnabled = enabled,
                onToggleHaptics = {
                    enabled = it
                    changes += it
                }
            )
        }

        composeRule.onNodeWithTag("screen_settings")
            .performScrollToNode(hasTestTag("haptics_toggle"))

        composeRule.onNodeWithTag("haptics_toggle").assertExists().assertIsOn()
        composeRule.onNodeWithTag("haptics_toggle").performClick()
        composeRule.onNodeWithTag("haptics_toggle").assertIsOff()
        composeRule.onNodeWithTag("haptics_toggle").performClick()
        composeRule.onNodeWithTag("haptics_toggle").assertIsOn()

        assertEquals(listOf(false, true), changes)
    }
}
