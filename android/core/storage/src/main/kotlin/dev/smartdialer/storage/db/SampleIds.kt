package dev.smartdialer.storage.db

import dev.smartdialer.domain.data.SampleIdException
import dev.smartdialer.domain.data.isSampleId
import dev.smartdialer.model.Party
import dev.smartdialer.model.SavedCall

// The repository contracts are guarded by the Repositories bundle. These guard the other writes.

internal fun refuseSample(vararg ids: String?) {
    ids.forEach { if (it != null && isSampleId(it)) throw SampleIdException(it) }
}

internal fun refuseSample(party: Party) = refuseSample((party as? Party.Known)?.person?.value)

internal fun refuseSample(call: SavedCall) {
    refuseSample(call.party)
    refuseSample(call.place?.place?.value)
}
