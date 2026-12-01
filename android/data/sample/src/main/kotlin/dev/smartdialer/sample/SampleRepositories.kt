package dev.smartdialer.sample

import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.ui.data.AppState
import kotlinx.coroutines.CoroutineDispatcher

/**
 * The sample data as repositories. They are adapters over [app], so a change made through them
 * shows on the screens that still use [app], and is saved as before; the other way round too. What
 * [app] cannot hold is kept in memory here, so make one of these for each AppState.
 *
 * [main] is the main thread's dispatcher: all changes are made on it.
 */
class SampleRepositories internal constructor(
    app: AppState,
    time: TimeSource,
    main: CoroutineDispatcher,
    seed: SampleSeed,
) {
    constructor(app: AppState, time: TimeSource, main: CoroutineDispatcher) :
        this(app, time, main, sampleSeed(time))

    private val context = SampleContext(app, seed, time, main)
    private val records = SampleCallRecords(context)

    // The classes are visible to tests, which put data in the way the phone would.
    internal val contacts = SampleContacts(context)
    internal val callLog = SampleCallLog(context, contacts)
    internal val recordings = SampleRecordings(context, records)
    internal val transcripts = SampleTranscripts(context, records, recordings) {
        notes.current(it)?.highlights.orEmpty()
    }
    internal val notes: SampleNotes = SampleNotes(context, records, transcripts, contacts)
    internal val messages = SampleMessages(context)
    internal val rules = SampleRules(context)
    private val personPrefs = SamplePersonPrefs(context)

    /** The bundle that sample pages receive. */
    val repositories = Repositories(
        origin = DataOrigin.Sample,
        contacts = contacts,
        callLog = callLog,
        notes = notes,
        transcripts = transcripts,
        recordings = recordings,
        messages = messages,
        personPrefs = personPrefs,
        rules = rules,
        places = SamplePlaces(context),
        portraits = SamplePortraits(context),
        sounds = SampleSounds(context, personPrefs),
        settings = SampleSettings(context).stores,
    )
}
