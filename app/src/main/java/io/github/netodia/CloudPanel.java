// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static io.github.netodia.Art.*;
import static io.github.netodia.CloudCatalog.*;
import static io.github.netodia.CloudMusic.*;
import static io.github.netodia.Ui.*;

/** Cloud-specific actions. The Activity owns the public browser and the login prompt. */
final class CloudPanel {
    private final MainActivity a;
    private final ExecutorService worker=Executors.newFixedThreadPool(2);
    private boolean closed, checkingLikes, writingLike;
    private long lastCheck, lastAccount;
    private AlertDialog progress, detail;
    private Future<?> pending;

    CloudPanel(MainActivity activity){a=activity;}
    void close(){
        closed=true;
        worker.shutdownNow();
        if(progress!=null){progress.dismiss();}
        if(detail!=null){detail.dismiss();}
    }

    private boolean active(){return !closed && !a.isFinishing();}
    private boolean ready(){
        if(a.player!=null)return true;
        a.toast(Lang.t("播放器正在初始化，请稍后重试"));
        return false;
    }

    private interface Request<T>{ T get(CloudSession session) throws Exception; }
    private interface Result<T>{ void accept(T value); }

    /** Reads can be cancelled. A delivered account change is never automatically repeated. */
    private <T> void read(String message,Request<T> operation,Result<T> success){
        if(!active())return;
        if(!signed()){a.login(()->read(message,operation,success));return;}
        long account=CloudExtras.generation();
        if(pending!=null){pending.cancel(true);}
        if(progress!=null){progress.dismiss();}
        LinearLayout line=a.box(false);
        a.pad(line,22,16);
        a.put(line,new ProgressBar(a),28,28);
        a.gap(line,15);
        a.put(line,a.text(message,15,INK,false),0,44,1);
        AlertDialog spinner=new AlertDialog.Builder(a).setView(line).setNegativeButton(Lang.t("取消"),null).create();
        progress=spinner;
        spinner.setOnDismissListener(d->{
            if(progress==spinner){
                progress=null;
                if(pending!=null)pending.cancel(true);
                pending=null;
            }
        });
        spinner.show();
        pending=worker.submit(()->{
            T result=null;
            String error=null;
            try{
                result=operation.get(CloudMusic.current(account));
            }catch(CloudMusic.PlaybackException userMessage){error=userMessage.getMessage();}
            catch(CloudSession.AuthException expired){error=Lang.t("登录已失效，请退出后重新登录");}
            catch(Exception invalid){error=Lang.t("云音乐暂不可用，请稍后重试");}
            final String failure=error;
            final T value=result;
            a.runOnUiThread(()->{
                if(!active()||progress!=spinner||!spinner.isShowing())return;
                progress=null;pending=null;spinner.dismiss();
                if(account!=CloudExtras.generation())return;
                if(failure!=null)a.toast(failure);
                else success.accept(value);
            });
        });
    }

    /** Render paths never block on a network read. A failed refresh leaves the last known state. */
    boolean liked(Track t){
        if(t==null || !t.isCloud() || !signed() || !active())return false;
        long account=CloudExtras.generation(), now=SystemClock.elapsedRealtime();
        if(!checkingLikes && !writingLike && CloudExtras.staleLikes()
                && (lastAccount!=account || now-lastCheck>15000)){
            lastAccount=account;
            lastCheck=now;
            checkingLikes=true;
            worker.execute(()->{
                boolean loaded=false;
                try {CloudExtras.refreshLikes(CloudMusic.current(account));loaded=true;}
                catch(Exception unavailable){ /* A refresh failure is not an unlike. */ }
                final boolean refresh=loaded;
                a.runOnUiThread(()->{
                    checkingLikes=false;
                    if(active() && refresh && account==CloudExtras.generation())a.cloudChanged();
                });
            });
        }
        return Boolean.TRUE.equals(CloudExtras.cachedLike(t.cloudId()));
    }

    void toggleLike(Track t){
        if(!active() || t==null || t.cloudId()<=0 || writingLike)return;
        if(!signed()){a.login(()->toggleLike(t));return;}
        Boolean before=CloudExtras.cachedLike(t.cloudId());
        if(before==null){
            read(Lang.t("正在读取喜欢状态…"),s->{
                CloudExtras.refreshLikes(s);
                return CloudExtras.cachedLike(t.cloudId());
            },saved->{
                if(saved==null)return;
                a.cloudChanged();
                // Never silently remove an existing like when the visible heart was unfilled.
                if(saved)a.toast(Lang.t("网易云音乐中已喜欢这首歌"));
                else setLike(t,true);
            });
        }else setLike(t,!before);
    }

