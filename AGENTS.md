# 构建与验证纪律

## 编译与检查：只走 build.ps1

```powershell
./build.ps1 -Flavor lite                 # 出包 → release/douyinspark.apk
./build.ps1 -Flavor full                 # 出包 → release/douyinpro.apk
./build.ps1 -Flavor full -CompileOnly    # 只做编译检查：不打包、不写 release\、不生成 .build.json
./build.ps1 -Flavor full -TestOnly       # 只跑单元测试（:core-spark:test :core-tools:test）：不打包、不写 release\
```

`build.ps1` 会读 `keystore/local.env.ps1` 设置 `JAVA_HOME=D:\czj\xxrj\jdk21`，再调 gradlew。默认复用常驻 Gradle 守护进程，省去每次冷启动；排障时加 `-NoDaemon` 恢复旧的一次性进程。

`-CompileOnly` 只跑到编译任务，不检查签名口令、不同步手册、不跑版本校验，不能替代出包或真机验证。

`-TestOnly` 只跑单元测试，同样不打包、不写 `release\`；改了纯逻辑（状态判定、请求构造、配置编解码等）先跑它，成本低于完整出包。

**不要直接跑 `./gradlew.bat`**。机器默认 JDK 不是 21，会报：

```
错误: 无效的源发行版: 21
> Task :core-spark:compileReleaseJavaWithJavac FAILED
```

这不是代码错误，是环境没设。确实需要单独编译时用上面的 `-CompileOnly`，不要手工拼环境。

## 版本号

按用户能完成的任务和兼容性判断。先看旧版能否完成同一目标，再看更新后旧配置、脚本和数据能否继续使用。页面、按钮、选项、工具或代码行数不决定级别。

| 改动 | 判定与示例 | 升号 |
|---|---|---|
| `none` | 仅仓库说明、测试、开发工具或同批调试，未形成新的交付批次 | 不升 |
| `fix` | 恢复原本承诺的行为，如修正重复领取、错误状态或崩溃 | PATCH +1 |
| `optimize` | 改善已有任务的方式、范围、速度或展示，如手动改批量、接入已有自动计划、结果增加时间轴和筛选 | PATCH +1 |
| `feature` | 增加可单独使用、验收的新能力，旧版在模块内无法完成这个目标，如首次支持领取火星或首次支持配置每日计划 | MINOR +1，PATCH 归零 |
| `breaking` | 旧数据、配置或接口无法兼容，升级必须手动迁移或改调用方 | MAJOR +1，后两位归零 |

- 同批改动取最高级，只升一次。多个优化不累加成新功能。兼容迁移、重构和界面改版按实际影响归类。仅内部改动若要单独交付新 APK，至少升 PATCH。
- 定版时按类型执行 `python tools/bump.py fix optimize` 等命令。可用 `--dry-run` 预览。编译、装机、提交本身不升号。未发布的同批复测沿用预留版本，已发布的版本不能复用。
- `versionCode = MAJOR*100000 + MINOR*1000 + PATCH`，`versionName = "vMAJOR.MINOR.PATCH"`。
- **同一源码可复用构建**：只要 APK 的版本、源码指纹、SHA-256 都与当前源码一致，提交前后都可直接发布；对外发布的新源码必须升版本，已发布过的版本号不得复用。
- PATCH 从 899 再加 1 时进位到下一个 MINOR，PATCH 归零。编码公式仅为 MINOR 留出两位，进位超出 99 时暂停并提示，避免与下一主版本重号。
- 改版本要同步三处锚点：`README.md`、`android/core-spark/src/main/assets/docs/manual.md`、`docs/ui/index.html`（Lite / Full 双模式）。`tools/verify.py` 会查。

## 构建纪律（何时才构建）

> **前置红线**：未经用户明确同意，一律不编译、不构建、不打包——尤其「续火花」lite 版本。只有用户点头才动手。

只有三种情况才构建：

1. 代码定稿、要真机验证行为；
2. 验证失败、改完代码再验（同一未发布批次沿用预留版本）；
3. 要发布。

不许出包构建：探针阶段、只改日志、只想看效果、仅做编译检查。编译检查用 `./build.ps1 -Flavor full -CompileOnly`，只编译，不打包、不写 `release\`。

## lite / full 何时构建

- `lite` = 仅 `:core-spark`（续火花）；`full` = `:core-spark` + `:core-tools`（MCP 工具层）。
- 日常研究工具阶段**只构建 full**，lite 不动。
- 判断 lite 该不该重建：`python tools/need_lite.py`（优先比对 `release/douyinspark.apk.build.json` 的 `sourceHash`；旧记录无指纹时才回退 commit 判断）。`build.ps1 -Flavor full` 会自动跑一次并提示。
- **发布前确认 lite 对应当前源码**（xposed 镜像仓只收 lite）：版本和源码指纹一致就无需重打，不一致才重建。

## 装机生效（真机验证前必做）

`adb install -r` 会强制杀掉目标应用，模块代码不会自动生效。装完必须走完这几步，缺一步拿到的都是旧行为：

1. `adb install -r -d release/douyinpro.apk`（版本号回退时 `-d` 必需，否则静默失败）
2. 回读核对：`adb shell dumpsys package io.github.tiantong007.douyinpro | grep versionName`（装 lite 则用 io.github.tiantong007.douyinspark）
3. `adb shell am force-stop com.ss.android.ugc.aweme`
4. `adb shell monkey -p com.ss.android.ugc.aweme -c android.intent.category.LAUNCHER 1`
5. 等就绪（≥6 秒）后重建转发：`adb forward tcp:19320 tcp:19320`
6. `curl http://127.0.0.1:19320/api` 确认工具总数与新工具已出现

