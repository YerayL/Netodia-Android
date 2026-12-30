// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import android.annotation.TargetApi;
import android.app.AlertDialog;
import android.content.*;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.widget.ListView;
import java.util.*;
import java.util.concurrent.*;

/** User-managed folders. Changes are coalesced and scans are serialized. */
@SuppressWarnings("deprecation")
final class FolderLibrary {
    private final LibraryTools tools;
    private final MainActivity a;
    private final Runnable rescan;
    private final SharedPreferences prefs;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final List<FileObserver> watchers=new ArrayList<>();
    private boolean started;
    private int watchGeneration;
    private final ContentObserver observer=new ContentObserver(main) {
        @Override public void onChange(boolean self) { schedule(); }
    };
    private final Runnable reload=() -> watchScan();

    FolderLibrary(LibraryTools tools,Runnable rescan) {
        this.tools=tools;
        this.a=tools.a;
        this.rescan=rescan;
        prefs=a.getSharedPreferences("folders",Context.MODE_PRIVATE);
    }

    private boolean watching() { return prefs.getBoolean("watch",false); }

    void start() {
        started=true;
        listen();
        if (watching()) schedule();
    }

    void stop() {
        started=false;
        detach();
    }

    void close() {
        stop();
        worker.shutdownNow();
    }

    private void detach() {
        watchGeneration++;
        main.removeCallbacksAndMessages(null);
        try { a.getContentResolver().unregisterContentObserver(observer); } catch (RuntimeException ignored) {}
        for (FileObserver watcher:watchers) watcher.stopWatching();
        watchers.clear();
    }

    private void observe(Uri uri) {
        try { a.getContentResolver().registerContentObserver(uri,true,observer); }
        catch (RuntimeException ignored) { /* Some providers do not broadcast changes. */ }
    }

    private void listen() {
        detach();
        if (!started || !watching()) return;
        int generation=watchGeneration;
        observe(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI);
        worker.execute(() -> {
            List<LocalIndex.Root> roots=tools.index.roots();
            tools.post(() -> {
                if (generation!=watchGeneration) return;
                for (LocalIndex.Root root:roots) {
                    Uri uri=Uri.parse(root.uri);
                    if ("content".equals(uri.getScheme())) observe(uri);
                    else if ("file".equals(uri.getScheme()) && uri.getPath()!=null) {
                        FileObserver watcher=new FileObserver(uri.getPath(),
                                FileObserver.CREATE|FileObserver.DELETE|FileObserver.MOVED_FROM|
                                        FileObserver.MOVED_TO|FileObserver.CLOSE_WRITE|FileObserver.DELETE_SELF) {
                            @Override public void onEvent(int event,String name) {
                                main.post(() -> { if (generation==watchGeneration) schedule(); });
                            }
                        };
                        watcher.startWatching();
                        watchers.add(watcher);
                    }
                }
            });
        });
    }

    private void schedule() {
        if (!started || !watching()) return;
        main.removeCallbacks(reload);
        main.postDelayed(reload,1600);
    }

    private void watchScan() {
        if (!started || !watching() || !tools.active()) return;
        rescan.run();
        worker.execute(() -> {
            boolean updated=false;
            for (LocalIndex.Root root:tools.index.roots()) {
                if (Thread.currentThread().isInterrupted()) return;
                try {
                    new FolderScanner(a,Uri.parse(root.uri),null).run();
                    updated=true;
                } catch (Exception ignored) { /* Unmounted cards retain the last successful index. */ }
            }
            if (updated) tools.post(tools.changed);
        });
    }

