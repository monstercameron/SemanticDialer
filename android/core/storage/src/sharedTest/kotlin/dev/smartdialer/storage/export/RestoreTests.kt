package dev.smartdialer.storage.export

import dev.smartdialer.domain.data.NotesEdit
import dev.smartdialer.domain.export.ApplyResult
import dev.smartdialer.domain.export.ExportCategory
import dev.smartdialer.domain.export.ExportResult
import dev.smartdialer.domain.export.HISTORY_BATCH
import dev.smartdialer.domain.export.HistoryCall
import dev.smartdialer.domain.export.HistoryKind
import dev.smartdialer.domain.export.HistoryLine
import dev.smartdialer.domain.export.HistoryPresentation
import dev.smartdialer.domain.export.HistoryRestore
import dev.smartdialer.domain.export.ImportMode
import dev.smartdialer.domain.export.LeftOut
import dev.smartdialer.domain.export.MediaKind
import dev.smartdialer.domain.export.ReadResult
import dev.smartdialer.domain.export.UnplacedPerson
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.Party
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonPrefs
import dev.smartdialer.model.PersonScreening
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.RecordingRuleSettings
import dev.smartdialer.model.RegionCode
import dev.smartdialer.model.SavedCall
import dev.smartdialer.storage.db.DatabaseSlots
import dev.smartdialer.storage.db.DatabaseTest
import dev.smartdialer.storage.db.Environment
import dev.smartdialer.storage.db.FreshStorage
import dev.smartdialer.storage.db.OpenResult
import dev.smartdialer.storage.db.Rig
import dev.smartdialer.storage.db.UnavailableReason
import dev.smartdialer.storage.db.openFreshStorage
import dev.smartdialer.testing.SequentialIds
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.nio.file.Files
import java.time.Duration

/** The number of everyone [fill] writes about, with and without its formatting. */
private const val WRITTEN = "(415) 555-0112"
private const val PLAIN = "4155550112"

private fun call(minute: Long, from: String = "5105550134", kind: HistoryKind = HistoryKind.Incoming) = HistoryCall(
    from,
    HistoryPresentation.Allowed,
    kind,
    START.plusSeconds(minute * 60),
    Duration.ofSeconds(minute),
)

/**
 * What a backup must not lose between two phones: what it could not carry, who its choices are
 * about, the stricter recording regions, the call history, and the way back from a database that
 * cannot be opened.
 */
abstract class RestoreTests : DatabaseTest() {
    private val folders = mutableListOf<TestMedia>()
    private val directories = mutableListOf<File>()

    @After
    fun removeFolders() {
        folders.forEach { it.destroy() }
        directories.forEach { it.deleteRecursively() }
    }

    private fun media() = TestMedia().also(folders::add)

    private suspend fun TestScope.phone(name: String) =
        Phone(Rig(this, environment(), SequentialIds(name)).open(), media())

    private suspend fun TestScope.filled(vararg tags: String, name: String = "old"): Phone {
        val phone = phone(name)
        tags.forEachIndexed { index, tag -> phone.fill(tag, index.toLong() * 10) }
        return phone
    }

    private suspend fun Phone.done(): Pair<ByteArray, ExportResult.Done> {
        val out = ByteArrayOutputStream()
        val result = transfer.export(out, secret) as ExportResult.Done
        return out.toByteArray() to result
    }

    private suspend fun Phone.prefs(id: PersonId) = repositories.personPrefs.prefs(id).first()

    // ---- What was left out --------------------------------------------------------------------

