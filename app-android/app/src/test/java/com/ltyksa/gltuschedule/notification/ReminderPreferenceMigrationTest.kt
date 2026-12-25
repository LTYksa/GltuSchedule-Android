package com.ltyksa.gltuschedule.notification

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderPreferenceMigrationTest {
    @Test
    fun `legacy multi-minute reminder migrates to largest lead time`() {
        val migrated = ReminderPreference.migrateLegacyValues(true, "10, 30, 5, 75, invalid")

        assertTrue(migrated.preClassEnabled)
        assertEquals(30, migrated.preClassMinutes)
    }

    @Test
    fun `missing or invalid minutes use the legacy default`() {
        assertEquals(30, ReminderPreference.migrateLegacyValues(true, "").preClassMinutes)
        assertEquals(30, ReminderPreference.migrateLegacyValues(true, "0,61,x").preClassMinutes)
    }

    @Test
    fun `disabled legacy setting remains disabled`() {
        val migrated = ReminderPreference.migrateLegacyValues(false, "20, 10")

        assertFalse(migrated.preClassEnabled)
        assertEquals(20, migrated.preClassMinutes)
    }
}
