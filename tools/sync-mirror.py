#!/usr/bin/env python3
"""同步 LSPosed 镜像仓库（xposed）的发行文件，绝不推源码。

路线 B：lite / full 各一个商店仓，每个仓根目录只允许 5 个文件
（README.md / SUMMARY / SOURCE_URL / LICENSE / NOTICE），每次用孤立提交重建，
main 历史只有一条，永远不带进源码。

商店 README 按 flavor 各用一份专属文案（STORE_README）：lite 聚焦续火花、署名
doumcp + SparkFlame；full 聚焦 Pro 工具层、只署名 doumcp。源仓 README.md 是
「两个都介绍、都署名」的个人仓库版本，与商店 README 解耦，不再互相派生。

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

STORE_README = {
    "lite": r"""# 抖音续火花cc

<p align="center">
  <a href="https://github.com/tiantong007/io.github.tiantong007.douyinspark"><img src="https://img.shields.io/badge/源码仓库-douyinspark-181717?logo=github" alt="源码仓库"></a>
  <a href="https://github.com/Xposed-Modules-Repo/io.github.tiantong007.douyinpro"><img src="https://img.shields.io/badge/另一版本-全功能版抖音procc-d73a4a" alt="另一版本"></a>
  <a href="https://github.com/tiantong007/io.github.tiantong007.douyinspark/stargazers"><img src="https://img.shields.io/github/stars/tiantong007/io.github.tiantong007.douyinspark?style=social" alt="Star"></a>
  <a href="https://github.com/tiantong007/io.github.tiantong007.douyinspark/issues"><img src="https://img.shields.io/github/issues/tiantong007/io.github.tiantong007.douyinspark" alt="Issue"></a>
</p>

## 界面预览

<p align="center">
  <a href="https://tiantong007.github.io/io.github.tiantong007.douyinspark/ui/index.html"><img src="https://raw.githubusercontent.com/tiantong007/io.github.tiantong007.douyinspark/main/docs/ui/preview-status.png" width="300" alt="状态看板"></a>
  <a href="https://tiantong007.github.io/io.github.tiantong007.douyinspark/ui/index.html"><img src="https://raw.githubusercontent.com/tiantong007/io.github.tiantong007.douyinspark/main/docs/ui/preview-drawer.png" width="300" alt="侧边栏"></a>
</p>

<p align="center"><sub>状态看板 · 侧边栏（点图进入可点原型）</sub></p>

抖音「自动续火花」LSPosed 模块 · **简版（lite，只续火花）**：给抖音判定今天还没互动的会话，自动发一条你自己写的私信，每会话每天最多一条。

> **关于本版**：简版 **lite**（仅续火花），独立包名 `io.github.tiantong007.douyinspark`，不申请 INTERNET 权限；可与全功能版同时安装，同时安装时简版自动让位、不重复发送。需要 81 个工具 / MCP 接口请装全功能版（另一商店条目）。

**下载**：见本仓库 [Releases]({RELEASES})。

## 安装

1. 装本 APK，LSPosed 里启用并勾作用域「抖音」。
2. 强制停止抖音再打开；打开模块 App 一次，看「续火花设置 → 运行日志」有内容即接通。
3. 续火花设置 → 打开「自动续火花」→「唤醒权限」四项（精确闹钟 / 电池不限制 / 本应用自启动 / 抖音自启动）全部开启 →「测试唤醒」提示已拉起抖音即通。

## 怎么用

- **看板**：`全部 / 已燃 / 待互动 / 待发 / 无火花` 和 `自动发送 / 不发送` 只是筛选；徽章是抖音真实状态（已燃 / 待发 / 待互动 / N 天后消失 / 重燃中 / 无火花）；名字下 `规则 / 固定发 / 固定不发` 是发送判定，红色 `未配文案` 表示没写文案不会发。点某一行进会话编辑写文案或改固定发；行尾开关是勾选手动发送。
- **配文案（模板）**：内置 2 个模板可「用这个建模板」，我的模板可编辑 / 克隆 / 删除；每条会话必须写脚本或挂宏才会发，只改模板正文不算。
- **规则（续火花设置 → 续火花规则）**：选谁被自动续（待发 / 待重燃 / 门槛 / 最少天数 / 群聊 / 发送时段 / 间隔 / 失败上限 / 单条超时），默认有火花全续，可恢复默认；规则只决定发不发，不改徽章。设置页顶部「自动续火花」是总开关。
- **定时唤醒（续火花设置 → 续火花）**：打开「定时唤醒」，设唤醒时间和启动方式（自动 / 仅 root / 仅免 root），保持「调度兜底」开启。
- **手动发 / 补发**：勾选会话 → 右下角「立即发送 N 个」→ 确认（不受自动名单限制）。续火花设置里可开「补发重试」和「任务收尾与运行」。
- **确认成功**：续火花设置 → 运行日志看每轮发了谁、跳过谁、失败原因；自动发送每会话每天最多一条。

## 致谢与许可

