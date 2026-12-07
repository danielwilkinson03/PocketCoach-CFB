"""
Find free crowd, chant and fight-song recordings on Wikipedia and Wikimedia Commons (no key needed).

Runs on GitHub's build servers (the cloud sandbox can't reach Wikimedia). Writes
tools/audio/raw/discovery.json: for every school in the data pack, its fight song article and
the audio files on it (with license and length), plus Commons search hits for crowd sounds.
Nothing is downloaded here; build_sounds.py does that for the picked files.
"""
import json
import os
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
OUT = os.path.join(HERE, "raw")
os.makedirs(OUT, exist_ok=True)
UA = {"User-Agent": "CFBSoundSurvey/1.0 (one-off survey of free audio files, a few hundred requests; python-urllib)"}
WP = "https://en.wikipedia.org/w/api.php"
COMMONS = "https://commons.wikimedia.org/w/api.php"
PAUSE = 1.0
AUDIO = re.compile(r"\.(ogg|oga|opus|mp3|wav|flac|mid|midi|webm)$", re.I)


def api(base, params, tries=5):
    params = dict(params, format="json", formatversion="2")
    url = base + "?" + urllib.parse.urlencode(params)
    for i in range(tries):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=30) as r:
                time.sleep(PAUSE)
                return json.loads(r.read())
        except urllib.error.HTTPError as e:
            wait = int(e.headers.get("Retry-After") or 0) or 15 * (i + 1)
            print(f"  retry {i + 1}: {e}; waiting {wait}s", file=sys.stderr)
            time.sleep(min(wait, 90))
        except Exception as e:  # noqa: BLE001
            print(f"  retry {i + 1}: {e}", file=sys.stderr)
            time.sleep(5 * (i + 1))
    return None


def wikitext(title):
    d = api(WP, {"action": "query", "prop": "revisions", "rvprop": "content", "rvslots": "main", "titles": title, "redirects": 1})
    try:
        p = d["query"]["pages"][0]
        return p["title"], p["revisions"][0]["slots"]["main"]["content"]
    except Exception:  # noqa: BLE001
        return None, None


def file_info(titles, base):
    """License, length and URL for File: pages (asks Commons first, then the local wiki for non-free files)."""
    out = {}
    for i in range(0, len(titles), 40):
        chunk = titles[i:i + 40]
        d = api(base, {"action": "query", "prop": "imageinfo", "titles": "|".join(chunk),
                       "iiprop": "url|size|mime|extmetadata|metadata"})
        for p in (d or {}).get("query", {}).get("pages", []):
            ii = (p.get("imageinfo") or [None])[0]
            if not ii:
                continue
            meta = ii.get("extmetadata") or {}
            length = None
            for m in ii.get("metadata") or []:
                if m.get("name") in ("length", "playtime_seconds"):
                    try:
                        length = float(m["value"])
                    except Exception:  # noqa: BLE001
                        pass
            out[p["title"]] = {
                "url": ii.get("url"), "size": ii.get("size"), "mime": ii.get("mime"), "length": length,
                "license": (meta.get("LicenseShortName") or {}).get("value"),
                "artist": re.sub(r"<[^>]+>", "", (meta.get("Artist") or {}).get("value") or "")[:200],
                "desc": re.sub(r"<[^>]+>", "", (meta.get("ImageDescription") or {}).get("value") or "")[:300],
                "page": ii.get("descriptionurl"),
            }
    return out


def page_audio(title):
    d = api(WP, {"action": "query", "prop": "images", "titles": title, "imlimit": 100, "redirects": 1})
    files = []
    for p in (d or {}).get("query", {}).get("pages", []):
        for im in p.get("images") or []:
            if AUDIO.search(im["title"]):
                files.append(im["title"])
    return files


def infobox_field(text, *names):
    for n in names:
        m = re.search(r"\|\s*" + n + r"\s*=\s*(.+)", text or "")
        if m:
            return m.group(1).strip()
    return None


def main():
    teams = json.load(open(os.path.join(ROOT, "engine/src/main/resources/datapack/teams.json")))["teams"]
    schools = {}
    for t in teams:
        name = f"{t['school']} {t['nickname']}"
        title, text = wikitext(name)
        fs = infobox_field(text, "fight_song", "fightsong", "fight song")
        link = None
        if fs:
            m = re.search(r"\[\[([^\]|#]+)", fs)
            link = m.group(1) if m else None
        rec = {"athletics": title, "fightSongField": fs, "fightSongArticle": link, "files": [], "score": False}
        if link:
            art_title, art = wikitext(link)
            rec["fightSongArticle"] = art_title or link
            rec["score"] = bool(art and "<score" in art)
            rec["files"] = page_audio(art_title or link)
        # Athletics and band pages sometimes carry recordings too.
        rec["athleticsFiles"] = page_audio(title) if title else []
        schools[t["id"]] = rec
        print(t["id"], link, len(rec["files"]), rec["score"], file=sys.stderr)

    searches = [
        "stadium crowd cheering", "football crowd", "crowd cheer", "crowd roar", "crowd booing", "crowd chant",
        "stadium chant", "marching band", "drumline", "drum cadence", "college fight song", "fight song band",
        "touchdown crowd", "crowd applause stadium", "crowd groan", "sports crowd ambience", "stadium ambience",
        "university band", "band fanfare", "crowd clapping chant",
    ]
    commons = {}
    for q in searches:
        d = api(COMMONS, {"action": "query", "list": "search", "srnamespace": 6, "srlimit": 50,
                          "srsearch": f"{q} filetype:audio"})
        commons[q] = [h["title"] for h in (d or {}).get("query", {}).get("search", [])]
    cats = ["Category:Fight songs", "Category:Audio files of fight songs", "Category:Crowd noise",
            "Category:Sounds of crowds", "Category:Sounds of applause", "Category:Marching band music",
            "Category:Sounds of cheering", "Category:Audio files of marching bands", "Category:Sounds of stadiums"]
    for c in cats:
        d = api(COMMONS, {"action": "query", "list": "categorymembers", "cmtitle": c, "cmlimit": 200, "cmtype": "file"})
        commons[c] = [m["title"] for m in (d or {}).get("query", {}).get("categorymembers", [])]

    all_files = sorted({f for r in schools.values() for f in r["files"] + r["athleticsFiles"]} |
                       {f for v in commons.values() for f in v})
    info = file_info(all_files, COMMONS)
    missing = [f for f in all_files if f not in info]
    info.update(file_info(missing, WP))
    json.dump({"schools": schools, "commons": commons, "files": info},
              open(os.path.join(OUT, "discovery.json"), "w"), indent=1, sort_keys=True)
    print("schools with a fight song article:", sum(1 for r in schools.values() if r["fightSongArticle"]), file=sys.stderr)
    print("schools with audio:", sum(1 for r in schools.values() if r["files"]), file=sys.stderr)
    print("files:", len(info), file=sys.stderr)


if __name__ == "__main__":
    main()
