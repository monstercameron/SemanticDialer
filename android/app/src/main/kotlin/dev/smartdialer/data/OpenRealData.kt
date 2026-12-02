package dev.smartdialer.data

import android.content.Context
import dev.smartdialer.androiddata.AndroidData
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.MessageRepository
import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.domain.data.RuleRepository
import dev.smartdialer.domain.lists.NumberListRepository
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.domain.platform.RandomIds
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.domain.rules.DiallingPlan
import dev.smartdialer.domain.voicemail.CombinedMessages
import dev.smartdialer.feature.sound.pattern.builtInSoundCatalog
import dev.smartdialer.settings.phoneStores
import dev.smartdialer.storage.db.OpenResult
import dev.smartdialer.storage.db.StorageParts
import dev.smartdialer.storage.db.openRealStorage
import dev.smartdialer.storage.export.dataTransfer

/**
 * Opens the encrypted database and makes the real bundle of it, the phone's contacts and call
 * history, and the imported number lists. Call it once in the process.
 */
internal suspend fun openRealData(
    context: Context,
    phone: AndroidData,
    dispatchers: AppDispatchers,
    time: TimeSource,
    files: AppMedia<AppFiles>,
    lists: suspend () -> NumberListRepository?,
    voicemail: MessageRepository,
    home: () -> DiallingPlan?,
): RealBundle {
    val parts = storageParts(context, dispatchers, time, files)
    return when (val result = openRealStorage(context, parts)) {
        is OpenResult.Ready -> {
            val storage = result.storage
            val saved = storage.repositories(phone.contacts, phone.callLog)
            RealBundle(
                repositories = saved.shown(ListedRules(saved.rules, lists, home), voicemail),
                consent = storage.consent,
                transfer = storage.dataTransfer(files, time, phoneStores(context, phone, dispatchers)),
                writer = storage.recordingWriter,
                messageWriter = storage.messageWriter,
                callPlaces = storage.callPlaces,
                voicemailTexts = storage.voicemailTexts,
                contactPictureOwner = storage::contactPictureOwner,
                contactPictureJournal = storage.contactPictureJournal,
            )
        }

        is OpenResult.Unavailable -> {
            val empty = unavailableBundle(result.reason, phone.contacts, phone.callLog)
            // The number lists have their own database and key.
            RealBundle(
                repositories = empty.repositories.shown(
                    ListedRules(empty.repositories.rules, lists, home),
                    voicemail,
                ),
                consent = empty.consent,
                unavailable = result.reason,
            )
        }
    }
}

/** What the database needs from the app, for the saved one and for one made to recover into. */
internal fun storageParts(context: Context, dispatchers: AppDispatchers, time: TimeSource, files: AppMedia<AppFiles>) =
    StorageParts(
        dispatchers = dispatchers,
        time = time,
        ids = RandomIds,
        media = files,
        importing = PickedFileSource(context.contentResolver),
        builtInSounds = builtInSoundCatalog,
    )

/**
 * What pages see of real data: this with other [rules], and the phone's [voicemail] among the
 * messages. Voicemail needs no saved data. Export reads the saved data itself, without it.
 */
internal fun Repositories.shown(rules: RuleRepository, voicemail: MessageRepository) = Repositories(
    origin = DataOrigin.Real,
    contacts = contacts,
    callLog = callLog,
    notes = notes,
    transcripts = transcripts,
    recordings = recordings,
    messages = CombinedMessages(messages, voicemail),
    personPrefs = personPrefs,
    rules = rules,
    places = places,
    portraits = portraits,
    sounds = sounds,
    settings = settings,
)
