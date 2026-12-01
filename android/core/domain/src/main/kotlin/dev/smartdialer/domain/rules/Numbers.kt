package dev.smartdialer.domain.rules

import dev.smartdialer.domain.recording.RecordingRegions
import dev.smartdialer.domain.recording.exchangeRegions
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.RegionCode

/**
 * How domestic numbers are written in the user's home numbering plan, which is what lets
 * `(415) 555-0112` and `+1 415 555 0112` be known as one number.
 */
data class DiallingPlan(
    /** Without the `+`. */
    val countryCode: String,
    /** What is dialled before a domestic number. Empty where there is none. */
    val trunkPrefix: String,
    /** What is dialled instead of `+`. */
    val internationalPrefixes: List<String>,
    /** The digits of a complete domestic number, without the trunk prefix. */
    val nationalLength: IntRange,
    /** A domestic number is also complete without the trunk prefix. It then cannot start with 0 or 1. */
    val trunkOptional: Boolean = false,
) {
    init {
        require(countryCode.isNotEmpty() && countryCode.all { it in '0'..'9' }) { "A country code is digits." }
    }

    companion object {
        /** The plan shared by the United States, Canada and others under `+1`. */
        val NorthAmerica = DiallingPlan("1", "1", listOf("011"), 10..10, trunkOptional = true)
    }
}

/** A number in a form that can be compared. */
internal sealed interface ComparableNumber {
    /** [digits] follow the `+`, starting with the country code. */
    data class International(val digits: String) : ComparableNumber

    /** A short code, or a number whose country cannot be told. It is never given a country code. */
    data class Local(val digits: String) : ComparableNumber
}

private val dialable = Regex("\\+?[0-9]+")

/** Fewer digits than this after an international prefix is not read as an international number. */
private const val SHORTEST_INTERNATIONAL = 8

/** The comparable form of [number], or null when it is not a plain number. */
internal fun comparable(number: PhoneNumber, home: DiallingPlan?): ComparableNumber? {
    val text = number.normalized().raw
    if (!dialable.matches(text)) return null
    if (text.startsWith("+")) return ComparableNumber.International(text.drop(1))
    if (home == null) return ComparableNumber.Local(text)
    home.internationalPrefixes
        .firstOrNull { text.startsWith(it) && text.length - it.length >= SHORTEST_INTERNATIONAL }
        ?.let { return ComparableNumber.International(text.drop(it.length)) }
    if (text.startsWith(home.trunkPrefix) && text.length - home.trunkPrefix.length in home.nationalLength) {
        return ComparableNumber.International(home.countryCode + text.drop(home.trunkPrefix.length))
    }
    if (home.trunkOptional && text.length in home.nationalLength && text.first() !in "01") {
        return ComparableNumber.International(home.countryCode + text)
    }
    return ComparableNumber.Local(text)
}

/** Whether two ways of writing a number are the same number. Never compares only the endings. */
internal fun sameNumber(first: PhoneNumber, second: PhoneNumber, home: DiallingPlan?): Boolean {
    if (first.raw.isBlank()) return false
    if (first.raw == second.raw) return true
    val comparableFirst = comparable(first, home) ?: return false
    return comparableFirst == comparable(second, home)
}

/**
 * Whether [number] starts with the rule's [prefix].
 *
 * A prefix with a `+` (or the home international prefix) matches only numbers known to be in that
 * country. A prefix without one is domestic and never matches a foreign number. A prefix or number
 * that is not plain digits matches nothing.
 */
internal fun startsWithPrefix(number: PhoneNumber, prefix: String, home: DiallingPlan?): Boolean {
    var wanted = PhoneNumber(prefix).normalized().raw
    if (!dialable.matches(wanted)) return false
    home?.internationalPrefixes
        ?.firstOrNull { wanted.startsWith(it) && wanted.length > it.length }
        ?.let { wanted = "+" + wanted.drop(it.length) }
    val actual = comparable(number, home) ?: return false
    if (wanted.startsWith("+")) {
        return actual is ComparableNumber.International && actual.digits.startsWith(wanted.drop(1))
    }
    return when (actual) {
        is ComparableNumber.Local -> actual.digits.startsWith(wanted)

        is ComparableNumber.International -> {
            if (home == null || !actual.digits.startsWith(home.countryCode)) return false
            val national = actual.digits.drop(home.countryCode.length)
            national.startsWith(wanted) || (home.trunkPrefix + national).startsWith(wanted)
        }
    }
}

/**
 * Country calling codes that point to one country. `+1` and `+7` are shared and are told apart by
 * what follows them, in [isFrom]. Where another code also serves small territories (such as `+44`),
 * it counts for the main country only.
 */
