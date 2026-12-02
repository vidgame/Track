package com.example.gymtracker

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class TimerRegressionTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @After fun cleanup() { compose.runOnUiThread { TimerManager.resetTimer(context) } }

    @Test fun duplicateResumeKeepsTheRunningDeadlineDespiteAnOldRemainingValue() {
        compose.runOnUiThread {
            TimerManager.setTimer(context, 60)
            val deadline = System.currentTimeMillis() + 20_000L
            TimerManager.isTimerRunning.value = true
            TimerManager.targetEndTimeMs.longValue = deadline
            TimerManager.timerRemaining.intValue = 60
            TimerManager.resumeTimer(context)
            assertEquals(deadline, TimerManager.targetEndTimeMs.longValue)
            assertTrue(TimerManager.timerRemaining.intValue in 1..20)
            TimerManager.resumeTimer(context)
            assertEquals(deadline, TimerManager.targetEndTimeMs.longValue)
        }
    }

    @Test fun pausedTimerStillResumesFromItsRemainingDuration() {
        compose.runOnUiThread {
            TimerManager.setTimer(context, 60)
            TimerManager.timerRemaining.intValue = 20
            val before = System.currentTimeMillis()
            TimerManager.resumeTimer(context)
            assertTrue(TimerManager.targetEndTimeMs.longValue in (before + 20_000L)..(System.currentTimeMillis() + 20_000L))
            assertTrue(TimerManager.isTimerRunning.value)
        }
    }

    @Test fun invalidManualMinutesStayVisibleUntilCorrected() {
        var confirmed: Int? = null
        compose.setContent { MaterialTheme { ManualTimeDialog({}, { confirmed = it }) } }
        compose.onNodeWithText("Min").performTextInput("2147483648")
        compose.onNodeWithText("Sec").performTextInput("30")
        compose.onNodeWithText("Appliquer").performClick()
        compose.onNodeWithText("Saisis une durée valide supérieure à zéro.").assertIsDisplayed()
        assertNull(confirmed)
        compose.onNodeWithText("2147483648").assertExists()
        compose.onNodeWithText("Min").performTextReplacement("2")
        compose.onNodeWithText("Appliquer").performClick()
        compose.runOnIdle { assertEquals(150, confirmed) }
    }
}
