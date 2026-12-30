// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import android.annotation.TargetApi;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.res.AssetFileDescriptor;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.MediaPlayer;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** The binder, callbacks and MediaPlayer all run on the main looper. */
@SuppressWarnings("deprecation")
public final class PlayerService extends Service implements AudioManager.OnAudioFocusChangeListener {
    public static final int SEQUENTIAL = QueueOrder.SEQUENTIAL, REPEAT_ALL = QueueOrder.REPEAT_ALL,
            REPEAT_ONE = QueueOrder.REPEAT_ONE, SHUFFLE = QueueOrder.SHUFFLE;
    private static final String[] MODE_NAMES = {"顺序播放", "列表循环", "单曲循环", "随机播放"};
    private static final String CHANNEL = "playback";
    private static final String STREAM_ERROR = "云端歌曲暂不可用，请检查登录状态、网络或播放权限";
    private static final int NOTIFICATION = 21;
    private static final String BACK = "previous", PLAY = "play", PAUSE = "pause",
            FORWARD = "next", STOP = "stop";
    // A new service can be bound while the last instance is flushing its queue.
    private static final ExecutorService STORAGE = Executors.newSingleThreadExecutor();
    private static final ExecutorService SOURCES = Executors.newFixedThreadPool(2);

    public interface Listener {
        void onPlayerChanged();
        void onPlayerError(String message);
    }

    public final class LocalBinder extends Binder {
        public PlayerService service() { return PlayerService.this; }
    }

    private final LocalBinder binder = new LocalBinder();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ArrayList<Track> tracks = new ArrayList<>();
    private final List<Track> view = Collections.unmodifiableList(tracks);
    private final QueueOrder order = new QueueOrder();
    private final Object snapshotLock = new Object();
    private ArrayList<Track> pendingSnapshot;
    private Listener listener;
    private SharedPreferences state;
    private AudioManager audio;
    private NotificationManager notifications;
    private Session21 session;
    private MediaPlayer player;
    private PlaybackFx fx;
    private PlaybackReport listening;
    private NextDecoder standby;
    private long sleepDeadline, queueVersion;
    private float speed = 1;
    private int outputId, radioMode;
    private long radioAccount;
    private Track radioSeed;
    private Future<?> refill;
    private boolean waitingRadio, emptyRadio, ratePending;
    private int refillTicket;
    private final Runnable sleep = this::expireTimer;
    private final Runnable preload = () -> { if (standby != null) standby.prepare(SOURCES); };
    private int index = -1, mode, offset, length, failures;
    private volatile int generation;
    private Future<?> cloudRequest;
    private float playbackVolume = 1f;
    private boolean foreground, preparing, buffering, playing, seeking, focused, resumeOnGain;
    private boolean destroyed, restoring = true;

