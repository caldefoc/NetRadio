package com.netradio.app

import android.os.Build
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement

@RunWith(AndroidJUnit4::class)
class NetRadioUiTest {
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(devicePermissions()).around(compose)

    private fun devicePermissions(): TestRule = TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                val pkg = InstrumentationRegistry.getInstrumentation().targetContext.packageName
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    shell("pm grant $pkg android.permission.POST_NOTIFICATIONS")
                }
                // MIUI denies activity starts from an instrumented process unless this op is allowed, and resets it on every reinstall.
                shell("appops set $pkg 10021 allow")
                base.evaluate()
            }
        }
    }

    private fun shell(command: String) {
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command).close()
    }

    private fun waitForApp() {
        compose.waitUntil(15_000) { compose.onAllNodesWithText("Playing").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun bottomBarShowsEveryDestination() {
        waitForApp()
        listOf("Playing", "Stations", "Search", "Favourites", "Recents", "Settings").forEach {
            compose.onNodeWithText(it).assertIsDisplayed()
        }
    }

    @Test
    fun stationsScreenLinksToEverySection() {
        waitForApp()
        compose.onNodeWithText("Stations").performClick()
        compose.waitUntil(15_000) { compose.onAllNodesWithText("Popular").fetchSemanticsNodes().isNotEmpty() }
        listOf("Popular", "Country", "Genres", "Favourites", "Recents", "Add by URL").forEach {
            compose.onAllNodesWithText(it).onFirst().assertIsDisplayed()
        }
    }

    @Test
    fun settingsShowsBrandingAndBackupActions() {
        waitForApp()
        compose.onNodeWithText("Settings").performClick()
        compose.onNodeWithText("CaldeFoc © 2026").assertIsDisplayed()
        compose.onNodeWithText("Backup").assertIsDisplayed()
        compose.onNodeWithText("Export").assertIsDisplayed()
        compose.onNodeWithText("Import").assertIsDisplayed()
        compose.onNodeWithText("Create New List").assertIsDisplayed()
    }
}
