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
4b. **NFL Draft night** (late April, after spring practice): 7 rounds, 257 picks, revealed one at a time.
4c. **Summer conditioning** (June-July, after the draft): a strength focus and load per position group with real rating tradeoffs and, when pushed, summer injury risk. Then the new season starts.
5. **Regular season**: 12 games, one per week, plus bye weeks.
6. **Conference championship games** (when the playoff setting keeps them).
7. **Playoff and bowls.**
8. Season review (grades, goals met, awards), then back to step 1.

Offseason depth (decided): **full calendar from the start**. Every phase above is its own screen with real choices: carousel (offers, hiring), portal (pursue and keep players), Signing Day (final recruiting battles), and spring practice (position battles, player growth focus, spring game). The spring game is playable: the returning roster splits into two squads named for the school colors, the players in each close position battle start for opposite squads, and the better performer wins the job for next season.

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
| Hires staff | Offensive position coaches | Defensive position coaches | OC, DC and all position coaches |
| Judged on | Offense ranking, points, QB growth | Defense ranking, points allowed, turnovers | Wins, rivals, playoff/bowl, recruiting |
| Boss | Head coach | Head coach | Athletic director |

The side you don't control is run by an AI coordinator with its own ratings and scheme.

## Job security
- Each season the boss sets **2-3 goals** sized to the roster and the job (decided December 2026: realistic, and high-level jobs carry high expectations):
  - The boss projects the regular season game by game from both teams' ratings (the same numbers as the matchup panel). Each goal shows that projection.
  - **Job level** comes from school prestige: Blue-blood (85+), Contender (70+), Solid (45+), Rebuilding. Bigger jobs ask for more than the projection (blue blood +1 win, contender +0.5, solid even, rebuilding -0.5).
  - HC: win total; "make the playoff" at blue bloods and contenders projected for 9+ wins, otherwise a conference-win total; "beat our rival" when the schedule has a named rivalry (rebuilding jobs skip a rival they have under a 35% chance to beat).
  - OC / DC: win total plus points scored / allowed per game against the projection (blue blood 2 points better, contender 1, solid 0.5).
