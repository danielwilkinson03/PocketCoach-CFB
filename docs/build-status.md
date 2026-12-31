# Build status

What the current test build includes, what is simplified or stubbed, and what comes next.
Update this file whenever a feature lands or a stub is replaced.

## Version 1.0.0, the first official release (December 31 2026, rules version 32)
- The game now has official releases for friends on GitHub, next to the test builds. New versions install over old ones and keep careers; the build server proves that on an emulated phone before anything is published. The title screen shows the version and has "Check for updates", which opens the download page in the browser.
- Final QA: thousands of random games and dozens of career seasons played by script without a crash, every screen picture looked over. Fixed: speed options broke long too often against blitzes; a very long scramble could be ruled a throwaway; the preview show's picks table, the conference buttons and the offseason steps cut off words; the clock and battery icons were dark on dark when the phone is in light mode; "a OL" now reads "an OL".
- Games left half-finished in an older build restart from kickoff; careers are untouched.

## Plays decided by movement (December 2026, rules version 31)
- Dots used to be drawn to match a result rolled in advance. Now the 22 players' movement decides the result: coverage, blocking, the quarterback's reads, running lanes and tackles all happen on the field (`sim/SnapEngine.kt`, design in `docs/design/play-movement.md`).
- Fixed on the way: cornerbacks crossed the field to the wrong zone when the offense was flipped to the left, which left deep receivers free.
- Games left half-finished in an older build restart from kickoff; careers are untouched.
- Simplified: kicks, punts and returns still use the older rolled results; kneels and spikes have no dots.

## Special teams calls (December 2026)
- As head coach you set the return before every punt and kickoff (return left, middle or right, fair catch, punt block on punts, hands team on kickoffs), pick a pooch or coffin-corner punt past midfield, and can ice the other team's kicker before a big kick. Computer coaches do all of these too. Blocked and muffed punts, roughing the kicker and return touchdowns can happen. Rules version 23 (half-finished games restart). Clinic lesson "Special teams calls".
## Features without their own entry until now (listed December 2026)
Short notes for features that landed without a build-status entry. Each has its own coach's clinic lesson.

### Hard count
- The quarterback can use a hard count on any snap (now and then a defender jumps for 5 free yards; your own line can flinch, more on the road) or as a 4th-down bluff that ends in a timeout or a delay of game if nobody bites. Works best with a smart veteran quarterback, an undisciplined defense and a quiet stadium; each use in a game makes the next less likely to work. Clinic lesson "The hard count".

### Personnel packages
- Every play comes with its personnel (10, 11, 12, 21, 22), so a fourth receiver runs faster routes but blocks worse, and a fullback or second tight end adds a blocker. Defenses answer with base, nickel, dime, pass-rush and goal-line packages, and a mismatch gives a small edge (`sim/Personnel.kt`). Clinic lesson "Personnel packages".

### At the line: audibles and hot routes
- After a call both teams line up and the play clock keeps running until you tap SNAP (or SET on defense). The offense can audible to another play from the same formation, flip it and hot-route receivers; the defense can check to another coverage or move its pressure. A player or two can miss the call, more often in a loud stadium (`sim/PreSnap.kt`, `ui/LineUpScreens.kt`). Computer quarterbacks check too. Clinic lesson "At the line: audibles and hot routes".

### PA announcer and radio call (removed)
- Removed December 9 2026 at Daniel's request, along with all game-day sound. Games are silent; vibration stays.

### Live win probability
- A broadcast-style win chance before every snap of every game (a fixed formula with no dice, so it never changes a game), shown as a line chart on the "Win %" tab of the in-game and final box score, with the plays that swung it most (`sim/WinProbability.kt`, checked by `WinProbabilityTest`).

### Team captains
- Every player has a Leadership number. Before each season the players vote 4 captains (2 offense, 2 defense); the coach may swap one once a season for a small chemistry cost. Captains soften chemistry drops, help low chemistry recover and talk to one unhappy teammate a week. Nothing here is a dice roll, and an injured captain still leads. Clinic lesson "Captains and leaders".

### Freshman mentors
- Every freshman on your roster is paired with a junior or senior at his position. The staff makes the pairs and you may swap them. A good mentor speeds a freshman's in-season growth (about 0.85x to 1.2x) and can add a point or two in the offseason, never past his potential. Computer teams use the average rate. Clinic lesson "Freshman mentors".

### Position coaches
- One coach per practice group (QB coach, OL coach and the rest, plus special teams) under the coordinators, with their own budget. Each nudges his group's growth (up to 15% faster or slower) and recruiting interest at his positions (up to 20% higher or 15% lower), measured against a typical staff for a school your size. The head coach hires and fires them; good ones get hired away; an open spot is filled by a graduate assistant until next season. Clinic lesson "Position coaches".

### Job interviews
- Schools bring you in before they offer: four questions about your plan, staff and recruiting, judged by the hiring athletic director's (or head coach's) style. Your resume is the starting point and you must beat the other finalist. One interview per school, no retakes (`ui/InterviewScreens.kt`). Clinic lesson "Job interviews".

### Revenue sharing
- Schools pay players directly under the House settlement: a yearly pool capped at about $20.5 million (2025-26), growing 4% a year, about 75% to football; smaller schools spend less and service academies don't pay. The Pay screen (Recruiting) shows your budget, each player's pay and fair share; underpaid players are unhappier and likelier to transfer. Booster NIL deals must clear the NIL Go range. Rules in `datapack/revenue_sharing.json`. Clinic lesson "Revenue sharing".

### Booster wishes
- Every booster names one wish a season sized to the job (a bowl trip, a rivalry win, a conference title, a recruiting class). Met: a one-time NIL bonus, more money next year and a slightly cooler seat. Missed: smaller gifts and hot-seat heat; a booster whose mood falls too low walks away. Clinic lesson "Keeping boosters happy".

### Injuries and the concussion protocol
- Two or three players a game get hurt on both teams: knocks that return in a few plays, questionable-to-return players checked on the sideline, and real injuries with real timelines. A possible concussion ends his day, and he works through the five-step return protocol. The weekly injury report shows the head trainer's estimate, lets you play or sit questionable and doubtful players (with the risk shown) and lists the opponent's report (`season/Injuries.kt`, `ui/InjuryScreens.kt`). Clinic lesson "Injuries and the injury report".

### Computer teams recruit for real
- Every other school keeps its real players year to year: seniors graduate, stars leave early, backups transfer, and its signing class (the recruits who picked it from the national pool plus the rest of its class) and portal transfers join after the NFL Draft. Recruiting pull comes from prestige, recent finishes, the head coach and NIL money, so dynasties form and programs slide (`season/League.kt`). Clinic lesson "How other programs rise and fall".
- Simplified: computer teams' early enrollees aren't tracked.

### The recruiting trail
- Recruiting follows the real NCAA calendar (evaluation, contact, dead and quiet periods; banner on the Recruiting tab). You pick which home game a prospect's official visit is for, make in-home visits in contact periods, run summer camps, and build state pipelines and feeder high schools that carry across seasons (`season/RecruitingTrail.kt`). Clinic lesson "The recruiting trail".

### Post-game report cards
- After every game, 0-100 grades for both sidelines' head coach and coordinators (result against the odds, units, 4th-down and two-point decisions, penalties), and your key calls (big 3rd and 4th downs, two-minute snaps, two-point decisions) graded by replaying each with every other choice (`season/GameGrades.kt`, `ui/GradeScreens.kt`). Clinic lesson "Your report card".

### In-season player development
- Every healthy player on every team gets one small growth roll each game week (about +1 to +2 overall over a season, more for freshmen, less for seniors, never past potential). Computer teams practice the staff default; your practice plan can speed it up to 40% or slow it (`season/Development.kt`).

### Game-day recordings and your own school sounds (removed)
- Removed December 9 2026: no crowd, band or fight-song audio, and no "School songs and chants" screen.

### App icon and school colors
- The app's menus take your career school's two colors (or a menu look when no school is picked), and the home-screen icon can be switched to a coach headset in any school's colors from the App icon picker on the title screen and Career tab (`ui/AppIconScreens.kt`, `IconSwitcher`).

