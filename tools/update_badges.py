"""用 gh 读取三仓公开统计，在指定的 badges 工作树生成首页 SVG。"""

import argparse
import re
import subprocess
from pathlib import Path

from homepage import MIRRORS, SOURCE_REPO


# 渐变起止色、描边、图标色、文字色和 18×18 图标，与首页 A 款一致。
STYLES = {
    "version": (
        "f4efff", "e9e0ff", "d1befb", "7951cb", "5b359b",
        '<path d="M2 2h7l7.5 7.5-7 7L2 9Z"/>'
        '<circle cx="5.8" cy="5.8" r="1" fill="currentColor" stroke="none"/>',
    ),
    "downloads": (
        "e2faf4", "cbf5ec", "94e3d2", "008a77", "076858",
        '<path d="M2 15.5h14M4 12V8m5 4V3m5 9V6" stroke-width="1.9"/>',
    ),
    "stars": (
        "fff9ed", "fff0d4", "f3d69d", "c08119", "895908",
        '<path d="m9 1.4 2.35 4.9 5.3.75-3.85 3.77.92 5.26L9 13.6l-4.72 2.48.92-5.26-3.85-3.77 5.3-.75Z"/>',
    ),
    "issues": (
        "f5f7fb", "eaf0f8", "ccd7e6", "4e6686", "3d526e",
        '<circle cx="9" cy="9" r="7"/><circle cx="9" cy="9" r="2" fill="currentColor" stroke="none"/>',
    ),
}


def badge(kind, value):
    start, end, edge, tone, ink, icon = STYLES[kind]
    label, label_width = {
        "version": ("", 0), "downloads": ("下载量 ", 43),
        "stars": ("Star ", 29), "issues": ("Issues ", 41),
    }[kind]
    number = value if kind == "version" else f"{value:,}"
    title = label + number
    # 左右各留 3px，配合 README 标签之间的空格。数字变长时扩展胶囊。
    width = 53 + label_width + sum(4 if c in ".," else 8 for c in number)
    return f"""<svg xmlns="http://www.w3.org/2000/svg" width="{width}" height="32" viewBox="0 0 {width} 32" role="img" aria-label="{title}">
  <title>{title}</title>
  <linearGradient id="bg" x2="1" y2=".5"><stop stop-color="#{start}"/><stop offset="1" stop-color="#{end}"/></linearGradient>
  <rect x="3.5" y=".5" width="{width - 7}" height="31" rx="15.5" fill="url(#bg)" stroke="#{edge}"/>
  <g transform="translate(14 7.5) scale(.9444)" color="#{tone}" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round">
    {icon}
  </g>
  <text x="50%" dx="11" y="20.5" text-anchor="middle" fill="#{ink}" font-family="system-ui, -apple-system, 'Segoe UI', 'PingFang SC', 'Microsoft YaHei', 'Noto Sans CJK SC', sans-serif" font-size="13" font-weight="600">{title}</text>
</svg>
"""


def api(repo, path, query, paginate=False):
    args = ["gh", "api", f"repos/{repo}{path}", "--jq", query]
    if paginate:
        args.append("--paginate")
    return subprocess.check_output(args, encoding="utf-8").strip()


def total(repo, path, query):
    pages = api(repo, path, query, paginate=True)
    return sum(int(n) for n in pages.splitlines())


def statistics():
    images = {}
    repos = {"main": SOURCE_REPO, **{key: info["repo"] for key, info in MIRRORS.items()}}
    for key, repo in repos.items():
        tag = api(repo, "/releases/latest", ".tag_name")
        # 商店可能给 Pro 的标签追加 -full，首页只显示公共版本号。
        match = re.fullmatch(r"[0-9]+-(v[0-9]+\.[0-9]+\.[0-9]+)(?:-full)?", tag)
        if not match:
            raise ValueError(f"{repo} 正式版标签不符合项目版本规则: {tag}")
        images[f"{key}_version"] = badge("version", match[1])
        downloads = total(repo, "/releases?per_page=100",
                          "[.[] | select(.draft == false) | .assets[].download_count] | add // 0")
        images[f"{key}_downloads"] = badge("downloads", downloads)

    images["stars"] = badge("stars", int(api(SOURCE_REPO, "", ".stargazers_count")))
    # 仓库的 open_issues_count 包含 PR，按公开问题列表单独计数。
    issues = total(SOURCE_REPO, "/issues?state=open&per_page=100",
                   "[.[] | select(.pull_request == null)] | length")
    images["issues"] = badge("issues", issues)
    return images


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("worktree", type=Path)
    output = parser.parse_args().worktree / "icons" / "badges"
    images = statistics()
    output.mkdir(parents=True, exist_ok=True)
    for name, svg in images.items():
        (output / f"{name}.svg").write_text(svg, encoding="utf-8", newline="\n")
