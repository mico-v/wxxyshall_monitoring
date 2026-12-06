# Android 客户端

纯本地 Android 客户端，直接调用学校接口完成登录、宿舍余额采集、历史记录、原生通知、订单查询和校园卡充值，不依赖本项目的 Go 服务。

当前客户端版本为 `0.4.0`（`versionCode 5`），随项目 `v0.5.2` 发布。

开发进度、验收结果、签名 key 状态和已知风险见
[`docs/ANDROID_CLIENT_PROGRESS.md`](../docs/ANDROID_CLIENT_PROGRESS.md)。

数据表和列表性能所参考的 Android 项目见
[`docs/ANDROID_UI_REFERENCES.md`](../docs/ANDROID_UI_REFERENCES.md)。

## 环境

- JDK 17
- Android SDK Platform 35
- Android Build Tools 35.0.0
- Android 8.0（API 26）或更高版本的设备

本工程通过 Gradle Wrapper 固定 Gradle 8.14.4。`local.properties` 和签名文件已被 Git 忽略。

Debug 使用独立包名 `com.micov.wxxyshall.debug`，与正式版分别安装、分别保存数据，避免调试或设备测试覆盖正式账号。两个包的本地数据不会自动互通。

注意：运行 `connectedDebugAndroidTest` 仍会重装/重置 **Debug 包**，不要在 Debug 包保存需要保留的真实登录数据。正式版包名不变。

2026-12-04 审计修复、数据库升级和验证边界见 [`docs/ANDROID_OPTIMIZATION_2026-12-04.md`](../docs/ANDROID_OPTIMIZATION_2026-12-04.md)。

2026-12-06 Material 3 UI/UX 重构、真实读数分析和诊断日志优化见
[`docs/ANDROID_M3_REDESIGN_2026-12-06.md`](../docs/ANDROID_M3_REDESIGN_2026-12-06.md)。

```bash
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/opt/android-sdk
export PATH="$ANDROID_HOME/platform-tools:$PATH"
cd android
./gradlew testDebugUnitTest lintDebug assembleDebug
```

Debug APK 位于：

```text
app/build/outputs/apk/debug/app-debug.apk
```

Release 构建启用 R8、资源压缩和图标裁剪，当前约 2.6 MB（以构建产物为准）。应用图标包含
Android 13+ Themed App Icon 所需的 monochrome 资源。

安装到通过 ADB 连接的设备：

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

如需通过本地代理下载 Gradle 依赖：

```bash
JAVA_TOOL_OPTIONS='-Dhttp.proxyHost=127.0.0.1 -Dhttp.proxyPort=7890 -Dhttps.proxyHost=127.0.0.1 -Dhttps.proxyPort=7890' \
  ./gradlew assembleDebug
```

## 正式签名

本地优先使用被 Git 忽略的 `android/keystore.properties`：

```properties
storeFile=/absolute/path/to/wxxyshall-release.jks
storePassword=...
keyAlias=wxxyshall
keyPassword=...
```

也可以改用以下四个环境变量；环境变量优先于属性文件：

```text
ANDROID_KEYSTORE_FILE
ANDROID_KEYSTORE_PASSWORD
ANDROID_KEY_ALIAS
ANDROID_KEY_PASSWORD
```

签名私钥和 `keystore.properties` 不得提交到仓库：

```bash
export ANDROID_KEYSTORE_FILE=/secure/path/wxxyshall-release.jks
export ANDROID_KEYSTORE_PASSWORD='...'
export ANDROID_KEY_ALIAS='...'
export ANDROID_KEY_PASSWORD='...'
./gradlew assembleRelease
```

Release APK 位于：

```text
app/build/outputs/apk/release/app-release.apk
```

验证签名：

```bash
"$ANDROID_HOME/build-tools/35.0.0/apksigner" verify --verbose --print-certs \
  app/build/outputs/apk/release/app-release.apk
```

GitHub Actions 的 tag 发布使用以下 Secrets：

```text
ANDROID_KEYSTORE_BASE64
ANDROID_KEYSTORE_PASSWORD
ANDROID_KEY_ALIAS
ANDROID_KEY_PASSWORD
```

Keystore 转 Base64：

