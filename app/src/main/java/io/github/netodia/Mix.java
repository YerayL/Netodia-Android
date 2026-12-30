// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import java.util.*;
import org.json.JSONObject;

/** A saved rule is evaluated against the current index. No SQL or paths come from imports. */
final class Mix {
    // Saved queries should still match placeholder metadata after a language change.
    static String searchable(String value){
        if("未知歌手".equals(value))return value+" Unknown artist";
        if("未知专辑".equals(value))return value+" Unknown album";
        return value;
    }
    static List<Track> select(String rule,List<Track> library,List<Track> liked){
        ArrayList<Track> out=new ArrayList<>();
        try{
            JSONObject spec=new JSONObject(rule);
            String[] keys={"title","artist","album","genre","folder","year"};
            String[] search=new String[keys.length];
            for(int i=0;i<keys.length;i++)search[i]=lower(spec.optString(keys[i]));
            int min=spec.optInt("min"),max=spec.optInt("max");
            HashSet<String> fav=new HashSet<>();
            if(spec.optBoolean("liked"))for(Track t:liked)fav.add(t.uri);
            next:for(Track t:library){
                if(spec.optBoolean("liked")&&!fav.contains(t.uri))continue;
                if(t.duration<min*1000L||max>0&&t.duration>max*1000L)continue;
                String[] values={t.title,searchable(t.artist),searchable(t.album),t.genre,t.folder,""+t.year};
                for(int i=0;i<keys.length;i++)if(!lower(values[i]).contains(search[i]))continue next;
                out.add(t);
            }
        }catch(org.json.JSONException ignored){}
        return out;
    }
    static String lower(String s){return s.trim().toLowerCase(Locale.ROOT);}
    static String flat(String s){return s.replace('\r',' ').replace('\n',' ');}
    static String export(List<Track> tracks){
        StringBuilder out=new StringBuilder("#EXTM3U\n");
        for(Track t:tracks)out.append("#EXTINF:").append(t.duration/1000).append(',').append(flat(t.artist+" - "+t.title))
                .append('\n').append(flat(t.uri)).append('\n');
        return out.toString();
    }
    static List<Track> read(String input,List<Track> library){
        Map<String,Track> byId=new HashMap<>(),byName=new HashMap<>();
        for(Track t:library){
            byId.put(t.uri,t);
            for(String key:new String[]{t.artist+" - "+t.title,t.title}){
                String k=lower(key);
                if(byName.containsKey(k))byName.put(k,null);else byName.put(k,t);
            }
        }
        Map<String,Track> matches=new LinkedHashMap<>();
        String label="";
        for(String row:input.replace("\ufeff","").split("[\r\n]+")){
            row=row.trim();
            if(row.startsWith("#EXTINF:")&&row.contains(","))label=row.substring(row.indexOf(',')+1);
            if(row.isEmpty()||row.startsWith("#"))continue;
            Track t=byId.get(row);
            if(row.matches("netodia://song/[1-9][0-9]{0,17}")){
                String[] data=label.split(" - ",2);
                t=new Track(row,label.isEmpty()?row:data[data.length-1],data.length==2?data[0]:"NetEase","",0,-1);
            }
            if(t==null&&!label.isEmpty())t=byName.get(lower(label));
            if(t==null){
                String file=row.replace('\\','/');
                String key=file.substring(file.lastIndexOf('/')+1);
                if(key.lastIndexOf('.')>0)key=key.substring(0,key.lastIndexOf('.'));
                t=byName.get(lower(key));
            }
            if(t!=null)matches.put(t.uri,t);
            label="";
        }
        return new ArrayList<>(matches.values());
    }
}
