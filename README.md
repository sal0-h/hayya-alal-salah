# Hayya ‘ala-s-Salah · حي على الصلاة

A free, offline Android app for prayer times, prayer tracking, Fajr wake-up alarms, and Prayer Focus.

Built with Kotlin and Jetpack Compose for Android 8.0+ with no Internet permission, accounts, ads, or analytics.

## Features

- **Prayer times** — 15 calculation methods powered by Adhan and PrayTimes, Shafi'i and Hanafi Asr, custom minute offsets, Umm al-Qura Hijri dates with manual adjustment, and high-latitude / polar support.
- **Offline location & Qibla** — Search a bundled world city database, enter coordinates manually, or refresh with foreground GPS (no background tracking). Includes a live Qibla compass and numeric bearing.
- **Prayer tracking** — Record prayers explicitly as on time, made up, missed, or excused, with daily history, streaks, monthly summaries, and Pause mode for excused days. Unlogged prayers are never assumed missed.
- **Alerts & Fajr alarm** — Per-prayer notifications or Adhan audio (bundled recordings or your own local audio files), optional pre/post reminders, and a Fajr wake-up alarm with an arithmetic challenge and hold-to-stop escape.
- **Prayer Focus** — Optional app blocking during active prayer windows until you log the prayer or hold the emergency bypass. Uses Android Accessibility package/window metadata only — it never reads screen contents, keystrokes, or notifications.
- **Languages & accessibility** — English, Arabic (RTL), Russian, and Azerbaijani, with light/dark/system themes, color palettes, reduced-motion support, and 200% system text scaling.

## Privacy

Hayya ‘ala-s-Salah declares no runtime `INTERNET` permission and connects to no servers. Your location, prayer records, pause dates, settings, and imported audio stay in local app storage on your device and are excluded from cloud backup.

Export and sync are not built yet, so uninstalling the app or clearing storage removes local data. See [PRIVACY.md](PRIVACY.md) for details.

## Building from source

Requires JDK 21 and Android SDK 37 (see [docs/TOOLCHAIN.md](docs/TOOLCHAIN.md) for pinned versions).

```sh
./gradlew :app:assembleDebug
```

Debug builds use the `org.hayya.salah.dev` package ID so they install side-by-side cleanly.

To run unit tests, Android lint, and the offline manifest check:

```sh
./gradlew :core:test :praytimes:test :app:lintDebug
python3 scripts/check_manifest.py
```

## Documentation

- [Privacy policy](PRIVACY.md)
- [Contributing](CONTRIBUTING.md)
- [Security](SECURITY.md)
- [Architecture](docs/ARCHITECTURE.md)
- [Third-party notices](THIRD_PARTY_NOTICES.md)

## License

Original code is licensed under [GPL-3.0-or-later](LICENSE). Bundled libraries, geographic data, fonts, and Adhan recordings retain their own free licenses — see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
