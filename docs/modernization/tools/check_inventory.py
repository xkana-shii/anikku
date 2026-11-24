#!/usr/bin/env python3
"""Checks that every location, symbol and test in FEATURE_INVENTORY.md still exists."""
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parents[3]
INVENTORY = ROOT / "docs" / "modernization" / "FEATURE_INVENTORY.md"
ALIASES = {
    "~/": "app/src/main/java/eu/kanade/tachiyomi/",
    "p/": "app/src/main/java/eu/kanade/presentation/",
    "d/": "app/src/main/java/eu/kanade/domain/",
    "a/": "app/src/main/java/",
    "dm/": "domain/src/main/java/tachiyomi/domain/",
    "dt/": "data/src/main/java/tachiyomi/data/",
    "sql/": "data/src/main/sqldelight/tachiyomi/",
    "net/": "core/common/src/main/kotlin/eu/kanade/tachiyomi/network/",
    "src/": "source-api/src/commonMain/kotlin/eu/kanade/tachiyomi/",
}
NON_TESTS = {"None", "Device"}


def expand(path):
    for alias, target in ALIASES.items():
        if path.startswith(alias):
            return ROOT / (target + path[len(alias):])
    return ROOT / path


def main():
    test_names = {
        p.stem
        for module in ROOT.iterdir() if module.is_dir()
        for p in (module / "src" / "test").rglob("*.kt")
    }
    errors = []
    rows = 0
    for line in INVENTORY.read_text(encoding="utf-8").splitlines():
        cells = [c.strip() for c in line.strip().strip("|").split("|")]
        if len(cells) != 6 or not re.fullmatch(r"[A-Z]{1,2}\d{2}", cells[0]):
            continue
        rows += 1
        row_id, location, symbol, tests = cells[0], cells[3].strip("`"), cells[4].strip("`"), cells[5]
        path = expand(location).resolve()
        if not path.is_file():
            errors.append(f"{row_id}: missing file {location}")
        elif symbol not in path.read_text(encoding="utf-8"):
            errors.append(f"{row_id}: symbol not found in {location}: {symbol}")
        for test in (t.strip() for t in tests.split(",")):
            if test not in NON_TESTS and test not in test_names:
                errors.append(f"{row_id}: missing test {test}")
    for error in errors:
        print(error)
    print(f"{rows} capabilities checked, {len(errors)} problems")
    return 1 if errors or rows == 0 else 0


if __name__ == "__main__":
    sys.exit(main())
