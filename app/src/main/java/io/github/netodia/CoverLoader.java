// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.LruCache;
import android.view.View;
import android.widget.ImageView;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Main-thread API. The caller supplies the placeholder and reserves ImageView.getTag() for us. */
final class CoverLoader {
    private static final int MAX_BYTES = 512 * 1024;
    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    // A slow connection must not delay local art or hold every decoder busy.
    private final ThreadPoolExecutor local = pool(1), cloud = pool(2);
    private final HashMap<String, Job> pending = new HashMap<>();
    private final LruCache<String, Long> missing = new LruCache<>(96);
    private final LruCache<String, Bitmap> cache;
    private boolean closed;

    CoverLoader(Context context) {
        this.context = context.getApplicationContext();
        int budget = (int) Math.min(4 * 1024 * 1024, Runtime.getRuntime().maxMemory() / 10);
        cache = new LruCache<String, Bitmap>(budget) {
            @Override protected int sizeOf(String key, Bitmap data) { return data.getByteCount(); }
        };
    }

    private static ThreadPoolExecutor pool(int workers) {
        ThreadPoolExecutor pool = new ThreadPoolExecutor(workers, workers, 15, TimeUnit.SECONDS,
                new ArrayBlockingQueue<Runnable>(24));
        pool.allowCoreThreadTimeOut(true);
        return pool;
    }

    void load(ImageView target, Track track, int sizePx) {
        if (track != null && track.isCloud()) {
            bind(target, null, track.cover, Math.min(180, Math.max(32, sizePx)));
            return;
        }
        bind(target, track, track == null ? null : track.uri, Math.min(768, Math.max(32, sizePx)));
    }

    void load(ImageView target, CloudCatalog.Item item, int sizePx) {
        bind(target, null, item == null ? null : item.cover, Math.min(180, Math.max(32, sizePx)));
    }

    private void bind(ImageView target, Track track, String source, int size) {
        String key = (track == null ? "web:" : "file:") + size + ":" + source;
        Object old = target.getTag();
        if (old instanceof Job) {
            if (pending.get(key) == old) return;
            ((Job) old).detach(target);
        }
        if (closed || source == null || source.isEmpty()) return;
        Bitmap hit = cache.get(key);
        if (hit != null) {
            target.setImageBitmap(hit);
            return;
        }
        Long retry = missing.get(key);
        if (retry != null && retry > SystemClock.elapsedRealtime()) return;
        Job job = pending.get(key);
        if (job == null) {
            job = new Job(key, track, source, size);
            ThreadPoolExecutor pool = track == null ? cloud : local;
            if (pool.getQueue().remainingCapacity() == 0) {
                Job oldest = (Job) pool.getQueue().poll();
                if (oldest != null) oldest.cancel();
            }
            pending.put(key, job);
            pool.execute(job);
        }
        job.targets.add(new WeakReference<>(target));
        target.setTag(job);
        target.addOnAttachStateChangeListener(job);
    }

    void trim() {
        cache.evictAll();
        missing.evictAll();
    }

    void close() {
        closed = true;
        for (Job job : new ArrayList<>(pending.values())) job.cancel();
        local.shutdownNow();
        cloud.shutdownNow();
        main.removeCallbacksAndMessages(null);
        trim();
    }

    private final class Job implements Runnable, View.OnAttachStateChangeListener {
        final String key, source;
        final Track track;
        final int size;
        final ArrayList<WeakReference<ImageView>> targets = new ArrayList<>();
        volatile boolean cancelled;

        Job(String key, Track track, String source, int size) {
            this.key = key;
            this.track = track;
            this.source = source;
            this.size = size;
        }

        @Override public void onViewAttachedToWindow(View view) {}
        @Override public void onViewDetachedFromWindow(View view) { detach(view); }

        void detach(View view) {
            view.removeOnAttachStateChangeListener(this);
            if (view.getTag() == this) view.setTag(null);
            for (int i = targets.size() - 1; i >= 0; i--) {
                ImageView target = targets.get(i).get();
                if (target == null || target == view) targets.remove(i);
            }
            if (targets.isEmpty()) cancel();
        }

        void cancel() {
            cancelled = true;
            (track == null ? cloud : local).remove(this);
            finish(null);
        }

        @Override public void run() {
            if (cancelled) return;
            Bitmap result;
            try {
                result = track == null ? download() : LocalLibrary.cover(context, track, size);
            } catch (IOException | RuntimeException | OutOfMemoryError ignored) {
                result = null;
            }
            final Bitmap image = result;
            if (!cancelled) main.post(new Runnable() {
                @Override public void run() { finish(image); }
            });
        }

        private void finish(Bitmap image) {
            if (pending.get(key) != this) return;
            pending.remove(key);
            if (!cancelled) {
                if (image != null) cache.put(key, image);
                else missing.put(key, SystemClock.elapsedRealtime() + 30000L);
            }
            for (WeakReference<ImageView> ref : targets) {
                ImageView view = ref.get();
                if (view == null) continue;
                view.removeOnAttachStateChangeListener(this);
                if (view.getTag() != this) continue;
                view.setTag(null);
                if (!cancelled && image != null) view.setImageBitmap(image);
            }
            targets.clear();
        }

        private Bitmap download() throws IOException {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(16384);
            HttpURLConnection connection = CloudCatalog.openCover(source);
            try {
                if (cancelled || connection.getContentLength() > MAX_BYTES) return null;
                InputStream input = connection.getInputStream();
                try {
                    byte[] buffer = new byte[8192];
                    int n;
                    while (!cancelled && (n = input.read(buffer)) != -1) {
                        if (bytes.size() + n > MAX_BYTES) return null;
                        bytes.write(buffer, 0, n);
                    }
                } finally {
                    input.close();
                }
            } finally {
                connection.disconnect();
            }
            if (cancelled || bytes.size() == 0) return null;
            byte[] data = bytes.toByteArray();
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, opts);
            int longest = Math.max(opts.outWidth, opts.outHeight);
            if (cancelled || opts.outWidth < 1 || opts.outHeight < 1 || longest > 1024) return null;
            if (!"image/jpeg".equals(opts.outMimeType) && !"image/png".equals(opts.outMimeType)
                    && !"image/webp".equals(opts.outMimeType)) return null;
            opts.inJustDecodeBounds = false;
            opts.inPreferredConfig = Bitmap.Config.RGB_565;
            opts.inSampleSize = 1;
            while (longest / opts.inSampleSize >= size * 2) opts.inSampleSize *= 2;
            return BitmapFactory.decodeByteArray(data, 0, data.length, opts);
        }
    }
}
