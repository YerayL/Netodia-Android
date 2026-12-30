// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import java.util.Map;

/** English UI text. Keys preserve the original spacing and format placeholders. */
final class English {
    private English() {}

    static void add(Map<String,String> m) {
        // AccountLogin
        m.put("登录网易云音乐", "Sign in to NetEase Cloud Music");
        m.put("此为第三方客户端。登录请求直连网易云，不保存密码。建议优先使用扫码登录。", "Netodia is a third-party app. Sign-in requests go directly to NetEase. Your password is never saved. We recommend using a QR code.");
        m.put("区号", "Country code");
        m.put("手机号或邮箱", "Phone number or email");
        m.put("密码", "Password");
        m.put("加密保存登录状态", "Encrypt and save this session");
        m.put("仅在本次应用进程中登录", "Stay signed in for this session only");
        m.put("取消", "Cancel");
        m.put("登录", "Sign in");
        m.put("请检查手机号和区号，或输入邮箱", "Check the country code and phone number, or use an email address");
        m.put("请输入密码", "Enter your password");
        m.put("设备无法建立安全会话", "This device could not start a secure session");
        m.put("正在登录…", "Signing in…");
        m.put("安全连接失败，请检查系统日期和证书", "Secure connection failed. Check the system date and certificates.");
        m.put("登录失败，请检查网络或改用扫码登录", "Sign-in failed. Check your connection or use a QR code.");

        // AudioSettings
        m.put("关闭", "Off");
        m.put("按单曲", "Track");
        m.put("按专辑", "Album");
        m.put("播放服务正在启动", "Starting the player…");
        m.put("本曲结束", "End of track");
        m.put(" 分钟", " min");
        m.put("播放速度  ·  ", "Playback speed  ·  ");
        m.put("睡眠定时  ·  ", "Sleep timer  ·  ");
        m.put("均衡器  ·  ", "Equalizer  ·  ");
        m.put("播放增益  ·  ", "ReplayGain  ·  ");
        m.put("本地曲目衔接  ·  ", "Local transitions  ·  ");
        m.put("播放频谱  ·  ", "Spectrum  ·  ");
        m.put("首选输出  ·  ", "Audio output  ·  ");
        m.put("跟随系统", "System default");
        m.put("音频与播放", "Audio and playback");
        m.put("倍速播放需要 Android 6.0 或以上版本", "Playback speed requires Android 6.0 or later");
        m.put("播放速度", "Playback speed");
        m.put("本地曲目衔接", "Local track transitions");
        m.put("指定输出设备需要 Android 9 或以上版本", "Output selection requires Android 9 or later");
        m.put("开启", "On");
        m.put("普通播放", "Standard");
        m.put("无缝播放", "Gapless");
        m.put("交叉淡化 ", "Crossfade ");
        m.put(" 秒", " s");
        m.put("本曲结束时停止", "Stop after this track");
        m.put("10 分钟", "10 min");
        m.put("15 分钟", "15 min");
        m.put("30 分钟", "30 min");
        m.put("45 分钟", "45 min");
        m.put("60 分钟", "60 min");
        m.put("90 分钟", "90 min");
        m.put("自定义时间", "Custom timer");
        m.put("睡眠定时", "Sleep timer");
        m.put("输入 1 至 720 分钟", "Enter 1 to 720 minutes");
        m.put("开始", "Start");
        m.put("请输入 1 至 720 之间的整数", "Enter a whole number from 1 to 720");
        m.put("单曲增益", "Track gain");
        m.put("专辑增益", "Album gain");
        m.put("前级调整  ·  ", "Preamp  ·  ");
        m.put("读取本地 ReplayGain 标签", "Use local ReplayGain tags");
        m.put("前级调整", "Preamp");
        m.put("没有增益标签的曲目保持原音量", "Tracks without gain tags keep their original volume");
        m.put("本次播放的首选输出", "Preferred output for this session");
        m.put("无法获取音频输出设备", "Could not list audio devices");
        m.put("请在歌曲播放期间调整均衡器", "Play a track to adjust the equalizer");
        m.put("设备或当前输出不支持均衡器", "This device or output does not support the equalizer");
        m.put("全部归零", "Flat");
        m.put("均衡器", "Equalizer");
        m.put("完成", "Done");
        m.put("关闭效果", "Disable");
        m.put("预设", "Presets");
        m.put("均衡器预设", "Equalizer presets");
        m.put("该预设暂不可用", "Preset unavailable");
        m.put("无法读取均衡器参数", "Could not load equalizer settings");
        m.put("启用频谱", "Enable spectrum");
        m.put("仅分析当前播放器的音频输出，不录制麦克风，也不保存音频。系统可能要求录音权限。", "The spectrum analyzes this player’s output only. It does not record the microphone or save audio. Android may ask for recording permission.");
        m.put("启用", "Enable");
        m.put("未取得频谱分析权限，播放仍可继续", "Recording permission was denied. Playback can continue.");
        m.put("频谱不可用，请检查录音权限和设备支持", "Spectrum unavailable. Check recording permission and device support.");

        // AudioTags
        m.put("请使用本地音频", "Choose a local audio file");
        m.put("无法读取音频文件", "Could not read the audio file");
        m.put("ID3 标签过大", "ID3 tag is too large");
        m.put("标签长度无效", "Invalid tag length");
        m.put("ID3 长度无效", "Invalid ID3 length");
        m.put("ID3 帧数超限", "Too many ID3 frames");
        m.put("ID3 帧无效", "Invalid ID3 frame");
        m.put("暂不支持此版本的 ID3 标签", "Unsupported ID3 version");
        m.put("仅支持标准 MP3 文件", "Only standard MP3 files are supported");
        m.put("标签过大，请更换封面", "Tag too large. Choose a smaller cover image.");

        // CloudCatalog
        m.put("未知歌手", "Unknown artist");
        m.put("请缩短搜索词", "Use a shorter search term");
        m.put("未能读取搜索结果", "Could not load search results");
        m.put("无效的歌单编号", "Invalid playlist ID");
        m.put("无法访问此歌单", "Could not open this playlist");
        m.put("云音乐数据格式有变，请稍后重试", "The NetEase response format changed. Try again later.");
        m.put(" 首", " tracks");
        m.put("无法读取云音乐列表", "Could not load the NetEase list");
        m.put("没有可用封面", "No cover available");
        m.put("此列表过大，请在网易云音乐中打开", "This list is too large. Open it in NetEase Cloud Music.");
        m.put("云音乐暂时无法提供此内容", "This content is temporarily unavailable");
        m.put("无法读取云音乐数据", "Could not read NetEase data");
        m.put("云音乐服务暂时不可用", "NetEase Cloud Music is temporarily unavailable");
        m.put("返回内容过大", "Response too large");
        m.put("封面格式不支持", "Unsupported cover format");
        m.put("此设备不支持 TLS 1.2", "This device does not support TLS 1.2");

        // CloudExtras
        m.put("找不到歌单", "Playlist not found");
        m.put("请刷新喜欢列表", "Refresh your liked songs");
        m.put("无效的歌曲编号", "Invalid track ID");
        m.put("专辑", "Album");
        m.put("歌手", "Artist");
        m.put("找不到详情", "Details unavailable");
        m.put("歌手 · 热门歌曲", "Artist · Top tracks");
        m.put("无法确认收藏状态", "Could not verify saved status");
        m.put("无效编号", "Invalid ID");
        m.put("不支持这项操作", "Unsupported action");
        m.put("歌曲信息已改变", "Track details changed");
        m.put("请先在网易云音乐喜欢一些歌曲", "Like some tracks in NetEase Cloud Music first");
        m.put("请选择一首网易云歌曲", "Choose a NetEase track");
        m.put("无法读取漫游列表", "Could not load the radio queue");

        // CloudListen
        m.put("没有有效的播放时长", "No valid listening duration");
        m.put("云端未确认听歌记录", "NetEase did not confirm the listening history update");
        m.put("回执过大", "Receipt too large");
        m.put("无法处理听歌记录", "Could not process listening history");
        m.put("听歌记录格式错误", "Invalid listening history format");

        // CloudMusic
        m.put("推荐歌单", "Recommended");
        m.put("排行榜", "Charts");
        m.put("我的歌单", "My playlists");
        m.put("每日推荐", "Daily picks");
        m.put("最近播放", "Recently played");
        m.put("我喜欢", "Liked songs");
        m.put("收藏歌单", "Saved playlists");
        m.put("创建歌单", "Created playlists");
        m.put("收藏专辑", "Saved albums");
        m.put("收藏歌手", "Followed artists");
        m.put("私人漫游", "Personal FM");
        m.put("心动模式", "Heartbeat");
        m.put("私人雷达", "Personal Radar");
        m.put("标准 · 128 kbps", "Standard · 128 kbps");
        m.put("较高 · 192 kbps", "High · 192 kbps");
        m.put("极高 · 320 kbps", "Very high · 320 kbps");
        m.put("无损优先", "Prefer lossless");
        m.put("本机安全存储不可用，本次仅在内存中登录", "Secure storage unavailable. You’ll stay signed in only for this session.");
        m.put("登录状态已改变", "Sign-in status changed");
        m.put("请先在「发现」中登录网易云音乐", "Sign in to NetEase Cloud Music in Discover first");
        m.put("登录状态已改变，请重新登录", "Session changed. Sign in again.");
        m.put("歌曲编号无效", "Invalid track ID");
        m.put("登录已失效，请在「发现」中重新登录", "Session expired. Sign in again in Discover.");
        m.put("无法读取播放信息", "Could not load playback information");
        m.put("当前账号或所在地区无法播放此歌曲", "Your account or region cannot play this track");
        m.put("当前账号仅可试听，未获得完整播放权限", "Your account has preview access only. Full playback is unavailable.");
        m.put("无法验证网易云播放地址", "Could not verify the playback address");
        m.put("无法读取歌词", "Could not load lyrics");
        m.put("无法读取网易云音乐列表", "Could not load the NetEase list");

        // CloudPanel
        m.put("播放器正在初始化，请稍后重试", "The player is starting. Try again shortly.");
        m.put("登录已失效，请退出后重新登录", "Session expired. Sign out and sign in again.");
        m.put("云音乐暂不可用，请稍后重试", "NetEase Cloud Music is unavailable. Try again later.");
        m.put("正在读取喜欢状态…", "Checking liked songs…");
        m.put("网易云音乐中已喜欢这首歌", "Already liked on NetEase");
        m.put("已加入网易云「我喜欢」", "Added to NetEase liked songs");
        m.put("已取消网易云喜欢", "Removed from NetEase liked songs");
        m.put("未能确认喜欢状态，请刷新后查看", "Could not verify the like. Refresh to check.");
        m.put("取消网易云喜欢", "Unlike on NetEase");
        m.put("加入网易云「我喜欢」", "Like on NetEase");
        m.put("下一首播放", "Play next");
        m.put("添加到队列", "Add to queue");
        m.put("添加到本机歌单", "Add to local playlist");
        m.put("查看专辑", "View album");
        m.put("查看歌手", "View artist");
        m.put("播放相似歌曲", "Play similar tracks");
        m.put("开启心动模式", "Start Heartbeat");
        m.put("复制歌曲信息", "Copy track info");
        m.put("歌曲信息", "Track info");
        m.put("从本机列表移除", "Remove from local list");
        m.put("账号已改变，请重新选择", "Account changed. Select again.");
        m.put("已设为下一首", "Playing next");
        m.put("已加入播放队列", "Added to queue");
        m.put("歌名", "Title");
        m.put("歌手 - 歌名", "Artist - Title");
        m.put("已复制", "Copied");
        m.put("\n网易云歌曲 ID  ", "\nNetEase track ID  ");
        m.put("正在读取曲目信息…", "Loading track details…");
        m.put("这首歌暂无相关信息", "No details available for this track");
        m.put("选择歌手", "Choose an artist");
        m.put("正在读取专辑…", "Loading album…");
        m.put("正在读取歌手…", "Loading artist…");
        m.put("全部播放", "Play all");
        m.put("读取中…", "Loading…");
        m.put("歌曲选项", "Track options");
        m.put("查询收藏", "Check saved status");
        m.put("取消收藏", "Remove from saved");
        m.put("已取消收藏", "Removed from saved");
        m.put("已收藏至网易云音乐", "Saved to NetEase");
        m.put("未能确认操作结果，请刷新查看", "Could not verify the change. Refresh to check.");
        m.put("正在查找相似歌曲…", "Finding similar tracks…");
        m.put("正在准备漫游…", "Starting radio…");
        m.put("暂无可用推荐", "No recommendations available");
        m.put("网易云歌词关联", "NetEase lyrics link");
        m.put("重新匹配", "Match again");
        m.put("取消关联", "Unlink");
        m.put("在网易云搜索歌词", "Search NetEase for lyrics");
        m.put("歌名或歌手", "Title or artist");
        m.put("搜索", "Search");
        m.put("正在查找匹配曲目…", "Finding matching tracks…");
        m.put("没有找到匹配曲目", "No matching tracks");
        m.put("选择匹配的版本", "Choose a matching version");
        m.put("已关联网易云歌曲", "Linked to NetEase track");

        // CloudQueue
        m.put("未能载入其余曲目，已保留当前队列", "Could not load the remaining tracks. Your current queue is unchanged.");

        // CloudSession
        m.put("无法获取安全随机数", "Secure random numbers are unavailable");
        m.put("登录已失效，请重新扫码", "Session expired. Scan again.");
        m.put("登录未获确认，请在网易云音乐完成验证或改用扫码登录", "Sign-in not confirmed. Complete verification in NetEase or try a QR code.");
        m.put("网易云用户", "NetEase user");
        m.put("请先退出当前账号", "Sign out of the current account first");
        m.put("请输入完整邮箱地址", "Enter a complete email address");
        m.put("请分别填写国家或地区代码和手机号", "Enter the country code and phone number separately");
        m.put("无法创建登录请求，请改用扫码登录", "Could not start sign-in. Try a QR code.");
        m.put("未能完成登录，请检查网络或改用扫码登录", "Could not sign in. Check your connection or try a QR code.");
        m.put("无法读取密码，请重新输入", "Could not read the password. Enter it again.");
        m.put("无法创建扫码请求", "Could not start QR sign-in");
        m.put("无法获取二维码，请重试", "Could not load the QR code. Try again.");
        m.put("无法确认扫码请求", "Could not verify the QR sign-in request");
        m.put("无效的请求路径", "Invalid request path");
        m.put("云音乐服务暂时不可用（HTTP ", "NetEase service unavailable (HTTP ");
        m.put("）", ")");
        m.put("云音乐数据过大", "NetEase response too large");
        m.put("请检查账号和密码，或改用扫码登录", "Check your account and password or try a QR code");
        m.put("云音乐服务未接受请求（", "NetEase rejected the request (");
        m.put("无法处理云音乐登录数据", "Could not process NetEase sign-in data");

        // FolderLibrary
        m.put("＋  添加音乐文件夹", "＋  Add music folder");
        m.put("监听文件变化  ·  ", "Watch for changes  ·  ");
        m.put("已开启", "On");
        m.put("已关闭", "Off");
        m.put("重新扫描全部文件夹", "Rescan all folders");
        m.put("音乐文件夹", "Music folders");
        m.put("收到变化通知或回到应用后自动刷新", "Refresh automatically when files change or you return to the app");
        m.put("已关闭自动刷新", "Auto-refresh disabled");
        m.put("系统缺少文件夹选择器，请使用扫描本地音乐", "No folder picker. Use Scan local music instead.");
        m.put("无法保留目录读取授权，请另选文件夹", "Could not retain folder access. Choose another folder.");
        m.put("扫描音乐文件夹", "Scan music folders");
        m.put("正在读取目录…", "Reading folder…");
        m.put("取消扫描", "Cancel scan");
        m.put("正在整理第 ", "Indexing track ");
        m.put(" 首歌曲…", "…");
        m.put("目录读取失败，请重新授权或选择更小的文件夹", "Could not read the folder. Grant access again or choose a smaller folder.");
        m.put("已更新 ", "Updated ");
        m.put(" 个文件夹", " folders");
        m.put("浏览歌曲  ·  ", "Browse tracks  ·  ");
        m.put("重新扫描  ·  ", "Rescan  ·  ");
        m.put("移出音乐库", "Remove from library");
        m.put("移出「", "Remove “");
        m.put("」？", "”?");
        m.put("保留原文件和歌单。系统媒体库已收录的歌曲仍可见。", "Original files and playlists will be kept. Tracks in the system media library will still appear.");
        m.put("移出", "Remove");
        m.put("返回", "Back");
        m.put("移出失败", "Could not remove folder");
        m.put("没有可播放的歌曲，请重新扫描", "No playable tracks. Scan again.");
        m.put("全部歌曲", "All tracks");
        m.put("播放全部", "Play all");
        m.put("批量编辑", "Batch edit");

        // FolderScanner
        m.put("子目录过多，请选择更小的文件夹", "Too many subfolders. Choose a smaller folder.");
        m.put("文件夹层级过多", "Folder nesting is too deep");
        m.put("歌曲过多，请选择更小的文件夹", "Too many tracks. Choose a smaller folder.");
        m.put("，", ", ");
        m.put(" 个文件读取失败", " files could not be read");
        m.put("无法读取文件夹", "Could not read folder");
        m.put("无法读取授权目录", "Could not read the selected folder");
        m.put("文件夹尚未就绪", "Folder not ready");

        // LegacyPicker
        m.put("返回上一级", "Up one level");
        m.put("选择 M3U 歌单", "Choose M3U playlist");
        m.put("选择封面", "Choose cover");
        m.put("选择音乐文件夹", "Choose music folder");
        m.put("选择歌词文件", "Choose lyrics file");
        m.put("选择音频文件", "Choose audio file");
        m.put("取消选择", "Cancel selection");
        m.put("添加此文件夹", "Add this folder");
        m.put("存储位置", "Storage");
        m.put("正在读取…", "Loading…");
        m.put("未找到可读取的存储设备", "No readable storage found");
        m.put("将扫描此文件夹中的音乐", "Music in this folder will be scanned");
        m.put("这里没有 M3U 或 M3U8 文件", "No M3U or M3U8 files here");
        m.put("这里没有可选的图片", "No images to select here");
        m.put("这里没有 LRC 或 TXT 文件", "No LRC or TXT files here");
        m.put("这里没有可选的音频文件", "No audio files to select here");
        m.put("文件夹，", "Folder, ");
        m.put("文件，", "File, ");
        m.put("文件已移动或无法读取", "File moved or unreadable");
        m.put("无法读取此位置，请检查存储卡", "Could not open this location. Check your storage card.");

        // LibraryTools
        m.put("请选择本地歌曲", "Choose a local track");

        // LocalLibrary
        m.put("无法打开系统媒体库", "Could not open the system media library");
        m.put("未知专辑", "Unknown album");
        m.put("无法读取系统媒体库", "Could not read the system media library");
        m.put("未命名音频", "Untitled audio");
        m.put("请选择本机音频文件", "Choose an audio file on this device");
        m.put("文件不含可播放的音频", "No playable audio in this file");
        m.put("音频文件无法读取，或系统不支持该格式", "File unreadable or format unsupported");
        m.put("无法打开音频文件", "Could not open the audio file");

        // Lyrics
        m.put("请选择本机歌词文件", "Choose a lyrics file on this device");
        m.put("无法打开歌词文件", "Could not open the lyrics file");
        m.put("无法读取歌词文件", "Could not read the lyrics file");
        m.put("歌词文件不能超过 512 KB", "Lyrics files must be 512 KB or smaller");
        m.put("请选择文本歌词文件", "Choose a plain-text lyrics file");
        m.put("歌词单行过长", "Lyrics line too long");
        m.put("歌词行数过多", "Too many lines of lyrics");

        // PlayerService
        m.put("顺序播放", "In order");
        m.put("列表循环", "Repeat all");
        m.put("单曲循环", "Repeat one");
        m.put("随机播放", "Shuffle");
        m.put("云端歌曲暂不可用，请检查登录状态、网络或播放权限", "Track unavailable. Check your sign-in, connection and playback access.");
        m.put("没有新的推荐歌曲，请稍后重试", "No new recommendations. Try again later.");
        m.put("当前设备或格式不支持所选倍速", "This device or format does not support the selected speed");
        m.put("系统无法切换到此输出设备", "Could not switch to this output");
        m.put("该音频暂时无法调整进度", "Seeking is unavailable for this track");
        m.put("当前设备或格式不支持所选倍速，已恢复原速", "Selected speed unsupported. Switched to normal speed.");
        m.put("无法播放此音频，正在尝试下一首", "Cannot play this file. Trying the next track.");
        m.put("无法播放，请检查文件、读取权限或设备支持的格式", "Playback failed. Check file access and format support.");
        m.put("无法启动后台播放，请返回应用重试", "Could not start background playback. Return to the app and try again.");
        m.put("暂时无法取得音频焦点，请稍后再试", "Could not get audio focus. Try again shortly.");
        m.put("正在缓冲…", "Buffering…");
        m.put("停止", "Stop");
        m.put("上首", "Prev");
        m.put("上一首", "Previous");
        m.put("暂停", "Pause");
        m.put("继续", "Resume");
        m.put("下首", "Next");
        m.put("下一首", "Next");
        m.put("音乐播放", "Music playback");
        m.put("无法保存当前播放队列", "Could not save the play queue");

        // QrLogin
        m.put("网易云音乐登录二维码", "NetEase sign-in QR code");
        m.put("正在获取登录二维码…", "Loading QR code…");
        m.put("在此设备加密保存登录状态", "Encrypt and save this session on this device");
        m.put("本次登录仅在应用进程内有效", "Stay signed in for this session only");
        m.put("其他登录", "Other options");
        m.put("刷新", "Refresh");
        m.put("此设备无法建立安全会话", "This device could not start a secure session");
        m.put("使用另一台设备的网易云音乐扫一扫", "Scan with NetEase Cloud Music on another device");
        m.put("已扫码，请在网易云音乐中确认登录", "Code scanned. Confirm sign-in in NetEase Cloud Music.");
        m.put("已授权，正在读取账号…", "Authorized. Loading account…");
        m.put("二维码已过期，请刷新", "QR code expired. Refresh to try again.");
        m.put("登录未获确认，请刷新后重试", "Sign-in not confirmed. Refresh and try again.");
        m.put("登录服务暂不可用，请检查网络后刷新", "Sign-in unavailable. Check your connection and refresh.");

        // TagEditor
        m.put("专辑歌手", "Album artist");
        m.put("流派", "Genre");
        m.put("年份", "Year");
        m.put("曲序 / 总数", "Track / total");
        m.put("碟号 / 总数", "Disc / total");
        m.put("作曲", "Composer");
        m.put("作词", "Lyricist");
        m.put("指挥", "Conductor");
        m.put("混音", "Remixer");
        m.put("调性", "Key");
        m.put("副标题", "Subtitle");
        m.put("分组", "Grouping");
        m.put("语言", "Language");
        m.put("唱片公司", "Label");
        m.put("版权", "Copyright");
        m.put("备注", "Comment");
        m.put("歌词 / LRC", "Lyrics / LRC");
        m.put("\n网易云音乐 · ", "\nNetEase · ");
        m.put("无法读取文件信息", "Could not read file details");
        m.put("\n\n时长  ", "\n\nDuration  ");
        m.put("\n编码  ", "\nCodec  ");
        m.put("\n码率  ", "\nBitrate  ");
        m.put("\n采样率  ", "\nSample rate  ");
        m.put("\n位深  ", "\nBit depth  ");
        m.put("\n声道  ", "\nChannels  ");
        m.put("\n文件大小  %.2f MiB", "\nFile size  %.2f MiB");
        m.put("编辑标签", "Edit tags");
        m.put("还原", "Revert");
        m.put("清除曲库中的修改？", "Clear library edits?");
        m.put("恢复原始标签和封面，并清除此曲在应用内编辑的歌词。原文件不受影响。", "Restore the original tags and cover, and remove lyrics edited in the app for this track. The source file will stay intact.");
        m.put("只修改已填写的字段，原文件保留。", "Only fields you fill in will change. Original files will stay intact.");
        m.put("保存到曲库仅影响本机。另存 MP3 会生成包含新标签的副本。", "Library edits stay on this device. Save MP3 creates a copy with the new tags.");
        m.put("此格式支持修改曲库信息，原文件保持不变。", "For this format, edits apply only to your library. The source file will stay intact.");
        m.put("缺少图片选择器", "No image picker available");
        m.put("移除封面", "Remove cover");
        m.put("保留各曲原值", "Keep original values");
        m.put("编辑 ", "Edit ");
        m.put(" 首歌曲", " tracks");
        m.put("编辑歌曲信息", "Edit track info");
        m.put("保存到曲库", "Save to library");
        m.put("另存 MP3", "Save MP3");
        m.put("保留当前封面", "Keep current cover");
        m.put("将移除封面", "Cover will be removed");
        m.put("已选择新封面", "New cover selected");
        m.put("请输入四位年份", "Enter a four-digit year");
        m.put("请检查歌词格式和长度", "Check lyrics format and length");
        m.put("没有修改", "No changes");
        m.put("未能保存，请检查封面或存储空间", "Could not save. Check the cover image and available space.");
        m.put("选择本地歌词文件", "Choose local lyrics");
        m.put("编辑歌词", "Edit lyrics");
        m.put("清除手动歌词", "Clear custom lyrics");
        m.put("另存 LRC", "Save LRC");
        m.put("编辑标签与嵌入歌词", "Edit tags and embedded lyrics");
        m.put("歌词", "Lyrics");
        m.put("恢复自动读取？", "Restore automatic lyrics?");
        m.put("移除本应用中的手动编辑和文件关联。原歌词文件会保留。", "Remove edits and file links in this app. Your original lyrics file will be kept.");
        m.put("恢复", "Restore");
        m.put("可粘贴纯文本或带时间戳的 LRC", "Paste plain text or timestamped LRC");
        m.put("编辑本机歌词", "Edit local lyrics");
        m.put("保存", "Save");
        m.put("歌词不能为空或过长", "Lyrics are empty or too long");
        m.put("已保存本机歌词", "Local lyrics saved");
        m.put("保存失败", "Could not save");
        m.put(" - 已编辑.mp3", " - edited.mp3");
        m.put("无法准备导出，请检查空间", "Could not prepare export. Check available storage.");
        m.put("保存到应用目录？", "Save in app storage?");
        m.put("此系统没有文件保存器。副本只在 Netodia 内使用，卸载时一并删除。", "No file picker is available. This copy will only be accessible in Netodia and will be deleted if you uninstall the app.");
        m.put("已保存 MP3 副本", "MP3 copy saved");
        m.put("已保存歌词", "Lyrics saved");
        m.put("未能导出，请选择新的空文件并检查空间", "Export failed. Choose a new empty file and check available space.");
        m.put("目标文件不为空", "The destination file is not empty");
    }
}
