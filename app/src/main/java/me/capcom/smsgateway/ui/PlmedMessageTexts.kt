package me.capcom.smsgateway.ui

import androidx.annotation.StringRes
import me.capcom.smsgateway.R
import me.capcom.smsgateway.domain.ProcessingState

/**
 * PL-Med W13: jedno miejsce tlumaczenia stanow wiadomosci i bledow wysylki na teksty dla recepcji
 * (lista WYCHODZACE i szczegoly wiadomosci).
 *
 * Tylko wyswietlanie. Teksty bledow zapisane w bazie (np. "Send result: RESULT_ERROR_LIMIT_EXCEEDED (...)")
 * i odpowiedzi API (/message, /messages, /inbox) zostaja bez zmian - czyta je PL-Med.
 *
 * Kody bledow: wszystkie z mapowan resultToErrorMessage i mmsErrorToMessage w MessagesService
 * (test PlmedMessageTextsTest porownuje oba zbiory z kodem zrodlowym).
 */
object PlmedMessageTexts {
    /** Polski tekst bledu i oryginal do diagnozy (kod, np. RESULT_ERROR_LIMIT_EXCEEDED, albo caly zapisany tekst). */
    data class ErrorText(@StringRes val textRes: Int, val detail: String)

    /** Dlugosc poczatku tresci w wierszu listy. */
    const val PREVIEW_LENGTH = 60

    @StringRes
    fun stateText(state: ProcessingState): Int = when (state) {
        ProcessingState.Pending -> R.string.plmed_state_pending
        ProcessingState.Processed -> R.string.plmed_state_processed
        ProcessingState.Sent -> R.string.plmed_state_sent
        ProcessingState.Delivered -> R.string.plmed_state_delivered
        ProcessingState.Failed -> R.string.plmed_state_failed
        ProcessingState.Cancelled -> R.string.plmed_state_cancelled
    }

    /**
     * Kod bledu z zapisanego tekstu: po prefiksie "Send result: " albo "MMS send result: " pierwszy wyraz
     * z wielkich liter, cyfr i podkreslen, zakonczony spacja, nawiasem, kropka albo koncem tekstu.
     * Zwraca null, gdy tekst nie zaczyna sie od kodu (np. "TTL expired", "Unknown error code: 5.").
     */
    fun errorCode(stored: String?): String? {
        var rest = stored?.trim().orEmpty()
        for (prefix in CODE_PREFIXES) {
            if (rest.startsWith(prefix)) {
                rest = rest.substring(prefix.length).trimStart()
                break
            }
        }
        return CODE_REGEX.find(rest)?.groupValues?.get(1)
    }

    /** Null, gdy bledu nie zapisano. Nieznany kod albo tekst - "Blad wysylki" z oryginalem w [ErrorText.detail]. */
    fun errorText(stored: String?): ErrorText? {
        val raw = stored?.trim()
        if (raw.isNullOrEmpty()) return null

        errorCode(raw)?.let { code ->
            ERROR_TEXTS[code]?.let { return ErrorText(it, code) }
        }

        PREFIX_TEXTS.firstOrNull { raw.startsWith(it.first) }?.let {
            return ErrorText(it.second, raw)
        }

        CONTAINS_TEXTS.firstOrNull { raw.contains(it.first) }?.let {
            return ErrorText(it.second, raw)
        }

        return ErrorText(R.string.plmed_err_unknown, raw)
    }

    /** Poczatek tresci w jednej linii: znaki konca linii i tabulatory jako spacje, najwyzej [max] znakow + wielokropek. */
    fun preview(text: String, max: Int = PREVIEW_LENGTH): String {
        val oneLine = WHITESPACE_REGEX.replace(text, " ").trim()
        if (oneLine.length <= max) return oneLine

        var end = max
        // nie rozcinaj pary zastepczej (emoji)
        if (end > 0 && Character.isHighSurrogate(oneLine[end - 1])) end--
        return oneLine.substring(0, end).trimEnd() + ELLIPSIS
    }

    private const val ELLIPSIS = "\u2026"

    private val CODE_PREFIXES = listOf("Send result: ", "MMS send result: ")

