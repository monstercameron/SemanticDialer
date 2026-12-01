// The words of the recording rules table in the app's language. core:domain keeps the sourced
// English table, which decides nothing by its words; screens show the resources named here.

package dev.smartdialer.ui.format

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import dev.smartdialer.model.Region
import dev.smartdialer.model.RegionCode
import dev.smartdialer.ui.R

internal class RegionWords(@param:StringRes val name: Int, @param:StringRes val note: Int)

/** One entry for each region of the table, by code. */
internal val regionWords: Map<String, RegionWords> = mapOf(
    "US-AL" to RegionWords(R.string.ui_region_name_us_al, R.string.ui_region_note_one_party_guide),
    "US-AK" to RegionWords(R.string.ui_region_name_us_ak, R.string.ui_region_note_one_party_guide),
    "US-AZ" to RegionWords(R.string.ui_region_name_us_az, R.string.ui_region_note_one_party_guide),
    "US-AR" to RegionWords(R.string.ui_region_name_us_ar, R.string.ui_region_note_one_party_guide),
    "US-CA" to RegionWords(R.string.ui_region_name_us_ca, R.string.ui_region_note_confidential_or_mobile),
    "US-CO" to RegionWords(R.string.ui_region_name_us_co, R.string.ui_region_note_one_party_guide),
    "US-CT" to RegionWords(R.string.ui_region_name_us_ct, R.string.ui_region_note_civil_claim_without_warning),
    "US-DE" to RegionWords(R.string.ui_region_name_us_de, R.string.ui_region_note_conflicting_laws),
    "US-DC" to RegionWords(R.string.ui_region_name_us_dc, R.string.ui_region_note_one_party_guide),
    "US-FL" to RegionWords(R.string.ui_region_name_us_fl, R.string.ui_region_note_everyone_on_call),
    "US-GA" to RegionWords(R.string.ui_region_name_us_ga, R.string.ui_region_note_one_party_guide),
    "US-HI" to RegionWords(R.string.ui_region_name_us_hi, R.string.ui_region_note_private_places),
    "US-ID" to RegionWords(R.string.ui_region_name_us_id, R.string.ui_region_note_one_party_guide),
    "US-IL" to RegionWords(R.string.ui_region_name_us_il, R.string.ui_region_note_private_call),
    "US-IN" to RegionWords(R.string.ui_region_name_us_in, R.string.ui_region_note_one_party_guide),
    "US-IA" to RegionWords(R.string.ui_region_name_us_ia, R.string.ui_region_note_one_party_guide),
    "US-KS" to RegionWords(R.string.ui_region_name_us_ks, R.string.ui_region_note_one_party_guide),
    "US-KY" to RegionWords(R.string.ui_region_name_us_ky, R.string.ui_region_note_one_party_guide),
    "US-LA" to RegionWords(R.string.ui_region_name_us_la, R.string.ui_region_note_one_party_guide),
    "US-ME" to RegionWords(R.string.ui_region_name_us_me, R.string.ui_region_note_private_place_devices),
    "US-MD" to RegionWords(R.string.ui_region_name_us_md, R.string.ui_region_note_all_other_parties),
    "US-MA" to RegionWords(R.string.ui_region_name_us_ma, R.string.ui_region_note_felony_unaware),
    "US-MI" to RegionWords(R.string.ui_region_name_us_mi, R.string.ui_region_note_courts_disagree),
    "US-MN" to RegionWords(R.string.ui_region_name_us_mn, R.string.ui_region_note_one_party_guide),
    "US-MS" to RegionWords(R.string.ui_region_name_us_ms, R.string.ui_region_note_one_party_guide),
    "US-MO" to RegionWords(R.string.ui_region_name_us_mo, R.string.ui_region_note_one_party_guide),
    "US-MT" to RegionWords(R.string.ui_region_name_us_mt, R.string.ui_region_note_all_must_know),
    "US-NE" to RegionWords(R.string.ui_region_name_us_ne, R.string.ui_region_note_one_party_guide),
    "US-NV" to RegionWords(R.string.ui_region_name_us_nv, R.string.ui_region_note_everyone_on_phone_call),
    "US-NH" to RegionWords(R.string.ui_region_name_us_nh, R.string.ui_region_note_all_participants),
    "US-NJ" to RegionWords(R.string.ui_region_name_us_nj, R.string.ui_region_note_one_party_guide),
    "US-NM" to RegionWords(R.string.ui_region_name_us_nm, R.string.ui_region_note_one_party_guide),
    "US-NY" to RegionWords(R.string.ui_region_name_us_ny, R.string.ui_region_note_one_party_guide),
    "US-NC" to RegionWords(R.string.ui_region_name_us_nc, R.string.ui_region_note_one_party_guide),
    "US-ND" to RegionWords(R.string.ui_region_name_us_nd, R.string.ui_region_note_one_party_guide),
    "US-OH" to RegionWords(R.string.ui_region_name_us_oh, R.string.ui_region_note_one_party_guide),
    "US-OK" to RegionWords(R.string.ui_region_name_us_ok, R.string.ui_region_note_one_party_guide),
    "US-OR" to RegionWords(R.string.ui_region_name_us_or, R.string.ui_region_note_one_party_guide),
    "US-PA" to RegionWords(R.string.ui_region_name_us_pa, R.string.ui_region_note_all_participants_courts),
    "US-RI" to RegionWords(R.string.ui_region_name_us_ri, R.string.ui_region_note_one_party_guide),
    "US-SC" to RegionWords(R.string.ui_region_name_us_sc, R.string.ui_region_note_one_party_guide),
    "US-SD" to RegionWords(R.string.ui_region_name_us_sd, R.string.ui_region_note_one_party_guide),
    "US-TN" to RegionWords(R.string.ui_region_name_us_tn, R.string.ui_region_note_one_party_guide),
    "US-TX" to RegionWords(R.string.ui_region_name_us_tx, R.string.ui_region_note_one_party_guide),
    "US-UT" to RegionWords(R.string.ui_region_name_us_ut, R.string.ui_region_note_one_party_guide),
    "US-VT" to RegionWords(R.string.ui_region_name_us_vt, R.string.ui_region_note_federal_rule),
    "US-VA" to RegionWords(R.string.ui_region_name_us_va, R.string.ui_region_note_one_party_guide),
    "US-WA" to RegionWords(R.string.ui_region_name_us_wa, R.string.ui_region_note_all_participants_announcement),
    "US-WV" to RegionWords(R.string.ui_region_name_us_wv, R.string.ui_region_note_one_party_guide),
    "US-WI" to RegionWords(R.string.ui_region_name_us_wi, R.string.ui_region_note_one_party_guide),
    "US-WY" to RegionWords(R.string.ui_region_name_us_wy, R.string.ui_region_note_one_party_guide),
    "DE" to RegionWords(R.string.ui_region_name_de, R.string.ui_region_note_criminal_offence),
    "AU" to RegionWords(R.string.ui_region_name_au, R.string.ui_region_note_general_no_recording),
    "GB" to RegionWords(R.string.ui_region_name_gb, R.string.ui_region_note_own_use),
    "IE" to RegionWords(R.string.ui_region_name_ie, R.string.ui_region_note_participant_may),
    "IT" to RegionWords(R.string.ui_region_name_it, R.string.ui_region_note_participant_may),
    "IN" to RegionWords(R.string.ui_region_name_in, R.string.ui_region_note_courts_differ_privacy),
    "CA" to RegionWords(R.string.ui_region_name_ca, R.string.ui_region_note_federal_one_participant),
    "FR" to RegionWords(R.string.ui_region_name_fr, R.string.ui_region_note_consent_presumed),
    "ES" to RegionWords(R.string.ui_region_name_es, R.string.ui_region_note_secrecy_ruling),
    "JP" to RegionWords(R.string.ui_region_name_jp, R.string.ui_region_note_particular_ruling),
    "MX" to RegionWords(R.string.ui_region_name_mx, R.string.ui_region_note_court_draft),
    "SG" to RegionWords(R.string.ui_region_name_sg, R.string.ui_region_note_not_confirmed),
)

/** The name of the region with [code] in the app's language, or null when the table has no such region. */
fun regionNameIn(resources: Resources, code: RegionCode?): String? =
    code?.let { regionWords[it.value] }?.let { resources.getString(it.name) }

/** [regionNameIn] for a screen. */
@Composable
fun regionNameOrNull(code: RegionCode?): String? = code?.let { regionWords[it.value] }?.let { stringResource(it.name) }

/** [regionNameIn] for code that is not composable, such as a search. It follows the app's language. */
@Composable
fun rememberRegionNames(): (RegionCode?) -> String? {
    val resources = LocalResources.current
    val configuration = LocalConfiguration.current
    return remember(resources, configuration) { { code -> regionNameIn(resources, code) } }
}

/** The summary of a region's rule. The table's own English stands in for a region without words. */
@Composable
fun regionNote(region: Region): String = regionWords[region.code.value]?.let { stringResource(it.note) } ?: region.note
