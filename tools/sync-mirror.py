#!/usr/bin/env python3
"""同步 LSPosed 镜像仓库（xposed）的发行文件，绝不推源码。

Lite 和 Full 分送两个商店仓。各自只保留 README.md、SUMMARY、SOURCE_URL、
LICENSE 与 NOTICE。--dry-run 生成本地文件，不创建提交，不推送。

用法：
    python tools/sync-mirror.py --flavor full              # 同步 full 镜像（remote 默认 xposed-pro）
    python tools/sync-mirror.py --flavor lite              # 同步 lite 镜像（remote 默认 xposed）
    python tools/sync-mirror.py --flavor lite --dry-run    # 只生成到 .tmp/mirror_repo_lite，不推

发版还要单独建 Release（本脚本不碰），见 publish.py 的 publish_release。
"""

import argparse
import json
import os
import shutil
import stat
import subprocess
import sys
from pathlib import Path

if sys.stdout.encoding and sys.stdout.encoding.lower() not in ('utf-8', 'utf8'):
    sys.stdout.reconfigure(encoding='utf-8')

ROOT = Path(__file__).resolve().parent.parent

SOURCE = "https://github.com/tiantong007/io.github.tiantong007.douyinspark"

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

PREVIEW = "https://tiantong007.github.io/io.github.tiantong007.douyinspark/ui/index.html"
RAW = "https://raw.githubusercontent.com/tiantong007/io.github.tiantong007.douyinspark/main"
IMAGES = f"{RAW}/docs/ui"
LITE = "抖音续火花cc"
FULL = "抖音procc"


def tool_count() -> int:
    catalog = ROOT / "android/app/src/main/assets/tools_catalog.json"
    return json.loads(catalog.read_text(encoding="utf-8"))["count"]


def summary_text(flavor: str) -> str:
    if flavor == "lite":
        return f"{LITE}（Lite）支持名单筛选、模板、批量预览、定时唤醒和补发重试。"
    return f"{FULL}（Full）含续火花、精灵、媒体明细、关系变化和 {tool_count()} 个本机 REST / MCP 工具。"


