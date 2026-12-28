# 宿舍电费监控 (`wxxyshall_monitoring`)

面向高校校园宿舍电费的余额采集、用电分析、低余额提醒与校园卡充值工具，提供 **本地优先 Android 客户端** 与 **单二进制 Go 服务端（含 Web 仪表盘 / PWA / Windows 托盘）** 两种独立形态，按需任选。

- 项目地址：[github.com/mico-v/wxxyshall_monitoring](https://github.com/mico-v/wxxyshall_monitoring)
- 作者主页：[github.com/mico-v](https://github.com/mico-v)
- 下载发行版：[GitHub Releases](https://github.com/mico-v/wxxyshall_monitoring/releases)
- 官方更新与分析端点：[wxxyshall.mioc.cc](https://wxxyshall.mioc.cc/health)

## 两种使用方式对比

| 维度 | Android 客户端（`android/`） | Go 服务端 + Web/Windows（`cmd/elec`） |
|---|---|---|
| 部署方式 | 安装单个 APK，宿舍数据本地直连学校接口 | 单二进制部署至 Linux systemd 或 Windows 系统托盘 |
| 依赖要求 | Android 8.0+，无需服务器 | Linux amd64/arm64 或 Windows amd64，内置前端与 SQLite |
| 后台采集 | WorkManager（最短 15 分钟周期） | 进程内精确定时循环 + 严格速率限制 |
| 用电分析 | 本地推算日均/昼夜功率/峰谷日/续航与警戒预测、交互图表 | Web 仪表盘、SSE 实时推送、历史明细与 PWA 离线缓存 |
| 提醒方式 | Android 原生通知（低余额 / 每日 / 会话失效） | 自定义 JSON Webhook（支持每宿舍独立模板与模式） |
| 充值与校园卡 | 本地安全键盘、订单缓存、一卡通只读余额/月度账单/流水查询 | `/user` 个人入口、一卡通账单页、浏览器端加密会话与随机安全键盘 |
| 详细文档 | [`android/README.md`](android/README.md) · [`docs/ANDROID_DEV_ENV.md`](docs/ANDROID_DEV_ENV.md) | [`docs/WINDOWS.md`](docs/WINDOWS.md) · [`docs/CONFIGURATION.md`](docs/CONFIGURATION.md) |

> **会话提示**：学校对同一账号只保留一个设备会话。在 Android 客户端、Go 服务端或 `/user` 个人入口使用同一账号登录时，新会话会使旧会话失效。

校园卡和移动服务平台的完整接口调研、脱敏 fixture 和 Android 开发交接见
[`docs/SCHOOL_PORTAL_ANDROID_HANDOFF.md`](docs/SCHOOL_PORTAL_ANDROID_HANDOFF.md)。

## 目录导航

- [Android 客户端快速开始](#android-客户端)
- [服务端与 Windows 快速开始](#服务端与-windows-快速开始)
- [登录学校账号与个人充值](#登录学校账号与个人充值)
- [服务端配置说明](#服务端配置说明)
- [安全边界](#安全边界)
- [HTTP API 一览](#http-api-一览)
- [开发验证与项目结构](#开发验证与项目结构)

---

## Android 客户端

`android/` 为本地优先的 Kotlin + Jetpack Compose Material 3 客户端，宿舍数据不依赖 Go 服务：

- **多账号管理、双模式登录与跨端凭证共享**：支持保存与快速切换多个加密学校账号（自动隔离订单与校园卡缓存）；除密码登录外，支持导入 Go Web 服务端 `token.json` / 浏览器 Cookie / Bearer Token 及导出凭证，与服务端共享同一会话不互踢。
- **自适应首页、每日消耗与 EWMA 预测**：多宿舍时首页以双列卡片或单列列表展示并内置末位「添加宿舍」卡片，单宿舍时直达详情页；详情页按零点拆分展示每日消耗列表，后台采用 7 天断档守恒与 14 日 EWMA（半衰期 3.5 天）续航预测；支持单宿舍独立配色。
- **原生桌面小组件**：支持主屏幕添加多个「宿舍电费」小组件并分别绑定不同宿舍，直接复用本地 Room 读数、续航预测与宿舍独立配色（零额外请求、无高频精确闹钟），满足 WCAG 4.5:1 对比度，点击复用 `singleTop` 主界面直达详情。
- **高效本地存储与可搜索配置**：Room SQLite 持久化历史读数，支持 Paging 3 分页明细、展开全部学校字段与 CSV 导出；校区/楼栋/房间支持即时关键字搜索。
- **订单、校园卡充值与一卡通只读账单**：按账号本地缓存订单实现秒开，支持随机安全键盘与生物识别验证；底部独立「校园卡」分栏串行查询一卡通余额、月度收支、每日消费柱状图、分类构成与分页流水。
- **分层去重设置、颜色轮盘、预测评估诊断与安全更新**：设置采用清晰的一级列表进入二级子界面（账号 / 外观 / 配置 / 安全 / 调试，底部独立「关于与项目信息」）；支持 Android 12+ 壁纸取色、OLED 纯黑暗色及弹出式颜色轮盘（带 HEX 输入）；Debug 支持按页面独立帧统计与可选匿名预测回测 ZIP 导出，并可在用户确认后上传匿名分析包至 Cloudflare R2；内置优先查询 wxxyshall.mioc.cc、失败回退 GitHub Releases 的更新器，下载后核验 SHA-256 与签名证书。

构建要求 JDK 17、Android SDK Platform 35 和 Build Tools 35.0.0：

```bash
# 若已配置工作区 .toolchains，可先执行：source .toolchains/env.sh
cd android
./gradlew testDebugUnitTest lintDebug assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

完整构建、签名发布、工作区工具链配置及性能优化记录见：
- [`android/README.md`](android/README.md)
- [`docs/ANDROID_DEV_ENV.md`](docs/ANDROID_DEV_ENV.md)
- [`docs/ANDROID_CLIENT_PROGRESS.md`](docs/ANDROID_CLIENT_PROGRESS.md)

---

## 服务端与 Windows 快速开始

### Windows 桌面版（推荐个人电脑使用）

从 [Releases](https://github.com/mico-v/wxxyshall_monitoring/releases) 下载 `elec-windows-amd64-<版本>.zip`，解压后直接双击 `elec.exe`：

- 自动复制至 `%LOCALAPPDATA%\WxxyshallMonitoring\`，写入当前用户开机自启；
- 仅监听 `127.0.0.1`，无需管理员权限，通过系统托盘打开仪表盘与管理页面；
- 可用命令行：`.\elec.exe install | run | status | config`，或设置 `$env:ELEC_DIR` 自定义目录。

完整图文指引见 [`docs/WINDOWS.md`](docs/WINDOWS.md)。

### Linux systemd 安装（推荐服务器长期运行）

从 [Releases](https://github.com/mico-v/wxxyshall_monitoring/releases) 下载对应架构（`linux-amd64` / `linux-arm64`）二进制后执行：

```bash
sudo ./elec install
```

安装器会创建无登录权限的 `elec` 系统用户、将二进制复制到 `/opt/elec/elec`、初始化权限受限的数据目录 `/opt/elec/data`、注册启用沙箱限制的 `elec.service` 并立即启动。常用运维命令：

```bash
elec status     # 服务状态
elec logs       # 运行日志
elec collect    # 触发采集
elec token      # 查看 token 状态
elec config     # 显示配置与密钥路径（不打印密钥）
```

### 从源码编译和本地运行

```bash
go build -o elec ./cmd/elec
export ELEC_DIR="$PWD/.local-elec"
./elec run
```

`go build` 不依赖 Node：前端（React + Vite + Tailwind）构建产物已内嵌在 `internal/web/dist/`。修改前端时在 `frontend/` 执行：

```bash
cd frontend
pnpm install
pnpm dev      # 本地开发服务器，自动代理 /api 到 127.0.0.1:5009
pnpm build    # 构建并输出到 ../internal/web/dist
```

手工交叉编译：

```bash
# Linux
CGO_ENABLED=0 GOOS=linux GOARCH=amd64 go build -o elec-linux-amd64 ./cmd/elec
CGO_ENABLED=0 GOOS=linux GOARCH=arm64 go build -o elec-linux-arm64 ./cmd/elec

# Windows（无控制台窗口，使用系统托盘）
CGO_ENABLED=0 GOOS=windows GOARCH=amd64 \
  go build -ldflags='-H=windowsgui' -o elec-windows-amd64.exe ./cmd/elec
```

CI/CD 与按组件自动发布说明见 [`docs/CI_CD.md`](docs/CI_CD.md)。服务端发行版会同步到 `wxxyshall.mioc.cc`，当前升级仍由管理员替换二进制并重启完成；Android 客户端在「关于与项目信息」页优先检查官方端点并回退 GitHub Releases，校验 SHA-256 与签名证书后安装。Cloudflare Worker/R2 配置见 [`cloudflare/README.md`](cloudflare/README.md)。

---

## 登录学校账号与个人充值

### 网页端登录（服务端监控账号）

1. 启动服务并打开 `http://127.0.0.1:5009`（首次运行自动生成 `$ELEC_DIR/data/config.json` 与 `.admin_key`）；
2. 使用管理密钥登录（支持 `/#key=<管理密钥>`，页面读取后立即从地址栏移除并保存在本地）；
3. 进入 **查询设置 → 学校账号** 输入学号与密码点击登录。

网页登录不依赖 Python/Playwright：服务端按学校本次随机安全键盘映射转换密码并换取 token，密码不落盘、不写日志。token 有效约 70 天（实测 refresh token 续期不可用），到期前重新登录即可。

### `/user` 个人充值入口

访问 `http://<服务地址>/user` 可在浏览器独立登录学校账号，完成：

1. 浏览器本地完成安全键盘密码映射，token 以 AES-GCM 加密保存在浏览器 IndexedDB；
2. 若与服务端监控为同一账号，登录前提示单会话冲突，并支持登录后用管理密钥显式同步 token 到服务器；
3. 级联查询校区/楼栋/房间余额与学校充值订单；
4. 创建 `1..500` 元待支付订单，核对 `CARDTSM` 校园卡方式后，通过随机数字键盘输入六位密码完成支付（明文密码不离开浏览器内存，最终扣款绝不自动重试）。

接口调研与细节见 [`docs/CHARGE_RECHARGE_API.md`](docs/CHARGE_RECHARGE_API.md)。

### 命令行备用登录（`login.py`）

适合离线环境或向远程服务器推送 token（需 Python 3、Playwright 与 Chrome/Edge）：

```bash
pip install playwright requests
playwright install chromium

# 本地获取并保存 token.json
python3 login.py

# 从文件读取管理密钥并只推送到远程服务器
python3 login.py --push https://elec.example.edu.cn --push-only \
  --admin-key-file /opt/elec/data/.admin_key
```

常用参数：`--output PATH`、`--browser PATH`、`--admin-key-file PATH`、`--storage-state PATH`、`--push URL --push-only`。

---

## 服务端配置说明

所有字段详解见 [`docs/CONFIGURATION.md`](docs/CONFIGURATION.md)。完整 `config.json` 示例（另见 [`config.example.json`](config.example.json)）：

```json
{
  "username": "学号",
  "allow_public_add_target": true,
  "port": 5009,
  "bind": "127.0.0.1",
  "base_url": "https://wxxyshall.usts.edu.cn",
  "poll_interval_minutes": 60,
  "rate_limit_per_minute": 30,
  "targets": [
    {
      "feeitemid": 409,
      "appId": 34,
      "campus": "校区接口值",
      "building": "楼栋接口值",
      "room": "房间接口值",
      "label": "宿舍显示名称",
      "show_in_web": true,
      "poll_interval_minutes": 30,
      "notify_mode": "alert",
      "notify_time": "08:00"
    }
  ],
  "webhook": {
    "enabled": false,
    "url": "http://127.0.0.1:9966/send",
    "token": "",
    "notify_mode": "low_balance",
    "low_balance_threshold": 10,
    "body": {
      "content": "【电费监控】{{label}} 当前余额：{{surplus_charge}}，采集时间：{{ts}}"
    }
  }
}
```

关键约束摘要：

- **热重载**：修改 `config.json` 或 `token.json` 后自动热重载，无需重启（仅 `port`/`bind` 变化需重启）；仪表盘 30 秒内同步公开目标。
- **限流与发现**：电费采集严格遵守 `rate_limit_per_minute`（`1..600`，按均匀间隔发出请求）；校区/楼栋/房间发现不占用采集限流，内存缓存且并发去重。
- **通知模式**：支持单宿舍覆盖 `notify_mode`（`none` / `alert` / `daily`）、`notify_time`（`HH:MM`）和独立 `webhook` 配置；`webhook.body` 支持任意 JSON 结构及 `{{label}}`、`{{campus}}`、`{{building}}`、`{{room}}`、`{{ts}}`、`{{surplus_charge}}`、`{{low_balance_threshold}}`、`{{total_usage}}` 模板占位符。
- **访问与排序**：`targets` 顺序即仪表盘与批量采集顺序；`show_in_web=false` 仅隐藏公开展示不影响采集；`allow_public_add_target=true` 时未登录主页支持选择或公开添加宿舍。

---

## 安全边界

- **管理鉴权**：管理密钥存放于数据目录 `.admin_key`，不写入 `config.json` 或 systemd unit；自动化调用应使用 `Authorization: Bearer <key>`。单宿舍数据公开，聚合主页/读数/SSE 及所有写操作始终需要管理密钥。
- **密码与会话**：管理页登录与 `/user` 个人登录均采用随机安全键盘映射，明文密码永不落盘或写日志；`/user` token 仅存于浏览器加密 IndexedDB，代理请求通过 `X-School-Token` 短期使用。
- **支付安全**：最终扣款映射领取一次即失效，服务端、前端与 Android 端均永不自动重试扣款请求。
- **系统与存储隔离**：systemd 服务以非 root 的 `elec` 用户运行，启用 `NoNewPrivileges`、`ProtectSystem`、私有 `/tmp` 及 512 MiB 内存限制；配置与 token 使用临时文件 + `fsync` + 原子替换写入；Service Worker 永不缓存写请求、鉴权请求、`/api/user/` 或 SSE。
- **历史记录**：SQLite 文件 `$ELEC_DIR/data/electricity.db` 保留全部历史，不提供删除接口或自动清理，请定期备份数据目录（接口单次查询最多返回最新 10,000 条）。

---

## HTTP API 一览

### 公开只读接口

| 方法 | 路径 | 说明 |
|---|---|---|
| `GET` | `/`, `/room/{campus}/{building}/{room}`, `/user`, `/user/room/{campus}/{building}/{room}` | 仪表盘或个人充值入口 |
| `GET` | `/api/health` | 服务和数据库健康状态 |
| `GET` | `/api/readings?days&campus&building&room` | 最新最多 10,000 条读数（聚合查询需管理密钥） |
| `GET` | `/api/config` | 公开配置；登录后附带公开目标列表 |
| `GET` | `/api/events` | 新读数 SSE（聚合连接需管理密钥，单宿舍公开） |

### 管理接口（需 `Authorization: Bearer <admin_key>`）

| 方法 | 路径 | 说明 |
|---|---|---|
| `GET` / `POST` | `/api/config` | 查询完整管理配置（`?admin=1`）或部分更新配置 |
| `POST` | `/api/school-login` | 学号密码安全键盘登录并保存 token |
| `POST` | `/api/collect` | 采集单间已配置宿舍 |
| `POST` / `GET` | `/api/collect-all`, `/api/collect-all/status`, `/api/collect-all/cancel` | 批量采集启动、进度查询与精确取消 |
| `GET` | `/api/campuses`, `/api/buildings`, `/api/rooms` | 级联发现（`allow_public_add_target=true` 时公开） |
| `POST` | `/api/token`, `/api/admin/verify` | 推送 token、校验管理密钥 |

### 个人入口接口（`/api/user/*`，需 `X-School-Token`）

| 方法 | 路径 | 说明 |
|---|---|---|
| `POST` | `/api/user/login/keyboard`, `/api/user/login` | 两段式随机键盘登录 |
| `GET` | `/api/user/campuses`, `/api/user/buildings`, `/api/user/rooms`, `/api/user/room` | 个人房间级联查询与实时余额 |
| `GET` | `/api/user/orders?status=0\|1` | 待支付（0）或已支付（1）订单查询 |
| `POST` | `/api/user/recharge/order`, `/prepare`, `/pay`, `/cancel` | 创建订单、获取随机键盘、提交密码索引与取消订单 |

---

## 开发验证与项目结构

### 服务端与前端验证

```bash
GOCACHE=/tmp/wxxyshall-go-cache go test ./...
GOCACHE=/tmp/wxxyshall-go-cache go vet ./...
GOCACHE=/tmp/wxxyshall-go-cache go build ./...
GOCACHE=/tmp/wxxyshall-go-cache go test -race ./...

(cd frontend && pnpm install --frozen-lockfile && pnpm typecheck && pnpm build)
node --check internal/web/static/sw.js
python3 -m py_compile login.py
```

### Android 端验证

```bash
source .toolchains/env.sh
(cd android && ./gradlew --offline --no-daemon testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest)
python3 android/tools/check_database_sql.py
git diff --exit-code -- android/app/schemas
```

### 项目结构

```text
android/           本地优先 Android 客户端（Kotlin + Jetpack Compose Material 3）
cloudflare/        wxxyshall.mioc.cc Worker、R2 分发与匿名分析接收端点
cmd/elec/          Go CLI、systemd/Windows 安装器、HTTP 服务和定时循环
internal/collector 统一定时/单间/批量采集与并发边界
internal/charge/   学校接口客户端及错误处理
internal/schoollogin/ 学校账号登录、安全键盘映射与 token 获取
internal/config/   配置/token 原子读写和热重载
internal/db/       SQLite 历史记录
internal/rate/     严格请求间隔器
internal/web/      API、SSE、嵌入式前端（dist/）和 PWA
frontend/          React + Vite + Tailwind 前端源码
docs/              Android 进度/环境/重构记录、Windows 指南、配置与接口调研
login.py           本地浏览器登录与 token 推送备用脚本
```
