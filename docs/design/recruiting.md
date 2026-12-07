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
| Early signing day | December | Committed recruits can sign. Big reveal screen |
| Late period + signing day | February | Leftover targets decide. Final reveal screen |
| Roster turnover | Before spring | Seniors leave, early NFL entries, walk-ons fill gaps |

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

## Scouting fog
- Unscouted: only a star range (for example "3 to 4 stars") and position.
- Each scouting action narrows the ranges. Fully scouted shows true ratings and potential.
- There's a small chance of hidden gems (low stars, high potential) and busts.
- Scouting reveals the ratings and potential described in `world-data.md`. The hidden development trait stays hidden even after full scouting and is revealed only after he joins your team.

## Junior college and international recruits
Daniel approved this in December 2026 (second feature list, item 12). Numbers aim for real life; counts and places are in `datapack/recruit_origins.json`.
- **Junior college (JUCO)**: about 30 a cycle from real JUCO powers (Kansas, Mississippi, California, Iowa and so on). Two to four stars (a five-star is rare). More polished than high schoolers with the same stars but with less growth left. Most arrive as juniors with two seasons to play, some as sophomores with three. Every one wants playing time. College film means scouting starts one step in. They have their own JUCO ranking, not the national high school ranking. NIL deals run only as long as their eligibility. December signees usually enroll midyear (about 2 in 3), and academy punters about half the time.
- **Australian punters**: about 8 a cycle (mostly punters, some kickers) from the punting academy. Aged 21 to 26, polished right away, still freshmen with four seasons. Scouting starts two steps in.
- **Other international prospects**: about 10 a cycle, Canada most often, then European NFL academies, Africa camps and rugby converts; mostly linemen, tight ends and linebackers. Raw today with big upside; with little film their rating range is wider until scouted. Distance from home isn't one of their motives.
- They use the same board, offers, visits, signing days and NIL as everyone else, and rival schools chase them too. The Find prospects list has JUCO and International filters.

## Transfer portal
- After the season, each player has a chance to enter, which goes up with low playing time, low morale, a coaching change, or a better NIL offer elsewhere.
- You can spend hours and an NIL raise to **keep** a player before he enters. Rival schools may bid on your stars once they enter.
- Portal players use the same board and motives in a compressed window, and their ratings are fully visible.

## NIL (full bidding)
- **Collective budget:** each program has a yearly NIL budget. It starts from prestige in the data folder and grows with wins, TV exposure and booster deals.
- **Boosters:** a few named (generated) boosters per school. Winning, beating rivals and big bowl games raise their donations. You can spend recruiting hours on a "booster pitch" to unlock extra money. Boosters may attach wishes (for example "land an in-state QB") that pay a bonus if met.
- **Bidding:** every recruit and portal player has an NIL asking price, which depends on stars, position and how much he cares about NIL. You make an NIL offer when you offer a scholarship. Rival schools (AI) bid too. The prospect card shows the bidding race as ranges (for example "top offer: $150K to $250K"), not exact rival numbers.
- **Raising bids:** you can raise your bid during the week. Each raise costs a little recruiting time, so you can't spam it.
- **Deals are multi-year:** signed deals take money from future budgets too, so overspending on one class hurts the next. A "cap sheet" screen shows committed money by year.
- **Current players:** players can ask for a raise after a breakout season. Refusing raises the chance that they enter the portal. Rivals can try to poach them with bigger offers in the portal window.
- **Role limits:** as OC or DC you can propose NIL amounts for your side, but the AI head coach approves the money (same as offers).
- **Speed option:** a "let staff handle NIL" button auto-bids within a limit you set, so the money game never has to slow you down.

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
5. **Signing day reveal**: recruits are revealed one at a time with a tap. Ends with the class ranking.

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
