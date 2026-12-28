# Security Policy

Do not post private prayer history, coordinates, imported audio, signing keys, or unreviewed logs in public issues.

To report a security vulnerability privately, use [GitHub private vulnerability reporting](https://github.com/sal0-h/hayya-alal-salah/security/advisories/new). Reports remain private while investigated; please do not publish exploit details in public issues.

When reporting, include the commit or build version, Android version, affected component, and a minimal synthetic reproduction.

Key security boundaries for this app include:
- No runtime `INTERNET` permission or telemetry.
- Validation of user-imported audio files.
- Exported component restrictions and `PendingIntent` identity.
- Minimal data in Direct Boot device-protected storage.
- Reliable local data deletion and Prayer Focus emergency bypass.
