# Monolith

**Monolith** (`com.monolith.app`) ist ein nativer Android-Dateimanager mit integrierter Medien-Suite, Archivmanager, Medien-Downloader und Multi-Provider-KI-Arbeitsbereich – entwickelt mit **Kotlin**, **Jetpack Compose (Material 3)** und einer modularen Gradle-Architektur.

## Highlights

- **Datei-Explorer & Virtuelles Dateisystem (`:feature:explorer`, `:core:vfs`):**
  - Schneller Zugriff auf den internen Speicher, SD-Karten und USB-OTG-Laufwerke (inklusive Produktbezeichnung), Google Drive (Mehrkonto-Unterstützung mit Sortierung per Gedrückthalten) sowie **SMB/CIFS-Netzwerkfreigaben (SMB1/SMB2/SMB3)**.
  - Automatische SMB-Erkennung im lokalen Netzwerk (mDNS `_smb._tcp.` + paralleler Port-445-Subnetz-Scan) mit automatischem Hinzufügen gefundener Server sowie manueller Konfiguration und Sortierung per Drag-and-Drop.
  - Automatisch scrollender Chip-Brotkrumenpfad (`Intern` / Laufwerk / Drive-Konto / SMB-Server → Unterordner), direkte Ordnersuche sowie einheitliche `FileRow` und `LocalPathPickerDialog` in Explorer, Archivmanager und Teilen-Dialogen.
  - Verzeichnis-Cache pro Ordner für Drive und SMB mit Aktualisierung per Pull-to-Refresh sowie ein lokaler HTTP/1.1-Range-Streaming-Proxy (`SmbStreamProxy`) für direkte `libmpv`-Wiedergabe von SMB-Freigaben.
  - Hintergrunddienst `FileTransferService` mit Byte-Integritätsprüfung, Live-Fortschrittsanzeige (`TransferProgressDialog`), Systembenachrichtigungen, dauerhaften Offline-Downloads (Dateien & Ordner) für Google Drive und SMB sowie Unterstützung für eingehende `ACTION_VIEW`-, `ACTION_SEND`- und `ACTION_SEND_MULTIPLE`-Intents.
- **Archivmanager (`:feature:explorer` — `ArchiveToolScreen`, `ArchiveEngine`):**
  - Zweigeteilter **Entpacken / Packen**-Workflow für **ZIP**, **7z**, **RAR**, **TAR.GZ** und **TAR.XZ** mit Hintergrundsuche nach Archiven auf internem und externem Speicher.
  - **Verschlüsselung:** AES-256 (ZIP & 7z), ZipCrypto (ZIP) sowie 7z-Dateinamen- und Header-Verschlüsselung (`encryptFilenames`) mit Passwortabfrage und Markierung verschlüsselter Einträge.
  - **Mehrteilige Archive:** Erstellen, automatisches Gruppieren, Durchsuchen, Entpacken und Zusammenführen geteilter Archive (`.zip`/`.z01`, `.7z.001`, `.part1.rar`, `.r00`, `.tar.gz.001`).
  - **Hintergrunddienst & Google Drive:** Pack- und Entpackvorgänge laufen über den `FileTransferService` mit `TransferProgressDialog` und unterstützen Google-Drive-Dateien sowie -Zielordner.
  - **Verwaltung im Archiv:** Ordner im Archiv durchsuchen, Einträge direkt öffnen, gezielt entpacken, Dateien hinzufügen, umbenennen oder löschen, Formate umwandeln und Integrität prüfen.
- **App-Verwaltung (`:feature:explorer` — `AppManagerScreen`, `AppManagerRepository`):**
  - Filterbare App-Liste (`Installiert`, `Alle Apps`, `System`) mit Sortierung (`Name`, `Größe`, `Cache`, `Aktualisiert`), Direktsuche und optionaler Größenaufschlüsselung über `StorageStatsManager` (`PACKAGE_USAGE_STATS`).
  - Einzel- und Sammel-Export von APKs / Split-APKs, schrittweise Deinstallations-Warteschlange, Cache-Bereinigung sowie Berichte zu Berechtigungen und Benachrichtigungen.
- **Speicheranalyse (`:feature:explorer` — `StorageAnalysisScreen`, `StorageAnalyzer`):**
  - Schneller Scan von internem Speicher, SD-Karten und USB-Laufwerken mit kompakter Kapazitätsleiste, Kategorieaufschlüsselung, Duplikaterkennung (Größe + partieller SHA-256) sowie Mehrfachauswahl zum Löschen oder Archivieren.
  - **Hierarchische Ordneransicht:** Vertraute Explorer-Navigation mit proportionalen Prozentbalken pro Ordner, die den Speicheranteil jedes Unterordners und jeder Datei sofort beim Hineinklicken aktualisieren.
- **Medien-Downloader (`:feature:explorer` — `DownloaderScreen`, `MediaDownloadService`, `DownloaderEngine`):**
  - Basierend auf `yt-dlp` (standardmäßig im **Nightly**-Update-Kanal) und **FFmpeg** über `youtubedl-android`.
  - Vorkonfiguriert mit intelligenter VP9/H.264-Videoauswahl und M4A-Audio-Voreinstellungen, SponsorBlock-Filterung (`sponsor,selfpromo`), zufälligen Wartezeiten (`3–12s`), Metadaten- und Kapiteleinbettung, Cover-Einbettung für Audio sowie `--no-playlist` als Standard.
  - Modular konfigurierbar über das Drei-Punkt-Menü oben rechts (`Format & Qualität`, `SponsorBlock`, `Einbettung`, `Wartezeit`, `Zielordner & Name`, `yt-dlp-Engine`), ausgeführt im Vordergrunddienst mit Live-Fortschritt und Systembenachrichtigungen.
