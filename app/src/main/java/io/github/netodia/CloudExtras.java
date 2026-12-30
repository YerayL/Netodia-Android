// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static io.github.netodia.CloudCatalog.*;
import static io.github.netodia.CloudMusic.*;

/** Account-scoped metadata. No network requests run while holding the session lock. */
final class CloudExtras {
    private CloudExtras() {}

    static long generation() { return CloudMusic.generation(); }
    private static long now() { return System.nanoTime()/1000000L; }

    /** Load all metadata only when a user requests operations across the entire collection. */
    static List<Item> wholeList(CloudSession s,int mode,long id,String query,List<Item> visible)
            throws IOException,JSONException {
        ensure(s);
        if(id==0 && query.isEmpty() && mode!=LIKED && mode!=RADAR)return visible;
        List<Item> all=new ArrayList<>();
        if(id!=0 || query.isEmpty()){
            long[] ids=id!=0?trackIds(s,id):mode==RADAR?trackIds(s,RADAR_ID):likedOrder(s);
            for(int page=0;page*60<ids.length;page++){
                ensure(s);
                all.addAll(details(s,ids,page).rows);
            }
        }else{
            Set<Long> seen=new HashSet<>();
            for(int page=0;;page++){
                Page part=CloudMusic.search(s,query,page);
                int before=seen.size();
                for(Item row:part.rows) if(seen.add(row.id))all.add(row);
                if(!part.more || before==seen.size())break;
            }
        }
        ensure(s);
        return all;
    }

    /** Keep original server and queue order untouched until the user explicitly selects Play. */
    static List<Item> project(List<Item> rows,String filter,int sort){
        List<Item> result=new ArrayList<>();
        String needle=filter.trim().toLowerCase(Locale.ROOT);
        for(Item row:rows){
            Track t=row.song;
            if(t!=null && (needle.isEmpty() || t.title.toLowerCase(Locale.ROOT).contains(needle)
                    || t.artist.toLowerCase(Locale.ROOT).contains(needle)
                    || t.album.toLowerCase(Locale.ROOT).contains(needle)))result.add(row);
        }
        if(sort==1)Collections.reverse(result);
        if(sort>=2){
            final Collator collator=Collator.getInstance(Locale.getDefault());
            Collections.sort(result,(a,b)->{
                Track x=a.song,y=b.song;
                switch(sort){
                    case 2:return collator.compare(x.title,y.title);
                    case 3:return collator.compare(x.artist,y.artist);
                    case 4:return collator.compare(x.album,y.album);
                    case 5:return x.duration==y.duration?0:x.duration<y.duration?-1:1;
                    default:return x.duration==y.duration?0:x.duration>y.duration?-1:1;
                }
            });
        }
        return result;
    }

    // Keep at most one playlist of numeric IDs. Drop all account data on account changes.
    private static long playlistId, playlistTime, likesTime, likesRevision;
    private static long[] playlist;
    private static LinkedHashSet<Long> likes;
    private static long likedList;

    static void clear() {
        synchronized (CloudMusic.class) {
            playlist = null;
            likes = null;
            likedList = playlistTime = likesTime = playlistId = 0;
            likesRevision++;
        }
    }

    private static JSONObject userPage(CloudSession s, int offset) throws IOException, JSONException {
        long uid = profile().userId;
        ensure(s);
        return s.request("/api/user/playlist", new JSONObject().put("uid", uid)
                .put("includeVideo", false).put("limit", 30).put("offset", offset));
    }

    static Page playlists(CloudSession s, int mode, int page) throws IOException, JSONException {
        long uid = profile().userId;
        // The server interleaves both categories. Consume source pages until this filtered
        // page has a next row, so an account with many created lists won't see empty pages.
        int skip = mode == PERSONAL ? 0 : 30 * page;
        int offset = mode == PERSONAL ? 30 * page : 0;
        JSONArray selected = new JSONArray();
        Set<Long> seen = new HashSet<>();
        boolean more;
        do {
            JSONObject body = userPage(s, offset);
            JSONArray data = body.getJSONArray("playlist");
            int before = seen.size();
            for (int i=0; i<data.length(); i++) {
                JSONObject row = data.optJSONObject(i);
                long id = row == null ? 0 : row.optLong("id");
                if (id <= 0 || !seen.add(id)) continue;
                JSONObject owner = row.optJSONObject("creator");
                long ownerId = owner != null ? owner.optLong("userId") : row.optLong("userId");
                if (mode == CREATED && ownerId != uid || mode == COLLECTED && ownerId == uid) continue;
                if (skip > 0) { skip--; continue; }
                if (selected.length() == 30) return new Page(parse(selected, true), true);
                selected.put(row);
            }
            more = before < seen.size() && body.optBoolean("more", data.length() >= 30);
            offset += 30;
        } while (mode != PERSONAL && more && offset <= 100000);
        return new Page(parse(selected,true), more);
    }

