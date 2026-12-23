package com.medchime.app

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The same journey on a small phone, a phone on its side and two tablets. */
@OptIn(ExperimentalTestApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [36])
class ScreensTest(private val screen: String) {
    init { RuntimeEnvironment.setQualifiers(screen) }

    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private fun waitFor(text: String) = rule.waitUntilAtLeastOneExists(hasText(text, substring = true), 10_000)
    private fun tap(text: String) {
        waitFor(text)
        val node = rule.onAllNodesWithText(text).onFirst()
        runCatching { node.performScrollTo() }
        node.performClick()
    }

    @Test
    fun `set up, add a medicine, log it, get warned, see history`() {
        waitFor("Never wonder")
        rule.onNodeWithContentDescription("Who takes the first medicine?").performTextInput("Ana")
        tap("Next")
        tap("Continue anyway")
        tap("Add medicine")

        tap("Save medicine")
        waitFor("Type the name of the medicine")
        rule.onNodeWithContentDescription("Medicine name").performTextInput("Paracetamol")
        tap("When needed")
        tap("More options")
        val gap = rule.onNodeWithContentDescription("Shortest gap")
        gap.performScrollTo()
        gap.performTextInput("4")
        tap("Save medicine")

        waitFor("When needed")
        rule.onNodeWithContentDescription("Log Paracetamol").performScrollTo().performClick()
        waitFor("Paracetamol taken")
        Thread.sleep(1_100) // Faster would count as a double tap.
        rule.onNodeWithContentDescription("Log Paracetamol").performScrollTo().performClick()
        waitFor("The gap you set ends")
        tap("Don’t log a dose")

        tap("Medicines"); waitFor("Paracetamol")
        tap("History"); waitFor("Make report")
        tap("Make report"); waitFor("Paracetamol, when needed")
        rule.onNodeWithContentDescription("Back").performClick()
        tap("Settings"); tap("Family"); waitFor("1 medicine")
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun screens() = listOf("w320dp-h568dp", "w800dp-h360dp-land", "w600dp-h960dp", "w1280dp-h800dp-land")
    }
}
