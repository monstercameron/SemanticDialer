package dev.smartdialer.testing.recording

import dev.smartdialer.domain.recording.InjectResult
import dev.smartdialer.domain.recording.NoticeRecordingController
import dev.smartdialer.domain.recording.RecordingController
import dev.smartdialer.domain.recording.RecordingGrant
import dev.smartdialer.domain.recording.RecordingState
import dev.smartdialer.model.CallId
import dev.smartdialer.model.NoticeOccasion
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent

/** A real grant, and the controller that gave it and can withdraw it. */
class TestGrant(val controller: RecordingController, val grant: RecordingGrant)

/**
 * Runs the real controller until it allows [call] to be recorded. With [EVERYONE_NUMBER] the notice
 * is given first; with [ONE_PARTY_NUMBER] none is needed. With [keeping] false the grant is one
 * for captions, which may keep nothing.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun TestScope.grantRecording(
    call: CallId,
    number: String = EVERYONE_NUMBER,
    occasion: NoticeOccasion = NoticeOccasion.Recording,
    keeping: Boolean = true,
): TestGrant {
    val injector = FakeCallAudioInjector(immediate = InjectResult.Played)
    val controller = NoticeRecordingController(injector, FakeNoticeAudio(), backgroundScope) {
        FakeConnectedAt.plusSeconds(10)
    }
    controller.update(call, callConditions(number))
    controller.start(call, occasion, keeping)
    testScheduler.runCurrent()
    return TestGrant(controller, (controller.state(call).value as RecordingState.Recording).grant)
}