    @Test
    fun mediaThatCannotBeReadIsLeftOutAndSaidAndTheRestArrives() = runTest {
        val old = filled("one", "two")
        // One does not open, one fails part way through, and one is gone.
        old.media.broken[FileRef("recording-one")] = 0
        old.media.broken[FileRef("taken-one")] = 700
        old.media.remove(FileRef("portrait-one"))

        val (file, result) = old.done()

        val lost = mapOf(MediaKind.Recording to 1, MediaKind.Message to 1, MediaKind.Portrait to 1)
        assertEquals(LeftOut(missingFiles = 1, unreadableFiles = 2, lostFiles = lost), result.leftOut)
        assertEquals(1, result.contents.counts[ExportCategory.Recordings])
        val new = phone("new")
        new.import(file)
        assertEquals(
            listOf(callOf("two")),
            new.repositories.recordings.recordings(10).first().map { it.call },
        )
        val messages = new.repositories.messages.messages(limit = 10).first()
        assertEquals(4, messages.size)
        assertEquals(listOf("taken-one"), messages.filter { it.audio == null }.map { it.id.value })
    }

    @Test
    fun storesOfThePhoneThatCannotBeReadAreSaid() = runTest {
        val old = filled("one")
        old.contacts.readable = false
        old.history.readable = false

        val result = old.done().second

        assertEquals(LeftOut(contactsUnread = true, callHistoryUnread = true), result.leftOut)
    }

    @Test
    fun peopleNoLongerInContactsAreSaid() = runTest {
        val old = filled("one")
        old.contacts.all.clear()

        assertEquals(LeftOut(peopleNotInContacts = 1), old.done().second.leftOut)
    }

    // ---- People on another phone --------------------------------------------------------------

    @Test
    fun choicesFollowTheContactWhoseLookupKeyDiffers() = runTest {
        val old = filled("one")
        val before = PersonId("person-one")
        val new = phone("new")
        val after = new.contacts.add("another-key", "name  ONE", "+1 $WRITTEN")
        new.contacts.add("someone-else", "Name one", "2125550199")
        val file = old.done().first

        val report = new.import(file)

        assertTrue(report.unplaced.toString(), report.complete)
        assertEquals(old.prefs(before).copy(person = after), new.prefs(after))
        assertEquals(PersonPrefs(before), new.prefs(before))
        assertEquals(setOf(after), new.repositories.portraits.saved().first().keys)
        assertEquals(setOf(after), new.repositories.settings.recording.value.value.selectedPeople)
        val notes = new.repositories.notes.notes(callOf("one")).first()!!
        assertEquals(after, (notes.call.party as Party.Known).person)
        assertEquals(listOf("likes one"), new.repositories.personPrefs.searchNotes("likes", 10).map { it.note })
        // A second time changes nothing.
        val rows = new.rows()
        assertTrue(new.import(file).saved.isEmpty())
        assertEquals(rows, new.rows())
    }

    @Test
    fun someoneWhoCouldBeTwoContactsIsGivenToNeitherButTheRegionHoldsForBoth() = runTest {
        val old = filled("one")
        val before = PersonId("person-one")
        old.repositories.personPrefs.update(before) { it.copy(region = RegionCode("AU")) }
        val new = phone("new")
        val first = new.contacts.add("first", "Name one", PLAIN)
        val second = new.contacts.add("second", "Name one", PLAIN)

        val report = new.import(old.done().first)

        assertEquals(listOf(UnplacedPerson("Name one", ambiguous = true)), report.unplaced)
        assertEquals(PersonPrefs(first, region = RegionCode("AU")), new.prefs(first))
        assertEquals(PersonPrefs(second, region = RegionCode("AU")), new.prefs(second))
        assertEquals("likes one", new.prefs(before).note)
        assertEquals(setOf(before), new.repositories.portraits.saved().first().keys)
        // The call is still known by its number.
        val notes = new.repositories.notes.notes(callOf("one")).first()!!
        assertNull((notes.call.party as Party.Known).person)
    }

