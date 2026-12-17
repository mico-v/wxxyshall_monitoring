# Android 校园卡只读余额与账单模块实现说明

更新时间：2026-12-17

本文记录依据 [`SCHOOL_PORTAL_ANDROID_HANDOFF.md`](SCHOOL_PORTAL_ANDROID_HANDOFF.md) 与 [`CAMPUS_CARD_SERVICES.md`](CAMPUS_CARD_SERVICES.md) 在 Android 客户端落地的只读校园卡模块。

## 一、功能范围与安全边界

- **主导航四栏布局**：底部导航栏与宽屏 `NavigationRail` 调整为 `总览 / 订单 / 校园卡 / 设置`，保持横向滑动切换与 300ms 驻留防抖加载。
- **严格只读边界**：仅调用以下 5 个只读 `GET` 接口：
  - `/berserker-app/ykt/tsm/queryCard`
  - `/berserker-search/statistics/turnover/count`
  - `/berserker-search/statistics/turnover/sum/user`
  - `/berserker-search/statistics/turnover`
  - `/berserker-search/search/personal/turnover`
- **禁止调用的高风险接口**：未实现、不触发任何校园卡充值、付款码、挂失/解冻、改密、绑卡、`idtypeQueryCard`、网费（`408`）或 `getAllApps`。
- **隐私与脱敏**：
  - 金额全程以 `Long`（分）计算与序列化，展示层格式化为 `¥xx.xx`，消除浮点误差。
  - 卡号在解析与落盘前双重执行尾号脱敏（仅保留 `**** 1234`），`remark`、`orderId`、`sno`、完整账号永不进入领域模型、本地缓存或诊断日志。
  - 诊断日志仅放行上述 5 条固定路径，自动剥离一切 URL 查询参数。

## 二、网络串行与容错策略

- [`SchoolCardClient`](../android/app/src/main/java/com/micov/wxxyshall/data/remote/SchoolCardClient.kt) 与登录、电费客户端共享同一个 `RequestPacer`，仅携带 `synjones-auth: bearer <token>` 与 `synAccessSource: h5`，无需建立 `charge` Cookie 会话。
- 加载顺序严格串行：`queryCard` → `turnover/count` → `turnover/sum/user` → `statistics/turnover`（先行渲染卡片与月度统计）→ `personal/turnover`（第 1 页流水）。
- 60 秒内存新鲜度窗口：切换月份时若卡片余额在 60 秒内已校验则跳过 `queryCard`；翻页、搜索或筛选仅请求 `personal/turnover`。
- 错误分级：
  - HTTP `401/403` 或响应体 `code` 为 `401/403/1001` 抛出 `SchoolException(AUTH)` 并清理失效会话。
  - HTTP `408/429/500/502/503/504` 与网络 `IOException` 最多退避重试 3 次（遵循 `Retry-After`，上限 90 秒），失败时归类为 `UNAVAILABLE`，保留已有脱敏缓存，绝不误判为登录过期。

## 三、UI/UX 与电费充值联动

- **一卡通概览卡**：展示脱敏卡号、卡状态徽标（正常 / 已挂失 / 已冻结 / 待缴欠费）、可用总余额（大号等宽数字 `tnum`）及卡内余额、未结算/圈存、电子账户明细。
- **月度分析**：支持上下月切换与一键「回到本月」；手机端 `2×2`、平板/横屏 `1×4` 响应式 `MetricTile`（本月支出、本月入账/净支出、日均消费、单日最高）；720dp 以上宽屏下每日消费柱状图与分类构成横向并排。
- **图表与分类联动筛选**：
  - `DailySpendingChart` 保持 34dp 固定高度信息条，横向滑动 60fps 预览单日金额并触发触觉反馈，点按柱体或信息条按钮一键按当日筛选流水。
  - 消费构成比例条支持点击按 `typeId` 联动筛选流水。
- **流水检索与显式分页**：支持商户关键字防抖搜索（`info`）、最新优先/金额从高到低切换（`sortFields=tranamt&sortType=desc`）、消费时段标签（早餐/午餐/晚餐/夜宵）、点按行内展开详情，以及每页 20 条的「上一页 / 下一页」显式分页（避免无限滚动打爆网关）。
- **电费充值页联动**：`RechargeScreen` 顶部展示非阻塞校园卡可用余额提示与手动刷新按钮；当输入金额高于卡可用余额或卡片挂失/冻结时给出温和提示，不阻断订单创建与核对流程。
- **按账号隔离缓存**：[`CampusCardCache`](../android/app/src/main/java/com/micov/wxxyshall/data/cache/CampusCardCache.kt) 以 `SHA-256(sno)` 命名缓存文件，原子写入并限制最多保留最近 6 个月摘要与首页默认流水（上限 2 MiB），退出登录立即清除。
