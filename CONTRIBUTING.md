# Contributing

Read [AGENTS.md](AGENTS.md) and [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) before making larger changes. Keep commits small, focused, and easy to review.

## Building and testing

Use the pinned JDK, Gradle, and Android SDK versions in [docs/TOOLCHAIN.md](docs/TOOLCHAIN.md). Before opening a pull request, run:

```sh
./gradlew :core:test :praytimes:test :app:lintDebug :app:assembleDebug
python3 scripts/check_manifest.py
```

Review any changes to dependency locks or `gradle/verification-metadata.xml` carefully rather than overwriting checksum mismatches blindly.

## Guidelines

- **Module boundaries**: Keep Android framework code out of `:core`, and reuse the bundled Adhan and PrayTimes engines rather than writing custom astronomy.
- **Privacy**: Do not add runtime `INTERNET` permission, accounts, telemetry, or third-party SDKs that transmit user data. Keep Prayer Focus metadata-only (`canRetrieveWindowContent="false"`).
- **Explicit tracking**: Never infer missed prayers or record a prayer automatically when an alarm or Focus overlay is dismissed.
- **Localization & accessibility**: Keep `values`, `values-ar`, `values-ru`, and `values-az` strings in sync (lint treats warnings as errors). Verify light/dark themes, RTL layout, and 200% text scaling for UI changes.
- **Licensing & device safety**: Preserve attribution and license files for third-party code, audio, fonts, and geographic data. Never commit signing keys, run destructive emulator scripts on a personal phone, or upload private user data.
