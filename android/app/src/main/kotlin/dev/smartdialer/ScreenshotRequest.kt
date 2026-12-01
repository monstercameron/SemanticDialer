package dev.smartdialer

import dev.smartdialer.ui.nav.Page

/** What the screenshot extras of an intent ask for. */
internal data class ScreenshotRequest(val page: Page?, val dark: Boolean?)

/**
 * The request in the screenshot extras, or null. Any app can send them to the exported activity, so
 * outside a debug build they are not even read.
 */
internal fun screenshotRequest(debug: Boolean, page: () -> String?, dark: () -> Boolean?): ScreenshotRequest? {
    if (!debug) return null
    val name = page()
    return ScreenshotRequest(Page.entries.firstOrNull { it.name == name }, dark())
}
