#!/usr/bin/env python3
"""pre-push 护栏：镜像仓库只许发行文件，主仓库 main 不许覆盖。

决策记录：
- 只看「要推的那棵树」，不看工作区：pre-push 时工作区可能已经脏了，
  判断依据必须是即将落到远端的对象。
- 镜像仓库是别人的组织仓库，一次误推就是公开事故，因此这里默认拒绝
  任何不在白名单里的根路径，而不是只警告。
"""

import subprocess
import sys

if sys.stderr.encoding and sys.stderr.encoding.lower() not in ("utf-8", "utf8"):
    sys.stderr.reconfigure(encoding="utf-8")

MIRROR_MARK = "Xposed-Modules-Repo/"
MAIN_MARK = "tiantong007/io.github.tiantong007.douyinspark"
MIRROR_FILES = {"LICENSE", "NOTICE", "README.md", "SUMMARY", "SOURCE_URL"}
ZERO = "0" * 40


def git(*args, check=False):
    p = subprocess.run(["git", *args], capture_output=True, text=True, encoding="utf-8")
    if check and p.returncode != 0:
        raise SystemExit(p.stderr.strip())
    return p


def root_files(sha):
    p = git("ls-tree", "--name-only", sha)
    return {ln.strip() for ln in p.stdout.splitlines() if ln.strip()}


def is_ancestor(old, new):
    if old == ZERO:
        return True
    return git("merge-base", "--is-ancestor", old, new).returncode == 0


def main():
    remote = sys.argv[1] if len(sys.argv) > 1 else ""
    url = sys.argv[2] if len(sys.argv) > 2 else ""
    lines = [ln.split() for ln in sys.stdin.read().splitlines() if ln.strip()]

    errors = []
    for parts in lines:
        if len(parts) != 4:
            continue
        local_ref, local_sha, remote_ref, remote_sha = parts

        if MIRROR_MARK in url:
            if remote_ref != "refs/heads/main":
                errors.append(f"镜像仓库只允许推 main，拒绝 {remote_ref}")
                continue
            if local_sha == ZERO:
                errors.append("镜像仓库不允许删除 main")
                continue
            files = root_files(local_sha)
            extra = files - MIRROR_FILES
            missing = MIRROR_FILES - files
            if extra or missing:
                errors.append(f"镜像树根不符：多出 {sorted(extra)}，缺少 {sorted(missing)}")
            else:
                print(f"pre-push: 镜像 {local_sha[:7]} 根目录 {len(files)} 个发行文件，通过", file=sys.stderr)

        elif MAIN_MARK in url and remote_ref == "refs/heads/main":
            if not is_ancestor(remote_sha, local_sha):
                errors.append(f"主仓库 main 非快进（远端 {remote_sha[:7]} 不在 {local_sha[:7]} 祖先链上），先 pull --rebase")

    if errors:
        sys.stderr.write("\n".join("pre-push 拒绝：" + e for e in errors) + "\n")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
