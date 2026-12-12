#!/usr/bin/env python3
"""One-command keyboard harvest: pipeline health, what changed, what to fix.

Run it on Titan whenever you want a harvest. It reads the current dataset build
(``derived/current``) and writes a dated folder of plain files:

    ~/harvests/2026-12-10/
        REPORT.md               the human report: health, numbers, flagged problems
        harvest.json            every number in the report, for diffs and models
        summary.json            analyze.py's full aggregate summary
        app_profiles.json       per-app usage and distinctive words (app-aware suggestions)
        app_vocab.tsv           app, word, count, lift: candidate build-time asset
        field_recall.tsv        whole entries per app field (plates, "No cams"): the
                                build-time asset behind recall chips (field_recall.py)
        lexicon_candidates.tsv  words Sam types that the dictionary and lexicon lack
        INSIGHTS.md             only with --infer: a model's reading of REPORT.md

Everything above is deterministic: the same build and window give the same
files. ``--infer`` is the one non-deterministic step. It hands REPORT.md and
harvest.json (aggregates and word counts, no sentences) to a model command,
by default headless Claude, and saves its answer next to the report.

    python3 tools/keylog_archive/harvest.py                 # window = since last harvest
    python3 tools/keylog_archive/harvest.py --since 2026-11-14
    python3 tools/keylog_archive/harvest.py --infer         # add the model's insights

Nothing here writes to the dataset, the raw archive, or the repository.
"""

from __future__ import annotations

import argparse
import difflib
import gzip
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import time
from collections import Counter, defaultdict
from datetime import date, datetime, timedelta, timezone
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
from keylog_store import default_root  # noqa: E402
import field_recall  # noqa: E402

REPO = HERE.parent.parent
DICT_REL = "app/src/main/assets/ime/dict/unified_dictionary.tsv"
WORD = re.compile(r"^[A-Za-z][A-Za-z']*$")
STRIP = ".,!?;:\"()[]{}*_`~<>"
# Routes where a word was typed key by key (or picked from the bar instead of being typed).
TYPED_PRED_ROUTES = {"TYPED_THROUGH", "AUTO_APPLIED", "BAR_PICK"}
DEPLOY_DIR = Path(os.environ.get("KEYLOG_DEPLOY_DIR", "/opt/keylog-archive"))
VOICE_ROOT = Path(os.environ.get("VOICE_ARCHIVE_ROOT", str(Path.home() / "datasets/sam-voice")))
DEPLOYED_FILES = ("keylog_store.py", "receiver.py", "schema.py", "privacy.py", "build_dataset.py",
                  "import_file.py", "client.py", "analyze.py")
LITERAL_VARIATIONS = {"email_address", "uri", "password", "web_email_address", "web_password",
                      "visible_password", "number_password"}
# Words that legitimately join two dictionary words; never report them as a missed space.
JOIN_OK = {"cannot", "into", "onto", "maybe", "anyone", "everyone", "something", "nothing", "anything",
           "everything", "someone", "without", "within", "myself", "yourself", "itself", "himself",
           "herself", "themselves", "ourselves", "today", "tonight", "tomorrow", "however", "whatever",
           "whenever", "wherever", "anyway", "always", "already", "also", "another", "upon", "inside",
           "outside", "online", "offline", "homework", "weekend", "bedroom", "website", "keyboard"}


# ---------------------------------------------------------------- helpers

def rows(path: Path):
    with gzip.open(path, "rt", encoding="utf-8") as fh:
        for line in fh:
            yield json.loads(line)


def bare(word: str) -> str:
    return word.strip(STRIP)


def short_app(app: str | None) -> str:
    return app or "?"


def rate(a: float, b: float, digits: int = 4) -> float | None:
    return round(a / b, digits) if b else None


def sha(path: Path) -> str | None:
    try:
        return hashlib.sha256(path.read_bytes()).hexdigest()
    except OSError:
        return None


def run(cmd: list[str]) -> str | None:
    try:
        return subprocess.run(cmd, capture_output=True, text=True, timeout=20).stdout.strip() or None
    except (OSError, subprocess.SubprocessError):
        return None


