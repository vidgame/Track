package com.example.gymtracker

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import org.junit.Rule
import org.junit.Test

/**
 * Accessibility Test Framework (libellés, cibles tactiles, contrastes) sur les écrans
 * principaux : chaque action déclenche les vérifications, qui échouent le test en cas d'erreur.
 */
class AccessibilityChecksTest {
    @get:Rule val compose = createComposeRule()

    @Test fun loginScreenPassesAccessibilityChecks() {
        compose.enableAccessibilityChecks()
        compose.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) { LoginScreen { _, _ -> } }
        }
        compose.onNode(isToggleable()).performScrollTo().performClick()
        compose.onNodeWithText("Continuer avec Google").performScrollTo()
        compose.onRoot().tryPerformAccessibilityChecks()
    }
}
