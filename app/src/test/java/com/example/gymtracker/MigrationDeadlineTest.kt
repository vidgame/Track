package com.example.gymtracker

import android.content.SharedPreferences
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class MigrationDeadlineTest {
    private val before = LocalDate.of(2026, 12, 31)
    private val deadline = LocalDate.of(2027, 1, 1)
    private val later = LocalDate.of(2031, 6, 15)

    @Test fun deadlineIsTheFirstDayOf2027() {
        assertFalse(migrationDeadlineReached(before))
        assertTrue(migrationDeadlineReached(deadline))
        assertTrue(migrationDeadlineReached(later))
    }

    @Test fun beforeDeadlineTheOnlineSwitchDecides() {
        val prefs = MemoryPrefs()
        GymtrackerMigration.apply(prefs, MigrationFlag.NotRequired, before) // état de départ (objet partagé)
        GymtrackerMigration.apply(prefs, MigrationFlag.Absent, before)
        assertFalse(GymtrackerMigration.required.value)
        GymtrackerMigration.apply(prefs, MigrationFlag.Required(), before)
        assertTrue(GymtrackerMigration.required.value)
        GymtrackerMigration.apply(prefs, MigrationFlag.NotRequired, before)
        assertFalse(GymtrackerMigration.required.value)
    }

    @Test fun fromDeadlineMigrationIsOnWithoutSwitchAndCannotBeCancelled() {
        val prefs = MemoryPrefs()
        GymtrackerMigration.apply(prefs, MigrationFlag.NotRequired, before)
        assertFalse(GymtrackerMigration.required.value)

        GymtrackerMigration.apply(prefs, MigrationFlag.Absent, deadline) // fichier retiré de GitHub
        assertTrue(GymtrackerMigration.required.value)
        assertTrue(prefs.getBoolean("gymtracker_migration_required", false))

        GymtrackerMigration.apply(prefs, MigrationFlag.NotRequired, later) // « false » ne l'annule plus
        assertTrue(GymtrackerMigration.required.value)
    }

    @Test fun deadlineAppliesOfflineToo() {
        val prefs = MemoryPrefs()
        GymtrackerMigration.apply(prefs, MigrationFlag.NotRequired, before)
        GymtrackerMigration.enforceDeadline(prefs, before)
        assertFalse(GymtrackerMigration.required.value)
        GymtrackerMigration.enforceDeadline(prefs, deadline) // aucune réponse de l'interrupteur
        assertTrue(GymtrackerMigration.required.value)
    }

    /** Préférences en mémoire, suffisantes pour GymtrackerMigration. */
    private class MemoryPrefs : SharedPreferences {
        private val values = mutableMapOf<String, Any?>()
        override fun getAll(): MutableMap<String, *> = values
        override fun getString(key: String?, defValue: String?) = values[key] as String? ?: defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?) = defValues
        override fun getInt(key: String?, defValue: Int) = values[key] as Int? ?: defValue
        override fun getLong(key: String?, defValue: Long) = values[key] as Long? ?: defValue
        override fun getFloat(key: String?, defValue: Float) = values[key] as Float? ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean) = values[key] as Boolean? ?: defValue
        override fun contains(key: String?) = values.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val changes = mutableMapOf<String, Any?>()
            private val removed = mutableSetOf<String>()
            override fun putString(key: String, value: String?) = apply { changes[key] = value }
            override fun putStringSet(key: String, values: MutableSet<String>?) = apply { changes[key] = values }
            override fun putInt(key: String, value: Int) = apply { changes[key] = value }
            override fun putLong(key: String, value: Long) = apply { changes[key] = value }
            override fun putFloat(key: String, value: Float) = apply { changes[key] = value }
            override fun putBoolean(key: String, value: Boolean) = apply { changes[key] = value }
            override fun remove(key: String) = apply { removed += key }
            override fun clear() = apply { removed += values.keys }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() { removed.forEach(values::remove); values.putAll(changes) }
        }
    }
}
