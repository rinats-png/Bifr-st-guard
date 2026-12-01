# Prüfbericht für 0.2.0

Datum: 1. Dezember 2026. Getestet wurde der neue native Android-Quellstand mit JDK 17, Gradle 8.11.1 und Android SDK 35.

| Abnahme | Ergebnis |
|---|---|
| Android-Build | :app:assembleDebug erfolgreich |
| JVM-Tests | 14 bestanden, 0 fehlgeschlagen, 0 übersprungen |
| Android-Lint | 0 Fehler, 14 Hinweise zu neueren Bibliotheken und Kotlin-Erweiterungen |
| APK | Signatur mit apksigner bestätigt. Paket de.security.sentinelguard, Version 0.2.0, minSdk 26, targetSdk 35, ohne Internetberechtigung |
| App-Start und Compose | Vier Instrumentierungstests auf dem Android-15-Emulator bestanden. Der separate Maestro-Flow wurde nicht ausgeführt |
| Geräteadministrator, PIN, USB und Werksreset | Am physischen Gerät offen. Keine echte Löschregel aktiviert |
| Tresor | Kryptografischer Rundlauf in der JVM sowie Speichern und Wiederherstellen eines Archivs im Emulator geprüft. Dateiauswahl und Wiederherstellung auf zwei physischen Geräten offen |

## Defensive Quellcodeprüfung

Eine unabhängige Prüfung mit frischem Kontext untersuchte App-Komponenten, Rechte, Schutzdienst, USB, Authentifizierung und Tresor. Dies war ein EGM-orientiertes Review mit defensiver Befundverfolgung nach Cloudflare, kein vollständiger Lauf beider Plugins. Die Abnahmekriterien folgen dem Ansatz von Unlazy. Der automatische Build und die JVM-Tests liefen nach den Korrekturen erneut.

- Bedingte USB-Freigabe setzt sichere Displaysperre, fehlenden sichtbaren Sperrbildschirm und laufenden Dienst voraus. Ein reguläres Dienstende blockiert vorsorglich. Bei abruptem Prozessende kann die zuletzt gesetzte Systemrichtlinie bis zum Neustart des Dienstes weitergelten. Den Nur-Laden-Modus und Wechsel bei laufender Verbindung am Gerät prüfen.
- Änderung von Schutzregeln prüft Android-Sperrzustand, Vordergrund und eine monotone Zeitgrenze. Ausstehende Authentifizierung wird beim Verlassen der Seite verworfen. Für Scharfschaltung ist zusätzlich ein Bestätigungstext erforderlich.
- Tresorsperre verwirft veraltete Entsperrversuche. Archivzugriffe sind synchronisiert, prüfen den erwarteten Stand und bestätigen das gespeicherte Chiffrat. Eine laufende lokale Schreiboperation kann die Verarbeitung einer gleichzeitigen Sperraktion verzögern. Das Verhalten unter langsamer Speicherung ist offen.
- Klartextexport prüft den Sitzungszustand während des Schreibens. Ein blockierender Dateianbieter kann einen bereits begonnenen Schreibzugriff verzögern und schon empfangene Bytes behalten. Der Export erfordert eine ausdrückliche Bestätigung.
- Beim Entfernen der Geräteverwaltung wird ein zuvor gespeicherter USB-Ausgangswert aufbewahrt. Wiederherstellung vor Entfernen der Verwaltung und tatsächlichen Zustand am Gerät prüfen.

Für einen produktiven Einsatz sind Gerätetests, eine weitergehende Prüfung des Tresors und ein eigener Release-Signaturschlüssel offen.

## Emulatorlauf nach Einrichtung der CI

Getesteter Commit: `d59c2ed464d7f666f251e34eb9804cc2aac77174`. Android 15 (API 35), x86_64. Gradle meldet einen erfolgreichen Lauf von `:app:connectedDebugAndroidTest` für vier Tests:

- App startet. Schutzstatus, geschützte Regeln und Ereignisse sind erreichbar.
- Entreiß-, Sturz-, USB- und PIN-Simulationen reagieren wie erwartet.
- Die Beispieldateien sind von der Oberfläche des gesperrten Tresors getrennt.
- Android speichert und liest das verschlüsselte Archiv. Eine alte Revision überschreibt keine neuere Datei.

Die beiden vorherigen CI-Läufe scheiterten bei der SDK-Einrichtung bzw. am Pfad des virtuellen Geräts. Der korrigierte Lauf führt die Tests aus und stellt Berichte und APK bereit. [GitHub-Actions-Lauf](https://github.com/rinats-png/Bifr-st-guard/actions/runs/46729439171)