    private void setLike(Track t,boolean value){
        if(writingLike || !active())return;
        long account=CloudExtras.generation();
        writingLike=true;
        worker.execute(()->{
            boolean done=false;
            try{CloudExtras.setLike(CloudMusic.current(account),t.cloudId(),value);done=true;}
            catch(Exception unavailable){/* No automatic retry of a write. */}
            final boolean changed=done;
            a.runOnUiThread(()->{
                writingLike=false;
                if(!active() || account!=CloudExtras.generation())return;
                a.toast(changed?(value?Lang.t("已加入网易云「我喜欢」"):Lang.t("已取消网易云喜欢")):Lang.t("未能确认喜欢状态，请刷新后查看"));
                if(changed)a.cloudChanged();
            });
        });
    }

    void songOptions(Track t){
        boolean isLiked=liked(t);
        ArrayList<String> options=new ArrayList<>(Arrays.asList(
                isLiked?Lang.t("取消网易云喜欢"):Lang.t("加入网易云「我喜欢」"),
                Lang.t("下一首播放"),Lang.t("添加到队列"),Lang.t("添加到本机歌单"),Lang.t("查看专辑"),Lang.t("查看歌手"),
                Lang.t("播放相似歌曲"),Lang.t("开启心动模式"),Lang.t("复制歌曲信息"),Lang.t("歌曲信息")));
        if(a.canRemoveTrack())options.add(Lang.t("从本机列表移除"));
        long account=CloudExtras.generation();
        a.choose(t.title,options.toArray(new String[0]),index->{
            if(!active())return;
            switch(index){
                case 0:
                    if(account!=CloudExtras.generation()){a.toast(Lang.t("账号已改变，请重新选择"));break;}
                    if(isLiked)setLike(t,false);
                    else if(Boolean.TRUE.equals(CloudExtras.cachedLike(t.cloudId())))a.toast(Lang.t("网易云音乐中已喜欢这首歌"));
                    else toggleLike(t);
                    break;
                case 1:if(ready()){a.player.insertNext(t);a.toast(Lang.t("已设为下一首"));}break;
                case 2:if(ready()){a.player.append(t);a.toast(Lang.t("已加入播放队列"));}break;
                case 3:a.addToLocalList(t);break;
                case 4:references(t,true);break;
                case 5:references(t,false);break;
                case 6:startRadio(t,SIMILAR);break;
                case 7:startRadio(t,HEART);break;
                case 8:
                    a.choose(Lang.t("复制歌曲信息"),new String[]{Lang.t("歌名"),Lang.t("歌手"),Lang.t("专辑"),Lang.t("歌手 - 歌名")},choice->{
                        String text=new String[]{t.title,t.artist,t.album,t.artist+" - "+t.title}[choice];
                        ClipboardManager manager=(ClipboardManager)a.getSystemService(Context.CLIPBOARD_SERVICE);
                        if(manager!=null){manager.setPrimaryClip(ClipData.newPlainText(Lang.t("歌曲信息"),text));a.toast(Lang.t("已复制"));}
                    });break;
                case 9:
                    new AlertDialog.Builder(a).setTitle(t.title).setMessage(t.artist+"\n"+t.album+"\n"
                            +clock(t.duration)+Lang.t("\n网易云歌曲 ID  ")+t.cloudId()).setPositiveButton(Lang.local("关闭","Close"),null).show();
                    break;
                case 10:a.removeFromList(t);break;
            }
        });
    }

    private void references(Track t,boolean album){
        if(album && t.albumId>0){showEntity(ALBUM,t.albumId);return;}
        read(Lang.t("正在读取曲目信息…"),s->CloudExtras.references(s,t,album),items->{
            if(items.isEmpty()){a.toast(Lang.t("这首歌暂无相关信息"));return;}
            if(items.size()==1){openEntity(items.get(0));return;}
            String[] names=new String[items.size()];
            for(int i=0;i<names.length;i++)names[i]=items.get(i).title;
            a.choose(Lang.t("选择歌手"),names,at->openEntity(items.get(at)));
        });
    }

    boolean openEntity(Item item){
        if(item==null || item.kind!=ALBUM && item.kind!=ARTIST)return false;
        showEntity(item.kind,item.id);
        return true;
    }

