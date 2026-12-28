# Project instructions

Native Android prayer-times, tracking, alarm, and Prayer Focus app written in Kotlin and Jetpack Compose.

## Core constraints
- **Offline & private**: No runtime Internet permission, backend, accounts, analytics, ads, or billing. Keep Prayer Focus metadata-only (`canRetrieveWindowContent="false"`).
- **Prayer tracking**: Explicit statuses only (`ON_TIME`, `MADE_UP`, `MISSED`, `EXCUSED`); never infer missed prayers or log automatically on alarm dismissal/bypass.
- **Engines & licensing**: Reuse the pinned Adhan + PrayTimes engines; GPL-3.0-or-later; only redistributable audio/font/data assets.
- **Languages & accessibility**: Keep `values`, `values-ar`, `values-ru`, and `values-az` strings in sync (lint treats warnings as errors). Support RTL and large system text sizes cleanly.
- **Design**: Calm, original contemporary Islamic geometry — not a cluttered card dashboard.

## Workflow & device safety
- Keep commits small, focused, and easy to review.
- `org.hayya.salah.dev` (debug build) installs side-by-side for local testing. Never wipe or reset Salman's personal `org.hayya.salah.qa` installation or upload private device data.
- GitHub Actions builds and signs upgradeable `org.hayya.salah.qa` APKs and runs the lint, core, screenshot, and API 26–37 emulator suites.
