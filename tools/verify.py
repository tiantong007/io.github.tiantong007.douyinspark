#!/usr/bin/env python3
"""发布链路单一校验器：一个实现，五个阶段共用。

决策记录：
- 版本规则原本有四份（prebuild-check.ps1、check_consistency.py 的
  check_versions、tag-check.yml、publish.py 的 cmd_check），宽严不一，
  「本地 PASS、CI FAIL」是必然结果。现在只留这一份，其它入口 subprocess 调用。
- 「版本号自洽」和「版本号涨了」是两件事：前者防号码写错，后者防同号覆盖发布。
  前者每个阶段都硬拦，后者只在 release 阶段硬拦，日常编译只警告。
- APK 与源码的对应关系靠 build.json 记录，不靠 mtime——mtime 会被复制、检出、
  解压改掉，commit + sha256 不会。
"""

import argparse
import hashlib
import json
import os
import re
import subprocess
import sys
from pathlib import Path

if sys.stdout.encoding and sys.stdout.encoding.lower() not in ("utf-8", "utf8"):
    sys.stdout.reconfigure(encoding="utf-8")

ROOT = Path(__file__).resolve().parent.parent
GRADLE = ROOT / "android" / "app" / "build.gradle.kts"
RELEASE_DIR = ROOT / "release"
APKS = ("douyinspark.apk", "douyinpro.apk")
TAG_RE = re.compile(r"^(\d+)-v\d+\.\d+\.\d+$")

errors = []
warns = []


def err(msg):
    errors.append(msg)


def warn(msg):
    warns.append(msg)


def run(args, check=False):
    # 子进程的 stdout 在 Windows 上默认是 cp936；不显式要求 utf-8 就会在读取线程里
    # UnicodeDecodeError 崩掉，且崩在另一个线程里、看起来像"校验莫名其妙失败"。
    env = dict(os.environ, PYTHONIOENCODING="utf-8")
    p = subprocess.run([str(a) for a in args], cwd=str(ROOT), capture_output=True,
                       text=True, encoding="utf-8", errors="replace", env=env)
    if check and p.returncode != 0:
        raise SystemExit((p.stdout or "") + (p.stderr or ""))
    return p


def read_version():
    text = GRADLE.read_text(encoding="utf-8")
    code = re.search(r"sparkCode\s*=\s*(\d+)", text) or re.search(r"versionCode\s*=\s*(\d+)", text)
    name = re.search(r'sparkName\s*=\s*"([^"]+)"', text) or re.search(r'versionName\s*=\s*"([^"]+)"', text)
    if not code or not name:
        raise SystemExit("build.gradle.kts 读不到 sparkCode / sparkName（或 versionCode / versionName）")
    return int(code.group(1)), name.group(1)


def sha256(path):
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def check_formula(code, name):
    m = re.fullmatch(r"v(\d+)\.(\d+)\.(\d+)", name)
    if not m:
        err(f"versionName 必须是 vMAJOR.MINOR.PATCH，当前 {name}")
        return
    major, minor, patch = (int(x) for x in m.groups())
    if minor > 999 or patch > 999:
        err(f"MINOR/PATCH 必须 0..999，当前 {name}")
        return
    want = major * 100000 + minor * 1000 + patch
    if code != want:
        err(f"versionCode {code} 与 {name} 不符，应为 {want}")


def check_anchors(code, name):
    need = {
        "README.md": [f"version-anchor: {name} ({code})", f"（versionCode {code}）"],
        "android/core-spark/src/main/assets/docs/manual.md": [f"version-anchor: {name} ({code})", f"（versionCode {code}）"],
        "docs/ui/index.html": [f"{name}（{code}）"],
        "docs/ui/index-b.html": [f"{name}（{code}）"],
    }
    for rel, needles in need.items():
        p = ROOT / rel
        if not p.is_file():
            err(f"缺少 {rel}")
            continue
        body = p.read_text(encoding="utf-8", errors="ignore")
        for n in needles:
            if n not in body:
                err(f"{rel} 缺少锚点 {n}")


def tag_codes():
    out = run(["git", "tag", "-l"]).stdout
    return sorted((int(m.group(1)), t) for t in out.split() if (m := TAG_RE.match(t)))


def check_bump(code, stage):
    codes = tag_codes()
    if not codes:
        return
    prev, tag = codes[-1]
    if code < prev:
        err(f"versionCode {code} 小于已发布的 {prev}（{tag}），版本号不能倒退")
        return
    if code > prev:
        return

    if stage == "prebuild":
        dirty = run(["git", "status", "--porcelain", "--", "android/"]).stdout.strip()
        if dirty:
            warn(f"versionCode {code} 已发过（{tag}），android/ 还有未提交改动；继续编译会产出同号的新包，发版前记得涨版本")
        return

    changed = run(["git", "diff", "--name-only", f"{tag}..HEAD", "--", "android/"]).stdout.strip()
    if changed:
        err(f"versionCode {code} 已发布（{tag}），其后 android/ 又有改动；先涨版本号再发")


