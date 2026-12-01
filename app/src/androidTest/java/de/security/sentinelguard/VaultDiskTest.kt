package de.security.sentinelguard

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class VaultDiskTest {
    @Test fun restoresAuthenticatedArchiveOnAndroidAndRejectsAnOldRevision() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = Files.createTempDirectory(context.cacheDir.toPath(), "vault-test").toFile()
        val secret = "android instrumented vault test".toCharArray()
        val source = VaultDisk(directory.resolve("source.bgv"))
        val destination = VaultDisk(directory.resolve("destination.bgv"))
        try {
            val initialized = VaultSession.create(secret, null)
            try {
                initialized.initialize(source)
                initialized.add(VaultEntry("Test.txt", byteArrayOf(3, 5, 8)), source)
            } finally { initialized.close() }
            val transfer = source.read()
            val restored = VaultSession.create(secret, transfer)
            try {
                restored.initialize(destination, transfer)
                assertArrayEquals(byteArrayOf(3, 5, 8), restored.readEntry(0))
                assertArrayEquals(transfer, destination.read())
                restored.add(VaultEntry("Neu.txt", byteArrayOf(13)), destination)
                assertThrows(IllegalStateException::class.java) {
                    destination.write(transfer, expected = transfer)
                }
                assertArrayEquals(byteArrayOf(13), restored.readEntry(1))
            } finally { restored.close() }
        } finally {
            secret.fill('\u0000')
            directory.deleteRecursively()
        }
    }
}
