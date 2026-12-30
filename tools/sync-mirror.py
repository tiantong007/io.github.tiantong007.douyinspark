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

from homepage import MIRRORS, PREVIEW, RAW, SOURCE, selection

if sys.stdout.encoding and sys.stdout.encoding.lower() not in ('utf-8', 'utf8'):
    sys.stdout.reconfigure(encoding='utf-8')

ROOT = Path(__file__).resolve().parent.parent

RELEASE_FILES = ["LICENSE", "NOTICE"]
GENERATED = ["README.md", "SUMMARY", "SOURCE_URL"]


def tool_count() -> int:
    catalog = ROOT / "android/app/src/main/assets/tools_catalog.json"
    return json.loads(catalog.read_text(encoding="utf-8"))["count"]


def summary_text(flavor: str) -> str:
    name = MIRRORS[flavor]["name"]
    if flavor == "lite":
        return f"{name}（Lite）支持名单筛选、模板、批量预览、定时唤醒和补发重试。"
    return f"{name}（Pro）含续火花、精灵、媒体明细、关系变化和 {tool_count()} 个本机 REST / MCP 工具。"


def screenshots(flavor: str, *images: tuple[str, str, str]) -> str:
    pictures = "\n".join(
        f'  <a href="{PREVIEW}?mode={flavor}&amp;{target}">'
        f'<img src="{RAW}/{path}" width="230" alt="{label}"></a>'
        for path, label, target in images
    )
    caption = " · ".join(label for _, label, _ in images)
    return f'<p align="center">\n{pictures}\n  <br><sub>{caption}（点图体验）</sub>\n</p>'


def mirror_readme(flavor: str) -> str:
    lite = flavor == "lite"
    cfg = MIRRORS[flavor]
    package = cfg["repo"].split("/")[-1]
    name, edition = cfg["name"], cfg["edition"]
    pro_label = "Pro（Full）" if lite else "Pro"
    if lite:
        intro = (
            "Lite 不申请 INTERNET 权限。点底栏「手册」查看说明。\n\n"
            "「补发重试」会按设置再次发送消息。想在好友回复后只补领亲密度和火星，"
            f"请使用 [Pro 的精灵补领]({SOURCE}#互发消息后补领奖励pro)。"
        )
        pictures = screenshots(
            flavor,
            ("docs/ui/preview-status.png", "今日待发与优先处理", "page=home"),
            ("docs/ui/preview-drawer.png", "Lite 功能菜单", "panel=drawer"),
        )
        extra = ""
    else:
        intro = (
            "Pro（Full）可从底栏直达「精灵」。点右上角菜单打开调试和使用文档。\n\n"
            "好友在每日任务执行后才回复时，可用「奖励自动补领」分别检查点亮火花的亲密度和每日互发消息的火星。"
            f"**升级后补领默认关闭**，原有计划保留。[查看设置步骤]({SOURCE}#互发消息后补领奖励pro)"
        )
        pictures = screenshots(flavor, ("docs/ui/preview-drawer-b.png", "Pro 功能菜单", "panel=drawer"))
        extensions = screenshots(
            flavor,
            ("icons/preview-pet.png", "精灵任务与奖励", "page=pet"),
            ("docs/ui/preview-media.png", "媒体明细", "page=media"),
            ("docs/ui/preview-relation.png", "关系变化", "page=relation"),
        )
        extra = f"""
## Pro 扩展功能

{extensions}

- **精灵**　点「查看明细」核对喂养、互动和奖励，点头像切换。批量喂养先核对单价和总额上限。每日自动计划默认关闭，只用免费食物，领取火星需单独勾选。结果见「运行记录」。
- **奖励补领**　在「精灵 → 自动完成任务」开启「每日自动执行」，勾选领取亲密度或火星，再打开「开启补领」并保存。智能补领会在任务更新、点亮火花或回到抖音时检查。定时补领默认 23:52 检查、23:57 按需补查。也可以点「立即补领」只查一次。
- **核对进度**　补领不发消息、不喂养、不互动。点「查看明细」核对每只精灵的奖励。火星状态待确认时，请在抖音打开对应精灵的「赚火星」再刷新。
- **媒体明细**　在抖音打开作品后点「采当前作品」。可复制分享链接、文案和可用资源链接，直链可能过期。
- **关系变化**　立即采集或每天首次打开抖音时自动采集。默认与上一份完整快照比较，可手动更换基准。
- **工具台和调试**　搜索 {tool_count()} 个工具，查看会话同步和服务状态。本机 REST 与 MCP 随抖音运行，默认使用回环端口 19320。更改服务开关后重启抖音。详见[工具目录]({SOURCE}/blob/main/docs/工具目录.md)和[接口契约]({SOURCE}/blob/main/docs/接口契约.md)。
"""
    return f"""# {name} · {edition}

{selection(flavor)}

{intro}

## 界面预览

{pictures}

点上方截图可预览 {edition}，也可在网页顶部切换版本。会话和操作结果为离线示例，不会发送消息。赞赏码与 App 相同。

## 启用模块

1. 在已取得 Root 权限的 Android 9 及以上设备上安装 {edition}（`{cfg['apk']}`），包名 `{package}`。在 LSPosed 启用模块，作用域勾选「抖音」。
2. 强制停止抖音，重新打开并进入消息页。回模块点「今天」右上角刷新。两版的配置各自保存。同时安装时，Lite 会让出续火花任务，请启用并配置 {pro_label}。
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

[使用指南]({SOURCE}#快速上手) · [来源说明](NOTICE) · [许可条款](LICENSE)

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
