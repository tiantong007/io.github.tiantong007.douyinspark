# ADR 0002 · Lite 和 Full 独立包名

2026-12-09 采纳。两版分别安装和更新，各自对应一个商店条目。共同代码使用相同命名空间，安装身份由 [productFlavors](../../android/app/build.gradle.kts) 决定。

| 版本 | applicationId | APK | 商店远端 |
|---|---|---|---|
| Lite | `io.github.tiantong007.douyinspark` | `douyinspark.apk` | `xposed` |
| Full | `io.github.tiantong007.douyinpro` | `douyinpro.apk` | `xposed-pro` |

Lite 只包含续火花核心。Full 另含工具层，安装版本名有 `-full` 后缀。两个包的版本码相同。

## 同装行为

独立包名意味着两个包可以共存，配置和存储也彼此独立。为避免重复调度，Lite 检测到 Full 已安装时会让出续火花任务。同装时应在 LSPosed 启用 Full，并在 Full 内核对名单与时间。切换版本后应重新检查作用域并重启抖音。

## 运行与分发

入口根据实际加载的模块包名设置 `ModuleIdentity`，Provider 的 authority 随包名变化。桌面入口、设置入口与配置读取应指向同一版本。

商店名与包名一致。镜像只同步发行说明和许可文件，两个 APK 分别进入对应商店的 Release。具体步骤见[发布与文档](../Git与文档管理.md)。
