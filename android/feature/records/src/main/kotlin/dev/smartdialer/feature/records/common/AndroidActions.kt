package dev.smartdialer.feature.records.common

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.feature.records.R
import dev.smartdialer.model.PhoneNumber

// Parcel strings use UTF-16. Keep ample space for chooser and clipboard metadata in the transaction.
internal const val HANDOFF_TEXT_LIMIT = 64 * 1024
internal const val HANDOFF_LABEL_LIMIT = 256

internal fun String.handoffPrefix(limit: Int): String {
    if (length <= limit) return this
    val end = if (limit > 0 && this[limit - 1].isHighSurrogate()) limit - 1 else limit
    return substring(0, end)
}

internal fun String.handoffText(notice: String): String {
    if (length <= HANDOFF_TEXT_LIMIT) return this
    val suffix = "\n\n$notice"
    return handoffPrefix(HANDOFF_TEXT_LIMIT - suffix.length) + suffix
}

/** The actions for pages of [origin]. */
internal fun systemActions(context: Context, origin: DataOrigin): SystemActions {
    val android = AndroidActions(context.applicationContext)
    return if (origin == DataOrigin.Sample) SampleActions(android) else android
}

/**
 * [SystemActions] through Android. Give it the application context, which outlives the page.
 * [clipboard] puts a clip on the system's clipboard.
 */
internal class AndroidActions(
    private val context: Context,
    private val clipboard: (ClipData) -> Unit = { clip ->
        checkNotNull(context.getSystemService(ClipboardManager::class.java)).setPrimaryClip(clip)
    },
) : SystemActions {
    // What is copied here comes from call notes and transcripts, so it is marked private.
    override fun copy(label: String, text: String): ActionOutcome = outcome {
        val clip = ClipData.newPlainText(label.handoffPrefix(HANDOFF_LABEL_LIMIT), bounded(text))
        clipboard(clip.markSensitive())
    }

    override fun share(title: String, text: String): ActionOutcome = outcome {
        val label = title.handoffPrefix(HANDOFF_LABEL_LIMIT)
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, label)
            .putExtra(Intent.EXTRA_TEXT, bounded(text))
        start(Intent.createChooser(send, label))
    }

    private fun bounded(text: String): String = text.handoffText(context.getString(R.string.records_handoff_truncated))

    override fun addToCalendar(title: String, description: String): ActionOutcome = outcome {
        start(
            Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
                .putExtra(CalendarContract.Events.TITLE, title)
                .putExtra(CalendarContract.Events.DESCRIPTION, description),
        )
    }

    override fun text(number: PhoneNumber): ActionOutcome = outcome {
        start(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number.raw, null)))
    }

    private fun start(intent: Intent) = context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    // Android throws runtime exceptions for a refusal and for text too long to pass on.
    private fun outcome(action: () -> Unit): ActionOutcome = try {
        action()
        ActionOutcome.Done
    } catch (missing: ActivityNotFoundException) {
        ActionOutcome.Unavailable
    } catch (refused: RuntimeException) {
        ActionOutcome.Unavailable
    }
}

/**
 * The actions of a sample page: copying and sharing the invented text work, but nothing opens that
 * would act on an invented number or fill the user's calendar.
 */
internal class SampleActions(private val real: SystemActions) : SystemActions by real {
    override fun addToCalendar(title: String, description: String) = ActionOutcome.Simulated

    override fun text(number: PhoneNumber) = ActionOutcome.Simulated
}
