// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import java.util.ArrayDeque;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Only navigation coordinates are restored. Fetch fresh data using the current account. */
final class BrowseTrail {
    static final int HOME=0, ROAM=1, LOCAL=2, MINE=3, CLOUD=4, COLLECTION=5;
    static int root(int page){return page>=HOME&&page<=MINE?page:HOME;}
    static int active(int page,int origin){return page==CLOUD||page==COLLECTION?root(origin):root(page);}
    static final class Entry {
        final int mode,page,index,top;
        final String query,title;
        final long playlist;
        Entry(int mode,int page,String query,long playlist,String title,int index,int top){
            this.mode=mode;this.page=page;this.query=query;this.playlist=playlist;
            this.title=title;this.index=index;this.top=top;
        }
    }
    private final ArrayDeque<Entry> entries=new ArrayDeque<>();
    void clear(){entries.clear();}
    void push(Entry e){
        if(entries.size()==12)entries.removeFirst();
        entries.addLast(e);
    }
    Entry pop(){return entries.pollLast();}
    String save(){
        JSONArray a=new JSONArray();
        try{
            for(Entry e:entries)a.put(new JSONObject().put("mode",e.mode).put("page",e.page)
                    .put("query",e.query).put("id",e.playlist).put("title",e.title)
                    .put("index",e.index).put("top",e.top));
        }catch(JSONException ignored){return "[]";}
        return a.toString();
    }
    void restore(String state){
        clear();
        try{
            JSONArray a=new JSONArray(state);
            for(int i=0;i<a.length();i++){
                JSONObject e=a.getJSONObject(i);
                push(new Entry(e.getInt("mode"),e.getInt("page"),e.getString("query"),e.getLong("id"),
                        e.getString("title"),e.getInt("index"),e.getInt("top")));
            }
        }catch(JSONException invalid){clear();}
    }
}
