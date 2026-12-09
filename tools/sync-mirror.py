#!/usr/bin/env python3
"""同步 LSPosed 镜像仓库（xposed）的发行文件，绝不推源码。

路线 B：lite / full 各一个商店仓，每个仓根目录只允许 5 个文件
（README.md / SUMMARY / SOURCE_URL / LICENSE / NOTICE），每次用孤立提交重建，
main 历史只有一条，永远不带进源码。

用法：
    python tools/sync-mirror.py --flavor full              # 同步 full 镜像（remote 默认 xposed）
    python tools/sync-mirror.py --flavor lite              # 同步 lite 镜像（remote 默认 xposed-lite）
    python tools/sync-mirror.py --flavor lite --dry-run    # 只生成到 .tmp/mirror_repo_lite，不推

发版还要单独建 Release（本脚本不碰），见 publish.py 的 publish_release。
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

SOURCE = "https://github.com/tiantong007/io.github.tiantong007.douyinspark"
RAW = "https://raw.githubusercontent.com/tiantong007/io.github.tiantong007.douyinspark/main/"

RELEASE_FILES = ["LICENSE", "NOTICE"]
GENERATED = ["README.md", "SUMMARY", "SOURCE_URL"]

MIRRORS = {
    "full": {
        "repo": "Xposed-Modules-Repo/io.github.tiantong007.douyinpro",
        "remote": "xposed-pro",
        "stage": "mirror_repo_full",
        "apk": "douyinpro.apk",
    },
    "lite": {
        "repo": "Xposed-Modules-Repo/io.github.tiantong007.douyinspark",
        "remote": "xposed",
        "stage": "mirror_repo_lite",
        "apk": "douyinspark.apk",
    },
}

LITE_URL = "https://github.com/Xposed-Modules-Repo/io.github.tiantong007.douyinspark/releases"
FULL_URL = "https://github.com/Xposed-Modules-Repo/io.github.tiantong007.douyinpro/releases"


def tool_count() -> int:
    catalog = ROOT / "android/app/src/main/assets/tools_catalog.json"
    return json.loads(catalog.read_text(encoding="utf-8"))["count"]


def summary_text(flavor: str) -> str:
    if flavor == "lite":
        return (
            "抖音自动续火花（简版 lite，仅续火花）：只续火花、不申请 INTERNET 权限、不自建服务；"
            f"需要 {tool_count()} 个模块工具与本机接口请装全功能版（另一商店条目）。"
        )
    return (
        f"抖音自动续火花（全功能版 full，含 {tool_count()} 个模块工具与本机 REST/MCP 接口）："
        "续火花 + 工具层，功能齐全；只想续火花可装简版（另一商店条目）。"
    )


def notice_text(flavor: str) -> str:
    if flavor == "lite":
        return (
            "> **关于本版本**：这是 **简版（lite，仅续火花）**，独立包名、可与全功能版同时安装；"
            "同时安装时简版会自动让位给全功能版、不重复发送。需要工具层请装全功能版（另一商店条目）。\n"
        )
    return (
        "> **关于本版本**：这是 **全功能版（full，含工具层）**，独立包名、可与简版同时安装；"
        "同时安装时全功能版优先、简版自动让位。只想续火花可装简版（另一商店条目）。\n"
    )


def run(args, cwd=ROOT, check=True):
    p = subprocess.run([str(a) for a in args], cwd=str(cwd), capture_output=True, text=True, encoding="utf-8")
    if check and p.returncode != 0:
        sys.stderr.write(p.stdout + p.stderr)
        raise SystemExit(f"命令失败：{' '.join(str(a) for a in args)}")
    return p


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


def mirror_readme(flavor: str) -> str:
    """把源仓库 README 的相对链接换成绝对地址；镜像不携带 docs/ 与 release/。"""
    text = (ROOT / "README.md").read_text(encoding="utf-8")
    if flavor == "full":
        text = text.replace("# 抖音续火花cc\n", "# 抖音procc\n", 1)
    text = text.replace("](release/douyinspark.apk)", f"]({LITE_URL})")
    text = text.replace("](release/douyinpro.apk)", f"]({FULL_URL})")
    text = text.replace("[`release/douyinspark.apk`]", "[简版 lite 下载（lite 商店条目 Releases）]")
    text = text.replace("[`release/douyinpro.apk`]", "[全功能 full 下载（full 商店条目 Releases）]")
    text = text.replace("](docs/ui/preview.png)", f"]({RAW}docs/ui/preview.png)")
    text = re.sub(r"\]\((docs/[^)]+)\)", lambda m: f"]({SOURCE}/blob/main/{m.group(1)})", text)
    text = re.sub(r'src="(docs/[^"]+)"', lambda m: f'src="{RAW}{m.group(1)}"', text)

    left = re.findall(r"\]\((?!https?://|#)[^)]*\)", text)
    stray = [x for x in left if x != "](LICENSE)"]
    if stray:
        raise SystemExit(f"README 仍有镜像里不存在的相对链接：{stray}")
    lines = text.split("\n", 1)
    return lines[0] + "\n\n" + notice_text(flavor) + (lines[1] if len(lines) > 1 else "")


def build_stage(flavor: str):
    cfg = MIRRORS[flavor]
    stage = ROOT / ".tmp" / cfg["stage"]
    force_rmtree(stage)
    stage.mkdir(parents=True)
    (stage / "README.md").write_text(mirror_readme(flavor), encoding="utf-8", newline="\n")
    (stage / "SUMMARY").write_text(summary_text(flavor) + "\n", encoding="utf-8", newline="\n")
    (stage / "SOURCE_URL").write_text(SOURCE + "\n", encoding="utf-8", newline="\n")
    for name in RELEASE_FILES:
        shutil.copy2(ROOT / name, stage / name)

    run(["git", "init", "-q", "-b", "main"], cwd=stage)
    run(["git", "add", "-A"], cwd=stage)
    run(
        ["git", "-c", "user.name=tiantong007",
         "-c", "user.email=tiantong007@users.noreply.github.com",
         "commit", "-q", "-m", f"release: 同步 {flavor} 发行文件（README/SUMMARY/SOURCE_URL/LICENSE/NOTICE）"],
        cwd=stage,
    )
    files = run(["git", "ls-tree", "--name-only", "HEAD"], cwd=stage).stdout.split()
    expect = sorted(GENERATED + RELEASE_FILES)
    if sorted(files) != expect:
        raise SystemExit(f"镜像根目录文件不符：{files}")
    return stage, files, cfg


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--flavor", choices=["full", "lite"], default="full")
    ap.add_argument("--remote", help="git remote 名，缺省 full=xposed / lite=xposed-lite")
    ap.add_argument("--dry-run", action="store_true", help="只生成到 .tmp/mirror_repo_<flavor>，不推送")
    args = ap.parse_args()

    stage, files, cfg = build_stage(args.flavor)
    remote = args.remote or cfg["remote"]
    print(f"[{args.flavor}] 镜像根目录 {len(files)} 个文件：{' '.join(files)}")
    if args.dry_run:
        print(f"dry-run：已生成 {stage}")
        return

    # 用孤立提交直接覆盖镜像 main：历史只有一条，永远不可能带进源码
    tmp_ref = f"mirror-release-{args.flavor}"
    run(["git", "push", "--force", str(ROOT), f"HEAD:refs/heads/{tmp_ref}"], cwd=stage)
    run(["git", "push", remote, f"{tmp_ref}:main", "--force"])
    # 中转分支只负责把 staging 的提交带进主仓库，推完即删，不在本地留残留
    run(["git", "branch", "-D", tmp_ref], check=False)
    head = run(["git", "ls-remote", "--heads", remote]).stdout.strip()
    print(f"已推送 {args.flavor} 镜像 main（{cfg['repo']}）：{head}")
    print(f"别忘了建 Release：gh release create <VersionCode-VersionName> release/{cfg['apk']} "
          f"--repo {cfg['repo']}")


if __name__ == "__main__":
    main()
