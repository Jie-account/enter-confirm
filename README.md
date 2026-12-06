# 开启确认

给日常使用的 Android 应用加一道自愿的确认。可按应用选择直接点击、等待指定时间或输入指定文字。设置保存在本机。

[从 GitHub Releases 下载最新版 APK](https://github.com/Jie-account/enter-confirm/releases/latest)

## 使用

1. 安装 APK，打开「开启确认」。
2. 点击「前台识别设置」，在系统无障碍设置中开启「开启确认」服务。返回后查看是否显示「前台识别已连接」。
3. 应用按拼音或拉丁字母首字母排列，其他开头归入末尾的 `#`。右侧高亮当前分组，点击字母可跳转；也可搜索名称或包名。
4. 开启所选应用的开关，点击应用名称选择确认方式。打开目标应用时，会显示随系统明暗变化的中性浮层，可选择「继续」或「返回桌面」。
5. 「启用确认提醒」可随时暂停或恢复提醒。暂停期间或没有启用规则时，服务停止接收窗口事件，并保留系统无障碍连接。

Android 会先切入目标应用，随后显示确认卡片并压暗背景。点击继续后留在原页面。最低支持 Android 8.0（API 26）。部分较新版本会按安装来源限制无障碍授权。

## 华为后台运行

在 HarmonyOS 4.x 上，系统可能在清理后台时关掉第三方无障碍服务。点击应用内「后台运行设置」→「打开应用信息」，在「耗电详情」→「启动管理」将「开启确认」改为手动管理，允许自启动、关联启动和后台活动。也可在「手机管家」的「应用启动管理」中设置。「清理全部」时，可通过锁定本应用的最近任务卡片来保留它。 [华为支持说明](https://consumer.huawei.com/cn/support/content/zh-cn00410039/)

## 本地构建

使用 JDK 17、Android SDK Platform 35 和 Build Tools 36.0.0，配置 `ANDROID_HOME` 后在 Windows 执行：

```powershell
.\gradlew.bat :app:assembleDebug :app:lintDebug
```

调试包位于 `app/build/outputs/apk/debug/app-debug.apk`。执行 `:app:assembleDebugAndroidTest` 可生成独立的测试应用，用于验证应用内窗口、输入法和通知入口。测试包按测试用途单独安装。

构建和检查 Release 版可执行 `.\gradlew.bat :app:assembleRelease :app:lintRelease`。Release 构建会压缩代码和资源，待签名包位于 `app/build/outputs/apk/release/app-release-unsigned.apk`。GitHub 上的发布包已签名，可覆盖安装此前使用同一签名的版本。

前台检测与覆盖层入口在 `ConfirmService.java`，设置界面在 `MainActivity.java`，逐应用配置在 `Rules.java`。

## 0.2.2 的优化与验证

应用列表在后台加载，检测到应用变动时刷新。图标在列表显示时按需加载，搜索和修改规则时减少重复刷新。确认窗口移除时会停止倒计时刷新。

华为 P60（HarmonyOS 4.2，Android 兼容 API 31）已验证暂停与恢复订阅、三种确认方式、应用索引、最近任务和退回桌面后的服务连接。通知跳转通过系统窗口记录核对，确认后留在通知目标页。覆盖安装保留了既有规则。

Release APK 从约 677 KB 缩小到 51 KB。P60 上三轮设置页滚动的 P95 帧耗时，0.2.1 为 7–8 ms，0.2.2 为 6–7 ms。这是短时滚动测试结果，实际续航仍待长时间对照测量。

P60 使用三键导航时，确认卡片显示期间系统 Home 键可能无响应。卡片上的「返回桌面」已实测可用。其他品牌、新版 Android、重启与省电模式下的后台表现仍待验证。