private val callingCodes: Map<String, String> = mapOf(
    "AD" to "376", "AE" to "971", "AF" to "93", "AL" to "355", "AM" to "374", "AO" to "244", "AR" to "54",
    "AT" to "43", "AU" to "61", "AZ" to "994", "BA" to "387", "BD" to "880", "BE" to "32", "BF" to "226",
    "BG" to "359", "BH" to "973", "BI" to "257", "BJ" to "229", "BN" to "673", "BO" to "591", "BR" to "55",
    "BT" to "975", "BW" to "267", "BY" to "375", "BZ" to "501", "CD" to "243", "CF" to "236", "CG" to "242",
    "CH" to "41", "CI" to "225", "CL" to "56", "CM" to "237", "CN" to "86", "CO" to "57", "CR" to "506",
    "CU" to "53", "CV" to "238", "CY" to "357", "CZ" to "420", "DE" to "49", "DJ" to "253", "DK" to "45",
    "DZ" to "213", "EC" to "593", "EE" to "372", "EG" to "20", "ER" to "291", "ES" to "34", "ET" to "251",
    "FI" to "358", "FJ" to "679", "FR" to "33", "GA" to "241", "GB" to "44", "GE" to "995", "GH" to "233",
    "GM" to "220", "GN" to "224", "GQ" to "240", "GR" to "30", "GT" to "502", "GW" to "245", "GY" to "592",
    "HK" to "852", "HN" to "504", "HR" to "385", "HT" to "509", "HU" to "36", "ID" to "62", "IE" to "353",
    "IL" to "972", "IN" to "91", "IQ" to "964", "IR" to "98", "IS" to "354", "IT" to "39", "JO" to "962",
    "JP" to "81", "KE" to "254", "KG" to "996", "KH" to "855", "KM" to "269", "KP" to "850", "KR" to "82",
    "KW" to "965", "LA" to "856", "LB" to "961", "LI" to "423", "LK" to "94", "LR" to "231", "LS" to "266",
    "LT" to "370", "LU" to "352", "LV" to "371", "LY" to "218", "MA" to "212", "MC" to "377", "MD" to "373",
    "ME" to "382", "MG" to "261", "MK" to "389", "ML" to "223", "MM" to "95", "MN" to "976", "MO" to "853",
    "MR" to "222", "MT" to "356", "MU" to "230", "MV" to "960", "MW" to "265", "MX" to "52", "MY" to "60",
    "MZ" to "258", "NA" to "264", "NE" to "227", "NG" to "234", "NI" to "505", "NL" to "31", "NO" to "47",
    "NP" to "977", "NZ" to "64", "OM" to "968", "PA" to "507", "PE" to "51", "PG" to "675", "PH" to "63",
    "PK" to "92", "PL" to "48", "PS" to "970", "PT" to "351", "PY" to "595", "QA" to "974", "RO" to "40",
    "RS" to "381", "RW" to "250", "SA" to "966", "SC" to "248", "SD" to "249", "SE" to "46", "SG" to "65",
    "SI" to "386", "SK" to "421", "SL" to "232", "SM" to "378", "SN" to "221", "SO" to "252", "SR" to "597",
    "SS" to "211", "SV" to "503", "SY" to "963", "SZ" to "268", "TD" to "235", "TG" to "228", "TH" to "66",
    "TJ" to "992", "TL" to "670", "TM" to "993", "TN" to "216", "TR" to "90", "TW" to "886", "TZ" to "255",
    "UA" to "380", "UG" to "256", "UY" to "598", "UZ" to "998", "VE" to "58", "VN" to "84", "YE" to "967",
    "ZA" to "27", "ZM" to "260", "ZW" to "263",
)

/** The length of a whole `+1` number: the calling code, the area code and the local number. */
private const val NORTH_AMERICAN_LENGTH = 11

/** What may follow `+7` in each of the two countries that share it. */
private val afterSeven = mapOf("RU" to "3489", "KZ" to "67")

/** Whether a rule for [country] can match any number. A rule for another country never applies. */
fun canTellCountry(country: RegionCode): Boolean {
    val code = country.value.trim().uppercase()
    return code in callingCodes || code in afterSeven || code in RecordingRegions.northAmericanPlan
}

/**
 * Whether [number] is known to come from [country]. A country of `+1` is known by the area code of
 * a whole number, so a toll-free or unassigned one is from none. Russia and Kazakhstan are known by
 * what follows `+7`.
 */
internal fun isFrom(number: PhoneNumber, country: RegionCode, home: DiallingPlan?): Boolean {
    val wanted = country.value.trim().uppercase()
    val international = comparable(number, home) as? ComparableNumber.International ?: return false
    val whole = international.digits
    callingCodes[wanted]?.let { return whole.startsWith(it) }
    afterSeven[wanted]?.let { return whole.length > 1 && whole[0] == '7' && whole[1] in it }
    if (whole.length != NORTH_AMERICAN_LENGTH || !whole.startsWith("1")) return false
    val national = whole.drop(1)
    val region = exchangeRegions.entries.firstOrNull { national.startsWith(it.key) }?.value
        ?: RecordingRegions.areaCodes[national.take(3)]
    return region?.substringBefore('-') == wanted
}

/**
 * Widely used emergency numbers. This is a second guard only: the phone's own check decides what is
 * an emergency call, and its answer arrives as [RuleContext.emergencyCallback].
 */
private val emergencyNumbers = setOf("000", "08", "110", "112", "118", "119", "911", "999")

internal fun isWellKnownEmergencyNumber(number: PhoneNumber): Boolean = number.normalized().raw in emergencyNumbers
