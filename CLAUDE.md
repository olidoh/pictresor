# PicTresor – Projektwissen für Claude

Stand: 3. Dezember 2026. Diese Datei ist das Hintergrundwissen für Claude. Bei Widerspruch gilt der Code im Repo.

## Was die App macht

PicTresor ist ein kleiner, quelloffener (Apache 2.0) **verschlüsselter Tresor für Fotos persönlicher Dokumente**
(Personalausweis, Kreditkarte Vorder- und Rückseite, Krankenkassenkarte, …). Die Bilder werden auf dem Gerät mit
AES-256-GCM verschlüsselt und auf Knopfdruck angezeigt. Es gibt sie als **Android-App** und als **Windows-App**.
Optional wird der verschlüsselte Tresor mit einem eigenen Cloud-Speicher abgeglichen.

- Besitzer und einziger Entwickler: oli (GitHub `olidoh`). Mit oli **auf Deutsch** kommunizieren.
- Repo: <https://github.com/olidoh/pictresor>. Lokale Kopie auf olis PC: `C:\Users\claude\HiDrive\Sync\Android\pictresor`
  (das GitHub-Repo hat Vorrang).
- Paketname Android: `de.olidoh.pictresor`. Namensschreibweise in der Oberfläche: **PicTresor**.

### Funktionen

- **App-Passwort** schützt den Datenschlüssel (PBKDF2-HMAC-SHA256, 310 000 Runden). Kein Zurücksetzen möglich.
- **Biometrie** (Android): Fingerabdruck (BIOMETRIC_STRONG, Keystore-gebunden) zusätzlich zum Passwort. Schwache
  Gesichtserkennung nur per Schalter „Gesichtserkennung erlauben“ (aus, mit Warnung). Kein Geräte-PIN-Fallback.
  Nicht weiter abschwächen, ohne oli zu fragen.
- **Dokumente** mit beliebig vielen Seiten: Foto aus der App (nicht in der Galerie), aus der Galerie oder PDF-Import.
  Zwei Seiten heißen automatisch „Vorderseite“/„Rückseite“. Hochformat wird richtig ausgerichtet, Seiten drehbar.
- **Rubriken**: anlegen, umbenennen, löschen, sortieren; ein Dokument kann in mehreren Rubriken stehen
  (`categories`, Altfeld `category` = erste Rubrik bleibt für ältere App-Versionen erhalten).
- **Suche** nach Titel und Rubrik, **Kachel- oder Listenansicht**.
- **Anzeige**: wischen, Pinch-Zoom, Verschieben, Doppeltipp-Zoom an der Tippstelle; volle Helligkeit.
- **Verknüpfung auf dem Startbildschirm** je Dokument.
- **Schutz**: keine Screenshots/Vorschau (FLAG_SECURE), Sperre nach 30 s im Hintergrund (Windows: 5 min ohne
  Eingabe, Fenster von Bildschirmaufnahmen ausgeschlossen), keine Android-Cloud-Sicherung, EXIF/GPS wird entfernt.
- **Offline-first**: alles liegt verschlüsselt lokal, Abgleich sobald Netz da ist.

## Sync-Ziele

Immer nur verschlüsselte Dateien, ein Ziel je Tresor. Mehrere Geräte möglich; je Dokument gewinnt das neueste
`updatedAt`, Löschungen und Passwortwechsel werden übertragen.

| Ziel | Technik | Hinweise |
|---|---|---|
| **OneDrive** | Microsoft Graph, App-Ordner `Apps/pictresor`, Scope `Files.ReadWrite.AppFolder` | Entra-App `pictresor`, Client-ID `9ec5ea3c-570d-4f4b-81ab-c58cc8db1d56` (in `app/build.gradle.kts`, überschreibbar mit GitHub-Variable `MS_CLIENT_ID`). Redirect Android `de.olidoh.pictresor://auth`, Windows `http://localhost` (Loopback). |
| **Nextcloud** | WebDAV | Server, Benutzer, App-Passwort; Ordner `PicTresor` |
| **Synology NAS** | WebDAV (Paket „WebDAV Server“, HTTPS Port 5006) | von unterwegs per HTTPS mit gültigem Zertifikat erreichbar |

- **Google Drive: verworfen** (kein Play-Console-Zugang für die Verifizierung). Nicht wieder vorschlagen.
- **Dropbox: später** (App Console, „App folder“, PKCE, nur App-Key nötig). Erst bauen, wenn oli es anstößt.
- Neues Ziel = neue Implementierung von `RemoteStore` in `core` plus Auswahl-UI in `app` und `desktop`.

## Aufbau und Module

Gradle-Projekt (Kotlin 2.0.21, AGP 8.7.3, Compose Multiplatform 1.7.3, Java 17), drei Module:

| Modul | Inhalt |
|---|---|
| `core` | reines Kotlin/JVM, gemeinsam für Android und Windows: `crypto/Crypto.kt`, `data/Vault.kt` (Tresor, Index), `data/Categories.kt`, `sync/SyncEngine.kt`, `sync/RemoteStore.kt` (Schnittstelle + Retry), `sync/WebDavStore.kt`, `onedrive/GraphClient.kt`. Tests: `core/src/test/.../SyncEngineTest.kt` |
| `app` | Android, Jetpack Compose (Material 3). `ui/` mit `Root.kt` (Bildschirme Setup, Lock, Home, Edit, View, Settings, Categories), `AppViewModel.kt`, `Theme.kt`; `crypto/BioLock.kt`; `auth/AuthManager.kt` (AppAuth); `sync/SyncTargets.kt`, `sync/SecretStore.kt`; `data/PdfImport.kt`, `data/ImageUtil.kt`. minSdk 28, target/compile 35 |
| `desktop` | Windows, Compose for Desktop: `Main.kt` (Fenster 1100×780), `AppState.kt`, `Screens.kt`, `LoopbackOAuth.kt`, `Platform.kt` (DPAPI), `Images.kt`. Daten unter `%APPDATA%\PicTresor` |

