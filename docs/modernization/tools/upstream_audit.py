#!/usr/bin/env python3
"""Generates the per-commit upstream audit.

Usage: python upstream_audit.py <directory holding the reference clones>

Automation never marks a change as integrated from a title. "Already present" needs the commit in
Anikku's history or a cherry-pick reference to it. A matching title only gives "Needs verification".
Manual decisions live in upstream_overrides.tsv, keyed by commit, and survive regeneration.
"""
import collections
import csv
import pathlib
import re
import subprocess
import sys

HERE = pathlib.Path(__file__).resolve().parent
ROOT = HERE.parents[2]
OUT_TSV = HERE.parent / "upstream_audit.tsv"
OUT_MD = HERE.parent / "UPSTREAM_AUDIT.md"
OVERRIDES = HERE.parent / "upstream_overrides.tsv"
SINCE = "2024-01-01"
BASELINE = "08f53d49ae"
# The only reader files Anikku keeps: the cover viewer and screenshot notifier use them.
RETAINED_READER_FILES = ("ui/reader/SaveImageNotifier.kt", "ui/reader/viewer/ReaderPageImageView.kt")

# Earlier repositories are preferred as the canonical source of a change with copies elsewhere.
REPOS = [
    ("mihon", "mihon", "origin/main"),
    ("aniyomi", "aniyomi", "origin/main"),
    ("tachiyomisy", "tachiyomisy", "origin/master"),
    ("komikku", "komikku", "origin/master"),
    ("animiru", "animiru", "origin/animiru-new-main"),
    ("komi-kun", "komi-kun", "origin/master"),
    ("komikku-fork", "komikku-fork", "origin/main"),
]
SUBSYSTEMS = [
    ("player", r"ui/player/|mpv|/player/"),
    ("sync", r"data/sync/|domain/sync/|anime_sync|manga_sync"),
    ("backup", r"data/backup/"),
    ("database", r"sqldelight|data/src/main/java/tachiyomi/data/(DatabaseHandler|AndroidDatabaseHandler)"),
    ("extensions", r"/extension/|extensionrepo|extension_repos"),
    ("downloads", r"data/download/|domain/download/"),
    ("trackers", r"data/track/|domain/track/|presentation/track/|ui/manga/track/|ui/anime/track/"),
    ("network", r"/network/|webview"),
    ("library", r"ui/library/|presentation/library/|domain/library/|data/library/"),
    ("browse", r"ui/browse/|presentation/browse/|domain/source/"),
    ("details", r"ui/manga/|ui/anime/|presentation/manga/|presentation/anime/|presentation/entries/"),
    ("history-updates", r"ui/history/|ui/updates/|upcoming|presentation/history/|presentation/updates/|ui/stats/"),
    ("settings-ui", r"presentation/more/|presentation/components/|presentation-core/|presentation/theme|domain/ui/"),
    ("architecture", r"/di/|App\.kt|metro|core/common/"),
    ("build", r"\.gradle|gradle/|buildSrc/|\.github/|proguard"),
]
PHASES = {
    "database": "4", "sync": "5", "extensions": "6", "library": "7", "details": "7", "history-updates": "7",
    "browse": "7", "player": "8", "downloads": "10", "backup": "11", "network": "12", "trackers": "13",
    "settings-ui": "14", "build": "14", "architecture": "3", "other": "14",
}
FIELDS = ["upstream", "pr", "commit", "date", "title", "author", "subsystem", "phase", "status", "local",
          "evidence", "also_in", "notes", "tests"]


def git(repo, *args):
    return subprocess.check_output(["git", "-C", str(repo), *args], encoding="utf-8", errors="replace")


def commits(repo, rev):
    fmt = "%x1e%H%x1f%cs%x1f%an%x1f%s%x1f%b%x1f"
    # Rename detection would download every blob of a partial clone.
    out = git(repo, "log", rev, f"--since={SINCE}", "--no-merges", "--no-renames", "--name-only", f"--format={fmt}")
    for record in out.split("\x1e")[1:]:
        sha, date, author, title, body, names = record.split("\x1f")
        yield sha, date, author, title, body, [n for n in names.split("\n") if n]


def normalize(title):
    title = re.sub(r"\((?:[\w.-]+/[\w.-]+)?#\d+\)", "", title)
    title = re.sub(r"^(?:\w+)(?:\([^)]*\))?!?:\s*", "", title)
    return re.sub(r"[^a-z0-9]+", " ", title.lower()).strip()


