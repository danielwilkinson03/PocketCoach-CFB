# PocketCoach CFB
A college football coaching sim for Android phones. The player runs full seasons as the offensive coordinator, defensive coordinator, or head coach of a college team: offseason recruiting, weekly practice and depth chart, and in-game play calling. Goal: a polished app ready for public distribution.


## Tech stack
- Native Android app in Kotlin with Jetpack Compose (UI). Game rules live in a plain-Kotlin `:engine` module with no Android code, so they can be tested anywhere.
- Gradle 8.14.3 (wrapper), Android Gradle Plugin 8.9.1, Kotlin 2.1.20, compileSdk/targetSdk 35, minSdk 26. Java 17.
- Saves: kotlinx.serialization JSON in the app's private storage, 5 save slots (`SaveStore`, `SaveCodec`). A game in progress is saved as its list of inputs and replayed on load (`GameSim.replay`).
- Sound: crowd and band are synthesized on the phone (`Sound.kt`); there are no audio files.

## Commands
- Engine tests (works in the cloud sandbox, no Android SDK needed): `./gradlew -PengineOnly=true :engine:test`
- Full tests + debug APK (needs the Android SDK): `./gradlew :engine:test :app:assembleDebug`
- Screenshots of game screens (Paparazzi, needs the Android SDK): `./gradlew :app:recordPaparazziDebug`. CI pushes the images to the `ci-screenshots` branch, one folder per branch name, so they can be viewed with `git fetch origin ci-screenshots`.
- The cloud sandbox cannot download the Android SDK (Google's download host is blocked), so APKs are built by GitHub Actions (`.github/workflows/android.yml`) on every push. Check the result with `gh api repos/danielwilkinson03/PocketCoach-CFB/commits/<sha>/check-runs`.
- APK output: `app/build/outputs/apk/debug/app-debug.apk`. Every push to `main` also publishes it as the GitHub release `latest-debug` (file `PocketCoachCFB-debug.apk`).
- Run tests before every commit: at least the engine tests locally, and wait for the GitHub build to pass before merging.
- Refresh real-world data (teams, ratings, rosters, schedules, bowls, logos) from ESPN's free public endpoints (plus stadium locations and climate from Open-Meteo's free geocoding and weather archive): push any commit to a branch named `data-refresh/<anything>`; the `data-refresh.yml` workflow runs `tools/datapack/fetch_espn.py` and `fetch_venues.py` (stadiums and climate; put `[venues-only]` in the commit message to refresh just those) and commits the raw snapshot to `tools/datapack/raw/` on that branch. Then fetch that branch and run `python3 tools/datapack/build_datapack.py tools/datapack/raw` locally to rewrite the data pack, run the engine tests, and commit the pack (not the raw snapshot) on your feature branch.
- Historic Moments data: the famous games are listed by hand in `tools/datapack/historic_games.json` (teams, season, which drive, hand-set team ratings and stars). Push any commit to a branch named `data-refresh/historic-<anything>`; the same workflow then runs `tools/datapack/fetch_historic.py` and commits the ESPN snapshot to `tools/datapack/raw/historic/`. Fetch that branch and run `python3 tools/datapack/build_historic.py <path to raw/historic>` to rewrite `datapack/historic.json`, then run the engine tests.
- Debug signing: if the repository secret `DEBUG_KEYSTORE_B64` is set (base64 of a debug.keystore with the standard "android" passwords), CI signs every debug build with it, so new APKs install over the old app and keep saves. The key lives only on the owner's laptop and in that secret, never in the repo.
- Install to device: from a local session on the owner's laptop, download the `latest-debug` release APK (`gh release download latest-debug -R danielwilkinson03/PocketCoach-CFB`) and run `adb install -r PocketCoachCFB-debug.apk` with the Pixel 9 Pro connected.