def load_wordlist(path: Path | None, text: str | None = None) -> dict[str, int]:
    """word -> frequency (1 when the file has no frequency column)."""
    out: dict[str, int] = {}
    if text is not None:
        lines = text.splitlines()
    elif path and path.is_file():
        lines = path.read_text(encoding="utf-8").splitlines()
    else:
        lines = []
    for line in lines:
        parts = line.rstrip("\n").split("\t")
        w = parts[0].strip().lower()
        if not w or " " in w:
            continue
        try:
            f = int(parts[1]) if len(parts) > 1 else 1
        except ValueError:
            f = 1
        out[w] = max(out.get(w, 0), f)
    return out


def load_lexicon(path: Path | None) -> set[str]:
    """Words in a personal lexicon asset (`c word count` and `l word` lines)."""
    if not path or not path.is_file():
        return set()
    out = set()
    for line in path.read_text(encoding="utf-8").splitlines():
        parts = line.split("\t")
        if len(parts) >= 2 and parts[0] in ("c", "l"):
            w = parts[1].strip().lower()
            if w:
                out.add(w)
    return out


def load_dictionary(path: Path | None) -> dict[str, int]:
    if path and path.is_file():
        return load_wordlist(path)
    if (REPO / DICT_REL).exists():
        return load_wordlist(REPO / DICT_REL)
    # Titan's checkout is sparse (tools/ and docs/ only): read the file from git instead.
    text = run(["git", "-C", str(REPO), "show", f"origin/main:{DICT_REL}"]) or \
        run(["git", "-C", str(REPO), "show", f"HEAD:{DICT_REL}"])
    return load_wordlist(None, text) if text else {}


# ---------------------------------------------------------------- health

def health(root: Path, build: Path, window_days: list[str]) -> dict:
    now = time.time()
    h: dict = {"checked_at": datetime.now(timezone.utc).isoformat(timespec="seconds"), "flags": []}
    flag = h["flags"].append

    h["receiver"] = run(["systemctl", "is-active", "keylog-archive.service"])
    h["dataset_timer"] = run(["systemctl", "is-active", "keylog-dataset.timer"])
    h["adb_fallback_timer"] = run(["systemctl", "--user", "is-active", "keylog-adb-pull.timer"])
    if h["receiver"] not in (None, "active"):
        flag(f"receiver keylog-archive.service is {h['receiver']}: the phone cannot upload")
    if h["dataset_timer"] not in (None, "active"):
        flag(f"keylog-dataset.timer is {h['dataset_timer']}: builds are not refreshing")

    streams = []
    for p in sorted((root / "streams").glob("*.json")):
        s = json.loads(p.read_text())
        age_h = round((now - p.stat().st_mtime) / 3600, 1)
        streams.append({"stream": s.get("stream"), "lines": s.get("lines"), "chunks": s.get("chunks"),
                        "last_ts": s.get("last_ts"), "last_source": s.get("last_source"),
                        "hours_since_upload": age_h})
    h["streams"] = streams
    live = max(streams, key=lambda s: s["lines"] or 0) if streams else None
    if live and live["hours_since_upload"] > 24:
        flag(f"no upload for {live['hours_since_upload']:.0f} h on the main stream: phone offline, "
             "shipper stalled, or no typing")

    lb = root / "derived" / "last_build.json"
    if lb.exists():
        last = json.loads(lb.read_text())
        built = datetime.fromisoformat(last["built_at"])
        age = round((datetime.now(built.tzinfo) - built).total_seconds() / 3600, 1)
        h["last_build"] = {"id": last["build_id"], "hours_ago": age, "promoted": last.get("promoted"),
                           "gates_passed": last.get("gates", {}).get("passed")}
        if age > 7:
            flag(f"last dataset build is {age:.0f} h old (the timer runs every 6 h)")
        if not last.get("promoted"):
            flag("last dataset build failed its gates and was not promoted")
    h["current_build"] = build.name if build.is_symlink() is False else os.path.basename(os.readlink(build))

    drift = []
    if DEPLOY_DIR.exists():
        for f in DEPLOYED_FILES:
            if sha(HERE / f) != sha(DEPLOY_DIR / f):
                drift.append(f)
    h["deployed_code_differs"] = drift
    if drift:
        flag("Titan runs older pipeline code than this checkout (" + ", ".join(drift) +
             "): run `sudo tools/keylog_archive/install.sh` after review")

    with gzip.open(build / "typing_slots.jsonl.gz", "rt", encoding="utf-8") as fh:
        first = json.loads(fh.readline() or "{}")
    h["build_has_prediction_fields"] = "preds" in first
    h["build_has_privacy_filter"] = "privacy" in json.loads((build / "DATASET.json").read_text())
    if not h["build_has_prediction_fields"]:
        flag("the dataset build drops prediction impressions and the newer touch fields "
             "(builder predates PR #89/#91); this report reads them from raw events instead")
    if not h["build_has_privacy_filter"]:
        flag("the dataset build has no privacy filter (PR #98 not deployed): legacy Termux and "
             "sensitive-field rows are still in the training set")

    h["missing_days"] = window_days
    if len(window_days) >= 3:
        flag(f"{len(window_days)} days in the window have no keyboard data: " + ", ".join(window_days[:10]))

    voice = VOICE_ROOT / "raw"
    if voice.exists():
        files = sorted(voice.glob("*/*/*/*.wav"))
        recent = [f for f in files if now - f.stat().st_mtime < 7 * 86400]
        newest = max((f.stat().st_mtime for f in files[-200:]), default=None)
        h["voice"] = {"clips_total": len(files), "clips_last_7d": len(recent),
                      "hours_since_newest": round((now - newest) / 3600, 1) if newest else None}
        if newest and now - newest > 48 * 3600:
            flag("no voice clip archived for over 48 h")
    return h


