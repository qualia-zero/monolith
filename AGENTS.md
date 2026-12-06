# Monolith – Projektrichtlinien

- **Zeichensetzung in der App:** Alles außer Überschriften/Titeln und Button-Labels in der App erhält vollständige Zeichensetzung (Punkt und Komma) – das gilt insbesondere für Beschreibungen, Untertitel, Hinweistexte, Dialogtexte, Snackbars und Toasts.
- **ADB-Installation:** Wenn ein Android-Gerät per ADB angeschlossen ist (`adb devices` zeigt ein Gerät im Status `device`), nach dem Build die neue APK immer direkt auf dem Gerät installieren (`adb install -r ...`).