    private val CODE_REGEX = Regex("^([A-Z][A-Z0-9_]*)(?=[\\s(.]|$)")

    private val WHITESPACE_REGEX = Regex("\\s+")

    /** Zapisane teksty bez kodu SmsManager (MessagesService, PhoneHelper) - po prefiksie. */
    private val PREFIX_TEXTS: List<Pair<String, Int>> = listOf(
        "TTL expired" to R.string.plmed_err_ttl_expired,
        "Delivery result" to R.string.plmed_err_not_delivered,
        "sendSMS: Invalid phone number" to R.string.plmed_err_bad_number,
        "Can't send message: Invalid phone number" to R.string.plmed_err_bad_number,
        "Can't send message: No SIMs found" to R.string.plmed_err_no_sim,
        "Can't send message: SIM " to R.string.plmed_err_no_sim,
        "sendSMS: SIM " to R.string.plmed_err_no_sim,
    )

    /**
     * PL-Med W16: SecurityException bez uprawnienia "Telefon" - tekst wyjatku w dowolnym miejscu zapisu
     * (np. "Can't send message: getGroupIdLevel1" z divideMessage przed W16, "...READ_PHONE_STATE...").
     */
    private val CONTAINS_TEXTS: List<Pair<String, Int>> = listOf(
        "getGroupIdLevel1" to R.string.plmed_err_no_phone_permission,
        "READ_PHONE_STATE" to R.string.plmed_err_no_phone_permission,
    )

