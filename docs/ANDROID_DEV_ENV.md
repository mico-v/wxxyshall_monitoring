# Android 工作区开发环境配置记录

本文记录在本项目工作区（`/workspaces/wxxyshall_monitoring`）内自包含安装的 Android 开发与构建环境。所有工具链与缓存均位于已被 `.gitignore` 忽略的 `.toolchains/` 目录，不污染 Git 仓库，也不依赖宿主机全局 `/opt` 或系统默认 JDK。

## 已安装组件与路径

| 组件 | 版本 | 工作区路径 |
|---|---|---|
| JDK | Eclipse Temurin `17.0.21.1+2` (x86_64) | `.toolchains/jdk-17` |
| Android Command-line Tools | `12.0` (`commandlinetools-linux-11076708`) | `.toolchains/android-sdk/cmdline-tools/latest` |
| Android SDK Platform | `platforms;android-35` (rev 2) | `.toolchains/android-sdk/platforms/android-35` |
| Android Build Tools | `build-tools;35.0.0` | `.toolchains/android-sdk/build-tools/35.0.0` |
| Android Platform Tools | `platform-tools` (`37.0.3` / adb `1.0.41`) | `.toolchains/android-sdk/platform-tools` |
| Gradle Wrapper & 依赖缓存 | Gradle `8.14.4` | `.toolchains/gradle-home` |
| Android 用户配置/调试密钥目录（`ANDROID_USER_HOME`） | — | `.toolchains/android-home` |
| SDK 路径配置（Git 忽略） | — | `android/local.properties` |
| 环境加载脚本（Git 忽略） | — | `.toolchains/env.sh` |

## 快速激活与常用命令

每次打开新终端后先加载工作区环境变量：

```bash
source .toolchains/env.sh
```

验证工具链版本：

```bash
java -version
sdkmanager --list_installed
adb --version
apksigner --version
```

### 日常离线构建与测试（推荐）

首次在线构建已将 Gradle `8.14.4` 与全部项目依赖缓存至 `.toolchains/gradle-home`，日常开发可直接离线运行：

```bash
source .toolchains/env.sh
cd android
./gradlew --offline --no-daemon testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest
```

如需新增依赖或更新版本，去掉 `--offline` 运行即可。

### SQLite 迁移与万行历史无账号回归

```bash
python3 android/tools/check_database_sql.py
git diff --exit-code -- android/app/schemas
```

### 安装与 Release 验证

```bash
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
```

签名版 Release 构建与校验见 [`android/README.md`](../android/README.md)。

## 重建环境步骤（备用）

若在新容器或干净工作区重新配置，按以下顺序执行：

```bash
mkdir -p .toolchains/downloads .toolchains/jdk-17 .toolchains/android-sdk/cmdline-tools .toolchains/gradle-home

# 1. 安装 Temurin JDK 17
curl -fL -o .toolchains/downloads/temurin17.tar.gz \
  https://api.adoptium.net/v3/binary/latest/17/ga/linux/x64/jdk/hotspot/normal/eclipse
tar -xzf .toolchains/downloads/temurin17.tar.gz -C .toolchains/jdk-17 --strip-components=1

# 2. 安装 Android Command-line Tools 与 SDK 35
curl -fL -o .toolchains/downloads/cmdline-tools.zip \
  https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip
unzip -q .toolchains/downloads/cmdline-tools.zip -d .toolchains/android-sdk/cmdline-tools
mv .toolchains/android-sdk/cmdline-tools/cmdline-tools .toolchains/android-sdk/cmdline-tools/latest
yes | JAVA_HOME="$PWD/.toolchains/jdk-17" \
  .toolchains/android-sdk/cmdline-tools/latest/bin/sdkmanager \
  --sdk_root="$PWD/.toolchains/android-sdk" \
  'platform-tools' 'platforms;android-35' 'build-tools;35.0.0'
rm -rf .toolchains/downloads

# 3. 写入 local.properties
printf 'sdk.dir=%s/.toolchains/android-sdk\n' "$PWD" > android/local.properties
```

## 2026-12-10 诊断日志分析与优化记录

基于实机导出的 `diagnostics-3313861253096691695.zip`（覆盖 2026-12-06 至 2026-12-10，Pixel 7 Pro，386 条事件）：

- **问题 1（上游 504 级联阻塞）**：`GET /charge/feeitem/toAppitem` 出现 11/16 次 504（单次 9–14s），并发请求与多目标采集反复排队各重试 3 次，导致 `orders.list` 最长阻塞 `76.8s`、`collection.worker` 最长 `61.8s`。
  - **优化**：`SchoolChargeClient` 建立会话改为最多 2 次尝试并增加 15 秒失败冷却窗口，网关超时时后续并发/同批目标快速失败而非重复雪崩重试。
- **问题 2（切页堆内存冲高与冷/热启动主线程耗时）**：快速切页及打开 101 KB 订单列表时堆内存达 95–123 MB、PSS 达 280–318 MB；热恢复首帧存在 110–124ms 抖动；后台进程拉起后 `ui.first_draw` 的 `since_app_init_ms` 失真。
  - **优化**：
    - `AppContainer` 改为按需 `lazy` 初始化；`AppViewModel` 读取本地显示缓存移至 `Dispatchers.IO`。
    - `ReadingDao.observeLatest()` 改为轻量字段投影，不再读取大体积 `showJson` / `rawJson`。
    - `UsageAnalytics.summarize()` 由 `O(D×N)` 重构为 `O(N)` 并在 `AppViewModel.usageSummary()` 中以 `Dispatchers.Default` 后台流式计算。
    - `OrdersScreen` 与 `RoomDetailScreen` 列表项改为 `LazyColumn` 真正按需虚拟化；`ReadingTableScreen` 移除折叠态逐行 `animateContentSize()`；`BalanceChart` / `UsageBarChart` 全面缓存 `drawWithCache` 绘制对象。
    - `Diagnostics` 的 `ui.first_draw` 新增 `since_activity_create_ms` 准确记录页面创建到首帧绘制耗时。
