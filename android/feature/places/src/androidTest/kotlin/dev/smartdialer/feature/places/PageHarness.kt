package dev.smartdialer.feature.places

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.test.platform.app.InstrumentationRegistry
import dev.smartdialer.designsystem.SmartDialerTheme
import dev.smartdialer.designsystem.ThemeSettings
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.model.GeoPoint
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.PlaceKind
import dev.smartdialer.model.RegionCode
import dev.smartdialer.testing.SequentialIds
import dev.smartdialer.testing.capability.FakeFeatureRegistry
import dev.smartdialer.testing.data.FakeRepositories
import dev.smartdialer.ui.data.AppState
import dev.smartdialer.ui.data.LocalAppState
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.LocalFeatures
import dev.smartdialer.ui.nav.LocalFix
import dev.smartdialer.ui.nav.LocalIds
import dev.smartdialer.ui.nav.LocalRepositories
import dev.smartdialer.ui.nav.LocalRoute
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Route

internal val studio = Place(
    PlaceId("studio"),
    "Studio",
    PlaceKind.Work,
    RegionCode("US-TX"),
    center = GeoPoint(30.0, -97.0),
    tag = "Work",
)

internal fun text(id: Int, vararg values: Any): String =
    InstrumentationRegistry.getInstrumentation().targetContext.getString(id, *values)

/** Everything the app would provide around a places page, made of fakes. */
internal class PageHarness(
    val origin: DataOrigin = DataOrigin.Sample,
    features: Map<FeatureId, CapabilityState> = emptyMap(),
) {
    val data = FakeRepositories(origin)
    private val registry = FakeFeatureRegistry(features)
    private val ids = SequentialIds()
    private val app = AppState()

    /** The page in front of [navigator], as the app's shell draws it. */
    @Composable
    fun Page(navigator: Navigator) {
        val route: Route = navigator.route
        SmartDialerTheme(ThemeSettings()) {
            CompositionLocalProvider(
                LocalRoute provides route,
                LocalRepositories provides data.repositories,
                LocalIds provides ids,
                LocalFeatures provides registry,
                LocalFix provides {},
                LocalAppState provides app,
            ) {
                PlacesPage(route.page, navigator)
            }
        }
    }

    fun navigator(destination: Destination): Navigator = Navigator(homeOrigin = origin).also { it.open(destination) }
}