def file_keys(names):
    """File names with the manga and anime vocabulary unified, so ports between forks still compare equal."""
    keys = set()
    for name in names:
        base = name.rsplit("/", 1)[-1].lower()
        if base in ("changelog.md", "strings.xml", "plurals.xml") or base.endswith(".toml"):
            continue
        for anime, manga in (("anime", "manga"), ("episode", "chapter"), ("seen", "read"), ("viewmodel", "screenmodel")):
            base = base.replace(anime, manga)
        keys.add(base)
    return keys


def same_change(title_key, first, second):
    """Equal titles are one change only if the title is specific and the commits touch the same files."""
    if len(title_key.split()) < 3 or not first or not second:
        return False
    return len(first & second) / min(len(first), len(second)) >= 0.5


def noise_reason(author, title, names):
    if re.search(r"renovate|dependabot", author, re.I):
        return "automated dependency update, handled in Phase 14"
    if re.search(r"^translations? update|translated using weblate|^update translations", title, re.I):
        return "translation update, managed by Weblate"
    if not names:
        return "no file changes"
    if all("moko-resources/" in n and "/base/" not in n for n in names):
        return "translation update, managed by Weblate"
    if all(n.startswith(".github/") for n in names):
        return "CI configuration of another repository"
    if all(n.lower() in ("changelog.md", "readme.md") for n in names):
        return "documentation of another repository"
    if all("/ui/reader/" in n or "/presentation/reader/" in n for n in names) and not any(
        n.endswith(RETAINED_READER_FILES) for n in names
    ):
        return "manga reader only, Anikku has no reader"
    return None


def subsystem(names):
    counts = collections.Counter()
    for name in names:
        for key, pattern in SUBSYSTEMS:
            if re.search(pattern, name, re.I):
                counts[key] += 1
                break
    return counts.most_common(1)[0][0] if counts else "other"


def pull_requests(repo):
    """Maps commits to the listed PR refs that contain them."""
    result = collections.defaultdict(list)
    default = git(repo, "symbolic-ref", "--short", "refs/remotes/origin/HEAD").strip()
    for ref in git(repo, "for-each-ref", "--format=%(refname)", "refs/pr").split():
        number = ref.rsplit("/", 1)[1]
        for sha in git(repo, "rev-list", "--no-merges", f"{default}..{ref}").split():
            result[sha].append(number)
    return result


