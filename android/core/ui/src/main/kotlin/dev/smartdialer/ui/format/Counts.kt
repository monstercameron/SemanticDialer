package dev.smartdialer.ui.format

import android.content.Context
import androidx.annotation.PluralsRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import dev.smartdialer.ui.R

/**
 * Counts that several screens show. A count that only one screen shows belongs in that module's own
 * plurals.
 */
enum class CountOf(@param:PluralsRes val plural: Int) {
    Calls(R.plurals.ui_count_calls),
    OtherCalls(R.plurals.ui_count_other_calls),
    Contacts(R.plurals.ui_count_contacts),
    Messages(R.plurals.ui_count_messages),
    Recordings(R.plurals.ui_count_recordings),
    Rules(R.plurals.ui_count_rules),
    Chosen(R.plurals.ui_count_chosen),
    ToDo(R.plurals.ui_count_to_do),
}

/** "1 call", "3 calls": the right plural form of the language, with its digits. */
@Composable
fun countText(what: CountOf, count: Int): String = pluralStringResource(what.plural, count, count)

/** [countText] for code outside the screens, such as a notification. */
fun countText(context: Context, what: CountOf, count: Int): String =
    context.resources.getQuantityString(what.plural, count, count)
