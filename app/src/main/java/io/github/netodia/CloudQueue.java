// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Extend a playing page without restarting the decoder or keeping the Activity alive. */
final class CloudQueue {
    private static final ExecutorService IO=Executors.newSingleThreadExecutor();
    private final Handler main=new Handler(Looper.getMainLooper());
    private final PlayerService player;
    private final long account, playlist;
    private final String query;
    private final int mode, startPage;
    private final List<Track> first;
    private long version;
    private long[] order;
    private int left,right;
    private boolean forward=true, initialized;
    private final Set<Long> found=new HashSet<>();

    static void extend(PlayerService player,List<Track> visible,int mode,long id,String query,int page) {
        if(id==0 && query.isEmpty() && mode!=CloudMusic.LIKED && mode!=CloudMusic.RADAR)return;
        CloudQueue queue=new CloudQueue(player,visible,mode,id,query,page);
        IO.execute(queue::step);
    }

    private CloudQueue(PlayerService player,List<Track> visible,int mode,long id,String query,int page) {
        this.player=player;
        this.mode=mode;
        account=CloudExtras.generation();
        version=player.queueVersion();
        playlist=id!=0?id:mode==CloudMusic.RADAR && query.isEmpty()?CloudMusic.RADAR_ID:0;
        this.query=id==0?query:"";
        startPage=page;
        first=visible;
    }

    private boolean current() {
        return version==player.queueVersion() && account!=0 && account==CloudExtras.generation();
    }

    private void step() {
        try {
            CloudSession s=CloudMusic.current(account);
            if(!initialized){
                if(query.isEmpty()){
                    order=playlist>0?CloudExtras.trackIds(s,playlist):CloudExtras.likedOrder(s);
                    // The public preview can have fewer or more rows than a signed-in page.
                    int pos=Math.min(startPage*60, order.length);
                    left=pos;
                    for(Track row:first){
                        while(pos<order.length && order[pos]!=row.cloudId())pos++;
                        if(pos==order.length)return; // the server list changed
                        pos++;
                    }
                    right=pos;
                    forward=right<order.length;
                }else{
                    for(Track row:first)found.add(row.cloudId());
                    left=startPage;
                    right=startPage+1;
                    forward=first.size()>=30;
                }
                initialized=true;
            }
            if(!forward && left==0)return;
            final boolean front=!forward;
            ArrayList<Track> batch=new ArrayList<>();
            if(order!=null){
                // Keep each response small, even on a low-memory Jelly Bean phone.
                int begin=front?Math.max(0,left-60):right;
                int end=front?left:Math.min(order.length,right+60);
                for(CloudCatalog.Item row:CloudMusic.details(s,Arrays.copyOfRange(order,begin,end),0).rows)
                    if(row.song!=null)batch.add(row.song);
                if(front)left=begin;
                else {right=end;forward=right<order.length;}
            }else{
                CloudMusic.Page page=CloudMusic.search(s,query,front?--left:right++);
                for(CloudCatalog.Item row:page.rows)
                    if(row.song!=null && found.add(row.id))batch.add(row.song);
                // Stop on a repeated server page, even if its advertised count is stale.
                if(!front)forward=page.more && !batch.isEmpty();
            }
            main.post(()->{
                if(!current())return;
                boolean accepted=front?player.prependAll(batch,version):player.appendAll(batch,version);
                if(!accepted)return;
                version=player.queueVersion();
                if(forward || left>0)IO.execute(this::step);
            });
        }catch(Exception failed){
            main.post(()->{
                if(current())Toast.makeText(player,Lang.t("未能载入其余曲目，已保留当前队列"),Toast.LENGTH_SHORT).show();
            });
        }
    }
}
