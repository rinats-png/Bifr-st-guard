# Architektur und Vertrauensgrenzen

Die native Compose-Oberfläche ruft die lokalen Funktionen von Guard auf. Guard trennt angeforderte Einstellungen vom von Android abgefragten Zustand. Motion und UsbMode sind JVM-testbare Logik. Der Foreground Service erfasst Sensoren und hält den Modus zur USB-Umschaltung aktiv. Android entscheidet über Administratorbefugnisse und setzt die Löschrichtlinie durch.

Der Geräteadministrator-Receiver verlangt BIND_DEVICE_ADMIN. Die Schnelleinstellung wird von Android über BIND_QUICK_SETTINGS_TILE gebunden. Der Boot-Receiver ist nicht exportiert und prüft Broadcast-Aktionen. Die App speichert allgemeine Einstellungen und technische Ereignisse vor der ersten Entsperrung zugänglich im gerätegeschützten App-Speicher. Der Tresor liegt getrennt im nicht gesicherten, benutzergebundenen App-Verzeichnis.

Das Tresorformat der Version 1 nutzt PBKDF2-HMAC-SHA256 mit 600.000 Iterationen und einem zufälligen 16-Byte-Salz. AES-256-GCM authentifiziert Header und Nutzdaten mit zufälliger 12-Byte-Nonce je Verschlüsselung. Dateinamen sind im Archiv verschlüsselt. Größe des Archivs bleibt sichtbar. Die portable Sicherung ist an die Passphrase gebunden. Eine Kopie ermöglicht somit Offline-Versuche gegen schwache Passphrasen. Laufzeit-Schlüssel und Daten werden beim Schließen soweit in der App kontrollierbar verworfen. Die JVM und Bibliotheken können interne Kopien halten. Ein kompromittiertes Gerät im entsperrten Zustand liegt außerhalb der Schutzannahmen des Tresors.

Datei-Berechtigungen kommen über Androids Dateiauswahl. Der Tresor validiert Importgröße, Format und Authentifizierung, bevor atomar gespeichert wird. Wiederherstellung überschreibt keinen vorhandenen Tresor. Klartextexport ist eine ausdrückliche Aktion. Eingabepfade, Abdruck der Passphrase und Archiv-Inhalte gehören nicht ins Ereignisprotokoll.

Der Bewegungsdienst nutzt kalibrierbare Sensorgrenzen. Fehlalarme und nicht gelieferte Sensorereignisse sind möglich. Eine erneute Displaysperre ist kein Ersatz für die vor der ersten Entsperrung wirksamen Android-Verschlüsselungsgrenzen.
