package dev.smartdialer.androiddata

import android.content.Context
import dev.smartdialer.androiddata.calllog.AndroidCallLogRepository
import dev.smartdialer.androiddata.calllog.CallPlaces
import dev.smartdialer.androiddata.contacts.AndroidContactRepository
import dev.smartdialer.androiddata.contacts.ContactEditor
import dev.smartdialer.androiddata.contacts.ContactPhotos
import dev.smartdialer.androiddata.provider.AndroidProviderGateway
import dev.smartdialer.androiddata.sims.SimDirectory
import dev.smartdialer.androiddata.sims.TelecomPhoneAccounts
import dev.smartdialer.domain.platform.AppDispatchers

/**
 * The phone's own data. The app makes one and keeps it. Making it reads nothing and needs no
 * permission.
 */
class AndroidData(
    context: Context,
    dispatchers: AppDispatchers,
    callPlaces: CallPlaces = CallPlaces.None,
    /** Looks up a device-local photo tag for a raw contact, creating it if requested. */
    pictureOwner: suspend (rawContact: Long, create: Boolean) -> String? = { _, _ -> null },
) : AutoCloseable {
    private val app = context.applicationContext

    private val gateway = AndroidProviderGateway(app)

    val contacts = AndroidContactRepository(gateway, dispatchers, pictureOwner)

    val callLog = AndroidCallLogRepository(gateway, contacts.matching, callPlaces, dispatchers)

    val sims = SimDirectory(TelecomPhoneAccounts(app), dispatchers)

    val contactEditor = ContactEditor(app, contacts, dispatchers)

    val contactPhotos = ContactPhotos(app, dispatchers)

    /** Call after permissions are granted, so that lists already on screen fill. */
    fun refresh() {
        contacts.refresh()
        callLog.refresh()
    }

    override fun close() {
        contacts.close()
        callLog.close()
    }
}
