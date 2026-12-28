# How plays move (December 2026 rebuild)

Until December 2026 the game rolled the result of a play first and then drew dots to match it. Now it's the other way
round: all 22 players move with their own job, and the result is whatever happens. The code is
`engine/.../sim/SnapEngine.kt` (the live snap), `Motion.kt` (paths and drawing helpers) and `PlayResolver.kt` (turns the
play call, the defensive call and the ratings into jobs before the snap, and the outcome into a play result after it).

## The rules of movement
- **Legs.** Twenty steps a second. Everyone has a top speed and an acceleration from his ratings, acceleration fades near
  top speed, and changing direction costs speed. Routes round off, pursuit overruns, nobody turns on a dime.
- **Eyes.** Defenders see things late. A man defender reacts to where the receiver was a beat ago, so a sharp break opens a
  window. Play action, options and counters work by giving linebackers a wrong first read.
- **Coverage.** Zone defenders drop to a landmark, pass receivers along and break on the throw. If the play drags past about 2.7 seconds they "plaster": each takes the nearest man nobody else has. Man defenders press or
  backpedal, then run in the hip pocket. Traffic from crossing routes slows them.
- **Quarterback.** He works through his reads as routes come open, feels the rush, slides in the pocket, throws it away,
  scrambles or gets sacked. The ball is thrown to where the receiver will be, with a real miss distance.
- **Blocking.** Blockers lock on, are pushed, and get beaten. On runs each man has a target.
- **Edge defense.** On wide runs and options one defender always keeps the edge. If he's walled off, the corner replaces
  him. On a speed option the end man is left alone and has to choose the quarterback or the pitch.
- **Running and tackling.** The runner looks for the least crowded path. Tacklers run to where he will be. A tackle is
  tried only when a defender is really there, and can be missed.

The call matters because players start in different places with different jobs. Only a small extra nudge
(`SCHEME_EDGE`, `DESIGN_EDGE` in `PlayResolver`) is added for the matchup, game plan, repeat calls and film study.

## What it is measured against
Published averages (NFL Next Gen Stats season tables for 2022 on, and published tracking research; college box scores for
the game totals):

| Measure | Real |
|---|---|
| Snap to throw | about 2.8 s (NFL; college quick game is faster) |
| Yards between receiver and nearest defender when the ball arrives | about 3.0 |
| Yards after the catch | about 4.7 |
| Average air yards per throw | about 7.9 |
| Catch rate by route | screen 90%, flat 80%, slant 67%, out 67%, dig 62%, post 51%, corner 45%, go 34% |
| Receiver depth after 1.5 s, free / pressed | 3.4 / 2.7 yards |
| Runner behind the line | about 2.8 s |

FBS per-game averages (points, plays, yards, sacks, turnovers, red zone) are checked by `SimRealismTest`.
Single snaps are measured by `SnapMeasure` (`table`, `designs`, `one`, `film`, `runs`, `passes`, `talent`, `edge`).

## Sources and licenses
Only published averages and coaching descriptions were used, as facts to compare with. No tracking dataset is in this
repo or was used to build it: StatsBomb's open American football data forbids commercial use of the data or anything
derived from it, and no clear license was found for the NFL Big Data Bowl files. Do not add either without a license check.
- Next Gen Stats averages: nflverse data tables.
- Tackling: arXiv 2403.14769. Pass rush: arXiv 2305.10262.