    @Test
    fun aKeyThatIsSomeoneElseHereIsGivenNothingButTheRegion() = runTest {
        val old = filled("one")
        val key = PersonId("person-one")
        val new = phone("new")
        new.contacts.add(key.value, "Somebody else", "2125550100")

        val report = new.import(old.done().first)

        assertEquals(listOf(UnplacedPerson("Name one", ambiguous = true)), report.unplaced)
        assertEquals(PersonPrefs(key, region = RegionCode("DE")), new.prefs(key))
        assertTrue(new.repositories.portraits.saved().first().isEmpty())
        assertTrue(new.repositories.settings.recording.value.value.selectedPeople.isEmpty())
        // The rest is kept under their number.
        assertEquals("likes one", new.prefs(PersonId(PLAIN)).note)
        assertTrue(new.marks().isEmpty())
    }

    @Test
    fun someoneNotHereKeepsTheirChoicesUnderTheirNumberUntilTheyArrive() = runTest {
        val old = filled("one")
        val before = PersonId("person-one")
        val file = old.done().first
        val new = phone("new")

        val report = new.import(file)

        assertEquals(listOf(UnplacedPerson("Name one", ambiguous = false)), report.unplaced)
        val byNumber = PersonId(PLAIN)
        assertEquals(old.prefs(before).copy(person = byNumber), new.prefs(byNumber))
        assertEquals(old.prefs(before), new.prefs(before))

        // The contacts arrive, and the same file is imported again.
        val after = new.contacts.add("synced", "Name one", PLAIN)
        val second = new.import(file)

        assertTrue(second.unplaced.toString(), second.complete)
        assertEquals(old.prefs(before).copy(person = after), new.prefs(after))
        val notes = new.repositories.notes.notes(callOf("one")).first()!!
        assertEquals(after, (notes.call.party as Party.Known).person)
        assertEquals(listOf(callOf("one")), new.repositories.notes.list(limit = 10).first().map { it.id })
    }

    @Test
    fun withoutContactsNobodyIsMatchedAndTheRegionHoldsForTheNumber() = runTest {
        val old = filled("one")
        val new = phone("new")
        new.contacts.readable = false

        val report = new.import(old.done().first)

        assertTrue(report.contactsUnread)
        assertFalse(report.complete)
        assertEquals("likes one", new.prefs(PersonId("person-one")).note)
        val byNumber = PersonId(PLAIN)
        assertEquals(PersonPrefs(byNumber, region = RegionCode("DE")), new.prefs(byNumber))
    }

    @Test
    fun choicesKeptUnderANumberMoveToTheContactThatHasIt() = runTest {
        val old = phone("old")
        val byNumber = PersonId("+442079460000")
        old.repositories.personPrefs.update(byNumber) { it.copy(region = RegionCode("AU")) }
        val new = phone("new")
        val contact = new.contacts.add("known", "Kim", "+44 20 7946 0000")
        new.repositories.personPrefs.update(contact) { it.copy(region = RegionCode("GB"), note = "here") }

        new.import(old.done().first)

        assertEquals(PersonPrefs(contact, "here", region = RegionCode("AU")), new.prefs(contact))
    }

    // ---- Screening and speed dial -------------------------------------------------------------

    /** A phone where Pat, saved under "old-key", is never screened and is on key 2. */
    private suspend fun TestScope.withPatOnKey2(): Phone {
        val old = phone("old")
        val pat = old.contacts.add("old-key", "Pat", "5105550134")
        old.repositories.personPrefs.update(pat) {
            it.copy(screening = PersonScreening.Never, speedDial = mapOf(2 to PhoneNumber("(510) 555-0134")))
        }
        return old
    }

    @Test
    fun screeningAndSpeedDialFollowTheContactWhoseLookupKeyDiffers() = runTest {
        val old = withPatOnKey2()
        val new = phone("new")
        val after = new.contacts.add("new-key", "Pat", "+1 510 555 0134")

        new.import(old.done().first)

        assertEquals(old.prefs(PersonId("old-key")).copy(person = after), new.prefs(after))
        assertEquals(PersonPrefs(PersonId("old-key")), new.prefs(PersonId("old-key")))
    }