def main():
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    refs = pathlib.Path(sys.argv[1])
    reader_files = git(
        ROOT, "ls-files", "app/src/main/java/eu/kanade/tachiyomi/ui/reader", "app/src/main/java/eu/kanade/presentation/reader",
    ).split()
    unexpected = [f for f in reader_files if not f.endswith(RETAINED_READER_FILES)]
    if unexpected:
        sys.exit(f"The reader rule assumes only shared helpers remain, found: {unexpected}")

    # Modernization commits cite what they adapted, often partially, so their outcome is recorded in overrides.
    local = git(ROOT, "log", BASELINE, "--format=%H%x1f%s%x1f%b%x1e").split("\x1e")
    local_shas, local_titles, local_text, reverted = set(), {}, [], set()
    for entry in local:
        parts = entry.strip().split("\x1f")
        if len(parts) == 3:
            local_shas.add(parts[0])
            local_titles.setdefault(normalize(parts[1]), parts[0][:10])
            local_text.append(parts[2])
            revert = re.match(r'Revert "(.+)"', parts[1])
            if revert:
                reverted.add(normalize(revert.group(1)))
    referenced = set(re.findall(r"cherry picked from commit ([0-9a-f]{40})", "\n".join(local_text)))

    def is_referenced(sha):
        return sha in referenced

    overrides = {}
    if OVERRIDES.exists():
        with OVERRIDES.open(encoding="utf-8", newline="") as handle:
            for row in csv.DictReader(handle, delimiter="\t"):
                overrides[row["commit"]] = row

    rows = collections.defaultdict(list)
    excluded = collections.Counter()
    scanned = collections.Counter()
    seen = set()
    for label, directory, rev in REPOS:
        repo = refs / directory
        prs = pull_requests(repo) if list(git(repo, "for-each-ref", "refs/pr").split()) else {}
        history = list(commits(repo, rev))
        known = {c[0] for c in history}
        extra = [s for s in prs if s not in known]
        if extra:
            # Pre-squash commits of listed PRs that exist only on the PR ref.
            stdin = "\n".join(extra)
            out = subprocess.run(
                ["git", "-C", str(repo), "log", "--stdin", "--no-walk", "--no-merges", "--no-renames", "--name-only",
                 "--format=%x1e%H%x1f%cs%x1f%an%x1f%s%x1f%b%x1f"],
                input=stdin, capture_output=True, encoding="utf-8", errors="replace", check=True,
            ).stdout
            for record in out.split("\x1e")[1:]:
                sha, date, author, title, body, names = record.split("\x1f")
                history.append((sha, date, author, title, body, [n for n in names.split("\n") if n]))
        for sha, date, author, title, body, names in history:
            if sha in seen:
                continue
            seen.add(sha)
            scanned[label] += 1
            reason = noise_reason(author, title, names)
            if reason:
                excluded[reason] += 1
                continue
            key = normalize(title) or sha
            files = file_keys(names)
            copy = next((r for r in rows.get(key, []) if same_change(key, r["_files"], files)), None)
            if copy:
                if label not in copy["also_in"] and label != copy["upstream"]:
                    copy["also_in"].append(label)
                if (sha in local_shas or is_referenced(sha)) and key not in reverted:
                    copy["status"] = "Already present"
                    copy["evidence"] = f"{label} {sha[:10]} is in Anikku history"
                continue
            number = re.search(r"#(\d+)\)?$", title)
            pr = ",".join(f"#{n}" for n in prs.get(sha, [])) or (f"#{number.group(1)}" if number else "")
            area = subsystem(names)
            if sha in local_shas:
                status, evidence = "Already present", "commit is in Anikku history"
            elif is_referenced(sha):
                status, evidence = "Already present", "referenced by an Anikku commit"
            elif key in local_titles:
                status, evidence = "Needs verification", f"same title as {local_titles[key]}"
            else:
                status, evidence = "Pending review", ""
            if key in reverted:
                status, evidence = "Needs verification", "a commit with this title was reverted in Anikku"
            rows[key].append({
                "upstream": label, "pr": pr, "commit": sha[:10], "date": date, "title": title.replace("\t", " "),
                "author": author, "subsystem": area, "phase": PHASES[area], "status": status, "local": "",
                "evidence": evidence, "also_in": [], "notes": "", "tests": "", "_files": files,
            })

    output = sorted(
        (row for group in rows.values() for row in group),
        key=lambda r: (int(r["phase"]), r["subsystem"], r["date"], r["commit"]),
    )
    for row in output:
        del row["_files"]
        row["also_in"] = ",".join(row["also_in"])
        override = overrides.get(row["commit"])
        if override:
            for field in ("status", "local", "notes", "tests"):
                if override.get(field):
                    row[field] = override[field]
    with OUT_TSV.open("w", encoding="utf-8", newline="") as handle:
        writer = csv.DictWriter(handle, FIELDS, delimiter="\t", lineterminator="\n")
        writer.writeheader()
        writer.writerows(output)

    heads = {label: git(refs / directory, "rev-parse", "--short=10", rev).strip() for label, directory, rev in REPOS}
    statuses = collections.Counter(r["status"] for r in output)
    table = collections.defaultdict(collections.Counter)
    for row in output:
        table[(int(row["phase"]), row["subsystem"])][row["status"]] += 1
    columns = sorted(statuses)
    lines = [
        "# Upstream audit summary", "",
        "<!-- Generated by tools/upstream_audit.py. Record decisions in upstream_overrides.tsv. -->", "",
        f"Commits since {SINCE}, without merges. Copies of one change are grouped by normalized title.", "",
        "`Pending review` means nobody has compared the change with Anikku yet. `Needs verification` means only",
        "the title matched, which is not evidence of integration.", "",
        "## Reference heads", "",
        "| Repository | Head | Commits scanned |", "|---|---|--:|",
    ]
    lines += [f"| {label} | `{heads[label]}` | {scanned[label]} |" for label, _, _ in REPOS]
    lines += ["", f"**{sum(scanned.values())}** commits scanned, **{sum(excluded.values())}** excluded by rule, "
              f"**{len(output)}** distinct changes tracked.", "", "## Excluded by rule", "",
              "| Reason | Commits |", "|---|--:|"]
    lines += [f"| {reason} | {count} |" for reason, count in excluded.most_common()]
    lines += ["", "## Status by phase", "", "| Phase | Subsystem | " + " | ".join(columns) + " | Total |",
              "|--:|---|" + "--:|" * (len(columns) + 1)]
    for (phase, area), counts in sorted(table.items()):
        cells = " | ".join(str(counts[c]) for c in columns)
        lines.append(f"| {phase} | {area} | {cells} | {sum(counts.values())} |")
    totals = " | ".join(str(statuses[c]) for c in columns)
    lines.append(f"| | **Total** | {totals} | {len(output)} |")
    OUT_MD.write_text("\n".join(lines) + "\n", encoding="utf-8", newline="\n")
    print("\n".join(lines[lines.index("## Reference heads"):]))


if __name__ == "__main__":
    main()