# ---------------------------------------------------------------- analysis

def split_join(token: str, common: set[str]) -> tuple[str, str] | None:
    """'wowthats' -> ('wow', 'thats') when both halves are common words."""
    if len(token) < 5 or token in JOIN_OK:
        return None
    best = None
    for i in range(1, len(token)):
        a, b = token[:i], token[i:]
        if (len(a) >= 2 or a in ("i", "a")) and (len(b) >= 2 or b in ("i", "a")) and a in common and b in common:
            score = min(len(a), len(b))
            if best is None or score > best[0]:
                best = (score, a, b)
    return (best[1], best[2]) if best else None


def analyze_window(build: Path, since: str, until: str, dictionary: dict[str, int], lexicon: set[str]) -> dict:
    known = set(dictionary) | lexicon
    common = {w for w, f in sorted(dictionary.items(), key=lambda kv: -kv[1])[:20000]} | lexicon
    common |= {w.replace("'", "") for w in common if "'" in w}  # thats, dont: how Sam types them

    by_day: dict[str, Counter] = defaultdict(Counter)
    app_in: dict[str, Counter] = defaultdict(Counter)
    typed_vocab: Counter = Counter()
    typed_days: dict[str, set] = defaultdict(set)
    oov: Counter = Counter()
    oov_app: dict[str, Counter] = defaultdict(Counter)
    field_words: Counter = Counter()

    for r in rows(build / "words.jsonl.gz"):
        if not (since <= r["day"] <= until):
            continue
        src = r.get("input") or "?"
        by_day[r["day"]][src] += 1
        app_in[short_app(r.get("app"))][src] += 1
        if src != "TYPED":
            continue
        b = bare(r["word"])
        if not WORD.match(b):
            continue
        low = b.lower()
        typed_vocab[low] += 1
        typed_days[low].add(r["day"])
        if low not in known and len(low) > 1:
            oov[low] += 1
            oov_app[low][short_app(r.get("app"))] += 1

    typed_total = sum(c["TYPED"] for c in by_day.values())
    all_total = sum(sum(c.values()) for c in by_day.values())

    # Missed spaces and garbled words that survived as typed.
    joins, garbles, personal = [], [], []
    top_typed = [w for w, n in typed_vocab.most_common(4000) if w in known and len(w) > 2]
    by_len: dict[int, list[str]] = defaultdict(list)
    for w in top_typed:
        by_len[len(w)].append(w)
    for tok, n in oov.most_common():
        # A join typed on two different days is a word Sam means (tailscale, tinyfish), not a slip.
        j = split_join(tok, common) if len(typed_days[tok]) < 2 else None
        if j:
            joins.append({"token": tok, "n": n, "split": f"{j[0]} {j[1]}"})
            continue
        pool = [w for L in range(len(tok) - 2, len(tok) + 3) for w in by_len.get(L, [])]
        near = difflib.get_close_matches(tok, pool, n=1, cutoff=0.8) if len(tok) >= 5 else []
        if near and n < 3:
            garbles.append({"token": tok, "n": n, "likely": near[0]})
        elif n >= 3 and len(typed_days[tok]) >= 2:
            personal.append({"word": tok, "n": n, "days": len(typed_days[tok]),
                             "app": oov_app[tok].most_common(1)[0][0]})
    garble_targets = Counter()
    for g in garbles:
        garble_targets[g["likely"]] += g["n"]

    # Slots: quality per app, routes, fields.
    q_app: dict[str, Counter] = defaultdict(Counter)
    routes: Counter = Counter()
    layouts: Counter = Counter()
    struggle_words: Counter = Counter()
    literal_slots = Counter()
    slot_days: set[str] = set()
    for r in rows(build / "typing_slots.jsonl.gz"):
        if not (since <= r["day"] <= until):
            continue
        a = short_app(r.get("app"))
        slot_days.add(r["day"])
        q = r["quality"]
        q_app[a][q] += 1
        q_app[a]["_slots"] += 1
        routes[r["route"]] += 1
        layouts[(r.get("layout") or {}).get("fp")] += 1
        if q == "struggle" and isinstance(r.get("intended"), str):
            struggle_words[r["intended"].lower().strip(STRIP)] += 1
        if r.get("inputVariation") in LITERAL_VARIATIONS and r["route"] == "AUTO_APPLIED":
            literal_slots[(a, r.get("inputVariation"))] += 1

    # Autocorrect decisions.
    corr_app: dict[str, Counter] = defaultdict(Counter)
    pair_rev: Counter = Counter()
    pair_all: Counter = Counter()
    for r in rows(build / "corrections.jsonl.gz"):
        if not (since <= r["ts"][:10] <= until):
            continue
        a = short_app(r.get("app"))
        corr_app[a]["applied"] += 1
        key = (r["typed"].lower(), r["applied"])
        pair_all[key] += 1
        if r["reverted"]:
            corr_app[a]["reverted"] += 1
            pair_rev[key] += 1
    bad_pairs = [{"typed": t, "applied": ap, "reverted": n, "applied_total": pair_all[(t, ap)]}
                 for (t, ap), n in pair_rev.most_common() if n >= 2 and n / pair_all[(t, ap)] >= 0.3]
    rev_by_typed: Counter = Counter()
    for (t, _), n in pair_rev.items():
        rev_by_typed[t] += n
    refused = [{"typed": t, "reverts": n} for t, n in rev_by_typed.most_common() if n >= 3 and t not in known]

    # Prediction impressions straight from raw WORD_SLOT events (the build may lack them).
    pred = defaultdict(Counter)
    insisted: Counter = Counter()
    for r in rows(build / "events.jsonl.gz"):
        day = r.get("_day") or str(r.get("ts", ""))[:10]
        if not (since <= day <= until):
            continue
        t = r.get("type")
        if t == "INSISTED":
            insisted[str(r.get("word", "")).lower()] += 1
            continue
        if t != "WORD_SLOT":
            continue
        out = r.get("outcome") or {}
        if out.get("route") not in TYPED_PRED_ROUTES:
            continue  # voice, paste and glide words also carry predRank; this measures typing only
        a = short_app((r.get("ctx") or {}).get("app"))
        pred[a]["slots"] += 1
        if r.get("preds"):
            pred[a]["shown"] += 1
            if out.get("predRank") is not None:
                pred[a]["right_word_shown"] += 1
                if out.get("route") == "BAR_PICK":
                    pred[a]["picked"] += 1

    apps = []
    for a, c in sorted(app_in.items(), key=lambda kv: -sum(kv[1].values())):
        n = sum(c.values())
        if n < 30:
            continue
        q = q_app.get(a, Counter())
        ca = corr_app.get(a, Counter())
        p = pred.get(a, Counter())
        apps.append({
            "app": a, "words": n, "typed": c["TYPED"], "voice": c["VOICE"], "paste": c["PASTE"],
            "glide": c["GLIDE"], "slots": q["_slots"],
            "fix_rate": rate(q["struggle"] + q["self_corrected"], q["_slots"]),
            "autocorrect_applied": ca["applied"], "autocorrect_revert_rate": rate(ca["reverted"], ca["applied"]),
            "pred_right_word_shown": rate(p["right_word_shown"], p["shown"]),
            "pred_pick_rate": rate(p["picked"], p["right_word_shown"]),
        })

    tot_pred = Counter()
    for c in pred.values():
        tot_pred.update(c)
    slots = sum(routes.values())
    applied = sum(c["applied"] for c in corr_app.values())
    reverted = sum(c["reverted"] for c in corr_app.values())
    headline = {
        "days_with_data": len(by_day),
        "words": all_total,
        "typed_words": typed_total,
        "typed_per_active_day": round(typed_total / max(1, len(by_day))),
        "voice_share": rate(sum(c["VOICE"] for c in by_day.values()), all_total),
        "paste_share": rate(sum(c["PASTE"] for c in by_day.values()), all_total),
        "typing_slots": slots,
        "fix_rate": rate(sum(q["struggle"] + q["self_corrected"] for q in q_app.values()), slots),
        "abandoned_rate": rate(routes["ABANDONED"], slots),
        "bar_pick_rate": rate(routes["BAR_PICK"], slots),
        "autocorrect_per_100_typed": round(100 * applied / max(1, typed_total), 2),
        "autocorrect_revert_rate": rate(reverted, applied),
        "missed_space_per_1000_typed": round(1000 * sum(j["n"] for j in joins) / max(1, typed_total), 2),
        "garbled_survivors_per_1000_typed": round(1000 * sum(g["n"] for g in garbles) / max(1, typed_total), 2),
        "pred_slots_with_impressions": rate(tot_pred["shown"], tot_pred["slots"]),
        "pred_right_word_shown": rate(tot_pred["right_word_shown"], tot_pred["shown"]),
        "pred_pick_when_right": rate(tot_pred["picked"], tot_pred["right_word_shown"]),
        "layouts_seen": len(layouts),
    }
    return {
        "headline": headline,
        "words_per_day": [{"day": d, **by_day[d]} for d in sorted(by_day)],
        "active_days": sorted(set(by_day) | slot_days),
        "apps": apps,
        "missed_spaces": joins[:40],
        "garbled_survivors": garbles[:40],
        "garbled_targets": garble_targets.most_common(20),
        "lexicon_candidates": personal[:80],
        "reverted_pairs": bad_pairs[:40],
        "refused_words": refused[:40],
        "insisted": insisted.most_common(20),
        "struggle_words": struggle_words.most_common(30),
        "autocorrect_in_literal_fields": [{"app": a, "variation": v, "n": n} for (a, v), n in literal_slots.most_common()],
        "layouts": layouts.most_common(8),
        "routes": dict(routes),
    }


