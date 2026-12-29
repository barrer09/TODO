# DRIFT · 漂流待办

仅 Android 的本地优先 Todo 原型。Kotlin + Jetpack Compose + Room + Hilt，Android 8.0（API 26）起可用。

## 设计

主界面不是卡片清单，而是两层飘浮星环画布：第一层展示各分类气泡（工作/生活/学习/自定义及「随手记」），第二层围绕中心「✦ 优先焦点」环展示分类下的待办气泡。点击气泡左侧圆环即可完成，点击名称打开详情，拖入中心焦点圈可设为高优先（拖出高优先任务恢复普通，低优先任务保持不变）。另外提供可绑定的领域定位（2km 内启动应用自动进入最近领域，自定义分类与「随手记」均支持绑定）。

- **专注舱**：创建/编辑标题、备注、时间落点、分类、三级优先级；保存成功才关闭。时间落点分三层：某一天的某个时刻、**整天**（只有日期，不编造时刻），以及这个时间意味着什么——「计划」（大约要做，过了只提示「已过计划时间」）、「截止」（过了算逾期）、「约会」（必须到场，过了算逾期）。旧的任务没有语义选择，默认按「计划」。
- **雾（FOG）**：「还没想好什么时候做」的事可以放进雾里。雾里的待办**不催你**：不算逾期、不占高优先级数量、不抢排序前面的位置、也不可拖进焦点圈。没有落点又 **21 天没动过**的待办会自己沉进雾里（惰性衰减，没有后台任务），在专注舱点「从雾里转正」或在清晰视图点「转正」即可回来。分类气泡在旁边记「N 件在雾里」，读屏同样读得到雾的状态。
- **领域工作室**：默认工作/生活/学习，可新建、改名、换颜色、符号与地理定位、删除；「随手记」（未分类）同样支持在领域工作室绑定或清除 2km 地理定位（不可改名或删除）。删除分类仅把任务移到未分类，不删除任务；删除的默认分类不会在重启后重生。
- **清晰视图（STRUCTURE）**：全屏线性页面，沿用主界面的筛选与搜索，提供与空间视图相同的完成切换、优先级与详情入口，避免关键功能依赖拖拽。读屏时标题是可识别的标题，每条任务朗读分类、完成态、优先级与时间含义。
- **语义契约**：分类气泡、任务气泡与其自定义操作（设为高优先级 / 设为普通优先级、标记为已完成 / 标记为未完成、放进雾里 / 从雾里转正）的读屏文案统一由 `ui/semantics/DriftSemantics.kt` 生成，星环与线性视图共用同一套句子；完成控件是带状态描述的复选框，装饰层不进入朗读顺序。
- **减少动效与动效预算**：在「使用指引」里可打开「减少动效」，偏好保存在本机 `drift_preferences`，开启后星尘与气泡停止飘移，只剩静止星场；同时动效预算限制同时持续重绘不超过 3 处（`ui/field/DriftMotion.kt`），并在打开弹窗、系统关闭动画（动画倍率为 0）、开启省电模式或应用退到后台（`ON_STOP`）时自动静止。
- **幽蓝柔雾视觉与明暗双主题**：重绘为「幽蓝柔雾（暗黑）」与「晨雾琉璃（白天）」双模式玻璃露珠星环（在「使用指引 → 外观模式」支持 `跟随系统 / 白天 / 暗黑` 切换并持久化至本机 `drift_preferences`，同步翻转系统状态栏与导航栏图标明暗）；`Focus`（冰青瓷 / 深青瓷）仅用于焦点、今天标尺与主操作，`Alert`（赤霞 / 赤陶）仅用于逾期与错误；逾期截止/约会任务同时以 `Alert` 边框与「逾期 N 天 / 已过期」文字冗余提示；分类色经双向亮度护栏保证在暗底与亮底上均 ≥ 3:1 对比度；分类内任务按弧长装箱并在超出时自动扩环，支持拖动空白处平移浏览，50+ 任务也不挤压堆叠（`ui/field/NebulaRingLayout.kt`）。
- 搜索支持标题和备注；可切换未完成/已完成/全部，完成后可重新开启。删除任务先确认；删掉的任务先进入「回收站」，保留 30 天。刚删时主界面可直接撤销，之后也可以从回收站页找回（读的是数据库里的回收站表，重启进程依然有效）；超过 30 天的会在应用启动时清理。找回时回到原来的分类与时间，分类已不在的回到「随手记」。
- **备份与迁移（CARGO HOLD）**：「使用指引」里的「备份与迁移…」用系统文件选择器导出一个明文 JSON 文件，或从这样的文件合并导入。导出时可以决定**是否带上分类坐标**（「包含分类坐标」开关）：默认关闭，关闭时文件里完全没有分类坐标、随手记坐标（`uncategorizedLocation`）与地名；开启时会一并导出分类坐标与「随手记」绑定坐标；拿不含坐标或未携带 `uncategorizedLocation` 的旧备份导入时，也不会抹掉本机分类和「随手记」已有的位置。导入只增改、不清空：分类先按同 id 匹配，再按同名归并；任务按 id，再按同名（忽略首尾空格与大小写）匹配，同一件事按 `updatedAt` 新者胜，跳过的条目会写进导入报告。回收站里的任务不进备份。文件不加密，里面写着标题、备注和分类名。
- **在线获取更新（UPDATE BAY）**：「使用指引」里的「检查更新…」仅在你点击时访问公开的 GitHub Releases（`barrer09/TODO`），绝不后台自动联网，也不上传任何本机数据。发现新版本后支持应用内 HTTPS 下载（全链路仅信任 GitHub HTTPS 域名，重定向逐跳校验）、流式计算并校验 SHA-256、核对包名一致后通过 `FileProvider` 调起系统安装器；异常或未授安装权限时也可直接跳转浏览器打开发布页。
- 明暗双主题、内嵌**思源黑体（Noto Sans SC Variable，SIL OFL 1.1，涵盖 Light–Bold 五档字重）**与 OpenType 等宽数字（`tnum`）、真实 Compose 文本及语义标签，不使用默认 Material 卡片/列表/日期选择器/浮动按钮。星环视图包含轻量飘浮动画（打开弹窗、系统关闭动画、省电模式、退后台或打开「减少动效」时暂停），无复杂物理模拟。

