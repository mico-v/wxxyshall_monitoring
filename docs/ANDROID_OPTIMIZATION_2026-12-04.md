# Android 审计修复与实测指南（2026-12-04）

## 范围与结论边界

本轮对 `android/` 的 Kotlin/Compose 独立客户端实施修复，不把 Android 改成 Go 服务的壳，不更换学校登录流程，不自动发起真实支付，也不升级无关依赖。Go 服务与 React 前端的业务代码未改动。

已经落实的是代码层面的安全、网络、数据规模、后台状态与可用性改进，并增加可导出的实测诊断。**自动化通过不代表真实校园网、全部 Android 机型、厂商后台策略、耗电或支付已验收。** 仍需下文真机测试。

## 实施清单

| 方面 | 已落实的行为 | 关键位置 |
| --- | --- | --- |
| 请求取消与内存 | OkHttp 异步调用响应协程取消；读取正文前限制响应大小；整次操作截止时间；关闭响应 | `data/remote/HttpSupport.kt` |
| 重试与节流 | 查询有限退避与抖动、受总截止时间约束的 Retry-After；共享单调时钟节流器；支付、创建与取消不自动重放 | `SchoolChargeClient.kt`、`SchoolLoginClient.kt`、`RequestPacer.kt` |
| 重定向与会话 | 同源比较包含端口；写操作不跟随跳转；收费站 Cookie 独立失效时只重新建立一次查询会话；不把维护 HTML 当作 OAuth 失效 | `SchoolChargeClient.kt` |
| 会话并发 | 加密会话 Flow 驱动 UI；旧请求只能撤销自己使用的 Token，不能清除后登录的新会话；切换账号清空敏感内存状态 | `SecureSessionStore.kt`、`AppViewModel.kt` |
| 充值一致性 | 创建前持久化本地未确认标记；提交前持久化状态；写操作串行；按账号、宿舍层级、订单、金额和收费项目核验；凭据不重复使用 | `RechargeRepository.kt`、`PaymentPolicy.kt` |
| 不确定交易恢复 | 网络错误、取消、进程中断保留待核对状态；只查不重发；本地占位记录到真实订单为数据库事务替换；不能确认就阻止重复创建 | `RechargeRepository.kt`、`PendingPaymentRepository.kt` |
| 数据迁移 | Room v1→v2 保留目标与历史；旧付款记录缺少归属，隔离保留，不自动绑定给新账号 | `data/local/AppDatabase.kt`、`schemas/…/2.json` |
| 长历史 | 最近记录轻量投影；图表全选定区间 SQL 桶采样最多 500 点；最新记录含同秒稳定排序；CSV 快照上界、500 条 keyset 分批流式导出 | `Daos.kt`、`ReadingRepository.kt` |
| 文件分享 | CSV、诊断 ZIP 通过私有 FileProvider 分享，只开放 `cache/exports/` 并临时授予只读权限 | `AndroidManifest.xml`、`file_paths.xml` |
| 后台采集 | 失败目标保持到期；重试只收集到期目标；删除目标不被网络回包复活；写入使用最新配置；会话变化中止旧采集 | `collector/Collector.kt` |
| 提醒状态 | 通知权限或渠道关闭时不消费低余额提醒；余额恢复后重置低余额状态；登录失效提示只在实际送达后去重 | `notifications/` |
| 刷新可见性 | 显示排队、采集中、采集结果和过期数据；自动刷新按到期、手动刷新强制；订单缓存 60 秒并在恢复前台检查 | `DashboardScreen.kt`、`OrdersScreen.kt` |
| UI/UX | 小屏底栏/宽屏导航轨；内容最大宽度；三级选项失败可重试；键盘避让；窄屏/大字付款键盘三列；订单详情可按 ID 恢复、失败可重试 | `ui/` |
| 离线与权限 | 会话过期仍可只读查看本机历史；离线登录入口；通知权限说明避免重复打扰；充值离开/后台/超时清理临时键盘，并兼顾系统身份验证界面 | `AppViewModel.kt`、`AppNavigation.kt`、`RechargeScreen.kt` |
| 测试隔离与 CI | Debug 包名 `.debug` 不覆盖正式应用；SQL 大数据回归；API 26/35 模拟器 CI；正式构建 R8 映射单独保存 | `app/build.gradle.kts`、`.github/workflows/` |
| Debug 诊断 | 显式开关、脱敏事件、限额轮转、前台性能采样、崩溃符号、ZIP 分享与清除 | `diagnostics/`、`DiagnosticsCard.kt` |

