# Code signing policy

Free code signing provided by [SignPath.io](https://about.signpath.io/), certificate by [SignPath Foundation](https://signpath.org/).

Only the Windows installer of PicTresor (`PicTresor-1.0.N.msi` including `PicTresor.exe`) is signed. It is built from
this repository by GitHub Actions on GitHub-hosted runners ([desktop.yml](.github/workflows/desktop.yml)) and published
under [Releases](https://github.com/olidoh/pictresor/releases). Third-party libraries and the bundled Java runtime are
not signed by this project.

## Team roles

- Committers and reviewers: [olidoh](https://github.com/olidoh)
- Approvers: [olidoh](https://github.com/olidoh)

Changes from people outside the team (pull requests) are reviewed by a team member before they are merged. Every
signing request is approved by an approver. All team members use multi-factor authentication for GitHub and SignPath.

## Privacy policy

This program will not transfer any information to other networked systems unless specifically requested by the user or
the person installing or operating it.

PicTresor only connects to a network service when the user sets up synchronisation themselves (OneDrive, Nextcloud or
a Synology NAS via WebDAV). In that case only encrypted files are transferred, and only to the storage chosen by the
user. The project does not collect any data, telemetry or analytics.
