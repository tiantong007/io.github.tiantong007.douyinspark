#!/usr/bin/env python3
"""宿主接口纪律门禁：禁止混淆标识符字面量，警告候选轮询。"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SKIP_DIRS = {"build", ".git", ".gradle", ".tmp", "release", "node_modules", ".idea", "out"}
SUFFIXES = {".kt", ".java", ".kts"}

OBFUSCATED = re.compile(r'"[XY]\.[0-9A-Za-z]{2,6}"')
EXEMPT = "obfuscated-ok:"
ELVIS = re.compile(r"\?:")
ELVIS_LIMIT = 3


def scan():
    fails, warns = [], []
    for path in ROOT.rglob("*"):
        if path.suffix not in SUFFIXES or not path.is_file():
            continue
        if SKIP_DIRS & set(path.relative_to(ROOT).parts):
            continue
        try:
            lines = path.read_text(encoding="utf-8", errors="replace").splitlines()
        except OSError as exc:
            warns.append(f"{path}:0  <读取失败 {exc}>")
            continue
        rel = path.relative_to(ROOT).as_posix()
        for no, line in enumerate(lines, 1):
            if OBFUSCATED.search(line) and EXEMPT not in line:
                fails.append(f"{rel}:{no}  {line.strip()}")
            elif len(ELVIS.findall(line)) >= ELVIS_LIMIT:
                warns.append(f"{rel}:{no}  {line.strip()}")
    return fails, warns


def main():
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    strict = "--strict" in sys.argv
    fails, warns = scan()
    for item in fails:
        print(f"FAIL  {item}")
    for item in warns:
        print(f"{'FAIL' if strict else 'WARN'}  {item}")
    print(f"\n违规 {len(fails)}  警告 {len(warns)}")
    return 1 if fails or (strict and warns) else 0


if __name__ == "__main__":
    sys.exit(main())
