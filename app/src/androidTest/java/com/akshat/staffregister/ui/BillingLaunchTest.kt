package com.akshat.staffregister.ui

import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.akshat.staffregister.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Only decline a known explanation in its own dialog. Never press a generic Allow or Back. */
private fun ComposeTestRule.declineIfPresent(title: String) {
    waitForIdle()
    if (onAllNodes(hasText(title)).fetchSemanticsNodes().isNotEmpty()) {
        onNodeWithText("Not now").assertIsDisplayed().performClick()
        waitForIdle()
    }
    onNode(isDialog()).assertDoesNotExist()
}

internal fun ComposeTestRule.prepareNewBill() {
    declineIfPresent("Save bills in the gallery?")
    onNodeWithText("Search items").assertIsDisplayed()
}

@RunWith(AndroidJUnit4::class)
class BillingLaunchTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    /** The one full launch path. Cart tests can then start directly at Billing. */
    @Test fun startupPromptsAreHandledBeforeSearching() {
        check(compose.activity.packageName == "com.akshat.staffregister.phoneqa")
        val entrance = hasText("Tap anywhere to skip")
        if (compose.onAllNodes(entrance).fetchSemanticsNodes().isNotEmpty()) {
            compose.onNode(entrance).performClick()
        }
        compose.waitUntil(10_000) { compose.onAllNodes(entrance).fetchSemanticsNodes().isEmpty() }
        compose.declineIfPresent("Allow reminders?")
        compose.onNode(hasText("Billing") and hasClickAction()).assertIsDisplayed().performClick()
        compose.prepareNewBill()
    }
}
