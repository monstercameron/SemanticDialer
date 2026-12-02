// The entry of the portrait pages. Only this file reads what the app provides; the screens below
// it take state and callbacks.

package dev.smartdialer.feature.portraits

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.data.ContactPictureSync
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.ui.components.CapabilityNotice
import dev.smartdialer.ui.components.DialerTopBar
import dev.smartdialer.ui.components.OrdinaryAction
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.LocalFeatures
import dev.smartdialer.ui.nav.LocalFix
import dev.smartdialer.ui.nav.LocalPaneInfo
import dev.smartdialer.ui.nav.LocalRepositories
import dev.smartdialer.ui.nav.LocalRoute
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page
import dev.smartdialer.ui.nav.PaneRole
import kotlinx.coroutines.Dispatchers
import dev.smartdialer.ui.R as UiR

/** Widest a single column page grows before it is centred: 600dp of content plus 16dp gutters. */
internal val PageWidth = 632.dp

/** Pages lower than this are short, such as a phone on its side. */
internal val ShortPage = 480.dp

/** The real editor and startup use the same contact-picture journal. */
val LocalContactPictureSync = staticCompositionLocalOf<ContactPictureSync?> { null }

/** Draws every page whose area is Portraits. */
@Composable
fun PortraitsPage(page: Page, navigator: Navigator, modifier: Modifier = Modifier) {
    val route = LocalRoute.current
    val features = LocalFeatures.current
    val feature by remember(features) { features.state(FeatureId.Portraits) }.collectAsState()
    // The sample preview always works. Real pages wait for the feature.
    if (route.origin == DataOrigin.Real && feature != CapabilityState.Available) {
        PortraitsUnavailable(page, feature, navigator, modifier)
        return
    }
    when (page) {
        Page.Portraits -> GalleryRoute(navigator, modifier)
        Page.PortraitEditor -> EditorRoute(navigator, modifier)
        else -> Unit
    }
}

@Composable
private fun GalleryRoute(navigator: Navigator, modifier: Modifier) {
    val repositories = LocalRepositories.current
    val media = LocalPortraitMedia.current
    val sync = LocalContactPictureSync.current
    val viewModel = viewModel(key = LocalRoute.current.key) {
        PortraitGalleryViewModel(repositories.contacts, repositories.portraits, media, contactPictures = sync)
    }
    val state by viewModel.state.collectAsState()
    val pane = LocalPaneInfo.current
    // No back arrow when this is the list beside its detail and the rail already leads away.
    val hideBack = pane.role == PaneRole.List && pane.hasRail
    PortraitGallery(
        state = state,
        pictures = media,
        onBack = if (hideBack) null else ({ navigator.back() }),
        onOpen = { navigator.open(Destination.PortraitEditor(it)) },
        modifier = modifier,
    )
}

@Composable
private fun EditorRoute(navigator: Navigator, modifier: Modifier) {
    val route = LocalRoute.current
    val person = (route.destination as? Destination.PortraitEditor)?.person
    if (person == null) {
        // A detail pane opened beside its list, with nobody chosen yet.
        EditorMessage(stringResource(R.string.portraits_editor_nobody), { navigator.back() }, modifier)
        return
    }
    val repositories = LocalRepositories.current
    val media = LocalPortraitMedia.current
    val sample = route.origin == DataOrigin.Sample
    val contactPictures = LocalContactPictureSync.current
    val viewModel = viewModel(key = route.key) {
        PortraitEditorViewModel(
            person,
            repositories.contacts,
            repositories.portraits,
            media,
            sample = sample,
            contactPictures = contactPictures,
            callColor = media?.let { store -> { file, at -> pictureColor(store, file, at, Dispatchers.Default) } },
        ) { portrait, name -> contactPictureFile(portrait, name, media, Dispatchers.Default) }
    }
    val state by viewModel.state.collectAsState()
    // Ask after confirmation to enable, or when the user turns the switch off.
    val context = LocalContext.current
    var pendingContactPicture by rememberSaveable(route.key) { mutableStateOf<Boolean?>(null) }
    val askToWrite = rememberLauncherForActivityResult(RequestPermission()) { granted ->
        val enabled = pendingContactPicture
        pendingContactPicture = null
        if (enabled != null) {
            if (granted) viewModel.setContactPicture(enabled) else viewModel.contactAccessRefused()
        }
    }
    // The system's picker: it needs no storage permission and gives only what the user picks.
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { picked ->
        if (picked != null) viewModel.importPicture(picked.toString())
    }
    PortraitEditor(
        state = state,
        pictures = media,
        actions = viewModel,
        onChoose = if (media == null) {
            null
        } else {
            { picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageAndVideo)) }
        },
        onBack = { navigator.back() },
        onPreviewCall = { navigator.open(Destination.DuringCall(Page.IncomingPortrait, person)) },
        onContact = { navigator.open(Destination.Contact(person)) },
        modifier = modifier,
        onContactPicture = { enabled ->
            val permission = Manifest.permission.WRITE_CONTACTS
            if (sample || context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) {
                viewModel.setContactPicture(enabled)
            } else {
                pendingContactPicture = enabled
                askToWrite.launch(permission)
            }
        },
        sample = sample,
        contactPermissionPending = pendingContactPicture != null,
    )
}

/** Why the user's own portraits cannot be used, with the labelled sample to look at instead. */
@Composable
private fun PortraitsUnavailable(page: Page, feature: CapabilityState, navigator: Navigator, modifier: Modifier) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val title = if (page == Page.PortraitEditor) {
            R.string.portraits_editor_title_plain
        } else {
            R.string.portraits_gallery_title
        }
        DialerTopBar(
            title = stringResource(title),
            modifier = Modifier.widthIn(max = PageWidth).fillMaxWidth(),
            onBack = { navigator.back() },
        )
        CapabilityNotice(
            feature = FeatureId.Portraits,
            state = feature,
            onFix = LocalFix.current,
            modifier = Modifier.widthIn(max = PageWidth).padding(16.dp),
            // The sample opens at its gallery: this person is not one of the sample people.
            ordinaryAction = OrdinaryAction(UiR.string.ui_action_see_sample) {
                navigator.openSample(Destination.Plain(Page.Portraits))
            },
        )
    }
}
