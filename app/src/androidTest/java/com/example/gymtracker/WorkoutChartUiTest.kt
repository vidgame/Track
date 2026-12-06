package com.example.gymtracker

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.io.File

class WorkoutChartUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun progressionSelectsASampleEvenWhenTappingAwayFromItsSmallMarker() {
        var selected: Int? = null
        compose.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Box(Modifier.width(380.dp).background(DarkBg).padding(16.dp).testTag("preview")) {
                    WorkoutPlot(listOf(6.6f, 6.6f, 11.7f), mapOf(0 to "14/03", 1 to "15/03", 2 to "27/03"),
                        NeonBlue, "Dernière séance · 27/03", "11,7 kg", null, { selected = it },
                        summary = "+5,1 kg sur la période")
                }
            }
        }
        compose.onNodeWithText("11,7 kg").assertIsDisplayed()
        capture("workout-chart-progression")
        compose.onNodeWithContentDescription("Performance, Dernière séance · 27/03, 11,7 kg. 3 points.")
            .performTouchInput { click(Offset(width * 0.55f, height * 0.2f)) }
        compose.runOnIdle { assertEquals(1, selected) }
    }

    @Test fun repMaxUpdatesTheValueAndCanClearSelectionOnTheAxis() {
        val values = (1..20).map { 100f / (1f + (it - 1) / 30f) }
        compose.setContent {
            var selected by remember { mutableStateOf<Int?>(null) }
            MaterialTheme(colorScheme = darkColorScheme()) {
                Box(Modifier.width(340.dp).background(DarkBg).padding(16.dp).testTag("preview")) {
                    WorkoutPlot(values, mapOf(0 to "1", 4 to "5", 9 to "10", 14 to "15", 19 to "20"),
                        NeonGreen, "${(selected ?: 0) + 1} répétitions", "${values[selected ?: 0].toInt()} kg", selected,
                        { selected = it }, seriesLabel = "Poids estimé",
                        footer = "Répétitions · Touchez la courbe pour explorer", defaultHighlightedIndex = 0)
                }
            }
        }
        capture("workout-chart-rep-max")
        compose.onNodeWithContentDescription("Poids estimé", substring = true)
            .performTouchInput { click(Offset(width * 0.90f, height * 0.3f)) }
        compose.onNodeWithText("1 répétitions").assertDoesNotExist()
        compose.onNodeWithContentDescription("Poids estimé", substring = true)
            .performTouchInput { click(Offset(width * 0.5f, height - 2f)) }
        compose.onNodeWithText("1 répétitions").assertIsDisplayed()
    }

    private fun capture(name: String) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        compose.onNodeWithTag("preview").captureToImage().asAndroidBitmap().let { bitmap ->
            File(context.getExternalFilesDir(null), "$name.png").outputStream().use {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
    }
}