- A **hot seat meter** moves after each game by how surprising the result was (a loss as a big favorite hurts most, an upset win helps most), plus, for coordinators, their unit's points against the projection. Bigger jobs move it harder (blue blood 1.35x, rebuilding 0.8x).
- At season end it moves with goals met and missed and with wins against the projection.
- **Fan mood** (0-100, `season/Fans.kt`, Daniel's pick Dec 2026) reacts to results against expectations, rivalry games, the poll, podium quotes, hires and recruit commitments, and shows in a fan reactions feed. It feeds the hot seat only a little: +1 a week below 35, +2 below 25, -1 at 80+, and up to 3 at season end.
- Missing most goals two years in a row puts you at real risk of being fired. A first season at a new job is a honeymoon (no firing) except on Ruthless, where a blue blood can still fire you. Normal gives a rebuilding job three years; Relaxed gives three years everywhere except blue bloods (two). If fired, you get offers from weaker programs.
- **Difficulty setting** (decided): Relaxed / Normal / Ruthless / Firing off.

## Athletic director
Approved December 2026 (Daniel's pick from the second idea list). Every school has an AD with a personality (`season/AthleticDirector.kt`). Names are generated, not real people.
- **Six styles**: Win-now, Program builder, Budget hawk, Fundraiser, Spotlight seeker, Old school. Each AD also has their own patience and spending (1-99) around the style.
- **Money**: spending sets the coordinators' staff budget (about 0.88x to 1.13x) and yearly facilities donations; builders and fundraisers put more into buildings, budget hawks less.
- **Pressure**: an impatient AD makes bad results heat the hot seat faster (up to ~1.3x), a patient one slower. Good news is never shrunk.
- **Trust (0-100)**: moves with goals met and missed, the demand, meeting answers and results this AD cares about (rivalry games for fundraisers, ranked wins for spotlight seekers).
- **Meetings** (head coach only; a coordinator's boss is the head coach): preseason (the demand, then ask for 10% more budget, offer 5% savings or keep it), midseason check-in at week 7 (ask for facilities money when winning; ask for patience, take the blame or point to injuries when losing), and an end-of-season review (ask for more next year or commit to the AD's priorities). Skipping changes nothing.
- **One demand a season** by style: beat the rival, finish ranked (top 10/15/25 by job size), win a postseason game, sign a class better than the current projection, keep team chemistry up, keep coordinator pay under 90% of budget. Agree and deliver: trust +10, hot seat -6; agree and miss: trust -10, hot seat up. Pushing back costs 6 trust and needs trust 35+.
- **Job security**: trust 75+ saves a coach the goals would have fired, once per AD (never on Ruthless). Trust 10 or less with a hot seat of 70+ gets a coach fired even when goals alone wouldn't (not in a first season, never on Firing off). Trust under 25 means no contract extension while the deal still runs.
- **AD turnover**: each offseason an AD may retire (64+), leave for a bigger job after a big year, or be let go after a bad one (about 5-30%). A new AD starts at trust 50, but if your hot seat is 60+ it rises 8 (a new boss often wants their own coach).
- **Go to the president**: after the season, once per job, a head coach with reputation 60+ and AD trust 40 or less can ask the president to replace the AD. The odds rise with reputation and the last season's grade (10-85%). Win: new AD, hot seat -10. Lose: hot seat +20, trust 5.
- Job offers show the hiring school's AD and style.

## Moving up and moving schools
- **Reputation** (0-100, `season/Reputation.kt`) is what the country thinks of you now, not a running total. Each season gets a grade (0-100): job size (prestige), wins over what the program should win, record, conference title, playoff and playoff wins, national title, final ranking, goals; coordinators get ~85% of the credit. Only a national title earns above 94. Reputation moves 40% of the way up (50% down) toward the last four grades weighted 4-3-2-1, plus a legacy bonus for titles. A solid coach settles where the resume says; the 90s need titles. In-season bumps (press conferences, storylines) shrink above 50 and vanish at 90+.
- **Prestige** (5-99) drifts each offseason: 80% last year, 12% this season's national finish (on the prestige ladder), 8% long-term brand, then the order is laid halfway back onto the data pack's prestige ladder so the country keeps its real shape.
- After the season, schools with openings send offers based on reputation vs. school prestige. Head coaches reach jobs up to 12 prestige points above their reputation; coordinators up to 20.
- Coordinators who perform well get HC offers. HCs can be offered bigger jobs.
- **Job interviews** (Daniel's pick, Dec 2026; details are Claude's choices): schools interview before they offer (`season/Interviews.kt`). The athletic director interviews head coaches; the head coach interviews coordinators. Each boss has a style (win-now, long-term builder, talent first, business-minded, old school; ADs change about every six seasons) that decides which answers land. Four questions (first year, staff, recruiting, plus one), three answers each: what the boss wants (+8), what the boss dislikes (-6) and one other (+4 if liked, else 0). Your resume (50 + 0.8 x (reputation - prestige) + 0.3 x (last grade - 50), -10 if fired, -5 for a coordinator who has never been a head coach) plus answers must beat the other finalist (seeded 44-58, +6 for a long shot). One interview per school, no retakes. One long-shot interview a year above your usual range (reputation 35+). When fired, the smallest calling school offers outright. Promises carry over: each win-now answer +3 starting hot seat, each build answer -2. When the "Add an athletic director" feature lands, the AD's personality should replace the seeded AD style.
- As HC, your coordinators may leave for HC jobs elsewhere; you hire replacements from a pool of AI coaches (ratings, scheme, salary vs. staff budget).
- **Position coaches** (`season/PositionCoaches.kt`, December 2026): one per practice group (QB, RB, WR, TE, OL, DL, LB, DB, special teams), each with recruiting and development ratings and a salary from a separate position coach budget. Effects are measured against the usual level for the school (40 + prestige / 2), so a typical staff is even and computer teams need no change:
  - in-season growth for the group x (1 + 0.006 per point above or below), 0.85 to 1.15;
  - +1 offseason growth for the group when development is 10+ above the usual level;
  - recruiting interest from your actions toward prospects at those positions x (1 + 0.008 per point), 0.85 to 1.2.
  - The HC hires and fires all of them; the OC the offensive five, the DC the defensive three; special teams answers to the HC. Hiring is open all year from a pool rebuilt each offseason; a cheaper hire is always allowed. A fired coach's group gets a graduate assistant (rated 40) until a hire or the next season. After the season good ones may leave to be coordinators (more often after 9+ wins) and coaches 62+ may retire.
- **Coaching tree** (Daniel's pick, Dec 2026; `season/CoachingTree.kt`, `Career.tree`, save v13). A coordinator who coached at least part of a season on your head coaching staff joins your tree when he leaves (hired away, fired, replaced, or left behind when you change jobs). As a coordinator, your head coach goes on top as a coach you worked under. Every offseason each tree coach's team record goes on his resume, then his career moves: coordinators get head coaching jobs at smaller schools (more likely with high play calling and big seasons), 10-win head coaches can move up, head coaches with 2-3 losing seasons get fired and go back to coordinating, coaches out of work for 3 years or aged 64+ retire. Head coaches in the tree send their own assistants out as new head coaches (2nd and 3rd generation, max 60 coaches). A tree coach is the named head coach of his school in awards. As head coach, up to 2 tree coaches per side who aren't head coaches (and aren't at a bigger school in the same job) appear in the hiring pool at 10% under market. Taking a job where a tree coach already works keeps him on staff (or lets him go if it's your job).

## Contracts and buyouts
Built in `season/Contracts.kt` (save version 13, `Career.contracts`).
- **Every job has a contract**: salary ($K a year), years, a guarantee (share of the remaining salary the school pays if it fires you) and a leaving buyout (share of the remaining salary you owe to leave early; it shrinks as years run down).
- **Pay follows the real 2025 market**: top head coaches $10-13M, typical Power 4 head coaches $4-7M, Group of 5 head coaches $0.6-2.5M; Power 4 coordinators $1-3M, Group of 5 coordinators $200-600K. Set by school prestige and league, then reputation (x0.8 at 0 to x1.2 at 100). Head coaches sign 4-6 years (6 at blue bloods), coordinators 2-3.
- **Season end**: you're paid the season's salary and a year comes off. Fired: you collect the guaranteed share of what's left. A deal that runs out with a hot seat of 60+ (or a season grade under 35) is not renewed and you must find a job (not on "Firing off").
- **Extensions**: after a season graded 70+, with an expiring or last-year deal, or when a bigger school (or a head coaching job, for a coordinator) calls and the hot seat is under 50, your school offers an extension. A counter to a rival offer comes within 95% of its salary. On the carousel you choose to sign it or keep your deal when staying.
- **Negotiating**: one try per job offer: more money (+15%), more security (+1 year, +10% guaranteed) or both. Leverage = reputation vs. the school's prestige, other offers in hand, last season's grade (less when fired). Outcomes: full yes, halfway, hold firm; asking for both with weak leverage can get the offer pulled. Results are fixed per save (no reloading for a better roll).
- **Buyouts when moving**: a school at or above your current prestige (minus 5), or a head coaching job for a coordinator, pays your buyout. Taking a smaller job, you pay it out of your career earnings.
- **Job security**: years of guaranteed money buy up to 5 extra hot-seat points before a hot-seat firing (Normal and Ruthless). Missed-goal firings are unchanged.
- Career earnings show on the Career tab.

## Rival coaches and feuds
Every computer school has a named head coach (season/RivalCoaches.kt, `Career.coaches`, save v32). A head coach from your coaching tree is the rival coach at his school. Claude's choices, not yet confirmed by Daniel:
- **Personalities** (Fiery, Showman, Old school, Professor, CEO, Grinder, Players' coach) set his 4th-down boldness, how often he runs trick plays and fakes, his temper (how fast feuds start and how slowly they cool) and whether he shows mercy. Each coach starts with his school's old fixed 4th-down habit, so schools play the same as before; the style moves with him when he changes jobs.
- **Careers**: who coaches where (hiring, firing, skill) comes from the computer programs' carousel in `League` (PR 99); RivalCoaches follows it and keeps each coach's age, stops with records and how each ended, conference titles, playoff trips and national titles, so a coach hired away carries his personality and feud with him. Your coordinators hired away replace the head coach at a smaller school. Taking a job with a coach in it pushes him out (+30 feud).
- **Feud meter** 0-100 with you: rises for late scores or 4th-down tries up 21+ in the 4th quarter (both ways), upsets, last-minute wins, big blowouts, rivalry wins and bulletin-board press quotes; scaled by his temper and 1.4x in rivalries. Calling off the dogs cools it; offseasons cool it (grudge holders slower). Levels: Friendly, Cool (20), Heated (40), Bitter feud (65).
- **Extra edge**: Heated+ = his team fired up (+1 chemistry) next meeting; if he won the last one your team is fired up too. Bitter = bolder on 4th down, 1.5x trick plays, and Fiery/Showman coaches (or any at 80+) keep starters in while leading.
- Shown on the week hub's next match, pregame, the postgame handshake card, news (handshake watch, carousel) and Saturday Countdown, and the Rival coaches screen (Career tab). Your boss as a coordinator is the school's league coach.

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

## Big-game atmosphere
- **Saturday Countdown on campus**: each week the preview show goes live from the biggest game (ranked teams, rivalries, brand names, postseason). The pick is made when the week starts, announced in the news, and never changes. The show opens with a "Live from ..." segment (crowd, signs, guest picker: a real Heisman winner from the home school since 1985, else the student body president).
- **Prime time**: if the show's game has two ranked teams or is a rivalry, TV moves a regular-season kickoff to night (7:30 PM local).
- **Color-outs**: every school has one home game a season where fans wear one color. The name comes from the school's colors (Blackout, Whiteout, Orange-out...). The school picks its biggest home game at the start of the season; a head coach can move his to another home game once a season (week card).
- **Homecoming**: one mid-season home game per school, usually a conference game against the weakest visitor.
- **Effects**: home crowd starting energy +6 (show), +6 (color-out), +4 (homecoming), plus night and stadium upgrades as before (cap 95). Official visits in a home week: +10% show, +6% color-out, +4% prime time, +2% homecoming. Win on the show's stage: hot seat -2, chemistry +2. Homecoming win: alumni give 3% of yearly income (at least $25K) to the facilities fund; loss: hot seat +1. Color-out win: chemistry +1.
- Saved in `Career.atmosphere` (save version 14). Changing these rules alters a game's crowd, so `SeasonEngine.TEAM_RULES` went to 3 (an unfinished game from older builds restarts from kickoff).

## Ticket sales and attendance

Approved December 2026 (`season/Tickets.kt`). Every stadium is its real size (the data pack's biggest crowd at that venue).
- Season tickets are sold when the season starts: program brand, last season's record, your reputation, stadium facility level and the ticket price. They are the floor for every home crowd.
- Each home game sells walk-up tickets: brand, how the team is doing (after two games), home and visitor rankings, rivalry games, the visitor's brand, night kickoffs, late-season games and weather (rain, downpour, snow, bitter cold, extreme heat). Weak or FCS opponents draw fewer fans. Neutral sites and bowls draw on both fan bases.
- The crowd changes stadium pulse: a sellout adds a little noise, a stadium under 85% full gets quieter (about 4 points of pulse per 10% empty). Games in progress from before this feature keep their old crowd (`LiveGameLog.gate`).
- Money: attendance x the average ticket price (about $22 + 0.7 x brand, 60% of that outside the Power 4). The athletic department puts 15% of each home gate into the facilities fund, with a news line after the game.
- Price: Fan friendly (0.8x price, fuller stadium), Standard, Premium (1.25x price, emptier). Only the head coach sets it (Ticket office on the Facilities screen); coordinators get the AD's standard price. Changing it before the first home game also changes season-ticket sales. Locked during a game in progress.

## Conferences, rankings, postseason
- Conferences and schedules come from the data folder (real 2026 alignments now, swappable for fictional data if licensing requires).
- **Top 25 poll** each week that behaves like the real AP poll (preseason hype, big drops after losses).
- **Playoff committee ranking** (`season/Committee.kt`, built Dec 2026): a top 25 separate from the poll, released the Tuesday after each of the last five regular-season weeks (Nov 3 to Dec 1 in 2026) and a final one on Selection Sunday that picks and seeds the field and orders the bowls. Clean slate every week (no preseason inertia, no prestige): wins weighted by opponent quality, losses cost less against strong teams and on the road or by 7 or fewer, capped margin, conference titles (Power 4 worth more), an eye-test term from team strength, and head-to-head between close teams. Every spot gets a short reason; the chair's comments, the "if the season ended today" bracket (highest-ranked team per league stands in as champion) and the first four out come with each release. Shown as a 25-to-1 reveal screen (home card when new) and a Playoff (CFP) view on the Rankings tab. Tiebreaker steps that use the playoff ranking use it once it is out.
- **Playoff size is a setting**: 12 teams (the real 2026 format) or 24 teams (the announced format from 2027, with no conference title games), plus 4 for a classic feel. Default follows the real-world format for the season year.
- **Conference standings and title games follow each league's real 2026 tiebreaker rules** (Daniel, Dec 2026: "all rules should be the same as real life"). The rule lists are data in `datapack/conference_rules.json`. Where a league uses a computer rating we don't have (SportSource, SP+, SOR, KPI), the game's own power rating stands in.
- **2026 playoff bids**: Power 4 champions, the highest-ranked Group of Six team (champion or not), Notre Dame if top 12, then at-large; straight seeding.
- Teams that miss the playoff but have 6+ wins go to bowls.
- **Bowl season** (Daniel, Dec 2026: "add it, allow option to convince players not to opt out, kept realistic"): NFL-bound players opt out at real-world rates (mostly first- and second-round projections, almost never in the playoff), you get one realistic pitch per player (team talk, or NIL-paid draft insurance as head coach), bowl practices give extra development, and the bowl trip brings locker-room events. See `season/BowlSeason.kt`.

## Position changes and two-way players
Decided (Daniel, December 2026): position changes happen **only in the offseason**, and two-way players are allowed but **rare, like real life**.
- **When**: from "Keep your players" through spring practice (Position changes button on the offseason screen, or a player's card). Undo is allowed until spring ends. Seniors, players in the portal and juniors leaving for the draft can't move.
- **Which moves**: only between positions that use similar skills (corner to safety, safety to linebacker, receiver to corner or tight end, tight end to the line, defensive line to offensive line, quarterback to receiver, kicker to punter and so on). Each is a natural move, a good fit or a big change. A coordinator only moves players on his own side of the ball; the head coach can move anyone.
- **New ratings**: the player keeps his body (speed, strength, size). The new spot's techniques start at his talent minus a gap for the fit (natural 2, good 6, big change 11 points), and his potential moves with him.
- **Learning curve**: on day one he is 5 / 10 / 15 technique points short of that. Spring practice teaches 6 (9 if the spring focus covers his new group), each practice week of the season teaches 2 (1 when rested). Natural moves are learned by the end of spring, good fits a couple of weeks into the season, big changes about five weeks in.
- **Playing time**: he lands on the new depth chart where his learned rating puts him. A backup who wins a starting job is happy (less likely to transfer); a starter moved to a backup role is upset (more likely to enter the portal).
- **Two-way players**: head coach only, one per roster, between a position and a related one on the other side of the ball. Only a star (85+ overall, stamina 88+) and rare athlete qualifies (speed 92+ and agility 90+ for skill spots, strength 92+ with quick feet for linemen), and he must rate 75+ at the second spot. That is about one strong program in five. He is on both depth charts, his second position grows at half speed, and starting on both sides costs extra energy and raises his injury risk by half.
- Computer-run teams don't move players in this version.

## Conference realignment
Daniel (Dec 7 2026): "keep it realistic, allow option to veto realignment."
- **Real moves first**: moves agreed in real life (`datapack/realignment.json`) happen on time. Today that is James Madison, Sun Belt to the American, in 2027.
- **Simulated moves after that, driven by money, value and geography**. Each league has a rough yearly payout per school (SEC/Big Ten about $70M, Big 12/ACC about $44M, the rest $1.5M-$9M) and a size it grows to and backfills up to. Each year a league with room may invite the most valuable school it can reach (brand, program standing, this season's winning) within its footprint (power leagues reach 2,000 miles, others 1,100). The school accepts only for at least 1.4 times the money. A league below its size backfills from the level below (60% a year). At most 3 made-up moves a year, one departure per league per year, a league never drops below 8 (or one under its size), and Notre Dame and the service academies never move. Over 30-year test careers that is about one move every 2 years, with a few schools reaching the Power 4.
- **Timing**: announced at the end of a season, effective the next season (two seasons ahead when a Power 4 league is involved). A school that moves gets its NIL pool moved halfway toward its new league's.
- **Veto**: Career > Conferences lists every coming move with a Veto / Allow button; an invite to your own school shows as Accept / Decline. A setting picks Realistic, Real moves only, or Off.
- **Schedules**: for every league that gained or lost a school, the real schedule's league games are dropped and a new league slate is drawn in the open weeks (latest weeks first, no rematches, home/away evened). Named rivalries carry on as non-conference games; schools left short of 12 games add an FCS home game.
- **Divisions** (Sun Belt): schools that left drop out, newcomers join the nearest division, and the two sides are evened to within one school.

## Dynasty
- Unlimited seasons. Players graduate, leave for the pros or transfer; new recruits arrive.
- Career history screen: record by year, titles, jobs held, players sent to the pros.

## Rule changes over time
- Daniel's pick (Dec 7 2026): realistic NCAA rule changes every few seasons, with an option to veto.
- A career starts with the real 2026 rules (`GameRules`). The rules committee (`season/RulesCommittee.kt`) meets every offseason, like the real February meeting, on the real two-year cycle: any change can pass before an even-numbered season (rules-book year, 60% chance); before odd-numbered seasons only player-safety changes can (20%). Right after a change the chance is halved. Over 20 seasons that is about 3 to 8 changes.
- Proposals are only changes the sport is really discussing, often ones the NFL made: kickoff touchback to the 30 then the 35, the extra point snapped from the 15 (and back), two-point tries from the 2, the overtime shootout from the 2nd overtime, and no late-half clock stop on first downs (and back). Only rules the game actually plays by are proposed.
- The proposal shows in the news and on the offseason screen (Rules committee button) and the Career tab's Rulebook. The user can veto it until the season starts; otherwise it becomes the rule for every game of the user's career. Computer coaches account for the touchback spot in their 4th-down math. Exhibitions, scenarios and Historic Moments always use the real 2026 rules.
- A game in progress keeps the rules it kicked off with (`LiveGameLog.gameRules`).

## Honors and history
- **National stats for every player in FBS.** Games you coach keep their real snap-by-snap box score (now including tackles, sacks and interceptions). Every other game gets a box score built from its final score and the two real rosters (better players, bigger numbers), the same every time, so nothing extra is saved for it.
- **Awards night** after the conference title games: the Heisman (top-10 voting from 870 ballots, 3-2-1 points, 3 or 4 finalists), Maxwell, Walter Camp, Davey O'Brien, Johnny Unitas Golden Arm, Doak Walker, Biletnikoff, John Mackey, Outland, Joe Moore (offensive line unit), Bednarik, Nagurski, Lombardi, Ted Hendricks, Butkus, Jim Thorpe, Lou Groza, Ray Guy, Shaun Alexander Freshman of the Year; coaches: AP, Eddie Robinson, Bear Bryant, Walter Camp, and the Broyles Award for assistants (you can win it as OC/DC). Winners come from stats, talent and team success.
- **All-America** first, second and third teams; **all-conference** first team plus Offensive and Defensive Player of the Year, Freshman of the Year and Coach of the Year in every conference. All-conference teams are kept for the last 5 seasons; everything else forever.
- **Record books**: one for every school plus the national FBS book, each with single-game, single-season and career records for passing, rushing and receiving yards and touchdowns, receptions, tackles, sacks and interceptions, plus team records (wins, points, points in a game, margin of victory). The national book starts with the real official NCAA FBS records; school books start with your career and include any real national record held by that school's player. Records are checked when the season ends (and a headline flashes right away when your player breaks one).
- **Ring of Honor** for every school: its real Heisman winners, then players honored when their careers end (Heisman, 2x first-team All-American, or All-American plus a national award or school career record), and you as head coach after a national title or 8+ winning seasons there.
- **College Football Hall of Fame**: the real rule that only first-team All-Americans qualify, chosen **3 seasons** after their college careers end (Daniel, Dec 5 2026; the real wait is 10), up to 6 a year. Your own coaching résumé is tracked against the real coaching standard (10 seasons as head coach, 100 games, .600).
- Real history lives in the data folder (`history.json`: every Heisman winner since 1935 and the official FBS records), so it can be swapped with the rest of the real data.

## Coach profile
Your resume in one screen (Career > Coach profile): record overall, by season, by school and by role; postseason records (conference title games, bowls, playoff, national title games); records against ranked, top 10 and top 5 teams using rankings going into each game; record vs every opponent with streaks; coaching awards; and the players your programs produced (Heisman winners, All-Americans, NFL draft picks and pro honors). Every coached game is logged so the splits stay exact.

## Eligibility (five seasons to play five)
- Follows the NCAA's age-based rule adopted June 23, 2026: every player gets five seasons to play five. No redshirts, no four-game limit, no medical hardship waivers; every season on a roster counts. (Daniel, Dec 7 2026: real 2026 rules only, no classic redshirt option.)
- Classes run FR, SO, JR, SR, then a fifth season as a senior ("5th"). A fifth-year senior always leaves after the season.
- After his fourth season a senior chooses: the NFL Draft, a fifth season, or moving on. Those with a draft grade decide with the juniors by January 15 (you can ask them back; passing on the draft means coming back). The rest decide when the portal's keep phase opens: about 85% of starters, 65% of second-stringers and 40% of deeper backups return. Computer teams use the same odds.
- The free data doesn't say which listed seniors are already fifth-years, so a stable 40% of the data pack's seniors start as fifth-years. About half of senior transfers are graduate transfers in their fifth season.

## NFL draft and pro careers
Daniel approved this in the Dec 2026 feature picks: draft night, realistic simulated NFL careers for former players, and retired pros coming back as coaches or donors.
- **January**: the NFL season ends (Super Bowl, standings that set the draft order). Scouts grade every senior and junior in the country. Computer schools' juniors decide by where they're projected; yours wait for you until the January 15 deadline: ask him to stay (odds depend on his projection, team chemistry, your reputation, his morale and whether you're the head coach) or let him decide.
- **Draft night** (after spring practice): the real 7-round, 257-pick format with compensatory picks. NFL teams pick by value and need, so positions come off the board in realistic numbers (quarterbacks and pass rushers early, specialists rarely). Top programs send 10-15 players (real record: 15), Group of 6 schools one or none. Scouts mark down backups (less tape) and a school's prospects past its first nine, so one loaded roster can't fill 18-20 picks. Undrafted players from your schools may sign as free agents.
- **Pro careers**: every pick from a school you've coached (plus every first-rounder) gets an NFL career simulated each year: development and decline by position and age, starts, injuries, position-specific stats, Pro Bowls, All-Pro teams, MVP and Player of the Year, Rookie of the Year, Super Bowl rings, contracts and free agency, retirement, and the Pro Football Hall of Fame (five years after retiring).
- **School history**: when you take over a school, about 14 years of its NFL history is filled in, so it has active pros and retired legends from day one.
- **Coming home**: retired alumni can show up in your coordinator hiring pool (great recruiters, play calling grows with years away from the game) or join the NIL collective as donors (bigger gifts the more they earned).
- **Recruiting impact**: a new recruit motive, "NFL pipeline", grades schools on picks in the last four drafts.
- Your scouting report on any junior or senior shows his draft projection.

## Decisions
- [x] Hall of Fame wait: **3 seasons** (Daniel, Dec 5 2026).
- [x] Career start: **both modes** (Daniel, Dec 5 2026).
- [x] Offseason depth: **full calendar from the start** (Daniel, Dec 5 2026).
- [x] Firing: **on, with a difficulty setting** (Daniel, Dec 5 2026).
- [x] NFL draft night, simulated pro careers, alumni returning as coaches or donors (Daniel, Dec 5 2026).

## Retirement and the career yearbook (December 2026)

Daniel's call: retire when you choose, with an optional farewell season. No second career: retiring ends the save.

- **Farewell season.** Announce it during the regular season (that season is your last) or at the season review / in the offseason (next season is). Not while fired. The team rallies (chemistry +6); recruits shy away from a lame duck (interest you build x0.7 as head coach, x0.85 as a coordinator); you can't be fired, get no job offers and no extension. Road games and rivalry games add farewell-tour moments; your last home game gets a send-off. After that season's review, the main button is "Retire".
- **Retire now.** Allowed between seasons (season review or offseason), including instead of taking a new job after being fired.
- **Yearbook.** Built at retirement (`Retirement.yearbook`): season-by-season, coaching stops, totals, your coaching awards and Rings of Honor, the College Football Hall of Fame verdict by the real coaching rule (10 seasons, 100 games, .600 as head coach), players you coached who were honored or drafted (with their NFL careers), records set on your watch, trophies, head-to-head records, the farewell tour and your starred plays. It is self-contained (copies of the teams it mentions), so data updates never change it.
- **Retired section.** The save leaves the five slots for `retired/` (full final save + yearbook + summary). The title screen lists retired coaches; the yearbook can be saved as a web page or the whole retired career backed up to a file (restoring it puts it back in the Retired section).

## Rivalry week
- **Countdown**: the Week screen counts the days to your next regular-season rivalry game all season (title-game and bowl rematches don't count). It opens the rivalry page: series facts, your coaching record, and past meetings (the real last ten before 2026 from ESPN, then the save's own games).
- **Hate week** (week of the game): a news story, a "Hate week" segment on Saturday Countdown with recent results, and the rivalry question always asked at the press conference after your previous game (streak or trophy aware, with a fourth answer "This one is for our fans": hot seat -1, recruits +10).
- **Approach** (once, before kickoff; skipping = business as usual): Embrace the hate = your team's game-day fire +1 (can reach +2), rivalry result swing win hot seat -2 extra / chemistry +2, loss hot seat +3 / chemistry -2. Business as usual = no edge, a loss is softened (hot seat -2, chemistry +1 back). Bring back the legends = chemistry +4 now, recruits on the board +10. Saved in `Career.rivalryWeek` (save version 20). These sizes are Claude's choice, small on purpose.
