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

## Off-field screens: "Front Office" (decided 2026-12-05, replaces the "studio show" look)
Daniel wanted the menus to feel like a full management sim, not a phone game. He picked
direction D ("Front Office") with the analysis panels from direction F. Mockups:
https://claude.ai/artifact/4iDPb34cRwvCMRjcRcDVy1

Everything away from the field (home, squad, depth chart, recruiting, league, career,
offseason, menus) uses it. Game day keeps the full broadcast look above, so games feel like an event.

**Look**
- Graphite, not navy: background `#111316`, top and bottom bars `#0D0F12`, panels `#181B1F`,
  raised rows `#1F2328`, panel borders `#2A2F36`, row dividers `#22262C`.
- Text `#ECEEF1`, secondary `#A3AAB4`, muted `#7D8590`.
- Status colors: good `#6CC28A`, needs-you amber `#E5B04A`, bad `#E0645F`.
  The other team in comparisons is blue `#6C8FD6`.
- School colors (decided Dec 2026): inside a career every Front Office screen wears the coached
  school's two colors, worked out by `engine/.../model/TeamTheme.kt` from the data folder:
  - Top bar (and the status bar above it): the school color that carries white text at 4.5:1;
    if neither does, the primary darkened until it does (pale gold schools get their dark color here).
  - A 3 dp stripe under the bar and the accent (main action, selected tab underline, links, "you"
    in charts): the other school color if it reads on graphite at 4.5:1, else brightened until it does.
  - The main button on the bar: the accent, or white with bar-colored text when the accent is too
    close to the bar (crimson and white schools).
  - Backgrounds, panels and lines are graphite tinted 7-12% toward the bar color. Text colors and
    good/bad colors never change.
- Menus with no school picked (title, new career, exhibitions, historic moments, clinic from the
  title) use the menu look `TeamTheme.DEFAULT_MENU` (Daniel picked it Dec 2026): black bar and metallic gold `#D4AF37`, with a diagonal sheen (deep gold, highlight, gold) on the stripe, main buttons, title label and default icon. Not yellow or mustard. Black-and-white and
  red-and-white options exist as `MenuLook` values. Game day keeps the Saturday Broadcast palette.
- App icon: a coach headset (original artwork) in the school's bar color and button color. The
  player picks a school under "App icon"; one launcher activity-alias per color pair, one enabled.
- Type: **IBM Plex Sans** for text and tables, Plex at condensed width for small caps labels and
  column headers, **JetBrains Mono** for numbers in analysis panels. All free, open license.
- Flat panels with 1 dp hairline borders and 4 dp corners. No big rounded cards, no gold
  buttons, no emoji or star glyphs (star ratings are small squares).

**Layout**
- Top bar on every section: team logo, title, "season · week · record · rank", and a
  **Continue** button (goes to game day, or to next week on a bye). Detail screens get a back arrow.
- Bottom navigation with five thin line icons: Home, Squad, Recruiting, League, Career.
  Schedule and rankings live together under League.
- Text sub-tabs with an accent underline switch views inside a section (Roster / Depth chart /
  Locker room, My board / Find prospects / NIL, Schedule / Rankings & standings).
- Lists are tables: column headers in small caps, one row per player, team or prospect,
  hairline dividers, rows at least 48 dp tall.
- Home is: next match (with a ratings table for both teams), the matchup read, preparation
  (practice, game plan, depth chart, locker room as rows with a "Staff do the rest" link),
  an inbox from your staff and the wire, and season goals with the hot seat.

**Analysis panels** (from direction F, shown where you make a decision)
- Matchup on Home: model win probability, projected score, and unit edges (run game, pass
  game, protection, run defense, pass defense, pass rush) as bars that grow toward whoever
  has the edge. The worst mismatch is flagged in amber.
- Depth chart: the starter (or last starting spot) side by side with the next two backups,
  skill by skill, best value in each row lit, with a one-tap "Start" when a backup is better.
- Prospect page: a line chart of his interest in you and in the top rival over recent weeks,
  scouted skills as rating bars, and his wants graded for you and the leading school.
