"""
Build the game's data pack from a real-world snapshot (see fetch_espn.py).

    python3 tools/datapack/build_datapack.py <snapshot raw folder>

Writes engine/src/main/resources/datapack/:
  teams.json     schools, conferences, colors, real 2026 records/rankings, EA-style team ratings and program resources
  schedule.json  the real 2026 regular season (weeks, home/away, neutral sites, venues)
  rosters.json   real roster names, positions, class years, hometowns (ratings are generated in the game)
  bowls.json     the real 2026-27 bowl and playoff lineup
  venues.json    real stadiums: roof, turf, elevation, time zone, seating capacity (biggest crowd until fetch_stadiums.py has run), and local climate by month
                 (plus hand-kept painted field colors from venue_overrides.json)
  logos/         team logos (light and dark versions)

Everything real lives in that one folder so it can be swapped for a fictional pack if needed.
"""
import json
import os
import re
import shutil
import sys
from collections import Counter

RAW = sys.argv[1] if len(sys.argv) > 1 else "tools/datapack/raw"
ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
OUT = os.path.join(ROOT, "engine", "src", "main", "resources", "datapack")
SEASON = 2026

CONF_NAMES = {
    "Atlantic Coast Conference": "ACC", "American Conference": "American", "Big 12 Conference": "Big 12",
    "Big Ten Conference": "Big Ten", "Conference USA": "Conference USA", "FBS Independents": "Independent",
    "Mid-American Conference": "MAC", "Mountain West Conference": "Mountain West", "Pac-12 Conference": "Pac-12",
    "Southeastern Conference": "SEC", "Sun Belt Conference": "Sun Belt",
}
POWER = {"SEC", "Big Ten", "Big 12", "ACC"}
# Conference games per team in the 2026 season.
CONF_GAMES = {"SEC": 9, "Big Ten": 9, "Big 12": 9, "ACC": 8, "American": 8, "Conference USA": 8, "MAC": 8,
              "Mountain West": 8, "Pac-12": 8, "Sun Belt": 8, "Independent": 0}



def dedupe_roster(players):
    """ESPN sometimes lists a player twice (same name and position): keep one, filling blanks from the copy."""
    out, seen = [], {}
    for p in players:
        key = (p["f"], p["l"], p["pos"])
        if key not in seen:
            seen[key] = p
            out.append(p)
            continue
        kept = seen[key]
        for k, v in p.items():
            if not kept.get(k) and v:
                kept[k] = v
    return out

def venue_renames():
    """Old stadium names ESPN still uses, to the current name (venue_overrides.json "name": Reliant -> NRG Stadium)."""
    with open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "venue_overrides.json")) as f:
        return {k: v["name"] for k, v in json.load(f).get("venues", {}).items() if v.get("name")}


RENAMED = venue_renames()


def vname(name):
    return RENAMED.get(name or "", name or "")


def load(name):
    with open(os.path.join(RAW, name)) as f:
        return json.load(f)


ALIASES = {"App State": "appalachian-state", "Florida International": "fiu", "Massachusetts": "umass", "San José State": "san-jose-state"}


def slug(s):
    import unicodedata
    if s in ALIASES:
        return ALIASES[s]
    s = unicodedata.normalize("NFKD", s).encode("ascii", "ignore").decode()
    s = s.lower().replace("&", "-").replace("'", "").replace(".", "")
    s = re.sub(r"[()]", "", s)
    s = re.sub(r"[^a-z0-9]+", "-", s).strip("-")
    return s


