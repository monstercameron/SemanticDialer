// What the user is told after an export or import that did not carry or place everything.

package dev.smartdialer.feature.settings.data

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.smartdialer.domain.export.LeftOut
import dev.smartdialer.domain.export.MediaKind
import dev.smartdialer.feature.settings.R
import dev.smartdialer.feature.settings.common.SettingsDialog
import dev.smartdialer.feature.settings.ports.BackupResult
import dev.smartdialer.ui.format.isolate

/** The most names of people listed; the rest are counted. */
private const val NAMES_SHOWN = 10

/** One line of a notice: a text, with a count or names put in it if it takes them. */
internal data class NoticeLine(@param:StringRes val text: Int, val count: Int? = null, val names: String? = null)

private fun lostText(kind: MediaKind): Int = when (kind) {
    MediaKind.Recording -> R.string.settings_data_lost_recordings
    MediaKind.Message -> R.string.settings_data_lost_messages
    MediaKind.Greeting -> R.string.settings_data_lost_greetings
    MediaKind.Portrait -> R.string.settings_data_lost_portraits
    MediaKind.Ringtone -> R.string.settings_data_lost_ringtones
}

/** What an export that wrote its file left out of it. */
internal fun exportNotice(leftOut: LeftOut): List<NoticeLine> =
    listOf(NoticeLine(R.string.settings_data_export_incomplete_intro)) + omissionNotice(leftOut)

private fun omissionNotice(leftOut: LeftOut): List<NoticeLine> = buildList {
    MediaKind.entries.forEach { kind ->
        leftOut.lostFiles[kind]?.let { add(NoticeLine(lostText(kind), it)) }
    }
    if (leftOut.missingFiles > 0) add(NoticeLine(R.string.settings_data_files_missing, leftOut.missingFiles))
    if (leftOut.unreadableFiles > 0) {
        add(NoticeLine(R.string.settings_data_files_unreadable, leftOut.unreadableFiles))
    }
    if (leftOut.unreadable > 0) add(NoticeLine(R.string.settings_data_items_unreadable, leftOut.unreadable))
    if (leftOut.callHistoryUnread) add(NoticeLine(R.string.settings_data_history_not_exported))
    if (leftOut.contactsUnread) add(NoticeLine(R.string.settings_data_contacts_not_exported))
    if (leftOut.peopleNotInContacts > 0) {
        add(NoticeLine(R.string.settings_data_people_gone, leftOut.peopleNotInContacts))
    }
}

/** What became of an import that was saved. */
internal fun importNotice(result: BackupResult.Imported): List<NoticeLine> = buildList {
    val report = result.report
    if (result.intoNewDatabase) add(NoticeLine(R.string.settings_data_recovered_restart))
    if (report.replacementSkipped) add(NoticeLine(R.string.settings_data_replace_used_merge))
    if (report.omissions == null) add(NoticeLine(R.string.settings_data_backup_completeness_unknown))
    report.omissions?.let { addAll(omissionNotice(it)) }
    if (!report.fileOptions.includeRecordings) add(NoticeLine(R.string.settings_data_backup_without_audio))
    if (!report.fileOptions.includeTranscripts) add(NoticeLine(R.string.settings_data_backup_without_words))
    if (report.history.failed > 0) {
        add(NoticeLine(R.string.settings_data_history_not_restored, report.history.failed))
    }
    if (report.history.unmatchedLines > 0) {
        add(NoticeLine(R.string.settings_data_history_lines_unmatched, report.history.unmatchedLines))
    }
    if (report.contactsUnread) add(NoticeLine(R.string.settings_data_contacts_not_matched))
    fun people(@StringRes text: Int, ambiguous: Boolean) {
        val these = report.unplaced.filter { it.ambiguous == ambiguous }
        if (these.isEmpty()) return
        val names = these.mapNotNull { it.name }.take(NAMES_SHOWN)
        add(NoticeLine(text, these.size))
        if (names.isNotEmpty()) {
            val listed = names.joinToString("\n") { "• ${isolate(it)}" }
            add(NoticeLine(R.string.settings_data_names, names = listed))
        }
        val others = these.size - names.size
        if (others > 0) add(NoticeLine(R.string.settings_data_names_more, others))
    }
    people(R.string.settings_data_people_unmatched, ambiguous = false)
    people(R.string.settings_data_people_ambiguous, ambiguous = true)
    if (report.unplaced.isNotEmpty()) add(NoticeLine(R.string.settings_data_people_next))
}

/** Stays until the user says it has been read. */
@Composable
internal fun BackupNoticeDialog(result: BackupResult, onRead: () -> Unit) {
    val (title, lines) = when (result) {
        is BackupResult.WrittenIncomplete ->
            R.string.settings_data_export_incomplete_title to exportNotice(result.leftOut)

        is BackupResult.Imported -> {
            val heading = if (result.report.complete) {
                R.string.settings_data_recovered_title
            } else {
                R.string.settings_data_import_check_title
            }
            heading to importNotice(result)
        }

        else -> return
    }
    SettingsDialog(stringResource(title), onDismiss = onRead) {
        lines.forEach { line ->
            val text = when {
                line.names != null -> stringResource(line.text, line.names)
                line.count != null -> stringResource(line.text, line.count)
                else -> stringResource(line.text)
            }
            Text(text, Modifier.padding(bottom = 8.dp))
        }
    }
}
