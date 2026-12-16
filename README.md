# DRIFT · 漂流待办

仅 Android 的本地优先 Todo 原型。Kotlin + Jetpack Compose + Room + Hilt，Android 8.0（API 26）起可用。

## 设计

主界面不是卡片清单：日期是横向坐标，分类是纵向领域，任务是轨迹上的信号。长按任务可以更换日期/分类，拖进明确完成区才完成。无日期任务有独立的「待安排」区域。

- **专注舱**：创建/编辑标题、备注、日期时间、分类、三级优先级；保存成功才关闭。
- **领域工作室**：默认工作/生活/学习，可新建、改名、换颜色与符号、删除。删除分类仅把任务移到未分类，不删除任务；删除的默认分类不会在重启后重生。
- **清晰视图**：提供与空间视图相同的任务筛选和操作，避免关键功能依赖拖拽。
- 搜索支持标题和备注；可切换未完成/已完成/全部，完成后可重新开启。删除任务先确认，返回主界面可撤销最近一次删除；撤销暂存只在当前进程内有效。
- 深色主题、中文系统字体与单宽日期、真实 Compose 文本及语义标签，不使用默认 Material 卡片/列表/日期选择器/浮动按钮。没有无限动画或持续物理模拟。

## 架构

```text
MainActivity / Compose UI
  ↓ 用户意图                 ↑ StateFlow<DriftState>
DriftViewModel + SavedStateHandle
  ↓ suspend API              ↑ Flow
DriftRepository
  ↓ Room transaction         ↑ Room observable queries
DriftDatabase (tasks / categories / initialization_state)
```

单模块按职责组织，避免为小型离线应用提前建立大量 Gradle 模块：

```text
app/src/main/java/com/drift/todo/
  domain/        不依赖 Android 的模型、筛选排序、业务验证
  data/          Room Entity/DAO/数据库/事务仓库
  presentation/  ViewModel、单向状态与事件、筛选状态恢复
  di/            Hilt 单例依赖注入
  ui/app/        应用编排、专注舱、领域编辑、时间编辑
  ui/field/      空间任务场、虚拟日期视口、惰性分类轨道、拖拽
  ui/theme/      统一色板与字体
```

任务与分类使用稳定 UUID。任务外键 `categoryId` 可为空，删除分类使用 `ON DELETE SET NULL`；默认分类与初始化标记在同一个事务写入。名称去空格后大小写不敏感唯一。日期以 epoch 毫秒持久化，按照设备时区显示；拖动日期保留原本时刻。状态保存在数据库，界面筛选与未提交编辑草稿通过 SavedStateHandle/rememberSaveable 恢复。

## 构建

需要 **JDK 17、Android SDK Platform 35 / Build Tools 35.0.0**。第一次构建需要下载 Gradle 8.9 与依赖。用 Android Studio 打开项目，设置 Gradle JDK 17，并让 IDE 生成自己的 `local.properties`。

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
# 有已启动的 Android 模拟器/已授权测试设备时：
.\gradlew.bat :app:connectedDebugAndroidTest
```

本次工作区提供隔离构建脚本，优先使用 `.tools/jdk17` 下的 JDK，临时文件和 Gradle 缓存都放在项目内部：

```powershell
.\build.cmd
.\build.cmd :app:connectedDebugAndroidTest
```

调试 APK：`app/build/outputs/apk/debug/app-debug.apk`。这是开发调试签名，不是应用商店发布包。

## 测试与边界

- JVM：标题/分类验证、搜索、组合筛选、优先级/日期/完成状态排序。
- Android 仪器测试：Room 分类唯一性、分类删除保留任务、默认分类仅初始化一次、完成恢复及 Compose 关键交互。
- `assembleDebugAndroidTest` 只编译设备测试，不等于已执行；真正执行以 `connectedDebugAndroidTest` 报告为准。

当前版本没有账号、后端、云同步、系统通知/闹钟提醒、循环任务、附件或导入导出。选定的时间是任务计划时间，**不会自动发送提醒**。界面保存为显式提交，未保存时退出会询问是否丢弃。大范围跨日期或不可见分类请在详情中修改，拖拽不自动跨屏滚动。无网络权限；卸载应用会丢失本机数据，请不要把此原型作为唯一的长期重要资料存储。
