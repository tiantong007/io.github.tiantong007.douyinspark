# 抖音续火花cc · 抖音procc

<!-- homepage:start -->
<p align="center">
  <a href="https://github.com/tiantong007/io.github.tiantong007.douyinspark"><img src="https://raw.githubusercontent.com/tiantong007/io.github.tiantong007.douyinspark/main/icons/badges/repository.svg" height="32" alt="仓库地址"></a>
  <a href="https://github.com/tiantong007/io.github.tiantong007.douyinspark/releases/latest"><img src="https://raw.githubusercontent.com/tiantong007/io.github.tiantong007.douyinspark/badges/icons/badges/main_version.svg" height="32" alt="最新版本"></a>
  <a href="https://github.com/tiantong007/io.github.tiantong007.douyinspark/releases/latest"><img src="https://raw.githubusercontent.com/tiantong007/io.github.tiantong007.douyinspark/badges/icons/badges/main_downloads.svg" height="32" alt="本仓附件总下载量"></a>
  <a href="https://github.com/tiantong007/io.github.tiantong007.douyinspark/stargazers"><img src="https://raw.githubusercontent.com/tiantong007/io.github.tiantong007.douyinspark/badges/icons/badges/stars.svg" height="32" alt="主仓 Star"></a>
  <a href="https://github.com/tiantong007/io.github.tiantong007.douyinspark/issues"><img src="https://raw.githubusercontent.com/tiantong007/io.github.tiantong007.douyinspark/badges/icons/badges/issues.svg" height="32" alt="主仓未关闭的问题"></a>
</p>

| 版本 | 应用名称 | 主要功能 | 操作 |
|:---:|---|---|:---:|
| <a href="https://github.com/Xposed-Modules-Repo/io.github.tiantong007.douyinspark"><img src="icons/badges/lite.svg" width="78" alt="Lite"></a> | **抖音续火花cc** | 自动续火花<br>会话名单、文案模板、定时唤醒与补发 | <a href="https://tiantong007.github.io/io.github.tiantong007.douyinspark/ui/index.html?mode=lite"><img src="icons/badges/preview.svg" width="78" alt="预览 Lite"></a> <a href="https://github.com/tiantong007/io.github.tiantong007.douyinspark/releases/latest/download/douyinspark.apk"><img src="icons/badges/lite_apk.svg" width="78" alt="下载 douyinspark.apk"></a> |
| <a href="https://github.com/Xposed-Modules-Repo/io.github.tiantong007.douyinpro"><img src="icons/badges/full.svg" width="78" alt="Pro"></a> | **抖音procc** | 包含 Lite 全部功能<br>另有精灵、媒体明细、关系变化和工具台 | <a href="https://tiantong007.github.io/io.github.tiantong007.douyinspark/ui/index.html?mode=full"><img src="icons/badges/preview.svg" width="78" alt="预览 Pro"></a> <a href="https://github.com/tiantong007/io.github.tiantong007.douyinspark/releases/latest/download/douyinpro.apk"><img src="icons/badges/full_apk.svg" width="78" alt="下载 douyinpro.apk"></a> |
<!-- homepage:end -->

**安装要求**　Android 9 及以上，已取得 Root 权限并安装 LSPosed。模块作用域勾选「抖音」。

只想自动续火花，选 Lite。还需要精灵、媒体明细、关系变化或工具台，选 Pro（Full）。两版的配置各自保存。同时安装时，Lite 会让出续火花任务，请启用并配置 Pro。

给好友和群聊准备不同的文字或表情，在「今天」查看哪些会话还要发、哪些缺文案。可以逐条预览后手动发，也可以按名单和时段自动续火花。

<!-- repo-only -->
## 互发消息后补领奖励（Pro）

如果你早上发了消息，好友晚上才回复，每日计划执行时可能还领不到奖励。Pro 会分别检查「点亮火花」的亲密度和「每日互发消息」的火星，哪一项达到领取条件就领哪一项。

