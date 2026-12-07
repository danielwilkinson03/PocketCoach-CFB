"""
Build engine/src/main/resources/datapack/historic.json (Historic Moments) from the ESPN snapshot that
fetch_historic.py saved in tools/datapack/raw/historic/.

    python3 tools/datapack/build_historic.py tools/datapack/raw/historic

For each game in historic_games.json it takes, straight from ESPN's play-by-play:
- the moment: the chosen drive's first snap (score, quarter, clock, ball, down and distance) and the
  timeouts each team had left at that point,
- the players who played (passers, runners, receivers, defenders, kickers) with positions worked out from
  their stats, plus hand-listed stars,
- what really happened on that drive, play by play, and the final score.
"""
import json
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
PACK = os.path.join(HERE, "..", "..", "engine", "src", "main", "resources", "datapack")


def clock_secs(c):
    if not c:
        return 0
    m, s = c.split(":")
    return int(m) * 60 + int(s)


def norm(name):
    n = name.lower().replace(".", "").replace("&", "and").strip()
    n = re.sub(r"\bst\b", "state", n)
    return n


def split_name(full):
    parts = full.split(" ")
    return parts[0], " ".join(parts[1:]) or parts[0]


def stat(row, labels, label):
    try:
        v = row[labels.index(label)]
        return float(v.split("/")[-1]) if "/" in v else float(v)
    except (ValueError, IndexError):
        return 0.0


def players_for(team_id, box_team, stars, pos_fix):
    """Real players from one team's box score, with positions guessed from their stats."""
    cats = {s["name"]: s for s in box_team.get("statistics", [])}
    out = {}

    def add(name, pos, jersey, weight):
        if name in out or not name or name.upper() == "TEAM":
            return
        out[name] = {"name": name, "pos": pos_fix.get(name, pos), "no": jersey or "", "use": weight}

    def rows(cat):
        c = cats.get(cat)
        if not c:
            return []
        return [(a["athlete"]["displayName"], a["athlete"].get("jersey"), a["stats"], c.get("labels", [])) for a in c.get("athletes", [])]

    passing = sorted(rows("passing"), key=lambda r: -stat(r[2], r[3], "C/ATT"))
    if passing:
        add(passing[0][0], "QB", passing[0][1], 100)
    qbs = {passing[0][0]} if passing else set()
    rb_n = 0
    for n, j, st, lb in sorted(rows("rushing"), key=lambda r: -stat(r[2], r[3], "CAR")):
        if n in qbs:
            continue
        rec = next((stat(r[2], r[3], "YDS") for r in rows("receiving") if r[0] == n), 0)
        if rec > stat(st, lb, "YDS") * 1.5 and stat(st, lb, "CAR") < 4:
            continue  # a receiver on a jet sweep
        if rb_n < 3:
            add(n, "RB", j, 60 - rb_n * 15)
            rb_n += 1
    for i, (n, j, st, lb) in enumerate(sorted(rows("receiving"), key=lambda r: -stat(r[2], r[3], "YDS"))):
        add(n, "WR", j, 50 - i * 5)
    # Defense: sacks/TFL make a lineman, passes defended make a defensive back, the rest are linebackers.
    dl = lb_ = db = 0
    for n, j, st, lb in sorted(rows("defensive"), key=lambda r: -stat(r[2], r[3], "TOT")):
        sacks, tfl, pd = stat(st, lb, "SACKS"), stat(st, lb, "TFL"), stat(st, lb, "PD")
        if pd >= 1 and db < 5:
            add(n, "CB" if db % 2 == 0 else "S", j, 40); db += 1
        elif (sacks >= 0.5 or tfl >= 1) and dl < 4:
            add(n, "DE" if dl % 2 == 0 else "DT", j, 40); dl += 1
        elif lb_ < 3:
            add(n, "LB", j, 40); lb_ += 1
        elif db < 5:
            add(n, "CB" if db % 2 == 0 else "S", j, 30); db += 1
        elif dl < 4:
            add(n, "DT", j, 30); dl += 1
    for n, j, st, lb in rows("interceptions"):
        add(n, "S" if db % 2 else "CB", j, 35); db += 1
    for n, j, st, lb in rows("kicking")[:1]:
        add(n, "PK", j, 20)
    for n, j, st, lb in rows("punting")[:1]:
        add(n, "P", j, 20)
    for n, j, st, lb in rows("kickReturns") + rows("puntReturns"):
        if n not in out:
            add(n, "CB", j, 10)
    result = []
    for name, p in out.items():
        star = stars.get(name)
        if isinstance(star, list) and star[2] != team_id:
            star = None
        rating = star[0] if isinstance(star, list) else star
        first, last = split_name(name)
        result.append({"f": first, "l": last, "pos": p["pos"], "no": str(p["no"]), "star": rating or 0})
    # Stars the box score doesn't list (older games have no defensive stats) join with their given position.
    for name, star in stars.items():
        if isinstance(star, list) and name not in out and star[2] == team_id:
            first, last = split_name(name)
            result.append({"f": first, "l": last, "pos": star[1], "no": "", "star": star[0]})
    return result


