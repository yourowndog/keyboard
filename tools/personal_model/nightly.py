#!/usr/bin/env python3
"""Relearn Sam's typing overnight and hand the next build better assets.

Runs on Titan (systemd user timer `omniboard-nightly.timer`). Each night:

  1. harvest   the rolling week's report (harvest.py)
  2. relearn   lexicon, next words, field entries, correction gate
  3. score     on the last three weeks of real typing, using only what was known before
               them, against the engine without the new learning
  4. publish   the pieces that pass; a piece that fails keeps last night's version
  5. deliver   into private-assets/ on the build machine, so the next build has them

Nothing is installed on the phone and nothing is learned there (roadmap invariant 1).

    nightly.py                      # what the timer runs
    nightly.py --no-deliver         # everything except step 5
    nightly.py --init-from DIR      # first run: the assets the phone has now

Everything it writes is personal data and stays under ~/omniboard-nightly:

    runs/<date>/SUMMARY.md, report.json, assets/     current -> runs/<date>/assets
    history.jsonl                                    one line per night
"""
from __future__ import annotations

import argparse
import json
import os
import shutil
import subprocess
import sys
import time
from datetime import date, datetime, timedelta
from pathlib import Path

HERE = Path(__file__).resolve().parent
REPO = HERE.parents[1]
sys.path[:0] = [str(HERE), str(REPO / "training/correction_gate")]
import build_gate as gate  # noqa: E402
import engine as E  # noqa: E402
import learn as L  # noqa: E402

HOME = Path.home()
STRONG = ("KEPT", "REWORK", "SELF_FIX")  # Sam gave the answer himself
MIN_AGREEMENT = 0.97
MAX_HARM = 0.0005  # share of words the watch-only gate may wrongly change; going live needs none
PIECES = ("lexicon.tsv", "next_words.tsv", "field_recall.tsv", "gate")


# ---------------------------------------------------------------- files

def read_lexicon(path: Path) -> E.Lexicon:
    counts, learned, rejected, proven = {}, set(), [], set()
    for line in path.read_text(encoding="utf-8").splitlines():
        p = line.split("\t")
        if p[0] == "c" and len(p) >= 3:
            counts[p[1]] = max(counts.get(p[1], 0), int(p[2]))
        elif p[0] == "l":
            learned.add(p[1])
        elif p[0] == "p":
            proven.add(p[1])
        elif p[0] == "r" and len(p) >= 3:
            rejected.append((p[1], p[2]))
    return E.Lexicon(counts, learned, rejected, proven)


def write_lexicon(lex: E.Lexicon, path: Path) -> None:
    with open(path, "w", encoding="utf-8") as f:
        for w, n in sorted(lex.counts.items(), key=lambda kv: (-kv[1], kv[0]))[:36_000]:
            f.write(f"c\t{w}\t{n}\n")
        for w in sorted(lex.learned):
            f.write(f"l\t{w}\n")
        for w in sorted(lex.proven):
            f.write(f"p\t{w}\n")
        for t in sorted(lex.rejected):
            for r in sorted(lex.rejected[t]):
                f.write(f"r\t{t}\t{r}\n")


def lines(path: Path) -> int:
    return sum(1 for _ in open(path, encoding="utf-8")) if path.exists() else 0


# ---------------------------------------------------------------- scoring

def agreement(h: L.History, eng: E.Engine, days: set[str]) -> dict:
    """How often this copy of the engine picks what the phone logged that its engine picked."""
    same = total = 0
    for e in h.examples:
        g = e["engine"]
        if e["day"] in days and g.get("engine") and (g.get("typed") or "").lower() == e["typed"]:
            total += 1
            same += eng.commit(e["typed"], e["prev"], e["taps"]) == g["engine"].lower()
    return dict(same=same, words=total, rate=round(same / total, 4) if total else None)


