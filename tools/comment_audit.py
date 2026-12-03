#!/usr/bin/env python3
"""扫描 / 导出 / 删除 Kotlin 注释。

用法:
  python tools/comment_audit.py report           # 打印统计 + 分类样本
  python tools/comment_audit.py export out.json  # 导出每条注释（含分类）
  python tools/comment_audit.py adr docs/adr/0001-代码注释决策记录.md
  python tools/comment_audit.py apply            # 删除所有注释（含 KDoc）
  python tools/comment_audit.py count            # 只输出总注释行数（给棘轮用）
"""
import os, re, sys, json, io

ROOTS = [
    "android/core-spark/src/main/java",
    "android/core-tools/src/main/java",
    "android/app/src/main/java",
]

DECISION_PAT = re.compile(
    r"(因为|由于|否则|必须|不能|不要|注意|原因|避免|兼容|坑|workaround|why|because|"
    r"trade-?off|决定|选择|特意|故意|只能|务必|重要|前提|约束|hotfix|绕开|workaround)",
    re.I,
)
STALE_PAT = re.compile(r"(TODO|FIXME|XXX|临时|暂时|以前|之前|旧版|待删|legacy|deprecated|即将废弃)", re.I)


def iter_files():
    for root in ROOTS:
        for dp, _, fs in os.walk(root):
            for f in fs:
                if f.endswith(".kt"):
                    yield os.path.join(dp, f)


def strip_comments(text):
    """返回 (new_text, comments, comment_line_count)。字符串内的 // 不会被误删。"""
    n = len(text)
    i = 0
    line = 1
    out = []
    comments = []  # (start_line, end_line, text)
    cstart = None
    cbuf = []

    def flush():
        nonlocal cstart, cbuf
        if cstart is not None:
            comments.append((cstart, line, "".join(cbuf).strip()))
            cstart = None
            cbuf = []

    while i < n:
        c = text[i]
        if c == "\n":
            line += 1
            out.append(c)
            i += 1
            continue
        # 逐字符状态判断
        if text.startswith('"""', i):
            # raw string
            j = text.find('"""', i + 3)
            if j == -1:
                out.append(text[i:]); break
            seg = text[i:j + 3]
            out.append(seg)
            line += seg.count("\n")
            i = j + 3
            continue
        if c == '"':
            j = i + 1
            while j < n:
                if text[j] == "\\":
                    j += 2; continue
                if text[j] == '"':
                    j += 1; break
                if text[j] == "\n":
                    break
                j += 1
            seg = text[i:j]
            out.append(seg); line += seg.count("\n"); i = j; continue
        if c == "'":
            j = i + 1
            while j < n:
                if text[j] == "\\":
                    j += 2; continue
                if text[j] == "'":
                    j += 1; break
                j += 1
            seg = text[i:j]; out.append(seg); i = j; continue
        if text.startswith("//", i):
            j = text.find("\n", i)
            if j == -1:
                j = n
            if cstart is None:
                cstart = line
            cbuf.append(text[i:j])
            # 保留换行（由外层补）
            i = j
            flush()
            continue
        if text.startswith("/*", i):
            j = text.find("*/", i + 2)
            if j == -1:
                j = n
            else:
                j += 2
            if cstart is None:
                cstart = line
            seg = text[i:j]
            cbuf.append(seg)
            line += seg.count("\n")
            i = j
            flush()
            continue
        out.append(c)
        i += 1
    flush()
    return "".join(out), comments


def clean_text(new_text):
    # 删除纯注释行留下的空白行：连续空白压成一个，行尾空格去掉
    lines = [l.rstrip() for l in new_text.split("\n")]
    res = []
    blank = 0
    for l in lines:
        if l.strip() == "":
            blank += 1
            if blank <= 1:
                res.append("")
        else:
            blank = 0
            res.append(l)
    return "\n".join(res)


