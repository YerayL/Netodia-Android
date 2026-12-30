// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import android.Manifest;
import android.annotation.TargetApi;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.media.audiofx.Equalizer;
import android.media.audiofx.Visualizer;
import android.os.Build;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.List;
import java.util.Locale;

import static io.github.netodia.Art.*;
import static io.github.netodia.Ui.*;

/** One entry point for audio preferences and device-dependent controls. */
final class AudioSettings {
    static final int VISUALIZER_PERMISSION = 823;
    private static final String[] NORMALIZATION = {"关闭", "按单曲", "按专辑"};
    private static final int[] TRANSITIONS = {-1,0,1,2,3,5,8,10};
    private static final float[] SPEEDS = {0.5f,0.75f,0.9f,1,1.1f,1.25f,1.5f,1.75f,2};

    static void show(MainActivity a) {
        if (a.player == null) { a.toast(Lang.t("播放服务正在启动")); return; }
        PlayerService p = a.player;
        SharedPreferences prefs = p.settings();
        long left = p.sleepRemaining();
        String timer = left < 0 ? Lang.t("本曲结束") : left == 0 ? Lang.t("关闭") : ((left + 59999) / 60000) + Lang.t(" 分钟");
        String gain = Lang.t(NORMALIZATION[prefs.getInt("gain",0)]);
        String[] items = {
                Lang.t("播放速度  ·  ") + p.speed() + "×",
                Lang.t("睡眠定时  ·  ") + timer,
                Lang.t("均衡器  ·  ") + onOff(prefs.getBoolean("eq",false)),
                Lang.t("播放增益  ·  ") + gain,
                Lang.t("本地曲目衔接  ·  ") + transition(prefs.getInt("transition",0)),
                Lang.t("播放频谱  ·  ") + onOff(prefs.getBoolean("spectrum",false)),
                Lang.t("首选输出  ·  ") + (p.outputId() == 0 ? Lang.t("跟随系统") : "#" + p.outputId())
        };
        a.choose(Lang.t("音频与播放"),items,i -> {
            if (a.player != p) return;
            switch(i) {
                case 0:
                    if (Build.VERSION.SDK_INT < 23) { a.toast(Lang.t("倍速播放需要 Android 6.0 或以上版本")); break; }
                    String[] speeds = new String[SPEEDS.length];
                    for (int n=0; n<speeds.length; n++) speeds[n] = SPEEDS[n] + "×";
                    a.choose(Lang.t("播放速度"),speeds,n -> { if (a.player == p) p.speed(SPEEDS[n]); });
                    break;
                case 1: timer(a,p); break;
                case 2: eq(a,p); break;
                case 3: gain(a,p); break;
                case 4:
                    String[] names = new String[TRANSITIONS.length];
                    for (int n=0; n<names.length; n++) names[n] = transition(TRANSITIONS[n]);
                    a.choose(Lang.t("本地曲目衔接"),names,n -> {
                        prefs.edit().putInt("transition",TRANSITIONS[n]).apply();
                        if (a.player == p) p.scheduleNext();
                    });
                    break;
                case 5: toggleSpectrum(a,prefs); break;
                case 6:
                    if (Build.VERSION.SDK_INT >= 28) outputs(a,p);
                    else a.toast(Lang.t("指定输出设备需要 Android 9 或以上版本"));
                    break;
            }
        });
    }

    private static String onOff(boolean enabled) { return enabled ? Lang.t("开启") : Lang.t("关闭"); }

    private static String transition(int seconds) {
        return seconds < 0 ? Lang.t("普通播放") : seconds == 0 ? Lang.t("无缝播放") : Lang.t("交叉淡化 ") + seconds + Lang.t(" 秒");
    }

