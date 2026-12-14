# Codex 额度管家 · CodexQuota

Android 应用，用于查看 Codex 五小时和每周额度，在指定时段内自动检查额度，并在满足条件时发送一次简短的模型请求。

[下载 1.2.0-p15 签名 APK](https://github.com/307346/codex-quota/releases/download/v1.2.0-p15/CodexQuota-1.2.0-p15-release.apk) · [版本说明和源码](https://github.com/307346/codex-quota/releases/tag/v1.2.0-p15)

## 安装与升级

支持 Android 8.0 及以上。当前版本的应用包名为 `com.fanmeng.codexquota`，版本号为 43。

**从 v1.0.0 迁移**。旧版使用 `com.lcs.codexquota`，两个版本会独立安装。请先关闭旧版自动任务，再在新版登录和设置运行计划。旧版设置及历史记录保存在旧应用中。

已安装同包名、同签名的 p14 用户可以直接覆盖升级。

## 使用

1. 进入「设置 → 登录凭据」，使用设备码登录，或通过系统文件选择器导入自己的 `auth.json`。两种凭据可同时保存，并可手动选择主用凭据。
2. 在「调度设置」中配置开始、截止时间和时区，点击「保存并重排计划」。在「权限状态」中检查精确闹钟和电池优化设置。
3. 在「额度」页开启自动循环。开启时会立即检查一次。只想看用量时，点「查额度」。
4. 在「历史」页左右滑动切换「触发记录」和「额度快照」。点记录可查看接口、处理结果或当时的额度信息。

## 调度逻辑

| 默认设置 | 说明 |
| --- | --- |
| 05:00–22:00，北京时间 | 运行时段，可在设置中调整 |
| 重置缓冲 90 秒 | 根据服务端返回的窗口重置时间安排复查 |
| 周用量阈值 95% | 达到阈值时暂停自动请求 |
| 错过执行后补跑 | 恢复后先检查是否符合发送条件 |

每日闹钟和后续额度复查分开调度。到点先查额度，旧窗口已结束且服务端允许时才会发送真实请求，产生少量用量。查询失败时按 5、15、30 分钟退避，超过截止时间后等到次日。锁屏期间能否完成检查取决于系统后台策略和网络连接。

「额度与调度详情」显示上次每日闹钟的计划时间和实际收到时间。查看真实请求的时间和结果，请打开「历史 → 触发记录」。

## 从源码构建

使用 JDK 17 和 Android SDK 35，仓库包含 Gradle Wrapper。将 Android SDK 路径配置在 `ANDROID_HOME` 或 `android/local.properties`。

```bash
cd android
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

Windows 下使用 `gradlew.bat`。调试包位于 `android/app/build/outputs/apk/debug/app-debug.apk`。构建自己的签名包时，按 [构建脚本](android/app/build.gradle.kts) 在本地配置 `android/keystore.properties`，再执行 `:app:assembleRelease`。

[Android 源码](android/app/src/main) · [单元测试](android/app/src/test) · [早期版本的 Python 工具](tools/codex_quota.py) · [v1.0.0 源码](https://github.com/307346/codex-quota/tree/v1.0.0)

本项目为个人开发的第三方工具。应用使用的 Codex 客户端接口可能随上游版本变化。请妥善保管登录凭据和签名文件。
