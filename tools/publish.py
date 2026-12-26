#!/usr/bin/env python3
"""单一发布入口：版本真源 -> 双仓 Release -> 回读自检。

决策记录：
- 仓库地址写成常量而不是参数：发错仓库的唯一原因就是「这次手输的地址不对」，
  去掉这个输入口比写文档提醒有效。
- 幂等而非重建：Release 已存在时只补/覆盖附件，避免删了重建导致下载链接失效。
- 发完必须回读：gh 返回 0 只说明请求被接受，不说明附件在。断言 tag、附件名、
  字节数、镜像根目录文件清单，任一不符就非零退出。
- 两个商店条目（路线 B）：full / lite 各配不同 applicationId，各推一个镜像仓，
  各仓只收本 flavor 的 APK；自检对每个镜像仓断言「恰好一个 APK」。
"""

import argparse
import hashlib
import json
import re
import subprocess
import sys
from pathlib import Path

if sys.stdout.encoding and sys.stdout.encoding.lower() not in ("utf-8", "utf8"):
    sys.stdout.reconfigure(encoding="utf-8")

ROOT = Path(__file__).resolve().parent.parent
GRADLE = ROOT / "android" / "app" / "build.gradle.kts"
RELEASE_DIR = ROOT / "release"

REPO_MAIN = "tiantong007/io.github.tiantong007.douyinspark"
REPO_MIRROR_FULL = "Xposed-Modules-Repo/io.github.tiantong007.douyinpro"
REPO_MIRROR_LITE = "Xposed-Modules-Repo/io.github.tiantong007.douyinspark"
MIRROR_FILES = {"LICENSE", "NOTICE", "README.md", "SUMMARY", "SOURCE_URL"}

LITE = "douyinspark.apk"
FULL = "douyinpro.apk"
CHECKSUMS = "SHA256SUMS"


def run(args, check=True, cwd=ROOT):
    p = subprocess.run([str(a) for a in args], cwd=str(cwd), capture_output=True, text=True, encoding="utf-8")
    if check and p.returncode != 0:
        sys.stderr.write((p.stdout or "") + (p.stderr or ""))
        raise SystemExit(f"命令失败：{' '.join(str(a) for a in args)}")
    return p


def gh(*args, check=True):
    return run(["gh", *args], check=check)


def gh_json(*args):
    p = gh(*args)
    return json.loads(p.stdout)


def read_version():
    text = GRADLE.read_text(encoding="utf-8")
    code = re.search(r"sparkCode\s*=\s*(\d+)", text) or re.search(r"versionCode\s*=\s*(\d+)", text)
    name = re.search(r'sparkName\s*=\s*"([^"]+)"', text) or re.search(r'versionName\s*=\s*"([^"]+)"', text)
    if not code or not name:
        raise SystemExit("android/app/build.gradle.kts 缺少 sparkCode / sparkName")
    return int(code.group(1)), name.group(1)


def tag_name():
    code, name = read_version()
    return code, name, f"{code}-{name}"


def sha256(path):
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def require_clean_tree():
    p = run(["git", "status", "--porcelain"], check=False)
    dirty = [ln for ln in p.stdout.splitlines() if ln.strip() and not ln[3:].startswith("release/")]
    if dirty:
        raise SystemExit("工作区不干净，先提交：\n" + "\n".join(dirty))


def require_local_tag(tag):
    p = run(["git", "rev-parse", "-q", "--verify", f"refs/tags/{tag}"], check=False)
    if p.returncode != 0:
        raise SystemExit(f"本地没有 tag {tag}，先 git tag -a {tag} -m '{tag}'")
    head = run(["git", "rev-parse", "HEAD"]).stdout.strip()
    tagged = run(["git", "rev-list", "-n", "1", tag]).stdout.strip()
    ancestor = run(["git", "merge-base", "--is-ancestor", tagged, head], check=False)
    if ancestor.returncode != 0:
        raise SystemExit(f"tag {tag} 不是 HEAD 的祖先（{tagged[:7]} 不在 {head[:7]} 的历史中）")


def require_pushed(tag):
    p = run(["git", "ls-remote", "--tags", "origin", f"refs/tags/{tag}"], check=False)
    if not p.stdout.strip():
        raise SystemExit(f"tag {tag} 还没推到 origin")


def require_main_contains_tag(tag):
    run(["git", "fetch", "-q", "origin", "main"], check=False)
    tagc = run(["git", "rev-list", "-n", "1", tag]).stdout.strip()
    p = run(["git", "merge-base", "--is-ancestor", tagc, "refs/remotes/origin/main"], check=False)
    if p.returncode != 0:
        raise SystemExit(f"tag {tag}（{tagc[:7]}）不在 origin/main 上，先 git push origin main")


def write_checksums(files):
    lines = [f"{sha256(RELEASE_DIR / f)}  {f}" for f in files]
    out = RELEASE_DIR / CHECKSUMS
    out.write_text("\n".join(lines) + "\n", encoding="utf-8", newline="\n")
    return out


