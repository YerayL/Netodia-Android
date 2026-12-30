# Netodia Android 0.1.1

这是 [HELPMEEADICE/Netodia](https://github.com/HELPMEEADICE/Netodia/tree/306b4a1037f5954843ee2a4092e7f2cd5f9bf307) 的独立 Android 移植版。应用使用原生 Java 控件和系统 MediaPlayer，沿用原项目图标、配色、播放模式及网易云账号接口设计。第三方客户端与网易云音乐无隶属关系。

最低系统 Android 4.1（API 16），编译和目标版本 API 35。应用 ID 为 `io.github.netodia`。不依赖 Google Play 服务，无需 Rust 运行时，不包含原生 CPU 专用库。

## 0.1.1 更新

修复高密度屏幕登录二维码左右被裁切的问题。二维码的 dp 尺寸只在创建位图时转换一次，显示区域会按弹窗可用宽度收缩并保持正方形。保留登录窗口防截屏设置。

## 使用

- 在「音乐库」点「扫描音乐」读取系统已索引的歌曲。也可以点「选择文件」手动添加。已有歌曲时，右上角菜单里保留了这两个入口。
- 在「发现」点「扫码登录」，用另一台设备上的网易云音乐扫码并确认。只有一台设备时，在登录框点「其他登录」，输入手机号和区号或邮箱及密码。服务端要求额外验证时请在官方客户端完成验证，或改用扫码。
- 登录后在「发现」横向滑动查看个人歌单、喜欢的音乐、每日推荐、最近播放、推荐歌单及排行榜。右上角可搜索，打开歌单可输入数字 ID 或含 ID 的链接。点歌曲启动应用内播放。歌单列表分批显示，播放队列默认包含当前页的歌曲。
- 在「发现」的账号管理或右上菜单里选择播放音质。默认标准，另有较高、极高和无损优先。下次请求播放时生效，实际格式由服务端和设备能力决定。
- 轻点迷你播放器可打开播放页。左下播放模式键依次切换顺序、列表循环、单曲循环、随机。右下打开队列。长按曲目可添加到本地歌单或设置为下一首。
- 点击「歌词」可加载当前云端曲目的歌词，或选择本机 LRC、TXT 文件。安卓 9 及更早版本会尝试读取有权限的同名歌词文件。点击带时间的歌词行可以定位。
- 播放页爱心、底部「歌单」和本机最近记录存储在本地。云端「我喜欢」和个人歌单从账号读取，本版不把本地收藏回写到网易云。退出登录后本机记录和歌曲标题仍保留。

## 旧系统的取舍

| 系统 | 文件访问与播放控制 | 账号 |
| --- | --- | --- |
| 4.1–4.3 | 内置只读文件选择器、媒体库扫描、通知栏操作 | 仅内存会话 |
| 4.4 | 支持系统文件选择和持久授权，实际取决于文件提供方 | 仅内存会话 |
| 5.0–5.1 | 增加系统媒体会话，支持锁屏和媒体按键 | 仅内存会话 |
| 6.0 及以上 | 按需请求媒体读取权限，Android 13 起请求音频读取权限 | 可选 Android Keystore 加密保存会话 |

4.1 是安装下限。系统证书、TLS 支持和播放器编解码器会影响联网和音频播放。旧设备推荐先选标准音质。4.x 的目录和登录请求会在设备支持时启用 TLS 1.2，流媒体由系统播放器处理。没有关闭证书校验或提供明文降级。系统时间或证书异常时，应优先校准时间、更新系统。无法建立安全连接时仍可播放本地音频。

可参考 Android 官方的[文件访问框架](https://developer.android.com/guide/topics/providers/document-provider)、[媒体会话](https://developer.android.com/reference/android/media/session/MediaSession)和[密钥存储](https://developer.android.com/reference/android/security/keystore/KeyGenParameterSpec)文档。

## 隐私与播放权限

应用仅在用户操作时申请媒体访问权。手动选择文件不需要授予整个曲库的读取权限。网络用于登录、封面、搜索、个人及公开曲库、歌词和按需播放。会话仅发送到固定的网易云账号和接口主机，播放地址不写入队列、历史或日志，媒体播放器不会收到账号 Cookie。二维码在设备上编码。账号输入框禁用状态保存，应用不保存密码。Android 6.0 以上可主动勾选本机加密保存登录状态，默认关闭。退出登录清除本机会话并尝试服务端注销。

云端需要本人账号授权。按服务端返回的账号、地区和歌曲权限判断能否播放，仅有试听权限的曲目会给出提示。应用不包含曲目或歌词资源，不提供破解、下载或解锁功能。网易云接口可能变化。

## 构建

建议安装 JDK 17 和 Android SDK Platform 35、Build Tools 35.0.0。项目包含 Gradle 8.11.1 Wrapper，使用 Android Gradle Plugin 8.9.2。设置 ANDROID_HOME 或用 Android Studio 打开根目录，首次构建需要可访问 Google Maven、Maven Central 和 Gradle 发行站。

Windows PowerShell

```powershell
.\gradlew.bat :app:assembleDebug :app:lintDebug
.\gradlew.bat :app:assembleRelease :app:lintRelease
```

macOS 或 Linux

```sh
sh gradlew :app:assembleDebug :app:lintDebug
sh gradlew :app:assembleRelease :app:lintRelease
```

调试包在 `app/build/outputs/apk/debug/`。发布构建生成 `app/build/outputs/apk/release/app-release-unsigned.apk`。使用 Android Studio 的签名向导或 SDK 的 apksigner 完成签名。为兼容 API 16 要保留 v1 签名。此次 APK 用本机单独生成的测试发布证书签名，源码包不含私钥。更换签名后不能覆盖已有安装，卸载会清空本机歌单和记录。

## 验证

在 Windows 上运行离线测试前先完成 assembleRelease，准备 org.json 的 json-20240303.jar。在项目根目录执行

```powershell
.\tests\run.ps1 -JsonJar '路径\json-20240303.jar'
```

测试专用的 Build、Base64 替身只在 tests 下，正式 APK 不包含它们。详见 [验证记录](VERIFICATION.md)。

## 范围和许可

本版重点为账号登录、曲库、本地及云端播放。没有移植全部桌面功能，例如标签写入、桌面悬浮歌词、ReplayGain、无缝切歌、均衡器和听歌时长上报。不能保证所有厂商固件、蓝牙外设、受限曲目或第三方接口均可用。

上游 Netodia 基于 Kenan Salar 的 [Melodia / Tunebirch](https://github.com/KenanSalar/Tunebirch)。Copyright © 2026 Kenan Salar 及贡献者。移植版使用 AGPL-3.0-or-later，见 [LICENSE](LICENSE)。上游代码来源包括 netodia-net 的客户端协议、netodia-app 的本地歌词处理，以及 assets/icons/netodia.png。ZXing Core 3.3.3 用于二维码编码，Gradle Wrapper 用于构建，均采用 Apache 2.0，见 [Apache-2.0.txt](Apache-2.0.txt)。

## 模拟器截图

下图为 4.4.2 的曲库与播放页，以及 4.1.2 的 320×480 小屏歌词页，使用静音测试文件。

<img src="docs/library.png" width="232" alt="曲库"> <img src="docs/player.png" width="232" alt="播放"> <img src="docs/lyrics-api16.png" width="206" alt="小屏歌词">
