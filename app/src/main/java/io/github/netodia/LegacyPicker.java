// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import android.app.AlertDialog;
import android.app.Dialog;
import android.app.DialogFragment;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Future;

import static io.github.netodia.Art.*;
import static io.github.netodia.Ui.FILL;

/** Read-only picker for Android 4.1–4.3, where a system document provider may not exist. */
@SuppressWarnings("deprecation")
public final class LegacyPicker extends DialogFragment {
    private static final String TAG = "legacy-picker";
    private static final String AUDIO = "|mp3|mp2|m4a|aac|wav|wave|ogg|oga|flac|amr|awb|3gp|3gpp|mid|midi|wma|opus|";
    private static final int NORMAL=0, PLAYLIST=1, PLAYLIST_IMAGE=2, TAG_IMAGE=3;
    private int mode;
    private boolean lyric, severalRoots, folderOnly;
    private View back;
    private TextView path, status;
    private ListView list;
    private Entry folder;
    private Future<?> work;
    private int generation;

    static void show(MainActivity a, boolean lyric) {
        show(a, lyric, false, NORMAL);
    }

    static void showFolder(MainActivity a) {
        show(a, false, true, NORMAL);
    }

    static void extra(MainActivity a,boolean image) {
        show(a,false,false,image ? PLAYLIST_IMAGE : PLAYLIST);
    }

    static void tagImage(MainActivity a) { show(a,false,false,TAG_IMAGE); }

    private static void show(MainActivity a, boolean lyric, boolean directory,int mode) {
        if (a.isFinishing() || a.getFragmentManager().findFragmentByTag(TAG) != null) return;
        LegacyPicker picker = new LegacyPicker();
        Bundle args = new Bundle();
        args.putBoolean("lyric", lyric);
        args.putBoolean("folder", directory);
        args.putInt("mode", mode);
        picker.setArguments(args);
        picker.show(a.getFragmentManager(), TAG);
    }

