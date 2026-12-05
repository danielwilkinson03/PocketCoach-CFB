# Recruiting and roster turnover

Status: DRAFT. It's built on the recommended options and is waiting on Daniel's picks for the four open decisions below.

## Open decisions
| # | Question | Draft assumes |
|---|----------|---------------|
| 1 | How a recruiting week plays out | Weekly time budget plus recruit motives |
| 2 | How recruiting changes for OC/DC | Own side of the ball, smaller budget, HC can overrule |
| 3 | Transfer portal and NIL depth | Both included, kept simple |
| 4 | Recruit ratings | Hidden until scouted |

## Goals
- A recruiting week takes about 2 to 3 minutes on a phone, one-handed, in portrait.
- Choices matter: limited time, limited scholarships, limited NIL money.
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

## Transfer portal
- After the season, each player has a chance to enter, which goes up with low playing time, low morale, a coaching change, or a better NIL offer elsewhere.
- You can spend hours and NIL to **keep** a player before he enters.
- Portal players use the same board and motives in a compressed window, and their ratings are fully visible.

## NIL (simple)
- Each program has a yearly **NIL pot**, set by program prestige from the data folder.
- You can attach an NIL amount to an offer or a retention pitch. It boosts players with the NIL motive most.
- When the money's gone, it's gone. You can't bid against other schools one by one.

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
2. **Prospect card**: ratings (or ranges), motives, the top-3 schools race, and buttons to call, scout, offer, visit or add NIL.
3. **Week summary**: who moved up or down, new commits and decommits.
4. **Signing day reveal**: recruits are revealed one at a time with a tap. Ends with the class ranking.

## Data
- Prospect names are randomly generated each year.
- School grades, prestige and NIL tiers live in the shared team data folder, not in game logic (licensing rule in CLAUDE.md).

## Save format
- Recruiting state (board, interest values, commits, NIL left) is part of the season save and follows the save migration rule in CLAUDE.md.
