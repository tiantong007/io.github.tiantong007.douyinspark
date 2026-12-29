#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""从 :core-tools 源码生成工具目录（原生「工具台」页与文档共用一份）。

扫描所有 `addDouMcpTool(name = "...", description = "...")` 调用，
按功能包分组，输出：
  - android/app/src/main/assets/tools_catalog.json   （原生工具台读取）
  - docs/工具目录.md                                  （文档）

改工具后重跑本脚本即可；tools/check_consistency.py 会校验产物是否过期。
"""
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SRC = ROOT / "android/core-tools/src/main/java"
ASSET = ROOT / "android/app/src/main/assets/tools_catalog.json"
DOC = ROOT / "docs/工具目录.md"

LABELS = {
    "im": "私信", "account": "账号", "video": "视频 / 作品", "search": "搜索",
    "comment": "评论", "interact": "互动", "publish": "发布", "database": "数据库",
    "notice": "通知", "system": "系统", "devtool": "逆向调试",
    "pet": "精灵", "spark": "续火花", "config": "配置", "data": "数据",
}

NAME_RE = re.compile(r'name\s*=\s*"([^"]+)"')
STR = re.compile(r'"((?:[^"\\]|\\.)*)"')


def group_of(path: Path) -> str:
    parts = path.parts
    if "features" in parts:
        i = parts.index("features")
        if i + 1 < len(parts):
            return parts[i + 1]
    return "system"


def main() -> int:
    files = sorted(SRC.rglob("*.kt"))
    found = {}
    for f in files:
        text = f.read_text(encoding="utf-8")
        for chunk in text.split("addDouMcpTool(")[1:]:
            nm = NAME_RE.search(chunk)
            if not nm:
                continue
            name = nm.group(1)
            desc = ""
            dstart = chunk.find("description")
            if dstart >= 0:
                tail = chunk[dstart:]
                for stop in ("schema =", "\n    )", "\n        )", "\n    ) {"):
                    pos = tail.find(stop)
                    if pos > 0:
                        tail = tail[:pos]
                desc = "".join(STR.findall(tail)).strip()
                desc = re.sub(r"\s+", " ", desc)
            key = group_of(f.relative_to(SRC))
            found.setdefault(name, (key, desc))

    groups = {}
    for name, (key, desc) in found.items():
        groups.setdefault(key, []).append({"name": name, "desc": desc})

    order = [
        "im", "account", "video", "search", "comment", "interact", "publish",
        "database", "notice", "pet", "spark", "config", "data", "system", "devtool",
    ]
    keys = [k for k in order if k in groups] + [k for k in groups if k not in order]
    catalog = {
        "count": len(found),
        "groups": [
            {"key": k, "label": LABELS.get(k, k), "tools": sorted(groups[k], key=lambda t: t["name"])}
            for k in keys
        ],
    }

    payload = json.dumps(catalog, ensure_ascii=False, indent=2) + "\n"
    lines = [
        "# Full 工具目录", "",
        f"Full 的工具台收录 **{len(keys)}** 类、**{catalog['count']}** 个工具。"
        "在「工具台」按名称、分类或用途搜索，点工具查看说明。Lite 不提供本机工具服务。", "",
        "本页和随包目录由 `tools/gen_tools_catalog.py` 从工具注册信息生成。"
        "已安装版本实际可用的工具以运行中的服务为准。详见[接口契约](接口契约.md)。", "",
        "部分操作会修改账号数据或发送内容。请先核对对象和影响，勿将本机端口开放到公网。", "",
        "## 分类索引", "",
    ]
    for g in catalog["groups"]:
        label = g["label"]
        size = len(g["tools"])
        anchor = "group-" + g["key"]
        lines.append(f"- [{label}（{size}）](#{anchor})")
    lines.append("")
    for g in catalog["groups"]:
        lines.append(f'<a id="group-{g["key"]}"></a>')
        lines.append("")
        lines.append(f"## {g['label']}（{len(g['tools'])}）")
        lines.append("")
        lines.append("| 工具 | 说明 |")
        lines.append("|---|---|")
        for t in g["tools"]:
            desc = t["desc"].replace(r'\"', '"').replace("|", r"\|").replace("<", "&lt;").replace(">", "&gt;")
            lines.append(f"| `{t['name']}` | {desc} |")
        lines.append("")
    outputs = ((ASSET, payload), (DOC, "\n".join(lines)))
    if "--check" in sys.argv:
        stale = [str(p.relative_to(ROOT)) for p, expected in outputs
                 if not p.is_file() or p.read_text(encoding="utf-8") != expected]
        if stale:
            print("工具目录需更新：" + ", ".join(stale))
            return 1
        return 0
    for path, text in outputs:
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8", newline="\n")

    for g in catalog["groups"]:
        print(f"  {g['label']}: {len(g['tools'])}")
    print(f"总计 {catalog['count']} 个工具 -> {ASSET.relative_to(ROOT)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