## Layout
- `CLAUDE.md`: this file.
- `docs/design/`: agreed game design decisions, one file per area. `world-data.md` covers teams, players, ratings and the data source. `look-and-feel.md` is the visual style guide ("Saturday Broadcast"): follow it for every screen. `season-and-career.md` covers the season calendar, roles, job security and career. `weekly-practice-and-depth-chart.md` covers the week between games (practice, game plan, depth chart, morale). `recruiting.md` covers recruiting, the transfer portal, NIL bidding and scouting. `game-day-play-calling.md` covers games: play modes, the play-call screen, reading the defense, how plays are decided, clock and in-game roles.
- `docs/build-status.md`: what the current build includes, what is stubbed, and what to build next.
- `engine/`: game rules in plain Kotlin.
  - `engine/src/main/resources/datapack/`: THE data folder for everything real: `teams.json` (schools, conferences, colors, EA-style ratings built from ESPN FPI, NIL budgets), `schedule.json` (real season schedule, title-game sites), `rosters.json` (real rosters), `bowls.json` (real bowls and playoff sites), `venues.json` (real stadiums: roof, turf, elevation, time zone, biggest crowd, and monthly local climate from Open-Meteo, CC BY 4.0, see `licenses/`), `nfl.json` (the 32 NFL teams for the draft and pro careers, hand-made), `historic.json` (Historic Moments: famous games with the real situation, players and drive), `logos/`. Nothing else may hard-code school data.
  - `model/` players, ratings, teams. `data/` data-pack loader, roster and name generation.
  - `sim/` one game: `Playbook` (formations, ~40 plays with routes, 18 defenses), `PlayResolver` (decides each snap player by player), `Choreographer` (physics-based player movement for the dot animation), `PlayArt` (play diagrams for the call screen), `GameSim` (clock, downs, scoring, kicks, overtime, who calls what, halftime changes, input log for mid-game saves), `AiCoach` (computer play calling, disguises, 4th downs), `Look` (pre-snap looks and tendencies), `Tendencies` (tracks the user's play calls, computer coordinators learn from them, film carried between games, self-scout report), `Conditions` (game-day weather and its effects), `StadiumPulse` (home crowd noise, false starts, silent count).
  - `season/` career state (`Career` is the whole save), `SeasonEngine` (weeks, rankings, review, offseason calendar), `Schedule` (real schedule, rivalries), `GameDay` (weather, kickoff and crowd for a scheduled game), `Postseason` (real playoff formats by year, title games, bowls), `Recruiting` (board, hours, motives, NIL, portal, signing days), `Staff` (coordinators, hiring, budget), `Facilities` (facility levels, fund, upgrades and their effects), `Pros` (NFL draft board, draft night, simulated pro careers, alumni coaches and donors), `WeekPlanner` (practice, game plan, depth chart, locker room), `Goals`, `Jobs`, `News` (news stories after every week and the readable weekly preview show "Saturday Countdown"), `Media` (press conferences and player storylines).
  - `exhibition/` standalone games outside a career: `Exhibition` (pick any two teams, scenario challenges that start from a late-game situation via `GameStart`, and the `ExhibitionSave` kept in its own file `exhibition.json`, separate from career saves), `Historic` (Historic Moments from `historic.json`, the daily moment), `CallGrader` (grades a late-game call by simulating the rest of the game for it and every other concept).
  - `clinic/` the coach's clinic tutorial: `ClinicLessons` (all lesson text and quizzes, plain data), `Clinic` (lesson model, field pictures from the real alignment rules, film-room drills built on `AiCoach.disguise`).
  - `save/SaveCodec.kt`: save format version and migrations. Old save fixtures live in `engine/src/test/resources/saves/`.
- `app/`: the Android app. `AppViewModel` (navigation and game state), `ui/` screens (`PlayCall.kt` is the play-art carousel, `RecruitScreens.kt`, `OffseasonScreens.kt`, `ProScreens.kt` for draft night and pro careers, `ClinicScreens.kt`, `NewsScreens.kt` for the news section and preview show, `MediaScreens.kt` press conference and storylines, `ExhibitionScreens.kt` for exhibitions and scenarios, `HistoricScreens.kt` for Historic Moments), `ClinicProgress` (finished lessons, kept outside save slots), `Haptics` (vibration patterns), `Sound` (crowd and band), `SaveStore` (save slots, backup file export/import), `AppPrefs` (phone-wide settings: text size and colorblind mode, read through `ui/Theme.kt` `A11y`). Android Auto Backup rules for saves are in `app/src/main/res/xml/` (`backup_rules.xml` for Android 8-11, `data_extraction_rules.xml` for 12+): keep new save or settings files inside them. Fonts in `app/src/main/res/font/` with licenses in `licenses/`.
- `tools/datapack/`: scripts that fetch the real-world snapshot and build the data pack.

## Rules
- Target device is an Android phone (Pixel 9 Pro): touch input, portrait (upright) only. Lock the app to portrait orientation, and every screen must be usable one-handed without a keyboard.
- Every change must build and install as an APK before it is called done.
- Keep all real team names, school names, colors, logos and rosters in the one data folder (not hard-coded in game logic), so they can be swapped for fictional ones if licensing requires it before public release.
- Real school logos are allowed for now (owner's decision, December 2026: the build stays on his phone). Before any public release, licensing must be revisited and the data folder swapped if needed.
- Data sources must stay free.
- Every new player-facing feature or rule change gets a coach's clinic lesson (or an edit to an existing one) in `engine/.../clinic/ClinicLessons.kt` in the same PR. Give new lessons a new id; never rename an id.
- Saved games must survive app updates: when the save format changes, include a migration and a test that loads an old save.
- Never commit secrets, API keys, keystores, or passwords. Use environment variables, and keep signing keys out of the repo.

## Keeping this file current
- When a change alters commands, layout, or rules, update this file in the same commit/PR.
- Delete lines that reference files or commands that no longer exist.

## Owner
- Owner (Daniel) is not a developer. After any build or test, summarize in plain English: what ran, whether it passed, and anything he must check himself on the phone.
