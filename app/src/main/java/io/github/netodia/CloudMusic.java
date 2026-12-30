// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Authenticated requests are scoped to one process session. No URL is stored in the queue. */
final class CloudMusic {
    static final int PERSONAL=2, DAILY=3, RECENT=4, LIKED=5;
    static final int[] RATES={128000,192000,320000,999000};
    static final String[] QUALITY={"标准 · 128 kbps","较高 · 192 kbps","极高 · 320 kbps","无损优先"};
    static final ExecutorService accountIo=Executors.newSingleThreadExecutor();
    private static volatile CloudSession session;
    private static volatile CloudSession.Profile user;
    private static volatile boolean restoring;
    private static boolean booted;
    private CloudMusic(){}

    static synchronized void initialize(Context c) {
        if(booted)return;
        booted=true;
        Context app=c.getApplicationContext();
        restoring=true;
        accountIo.execute(()->{
            try{
                String data=SessionVault.load(app);
                if(data!=null){
                    CloudSession s=new CloudSession();s.restoreSession(data);
                    if(s.isSignedIn())session=s;
                }
            }catch(IOException|RuntimeException ex){ SessionVault.clear(app); }
            finally {restoring=false;}
        });
    }

    static boolean isRestoring(){return restoring;}
    static boolean signed(){CloudSession s=session;return s!=null && s.isSignedIn();}
    static CloudSession.Profile currentUser(){return user;}
    static CloudSession.Profile profile() throws IOException {
        CloudSession s=required();
        CloudSession.Profile p=user;
        if(p==null){
            p=s.profile();
            synchronized(CloudMusic.class){ensure(s);user=p;}
        }
        return p;
    }

    static synchronized void activate(Context c,CloudSession signedIn,CloudSession.Profile profile,boolean remember){
        Context app=c.getApplicationContext();
        session=signedIn;user=profile;
        accountIo.execute(()->{
            if(session!=signedIn)return;
            if(!remember || !SessionVault.save(app,signedIn.exportSession())) {
                SessionVault.clear(app);
                if(remember && session==signedIn)new android.os.Handler(app.getMainLooper()).post(()->
                        android.widget.Toast.makeText(app,"本机安全存储不可用，本次仅在内存中登录",android.widget.Toast.LENGTH_LONG).show());
            }
        });
    }
    static synchronized void logout(Context c){
        Context app=c.getApplicationContext();CloudSession old=session;
        session=null;user=null;
        accountIo.execute(()->{
            SessionVault.clear(app);
            if(old==null)return;
            try{old.revoke();}catch(IOException|RuntimeException ignored){}finally{old.logout();}
        });
    }
    private static CloudSession required() throws IOException {
        CloudSession s=session;
        if(s==null||!s.isSignedIn())throw new PlaybackException("请先在「发现」中登录网易云音乐");
        return s;
    }
    private static void ensure(CloudSession s) throws IOException{
        if(s!=session||!s.isSignedIn())throw new PlaybackException("登录状态已改变，请重新登录");
    }
    static class PlaybackException extends IOException { PlaybackException(String message){super(message);} }

    /** Request a short-lived ticket from the connected account, only at playback time. */
    static String stream(Context c,Track t) throws IOException {
        CloudSession s=required();
        long id=t.cloudId();
        if(id<=0)throw new PlaybackException("歌曲编号无效");
        int quality=c.getSharedPreferences("ui",0).getInt("quality",0);
        try {
            JSONObject params=new JSONObject().put("ids","["+id+"]").put("br",RATES[Math.max(0,Math.min(3,quality))]);
            JSONObject answer=s.request("/api/song/enhance/player/url",params);
            ensure(s);
            return authorizedUrl(answer,id);
        }catch(CloudSession.AuthException e){throw new PlaybackException("登录已失效，请在「发现」中重新登录");}
        catch(JSONException bad){throw new PlaybackException("无法读取播放信息");}
    }
    static String authorizedUrl(JSONObject answer,long id) throws IOException {
        JSONArray items=answer.optJSONArray("data");
        JSONObject chosen=null;
        for(int i=0;items!=null && i<items.length();i++){
            JSONObject row=items.optJSONObject(i);
            if(row!=null && row.optLong("id")==id){chosen=row;break;}
        }
        if(chosen==null||chosen.optInt("code",-1)!=200||chosen.isNull("url")||chosen.optString("url").isEmpty())
            throw new PlaybackException("当前账号或所在地区无法播放此歌曲");
        if(!chosen.isNull("freeTrialInfo"))
            throw new PlaybackException("当前账号仅可试听，未获得完整播放权限");
        try{
            String url=chosen.getString("url");
            if(url.startsWith("http://"))url="https://"+url.substring(7);
            URI u=new URI(url);
            String host=u.getHost();
            if("https".equals(u.getScheme())&&host!=null&&u.getRawUserInfo()==null&&u.getRawFragment()==null
                    && (u.getPort()==-1||u.getPort()==443) && u.getRawPath()!=null && u.getRawPath().length()>1
                    &&(host.endsWith(".music.126.net")||host.endsWith(".music.163.com")||host.endsWith(".music.127.net")))
                return url;
        }catch(URISyntaxException|JSONException bad){ /* Never log short-lived credentials. */ }
        throw new PlaybackException("无法验证网易云播放地址");
    }
    static Lyrics lyrics(Context c,Track t) throws IOException {
        CloudSession s=required();
        try{
            JSONObject answer=s.eapi("/api/song/lyric",new JSONObject().put("id",t.cloudId())
                    .put("lv",-1).put("tv",-1).put("kv",-1).put("rv",-1).put("_nmclfl",1));
            ensure(s);
            JSONObject l=answer.optJSONObject("lrc"), translation=answer.optJSONObject("tlyric");
            if(l==null)return null;
            String raw=l.optString("lyric","");
            if(translation!=null && !raw.isEmpty())raw+="\n"+translation.optString("lyric","");
            return Lyrics.parse(raw);
        }catch(JSONException e){throw new IOException("无法读取歌词");}
    }

