#!/usr/bin/env python3
"""发布链路单一校验器：一个实现，五个阶段共用。

决策记录：
- 版本规则原本有四份（prebuild-check.ps1、check_consistency.py 的
  check_versions、tag-check.yml、publish.py 的 cmd_check），宽严不一，
  「本地 PASS、CI FAIL」是必然结果。现在只留这一份，其它入口 subprocess 调用。
- 「版本号自洽」和「版本号涨了」是两件事：前者防号码写错，后者防同号覆盖发布。
  前者每个阶段都硬拦，后者只在 release 阶段硬拦，日常编译只警告。
- APK 与源码的对应关系靠 build.json 记录，不靠 mtime——mtime 会被复制、检出、
   解压改掉；版本 + 源码指纹 + APK sha256 才是可复用的判据。commit 仅作溯源，
   不要求等于当前 HEAD。
"""

import argparse
import hashlib
import json
import os
import re
import subprocess
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from source_fingerprint import compute_source_sha256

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
    if minor > 99 or patch > 999:
        err(f"MINOR 必须在 0..99，PATCH 必须在 0..999，当前 {name}")
        return
    want = major * 100000 + minor * 1000 + patch
    if code != want:
        err(f"versionCode {code} 与 {name} 不符，应为 {want}")


def check_anchors(code, name):
    need = {
        "README.md": [f"version-anchor: {name} ({code})", f"（versionCode {code}）"],
        "android/core-spark/src/main/assets/docs/manual.md": [f"version-anchor: {name} ({code})", f"（versionCode {code}）"],
        "docs/ui/index.html": [f"{name}（{code}）"],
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


def android_sdk_dir():
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if sdk and Path(sdk).is_dir():
        return Path(sdk)
    local = ROOT / "android" / "local.properties"
    if local.is_file():
        for line in local.read_text(encoding="utf-8", errors="ignore").splitlines():
            if not line.strip().startswith("sdk.dir="):
                continue
            value = line.split("=", 1)[1].strip()
            value = value.replace("\\:", ":").replace("\\\\", "\\")
            if Path(value).is_dir():
                return Path(value)
    return None


def find_aapt2():
    sdk = android_sdk_dir()
    if not sdk:
        return None
    build_tools = sdk / "build-tools"
    if not build_tools.is_dir():
        return None
    versions = sorted((p for p in build_tools.iterdir() if p.is_dir()), key=lambda p: p.name, reverse=True)
    for version in versions:
        for exe in ("aapt2.exe", "aapt2"):
            candidate = version / exe
            if candidate.is_file():
                return candidate
    return None


def read_apk_badging(apk):
    aapt2 = find_aapt2()
    if not aapt2:
        return None
    p = subprocess.run(
        [str(aapt2), "dump", "badging", str(apk)],
        capture_output=True,
        text=True,
        encoding="utf-8",
        errors="replace",
    )
    if p.returncode != 0:
        return None
    first = next((ln for ln in p.stdout.splitlines() if ln.startswith("package:")), "")
    package = re.search(r"package: name='([^']+)'", first)
    code = re.search(r"versionCode='(\d+)'", first)
    name = re.search(r"versionName='([^']*)'", first)
    if not package or not code or not name:
        return None
    return package.group(1), int(code.group(1)), name.group(1)


def check_build_meta(stage):
    if stage != "release":
        return
    code, version_name = read_version()
    apk_flavors = {
        "douyinspark.apk": ("lite", "io.github.tiantong007.douyinspark", ""),
        "douyinpro.apk": ("full", "io.github.tiantong007.douyinpro", "-full"),
    }
    source_hashes = {}
    for apk_name in APKS:
        flavor, expected_package, version_suffix = apk_flavors[apk_name]
        apk = RELEASE_DIR / apk_name
        meta = apk.with_suffix(".apk.build.json")
        if not apk.is_file():
            err(f"缺少 {apk.relative_to(ROOT)}，先跑 build.ps1")
            continue
        if not meta.is_file():
            err(f"{apk_name} 没有构建记录，重新跑 build.ps1（会写 .build.json）")
            continue
        data = json.loads(meta.read_text(encoding="utf-8-sig"))
        if data.get("sha256") != sha256(apk):
            err(f"{apk_name} 的 sha256 与构建记录不符（构建后被替换过）")
        if data.get("flavor") and data.get("flavor") != flavor:
            err(f"{apk_name} 的构建 flavor 为 {data.get('flavor')}，应为 {flavor}")

        current_hash = source_hashes.get(flavor)
        if current_hash is None:
            current_hash = compute_source_sha256(ROOT, flavor)
            source_hashes[flavor] = current_hash
        built_hash = data.get("sourceHash")
        if not built_hash:
            err(f"{apk_name} 的构建记录缺少 sourceHash，无法确认与当前源码一致")
        elif built_hash != current_hash:
            err(
                f"{apk_name} 的源码指纹与当前源码不一致"
                f"（构建 {built_hash[:12]} != 当前 {current_hash[:12]}），需要重新构建"
            )

        if data.get("versionCode") is not None and int(data["versionCode"]) != code:
            err(f"{apk_name} 的构建版本码 {data.get('versionCode')} 与当前 {code} 不一致")
        if data.get("versionName") and data.get("versionName") != version_name:
            err(f"{apk_name} 的构建版本名 {data.get('versionName')} 与当前 {version_name} 不一致")

        badging = read_apk_badging(apk)
        if badging is None:
            err(f"{apk_name} 无法读取 APK 版本，需要 Android build-tools 的 aapt2")
            continue
        package, apk_code, apk_name = badging
        if package != expected_package:
            err(f"{apk_name} 的包名 {package} 与期望 {expected_package} 不一致")
        if apk_code != code:
            err(f"{apk_name} 的 APK versionCode {apk_code} 与当前 {code} 不一致")
        expected_name = version_name + version_suffix
        if apk_name != expected_name:
            err(f"{apk_name} 的 APK versionName {apk_name} 与当前 {expected_name} 不一致")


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
    for flavor in ("lite", "full"):
        p = run([sys.executable, str(ROOT / "tools" / "sync-mirror.py"), "--flavor", flavor, "--dry-run"])
        if p.returncode != 0:
            err(f"商店说明 {flavor} 生成失败：" + (p.stderr or p.stdout or "").strip())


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
