package me.capcom.smsgateway.helpers

/**
 * PL-Med W16: podzial zastepczy tresci SMS, gdy SmsManager.divideMessage rzuci SecurityException.
 *
 * Przyczyna (AOSP android14-release): SmsMessage.fragmentText tylko dla UCS-2 z wiecej niz jedna czescia wola
 * hasEmsSupport(); gdy system ma liste no_ems_support_sim_operators (Samsung), ta czyta w procesie aplikacji
 * TelephonyManager.getGroupIdLevel1() - bez uprawnienia "Telefon" (READ_PHONE_STATE) SecurityException
 * "getGroupIdLevel1". Wysylka gotowej listy czesci (sendMultipartTextMessage) tego uprawnienia nie wymaga.
 *
 * Podzial po jednostkach UTF-16 (dlugosc String), bez rozcinania pary zastepczej (emoji):
 *  - tekst pusty -> brak czesci (jak fragmentText),
 *  - do [SINGLE_PART_UNITS] jednostek -> jedna czesc (tekst bez zmian),
 *  - dluzszy -> czesci po najwyzej [MULTI_PART_UNITS] jednostek.
 * Kazda czesc miesci sie w jednym SMS-ie niezaleznie od kodowania (UCS-2 i GSM 7-bit, takze same znaki
 * rozszerzone) i od tego, czy operator obsluguje SMS-y laczone (D-W16-1).
 */
object PlmedSmsSplitter {
    /** SMS z jednej czesci w UCS-2: 140 bajtow = 70 jednostek UTF-16. */
    const val SINGLE_PART_UNITS = 70

    /**
     * Czesc SMS-a wieloczesciowego (D-W16-1): 66, nie 67 jednostek. Przy operatorze bez SMS-ow laczonych
     * (hasEmsSupport() = false - nie do sprawdzenia bez uprawnienia "Telefon") proces telefonu wysyla 2-9 czesci
     * osobno z dopiskiem " x/y" (IccSmsInterfaceManager.sendMultipartTextWithOptions): 66 + 4 = 70 jednostek
     * miesci sie w SMS-ie, 67 + 4 = 71 - nie (getSubmitPdu = null, RESULT_ERROR_GENERIC_FAILURE).
     * Ten sam limit stosuje wtedy fragmentText (134 bajty - 2). Przy SMS-ach laczonych limit to 67.
     */
    const val MULTI_PART_UNITS = 66

    fun split(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        if (text.length <= SINGLE_PART_UNITS) return listOf(text)

        val parts = ArrayList<String>(text.length / MULTI_PART_UNITS + 1)
        var pos = 0
        while (pos < text.length) {
            var end = minOf(pos + MULTI_PART_UNITS, text.length)
            // nie rozcinaj pary zastepczej: wysoka na koncu czesci, niska na poczatku nastepnej
            if (end < text.length
                && Character.isHighSurrogate(text[end - 1])
                && Character.isLowSurrogate(text[end])
            ) {
                end--
            }
            parts.add(text.substring(pos, end))
            pos = end
        }
        return parts
    }
}
