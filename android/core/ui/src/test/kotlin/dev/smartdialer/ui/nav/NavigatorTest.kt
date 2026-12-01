package dev.smartdialer.ui.nav

import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.DataOrigin.Real
import dev.smartdialer.domain.data.DataOrigin.Sample
import dev.smartdialer.model.PersonId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

private val one = PersonId("one")
private val two = PersonId("two")

class NavigatorTest {
    /** A shared state that holds one chosen person, for sample data only. */
    private class Chosen : RouteBridge {
        var person: PersonId? = null

        override fun destination(page: Page, origin: DataOrigin) = if (page == Page.Contact) {
            Destination.Contact(person.takeIf { origin == Sample })
        } else {
            Destination.of(page)
        }

        override fun apply(destination: Destination, origin: DataOrigin) {
            if (origin == Sample && destination is Destination.Contact) person = destination.person
        }
    }

    @Test
    fun everyPageHasADestination() {
        Page.entries.forEach { assertEquals(it, Destination.of(it).page) }
    }

    @Test
    fun aPageWithArgumentsHasNoPlainForm() {
        assertThrows(IllegalArgumentException::class.java) { Destination.Plain(Page.Contact) }
        assertThrows(IllegalArgumentException::class.java) { Destination.Plain(Page.InCall) }
        assertThrows(IllegalArgumentException::class.java) { Destination.DuringCall(Page.Home) }
    }

    @Test
    fun openingByNameTakesTheArgumentsFromTheSharedState() {
        val shared = Chosen()
        val navigator = Navigator(bridge = shared)
        shared.person = one
        navigator.open(Page.Contact)
        assertEquals(Route(Destination.Contact(one), Sample), navigator.route)
    }

    @Test
    fun openingADestinationWritesTheSharedState() {
        val shared = Chosen()
        val navigator = Navigator(bridge = shared)
        navigator.open(Destination.Contact(two))
        assertEquals(two, shared.person)
        assertEquals(listOf(Page.Home, Page.Contact), navigator.entries)
    }

    @Test
    fun openingThePageInFrontChangesOnlyWhatItIsAbout() {
        val shared = Chosen()
        val navigator = Navigator(bridge = shared)
        navigator.open(Destination.Contact(one))
        shared.person = two
        navigator.open(Page.Contact)
        assertEquals(listOf(Page.Home, Page.Contact), navigator.entries)
        assertEquals(Destination.Contact(two), navigator.route.destination)
    }

    @Test
    fun pagesOpenedFromASampleStayInTheSample() {
        val navigator = Navigator(homeOrigin = Real)
        navigator.openSample(Destination.Contact(one))
        navigator.open(Page.History)
        navigator.open(Destination.CallNotes())
        navigator.switchTab(Page.Messages)
        assertEquals(setOf(Sample), navigator.routes.map { it.origin }.toSet())
    }

    @Test
    fun theAppsOwnTabsLeaveTheSample() {
        val navigator = Navigator(homeOrigin = Real)
        navigator.openSample(Destination.Contact(one))
        navigator.showTab(Page.Keypad)
        assertEquals(listOf(Page.Home, Page.Keypad), navigator.entries)
        assertEquals(setOf(Real), navigator.routes.map { it.origin }.toSet())
    }

    @Test
    fun backReturnsFromASampleToRealData() {
        val navigator = Navigator(homeOrigin = Real)
        navigator.open(Page.Contacts)
        navigator.openSample(Destination.Plain(Page.Contacts))
        assertEquals(Sample, navigator.route.origin)
        navigator.back()
        assertEquals(Real, navigator.route.origin)
    }

    @Test
    fun realRoutesNeitherReadNorWriteTheSharedSampleState() {
        val shared = Chosen().apply { person = one }
        val navigator = Navigator(homeOrigin = Real, bridge = shared)
        navigator.open(Page.Contact)
        assertEquals(Destination.Contact(), navigator.route.destination)
        navigator.open(Destination.Contact(two))
        assertEquals(one, shared.person)
    }

    @Test
    fun replacingChangesAPageWithoutOpeningIt() {
        val navigator = Navigator()
        navigator.showTab(Destination.Keypad(null))
        navigator.open(Page.Settings)
        navigator.replace(Destination.Keypad())
        navigator.replace(Destination.Contact(one))
        assertEquals(listOf(Page.Home, Page.Keypad, Page.Settings), navigator.entries)
    }

    @Test
    fun aListPaneKeepsItsArgumentsAndADetailPaneFollowsTheSharedState() {
        val shared = Chosen()
        val navigator = Navigator(bridge = shared)
        navigator.open(Destination.Contact(one))
        navigator.open(Page.ContactSound)
        shared.person = two
        assertEquals(Destination.Contact(one), navigator.paneRoute(Page.Contact, isList = true).destination)
        assertEquals(Destination.Contact(two), navigator.paneRoute(Page.Contact, isList = false).destination)
        assertEquals(navigator.route, navigator.paneRoute(Page.ContactSound, isList = false))
    }

    @Test
    fun aPaneNeverTakesTheOtherOrigin() {
        val navigator = Navigator(homeOrigin = Real)
        navigator.open(Page.Contacts)
        navigator.openSample(Destination.Contact(one))
        assertEquals(Sample, navigator.paneRoute(Page.Contacts, isList = true).origin)
    }

    @Test
    fun keysTellRoutesApart() {
        val keys = listOf(
            Route(Destination.Contact(one), Sample),
            Route(Destination.Contact(two), Sample),
            Route(Destination.Contact(one), Real),
            Route(Destination.History(one), Sample),
        ).map { it.key }
        assertEquals(keys.size, keys.toSet().size)
    }
}
