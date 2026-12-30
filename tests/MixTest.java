// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import java.util.*;
import org.json.JSONObject;

/** No media files or network calls. */
public final class MixTest {
    private static int checks;
    private static void check(boolean v){if(!v)throw new AssertionError(checks);checks++;}
    public static void main(String[] args)throws Exception{
        Track a=new Track("content://test/1","First","Demo","Study",91000,12,"","Ambient",2000,"Session");
        Track b=new Track("content://test/2","Second","Demo","Study",85000,12);
        Track c=new Track("netodia://song/13","Third","Artist","",0,-1);
        List<Track> local=Arrays.asList(a,b),liked=Collections.singletonList(a);
        List<Track> all=Arrays.asList(a,b,c);
        check(Mix.select("{}",local,liked).equals(local));
        Track unknown=new Track("file:///u","Test","未知歌手","未知专辑",0,-1);
        check(Mix.select("{\"artist\":\"unknown\",\"album\":\"Unknown album\"}",Collections.singletonList(unknown),liked).size()==1);
        check(Mix.select("{\"liked\":true}",local,liked).equals(liked));
        check(Mix.select("{\"year\":\"2000\",\"genre\":\"ambient\",\"artist\":\"DEMO\"}",local,liked).equals(liked));
        check(Mix.select("{\"max\":\"86\"}",local,liked).equals(Collections.singletonList(b)));
        check(Mix.select("{\"min\":91,\"max\":91}",local,liked).equals(liked));
        check(Mix.select("not json",local,liked).isEmpty());
        check(Mix.read("file:///sdcard/First.wav\nDemo - Second.wav",local).equals(local));
        check(Mix.read("https://invalid.example/audio.mp3\ncontent://unknown/1\nnetodia://song/-5",local).isEmpty());
        List<Track> imported=Mix.read(Mix.export(all),local);
        check(imported.size()==3&&imported.get(0)==a&&imported.get(1)==b&&imported.get(2).cloudId()==13);
        check(imported.get(2).title.equals(c.title)&&imported.get(2).artist.equals(c.artist));
        check(Mix.read("\ufeff"+"First.wav\nFirst.wav",local).size()==1);
        check(Mix.read("First.wav",Arrays.asList(a,new Track("file:///tmp/second","First","Other","",0,-1))).isEmpty());
        check(Track.fromJson(a.toJson()).genre.equals("Ambient"));
        check(Track.fromJson(new JSONObject("{\"uri\":\"file:///old\",\"title\":\"First\",\"artist\":\"\",\"album\":\"\"}")).year==0);
        check(PreferencesPanel.newer("0.10.0","0.2.0"));
        check(!PreferencesPanel.newer("0.2.0","0.2.0"));
        check(!PreferencesPanel.newer("0.1.9","0.2.0"));
        System.out.println("MixTest passed "+checks);
    }
}
