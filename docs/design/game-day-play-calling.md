# Game day and play calling

Agreed with Daniel on 2026-12-05. This covers everything that happens during a
game: choosing how much to play, the play-call screen, reading the defense, how
plays are decided and shown, the clock, and what each role controls.
Visual style and vibration live in `look-and-feel.md`; this file sets the
gameplay rules behind them.

Design goal (Daniel): **as realistic as possible, like real college football.**
Strategy is key: reading the field and picking the right call usually wins the
snap. But sometimes a player is so good it doesn't matter what was called (an
elite receiver wins against perfect coverage), and sometimes stuff just happens
(a tipped ball, a fumble, a missed tackle).

## Before kickoff: how much do you play? (decided)
Before every game the player picks one of three modes:

| Mode | What happens | About how long |
|---|---|---|
| **Full game** | You call every snap for your side | 20 to 30 minutes |
| **Key moments** | The sim plays routine drives; you take over for important ones (see below) | About 10 minutes |
| **Quick sim** | Instant result with a box score and drive summary | Seconds |

The choice is remembered per game type (for example, always Full game for
rivals), but can be changed every week. The player can switch from Key moments
to Full game at any time during a game, and can sim the rest of a game from the
pause menu.

**Key moments** hands you control for: the opening drive, any drive in the red
zone, 3rd and 4th downs in a one-score game, the last 4 minutes of each half,
and overtime. Between them a fast drive summary plays (a few lines of text and
the ball moving on the field).

## The play-call screen (decided)
Portrait, one-handed, everything important in the bottom half where the thumb
reaches.

- **Top:** broadcast score bar (score, quarter, game clock, play clock, down and
  distance, timeouts).
- **Middle:** the field, top-down, showing the defense's pre-snap look (see
  "Reading the defense").
- **Bottom:** **6 to 8 big concept buttons** in a 2-column grid. One tap calls the
  play. A **More** button opens the full playbook.

Offense concept buttons:
Inside run, Outside run, Quick pass, Medium pass, Deep shot, Screen,
Play action, QB run / option.

Defense concept buttons:
Base zone, Two-deep shell, Man press, Blitz, Run stuff (stunt and fill),
Prevent, plus Goal line when near the end zone.

- **Aim (optional):** after picking a concept the player can tap Left, Middle or
  Right to aim the play at one side of the field, for example to throw at the
  corner who keeps cheating inside. Not aiming lets the QB or play choose.
- **The game picks the exact play** from the concept, the team's playbook, the
  personnel on the field and the situation.
- **Full playbook (More):** pick formation, then a specific play, like a console
  football game. For players who want full control on a key snap.

**As built (Daniel, December 2026):** the call screen is concept first, then
plays. Tap a concept button (2-column grid, each showing how many plays it has;
★ My plays when you have drawn plays), then every play in that concept shows at
once as small play-art cards in a 2-column grid. Tap a card to select it (gold
border), narrow by formation chips, flip all cards, then the gold CALL button,
which names the selected play. "◀ Concepts" goes back. Tempo sits above both
steps. Defense uses the same two steps with call types (base zone, two-deep,
man press, blitz, run stuff, prevent, goal line near the end zone). This
replaced the one-play-at-a-time swipe carousel. The call sheet strip and clock
tools stay above the picker.
- **Tempo:** a small toggle for Hurry-up / Normal / Milk the clock (offense only).

## Personnel packages (Daniel asked, December 2026)

- **Offense personnel** uses real two-digit names (backs, then tight ends): 10 (4 WR), 11 (3 WR), 12 (2 TE),
  13 (3 TE), 21 (fullback), 22 (heavy / goal line). Every play carries its personnel, worked out from who lines up
  in it; the formation stays the same and only who stands in the flexible spots (tight end, slot, split end,
  fullback) changes. Six playbook plays run from 10 personnel (Slants, Spacing, Four Verticals, Fade Away, HB Draw,
  QB Draw). The fourth receiver, extra tight ends, nickel and dime backs and fifth lineman come off the depth chart.
- **Defense packages:** Base 4-3, Nickel, Dime, 3rd-down rush (the four best pass rushers up front, even a
  linebacker) and Goal line (a fifth lineman). The 11 jobs (rush, zone, man) stay the same; the players in them
  change.
- **Subbing to match:** computer defenses (and yours, by default) answer 10 with dime, 11 with nickel (rush package
  on 3rd and 7+), tight ends and fullbacks with base, and heavy sets in tight or on 3rd and 1 with goal line.
  **No-huddle:** when the offense snaps again right away on Hurry tempo with the same personnel, the defense can't
  sub and stays in its last package (both ways, user and computer).
- **Mismatches:** too few DBs (a linebacker on a receiver) helps passes; too many (dime against a fullback) helps
  runs and play action; a linebacker at tackle in the rush package softens it against draws. Matched personnel is
  even, so league averages are unchanged.
- **Picking plays:** the first step of both pickers has a "By concept / By personnel" switch (remembered on the
  phone). By personnel shows a button per package, then its plays with concept (or call type) chips to narrow
  down. On defense, picking by personnel sends out that package; picking by concept lets the staff match. The
  offense picker says which package the defense will likely answer with; the defense sees the offense's personnel.
