# PocketCoach CFB
A college football coaching sim for Android phones. The player runs full seasons as the offensive coordinator, defensive coordinator, or head coach of a college team: offseason recruiting, weekly practice and depth chart, and in-game play calling. Goal: a polished app ready for public distribution.

<!-- Starter file: the repo has no code yet. Expand Commands and Layout after the first real build. -->

## Commands
- Install: not set up yet (no code, tech stack not chosen) <!-- verify after first build -->
- Build: not set up yet
- Test: not set up yet. Once a test command exists, run it before every commit.
- Run / install to device: build an APK, then install it on the owner's Pixel 9 Pro with `adb install -r <apk>` from a local session on the owner's laptop.

## Layout
- `CLAUDE.md`: this file.
- `docs/design/`: agreed game design decisions, one file per area. `world-data.md` covers teams, players, ratings and the data source. `look-and-feel.md` is the visual style guide ("Saturday Broadcast"): follow it for every screen. `season-and-career.md` covers the season calendar, roles, job security and career. `weekly-practice-and-depth-chart.md` covers the week between games (practice, game plan, depth chart, morale). `recruiting.md` covers recruiting, the transfer portal, NIL bidding and scouting. `game-day-play-calling.md` covers games: play modes, the play-call screen, reading the defense, how plays are decided, clock and in-game roles.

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
