# Look and feel: "Saturday Broadcast"

Chosen by Daniel on 2026-12-05. Mockups (four candidate looks, this is option A):
https://claude.ai/artifact/SRCZNjBnFVzMPiF8fCDejS

## The idea
The game should feel like a Saturday college football TV broadcast: dark screens,
bold sports type, a score bar at the top, and the player's team colors used boldly.

## Colors
| Use | Color |
|---|---|
| Main background | `#0B1530` (deep navy) |
| Darkest bars (score bar, bottom nav, info boxes) | `#050B1C` |
| Cards and buttons | `#16244A` |
| Highlight / "coach's pick" / down-and-distance banner | `#FFC72C` (broadcast gold) |
| Main text | `#FFFFFF` |
| Secondary text | `#C8D0E6` |
| Field green | `#1E6B34`, with `#2E8A47` border |
| Line of scrimmage | `#4FA8FF` |
| First-down line | `#FFC72C` |

Team colors (home and away) come from the team data folder, never from code.
They fill each team's half of the score bar and tint team-specific screens.
The mockup's red `#8C1D2F` and blue `#1F4E8C` are placeholders for those.

## Type
- Headlines, scores, play names, banners: **Oswald** (bold, upper case).
- Everything else: **Inter**.
- Both are free Google Fonts (open license), safe to ship in the app.

## Layout rules
- Portrait only, one-handed: main actions sit in the bottom two-thirds of the screen.
- Score bar always visible during games at the top.
- Bottom navigation bar for the main sections.
- Buttons at least 48 dp tall. Play-call buttons are large cards in a 2-column grid.
- Rounded corners: 8 dp on buttons and cards, 10 dp on the field view.
- Selected or recommended items get a gold border, not a different shape.

## Still to decide
- Sound: crowd and band audio during games, or quiet with button clicks only.
- Vibration on big plays or play results.
- Play presentation: animated dots on the field, or text results only.
- Whether non-game screens (practice, depth chart, recruiting) keep the full
  broadcast style or use a calmer version of it.