- **Play editor:** offense plays pick their personnel from what the formation allows (Gun sets 11/10/12,
  Singleback 12/11/13, I-form 21, Goal line 22/13). Drawn defenses can be tied to a package or "Match the offense".
- Rules version 19 (games in progress from older builds restart). No save format change: drawn plays gained an
  optional field that old saves don't have.

## The big playbook: concept, formation and personnel (Daniel asked, December 13, 2026)

- **Far more plays:** 16 formations (added Gun Trey, Gun Split Backs, Pistol Wing, Singleback Doubles,
  Singleback Trips, I-Form Twins, Strong I, Weak I) and 217 offensive plays (up from 48). About 45 are new designs
  (Iso, Trap, Split Zone, Jet Sweep, Buck Sweep, Drive, Flood, Shallow Cross, Scissors, Sluggo, Post-Corner,
  Jailbreak and Slip screens, PA Yankee, Inverted Veer, Midline, a 13-personnel jumbo package and more); the rest
  are formation versions of the classics (Mesh from five formations, Inside Zone from five...).
- **One design, many looks:** a formation version keeps its design (`OffPlay.design`), so it beats the same
  coverages and the computer reads it the same way; only the pre-snap picture changes. A fullback in a formation
  version never runs deep (his route turns into a flat). Original play ids never change (saves, sheets).
- **Picking plays (Daniel chose "three filters always on top", December 13, 2026):** the offense picker has no
  first step any more. Concept, Formation and Personnel filter buttons (plus ★ Mine once you have drawn plays) sit
  above one list of every play that matches them all (each choice shows how many plays it leaves, Any clears it). Big groups go on pages sized to fit the screen (six cards on a Pixel 9 Pro mid-game): swipe or tap the arrows, never scroll. The defense picker
  keeps its two choices.
- The computer coaches call the new plays and formations too. Rules version 30.
## At the line: audibles, hot routes and defensive checks (decided, December 2026)

Daniel asked (December 7, 2026): once a play is selected, offense and defense get
into formation, and audibles, hot routes and defensive checks are available until
the offense snaps the ball.

- **CALL lines everyone up.** The field shows both teams in formation for the
  called play (the defense aligns to the real formation), with your routes drawn on
  the grass. The play and game clocks keep running. Tap **SNAP** to run it.
- **Offense at the line:** *Audible* to another play from the same formation (no
  trick plays: everyone is already lined up), *Flip* the play, and *hot routes*:
  tap a receiver, then Slant, Hitch, Quick out, Drag, Out, Curl, Fade / go, Flat
  (backs) or Stay in and block. A quick hot route becomes the first read and is
  thrown on time (1.7 seconds), so it beats a blitz (in tests, two hot slants cut
  sacks against Cover 0 by more than half). A kept-in blocker adds protection.
  Changing several routes weakens the play's built-in answer to the coverage.
- **The computer defense reacts to your formation** at the line (it used to do this
  invisibly at the snap): when it knows your habits from a formation, you see it
  shift, and can audible in answer.
