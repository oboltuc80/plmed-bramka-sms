package me.capcom.smsgateway.helpers

import com.google.i18n.phonenumbers.NumberParseException
import com.google.i18n.phonenumbers.PhoneNumberUtil
import com.google.i18n.phonenumbers.Phonenumber

object PhoneHelper {
    fun filterPhoneNumber(phoneNumber: String, countryCode: String): String {
        val phoneUtil = PhoneNumberUtil.getInstance()
        val region = countryCode.uppercase()
        // PL-Med W15: najpierw reguly R1 / R1b / R2 dla numerow z PL-Med, potem R3 (jak upstream + R-1).
        val number = plmedRules(phoneUtil, phoneNumber, region)
            ?: parseWithFallback(phoneUtil, phoneNumber, region)
        if (!isMobileType(phoneUtil, number)) {
            throw RuntimeException("Invalid phone number type")
        }
        return phoneUtil.format(number, PhoneNumberUtil.PhoneNumberFormat.E164)
    }

    /** Separatory dopuszczalne w zapisie numeru, ktory obsluguja reguly PL-Med. */
    private const val PLAIN_SEPARATORS = " -()."

    /**
     * PL-Med W15: PL-Med (SendSMS_SMSGate) dokleja "+" do kazdego numeru bez "+", takze krajowego.
     * Tylko zapis z cyfr i separatorow, "+" najwyzej na poczatku; inny zapis -> null (R3).
     * R1: "00" na poczatku (z "+" albo bez) -> numer miedzynarodowy: "+" i cyfry bez "00".
     * R1b: "0" + 9 cyfr (z "+" albo bez) -> numer krajowy z 9 cyfr.
     * R2: "+" i dokladnie 9 cyfr -> najpierw numer krajowy (D-W15-1).
     * Wynik R1 musi byc poprawny, R1b i R2 - poprawny i komorkowy; inaczej null i dalej R3.
     */
    private fun plmedRules(
        phoneUtil: PhoneNumberUtil,
        phoneNumber: String,
        region: String,
    ): Phonenumber.PhoneNumber? {
        val trimmed = phoneNumber.trim()
        val plus = trimmed.startsWith("+")
        val body = if (plus) trimmed.substring(1) else trimmed
        if (!body.all { it in '0'..'9' || it in PLAIN_SEPARATORS }) {
            return null
        }
        val digits = body.filter { it in '0'..'9' }
        return when {
            digits.startsWith("00") ->
                parseValid(phoneUtil, "+" + digits.substring(2), region)
            digits.length == 10 && digits.startsWith("0") ->
                parseValid(phoneUtil, digits.substring(1), region)?.takeIf { isMobileType(phoneUtil, it) }
            plus && digits.length == 9 ->
                parseValid(phoneUtil, digits, region)?.takeIf { isMobileType(phoneUtil, it) }
            else -> null
        }
    }

    /** R3: parsowanie jak w upstream; wyjatek albo numer niepoprawny -> plmedNationalFallback (R-1). */
    private fun parseWithFallback(
        phoneUtil: PhoneNumberUtil,
        phoneNumber: String,
        region: String,
    ): Phonenumber.PhoneNumber {
        var parseError: NumberParseException? = null
        val parsed = try {
            phoneUtil.parse(phoneNumber, region)
        } catch (e: NumberParseException) {
            parseError = e
            null
        }
        if (parsed != null && phoneUtil.isValidNumber(parsed)) {
            return parsed
        }
        return plmedNationalFallback(phoneUtil, phoneNumber, region)
            ?: throw RuntimeException("Invalid phone number", parseError)
    }

    private fun parseValid(
        phoneUtil: PhoneNumberUtil,
        number: String,
        region: String,
    ): Phonenumber.PhoneNumber? = try {
        phoneUtil.parse(number, region).takeIf { phoneUtil.isValidNumber(it) }
    } catch (e: NumberParseException) {
        null
    }

    private fun isMobileType(phoneUtil: PhoneNumberUtil, number: Phonenumber.PhoneNumber): Boolean {
        val type = phoneUtil.getNumberType(number)
        return type == PhoneNumberUtil.PhoneNumberType.MOBILE ||
            type == PhoneNumberUtil.PhoneNumberType.FIXED_LINE_OR_MOBILE
    }

    /**
     * PL-Med R-1: numer krajowy z doklejonym "+" bez kodu kraju (np. "+600123456" z PL-Med) po parsowaniu
     * ma kod kraju 60 i jest niepoprawny - ponawiamy jako numer krajowy (cyfry 6-10, kraj karty / sieci).
     */
    private fun plmedNationalFallback(
        phoneUtil: PhoneNumberUtil,
        phoneNumber: String,
        countryCode: String,
    ) = try {
        val digits = phoneNumber.filter { it.isDigit() }
        if (!phoneNumber.trimStart().startsWith("+") || digits.length !in 6..10) {
            null
        } else {
            phoneUtil.parse(digits, countryCode.uppercase()).takeIf { phoneUtil.isValidNumber(it) }
        }
    } catch (e: NumberParseException) {
        null
    }
}