不需要在 LSPosed 里额外点「优化」：重启目标应用即加载新模块代码（实测 3.5.20→3.5.21，重启后返回的诊断文案就是新代码）。

## 提交前

```bash
python tools/verify.py --stage precommit
```

## 每次正式发布的更新说明

- 以主仓上一个已公开的正式版为起点，对比它和本次发布的标签或待发布提交，核对上版说明与实际改动。跳过草稿、预发布和中间调试版。首次发布写「首次发布」。
- 正文首行写「上版 → 本版 更新说明」。先概括最重要的变化，把需要用户重新设置、迁移或注意的默认值变化放在前面。
- 按实际变化分节写 **UI 重构与入口变化、新增功能、体验与稳定性改进、问题修复、兼容性与升级**，无变化的栏目省略。说明用户以前怎么用、现在有什么变化、从哪里操作。旧功能改版归入改进，不能写成新增。勿直接粘贴提交列表或照搬 README。
- 主仓写双版并标明适用范围，Lite 和 Full 商店各写本版变化。附对应安装包、升级步骤、网页预览和主仓版本对比链接。发布后按各仓实际 Release 标签回读正文及附件。只修订说明时仅改正文，保留标签、标题、附件和历史版本。

编写和三仓核对步骤见[发布文档](docs/Git与文档管理.md#编写版本更新说明)。

## 发布前

```bash
python tools/verify.py --stage release     # 校验 APK 版本、源码指纹、包哈希与 build.json
git push origin main                        # 先把主干推上去，否则 tag 指向的提交不在 main 上
git tag {code}-{name} && git push origin {tag}
python tools/publish.py publish --notes .tmp/release-notes.md
```

`build.json` 记录 commit、版本、源码指纹和 SHA-256；commit 只作溯源，发布校验要求 APK 的版本与当前版本一致、源码指纹与当前源码一致、文件哈希一致。构建与提交先后均可，只要构建对应最新源码就无需重打。

只推 tag 不推 main 会让默认分支停在旧提交——别人 clone main 看到的是旧代码，只有翻到 tag 才是新版。`publish.py` 会校验 tag 的提交已在 `origin/main` 上，缺这步直接报错。

## 两个远程

- `origin` → `tiantong007/io.github.tiantong007.douyinspark`：全量代码。
- `xposed` → `Xposed-Modules-Repo/io.github.tiantong007.douyinspark`：**lite 镜像仓**（包名=base），只有 `LICENSE` / `NOTICE` / `README.md` / `SOURCE_URL` / `SUMMARY` 五个文件，由 `tools/sync-mirror.py` 用 orphan 提交重建。
- `xposed-pro` → `Xposed-Modules-Repo/io.github.tiantong007.douyinpro`：**full 镜像仓**（包名=douyinpro），同样 5 个文件，由 `tools/sync-mirror.py --flavor full` 重建。

## 文档纪律

- `docs/` 目录下未经用户明确允许，**禁止新增任何文件（含新建子目录）**；确需新增先征得同意。已有文档的修订不受限。
- 内部工作稿（方案 / 需求记录 / 测试记录 / 调研稿）放 `.internal/docs-archive/`，不进 `docs/`。
- `docs/adr/` 架构决策记录与对外说明文档（接口契约 / 工具目录 / 同步规范等）可正常维护。

<!-- BEGIN rules:hostapi v3 -->
## 宿主接口纪律

进程内直调宿主 API 时按此流水线执行，三段缺一不可。

**① 先确认，再写码（禁止猜）**
宿主类名、方法名、字段名、参数语义、枚举值，一律按顺序取证，不得凭印象或"看起来像"下笔：
1. 逆向：jadx / DexKit `dumpClass` / 方法注解（`@GET`、`@MethodParameters`）/ 模型 `toString`
2. 运行时确认：真机调一次，看真实返回
3. 临时 dump：前两步都拿不到才用，**用完即删**，不留在仓库

确认结果写进决策记录，注明"从哪看到的"。

**② 代码里不出现混淆名**
混淆标识符（形如 `X.0WA8`、`Y.ALMoreS2125S0100000_35`、单字母类名）不得写进源码、注释、日志文案。定位改用稳定锚点，优先级：
1. 签名锚点：参数类型列表 + 返回类型（混淆类名会变，签名极少变）
2. 字符串锚点：接口路径、注解常量
3. 字面量兜底：必须同时加 `hostVersionCode` 守卫，并在同一行写 `// obfuscated-ok: <为什么只能这样>`

**③ 确认后删掉防御性编程**
键值已确认就不再兜底：不写候选字段轮询（`a ?: b ?: c`）、不写多类型分支试探、不写白名单、不写"取不到就给默认值"。失败就抛错并带诊断，让问题暴露，不静默降级。
例外：跨宿主版本必须兼容时用**版本分支**（`if (hostVersionCode >= N)`），不用**挨个试**。

本项由代码评审人工把关，不做自动门禁：按 `?:` 计数的启发式会误报解析默认值、又漏报跨行候选链，信噪比不足以进 CI。

**③-a 候选轮询的三种真相（写码前必须先分清）**
看到一串候选键/候选字段，别急着删，也别急着留。先取证：把**每个调用方**的真实响应各 dump 一次，看顶层键。然后按三种情况处理：

| 取证结果 | 真相 | 正确做法 |
|---|---|---|
| 各调用方键名**不同** | 一个解析器被多个接口复用，键名本就该按接口区分 | **由调用方传入键名**（参数化），删掉轮询 |
| 各调用方键名**相同** | 候选里只有一个是真在用的，其余是历史试错残留 | 只留那一个，删掉其余 |
| 某键**从未出现**过 | 死代码 | 直接删 |

判据是"每个调用方各自的真实键"，不是"看起来都像"。取证后把结论写进决策记录，注明哪个接口对应哪个键、用什么手段看到的。

反例（真实案例）：`NoticeBridge.formatResponse` 曾写成 `comment_list ?: notice_list_v2 ?: items`，三个候选看着像"同一响应的三种形态"。实测发现是**两个不同接口共用一个格式化函数**——`MineCommentResponse` 只给 `comment_list`，`NoticeResponse` 只给 `notice_list_v2`，`items` 从来不存在。正确修法是把键名做成参数由两个调用点分别传入，而不是留轮询、也不是删到只剩一个（那样会打死另一个功能）。
<!-- END rules:hostapi v3 -->
