# PicTresor über Managed Google Play / Intune verteilen

Jeder Push auf `main` baut ein signiertes APK und legt es als GitHub-Release `build-N` ab (Workflow `build.yml`,
versionCode = N). Der Workflow `release-intern.yml` lädt ein solches APK zu Managed Google Play hoch;
Intune verteilt es von dort auf die Geräte. Ablauf wie bei modplayer.

## Feste Werte – niemals ändern

| Was | Wert |
|---|---|
| Paketname | `de.olidoh.pictresor` |
| Signaturschlüssel | `pictresor-release.jks` (Sicherung in `HiDrive\Sync\Schluessel\pictresor`), Alias `pictresor`, CN=pictresor, gültig bis 2054 (eigener Schlüssel) |
| Zertifikat SHA-256 | `7B:A5:F6:90:F9:83:53:A8:F0:AA:1D:8A:72:C7:BF:80:38:C4:D5:18:ED:D7:FA:EE:64:8A:ED:22:E8:48:CA:51` |
| Play App Signing | **nicht einschalten** – sonst passen Play-Version und Direkt-APK nicht mehr zusammen |

Die Microsoft-Anmeldung nutzt die Redirect-URI `de.olidoh.pictresor://auth` und hängt nicht von der Signatur ab.

## Einmalige Einrichtung

1. **GitHub-Secrets und -Variable** im Repo pictresor (*Settings › Secrets and variables › Actions*):
   - Secret `SIGNING_KEYSTORE_BASE64` = Inhalt von `pictresor-release.jks.base64.txt`
   - Secret `SIGNING_PASSWORD` = Passwort aus `keystore.properties`
   - Secret `PLAY_SERVICE_ACCOUNT_JSON` = JSON-Datei des Play-Dienstkontos für pictresor
   - Variable `MS_CLIENT_ID` = Client-ID der Microsoft-App-Registrierung (siehe README)
2. **Ersten Build abwarten** (Actions › *APK bauen*), APK unter Releases prüfen.
3. **Erste Version von Hand in Intune anlegen:** Intune Admin Center › *Apps › Android › Hinzufügen* ›
   **Managed Google Play-App** › *Private Apps* (Schloss) › **+** › Titel `PicTresor`, APK aus dem neuesten
   GitHub-Release hochladen › *Erstellen*. Nach einigen Minuten bis zu einer Stunde: App auswählen › **Genehmigen**,
   in Intune **Synchronisieren** und unter *Zuweisungen* Gruppen zuweisen (Erforderlich oder Verfügbar).
4. **Dienstkonto berechtigen:** In der Play Console (Entwicklerkonto der privaten Intune-Apps) unter
   *Nutzer und Berechtigungen* dem Dienstkonto Release-Rechte für PicTresor geben.

## Neue Version verteilen

- **Claude / API:** `gh api -X POST repos/olidoh/pictresor/actions/workflows/release-intern.yml/dispatches -f ref=main -f 'inputs[upload]=true' -f 'inputs[track]=production'`
- **Von Hand:** GitHub › Actions › *Release intern (Managed Google Play)* › **Run workflow**.

Der Workflow prüft Signatur und Paketname und bricht ab, wenn der versionCode nicht höher ist als bei Google Play.
