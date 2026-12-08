# Weekly practice and depth chart (design)

Status: Agreed with the owner (December 2026).

## Goal
The week between games takes **2 to 4 minutes** on the phone. Every week has real decisions, and any part can be handed to the staff when the player just wants to get to the game.

## Week hub screen
One portrait screen with four big tiles, then a **Play Game** button:

1. **Practice**
2. **Game Plan**
3. **Depth Chart**
4. **Locker Room**

Each tile shows a one-line status (for example "Plan set: Normal / Hard / Normal / Light") and has a **Let staff handle it** button. Untouched tiles are auto-filled by staff when the player taps Play Game.

## Practice and fatigue
- A Monday to Thursday plan, set **per position group** (QB, RB, WR, TE, OL, DL, LB, DB, special teams). Each group gets **Light**, **Normal**, **Hard** or **Rest** for each day.
- Quick controls: "copy to all groups" and "same as last week", so a normal week takes a few taps.
- **Rest individual players:** tap a player to rest them while their group still practices (for example practice the QBs but rest the starter). Resting a whole group is just setting it to Rest.
- Harder days: faster development, more fatigue, higher injury risk. Resting: full recovery, development from game reps only, and a small rust penalty if a starter misses the whole week.
- In-season development is small and even-handed (`season/Development.kt`): a typical player gains about +1 to +2 overall over a season (freshmen and fast developers more, seniors less); most growth still happens in the offseason. Every computer team grows by the same rules with the staff's default week, so opponents improve during the year too. The user's practice plan is a modest edge, at most about 40% faster than the staff default.
- A team **energy bar** and per-group energy bars preview game-day energy for the chosen plan.
- **Freshman mentors** (`season/Mentoring.kt`): every freshman is paired with a junior or senior at his position. The staff makes the pairs (best mentor first, at most 2 freshmen each); the user's only action is swapping a freshman's mentor (player page, or see all pairs in the Locker Room). Mentor quality comes from the veteran's overall, class, awareness and mood (plus personalities through `Mentoring.personalityFactor`). In season it scales a freshman's weekly growth from 0.85x (poor) to 1.2x (great), 0.9x with no veteran; an average pairing is about 1.0x, so computer teams (which keep the baseline) stay balanced. In the offseason a good mentor can add +1 or +2 overall. Pairs reset each year.
- The player also picks a **focus** for the week (for example passing game, run defense) which gets a modest extra share of the development gains (Fundamentals spreads them evenly).
- Energy recovers between weeks; bye weeks recover more.