    @Test
    fun aSpeedDialKeyOfSomeoneNotHereIsKeptOnceUnderTheNumberItCalls() = runTest {
        val old = withPatOnKey2()
        val new = phone("new")
        val file = old.done().first

        new.import(file)

        val before = old.prefs(PersonId("old-key"))
        val byNumber = PersonId("5105550134")
        assertEquals(before.copy(person = byNumber), new.prefs(byNumber))
        assertEquals(before.copy(speedDial = emptyMap()), new.prefs(before.person))
        // Once the contact has arrived, the key is still held by one of them only.
        new.contacts.add("synced", "Pat", "5105550134")
        new.import(file)
        val holders = new.repositories.personPrefs.changed().first().values.filter { 2 in it.speedDial }
        assertEquals(listOf(byNumber), holders.map { it.person })
    }

    @Test
    fun mergingLeavesASpeedDialKeyWithWhoeverHasItHereAndReplacingTakesTheFiles() = runTest {
        val old = withPatOnKey2()
        old.repositories.personPrefs.update(PersonId("old-key")) {
            it.copy(speedDial = it.speedDial + (3 to PhoneNumber("5105550134")))
        }
        val file = old.done().first
        ImportMode.entries.forEach { mode ->
            val new = phone("new-$mode")
            val pat = new.contacts.add("old-key", "Pat", "5105550134")
            val kim = new.contacts.add("kim", "Kim", "2125550100")
            new.repositories.personPrefs.update(kim) {
                it.copy(speedDial = mapOf(2 to PhoneNumber("2125550100")))
            }

            new.import(file, mode)

            val keys = new.repositories.personPrefs.changed().first().values
                .flatMap { saved -> saved.speedDial.keys.map { it to saved.person } }
                .sortedBy { it.first }
            val second = if (mode == ImportMode.Merge) kim else pat
            assertEquals(mode.name, listOf(2 to second, 3 to pat), keys)
        }
    }

    // ---- The stricter region ------------------------------------------------------------------

    @Test
    fun mergingKeepsTheStricterRegionWhicheverPhoneHasIt() = runTest {
        val australia = RegionCode("AU")
        val looser = listOf(RegionCode("US-NY"), RegionCode("US-CA"), RegionCode("FR"), null)
        looser.forEachIndexed { index, other ->
            listOf(true, false).forEach { fileIsStricter ->
                val old = phone("old-$index-$fileIsStricter")
                val new = phone("new-$index-$fileIsStricter")
                val person = old.contacts.add("p", "Pat", "5105550134")
                new.contacts.add("p", "Pat", "5105550134")
                val (inFile, here) = if (fileIsStricter) australia to other else other to australia
                old.repositories.personPrefs.update(person) { it.copy(note = "n", region = inFile) }
                new.repositories.personPrefs.update(person) { it.copy(note = "n", region = here) }
                old.repositories.places.save(Place(PlaceId("place"), "Office", region = inFile))
                new.repositories.places.save(Place(PlaceId("place"), "Office", region = here))

                new.import(old.done().first, ImportMode.Merge)

                val case = "$other, in the file: $fileIsStricter"
                assertEquals(case, australia, new.prefs(person).region)
                assertEquals(case, australia, new.repositories.places.places().first().single().region)
            }
        }
    }

    @Test
    fun aRegionMadeStricterInTheFileCountsWhenRegionsAreCompared() = runTest {
        val old = phone("old")
        val new = phone("new")
        val person = old.contacts.add("p", "Pat", "5105550134")
        new.contacts.add("p", "Pat", "5105550134")
        val oregon = RegionCode("US-OR")
        old.repositories.settings.recordingRules.update { RecordingRuleSettings(stricterRegions = setOf(oregon)) }
        old.repositories.personPrefs.update(person) { it.copy(region = oregon) }
        // Not known, which restricts more than one party and less than Oregon as the file has it.
        new.repositories.personPrefs.update(person) { it.copy(region = RegionCode("FR")) }

        new.import(old.done().first)

        assertEquals(oregon, new.prefs(person).region)
    }

    // ---- Call history -------------------------------------------------------------------------

