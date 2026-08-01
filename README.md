# 慧语精算 · Android 版（WebView 包装）

与现有鸿蒙 App 等价的 Android 安装包。本质是一个 WebView 外壳，加载站点
`https://www.huiyusis.cn:1100`，并还原鸿蒙端的能力：

- 移动端 UA（含 `HuiYuApp/1.0` 标记），服务端据此返回移动版界面；
- 启动时申请麦克风权限，并在网页请求 `getUserMedia` 时放行（语音输入）；
- 实现 `HuiYuDownload` JS 桥：`saveBase64(filename, mimeType, base64)` 保存图片/PDF 到本机，
  `clearSession()` 在退出账号时清除 WebView 会话；
- 声明所需权限：网络、麦克风、读写存储（图片/PDF 导出）。

## 构建
通过 GitHub Actions 自动构建 debug APK（见 `.github/workflows/build.yml`）。
产出在 Release `v1.0.0` 的 `app-debug.apk`。

如需本地构建：安装 Android SDK（platform-34 / build-tools 34.0.0）+ JDK 17，
执行 `./gradlew assembleDebug`，APK 位于 `app/build/outputs/apk/debug/`。
