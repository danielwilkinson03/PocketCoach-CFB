# Season loop and coaching career

Status: **AGREED** (Daniel, Dec 5 2026). Details not listed under Decisions were Claude's proposal and can still be tuned during building.

## Game modes
- **Career mode** (decided): start as an OC or DC at a low-prestige school. Earn better jobs by winning.
- **Pick any job** (decided): choose any team and role (OC, DC, HC) from the start. Job offers still arrive later.
- Both modes share the same season engine; only the starting point differs.

## The yearly calendar
1. **Coaching carousel** (right after the season): firings, job offers, accept/decline.
2. **Transfer portal**: players leave and arrive.
3. **National Signing Day**: recruiting classes are finalized (recruiting design lives in its own doc).
4. **Spring practice / summer**: player progression, set starting depth chart.
5. **Regular season**: 12 games, one per week, plus bye weeks.
6. **Conference championship games** (when the playoff setting keeps them).
7. **Playoff and bowls.**
8. Season review (grades, goals met, awards), then back to step 1.

Offseason depth (decided): **full calendar from the start**. Every phase above is its own screen with real choices: carousel (offers, hiring), portal (pursue and keep players), Signing Day (final recruiting battles), and spring practice (position battles, player growth focus, spring game).

## The weekly loop (in season)
1. **Week hub**: opponent preview, injuries, news, current ranking.
2. **Practice and depth chart** (designed in its own doc).
3. **Game day**: play the game calling plays for your side, or sim it.
4. **Results**: scores around the country, updated Top 25, standings, hot seat change.

## Press conferences and storylines
- Short and optional, so they never get in the way of football: preseason media days (1 question) and a post-game presser (2 questions), each answered with one tap or skipped with no effect.
- Answers have real effects: team chemistry, player morale, recruiting interest, reputation and hot seat. Guarantees and boasts are promises settled by the next game. Trash talk fires up the next opponent.
- Up to 3 player storylines at a time (breakout, Heisman watch, injury comeback, homecoming, transfer rumors, Senior Day). Some ask for a one-tap decision; left alone for a week, the hands-off choice is taken.

## Roles
| | OC | DC | HC |
|---|---|---|---|
| Calls plays | Offense | Defense | Offense, defense, both, or neither (choice per game) |
| Depth chart | Offense | Defense | Both |
| Recruiting | Helps on offensive positions | Helps on defensive positions | Runs the whole board |
| Hires staff | No | No | Hires OC and DC |
| Judged on | Offense ranking, points, QB growth | Defense ranking, points allowed, turnovers | Wins, rivals, playoff/bowl, recruiting |
| Boss | Head coach | Head coach | Athletic director |

The side you don't control is run by an AI coordinator with its own ratings and scheme.

## Job security
- Each season the boss sets **2-3 goals** sized to the program (e.g. "win 8 games", "beat our rival", "top-30 offense").
- A **hot seat meter** moves with results during the season and with goals at season end.
- Missing goals two years in a row puts you at real risk of being fired. If fired, you get offers from weaker programs.
- **Difficulty setting** (decided): Relaxed / Normal / Ruthless / Firing off.

## Moving up and moving schools
- **Reputation** score grows with wins, titles, unit rankings and player development.
- After the season, schools with openings send offers based on reputation vs. school prestige.
- Coordinators who perform well get HC offers. HCs can be offered bigger jobs.
- As HC, your coordinators may leave for HC jobs elsewhere; you hire replacements from a pool of AI coaches (ratings, scheme, salary vs. staff budget).

## Facilities

Approved December 2026. Each school has five facility areas, each with a level (1 to 5 stars) and a condition that wears down 5-9% a year (rivals keep building, so standing still means slipping):

| Area | What it does |
|---|---|
| Weight room | +1 offseason growth at level 4, +2 at level 5; fewer game injuries |
| Training room | Fewer practice injuries; injured players can heal a week early (level 3+) |
| Indoor practice facility | More growth from weekly practice (0.95x at level 1 to 1.15x at level 5) |
| Football building | Weighs most in the facilities grade recruits see; official visits go better |
| Stadium | More yearly donations; better game-day visits; louder home crowd (for the crowd model) |

- Starting levels come from the data pack's facilities grade, so real programs start where they really are. Your grade (1-99, shown as a letter and a national rank) replaces the data pack grade for the Facilities recruiting motive.
- Money: a facilities fund fed by yearly donations (school size, last season's wins, stadium size) plus one donor campaign a year (bigger with reputation, winning and a ranking). Upgrades cost level x a per-area price ($3M to $18M per step at Power 4 schools, about half at smaller programs). Renovations restore condition for a fraction of that.
- Projects open when the next season starts; stadium upgrades take two offseasons. One project per area at a time. A worn-out area (under 40%) works like one level lower.
- Only the head coach spends. As OC or DC the athletic director does it each summer (fix the most worn area, then upgrade what recruits care about most). The head coach can also hand it to the AD.
- Facilities belong to the school: taking a new job means that school's facilities and fund.

## Conferences, rankings, postseason
- Conferences and schedules come from the data folder (real 2026 alignments now, swappable for fictional data if licensing requires).
- **Top 25 poll** each week that behaves like the real AP poll (preseason hype, big drops after losses).
- **Playoff committee ranking** from late season, used to pick the playoff field.
- **Playoff size is a setting**: 12 teams (the real 2026 format) or 24 teams (the announced format from 2027, with no conference title games), plus 4 for a classic feel. Default follows the real-world format for the season year.
- Teams that miss the playoff but have 6+ wins go to bowls.

## Dynasty
- Unlimited seasons. Players graduate, leave for the pros or transfer; new recruits arrive.
- Career history screen: record by year, titles, jobs held, players sent to the pros.

## Decisions
- [x] Career start: **both modes** (Daniel, Dec 5 2026).
- [x] Offseason depth: **full calendar from the start** (Daniel, Dec 5 2026).
- [x] Firing: **on, with a difficulty setting** (Daniel, Dec 5 2026).
