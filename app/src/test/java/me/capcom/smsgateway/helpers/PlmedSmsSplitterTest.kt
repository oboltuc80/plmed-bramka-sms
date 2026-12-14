package me.capcom.smsgateway.helpers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * PL-Med W16: podzial zastepczy tresci SMS (PlmedSmsSplitter) - gdy divideMessage rzuci SecurityException.
 *
 * Dlugosci z zlecenia (70 / 71 / 134 / 135 / 201 / 400 znakow UCS-2) i granice czesci 66 (D-W16-1: 132 / 133 /
 * 198 / 199), para zastepcza na granicy czesci, tekst pusty. Dla kazdego wyniku niezmienniki:
 * czesci sklejone = tekst, czesc najwyzej 66 jednostek (jedna czesc: najwyzej 70), czesc + dopisek " x/y"
 * (operator bez SMS-ow laczonych, 2-9 czesci) najwyzej 70, zadna para zastepcza nie rozcieta.
 */
class PlmedSmsSplitterTest {
    private val pl = String(charArrayOf(0x142.toChar(), 0x105.toChar(), 0x15B.toChar()))   // l, a, s z ogonkami
    private val emoji = String(Character.toChars(0x1F600))                                  // para zastepcza

    /** Tekst UCS-2 o dlugosci [units] jednostek UTF-16 (polskie litery). */
    private fun ucs2(units: Int): String = buildString { while (length < units) append(pl[length % pl.length]) }

    private fun assertInvariants(text: String, parts: List<String>) {
        assertEquals("sklejone czesci = tekst", text, parts.joinToString(""))
        if (text.isEmpty()) {
            assertTrue("tekst pusty - brak czesci", parts.isEmpty())
            return
        }
        assertTrue("brak pustej czesci", parts.none { it.isEmpty() })
        if (parts.size == 1) {
            assertTrue("jedna czesc najwyzej 70", parts[0].length <= PlmedSmsSplitter.SINGLE_PART_UNITS)
            return
        }
        for ((i, part) in parts.withIndex()) {
            assertTrue("czesc $i: ${part.length} > 66", part.length <= PlmedSmsSplitter.MULTI_PART_UNITS)
            if (parts.size < 10) {
                val page = " ${i + 1}/${parts.size}"
                assertTrue("czesc $i z dopiskiem \"$page\" > 70", part.length + page.length <= 70)
            }
            assertFalse("czesc $i konczy sie wysoka polowka pary", Character.isHighSurrogate(part.last()))
            assertFalse("czesc $i zaczyna sie niska polowka pary", Character.isLowSurrogate(part.first()))
        }
    }

    private fun check(units: Int, expectedParts: Int) {
        val text = ucs2(units)
        assertEquals(units, text.length)
        val parts = PlmedSmsSplitter.split(text)
        assertEquals("$units jednostek", expectedParts, parts.size)
        assertInvariants(text, parts)
    }

    @Test
    fun lengthsFromOrder() {
        check(70, 1)
        check(71, 2)
        check(134, 3)    // system przy SMS-ach laczonych: 2 (po 67) - D-W16-1
        check(135, 3)
        check(201, 4)    // system przy SMS-ach laczonych: 3 - D-W16-1
        check(400, 7)    // system przy SMS-ach laczonych: 6 - D-W16-1
    }

    @Test
    fun partBoundaries66() {
        check(1, 1)
        check(66, 1)
        check(132, 2)
        check(133, 3)
        check(198, 3)
        check(199, 4)
        check(594, 9)    // 9 czesci - ostatnia liczba czesci z dopiskiem " x/y"
        check(595, 10)
        check(1000, 16)
    }

    @Test
    fun partsAreExactly66UnitsExceptLast() {
        val parts = PlmedSmsSplitter.split(ucs2(200))
        assertEquals(listOf(66, 66, 66, 2), parts.map { it.length })
    }

    @Test
    fun singlePartIsTextUnchanged() {
        val text = ucs2(70)
        assertEquals(listOf(text), PlmedSmsSplitter.split(text))
    }

    @Test
    fun emptyText() {
        assertEquals(emptyList<String>(), PlmedSmsSplitter.split(""))
    }

    @Test
    fun surrogatePairOnPartBoundaryIsNotCut() {
        // wysoka polowka na indeksie 65, niska na 66 - granica czesci 66 rozcielaby emoji
        val text = ucs2(65) + emoji + ucs2(10)
        assertEquals(77, text.length)
        val parts = PlmedSmsSplitter.split(text)
        assertEquals(listOf(65, 12), parts.map { it.length })
        assertTrue(parts[1].startsWith(emoji))
        assertInvariants(text, parts)
    }

    @Test
    fun surrogatePairEndingExactlyOnBoundaryStaysInPart() {
        // emoji na indeksach 64-65 - konczy sie na granicy, czesc ma pelne 66 jednostek
        val text = ucs2(64) + emoji + ucs2(10)
        val parts = PlmedSmsSplitter.split(text)
        assertEquals(listOf(66, 10), parts.map { it.length })
        assertTrue(parts[0].endsWith(emoji))
        assertInvariants(text, parts)
    }

    @Test
    fun onlyEmojis() {
        // same pary zastepcze: granica 66 wypada miedzy parami - bez skracania
        val text = emoji.repeat(100)
        val parts = PlmedSmsSplitter.split(text)
        assertEquals(listOf(66, 66, 66, 2), parts.map { it.length })
        assertInvariants(text, parts)
        // przesuniecie o jedna jednostke - pierwsza granica wypada w srodku pary (czesc 65), dalej znow po parach
        val shifted = "a" + emoji.repeat(100)
        val shiftedParts = PlmedSmsSplitter.split(shifted)
        assertEquals(listOf(65, 66, 66, 4), shiftedParts.map { it.length })
        assertInvariants(shifted, shiftedParts)
    }

    @Test
    fun unpairedSurrogateIsNotTreatedAsPair() {
        // samotna wysoka polowka (bez niskiej) na granicy - nie ma czego chronic, podzial po 66
        val text = ucs2(65) + Character.toChars(0xD83D)[0] + "x" + ucs2(10)
        val parts = PlmedSmsSplitter.split(text)
        assertEquals(66, parts[0].length)
        assertEquals(text, parts.joinToString(""))
    }

    @Test
    fun gsmTextAlsoFits() {
        // tekst bez polskich liter (GSM 7-bit) - do podzialu zastepczego w praktyce nie trafia (D-W16-2), ale
        // czesci po 66 znakow mieszcza sie w SMS-ie GSM takze przy samych znakach rozszerzonych (66 x 2 = 132 septety)
        val text = "Przypomnienie o wizycie [] {} ".repeat(10)
        val parts = PlmedSmsSplitter.split(text)
        assertInvariants(text, parts)
    }

    @Test
    fun randomTextsKeepInvariants() {
        val random = Random(20261214)
        val alphabet = listOf("a", "Z", " ", ".", "1", pl, emoji, "\n", "e" + String(charArrayOf(0x301.toChar())))
        repeat(2000) {
            val target = random.nextInt(0, 700)
            val text = buildString { while (length < target) append(alphabet[random.nextInt(alphabet.size)]) }
            assertInvariants(text, PlmedSmsSplitter.split(text))
        }
    }
}
