#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""一致性检查：命名规范 / 版本锚点 / 工具目录 / 原型同步。

用法： python tools/check_consistency.py
返回码 0 = 全部通过；1 = 有错误。
改完代码提交前跑一遍（已由 tools/git-hooks/pre-commit → tools/verify.py 自动调用）。
"""
import json
import os
import re
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
if sys.stdout.encoding and sys.stdout.encoding.lower() not in ("utf-8", "utf8"):
    sys.stdout.reconfigure(encoding="utf-8")
errors = []
warns = []


def err(msg):
    errors.append(msg)


def warn(msg):
    warns.append(msg)


# ── 1. package 与目录一致 ───────────────────────────────────────────
def check_packages():
    for src_root in (ROOT / "android/core-spark/src/main/java",
                     ROOT / "android/core-tools/src/main/java",
                     ROOT / "android/app/src/main/java",
                     ROOT / "android/app/src/full/java",
                     ROOT / "android/app/src/lite/java"):
        if not src_root.exists():
            continue
        for f in src_root.rglob("*.kt"):
            rel = f.relative_to(src_root)
            expect = ".".join(rel.parent.parts)
            text = f.read_text(encoding="utf-8")
            m = re.search(r"^package\s+([\w.]+)", text, re.M)
            if not m:
                err(f"缺少 package：{f.relative_to(ROOT)}")
                continue
            pkg = m.group(1)
            # 顶层文件包名必须等于目录；嵌套类文件允许包名是目录前缀
            if pkg != expect:
                err(f"包名与路径不一致：{f.relative_to(ROOT)}  package={pkg}")


# ── 2. 类名 / 文件名一致 ───────────────────────────────────────────
def check_class_names():
    for src_root in (ROOT / "android/core-spark/src/main/java",
                     ROOT / "android/core-tools/src/main/java",
                     ROOT / "android/app/src/main/java"):
        if not src_root.exists():
            continue
        for f in src_root.rglob("*.kt"):
            stem = f.stem
            text = f.read_text(encoding="utf-8")
            if re.search(rf"\b(class|object|interface|enum class)\s+{re.escape(stem)}\b", text):
                continue
            decls = re.findall(r"^(?:internal |private |public )?(?:data |sealed |abstract |open )*(?:class|object|interface)\s+\w+", text, re.M)
            if len(decls) == 1:
                warn(f"文件名与主类型不同名：{f.relative_to(ROOT)}")


# ── 3. 旧命名空间残留（重命名后源码里不该再出现旧包路径） ──────────
# 只针对包名/命名空间标识，不含品牌词：fork 换包名后旧路径必须清干净，
# 否则打出来的包会自称是别人的模块。署名文件按许可要求保留，故放行。
LEGACY = ("com.worldmargin.autospark", "io.github.yfishyon")
ALLOW = {"NOTICE", "README.md", "LICENSE"}


def check_legacy_ns():
    for base in ("android", "tools"):
        for f in (ROOT / base).rglob("*"):
            if not f.is_file() or f.suffix not in {".kt", ".kts", ".java", ".xml", ".py"}:
                continue
            if f.name in ALLOW or f.resolve() == Path(__file__).resolve():
                continue
            text = f.read_text(encoding="utf-8", errors="ignore")
            for bad in LEGACY:
                if bad in text.lower():
                    err(f"源码出现旧包路径 {bad}：{f.relative_to(ROOT)}")


def lint_comments():
    # 子进程 stdout 在 Windows 上默认 cp936，不显式指定就会在读取时 UnicodeDecodeError。
    r = subprocess.run([sys.executable, "tools/lint_comments.py", "--quiet"],
                       capture_output=True, text=True, encoding="utf-8", errors="replace",
                       env=dict(os.environ, PYTHONIOENCODING="utf-8"))
    if r.returncode != 0:
        err("注释 lint 未通过：" + (r.stdout or "").strip())


# ── 3b. 跨模块同名类型（提示，不阻断） ──────────────────────────
def check_duplicate_types():
    seen = {}
    roots = [ROOT / "android/core-spark/src/main/java",
             ROOT / "android/core-tools/src/main/java",
             ROOT / "android/app/src/main/java"]
    for src_root in roots:
        if not src_root.exists():
            continue
        for f in src_root.rglob("*.kt"):
            text = f.read_text(encoding="utf-8", errors="ignore")
            pkg = re.search(r"^package\s+([\w.]+)", text, re.M)
            for m in re.finditer(r"^(?:internal |private |public )?(?:data |sealed |abstract |open )*(?:class|object|interface)\s+(\w+)", text, re.M):
                name = m.group(1)
                pkgname = pkg.group(1) if pkg else "?"
                seen.setdefault(name, []).append(pkgname)
    allow = {"R", "BuildConfig"}
    for name, pkgs in seen.items():
        if name in allow:
            continue
        uniq = sorted(set(pkgs))
        if len(uniq) > 1:
            warn(f"跨模块同名类型 {name}：{', '.join(uniq)}")


# ── 4. 版本锚点同步 ────────────────────────────────────────────────
def check_versions():
    gradle = (ROOT / "android/app/build.gradle.kts").read_text(encoding="utf-8")
    vc = re.search(r"sparkCode\s*=\s*(\d+)", gradle) or re.search(r"versionCode\s*=\s*(\d+)", gradle)
    vn = re.search(r'sparkName\s*=\s*"([^"]+)"', gradle) or re.search(r'versionName\s*=\s*"([^"]+)"', gradle)
    if not vc or not vn:
        err("build.gradle.kts 读不到 sparkCode/sparkName")
        return
    vc, vn = vc.group(1), vn.group(1)
    targets = {
        "README.md": [vn if vn.startswith("v") else "v" + vn, vc],
        "docs/ui/index.html": [vc],
    }
    for rel, needles in targets.items():
        p = ROOT / rel
        if not p.exists():
            continue
        text = p.read_text(encoding="utf-8", errors="ignore")
        for n in needles:
            if n not in text:
                err(f"{rel} 缺少版本锚点 {n}（当前 v{vn}/{vc}）")


# ── 5. 应用名 / 包名一致 ──────────────────────────────────────────
def check_identity():
    gradle = (ROOT / "android/app/build.gradle.kts").read_text(encoding="utf-8")
    appid = re.search(r'applicationId\s*=\s*"([^"]+)"', gradle)
    if not appid:
        err("build.gradle.kts 读不到 applicationId")
    else:
        manifest = (ROOT / "android/app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
        if "${applicationId}" not in manifest and appid.group(1) not in manifest:
            err("Manifest 未使用 applicationId 占位/值")


# ── 6. 工具目录是否过期 ───────────────────────────────────────────
def check_tools_catalog():
    result = subprocess.run([sys.executable, str(ROOT / "tools/gen_tools_catalog.py"), "--check"],
                            cwd=str(ROOT), capture_output=True, encoding="utf-8")
    if result.returncode:
        err((result.stderr or result.stdout).strip() + "（跑 python tools/gen_tools_catalog.py）")


def check_tool_count_text():
    asset = ROOT / "android/app/src/main/assets/tools_catalog.json"
    if not asset.exists():
        return
    count = json.loads(asset.read_text(encoding="utf-8"))["count"]
    readme = ROOT / "README.md"
    if readme.exists():
        for m in re.findall(r"(\d+)\s*个(?:抖音)?工具", readme.read_text(encoding="utf-8")):
            if int(m) != count:
                err(f"README.md 工具数 {m} 与 tools_catalog.json count={count} 不一致")


def check_prototype():
    path = ROOT / "docs/ui/index.html"
    if not path.is_file():
        err("缺少 docs/ui/index.html")
        return
    html = path.read_text(encoding="utf-8")
    for mode in ("lite", "full"):
        if f"setFlavor('{mode}')" not in html:
            err(f"双模式原型缺少 {mode} 切换入口")
    pages = re.search(r"const PAGES\s*=\s*\{(.*?)\n\};", html, re.S)
    if not pages:
        err("双模式原型缺少页面表 PAGES")
        return
    routes = dict(re.findall(r"^\s*(\w+):\s*\{([^}]+)\}", pages.group(1), re.M))
    full_only = {"pet", "media", "relation", "tools", "debug"}
    for page in sorted(full_only | {"home", "templates", "settings", "docs"}):
        if page not in routes:
            err(f"双模式原型缺少页面 {page}")
        elif bool(re.search(r"\bfull:\s*true\b", routes[page])) != (page in full_only):
            err(f"双模式原型页面 {page} 的版本范围有误")
    result = subprocess.run([sys.executable, str(ROOT / "tools/make-self-ui.py"), "--check"],
                            capture_output=True, text=True, encoding="utf-8",
                            env=dict(os.environ, PYTHONIOENCODING="utf-8"))
    if result.returncode:
        err(result.stderr.strip() or "双模式原型工具清单校验失败")


def main():
    check_packages()
    check_class_names()
    check_legacy_ns()
    check_duplicate_types()
    check_versions()
    lint_comments()
    check_identity()
    check_tools_catalog()
    check_tool_count_text()
    check_prototype()

    for w in warns:
        print("WARN ", w)
    for e in errors:
        print("ERROR", e)
    if errors:
        print(f"\n失败：{len(errors)} 个错误，{len(warns)} 个警告")
        return 1
    print(f"通过：0 错误，{len(warns)} 个警告")
    return 0


if __name__ == "__main__":
    sys.exit(main())
