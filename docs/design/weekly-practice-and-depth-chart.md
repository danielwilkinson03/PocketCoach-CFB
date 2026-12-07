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
- The player also picks a **focus** for the week (for example passing game, run defense) which gets a modest extra share of the development gains (Fundamentals spreads them evenly).
- Energy recovers between weeks; bye weeks recover more.

## Game plan
- A short scouting report on the opponent in plain sentences (for example "Blitzes often on 3rd down", "Weak against the run").
- The player picks **2 or 3** points to prepare for. Each gives a small bonus on matching plays in the game.
- More practice time on the game plan means a bigger bonus but less development.

## Depth chart
- A vertical list per position group, large rows dragged with the thumb.
- Each row: name, class year, overall rating, energy, injury tag, morale face.
- **Best lineup** button auto-sorts by rating, skipping injured players.
- Warnings when a starter is injured or very tired.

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
- Every player has a **Leadership** number (on his player page), from class year, redshirt, awareness, overall, weeks in a row as a starter, and a fixed "natural leader" trait.
- **Preseason vote**: before every season the players vote 4 captains, 2 on offense and 2 on defense. The vote shares are shown in the Locker Room. Captains stay captains all season.
- **Coach's pick**: once a season the coach may replace one captain with his own pick, for a small team chemistry cost (2 points).
- **Steadiness** (Young / Solid / Strong) comes from the captains' average leadership. Steady captains:
  - cut chemistry drops after a loss, unhappy stars or a rivalry loss by up to 2 points (never turn a drop into a gain);
  - pull team chemistry below 50 back up by 1 or 2 points a week (never above 50);
  - talk to the best unhappy teammate once a week so he plays without the upset penalty that week.
- Captains call the players-only meeting event.
- **Injuries never cost leadership**: a hurt captain still counts in full. Nothing about captains is random during the season.
- Old saves hold their vote the first time they load (save version 20).

## Role limits
- **Head coach:** controls all four tiles for the whole team.
- **OC or DC:** controls practice focus, game plan and depth chart for their side of the ball only. The computer head coach sets practice intensity and handles the other side.
