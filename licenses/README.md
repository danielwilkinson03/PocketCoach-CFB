# Third-party credits and licenses

Where the credit for each outside thing in PocketCoach CFB lives.

## Fonts
The four fonts in `app/src/main/res/font/` are free under the SIL Open Font License 1.1. Their license texts are in this folder:
- Inter: `Inter-OFL.txt`
- IBM Plex Sans: `IBMPlexSans-OFL.txt`
- JetBrains Mono: `JetBrainsMono-OFL.txt`
- Oswald: `Oswald-OFL.txt`

## Game-day recordings
The bundled crowd, band and fight-song recordings in `app/src/main/assets/sounds/` are free ones only. Each file's title, author, source link and license are listed under `credits` in `app/src/main/assets/sounds/manifest.json`, and the app shows the same list on its recording credits screen ("School songs and chants"). Today the licenses are public domain, CC0 and one CC BY-SA 4.0 recording. Songs and chants the player adds on the phone stay on the phone and are never part of the repo.

## Weather (Open-Meteo)
Stadium climate averages in `engine/src/main/resources/datapack/venues.json` are built from Open-Meteo's weather archive, licensed CC BY 4.0. Credit and the list of changes: `Open-Meteo-weather-data.txt`. Stadium locations come from Open-Meteo's free geocoding.

## Teams, rosters, schedules, results and logos (ESPN)
Teams, ratings inputs, rosters, schedules, bowls, NFL teams, logos and the Historic Moments play-by-play come from ESPN's free public endpoints (`tools/datapack/fetch_*.py`). Real school logos are used for now by the owner's decision while the build stays on his phone; licensing must be revisited before any public release (see `CLAUDE.md`).

## Program history and future schedules (Wikipedia)
Rivalry series records, trophy holders, program history (as of August 2026) and future non-conference schedules are facts taken from Wikipedia articles, whose text is licensed CC BY-SA 4.0. Only facts are stored in the data pack, no article text. The app's Trophies and history screen credits Wikipedia.
