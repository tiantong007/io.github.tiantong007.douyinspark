#!/usr/bin/env python3
"""从 Android 工具清单同步双模式原型内嵌的 Full 工具数据。"""
import argparse
import json
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
PROTOTYPE = ROOT / "docs/ui/index.html"
CATALOG = ROOT / "android/app/src/main/assets/tools_catalog.json"
TOOLS = re.compile(r"^const TOOLS = \[.*\];$", re.MULTILINE)


def build_tools_json():
    catalog = json.loads(CATALOG.read_text(encoding="utf-8"))
    groups = []
    for group in catalog["groups"]:
        tools = [[tool["name"], tool.get("desc", "")] for tool in group["tools"]]
        groups.append({"n": group["label"], "t": tools})
    return json.dumps(groups, ensure_ascii=False).replace("</", r"<\/")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="只检查工具清单是否同步")
    args = parser.parse_args()
    html = PROTOTYPE.read_text(encoding="utf-8")
    data = f"const TOOLS = {build_tools_json()};"
    updated, matches = TOOLS.subn(lambda match: data, html)
    if matches != 1:
        raise SystemExit("双模式原型必须有且仅有一处 TOOLS 数据")
    if updated == html:
        return
    if args.check:
        raise SystemExit("Full 工具清单已过期，请运行 python tools/make-self-ui.py")
    PROTOTYPE.write_bytes(updated.encode("utf-8"))
    print("已同步双模式原型的 Full 工具清单")


if __name__ == "__main__":
    main()
