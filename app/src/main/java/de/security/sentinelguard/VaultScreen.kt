package de.security.sentinelguard

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private sealed interface PendingDocument {
    val uri: Uri
    data class Import(override val uri: Uri) : PendingDocument
    data class Restore(override val uri: Uri) : PendingDocument
    data class ExportFile(override val uri: Uri, val index: Int) : PendingDocument
}

@Composable
internal fun VaultScreen(context: Context, generation: Int, heartbeat: Int) {
    val disk = remember { VaultDisk(File(context.noBackupFilesDir, "vault.bgv")) }
    val scope = rememberCoroutineScope()
    var session by remember { mutableStateOf<VaultSession?>(null) }
    var passphrase by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var hasVault by remember { mutableStateOf(disk.exists()) }
    var pending by remember { mutableStateOf<PendingDocument?>(null) }
    var exportIndex by remember { mutableIntStateOf(-1) }
    var note by remember { mutableStateOf<String?>(null) }
    var decoy by remember { mutableStateOf(false) }
    var plainDialog by remember { mutableIntStateOf(-1) }
    var activityVersion by remember { mutableIntStateOf(0) }
    val currentGeneration by rememberUpdatedState(generation)

    fun close() {
        session?.close()
        session = null
        passphrase = ""
        confirmation = ""
        activityVersion++
    }

    LaunchedEffect(generation) { close(); decoy = false }
    LaunchedEffect(heartbeat) { if (session?.closed == true) close() }
    LaunchedEffect(activityVersion, session) {
        if (session != null) { delay(120_000L); close(); note = "Tresor wegen Inaktivität geschlossen." }
    }
    DisposableEffect(Unit) { onDispose { VaultSession.closeAll() } }

    fun runOperation(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        note = null
        scope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                note = when (e) {
                    is javax.crypto.AEADBadTagException -> "Passphrase falsch oder Sicherung beschädigt."
                    else -> e.message ?: "Tresoraktion fehlgeschlagen."
                }
                hasVault = disk.exists()
            } finally { busy = false }
        }
    }

    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { pending = PendingDocument.Import(uri); note = "Entsperre den Tresor, um die Datei zu importieren." }
    }
    val restorePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { pending = PendingDocument.Restore(uri); note = "Gib die Passphrase dieser Sicherung ein." }
    }
    val encryptedExport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) runOperation {
            withContext(Dispatchers.IO) { writeDocument(context, uri, disk.read()) }
            note = "Verschlüsselte Sicherung geschrieben."
        }
    }
    val plaintextExport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null && exportIndex >= 0) {
            pending = PendingDocument.ExportFile(uri, exportIndex)
            note = "Entsperre den Tresor erneut, um die unverschlüsselte Kopie zu schreiben."
        }
        exportIndex = -1
    }

    Title("Dateitresor")
    Text("Dateien liegen verschlüsselt im Tresor. Eine importierte Originaldatei bleibt am bisherigen Ort.")
    note?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
    val open = session?.takeUnless { it.closed }
    if (open == null) {
        val restore = pending is PendingDocument.Restore
        val create = !hasVault && !restore
        Text(if (create) "Wähle eine eigene lange Passphrase und verwahre sie getrennt vom Handy." else "Passphrase eingeben.")
        PasswordField(passphrase, { passphrase = it }, "Passphrase")
        if (create) PasswordField(confirmation, { confirmation = it }, "Passphrase wiederholen")
        Button(enabled = !busy && passphrase.length >= 12 && (!create || passphrase == confirmation), onClick = {
            val secret = passphrase.toCharArray()
            val document = pending
            val start = currentGeneration
            val epoch = VaultSession.epoch()
            passphrase = ""
            confirmation = ""
            runOperation {
                var candidateForCleanup: VaultSession? = null
                try {
                    val opened = withContext(Dispatchers.IO) {
                        val archive = when (document) {
                            is PendingDocument.Restore -> {
                                check(!disk.exists()) { "Wiederherstellung nur in einen leeren Tresor möglich." }
                                readDocument(context, document.uri, VaultCodec.maxArchive)
                            }
                            else -> if (disk.exists()) disk.read() else null
                        }
                        val candidate = VaultSession.create(secret, archive, epoch)
                        candidateForCleanup = candidate
                        when (document) {
                            is PendingDocument.Restore -> candidate.initialize(disk, checkNotNull(archive))
                            is PendingDocument.Import -> {
                                val bytes = readDocument(context, document.uri, VaultCodec.maxDocument)
                                try {
                                    candidate.add(VaultEntry(documentName(context, document.uri), bytes), disk)
                                } catch (e: Exception) { bytes.fill(0); throw e }
                            }
                            is PendingDocument.ExportFile -> writeEntry(context, document.uri, candidate, document.index)
                            null -> if (archive == null) candidate.initialize(disk)
                        }
                        candidate
                    }
                    hasVault = disk.exists()
                    pending = null
                    if (start == currentGeneration && !opened.closed) {
                        session = opened
                        candidateForCleanup = null
                    }
                    if (document is PendingDocument.Restore) note = "Verschlüsselte Sicherung überprüft und wiederhergestellt."
                    if (document is PendingDocument.ExportFile) note = "Unverschlüsselte Kopie geschrieben."
                } finally {
                    candidateForCleanup?.close()
                    secret.fill('\u0000')
                }
            }
        }) { Text(if (busy) "Bitte warten …" else if (create) "Tresor anlegen" else "Tresor entsperren") }
        if (pending != null) TextButton(enabled = !busy, onClick = { pending = null; note = null }) { Text("Dateiaktion abbrechen") }
        if (!hasVault && pending == null) OutlinedButton(enabled = !busy, onClick = {
            restorePicker.launch(arrayOf("application/octet-stream", "application/*"))
        }) { Text("Sicherung wiederherstellen") }
    } else {
        Text("${open.entries.size} Dateien")
        open.entries.forEachIndexed { index, entry ->
            HorizontalDivider()
            Text(entry.name)
            Text("${entry.data.size} Byte")
            TextButton(enabled = !busy, onClick = { plainDialog = index; activityVersion++ }) { Text("Dateikopie speichern …") }
        }
        OutlinedButton(enabled = !busy, onClick = { close(); importPicker.launch(arrayOf("*/*")) }) { Text("Datei importieren") }
        Button(onClick = { close() }) { Text("Tresor schließen") }
    }

    if (hasVault) OutlinedButton(enabled = !busy, onClick = {
        close()
        encryptedExport.launch("Bifroest-Guard-Sicherung.bgv")
    }) { Text("Verschlüsselte Sicherung exportieren") }

    TextButton(enabled = !busy, onClick = { close(); decoy = !decoy }) { Text(if (decoy) "Beispieltresor schließen" else "Beispieltresor ansehen") }
    if (decoy) {
        Text("Reise-Checkliste")
        Text("Ladekabel einpacken. Fahrkarte vor Abfahrt prüfen.")
        Text("Öffentliche Beispieldaten zur Vorschau. Sie sind von deinem Dateitresor getrennt.")
    }

    if (plainDialog >= 0 && open != null) AlertDialog(
        onDismissRequest = { plainDialog = -1 },
        title = { Text("Unverschlüsselte Kopie speichern?") },
        text = { Text("Andere Apps können je nach Speicherort auf diese Kopie zugreifen.") },
        dismissButton = { TextButton(onClick = { plainDialog = -1 }) { Text("Abbrechen") } },
        confirmButton = { TextButton(onClick = {
            exportIndex = plainDialog
            val name = open.entries[plainDialog].name
            plainDialog = -1
            close()
            plaintextExport.launch(name)
        }) { Text("Speicherort wählen") } }
    )
}