- [yfishyon/doumcp](https://github.com/yfishyon/doumcp)：部分抖音 IM 协议与表情交互参考了该项目的公开实现（Apache-2.0）。本项目与 doumcp 无隶属关系。
- [WorldMargin/SparkFlame](https://github.com/WorldMargin/SparkFlame)：本项目 v1.5.x 阶段基于该项目（Apache-2.0）二次开发，后续调度与注入层已重写。

Apache-2.0，见 [LICENSE](LICENSE)。
""",
    "full": r"""# 抖音procc

<p align="center">
  <a href="https://github.com/tiantong007/io.github.tiantong007.douyinspark"><img src="https://img.shields.io/badge/源码仓库-douyinspark-181717?logo=github" alt="源码仓库"></a>
  <a href="https://github.com/Xposed-Modules-Repo/io.github.tiantong007.douyinspark"><img src="https://img.shields.io/badge/另一版本-简版抖音续火花cc-2f81f7" alt="另一版本"></a>
  <a href="https://github.com/tiantong007/io.github.tiantong007.douyinspark/stargazers"><img src="https://img.shields.io/github/stars/tiantong007/io.github.tiantong007.douyinspark?style=social" alt="Star"></a>
  <a href="https://github.com/tiantong007/io.github.tiantong007.douyinspark/issues"><img src="https://img.shields.io/github/issues/tiantong007/io.github.tiantong007.douyinspark" alt="Issue"></a>
</p>

## 界面预览

<p align="center">
  <a href="https://tiantong007.github.io/io.github.tiantong007.douyinspark/ui/index-b.html"><img src="https://raw.githubusercontent.com/tiantong007/io.github.tiantong007.douyinspark/main/docs/ui/preview-status.png" width="300" alt="状态看板"></a>
  <a href="https://tiantong007.github.io/io.github.tiantong007.douyinspark/ui/index-b.html"><img src="https://raw.githubusercontent.com/tiantong007/io.github.tiantong007.douyinspark/main/docs/ui/preview-drawer-b.png" width="300" alt="侧边栏"></a>
</p>

<p align="center"><sub>状态看板 · 侧边栏（点图进入可点原型）</sub></p>

<p align="center">
  <a href="https://tiantong007.github.io/io.github.tiantong007.douyinspark/ui/index-b.html"><img src="https://raw.githubusercontent.com/tiantong007/io.github.tiantong007.douyinspark/main/docs/ui/preview-media.png" width="300" alt="媒体明细"></a>
  <a href="https://tiantong007.github.io/io.github.tiantong007.douyinspark/ui/index-b.html"><img src="https://raw.githubusercontent.com/tiantong007/io.github.tiantong007.douyinspark/main/docs/ui/preview-relation.png" width="300" alt="关系变化"></a>
</p>

<p align="center"><sub>媒体明细 · 关系变化（点图进入可点原型）</sub></p>

抖音「自动续火花 + Pro 工具层」LSPosed 模块 · **全功能版（full）**：在续火花之外，额外提供 81 个抖音工具与本机 REST / MCP 接口。

> **关于本版**：全功能版 **full**（含工具层），独立包名 `io.github.tiantong007.douyinpro`，可与简版同时安装；同时安装时全功能版优先、简版自动让位。只需要续火花可装简版（另一商店条目）。

**下载**：见本仓库 [Releases]({RELEASES})。

## 安装

1. 装本 APK，LSPosed 里启用并勾作用域「抖音」。
2. 强制停止抖音再打开；打开模块 App 一次，看「续火花设置 → 运行日志」有内容即接通。
3. 续火花设置 → 打开「自动续火花」→「唤醒权限」四项全部开启 →「测试唤醒」提示已拉起抖音即通。

## 怎么用

- **续火花部分与简版一致**：看板看真实徽章和发送判定，会话点进去写文案或改固定发，模板里建文案，续火花规则决定谁被自动续，定时唤醒负责到点拉起抖音；续火花设置 → 运行日志看每轮结果。
- **侧边栏顺序**：状态看板 → 模板 → 续火花设置 → 媒体明细 → 关系变化 → 工具台 → 调试。
  - **媒体明细**：先在抖音打开目标作品，回来点「采当前作品」直接后台读取（不切前台），可复制文案 / 分享链接 / 视频直链 / 音频链接；需开启 MCP 服务。
  - **关系变化**：打开抖音自动采集，或点「立即采集」直接后台采集（不切前台）；快照带编号和日期时间，可选基准快照对比；页面里可开每日自动采集。
  - **工具台**：按分组列出 81 个工具；**调试**：接口地址、宿主存活、现成 curl 示例。
- **本机接口**：抖音进程内起 `127.0.0.1:19320`，`GET /api` 列工具、`POST /api/{工具名}` 调用、`/mcp` 给 AI 客户端（电脑先 `adb forward tcp:19320 tcp:19320`）。前提：续火花设置 → MCP 服务 → 启用 MCP 服务，且抖音已打开过。AutoJs 走只读 ContentProvider `io.github.tiantong007.douyinpro.config`。

## 致谢与许可

- [yfishyon/doumcp](https://github.com/yfishyon/doumcp)：本版的工具命名与参数、部分抖音 IM 协议和表情交互参考了该项目的公开实现（Apache-2.0）。本项目与 doumcp 无隶属关系。

Apache-2.0，见 [LICENSE](LICENSE)。
""",
}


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


def mirror_readme(flavor: str) -> str:
    """商店 README：lite / full 各用专属文案（各自聚焦卖点、署名各自不同），不从源 README 派生。"""
    releases = f"https://github.com/{MIRRORS[flavor]['repo']}/releases"
    return STORE_README[flavor].replace("{RELEASES}", releases).strip("\n") + "\n"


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
    ap.add_argument("--remote", help="git remote 名，缺省 full=xposed-pro / lite=xposed")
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
