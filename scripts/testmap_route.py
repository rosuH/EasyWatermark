#!/usr/bin/env python3
"""Audited continuous Android routes. Source cases remain independent."""
from __future__ import annotations

import hashlib
import json
import re
from pathlib import Path

from testmap_agent_device import agent_device_cases_by_id, case_script_path, case_supports_platform
from testmap_steps import parse_ad

ROOT = Path(__file__).resolve().parents[1]
# Exact payloads establish these boundaries. Changed scripts require a new audit.
_BOUNDARIES = {
    "editor-to-text-edit-sheet": ("editor", "editor", "1ec6f3ae62d03c90ea35536e1b748d53c86d6c02313d56c3c5dff0c685d60267"),
    "editor-typeface-style": ("editor", "editor-font", "8688f069d2e1b16aa262692b75f45c590675473a13a6fdfbb6e35824a80e6b07"),
    "editor-to-about": ("editor", "editor", "463ea634bf3214e9d706b7f1f1d24d744fd444840b763fb2e3ec83a9781c44d5"),
    "launch-to-about": ("home", "home", "fe49019515441d2e141c6746e5a462a1b941d4fd49229867f03436d5de567cf9"),
    "about-to-open-source": ("home", "home", "ef4956463eda245df1604ed472533dd3820e8473d2a8b6fd8230306d3b936926"),
    "about-wallpaper": ("home", "home", "8f8d7fd7fc0a04f8f1058ebbbfc7230a41e02cb1c7721d93f41057517c814c62"),
}


def route_plan(tasks: list[str], device: str = "auto") -> dict:
    """Read only; reject unsupported transitions before touching any device."""
    segments = []
    try:
        if not isinstance(tasks, list) or len(tasks) < 2 or len(tasks) > 20:
            raise ValueError("A continuous route needs 2 to 20 Device walk cases.")
        if len(set(tasks)) != len(tasks):
            raise ValueError("Choose each case once; Repeat repeats the whole route.")
        if not isinstance(device, str):
            raise ValueError("device must be a string")
        if device.startswith("ios"):
            raise ValueError("These continuous routes support Android only.")
        cases = agent_device_cases_by_id()
        previous = None
        for task in tasks:
            match = re.fullmatch(r"edge:([a-z0-9-]+)@android#agent", task) if isinstance(task, str) else None
            if not match:
                raise ValueError("Continuous routes require Android Device walk only; remove Checks and other platforms.")
            edge = match[1]
            if edge not in _BOUNDARIES:
                raise ValueError(f"{edge} has no audited continuous entry and exit. Run it as an independent case.")
            entry, exit_, expected = _BOUNDARIES[edge]
            if previous and previous != entry:
                raise ValueError(f"{edge} needs {entry}, but the previous case ends at {previous}. Change the order or use independent cases.")
            case = cases.get(edge) or {}
            if case.get("setup") != entry or not case_supports_platform(case, "android"):
                raise ValueError(f"{edge} setup or platform changed; its route boundary needs review.")
            source = case_script_path(case, "android")
            raw = source.read_bytes()
            sha = hashlib.sha256(raw).hexdigest()
            if source.suffix != ".ad" or sha != expected:
                raise ValueError(f"{edge} script changed; its route boundary needs review.")
            rows = parse_ad(raw.decode(), "android")
            if not rows or rows[0]["command"] != "open" or rows[-1]["command"] != "close":
                raise ValueError(f"{edge} has an unsupported session boundary.")
            segments.append({"task_id": task, "edge_id": edge, "source": str(source.relative_to(ROOT)),
                             "source_sha256": sha, "entry": entry, "exit": exit_, "steps": len(rows) - 2})
            previous = exit_
        return {"supported": True, "platform": "android", "setup": segments[0]["entry"], "segments": segments}
    except (ValueError, OSError, TypeError) as exc:
        return {"supported": False, "reason": str(exc), "segments": segments}


def materialize_route(plan: dict, root: Path, repeat: int = 1) -> dict:
    """One initial open, no relaunch between segments; cleanup owns session close."""
    tasks = [segment["task_id"] for segment in plan["segments"]]
    checked = route_plan(tasks)
    if not checked["supported"] or checked != plan:
        raise ValueError(checked.get("reason") or "Route source identity changed after planning.")
    digest = hashlib.sha256(json.dumps(plan, sort_keys=True).encode()).hexdigest()[:12]
    route_id = "route-" + digest
    source = root / "scripts" / f"{route_id}-r{repeat}.ad"
    lines = ["context platform=android"]
    provenance, segments = [], []
    n = 0
    for index, segment in enumerate(plan["segments"]):
        original = ROOT / segment["source"]
        rows = parse_ad(original.read_text(), "android")
        # Only one audited source uses env today; preserve it without interpreting DSL.
        lines.extend(line for line in original.read_text().splitlines() if line.strip().startswith("env "))
        start = n + 1
        for row in rows:
            if row["command"] == "close" or (row["command"] == "open" and index):
                continue
            n += 1
            lines.append((row["command"] + " " + row["args"]).strip())
            provenance.append({"n": n, "source_task_id": segment["task_id"], "source_step": row["n"],
                               "source_sha256": segment["source_sha256"]})
        segments.append({**segment, "start_step": start, "end_step": n})
    source.parent.mkdir(parents=True, exist_ok=True)
    if source.exists():
        raise ValueError("Route script already exists; refusing stale evidence reuse.")
    source.write_text("\n".join(lines) + "\n")
    metadata = {"route_id": route_id, "route_script": str(source),
                "route_script_sha256": hashlib.sha256(source.read_bytes()).hexdigest(), "route_segments": segments,
                "route_provenance": provenance, "route_session": f"testmap-{root.name}-{route_id}-r{repeat}"}
    source.with_suffix(".route.json").write_text(json.dumps(metadata, indent=2) + "\n")
    return metadata
