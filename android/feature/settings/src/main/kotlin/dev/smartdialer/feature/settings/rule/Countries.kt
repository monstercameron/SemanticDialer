// Countries as a rule names them: what the user types, and what the rules engine can tell apart.

package dev.smartdialer.feature.settings.rule

import dev.smartdialer.domain.rules.ContactStatus
import dev.smartdialer.domain.rules.IncomingCall
import dev.smartdialer.domain.rules.OrderedRulesEngine
import dev.smartdialer.domain.rules.RuleContext
import dev.smartdialer.domain.rules.RuleReason
import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallRule
import dev.smartdialer.model.CallerVerification
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.RegionCode
import dev.smartdialer.model.RuleAction
import dev.smartdialer.model.RuleId
import dev.smartdialer.model.RuleMatch
import java.time.Instant
import java.time.ZoneOffset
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

    private val matchable = HashMap<RegionCode, Boolean>()

    fun name(code: RegionCode): String = countryName(code, locale)

    /** The country [text] names, or null. */
    fun find(text: String): RegionCode? {
        val wanted = text.trim()
        return byName[wanted.lowercase(locale)] ?: byName[wanted.lowercase(Locale.ROOT)]
    }

    /**
     * Whether a rule for [code] can ever match. Countries that share a calling code with a large
     * neighbor, such as the +1 countries, cannot be told apart by their numbers. The engine is asked
     * itself, with a made-up number for every calling code, so that the two never disagree.
     */
    @Synchronized
    fun canMatch(code: RegionCode): Boolean = matchable.getOrPut(code) {
        val rule = CallRule(RuleId("probe"), RuleMatch.Country(code), RuleAction.Block)
        val engine = OrderedRulesEngine()
        val context = RuleContext(
            config = BlockingConfig(rules = listOf(rule), blockSpam = false),
            contact = ContactStatus.NotContact,
            emergencyCallback = false,
            recentCalls = emptyList(),
            spamMatch = false,
            verification = CallerVerification.NotChecked,
            now = Instant.EPOCH,
            zone = ZoneOffset.UTC,
        )
        (1..999).any {
            val party = Party.Known(PhoneNumber("+${it}5550000"))
            engine.decide(IncomingCall(CallId("probe"), party), context).reason == RuleReason.Rule(rule.id)
        }
    }
}