def main():
    old = {}
    old_path = os.path.join(OUT, "teams.json")
    if os.path.exists(old_path):
        for t in json.load(open(old_path))["teams"]:
            old[t["school"].lower()] = t
            old[t["id"]] = t

    fpi = load("fpi.json")
    standings = load("standings.json")
    sunbelt = load("standings_sunbelt.json")
    details = load("team_details.json")
    schedules = load("schedules.json")
    rosters = load("rosters.json")
    rankings = load("rankings.json")
    post = load("scoreboard_post.json")

    # Conference of every team (Sun Belt comes from its own standings call, then team details).
    conf_of = {}
    for c in standings.get("children", []):
        for e in (c.get("standings") or {}).get("entries", []):
            conf_of[e["team"]["id"]] = CONF_NAMES.get(c["name"], c["name"])
    for src in [sunbelt] + (sunbelt.get("children", []) if isinstance(sunbelt, dict) else []):
        for e in ((src.get("standings") or {}).get("entries", []) if isinstance(src, dict) else []):
            conf_of.setdefault(e["team"]["id"], "Sun Belt")
    for tid, d in details.items():
        g = d.get("groups") or {}
        if tid not in conf_of and g.get("id") == "37":
            conf_of[tid] = "Sun Belt"

    fpi_cat = fpi["categories"]
    fpi_names = {c["name"]: c["names"] for c in fpi_cat}
    fpi_by = {}
    for t in fpi["teams"]:
        cats = {c["name"]: dict(zip(fpi_names[c["name"]], c["values"])) for c in t["categories"]}
        fpi_by[t["team"]["id"]] = cats

    def poll(name_part):
        for p in rankings.get("rankings", []):
            if name_part in (p.get("name") or ""):
                return {r["team"]["id"]: r["current"] for r in p.get("ranks", [])}
        return {}
    cfp = poll("Playoff")
    ap = poll("AP")

    teams = []
    id_map = {}
    for tid, d in details.items():
        if tid not in fpi_by and tid not in conf_of:
            continue
        school = d.get("location") or d.get("displayName")
        prev = old.get(school.lower()) or old.get(slug(school))
        team_id = prev["id"] if prev else slug(school)
        id_map[tid] = team_id
        conf = conf_of.get(tid, "Independent")
        f = fpi_by.get(tid, {})
        fv = (f.get("fpi") or {}).get("fpi", -10.0)
        eff = f.get("efficiencies") or {}
        tot_eff = eff.get("totefficiency", 50.0)
        off_eff = eff.get("offefficiency", 50.0)
        def_eff = eff.get("defefficiency", 50.0)
        rec = next((r for r in d.get("record", []) if r.get("type") == "total"), {})
        stats = rec.get("stats", {})
        # Home stadium: the most common venue for home games that aren't at neutral sites.
        venues = Counter()
        city = state = ""
        for g in schedules.get(tid, []):
            me = next((x for x in g["teams"] if x["id"] == tid), None)
            if me and me.get("homeAway") == "home" and not g.get("neutral") and g.get("venue"):
                venues[g["venue"]] += 1
                city, state = g.get("city") or city, g.get("state") or state
        stadium = venues.most_common(1)[0][0] if venues else ""

        # Program standing: long-term brand (the earlier hand-built pack) blended with how good they are right now.
        now = max(5, min(99, 50 + fv * 1.55))
        brand = prev.get("brand", prev["prestige"]) if prev else (45 if conf in POWER else 24)
        prestige = round(0.5 * brand + 0.5 * now)
        # EA-style team overall: today's strength first, a little brand.
        ovr_now = 76 + fv * 0.55
        ovr = round(0.85 * ovr_now + 0.15 * (55 + brand * 0.38))
        ovr = max(58, min(95, ovr))
        off = max(55, min(97, round(ovr + (off_eff - tot_eff) * 0.12)))
        dfn = max(55, min(97, round(ovr + (def_eff - tot_eff) * 0.12)))
        stars = 0.5
        for cut, s in [(90, 5), (87, 4.5), (84, 4), (81, 3.5), (78, 3), (75, 2.5), (72, 2), (69, 1.5), (66, 1)]:
            if ovr >= cut:
                stars = s
                break
        # Program resources (1-99) and a yearly NIL pool in millions of dollars.
        p4 = conf in POWER or team_id == "notre-dame"
        facilities = max(20, min(99, round(brand * 0.7 + (25 if p4 else 5))))
        nil = round((8 + brand * 0.14) if p4 else (1 + brand * 0.06), 1)
        teams.append({
            "id": team_id, "espnId": tid, "school": school, "nickname": d.get("name") or "",
            "abbr": d.get("abbreviation") or school[:4].upper(), "conference": conf,
            "primaryColor": "#" + (d.get("color") or "333333").upper(),
            "secondaryColor": "#" + (d.get("alternateColor") or "CCCCCC").upper(),
            "state": state or (prev or {}).get("state", ""), "city": city,
            "stadium": stadium, "prestige": prestige, "brand": brand,
            "rating": ovr, "offenseRating": off, "defenseRating": dfn, "stars": stars,
            "facilities": facilities, "nilBudget": nil,
            "fpi": round(fv, 1), "fpiRank": int((f.get("fpi") or {}).get("fpirank", 0) or 0),
            "wins": int(stats.get("wins", 0)), "losses": int(stats.get("losses", 0)),
            "apRank": ap.get(tid, 0), "cfpRank": cfp.get(tid, 0),
            "logo": f"logos/{team_id}.png", "logoDark": f"logos/{team_id}_dark.png",
        })
    teams.sort(key=lambda t: t["school"])
    confs = sorted({t["conference"] for t in teams})
    pack = {
        "season": SEASON,
        "note": "Real school data as of December 2026 (ESPN public data). Swap this whole folder for a fictional pack if licensing requires.",
        "conferences": [{"name": c, "championshipGame": c != "Independent", "confGames": CONF_GAMES.get(c, 8)} for c in confs],
        "teams": teams,
    }

    # Real 2026 regular season. Week numbers follow ESPN (week 1 includes "week zero").
    # ESPN gives kickoff in UTC; a game's date is the local date at the stadium (a Saturday night game in the West
    # or in Hawaii is already Sunday in UTC).
    stadium_tz = venue_time_zones()
    games = {}
    champs = []
    for tid, sched in schedules.items():
        for g in sched:
            if g.get("seasonType") != 2 or g["id"] in games:
                continue
            home = next((x for x in g["teams"] if x["homeAway"] == "home"), None)
            away = next((x for x in g["teams"] if x["homeAway"] == "away"), None)
            if not home or not away:
                continue
            hid = id_map.get(home["id"], "fcs")
            aid = id_map.get(away["id"], "fcs")
            if hid == "fcs" and aid == "fcs":
                continue
            fcs_name = ""
            if hid == "fcs" or aid == "fcs":
                nm = g.get("name") or ""
                parts = nm.split(" at ")
                if len(parts) == 2:
                    fcs_name = parts[1] if hid == "fcs" else parts[0]
            week = g.get("week") or 1
            # ESPN's week 1 also holds "week zero" (late August); give week zero its own slot.
            if not (week == 1 and (g.get("date") or "") < f"{SEASON}-09-01"):
                week += 1
            label = ""
            notes = [n for n in g.get("notes") or [] if n]
            if notes:
                label = notes[0]
            if "Championship" in label:
                champs.append({"conference": conf_of.get(home["id"], ""), "venue": vname(g.get("venue")), "city": g.get("city") or "",
                               "date": local_date(g.get("date"), g.get("venue"), stadium_tz), "neutral": bool(g.get("neutral"))})
                continue
            if hid in ("army", "navy") and aid in ("army", "navy"):
                label = "Army-Navy Game"
            games[g["id"]] = {
                "week": week, "home": hid, "away": aid, "neutral": bool(g.get("neutral")),
                "conference": bool(g.get("conf")) or (hid != "fcs" and aid != "fcs" and conf_of.get(home["id"]) == conf_of.get(away["id"]) and conf_of.get(home["id"]) not in (None, "FBS Independents")),
                "venue": vname(g.get("venue")), "city": g.get("city") or "", "date": local_date(g.get("date"), g.get("venue"), stadium_tz),
                "label": label, "fcsName": fcs_name, "kickoff": g.get("date") or "",
            }
    champs = list({c["conference"]: c for c in champs}.values())
    # Ordered by the UTC kickoff date, as before local dates, so the pack's game order stays the same.
    sched_list = sorted(games.values(), key=lambda x: (x["week"], x["kickoff"][:10], x["home"]))
    # Regular-season games played after the conference title games (Army-Navy, the second Saturday of December):
    # marked, so the game keeps them the week after title weekend; they don't count toward the regular weeks.
    last_title = max((c["date"] for c in champs if c["date"]), default="")
    for x in sched_list:
        if last_title and x["date"] > last_title:
            x["afterTitleGames"] = True
    max_regular = max(x["week"] for x in sched_list if not x.get("afterTitleGames"))

    # Real rosters.
    roster_out = {}
    for tid, r in rosters.items():
        if tid not in id_map:
            continue
        roster_out[id_map[tid]] = dedupe_roster([
            {"f": p["first"], "l": p["last"], "pos": p["pos"], "yr": p["year"], "ht": int(p["ht"] or 0), "wt": int(p["wt"] or 0),
             "st": p["state"] or "", "no": p["jersey"] or ""}
            for p in r if p.get("first") and p.get("last") and p.get("pos")
        ])

    # Real bowl and playoff lineup.
    bowls = []
    for e in post.get("events", []):
        comp = e["competitions"][0]
        note = next((n.get("headline") for n in comp.get("notes", []) if n.get("headline")), "")
        if not note or "Celebration" in note:
            continue  # HBCU FCS game
        kind = "bowl"
        if "First Round" in note:
            kind = "cfp_r1"
        elif "Quarterfinal" in note:
            kind = "cfp_qf"
        elif "Semifinal" in note:
            kind = "cfp_sf"
        elif "National Championship" in note:
            kind = "cfp_final"
        name = note
        m = re.search(r"at the (.*?)( Presented by.*)?$", note)
        if kind in ("cfp_qf", "cfp_sf") and m:
            name = m.group(1)
        bowls.append({"name": short_bowl(name), "fullName": note, "kind": kind,
                      "venue": vname((comp.get("venue") or {}).get("fullName")),
                      "city": ((comp.get("venue") or {}).get("address") or {}).get("city") or "",
                      "date": e["date"][:10]})

    # Real stadiums and their local climate (weather on game day, crowd size for the stadium pulse).
    venues_out = build_venues(schedules)

    if os.path.exists(os.path.join(OUT, "logos")):
        shutil.rmtree(os.path.join(OUT, "logos"))
    os.makedirs(os.path.join(OUT, "logos"))
    for tid, team_id in id_map.items():
        for kind, suffix in (("default", ""), ("dark", "_dark")):
            src = os.path.join(RAW, "logos", f"{tid}_{kind}.png")
            if os.path.exists(src):
                shutil.copy(src, os.path.join(OUT, "logos", f"{team_id}{suffix}.png"))

    def dump(name, obj):
        with open(os.path.join(OUT, name), "w") as f:
            json.dump(obj, f, indent=1, ensure_ascii=False)
            f.write("\n")
    dump("teams.json", pack)
    dump("schedule.json", {"season": SEASON, "regularWeeks": max_regular, "games": sched_list, "championships": champs})
    with open(os.path.join(OUT, "rosters.json"), "w") as f:
        json.dump(roster_out, f, separators=(",", ":"), ensure_ascii=False)
    dump("bowls.json", {"season": SEASON, "bowls": bowls})
    if venues_out:
        dump("venues.json", {"venues": venues_out})
        if os.path.exists(os.path.join(RAW, "stadiums", "stadiums.json")):
            import build_stadiums  # real seating capacities and stadium locations (fetch_stadiums.py)
            build_stadiums.build(os.path.join(RAW, "stadiums"))
    if os.path.exists(os.path.join(RAW, "nfl", "teams.json")):
        import build_nfl
        build_nfl.build(RAW)
    print(f"{len(teams)} teams, {len(sched_list)} games (weeks 1-{max_regular}), {sum(len(v) for v in roster_out.values())} players, {len(bowls)} bowl/playoff games")