def compare(examples: list, old: E.Engine, new: E.Engine) -> dict:
    """Both engines over the same words. `better`/`worse` count only Sam's own answers."""
    a = [(e, old.commit(e["typed"], e["prev"], e["taps"])) for e in examples]
    b = [(e, new.commit(e["typed"], e["prev"], e["taps"])) for e in examples]
    diff = [(e, x, y) for (e, x), (_, y) in zip(a, b) if gate.is_ok(e, x) != gate.is_ok(e, y)]
    return dict(old=gate.score_picks(a), new=gate.score_picks(b),
                better=sum(e["kind"] in STRONG and gate.is_ok(e, y) for e, _x, y in diff),
                worse=sum(e["kind"] in STRONG and gate.is_ok(e, x) for e, x, _y in diff),
                changed=[dict(kind=e["kind"], prev=e["prev"], typed=e["typed"], want=e["want"], old=x, new=y)
                         for e, x, y in diff])


def next_word_hits(h: L.History, window: set[str], base: E.Engine, table: dict) -> dict:
    """How often the word Sam typed next was one of the three on the bar."""
    n = old = new = 0
    last = {}
    for d, sess, w, src in h.words:
        a, b = last.get(sess, (None, None))
        last[sess] = (b, w) if w else (None, None)
        if d not in window or not w or not b or src == "VOICE":
            continue
        packaged = base.predict(b)
        mine = list(dict.fromkeys(table.get(f"{a} {b}", []) + table.get(b, []) + packaged))[:3]
        n += 1
        old += w in packaged
        new += w in mine
    return dict(words=n, packaged=round(old / n, 4), learned=round(new / n, 4)) if n else dict(words=0)


# ---------------------------------------------------------------- the night

def harvest(a, build: Path, out: Path) -> tuple[Path | None, dict]:
    until = json.loads((build / "DATASET.json").read_text())["time_range_local"][1][:10]
    since = (date.fromisoformat(until) - timedelta(days=6)).isoformat()
    cmd = [sys.executable, str(REPO / "tools/keylog_archive/harvest.py"), "--build", str(build), "--out", str(out),
           "--since", since, "--until", until]
    r = subprocess.run(cmd, capture_output=True, text=True, timeout=1200)
    folder = out / until
    if r.returncode or not (folder / "harvest.json").exists():
        return None, dict(error=(r.stderr or r.stdout)[-500:])
    j = json.loads((folder / "harvest.json").read_text())
    return folder, dict(since=since, until=until, headline=j["window"]["headline"], flags=j["health"]["flags"])


