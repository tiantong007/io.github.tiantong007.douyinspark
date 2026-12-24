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

# B 版（MCP）页面品牌/标题：index.html 保持「抖音续火花cc」，生成 B 版时换成「抖音procc」
BRAND_REPL = [
    ("<title>抖音续火花cc · 界面</title>", "<title>抖音procc · 界面（MCP 版）</title>"),
    ("<h1>抖音续火花cc · 界面</h1>", "<h1>抖音procc · 界面（MCP 版）</h1>"),
    ('<h1 id="title">抖音续火花cc</h1>', '<h1 id="title">抖音procc</h1>'),
]

OLD_ITEMS = """  const items = [['home','fire','状态看板',PENDING().length],['templates','tpl','模板',S.tpls.length],
['settings','gear','续火花设置',0]];"""
NEW_ITEMS = """  const items = [['home','fire','状态看板',PENDING().length],['templates','tpl','模板',S.tpls.length],
['settings','gear','续火花设置',0],['media','play','媒体明细',0],['relation','link','关系变化',0],['tools','server','工具台',TOOLS.reduce(function(a,g){return a+g.t.length;},0)],['debug','graph','调试',0]];"""

OLD_BR = """  if (S.page === 'home') h = home();
  else if (S.page === 'templates') h = templates();
  else if (S.page === 'settings') h = settings();
  else if (S.page === 'docs') h = docsPage();"""
NEW_BR = """  if (S.page === 'home') h = home();
  else if (S.page === 'templates') h = templates();
  else if (S.page === 'media') h = mediaPage();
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
function mediaPage(){
  var copyBtn = '<button style="font-size:12px;font-weight:650;color:#fff;background:var(--accent);border:0;border-radius:8px;padding:5px 11px;cursor:pointer;flex:0 0 auto" onclick="toast(\'链接已复制（预览）\')">复制</button>';
  function vrow(i,url){ return '<div style="display:flex;align-items:center;gap:10px;padding:11px 0;border-bottom:1px solid var(--line)">'+
      '<div style="width:24px;height:24px;flex:0 0 24px;border-radius:7px;background:var(--accent-soft);color:var(--accent);font-weight:750;font-size:13px;display:grid;place-items:center">'+i+'</div>'+
      '<div style="flex:1;min-width:0"><div style="font-size:13.5px;font-weight:600">视频 '+i+' · mp4</div><div class="hint" style="word-break:break-all;white-space:normal;margin-top:2px">'+url+'</div></div>'+copyBtn+'</div>'; }
  function coverBox(n){ return '<div style="flex:1;height:92px;border-radius:10px;background:#EDEFF3;display:grid;place-items:center;color:var(--dim);font-size:12px">图'+n+'</div>'; }
  var chips = ['#校运会','#跳高','#英德中学'].map(function(t){return '<span class="badge info" style="margin:0 6px 6px 0">'+t+'</span>';}).join('') + '<span class="badge">@玉树临风</span>';
  return '<div class="card"><div style="display:flex;gap:12px">'+
      '<div style="width:84px;height:112px;flex:0 0 84px;border-radius:12px;background:linear-gradient(135deg,#2B2F3A,#1B1D24);display:grid;place-items:center;color:#fff;font-size:26px">'+IC.play+'</div>'+
      '<div style="flex:1;min-width:0">'+
        '<div style="font-size:15px;font-weight:750;line-height:1.35">感受青春。#校运会 #跳高 #英德中学</div>'+
        '<div class="hint" style="margin-top:6px">@玉树临风</div>'+
        '<div class="hint">2026-12-06 09:12</div>'+
        '<div style="display:flex;gap:14px;margin-top:8px;font-size:12.5px;color:var(--ink)"><span>赞 48027</span><span>评 7455</span><span>转 205428</span></div>'+
      '</div></div></div>'+
    '<div class="sec"><span class="sublabel">视频地址 · playUrls（2）</span></div>'+
    '<div class="card" style="padding:2px 14px">'+vrow(1,'https://v99-coldx.douyinvod.com/…/video/tos-cn-ve-15/…mp4')+vrow(2,'https://v99-coldx.douyinvod.com/…/video/tos-cn-ve-15/…mp4')+'</div>'+
    '<div class="sec"><span class="sublabel">封面 · coverUrls（22 张）</span></div>'+
    '<div class="card" style="padding:12px 14px"><div style="display:flex;gap:8px">'+coverBox(1)+coverBox(2)+coverBox(3)+coverBox(4)+'</div>'+
      '<div class="hint" style="margin-top:8px">共 22 张，可复制首图 URL</div></div>'+
    '<div class="sec"><span class="sublabel">音频 · music</span></div>'+
    '<div class="card" style="padding:2px 14px"><div style="display:flex;align-items:center;gap:10px;padding:11px 0">'+
      '<div style="width:24px;height:24px;flex:0 0 24px;border-radius:7px;background:var(--accent-soft);color:var(--accent);display:grid;place-items:center">'+IC.play+'</div>'+
      '<div style="flex:1;min-width:0"><div style="font-size:13.5px;font-weight:600">原声 · @玉树临风 创作的原声</div><div class="hint">时长 205s · musicId 7708063513574509338</div></div>'+copyBtn+'</div></div>'+
    '<div class="sec"><span class="sublabel">话题 / @人 · textExtra（4）</span></div>'+
    '<div class="card" style="padding:12px 14px">'+chips+'</div>'+
    '<div class="hint" style="margin:10px 4px 0">说明：复制=把 URL 写到剪贴板；下载（视频/音频）为后续可选。仅完成版（B）可用，数据取自 summaryOf 的 video/music/textExtra。</div>';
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
    for _a, _c in BRAND_REPL:
        if _a not in s:
            print("[ERROR] 找不到 B 版品牌锚点：%r" % (_a[:40],), file=sys.stderr)
            return 1
        b = b.replace(_a, _c)
    io.open(DST, "w", encoding="utf-8", newline="").write(b)
    print("generated %s (%d tools)" % (os.path.relpath(DST, ROOT), count))
    return 0


if __name__ == "__main__":
    sys.exit(main())