    @Test
    fun callHistoryIsCarriedAndOnlyEverAddedTo() = runTest {
        val old = phone("old")
        old.history.calls += listOf(call(1), call(2, kind = HistoryKind.Missed), call(3, from = ""))
        val (file, result) = old.done()
        assertTrue(result.leftOut.complete)
        assertEquals(3, result.contents.counts[ExportCategory.CallHistory])
        assertFalse("5105550134" in String(file, Charsets.ISO_8859_1))

        ImportMode.entries.forEach { mode ->
            val new = phone("new-$mode")
            // The same call, written another way, and one only this phone has.
            new.history.calls += listOf(call(1, from = "(510) 555-0134"), call(9))

            val report = new.import(file, mode)

            assertEquals(HistoryRestore(added = 2, alreadyThere = 1), report.history)
            assertEquals(2, report.saved[ExportCategory.CallHistory])
            assertEquals(1, report.kept[ExportCategory.CallHistory])
            assertTrue(report.complete)
            assertEquals(4, new.history.calls.size)
            assertTrue(new.history.calls.containsAll(listOf(call(2, kind = HistoryKind.Missed), call(9))))
            assertEquals(HistoryRestore(alreadyThere = 3), new.import(file, mode).history)
            assertEquals(4, new.history.calls.size)
        }
    }

    @Test
    fun callsThatCannotBeAddedAreSaidAndTheRestIsSaved() = runTest {
        val old = filled("one")
        old.history.calls += listOf(call(1), call(2))
        val file = old.done().first
        val new = phone("new")
        new.contacts.add("person-one", "Name one", PLAIN)
        new.history.writable = false

        val report = new.import(file)

        assertEquals(HistoryRestore(failed = 2), report.history)
        assertFalse(report.complete)
        assertEquals("note one", new.repositories.notes.notes(callOf("one")).first()?.note)
        assertTrue(new.history.calls.isEmpty())
    }

    @Test
    fun noCallIsAddedBeforeTheImportIsApplied() = runTest {
        val old = phone("old")
        old.history.calls += call(1)
        val new = phone("new")

        val pending = new.pending(old.done().first)
        assertTrue(new.history.calls.isEmpty())
        pending.discard()

        assertTrue(new.history.calls.isEmpty())
    }

    @Test
    fun aLongHistoryIsCarriedABatchAtATime() = runTest {
        val old = phone("old")
        val total = 40 * HISTORY_BATCH + 7
        old.history.calls += (1L..total).map { call(it) }
        var arrived = 0L
        val atEachBatch = mutableListOf<Long>()
        old.history.beforeBatch = { atEachBatch.add(arrived) }
        val file = ByteArrayOutputStream()
        val counting = object : OutputStream() {
            override fun write(b: Int) = write(byteArrayOf(b.toByte()))

            override fun write(b: ByteArray, off: Int, len: Int) {
                arrived += len
                file.write(b, off, len)
            }
        }

        val result = old.transfer.export(counting, secret) as ExportResult.Done

        assertEquals(total, result.contents.counts[ExportCategory.CallHistory])
        assertEquals(total, old.history.handedOut.sum())
        assertTrue(old.history.handedOut.all { it <= HISTORY_BATCH })
        // Each batch had reached the file before the next was read.
        assertTrue("$atEachBatch", atEachBatch.zipWithNext().all { (before, after) -> after > before })
        val new = phone("new")
        val pending = new.pending(file.toByteArray())
        assertEquals(total, pending.contents.counts[ExportCategory.CallHistory])
        assertTrue(new.history.takenIn.isEmpty())

        val report = (pending.apply() as ApplyResult.Applied).report

        assertEquals(HistoryRestore(added = total), report.history)
        assertEquals(41, new.history.takenIn.size)
        assertTrue(new.history.takenIn.all { it <= HISTORY_BATCH })
        assertEquals(old.history.calls.toSet(), new.history.calls.toSet())
        // What was put aside to wait for the choice is gone.
        assertEquals(1, new.media.made.size)
        assertEquals(new.media.made, new.rig.deleted)
        assertTrue(new.marks().isEmpty())
    }