- **Defense at the line:** tap a defensive call and your defense lines up showing
  that look. A computer quarterback reads it and may check to a better play from
  the same formation (smarter QBs and better coordinators check more; "QB checks at
  the line!"). Then you can *check* to any other coverage, *send a linebacker*,
  *bring the safety*, *back out* to a four-man rush, or *flip the pressure*. Tap
  **SET** and the offense snaps. The offense reads the look you lined up in, so a
  late check is a disguise, but the QB gets a second, weaker look at a late shift.
- **Missed calls:** every change can be missed by someone ("Not everyone heard the
  audible!", "Busted coverage"), costing that side the play. Offense: about 3% for
  an audible, 1.5% per hot route, much more on the road in a loud stadium, scaled by
  the QB's decisions and awareness. Defense: about 3% per change, scaled by the
  coordinator and linebacker awareness. (Claude's tuning, not yet confirmed by Daniel.)
- A timeout sends everyone back to the huddle (pick again). Kneel, spike and the
  early field goal stay on the play picker, before lining up.
- Saved games: lining up and the changes at the line are recorded inputs
  (`GameAction.LINEUP`, `PRESNAP`), so a game saved mid-snap resumes lined up.
  Rules version 16 (games in progress from older builds restart).

## Create-a-play (decided, December 2026)

Daniel asked for a play editor with standard playbook tools and symbols. Built as **My Playbook** (Team tab):

- **Offense**: start from any of the 8 formations (everyone blocks) or copy any playbook play. Drag players to move them (they must stay behind the line), tap a player to give him a job: draw a route with your thumb, pick one from the route tree, block, or carry the ball. Pre-snap motion (zigzag), quarterback alignment (under center, pistol, shotgun), run lane and scheme (zone, gap, outside, option, draw), play action, first read and progression numbers, trick plays (flea flicker, halfback pass, Philly Special, reverses and more), mirror, undo.
- **Defense**: start from any defense; tap a defender and choose Rush (Blitz), Zone (drag the bubble or pick deep middle/half/third/quarter, hook, curl, flat, robber) or Man. Alignment follows the offense automatically (like real alignment rules), so pre-snap reads and disguises keep working.
- **Symbols**: circles offense, X's defense, arrows routes, gold first read, red runs and rushes, T blocks, zigzag motion, blue deep zones, yellow hooks, purple flats, dashed man.
- **In the game**: drawn plays sit under a ★ My plays tab and in their concept tab. They are resolved player by player like any play: routes are matched against the real coverage, a drawn design gets the classic edges (crossers beat man, three or four verticals stress Cover 3 but stall against quarters, quick throws beat the blitz, high-low beats Cover 2), motion plays out before the snap and gives a small edge, especially against man.
- **Call type** (the QB's drop and timing, the tab, the defense's pre-snap look) is worked out from the drawing and can be overridden.
- Plays are saved with the career (save version 10). A game in progress keeps the playbook it kicked off with, so editing plays never changes a saved game.

## Reading the defense (and the offense)
This is the heart of the game. What you see before the snap is real information.

- **Pre-snap looks:** the field shows the defense's real alignment: how many
  deep safeties, linebackers walking up, corners pressing or playing off.
- **Tells:** a safety creeping down, a linebacker showing blitz, a corner
  shading inside. Calling a play that beats what's shown works better (for
  example a blitz look answered by a deep shot or a screen).
- **Tendencies:** individual defenders and the opposing coordinator have habits
  that repeat over a game (a corner who always shades inside, a DC who blitzes on
  3rd and long). The weekly scouting report hints at some; others you discover.
- **They scout you too:** the computer coordinator tracks your calls by down and
  distance, by formation and by play, and leans its own calls toward whatever beats
  your habits (better coordinators lean harder, and they bring film from your last
  few games). It only shifts odds and never sees your actual call, so a balanced
  play caller gives it nothing. Run one formation for only runs and a sharp defense
  may check out of its call after you line up. Call the same play over and over and
  defenders start jumping it (on defense, their quarterback starts reading your
  coverage). Your coordinator warns you in the advice line when a habit is showing.
- **Self-scout at halftime:** a report of what your calls look like from the other
  sideline: a predictability meter, run/pass splits by situation, formation tells,
  run direction, what's working, what the other team has changed, and how to break
  the tendency.
- **Disguise:** defenses fake blitzes and rotate safeties late, so tells are
  reliable but not perfect. Better coordinators disguise more often and more
  convincingly.
- **As DC** the same works in reverse: you see the offense's formation,
  personnel and motion, and offenses have tendencies (a team that runs out of
  a certain formation, a QB who locks onto one receiver).
- Game plan bonuses from the week's practice (see
  `weekly-practice-and-depth-chart.md`) add a small boost when your call matches
  what you prepared for.

## How a play is decided
Each snap is played out by all 22 players moving at once, not rolled as one
number (rebuilt December 2026, details in `play-movement.md`). The yardage is not
known until somebody makes the tackle. What goes into it:

1. **The call matchup:** your call against their call (for example a deep shot
   against a blitz is good; a screen against a blitz is good; an inside run
   into a run stuff call is bad).
2. **Individual matchups:** blocker vs pass rusher, receiver vs defender, ball
   carrier vs tacklers, using player ratings (`world-data.md`).
3. **Energy, injuries, weather and crowd:** tired players perform worse; road
   crowds can cause false starts and slow communication on big downs.
   See "In-game energy and rotation" below.
4. **Star power:** big talent gaps can override the call matchup. A great player
   can beat a bad call; a mismatch in the trenches shows up whatever is called.
5. **Real chance:** drops, tipped balls, fumbles, penalties and the odd broken
   play, at realistic rates.
6. **Game-day form:** each team plays a little above or below its ratings on a
   given Saturday, rolled at kickoff and fixed for the whole game. It never
   looks at the score, so nothing is scripted: there is no comeback or
   catch-up help for either side. Sized so final scores land about 15 points
   around the expected margin and underdogs win as often as real ones (Dec 2026).

The dots are the play itself: a receiver is open because his defender is late,
a run breaks because a gap opened. Nothing on screen is drawn to fit a result.

## Showing the play (decided, see also look-and-feel.md)
- Every play animates as **moving dots on the field** reflecting the real result.
- Play speed setting: Normal / Fast; a **Skip** tap jumps to the result.
- After the play: a one-line result ("J. Smith 14-yard catch, 1st down"), the
  ball spot updates, and crowd, band and vibration react.
- **Replay** button on the last play; big plays (touchdowns, turnovers, long
  gains) offer an automatic slow replay.

## Instant replay, highlights and the box score (decided, December 2026)

- **Instant replay of any play.** Every scrimmage snap's dots are recorded, including plays the sim ran on its own. A REPLAY button on the field re-shows the last play; the pause menu's play-by-play has a ▶ on every play. The replay viewer has play/pause, ¼× and ½× slow motion and a scrubber. The game and play clocks stop while a replay is open.
- **Drawing a play never changes the game.** Movement details use their own dice, reseeded per play, so recording or watching a play can't change what happens next. Games saved mid-game by older builds keep replaying with their original dice.
- **Saved highlights.** Tap ☆ in any replay to keep the play in My highlights (up to 40; the oldest drop off). Kept plays are stored compactly in the save.
- **National Top 5 plays of the week.** After each week the six biggest games (ranked teams, upsets, close games, rivalries) are played out snap by snap with the real play engine, and the best play from each that fits the real final score is kept. Your own game's best plays compete with them. Shown on the week hub (Highlights card) and the Highlights screen.
- **Pause menu stats.** Tabs for the live box score (line score by quarter, team stats including 3rd/4th down, penalties and time of possession, player passing/rushing/receiving, scoring), play-by-play (newest first, grouped by drive) and a drive chart (each possession on a 100-yard strip with its result). The same tabs and the game's top highlights are on the final box score screen. Pausing still hides the field and play menus.

## Clock and tempo (decided)
- **Both clocks run in real time**, like a real game: while you choose a play the
  **play clock** counts down (40 seconds, or 25 after certain stoppages), and the
  **game clock** keeps running whenever real college rules say it would (for
  example after a run that stays in bounds). Choosing quickly saves clock;
  dawdling burns it. The hurry-up / milk-the-clock tempo affects this too.
- The play clock running out is a delay of game. Heartbeat vibration under
  5 seconds (see `look-and-feel.md`).
- **Pause** stops both clocks but **hides the play menus and the field**, so
  pausing can't be used to study the defense or think for free.
- Clock rules follow college football (clock stops on incompletions and, in the
  last two minutes of a half, out of bounds). Since 2023 first downs stop the clock
  only in the last two minutes of a half, and then only to move the chains: it
  starts again on the ready signal with a 25-second play clock. The **two-minute
  timeout** (since 2024) stops the clock at 2:00 of each half. **10-second runoff:**
  an offensive pre-snap foul (false start, delay of game) with the clock running
  after the two-minute timeout lets the defense take 10 seconds off; if it doesn't
  (it trails late), the clock starts on the snap. A computer offense may use a
  timeout instead. A delay of game runs the whole play clock off; before the
  two-minute timeout the clock then starts on the ready signal, except a delay in
  punt formation on 4th down, which starts it on the snap (real NCAA rule 3-2-5).
- **Clock menu** (Daniel, Dec 2026, expanded Dec 7 2026 with "2 Minute Drill"
  style tools): one sideways-swipe CLOCK row above the play picker showing only the
  tools legal right now: **Spike**, **Run to :03 + TO**, **Timeout** (head coach;
  also with the clock stopped, to dodge a delay), **Play clock :03 + TO** (head
  coach: let the play clock run to :03, then timeout), **Fake spike** (quick throw:
  quick outs, or fades inside the 20; fools the defense about 70% the first time,
  rarely after), **Kneel**, **Take delay (-5)** (burn the whole play clock on
  purpose; also "Take a delay first" on the head coach's 4th-down card, one a down).
  A **Ball carrier** row (Auto / Get out / Stay in) sets what runners and receivers
  do at the sideline for the drive; Auto = get out when behind late, stay in when
  ahead in the last 5 minutes; Stay in costs about a yard. The **Snap** row is the
  tempo: No-huddle / Huddle / Snap at :03.
- Older clock tools, still there: **Kneel** (victory formation: lets the play clock run, -1 yard, clock keeps
  running; lights up when kneeling out the clock wins), **Spike** (stops the clock,
  costs a down, not on 4th), **Run to :03 + TO** (head coach: bleed the clock to 0:03
  and call timeout for one last play), plus the **Kick field goal** button (head
  coach: any down in the last 40 seconds of a half or in overtime; with the clock
  running the kicking team needs about 8 seconds).
- **Tempo sticks**: the tempo you pick (No-huddle / Huddle / Snap at :03) stays on
  between snaps until you change it. The ball-carrier plan resets to Auto each drive.
- **Computer coaches** kneel out wins (and the end of a half when backed up), spike
  after late first downs when chasing points, and with a sure winning kick late they
  run the ball, keep their timeouts, run the clock to 0:03, call timeout and kick.
  They also snap at :03 to milk a lead, tell ball carriers to stay in or get out
  of bounds, take a delay on purpose before punting from near midfield when ahead
  in the 4th, and now and then (about 1 in 8, once a game) fake a spike.
- **Timeouts:** 3 per half, used by whoever controls game management (see Roles).
- **Blowouts:** once a game is out of reach (about 35 up in the 3rd quarter, 24 up
  in the 4th), coaches send in the backups and send the starters back if it gets
  close again. A team protecting a big lead runs the ball and milks the clock; a
  team trailing late goes to a sideline-throwing two-minute drill.
- **In-game depth chart and subs:** pause, then "Depth chart & subs" (every game:
  career, exhibitions, scenarios, Historic Moments). Tap two players to swap them;
  it lasts this game only (the weekly depth chart is untouched). Who plays, per side:
  Backups in / Starters in / Coaches decide (the blowout rule above). Your choice beats
  the staff's rule; kickers always stay in. Up or down 21+ in the second half, a
  one-tap "Sub in backups" / "Starters back in" chip shows above the play picker.
  HC runs the whole lineup, OC only offense, DC only defense (as during the week).
  Changes are recorded inputs (`GameAction.DEPTH`, `SUBS`), so saved games replay them.
- **Realism targets:** results are tuned to real college numbers and checked by
  tests over hundreds of simulated games (`SimRealismTest`): about 26-28 points,
  62% completions and 2-3 sacks per team in an even game; an elite team beats a
  bottom team or FCS school by about 45 (like 52-3), not by 100+.
- **Season averages (December 2026, Daniel asked for "as realistic as possible"):**
  across random FBS matchups a team averages what real FBS teams did in 2024
  (cfbstats.com national totals): about 28 points, 67 plays (36 runs, 31 passes),
  5.8 yards a play, 40% on 3rd down, about 2 fourth-down tries, 4 punts, 1.6 field
  goal tries at about 76-80%, 98% extra points, 6 penalties for about 50 yards,
  2 sacks and 1.3 turnovers. `SimRealismTest.seasonAveragesMatchRealFbs` checks
  each one. Computer offenses run first on 1st and 10 and short yardage and throw
  on 3rd and long. Sacks count as rushes in the box score (NCAA rule). Penalties
  include false starts, illegal formations, offside, holding, pass interference
  both ways, defensive holding and personal fouls, with NCAA yardage. Box scores
  made up for games you don't play use the same averages.

## Weather and stadium pulse (decided, December 2026)
Daniel approved weather and crowd noise plus extra road-game pressure, as realistic as possible
while staying fun.

**Weather** comes from each stadium's real local climate (Open-Meteo history, by month) and the
real kickoff time from the schedule, so a November night game in Wisconsin can snow and a
September noon game in Florida is hot. Domes have no weather. The forecast shows on the week hub
and the game-day screen, with plain-English notes on what it will do.
- Rain and downpours: slippery ball (more fumbles and drops), worse footing on grass (fewer big
  runs and less yards after the catch), shorter kicks. Artificial turf drains better.
- Snow: bad footing, cold ball, kicks die.
- Wind: deep balls wobble, kicks and punts carry with it or die into it. Teams switch ends every
  quarter, so a strong wind matters by quarter. The 4th-down field goal button shows the real
  chance including wind.
- Cold: shorter kicks; warm-weather visitors handle the ball worse in the cold.
- Heat: players tire faster. Altitude: kicks carry farther and low-altitude visitors tire faster.
- Night games: louder crowds. The field is drawn under the lights; rain and snow fall on it.
- Computer coaches run more and throw deep less in bad weather.

**Weather changes during the game** (Daniel approved, December 2026). Before kickoff the game rolls
how the weather will turn, checked every 5 game minutes (`Weather.evolve`, saved with the game's
conditions so a mid-game save rebuilds exactly). Rain only starts out of clouds, and moves in
about as often as the stadium's climate says for that month (roughly 0.42 x the share of rainy
days, so ~12% in a wet October, almost never in the desert). Showers stop in about 4 of 10 games,
downpours ease, rain turns to snow at 32 F, wind drifts, sometimes switches ends (~20% of games),
and it cools after an afternoon kickoff. Changes a coach would notice show as a WEATHER banner on
the field and a line in the play-by-play; the pre-game card shows the odds as a forecast, never
the outcome. The new weather counts from the next snap, for both the plays and the computer coaches.

**Stadium pulse** is the home crowd's energy (0 to 100: Calm, Loud, Rocking, Deafening, Stadium
shaking), shown live under the score bar. It starts from program brand, real crowd size, night
games, rivalries, ranked matchups and domes, rises with home big plays, sacks, turnovers and
third-down stops, and falls with road scores and blowouts (fans leave). The home crowd hushes for
its own offense; neutral sites stay fair. When the visitors have the ball a loud crowd causes:
- false starts and "can't hear the call" delay penalties, worst on third and fourth down,
- a rattled quarterback (less accurate, more so with low awareness),
- a better jump for the home pass rush,
- a shaking play-call screen and a crackling headset (staff advice cuts out) for you on the road,
- slightly shorter, shakier road field goals.