def venue_time_zones():
    """Each stadium's time zone, from the snapshot's venues.json (or the data pack's, when the snapshot has none)."""
    path = os.path.join(RAW, "venues.json")
    if os.path.exists(path):
        return {name: v.get("timezone") or "" for name, v in load("venues.json").items()}
    path = os.path.join(OUT, "venues.json")
    if os.path.exists(path):
        with open(path) as f:
            return {v["name"]: v.get("timezone") or "" for v in json.load(f).get("venues", [])}
    return {}


def local_date(kickoff, venue, stadium_tz):
    """The calendar date of a kickoff at the stadium (yyyy-mm-dd); US Eastern when the stadium's zone is unknown."""
    from datetime import datetime
    from zoneinfo import ZoneInfo
    kickoff = kickoff or ""
    try:
        when = datetime.fromisoformat(kickoff.replace("Z", "+00:00"))
    except ValueError:
        return kickoff[:10]
    if when.tzinfo is None:
        return kickoff[:10]
    try:
        zone = ZoneInfo(stadium_tz.get(venue or "") or "America/New_York")
    except Exception:
        zone = ZoneInfo("America/New_York")
    return when.astimezone(zone).date().isoformat()


def build_venues(schedules):
    path_v = os.path.join(RAW, "venues.json")
    path_c = os.path.join(RAW, "climate.json")
    if not os.path.exists(path_v):
        print("no venues.json in the snapshot: venues not rebuilt")
        return None
    venues = load("venues.json")
    climate = load("climate.json") if os.path.exists(path_c) else {}
    # Hand-kept facts no free source has (painted field colors), merged in by stadium name.
    with open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "venue_overrides.json")) as f:
        overrides = json.load(f).get("venues", {})
    crowd = Counter()
    for evs in schedules.values():
        for e in evs:
            try:
                att = int(e.get("attendance") or 0)
            except (TypeError, ValueError):
                att = 0
            if e.get("venue") and att > crowd[vname(e["venue"])]:
                crowd[vname(e["venue"])] = att
    out = []
    for name, v in sorted(((vname(n), v) for n, v in venues.items()), key=lambda x: x[0]):
        key = f"{v.get('city')}|{v.get('state') or ''}"
        rec = {
            "name": name, "city": v.get("city") or "", "state": v.get("state") or "",
            "indoor": bool(v.get("indoor")), "turf": v.get("grass") is False,
            "elevationFt": int(v.get("elevationFt") or 0), "lat": v.get("lat") or 0.0,
            "timezone": v.get("timezone") or "", "capacity": crowd.get(name, 0),
            "climate": climate.get(key, {}),
        }
        turf_color = overrides.get(name, {}).get("turfColor")
        if turf_color:
            rec["turfColor"] = turf_color
        out.append(rec)
    missing = sorted(set(overrides) - set(RENAMED) - {r["name"] for r in out})
    if missing:
        print(f"venue_overrides.json names stadiums not in the snapshot: {', '.join(missing)}")
    print(f"{len(out)} venues, {sum(1 for r in out if r['indoor'])} indoor, {sum(1 for r in out if r['climate'])} with climate")
    return out


def short_bowl(note):
    n = note
    for sponsor in ["Cricket ", "IS4S ", "TransPerfect ", "CURE Auto Insurance ", "Union Home Mortgage ", "Sanders Grossman Law ",
                    "StaffDNA ", "Radiance Technologies ", "AWM ", "Lockheed Martin ", "San Diego County Credit Union ",
                    "Isleta ", "Sheraton ", "Bad Boy Mowers ", "Wasabi ", "68 Ventures ", "Freedom Mortgage ", "JLab ",
                    "Valero ", "TaxSlayer ", "Liberty Mutual ", "Tony the Tiger ", "Kinder's ", "Ethos ", "SERVPRO ",
                    "Snoop Dogg ", "AutoZone ", "Goodyear ", "Chick-fil-A ", "Capital One ", "Allstate ", "Vrbo ", "Famous "]:
        if n.startswith("68 Ventures"):
            break
        n = n.replace(sponsor, "")
    n = n.replace(" Presented by Prudential", "").replace(" Presented by AT&T", "").replace("Cotton Bowl Classic", "Cotton Bowl")
    return n.strip()


if __name__ == "__main__":
    main()
