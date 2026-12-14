package me.capcom.smsgateway.modules.plmed

import me.capcom.smsgateway.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * PL-Med W16: jeden problem brakujacych uprawnien na ekranie Start i w /plmed/status
 * (PlmedStatusService.permissionProblem) - brak SMS / brak Telefon / brak obu / komplet; kod i teksty PL / EN
 * z res/values-pl i res/values (zwykly JVM, katalog roboczy = app/). Grupy uprawnien jak w zleceniu W16 pkt 3.
 */
class PlmedPermissionProblemTest {
    private fun source(path: String): File =
        listOf(File(path), File("app/$path")).firstOrNull { it.exists() }
            ?: throw AssertionError("brak pliku $path (katalog roboczy: ${File(".").absolutePath})")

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

    private val resNames: Map<Int, String> by lazy {
        R.string::class.java.fields.associate { it.getInt(null) to it.name }
    }

    /** (kod, tekst PL, tekst EN) problemu albo null. */
    private fun texts(smsMissing: Boolean, phoneMissing: Boolean): Triple<String, String?, String?>? =
        PlmedStatusService.permissionProblem(smsMissing, phoneMissing)?.let { (code, res) ->
            val name = resNames[res] ?: throw AssertionError("nieznany identyfikator zasobu $res")
            Triple(code, pl[name], en[name])
        }

    @Test
    fun missingSms() {
        assertEquals(
            Triple("NO_SMS_PERMISSION", "Brak uprawnienia: SMS", "Missing permission: SMS"),
            texts(smsMissing = true, phoneMissing = false)
        )
    }

    @Test
    fun missingPhone() {
        assertEquals(
            Triple("NO_PHONE_PERMISSION", "Brak uprawnienia: Telefon", "Missing permission: Phone"),
            texts(smsMissing = false, phoneMissing = true)
        )
    }

    @Test
    fun missingBoth() {
        assertEquals(
            Triple("NO_SMS_PERMISSION", "Brak uprawnie\u0144: SMS i Telefon", "Missing permissions: SMS and Phone"),
            texts(smsMissing = true, phoneMissing = true)
        )
    }

    @Test
    fun complete() {
        assertNull(texts(smsMissing = false, phoneMissing = false))
    }

    @Test
    fun permissionGroups() {
        assertEquals(
            listOf("android.permission.SEND_SMS", "android.permission.RECEIVE_SMS", "android.permission.READ_SMS"),
            PlmedStatusService.SMS_PERMISSIONS
        )
        // READ_PHONE_NUMBERS od API 33 (Android 13) - jak w HomeFragment.requestPermissionsAndStart
        assertEquals(listOf("android.permission.READ_PHONE_STATE"), PlmedStatusService.phonePermissions(21))
        assertEquals(listOf("android.permission.READ_PHONE_STATE"), PlmedStatusService.phonePermissions(32))
        assertEquals(
            listOf("android.permission.READ_PHONE_STATE", "android.permission.READ_PHONE_NUMBERS"),
            PlmedStatusService.phonePermissions(33)
        )
        assertEquals(
            PlmedStatusService.SMS_PERMISSIONS + PlmedStatusService.phonePermissions(34),
            PlmedStatusService.statusPermissions(34)
        )
    }

    @Test
    fun startButtonAsksForTheSamePermissions() {
        // przycisk Start (upstream) prosi o wszystkie uprawnienia ekranu stanu - prosba przy wejsciu nie pyta o nic
        // ponad to, o co aplikacja prosila dotad
        val text = source("src/main/java/me/capcom/smsgateway/ui/HomeFragment.kt").readText()
        val body = text.substringAfter("private fun requestPermissionsAndStart()")
            .substringBefore("launchPermissionsRequest(permissionsRequired")
        for (p in listOf("SEND_SMS", "RECEIVE_SMS", "READ_SMS", "READ_PHONE_STATE")) {
            assertTrue(p, body.contains("Manifest.permission.$p,"))
        }
        assertTrue(
            body.contains(
                "Manifest.permission.READ_PHONE_NUMBERS.takeIf { Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU }"
            )
        )
    }

    @Test
    fun cloudTextUnchanged() {
        // smak 'cloud' zostaje przy dotychczasowym tekscie (tylko SEND_SMS)
        assertEquals("Brak uprawnienia do wysy\u0142ania SMS", pl["plmed_status_no_sms_permission"])
        assertEquals("SMS permission not granted", en["plmed_status_no_sms_permission"])
    }
}
