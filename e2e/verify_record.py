"""Run records for e2e/verify.py: tree stamp, one directory per run, summary, latest copies, --status.

build/verify/runs/<UTC yyyymmddThhmmssZ>-<sha>[-dirty]/{report.json, summary.md, logs/}; the newest KEEP
are kept. build/verify/latest.json / latest.md copy the newest finished run. A --tier merge run on a tree that an
earlier run covers holds only the owed device timings and names that run in "reused"; its PASS vouches for the tree
like that run's (which may be pruned by then), its FAIL takes nothing away from it.

Tree stamp: the git tree id of the working tree as `git add -A` would stage it (tracked edits, staged
or not, plus untracked non-ignored files), built in a throwaway copy of the index, so it is a content
hash that survives committing: a commit of exactly the verified changes keeps the same tree id. It
writes blob/tree objects to the object store (like `git stash create`), never refs or the real index.
"""
import json, os, shutil, tempfile, time
from pathlib import Path

from verify_lib import ROOT, sh

OUT = ROOT / "build/verify"
RUNS = OUT / "runs"
KEEP = 20


def git_tree():
    """Tree id of the working tree content, or None outside git."""
    rc, idx = sh(["git", "rev-parse", "--git-path", "index"])
    if rc != 0:
        return None
    src = Path(idx.strip()) if os.path.isabs(idx.strip()) else ROOT / idx.strip()
    with tempfile.TemporaryDirectory() as d:
        env = dict(os.environ, GIT_INDEX_FILE=str(Path(d) / "index"))
        if src.is_file():
            shutil.copyfile(src, env["GIT_INDEX_FILE"])
        elif sh(["git", "read-tree", "HEAD"], env=env)[0] != 0:
            return None
        if sh(["git", "add", "-A", "--", "."], env=env)[0] != 0:
            return None
        rc, tree = sh(["git", "write-tree"], env=env)
    return tree.strip() if rc == 0 else None


def changed_between(tree_a, tree_b):
    """Paths that differ between two tree ids, or None if git cannot tell (e.g. a pruned object)."""
    rc, out = sh(["git", "-c", "core.quotepath=off", "diff", "--name-only", "--no-renames", tree_a, tree_b])
    return None if rc != 0 else [p for p in out.splitlines() if p.strip()]


def head_short():
    return sh(["git", "rev-parse", "--short", "HEAD"])[1].strip() or "nohead"


def is_dirty():
    return bool(sh(["git", "status", "--porcelain"])[1].strip())


def new_run_dir(sha, dirty):
    base = f"{time.strftime('%Y%m%dT%H%M%SZ', time.gmtime())}-{sha}{'-dirty' if dirty else ''}"
    for i in range(1, 100):
        d = RUNS / (base if i == 1 else f"{base}.{i}")
        try:
            d.mkdir(parents=True)
            (d / "logs").mkdir()
            return d
        except FileExistsError:
            continue
    raise RuntimeError(f"cannot create a run directory under {RUNS}")


def prune(keep=KEEP):
    runs = sorted(p for p in RUNS.iterdir() if p.is_dir()) if RUNS.is_dir() else []
    for p in runs[:-keep] if len(runs) > keep else []:
        shutil.rmtree(p, ignore_errors=True)


def write(run_dir, data, md):
    """report.json + summary.md in the run dir, then atomic latest.json / latest.md copies."""
    js = json.dumps(data, indent=2) + "\n"
    (run_dir / "report.json").write_text(js)
    (run_dir / "summary.md").write_text(md)
    for name, text in (("latest.json", js), ("latest.md", md)):
        tmp = OUT / f".{name}.{os.getpid()}"
        tmp.write_text(text); os.replace(tmp, OUT / name)
    prune()


def reports():
    """(run dir name, report) newest first; unreadable or unfinished runs are skipped."""
    out = []
    for d in sorted((p for p in RUNS.iterdir() if p.is_dir()), reverse=True) if RUNS.is_dir() else []:
        try:
            out.append((d.name, json.loads((d / "report.json").read_text())))
        except (OSError, ValueError):
            continue
    return out


def covering(rep, merge_base):
    """Why a PASS report cannot vouch for the current diff, or None if it can."""
    sel = rep.get("selection") or {}
    if rep.get("verdict") != "PASS":
        return f"verdict {rep.get('verdict')}"
    if sel.get("mode") != "verify":
        return f"a {sel.get('mode')} run"
    if not rep.get("tree") or rep.get("tree") != rep.get("tree_end"):
        return "the tree changed while it ran"
    if sel.get("skip_build"):
        return "--skip-build (journeys may have run a stale app)"
    if sel.get("tier") != "release" and sel.get("merge_base") != merge_base:
        return f"selected against another base ({sel.get('base')} @ {str(sel.get('merge_base'))[:10]})"
    return None


def covering_runs(tree, merge_base, docs_only, reasons=None):
    """(run dir name, report, how) of every PASS run that vouches for this tree, newest first. docs_only(paths) -> True
    when those paths need no checks. Why the other runs do not count goes to reasons."""
    reasons = [] if reasons is None else reasons
    for name, rep in reports() if tree else []:
        why = covering(rep, merge_base)
        if rep.get("tree") == tree:
            if why is None:
                yield name, rep, f"run {name} ({rep['selection'].get('tier')} tier, PASS) verified this exact tree"
            else:
                reasons.append(f"run {name} on this tree does not count: {why}")
        elif why is None:
            diff = changed_between(rep["tree"], tree)
            if diff is not None and docs_only(diff):
                yield name, rep, f"run {name} passed; since then only docs/assets changed ({len(diff)} files)"
            elif diff is not None and not reasons:
                reasons.append(f"product files changed since the last PASS run {name} ({len(diff)} files differ)")


def owed_timings(metrics, runs):
    """The metrics that no run of covering_runs() measured. Those runs are a PASS, so what they measured passed."""
    done = {c.get("metric") for _, rep, _ in runs for c in rep.get("checks", [])}
    return [m for m in metrics if m not in done]


def status(tree, merge_base, docs_only, timings=()):
    """(exit code, lines). timings: the device metrics that --tier merge needs for this tree."""
    cmd, reasons = "run: scripts/verify.sh" + (" --tier merge" if timings else ""), []
    if tree is None:
        return 3, ["UNVERIFIED: cannot compute the tree stamp (not a git work tree?)", cmd]
    runs = covering_runs(tree, merge_base, docs_only, reasons)
    first = next(runs, None)
    if first:
        owed = owed_timings(timings, [first, *runs]) if timings else []
        return (3, [f"UNVERIFIED: {first[2]}, but not its device timings: {', '.join(owed)}", cmd]) if owed else \
            (0, [f"VERIFIED: {first[2]}"])
    if not reasons:
        reasons.append("no verify run recorded for this tree" if RUNS.is_dir() else "no verify runs recorded yet")
    return 3, [f"UNVERIFIED: {reasons[0]}", cmd]
