package dev.smartdialer.testing

import android.app.Activity
import android.app.Instrumentation.ActivityMonitor
import android.app.Instrumentation.ActivityResult
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.provider.DocumentsContract
import dev.smartdialer.PhoneDevice
import org.junit.Assert.assertEquals

/** Temporary documents and scripted picker results on the real framework activity-result path. */
internal class DeviceDocuments : AutoCloseable {
    private val resolver = PhoneDevice.context.contentResolver
    private val instrumentation = PhoneDevice.instrumentation
    private val documents = mutableListOf<Uri>()

    fun create(name: String, bytes: ByteArray? = null): Uri {
        val root = DocumentsContract.buildDocumentUri(MemoryDocumentsProvider.AUTHORITY, "root")
        val uri = checkNotNull(DocumentsContract.createDocument(resolver, root, "application/octet-stream", name))
        documents += uri
        if (bytes != null) write(uri, bytes)
        return uri
    }

    fun write(uri: Uri, bytes: ByteArray) {
        checkNotNull(resolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
    }

    fun read(uri: Uri): ByteArray = checkNotNull(resolver.openInputStream(uri)).use { it.readBytes() }

    fun pick(action: String, uri: Uri?, click: () -> Unit) {
        val filter = IntentFilter(action).apply { addDataType("*/*") }
        val result = if (uri == null) {
            ActivityResult(Activity.RESULT_CANCELED, null)
        } else {
            ActivityResult(Activity.RESULT_OK, Intent().setData(uri))
        }
        val monitor = ActivityMonitor(filter, result, true)
        instrumentation.addMonitor(monitor)
        try {
            click()
            assertEquals("Expected one launch of $action.", 1, monitor.hits)
            instrumentation.waitForIdleSync()
        } finally {
            instrumentation.removeMonitor(monitor)
        }
    }

    override fun close() {
        documents.forEach { DocumentsContract.deleteDocument(resolver, it) }
    }
}