    /** Kod SmsManager -> tekst. Klucze = kody z MessagesService (resultToErrorMessage, mmsErrorToMessage). */
    val ERROR_TEXTS: Map<String, Int> = mapOf(
        // SMS - resultToErrorMessage
        "RESULT_ERROR_NONE" to R.string.plmed_err_no_reason,
        "RESULT_ERROR_GENERIC_FAILURE" to R.string.plmed_err_generic,
        "RESULT_ERROR_RADIO_OFF" to R.string.plmed_err_radio_off,
        "RESULT_ERROR_NULL_PDU" to R.string.plmed_err_format,
        "RESULT_ERROR_NO_SERVICE" to R.string.plmed_err_no_service,
        "RESULT_ERROR_LIMIT_EXCEEDED" to R.string.plmed_err_limit_exceeded,
        "RESULT_ERROR_FDN_CHECK_FAILURE" to R.string.plmed_err_fdn,
        "RESULT_ERROR_SHORT_CODE_NOT_ALLOWED" to R.string.plmed_err_short_code,
        "RESULT_ERROR_SHORT_CODE_NEVER_ALLOWED" to R.string.plmed_err_short_code,
        "RESULT_RADIO_NOT_AVAILABLE" to R.string.plmed_err_radio_unavailable,
        "RESULT_NETWORK_REJECT" to R.string.plmed_err_generic,
        "RESULT_INVALID_ARGUMENTS" to R.string.plmed_err_format,
        "RESULT_INVALID_STATE" to R.string.plmed_err_system,
        "RESULT_NO_MEMORY" to R.string.plmed_err_system,
        "RESULT_INVALID_SMS_FORMAT" to R.string.plmed_err_format,
        "RESULT_SYSTEM_ERROR" to R.string.plmed_err_system,
        "RESULT_MODEM_ERROR" to R.string.plmed_err_modem,
        "RESULT_NETWORK_ERROR" to R.string.plmed_err_network,
        "RESULT_ENCODING_ERROR" to R.string.plmed_err_format,
        "RESULT_INVALID_SMSC_ADDRESS" to R.string.plmed_err_smsc,
        "RESULT_OPERATION_NOT_ALLOWED" to R.string.plmed_err_not_allowed,
        "RESULT_INTERNAL_ERROR" to R.string.plmed_err_system,
        "RESULT_NO_RESOURCES" to R.string.plmed_err_system,
        "RESULT_CANCELLED" to R.string.plmed_err_cancelled,
        "RESULT_REQUEST_NOT_SUPPORTED" to R.string.plmed_err_not_allowed,
        "RESULT_NO_BLUETOOTH_SERVICE" to R.string.plmed_err_bluetooth,
        "RESULT_INVALID_BLUETOOTH_ADDRESS" to R.string.plmed_err_bluetooth,
        "RESULT_BLUETOOTH_DISCONNECTED" to R.string.plmed_err_bluetooth,
        "RESULT_UNEXPECTED_EVENT_STOP_SENDING" to R.string.plmed_err_dialog_denied,
        "RESULT_SMS_BLOCKED_DURING_EMERGENCY" to R.string.plmed_err_emergency,
        "RESULT_SMS_SEND_RETRY_FAILED" to R.string.plmed_err_retry_failed,
        "RESULT_REMOTE_EXCEPTION" to R.string.plmed_err_system,
        "RESULT_NO_DEFAULT_SMS_APP" to R.string.plmed_err_no_default_app,
        "RESULT_RIL_RADIO_NOT_AVAILABLE" to R.string.plmed_err_radio_unavailable,
        "RESULT_RIL_SMS_SEND_FAIL_RETRY" to R.string.plmed_err_retry_failed,
        "RESULT_RIL_NETWORK_REJECT" to R.string.plmed_err_generic,
        "RESULT_RIL_INVALID_STATE" to R.string.plmed_err_system,
        "RESULT_RIL_INVALID_ARGUMENTS" to R.string.plmed_err_format,
        "RESULT_RIL_NO_MEMORY" to R.string.plmed_err_system,
        "RESULT_RIL_REQUEST_RATE_LIMITED" to R.string.plmed_err_rate_limited,
        "RESULT_RIL_INVALID_SMS_FORMAT" to R.string.plmed_err_format,
        "RESULT_RIL_SYSTEM_ERR" to R.string.plmed_err_system,
        "RESULT_RIL_ENCODING_ERR" to R.string.plmed_err_format,
        "RESULT_RIL_INVALID_SMSC_ADDRESS" to R.string.plmed_err_smsc,
        "RESULT_RIL_MODEM_ERR" to R.string.plmed_err_modem,
        "RESULT_RIL_NETWORK_ERR" to R.string.plmed_err_network,
        "RESULT_RIL_INTERNAL_ERR" to R.string.plmed_err_modem,
        "RESULT_RIL_REQUEST_NOT_SUPPORTED" to R.string.plmed_err_not_allowed,
        "RESULT_RIL_INVALID_MODEM_STATE" to R.string.plmed_err_modem,
        "RESULT_RIL_NETWORK_NOT_READY" to R.string.plmed_err_no_service,
        "RESULT_RIL_OPERATION_NOT_ALLOWED" to R.string.plmed_err_not_allowed,
        "RESULT_RIL_NO_RESOURCES" to R.string.plmed_err_system,
        "RESULT_RIL_CANCELLED" to R.string.plmed_err_cancelled,
        "RESULT_RIL_SIM_ABSENT" to R.string.plmed_err_no_sim,
        "RESULT_RIL_SIMULTANEOUS_SMS_AND_CALL_NOT_ALLOWED" to R.string.plmed_err_during_call,
        "RESULT_RIL_ACCESS_BARRED" to R.string.plmed_err_access_barred,
        "RESULT_RIL_BLOCKED_DUE_TO_CALL" to R.string.plmed_err_during_call,
        "RESULT_RIL_GENERIC_ERROR" to R.string.plmed_err_modem,

        // MMS - mmsErrorToMessage
        "MMS_ERROR_UNSPECIFIED" to R.string.plmed_err_mms,
        "MMS_ERROR_INVALID_APN" to R.string.plmed_err_mms_apn,
        "MMS_ERROR_UNABLE_CONNECT_MMS" to R.string.plmed_err_mms_connect,
        "MMS_ERROR_HTTP_FAILURE" to R.string.plmed_err_mms_transfer,
        "MMS_ERROR_IO_ERROR" to R.string.plmed_err_mms_transfer,
        "MMS_ERROR_RETRY" to R.string.plmed_err_mms_retry,
        "MMS_ERROR_CONFIGURATION_ERROR" to R.string.plmed_err_mms_config,
        "MMS_ERROR_NO_DATA_NETWORK" to R.string.plmed_err_mms_no_data,
    )
}
