#!/usr/bin/env python3
"""Content evidence for pending upstream changes.

For every `Pending review` row of upstream_audit.tsv, reads the upstream commit's diff and looks for its
added lines in Anikku's tracked files, and for its removed lines too. Lines are compared after trimming
whitespace; imports, package lines, bare punctuation and short lines are ignored, as they match by chance.

The report (patch_evidence.tsv, ignored by git) is triage only: it orders the review by how much of each
change's text is already here. A matching ratio is never evidence on its own; an override row needs a
code-level reading of the behaviour (call sites, conditions, tests), written by hand.

Usage: patch_evidence.py <reference repos dir>
"""
import csv
import subprocess
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
AUDIT = HERE.parent / "upstream_audit.tsv"
REPORT = HERE.parent / "patch_evidence.tsv"

TEXT = (".kt", ".kts", ".java", ".toml", ".xml", ".pro", ".sq", ".sqm", ".json", ".yml", ".yaml", ".properties",
        ".gradle", ".cfg", ".proto")
REPO_DIRS = {"komikku-fork": "komikku"}


def significant(line):
    s = line.strip()
    if len(s) < 15:
        return None
    if s.startswith(("import ", "package ", "//", "*", "/*", "<!--")):
        return None
    if not any(c.isalnum() for c in s):
        return None
    return s


def index_anikku():
    names = subprocess.run(["git", "ls-files"], cwd=ROOT, capture_output=True, text=True, check=True).stdout
    where = {}
    for name in names.splitlines():
        if not name.endswith(TEXT) or name.startswith("docs/"):
            continue
        try:
            lines = (ROOT / name).read_text(encoding="utf-8", errors="replace").splitlines()
        except OSError:
            continue
        for number, line in enumerate(lines, 1):
            s = significant(line)
            if s and s not in where:
                where[s] = f"{name}:{number}"
    return where


def diff_lines(repo, sha):
    out = subprocess.run(
        ["git", "show", "--format=", "--unified=0", "--no-renames", sha],
        cwd=repo, capture_output=True, text=True, encoding="utf-8", errors="replace",
    ).stdout
    added, removed, current = [], [], None
    for line in out.splitlines():
        if line.startswith("+++ "):
            current = line[6:] if line.startswith("+++ b/") else None
            continue
        if line.startswith("--- "):
            continue
        if current is None or not current.endswith(TEXT) or "/values-" in current or "/moko-resources/" in current \
                and "/base/" not in current:
            continue
        if line.startswith("+"):
            s = significant(line[1:])
            if s:
                added.append(s)
        elif line.startswith("-"):
            s = significant(line[1:])
            if s:
                removed.append(s)
    added_set = set(added)
    return sorted(added_set), sorted(set(removed) - added_set)


def main():
    refs = Path(sys.argv[1])
    where = index_anikku()
    with AUDIT.open(encoding="utf-8", newline="") as f:
        rows = [r for r in csv.DictReader(f, delimiter="\t") if r["status"] == "Pending review"]

    report = []
    for row in rows:
        repo = refs / REPO_DIRS.get(row["upstream"], row["upstream"])
        added, removed = diff_lines(repo, row["commit"])
        found = [a for a in added if a in where]
        remaining = [r for r in removed if r in where]
        ratio = len(found) / len(added) if added else 0.0
        report.append([row["commit"], row["upstream"], row["phase"], row["subsystem"], len(added), len(found),
                       f"{ratio:.2f}", len(removed), len(remaining), row["title"]])

    with REPORT.open("w", encoding="utf-8", newline="") as f:
        w = csv.writer(f, delimiter="\t", lineterminator="\n")
        w.writerow(["commit", "upstream", "phase", "subsystem", "added", "found", "ratio", "removed", "remaining",
                    "title"])
        w.writerows(sorted(report, key=lambda r: (r[2], float(r[6]))))
    print(f"{len(rows)} pending; report in {REPORT.name}")


if __name__ == "__main__":
    main()
