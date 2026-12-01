package dev.smartdialer.domain.recording

import dev.smartdialer.model.ConsentRule
import dev.smartdialer.model.Region
import dev.smartdialer.model.RegionCode

/** The recording rules table and the guess of a region from a number. */
object RecordingRegions {
    val all: List<Region> get() = regionTable

    private val byCode: Map<RegionCode, Region> by lazy { regionTable.associateBy { it.code } }

    fun byCode(code: RegionCode?): Region? = byCode[code]

    /** What the entry for [code] was compared with. Every entry of [all] has one. */
    fun reviewOf(code: RegionCode?): RegionReview? = regionReviews[code]

    /** The state, province, territory or country of each assigned area code of calling code 1. */
    internal val areaCodes: Map<String, String> by lazy {
        areaCodesByRegion.flatMap { (region, codes) -> codes.trim().split(' ').map { it to region } }.toMap()
    }

    /** Calling codes that say enough by themselves. Those in [sharedPlanNumbers] do not. */
    private val countryCodes =
        mapOf("33" to "FR", "34" to "ES", "49" to "DE", "52" to "MX", "61" to "AU", "65" to "SG", "81" to "JP")

    /** Italy's calling code. The 0 that starts a fixed number there is part of the number. */
    private const val ITALY = "39"

    /** The members of the North American Numbering Plan, with the United States territories. */
    internal val northAmericanPlan: Set<String> by lazy { areaCodes.values.map { it.substringBefore('-') }.toSet() }

    /** Australia, and its external territories. */
    private val australianCodes = listOf("61", "672")

    /** What may stand before another country's code: Australia's prefix, the common one and North America's. */
    private val prefixesBeforeAustralia = listOf("0011", "00", "011")

    /** `61` and the nine digits of an Australian geographic or mobile number. */
    private const val BARE_AUSTRALIAN_LENGTH = 11

    /** An Australian geographic or mobile number as it is dialled inside the country. */
    private val australianNationalNumber = Regex("0[23478][0-9]{8}")

    /**
     * A guess from the country code, or from the area code of a North American number. Null when
     * neither is recognised. Mobile numbers move. Where a number can be read more than one way, the
     * stricter reading is taken.
     *
     * The guess is an entry of [all] where there is one: a state of the United States or a country,
     * so a Canadian number is `CA`. Otherwise it is a country or territory without an entry, which
     * counts as unknown: for example `JM` or `PR`. An area code that is not in the data, which
     * includes one not yet in service, gets no guess.
     *
     * The area codes in [officiallyPlacedAreaCodes] were added or given a state after the owner's
     * rule that a review may only make a call stricter. Where such a state is one-party the guess
     * stays `US`, which is unknown, until the owner accepts the one-party rule for it.
     *
     * A British, Irish, Italian or Indian number is guessed only when it is a whole fixed or mobile
     * number there, so unassigned numbers are not taken for theirs, nor are those of Guernsey,
     * Jersey, the Isle of Man, San Marino and the Vatican. The numbering data is
     * [areaCodesByRegion] and [sharedPlanNumbers]; tools/extract-numbering-data.py and
     * data/numbering-nanpa.json say where it is from.
     *
     * [yourRegions] is where the user is; a null entry is a part that is not known. A number without
     * a country code is read as North American only if every entry is in the North American Numbering
     * Plan, and `011` counts as an international prefix only then. `0011` counts as one when any
     * entry is Australia, and the destination follows it.
     *
     * A number is Australian whenever it plausibly is: `61` or `672` after `+`, `00`, `011` or
     * `0011`; outside North America, eleven bare digits starting `61`; and, while any part of where
     * the user is is unknown or Australian, ten bare digits starting `02`, `03`, `04`, `07` or `08`,
     * which is how fixed and mobile numbers are written there.
     *
     * Sources, checked 2026-12-01 (the first two through search excerpts, not opened in full):
     * - `0011` is Australia's international access code: Telecommunications Numbering Plan,
     *   https://www.legislation.gov.au/F2025L00409 (the current plan).
     * - `61` is Australia and `672` the Australian External Territories: ITU-T list of E.164 assigned
     *   country codes, https://www.itu.int/dms_pub/itu-t/opb/sp/t-sp-e.164d-2016-pdf-e.pdf
     * - North American Numbering Plan members: https://nanpa.com/about
     */
    fun guessFromNumber(number: String, yourRegions: List<RegionCode?>): RegionCode? {
        // Digits of any script count, as does a full-width plus.
        val dialled = buildString {
            for (char in number) {
                val digit = Character.digit(char, 10)
                if (digit >= 0) append(digit)
                if (char == '+' || char == '＋') append('+')
            }
        }
        val inNorthAmerica = yourRegions.isNotEmpty() && yourRegions.all { countryOf(it) in northAmericanPlan }
        val inAustralia = yourRegions.any { countryOf(it) == "AU" }
        val unsure = yourRegions.isEmpty() || yourRegions.any { it == null }
        if (couldBeAustralian(dialled, inNorthAmerica) ||
            ((unsure || inAustralia) && australianNationalNumber.matches(dialled))
        ) {
            return RegionCode("AU")
        }

        val prefix = when {
            dialled.startsWith("+") -> "+"
            inAustralia && dialled.startsWith("0011") -> "0011"
            dialled.startsWith("00") -> "00"
            inNorthAmerica && dialled.startsWith("011") -> "011"
            else -> null
        }
        val digits = dialled.removePrefix(prefix.orEmpty()).filter { it != '+' }
        if (prefix != null && !digits.startsWith("1")) return fromCountryCode(digits)?.let(::entryFor)
        if (prefix == null && !inNorthAmerica) return null
        // Only a complete ten-digit number, with or without the leading 1, has an area code.
        val national = if (digits.length == 11 && digits.startsWith("1")) digits.drop(1) else digits
        return if (national.length == 10) fromAreaCode(national)?.let(::entryFor) else null
    }

