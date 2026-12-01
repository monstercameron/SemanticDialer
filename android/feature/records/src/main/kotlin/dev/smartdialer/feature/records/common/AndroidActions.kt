package dev.smartdialer.feature.records.common

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.model.PhoneNumber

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
        clipboard(ClipData.newPlainText(label, text).markSensitive())
    }

    override fun share(title: String, text: String): ActionOutcome = outcome {
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, title)
            .putExtra(Intent.EXTRA_TEXT, text)
        start(Intent.createChooser(send, title))
    }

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
