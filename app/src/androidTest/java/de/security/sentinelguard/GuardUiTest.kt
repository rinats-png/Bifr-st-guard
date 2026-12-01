package de.security.sentinelguard

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Rule
import org.junit.Test

class GuardUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun shelterStatusAndRulesAreReachable() {
        compose.onNodeWithText("Geräteschutz").assertIsDisplayed()
        tap("Regeln")
        compose.onNodeWithText("Regeln freigeben").assertIsDisplayed()
        tap("Ereignisse")
        compose.onNodeWithText("Noch keine Schutzereignisse.").assertIsDisplayed()
    }

    @Test fun labSimulatesMotionUsbAndPinWithNoSystemPrivileges() {
        tap("Labor")
        tap("Entreißen testen")
        compose.onNodeWithText("Entreißen erkannt.").assertIsDisplayed()
        tap("Schließen")
        tap("Sturz testen")
        compose.onNodeWithText("Sturz erkannt.").assertIsDisplayed()
        tap("Schließen")
        tap("Testgerät sperren")
        compose.onNodeWithText("Laden erlaubt, Daten blockiert").performScrollTo().assertIsDisplayed()
        tap("Testgerät entsperren")
        compose.onNodeWithText("Laden und Daten erlaubt").performScrollTo().assertIsDisplayed()
        repeat(3) { tap("Falsche Test-PIN eingeben") }
        compose.onNodeWithText("Test-Fehlversuche: 3. Sperre würde angefordert.").performScrollTo().assertIsDisplayed()
        tap("Testzähler zurücksetzen")
        compose.onNodeWithText("Test-Fehlversuche: 0. Keine Sperre angefordert.").performScrollTo().assertIsDisplayed()
    }

    @Test fun vaultSeparatesTheExampleFilesFromTheLockedPrivateVault() {
        tap("Tresor")
        compose.onNodeWithText("Passphrase").assertIsDisplayed()
        tap("Beispieltresor ansehen")
        compose.onNodeWithText("Reise-Checkliste").performScrollTo().assertIsDisplayed()
        tap("Beispieltresor schließen")
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Reise-Checkliste").fetchSemanticsNodes().isEmpty()
        }
    }

    private fun tap(text: String) {
        val node = compose.onNodeWithText(text)
        if (text !in setOf("Schließen")) node.performScrollTo()
        node.performClick()
    }
}
