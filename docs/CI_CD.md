# 构建与发布

GitHub Actions 已拆分为两条完全独立的构建与发布流水线，外层 Go 服务端与 Android 客户端互不耦合：

- **[`release-go.yml`](../.github/workflows/release-go.yml)**：负责 Go 服务端、嵌入式前端与 Windows/Linux 产物。
  - 推送到 `main` 时仅在 `cmd/`、`internal/`、`frontend/`、`go.mod`、`go.sum`、`config.example.json`、`login.py` 或自身配置变化时运行。
  - 推送 `v*` 标签时通过 `.github/scripts/component-changes.sh` 比较上一个可达 `v*` 标签：仅当 Go/前端业务代码有改动时编译并上传 Linux/Windows 压缩包及 `SHA256SUMS-server-<tag>.txt`。纯 Android 或文档改动会直接跳过。
- **[`release-android.yml`](../.github/workflows/release-android.yml)**：负责 Android 客户端测试、Lint、R8 Release 签名打包与发布。
  - 推送到 `main` 时仅在 `android/` 或自身配置变化时运行。
  - 推送 `v*` 标签时仅当 `android/` 相对上一个可达 `v*` 标签有改动时构建签名 APK（`elec-android-<tag>.apk`）、保留 R8 `mapping.txt` 并将 APK 与 `SHA256SUMS-android-<tag>.txt` 发布至 GitHub Release。
- **[`android-quality.yml`](../.github/workflows/android-quality.yml)**：负责 Android PR 的单元测试、Lint、SQL 回归与模拟器设备测试。
- **[`deploy-cloudflare.yml`](../.github/workflows/deploy-cloudflare.yml)**：`cloudflare/**` 变更或手动触发时校验 Worker 类型、单测与构建，并部署 `wxxyshall-edge` 到 `wxxyshall.mioc.cc`。

两条发布流水线均支持 `workflow_dispatch` 手动单独触发；如果同一 `v*` 标签同时改动了 Go 与 Android，两条流水线会并行发布各自产物并使用独立校验文件名，互不覆盖。

## Cloudflare 官方分发与分析端点

`wxxyshall.mioc.cc` 对应 [`cloudflare/`](../cloudflare/) 中的 `wxxyshall-edge` Worker，绑定 R2 桶
`wxxyshall-distribution`：

- `/v1/updates/android` 与 `/v1/updates/server` 提供最新版本清单，`/downloads/releases/...` 提供
  不可变 R2 下载；`/v1/admin/releases/...` 使用 Worker Secret `RELEASE_ADMIN_TOKEN` 鉴权。
- Go 与 Android Tag 流水线在 GitHub Release 完成后，通过
  [`.github/scripts/publish-cloudflare-release.sh`](../.github/scripts/publish-cloudflare-release.sh)
  上传本组件产物、核对大小/SHA-256 并切换最新清单。未配置
  `CLOUDFLARE_RELEASE_ADMIN_TOKEN` 时保留 GitHub Release 并输出跳过警告。
- `/v1/analytics/forecast` 接收 Android 用户显式确认上传的匿名预测分析 ZIP；仅允许 16 MiB 以内、
  特定格式头与包名，并绑定每地点每 IP 每分钟 10 次的 Rate Limiting。
- GitHub Actions 部署 Worker 需要 Secrets：`CLOUDFLARE_API_TOKEN`、`CLOUDFLARE_ACCOUNT_ID`、
  `CLOUDFLARE_RELEASE_ADMIN_TOKEN`。首次建桶、发布令牌和域名绑定步骤见
  [`cloudflare/README.md`](../cloudflare/README.md)。
