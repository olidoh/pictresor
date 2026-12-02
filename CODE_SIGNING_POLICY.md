# Code signing policy

Free code signing provided by [SignPath.io](https://about.signpath.io/), certificate by [SignPath Foundation](https://signpath.org/).

Signiert wird ausschließlich der Windows-Installer von PicTresor (`PicTresor-1.0.N.msi` samt `PicTresor.exe`), den
GitHub Actions aus diesem Repository baut ([desktop.yml](.github/workflows/desktop.yml)). Fremde Bibliotheken und die
mitgelieferte Java-Laufzeit werden nicht von uns signiert.

## Team und Rollen

- Committer und Reviewer: [olidoh](https://github.com/olidoh)
- Approver: [olidoh](https://github.com/olidoh)

Änderungen von Personen außerhalb des Teams (Pull Requests) werden vor dem Zusammenführen von einem Teammitglied
geprüft. Jede Signieranfrage wird von einem Approver freigegeben. Alle Teammitglieder nutzen Zwei-Faktor-Anmeldung bei
GitHub und SignPath.

## Datenschutz

This program will not transfer any information to other networked systems unless specifically requested by the user or
the person installing or operating it.

PicTresor überträgt nur dann Daten, wenn der Nutzer selbst eine Synchronisierung einrichtet (OneDrive, Nextcloud oder
Synology per WebDAV). Übertragen werden dabei ausschließlich verschlüsselte Dateien an das vom Nutzer gewählte Ziel.
