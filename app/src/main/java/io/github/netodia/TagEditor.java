// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import android.app.AlertDialog;
import android.content.*;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.*;
import android.text.InputFilter;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import org.json.JSONObject;
import java.io.*;
import java.lang.ref.WeakReference;
import java.util.*;
import static io.github.netodia.Art.*;
import static io.github.netodia.Ui.*;
import static io.github.netodia.LibraryTools.*;

/** A library edit changes only app data. An exported MP3 is always written to a new file. */
final class TagEditor {
    private static final String[] IDS={"TIT2","TPE1","TALB","TPE2","TCON","TYER","TRCK","TPOS",
            "TCOM","TEXT","TPE3","TPE4","TBPM","TKEY","TIT3","TIT1","TLAN","TSRC","TPUB","TCOP","COMM","USLT"};
    private static final String[] LABELS={"歌名","歌手","专辑","专辑歌手","流派","年份","曲序 / 总数","碟号 / 总数",
            "作曲","作词","指挥","混音","BPM","调性","副标题","分组","语言","ISRC","唱片公司","版权","备注","歌词 / LRC"};
    private final LibraryTools tools;
    private final MainActivity a;
    private final LocalIndex db;
    private String pending;
    private WeakReference<Form> active;
    private Track pendingArt;

    TagEditor(LibraryTools tools) {
        this.tools=tools;
        a=tools.a;
        db=tools.index;
    }

    void save(Bundle b) {
        b.putString("tagDraft",pending);
        if (pendingArt!=null) {
            try { b.putString("artTarget",pendingArt.toJson().toString()); }
            catch (Exception ignored) {}
        }
    }

    void restore(Bundle b) {
        pending=b.getString("tagDraft");
        try { if (b.containsKey("artTarget")) pendingArt=Track.fromJson(new JSONObject(b.getString("artTarget"))); }
        catch (Exception ignored) {}
    }

    private static final class Data {
        final Map<String,String> values=new LinkedHashMap<>();
        final Map<String,String> prior=new LinkedHashMap<>();
        String summary="";
        boolean mp3;
    }

    void open(List<Track> tracks,boolean details) { open(tracks,details,null); }

    private void open(List<Track> tracks,boolean details,String picture) {
        if (tracks.isEmpty()) return;
        if (tracks.size()>1) { new Form(tracks,new Data(),null).show(); return; }
        Track t=tracks.get(0);
        if (t.isCloud()) {
            tools.dialog(new AlertDialog.Builder(a).setTitle(t.title)
                    .setMessage(t.artist+"\n"+t.album+"\n"+Ui.clock(t.duration)+Lang.t("\n网易云音乐 · ")+t.cloudId())
                    .setPositiveButton(Lang.local("关闭","Close"),null));
            return;
        }
        a.io.execute(() -> {
            try {
                Data data=read(t);
                tools.post(() -> {
                    if (details) details(tracks,data);
                    else new Form(tracks,data,picture).show();
                });
            } catch (Exception | OutOfMemoryError ignored) { tools.post(() -> a.toast(Lang.t("无法读取文件信息"))); }
        });
    }

    private Data read(Track original) throws Exception {
        Track t=LocalLibrary.display(a,original);
        Data data=new Data();
        AudioTags tags;
        try { tags=AudioTags.inspect(a,t); }
        catch (IOException | RuntimeException ignored) { tags=new AudioTags(); }
        data.mp3=tags.writable;
        data.values.putAll(tags.fields);
        data.values.put("TIT2",t.title);
        if (!"未知歌手".equals(t.artist)) data.values.put("TPE1",t.artist);
        if (!"未知专辑".equals(t.album)) data.values.put("TALB",t.album);
        if (!t.genre.isEmpty()) data.values.put("TCON",t.genre);
        if (t.year>0) data.values.put("TYER",String.valueOf(t.year));
        else if (tags.get("TYER").length()>4) data.values.put("TYER",tags.get("TYER").substring(0,4));
        JSONObject changes=db.edits().get(t.uri);
        if (changes!=null) {
            Iterator<String> keys=changes.keys();
            while (keys.hasNext()) {
                String key=keys.next();
                data.prior.put(key,changes.optString(key));
            }
            data.values.putAll(data.prior);
        }
        String own=db.lyrics(t.uri),link=a.store.lyricUri(t);
        if (own!=null) { data.values.put("USLT",own); data.prior.put("USLT",own); }
        else {
            Lyrics linked=null;
            try {
                if (link!=null && !link.isEmpty()) linked=Lyrics.read(a,Uri.parse(link));
            } catch (IOException | RuntimeException ignored) {}
            if (linked==null) linked=Lyrics.local(a,t);
            if (linked!=null) data.values.put("USLT",linked.asLrc());
        }
        data.summary=technical(t,tags);
        return data;
    }