Tresor-Dateien (lokal und im Sync-Ordner identisch):

| Datei | Inhalt |
|---|---|
| `vault.json` | Salt, Runden, mit dem Passwort verschlüsselter Datenschlüssel |
| `index.enc` | verschlüsseltes Inhaltsverzeichnis (Dokumente mit Titel, Seiten, Rubriken, `updatedAt`; Rubrikenliste) |
| `img/<id>.enc` | verschlüsselte Bilder (JPEG) |

Formatänderungen müssen abwärtskompatibel sein: ältere App-Versionen auf anderen Geräten lesen denselben Tresor.

## Aussehen

- Material 3, helles und dunkles Farbschema in `app/.../ui/Theme.kt`. Markenfarbe **Weinrot `#960019`**
  (`BrandRed`, wie bei PassMo und modplayer); dunkel `primary` `#FFB3AD`.
- App-Symbol: dunkelblaue abgerundete Fläche (`#1B1F3B`) mit oranger Bild-Karte (`#FFB74D`), siehe
  `res/drawable/ic_logo.xml`; Play-Icon `play/icon-512.png`.
- Startseite: Titelleiste „PicTresor“ mit Suchen, Kachel/Liste, Synchronisieren, Sperren, Einstellungen;
  Filter-Chips „Alle (n)“ und je Rubrik plus „Rubriken“; Kacheln mit Vorschaubild; Button „Neues Dokument“.
- Oberfläche komplett auf Deutsch.

## Bauen

- Im Cloud-Container gibt es **kein Android-SDK** (dl.google.com gesperrt). Android baut nur GitHub Actions.
- Kern und Windows-App lokal: `./gradlew -Ppictresor.android=false :core:test :desktop:run` bzw. `:desktop:packageMsi`.
  Laufzeit-Abhängigkeiten aus Google Maven fehlen im Container eventuell, Kompilieren klappt.
- Android lokal (mit SDK): `./gradlew assembleDebug`.

## Veröffentlichung

1. Arbeit auf einem Branch, **Pull Request** nach `main`. `build.yml` und `desktop.yml` bauen jeden PR.
2. **Grüne PRs ohne Nachfrage squash-mergen** (oli, 30.11.2026: „genauso automatisch wie beim modplayer“).
   Falls der Auto-Modus das Mergen blockiert, oli per Entscheidungskarte fragen. Bei roter CI stoppen und berichten.
3. Merge auf `main` startet:
   - `build.yml` „APK bauen“ → signiertes APK als Release **`build-N`** („pictresor 0.1.N“, versionCode = N, latest).
   - `desktop.yml` „Windows-App bauen“ → `PicTresor-1.0.N.msi` als Release **`desktop-N`** („PicTresor für Windows
     1.0.N“, `make_latest: false`, damit `latest` das APK bleibt).
4. Danach Android an Managed Google Play / Intune verteilen:
   `gh api -X POST repos/olidoh/pictresor/actions/workflows/release-intern.yml/dispatches -f ref=main -f 'inputs[upload]=true' -f 'inputs[track]=production'`
   Der Workflow prüft Signatur-Fingerabdruck und Paketname und bricht ab, wenn der versionCode nicht höher ist.
   Details: `docs/Veroeffentlichung.md`. Ergebnis an oli melden.

### Feste Werte – niemals ändern

- Signaturschlüssel `pictresor-release.jks`, Alias `pictresor`, SHA-256
  `7B:A5:F6:90:F9:83:53:A8:F0:AA:1D:8A:72:C7:BF:80:38:C4:D5:18:ED:D7:FA:EE:64:8A:ED:22:E8:48:CA:51`.
  Secrets: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_PASSWORD`, `KEY_ALIAS`, `PLAY_SERVICE_ACCOUNT_JSON`.
- **Play App Signing nicht einschalten.**
- Paketname `de.olidoh.pictresor`.

### Windows-Signierung

- Beantragt bei der **SignPath Foundation** (kostenlos für OSS). Azure Artifact Signing scheidet aus (nur
  Einzelpersonen in US/CA, oli hat kein Gewerbe). Herausgeber für Nutzer: „SignPath Foundation“.
- `desktop.yml` signiert nur, wenn Secret `SIGNPATH_API_TOKEN` und Variable `SIGNPATH_ORGANIZATION_ID` gesetzt sind
  und es kein PR ist (Projekt `pictresor`, Policy `release-signing`); sonst bleibt das MSI unsigniert.
  Jede Signieranfrage muss in SignPath von Hand freigegeben werden (Job wartet bis 1 h).
- Pflichttexte: `CODE_SIGNING_POLICY.md` (Rollen, Datenschutz) und Hinweis im `README.md`; Konfiguration in
  `.signpath/artifact-configuration.xml`. Bei Änderungen am Sync oder an Netzwerkzugriffen die Datenschutz-Aussage
  der Policy prüfen („keine Daten ohne Nutzerwunsch, keine Telemetrie“).

## Regeln für Änderungen

- Keine Telemetrie, keine Analyse, keine Netzwerkzugriffe außer zum vom Nutzer gewählten Sync-Ziel.
- Nie unverschlüsselte Bilder oder Schlüssel auf Datenträger oder ins Sync-Ziel schreiben.
- Gemeinsame Logik gehört nach `core`, damit Android und Windows gleich bleiben.
- Commit- und PR-Texte auf Deutsch; README bei neuen Funktionen mitpflegen.
