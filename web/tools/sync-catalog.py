#!/usr/bin/env python3
"""Copies the exercise catalogue of the Android app (ExerciseCatalog.kt) into src/domain/catalog.ts.

Run from web/ after changing the Kotlin list: python3 tools/sync-catalog.py (--check: fail if out of date, for CI)."""
import pathlib
import re
import sys

WEB = pathlib.Path(__file__).resolve().parent.parent
KOTLIN = WEB.parent / "app/src/main/java/com/example/gymtracker/ExerciseCatalog.kt"
TARGET = WEB / "src/domain/catalog.ts"
START = "export const EXERCISE_CATALOG: CatalogExercise[] = [\n"


def main() -> int:
    rows = re.findall(r'ex\(trKey\("([^"]+)"\), "([^"]+)"(, isBodyweight = true)?\)', KOTLIN.read_text(encoding="utf-8"))
    if not rows:
        print("No catalogue entry found in", KOTLIN, file=sys.stderr)
        return 1
    body = "".join(f'  ex("{name}", "{category}"{", true" if bw else ""}),\n' for name, category, bw in rows)
    text = TARGET.read_text(encoding="utf-8")
    head, rest = text.split(START, 1)
    updated = head + START + body + rest[rest.index("];\n"):]
    if "--check" in sys.argv:
        if updated != text:
            print("src/domain/catalog.ts is out of date: run python3 tools/sync-catalog.py", file=sys.stderr)
            return 1
        return 0
    TARGET.write_text(updated, encoding="utf-8")
    print(f"{len(rows)} exercises copied")
    return 0


if __name__ == "__main__":
    sys.exit(main())
