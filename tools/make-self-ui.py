#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""由 docs/ui/index.html（原版）生成 docs/ui/index-b.html（MCP 版）。

规则：原版 index.html 永远只保留原版内容；MCP 版 = 原版 + 工具台/调试两个入口。
工具清单从 android/app/src/main/assets/tools_catalog.json 读取，保证与真实工具同步，
以后只改 index.html 或重跑 gen_tools_catalog.py，再运行本脚本即可。

用法：python tools/make-self-ui.py
"""
import io
import json
import os
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, "docs", "ui", "index.html")
DST = os.path.join(ROOT, "docs", "ui", "index-b.html")
CATALOG = os.path.join(ROOT, "android", "app", "src", "main", "assets", "tools_catalog.json")

OLD_ITEMS = """  const items = [['home','fire','状态看板',PENDING().length],['templates','tpl','模板',S.tpls.length],
['settings','gear','设置',0]];"""
NEW_ITEMS = """  const items = [['home','fire','状态看板',PENDING().length],['templates','tpl','模板',S.tpls.length],
['tools','server','工具台',TOOLS.reduce(function(a,g){return a+g.t.length;},0)],['debug','graph','调试',0],['settings','gear','设置',0]];"""

OLD_BR = """  if (S.page === 'home') h = home();
  else if (S.page === 'templates') h = templates();
  else if (S.page === 'settings') h = settings();
  else if (S.page === 'docs') h = docsPage();"""
NEW_BR = """  if (S.page === 'home') h = home();
  else if (S.page === 'templates') h = templates();
  else if (S.page === 'tools') h = toolsPage();
  else if (S.page === 'debug') h = debugPage();
  else if (S.page === 'settings') h = settings();
  else if (S.page === 'docs') h = docsPage();"""

EXTRA_TMPL = r"""
// ===== MCP 版（B）新增：工具台 / 调试（由 tools/make-self-ui.py 自动注入，勿手改 index-b.html）=====
const TOOLS = __TOOLS_JSON__;
const TOOL_COUNT = __TOOL_COUNT__;
function shortDesc(s){ s = s || ''; var i = s.search(/[；;，,。]/); if(i>0) s = s.slice(0,i); return s.length>22? s.slice(0,22)+'…' : s; }
function toolsPage(){
  return '<div class="card"><h3>' + TOOL_COUNT + ' 个能力 · 与 doumcp 同名</h3>' +
    '<div class="hint">工具名、参数与 doumcp 完全一致；本页清单由 tools_catalog.json 自动生成。</div></div>' +
    TOOLS.map(function(g){
      return '<div class="sec"><span class="sublabel">' + g.n + '（' + g.t.length + '）</span></div>' +
        '<div class="card" style="padding:4px 14px">' + g.t.map(function(t){
          return '<div style="display:flex;align-items:center;gap:10px;padding:9px 0;border-bottom:1px solid var(--line)">' +
            '<code style="font-size:12px;color:#0F2A4A;flex:0 0 130px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap">' + t[0] + '</code>' +
            '<span class="hint" style="flex:1;min-width:0;overflow:hidden;text-overflow:ellipsis;white-space:nowrap">' + shortDesc(t[1]) + '</span>' +
            '<button style="font-size:11px;font-weight:650;color:var(--accent);background:var(--accent-soft);border:1px solid rgba(254,44,85,.24);border-radius:7px;padding:3px 9px;cursor:pointer;flex:0 0 auto" onclick="toast(\'（预览）调用 ' + t[0] + '\')">运行</button>' +
          '</div>';
        }).join('') + '</div>';
    }).join('');
}
function debugPage(){
  return '<div class="card" style="background:linear-gradient(135deg,#12261C,#18251F);border:1px solid rgba(18,184,134,.25)">' +
      '<h3 style="color:#DFF7EE">调试服务（仅 B 版）</h3>' +
      '<div class="hint" style="color:#6FA894">127.0.0.1:19320 · apiVersion 1 · 本机回环</div></div>' +
    '<div class="sec"><span class="sublabel">电脑上这样调</span></div>' +
    '<div class="script" style="white-space:pre-wrap">adb forward tcp:19320 tcp:19320' + '\n' +
      'curl "http://127.0.0.1:19320/api"' + '\n' +
      'curl -X POST "http://127.0.0.1:19320/api/getConversations"' + '\n' +
      '     -H "Content-Type: application/json" -d \'{"withSpark":true,"limit":5}\'</div>' +
    '<div class="sec"><span class="sublabel">请求日志</span></div>' +
    '<div class="script">12:13:04  getConversations   200  42ms' + '\n' +
      '12:13:02  sparkSnapshots     200  11ms</div>';
}

"""


def build_tools_json():
    d = json.load(io.open(CATALOG, encoding="utf-8"))
    groups = []
    for g in d["groups"]:
        tools = [[t["name"], t.get("desc", "")] for t in g["tools"]]
        groups.append({"n": g["label"], "t": tools})
    return json.dumps(groups, ensure_ascii=False), d["count"]


def main():
    s = io.open(SRC, encoding="utf-8").read()
    if "toolsPage" in s or "debugPage" in s:
        print("[ERROR] index.html 里出现了 toolsPage/debugPage，原版必须保持干净。", file=sys.stderr)
        return 1
    for anchor in (OLD_ITEMS, OLD_BR, "function render(){"):
        if anchor not in s:
            print("[ERROR] 找不到锚点，index.html 结构变了：%r" % (anchor[:40],), file=sys.stderr)
            return 1
    tools_json, count = build_tools_json()
    extra = EXTRA_TMPL.replace("__TOOLS_JSON__", tools_json).replace("__TOOL_COUNT__", str(count))
    b = s.replace(OLD_ITEMS, NEW_ITEMS).replace(OLD_BR, NEW_BR)
    b = b.replace("function render(){", extra + "function render(){", 1)
    io.open(DST, "w", encoding="utf-8", newline="").write(b)
    print("generated %s (%d tools)" % (os.path.relpath(DST, ROOT), count))
    return 0


if __name__ == "__main__":
    sys.exit(main())