- **Einheitlicher Medienplayer (`:feature:player`, `:core:media`):**
  - Basierend auf `libmpv` / FFmpeg (`arm64-v8a`) mit Hardware-Dekodierung, Spur- und Untertitelwahl, Geschwindigkeitsregelung, optionalen Doppeltipp-Gesten, 128-MiB-Stream-Cache, Bild-in-Bild, Hintergrundwiedergabe und `MediaPlaybackService`-Steuerung inklusive 480p-`ARGB_8888`-Thumbnails.
- **Integrierte Betrachter (`:feature:viewers`):**
  - Texteditor und Bildbetrachter sowie System-App-Auswahl („Öffnen mit“) und Standard-App-Zuordnungen.
- **Integrierter Multi-Provider-KI-Chat (`:feature:explorer`):**
  - Unterstützt **Google Gemini** (`gemini-4-hydrogen`, `gemini-4-neon`, `gemini-4-carbon`, `gemini-4-argon`, `gemini-3.5-flash-lite` sowie **Nano-Banana**-Bildmodelle `gemini-nano-banana-2.1`, `gemini-3-pro-image`, `gemini-3.1-flash-lite-image`), **Anthropic Claude** und **OpenAI-kompatible** Anbieter mit einstellbarer Denktiefe, gespeichertem Chatverlauf, Streaming-Antworten, einklappbarer Denk- und Werkzeug-Zeitleiste, Markdown-Darstellung, Multi-API-Kontoverwaltung (AES-GCM-verschlüsselt im AndroidKeyStore) und einem anpassbaren zweigeteilten Basis-Prompt (`# Rolle & Verhalten` / `# Umgebung & Werkzeuge`).
  - Integrierte Lese-Werkzeuge für den Explorer (`list_directory`, `read_text_file`, `get_file_info`, `search_files`, `list_archive_contents`), optional aktivierbare Schreib-/Bearbeitungswerkzeuge (`write_text_file`, `edit_text_file`, `create_directory`, `move_or_rename_path`, `delete_path`) sowie freigebbarer Android-Terminalzugang (`run_terminal_command` über `/system/bin/sh`).
- **Design & Haptik (`:core:ui`):**
  - **Obsidian**-Theme (Steintextur, abgeschnittene Ecken, einheitliche `MonolithDialog` & `MonolithStarMenu`) und **Phosphor**-Theme jeweils im Tag- und Nachtmodus sowie fein abgestimmte Haptik je Aktion (`Ordner öffnen`, `Monolith-Menü öffnen`, `Gedrückthalten`, `Schalter umlegen`, `Pfad-Navigation`, `3-Punkte-Menü öffnen`, `Datei öffnen`, `Aktualisieren`).

## Architektur

- `:app` — Anwendungsrahmen, `MonolithApp`, `MainActivity`, `IncomingIntentHandler`, `OpenWithDialog`, `TransferProgressDialog`, Material-3-Theme-Host
- `:core:model` — Gemeinsame Domänenmodelle (`VfsNode`, `VfsLocation`, `TransferProgress`, `FileCategory`, `AppSettings`)
- `:core:common` — MIME-Normalisierung (`MimeNormalizer`), Einstellungs-Persistenz (`AppSettingsStore`), lokale rotierende Diagnose (`MonolithDiagnostics`, ohne Telemetrie)
- `:core:ui` — Material-3-Themes (`Obsidian`, `Phosphor`), `MonolithDialog`, `MonolithStarMenu`, `MonolithSwitch`, `MonolithRefreshIndicator` und `MonolithHaptics`
- `:core:vfs` — Virtuelle Dateisystem-Abstraktion (`VfsProvider`), `LocalVfsProvider`, `GoogleDriveVfsProvider`, `GoogleDriveAuthManager`, `SmbVfsProvider`, `SmbConnectionStore`, `SmbNetworkDiscovery`, `SmbStreamProxy` und `FileTransferService`
- `:core:media` — `libmpv` / FFmpeg (`arm64-v8a`) JNI-Brücke (`is.xyz.mpv.MPVLib`), `MpvEngine`, `MediaPlaybackService` und `ThumbnailEngine`
- `:feature:explorer` — Datei-Explorer, Archivmanager, App-Verwaltung, hierarchische Speicheranalyse, `yt-dlp`-Medien-Downloader, Multi-Provider-KI-Chat sowie Einstellungen & Haptik
- `:feature:viewers` — Integrierte Betrachter (Texteditor, Bildbetrachter)
- `:feature:player` — `libmpv`-Video- und Audioplayer-Oberfläche

## Build

Benötigt das Android SDK (`compileSdk = 36`, `targetSdk = 36`, `minSdk = 26`, `arm64-v8a`) sowie JDK 21 (wird automatisch über Gradle Toolchains bereitgestellt).

```bash
./gradlew :app:assembleDebug
```

Release-APK bauen:

```bash
./gradlew :app:assembleRelease
```

## Drittanbieter-Komponenten

- **mpv / FFmpeg (`libmpv`, `libav*`, `libsw*`):** Eingebettet in `:core:media` (`is.xyz.mpv.MPVLib`) für Mediendekodierung und -wiedergabe.
- **youtubedl-android / yt-dlp / FFmpeg:** Genutzt in `:feature:explorer` für Mediendownloads, SponsorBlock-Filterung und Container-/Metadaten-Nachbearbeitung.
- **zip4j, Apache Commons Compress, XZ for Java, junrar:** Genutzt in `:feature:explorer` für ZIP-, 7z-, RAR- und TAR-Archive inklusive Verschlüsselung.

## Lizenz

Dieses Projekt steht unter der **GNU General Public License v3.0 (GPLv3)** — Details siehe [LICENSE](LICENSE).
