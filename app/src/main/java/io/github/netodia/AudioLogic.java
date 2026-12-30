// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

/** Device-independent calculations. Times and decoder positions are milliseconds. */
final class AudioLogic {
    private AudioLogic() {}

    static float gain(float db, float peak, int trim) {
        if (Float.isNaN(db) || Float.isInfinite(db)) return 1f;
        double bounded = Math.max(-36, Math.min(12, db + trim));
        double scale = Math.pow(10, bounded / 20);
        if (peak > 0 && !Float.isInfinite(peak)) scale = Math.min(scale, 1d / peak);
        return (float) scale;
    }

    static float incoming(float fraction) {
        return (float) Math.sin(Math.min(1, Math.max(0, fraction)) * Math.PI / 2);
    }

    static int overlap(int seconds, int currentLength, int nextLength) {
        return Math.max(0, Math.min(1000 * seconds, Math.min(currentLength, nextLength) / 2));
    }

    /** Count wall time supported by actual decoder progress, excluding seeks and stalls. */
    static final class Clock {
        private long when = -1;
        private int position;
        private float rate;
        long played;
        void start(long now, int at, float speed) {
            when = now;
            position = at;
            rate = Math.max(0.5f, speed);
        }
        void sample(long now, int at) {
            if (when < 0) return;
            long wall = now - when;
            long advance = Math.round((at - position) / rate);
            if (advance > 0 && wall > 0 && advance <= wall + 500) played += Math.min(wall, advance);
            start(now, at, rate);
        }
        void pause() { when = -1; }
    }
}