    private void showEntity(int kind,long id){
        read(kind==ALBUM?Lang.t("正在读取专辑…"):Lang.t("正在读取歌手…"),s->CloudExtras.entity(s,kind,id),this::entityDialog);
    }

    private void entityDialog(CloudExtras.Entity entity){
        if(detail!=null){detail.dismiss();}
        final long account=CloudExtras.generation();
        final Item info=entity.info;
        LinearLayout panel=a.box(true);
        panel.setBackgroundColor(PANEL);
        LinearLayout header=a.put(panel,a.box(false),FILL,AUTO);
        a.pad(header,16,12);
        ImageView art=a.put(header,new ImageView(a),54,54);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.setImageDrawable(new Sleeve(false,a.dp(9),info.title.hashCode()));
        a.covers.load(art,info,a.dp(54));
        a.gap(header,12);
        LinearLayout title=a.put(header,a.box(true),0,AUTO,1);
        a.put(title,a.text(info.title,18,INK,true),FILL,29);
        a.put(title,a.text(info.subtitle+" · "+entity.songs.size()+Lang.t(" 首"),13,SUB,false),FILL,22);
        LinearLayout actions=a.put(panel,a.box(false),FILL,AUTO);
        a.pad(actions,14,4);
        TextView play=a.put(actions,a.button(Lang.t("全部播放"),ACCENT,BG,v->{}),0,42,1);
        a.gap(actions,8);
        TextView saved=a.put(actions,a.button(Lang.t("读取中…"),SOFT,INK,v->{}),0,42,1);
        a.gap(panel,6);
        ListView list=a.put(panel,a.list(),FILL,Math.max(68,Math.min(a.height()-240,400)));
        list.setAdapter(songAdapter(entity.songs));
        AlertDialog dialog=new AlertDialog.Builder(a).setView(panel).setNegativeButton(Lang.local("关闭","Close"),null).create();
        detail=dialog;
        dialog.setOnDismissListener(d->{if(detail==dialog)detail=null;});
        dialog.show();
        play.setEnabled(!entity.songs.isEmpty());
        play.setOnClickListener(v->{dialog.dismiss();play(entity.songs,0,-1,0,"",0);});
        list.setOnItemClickListener((parent,v,at,row)->{dialog.dismiss();play(entity.songs,at,-1,0,"",0);});
        list.setOnItemLongClickListener((parent,v,at,row)->{songOptions(entity.songs.get(at).song);return true;});
        membership(saved,dialog,info,account,entity.saved);
    }

    private BaseAdapter songAdapter(List<Item> rows){
        return new BaseAdapter(){
            @Override public int getCount(){return rows.size();}
            @Override public Item getItem(int at){return rows.get(at);}
            @Override public long getItemId(int at){return getItem(at).id;}
            @Override public View getView(int at,View reused,ViewGroup parent){
                LinearLayout row=(LinearLayout)reused;
                if(row==null){
                    row=a.box(false);a.pad(row,12,6);
                    a.put(row,a.text("",13,HINT,false),43,48);
                    LinearLayout labels=a.put(row,a.box(true),0,AUTO,1);
                    a.put(labels,a.text("",15,INK,true),FILL,25);
                    a.put(labels,a.text("",12,SUB,false),FILL,21);
                    a.put(row,a.icon("more",22,SUB,Lang.t("歌曲选项"),v->{}),48,48).setFocusable(false);
                }
                Item song=getItem(at);
                ((TextView)row.getChildAt(0)).setText(String.valueOf(at+1));
                LinearLayout labels=(LinearLayout)row.getChildAt(1);
                ((TextView)labels.getChildAt(0)).setText(song.title);
                ((TextView)labels.getChildAt(1)).setText(song.subtitle);
                row.getChildAt(2).setOnClickListener(v->songOptions(song.song));
                return row;
            }
        };
    }

    void playlistOptions(int mode,long id,String query,List<Item> rows){
        if(!active() || rows==null || rows.isEmpty() || rows.get(0).song==null)return;
        List<Item> snapshot=new ArrayList<>(rows);
        read(Lang.t("正在加载曲目…"),s->CloudExtras.wholeList(s,mode,id,query,snapshot),
                items->new PlaylistView(items).open());
    }