## 架构

```text
MainActivity / Compose UI
  ↓ 用户意图                 ↑ StateFlow<DriftState>
DriftViewModel + SavedStateHandle
  ↓ suspend API              ↑ Flow
DriftRepository
  ↓ Room transaction         ↑ Room observable queries
DriftDatabase v6 (tasks / categories / deleted_tasks / initialization_state / uncategorized_location)
```

单模块按职责组织，避免为小型离线应用提前建立大量 Gradle 模块：

```text
app/src/main/java/com/drift/todo/
  domain/        不依赖 Android 的模型、筛选排序、业务验证
  data/          Room Entity/DAO/数据库/事务仓库、备份 JSON 编解码（DriftBackupCodec）
  location/      原生 LocationManager 周期定位与 Geocoder 地名解析
  update/        GitHub Releases 解析、受信任 HTTPS 下载、SHA-256 校验与 FileProvider 安装器
  presentation/  ViewModel、单向状态与事件、筛选状态恢复
  di/            Hilt 单例依赖注入
  ui/app/        应用编排、专注舱、领域编辑、时间编辑、回收站、备份与迁移、清晰视图
  ui/field/      两层星环画布（当前主界面）、弧长扩环排布（NebulaRingLayout）与动效预算（DriftMotion）
  ui/theme/      统一色板、角色色、WCAG 对比度与分类色亮度护栏（DriftColorRules）与字体
  ui/semantics/  读屏文案契约（DriftSemantics）与「减少动效」偏好（DriftPreferences）
```

