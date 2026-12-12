package me.capcom.smsgateway.helpers

import com.google.i18n.phonenumbers.PhoneNumberUtil
import com.google.i18n.phonenumbers.Phonemetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.regex.Pattern

/**
 * PL-Med W15: numery z PL-Med (SendSMS_SMSGate dokleja "+" do numeru bez kodu kraju).
 *
 * Prefiksy: wszystkie trzycyfrowe poczatki polskich numerow komorkowych wg metadanych libphonenumber
 * dla PL - PhoneMetadata.mobile.nationalNumberPattern, dopasowanie czesciowe (Matcher.hitEnd).
 * Gdyby metadane byly niedostepne, zrodlem jest PhoneNumberUtil.getNumberType dla 100..999.
 * Numery: prefiks + dwie kolejne cyfry 00..99 + "1234", tylko typu MOBILE / FIXED_LINE_OR_MOBILE.
 * Kazdy numer w 9 postaciach zapisu -> zawsze +48 + 9 cyfr.
 * Wiersze "W15|..." na standardowym wyjsciu to tabela do raportu (widoczna przy showStandardStreams).
 */
internal class PlmedPhonePrefixesTest {

    private val util = PhoneNumberUtil.getInstance()

    private val forms: List<Pair<String, (String) -> String>> = listOf(
        "NNNNNNNNN" to { n: String -> n },
        "+NNNNNNNNN" to { n: String -> "+$n" },
        "48NNNNNNNNN" to { n: String -> "48$n" },
        "+48NNNNNNNNN" to { n: String -> "+48$n" },
        "0048NNNNNNNNN" to { n: String -> "0048$n" },
        "+0048NNNNNNNNN" to { n: String -> "+0048$n" },
        "0NNNNNNNNN" to { n: String -> "0$n" },
        "+0NNNNNNNNN" to { n: String -> "+0$n" },
        "+48 NNN NNN NNN" to { n: String ->
            "+48 " + n.substring(0, 3) + " " + n.substring(3, 6) + " " + n.substring(6)
        },
    )

    private class Prefix(val prefix: String, val numbers: List<String>)

    private fun isMobile(national: String): Boolean = try {
        val type = util.getNumberType(util.parse(national, "PL"))
        type == PhoneNumberUtil.PhoneNumberType.MOBILE ||
            type == PhoneNumberUtil.PhoneNumberType.FIXED_LINE_OR_MOBILE
    } catch (e: Exception) {
        false
    }

    /** Wzorzec komorek PL z metadanych biblioteki albo null, gdy niedostepny. */
    private fun metadataPattern(): String? = try {
        val method = PhoneNumberUtil::class.java
            .getDeclaredMethod("getMetadataForRegion", String::class.java)
        method.isAccessible = true
        (method.invoke(util, "PL") as? Phonemetadata.PhoneMetadata)?.mobile?.nationalNumberPattern
    } catch (e: ReflectiveOperationException) {
        null
    }

    /** Numery komorkowe z prefiksem: prefiks + 00..99 + koncowka (pierwsza koncowka, ktora cos daje). */
    private fun numbersFor(prefix: String): List<String> {
        for (tail in listOf("1234", "5678", "0000", "9999")) {
            val list = (0..99)
                .map { prefix + it.toString().padStart(2, '0') + tail }
                .filter { isMobile(it) }
            if (list.isNotEmpty()) return list
        }
        return emptyList()
    }

    private fun normalize(input: String): String = try {
        PhoneHelper.filterPhoneNumber(input, "PL")
    } catch (e: Exception) {
        "EXC:" + e.message
    }

