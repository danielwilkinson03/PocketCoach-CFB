# Third-party credits and licenses

Where the credit for each outside thing in PocketCoach CFB lives.

## Fonts
The four fonts in `app/src/main/res/font/` are free under the SIL Open Font License 1.1. Their license texts are in this folder:
- Inter: `Inter-OFL.txt`
- IBM Plex Sans: `IBMPlexSans-OFL.txt`
- JetBrains Mono: `JetBrainsMono-OFL.txt`
- Oswald: `Oswald-OFL.txt`

## Weather (Open-Meteo)
Stadium climate averages in `engine/src/main/resources/datapack/venues.json` are built from Open-Meteo's weather archive, licensed CC BY 4.0. Credit and the list of changes: `Open-Meteo-weather-data.txt`. Stadium locations come from Open-Meteo's free geocoding.

## Teams, rosters, schedules, results and logos (ESPN)
Teams, ratings inputs, rosters, schedules, bowls, NFL teams, logos and the Historic Moments play-by-play come from ESPN's free public endpoints (`tools/datapack/fetch_*.py`). Real school logos are used for now by the owner's decision while the build stays on his phone; licensing must be revisited before any public release (see `CLAUDE.md`).

## Program history and future schedules (Wikipedia)
Rivalry series records, trophy holders, program history (as of August 2026) and future non-conference schedules are facts taken from Wikipedia articles, whose text is licensed CC BY-SA 4.0. Only facts are stored in the data pack, no article text. The app's Trophies and history screen credits Wikipedia.
