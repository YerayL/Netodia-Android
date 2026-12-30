// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import android.annotation.TargetApi;
import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.audiofx.AudioEffect;
import android.media.audiofx.Equalizer;
import android.media.audiofx.LoudnessEnhancer;
import android.os.Build;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Each decoder owns its effects, including the overlapping portion of a local transition. */
final class PlaybackFx {
    private final SharedPreferences prefs;
    private final MediaPlayer player;
    private final int session;
    private AudioEffect boost;
    private Equalizer eq;
    private float gain = 1;

    PlaybackFx(MediaPlayer player, SharedPreferences prefs, AudioTags tags) {
        this.player = player;
        this.prefs = prefs;
        session = player.getAudioSessionId();
        applyGain(tags);
        configureEq();
    }

    int sessionId() { return session; }
    Equalizer equalizer() { return eq; }

    static AudioTags read(Context c, SharedPreferences prefs, Track track) {
        if (track.isCloud() || prefs.getInt("gain", 0) == 0) return null;
        try { return AudioTags.inspect(c, track); }
        catch (IOException | RuntimeException ignored) { return null; }
    }

    void applyGain(AudioTags data) {
        release(boost);
        boost = null;
        gain = 1;
        int mode = prefs.getInt("gain", 0);
        if (mode == 0 || data == null) return;
        boolean album = mode == 2;
        if (Float.isNaN(album ? data.albumGain : data.trackGain)) album = !album;
        float ratio = AudioLogic.gain(album ? data.albumGain : data.trackGain,
                album ? data.albumPeak : data.trackPeak, prefs.getInt("trim", 0));
        gain = Math.min(1, ratio);
        // MediaPlayer.volume cannot safely amplify. Older devices still support attenuation.
        if (ratio > 1 && session > 0 && Build.VERSION.SDK_INT >= 19) {
            try { boost = Boost19.create(session, ratio); }
            catch (RuntimeException | LinkageError unavailable) { boost = null; }
        }
    }

    void volume(float scale) {
        float value = Math.min(1, Math.max(0, scale * gain));
        try { player.setVolume(value, value); } catch (IllegalStateException ignored) { }
    }

    void configureEq() {
        if (session <= 0 || !prefs.getBoolean("eq", false)) { release(eq); eq = null; return; }
        try {
            if (eq == null) eq = new Equalizer(0, session);
            short[] range = eq.getBandLevelRange();
            for (short band = 0; band < eq.getNumberOfBands(); band++) {
                int value = prefs.getInt(bandKey(eq,band),0);
                eq.setBandLevel(band, (short)Math.max(range[0], Math.min(range[1], value)));
            }
            if (eq.setEnabled(true) != AudioEffect.SUCCESS) throw new IllegalStateException();
        } catch (RuntimeException | LinkageError unsupported) {
            release(eq);
            eq = null;
        }
    }

    private static String bandKey(Equalizer eq, short band) {
        return "eqFrequency" + eq.getCenterFreq(band);
    }

    void band(short index, short level) {
        eq.setBandLevel(index, level);
        prefs.edit().putInt(bandKey(eq, index), level).apply();
    }

    void preset(int choice) {
        if (choice > 0) eq.usePreset((short)(choice - 1));
        SharedPreferences.Editor edit = prefs.edit();
        for (short i=0; i<eq.getNumberOfBands(); i++) {
            if (choice == 0) eq.setBandLevel(i, (short)0);
            edit.putInt(bandKey(eq,i), eq.getBandLevel(i));
        }
        edit.apply();
    }

    void release() {
        release(eq);
        release(boost);
        eq = null;
        boost = null;
    }

    private static void release(AudioEffect effect) {
        if (effect != null) try { effect.release(); } catch (RuntimeException ignored) { }
    }

    @TargetApi(19)
    private static final class Boost19 {
        static AudioEffect create(int session, float ratio) {
            LoudnessEnhancer fx = new LoudnessEnhancer(session);
            try {
                fx.setTargetGain((int)Math.round(2000 * Math.log10(ratio)));
                if (fx.setEnabled(true) != AudioEffect.SUCCESS) throw new IllegalStateException();
                return fx;
            } catch (RuntimeException | LinkageError ex) {
                release(fx);
                throw ex;
            }
        }
    }

    @TargetApi(23)
    static final class Rate23 {
        // On Android, setting a positive rate can start a paused decoder.
        // Call only on a decoder that should already be playing.
        static boolean apply(MediaPlayer player, float rate) {
            try {
                player.setPlaybackParams(player.getPlaybackParams().setPitch(1).setSpeed(rate));
                return true;
            } catch (RuntimeException unsupported) { return false; }
        }
    }

    @TargetApi(28)
    static final class Output28 {
        static final class Device {
            final int id;
            final String label;
            Device(int id, String label) { this.id = id; this.label = label; }
        }
        static List<Device> devices(Context context) {
            List<Device> output = new ArrayList<>();
            output.add(new Device(0, Lang.t("跟随系统")));
            for (AudioDeviceInfo info : devicesOf(context)) {
                if (info.isSink() && info.getType() != AudioDeviceInfo.TYPE_BUILTIN_EARPIECE) {
                    output.add(new Device(info.getId(), info.getProductName() + " · " + info.getId()));
                }
            }
            return output;
        }
        private static AudioDeviceInfo[] devicesOf(Context context) {
            AudioManager audio = (AudioManager)context.getSystemService(Context.AUDIO_SERVICE);
            return audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
        }
        static boolean route(Context context, MediaPlayer mp, int id) {
            try {
                if (id == 0) return mp.setPreferredDevice(null);
                for (AudioDeviceInfo info : devicesOf(context)) {
                    if (info.getId() == id && info.isSink()) return mp.setPreferredDevice(info);
                }
            } catch (RuntimeException unavailable) { return false; }
            return false;
        }
    }
}