任务与分类使用稳定 UUID。任务外键 `categoryId` 可为空，删除分类使用 `ON DELETE SET NULL`；默认分类与初始化标记在同一个事务写入。名称去空格后大小写不敏感唯一。时间的规则都收在 `domain/TimeRules.kt`：定时任务存 `dueAt`（epoch 毫秒）并按设备时区算出当地 `dueDay`；整天任务 `isAllDay = true`、`dueAt = null`、只存 `dueDay`；`timeKind` 记录计划/截止/约会。旧数据迁移时用 Kotlin 按当地时区回填 `dueDay`，不用 SQLite 的 `date()`（它按 UTC 算，会把晚上挪到前一天）。状态保存在数据库，界面筛选与未提交编辑草稿通过 SavedStateHandle/rememberSaveable 恢复。

雾的规则收在 `domain/FogRules.kt`：`isFog` 列只记**用户主动**放进雾里的意图（数据库 v5，`tasks` 与 `deleted_tasks` 都有这一列），`FogRules.hasDrifted` 另行按「未完成 + 没有任何落点 + `updatedAt` 已超过 21 天」算出惰性入雾，两者合起来才是 `isFoggy`。因此不需要周期性任务把旧任务改写进雾里：每次读的时候即时判定。入雾后排序沉到所有活动待办之后（已完成仍排在最后），`TimeRules.isOverdue` / `overdueDays` / `landingNote` 对雾里的任务一律不算逾期，「转正」只是清零标记并把 `updatedAt` 拨到当前时间，从而同时退出惰性入雾。

删除不是硬删：同一个事务把任务整行复制到 `deleted_tasks`（保留原 id、分类、时间与完成状态，另记 `deletedAt`）再从 `tasks` 移除，撤销或从回收站找回都按 id 从这张表读回，而不是依赖内存里的副本。回收站里的任务同样有 `ON DELETE SET NULL` 外键，分类删掉后找回会落到「随手记」。每次应用初始化会清掉 `deletedAt` 超过 30 天的条目。

备份是 `DriftBackupCodec` 手写的 JSON（`format: drift.export`、`schemaVersion: 3`），不引入序列化库。`exportBackup(includeLocations = false)` 的**快照本身**就不带分类坐标与随手记位置，编码时也不会写 `latitude` / `longitude` / `locationLabel` 或顶层 `uncategorizedLocation`；开启「包含分类坐标」且「随手记」已绑定位置时，才写出顶层 `uncategorizedLocation`。解码是严格的：顶层不是对象、`format` 不对、版本比应用新、缺必填字段、枚举值不认识、同 id 或规范化同名重复、占用系统保留分类编号 `__uncategorized__`、只带一半坐标或坐标越界，都会抛出带有中文原因的 `BackupFormatException`，界面显示「无法导入：…」。导入在同一个 Room 事务里合并：分类同 id 更新（备份不含坐标时保留本机位置），新 id 但同名则归并到本地分类；随手记位置仅在备份包含坐标且带 `uncategorizedLocation` 时更新，否则保留本机位置；任务 `updatedAt` 相同也算跳过，所以同一个文件导入两次是安全的。读取文件限制 4 MB，流式读取、不一次性读进内存再判断大小。备份不含回收站，但**带上雾**与**随手记定位**：`schemaVersion: 1` 旧文件无 `isFog`（默认 `false`）与 `uncategorizedLocation`（默认 `null`），`schemaVersion: 2` 旧文件无 `uncategorizedLocation`（默认 `null`），旧备份均兼容可导入。

## 构建