def release_state(repo, tag):
    p = gh("release", "view", tag, "--repo", repo, "--json", "assets,tagName", check=False)
    if p.returncode != 0:
        return None
    return json.loads(p.stdout)


def publish_release(repo, tag, title, notes, files):
    state = release_state(repo, tag)
    if state is None:
        gh("release", "create", tag, *[str(f) for f in files],
           "--repo", repo, "--title", title, "--notes-file", str(notes))
        print(f"  新建 {repo} {tag}")
    else:
        gh("release", "upload", tag, *[str(f) for f in files], "--repo", repo, "--clobber")
        print(f"  已存在，覆盖附件 {repo} {tag}")


def verify_release(repo, tag, expect):
    state = release_state(repo, tag)
    if state is None:
        raise SystemExit(f"自检失败：{repo} 看不到 {tag}")
    got = {a["name"]: a["size"] for a in state["assets"]}
    want = {name: (RELEASE_DIR / name).stat().st_size for name in expect}
    if set(got) != set(want):
        raise SystemExit(f"自检失败：{repo} 附件为 {sorted(got)}，应为 {sorted(want)}")
    for name, size in want.items():
        if got[name] != size:
            raise SystemExit(f"自检失败：{repo} {name} 字节数 {got[name]} != 本地 {size}")
    print(f"  {repo} 附件校验通过：{sorted(got)}")


def verify_mirror(repo):
    p = gh("api", f"repos/{repo}/contents", "--jq", ".[].name", check=False)
    if p.returncode != 0:
        raise SystemExit(f"自检失败：读不到 {repo} 根目录")
    got = {ln.strip() for ln in p.stdout.splitlines() if ln.strip()}
    if got != MIRROR_FILES:
        raise SystemExit(f"自检失败：{repo} 镜像根目录为 {sorted(got)}，应为 {sorted(MIRROR_FILES)}")
    print(f"  镜像根目录校验通过：{repo} {sorted(got)}")


def cmd_check(_args):
    p = run([sys.executable, str(ROOT / "tools" / "verify.py"), "--stage", "release"], check=False)
    sys.stdout.write(p.stdout)
    if p.returncode != 0:
        raise SystemExit(1)


def cmd_publish(args):
    code, name, tag = tag_name()
    cmd_check(args)
    require_clean_tree()
    require_local_tag(tag)
    require_pushed(tag)
    require_main_contains_tag(tag)

    notes = Path(args.notes) if args.notes else ROOT / ".tmp" / "release-notes.md"
    if not notes.is_file():
        raise SystemExit(f"缺少发布说明：{notes}（用 --notes 指定）")

    lite = RELEASE_DIR / LITE
    full = RELEASE_DIR / FULL
    sums = write_checksums([LITE, FULL])
    title = f"{name}（{code}）"

    if args.dry_run:
        print(f"dry-run：{tag}｜origin<-{LITE},{FULL},{CHECKSUMS}"
              f"｜full→{REPO_MIRROR_FULL}｜lite→{REPO_MIRROR_LITE}")
        return

    if not args.skip_mirror:
        run([sys.executable, str(ROOT / "tools" / "sync-mirror.py"), "--flavor", "full"])
        run([sys.executable, str(ROOT / "tools" / "sync-mirror.py"), "--flavor", "lite"])
        verify_mirror(REPO_MIRROR_FULL)
        verify_mirror(REPO_MIRROR_LITE)

    publish_release(REPO_MAIN, tag, title, notes, [lite, full, sums])
    publish_release(REPO_MIRROR_FULL, tag, title, notes, [full])
    publish_release(REPO_MIRROR_LITE, tag, title, notes, [lite])

    print("回读自检：")
    verify_release(REPO_MAIN, tag, [LITE, FULL, CHECKSUMS])
    verify_release(REPO_MIRROR_FULL, tag, [FULL])
    verify_release(REPO_MIRROR_LITE, tag, [LITE])
    print(f"PASS {tag} 已发布到 {REPO_MAIN} + 镜像 full/lite 两仓")


def cmd_install_hooks(_args):
    run(["git", "config", "core.hooksPath", "tools/git-hooks"])
    print("已启用 tools/git-hooks（pre-push 护栏）")


def main():
    ap = argparse.ArgumentParser(description="发版单一入口")
    sub = ap.add_subparsers(dest="cmd", required=True)
    sub.add_parser("check", help="只做本地一致性校验").set_defaults(func=cmd_check)
    p = sub.add_parser("publish", help="镜像同步 + 双仓 Release + 自检")
    p.add_argument("--notes", help="发布说明文件，缺省 .tmp/release-notes.md")
    p.add_argument("--skip-mirror", action="store_true")
    p.add_argument("--dry-run", action="store_true")
    p.set_defaults(func=cmd_publish)
    sub.add_parser("install-hooks", help="启用 pre-push 护栏").set_defaults(func=cmd_install_hooks)
    args = ap.parse_args()
    args.func(args)


if __name__ == "__main__":
    main()
