#!/usr/bin/env python3
"""一键把版本号同步到 build.gradle.kts（真源）与四处锚点。

用法: python tools/bump.py 3.5.16
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
GRADLE = ROOT / "android/app/build.gradle.kts"
ANCHORS = [
    ROOT / "README.md",
    ROOT / "android/core-spark/src/main/assets/docs/manual.md",
    ROOT / "docs/ui/index.html",
    ROOT / "docs/ui/index-b.html",
]


def parse(v):
    v = v.strip()
    if v.startswith("v"):
        v = v[1:]
    m = re.fullmatch(r"(\d+)\.(\d+)\.(\d+)", v)
    if not m:
        raise SystemExit(f"版本格式应为 X.Y.Z，收到 {v}")
    return int(m.group(1)), int(m.group(2)), int(m.group(3))


def main():
    if len(sys.argv) != 2:
        raise SystemExit("用法: python tools/bump.py 3.5.16")
    major, minor, patch = parse(sys.argv[1])
    code = major * 100000 + minor * 1000 + patch
    name = f"v{major}.{minor}.{patch}"

    text = GRADLE.read_text(encoding="utf-8")
    old_name_m = re.search(r'sparkName\s*=\s*"([^"]+)"', text)
    old_code_m = re.search(r"sparkCode\s*=\s*(\d+)", text)
    if not old_name_m or not old_code_m:
        raise SystemExit("android/app/build.gradle.kts 读不到 sparkName / sparkCode")
    old_name, old_code = old_name_m.group(1), old_code_m.group(1)

    text = text.replace(f"sparkCode = {old_code}", f"sparkCode = {code}")
    text = text.replace(f'sparkName = "{old_name}"', f'sparkName = "{name}"')
    GRADLE.write_text(text, encoding="utf-8")

    updated = []
    for path in ANCHORS:
        if not path.exists():
            print(f"跳过（不存在）: {path.relative_to(ROOT)}")
            continue
        raw = path.read_bytes()
        has_bom = raw.startswith(b"\xef\xbb\xbf")
        body = raw.decode("utf-8-sig")
        new_body = body.replace(old_name, name).replace(old_code, str(code))
        if new_body == body:
            print(f"警告：{path.relative_to(ROOT)} 里没找到 {old_name} / {old_code}")
            continue
        path.write_bytes((b"\xef\xbb\xbf" if has_bom else b"") + new_body.encode("utf-8"))
        updated.append(str(path.relative_to(ROOT)))

    print(f"{old_name} ({old_code}) -> {name} ({code})")
    print("已更新: " + (", ".join(updated) if updated else "无"))
    print("下一步: python tools/verify.py --stage precommit")


if __name__ == "__main__":
    main()