1. 打开「精灵 → 自动完成任务」，开启「每日自动执行」，选好精灵，勾选「领取亲密度」和「领取火星」中需要的项目。
2. 打开「开启补领」并保存。**升级后补领默认关闭**，原有计划保留。智能补领会在任务更新、火花点亮或回到抖音时检查。定时补领默认在 **23:52** 检查，**23:57** 只补查未完成或待确认项，两个时间都可调整。
3. 只想查一次，点「立即补领」。在「查看明细」核对每只精灵的进度，在「运行记录」查看领取结果。火星状态一直待确认时，到抖音打开对应精灵的「赚火星」再刷新。

补领不会发消息、喂养或互动。只想领奖励时，可以只勾选两个领取项目。[预览精灵页](https://tiantong007.github.io/io.github.tiantong007.douyinspark/ui/index.html?mode=full&page=pet)

## 界面预览

<p align="center">
  <a href="https://tiantong007.github.io/io.github.tiantong007.douyinspark/ui/index.html?mode=lite&amp;page=home"><img src="docs/ui/preview-status.png" width="230" alt="今日待发与优先处理"></a>
  <a href="https://tiantong007.github.io/io.github.tiantong007.douyinspark/ui/index.html?mode=lite&amp;panel=drawer"><img src="docs/ui/preview-drawer.png" width="230" alt="Lite 功能菜单"></a>
  <a href="https://tiantong007.github.io/io.github.tiantong007.douyinspark/ui/index.html?mode=full&amp;panel=drawer"><img src="docs/ui/preview-drawer-b.png" width="230" alt="Pro 功能菜单"></a>
  <br><sub>今日待发与优先处理 · Lite 功能菜单 · Pro 功能菜单（点图体验）</sub>
</p>
<!-- /repo-only -->

网页顶部可切换 Lite 和 Pro，右上角菜单打开全部页面。会话和操作结果用示例数据，刷新即还原。网页不会连接抖音或发送消息。「支持作者」里的微信赞赏码与 App 相同，可放大和保存。

<!-- repo-only -->
## 功能总览

| 想做什么 | 从哪里开始 |
|---|---|
| 查看今天要发给谁 | 在[「今天」](#今天还要发给谁)区分可发送、缺文案和待复核的会话。 |
| 让不同好友收到不同内容 | [调整名单](#调整名单)，给好友或群聊[批量套模板](#给多个会话配文案)，再[逐条预览](#预览和发送)。 |
| 每天定时续火花 | 在[定时与重试](#定时与重试)设置唤醒时间、允许发送的时段和补发次数。 |
| 管理精灵（Pro） | 在[精灵](#精灵)查看喂养、互动和奖励，选择每天自动完成的任务。 |
| 好友晚些时候才回复（Pro） | 设置[奖励补领](#互发消息后补领奖励pro)，也可以只检查一次。 |
| 查看作品和关注变化（Pro） | 用[媒体明细和关系变化](#媒体和关系)查看当前作品的资源，或对比两次采集的关注和粉丝名单。 |
| 连接本机工具（Pro） | 在[工具台和调试](#工具台和调试)搜索工具、检查服务状态，再[连接 REST 或 MCP](#连接)。 |
<!-- /repo-only -->

## 快速上手

1. 选择 Lite 或 Pro，安装后在 LSPosed 启用对应模块，作用域勾选「抖音」。强制停止抖音后重新打开，登录并进入消息页。
2. 回到模块的「今天」，检查在线状态并点刷新。点火花总数进入「会话名单」。如果只想试用预览，先在「设置」关闭「自动续火花」，再配文案。
3. 点一个会话展开详情，选择「编辑文案」。写好内容或套用模板，点「预览」核对效果后保存。
4. 在「设置」顶部点「自动名单」，核对收件人。按需调整规则和发送时段，确认后再启用自动发送。需要每天定时执行时，另行开启「定时唤醒」。

升级同一版本线时可覆盖安装，更新后也要重启抖音。想先熟悉操作，可以直接用网页预览。

## 续火花指南

### 今天还要发给谁

「今日待发」包含可发送和缺文案两类。点「预览发送」可核对消息，点「补齐文案」可批量套模板。清零后点「查看已发」核对记录。右上角「今日统计」显示记录时间和完整计数。

- **已燃**表示已点亮。火花总数减去已燃是待燃，其中也可能有今天已经发过的会话。
- **待互动**表示今天发过、仍未点亮。等待重燃的会话优先显示剩余天数或进度。昵称旁的火苗天数表示火花持续时间。
- **已发**按今天有发送记录的会话计数。同一会话发多条也只算一个。
- **待复核**提醒曾有火花或设为固定发、这轮没读到或状态未知的重点会话。点提醒可直接查看。这些会话暂不自动发送。

### 调整名单

「会话名单」默认看「有火花」。它和「无火花」只列本轮已确认的会话。「全部」还保留暂未读取、火花待确认等记录，因此前两组相加可能小于总数。搜索昵称、模板名或「群聊」，再点「筛选」选择一个条件。

展开会话，在「自动发送」里选择归属。三种选择都不会改变真实火花状态。

- **跟随规则**按状态、天数和群聊设置决定。符合规则的已燃会话可留在自动名单，通常无需再发。
- **固定发**让已确认无火花或已燃的会话也能进入待发。仍需有可发送的文案。
- **固定不发**排除自动发送。恢复「跟随规则」可取消固定设置。

### 给多个会话配文案

1. 在「模板」切换「我的模板」和「内置模板」。选择预览会话，只影响预览效果。点「看模板正文」核对内容，点「用这个建模板」保存可编辑的副本。
2. 在「我的模板」选择「克隆」，搜索并勾选会话。切换分组会保留勾选。「全选本组」追加当前结果，「清空」取消所有勾选。
3. 也可以在「会话名单」点「多选 → 全选结果 → 套模板」。这里切换分组、条件或搜索词会清空勾选。

**克隆和套模板都会覆盖所选会话的原文案。** 仅新建模板还没有给会话配文案。后续修改模板时，允许同步且仍沿用原文案的副本会一起更新，单独改过的文案保留。

### 预览和发送

在名单多选后点「预览发送」，展开会话核对收件人、消息和跳过项。只看效果可直接返回。点「确认发送」才会请求发送。没有可用文案的会话会跳过。

**手动发送可能重复发。** 它不受自动开关、自动名单或今日已发限制。常规自动发送跳过今天发过的会话，开启补发后可能再次发送同一文案。

## 定时与重试

「设置」顶部是总开关和自动名单。点右上角搜索可直接定位设置，包括折叠的高级选项。

1. **定时与唤醒**　设置每天的唤醒时间。「检查时机」可选每次打开抖音时检查，或仅在定时时段检查。选择后者可调整检查范围。展开「唤醒权限与诊断」，按系统提示检查精确闹钟、电池限制和自启动。
2. **续火花规则**　选择是否续待发、待重燃和群聊。重燃会话要同时满足火花最少天数和待重燃门槛。可限定允许发送时段，展开「发送间隔与失败限制」调整随机间隔、连续失败上限及单条超时。
3. **补发重试**　默认关闭。对仍未点亮的会话，可设开始时间、每次条数、轮次间隔和每日轮数上限。补发也受允许发送时段限制。
4. **任务收尾**　「智能恢复」仅在仍锁屏时关闭本轮重启的抖音。「保持运行」会保留进程。「智能静音」仅在锁屏重启期间暂时调低媒体音量。

「智能启动」优先尝试后台唤醒。锁屏且无响应时可能通过 Root 重启抖音。「Root 增强」会更早尝试重启，「仅静默」不使用 Root 重启。解锁使用手机时不会主动切换应用。

## Pro 扩展功能

底栏最后一项在 Lite 是「手册」，在 Pro 是「精灵」。Pro 也可以从右上角菜单打开「使用文档」。

<p align="center">
  <a href="https://tiantong007.github.io/io.github.tiantong007.douyinspark/ui/index.html?mode=full&amp;page=pet"><img src="icons/preview-pet.png" width="230" alt="精灵任务与奖励"></a>
  <a href="https://tiantong007.github.io/io.github.tiantong007.douyinspark/ui/index.html?mode=full&amp;page=media"><img src="docs/ui/preview-media.png" width="230" alt="媒体明细"></a>
  <a href="https://tiantong007.github.io/io.github.tiantong007.douyinspark/ui/index.html?mode=full&amp;page=relation"><img src="docs/ui/preview-relation.png" width="230" alt="关系变化"></a>
  <br><sub>精灵任务与奖励 · 媒体明细 · 关系变化（点图体验）</sub>
</p>

### 精灵

点「查看明细」逐只核对喂养、互动和奖励。进度环按每只的喂养、互动和亲密度三项统计。亲密度奖励需要确认已领取点亮火花奖励且当前没有其他可领项。每日互发火星单独显示。点头像切换精灵，默认进入「任务」。

- **喂养**　点「更换食物」查看价格和收益。单只付费喂养需确认，价格变化时取消。批量喂养使用所选食物，免费时跳过需付费的精灵，付费时先确认总额上限。
- **亲密度与任务**　「亲密度」领取已达成的奖励。「任务」还可选择互动或免费喂养。领取全部亲密度不会顺带执行互动和喂养。
- **赚火星**　「一键领取火星」只领取当前精灵已达成的火星奖励。需要发消息或换装等任务请到抖音完成。
- **自动完成任务**　默认关闭。选择精灵范围和免费喂养、精灵互动、领取亲密度、领取火星。领取火星默认不勾选。开启后每天首次打开抖音时按计划执行。「立即执行」只运行本次选择，不修改每日计划或占用自动次数。
- **奖励自动补领**　默认关闭。在「自动完成任务」中开启每日计划并勾选领取亲密度或火星，即可打开补领。只核对所选范围的奖励，不发消息、不喂养、不互动。「立即补领」按本次选择执行，无需开启自动计划。
- **智能补领**　抖音运行期间，任务发生变化、会话点亮或回到前台时按需检查。短时间内重复通知会合并。「等待互发」表示上次检查时任务尚未达成。「领取待确认」表示提交后结果不明，请先核对。
- **定时补领**　默认 23:52 核对，23:57 按需补查，时间可调。沿用「设置」的唤醒方式，独立于自动发送开关和发送时段。系统调度可能延迟，跨天停止旧任务。火星依赖抖音任务缓存，缺少或无法确认最新状态时，请在抖音打开对应精灵的「赚火星」再刷新。
- **运行记录**　可按来源筛选，查看范围和结果，保留当前账号最近 100 条。结果待确认时先刷新核对。

### 媒体和关系

在抖音打开作品，回「媒体明细」点「采当前作品」，从采集记录查看文案、分享链接和可用的视频、图片、音频。直链可能过期，长期保留可优先复制分享链接。

在「关系变化」点「立即采集」或开启「每日自动采集」。默认与此前最近一份完整快照对比。点「选择对比」更换基准，查看新增关注、取关、新增粉丝和掉粉。快照不完整时只统计已采集的数据。

### 工具台和调试

「工具台」按 15 个分类列出 105 个工具，支持按名称、分类或用途搜索。「调试」显示接口地址、会话同步和运行状态，可以复制诊断信息。本机 REST 和 MCP 共用目录，服务随抖音进程运行。更改「设置 → 工具与服务 → MCP 服务」后重启抖音。只在可信环境中使用，避免将端口暴露到公网。

[工具目录](https://github.com/tiantong007/io.github.tiantong007.douyinspark/blob/main/docs/工具目录.md) · [接口契约](https://github.com/tiantong007/io.github.tiantong007.douyinspark/blob/main/docs/接口契约.md)

<!-- repo-only -->
## 开发说明

<!-- version-anchor: v4.5.1 (405001) -->
当前版本 **v4.5.1**（versionCode 405001）。

### 工具分类

| 用途 | 分类与工具数 |
|---|---|
| 会话和账号 | 私信 11 · 账号 9 · 续火花 10 · 精灵 6 · 通知 2 |
| 作品和互动 | 视频 / 作品 6 · 搜索 2 · 评论 6 · 互动 3 · 发布 3 |
| 数据和调试 | 数据库 4 · 配置 2 · 数据 5 · 系统 3 · 逆向调试 33 |

### 连接

在 Pro 的「调试」页确认服务已启动。电脑通过已授权的 ADB 连接手机后，可转发端口并读取工具列表。

```powershell
adb forward tcp:19320 tcp:19320
curl.exe -s http://127.0.0.1:19320/api
```

MCP 客户端使用 Streamable HTTP，地址为 `http://127.0.0.1:19320/mcp`。Android 端还可通过只读 Provider 查询模块状态。

### 构建

在项目根目录按需执行一条命令。Lite 生成 `release/douyinspark.apk`，Pro 生成 `release/douyinpro.apk`。

```powershell
.\build.ps1 -Flavor lite
.\build.ps1 -Flavor full
```

### 安全边界

- Lite 不申请 `INTERNET` 权限，不启动本机工具服务。
- Pro 的服务监听本机回环地址 `127.0.0.1:19320`。只在可信设备上转发，使用后可运行 `adb forward --remove tcp:19320` 取消转发。
- 部分工具会发送消息或修改账号数据。调用前请核对对象和参数，反馈问题时请隐去个人信息。
<!-- /repo-only -->

## 常见问题

### 显示离线或会话不全怎么办？

检查 LSPosed 作用域和启用的版本，重新打开抖音进入消息页，向下滑动加载会话。回「会话名单 → 同步详情」核对读取情况，再点「完整刷新」。完整刷新只能读取抖音当前提供的列表。普通会话减少时，已确认的火花仍能按规则处理。

### 到点没有发送，先查哪里？

先看「今天」是否还有待发、是否缺文案或待复核，再看总开关、自动名单、允许发送时段和今天的发送记录。「设置 → 工具与服务 → 日志与诊断 → 运行日志」可查跳过和失败原因。

怀疑没有唤醒时，打开「定时与唤醒 → 唤醒权限与诊断 → 唤醒诊断」。点「测试唤醒」检查连接和消息服务，或点「15 秒后测试」再锁屏查看结果。延时测试需要精确闹钟权限。测试本身不发消息，不修改每日计划。

### 怎么反馈问题？

提供模块版本、抖音版本、发生时间和复现步骤。发送截图或日志前，遮住昵称、账号、私信、图片、链接和设备信息。请勿公开完整配置或诊断原文。

## 支持作者

在「使用文档」点「Star」打开源码仓库。点「支持作者」可查看微信赞赏码，轻点图片放大。Android 10 及以上可保存到相册的 Spark 目录，Android 9 可选择保存位置。网页点「保存图片」下载原图。保存后可在微信「扫一扫」中选择相册图片。赞赏完全自愿，不影响任何功能。

<p align="center">
  <img src="android/core-spark/src/main/res/drawable-nodpi/support_code.png" width="214" alt="微信赞赏码">
</p>

## 来源与许可

项目以 Apache-2.0 发布。感谢 [yfishyon/doumcp](https://github.com/yfishyon/doumcp) 和 [WorldMargin/SparkFlame](https://github.com/WorldMargin/SparkFlame)。改编说明见 [NOTICE](https://github.com/tiantong007/io.github.tiantong007.douyinspark/blob/main/NOTICE)，完整条款见 [LICENSE](https://github.com/tiantong007/io.github.tiantong007.douyinspark/blob/main/LICENSE)。