    /** [national] is the ten digits after the calling code 1. */
    private fun fromAreaCode(national: String): String? =
        exchangeRegions.entries.firstOrNull { national.startsWith(it.key) }?.value ?: placeOf(national.take(3))

    /** The place of [areaCode], or only its country while a newly placed one-party state waits. */
    private fun placeOf(areaCode: String): String? {
        val region = areaCodes[areaCode] ?: return null
        val awaitsOwner =
            areaCode in officiallyPlacedAreaCodes && byCode[RegionCode(region)]?.rule == ConsentRule.One
        return if (awaitsOwner) region.substringBefore('-') else region
    }

    /** [digits] start with a calling code other than 1. */
    private fun fromCountryCode(digits: String): String? {
        for (length in listOf(3, 2)) {
            val code = digits.take(length)
            countryCodes[code]?.let { return it }
            val plan = sharedPlanNumbers[code] ?: continue
            val rest = digits.drop(length)
            // A national trunk 0 is often written after the calling code, as in +44 (0) 20.
            val national = if (code == ITALY) rest else rest.removePrefix("0")
            return plan.firstOrNull { (_, numbers) -> numbers.matches(national) }?.first
        }
        return null
    }

    /** The entry of the rules table for [region], or its country where it has none of its own. */
    private fun entryFor(region: String): RegionCode {
        val own = RegionCode(region)
        return if (own in byCode) own else RegionCode(region.substringBefore('-'))
    }

    private fun couldBeAustralian(dialled: String, inNorthAmerica: Boolean): Boolean {
        val plus = dialled.startsWith("+")
        val digits = dialled.filter { it != '+' }
        fun australian(code: String) = australianCodes.any { code.startsWith(it) }
        return (plus && australian(digits)) ||
            prefixesBeforeAustralia.any { digits.startsWith(it) && australian(digits.removePrefix(it)) } ||
            (!plus && !inNorthAmerica && digits.length == BARE_AUSTRALIAN_LENGTH && digits.startsWith("61"))
    }

    /** The country of a region code: `US` for `US-CA`. */
    internal fun countryOf(region: RegionCode?): String? = region?.value?.trim()?.substringBefore('-')?.uppercase()
}