def mirror_readme(flavor: str) -> str:
    lite = flavor == "lite"
    name, other = (LITE, "full") if lite else (FULL, "lite")
    cfg = MIRRORS[flavor]
    package = cfg["repo"].split("/")[-1]
    edition = flavor.capitalize()
    latest = f"https://github.com/{cfg['repo']}/releases/latest"
    download = f"{latest}/download/{cfg['apk']}"
    preview = PREVIEW if lite else f"{PREVIEW}?mode=full"
    color, other_color = ("0f766e", "7c3aed") if lite else ("7c3aed", "0f766e")
    if lite:
        intro = "只用续火花可选 Lite。它提供今天、会话名单、模板、设置和使用文档，不申请 INTERNET 权限。底栏点「手册」查看说明。"
        images = [("status", "今日清单"), ("drawer", "Lite 全部功能")]
        extra = ""
    else:
        intro = "Full 包含完整的续火花功能，底栏可直达精灵。右上角菜单还可打开媒体明细、关系变化、工具台、调试和使用文档。"
        images = [("drawer-b", "Full 全部功能"), ("media", "媒体明细"), ("relation", "关系变化")]
        extra = f"""
## Full 扩展功能

- **精灵**　点「查看明细」核对喂养、互动和奖励，点头像切换。批量喂养先核对单价和总额上限。每日自动计划默认关闭，只用免费食物，领取火星需单独勾选。结果见「运行记录」。
- **媒体明细**　在抖音打开作品后点「采当前作品」。可复制分享链接、文案和可用资源链接，直链可能过期。
- **关系变化**　立即采集或每天首次打开抖音时自动采集。默认与上一份完整快照比较，可手动更换基准。
- **工具台和调试**　搜索 {tool_count()} 个工具，查看会话同步和服务状态。本机 REST 与 MCP 随抖音运行，默认使用回环端口 19320。更改服务开关后重启抖音。详见[接口契约]({SOURCE}/blob/main/docs/接口契约.md)。
"""
    pictures = "\n".join(f'  <img src="{IMAGES}/preview-{key}.png" width="230" alt="{label}">' for key, label in images)
    return f"""<div align="center">

# {name} · {edition}

<p align="center">
  <a href="{latest}"><img src="https://img.shields.io/github/v/release/{cfg['repo']}?display_name=release&amp;logo=github&amp;label=Release&amp;color=2563eb" alt="最新版本"></a>
  <a href="{download}"><img src="https://img.shields.io/github/downloads/{cfg['repo']}/total?label=Downloads&amp;color=0f766e" alt="本仓附件总下载量"></a>
  <img src="https://img.shields.io/badge/Android-9%2B-15803d?logo=android&amp;logoColor=white" alt="Android 9 及以上">
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-Apache%202.0-64748b" alt="Apache 2.0 许可证"></a>
</p>

{intro}

<p align="center">
  <a href="{download}"><img src="https://img.shields.io/badge/%E4%B8%8B%E8%BD%BD-{edition}%20APK-{color}?style=for-the-badge&amp;logo=android&amp;logoColor=white" alt="下载 {edition} APK"></a>
  <a href="{latest}"><img src="https://img.shields.io/badge/%E7%89%88%E6%9C%AC-%E6%9B%B4%E6%96%B0%E8%AF%B4%E6%98%8E-2563eb?style=for-the-badge&amp;logo=github&amp;logoColor=white" alt="更新说明"></a>
  <a href="{SOURCE}/issues"><img src="https://img.shields.io/github/issues/tiantong007/io.github.tiantong007.douyinspark?style=for-the-badge&amp;label=Issues&amp;color=d97706" alt="反馈问题"></a>
</p>

<p align="center">
  <a href="{preview}"><img src="https://img.shields.io/badge/%E9%A2%84%E8%A7%88-%E5%9C%A8%E7%BA%BF%E4%BD%93%E9%AA%8C-{color}?style=flat" alt="网页预览"></a>
  <a href="{SOURCE}"><img src="https://img.shields.io/badge/GitHub-%E9%A1%B9%E7%9B%AE%E6%BA%90%E7%A0%81-475569?style=flat&amp;logo=github&amp;logoColor=white" alt="项目源码"></a>
  <a href="https://github.com/{MIRRORS[other]['repo']}"><img src="https://img.shields.io/badge/{other.capitalize()}-%E5%8F%A6%E4%B8%80%E7%89%88%E6%9C%AC-{other_color}?style=flat&amp;logo=github&amp;logoColor=white" alt="查看 {other.capitalize()} 项目"></a>
</p>

网页默认打开 {edition}，顶部可切换版本。会话和操作结果为离线示例，不会发送消息。赞赏码与 App 相同。

</div>

<p align="center">
{pictures}
</p>

## 启用模块

1. 在 Android 9 及以上的 Root 设备安装 `{cfg['apk']}`，包名 `{package}`。在 LSPosed 启用模块，作用域勾选「抖音」。
2. 强制停止抖音，重新打开并进入消息页。回模块点「今天」右上角刷新。两个版本独立保存配置，同时安装时请启用并配置 Full。
3. 只想试用时，先关闭「自动续火花」。点火花总数进入「会话名单」，展开会话编辑文案，或在模板页克隆到多个会话。克隆会覆盖原文案。
4. 在「设置」核对自动名单、发送时段和总开关。需要定时执行时，再设置「定时与唤醒」并检查唤醒权限。

## 核对发送结果

- **名单不全**　默认只看已确认的火花。点「同步详情」核对遗漏，到抖音加载更多会话，再点「完整刷新」。重点会话待复核时暂不自动发送。
- **今天还有待发**　「可发送」有可用文案，「缺文案」需要先补齐。固定发允许已确认无火花的会话加入待发，固定不发排除自动发送。
- **担心重复发**　手动发送前先看预览。常规自动发送会跳过今天发过的会话，手动发送和补发可能重复。补发默认关闭。
- **没有按时执行**　先看「唤醒诊断」，再查「日志与诊断 → 运行日志」。反馈问题前请遮住账号和消息内容。
{extra}
## 支持作者

「使用文档 → 支持作者」可放大并保存微信赞赏码。赞赏完全自愿，不影响任何功能。

<p align="center">
  <img src="{RAW}/android/core-spark/src/main/res/drawable-nodpi/support_code.png" width="214" alt="微信赞赏码">
</p>

## 帮助与许可

[![使用指南](https://img.shields.io/badge/Docs-%E4%BD%BF%E7%94%A8%E6%8C%87%E5%8D%97-2563eb?style=flat)]({SOURCE}#快速上手) [![NOTICE](https://img.shields.io/badge/NOTICE-%E6%9D%A5%E6%BA%90%E8%AF%B4%E6%98%8E-64748b?style=flat)](NOTICE)

本项目以 Apache-2.0 发布。感谢 [yfishyon/doumcp](https://github.com/yfishyon/doumcp) 和 [WorldMargin/SparkFlame](https://github.com/WorldMargin/SparkFlame)。
"""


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


def build_stage(flavor: str, dry_run: bool = False):
    cfg = MIRRORS[flavor]
    stage = ROOT / ".tmp" / cfg["stage"]
    if stage.resolve().parent != (ROOT / ".tmp").resolve() or stage.is_symlink():
        raise SystemExit("镜像输出目录不在 .tmp 内")
    if not dry_run:
        force_rmtree(stage)
    stage.mkdir(parents=True, exist_ok=dry_run)
    (stage / "README.md").write_text(mirror_readme(flavor), encoding="utf-8", newline="\n")
    (stage / "SUMMARY").write_text(summary_text(flavor) + "\n", encoding="utf-8", newline="\n")
    (stage / "SOURCE_URL").write_text(SOURCE + "\n", encoding="utf-8", newline="\n")
    for name in RELEASE_FILES:
        shutil.copy2(ROOT / name, stage / name)

    if dry_run:
        files = sorted(p.name for p in stage.iterdir() if p.name != ".git")
        if files != sorted(GENERATED + RELEASE_FILES):
            raise SystemExit(f"镜像根目录文件不符：{files}")
        return stage, files, cfg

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
    ap.add_argument("--remote", help="git remote 名，缺省 full=xposed-pro / lite=xposed")
    ap.add_argument("--dry-run", action="store_true", help="只生成到 .tmp/mirror_repo_<flavor>，不推送")
    args = ap.parse_args()

    stage, files, cfg = build_stage(args.flavor, dry_run=args.dry_run)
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
