# PocketCoach CFB
A college football coaching sim for Android phones. The player runs full seasons as the offensive coordinator, defensive coordinator, or head coach of a college team: offseason recruiting, weekly practice and depth chart, and in-game play calling. Goal: a polished app ready for public distribution.


## Tech stack
- Native Android app in Kotlin with Jetpack Compose (UI). Game rules live in a plain-Kotlin `:engine` module with no Android code, so they can be tested anywhere.
- Gradle 8.14.3 (wrapper), Android Gradle Plugin 8.9.1, Kotlin 2.1.20, compileSdk/targetSdk 35, minSdk 26. Java 17.
- Saves: kotlinx.serialization JSON in the app's private storage (`SaveStore`, `SaveCodec`).

## Commands
- Engine tests (works in the cloud sandbox, no Android SDK needed): `./gradlew -PengineOnly=true :engine:test`
- Full tests + debug APK (needs the Android SDK): `./gradlew :engine:test :app:assembleDebug`
- Screenshots of game screens (Paparazzi, needs the Android SDK): `./gradlew :app:recordPaparazziDebug`. CI pushes the images to the `ci-screenshots` branch, one folder per branch name, so they can be viewed with `git fetch origin ci-screenshots`.
- The cloud sandbox cannot download the Android SDK (Google's download host is blocked), so APKs are built by GitHub Actions (`.github/workflows/android.yml`) on every push. Check the result with `gh api repos/danielwilkinson03/PocketCoach-CFB/commits/<sha>/check-runs`.
- APK output: `app/build/outputs/apk/debug/app-debug.apk`. Every push to `main` also publishes it as the GitHub release `latest-debug` (file `PocketCoachCFB-debug.apk`).
- Run tests before every commit: at least the engine tests locally, and wait for the GitHub build to pass before merging.
- Install to device: from a local session on the owner's laptop, download the `latest-debug` release APK (`gh release download latest-debug -R danielwilkinson03/PocketCoach-CFB`) and run `adb install -r PocketCoachCFB-debug.apk` with the Pixel 9 Pro connected.

## Layout
- `CLAUDE.md`: this file.
- `docs/design/`: agreed game design decisions, one file per area. `world-data.md` covers teams, players, ratings and the data source. `look-and-feel.md` is the visual style guide ("Saturday Broadcast"): follow it for every screen. `season-and-career.md` covers the season calendar, roles, job security and career. `weekly-practice-and-depth-chart.md` covers the week between games (practice, game plan, depth chart, morale). `recruiting.md` covers recruiting, the transfer portal, NIL bidding and scouting. `game-day-play-calling.md` covers games: play modes, the play-call screen, reading the defense, how plays are decided, clock and in-game roles.
- `docs/build-status.md`: what the current build includes, what is stubbed, and what to build next.
- `engine/`: game rules in plain Kotlin.
  - `engine/src/main/resources/datapack/teams.json`: THE data folder for real school names, nicknames, conferences and colors. Nothing else may hard-code school data.
  - `model/` players, ratings, teams. `data/` data-pack loader, roster and name generation.
  - `sim/` one game: `PlayResolver` (decides each snap player by player and builds the dot animation), `GameSim` (clock, downs, scoring, kicks, overtime, who calls what), `AiCoach` (computer play calling, disguises, 4th downs), `Look` (pre-snap looks and tendencies).
  - `season/` career state (`Career` is the whole save), `SeasonEngine` (weeks, rankings, review, offseason), `Schedule`, `Postseason`, `WeekPlanner` (practice, game plan, depth chart, locker room), `Goals`, `Jobs`.
  - `save/SaveCodec.kt`: save format version and migrations. Old save fixtures live in `engine/src/test/resources/saves/`.
- `app/`: the Android app. `AppViewModel` (navigation and game state), `ui/` screens, `Haptics` (vibration patterns), `SaveStore` (autosave file). Fonts in `app/src/main/res/font/` with licenses in `licenses/`.

## Rules
- Target device is an Android phone (Pixel 9 Pro): touch input, portrait (upright) only. Lock the app to portrait orientation, and every screen must be usable one-handed without a keyboard.
- Every change must build and install as an APK before it is called done.
- Keep all real team names, school names, colors and logos in one data folder (not hard-coded in game logic), so they can be swapped for fictional ones if licensing requires it before public release.
- Do not add real school logos or trademarked artwork to the repo until the owner confirms licensing.
- Saved games must survive app updates: when the save format changes, include a migration and a test that loads an old save.
- Never commit secrets, API keys, keystores, or passwords. Use environment variables, and keep signing keys out of the repo.

## Keeping this file current
- When a change alters commands, layout, or rules, update this file in the same commit/PR.
- Delete lines that reference files or commands that no longer exist.

## Owner
- Owner (Daniel) is not a developer. After any build or test, summarize in plain English: what ran, whether it passed, and anything he must check himself on the phone.