    static long[] trackIds(CloudSession s, long id) throws IOException, JSONException {
        if (id <= 0) throw new IOException(Lang.t("无效的歌单编号"));
        long revision;
        synchronized (CloudMusic.class) {
            ensure(s);
            revision = likesRevision;
            if (playlist != null && playlistId == id && now()-playlistTime < 30000)
                return playlist;
        }
        JSONObject list = s.eapi("/api/v6/playlist/detail", new JSONObject()
                .put("id", id).put("n", 0).put("s", 0)).getJSONObject("playlist");
        if (list.optLong("id") != id) throw new IOException(Lang.t("找不到歌单"));
        JSONArray records = list.getJSONArray("trackIds");
        long[] ids = new long[records.length()];
        for (int i=0; i<ids.length; i++) {
            JSONObject row = records.optJSONObject(i);
            ids[i] = row == null ? records.optLong(i) : row.optLong("id");
        }
        synchronized (CloudMusic.class) {
            ensure(s);
            if (revision == likesRevision) {
                playlistId = id;
                playlist = ids;
                playlistTime = now();
            }
        }
        return ids;
    }

    private static long likedPlaylist(CloudSession s) throws IOException, JSONException {
        synchronized (CloudMusic.class) { ensure(s); if (likedList > 0) return likedList; }
        JSONArray lists = userPage(s, 0).getJSONArray("playlist");
        for (int i=0; i<lists.length(); i++) {
            JSONObject row = lists.optJSONObject(i);
            if (row != null && row.optInt("specialType") == 5 && row.optLong("id") > 0) {
                synchronized (CloudMusic.class) {
                    ensure(s);
                    return likedList = row.optLong("id");
                }
            }
        }
        return 0;
    }

    static Boolean cachedLike(long id) {
        synchronized (CloudMusic.class) {
            return likes == null ? null : Boolean.valueOf(likes.contains(id));
        }
    }
    static boolean staleLikes() {
        synchronized (CloudMusic.class) {
            return likes == null || now()-likesTime > 60000;
        }
    }
    static void refreshLikes(CloudSession s) throws IOException, JSONException {
        final long rev;
        synchronized (CloudMusic.class) { ensure(s); rev = likesRevision; }
        long uid = profile().userId;
        ensure(s);
        JSONArray ids = s.request("/api/song/like/get", new JSONObject().put("uid", uid)).getJSONArray("ids");
        LinkedHashSet<Long> fresh = new LinkedHashSet<>();
        for (int i=0; i<ids.length(); i++) if (ids.optLong(i)>0) fresh.add(ids.optLong(i));
        synchronized (CloudMusic.class) {
            ensure(s);
            if (rev == likesRevision) { likes = fresh; likesTime = now(); }
        }
    }

    static long[] likedOrder(CloudSession s) throws IOException, JSONException {
        if (staleLikes()) refreshLikes(s);
        long id = likedPlaylist(s);
        long[] order = id > 0 ? trackIds(s,id) : new long[0];
        // The like endpoint can be fresher than the special playlist after a change.
        synchronized (CloudMusic.class) {
            ensure(s);
            if (likes == null) throw new IOException(Lang.t("请刷新喜欢列表"));
            Set<Long> existing = new HashSet<>();
            for (long entry : order) existing.add(entry);
            LinkedHashSet<Long> all = new LinkedHashSet<>();
            for (long entry : likes) if (!existing.contains(entry)) all.add(entry);
            for (long entry : order) if (likes.contains(entry)) all.add(entry);
            long[] result = new long[all.size()];
            int i=0;
            for (long entry : all) result[i++] = entry;
            return result;
        }
    }