    void show() {
        worker.execute(() -> {
            List<LocalIndex.Root> roots=tools.index.roots();
            tools.post(() -> {
                List<String> options=new ArrayList<>();
                options.add(Lang.t("＋  添加音乐文件夹"));
                options.add(Lang.t("监听文件变化  ·  ")+(watching() ? Lang.t("已开启") : Lang.t("已关闭")));
                if (!roots.isEmpty()) options.add(Lang.t("重新扫描全部文件夹"));
                for (LocalIndex.Root r:roots) options.add(r.name+"   ·   "+r.count+Lang.t(" 首"));
                tools.dialog(new AlertDialog.Builder(a).setTitle(Lang.t("音乐文件夹"))
                        .setItems(options.toArray(new String[0]),(d,i) -> {
                            if (i==0) choose();
                            else if (i==1) {
                                boolean enabled=!watching();
                                prefs.edit().putBoolean("watch",enabled).apply();
                                listen();
                                if (enabled) schedule();
                                a.toast(enabled ? Lang.t("收到变化通知或回到应用后自动刷新") : Lang.t("已关闭自动刷新"));
                                show();
                            } else if (i==2) {
                                List<Uri> directories=new ArrayList<>();
                                for (LocalIndex.Root r:roots) directories.add(Uri.parse(r.uri));
                                scan(directories);
                            }
                            else options(roots.get(i-3));
                        }).setNegativeButton(Lang.local("关闭","Close"),null));
            });
        });
    }

    private void choose() {
        if (Build.VERSION.SDK_INT<21) { LegacyPicker.showFolder(a); return; }
        Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                .addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .putExtra(Intent.EXTRA_LOCAL_ONLY,true);
        try { a.startActivityForResult(intent,LibraryTools.FOLDER); }
        catch (ActivityNotFoundException | SecurityException unavailable) {
            if (Build.VERSION.SDK_INT<29) LegacyPicker.showFolder(a);
            else a.toast(Lang.t("系统缺少文件夹选择器，请使用扫描本地音乐"));
        }
    }

    void add(Intent data) {
        Uri uri=data.getData();
        if ("content".equals(uri.getScheme())) {
            if (Build.VERSION.SDK_INT<21) return;
            try { Grants.hold(a,uri,true); }
            catch (RuntimeException denied) { a.toast(Lang.t("无法保留目录读取授权，请另选文件夹")); return; }
        }
        scan(Collections.singletonList(uri));
    }

    @TargetApi(21)
    private static final class Grants {
        static void hold(Context c,Uri uri,boolean retain) {
            int read=Intent.FLAG_GRANT_READ_URI_PERMISSION;
            if (retain) c.getContentResolver().takePersistableUriPermission(uri,read);
            else c.getContentResolver().releasePersistableUriPermission(uri,read);
        }
    }

