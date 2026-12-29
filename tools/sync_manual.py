#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""将 README.md 同步到 App 使用文档和双模式原型的 manualMd，并将 App 赞赏码内嵌到同一网页。

用法:
  python tools/sync_manual.py          # 写入两处
  python tools/sync_manual.py --check  # 只校验是否一致（verify.py precommit 调用）
"""
import base64
import io
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
README = os.path.join(ROOT, "README.md")
MANUAL = os.path.join(ROOT, "android", "core-spark", "src", "main", "assets", "docs", "manual.md")
PROTOTYPE = os.path.join(ROOT, "docs", "ui", "index.html")
SUPPORT_IMAGE = os.path.join(ROOT, "android", "core-spark", "src", "main", "res", "drawable-nodpi", "support_code.png")
SUPPORT_RE = re.compile(r'^const SUPPORT_CODE = "data:image/png;base64,[A-Za-z0-9+/=]*";$', re.M)
SCRIPT_OPEN = '<script type="text/markdown" id="manualMd">'
RELEASES = "https://github.com/tiantong007/io.github.tiantong007.douyinspark/releases"
SCRIPT_RE = re.compile(r'(<script type="text/markdown" id="manualMd">).*?(</script>)', re.S)
P_BLOCK_RE = re.compile(r"<p[^>]*>.*?</p>\s*", re.S)
IMG_MD_RE = re.compile(r"!\[[^\]]*\]\([^)]*\)\s*")
BADGE_LINK_RE = re.compile(r"\[!\[([^\]]+)\]\(https://img\.shields\.io/[^)]+\)\]\(([^)]+)\)")


def clean(text):
    text = text.replace("\r\n", "\n").replace("\r", "\n")
    text = P_BLOCK_RE.sub("", text)
    # 仓库可点击徽章在离线手册中保留可读文字和链接。
    text = re.sub(r'^(?:<div align="center">|</div>)$', "", text, flags=re.M)
    text = text.replace(") [![", ") · [![")
    text = BADGE_LINK_RE.sub(r"[\1](\2)", text)
    text = text.replace("|:---:|:---:|---|", "|---|---|---|")
    text = IMG_MD_RE.sub("", text)
    # 离线手册随安装包长期保留，保留历史版本入口，表格只展示包名。
    text = text.replace(f"({RELEASES}/latest)", f"({RELEASES})")
    for apk in ("douyinspark.apk", "douyinpro.apk"):
        text = text.replace(f"[`{apk}`]({RELEASES}/latest/download/{apk})", f"`{apk}`")
    text = re.sub(r"[ \t]+\n", "\n", text)
    text = re.sub(r"\n{3,}", "\n\n", text)
    return text.strip() + "\n"


def expected_manual():
    return clean(io.open(README, encoding="utf-8").read())


def expected_html(html, manual):
    if SCRIPT_OPEN not in html:
        raise SystemExit("[ERROR] 原型里找不到 manualMd 脚本块")
    with open(SUPPORT_IMAGE, "rb") as image:
        encoded = base64.b64encode(image.read()).decode("ascii")
    html, count = SUPPORT_RE.subn(f'const SUPPORT_CODE = "data:image/png;base64,{encoded}";', html)
    if count != 1:
        raise SystemExit("[ERROR] 网页应有且只有一份 SUPPORT_CODE")
    return SCRIPT_RE.sub(lambda m: m.group(1) + "\n" + manual + m.group(2), html, count=1)


def main():
    check = "--check" in sys.argv[1:]
    manual = expected_manual()
    targets = [(MANUAL, manual)]
    with io.open(PROTOTYPE, encoding="utf-8", newline="") as source:
        targets.append((PROTOTYPE, expected_html(source.read(), manual)))

    stale = []
    for path, want in targets:
        rel = os.path.relpath(path, ROOT)
        if check:
            cur = io.open(path, encoding="utf-8", newline="").read() if os.path.exists(path) else None
            if cur != want:
                stale.append(rel)
            continue
        os.makedirs(os.path.dirname(path), exist_ok=True)
        io.open(path, "w", encoding="utf-8", newline="").write(want)
        print("synced", rel)

    if check:
        if stale:
            for rel in stale:
                print("FAIL: 手册或赞赏码未同步: " + rel + "（跑 python tools/sync_manual.py）")
            return 1
        print("手册和网页赞赏码一致：" + " + ".join(os.path.basename(path) for path, _ in targets))
    return 0


if __name__ == "__main__":
    sys.exit(main())
