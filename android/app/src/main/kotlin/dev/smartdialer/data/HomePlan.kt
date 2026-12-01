package dev.smartdialer.data

import android.content.Context
import android.telephony.TelephonyManager
import dev.smartdialer.domain.rules.DiallingPlan

/** The countries and territories that share the `+1` numbering plan. */
private val northAmerican = setOf(
    "AG", "AI", "AS", "BB", "BM", "BS", "CA", "DM", "DO", "GD", "GU", "JM", "KN", "KY", "LC", "MP", "MS", "PR",
    "SX", "TC", "TT", "US", "VC", "VG", "VI",
)

/**
 * How domestic numbers are written in [country], or null where this app does not know. Without a
 * plan, a listed or blocked number matches only a number written the same way.
 */
internal fun diallingPlanFor(country: String?): DiallingPlan? = when (country?.uppercase()) {
    in northAmerican -> DiallingPlan.NorthAmerica
    "AU" -> DiallingPlan("61", "0", listOf("0011"), 9..9)
    "FR" -> DiallingPlan("33", "0", listOf("00"), 9..9)
    "GB" -> DiallingPlan("44", "0", listOf("00"), 9..10)
    else -> null
}

/** The plan of the SIM's country. Never throws. */
internal fun simDiallingPlan(context: Context): DiallingPlan? = try {
    diallingPlanFor(context.getSystemService(TelephonyManager::class.java)?.simCountryIso)
} catch (_: RuntimeException) {
    null
}