    private static void timer(MainActivity a, PlayerService p) {
        int[] minutes = {0,-1,10,15,30,45,60,90};
        String[] choices = {Lang.t("关闭"),Lang.t("本曲结束时停止"),Lang.t("10 分钟"),Lang.t("15 分钟"),Lang.t("30 分钟"),
                Lang.t("45 分钟"),Lang.t("60 分钟"),Lang.t("90 分钟"),Lang.t("自定义时间")};
        a.choose(Lang.t("睡眠定时"),choices,n -> {
            if (a.player != p) return;
            if (n < minutes.length) p.sleepAfter(minutes[n] * 60000L);
            else a.prompt(Lang.t("自定义时间"),Lang.t("输入 1 至 720 分钟"),"",Lang.t("开始"),s -> {
                int count;
                try { count = Integer.parseInt(s); } catch (NumberFormatException bad) { count = 0; }
                if (count < 1 || count > 720) a.toast(Lang.t("请输入 1 至 720 之间的整数"));
                else if (a.player == p) p.sleepAfter(count * 60000L);
            });
        });
    }

    private static void gain(MainActivity a, PlayerService p) {
        SharedPreferences prefs = p.settings();
        String[] labels = {Lang.t("关闭"),Lang.t("单曲增益"),Lang.t("专辑增益"),Lang.t("前级调整  ·  ") + prefs.getInt("trim",0) + " dB"};
        a.choose(Lang.t("读取本地 ReplayGain 标签"),labels, n -> {
            if (a.player != p) return;
            if (n == 3) {
                String[] trim = {"−12 dB","−9 dB","−6 dB","−3 dB","0 dB","+3 dB","+6 dB"};
                a.choose(Lang.t("前级调整"),trim,choice -> {
                    prefs.edit().putInt("trim",choice*3-12).apply();
                    if (a.player == p) p.updateGain();
                });
            } else {
                prefs.edit().putInt("gain",n).apply();
                p.updateGain();
                if (n > 0) a.toast(Lang.t("没有增益标签的曲目保持原音量"));
            }
        });
    }

    @TargetApi(28)
    private static void outputs(MainActivity a, PlayerService p) {
        try {
            List<PlaybackFx.Output28.Device> devices = PlaybackFx.Output28.devices(a);
            String[] names = new String[devices.size()];
            for (int n=0; n<names.length; n++) names[n] = devices.get(n).label;
            a.choose(Lang.t("本次播放的首选输出"),names,n -> {
                if (a.player == p) p.output(devices.get(n).id);
            });
        } catch (RuntimeException unsupported) { a.toast(Lang.t("无法获取音频输出设备")); }
    }