    private String technical(Track t,AudioTags tags) {
        String format=tags.format;
        long size=-1,rate=0;
        Uri uri=Uri.parse(t.uri);
        try {
            ParcelFileDescriptor fd=a.getContentResolver().openFileDescriptor(uri,"r");
            if (fd!=null) {
                try { size=fd.getStatSize(); }
                finally { fd.close(); }
            }
        } catch (Exception ignored) {}
        MediaMetadataRetriever metadata=new MediaMetadataRetriever();
        try {
            LocalLibrary.open(a.getContentResolver(),uri,metadata);
            if (format.isEmpty()) format=metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE);
            String text=metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE);
            if (text!=null) rate=Long.parseLong(text);
        } catch (Exception ignored) {}
        finally { LocalLibrary.release(metadata); }
        MediaExtractor extractor=new MediaExtractor();
        try {
            extractor.setDataSource(a,uri,null);
            for (int i=0;i<extractor.getTrackCount();i++) {
                MediaFormat track=extractor.getTrackFormat(i);
                String mime=track.getString(MediaFormat.KEY_MIME);
                if (mime==null || !mime.startsWith("audio/")) continue;
                if (format==null || format.isEmpty()) format=mime;
                if (track.containsKey(MediaFormat.KEY_SAMPLE_RATE)) tags.sampleRate=track.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                if (track.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) tags.channels=track.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                if (track.containsKey("bits-per-sample")) tags.depth=track.getInteger("bits-per-sample");
                break;
            }
        } catch (Exception ignored) {} finally { extractor.release(); }
        StringBuilder text=new StringBuilder(t.artist).append("\n").append(t.album);
        if (t.year>0) text.append("  ·  ").append(t.year);
        if (!t.genre.isEmpty()) text.append("  ·  ").append(t.genre);
        text.append(Lang.t("\n\n时长  ")).append(Ui.clock(t.duration));
        if (format!=null && !format.isEmpty()) text.append(Lang.t("\n编码  ")).append(format);
        if (rate>0) text.append(Lang.t("\n码率  ")).append(Math.round(rate/1000.0)).append(" kbps");
        if (tags.sampleRate>0) text.append(Lang.t("\n采样率  ")).append(tags.sampleRate).append(" Hz");
        if (tags.depth>0) text.append(Lang.t("\n位深  ")).append(tags.depth).append(" bit");
        if (tags.channels>0) text.append(Lang.t("\n声道  ")).append(tags.channels);
        if (!Float.isNaN(tags.trackGain)) text.append("\nReplayGain  ").append(tags.trackGain).append(" dB");
        if (size>0) text.append(String.format(Locale.CHINA,Lang.t("\n文件大小  %.2f MiB"),size/1048576.0));
        text.append("\n\n").append(Uri.decode(t.uri));
        return text.toString();
    }

    private void details(List<Track> tracks,Data data) {
        Track t=tracks.get(0);
        AlertDialog.Builder builder=new AlertDialog.Builder(a).setTitle(t.title).setMessage(data.summary)
                .setNegativeButton(Lang.local("关闭","Close"),null).setPositiveButton(Lang.t("编辑标签"),(d,i) -> new Form(tracks,data,null).show());
        if (!data.prior.isEmpty()) builder.setNeutralButton(Lang.t("还原"),(d,i) -> tools.dialog(
                new AlertDialog.Builder(a).setTitle(Lang.t("清除曲库中的修改？"))
                        .setMessage(Lang.t("恢复原始标签和封面，并清除此曲在应用内编辑的歌词。原文件不受影响。"))
                        .setNegativeButton(Lang.t("取消"),null).setPositiveButton(Lang.t("还原"),(x,n) -> saveLibrary(tracks,null))));
        AlertDialog d=tools.dialog(builder);
        TextView message=d.findViewById(android.R.id.message);
        if (message!=null) message.setTextIsSelectable(true);
    }

    private final class Form {
        final List<Track> tracks;
        final Data data;
        final Map<String,EditText> controls=new LinkedHashMap<>();
        final boolean batch;
        AlertDialog dialog;
        String artwork;
        TextView coverText;

        Form(List<Track> tracks,Data data,String image) {
            this.tracks=tracks;
            this.data=data;
            batch=tracks.size()>1;
            artwork=image;
        }

        void show() {
            LinearLayout box=a.box(true);
            box.setBackgroundColor(PANEL);
            a.pad(box,18,12);
            a.put(box,a.words(batch ? Lang.t("只修改已填写的字段，原文件保留。") :
                    data.mp3 ? Lang.t("保存到曲库仅影响本机。另存 MP3 会生成包含新标签的副本。") :
                            Lang.t("此格式支持修改曲库信息，原文件保持不变。"),13,SUB),FILL,AUTO);
            if (!batch) {
                a.gap(box,10);
                coverText=a.put(box,a.text("",13,AQUA,false),FILL,25);
                coverLabel();
                LinearLayout row=a.put(box,a.box(false),FILL,42);
                a.put(row,a.button(Lang.t("选择封面"),SOFT,INK,v -> {
                    pendingArt=tracks.get(0);
                    if (Build.VERSION.SDK_INT<19) { LegacyPicker.tagImage(a); return; }
                    Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                            .setType("image/*").putExtra(Intent.EXTRA_LOCAL_ONLY,true)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    try { a.startActivityForResult(intent,ART); }
                    catch (ActivityNotFoundException | SecurityException failure) {
                        if (Build.VERSION.SDK_INT<29) LegacyPicker.tagImage(a);
                        else { pendingArt=null; a.toast(Lang.t("缺少图片选择器")); }
                    }
                }),0,FILL,1);
                a.gap(row,8);
                a.put(row,a.button(Lang.t("移除封面"),SOFT,ROSE,v -> {artwork="";coverLabel();}),0,FILL,1);
            }
            for (int i=0;i<IDS.length;i++) {
                String key=IDS[i];
                if (batch && (key.equals("USLT") || key.equals("TIT2") || key.equals("TRCK"))) continue;
                a.gap(box,9);
                a.put(box,a.text(Lang.t(LABELS[i]),13,ACCENT,false),FILL,22);
                EditText field=new EditText(a);
                field.setTextSize(15);
                field.setTextColor(INK);
                field.setHintTextColor(SUB);
                field.setSaveEnabled(false);
                boolean lyrics=key.equals("USLT");
                field.setSingleLine(!lyrics);
                if (lyrics) {
                    field.setMinLines(4);
                    field.setMaxLines(8);
                    field.setGravity(Gravity.TOP);
                }
                if (key.equals("TYER") || key.equals("TBPM")) {
                    field.setInputType(InputType.TYPE_CLASS_NUMBER);
                }
                if (data.values.containsKey(key)) field.setText(data.values.get(key));
                field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(lyrics ? 262144 : 1024)});
                if (batch) field.setHint(Lang.t("保留各曲原值"));
                controls.put(key,field);
                a.put(box,field,FILL,lyrics ? AUTO : 46);
            }
            ScrollView scroll=new ScrollView(a);
            scroll.addView(box);
            AlertDialog.Builder b=new AlertDialog.Builder(a).setTitle(batch ? Lang.t("编辑 ")+tracks.size()+Lang.t(" 首歌曲") : Lang.t("编辑歌曲信息"))
                    .setView(scroll).setNegativeButton(Lang.t("取消"),null).setPositiveButton(Lang.t("保存到曲库"),null);
            if (data.mp3 && !batch) b.setNeutralButton(Lang.t("另存 MP3"),null);
            active=new WeakReference<>(this);
            dialog=tools.dialog(b);
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> submit(false));
            if (data.mp3 && !batch) dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> submit(true));
        }

        void coverLabel() {
            coverText.setText(artwork==null ? Lang.t("保留当前封面") : artwork.isEmpty() ? Lang.t("将移除封面") : Lang.t("已选择新封面"));
        }

        void submit(boolean copy) {
            Map<String,String> updates=new LinkedHashMap<>();
            if (copy) updates.putAll(data.prior);
            for (Map.Entry<String,EditText> pair:controls.entrySet()) {
                String key=pair.getKey();
                EditText field=pair.getValue();
                String text=field.getText().toString().trim();
                String old=data.values.get(key);
                if (text.equals(old==null ? "" : old.trim()) && !(copy && key.equals("USLT") && !text.isEmpty())) continue;
                if (!text.isEmpty() && key.equals("TYER") && !text.matches("[0-9]{4}")) {
                    field.requestFocus();field.setError(Lang.t("请输入四位年份"));return;
                }
                if (key.equals("USLT") && !text.isEmpty() && !valid(text)) {
                    field.requestFocus();field.setError(Lang.t("请检查歌词格式和长度"));return;
                }
                updates.put(key,text);
            }
            if (artwork!=null) updates.put("APIC",artwork);
            if (!copy && updates.isEmpty()) { a.toast(Lang.t("没有修改")); return; }
            active=null;
            dialog.dismiss();
            if (copy) export(tracks.get(0),updates,COPY);
            else saveLibrary(tracks,updates);
        }
    }

    private static boolean valid(String text) {
        try { return text.length()<=262144 && text.getBytes("UTF-8").length<=512*1024 && Lyrics.parse(text).size()>0; }
        catch (Exception ignored) { return false; }
    }

    private void saveLibrary(List<Track> tracks,Map<String,String> changes) {
        a.io.execute(() -> {
            try {
                if (changes!=null && changes.containsKey("APIC") && !changes.get("APIC").isEmpty()) {
                    byte[] jpeg=picture(changes.get("APIC"));
                    String name="art-"+UUID.randomUUID()+".jpg";
                    writeBytes(a.openFileOutput(name,Context.MODE_PRIVATE),jpeg);
                    changes.put("APIC",name);
                }
                db.apply(tracks,changes);
                tools.post(() -> { a.toast(Lang.t("已更新 ")+tracks.size()+Lang.t(" 首歌曲")); tools.changed.run(); });
            } catch (Exception | OutOfMemoryError e) { tools.post(() -> a.toast(Lang.t("未能保存，请检查封面或存储空间"))); }
        });
    }

    private static void writeBytes(OutputStream out,byte[] bytes) throws IOException {
        try { out.write(bytes); }
        finally { out.close(); }
    }

    private Bitmap decode(Uri uri,BitmapFactory.Options opts) throws IOException {
        InputStream input=a.getContentResolver().openInputStream(uri);
        if (input==null) throw new IOException();
        try { return BitmapFactory.decodeStream(input,null,opts); }
        finally { input.close(); }
    }

    private byte[] picture(String source) throws IOException {
        if (source==null) return null;
        if (source.isEmpty()) return new byte[0];
        Uri uri=source.matches("art-[a-zA-Z0-9-]+\\.jpg")
                ? Uri.fromFile(new File(a.getFilesDir(),source)) : Uri.parse(source);
        if (!LocalLibrary.isLocal(uri)) throw new IOException();
        BitmapFactory.Options opts=new BitmapFactory.Options();
        opts.inJustDecodeBounds=true;
        decode(uri,opts);
        if (opts.outWidth<=0 || opts.outHeight<=0 || (long)opts.outWidth*opts.outHeight>64000000) throw new IOException();
        opts.inJustDecodeBounds=false;
        opts.inSampleSize=1;
        while (Math.max(opts.outWidth,opts.outHeight)/opts.inSampleSize>1024) opts.inSampleSize*=2;
        Bitmap bitmap=decode(uri,opts);
        if (bitmap==null) throw new IOException();
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        try { if (!bitmap.compress(Bitmap.CompressFormat.JPEG,90,out)) throw new IOException(); }
        finally { bitmap.recycle(); }
        return out.toByteArray();
    }

    void lyrics(Track t,Lyrics sheet) {
        if (t==null) return;
        String initial=sheet==null ? "" : sheet.asLrc();
        List<String> names=new ArrayList<>();
        names.add(Lang.t("选择本地歌词文件"));
        names.add(Lang.t("编辑歌词"));
        names.add(Lang.t("清除手动歌词"));
        if (!t.isCloud() && !initial.isEmpty()) {
            names.add(Lang.t("另存 LRC"));
            names.add(Lang.t("编辑标签与嵌入歌词"));
        }
        tools.dialog(new AlertDialog.Builder(a).setTitle(Lang.t("歌词")).setItems(names.toArray(new String[0]),(d,i) -> {
            if (i==0) a.pickLyrics();
            else if (i==1) editWords(t,initial);
            else if (i==2) tools.dialog(new AlertDialog.Builder(a).setTitle(Lang.t("恢复自动读取？"))
                    .setMessage(Lang.t("移除本应用中的手动编辑和文件关联。原歌词文件会保留。"))
                    .setNegativeButton(Lang.t("取消"),null).setPositiveButton(Lang.t("恢复"),(x,n) -> {
                        a.io.execute(() -> {
                            try {
                                db.lyrics(t.uri,null);
                                a.store.link(t.uri,"");
                                tools.post(tools.changed);
                            } catch (RuntimeException failure) { tools.post(() -> a.toast(Lang.t("未能恢复自动读取"))); }
                        });
                    }));
            else if (i==3) export(t,Collections.singletonMap("USLT",initial),LRC);
            else tools.edit(t);
        }).setNegativeButton(Lang.t("取消"),null));
    }

    private void editWords(Track t,String initial) {
        EditText text=new EditText(a);
        text.setTextSize(15);
        text.setGravity(Gravity.TOP);
        text.setMinLines(5);
        text.setMaxLines(12);
        text.setHint(Lang.t("可粘贴纯文本或带时间戳的 LRC"));
        text.setText(initial);
        text.setSaveEnabled(false);
        LinearLayout panel=a.box(true);
        a.pad(panel,16,8);
        a.put(panel,text,FILL,AUTO);
        AlertDialog d=tools.dialog(new AlertDialog.Builder(a).setTitle(Lang.t("编辑本机歌词")).setView(panel)
                .setPositiveButton(Lang.t("保存"),null).setNegativeButton(Lang.t("取消"),null));
        d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String raw=text.getText().toString();
            if (!valid(raw)) { text.setError(Lang.t("歌词不能为空或过长"));return; }
            a.io.execute(() -> {
                try {
                    db.lyrics(t.uri,raw);
                    tools.post(() -> { d.dismiss();a.toast(Lang.t("已保存本机歌词"));tools.changed.run(); });
                } catch (RuntimeException e) { tools.post(() -> a.toast(Lang.t("保存失败"))); }
            });
        });
    }

    // Keep large drafts out of the Activity state bundle while the system picker is in front.
    private void export(Track t,Map<String,String> edits,int code) {
        a.io.execute(() -> {
            File draft=new File(a.getCacheDir(),"tags-"+UUID.randomUUID()+".json");
            try {
                String data=new JSONObject().put("track",t.toJson()).put("edits",new JSONObject(edits)).toString();
                writeBytes(new FileOutputStream(draft),data.getBytes("UTF-8"));
                tools.post(() -> {
                    pending=draft.getName();
                    if (Build.VERSION.SDK_INT<19) { privateCopy(code);return; }
                    String name=t.title.replaceAll("[\\\\/:*?\"<>|]","_");
                    Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                            .putExtra(Intent.EXTRA_LOCAL_ONLY,true).setType(code==COPY ? "audio/mpeg" : "text/plain")
                            .putExtra(Intent.EXTRA_TITLE,name+(code==COPY ? Lang.t(" - 已编辑.mp3") : ".lrc"));
                    try { a.startActivityForResult(intent,code); }
                    catch (ActivityNotFoundException | SecurityException e) { privateCopy(code); }
                });
            } catch (Exception e) { tools.post(() -> a.toast(Lang.t("无法准备导出，请检查空间"))); }
        });
    }

    private void privateCopy(int code) {
        tools.dialog(new AlertDialog.Builder(a).setTitle(Lang.t("保存到应用目录？"))
                .setMessage(Lang.t("此系统没有文件保存器。副本只在 Netodia 内使用，卸载时一并删除。"))
                .setNegativeButton(Lang.t("取消"),(d,i) -> cancelResult(code))
                .setPositiveButton(Lang.t("保存"),(d,i) -> result(code,null))
                .setOnCancelListener(d -> cancelResult(code)));
    }

    void cancelResult(int code) {
        if (code==ART) { pendingArt=null; return; }
        if (pending!=null && pending.matches("tags-[a-zA-Z0-9-]+\\.json")) new File(a.getCacheDir(),pending).delete();
        pending=null;
    }

    void result(int code,Uri uri) {
        if (code==ART) {
            Track target=pendingArt;
            pendingArt=null;
            if (uri==null || target==null) return;
            Form form=active==null ? null : active.get();
            if (form!=null && form.dialog.isShowing()) {
                form.artwork=uri.toString();
                form.coverLabel();
            } else open(Collections.singletonList(target),false,uri.toString());
            return;
        }
        if (pending==null || !pending.matches("tags-[a-zA-Z0-9-]+\\.json")) return;
        File draft=new File(a.getCacheDir(),pending);
        pending=null;
        a.io.execute(() -> {
            File privateFile=null;
            try {
                if (draft.length()>2*1024*1024) throw new IOException();
                byte[] bytes=new byte[(int)draft.length()];
                DataInputStream draftInput=new DataInputStream(new FileInputStream(draft));
                try { draftInput.readFully(bytes); }
                finally { draftInput.close(); }
                JSONObject data=new JSONObject(new String(bytes,"UTF-8"));
                Track song=Track.fromJson(data.getJSONObject("track"));
                if (song.isCloud() || !LocalLibrary.isLocal(Uri.parse(song.uri))) throw new IOException();
                JSONObject fields=data.getJSONObject("edits");
                Map<String,String> edits=new LinkedHashMap<>();
                Iterator<String> keys=fields.keys();
                while (keys.hasNext()) { String key=keys.next(); edits.put(key,fields.getString(key)); }
                if (uri!=null && uri.toString().equals(song.uri)) throw new IOException();
                if (uri==null) privateFile=File.createTempFile("copy-",code==COPY ? ".mp3" : ".lrc",a.getFilesDir());
                OutputStream out=uri==null ? new FileOutputStream(privateFile) : emptyDestination(uri);
                try {
                    if (code==LRC) out.write(edits.get("USLT").getBytes("UTF-8"));
                    else {
                        InputStream input=a.getContentResolver().openInputStream(Uri.parse(song.uri));
                        if (input==null) throw new IOException();
                        try { AudioTags.rewrite(input,out,edits,picture(edits.get("APIC"))); }
                        finally { input.close(); }
                    }
                } finally { out.close(); }
                if (privateFile!=null) {
                    if (code==COPY) a.store.add(LibraryStore.FILES,LocalLibrary.importTrack(a,Uri.fromFile(privateFile)));
                    else a.store.link(song.uri,Uri.fromFile(privateFile).toString());
                }
                tools.post(() -> { a.toast(code==COPY ? Lang.t("已保存 MP3 副本") : Lang.t("已保存歌词")); tools.changed.run(); });
            } catch (Exception | OutOfMemoryError e) {
                if (privateFile!=null) privateFile.delete();
                tools.post(() -> a.toast(Lang.t("未能导出，请选择新的空文件并检查空间")));
            } finally { draft.delete(); }
        });
    }

    // Open without truncation and prove that this is an empty destination before writing.
    private OutputStream emptyDestination(Uri uri) throws IOException {
        if (!"content".equals(uri.getScheme())) throw new IOException();
        ParcelFileDescriptor fd=a.getContentResolver().openFileDescriptor(uri,"rw");
        if (fd==null) throw new IOException();
        if (fd.getStatSize()!=0) { fd.close(); throw new IOException(Lang.t("目标文件不为空")); }
        return new ParcelFileDescriptor.AutoCloseOutputStream(fd);
    }
}
