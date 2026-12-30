package app.mailalert

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MailAlertUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun homeShowsEasySetupAndSampleAlerts() {
        composeRule.onNodeWithText("MailAlert").assertIsDisplayed()
        composeRule.onNodeWithText("Easy setup", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("₹150 spent").assertIsDisplayed()
        composeRule.onNodeWithText("OTP").assertIsDisplayed()
        composeRule.onNodeWithText("+₹350").assertIsDisplayed()
    }

    @Test
    fun navigatesAcrossTabsAndClearsInboxSearch() {
        composeRule.onNodeWithTag("nav_1").performClick()
        composeRule.onNodeWithTag("inbox_search").performTextInput("HDFC")
        composeRule.onNodeWithContentDescription("Clear search").performClick()

        composeRule.onNodeWithTag("nav_2").performClick()
        composeRule.onNodeWithText("Alert types").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_4").performClick()
        composeRule.onNodeWithText("Cash flow").assertIsDisplayed()
    }

    @Test
    fun settingsShowsPublisherInfoAndOpensOptionalFirebaseDialog() {
        composeRule.onNodeWithTag("nav_3").performClick()
        composeRule.onNodeWithTag("advanced_toggle")
            .performScrollTo()
            .performClick()
        composeRule.onNodeWithText("Set up my own free-tier Firebase key (optional)", substring = true)
            .performScrollTo()
            .performClick()
        composeRule.onNodeWithText("Import google-services.json").assertIsDisplayed()
        composeRule.onNodeWithText("Close").performClick()

        composeRule.onNodeWithTag("about_panel").performScrollTo()
        composeRule.onNodeWithText("SB Luwang", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Omega Offset Printers", substring = true).assertIsDisplayed()
    }
}
