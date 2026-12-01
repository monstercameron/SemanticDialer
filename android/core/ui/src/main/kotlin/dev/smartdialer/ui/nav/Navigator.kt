package dev.smartdialer.ui.nav

import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateListOf

/** A simple back stack. Pages ask it to open other pages; they never draw navigation bars. */
@Stable
class Navigator(start: List<Page> = listOf(Page.Home)) {
    private val stack = mutableStateListOf<Page>().apply { addAll(start) }

    val current: Page get() = stack.last()
    val entries: List<Page> get() = stack.toList()
    val canGoBack: Boolean get() = stack.size > 1

    fun open(page: Page) {
        if (page != current) stack.add(page)
    }

    /** Switch to a top-level tab, dropping what was above it. */
    fun switchTab(page: Page) {
        stack.clear()
        stack.add(Page.Home)
        if (page != Page.Home) stack.add(page)
    }

    fun back() {
        if (canGoBack) stack.removeAt(stack.lastIndex)
    }
}
