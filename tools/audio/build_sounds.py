"""
Download the free recordings listed in tools/audio/sound_picks.json, trim and compress them, and write them
with a manifest (including credits) to app/src/main/assets/sounds/.

Runs on GitHub's build servers (audio-refresh/* branches): the cloud sandbox can't reach Wikimedia or the
Internet Archive. Needs ffmpeg. Only free files are accepted: public domain, CC0, CC BY or CC BY-SA.
Raw downloads go to a temp folder and are never committed.
"""
import html
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
OUT = os.path.join(ROOT, "app", "src", "main", "assets", "sounds")
RAW = os.path.join(HERE, "raw")
UA = {"User-Agent": "CFBSoundBuild/1.1 (https://github.com/danielwilkinson03/PocketCoach-CFB; one-off download of a few dozen free audio files) python-urllib"}
WP = "https://en.wikipedia.org/w/api.php"
COMMONS = "https://commons.wikimedia.org/w/api.php"
FREE = re.compile(r"public domain|^pd|cc0|cc[- ]by(-sa)?[- ]\d|publicdomain|creativecommons.org/licenses/by(-sa)?/", re.I)
NON_FREE = re.compile(r"-nc|-nd|non-?commercial|no ?deriv|fair use|non-free", re.I)
# Default lengths (seconds) by kind; a pick can set its own "duration" and "start".
LENGTH = {"bed": 60, "roar": 7, "cheer": 5, "boo": 5, "groan": 4, "chant": 14, "cadence": 30, "fight": 60}
QUALITY = {"bed": "0", "fight": "1"}  # Vorbis quality (-q:a); everything else uses 0.


def get(url, tries=6):
    """Download politely: Wikimedia's file server answers 429 to fast or repeated requests, so wait it out."""
    for i in range(tries):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=180) as r:
                data = r.read()
                if "upload.wikimedia.org" in url:
                    time.sleep(15)
                return data
        except urllib.error.HTTPError as e:
            wait = int(e.headers.get("Retry-After") or 0) or 60 * (i + 1)
            print(f"  retry {i + 1} {url[:90]}: {e}; waiting {min(wait, 300)}s", file=sys.stderr)
            time.sleep(min(wait, 300))
        except Exception as e:  # noqa: BLE001
            print(f"  retry {i + 1} {url[:90]}: {e}", file=sys.stderr)
            time.sleep(20 * (i + 1))
    return None


def commons_info(title):
    """File details from Commons, or from English Wikipedia for files uploaded there instead."""
    ii = None
    for api in (COMMONS, WP):
        q = urllib.parse.urlencode({"action": "query", "prop": "imageinfo", "titles": title, "iiprop": "url|extmetadata",
                                    "format": "json", "formatversion": "2"})
        d = json.loads(get(api + "?" + q) or b"{}")
        time.sleep(1)
        try:
            ii = d["query"]["pages"][0]["imageinfo"][0]
            break
        except Exception:  # noqa: BLE001
            continue
    if not ii:
        return None
    meta = ii.get("extmetadata") or {}
    clean = lambda k: re.sub(r"\[\d+\]", "", html.unescape(re.sub(r"<[^>]+>", "", (meta.get(k) or {}).get("value") or ""))).strip()  # noqa: E731
    return {"url": ii["url"], "license": clean("LicenseShortName"), "author": clean("Artist")[:120] or "Unknown",
            "source": ii.get("descriptionurl") or ""}


_ia_cache = {}


def archive_info(item, path):
    if item not in _ia_cache:
        _ia_cache[item] = json.loads(get(f"https://archive.org/metadata/{item}") or b"{}")
    m = _ia_cache[item]
    meta = m.get("metadata") or {}
    lic = meta.get("licenseurl") or ""
    if not any(f.get("name") == path for f in m.get("files", [])):
        print(f"  {item}: no file {path}", file=sys.stderr)
        return None
    author = meta.get("creator") or "Unknown"
    if isinstance(author, list):
        author = ", ".join(author)
    if "@" in str(author):  # an uploader's address, not a credit line
        author = meta.get("title") or item
    return {"url": f"https://archive.org/download/{item}/{urllib.parse.quote(path)}", "license": lic,
            "author": str(author)[:120], "source": f"https://archive.org/details/{item}"}


def license_name(lic):
    l = lic.lower()
    if "zero" in l or "cc0" in l:
        return "CC0 (public domain)"
    if "publicdomain" in l or "public domain" in l or l.startswith("pd"):
        return "Public domain"
    m = re.search(r"licenses/(by(?:-sa)?)/(\d\.\d)", l)
    if m:
        return f"CC {m.group(1).upper()} {m.group(2)}"
    return lic


def add(manifest, p, rel, credit):
    kind = p["kind"]
    if kind == "fight":
        manifest["fight"][p["team"]] = {"file": rel, "title": p["title"], "performer": credit["author"]}
    elif kind == "cadence":
        manifest["band"]["cadence"].append(rel)
    else:
        manifest["crowd"][kind].append(rel)
    manifest["credits"].append(credit)


