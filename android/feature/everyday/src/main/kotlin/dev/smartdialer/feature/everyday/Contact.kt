package dev.smartdialer.feature.everyday

import android.Manifest
import android.content.pm.PackageManager
import android.telephony.TelephonyManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Mail
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.model.Contact
import dev.smartdialer.model.Person
import dev.smartdialer.model.RegionCode
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.components.AvatarSubject
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.format.isolate
import dev.smartdialer.ui.format.isolateLtr
import dev.smartdialer.ui.format.rememberPhoneNumberFormat
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.LocalFeatures
import dev.smartdialer.ui.nav.LocalRepositories
import dev.smartdialer.ui.nav.LocalRoute
import dev.smartdialer.ui.nav.LocalTelecom
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page
import java.util.Locale

/** The country the phone is connected in, which needs no permission to ask. */
@Composable
private fun rememberDeviceRegion(): RegionCode? {
    val context = LocalContext.current
    return remember(context) {
        val telephony = context.getSystemService(TelephonyManager::class.java)
        listOf(telephony?.networkCountryIso, telephony?.simCountryIso)
            .firstOrNull { !it.isNullOrEmpty() }
            ?.let { RegionCode(it.uppercase(Locale.ROOT)) }
    }
}

/** The entry of the contact page: it reads what the app hands to pages. */
@Composable
internal fun ContactPage(navigator: Navigator, modifier: Modifier = Modifier) {
    val data = LocalRepositories.current
    val telecom = LocalTelecom.current
    val features = LocalFeatures.current
    val route = LocalRoute.current
    val region = rememberDeviceRegion()
    val spam = LocalSpamCheck.current
    val person = (route.destination as? Destination.Contact)?.person
    val model = viewModel(key = "everyday:contact:${route.key}") {
        ContactViewModel(person, data, telecom, features, region, spam)
    }
    val state by model.state.collectAsStateWithLifecycle()
    PageEffects(model, navigator)
    // Without a person, as when the pane opens beside its list, the page asks for one.
    val missing = if (person == null) R.string.everyday_contact_choose else R.string.everyday_contact_not_found
    ContactScreen(state, model, navigator, data.origin, missing, modifier)
    val draft by model.changes.draft.collectAsStateWithLifecycle()
    draft?.let {
        ContactEditorDialog(
            it,
            onChange = model.changes::change,
            onSave = model::saveContact,
            onOtherApp = model::handOver,
            onDismiss = model.changes::cancel,
        )
    }
    CameraForVideo(model)
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { model.checkRtt() }
}

/** Asks for the camera, if need be, once a video call is wanted. */
@Composable
private fun CameraForVideo(model: ContactViewModel) {
    val wanted by model.videoWanted.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // The page may be drawn where nothing can ask, such as a design preview.
    if (wanted == null) return
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission(), model::startVideo)
    LaunchedEffect(wanted) {
        val camera = Manifest.permission.CAMERA
        if (context.checkSelfPermission(camera) == PackageManager.PERMISSION_GRANTED) {
            model.startVideo(true)
        } else {
            ask.launch(camera)
        }
    }
}

@Composable
private fun ContactScreen(
    state: ContactState,
    model: ContactViewModel,
    navigator: Navigator,
    origin: DataOrigin,
    @StringRes missing: Int,
    modifier: Modifier = Modifier,
) {
    val person = (state.person as? Load.Ready)?.value
    var dialog by rememberSaveable { mutableStateOf<ContactDialog?>(null) }
    val numbers = rememberPhoneNumberFormat()
    val hidden = stringResource(R.string.everyday_hidden_number)
    val name = person?.let { it.name ?: it.primaryNumber?.number?.let(numbers::display) } ?: hidden

    TopBarPage(
        title = "",
        navigator = navigator,
        modifier = modifier,
        actions = { if (person != null) ContactActions(person, model) },
    ) {
        if (state.access.needsNotice) {
            item(key = "access") {
                AccessNotice(FeatureId.Recents, state.access, navigator, Destination.of(Page.Contacts))
            }
        }
        when {
            state.person == Load.Loading -> item(key = "loading") { LoadingRow() }

            state.person == Load.Failed -> item(key = "failed") { FailedRow(model::retry) }

            person == null -> item(key = "nobody") { MessageRow(stringResource(missing)) }

            else -> {
                item(key = "hero") {
                    Hero(
                        name,
                        person.name ?: person.avatarNumber,
                        128.dp,
                        spam = state.spam,
                        avatarSubject = AvatarSubject(person.id),
                    )
                }
                item(key = "actions") { ContactButtons(person, name, model) }
                if (state.rtt) {
                    item(key = "rtt") { RttCallRow { person.primaryNumber?.number?.let(model::callWithText) } }
                }
                if (state.calls.needsNotice) {
                    item(key = "calls") {
                        // A real person's id never goes to a sample page, so the sample starts at the list.
                        AccessNotice(FeatureId.Calls, state.calls, navigator, Destination.of(Page.Contacts))
                    }
                }
                details(person, state, model, origin)
                item(key = "settings") { ContactSettings(person, state, origin, navigator) { dialog = it } }
                item(key = "notes") { ContactNotes(state) { dialog = ContactDialog.Note } }
                if (person is Contact && model.canMerge) {
                    item(key = "merge") { MergeRow { dialog = ContactDialog.Merge } }
                }
                item(key = "block") {
                    BlockRow(person) {
                        // Contacts are never blocked, so for them only the rules are shown.
                        if (person is Contact || !model.canBlock()) {
                            navigator.open(Page.Blocking)
                        } else {
                            dialog = ContactDialog.Block
                        }
                    }
                }
            }
        }
    }

    val open = dialog
    if (person != null && open != null) {
        ContactDialogs(open, person, name, state, model, origin) { dialog = null }
    }
}