def app_profiles(build: Path, known: set[str], min_words: int = 200) -> tuple[list[dict], list[tuple]]:
    """All-time per-app vocabulary for app-aware suggestions: what Sam says *here* more than elsewhere."""
    per_app: dict[str, Counter] = defaultdict(Counter)
    bigrams: dict[str, Counter] = defaultdict(Counter)
    prev: dict[str, str] = {}
    for r in rows(build / "words.jsonl.gz"):
        if r.get("input") not in ("TYPED", "GLIDE", "VOICE", "TYPING_V3"):
            continue
        a = short_app(r.get("app"))
        b = bare(r["word"])
        if not WORD.match(b):
            prev.pop(r.get("sess") or "", None)
            continue
        low = b.lower()
        per_app[a][low] += 1
        s = r.get("sess") or ""
        if prev.get(s):
            bigrams[a][f"{prev[s]} {low}"] += 1
        prev[s] = low
    total = Counter()
    for c in per_app.values():
        total.update(c)
    T = sum(total.values())
    profiles, vocab = [], []
    for a, c in sorted(per_app.items(), key=lambda kv: -sum(kv[1].values())):
        n = sum(c.values())
        if n < min_words:
            continue
        lifted = []
        rest = max(1, T - n)
        for w, k in c.items():
            if k < 4 or len(w) < 2 or (known and w not in known):
                continue  # typos like "thst" are distinctive too, but never worth suggesting
            # Compare with every other app, so the biggest app is not measured against itself.
            lift = (k / n) / ((total[w] - k + 1) / rest)
            if lift >= 2.0:
                lifted.append((w, k, round(lift, 2)))
        lifted.sort(key=lambda x: -(x[2] ** 0.5) * min(x[1], 50))
        for w, k, l in lifted[:150]:
            vocab.append((a, w, k, l))
        profiles.append({"app": a, "words": n, "distinctive": lifted[:25],
                         "top_bigrams": bigrams[a].most_common(15)})
    return profiles, vocab


