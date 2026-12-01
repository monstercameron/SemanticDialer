package dev.smartdialer.ui.format

import android.icu.text.ListFormatter
import java.util.Locale

/**
 * [items] written as a list in [locale]'s own way, such as "a, b and c" in English and "a, b y c" in
 * Spanish. Never join words with a fixed separator: other languages put different words and marks
 * between them.
 */
fun listText(items: List<String>, locale: Locale = Locale.getDefault()): String =
    ListFormatter.getInstance(locale).format(items)
