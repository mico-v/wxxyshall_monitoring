# v0.5.3 — Android 性能与交互图表优化、信息页及独立 CD 流水线

Android 客户端版本：**0.4.1（versionCode 6）**。

本轮聚焦 Android 客户端性能优化、真实数据多维分析、可点按/拖动图表交互、应用信息页以及 GitHub Actions 按组件分离构建发布。Go 服务端与 React 前端业务未改动，因此本版本仅编译并发布 Android APK。

## 诊断日志优化与性能提升

基于实机 4 天诊断日志（`diagnostics-3313861253096691695.zip`，386 条事件）针对性修复：

- **上游 504 抗雪崩**：`SchoolChargeClient` 会话建立调整为最多 2 次尝试并加入 15 秒失败冷却窗口，避免并发订单查询与多目标采集在学校网关 504 时级联阻塞（最长曾达 76.8s）。
- **启动与热恢复提速**：`AppContainer` 改为按需 `lazy` 初始化；`AppViewModel` 本地显示缓存读取移至 `Dispatchers.IO`；`ReadingDao.observeLatest()` 改为轻量字段投影，跳过大体积 JSON 列。
- **后台分析与列表虚拟化**：`UsageAnalytics.summarize()` 由 `O(D×N)` 重构为 `O(N)` 并在 `Dispatchers.Default` 流式计算；订单列表与宿舍详情最近读数改为 `LazyColumn` 真正虚拟化渲染；历史明细表移除折叠行逐项 `animateContentSize()`。
- **首帧诊断修正**：`ui.first_draw` 新增 `since_activity_create_ms`，准确反映页面创建到首帧绘制耗时。

## 数据展示、图表交互与信息页

- **更全面的真实数据分析**：新增昨日耗电对比、近 7 日累计/日均、昼间（06:00–22:00）与夜间（22:00–06:00）平均功率、区间峰值功率、峰谷日耗、充值周期汇总，以及预计触及低余额警戒线天数与日期；宿舍详情补充每日能耗柱状图和最新电表原始字段。
- **双图表点按与左右跟手拖动**：
  - 余额预测曲线与每日能耗柱状图支持点按及水平跟手滑动实时查看单点/单日详情（余额曲线支持滑入虚线预测区间查看未来某日预计余量），带固定高度信息条与触觉反馈；
  - 选中态仅在 `onDrawBehind` 读取，拖动过程中零路径重建，且不误触外层页面切换或干扰纵向滚动。
- **新增「关于与项目信息」页**：展示版本号、构建号、纯本地架构说明与当前设备环境，支持一键跳转或复制 `@mico-v` GitHub 主页、项目仓库、Releases 与 Issues 链接。
- **文档与 CD 流水线优化**：
  - 将原单一 `release.yml` 拆分为 `release-go.yml` 与 `release-android.yml` 两条独立 CD 流水线，仅在对应组件代码有改动时构建发布；
  - 重构项目 `README.md` 与 `android/README.md`，新增 `docs/ANDROID_DEV_ENV.md` 记录工作区自包含环境配置。

## 安装与升级

- 使用 **`elec-android-v0.5.3.apk`** 直接覆盖安装正式版；包名和签名身份与旧版一致，`versionCode` 从 5 升至 6，无需卸载，保留本地宿舍配置与历史读数。
- Room 数据库结构保持 v2，无破坏性变更。
