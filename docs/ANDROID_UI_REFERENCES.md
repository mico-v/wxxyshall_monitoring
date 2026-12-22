# Android 数据列表、小组件与交互 UI 参考

更新时间：2026-12-22

## 参考项目

### Hanyu-lianjiang/dian-android

- 仓库：https://github.com/Hanyu-lianjiang/dian-android
- 用途：同类高校宿舍电费 Android 客户端的桌面小组件配色、GitHub Release 应用内更新校验与个性化主题细节参考。
- 采纳并按纯本地架构改造：
  - **原生桌面小组件（Room 驱动）**：借鉴 `RemoteViews` 状态胶囊与重着色机制，使用 WCAG `4.5:1` 相对亮度交界点二分混色保证任意自选主题色下的可读性，并提供离屏 `RemoteViews.apply` + `reapply` 对比度自动化插桩校验；改为直接读取本地 Room 读数与 `UsageAnalytics` 续航预测，手动刷新委托给 `WorkManager` + `RequestPacer`，支持多小组件独立绑定不同宿舍与深链直达。
  - **GitHub Releases 安全检查更新**：借鉴 HTTPS GitHub 主机与逐跳重定向白名单、流式 `SHA-256` 完整性校验、安装前 APK 包名 + 签名证书 SHA-256 指纹 + `versionCode` 单调递增三重校验，并在 CI 发布流水线自动生成 `update-android.json`（同时向后兼容 `SHA256SUMS-android-*.txt`）。
  - **主题调色盘与小屏/大字号适配**：支持 Android 12+ Material You 壁纸动态取色、OLED 纯黑深色背景、轻量级零依赖 HSL 种子调色盘（翠绿/雾蓝/鸢尾/蔷薇/麦芽 + 6 位自选 HEX）、`< 300dp` 或 `fontScale > 1.25x` 自动纵向堆叠的 `AdaptiveDialogActions`，以及超过 8 项时支持即时关键字检索的校区/楼栋/房间选择弹窗。
- 未引入：
  - 不引入 `SCHEDULE_EXACT_ALARM` 每 5 分钟后台精确闹钟轮询（避免耗电、系统权限限制与学校网关限流风险）。
  - 不引入第三方 `miuix` UI 框架依赖（保持标准 Jetpack Compose Material 3 与约 2.6 MB 轻量 R8 体积）。
  - 不引入 AGSL 液态玻璃悬浮底栏（保持清晰稳定的标准 Material 3 导航栏与宽屏 `NavigationRail`）。

### Android Compose Samples

- 仓库：https://github.com/android/compose-samples
- 用途：官方 Compose 组件、列表、状态管理和 Material 3 示例。
- 采纳：稳定 item key、状态提升、Lazy 列表、Material 3 交互组件。
- 未直接复用：示例工程包含较多演示代码，不适合直接嵌入业务应用。

### Now in Android

- 仓库：https://github.com/android/nowinandroid
- 用途：官方维护的完整 Compose 应用，展示现代 Android 架构和响应式 UI。
- 采纳：不可变 UI 状态、`collectAsStateWithLifecycle`、分页与本地数据结合、加载/错误/空状态分离。
- 未直接复用：其多模块、Hilt 和同步架构超出当前单模块纯本地应用所需范围。

### Jetpack Compose Tables / BeeTablesCompose

- 仓库：https://github.com/Breens-Mbaka/Jetpack-Compose-Tables
- 用途：Compose 表格视觉样式参考。
- 采纳：表头、分隔线、交替行背景、行内紧凑信息层级。
- 未引入依赖：该库通过 JitPack 分发，表格本体没有直接集成 Paging 3；引入会增加发布链路和 R8 规则成本。

### ComposeDataTable

- 仓库：https://github.com/hashlin/ComposeDataTable
- 用途：基础 Compose 表格布局参考。
- 采纳：固定列、表头和行内容组织方式。
- 未引入依赖：本项目的筛选、分页、展开详情和 CSV 分享需要业务定制，自建组件更可控。

### Android Lazy Layouts 与 Paging

- Compose 列表文档：https://developer.android.com/develop/ui/compose/lists
- Paging 文档：https://developer.android.com/topic/libraries/architecture/paging
- 采纳：
  - `LazyColumn` 使用稳定 key。
  - Paging item 使用数据库主键作为 key。
  - Paging item 设置统一 `contentType`。
  - 固定表格表头使用 `stickyHeader`。
  - Room `PagingSource` 按页读取，避免一次加载全部历史。
  - 加载中、空数据、错误和追加加载分别显示。

### Material 3 Filtering 与 Adaptive Icons

- 文档：https://developer.android.com/develop/ui/compose/components/filter-chips
- 文档：https://developer.android.com/develop/ui/views/launch/icon_design_adaptive
- 采纳：
  - 订单状态、宿舍和时间条件使用 FilterChip，避免筛选入口不可发现。
  - 待支付订单操作进入详情页二次确认，列表页保持高密度扫描。
  - Android 13+ 自适应图标提供独立 monochrome 图层，由系统主题自动着色。
  - 列表加载使用顶部线性进度条，保留已有缓存内容，避免大尺寸圆环造成页面跳动。

## 当前数据表采用的设计

- 默认展示最近 7 天，可切换 1、3、7、30、90 天和全部。
- 支持最新在前、最早在前排序。
- 顶部展示记录数、最低余额、最高余额和最近采集时间。
- 固定表头展示时间、余额、总用电量和较上次变化。
- 行点击展开学校返回的全部动态指标。
- 展开行支持复制到剪贴板。
- 支持通过系统分享面板导出 CSV。
- 订单列表同样保留已有缓存内容，使用顶部进度条表达刷新状态。
- 订单筛选项来自当前学校返回的数据，没有宿舍订单时不展示无效筛选项。
- 订单详情使用可换行的标签/值列布局，长摘要不会覆盖字段名。
- Room Paging 3 每页 50 条，首次加载 100 条，预取距离 20。
- 导出最多读取 10,000 条，使用 UTF-8 文本分享。

## 性能原则

- 不把完整历史读入 Compose 状态。
- 数据库查询在 Room/Paging 层完成筛选和排序。
- 列表 item 使用稳定 key，减少排序和刷新时的错误复用。
- 数据表不使用每行 Card，减少阴影和图层开销。
- 行展开使用 `animateContentSize`，排序和筛选不播放重型转场。
- 筛选条件变化时创建新的 Pager，并保留页面级滚动状态。
