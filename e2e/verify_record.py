"""Run records for e2e/verify.py: tree stamp, one directory per run, summary, latest copies, --status.

build/verify/runs/<UTC yyyymmddThhmmssZ>-<sha>[-dirty]/{report.json, summary.md, logs/}; the newest KEEP
are kept. build/verify/latest.json / latest.md copy the newest finished run.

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


def status(tree, merge_base, docs_only):
    """(exit code, lines). docs_only(paths) -> True when those paths need no checks."""
    if tree is None:
        return 3, ["UNVERIFIED: cannot compute the tree stamp (not a git work tree?)", "run: scripts/verify.sh"]
    reasons = []
    for name, rep in reports():
        why = covering(rep, merge_base)
        if rep.get("tree") == tree:
            if why is None:
                return 0, [f"VERIFIED: run {name} ({rep['selection'].get('tier')} tier, PASS) verified this exact tree"]
            reasons.append(f"run {name} on this tree does not count: {why}")
        elif why is None:
            diff = changed_between(rep["tree"], tree)
            if diff is not None and docs_only(diff):
                return 0, [f"VERIFIED: run {name} passed; since then only docs/assets changed ({len(diff)} files)"]
            if diff is not None and not reasons:
                reasons.append(f"product files changed since the last PASS run {name} ({len(diff)} files differ)")
    if not reasons:
        reasons.append("no verify run recorded for this tree" if RUNS.is_dir() else "no verify runs recorded yet")
    return 3, [f"UNVERIFIED: {reasons[0]}", "run: scripts/verify.sh"]
