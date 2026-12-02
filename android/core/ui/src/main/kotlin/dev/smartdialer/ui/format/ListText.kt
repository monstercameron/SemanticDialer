package dev.smartdialer.ui.format

import android.icu.text.ConstrainedFieldPosition
import android.icu.text.ListFormatter
import java.util.Locale

/**
 * [items] written as a list in [locale]'s own way, such as "a, b and c" in English and "a, b y c" in
 * Spanish. Never join words with a fixed separator: other languages put different words and marks
 * between them.
 */
fun listText(items: List<String>, locale: Locale = Locale.getDefault(), isolateItems: Boolean = false): String {
    val formatter = ListFormatter.getInstance(locale)
    if (!isolateItems) return formatter.format(items)

    // Isolate the elements after formatting so ICU can still see their first letters and choose
    // a contextual conjunction, such as Spanish "e" before "Irene".
    val list = formatter.formatToValue(items)
    val field = ConstrainedFieldPosition()
    return buildString {
        var end = 0
        while (list.nextPosition(field)) {
            // Element spans carry their index in the input. Literal separators carry no index.
            if (field.fieldValue !is Int || field.start < end) continue
            append(list, end, field.start)
            append(isolate(list.subSequence(field.start, field.limit).toString()))
            end = field.limit
        }
        append(list, end, list.length)
    }
}