    private void scan(List<Uri> selections) {
        AlertDialog progress=tools.dialog(new AlertDialog.Builder(a).setTitle(Lang.t("扫描音乐文件夹"))
                .setMessage(Lang.t("正在读取目录…")).setNegativeButton(Lang.t("取消扫描"),null));
        Future<?> task=worker.submit(() -> {
            int done=0;
            String text="";
            for (Uri root:selections) {
                if (Thread.currentThread().isInterrupted()) return;
                try {
                    text=new FolderScanner(a,root,n -> tools.post(() -> {
                        if (progress.isShowing()) progress.setMessage(Lang.t("正在整理第 ")+n+Lang.t(" 首歌曲…"));
                    })).run();
                    done++;
                } catch (Exception e) {
                    text=Lang.t("目录读取失败，请重新授权或选择更小的文件夹");
                }
            }
            String summary=selections.size()==1 ? text : Lang.t("已更新 ")+done+" / "+selections.size()+Lang.t(" 个文件夹");
            tools.post(() -> {
                if (progress.isShowing()) { progress.dismiss(); a.toast(summary); }
                tools.changed.run();
                listen();
            });
        });
        progress.setOnCancelListener(d -> {task.cancel(true);tools.changed.run();});
        progress.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v -> progress.cancel());
    }

    private void options(LocalIndex.Root r) {
        String when=java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT,java.text.DateFormat.SHORT)
                .format(new Date(r.updated));
        tools.dialog(new AlertDialog.Builder(a).setTitle(r.name)
                .setItems(new String[]{Lang.t("浏览歌曲  ·  ")+r.count+Lang.t(" 首"),Lang.t("全部加入播放队列"),Lang.t("重新扫描  ·  ")+when,Lang.t("移出音乐库")},(d,i) -> {
                    if (i==2) scan(Collections.singletonList(Uri.parse(r.uri)));
                    else if (i==3) confirmRemove(r);
                    else browse(r,i==1);
                }).setNegativeButton(Lang.t("返回"),(d,i) -> show()));
    }

    private void confirmRemove(LocalIndex.Root r) {
        boolean grant=Build.VERSION.SDK_INT>=21 && "content".equals(Uri.parse(r.uri).getScheme());
        AlertDialog.Builder b=new AlertDialog.Builder(a).setTitle(Lang.t("移出「")+r.name+Lang.t("」？"))
                .setNegativeButton(Lang.t("取消"),null);
        if (grant) {
            b.setMessage(Lang.t("原文件不会删除。撤销授权后，歌单中引用该目录的歌曲可能无法播放。"))
                    .setNeutralButton(Lang.t("保留授权"),(d,i) -> remove(r,false))
                    .setPositiveButton(Lang.t("移出并撤权"),(d,i) -> remove(r,true));
        } else b.setMessage(Lang.t("保留原文件和歌单。系统媒体库已收录的歌曲仍可见。"))
                .setPositiveButton(Lang.t("移出"),(d,i) -> remove(r,false));
        tools.dialog(b);
    }

    private void remove(LocalIndex.Root r,boolean revoke) {
        worker.execute(() -> {
            try {
                tools.index.replace(r.uri,r.name,null);
                if (revoke && Build.VERSION.SDK_INT>=21) {
                    try { Grants.hold(a,Uri.parse(r.uri),false); }
                    catch (RuntimeException unavailable) { tools.post(() -> a.toast(Lang.t("目录已移出，未能确认撤销授权"))); }
                }
                tools.post(() -> { tools.changed.run(); listen(); show(); });
            } catch (Exception e) { tools.post(() -> a.toast(Lang.t("移出失败"))); }
        });
    }

    private void browse(LocalIndex.Root r,boolean queue) {
        worker.execute(() -> {
            List<Track> tracks=new ArrayList<>();
            for (LocalIndex.Entry item:tools.index.files(r.uri).values()) tracks.add(LocalLibrary.display(a,item.track));
            Collections.sort(tracks,(x,y) -> x.title.compareToIgnoreCase(y.title));
            TreeMap<String,List<Track>> groups=new TreeMap<>();
            for (Track t:tracks) {
                if (!groups.containsKey(t.folder)) groups.put(t.folder,new ArrayList<>());
                groups.get(t.folder).add(t);
            }
            tools.post(() -> {
                if (tracks.isEmpty()) { a.toast(Lang.t("没有可播放的歌曲，请重新扫描")); return; }
                if (queue) {
                    if (a.player==null) a.toast(Lang.t("播放器正在启动"));
                    else { a.player.appendAll(tracks); a.toast(Lang.t("已加入 ")+tracks.size()+Lang.t(" 首歌曲")); }
                    return;
                }
                if (groups.size()<=1) { songs(r.name,tracks); return; }
                List<String> paths=new ArrayList<>(groups.keySet());
                paths.add(0,Lang.t("全部歌曲"));
                tools.dialog(new AlertDialog.Builder(a).setTitle(r.name)
                        .setItems(paths.toArray(new String[0]),(d,i) -> songs(paths.get(i),i==0 ? tracks : groups.get(paths.get(i))))
                        .setNegativeButton(Lang.t("返回"),(d,i) -> options(r)));
            });
        });
    }

    private void songs(String label,List<Track> tracks) {
        String[] rows=new String[tracks.size()];
        for (int i=0;i<rows.length;i++) rows[i]=tracks.get(i).title+" · "+tracks.get(i).artist;
        AlertDialog dialog=tools.dialog(new AlertDialog.Builder(a).setTitle(label)
                .setItems(rows,(d,i) -> { if (a.player!=null) a.player.play(tracks,i); })
                .setPositiveButton(Lang.t("播放全部"),(d,i) -> { if (a.player!=null) a.player.play(tracks,0); })
                .setNeutralButton(Lang.t("批量编辑"),(d,i) -> tools.edit(tracks))
                .setNegativeButton(Lang.local("关闭","Close"),null));
        ListView list=dialog.getListView();
        list.setOnItemLongClickListener((parent,v,i,id) -> { dialog.dismiss(); a.songOptions(tracks.get(i)); return true; });
    }
}
