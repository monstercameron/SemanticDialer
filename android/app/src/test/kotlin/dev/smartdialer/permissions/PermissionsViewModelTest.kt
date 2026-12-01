package dev.smartdialer.permissions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PermissionsViewModelTest {
    private val granted = mutableSetOf<String>()
    private var changes = 0
    private val model = PermissionsViewModel({ it in granted }, { changes++ })
    private val both = setOf("contacts", "calls")

    @Test
    fun nothingIsAskedByItself() {
        assertNull(model.step.value)
    }

    @Test
    fun onlyWhatIsMissingIsAsked() {
        granted += "calls"
        model.request(both)
        assertEquals(PermissionStep.Ask(setOf("contacts")), model.step.value)
        model.asked(explainable = emptySet())
        assertNull(model.step.value)
    }

    @Test
    fun whenNothingIsMissingOnlyTheChangeIsReported() {
        granted += both
        model.request(both)
        assertNull(model.step.value)
        assertEquals(1, changes)
    }

    @Test
    fun aSecondRequestWaitsForTheAnswer() {
        model.request(setOf("contacts"))
        model.asked(emptySet())
        model.request(setOf("calls"))
        assertNull(model.step.value)
        model.answered(mapOf("contacts" to true), emptySet())
        model.request(setOf("calls"))
        assertEquals(PermissionStep.Ask(setOf("calls")), model.step.value)
    }

    @Test
    fun aFirstRefusalAsksNoMore() {
        model.request(both)
        model.asked(emptySet())
        // Android would now explain, so it will ask again another time.
        model.answered(mapOf("contacts" to false, "calls" to false), both)
        assertNull(model.step.value)
        assertEquals(1, changes)
    }

    @Test
    fun aRefusalThatWasTheLastAsksNoMoreEither() {
        model.request(both)
        model.asked(explainable = both)
        model.answered(mapOf("contacts" to false, "calls" to false), emptySet())
        assertNull(model.step.value)
    }

    @Test
    fun whenAndroidWillNotAskTheSettingsAreOpened() {
        model.request(both)
        model.asked(emptySet())
        model.answered(mapOf("contacts" to false, "calls" to false), emptySet())
        assertEquals(PermissionStep.OpenSettings, model.step.value)
        model.settingsOpened()
        assertNull(model.step.value)
    }

    @Test
    fun choosingApproximateLocationIsAnAnswer() {
        val fine = "android.permission.ACCESS_FINE_LOCATION"
        val coarse = "android.permission.ACCESS_COARSE_LOCATION"
        model.request(setOf(fine, coarse))
        model.asked(emptySet())
        model.answered(mapOf(fine to false, coarse to true), emptySet())
        assertNull(model.step.value)
    }

    @Test
    fun anInterruptedQuestionDoesNothing() {
        model.request(both)
        model.asked(emptySet())
        model.answered(emptyMap(), emptySet())
        assertNull(model.step.value)
    }

    @Test
    fun anAnswerAfterTheProcessRestartedOnlyReportsTheChange() {
        model.answered(mapOf("contacts" to false), emptySet())
        assertNull(model.step.value)
        assertEquals(1, changes)
    }
}