    @Test
    fun allPolishMobilePrefixesInAllFormsGivePlus48() {
        val pattern = metadataPattern()
        val candidates = (100..999).map { it.toString() }
        val fromSource = if (pattern == null) {
            candidates
        } else {
            val compiled = Pattern.compile(pattern)
            candidates.filter { c -> compiled.matcher(c).let { m -> m.matches() || m.hitEnd() } }
        }
        val all = fromSource.map { Prefix(it, numbersFor(it)) }
        val used = all.filter { it.numbers.isNotEmpty() }
        val problems = mutableListOf<String>()
        if (pattern != null) {
            val empty = all.filter { it.numbers.isEmpty() }.map { it.prefix }
            if (empty.isNotEmpty()) problems += "prefiksy z metadanych bez numeru komorkowego: $empty"
        }

        println("W15|SOURCE|" + (pattern?.let { "PhoneMetadata(PL).mobile.nationalNumberPattern=$it" }
            ?: "PhoneNumberUtil.getNumberType(100..999)"))
        println("W15|PREFIXES|${used.size}|" + used.joinToString(",") { it.prefix })
        println("W15|NUMBERS|" + used.sumOf { it.numbers.size })

        for ((name, make) in forms) {
            var numbersOk = 0
            var numbersBad = 0
            val badPrefixes = mutableListOf<String>()
            for (p in used) {
                var ok = 0
                var exc = 0
                var other = 0
                var exampleExc = ""
                var exampleOther = ""
                for (national in p.numbers) {
                    val input = make(national)
                    val actual = normalize(input)
                    when {
                        actual == "+48$national" -> ok++
                        actual.startsWith("EXC:") -> {
                            exc++
                            if (exampleExc.isEmpty()) exampleExc = "$input -> $actual"
                        }
                        else -> {
                            other++
                            if (exampleOther.isEmpty()) exampleOther = "$input -> $actual"
                        }
                    }
                }
                numbersOk += ok
                numbersBad += exc + other
                if (exc + other > 0) {
                    badPrefixes += p.prefix
                    println(
                        "W15|BAD|$name|${p.prefix}|n=${p.numbers.size}|ok=$ok|exc=$exc|other=$other" +
                            "|$exampleExc|$exampleOther"
                    )
                }
            }
            println(
                "W15|FORM|$name|prefixes_bad=${badPrefixes.size}|numbers_ok=$numbersOk" +
                    "|numbers_bad=$numbersBad|" + badPrefixes.joinToString(",")
            )
            if (badPrefixes.isNotEmpty()) {
                problems += "$name: ${badPrefixes.size} prefiksow (${badPrefixes.joinToString(",")})"
            }
        }

        assertTrue("za malo prefiksow: ${used.size}", used.size >= 50)
        for (must in listOf("600", "694", "699", "884", "885", "887", "889", "502", "508")) {
            assertTrue("brak prefiksu $must", used.any { it.prefix == must })
        }
        if (problems.isNotEmpty()) fail(problems.joinToString("; "))
    }

    /** Komorki zagraniczne (pelne numery z kodem kraju, >= 10 cyfr) bez zmian. */
    @Test
    fun foreignMobileNumbersUnchanged() {
        val cases = mutableMapOf(
            "+447911123456" to "+447911123456", // UK
            "+44 7911 123456" to "+447911123456",
            "+4915123456789" to "+4915123456789", // DE
            "+49 171 1234567" to "+491711234567",
            "+380501234567" to "+380501234567", // UA
            "+380 67 123 4567" to "+380671234567",
            "+12015550123" to "+12015550123", // US
            "+1 231-232-2334" to "+12312322334",
            "+420601123456" to "+420601123456", // CZ
            "+420 731 123 456" to "+420731123456",
        )
        for (region in listOf("GB", "DE", "UA", "US", "CZ")) {
            val example = util.getExampleNumberForType(region, PhoneNumberUtil.PhoneNumberType.MOBILE)
            val e164 = util.format(example, PhoneNumberUtil.PhoneNumberFormat.E164)
            cases[e164] = e164
            cases[util.format(example, PhoneNumberUtil.PhoneNumberFormat.INTERNATIONAL)] = e164
        }
        cases.forEach { (input, expected) -> assertEquals("dla $input", expected, normalize(input)) }
    }

    /** Bez "+" - zachowanie upstream (te same wyniki przed i po W15). */
    @Test
    fun withoutPlusUpstreamBehaviour() {
        val cases = mapOf(
            "694269756" to "+48694269756",
            "694 269 756" to "+48694269756",
            "48694269756" to "+48694269756",
            "884123456" to "+48884123456",
            "600123456" to "+48600123456",
            "0048694269756" to "+48694269756",
            "123" to "EXC:Invalid phone number",
        )
        cases.forEach { (input, expected) ->
            val actual = normalize(input)
            if (expected.startsWith("EXC:")) {
                assertTrue("dla $input: $actual", actual.startsWith("EXC:"))
            } else {
                assertEquals("dla $input", expected, actual)
            }
        }
    }

    /** Reguly W15 (R1, R1b, R2, R3) na przykladach ze zgloszenia. */
    @Test
    fun plmedRules() {
        val cases = mapOf(
            "+694269756" to "+48694269756", // zgloszenie 2026-12-11: "Could not interpret numbers after plus-sign."
            "+884123456" to "+48884123456",
            "+0048694269756" to "+48694269756", // R1
            "+00447911123456" to "+447911123456", // R1, numer zagraniczny
            "00447911123456" to "+447911123456",
            "0694269756" to "+48694269756", // R1b
            "+0694269756" to "+48694269756",
            "+502181719" to "+48502181719", // R2 (wczesniej R-1: Gwatemala, niepoprawny)
            "+508551234" to "+48508551234", // R2 przed +508 (Saint-Pierre i Miquelon), D-W15-1
        )
        cases.forEach { (input, expected) -> assertEquals("dla $input", expected, normalize(input)) }
        for (input in listOf("+123", "+0", "+00", "")) {
            assertEquals("dla '$input'", "EXC:Invalid phone number", normalize(input))
        }
        assertEquals("EXC:Invalid phone number type", normalize("+48221234567")) // stacjonarny
        assertEquals("EXC:Invalid phone number type", normalize("+221234567"))
    }
}
