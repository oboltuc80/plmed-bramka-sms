package me.capcom.smsgateway.ui

import me.capcom.smsgateway.R
import me.capcom.smsgateway.domain.ProcessingState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * PL-Med W13: mapowanie stanow i kodow bledow na teksty (PlmedMessageTexts).
 *
 * Kody bledow czytane z kodu zrodlowego MessagesService (resultToErrorMessage, mmsErrorToMessage), teksty z
 * res/values-pl/strings.xml i res/values/strings.xml - test nie wymaga Androida (zwykly JVM, katalog roboczy = app/).
 */
class PlmedMessageTextsTest {
    private fun source(path: String): File =
        listOf(File(path), File("app/$path")).firstOrNull { it.exists() }
            ?: throw AssertionError("brak pliku $path (katalog roboczy: ${File(".").absolutePath})")

    /** Kody z MessagesService: wpisy `SmsManager.X -> "X (opis)"`. */
    private val serviceCodes: Set<String> by lazy {
        val text = source("src/main/java/me/capcom/smsgateway/modules/messages/MessagesService.kt").readText()
        Regex("""->\s*"([A-Z][A-Z0-9_]+) \(""").findAll(text).map { it.groupValues[1] }.toSet()
    }

    private fun strings(dir: String): Map<String, String> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(source("src/main/res/$dir/strings.xml"))
        val nodes = doc.getElementsByTagName("string")
        return (0 until nodes.length).associate {
            val e = nodes.item(it) as Element
            e.getAttribute("name") to e.textContent
        }
    }

    private val pl by lazy { strings("values-pl") }
    private val en by lazy { strings("values") }

    /** Identyfikator zasobu -> nazwa (pola klasy R.string). */
    private val resNames: Map<Int, String> by lazy {
        R.string::class.java.fields.associate { it.getInt(null) to it.name }
    }

    private fun name(res: Int): String =
        resNames[res] ?: throw AssertionError("nieznany identyfikator zasobu $res")

    private fun plText(res: Int): String =
        pl[name(res)] ?: throw AssertionError("brak tekstu PL dla ${name(res)}")

    @Test
    fun `codes are read from MessagesService`() {
        // ok. 58 kodow SMS + 8 kodow MMS - zabezpieczenie przed pustym wynikiem wyrazenia
        assertTrue("za malo kodow: ${serviceCodes.size}", serviceCodes.size >= 60)
        assertTrue(serviceCodes.contains("RESULT_ERROR_LIMIT_EXCEEDED"))
        assertTrue(serviceCodes.contains("MMS_ERROR_NO_DATA_NETWORK"))
    }

    @Test
    fun `every code from MessagesService has a text and no extra codes`() {
        assertEquals(
            "brak tekstu dla kodow",
            emptySet<String>(),
            serviceCodes - PlmedMessageTexts.ERROR_TEXTS.keys
        )
        assertEquals(
            "kody spoza MessagesService (literowka?)",
            emptySet<String>(),
            PlmedMessageTexts.ERROR_TEXTS.keys - serviceCodes
        )
    }

    @Test
    fun `every mapped error text exists in Polish and English`() {
        val all = PlmedMessageTexts.ERROR_TEXTS.values.toSet() + setOf(
            R.string.plmed_err_unknown,
            R.string.plmed_err_ttl_expired,
            R.string.plmed_err_not_delivered,
            R.string.plmed_err_bad_number,
            R.string.plmed_err_no_sim,
            R.string.plmed_err_no_phone_permission,
        )
        for (res in all) {
            assertFalse("pusty tekst PL: ${name(res)}", pl[name(res)].isNullOrBlank())
            assertFalse("pusty tekst EN: ${name(res)}", en[name(res)].isNullOrBlank())
        }
    }

    @Test
    fun `every state has a text`() {
        val expected = mapOf(
            ProcessingState.Pending to "Oczekuje",
            ProcessingState.Processed to "W telefonie \u2014 czeka na wys\u0142anie",
            ProcessingState.Sent to "Wys\u0142any",
            ProcessingState.Delivered to "Dostarczony",
            ProcessingState.Failed to "B\u0142\u0105d",
            ProcessingState.Cancelled to "Anulowany",
        )
        for (state in ProcessingState.values()) {
            val res = PlmedMessageTexts.stateText(state)
            assertEquals(state.name, expected[state], plText(res))
            assertFalse("pusty tekst EN: ${name(res)}", en[name(res)].isNullOrBlank())
        }
    }

    @Test
    fun `texts required by W13 for stored errors`() {
        val cases = mapOf(
            "RESULT_ERROR_LIMIT_EXCEEDED" to "Android wstrzyma\u0142 wysy\u0142k\u0119: za du\u017Co SMS-\u00F3w naraz",
            "RESULT_ERROR_RADIO_OFF" to "Telefon w trybie samolotowym",
            "RESULT_ERROR_NO_SERVICE" to "Brak zasi\u0119gu sieci",
            "RESULT_ERROR_GENERIC_FAILURE" to "Sie\u0107 odrzuci\u0142a SMS",
            "RESULT_ERROR_FDN_CHECK_FAILURE" to "Karta SIM blokuje numer (wybieranie ustalone)",
        )
        for ((code, text) in cases) {
            // tekst w postaci zapisywanej przez MessagesService.processStateIntent
            val stored = "Send result: $code (opis angielski)"
            val error = PlmedMessageTexts.errorText(stored)
            assertNotNull(code, error)
            assertEquals(code, text, plText(error!!.textRes))
            assertEquals(code, error.detail)
            assertEquals(code, PlmedMessageTexts.errorCode(stored))
        }
    }

    @Test
    fun `unknown code or text gives generic error with original text`() {
        val generic = "B\u0142\u0105d wysy\u0142ki"
        for (stored in listOf(
            "Send result: Unknown error code: 123.",
            "Send result: RESULT_SOMETHING_NEW (from a future Android)",
            "MMS send result: Unknown MMS error: 7",
            "Can't send message: boom",
        )) {
            val error = PlmedMessageTexts.errorText(stored)
            assertNotNull(stored, error)
            assertEquals(stored, generic, plText(error!!.textRes))
            assertEquals(stored, stored, error.detail)
        }
        assertNull(PlmedMessageTexts.errorText(null))
        assertNull(PlmedMessageTexts.errorText(""))
        assertNull(PlmedMessageTexts.errorText("   "))
    }

    @Test
    fun `MMS codes and texts without a code`() {
        val mms = PlmedMessageTexts.errorText("MMS send result: MMS_ERROR_NO_DATA_NETWORK (No data network available)")
        assertEquals("MMS_ERROR_NO_DATA_NETWORK", mms?.detail)
        assertEquals(R.string.plmed_err_mms_no_data, mms?.textRes)

        assertEquals(R.string.plmed_err_ttl_expired, PlmedMessageTexts.errorText("TTL expired")?.textRes)
        assertEquals(
            R.string.plmed_err_not_delivered,
            PlmedMessageTexts.errorText("Delivery result from SC +48601000310: 70")?.textRes
        )
        assertEquals(R.string.plmed_err_not_delivered, PlmedMessageTexts.errorText("Delivery result: 1")?.textRes)
        assertEquals(R.string.plmed_err_bad_number, PlmedMessageTexts.errorText("sendSMS: Invalid phone number")?.textRes)
        assertEquals(
            R.string.plmed_err_no_sim,
            PlmedMessageTexts.errorText("Can't send message: No SIMs found")?.textRes
        )
        assertEquals("TTL expired", PlmedMessageTexts.errorText("TTL expired")?.detail)
        assertNull(PlmedMessageTexts.errorCode("TTL expired")?.let { PlmedMessageTexts.ERROR_TEXTS[it] })
    }

    @Test
    fun `missing Phone permission - W16`() {
        val text = "Brak uprawnienia \u201ETelefon\u201D dla aplikacji"
        for (stored in listOf(
            // divideMessage przed W16 (MessagesService.sendMessage, wyjatek przed petla odbiorcow)
            "Can't send message: getGroupIdLevel1",
            "sendSMS: getGroupIdLevel1",
            "Can't send message: getLine1NumberForDisplay: Neither user 10123 nor current process has " +
                    "android.permission.READ_PHONE_STATE, android.permission.READ_SMS, " +
                    "or android.permission.READ_PHONE_NUMBERS",
        )) {
            val error = PlmedMessageTexts.errorText(stored)
            assertNotNull(stored, error)
            assertEquals(stored, text, plText(error!!.textRes))
            assertEquals(stored, stored, error.detail)
            assertNull(stored, PlmedMessageTexts.errorCode(stored))
        }
        assertEquals("The app has no \u201CPhone\u201D permission", en["plmed_err_no_phone_permission"])
        // kod SmsManager ma pierwszenstwo przed tekstem wyjatku
        val coded = PlmedMessageTexts.errorText("Send result: RESULT_ERROR_GENERIC_FAILURE (READ_PHONE_STATE)")
        assertEquals("RESULT_ERROR_GENERIC_FAILURE", coded?.detail)
        assertEquals(R.string.plmed_err_generic, coded?.textRes)
    }

    @Test
    fun `preview is one line of at most 60 characters`() {
        assertEquals("Krotki tekst", PlmedMessageTexts.preview("Krotki tekst"))
        assertEquals("Linia 1 Linia 2", PlmedMessageTexts.preview("Linia 1\r\nLinia 2\n"))

        val long = "Przypominamy o wizycie w dniu 12.12.2026 o godz. 10:00 w gabinecie nr 3. Prosimy o punktualnosc."
        val preview = PlmedMessageTexts.preview(long)
        assertTrue(preview.endsWith("\u2026"))
        assertEquals(PlmedMessageTexts.PREVIEW_LENGTH + 1, preview.length)
        assertTrue(long.startsWith(preview.dropLast(1)))

        // para zastepcza (emoji) na granicy nie jest rozcinana
        val emoji = "a".repeat(59) + "\uD83D\uDE00" + "b".repeat(10)
        val cut = PlmedMessageTexts.preview(emoji)
        assertEquals("a".repeat(59) + "\u2026", cut)
    }
}
