package dev.smartdialer.storage.export

/*
 * A file written by version 1 of the format, never to be made again: every later version must
 * still read it. It holds an invented place, person's note, call note, ringtone and appearance
 * setting, made with the fewest key rounds to be quick to open.
 */

internal const val VERSION_1_PASSPHRASE = "Gr\u00fc\u00dfe 1"

internal val VERSION_1_FILE: String = listOf(
    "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",
    "L3fWM72NGiC7Kzm5Q1N0xyXo2tCkkXTtwgA=",
).joinToString("")
