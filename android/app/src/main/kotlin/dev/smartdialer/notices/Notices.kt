// What the third-party notices screen shows. The library list and the license texts are assets:
// the list is checked against the build, and the texts are copied from files when the app is built:
// from the repository's `licenses` folder and LICENSE, and from inside some libraries' own files.

package dev.smartdialer.notices

import androidx.annotation.StringRes
import dev.smartdialer.R

/** Where the notices are in the app's assets. */
internal const val NOTICES_FOLDER = "notices"

internal const val LIBRARY_LIST = "$NOTICES_FOLDER/libraries.txt"

/** One library the app ships, the license its package declares, and where that was read. */
internal data class Library(val module: String, val license: String, val source: String)

/** The libraries in [list], which has one a line, its three parts separated by tabs. */
internal fun parseLibraries(list: String): List<Library> = list.lineSequence()
    .filter { it.isNotBlank() }
    .map { line ->
        val parts = line.split('\t')
        require(parts.size == 3 && parts.all { it.isNotBlank() }) { "Not a library line: $line" }
        Library(parts[0], parts[1], parts[2])
    }
    .toList()

/** A text of the notices screen. */
internal enum class NoticeText(val file: String, @param:StringRes val title: Int) {
    About("about.txt", R.string.notices_about),
    Apache("Apache-2.0.txt", R.string.notices_apache),
    Mit("MIT-terms.txt", R.string.notices_mit),
    Moonshine("Moonshine-LICENSE.txt", R.string.notices_moonshine),
    OnnxRuntime("ONNX-Runtime-MIT.txt", R.string.notices_onnx_runtime),
    SileroVad("Silero-VAD-MIT.txt", R.string.notices_silero_vad),
    Mpl("MPL-2.0.txt", R.string.notices_mpl),
    CcBy4("CC-BY-4.0.txt", R.string.notices_cc_by_4),
    CcBy3("CC-BY-3.0.txt", R.string.notices_cc_by_3),
    LiteRt("litert-LICENSE.txt", R.string.notices_litert_license),
    LiteRtOthers("litert-THIRD_PARTY_NOTICE.txt", R.string.notices_litert_others),
    LiteRtLm("litertlm-android-LICENSE.txt", R.string.notices_litertlm_license),
    LiteRtLmOthers("litertlm-android-THIRD_PARTY_NOTICE.txt", R.string.notices_litertlm_others),
    ;

    val asset: String get() = "$NOTICES_FOLDER/$file"
}

/** Lines of a long text drawn together, so that only what is on screen is laid out. */
private const val LINES_A_PIECE = 40

internal fun pieces(text: String): List<String> =
    text.lineSequence().chunked(LINES_A_PIECE) { it.joinToString("\n") }.toList()
