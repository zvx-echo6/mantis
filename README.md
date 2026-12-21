<p align="center">
  <img src=".github/mantis.svg" alt="MANTIS" width="160"/><br/>
  <sub>Independent client for Meshtastic® radios</sub>
</p>

# MANTIS

**Meshtastic Android Now Tolerates iOS, Somehow**

MANTIS brings the shared [Meshtastic® Android](https://github.com/meshtastic/Meshtastic-Android) interface to iPhone. It uses Kotlin Multiplatform and Compose Multiplatform for the app shell, navigation, messaging, maps, settings and radio logic. The iOS app hosts Compose in UIKit.

## Development

Work on a feature branch from `dev`. The `upstream` branch tracks the original project's main branch. The `main` branch is reserved for stable releases.

The project uses the checked-in Kotlin Toolchain wrapper. On an Apple silicon Mac with Xcode and an iOS simulator runtime, run these checks from the repository root.

```sh
scripts/ios/validate.sh kotlin
scripts/ios/validate.sh simulator
scripts/ios/validate.sh native-tests
scripts/ios/validate.sh device
```

To try the shared interface without a radio, use **Demo Mode** in the connection list. In a signed Release build, tap **Settings → Version** five times in quick succession to unlock it for the current session. The simulator test uses the seeded showcase scenario with the Debug-only launch argument **-MANTISDemo**.

The unsigned device build cannot be installed on an iPhone. A signed device build still needs separate checks for pairing, radio traffic and background restoration.

For other targets see the [developer guide](docs/en/developer.md). Use your own service configuration. Keep credentials, profiles and signing keys out of the working tree.

## Attribution and licensing

Modified for MANTIS beginning December 20, 2026. The original authors and contributors are credited in the full Git history. See the [license](LICENSE), in-app third-party notices and [upstream contribution and rebranding guidance](CONTRIBUTING.md#forks-and-rebrands). Recipients of a build must receive access to the corresponding source for that version under GPL-3.0-or-later. This software comes without warranty.

Meshtastic® is a registered trademark of Meshtastic LLC. MANTIS is an independent project and is not affiliated with or endorsed by the Meshtastic project.

Copyright 2025-2026, Meshtastic LLC. GPL-3.0 license
