#!/usr/bin/env python3
"""同步 LSPosed 镜像仓库（xposed）的发行文件，绝不推源码。

镜像仓库只允许 5 个根文件：README.md / SUMMARY / SOURCE_URL / LICENSE / NOTICE。
每次都用孤立提交（orphan）重建，main 历史只有一条，避免把源仓库的整棵树带过去。

用法：
    python tools/sync-mirror.py            # 只构建并推 main
    python tools/sync-mirror.py --dry-run  # 只生成到 .tmp/mirror_repo，不推

发版还要单独建 Release（本脚本不碰）：
    gh release create <VersionCode-VersionName> release/douyinspark.apk \
      --repo Xposed-Modules-Repo/io.github.tiantong007.douyinspark \
      --title "vX.Y.Z（<VersionCode>）" --notes-file <notes.md>
"""

import argparse
import json
import os
import re
import shutil
import stat
import subprocess
import sys
from pathlib import Path

if sys.stdout.encoding and sys.stdout.encoding.lower() not in ('utf-8', 'utf8'):
    sys.stdout.reconfigure(encoding='utf-8')

ROOT = Path(__file__).resolve().parent.parent
STAGE = ROOT / ".tmp" / "mirror_repo"

MIRROR = "https://github.com/Xposed-Modules-Repo/io.github.tiantong007.douyinspark"
SOURCE = "https://github.com/tiantong007/io.github.tiantong007.douyinspark"
RAW = "https://raw.githubusercontent.com/tiantong007/io.github.tiantong007.douyinspark/main/"

def tool_count() -> int:
    catalog = ROOT / "android/app/src/main/assets/tools_catalog.json"
    return json.loads(catalog.read_text(encoding="utf-8"))["count"]


SUMMARY_TEXT = (
    "抖音自动续火花（仅续火花的稳定版，功能不再扩充，正确性修复仍会更新）："
    "只续火花、不申请 INTERNET 权限、不自建服务；"
    f"需要 {tool_count()} 个模块工具与本机接口请下载 Full 版。"
)

MIRROR_LITE_NOTICE = (
    "> **关于本版本**：LSPosed 仓库分发的这个包是 **A 版（lite，仅续火花）**，仅续火花的稳定版，功能不再扩充，正确性修复仍会更新。"
    f"需要 {tool_count()} 个模块工具、本机 REST/MCP 接口等更多功能，请到[作者主仓 Releases]("
    + SOURCE
    + "/releases)下载 **B 版（full / MCP 版）**。两包同包名同签名，互斥安装。\n"
)

RELEASE_FILES = ["LICENSE", "NOTICE"]
GENERATED = ["README.md", "SUMMARY", "SOURCE_URL"]


def run(args, cwd=ROOT, check=True):
    p = subprocess.run(args, cwd=str(cwd), capture_output=True, text=True)
    if check and p.returncode != 0:
        sys.stderr.write(p.stdout + p.stderr)
        raise SystemExit(f"命令失败：{' '.join(args)}")
    return p


def mirror_readme() -> str:
    """把源仓库 README 的相对链接换成绝对地址；镜像不携带 docs/ 与 release/。"""
    text = (ROOT / "README.md").read_text(encoding="utf-8")
    text = text.replace("](release/douyinspark.apk)", f"]({MIRROR}/releases)")
    text = text.replace("](release/douyinspark-full.apk)", f"]({SOURCE}/releases)")
    text = text.replace("[`release/douyinspark.apk`]", "[A 版 lite 下载（LSPosed 仓库 Releases）]")
    text = text.replace("[`release/douyinspark-full.apk`]", "[B 版 full 下载（作者主仓 Releases）]")
    text = text.replace("](docs/ui/preview.png)", f"]({RAW}docs/ui/preview.png)")
    text = re.sub(r"\]\((docs/[^)]+)\)", lambda m: f"]({SOURCE}/blob/main/{m.group(1)})", text)
    text = re.sub(r'src="(docs/[^"]+)"', lambda m: f'src="{RAW}{m.group(1)}"', text)

    left = re.findall(r"\]\((?!https?://|#)[^)]*\)", text)
    stray = [x for x in left if x != "](LICENSE)"]
    if stray:
        raise SystemExit(f"README 仍有镜像里不存在的相对链接：{stray}")
    lines = text.split("\n", 1)
    return lines[0] + "\n\n" + MIRROR_LITE_NOTICE + (lines[1] if len(lines) > 1 else "")


def summary() -> str:
    """商店列表那行简介：手写固定文案，不从 README 抽取（README 首段偏长）。"""
    return SUMMARY_TEXT


def force_rmtree(path: Path):
    """git 对象文件是只读的，Windows 上 rmtree 会 WinError 5，先解除只读。"""
    def on_error(func, target, _exc):
        try:
            os.chmod(target, stat.S_IWRITE)
            func(target)
        except OSError:
            pass
    if path.exists():
        shutil.rmtree(path, onerror=on_error)


def build_stage():
    force_rmtree(STAGE)
    STAGE.mkdir(parents=True)
    (STAGE / "README.md").write_text(mirror_readme(), encoding="utf-8", newline="\n")
    (STAGE / "SUMMARY").write_text(summary() + "\n", encoding="utf-8", newline="\n")
    (STAGE / "SOURCE_URL").write_text(SOURCE + "\n", encoding="utf-8", newline="\n")
    for name in RELEASE_FILES:
        shutil.copy2(ROOT / name, STAGE / name)

    run(["git", "init", "-q", "-b", "main"], cwd=STAGE)
    run(["git", "add", "-A"], cwd=STAGE)
    run(
        ["git", "-c", "user.name=tiantong007",
         "-c", "user.email=tiantong007@users.noreply.github.com",
         "commit", "-q", "-m", "release: 同步发行文件（README/SUMMARY/SOURCE_URL/LICENSE/NOTICE）"],
        cwd=STAGE,
    )
    files = run(["git", "ls-tree", "--name-only", "HEAD"], cwd=STAGE).stdout.split()
    expect = sorted(GENERATED + RELEASE_FILES)
    if sorted(files) != expect:
        raise SystemExit(f"镜像根目录文件不符：{files}")
    return files


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--dry-run", action="store_true", help="只生成到 .tmp/mirror_repo，不推送")
    args = ap.parse_args()

    files = build_stage()
    print(f"镜像根目录 {len(files)} 个文件：{' '.join(files)}")
    if args.dry_run:
        print(f"dry-run：已生成 {STAGE}")
        return

    # 用孤立提交直接覆盖镜像 main：历史只有一条，永远不可能带进源码
    run(["git", "push", "--force", str(ROOT), "HEAD:refs/heads/mirror-release"], cwd=STAGE)
    run(["git", "push", "xposed", "mirror-release:main", "--force"])
    # 中转分支只负责把 staging 的提交带进主仓库，推完即删，不在本地留残留
    run(["git", "branch", "-D", "mirror-release"], check=False)
    head = run(["git", "ls-remote", "--heads", "xposed"]).stdout.strip()
    print(f"已推送镜像 main：{head}")
    print("别忘了建 Release：gh release create <VersionCode-VersionName> release/douyinspark.apk "
          "--repo Xposed-Modules-Repo/io.github.tiantong007.douyinspark")


if __name__ == "__main__":
    main()
