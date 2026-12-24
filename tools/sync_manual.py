#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""把 README.md 同步成「使用文档」：App 内 assets/docs/manual.md + 两个原型 HTML 的 manualMd。

用法:
  python tools/sync_manual.py          # 写入三处
  python tools/sync_manual.py --check  # 只校验是否一致（verify.py precommit 调用）
"""
import io
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
README = os.path.join(ROOT, "README.md")
MANUAL = os.path.join(ROOT, "android", "core-spark", "src", "main", "assets", "docs", "manual.md")
HTMLS = [
    os.path.join(ROOT, "docs", "ui", "index.html"),
    os.path.join(ROOT, "docs", "ui", "index-b.html"),
]
SCRIPT_OPEN = '<script type="text/markdown" id="manualMd">'
SCRIPT_RE = re.compile(r'(<script type="text/markdown" id="manualMd">).*?(</script>)', re.S)
P_BLOCK_RE = re.compile(r"<p[^>]*>.*?</p>\s*", re.S)
IMG_MD_RE = re.compile(r"!\[[^\]]*\]\([^)]*\)\s*")


def clean(text):
    text = text.replace("\r\n", "\n").replace("\r", "\n")
    text = P_BLOCK_RE.sub("", text)
    text = IMG_MD_RE.sub("", text)
    text = re.sub(r"[ \t]+\n", "\n", text)
    text = re.sub(r"\n{3,}", "\n\n", text)
    return text.strip() + "\n"


def expected_manual():
    return clean(io.open(README, encoding="utf-8").read())


def expected_html(html, manual):
    if SCRIPT_OPEN not in html:
        raise SystemExit("[ERROR] 原型里找不到 manualMd 脚本块")
    return SCRIPT_RE.sub(lambda m: m.group(1) + "\n" + manual + m.group(2), html, count=1)


def main():
    check = "--check" in sys.argv[1:]
    manual = expected_manual()
    targets = []
    for path in HTMLS:
        raw = io.open(path, encoding="utf-8", newline="").read()
        targets.append((path, raw, expected_html(raw, manual)))
    targets.insert(0, (MANUAL, None, manual))

    stale = []
    for path, raw, want in targets:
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
                print("FAIL: 使用文档未与 README 同步: " + rel + "（跑 python tools/sync_manual.py）")
            return 1
        print("使用文档一致：manual.md + 两个原型 HTML")
    return 0


if __name__ == "__main__":
    sys.exit(main())
