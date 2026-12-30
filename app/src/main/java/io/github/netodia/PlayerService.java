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
    private Listener listener;
    private SharedPreferences state;
    private AudioManager audio;
    private NotificationManager notifications;
    private Session21 session;
    private MediaPlayer player;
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
        state = getSharedPreferences("netodia.player", MODE_PRIVATE);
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
        listener = null;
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
    public int mode() { return mode; }
    public String modeName() { return MODE_NAMES[mode]; }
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

    public void cycleMode() { setMode((mode + 1) % MODE_NAMES.length); }

    public void setMode(int value) {
        if (value < SEQUENTIAL || value > SHUFFLE || mode == value) return;
        mode = value;
        order.reset();
        state.edit().putInt("mode", mode).apply();
        changed();
    }

    public void play(List<Track> items, int at) {
        if (items == null || at < 0 || at >= items.size()) return;
        // The caller may pass the queue's own unmodifiable view.
        ArrayList<Track> copy = new ArrayList<>(items);
        tracks.clear();
        tracks.addAll(copy);
        saveQueue();
        playAt(at);
    }

    public void playAt(int at) {
        if (at < 0 || at >= tracks.size()) return;
        order.reset();
        failures = 0;
        select(at, 0);
    }

    public void append(Track track) { add(track, false); }
    public void insertNext(Track track) { add(track, true); }

    private void add(Track track, boolean next) {
        if (track == null) return;
        tracks.add(next ? index + 1 : tracks.size(), track);
        if (next) order.insertNext(tracks.size(), index, mode);
        else order.reset();
        if (index < 0) index = 0;
        saveQueue();
        savePosition();
        changed();
    }

    public void removeAt(int at) {
        if (at < 0 || at >= tracks.size()) return;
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
            changed();
        }
    }

    public void clear() {
        tracks.clear();
        order.reset();
        index = -1;
        saveQueue();
        stop();
    }

    public void next() {
        int at = order.next(tracks.size(), index, mode, false);
        failures = 0;
        if (at >= 0) select(at, 0);
        else if (!tracks.isEmpty()) completedQueue();
    }

    public void previous() {
        int at = order.previous(tracks.size(), index, mode);
        failures = 0;
        if (at >= 0) select(at, 0);
    }

    private void completedQueue() {
        dropPlayer();
        offset = 0;
        stop();
    }

    public void toggle() { if (playing) pause(); else resume(); }

    private void resume() {
        if (playing || current() == null) return;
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
        int end = duration();
        offset = Math.max(0, end > 0 ? Math.min(ms, end - 1) : ms);
        if (player != null && !preparing) {
            try {
                seeking = true;
                player.seekTo(offset);
            } catch (IllegalStateException error) {
                seeking = false;
                report("该音频暂时无法调整进度");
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
                    main.post(() -> prepare(ticket, null, stream));
                } catch (IOException | RuntimeException ex) {
                    final String message = ex instanceof CloudMusic.PlaybackException
                            ? ex.getMessage() : STREAM_ERROR;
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
            AssetFileDescriptor source = null;
            try {
                Uri uri = Uri.parse(address);
                if ("content".equals(uri.getScheme()) || "file".equals(uri.getScheme())) {
                    source = getContentResolver().openAssetFileDescriptor(uri, "r");
                }
            } catch (Exception ignored) { /* Missing file, unsupported URI or revoked grant. */ }
            final AssetFileDescriptor opened = source;
            main.post(() -> prepare(ticket, opened, null));
        });
    }

    private void prepare(int ticket, AssetFileDescriptor source, String stream) {
        try {
            if (destroyed || ticket != generation) return;
            cloudRequest = null;
            boolean cloud = current().isCloud();
            if (cloud) {
                if (!playing || stream == null || !stream.startsWith("https://")) {
                    streamFailed(STREAM_ERROR);
                    return;
                }
            } else if (source == null) { failed(); return; }
            player = new MediaPlayer();
            player.setAudioStreamType(AudioManager.STREAM_MUSIC);
            player.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK);
            player.setOnErrorListener((mp, what, extra) -> {
                if (mp == player) failed();
                return true;
            });
            player.setOnPreparedListener(mp -> {
                if (mp != player) return;
                main.removeCallbacks(timeout);
                preparing = buffering = false;
                try { length = Math.max(0, mp.getDuration()); }
                catch (IllegalStateException ex) { failed(); return; }
                if (length > 0 && offset >= length) offset = 0;
                if (offset > 0) seekTo(offset);
                if (mp != player) return;
                if (playing) startAudio();
                else publish();
            });
            player.setOnSeekCompleteListener(mp -> {
                if (mp == player) seeking = false;
            });
            player.setOnCompletionListener(mp -> {
                if (mp != player || !playing) return;
                failures = 0;
                int at = order.next(tracks.size(), index, mode, true);
                if (at < 0) completedQueue();
                else select(at, 0);
            });
            if (cloud) {
                player.setOnInfoListener((mp, what, extra) -> {
                    if (mp != player || preparing) return false;
                    if (what != MediaPlayer.MEDIA_INFO_BUFFERING_START
                            && what != MediaPlayer.MEDIA_INFO_BUFFERING_END) return false;
                    boolean stalled = what == MediaPlayer.MEDIA_INFO_BUFFERING_START;
                    if (buffering != stalled) {
                        buffering = stalled;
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

    private void startAudio() {
        volume(playbackVolume);
        try { player.start(); }
        catch (IllegalStateException ex) { failed(); return; }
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
            streamFailed(STREAM_ERROR);
            return;
        }
        boolean skip = playing && ++failures < Math.min(10, tracks.size());
        int at = skip ? order.next(tracks.size(), index, mode, false) : -1;
        dropPlayer();
        offset = 0;
        if (at >= 0 && !tracks.get(at).isCloud()) {
            if (failures == 1) report("无法播放此音频，正在尝试下一首");
            select(at, 0);
        } else {
            stop();
            report("无法播放，请检查文件、读取权限或设备支持的格式");
        }
    }

    private void streamFailed(String message) {
        // A failed request never probes adjacent tracks, or retries under repeat-one.
        stop();
        if (message == null || message.isEmpty() || message.length() > 128
                || message.contains("://") || message.contains("\n")) message = STREAM_ERROR;
        report(message);
    }

    private void dropPlayer() {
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
            report("无法启动后台播放，请返回应用重试");
            return false;
        }
        stop();
        report("暂时无法取得音频焦点，请稍后再试");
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
        if (player != null && !preparing) {
            try { player.setVolume(value, value); } catch (IllegalStateException ignored) { }
        }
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
                .setContentText(track.isCloud() && isPreparing() ? "正在缓冲…" : track.artist)
                .setContentIntent(openApp())
                .setDeleteIntent(command(STOP));
        // Pre-Lollipop notifications only display three actions.
        if (session == null && !playing) builder.addAction(R.drawable.ic_stop, "停止", command(STOP));
        else builder.addAction(R.drawable.ic_prev, session == null ? "上首" : "上一首", command(BACK));
        builder.addAction(playing ? R.drawable.ic_pause : R.drawable.ic_play,
                        playing ? "暂停" : "继续", command(playing ? PAUSE : PLAY))
                .addAction(R.drawable.ic_next, session == null ? "下首" : "下一首", command(FORWARD));
        if (session != null) {
            builder.addAction(R.drawable.ic_stop, "停止", command(STOP));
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
            NotificationChannel channel = new NotificationChannel(CHANNEL, "音乐播放",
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
                    .setState(status, s.position(), status == PlaybackState.STATE_PLAYING ? 1f : 0f)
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
        restoring = false;
        final ArrayList<Track> copy = new ArrayList<>(tracks);
        final File target = new File(getFilesDir(), "queue.jsonl");
        STORAGE.execute(() -> {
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
                main.post(() -> { if (!destroyed) report("无法保存当前播放队列"); });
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