    static void setLike(CloudSession s, long id, boolean value) throws IOException, JSONException {
        if (id<=0) throw new IOException(Lang.t("无效的歌曲编号"));
        ensure(s);
        s.request("/api/radio/like",new JSONObject().put("alg","itembased").put("trackId",id)
                .put("like",value).put("time","3"));
        synchronized (CloudMusic.class) {
            ensure(s);
            likesRevision++;
            if (likes != null) {
                if (value) likes.add(id); else likes.remove(id);
                likesTime = now();
            }
            if (playlistId == likedList) playlist = null;
        }
    }

    static Page collection(CloudSession s, int mode, int page) throws IOException, JSONException {
        ensure(s);
        boolean albums = mode == ALBUMS;
        JSONObject body = s.request(albums?"/api/album/sublist":"/api/artist/sublist",
                new JSONObject().put("offset",page*30).put("limit",30).put("total",true));
        JSONArray rows = body.getJSONArray("data");
        ArrayList<Item> items = new ArrayList<>();
        for (int i=0; i<rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row==null || row.optLong("id")<=0 || row.isNull("name")) continue;
            String subtitle = albums ? Lang.t("专辑") : Lang.t("歌手");
            JSONObject artist = row.optJSONObject("artist");
            if (albums && artist == null && row.optJSONArray("artists")!=null)
                artist = row.optJSONArray("artists").optJSONObject(0);
            if (artist != null && !artist.isNull("name")) subtitle += " · " + artist.optString("name");
            int count = albums ? row.optInt("size") : row.optInt("musicSize");
            if (count>0) subtitle += " · " + count + Lang.t(" 首");
            items.add(new Item(row.optLong("id"),row.optString("name"),subtitle,
                    row.optString("picUrl",row.optString("img1v1Url","")),albums?ALBUM:ARTIST));
        }
        return new Page(items,!items.isEmpty() && body.optBoolean("hasMore",body.optBoolean("more",rows.length()>=30)));
    }

    static final class Entity {
        final Item info;
        final List<Item> songs;
        final Boolean saved;
        Entity(Item info,List<Item> songs,Boolean saved){this.info=info;this.songs=songs;this.saved=saved;}
    }

    static Entity entity(CloudSession s, int kind, long id) throws IOException, JSONException {
        if (id<=0 || kind!=ALBUM && kind!=ARTIST) throw new IOException(Lang.t("找不到详情"));
        ensure(s);
        boolean album = kind==ALBUM;
        String key = album?"album":"artist";
        JSONObject body=s.request("/api/v1/"+key+"/"+id,new JSONObject());
        JSONObject entity = body.getJSONObject(key);
        if (entity.optLong("id")!=id) throw new IOException(Lang.t("找不到详情"));
        String title=entity.optString("name",album?Lang.t("专辑"):Lang.t("歌手"));
        String cover=entity.optString("picUrl",entity.optString("img1v1Url",""));
        JSONArray songs=body.getJSONArray(album?"songs":"hotSongs");
        if (album) for (int i=0;i<songs.length();i++){
            JSONObject song=songs.optJSONObject(i);
            if(song==null)continue;
            JSONObject al=song.optJSONObject("al");
            if(al==null)al=song.optJSONObject("album");
            if(al!=null && al.optLong("id")==id && (al.isNull("picUrl")||al.optString("picUrl").isEmpty()))
                al.put("picUrl",cover);
        }
        String subtitle=album?Lang.t("专辑"):Lang.t("歌手 · 热门歌曲");
        if (album && entity.optJSONObject("artist")!=null)
            subtitle+=" · "+entity.optJSONObject("artist").optString("name","");
        String status=album?"subscribed":"followed";
        Boolean saved=entity.opt(status) instanceof Boolean ? entity.optBoolean(status) : null;
        ensure(s);
        return new Entity(new Item(id,title,subtitle,cover,kind),parse(songs,false,songs.length()),saved);
    }

    static boolean isSaved(CloudSession s, Item item) throws IOException, JSONException {
        Set<Long> visited=new HashSet<>();
        for(int i=0; i<=3333; i++){
            Page page=collection(s,item.kind==ALBUM?ALBUMS:ARTISTS,i);
            int before=visited.size();
            for(Item row:page.rows){
                if(row.id==item.id)return true;
                visited.add(row.id);
            }
            if(!page.more)return false;
            if(before==visited.size())break;
        }
        throw new IOException(Lang.t("无法确认收藏状态"));
    }

    static void saveEntity(CloudSession s, Item item, boolean save) throws IOException, JSONException {
        long id=item.id;
        ensure(s);
        if(id<=0) throw new IOException(Lang.t("无效编号"));
        if(item.kind==ALBUM){
            s.request(save?"/api/album/sub":"/api/album/unsub",new JSONObject().put("id",id));
        }else if(item.kind==ARTIST){
            s.request("/api/artist/sub",new JSONObject().put("artistId",id).put("artistIds","["+id+"]")
                    .put("t",save?1:2));
        }else throw new IOException(Lang.t("不支持这项操作"));
        ensure(s);
    }

    /** Look up artist IDs on demand. This also works for queues saved by earlier Android builds. */
    static List<Item> references(CloudSession s, Track t, boolean album) throws IOException, JSONException {
        ensure(s);
        JSONArray ids = new JSONArray().put(new JSONObject().put("id",t.cloudId()));
        JSONObject song = s.request("/api/v3/song/detail", new JSONObject().put("c",ids.toString()))
                .getJSONArray("songs").getJSONObject(0);
        if (song.optLong("id")!=t.cloudId()) throw new IOException(Lang.t("歌曲信息已改变"));
        JSONArray rows;
        if(album)rows=new JSONArray().put(song.optJSONObject("al")!=null?song.optJSONObject("al"):song.optJSONObject("album"));
        else rows=song.optJSONArray("ar")!=null?song.optJSONArray("ar"):song.optJSONArray("artists");
        List<Item> result=new ArrayList<>();
        for(int i=0;rows!=null && i<rows.length();i++){
            JSONObject row=rows.optJSONObject(i);
            if(row!=null&&row.optLong("id")>0)result.add(new Item(row.optLong("id"),
                    row.optString("name",album?Lang.t("专辑"):Lang.t("歌手")),"",t.cover,album?ALBUM:ARTIST));
        }
        return result;
    }

    static List<Item> radioRows(CloudSession s,int mode,Track seed) throws IOException,JSONException {
        ensure(s);
        long id=seed==null?0:seed.cloudId();
        JSONArray songs;
        if(mode==FM) {
            songs=s.request("/api/v1/radio/get",new JSONObject()).getJSONArray("data");
        }else if(mode==SIMILAR && id>0) {
            songs=s.request("/api/v1/discovery/simiSong",new JSONObject().put("songid",id)
                    .put("offset",0).put("limit",30)).getJSONArray("songs");
        }else if(mode==HEART){
            long list=likedPlaylist(s), liked;
            if(staleLikes())refreshLikes(s);
            synchronized(CloudMusic.class){
                ensure(s);
                if(list<=0 || likes==null || likes.isEmpty())throw new PlaybackException(Lang.t("请先在网易云音乐喜欢一些歌曲"));
                liked=likes.contains(id)?id:likes.iterator().next();
            }
            JSONArray entries=s.request("/api/playmode/intelligence/list",new JSONObject().put("songId",liked)
                    .put("playlistId",list).put("startMusicId",id>0?id:liked)
                    .put("type","fromPlayOne").put("count",20)).getJSONArray("data");
            songs=new JSONArray();
            for(int i=0;i<entries.length();i++){
                JSONObject row=entries.optJSONObject(i);
                if(row!=null && row.optJSONObject("songInfo")!=null)songs.put(row.optJSONObject("songInfo"));
            }
        }else throw new IOException(Lang.t("请选择一首网易云歌曲"));
        ensure(s);
        return parse(songs,false);
    }

    static List<Track> radio(Context context,int mode,Track seed,long generation) throws IOException {
        try {
            List<Track> batch=new ArrayList<>();
            for(Item row:radioRows(current(generation),mode,seed))if(row.song!=null)batch.add(row.song);
            return batch;
        } catch(JSONException invalid) { throw new IOException(Lang.t("无法读取漫游列表")); }
    }

    static void report(Context c,Track t,long playedMs,boolean completed,boolean started,
                       long generation,long whenMs) throws IOException {
        if(t==null || !t.isCloud() || t.cloudId()<=0 || playedMs<1000 || generation==0
                || !c.getSharedPreferences("ui",0).getBoolean("reportListening",false))return;
        CloudSession s=current(generation);
        s.reportListening(c,t,playedMs,completed,started,whenMs);
    }
}
