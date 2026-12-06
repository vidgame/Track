package com.example.gymtracker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncStatusTest {
    @Test fun labelsAreProducedFromTheTypedState() {
        assertEquals("À jour ✅", SyncStatus.UpToDate.label())
        assertEquals("Ancienne sauvegarde différente : choix requis", SyncStatus.ChoiceRequired(legacyBackup = true).label())
        assertEquals("Erreur de synchronisation. Délai dépassé.", SyncStatus.Error(SyncStatus.ErrorStep.Sync, "Délai dépassé.").label())
    }

    @Test fun errorsAreRecognisedWithoutParsingTheLabel() {
        assertTrue(SyncStatus.Error(SyncStatus.ErrorStep.OpenData, null).isError)
        // Un libellé qui contient « Erreur » n'est plus pris pour une erreur.
        assertFalse(SyncStatus.SlowConnection.isError)
        assertTrue(SyncStatus.UpToDate.isUpToDate)
    }
}
