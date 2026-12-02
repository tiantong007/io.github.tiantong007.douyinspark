// ============================================================
// dy.js — 抖音"附近/推荐"自动互动(精简版)
// !! 改本文件前必读: AGENT_RULES.md (根目录, 唯一规则源: 取证/点击/屏蔽/无障碍/数据边界)
// 核心约定: 单文件(dy.js) | 双层配置(调参+配置) | 单一采集路径(按ID直读) | 三分类硬屏蔽 | ADB同步
// 主流程: 更新关系快照 → 访客回访 → 主循环(找视频 → 过滤 → 进主页采集 → 可选点赞 → 返回 → 上滑)
// 产物:   日志.txt / 日志分析.txt / profiles.jsonl / events.jsonl / block_data.json(手机写) / block_words.json(电脑写)
// 数据:   block_words.json 由电脑编辑并 push, 手机只读; block_data.json 由手机写, 电脑只 pull
// 运行:   Auto.js(需无障碍); 数据由电脑端 ADB push/pull
// ------------------------------------------------------------
// 【基石 1: 调试决策记录表】—— 禁止循环尝试, 所有方案必须留痕
// 规则: 试过的方案一律记一行(日期/问题/方案/效果/状态), 不许"再试一次看看"。
// 记录不在本文件: 那张 108 行的历史表已整体移到 docs/历史方案评估.md 第五节(唯一出处)。
// 要加行请加到那里 —— dy.js 每次都要 push 到手机, 历史注释只增负担。
//
// 最容易重蹈的几条(动代码前先确认自己没有正在重复它们):
//   ❌ 有界 DFS 遍历              auto.root 常挂信息流窗口, 98/98 误判
//   ❌ ID 合并查询               真机: idMatches 180ms 且 0/5 命中, 比逐个 findOne 的 113ms 更慢
//   ❌ 整屏快照解析 / 就绪探针    固定 4-8s; findOne 探针落空一次要 2~13s
//   ❌ 循环重试换招               违背"单次点击 + 验证, 不通过就返回"
//   ❌ 用截图当分析手段           agent 不靠截图判断; 截图只做出错留证
//   ❌ 让手机端兼容旧数据格式     电脑端迁好整份覆盖, 手机只读当前版本
// ------------------------------------------------------------
// 【基石 2: 数据来源边界表】/【基石 3: 永久屏蔽策略表】
// 表与选择器原则已抽到根目录 AGENT_RULES.md (B1/B2/B3 节), 改前请先读该文件。
// 5yy 语义不稳定(别人主页=粉丝, 我页=关注), 不作为选择器 —— 需要时用 text("粉丝")/text("关注") + 可点祖先。
// 主页采集超时: 普通查询硬超时(3000) + 异步字段硬超时(6000)。
// 无障碍: 启动时检查一次; **掉线就明确失败退出, 不做任何自动自愈**(2026-11-06 用户定调: 「无障碍自愈删了」)。
// 背景: MIUI + 抖音会在脚本运行中把 AutoJs6 无障碍关掉(B4); 自动自愈要写 secure 设置(曾用 Shizuku),
//   与 A9 ⑦/⑩ 冲突, 用户选择宁可靠人工 —— 失败时把**人工恢复命令**打进日志(见 B4), 由人执行。
var 无障碍服务名 = "org.autojs.autojs6/org.autojs.autojs.core.accessibility.AccessibilityServiceUsher";
// 人工恢复命令(只打印, 不执行): 由人用 su 下发这两条(A9 ⑩: 改 secure 设置要先出票拟/授权)。
function 无障碍恢复命令() {
    return [
        "settings put secure enabled_accessibility_services " + 无障碍服务名,
        "settings put secure accessibility_enabled 1"
    ];
}

// 2026-11-13: 悬浮窗「恢复无障碍」按钮真正执行的函数。
// 原来按钮调的是 确保无障碍(...) —— 全文件根本没有这个定义, 每次点击都被 catch 成 false, 永远提示失败。
// 语义: 只由人点一次(A2 不自动循环); 失败时把回读值打进日志, 由人决定是否手动开关。
function 恢复无障碍(等待毫秒) {
    var 上限毫秒 = 等待毫秒 || 8000;
    var 命令 = 无障碍恢复命令();
    for (var i = 0; i < 命令.length; i++) {
        var r = null;
        try { r = shell(命令[i], true); } catch (e) { 日志("恢复无障碍: 命令异常 " + 命令[i] + " — " + e); return false; }
        if (r && typeof r.code === "number" && r.code !== 0) {
            日志("恢复无障碍: 命令返回 " + r.code + " — " + 命令[i]);
            return false;
        }
    }
    var 起 = Date.now();
    while (Date.now() - 起 < 上限毫秒) {
        try { if (auto.service) { 日志("恢复无障碍: 服务已重连, 用时 " + (Date.now() - 起) + "ms"); return true; } } catch (eS) { }
        智能等待(400);
    }
    var 回读 = "?";
    try { 回读 = String(shell("settings get secure accessibility_enabled", true).result).trim(); } catch (eR) { }
    日志("恢复无障碍: " + 上限毫秒 + "ms 内服务没回来(accessibility_enabled=" + 回读 + "), 请在系统设置里手动开关一次无障碍");
    return false;
}
// 2026-11-07: 单实例守卫 —— 今天真出过两个实例同时写 block_data.json, 把文件写成整篇 NUL(312955 字节),
// 症状就是启动即 "屏蔽词数据不可用 / 关系快照不可用"。AutoJs6 里能看到所有在跑的引擎, 同名超过 1 个就退出。
try {
    var 本脚本源 = String(engines.myEngine().source);
    var 同名实例 = 0;
    engines.all().forEach(function (e) { try { if (String(e.source) === 本脚本源) 同名实例++; } catch (e2) { } });
    if (同名实例 > 1) { console.log("单实例守卫: 同名实例 " + 同名实例 + " 个, 本实例退出"); toast("已有同名脚本在跑, 本实例退出"); exit(); }
} catch (e0) { }

if (!auto.service) {
    toast("无障碍被关闭, 看日志里的命令恢复 AutoJs6 无障碍");
    console.log("无障碍不可用: 按用户定调**不做自动自愈**; 人工恢复命令(A9 ⑩):");
    var 恢复命令 = 无障碍恢复命令();
    for (var ri = 0; ri < 恢复命令.length; ri++) console.log("    su -c \"" + 恢复命令[ri] + "\"");
    console.log("无障碍自愈已停用, 退出");
    exit();
}
auto.waitFor();
console.log("无障碍已开启");
device.keepScreenOn();
console.log("屏幕常亮已开启");
var 应用包名 = "com.ss.android.ugc.aweme";

// 构建标记: 每轮日志第一行都会写它, 出事时一眼看出跑的是哪一版(改脚本时顺手加一)。
// 跑真机测试.js 的 prod 模式会把它改成 "<版本>-prod"; 变体构建器已于 2026-11-07 删除(不再用测试工作区)。

// 2026-11-03 zh.49: 无障碍自愈只在启动(运行中不再自愈); 男性一律入库; 删死代码/旧兼容(.bak/英文别名/老日志) ;
// 报告改为内存指标驱动(退出键/看门狗也能出报告), 日志解析已删除; 访客翻页/日志缓冲/日期等一批修复。
// 标记必须每轮推进: 不推进的话真机日志首行永远停在上一个版本, 事后分不清证据跑的是哪一版(违背 A6)。
var 构建标记 = "2026-11-13-zh.61-v8-关定期重启";

// ======== 常用调参(日常只改这里) ========
// 其余等待时间、控件 ID、文件和高级开关在下面的 配置 中。

var 调参 = {
    启动更新词库: true,      // 启动时重采关注/粉丝关系快照
    回访访客: true,          // 启动时处理新访客
    最大视频数: 1000,        // 本轮最多处理多少视频
    最大主页访问数: 0,       // 本轮最多成功进入多少作者主页; 0 = 不限制(由 最大视频数 兜底)
    批次大小: 50,            // 每批视频数。必须**小于** 最大视频数 才能启用批机制(休息/切页/定期硬重启);
                             // >= 最大视频数 = 单批模式, 这些机制整块不执行(启动时会告警)。
    最大点赞数: 200,         // 视频点赞数 >= 此值就跳过
    最大距离公里: 15.0,      // 附近页最大距离(km)

    回访点赞: true,          // 回访采集画像后, 对高分访客点赞首作品
    回访采集画像: true,      // 独立采集访客画像并识别男性, 不依赖回访点赞
    调试输出: false          // 是否逐行输出到 Auto.js 控制台(生产默认关)
};
// 调参索引:
// 运行上限 → 调参.最大视频数 / 调参.批次大小
// 视频过滤 → 调参.最大点赞数 / 调参.最大距离公里 / 配置.无距离时动作
// 互动行为 → 调参.回访点赞 / 配置.回访点赞每日目标
// 采集速度 → 配置.停留时间 / 配置.返回延迟 / 配置.找容器超时 / 配置.稳定等待 / 配置.异常恢复等待
// 稳定性   → 配置.看门狗超时 / 配置.最大连续失败 / 配置.普通查询硬超时 / 配置.异步字段硬超时
// 实验范围 → 配置.实验最小年龄 / 配置.实验最大年龄 / 配置.实验属地关键词
// 数据归档 → 配置.画像归档天数 / 配置.画像归档保留 / 配置.日志保留份数
var 配置 = {

    // ======== 运行开关 ========
    启动更新词库: 调参.启动更新词库,    // 启动时更新关注/粉丝并写当日关系快照(粉丝名单/互关互赞依赖它)
    强制更新关系快照: false,      // 强制重采并覆盖今日关系快照(测试用)
    回访访客: 调参.回访访客,          // 启用访客回访
    从附近开始: true,             // 初始使用附近页
    附近概率: 0.75,       // 附近页切换概率; 生产默认附近75% / 推荐25%
    随机种子: 0,                  // 0=按运行时间生成; 非0=固定种子, 用于回放
    过期天数: 1,                 // 成功分组过期天数
    关系快照保留天数: 30,        // 关系快照保留天数(归因窗口; 原硬编码 7 天太短)
    // ======== 运行上限与进度 ========
    最大视频数: 调参.最大视频数,               // 最大处理视频数
    最大主页访问数: 调参.最大主页访问数,        // 仅成功点击进入作者主页才计数; 0 = 不限制
    批次大小: 调参.批次大小,                // 每批视频数
    最大连续失败: 3,                   // 最大连续失败数
    落盘条数: 10,                 // 成功/性别缓冲达到这么多条就立即落盘
    落盘间隔: 60000,              // 或距上次落盘超过这么久(ms)就落盘
    JSONL落盘条数: 20,            // profiles/events 缓冲达到这么多行就追加
    JSONL落盘间隔: 30000,         // 或距上次 JSONL 写入超过这么久(ms)
    看门狗超时: 30000,            // 主线程超过这么久没有心跳 = 卡死(ms)
    看门狗检查间隔: 1000,          // 看门狗轮询间隔(ms)
    看门狗返回等待: 3000,
                                        // 运行中不再自愈(用户定调), 掉线交给看门狗/重查询超时处理          // 卡死后先返回, 再等这么久确认是否恢复(ms)
    休息延迟: 6000,               // 批次间休息(ms)
    稳定等待: 3000,              // 预热启动: 等前台就绪的兜底等待(ms); 冷启动不走它(启动应用 已用 等待视频容器就绪 验证过)
    异常恢复等待: 3000,          // 主循环异常/失败后的固定等待(ms)。与 稳定等待 分开: 一个配置只承担一种语义(R30)
    暂停轮询间隔: 1000,            // 暂停时的轮询间隔(ms)
    返回延迟: 500,                // 返回信息流后的固定等待(ms): 关页动画约 300ms, 建页交给"找容器"
                                    // 若"滑动未生效"仍超过 2 次, 就调回 800
    停留时间: 300,                 // 进入主页后的固定等待(ms): 不做就绪探针(落空一次要 5~30 秒)
    上滑时长: 320,                 // 连续手势时长(ms); 旧的 200ms swipe 偶尔被系统吃掉
    // ======== 页面切换与等待 ========
    页面策略: "概率",             // 附近优先 | 推荐优先 | 概率 | 交替; 默认保留 附近概率 行为
    页面切换间隔: 5,               // 每 N 个批次重新选择页面; 1 = 不重抽页面(整轮保持初始页)
    批次间软切换: true,            // 批末优先点击首页/目标页, 失败再硬重启
    页面切换等待: 2500,            // 点击页签后等待页面稳定的时间(ms)
    附近页X: 618,                 // 小米10(1080宽) 附近页签中心X
    推荐页X: 870,                 // 小米10(1080宽) 推荐页签中心X
    页面页签Y: 154,               // 顶部页签中心Y
    软切换容器超时: 4500,          // 页面标签正确后, 等待首个可用视频容器的时间(ms)
    硬重启批次间隔: 0,             // 每 N 批强制硬重启; 0 = 关闭
    // 2026-11-03 实测: 三次 JS 冻结(15:31/16:38/17:32)**全部**紧跟一次 重启应用;
    // 而靠提权直接 force-stop 的旧方案在 2026-10-28 已证伪(依赖方会丢权限), 唯一可控杠杆就是少重启。
    // 因此默认关闭定期重启, 只保留"连续失败达上限"的失败驱动重启; 若长跑状态劣化(采集均耗上升)再手动调到 20。
    异常立即重启: true,            // 页面切换等异常立即硬重启
    首页按钮: "首页",               // 首页页签描述(预热启动 用)
    附近按钮: "晋江",             // 附近页按钮描述
    推荐按钮: "推荐",             // 推荐页按钮描述
    附近页等待: 3000,              // 切到附近页后的等待(ms)
    推荐页等待: 3000,              // 切到推荐页后的等待(ms)
    页面验证超时: 3000,            // 点击后等待"已选中"页签出现的最长时间(ms)
    启动等待: 3000,              // 冷启动应用后的等待(ms)
    // 冷启动到前台后, 先静一下再碰屏幕。抖音启动瞬间常弹消息横幅/私信提醒,
    // 这时点页签很容易误触进"消息"页(用户 2026-11-02 明确要求保留这个等待, 别再当"白等"删掉)
    启动后等待: 2500,            // 前台就绪 → 回首页信息流 之间的稳定等待(ms)
    启动探测间隔: 250,            // 启动就绪探测轮询间隔(ms)
    重启等待: 3000,             // 强制停止后的等待(ms)
    找容器超时: 1500,   // 查找视频容器的超时(ms)
    找容器硬超时: 8000, // 找容器的硬上限(ms): zh.30 的 200 个样本 max 7175ms, 7000 会误杀, 取 8000 留余量
    // ---- 通用 helper 的默认值(2026-11-06 P2 试点: 原来硬编码在各函数体内, 统一收到这里便于调参) ----
    控件查询默认超时: 2000,        // 找可见控件(sel, timeout) 的 timeout 缺省
    控件查询硬上限兜底: 3000,      // 找可见控件 的硬上限兜底(与 普通查询硬超时 取小)
    等待默认轮次: 6,               // 等到(fn, tries, gap) 的 tries 缺省
    等待默认间隔: 500,             // 等到 的 gap 缺省
    返回上页默认延迟: 500,         // 返回上页(delay) 的 delay 缺省
    我的页重试: 10,                // 等我的页(tries) 的 tries 缺省
    我的页间隔: 500,               // 等我的页 的 gap 缺省
    // ======== 视频过滤阈值 ========
    最大点赞数: 调参.最大点赞数,                 // 点赞数 >= 此值跳过
    最大距离公里: 调参.最大距离公里,          // 最大距离(km)
    检查距离: true,           // 附近页是否检查距离
    距离连续未命中上限: 5,      // 连续 N 条都没有距离节点 → 本轮停用距离查询(命中一次即复位; 41.0.0 的 id 已失效, 白等 1~7s/条)
    无距离时动作: "enter",    // 无距离/解析失败: "enter"=照常进主页, "skip"=跳过(不算失败)
    无距离采样模式: "关闭",      // "关闭" | "哈希"; 哈希=按稳定键决定是否保留无距离视频
    无距离保留率: 1.0,          // 哈希模式保留比例(0~1); 默认 1.0 保持全部进入
    // ======== 主页采集开关 ========
    采集主页: true,          // 采集主页标签并写入 profiles.jsonl
    数据质量未知阈值: 0.6,   // 性别未知占比超过此值 → 报告打 ⚠ 且写 ERROR 日志(T4)
    // ======== 数据文件与实例锁 ========
    // 目录布局: 顶层只留 dy.js, 数据/ 日志/ _dump/ 各管一摊(子目录启动时自动建); 历史版本由 git 保存。
    数据目录: "/sdcard/脚本/数据",                            // 所有数据文件都放这里
    块数据路径: "/sdcard/脚本/数据/block_data.json",         // 手机写、电脑只 pull: 男性/老女/特征黑名单/已互动/关系快照/今日计数(结构版本 8)
    词表路径: "/sdcard/脚本/数据/block_words.json",           // 电脑手写并 push、手机只读: 固定词 广告词
    画像路径: "/sdcard/脚本/数据/profiles.jsonl",         // 画像数据(JSONL, 一行一条), 只装当月
    事件路径: "/sdcard/脚本/数据/events.jsonl",             // 进入主页/点赞事件(JSONL, 一行一条)
    指标路径: "/sdcard/脚本/数据/指标.jsonl",                // 每轮一行机器可读指标(自动化/趋势用)
    事件最大字节: 8388608,                                  // 事件文件超过 8MB 自动归档
    事件归档保留: 6,                                        // 保留最近几份事件归档
    画像结构版本: 8,      // v8(2026-10-29): 评分模型备料 —— 删恒真/可推导字段, 增 进入动作/粉丝档/获赞档/最后标签/已实名/作品数/互关互赞, 见 docs/数据字段.md
    画像归档天数: 90,       // 跨月后当月文件改名成 profiles-YYYYMM.jsonl; 统计只看这么多天
    画像归档保留: 12,       // 归档保留份数(月)
    // ======== 主页采集预算 ========
    // 无障碍偶尔会在这个页面卡死: 实测 5 次里每个字段都要 5~9 秒, 一个主页花掉 56~70 秒。
    // 正常一枪 tdp 3.2~4.8 秒, 所以"单枪 > 5 秒"就能稳定识别出卡顿。
    // 原 采集预算毫秒(8000) 已删: 代码从未读它, 一次采集的时长实际只由下面两个硬超时决定。
    // 原 主页查询硬超时(8000) 也早已并入 普通查询硬超时。
    // 来历: 主页采集首枪正常 3~6 秒(实测 tdp 有 5.4 秒的时候), 需要比信息流控件查询更宽;
    // 但重构后主页采集也走 普通查询硬超时, 所以这里保持 3000。
    普通查询硬超时: 3000,       // 单控件查询硬上限; 信息流与主页共用; 超时按失败处理
    异步字段硬超时: 6000,       // 异步加载字段(抖音号 5no / 快捷入口 v7z / 昵称 tdp / 粉丝 5yw / 获赞 5yp / 关注 5ys)的硬上限;
    无障碍自愈等待: 8000,       // 点「恢复无障碍」后最多等这么久让服务重连(ms)
                                    // 实测这些字段首枪常 >3s, 用 3000 会频繁误判"卡死"→立即重启(真机: 4 分钟 6 次)
    // ======== 广告号识别(2026-10-29) ========
    // 来历: 真机扫描 用户主页-带货-露露圆.txt —— 217.2万粉丝 / 1442 作品 / 首屏 3 条 139.6万+49.6万+34.0万赞 / 商品橱窗 105 件好物 / 标签 [label] 已实名。
    // 正常用户的赞是散开的; 广告号是"一两条爆款 + 橱窗 + 已实名", 粉丝却在几十万级。
    广告号首屏赞阈值: 100000,  // 首屏前 3 条任一作品赞数 >= 10万 → 疑似广告号
    广告号粉丝阈值: 500000,     // 且粉丝数 >= 50万(普通人的单条爆款不拉黑, 避免误伤)
    广告号橱窗粉丝阈值: 100000, // 有橱窗 且 粉丝 >= 10万 → 广告号(橱窗门槛比爆款低, 因为橱窗本身是强信号)
    // ======== 点赞(只保留回访) ========
    回访点赞: 调参.回访点赞,         // 只对"回访"点赞: 视频流已不再点赞
    回访采集画像: 调参.回访采集画像,
    回访点赞阈值: 85,         // 访客综合评分达到此值才进入点赞候选
    // 目标画像(2026-10-29 用户要求): 粉丝少、获赞也少 —— 号小的人才有空理我,
    // 赞太多的人连小红点都刷不过来, 回访点赞被埋在下面等于没点。边界 = 152 条合格访客的中位数取整。
    目标粉丝上限: 300,        // <= 这个数算"粉丝少"(合格访客 p50=241)
    目标获赞上限: 5000,       // <= 这个数算"获赞少"(合格访客 p50=5749)
    回访点赞概率: 1.0,        // 合格访客实际选中概率
    回访对照组概率: 0.2,      // 合格访客进入对照组的概率, 不点赞
    回访点赞预演: false,      // true=只记录 will_like, 不点击首作品
    回访点赞每日目标: 3,      // 每天最多选中多少个(点赞失败不补)
    实验最小年龄: 18,               // 实验年龄下限
    实验最大年龄: 30,               // 实验年龄上限(含)
    实验属地关键词: "福建",        // 属地包含这个词才进实验
    年龄合理最小: 10,              // 画像年龄有效区间; 超界按“没读到”处理(年龄=null), 不存异常标记
    年龄合理最大: 100,
    // ======== 特征统计(替代原评分模型/目标锁定, 见 AGENT_RULES B9.3) ========
    // 视频流拿不到性别; 用历史数据统计"某文案特征词下男性占比", 高的写 特征黑名单 -> 视频流命中即跳过。
    特征统计: true,             // 是否累积特征统计并生成 特征黑名单
    特征样本下限: 30,           // 特征词至少这么多已知性别样本才评估
    特征男性占比阈值: 0.8,      // 男性占比 >= 此值 -> 加入特征黑名单
    // ======== 日志、取证与报告 ========
    日志路径: "/sdcard/脚本/日志/日志.txt",   // 当前这一轮的日志(报告和上传都读它)
    日志目录: "/sdcard/脚本/日志",             // 历史分卷: 每轮结束/下次启动时归档一份
    日志保留份数: 20,                   // 分卷保留份数(按文件名排序删最旧的)
    取证目录: "/sdcard/脚本/_dump",  // 失败现场取证: 只存控件树(不截图)
    取证保留份数: 20,                  // 失败现场保留份数
    报告路径: "/sdcard/脚本/日志/日志分析.txt", // 分析报告
    启动清空日志: true,                // 启动时清空当前日志(清之前先归档)
    调试输出: 调参.调试输出,                    // 逐行调试输出; 生产默认关
    生产控制台: true,                 // 摘要模式: 启动/切页/批次/周期进度/错误
    生产控制台步长: 20,               // 每 N 个视频打印一条进度摘要
    // ======== 信息流控件 ========
    点赞数控件: "com.ss.android.ugc.aweme:id/gv9",      // 点赞数(只读, 不点)
    //   2026-11-07: 41.0.0 轮换 —— 旧 glf 在新版扫描里 0 次; 新证据 = MCP ui_dump 的 gv9(TextView "23.2万", 与旧 glf 同角色)
    //   旧到新: ja->i6 · glf->gv9 · gl1->gwp · qcq->(主页作品卡片, 待定)
    点赞按钮控件: "com.ss.android.ugc.aweme:id/gwp",        // 点赞按钮(desc: 未点赞，喜欢N，按钮); 41.0.0 轮换: 旧 gl1 已不存在 -> gwp(LinearLayout, 带该 desc)
    抖音号文本控件: "com.ss.android.ugc.aweme:id/500",  // "抖音号：xxx"(新窗口首次查询约 300ms); 41.0.0 轮换: 旧 5no -> 500
    标题控件: "com.ss.android.ugc.aweme:id/title",   // 作者名/标题
    广告标签控件: "com.ss.android.ugc.aweme:id/desc",       // 广告标签
    // ⚠️ 2026-11-07 抖音 41.0.0 轮换: 下面这批 id(距离/地名/整屏广告/作品卡片/主页那批)在新版里已不存在,
    //   必须先抓一次对应页面的新扫描再替换(方法见 AGENT_RULES B8; 对照表见 资料/控件扫描记录/抖音/41.0.0-id轮换对照.md)。
    距离控件1: "com.ss.android.ugc.aweme:id/2h5", // 距离(约 99%) [已失效, 待新 id]
    距离控件2: "com.ss.android.ugc.aweme:id/u81", // 距离(约 1%: 团购/景区版式)
    地名控件: "com.ss.android.ugc.aweme:id/4fz",        // 地名(与距离同一行, 不同节点)
    视频容器控件: "com.ss.android.ugc.aweme:id/i6",         // 视频容器
    // 2026-11-07: 抖音 41.0.0 把容器 id **轮换**了 —— 旧 `ja` 已不存在(扫描记录里 depth 24, 现在同 depth 24 的是 `i6`,
    // 且 `i6` 是作者控件 `id/title` 的祖先)。证据: MCP `ui_find`(ja=0 / i6=2) + 资料/控件扫描记录/抖音/首页/推荐页视频流新版.txt。
    // 旧 id `2h5` 也同样没了; 改版后先 `ui_find` 找新 id 再改这一行(A8 ⑥)。
    整屏广告容器1: "com.ss.android.ugc.aweme:id/lb2",        // 整屏广告容器(无点赞数时探测; 3份扫描验证: 仅整屏广告有)
    整屏广告容器2: "com.ss.android.ugc.aweme:id/k8u",        // 整屏广告容器(同上)
    头像控件: "com.ss.android.ugc.aweme:id/iv_avatar",     // 头像
    作品卡片控件: "com.ss.android.ugc.aweme:id/qbb",       // 主页作品网格的可点击卡片; 41.0.0 轮换: 旧 qcq -> qbb(每行 3 个, 可点 View)
    作品赞数控件: "com.ss.android.ugc.aweme:id/3dq",      // 作品赞数(文本=数字, 描述=点赞数N); 41.0.0 轮换: 旧 3f2 -> 3dq
    滚动列表控件: "com.ss.android.ugc.aweme:id/sln",         // 关系列表(关注/粉丝)的 RecyclerView; 2026-11-10 实测 旧 sm7 已失效
    // ======== 主页控件 ========
    // 都是混淆过的 id, App 升级就可能变; 解析不出来就跳过该字段(不做整条兜底)。
    // 注意: 旧稿这里写"整条退回整屏快照" —— 整屏快照早在 zh.33 就删了(见文件头决策表), 不要照它改代码。
    // 字段链: 5no 抖音号 · tdp 昵称 · 5yp 获赞 · 5ys 关注 · 5yw 粉丝 · g46 标签行(0~5 个)
    //         text1 页签(读 作品数); 简介 t9d 已不读(v8 删掉 简介 字段)
    昵称控件: "com.ss.android.ugc.aweme:id/tj4",          // 昵称; 41.0.0 轮换: 旧 tdp -> tj4(TextView, desc 带"复制名字和修改")
    获赞控件: "com.ss.android.ugc.aweme:id/5yp",         // 获赞数("2.8万")
    关注控件: "com.ss.android.ugc.aweme:id/5ys",     // 关注数("56")
    粉丝控件: "com.ss.android.ugc.aweme:id/5yw",     // 粉丝数("294")
    标签行控件: "com.ss.android.ugc.aweme:id/hb8",           // 标签行(IP/性别年龄/已实名/经营信息...); 41.0.0 轮换: 旧 g46 -> hb8(每个标签块一个同级节点, 见 B6)
    快捷入口控件: "com.ss.android.ugc.aweme:id/v7z",          // 快捷入口: 群聊/商品橱窗/直播动态(认文本)
    作品页签控件: "android:id/text1",                     // 页签文本: "作品 197" / "日常" / "橱窗"; 只用来读 作品数(评分模型的规模信号)
    // ======== 悬浮窗位置 ========
    悬浮窗X: 50,                    // 悬浮窗 X 坐标
    悬浮窗Y: 300,                   // 悬浮窗 Y 坐标
    // ======== 屏蔽词与结束应用 ========
    // 结束应用默认走 root 直停(强停应用, 2026-11-07 用户授权); 掉 root 才回退"系统设置点结束运行"。
    优先root强停: true,             // false = 一律走设置页方案(想对比两条路时才关)
    结束运行按钮: "结束运行",           // 系统设置里的"结束运行"(仅回退路径用)
    确定按钮: "确定",               // 结束运行的确认按钮(仅回退路径用)
    结束等待: 400,                 // 打开设置页/点击后的等待(ms)(仅回退路径用)
    确定延迟: 400,                 // 点确认后的等待(ms)
    最大滚动次数: 200,                // 列表最多滚动次数
    滚动等待: 800,               // 滚动后的等待(ms)
    // ======== 访客回访与等待 ========
    访客入口文本: "访客",                                    // 访客入口文本
    访客列表控件: "com.ss.android.ugc.aweme:id/wql",            // 访客列表(2026-11-07 真机: 旧 v+u 已失效; wql = RecyclerView)
    访客条目控件: "com.ss.android.ugc.aweme:id/root_layout",    // 访客条目(同日复核: 仍有效)
    访客昵称控件: "com.ss.android.ugc.aweme:id/5hd",            // 访客昵称(2026-11-07 真机: 旧 488 已失效)
    新访客标记控件: "com.ss.android.ugc.aweme:id/0q+",             // 新访客标记点(2026-11-11 实测: 旧 0td 已失效; 新标记是行首的 View id=0q+, 滚动到旧访客后该节点消失)
    访客列表回顶次数: 8,                                    // 重新进入访客页时先向上回顶, 避免沿用旧滚动位置
    页面等待: 2000,                        // 页面加载等待(ms)
    主页延迟: 1500,                    // 进访客主页后的等待(ms)
    主页返回: 800,                      // 从访客主页返回后的等待(ms)
    滚动延迟: 1500,                     // 访客列表滚动后的等待(ms)
};

// ======== 数据文件(两份, 写入方永不重叠) ========
// block_words.json: 电脑手写并 push, 手机只读 —— 固定词 广告词 + 结构版本 + 更新时间
// block_data.json:  手机写, 电脑只 pull —— 男性/老女/特征黑名单 / 已互动 / 关系快照 / 今日计数
// 两者互不写入, 所以不需要 更新时间 一套防覆盖逻辑; 只 pull 的那个永远是手机端最新。

function 记录屏蔽词日志(msg) { 写日志(日志级别.INFO, 日志上下文.MAIN, "[屏蔽词管理] " + msg); }
var 数据缓存 = null;
var 数据完整性失败 = null;
// 数据缓存: 读数据 挂上后, 刷新关注/读关系库 都直接复用它, 不会递归。
var 词表缓存 = null;
var 词表来源 = "";
var 数据默认值 = {
    结构版本: 8,
    粉丝名单: [],         // 内存缓存: 由最新关系快照算出, 不落盘
    男性名单: [],         // 男(视频流按昵称全等跳过)
    老女名单: [],         // 老女(同上)
    特征黑名单: [],       // 特征统计得出的词(昵称/文案包含即跳过)
    特征统计: {},         // 特征词 -> {男,女}(只统计已知性别)
    已互动: {},
    关系快照: null,
    今日视频数: 0,
    今日日期: ""
};
var 词表默认值 = {
    结构版本: 1,
    更新时间: 0,
    固定词: []
};

// 关注/粉丝名单不再单独落盘: 由最新关系快照现算(内存 数据.粉丝名单)。

function 刷新关注(data) {
    if (!data) return [];
    var names = [];
    var latest = 最新关系快照(读关系库());
    if (latest) names = names.concat(latest.day.粉丝 || [], latest.day.关注 || []);
    data.粉丝名单 = 去重(names);
    return data.粉丝名单;
}

// 只读主文件。.bak 主备回退已按用户定调整体删除(不保留第二份文件/第二套格式)。
// 内容必须是对象: JSON.parse 得到的 null / 数字 / 数组 / 字符串一律视为损坏,
// 不能静默退化成空库再被写回(那会把好数据覆盖掉)。
function 读取JSON(path) {
    if (!files.exists(path)) return { ok: false, missing: true, error: "文件不存在" };
    try {
        var v = JSON.parse(files.read(path));
        if (!v || typeof v !== "object" || v instanceof Array) {
            return { ok: false, error: "内容不是对象: " + (v === null ? "null" : typeof v) };
        }
        return { ok: true, data: v };
    } catch (e) {
        return { ok: false, error: e.message };
    }
}

// .bak 主备已删除(用户定调: 完全删旧兼容)。
// 仍保留 .tmp → 复读校验 → rename 顶替 的原子替换, 避免写到一半被强杀留下半个文件。

function 原子写JSON(path, data) {
    var dir = path.replace(/\/[^\/]*$/, "");
    files.ensureDir(dir + "/");
    var text = 格式化JSON(data);
    // 2026-11-07: tmp 名唯一化(带时间戳+随机数), 防两个实例用同一个 .tmp 互踩。
    var tmpPath = path + "." + (new Date().getTime()) + "." + Math.floor(Math.random() * 100000) + ".tmp";
    files.write(tmpPath, text);
    JSON.parse(files.read(tmpPath));
    var target = new java.io.File(path);
    var temp = new java.io.File(tmpPath);
    if (target.exists() && !target.delete()) throw new Error("无法删除旧文件");
    if (!temp.renameTo(target)) throw new Error("临时文件替换失败");
    return true;
}

// 读电脑手写的词表。文件不存在或损坏都不阻断运行: 广告词是软性功能,
// 坏了就当作空表, 只记日志, 让主流程照常跑。

function 读词表() {
    if (词表缓存) return 词表缓存;
    // 只认白名单字段(结构版本/更新时间/固定词), 未知键不透传 —— 旧版本兼容已整体删除。
    var tbl = Object.assign({}, 词表默认值);
    var loaded = 读取JSON(配置.词表路径);
    if (loaded.ok) {
        if (loaded.data.结构版本 !== undefined) tbl.结构版本 = loaded.data.结构版本;
        if (loaded.data.更新时间 !== undefined) tbl.更新时间 = loaded.data.更新时间;
        if (loaded.data.固定词 instanceof Array) tbl.固定词 = loaded.data.固定词;
        词表来源 = "block_words.json";
    } else {
        词表来源 = loaded.missing ? "空表(block_words.json 不存在)" : "空表(block_words.json 读取失败)";
        if (!loaded.missing) 记录屏蔽词日志("读取词表失败, 本轮无固定词: " + (loaded.error || "未知"));
    }
    if (!(tbl.固定词 instanceof Array)) tbl.固定词 = [];
    // 词表由电脑手写, 手机只读; 旧版 fixed / 屏蔽词.json 的迁移已在电脑端做完, 这里不再兼容。
    词表缓存 = tbl;
    记录屏蔽词日志("词表来自 " + 词表来源 + ", 共 " + tbl.固定词.length + " 词");
    return tbl;
}

// 读取数据文件; 首次运行时创建默认文件。内容缓存在 数据缓存, 同一轮不重复读盘。
// 固定词不在这个文件里, 读完后由 读词表() 补上, 上层 读词库 看到的仍是同一份结构。

function 读数据() {
    if (数据完整性失败) return null;
    if (数据缓存) return 数据缓存;
    var loaded = 读取JSON(配置.块数据路径);
    var data;
    if (loaded.ok) {
        data = Object.assign({}, 数据默认值);
        // 只认白名单字段(数据默认值 的键), 未知键不透传。
        Object.keys(数据默认值).forEach(function (k) {
            if (loaded.data[k] !== undefined) data[k] = loaded.data[k];
        });
        if (loaded.data.结构版本 !== undefined && Number(loaded.data.结构版本) !== 配置.画像结构版本) {
            记录屏蔽词日志("数据文件结构版本=" + loaded.data.结构版本 + ", 期望 " + 配置.画像结构版本
                + " —— 不做兼容, 请用电脑端 工具/规范数据.js 迁移后整份 push");
        }
    } else if (loaded.missing) {
        data = Object.assign({}, 数据默认值);
    } else {
        数据完整性失败 = loaded.error || "未知读取错误";
        记录屏蔽词日志("读取数据失败, 本轮禁止写入: " + 数据完整性失败);
        return null;
    }
    // 只认 v8 中文结构; 旧格式由电脑端 工具/规范数据.js 迁好再 push, 手机不做兼容。
    if (!(data.男性名单 instanceof Array)) data.男性名单 = [];
    if (!(data.老女名单 instanceof Array)) data.老女名单 = [];
    if (!(data.特征黑名单 instanceof Array)) data.特征黑名单 = [];
    if (!data.特征统计 || typeof data.特征统计 !== "object") data.特征统计 = {};
    if (!data.已互动 || typeof data.已互动 !== "object") data.已互动 = {};
    data.结构版本 = 配置.画像结构版本;
    var tbl = 读词表();
    data.固定词 = (tbl.固定词 || []).slice();

    // 清理单字符标点/符号噪声; 单字词仍保留, 由匹配器按包含匹配处理。
    var noisy = { "，": true, ",": true, "♂": true, "♀": true, "。": true, "、": true };
    var cleaned = [];
    for (var i = 0; i < data.固定词.length; i++) {
        if (!noisy[String(data.固定词[i])]) cleaned.push(data.固定词[i]);
    }
    if (cleaned.length !== data.固定词.length) {
        记录屏蔽词日志("词表里有噪声字符 " + (data.固定词.length - cleaned.length) + " 条(仅本轮回退, 请改 block_words.json)");
        data.固定词 = cleaned;
    }
    // 先把 data 挂到缓存上再做关系刷新: 刷新关注 → 读关系库 → 读数据 会立刻拿到缓存,
    // 否则三者会无限递归(2026-10-27 实测爆栈)。
    数据缓存 = data;
    刷新关注(data);
    if (loaded.missing) {
        try { 写数据(data); } catch (eWrite) { 记录屏蔽词日志("初始化数据落盘失败: " + eWrite.message); }
    }
    return data;
}