## Game plan
- A short scouting report on the opponent in plain sentences (for example "Blitzes often on 3rd down", "Weak against the run").
- The player picks **2 or 3** points to prepare for. Each gives a small bonus on matching plays in the game.
- More practice time on the game plan means a bigger bonus but less development.
- **Matchup adjustments** (Daniel, December 2026: part of scouting). The report lists key players on film (their top target, their quarterback's legs, their best pass rusher, your top target) and what their staff will likely do against you. Pick up to 2 adjustments per side you run: shadow their best receiver with your top corner, double him with a safety over the top, spy the quarterback, slide and chip their best pass rusher, feed your best receiver. Each has a cost (other corners on other receivers; less deep help and run support; one fewer rusher or zone defender; the back and tight end release late; the defense expects it). If you don't pick, your staff does, only against players worth it. Computer staffs pick by the same rules. Changeable at halftime.


## Film room (December 2026)
- Each game week, an optional Film room (Week screen and Game plan screen) shows 6 clips of the next opponent's favorite calls, tagged by down and distance (1st and 10, 3rd and 8, 3rd and 2, 2nd and 7, 3rd and 5, 2nd and 3). Calls are drawn from the same weights the computer coaches use in games.
- Head coach: 3 clips of their offense and 3 of their defense. OC: 6 of their defense. DC: 6 of their offense.
- One easy question per clip: name the formation (3 choices, never two look-alikes), the kind of play from its route art (4 choices, one per family: run, short pass, shot, screen), the coverage (4 choices), or count the deep safeties. After answering: what they ran, the tell, what beats it, and how often they call it in that situation.
- Answers are final and the room closes at kickoff. Each right answer is a call your players recognize: +0.2 edge on snaps where the opponent uses it (game plan points are 0.3 to 0.6). Perfect film on every call is worth about 4 points of margin; a normal session about 1 to 2.
- Saved as the week's answers (`WeekPrep.filmQuiz`, save version 33). Staff never watch film for you.
## Depth chart
- A vertical list per position group, large rows dragged with the thumb.
- Each row: name, class year, overall rating, energy, injury tag, morale face.
- **Best lineup** button auto-sorts by rating, moving players who are out to the bottom (a questionable starter keeps his spot).
- Warnings when a starter is injured or very tired.

## Injuries and the injury report
- Built in `engine/.../model/Injury.kt` (injury kinds and report tags), `sim/InjuryDice.kt` (which injury and how long), `season/Injuries.kt` (report, trainer, play-or-sit, opponent report) and `GameSim` (injuries during games, `GameSetup.injuries`).
- **Real injury kinds** with real timelines: knocks (shaken up, stinger, cramps, bruise) that cost a few plays, sprains and strains (ankle 1-3 weeks, high ankle 3-6, hamstring 1-4, MCL 2-6, shoulder 1-4...), fractures (collarbone 6-10, hand 2-5, foot 6-10), and season-ending tears (ACL, Achilles). Some positions get some injuries more (QB shoulders, linemen's hands and backs, skill players' hamstrings).
- **During games**, both teams: about 1.2 players per team per game leave hurt (roughly half only for a few plays, about 0.7 miss later games), near the NCAA Injury Surveillance Program's game rates. Ball carriers, big hits and sacks are riskier; the weight room lowers the user's rate. A hurt player sits ("questionable to return", then back in or ruled out); his backup plays. The clock stops for the injury and restarts on the ready signal.
- **Concussion protocol**: a concussed player is out for the rest of the game (college rule), then works through the five steps (rest, light exercise, drills, non-contact, full contact). Usually 1-2 weeks; each extra concussion in a season takes longer. Only the doctors clear him.
- **Availability report** (all FBS since 2025): probable (a knock last game, plays at 97%), questionable (one week left on a sprain or strain), doubtful (two weeks left), out. Questionable and doubtful players can **play hurt**: at about 91% / 82% with a 15% / 32% chance (less for sturdy players) of a setback of 1-2 more weeks. The user picks Play him, Sit him or Trainers decide (they play questionable players 60% of the time, doubtful 20%). Role limits apply (OC offense, DC defense).
- **Head trainer's estimate**: a range of weeks that a better training room makes sharper.
- **Opponent report**: each computer team's injuries are rolled week by week from the save's seed (about 3-4 players listed a week), so long injuries carry over, and they really miss your game.
- Older saves: earlier injuries show as "Undisclosed" and stay out until healed.

## Film grades (December 2026)
- After every game the staff grade the film: every player on your team gets a 0-100 grade (60s average, 70s good, 80s very good, 90+ elite, under 50 a rough day). Graded snap by snap from what happened on each play (blocks held or beaten, routes won, throws on target, tackles, pass breakups, penalties), with better players winning more reps. Grading uses its own dice, so it never changes a game.
- Players need 6 snaps to be graded; kickers and punters are graded on every kick.
- Season grade = the games averaged by snaps; trend = last two games against the rest of the season.
- Where it shows: Film grades screen (Team tab, the depth chart's Film button), a Film column on the depth chart, a Film grade row in the starter-versus-backup comparison, the player page (game by game), and the top and bottom grades on the final score screen.
- The staff flag a backup who outgrades a starter by 8+ (both graded in 2+ games) and a starter in a slump. They only advise; grades don't move the depth chart by themselves.

## Player morale and chemistry
Goal: adds story and stakes without pulling focus from football. At most **one event per week** to respond to, and every event can be answered in one tap.
- Each player shows a happy / neutral / upset face. Upset players play slightly worse and may transfer after the season.
- Main causes: playing time compared to their rating and expectations, winning, and benching a star.
- **Team chemistry** meter (low / OK / high). High chemistry gives a small boost in close games; low chemistry raises fumbles, penalties and missed assignments slightly. It rises with wins and fair playing time, falls with losing streaks and unhappy stars.
- **Position group chemistry** (for example offensive line, secondary): grows when the same players start together week after week, so constant depth chart shuffling has a cost.
- **Chemistry events**, shown in the Locker Room tile as a short card with 2 or 3 choices. Examples: a senior asks for more snaps; two receivers argue over targets; a team captain calls a players-only meeting after a loss; a freshman thinks about transferring. Each choice has a clear small effect.
- Events are optional. Ignoring one lets staff pick a neutral answer.

## Team captains and leaders
Owner's call (December 2026): captains steady chemistry, with no big penalty and no luck involved.
- Every player has a **Leadership** number (on his player page), from class year, fifth-year status (a senior in his fifth season under the NCAA five-in-five rule), awareness, overall, weeks in a row as a starter, and a fixed "natural leader" trait.
- **Preseason vote**: before every season the players vote 4 captains, 2 on offense and 2 on defense. The vote shares are shown in the Locker Room. Captains stay captains all season.
- **Coach's pick**: once a season the head coach may replace one captain with his own pick, for a small team chemistry cost (2 points). As OC or DC the user sees the captains but can't change them (December 2026 QA follow-up; the computer head coach owns that call).
- **Steadiness** (Young / Solid / Strong) comes from the captains' average leadership. Steady captains:
  - cut chemistry drops after a loss, unhappy stars or a rivalry loss by up to 2 points (never turn a drop into a gain);
  - pull team chemistry below 50 back up by 1 or 2 points a week (never above 50);
  - talk to the best unhappy teammate once a week so he plays without the upset penalty that week.
- Captains call the players-only meeting event.
- **Injuries never cost leadership**: a hurt captain still counts in full. Nothing about captains is random during the season.
- Old saves hold their vote the first time they load (save version 26).

### Player personalities
Every player has one personality, shown on his profile (and on a recruit's page once scouted twice). It is worked out from his name and home state (`model/Personality.kt`), so it never changes, follows a recruit after he signs, and needs nothing in the save. Effects are modest:
- **Steady** (about 42%): no special effects.
- **Film junkie** (11%): grows about 15% faster in in-season practice.
- **Coaster** (10%): grows about 15% slower; slightly likelier to transfer. Growth effects apply to your own players only and average out across a roster.
- **Team first** (12%): only upset about playing time when 10+ overall better than the starter (normal is 5), ignores criticism at the podium, rarely transfers.
- **Leader** (8%): +10 leadership, so teammates are much more likely to vote him a captain (see Team captains below).
- **Hothead** (9%): upset when 3+ better than the starter; criticized at the podium, he fires back (-2 team chemistry).
- **Diva** (8%): upset sitting behind anyone rated lower; praised at the podium, the room loses 1 chemistry; most likely to enter the portal.

## Role limits
- **Head coach:** controls all four tiles for the whole team.
- **OC or DC:** controls practice focus, game plan and depth chart for their side of the ball only. The computer head coach sets practice intensity and handles the other side.

## Discipline and academics (December 2026)

Daniel asked for discipline, suspensions and academics, at realistic frequencies. Built in `engine/.../season/Discipline.kt`.

- **Team rules** (about 2 a season): missed curfew, skipped meetings, late to practice. Head coach chooses: handle it in-house, suspend 1 game, suspend 2 (repeat offender), or dismiss (third strike). Giving a repeat offender another pass costs chemistry.
- **Arrests** (about one every two seasons; 30% felonies): suspend indefinitely until the case settles (2-4 weeks, charges often dropped), suspend 1 game (misdemeanor), dismiss, or let him play (hot seat rises, a lot for a felony).
- **Not your call**: the conference suspends a player ejected for fighting (about 1 game in 60); the NCAA suspends players who bet on sports for 10-30% of a season (very rare; the ban on pro sports betting stayed in place after November 2025).
- As OC or DC, the computer head coach decides, the way most real coaches do. Unanswered cases are handled by staff at kickoff.
- Suspended and ineligible players practice but don't dress. Suspensions count games played (not byes) and carry into bowls and next season.
- **Academics**: every player has a GPA (hidden aptitude plus missed classes, study hall, tutoring and the football building's academic center). Study hall is automatic for freshmen, players under 2.50 and anyone who missed 3 classes. Week 7 midterm reports can put a key player in tutoring (skips Thursday practice). Fall grades post after the title games: under 9 hours passed means no bowl or playoff and, by football's real 9-hour rule, 4 games next season unless he catches up. Before each season the real progress-toward-degree minimums apply (1.8 into year two, 1.9 into year three, 2.0 after) with summer school saving most near-misses.
- Measured over 9 simulated seasons: about 2.5 team-rule cases and 0.2-0.5 arrests a season; about 1.3 players miss the postseason for grades and 0.8 sit a whole season (real teams lose 1-3 a year to grades); about 8 player-games missed a season in all.
- Shown in the Locker room (Team tab): the decision card, who is out, team GPA, the academic watch list and the season's log. GPA and status are on each player page; the roster shows "Suspended" or "Academically ineligible".
