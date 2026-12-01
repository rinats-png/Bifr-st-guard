package de.security.sentinelguard

import android.app.KeyguardManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.os.UserManager
import android.provider.Settings
import org.json.JSONArray
import java.text.DateFormat
import java.util.Date

class Guard(private val context: Context) {
    private val dpm = context.getSystemService(DevicePolicyManager::class.java)
    private val keyguard = context.getSystemService(KeyguardManager::class.java)
    val prefs = context.createDeviceProtectedStorageContext().getSharedPreferences("guard", Context.MODE_PRIVATE)
    val component = ComponentName(context, SentinelDeviceAdminReceiver::class.java)
    val admin get() = dpm.isAdminActive(component)
    val owner get() = dpm.isDeviceOwnerApp(context.packageName)
    val secure get() = keyguard.isDeviceSecure
    val locked get() = keyguard.isDeviceLocked
    val ownLimit get() = if (admin) runCatching { dpm.getMaximumFailedPasswordsForWipe(component) }.getOrNull() else 0
    val effectiveLimit get() = if (admin) runCatching { dpm.getMaximumFailedPasswordsForWipe(null) }.getOrNull() else null
    val failed get() = if (admin) runCatching { dpm.currentFailedPasswordAttempts }.getOrNull() else null
    val usbMode get() = UsbMode.valueOf(prefs.getString("usb", UsbMode.OFF.name) ?: UsbMode.OFF.name)
    val motionWanted get() = prefs.getBoolean("motion", false)
    val pinLock get() = prefs.getBoolean("pin", true)
    val snatch get() = prefs.getBoolean("snatch", true)
    val fall get() = prefs.getBoolean("fall", true)
    val usbStatus get() = prefs.getString("usbStatus", "Eigene USB-Regel aus.")!!
    val devicePatch get() = Build.VERSION.SECURITY_PATCH
    val adbEnabled get() = Settings.Global.getInt(context.contentResolver, Settings.Global.ADB_ENABLED, 0) != 0
    val profile get() = prefs.getString("profile", "Alltag")!!
    val thresholds get() = Thresholds(
        prefs.getFloat("peak", 28f), prefs.getFloat("jerk", 45f), prefs.getFloat("rotation", 6.5f),
        prefs.getFloat("low", 1.8f), prefs.getFloat("impact", 22f)
    )

