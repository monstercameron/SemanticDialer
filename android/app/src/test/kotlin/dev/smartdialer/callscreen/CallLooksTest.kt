package dev.smartdialer.callscreen

import dev.smartdialer.model.FileRef
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.PortraitMedia
import dev.smartdialer.model.PortraitType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

private const val NUMBER = "5550101"

/** What saved portraits add to the call notifications, and when it is let go of. */
@OptIn(ExperimentalCoroutinesApi::class)
class CallLooksTest {
    private val photo = Portrait(
        PersonId("ada"),
        type = PortraitType.Photo,
        media = PortraitMedia(FileRef("portrait/one")),
    )
    private val saved = MutableStateFlow<ChosenPortrait?>(ChosenPortrait(photo, "Ada"))
    private val decoded = CompletableDeferred<String?>()
    private var changes = 0
    private val asked = mutableListOf<String>()

    private fun TestScope.looks(
        chosen: (PhoneNumber) -> Flow<ChosenPortrait?> = { saved },
        still: suspend (ChosenPortrait) -> String? = { decoded.await() },
    ) = CallLooks(
        chosen = { number ->
            asked += number.raw
            chosen(number)
        },
        still = still,
        scope = backgroundScope,
        changed = { changes++ },
    )

    @Test
    fun aCallDoesNotWaitAndTheScreenChoiceComesBeforeThePicture() = runTest {
        val looks = looks()

        assertEquals(CallLook<String>(), looks.of(NUMBER))
        runCurrent()
        assertEquals(CallLook<String>(fillsScreen = true), looks.of(NUMBER))
        assertEquals(1, changes)

        decoded.complete("picture")
        runCurrent()

        assertEquals(CallLook(fillsScreen = true, still = "picture"), looks.of(NUMBER))
        assertEquals(2, changes)
        assertEquals(listOf(NUMBER), asked)
    }

    @Test
    fun aBannerStaysWhereThePortraitDoesNotAskForTheScreen() = runTest {
        saved.value = ChosenPortrait(photo.copy(fullScreen = false), "Ada")
        decoded.complete("picture")
        val looks = looks()

        looks.of(NUMBER)
        runCurrent()

        assertEquals(CallLook(fillsScreen = false, still = "picture"), looks.of(NUMBER))
        assertEquals(1, changes)
    }

    @Test
    fun nobodysPortraitChangesNothing() = runTest {
        saved.value = null
        val looks = looks()

        looks.of(NUMBER)
        runCurrent()

        assertEquals(CallLook<String>(), looks.of(NUMBER))
        assertEquals(0, changes)
    }

    @Test
    fun aFileThatCannotBeDecodedLeavesNoPicture() = runTest {
        val looks = looks(still = { error("damaged") })

        looks.of(NUMBER)
        runCurrent()

        assertEquals(CallLook<String>(fillsScreen = true), looks.of(NUMBER))
    }

    @Test
    fun typographyAndBackgroundsGiveTheNotificationAPictureOfTheirOwn() = runTest {
        for (type in listOf(PortraitType.Typography, PortraitType.Preset)) {
            saved.value = ChosenPortrait(Portrait(PersonId("ada"), type = type), "Ada Okafor")
            val looks = looks(still = { "${it.portrait.type} of ${it.name}" })

            looks.of(NUMBER)
            runCurrent()

            assertEquals("$type of Ada Okafor", looks.of(NUMBER).still)
        }
    }

    @Test
    fun savedDataThatCannotBeReadChangesNothing() = runTest {
        val looks = looks(chosen = { flow { error("unreadable") } })

        looks.of(NUMBER)
        runCurrent()

        assertEquals(CallLook<String>(), looks.of(NUMBER))
        assertEquals(0, changes)
    }

    @Test
    fun theEndOfTheCallsStopsTheDecodingAndForgetsThePictures() = runTest {
        var stopped = false
        val looks = looks(
            still = {
                try {
                    decoded.await()
                } finally {
                    stopped = !decoded.isCompleted
                }
            },
        )
        looks.of(NUMBER)
        runCurrent()

        looks.clear()
        runCurrent()
        decoded.complete("late")
        runCurrent()

        assertEquals(true, stopped)
        assertEquals(0, saved.subscriptionCount.value)
        assertEquals(1, changes)
        // The next call asks again.
        assertEquals(CallLook<String>(), looks.of(NUMBER))
        runCurrent()
        assertEquals(CallLook(fillsScreen = true, still = "late"), looks.of(NUMBER))
        assertEquals(listOf(NUMBER, NUMBER), asked)
    }
}