def check_build_meta(stage):
    if stage != "release":
        return
    head = run(["git", "rev-parse", "HEAD"]).stdout.strip()
    for name in APKS:
        apk = RELEASE_DIR / name
        meta = apk.with_suffix(".apk.build.json")
        if not apk.is_file():
            err(f"缺少 {apk.relative_to(ROOT)}，先跑 build.ps1")
            continue
        if not meta.is_file():
            err(f"{name} 没有构建记录，重新跑 build.ps1（会写 .build.json）")
            continue
        data = json.loads(meta.read_text(encoding="utf-8-sig"))
        if data.get("commit") != head:
            err(f"{name} 构建自 {data.get('commit', '?')[:7]}，不是当前 HEAD {head[:7]}")
        if data.get("sha256") != sha256(apk):
            err(f"{name} 的 sha256 与构建记录不符（构建后被替换过）")


def check_consistency():
    p = run([sys.executable, str(ROOT / "tools" / "check_consistency.py")])
    if p.returncode != 0:
        for ln in (p.stdout or "").splitlines():
            if ln.startswith("ERROR"):
                err(ln[6:].strip())


def check_hostapi():
    p = run([sys.executable, str(ROOT / "tools" / "check_hostapi.py")])
    if p.returncode != 0:
        for ln in (p.stdout or "").splitlines():
            if ln.startswith("FAIL"):
                err(ln[6:].strip())


def check_wakelog():
    p = run([sys.executable, str(ROOT / "tools" / "check_wakelog.py"), "--self-test"])
    if p.returncode != 0:
        for ln in (p.stdout or "").splitlines():
            if ln.startswith("FAIL"):
                err(ln[4:].strip())


def check_mirror():
    p = run([sys.executable, str(ROOT / "tools" / "sync-mirror.py"), "--dry-run"])
    if p.returncode != 0:
        err("sync-mirror.py --dry-run 失败：" + (p.stderr or p.stdout or "").strip())


def check_manual():
    p = run([sys.executable, str(ROOT / "tools" / "sync_manual.py"), "--check"])
    if p.returncode != 0:
        for ln in (p.stdout or "").splitlines():
            if ln.startswith("FAIL"):
                err(ln[6:].strip())


STAGE_CHECKS = {
    "prebuild": ("formula", "anchors", "bump"),
    "precommit": ("formula", "anchors", "consistency", "hostapi", "mirror", "wakelog", "manual"),
    "prepush": ("formula", "anchors", "bump"),
    "ci": ("formula", "anchors", "consistency", "hostapi", "mirror", "wakelog", "manual"),
    "release": ("formula", "anchors", "bump", "build"),
}


def check_ps1_encoding():
    # Windows PowerShell 5.1 把无 BOM 的 .ps1 按 ANSI(GBK) 读。中文注释一旦被
    # 无 BOM 编辑器/AI 工具写回，整个脚本就解析失败，且报错位置与真实原因无关。
    for rel in ("build.ps1", "tools/prebuild-check.ps1"):
        p = ROOT / rel
        if not p.is_file():
            continue
        b = p.read_bytes()
        if b.startswith(b"\xef\xbb\xbf"):
            continue
        try:
            b.decode("ascii")
        except UnicodeDecodeError:
            errors.append(f"{rel} 无 BOM 且含非 ASCII 字符：PS 5.1 会按 GBK 解析并语法报错，改回 UTF-8 with BOM")


def main():
    ap = argparse.ArgumentParser(description="发布链路校验")
    ap.add_argument("--stage", choices=sorted(STAGE_CHECKS), default="precommit")
    ap.add_argument("--quiet", action="store_true", help="只输出错误")
    args = ap.parse_args()

    code, name = read_version()
    checks = STAGE_CHECKS[args.stage]
    if "formula" in checks:
        check_formula(code, name)
    if "anchors" in checks:
        check_anchors(code, name)
    if "bump" in checks:
        check_bump(code, args.stage)
    if "consistency" in checks:
        check_consistency()
    if "hostapi" in checks:
        check_hostapi()
    if "mirror" in checks:
        check_mirror()
    if "wakelog" in checks:
        check_wakelog()
    if "manual" in checks:
        check_manual()
    if "build" in checks:
        check_build_meta(args.stage)
    check_ps1_encoding()

    for w in warns:
        if not args.quiet:
            print(f"WARN  {w}")
    for e in errors:
        print(f"ERROR {e}")
    if errors:
        print(f"\n{args.stage} 失败：{len(errors)} 个错误")
        return 1
    if not args.quiet:
        print(f"{args.stage} 通过：{name} ({code})，{len(warns)} 个警告")
    return 0


if __name__ == "__main__":
    sys.exit(main())
