// What the app hands to pages (ARCHITECTURE.md section 5). Only a page's entry function reads
// these; it passes narrow interfaces to its ViewModel, keyed by `LocalRoute.current.key`.

package dev.smartdialer.ui.nav

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import dev.smartdialer.domain.capability.FeatureRegistry
import dev.smartdialer.domain.capability.Fix
import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.domain.platform.IdSource
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.domain.telecom.TelecomGateway
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/** The route of the page being drawn. Each of two panes has its own. */
val LocalRoute = compositionLocalOf<Route> { error("No route provided") }

/** The data of this page's origin: the user's own or the sample, never both. */
val LocalRepositories = compositionLocalOf<Repositories> { error("No repositories provided") }

/** The phone of this page's origin: the real one or the pretend one. */
val LocalTelecom = compositionLocalOf<TelecomGateway> { error("No telecom gateway provided") }

/** Makes ids for new items of this page's origin; sample ids are marked as sample. */
val LocalIds = compositionLocalOf<IdSource> { error("No id source provided") }

/** Whether each feature can be used. */
val LocalFeatures = staticCompositionLocalOf<FeatureRegistry> { error("No feature registry provided") }

/** The only way to read the time. */
val LocalTimeSource = staticCompositionLocalOf<TimeSource> { error("No time source provided") }

/** Opens what puts a pause right, such as a permission question. Hand it to `CapabilityNotice`. */
val LocalFix = staticCompositionLocalOf<(Fix) -> Unit> { error("No fix handler provided") }

/** Emits a [Page] whenever the user re-taps the already-active tab (e.g. Home to scroll to top). */
val LocalTabReselect = staticCompositionLocalOf<Flow<Page>> { emptyFlow() }
