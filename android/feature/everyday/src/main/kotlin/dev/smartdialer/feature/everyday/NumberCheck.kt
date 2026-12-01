// Looking up a typed number in the imported lists, on this phone only.

package dev.smartdialer.feature.everyday

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Person
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.res.stringResource
import dev.smartdialer.domain.lists.ListMatch
import dev.smartdialer.domain.lists.NumberLookupResult
import dev.smartdialer.domain.lists.SHORTEST_LISTED_NUMBER
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.format.isolate

/** Asks the imported lists about a number. */
fun interface NumberLookups {
    suspend fun lookUp(number: PhoneNumber): NumberLookupResult
}

/** The look-up of the user's own lists; null where there are none, as on sample pages. */
val LocalNumberLookups = staticCompositionLocalOf<NumberLookups?> { null }

/** What was found about a typed number. */
internal sealed interface NumberCheck {
    /** A contact has it, and lists never name a contact. */
    data class Contact(val name: String) : NumberCheck

    data class Looked(val result: NumberLookupResult) : NumberCheck
}

/** The number in [query] to look up, or null when it is not written as a full number. */
internal fun numberToLookUp(query: String): PhoneNumber? {
    val written = query.trim()
    val number = written.all { it.isDigit() || it in "+-() ." } &&
        written.count(Char::isDigit) >= SHORTEST_LISTED_NUMBER
    return if (number) PhoneNumber(written) else null
}

/** The section of Search that says what the imported lists know about the typed number. */
internal fun LazyListScope.listResults(check: NumberCheck?) {
    if (check == null) return
    item(key = "lists-heading") { SectionTitle(stringResource(R.string.everyday_lookup_title)) }
    item(key = "lists") {
        SegmentedGroup {
            when (check) {
                is NumberCheck.Contact -> ListRow(
                    isolate(check.name),
                    supporting = stringResource(R.string.everyday_lookup_contact),
                    icon = Icons.Rounded.Person,
                )

                is NumberCheck.Looked -> when (val result = check.result) {
                    is NumberLookupResult.Listed -> {
                        if (result.names.size > 1) {
                            ListRow(stringResource(R.string.everyday_lookup_ambiguous), icon = Icons.Rounded.Info)
                        }
                        result.names.forEach { listed ->
                            ListRow(
                                isolate(listed.name),
                                supporting = source(listed.source),
                                icon = Icons.Rounded.Person,
                            )
                        }
                        result.spam?.let {
                            ListRow(
                                stringResource(R.string.everyday_lookup_spam),
                                supporting = source(it),
                                icon = Icons.Rounded.Block,
                            )
                        }
                        result.doNotCall?.let {
                            ListRow(
                                stringResource(R.string.everyday_lookup_do_not_call),
                                supporting = source(it),
                                icon = Icons.Rounded.Info,
                            )
                        }
                    }

                    NumberLookupResult.NotListed ->
                        ListRow(stringResource(R.string.everyday_lookup_none), icon = Icons.Rounded.Info)

                    NumberLookupResult.NotLookable ->
                        ListRow(stringResource(R.string.everyday_lookup_never), icon = Icons.Rounded.Info)

                    NumberLookupResult.Unavailable ->
                        ListRow(stringResource(R.string.everyday_lookup_unavailable), icon = Icons.Rounded.Info)
                }
            }
        }
    }
}

/** Where an answer comes from, and whether only the start of the number is listed. */
@Composable
private fun source(match: ListMatch): String = stringResource(
    if (match.byPrefix) R.string.everyday_lookup_from_prefix else R.string.everyday_lookup_from,
    isolate(match.sourceName),
)
