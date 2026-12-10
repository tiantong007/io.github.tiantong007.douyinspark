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
  <a href="https://tiantong007.github.io/io.github.tiantong007.douyinspark/ui/index.html"><img src="https://raw.githubusercontent.com/tiantong007/io.github.tiantong007.douyinspark/main/docs/ui/preview-status.png" width="360" alt="状态看板"></a>
  <a href="https://tiantong007.github.io/io.github.tiantong007.douyinspark/ui/index.html"><img src="https://raw.githubusercontent.com/tiantong007/io.github.tiantong007.douyinspark/main/docs/ui/preview-drawer.png" width="360" alt="侧边栏"></a>
</p>

<p align="center"><sub>状态看板 · 侧边栏（点图进入可点原型）</sub></p>

抖音「自动续火花」LSPosed 模块 · **简版（lite，只续火花）**。给抖音判定今天还没互动的会话，自动发一条你自己写的私信，每会话每天最多一条。

> **关于本版本**：简版 **lite**（仅续火花），独立包名 `io.github.tiantong007.douyinspark`，可与全功能版同时安装；同时安装时简版会自动让位给全功能版、不重复发送。需要工具层请装全功能版（另一商店条目）。

**下载**：见本仓库 [Releases]({RELEASES})。

## 它能做什么

- **自动续火花**：五档分类（全部 / 已燃 / 待互动 / 待发 / 无火花）；第二行发送名单（自动发送 / 不发送）。
- **真实状态驱动**：徽章永远显示抖音真实状态（已燃 / 待发 / 待互动 / N 天后消失 / 重燃中 / 无火花），规则只决定「谁被自动续」，绝不改写真实状态。
- **可自定义规则**：续待发 / 续待重燃 / 待重燃门槛 / 火花最少天数 / 群聊续火花 / 允许发送时段 / 发送间隔 / 失败上限 / 单条超时。
- **定时唤醒**：每天到点拉起抖音，发完关掉。默认「自动」：有 root 就先直接启动界面，失败再回退抖音 provider 拉起后台进程；「仅 root」失败即报错、不回退；「仅免 root」只走 provider（需抖音「自启动」为允许）。15 分钟 JobScheduler 兜底。
- **唤醒权限自检**：设置页逐项检测精确闹钟、电池优化、本应用自启动、抖音自启动，每行可直达系统页；「测试唤醒」立即跑一次并显示走的是 root 还是免 root 通道。
- **执行与补发 / 模板 / 零联网**：任务跑完可回原应用 / 关抖音 / 留抖音，运行期静音；内置 2 个模板、支持继承与克隆；**不申请 INTERNET 权限**，头像表情由抖音进程取好推过来。

## 安装

1. 装本 APK。
2. LSPosed 里启用，勾作用域「抖音」。
3. **强制停止抖音再打开**。
4. 打开模块 App 一次，看「设置 → 运行日志」有内容即接通。
5. 设置 → 定时唤醒 → 唤醒权限：确认「精确闹钟 / 电池不限制 / 本应用自启动 / 抖音自启动」四项都开启，点「测试唤醒」提示「已拉起抖音」即通。

## 致谢

- [yfishyon/doumcp](https://github.com/yfishyon/doumcp)：本项目的部分抖音 IM 协议与表情交互参考了该项目的公开实现（Apache-2.0）。本项目与 doumcp 无隶属关系。
- [WorldMargin/SparkFlame](https://github.com/WorldMargin/SparkFlame)：本项目 v1.5.x 阶段基于该项目（Apache-2.0）二次开发，后续调度与注入层已重写。感谢其早期工作。

## 许可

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
  <a href="https://tiantong007.github.io/io.github.tiantong007.douyinspark/ui/index-b.html"><img src="https://raw.githubusercontent.com/tiantong007/io.github.tiantong007.douyinspark/main/docs/ui/preview-status.png" width="360" alt="状态看板"></a>
  <a href="https://tiantong007.github.io/io.github.tiantong007.douyinspark/ui/index-b.html"><img src="https://raw.githubusercontent.com/tiantong007/io.github.tiantong007.douyinspark/main/docs/ui/preview-drawer-b.png" width="360" alt="侧边栏"></a>
</p>

<p align="center"><sub>状态看板 · 侧边栏（点图进入可点原型）</sub></p>

抖音「自动续火花 + Pro 工具层」LSPosed 模块 · **全功能版（full）**。一套代码的 Pro 形态：在续火花之外，额外提供 81 个抖音工具与本机 REST / MCP 接口。

> **关于本版本**：全功能版 **full**（含工具层），独立包名 `io.github.tiantong007.douyinpro`，可与简版同时安装；同时安装时全功能版优先、简版自动让位。只需要续火花可装简版（另一商店条目）。

**下载**：见本仓库 [Releases]({RELEASES})。

## 它能做什么

- **自动续火花**：给抖音判定今天还没互动的会话，自动发一条你自己写的私信，每会话每天最多一条；五档分类（全部 / 已燃 / 待互动 / 待发 / 无火花）+ 发送名单。
- **真实状态驱动**：徽章永远显示抖音真实状态，规则只决定「谁被自动续」，绝不改写真实状态。
- **定时唤醒**：每天到点拉起抖音，发完关掉；自动 / 仅 root / 仅免 root 三种通道，失败可回退；15 分钟 JobScheduler 兜底。

## Pro 功能（本版独有）

- **81 个抖音工具**：私信 / 账号 / 视频 / 搜索 / 评论 / 互动 / 发布 / 数据库 / 通知 / 系统 / 逆向调试。
- **本机 HTTP 接口**：抖音进程内起 `127.0.0.1:19320` —— `GET /api` 列表、`POST /api/{工具名}` 调用、`/mcp` 给 AI 客户端。
- **App 内工具台 / 调试页**：工具台按分组列出全部工具；调试页显示接口地址、宿主存活、工具数、curl 示例。
- **AutoJs 只读接口**：ContentProvider `io.github.tiantong007.douyinpro.config`，供外部脚本只读取数。

## 安装

1. 装本 APK。
2. LSPosed 里启用，勾作用域「抖音」。
3. **强制停止抖音再打开**。
4. 打开模块 App 一次，看「设置 → 运行日志」有内容即接通。
5. 设置 → 定时唤醒 → 唤醒权限：四项确认开启，点「测试唤醒」提示「已拉起抖音」即通。

## 致谢

- [yfishyon/doumcp](https://github.com/yfishyon/doumcp)：本版的工具命名与参数、部分抖音 IM 协议和表情交互参考了该项目的公开实现（Apache-2.0）。本项目与 doumcp 无隶属关系。

## 许可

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