# ---------------------------------------------------------------- report

def pct(x: float | None) -> str:
    return "n/a" if x is None else f"{100 * x:.1f}%"


def delta(cur: float | None, prev: float | None) -> str:
    if cur is None or prev is None:
        return ""
    d = cur - prev
    return "" if abs(d) < 1e-9 else f" ({'+' if d > 0 else ''}{d:.3g} vs last)"


def render(h: dict, w: dict, profiles: list[dict], since: str, until: str, prev: dict | None) -> str:
    hd = w["headline"]
    ph = (prev or {}).get("window", {}).get("headline", {})
    L = [f"# OmniBoard harvest {until}", "",
         f"Window {since} to {until}. Build `{h.get('current_build')}`.", ""]
    L += ["## Pipeline health", ""]
    if h["flags"]:
        L += [f"- **{f}**" for f in h["flags"]]
    else:
        L += ["- All checks passed."]
    st = max(h["streams"], key=lambda s: s["lines"] or 0) if h["streams"] else {}
    lb = h.get("last_build", {})
    L += ["", f"- Receiver: {h['receiver']}. Dataset timer: {h['dataset_timer']}. "
              f"adb fallback timer: {h['adb_fallback_timer']}.",
          f"- Main stream: {st.get('lines')} lines, last event {st.get('last_ts')}, "
          f"last upload {st.get('hours_since_upload')} h ago (source: {st.get('last_source')}).",
          f"- Last build {lb.get('id')}: {lb.get('hours_ago')} h ago, promoted {lb.get('promoted')}.",
          f"- Voice: {h.get('voice', {})}.", ""]

    L += ["## Headline numbers", "", "| metric | value |", "|---|---|"]
    for k, v in hd.items():
        shown = pct(v) if isinstance(v, float) and v <= 1 and ("rate" in k or "share" in k or k.startswith("pred")) else v
        L.append(f"| {k} | {shown}{delta(v, ph.get(k)) if isinstance(v, (int, float)) else ''} |")

    L += ["", "Definitions: *typing slots* are words typed key by key with touch data. *fix rate* is the share of "
          "slots Sam corrected by hand. *pred_slots_with_impressions* is the share of slots that had next-word "
          "predictions on the bar before the first key; *pred_right_word_shown* is, of those, the share where the "
          "word Sam then typed was among them; *pred_pick_when_right* is, of those, the share he tapped. "
          "Per-1,000 rates are per 1,000 typed words."]
    L += ["", "## Apps (window)", "",
          "| app | words | typed | voice | paste | fix rate | autocorrect | reverted | right word predicted | picked when right |",
          "|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|"]
    for a in w["apps"][:15]:
        L.append(f"| {a['app']} | {a['words']} | {a['typed']} | {a['voice']} | {a['paste']} | {pct(a['fix_rate'])} | "
                 f"{a['autocorrect_applied']} | {pct(a['autocorrect_revert_rate'])} | {pct(a['pred_right_word_shown'])} | "
                 f"{pct(a['pred_pick_rate'])} |")

    def table(title: str, items: list, cols: list[str], note: str = "") -> None:
        nonlocal L
        L += ["", f"## {title}", ""]
        if note:
            L += [note, ""]
        if not items:
            L += ["None."]
            return
        L += ["| " + " | ".join(cols) + " |", "|" + "---|" * len(cols)]
        for it in items:
            vals = [it[c] for c in cols] if isinstance(it, dict) else list(it)
            L.append("| " + " | ".join(str(v) for v in vals) + " |")

    table("Corrections Sam keeps undoing", w["reverted_pairs"][:20], ["typed", "applied", "reverted", "applied_total"],
          "Pairs reverted at least twice and at least 30% of the time. Each is a correction to block or a word to add.")
    table("Words Sam refuses to have corrected", w["refused_words"][:20], ["typed", "reverts"],
          "Not in the dictionary or lexicon, reverted three or more times: add to the personal lexicon.")
    table("Lexicon candidates", w["lexicon_candidates"][:30], ["word", "n", "days", "app"],
          "Typed on two or more days, unknown to the dictionary and lexicon.")
    table("Missed spaces", w["missed_spaces"][:25], ["token", "n", "split"],
          "Two words committed as one: the space tap landed off the bar or was too light.")
    table("Garbled words that survived", w["garbled_survivors"][:25], ["token", "n", "likely"],
          "Unknown tokens close to a word Sam types often, left uncorrected.")
    table("Words that cost the most struggle", w["struggle_words"][:20], ["word", "n"])
    table("Autocorrect in literal fields", w["autocorrect_in_literal_fields"], ["app", "variation", "n"],
          "Should be empty: email, URL and password fields take input literally.")

    L += ["", "## App profiles (all time)", "",
          "Words Sam uses in an app at least twice as often as elsewhere. `app_vocab.tsv` holds the full list.", ""]
    for p in profiles[:10]:
        words = ", ".join(f"{x[0]} ({x[1]})" for x in p["distinctive"][:15])
        L.append(f"- **{p['app']}** ({p['words']} words): {words}")
    L.append("")
    return "\n".join(L)


