# Build status

What the current test build includes, what is simplified or stubbed, and what comes next.
Update this file whenever a feature lands or a stub is replaced.

## Version 0.1 (first playable build, December 2026)

### Working
- **New career**: Pick any job (any of the 137 FBS teams, as OC, DC or HC) or Career mode (pick one of four low-prestige coordinator jobs). Job security setting: Relaxed, Normal, Ruthless, Firing off.
- **Week hub**: opponent card, the four tiles (Practice, Game plan, Depth chart, Locker room) each with "Let staff handle it", Play game button, season goals with progress, hot seat meter, news and upsets around the country.
- **Practice**: Light / Normal / Hard / Rest per position group per day (Mon-Thu), focus of the week, rest individual players, energy preview. As OC/DC the head coach sets intensity (role limit).
- **Game plan**: scouting report built from the opponent's real tendencies; pick up to 3 points for small in-game bonuses.
- **Depth chart**: reorder with up/down arrows, Best lineup button, injury and fatigue warnings. OC/DC only edit their side.
- **Locker room**: team chemistry meter, position-group chemistry, at most one event per week with 2-3 one-tap choices, morale faces.
- **Game day**: Full game / Key moments / Quick sim. HC chooses to call offense, defense, both or neither. Broadcast score bar, real-time game clock and play clock (delay of game when it hits zero), 8 offense concept buttons with optional aim and tempo, "More" picks a formation, 6-7 defense calls. The field shows the defense's real pre-snap look (safeties, box count, press, blitz walk-ups, corner shading) with disguises; as DC you read the offense's formation. Every play is simulated player by player and shown as moving dots that are the real result. Staff advice in your ear. HC makes 4th-down and two-point decisions and calls timeouts. Pause hides the field and menus. College overtime rules.
- **Season**: 12-game schedule (non-conference first, then conference), other games simulated each week, weekly Top 25, conference standings, conference title games, 12-team playoff with straight seeding, bowls.
- **Season review and offseason**: goals graded, hot seat, firing by difficulty, reputation, job offers (stay or move, coordinators can get HC offers), graduation, early departures, player growth, staff-signed freshman class, prestige changes, next season.
- **Saves**: autosave after every change; save format version 1 with a migration framework and a test that loads a version 1 save.
- **Vibration**: taps, snap, hits/sacks, touchdowns, turnovers, kicks, play-clock heartbeat (rich haptics on Pixel).

### Simplified or not built yet
- Recruiting board, transfer portal, NIL bidding and scouting: staff handle these automatically (stub screens in the offseason).
- Sound (crowd and band): not in this build.
- No bye weeks in the regular season. Rivalry games are not marked.
- Depth chart uses arrows instead of drag-and-drop.
- Aim is set before tapping the play (one tap calls it) rather than after.
- A game in progress is not saved if the app is closed mid-game (the week can be replayed).
- HC can't switch who calls plays at halftime yet. OC can't suggest on 4th down yet.
- Playoff size setting (4 / 24 teams) not built; 12-team format only.
- Team data is a hand-built 2026 placeholder (names, conferences, colors approximated). Refresh from CollegeFootballData.com before release.
- Coaching staff hiring (HC hires OC/DC) is not built; staff rating is set from program prestige.