    @Test
    fun theCallsPutAsideAreRemovedWithAnImportThatIsGivenUpOrDamaged() = runTest {
        val old = phone("old")
        old.history.calls += (1L..3L).map { call(it) }
        val file = old.done().first
        val new = phone("new")

        new.pending(file).discard()
        assertTrue(new.read(file.copyOf(file.size - 1)) is ReadResult.Damaged)

        assertTrue(new.history.calls.isEmpty())
        assertTrue(new.media.made.all { it in new.rig.deleted })
        assertTrue(new.marks().isEmpty())
    }

    @Test
    fun theSameCallListedTwiceIsCarriedOnceAcrossBatches() = runTest {
        val old = phone("old")
        // The two entries of the oldest call fall on either side of a batch's edge.
        old.history.calls += (2L..HISTORY_BATCH.toLong()).map { call(it) } + call(1) + call(1)

        val (file, result) = old.done()

        assertEquals(HISTORY_BATCH, result.contents.counts[ExportCategory.CallHistory])
        assertEquals(HistoryRestore(added = HISTORY_BATCH), phone("new").import(file).history)
    }

    @Test
    fun aHistoryThatCannotBeReadToItsEndIsSaidToBeIncomplete() = runTest {
        val old = phone("old")
        old.history.calls += (1L..HISTORY_BATCH + 5L).map { call(it) }
        old.history.breaksAfter = 1

        val (file, result) = old.done()

        assertEquals(LeftOut(callHistoryUnread = true), result.leftOut)
        assertEquals(HISTORY_BATCH, result.contents.counts[ExportCategory.CallHistory])
        assertEquals(HistoryRestore(added = HISTORY_BATCH), phone("new").import(file).history)
    }

    @Test
    fun theLineOfEachCallGoesWithItAndAllLinesAreNamedWhenAdding() = runTest {
        val first = HistoryLine("phone/Service", "1", "4155550100", "Carrier A", 0)
        val second = HistoryLine("phone/Service", "2", "", "Carrier B", 1)
        val old = phone("old")
        old.history.calls += listOf(call(1).copy(line = first), call(2).copy(line = second), call(3))
        val new = phone("new")

        new.import(old.done().first)

        assertEquals(old.history.calls.toSet(), new.history.calls.toSet())
        assertEquals(setOf(first, second), new.history.lines)
    }

    // ---- A database that cannot be opened -----------------------------------------------------

    /** The databases a phone makes while recovering, by name. */
    private inner class Databases(first: Environment) {
        val folder: File = Files.createTempDirectory("databases").toFile().also(directories::add)
        val slots = DatabaseSlots(folder)
        val made = mutableMapOf(slots.databaseName(1) to first)

        init {
            File(folder, slots.databaseName(1)).writeText("here")
        }

        suspend fun fresh(rig: Rig): FreshStorage? = openFreshStorage(
            slots,
            opener = { name ->
                File(folder, name).writeText("here")
                made.getOrPut(name, ::environment).opener
            },
            // Each key alias is a key of its own, named after its database.
            wrapper = { alias ->
                val number = alias.substringAfter("wrap.v1.").toInt()
                made.getOrPut(slots.databaseName(number), ::environment).wrapper
            },
            remove = { name ->
                File(folder, name).delete()
                made.remove(name)
            },
            parts = rig.parts,
            log = {},
        )
    }

