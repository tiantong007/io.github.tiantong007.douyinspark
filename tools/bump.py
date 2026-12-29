#!/usr/bin/env python3
"""一键把版本号同步到 build.gradle.kts（真源）与三处锚点。

按项目规则计算本批最高级别。示例 python tools/bump.py fix optimize --dry-run
去掉 --dry-run 同步版本。保留 patch、minor、major 及完整版本号用法。
"""
import argparse
import re
from pathlib import Path

LEVELS = {"none": 0, "fix": 1, "optimize": 1, "patch": 1,
          "feature": 2, "minor": 2, "breaking": 3, "major": 3}

ROOT = Path(__file__).resolve().parent.parent
GRADLE = ROOT / "android/app/build.gradle.kts"
ANCHORS = [
    ROOT / "README.md",
    ROOT / "android/core-spark/src/main/assets/docs/manual.md",
    ROOT / "docs/ui/index.html",
]


def parse(v):
    v = v.strip()
    if v.startswith("v"):
        v = v[1:]
    m = re.fullmatch(r"(\d+)\.(\d+)\.(\d+)", v)
    if not m:
        raise SystemExit(f"版本格式应为 X.Y.Z，收到 {v}")
    major, minor, patch = map(int, m.groups())
    if minor > 99 or patch > 999:
        raise SystemExit("MINOR 必须在 0..99，PATCH 必须在 0..999")
    return major, minor, patch


def next_version(current, change, *others):
    changes = (change, *others)
    if not others and change not in LEVELS:
        return parse(change)
    if any(item not in LEVELS for item in changes):
        raise SystemExit("多个改动请全部使用类别名，完整版本号只能单独指定")
    level = max(LEVELS[item] for item in changes)
    major, minor, patch = parse(current)
    if level == 0:
        return major, minor, patch
    if level == 3:
        return major + 1, 0, 0
    if level == 2 or patch + 1 >= 900:
        if minor >= 99:
            raise SystemExit("MINOR 已到 99，下一版本会与下一个主版本号冲突")
        return major, minor + 1, 0
    return major, minor, patch + 1


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("changes", nargs="+", help="、".join(LEVELS) + " 或单独提供 X.Y.Z")
    parser.add_argument("--dry-run", action="store_true", help="只预览，不写入")
    args = parser.parse_args()

    text = GRADLE.read_bytes().decode("utf-8")
    old_name_m = re.search(r'sparkName\s*=\s*"([^"]+)"', text)
    old_code_m = re.search(r"sparkCode\s*=\s*(\d+)", text)
    if not old_name_m or not old_code_m:
        raise SystemExit("android/app/build.gradle.kts 读不到 sparkName / sparkCode")
    old_name, old_code = old_name_m.group(1), old_code_m.group(1)
    major, minor, patch = next_version(old_name, *args.changes)
    code = major * 100000 + minor * 1000 + patch
    name = f"v{major}.{minor}.{patch}"

    if args.dry_run or (name == old_name and str(code) == old_code):
        print(f"{old_name} ({old_code}) -> {name} ({code})，未写入")
        return

    text = text.replace(f"sparkCode = {old_code}", f"sparkCode = {code}")
    text = text.replace(f'sparkName = "{old_name}"', f'sparkName = "{name}"')
    GRADLE.write_bytes(text.encode("utf-8"))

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