    @Override public Dialog onCreateDialog(Bundle saved) {
        MainActivity a = (MainActivity) getActivity();
        lyric = getArguments().getBoolean("lyric");
        folderOnly = getArguments().getBoolean("folder");
        mode = getArguments().getInt("mode");
        LinearLayout body = a.box(true);
        body.setBackgroundColor(PANEL);
        LinearLayout header = a.put(body, a.box(false), FILL, 66);
        back = a.put(header, a.icon("back", 22, INK, Lang.t("返回上一级"), v -> up()), 48, 48);
        LinearLayout titles = a.put(header, a.box(true), 0, -2, 1);
        String title=mode==PLAYLIST ? Lang.t("选择 M3U 歌单") : mode!=NORMAL ? Lang.t("选择封面") :
                folderOnly ? Lang.t("选择音乐文件夹") : lyric ? Lang.t("选择歌词文件") : Lang.t("选择音频文件");
        a.put(titles, a.text(title, 17, INK, true), FILL, 25);
        path = a.put(titles, a.text("", 13, SUB, false), FILL, 21);
        path.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        a.put(header, a.icon("close", 20, SUB, Lang.t("取消选择"), v -> dismiss()), 48, 48);
        a.put(body, new View(a), FILL, 1).setBackgroundColor(SOFT);
        FrameLayout content = a.put(body, new FrameLayout(a), FILL, Math.min(360, Math.max(100, a.height() - 160)));
        list = a.list();
        content.addView(list);
        status = a.words("", 14, SUB);
        a.pad(status, 14, 0);
        content.addView(status);
        list.setOnItemClickListener((parent, v, position, id) -> {
            Entry entry = (Entry) parent.getItemAtPosition(position);
            if (entry != null) open(entry);
        });
        AlertDialog.Builder builder = new AlertDialog.Builder(a).setView(body);
        if (folderOnly) builder.setPositiveButton(Lang.t("添加此文件夹"),null);
        return builder.setOnKeyListener((dialog, code, event) -> {
            if (code != KeyEvent.KEYCODE_BACK || !canGoUp()) return false;
            if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) up();
            return true;
        }).create();
    }

    @Override public void onStart() {
        super.onStart();
        if (folderOnly) {
            ((AlertDialog)getDialog()).getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                if (folder == null) return;
                MainActivity a=(MainActivity)getActivity();
                dismissAllowingStateLoss();
                a.onActivityResult(LibraryTools.FOLDER,android.app.Activity.RESULT_OK,
                        new android.content.Intent().setData(Uri.fromFile(folder.file)));
            });
        }
        if (work == null) open(folder);
    }

    @Override public void onStop() {
        generation++;
        if (work != null) work.cancel(true);
        work = null;
        super.onStop();
    }

    @Override public void onDestroyView() {
        list = null;
        path = status = null;
        back = null;
        super.onDestroyView();
    }

    private boolean canGoUp() {
        return folder != null && (severalRoots || !folder.file.equals(folder.root));
    }

    private void up() {
        if (!canGoUp()) return;
        open(folder.file.equals(folder.root) ? null : new Entry(folder.root, folder.file.getParentFile(), true));
    }

    private void open(Entry choice) {
        MainActivity a = (MainActivity) getActivity();
        if (a == null || a.isFinishing() || a.io.isShutdown()) return;
        if (work != null) work.cancel(true);
        int token = ++generation;
        if (choice == null || choice.directory) folder = choice;
        path.setText(folder == null ? Lang.t("存储位置") : folder.file.getPath());
        back.setVisibility(canGoUp() ? View.VISIBLE : View.INVISIBLE);
        status.setVisibility(View.VISIBLE);
        status.setText(Lang.t("正在读取…"));
        if (folderOnly) ((AlertDialog)getDialog()).getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
        list.setAdapter(null);
        boolean pickingLyrics = lyric;
        work = a.io.submit(() -> {
            try {
                List<Entry> entries = choice == null ? roots() : choice.children(pickingLyrics,mode);
                if (folderOnly) {
                    java.util.Iterator<Entry> items=entries.iterator();
                    while (items.hasNext()) if (!items.next().directory) items.remove();
                }
                if (Thread.currentThread().isInterrupted()) return;
                a.runOnUiThread(() -> {
                    if (!active(a, token)) return;
                    if (choice != null && !choice.directory) {
                        dismissAllowingStateLoss();
                        Uri uri=Uri.fromFile(choice.file);
                        if (mode==NORMAL) a.legacyChosen(pickingLyrics,uri);
                        else if (mode==TAG_IMAGE) a.tools.result(LibraryTools.ART,android.app.Activity.RESULT_OK,
                                new android.content.Intent().setData(uri));
                        else a.lists.legacy(mode==PLAYLIST_IMAGE,uri);
                        return;
                    }
                    if (choice == null) {
                        severalRoots = entries.size() > 1;
                        if (entries.size() == 1) {
                            open(entries.get(0));
                            return;
                        }
                    }
                    if (folderOnly) ((AlertDialog)getDialog()).getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(choice!=null);
                    if (entries.isEmpty()) {
                        status.setText(choice == null ? Lang.t("未找到可读取的存储设备") :
                                folderOnly ? Lang.t("将扫描此文件夹中的音乐") :
                                mode==PLAYLIST ? Lang.t("这里没有 M3U 或 M3U8 文件") :
                                mode!=NORMAL ? Lang.t("这里没有可选的图片") :
                                pickingLyrics ? Lang.t("这里没有 LRC 或 TXT 文件") : Lang.t("这里没有可选的音频文件"));
                        return;
                    }
                    status.setVisibility(View.GONE);
                    list.setAdapter(new BaseAdapter() {
                        @Override public int getCount() { return entries.size(); }
                        @Override public Entry getItem(int i) { return entries.get(i); }
                        @Override public long getItemId(int i) { return i; }
                        @Override public View getView(int i, View recycled, ViewGroup parent) {
                            TextView row = recycled == null ? a.text("", 15, INK, false) : (TextView) recycled;
                            Entry item = entries.get(i);
                            String label = choice == null ? item.file.getPath() : item.file.getName();
                            row.setText(label);
                            row.setContentDescription((item.directory ? Lang.t("文件夹，") : Lang.t("文件，")) + label);
                            row.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                            row.setMinHeight(a.dp(50));
                            a.pad(row, 16, 8);
                            a.symbol(row, item.directory ? "folder" : pickingLyrics ? "lyrics" : "wave",
                                    item.directory ? ACCENT : AQUA, 21);
                            return row;
                        }
                    });
                });
            } catch (IOException | SecurityException e) {
                a.runOnUiThread(() -> {
                    if (!active(a, token)) return;
                    if (choice != null && !choice.directory) {
                        a.toast(Lang.t("文件已移动或无法读取"));
                        open(folder);
                    } else status.setText(Lang.t("无法读取此位置，请检查存储卡"));
                });
            }
        });
    }

    private boolean active(MainActivity a, int token) {
        return generation == token && getActivity() == a && !a.isFinishing() && !a.io.isShutdown()
                && getDialog() != null && getDialog().isShowing();
    }

    private static List<Entry> roots() throws IOException {
        List<Entry> result = new ArrayList<>();
        File primary = Environment.getExternalStorageDirectory().getCanonicalFile();
        if (primary.getParentFile() != null && primary.isDirectory() && primary.canRead()) {
            result.add(new Entry(primary, primary, true));
        }
        File storage = new File("/storage");
        File[] mounts;
        try {
            mounts = storage.listFiles();
        } catch (SecurityException denied) {
            return result;
        }
        if (mounts != null) for (File volume : mounts) {
            String name = volume.getName();
            if (name.startsWith(".") || name.equals("emulated") || name.equals("self")) continue;
            try {
                if (!volume.equals(primary) && volume.equals(volume.getCanonicalFile())
                        && volume.isDirectory() && volume.canRead()) result.add(new Entry(volume, volume, true));
            } catch (IOException | SecurityException ignored) {
                // Ignore unmounted volumes and links outside /storage.
            }
        }
        return result;
    }

    private static final class Entry {
        final File root, file;
        final boolean directory;

        Entry(File root, File file, boolean directory) {
            this.root = root;
            this.file = file;
            this.directory = directory;
        }

        List<Entry> children(boolean lyric,int mode) throws IOException {
            // Recheck the selected entry in case the card was remounted or a link changed.
            if (!file.equals(file.getCanonicalFile()) || !file.canRead()
                    || !(file.equals(root) || file.getPath().startsWith(root.getPath() + File.separator))) {
                throw new IOException();
            }
            if (!directory) {
                if (!file.isFile()) throw new IOException();
                return Collections.emptyList();
            }
            File[] files = file.listFiles();
            if (files == null) throw new IOException();
            List<Entry> entries = new ArrayList<>();
            for (File child : files) {
                if (Thread.currentThread().isInterrupted()) break;
                String name = child.getName();
                if (name.startsWith(".")) continue;
                try {
                    boolean dir = child.isDirectory();
                    if (!dir && (!accept(name, lyric,mode) || !child.isFile())) continue;
                    if (child.canRead() && child.equals(child.getCanonicalFile())) {
                        entries.add(new Entry(root, child, dir));
                    }
                } catch (IOException | SecurityException ignored) {
                    // An unreadable child should not hide the rest of the folder.
                }
            }
            Collections.sort(entries, (a, b) -> a.directory != b.directory ? (a.directory ? -1 : 1) :
                    a.file.getName().compareToIgnoreCase(b.file.getName()));
            return entries;
        }

        static boolean accept(String name, boolean lyric,int mode) {
            int dot = name.lastIndexOf('.');
            if (dot <= 0) return false;
            String ext = name.substring(dot + 1).toLowerCase(Locale.US);
            if (mode==PLAYLIST) return ext.equals("m3u") || ext.equals("m3u8");
            if (mode==PLAYLIST_IMAGE || mode==TAG_IMAGE) return ext.equals("jpg") || ext.equals("jpeg")
                    || ext.equals("webp") || ext.equals("png") || ext.equals("bmp");
            if (lyric) return ext.equals("lrc") || ext.equals("txt");
            return ext.indexOf('|') == -1 && AUDIO.contains("|" + ext + "|");
        }
    }

    static boolean audio(String name) { return Entry.accept(name,false,NORMAL); }
}