    @Test
    fun aLostKeyStillLetsABackupIntoANewDatabaseAndKeepsTheOldOne() = runTest {
        val source = filled("one", "two")
        source.repositories.notes.apply(callOf("one"), NotesEdit.SetNote("worth keeping"))
        val file = source.done().first
        val environment = environment()
        val lost = Phone(Rig(this, environment, SequentialIds("lost")).open(), media())
        lost.fill("old")
        val damaged = environment.storedBytes().map { it.toList() }
        lost.rig.storage.close()
        environment.loseKey()
        assertEquals(OpenResult.Unavailable(UnavailableReason.KeyUnavailable), lost.rig.tryOpen())
        val databases = Databases(environment)

        val fresh = databases.fresh(lost.rig)!!
        val media = media()
        val into = StorageTransfer(fresh.storage.transferSource(), media, lost.rig.time, source.stores, TEST_ROUNDS)
        // Until it is kept, the app would still open the old one.
        assertEquals(1, databases.slots.current())
        val pending = (into.read(file.inputStream(), secret) as ReadResult.Ready).pending
        pending.apply(ImportMode.Replace)
        fresh.keep()

        assertEquals(2, databases.slots.current())
        val repositories = fresh.storage.repositories(lost.repositories.contacts, lost.repositories.callLog)
        assertEquals("worth keeping", repositories.notes.notes(callOf("one")).first()?.note)
        assertEquals(2, repositories.recordings.recordings(10).first().size)
        val recording = repositories.recordings.forCall(callOf("two")).first().single()
        assertTrue(TestMedia.content("recording-two").contentEquals(media.bytes(recording.audio)))
        assertEquals(2, repositories.transcripts.lines(callOf("two")).first().size)
        // The old database is as it was, byte for byte.
        assertEquals(damaged, environment.storedBytes().map { it.toList() })
        assertTrue(File(databases.folder, databases.slots.databaseName(1)).exists())
        assertTrue(lost.rig.deleted.isEmpty())
        // And the new one opens again.
        fresh.storage.close()
        val next = databases.made.getValue(databases.slots.databaseName(2))
        Rig(this, next, SequentialIds("again")).open()
    }

    @Test
    fun aRecoveryThatFailsLeavesNothingBehind() = runTest {
        val file = filled("one").done().first
        val environment = environment()
        val lost = Phone(Rig(this, environment, SequentialIds("lost")).open(), media())
        lost.rig.storage.close()
        environment.loseKey()
        val databases = Databases(environment)

        val fresh = databases.fresh(lost.rig)!!
        val media = media()
        val into = StorageTransfer(fresh.storage.transferSource(), media, lost.rig.time, lost.stores, TEST_ROUNDS)
        assertEquals(ReadResult.WrongPassphrase, into.read(file.inputStream(), "not this".toCharArray()))
        fresh.discard()

        assertEquals(1, databases.slots.current())
        assertEquals(listOf(databases.slots.databaseName(1)), databases.folder.list()!!.toList())
        // A later attempt works.
        assertNotNull(databases.fresh(lost.rig))
    }

    @Test
    fun aNewDatabaseNeverTakesTheNameOfOneThatExists() = runTest {
        val folder = Files.createTempDirectory("slots").toFile().also(directories::add)
        val slots = DatabaseSlots(folder)
        assertEquals("real-data.db", slots.databaseName(1))
        assertEquals("smartdialer.real.wrap.v1", slots.keyAlias(1))
        File(folder, slots.databaseName(2)).writeText("someone’s data")

        assertEquals(3, slots.unused())
        slots.use(3)
        assertEquals(3, DatabaseSlots(folder).current())
        assertEquals(4, slots.unused())
        // A note that cannot be understood opens nothing, and recovery still finds a free name.
        File(folder, "real-data.current").writeText("?")
        assertNull(slots.current())
        assertEquals(3, slots.unused())
    }

    @Test
    fun aRecordKnownOnlyByNumberIsNotMovedToAnotherPersonsContact() = runTest {
        val old = phone("old")
        val call = callOf("plain")
        old.repositories.notes.create(
            call,
            SavedCall(Party.Known(PhoneNumber(PLAIN)), START, Duration.ZERO),
        )
        val new = phone("new")
        new.contacts.add("someone", "Someone", PLAIN)

        new.import(old.done().first)

        val party = new.repositories.notes.notes(call).first()!!.call.party as Party.Known
        assertNull(party.person)
    }
}
