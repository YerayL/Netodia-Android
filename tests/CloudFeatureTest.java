// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import org.json.JSONObject;
import java.io.IOException;
import java.lang.reflect.Field;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Locale;

/** Standalone JVM test. Only synthetic IDs and mock HTTPS connections, no Android device or account. */
public final class CloudFeatureTest {
    private static int checks;
    private static final ArrayDeque<String[]> replies = new ArrayDeque<>();

    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("Cloud check " + checks);
        checks++;
    }
    private static void expect(String path, String json) {
        replies.add(new String[]{path,json});
    }
    private static void inMemoryTransport() {
        URL.setURLStreamHandlerFactory(protocol -> new URLStreamHandler() {
            @Override protected URLConnection openConnection(URL url) {
                String[] reply = replies.remove();
                check("https".equals(url.getProtocol()) && url.getPath().equals(reply[0]));
                MockLogin.response(reply[1]);
                return new MockLogin.MockConnection(url);
            }
        });
    }
    private static void set(String name,Object value) throws Exception {
        Field field = CloudMusic.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(null,value);
    }

    private static void lists() throws Exception {
        CloudSession s = MockLogin.session;
        s.restoreSession("{deviceId:'0123456789ABCDEF0123456789ABCDEF0123456789ABCDEF0123',MUSIC_U:'placeholder'}");
        set("session",s);
        set("generation",3L);
        expect("/weapi/nuser/account/get","{code:200,profile:{userId:7,nickname:'demo'}}");
        String lists = "{code:200,playlist:[{id:1,name:'created',creator:{userId:7}},"
                + "{id:2,name:'saved',creator:{userId:8}}]}";
        expect("/weapi/user/playlist",lists);
        check(CloudMusic.browse(CloudMusic.CREATED,0,"",0).rows.get(0).id==1);
        expect("/weapi/user/playlist",lists);
        check(CloudMusic.browse(CloudMusic.COLLECTED,0,"",0).rows.get(0).id==2);
        expect("/weapi/song/like/get","{code:200,ids:[15,19]}");
        expect("/weapi/user/playlist","{code:200,playlist:[{id:77,specialType:5}]}");
        expect("/eapi/v6/playlist/detail","{code:200,playlist:{id:77,trackIds:[{id:19},{id:15}]}}");
        expect("/weapi/v3/song/detail","{code:200,songs:[{id:15,name:'a'},{id:19,name:'b',al:{id:999}}]}");
        CloudMusic.Page page=CloudMusic.browse(CloudMusic.LIKED,0,"",0);
        check(page.rows.size()==2 && page.rows.get(0).id==19 && page.rows.get(0).song.albumId==999);
        check(CloudExtras.cachedLike(15));
        expect("/weapi/radio/like","{code:200}");
        CloudExtras.setLike(s,15,false);
        check(!CloudExtras.cachedLike(15));
        expect("/weapi/radio/like","{code:403}");
        try {CloudExtras.setLike(s,15,true);throw new AssertionError();}
        catch(IOException rejected){check(!CloudExtras.cachedLike(15));}
        expect("/weapi/v1/album/999","{code:200,album:{id:999,name:'record'},songs:[{id:7,name:'example'}]}");
        CloudExtras.Entity album=CloudExtras.entity(s,CloudCatalog.ALBUM,999);
        check(album.info.kind==CloudCatalog.ALBUM && album.songs.size()==1);
        expect("/weapi/album/sublist","{code:200,data:[{id:999,name:'record'}],hasMore:false}");
        check(CloudExtras.isSaved(s,album.info));
        expect("/weapi/album/unsub","{code:200}");
        CloudExtras.saveEntity(s,album.info,false);
        expect("/weapi/v1/artist/3","{code:200,artist:{id:3,name:'artist',followed:false},hotSongs:[]}");
        CloudExtras.Entity artist=CloudExtras.entity(s,CloudCatalog.ARTIST,3);
        check(!artist.saved && artist.songs.isEmpty());
        expect("/weapi/artist/sub","{code:200}");
        CloudExtras.saveEntity(s,artist.info,true);
        expect("/weapi/playmode/intelligence/list","{code:200,data:[{songInfo:{id:4,name:'heart'}}]}");
        check(CloudExtras.radioRows(s,CloudMusic.HEART,null).get(0).id==4);
        expect("/weapi/v1/radio/get","{code:200,data:[{id:5,name:'fm'}]}");
        check(CloudExtras.radioRows(s,CloudMusic.FM,null).get(0).id==5);
        expect("/weapi/v1/discovery/simiSong","{code:200,songs:[{id:6,name:'similar'}]}");
        check(CloudExtras.radioRows(s,CloudMusic.SIMILAR,page.rows.get(0).song).get(0).id==6);
        expect("/weapi/v1/discovery/recommend/resource","{code:200,recommend:[{id:9,name:'demo'}]}");
        check(CloudMusic.browse(0,0,"",0).rows.get(0).id==9);
        expect("/eapi/v6/playlist/detail","{code:200,playlist:{id:3136952023,trackIds:[]}}");
        check(CloudMusic.browse(CloudMusic.RADAR,0,"",0).rows.isEmpty());
        expect("/weapi/v1/play/record","{code:200,allData:[{playCount:26,song:{id:4000000001,name:'Z',"
                + "duration:8000,album:{name:'Demo'}}},{playCount:7,song:{id:118,name:'A',duration:4500}}],"
                + "weekData:[{playCount:100,song:{id:9,name:'weekly'}}]}");
        CloudMusic.Page top=CloudMusic.browse(CloudMusic.MOST_PLAYED,0,"",0);
        check(top.rows.size()==2 && top.rows.get(0).id==4000000001L && !top.more);
        check(top.rows.get(0).subtitle.startsWith("#1 · 26") && top.rows.get(0).song.title.equals("Z"));
        check(CloudExtras.project(top.rows,"demo",0).size()==1);
        check(CloudExtras.project(top.rows,"",1).get(0).id==118);
        check(CloudExtras.project(top.rows,"",2).get(0).id==118);
        check(CloudExtras.project(top.rows,"",5).get(0).id==118);
        check(CloudExtras.project(top.rows,"",6).get(0).id==4000000001L);
        check(CloudExtras.project(top.rows,"not found",3).isEmpty());
        check(top.rows.get(0).id==4000000001L);
        expect("/weapi/play-record/song/list","{code:200,data:{list:[{resourceType:'VIDEO',data:{id:1,name:'skip'}},"
                + "{resourceType:'SONG',playTime:1700000000000,data:{id:118,name:'sample'}}]}}");
        CloudMusic.Page recent=CloudMusic.browse(CloudMusic.RECENT,0,"",0);
        check(recent.rows.size()==1 && recent.rows.get(0).subtitle.contains(":"));
        expect("/eapi/cloudsearch/pc","{code:200,result:{songCount:32,songs:[{id:9,name:'one'}]}}");
        expect("/eapi/cloudsearch/pc","{code:200,result:{songCount:32,songs:[{id:10,name:'two'}]}}");
        check(CloudExtras.wholeList(s,0,0,"sample",recent.rows).size()==2);
        try {CloudMusic.current(2);throw new AssertionError();}
        catch(IOException stale){check(replies.isEmpty());}
        CloudExtras.clear();
        s.logout();
        check(CloudExtras.generation()==0 && CloudExtras.cachedLike(19)==null);
    }

    private static void listening() throws Exception {
        Track t=new Track(Track.CLOUD+"42","sample","sample","",12000L,-1);
        try { CloudListen.record(t,999,false,false,1700000000000L);throw new AssertionError(); }
        catch(IOException shortSample){check(true);}
        String raw=CloudListen.record(t,18000,true,false,1700000000000L);
        JSONObject record=new JSONObject(raw.substring(raw.lastIndexOf('\001')+1));
        check(record.getLong("time")==12 && record.getLong("realtime")==12 && "playend".equals(record.getString("end")));
        // Upstream netodia-net/src/netease/tests/ncbl_tests.rs synthetic protocol vector.
        byte[] key=new byte[32],uuid={0,17,34,51,68,85,70,119,-120,-103,-86,-69,-52,-35,-18,-1};
        Arrays.fill(key,(byte)0x19);
        byte[] bytes=CloudListen.encodeFile("{\"os\":\"pc\"}".getBytes("UTF-8"),
                "1700000000\001_pld\001{\"id\":\"42\",\"time\":12}",key,uuid,12345);
        StringBuilder hex=new StringBuilder();
        for(byte b:bytes)hex.append(String.format(Locale.US,"%02x",b&255));
        check(hex.toString().equals("4e43424c03000000550000112233445546778899aabbccddeeffad0cd96d748d6eb7"
                +"f231d61f96fd5d9b72731bb20d62580ef6e7c6681761798939300000393000003700"
                +"000043430b005fcf3f675769e03a695b3e31003930000020b1fe8aa573ab79637af3"
                +"e3202f4093ae21f06ec31747c270b49e422e9e9d29812f3bdc2ea89335ea2885bc1525d54dea"));
    }
    public static void main(String[] args)throws Exception {
        inMemoryTransport();
        lists();
        listening();
        System.out.println("Cloud features: "+checks+" offline checks passed");
    }
}
