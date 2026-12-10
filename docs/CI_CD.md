# 构建与发布

GitHub Actions 已拆分为两条完全独立的构建与发布流水线，外层 Go 服务端与 Android 客户端互不耦合：

- **[`release-go.yml`](../.github/workflows/release-go.yml)**：负责 Go 服务端、嵌入式前端与 Windows/Linux 产物。
  - 推送到 `main` 时仅在 `cmd/`、`internal/`、`frontend/`、`go.mod`、`go.sum`、`config.example.json`、`login.py` 或自身配置变化时运行。
  - 推送 `v*` 标签时通过 `.github/scripts/component-changes.sh` 比较上一个可达 `v*` 标签：仅当 Go/前端业务代码有改动时编译并上传 Linux/Windows 压缩包及 `SHA256SUMS-server-<tag>.txt`。纯 Android 或文档改动会直接跳过。
- **[`release-android.yml`](../.github/workflows/release-android.yml)**：负责 Android 客户端测试、Lint、R8 Release 签名打包与发布。
  - 推送到 `main` 时仅在 `android/` 或自身配置变化时运行。
  - 推送 `v*` 标签时仅当 `android/` 相对上一个可达 `v*` 标签有改动时构建签名 APK（`elec-android-<tag>.apk`）、保留 R8 `mapping.txt` 并将 APK 与 `SHA256SUMS-android-<tag>.txt` 发布至 GitHub Release。
- **[`android-quality.yml`](../.github/workflows/android-quality.yml)**：负责 Android PR 的单元测试、Lint、SQL 回归与模拟器设备测试。

两条发布流水线均支持 `workflow_dispatch` 手动单独触发；如果同一 `v*` 标签同时改动了 Go 与 Android，两条流水线会并行发布各自产物并使用独立校验文件名，互不覆盖。
