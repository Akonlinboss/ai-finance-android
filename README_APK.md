# 安卓 APK 打包指南（3 步免费生成安装包）

由于本机没有安装 Android Studio / Java SDK，我已为你配置好 **GitHub Actions 云端自动打包**，不用装任何软件，3 分钟就能拿到 `.apk` 安装包。

## 第 1 步：把 `android-app` 文件夹传到 GitHub
1. 在 [GitHub](https://github.com/new) 新建一个仓库（例如 `ai-finance-android`，可设为 **Private 私有**）。
2. 把电脑上的 `feishu-finance-bot/android-app` 文件夹里的全部内容（包含隐藏的 `.github` 文件夹）上传/推送到该仓库。

## 第 2 步：下载编译好的 APK
1. 打开该 GitHub 仓库顶部的 **Actions** 标签页。
2. 等待约 2–3 分钟，看到 `Build Android APK` 变成绿色对勾 ✅。
3. 点进去，在最下方 **Artifacts** 区域下载 `AI-Finance-Bot-debug-apk`，解压即可得到 `app-debug.apk`。

## 第 3 步：安装到安卓手机并连接后端
1. 把 `app-debug.apk` 发到手机微信或文件管理器里直接安装（允许“未知来源应用”）。
2. 打开 App，点右下角 **「⚙️ 设置」**：
   - 填入你的服务器地址（例如云端部署的 `https://bot.你的域名.com`，或同 WiFi 下电脑的 `http://192.168.x.x:8080`）。
   - 如果 `.env` 设置了 `VOICE_ACCESS_TOKEN`，填入对应口令。
   - 点 **「💾 保存设置并测试连接」**。
3. 切回 **「📞 通话」** 或 **「📸 记账」**，直接开始使用！

> **小提示**：以后如果修改了 `static/index.html`，只需要把它覆盖复制到 `android-app/www/index.html` 推一次 GitHub，就会自动打一个新包；如果只改了后端 Python 逻辑，**手机端无需重装 APK**！