**Silent count:** on the road you can switch it on from the play-call screen. It cuts false starts
and delays by more than half, but the line gets off the ball a step late (slightly worse
blocking). Computer road teams use it when it gets loud. Your staff tells you when to use it.

**Hard count** (`sim/HardCount.kt`, Dec 2026): the quarterback tries to draw the defense offside.
- On a snap: tap Hard count above the play picker (one snap only; it replaces the silent count for
  that snap). Adds about 3.5% defensive offside for an average QB at home, and the pass rush waits
  on the ball (+1.5 protection). Own false starts go up slightly, more on the road.
- As a bluff with no plan to snap: clock menu "Hard count + TO" (head coach, timeout left) and
  "Hard count + delay", also on the head coach's 4th-down card with the odds shown. If nobody bites,
  timeout (same spot) or delay of game on purpose (back 5). One bluff a down. About 10% of defenses
  jump on 4th and 1 at home with an average QB; up to ~16% with an elite QB against a young front,
  under 3% in a deafening road stadium. Own line flinches about 3% at home, ~9% when deafening.
- Odds scale with QB awareness + decisions, the defensive front's awareness, crowd noise against
  the offense, distance to go, and fall with every hard count used in the game.
- Computer offenses use hard counts on ~5% of snaps (~30% on 3rd/4th and 2 or less), and bluff
  before about a third of 4th-and-short punts (then delay) and a fifth of short field goals (then
  timeout, only with 2+ timeouts and outside the last 2 minutes of a half).

