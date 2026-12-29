#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""更新 README 版本表，同步 App 手册、网页手册与赞赏码。

用法:
  python tools/sync_manual.py          # 更新首页与手册
  python tools/sync_manual.py --check  # 只校验是否一致（verify.py precommit 调用）
"""
import base64
import io
import os
import re
import sys

from homepage import MIRRORS, PREVIEW, SOURCE, selection

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
README = os.path.join(ROOT, "README.md")
MANUAL = os.path.join(ROOT, "android", "core-spark", "src", "main", "assets", "docs", "manual.md")
PROTOTYPE = os.path.join(ROOT, "docs", "ui", "index.html")
SUPPORT_IMAGE = os.path.join(ROOT, "android", "core-spark", "src", "main", "res", "drawable-nodpi", "support_code.png")
SUPPORT_RE = re.compile(r'^const SUPPORT_CODE = "data:image/png;base64,[A-Za-z0-9+/=]*";$', re.M)
SCRIPT_OPEN = '<script type="text/markdown" id="manualMd">'
SCRIPT_RE = re.compile(r'(<script type="text/markdown" id="manualMd">).*?(</script>)', re.S)
P_BLOCK_RE = re.compile(r"<p[^>]*>.*?</p>\s*", re.S)
REPO_ONLY_RE = re.compile(r"<!-- repo-only -->.*?<!-- /repo-only -->", re.S)
HOME_RE = re.compile(r"<!-- homepage:start -->.*?<!-- homepage:end -->", re.S)
VERSION_RE = re.compile(r"<!-- version-anchor: [^\n]+ -->\n[^\n]+（versionCode \d+）[^\n]*")


def update_homepage(text):
    block = f"<!-- homepage:start -->\n{selection()}\n<!-- homepage:end -->"
    # 不在标记缺失或不成对的情况下覆盖正文。
    if text.count("<!-- homepage:start -->") != 1 or text.count("<!-- homepage:end -->") != 1:
        raise ValueError("README 应包含一组首页版本表标记")
    updated, count = HOME_RE.subn(lambda _: block, text)
    if count != 1:
        raise ValueError("README 首页版本表标记顺序错误")
    return updated


def manual_table():
    # 离线手册不依赖网络图片。保留历史发行入口，列出实际安装包名。
    lines = [
        f"[下载安装包]({SOURCE}/releases) · [打开网页预览]({PREVIEW}) · [反馈问题]({SOURCE}/issues)",
        "",
        "| 选哪个版本 | 安装包 | 功能 |",
        "|---|---|---|",
    ]
    for info in MIRRORS.values():
        project = f"[{info['name']} · {info['edition']}](https://github.com/{info['repo']})"
        lines.append(f"| {project} | `{info['apk']}` | {info['feature']}，{info['detail']} |")
    return "\n".join(lines)


def clean(text):
    text = text.replace("\r\n", "\n").replace("\r", "\n")
    # 主仓在开发说明中列出版本。离线手册不含该章，将版本信息放回开头。
    versions = VERSION_RE.findall(text)
    if len(versions) != 1:
        raise ValueError("README 应保留唯一版本锚点和可见版本行")
    text = REPO_ONLY_RE.sub("", text)
    text = P_BLOCK_RE.sub("", text)
    text, count = HOME_RE.subn(lambda _: versions[0] + "\n\n" + manual_table(), text)
    if count != 1:
        raise ValueError("README 应包含一张版本对比表")
    text = re.sub(r"[ \t]+\n", "\n", text)
    text = re.sub(r"\n{3,}", "\n\n", text)
    return text.strip() + "\n"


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
    with io.open(README, encoding="utf-8") as source:
        readme = update_homepage(source.read())
    manual = clean(readme)
    targets = [(README, readme), (MANUAL, manual)]
    with io.open(PROTOTYPE, encoding="utf-8") as source:
        targets.append((PROTOTYPE, expected_html(source.read(), manual)))

    stale = []
    for path, want in targets:
        rel = os.path.relpath(path, ROOT)
        if os.path.exists(path):
            with io.open(path, encoding="utf-8") as current:
                if current.read() == want:
                    continue
        if check:
            stale.append(rel)
            continue
        os.makedirs(os.path.dirname(path), exist_ok=True)
        io.open(path, "w", encoding="utf-8", newline="").write(want)
        print("synced", rel)

    if check:
        if stale:
            for rel in stale:
                print("FAIL: 首页、手册或赞赏码未同步: " + rel + "（跑 python tools/sync_manual.py）")
            return 1
        print("首页、手册和网页赞赏码一致：" + " + ".join(os.path.basename(path) for path, _ in targets))
    return 0


if __name__ == "__main__":
    sys.exit(main())