@Composable
private fun PasswordField(value: String, onChange: (String) -> Unit, label: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedTextField(value, { onChange(it.take(256)) }, modifier = Modifier.fillMaxWidth(),
            label = { Text(label) }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            visualTransformation = PasswordVisualTransformation())
    }
}

private fun readDocument(context: Context, uri: Uri, limit: Int): ByteArray =
    context.contentResolver.openInputStream(uri)?.use { VaultCodec.readBounded(it, limit) } ?: error("Datei konnte nicht geöffnet werden.")

private fun writeDocument(context: Context, uri: Uri, bytes: ByteArray) {
    context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) } ?: error("Datei konnte nicht geschrieben werden.")
}

private fun documentName(context: Context, uri: Uri): String {
    val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { if (it.moveToFirst()) it.getString(0) else null }
    return name.orEmpty().filterNot { it.isISOControl() || it == '/' || it == '\\' }.take(180).ifBlank { "Datei" }
}

private fun writeEntry(context: Context, uri: Uri, session: VaultSession, index: Int) {
    val stream = context.contentResolver.openOutputStream(uri, "wt") ?: error("Datei konnte nicht geschrieben werden.")
    stream.use {
        val bytes = session.readEntry(index)
        try {
            var offset = 0
            while (offset < bytes.size) {
                session.assertOpen()
                val count = minOf(8192, bytes.size - offset)
                stream.write(bytes, offset, count)
                offset += count
            }
        } finally { bytes.fill(0) }
    }
}