# ---------------------------------------------------------------- main

def previous_harvest(out_root: Path, today: str) -> tuple[str | None, dict | None]:
    if not out_root.exists():
        return None, None
    dirs = sorted(d.name for d in out_root.iterdir() if d.is_dir() and re.match(r"^\d{4}-\d{2}-\d{2}$", d.name)
                  and d.name < today and (d / "harvest.json").exists())
    if not dirs:
        return None, None
    return dirs[-1], json.loads((out_root / dirs[-1] / "harvest.json").read_text())


def infer(out: Path, cmd: str) -> int:
    prompt = (HERE / "harvest_prompt.md").read_text()
    payload = prompt + "\n\n---\n\n# REPORT.md\n\n" + (out / "REPORT.md").read_text() + \
        "\n\n# harvest.json (window section)\n\n```json\n" + \
        json.dumps(json.loads((out / "harvest.json").read_text())["window"], indent=1)[:60000] + "\n```\n"
    # An empty working folder: the model gets the report on stdin and has no files to wander into.
    with tempfile.TemporaryDirectory() as cwd:
        res = subprocess.run(cmd, shell=True, input=payload, capture_output=True, text=True, timeout=900, cwd=cwd)
    if res.returncode != 0 or not res.stdout.strip():
        sys.stderr.write(f"infer command failed ({res.returncode}): {res.stderr[-2000:]}\n")
        return 1
    (out / "INSIGHTS.md").write_text(res.stdout)
    return 0


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--root", type=Path, default=None, help="keylog archive root (default: $KEYLOG_ARCHIVE_ROOT)")
    ap.add_argument("--build", type=Path, default=None, help="dataset build (default: <root>/derived/current)")
    ap.add_argument("--since", default=None, help="YYYY-MM-DD; default: the day after the last harvest, else 30 days")
    ap.add_argument("--until", default=None, help="YYYY-MM-DD; default: the build's last day")
    ap.add_argument("--out", type=Path, default=Path.home() / "harvests", help="parent folder for dated harvests")
    ap.add_argument("--dict", type=Path, default=None, help="unified_dictionary.tsv (default: from the repo)")
    ap.add_argument("--lexicon", type=Path, default=Path.home() / "omniboard-harvest/seed/personal_lexicon_seed.tsv")
    ap.add_argument("--infer", action="store_true", help="also ask a model for insights (writes INSIGHTS.md)")
    ap.add_argument("--infer-cmd", default="claude -p --output-format text",
                    help="command that reads the prompt on stdin and prints the answer")
    args = ap.parse_args()

    root = args.root or default_root()
    build = args.build or root / "derived" / "current"
    card = json.loads((build / "DATASET.json").read_text())
    until = args.until or card["time_range_local"][1][:10]
    prev_name, prev = previous_harvest(args.out, until)
    if args.since:
        since = args.since
    elif prev_name:
        since = prev.get("window_since_next") or prev_name
    else:
        since = (date.fromisoformat(until) - timedelta(days=30)).isoformat()

    dictionary = load_dictionary(args.dict)
    lexicon = load_lexicon(args.lexicon)
    if not dictionary:
        sys.stderr.write("warning: no dictionary found; unknown-word sections will be noisy\n")

    t0 = time.time()
    window = analyze_window(build, since, until, dictionary, lexicon)
    have = set(window["active_days"])
    d, missing = date.fromisoformat(since), []
    while d.isoformat() <= until:
        if d.isoformat() not in have:
            missing.append(d.isoformat())
        d += timedelta(days=1)
    h = health(root, build, missing)
    profiles, vocab = app_profiles(build, set(dictionary) | lexicon)

    out = args.out / until
    out.mkdir(parents=True, exist_ok=True)
    result = {"generated_at": datetime.now(timezone.utc).isoformat(timespec="seconds"),
              "build": card["build_id"], "since": since, "until": until,
              # The last day may still be filling (builds run every 6 h), so the next harvest recomputes it.
              "window_since_next": until,
              "previous_harvest": prev_name, "dictionary_words": len(dictionary), "lexicon_words": len(lexicon),
              "health": h, "window": window}
    (out / "harvest.json").write_text(json.dumps(result, indent=1))
    (out / "app_profiles.json").write_text(json.dumps(profiles, indent=1))
    with (out / "app_vocab.tsv").open("w", encoding="utf-8") as fh:
        fh.write("app\tword\tcount\tlift\n")
        for row in vocab:
            fh.write("\t".join(str(x) for x in row) + "\n")
    with (out / "lexicon_candidates.tsv").open("w", encoding="utf-8") as fh:
        fh.write("word\tcount\tdays\tapp\treason\n")
        for c in window["lexicon_candidates"]:
            fh.write(f"{c['word']}\t{c['n']}\t{c['days']}\t{c['app']}\ttyped\n")
        for c in window["refused_words"]:
            fh.write(f"{c['typed']}\t{c['reverts']}\t\t\trefused-correction\n")
    (out / "REPORT.md").write_text(render(h, window, profiles, since, until, prev))
    # Recall reads the whole build, not the window: a plate typed once a month still counts.
    recall = field_recall.build(field_recall.rows(build / "events.jsonl.gz"))
    field_recall.write_tsv(recall, out / "field_recall.tsv")

    # analyze.py's full summary rides along for dashboards (aggregates only).
    an = subprocess.run([sys.executable, str(HERE / "analyze.py"), "--build", str(build), "--out",
                         str(out / "summary.json")], capture_output=True, text=True)
    if an.returncode != 0:
        sys.stderr.write("analyze.py failed: " + an.stderr[-1000:] + "\n")

    latest = args.out / "latest"
    if latest.is_symlink() or not latest.exists():
        if latest.is_symlink():
            latest.unlink()
        latest.symlink_to(out.name)
    print(f"harvest {since}..{until} written to {out} in {time.time() - t0:.0f}s")
    for f in h["flags"]:
        print("  ! " + f)
    if args.infer:
        if not shutil.which(args.infer_cmd.split()[0]):
            sys.stderr.write(f"{args.infer_cmd.split()[0]} not found; skipped --infer\n")
            return 1
        print("asking the model for insights...")
        return infer(out, args.infer_cmd)
    return 0


if __name__ == "__main__":
    sys.exit(main())
