# PicTresor

Kleine Android-App, die Bilder persönlicher Dokumente (z. B. Kreditkarte Vorder- und Rückseite, Personalausweis,
Krankenkassenkarte) verschlüsselt speichert und auf Knopfdruck anzeigt. Synchronisiert verschlüsselt über OneDrive, Google Drive, Nextcloud oder eine
Synology NAS.

## Funktionen (Version 0.1)

- **Tresor mit App-Passwort**: Alle Bilder werden auf dem Gerät mit AES-256-GCM verschlüsselt. Der Schlüssel ist mit
  dem App-Passwort geschützt (PBKDF2-HMAC-SHA256, 310 000 Runden). Ohne Passwort kann niemand die Bilder ansehen –
  auch Microsoft nicht.
- **Fingerabdruck/Gesicht**: optional zusätzlich zum Passwort (Android-Keystore, wird bei neu registrierten
  Fingerabdrücken automatisch ungültig).
- **Dokumente** mit beliebig vielen Bildern: Foto direkt aus der App (landet nicht in der Galerie) oder aus der Galerie.
  Bei zwei Bildern heißen sie automatisch „Vorderseite“ und „Rückseite“.
- **Rubriken**: anlegen, umbenennen, löschen und sortieren (Startseite › „Rubriken“ oder Einstellungen). Ein Dokument
  kann in mehreren Rubriken stehen, ohne Kopie: lange auf das Dokument drücken (oder in der Anzeige auf das
  Ordner-Symbol), dann Haken setzen bzw. entfernen – so wird es verschoben oder zusätzlich verknüpft.
- **Anzeige auf Knopfdruck**: Kachel antippen, durch die Seiten wischen, Doppeltippen zum Vergrößern; der Bildschirm
  wird dabei auf volle Helligkeit gestellt.
