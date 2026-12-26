# Tripbell · 旅程铃

[中文](#中文) · [English](#english)

## 中文

Tripbell 是一款面向来华游客的 Android 旅行计划应用。你可以在出发前安排买票时间，旅行当天查看行程，并在到达酒店前收到提醒。应用默认使用英语，首页右上角和设置页都可以切换到简体中文。

### 使用方式

- **行程时间线**支持行前准备、跨夜乘车和多趟旅行。首页展示下一件事和倒计时。
- **北京时间**用于安排事项。手机位于其他时区时，界面同时显示当地时间。
- **五类事项**包括酒店、购票、乘车、参观和自定义计划。酒店中文地址可以放大给司机看。购票链接由用户填写，打开时使用系统浏览器。
- **提醒**支持提前、到点或指定时间。普通事项发出通知，重要事项使用系统闹钟。可以停止铃声或推迟 5、10、15 分钟。
- **离线保存**使用本机 Room 数据库。设置页支持导入和导出密码加密的备份，导入前可预览并处理重复行程。

例如，游客可以把景点开票时间设为北京时间 20:00，在 19:55 收到提醒。买票后，标记购票事项为已完成，再创建对应的参观计划。

### 提醒权限

在设置页开启通知和精确闹钟权限，使用“试响闹钟”测试。没有精确闹钟权限时，可以主动选择可能延迟的普通提醒。响铃受系统闹钟音量、勿扰设置和后台限制影响。强行停止应用后，请重新打开并检查提醒状态。

### 本地构建

需要 JDK 17、Android SDK 36 和 Build Tools 36.0.0。最低系统版本为 Android 8.0（API 26）。在 Android Studio 中打开仓库根目录，完成 Gradle 同步，选择 `app` 运行。

Windows PowerShell

```powershell
.\gradlew.bat assembleDebug testDebugUnitTest
```

macOS / Linux

```sh
./gradlew assembleDebug testDebugUnitTest
```

调试安装包位于 `app/build/outputs/apk/debug/Tripbell.apk`。源码位于 [app/src/main](app/src/main)，测试位于 [app/src/test](app/src/test)。

## English

Tripbell is an Android trip planner for visitors to China. Plan ticket purchases before departure, follow a daily itinerary, and get reminders before hotel arrival. Switch between English and Simplified Chinese from the home screen or Settings.

- **Itineraries** cover pre-trip tasks, overnight travel, hotels, ticket purchases, train journeys, visits and custom plans.
- **Beijing time** is used for scheduling. The app also shows local time when the device is in another time zone.
- **Reminders** can be set before an event, at its start or at a specific time. Important alarms support snoozing for 5, 10 or 15 minutes.
- **Offline storage** uses Room. Password-protected backups can be exported, reviewed and imported in Settings.
- **Travel details** include a large Chinese address display for drivers and optional booking links that open in a browser.

For example, set a ticket purchase for 8:00 PM Beijing time and an alarm for 7:55 PM. After buying the ticket, mark the task complete and create a linked visit.

### Alarm permissions

Enable notifications and exact alarms in Settings, then use **Test alarm**. If exact alarms are unavailable, users can opt in to regular reminders that may arrive late. Alarm volume, Do Not Disturb and background restrictions affect delivery. Reopen the app after force-stopping it to check scheduled reminders.

### Build

Use JDK 17, Android SDK 36 and Build Tools 36.0.0. The minimum supported version is Android 8.0 (API 26). Open the repository root in Android Studio, sync Gradle and run the `app` configuration.

Run `./gradlew assembleDebug testDebugUnitTest` on macOS or Linux, or `.\gradlew.bat assembleDebug testDebugUnitTest` in Windows PowerShell. The debug APK is generated at `app/build/outputs/apk/debug/Tripbell.apk`.

## License · 许可证

[MIT](LICENSE)
