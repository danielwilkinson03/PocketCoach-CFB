# Recruiting and roster turnover

Status: agreed with the owner (Daniel), December 2026.

## Decisions
| # | Question | Decision |
|---|----------|---------------|
| 1 | How a recruiting week plays out | weekly time budget plus recruit motives |
| 2 | How recruiting changes for OC/DC | Own side of the ball, smaller budget, HC can overrule |
| 3 | Transfer portal and NIL depth | transfer portal plus full NIL bidding |
| 4 | Recruit ratings | hidden until scouted |

## Goals
- A recruiting week takes about 2 to 3 minutes on a phone, one-handed, in portrait.
- Choices matter: limited time, limited scholarships, and a real NIL money game with bidding wars.
- It produces stories: hidden gems, late flips, and stars lost to rivals.

## Calendar
| Phase | When | What happens |
|-------|------|--------------|
| Board building | Preseason | Scout the national pool and add up to 35 prospects to your board |
| In-season recruiting | Weeks 1 to 13 | Spend weekly hours. Home games allow game-day visits |
| Transfer portal | After the bowl games | A short window (about 3 "days") to lose and add transfers |
| Early signing day | First Wednesday of December | Commits sign, clear favorites announce live, some commits flip, the rest wait. Signing Day show |
| Late period + signing day | First Wednesday of February | Everyone left decides. Signing Day show |
| Roster turnover | Before spring | Seniors leave, early NFL entries, walk-ons fill gaps |

