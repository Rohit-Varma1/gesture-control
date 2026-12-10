# Gesture Control

System-level gesture navigation and interface layer for Android. Configurable screen-edge handles trigger 24 gestures, and the app adds its own quick panels, task switcher, keyboard theming, screenshot tools and unlock transitions on top of stock Android. It supports Pixel, Samsung and OnePlus/Oppo phones.

## Features

- **Edge handles:** four independently configurable left and right handles, each mapping swipes, diagonals, holds and lines across the screen to actions.
- **Quick Apps and Quick Controls:** glass panels for app shortcuts and system toggles (Wi-Fi, Bluetooth, ringer, brightness, timeout), with dozens of materials and layouts rendered in real time.
- **Visual Recents:** a custom task switcher with animated card looks and openings.
- **Keyboard theming:** designs and lighting effects drawn over Gboard, plus edge keys.
- **Screenshots:** three-finger and scrolling (long) screenshots with an editing card.
- **Unlock transitions** that start on the unlock event, and a Wear OS companion for remote debugging.

## Technical highlights

- **Privileged system access without root:** a Shizuku-backed helper runs under Android's shell identity for actions normal apps cannot perform. System APIs are reached through compile-time stubs (`system-api-stubs`).
- **GPU rendering:** a large library of AGSL runtime shaders for glass, liquid and lighting materials, tuned for frame time on real devices.
- **Reliability engineering:** accessibility-service recovery, periodic health checks, and diagnostics journals that record dropped frames and gesture timing without uploading anything.
- **OEM differences handled explicitly:** Pixel, One UI and ColorOS quirks (status bar, recents, edge Back, home double-tap) each have their own code path and tests.

## Tests

| Suite | Command |
|---|---|
| Unit tests (JUnit, 1,300+) | `./gradlew testDebugUnitTest` |
| Build | `./gradlew assembleDebug` |

## Development process

Built with AI coding agents (Claude Code and OpenAI Codex) working from my specifications. Each change was reviewed by a second model and verified on physical Pixel, Samsung and OnePlus/Oppo devices. The running development log is in [DEVELOPMENT_LOG.md](DEVELOPMENT_LOG.md).

**Stack:** Kotlin, Jetpack Compose, AGSL shaders, accessibility services, Shizuku, Wear OS.
