// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.io.IOException;
import java.util.concurrent.Future;

import static io.github.netodia.Art.*;
import static io.github.netodia.Ui.*;

/** The host owns the playback timer and recreates this view on each visit. */
final class NowPlaying {
    final View root;
    private final MainActivity a;
    private final boolean wide, compact;
    private final LyricsRows rows = new LyricsRows();
    private Track track;
    private TextView coverTab, lyricsTab, title, artist, elapsed, duration, status, message, pick;
    private ImageView like, play, mode, queue;
    private Art.Cover cover;
    private SeekBar seek;
    private LinearLayout sheet;
    private ListView lines;
    private Lyrics lyrics;
    private String link;
    private volatile int request;
    private Future<?> lyricTask;
    private int active = -1;
    private boolean showingLyrics, dragging, manualScroll, reload, loaded;
    private long followAfter;

    NowPlaying(MainActivity host) {
        a = host;
        wide = a.width() >= 430 && a.width() > a.height();
        compact = a.height() < 550 || a.width() < 350;
        LinearLayout screen = a.box(true);
        root = screen;
        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {}
            @Override public void onViewDetachedFromWindow(View v) { cancelLyrics(); }
        });
        backdrop(null);
        header(screen);
        LinearLayout body = a.put(screen, a.box(!wide), FILL, 0, 1);
        int side = wide ? Math.max(8, (a.width() - 1040) / 2)
                : Math.max(compact ? 14 : 24, (a.width() - 500) / 2);
        body.setPadding(a.dp(side), 0, a.dp(side), a.dp(compact ? 8 : 20));
        FrameLayout stage = new FrameLayout(a) {
            @Override protected void onMeasure(int w, int h) {
                int edge = Math.min(MeasureSpec.getSize(w), MeasureSpec.getSize(h));
                int size = Math.max(1, Math.min(a.dp(430), edge - a.dp(compact ? 12 : 22)));
                cover.getLayoutParams().width = cover.getLayoutParams().height = size;
                super.onMeasure(w, h);
            }
        };
        cover = new Art.Cover(a, a.dp(18)){
            @Override public void setImageBitmap(android.graphics.Bitmap b){super.setImageBitmap(b);backdrop(b);}
        };
        cover.setContentDescription(Lang.t("查看歌词"));
        cover.setFocusable(true);
        cover.setOnClickListener(v -> tab(true));
        stage.addView(cover, new FrameLayout.LayoutParams(1, 1, Gravity.CENTER));
        buildSheet(stage);
        if (wide) {
            a.put(body, stage, 0, FILL, a.width() < 590 ? 0.4f : 0.47f);
            a.gap(body, a.width() < 590 ? 8 : 24);
            a.put(body, controls(), 0, AUTO, a.width() < 590 ? 0.6f : 0.53f);
        } else {
            a.put(body, stage, FILL, 0, 1);
            a.put(body, controls(), FILL, AUTO);
        }
        tab(false);
        refresh();
    }

    private void backdrop(android.graphics.Bitmap b){
        int tone=ACCENT;
        if(b!=null&&a.getSharedPreferences("ui",0).getBoolean("adaptive",true)){
            int best=-1;
            for(int i=1;i<=6;i++)for(int j=1;j<=6;j++){
                int color=b.getPixel(b.getWidth()*i/7,b.getHeight()*j/7);
                int r=android.graphics.Color.red(color),g=android.graphics.Color.green(color),blue=android.graphics.Color.blue(color);
                int score=Math.max(r,Math.max(g,blue))-Math.min(r,Math.min(g,blue));
                if(best<score){tone=color;best=score;}
            }
        }
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{blend(BG,tone,26),blend(BG,tone,10),BG}));
    }
    private void header(LinearLayout screen) {
        LinearLayout bar = a.put(screen, a.box(false), FILL, compact ? 48 : 60);
        a.pad(bar, 8, 0);
        a.put(bar, a.icon("down", 24, INK, Lang.t("收起播放器"), v -> a.back()), 48, 48);
        a.spacer(bar);
        LinearLayout tabs = a.put(bar, a.box(false), AUTO, 38);
        tabs.setBackground(a.round(PANEL, 22));
        a.pad(tabs, 3, 3);
        coverTab = a.put(tabs, a.button(Lang.t("封面"), 0, INK, v -> tab(false)), 68, 32);
        lyricsTab = a.put(tabs, a.button(Lang.t("歌词"), 0, INK, v -> tab(true)), 68, 32);
        a.pad(coverTab, 0, 0);
        a.pad(lyricsTab, 0, 0);
        a.spacer(bar);
        a.put(bar, a.icon("more", 24, INK, Lang.t("歌曲选项"), v -> {
            if (track != null) a.songOptions(track);
        }), 48, 48);
    }

    private void tab(boolean show) {
        showingLyrics = show;
        cover.setVisibility(show ? View.GONE : View.VISIBLE);
        sheet.setVisibility(show ? View.VISIBLE : View.GONE);
        styleTab(coverTab, !show);
        styleTab(lyricsTab, show);
        if (show) {
            if (!loaded) loadLyrics();
            active = -1;
            lines.post(this::tick);
        } else cancelLyrics();
    }

    private void styleTab(TextView label, boolean selected) {
        label.setSelected(selected);
        label.setTextColor(selected ? INK : SUB);
        label.setBackground(a.touch(selected ? SOFT : 0, 18));
    }

    private LinearLayout controls() {
        LinearLayout panel = a.box(true);
        LinearLayout info = a.put(panel, a.box(false), FILL, AUTO);
        LinearLayout labels = a.put(info, a.box(true), 0, AUTO, 1);
        title = a.put(labels, a.text("", compact ? 20 : 23, INK, true), FILL, AUTO);
        a.gap(labels, 3);
        artist = a.put(labels, a.text("", 14, SUB, false), FILL, AUTO);
        a.put(info,a.icon("wave",22,ACCENT,Lang.t("音频与播放"),v->AudioSettings.show(a)),48,48);
        like = a.put(info, a.icon("heart", 24, SUB, Lang.t("喜欢"), v -> {
            if (track != null) a.toggleLike(track);
        }), 48, 48);
        if (!compact) a.gap(panel, 10);

        a.put(panel,AudioSettings.spectrum(a),FILL,compact?22:36);
        seek = a.put(panel, new Timeline(), FILL, compact ? 32 : 38);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar bar) { dragging = true; }
            @Override public void onProgressChanged(SeekBar bar, int ms, boolean user) {
                if (!user) return;
                elapsed.setText(clock(ms));
                if (!dragging && a.player != null) a.player.seekTo(ms);
            }
            @Override public void onStopTrackingTouch(SeekBar bar) {
                if (!dragging) return;
                dragging = false;
                followAfter = 0;
                if (a.player != null) a.player.seekTo(bar.getProgress());
            }
        });
        LinearLayout times = a.put(panel, a.box(false), FILL, AUTO);
        elapsed = a.put(times, a.text("0:00", 12, SUB, false), AUTO, AUTO);
        status = a.put(times, a.text("", 12, ACCENT, false), 0, AUTO, 1);
        status.setGravity(Gravity.CENTER);
        duration = a.put(times, a.text("0:00", 12, SUB, false), AUTO, AUTO);
        a.gap(panel, compact ? 4 : 14);
        int diameter = compact ? 56 : 66;
        LinearLayout buttons = a.put(panel, a.box(false), FILL, diameter);
        mode = slot(buttons, "mode0", 22, Lang.t("播放模式"), v -> {
            if (a.player == null) return;
            a.player.cycleMode();
            a.toast(a.player.modeName());
        });
        slot(buttons, "prev", 26, Lang.t("上一首"), v -> { if (a.player != null) a.player.previous(); });
        play = a.put(buttons, a.icon("play", 28, BG, Lang.t("播放"), v -> {
            if (a.player != null) a.player.toggle();
        }), diameter, diameter);
        play.setBackground(a.touch(ACCENT, 40));
        a.pad(play, diameter / 4, diameter / 4);
        slot(buttons, "next", 26, Lang.t("下一首"), v -> { if (a.player != null) a.player.next(); });
        queue = slot(buttons, "lists", 24, Lang.t("播放队列"), v -> a.showQueue());
        return panel;
    }

    private ImageView slot(LinearLayout row, String key, int size, String label, View.OnClickListener tap) {
        FrameLayout cell = a.put(row, new FrameLayout(a), 0, FILL, 1);
        ImageView icon = a.icon(key, size, INK, label, tap);
        cell.addView(icon, new FrameLayout.LayoutParams(a.dp(48), a.dp(48), Gravity.CENTER));
        return icon;
    }

    /** Keep the native thumb interaction and accessibility behavior on old Android. */
    private final class Timeline extends SeekBar {
        final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
        Timeline() {
            super(a);
            a.pad(this, 8, 0);
            setBackgroundColor(0);
            setContentDescription(Lang.t("播放进度"));
            ink.setStrokeCap(Paint.Cap.ROUND);
            ink.setStrokeWidth(a.dp(4));
        }
        @Override protected void onDraw(Canvas c) {
            float left = getPaddingLeft(), right = getWidth() - getPaddingRight(), y = getHeight() / 2f;
            float x = left + (right - left) * getProgress() / Math.max(1, getMax());
            ink.setColor(0xff49485f);
            c.drawLine(left, y, right, y, ink);
            if (isEnabled()) {
                ink.setColor(ACCENT);
                c.drawLine(left, y, x, y, ink);
                c.drawCircle(x, y, a.dp(isPressed() || isFocused() ? 8 : 6), ink);
            }
        }
    }

    void refresh() {
        PlayerService p = a.player;
        if (p == null || p.current() == null) return;
        Track t = p.current();
        boolean changed = track != t;
        if (changed||reload) {
            track = t;
            Track shown=LocalLibrary.display(a,t);
            dragging = false;
            title.setText(shown.title);
            artist.setText(Lang.artist(shown.artist) + (TextUtils.isEmpty(shown.album) || "未知专辑".equals(shown.album)
                    ? "" : "  ·  " + shown.album));
            backdrop(null);
            cover.setImageDrawable(new Art.Sleeve(false, a.dp(18), t.uri.hashCode()));
            a.covers.load(cover, t, a.dp(Math.min(430, Math.min(a.width(), a.height()))));
        }
        boolean liked = t.isCloud()?a.cloud.liked(t):a.store.contains(LibraryStore.FAVORITES, t);
        like.setImageDrawable(new Art(liked ? "liked" : "heart", liked ? ROSE : SUB));
        like.setContentDescription(liked ? Lang.t("取消喜欢") : Lang.t("喜欢"));
        play.setImageDrawable(new Art(p.isPlaying() ? "pause" : "play", BG));
        play.setContentDescription(p.isPlaying() ? Lang.t("暂停") : Lang.t("播放"));
        status.setText(!t.isCloud() ? "" : p.isPreparing() ? Lang.t("正在缓冲…")
                : p.isPlaying() ? Lang.t("云端播放") : Lang.t("云端歌曲"));
        mode.setImageDrawable(new Art("mode" + p.mode(), p.mode() == 0 ? SUB : ACCENT));
        mode.setContentDescription(p.modeName() + Lang.t("，点击切换"));
        queue.setContentDescription(Lang.t("播放队列，共 ") + p.queue().size() + Lang.t(" 首"));
        String uri = a.store.lyricUri(t);
        if (changed || reload || !TextUtils.equals(uri, link)) {
            cancelLyrics();
            link = uri;
            reload = loaded = manualScroll = false;
            followAfter = 0;
            active = -1;
            lyrics = null;
            rows.notifyDataSetChanged();
            if (showingLyrics) loadLyrics();
            else if (!changed && !TextUtils.isEmpty(link)) tab(true);
        }
        tick();
    }

    void invalidateLyrics(){reload=true;refresh();}
    void tick() {
        PlayerService p = a.player;
        if (p == null || track == null || track != p.current() || dragging) return;
        long left=p.sleepRemaining();
        String state=left<0?Lang.t("本曲结束"):left>0?clock(left):!track.isCloud()?"":p.isPreparing()?Lang.t("正在缓冲…"):p.isPlaying()?Lang.t("云端播放"):Lang.t("云端歌曲");
        if(!state.contentEquals(status.getText()))status.setText(state);
        int pos = p.position(), total = p.duration();
        if (seek.getMax() != total) seek.setMax(total);
        seek.setEnabled(total > 0);
        seek.setProgress(pos);
        String value = clock(pos);
        if (!value.contentEquals(elapsed.getText())) elapsed.setText(value);
        value = clock(total);
        if (!value.contentEquals(duration.getText())) duration.setText(value);
        if (!showingLyrics || lyrics == null || !lyrics.timed()) return;
        int next = lyrics.current(pos);
        boolean moved = next != active;
        if (moved) {
            active = next;
            rows.notifyDataSetChanged();
        }
        if (manualScroll || SystemClock.elapsedRealtime() < followAfter) return;
        if (!moved && followAfter == 0) return;
        followAfter = 0;
        if (next < 0) {
            if (pos < lyrics.timeMs(0)) lines.setSelection(0);
            return;
        }
        int offset = Math.max(0, (lines.getHeight() - a.dp(42)) / 2);
        if (next >= lines.getFirstVisiblePosition() && next <= lines.getLastVisiblePosition()) {
            lines.smoothScrollToPositionFromTop(next, offset, 210);
        } else lines.setSelectionFromTop(next, offset);
    }

    private void buildSheet(FrameLayout stage) {
        sheet = a.box(true);
        sheet.setGravity(Gravity.CENTER);
        stage.addView(sheet, new FrameLayout.LayoutParams(FILL, FILL));
        lines = a.put(sheet, a.list(), FILL, 0, 1);
        lines.setAdapter(rows);
        lines.setOnItemClickListener((parent, view, i, id) -> {
            if (lyrics == null || !lyrics.timed() || i >= lyrics.size() || a.player == null) return;
            manualScroll = false;
            followAfter = 0;
            a.player.seekTo(lyrics.timeMs(i));
        });
        lines.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScroll(AbsListView v, int first, int count, int total) {}
            @Override public void onScrollStateChanged(AbsListView v, int state) {
                if (state == SCROLL_STATE_TOUCH_SCROLL) manualScroll = true;
                if (state == SCROLL_STATE_IDLE && manualScroll) {
                    manualScroll = false;
                    followAfter = SystemClock.elapsedRealtime() + 3500;
                }
            }
        });
        message = a.put(sheet, a.words("", 15, SUB), FILL, AUTO);
        a.pad(message, 0, 10);
        LinearLayout actions=a.put(sheet,a.box(false),FILL,40);
        actions.setGravity(Gravity.CENTER);
        pick = a.put(actions, a.button(Lang.t("选择歌词"), SOFT, INK, v -> {
            reload = true;
            a.pickLyrics();
        }), AUTO, 38);
        a.pad(pick,8,0);
        a.gap(actions,5);
        TextView edit=a.put(actions,a.button(Lang.t("管理歌词"),SOFT,INK,v->{if(track!=null)a.tools.lyrics(track,lyrics);}),AUTO,38);
        a.pad(edit,8,0);
        a.gap(sheet, 8);
    }

    private void cancelLyrics() {
        request++;
        if (lyricTask != null) {
            lyricTask.cancel(true);
            lyricTask = null;
            loaded = false;
        }
    }

    private void loadLyrics() {
        if (track == null || !showingLyrics) return;
        loaded = true;
        lines.setVisibility(View.GONE);
        message.setVisibility(View.VISIBLE);
        message.setText(Lang.t("正在读取歌词…"));
        pick.setText(Lang.t("选择歌词"));
        final int id = ++request;
        final Track song = track;
        final String source = link;
        lyricTask = a.io.submit(() -> {
            if (id != request) return;
            Lyrics data = Lyrics.override(a,song);
            if (data==null&&!TextUtils.isEmpty(source)) {
                try { data = Lyrics.read(a, Uri.parse(source)); }
                catch (IOException | SecurityException ignored) { }
            }
            if (id != request || Thread.currentThread().isInterrupted()) return;
            if (data == null || data.size() == 0) {
                if(!song.isCloud())data=Lyrics.local(a,song);
                if ((data==null||data.size()==0)&&(song.isCloud()||CloudMusic.hasMatch(a,song))) {
                    try { data = CloudMusic.lyrics(a.getApplicationContext(), song); }
                    catch (IOException | RuntimeException ignored) { /* Keep local import available. */ }
                }
            }
            final Lyrics result = data;
            a.runOnUiThread(() -> {
                if (id != request || root.getParent() == null || !showingLyrics
                        || a.player == null || a.player.current() != song) return;
                lyricTask = null;
                if (result == null || result.size() == 0) {
                    loaded = !song.isCloud();
                    message.setText(song.isCloud() ? Lang.t("云端歌词暂不可用，可选择本地歌词")
                            : TextUtils.isEmpty(source) ? Lang.t("可选择 LRC 或 TXT 歌词") : Lang.t("歌词无法读取，请重新选择"));
                    return;
                }
                lyrics = result;
                message.setVisibility(View.GONE);
                lines.setVisibility(View.VISIBLE);
                pick.setText(Lang.t("更换歌词"));
                rows.notifyDataSetChanged();
                lines.setSelection(0);
                lines.post(this::tick);
            });
        });
    }

    private final class LyricsRows extends BaseAdapter {
        @Override public int getCount() { return lyrics == null ? 0 : lyrics.size(); }
        @Override public String getItem(int i) { return lyrics.line(i); }
        @Override public long getItemId(int i) { return i; }
        @Override public boolean isEnabled(int i) { return lyrics != null && lyrics.timed(); }
        @Override public boolean areAllItemsEnabled() { return false; }
        @Override public View getView(int i, View old, ViewGroup parent) {
            TextView row = old == null ? a.words("", compact ? 16 : 18, SUB) : (TextView) old;
            a.pad(row, 5, compact ? 7 : 10);
            row.setText(getItem(i));
            row.setTypeface(i == active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            row.setTextColor(i == active ? ACCENT : lyrics.timed() ? SUB : INK);
            return row;
        }
    }
}
