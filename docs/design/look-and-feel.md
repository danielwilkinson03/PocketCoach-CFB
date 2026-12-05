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

## Accessibility (December 2026)
- Text size setting (Normal 100%, Large 115%, Largest 130%) multiplies the phone's own font scale for every screen. New screens must still fit at Largest: avoid fixed heights that clip text, or let text wrap or ellipsize.
- Colorblind mode: play art switches to the Okabe-Ito palette (first read yellow, runs/rush orange, deep zone sky blue, hook zone bluish green, flat zone pink) and adds shape cues so nothing relies on color alone: filled circle for the first read, solid/dashed/dotted outlines for deep/hook/flat zones. `Pc.Good`/`Pc.Bad` become blue/orange. Use `Pc.Good`/`Pc.Bad` (never raw green/red) for good/bad meaning so new screens follow the setting.

## Sound (decided 2026-12-05)
Full game-day audio during games: crowd noise and a marching band.
- **Dynamic, not looped.** The crowd reacts to each play's outcome (groan on a sack,
  roar on a long gain, explosion on a touchdown, stunned quiet on a pick-six).
- **Game situation raises the volume and tension:** close games, 4th quarter,
  red zone, 3rd and 4th downs, rivalry games get louder and more urgent.
- **Home vs away:** at home the crowd cheers your big plays and gets loud when the
  opponent has the ball; on the road your big plays meet silence or boos, and the
  crowd is loud while you are on offense (pre-snap noise).
- Band plays between plays, after scores, and at breaks; fight songs are team data
  (swappable, and real fight songs need licensing checks before release).
- Separate volume sliders for crowd, band and interface sounds, plus a mute.

## Vibration (decided 2026-12-05)
Use haptics as a real part of the feel, not decoration. The Pixel 9 Pro supports
rich, finely-tuned vibration, so use distinct patterns:
- Light tick on every button tap and play selection.
- Snap of the ball: one crisp tap.
- Hits: strength scales with the collision (a big hit or sack is a heavy thud).
- Touchdown: a celebratory rising pattern; turnover against you: a sharp double jolt.
- Play clock under 5 seconds: soft heartbeat pulses, faster as it runs out.
- Road games: low rumble when the crowd is at its loudest.
- Kicks: a building buzz as the kick travels, a clean tap if it is good.
- A setting to turn vibration down or off.

## Showing plays (decided 2026-12-05)
Plays are shown as **moving dots on the field** (top-down, broadcast "telestrator"
feel), and the dots are the real simulation, not decoration:
- Every dot moves the way the sim resolved the play, so what you watch is what happened.
- **Pre-snap, the defense shows its real look**: formation, alignment and tells
  (a safety creeping down, a linebacker walking up to blitz, a corner pressing).
  Reading these is a core skill: see a blitz look, call a deep shot.
- **Individual defenders have tendencies** you can spot over a game (for example,
  one corner always shades inside), and calling plays that attack them works better.
- **Defenses disguise their looks** (fake blitzes, rotating safeties late), so
  tells are reliable but not perfect. Better coordinators disguise more.
  Approved 2026-12-05: Daniel wants the game as realistic as possible.
- Gameplay rules for this belong to the play-calling design; this section sets
  how it looks and that tells must be visible on the field.

## Off-field screens (decided 2026-12-05)
Recruiting, practice, depth chart, schedule and other menus use a **calmer
"studio show" version** of the broadcast style:
- Same navy backgrounds, Oswald + Inter fonts and team colors.
- No score bar, no gold banners, fewer bold upper-case headings.
- Built for scanning long lists: clear rows, generous spacing, sortable columns.
- Gold is kept for the one most important action or highlight on a screen.
- Game day switches to the full broadcast look, so games feel like an event.
