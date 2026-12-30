// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.SystemClock;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** One ordered pair of reports per actual listen, never for preloads or restored queues. */
final class PlaybackReport implements Runnable, SharedPreferences.OnSharedPreferenceChangeListener {
    private static final ExecutorService SEND = Executors.newSingleThreadExecutor();
    private final PlayerService service;
    private final Handler handler;
    private final SharedPreferences ui;
    private Track song;
    private long generation;
    private boolean started;
    private AudioLogic.Clock clock;

    PlaybackReport(PlayerService service, Handler handler) {
        this.service = service;
        this.handler = handler;
        ui = service.getSharedPreferences("ui", Context.MODE_PRIVATE);
        ui.registerOnSharedPreferenceChangeListener(this);
    }

    @Override public void onSharedPreferenceChanged(SharedPreferences prefs, String key) {
        if (!"reportListening".equals(key)) return;
        clear();
        if (prefs.getBoolean(key, false)) resume();
    }

    void close() {
        ui.unregisterOnSharedPreferenceChangeListener(this);
        finish(false);
    }

    private boolean allowed() {
        return ui.getBoolean("reportListening", false) && generation != 0
                && generation == CloudExtras.generation();
    }

    void resume() {
        handler.removeCallbacks(this);
        Track t = service.current();
        if (t == null || !t.isCloud() || !service.isPlaying() || service.isPreparing()) return;
        if (song == null) {
            generation = CloudExtras.generation();
            if (!allowed()) return;
            clock = new AudioLogic.Clock();
            started = false;
            song = t;
        }
        if (song != t || !allowed()) { clear(); return; }
        clock.start(SystemClock.elapsedRealtime(), service.position(), service.speed());
        handler.postDelayed(this, 500);
    }

    @Override public void run() {
        if (song == null || !allowed() || song != service.current()) { clear(); return; }
        if (!service.isPlaying() || service.isPreparing()) { suspend(); return; }
        update(service.position());
        handler.postDelayed(this, 500);
    }

    void suspend() {
        handler.removeCallbacks(this);
        if (song == null) return;
        if (allowed()) update(service.position());
        clock.pause();
    }

    void finish(boolean complete) {
        if (song != null && allowed()) {
            int end = complete ? service.duration() : 0;
            update(end > 0 ? end : service.position());
            if (started) send(complete, false);
        }
        clear();
    }

    private void update(int position) {
        clock.sample(SystemClock.elapsedRealtime(), position);
        if (!started && clock.played >= 1000) {
            started = true;
            send(false, true);
        }
    }

    private void clear() {
        handler.removeCallbacks(this);
        song = null;
        clock = null;
    }

    private void send(boolean complete, boolean begin) {
        final Track t = song;
        final long session = generation, time = System.currentTimeMillis(), elapsed = clock.played;
        final Context app = service.getApplicationContext();
        SEND.execute(() -> {
            if (session != CloudExtras.generation()
                    || !app.getSharedPreferences("ui", 0).getBoolean("reportListening", false)) return;
            try { CloudExtras.report(app, t, elapsed, complete, begin, session, time); }
            catch (IOException | RuntimeException ignored) { /* Never retry a possibly delivered write. */ }
        });
    }
}
