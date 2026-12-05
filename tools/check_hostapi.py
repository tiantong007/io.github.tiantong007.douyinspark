#!/usr/bin/env python3
"""宿主接口纪律门禁：禁止混淆标识符（字符串字面量或无引号类引用）。"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SKIP_DIRS = {"build", ".git", ".gradle", ".tmp", "release", "node_modules", ".idea", "out"}
SUFFIXES = {".kt", ".java", ".kts"}

OBFUSCATED = re.compile(r'(?<![A-Za-z0-9_])[XY]\.[0-9A-Za-z_]{2,40}')
EXEMPT = "obfuscated-ok:"


def scan():
    fails = []
    for path in ROOT.rglob("*"):
        if path.suffix not in SUFFIXES or not path.is_file():
            continue
        if SKIP_DIRS & set(path.relative_to(ROOT).parts):
            continue
        try:
            lines = path.read_text(encoding="utf-8", errors="replace").splitlines()
        except OSError:
            continue
        rel = path.relative_to(ROOT).as_posix()
        for no, line in enumerate(lines, 1):
            if EXEMPT in line:
                continue
            m = OBFUSCATED.search(line)
            if m:
                fails.append(f"{rel}:{no}  [{m.group(0)}]  {line.strip()}")
    return fails


def main():
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    fails = scan()
    for item in fails:
        print(f"FAIL  {item}")
    print(f"\n违规 {len(fails)}")
    return 1 if fails else 0


if __name__ == "__main__":
    sys.exit(main())
