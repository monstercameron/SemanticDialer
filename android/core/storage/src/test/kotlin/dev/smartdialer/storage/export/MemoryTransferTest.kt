package dev.smartdialer.storage.export

import dev.smartdialer.storage.db.Environment
import dev.smartdialer.storage.db.MemoryEnvironment

// The export and import tests, against the database kept in memory. Files are real ones.

class MemoryTransferTest : TransferTests() {
    override fun newEnvironment(): Environment = MemoryEnvironment()
}

class MemoryRestoreTest : RestoreTests() {
    override fun newEnvironment(): Environment = MemoryEnvironment()
}
