package dev.smartdialer.domain.rules

import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.CallRule
import dev.smartdialer.model.CallerVerification
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.RegionCode
import dev.smartdialer.model.RuleAction
import dev.smartdialer.model.RuleId
import dev.smartdialer.model.RuleMatch
import dev.smartdialer.model.RuleSchedule
import dev.smartdialer.model.ScreeningSettings
import dev.smartdialer.model.SpamCallerAction
import dev.smartdialer.model.TimeWindow
import dev.smartdialer.model.UnknownCallerAction
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

class OrderedRulesEngineTest {
    private val engine = OrderedRulesEngine()
    private val chicago = ZoneId.of("America/Chicago")
    private val noon = at(2026, 12, 1, 12, 0)
    private val stranger = "+1 415 555 0112"

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int): Instant =
        LocalDateTime.of(year, month, day, hour, minute).atZone(chicago).toInstant()

    private fun rule(
        match: RuleMatch,
        action: RuleAction,
        schedule: RuleSchedule = RuleSchedule.Always,
        id: String = "r",
    ) = CallRule(RuleId(id), match, action, schedule)

    /** Everything that could stop a call, all at once. */
    private val hostile = BlockingConfig(
        rules = listOf(rule(RuleMatch.NotInContacts, RuleAction.Block), rule(RuleMatch.Prefix("+1"), RuleAction.Block)),
        blockedNumbers = listOf(PhoneNumber(stranger), PhoneNumber("911"), PhoneNumber("112")),
        blockHidden = true,
        blockSpam = true,
    )

    private fun context(
        config: BlockingConfig = BlockingConfig(),
        contact: ContactStatus = ContactStatus.NotContact,
        emergencyCallback: Boolean = false,
        recent: List<CallEntry> = emptyList(),
        spam: Boolean = false,
        verification: CallerVerification = CallerVerification.NotChecked,
        now: Instant = noon,
        zone: ZoneId = chicago,
        screening: ScreeningSettings = ScreeningSettings(),
        home: DiallingPlan? = DiallingPlan.NorthAmerica,
    ) = RuleContext(config, contact, emergencyCallback, recent, spam, verification, now, zone, screening, home)

    private fun call(number: String?) = IncomingCall(
        CallId("now"),
        if (number == null) Party.Hidden else Party.Known(PhoneNumber(number)),
    )

    private fun earlier(
        number: String,
        ago: Duration,
        kind: CallKind = CallKind.Blocked,
        id: String = "before",
        now: Instant = noon,
    ) = CallEntry(CallId(id), Party.Known(PhoneNumber(number)), kind, now.minus(ago))

    private fun action(number: String?, context: RuleContext) = engine.decide(call(number), context).action

    @Test
    fun contactsAreNeverBlockedScreenedOrSilenced() {
        val screening = ScreeningSettings(UnknownCallerAction.Screen, SpamCallerAction.Screen)
        for (action in RuleAction.entries) {
            val config = hostile.copy(rules = listOf(rule(RuleMatch.Prefix("+1"), action)))
            val decision = engine.decide(
                call(stranger),
                context(config, ContactStatus.Contact, spam = true, screening = screening),
            )
            assertEquals(action.name, RuleDecision(RuleAction.Allow, RuleReason.Contact), decision)
        }
    }

    @Test
    fun emergencyCallbacksAlwaysRingHiddenOrNot() {
        for (number in listOf(stranger, null)) {
            val decision = engine.decide(call(number), context(hostile, emergencyCallback = true, spam = true))
            assertEquals(RuleAction.Allow, decision.action)
            assertEquals(RuleReason.EmergencyCallback, decision.reason)
        }
    }

    @Test
    fun aRecentCallToAnEmergencyNumberLetsEveryoneRing() {
        val dialled = earlier("911", Duration.ofMinutes(20), CallKind.Outgoing)
        assertEquals(RuleAction.Allow, action(stranger, context(hostile, recent = listOf(dialled))))
        assertEquals(RuleAction.Allow, action(null, context(hostile, recent = listOf(dialled))))

        val old = earlier("911", Duration.ofHours(2), CallKind.Outgoing)
        assertEquals(RuleAction.Block, action(stranger, context(hostile, recent = listOf(old))))
        // An incoming call from that number is not the user calling for help.
        val incoming = earlier("911", Duration.ofMinutes(1), CallKind.Missed)
        assertEquals(RuleAction.Block, action(stranger, context(hostile, recent = listOf(incoming))))
    }

    @Test
    fun emergencyNumbersAlwaysRing() {
        for (number in listOf("911", "112", "999", "000")) {
            assertEquals(number, RuleAction.Allow, action(number, context(hostile, spam = true)))
        }
    }

    @Test
    fun whenContactsCannotBeCheckedAShownNumberRings() {
        val context = context(hostile, ContactStatus.Unknown, spam = true)
        assertEquals(RuleReason.ContactsUnavailable, engine.decide(call(stranger), context).reason)
        assertEquals(RuleAction.Allow, action(stranger, context))
        // A withheld number cannot be a contact.
        assertEquals(RuleAction.Block, action(null, context))
    }

    @Test
    fun aPatternRuleBlocksOnlyTheNumbersItFits() {
        val config = BlockingConfig(listOf(rule(RuleMatch.Pattern("+1 415 555 0[1-3]??"), RuleAction.Block)))
        assertEquals(RuleAction.Block, action(stranger, context(config)))
        assertEquals(RuleAction.Block, action("(415) 555-0300", context(config)))
        assertEquals(RuleAction.Allow, action("(415) 555-0400", context(config)))
        // A withheld number fits no pattern.
        assertEquals(RuleAction.Allow, action(null, context(config)))
    }

    @Test
    fun noPatternReachesContactsEmergencyNumbersOrCallbacks() {
        val everything = BlockingConfig(listOf(rule(RuleMatch.Pattern("*?|+*?"), RuleAction.Block)))
        assertEquals(RuleAction.Block, action(stranger, context(everything)))
        val protected = listOf(
            context(everything, ContactStatus.Contact),
            context(everything, ContactStatus.Unknown),
            context(everything, emergencyCallback = true),
            context(everything, recent = listOf(earlier("911", Duration.ofMinutes(5), CallKind.Outgoing))),
        )
        protected.forEach { assertEquals(RuleAction.Allow, action(stranger, it)) }
        listOf("911", "112", "999", "000").forEach {
            assertEquals(it, RuleReason.EmergencyNumber, engine.decide(call(it), context(everything)).reason)
        }
    }

    @Test
    fun patternRulesTakeTheirTurnWithTheOtherRules() {
        val prefix = rule(RuleMatch.Prefix("+1 415"), RuleAction.Block, id = "prefix")
        val pattern = rule(RuleMatch.Pattern("* 0112"), RuleAction.Allow, id = "pattern")
        fun reason(config: BlockingConfig, spam: Boolean = false) =
            engine.decide(call(stranger), context(config, spam = spam)).reason

        assertEquals(RuleReason.Rule(RuleId("pattern")), reason(BlockingConfig(listOf(pattern, prefix))))
        assertEquals(RuleReason.Rule(RuleId("prefix")), reason(BlockingConfig(listOf(prefix, pattern))))
        // Blocked numbers come before every rule, and an Allow rule lets listed spam through.
        val blocked = BlockingConfig(listOf(pattern), blockedNumbers = listOf(PhoneNumber(stranger)))
        assertEquals(RuleReason.BlockedNumber, reason(blocked))
        assertEquals(RuleReason.Rule(RuleId("pattern")), reason(BlockingConfig(listOf(pattern)), spam = true))
        // A schedule limits a pattern as it does any rule.
        val nights = rule(RuleMatch.Pattern("* 0112"), RuleAction.Block, RuleSchedule.Nights)
        assertEquals(RuleReason.NothingMatched, reason(BlockingConfig(listOf(nights))))
    }

    @Test
    fun textThatIsNotAPatternLetsTheCallRing() {
        for (text in listOf("", "*", "^1.*", "[", "1".repeat(1_000))) {
            val config = BlockingConfig(listOf(rule(RuleMatch.Pattern(text), RuleAction.Block)))
            assertEquals(text, RuleAction.Allow, action(stranger, context(config)))
        }
    }

    @Test
    fun blockedNumbersMatchEveryWayOfWritingThemAndNothingElse() {
        val config = BlockingConfig(blockedNumbers = listOf(PhoneNumber("(415) 555-0112")))
        val table = listOf(
            "+1 415 555 0112" to RuleAction.Block,
            "1-415-555-0112" to RuleAction.Block,
            "4155550112" to RuleAction.Block,
            "011 1 415 555 0112" to RuleAction.Block,
            "+44 415 555 0112" to RuleAction.Allow,
            "+4155550112" to RuleAction.Allow,
            "555-0112" to RuleAction.Allow,
            "+1 415 555 01120" to RuleAction.Allow,
            "415-555-0112,9" to RuleAction.Allow,
        )
        for ((number, expected) in table) assertEquals(number, expected, action(number, context(config)))
        // Without knowing the home plan, only the same form matches.
        assertEquals(RuleAction.Allow, action("+1 415 555 0112", context(config, home = null)))
        assertEquals(RuleAction.Block, action("415 555 0112", context(config, home = null)))
    }

    @Test
    fun blockedNumbersBeatAllowRules() {
        val config = BlockingConfig(
            rules = listOf(rule(RuleMatch.Repeat(), RuleAction.Allow)),
            blockedNumbers = listOf(PhoneNumber(stranger)),
        )
        val context = context(config, recent = listOf(earlier(stranger, Duration.ofMinutes(1))))
        assertEquals(RuleReason.BlockedNumber, engine.decide(call(stranger), context).reason)
    }

    @Test
    fun hiddenNumbers() {
        assertEquals(RuleAction.Allow, action(null, context()))
        assertEquals(RuleAction.Block, action(null, context(BlockingConfig(blockHidden = true))))
        val rules = BlockingConfig(
            rules = listOf(
                rule(RuleMatch.Prefix("+1"), RuleAction.Block),
                rule(RuleMatch.Repeat(), RuleAction.Block),
                rule(RuleMatch.NotInContacts, RuleAction.Silence, id = "unknown"),
            ),
        )
        assertEquals(RuleReason.Rule(RuleId("unknown")), engine.decide(call(null), context(rules)).reason)
        val screen = ScreeningSettings(unknownCallers = UnknownCallerAction.Screen)
        assertEquals(RuleAction.Screen, action(null, context(screening = screen)))
    }

    @Test
    fun theFirstMatchingRuleDecides() {
        val block = rule(RuleMatch.Prefix("+1 415"), RuleAction.Block, id = "block")
        val allow = rule(RuleMatch.Prefix("+1 415 555"), RuleAction.Allow, id = "allow")
        assertEquals(RuleAction.Block, action(stranger, context(BlockingConfig(listOf(block, allow)))))
        assertEquals(RuleAction.Allow, action(stranger, context(BlockingConfig(listOf(allow, block)))))
        for (expected in RuleAction.entries) {
            val config = BlockingConfig(listOf(rule(RuleMatch.NotInContacts, expected)))
            assertEquals(expected, action(stranger, context(config)))
        }
    }

    @Test
    fun prefixesAcrossInternationalFormats() {
        val us = DiallingPlan.NorthAmerica
        val uk = DiallingPlan("44", "0", listOf("00"), 9..10)
        data class Row(val prefix: String, val number: String, val home: DiallingPlan?, val matches: Boolean)
        val table = listOf(
            Row("+1 900", "+1 (900) 555-0100", us, true),
            Row("+1 900", "1-900-555-0100", us, true),
            Row("+1 900", "900 555 0100", us, true),
            Row("+1 900", "900 555 0100", null, false),
            Row("+1 900", "+44 1900 555010", us, false),
            Row("+1 900", "+90 0555 0100", us, false),
            Row("+1 900", "90055", us, false),
            Row("+1 900", "0900 123 456", uk, false),
            Row("900", "+1 900 555 0100", us, true),
            Row("1900", "+1 900 555 0100", us, true),
            Row("900", "+90 0555 0100", us, false),
            Row("44", "+44 7000 000000", us, false),
            Row("+44 70", "070 1234 5678", uk, true),
            Row("070", "+44 70 1234 5678", uk, true),
            Row("+44 70", "00 44 70 1234 5678", uk, true),
            Row("00 44 70", "+44 70 1234 5678", uk, true),
            Row("011 44", "+44 70 1234 5678", us, true),
            Row("+44 70", "0044 70 1234 5678", null, false),
            Row("+44", "+44@example.com", us, false),
            Row("", "+1 900 555 0100", us, false),
            Row("+", "+1 900 555 0100", us, false),
            Row("abc", "+1 900 555 0100", us, false),
            Row("+1*", "+1 900 555 0100", us, false),
        )
        for (row in table) {
            val config = BlockingConfig(listOf(rule(RuleMatch.Prefix(row.prefix), RuleAction.Block)))
            val expected = if (row.matches) RuleAction.Block else RuleAction.Allow
            assertEquals(row.toString(), expected, action(row.number, context(config, home = row.home)))
        }
    }

    @Test
    fun countryRules() {
        val table = listOf(
            Triple("FR", "+33 1 23 45 67 89", true),
            Triple("FR", "011 33 1 23 45 67 89", true),
            Triple("FR", "+34 912 345 678", false),
            Triple("FR", "(330) 555-0100", false),
            Triple("IE", "+353 1 555 0100", true),
            // +1 is shared: the area code of a whole number says whose it is.
            Triple("US", "+1 415 555 0112", true),
            Triple("CA", "+1 415 555 0112", false),
            Triple("CA", "+1 416 555 0112", true),
            Triple("US", "+1 416 555 0112", false),
            Triple("JM", "+1 876 555 0112", true),
            Triple("US", "+1 876 555 0112", false),
            // Toll-free and unassigned codes, and numbers that are not whole, are from nowhere.
            Triple("US", "+1 800 555 0112", false),
            Triple("US", "+1 415 555", false),
            Triple("US", "+1 415 555 01120", false),
            // +7 is shared between two countries.
            Triple("RU", "+7 495 000 0000", true),
            Triple("KZ", "+7 495 000 0000", false),
            Triple("KZ", "+7 701 000 0000", true),
            Triple("RU", "+7 701 000 0000", false),
            Triple("RU", "+7", false),
            Triple("nonsense", "+33 1 23 45 67 89", false),
        )
        for ((country, number, matches) in table) {
            val config = BlockingConfig(listOf(rule(RuleMatch.Country(RegionCode(country)), RuleAction.Block)))
            val expected = if (matches) RuleAction.Block else RuleAction.Allow
            assertEquals("$country $number", expected, action(number, context(config)))
        }
    }

    @Test
    fun schedulesUseLocalTimeInTheGivenZone() {
        val nights = BlockingConfig(listOf(rule(RuleMatch.NotInContacts, RuleAction.Silence, RuleSchedule.Nights)))
        val table = listOf(
            at(2026, 12, 1, 21, 59) to RuleAction.Allow,
            at(2026, 12, 1, 22, 0) to RuleAction.Silence,
            at(2026, 12, 2, 0, 0) to RuleAction.Silence,
            at(2026, 12, 2, 6, 59) to RuleAction.Silence,
            at(2026, 12, 2, 7, 0) to RuleAction.Allow,
        )
        for ((now, expected) in table) assertEquals("$now", expected, action(stranger, context(nights, now = now)))

        // 22:30 in Chicago is early afternoon in Tokyo.
        val late = at(2026, 12, 1, 22, 30)
        assertEquals(RuleAction.Silence, action(stranger, context(nights, now = late)))
        assertEquals(
            RuleAction.Allow,
            action(stranger, context(nights, now = late, zone = ZoneId.of("Asia/Tokyo"))),
        )
    }

    @Test
    fun schedulesFollowTheClockThroughDaylightSavingChanges() {
        val window = RuleSchedule.Custom(TimeWindow(LocalTime.of(3, 0), LocalTime.of(4, 0)))
        val config = BlockingConfig(listOf(rule(RuleMatch.NotInContacts, RuleAction.Silence, window)))
        // Clocks jump from 02:00 to 03:00 on 8 March 2026: 08:00 UTC is 03:00 local.
        assertEquals(
            RuleAction.Silence,
            action(stranger, context(config, now = Instant.parse("2026-03-08T08:00:00Z"))),
        )
        // The day before, the same instant of day is 02:00 local.
        assertEquals(
            RuleAction.Allow,
            action(stranger, context(config, now = Instant.parse("2026-03-07T08:00:00Z"))),
        )
        // Clocks repeat 01:00 to 02:00 on 1 November 2026: both passes are inside the window.
        val repeated = RuleSchedule.Custom(TimeWindow(LocalTime.of(1, 0), LocalTime.of(2, 0)))
        val again = BlockingConfig(listOf(rule(RuleMatch.NotInContacts, RuleAction.Silence, repeated)))
        for (instant in listOf("2026-11-01T06:30:00Z", "2026-11-01T07:30:00Z")) {
            assertEquals(instant, RuleAction.Silence, action(stranger, context(again, now = Instant.parse(instant))))
        }
    }

    @Test
    fun repeatCallers() {
        val config = BlockingConfig(
            listOf(
                rule(RuleMatch.Repeat(), RuleAction.Allow),
                rule(RuleMatch.NotInContacts, RuleAction.Block),
            ),
        )
        fun result(entry: CallEntry?) = action(stranger, context(config, recent = listOfNotNull(entry)))
        assertEquals(RuleAction.Block, result(null))
        assertEquals(RuleAction.Allow, result(earlier(stranger, Duration.ofMinutes(5))))
        assertEquals(RuleAction.Allow, result(earlier("415 555 0112", Duration.ofMinutes(1), CallKind.Missed)))
        assertEquals(RuleAction.Block, result(earlier(stranger, Duration.ofSeconds(301))))
        assertEquals(RuleAction.Block, result(earlier(stranger, Duration.ofMinutes(1), CallKind.Outgoing)))
        assertEquals(RuleAction.Block, result(earlier("+1 415 555 0113", Duration.ofMinutes(1))))
        // This call itself, however it was dated, is not an earlier one.
        assertEquals(RuleAction.Block, result(earlier(stranger, Duration.ofSeconds(1), id = "now")))
        assertEquals(RuleAction.Block, result(earlier(stranger, Duration.ZERO)))
        assertEquals(RuleAction.Block, result(earlier(stranger, Duration.ofMinutes(-1))))
        val hidden = CallEntry(CallId("h"), Party.Hidden, CallKind.Missed, noon.minusSeconds(30))
        assertEquals(RuleAction.Block, action(null, context(config, recent = listOf(hidden))))
    }

    @Test
    fun spam() {
        data class Row(val block: Boolean, val choice: SpamCallerAction, val expected: RuleAction)
        val table = listOf(
            Row(true, SpamCallerAction.HangUp, RuleAction.Block),
            Row(true, SpamCallerAction.Screen, RuleAction.Block),
            Row(true, SpamCallerAction.Ring, RuleAction.Block),
            Row(false, SpamCallerAction.Screen, RuleAction.Screen),
            Row(false, SpamCallerAction.HangUp, RuleAction.Allow),
            Row(false, SpamCallerAction.Ring, RuleAction.Allow),
        )
        for (row in table) {
            val context = context(
                BlockingConfig(blockSpam = row.block),
                spam = true,
                screening = ScreeningSettings(spamCallers = row.choice),
            )
            assertEquals(row.toString(), row.expected, action(stranger, context))
        }
    }

    @Test
    fun onlyAChosenAllowRuleLetsBlockedSpamThrough() {
        val repeat = rule(RuleMatch.Repeat(), RuleAction.Allow, id = "repeat")
        val screen = rule(RuleMatch.NotInContacts, RuleAction.Screen, id = "screen")
        val allow = rule(RuleMatch.Prefix("+1 415"), RuleAction.Allow, id = "allow")
        val recent = listOf(earlier(stranger, Duration.ofMinutes(1)))
        fun result(vararg rules: CallRule) =
            engine.decide(call(stranger), context(BlockingConfig(rules.toList()), recent = recent, spam = true))

        assertEquals(RuleReason.LikelySpam, result(repeat).reason)
        assertEquals(RuleReason.LikelySpam, result(screen).reason)
        // The first matching rule is still the one that counts.
        assertEquals(RuleAction.Block, result(screen, allow).action)
        assertEquals(RuleAction.Allow, result(repeat, allow).action)
    }

    @Test
    fun unknownCallerScreeningSetting() {
        for (choice in UnknownCallerAction.entries) {
            val context = context(screening = ScreeningSettings(unknownCallers = choice))
            val expected = if (choice == UnknownCallerAction.Screen) RuleAction.Screen else RuleAction.Allow
            assertEquals(choice.name, expected, action(stranger, context))
        }
    }

    @Test
    fun warnings() {
        val failed = context(spam = true, verification = CallerVerification.Failed)
        assertEquals(
            setOf(CallWarning.LikelySpam, CallWarning.VerificationFailed),
            engine.decide(call(stranger), failed).warnings,
        )
        val quiet = context(BlockingConfig(warnSpam = false), spam = true)
        assertEquals(emptySet<CallWarning>(), engine.decide(call(stranger), quiet).warnings)
        val contact = context(contact = ContactStatus.Contact, spam = true)
        assertEquals(emptySet<CallWarning>(), engine.decide(call(stranger), contact).warnings)
        // Verification alone never stops a call.
        val unverified = context(verification = CallerVerification.Failed)
        assertEquals(RuleAction.Allow, action(stranger, unverified))
    }
}
