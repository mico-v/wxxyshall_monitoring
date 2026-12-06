# Android Material 3 UI/UX 重构

更新时间：2026-12-06

Android 版本：`0.4.0`（`versionCode 5`）

## 设计范围

参考 `wxxyshall_android_m3_redesign` 的信息层级，按本项目真实数据和既有安全边界重写：

- 总览：宿舍切换、状态主卡、充值/历史快捷入口、真实用电指标、余额预测、每日能耗和最近采样。
- 宿舍详情：状态总览、时间范围、余额预测、采样与累计读数、最近记录、编辑和删除。
- 历史明细：范围/排序筛选、汇总、固定表头、展开全部学校字段、复制和 CSV 导出。
- 订单：缓存状态、已支付/待支付切换、时间与宿舍筛选、紧凑订单行和详情。
- 设置：账号优先，外观/配置/安全/调试分类，通知、身份验证、最近读数和诊断。
- 登录、添加/编辑宿舍、校园卡充值和诊断页统一为同一套 Material 3 组件与响应式布局。

## 真实数据边界

新增 `UsageAnalytics`，从相邻读数按 Go 服务相同的规则推算：

```text
区间消耗 = delta 电表总用电量 - delta 剩余电量
区间充值 = max(0, delta 电表总用电量)
区间功率 = 区间消耗 × 3600 / 区间秒数
```

以下区间不参与推算：

- 距上一条少于 5 分钟；
- 距上一条超过 24 小时；
- 缺余额或总用电量；
- 总用电量回退或结果不是有限数。

近 14 日有有效区间的自然日用于日均耗电和预计耗尽时间。没有足够数据时显示“暂无”或“积累更多读数”，不使用演示数据。

## 诊断日志结论

分析报告：

```text
app_version: 0.3.1
device: Pixel 7 Pro
events: 638
network.finished: 93
collection: 78 started / 78 finished
ui.screen: 143
app.started: 11
operation.failed: 1
collection.target_failed: 2
```

- 无崩溃、ANR、冻结帧和诊断队列丢弃。
- 快速页面切换导致订单请求启动后取消。
- 三个主页面常驻预组合使快速切页时堆内存和 PSS 冲高。
- 学校 `getThirdData`、`toAppitem` 和个人订单接口出现间歇 504；最慢订单查询约 45.9 秒后返回 `UNAVAILABLE`。

## 已优化

- `MainTabPager` 移除 `beyondViewportPageCount = 1`，空闲时只保留当前页；拖动时相邻页仍可见，设备测试已验证。
- 订单页进入后等待 300ms，规避跨页路过触发请求；真正停留、状态切换、刷新和返回前台仍会加载。
- 订单加载失败时不再渲染空白占位面板。
- 总览只保留当前选中宿舍的可视化数据流；未选中的宿舍只读取轻量最新记录。

## 验证记录

```bash
JAVA_HOME="$PWD/.toolchains/jdk17/usr/lib/jvm/java-17-openjdk" \
ANDROID_HOME=/opt/android-sdk \
./android/gradlew -p android --offline --no-daemon \
  testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest \
  connectedDebugAndroidTest
```

结果：

- JVM 单测 68 项通过。
- API 35 设备测试 13 项通过。
- Lint、Debug APK、设备测试 APK 通过。
- 手机 1080×2340、宽屏 1920×1200 均检查亮色和暗色。
- 登录、手机/宽屏总览、图表、历史表、设置、订单空态、编辑宿舍和充值安全页手工检查。

## 剩余风险

- 学校接口晚间 504 仍可能影响首次订单查询和后台采集；客户端不缓存失败结果，也不自动重放支付。
- 没有使用真实账号执行本轮登录、充值或最终扣款。
- 长时间 Doze、厂商省电、真实校园网和 15 分钟后台周期仍需设备实测。
