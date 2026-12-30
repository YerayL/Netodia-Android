# Netodia Android

[下载最新版 APK](https://github.com/YerayL/Netodia-Android/releases/latest) · [历史版本](https://github.com/YerayL/Netodia-Android/releases) · [验证记录](VERIFICATION.md) · [上游桌面版](https://github.com/HELPMEEADICE/Netodia)

这是 [HELPMEEADICE/Netodia](https://github.com/HELPMEEADICE/Netodia/tree/306b4a1037f5954843ee2a4092e7f2cd5f9bf307) 的独立 Android 移植版。应用使用原生 Java 控件和系统 MediaPlayer，沿用原项目图标、配色、播放模式及网易云账号接口设计。第三方客户端与网易云音乐无隶属关系。

最低系统 Android 4.1（API 16），编译和目标版本 API 35。应用 ID 为 `io.github.netodia`。不依赖 Google Play 服务，无需 Rust 运行时，不包含原生 CPU 专用库。

## 0.3.0 导航

<img src="docs/home.png" width="23%" alt="首页"> <img src="docs/radio.png" width="23%" alt="漫游"> <img src="docs/library.png" width="23%" alt="本地"> <img src="docs/me.png" width="23%" alt="我的">

以上为 Android 4.1.2 模拟器上的 320 × 480 小屏界面。首页使用独立测试包和样例歌单展示有数据时的布局，正式版只显示服务端实际返回的内容。

| 底栏 | 常用操作 |
| --- | --- |
| 首页 | 搜索云音乐、查看每日推荐、排行榜、歌单广场、私人雷达，或输入歌单 ID 与分享链接。点右上角波形按钮调整音频设置。 |
| 漫游 | 点「开始漫游」开始私人 FM，也可以先浏览漫游选曲、心动模式或私人雷达。当前是云端歌曲时可听相似歌曲。 |
| 本地 | 扫描设备、管理音乐文件夹和本机歌单，查看本机喜欢与播放记录。 |
| 我的 | 登录和管理账号，查看云端喜欢、最近播放、最常播放、创建与收藏的歌单、专辑及歌手。点右上角齿轮打开设置。 |

应用记住上次选择的底栏页面。在「本地」使用时可以离线浏览设备内的歌曲。进入首页时会请求推荐歌单和封面。未登录时也可以看见所有主要入口，需要账号的操作会提示登录。进入漫游页本身不会中断当前播放。

## 快速使用

1. 在「我的」点「登录网易云音乐」，通过另一台设备的网易云音乐扫码确认。也可以从「其他登录」使用手机号或邮箱及密码。需要二次验证时，请按服务方要求处理。
2. 在「首页」搜索歌曲或打开歌单。点曲目在应用内播放，服务端须允许完整播放。从歌单详情返回时会恢复上一层列表所在的位置。
3. 在「本地」扫描系统已索引的歌曲，或从右上角菜单选择文件、添加音乐文件夹。可按歌手、专辑、流派和文件夹浏览。长按歌曲可查看资料、编辑标签、匹配云端歌词和调整队列。
4. 点底部迷你播放器展开播放页。波形按钮打开「音频与播放」。封面与歌词可切换，点定时歌词可跳转，点「管理歌词」可编辑或关联文件。队列左侧的手柄支持拖动排序。
5. 在「本地 → 本机歌单」中创建普通或智能歌单。普通歌单支持重命名、自定义封面、排序和导出。智能歌单每次读取时按当前曲库重新筛选，可另存为普通歌单。M3U / M3U8 导入优先匹配已索引的 URI、歌曲资料和唯一标题，也识别本应用的云歌曲编号。未匹配项会跳过。导出文件可能含本地路径。
6. 「我的 → 右上角设置」中可选主题、强调色、语言、界面缩放、封面取色、歌词译文和罗马音。检查更新只查询本仓库的 GitHub Releases，由用户选择是否打开下载页。诊断文件只含版本、播放状态和数量。

## 功能和边界

- 云端歌曲的爱心与网易云账号同步，本地歌曲的爱心保存在设备上。支持专辑和歌手详情、收藏、私人漫游、心动模式、私人雷达、相似歌曲、列表内筛选与排序。普通云歌单支持跨页续接。默认请求 320 kbps，可改为标准、较高或无损优先。切换音质时可重新载入当前歌曲。
- 音频设置包含均衡器、ReplayGain、睡眠定时、无缝衔接或 1–10 秒交叉淡入淡出、频谱、倍速和首选输出。衔接只适用于可预加载的本地曲目。不同系统的效果器、解码和输出能力有差异。
- 本地曲库支持封面、歌词及多种标签字段和批量编辑。编辑默认保存在应用数据库中。支持为可处理的 MP3 另存带标签的副本，其他格式使用应用内修改。可选监听在应用前台接收变化并在返回时刷新。文件提供方可能不发送变化通知。
- 歌词支持 LRC、TXT、同名文件、内嵌歌词和网易云歌词，云端翻译和罗马音以服务端返回为准。桌面专属的窗口管理、系统托盘、全局快捷键及桌面安装包不属于 Android 版。Android 使用通知栏、迷你播放器及系统媒体会话。

## 兼容性

| 系统 | 功能差异 |
| --- | --- |
| Android 4.1–4.3 | 内置文件选择器、系统媒体库、通知栏播放控制。无额外系统文件提供方时，导出到应用目录。ReplayGain 仅支持衰减。 |
| Android 4.4+ | 支持系统文档选择器和可用的正增益效果器。 |
| Android 5.0+ | 支持目录授权、系统媒体会话、锁屏控制及媒体按键。 |
| Android 6.0+ | 按需申请媒体权限，可选用系统密钥库加密保存会话。支持 0.5–2 倍速。 |
| Android 9+ | 可选首选音频输出，最终路由由系统决定。 |
| Android 13+ | 扫描申请音频读取权限。 |

4.1 是安装下限。Android 6.0 以下仅在进程内保存登录状态。旧设备的证书、TLS、系统播放器、内存和编解码器会影响云端功能，推荐先选标准音质。无法建立安全连接时仍能使用本地曲库。应用不提供绕过授权或解锁曲目的功能，不附带音乐或歌词资源。

## 隐私与权限

- 读取音频权限用于扫描本地媒体库，可改为手动选择文件。音频设置权限用于效果器。可选频谱使用系统 Visualizer，分析本应用的播放会话。频谱默认关闭，系统可能需要录音权限。应用不采集麦克风输入或保存波形。
- 网易云的登录、曲库、封面、搜索、歌词和播放需要网络。为本地歌曲匹配云端歌词时会发送用户确认的搜索词。听歌时长上报默认关闭，开启后仅针对已登录的云端播放。服务端可能不计入统计。
- 二维码在本机编码。密码不保存，登录会话不会附在播放器请求中。退出后清除登录状态，保留本机记录和歌单。操作账号收藏会修改云端数据。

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

调试包在 `app/build/outputs/apk/debug/`。发布构建生成 `app/build/outputs/apk/release/app-release-unsigned.apk`。使用 Android Studio 的签名向导或 SDK 的 apksigner 完成签名。为兼容 API 16 要保留 v1 签名。GitHub Releases 中的 APK 使用项目独立证书签名，源码包不含私钥。更换签名后不能覆盖已有安装，卸载会清空本机歌单和记录。

## 验证

在 Windows 上运行离线测试前先完成 assembleRelease，准备 org.json 的 json-20240303.jar。在项目根目录执行

```powershell
.\tests\run.ps1 -JsonJar '路径\json-20240303.jar'
```

测试专用的 Build、Base64 替身只在 tests 下，正式 APK 不包含它们。详见 [验证记录](VERIFICATION.md)。

## 项目来源与许可

上游 Netodia 基于 Kenan Salar 的 [Melodia / Tunebirch](https://github.com/KenanSalar/Tunebirch)。Copyright © 2026 Kenan Salar 及贡献者。移植版使用 AGPL-3.0-or-later，见 [LICENSE](LICENSE)。上游代码来源包括 netodia-net 的客户端协议、netodia-app 的本地歌词处理，以及 assets/icons/netodia.png。ZXing Core 3.3.3 用于二维码编码，Gradle Wrapper 用于构建，均采用 Apache 2.0，见 [Apache-2.0.txt](Apache-2.0.txt)。

## 播放页

以下是 0.2.0 以来使用的播放和歌词界面，截图使用静音测试文件和自编测试文字。

<img src="docs/player.png" width="220" alt="播放"> <img src="docs/lyrics-api16.png" width="220" alt="歌词">
