// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import java.io.IOException;
import java.util.concurrent.Future;
import static io.github.netodia.Art.*;
import static io.github.netodia.Ui.*;

/** Each login prompt owns an isolated, short-lived session until the user confirms it. */
final class QrLogin {
    private final MainActivity a;
    private final AlertDialog dialog;
    private final TextView status;
    private final ImageView qr;
    private final CheckBox remember;
    private final int edgePx;
    private Future<?> polling;
    private volatile CloudSession pending;
    private volatile boolean closed;

    QrLogin(MainActivity activity,Runnable success) {
        a=activity;
        LinearLayout panel=a.box(true);a.pad(panel,14,10);
        a.put(panel,a.text(Lang.t("登录网易云音乐"),18,INK,true),AUTO,32);
        a.gap(panel,6);
        // Ui.put converts every positive argument from dp to px. The bitmap
        // already has physical pixels, so let the dialog measure a square
        // constrained by its content width, including OEM insets and padding.
        edgePx=preferredEdgePx(a.width(),a.height(),a.getResources().getDisplayMetrics().density);
        qr=a.put(panel,new ImageView(a){
            @Override protected void onMeasure(int wSpec,int hSpec){
                int size=Math.min(resolveSize(edgePx,wSpec),resolveSize(edgePx,hSpec));
                setMeasuredDimension(size,size);
            }
        },AUTO,AUTO);
        qr.setScaleType(ImageView.ScaleType.FIT_CENTER);
        qr.setBackgroundColor(0xffffffff);
        qr.setContentDescription(Lang.t("网易云音乐登录二维码"));
        status=a.put(panel,a.words(Lang.t("正在获取登录二维码…"),14,SUB),FILL,AUTO);a.pad(status,0,8);
        remember=new CheckBox(a);
        if(Build.VERSION.SDK_INT>=23){
            remember.setText(Lang.t("在此设备加密保存登录状态"));remember.setTextSize(13);remember.setTextColor(INK);
            a.put(panel,remember,AUTO,42);
        }else a.put(panel,a.words(Lang.t("本次登录仅在应用进程内有效"),12,HINT),FILL,AUTO);
        panel.setBackgroundColor(PANEL);
        ScrollView scroll=new ScrollView(a);scroll.addView(panel);
        dialog=new AlertDialog.Builder(a).setView(scroll).setNegativeButton(Lang.t("取消"),null)
                .setNeutralButton(Lang.t("其他登录"),(d,i)->a.passwordLogin(success))
                .setPositiveButton(Lang.t("刷新"),null).create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.setOnDismissListener(d->{closed=true;cancel();});
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->begin(success));
        begin(success);
    }
    void close(){closed=true;cancel();dialog.dismiss();}
    private void cancel(){
        CloudSession s=pending;pending=null;
        if(polling!=null)polling.cancel(true);
        if(s!=null)s.logout();
    }
    private void update(CloudSession s,String text,Bitmap image){
        a.runOnUiThread(()->{
            if(closed||s!=pending)return;
            status.setText(text);
            qr.setVisibility(image==null?View.GONE:View.VISIBLE);qr.setImageBitmap(image);
        });
    }
    private void begin(Runnable success){
        cancel();
        CloudSession s;
        try{s=new CloudSession();}catch(RuntimeException ex){status.setText(Lang.t("此设备无法建立安全会话"));return;}
        pending=s;
        update(s,Lang.t("正在获取登录二维码…"),null);
        polling=a.io.submit(()->{
            try{
                String key=s.qrKey();
                if(closed||pending!=s)return;
                Bitmap image=render(CloudSession.qrUrl(key),edgePx);
                update(s,Lang.t("使用另一台设备的网易云音乐扫一扫"),image);
                long expiry=SystemClock.elapsedRealtime()+155000;
                int attempts=0;
                while(!closed && pending==s && SystemClock.elapsedRealtime()<expiry){
                    Thread.sleep(1900);
                    if(closed||pending!=s)return;
                    int state;
                    try{state=s.qrCheck(key);attempts=0;}
                    catch(IOException network){if(++attempts<3)continue;throw network;}
                    if(state==800)break;
                    if(state==802)update(s,Lang.t("已扫码，请在网易云音乐中确认登录"),image);
                    if(state==803){
                        update(s,Lang.t("已授权，正在读取账号…"),null);
                        CloudSession.Profile p=s.profile();
                        a.runOnUiThread(()->{
                            if(closed||s!=pending||a.isFinishing())return;
                            pending=null;
                            CloudMusic.activate(a,s,p,remember.isChecked());
                            dialog.dismiss();success.run();
                        });return;
                    }
                }
                update(s,Lang.t("二维码已过期，请刷新"),null);
            }catch(InterruptedException cancelled){Thread.currentThread().interrupt();}
            catch(javax.net.ssl.SSLException tls){update(s,Lang.t("安全连接失败，请检查系统日期和证书"),null);}
            catch(CloudSession.AuthException rejected){update(s,Lang.t("登录未获确认，请刷新后重试"),null);}
            catch(Exception unavailable){update(s,Lang.t("登录服务暂不可用，请检查网络后刷新"),null);}
        });
    }
    static int preferredEdgePx(int widthDp,int heightDp,float density){
        int sideDp=Math.max(128,Math.min(240,Math.min(widthDp-98,heightDp-226)));
        return Math.round(sideDp*density);
    }
    static Bitmap render(String content,int edge) throws Exception{
        BitMatrix bits=new QRCodeWriter().encode(content, BarcodeFormat.QR_CODE,edge,edge);
        int w=bits.getWidth(),h=bits.getHeight();
        Bitmap out=Bitmap.createBitmap(w,h,Bitmap.Config.RGB_565);
        out.setDensity(Bitmap.DENSITY_NONE);
        int[] row=new int[w];
        for(int y=0;y<h;y++){
            for(int x=0;x<w;x++)row[x]=bits.get(x,y)?0xff000000:0xffffffff;
            out.setPixels(row,0,w,0,y,w,1);
        }
        return out;
    }
}