    private final class PlaylistView {
        private final String[] sorts={Lang.t("原始顺序"),Lang.t("倒序"),Lang.t("按歌名"),Lang.t("按歌手"),Lang.t("按专辑"),Lang.t("时长从短到长"),Lang.t("时长从长到短")};
        private final long account=CloudExtras.generation();
        private final List<Item> all;
        private List<Item> rows;
        private int sort,revision;
        private String filter="";
        private AlertDialog dialog;
        private TextView count,filterButton,play,shuffle;
        private ListView list;

        PlaylistView(List<Item> source){all=source;rows=source;}

        private TextView action(LinearLayout parent,String text,boolean accent,View.OnClickListener tap){
            TextView button=a.put(parent,a.button(text,accent?ACCENT:SOFT,accent?BG:INK,tap),0,42,1);
            a.pad(button,3,0);
            return button;
        }

        void open(){
            if(detail!=null){detail.dismiss();}
            LinearLayout panel=a.box(true);
            panel.setBackgroundColor(PANEL);a.pad(panel,10,6);
            count=a.put(panel,a.text("",14,SUB,true),FILL,32);
            a.pad(count,6,0);
            LinearLayout tools=a.put(panel,a.box(false),FILL,AUTO);
            filterButton=action(tools,Lang.t("筛选"),false,v->{
                if(!filter.isEmpty()){filter="";apply();return;}
                a.prompt(Lang.t("筛选歌曲"),Lang.t("歌名、歌手或专辑"),"",Lang.t("筛选"),value->{filter=value;apply();});
            });
            a.gap(tools,6);
            action(tools,Lang.t("排序"),false,v->a.choose(Lang.t("歌曲排序"),sorts,index->{sort=index;apply();}));
            a.gap(panel,6);
            list=a.put(panel,a.list(),FILL,Math.max(64,Math.min(a.height()-238,430)));
            list.setOnItemClickListener((parent,v,at,row)->start(at,-1));
            list.setOnItemLongClickListener((parent,v,at,row)->{songOptions(rows.get(at).song);return true;});
            LinearLayout actions=a.put(panel,a.box(false),FILL,AUTO);
            play=action(actions,Lang.t("顺序播放"),true,v->start(0,PlayerService.SEQUENTIAL));
            a.gap(actions,6);
            shuffle=action(actions,Lang.t("随机播放"),false,v->{
                if(!rows.isEmpty())start(new java.util.Random().nextInt(rows.size()),PlayerService.SHUFFLE);
            });
            dialog=new AlertDialog.Builder(a).setView(panel).setNegativeButton(Lang.local("关闭","Close"),null).create();
            detail=dialog;
            dialog.setOnDismissListener(d->{if(detail==dialog)detail=null;});
            dialog.show();
            bind();
        }

        void apply(){
            if(!active() || !dialog.isShowing())return;
            final int job=++revision,order=sort;
            final String needle=filter;
            count.setText(Lang.t("正在加载曲目…"));
            play.setEnabled(false);
            shuffle.setEnabled(false);
            list.setEnabled(false);
            worker.execute(()->{
                List<Item> selected=CloudExtras.project(all,needle,order);
                a.runOnUiThread(()->{
                    if(!active() || !dialog.isShowing() || job!=revision)return;
                    if(CloudExtras.generation()!=account){dialog.dismiss();return;}
                    rows=selected;
                    bind();
                });
            });
        }

        void bind(){
            count.setText(rows.size()+" / "+all.size()+" · "+sorts[sort]+(filter.isEmpty()?"":" · "+filter));
            filterButton.setText(filter.isEmpty()?Lang.t("筛选"):Lang.t("清除筛选"));
            list.setAdapter(songAdapter(rows));list.setEnabled(true);
            play.setEnabled(!rows.isEmpty());shuffle.setEnabled(!rows.isEmpty());
            if(rows.isEmpty())count.setText(Lang.t("没有匹配的歌曲"));
        }

        void start(int at,int mode){
            if(CloudExtras.generation()!=account){dialog.dismiss();return;}
            if(!ready() || at<0 || at>=rows.size())return;
            if(mode>=0)a.player.setMode(mode);
            dialog.dismiss();
            // A filtered snapshot must stay independent of pending background page requests.
            CloudPanel.this.play(rows,at,-1,0,"",0);
        }
    }

