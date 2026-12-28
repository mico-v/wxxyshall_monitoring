# wxxyshall.mioc.cc 官方分发端点

`cloudflare/` 是一个 Cloudflare Worker 项目，绑定 R2 桶 `wxxyshall-distribution`，并通过
Custom Domain 挂载到 `https://wxxyshall.mioc.cc`。

它负责两类流量：

- 分发 Android 与 Go 服务端发行版：公开更新清单、不可变文件下载、发布时校验文件大小与 SHA-256。
- 接收 Android 客户端显式上传的匿名预测分析包：只允许 16 MiB 以内的 ZIP，并通过 Rate Limiting
  binding 按来源 IP 限制为每分钟 10 次。

## 接口

| 方法 | 路径 | 鉴权 | 用途 |
|---|---|---|---|
| `GET` | `/health` | 公开 | 健康检查 |
| `GET` | `/v1/updates/android` | 公开 | Android 最新版本清单 |
| `GET` | `/v1/updates/server` | 公开 | Go 服务端最新版本清单 |
| `GET`/`HEAD` | `/downloads/releases/{android\|server}/{tag}/{file}` | 公开 | 从 R2 读取发行版文件 |
| `POST` | `/v1/analytics/forecast` | 公开、限流 | 接收匿名预测分析 ZIP |
| `PUT` | `/v1/admin/releases/{component}/{tag}/{file}` | Bearer | 上传发行版文件 |
| `PUT` | `/v1/admin/releases/{component}` | Bearer | 校验产物并切换 `latest` 清单 |

管理接口使用 Worker Secret `RELEASE_ADMIN_TOKEN`。`PUT` 清单前会确认每个产物的 R2 对象存在，
并且大小与上传时登记的 SHA-256 一致；全部通过后才更新 `releases/{component}/latest.json`。

公开更新清单示例：

```json
{
  "schemaVersion": 1,
  "component": "android",
  "tagName": "v0.7.1",
  "versionName": "0.7.1",
  "versionCode": 11,
  "publishedAt": "2026-12-28T04:00:00Z",
  "releaseUrl": "https://github.com/mico-v/wxxyshall_monitoring/releases/tag/v0.7.1",
  "notes": "Release notes summary",
  "artifacts": [
    {
      "name": "elec-android-v0.7.1.apk",
      "sha256": "<64-hex>",
      "size": 2600000,
      "contentType": "application/vnd.android.package-archive",
      "url": "https://wxxyshall.mioc.cc/downloads/releases/android/v0.7.1/elec-android-v0.7.1.apk"
    }
  ]
}
```

Android 客户端优先读取 `/v1/updates/android`。端点不可用或尚未发布清单时回退 GitHub Releases；
下载后仍会校验 SHA-256、APK 包名、签名证书和 `versionCode`。

## 分析数据边界

Android 端不会自动上传分析数据。用户必须先在 **设置 → 调试** 开启“记录读数与预测评估数据”，
再点击“上传匿名分析数据”并确认。上传 ZIP 仅包含：

- `summary.json`：格式版本、应用版本、导出时间和隐私声明。
- `forecast_evaluation.json`：按匿名宿舍槽位生成的预测误差回测。
- `readings_dataset.csv`：按匿名宿舍槽位导出的时间戳、剩余电量与总用电量。

不会包含诊断事件日志、设备型号/厂商、账号、密码、Token、订单号、真实宿舍名、HTTP 正文或 URL
查询参数。Worker 不保存客户端 IP，只使用内存中的 Rate Limiting binding 计数。

建议在 Cloudflare R2 控制台给 `analytics/` 前缀配置生命周期规则（例如 180 天自动删除），
避免分析包无限增长；`releases/` 前缀不要配置自动删除。

## 首次部署

前置条件：

- `mioc.cc` 已托管在当前 Cloudflare 账号中，并已启用 Workers 与 R2。
- Node.js 22.19+、pnpm 10；`cf` 已在仓库的 `cloudflare/` devDependencies 中固定版本。
- 具有 Workers、R2 和 `mioc.cc` DNS/Routes 权限的 Cloudflare 登录态。

```bash
cd cloudflare
pnpm install --frozen-lockfile
pnpm exec cf auth login
pnpm exec cf auth whoami

pnpm typecheck
pnpm test
pnpm build

pnpm exec cf r2 buckets create \
  --name wxxyshall-distribution \
  --location-hint apac
```

生成发布管理令牌并首次部署。令牌需要同时保存到密码管理器、GitHub Secrets，并配置为 Worker
Secret；不要把真实值写进仓库：

```bash
umask 077
export CLOUDFLARE_RELEASE_ADMIN_TOKEN="$(openssl rand -hex 32)"
secrets_file="$(mktemp)"
printf 'RELEASE_ADMIN_TOKEN=%s\n' "$CLOUDFLARE_RELEASE_ADMIN_TOKEN" >"$secrets_file"
pnpm exec cf deploy --secrets-file "$secrets_file"
rm -f "$secrets_file"
```

部署会创建 Worker `wxxyshall-edge`，挂载 `wxxyshall.mioc.cc`，并绑定 `wxxyshall-distribution`。
验证：

```bash
curl -fsS https://wxxyshall.mioc.cc/health
```

首次发布前 `/v1/updates/android` 返回 404 属于预期行为。

## GitHub Actions 配置

在 GitHub 仓库中配置以下 Secrets：

| Secret | 用途 |
|---|---|
| `CLOUDFLARE_API_TOKEN` | 部署 Worker；需要 Workers Scripts、Workers R2 Storage、Zone DNS/Workers Routes 权限 |
| `CLOUDFLARE_ACCOUNT_ID` | 指定 Cloudflare 账号 |
| `CLOUDFLARE_RELEASE_ADMIN_TOKEN` | Release 流水线上传产物与清单；必须与 Worker Secret `RELEASE_ADMIN_TOKEN` 相同 |

- `.github/workflows/deploy-cloudflare.yml`：`cloudflare/**` 变更或手动触发时测试并部署 Worker。
- `.github/workflows/release-android.yml`：Tag 发布成功后同步 APK 与清单到 `/v1/updates/android`。
- `.github/workflows/release-go.yml`：Tag 发布成功后同步 Linux amd64、Linux arm64 与 Windows amd64
  产物到 `/v1/updates/server`。

未配置 `CLOUDFLARE_RELEASE_ADMIN_TOKEN` 时，Release 流水线会保留 GitHub Release 并打印跳过警告，
不会使已有发布失败。

## 手动发布与检查

手动发布 Android 产物：

```bash
CLOUDFLARE_RELEASE_ADMIN_TOKEN='...' \
  bash .github/scripts/publish-cloudflare-release.sh \
  android v0.7.1 0.7.1 11 release \
  release/elec-android-v0.7.1.apk
```

查看 R2 中已上传的分析包：

```bash
pnpm --dir cloudflare exec cf r2 objects list \
  --bucket-name wxxyshall-distribution \
  --prefix analytics/ \
  --per-page 100
```
