// Which callers are likely spam, as typed data says. A shown name is never read to decide it.

package dev.smartdialer.feature.everyday

import androidx.compose.runtime.staticCompositionLocalOf
import dev.smartdialer.domain.data.samePhone
import dev.smartdialer.model.Contact
import dev.smartdialer.model.Person
import dev.smartdialer.model.PhoneNumber
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart

/**
 * Says which numbers are marked as likely spam, such as by an imported list. A page asks about the
 * numbers it has loaded, however old their calls are.
 */
fun interface SpamCheck {
    /** Those of [numbers] that are marked now, and again each time that may have changed. */
    fun marked(numbers: Set<PhoneNumber>): Flow<Set<PhoneNumber>>

    companion object {
        val None = SpamCheck { flowOf(emptySet()) }
    }
}

/**
 * The app provides the check; until it does, no caller is marked. Provide the same one for as long
 * as pages are shown.
 */
val LocalSpamCheck = staticCompositionLocalOf { SpamCheck.None }

/** Whether the caller with [number] is among the [spam] numbers. A contact is never labelled. */
internal fun likelySpam(person: Person?, number: PhoneNumber?, spam: Set<PhoneNumber>): Boolean =
    person !is Contact && number != null && spam.any { samePhone(it, number) }

/**
 * Each value with the marked ones among its [numbers]. No value waits for the check: it comes with
 * what was marked before, and again once its own numbers have been checked.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun <T> Flow<T>.withSpam(spam: SpamCheck, numbers: (T) -> Set<PhoneNumber>): Flow<Pair<T, Set<PhoneNumber>>> =
    flow {
        val wanted = MutableStateFlow(emptySet<PhoneNumber>())
        val marks = wanted.flatMapLatest { spam.marked(it) }.onStart { emit(emptySet()) }
        emitAll(onEach { wanted.value = numbers(it) }.combine(marks, ::Pair))
    }