需要 **JDK 17+（Java 17 bytecode target）、Android SDK Platform 36 / Build Tools**。第一次构建需要下载 Gradle 8.9 与依赖。用 Android Studio 打开项目，设置 Gradle JDK，并让 IDE 生成自己的 `local.properties`（Windows 可用 `.\build.cmd`，macOS/Linux 可直接运行 `bash ./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug`）。

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
# Release 构建（已开启 R8 混淆与资源收缩；若本地配置了 git 忽略的 keystore.properties 会自动签名，否则输出未签名包）：
.\gradlew.bat :app:assembleRelease :app:testReleaseUnitTest :app:lintRelease
# 有已启动的 Android 模拟器/已授权测试设备时：
.\gradlew.bat :app:connectedDebugAndroidTest
```

本次工作区提供隔离构建脚本，优先使用 `.tools/jdk17` 下的 JDK，临时文件和 Gradle 缓存都放在项目内部：

```powershell
.\build.cmd
.\device-test.cmd
```

- 版本号统一维护在根目录 [version.properties](version.properties)；发布签名配置模板见 [keystore.properties.example](keystore.properties.example)；依赖完整性校验见 [gradle/verification-metadata.xml](gradle/verification-metadata.xml)。
- 调试 APK：`app/build/outputs/apk/debug/app-debug.apk`（开发调试签名）；Release APK：`app/build/outputs/apk/release/`（开启 R8 与资源收缩）。**从调试包切换到正式签名发布包需要卸载重装**：请先通过「使用指引 → 备份与迁移…」导出 JSON 备份，重装发布包后再合并导入。
- 隐私说明见 [docs/privacy-policy.md](docs/privacy-policy.md)，发布核对见 [docs/release-checklist.md](docs/release-checklist.md)，开源协议见 [LICENSE](LICENSE)。

## 测试与边界

- JVM（96 条）：标题/分类与保留 ID 验证、搜索、组合筛选、优先级/日期/完成状态排序、定位距离/坐标校验与含「随手记」的就近匹配规则、时间输入解析，时间语义（整天落点、三种含义的逾期判断、当地日界、到期文案与排序），备份 JSON 编解码（21 条，含 `schemaVersion` 1/2/3 兼容、保留 ID 拒绝与 `uncategorizedLocation`），雾规则（8 条），以及视觉与动效规则（`DriftColorRulesTest` 对比度与分类色亮度护栏、`DriftMotionTest` ≤ 3 持续动画预算与省电/关闭动画/`ON_STOP` 冻结、`NebulaRingLayoutTest` 50 任务弧长装箱不堆叠）。
- Android 仪器测试（72 条，已在 API 26 模拟器全量通过）：Room 分类唯一性、v1→v2→v3→v4→v5→v6 数据库迁移、随手记定位存取与无效坐标/保留 ID 防护、分类删除保留任务、默认分类仅初始化一次、完成/撤销恢复、回收站、Compose 关键交互（含领域工作室随手记定位编辑/清除与去重校验）、读屏语义契约、「减少动效」开关、备份与迁移、雾规则，以及逾期冗余文案与 50 任务扩环不堆叠。
- `assembleDebugAndroidTest` 只编译设备测试，不等于已执行；真正执行以设备测试日志为准。

当前版本没有账号、后端、云同步、系统通知/闹钟提醒、循环任务或附件；有导入导出，但那是你自己拿在手里的明文 JSON 文件，没有云、没有自动同步。时间有三种你自己选的含义——计划（过了只提示「已过计划时间」）、截止与约会（过了算逾期）；也可以只落在某一天（整天），不附会一个时刻。无论哪种，**都不会自动发送提醒**、通知或闹钟。界面保存为显式提交，未保存时退出会询问是否丢弃。任务、分类及分类/随手记坐标、定位缓存均仅存于本机，不参与系统云备份或设备迁移；仅声明 `ACCESS_COARSE_LOCATION`（大致位置）用于 2km 领域定位，`INTERNET` 仅用于系统 `Geocoder` 地名解析与你手动触发的 GitHub Releases 更新检查，`REQUEST_INSTALL_PACKAGES` 仅用于应用内下载更新包后调起系统安装器（详见 [docs/privacy-policy.md](docs/privacy-policy.md)）。卸载应用会丢失本机数据，请不要把此原型作为唯一的长期重要资料存储。