def night(a) -> dict:
    os.umask(0o077)
    root = a.root
    today = datetime.now().strftime("%Y-%m-%d")
    run = root / "runs" / today
    assets = run / "assets.new"
    shutil.rmtree(assets, ignore_errors=True)
    assets.mkdir(parents=True)
    current = root / "current"
    previous = current.resolve() if current.exists() else a.init_from
    if not previous or not Path(previous).is_dir():
        sys.exit("no current assets; pass --init-from DIR with the ones the phone has now")
    previous = Path(previous)
    build = a.dataset.resolve()
    a.build_id = build.name
    rep: dict = dict(date=today, build=build.name, pieces={})
    keep, why = {}, rep["pieces"]

    folder, rep["harvest"] = harvest(a, build, root / "harvests")

    h = L.History(build)
    base = E.Base(REPO)
    seed = read_lexicon(root / "seed/lexicon.tsv")
    typing = sorted({e["day"] for e in h.examples})
    window = set(typing[-a.test_days:])
    before = {d for d in h.days if d < min(window)}
    rep["window"] = [min(window), max(window)]
    tests = [e for e in h.examples if e["day"] in window]

    def learned(days: set[str]) -> E.Lexicon:
        lex = L.lexicon(h, days, base.has, seed)
        lex.proven = set(L.proven(h, days))
        return lex

    phone = E.Engine(base, lexicon=read_lexicon(previous / "lexicon.tsv"))
    rep["agreement"] = agreement(h, phone, set(typing[-10:]))
    rate = rep["agreement"]["rate"]
    trusted = rate is None or rate >= MIN_AGREEMENT

    # -- words, refusals and proven words
    blind = learned(before)
    old, new = E.Engine(base, lexicon=seed), E.Engine(base, lexicon=blind)
    c = rep["lexicon"] = compare(tests, old, new)
    full = learned(set(h.days))
    write_lexicon(full, assets / "lexicon.tsv")
    harm = lambda s: s.get("KEEP_KNOWN", {}).get("changed", 0)
    grown = lines(assets / "lexicon.tsv") >= 0.95 * lines(previous / "lexicon.tsv")
    keep["lexicon.tsv"] = trusted and grown and c["better"] >= c["worse"]
    why["lexicon.tsv"] = (f"{len(full.counts):,} words, {len(full.proven)} it must never correct; on Sam's own answers "
                          f"{c['better']} better, {c['worse']} worse")

    # -- next words
    word_ok = lambda lex: lambda w: w in ("i", "a", "u") or base.has(w) or lex.known(w)
    hits = rep["next_words"] = next_word_hits(h, window, old, L.next_words(h, before, word_ok(blind)))
    table = L.next_words(h, set(h.days), word_ok(full))
    with open(assets / "next_words.tsv", "w", encoding="utf-8") as f:
        for ctx in sorted(table):
            f.write(f"{ctx}\t{' '.join(table[ctx])}\n")
    keep["next_words.tsv"] = hits["words"] > 0 and hits["learned"] > hits["packaged"]
    why["next_words.tsv"] = (f"{len(table):,} contexts; right word on the bar {hits.get('learned', 0):.1%} of the time, "
                             f"{hits.get('packaged', 0):.1%} without it")

    # -- whole entries per field
    fresh = folder / "field_recall.tsv" if folder else None
    if fresh and fresh.exists():
        shutil.copy(fresh, assets / "field_recall.tsv")
    n, was = lines(assets / "field_recall.tsv"), lines(previous / "field_recall.tsv")
    keep["field_recall.tsv"] = n > 0 and n >= 0.6 * was
    why["field_recall.tsv"] = f"{n} lines, was {was}"

    # -- correction gate (watch-only on the phone; see docs/autocorrect/correction-gate.md)
    memo: dict = {}
    def lexicon_for(days):
        return memo.setdefault(len(days), learned(set(days)))
    g = rep["gate"] = gate.run(h, base, lexicon_for, str(run / "gate"), a)
    shutil.copytree(run / "gate/gate", assets / "gate")
    shutil.rmtree(run / "gate/gate")
    ok = lambda s, ks: sum(s.get(k, {}).get("ok", 0) for k in ks)
    gs, es, gw, ew = ok(g["gate"], STRONG), ok(g["engine"], STRONG), ok(g["gate"], ("STUCK",)), ok(g["engine"], ("STUCK",))
    keep["gate"] = trusted and gs >= es and harm(g["gate"]) <= harm(g["engine"]) + MAX_HARM * len(tests) and gw >= 0.95 * ew
    why["gate"] = (f"Sam's own answers {gs} right, engine {es}; corrections he left alone {gw}, engine {ew}; "
                   f"good words changed {harm(g['gate'])}, engine {harm(g['engine'])}")
    rep["gate_beats_engine"] = gs > es and gw >= ew and harm(g["gate"]) <= harm(g["engine"])

    # -- publish: failed pieces keep last night's version; one rename makes it live
    for p in PIECES:
        why[p] = dict(kept_new=bool(keep[p]), why=why[p])
        if not keep[p]:
            target = assets / p
            shutil.rmtree(target) if target.is_dir() else target.unlink(missing_ok=True)
            src = previous / p
            if src.is_dir():
                shutil.copytree(src, target)
            elif src.exists():
                shutil.copy(src, target)
    (assets / "MANIFEST.json").write_text(json.dumps(
        dict(built=datetime.now().astimezone().isoformat(timespec="seconds"), build=build.name, pieces=why), indent=1))
    final = run / "assets"
    if final.exists():
        # A second run on one day: `previous` may be this very folder, so replace it last.
        shutil.rmtree(final)
    assets.rename(final)
    link = root / "current.new"
    link.unlink(missing_ok=True)
    link.symlink_to(final.relative_to(root))
    link.replace(current)

    if a.deliver:
        r = subprocess.run(["rsync", "-a", "--chmod=Du=rwx,Dgo=,Fu=rw,Fgo=", str(final) + "/", a.deliver],
                           capture_output=True, text=True, timeout=300)
        rep["delivered"] = r.returncode == 0
        if r.returncode:
            rep["deliver_error"] = r.stderr[-300:]
    (run / "report.json").write_text(json.dumps(rep, indent=1))
    (run / "SUMMARY.md").write_text(summary(rep))
    with open(root / "history.jsonl", "a") as f:
        head = rep["harvest"].get("headline", {})
        f.write(json.dumps(dict(
            date=today, agreement=rate, kept={p: why[p]["kept_new"] for p in PIECES},
            undo_rate=head.get("autocorrect_revert_rate"), fix_rate=head.get("fix_rate"),
            missed_spaces=head.get("missed_space_per_1000_typed"), next_word=hits.get("learned"),
            gate_strong=gs, engine_strong=es, gate_beats_engine=rep["gate_beats_engine"],
            delivered=rep.get("delivered"))) + "\n")
    for old_run in sorted((root / "runs").iterdir())[:-a.keep_runs]:
        shutil.rmtree(old_run, ignore_errors=True)
    return rep


