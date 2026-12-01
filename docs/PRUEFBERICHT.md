# Prüfbericht für 0.2.0

Datum: 1. Dezember 2026. Getestet wurde der neue native Android-Quellstand mit JDK 17, Gradle 8.11.1 und Android SDK 35.

| Abnahme | Ergebnis |
|---|---|
| Android-Build | :app:assembleDebug erfolgreich |
| JVM-Tests | 14 bestanden, 0 fehlgeschlagen, 0 übersprungen |
| Android-Lint | 0 Fehler, 12 Hinweise zu neueren Bibliotheken und Kotlin-Erweiterungen |
| APK | Signatur mit apksigner bestätigt. Paket de.security.sentinelguard, Version 0.2.0, minSdk 26, targetSdk 35, ohne Internetberechtigung |
| App-Start und Maestro | Flow vorhanden. Kein laufendes Android-Testgerät oder Emulator verfügbar |
| Geräteadministrator, PIN, USB und Werksreset | Am physischen Gerät offen. Keine echte Löschregel aktiviert |
| Tresor | Kryptografischer Export-/Import-Rundlauf in JVM geprüft. Dateiauswahl, Verhalten bei Abbruch und Wiederherstellung auf einem zweiten Android-Gerät offen |

## Defensive Quellcodeprüfung

Eine unabhängige Prüfung mit frischem Kontext untersuchte App-Komponenten, Rechte, Schutzdienst, USB, Authentifizierung und Tresor. Dies war ein EGM-orientiertes Review mit defensiver Befundverfolgung nach Cloudflare, kein vollständiger Lauf beider Plugins. Die Abnahmekriterien folgen dem Ansatz von Unlazy. Der automatische Build und die JVM-Tests liefen nach den Korrekturen erneut.

- Bedingte USB-Freigabe setzt sichere Displaysperre, fehlenden sichtbaren Sperrbildschirm und laufenden Dienst voraus. Ein reguläres Dienstende blockiert vorsorglich. Bei abruptem Prozessende kann die zuletzt gesetzte Systemrichtlinie bis zum Neustart des Dienstes weitergelten. Den Nur-Laden-Modus und Wechsel bei laufender Verbindung am Gerät prüfen.
- Änderung von Schutzregeln prüft Android-Sperrzustand, Vordergrund und eine monotone Zeitgrenze. Ausstehende Authentifizierung wird beim Verlassen der Seite verworfen. Für Scharfschaltung ist zusätzlich ein Bestätigungstext erforderlich.
- Tresorsperre verwirft veraltete Entsperrversuche. Archivzugriffe sind synchronisiert, prüfen den erwarteten Stand und bestätigen das gespeicherte Chiffrat. Eine laufende lokale Schreiboperation kann die Verarbeitung einer gleichzeitigen Sperraktion verzögern. Das Verhalten unter langsamer Speicherung ist offen.
- Klartextexport prüft den Sitzungszustand während des Schreibens. Ein blockierender Dateianbieter kann einen bereits begonnenen Schreibzugriff verzögern und schon empfangene Bytes behalten. Der Export erfordert eine ausdrückliche Bestätigung.
- Beim Entfernen der Geräteverwaltung wird ein zuvor gespeicherter USB-Ausgangswert aufbewahrt. Wiederherstellung vor Entfernen der Verwaltung und tatsächlichen Zustand am Gerät prüfen.

Für einen produktiven Einsatz sind Gerätetests, eine weitergehende Prüfung des Tresors und ein eigener Release-Signaturschlüssel offen.