    fun adminIntent() = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
        putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, component)
        putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "Erlaubt echte Sperren und eine separat scharfschaltbare Löschregel.")
    }

    fun setWipe(limit: Int) {
        check(admin) { "Geräteadministrator fehlt." }
        require(limit == 0 || limit in 5..10)
        if (limit != 0) {
            check(secure) { "Erst eine sichere Displaysperre einrichten." }
            check(failed == 0) { "Zuerst mit der richtigen Geräte-PIN entsperren. Der Fehlversuchszähler muss 0 sein." }
        }
        dpm.setMaximumFailedPasswordsForWipe(component, limit)
        check(ownLimit == limit) { "Android bestätigt die Löschregel nicht. Status prüfen." }
        log(if (limit == 0) "Eigene Löschregel ausgeschaltet" else "Echte Löschregel aktiv: $limit Fehlversuche")
    }

    fun setMotion(enabled: Boolean) {
        if (enabled) check(admin && secure) { "Geräteadministrator und sichere Displaysperre erforderlich." }
        check(prefs.edit().putBoolean("motion", enabled).commit())
        GuardService.sync(context)
        log(if (enabled) "Bewegungsschutz angefordert" else "Bewegungsschutz ausgeschaltet")
    }

    fun setDetection(name: String, enabled: Boolean) {
        require(name in setOf("snatch", "fall", "pin"))
        prefs.edit().putBoolean(name, enabled).apply()
        if (motionWanted) GuardService.sync(context)
    }

    fun setThresholds(t: Thresholds, label: String = "Individuell") {
        prefs.edit().putFloat("peak", t.peak).putFloat("jerk", t.jerk).putFloat("rotation", t.rotation)
            .putFloat("low", t.low).putFloat("impact", t.impact).putString("profile", label).apply()
        if (motionWanted) GuardService.sync(context)
    }

    fun usbUnsupported(): String? {
        if (Build.VERSION.SDK_INT < 31) return "Benötigt Android 12 oder neuer."
        if (!owner) return "Benötigt ein vollständig verwaltetes Gerät (Device Owner)."
        return runCatching {
            if (dpm.canUsbDataSignalingBeDisabled()) null else "USB-Datensperre auf diesem Gerät nicht unterstützt."
        }.getOrElse { "Hardware-Unterstützung konnte nicht geprüft werden." }
    }

    fun selectUsb(mode: UsbMode) {
        if (mode == UsbMode.OFF && usbMode == UsbMode.OFF && !prefs.contains("usbBaseline")) return
        usbUnsupported()?.let { error(it) }
        if (Build.VERSION.SDK_INT < 31) error("Android 12 erforderlich.")
        if (mode == UsbMode.OFF) {
            check(prefs.contains("usbBaseline")) { "USB-Ausgangswert fehlt." }
            val baseline = prefs.getBoolean("usbBaseline", true)
            dpm.setUsbDataSignalingEnabled(baseline)
            check(dpm.isUsbDataSignalingEnabled == baseline) { "USB-Ausgangswert wurde nicht bestätigt." }
            check(prefs.edit().remove("usbBaseline").putString("usb", mode.name)
                .putString("usbStatus", "Eigene USB-Regel aus. Ausgangswert wiederhergestellt.").commit())
        } else {
            check(secure) { "Erst eine sichere Displaysperre einrichten." }
            val baseline = if (prefs.contains("usbBaseline")) prefs.getBoolean("usbBaseline", true) else dpm.isUsbDataSignalingEnabled
            check(prefs.edit().putBoolean("usbBaseline", baseline).putString("usb", mode.name).commit())
            val applied = applyUsb()
            GuardService.sync(context)
            check(applied) { usbStatus }
        }
        GuardService.sync(context)
        log("USB-Modus: ${mode.title}")
    }

    fun applyUsb(forceBlock: Boolean = false): Boolean {
        val mode = usbMode
        if (mode == UsbMode.OFF) return true
        return runCatching {
            if (Build.VERSION.SDK_INT < 31) error("Android 12 erforderlich.")
            usbUnsupported()?.let { error(it) }
            check(prefs.contains("usbBaseline")) { "USB-Ausgangswert fehlt." }
            val power = context.getSystemService(PowerManager::class.java)
            val user = context.getSystemService(UserManager::class.java)
            val watcherReady = mode != UsbMode.LOCKED || GuardService.running
            val allowed = !forceBlock && secure && watcherReady && usbDataAllowed(
                mode, prefs.getBoolean("usbBaseline", true), power.isInteractive,
                locked || keyguard.isKeyguardLocked, user.isUserUnlocked
            )
            if (dpm.isUsbDataSignalingEnabled != allowed) dpm.setUsbDataSignalingEnabled(allowed)
            check(dpm.isUsbDataSignalingEnabled == allowed) { "Android bestätigt die USB-Regel nicht." }
            updateUsbStatus(if (allowed) "Eigene Richtlinie bestätigt: USB-Daten erlaubt." else "Eigene Richtlinie bestätigt: nur Laden.")
        }.onFailure { updateUsbStatus("USB-Regel unbestätigt: ${it.message ?: it.javaClass.simpleName}") }.isSuccess
    }

    private fun updateUsbStatus(status: String) {
        if (status == usbStatus) return
        prefs.edit().putString("usbStatus", status).apply()
        log(status)
    }

    fun lock(reason: String) {
        check(admin && secure) { "Geräteadministrator und sichere Displaysperre erforderlich." }
        VaultSession.closeAll()
        applyUsb(forceBlock = true)
        dpm.lockNow()
        log("Android-Sperre angefordert: $reason")
    }

    fun log(message: String) = synchronized(logLock) {
        val old = JSONArray(prefs.getString("events", "[]"))
        val next = JSONArray().put("${DateFormat.getDateTimeInstance().format(Date())} · $message")
        repeat(minOf(old.length(), 99)) { next.put(old.getString(it)) }
        prefs.edit().putString("events", next.toString()).apply()
    }

    fun events(): List<String> = synchronized(logLock) {
        val rows = JSONArray(prefs.getString("events", "[]"))
        List(rows.length()) { rows.getString(it) }
    }

    fun clearEvents() = synchronized(logLock) { prefs.edit().remove("events").apply() }

    companion object { private val logLock = Any() }
}