def summary(rep: dict) -> str:
    ag, head = rep["agreement"], rep["harvest"].get("headline", {})
    out = [f"# Nightly learning, {rep['date']}", "",
           f"Scored on {rep['window'][0]} to {rep['window'][1]}, knowing only what came before.", ""]
    out += [f"- {p}: {'new version kept' if v['kept_new'] else 'NOT better, last version stays'}. {v['why']}."
            for p, v in rep["pieces"].items()]
    if ag["rate"] is not None:
        out.append(f"- Copy of the engine agrees with the phone on {ag['rate']:.1%} of {ag['words']:,} words.")
    if head:
        out.append(f"- Last 7 days: {head['typed_words']:,} words typed, {head['autocorrect_revert_rate'] or 0:.1%} of "
                   f"corrections undone, {head['missed_space_per_1000_typed']} missed spaces per 1,000.")
    out += [f"- Pipeline: {f}" for f in rep["harvest"].get("flags", [])]
    if "error" in rep["harvest"]:
        out.append(f"- HARVEST FAILED: {rep['harvest']['error']}")
    if "delivered" in rep:
        out.append("- Delivered to the build machine." if rep["delivered"] else f"- NOT delivered: {rep.get('deliver_error')}")
    return "\n".join(out) + "\n"


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--dataset", type=Path, default=HOME / "datasets/sam-keylog/derived/current")
    ap.add_argument("--root", type=Path, default=HOME / "omniboard-nightly")
    ap.add_argument("--init-from", type=Path)
    ap.add_argument("--deliver", default="sisyphus:projects/keyboard/private-assets/ime/personal/")
    ap.add_argument("--no-deliver", dest="deliver", action="store_const", const=None)
    ap.add_argument("--keep-runs", type=int, default=30)
    gate.options(ap)
    a = ap.parse_args()
    t0 = time.time()
    rep = night(a)
    print(summary(rep))
    print(f"{time.time() - t0:.0f} s")
    if not all(v["kept_new"] for v in rep["pieces"].values()) or rep.get("delivered") is False:
        print("some pieces were not updated", file=sys.stderr)


if __name__ == "__main__":
    main()