def main():
    picks = json.load(open(os.path.join(HERE, "sound_picks.json")))["picks"]
    # Files built by an earlier run are kept (Wikimedia rate limits can stop a run part way), unless the
    # commit message says [rebuild]. A pick removed from sound_picks.json is dropped.
    rebuild = "[rebuild]" in os.environ.get("MSG", "")
    old_credits = {}
    if os.path.isdir(OUT) and not rebuild:
        try:
            old_credits = {c["file"]: c for c in json.load(open(os.path.join(OUT, "manifest.json")))["credits"]}
        except Exception:  # noqa: BLE001
            old_credits = {}
    elif os.path.isdir(OUT):
        shutil.rmtree(OUT)
    os.makedirs(OUT, exist_ok=True)
    tmp = tempfile.mkdtemp()
    manifest = {"crowd": {k: [] for k in ("bed", "cheer", "roar", "groan", "boo", "chant")},
                "band": {"cadence": []}, "fight": {}, "credits": []}
    wanted = set()
    downloaded = {}
    report = []
    for p in picks:
        kind = p["kind"]
        name = p.get("name") or p["team"]
        rel = f"{'fight' if kind == 'fight' else 'band' if kind == 'cadence' else 'crowd'}/{name}.ogg"
        wanted.add(rel)
        if rel in old_credits and os.path.exists(os.path.join(OUT, rel)):
            add(manifest, p, rel, old_credits[rel])
            report.append(f"kept {rel}")
            continue
        info = commons_info(p["commons"]) if "commons" in p else archive_info(p["archive"], p["file"])
        label = p.get("commons") or f"{p['archive']}/{p['file']}"
        if not info:
            report.append(f"MISSING {label}")
            continue
        if not FREE.search(info["license"]) or NON_FREE.search(info["license"]):
            report.append(f"NOT FREE ({info['license']}) {label}")
            continue
        src = downloaded.get(info["url"])
        if not src:
            data = get(info["url"])
            if not data:
                report.append(f"DOWNLOAD FAILED {label}")
                continue
            src = os.path.join(tmp, f"src{len(downloaded)}" + os.path.splitext(info["url"])[1])
            open(src, "wb").write(data)
            downloaded[info["url"]] = src
        dst = os.path.join(OUT, rel)
        os.makedirs(os.path.dirname(dst), exist_ok=True)
        dur = p.get("duration", LENGTH[kind])
        start = p.get("start", 0)
        loud = p.get("loud", -16)
        fade_in = 0.4 if start else 0.02
        af = (f"highpass=f=60,loudnorm=I={loud}:TP=-2:LRA=11,afade=t=in:d={fade_in},"
              f"afade=t=out:st={max(0.5, dur - 1.5)}:d=1.5")
        cmd = ["ffmpeg", "-y", "-loglevel", "error", "-ss", str(start), "-t", str(dur), "-i", src, "-ac", "1", "-ar", "22050",
               "-af", af, "-c:a", "libvorbis", "-q:a", QUALITY.get(kind, "0"), dst]
        r = subprocess.run(cmd, capture_output=True, text=True)
        if r.returncode != 0 or not os.path.exists(dst):
            report.append(f"FFMPEG FAILED {label}: {r.stderr[-300:]}")
            continue
        size = os.path.getsize(dst)
        report.append(f"ok {rel} {size // 1024} KB  {license_name(info['license'])}  {label}")
        title = p.get("title") or os.path.splitext((p.get("commons") or p["file"]).replace("File:", "").split("/")[-1])[0]
        add(manifest, p, rel, {"file": rel, "title": title, "author": info["author"],
                               "license": license_name(info["license"]), "source": info["source"]})
    for d, _, fs in os.walk(OUT):
        for f in fs:
            rel = os.path.relpath(os.path.join(d, f), OUT)
            if f.endswith(".ogg") and rel not in wanted:
                os.remove(os.path.join(d, f))
    json.dump(manifest, open(os.path.join(OUT, "manifest.json"), "w"), indent=1, sort_keys=True)
    total = sum(os.path.getsize(os.path.join(d, f)) for d, _, fs in os.walk(OUT) for f in fs)
    report.append(f"TOTAL {total // 1024} KB in {len(manifest['credits'])} files")
    # Full file lists of the sound-effect libraries, for future picks.
    lists = {}
    for item in ["SSE_Library_SPORTS", "SSE_Library_CROWDS", "Red_Library_Crowds_Sports", "Red_Library_Crowds_Applause",
                 "Red_Library_Crowds_Men", "GOLD_TAPE_28_29_30_Crowds", "Designers-Choice-Collection-Ambiences"]:
        if item not in _ia_cache:
            _ia_cache[item] = json.loads(get(f"https://archive.org/metadata/{item}") or b"{}")
        lists[item] = [f"{f['name']} ({f.get('length')})" for f in _ia_cache[item].get("files", []) if f["name"].endswith(".flac")]
    os.makedirs(RAW, exist_ok=True)
    json.dump(lists, open(os.path.join(RAW, "library_files.json"), "w"), indent=1)
    open(os.path.join(RAW, "build_report.txt"), "w").write("\n".join(report) + "\n")
    print("\n".join(report))


if __name__ == "__main__":
    main()
