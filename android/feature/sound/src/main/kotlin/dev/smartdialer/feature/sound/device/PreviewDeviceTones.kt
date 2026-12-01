// The sounds of a sample preview. A preview may never add to or delete the app's real files.

package dev.smartdialer.feature.sound.device

/**
 * The phone's own ringtones, to hear, and pretend picked files that live only in [files]. It does
 * not list the files the user really added, and neither copies nor deletes anything.
 */
internal class PreviewDeviceTones(
    private val phone: DeviceTones,
    private val files: MutableList<DeviceTone>,
    /** What a pretend file is called. */
    private val name: String,
) : DeviceTones {
    override suspend fun phoneTones(): List<DeviceTone> = phone.phoneTones()

    override suspend fun pickedFiles(): List<DeviceTone> = files.toList()

    override suspend fun keep(uri: String): DeviceTone {
        val tone = DeviceTone(uri, name, ToneOrigin.File)
        if (files.none { it.uri == uri }) files.add(tone)
        return tone
    }

    override suspend fun remove(uri: String): Boolean {
        files.removeAll { it.uri == uri }
        return true
    }
}
