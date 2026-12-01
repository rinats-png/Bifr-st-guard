# Gerätetestmatrix

Für jeden Lauf Modell, Build, Sicherheitsupdate, Android-Version, Verwaltungsmodus und tatsächliches Ergebnis dokumentieren.

| Test | Abnahme |
|---|---|
| Installation und Orientierung | APK installieren. App öffnen. Navigation, große Schrift, heller/dunkler Systemmodus und Bedienung mit TalkBack prüfen. |
| Privates Gerät | Administrator aktivieren und entfernen. Manuell sperren. USB-Richtlinien bleiben bei fehlender Berechtigung als nicht verfügbar gekennzeichnet. |
| Regeln freigeben | Korrekte und abgebrochene Authentifizierung, Hintergrundwechsel und Ablauf prüfen. |
| Bewegungsdienst | Monitor mit und ohne Gyroskop. Normale Bewegungen vor Entreiß-Simulationen prüfen. Hintergrund, Neustart, vom Nutzer gestoppter Dienst und unterschiedliche Energiesparregeln prüfen. |
| USB mit Device Owner | Dateiübertragung bei entsperrtem Gerät. Gerät sperren und prüfen, ob eine laufende Übertragung endet und Laden möglich bleibt. Entsperren und Ausgangswert prüfen. Dasselbe im dauerhaften Nur-Laden-Modus und nach Neustart wiederholen. |
| Löschregel | Initialzustand und eigene/effektive Systemgrenze lesen. 0 bestätigen, bevor falsche PIN-Eingaben im Routine-Test simuliert werden. Tatsächlichen Reset ausschließlich auf einem ausdrücklich freigegebenen, entbehrlichen Gerät testen. |
| Tresor | Dateien importieren, falsche Passphrase testen, beim Hintergrundwechsel schließen, verschlüsselt exportieren und auf einem zweiten Gerät wiederherstellen. Falschpassphrase und manipuliertes Archiv ablehnen. |
| Deinstallation | Eigene Löschregel ausschalten, USB-Ausgangswert wiederherstellen und testOnly-Administrator entfernen. |
