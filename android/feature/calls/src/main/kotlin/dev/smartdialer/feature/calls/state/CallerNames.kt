package dev.smartdialer.feature.calls.state

import dev.smartdialer.model.Party
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.PhoneNumber
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Who has a number. [name] is null for someone known only by it. */
data class KnownCaller(val person: PersonId, val name: String?, val isContact: Boolean)

/** Looks up the numbers of live calls, once each. */
class CallerNames(
    calls: Flow<List<PhoneCall>>,
    private val lookup: suspend (PhoneNumber) -> KnownCaller?,
    scope: CoroutineScope,
) {
    private val found = MutableStateFlow<Map<PhoneNumber, KnownCaller?>>(emptyMap())

    /** The numbers looked up so far. A null value means nobody is known to have it. */
    val known: StateFlow<Map<PhoneNumber, KnownCaller?>> = found.asStateFlow()

    private val asked = mutableSetOf<PhoneNumber>()

    init {
        scope.launch {
            calls.collect { live ->
                live.mapNotNull { (it.party as? Party.Known)?.number }
                    .filter(asked::add)
                    .forEach { number -> launch { found.update { it + (number to lookup(number)) } } }
            }
        }
    }
}
