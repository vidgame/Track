package com.example.gymtracker

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class LoginLegalLinksTest {
    @get:Rule val compose = createComposeRule()

    @Test fun legalPagesAndGuestAccessRemainReachableOnAShortScreen() {
        var loginToken: String? = null
        compose.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Box(Modifier.requiredSize(320.dp, 460.dp)) {
                    LoginScreen { token, _ -> loginToken = token }
                }
            }
        }
        listOf("Politique de confidentialité", "Conditions d’utilisation et mentions légales").forEach {
            compose.onNodeWithText(it).performScrollTo().assertIsDisplayed()
        }
        compose.onNodeWithText("Découvrir Track").assertDoesNotExist()
        compose.onNodeWithText("Continuer avec Google").performScrollTo().assertIsNotEnabled()
        // Sans accepter les conditions, le mode hors-ligne est lui aussi bloqué.
        compose.onNodeWithText("Utiliser sans compte (Mode Hors-ligne)").performScrollTo().assertIsDisplayed().assertIsNotEnabled()
        compose.onNode(isToggleable()).performScrollTo().performClick()
        compose.onNodeWithText("Utiliser sans compte (Mode Hors-ligne)").performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals("guest_user", loginToken) }
    }

    @Test fun termsChoiceSurvivesStateRestoration() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                LoginScreen { _, _ -> }
            }
        }
        compose.onNode(isToggleable()).performScrollTo().performClick()
        compose.onNodeWithText("Continuer avec Google").performScrollTo().assertIsEnabled()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Continuer avec Google").performScrollTo().assertIsEnabled()
    }
}