def classify(c):
    t = c[2]
    if DECISION_PAT.search(t):
        return "决策记录"
    if STALE_PAT.search(t):
        return "过时"
    if len(t) > 80 and re.search(r"(这里|此处|我们|需要|确保)", t):
        return "借口式注释"
    return "赘述"


def collect():
    data = []
    for f in iter_files():
        text = io.open(f, encoding="utf-8", errors="ignore").read()
        _, comments = strip_comments(text)
        for s, e, t in comments:
            data.append({"file": f, "start": s, "end": e, "text": t, "kind": classify((s, e, t))})
    return data


def cmd_report():
    data = collect()
    from collections import Counter
    c = Counter(d["kind"] for d in data)
    files = Counter(d["file"] for d in data)
    print("注释块总数:", len(data))
    for k, v in c.most_common():
        print(f"  {k}: {v}")
    lines = sum(d["end"] - d["start"] + 1 for d in data)
    print("注释总行数(含块内):", lines)
    print("文件数:", len(files))
    print("\n决策记录样本:")
    for d in [x for x in data if x["kind"] == "决策记录"][:15]:
        print(f"  {d['file']}:{d['start']}  {d['text'][:80]}")
    print("\n借口式样本:")
    for d in [x for x in data if x["kind"] == "借口式注释"][:10]:
        print(f"  {d['file']}:{d['start']}  {d['text'][:80]}")


def cmd_export(path):
    data = collect()
    io.open(path, "w", encoding="utf-8").write(json.dumps(data, ensure_ascii=False, indent=1))
    print("exported", len(data), "->", path)


def cmd_adr(path):
    data = [d for d in collect() if d["kind"] == "决策记录"]
    os.makedirs(os.path.dirname(path), exist_ok=True)
    buf = ["# ADR 0001 · 代码中的决策记录", "",
           "> 由 `tools/comment_audit.py adr` 自动抽取。这些注释解释「为什么这样写」，",
           "> 属于不可从代码直接看出的决策，故从源码移出、集中记录；源码内不再保留注释。", ""]
    # 相同文本合并（例如复制到多个 bridge 文件的同一段说明）
    groups = {}
    for d in data:
        key = " ".join(d["text"].split())
        groups.setdefault(key, []).append(d)
    buf.append(f"共 {len(groups)} 条唯一决策（原始 {len(data)} 处，已去重）。")
    buf.append("")
    for i, (key, ds) in enumerate(sorted(groups.items(), key=lambda kv: kv[1][0]["file"]), 1):
        locs = "、".join(f"`{d['file'].split('/')[-1]}:{d['start']}`" for d in ds)
        buf.append(f"### {i}. {key[:120]}")
        buf.append("")
        buf.append(f"位置：{locs}")
        buf.append("")
        buf.append("```")
        buf.append(ds[0]["text"])
        buf.append("```")
        buf.append("")
    io.open(path, "w", encoding="utf-8").write("\n".join(buf))
    print("ADR written", path, "entries=", len(data))


def cmd_apply():
    changed = 0
    removed = 0
    for f in iter_files():
        text = io.open(f, encoding="utf-8", errors="ignore").read()
        new, comments = strip_comments(text)
        if not comments:
            continue
        new = clean_text(new)
        if new != text:
            io.open(f, "w", encoding="utf-8", newline="\n").write(new)
            changed += 1
            removed += sum(c[1] - c[0] + 1 for c in comments)
    print(f"文件改动 {changed}，删除注释行约 {removed}")


def cmd_count():
    data = collect()
    print(sum(d["end"] - d["start"] + 1 for d in data))


if __name__ == "__main__":
    cmd = sys.argv[1] if len(sys.argv) > 1 else "report"
    if cmd == "report": cmd_report()
    elif cmd == "export": cmd_export(sys.argv[2])
    elif cmd == "adr": cmd_adr(sys.argv[2])
    elif cmd == "apply": cmd_apply()
    elif cmd == "count": cmd_count()
    else: print(__doc__)
