# Bifröst Guard

Native Android-App in Kotlin und Jetpack Compose für den Schutz eines persönlichen oder vollständig verwalteten Android-Geräts. Die App arbeitet lokal und fordert keine Internetberechtigung an.

- **Schutz:** Status, Sofortsperre, Kachel in den Schnelleinstellungen, Bewegungs- und PIN-Reaktionen, optionale Android-Löschregel.
- **Regeln:** Erneute Authentifizierung, konfigurierbare Schwellen, Bewegungsprofile, USB-Modus und getrennte Anzeige der eigenen und effektiven Löschgrenze.
- **Tresor:** Verschlüsselte Dateien, Sitzungsabschluss beim Verlassen, verschlüsselter Export, Wiederherstellung und kenntlich gemachte Beispieldaten.
- **Labor:** Gefahrloser Test für Bewegung, Test-PIN und USB, Status des Android-Sicherheitsupdates und Checkliste für den Notfall.
- **Ereignisse:** Bis zu 100 lokale technische Einträge. Gebührenpflichtige Dienste, Telemetrie und Fernsteuerungsserver sind für diese App nicht erforderlich.

## Bauen und testen

JDK 17 und Android SDK 35 mit Build Tools 35.0.0 installieren. Android Studio kann das Projekt direkt öffnen.

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
adb install -t -r app/build/outputs/apk/debug/app-debug.apk
```

Für die Installation per Datei den Build `./gradlew :app:assembleSideload` verwenden. Die Datei `app/build/outputs/apk/sideload/app-sideload.apk` lässt sich mit dem Android-Paketinstaller öffnen. GitHub Actions stellt diesen Build separat unter `Bifroest-Guard-Installieren` bereit. Er ist mit einem Entwicklungsschlüssel signiert.

Die Debug-APK ist für ADB-Tests als `testOnly` markiert. Die Anleitung zur Device-Owner-Einrichtung und ADB-Entfernung unten bezieht sich auf diesen Debug-Build. Bestehende Installationen mit anderem Signaturschlüssel lassen sich nicht überschreiben. Vor einer notwendigen Deinstallation die eigene Löschregel und USB-Regel entfernen und Tresordaten sichern.

## Schutz einrichten

1. Im Labor die Simulationen ausprobieren.
2. In Android eine sichere Displaysperre einrichten und Bifröst Guard als Geräteadministrator aktivieren.
3. Die manuelle Sperre ausprobieren. Danach unter Regeln den Bewegungsschutz einschalten.
4. Eine bekannte Geräte-PIN bereithalten. Android verwaltet Fehlversuche und kann eine separat scharfgeschaltete Löschregel auch bei gestopptem Schutzdienst durchsetzen. Der Anfangszustand der eigenen Regel ist aus.

Biometrische Bestätigung schützt die Regeln unter Android 11 oder neuer bei starker registrierter Biometrie. Auf anderen Geräten verwendet die App die Android-Bestätigung der Displaysperre. Wer die Geräte-PIN kennt, kennt auch dieses Ersatzmerkmal.

## USB auf einem entbehrlichen Testgerät

Die USB-Datenrichtlinie erfordert Android 12+, Device Owner und kompatible Hardware. Für ADB-Provisionierung ein berechtigtes, vorbereitetes Testgerät ohne störende Konten oder Profile verwenden.

```sh
adb shell dpm set-device-owner de.security.sentinelguard/.SentinelDeviceAdminReceiver
```

- **Aus** stellt die eigene vorherige USB-Richtlinie wieder her.
- **Bei Sperre blockieren** blockiert vorsorglich bei ausgeschaltetem Display und stellt beim Entsperren die frühere eigene Einstellung wieder her. Android stellt keinen atomaren Übergang zwischen der Displaysperre und der USB-Richtlinie bereit. Prozessende, Neustart und Gerätevarianten können die Umschaltung verhindern oder verzögern.
- **Dauerhaft nur laden** setzt eine persistente Systemrichtlinie und braucht keine Umschaltung beim Sperren. Die Regel kann USB-ADB und Datenzubehör abschalten. Zum Freigeben in der entsperrten App wieder **Aus** wählen.

Vor dem Entfernen eigene Löschregel ausschalten, USB-Modus auf **Aus** setzen und Bewegungsschutz stoppen. Die testOnly-Verwaltung lässt sich danach auf unterstützten Testgeräten lösen:

```sh
adb shell dpm remove-active-admin --user 0 de.security.sentinelguard/.SentinelDeviceAdminReceiver
adb uninstall de.security.sentinelguard
```

## Tresor und Sicherung

Eine unabhängige lange Passphrase schützt das verschlüsselte Archiv. Eine verschlüsselte Kopie lässt sich mit derselben Passphrase auf einem zweiten Gerät in einen leeren Tresor importieren. Verwahre Passphrase und Sicherung getrennt. Das Archiv begrenzt Einträge auf 8 MiB je Datei, 16 MiB Gesamtinhalt und 64 Einträge. Eine Originaldatei bleibt am Ursprungsort; eine auf Wunsch exportierte unverschlüsselte Kopie bleibt am Zielort.

Die integrierten Beispieldaten sind eine Vorschau. Die App tauscht keine Systemdateien aus und beansprucht keinen Schutz gegen forensische Auslesewerkzeuge.

[Architektur und Vertrauensgrenzen](docs/ARCHITEKTUR.md) · [Testmatrix](docs/GERAETETESTS.md) · [Abnahme](GATES.md)
