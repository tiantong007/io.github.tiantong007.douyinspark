#!/usr/bin/env python3
"""判断 lite 构建是否仍对应当前源码，决定是否需要重建 lite 包。

lite = 仅 :core-spark（续火花），full = :core-spark + :core-tools（MCP 工具）。
日常研究工具阶段只构建 full；lite 只在 core-spark 有实质改动或发布时才需要重建。

退出码：0 = 不需要构建 lite；1 = 需要关注（有改动或缺少构建记录）。
"""
import json
import subprocess
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from source_fingerprint import compute_source_sha256

ROOT = Path(__file__).resolve().parent.parent
META = ROOT / "release" / "douyinspark.apk.build.json"
WATCH = "android/core-spark/src/main"


def git(*args):
    return subprocess.run(["git", *args], cwd=ROOT, capture_output=True, text=True, encoding="utf-8")


def main():
    if not META.exists():
        print("lite 无构建记录（release/douyinspark.apk.build.json 不存在）→ 需要构建 lite")
        return 1

    meta = json.loads(META.read_text(encoding="utf-8-sig"))
    built_hash = meta.get("sourceHash")
    if built_hash:
        current_hash = compute_source_sha256(ROOT, "lite")
        if built_hash == current_hash:
            print("lite 的源码指纹与当前源码一致 → 不需要构建 lite")
            return 0
        print("lite 的源码指纹与当前源码不一致 → 需要构建 lite")
        return 1

    print("lite 构建记录缺少 sourceHash，回退按 commit 判断")
    commit = meta.get("commit", "")
    if not commit:
        print("build.json 缺少 commit → 需要构建 lite")
        return 1

    if git("rev-parse", "--verify", f"{commit}^{{commit}}").returncode != 0:
        print(f"build.json 记录的提交 {commit[:8]} 在仓库里找不到 → 建议构建 lite")
        return 1

    r = git("log", f"{commit}..HEAD", "--oneline", "--", WATCH)
    lines = [x for x in r.stdout.splitlines() if x.strip()]
    if not lines:
        print(f"lite 自 {commit[:8]} 起 {WATCH} 无改动 → 不需要构建 lite")
        return 0

    print(f"lite 自 {commit[:8]} 起 {WATCH} 有 {len(lines)} 处改动：")
    for x in lines:
        print("  " + x)
    print("→ 若涉及续火花链路（app/alarm、app/config、host/bridge）才需构建 lite；发布前必须重建。")
    return 1


if __name__ == "__main__":
    sys.exit(main())
