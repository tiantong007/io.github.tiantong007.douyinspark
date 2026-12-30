"""三仓首页和离线手册共用版本资料。内部 flavor 与公开名称分开。"""

SOURCE_REPO = "tiantong007/io.github.tiantong007.douyinspark"
SOURCE = f"https://github.com/{SOURCE_REPO}"
PREVIEW = f"https://tiantong007.github.io/{SOURCE_REPO.split('/')[1]}/ui/index.html"
RAW = f"https://raw.githubusercontent.com/{SOURCE_REPO}/main"
STATS = f"https://raw.githubusercontent.com/{SOURCE_REPO}/badges/icons/badges"

MIRRORS = {
    "lite": {
        "repo": "Xposed-Modules-Repo/io.github.tiantong007.douyinspark",
        "remote": "xposed",
        "stage": "mirror_repo_lite",
        "apk": "douyinspark.apk",
        "edition": "Lite",
        "name": "抖音续火花cc",
        "feature": "自动续火花",
        "detail": "会话名单、文案模板、定时唤醒与补发",
    },
    "full": {
        "repo": "Xposed-Modules-Repo/io.github.tiantong007.douyinpro",
        "remote": "xposed-pro",
        "stage": "mirror_repo_full",
        "apk": "douyinpro.apk",
        "edition": "Pro",
        "name": "抖音procc",
        "feature": "包含 Lite 全部功能",
        "detail": "另有精灵、媒体明细、关系变化和工具台",
    },
}


def statistics(store):
    # 统计图由主仓工作流单独更新，商店仍只发布五个文件。
    repo = MIRRORS[store]["repo"] if store else SOURCE_REPO
    key = store or "main"
    latest = f"https://github.com/{repo}/releases/latest"
    badges = [
        (latest, f"{key}_version", "最新版本"),
        (latest, f"{key}_downloads", "本仓附件总下载量"),
        (f"{SOURCE}/stargazers", "stars", "主仓 Star"),
        (f"{SOURCE}/issues", "issues", "主仓未关闭的问题"),
    ]
    lines = [
        '<p align="center">',
        f'  <a href="{SOURCE}"><img src="{RAW}/icons/badges/repository.svg" height="32" alt="仓库地址"></a>',
    ]
    for href, image, alt in badges:
        lines.append(f'  <a href="{href}"><img src="{STATS}/{image}.svg" height="32" alt="{alt}"></a>')
    return "\n".join(lines + ["</p>"])


def selection(store=None):
    icons = f"{RAW}/icons/badges" if store else "icons/badges"

    # 只指定宽度，让 SVG 自身保持 32px 高。窄列隐藏图标以保留文字。
    def button(image, alt, href):
        return (f'<a href="{href}"><img src="{icons}/{image}.svg" '
                f'width="78" alt="{alt}"></a>')

    lines = [
        statistics(store), "",
        "| 版本 | 应用名称 | 主要功能 | 操作 |",
        "|:---:|---|---|:---:|",
    ]
    for flavor, info in MIRRORS.items():
        edition, apk = info["edition"], info["apk"]
        project = f"https://github.com/{info['repo']}"
        # 商店只发布自己的包，另一版沿用主仓的下载地址。
        download = f"{project if flavor == store else SOURCE}/releases/latest/download/{apk}"
        badge = button(flavor, edition, project)
        preview = button("preview", f"预览 {edition}", f"{PREVIEW}?mode={flavor}")
        action = button(f"{flavor}_apk", f"下载 {apk}", download)
        lines.append(f"| {badge} | **{info['name']}** | {info['feature']}<br>{info['detail']} "
                     f"| {preview} {action} |")
    return "\n".join(lines)