## Conference realignment (December 2026)
- **Real moves on time**: James Madison leaves the Sun Belt for the American in 2027 (agreed in real life, `datapack/realignment.json`).
- **Leagues keep reshaping over long careers**: money-driven invites (league payout, school brand, program standing, recent winning, distance to the league's footprint), backfills from the level below, at most 3 made-up moves a year. Notre Dame and the service academies stay put.
- **Your veto**: Career > Conferences lists coming moves with Veto / Allow, shows an invite to your own school as Accept / Decline, each league's lineup and payout, past moves, and a Realistic / Real moves only / Off setting.
- League schedules are redrawn for leagues that changed (rivalries kept as non-conference games), Sun Belt divisions stay even, and a moving school's NIL pool drifts toward its new league. News stories for every announcement and move. Clinic lesson "Conference realignment". Save version 48.
- Simplified: no new conferences are founded and no FCS schools move up; payouts are fixed rough figures.

## Position changes and two-way players (December 2026)
- **Offseason position changes**: a Position changes button on every offseason step (until spring practice ends) and on player cards. Moves follow real football (corner to safety, safety to linebacker, receiver to corner, tight end to the line, and so on), each a natural move, good fit or big change. The preview shows day-one and fully learned overall, new potential, and where he'd land on the depth chart. Undo until spring ends.
- **Learning curve**: moved players learn most of the new spot in spring practice (more with a matching spring focus) and the rest in the first weeks of the season. Winning a starting job makes a player happy; losing one makes him upset and likelier to transfer.
- **Two-way players** (head coach only, one per roster, stars and rare athletes only): on both depth charts, wear down faster, get hurt more often.
- New coach's clinic lesson "Position changes and two-way players". Save format version 46 (older saves load with nobody moved).
- Simplified: computer-run teams don't move players; a two-way player's second position grows at half speed and gets no in-season growth.

## Career yearbook and scrapbook (December 2026)
- **Yearbook page every season**, written at the season review: headline and one-line story, record, conference record, final ranking, season grade, points per game, every result (ranked opponents, bowls, playoff rounds, rivalries), the 3 best wins, up to 5 team stars with stat lines and honors (award winners and All-Americans first, so linemen and kickers show up), team awards and coaching awards, rivalry trophies won or kept, and school or national records set.
- **Signature play**: the biggest play your team made in a game played snap by snap (bowls, playoffs, rivalries and wins count extra), kept with its dots so it can be watched again with slow motion, and starred into your highlights.
- **Career scrapbook** (Career tab > Yearbook & scrapbook): a cover with career record, national and conference titles, playoff trips, bowl record, trophies, award winners coached and every school's logo; career firsts (first win, ranked and top-5 wins, bowl win, 10-win season, trophy, conference title, playoff trip, national title, Heisman winner); and every page, newest first. The review screen links to the new page.
- New coach's clinic lesson "Your yearbook and scrapbook". Save format version 43 (older saves load; seasons already played get a shorter page from the season history, awards and trophy case).
- Simplified: quick-simmed games keep no dots, so a fully simmed season has no signature play.

## Real team uniforms (December 2026)
- Every FBS school has its real uniform sets (helmet and stripe, jersey, numbers, pants), hand-kept in `datapack/uniforms.json` as colors only: the usual home and road looks plus real alternates (blackouts, throwbacks, tribute sets like BC's Red Bandana, WVU's Coal Rush, Tennessee's Smokey Grey).
- **Pick your look** on the Game day screen (and in exhibitions). The home team picks first (NCAA rule): on the road, your sets that clash with the home jerseys are off limits; at home the visitors change to fit you. LSU wears white at home. Computer teams break out alternates now and then, more for night, rivalry and big games, and dress for their Blackout.
- **On the field** every dot wears its uniform: jersey fill, helmet-color ring and stripe, real number color. Instant replays too.
- **Recruits** get a small interest bump (mostly on your board) from a fresh alternate worn at home.
- New coach's clinic lesson "Uniforms". Save version 40 (older saves load with no uniform history).
- Simplified: uniform sets were compiled by hand from public photos of the 2025 sets; smaller schools are approximate. Saved highlights and Historic Moments use each school's usual sets. Sim-ahead games wear the usual sets.

## Spring game (December 2026)
- **Playable spring game** on the Spring practice step: the returning roster (no one out of eligibility, early NFL entries or departing transfers) plus early enrollees and winter transfers splits into two squads named for the school colors (Team Crimson vs Team White). Call the plays for one squad (your usual side), play key moments, watch the staff call it, or quick sim. Skipping it lets the staff run it.
- **Position battles**: up to 4 close races for the last starting spot (QB first, then the closest of RB, WR, TE, DL, LB, CB, S, within 5 overall). The two players start for opposite squads; the winner is decided mostly by his spring game stats, a little by overall, a little by luck. Winners get +1 overall and start ahead of the player they beat next season (the staff's lineup honors it while both are healthy and the winner isn't 3+ points worse).
- Spring game MVPs and battle results make the news. A spring game left halfway resumes where it was. It doesn't count toward stats, records, film or highlights.
- New coach's clinic lesson "The spring game". Save format version 38 (old saves load with no spring game yet).

## Summer conditioning (December 2026)
- **New offseason step after the NFL Draft**: Summer conditioning. Pick a focus for each position group (Balanced, Speed and agility, Strength and size, Endurance, Recovery and mobility) and a load (Standard or Push it). Head coaches set every group, OC the offense, DC the defense; the strength staff pick the rest (speed for RB/WR/DB, strength for OL/DL/TE, balanced elsewhere).
- Real rating changes with tradeoffs: speed work costs a little strength and a few pounds, strength work adds pounds and costs a step, endurance raises stamina (less late-game fatigue), recovery raises durability (fewer injuries all season). Freshmen change most, seniors least, a better weight room a bit more. A fitting focus is worth about +1 overall; gains never pass a player's potential.
- Push it makes changes about 50% bigger with a chance of summer injuries that carry into the season. The screen previews each group's average change; last summer's results are shown the next year. New clinic lesson "Summer conditioning". Save version 40.
- Computer teams' yearly growth already includes a normal summer (it is tuned so the national picture stays realistic), so they don't run the extra summer plan. Your staff's default plan is worth a small edge (about half a point of overall at the positions it fits).

## Film room (December 2026)
- **Opponent film room** before every game (Week screen and Game plan): 6 clips of the opponent's favorite calls by down and distance, each with one easy question (formation, kind of play, coverage, deep safeties) and a short lesson after. Right answers give a small edge in the game when they use those calls. New clinic lesson "The film room". Save format version 33 (older saves load with no film studied).
- Simplified: clips show a still pre-snap picture and the play art, not an animated replay; computer opponents don't watch film on you (they already learn your tendencies during games).

## Rival coaches and feuds (December 2026)
- **Every school has a named head coach** with a personality that changes how he calls games (4th downs, trick plays, mercy), a full career record and job security. Coaches are fired, retire and move up every offseason (the coaching carousel), and your departing coordinators take real open jobs.
- **Feud meter** with each coach: grows from running up the score, upsets, close finishes, press-conference quotes and taking his job; a heated feud fires his team up next meeting (and yours, if he won the last one). Postgame handshakes, news stories and Saturday Countdown lines. Rival coaches screen on the Career tab; coach lines on the week hub and pregame.
- Not built: feuds between two computer coaches, recruiting battles feeding the feud, press conference questions about a feud.

## Coach profile and career stats (December 2026)
- Career tab > Coach profile (`season/CoachProfile.kt`, `ui/CoachProfileScreens.kt`): four tabs. Overview: career record, titles, playoff trips, by role, by school, postseason records (conference title games, bowls, playoff, national title games), records by situation (home/away/neutral, conference, rivalry, vs ranked/top 10/top 5, as a ranked team, one-score games, blowouts), signature wins, toughest losses, coaching honors, streaks. Seasons: every year with finish, final rank and grade, plus every postseason game. Opponents: record, streak and last result vs every team. Produced: your coaching tree (coaches, head coaches, their records and titles), Heismans, national awards, All-Americans, draft picks, Pro Bowls, All-Pros, rings, Hall of Famers.
- Every game you coach is logged with both teams' rankings going into it (`Career.coachLog`, save version 31). Older saves start the log with the season in progress; older seasons still count in the season table and the by-role and by-school records, and opponent W-L reaches back to save version 8 via the rivalry book.

## Fan pulse (December 2026)
- **Fan mood meter** (0 to 100, from "Calling for a change" to "Ecstatic") for the school you coach, on the Week screen and Career tab, with a week-by-week trend line and a "What moved them" list.
- Fans judge each result against the pregame win chance (upset wins thrill, losses as a big favorite sting; rivalry games count 1.5x; bigger jobs have harsher fans; bowl and playoff losses count half). The poll (ranked, top 10, No. 1, dropping out), podium quotes, coordinator hires and firings, and recruiting commitments and flips move it too. The mood cools 6% of the way back to normal each week, and is harder to push further near the top or bottom.
- **Hot seat**: below 35 adds +1 a week, below 25 adds +2, 80 and up takes 1 off; at season end the fans' verdict moves it up to 3 more. Small on purpose: it never decides a job on its own.
- **Fan feed**: posts from each school's eight fictional regulars (the die-hard, the student, the alum, the doomer, the optimist, the stats nerd, the booster, the old-timer), rival fans after rivalry games and upsets, an insider account for hires, and recruits announcing commitments and transfers. Filters: All, Fans, Recruits, Rivals.
- A new job starts a new fan base. New coach's clinic lesson "Fan pulse". Save format version 29 (older saves start with neutral fans and an empty feed).
- Not built: fan mood doesn't change crowd size or noise yet (a natural fit for ticket sales and attendance).

## Playoff committee rankings (December 2026)
- **Weekly CFP rankings**: the selection committee's own top 25, separate from the poll, comes out the Tuesday after each of the last five regular-season weeks (Nov 3 to Dec 1 in 2026), then the final ranking on Selection Sunday (Dec 6) picks the 12-team field under the real 2026 bid rules, sets the seeds and orders the bowls.
- **The reveal**: a home-screen card when a new ranking is out opens a 25-to-1 reveal (tap by tap or Show all), every team with a short reason (best wins, worst loss, head-to-head, schedule strength), the chair's comments, the bracket "if the season ended today" and the first four out. Every release this season stays on the Rankings tab under Playoff (CFP). The news section and the preview show's playoff picture use it.
- Conference tiebreaker steps that use the playoff ranking use the committee's ranking once it is out. New coach's clinic lesson "The playoff selection committee". Save format version 27 (older saves start getting rankings at the next release week).
- Simplified: the committee's "other factors" (injuries to key players) are not modeled; the eye test uses team strength.

## Matchup adjustments (December 2026)
- **Game plan screen**: "Key players on film" names their top target, their quarterback's running threat, their best pass rusher and your own top target, plus what their staff will likely do against you. Below it, up to 2 matchup adjustments per side you run: shadow their best receiver (your best cover corner travels with him), double him (safety over the top), spy the quarterback, slide and chip their best pass rusher, feed your best receiver. Each shows the player it targets and its cost. Untouched, your staff picks; computer staffs pick by the same rules.
- **In the game**: decided player by player (the shadow corner lines up over him, a spy stops rushing or leaves his zone, a chipped rusher loses about 9 pass rush). Measured over 40 games: doubling a star receiver cuts his yards about a third, a spy cuts scramble yards about 60%, chipping cuts the top rusher's sacks about half (the staff only chips a 90+ pass rusher on its own).
- **Halftime**: change your matchup adjustments for the second half. New coach's clinic lesson "Matchup adjustments". Sim rules version 21 (half-finished games restart). Save format unchanged (new week-prep fields default to "staff decides").

## Home screen widget (December 2026)
- **Android home screen widget** (4 x 2, resizable). When placed, pick the career save it follows (a slot, or "Last played"), up to five lines in tap order, and the look (black and metallic gold, or the career school's colors). Change it later from the widget's pencil (Android 12+). Tap it to open the game.
- Lines: season record and ranking, next game (with rivalry name and date), last result, conference record and place, career record, trophy case, job security, top player, recruiting class, today's Daily Moment and whether it's played, the daily streak (with best), Historic Moments won, scenarios beaten.
- "Home screen widget" on the title screen and the Career tab explains it and has an Add to home screen button. Clinic: a new page and quiz question in "Saves, backups and settings".
- How it works: every save also writes a tiny `career_slotN.widget` summary (`engine/.../season/HomeWidget.kt`), so the widget never loads a whole career; saves before this update get one the first time the widget draws. Redraws after saves (bursts folded into one) and every 30 minutes, so the Daily Moment changes within half an hour after midnight. Save format unchanged.
- Simplified: tapping opens the title screen, not a specific career or the Daily Moment.
## Five seasons to play five (December 2026)
- **Real 2026 eligibility**: the NCAA's June 2026 rule. Every player gets five seasons; there are no redshirts or hardship waivers. Seniors in their fourth season can turn pro, come back for a fifth season ("5th" on the roster) or move on; starters usually come back. Computer teams follow the same rule, so fifth-year seniors appear nationwide.
- Draft-graded fourth-year seniors join juniors on the January "weighing the NFL Draft" list (ask them back). The rest decide when the portal's keep phase opens, and the news lists who's moving on. The player card has an Eligibility line. New clinic lesson "Five seasons to play five".
- Save format unchanged (new fields default). In older saves every senior counts as a fourth-year senior, so some get an extra season.
- Simplified: the free data doesn't say which seniors are already fifth-years, so 40% of the data pack's seniors are (picked by name).

## Retirement and retired saves (December 2026)
- Career tab, season review, carousel and offseason: announce a farewell season or retire between seasons (save version 19, `season/Retirement.kt`).
- Retiring writes a career yearbook and moves the save into the Retired section on the title screen (`RetiredStore`, `retired/` folder). Yearbook tabs: Story, Seasons, Honors, Players, Rivals, Plays; save as a web page or back up the retired career.
- Season-by-season yearbook pages now live in the career scrapbook (see "Career yearbook and scrapbook"); the retired yearbook keeps its own Seasons table.
- Not built: a coach name or photo, farewell-tour effects on the game itself (crowd, gifts are news only).

## Guided first week (December 2026)
- **First-week tour**: opening New career for the first time starts short tips that walk a new player through picking a job, the week screen, practice, game plan, depth chart, locker room, game day (pick Full game), the first offensive or defensive call and the first result, halftime, ending after the first game. Newer screens (opponent film room, injury report, call sheet, rivalry week) get their own tip the first time they are opened during the tour. One tip per screen, shown as a card over the bottom of the screen; "Got it" or "Skip tour". On game day the clocks stop while a tip is open. Never shown in exhibitions, scenarios or Historic Moments.
- Replay it from the top of the Coach's clinic. Tips are plain data in `FirstWeekGuide`; progress is phone-wide (`GuideProgress`), so no save-format change. The clinic's Welcome lesson mentions it.

## Film grades (December 2026)
- **Weekly 0-100 film grades** for every player on your team after each game, graded snap by snap from the play itself (blocks, routes, throws, tackles, coverage, penalties). Season grade, trend, and game-by-game grades on the player page.
- **Film grades screen** (Team tab, or Film on the depth chart): what the film says about the depth chart (a backup outgrading a starter, a starter in a slump), best and worst of the last game, every position's last, season and trend. The depth chart shows each player's season grade and adds a Film grade row to the starter-vs-backup comparison. The final score screen lists the top and bottom grades.
- New coach's clinic lesson "Film grades". Save format version 18 (older saves start with an empty film room).
- Simplified: only your own team is graded; two-point tries and kick returns aren't graded; grades advise but don't change the staff's Auto-fill.

## Early enrollees (December 2026)
- About half of a big program's high school signees (5-stars and QBs most, small schools least) sign in December and enroll in January. They grow about 2 overall in winter and spring plus the spring practice focus, and star in the spring game news. Summer arrivals get no head start; winter transfers get the spring focus.
- A commit's page shows January or Summer under Enrollment, and the board marks early enrollees "EE". You can ask a summer commit to enroll early (1 hour, one ask, before he signs). The Signing Day and spring practice screens list your early enrollees.
- Save format version 15 (older saves load; a save made between December and February signing days keeps its early enrollees).
- Simplified: computer teams' early enrollees aren't tracked (their whole signing class joins their roster after the NFL Draft).

## Rule changes over time (December 2026)
- The NCAA rules committee changes a real rule every few seasons (kickoff touchbacks, extra-point distance, two-point spot, overtime shootout, late first-down clock), with a veto on the offseason screen and a Rulebook in the Career tab. Games follow the career's rulebook through `GameSetup.rules`.
- Fixed to the real rule: after a touchdown in the 2nd overtime a team must go for two (it could kick before). Rules version 13 (half-finished games restart).
- Not yet: rules the game doesn't simulate (targeting, fair-catch kicks) aren't proposed; computer-simulated games elsewhere in the country use final scores only, so rule changes only show in games you play.

## Big-game atmosphere (December 2026)
- **Saturday Countdown goes on the road**: every week the show broadcasts live from the biggest game's campus, announced in the news. The preview show opens with a "Live from ..." segment with fan signs and a guest picker (a real Heisman winner from that school).
- **Prime time**: the show's game is moved to a night kickoff when both teams are ranked or it's a rivalry.
- **Blackouts, whiteouts and color-outs**: one home game a season per school, named from its colors. The head coach can move it once a season from the week card.
- **Homecoming**: one mid-season home game per school.
- All of them make the home crowd louder (shown under Stadium pulse and on the week card and schedule), lift official visits that week, and a few results carry small rewards (homecoming donation, a win on national TV).
- Stadium upgrades were already feeding crowd noise and still do.
- Save format version 14 (older saves load). A game left half-finished in an older build restarts from kickoff.
- Simplified: computer-vs-computer games don't simulate crowd noise (only their scores), so atmosphere only changes your own games.

## Rivalry week (December 2026)
- **Countdown** on the Week screen all season: days to your next rivalry game, opening a rivalry page with the series (first meeting, streaks, biggest win, your record as a coach) and the **past meetings**: the last ten real games of each series before 2026 (ESPN, `fetch_rivalry_games.py`), then every game you play.
- **Hate week** (the week of the game): a news story, a rivalry segment on Saturday Countdown with the recent results, and the press conference after your last game always asks about the rival (series streak, trophy). Storylines are built from the real series, last year's score, rankings, the conference race and your players from the rival's state.
- **Your approach** (pick once, locked at kickoff): Embrace the hate (+1 game-day fire for your team; bigger hot-seat swing either way), Business as usual (no edge; a loss stings less), Bring back the legends (+4 chemistry now, recruits warm up). Save version 40.
- New coach's clinic lesson "Rivalry week: the countdown and hate week".

## Coach contracts and buyouts (December 2026)
- **Contracts** for every job: salary at real 2025 market rates, years, guaranteed money if fired, a buyout to leave. Career tab shows the deal and career earnings.
- **Coaching carousel**: each offer shows its terms and who pays your buyout; negotiate once per offer (more money, more security, or both). Your school can offer an extension after a good season, before a deal runs out, or to counter a bigger school.
- Fired coaches collect their guaranteed money; deals that run out on a hot seat aren't renewed. Big guaranteed deals buy a little hot-seat patience. Save version 13.

## Future non-conference scheduling (December 2026)
- **Future schedules** (Schedule tab, and the offseason screen for head coaches): your school's next 10 seasons week by week. Conference games follow the league rotation; non-conference rivals that meet every year (Florida-Florida State, Iowa-Iowa State, Army-Navy...) stay on the calendar.
- **Real signed games are locked**: about 1,260 real future non-conference games (2027-2040) from every school's Wikipedia future-schedule table (as of December 2026) are on the calendar and can't be changed. Most come from both schools' tables; a few odd table layouts are missed.
- **Sign your own games** as head coach: home-and-home series, buy games (FBS or FCS), guarantee games at a bigger school, and neutral-site classics at the real neutral-site stadiums. Schools say yes or no for realistic reasons (prestige gap, open dates). Home games bring gate money into the facilities fund when the season starts; buy games cost a guarantee. Backing out of a game two or more seasons away costs a buyout.
- Open dates left when a season starts are filled by the athletic director. Each school keeps its real number of non-conference games and its conference weeks.
- Save format version 30 (older saves get the real signed games the first time they're opened). New clinic lesson "Scheduling non-conference games".
- Simplified: real games without a date go in the first week both schools are free; computer schools don't sign new games of their own (their open dates are filled each season).

## Athletic director (December 2026)
- Every school has an athletic director with a personality (six styles, plus their own patience and spending). Career tab > Athletic director; also on the season review and offseason screens, and on the week's to-do list when the AD wants to meet.
- The AD sets the staff budget and facilities donations, meets you three times a season (preseason, week 7, after the season), makes one demand a season, can save your job once or fire you on low trust, can leave and be replaced, and can be overruled by the university president once per job. Job offers show the hiring school's AD. Details in docs/design/season-and-career.md.
- New coach's clinic lesson "Your athletic director". Save format version 41 (older saves get their school's AD the first time they load; no demand until the next season).
- Simplified: coordinators only see the AD's profile (their boss is the head coach).

## Realism tuning (December 2026)
- Simulated games now match real FBS 2024 averages per team: points, plays, run/pass mix, yards per play, 3rd and 4th downs, punts, field goals, extra points, penalties (more kinds, NCAA yardage), sacks, turnovers and red zone. Sacks count as rushes in box scores. Score-only box scores for other games match too. Checked by `SimRealismTest`. Rules version 9 (half-finished games restart).

## Clock management (December 2026)
- **Clock tools above the play picker**: Kneel (victory formation; lights up when kneeling runs out the clock), Spike, and Run to :03 + timeout (head coach), next to the early Kick field goal button. Tempo now sticks between snaps until you change it.
- **College clock rules**: two-minute timeout at 2:00 of each half; late first downs restart the clock on the ready signal (25-second play clock), so spikes matter; 10-second runoff for offensive pre-snap fouls in the last minute; a delay of game runs the play clock off the game clock.
- **Computer coaches** kneel out wins and the end of a half, spike after late first downs, and play for a sure winning kick (run the ball, save the timeout, run it to 0:03, timeout, kick).
- **Bigger clock menu (Dec 7 2026)**: a swipeable CLOCK row with Spike, Fake spike, Timeout, Play clock :03 + TO, Run to :03 + TO, Kneel and Take delay (-5); a Ball carrier row (Auto / Get out / Stay in bounds); tempo renamed No-huddle / Huddle / Snap at :03 (snaps with exactly 3 seconds on the play clock); "Take a delay first" on the 4th-down card. Real NCAA delay rules (clock restarts on the ready signal before 2:00, on the snap from punt formation; 10-second runoff after the two-minute timeout). Computer coaches use them. Sim rules version 12.
- New coach's clinic lesson "Managing the clock". Sim rules version 8: a game saved halfway through in an older build restarts from kickoff. Save format unchanged.
- Simplified: the user's own offense never burns a timeout to avoid a 10-second runoff (computer offenses can); kneels and spikes have no dot animation.

## QA pass (December 2026)
A full bug hunt (about 1,300 simulated games, 15 multi-season careers, every scenario and Historic Moment, and a read of every app screen) and its fixes.
- **Long careers**: other schools' rosters now age class by class (they used to turn into 50 freshmen with new names by season 5), so the draft keeps 257 picks, the Heisman is not always a freshman, your juniors no longer all turn pro, and a new job late in a career inherits a real roster.
- **Game day**: the call grader can no longer change the live game or break a resume; drawn plays that could crash are caught in the editor; stray or repeated taps are ignored by the game; computer coaches use timeouts and kick last-second field goals; onside kicks only when the clock demands it; end-zone interceptions are touchbacks; you call two-point plays (and all of overtime 3 and later); sack numbers are realistic; box score player and team totals agree.
- **Career rules**: the NIL budget is enforced and no longer starts in the red; injuries last as long as announced; bye-week practice counts; Army and Navy can reach the American title game; a fired coach always gets offers; staff hires that save money are always allowed; two kickers and punters stay on rosters; the matchup panel's win chances match the games.
- **Awards, news and text**: careers no longer close early for linemen and kickers; no trivial "national records"; the show's Heisman watch, ranking arrows and analyst records are right; trophies only change hands in the rivalry game; Senior Day promotions stick; plural and punctuation slips fixed; save files grow more slowly.
- **App**: the game pauses when you leave the app and the screen stays on; double taps can't advance twice; halftime always shows; depth-chart drag lands where you drop it; saves are written in the background; readable text on bright team colors; clear messages for a save that won't open.
- Sim rules version 6: a game saved halfway through in an older build restarts from kickoff. Save format is still version 12.
- Since fixed: painted turf colors now come from the data pack; vibration is a phone-wide setting on the title screen and Career tab; a head coach calling his own offense can kick a field goal before 4th down late in a half or in overtime; drawn plays are named by tapping words, no keyboard; an offensive foul on a two-point try is walked off and the try replayed; slow simulations run in the background behind a "Simulating..." screen. Kneel-downs and spikes arrived with clock management, above.

## Exhibition games and scenarios (December 2026)
- **Quick play on the title screen**: Exhibition and Scenarios buttons, plus a Resume card when a standalone game was left in progress. Standalone games never touch a career save (their own file, `exhibition.json`).
- **Exhibition**: pick any two FBS teams (conference chips or Top 25, no typing), home / away / neutral site, who you call (offense, defense, both, or neither as head coach), and Full game / Key moments / Quick sim. Swap and Random matchup buttons. Both teams use their real ratings and rosters. Rematch or Done after the final.
- **Scenarios**: 10 late-game challenges (two-minute drill, goal-line stand, 4th and the season, 17-point comeback, ice the game, last-play touchdown, hold the lead, red zone last shot, overtime, giant killer). Each starts on the exact snap (score, clock, ball, down, timeouts) and you call everything as head coach. Teams are suggested (evenly matched, or you as the underdog for Giant killer) and can be changed. The list tracks which you have beaten and how many tries. Try again after a loss.
- Pause menu in a standalone game has Quit to menu.
- **Historic Moments** (inspired by the 2 Minute Drill web game): 40 famous college finishes from 2005 to the January 2025 title game (among them the 2006 Rose Bowl, Statue of Liberty, App State at Michigan, Kick Six, 2nd and 26, Under the Lights, the Camback, the Game of the Century, The Spot, Dicker the Kicker, Rocky Block and the 2025 Orange Bowl), listed oldest first. Some are on offense, some on defense (stop the real drive), and some ask you to run out the clock with a lead. Each starts at the real snap (score, clock, ball, down and distance, timeouts) from ESPN's play-by-play, with the players who appear in the box score (stars hand-rated). After the final: what really happened, play by play.
- **Call grades** in the last 6 minutes of Historic Moments and scenarios: the rest of the game is simulated 40 times for your call and for one play of every other concept; the grade (Great, Good, Risky, Costly) is the win chance you gave up versus the best option.
- **Daily reminder** (optional, off by default): one phone notification a day at a time the player picks (15-minute steps or Morning/Noon/Evening/Night), only if today's Historic Moment hasn't been played. Names the live streak ("Keep your 4-day streak alive"). Tapping it opens today's moment. Android 13+ asks for notification permission when it's turned on; the alarm comes back after a restart, app update or time zone change. Settings on the title screen and the Career tab.
- **Today's moment** on the title screen with a daily win streak (first try of the day counts).
- Simplified: older box scores have no defensive stats, so most defenders and all offensive linemen are generated names around the real players. Positions are worked out from stats (a few fixed by hand). Team colors and logos are today's.
- Known: Hold the lead is still the easiest scenario (on autopilot the computer comes back about 1 time in 12).

## Awards, records and Hall of Fame (December 2026)
- **Awards & history** screen (Career tab): Heisman watch and national stat leaders during the season, then awards night after the conference title games (Heisman with full voting, 18 more real player awards, 5 coaching awards including the Broyles for assistants), All-America 1st/2nd/3rd teams and all-conference honors for every conference.
- **Record books** for every school and for all of FBS (single game, season, career; real NCAA FBS records to chase), **Ring of Honor** for every school (real Heisman winners plus your career's greats), **College Football Hall of Fame** (3-season wait), and your coaching Hall of Fame résumé.
- Player cards show honors and career totals. Defensive stats (tackles, sacks, interceptions) are now tracked in games. New coach's clinic lesson: "Awards, records and legacy".
- Save format version 12 (version 11 saves load and keep playing).
- Simplified: computer-vs-computer games get box scores built from the final score, not snap by snap. School record books start empty at the start of a career (real school record books aren't in the free data); real national records held by a school's player are shown in its book.

## Replay review and coach challenges (December 2026)
- Close calls (sideline catches, goal-line and first-down spots, fumbles, interceptions) can be ruled wrong on the field. The replay booth checks scoring plays and turnovers and stops the game for some other close calls. The head coach gets two challenges a game (a third after winning one); a lost challenge costs a timeout. A CLOSE CALL card under the field offers Challenge, Watch replay and Let it go. Coach's clinic lesson "Replay review and challenges".

## Instant replay, highlights and live box score (December 2026)
- **Instant replay**: every play's dots are recorded; REPLAY on the field shows the last play, and any play in the play-by-play can be watched again with slow motion and a scrubber. Clocks stop during a replay.
- **Highlights**: star any replay to keep it (up to 40). National **Top 5 plays of the week** from the week's biggest games (played out snap by snap by the real engine) plus your own game, on the week hub and a Highlights screen.
- **Pause menu stats**: live box score (line score, team stats with 3rd/4th downs, penalties, time of possession, player stats, scoring), play-by-play grouped by drive, and a drive chart. The final box score screen uses the same tabs and lists the game's top plays.
- Save format version 11 (new fields only). Games saved mid-game in older builds resume on the exact same snap.

## Create-a-play (December 2026)

### New or changed
- **Create-a-play**: My Playbook on the Team tab. Draw your own offensive plays (move players, draw routes by thumb or pick from the route tree, blocks, ball carrier and run lane, run scheme, pre-snap motion, play action, progression, trick plays) and defenses (rush/blitz, zones you drag, man). They appear under ★ My plays on game day and run through the same player-by-player sim and dot animation. Save version 10.

### Simplified or not built yet
- Defensive alignment in the editor is automatic (defenders line up by rule against the offense); you design their jobs, not where they stand.
- Linemen blocking schemes follow the play automatically (pass pro on passes, toward the lane on runs); individual line assignments can't be drawn.
- Computer coaches never call your custom plays (including your own staff when they call plays for you).

## Trick plays and fakes (December 2026)
- **Trick plays and fakes**: 10 trick plays in a new "Trick play" tab (flea flicker, halfback pass, WR pass, double pass, Philly Special, hook and ladder, reverse, double reverse, end-around, Statue of Liberty), drawn with every handoff and lateral. Defenses bite or sniff them out, and repeating a trick makes it easier to read. Fake punt and fake field goal on the 4th-down card; head coach picks deep, squib or onside kickoffs. Computer coaches use all of these, rarely. Any custom play can carry a trick (see create-a-play).

## Coach's tools (December 2026)
- **Personal call sheet**: pin up to 5 plays per situation (1st/2nd down, 3rd and short/medium/long, backed up, red zone, goal line, two-minute drill), for offense and defense. In games a strip above the play picker shows the box that fits the snap; one tap calls the play (two-minute calls go hurry-up). Pin or unpin any selected play from the picker mid-game, or edit the whole sheet from the week hub (reorder, remove, "Staff suggestions" fills it with standard calls).
- **Smart sim ahead**: Next week, Until I'm needed, or End of regular season, from the week hub (game weeks and bye weeks). Staff run the week and games are quick-simmed. It stops early when a starter gets hurt, a 4- or 5-star recruit on your board is about to commit, a locker-room situation or player story decision comes up, or a big game is next (rivalry, ranked opponent, title game, bowl or playoff). Each stop can be switched off in Career > Settings. A report card lists the results and why it stopped. In the offseason, "Sim to Signing Day" lets staff handle raises and the portal.
- **Week to-do list**: the week hub shows "N things need you this week": injured starters, locker-room situations, player story decisions, a pending press conference, worn-down position groups, recruits close to deciding, unused recruiting hours when staff recruiting is off. Reminders the staff will cover (practice, game plan, call sheet) are listed underneath and tick off when done. Tap a line to go there.
- **Saved practice plans**: built-in Standard, Recovery, Physical and Bye week development plans plus up to 6 of your own (picked from preset names, no typing). As OC or DC a plan only changes the focus and rest, since the head coach sets intensity.
- Save format version 9 (old saves load with an empty call sheet, no saved plans and every sim stop on).

## Rivalry trophies and historic records (December 2026)
- About 100 real rivalries with their names and real trophies (Paul Bunyan's Axe, Floyd of Rosedale, Old Oaken Bucket, Golden Egg, Territorial Cup, Victory Bell and more), plus the three-way Commander-in-Chief's Trophy for the service academies.
- Real all-time series records, current and longest streaks, biggest wins, first and last meetings, and who holds each trophy going into 2026 (Wikipedia, as of August 2026). 11 series have no readable record; those count from your first season but still know who won last.
- Real program history for all 138 schools: all-time record, national titles, conference titles, bowl and playoff records, and each team's win streak going into 2026 (Indiana starts on 16 straight).
- Every game in your career updates series, trophies, streaks and program totals; season end adds conference titles, playoff trips and national titles.
- Week card and game day show the rivalry name, who holds the trophy, the series record and streak. The final score screen says where the trophy goes. Trophy changes and long streaks make the news and the weekly summary.
- Rivalry games matter more: winning lowers the hot seat and lifts team chemistry, losing does the opposite.
- New Trophies & history screen (Career tab): trophy case, trophies to win back, your career trophy wins, streaks, every rivalry's series card, your record against each opponent, and program history.
- Save version 8. Older saves build their history the first time they load and count games already played that season.

## Weather and stadium pulse (December 2026)
- **Weather and stadium pulse**: real kickoff times and stadium facts (domes, turf, altitude, crowd size), weather drawn from each stadium's real monthly climate (rain, downpours, snow, wind that changes with ends each quarter, cold, heat), shown on the week hub, game-day screen, under the score bar and on the field (rain/snow, night lights). Weather changes fumbles, drops, footing, deep accuracy, kick and punt distance, fatigue and computer play calling. A live home-crowd meter drives road false starts, "can't hear the call" delays, rattled quarterbacks, a home pass-rush jump, a shaking call screen and a crackling headset; road offenses can use a silent count. Vibration follows it. Post-game box score lists conditions and crowd-noise penalties. See `docs/design/game-day-play-calling.md`.

## Bowl season (December 2026)
- **NFL opt-outs**: on selection day your seniors and juniors with NFL grades weigh sitting out. Rates follow recent real bowl seasons: about 80% of projected first-rounders skip a non-playoff bowl, about half of day-two picks, few day-three picks, almost nobody in the playoff. Projections rank every postseason team's prospects nationally (about 32 first-rounders a year).
- **Convince him to play**: one pitch per player on the Bowl prep screen (Week tab): "Play for your teammates" or, for head coaches, draft insurance paid from NIL money. Odds are shown in words before you try and depend on his projection, morale, team chemistry, your reputation and role. Undecided players choose at kickoff. A junior who opts out has declared for the draft.
- **Other teams opt out too**: every computer postseason team's opt-outs are rolled and taken out of its lineup; your opponent's are listed on Bowl prep.
- **Bowl practices**: every postseason team gets 2 extra weeks of growth. You pick Develop the young players (freshmen and sophomores grow about twice as much, 2 game-plan keys), Balanced, or Game-plan the opponent (fresh legs, 4 keys, little growth).
- **Bowl trip**: neutral-site bowls and playoff games bring two trip events in the locker room (curfew, team outing, media-day trash talk, the Rose Bowl steak night). A loose curfew can lead to a missed curfew; sending a player home keeps him out of the game.
- Save version 47 (`Career.bowl`).

## NFL draft and pro careers (December 2026)
- **Juniors weighing the NFL** on the first offseason screen: projected round and board rank, "Ask him to stay" or "His decision" (deadline January 15). The NFL season's Super Bowl and your alumni's honors are shown there too.
- **Draft night** after spring practice: 257 picks revealed one by one (Next pick, Next of yours, End of round, Skip to the end), team-colored "on the clock" card, your players highlighted with a vibration, then your class and undrafted signings.
- **Signing Day show** (save v45): the early signing period (first Wednesday of December, title game week) and National Signing Day (first Wednesday of February) play out as a live show like draft night. Commits sign in the morning, top uncommitted recruits announce live with their finalists' hats on the table (sometimes a surprise pick), commits whose interest has slipped can flip on the day, and recruits without a clear favorite wait for February. A class ranking ticker crawls along the top, with your rank and how far it moved. Next, Next of yours, Skip to the end; your signees vibrate. The December show opens from the News panel on the week screen and the Recruit tab; February's show is the Signing Day step of the offseason, after a last push.
- **Your players in the NFL** (Career tab): active and retired alumni, coached-by-you filter, draft history (your schools or first round), Super Bowl champions, and a career page per player with season-by-season stats and honors.
- **Alumni coming home**: retired pros in the coordinator hiring pool and as NIL donors.
- **NFL pipeline** recruiting motive, and draft projections on the player screen.
- College awards (Heisman, All-America, national awards) raise draft stock and show on draft night and pro career pages.
- NFL teams live in `datapack/nfl.json` (fetched from ESPN with the data refresh, see CLAUDE.md). Only schools you've coached at (and first-rounders) get pro careers; other schools' picks are kept for the latest draft only.
- Save version 7 (old saves get their school's NFL history at the next offseason).

## Opponents learn your tendencies (December 2026)
- The computer coordinator tracks your calls (run/pass by down and distance, formations, run direction, repeated plays) and adjusts its own calls to beat your habits. Better coordinators adjust more. A balanced play caller is barely affected; spamming one play gets punished (defenders jump it).
- Defenses can check out of their call when your formation gives the play away. As DC, the computer offense attacks the defenses you keep calling.
- Opponents get film: your tendencies carry from game to game (recent games count most, and they fade over the offseason).
- Halftime self-scout report: predictability meter, your tells, what's working, what they've changed, and tips.
- Your coordinator's advice line warns you when a habit is showing.
- Save version 5. Games already in progress from older versions finish without learning, so they resume exactly where they were.

## News section and preview show (December 2026)
- **News section**: a full, readable news feed for the whole career (save version 4). After every week the game writes stories from what really happened: recaps of ranked, rivalry, title and playoff games (with a standout player from the real roster), upsets, No. 1 changes and poll movers, win streaks and unbeaten watch, losing skids and coaching hot seats, conference races, the playoff picture, and top recruits committing. Filters: All, Top, Your team, Scores, Rankings, Coaching, Recruiting, and the Program log (your own program's history). Open it from the week hub, the season review or the offseason screen.
- **Saturday Countdown preview show**: a text "show" to read through, one segment per page with big Next and Back buttons. A host and three fictional analysts cover the week: cold open, last week in 60 seconds, the top 10 with movement, game of the week (tale of the tape, key players, the model's line and win chance, each analyst's score pick), a spotlight on your game with keys to winning, upset alert, rivalry corner, Heisman watch, the hot seat, the playoff picture, and panel picks with each analyst's season record (their picks are graded every week).
- Clinic lesson "News and the preview show" (Your week chapter).
- Simplified: computer games are not played snap by snap, so player stat lines in the news and the Heisman watch are estimated from player ratings and games played (consistent all season).

## Coach's clinic (December 2026)
- **Coach's clinic tutorial**: 22 short lessons in 6 chapters (the basics, game day, reading the defense, calling the defense, your week, building a program), each a few pages with a quick-check quiz. Pictures are drawn from the real game: pre-snap looks use the same alignment rules as the game field, play art comes from the playbook, and the "what beats what" chart is the game's real matchup table.
- **Film room**: endless drills. Read the defense (real looks and disguise rates), Disguise school (half the looks are fakes; spot the late tell) and Read the offense (for DCs: run or pass from the formation). Best streaks are saved.
- Open it from the title screen, the Career tab, or the new-coach tip on the Week screen. Progress is kept outside save slots.
- New features add their own lesson in `ClinicLessons.kt` (rule in CLAUDE.md); finished players see them tagged NEW.

## Ticket sales and attendance (December 2026)
- Real stadium sizes, season tickets, walk-up crowds by record, opponent, rivalry, kickoff and weather; expected crowd on the week hub and game-day card; fuller stadiums are louder; 15% of ticket money goes into the facilities fund; ticket price choice for head coaches in the Ticket office (Facilities screen); non-conference home games you signed yourself pay their gate share up front instead. Save format version 42.

## Facility upgrades (December 2026)
- **Facilities screen** (Career tab, and in the offseason for head coaches): weight room, training room, indoor practice facility, football building and stadium, each 1-5 stars with a condition meter. Grade and national rank, facilities fund, yearly donations, a once-a-year donor campaign, upgrade and renovate buttons, "let the athletic director decide".
- **Real effects**: recruiting (your grade drives the Facilities motive; visits get a bonus), offseason growth (weight room), practice growth (indoor facility), practice and game injuries and healing (training room, weight room), donations (stadium). Details in `docs/design/season-and-career.md`.
- Save format version 3 (old saves build facilities from the school's real grade on load).
- Not yet: computer schools' facility grades stay at their data pack values.

## Save backup and accessibility (December 2026)
- **Save backup**: every save slot and the app settings are included in Android's automatic Google backup, so they come back after reinstalling the app or moving to a new phone (if backup is on in the phone's settings). The Career tab can also save a copy of the current career to a file you choose, and the title screen can restore a backup file into an empty slot.
- **Accessibility**: text size (Normal, Large, Largest, on top of the phone's own font size) and colorblind-friendly colors, on the title screen and the Career tab. Colorblind mode uses the Okabe-Ito palette in play art, adds shape cues (filled first read, solid/dashed/dotted zones) and keeps a key under the play art, and shows good/bad results in blue/orange instead of green/red.

## Press conferences and storylines (December 2026)
- **Press conferences**: preseason media days (one question) and a short presser after every game (two one-tap questions, or walk off with "no more questions"). Questions fit what happened: big wins, close losses, blowouts, a QB who threw picks, a defense that got shredded, a star's big day, a rivalry or top-10 game next, a hot seat, recruits in the stands. Answers really matter: team chemistry (which the game sim uses), player morale (upset players play tired and are likelier to transfer), recruiting interest for your board, reputation and the hot seat. Guarantees and boasts are promises: win and you get a boost, lose and the hot seat jumps. Trash talk fires up next week's opponent (they play with high chemistry). Every answer is quoted in the news.
- **Player storylines**: up to three live at once, shown on the Week tab, a Storylines screen and the player's page. Breakout watch (a young starter who keeps producing gets +3 ratings), Heisman watch (a star's big games add reputation; four of them makes him the front-runner and lifts recruiting), The road back (a starter returns from a long injury: chemistry and morale up), Homecoming (a road game in a starter's home state; win it and recruits from that state warm up), Transfer rumors (an unhappy player: sit down with him, give him a bigger role, or let him decide) and Senior Day (start a senior backup in the last home game).
- Save format version 7 (adds the press and storyline state); older saves still load. Press quotes and storylines also appear in the news section under "Your team".

## Version 0.2 (December 2026): Daniel's first feedback

### New or changed
- **Real world, as of December 2026**: 138 FBS teams in their real 2026 conferences (American Conference, the 8-team Pac-12, North Dakota State in the Mountain West, Sacramento State in the MAC, and the rest of realignment), real colors, real logos, real stadiums, real 2026 rosters, the real 2026 schedule (14 weeks with bye weeks, rivalry games named, Army-Navy in its own week), title games at their real sites, and the real bowl lineup. Built from ESPN's free public data with `tools/datapack/`.
- **Team ratings like EA CFB 26 tiers**: overall, offense and defense ratings and a star tier for every team, built from ESPN's Football Power Index plus program brand. NIL budgets and facilities scale with the program.
- **Real conference tiebreakers**: every league's standings use its own published 2026 tiebreaker list (`datapack/conference_rules.json`, `season/TieBreakers.kt`): head-to-head (with the real three-way rules: round robin, or a team that beat or lost to all the others), common opponents, top common opponents down the standings, strength of conference schedule, the SEC's capped scoring margin, the Big 12's total wins, the ACC's 2026 rule that pulls a team with a different number of league games into a tie, playoff ranking (American, Mountain West, Sun Belt), and computer ratings (the game's power rating stands in for SportSource, SP+, SOR and KPI), then a draw. Multi-team ties restart at step 1 after each split. The Sun Belt plays East vs West. The news says when a tiebreaker decided your league's title game spots.
- **Real playoff formats**: 12 teams in 2026 (the four Power 4 champions, the highest-ranked team from the other six leagues, champion or not, and Notre Dame if it is in the top 12, plus at-large teams, seeded straight by ranking, top 4 seeds get byes, quarterfinals and semifinals in the real New Year's Six bowls, title game in Las Vegas). From 2027 the announced 24-team format (4 Power 4 champions, best Group of 6 team, 19 at-large; Power 4 title games dropped). A setting picks 4, 12 or 24 instead.
- **Play calling with play art**: two steps, like a console playbook. Tap a concept button (2-column grid: inside run, outside run, quick pass, medium pass, deep shot, screen, play action, QB run, trick play, plus ★ My plays), then every play in that concept shows at once as small play-art cards (routes, first read in gold, runs in red, blocks). Tap one to select it, filter by formation, flip all cards, set the tempo (stays on both steps), then the gold CALL button (it names the play). Defense works the same way: call-type buttons (with rusher count), then that type's defenses with coverage diagrams. About 40 offensive plays, 18 defenses.
- **Realistic movement**: players accelerate and top out by their speed ratings, linemen engage and shed blocks, defenders cover man or zone and take pursuit angles, and after the whistle everyone eases up instead of racing to the ball.
- **Team-branded fields**: home team's colors and name in the end zones, its logo at midfield, college hash marks, and the famous colored turf at Boise State and Coastal Carolina.
- **Multiple save files**: 5 slots on the title screen. The 0.1 save moves into slot 1 automatically.
- **Recruiting**: weekly hours, a 420-prospect national pool with hidden ratings until scouted, 2-3 motives per recruit with your school's grade on each, calls, scouting, offers, official visits (better on home game weekends), commitments and flips, rival schools recruiting, summer commitments, early signing period (title game week) and National Signing Day. Each class also has about 30 junior college transfers (ready now, their JUCO seasons count toward the five), 8 Australian punters and 10 other international prospects (raw, wider scouting ranges), with JUCO and International filters (save version 25). Staff use any hours you leave (can be turned off). OC/DC recruit their side with fewer hours and need head coach approval for offers.
- **NIL**: yearly NIL pool from the school's budget, multi-year deals, rival bids, boosters to pitch (they stay year to year, and their yearly wishes are judged: bonus money and a cooler seat when met, smaller gifts, hot-seat heat and walk-outs when missed), raise requests from your own breakout players, "let staff set NIL" with a per-player limit.
- **Transfer portal**: one January window (keep phase for raise requests, then 3 portal days), your unhappy or buried players may enter, 70 national transfers with visible ratings.
- **Offseason calendar**: coaching carousel, keep your players, transfer portal, Signing Day, spring practice (pick a development focus, see position battles, spring game), then the new season. Signees and transfers join the roster; preferred walk-ons fill thin spots; 105-man limit.
- **Coaching staff**: OC, DC (and HC when you're a coordinator) with play calling, recruiting and development ratings, schemes and salaries. As head coach you hire coordinators from a pool within a budget; good coordinators get hired away after big seasons. Staff ratings drive computer play calling, advice quality, extra recruiting hours and player growth.
- **Coaching tree**: coordinators who coached for you join your tree when they leave; their careers keep going (head coaching jobs, records, titles, firings, retirements) and branch into new head coaches from their staffs. Career tab > Coaching tree shows the whole tree with resumes; as head coach you can hire tree coaches back after the season at about 10% under market.
- **Mid-game saves**: closing the app in the middle of a game loses nothing; it resumes on the same snap.
- **Halftime**: head coach can change who calls offense/defense for the second half; everyone can adjust the game plan, give a locker-room speech (calm, fiery, or fix one thing; coordinators talk to their own side) and set second-half offense/defense styles for the staff's calls. Computer coaches give speeches and adjust their styles too.
- **OC 4th-down suggestion**: as OC you suggest go/punt/kick; the head coach agrees or overrules (listens more as your reputation grows).
- **Drag-and-drop depth chart**: hold the handle and drag.

### Simplified or not built yet
- Recruit visits don't pick a specific game weekend; a visit during a home game week counts as a game-day visit. (Since built: official visits are picked by home game, see "The recruiting trail".)
- Computer teams' recruiting classes only affect class rankings; their rosters follow their team rating each year. (Since built: computer teams sign real classes, see "Computer teams recruit for real".)
- Sound is synthesized. (Since changed: real crowd, band and fight-song recordings, see "Game-day recordings".)
- Spring practice has no separate spring game screen; it's a headline. (Since built: see "Spring game".)

## Version 0.1 (first playable build, December 2026)

### Working
- **New career**: Pick any job (any of the 137 FBS teams, as OC, DC or HC) or Career mode (pick one of four low-prestige coordinator jobs). Job security setting: Relaxed, Normal, Ruthless, Firing off.
- **Week hub**: opponent card, the four tiles (Practice, Game plan, Depth chart, Locker room) each with "Let staff handle it", Play game button, season goals with progress, hot seat meter, news and upsets around the country.
- **Practice**: Light / Normal / Hard / Rest per position group per day (Mon-Thu), focus of the week, rest individual players, energy preview. As OC/DC the head coach sets intensity (role limit).
- **Game plan**: scouting report built from the opponent's real tendencies; pick up to 3 points for small in-game bonuses.
- **Depth chart**: reorder with up/down arrows, Best lineup button, injury and fatigue warnings. OC/DC only edit their side.
- **Locker room**: team chemistry meter, position-group chemistry, at most one event per week with 2-3 one-tap choices, morale faces. Player personalities (Steady, Film junkie, Coaster, Team first, Leader, Hothead, Diva) shown on profiles and scouted recruits, with small effects on practice growth, benching, press answers, chemistry and the transfer portal.
- **Discipline and academics** (`season/Discipline.kt`, save v25): team-rule cases, arrests, conference fight suspensions and rare NCAA betting suspensions; GPAs, study hall, week-7 midterms and tutoring, fall grades (bowl eligibility and the 9-hour rule) and the NCAA's progress-toward-degree check each summer. Suspended or ineligible players don't dress; suspensions count games. Shown in the Locker room, on player pages and in the roster; sim ahead can stop for these decisions.
- **Game day**: Full game / Key moments / Quick sim. HC chooses to call offense, defense, both or neither. Broadcast score bar, real-time game clock and play clock (delay of game when it hits zero), 8 offense concept buttons with optional aim and tempo, "More" picks a formation, 6-7 defense calls. The field shows the defense's real pre-snap look (safeties, box count, press, blitz walk-ups, corner shading) with disguises; as DC you read the offense's formation. Every play is simulated player by player and shown as moving dots that are the real result. Staff advice in your ear. HC makes 4th-down and two-point decisions and calls timeouts. Pause hides the field and menus. College overtime rules. Scores and stats match real college football (tested over hundreds of sims); starters rest in blowouts. Mid-game depth chart changes and a "Sub in backups" button from the pause menu (this game only). Live energy bars by position group and a rotation setting for each group (Ride starters / Light / Normal / Heavy); hurry-up tempo stops substitutions, so it wears out a defense.
- **Season**: 12-game schedule (non-conference first, then conference), other games simulated each week, weekly Top 25, conference standings, conference title games, 12-team playoff with straight seeding, bowls.
- **Season review and offseason**: goals graded, hot seat, firing by difficulty, a season grade that moves your reputation toward your recent resume (shown as before → after), job offers (stay or move, coordinators can get HC offers), graduation, early departures, player growth, staff-signed freshman class, prestige drifting toward results and brand (`season/Reputation.kt`), next season.
- **Saves**: autosave after every change; save format version 1 with a migration framework and a test that loads a version 1 save.
- **Vibration**: taps, snap, hits/sacks, touchdowns, turnovers, kicks, play-clock heartbeat (rich haptics on Pixel).

### Simplified or not built yet (in 0.1)
- Recruiting board, transfer portal, NIL bidding and scouting: staff handle these automatically (stub screens in the offseason).
- Sound (crowd and band): not in this build.
- No bye weeks in the regular season. Rivalry games are not marked.
- Depth chart uses arrows instead of drag-and-drop.
- Aim is set before tapping the play (one tap calls it) rather than after.
- A game in progress is not saved if the app is closed mid-game (the week can be replayed).
- OC can't suggest on 4th down yet. Play styles are set at halftime only (not before kickoff).
- Playoff size setting (4 / 24 teams) not built; 12-team format only.
- Team data is a hand-built 2026 placeholder (names, conferences, colors approximated). Refresh from CollegeFootballData.com before release.
- Coaching staff hiring (HC hires OC/DC) is not built; staff rating is set from program prestige.

## Final QA pass (8 December 2026)
- A second full bug hunt after about 60 features were merged in two days: about 4,000 fuzzed games, 30+ multi-season careers, every old save loaded and played on, and a read of every screen. Fixes are in pull request 105.
- Games: icing the kicker always leads to the kick; the clock stays stopped after a returned kickoff; a missed field goal comes back to the line of scrimmage; the two-minute timeout always shows. Half-finished games from older builds restart (rules version 24).
- Seasons: the spring game can no longer crash or block the offseason; team chemistry drifts back toward the middle instead of sitting at 100; title games and kickoff classics are no longer treated as bowls; the playoff committee weighs schedule strength; team ratings across the country no longer inflate after the first offseason.
- Schedules: even schedules after conference moves, real games dated on the stadium's local day, the same future schedule whether or not the app was restarted.
- Careers: nothing from your old school follows you to a new job; a coordinator's head coach can retire or be fired; staff age.
- App: read-aloud voice works on Android 15, timeout available once lined up, halftime survives a pause, quicker saves, slow steps run behind the Simulating screen.
- Save size (save version 49): career history (season awards, followed players, record books, pro careers, old drafts, rivalry series) is written gzipped, finished careers kept only for a record book mark are dropped (the book keeps the mark), and old stat-leader lists that were never shown go. A long career's save now grows about 13 KB a season instead of about 90 KB, and starts about a quarter smaller.
- Tuned after the pass: red zone touchdowns now about 62% of trips (real FBS 62.1%; was about 70%), because the field squeezes inside the 20 (deep zones stop at the end line, tighter throws, stuffed runs at the goal line); completions between the 20s a touch easier, so completion rate, yards per throw and points stay near real. The country's rating spread holds at about 7 every season (it used to sag to 6.0 by season 3): elite teams' backups are closer to their starters, and strong schools land a little better unseen recruits. Rules version 25 (half-finished games restart). Checked by `QaFinalTuningRegressionTest`.
