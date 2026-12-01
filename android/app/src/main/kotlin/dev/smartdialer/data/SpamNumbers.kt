package dev.smartdialer.data

import dev.smartdialer.feature.everyday.SpamCheck
import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.NumberList
import dev.smartdialer.model.PhoneNumber
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

/**
 * Checks the numbers the everyday screens have loaded against the spam list as it is now. None is
 * marked while the user has the warning off, or when something cannot be read. Checked again when
 * the [lists] change. Contacts are left to the screens, which never label one.
 */
internal fun spamCheck(
    rules: Flow<BlockingConfig>,
    lists: Flow<List<NumberList>>,
    /** Where the numbers are looked up. */
    context: CoroutineContext = EmptyCoroutineContext,
    isListed: suspend (PhoneNumber) -> Boolean,
) = SpamCheck { numbers ->
    if (numbers.isEmpty()) {
        flowOf(emptySet())
    } else {
        combine(rules.map { it.warnSpam }.distinctUntilChanged(), lists) { warn, imported ->
            if (!warn || imported.isEmpty()) emptySet() else numbers.filter { isListed(it) }.toSet()
        }.catch { emit(emptySet()) }.flowOn(context)
    }
}