    private static void eq(MainActivity a,PlayerService p) {
        PlaybackFx active = p.effects();
        if (active == null) {
            a.toast(Lang.t("请在歌曲播放期间调整均衡器"));
            return;
        }
        SharedPreferences settings = p.settings();
        settings.edit().putBoolean("eq",true).apply();
        active.configureEq();
        Equalizer eq = active.equalizer();
        if (eq == null) {
            settings.edit().putBoolean("eq",false).apply();
            a.toast(Lang.t("设备或当前输出不支持均衡器"));
            return;
        }
        try {
            ScrollView scroll = new ScrollView(a);
            LinearLayout bands = a.box(true);
            scroll.addView(bands);
            a.pad(bands,18,12);
            short[] range = eq.getBandLevelRange();
            final short lo = range[0], hi = range[1];
            for (short i=0; i<eq.getNumberOfBands(); i++) {
                final short band = i;
                int freq = eq.getCenterFreq(band) / 1000;
                String hz = freq < 1000 ? freq + " Hz" :
                        String.format(Locale.US,"%.1f kHz",freq / 1000f);
                short initial = eq.getBandLevel(i);
                TextView label = a.put(bands,a.text(bandLabel(hz,initial),14,INK,false),FILL,AUTO);
                SeekBar bar = a.put(bands,new SeekBar(a),FILL,38);
                bar.setContentDescription(hz);
                bar.setMax(hi-lo);
                bar.setProgress(initial-lo);
                bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                    @Override public void onStartTrackingTouch(SeekBar v) {}
                    @Override public void onStopTrackingTouch(SeekBar v) {}
                    @Override public void onProgressChanged(SeekBar v,int progress,boolean user) {
                        if (!user || p.effects() == null) return;
                        short level = (short)(lo + progress);
                        try {
                            p.effects().band(band,level);
                            label.setText(bandLabel(hz,level));
                        } catch (RuntimeException lost) { v.setEnabled(false); }
                    }
                });
            }
            String[] choices = new String[1 + eq.getNumberOfPresets()];
            choices[0] = Lang.t("全部归零");
            for (short i=0; i<choices.length-1; i++) choices[i+1] = eq.getPresetName(i);
            AlertDialog dialog = new AlertDialog.Builder(a).setTitle(Lang.t("均衡器")).setView(scroll)
                    .setPositiveButton(Lang.t("完成"),null)
                    .setNegativeButton(Lang.t("关闭效果"),(d,i) -> {
                        settings.edit().putBoolean("eq",false).apply();
                        if (p.effects() != null) p.effects().configureEq();
                    })
                    .setNeutralButton(Lang.t("预设"),(d,i) -> a.choose(Lang.t("均衡器预设"),choices,n -> {
                        if (a.player != p || p.effects() == null) return;
                        try { p.effects().preset(n); eq(a,p); }
                        catch (RuntimeException e) { a.toast(Lang.t("该预设暂不可用")); }
                    })).create();
            bands.setBackgroundColor(PANEL);
            dialog.setOnDismissListener(d -> { if (a.player == p) p.scheduleNext(); });
            dialog.show();
        } catch (RuntimeException unsupported) { a.toast(Lang.t("无法读取均衡器参数")); }
    }

    private static String bandLabel(String hz, short level) {
        return hz + "    " + String.format(Locale.US,"%+.1f dB", level / 100f);
    }

    private static void toggleSpectrum(MainActivity a,SharedPreferences prefs) {
        if (prefs.getBoolean("spectrum",false)) {
            prefs.edit().putBoolean("spectrum",false).apply();
            return;
        }
        a.confirm(Lang.t("启用频谱"),Lang.t("仅分析当前播放器的音频输出，不录制麦克风，也不保存音频。系统可能要求录音权限。"),
                Lang.t("启用"),() -> {
                    if (Build.VERSION.SDK_INT >= 23 && a.checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED) {
                        a.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, VISUALIZER_PERMISSION);
                    } else permissionResult(a,allowed(a));
                });
    }

    static void permissionResult(MainActivity a,boolean granted) {
        granted=granted && allowed(a);
        a.getSharedPreferences("netodia.player",0).edit().putBoolean("spectrum",granted).apply();
        if (!granted) a.toast(Lang.t("未取得频谱分析权限，播放仍可继续"));
    }

    private static boolean allowed(MainActivity a) {
        if (a.checkCallingOrSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED) return false;
        // Some vendor builds mark audio as granted at install while denying the operation.
        return Build.VERSION.SDK_INT<23 || AudioAccess23.permitted(a);
    }

    private static final class AudioAccess23 {
        @TargetApi(23)
        static boolean permitted(MainActivity a) {
            try {
                android.app.AppOpsManager ops=(android.app.AppOpsManager)a.getSystemService(android.content.Context.APP_OPS_SERVICE);
                if(ops==null)return false;
                int mode=ops.checkOpNoThrow(android.app.AppOpsManager.OPSTR_RECORD_AUDIO,
                        android.os.Process.myUid(),a.getPackageName());
                return mode==android.app.AppOpsManager.MODE_ALLOWED||mode==android.app.AppOpsManager.MODE_DEFAULT;
            } catch(RuntimeException denied){return false;}
        }
    }

    static View spectrum(MainActivity a) { return new Spectrum(a); }

    private static final class Spectrum extends View implements Runnable, SharedPreferences.OnSharedPreferenceChangeListener {
        private final MainActivity a;
        private final SharedPreferences prefs;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float[] bars = new float[32];
        private boolean attached;
        private int session;
        private Visualizer analyzer;
        private byte[] fft;
        Spectrum(MainActivity activity) {
            super(activity);
            a = activity;
            prefs = a.getSharedPreferences("netodia.player",0);
            setVisibility(GONE);
            paint.setColor(ACCENT);
            paint.setStrokeCap(Paint.Cap.ROUND);
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            attached = true;
            prefs.registerOnSharedPreferenceChangeListener(this);
            post(this);
        }
        @Override protected void onDetachedFromWindow() {
            attached = false;
            prefs.unregisterOnSharedPreferenceChangeListener(this);
            release();
            super.onDetachedFromWindow();
        }
        @Override protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(visibility);
            if (!attached) return;
            if (visibility != VISIBLE) release(); else post(this);
        }
        @Override public void onSharedPreferenceChanged(SharedPreferences p,String key) {
            if ("spectrum".equals(key)) run();
        }
        private void release() {
            removeCallbacks(this);
            if (analyzer != null) try { analyzer.release(); } catch (RuntimeException ignored) { }
            analyzer = null;
            session = 0;
        }

        @Override public void run() {
            removeCallbacks(this);
            if (!attached || getWindowVisibility() != VISIBLE || !prefs.getBoolean("spectrum",false)) {
                release();
                setVisibility(GONE);
                return;
            }
            PlayerService p = a.player;
            int id = p == null || !p.isPlaying() || p.effects() == null ? 0 : p.effects().sessionId();
            if (id != session) release();
            if (id <= 0) { setVisibility(GONE); postDelayed(this,400); return; }
            try {
                if (analyzer == null) {
                    if (!allowed(a)) throw new SecurityException();
                    // Never attach to session zero (the global audio mix).
                    analyzer = new Visualizer(id);
                    int[] sizes = Visualizer.getCaptureSizeRange();
                    int size = Math.max(sizes[0], Math.min(512, sizes[1]));
                    if (analyzer.setCaptureSize(size) != Visualizer.SUCCESS
                            || analyzer.setEnabled(true) != Visualizer.SUCCESS) throw new IllegalStateException();
                    session = id;
                    fft = new byte[size];
                    setVisibility(VISIBLE);
                }
                if (analyzer.getFft(fft) == Visualizer.SUCCESS) {
                    int bins = fft.length / 2;
                    for (int i=0; i<bars.length; i++) {
                        int start = Math.max(1, bins * i * i / (bars.length * bars.length));
                        int end = Math.max(start+1, bins * (i+1) * (i+1) / (bars.length * bars.length));
                        int power = 0;
                        for (int k=start; k<end && k<bins; k++) {
                            int re = fft[k*2], im = fft[k*2+1];
                            power = Math.max(power,re*re+im*im);
                        }
                        bars[i] = Math.max(bars[i]*0.82f, Math.min(1,(float)Math.log1p(power) / 9));
                    }
                    invalidate();
                }
                postDelayed(this,65);
            } catch (RuntimeException | LinkageError e) {
                release();
                setVisibility(GONE);
                prefs.edit().putBoolean("spectrum",false).apply();
                a.toast(Lang.t("频谱不可用，请检查录音权限和设备支持"));
            }
        }

        @Override protected void onDraw(Canvas canvas) {
            float step = (float)getWidth()/bars.length, base = getHeight()-a.dp(5);
            paint.setStrokeWidth(Math.min(step*0.5f,a.dp(4)));
            for (int i=0; i<bars.length; i++) {
                float x = (i + 0.5f) * step;
                canvas.drawLine(x,base,x,base - (base-a.dp(4)) * bars[i] - 1,paint);
            }
        }
    }
}