    private final BroadcastReceiver noisy = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction())) pause();
        }
    };
    private final Runnable idle = () -> { if (!playing) stop(); };
    private final Runnable timeout = () -> { if (isPreparing()) failed(); };
    private final Runnable checkpoint = new Runnable() {
        @Override public void run() {
            if (playing) {
                savePosition();
                main.postDelayed(this, 15000);
            }
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        Lang.configure(getSharedPreferences("ui",MODE_PRIVATE));
        state = getSharedPreferences("netodia.player", MODE_PRIVATE);
        listening = new PlaybackReport(this, main);
        if (Build.VERSION.SDK_INT >= 23) speed = state.getFloat("rate", 1);
        int saved = state.getInt("mode", SEQUENTIAL);
        if (saved >= SEQUENTIAL && saved <= SHUFFLE) mode = saved;
        audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        notifications = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) Channels26.create(notifications);
        if (Build.VERSION.SDK_INT >= 21) session = new Session21(this);
        IntentFilter filter = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        if (Build.VERSION.SDK_INT >= 33) Receivers33.register(this, noisy, filter);
        else registerReceiver(noisy, filter);
        restore();
    }

    @Override public IBinder onBind(Intent intent) { return binder; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        if (STOP.equals(action)) stop();
        else if (BACK.equals(action)) previous();
        else if (FORWARD.equals(action)) next();
        else if (PLAY.equals(action)) resume();
        else if (PAUSE.equals(action)) pause();
        if (!foreground) stopSelf(startId);
        return START_NOT_STICKY;
    }

    @Override public void onDestroy() {
        destroyed = true;
        queueVersion++;
        listener = null;
        listening.close();
        cancelRefill();
        main.removeCallbacks(sleep);
        savePosition();
        dropPlayer();
        abandonFocus();
        main.removeCallbacks(idle);
        main.removeCallbacks(checkpoint);
        unregisterReceiver(noisy);
        if (session != null) session.release();
        if (foreground) stopForeground(true);
        super.onDestroy();
    }

    public void setListener(Listener listener) { this.listener = listener; }
    public List<Track> queue() { return view; }
    public int index() { return index; }
    public Track current() { return index >= 0 && index < tracks.size() ? tracks.get(index) : null; }
    public boolean isPlaying() { return playing; }
    public boolean isPreparing() { return preparing || (playing && buffering); }
    public int mode() { return isRadio() ? SEQUENTIAL : mode; }
    public String modeName() { return Lang.t(MODE_NAMES[mode()]); }
    public long queueVersion() { return queueVersion; }
    public boolean isRadio() { return radioMode != 0; }
    SharedPreferences settings() { return state; }
    PlaybackFx effects() { return fx; }
    float duck() { return playbackVolume; }
    float speed() { return speed; }
    int outputId() { return outputId; }
    public int position() {
        if (player != null && !preparing && !seeking) {
            try { return Math.max(0, player.getCurrentPosition()); }
            catch (IllegalStateException ignored) { /* The error callback will release it. */ }
        }
        return offset;
    }
    public int duration() {
        if (length > 0) return length;
        Track t = current();
        return t == null ? 0 : (int) Math.min(Integer.MAX_VALUE, Math.max(0L, t.duration));
    }

    public void cycleMode() { setMode((mode() + 1) % MODE_NAMES.length); }

    public void setMode(int value) {
        if (value < SEQUENTIAL || value > SHUFFLE || (mode == value && !isRadio())) return;
        if (waitingRadio) stop();
        endRadio();
        mode = value;
        order.reset();
        state.edit().putInt("mode", mode).apply();
        scheduleNext();
        changed();
    }

    public void play(List<Track> items, int at) {
        playRadio(items, at, 0, null);
    }

    public void playRadio(List<Track> items, int at) { playRadio(items, at, CloudMusic.FM); }
    public void playRadio(List<Track> items, int at, int channel) {
        if (items != null && at >= 0 && at < items.size()) playRadio(items, at, channel, items.get(at));
    }

    public void playRadio(List<Track> items, int at, int channel, Track seed) {
        if (items == null || at < 0 || at >= items.size()) return;
        listening.finish(false);
        endRadio();
        if (channel != 0) {
            radioMode = channel;
            radioSeed = seed == null ? items.get(at) : seed;
            radioAccount = CloudExtras.generation();
        }
        // The caller may pass the queue's own unmodifiable view.
        ArrayList<Track> copy = new ArrayList<>(items);
        tracks.clear();
        tracks.addAll(copy);
        saveQueue();
        playAt(at);
    }

    public void playAt(int at) {
        if (at < 0 || at >= tracks.size()) return;
        listening.finish(false);
        cancelRefill();
        order.reset();
        failures = 0;
        select(at, 0);
    }

    public void append(Track track) { add(track, false); }
    public void insertNext(Track track) { add(track, true); }
    public void appendAll(List<Track> items) { appendAll(items, queueVersion); }
    public boolean appendAll(List<Track> items, long expected) { return bulk(items, expected, false); }
    public boolean prependAll(List<Track> items, long expected) { return bulk(items, expected, true); }

    private boolean bulk(List<Track> items, long expected, boolean front) {
        if (destroyed || expected != queueVersion || items == null) return false;
        if (items.isEmpty()) return true;
        ArrayList<Track> copy = new ArrayList<>(items);
        if (copy.contains(null)) return false;
        tracks.addAll(front ? 0 : tracks.size(), copy);
        if (index < 0) index = 0;
        else if (front) index += copy.size();
        order.reset();
        edited();
        return true;
    }

    public void move(int from, int to) {
        if (from < 0 || to < 0 || from == to || from >= tracks.size() || to >= tracks.size()) return;
        Track moved = tracks.remove(from);
        tracks.add(to, moved);
        index = QueueOrder.afterMove(index, from, to);
        order.reset();
        edited();
    }

    private void edited() {
        saveQueue();
        savePosition();
        scheduleNext();
        changed();
    }

    private void add(Track track, boolean next) {
        if (track == null) return;
        tracks.add(next ? index + 1 : tracks.size(), track);
        if (next) order.insertNext(tracks.size(), index, mode);
        else order.reset();
        if (index < 0) index = 0;
        edited();
    }

    public void removeAt(int at) {
        if (at < 0 || at >= tracks.size()) return;
        if (at == index) { listening.finish(false); cancelRefill(); }
        tracks.remove(at);
        order.reset();
        saveQueue();
        if (tracks.isEmpty()) {
            index = -1;
            offset = 0;
            stop();
        } else if (at == index) {
            index = Math.min(at, tracks.size() - 1);
            failures = offset = 0;
            if (playing && !tracks.get(index).isCloud()) select(index, 0);
            else {
                dropPlayer();
                stop();
            }
        } else {
            if (at < index) index--;
            savePosition();
            scheduleNext();
            changed();
        }
    }

    public void clear() {
        listening.finish(false);
        endRadio();
        tracks.clear();
        order.reset();
        index = -1;
        saveQueue();
        stop();
    }

    public void next() {
        if (waitingRadio) return;
        listening.finish(false);
        int at = order.next(tracks.size(), index, mode(), false);
        failures = 0;
        if (at >= 0) select(at, 0);
        else if (isRadio() && playing) waitForRadio();
        else if (!tracks.isEmpty()) completedQueue();
    }

    public void previous() {
        listening.finish(false);
        cancelRefill();
        int at = order.previous(tracks.size(), index, mode());
        failures = 0;
        if (at >= 0) select(at, 0);
    }

    private void completedQueue() {
        dropPlayer();
        offset = 0;
        stop();
    }

    public void toggle() { if (playing) pause(); else resume(); }

    public void reloadQuality() {
        if (!playing || waitingRadio || current() == null || !current().isCloud()) return;
        listening.suspend();
        select(index, position());
    }

    private void endRadio() {
        cancelRefill();
        radioMode = 0;
        radioSeed = null;
        emptyRadio = false;
    }

    private void cancelRefill() {
        refillTicket++;
        if (refill != null) refill.cancel(true);
        refill = null;
        waitingRadio = false;
    }

    private void refillRadio() {
        if (!isRadio() || refill != null || tracks.size() - index > 2 || emptyRadio) return;
        if (radioAccount == 0 || radioAccount != CloudExtras.generation()) {
            emptyRadio = true;
            return;
        }
        final int ticket = ++refillTicket, channel = radioMode;
        final long account = radioAccount;
        final Track seed = radioSeed;
        final Context app = getApplicationContext();
        refill = SOURCES.submit(() -> {
            List<Track> result = null;
            try { result = CloudExtras.radio(app, channel, seed, account); }
            catch (IOException | RuntimeException ignored) { /* Finish any already-queued tracks. */ }
            final List<Track> items = result;
            main.post(() -> {
                if (ticket != refillTicket || destroyed) return;
                refill = null;
                int before = tracks.size();
                if (items != null && account == CloudExtras.generation()) {
                    java.util.HashSet<String> recent = new java.util.HashSet<>();
                    for (int n = Math.max(0, before - 12); n < before; n++) recent.add(tracks.get(n).uri);
                    for (Track track : items) {
                        if (track != null && track.isCloud() && recent.add(track.uri)) tracks.add(track);
                    }
                }
                emptyRadio = tracks.size() == before;
                if (!emptyRadio) {
                    // A long-running radio should not grow without bound on a small phone.
                    if (index > 200) {
                        tracks.subList(0, index - 100).clear();
                        index = 100;
                    }
                    order.reset();
                    edited();
                }
                if (waitingRadio) {
                    waitingRadio = false;
                    if (index + 1 < tracks.size()) select(index + 1, 0);
                    else { completedQueue(); report(Lang.t("没有新的推荐歌曲，请稍后重试")); }
                }
            });
        });
    }

    private void waitForRadio() {
        refillRadio();
        if (refill == null) {
            completedQueue();
            report(Lang.t("没有新的推荐歌曲，请稍后重试"));
            return;
        }
        dropPlayer();
        offset = 0;
        preparing = waitingRadio = true;
        main.postDelayed(timeout, 30000);
        publish();
    }

    /** Zero disables the timer. A negative value stops at the current track boundary. */
    public void sleepAfter(long millis) {
        main.removeCallbacks(sleep);
        sleepDeadline = millis < 0 ? -1 : millis == 0 ? 0 : SystemClock.elapsedRealtime() + millis;
        if (millis > 0) main.postDelayed(sleep, millis);
        scheduleNext();
        changed();
    }

    public long sleepRemaining() {
        return sleepDeadline <= 0 ? sleepDeadline : Math.max(0, sleepDeadline - SystemClock.elapsedRealtime());
    }

    private void expireTimer() {
        if (sleepDeadline <= 0) return;
        long remaining = sleepRemaining();
        if (remaining > 0) main.postDelayed(sleep, remaining);
        else stop();
    }

    void speed(float value) {
        if (Build.VERSION.SDK_INT < 23 || !(value >= 0.5f && value <= 2)) return;
        listening.suspend();
        boolean immediate = playing && player != null && !preparing;
        if (immediate && !PlaybackFx.Rate23.apply(player, value)) {
            if (!seeking) listening.resume();
            report(Lang.t("当前设备或格式不支持所选倍速"));
            return;
        }
        ratePending = !immediate;
        speed = value;
        state.edit().putFloat("rate", value).apply();
        if (!seeking) listening.resume();
        scheduleNext();
        publish();
    }

    void output(int id) {
        if (Build.VERSION.SDK_INT < 28) return;
        if (player != null && !preparing && !PlaybackFx.Output28.route(this, player, id)) {
            report(Lang.t("系统无法切换到此输出设备"));
            return;
        }
        outputId = id;
        scheduleNext();
    }

    void route(MediaPlayer target) {
        if (outputId != 0 && Build.VERSION.SDK_INT >= 28
                && !PlaybackFx.Output28.route(this, target, outputId)) outputId = 0;
    }

    void updateGain() {
        if (fx == null || current() == null || current().isCloud()) return;
        final Track song = current();
        final PlaybackFx active = fx;
        SOURCES.execute(() -> {
            AudioTags data = PlaybackFx.read(this, state, song);
            main.post(() -> {
                if (fx != active || destroyed) return;
                fx.applyGain(data);
                scheduleNext();
                primaryVolume(1);
            });
        });
    }

    private void cancelNext() {
        main.removeCallbacks(preload);
        if (standby != null) standby.cancel();
        standby = null;
    }

    void scheduleNext() {
        cancelNext();
        int seconds = state.getInt("transition", 0);
        if (seconds < 0 || !playing || player == null || preparing || seeking || isRadio()
                || sleepDeadline < 0 || current() == null || current().isCloud() || duration() <= 0) return;
        int at = order.peek(tracks.size(), index, mode());
        if (at < 0 || tracks.get(at).isCloud()) return;
        standby = new NextDecoder(this, player, tracks.get(at), at, seconds, main);
        long untilEnd = (long)((duration() - position()) / speed);
        main.postDelayed(preload, Math.max(0, untilEnd - 6000 - (long)(seconds * 1000 / speed)));
    }

    private void resume() {
        if (playing || current() == null) return;
        if (sleepDeadline > 0 && sleepRemaining() == 0) { stop(); return; }
        failures = 0;
        if (player == null && !preparing) {
            select(index, offset);
        } else if (activate()) {
            if (preparing) publish();
            else startAudio();
        }
    }

    public void pause() { pause(false); }

    private void pause(boolean transientLoss) {
        cancelRefill();
        cancelNext();
        listening.suspend();
        resumeOnGain = transientLoss;
        if (!transientLoss) abandonFocus();
        if (!playing) return;
        playing = false;
        if (current() != null && current().isCloud() && (preparing || !transientLoss)) {
            // Cancel pending lookups and stop network buffering on an explicit pause.
            // A later play request gets a fresh authorization for the saved position.
            offset = position();
            dropPlayer();
            abandonFocus();
        } else if (player != null && !preparing) {
            try { player.pause(); }
            catch (IllegalStateException ignored) { dropPlayer(); }
        }
        publish();
    }

    /** End the foreground service, keeping an explicit, paused resume point. */
    public void stop() {
        listening.finish(false);
        cancelRefill();
        sleepDeadline = 0;
        main.removeCallbacks(sleep);
        offset = current() == null ? 0 : position();
        playing = false;
        dropPlayer();
        abandonFocus();
        if (foreground) stopForeground(true);
        foreground = false;
        stopSelf();
        publish();
    }

    public void seekTo(int ms) {
        if (current() == null) return;
        cancelNext();
        listening.suspend();
        int end = duration();
        offset = Math.max(0, end > 0 ? Math.min(ms, end - 1) : ms);
        if (player != null && !preparing) {
            try {
                seeking = true;
                player.seekTo(offset);
            } catch (IllegalStateException error) {
                seeking = false;
                scheduleNext();
                listening.resume();
                report(Lang.t("该音频暂时无法调整进度"));
            }
        }
        savePosition();
        if (session != null && foreground) session.update(this);
        changed();
    }

    private void select(int at, int start) {
        dropPlayer();
        index = at;
        offset = Math.max(0, start);
        preparing = true;
        final int ticket = generation;
        final Track selected = current();
        if (!activate()) return;
        publish();
        if (ticket != generation || destroyed) return;
        main.postDelayed(timeout, 30000);
        if (selected.isCloud()) {
            // Resolve only the entry being played. Queue snapshots, notifications
            // and history contain an internal track ID, never the temporary URL.
            final Context app = getApplicationContext();
            cloudRequest = SOURCES.submit(() -> {
                if (ticket != generation) return;
                try {
                    final String stream = CloudMusic.stream(app, selected);
                    if (ticket != generation || Thread.currentThread().isInterrupted()) return;
                    main.post(() -> prepare(ticket, null, stream, null));
                } catch (IOException | RuntimeException ex) {
                    final String message = ex instanceof CloudMusic.PlaybackException
                            ? ex.getMessage() : Lang.t(STREAM_ERROR);
                    main.post(() -> {
                        if (!destroyed && ticket == generation) streamFailed(message);
                    });
                }
            });
            return;
        }
        // The local branch only hands the decoder a descriptor. A stored URI
        // cannot be interpreted as a remote playback address.
        final String address = selected.uri;
        SOURCES.execute(() -> {
            if (ticket != generation) return;
            final AudioTags tags = PlaybackFx.read(this, state, selected);
            if (ticket != generation) return;
            AssetFileDescriptor source = null;
            try {
                Uri uri = Uri.parse(address);
                if ("content".equals(uri.getScheme()) || "file".equals(uri.getScheme())) {
                    source = getContentResolver().openAssetFileDescriptor(uri, "r");
                }
            } catch (Exception ignored) { /* Missing file, unsupported URI or revoked grant. */ }
            final AssetFileDescriptor opened = source;
            main.post(() -> prepare(ticket, opened, null, tags));
        });
    }

    private void prepare(int ticket, AssetFileDescriptor source, String stream, AudioTags tags) {
        try {
            if (destroyed || ticket != generation) return;
            cloudRequest = null;
            boolean cloud = current().isCloud();
            if (cloud) {
                if (!playing || stream == null || !stream.startsWith("https://")) {
                    streamFailed(Lang.t(STREAM_ERROR));
                    return;
                }
            } else if (source == null) { failed(); return; }
            player = new MediaPlayer();
            player.setAudioStreamType(AudioManager.STREAM_MUSIC);
            player.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK);
            watch(player);
            player.setOnPreparedListener(mp -> {
                if (mp != player) return;
                main.removeCallbacks(timeout);
                preparing = buffering = false;
                try { length = Math.max(0, mp.getDuration()); }
                catch (IllegalStateException ex) { failed(); return; }
                fx = new PlaybackFx(mp, state, tags);
                route(mp);
                if (length > 0 && offset >= length) offset = 0;
                if (offset > 0) seekTo(offset);
                if (mp != player) return;
                if (playing) startAudio();
                else publish();
            });
            if (cloud) {
                player.setOnInfoListener((mp, what, extra) -> {
                    if (mp != player || preparing) return false;
                    if (what != MediaPlayer.MEDIA_INFO_BUFFERING_START
                            && what != MediaPlayer.MEDIA_INFO_BUFFERING_END) return false;
                    boolean stalled = what == MediaPlayer.MEDIA_INFO_BUFFERING_START;
                    if (buffering != stalled) {
                        if (stalled) listening.suspend();
                        buffering = stalled;
                        if (!stalled && !seeking) listening.resume();
                        main.removeCallbacks(timeout);
                        if (buffering) main.postDelayed(timeout, 30000);
                        publish();
                    }
                    return true;
                });
                // Only the authenticated resolver may supply this HTTPS address.
                // Do not pass account cookies or custom request headers to the CDN.
                player.setDataSource(stream);
            } else {
                long size = source.getDeclaredLength();
                if (size < 0) player.setDataSource(source.getFileDescriptor());
                else player.setDataSource(source.getFileDescriptor(), source.getStartOffset(), size);
            }
            player.prepareAsync();
        } catch (IOException | RuntimeException ex) {
            failed();
        } finally {
            if (source != null) try { source.close(); } catch (IOException ignored) { }
        }
    }

    private void watch(MediaPlayer decoder) {
        decoder.setOnErrorListener((mp, what, extra) -> {
            if (mp == player) failed();
            return true;
        });
        decoder.setOnSeekCompleteListener(mp -> {
            if (mp != player) return;
            seeking = false;
            listening.resume();
            scheduleNext();
        });
        decoder.setOnCompletionListener(mp -> {
            if (mp != player || !playing) return;
            listening.finish(true);
            failures = 0;
            if (sleepDeadline != 0 && sleepRemaining() <= 0) { completedQueue(); return; }
            int at = order.next(tracks.size(), index, mode(), true);
            if (at < 0) {
                if (isRadio()) waitForRadio(); else completedQueue();
            } else if (standby != null && standby.ready(at, tracks.get(at))) {
                NextDecoder prepared = standby;
                standby = null;
                MediaPlayer promoted = prepared.promote();
                dropPlayer();
                index = at;
                offset = 0;
                player = promoted;
                fx = prepared.effects();
                watch(player);
                try { length = player.getDuration(); }
                catch (IllegalStateException invalid) { select(at, 0); return; }
                startAudio();
            } else select(at, 0);
        });
    }

    private void startAudio() {
        volume(playbackVolume);
        try { player.start(); }
        catch (IllegalStateException ex) { failed(); return; }
        if ((speed != 1 || ratePending) && Build.VERSION.SDK_INT >= 23 && !PlaybackFx.Rate23.apply(player, speed)) {
            speed = 1;
            state.edit().remove("rate").apply();
            report(Lang.t("当前设备或格式不支持所选倍速，已恢复原速"));
        }
        ratePending = false;
        if (!seeking) listening.resume();
        scheduleNext();
        refillRadio();
        if (buffering) {
            main.removeCallbacks(timeout);
            main.postDelayed(timeout, 30000);
        }
        final Track started = current();
        final Context app = getApplicationContext();
        STORAGE.execute(() -> LibraryStore.record(app, started));
        publish();
    }

    private void failed() {
        if (current() != null && current().isCloud()) {
            streamFailed(Lang.t(STREAM_ERROR));
            return;
        }
        boolean skip = playing && ++failures < Math.min(10, tracks.size());
        int at = skip ? order.next(tracks.size(), index, mode(), false) : -1;
        dropPlayer();
        offset = 0;
        if (at >= 0 && !tracks.get(at).isCloud()) {
            if (failures == 1) report(Lang.t("无法播放此音频，正在尝试下一首"));
            select(at, 0);
        } else {
            stop();
            report(Lang.t("无法播放，请检查文件、读取权限或设备支持的格式"));
        }
    }

    private void streamFailed(String message) {
        // A failed request never probes adjacent tracks, or retries under repeat-one.
        stop();
        if (message == null || message.isEmpty() || message.length() > 128
                || message.contains("://") || message.contains("\n")) message = Lang.t(STREAM_ERROR);
        report(message);
    }

    private void dropPlayer() {
        cancelNext();
        if (fx != null) { fx.release(); fx = null; }
        generation++;
        if (cloudRequest != null) {
            cloudRequest.cancel(true);
            cloudRequest = null;
        }
        main.removeCallbacks(timeout);
        if (player != null) {
            player.release();
            player = null;
        }
        preparing = seeking = buffering = false;
        length = 0;
    }

    private boolean activate() {
        playing = true;
        resumeOnGain = false;
        try {
            if (!foreground) {
                // Only initiated from the visible activity. Promote before requesting
                // focus so target-35 devices can also grant it during a screen lock.
                startService(new Intent(this, PlayerService.class));
                startForeground(NOTIFICATION, notification());
                foreground = true;
            }
            if (!focused) {
                focused = audio.requestAudioFocus(this, AudioManager.STREAM_MUSIC,
                        AudioManager.AUDIOFOCUS_GAIN) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
            }
            if (focused) return true;
        } catch (RuntimeException ex) {
            stop();
            report(Lang.t("无法启动后台播放，请返回应用重试"));
            return false;
        }
        stop();
        report(Lang.t("暂时无法取得音频焦点，请稍后再试"));
        return false;
    }

    private void abandonFocus() {
        resumeOnGain = false;
        if (focused) audio.abandonAudioFocus(this);
        focused = false;
        volume(1f);
    }

    private void volume(float value) {
        playbackVolume = value;
        primaryVolume(1);
        if (standby != null) standby.volumes();
    }

    void primaryVolume(float envelope) {
        if (fx != null) fx.volume(playbackVolume * envelope);
    }

    @Override public void onAudioFocusChange(int change) {
        if (!focused || destroyed) return;
        switch (change) {
            case AudioManager.AUDIOFOCUS_GAIN:
                volume(1f);
                if (resumeOnGain) resume();
                break;
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK:
                volume(0.2f);
                break;
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT:
                if (playing) pause(true);
                break;
            case AudioManager.AUDIOFOCUS_LOSS:
                pause();
                break;
        }
    }

    private void changed() { if (listener != null) listener.onPlayerChanged(); }
    private void report(String message) {
        if (listener != null) listener.onPlayerError(message);
        else Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    // On API 33+ this notification always carries a MediaSession via
    // MediaStyle. Android exempts these playback controls from POST_NOTIFICATIONS.
    @android.annotation.SuppressLint("NotificationPermission")
    private void publish() {
        main.removeCallbacks(idle);
        main.removeCallbacks(checkpoint);
        if (playing) main.postDelayed(checkpoint, 15000);
        else if (foreground) main.postDelayed(idle, 300000);
        savePosition();
        if (session != null) session.update(this);
        if (foreground && current() != null) {
            try { notifications.notify(NOTIFICATION, notification()); }
            catch (SecurityException ignored) { /* Notification visibility is user controlled. */ }
        }
        changed();
    }

    private static int immutable() {
        return Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0;
    }

    private PendingIntent command(String action) {
        Intent intent = new Intent(this, PlayerService.class).setAction(action);
        return PendingIntent.getService(this, 0, intent, immutable());
    }

    private PendingIntent openApp() {
        Intent open = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(this, 0, open, immutable());
    }

    private Notification notification() {
        Track track = current();
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? Channels26.builder(this) : new Notification.Builder(this);
        builder.setSmallIcon(R.drawable.ic_stat)
                .setWhen(0)
                .setOnlyAlertOnce(true)
                .setOngoing(playing)
                .setContentTitle(track.title)
                .setContentText(track.isCloud() && isPreparing() ? Lang.t("正在缓冲…") : track.artist)
                .setContentIntent(openApp())
                .setDeleteIntent(command(STOP));
        // Pre-Lollipop notifications only display three actions.
        if (session == null && !playing) builder.addAction(R.drawable.ic_stop, Lang.t("停止"), command(STOP));
        else builder.addAction(R.drawable.ic_prev, session == null ? Lang.t("上首") : Lang.t("上一首"), command(BACK));
        builder.addAction(playing ? R.drawable.ic_pause : R.drawable.ic_play,
                        playing ? Lang.t("暂停") : Lang.t("继续"), command(playing ? PAUSE : PLAY))
                .addAction(R.drawable.ic_next, session == null ? Lang.t("下首") : Lang.t("下一首"), command(FORWARD));
        if (session != null) {
            builder.addAction(R.drawable.ic_stop, Lang.t("停止"), command(STOP));
            session.style(builder);
        }
        return builder.build();
    }

    @TargetApi(33)
    private static final class Receivers33 {
        static void register(Context context, BroadcastReceiver receiver, IntentFilter filter) {
            context.registerReceiver(receiver, filter, RECEIVER_NOT_EXPORTED);
        }
    }

    @TargetApi(26)
    private static final class Channels26 {
        static void create(NotificationManager manager) {
            NotificationChannel channel = new NotificationChannel(CHANNEL, Lang.t("音乐播放"),
                    NotificationManager.IMPORTANCE_LOW);
            channel.setShowBadge(false);
            manager.createNotificationChannel(channel);
        }
        static Notification.Builder builder(Context context) {
            return new Notification.Builder(context, CHANNEL);
        }
    }

    @TargetApi(21)
    private static final class Session21 {
        private final MediaSession media;
        private Track track;
        private int duration;

        Session21(final PlayerService service) {
            media = new MediaSession(service, "Netodia");
            media.setSessionActivity(service.openApp());
            media.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS
                    | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
            media.setCallback(new MediaSession.Callback() {
                @Override public void onPlay() { service.resume(); }
                @Override public void onPause() { service.pause(); }
                @Override public void onStop() { service.stop(); }
                @Override public void onSkipToPrevious() { service.previous(); }
                @Override public void onSkipToNext() { service.next(); }
                @Override public void onSeekTo(long ms) {
                    service.seekTo((int) Math.max(0L, Math.min(Integer.MAX_VALUE, ms)));
                }
            });
        }

        void style(Notification.Builder builder) {
            builder.setStyle(new Notification.MediaStyle().setMediaSession(media.getSessionToken())
                    .setShowActionsInCompactView(0, 1, 2));
        }

        void update(PlayerService s) {
            if (!s.foreground || s.current() == null) {
                media.setActive(false);
                return;
            }
            if (track != s.current() || duration != s.duration()) {
                track = s.current();
                duration = s.duration();
                media.setMetadata(new MediaMetadata.Builder()
                        .putString(MediaMetadata.METADATA_KEY_TITLE, track.title)
                        .putString(MediaMetadata.METADATA_KEY_ARTIST, track.artist)
                        .putString(MediaMetadata.METADATA_KEY_ALBUM, track.album)
                        .putLong(MediaMetadata.METADATA_KEY_DURATION, duration)
                        .build());
            }
            int status = !s.playing ? PlaybackState.STATE_PAUSED :
                    s.isPreparing() ? PlaybackState.STATE_BUFFERING : PlaybackState.STATE_PLAYING;
            media.setPlaybackState(new PlaybackState.Builder()
                    .setState(status, s.position(), status == PlaybackState.STATE_PLAYING ? s.speed : 0f)
                    .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                            | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_SEEK_TO
                            | PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_SKIP_TO_NEXT
                            | PlaybackState.ACTION_STOP)
                    .build());
            if (!media.isActive()) media.setActive(true);
        }

        void release() { media.release(); }
    }

    private void savePosition() {
        if (restoring) return;
        state.edit().putInt("index", index).putInt("offset", position())
                .putString("uri", current() == null ? "" : current().uri).apply();
    }

    /** Stream one record per line so a large library needs no second JSON tree. */
    private void saveQueue() {
        queueVersion++;
        restoring = false;
        // A page load or drag can enqueue many edits faster than storage can write.
        // Keep only the latest pending snapshot in addition to one active write.
        synchronized (snapshotLock) {
            boolean scheduled = pendingSnapshot != null;
            pendingSnapshot = new ArrayList<>(tracks);
            if (scheduled) return;
        }
        final File target = new File(getFilesDir(), "queue.jsonl");
        STORAGE.execute(() -> {
            final ArrayList<Track> copy;
            synchronized (snapshotLock) {
                copy = pendingSnapshot;
                pendingSnapshot = null;
            }
            File temp = new File(target.getParentFile(), "queue.jsonl.tmp");
            try {
                BufferedWriter output = new BufferedWriter(new OutputStreamWriter(
                        new FileOutputStream(temp), "UTF-8"));
                try {
                    for (Track t : copy) {
                        output.write(t.toJson().toString());
                        output.newLine();
                    }
                } finally { output.close(); }
                if (!temp.renameTo(target)) throw new IOException();
            } catch (Exception error) {
                main.post(() -> { if (!destroyed) report(Lang.t("无法保存当前播放队列")); });
            }
        });
    }

    private void restore() {
        final File target = new File(getFilesDir(), "queue.jsonl");
        STORAGE.execute(() -> {
            final ArrayList<Track> loaded = new ArrayList<>();
            if (target.isFile()) {
                try {
                    BufferedReader input = new BufferedReader(new InputStreamReader(
                            new FileInputStream(target), "UTF-8"));
                    try {
                        String line;
                        while ((line = input.readLine()) != null) {
                            loaded.add(Track.fromJson(new JSONObject(line)));
                        }
                    } finally { input.close(); }
                } catch (Exception error) { loaded.clear(); }
            }
            main.post(() -> {
                if (destroyed || !restoring) return;
                restoring = false;
                if (loaded.isEmpty()) return;
                tracks.addAll(loaded);
                index = Math.max(0, Math.min(tracks.size() - 1, state.getInt("index", 0)));
                if (current().uri.equals(state.getString("uri", ""))) {
                    offset = Math.max(0, state.getInt("offset", 0));
                }
                // A restored queue remains silent until a user explicitly presses play.
                changed();
            });
        });
    }
}
