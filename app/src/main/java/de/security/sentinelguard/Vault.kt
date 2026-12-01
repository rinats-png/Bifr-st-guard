package de.security.sentinelguard

import android.util.AtomicFile
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.InputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class VaultEntry(val name: String, val data: ByteArray)

object VaultCodec {
    const val maxDocument = 8 * 1024 * 1024
    const val maxArchive = 20 * 1024 * 1024
    private const val maxEntries = 64
    private const val maxPlaintext = 16 * 1024 * 1024
    private val magic = byteArrayOf(66, 71, 86, 1)
    private val random = SecureRandom()

    fun derive(passphrase: CharArray, salt: ByteArray): ByteArray {
        require(salt.size == 16)
        val spec = PBEKeySpec(passphrase, salt, 600_000, 256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
        finally { spec.clearPassword() }
    }

    fun newSalt(): ByteArray = ByteArray(16).also(random::nextBytes)

    fun salt(archive: ByteArray): ByteArray {
        require(archive.size in 52..maxArchive && archive.copyOfRange(0, 4).contentEquals(magic)) {
            "Unbekanntes oder beschädigtes Tresorformat."
        }
        return archive.copyOfRange(4, 20)
    }

    fun seal(entries: List<VaultEntry>, key: ByteArray, salt: ByteArray): ByteArray {
        require(entries.size <= maxEntries && entries.sumOf { it.data.size.toLong() } <= maxPlaintext) { "Tresor ist voll." }
        val payload = ByteArrayOutputStream()
        val out = DataOutputStream(payload)
        out.writeInt(entries.size)
        entries.forEach {
            require(it.name.isNotBlank() && it.name.length <= 180 && it.data.size <= maxDocument)
            out.writeUTF(it.name)
            out.writeInt(it.data.size)
            out.write(it.data)
        }
        val plain = payload.toByteArray()
        val nonce = ByteArray(12).also(random::nextBytes)
        val header = magic + salt + nonce
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            cipher.updateAAD(header)
            header + cipher.doFinal(plain)
        } finally { plain.fill(0) }
    }

    fun open(archive: ByteArray, key: ByteArray): List<VaultEntry> {
        salt(archive)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, archive.copyOfRange(20, 32)))
        cipher.updateAAD(archive, 0, 32)
        val plain = cipher.doFinal(archive, 32, archive.size - 32)
        val entries = mutableListOf<VaultEntry>()
        try {
            val input = DataInputStream(ByteArrayInputStream(plain))
            val count = input.readInt()
            require(count in 0..maxEntries)
            var remaining = maxPlaintext
            repeat(count) {
                val name = input.readUTF()
                val size = input.readInt()
                require(name.isNotBlank() && name.length <= 180 && size in 0..minOf(maxDocument, remaining, input.available()))
                remaining -= size
                entries.add(VaultEntry(name, ByteArray(size).also(input::readFully)))
            }
            require(input.available() == 0)
            return entries
        } catch (e: Exception) {
            entries.forEach { it.data.fill(0) }
            throw e
        } finally { plain.fill(0) }
    }

    fun readBounded(input: InputStream, limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        try {
            while (true) {
                val n = input.read(buffer)
                if (n < 0) return out.toByteArray()
                require(n <= limit - out.size()) { "Datei überschreitet das Größenlimit." }
                out.write(buffer, 0, n)
            }
        } finally { buffer.fill(0) }
    }
}

class VaultSession private constructor(private val salt: ByteArray, private val key: ByteArray, initialEntries: List<VaultEntry>, private var lastArchive: ByteArray?) {
    @Volatile var entries = initialEntries
        private set
    @Volatile var closed = false
        private set

    fun encode(candidate: List<VaultEntry> = entries) = synchronized(sessions) {
        check(!closed) { "Tresor ist gesperrt." }
        VaultCodec.seal(candidate, key, salt)
    }

    fun add(entry: VaultEntry, disk: VaultDisk) = synchronized(sessions) {
        check(!closed) { "Tresor ist gesperrt." }
        val updated = entries + entry
        val encoded = encode(updated)
        disk.write(encoded, lastArchive)
        lastArchive = encoded
        entries = updated
    }

    fun assertOpen() = synchronized(sessions) {
        check(!closed) { "Tresor ist gesperrt." }
    }

    fun initialize(disk: VaultDisk, verifiedArchive: ByteArray? = null) = synchronized(sessions) {
        assertOpen()
        check(!disk.exists()) { "Ein Tresor ist bereits vorhanden." }
        val encoded = verifiedArchive ?: encode()
        disk.write(encoded, null)
        lastArchive = encoded
    }

    fun readEntry(index: Int): ByteArray = synchronized(sessions) {
        check(!closed) { "Tresor ist gesperrt." }
        entries.getOrNull(index)?.data?.copyOf() ?: error("Dateieintrag fehlt.")
    }

    fun close() = synchronized(sessions) {
        if (!closed) {
            closed = true
            key.fill(0)
            entries.forEach { it.data.fill(0) }
            entries = emptyList()
            sessions.remove(this)
        }
    }

    companion object {
        private val sessions = mutableSetOf<VaultSession>()
        private var lockEpoch = 0L

        fun epoch() = synchronized(sessions) { lockEpoch }

        fun create(passphrase: CharArray, archive: ByteArray?, expectedEpoch: Long = epoch()): VaultSession {
            require(passphrase.size in 12..256) { "Passphrase: 12 bis 256 Zeichen." }
            val salt = archive?.let(VaultCodec::salt) ?: VaultCodec.newSalt()
            val key = VaultCodec.derive(passphrase, salt)
            val entries = try { archive?.let { VaultCodec.open(it, key) } ?: emptyList() }
            catch (e: Exception) { key.fill(0); throw e }
            val session = VaultSession(salt, key, entries, archive)
            synchronized(sessions) {
                if (expectedEpoch != lockEpoch) {
                    session.close()
                    error("Tresor wurde während der Entsperrung geschlossen.")
                }
                sessions.add(session)
            }
            return session
        }

        fun closeAll() = synchronized(sessions) {
            lockEpoch++
            sessions.toList().forEach { it.close() }
        }
    }
}

class VaultDisk(file: File) {
    private val atomic = AtomicFile(file)
    fun exists(): Boolean = synchronized(diskLock) { atomic.baseFile.exists() || File(atomic.baseFile.path + ".bak").exists() }
    fun read(): ByteArray = synchronized(diskLock) {
        atomic.openRead().use { VaultCodec.readBounded(it, VaultCodec.maxArchive) }
    }
    fun write(data: ByteArray, expected: ByteArray?) = synchronized(diskLock) {
        if (expected == null) check(!exists()) { "Ein Tresor ist bereits vorhanden." }
        else check(exists() && read().contentEquals(expected)) { "Tresor wurde geändert. Bitte erneut entsperren." }
        val stream = atomic.startWrite()
        try {
            stream.write(data)
            stream.fd.sync()
            atomic.finishWrite(stream)
        } catch (e: Exception) {
            atomic.failWrite(stream)
            throw e
        }
        check(read().contentEquals(data)) { "Tresor konnte nicht dauerhaft gespeichert werden." }
    }

    companion object { private val diskLock = Any() }
}