// 手机只写 block_data.json; block_words.json 一个字节都不碰。
// 注意 写数据 不写 固定词/粉丝名单: 前者是电脑的文件, 后者只做内存缓存。
// 结构版本 = 画像结构版本: 迁移器把整份文件都标成 v8, 这里不能退回写 7, 否则每轮都会被"降级"。
function 写数据(data) {
    if (数据完整性失败) {
        记录屏蔽词日志("数据完整性失败, 拒绝覆盖: " + 数据完整性失败);
        return false;
    }
    if (!data) {
        记录屏蔽词日志("拒绝写入空数据");
        return false;
    }
    try {
        刷新关注(data);
        var db = 整理关系库(data.关系快照);
        裁剪关系快照(db);
        var saveData = {};
        saveData.结构版本 = 配置.画像结构版本;
        saveData.男性名单 = data.男性名单 || [];
        saveData.老女名单 = data.老女名单 || [];
        saveData.特征黑名单 = data.特征黑名单 || [];
        saveData.特征统计 = data.特征统计 || {};
        saveData.已互动 = data.已互动 || {};
        saveData.关系快照 = db;
        saveData.今日视频数 = data.今日视频数 || 0;
        saveData.今日日期 = data.今日日期 || "";
        原子写JSON(配置.块数据路径, saveData);
        data.关系快照 = saveData.关系快照;
        数据缓存 = data;
        return true;
    } catch (e) {
        记录屏蔽词日志("写入数据失败: " + e.message);
        return false;
    }
}

// ======== 每日关系快照(block_data.json 的 关系快照 段) ========
// 结构: { 结构版本: 1, 每日: { "YYYY-MM-DD": { 时间戳, 粉丝, 关注, 互关, 粉丝数, 关注数, 互关数 } } }

// 昵称比较用归一化; 互关里存粉丝列表的原始昵称, 方便直接看。

function 互关名单(fans, follow) {
    var followSet = Object.create(null), seen = Object.create(null), out = [];
    for (var i = 0; i < follow.length; i++) {
        var fk = 归一化昵称(follow[i]);
        if (fk) followSet[fk] = true;
    }
    for (var j = 0; j < fans.length; j++) {
        var k = 归一化昵称(fans[j]);
        if (!k || seen[k] || !followSet[k]) continue;
        seen[k] = true;
        out.push(fans[j]);
    }
    return out;
}

function 安全计数(n, arr) {
    var len = (arr || []).length;

    // 页面数字可能还没刷出来(0 或 -1); 至少不能小于实际采到的条目数。
    return (typeof n === "number" && isFinite(n) && n >= 0) ? Math.max(n, len) : len;
}

function 生成关系日(fans, follow, fansCount, followCount) {
    fans = fans || [];
    follow = follow || [];
    var mutual = 互关名单(fans, follow);
    var ts = Date.now();
    return {
        时间戳: ts,
        粉丝: fans,
        关注: follow,
        互关: mutual,
        粉丝数: 安全计数(fansCount, fans),
        关注数: 安全计数(followCount, follow),
        互关数: mutual.length
    };
}

function 整理关系库(db) {
    if (!db) return { 结构版本: 1, 每日: {} };
    if (!db.结构版本) db.结构版本 = 1;
    if (!db.每日) db.每日 = {};
    return db;
}

// 关系快照只留最近 7 天: 点赞归因最多看到"进主页后第 7 天"的快照, 更老的没有读取方。
// 原实现只增不删, 文件会一直长。
function 裁剪关系快照(db, 天数) {
    var keep = 天数 || 配置.关系快照保留天数 || 30;
    if (!db || !db.每日) return db;
    var ds = Object.keys(db.每日).sort();
    while (ds.length > keep) delete db.每日[ds.shift()];
    return db;
}

function 最新关系快照(db) {
    var best = null;
    for (var d in ((db && db.每日) || {})) {
        if (!best || d > best.日期) best = { 日期: d, day: db.每日[d] };
    }
    return best;
}

// 关系快照住在 block_data.json 里, 所以读取只看 读数据(); 数据不可用时直接抛错, 不返回空库。
// 旧 关系快照.json / followNames / fansNames 已由电脑端迁进 v7 的 block_data.json, 手机不再兼容。

function 读关系库() {
    var data = 读数据();
    if (!data) throw new Error("关系快照不可用: " + (数据完整性失败 || "unknown"));
    var db = 整理关系库(data.关系快照);
    data.关系快照 = db;
    return db;
}

// 写入某天的快照; 同一天默认保留首份, 旧版迁移快照与 强制更新关系快照 可以覆盖。

function 保存关系日(date, fans, follow, fansCount, followCount, overwrite) {
    var db = 读关系库();
    var old = db.每日[date];
    if (old && !overwrite) {
        记录屏蔽词日志("今天已有关系快照，保留首份，不覆盖");
        return old;
    }
    var day = 生成关系日(fans, follow, fansCount, followCount);
    db.每日[date] = day;
    裁剪关系快照(db);
    改数据(function (data) { data.关系快照 = db; });
    刷新关注缓存();
    return day;
}

function 刷新关注缓存() {
    if (!数据缓存) return;
    刷新关注(数据缓存);
}

// 字符串数组压缩成一行 8 个元素, 让 JSON 方便人工翻看和对比。

