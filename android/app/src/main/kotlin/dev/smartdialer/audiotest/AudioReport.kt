// The call audio test report as text to keep or share.

package dev.smartdialer.audiotest

import dev.smartdialer.R
import dev.smartdialer.platform.audio.probe.ProbeReport
import dev.smartdialer.platform.audio.probe.ReportedResult

/**
 * [report] as lines of text. [text] gives the resource [text]'s first argument names, with the
 * others filled in. Names of states, outputs and failures are technical codes and are not worded.
 */
internal fun reportText(report: ProbeReport, text: (Int, Array<out Any>) -> String): String = buildString {
    fun words(id: Int, vararg args: Any) = text(id, args)

    fun known(value: Any?): String = when (value) {
        null -> words(R.string.audio_report_unknown)
        true -> words(R.string.audio_report_yes)
        false -> words(R.string.audio_report_no)
        else -> value.toString()
    }

    fun line(tested: ReportedResult): String {
        val result = tested.result
        val setup = result.setup
        val heard = words(
            R.string.audio_report_where,
            result.ability.name,
            setup.output.name,
            setup.bearer.name,
            setup.sim,
        )
        val where = setup.device?.let { words(R.string.audio_report_where_device, heard, it) } ?: heard
        val found = if (result.works) {
            words(R.string.audio_report_works, where, known(result.route), result.testedAt)
        } else {
            words(R.string.audio_report_fails, where, known(result.failure), result.testedAt)
        }
        return if (tested.counts) found else words(R.string.audio_report_old, found)
    }

    appendLine(words(R.string.audio_report_title))
    appendLine(words(R.string.audio_report_build, report.build))
    appendLine(words(R.string.audio_report_patch, report.securityPatch))
    appendLine(words(R.string.audio_report_server, known(report.server)))
    report.setup?.let { found ->
        appendLine(words(R.string.audio_report_shizuku, found.shizuku.name))
        appendLine(words(R.string.audio_report_shell, known(found.shell)))
        found.permissions.forEach { (name, held) ->
            appendLine(words(R.string.audio_report_permission, name.substringAfterLast('.'), known(held)))
        }
        appendLine(words(R.string.audio_report_interceptable, known(found.interceptable)))
        appendLine(
            words(R.string.audio_report_telephony, known(found.telephonyInput), known(found.telephonyOutput)),
        )
        found.failure?.let { appendLine(words(R.string.audio_report_problem, it.name)) }
    }
    if (report.results.isEmpty()) appendLine(words(R.string.audio_report_nothing))
    report.results.forEach { appendLine(line(it)) }
}
