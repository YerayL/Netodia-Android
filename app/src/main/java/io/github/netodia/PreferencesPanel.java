// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.os.Build;
import java.net.URL;
import java.io.*;
import javax.net.ssl.HttpsURLConnection;
import org.json.*;

final class PreferencesPanel {
    static final String REPO="https://github.com/YerayL/Netodia-Android";
    private final MainActivity a;
    private final SharedPreferences ui;
    PreferencesPanel(MainActivity a,SharedPreferences p){this.a=a;ui=p;}
    void show(){
        a.choose(Lang.t("设置"),new String[]{Lang.t("音频与播放"),Lang.t("云端播放音质"),Lang.t("歌词显示"),Lang.t("主题"),Lang.t("强调色"),Lang.t("界面缩放"),Lang.t("语言 / Language"),
                Lang.t("封面取色  ·  ")+flag("adaptive",true),Lang.t("听歌记录上报  ·  ")+flag("reportListening",false),
                Lang.t("检查更新"),Lang.t("导出诊断信息"),Lang.t("关于 Netodia")},i->{
            switch(i){
                case 0:AudioSettings.show(a);break;
                case 1:a.quality();break;
                case 2:lyrics();break;
                case 3:select(Lang.t("主题"),"theme",new String[]{Lang.t("深色"),Lang.t("浅色"),Lang.t("纯黑"),Lang.t("跟随系统")},null);break;
                case 4:select(Lang.t("强调色"),"accent",new String[]{Lang.t("紫罗兰"),Lang.t("薄荷绿"),Lang.t("玫瑰红"),Lang.t("海蓝"),Lang.t("琥珀")},null);break;
                case 5:select(Lang.t("界面缩放"),"scale",new String[]{"85%","90%","100%","110%","120%"},new int[]{85,90,100,110,120});break;
                case 6:select(Lang.t("语言 / Language"),"language",new String[]{Lang.t("简体中文"),"English",Lang.t("跟随系统")},null);break;
                case 7:toggle("adaptive",true);a.recreate();break;
                case 8:
                    if(ui.getBoolean("reportListening",false)){toggle("reportListening",false);show();}
                    else a.confirm(Lang.t("听歌记录上报"),Lang.t("登录后向网易云音乐提交所播放的云端歌曲编号及收听时长。可随时在设置中关闭。"),Lang.t("开启"),()->{toggle("reportListening",false);show();});
                    break;
                case 9:check();break;
                case 10:a.confirm(Lang.t("导出诊断信息"),Lang.t("只包含应用版本、系统版本、播放状态与曲目数量。不含账号、地址、文件名和歌词。"),Lang.t("导出"),a.lists::diagnostics);break;
                case 11:a.about();break;
            }
        });
    }
    private void lyrics(){
        a.choose(Lang.t("歌词显示"),new String[]{Lang.t("译文  ·  ")+flag("translation",true),Lang.t("罗马音  ·  ")+flag("romanization",false)},i->{
            toggle(i==0?"translation":"romanization",i==0);a.cloudLyricsChanged(null);lyrics();
        });
    }
    private void toggle(String key,boolean initial){ui.edit().putBoolean(key,!ui.getBoolean(key,initial)).apply();}
    private String flag(String key,boolean initial){return ui.getBoolean(key,initial)?Lang.t("开启"):Lang.t("关闭");}
    private void select(String title,String key,String[] labels,int[] values){
        int current=ui.getInt(key,values==null?0:100),which=current;
        if(values!=null)for(int i=0;i<values.length;i++)if(values[i]==current)which=i;
        new AlertDialog.Builder(a).setTitle(title).setSingleChoiceItems(labels,which,(d,i)->{
            d.dismiss();ui.edit().putInt(key,values==null?i:values[i]).apply();a.recreate();
        }).setNegativeButton(Lang.t("取消"),null).show();
    }
    private static String version(MainActivity a){
        try{return a.getPackageManager().getPackageInfo(a.getPackageName(),0).versionName;}
        catch(Exception e){return "0.3.0";}
    }
    static String report(MainActivity a){
        return "Netodia "+version(a)+"\nAndroid SDK "+Build.VERSION.SDK_INT+"\nLocal: "+a.local.size()+
                "\nLists: "+a.store.lists().size()+"\nQueue: "+(a.player==null?0:a.player.queue().size())+
                "\nPlaying: "+(a.player!=null&&a.player.isPlaying())+"\n";
    }
    static boolean newer(String latest,String installed){
        String[] remote=latest.split("\\."),local=installed.split("\\.");
        for(int i=0;i<3;i++){
            int x=Integer.parseInt(remote[i]),y=Integer.parseInt(local[i]);
            if(x!=y)return x>y;
        }
        return false;
    }
    private void check(){
        a.toast(Lang.t("正在检查 GitHub Releases…"));
        a.io.execute(()->{
            HttpsURLConnection c=null;
            try{
                c=(HttpsURLConnection)new URL("https://api.github.com/repos/YerayL/Netodia-Android/releases/latest").openConnection();
                c.setConnectTimeout(10000);c.setReadTimeout(10000);c.setInstanceFollowRedirects(false);
                c.setRequestProperty("User-Agent","Netodia-Android");
                if(c.getResponseCode()!=200)throw new IOException();
                ByteArrayOutputStream data=new ByteArrayOutputStream();
                try(InputStream in=c.getInputStream()){
                    byte[] buf=new byte[4096];int n;
                    while((n=in.read(buf))>0){if(data.size()+n>524288)throw new IOException();data.write(buf,0,n);}
                }
                JSONObject release=new JSONObject(data.toString("UTF-8"));
                String tag=release.getString("tag_name");
                String page=REPO+"/releases/tag/"+tag;
                if(!tag.matches("v[0-9]{1,6}\\.[0-9]{1,6}\\.[0-9]{1,6}")||!page.equals(release.getString("html_url")))throw new IOException();
                String latest=tag.substring(1);
                JSONArray files=release.getJSONArray("assets");
                boolean apk=false;
                for(int i=0;i<files.length();i++)if(("Netodia-Android-"+latest+".apk").equals(files.getJSONObject(i).getString("name")))apk=true;
                if(!apk)throw new IOException();
                a.runOnUiThread(()->{
                    if(a.destroyed)return;
                    if(newer(latest,version(a)))a.confirm(Lang.t("发现新版本"),tag,Lang.t("查看版本"),()->a.openUrl(page));
                    else a.toast(Lang.t("已是最新版本"));
                });
            }catch(Exception e){a.runOnUiThread(()->{if(!a.destroyed)a.confirm(Lang.t("无法检查更新"),"GitHub Releases",Lang.t("在浏览器打开"),()->a.openUrl(REPO+"/releases"));});}
            finally{if(c!=null)c.disconnect();}
        });
    }
}
