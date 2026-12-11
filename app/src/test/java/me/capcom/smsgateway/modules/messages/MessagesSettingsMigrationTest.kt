package me.capcom.smsgateway.modules.messages

import android.content.SharedPreferences
import me.capcom.smsgateway.modules.settings.PreferencesStorage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * PL-Med W13: migracja ustawien wiadomosci do wersji 2 - domyslny odstep 5-8 s miedzy SMS-ami.
 *
 * Prawdziwy PreferencesStorage (prefiks "messages", jak w settings/Module.kt) na atrapie SharedPreferences
 * w pamieci. Klucze "messages.send_interval_min/max" czyta ekran Ustawien -> Wiadomosci -> Opoznienia
 * (EditTextPreference, wartosc jako tekst), wiec test sprawdza tez to, co zobaczy uzytkownik.
 */
class MessagesSettingsMigrationTest {

    /** SharedPreferences w pamieci; get* o zlym typie rzuca ClassCastException jak implementacja Androida. */
    private class FakePreferences(initial: Map<String, Any> = emptyMap()) : SharedPreferences {
        val values = initial.toMutableMap()

        override fun getAll(): MutableMap<String, *> = values.toMutableMap()
        override fun getString(key: String?, defValue: String?): String? =
            if (values.containsKey(key)) values[key] as String? else defValue

        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            if (values.containsKey(key)) values[key] as MutableSet<String>? else defValues

        override fun getInt(key: String?, defValue: Int): Int =
            if (values.containsKey(key)) values[key] as Int else defValue

        override fun getLong(key: String?, defValue: Long): Long =
            if (values.containsKey(key)) values[key] as Long else defValue

        override fun getFloat(key: String?, defValue: Float): Float =
            if (values.containsKey(key)) values[key] as Float else defValue

        override fun getBoolean(key: String?, defValue: Boolean): Boolean =
            if (values.containsKey(key)) values[key] as Boolean else defValue

        override fun contains(key: String?): Boolean = values.containsKey(key)
        override fun edit(): SharedPreferences.Editor = Editor()
        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?
        ) = Unit

        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?
        ) = Unit

        private inner class Editor : SharedPreferences.Editor {
            private val changes = mutableMapOf<String, Any?>()
            private var clear = false

            override fun putString(key: String, value: String?) = apply { changes[key] = value }
            override fun putStringSet(key: String, values: MutableSet<String>?) = apply { changes[key] = values }
            override fun putInt(key: String, value: Int) = apply { changes[key] = value }
            override fun putLong(key: String, value: Long) = apply { changes[key] = value }
            override fun putFloat(key: String, value: Float) = apply { changes[key] = value }
            override fun putBoolean(key: String, value: Boolean) = apply { changes[key] = value }
            override fun remove(key: String) = apply { changes[key] = null }
            override fun clear() = apply { clear = true }
            override fun commit(): Boolean {
                if (clear) values.clear()
                for ((key, value) in changes) {
                    if (value == null) values.remove(key) else values[key] = value
                }
                return true
            }

            override fun apply() {
                commit()
            }
        }
    }

    private fun settings(prefs: FakePreferences) = MessagesSettings(PreferencesStorage(prefs, "messages"))

    @Test
    fun `new install gets 5-8 s visible in settings screen`() {
        val prefs = FakePreferences()

        val settings = settings(prefs)

        assertEquals(5..8, settings.sendIntervalRange)
        assertEquals("5", prefs.values["messages.send_interval_min"])
        assertEquals("8", prefs.values["messages.send_interval_max"])
        assertEquals(2, prefs.values["messages.version"])
    }

    @Test
    fun `update from version 1 with both fields empty gets 5-8 s`() {
        val prefs = FakePreferences(mapOf("messages.version" to 1))

        assertEquals(5..8, settings(prefs).sendIntervalRange)
        assertEquals("5", prefs.values["messages.send_interval_min"])
        assertEquals("8", prefs.values["messages.send_interval_max"])
    }

    @Test
    fun `fields cleared in settings screen count as empty`() {
        val prefs = FakePreferences(
            mapOf(
                "messages.version" to 1,
                "messages.send_interval_min" to "",
                "messages.send_interval_max" to "",
            )
        )

        assertEquals(5..8, settings(prefs).sendIntervalRange)
    }

    @Test
    fun `user maximum is kept`() {
        val prefs = FakePreferences(
            mapOf("messages.version" to 1, "messages.send_interval_max" to "3")
        )

        assertEquals(0..3, settings(prefs).sendIntervalRange)
        assertFalse(prefs.values.containsKey("messages.send_interval_min"))
        assertEquals("3", prefs.values["messages.send_interval_max"])
    }

    @Test
    fun `user minimum is kept`() {
        val prefs = FakePreferences(
            mapOf("messages.version" to 1, "messages.send_interval_min" to "2")
        )

        // bez maksimum odstepu nie ma (jak dotad) - wpis uzytkownika nie jest uzupelniany
        assertNull(settings(prefs).sendIntervalRange)
        assertEquals("2", prefs.values["messages.send_interval_min"])
        assertFalse(prefs.values.containsKey("messages.send_interval_max"))
    }

    @Test
    fun `user zero values are kept`() {
        val prefs = FakePreferences(
            mapOf(
                "messages.version" to 1,
                "messages.send_interval_min" to "0",
                "messages.send_interval_max" to "0",
            )
        )

        assertEquals(0..0, settings(prefs).sendIntervalRange)
    }

    @Test
    fun `legacy seconds between messages from version 0 is kept`() {
        val prefs = FakePreferences(mapOf("messages.SECONDS_BETWEEN_MESSAGES" to "10"))

        assertEquals(0..10, settings(prefs).sendIntervalRange)
        assertEquals("10", prefs.values["messages.send_interval_max"])
        assertFalse(prefs.values.containsKey("messages.send_interval_min"))
    }

    @Test
    fun `migration runs once - fields cleared after update stay empty`() {
        val prefs = FakePreferences(mapOf("messages.version" to 1))
        settings(prefs)

        // uzytkownik czysci oba pola po aktualizacji
        prefs.values["messages.send_interval_min"] = ""
        prefs.values["messages.send_interval_max"] = ""

        assertNull(settings(prefs).sendIntervalRange)
        assertEquals("", prefs.values["messages.send_interval_min"])
        assertEquals("", prefs.values["messages.send_interval_max"])
        assertEquals(2, prefs.values["messages.version"])
    }
}
