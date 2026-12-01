// Which callers are likely spam, as typed data says. A shown name is never read to decide it.

package dev.smartdialer.feature.everyday

import androidx.compose.runtime.staticCompositionLocalOf
import dev.smartdialer.domain.data.samePhone
import dev.smartdialer.model.Contact
import dev.smartdialer.model.Person
import dev.smartdialer.model.PhoneNumber
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The numbers marked as likely spam, such as by screening or an imported list. The app provides
 * them; until it does, no caller is marked. Provide the same flow for as long as pages are shown.
 */
val LocalSpamNumbers = staticCompositionLocalOf<StateFlow<Set<PhoneNumber>>> { MutableStateFlow(emptySet()) }

/** Whether the caller with [number] is among the [spam] numbers. A contact is never labelled. */
internal fun likelySpam(person: Person?, number: PhoneNumber?, spam: Set<PhoneNumber>): Boolean =
    person !is Contact && number != null && spam.any { samePhone(it, number) }
