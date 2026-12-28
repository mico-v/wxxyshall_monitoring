# Android 客户端

本地优先的 Android 客户端，宿舍数据直接调用学校接口完成登录、宿舍余额采集、用电分析、历史明细、原生通知、订单查询和校园卡充值，不依赖本项目的 Go 服务。版本更新与匿名分析上传只在用户操作时访问 `wxxyshall.mioc.cc` 官方端点。

- 当前客户端版本：`0.7.1`（`versionCode 11`）
- 项目仓库：[mico-v/wxxyshall_monitoring](https://github.com/mico-v/wxxyshall_monitoring)
- 开发进度与验收记录：[`docs/ANDROID_CLIENT_PROGRESS.md`](../docs/ANDROID_CLIENT_PROGRESS.md)
- 工作区环境安装与诊断优化记录：[`docs/ANDROID_DEV_ENV.md`](../docs/ANDROID_DEV_ENV.md)
- Material 3 设计与重构说明：[`docs/ANDROID_M3_REDESIGN_2026-12-06.md`](../docs/ANDROID_M3_REDESIGN_2026-12-06.md)
- 校园卡只读余额与账单模块说明：[`docs/ANDROID_CAMPUS_CARD_2026-12-17.md`](../docs/ANDROID_CAMPUS_CARD_2026-12-17.md)

## 核心特性

- **多账号管理、双模式登录与跨端凭证共享**：支持保存与快速切换多个 Keystore AES-GCM 加密的学校账号（自动切换对应订单与校园卡缓存）；支持密码登录与导入 Go Web 服务端 `token.json` / 浏览器 Cookie / Bearer Token，并可导出凭证共享会话不互踢。
- **自适应首页与单宿舍专属配色**：多宿舍时首页以双列卡片或单列列表展示精简宿舍卡（末位为「添加宿舍」卡片），消除首页与详情页重复；仅配置一间宿舍时直接进入详情页。每个宿舍均可独立设置专属配色，同步作用于首页卡片、详情页与桌面小组件。
- **原生桌面小组件（AppWidget）**：直接读取本地 Room 最新读数、续航预测与宿舍专属配色（零额外网络请求，不申请 `SCHEDULE_EXACT_ALARM` 高频唤醒），支持主屏幕放置多个小组件分别绑定不同宿舍、点击深链复用 `singleTop` 主界面直达详情、点击 `↻` 触发 `WorkManager` 限流采集，并满足 WCAG `4.5:1` 对比度。
- **跨断档守恒统计与 EWMA 续航预测**：基于本地 Room 读数跨 7 天断档守恒累计能耗与充值、按本地零点拆分每日消耗列表（支持配置展示 7/14/30/60 天），并采用 14 日指数衰减加权（EWMA 半衰期 3.5 天）消除首日残缺稀释；功率指标仅基于 ≤24h 区间计算，确保昼夜与峰值功率不失真。
- **可交互图表与长历史明细**：余额预测曲线与每日能耗柱状图支持点按查看单点/单日详情；历史明细页采用 Paging 3 分页与固定表头，支持展开全部学校原始字段、复制与 CSV 导出。
- **订单与校园卡充值**：按账号本地缓存订单以便秒开展示，支持已支付/待支付切换、宿舍与时间筛选、待支付取消、随机数字安全键盘、可选生物识别验证，以及充值页非阻塞的校园卡余额与卡状态提示。
- **校园卡只读账单（「校园卡」底栏）**：无需额外登录或学校 H5，直接复用现有 `synjones-auth` 会话串行查询一卡通可用总余额、月度收支指标、每日消费柱状图、消费构成比例条、商户关键字搜索与显式分页流水。
- **分层设置、颜色轮盘、预测评估诊断与安全更新**：设置采用去重后的清晰列表进入二级子界面（账号 / 外观 / 配置 / 安全 / 调试，底部独立「关于与项目信息」）；支持 Android 12+ 壁纸动态取色、OLED 纯黑暗色及弹出式颜色轮盘（含实时预览与 HEX 输入）；Debug 诊断按页面独立统计帧耗时并支持可选「记录读数与预测评估数据」模式（内置 4 种预测算法滚动回测并随 ZIP 导出匿名序列，手动确认后可上传至 Cloudflare R2）；更新器优先查询 `wxxyshall.mioc.cc`，不可用时回退 GitHub Releases，下载后核验 SHA-256 与签名证书。

校园卡余额、月度汇总、消费分类、交易流水、学校服务目录以及无需再次登录的接口
fixture 见
[`docs/SCHOOL_PORTAL_ANDROID_HANDOFF.md`](../docs/SCHOOL_PORTAL_ANDROID_HANDOFF.md)。

## 环境与构建

### 依赖要求

- JDK 17（如 Eclipse Temurin 17）
- Android SDK Platform 35（`platforms;android-35`）
- Android Build Tools 35.0.0（`build-tools;35.0.0`）
- Android 8.0（API 26）及以上设备

本工程通过 Gradle Wrapper 固定 Gradle `8.14.4`；`.toolchains/`、`local.properties` 和签名文件均已被 Git 忽略。若在已配置工作区内开发，可直接加载本地工具链（完整配置见 [`docs/ANDROID_DEV_ENV.md`](../docs/ANDROID_DEV_ENV.md)）：

```bash
source .toolchains/env.sh
cd android
./gradlew --offline --no-daemon testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest
```

通用环境构建方式：

```bash
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/opt/android-sdk
export PATH="$ANDROID_HOME/platform-tools:$PATH"
cd android
./gradlew testDebugUnitTest lintDebug assembleDebug
```

Debug 包使用独立包名 `com.micov.wxxyshall.debug`，与正式版 `com.micov.wxxyshall` 并存、数据隔离，避免调试覆盖正式账号。

> 注意：运行 `connectedDebugAndroidTest` 会重装/重置 **Debug 包**，不要在 Debug 包保存需要保留的真实登录数据。

Debug APK 输出路径与安装：

```bash
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
```

如需通过本地代理下载 Gradle 依赖：

```bash
JAVA_TOOL_OPTIONS='-Dhttp.proxyHost=127.0.0.1 -Dhttp.proxyPort=7890 -Dhttps.proxyHost=127.0.0.1 -Dhttps.proxyPort=7890' \
  ./gradlew assembleDebug
```

## 正式签名与 Release 构建

Release 构建启用 R8 代码优化、资源压缩和图标裁剪（约 2.6 MB），图标支持 Android 13+ Themed App Icon。

本地优先使用被 Git 忽略的 `android/keystore.properties`：

```properties
storeFile=/absolute/path/to/wxxyshall-release.jks
storePassword=...
keyAlias=wxxyshall
keyPassword=...
```

也可改用环境变量（优先于属性文件）：

```bash
export ANDROID_KEYSTORE_FILE=/secure/path/wxxyshall-release.jks
export ANDROID_KEYSTORE_PASSWORD='...'
export ANDROID_KEY_ALIAS='...'
export ANDROID_KEY_PASSWORD='...'
./gradlew assembleRelease
```

验证 Release APK 签名：

```bash
"$ANDROID_HOME/build-tools/35.0.0/apksigner" verify --verbose --print-certs \
  app/build/outputs/apk/release/app-release.apk
```

GitHub Actions Tag 发布使用 Secrets：`ANDROID_KEYSTORE_BASE64`、`ANDROID_KEYSTORE_PASSWORD`、`ANDROID_KEY_ALIAS`、`ANDROID_KEY_PASSWORD`（通过 `base64 -w0 wxxyshall-release.jks` 生成）。签名 keystore 代表应用升级身份，请务必离线妥善备份。

## 运行与安全边界

- **后台周期**：WorkManager 周期任务最短 15 分钟，受 Doze、厂商省电策略影响，非精确定时器。
- **单设备会话**：学校对同一账号只保留一个设备会话；Android 登录会使其他设备或 Go 服务端上的旧会话失效。
- **凭证安全**：明文密码不落盘；学校 Token 使用 Android Keystore AES-GCM 加密；充值页禁止截屏，可开启生物识别/设备凭据确认。
- **支付防重发**：校园卡支付请求永不自动重试；网络异常时显示“支付结果待确认”，需先核对订单与宿舍余额。
- **网关抗雪崩**：学校缴费网关返回 504 等不可用错误时，会话建立启用短时冷却窗口，避免并发请求和多宿舍轮询长时间阻塞。

## 数据库与无账号回归

Room 从 v1 无损迁移到 v2，保留全部宿舍与读数，不使用 destructive migration。运行无账号、无设备、无网络回归校验：

```bash
python3 android/tools/check_database_sql.py
```

该脚本直接执行已提交 Room schema、迁移语句与 DAO SQL，验证超过 10,000 条历史、同秒读数、完整 keyset 分页导出和旧支付记录隔离。

## 缓存与页面交互

详细边界见 [`docs/ANDROID_UX_CACHE_2026-12-04.md`](../docs/ANDROID_UX_CACHE_2026-12-04.md)：

- 学校订单按账号本地缓存用于秒开展示，后台校验合并已支付历史、同步待支付列表；校园卡脱敏余额与近 6 个月账单摘要/首页默认流水同样按 `SHA-256(sno)` 本地缓存；退出登录清理当前账号全部缓存。缓存不用于支付防重判断，不存密码/Token/完整卡号/`remark`/支付键盘。
- 校区/楼栋/房间选项按需加载，非空缓存 24 小时，支持手动刷新。
- 主导航（总览 / 订单 / 校园卡 / 设置）支持连续横向滑动与宽屏 `NavigationRail` 自适应布局；用电分析在后台线程计算，长列表均采用按需虚拟化渲染。

## 真机 Debug 诊断报告

进入 **设置 → 调试 → Debug 诊断模式** 开启，重现问题后点击 **导出诊断报告 ZIP**。

- 日志仅存本机，最多 `4 × 1 MiB` 循环覆盖；导出 ZIP 最多保留最近 3 份，不自动上传。
- 记录脱敏操作、HTTP 端点/状态码/耗时、异常堆栈符号、后台采集结果、Activity 首帧绘制耗时及前台每 30 秒内存/CPU/帧耗时。
- 不读取系统 Logcat，不记录账号、密码、Token、宿舍/订单编号、请求头/正文或支付键盘数据。
- 开启“记录读数与预测评估数据”后，可在同一页面手动确认上传匿名分析包；上传内容仅含匿名宿舍槽位读数序列、预测回测、应用版本/导出时间/隐私说明，不含诊断日志或设备信息。服务端契约见 [`cloudflare/README.md`](../cloudflare/README.md)。
- Release 堆栈还原需保留对应版本的 `app/build/outputs/mapping/release/mapping.txt`。
