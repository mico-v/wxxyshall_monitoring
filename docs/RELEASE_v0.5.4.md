# v0.5.4 — 校园卡只读余额与月度账单模块（Android 0.5.0 & Web 个人入口）

Android 客户端版本：**0.5.0（versionCode 7）**。

本版本基于学校移动服务平台接口调研与脱敏 fixture，在 **Android 纯本地客户端** 与 **Go/Web 个人入口（`/user/card`）** 双端完整落地只读校园卡余额、月度统计、消费构成与交易流水查询能力。

## Android 客户端新增功能（v0.5.0）

- **主导航升级为四栏布局**：底部导航栏与宽屏 `NavigationRail` 扩展为 `总览 / 订单 / 校园卡 / 设置`，保持连续横向跟手滑动与 300ms 驻留防抖加载，内置轻量手绘信用卡矢量图标（无需引入 `material-icons-extended`）。
- **一卡通概览与月度多维统计**：
  - 直接复用现有 `synjones-auth` 会话串行请求，无需打开学校 H5 或建立 `charge` Cookie 会话；
  - 展示尾号脱敏卡号（`**** 1234`）、卡状态徽标（正常 / 已挂失 / 已冻结 / 待缴欠费）、可用总余额（大号等宽数字 `tnum`）及卡内余额、未结算/圈存、电子账户分项；
  - 支持月份前后切换与一键「回到本月」，自适应 `2×2`（手机）/ `1×4`（宽屏）`MetricTile` 展示本月支出、本月入账/净支出、日均消费与单日最高。
- **交互式图表与多维流水筛选**：
  - 新增 `DailySpendingChart` 每日消费柱状图，保留 34dp 固定高度信息条与日均虚线，支持左右跟手滑动触觉预览及点按一键按当日筛选流水；
  - 消费构成横向比例条支持点按按交易类型联动筛选（720dp 以上宽屏与柱状图左右双栏并排）；
  - 交易流水支持商户关键字防抖搜索（`info`）、最新优先/金额降序切换（`sortFields=tranamt&sortType=desc`）、消费时段标签（早餐/午餐/晚餐/夜宵）、点按行内展开详情与每页 20 条显式翻页。
- **宿舍购电充值页卡余额联动**：在 `RechargeScreen` 金额输入上方新增非阻塞校园卡参考余额条与手动刷新按钮，当输入金额高于卡可用余额或卡片处于挂失/冻结异常时给出温和提醒，不阻断订单创建与核对流程。
- **严格只读与隐私安全边界**：
  - 全程以 `Long`（分）计算并序列化，杜绝浮点精度漂移；
  - 仅调用 5 个只读 `GET` 接口并共享全局 `RequestPacer`，`remark`、`orderId`、`sno` 与完整卡号永不进入领域模型、本地缓存或诊断日志；
  - 新增 `CampusCardCache` 按 `SHA-256(sno)` 原子落盘最多 6 个月脱敏摘要与首页流水（上限 2 MiB），退出登录同步清除；HTTP `504` 等网关超时最多退避重试 3 次并保留本地缓存，仅 `401/403/1001` 判定会话失效。

## Go 服务端与 Web 个人入口（含 `bffdb85`）

- 新增 `internal/campuscard` 只读客户端与 `/api/user/card/overview`、`/api/user/card/transactions` 接口，以及前端 `/user/card` 校园卡账单页面。
- 新增 [`docs/SCHOOL_PORTAL_ANDROID_HANDOFF.md`](SCHOOL_PORTAL_ANDROID_HANDOFF.md)、[`docs/CAMPUS_CARD_SERVICES.md`](CAMPUS_CARD_SERVICES.md)、[`docs/ANDROID_CAMPUS_CARD_2026-12-17.md`](ANDROID_CAMPUS_CARD_2026-12-17.md) 与 `docs/fixtures/school-api/*.json` 脱敏回归样本。

## 安装与升级

- Android 用户使用 **`elec-android-v0.5.4.apk`** 直接覆盖安装正式版；包名和签名身份与旧版一致，`versionCode` 从 6 升至 7，无需卸载，完整保留本地宿舍配置、加密会话与历史读数。
- Room 数据库结构保持 v2，无破坏性变更。
