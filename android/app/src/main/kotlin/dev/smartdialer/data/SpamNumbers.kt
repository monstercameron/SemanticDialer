package dev.smartdialer.data

import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.NumberList
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneNumber
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * The numbers of [recent] calls that the spam list marks, for the everyday screens to show. None
 * while the user has the warning off, or when something cannot be read. Checked again when the
 * [lists] change. Contacts are left to the screens, which never label one.
 */
internal fun spamNumbers(
    recent: Flow<List<CallEntry>>,
    rules: Flow<BlockingConfig>,
    lists: Flow<List<NumberList>>,
    isListed: suspend (PhoneNumber) -> Boolean,
): Flow<Set<PhoneNumber>> = combine(
    recent.map { calls -> calls.mapNotNull { (it.party as? Party.Known)?.number }.toSet() }.distinctUntilChanged(),
    rules.map { it.warnSpam }.distinctUntilChanged(),
    lists,
) { numbers, warn, imported ->
    if (!warn || imported.isEmpty()) emptySet() else numbers.filter { isListed(it) }.toSet()
}.catch { emit(emptySet()) }
