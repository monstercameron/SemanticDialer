// The whole of the voicemail package's view of Android. Rows are read by column name, so mapping
// and behaviour are tested on the computer.

package dev.smartdialer.androiddata.voicemail

import dev.smartdialer.androiddata.DataResult
import dev.smartdialer.androiddata.WriteResult
import dev.smartdialer.androiddata.provider.Row
import dev.smartdialer.domain.voicemail.VoicemailBlock

/** Every function blocks, and none throws for a missing permission or an unwilling provider. */
internal interface VoicemailGateway {
    /** Why voicemail cannot be read, or changed when [write], or null when it can. */
    fun blocker(write: Boolean = false): VoicemailBlock?

    /**
     * Voicemail rows, newest first, as [map] reads them; rows it gives null for are left out. Only
     * the one numbered [rowId] when it is given. At most [limit] rows are looked at.
     */
    fun <T : Any> voicemails(rowId: Long?, limit: Int, map: (Row) -> T?): DataResult<List<T>>

    /** What the sources say about themselves. */
    fun <T : Any> statuses(map: (Row) -> T?): DataResult<List<T>>

    fun markRead(rowId: Long): WriteResult

    fun delete(rowId: Long): WriteResult

    /**
     * The packages Android now has handling visual voicemail, over all SIMs; empty when there is
     * none, and null when Android will not tell.
     */
    fun visualVoicemailPackages(): Set<String>?

    /** Asks [sourcePackage] to fetch a voicemail's sound. False when the request was not sent. */
    fun requestContent(rowId: Long, sourcePackage: String): Boolean

    /** Asks [sourcePackage] to look for new voicemail. False when the request was not sent. */
    fun requestSync(sourcePackage: String): Boolean

    /** Calls [onChange] after each change until closed, or null when changes may not be watched. */
    fun observe(onChange: () -> Unit): AutoCloseable?
}
