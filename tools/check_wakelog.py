#!/usr/bin/env python3
"""wakeLog 格式门禁：守住「超时轮必须留下宿主侧原因」这条取证不变量。

决策记录：
- 12-12 00:01 那轮 0 点失败，排障时只能靠 `logcat -b events` 反推：WakeLog 只记
  通道与结果，宿主侧为什么没续（IM 未就绪 / 进程被冻结）一条都没留。第 7 段 note
  就是为这次取证缺口加的，所以必须有门禁守着它不被写漏。
- 字段数按历史演化分段接受（2/3/6/7 段），不是只认当前格式：真机 86 行里 56 行
  还是 3 段老格式，按「必须 7 段」写门禁会整片误报，把真问题淹掉。
- 只对「超时」要求 note。「启动失败」时宿主压根没起来，此处的 hostNote 是上一轮
  残留，写进去只会误导下一次排障。
- 只校验格式不变量，不校验业务结果：结果好坏要靠真机一晚一晚攒，门禁管不了。

用法：
    python tools/check_wakelog.py --self-test
    python tools/check_wakelog.py <wakeLog 文本文件>
"""

import sys
from pathlib import Path

if sys.stdout.encoding and sys.stdout.encoding.lower() not in ("utf-8", "utf8"):
    sys.stdout.reconfigure(encoding="utf-8")

SEP = "|"
FIELDS = 7
LEGACY_WIDTHS = {2, 3, 6, 7}
METHODS = {"ONLINE", "PRELOAD", "LAUNCHER", "MONKEY", "FAILED"}
NOTE_REQUIRED_PREFIX = "超时"


def parse(text):
    rows = []
    for idx, line in enumerate(text.splitlines(), 1):
        if not line.strip():
            continue
        rows.append((idx, line.split(SEP)))
    return rows


def validate(text):
    errors = []
    for idx, parts in parse(text):
        where = f"第 {idx} 行"
        if len(parts) not in LEGACY_WIDTHS:
            errors.append(f"{where} 字段数 {len(parts)}，应为 {sorted(LEGACY_WIDTHS)} 之一（写入端分段错乱）")
            continue
        if not parts[0].strip().isdigit():
            errors.append(f"{where} 时间戳不可解析：{parts[0]!r}")
        method = parts[1].strip()
        if method not in METHODS:
            errors.append(f"{where} 通道非法：{method!r}，应为 {sorted(METHODS)}")
        outcome = parts[5].strip() if len(parts) > 5 else ""
        if outcome.startswith(NOTE_REQUIRED_PREFIX):
            if len(parts) < FIELDS:
                errors.append(f"{where} 超时轮缺 note 段：{outcome}（下次排障又只剩结果没有原因）")
            elif not parts[6].strip():
                errors.append(f"{where} 超时轮的 note 为空：{outcome}")
    return errors


OK_TIMEOUT = (
    "1797004881415|MONKEY|定时闹钟|root·monkey 冷启动（拉界面，先杀旧进程）"
    "|provider 预载 3 次均失败：NullPointerException|超时：等了 580 秒没记账（已升级冷启动）"
    "|hostNote=12-12 10:39:54 探测 IM 未就绪，本次跳过"
)
OK_DONE = "1796918401863|PRELOAD|定时闹钟|root·provider 静默预载（不拉界面）||完成：54 秒内记账"
OK_LEGACY = "1796745676817|MONKEY|定时闹钟"

CASES = [
    ("超时轮带 note 应通过", OK_TIMEOUT, 0),
    ("已收尾的 6 段应通过", OK_DONE, 0),
    ("3 段老格式应通过", OK_LEGACY, 0),
    ("超时轮被截成 6 段应报错", SEP.join(OK_TIMEOUT.split(SEP)[:6]), 1),
    ("超时轮 note 为空应报错", OK_TIMEOUT.rsplit(SEP, 1)[0] + SEP, 1),
    ("通道名非法应报错", OK_LEGACY.replace("MONKEY", "MONKEYX"), 1),
    ("5 段这种历史里不存在的宽度应报错", SEP.join(OK_DONE.split(SEP)[:5]), 1),
]


def self_test():
    bad = 0
    for title, text, expect_error in CASES:
        errors = validate(text)
        got = 1 if errors else 0
        if got == expect_error:
            print(f"PASS  {title}（错误 {len(errors)} 条，期望{'有' if expect_error else '无'}）")
        else:
            bad += 1
            print(f"FAIL  {title}：期望{'有' if expect_error else '无'}错误，实得 {errors}")
    if bad:
        print(f"\n自证失败：{bad} 个用例不符合预期")
        return 1
    print(f"\n自证通过：{len(CASES)} 个用例（正例 {sum(1 for c in CASES if c[2] == 0)} / 负例 {sum(1 for c in CASES if c[2] == 1)}）")
    return 0


def main(argv):
    if "--self-test" in argv or len(argv) == 1:
        return self_test()
    path = Path(argv[1])
    if not path.is_file():
        print(f"FAIL  {path} 不存在")
        return 1
    errors = validate(path.read_text(encoding="utf-8"))
    for e in errors:
        print(f"FAIL  {e}")
    if errors:
        return 1
    print(f"PASS  {path} 格式不变量全部成立")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
