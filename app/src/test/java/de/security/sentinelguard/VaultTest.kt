package de.security.sentinelguard

import java.io.ByteArrayInputStream
import javax.crypto.AEADBadTagException
import org.junit.Assert.*
import org.junit.Test

class VaultTest {
    private val secret = "a separate vault passphrase".toCharArray()

    @Test fun encryptedBackupCanBeOpenedWithSamePassphrase() {
        val first = VaultSession.create(secret, null)
        val bytes = byteArrayOf(1, 2, 3)
        val backup = try { first.encode(listOf(VaultEntry("Unterlagen.pdf", bytes))) } finally { first.close() }
        val second = VaultSession.create(secret, backup)
        try {
            assertEquals("Unterlagen.pdf", second.entries.single().name)
            assertArrayEquals(bytes, second.entries.single().data)
        } finally { second.close() }
    }

    @Test fun wrongKeyAndTamperAreRejected() {
        val salt = VaultCodec.newSalt()
        val key = VaultCodec.derive(secret, salt)
        val archive = VaultCodec.seal(emptyList(), key, salt)
        assertThrows(AEADBadTagException::class.java) { VaultCodec.open(archive, ByteArray(32)) }
        archive[20] = (archive[20].toInt() xor 1).toByte()
        assertThrows(AEADBadTagException::class.java) { VaultCodec.open(archive, key) }
        key.fill(0)
    }

    @Test fun everySealUsesANewNonce() {
        val salt = VaultCodec.newSalt()
        val key = ByteArray(32) { 4 }
        val a = VaultCodec.seal(emptyList(), key, salt)
        val b = VaultCodec.seal(emptyList(), key, salt)
        assertFalse(a.copyOfRange(20, 32).contentEquals(b.copyOfRange(20, 32)))
    }

    @Test fun malformedAndOversizedInputsAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { VaultCodec.salt(ByteArray(51)) }
        assertThrows(IllegalArgumentException::class.java) { VaultCodec.readBounded(ByteArrayInputStream(ByteArray(5)), 4) }
        assertThrows(IllegalArgumentException::class.java) {
            VaultCodec.seal(listOf(VaultEntry("large", ByteArray(VaultCodec.maxDocument + 1))), ByteArray(32), VaultCodec.newSalt())
        }
    }

    @Test fun anUnlockStartedBeforeLockCannotPublishSession() {
        val epoch = VaultSession.epoch()
        VaultSession.closeAll()
        assertThrows(IllegalStateException::class.java) { VaultSession.create(secret, null, epoch) }
    }

    @Test fun closedSessionCannotEncrypt() {
        val session = VaultSession.create(secret, null)
        VaultSession.closeAll()
        assertTrue(session.closed)
        assertThrows(IllegalStateException::class.java) { session.encode(emptyList()) }
    }
}