- **Verknüpfung auf dem Startbildschirm** je Dokument (nach dem Entsperren öffnet sich direkt das Dokument).
- **Synchronisierung** (Einstellungen › Synchronisierung) – immer nur verschlüsselte Dateien, ein Ziel je Tresor:
  - **OneDrive** im App-Ordner `OneDrive › Apps › pictresor`,
  - **Google Drive** im versteckten App-Ordner (Scope `drive.appdata`, die App sieht nur ihre eigenen Dateien),
  - **Nextcloud** über WebDAV: Server-Adresse, Benutzer, App-Passwort; Ordner `PicTresor` (wird angelegt),
  - **Synology NAS** über das Paket „WebDAV Server“ (HTTPS, Port 5006); Ordner z. B. `home/PicTresor`. Von unterwegs
    muss die NAS per HTTPS erreichbar sein (DDNS/Portfreigabe oder VPN), mit gültigem Zertifikat (z. B. Let's Encrypt).

  Mehrere Geräte möglich; neueste Änderung je Dokument gewinnt, Löschungen werden übertragen, ein geändertes
  Passwort wird auf die anderen Geräte übernommen.
- **Offline**: Alle Bilder liegen vollständig (verschlüsselt) auf dem Gerät. Ohne Internet funktioniert alles; abgeglichen
  wird automatisch, sobald wieder Netz da ist.
- **Ziel wechseln**: in den Einstellungen trennen und ein anderes Ziel verbinden – beim ersten Abgleich wird der Tresor
  vollständig dorthin hochgeladen.
- **Neues Gerät**: beim Einrichten „Wiederherstellen aus …“ mit dem bisherigen Ziel wählen und mit dem bisherigen Passwort entsperren.
- **Schutz**: keine Screenshots und keine Vorschau in der App-Übersicht, automatische Sperre nach 30 Sekunden im
  Hintergrund, keine Android-Cloud-Sicherung, Bild-Metadaten (z. B. GPS) werden beim Speichern entfernt.

Das Passwort kann nicht zurückgesetzt werden. Wer es vergisst, kommt nicht mehr an die Bilder.

## Einmalige Einrichtung: Microsoft-App-Registrierung

Wie bei modplayer braucht die App eine eigene (kostenlose) App-ID von Microsoft.

1. Im [Microsoft Entra Admin Center](https://entra.microsoft.com) oder im [Azure-Portal](https://portal.azure.com)
   anmelden und **App-Registrierungen › Neue Registrierung** öffnen.
2. Name: `pictresor`.
3. Unterstützte Kontotypen: **„Konten in einem beliebigen Organisationsverzeichnis und persönliche Microsoft-Konten“**.
4. Umleitungs-URI: Plattform **„Öffentlicher Client/nativ (mobil und Desktop)“**, Wert `de.olidoh.pictresor://auth`.
5. **Registrieren** und die **Anwendungs-ID (Client-ID)** kopieren.
6. Unter **API-Berechtigungen › Berechtigung hinzufügen › Microsoft Graph › Delegierte Berechtigungen**:
   `Files.ReadWrite.AppFolder`, `offline_access`, `User.Read`. (Sonst fragt die App beim ersten Anmelden danach.)
7. Erledigt: Die Registrierung `pictresor` existiert im Mandanten oliver-dohrenbusch.de, Client-ID
   `9ec5ea3c-570d-4f4b-81ab-c58cc8db1d56`, fest eingebaut in `app/build.gradle.kts`
   (überschreibbar mit der GitHub-Variable `MS_CLIENT_ID`).

Die App bekommt mit `Files.ReadWrite.AppFolder` nur Zugriff auf ihren eigenen Ordner, nicht auf die übrigen Dateien.

## Einmalige Einrichtung: Google Drive

Google erkennt die App über Paketname und Signatur, eine Client-ID wird nicht eingebaut.

1. In der [Google Cloud Console](https://console.cloud.google.com/) ein Projekt `pictresor` anlegen.
2. **APIs & Dienste › Bibliothek**: „Google Drive API“ aktivieren.
3. **OAuth-Zustimmungsbildschirm**: Typ „Extern“, App-Name `PicTresor`, Scope `.../auth/drive.appdata` hinzufügen,
   danach **Veröffentlichen** (Status „In Produktion“; im Testmodus läuft der Zugriff nach 7 Tagen ab).
4. **Anmeldedaten › OAuth-Client-ID erstellen › Android**: Paketname `de.olidoh.pictresor`, SHA-1 des
   Release-Schlüssels (`keytool -list -v -keystore pictresor-release.jks -alias pictresor`).
5. Wird die App über Managed Google Play neu signiert: einen zweiten Android-Client mit dem SHA-1 aus der Play Console
   (**Test und Release › App-Integrität › App-Signatur**) anlegen.

Fehlt der Client oder passt der SHA-1 nicht, meldet die App beim Verbinden „Google Drive ist für diese App noch nicht
freigeschaltet“.

## Windows-App

`desktop/` enthält PicTresor für Windows (Compose for Desktop). Tresor-Format, Verschlüsselung und Abgleich kommen aus
`core/` und sind dieselben wie in der Android-App; mit demselben Sync-Ziel und Passwort sieht man auf beiden dieselben
Dokumente.

- Dokumente ansehen (Pfeiltasten blättern), anlegen und bearbeiten: Bilder (JPG, PNG, …) oder PDF auswählen.
- Entsperren mit dem App-Passwort; automatische Sperre nach 5 Minuten ohne Eingabe. Das Fenster ist von
  Bildschirmfotos und Bildschirmfreigaben ausgeschlossen.
- Daten liegen verschlüsselt unter `%APPDATA%\PicTresor`. Server-Passwort bzw. Anmelde-Token sind zusätzlich mit der
  Windows-Datenschutz-API (DPAPI) an das Windows-Konto gebunden.
- Ohne Internet funktioniert alles; abgeglichen wird alle 5 Minuten bzw. nach jeder Änderung.

Jeder Push auf `main` baut über GitHub Actions (`desktop.yml`) einen Installer `PicTresor-1.0.N.msi` und veröffentlicht
ihn als Release `desktop-N` (nicht als „latest“, das bleibt der Android-Build). Verteilung per Intune als
Windows-App (Win32/MSI) möglich. Lokal: `./gradlew -Ppictresor.android=false :desktop:run` bzw. `:desktop:packageMsi`.

Einmalig für die Anmeldung am PC:

- **OneDrive**: In der Entra-App-Registrierung `pictresor` unter **Authentifizierung › Plattform hinzufügen ›
  Mobilgerät- und Desktopanwendungen** die Umleitungs-URI `http://localhost` eintragen.
- **Google Drive**: In der Google Cloud Console zusätzlich einen OAuth-Client vom Typ **Desktop-App** anlegen und
  Client-ID und -Geheimnis als GitHub-Variable `GOOGLE_DESKTOP_CLIENT_ID` bzw. Secret `GOOGLE_DESKTOP_CLIENT_SECRET`
  hinterlegen. (Bei Desktop-Apps ist das „Geheimnis“ laut Google nicht vertraulich.) Ohne diese Werte ist Google Drive
  in der Windows-App ausgegraut.
- **Nextcloud / Synology**: nichts weiter, nur Adresse, Benutzer und Passwort in der App.

## APK bekommen

Jeder Push auf `main` baut über GitHub Actions eine signierte APK und veröffentlicht sie unter **Releases**
(`build-N`). Dafür zwei Repository-Secrets anlegen:

- `KEYSTORE_BASE64`: der Keystore `pictresor-release.jks` als Base64
- `KEYSTORE_PASSWORD` und `KEY_PASSWORD`: das Passwort (bei PKCS12 beide gleich)
- `KEY_ALIAS`: `pictresor`

Verteilung über Managed Google Play / Intune: siehe [docs/Veroeffentlichung.md](docs/Veroeffentlichung.md).

## Aufbau

Module: `core` (gemeinsamer Kern, reines Kotlin/JVM), `app` (Android), `desktop` (Windows).


| Datei (im Sync-Ordner und lokal) | Inhalt |
|---|---|
| `vault.json` | Tresor-Kopf: Salt, Runden, mit dem Passwort verschlüsselter Datenschlüssel |
| `index.enc` | verschlüsseltes Inhaltsverzeichnis (Titel, Reihenfolge der Bilder) |
| `img/<id>.enc` | verschlüsselte Bilder (JPEG) |

## Technik

Kotlin, Jetpack Compose (Material 3), AndroidX Biometric, Android-Keystore, AppAuth (OAuth 2.0 mit PKCE),
OkHttp, Microsoft Graph, Google Drive API (Google-Play-Dienste), WebDAV. Lokal bauen: `./gradlew assembleDebug` (Android SDK nötig).

Lizenz: Apache 2.0