Vibration follows the pulse: the phone gives a rolling buzz when a road crowd is deafening and a sharp
double buzz on a false start. (Crowd and weather audio was removed in December 2026 at Daniel's request.)

## The PA announcer and the radio call (removed, December 2026)
Built in December 2026, then removed at Daniel's request ("get rid of the PA/radio scripts"). There are
no booth lines under the field. The lesson id "the-booth" is retired.

## Roles in the game (decided)
| | Calls offense | Calls defense | Big decisions |
|---|---|---|---|
| **OC** | You | AI DC | AI head coach (you can suggest on 4th down) |
| **DC** | AI OC | You | AI head coach |
| **HC** | Your choice per game | Your choice per game | You |

**As OC or DC, the AI head coach is hands-off on your side of the ball.** It
never overrides your calls; it only makes the big decisions and offers advice.

**As HC, you choose before each game** whether you call offense, defense, both,
or neither (handing play calling to your coordinators). This can be changed at
halftime. Whatever you hand off, the head coach still:
- Sets the **game plan and philosophy** for that side (how aggressive, run vs
  pass lean, how often to blitz). The AI coordinators call plays to match, and
  their skill depends on their ratings, which makes hiring good coordinators
  matter.
- Makes the **big decisions** as they come up: 4th downs, 2-point tries,
  onside kicks, timeouts, challenges, and whether to kick a long field goal.
- Makes **halftime adjustments** (change the plan for the second half).
- Watches the dots play out with the same pre-snap information, so problems
  can be spotted and the plan adjusted.

## Halftime locker room (built, December 2026)
Daniel asked for a halftime speech that affects the second half, and for
strategies and play styles to be adjustable at half. All of it lives in
`sim/Halftime.kt`.
- **Speech**: stay calm (small lift, never backfires), light a fire (bigger
  lift when trailing, odds depend on team chemistry, can make players tight),
  fix one thing (no team-wide lift, a boost on one problem: run game, pass
  protection, ball security, run defense, pass coverage), or say nothing.
  A head coach talks to the whole team; a coordinator only to his own side.
- **Size**: modest. The biggest lift (0.07) is about half of one step of team
  chemistry (0.15); a fix-one-thing boost is 0.12 on its one problem. First tried
  at 0.2, which made trailing teams win about 10 points more often than the live
  win-probability chart expects; at 0.07 the chart stays calibrated. Full strength in the 3rd quarter, half in the 4th, gone in
  overtime. Speeches roll their own dice, so they never shift other results.
- **Styles**: second-half offense (balanced, run first, pass first, ball
  control, aggressive) and defense (balanced, pressure, bend don't break, stop
  the run, take away the pass). They steer the staff's play calls whenever the
  user isn't calling that side; aggressive and ball control also move 4th-down
  boldness. The staff preselects a suggestion from the first half.
- **Computer coaches adjust too**: fiery when down a touchdown or more with a
  locker room that listens, otherwise calm or a fix; pass first when down 14+;
  stop the run or take away the pass when that is what hurt them. A computer
  team that leads stays balanced (its normal late-game clock sense already
  runs clock): leaders also going ball control and bend-don't-break handed
  trailing teams too many comebacks and threw off the live win-chance chart.
- Claude's calibration, not yet confirmed by Daniel.

## How computer coaches decide (built, December 2026)
Daniel asked for computer coaches that make smart, logical, realistic decisions.
All of it lives in `AiCoach`; the same logic powers your staff's advice.
- **4th downs**: each choice (go, field goal, punt) is valued in expected points
  from field position, distance, the kicker's real chance and the matchup.
  Coaches are more careful than the math, most of all in their own end, on longer
  yardage and when a near-sure field goal is there. Each school's head coach has a
  fixed style from old-school to gambler. Late in the 4th the scoreboard decides:
  trailing with too little time to punt and get the ball back means go; a tying or
  winning field goal gets kicked; leading late plays safe and takes a field goal
  that makes it a two-score game. Overtime: nobody punts.
- **Two-point chart** (second half): go when down 2, 5, 8, 10, 13 or 16, or up
  1, 5, 12 or 15 after the touchdown. Otherwise kick. In the first half only bold
  coaches go, and only down 2 or 5 or up 1. About 0.23 tries per team game in
  regulation (real FBS 2024: about 0.25, 416 tries).
- **Timeouts**: an offense driving for points stops the clock in the last 90
  seconds (150 when two scores down) and keeps its last timeout for the field
  goal team; a defense behind late uses its timeouts from about 3:50 (three left)
  to get the ball back; before halftime a defense may force a backed-up offense
  to punt with time left. Leaders never waste them.
- **Clock sense**: backed up with the half (or a tied game) running out and too
  far to go, the offense runs the ball instead of hurrying.
- **Situational calls**: 3rd and medium is mostly passes past the sticks; a
  Hail Mary from just out of range on the last snap; the defense drops everyone
  deep against it, keeps everything in front late in the first half, and loads
  the box when behind late against a team running the clock.
- Calibrated to real FBS numbers (2024-25 seasons), together with the stats
  realism tuning: about 1.8-2 fourth-down tries per team per game (real 1.9),
  about 4.2 punts (real 4.1) and 1.3-1.6 field goal tries (real 1.6).

## Special teams
Kickoffs, punts and field goals are mostly automatic. The player decides
whether to go for it, punt or kick (whoever has big decisions), and can call a
fake or onside kick as a special play.

- **Fakes (built, December 2026)**: the 4th-down card also offers Fake punt
  (up-back direct snap, punter run or pass) and Fake field goal (holder runs or
  throws). A surprised return team gets burned most of the time on short
  yardage; an alert one blows it up. Return teams are more alert in obvious
  spots (4th and short near midfield, trailing late) and every fake a team has
  already run this game makes the next one easier to spot. As OC, the head
  coach is slower to sign off on a suggested fake.
- **Kickoff choice (built)**: head coach picks Kick deep, Squib or Onside
  (every kickoff in Full game, 4th quarter and overtime in Key moments).
  Onside kicks are recovered about 1 time in 8 when expected and about half the
  time as a surprise. Computer coaches onside kick when they have to, squib at
  the end of a half and very rarely try a surprise onside.
- **Special teams calls (built, December 2026, Daniel approved "special teams
  calls")**: all head coach calls (every kick in Full game, 4th quarter and
  overtime in Key moments); computer coaches make the same calls.
  - Return call against a punt: Return left / middle / right, Fair catch
    (punt safe), or Punt block. Against a kickoff: Return left / middle /
    right, Fair catch (ball at the 25, the real rule since 2023) or Hands team.
  - Every school's punter and kicker favour a side (fixed per school, about
    half their kicks), and the staff advice names it. Matching the side gives
    about +4 yards and nearly twice the chance of a long return; the wrong side
    about -4. The return man is the team's fastest starting WR, CB or RB.
  - Punt block: about 4.5% blocks (vs about 0.4% normally; real FBS under 1%),
    about 1 in 5 blocks scooped for a touchdown; 3% contact with the punter
    (running into him 5 yards, roughing 15 and a first down); fakes beat it.
    Punt safe (fair catch) makes fake punts fail far more often.
  - Hands team: an onside kick is recovered about 1 time in 8 against it,
    about half the time without it. A deep kick against it goes nowhere.
  - Pooch punt (aimed at their 8) and coffin-corner punt (aimed out of bounds
    at their 6), offered on the 4th-down card past midfield. Computer coaches
    pooch most punts from the opponent's 42 or closer.
  - Icing the kicker: when the other team lines up a kick to tie or win in
    the last 2:00 (or any overtime kick) and you have a timeout, the screen
    asks. Real studies find icing barely matters, so it takes 2.5 points off
    the make rate. Computer coaches ice big kicks about half the time.
  - Tuned to real FBS: about 4.3 punts a team a game, 37% returned, 0.7%
    blocked, about 1% of returns for touchdowns, net about 37 yards, kickoff
    returns to about the 27 (`SpecialTeamsTest`). Rules version 23.