    private void membership(TextView button,AlertDialog dialog,Item info,long account,Boolean current){
        if(current==null){
            button.setEnabled(false);
            button.setText(Lang.t("读取中…"));
            worker.execute(()->{
                Boolean found=null;
                try{found=CloudExtras.isSaved(CloudMusic.current(account),info);}
                catch(Exception ignored){/* Keep the button read-only until membership is known. */}
                final Boolean status=found;
                a.runOnUiThread(()->{
                    if(!active()||!dialog.isShowing()||account!=CloudExtras.generation())return;
                    if(status!=null)membership(button,dialog,info,account,status);
                    else{
                        button.setText(Lang.t("查询收藏"));
                        button.setEnabled(true);
                        button.setOnClickListener(v->membership(button,dialog,info,account,null));
                    }
                });
            });
            return;
        }
        button.setText(current?Lang.t("取消收藏"):info.kind==ALBUM?Lang.local("收藏专辑","Save album"):Lang.local("收藏歌手","Follow artist"));
        button.setEnabled(true);
        button.setOnClickListener(v->{
            if(account!=CloudExtras.generation()){dialog.dismiss();return;}
            button.setEnabled(false);
            worker.execute(()->{
                boolean done=false;
                try{CloudExtras.saveEntity(CloudMusic.current(account),info,!current);done=true;}
                catch(Exception ignored){/* A timed-out write can still have taken effect. */}
                final boolean changed=done;
                a.runOnUiThread(()->{
                    if(!active()||account!=CloudExtras.generation())return;
                    a.toast(changed?(current?Lang.t("已取消收藏"):Lang.t("已收藏至网易云音乐")):Lang.t("未能确认操作结果，请刷新查看"));
                    if(changed)a.cloudChanged();
                    if(dialog.isShowing())membership(button,dialog,info,account,changed?Boolean.valueOf(!current):null);
                });
            });
        });
    }

    void play(List<Item> rows,int at,int mode,long playlistId,String query,int page){
        ArrayList<Track> songs=new ArrayList<>();
        for(Item row:rows)if(row.song!=null)songs.add(row.song);
        if(at<0||at>=songs.size())return;
        a.login(()->{
            if(!active()||!ready())return;
            if((mode==FM||mode==HEART) && playlistId==0 && query.isEmpty()){
                a.player.playRadio(songs,at,mode,songs.get(at));
            }else{
                a.player.play(songs,at);
                CloudQueue.extend(a.player,songs,mode,playlistId,query,page);
            }
            a.showNow();
        });
    }

    void startRadio(Track seed,int mode){
        read(mode==SIMILAR?Lang.t("正在查找相似歌曲…"):Lang.t("正在准备漫游…"),s->CloudExtras.radioRows(s,mode,seed),rows->{
            if(rows.isEmpty()){a.toast(Lang.t("暂无可用推荐"));return;}
            if(!ready())return;
            List<Track> songs=new ArrayList<>();
            for(Item item:rows){
                if(item.song!=null){songs.add(item.song);}
            }
            if(detail!=null){
                detail.dismiss();
            }
            a.player.playRadio(songs,0,mode,seed);
            a.showNow();
        });
    }

    /** User chooses the exact metadata match. Only its ID is saved, never the returned text. */
    void userSearchLyrics(Track track){
        if(track==null || track.isCloud())return;
        if(CloudMusic.hasMatch(a,track)){
            a.choose(Lang.t("网易云歌词关联"),new String[]{Lang.t("重新匹配"),Lang.t("取消关联")},index->{
                if(index==0)matchPrompt(track);
                else {CloudMusic.match(a,track,0);a.cloudLyricsChanged(track);}
            });
        }else matchPrompt(track);
    }
    private void matchPrompt(Track track){
        String query=track.title+("未知歌手".equals(track.artist)?"":" "+track.artist);
        a.prompt(Lang.t("在网易云搜索歌词"),Lang.t("歌名或歌手"),query.trim(),Lang.t("搜索"),value->
                read(Lang.t("正在查找匹配曲目…"),s->CloudMusic.search(s,value,0),page->{
                    if(page.rows.isEmpty()){a.toast(Lang.t("没有找到匹配曲目"));return;}
                    String[] names=new String[page.rows.size()];
                    for(int i=0;i<names.length;i++){
                        Track row=page.rows.get(i).song;
                        names[i]=row.title+"  ·  "+clock(row.duration)+"\n"+row.artist+"  ·  "+row.album;
                    }
                    a.choose(Lang.t("选择匹配的版本"),names,at->{
                        CloudMusic.match(a,track,page.rows.get(at).id);
                        a.cloudLyricsChanged(track);
                        a.toast(Lang.t("已关联网易云歌曲"));
                    });
                }));
    }
}