```bash
base64 -w0 /secure/path/wxxyshall-release.jks > wxxyshall-release.jks.b64
```

keystore 是应用升级身份，必须离线备份，并确认 GitHub Release 后续始终使用同一份 key。

## 运行约束

- Android WorkManager 周期任务最短为 15 分钟，并受 Doze、厂商省电策略和强制停止影响；它不是精确定时器。
- 学校同一账号只保留一个设备会话。Android 登录会使其他设备或服务器上的旧会话失效。
- 明文学校密码不落盘。学校 token 使用 Android Keystore 加密；充值页禁止截屏，进入和最终支付前要求生物识别或设备凭据。
- 校园卡支付请求不会自动重试。网络异常时应用会显示“支付结果待确认”，必须先查询学校订单和宿舍余额。

## 数据库与无账号回归

Room 从 v1 无损迁移到 v2。升级保留宿舍和读数，不使用 destructive migration。
旧支付记录缺少账号归属，迁移后隔离保留，不能自动归给下一个登录账号；请通过学校官方渠道处理旧交易。

```bash
python3 tools/check_database_sql.py
```

该脚本直接执行已提交 Room schema、迁移和 DAO 查询，验证超过 10000 条历史、同秒读数、完整分页导出和迁移后的账号隔离；不需要设备、账号或网络。

支付结果未知时不会自动重发或按键盘有效期删除。创建订单响应丢失时可在充值页核对、自动匹配或填入学校订单号；只接受房间、金额、收费项目和创建时间均匹配的订单。无法确认时保留记录并阻止重复创建。

## 缓存与页面交互

实现与回归边界见 [`docs/ANDROID_UX_CACHE_2026-12-04.md`](../docs/ANDROID_UX_CACHE_2026-12-04.md)。

- 学校订单按账号保存本地展示缓存。重启后先显示已有记录，进入订单页时后台校验；已支付记录按订单号合并、更新并去重，保留旧历史。待支付列表以学校本次响应为准，移除不再存在的项目，避免累积失效订单。学校接口仍是列表请求，不假设支持服务端增量 API。
- 本地订单缓存仅供展示，不作为支付或重复创建订单的判断依据；退出登录时清理当前账号缓存。缓存不保存密码、Token 或支付键盘数据。
- 编辑宿舍直接显示已保存配置；校区、楼栋、房间选项仅在展开对应选择框时按需获取。非空选项缓存有效期 24 小时，选择框内“刷新选项”可绕过本地与内存缓存。
- 宿舍详情复用本地读数流，返回详情时保留上次结果，由数据库继续更新，不因页面重建先清空显示。
- 总览、订单、设置使用连续横向分页，拖动到两页之间时可同时看到相邻页面；点击跨页标签会连续经过中间页。设置先显示账号卡，再按外观、配置、安全、调试分类，宽屏自适应分栏。

## 真机 Debug 诊断报告

设置 → **调试** → **Debug 诊断模式** → 确认开启。重现问题后点击 **导出诊断报告 ZIP**，在 Android 分享面板保存或发送。
开关与构建类型无关，正式 Release 也可使用；关闭后停止记录，已记录内容可继续导出或清除。

- 本机 JSONL 日志最多 **4 × 1 MiB**，超过后覆盖最旧记录；导出 ZIP 缓存最多保留最近 3 份。请在问题发生后及时导出。
- 记录脱敏操作、HTTP 方法/固定端点/状态码/耗时/响应大小、错误类型和堆栈符号、采集结果、前台 CPU/内存和帧耗时。
- 不抓取系统 Logcat，不记录账号、密码、Token、房间/订单编号、请求头/正文、支付按键或学校响应正文；不自动上传。
- ZIP 包含 `summary.json`、`events-*.jsonl`、指标说明；含机型/系统/版本和时间，分享前可自行检查。
- 帧和 CPU 是低成本诊断估计，不是跑分或准确的耗电归因。Debug 构建性能不等同于 R8 Release。
- 发报告时请附测试起止时间、异常发生时间、机型/系统、网络状态、操作步骤、是否锁屏/省电/后台，以及期望与实际现象。

Release 异常堆栈还需要对应构建的 `app/build/outputs/mapping/release/mapping.txt`，请随发布私下留存，CI 会额外保留映射 artifact。
