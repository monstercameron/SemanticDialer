/*
 * What a merging import makes of two versions of the same thing (docs/export-format.md). The rule
 * is that this phone's version wins and the file only fills what is missing. The exceptions only
 * ever add a restriction on recording: merging never loosens one of this phone's.
 */
package dev.smartdialer.domain.export

import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.ConsentAction
import dev.smartdialer.model.PersonPrefs
import dev.smartdialer.model.Place
import dev.smartdialer.model.RecordingRuleSettings
import dev.smartdialer.model.VoiceMessage

/**
 * One person's choices: each one set on this phone stays, and each one not set is taken from the
 * file. "Ring through silent" cannot be told from not set, so this phone's stays.
 */
fun mergePrefs(local: PersonPrefs, imported: PersonPrefs): PersonPrefs {
    require(local.person == imported.person) { "These are different people." }
    return local.copy(
        note = local.note.ifBlank { imported.note },
        sim = local.sim ?: imported.sim,
        region = local.region ?: imported.region,
        sound = local.sound.copy(
            mode = local.sound.mode ?: imported.sound.mode,
            tone = local.sound.tone ?: imported.sound.tone,
            pattern = local.sound.pattern ?: imported.sound.pattern,
        ),
    )
}

/** This phone's place, which also never records if the file's did not. */
fun mergePlace(local: Place, imported: Place): Place {
    require(local.id == imported.id) { "These are different places." }
    return local.copy(neverRecord = local.neverRecord || imported.neverRecord)
}

/**
 * This phone's rules first, so that they are checked first, then the file's rules that are neither
 * here under the same id nor already here in other words. Blocked numbers are joined. The switches
 * stay as on this phone.
 */
fun mergeBlocking(local: BlockingConfig, imported: BlockingConfig): BlockingConfig {
    val ids = local.rules.map { it.id }.toSet()
    val same = local.rules.map { Triple(it.match, it.action, it.schedule) }.toSet()
    val rules = imported.rules.filter { it.id !in ids && Triple(it.match, it.action, it.schedule) !in same }
    val numbers = local.blockedNumbers.map { it.normalized() }.toMutableSet()
    val blocked = imported.blockedNumbers.filter { numbers.add(it.normalized()) }
    return local.copy(rules = local.rules + rules, blockedNumbers = local.blockedNumbers + blocked)
}

private fun stricter(first: ConsentAction, second: ConsentAction) = maxOf(first, second, compareBy { strictness(it) })

private fun strictness(action: ConsentAction): Int = when (action) {
    ConsentAction.Quiet -> 0
    ConsentAction.Announce -> 1
    ConsentAction.Off -> 2
}

/** For each outcome the stricter of the two choices, and every region either side made stricter. */
fun mergeRecordingRules(local: RecordingRuleSettings, imported: RecordingRuleSettings) = RecordingRuleSettings(
    oneParty = stricter(local.oneParty, imported.oneParty),
    everyone = stricter(local.everyone, imported.everyone),
    unknown = stricter(local.unknown, imported.unknown),
    stricterRegions = local.stricterRegions + imported.stricterRegions,
)

/**
 * This phone's message, with audio and words it lacks taken from the file. Messages that disagree
 * about the call or where they came from are not combined.
 */
fun mergeMessage(local: VoiceMessage, imported: VoiceMessage): VoiceMessage {
    require(local.id == imported.id) { "These are different messages." }
    if (local.call != imported.call || local.origin != imported.origin) return local
    return local.copy(
        audio = local.audio ?: imported.audio,
        transcript = local.transcript ?: imported.transcript,
    )
}