## Recruiting trail (calendar, visits, camps, pipelines)
Added December 2026 (owner's pick from the feature list). Code: `engine/.../season/RecruitingTrail.kt`.

| Period | When in the game | Rules |
|--------|------------------|-------|
| Quiet | Spring and summer | Campus visits only. Summer camp runs in June |
| Evaluation | Weeks 1 to two before the end of the regular season | Scouting costs 2 hours (coaches watch games). Official visits on home weekends. No in-home visits |
| Contact | Rivalry week through title week, and January (portal) | In-home visits allowed |
| Dead | Bowls and National Signing Day | No visits: calls, offers, film scouting |

- **Official visits:** in season you pick the home game a prospect visits for (one per prospect). The boost lands after that game: ranked opponent, rivalry and your own top-25 rank raise it; a win adds more, a loss (worse, a blowout) cuts it. Outside the season, or with no game picked, it's a smaller campus visit right away. Staff book visits for the biggest home game left.
- **In-home visits (6 hours):** contact periods only, one per prospect, not for transfers. Big boost, +50% if he cares about the coach relationship, +15% when the head coach goes.
- **Summer camp:** picked during spring practice, held when the next class is generated. Mega camp (about 40 from your region and pipelines, +1 scouting), elite position camp (about 18 top prospects at one group, +2 scouting), satellite camp (about 25 from one state, grows that pipeline). Campers warm up and are much more likely to commit over the summer. Staff run a mega camp if you don't pick.
- **Pipelines:** each state gets a strength 0 to 100, starting from where the school's real roster comes from (data pack `rosters.json`, home state at least 40). Effort on a prospect from a pipeline state counts up to 40% more, and he starts warmer. Every signee adds 6 to 12 to his state; pipelines drift back toward the base by about 3 a year. Computer schools get the same pull from their own real rosters.
- **High schools and feeders:** every prospect has a made-up high school (12 per state, bigger programs more often). Two signees from one school make it a feeder (+15% on effort). Each program starts with two home-state feeders.

## Recruiting board (core loop)
- Each week you get **recruiting hours** (for example 50 as head coach). Actions cost hours:
  - Phone call: small interest boost, cheap.
  - Scout: reveals more of his true ratings.
  - Offer scholarship: required before he can commit. Limited by open scholarships (85-man limit).
  - Official or unofficial visit: big boost, best on a home-game week. Limited per recruit.
- Every prospect has **2 or 3 motives** (playing time, proximity to home, NIL, contender, academics, coach relationship, facilities, conference prestige). You'll see each one as a hidden or revealed icon.
- Each school has **grades** on those motives (from the data folder plus dynamic results like wins and playing time).
- Interest goes up by (effort spent) × (how well your grades match his motives). Rival schools (AI) compete on the same scale.
- When a recruit's top school leads by enough, he **commits**. Commits can **flip** if interest drops (for example after a losing streak or a coaching change).

## Recommended recruits (added December 2026)
- A Recommended tab on the Recruiting screen lists up to 40 open recruits on your side of the ball that you can realistically land, ranked by landing chance times star value times position need.
- The chance (Strong / Good / Fair / Long shot) projects the race 8 weeks ahead with the real rules: your weekly gain from steady work (your grades on his motives, pipelines, feeder school, position coach) against each rival's usual pace and fit, starting from today's interest. It is cut for recruits above your program's star level (blue chips draw more big schools late), when you can't afford his ask, and when your class is full. Long shots under 8% are left off.
- Need per position compares next season's players (seniors moving on, transfers out and juniors turning pro removed, commits added) with normal roster depth and returning starters.
- Each row shows the top reasons (pipeline, distance in miles from state centers, level, motive grades, race leader, money) and a + Board button. Uses stars and the scouted range only, never hidden ratings. Read-only: nothing is saved.

## Scouting fog
- Unscouted: only a star range (for example "3 to 4 stars") and position.
- Each scouting action narrows the ranges. Fully scouted shows true ratings and potential.
- There's a small chance of hidden gems (low stars, high potential) and busts.
- Scouting reveals the ratings and potential described in `world-data.md`. The hidden development trait stays hidden even after full scouting and is revealed only after he joins your team.

## Junior college and international recruits
Daniel approved this in December 2026 (second feature list, item 12). Numbers aim for real life; counts and places are in `datapack/recruit_origins.json`.
- **Junior college (JUCO)**: about 30 a cycle from real JUCO powers (Kansas, Mississippi, California, Iowa and so on). Two to four stars (a five-star is rare). More polished than high schoolers with the same stars but with less growth left. Their JUCO seasons count toward the five-in-five limit, so most arrive as juniors with three seasons at most (two plus a fifth year), some as sophomores. Every one wants playing time. College film means scouting starts one step in. They have their own JUCO ranking, not the national high school ranking. NIL deals run only as long as their eligibility. December signees usually enroll midyear (about 2 in 3), and academy punters about half the time.
- **Australian punters**: about 8 a cycle (mostly punters, some kickers) from the punting academy. Aged 21 to 26, polished right away, still freshmen with all five seasons. Scouting starts two steps in.
- **Other international prospects**: about 10 a cycle, Canada most often, then European NFL academies, Africa camps and rugby converts; mostly linemen, tight ends and linebackers. Raw today with big upside; with little film their rating range is wider until scouted. Distance from home isn't one of their motives.
- They use the same board, offers, visits, signing days and NIL as everyone else, and rival schools chase them too. The Find prospects list has JUCO and International filters.

## Transfer portal
- After the season, each player has a chance to enter, which goes up with low playing time, low morale, a coaching change, or a better NIL offer elsewhere.
- You can spend hours and an NIL raise to **keep** a player before he enters. Rival schools may bid on your stars once they enter.
- Portal players use the same board and motives in a compressed window, and their ratings are fully visible.

## NIL (full bidding)
- **Collective budget:** each program has a yearly NIL budget. It starts from prestige in the data folder and grows with wins, TV exposure and booster deals.
- **Boosters:** a few named (generated) boosters per school. Winning, beating rivals and big bowl games raise their donations. You can spend recruiting hours on a "booster pitch" to unlock extra money. Boosters stay with the program year to year once pitched. Each season every booster names one wish sized to the job (bowl trip and top-50 class at a rebuilding school; nine wins, a top-25 class or four-star recruits at a contender; conference title or a five-star at a blue blood; beating the named rival or landing an in-state QB anywhere). A wish is decided as soon as it can be (rivalry game day, win total reached or season over, signing day). Met: one-time bonus of 40% of his gift to the NIL pool (next year's pool if after signing day), gift +10%, mood up, hot seat down a little. Missed: gift -10%, mood down, hot seat up (rival wishes most; head coach x1.0, coordinators x0.6, scaled by job pressure). A booster whose mood falls below 25 after a miss pulls his money; winning him back costs 10 hours instead of 5. Mood also follows the season against the projection and drifts back toward neutral each summer. Code: `engine/.../season/Boosters.kt`.
- **Bidding:** every recruit and portal player has an NIL asking price, which depends on stars, position and how much he cares about NIL. You make an NIL offer when you offer a scholarship. Rival schools (AI) bid too. The prospect card shows the bidding race as ranges (for example "top offer: $150K to $250K"), not exact rival numbers.
- **Raising bids:** you can raise your bid during the week. Each raise costs a little recruiting time, so you can't spam it.
- **Deals are multi-year:** signed deals take money from future budgets too, so overspending on one class hurts the next. A "cap sheet" screen shows committed money by year.
- **Current players:** players can ask for a raise after a breakout season. Refusing raises the chance that they enter the portal. Rivals can try to poach them with bigger offers in the portal window.
- **Role limits:** as OC or DC you can propose NIL amounts for your side, but the AI head coach approves the money (same as offers).
- **Speed option:** a "let staff handle NIL" button auto-bids within a limit you set, so the money game never has to slow you down.

## Revenue sharing (added December 2026)
Real rule since July 2025 (House v. NCAA settlement): schools pay players directly from a yearly pool. Numbers live in `datapack/revenue_sharing.json`.
- **Cap:** $20.5M per school in 2025-26, up 4% a year ($21.3M in 2026-27). Football gets about 75% of it.
- **Your budget:** power-conference schools (and big-brand independents) spend 80-100% of the cap, the rest 12-55% depending on their money (NIL budget in the data pack). Service academies don't share revenue.
- **Roster pay:** every player has a yearly school pay. Each player's "fair share" is his market value (steeply higher for better players and quarterbacks) scaled to what the school can spend. The Pay screen lets the head coach raise, cut or reset pay, or let staff split it. You can't spend past the budget. Cutting pay hurts morale.
- **Underpaid stars:** a player paid well under his fair share is more likely to enter the portal (up to +40% for a star, plus a little for stars far below market value).
- **Offers:** every recruit and transfer offer is school pay plus booster NIL. Recruits compare the total with rival offers. Rival bids scale with their school's spending, so rich programs bid more.
- **NIL Go:** booster NIL must clear the clearinghouse's fair range: up to 30-76% of the player's ask, higher at big-brand schools. The rest has to be school pay.
- **Next season:** returning players' pay, raises, and the school pay promised to recruits and transfers must fit under next season's budget. Raises are paid from school pay first, then booster NIL. Money left unspent at the start of a season goes to underpaid players if "staff give out leftover money" is on.
- Claude's tuning (not yet reviewed by Daniel): market value 12 x e^((overall-60)/7) $K, QB x1.9, kickers x0.25; fair share capped at 2.5x market value; underpaid below 70% of fair share.

## Role differences
| | Head coach | OC / DC |
|-|-----------|---------|
| Board | Whole roster | Own side of the ball only |
| Weekly hours | Full (e.g. 50) | Smaller (e.g. 25) |
| Offers / NIL | Final say | Recommends. The AI head coach may overrule based on budget and needs |
| Portal | Full control | Can pitch own-side transfers |

The AI head coach accepts more often when your unit performs well, which ties recruiting to career progress.

## Screens (portrait, one-handed)
1. **Board**: a scrollable list of prospects with stars, position, interest bar and motive icons. Big tap targets. Action buttons sit near the bottom of the screen.
2. **Prospect card**: ratings (or ranges), motives, the top-3 schools race, the NIL bid range, and buttons to call, scout, offer, visit or bid.
3. **NIL cap sheet**: budget left this year, money committed in future years, booster wishes.
4. **Week summary**: who moved up or down, new commits and decommits.
5. **Signing Day show** (built Dec 2026): moments revealed one at a time like draft night: signatures, live hat announcements, flips, recruits waiting for February, with a class ranking ticker. Ends with your class rank and the top 5 classes.

## Data
- Prospects are generated by the game each year (never real players, see `world-data.md`). Home state drives the proximity motive.
- All other FBS schools recruit as AI rivals using the same rules.
- School grades, prestige and NIL tiers live in the shared team data folder, not in game logic (licensing rule in CLAUDE.md).

## Save format
- Recruiting state (board, interest values, commits, NIL budget, signed deals by year, boosters) is part of the season save and follows the save migration rule in CLAUDE.md.

## Early enrollees (added December 2026)
- About half of a power program's high school signees enroll in January (5-stars and QBs most, small schools least). Only December signees can.
- Whether a recruit plans to is fixed per recruit and school (a hash, not the world's dice), shown on his page once he commits to you, and marked EE on the board.
- You can ask a commit who plans a summer arrival to enroll early: 1 hour, one ask per recruit, before he signs. Playing time and coach-relationship motives make a yes likelier; close-to-home makes it less likely.
- Early enrollees grow about 2 overall in winter and spring plus the spring practice focus; winter portal transfers get the spring focus; summer arrivals get no head start. Only early enrollees appear in the spring game news.

## Computer programs recruit for real (December 2026)

Daniel asked that computer teams' actual signing classes and portal moves become their future rosters, and that long careers feel real: some programs build dynasties, others fall off.

- Every computer team keeps its actual roster in the save (`Career.league`). On Signing Day each school signs the national-pool recruits who committed to it, then fills the rest of its class with players off the national board, as good as the school's recruiting pull. After the draft, seniors, early NFL entrants and portal transfers leave, a few backups quietly transfer out, everyone grows and moves up a class, and the class and incoming transfers join.
- The national transfer portal is made of real players from computer rosters (backups good enough to start elsewhere, small-school standouts moving up). Where they sign is where they play. Your own departures who sign with a computer school show up on its roster.
- Recruiting pull = prestige, the team's current strength and its long-term brand, plus recent finishes, head coach and NIL money measured against what's normal for a school of that prestige. Winning raises pull, which feeds more winning.
- Falls: computer head coaches retire (more likely with tenure), get fired after rough years (faster at big programs), or get hired away by bigger schools; new hires vary widely in skill. Coach skill affects recruiting, player development and game-day calls.
- Measured with 30-year headless careers on two worlds: the country's spread holds (top five ~89-92, bottom ten ~62-64), about 14 of each final top 25 repeat the next year (real: about 14), 50+ schools reach a top-10 finish, dynasties form (one school won 9 titles in a run), and blue bloods slump at times (e.g. Alabama, LSU, Michigan stretches unranked).
