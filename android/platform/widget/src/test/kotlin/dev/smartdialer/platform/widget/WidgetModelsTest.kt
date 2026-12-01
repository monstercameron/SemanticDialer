package dev.smartdialer.platform.widget

import android.provider.CallLog.Calls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetModelsTest {
    private fun number(row: Long, contact: Long, number: String, name: String? = "Ana") =
        FavoriteNumber(row, contact, name, number)

    private fun call(row: Long, number: String?, kind: RecentKind = RecentKind.Incoming) =
        LoggedCall(row, number, kind, time = 1_000 - row)

    @Test
    fun oneTileForEachFavoriteInTheOrderGiven() {
        val tiles = favoriteTiles(listOf(number(1, 7, "111"), number(2, 7, "222"), number(3, 4, "333", "Bo")))

        assertEquals(listOf("Ana", "Bo"), tiles.map { it.name })
        assertEquals(listOf("111", "333"), tiles.map { it.number })
        assertEquals(EntryRef(EntrySource.Favorite, 3, numberCheck("333")), tiles[1].ref)
    }

    @Test
    fun theDefaultNumberIsTheOneCalled() {
        val main = number(2, 7, "222").copy(primary = true)
        val chosen = number(3, 7, "333").copy(superPrimary = true)

        assertEquals("222", favoriteTiles(listOf(number(1, 7, "111"), main)).single().number)
        assertEquals("333", favoriteTiles(listOf(number(1, 7, "111"), main, chosen)).single().number)
    }

    @Test
    fun aFavoriteWithoutANameIsKnownByTheNumberAndBlankNumbersAreLeftOut() {
        val tiles = favoriteTiles(listOf(number(1, 7, " "), number(2, 8, "222", name = null)))

        assertEquals("222", tiles.single().name)
        assertEquals("#", tiles.single().initial)
    }

    @Test
    fun theFavoritesAreLimited() {
        val numbers = (1L..40L).map { number(it, it, "555$it") }

        assertEquals(MAX_FAVORITES, favoriteTiles(numbers).size)
    }

    @Test
    fun initialsAreOneLetter() {
        assertEquals("Á", initialOf(" álvaro"))
        assertEquals("#", initialOf("+1 555"))
        assertEquals("#", initialOf(""))
    }

    @Test
    fun callsInARowWithOneCallerShareALine() {
        val entries = recentEntries(
            listOf(
                call(1, "111", RecentKind.Missed),
                call(2, "111", RecentKind.Missed),
                call(3, "111", RecentKind.Outgoing),
                call(4, "222"),
                call(5, "111", RecentKind.Missed),
            ),
        ) { null }

        assertEquals(listOf(1L, 3L, 4L, 5L), entries.map { it.row })
        assertEquals(listOf(2, 1, 1, 1), entries.map { it.count })
        assertEquals(999L, entries.first().time)
    }

    @Test
    fun eachNameIsAskedForOnceAndHiddenNumbersCannotBeCalledBack() {
        val asked = mutableListOf<String>()
        val entries = recentEntries(listOf(call(1, "111"), call(2, null), call(3, "111"))) {
            asked += it
            "Ana"
        }

        assertEquals(listOf("111"), asked)
        assertEquals(listOf("Ana", null, "Ana"), entries.map { it.name })
        assertNull(entries[1].ref)
        assertEquals(EntryRef(EntrySource.Recent, 1, numberCheck("111")), entries[0].ref)
    }

    @Test
    fun theLinesAreLimitedAndTheLastOneStillCountsItsCalls() {
        val calls = (1L..30L).map { call(it, "555$it") }
        val repeated = calls.take(MAX_RECENTS) + call(100, "555$MAX_RECENTS")

        assertEquals(MAX_RECENTS, recentEntries(calls) { null }.size)
        assertEquals(2, recentEntries(repeated) { null }.last().count)
    }

    @Test
    fun aLockScreenShowsNothingAndNothingIsRead() {
        val content = widgetContent<String>(onLockScreen = true, permitted = true) { error("must not be read") }

        assertEquals(WidgetContent.Locked, content)
    }

    @Test
    fun withoutPermissionNothingIsRead() {
        var read = false
        val content = widgetContent(onLockScreen = false, permitted = false) {
            read = true
            listOf("Ana")
        }

        assertEquals(WidgetContent.NeedsPermission, content)
        assertFalse(read)
    }

    @Test
    fun theListEmptinessAndFailuresAreToldApart() {
        fun content(read: () -> List<String>?) = widgetContent(onLockScreen = false, permitted = true, read)

        assertEquals(WidgetContent.Items(listOf("Ana")), content { listOf("Ana") })
        assertEquals(WidgetContent.Empty, content { emptyList() })
        assertEquals(WidgetContent.Unavailable, content { null })
        assertEquals(WidgetContent.Unavailable, content { throw IllegalStateException() })
        assertEquals(WidgetContent.NeedsPermission, content { throw SecurityException() })
    }

    @Test
    fun onlyOrdinaryNumbersAreCalledFromOneTap() {
        assertTrue(safeToCallFromOneTap("+1 (555) 010-0123"))
        assertTrue(safeToCallFromOneTap("911"))
        listOf("*21*5550100#", "#31#555", "555,123", "voice", "", "+").forEach {
            assertFalse(it, safeToCallFromOneTap(it))
        }
    }

    @Test
    fun anEntrySaysWhatItsTapWillDo() {
        assertEquals(TapAction.Call, tapAction("111", canCall = true))
        assertEquals(TapAction.Keypad, tapAction("111", canCall = false))
        assertEquals(TapAction.Keypad, tapAction("*111#", canCall = true))
        assertEquals(TapAction.None, tapAction(null, canCall = true))
    }

    @Test
    fun aCheckBelongsToOneNumber() {
        assertEquals(CHECK_LENGTH, numberCheck("111").length)
        assertNotEquals(numberCheck("111"), numberCheck("112"))
    }

    @Test
    fun withheldNumbersAreNotShown() {
        assertEquals("111", shownNumber("111", Calls.PRESENTATION_ALLOWED))
        assertNull(shownNumber("111", Calls.PRESENTATION_RESTRICTED))
        assertNull(shownNumber("-2", Calls.PRESENTATION_ALLOWED))
        assertNull(shownNumber("", Calls.PRESENTATION_ALLOWED))
    }

    @Test
    fun androidsCallTypesAreRead() {
        assertEquals(RecentKind.Missed, recentKind(Calls.MISSED_TYPE))
        assertEquals(RecentKind.Outgoing, recentKind(Calls.OUTGOING_TYPE))
        assertEquals(RecentKind.Rejected, recentKind(Calls.REJECTED_TYPE))
        assertEquals(RecentKind.Blocked, recentKind(Calls.BLOCKED_TYPE))
        assertEquals(RecentKind.Incoming, recentKind(Calls.ANSWERED_EXTERNALLY_TYPE))
    }
}
