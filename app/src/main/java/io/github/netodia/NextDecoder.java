// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import android.content.res.AssetFileDescriptor;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.PowerManager;
import java.io.IOException;
import java.util.concurrent.Executor;

/** A single cancellable local preload. The current decoder remains authoritative until completion. */
@SuppressWarnings("deprecation")
final class NextDecoder implements Runnable {
    private final PlayerService service;
    private final MediaPlayer primary;
    private final Track target;
    private final int index;
    private final Handler main;
    private final int seconds;
    private volatile boolean closed;
    private boolean linked, fading;
    private int overlap;
    private MediaPlayer next;
    private PlaybackFx fx;
    private float progress;

    NextDecoder(PlayerService service, MediaPlayer primary, Track track, int index,
                int seconds, Handler main) {
        this.service = service;
        this.primary = primary;
        this.index = index;
        target = track;
        this.seconds = seconds;
        this.main = main;
    }

    void prepare(Executor sources) {
        if (closed || target.isCloud()) return;
        sources.execute(() -> {
            if (closed) return;
            AssetFileDescriptor descriptor = null;
            AudioTags tags = null;
            try {
                Uri uri = Uri.parse(target.uri);
                if (!"file".equals(uri.getScheme()) && !"content".equals(uri.getScheme())) return;
                tags = PlaybackFx.read(service, service.settings(), target);
                if (closed) return;
                descriptor = service.getContentResolver().openAssetFileDescriptor(uri, "r");
            } catch (IOException | RuntimeException ignored) { /* Regular skip logic will handle it. */ }
            final AssetFileDescriptor opened = descriptor;
            final AudioTags metadata = tags;
            main.post(() -> open(opened, metadata));
        });
    }

    private void open(AssetFileDescriptor afd, AudioTags tags) {
        try {
            if (closed || afd == null) return;
            next = new MediaPlayer();
            next.setAudioStreamType(AudioManager.STREAM_MUSIC);
            next.setWakeMode(service, PowerManager.PARTIAL_WAKE_LOCK);
            next.setOnPreparedListener(mp -> prepared(tags));
            next.setOnErrorListener((mp, what, extra) -> { cancel(); return true; });
            next.setOnCompletionListener(mp -> cancel());
            if (afd.getDeclaredLength() < 0) next.setDataSource(afd.getFileDescriptor());
            else next.setDataSource(afd.getFileDescriptor(), afd.getStartOffset(), afd.getDeclaredLength());
            next.prepareAsync();
        } catch (IOException | RuntimeException unsupported) { cancel(); }
        finally {
            if (afd != null) try { afd.close(); } catch (IOException ignored) { }
        }
    }

    private void prepared(AudioTags tags) {
        if (closed) return;
        try {
            fx = new PlaybackFx(next, service.settings(), tags);
            service.route(next);
            overlap = AudioLogic.overlap(seconds, service.duration(), next.getDuration());
            if (overlap < 350) {
                fx.volume(service.duck());
                primary.setNextMediaPlayer(next);
                linked = true;
            } else run();
        } catch (RuntimeException unsupported) { cancel(); }
    }

    @Override public void run() {
        if (closed) return;
        try {
            int left = Math.max(0, service.duration() - service.position());
            if (left > overlap) {
                main.postDelayed(this, Math.max(15, (long)((left - overlap) / service.speed())));
                return;
            }
            if (!fading) {
                fx.volume(0);
                next.start();
                if (Build.VERSION.SDK_INT >= 23 && service.speed() != 1) {
                    PlaybackFx.Rate23.apply(next, service.speed());
                }
                fading = true;
            }
            progress = 1 - (float)left / overlap;
            volumes();
            if (left > 0) main.postDelayed(this, 40);
        } catch (RuntimeException unsupported) { cancel(); }
    }

    void volumes() {
        if (closed || fx == null) return;
        if (linked) fx.volume(service.duck());
        if (fading) {
            service.primaryVolume(AudioLogic.incoming(1 - progress));
            fx.volume(service.duck() * AudioLogic.incoming(progress));
        }
    }

    boolean ready(int at, Track t) {
        return !closed && (linked || fading) && index == at && t == target;
    }
    PlaybackFx effects() { return fx; }
    MediaPlayer promote() {
        closed = true;
        main.removeCallbacks(this);
        fx.volume(service.duck());
        return next;
    }

    void cancel() {
        if (closed) return;
        closed = true;
        main.removeCallbacks(this);
        if (linked) try { primary.setNextMediaPlayer(null); } catch (RuntimeException ignored) { }
        if (fx != null) fx.release();
        if (next != null) next.release();
        if (fading) service.primaryVolume(1);
    }
}
