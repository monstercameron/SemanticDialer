package dev.smartdialer.feature.settings.home

import dev.smartdialer.feature.settings.MainDispatcherRule
import dev.smartdialer.feature.settings.appearance.AppearanceViewModel
import dev.smartdialer.feature.settings.gestures.GesturesViewModel
import dev.smartdialer.feature.settings.watch
import dev.smartdialer.model.AnswerStyle
import dev.smartdialer.model.AppearanceSettings
import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.CallRule
import dev.smartdialer.model.ColorSource
import dev.smartdialer.model.ColorStyle
import dev.smartdialer.model.FavoritesLayout
import dev.smartdialer.model.GestureSettings
import dev.smartdialer.model.InCallLayout
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.RecordingSettings
import dev.smartdialer.model.RuleAction
import dev.smartdialer.model.RuleId
import dev.smartdialer.model.RuleMatch
import dev.smartdialer.model.SeedColor
import dev.smartdialer.model.TakeMessageSettings
import dev.smartdialer.model.ThemeMode
import dev.smartdialer.testing.data.FakeRuleRepository
import dev.smartdialer.testing.data.fakeSettingsStores
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class PageViewModelsTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val settings = fakeSettingsStores()
    private val rules = FakeRuleRepository()

    @Test
    fun theListSumsUpWhatIsSaved() = runTest {
        rules.save(BlockingConfig(rules = listOf(CallRule(RuleId("a"), RuleMatch.NotInContacts, RuleAction.Block))))
        val model = SettingsHomeViewModel(settings, rules)
        watch(model.state)

        assertEquals(2, model.state.value.ruleCount)
        assertEquals(MessageSummary.MissedAndDeclined, model.state.value.message)
        settings.takeMessage.update { it.copy(onMissed = false) }
        assertEquals(MessageSummary.Declined, model.state.value.message)
    }

    @Test
    fun summariesCoverEveryChoice() {
        assertEquals(MessageSummary.Off, messageSummary(TakeMessageSettings(onMissed = false, onDeclined = false)))
        assertEquals(MessageSummary.Missed, messageSummary(TakeMessageSettings(onDeclined = false)))
        val none = RecordingSettings(unknownNumbers = false)
        assertEquals(RecordingSummary.NotAutomatic, recordingSummary(none))
        assertEquals(RecordingSummary.UnknownNumbers, recordingSummary(RecordingSettings()))
        assertEquals(RecordingSummary.AllContacts, recordingSummary(none.copy(allContacts = true)))
        assertEquals(RecordingSummary.AllCalls, recordingSummary(RecordingSettings(allContacts = true)))
        val selected = none.copy(selectedPeople = setOf(PersonId("a")))
        assertEquals(RecordingSummary.SelectedContacts, recordingSummary(selected))
    }

    @Test
    fun repliesAreKeptOnlyWhenTheyAreTheUsers() = runTest {
        val model = SettingsHomeViewModel(settings, rules)
        val defaults = listOf("One", "Two")

        model.saveReplies(listOf(" Mine ", " "), defaults)
        assertEquals(listOf("Mine"), settings.replies.value.value.messages)
        model.saveReplies(defaults, defaults)
        assertEquals(emptyList<String>(), settings.replies.value.value.messages)
    }

    @Test
    fun appearanceChoicesAreSavedAndColorsReplaceTheWallpaper() = runTest {
        val model = AppearanceViewModel(settings.appearance)

        model.setThemeMode(ThemeMode.Dark)
        model.setSeed(SeedColor.Rose)
        assertEquals(ColorSource.Seed, settings.appearance.value.value.colorSource)
        model.setColorSource(ColorSource.Wallpaper)
        model.setColorStyle(ColorStyle.Cmf)
        model.setSecondSeed(SeedColor.Green)
        model.setFavoritesLayout(FavoritesLayout.Grid)
        model.setInCallLayout(InCallLayout.LargePills)
        model.setAnswerStyle(AnswerStyle.Tap)

        val expected = AppearanceSettings(
            themeMode = ThemeMode.Dark,
            colorSource = ColorSource.Seed,
            seed = SeedColor.Rose,
            secondSeed = SeedColor.Green,
            colorStyle = ColorStyle.Cmf,
            answerStyle = AnswerStyle.Tap,
            favoritesLayout = FavoritesLayout.Grid,
            inCallLayout = InCallLayout.LargePills,
        )
        assertEquals(expected, settings.appearance.value.value)
    }

    @Test
    fun gestureChoicesAreSaved() = runTest {
        val model = GesturesViewModel(settings.gestures, settings.appearance)

        model.setFlipToSilence(false)
        model.setPocketProtection(false)
        model.setAnswerStyle(AnswerStyle.Tap)

        assertEquals(GestureSettings(flipToSilence = false, pocketProtection = false), settings.gestures.value.value)
        assertEquals(AnswerStyle.Tap, settings.appearance.value.value.answerStyle)
    }
}