function 格式化JSON(data) {
    var json = JSON.stringify(data, null, 2);
    var lines = json.split('\n');
    var out = [];
    var i = 0;
    while (i < lines.length) {
        var 加行 = lines[i];
        var m = 加行.match(/^(\s+"[^"]+": )\[$/);
        if (m) {
            var items = [];
            i++;
            while (i < lines.length) {
                var t = lines[i].trim();
                if (t === ']' || t === '],') break;
                items.push(t.replace(/,$/, ''));
                i++;
            }
            out.push(加行);
            for (var j = 0; j < items.length; j += 8) {
                var chunk = items.slice(j, j + 8);
                var itemLine = '    ' + chunk.join(', ');
                if (j + 8 < items.length) itemLine += ',';
                out.push(itemLine);
            }
            out.push(lines[i]);
            i++;
        } else {
            out.push(加行);
            i++;
        }
    }
    return out.join('\n');
}

// 去重, 保持首次出现的顺序。

function 去重(arr) {
    // Object.create(null): 昵称可能是 constructor/toString/__proto__, 普通对象会命中原型链被误判为"已存在"。
    var seen = Object.create(null), res = [];
    for (var i = 0; i < arr.length; i++) {
        if (!seen[arr[i]]) { seen[arr[i]] = true; res.push(arr[i]); }
    }
    return res;
}

// ======== 通用小工具 ========

// 找可见控件: timeout 是 findOne 的轮询超时, hardMs 是整次调用的硬上限。
// findOne 的超时只在两次轮询之间检查, 单次整树遍历实测能跑 5~6 秒, 所以容器类查询要单独给大上限。
function 找可见控件(sel, timeout, hardMs) {
    var ms = timeout || 配置.控件查询默认超时;
    var hard = Number(hardMs) || Math.min(配置.普通查询硬超时 || 配置.控件查询硬上限兜底, Math.max(800, ms + 750));
    try {
        return 限时执行(function () { return sel.visibleToUser(true).findOne(ms); },
            hard, "visible_" + ms);
    } catch (e) {
        if (是查询超时(e)) throw e;
        return null;
    }
}

function 返回上页(delay) { back(); sleep(delay || 配置.返回上页默认延迟); }

// 回收节点后返回结果, 避免一直持有已经离开屏幕的控件。

function 回收并返回(container, result) { if (container) container.recycle(); return result; }

// 读-改-写: 数据不可信时直接失败, 不拿空库覆盖正式文件。

function 改数据(fn) {
    var data = 读数据();
    if (!data) throw new Error("数据文件不可用: " + (数据完整性失败 || "unknown"));
    fn(data);
    if (!写数据(data)) throw new Error("数据写入失败");
}

// 按坐标点击(比 node.click() 更耐受"不可点击"状态): 取 bounds 中心。
// 2026-10-28 真机实测(小米10 1080x2340, AutoJs6 6.7.0): 抖音"底部页签"的 TextView
//(desc "我，按钮") clickable=false 且 bounds 只有 3px 高([943,2203][989,2206]),
// 点它自身坐标会落空甚至会误触到别处; 真正可点的是向上第 6 层的 FrameLayout
//([864,2162][1080,2296], clickable=true)。所以一律向上找可点祖先、点它的中心。
// 访客/粉丝那类标签(desc/text)第 1 层就是可点祖先, 同一套逻辑也覆盖。

function 按坐标点击(node, val) {
    // 自身可点就直接用; 不可点就向上找可点祖先(底部页签要 6 层, 见上方实测)。
    var target = null;
    try { if (node.clickable && node.clickable()) target = node; } catch (e0) { }
    if (!target) target = 可点祖先(node, 6);
    if (!target) {
        记录屏蔽词日志("点击 " + val + ": 无自身/祖先可点控件, 退回自身坐标");
        target = node;
    }
    var b = target.bounds();
    if (!b || (b.right - b.left <= 0 && b.bottom - b.top <= 0)) { 记录屏蔽词日志("控件无尺寸: " + val); return false; }
    // 祖先在"我"页/设置页时可能被挤出屏幕, bounds 落到负坐标; 直接 click 会抛异常并打断主循环,
    // 所以越界就改用 node.click(), 由无障碍按控件本身去点。
    var cx = b.centerX(), cy = b.centerY();
    if (cx < 0 || cy < 0 || cx >= device.width || cy >= device.height) {
        try {
            if (target.clickable && target.clickable()) return target.click();
            var p = 可点祖先(target, 3);
            if (p) return p.click();
        } catch (e) { }
        记录屏蔽词日志("控件在屏幕外且无法按控件点击: " + val + " @ " + cx + "," + cy);
        return false;
    }
    记录屏蔽词日志("点击 " + val + " @ " + cx + "," + cy);
    return click(cx, cy);
}

// 先按可见性找控件, 找不到再裸找一次。
// 实测"我，按钮"是底部页签, 拿不到可见性, 只有裸找能命中。

function 点控件(type, val, opts) {
    opts = opts || {};
    var t = opts.timeout || 2000;
    var node = (type === "desc" ? desc(val) : text(val)).visibleToUser(true).findOne(t);
    if (!node) node = (type === "desc" ? desc(val) : text(val)).findOne(t);
    if (!node) { 记录屏蔽词日志("未找到: " + val); return false; }
    if (opts.useParent) { var p = node.parent(); if (p) node = p; }
    return 按坐标点击(node, val);
}

// 从节点向上找最近的可点击祖先(标签本身常不可点, 可点的是外层容器)。

function 可点祖先(node, maxUp) {
    var n = node, lim = maxUp || 4;
    for (var i = 0; i < lim && n; i++) {
        try { if (n.clickable && n.clickable()) return n; } catch (e) { return null; }
        n = n.parent();
    }
    return null;
}

// 轮询: fn() 为真立即返回, 最多等 tries * gap 毫秒。

function 等到(fn, tries, gap) {
    for (var i = 0; i < (tries || 配置.等待默认轮次); i++) {
        if (fn()) return true;
        sleep(gap || 配置.等待默认间隔);
    }
    return fn();
}

// 无障碍选择器是同步调用, findOne(timeout) 也可能被单次整树遍历拖住。
// 把危险查询放到短线程里, 主线程只等到硬截止时间。
// 用 threads.lock() 做闩锁: 工作线程做完就 unlock, 主线程 tryLock 立即醒来,
// 不再像以前那样 20ms 一轮 sleep 轮询(每个视频 7 次包裹, 空转能吃掉上百毫秒)。
// 锁的语义各版本不完全一样(有的锁不允许跨线程 unlock), 所以启动后探测一次, 不通就退回轻量轮询。
// 探测 threads.lock() 能否"主线程持锁、工作线程释放"。结果缓存, 只跑一次。
var 锁探测结果 = null;
function 锁可用() {
    if (锁探测结果 !== null) return 锁探测结果;
    锁探测结果 = false;
    try {
        if (typeof threads === "undefined" || !threads || typeof threads.lock !== "function") return false;
        var g = threads.lock();
        if (!g) return false;
        g.lock();
        var released = false;
        var t = threads.start(function () {
            try { g.unlock(); released = true; } catch (e0) { }
        });
        var got = false;
        try { got = g.tryLock(300); } catch (e1) { got = false; }
        try { t.interrupt(); } catch (e2) { }
        if (got) { try { g.unlock(); } catch (e3) { } }
        锁探测结果 = !!(got && released);
    } catch (e4) { 锁探测结果 = false; }
    if (!锁探测结果) 警告("线程锁不可用, 限时执行退回轮询等待");
    return 锁探测结果;
}

function 限时执行(fn, timeout, label) {
    var ms = Math.max(50, Number(timeout) || 1000);
    if (typeof threads === "undefined" || !threads || !threads.start) return fn();
    if (运行状态.quit) throw new Error("query_timeout:" + (label || "query") + ":quit");
    var box = { done: false, value: null, error: null };
    var gate = 锁可用() ? threads.lock() : null;
    if (!gate) {

        // 退路: 轻量轮询, 间隔压到 1ms(睡眠会主动让出 CPU, 不会烧满)
        var w0 = threads.start(function () {
            try { box.value = fn(); }
            catch (e0) { box.error = e0; }
            finally { box.done = true; }
        });
        var d0 = Date.now() + ms;
        while (!box.done && Date.now() < d0 && !运行状态.quit) {
            try { sleep(1); } catch (eSleep0) { break; }
        }
        if (!box.done) {
            try { w0.interrupt(); } catch (eInt0) { }
            throw new Error("query_timeout:" + (label || "query") + ":" + ms + "ms");
        }
        if (box.error) throw box.error;
        return box.value;
    }
    gate.lock();   // 主线程先持锁, 工作线程结束时释放
    var worker = threads.start(function () {
        try { box.value = fn(); }
        catch (e) { box.error = e; }
        finally {
            box.done = true;
            try { gate.unlock(); } catch (eUnlock) { }
        }
    });

    // 分片等(200ms 一片): 正常情况锁一释放就立刻返回, 分片只在超时时才有意义,
    // 作用是还让主线程能看见 退出标志。
    var got = false, remain = ms;
    while (remain > 0 && !运行状态.quit) {
        var slice = Math.min(200, remain);
        var t0 = Date.now();
        try { got = gate.tryLock(slice); } catch (eTry) { got = false; }
        if (got) break;
        remain -= Math.max(1, Date.now() - t0);
    }
    if (got) { try { gate.unlock(); } catch (eUnlock2) { } }
    if (!got || !box.done) {
        try { worker.interrupt(); } catch (eInterrupt) { }
        throw new Error("query_timeout:" + (label || "query") + ":" + ms + "ms");
    }
    if (box.error) throw box.error;
    return box.value;
}

function 是查询超时(e) {
    return /^query_timeout:/.test(String(e && e.message || ""));
}

// 超时标签: query_timeout:<label>:<ms>ms

function 查询超时标签(e) {
    var m = /^query_timeout:([^:]*)/.exec(String(e && e.message || ""));
    return m ? m[1] : "";
}

// 只有"主页级重查询"超时才值得立即重启应用(整屏扫描/合并查询, 慢一次往往就是无障碍树卡住)。
// 单个控件查询偶发超时不算卡死: 交给连续失败计数, 免得一次抖动白送 10~15 秒重启。
// 标签在第一个冒号处截断(id:xxx 只剩 id), 所以按段名比较。

function 是重查询超时(e) {
    var label = 查询超时标签(e);
    if (!label) return false;
    return label.indexOf("profile_") === 0
        || label.indexOf("snapshot_") === 0
        || label === "id";
}

// ======== "我"页与关注/粉丝列表 ========
// 列表项带 iv_avatar 的就不是"我"页; 否则认"编辑主页"/"粉丝"标签。

function 在用户列表页() {
    return !!id(配置.头像控件).visibleToUser(true).findOne(200);
}

function 在我的页() {
    if (在用户列表页()) return false;
    return !!(text("编辑主页").visibleToUser(true).findOne(200) || text("粉丝").visibleToUser(true).findOne(200));
}

function 等我的页(tries) { return 等到(在我的页, tries || 配置.我的页重试, 配置.我的页间隔); }

// 进入"关注"/"粉丝"列表页: 点可点祖先, 但走**无障碍 click()** 而不是坐标。
// 2026-10-28 真机实证: 悬浮窗在 (50,300) 时实际 frame=[17,357][586,696], 正好盖住"我"页
// 关注/粉丝统计行中心(417/570,669)。坐标 click() 返回 true 却点不到抖音(连续 9 轮
// "点了关注没进去"); 旧版点标签自身(417,700)恰在窗外, 所以 10-27 前一直能进。
// 改用 target.click() 绕过悬浮窗(与访客点头像 avatar.click() 同一路径): 关注 1754ms /
// 粉丝 1690ms 进列表。仍只点一次; 无障碍动作发不出去时才退回坐标一次, 不循环换招。
function 点可点祖先(node, val) {
    var target = 可点祖先(node, 6);
    if (target) {
        var ok = false;
        try { ok = target.click(); } catch (e) { ok = false; }
        记录屏蔽词日志("点击 " + val + " [无障碍] => " + ok);
        if (ok) return true;
    }
    return 按坐标点击(node, val);
}

function 打开用户列表页(labelText) {
    var node = text(labelText).visibleToUser(true).findOne(3000);
    if (!node) { 记录屏蔽词日志("未找到" + labelText + "标签"); return false; }
    if (!点可点祖先(node, labelText)) { 记录屏蔽词日志(labelText + " 点击失败"); return false; }
    // 列表要联网加载: 真机 1.7~2.1 秒才出头像, 给到 ~8 秒再判失败。
    if (等到(在用户列表页, 12, 500)) { 记录屏蔽词日志("已进入" + labelText + "列表"); return true; }
    记录屏蔽词日志("点了" + labelText + "没进去, 放弃本次");
    return false;
}

// 优先让列表控件自己滚; 没有列表时按坐标滑。

function 滚动列表(opts) {
    opts = opts || {};
    if (运行状态.quit) return;
    // 2026-11-10: 允许指定 x —— 悬浮窗(framed 约 [17,357]-[586,696])正好压在中线 x=540 的滑动路径末端,
    // 实测同一手势 x=540 不滚动、x=918 滚得动。列表页滑动要么走 list.scrollForward(), 要么绕开悬浮窗。
    var x = opts.x || 运行状态.screenWidth / 2;
    var list = id(opts.listId || 配置.滚动列表控件).visibleToUser(true).findOne(500);
    if (list) list.scrollForward();
    else swipe(x, opts.yFrom || 运行状态.screenHeight * 0.7, x, opts.yTo || 运行状态.screenHeight * 0.3, opts.dur || 300);
    智能等待(opts.delay || 配置.滚动等待);
    看门狗心跳("滚动列表-" + (opts.listId || "默认"));
}

// 批次收尾: 缓冲落盘 + 日志。

function 结束批次() { 刷新批次(); 刷新日志(); }

// 只接受 YYYY-MM-DD 且能解析的日期。

function 是否有效日期(s) {
    if (!/^\d{4}-\d{2}-\d{2}$/.test(s)) return false;
    // new Date("2026-02-31") 会被规范化成 3 月 3 日而不返回 NaN, 必须回读三段比对。
    var d = 转本地日期(s);
    return d.getFullYear() === parseInt(s.slice(0, 4), 10)
        && d.getMonth() + 1 === parseInt(s.slice(5, 7), 10)
        && d.getDate() === parseInt(s.slice(8, 10), 10);
}

// 按本地时区解析日期, 避免 new Date("YYYY-MM-DD") 被当成 UTC。

function 转本地日期(str) {
    var p = str.split('-');
    return new Date(parseInt(p[0]), parseInt(p[1]) - 1, parseInt(p[2]));
}

// 删除超过保留天数的"已互动"分组; 返回是否有改动。

function 清理过期(data, days) {
    if (!data.已互动) return false;
    var expire = new Date();
    expire.setDate(expire.getDate() - days);
    var changed = false;
    for (var d in data.已互动) {
        // 用 < 而不是 <=: 恰好 N 天的分组算"保留 N 天"的边界内, 与 读词库 的 >= 口径一致。
        if (是否有效日期(d) && 转本地日期(d) < expire) {
            delete data.已互动[d];
            changed = true;
            记录屏蔽词日志("删除过期分组: " + d);
        }
    }
    return changed;
}

// 汇总当前生效的屏蔽词: 固定词 / 关注 / 粉丝 / 性别年龄 / 未过期的已互动。

function 读词库(expireDays) {
    var days = expireDays !== undefined ? expireDays : 配置.过期天数;
    var data = 读数据();
    if (!data) throw new Error("屏蔽词数据不可用: " + (数据完整性失败 || "unknown"));
    if (清理过期(data, days)) 写数据(data);
    var result = {
        固定词: (data.固定词 || []).slice(),
        粉丝名单: (data.粉丝名单 || []).slice(),
        男性名单: (data.男性名单 || []).slice(),
        老女名单: (data.老女名单 || []).slice(),
        特征黑名单: (data.特征黑名单 || []).slice(),
        已互动: {}
    };
    var expireDate = new Date();
    expireDate.setDate(expireDate.getDate() - days);
    for (var d in data.已互动) {
        if (是否有效日期(d) && 转本地日期(d) >= expireDate) {
            result.已互动[d] = (data.已互动[d] || []).slice();
        }
    }
    return result;
}

// 已互动按天分组({日期: [昵称]}), 统计规模时才需要摊平。
function 已互动词数(obj) {
    var n = 0;
    for (var d in (obj || {})) n += (obj[d] || []).length;
    return n;
}

// 结束应用。2026-11-07 起: **先走 root 直停(su + am force-stop)**, 失败才回退下面的设置页方案。
// 设置页方案(2026-10-28 的实施, 保留为回退路径): 不依赖提权 —— 提权通道会因应用被关/重启丢权限(那是 Shizuku 的问题)。
// 旧实现的坑: 靠 app.openAppSetting 打开设置页找"结束运行"按钮, 若设置页残留在别的页面(如
//   MiuiAccessibilitySettingsActivity) 就找不到按钮, 旧代码"按应用已结束处理"直接 return true, 静默失败。
// 本次修三处:
//   (1) 不再静默成功: 按钮不可点 / 点击失败 / 找不到按钮 / 校验没过, 一律 return false。
//   (2) 处理设置页残留: 进入前先回退到设置根再 openAppSetting; 找不到按钮时再回退一次重开。
//   (3) 结果校验: 停完确认不再停留在抖音(用 currentPackage 判断, 不依赖提权)。
function 在抖音(pkg) { try { return currentPackage() === (pkg || 应用包名); } catch (e) { return false; } }
// 打开 App 设置页: 先按 back 退到设置根, 再 openAppSetting, 降低"落在残留页"的概率。
function 打开应用设置页(pkg) {
    for (var i = 0; i < 3; i++) { try { back(); } catch (e) { } sleep(300); }
    sleep(300);
    app.openAppSetting(pkg);
    sleep(配置.结束等待);
}

// 点"结束运行"并按需点"确定"。
// 返回值同时给"是否点到"和"按钮自身状态", 因为 MIUI 设置页里
// **"结束运行"按钮禁用 = 目标应用本来就没在运行**(2026-11-01 真机 dump 确认: enabled="false")。
//   clicked : true = 点击动作已发出(仍需外层校验)
//   seen    : 找到了"结束运行"按钮(说明设置页是对的)
//   enabled : 按钮是否可点
function 点结束运行() {
    var stopBtn = desc(配置.结束运行按钮).visibleToUser(true).findOne(1500);
    if (!stopBtn) return { clicked: false, seen: false, enabled: false };
    var 可点 = false;
    try { 可点 = !!(stopBtn.enabled() && stopBtn.clickable()); } catch (e0) { 可点 = false; }
    if (!可点) return { clicked: false, seen: true, enabled: false };
    if (!stopBtn.click()) return { clicked: false, seen: true, enabled: true };
    sleep(配置.结束等待);
    var confirmBtn = text(配置.确定按钮).clickable(true).enabled(true).findOne(1500);
    if (confirmBtn) { confirmBtn.click(); sleep(配置.确定延迟); }
    return { clicked: true, seen: true, enabled: true };
}

// 结束目标应用。
// 语义(2026-11-01 用户定调): 只要"结束运行"页是正确的, **点了就结束**:
//   ① 按钮可点      → 点它(有确认框就点确定), 再看抖音是否真退到后台;
//   ② 按钮禁用      → 说明应用本来就没在跑 → 直接算已结束, **不重开设置页、不再点第二次**;
//   ③ 找不到按钮    → 设置页没落到正确位置(残留页/被遮挡): 重开一次再试, 仍失败就明确记失败。
// 旧写法 ②③ 不分, 一律"重开设置页再点一次", 冷启动时经常白多花 5~8 秒, 还会把
// 这轮的正常启动拖进动画里, 造成后面"未找到首页按钮"。
function 结束应用(pkg) {
    if (运行状态.quit) return false;
    if (强停应用(pkg)) {
        console.log("[强制停止] 完成(root force-stop)");
        日志("强制停止成功: " + pkg + " (root force-stop)");
        return true;
    }
    日志("强制停止: root 通道不可用, 回退设置页方案");
    return 结束应用_设置页(pkg);
}

// 强停(2026-11-07 用户授权, 设备已 root): su + am force-stop, 不再进系统设置点"结束运行"。
// 为什么现在可行: 决策表 2026-10-28 废弃的是 **Shizuku** 的 force-stop —— 它自己一被杀就丢权限;
//   Magisk 的 su 授权持久, 实测 AutoJs6 内 shell("id", true) 61ms 拿到 uid=0, force-stop 抖音 212ms。
// 返回 true = 已确认不在运行; false = 没 root / 命令失败 → 调用方回退设置页方案(旧路保留, 不删)。
function 强停应用(pkg) {
    if (!配置.优先root强停) return false;
    if (typeof shell !== "function") return false;   // 单测桩里没有 shell → 自然走设置页路径
    var r = null;
    try { r = shell("am force-stop " + pkg, true); } catch (e) { return false; }
    if (!r || r.code !== 0) return false;
    // pidof 退出码非 0 = 没有该进程(实测 code=1 且无输出), 比解析 stdout 稳
    for (var i = 0; i < 4; i++) {
        var p = null;
        try { p = shell("pidof " + pkg, true); } catch (e2) { return false; }
        if (p && p.code !== 0) return true;
        sleep(250);
    }
    return false;
}

// 设置页方案(2026-10-28 的实施, 保留为 root 不可用时的回退路径)。
function 结束应用_设置页(pkg) {
    打开应用设置页(pkg);
    if (运行状态.quit) return false;
    var r = 点结束运行();
    if (r.clicked) {
        日志("强制停止: 已点击'结束运行'");
    } else if (r.seen && !r.enabled) {
        // 按钮禁用 = 没在运行。这不是失败, 也不需要第二次。
        back(); sleep(500); home();
        日志("强制停止: 应用本来就没在运行(按钮禁用), 视为已结束");
        return true;
    } else if (!r.seen) {
        // 只有"根本没找到按钮"才值得重开一次设置页(残留页兜底)。
        日志("强制停止: 未找到'结束运行'按钮, 重开设置页重试一次");
        打开应用设置页(pkg);
        if (运行状态.quit) return false;
        r = 点结束运行();
        if (r.seen && !r.enabled) {
            back(); sleep(500); home();
            日志("强制停止: 应用本来就没在运行(按钮禁用), 视为已结束");
            return true;
        }
        if (!r.clicked) {
            back(); sleep(500); home();
            if (运行状态.report) 运行状态.report.停止失败++;
    记日志错误("强制停止失败: 设置页没有'结束运行'按钮(重试后仍然如此), 直接启动");
            return false;
        }
    } else {
        // 找到了但点不动(极少: 点击事件被吞)
        back(); sleep(500); home();
        if (运行状态.report) 运行状态.report.停止失败++;
        记日志错误("强制停止失败: '结束运行'按钮点不动, 直接启动");
        return false;
    }
    if (运行状态.quit) return false;
    back(); sleep(500); home();
    // 校验: 停完不应还停在抖音(前台包名). 给系统一点回收时间。
    var ok = false;
    for (var k = 0; k < 4; k++) { if (!在抖音(pkg)) { ok = true; break; } sleep(500); }
    if (!ok) { if (运行状态.report) 运行状态.report.停止失败++; 记日志错误("强制停止失败: 结束后仍在 " + pkg + " 前台"); return false; }
    console.log("[强制停止] 完成(设置页方案)");
    日志("强制停止成功: " + pkg + " (设置页方案)");
    return true;
}

// 头像的 desc 形如"昵称头像", 去掉后缀就是用户名。

function 从头像取昵称(avatar) {
    var d = avatar.desc();
    if (d && d.indexOf("头像") === d.length - 2) {
        return d.substring(0, d.length - 2).trim();
    }
    return null;
}

// 收集当前列表页的全部用户名: 边滑边收, 连续 3 次没有新增就停。

function 收集昵称() {
    // Object.create(null): 昵称可能是 constructor/toString, 普通对象会命中原型链被当成"已收集"。
    var nameSet = Object.create(null);
    var lastCount = 0, noChangeTimes = 0;
    记录屏蔽词日志("开始收集用户名...");

    // 读当前这一屏: 收集昵称 + 回收节点, 返回累计去重后的条数。
    function 收集一屏() {
        var avatars = 限时执行(function () {
            return id(配置.头像控件).visibleToUser(true).find() || [];
        }, 配置.普通查询硬超时 || 3000, "relation_avatars");
        try {
            for (var j = 0; j < avatars.length; j++) {
                var name = 从头像取昵称(avatars[j]);
                if (name) nameSet[name] = true;
            }
        } finally {
            // 节点必须回收: 200 轮滚动不回收会持续泄漏无障碍节点。
            for (var k = 0; k < avatars.length; k++) { try { avatars[k].recycle(); } catch (eR) { } }
        }
        return Object.keys(nameSet).length;
    }

    // 等列表渲染出第一批头像, 别用死等(列表页要几秒才出内容, 早滑等于白滑)
    // 2026-11-10: 800ms 太短 —— 页面转场没结束就滑, 滑动会被吃掉, 于是每轮读到同一屏(7~8 人)直接退出。
    等到(在用户列表页, 10, 400);
    智能等待(Math.max(配置.滚动等待, 1500));
    try {
        for (var i = 0; i < 配置.最大滚动次数; i++) {
            if (运行状态.quit) break;
            var curSize = 收集一屏();
            if (curSize > lastCount) {
                lastCount = curSize;
                noChangeTimes = 0;
            } else {
                // 2026-11-10 修: 原来是"人数没变就记一次, 连续 3 次退出"。真机实测滑一屏后
                // 需要 ~2.5s 才渲染出新行(800ms 读到还是上一屏) → 连续 3 次就退出, 只采到第一屏 7~8 人
                // (而实际 关注 64 / 粉丝 135)。改为: 没长先多等一拍再读一次, 仍没长才记一次。
                智能等待(1200);
                var again = 收集一屏();
                if (again > curSize) { lastCount = again; noChangeTimes = 0; }
                else if (++noChangeTimes >= 3) break;
            }
            // 滑得更"实"一点, 并且**绕开悬浮窗**: 实测同一手势 x=540(中线) 被悬浮窗末端吃掉、x=918 能滚。
            滚动列表({ x: Math.round(运行状态.screenWidth * 0.85), dur: 500, delay: 1500 });
        }
    } catch (e) {
        // 查询硬超时会从 限时执行 抛出; 不能把它和"返回我页"一起丢掉, 否则脚本停在列表页。
        记录屏蔽词日志("收集昵称中断: " + e.message);
    } finally {
        记录屏蔽词日志("收集完成，共 " + lastCount + " 个用户名");
        返回上页(1500);
    }
    return Object.keys(nameSet);
}

// 启动时采关注/粉丝并写当日关系快照; 当天已有快照就保留首份, 不重复滚动。

function 更新词库(keepAppOpen) {
    记录屏蔽词日志("开始获取关注和粉丝列表...");
    try {
        结束应用(应用包名);
        sleep(2000);
        app.launchPackage(应用包名);
        sleep(3000);
        运行状态.appOpen = true;   // 抖音已被本轮拉起, 视频阶段可以 预热启动 复用
        if (!点控件("desc", "我，按钮", { timeout: 3000 })) throw new Error("无法点击'我'");

        // 等"我"页真的渲染出来再读数、再点: 死等 2 秒时页面还在转场, 点下去会石沉大海。
        if (!等我的页(10)) 警告("'我'页 5 秒内没确认出来, 继续尝试");
        function 按标签取数(labelText) {
            var label = text(labelText).visibleToUser(true).findOne(2000);
            if (!label) return -1;
            var container = label.parent();
            if (!container) return -1;
            var countNode = container.findOne(textMatches(/^\d+$/));
            return countNode ? parseInt(countNode.text(), 10) : -1;
        }
        var followCount = 按标签取数("关注");
        var fansCount = 按标签取数("粉丝");
        记录屏蔽词日志("当前关注: " + followCount + ", 粉丝: " + fansCount);
        var relation = 读关系库();
        var today = 今日字符串();
        var todaySnap = relation.每日[today] || null;
        var force = !!配置.强制更新关系快照;

        // 每天只留首份快照: 当天已经采过就直接跳过, 中途重启也不改基线。
        // 只有 强制更新关系快照 会重采覆盖。
        if (todaySnap && !force) {
            记录屏蔽词日志("今天已有关系快照，保留首份，跳过更新");
            return;
        }
        if (force && todaySnap) 记录屏蔽词日志("FORCE_UPDATE_WORDS 开启，覆盖今日关系快照");

        // 走到这里只有两种情况: 当天还没有快照, 或强制重采; 关注和粉丝都要采全。
        if (followCount < 0) 警告("关注数没读到, 按实际列表长度记录");
        if (fansCount < 0) 警告("粉丝数没读到, 按实际列表长度记录");
        var msg = [];
        var followNames = todaySnap ? (todaySnap.关注 || []).slice() : [];
        var fansNames = todaySnap ? (todaySnap.粉丝 || []).slice() : [];
        记录屏蔽词日志("关注列表需要更新");
        if (!打开用户列表页("关注")) throw new Error("无法进入关注列表");
        followNames = 收集昵称();
        msg.push("关注 " + followNames.length + " 个");
        记录屏蔽词日志("粉丝列表需要更新");
        if (!等我的页(8)) 警告("回'我'页没确认, 直接试点粉丝标签");
        if (!打开用户列表页("粉丝")) throw new Error("无法进入粉丝列表");
        fansNames = 收集昵称();
        msg.push("粉丝 " + fansNames.length + " 个");
        var saveFollowCount = followCount >= 0 ? followCount : followNames.length;
        var saveFansCount = fansCount >= 0 ? fansCount : fansNames.length;
        保存关系日(today, fansNames, followNames, saveFansCount, saveFollowCount, force);
        toast("关系快照已更新：" + msg.join("，"));
    } catch (e) {
        记录屏蔽词日志("更新失败: " + e.message);
        toast("词库更新失败: " + e.message);
    } finally {
        // 关了应用就必须复位: 否则主流程会以为抖音还开着, 走 预热启动 白等约 3 秒才发现点不到首页按钮。
        if (!keepAppOpen) { 结束应用(应用包名); 运行状态.appOpen = false; sleep(1000); }
    }
}

// ======== 运行状态(只在内存, 不落盘) ========

var 运行状态 = {
    paused: false,
    quit: false,
    useNearby: 配置.从附近开始,
    successBuffer: [],
    maleBuffer: [],        // 待落盘的男名单
    oldFemaleBuffer: [],   // 待落盘的老女名单
    profileBuffer: [],
    eventBuffer: [],
    jsonlWrites: 0,
    profileFlushed: 0,
    eventFlushed: 0,
    homeVisits: 0,
    softSwitches: 0,
    hardRestarts: 0,
    visitorLikeStats: { captured: 0, scored: 0, eligible: 0, preview: 0, 选中: 0, likeOk: 0 },
    exitReason: "",
    lastJsonlFlushAt: Date.now(),
    lastFlushAt: Date.now(),
    watchdogEnabled: false,
    watchdogPaused: false,
    watchdogLast: Date.now(),
    watchdogStage: "启动",
    watchdogThread: null,
    blockCache: null,
    blockDirty: false,
    特征统计待落盘: 0, // 特征统计累积计数(批次落盘时统一写 block_data)
    appOpen: false,        // 前置任务(更新词库/访客回访)是否已拉起抖音 → 决定 预热启动 还是冷启动
    lastAuthor: null,      // 上一个作者名: 用来识别"滑动被吃掉"(补滑判据)
    perf: { distMs: -1 },  // 当前视频的分段计时(只用于诊断日志)
    perfRun: {             // 本轮累计计时(内存报告用; 日志里也保留逐视频分段行)
        activeMs: 0, activeVideos: 0,
        readyMs: 0, capMs: 0, backMs: 0, distMs: 0, findMs: 0, authorMs: 0,
        clickMs: 0, slideMs: 0, entries: 0
    },
    distProbeLeft: 10,     // 诊断: 前 10 个视频记录距离来自哪个节点
    距离连续未命中: 0,      // 连续多少条视频没找到距离节点
    距离停用: false,        // 达到上限后本轮不再查距离(每次运行从 false 开始)
    dumpCount: 0,          // 诊断: 本轮到目前存了几份失败现场(上限 5, 别把存储写满)
    backOnFeed: true,      // 上一次返回后是否确认在视频流: 没确认就不盲目下滑
    deviceReady: false,
    savedBrightness: null,
    savedBrightMode: null,
    savedVolume: null,
    floatWin: null,
    screenWidth: 0,
    screenHeight: 0,
    runId: null,
    randomSeed: 0,
    randomState: 0,
    pageTabPos: {},
    floatStage: "",
    visitorStats: { total: 0, captured: 0, captureFailed: 0, maleAdded: 0, maleDuplicate: 0, eligible: 0, preview: 0, 选中: 0, likeOk: 0, 对照组: 0 },
    // 只留"按人取最后一条"的年龄索引(女性年龄统计用); 不建人物索引, 不算唯一人数。
    profileAgeLoaded: false,
    profileAgeFailures: 0,
    profileAgeByKey: {},
    femaleAgeStats: null,
    femaleAgeDirty: true,
    profileScanCount: 0,
    // 回访点赞: 当天的选中/成功计数, 以及跨天去重(视频流已不点赞)
    likeDay: "",
    likeSelectedToday: 0,
    likeOkToday: 0,
    likeEventsLoaded: false,
    selectedKeysToday: {},
    likedKeys: {},
    // 本 run 的目标画像计数: 报告直接读内存, 不读文件也不读日志行
    profileStats: {
        n: 0, extractOk: 0,
        性别: { male: 0, female: 0, unknown: 0 },
        ageKnown: 0, ageBin: {},
        femaleAgeKnown: 0, femaleAgeBin: {},
        ip: {},
        targetHit: 0,
        oldFemaleAdded: 0,
        scoreTier: { high: 0, mid: 0, low: 0 }
    },
    batchIndex: 0,         // 已在批次边界累计的批次数(用于页面切换间隔)
    swipeFallbackLogged: false
};

// ======== 日志 ========
var 日志级别 = { INFO: "INFO", WARN: "WARN", ERROR: "ERROR" };
var 日志上下文 = { MAIN: "main", VIDEO: "video" };
var 日志缓冲 = [];
var 日志刷新条数 = 5;              // 最多缓冲 5 行, 视频结束/异常/退出时强制落盘
var 日志刷新间隔 = 500;
var 上次刷新时刻 = Date.now();

// 日志时间与列对齐用的小函数。

function 右侧补齐(s, len) { return (s + "          ").slice(0, len); }
function 补两位(n) { return n < 10 ? "0" + n : "" + n; }
function 补三位(n) { return n < 100 ? (n < 10 ? "00" + n : "0" + n) : "" + n; }
// 日期字符串 yyyy-MM-dd; 关系快照按天分组、勋章按天计数都以它为准。
function 今日字符串(d) {
    d = d || new Date();
    return d.getFullYear() + "-" + 补两位(d.getMonth() + 1) + "-" + 补两位(d.getDate());
}
function 时间戳转日期(ts) {
    return 今日字符串(new Date(ts));
}
function 格式化时间(d) {
    return d.getFullYear() + "-" + 补两位(d.getMonth() + 1) + "-" + 补两位(d.getDate()) +
        " " + 补两位(d.getHours()) + ":" + 补两位(d.getMinutes()) + ":" +
        补两位(d.getSeconds()) + "." + 补三位(d.getMilliseconds());
}

function 写日志(level, ctx, msg) {
    var 加行 = "[" + 格式化时间(new Date()) + "] [" + 右侧补齐(level, 5) + " ] [" + 右侧补齐(ctx, 6) + "] " + msg;
    if (配置.调试输出) console.log(加行);
    else if (应输出生产控制台(level, msg)) console.log("[" + 格式化时间(new Date()) + "] " + msg);
    日志缓冲.push(加行);
    if (level === 日志级别.ERROR || 日志缓冲.length >= 日志刷新条数 ||
        (日志缓冲.length > 0 && Date.now() - 上次刷新时刻 >= 日志刷新间隔)) {
        刷新日志();
    }
}

function 应输出生产控制台(level, msg) {
    if (!配置.生产控制台) return false;
    if (level === 日志级别.ERROR) return true;
    if (/^(=== BUILD|当前参数:|=== SCRIPT_START|=== SCRIPT_END|=== 收到退出|=== 达到最大主页访问数|任务结束|本轮统计:|启动就绪:|复用启动就绪:|重启应用|准备就绪|页面验证:|页面回退:|本批已完成|新批次目标|下次进入:|保持页面:|软切换|连续失败)/.test(msg)) return true;
    var vm = msg.match(/^--- 第 (\d+) 个视频/);
    return !!(vm && parseInt(vm[1], 10) % Math.max(1, 配置.生产控制台步长 || 20) === 0);
}

function 日志(msg) { 写日志(日志级别.INFO, 日志上下文.MAIN, msg); }
function 警告(msg) { 写日志(日志级别.WARN, 日志上下文.VIDEO, msg); }
function 参数摘要() {
    return "更新词库=" + (配置.启动更新词库 ? "开" : "关")
        + " 回访=" + (配置.回访访客 ? "开" : "关")
        + " 视频=" + 配置.最大视频数
        + " 访问上限=" + (配置.最大主页访问数 > 0 ? 配置.最大主页访问数 : "不限")
        + " 批次=" + 配置.批次大小
        + " 页面=" + 页面比例摘要()
        + " 软切换=" + (配置.批次间软切换 ? "开" : "关")
        + " 硬重启=" + (配置.硬重启批次间隔 > 0 ? "每" + 配置.硬重启批次间隔 + "批" : "关")

        + " 回访点赞=" + (配置.回访点赞 ? (配置.回访点赞预演 ? "预演" : "开") : "关")
        + " 回访采集=" + (配置.回访采集画像 ? "开" : "关")
        + " 访客对照=" + Math.round(配置.回访对照组概率 * 100) + "%"
        + " 点赞阈值=" + 配置.最大点赞数
        + " 距离=" + 配置.最大距离公里 + "km"
        + " 无距离采样=" + 配置.无距离采样模式 + "/" + Math.round(配置.无距离保留率 * 100) + "%"
        + " 随机种子=" + 运行状态.randomSeed
        + " 上滑=gesture/" + 配置.上滑时长 + "ms"
        + " 看门狗=" + Math.round(配置.看门狗超时 / 1000) + "s"
        + " 调试=" + (配置.调试输出 ? "开" : "关")
        + " 控制台=" + (配置.生产控制台 ? "摘要/" + 配置.生产控制台步长 : "关");
}

function 记日志错误(msg, err, ctx) {
    var text = msg;
    if (err) { text += " | " + err.message; if (err.stack) text += " | " + err.stack.split("\n")[0]; }
    写日志(日志级别.ERROR, ctx || 日志上下文.VIDEO, text);
}

function 刷新日志() {
    if (!日志缓冲.length) return;
    try {
        files.append(配置.日志路径, 日志缓冲.join("\n") + "\n");
        日志缓冲 = [];
        上次刷新时刻 = Date.now();
    } catch (e) {
        // 写失败不能把日志丢掉: 保留缓冲等下次重试; 但要有上限, 免得磁盘一直坏导致内存爆掉。
        if (日志缓冲.length > 5000) 日志缓冲 = 日志缓冲.slice(-5000);
        console.log("保存运行日志失败(缓冲保留待重试): " + e.message);
    }
}

// 把上一轮日志归档到 日志目录; 上一轮没正常结束(没有 SCRIPT_END)就先把报告补出来。
// 必须在清空当前日志之前跑, 否则被强杀的那一轮就彻底没了。

function 归档上轮日志() {
    if (!files.exists(配置.日志路径)) return;
    var text = "";
    try { text = files.read(配置.日志路径); } catch (e) { text = ""; }
    if (!text || text.length < 30) { try { files.remove(配置.日志路径); } catch (e) { } return; }
    var startMs = 0;
    var m = text.match(/=== SCRIPT_START: (\d+)/);
    if (m) startMs = parseInt(m[1], 10);
    var d = startMs ? new Date(startMs) : new Date();
    // 精确到秒: 只到分钟时, 同一分钟内的两轮会写到同一路径互相覆盖。
    var name = 配置.日志目录 + "/" + d.getFullYear() + 补两位(d.getMonth() + 1) + 补两位(d.getDate())
        + "_" + 补两位(d.getHours()) + 补两位(d.getMinutes()) + 补两位(d.getSeconds()) + ".txt";
    try {
        files.ensureDir(配置.日志目录 + "/");
        files.write(name, text);
        裁剪日志目录();
    } catch (e) { console.log("日志分卷失败: " + e.message); }
    var missing = text.indexOf("=== SCRIPT_END: ") === -1;
    console.log("上一轮日志已归档: " + name + (missing ? " (未正常结束, 无内存报告可补)" : ""));
}

// 只留最近 日志保留份数 份分卷(文件名里的时间戳可直接排序)。
// 只认 YYYYMMDD_HHMM.txt 这种归档名: 日志.txt / 日志分析.txt 也在这个目录里, 不能被当成旧卷删掉。

function 裁剪日志目录() {
    try {
        var list = files.listDir(配置.日志目录), txt = [];
        for (var i = 0; i < list.length; i++) if (/^\d{8}_\d{6}\.txt$/.test(list[i])) txt.push(list[i]);
        txt.sort();
        while (txt.length > 配置.日志保留份数) {
            var old = txt.shift();
            try { files.remove(配置.日志目录 + "/" + old); } catch (e) { }
        }
    } catch (e) { }
}

// 只留最近 取证保留份数 份失败现场(每轮最多 5 份, 但跨轮不清会一直堆)。

function 裁剪取证目录() {
    try {
        var list = files.listDir(配置.取证目录), txt = [];
        for (var i = 0; i < list.length; i++) if (/\.txt$/.test(list[i])) txt.push(list[i]);
        txt.sort();
        while (txt.length > 配置.取证保留份数) {
            var old = txt.shift();
            try { files.remove(配置.取证目录 + "/" + old); } catch (e) { }
        }
    } catch (e) { }
}

// 所有数据文件都在子目录里, 首次启动(或换目录后)先把它们建出来。

function 建立目录() {
    var paths = [配置.块数据路径, 配置.词表路径, 配置.画像路径, 配置.事件路径, 配置.指标路径,
                  配置.日志路径, 配置.报告路径, 配置.取证目录];
    for (var i = 0; i < paths.length; i++) {
        var dir = paths[i].replace(/\/[^\/]*$/, "");
        try { files.ensureDir(dir + "/"); } catch (e) { }
    }
}

// ======== 启动: 归档上一轮日志 → 设备准备 → 更新词库 → 访客回访 ========
// 归档必须在清空当前日志之前: 上一轮如果被强杀, 这里是它唯一的机会。
建立目录();
归档画像();
归档事件();
if (配置.启动清空日志) 归档上轮日志();
if (配置.启动清空日志 && files.exists(配置.日志路径)) files.remove(配置.日志路径);
运行状态.runId = 格式化时间(new Date()).slice(0, 16);
运行状态.startMs = Date.now();
运行状态.report = 新建统计();
初始化随机(Number(配置.随机种子) || 稳定哈希32(运行状态.runId + "|" + Date.now()));
日志("=== BUILD: " + 构建标记 + " ===");
日志("当前参数: " + 参数摘要());
建悬浮窗();      // 先建悬浮窗: 启动要更词库/回访访客, 可能几十分钟, 也得能随时退出
准备设备();

 // 【看门狗暂停】初始化+访客阶段可能超过30s无视频心跳, 提前暂停避免误杀
 // 主流程() 内 启动看门狗() 后会自动恢复; 若主流程未执行则脚本结束时停止看门狗
 if (typeof 看门狗暂停 === "function") 看门狗暂停();
if (配置.启动更新词库 && !运行状态.quit) {
    更新词库(配置.回访访客);
} else {
    记录屏蔽词日志("已关闭启动时更新关注粉丝列表");
}
运行状态.screenWidth = device.width;
运行状态.screenHeight = device.height;
console.log("屏幕尺寸: " + 运行状态.screenWidth + " x " + 运行状态.screenHeight);
console.log("当前模式: " + 页面名称(选择目标页(true)) + " (策略 " + 配置.页面策略 + ")");
if (配置.回访访客 && !运行状态.quit) {
    try { 回访(); }
    catch (e) {
        // 2026-11-09 真机(19:42): 晚间偶发 query_timeout:visible_500:1250ms, 把整条"访客回访"记成 ERROR。
        // 访客列表是**可降级的可选数据**(B7 口径: 读不到 ≠ 失败), 超时按 WARN 处理, 其余异常仍是 ERROR。
        if (是查询超时(e)) 警告("访客回访超时, 本轮跳过访客(" + 查询超时标签(e) + ")");
        else 记日志错误("访客回访异常", e);
    }
}

// 上滑到下一个视频。

function 上滑() {
    var x = 运行状态.screenWidth / 2;
    var yFrom = 运行状态.screenHeight - 200;
    var yMid = Math.round(运行状态.screenHeight * 0.55);
    var yTo = 200;
    try {
        if (typeof gesture === "function") {
            gesture(配置.上滑时长, [x, yFrom], [x, yMid], [x, yTo]);
            return;
        }
    } catch (e) {
        if (!运行状态.swipeFallbackLogged) {
            运行状态.swipeFallbackLogged = true;
            警告("gesture不可用, 回退swipe: " + e.message);
        }
    }
    swipe(x, yFrom, x, yTo, 配置.上滑时长);
}

// 可被暂停/退出打断的 sleep。

function 智能等待(ms) {
    var end = Date.now() + ms;

    // 150ms 粒度: 按"退出"后最多这么久就能被脚本线程看到(旧的 200/300/500 太钝)
    var granularity = 150;
    while (Date.now() < end) {
        看门狗心跳();
        if (运行状态.quit) return;
        while (运行状态.paused && !运行状态.quit) sleep(granularity);
        if (运行状态.quit) return;
        sleep(Math.min(granularity, end - Date.now()));
    }
}

// 这里原有"等主页头部 / 等信息流恢复"两个就绪探针, 已删除。
// 原因: findOne(超时) 只在整树遍历之间检查超时, 而一次遍历要 1.5~4 秒,
// 查一个尚未出现的控件实际要 2~13 秒。现改为固定等待(停留时间 / 返回延迟),
// 用"滑动后作者名比对"(找新视频)兜住滑空。
// 连续失败计数器: 达到上限后由主循环重启 App。

function 失败计数(max) {
    this.max = max;
    this.count = 0;
}
// 2026-11-02(R30): 带上触发原因 —— 原来只有 "1/3", 事后分不清是没找到容器还是查询超时。
// 原因只进日志, 不改计数语义(仍然只由主循环决定何时失败)。
失败计数.prototype.recordFailure = function (reason) {
    this.count++;
    警告("连续失败计数: " + this.count + "/" + this.max + (reason ? " (" + reason + ")" : ""));
    return this.count >= this.max;
};
失败计数.prototype.reset = function () { this.count = 0; };

// "14.1km" / "800m" -> 公里数; 解析不了返回 null。

function 解析距离(str) {
    if (!str) return null;
    var km = str.match(/(\d+(?:\.\d+)?)\s*km/i);
    if (km) return parseFloat(km[1]);
    var m = str.match(/(\d+(?:\.\d+)?)\s*m(?![a-z])/i);
    return m ? parseFloat(m[1]) / 1000 : null;
}

// 无距离原因固定为四种, 便于日志统计和后续稳定采样:
// no_node=两个距离节点都不存在; poi_only=只有地名/非距离文本;
// parse_fail=有像距离的文本但解析失败; not_ready=距离节点在但文本为空。

function 判定无距离原因(field) {
    var raw = String((field && field.raw) || "").trim();
    var poi = String((field && field.poiRaw) || "").trim();
    if (poi) return "poi_only";
    if (field && field.node && !raw) return "not_ready";
    if (raw) return /(\d|km|米|公里)/i.test(raw) ? "parse_fail" : "poi_only";
    return "no_node";
}

function 无距离采样启用() {
    var mode = String(配置.无距离采样模式 || "关闭").toLowerCase();
    return mode === "哈希";
}

// FNV-1a 32 位变体; 只依赖字符串和位运算, 同一键跨进程始终落在同一桶。

function 稳定哈希32(str) {
    var h = 2166136261;
    var s = String(str || "");
    for (var i = 0; i < s.length; i++) {
        h = (h ^ s.charCodeAt(i)) >>> 0;
        h = (h + ((h << 1) >>> 0) + ((h << 4) >>> 0) + ((h << 7) >>> 0)
            + ((h << 8) >>> 0) + ((h << 24) >>> 0)) >>> 0;
    }
    return h >>> 0;
}

function 无距离保留(authorName, poi, rate) {
    var p = Number(rate);
    if (isNaN(p) || p <= 0) return false;
    if (p >= 1) return true;
    var key = 归一化昵称(authorName) + "|" + String(poi || "");
    return (稳定哈希32(key) % 10000) < Math.round(p * 10000);
}

function 初始化随机(seed) {
    运行状态.randomSeed = seed >>> 0;
    运行状态.randomState = (seed || 1) >>> 0;
}

function 可复现随机() {
    if (!运行状态.randomState) 初始化随机(稳定哈希32(构建标记 + "|" + (运行状态.runId || "")));
    运行状态.randomState = ((运行状态.randomState * 1664525) + 1013904223) >>> 0;
    return 运行状态.randomState / 4294967296;
}

// "2.8万" / "1.2亿" / "1.2w" / "1234" -> 整数。
// 2026-11-02 修复(S5): 原来这里和 2188 的 解析数量 是两套实现 —— 本函数不认 w/W 也不 trim。
// 抖音部分版式把点赞数写成 "1.2w", 这时 配置.点赞数控件 的文本解析失败, 被判成"点赞数解析失败(非标准)"直接 skip,
// 高赞视频反而被放过去。现在统一委托给 解析数量, 只保留一个实现(AGENT_RULES B7 的"不留两套")。
function 解析点赞数(str) {
    // 2026-11-09 真机: 0 赞的视频把点赞数渲染成 "赞"(不是数字), 解析失败 → 整条被 skip(likeParseFail)。
    // "赞" 语义上就是 0, 直接归零走正常流程。
    var s = ("" + (str === null || str === undefined ? "" : str)).trim();
    if (s === "赞" || s === "点赞") return 0;
    return 解析数量(str);
}

// 【区块5】主页画像: 按ID直读 → 解析 → 落盘JSONL
// 逐行读 JSONL, 每行交给 cb(不攒数组: profiles.jsonl 长到几十万行时, 整档解析成对象数组会吃光内存)。

function 流式读JSONL(path, cb) {
    if (!files.exists(path)) return;
    var br = null;
    try {
        br = new java.io.BufferedReader(new java.io.InputStreamReader(
            new java.io.FileInputStream(path), "UTF-8"));
        var 加行;
        while ((加行 = br.readLine()) !== null) {
            if (!加行.trim()) continue;
            var rec = null;
            try { rec = JSON.parse(加行); } catch (e) { continue; }
            cb(rec);
        }
    } catch (e2) {
        日志("读取 " + 文件名(path) + " 失败: " + e2.message);
    } finally {
        if (br) try { br.close(); } catch (e3) { }
    }
}

// 画像文件列表: 数据/ 下的 profiles-YYYYMM.jsonl 归档, 最后是当月的 profiles.jsonl。
// withinDays > 0 时按归档名里的年月粗筛(整月粒度), 超出窗口的整个文件不读。

function 画像文件列表(withinDays) {
    var out = [];
    var list = [];
    try { list = files.listDir(配置.数据目录); } catch (e) { list = []; }
    var cutoff = Date.now() - withinDays * 86400000;
    var arch = [];
    for (var i = 0; i < list.length; i++) {
        var m = list[i].match(/^profiles-(\d{4})(\d{2})(?:-\d{17})?\.jsonl$/);
        if (!m) continue;
        if (withinDays > 0) {

            // 该月结束(下月 1 号 0 点)早于窗口起点 → 整月跳过
            var end = new Date(parseInt(m[1], 10), parseInt(m[2], 10), 1).getTime();
            if (end < cutoff) continue;
        }
        arch.push(list[i]);
    }
    arch.sort();
    for (var j = 0; j < arch.length; j++) out.push(配置.数据目录 + "/" + arch[j]);
    if (files.exists(配置.画像路径)) out.push(配置.画像路径);
    return out;
}

// 跨月后把当月的 profiles.jsonl 改名成 profiles-YYYYMM.jsonl, 让当月文件不至于无限长。
// 只在启动时判断: 文件名里的月份取自"最后写入时间", 所以一次跑跨月只会让当月文件多几行。

function 归档画像() {
    if (!files.exists(配置.画像路径)) return;
    var last = 0;
    try { last = new java.io.File(配置.画像路径).lastModified(); } catch (e) { return; }
    if (!last) return;
    var d = new Date(last), now = new Date();
    if (d.getFullYear() === now.getFullYear() && d.getMonth() === now.getMonth()) return;
    var base = 配置.数据目录 + "/profiles-" + d.getFullYear() + 补两位(d.getMonth() + 1);
    var name = base + ".jsonl";
    if (files.exists(name)) {
        var stamp = new Date();
        var suffix = stamp.getFullYear() + 补两位(stamp.getMonth() + 1) + 补两位(stamp.getDate())
            + 补两位(stamp.getHours()) + 补两位(stamp.getMinutes()) + 补两位(stamp.getSeconds())
            + 补三位(stamp.getMilliseconds());
        name = base + "-" + suffix + ".jsonl";
        日志("归档同名文件已存在, 改存: " + 文件名(name));
    }
    try {
        var ok = new java.io.File(配置.画像路径).renameTo(new java.io.File(name));
        if (!ok) throw new Error("renameTo 返回 false");
        日志("画像已归档: " + 文件名(name));
        裁剪画像归档();
    } catch (e) {
        日志("画像归档失败(当月文件继续用): " + e.message);
    }
}

// 归档只留最近 画像归档保留 个月(文件名 YYYYMM 可直接排序)。

function 裁剪画像归档() {
    try {
        var list = files.listDir(配置.数据目录), arch = [];
        for (var i = 0; i < list.length; i++) if (/^profiles-\d{6}(?:-\d{17})?\.jsonl$/.test(list[i])) arch.push(list[i]);
        arch.sort();
        while (arch.length > 配置.画像归档保留) {
            var old = arch.shift();
            try { files.remove(配置.数据目录 + "/" + old); } catch (e) { }
        }
    } catch (e) { }
}

function 事件文件列表() {
    var out = [], list = [];
    try { list = files.listDir(配置.数据目录); } catch (e) { list = []; }
    var arch = [];
    for (var i = 0; i < list.length; i++) {
        if (/^events-\d{14}(?:-\d+)?\.jsonl$/.test(list[i])) arch.push(list[i]);
    }
    arch.sort();
    for (var j = 0; j < arch.length; j++) out.push(配置.数据目录 + "/" + arch[j]);
    if (files.exists(配置.事件路径)) out.push(配置.事件路径);
    return out;
}

function 遍历事件(cb) {
    var list = 事件文件列表();
    for (var i = 0; i < list.length; i++) 流式读JSONL(list[i], cb);
}

// events.jsonl 超过 事件最大字节 时改名为 events-YYYYMMDDHHmmss.jsonl, 读的时候按时间升序拼接。

function 归档事件() {
    if (!files.exists(配置.事件路径)) return;
    var size = 0;
    try { size = new java.io.File(配置.事件路径).length(); } catch (e) { return; }
    if (size < 配置.事件最大字节) return;
    var d = new Date();
    var stamp = d.getFullYear() + 补两位(d.getMonth() + 1) + 补两位(d.getDate())
        + 补两位(d.getHours()) + 补两位(d.getMinutes()) + 补两位(d.getSeconds());
    var name = 配置.数据目录 + "/events-" + stamp + ".jsonl";
    var n = 1;
    while (files.exists(name)) name = 配置.数据目录 + "/events-" + stamp + "-" + (n++) + ".jsonl";
    try {
        if (!new java.io.File(配置.事件路径).renameTo(new java.io.File(name))) return;
        日志("事件文件已归档: " + 文件名(name));
        var list = files.listDir(配置.数据目录), arch = [];
        for (var i = 0; i < list.length; i++) if (/^events-\d{14}(?:-\d+)?\.jsonl$/.test(list[i])) arch.push(list[i]);
        arch.sort();
        while (arch.length > 配置.事件归档保留) {
            try { files.remove(配置.数据目录 + "/" + arch.shift()); } catch (e2) { }
        }
    } catch (e3) { 日志("事件文件归档失败: " + e3.message); }
}

// 画像缓存: 同一次扫描同时重建主页索引和女性年龄，避免报告/启动各扫一遍。

function 更新画像年龄记录(rec) {
    var ts = rec.时间戳 || 0;
    var key = 画像键(rec.抖音号, rec.昵称);
    if (!key || key === "nm:") return;
    var prev = 运行状态.profileAgeByKey[key];
    if (!prev || ts >= prev.时间戳) {
        var age = 年龄有效(rec.年龄) ? rec.年龄 : null;
        运行状态.profileAgeByKey[key] = { 性别: rec.性别, 年龄: age, 时间戳: ts };
        运行状态.femaleAgeDirty = true;
    }
}

function 计算女性年龄统计() {
    var out = { total: 0, known: 0, unknown: 0, bins: {} };
    for (var k in 运行状态.profileAgeByKey) {
        var r = 运行状态.profileAgeByKey[k];
        if (r.性别 !== "female") continue;
        out.total++;
        if (r.年龄 === null || r.年龄 === undefined) {
            out.unknown++;
        } else {
            out.known++;
            var band = 年龄档位(r.年龄);
            out.bins[band] = (out.bins[band] || 0) + 1;
        }
    }
    return out;
}

// 画像年龄索引: 只按"人"取最后一条, 供女性年龄统计; 不建人物索引, 不算唯一人数。
// 只读窗口内(默认 90 天)的文件: 索引要长期驻留内存, 无上限地读会让启动越来越慢。

function 读画像索引() {
    if (运行状态.profileAgeLoaded) return;
    运行状态.profileAgeLoaded = true;
    try {
        读画像索引Inner();
    } catch (e) {

        // 重建失败要允许下次重试(最多 3 次), 不能让半残索引被当作"已加载"永久用下去
        运行状态.profileAgeFailures = (运行状态.profileAgeFailures || 0) + 1;
        if (运行状态.profileAgeFailures < 3) 运行状态.profileAgeLoaded = false;
        记日志错误("画像年龄重建失败(" + 运行状态.profileAgeFailures + ")", e);
    }
}

function 读画像索引Inner() {
    运行状态.profileScanCount++;
    var list = 画像文件列表(配置.画像归档天数), rows = 0;
    var idData = 读数据();
    var idChanged = false;
    var genderNameSet = Object.create(null);
    if (idData) {
        if (!idData.男性名单) idData.男性名单 = [];
        (idData.男性名单 || []).forEach(function (n) { genderNameSet[String(n).toLowerCase()] = true; });
    }
    var cutoff = Date.now() - 配置.画像归档天数 * 86400000;
    for (var f = 0; f < list.length; f++) {
        流式读JSONL(list[f], function (rec) {
            var ts = rec.时间戳 || 0;
            if (ts && ts < cutoff) return;
            // 历史画像里的男性 -> 回填 男性名单(视频流按昵称跳过)。不用 ID。
            if (idData && rec.性别 === "male") {
                var genderLow = String(rec.昵称 || "").toLowerCase();
                if (genderLow && !genderNameSet[genderLow]) {
                    idData.男性名单.push(rec.昵称);
                    genderNameSet[genderLow] = true;
                    idChanged = true;
                }
            }
            更新画像年龄记录(rec);
            rows++;
        });
    }
    if (idChanged && idData) {
        if (写数据(idData)) {
            运行状态.blockDirty = true;
            日志("男性名单已回填(来自历史画像): " + (idData.男性名单 || []).length + " 个");
        }
    }
    运行状态.femaleAgeStats = 计算女性年龄统计();
    运行状态.femaleAgeDirty = false;
    日志("画像年龄已重建: 女性 " + 运行状态.femaleAgeStats.total + " 个 (读 " + rows + " 条 / " + list.length
        + " 个文件 / 扫描 " + 运行状态.profileScanCount + " 次)");
}

// 昵称归一化: 去 @、去空白、转小写。

function 归一化昵称(s) {
    return String(s || "").trim().replace(/^@+/, "").replace(/\s+/g, "").toLowerCase();
}

// 身份比较专用: 在昵称归一化基础上兼容全角/兼容字符和常见 Unicode 宽度。

function 归一化身份名(s) {
    var v = String(s || "").replace(/[…⋯]+$/g, "").replace(/\.{3,}$/g, "").trim();
    try { if (v.normalize) v = v.normalize("NFKC"); } catch (e) { }
    v = v.replace(/[\uFF01-\uFF5E]/g, function (ch) {
        return String.fromCharCode(ch.charCodeAt(0) - 0xFEE0);
    });
    return v.replace(/^@+/, "").replace(/\s+/g, "").toLowerCase();
}

function 身份前缀足够(prefix) {
    var score = 0;
    for (var i = 0; i < prefix.length; i++) score += prefix.charCodeAt(i) > 127 ? 1 : 0.5;
    return score >= 2;
}

// 完整昵称必须相同; 仅当信息流昵称明确被截断时, 才允许足够长的前缀匹配。

// 昵称"可读" = 去掉省略号/空白/全角差异后还剩字。
// 2026-11-09 真机: 超长昵称被渲染成 "…"(或 "…" 带不同空白), 归一化后两边都是空串 →
// 主页身份匹配 判 false → 记 identity_mismatch(ERROR) 并跳过这条。语义上这不是"不符", 是"没读到"。
function 昵称可读(名) { return !!归一化身份名(名); }

function 主页身份匹配(profileNick, feedAuthor) {
    var a = 归一化身份名(profileNick);
    var b = 归一化身份名(feedAuthor);
    if (!a || !b) return false;
    if (a === b) return true;
    var raw = String(feedAuthor || "").trim();
    var truncated = /(?:…|⋯|\.{3,})\s*$/.test(raw);
    return truncated && 身份前缀足够(b) && a.indexOf(b) === 0;
}

// 优先用抖音号做唯一键; 没有就退回昵称。

function 画像键(douyinId, author) {
    return douyinId ? ("id:" + douyinId) : ("nm:" + 归一化昵称(author));
}

// ======== JSONL 事件(events.jsonl) ========
// 一行一个事件: 类型=enter(进了主页) / like(点赞动作)。以后 follow/dm 也放这里。

function 刷新JSONL(force) {
    var p = 运行状态.profileBuffer;
    var e = 运行状态.eventBuffer;
    if (!p.length && !e.length) return;
    var limit = Math.max(1, 配置.JSONL落盘条数 || 20);
    var interval = Math.max(0, 配置.JSONL落盘间隔 || 30000);
    if (!force && p.length < limit && e.length < limit
        && Date.now() - 运行状态.lastJsonlFlushAt < interval) return;
    var wrote = false;
    if (p.length) {
        var pn = p.length;
        try {
            files.append(配置.画像路径, p.join("\n") + "\n");
            p.length = 0;
            运行状态.profileFlushed += pn;
            wrote = true;
        } catch (e1) { 日志("写入 profiles.jsonl 失败: " + e1.message); }
    }
    if (e.length) {
        var en = e.length;
        try {
            files.append(配置.事件路径, e.join("\n") + "\n");
            e.length = 0;
            运行状态.eventFlushed += en;
            wrote = true;
            归档事件();
        } catch (e2) { 日志("写入 events.jsonl 失败: " + e2.message); }
    }
    if (wrote) {
        运行状态.jsonlWrites++;
        运行状态.lastJsonlFlushAt = Date.now();
    }
}

function 追加事件(ev) {
    ev.结构版本 = 配置.画像结构版本;
    ev.来源 = ev.来源 || "feed";
    // 小时: 集中补, 覆盖 enter/like 全部事件; 归因/报告按时段分析用(T3)
    ev.小时 = new Date(ev.时间戳 || Date.now()).getHours();
    运行状态.eventBuffer.push(JSON.stringify(ev));
    刷新JSONL(false);
}

// 判断昵称是否已在最新关系快照的 粉丝/关注 里(用于点赞前排除)。

function 在当前关系中(author) {
    var latest = 最新关系快照(读关系库());
    if (!latest) return false;
    var key = 归一化昵称(author);
    if (!key) return false;
    var lists = [latest.day.粉丝 || [], latest.day.关注 || []];
    for (var l = 0; l < lists.length; l++) {
        for (var i = 0; i < lists[l].length; i++) {
            if (归一化昵称(lists[l][i]) === key) return true;
        }
    }
    return false;
}

// 回访点赞: 读取历史 like 事件, 统计当天选中/成功, 并建立"已点过"集合。

function 读点赞事件() {
    if (运行状态.likeEventsLoaded) return;
    运行状态.likeEventsLoaded = true;
    var today = 今日字符串();
    运行状态.likeDay = today;
    运行状态.likeSelectedToday = 0;
    运行状态.likeOkToday = 0;
    运行状态.selectedKeysToday = {};
    遍历事件(function (ev) {
        var key = ev.身份键 || 画像键(ev.抖音号, ev.昵称);
        if (ev.类型 === "like" && key) {
            if (ev.点赞成功) 运行状态.likedKeys[key] = true;
            if (ev.日期 === today && ev.点赞成功) 运行状态.likeOkToday++;
            if (ev.日期 === today && !运行状态.selectedKeysToday[key]) {
                运行状态.selectedKeysToday[key] = true;
                运行状态.likeSelectedToday++;
            }
        }
    });
    if (运行状态.likeSelectedToday || 运行状态.likeOkToday) {
        日志("回访点赞今日进度: 选中 " + 运行状态.likeSelectedToday + "/" + 配置.回访点赞每日目标
            + "，成功 " + 运行状态.likeOkToday);
    }
}

function 检查点赞日期() {
    var today = 今日字符串();
    if (运行状态.likeDay !== today) {
        运行状态.likeDay = today;
        运行状态.likeSelectedToday = 0;
        运行状态.likeOkToday = 0;
        运行状态.selectedKeysToday = {};
        运行状态.likeEventsLoaded = false;
    }
}

// 回访点赞: 高分画像 + 年龄/属地硬条件 + 关系/重复点赞排除。

function 是回访点赞候选(rec, score) {
    if (!配置.回访点赞 || !rec) return { ok: false, reason: "disabled_or_no_record" };
    // 男性一律不互动; 性别未知也不做候选(可能是男的, 见 访客评分 的硬门槛说明)。
    if (rec.性别 === "male") return { ok: false, reason: "male" };
    if (rec.性别 !== "female") return { ok: false, reason: "gender_unknown" };
    if (rec.年龄 === null || rec.年龄 === undefined) return { ok: false, reason: "age_unknown" };
    if (rec.年龄 < 配置.实验最小年龄 || rec.年龄 > 配置.实验最大年龄) return { ok: false, reason: "age_out" };
    if (!rec.属地 || rec.属地.indexOf(配置.实验属地关键词) === -1) return { ok: false, reason: "region_out" };
    if (score < 配置.回访点赞阈值) return { ok: false, reason: "score_low" };
    var key = 画像键(rec.抖音号, rec.昵称);
    var nameKey = "nm:" + 归一化昵称(rec.昵称);
    if (!key) return { ok: false, reason: "no_key" };
    if (运行状态.likedKeys[key] || (nameKey !== key && 运行状态.likedKeys[nameKey])) {
        return { ok: false, reason: "already_liked" };
    }
    if (运行状态.selectedKeysToday[key] || (nameKey !== key && 运行状态.selectedKeysToday[nameKey])) {
        return { ok: false, reason: "selected_today" };
    }
    if (在当前关系中(rec.昵称)) return { ok: false, reason: "in_relation" };
    return { ok: true, reason: "eligible", 身份键: key, nameKey: nameKey };
}

function 选择回访点赞(rec) {
    var details = { score: 访客评分(rec), reasons: [] };
    var key = 画像键(rec ? rec.抖音号 : null, rec ? rec.昵称 : null);
    if (!配置.回访点赞) {
        return { eligible: false, 选中: false, score: details.score, reasons: details.reasons, 身份键: key, reason: "disabled" };
    }
    检查点赞日期();
    读点赞事件();
    var rule = 是回访点赞候选(rec, details.score);
    if (!rule.ok) {
        return { eligible: false, 选中: false, score: details.score, reasons: details.reasons, 身份键: key, reason: rule.reason };
    }
    if (运行状态.likeSelectedToday >= 配置.回访点赞每日目标) {
        return { eligible: true, 选中: false, score: details.score, reasons: details.reasons, 身份键: key, reason: "daily_cap" };
    }
    if (配置.回访点赞预演) {
        return { eligible: true, 选中: true, preview: true, score: details.score, reasons: details.reasons, 身份键: key, reason: "preview" };
    }
    if (可复现随机() < 配置.回访对照组概率) {
        return { eligible: true, 选中: false, 对照组: true, score: details.score, reasons: details.reasons, 身份键: key, reason: "control" };
    }
    if (可复现随机() < 配置.回访点赞概率) {
        运行状态.likeSelectedToday++;
        运行状态.selectedKeysToday[key] = true;
        if (rule.nameKey !== key) 运行状态.selectedKeysToday[rule.nameKey] = true;
        return { eligible: true, 选中: true, score: details.score, reasons: details.reasons, 身份键: key, reason: "selected" };
    }
    return { eligible: true, 选中: false, score: details.score, reasons: details.reasons, 身份键: key, reason: "control" };
}

// 从主页返回信息流后, 确认还是同一个作者, 再点 配置.点赞按钮控件(不是 配置.点赞数控件)。

// 点赞核心: 信息流(容器内找)与访客(全屏找)两条路径共用这一套"读状态→点→验证→补点一次"。
// 差异只在"怎么找按钮/重新找按钮", 由调用方传 findBtn/reFind 两个回调决定。
// 2026-10-28 合并前两条路径约 80% 逻辑重复(找 gl1 → 确认"未点赞" → 坐标点击 → 复核"已点赞")。
function 点赞按钮核心(findBtn, reFind, label) {
    var out = { ok: false, 点赞前描述: "", 点赞后描述: "", reason: "" };
    var btn = null;
    try { btn = findBtn(); } catch (e) { btn = null; }
    if (!btn) { 警告("点赞(" + label + "): 未找到点赞按钮(" + 配置.点赞按钮控件 + ")"); out.reason = "button_not_found"; return out; }
    try { out.点赞前描述 = btn.desc() || ""; } catch (e2) { out.点赞前描述 = ""; }
    if (out.点赞前描述.indexOf("未点赞") === -1) {
        警告("点赞(" + label + "): 状态不是未点赞 (" + out.点赞前描述 + ")");
        out.reason = "state_not_unliked";
        return out;
    }
    // 点赞按钮(配置.点赞按钮控件)是 LinearLayout, node.click() 可能返回 true 但没触发点赞; 坐标点击更可靠。
    var clicked = false;
    try { clicked = 按坐标点击(btn, "点赞-" + label); } catch (e3) { clicked = false; }
    if (!clicked) { try { clicked = btn.click(); } catch (e7) { clicked = false; } }
    if (!clicked) { 警告("点赞(" + label + "): 点击失败"); out.reason = "click_fail"; return out; }
    // 点赞后节点可能被重建, 必须重新查找再读 desc, 不能复用旧 btn。
    智能等待(1000);
    var after = reFind();
    out.点赞后描述 = after.desc;
    out.ok = out.点赞后描述.indexOf("已点赞") !== -1 || out.点赞后描述.indexOf("取消") !== -1;
    // 一次补点: 只有确认仍是"未点赞"才补点, 避免把已成功的赞再取消。
    if (!out.ok && out.点赞后描述.indexOf("未点赞") !== -1 && after.node) {
        var retry = false;
        try { retry = 按坐标点击(after.node, "点赞重试-" + label); } catch (e9) { retry = false; }
        if (!retry) { try { retry = after.node.click(); } catch (e10) { retry = false; } }
        if (retry) {
            智能等待(1000);
            out.点赞后描述 = reFind().desc;
            out.ok = out.点赞后描述.indexOf("已点赞") !== -1 || out.点赞后描述.indexOf("取消") !== -1;
        }
    }
    out.reason = out.ok ? "ok" : "verify_fail";
    return out;
}

// 计数文本 -> 数字("2.8万" / "1.2w" / "1.2亿")。

function 解析数量(str) {
    if (!str) return null;
    var s = ("" + str).replace(/,/g, "").trim();
    // 末尾的 "+"(如 "10万+")表示"以上": 2026-11-07 loop1 有 2/150 条因为它被判"非标准"直接 skip。
    var m = s.match(/^(\d+(?:\.\d+)?)\s*(万|亿|w|W)?\s*\+?$/);
    if (!m) return null;
    var n = parseFloat(m[1]);
    if (m[2] === "万" || m[2] === "w" || m[2] === "W") n *= 10000;
    else if (m[2] === "亿") n *= 100000000;
    return Math.round(n);
}

// 地名清洗: 距离节点里可能混着"14.1km·泉州", 地名节点里可能带 App 截断的省略号。
// 中间的"·"要留着 —— "泉州市·晋江市"是一个地名, 不是两段。

function 清洗地名(raw) {
    return (raw || "")
        .replace(/\d+(?:\.\d+)?\s*(?:km|m)(?![a-z])/i, "")
        .replace(/^[\s·•\-|,，]+/, "")
        .replace(/[\s·•\-|,，]+$/, "")
        .replace(/(?:\.{2,}|…+)$/, "")
        .trim();
}

function 年龄有效(age) {
    // 与 工具/规范数据.js 的 年龄合法 一致: 只认有限数字, 字符串/NaN 一律判无效。
    if (typeof age !== "number" || !isFinite(age)) return false;
    var min = 配置.年龄合理最小 || 10, max = 配置.年龄合理最大 || 100;
    return age >= min && age <= max;
}

// 从标签解析年龄: 支持 "女·22岁", "男·30岁" 等格式
function 从标签解析年龄(tagTexts) {
    var result = { exact: null, parsed: null, raw: null };
    if (!tagTexts || !tagTexts.length) return result;
    for (var i = 0; i < tagTexts.length; i++) {
        var txt = tagTexts[i];
        if (!txt) continue;
        var m = txt.match(/([0-9]{1,3})\s*岁/);
        if (m) {
            var parsed = parseInt(m[1], 10);
            result.raw = txt;
            result.parsed = parsed;
            // 超出合理区间(如 126 岁)按"没读到"处理: 只留原文, 不写年龄, 也不记异常标记。
            result.exact = 年龄有效(parsed) ? parsed : null;
            return result;
        }
    }
    return result;
}

// 作品数: 主页页签文本形如 "作品 197" / "作品 1.2万" / "作品 0"。
// 页签文本拿不到(不同版本写法)时返回 null, 不猜。
function 解析作品数(texts) {
    for (var i = 0; i < (texts || []).length; i++) {
        var m = String(texts[i] || "").match(/作品\s*([\d.]+)\s*(万|w|W|亿)?/);
        if (!m) continue;
        var n = parseFloat(m[1]);
        if (isNaN(n)) continue;
        if (m[2] === "万" || m[2] === "w" || m[2] === "W") n *= 10000;
        else if (m[2] === "亿") n *= 100000000;
        return Math.round(n);
    }
    return null;
}

// 标签末位: 抖音把"官方合作""安道尔"这类身份标记放在标签行最后一位,
// 它是区分"营销号/境外号"最干净的信号(真机 4968 条里 官方合作 78、安道尔 37, 全部在末位)。
function 末位标签(tagTexts) {
    for (var i = (tagTexts || []).length - 1; i >= 0; i--) {
        var t = String(tagTexts[i] || "").trim();
        if (!t) continue;
        if (/^IP(属地)?[：:]/.test(t)) continue;      // IP 属地是第一个标签, 不参与
        if (女性标签(t) || 男性标签(t)) continue;
        if (/^\d{1,3}岁$/.test(t)) continue;
        if (t === "已实名" || t.indexOf("经营信息") !== -1) continue;
        return t;
    }
    return null;
}

function 解析主页ID(ids) {
    var tagTexts = ids.标签 || [];
    var age = 从标签解析年龄(tagTexts);
    var ipRegion = 从标签解析属地(tagTexts);
    var followers = 解析数量(ids.followersText);
    var gender = 从标签解析性别(tagTexts);
    return {
        tagTexts: tagTexts,
        nick: ids.nick || null,
        性别: gender,
        ageRaw: age.raw,
        年龄: (age.exact === null || age.exact === undefined ? null : age.exact),
        ipRegion: ipRegion,
        douyinId: ids.douyinId || null,
        粉丝数: followers,
        关注数: 解析数量(ids.followingText),
        likesTotal: 解析数量(ids.likesText),
        首屏赞: ids.首屏赞,              // 第一屏前 3 条作品的最大点赞数; 读不到为 null
        作品数: 解析作品数(ids.页签),
        最后标签: 末位标签(tagTexts),
        extractOk: !!(ids.douyinId || ipRegion || tagTexts.length || followers !== null)
    };
}

// 采集一个主页: 单一路径(按ID直读 → 解析) → 身份校验 → 落盘
// 已废弃: DFS遍历、ID合并查询、整屏快照兜底 —— 见 基石1 调试决策记录表
function 采集主页(authorName, ctx) {
    ctx = ctx || {};
    if (运行状态.quit) return null;
    读画像索引();
    看门狗心跳("采集主页-开始");
    var tCap = Date.now();
    var idTimings = [];

    // 单一采集路径: 按ID直读(顺序读取, 抖音号最后异步补查)
    var ids = 读主页ID(idTimings);
    看门狗心跳("采集主页-ID读取完成");
    if (ids && ids.truncated) {
        运行状态.perf.capMs = Date.now() - tCap;
        运行状态.perf.capPath = "skip";
        警告("采集放弃(卡顿/退出) 合计 " + 运行状态.perf.capMs + "ms");
        return null;
    }
    if (!ids || !ids.ok) {
        运行状态.perf.capMs = Date.now() - tCap;
        运行状态.perf.capPath = "skip";
        警告("采集放弃(ID未找到) 合计 " + 运行状态.perf.capMs + "ms");
        return null;
    }
    var p = 解析主页ID(ids);
    看门狗心跳("采集主页-解析完成");

    // 昵称对不上 = 可能命中了上一页留下的旧副本, 拒绝落盘
    if (authorName && !主页身份匹配(ids.nick, authorName)) {
        // 2026-11-03 真机: 卡片作者名是 "@" 时昵称读不到, 原来与"读到但不符"混为一谈(都抛 identity_mismatch, 都记 ERROR)。
        // 分清两者: 昵称为空 = 页面没渲染出来(identity_unreadable, 只 WARN + 计数); 有昵称但不符 = 真不匹配。
        if (!ids.nick || !昵称可读(ids.nick)) throw new Error("identity_unreadable: 昵称未读到 / " + authorName);
        throw new Error("identity_mismatch: " + ids.nick + " / " + authorName);
    }
    // 广告号(带货/爆款号): 不留画像、不参与点赞, 昵称落 已互动 让视频流也跳过。
    if (ids.广告号) {
        加入已互动(authorName || ids.nick);
        记跳过("adAccount");
        警告("广告号跳过: " + (ids.nick || authorName) + " | " + ids.广告号.join(",")
            + " | 首屏赞:" + (ids.首屏赞 === null ? "-" : ids.首屏赞)
            + " | 粉丝:" + (p.粉丝数 === null ? "-" : p.粉丝数));
        return null;
    }
    var capMs = Date.now() - tCap;
    运行状态.perf.capMs = capMs;
    运行状态.perf.capPath = "id";
    看门狗心跳("采集主页-结束 capMs=" + capMs);
    // 只在**超过 R20 要求的 5 秒上沿**(放宽到 3 秒就会每页都打)时打明细, 平时不吵。
    if (capMs > 3000) {
        日志("采集明细 " + idTimings.join(" ") + " | 合计 " + capMs + "ms");
    }
    // 报告层"阶段"一行(就绪/采集/返回/找容器)原来因为脚本从不打这行而恒为空。
    // 采集耗时现成就有; 就绪/返回/找容器 需要别处埋点, 这里只打采集, 其余缺省为 0(报告里不会瞎补)。
    日志("分段就绪: 采集:" + capMs + "ms");
    var gender = p.性别, ipRegion = p.ipRegion, douyinId = p.douyinId;
    // schema v8(2026-10-29): 中文键 + 每个字段都要么有读取方, 要么是评分模型的正负样本特征。
    //   v7 删: page/pre_km/pre_feed_likes/pre_has_poi/pre_poi / extract_ok/gender_source/age_raw/raw_tag/tag_count
    //          works/verified/shop · first_seen/visit_count · 年龄异常标记
    //   v8 增: 进入动作(样本来自哪条路径) · 粉丝档/获赞档/关注档(量级比绝对值稳)
    //          作品数(活跃度) · 互关互赞(关系快照里是否已有关系) · 最后标签(官方合作/安道尔)
    //   v8 删: 已实名(4968 条只有 1 条, 几乎恒 false) · 简介(不关键词化就用不上, 采集还多一次查询)
    //   v8 增: 首屏赞(第一屏前 3 条作品最大点赞数, 用来识别"一条爆款+橱窗"的广告号)
    var record = {
        结构版本: 配置.画像结构版本,
        时间戳: Date.now(),
        运行批次: 运行状态.runId,
        抖音号: douyinId,
        昵称: authorName,
        // 进入动作 = 真实来源路径(视频流 / 访客回访), 不再是恒定的"进入"。
        进入动作: (ctx && ctx.来源 === "visitor") ? "访客回访" : "视频流",
        // 访客路径 ctx.caption 恒为 null; 统一走 视频文案, 两种来源的画像才一致。
        视频文案: (ctx.视频文案 !== undefined ? ctx.视频文案 : (ctx.caption === undefined ? null : ctx.caption)),
        性别: gender,
        年龄: p.年龄,
        属地: ipRegion,
        粉丝数: p.粉丝数,
        粉丝档: 粉丝档(p.粉丝数),
        关注数: p.关注数,
        关注档: 关注档(p.关注数),
        获赞数: p.likesTotal,
        获赞档: 获赞档(p.likesTotal),
        作品数: p.作品数,
        首屏赞: p.首屏赞,
        互关互赞: 关系标记(authorName),
        最后标签: (p.最后标签 || null),
        标签: (p.tagTexts && p.tagTexts.length) ? p.tagTexts : null
    };
    运行状态.profileBuffer.push(JSON.stringify(record));
    刷新JSONL(false);
    更新画像年龄记录(record);
    // 用户定调(2026-11-03): 只要是男性就入库, 不再按页面/来源分流。
    if (gender === "male") {
        var genderAddResult = 加入性别年龄屏蔽(authorName, ctx && ctx.来源 ? ctx.来源 : "nearby", "male");
        if (ctx && ctx.来源 === "visitor") {
            if (genderAddResult === "added") 运行状态.visitorStats.maleAdded++;
            else if (genderAddResult === "duplicate") 运行状态.visitorStats.maleDuplicate++;
        }
    }
    // 老女只判 40 < age <= 60; 60 以上被视为年轻女性的恶趣味, 不拉黑。
    // 名单一直是 0 的原因不在数据: 早年判定写成要求标签里出现"女性"二字, 而抖音的性别标签只有
    // "女" / "女·N岁", 条件永远不成立。判定与解析现在同源, 都走 女性标签()。
    if (gender === "female" && typeof p.年龄 === "number" && 年龄有效(p.年龄) && p.年龄 > 40 && p.年龄 <= 60) {
        var oldResult = 加入性别年龄屏蔽(authorName, ctx && ctx.来源 ? ctx.来源 : "nearby", "oldFemale");
        if (oldResult === "added") 运行状态.profileStats.oldFemaleAdded++;
    }
    var ps = 运行状态.profileStats;
    ps.n++;
    if (p.extractOk) ps.extractOk++;
    ps.性别[gender] = (ps.性别[gender] || 0) + 1;
    if (record.年龄 !== null && record.年龄 !== undefined) {
        ps.ageKnown++;
        var band = 年龄档位(record.年龄);
        ps.ageBin[band] = (ps.ageBin[band] || 0) + 1;
        if (gender === "female") {
            ps.femaleAgeKnown++;
            ps.femaleAgeBin[band] = (ps.femaleAgeBin[band] || 0) + 1;
        }
    }
    var ipk = ipRegion || "未知";
    ps.ip[ipk] = (ps.ip[ipk] || 0) + 1;
    var 本次评分 = 访客评分(record);
    ps.scoreTier[评分档位(本次评分)]++;
    记录特征统计(record);
    if (gender === "female" && record.年龄 !== null && record.年龄 >= 18 && record.年龄 <= 30
        && ipRegion && ipRegion.indexOf(配置.实验属地关键词) !== -1) ps.targetHit++;
    日志("主页标签 " + (douyinId || authorName) + " | 性别:" + gender + " | 年龄:" + (p.ageRaw || "-")
        + " | 属地:" + (ipRegion || "-") + " | 粉丝:" + (p.粉丝数 === null ? "-" : p.粉丝数));
    return record;
}

// ======== 设备与页面切换 ========
// 静音 + 最低亮度; 结束时会恢复原值。

function 准备设备() {
    if (运行状态.deviceReady) return;
    try { 运行状态.savedVolume = device.getMusicVolume(); device.setMusicVolume(0); 日志("已静音"); } catch (e) { }
    try { 运行状态.savedBrightMode = device.getBrightnessMode(); 运行状态.savedBrightness = device.getBrightness(); device.setBrightnessMode(0); device.setBrightness(1); 日志("已最低亮度"); } catch (e) { }
    运行状态.deviceReady = true;
}

function 页面名称(useNearby) { return useNearby ? "附近页" : "推荐页"; }
function 页签文案(useNearby) { return useNearby ? 配置.附近按钮 : 配置.推荐按钮; }
function 页面比例摘要() {
    if (String(配置.页面策略) === "概率") {
        var p = Number(配置.附近概率);
        if (isNaN(p)) p = 0.75;
        var near = Math.round(Math.max(0, Math.min(1, p)) * 100);
        return "附近" + near + "% / 推荐" + (100 - near) + "%";
    }
    return String(配置.页面策略) + "/" + 配置.页面切换间隔 + "批";
}

function 是否达到主页访问上限() {
    var maxVisit = Number(配置.最大主页访问数);
    return maxVisit > 0 && 运行状态.homeVisits >= maxVisit;
}

function 可继续视频循环(total) {
    return total < 配置.最大视频数 && !是否达到主页访问上限() && !运行状态.quit;
}

function 计算退出原因(total) {
    if (运行状态.quit) return "用户退出";
    if (是否达到主页访问上限()) return "达到最大主页访问数 " + 配置.最大主页访问数;
    if (total >= 配置.最大视频数) return "达到最大视频数 " + 配置.最大视频数;
    return "正常结束";
}

// 页面是否已经处于目标页。抖音会把选中态写进 content-desc 的前缀。

function 页签已选中(useNearby, timeout) {
    看门狗心跳("验证" + 页面名称(useNearby));
    var want = "已选中，" + 页签文案(useNearby) + "，按钮";
    try {
        var label = 找可见控件(text(页签文案(useNearby)), timeout || 400);
        var n = label;
        for (var i = 0; i < 3 && n; i++) {
            var d = n.desc() || "";
            if (d === want) return true;
            n = n.parent();
        }
    } catch (eFast) { }
    try {
        var n = 找可见控件(desc(want), timeout || 400);
        if (n) return true;
    } catch (e) { }
    try { return !!找可见控件(desc(want), timeout || 150); } catch (e2) { return false; }
}

// 只接受完整的页签描述, 避免"推荐"误命中页面内的其他按钮。

function 是页面页签(descText, label) {
    var d = (descText || "").trim();
    return d === label + "，按钮" || d === "已选中，" + label + "，按钮";
}

// 城市名会随定位变化: 优先配置文字, 再按推荐页签同一行的左侧按钮动态识别。

function 动态找附近页签() {
    看门狗心跳("动态识别附近页签");
    var recommend = null;
    try {
        recommend = 限时执行(function () {
            return desc("推荐，按钮").visibleToUser(true).findOne(400);
        }, 配置.普通查询硬超时 || 3000, "recommend_tab_probe");
    } catch (e0) { recommend = null; }
    if (!recommend) return null;
    var rb = null;
    try { rb = recommend.bounds(); } catch (e1) { rb = null; }
    if (!rb) return null;
    var nodes = [];
    try {
        nodes = 限时执行(function () {
            return descContains("，按钮").visibleToUser(true).find() || [];
        }, 配置.普通查询硬超时 || 3000, "nearby_tab_scan");
    } catch (e2) { nodes = []; }
    var best = null, bestGap = 99999;
    for (var i = 0; i < nodes.length; i++) {
        var d = "";
        var b = null;
        try { d = nodes[i].desc() || ""; b = nodes[i].bounds(); } catch (e3) { continue; }
        if (!b || !/(，按钮)$/.test(d) || /^(首页|推荐|消息|我|朋友|关注|商城)，按钮$/.test(d)) continue;
        if (Math.abs(b.centerY() - rb.centerY()) > 35 || b.centerX() >= rb.centerX()) continue;
        var gap = Math.abs(b.centerX() - Number(配置.附近页X || 618));
        if (gap < bestGap) { bestGap = gap; best = nodes[i]; }
    }
    if (!best && 配置.调试输出) 日志("[附近页签] recommend=" + (!!recommend)
        + " nodes=" + nodes.length + " recommendY=" + rb.centerY() + " recommendX=" + rb.centerX());
    return best;
}

// 查找目标页签; 先走精确描述, 精确查询失效时再兼容 contains。

function 记录页签位置(useNearby, node) {
    try {
        var b = node.bounds();
        if (b && b.centerX() > 0 && b.centerY() > 0) {
            运行状态.pageTabPos[useNearby ? "nearby" : "recommend"] = { x: b.centerX(), y: b.centerY() };
        }
    } catch (e) { }
}

function 找页面页签(useNearby, timeout) {
    var label = 页签文案(useNearby);
    var t = timeout || 1200;
    看门狗心跳("查找" + 页面名称(useNearby) + "页签");
    if (useNearby) {
        try {
            var dynamic = 动态找附近页签();
            if (dynamic) { 记录页签位置(true, dynamic); return dynamic; }
        } catch (eDynamic) { }
    }
    try {
        var tab = 找可见控件(desc(label + "，按钮"), t);
        if (tab) { 记录页签位置(useNearby, tab); return tab; }
    } catch (e) { }
    try {
        var selected = 找可见控件(desc("已选中，" + label + "，按钮"), 300);
        if (selected) { 记录页签位置(useNearby, selected); return selected; }
    } catch (e2) { }
    try {
        var nodes = 限时执行(function () {
            return descContains(label + "，按钮").find() || [];
        }, 配置.普通查询硬超时 || 3000, "page_tab_contains");
        for (var i = 0; nodes && i < nodes.length; i++) {
            if (是页面页签(nodes[i].desc(), label)) { 记录页签位置(useNearby, nodes[i]); return nodes[i]; }
        }
    } catch (e3) { }
    return null;
}

function 当前页面() {
    if (页签已选中(true, 250)) return "nearby";
    if (页签已选中(false, 250)) return "recommend";
    return "unknown";
}

// 显式点击附近/推荐页签, 并用"已选中"描述验证; 不信任 click() 返回值。
// forceClick=true 时即使目标页已选中也再点一次, 供批次间软切换使用。

function 切换页面(useNearby, forceClick) {
    var target = 页面名称(useNearby);
    看门狗心跳("切换到" + target);
    if (!forceClick && 页签已选中(useNearby, 500)) {
        return true;
    }
    var tab = 找页面页签(useNearby, 2000);
    if (!tab) {
        if (useNearby) {
            var nearX = 运行状态.pageTabPos.nearby ? 运行状态.pageTabPos.nearby.x : 配置.附近页X;
            var nearY = 运行状态.pageTabPos.nearby ? 运行状态.pageTabPos.nearby.y : 配置.页面页签Y;
            var nearClicked = false;
            try { nearClicked = click(nearX, nearY); } catch (eNearClick) { nearClicked = false; }
            日志("页面点击: 附近页动态兜底 (坐标 " + nearX + "," + nearY + ") => " + nearClicked);
            if (nearClicked) 智能等待(Math.max(1000, 配置.页面切换等待 || 2500));
            if (nearClicked && 等待视频容器就绪(Math.max(5000, 配置.软切换容器超时 || 4500))) {
                return true;
            }
        }
        警告("页面切换: 未找到" + target + "页签");
        return false;
    }
    var settleMs = Number(配置.页面切换等待);
    if (isNaN(settleMs)) settleMs = useNearby ? 配置.附近页等待 : 配置.推荐页等待;
    var tries = Math.max(1, Math.ceil(配置.页面验证超时 / 400));
    // 单一方法: 点一次 → 等页面稳定 → 验证"已选中"; 不通过就直接返回, 不再换 accessibility 重试。
    // (2026-10-28 真机实测: 页签节点 clickable=false, 点它自身坐标落空;
    //  按坐标点击 会向上找可点祖先点其中心, 这才是有效的一击。)
    var clicked = false;
    try { clicked = 按坐标点击(tab, target + "页签"); } catch (e) { clicked = false; }
    日志("页面点击: " + target + " => " + clicked);
    if (!clicked) {
        警告("页面验证: " + target + "点击失败");
        return false;
    }
    if (settleMs > 0) 智能等待(settleMs);
    if (!等到(function () { return 页签已选中(useNearby, 300); }, tries, 200)) {
        警告("页面验证: " + target + "未选中");
        return false;
    }
    return true;
}

// 固定策略直接决定页面; 概率策略保留旧的 附近概率; 交替策略按上次页面翻转。

function 选择目标页(initial) {
    var strategy = String(配置.页面策略 || "概率");
    if (strategy === "附近优先") return true;
    if (strategy === "推荐优先") return false;
    if (strategy === "交替") {
        return initial ? !!配置.从附近开始 : !运行状态.useNearby;
    }
    if (initial) return !!配置.从附近开始;
    var p = Number(配置.附近概率);
    if (isNaN(p)) p = 0.5;
    if (p >= 1) return true;
    if (p <= 0) return false;
    return 可复现随机() < p;
}

// 切换失败时先认当前已验证页面; 页面状态未知时再按附近优先方向兜底。

function 确保目标页(useNearby) {
    if (切换页面(useNearby)) {
        运行状态.useNearby = useNearby;
        return true;
    }
    var actual = 当前页面();
    if (actual === "nearby" || actual === "recommend") {
        运行状态.useNearby = actual === "nearby";
        警告("页面回退: 保留当前" + 页面名称(运行状态.useNearby));
        return false;
    }
    var fallbackNearby = !useNearby;
    if (切换页面(fallbackNearby)) {
        运行状态.useNearby = fallbackNearby;
        警告("页面回退: 改用" + 页面名称(fallbackNearby));
    }
    return false;
}

function 探测视频容器() {
    var c = null;
    try { c = 找可见控件(id(配置.视频容器控件), 配置.找容器超时, 配置.找容器硬超时); } catch (e) { c = null; }
    if (!c) return { container: false, 昵称: false };
    var info = null;
    try { info = 取视频作者(c); } catch (e2) { info = null; }
    try { c.recycle(); } catch (e3) { }
    return { container: true, 昵称: !!info };
}

function 视频容器就绪() {
    var probe = 探测视频容器();
    return probe.container && probe.昵称;
}

function 等待视频容器就绪(timeout) {
    var deadline = Date.now() + Math.max(0, timeout || 0);
    var tried = 0;
    while (!运行状态.quit) {
        tried++;
        // 每一轮都打心跳: 单次整树遍历能跑好几秒, 这里不打会被看门狗当成卡死
        看门狗心跳("等待视频容器");
        if (视频容器就绪()) return true;
        if (Date.now() >= deadline) break;
        if (tried % 3 === 0) {
            try { 上滑(); sleep(200); } catch (e) { }
        }
        智能等待(Math.min(250, Math.max(0, deadline - Date.now())));
    }
    return false;
}

// 批末软切换: 首页 → 目标页(强制点击) → 页面标签验证 → 视频容器验证。

function 软切换页面(useNearby) {
    var target = 页面名称(useNearby);
    设置悬浮窗阶段("软切换:" + target);
    var tStart = Date.now();
    var tHome = 0, tPage = 0, tContainer = 0, tLabel = 0;
    看门狗心跳("软切换到" + target);
    日志("软切换开始: 目标=" + target);
    if (!点控件("desc", 配置.首页按钮 + "，按钮", { timeout: 3000 })) {
        警告("软切换失败: 未找到首页按钮");
        return { ok: false, reason: "home_not_found" };
    }
    tHome = Date.now() - tStart;
    看门狗心跳("软切换: 首页");
    智能等待(配置.返回延迟);
    运行状态.lastAuthor = null;
    var cachedPos = 运行状态.pageTabPos[useNearby ? "nearby" : "recommend"];
    var pageX = cachedPos ? cachedPos.x : (useNearby ? 配置.附近页X : 配置.推荐页X);
    var pageY = cachedPos ? cachedPos.y : 配置.页面页签Y;
    var pageClicked = false;
    try { pageClicked = click(pageX, pageY); } catch (eClick) { pageClicked = false; }
    日志("页面点击: " + target + " (坐标 " + pageX + "," + pageY + ") => " + pageClicked);
    if (!pageClicked) {
        警告("软切换失败: " + target + " 页面点击失败");
        return { ok: false, reason: "click_fail" };
    }
    var tAfterPageClick = Date.now();
    看门狗心跳("软切换: 等待" + target);
    if (配置.页面切换等待 > 0) 智能等待(配置.页面切换等待);
    tPage = Date.now() - tAfterPageClick;
    var tContainerStart = Date.now();
    if (!等待视频容器就绪(配置.软切换容器超时)) {
        警告("软切换容器未就绪, 补滑一次");
        看门狗心跳("软切换: 补滑");
        上滑();
        if (!等待视频容器就绪(配置.软切换容器超时)) {
            看门狗心跳("软切换: 探测容器");
            var state = 探测视频容器();
            警告("软切换失败: " + target + " 找不到视频容器 (容器=" + (state.container ? "1" : "0")
                + " 作者=" + (state.昵称 ? "1" : "0") + ")");
            if (运行状态.dumpCount < 5) {
                运行状态.dumpCount++;
                try { 导出控件树("softContainer"); } catch (eDump) { }
            }
            return { ok: false, reason: "container_not_ready" };
        }
    }
    tContainer = Date.now() - tContainerStart;
    var tLabelStart = Date.now();
    if (!页签已选中(useNearby, 1000)) {
        if (useNearby && pageClicked && 等待视频容器就绪(Math.max(1500, 配置.找容器超时 || 1500))) {
            日志("页面验证: 附近页坐标+容器 (动态兜底)");
        } else {
            警告("软切换失败: " + target + " 页签与目标不一致");
            return { ok: false, reason: "page_label_mismatch" };
        }
    }
    tLabel = Date.now() - tLabelStart;
    运行状态.useNearby = useNearby;
    运行状态.backOnFeed = true;
    日志("软切换成功: " + target + " 总=" + (Date.now() - tStart) + "ms"
        + " 首页=" + tHome + "ms 页签=" + tPage + "ms 容器=" + tContainer + "ms 标签=" + tLabel + "ms");
    return { ok: true, reason: "ok" };
}

function 需定期硬重启() {
    var interval = parseInt(配置.硬重启批次间隔, 10);
    return interval > 0 && 运行状态.batchIndex > 0 && 运行状态.batchIndex % interval === 0;
}

function 执行批次切页(useNearby, forceHard) {
    if (forceHard || !配置.批次间软切换) {
        日志("批次切换到" + 页面名称(useNearby) + ": 硬重启");
        重启应用(true);
        return "hard";
    }
    var switched = 软切换页面(useNearby);
    if (switched.ok) {
        运行状态.softSwitches++;
        return "soft";
    }
    if (配置.异常立即重启) {
        警告("软切换回退硬重启: " + switched.reason);
        重启应用(true);
        return "fallback";
    }
    警告("软切换失败且异常立即重启=关: " + switched.reason);
    return "failed";
}

// 启动转场期间不查控件树(单次遍历可能阻塞数秒), 只探测前台包名。

function 等待应用前台(timeout) {
    var start = Date.now();
    var deadline = start + Math.max(0, timeout || 0);
    var packageOk = false;
    while (!运行状态.quit) {
        try { if (currentPackage() === 应用包名) packageOk = true; } catch (e) { }
        if (packageOk) break;
        if (Date.now() >= deadline) break;
        sleep(Math.min(配置.启动探测间隔 || 250, Math.max(0, deadline - Date.now())));
    }
    return { ok: packageOk, ms: Date.now() - start };
}

// 回到目标页并确认有视频容器; 目标页没有容器时回退到另一个页(附近 ↔ 推荐)再试一次。
// 冷启动、预热启动、批次软切换三条路径原来各写一遍, 改一处漏两处, 这里合成唯一实现。
// 返回 true 表示"已在某个页面上拿到可用容器"。会改写 运行状态.useNearby。
function 进入目标页并验容器(label) {
    var ok = 确保目标页(运行状态.useNearby);
    if (ok && 等待视频容器就绪(Math.max(1500, (配置.找容器超时 || 1500) * 2))) return true;
    var fallbackNearby = !运行状态.useNearby;
    警告(label + "目标页无视频容器, 尝试回退" + 页面名称(fallbackNearby));
    if (切换页面(fallbackNearby, true) && 等待视频容器就绪(Math.max(1500, (配置.找容器超时 || 1500) * 2))) {
        运行状态.useNearby = fallbackNearby;
        日志("页面回退: " + label + "无容器, 已改用" + 页面名称(fallbackNearby));
        return true;
    }
    警告(label + "目标页无可用视频容器");
    return false;
}

// 冷启动抖音; 显式进入目标页并验证。

// 确认"现在已经在首页信息流"。抖音会恢复到上次停留的页面(私信/详情/设置),
// 那些页面上点底部页签是无效的 —— 真机 2026-11-01 实测: 在私信页点"附近"返回 true 但页面没动,
// 随后连续 3 条都判成"非用户视频"。
// 判断页面**只能用 ja 视频容器**: 本机 currentActivity() 对抖音内部页面返回的是控件类名
// (CustomRelativeLayout / FrameLayout), 拿不到真正的 Activity 名(探针_页面识别.js 实测)。
// 当前停在哪个页面: 用控件特征判断,**不用 currentActivity()**
// (本机对抖音内部页面返回的是控件类名 CustomRelativeLayout / FrameLayout, 拿不到 Activity 名;
//  探针_页面识别.js 2026-11-01 实测)。
//   feed      = 首页信息流(有 ja 视频容器)
//   message   = 消息/私信页(有"消息"页签, 没有视频容器)
//   elsewhere = 抖音内其他页面(详情/设置面板等)
//   outside   = 不在抖音里
function 当前页面类型() {
    if (!在抖音(应用包名)) return "outside";
    try { if (视频容器就绪()) return "feed"; } catch (e) { }
    // 2026-11-07 修: **不能靠"消息页签存在"判断** —— 底部页签栏(首页/朋友/消息/我)在任何页面都挂着,
    // 只要 ja 还没就绪(转场/慢启动/已在双列)就会被误判成"在消息页", 于是去点"首页"页签;
    // 而在**首页上点首页 = 切双列模式**(用户实测: "进入后自动是首页, 再点击就变成首页的双列模式"),
    // 双列里没有 ja → 每条都判"无主容器" → 硬重启循环。
    // 现在的判据: 只有"消息"页签**处于选中态**才算消息页; 判不出来就算 elsewhere(回到信息流的兜底是重新拉起, 见下)。
    try {
        if (desc("消息，按钮").selected(true).exists()) return "message";
        if (text("消息").selected(true).visibleToUser(true).exists()) return "message";
    } catch (e2) { }
    return "elsewhere";
}

// 返回 true = 已在首页信息流。
function 回首页信息流(尝试次数) {
    var tries = 尝试次数 || 3;
    for (var i = 0; i < tries && !运行状态.quit; i++) {
        看门狗心跳("回首页信息流-" + (i + 1));
        var 页面 = 当前页面类型();
        if (页面 === "feed") return true;
        if (页面 === "outside") {
            // 不在抖音里(桌面/别的 App), back 没用, 直接重新拉起
            app.launchPackage(应用包名);
            等待应用前台(配置.启动等待);
            continue;
        }
        if (页面 === "message") {
            // 2026-11-07 修: 这里**不再点"首页"页签** —— 在首页上点首页会切进双列模式(用户实测), 双列没有 ja。
            // 回到信息流最可靠的手段是**重新拉起应用**(冷启动必是首页), 且没有"切双列"的副作用。
            // (旧实现在私信页点首页页签是安全的, 但它分不清"真在私信页"和"首页还没渲染完"。)
            日志("启动: 疑似停在消息/私信页 → 重新拉起应用回信息流(不点页签, 避免切双列)");
            app.launchPackage(应用包名);
            等待应用前台(配置.启动等待);
            智能等待(配置.返回延迟);
            continue;
        } else {
            // 抖音内其他页面(作品详情/设置面板): back 退一层
            try { back(); } catch (e) { }
        }
        智能等待(配置.返回延迟);
    }
    if (视频容器就绪()) return true;
    // 2026-11-07: 这里原来还会"点一次首页页签"兜底 —— 已删除, 同上(点首页 = 可能切双列)。
    return false;
}

// 冷启动抖音; 显式进入目标页并验证。

function 启动应用() {
    var start = Date.now();
    看门狗心跳("启动应用");
    app.launchPackage(应用包名);
    var probe = 等待应用前台(配置.启动等待);
    // 前台就绪不等于"可以点了": 启动瞬间的消息横幅/私信弹窗会吃掉这次点击,
    // 表现是"点了首页却进了消息页"(用户 2026-11-02 要求保留这个等待)。
    看门狗心跳("启动后等待");
    sleep(配置.启动后等待);
    // 先确保真的在首页信息流, 再谈"切到附近/推荐". 否则切页签全是空点。
    var 在信息流 = 回首页信息流(3);
    if (!在信息流) { if (运行状态.report) 运行状态.report.启动失败++; 记日志错误("启动: 没能回到首页信息流(疑似停在私信/详情页), 下面切页签可能无效"); }
    看门狗心跳("切换到目标页");
    var ok = 在信息流 && 进入目标页并验容器("");
    看门狗心跳(页面名称(运行状态.useNearby) + "就绪");
    日志("启动就绪: " + ((probe.ok && ok) ? "成功" : "未完全就绪")
        + " " + (Date.now() - start) + "ms (前台=" + (probe.ok ? "1" : "0")
        + " 信息流=" + (在信息流 ? "1" : "0")
        + " 页面=" + (ok ? "1" : "0") + ")");
    日志((ok ? "" : "页面未完全验证, ") + 页面名称(运行状态.useNearby) + "模式");
}

// 强制停止后重启, 用在批次切换和连续失败之后。

function 重启应用(countHard) {
    if (countHard) 运行状态.hardRestarts++;
    if (运行状态.report) 运行状态.report.restarts++;
    设置悬浮窗阶段(countHard ? "硬重启" : "启动");
    日志("重启应用" + (countHard ? " (硬重启)" : ""));
    看门狗心跳("重启应用");
    运行状态.lastAuthor = null;   // 换了 feed, 上一轮作者作废(否则重启后首条会被误判成"没滑动")
    if (!结束应用(应用包名)) {
        if (运行状态.report) 运行状态.report.停止失败++;
    记日志错误("强制停止失败(终结应用未生效), 直接启动");
    }
    sleep(配置.重启等待);
    准备设备();
    看门狗心跳("启动抖音");
    启动应用();
    运行状态.backOnFeed = true;   // 刚启动, 一定在信息流
    日志("准备就绪");
}

// 冷启动一次十几秒(强制停止 + 启动 + 等页签)。更新词库 / 访客回访结束时抖音还开着,
// 那就不重启: 退回"我"页, 点"首页，按钮"回到信息流, 再按 useNearby 决定要不要切附近页。
// 返回 false 表示连"首页"都点不到, 调用方回退到冷启动。

function 预热启动() {
    if (在访客页()) {
        返回上页(1600);   // 访客页没有底部页签, 先退回"我"页(原 返回延迟*2=1600ms: 关页动画期间 等我的页 会提前判成"到了")
        等我的页(6);
    }
    if (!点控件("desc", 配置.首页按钮 + "，按钮", { timeout: 3000 })) return false;
    var start = Date.now();
    var probe = 等待应用前台(配置.稳定等待);
    // 复用启动同样可能"点到了首页按钮但人还别的页", 用 ja 兜一次
    if (!回首页信息流(2)) 警告("预热启动: 回首页信息流失败, 下面切页签可能无效");
    运行状态.backOnFeed = true;   // 已经在首页信息流
    看门狗心跳("复用启动: 切换目标页");
    var pageOk = 进入目标页并验容器("预热");
    日志("复用启动就绪: " + ((probe.ok && pageOk) ? "成功" : "未完全就绪")
        + " " + (Date.now() - start) + "ms (前台=" + (probe.ok ? "1" : "0")
        + " 页面=" + (pageOk ? "1" : "0") + ")");
    if (pageOk) 日志("已切到" + 页面名称(运行状态.useNearby));
    else 警告("复用启动: " + 页面名称(运行状态.useNearby) + "未完全验证");
    return true;
}

// ======== 看门狗: 主线程无进展时由独立线程恢复/退出 ========
// 心跳契约: 看门狗只看 运行状态.watchdogLast, 超过 看门狗超时(默认 30s)没刷新就判"无进展"。
// 所以任何可能阻塞超过 30 秒的新流程, 都必须在**阻塞之前**留一个心跳, 并在返回后补一个。
// 下面按函数列出必须存在的节点(带 * 的是契约要求, 其余是诊断用的, 可以删改):
//   主流程        * 主循环就绪 / 主循环 / 视频处理完成 / 主循环异常处理
//   找新视频      * 查找视频容器 / 读取视频容器 / 读取视频作者
//   处理视频      * 准备处理视频 / 检查视频 / 进入作者主页
//   进主页        * 进入主页 / 读取点赞状态 / 点击作者主页 / 等待主页就绪 / 主页就绪
//                 * 采集主页 / 主页采集完成 / 返回信息流 / 检查返回状态
//   采集主页      * 采集主页-开始 / -ID读取完成 / -解析完成 / -结束
//   回访          * 访客回访-开始 / -进入访客页 / -列表回顶完成 / -循环开始
//                 * -取到条目 / -滚动完成 / -翻页滚动完成 / -结束
//   处理访客条目  * 访客条目-点击头像 / -头像点击成功 / -采集主页开始 / -采集主页返回
//                 * -准备返回 / -返回列表完成
//   页面切换      滚动列表 / 验证 / 动态识别附近页签 / 查找 / 切换到 / 软切换* /
//                 启动应用 / 切换到目标页 / 重启应用 / 启动抖音 / 复用启动
//   辅助          保存数据 / 数据保存完成 / 失败取证 / 进访客-入口点击 / 点头像-点击成功 / 访客回顶-第N次
// 现状(2026-10): 上表节点全部存在, 共 60 处调用; 采集主页/回访/处理访客条目 是最近清过的三个热点, 保持原样。
function 看门狗心跳(stage) {
    运行状态.watchdogLast = Date.now();
    if (stage) 运行状态.watchdogStage = stage;
}

function 看门狗暂停() {
    运行状态.watchdogPaused = true;
    看门狗心跳("暂停");
}

function 看门狗继续() {
    运行状态.watchdogPaused = false;
    看门狗心跳("继续");
}

function 看门狗日志(msg) {
    var line = "[" + 格式化时间(new Date()) + "] [ERROR ] [guard ] " + msg + "\n";
    try { files.append(配置.日志路径, line); } catch (e) { }
    try { console.log("[看门狗] " + msg); } catch (e) { }
}

// 用子线程执行 back, 避免 back 本身卡住时把看门狗线程也拖死。

function 看门狗尝试返回() {
    var done = false;
    try {
        var t = threads.start(function () {
            try { back(); done = true; } catch (e) { }
        });
        try { t.join(2000); } catch (e) { }
    } catch (e) { }
    return done;
}

function 启动看门狗() {
    if (运行状态.watchdogThread || !配置.看门狗超时) return;
    if (typeof threads === "undefined" || !threads || !threads.start) {
        警告("看门狗不可用: 当前 Auto.js 不支持 threads");
        return;
    }
    运行状态.watchdogEnabled = true;
    运行状态.watchdogPaused = false;
    看门狗心跳("主循环");
    运行状态.watchdogThread = threads.start(function () {
        while (!运行状态.quit && 运行状态.watchdogEnabled) {
            try { sleep(配置.看门狗检查间隔 || 1000); } catch (e) { break; }
            if (运行状态.quit || !运行状态.watchdogEnabled) break;
            if (运行状态.watchdogPaused) {
                运行状态.watchdogLast = Date.now();
                continue;
            }
            var last = 运行状态.watchdogLast;
            var idle = Date.now() - last;
            if (idle < 配置.看门狗超时) continue;
            var stage = 运行状态.watchdogStage || "未知";
            var triggerAt = Date.now();
            看门狗日志("无进展 " + Math.round(idle / 1000) + " 秒, 阶段: " + stage);
            var returned = 看门狗尝试返回();
            看门狗日志(returned ? "已发送返回" : "返回调用超时");
            try { sleep(配置.看门狗返回等待 || 3000); } catch (e) { }
            if (运行状态.quit || !运行状态.watchdogEnabled) break;
            if (运行状态.watchdogLast > triggerAt) {
                看门狗日志("返回后主线程已恢复");
                continue;
            }
            看门狗日志("返回后仍无进展, 强制停止脚本");
            try { 硬退出("看门狗: " + stage); } catch (e) { }
            break;
        }
        运行状态.watchdogThread = null;
    });
    日志("看门狗已启动: " + Math.round(配置.看门狗超时 / 1000) + " 秒");
}

function 停止看门狗() {
    运行状态.watchdogEnabled = false;
    运行状态.watchdogThread = null;
}

// 可拖动悬浮窗: 显示进度, 提供暂停/退出。
// 强制退出: 先把内存里的东西落盘, 再直接停引擎 —— 不等脚本线程(它可能正卡在 findOne 里)。
// 这个函数由悬浮窗点击回调调起, 跑在 UI 线程, 所以脚本线程卡住也照样能执行。

function 硬退出(reason) {
    运行状态.quit = true;
    停止看门狗();
    try { toast("已保存，正在退出"); } catch (e) { }
    try { if (运行状态.floatWin) 运行状态.floatWin.statusText.setText("已退出"); } catch (e) { }
    try { 刷新批次(); } catch (e) { console.log("退出时保存批次失败: " + e.message); }
    try { 日志("=== 用户强制退出: " + reason + " ==="); 刷新日志(); } catch (e) { }
    // 退出键/看门狗都在进程内, 内存还在 —— 先出报告再停引擎。
    try { 生成报告(); } catch (e) { console.log("退出时生成报告失败: " + e.message); }

    // 恢复音量和亮度, 别让手机停在静音 + 最低亮度
    try { if (运行状态.savedVolume !== null && 运行状态.savedVolume !== undefined) device.setMusicVolume(运行状态.savedVolume); } catch (e) { }
    try {
        if (运行状态.savedBrightness !== null && 运行状态.savedBrightness !== undefined) {
            device.setBrightnessMode(运行状态.savedBrightMode);
            device.setBrightness(运行状态.savedBrightness);
        }
    } catch (e) { }
    try { if (运行状态.floatWin) 运行状态.floatWin.close(); } catch (e) { }
    try { engines.stopAll(); return; } catch (e) { }
    try { exit(); } catch (e) { }
}

function 建悬浮窗() {
    if (运行状态.floatWin) return;     // 启动时就建了, 主流程 里再调一次不要建第二个
    try {
        运行状态.floatWin = floaty.window(
            <card w="auto" h="auto" cardCornerRadius="8dp" cardBackgroundColor="#CC333333" cardElevation="4dp" margin="8dp">
                <vertical padding="10dp" gravity="center">
                    <text id="statusText" text="进度: 0/0" textColor="#FFFFFF" textSize="14sp" textStyle="bold" marginBottom="8dp" />
                    <linear gravity="center">
                        <button id="pauseBtn" text="暂停" w="70dp" h="36dp" textSize="13sp" textColor="#FFFFFF" backgroundTint="#FF6B6B" cornerRadius="18dp" marginRight="6dp" />
                        <button id="quitBtn" text="退出" w="70dp" h="36dp" textSize="13sp" textColor="#FFFFFF" backgroundTint="#FF4757" cornerRadius="18dp" />
                        <button id="fixBtn" text="恢复无障碍" w="86dp" h="36dp" textSize="12sp" textColor="#FFFFFF" backgroundTint="#FFA502" cornerRadius="18dp" marginLeft="6dp" />
                    </linear>
                </vertical>
            </card>
        );
        运行状态.floatWin.setPosition(配置.悬浮窗X, 配置.悬浮窗Y);
        运行状态.floatWin.pauseBtn.on("click", function () {
            运行状态.paused = !运行状态.paused;
            if (运行状态.paused) 看门狗暂停(); else 看门狗继续();
            ui.run(function () {
                var btn = 运行状态.floatWin.pauseBtn;
                btn.setText(运行状态.paused ? "继续" : "暂停");
                btn.attr("backgroundTint", 运行状态.paused ? "#4CAF50" : "#FF6B6B");
            });
        });
        运行状态.floatWin.quitBtn.on("click", function () { 硬退出("退出按钮"); });
        // T5: 无障碍"恢复"按钮 —— 只由用户主动点一次, 不自动循环(A2)
        运行状态.floatWin.fixBtn.on("click", function () {
            var ok = false;
            try { ok = 恢复无障碍(配置.无障碍自愈等待); } catch (eFix) { ok = false; }
            try { toast(ok ? "无障碍已恢复(或本来就正常)" : "无障碍恢复失败, 请看日志"); } catch (eT) { }
            日志("手动恢复无障碍: " + (ok ? "成功" : "失败"));
        });
        日志("悬浮窗已创建");
    } catch (e) { 记日志错误("创建悬浮窗失败", e); }
}

// 刷新悬浮窗文案(不阻塞主流程)。

function 设置悬浮窗阶段(stage) {
    运行状态.floatStage = stage || "";
    if (!运行状态.floatWin) return;
    try {
        ui.run(function () {
            var txt = 运行状态.floatStage ? ("阶段: " + 运行状态.floatStage) : "阶段: 运行中";
            运行状态.floatWin.statusText.setText(txt);
        });
    } catch (e) { }
}

function 更新悬浮窗(total, batch, target, status) {
    if (!运行状态.floatWin || 运行状态.quit) return;
    try {
        ui.run(function () {
            var txt = (运行状态.floatStage ? "[" + 运行状态.floatStage + "] " : "") + "进度: " + total + "/" + 配置.最大视频数;
            if (status) txt += " " + status;
            else txt += " (本批" + batch + "/" + target + ")";
            运行状态.floatWin.statusText.setText(txt);
        });
    } catch (e) { }
}

// kind: "male"(默认) / "oldFemale"
// 视频流阶段拿不到抖音号, **只能靠昵称屏蔽**, 所以老女也写昵称列表(2026-10-28 改, 见决策表);
// ID 映射仍写(进主页后跨会话识别用), 但视频流命中靠的是昵称。

// 进主页判定为男/老女 -> 昵称写入对应名单(男性名单/老女名单), 供视频流按昵称直接跳过。
// 不用抖音号 ID(视频流拿不到; ID 匹配等价于昵称, 见 AGENT_RULES B3/B9)。
function 加入性别年龄屏蔽(authorName, source, kind) {
    var name = String(authorName || "").trim();
    if (!name) return "no_name";
    var low = name.toLowerCase();
    var male = kind !== "oldFemale";
    var data = 读数据();
    if (!data) throw new Error("屏蔽词数据不可用: " + (数据完整性失败 || "unknown"));
    var listField = male ? "男性名单" : "老女名单";
    if (!data[listField]) data[listField] = [];
    var existing = data[listField];
    for (var i = 0; i < existing.length; i++) {
        if (String(existing[i] || "").toLowerCase() === low) return "duplicate";
    }
    var buf = male ? 运行状态.maleBuffer : 运行状态.oldFemaleBuffer;
    for (var j = 0; j < buf.length; j++) {
        if (String(buf[j] || "").toLowerCase() === low) return "duplicate";
    }
    buf.push(name);
    日志((male ? "检测到男性作者: " : "检测到老女作者(40-60): ") + name
        + "，加入性别屏蔽 (来源=" + (source || "unknown") + ")");
    return "added";
}

// 广告号: 昵称直接进 已互动 缓冲(刷新批次 时落盘), 视频流下一轮就按 已互动 跳过。
function 加入已互动(authorName) {
    var name = String(authorName || "").trim();
    if (!name) return false;
    if (运行状态.successBuffer.indexOf(name) !== -1) return false;
    运行状态.successBuffer.push(name);
    return true;
}

// 把成功列表和性别屏蔽缓冲落盘。

function 刷新批次() {
    刷新JSONL(true);
    if (!运行状态.successBuffer.length && !运行状态.maleBuffer.length && !运行状态.oldFemaleBuffer.length) return;
    看门狗心跳("保存数据");
    var d = new Date();
    var today = d.getFullYear() + "-" + 补两位(d.getMonth() + 1) + "-" + 补两位(d.getDate());
    改数据(function (data) {
        if (运行状态.successBuffer.length) {
            data.已互动[today] = 去重((data.已互动[today] || []).concat(运行状态.successBuffer));
            运行状态.successBuffer = [];
        }
        if (运行状态.maleBuffer.length) {
            data.男性名单 = 去重((data.男性名单 || []).concat(运行状态.maleBuffer));
            运行状态.maleBuffer = [];
        }
        if (运行状态.oldFemaleBuffer.length) {
            data.老女名单 = 去重((data.老女名单 || []).concat(运行状态.oldFemaleBuffer));
            运行状态.oldFemaleBuffer = [];
        }
    });
    看门狗心跳("数据保存完成");
    运行状态.lastFlushAt = Date.now();
    运行状态.blockDirty = true;
    记录屏蔽词日志("数据保存完成");
    // 特征统计落盘后, 复查是否产生新的特征黑名单(男性占比高的词)
    if (配置.特征统计) { try { 特征黑名单判定(); } catch (eF) { 记日志错误("特征黑名单判定失败", eF); } }
}

// 按条数或时间间隔落盘, 避免强杀时丢整批 200 条。

function 按需刷新批次() {
    刷新JSONL(false);
    var pending = 运行状态.successBuffer.length + 运行状态.maleBuffer.length + 运行状态.oldFemaleBuffer.length;
    if (!pending) return;
    if (pending >= 配置.落盘条数 || Date.now() - 运行状态.lastFlushAt >= 配置.落盘间隔) {
        刷新批次();
    }
}

// ======== 视频处理 ========

// 2026-11-02 清理(D1): 原来有 容器找控件 与 容器找控件文本 两个几乎一样的函数,
// 差别只是返回节点还是 {node,text}。统一保留后者, 前者只在 是整屏广告 里被调用 2 次, 已改成取 .node。
// 理由见 AGENT_RULES B7 "只保留一个版本, 不留两套"。
function 容器找控件文本(container, idStr, label) {
    return 限时执行(function () {
        var n = container.findOne(id(idStr).visibleToUser(true));
        return { node: n, text: 取文本(n) };
    }, 配置.普通查询硬超时 || 3000, (label || idStr) + "_text");
}

// 视频项根: wm1 才是"一条视频"的根。ja(视频层)与 i0= > g=g > lb2/k8u(播放器/广告层)
// 是 wm1 下的两个兄弟分支, 所以整屏广告判定必须在 wm1 层做, 在 ja 内永远找不到(2026-10-29 实证)。
function 视频项根(container) {
    // 2026-11-02 加固: container 为 null 时原来会抛 TypeError 冒到主循环记 fail。
    // 目前调用方都保证非空, 属"侥幸正确", 这里显式兜住。
    if (!container) return null;
    try {
        var p = container.parent();
        if (p) return p;
    } catch (e) { }
    return container;
}

// 整屏广告判据: 同一条视频的项根里出现 lb2 **或** k8u(命中任一即算)。
// 真机对照(2026-10-29 11:46 现场 vs 用户 整屏广告类视频流 扫描): 广告项 wm1 内 lb2=1/k8u=1/glf=0/title=0,
// 普通视频项 wm1 内 lb2=0/k8u=0/glf=1/title=1; 6 份扫描里 lb2/k8u 只在整屏广告出现, 故任一即可。
function 是整屏广告(container) {
    var root = 视频项根(container);
    if (!root) return false;
    var hit = 容器找控件文本(root, 配置.整屏广告容器1, "ad_lb2").node
        || 容器找控件文本(root, 配置.整屏广告容器2, "ad_k8u").node;
    return !!hit;
}

// 从视频卡片取作者名(标题控件)。

function 取视频作者(container) {
    var titleInfo = 限时执行(function () {
        var w = container.findOne(id(配置.标题控件).visibleToUser(true));
        var reliable = !!w;   // true = 是真正的 title 控件, 可以拿去点(见下方 S4 说明)
        if (!w) {
            try { w = container.findOne(id(配置.标题控件)); if (w) reliable = true; } catch (e2) { }
        }
        if (!w) {
            // 2026-11-02 修复(S4): 兜底分支从容器里挑"第一个 2~30 字的可见 TextView"当作者名。
            // 这个结果**只够用来取名字**(区分作者/判重), 绝不能拿去点 —— 真机卡片里 2~30 字的
            // TextView 可能是文案、时长、点赞数旁的说明, 点错控件就进不了主页(判 fail),
            // 名字也会跟着变错(主页身份匹配必然失败抛 identity_mismatch)。
            // 所以这里 reliable 保持 false, 由 进主页 退回"按坐标点击容器"。
            try {
                var list = container.find(className("android.widget.TextView"));
                for (var i = 0; i < list.size(); i++) {
                    var n = list.get(i);
                    try {
                        if (!n.visibleToUser()) continue;
                        var t = 取文本(n);
                        if (!t) continue;
                        if (t.indexOf("点赞") !== -1 || t.indexOf("广告") !== -1) continue;
                        if (t.length > 1 && t.length < 30) { w = n; break; }
                    } catch (e3) { }
                }
            } catch (e4) { }
        }
        return { widget: w, reliable: reliable, text: 取文本(w) };
    }, 配置.普通查询硬超时 || 3000, "feed_title_text");
    if (!titleInfo.widget) return null;
    var name = String(titleInfo.text || "").replace(/^@/, "").trim();
    if (!name) return null;
    if (name.indexOf("广告") !== -1) return null;
    // 兜底拿到的节点不可靠: 名字照用, widget 置 null 让调用方改用坐标点击。
    return { widget: titleInfo.reliable ? titleInfo.widget : null, name: name };
}

// 视频级过滤: 点赞数 → 距离/地名 → 广告 → 屏蔽词。
// 只会返回 process / skip: 需要进主页才能判定的失败不在这里, 由 处理视频 归类为 fail。

// 距离/地名查询(2026-11-07 从 检查视频 里提出): 单独成函数是为了"本轮停用距离后能整段跳过查询,
// 但仍走后面的无距离分支" —— 否则停用后 无距离 计数/采样决策全都不再执行, 统计口径会跟着变。
function 查询距离与地名(container) {
    var dInfo = { node: null, text: "" }, d = null, distSrc = "2h5", raw = "", poiRaw = "";
    try {
        dInfo = 容器找控件文本(container, 配置.距离控件1, "feed_distance1");
        d = dInfo.node;
        if (!d) {
            dInfo = 容器找控件文本(container, 配置.距离控件2, "feed_distance2");
            d = dInfo.node;
            distSrc = "u81";
        }
        raw = d ? (dInfo.text || "").trim() : "";
        // 地名与距离是两个节点(配置.距离控件1 只装 "14.1km", 地名在旁边的 配置.地名控件);
        poiRaw = 容器找控件文本(container, 配置.地名控件, "feed_poi").text;
    } catch (eDist) {
        if (!是查询超时(eDist)) throw eDist;
        if (运行状态.report) 运行状态.report.距离超时++;
        警告("距离查询超时(" + 查询超时标签(eDist) + "), 按无距离处理(不计失败)");
    }
    return { d: d, raw: raw, poiRaw: poiRaw, distSrc: distSrc };
}

function 检查视频(container, blockMatcher, authorName) {
    var a = { action: 'process', km: null, likes: null, caption: null, hasPoi: false, poi: null, distReason: null, blockEval: null };
    var wInfo = 容器找控件文本(container, 配置.点赞数控件, "feed_likes");
    var w = wInfo.node;
    if (!w) {
        // 找不到点赞数=不是标准视频。整屏广告的 lb2/k8u 在 ja 的兄弟分支(播放器栈)里,
        // 所以判定必须抬到项根(wm1)层, 详见 是整屏广告()。
        var 整屏 = 是整屏广告(container);
        a.action = 'skip';
        a.reason = 整屏 ? "整屏广告(无点赞数+lb2/k8u)" : "非标准视频(无点赞数控件)";
        a.cat = 整屏 ? "adFull" : "nonVideo";
        if (整屏) 运行状态.skipFullAd = (运行状态.skipFullAd || 0) + 1;
        else 运行状态.skipNonStandard = (运行状态.skipNonStandard || 0) + 1;
        return a;
    }
    var c = 解析点赞数(wInfo.text);
    if (c === null) { a.action = 'skip'; a.reason = "点赞数解析失败(非标准): [" + (wInfo.text || "") + "]"; a.cat = "likeParseFail"; return a; }
    a.likes = c;
    if (c >= 配置.最大点赞数) { a.action = 'skip'; a.reason = "点赞数超过阈值 " + 配置.最大点赞数; a.cat = "likeThreshold"; return a; }
    if (运行状态.useNearby && 配置.检查距离) {
        var tDist = Date.now();

        // 距离: 配置.距离控件1(约 99%) → 配置.距离控件2(团购/景区版式, 约 1%); 旧逻辑每个视频都先白查一次 距离控件2。
// ⚠️ 2026-11-07: 抖音 41.0.0 把这两个 id(以及 地名/整屏广告/主页那批)都轮换了, 待新版扫描后替换。
        // 距离**只是过滤项**, 不是必需字段: 查询超时按"无距离"走既有策略(默认 enter), 不计失败。
        // 真机 2026-11-03(zh.53) 实测: feed_distance2_text 超时会把整条记成 exception 失败(1/3)。
        var 距 = { d: null, raw: "", poiRaw: "", distSrc: "disabled" };
        if (!运行状态.距离停用) 距 = 查询距离与地名(container);
        var dInfo = { node: 距.d, text: 距.raw }, d = 距.d, distSrc = 距.distSrc, raw = 距.raw, poiRaw = 距.poiRaw;
        var km = 解析距离(raw);
        运行状态.perf.distMs = Date.now() - tDist;
        if (d) {
            运行状态.perf.distSrc = distSrc;
            运行状态.距离连续未命中 = 0;
            if (运行状态.distProbeLeft > 0) { 运行状态.perf.distProbe = true; 运行状态.distProbeLeft--; }
        } else if (!运行状态.距离停用) {
            // 距离只是过滤项; 41.0.0 起 2h5/u81/4fz 全失效后, 每条视频要白等 1.3~7.1s 的 findOne 超时。
            // 连续 N 条都没命中就当本轮没有距离控件, 直接停用(命中一次就复位, id 回来能自愈)。
            运行状态.距离连续未命中 = (运行状态.距离连续未命中 || 0) + 1;
            if (运行状态.距离连续未命中 >= 配置.距离连续未命中上限) {
                运行状态.距离停用 = true;
                日志("距离控件连续 " + 运行状态.距离连续未命中 + " 次未命中(41.0.0 已轮换 id), 本轮停用距离查询, 省掉每条 1~7s 的白等");
            }
        }
        if (km === null) {

            // 没有距离或只有定位: 记录可复核原因, 再按 无距离时动作 处理, 不判失败。
            a.distReason = 判定无距离原因({ node: d, raw: raw, poiRaw: poiRaw });
            记无距离原因(a.distReason);
            if (运行状态.report) 运行状态.report.无距离++;
            if (!poiRaw && a.distReason === "poi_only") poiRaw = raw;
            var poiOnly = 清洗地名(poiRaw);
            if (poiOnly) { a.hasPoi = true; a.poi = poiOnly; }
            if (配置.无距离时动作 === "skip") {
                a.action = 'skip';
                a.cat = "distance";
                记无距离字段("noDistance");
                a.reason = "无距离-跳过 原因=" + a.distReason + (poiOnly ? " (" + poiOnly + ")" : "");
                return a;
            }
            if (无距离采样启用()) {
                if (!无距离保留(authorName, a.poi, 配置.无距离保留率)) {
                    a.action = 'skip';
                    a.cat = "distance";
                    记无距离字段("noDistance");
                    记无距离字段("noDistanceSampleSkip");
                    a.reason = "无距离-采样跳过 原因=" + a.distReason
                        + " 保留率=" + Math.round(配置.无距离保留率 * 100) + "%"
                        + (poiOnly ? " (" + poiOnly + ")" : "");
                    return a;
                }
                记无距离字段("noDistanceEnter");
                记无距离字段("noDistanceSampleEnter");
                警告("无距离-进入 原因=" + a.distReason + " 采样=保留" + (poiOnly ? " (" + poiOnly + ")" : ""));
            } else {
                记无距离字段("noDistanceEnter");
                警告("无距离-进入 原因=" + a.distReason + (poiOnly ? " (" + poiOnly + ")" : ""));
            }
        } else {
            if (运行状态.report) 运行状态.report.有距离++;
            a.km = km;
            var poiName = 清洗地名(poiRaw);
            if (poiName) { a.hasPoi = true; a.poi = poiName; }
            日志("距离: " + km + " km" + (poiName ? " (" + poiName + ")" : ""));
            if (km >= 配置.最大距离公里) { if (运行状态.report) 运行状态.report.距离过大++; a.action = 'skip'; a.reason = "距离过大"; a.cat = "distance"; return a; }
        }
    }
    var descInfo = 容器找控件文本(container, 配置.广告标签控件, "feed_caption");
    var descW = descInfo.node;
    if (descW) {
        a.caption = (descInfo.text || "").trim() || null;
        if (a.caption && a.caption.indexOf("广告") !== -1) { a.action = 'skip'; a.reason = "广告"; a.cat = "ad"; return a; }
    }
    // 只用昵称+文案匹配(不再查历史画像/ID —— 视频流判定, 见 AGENT_RULES B9)
    var blockEval = blockMatcher.evaluate(authorName, a.caption);
    a.blockEval = blockEval;
    if (blockEval.blocked) {
        a.blockCat = blockEval.cat || "";
        a.action = 'skip';
        a.cat = "blocked";
        记屏蔽分类(a.blockCat);
        a.reason = "屏蔽: " + blockEval.raw;
        return a;
    }
    return a;
}

// 每个视频一行分段计时(只写日志): 就绪 / 采集 / 返回 / 距离 / 找容器。
// 采集:遍历 = 有界遍历; 采集:id = 退回按 ID 直读; 采集:快照 = 最后兜底。
// 距离节点(配置.距离控件1/2)只在前 10 个视频出现, 用来确认距离节点。

// 点作者名进主页。
// 2026-11-02(S4): titleWidget 可能是 null —— 取视频作者 的兜底分支拿到的节点不可靠,
// 那里会把 widget 置 null 只保留名字。此时退回"点容器里的可点祖先"(与底部页签同一套逻辑),
// 不再拿一个可能是文案/时长的 TextView 去点。
function 点击进入主页(titleWidget, container) {
    if (titleWidget) {
        var clicked = false;
        try { clicked = titleWidget.click(); } catch (e) { clicked = false; }
        if (clicked) return true;
    }
    if (!container) return false;
    // 兜底: 在容器内找标题控件的可点祖先; 找不到就点容器中心。
    try {
        var w = container.findOne(id(配置.标题控件).visibleToUser(true));
        if (w) {
            var target = 可点祖先(w, 6) || w;
            if (按坐标点击(target, "作者主页(兜底)")) return true;
        }
    } catch (e2) { }
    try {
        var b = container.bounds();
        if (b && b.centerX() > 0 && b.centerY() > 0) return click(b.centerX(), b.centerY());
    } catch (e3) { }
    return false;
}

function 验证当前主页身份(authorName) {
    var node = null;
    try { node = 按ID查控件(配置.昵称控件); } catch (e) { node = null; }
    var nick = 取文本(node);
    return !!nick && 主页身份匹配(nick, authorName);
}

function 进主页(container, titleWidget, authorName, ctx) {
    if (运行状态.quit) return 回收并返回(container, "skip");
    看门狗心跳("进入主页");

    // 中途异常(如写 enter 失败)也要退回信息流, 否则下一条会停在主页上, 被误判成"无主容器"。
    var 已离开主页 = false;
    var 已进主页 = false;
    try {
    看门狗心跳("点击作者主页");
    // 2026-11-02(#0 埋点): 单独量"点击进入主页"这一步(以前混在别处)
    var tClick = Date.now();
    if (!点击进入主页(titleWidget, container)) { 记失败("clickFail"); 记日志错误("点击失败"); return 回收并返回(container, "fail"); }
    运行状态.perf.clickMs = Date.now() - tClick;
    已进主页 = true;
    日志("主页已打开, 等待身份验证");
    var t = Date.now();
    看门狗心跳("等待主页就绪");
    if (配置.停留时间 > 0) 智能等待(配置.停留时间);
    看门狗心跳("主页就绪");
    运行状态.perf.readyMs = Date.now() - t;
    if (运行状态.quit) return 回收并返回(container, "skip");
    var rec = null;
    var identityOk = false;
    if (配置.采集主页) {
        看门狗心跳("采集主页");
        try {
            rec = 采集主页(authorName, ctx);
            identityOk = !!rec;
        } catch (e) {
            if (是查询超时(e)) throw e;
            var emsg = String((e && e.message) || "");
            if (/identity_unreadable/.test(emsg)) {
                // "读不到昵称"不是身份冲突: 只 WARN + 计数, 不当 ERROR(降噪, 也让数据质量门更准)
                if (运行状态.report) { 运行状态.report.身份失败++; 运行状态.report.昵称未读到++; }
                警告("主页昵称未读到, 本条不计访问: " + authorName);
            } else {
                if (/identity_mismatch/.test(emsg) && 运行状态.report) 运行状态.report.身份失败++;
                记日志错误("采集主页标签异常", e);
            }
        }
        // 采集耗时/entries 只算信息流进主页这条路径(与旧报告 分段就绪 行的口径一致)
        if (rec && 运行状态.perfRun) {
            var capNow = 运行状态.perf.capMs || 0;
            运行状态.perfRun.capMs += capNow;
            运行状态.perfRun.capMax = Math.max(运行状态.perfRun.capMax || 0, capNow);
            运行状态.perfRun.entries++;
        }
        看门狗心跳("主页采集完成");
    } else {
        // 采集主页=关 时的降级路径: 不采画像, 只做身份验证。
        // 这里**不**再调 检查性别(): 该函数要求"标签在父容器内", 而真机上 g46 是同级节点(B6),
        // 它拿到的永远是空列表 → 是条走不通的死路, 已删。要判性别就开 采集主页。
        // 2026-11-02 修复(S3): 原来 停留时间 只有 300ms, 到了就读一次 tdp, 读不到直接判 fail。
        // 但主页昵称是**异步渲染**的(B1 明写"进入主页/列表要等联网渲染, 真机 1.7~2.1 秒才出"),
        // 300ms 时 tdp 很可能还没出来 → 身份判否 → 不计访问、连续失败被推进。
        // 现在改为有界轮询(最多约 4 次 × 600ms ≈ 2.4s), 与 B1 的等待口径一致。
        identityOk = 等到(function () { return 验证当前主页身份(authorName); }, 4, 600);
        if (!identityOk) 警告("主页身份未通过: " + authorName);
    }
    if (identityOk) {
        记成功();
        运行状态.homeVisits++;
        运行状态.successBuffer.push(authorName);
        var maxVisit = Number(配置.最大主页访问数);
        日志("主页访问: " + 运行状态.homeVisits + (maxVisit > 0 ? "/" + maxVisit : " (不限)"));
        日志("点击成功");
        // 采集成功就是"页面/无障碍正常"的实证, 不能等整个函数返回再清零:
        // 后面的 enter 写盘等步骤若抛异常, 旧实现会让本次成功继续占着连续失败名额。
        运行状态.homeOkThisVideo = true;
    } else {
        警告("主页身份/采集未通过, 不计访问: " + authorName);
    }
    if (运行状态.quit) return 回收并返回(container, "skip");
    // 视频流不再点赞: 这里只算 enter 事件要用的身份键(回访链路的点赞在 处理访客条目 里)。
    var 身份键 = 画像键(rec ? rec.抖音号 : null, authorName);
    if (配置.采集主页 && identityOk) {
        追加事件({
            类型: "enter",
            日期: rec ? 时间戳转日期(rec.时间戳) : 今日字符串(),
            时间戳: rec ? rec.时间戳 : Date.now(),
            运行批次: 运行状态.runId,
            身份键: 身份键,
            执行动作: "进入",
            抖音号: rec ? rec.抖音号 : null,
            昵称: authorName,
            归一昵称: 归一化昵称(authorName),
            视频文案: (ctx && (ctx.caption || ctx.视频文案)) || null,
            性别: rec ? rec.性别 : null,
            年龄: rec ? rec.年龄 : null,
            属地: rec ? rec.属地 : null,
            粉丝数: rec ? rec.粉丝数 : null,
            关注数: rec ? rec.关注数 : null,
            获赞数: rec ? rec.获赞数 : null
        });
    }
    if (ctx) {
        ctx.captureRecord = rec;
    }
    t = Date.now();
    看门狗心跳("返回信息流");
    back();
    已离开主页 = true;
    智能等待(配置.返回延迟);              // 固定等待, 不探针(探针落空一次要 2~13 秒)
    看门狗心跳("检查返回状态");
    运行状态.perf.backMs = Date.now() - t;

    // 2026-11-02 修复(S6): 原来这里无条件 运行状态.backOnFeed = true，于是下面
    // "返回后不在信息流就跳过点赞"的判断永远为假 —— 是个死判断，注释却说"交给下一轮验证"，
    // 等于**伪确认**：back() 没退干净(弹窗/二级页/广告)时，点赞会在错误页面上找 gl1 点下去。
    // 现在做一次**廉价的显式确认**: 只有真找到视频容器才算"在信息流"。
    // 用 视频容器就绪()(一次 ja 探测)而不是等满 2~13 秒的探针，返回延迟已经等过了。
    运行状态.backOnFeed = 视频容器就绪();
    if (!运行状态.backOnFeed) 警告("返回后未确认在信息流, 本条不点赞");

    return 回收并返回(container, identityOk ? "success" : "fail");
    }finally{
        // 没点进主页就不 back(否则会把信息流退到别的页); 点了之后没走到返回就补一次。
        if(已进主页&&!已离开主页&&!运行状态.quit){try{back();智能等待(配置.返回延迟);}catch(e){}}  // 中途异常也要离开主页
    }
}

// ======== 失败现场取证 ========
// 找不到容器时把当时的控件树存下来(不截图: 截图没法 grep / diff / 归档, 也回答不了该用什么选择器)。
// 格式对齐 资料/脚本/控件扫描.js 的输出, 事后可直接归档进 资料/控件扫描记录/。

function 导出控件树(tag) {
    看门狗心跳("失败取证");
    var stamp = 格式化时间(new Date()).replace(/[: ]/g, "-");
    var base = 配置.取证目录 + "/" + tag + "_" + stamp;
    var lines = [], count = 0;
    lines.push("# tag: " + tag);
    lines.push("# time: " + 格式化时间(new Date()));
    lines.push("# build: " + 构建标记);
    try { lines.push("# activity: " + currentActivity()); } catch (e) { lines.push("# activity: (读取失败)"); }
    try { lines.push("# package: " + currentPackage()); } catch (e) { lines.push("# package: (读取失败)"); }
    try {

        // 注意: 这台机器没有 root, shell(cmd, true) 直接 su 失败; 不带 root 时 dumpsys 通常返回空,
        // 所以这里只是"有就写上", 真要判断当前页面还是靠上面的 activity/package。
        var r = shell("dumpsys activity activities | grep -m2 mResumedActivity");
        var txt = "";
        if (r === null || r === undefined) txt = "";
        else if (typeof r === "string") txt = r;
        else if (r.result !== undefined) txt = String(r.result) + (r.error ? (" err=" + r.error) : "");
        else txt = String(r);
        lines.push("# resumed: " + String(txt).replace(/[\r\n]+$/, ""));
    } catch (e) { lines.push("# resumed: (读取失败)"); }
    lines.push("");
    function 遍历(node, depth, index) {
        // 失败现场常常是弹窗, 目标节点可能排在很后面, 所以这里的上限比平时扫描高
        if (!node || count >= 1200) return;
        count++;
        var id = "", cls = "", txt = "", desc = "", clk = false, vis = false, box = "";
        try { id = node.id() || ""; } catch (e) { }
        try { cls = node.className() || ""; } catch (e) { }
        try { txt = node.text() || ""; } catch (e) { }
        try { desc = node.desc() || ""; } catch (e) { }
        try { clk = !!node.clickable(); } catch (e) { }
        try { vis = !!node.visibleToUser(); } catch (e) { }
        try {
            var b = node.bounds();
            if (b) box = "(" + b.left + ", " + b.top + ") -> (" + b.right + ", " + b.bottom + ")";
        } catch (e) { }
        lines.push("[" + count + "] ==================");
        lines.push("  ID: " + id);
        lines.push("  Depth: " + depth);
        lines.push("  Index: " + index);
        lines.push("  类名: " + cls);
        lines.push("  文本: " + (txt || "(无)"));
        lines.push("  描述: " + (desc || "(无)"));
        lines.push("  可点击: " + clk);
        lines.push("  可见: " + vis);
        lines.push("  边界: " + (box || "(无)"));
        var n = 0;
        try { n = node.childCount(); } catch (e) { n = 0; }
        for (var i = 0; i < n; i++) {
            var ch = null;
            try { ch = node.child(i); } catch (e) { ch = null; }
            遍历(ch, depth + 1, i);
        }
    }
    try {
        files.ensureDir(配置.取证目录 + "/");
        var root = auto.root;
        if (root) 遍历(root, 0, 0); else lines.push("# auto.root 为空");
        files.write(base + ".txt", lines.join("\n"));
    } catch (e) {
        console.log("控件树保存失败: " + e.message);
        日志("失败现场保存失败: " + e.message);
        return null;
    }
    日志("失败现场控件树已保存: " + base + ".txt (" + count + " 节点)");
    裁剪取证目录();
    return base;
}

// 找"确实换了人"的容器: 滑动被转场吃掉时, 下一轮读到的还是同一个作者。
// 保留 visibleToUser 过滤, 避免拿到信息流里已回收/隐藏的旧容器。
// 最多探测 2 轮: 第一轮落空/同名时短暂等待或补滑, 第二轮仍不行就交给失败计数。

function 找新视频() {
    for (var i = 0; i < 2; i++) {
        if (运行状态.quit) return null;
        看门狗心跳("查找视频容器");
        var t0 = Date.now();
        var c = null;
        运行状态.perf.findTries = (运行状态.perf.findTries || 0) + 1;
        try { c = 找可见控件(id(配置.视频容器控件), 配置.找容器超时, 配置.找容器硬超时); } catch (e) { c = null; }
        运行状态.perf.findMs = (运行状态.perf.findMs || 0) + (Date.now() - t0);
        看门狗心跳("读取视频容器");
        if (!c) {
            if (i === 0) {
                智能等待(250);
                continue;
            }
            // 两次都找不到主容器 ja: 判定为"非用户视频"(直播等, 真机验证 3 份直播扫描 ja=0)。
            // 不置 backOnFeed=false(否则外层会误判信息流丢失而软恢复/硬重启); 交给调用方上滑跳过。
            return { nonVideo: true };
        }
        运行状态.backOnFeed = true;
        看门狗心跳("读取视频作者");
        t0 = Date.now();
        var info = 取视频作者(c);
        运行状态.perf.authorMs = (运行状态.perf.authorMs || 0) + (Date.now() - t0);
        if (!info) {
            // 整屏广告(团购/本地生活卡)通常没有作者标题: 先判广告, 命中就直接跳过,
            // 否则会一路走到"未找到主容器"+取证, 把广告误记成页面丢失。
            if (是整屏广告(c)) {
                c.recycle();
                return { fullAd: true };
            }
            c.recycle();
            if (i === 0) { 智能等待(200); continue; }
            运行状态.backOnFeed = false;
            return { noTitle: true };
        }
        if (运行状态.lastAuthor && info.name === 运行状态.lastAuthor) {
            警告("滑动未生效，补滑一次" + (i === 0 ? "" : "(最后一次)"));
            c.recycle();
            上滑();
            智能等待(350);
            continue;
        }
        运行状态.lastAuthor = info.name;
        return { container: c, info: info };
    }
    运行状态.backOnFeed = false;
    return null;
}

// 处理一个视频: 找容器 → 过滤 → 进主页。返回 success / skip / fail / nonvideo。

// 2026-11-11(真机现场抓到的): nonVideo 里有相当一部分其实是**直播卡 / 品牌广告卡**,
// 现场节点: "点击进入直播间"(tnh) / "讲解中 丨"(shg) / "@雅迪电动车官方甄选"(4iv)。
// 这些不是崩溃后的空转, 单独记 ad 才能看出"直播占比", 也让 nonVideo 只剩真空转。
// 查询全部限时: 失败现场本来就是无障碍最忙的时候。
function 是直播或广告卡() {
    var 标 = ["点击进入直播间", "讲解中", "官方甄选"];
    for (var i = 0; i < 标.length; i++) {
        var 词 = 标[i];
        try {
            var n = 限时执行(function () { return textContains(词).visibleToUser(true).findOne(400); }, 800, "adcard");
            if (n) { try { n.recycle(); } catch (eR) { } return 词; }
        } catch (e) { }
    }
    return null;
}

function 处理视频(blockMatcher) {
    // perf 必须先重置: 原来 quit 早退在重置之前, 主循环退出前还会打一行上一视频的分段耗时。
    运行状态.perf = { distMs: -1, readyMs: 0, capMs: 0, capPath: "", backMs: 0, findTries: 0, clickMs: 0, slideMs: 0 };
    if (运行状态.quit) return "skip";
    看门狗心跳("准备处理视频");
    运行状态.homeOkThisVideo = false;   // 本轮身份校验是否真的通过(供主循环清零连续失败)
    var fresh = 找新视频();
    if (fresh && fresh.nonVideo) {
        // 非用户视频(直播等): 只滑过, 不算连续失败。连续多次由主循环做一次软验证。
        // 11-01 日志证明: 进主页一次崩溃后, 会连出两条"非用户视频"; 把两者同算失败
        // 等于把一次异常放大成一次硬重启。
        警告("非用户视频(无主容器), 跳过到下一条");
        var 广告卡标记 = 是直播或广告卡();
        if (广告卡标记) {
            警告("直播/广告卡(" + 广告卡标记 + "), 记 ad, 不算非视频");
            记跳过("ad");
        } else {
            运行状态.skipNonVideo = (运行状态.skipNonVideo || 0) + 1;
            记跳过("nonVideo");
        }
        // 摘要日志(生产控制台)会把普通 WARN 过滤掉, 导致报告/日志看不出"真直播"与"崩溃空转"的区别。
        // 只在首条与每 40 条打一次, 避免刷屏, 又不会把本条埋点吞掉。
        if (运行状态.skipNonVideo === 1 || 运行状态.skipNonVideo % 40 === 0) {
            日志("非用户视频: 无主容器(直播/非标准), 累计=" + 运行状态.skipNonVideo);
        }
        return "nonvideo";
    }
    if (fresh && fresh.fullAd) {
        // 整屏广告是正常信息流内容, 不是页面丢失: 只记 skip, 不计连续失败。
        警告("整屏广告(无作者+lb2/k8u), 跳过到下一条");
        运行状态.skipFullAd = (运行状态.skipFullAd || 0) + 1;
        记跳过("adFull");
        return "skip";
    }
    if (fresh && fresh.noTitle) {
        记失败("noTitleWidget");
        记日志错误("容器在但取不到作者(非广告)");
        if (运行状态.dumpCount < 5) {
            运行状态.dumpCount++;
            try { 导出控件树("noTitle"); } catch (e) { 记日志错误("失败取证异常", e); }
        }
        return "fail";
    }
    if (!fresh) {
        // 非用户视频(直播等)常无主容器: 先尝试上滑跳过, 避免直接记 fail
        try { 上滑(); 智能等待(配置.返回延迟 || 500); } catch (e) { }
        if (!视频容器就绪()) {
            记失败("noContainer");
            记日志错误("未找到主容器");

            // 失败现场取证: 每轮最多 5 份, 免得连着失败把存储写满
            if (运行状态.dumpCount < 5) {
                运行状态.dumpCount++;
                try { 导出控件树("noContainer"); } catch (e) { 记日志错误("失败取证异常", e); }
            }
            return "fail";
        }
        // 2026-11-02 修复(B1): 容器就绪说明上滑后确实上来了一条可用的视频, 不能返回 nonvideo。
        // 旧实现注释写着"交由后续流程继续", 代码却返回 nonvideo, 主循环的 nonvideo 分支会再上滑一次,
        // 结果这条已经滑到眼前的视频被整条跳过(不计 skip/fail, 也不进主页), 还多耗一次滑动 + 返回延迟,
        // 并把 连续非用户 推到 2 触发一次本不该有的软切换。
        // 现在返回 skip: 不计连续失败(见 AGENT_RULES B8), 主循环也不会再多滑。
        警告("找容器抖动后已就绪, 本条跳过");
        return "skip";
    }
    var container = fresh.container;
    var authorInfo = fresh.info;
    var authorName = authorInfo.name;
    日志("作者: " + authorName);
    看门狗心跳("检查视频");
    var chk = 检查视频(container, blockMatcher, authorName);
    if (chk.action !== 'process') {
        警告(chk.reason);
        // 点赞数解析失败在旧报告里计的是 fail(不是 skip), 保持同一口径。
        if (chk.cat === "likeParseFail") 记失败("likeParseFail");
        else 记跳过(chk.cat);
        return 回收并返回(container, 'skip');
    }
    看门狗心跳("进入作者主页");
    return 进主页(container, authorInfo.widget, authorName, chk);
}

// ======== 访客回访 ========

function 在访客页() {
    var title = 找可见控件(id(配置.标题控件), 500);
    return title && title.text() === "主页访客";
}

// 访客流程不依赖更新词库是否开启: 必要时自己拉起抖音并回到"我"页。

function 确保我的页() {
    if (在访客页()) return true;
    if (!在我的页()) {
        try {
            if (currentPackage() !== 应用包名) {
                app.launchPackage(应用包名);
                等待应用前台(配置.启动等待);
            }
        } catch (eLaunch) { }
        if (!在我的页() && !点控件("desc", "我，按钮", { timeout: 3000 })) {
            日志("未找到‘我’页入口");
            return false;
        }
    }
    if (!等我的页(10)) {
        日志("‘我’页未就绪");
        return false;
    }
    return true;
}

// 从"我"页点进访客列表。

function 进访客() {
    if (在访客页()) return true;
    if (!确保我的页()) return false;
    var entry = descContains(配置.访客入口文本).clickable(true).findOne(3000);
    if (entry) {
        entry.click();
        sleep(配置.页面等待);
        看门狗心跳("进访客-入口点击");
        return 在访客页();
    }
    日志("未找到访客入口");
    return false;
}

// 当前屏幕上的访客条目。

function 取访客() {
    var recycler = 找可见控件(id(配置.访客列表控件), 2000);
    if (!recycler) return [];
    // 整列表 find 是重查询, 必须走 限时执行, 否则访客多时会长时间不可中断(quit 也看不到)。
    try {
        return 限时执行(function () {
            return recycler.find(id(配置.访客条目控件).visibleToUser(true)) || [];
        }, 配置.普通查询硬超时 || 3000, "visitor_items");
    } catch (e) { if (是查询超时(e)) throw e; return []; }
}

// 条目里的昵称(去掉 @)。

function 取访客昵称(item) {
    var w = null;
    try {
        w = 限时执行(function () { return item.findOne(id(配置.访客昵称控件)); },
            配置.普通查询硬超时 || 3000, "visitor_nick");
    } catch (e) { if (是查询超时(e)) throw e; w = null; }
    return w ? (w.text() || "").replace(/^@/, "") : "";
}

// 点头像进访客主页。

function 点头像(item) {
    var avatar = null;
    try {
        avatar = 限时执行(function () { return item.findOne(id(配置.头像控件).clickable(true)); },
            配置.普通查询硬超时 || 3000, "visitor_avatar");
    } catch (e) { if (是查询超时(e)) throw e; avatar = null; }
    if (avatar && avatar.click()) {
        sleep(配置.主页延迟);
        看门狗心跳("点头像-点击成功");
        return true;
    }
    return false;
}

// 进访客 的薄封装, 让调用处语义更清楚。

function 进访客页() {
    if (!进访客()) { 日志("进入访客页失败，退出"); return false; }
    return true;
}

function 访客列表回顶() {
    var list = 找可见控件(id(配置.访客列表控件), 2000);
    if (!list) return false;
    for (var i = 0; i < (配置.访客列表回顶次数 || 8); i++) {
        try { list.scrollBackward(); } catch (e) { break; }
        sleep(250);
        看门狗心跳("访客回顶-第" + (i+1) + "次");
    }
    return 取访客().length > 0;
}

// 小写昵称 -> 原始屏蔽词, 供访客页快速判断。

function 建屏蔽查找表(blockSet) {
    var lookup = Object.create(null);
    (blockSet.粉丝名单 || []).forEach(function (n) { lookup[n.toLowerCase()] = n; });
    (blockSet.男性名单 || []).forEach(function (n) { lookup[n.toLowerCase()] = n; });
    (blockSet.老女名单 || []).forEach(function (n) { lookup[n.toLowerCase()] = n; });
    return lookup;
}

// 访客作品页点赞: 全屏找点赞按钮(该页没有作者容器可用), 复用同一套核心。
function 点赞当前页面() {
    function 读() {
        var n = null;
        try { n = id(配置.点赞按钮控件).visibleToUser(true).findOne(1500); } catch (e) { n = null; }
        return n ? { node: n, desc: (function () { try { return n.desc() || ""; } catch (e2) { return ""; } })() } : { node: null, desc: "" };
    }
    return 点赞按钮核心(
        function () { try { return id(配置.点赞按钮控件).visibleToUser(true).findOne(3000); } catch (e) { return null; } },
        读, "访客");
}

// 打开访客首作品: 单一方法 —— 点当前屏第一张作品卡片 → 验证是否进作品页 → 不通过就 back 返回。
// 已按基石 1 收敛: 去掉"2 轮 + 上滑换卡片重试"。点一次, 验证, 不通过即返回。
function 打开访客首作品() {
    var cards = [];
    try {
        cards = 限时执行(function () {
            return id(配置.作品卡片控件).visibleToUser(true).find() || [];
        }, 配置.普通查询硬超时 || 3000, "visitor_cards");
    } catch (eCard) { if (是查询超时(eCard)) throw eCard; cards = []; }
    if (!cards.length) {
        try {
            cards = 限时执行(function () {
                return descContains("点赞数").visibleToUser(true).find() || [];
            }, 配置.普通查询硬超时 || 3000, "visitor_cards_desc");
        } catch (eDesc) { if (是查询超时(eDesc)) throw eDesc; cards = []; }
    }
    if (!cards.length) { 警告("访客首作品: 未找到作品卡片"); return false; }
    var target = cards[0];
    var b = null;
    try { b = target.bounds(); } catch (e2) { b = null; }
    if (!b || (b.right - b.left <= 0 && b.bottom - b.top <= 0)) { 警告("访客首作品: 卡片无尺寸"); return false; }
    var clicked = false;
    try { clicked = click(b.centerX(), b.centerY()); } catch (e3) { clicked = false; }
    if (!clicked) { 警告("访客首作品: 点击失败"); return false; }
    智能等待(配置.主页延迟);
    var likeBtn = null;
    try { likeBtn = id(配置.点赞按钮控件).visibleToUser(true).findOne(2500); } catch (e4) { likeBtn = null; }
    if (likeBtn) return true;
    警告("访客首作品: 点开后未进入作品页, 返回");
    back();
    智能等待(配置.主页返回);
    return false;
}

function 点赞访客首作品() {
    if (!打开访客首作品()) {
        警告("访客点赞: 无法打开首作品");
        return { ok: false, 点赞前描述: "", 点赞后描述: "", reason: "work_open_fail" };
    }
    var out = 点赞当前页面();
    back();
    智能等待(配置.主页返回);
    return out;
}

// 处理单个访客: 旧访客/已处理/屏蔽词 → 跳过; 否则点头像回访。返回是否真的回访了。

function 处理访客条目(item, blockedLookup, processedNames, stats) {
    var username = 取访客昵称(item);
    if (!username || processedNames[username]) return false;
    var 有新标记 = false;
    try {
        有新标记 = 限时执行(function () { return !!item.findOne(id(配置.新访客标记控件).visibleToUser(true)); },
            配置.普通查询硬超时 || 3000, "visitor_newflag");
    } catch (e) { if (是查询超时(e)) throw e; 有新标记 = false; }
    if (!有新标记) { processedNames[username] = true; stats.oldSkipped++; 警告("检测到旧访客跳过 " + username); return false; }
    processedNames[username] = true;
    stats.total++;
    运行状态.visitorStats.total++;
    var blockedWord = blockedLookup[username.toLowerCase()];
    if (blockedWord) { stats.blocked++; 警告("[" + stats.total + "] 屏蔽命中跳过 " + username + " (命中: " + blockedWord + ")"); return false; }
    日志("[" + stats.total + "] 检测到新访客点击 " + username);
    看门狗心跳("访客条目-点击头像 " + username);
    if (!点头像(item)) { 警告("  头像点击失败"); return false; }
    看门狗心跳("访客条目-头像点击成功 " + username);
    stats.visited++;
    设置悬浮窗阶段("访客画像:" + username);
    var rec = null, likeDecision = null, likeResult = null;
    if (配置.回访采集画像) {
        var ctx = { km: null, likes: null, caption: null, hasPoi: false, poi: null, 来源: "visitor" };
        var captureFail = null;
        try {
            看门狗心跳("访客条目-采集主页开始 " + username);
            rec = 采集主页(username, ctx);
            看门狗心跳("访客条目-采集主页返回 " + username + " ok=" + !!rec);
        } catch (eCapture) {
            // 查询硬超时是"真卡死"信号, 必须原样上抛交给主循环"重查询超时→立即重启",
            // 不能像其它异常一样被吞成"采集异常"(会让卡死既不重启也不可识别)。
            if (是查询超时(eCapture)) throw eCapture;
            var captureMsg = String(eCapture && eCapture.message || "");
            captureFail = /identity_mismatch|身份/.test(captureMsg)
                ? "identity_mismatch"
                : (/卡|超时|timeout|blocked/i.test(captureMsg) ? "accessibility_blocked" : "exception");
            记日志错误("访客画像采集异常", eCapture);
        }
        if (rec) {
            运行状态.visitorLikeStats.captured++;
            运行状态.visitorLikeStats.scored++;
            // 2026-11-02 修复(B4): visitorStats.captured 原来全文没有自增点(只有定义和打印),
            // 收尾日志"访客统计: … 采集=N"恒为 0, 与"失败"一起看永远对不上。
            // 与 visitorLikeStats.captured 同源自增: 只有真拿到画像才算采集成功。
            运行状态.visitorStats.captured++;
        } else {
            if (!captureFail) captureFail = "page_not_ready";
            运行状态.visitorStats.captureFailed++;
            stats.captureFailed++;
            警告("访客画像采集失败: " + username + " 原因=" + captureFail);
        }
        var score = 访客评分(rec);
        likeDecision = 配置.回访点赞
            ? 选择回访点赞(rec)
            : { eligible: false, 选中: false, score: score, reasons: ["likes_disabled"], 身份键: 画像键(rec ? rec.抖音号 : null, username), reason: "likes_disabled" };
        if (likeDecision.eligible) stats.eligible++;
        if (likeDecision.eligible) 运行状态.visitorStats.eligible++;
        if (likeDecision.preview) stats.preview++;
        if (likeDecision.preview) 运行状态.visitorStats.preview++;
        if (likeDecision.对照组) {
            stats.对照组++;
            运行状态.visitorStats.对照组++;
        }
        日志("访客评分: " + username + " 分=" + score + " 结论=" + likeDecision.reason
            + (likeDecision.reasons && likeDecision.reasons.length ? " [" + likeDecision.reasons.join(",") + "]" : ""));
        // 采集失败时不写 enter 事件: 没有画像的 enter 会让 7 天归因把它当成"进过主页",
        // 而实际什么都没采到。失败原因已经落在 captureFailed 计数和警告里。
        if (配置.采集主页 && rec) {
            追加事件({
                类型: "enter",
                来源: "visitor",
                日期: rec ? 时间戳转日期(rec.时间戳) : 今日字符串(),
                时间戳: rec ? rec.时间戳 : Date.now(),
                运行批次: 运行状态.runId,
                身份键: likeDecision.身份键,
                抖音号: rec ? rec.抖音号 : null,
                昵称: username,
                归一昵称: 归一化昵称(username),
                性别: rec ? rec.性别 : null,
                年龄: rec ? rec.年龄 : null,
                属地: rec ? rec.属地 : null,
                粉丝数: rec ? rec.粉丝数 : null,
                关注数: rec ? rec.关注数 : null,
                获赞数: rec ? rec.获赞数 : null,
                合格: !!likeDecision.eligible,
                选中: !!(likeDecision.选中 && !likeDecision.preview),
                选择原因: likeDecision.reason,
                对照组: !!likeDecision.对照组
            });
        }
        if (likeDecision.选中 && !配置.回访点赞预演) {
            stats.选中++;
            运行状态.visitorStats.选中++;
            设置悬浮窗阶段("访客点赞:" + username);
            likeResult = 点赞访客首作品();
            if (likeResult.ok) {
                stats.likeOk++;
                运行状态.visitorLikeStats.likeOk++;
                运行状态.visitorStats.likeOk++;
                日志("访客点赞成功: " + username);
            } else {
                警告("访客点赞失败: " + username);
            }
            追加事件({
                类型: "like",
                来源: "visitor",
                日期: 今日字符串(),
                时间戳: Date.now(),
                运行批次: 运行状态.runId,
                身份键: likeDecision.身份键,
                抖音号: rec ? rec.抖音号 : null,
                昵称: username,
                归一昵称: 归一化昵称(username),
                选中: true,
                点赞成功: !!(likeResult && likeResult.ok),
                点赞前描述: likeResult ? likeResult.点赞前描述 : "",
                点赞后描述: likeResult ? likeResult.点赞后描述 : ""
            });
            刷新JSONL(true);
        } else if (likeDecision.preview) {
            日志("访客点赞预演: will_like " + username + " 分=" + score);
        }
    }
    back();
    看门狗心跳("访客条目-准备返回 " + username);
    sleep(配置.主页返回);
    if (!在访客页()) sleep(配置.页面等待);
    看门狗心跳("访客条目-返回列表完成 " + username);
    return true;
}

// 访客页逐屏处理, 直到连续 3 屏没有条目, 或某屏没有新访客。

function 回访() {
    日志("=== 开始访客回访 ===");
    看门狗心跳("访客回访-开始");
    if (!进访客页()) { 日志("=== 访客回访结束 ==="); return; }
    日志("已进入访客页");
    看门狗心跳("访客回访-进入访客页");
    设置悬浮窗阶段("访客列表");
    if (访客列表回顶()) 日志("访客列表已回顶");
    看门狗心跳("访客回访-列表回顶完成");
    运行状态.appOpen = true;   // 已经在抖音里, 视频阶段可以 预热启动 复用
    var blockSet = 读数据();
    if (!blockSet) {
        警告("屏蔽词数据不可用, 跳过访客回访: " + (数据完整性失败 || "unknown"));
        日志("=== 访客回访结束 ===");
        return;
    }
    日志("固定词:" + (blockSet.固定词 || []).length + " 粉丝名单:" + (blockSet.粉丝名单 || []).length + " 男性名单:" + (blockSet.男性名单 || []).length);
    var blockedLookup = 建屏蔽查找表(blockSet);
    var processedNames = Object.create(null);
    var stats = { total: 0, visited: 0, blocked: 0, oldSkipped: 0, emptyCount: 0, captureFailed: 0, eligible: 0, preview: 0, 对照组: 0, 选中: 0, likeOk: 0 };
    while (true) {
        if (运行状态.quit) break;
        看门狗心跳("访客回访-循环开始 emptyCount=" + stats.emptyCount);
        var items = 取访客();
        看门狗心跳("访客回访-取到条目 " + items.length + "个");
        if (!items.length) {
            if (++stats.emptyCount >= 3) { 日志("无更多访客,结束"); break; }
            // 必须传 listId: 否则 滚动列表 会去找信息流的 sm7(访客页没有), 白等 500ms 后只按坐标滑。
            滚动列表({ listId: 配置.访客列表控件, yFrom: 运行状态.screenHeight * 0.75, yTo: 运行状态.screenHeight * 0.35, dur: 400, delay: 配置.滚动延迟 });
            看门狗心跳("访客回访-滚动完成");
            continue;
        }
        stats.emptyCount = 0;
        var foundNewOnPage = false;
        for (var i = 0; i < items.length; i++) {
            if (运行状态.quit) break;
            if (处理访客条目(items[i], blockedLookup, processedNames, stats)) {
                foundNewOnPage = true;
            }
        }
        if (!foundNewOnPage) { 日志("当前页没有新访客结束"); break; }
        滚动列表({ listId: 配置.访客列表控件, yFrom: 运行状态.screenHeight * 0.75, yTo: 运行状态.screenHeight * 0.35, dur: 400, delay: 配置.滚动延迟 });
        看门狗心跳("访客回访-翻页滚动完成");
    }
    if (运行状态.maleBuffer.length || 运行状态.oldFemaleBuffer.length) 刷新批次();
    看门狗心跳("访客回访-结束 total=" + stats.total);
    日志("处理: " + stats.total + " 回访: " + stats.visited + " 屏蔽跳过: " + stats.blocked + " 旧访客跳过: " + stats.oldSkipped
        + " 采集中失败: " + stats.captureFailed + " 评分合格: " + stats.eligible
        + " 预演: " + stats.preview + " 对照: " + stats.对照组 + " 选中: " + stats.选中 + " 点赞成功: " + stats.likeOk
        + " 男性新增: " + 运行状态.visitorStats.maleAdded + " 男性重复: " + 运行状态.visitorStats.maleDuplicate);
    日志("=== 访客回访结束 ===");
}

// ======== 统计与报告(内存指标驱动) ========
// 报告不再解析 日志.txt, 而是全程在内存累加: 退出键 / 看门狗强退 / 正常收尾 三条路径都能出报告。
// 日志.txt 仍然保留(A5 事故证据 + 人工排查), 但它不再是报告的输入。
// 被强杀(进程消失)的轮次没有内存报告, 只剩 日志.txt 供人工排查 —— 这是本条改动的已知取舍。

// 单页(附近/推荐)的统计骨架。
function 新建页() {
    return {
        total: 0, success: 0, noDistance: 0,
        noDistanceSampleEnter: 0, noDistanceSampleSkip: 0,
        noDistanceReasons: { no_node: 0, poi_only: 0, parse_fail: 0, not_ready: 0 },
        skip: { distance: 0, likeThreshold: 0, blocked: 0, ad: 0, adFull: 0, adAccount: 0, nonVideo: 0 },
        fail: { noContainer: 0, likeParseFail: 0, noTitleWidget: 0, clickFail: 0 }
    };
}

function 新建统计() {
    return {
        total: 0, success: 0,
        skip: { distance: 0, likeThreshold: 0, blocked: 0, ad: 0, adFull: 0, adAccount: 0, nonVideo: 0 },
        fail: { noContainer: 0, likeParseFail: 0, noTitleWidget: 0, clickFail: 0 },
        restarts: 0, batches: 0, breaks: 0, softSwitches: 0, hardRestarts: 0,
        启动失败: 0, 停止失败: 0,   // R41: 启动/停止类故障单独计数, 报告可见(原来只混在日志里)
        身份失败: 0, 超时数: 0,     // T4: 数据质量门/指标用
        首屏赞超时: 0,              // 可选字段超时(不再触发硬重启, 但要可见)
        距离超时: 0,                // 距离查询超时(按无距离处理, 不计失败)
        页签超时: 0,                // 作品页签超时(作品数记 null, 不计失败)
        昵称未读到: 0,              // 进主页后昵称没渲染出来(不等于身份不符)
        抖音号超时: 0,              // 抖音号(5no)异步超时(回退昵称, 不重启)
        标签超时: 0,                // 标签(g46)超时(性别/年龄/属地记 unknown, 不重启)
        有距离: 0, 无距离: 0, 距离过大: 0,   // A3 判读用: 距离这条过滤口到底挡住了什么
        batchCounts: { nearby: 0, recommend: 0 },
        pages: { nearby: 新建页(), recommend: 新建页() },
        homeVisits: 0, visitLimit: 0, exitReason: "", visitor: null,
        blockwordCategories: { 固定词: 0, 粉丝名单: 0, genderAge: 0, genderAgeOldFemale: 0, feature: 0, interacted: 0 },
        noDistance: 0, noDistanceEnter: 0, noDistanceSampleEnter: 0, noDistanceSampleSkip: 0,
        noDistanceReasons: { no_node: 0, poi_only: 0, parse_fail: 0, not_ready: 0 },
        activeMs: 0, activeVideos: 0,
        perf: { readyMs: 0, capMs: 0, backMs: 0, distMs: 0, findMs: 0, authorMs: 0, clickMs: 0, slideMs: 0, entries: 0 },
        featureAdded: 0
    };
}

// 分类累加器: 顶层与"当前页"各记一份(报告要分附近/推荐)。
function 当前页统计() { return 运行状态.report.pages[运行状态.useNearby ? "nearby" : "recommend"]; }
// 故障现场(2026-11-08): 失败/异常类跳过发生时, **每类只记一次**"该在的控件在不在"。
// 不抓整树(会抢无障碍、也会把日志写爆), 只记 4 个关键 id 的命中状态 + 当前页/包名。
// 由 工具/收一轮.js 拉回电脑端(证据/出错/<戳>_现场/), 让"偶发一次"的失败不再只能靠猜。
var 故障现场已记 = {};
// 2026-11-11(用户要求: 广告/进不去主页时做控件扫描): 只在指定故障上各记一次「控件指纹」,
// 抓当前屏幕前 40 个可见节点的 id/类名/文本/纵坐标, 用来事后定位广告节点或新版式。
// 查询必须限时: 之前 exists() 无超时把主线程卡过 31 秒(见 记故障现场 注释)。
function 抓控件指纹(上限) {
    var out = [], lim = 上限 || 40;
    try {
        // 2026-11-11 修正: idMatches(".*") 实测返回 0 个节点(本文件第 17 行早就记过这条), 抓出来是空壳。
        // 改抓**带文本的节点**(Text/desc) —— 广告位/容器缺失时最有用的是屏幕上到底写了什么。
        var 节 = 限时执行(function () { return textMatches("^.{1,40}$").visibleToUser(true).find() || []; }, 3000, "故障抓树");
        for (var i = 0; i < 节.length && out.length < lim; i++) {
            var n = 节[i], b = null, t = "", cls = "", idv = "";
            try { b = n.bounds(); } catch (e1) { }
            try { t = String(n.text() || ""); } catch (e2) { }
            if (!t) { try { t = String(n.desc() || ""); } catch (e3) { } }
            try { cls = String(n.className() || ""); } catch (e4) { }
            try { idv = String(n.id() || ""); } catch (e5) { }
            out.push({ id: idv.replace(/^com\.ss\.android\.ugc\.aweme:id\//, ""), cls: cls.replace(/^android\.widget\./, ""), t: t.slice(0, 20), y: b ? b.centerY() : -1 });
            try { n.recycle(); } catch (e6) { }
        }
    } catch (e) { out.push({ err: String((e && e.message) || e).slice(0, 40) }); }
    return out;
}

function 记故障现场(cat, 备注) {
    try {
        if (!cat || 故障现场已记[cat]) return;
        故障现场已记[cat] = true;
        var 关键 = [];
        function 查(名, idStr) {
            // 2026-11-09 血案: 这里原来直接 `id(x).exists()`, 在 likeParseFail 那条上把主线程卡了 31 秒,
            // 触发看门狗"无进展"强制停止整轮。exists() 本身没有超时, 必须自己套 限时执行。
            try {
                var 有 = 限时执行(function () { return id(idStr).exists(); }, 300, "故障现场_" + 名);
                关键.push(名 + "=" + (有 ? 1 : 0));
            } catch (e) { 关键.push(名 + "=?"); }
        }
        查("容器", 配置.视频容器控件);
        查("点赞数", 配置.点赞数控件);
        查("昵称", 配置.昵称控件);
        // 不再查 标签行: 它是**主页**控件, 信息流里永远是 0, 记进来只会误导
        // (2026-11-09 实测 5 条现场全是 标签行=0, 与失败原因无关)。
        var 行 = {
            时间: 格式化时间(new Date()),
            分类: cat,
            备注: 备注 || "",
            页面: 运行状态.useNearby ? "附近" : "推荐",
            包名: (function () { try { return String(currentPackage()); } catch (e) { return ""; } })(),
            关键控件: 关键.join(" "),
            // 用户要的: 找不到容器 / 点不开主页(进不去) / 整屏广告 这类「看不清是什么」的现场要抓树。
            控件树: (["noContainer", "clickFail", "adFull", "nonVideo", "noTitleWidget"].indexOf(cat) >= 0) ? 抓控件指纹(40) : undefined
        };
        files.append(配置.日志目录 + "/故障现场.jsonl", JSON.stringify(行) + "\n");
    } catch (e) { }
}

function 记跳过(cat) {
    var r = 运行状态.report; if (!r || !cat || r.skip[cat] === undefined) return;
    r.skip[cat]++; 当前页统计().skip[cat]++;
    if (cat === "likeParseFail" || cat === "nonVideo" || cat === "adFull") 记故障现场(cat, "");
}
function 记失败(cat) {
    var r = 运行状态.report; if (!r || !cat || r.fail[cat] === undefined) return;
    r.fail[cat]++; 当前页统计().fail[cat]++;
    记故障现场(cat, "");
}
function 记成功() {
    var r = 运行状态.report; if (!r) return;
    r.success++; 当前页统计().success++;
}
function 记无距离原因(原因) {
    var r = 运行状态.report; if (!r || !原因) return;
    if (r.noDistanceReasons[原因] !== undefined) r.noDistanceReasons[原因]++;
    var pg = 当前页统计();
    if (pg.noDistanceReasons[原因] !== undefined) pg.noDistanceReasons[原因]++;
}
function 记无距离字段(键) {
    var r = 运行状态.report; if (!r) return;
    if (r[键] === undefined) return;
    r[键]++; 当前页统计()[键]++;
}
// 屏蔽词分类(报告"命中分布"): 建匹配器的 cat -> 报告字段
var 屏蔽分类映射 = { fixed: "固定词", followed: "粉丝名单", maleNames: "genderAge", oldFemaleNames: "genderAgeOldFemale", feature: "feature", success: "interacted" };
function 记屏蔽分类(cat) {
    var r = 运行状态.report; if (!r) return;
    var k = 屏蔽分类映射[cat]; if (!k) return;
    r.blockwordCategories[k]++;
}

// 汇总统计、词库规模和时长。

function 统计指标(stats, startTime, endTime, bwData) {
    bwData = bwData || {};   // 数据不可用时 读数据 返回 null, 报告不能因此整体抛错
    var bwCounts = {
        固定词: (bwData.固定词 || []).length,
        粉丝名单: (bwData.粉丝名单 || []).length,
        genderAge: (bwData.男性名单 || []).length,
        genderAgeOldFemale: (bwData.老女名单 || []).length,
已互动: 0,
    };
    for (var d in (bwData.已互动 || {})) bwCounts.已互动 += (bwData.已互动[d] || []).length;
    var metrics = {
        total: stats.total, success: stats.success, skip: stats.skip, fail: stats.fail,
        restarts: stats.restarts, batches: stats.batches, breaks: stats.breaks,
        启动失败: stats.启动失败 || 0, 停止失败: stats.停止失败 || 0,
        质量: stats.质量 || null,
        batchCounts: stats.batchCounts, pages: stats.pages,
        homeVisits: stats.homeVisits, visitLimit: stats.visitLimit, exitReason: stats.exitReason,
        softSwitches: stats.softSwitches, hardRestarts: stats.hardRestarts,
        visitor: stats.visitor,
        blockwordCategories: stats.blockwordCategories, bwCounts: bwCounts,
        noDistance: stats.noDistance, noDistanceEnter: stats.noDistanceEnter,
        noDistanceSampleEnter: stats.noDistanceSampleEnter, noDistanceSampleSkip: stats.noDistanceSampleSkip,
        noDistanceReasons: stats.noDistanceReasons,
        activeMs: stats.activeMs, activeVideos: stats.activeVideos, perf: stats.perf,
        特征黑名单: (bwData.特征黑名单 || []).slice(),
        特征统计: bwData.特征统计 || {},
        featureAdded: stats.featureAdded || 0
    };
    if (startTime && endTime && endTime > startTime) {
        metrics.durationSec = (endTime - startTime) / 1000;
        if (stats.total > 0) metrics.avgSec = metrics.durationSec / stats.total;
    }
    if (stats.activeMs > 0 && stats.activeVideos > 0) {
        metrics.activeSec = stats.activeMs / 1000;
        metrics.activeAvgSec = metrics.activeSec / stats.activeVideos;
    }
    // 报告里这几块以前一直不显示(生成文本报告在读, 但没人填)。这里统一接上数据源:
    //   今日累计 = events.jsonl; 回访点赞 = 关系快照 + events; 女性年龄 = 画像索引。
    //   7天回关归因不在脚本内做: 电脑端拿 关系快照 + events 自行归因(脚本只保证两者落盘)。
    // 每一项独立兜底: 之前 5 项共用一个 try, 一项抛错会连带丢掉其余全部补充统计。
    try {
        var relDb = 整理关系库(bwData.关系快照);
        var latest = 最新关系快照(relDb);
        if (latest) {
            metrics.followCount = {
                日期: latest.日期,
                fans: latest.day.粉丝数 || 0,
                follow: latest.day.关注数 || 0
            };
            metrics.mutualCount = latest.day.互关数 || 0;
            metrics.relationDate = latest.日期;
        }
    } catch (eRel) { 日志("报告补充统计(关系)失败: " + eRel.message); }
    try {
        metrics.todayStats = 统计今日事件();
        metrics.todayStats.videos = (bwData.今日日期 === 今日字符串()) ? (bwData.今日视频数 || 0) : 0;
    } catch (eTodayEv) { 日志("报告补充统计(今日事件)失败: " + eTodayEv.message); }
    try {
        metrics.allFemaleAge = 读女性年龄();
    } catch (eFemale) { 日志("报告补充统计(女性年龄)失败: " + eFemale.message); }
    return metrics;
}

// ======== 今日累计 / 回访点赞统计 ========

function 统计今日事件() {
    var today = 今日字符串();
    var out = { enter: 0, capture: 0, likeSelected: 0, likeOk: 0 };
    遍历事件(function (ev) {
        if (ev.日期 !== today) return;
        if (ev.类型 === "enter") {
            out.enter++;
            // v8 已删 采集成功 字段; 有任一画像来源字段才算真采到, 否则该 enter 只是空记录。
            // 性别 "unknown" / "male" 这类枚举不是"采到画像"的证据(unknown 占一半, 等于没采到),
            // 只有 抖音号、female、属地、粉丝数 才算来源。
            if (ev.抖音号 || ev.性别 === "female" || ev.属地 || (ev.粉丝数 !== null && ev.粉丝数 !== undefined)) out.capture++;
        } else if (ev.类型 === "like") {
            if (ev.选中) out.likeSelected++;
            if (ev.点赞成功) out.likeOk++;
        }
    });
    return out;
}

// 女性年龄(3岁一档): 只统计窗口内(画像归档天数)的记录, 同一个人取最后一条。
// 流式读 + 每人只留 {gender, age, ts}, 不把几十万行整档解析成对象数组。

function 读女性年龄() {
    读画像索引();
    if (运行状态.femaleAgeDirty || !运行状态.femaleAgeStats) {
        运行状态.femaleAgeStats = 计算女性年龄统计();
        运行状态.femaleAgeDirty = false;
    }
    return 运行状态.femaleAgeStats;
}

// 生成便于阅读的文本报告。

function 生成文本报告(metrics) {
    var total = metrics.total;
    if (!total) return "无有效日志记录\n";
    function 百分比(p, t) { return t ? ((p / t) * 100).toFixed(1) + "%" : "0.0%"; }
    function 求和(o) { var s = 0; for (var k in o) s += o[k]; return s; }
    function 条形(p, t) {
        var r = t ? p / t : 0;
        // 钳到 [0,20]: 计数一旦大于总数(历史上灌过水), repeat(负数) 会抛 RangeError 整份报告作废。
        var n = Math.max(0, Math.min(20, Math.round(r * 20)));
        return "█".repeat(n) + "░".repeat(20 - n);
    }
    function 千分位(n) { return ("" + n).replace(/\B(?=(\d{3})+(?!\d))/g, ","); }
    var skipTotal = 求和(metrics.skip);
    var failTotal = 求和(metrics.fail);
    var bw = metrics.bwCounts;
    var bh = metrics.blockwordCategories;
    var now = new Date();
    var nowStr = 格式化时间(now).slice(0, 19);
    var L = [];
    var S = "=".repeat(60);
    var sep = "─".repeat(56);
    L.push(S);
    L.push("              抖音互动分析报告    " + nowStr);
    L.push(S);
    L.push("");

    // ── 运行概览 ──
    L.push("── 运行概览 " + "─".repeat(46));
    L.push("");
    var dur = metrics.durationSec > 0
        ? Math.floor(metrics.durationSec / 60) + "分" + Math.floor(metrics.durationSec % 60) + "秒"
        : "-";
    var avg = metrics.avgSec ? metrics.avgSec.toFixed(1) + "秒/视频" : "-";
    var activeDur = metrics.activeSec > 0
        ? Math.floor(metrics.activeSec / 60) + "分" + Math.floor(metrics.activeSec % 60) + "秒"
        : "-";
    var activeAvg = metrics.activeAvgSec ? metrics.activeAvgSec.toFixed(1) + "秒/视频" : "-";
    L.push("  总视频  " + 千分位(total).padStart(7) + "    成功  " + 千分位(metrics.success).padStart(5)
        + " (" + 百分比(metrics.success, total).slice(0, 5).padStart(5) + ")");
    L.push("  跳过    " + 千分位(skipTotal).padStart(7) + "    失败  " + 千分位(failTotal).padStart(5)
        + " (" + 百分比(failTotal, total).slice(0, 5).padStart(5) + ")");
    L.push("  活跃    " + activeDur.padStart(7) + "    活跃均值  " + activeAvg + " (主指标)");
    L.push("  墙钟    " + dur.padStart(7) + "    墙钟均值  " + avg);
    if (metrics.perf && metrics.perf.entries > 0) {
        var pf = metrics.perf;
        L.push("  阶段    就绪 " + (pf.readyMs / 1000).toFixed(1)
            + "s / 采集 " + (pf.capMs / 1000).toFixed(1)
            + "s / 返回 " + (pf.backMs / 1000).toFixed(1)
            + "s / 找容器 " + (pf.findMs / 1000).toFixed(1) + "s");
        L.push("          作者 " + (pf.authorMs / 1000).toFixed(1)
            + "s / 距离 " + (pf.distMs / 1000).toFixed(1)
            + "s / 点击 " + ((pf.clickMs || 0) / 1000).toFixed(1)
            + "s / 上滑 " + ((pf.slideMs || 0) / 1000).toFixed(1) + "s");
    }
    L.push("  批次    " + 千分位(metrics.batches).padStart(7) + "    休息  " + 千分位(metrics.breaks));
    L.push("  重启    " + 千分位(metrics.restarts).padStart(7) + "    页切换  附近 " + metrics.batchCounts.nearby + " / 推荐 " + metrics.batchCounts.recommend);
    L.push("  故障    启动失败 " + 千分位(metrics.启动失败 || 0).padStart(3) + "    停止失败 " + 千分位(metrics.停止失败 || 0));
    if (metrics.todayStats) {
        var ts = metrics.todayStats;
        L.push("  今日累计  视频 " + 千分位(ts.videos).padStart(5)
            + "    主页 " + 千分位(ts.enter).padStart(4)
            + "    采集 " + 千分位(ts.capture).padStart(4)
            + "    点赞 " + 千分位(ts.likeOk).padStart(3) + "/" + 千分位(ts.likeSelected));
    }
    if (metrics.followCount && metrics.followCount.follow !== undefined) {
        var mutualN = metrics.mutualCount || 0;
        var mutualRate = metrics.followCount.fans > 0 ? 百分比(mutualN, metrics.followCount.fans) : "0.0%";
        L.push("  关注/粉丝  " + 千分位(metrics.followCount.follow).padStart(7) + "  /  " + 千分位(metrics.followCount.fans)
            + "    当前互关 " + 千分位(mutualN) + " (" + mutualRate + ")");
        if (metrics.relationDate) L.push("  关系快照    " + metrics.relationDate);
    }
    if (metrics.exitReason || metrics.homeVisits || metrics.softSwitches || metrics.hardRestarts) {
        L.push("  本轮        视频 " + 千分位(metrics.total)
            + "    访问主页 " + 千分位(metrics.homeVisits || 0)
            + " / " + (metrics.visitLimit > 0 ? 千分位(metrics.visitLimit) : "不限")
            + "    软切换 " + 千分位(metrics.softSwitches || 0)
            + "    硬重启 " + 千分位(metrics.hardRestarts || 0)
        );
        if (metrics.exitReason) L.push("  提前退出    " + metrics.exitReason);
    }
    L.push("");

    // ── 处理漏斗 ──
    L.push("── 处理漏斗 " + "─".repeat(46));
    L.push("");
    var s = metrics.skip, f = metrics.fail;
    var fFail = f.noContainer + f.likeParseFail + f.noTitleWidget + f.clickFail;
    function 加行(label, v, t) {
        return "  " + label.padEnd(14) + 千分位(v).padStart(6) + "  " + 条形(v, t)
            + " " + 百分比(v, t).slice(0, 5).padStart(5);
    }
    function 条件加行(label, v) { if (v > 0) L.push(加行(label, v, total)); }
    L.push(加行("总视频", total, total));
    条件加行("屏蔽跳过", s.blocked);
    条件加行("高赞跳过", s.likeThreshold);
    条件加行("距离跳过", s.distance);
    条件加行("直播跳过", s.nonVideo);
    条件加行("整屏广告跳过", s.adFull);
    条件加行("文案广告跳过", s.ad);
    条件加行("广告号跳过", s.adAccount);
    if (metrics.noDistance > 0) {
        L.push("  " + "└ 无距离跳过".padEnd(14) + 千分位(metrics.noDistance).padStart(6) + "  " + 条形(metrics.noDistance, total)
            + " " + 百分比(metrics.noDistance, total).slice(0, 5).padStart(5));
    }
    if (metrics.noDistanceEnter > 0) {
        L.push(加行("无距离进入", metrics.noDistanceEnter, total));
    }
    var ndr = metrics.noDistanceReasons || {};
    var ndrTotal = (ndr.no_node || 0) + (ndr.poi_only || 0) + (ndr.parse_fail || 0) + (ndr.not_ready || 0);
    if (ndrTotal > 0) {
        L.push("  " + "└ 无距离原因".padEnd(14)
            + " no_node " + 千分位(ndr.no_node || 0)
            + " / poi_only " + 千分位(ndr.poi_only || 0)
            + " / parse_fail " + 千分位(ndr.parse_fail || 0)
            + " / not_ready " + 千分位(ndr.not_ready || 0));
    }
    var ndSampleTotal = (metrics.noDistanceSampleEnter || 0) + (metrics.noDistanceSampleSkip || 0);
    if (ndSampleTotal > 0) {
        L.push("  " + "└ 无距离采样".padEnd(14)
            + " 保留 " + 千分位(metrics.noDistanceSampleEnter || 0)
            + " / 跳过 " + 千分位(metrics.noDistanceSampleSkip || 0)
            + " (实际保留 " + 百分比(metrics.noDistanceSampleEnter || 0, ndSampleTotal) + ")");
    }
    条件加行("控件/点击失败", fFail);
    L.push("  " + sep);
    L.push(加行("成功互动", metrics.success, total));
    L.push("");

    // ── 页面对比 ──
    L.push("── 页面对比 " + "─".repeat(46));
    L.push("");
    var pages = [["nearby", "附近页"], ["recommend", "推荐页"]];
    for (var i = 0; i < pages.length; i++) {
        var k = pages[i][0], lb = pages[i][1];
        var p = metrics.pages[k];
        var pSuccessRate = p.total > 0 ? 百分比(p.success, p.total) : "0.0%";
        L.push("  " + lb + "  " + 千分位(p.total) + "个 (" + 百分比(p.total, total).slice(0, 5).padStart(5)
            + ")  成功 " + 千分位(p.success) + " (" + pSuccessRate.slice(0, 5).padStart(5)
            + ")  跳过 " + 千分位(求和(p.skip)) + "  失败 " + 千分位(求和(p.fail)));
    }
    L.push("");
    if (metrics.visitor && metrics.visitor.total > 0) {
        var vs = metrics.visitor;
        L.push("── 访客回访 " + "─".repeat(46));
        L.push("");
        L.push("  访客 " + 千分位(vs.total) + "    采集 " + 千分位(vs.captured)
            + "    失败 " + 千分位(vs.captureFailed) + "    男性新增 " + 千分位(vs.maleAdded)
            + "    男性重复 " + 千分位(vs.maleDuplicate));
        L.push("  点赞        合格 " + 千分位(vs.eligible) + "    对照 " + 千分位(vs.对照组)
            + "    选中 " + 千分位(vs.选中) + "    成功 " + 千分位(vs.likeOk));
        L.push("");
    }
    // ── 屏蔽词 ──
    var bwTotal = bw.固定词 + bw.粉丝名单 + bw.genderAge + (bw.genderAgeOldFemale || 0) + bw.已互动;
    L.push("── 屏蔽词 " + "─".repeat(50));
    L.push("");
    L.push("  词库规模  固定词: " + 千分位(bw.固定词) + "    关注/粉丝: " + 千分位(bw.粉丝名单)
        + "    性别年龄(男): " + 千分位(bw.genderAge) + "    性别年龄(老女): " + 千分位(bw.genderAgeOldFemale || 0)
        + "    已互动: " + 千分位(bw.已互动) + "    (共 " + 千分位(bwTotal) + " 词)");
    var bhTotal = bh.固定词 + bh.粉丝名单 + bh.genderAge + (bh.genderAgeOldFemale || 0) + bh.interacted;
    if (bhTotal > 0) {
        var hitRate = bwTotal > 0 ? ((bhTotal / bwTotal) * 100).toFixed(1) + "%" : "0.0%";
        L.push("  命中分布  固定词: " + 千分位(bh.固定词) + "    关注/粉丝: " + 千分位(bh.粉丝名单)
            + "    性别年龄(男): " + 千分位(bh.genderAge) + "    性别年龄(老女): " + 千分位(bh.genderAgeOldFemale || 0)
            + "    已互动: " + 千分位(bh.interacted));
        L.push("  命中率    " + hitRate + " (" + 千分位(bhTotal) + " 次命中 / " + 千分位(bwTotal) + " 词)");
    } else {
        L.push("  命中分布  (无命中记录)");
    }
    L.push("");

    // ── 特征黑名单(来自 block_data.特征黑名单 / 特征统计) ──
    var fNames = metrics.特征黑名单 || [];
    var fStats = metrics.特征统计 || {};
    if (fNames.length > 0 || Object.keys(fStats).length > 0) {
        L.push("── 特征黑名单 (男性占比高的文案特征) " + "─".repeat(14));
        L.push("");
        L.push("  样本特征词  " + 千分位(Object.keys(fStats).length) + " 个    已入黑名单 " + 千分位(fNames.length) + " 个"
            + "    (样本≥" + 配置.特征样本下限 + " 且 男性占比≥" + Math.round(配置.特征男性占比阈值 * 100) + "%)");
        L.push("  本轮新增    " + 千分位(metrics.featureAdded || 0) + " 个");
        if (fNames.length > 0) L.push("  黑名单词    " + fNames.slice(0, 20).join(" / ") + (fNames.length > 20 ? " …" : ""));
        L.push("");
    }

    // ── 目标画像 (本 run, 来自内存计数器; 不读文件也不读日志行) ──
    var ps = 运行状态.profileStats;
    if (ps && ps.n > 0) {
        var pn = ps.n;
        var gd = ps.性别;
        L.push("── 目标画像 (本run " + 千分位(pn) + " 条) " + "─".repeat(28));
        L.push("");
        var genderKnown = pn - (gd.unknown || 0);
        L.push("  页面采集率  " + 千分位(ps.extractOk) + "/" + 千分位(pn) + "    " + 百分比(ps.extractOk, pn));
        L.push("  性别已知    " + 千分位(genderKnown) + "/" + 千分位(pn) + "    " + 百分比(genderKnown, pn));
        L.push("  性别        女 " + 千分位(gd.female) + " (" + 百分比(gd.female, pn) + ")"
            + "   男 " + 千分位(gd.male) + " (" + 百分比(gd.male, pn) + ")"
            + "   未知 " + 千分位(gd.unknown) + " (" + 百分比(gd.unknown, pn) + ")");
        L.push("  年龄已知    " + 千分位(ps.ageKnown) + "/" + 千分位(pn) + "    " + 百分比(ps.ageKnown, pn));
        L.push("  年龄分布    " + 年龄档文本(ps.ageBin));
        var femaleUnknown = (gd.female || 0) - (ps.femaleAgeKnown || 0);
        L.push("  女性年龄    " + 年龄档文本(ps.femaleAgeBin) + "   (未知 " + 千分位(femaleUnknown) + ")"
            + "    老女(41-60)拉黑 " + 千分位(ps.oldFemaleAdded || 0));
        var ipArr = [];
        for (var ik in ps.ip) ipArr.push([ik, ps.ip[ik]]);
        ipArr.sort(function (a, b) { return b[1] - a[1]; });
        var ipStr = [], ipRest = 0;
        for (var ii = 0; ii < ipArr.length; ii++) {
            if (ii < 3) ipStr.push(ipArr[ii][0] + " " + ipArr[ii][1]);
            else ipRest += ipArr[ii][1];
        }
        if (ipRest) ipStr.push("其他 " + ipRest);
        L.push("  属地        " + (ipStr.length ? ipStr.join("  ") : "-"));
        L.push(加行("★目标命中", ps.targetHit, pn));
        L.push("  访客评分分档    ≥80: " + 千分位(ps.scoreTier.high)
            + "    40-79: " + 千分位(ps.scoreTier.mid)
            + "    <40: " + 千分位(ps.scoreTier.low));
        L.push("");
    }

    // ── 数据质量(把"静默劣化"变成可见故障) ──
    var q = metrics.质量;
    if (q && q.画像条数 > 0) {
        L.push("── 数据质量 " + "─".repeat(46));
        L.push("");
        L.push("  画像        " + 千分位(q.画像条数) + " 条");
        L.push("  采集成功率   " + 百分比(q.采集成功率, 1));
        L.push("  性别未知率   " + 百分比(q.性别未知率, 1) + (q.性别未知率 > q.阈值 ? "  ⚠ 超阈值" : ""));
        L.push("  年龄未知率   " + 百分比(q.年龄未知率, 1));
        L.push("  身份失败     " + 千分位(q.身份失败) + "    昵称未读到 " + 千分位(q.昵称未读到 || 0) + "    查询超时 " + 千分位(q.超时数));
        L.push("");
    }

    // ── 女性年龄(3岁一档) ──
    var fa = metrics.allFemaleAge;
    if (fa && fa.total > 0) {
        L.push("── 女性年龄 (近 " + 配置.画像归档天数 + " 天画像) " + "─".repeat(20));
        L.push("");
        L.push("  女性 " + 千分位(fa.total) + "    年龄已知 " + 千分位(fa.known) + " (" + 百分比(fa.known, fa.total)
            + ")    未知 " + 千分位(fa.unknown) + " (" + 百分比(fa.unknown, fa.total) + ")");
        L.push("  " + 年龄档文本(fa.bins));
        L.push("");
    }
    L.push(S);
    return L.join("\n") + "\n";
}

// 生成文本报告(内存 metrics -> 文本), 与采集/报告共用的小工具。
// ======== 主页字段解析(采集与报告共用的小工具) ========

// 路径取文件名(读 JSONL 报错时用)。
function 文件名(p) { var m = /\/([^\/]+)$/.exec(p); return m ? m[1] : p; }
function 取文本(node) { try { return node ? (node.text() || "") : ""; } catch (e) { return ""; } }
function 按ID查控件(idStr) {
    // 用 限时执行 包住: findOne(超时) 只在两次整树遍历之间检查, 一次卡住的遍历能拖很久;
    // 主页采集要连查 8 个控件, 不设硬超时会把整段时间叠加成"采集主页-开始 30 秒卡死"(真机复现过)。
    // 抖音号(5no)/快捷入口(v7z)是异步加载的, 首枪常 >3s, 单独给 异步字段硬超时, 免得误判卡死→频繁重启。
    // 2026-11-02 修复(B5): 昵称(tdp) 也必须算异步。它是进主页后**第一个**要读的身份字段,
    // 真机 2026-11-02 15:40 smoke 里第 2 条视频就是 `query_timeout:id:...tdp:3000ms` ——
    // 3000ms 不够, 被当成"重查询硬超时"直接硬重启, 一次白丢 25 秒。
    // B6 早就写明"主页采集首枪正常 3~6 秒", 而 tdp 恰恰是最容易落在 3~6 秒区间的那个。
    // 昵称读不到 = 身份校验必失败 = 整条采集作废, 所以宁可多等也不能误杀。
    // 同样纳入的还有 粉丝数(5yw) / 获赞数(5yp): 主页统计行与昵称是同一批渲染的。
    // 2026-11-02 15:47 第三轮 smoke 里 5yp 就报过 query_timeout:...5yp:3000ms。
    // 主页统计行(关注/粉丝/获赞)与昵称是同一批渲染的, 四个都要给异步预算;
    // 漏掉 关注控件(5ys) 会让同一行的查询用 3000ms, 慢一次就被当"重查询超时"直接硬重启。
    var isAsync = (idStr === 配置.抖音号文本控件 || idStr === 配置.快捷入口控件
        || idStr === 配置.昵称控件 || idStr === 配置.粉丝控件 || idStr === 配置.获赞控件
        || idStr === 配置.关注控件);
    var hard = isAsync ? (配置.异步字段硬超时 || 6000) : (配置.普通查询硬超时 || 3000);
    try {
        return 限时执行(function () {
            return id(idStr).visibleToUser(true).findOne(hard);
        }, hard, "id:" + idStr) || null;
    } catch (e) {
        if (是查询超时(e)) throw e;
        return null;
    }
}

// 标签里的性别: 抖音只写 "男" / "女" / "男·25岁" / "女·25岁", 不会写"男性""女性",
// "已实名""经营信息"同样是独立标签。旧写法用 indexOf 找"男/女"子串, 于是
// "[label] 女神主播" 这类标签也会被判成女。统一走 女性标签()/男性标签(),
// 只认"标签本身就是男/女(可选·年龄)"这一种形态。
function 女性标签(t) {
    return /^女(?:[·・\s]\d{1,3}岁)?$/.test(String(t || "").trim());
}
function 男性标签(t) {
    return /^男(?:[·・\s]\d{1,3}岁)?$/.test(String(t || "").trim());
}

function 从标签解析性别(tagTexts) {
    if (!tagTexts || !tagTexts.length) return "unknown";
    for (var i = 0; i < tagTexts.length; i++) {
        if (男性标签(tagTexts[i])) return "male";
        if (女性标签(tagTexts[i])) return "female";
    }
    return "unknown";
}

function 从标签解析属地(tagTexts) {
    if (!tagTexts || !tagTexts.length) return null;
    for (var i = 0; i < tagTexts.length; i++) {
        var t = tagTexts[i] || "";
        // 属地只在带 "IP" 标记的标签里取, 取标记后的第一个词。
        // 旧写法 /(IP属地[:：]?\s*)?([^\s·•\-|,，]+)/ 里第一组可选, 正则会让第二组吃掉整串,
        // 于是 "[label] 官方合作 IP：福建 女" 这种标签会解析出 "[label]"(2026-10-28 真机日志实证"属地:[label]")。
        // 真机 标签 形态: "IP：福建" / "IP：福建 女·24岁" / "[label] 官方合作 IP：福建 女"。
        var m = t.match(/IP(?:属地)?[:：]\s*([^\s·•\-|,，]+)/);
        if (m && m[1] && m[1].indexOf("岁") === -1 && m[1].indexOf("男") === -1 && m[1].indexOf("女") === -1
            && m[1].indexOf("已实名") === -1 && m[1].indexOf("经营") === -1) return m[1];
    }
    return null;
}

// 三个计数各自一套分档, 边界按真机分位数定(4968 条画像), 而不是整数边界 ——
// 每一档里都有足够样本, 评分模型才不会学到"99% 都在同一档"。
//   粉丝数 p25/p50/p75/p90 = 132 / 317 / 790 / 1727   → 100|300|1k|3k
//   获赞数 p25/p50/p75/p90 = 1748 / 5597 / 1.5w / 3.9w → 1k|5k|1w|5w
//   关注数 p25/p50/p75/p90 = 51 / 131 / 356 / 852      → 50|100|300|1k
function 分档(n, 边界, 档名) {
    // 与 工具/规范数据.js 的 分档 完全一致(交叉断言 XCHK 逐点比); 非数字一律 null, 不做隐式转换。
    if (typeof n !== "number" || !isFinite(n)) return null;
    var v = n;
    for (var i = 0; i < 边界.length; i++) if (v < 边界[i]) return 档名[i];
    return 档名[档名.length - 1];
}
function 粉丝档(n) { return 分档(n, [100, 300, 1000, 3000], ["<100", "100-300", "300-1k", "1k-3k", ">=3k"]); }
function 获赞档(n) { return 分档(n, [1000, 5000, 10000, 50000], ["<1k", "1k-5k", "5k-1w", "1w-5w", ">=5w"]); }
function 关注档(n) { return 分档(n, [50, 100, 300, 1000], ["<50", "50-100", "100-300", "300-1k", ">=1k"]); }

// 关系标记: 这个作者在最新关系快照里是不是粉丝/关注/互关。
// 只能按昵称比 —— 视频流与主页都拿得到昵称, 抖音号在视频流里拿不到(见 AGENT_RULES B3)。
// 数据不可用时返回 null(未知), 不能返回 "none" 冒充"不是粉丝"。
function 关系标记(authorName) {
    var data = 读数据();
    if (!data) return null;
    var latest = 最新关系快照(data.关系快照);
    if (!latest) return null;
    var name = 归一化昵称(authorName);
    if (!name) return null;
    var has = function (list) {
        for (var i = 0; i < (list || []).length; i++) if (归一化昵称(list[i]) === name) return true;
        return false;
    };
    var 是粉丝 = has(latest.day.粉丝), 是关注 = has(latest.day.关注);
    if (是粉丝 && 是关注) return "互关";
    if (是粉丝) return "粉丝";
    if (是关注) return "关注";
    return "无";
}

function 年龄档位(age) { return Math.floor(age / 3) * 3 + "~" + (Math.floor(age / 3) * 3 + 2); }
function 年龄档文本(bins) {
    if (!bins || !Object.keys(bins).length) return "-";
    var parts = [];
    var keys = Object.keys(bins).sort(function (a, b) { return parseInt(a) - parseInt(b); });
    for (var i = 0; i < keys.length; i++) parts.push(keys[i] + ":" + bins[keys[i]]);
    return parts.join("  ");
}

// 访客评分 = 硬门槛(不参与算分) + 加权信号(0-100)。
// 用于①报告"目标画像"分档 ②访客回访点赞候选(阈值 回访点赞阈值)。
//
// 硬门槛(任一不满足 → 0 分, 且 是回访点赞候选 会先以更早的原因拒绝):
//   男性一律不互动(用户 2026-10-29 明确要求, 不是"重罚"而是直接排除)。
//   性别未知也不能算候选: 不知道是男是女就不能冒这个风险。
//
// 加权信号(权重来历 = 152 条历史合格访客的中位数, 见 AGENT_RULES B11):
//   粉丝数: "小号才回关得起" —— 粉丝多的号轮不到看我。p50=241 → 分界压在 300。
//   获赞数: "赞太多的号, 我点了他也看不到" —— 被埋没在小红点里。p50=5749 → 分界压在 5000。
//   两个信号"少"都满足才拿满分, 只有一个少算半分; 这是本版权重里最大的一块, 因为它直接对应目标。
//   年龄/属地: 保留原有语义(试验范围), 但只当加分项, 不再单独决定入选。
function 访客评分(rec) {
    if (!rec) return 0;
    if (rec.性别 === "male") return 0;
    if (rec.性别 !== "female") return 0;          // 性别未知: 可能是男的, 不参与
    var score = 30;                                // 门槛已过, 保底分(分布下半区)
    if (rec.属地 && rec.属地.indexOf(配置.实验属地关键词) !== -1) score += 15;
    if (rec.年龄 !== null && rec.年龄 !== undefined
        && rec.年龄 >= 配置.实验最小年龄 && rec.年龄 <= 配置.实验最大年龄) score += 20;
    // 核心: 粉丝少 / 获赞少。两个都满足 +35, 只有一个 +18(半分)。
    var 粉丝少 = rec.粉丝数 !== null && rec.粉丝数 !== undefined && rec.粉丝数 <= 配置.目标粉丝上限;
    var 获赞少 = rec.获赞数 !== null && rec.获赞数 !== undefined && rec.获赞数 <= 配置.目标获赞上限;
    if (粉丝少 && 获赞少) score += 35;
    else if (粉丝少 || 获赞少) score += 18;
    if (score < 0) score = 0;
    return Math.min(100, score);
}

function 评分档位(score) {
    if (score >= 80) return "high";
    if (score >= 40) return "mid";
    return "low";
}

// 特征统计(替代原"评分模型+目标锁定", 见 AGENT_RULES B9.3):
// 只记"已知性别"的样本: {男, 女}。性别未知的条目没有任何判定价值, 不再计 未知/总。
// 这里只累积; 是否加入 特征黑名单 由 特征黑名单判定() 依阈值决定。
function 记录特征统计(rec) {
    if (!配置.特征统计 || !rec) return;
    var txt = String(rec.视频文案 || "").trim();
    if (!txt) return;
    if (rec.性别 !== "male" && rec.性别 !== "female") return;
    // 抽词: 按空白/标点切分, 取长度>=2 的词(粗粒度; 后续可细化)。
    // "展开" 是视频文案被 App 折叠时的按钮文本, 真机抓到的 32 条全是它, 属于噪音, 直接丢弃。
    var NOISE_WORDS = { "展开": true, "收起": true, "全文": true };
    var words = txt.split(/[\s,，。.;；:：!！?？·•\-|/\\()（）\[\]【】"'“”#@]+/).filter(function (w) {
        return w && w.length >= 2 && !NOISE_WORDS[w];
    });
    if (!words.length) return;
    var data = 读数据();
    if (!data) return;
    if (!data.特征统计) data.特征统计 = {};
    var 男 = rec.性别 === "male";
    var seen = Object.create(null);
    for (var i = 0; i < words.length; i++) {
        var w = words[i].toLowerCase();
        if (seen[w]) continue;
        seen[w] = true;
        var e = data.特征统计[w] || (data.特征统计[w] = { 男: 0, 女: 0 });
        if (男) e.男++; else e.女++;
    }
    运行状态.特征统计待落盘 = (运行状态.特征统计待落盘 || 0) + 1;
    运行状态.blockDirty = true;
}

// 从 特征统计 里挑出"男性占比高"的特征词, 写入 特征黑名单(视频流命中即跳过)。
function 特征黑名单判定() {
    var data = 读数据();
    if (!data) return 0;
    var fs = data.特征统计 || {};
    var 下限 = 配置.特征样本下限, 占比 = 配置.特征男性占比阈值;
    var names = data.特征黑名单 || [];
    var set = Object.create(null);
    for (var i = 0; i < names.length; i++) set[String(names[i]).toLowerCase()] = true;
    var added = 0;
    for (var w in fs) {
        var e = fs[w];
        var known = (e.男 || 0) + (e.女 || 0);
        if (known >= 下限 && known > 0 && (e.男 / known) >= 占比 && !set[w]) {
            names.push(w); set[w] = true; added++;
            日志("特征黑名单+: " + w + " (男" + e.男 + "/女" + e.女 + " 占比" + (e.男 / known * 100).toFixed(0) + "%)");
        }
    }
    if (added) { data.特征黑名单 = names; 写数据(data); }
    // 无新增也必须落盘: 本轮新累积的 特征统计 只挂在内存缓存上, 不写就一直进不了 block_data.json。
    else if (运行状态.特征统计待落盘 > 0) { 写数据(data); }
    运行状态.特征统计待落盘 = 0;
    if (运行状态.report) 运行状态.report.featureAdded += added;
    return added;
}

// 主页作品赞数: 作者主页的作品网格里, 每张卡片的 3f2 是"点赞数139.6万"(desc, 文本是 139.6万)。
// 广告号特征: 第一条作品点赞数极高(露露圆 139.6万/49.6万/34.0万, 粉丝 217.2万, 带橱窗)。
// 只读第一屏前三张, 取最大值当 首屏赞数 —— 一次主页采集顺带做, 不多点几次。
function 解析赞数文本(t) {
    var m = String(t || "").match(/([\d.]+)\s*(万|w|W|亿)?/);
    if (!m) return null;
    var n = parseFloat(m[1]);
    if (isNaN(n)) return null;
    if (m[2] === "万" || m[2] === "w" || m[2] === "W") n *= 10000;
    else if (m[2] === "亿") n *= 100000000;
    return Math.round(n);
}

function 读首屏作品赞(limit) {
    limit = limit || 3;
    var out = null;
    try {
        // 卡片本身(qcq)只是一层空壳, 赞数在它里面的 3f2 上。
        // 先在卡片内按 ID 找 3f2 是空(单测证伪); 改为直接全局查 3f2, 再用 parent() 去重。
        var nodes = 限时执行(function () {
            return id(配置.作品赞数控件).visibleToUser(true).find() || [];
        }, 配置.普通查询硬超时 || 3000, "profile_works");
        var n = 0;
        var seen = {};
        for (var i = 0; i < (nodes || []).length; i++) {
            if (n >= limit) { try { nodes[i].recycle(); } catch (eBreak) { } continue; }
            var q = nodes[i];
            var raw = "";
            if (q) {
                try { raw = q.desc() || ""; } catch (eD) { raw = ""; }
                if (raw.indexOf("点赞数") === -1) {
                    try { raw = q.text() || raw; } catch (eT) { }
                }
            }
            // 同一个作品可能因 PVP/封面层出现多个 3f2: 按祖先卡片去重, 只算一次。
            // 去重键用 3f2 节点自身的位置: 原来用 parent().bounds(), 多张卡片共用一个父容器时
            // 会被判成"同一个作品"而丢掉后面的卡片, 首屏赞偏小 -> 广告号漏判。
            var ownerKey = "n" + i;
            try {
                var nb = q.bounds();
                if (nb) ownerKey = nb.left + "," + nb.top + "," + nb.right + "," + nb.bottom;
            } catch (eB) { }
            if (seen[ownerKey]) { try { q.recycle(); } catch (eQ) { } continue; }
            seen[ownerKey] = true;
            var v = null;
            var m = String(raw).match(/^点赞数\s*([\d.]+\s*(?:万|w|W|亿)?)/)
                || String(raw).match(/^([\d.]+\s*(?:万|w|W|亿)?)$/);
            if (m) v = 解析赞数文本(m[1]);
            if (v !== null) {
                out = (out === null ? v : Math.max(out, v));
                n++;
            }
            try { q.recycle(); } catch (e2) { }
        }
    } catch (e3) { if (是查询超时(e3)) throw e3; }
    return out;
}

// 广告号判定: 返回 null = 不像广告号; 否则返回命中的信号名列表。
//   证据来自 用户主页-带货-露露圆.txt(217.2万粉丝 / 1442 作品 / 首屏 139.6万+49.6万+34.0万 / 橱窗 105 件 / [label] 已实名)。
//   规则只用"主页第一屏就能读到的"东西, 不做额外点击:
//     ① 首屏任一作品赞 >= 10万 且 粉丝 >= 50万  → 典型"一条爆款撑号"的带货号
//     ② 有商品橱窗 且 粉丝 >= 10万              → 卖货的, 不是来交朋友的
//   ①② 命中任一条即判广告号(两条各自都有硬阈值, 单条爆款的普通人不会误伤)。
function 广告号信号(p) {
    if (!p) return null;
    var hits = [];
    var 橱窗 = false;
    for (var i = 0; i < (p.页签 || []).length; i++) {
        if (String(p.页签[i]).indexOf("橱窗") !== -1) { 橱窗 = true; break; }
    }
    if (p.首屏赞 !== null && p.首屏赞 !== undefined
        && p.首屏赞 >= 配置.广告号首屏赞阈值
        && p.粉丝数 !== null && p.粉丝数 !== undefined
        && p.粉丝数 >= 配置.广告号粉丝阈值) hits.push("爆款");
    if (橱窗 && p.粉丝数 !== null && p.粉丝数 !== undefined && p.粉丝数 >= 配置.广告号橱窗粉丝阈值) hits.push("橱窗");
    return hits.length ? hits : null;
}

// 2026-11-07: 抖音 41.0.0 把主页统计行的**数值节点 id 去掉了**(获赞/关注/粉丝 的数值是纯 TextView, 无 resource-id),
// 原来按 id(5yp/5ys/5yw) 查会一直查到"异步字段硬超时"(6s) → 被判成重查询硬超时 → 直接硬重启(真机实测)。
// 新版布局: 一行三组 [数值][标签](标签在数值右边)。所以按标签文本找它**同一行、左侧最近**的数值节点。
// 老版本(id 还在)时按标签也能命中; 命中不了再退回旧 id 查询 —— 两条路都留着, 改版不用再动这里。
function 读统计值按标签(标签, 候选) {
    try {
        var hard = 配置.普通查询硬超时 || 3000;
        var lab = 限时执行(function () { return text(标签).visibleToUser(true).findOne(1500); }, hard, "stat_" + 标签);
        if (!lab) return null;
        var lb = lab.bounds();
        // 数字节点只在"标签所在那一行"里找: lab.parent().parent() 就是 ujd 这一行(2026-11-07 真机: 三个统计格共用一行)。
        // 扫整树要 3s+(整树数字节点几百个), 扫一行只要几十毫秒; 拿不到祖先就退回整树。
        var 范围 = null;
        try { var p1 = lab.parent(); 范围 = (p1 && p1.parent()) ? p1.parent() : null; } catch (eP) { 范围 = null; }
        var list = 候选 || 限时执行(function () {
            var sel = textMatches("^[0-9.]+[万亿w]?$");
            return (范围 ? 范围.find(sel) : sel.visibleToUser(true).find()) || [];
        }, hard, "statv_" + 标签);
        var 最好节点 = null, 最好右 = -1;
        for (var i = 0; i < list.length; i++) {
            var n = list[i], b = n.bounds();
            if (Math.abs(b.centerY() - lb.centerY()) > 40) continue;   // 必须同一行
            if (b.right > lb.left + 5) continue;                       // 必须在标签左边
            if (b.right > 最好右) { 最好右 = b.right; 最好节点 = n; }
        }
        return 最好节点 ? ((最好节点.text() || "") || null) : null;
    } catch (e) { return null; }
}
function 读统计值(标签, id兜底, 候选) {
    var t = 读统计值按标签(标签, 候选);
    if (t) return t;
    var n = null;
    try { n = 按ID查控件(id兜底); } catch (e) { if (!是查询超时(e)) throw e; return null; }
    return n ? ((n.text() || "") || null) : null;
}

function 读主页ID(timings) {
    timings = timings || [];
    var t0 = Date.now();
    // 2026-11-02 P1 实测结论(探针_合并查询.js, 真机实测):
    //   这里**不要**改成 idMatches 合并查询。探针数据: 逐个 findOne 5 个字段合计 113ms
    //   (单次 18~31ms), 而 idMatches 一次 find() 用了 180ms 且拿到 0 个节点。
    // 也就是说"6 次串行整树查询"根本不是瓶颈 —— 之前把它算成 6×3000ms 是把**硬超时预算**
    // 当成了实际耗时。采集 4436ms 的大头在别处(profile_tags/profile_tabs/profile_works 三次 find)。
    // 见 AGENT_RULES B12。
    // 2026-11-02(R20 诊断): 每一步都记**累计**耗时 —— 原来只记了 douyinId 一步,
    // 于是"采集 4~5 秒花在哪"这个问题在日志里根本答不了(见 B4)。
    // 每步都打心跳: 主页查询串行 5 次、异步字段各 6s 预算, 合计逼近看门狗 30s;
    // 中间不留心跳时一次慢遍历就会被看门狗判成"无进展"强杀。
    function 记时(段) { timings.push(段 + ":" + (Date.now() - t0)); 看门狗心跳("主页ID字段 " + 段); }
    // 抖音号是异步加载(6s 预算), 真机 2026-11-03(zh.55) 实测会超时 → 原来上抛成"重查询硬超时" → 立即硬重启。
    // 但 B7 已写明: 抖音号是"唯一稳定主键,**缺失时回退昵称**", 身份校验走的是昵称。
    // 因此它的超时属于可降级: 记 null + 计数, 继续用 nm: 键落盘, 不重启。
    var douyinId = null;
    try {
        var douyinIdNode = 按ID查控件(配置.抖音号文本控件);
        douyinId = douyinIdNode ? (douyinIdNode.text() || "").replace(/^抖音号[：:]\s*/, "") : null;
    } catch (eId) {
        if (!是查询超时(eId)) throw eId;
        if (运行状态.report) 运行状态.report.抖音号超时++;
        警告("抖音号查询超时, 回退按昵称标识(不影响身份校验): " + 查询超时标签(eId));
    }
    记时("id");
    var nickNode = 按ID查控件(配置.昵称控件);
    记时("nick");
    var nick = nickNode ? (nickNode.text() || "").replace(/^@/, "") : null;
    var likesText = 读统计值("获赞", 配置.获赞控件);
    // 2026-11-11: 获赞漏采 33%(1072/3232), 且与粉丝档/性别/来源都不相关 —— 是首格还没渲染就读了。
    //   只对"没读到"补两次短重试(150ms); 读到的照旧不加延迟。
    for (var 重试获赞 = 0; likesText === null && 重试获赞 < 2; 重试获赞++) {
        智能等待(150);
        likesText = 读统计值("获赞", 配置.获赞控件);
    }
    记时("likes");
    var followingText = 读统计值("关注", 配置.关注控件);
    记时("following");
    var followersText = 读统计值("粉丝", 配置.粉丝控件);
    记时("followers");
    // 2026-10-29 修复(zh.38): 本版抖音 g46 是"每个标签块一个同级节点", 不是一整行容器。
    //   旧写法(按ID查控件 只取第一个 g46, 再在它内部找 g46 子节点)恒为空 → 每条只剩 1 个标签:
    //   10-27 23:33 之后 546 条画像性别/年龄全 unknown, 男性库停在 192, 合格访客归零。
    //   恢复 zh.32 的做法: 取全部可见 g46 节点; 按文本去重, 防止容器与标签块重复计入。
    // 标签(g46)是 性别/年龄/属地/末位标签 的来源。真机 2026-11-03(zh.55) 实测会超时 → 原来上抛 → 重查询硬重启。
    // 但**没有标签仍然能继续**: 身份校验用昵称, 抖音号/粉丝/获赞/昵称都在, 记录只是 性别/年龄/属地 = unknown。
    // 对"攒可归因样本"(是否回粉)来说, 一条 unknown 但有昵称的记录 > 一次重启 + 跳过; 频率由 数据质量门 盯住。
    var tags = [];
    try {
        var tagList = 限时执行(function () {
            return id(配置.标签行控件).visibleToUser(true).find() || [];
        }, 配置.普通查询硬超时 || 3000, "profile_tags");
        if (tagList) tagList.forEach(function (c) {
            var t = 取文本(c);
            if (t && tags.indexOf(t) === -1) tags.push(t);
        });
    } catch (eTags) {
        if (!是查询超时(eTags)) throw eTags;
        if (运行状态.report) 运行状态.report.标签超时++;
        警告("主页标签(g46)查询超时, 本条 性别/年龄/属地 记 unknown(不计失败): " + 查询超时标签(eTags));
    }
    记时("tags");
    // 简介不再读取(t9d): v8 起不落盘 简介, 这里省掉一次整树查询。
    // 作品页签: text1 一屏有多个页签("作品 197" / "日常" / "橱窗"), 只用来读 作品数。
    // 页签是主页固定存在的, 读不到不影响其他字段, 单独兜住查询异常。
    var 页签 = [];
    try {
        var tabList = 限时执行(function () {
            return id(配置.作品页签控件).visibleToUser(true).find() || [];
        }, 配置.普通查询硬超时 || 3000, "profile_tabs");
        if (tabList) tabList.forEach(function (c) {
            var t = 取文本(c);
            if (t && 页签.indexOf(t) === -1) 页签.push(t);
        });
    } catch (eTab) {
        // 2026-11-03 真机(zh.53): profile_tabs 重查询超时 → 立即硬重启。
        // 但注释自己就写着"读不到不影响其他字段": 页签只服务 作品数/橱窗(广告号), 属于**可选**。
        // 与 首屏赞/距离 同一原则: 可选字段超时降级为 null, 只有 标签(性别/年龄/属地) 才是必需。
        if (!是查询超时(eTab)) throw eTab;
        if (运行状态.report) 运行状态.report.页签超时++;
        警告("作品页签查询超时(" + 查询超时标签(eTab) + "), 作品数记 null(不计失败)");
    }
    记时("tabs");
    // 首屏赞数: 广告号判定用(见 解析赞数文本)。读不到不影响其他字段, 单独兜住。
    var 首屏赞 = null;
    // 2026-11-03 真机: profile_works(首屏赞) 是**可选**字段, 但它的 query_timeout 原来被上抛
    // → 被 是重查询超时 判成"重查询"→ 立即硬重启(实测 100 条里 2 次)。
    // 首屏赞只服务广告号判定, 读不到就记 null, 绝不能把一次可选字段超时放大成一次重启(B11.6)。
    try { 首屏赞 = 读首屏作品赞(3); } catch (eW) {
        if (运行状态.report) 运行状态.report.首屏赞超时++;
        警告("首屏赞读取超时/失败, 本条记 null: " + 查询超时标签(eW));
    }
    记时("works");
    // 广告号信号汇总(只收集, 判定在 采集主页 里, 命中就落 已互动 并放弃这条)
    var 广告号 = 广告号信号({
        昵称: nick,
        粉丝数: 解析数量(followersText),
        首屏赞: 首屏赞,
        作品数: 解析作品数(页签),
        标签: tags,
        页签: 页签
    });
    var truncated = false;
    if (!nick && !douyinId && !tags.length && followersText === null) truncated = true;
    return {
        ok: !truncated, truncated: truncated,
        nick: nick, douyinId: douyinId,
        likesText: likesText, followingText: followingText, followersText: followersText,
        首屏赞: 首屏赞, 广告号: 广告号, 标签: tags, 页签: 页签
    };
}

// 构造屏蔽判断: 三分类硬屏蔽, 无放宽
// fixed(广告/营销): 昵称包含匹配, 视频流即可触发
// gender_age(男/老女): 抖音号ID精准匹配, 进主页后记录
// 已互动: 昵称全名匹配, 视频流即可触发
// 注意: 不再支持高分放宽, 所有类别一律硬屏蔽
function 建匹配器(blockSet) {
    blockSet = blockSet || {};
    var fixed = (blockSet.固定词 || []).map(function (s) { return String(s || "").toLowerCase(); });
    var followed = (blockSet.粉丝名单 || []).map(function (s) { return String(s || "").toLowerCase(); });
    var maleNames = (blockSet.男性名单 || []).map(function (s) { return String(s || "").toLowerCase(); });
    var oldFemale = (blockSet.老女名单 || []).map(function (s) { return String(s || "").toLowerCase(); });
    var success = blockSet.已互动 || [];
    var featureNames = (blockSet.特征黑名单 || []).map(function (s) { return String(s || "").toLowerCase(); });
    // 只用昵称匹配(视频流拿不到抖音号; ID 匹配等价于昵称, 已删 —— 见 AGENT_RULES B3/B9)。
    return {
        evaluate: function (authorName, caption) {
            var name = String(authorName || "").toLowerCase();
            if (!name) return { blocked: false, released: false, raw: "" };
            for (var i = 0; i < fixed.length; i++) { if (fixed[i] && name.indexOf(fixed[i]) !== -1) return { blocked: true, released: false, raw: blockSet.固定词[i], cat: "fixed" }; }
            // 特征词: 昵称或文案命中即跳过(特征统计得出, 见 AGENT_RULES B9.3)
            var cap = String(caption || "").toLowerCase();
            for (var fi = 0; fi < featureNames.length; fi++) {
                if (featureNames[fi] && (name.indexOf(featureNames[fi]) !== -1 || (cap && cap.indexOf(featureNames[fi]) !== -1))) return { blocked: true, released: false, raw: blockSet.特征黑名单[fi], cat: "feature" };
            }
            for (var j = 0; j < followed.length; j++) { if (name === followed[j]) return { blocked: true, released: false, raw: blockSet.粉丝名单[j], cat: "followed" }; }
            for (var k = 0; k < maleNames.length; k++) { if (name === maleNames[k]) return { blocked: true, released: false, raw: blockSet.男性名单[k], cat: "maleNames" }; }
            for (var k2 = 0; k2 < oldFemale.length; k2++) { if (name === oldFemale[k2]) return { blocked: true, released: false, raw: blockSet.老女名单[k2], cat: "oldFemaleNames" }; }
            for (var d in success) {
                var names = success[d] || [];
                for (var n = 0; n < names.length; n++) {
                    if (name === String(names[n] || "").toLowerCase()) {
                        return { blocked: true, released: false, raw: names[n], cat: "success" };
                    }
                }
            }
            return { blocked: false, released: false, raw: "" };
        }
    };
}

// 由内存指标生成报告(正常收尾 / 退出键 / 看门狗强退 三条路径共用)。
// 被强杀(进程消失)的轮次没有内存报告, 只剩 日志.txt 供人工排查 —— 这是本条改动的已知取舍。
function 生成报告() {
    var r = 运行状态.report;
    if (!r) return;
    r.homeVisits = 运行状态.homeVisits;
    r.softSwitches = 运行状态.softSwitches;
    r.hardRestarts = 运行状态.hardRestarts;
    r.visitLimit = Number(配置.最大主页访问数) > 0 ? Number(配置.最大主页访问数) : 0;
    r.exitReason = 运行状态.exitReason || "";
    r.activeMs = 运行状态.perfRun.activeMs;
    r.activeVideos = 运行状态.perfRun.activeVideos;
    r.perf = {
        readyMs: 运行状态.perfRun.readyMs || 0, capMs: 运行状态.perfRun.capMs || 0,
        backMs: 运行状态.perfRun.backMs || 0, distMs: 运行状态.perfRun.distMs || 0,
        findMs: 运行状态.perfRun.findMs || 0, authorMs: 运行状态.perfRun.authorMs || 0,
        clickMs: 运行状态.perfRun.clickMs || 0, slideMs: 运行状态.perfRun.slideMs || 0,
        entries: 运行状态.perfRun.entries || 0
    };
    var vs = 运行状态.visitorStats || {};
    r.visitor = {
        total: vs.total || 0, captured: vs.captured || 0, captureFailed: vs.captureFailed || 0,
        maleAdded: vs.maleAdded || 0, maleDuplicate: vs.maleDuplicate || 0,
        eligible: vs.eligible || 0, 对照组: vs.对照组 || 0, 选中: vs.选中 || 0, likeOk: vs.likeOk || 0
    };
    r.质量 = 数据质量快照();
    try {
        var metrics = 统计指标(r, 运行状态.startMs || 0, Date.now(), 读数据());
        files.write(配置.报告路径, 生成文本报告(metrics));
    } catch (e) { console.log("生成报告失败: " + e.message); }
    // T4: 质量门(异常时明确告警, 防"跑完一整轮才发现全废")
    try { 数据质量检查(); } catch (eQ) { console.log("质量检查失败: " + eQ.message); }
    // T2: 每轮一行机器可读指标(趋势/自动化用)
    try { 写指标(); } catch (eM) { console.log("写指标失败: " + eM.message); }
}

function 求和对象(o) { var s = 0; for (var k in (o || {})) s += o[k] || 0; return s; }

// 数据质量快照 + 门(T4): 把"静默劣化"变成可见故障
function 数据质量快照() {
    var ps = 运行状态.profileStats || {}, r = 运行状态.report || {};
    var n = ps.n || 0;
    var gd = ps.性别 || {};
    return {
        画像条数: n,
        采集成功率: n ? Number(((ps.extractOk || 0) / n).toFixed(4)) : 0,
        性别未知率: n ? Number(((gd.unknown || 0) / n).toFixed(4)) : 0,
        年龄未知率: n ? Number(((n - (ps.ageKnown || 0)) / n).toFixed(4)) : 0,
        身份失败: r.身份失败 || 0,
        昵称未读到: r.昵称未读到 || 0, 抖音号超时: r.抖音号超时 || 0, 标签超时: r.标签超时 || 0,
        超时数: r.超时数 || 0,
        阈值: Number(配置.数据质量未知阈值) || 0.6
    };
}
function 数据质量检查() {
    var q = 数据质量快照();
    if (q.画像条数 < 5) return;   // 样本太少不判, 避免噪声告警
    if (q.性别未知率 > q.阈值) {
        var msg = "数据质量异常: 性别未知占比 " + Math.round(q.性别未知率 * 100) + "% 超过阈值 "
            + Math.round(q.阈值 * 100) + "% (画像 " + q.画像条数 + " 条); 检查 g46 标签结构与身份校验";
        记日志错误(msg);
        try { if (运行状态.floatWin) 运行状态.floatWin.statusText.setText("数据质量异常, 见日志"); } catch (e) { }
    }
}
function 写指标() {
    var r = 运行状态.report, ps = 运行状态.profileStats || {}, pr = 运行状态.perfRun || {};
    var row = {
        结构版本: 配置.画像结构版本, 构建标记: 构建标记, 运行批次: 运行状态.runId,
        开始时间: 运行状态.startMs || 0, 结束时间: Date.now(),
        视频: r.total, 成功: r.success, 跳过: 求和对象(r.skip), 失败: 求和对象(r.fail),
        跳过明细: r.skip, 失败明细: r.fail,
        采集次数: pr.entries || 0,
        采集均耗ms: pr.entries ? Math.round((pr.capMs || 0) / pr.entries) : 0,
        采集最大ms: pr.capMax || 0,
        画像条数: ps.n || 0, 性别未知率: 数据质量快照().性别未知率, 年龄未知率: 数据质量快照().年龄未知率,
        身份失败: r.身份失败 || 0, 超时数: r.超时数 || 0,
        有距离: r.有距离 || 0, 无距离: r.无距离 || 0, 距离过大: r.距离过大 || 0, 首屏赞超时: r.首屏赞超时 || 0, 距离超时: r.距离超时 || 0, 页签超时: r.页签超时 || 0, 昵称未读到: r.昵称未读到 || 0,
        故障启动: r.启动失败 || 0, 故障停止: r.停止失败 || 0,
        硬重启: 运行状态.hardRestarts || 0, 软切换: 运行状态.softSwitches || 0,
        访客: r.visitor || null, 退出原因: 运行状态.exitReason || ""
    };
    files.append(配置.指标路径, JSON.stringify(row) + "\n");
}

// ======== 主循环 ========
// 分批处理视频, 批间休息并按页面策略切换附近/推荐; 连续失败会重启 App。

function 主流程() {
    if (!运行状态.runId) 运行状态.runId = 格式化时间(new Date()).slice(0, 16);
    if (!运行状态.report) 运行状态.report = 新建统计();
    if (!运行状态.startMs) 运行状态.startMs = Date.now();
    运行状态.useNearby = 选择目标页(true);
    日志("=== SCRIPT_START: " + Date.now());
    日志("=== 开始运行 ===");
    建悬浮窗();
    if (配置.采集主页) 读画像索引();   // 先完成数据校验/索引, 数据损坏时不启动应用
    运行状态.blockCache = 读词库();
    var blockMatcher = 建匹配器(运行状态.blockCache);
    if (运行状态.appOpen && 预热启动()) 日志("复用已打开的抖音");
    else 重启应用();
    var failMon = new 失败计数(配置.最大连续失败);
    var total = 0, batch = 0;
    var curBatchSize = 配置.批次大小;
    // 冷启动收尾: 原来在 3 处各写 6 行, 差异只有悬浮窗文案; 这里合成一个。
    // 关的是 主流程 的局部 batch / curBatchSize, 所以必须定义在 主流程 内部。
    function 重启并重置批次(备注) {
        结束批次();
        重启应用(true);
        batch = 0;
        failMon.reset();
        运行状态.连续非用户 = 0;
        日志("重启后新批次目标: " + curBatchSize + " 个视频");
        更新悬浮窗(total, batch, curBatchSize, 备注);
    }
    日志("首批目标: " + curBatchSize + " 个视频");
    // 2026-11-02 修复(S7): 批次大小 >= 最大视频数 时, batch >= curBatchSize 永远不成立,
    // 于是批末分支(休息/切页/batchIndex++/failMon.reset)整轮一次都不执行 ——
    // batchIndex 恒为 0 → 需定期硬重启(要求 batchIndex>0)永不触发 → "每 5 批硬重启"与"批间切页"全部静默失效。
    // 这不是致命错误(单批跑完也算正常收尾), 但会让日志看起来"机制很稳", 实则没启动过。
    if (curBatchSize >= 配置.最大视频数) {
        警告("配置提示: 批次大小(" + curBatchSize + ") >= 最大视频数(" + 配置.最大视频数
            + "), 本轮为单批模式: 批间休息/切页/定期硬重启都不会执行");
    }
    更新悬浮窗(total, batch, curBatchSize, "启动中...");
    日志("当前屏蔽词总数: " + (运行状态.blockCache.固定词.length + 运行状态.blockCache.粉丝名单.length + 运行状态.blockCache.男性名单.length
        + 运行状态.blockCache.老女名单.length + 运行状态.blockCache.特征黑名单.length + 已互动词数(运行状态.blockCache.已互动)));
    启动看门狗();
    看门狗心跳("主循环就绪");
    设置悬浮窗阶段("视频处理");
    while (可继续视频循环(total)) {
        try {
            while (运行状态.paused && !运行状态.quit) sleep(配置.暂停轮询间隔);
            看门狗心跳("主循环");
            if (batch >= curBatchSize) {
                日志("本批已完成 " + batch + " 个视频，退出休息");
                结束批次();
                运行状态.report.batches++;
                日志("休息 " + Math.round(配置.休息延迟 / 1000) + " 秒");
                智能等待(配置.休息延迟);
                运行状态.report.breaks++;
                if (运行状态.quit) break;
                运行状态.batchIndex++;
                var pageInterval = parseInt(配置.页面切换间隔, 10);
                if (!(pageInterval > 0)) pageInterval = 1;
                // 2026-11-02 修复(S1): 原来无条件 batchIndex % pageInterval === 0 就重抽页面。
                // pageInterval 默认是 1, 而 x % 1 恒为 0 —— 于是每一批都重新抽一次,
                // "每 N 批才切换页面"这个配置项形同虚设, 页面连续性完全丢失(附近/推荐高频抖动)。
                // 现在只在真正到达切换周期时才重抽; 间隔=1 时保持当前页, 由批末软切换负责验证。
                if (pageInterval > 1 && 运行状态.batchIndex % pageInterval === 0) {
                    运行状态.useNearby = 选择目标页(false);
                    日志("下次进入: " + 页面名称(运行状态.useNearby) + " (策略 " + 配置.页面策略 + ")");
                } else if (pageInterval > 1) {
                    日志("保持页面: " + 页面名称(运行状态.useNearby) + " (距切换还有 "
                        + (pageInterval - 运行状态.batchIndex % pageInterval) + " 批)");
                } else {
                    日志("保持页面: " + 页面名称(运行状态.useNearby) + " (页面切换间隔=1, 不重抽)");
                }
                var switchMode = 执行批次切页(运行状态.useNearby, 需定期硬重启());
                batch = 0;
                日志("新批次目标: " + curBatchSize + " 个视频");
                failMon.reset();
                更新悬浮窗(total, batch, curBatchSize,
                    switchMode === "soft" ? "软切换完成" : (switchMode === "failed" ? "切页失败" : "硬重启完成"));
                if (运行状态.blockDirty) {
                    运行状态.blockCache = 读词库();
                    blockMatcher = 建匹配器(运行状态.blockCache);
                    运行状态.blockDirty = false;
                    日志("屏蔽词已刷新，当前总数: " + (运行状态.blockCache.固定词.length + 运行状态.blockCache.粉丝名单.length + 运行状态.blockCache.男性名单.length
        + 运行状态.blockCache.老女名单.length + 运行状态.blockCache.特征黑名单.length + 已互动词数(运行状态.blockCache.已互动)));
                }
            }
            total++;
            batch++;
            运行状态.report.total++;
            当前页统计().total++;
            if (batch === 1) 运行状态.report.batchCounts[运行状态.useNearby ? "nearby" : "recommend"]++;
            日志("--- 第 " + total + " 个视频 (本批第 " + batch + " 个 | " + (运行状态.useNearby ? "附近页" : "推荐页") + ") ---");
            更新悬浮窗(total, batch, curBatchSize);
            var videoStart = Date.now();
            var res = null;
            try {
                res = 处理视频(blockMatcher);
            } finally {
                var videoMs = Date.now() - videoStart;
                运行状态.perfRun.activeMs += videoMs;
                运行状态.perfRun.activeVideos++;
                日志("活动耗时: " + videoMs + "ms");
                看门狗心跳("视频处理完成");
            }
            按需刷新批次();
            刷新日志();
            // 身份校验通过就是成功的访问, 不管后面的收尾是否抛异常, 连续失败必须清零。
            if (运行状态.homeOkThisVideo) failMon.reset();
            if (res === 'nonvideo') {
                // 单条直播/非视频: 上滑跳过即可, 不计连续失败。
                上滑();
                智能等待(配置.返回延迟);
                // 连续 2 条"非用户视频"才做一次有界软验证; 单条直播/非标准视频只当跳过。
                运行状态.连续非用户 = (运行状态.连续非用户 || 0) + 1;
                if (运行状态.连续非用户 >= 2 && !运行状态.quit) {
                    警告("连续非用户视频 " + 运行状态.连续非用户 + " 条, 软验证信息流");
                    var feedCheck = 软切换页面(运行状态.useNearby);
                    运行状态.连续非用户 = 0;
                    if (feedCheck.ok) { 运行状态.softSwitches++; 日志("非用户视频后信息流已验证"); }
                    else if (配置.异常立即重启) {
                        // 软验证失败与批末软切换同口径: 直接冷启动。
                        // 这里**不**记 failMon: 空屏/直播不是"页面坏了"的证据, 混进同一个计数器
                        // 会让一条异常 + 两条空屏就凑满 3/3(2026-11-01 现网的放大效应)。
                        警告("非用户视频后信息流恢复失败且异常立即重启=开: " + feedCheck.reason);
                        重启并重置批次("重启完成");
                    } else {
                        警告("非用户视频后信息流恢复失败(异常立即重启=关, 继续): " + feedCheck.reason);
                    }
                }
            } else {
                运行状态.连续非用户 = 0;
            }
            if (res === 'fail') {
                var recovered = false;
                if (运行状态.backOnFeed === false && !运行状态.quit) {
                    警告("信息流未确认, 尝试有界软恢复");
                    var recovery = 软切换页面(运行状态.useNearby);
                    if (recovery.ok) {
                        运行状态.softSwitches++;
                        recovered = true;
                        failMon.reset();
                        日志("信息流恢复: 成功 (" + recovery.reason + ")");
                    } else {
                        警告("信息流恢复: 失败 (" + recovery.reason + ")");
                    }
                }
                var 失败原因 = "process_fail";
                if (运行状态.backOnFeed === false) {
                    失败原因 = "recover_failed:" + (recovery && recovery.reason ? recovery.reason : "?");
                }
                if (!recovered && failMon.recordFailure(失败原因)) {
                    警告("连续失败达上限，准备重启");
                    重启并重置批次("重启完成");
                }
            } else if (res !== 'nonvideo') failMon.reset();
            // nonvideo 分支内部已滑过(且若触发重启也不该再滑), 故排除。
            var tUp = Date.now();
            if (res !== 'nonvideo' && 可继续视频循环(total) && 运行状态.backOnFeed !== false) 上滑();
            (运行状态.perf = 运行状态.perf || {}).slideMs = Date.now() - tUp;
            // #0 埋点: 每个视频一行分段耗时 —— 报告"阶段"原来只有"采集"一段有数, 采集之外的 65% 是黑箱。
            // 这行是给人看的目视日志; 报告统计走 内存累加(见 主循环 里的 运行状态.perfRun 累加), 不再解析它。
            var pfv = 运行状态.perf || {};   // 兜底: 真实路径由 处理视频 建; 单测桩里可能没有
            日志("分段耗时: 找容器:" + (pfv.findMs || 0) + "ms 作者:" + (pfv.authorMs || 0) + "ms 距离:" + Math.max(0, pfv.distMs || 0) + "ms 就绪:" + (pfv.readyMs || 0) + "ms 返回:" + (pfv.backMs || 0) + "ms 点击:" + (pfv.clickMs || 0) + "ms 上滑:" + (pfv.slideMs || 0) + "ms");
            运行状态.perfRun.findMs += (pfv.findMs || 0);
            运行状态.perfRun.authorMs += (pfv.authorMs || 0);
            运行状态.perfRun.distMs += Math.max(0, pfv.distMs || 0);
            运行状态.perfRun.readyMs += (pfv.readyMs || 0);
            运行状态.perfRun.backMs += (pfv.backMs || 0);
            运行状态.perfRun.clickMs += (pfv.clickMs || 0);
            运行状态.perfRun.slideMs += (pfv.slideMs || 0);
        } catch (e) {
            if (运行状态.quit) break;
            var queryTimeout = 是重查询超时(e);
            if (运行状态.report && 是查询超时(e)) 运行状态.report.超时数++;
            看门狗心跳("主循环异常处理");
            记日志错误("主循环异常", e);
            if (运行状态.homeOkThisVideo) failMon.reset();
            try { 刷新JSONL(true); } catch (eJsonl) { }
            if (!queryTimeout && 是查询超时(e)) {
                警告("单控件查询超时(" + 查询超时标签(e) + "), 计入连续失败");
            }
            if (queryTimeout) {
                警告("重查询硬超时(" + 查询超时标签(e) + "), 立即重启应用");
                重启并重置批次("超时重启完成");
            } else if (failMon.recordFailure("exception:" + 查询超时标签(e))) {
                警告("连续失败达上限，准备重启");
                重启并重置批次("重启完成");
            } else if (!运行状态.quit) { 智能等待(配置.异常恢复等待); try { 上滑(); } catch (e2) { } }
        }
    }
    运行状态.exitReason = 计算退出原因(total);
    if (是否达到主页访问上限()) {
        日志("=== 达到最大主页访问数 " + 配置.最大主页访问数 + "，正常收尾 ===");
    }
    日志("本轮统计: 视频处理数=" + total + " 已访问主页数=" + 运行状态.homeVisits
        + " 访问上限=" + (配置.最大主页访问数 > 0 ? 配置.最大主页访问数 : 0)
        + " 提前退出原因=" + 运行状态.exitReason
        + " 软切换=" + 运行状态.softSwitches + " 硬重启=" + 运行状态.hardRestarts
    );
    日志("访客统计: 总数=" + 运行状态.visitorStats.total + " 采集=" + 运行状态.visitorStats.captured
        + " 失败=" + 运行状态.visitorStats.captureFailed
        + " 男性新增=" + 运行状态.visitorStats.maleAdded + " 男性重复=" + 运行状态.visitorStats.maleDuplicate
        + " 合格=" + 运行状态.visitorStats.eligible + " 对照=" + 运行状态.visitorStats.对照组
        + " 选中=" + 运行状态.visitorStats.选中 + " 点赞成功=" + 运行状态.visitorStats.likeOk);
    停止看门狗();
    if (运行状态.quit) 日志("=== 收到退出信号, 提前收尾 ===");
    日志("任务结束");
    刷新批次();
    日志("JSONL累计: profiles " + 运行状态.profileFlushed + " / events " + 运行状态.eventFlushed
        + "，批次写入 " + 运行状态.jsonlWrites + " 次");
    // 数据不可用时 改数据 会抛错, 不能让收尾的"结束应用/关悬浮窗"跟着被跳过。
    try {
        改数据(function (data) {
            var d = new Date();
            var today = d.getFullYear() + "-" + 补两位(d.getMonth() + 1) + "-" + 补两位(d.getDate());
            if (data.今日日期 !== today) {
                data.今日日期 = today;
                data.今日视频数 = 0;
            }
            data.今日视频数 += total;
        });
    } catch (eToday) { 记日志错误("今日计数落盘失败", eToday); }
    try { 结束应用(应用包名); } catch (e) { }
    if (运行状态.floatWin) try { 运行状态.floatWin.close(); } catch (e) { }
    日志("脚本结束");
}

// ======== 收尾: 记录结束时间 → 恢复设备设置 → 生成报告 → 上传 ========
try {
    主流程();
} catch (e) {
    记日志错误("顶级未捕获异常", e);
    throw e;
} finally {
    停止看门狗();
    try { 刷新JSONL(true); } catch (eJsonl) { }
    日志("=== SCRIPT_END: " + Date.now());
    刷新日志();
    console.log("运行日志已追加到: " + 配置.日志路径);
    if (运行状态.savedVolume !== null) { try { device.setMusicVolume(运行状态.savedVolume); } catch (e) { } }
    if (运行状态.savedBrightness !== null) { try { device.setBrightness(运行状态.savedBrightness); } catch (e) { } }
    if (运行状态.savedBrightMode !== null) { try { device.setBrightnessMode(运行状态.savedBrightMode); } catch (e) { } }
    try { 生成报告(); } catch (e) { console.log("生成报告失败: " + e.message); }
    刷新日志();
}