def main(raw_dir):
    teams = json.load(open(os.path.join(PACK, "teams.json")))["teams"]
    by_id = {t["id"]: t for t in teams}
    espn_to_pack = {t.get("espnId"): t["id"] for t in teams if t.get("espnId")}
    games = json.load(open(os.path.join(HERE, "historic_games.json")))["games"]
    out = []
    for g in games:
        path = os.path.join(raw_dir, f"{g['id']}.json")
        if not os.path.exists(path):
            print(f"{g['id']}: no snapshot, skipped", file=sys.stderr)
            continue
        raw = json.load(open(path))
        home = next(c for c in raw["competitors"] if c["homeAway"] == "home")
        away = next(c for c in raw["competitors"] if c["homeAway"] == "away")
        home_id, away_id = espn_to_pack[home["id"]], espn_to_pack[away["id"]]
        drive_team = by_id[g["drive"]["team"]]["espnId"]
        period = g["drive"]["period"]
        drives = raw["drives"]
        cands = [i for i, d in enumerate(drives) if d["team"] == drive_team and d["start"]["period"] == period]
        if g["drive"].get("clock"):
            cands = [i for i in cands if drives[i]["start"]["clock"] == g["drive"]["clock"]]
        if not cands:
            print(f"{g['id']}: drive not found", file=sys.stderr)
            continue
        di = cands[-1]
        drive = drives[di]
        snaps = [p for p in drive["plays"] if p["start"].get("team") == drive_team and (p["start"].get("down") or 0) >= 1
                 and p["type"] not in ("Kickoff", "Timeout", "End Period", "End of Half", "End of Game")]
        first = snaps[0]
        # Scores on a play are after it; the first snap of the drive starts from the score before it.
        prev_scores = None
        for d in drives[: di + 1]:
            for p in d["plays"]:
                if p is first:
                    break
                if p.get("home") is not None:
                    prev_scores = (p["home"], p["away"])
            else:
                continue
            break
        # Kickoff rows can carry stale scores, so prefer the first snap's own (it isn't a scoring play).
        hs, as_ = (first["home"], first["away"]) if not first.get("scoring") else (prev_scores or (first["home"], first["away"]))
        # Timeouts left: three per half (one per overtime period), minus those called earlier in the half.
        half = 2 if period in (3, 4) else (1 if period <= 2 else period)
        names = {home_id: norm(by_id[home_id]["school"]), away_id: norm(by_id[away_id]["school"])}
        used = {home_id: 0, away_id: 0}
        done = False
        for d in drives:
            for p in d["plays"]:
                if p is first:
                    done = True
                    break
                pp = p.get("period") or 0
                p_half = 2 if pp in (3, 4) else (1 if pp <= 2 else pp)
                if p["type"] == "Timeout" and p_half == half:
                    who = norm(re.sub(r"^timeout\s+", "", p["text"], flags=re.I).split(",")[0])
                    match = [t for t, n in names.items() if who == n] or [t for t, n in names.items() if n.startswith(who) or who.startswith(n)]
                    if len(match) > 1:
                        match = sorted(match, key=lambda t: -len(names[t]))[:1]
                    if match:
                        used[match[0]] += 1
            if done:
                break
        per_half = 1 if period >= 5 else 3
        tos = {t: max(0, per_half - u) for t, u in used.items()}
        poss = espn_to_pack[drive_team]
        overtime = period >= 5
        ot_second = overtime and any(d["start"]["period"] == period for d in drives[:di])
        start = {
            "quarter": min(period, 4), "clock": 0 if overtime else clock_secs(drive["start"]["clock"] or first["clock"]),
            "homeScore": hs, "awayScore": as_, "possession": poss,
            "ballOn": 100 - first["start"]["yardsToEndzone"], "down": first["start"]["down"], "distance": first["start"]["distance"],
            "homeTimeouts": tos[home_id], "awayTimeouts": tos[away_id], "overtime": overtime, "otSecond": ot_second,
        }
        # What really happened: this drive play by play, plus anything after it in the same period.
        real = []
        for d in drives[di:]:
            for p in d["plays"]:
                if d is drive and drive["plays"].index(p) < drive["plays"].index(first):
                    continue
                if p["type"] in ("End Period", "End of Half", "End of Game") or not p.get("text"):
                    continue
                real.append({"clock": p.get("clock") or "", "period": p.get("period") or period, "text": p["text"].strip()})
            if d is drive:
                break
        box = {espn_to_pack.get(str(b["team"]["id"])): b for b in raw["boxscore"]}
        rosters = {t: players_for(t, box.get(t, {}), g.get("stars", {}), g.get("pos", {})) for t in (home_id, away_id)}
        year = (raw.get("date") or "")[:4]
        out.append({
            "id": g["id"], "title": g["title"], "blurb": g["blurb"], "season": g["season"],
            "date": (raw.get("date") or "")[:10], "venue": raw.get("venue") or "", "neutral": bool(raw.get("neutral")) or g["seasontype"] == 3,
            "homeId": home_id, "awayId": away_id, "userId": g["user"],
            "ratings": g["rating"],
            "start": start,
            "players": rosters,
            "real": {"plays": real, "finalHome": int(home["score"]), "finalAway": int(away["score"]),
                     "drive": drive.get("description") or "", "result": drive.get("result") or ""},
        })
        print(f"{g['id']} ({year}): {by_id[away_id]['abbr']} {as_} at {by_id[home_id]['abbr']} {hs}, Q{start['quarter']} "
              f"{drive['start']['clock']}, {by_id[poss]['abbr']} ball on {start['ballOn']}, {start['down']}&{start['distance']}, "
              f"TO h{tos[home_id]} a{tos[away_id]}{' OT2' if ot_second else ''}; players {[len(v) for v in rosters.values()]}; "
              f"real {len(real)} plays")
    # The list in the app runs oldest to newest.
    out.sort(key=lambda x: x["date"])
    with open(os.path.join(PACK, "historic.json"), "w") as f:
        json.dump({"note": "Historic Moments: famous games from ESPN play-by-play (see tools/datapack/build_historic.py).", "games": out}, f, indent=1)
    print(f"wrote {len(out)} games")


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else os.path.join(HERE, "raw", "historic"))