### 交易恢复的保守边界

- `UNKNOWN`、`SUBMITTING`、`SUBMITTED` 不因键盘过期而被删除。
- 学校订单仍待支付时，不能据此证明之前提交没有成功，因此不自动解除不确定状态。
- 学校未识别的状态也不假定为取消或失败。
- 创建订单响应丢失：可尝试唯一匹配，或在界面填写学校订单号；同时校验账号、房间层级、金额、收费项目与本地创建时间窗口（前 1 分钟至后 5 分钟，学校时间按 Asia/Shanghai 解析）。
- 无法可靠核验的交易应通过学校官方渠道确认，不删除占位记录来绕过防重复付款保护。
- v1 旧记录没有账号归属，不能可靠自动恢复给当前账号，应通过学校官方渠道处理。

## Debug 诊断模式

### 使用步骤

1. 安装测试 APK。Debug 与正式包是不同应用，数据不互通，需要单独登录与配置；学校同账号多设备/多客户端登录可能使旧会话失效。
2. 设置 → **Debug 诊断模式** → 确认开启。这个运行时开关也存在于 Release，与 Debug 构建类型不同。
3. 正常使用、切换网络、浏览历史、锁屏等待后台采集。要测启动，可在开关已开启后退出再启动应用。
4. 问题出现后尽快回到设置，选择 **导出诊断报告 ZIP**，在系统分享面板保存或发送；不必为了导出保持诊断开启。
5. 测试完关闭开关。可清除本机日志和诊断 ZIP；已发送到其他应用的副本不会被撤回。

### 报告内容与保留窗口

- `summary.json`：报告格式、导出时间、应用版本/包名、系统 API、制造商/机型、开关状态、队列丢弃计数、存储错误与最近前台帧统计。
- `events-0.jsonl` 至 `events-3.jsonl`：JSONL 事件。`0` 为当前文件，编号越大越旧；单个文件内部按写入顺序。分析时按事件 `time_ms`/`elapsed_ms` 与启动事件区分进程会话。
- `README.txt`：指标说明和分享时应补充的信息。

事件包括页面模板、关键操作耗时/结果、HTTP 方法/固定白名单路径/状态/耗时/响应字节数、支付阶段变化、后台采集次数/结果、错误类型与最多 4 层原因的栈符号。**不是原始网络录包，也不是系统 Logcat 的全量副本。** 未知路径写为 `other`，不采集 URL query、动态标识符或请求/响应正文。

日志为 **4 × 1 MiB** 轮转，待写队列 512 条；过载时丢弃并计数，不反向阻塞业务。高频使用会覆盖旧记录，所以长时间测试建议每天或问题出现后导出，而不是期待几周后仍能获得全部历史。诊断 ZIP 在下次导出时清理过期缓存，最多保留最近 3 份；关闭开关不会自动删除已有日志。可在设置主动清除。

### 隐私与安全

不记录账号、密码、Token、Cookie/Authorization、宿舍/订单编号、金额、支付键盘映射/按键、请求体、学校响应体、任意异常消息或设备唯一 ID。异常只保留类型与栈符号，避免服务端错误正文或凭据随异常消息泄露。

记录仍包含设备型号、应用版本、事件时间与使用路径。请在分享前检查报告，按需要只私下提供。没有自动上传、系统全日志读取或额外权限；应用私有目录且禁用系统备份。导出时只对用户选定的接收应用授予文件读取能力。

### 性能指标的解释

- 前台约每 **30 秒**采样 Java 堆、堆上限、native heap、PSS、进程 CPU 使用率和电量环境信息；离开前台停止这些采样。后台 Worker 仍能记录业务与网络事件。
- CPU 以单核等价百分比计算，多核可超过 100%；不是整机 CPU 占比。
- FrameMetrics 汇总实际回调到的帧数、超预算数、超过 700ms 的帧、均值/最大耗时与直方图 P95 上界；高刷新率用显示帧预算，API 31+ 优先使用帧截止时间；回调丢弃数另计。
- 帧统计是前台窗口内累计值，不应把多个累计样本直接相加。P95 超过最后有限桶时为空，不假装有精确的 P95。
- 首次绘制记录为 Application 初始化之后的近似耗时，不包含完整进程创建耗时，且仅在创建 Activity 时已开启才记录。
- 电池百分比只是环境信息，**不是应用耗电归因**；没有系统 ANR/tombstone 全量采集或持续堆转储。
- 诊断会增加少量 CPU、磁盘和内存开销。Debug 构建开销也不同于 R8 Release。准确性能对比仍需同设备、同构建、同网络的对照与专门基准工具。
- Release 栈可能被 R8 混淆，需保留对应构建的 `app/build/outputs/mapping/release/mapping.txt` 才能完整还原；CI 映射 artifact 保留 90 天，长期版本应另行归档。

