#!/usr/bin/env python3
"""Run the gate's own unit tests, every e2e/test_*.py, in up to 6 processes at the same time.

usage: python3 -I e2e/run_tests.py          exit 0 when every test ran exactly once and passed

Each test runs in a process of its own; a free process takes the next one. A test marked `alone = True` (it limits
its own wall time) runs after the others, with nothing beside it. The last line gives the counts; a number of tests
run that differs from the number unittest discovers is a failure.
"""
import os, re, subprocess, sys, time, unittest
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

sys.dont_write_bytecode = True  # no __pycache__ in e2e/
HERE, PROCESSES = Path(__file__).resolve().parent, min(6, os.cpu_count() or 1)
CHILD = "import sys, unittest; sys.dont_write_bytecode = True; sys.path.insert(0, sys.argv[1]); " \
        "unittest.main(module=None, argv=['unittest', sys.argv[2]])"


def tests(suite):
    for t in suite:
        yield from tests(t) if isinstance(t, unittest.TestSuite) else [t]


def run(test):
    """(tests run, skipped, passed?) of one test in its own process; prints its output when it is done."""
    t = time.time()
    r = subprocess.run([sys.executable, "-I", "-c", CHILD, str(HERE), test.id()], stdout=subprocess.PIPE,
                       stderr=subprocess.STDOUT, text=True, errors="replace")
    n, skipped = (re.search(p, r.stdout, re.M) for p in (r"^Ran (\d+) test", r"^OK \(skipped=(\d+)\)"))
    print(f"{'ok  ' if r.returncode == 0 else 'FAIL'} {test.id()} {time.time() - t:.1f} s\n"
          + (r.stdout if r.returncode or skipped else ""), end="", flush=True)
    return int(n[1]) if n else 0, int(skipped[1]) if skipped else 0, r.returncode == 0


def main():
    t, found = time.time(), list(tests(unittest.defaultTestLoader.discover(str(HERE), "test_*.py", str(HERE))))
    alone = [x for x in found if getattr(getattr(x, x._testMethodName, None), "alone", False)]
    with ThreadPoolExecutor(PROCESSES) as pool:
        got = list(pool.map(run, [x for x in found if x not in alone]))
    got += map(run, alone)
    ran, skipped, failed = sum(n for n, _, _ in got), sum(s for _, s, _ in got), sum(not ok for _, _, ok in got)
    print(f"GATE TESTS: {ran} run, {failed} failed, {skipped} skipped, {len(found)} discovered, {time.time() - t:.0f} s")
    return 0 if found and ran == len(found) and not failed else 1


if __name__ == "__main__":
    sys.exit(main())
