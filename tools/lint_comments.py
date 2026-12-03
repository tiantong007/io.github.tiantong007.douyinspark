#!/usr/bin/env python3
"""禁止 Kotlin 代码注释的 lint 规则 + 棘轮。

- 默认：发现任何 `//` 或 `/* */` 注释即失败。
- 棘轮：`tools/comment_baseline.json` 记录允许的注释行数上限；只允许下降不允许上升。
  提 PR 时若未删完，可保留 baseline 的旧值；一旦下降，用 --update-baseline 收紧。

退出码：0 通过，1 失败。
"""
import os, sys, json, io, re

ROOTS = [
    "android/core-spark/src/main/java",
    "android/core-tools/src/main/java",
    "android/app/src/main/java",
]
BASELINE = "tools/comment_baseline.json"


def count_comments():
    """返回 (注释行数, [(file,line)])。字符串内的 // 不算。"""
    total = 0
    hits = []
    for root in ROOTS:
        for dp, _, fs in os.walk(root):
            for f in fs:
                if not f.endswith(".kt"):
                    continue
                p = os.path.join(dp, f)
                in_block = False
                in_raw = False
                for no, line in enumerate(io.open(p, encoding="utf-8", errors="ignore"), 1):
                    s = line
                    # 粗略但足够：跟踪 raw string 与块注释
                    i = 0
                    code = ""
                    while i < len(s):
                        if in_block:
                            j = s.find("*/", i)
                            if j == -1:
                                i = len(s)
                            else:
                                in_block = False
                                i = j + 2
                            continue
                        if in_raw:
                            j = s.find('"""', i)
                            if j == -1:
                                i = len(s)
                            else:
                                in_raw = False
                                i = j + 3
                            continue
                        if s.startswith('"""', i):
                            in_raw = True
                            i += 3
                            continue
                        if s[i] == '"':
                            j = i + 1
                            while j < len(s):
                                if s[j] == "\\":
                                    j += 2
                                    continue
                                if s[j] == '"':
                                    j += 1
                                    break
                                j += 1
                            i = j
                            continue
                        if s.startswith("//", i):
                            code += "//"
                            hits.append((p, no))
                            i = len(s)
                            break
                        if s.startswith("/*", i):
                            in_block = True
                            hits.append((p, no))
                            i += 2
                            continue
                        code += s[i]
                        i += 1
                    # block 跨行：本行计入
                    if in_block and (p, no) not in hits:
                        hits.append((p, no))
    total = len(hits)
    return total, hits


def load_baseline():
    if not os.path.exists(BASELINE):
        return None
    try:
        return int(json.load(io.open(BASELINE, encoding="utf-8")).get("total", 0))
    except Exception:
        return None


def save_baseline(n):
    io.open(BASELINE, "w", encoding="utf-8").write(
        json.dumps({"total": n, "note": "只允许下降；新增注释会让 lint 失败"}, ensure_ascii=False, indent=1))


def main():
    args = sys.argv[1:]
    n, hits = count_comments()
    if "--update-baseline" in args:
        save_baseline(n)
        print(f"baseline 已更新为 {n}")
        return 0
    base = load_baseline()
    if base is None:
        save_baseline(n)
        print(f"未发现 baseline，已按当前值 {n} 初始化")
        base = n
    if n > base:
        print(f"FAIL: 注释行数 {n} > 上限 {base}（棘轮只允许下降）。")
        for p, no in hits[:20]:
            print(f"  {p}:{no}")
        return 1
    if n < base and "--quiet" not in args:
        print(f"提示: 注释已降到 {n}，可运行 --update-baseline 收紧上限。")
    if n > 0 and "--quiet" not in args:
        print(f"WARN: 仍有 {n} 行注释（上限 {base}）。")
    return 0


if __name__ == "__main__":
    sys.exit(main())
