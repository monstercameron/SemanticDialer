// Countries as a rule names them: what the user types, and what the rules engine can tell apart.

package dev.smartdialer.feature.settings.rule

import dev.smartdialer.domain.rules.canTellCountry
import dev.smartdialer.model.RegionCode
import java.util.Locale

/** The country's name in [locale], or the code itself when it is not a country's. */
internal fun countryName(code: RegionCode, locale: Locale): String {
    if (code.value !in Locale.getISOCountries()) return code.value
    return Locale.Builder().setRegion(code.value).build().getDisplayCountry(locale)
}

/** Finds countries by name or two-letter code, in [locale] or in English. */
internal class Countries(private val locale: Locale) {
    private val byName: Map<String, RegionCode> by lazy {
        buildMap {
            Locale.getISOCountries().forEach { code ->
                val region = RegionCode(code)
                put(code.lowercase(Locale.ROOT), region)
                put(countryName(region, Locale.ENGLISH).lowercase(Locale.ENGLISH), region)
                put(countryName(region, locale).lowercase(locale), region)
            }
        }
    }

    fun name(code: RegionCode): String = countryName(code, locale)

    /** The country [text] names, or null. */
    fun find(text: String): RegionCode? {
        val wanted = text.trim()
        return byName[wanted.lowercase(locale)] ?: byName[wanted.lowercase(Locale.ROOT)]
    }

    /**
     * Whether a rule for [code] can ever match. Some countries and territories share a calling code
     * with a neighbor and cannot be told apart by their numbers. The rules answer this themselves,
     * so that the two never disagree.
     */
    fun canMatch(code: RegionCode): Boolean = canTellCountry(code)
}
