package dev.smartdialer.ui.components

import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.CapabilityState.Paused
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.capability.Fix
import dev.smartdialer.domain.capability.PauseReason
import dev.smartdialer.model.ModelKind
import dev.smartdialer.ui.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CapabilityNoticeTextTest {
    private fun paused(reason: PauseReason, fix: Fix? = null) =
        capabilityNoticeText(FeatureId.Recording, Paused(reason, fix))!!

    @Test
    fun saysNothingAboutAFeatureThatWorks() {
        assertNull(capabilityNoticeText(FeatureId.Recording, CapabilityState.Available))
    }

    @Test
    fun aFeatureThatIsNotEnabledHasNoFix() {
        val text = capabilityNoticeText(FeatureId.Recording, CapabilityState.NotEnabled)!!
        assertEquals(R.string.ui_capability_not_enabled_title, text.title)
        assertEquals(R.string.ui_feature_recording, text.feature)
        assertEquals(R.string.ui_capability_not_enabled_reason, text.reason)
        assertNull(text.fix)
        assertNull(text.fixLabel)
    }

    @Test
    fun everyFeatureHasItsOwnName() {
        assertEquals(FeatureId.entries.size, FeatureId.entries.map(::featureNameRes).toSet().size)
    }

    @Test
    fun everyReasonHasItsOwnSentence() {
        val reasons = listOf(
            PauseReason.Unknown,
            PauseReason.NotDefaultDialer,
            PauseReason.PermissionMissing,
            PauseReason.ShizukuNotRunning,
            PauseReason.NoCallAudio,
            PauseReason.NoSpeechIntoCalls,
            PauseReason.ModelMissing,
            PauseReason.DependencyPaused(FeatureId.Calls),
        )
        assertEquals(reasons.size, reasons.map { paused(it).reason }.toSet().size)
    }

    @Test
    fun everyFixHasItsOwnButtonAndIsPassedOn() {
        val fixes = listOf(
            Fix.BecomeDefaultDialer,
            Fix.GrantPermissions(setOf("android.permission.RECORD_AUDIO")),
            Fix.StartShizuku,
            Fix.RunAudioTest,
        ) + ModelKind.entries.map { Fix.ImportModel(it) }
        val texts = fixes.map { paused(PauseReason.Unknown, it) }
        assertEquals(fixes, texts.map { it.fix })
        assertEquals(fixes.size, texts.map { it.fixLabel!! }.toSet().size)
    }

    @Test
    fun aPauseTheUserCannotFixHasNoButton() {
        val text = paused(PauseReason.NoCallAudio)
        assertEquals(R.string.ui_capability_paused_title, text.title)
        assertNull(text.fixLabel)
        assertNull(text.reasonFeature)
    }

    @Test
    fun aPausedRequirementIsNamedAndKeepsItsFix() {
        val text = paused(PauseReason.DependencyPaused(FeatureId.Calls), Fix.BecomeDefaultDialer)
        assertEquals(R.string.ui_feature_recording, text.feature)
        assertEquals(R.string.ui_feature_calls, text.reasonFeature)
        assertEquals(R.string.ui_capability_fix_default_dialer, text.fixLabel)
    }
}
