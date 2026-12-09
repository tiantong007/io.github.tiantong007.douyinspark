"""分别统计 douyinspark lite / full 两个 Xposed 商店镜像仓的下载量（只读 GitHub API）。

分账前提：LSPosed 商店按 applicationId 一包名一条目一计数，两个镜像仓天然各算各的。
主源码仓 Releases 同挂两版 apk 时其下载量是合并值，不能分版，故这里只读两个镜像仓。
"""
import json
import os
import sys
import urllib.error
import urllib.request

REPOS = [
    ("lite 续火花", "Xposed-Modules-Repo/io.github.tiantong007.douyinspark"),
    ("full 全能-MCP", "Xposed-Modules-Repo/io.github.tiantong007.douyinpro"),
]
API = "https://api.github.com/repos/{repo}/releases?per_page={n}&page={p}"


def _get(url, token):
    req = urllib.request.Request(
        url,
        headers={
            "Accept": "application/vnd.github+json",
            "User-Agent": "douyinspark-dlstat",
            **({"Authorization": "Bearer " + token} if token else {}),
        },
    )
    with urllib.request.urlopen(req, timeout=30) as resp:
        return json.load(resp)


def _releases(repo, token):
    out, page = [], 1
    while True:
        try:
            data = _get(API.format(repo=repo, n=100, p=page), token)
        except urllib.error.HTTPError as e:
            if e.code == 404:
                return None
            if e.code == 403:
                raise RuntimeError("GitHub API 限流或拒绝（配 --token/GITHUB_TOKEN 可提额）") from e
            raise
        if not data:
            break
        out.extend(data)
        if len(data) < 100:
            break
        page += 1
    return out


def main():
    token = os.environ.get("GITHUB_TOKEN")
    argv = sys.argv[1:]
    if "--token" in argv:
        i = argv.index("--token")
        token = argv[i + 1] if i + 1 < len(argv) else token

    grand = 0
    for label, repo in REPOS:
        print(f"\n== {label}  ({repo}) ==")
        try:
            rels = _releases(repo, token)
        except Exception as e:  # noqa: BLE001 - 逐仓容错，另一个仓照常统计
            print(f"  拉取失败: {e}")
            continue
        if rels is None:
            print("  仓库未建 / 404 —— 尚未发布，下载量 0")
            continue
        if not rels:
            print("  无 release")
            continue
        rows = [
            (r.get("tag_name", "?"), sum((a.get("download_count") or 0) for a in r.get("assets", [])))
            for r in rels
        ]
        total = sum(dc for _, dc in rows)
        grand += total
        print(f"  累计下载: {total}")
        for tag, dc in sorted(rows, key=lambda x: x[1], reverse=True):
            print(f"    {tag:<22} {dc}")
    print(f"\n两版合计下载: {grand}")


if __name__ == "__main__":
    main()