    static final class Page {
        final List<CloudCatalog.Item> rows;
        final boolean more;
        Page(List<CloudCatalog.Item> rows,boolean more){this.rows=rows;this.more=more;}
    }

    /** Playlist order and identifiers come from the signed-in user's account. */
    static Page browse(int mode,long id,String query,int page) throws IOException {
        CloudSession s=required();
        try{
            Page result;
            if(id!=0){
                JSONObject header=s.eapi("/api/v6/playlist/detail",new JSONObject().put("id",id).put("n",0).put("s",0)).getJSONObject("playlist");
                if(header.optLong("id")!=id)throw new IOException("找不到歌单");
                result=details(s,header.getJSONArray("trackIds"),page);
            }else if(!query.isEmpty()){
                JSONObject data=s.eapi("/api/cloudsearch/pc",new JSONObject().put("s",query).put("type",1)
                        .put("limit",30).put("offset",page*30).put("total",true)).getJSONObject("result");
                JSONArray songs=data.optJSONArray("songs");
                result=new Page(songs==null?Collections.emptyList():CloudCatalog.parse(songs,false),data.optInt("songCount")>(page+1)*30);
            }else if(mode==PERSONAL){
                JSONObject data=s.request("/api/user/playlist",new JSONObject().put("uid",profile().userId).put("offset",page*30)
                        .put("limit",30).put("includeVideo",false));
                result=new Page(CloudCatalog.parse(data.getJSONArray("playlist"),true),data.optBoolean("more"));
            }else if(mode==LIKED){
                result=details(s,s.request("/api/song/like/get",new JSONObject().put("uid",profile().userId)).getJSONArray("ids"),page);
            }else if(mode==DAILY){
                JSONArray songs=s.request("/api/v3/discovery/recommend/songs",new JSONObject().put("afresh",false))
                        .getJSONObject("data").getJSONArray("dailySongs");
                result=new Page(CloudCatalog.parse(songs,false),false);
            }else if(mode==RECENT){
                JSONArray entries=s.request("/api/play-record/song/list",new JSONObject().put("limit",100))
                        .getJSONObject("data").getJSONArray("list");
                JSONArray songs=new JSONArray();
                for(int i=0;i<entries.length();i++){
                    JSONObject row=entries.optJSONObject(i);
                    if(row!=null&&"SONG".equals(row.optString("resourceType","SONG")) && row.optJSONObject("data")!=null)
                        songs.put(row.optJSONObject("data"));
                }
                result=new Page(CloudCatalog.parse(songs,false),false);
            }else result=new Page(mode==1?CloudCatalog.charts():CloudCatalog.discover(),false);
            ensure(s);return result;
        }catch(JSONException bad){throw new IOException("无法读取网易云音乐列表");}
    }
    private static Page details(CloudSession s,JSONArray ids,int page) throws JSONException,IOException {
        int offset=page*60,end=Math.min(ids.length(),offset+60);
        JSONArray request=new JSONArray();List<Long> order=new ArrayList<>();
        for(int n=offset;n<end;n++){
            JSONObject item=ids.optJSONObject(n);
            long id=item!=null?item.optLong("id"):ids.optLong(n);
            if(id>0){order.add(id);request.put(new JSONObject().put("id",id));}
        }
        ArrayList<CloudCatalog.Item> rows=new ArrayList<>();
        if(!order.isEmpty()){
            JSONObject response=s.request("/api/v3/song/detail",new JSONObject().put("c",request.toString()));
            Map<Long,CloudCatalog.Item> index=new HashMap<>();
            for(CloudCatalog.Item item:CloudCatalog.parse(response.getJSONArray("songs"),false))index.put(item.id,item);
            for(long id:order)if(index.containsKey(id))rows.add(index.get(id));
        }
        return new Page(rows,end<ids.length());
    }
}