private val Person.avatarNumber: String get() = primaryNumber?.number?.raw.orEmpty()

@Composable
private fun ContactActions(person: Person, model: ContactViewModel) {
    if (person is Contact) {
        IconToggleButton(checked = person.favorite, onCheckedChange = model::setFavorite) {
            Icon(
                if (person.favorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                contentDescription = stringResource(R.string.everyday_favorite_description),
                tint = if (person.favorite) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
    }
    IconButton(onClick = model::edit) {
        Icon(Icons.Rounded.Edit, contentDescription = stringResource(R.string.everyday_contact_edit_description))
    }
}

@Composable
private fun ContactButtons(person: Person, name: String, model: ContactViewModel) {
    val number = person.primaryNumber?.number
    Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ActionButton(
            stringResource(R.string.everyday_call),
            { number?.let(model::call) },
            Modifier.weight(1f),
            icon = Icons.Rounded.Call,
            style = ActionStyle.Filled,
            size = ActionSize.Medium,
            enabled = number != null,
        )
        ActionButton(
            stringResource(R.string.everyday_message),
            { number?.let(model::message) },
            Modifier.weight(1f),
            icon = Icons.AutoMirrored.Rounded.Chat,
            size = ActionSize.Medium,
            enabled = number != null,
        )
        ActionButton(
            stringResource(R.string.everyday_contact_video),
            { number?.let(model::video) },
            Modifier.weight(1f),
            icon = Icons.Rounded.Videocam,
            size = ActionSize.Medium,
            enabled = number != null,
        )
    }
}

/** Starts the call with text from the first moment. Shown only where the SIM offers it. */
@Composable
private fun RttCallRow(onClick: () -> Unit) {
    SegmentedGroup(Modifier.padding(bottom = 16.dp)) {
        ListRow(stringResource(R.string.everyday_rtt_call), icon = Icons.Rounded.Keyboard, onClick = onClick)
    }
}

/** The numbers, each of which calls when pressed. */
private fun LazyListScope.details(person: Person, state: ContactState, model: ContactViewModel, origin: DataOrigin) {
    item(key = "details") {
        val numbers = rememberPhoneNumberFormat()
        val sim = simLabel(state.sim, state.sims, origin)
        SegmentedGroup {
            person.numbers.forEach { entry ->
                val shown = numbers.display(entry.number)
                val kind = entry.customLabel ?: stringResource(entry.kind.label)
                ListRow(
                    shown,
                    supporting = if (sim == null) {
                        kind
                    } else {
                        stringResource(R.string.everyday_contact_kind_sim, kind, sim)
                    },
                    icon = Icons.Rounded.Call,
                    onClick = { model.call(entry.number) },
                    modifier = Modifier.clickLabel(stringResource(R.string.everyday_call_action, isolate(shown))),
                )
            }
            val emails = (person as? Contact)?.emails.orEmpty()
            emails.forEach { address ->
                ListRow(
                    isolateLtr(address),
                    supporting = stringResource(R.string.everyday_contact_email),
                    icon = Icons.Rounded.Mail,
                    modifier = Modifier.clickLabel(stringResource(R.string.everyday_contact_email)),
                    onClick = { model.email(address) },
                )
            }
        }
    }
}