## Trick plays (built, December 2026)
Daniel approved "multiple fakes and trick plays, also in create-a-play".
Ten tricks, each a `TrickPlay` that any play can carry (built-in or drawn in
create-a-play): flea flicker, halfback pass, WR pass, double pass, Philly
Special, hook and ladder, reverse, double reverse, end-around, Statue of
Liberty. There is a built-in play for each under the "Trick play" tab.

- Every handoff, pitch and lateral is drawn in the dots, and the throw comes
  from whoever really throws it (back, receiver or tight end). Their throwing
  is weaker than a QB's, and they lock onto their first target.
- How it works: the defense either **bites** (over-commits to the fake: run
  blitzes and man coverage bite hardest; prevent and two-deep shells barely
  bite; hook and ladder is the opposite, best against soft zones) or
  **sniffs it out** (aware defenders and good coordinators read it, and every
  repeat of the same trick in a game makes it much likelier). Bitten tricks
  produce big plays; sniffed ones lose yards, get covered or get picked.
- Extra handoffs and laterals are real fumble chances, more for players with
  poor hands or ball security.
- Computer offenses run about one trick a game, rarely the same one twice,
  more when trailing big, Philly Special near the goal line and on two-point
  tries, hook and ladder on the last snap when behind.

## Assistant advice (decided)
Advice comes from the other coaches on your staff, like a real headset:
- **As OC or DC:** your **head coach** chimes in with suggestions ("They're
  showing blitz. Try a screen." or "Let's run the ball and burn clock.").
- **As HC:** your **coordinators** suggest on big decisions and game plan ("I like
  going for it here, coach." or "Their corner keeps cheating inside.").
- Advice is optional to follow. Its quality depends on that coach's ratings, so a
  good staff gives better advice. A setting can turn it off.

## Replay review and coach challenges (decided, December 2026)

Daniel picked this from the December 2026 ideas list. It follows the real 2026 college rules (NCAA Rule 12).

- **Close calls.** A few plays a game are bang-bang: a sideline catch, a runner down at the 1 or in the end zone, a spot right at the line to gain on 3rd or 4th down, fumble or down by contact, an interception or a trap. On those, the officials' ruling on the field can be wrong. The engine decides what really happened first; the dots always show the truth, and the text shows the ruling on the field.
- **The booth.** The replay booth always checks touchdowns and turnovers ruled on the field, and stops the game for other close calls when it sees a likely mistake. A ruling is overturned only with clear video; otherwise it is upheld (2025 wording: "upheld" or "overturned").
- **Challenges (head coach only).** Two per game; winning either of the first two earns a third. A challenge needs a timeout: a lost challenge costs it, a won challenge doesn't. It must come before the next snap and can't target a play the booth already reviewed. A CLOSE CALL card shows the ruling, a hint from the booth coaches (right more often than not) and Challenge / Watch replay / Let it go. Computer-run snaps wait about 8 seconds for the decision. As OC or DC, and in quick sims, the computer head coach decides.
- **How it's built.** `sim/ReplayReview.kt` finds close calls and settles reviews on its own dice per snap, so reviews never shift the field dice. A user challenge is recorded as `GameAction.CHALLENGE` (n = the challenged snap) and the game is rebuilt from its inputs with the challenge settled on that snap (`GameSim.challenge`). Rules version 18.
- **Tuning (Claude's call, not yet confirmed by Daniel).** About 2 reviews a game, about 40% overturned, about 0.25 computer challenges a game (`ReplayReviewTest`).

## Report card: coach and coordinator grades (built, December 2026)
Daniel asked for a full-game grade for the head coach and grades for the
coordinators "just like the grades for players", plus a report card on key
calls. After every career game (engine `season/GameGrades.kt`, saved in
`Career.grades`, save version 31):
- **Every coach on both sidelines** gets a 0-100 grade on the film-grade
  scale (60s ordinary, 80+ very good, 90+ elite), with two or three reasons.
- **Coordinators:** their unit against what both teams' talent projected
  (points vs the pre-game projection, share of snaps won by the 40/60/100%
  success rule, 3rd downs, turnovers). A defense's grade mirrors the offense it
  faced. Blended 65/35 with their graded key calls when there are any.
- **Head coach:** result against the pre-game win chance and expected margin,
  the two units, 4th-down and two-point decisions, penalties.
- **Key calls** (your team only, made by you or your computer staff): up to 8
  of the biggest 4th-down decisions, two-point decisions, close second-half or
  red-zone 3rd downs and two-minute snaps, skipping garbage time. Each is
  replayed from that snap with every other choice (`CallGrader.gradeMoment`,
  same dice for every option), graded by win chance against the average other
  choice minus any real gap to the best. Sound calls never grade under 70.
  Grading runs in the background on the post-game screen; sim-ahead games are
  graded from stats only.
- Claude's choices, not yet confirmed by Daniel: grades are information only
  (no effect on hot seat or staff), two seasons of report cards are kept.

## In-game energy and rotation

Daniel's pick (December 2026): player rotation with live energy bars for each
position group. Built in `engine/.../sim/Rotation.kt` and `GameTeam`.

- **Energy:** every player starts a game at 100 and loses energy on each snap
  he is on the field. Cost per snap depends on position (defensive line and
  running backs most, quarterbacks least), play length, carrying the ball,
  stamina rating, how worn down he came in from the week, and heat or altitude.
  Players recover on the sideline (most), between snaps in the huddle (less at
  hurry-up, none at all), at timeouts, quarter breaks and most of the way at
  halftime. Performance falls about 14% at half a tank and 28% when empty.
  Weekly energy from practice stays a separate, smaller effect.
- **Rotation per position group** (QB, RB, WR, TE, OL, DL, LB, CB, S): Ride
  starters (sub below 35%), Light (60%), Normal (75%), Heavy (85%). A player
  goes back in after recovering 16 points (capped at 96). The next fresh
  player on the depth chart takes the tired player's spot. Staff defaults
  follow real staffs: QB and OL ride starters, RB and WR normal, TE, LB and DBs
  light, DL heavy. Computer teams use the defaults.
- **Tempo:** under NCAA rules the defense only subs when the offense does. On a
  hurry-up snap mid-drive nobody subs; a change of possession, timeout or
  quarter break opens a substitution window again.
- **Screens:** live energy bars above the play picker (your unit, plus the
  other side's overall energy); tap to open the in-game depth chart, which
  shows each player's energy and snap count and the group's rotation choice.
- **Saving:** in-game rotation changes are recorded inputs (`GameAction.ROTATION`)
  and carry into the next game through `Career.rotation` (save v37). Only
  groups you run can be changed (HC all, OC offense, DC defense).
