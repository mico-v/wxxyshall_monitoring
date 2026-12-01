# Android 客户端

纯本地 Android 客户端，直接调用学校接口完成登录、宿舍余额采集、历史记录、原生通知、订单查询和校园卡充值，不依赖本项目的 Go 服务。

当前客户端版本为 `0.2.0`（`versionCode 2`）。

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

注意：运行 `connectedDebugAndroidTest` 会重装目标应用并清理登录数据，测试完成后需要重新登录。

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

Release 构建启用 R8、资源压缩和图标裁剪，当前约 2.47 MB。应用图标包含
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
