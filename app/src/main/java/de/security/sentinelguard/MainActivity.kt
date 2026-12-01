package de.security.sentinelguard

import android.Manifest
import android.app.KeyguardManager
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.lifecycle.Lifecycle
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

private val Console = darkColorScheme(
    primary = Color(0xFFEAC170), onPrimary = Color(0xFF2C2414),
    background = Color(0xFF202328), surface = Color(0xFF292D32),
    onSurface = Color(0xFFF0F1F2), onSurfaceVariant = Color(0xFFB1B6BE),
    error = Color(0xFFF19B90)
)

class MainActivity : ComponentActivity() {
    private lateinit var guard: Guard
    private var authorized by mutableStateOf(false)
    private var authDeadline = 0L
    private var credentialPending = false
    private var biometricSignal: CancellationSignal? = null
    private var revision by mutableIntStateOf(0)
    private var message by mutableStateOf<String?>(null)
    private var vaultGeneration by mutableIntStateOf(0)

    private val credential = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val knownRequest = credentialPending
        credentialPending = false
        if (knownRequest && result.resultCode == RESULT_OK) authorizeRules() else authorized = false
        if (!authorized) message = "Bestätigung abgebrochen."
    }
    private val admin = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { revision++ }
    private val notifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { revision++ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        guard = Guard(this)
        setContent { MaterialTheme(colorScheme = Console) { App() } }
    }

    override fun onResume() {
        super.onResume()
        guard.applyUsb()
        if (!GuardService.running) GuardService.sync(this)
        revision++
    }

    override fun onStop() {
        biometricSignal?.cancel()
        biometricSignal = null
        if (!credentialPending) authorized = false
        VaultSession.closeAll()
        vaultGeneration++
        super.onStop()
    }

    @Suppress("DEPRECATION")
    private fun authenticate() {
        if (Build.VERSION.SDK_INT >= 30) {
            val strong = BiometricManager.Authenticators.BIOMETRIC_STRONG
            if (getSystemService(BiometricManager::class.java).canAuthenticate(strong) == BiometricManager.BIOMETRIC_SUCCESS) {
                val signal = CancellationSignal()
                biometricSignal = signal
                BiometricPrompt.Builder(this)
                    .setTitle("Schutzregeln freigeben")
                    .setAllowedAuthenticators(strong)
                    .setNegativeButton("Abbrechen", mainExecutor) { _, _ -> signal.cancel() }
                    .build().authenticate(signal, mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                            if (biometricSignal === signal) authorizeRules()
                            biometricSignal = null
                        }
                        override fun onAuthenticationError(code: Int, text: CharSequence) {
                            if (biometricSignal === signal) biometricSignal = null
                        }
                    })
                return
            }
        }
        val keyguard = getSystemService(KeyguardManager::class.java)
        val intent = keyguard.createConfirmDeviceCredentialIntent("Schutzregeln freigeben", "Bestätige die Android-Gerätesperre.")
        if (intent == null) message = "Richte zunächst eine sichere Displaysperre in Android ein."
        else {
            credentialPending = true
            credential.launch(intent)
        }
    }

    private fun authorizeRules() {
        authDeadline = SystemClock.elapsedRealtime() + 60_000
        authorized = true
    }

    private fun changeRule(block: () -> Unit) {
        act {
            check(authorized && SystemClock.elapsedRealtime() < authDeadline &&
                lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && guard.secure && !guard.locked) {
                "Authentifizierung abgelaufen. Regeln erneut freigeben."
            }
            block()
        }
    }

    private fun act(block: () -> Unit) {
        try { block() }
        catch (e: Exception) { message = e.message ?: "Android konnte die Aktion nicht bestätigen." }
        finally { revision++ }
    }

    @Composable private fun App() {
        var tab by remember { mutableIntStateOf(0) }
        var heartbeat by remember { mutableIntStateOf(0) }
        LaunchedEffect(Unit) { while (true) { delay(1000); heartbeat++ } }
        LaunchedEffect(authorized) {
            if (authorized) { delay(60_000); authorized = false }
        }
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.safeDrawingPadding()) {
                Text("Bifröst Guard", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(20.dp))
                ScrollableTabRow(selectedTabIndex = tab, edgePadding = 12.dp) {
                    listOf("Schutz", "Regeln", "Tresor", "Labor", "Ereignisse").forEachIndexed { index, label ->
                        Tab(selected = tab == index, onClick = {
                            if (tab == 2 && index != 2) { VaultSession.closeAll(); vaultGeneration++ }
                            if (tab == 1 && index != 1) {
                                authorized = false
                                credentialPending = false
                                biometricSignal?.cancel()
                                biometricSignal = null
                            }
                            tab = index
                        }, text = { Text(label) })
                    }
                }
                key(tab) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        when (tab) {
                            0 -> Status(heartbeat + revision)
                            1 -> Rules(revision)
                            2 -> Vault(vaultGeneration, heartbeat)
                            3 -> Lab(revision)
                            4 -> Journal(heartbeat + revision)
                        }
                    }
                }
            }
        }
        message?.let {
            AlertDialog(onDismissRequest = { message = null }, title = { Text("Bifröst Guard") },
                text = { Text(it) }, confirmButton = { TextButton(onClick = { message = null }) { Text("Schließen") } })
        }
    }

    @Composable private fun Status(refresh: Int) {
        val events = remember(refresh) { guard.events() }
        val state = remember(refresh) {
            listOf(
                "Displaysperre" to if (guard.secure) "Eingerichtet" else "Einrichtung erforderlich",
                "Geräteadministrator" to if (guard.admin) "Aktiv" else "Inaktiv",
                "Geräteverwaltung" to if (guard.owner) "Device Owner" else "Privates Gerät",
                "Schutzdienst" to if (GuardService.running) "Läuft" else "Läuft nicht",
                "Bewegungsschutz" to if (guard.motionWanted) GuardService.motionStatus else "Aus",
                "USB-Modus" to guard.usbMode.title,
                "USB-Richtlinie" to guard.usbStatus,
                "Eigene Löschregel" to limitText(guard.ownLimit),
                "Wirksame Android-Löschgrenze" to limitText(guard.effectiveLimit)
            )
        }
        Title("Geräteschutz")
        if (!guard.secure || !guard.admin) {
            Text("Richte zuerst die Android-Displaysperre und den Geräteadministrator ein.")
            OutlinedButton(onClick = { startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) }) { Text("Android-Sicherheit öffnen") }
            if (!guard.admin) OutlinedButton(onClick = { admin.launch(guard.adminIntent()) }) { Text("Geräteadministrator aktivieren") }
        }
        state.forEach { (label, value) -> StatusRow(label, value) }
        if (guard.usbMode == UsbMode.LOCKED && !GuardService.running) Text("USB-Umschaltung unbestätigt: Dienst läuft nicht.", color = MaterialTheme.colorScheme.error)
        Button(onClick = { act { guard.lock("Sofortsperre") } }, enabled = guard.admin && guard.secure) { Text("Gerät jetzt sperren") }
        GuardService.acceleration?.let { reading ->
            Text("Beschleunigung: %.2f m/s²".format(reading))
            GuardService.rotation?.let { Text("Rotation: %.2f rad/s".format(it)) }
        }
        Text("Die Sofortsperre lässt sich auch als Kachel zu den Android-Schnelleinstellungen hinzufügen.")
        events.firstOrNull()?.let { Text("Letztes Ereignis\n$it") }
    }

    @Composable private fun Rules(refresh: Int) {
        remember(refresh) { guard.profile }
        Title("Schutzregeln")
        if (!authorized) {
            Text("Bestätige deine Identität. Auf unterstützten Geräten mit starker Biometrie verwendet Bifröst Guard die biometrische Anmeldung. Sonst gilt die Gerätesperre.")
            Button(onClick = ::authenticate) { Text("Regeln freigeben") }
            return
        }
        var profileMenu by remember { mutableStateOf(false) }
        var usbMenu by remember { mutableStateOf(false) }
        var wipeDialog by remember { mutableStateOf(false) }
        var disableWipe by remember { mutableStateOf(false) }
        Toggle("Bewegungsschutz", guard.motionWanted) { enabled ->
            changeRule {
                guard.setMotion(enabled)
                if (enabled && Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }
        Toggle("Entreißschutz", guard.snatch) { changeRule { guard.setDetection("snatch", it) } }
        Toggle("Sturzerkennung", guard.fall) { changeRule { guard.setDetection("fall", it) } }
        Toggle("Sperre ab 3 PIN-Fehlversuchen", guard.pinLock) { changeRule { guard.setDetection("pin", it) } }

        Box {
            OutlinedButton(onClick = { profileMenu = true }) { Text("Profil: ${guard.profile}") }
            DropdownMenu(expanded = profileMenu, onDismissRequest = { profileMenu = false }) {
                listOf("Alltag" to Thresholds(), "Unterwegs" to Thresholds(25f, 42f, 5.5f),
                    "Zurückhaltend" to Thresholds(34f, 65f, 8f, impact = 27f)).forEach { (n, t) ->
                    DropdownMenuItem(text = { Text(n) }, onClick = {
                        profileMenu = false
                        changeRule { guard.setThresholds(t, n) }
                    })
                }
            }
        }
        ThresholdEditor(refresh)

        HorizontalDivider()
        Title("USB-Daten")
        Text(guard.usbUnsupported() ?: "Bei Sperre Umschaltverzögerung möglich. Dauerhaft nur laden blockiert auch USB-ADB.")
        Box {
            OutlinedButton(onClick = { usbMenu = true }, enabled = guard.usbUnsupported() == null) { Text(guard.usbMode.title) }
            DropdownMenu(expanded = usbMenu, onDismissRequest = { usbMenu = false }) {
                UsbMode.entries.forEach { mode ->
                    DropdownMenuItem(text = { Text(mode.title) }, onClick = {
                        usbMenu = false
                        changeRule { guard.selectUsb(mode) }
                    })
                }
            }
        }
        Text(guard.usbStatus)
        HorizontalDivider()
        Title("Echte Löschregel")
        Text("Android kann das ganze Gerät oder Profil unwiderruflich löschen. Die Regel bleibt bei gestopptem Schutzdienst wirksam.")
        Text("Eigene Grenze: ${limitText(guard.ownLimit)}. Android-Grenze: ${limitText(guard.effectiveLimit)}.")
        OutlinedButton(onClick = { wipeDialog = true }, enabled = guard.admin) { Text("Löschregel scharfschalten …") }
        OutlinedButton(onClick = { disableWipe = true }, enabled = guard.admin) { Text("Eigene Löschregel ausschalten …") }
        if (disableWipe) AlertDialog(onDismissRequest = { disableWipe = false }, title = { Text("Löschregel ausschalten?") },
            text = { Text("Andere Administratorregeln bleiben wirksam.") },
            dismissButton = { TextButton(onClick = { disableWipe = false }) { Text("Abbrechen") } },
            confirmButton = { TextButton(onClick = { disableWipe = false; if (authorized) changeRule { guard.setWipe(0) } }) { Text("Ausschalten") } })
        if (wipeDialog) WipeDialog(onDismiss = { wipeDialog = false }, confirm = { limit ->
            wipeDialog = false
            if (authorized) changeRule { guard.setWipe(limit) }
        })
    }

    @Composable private fun ThresholdEditor(refresh: Int) {
        var expanded by remember { mutableStateOf(false) }
        TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Kalibrierung schließen" else "Schwellen kalibrieren") }
        if (!expanded) return
        val initial = remember(refresh) { guard.thresholds }
        val names = listOf("Beschleunigung (m/s²)", "Ruck (m/s³)", "Rotation (rad/s)", "Freifall (m/s²)", "Aufprall (m/s²)")
        val ranges = listOf(15f..50f, 20f..200f, 2f..20f, 0.1f..4f, 12f..50f)
        val inputs = remember(initial) { mutableStateListOf(initial.peak.toString(), initial.jerk.toString(),
            initial.rotation.toString(), initial.low.toString(), initial.impact.toString()) }
        names.forEachIndexed { index, label ->
            OutlinedTextField(inputs[index], { inputs[index] = it.take(12) }, label = { Text(label) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
        }
        val parsed = inputs.map { it.replace(',', '.').toFloatOrNull() }
        val valid = parsed.indices.all { i -> parsed[i]?.let { it in ranges[i] } == true }
        OutlinedButton(enabled = valid, onClick = {
            if (authorized) changeRule { guard.setThresholds(Thresholds(parsed[0]!!, parsed[1]!!, parsed[2]!!, parsed[3]!!, parsed[4]!!)) }
        }) { Text("Schwellen speichern") }
    }

    @Composable private fun WipeDialog(onDismiss: () -> Unit, confirm: (Int) -> Unit) {
        var phrase by remember { mutableStateOf("") }
        var limit by remember { mutableIntStateOf(5) }
        AlertDialog(onDismissRequest = onDismiss, title = { Text("Werksreset scharfschalten") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Nur auf einem entbehrlichen Testgerät verwenden. Android setzt diese Regel auch ohne laufende App durch.")
                    Text("Fehlversuche: $limit")
                    Slider(limit.toFloat(), { limit = it.toInt() }, valueRange = 5f..10f, steps = 4)
                    OutlinedTextField(phrase, { phrase = it }, label = { Text("GERÄT LÖSCHEN eingeben") }, singleLine = true)
                }
            }, dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
            confirmButton = { TextButton(enabled = phrase == "GERÄT LÖSCHEN", onClick = { confirm(limit) }) { Text("Scharfschalten") } })
    }

    @Composable private fun Lab(refresh: Int) {
        val t = remember(refresh) { guard.thresholds }
        Title("Schutzlabor")
        Text("Simulationen verwenden Testwerte. Die Gerätesperre wird dabei nicht ausgelöst.")
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                val m = Motion(t, guard.snatch, guard.fall)
                m.sample(9.8f, 1000)
                message = if (m.sample(31.4f, 1060, 7.2f, 1060) == Incident.SNATCH) "Entreißen erkannt." else "Keine Erkennung mit diesen Regeln."
            }) { Text("Entreißen testen") }
            OutlinedButton(onClick = {
                val m = Motion(t, guard.snatch, guard.fall)
                m.sample(0.5f, 1000)
                m.sample(0.4f, 1100)
                message = if (m.sample(26.8f, 1200) == Incident.FALL) "Sturz erkannt." else "Keine Erkennung mit diesen Regeln."
            }) { Text("Sturz testen") }
        }
        var locked by remember { mutableStateOf(false) }
        var mode by remember { mutableStateOf(UsbMode.LOCKED) }
        Text("USB-Simulation: ${mode.title}")
        OutlinedButton(onClick = { mode = UsbMode.entries[(mode.ordinal + 1) % UsbMode.entries.size] }) { Text("Modus wechseln") }
        OutlinedButton(onClick = { locked = !locked }) { Text(if (locked) "Testgerät entsperren" else "Testgerät sperren") }
        Text(if (usbDataAllowed(mode, true, !locked, locked, true)) "Laden und Daten erlaubt" else "Laden erlaubt, Daten blockiert")
        var attempts by remember { mutableIntStateOf(0) }
        OutlinedButton(onClick = { attempts++ }) { Text("Falsche Test-PIN eingeben") }
        Text("Test-Fehlversuche: $attempts. " + if (guard.pinLock && attempts >= 3) "Sperre würde angefordert." else "Keine Sperre angefordert.")
        TextButton(onClick = { attempts = 0 }) { Text("Testzähler zurücksetzen") }
        HorizontalDivider()
        Title("Einrichtung prüfen")
        StatusRow("Android-Sicherheitsupdate", guard.devicePatch)
        StatusRow("USB-Debugging laut Systemeinstellung", if (guard.adbEnabled) "Ein" else "Aus")
        Text("Drahtloses Debugging und Android-Diebstahlschutz in den Systemeinstellungen prüfen.")
        OutlinedButton(onClick = { startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) }) { Text("Sicherheitseinstellungen") }
        Title("Notfallplan")
        listOf("Android-Geräteortung und Fernsperre einrichten", "SIM-Sperrweg und Wiederherstellungscodes griffbereit halten",
            "Verschlüsselte Tresorsicherung auf einem zweiten Gerät öffnen").forEachIndexed { i, label ->
            var checked by remember { mutableStateOf(guard.prefs.getBoolean("recovery$i", false)) }
            Toggle(label, checked) { checked = it; guard.prefs.edit().putBoolean("recovery$i", it).apply() }
        }
    }

    @Composable private fun Journal(refresh: Int) {
        val events = remember(refresh) { guard.events() }
        var clear by remember { mutableStateOf(false) }
        Title("Ereignisse")
        if (events.isEmpty()) Text("Noch keine Schutzereignisse.")
        else OutlinedButton(onClick = { clear = true }) { Text("Protokoll leeren …") }
        events.forEach { Text(it); HorizontalDivider() }
        if (clear) AlertDialog(onDismissRequest = { clear = false }, title = { Text("Lokales Protokoll leeren?") },
            dismissButton = { TextButton(onClick = { clear = false }) { Text("Abbrechen") } },
            confirmButton = { TextButton(onClick = { guard.clearEvents(); revision++; clear = false }) { Text("Leeren") } })
    }

    @Composable private fun Vault(generation: Int, heartbeat: Int) {
        VaultScreen(this, generation, heartbeat)
    }

    private fun limitText(value: Int?) = when (value) {
        null -> "Nicht lesbar"
        0 -> "Aus"
        else -> "$value Fehlversuche"
    }
}

@Composable internal fun Title(text: String) {
    Text(text, style = MaterialTheme.typography.titleLarge)
}

@Composable private fun StatusRow(label: String, value: String) {
    Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
    Text(value)
    HorizontalDivider()
}

@Composable private fun Toggle(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f).padding(top = 12.dp))
        Switch(checked, change)
    }
}