### 交回报告时附上

```text
测试开始/结束时间与时区：
异常发生时间：
APK 版本、Debug/Release、安装来源/构建日期：
机型、系统版本（厂商系统名）：
网络：校园 Wi-Fi / 移动数据 / VPN / 断网切换：
操作步骤、预期结果、实际结果：
是否锁屏、省电、关闭通知、强制停止过应用：
后台等待时长/是否漏采集或漏通知：
```

不要附学校密码、Token、支付密码、真实支付键盘或其他账号凭据。

## 回归与交付状态

本机环境：JDK 17.0.2、Android SDK/Build Tools 35；默认 JDK 27 不适用于本工程，所以构建显式选择 JDK 17。未改变项目 JDK 要求。

```bash
JAVA_HOME=/tmp/wxxyshall-jdk17 ANDROID_HOME=/opt/android-sdk \
  ./android/gradlew -p android --offline --no-daemon \
  testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest assembleRelease
python3 android/tools/check_database_sql.py
GOCACHE=/tmp/wxxyshall-go-cache go test ./...
GOCACHE=/tmp/wxxyshall-go-cache go vet ./...
GOCACHE=/tmp/wxxyshall-go-cache go build ./...
GOCACHE=/tmp/wxxyshall-go-cache go test -race ./...
git diff --check
```

- JVM：**55 项测试通过**，涵盖请求取消/大小/超时/不重放、收费 Cookie 恢复、会话相关支付隔离、未知状态恢复、流式 CSV、通知状态、日志脱敏/轮转/禁用零 Android 依赖等。
- Debug、Instrumentation APK 编译、R8 Release 构建通过；使用工作区已有签名配置的 Release APK 验签通过；没有更改或导出签名材料，也没有发布版本。是否与既有正式安装的签名一致，仍需发布时确认。
- Lint 任务通过，但并非所有检查器均有效：项目所用 Navigation 自带 custom lint 与当前 lint 引擎不兼容，其检查会跳过；还有图标资源配置与 Gradle 弃用等警告，不是“零警告”。本轮未为消除提示进行无关大版本依赖迁移。
- Python SQLite 回归通过：直接执行实际 schema、迁移和 DAO 查询，验证 v1→v2、遗留付款隔离、超过 10000 条读数、图表上限、同秒最新项与完整导出。
- Go test、vet、build 与 race 全部通过；未修改 Go/frontend 业务实现。
- **没有连接到设备或可运行的本地模拟器，因此没有执行 `connectedDebugAndroidTest`。** 已编译设备测试并新增 API 26/35 CI 任务；CI 是否实际通过须以后续运行结果为准。

### 仍需真机验收

- 小屏、横屏、平板、系统大字体与 TalkBack 全流程。
- 首次通知权限拒绝/稍后开启、单渠道关闭、低余额恢复后再次降低、每天提醒时区与省电行为。
- 锁屏/Doze/厂商限制、断网恢复、会话被其他设备踢出、切换账号、同时手动与后台采集。
- 历史长列表与图表真实滚动帧率、长期内存/耗电、长时间运行后的报告覆盖窗口。
- 指纹/设备凭据取消与返回、进后台/旋转/进程重建后的充值临时状态。
- 在学校测试许可与用户确认前提下核对真实接口字段、订单状态和必要的充值流程；任何不确定交易先核对学校记录，不能反复点支付测试。
- Debug `.debug` 包只能并行测试，不能代替正式包升级迁移验收；正式发布前使用原签名与提高 versionCode 的构建走一次真实升级验证。本轮发布提升 Android 至 0.3.0（versionCode 3），随项目 v0.5.0 发布；不更换签名，真实设备升级验收仍需完成。
