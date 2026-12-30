// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import android.Manifest;
import android.app.AlertDialog;
import android.content.*;
import android.content.pm.PackageManager;

import android.media.AudioManager;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;

import java.io.IOException;
import java.text.Collator;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import static io.github.netodia.Art.*;
import static io.github.netodia.BrowseTrail.*;
import static io.github.netodia.LibraryStore.*;

@SuppressWarnings("deprecation")
public final class MainActivity extends Ui implements PlayerService.Listener {
    private static final int PICK_AUDIO=10, PICK_LYRICS=11, READ_MUSIC=12;
    private static final String[] SORTS={"按歌名","按歌手","按专辑","按时长（从长到短）"};
    private final Handler handler=new Handler(Looper.getMainLooper());
    final ExecutorService io=Executors.newFixedThreadPool(2);
    private final ExecutorService web=Executors.newFixedThreadPool(2);
    PlayerService player;
    CoverLoader covers;
    LibraryStore store;
    private SharedPreferences prefs;
    private final List<Track> scanned=new ArrayList<>();
    final ArrayList<Track> local=new ArrayList<>();
    private int tab, sorting, cloudMode, requestId;
    private String bucket="", filter="", cloudQuery="", cloudTitle="", lyricTarget="";
    private long playlistId;
    private List<CloudCatalog.Item> cloudData;
    private boolean bound, busy, pendingNow, cloudLoading;
    boolean destroyed;
    LibraryTools tools;
    PlaylistTools lists;
    CloudPanel cloud;
    PreferencesPanel settings;
    private int grouping;
    private String group;
    private String cloudError;
    private LinearLayout root, base, bar, mini, tabs;
    private ListView rows;
    private ImageView miniArt, miniPlay;
    private TextView miniTitle,miniSubtitle;
    private NowPlaying now;
    private String miniUri;
    private MusicAdapter adapter;
    private BaseAdapter queueAdapter;
    private AlertDialog queueDialog;
    private int restoreIndex=-1,restoreTop;

    private final ServiceConnection connection=new ServiceConnection(){
        @Override public void onServiceConnected(ComponentName name,IBinder binder){
            player=((PlayerService.LocalBinder)binder).service();
            player.setListener(MainActivity.this);onPlayerChanged();
        }
        @Override public void onServiceDisconnected(ComponentName name){
            hideNow();player=null;mini.setVisibility(View.GONE);
        }
    };
    private final Runnable tick=new Runnable(){
        @Override public void run(){
            if(now!=null && player!=null)now.tick();
            handler.postDelayed(this,now==null?1000:450);
        }
    };

    @Override protected void onCreate(Bundle b){
        Art.configure(this);
        super.onCreate(b);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        prefs=getSharedPreferences("ui",MODE_PRIVATE);sorting=prefs.getInt("sort",0);
        covers=new CoverLoader(this);store=LibraryStore.get(this);
        settings=new PreferencesPanel(this,prefs);
        cloud=new CloudPanel(this);lists=new PlaylistTools(this);
        tools=new LibraryTools(this,()->{
            covers.trim();merge();miniUri=null;
            if(now!=null)now.invalidateLyrics();
            onPlayerChanged();showPreservingScroll();
        },()->{if(!busy&&hasRead()&&prefs.getBoolean("scanned",false))scan(false);});
        hubs=new Hubs(this);
        tab=origin=BrowseTrail.root(prefs.getInt("lastSection",HOME));
        if(b!=null){
            tools.restore(b);lists.restore(b);group=b.getString("group");grouping=b.getInt("grouping");
            page=b.getInt("page");tab=b.getInt("tab");
            origin=BrowseTrail.root(b.getInt("origin"));trail.restore(b.getString("trail","[]"));
            for(int i=0;i<4;i++){rootIndex[i]=b.getInt("row"+i);rootTop[i]=b.getInt("offset"+i);}
            bucket=b.getString("bucket","");filter=b.getString("filter","");
            cloudQuery=b.getString("cloudQuery","");cloudTitle=b.getString("title","");
            cloudMode=b.getInt("cloudMode");playlistId=b.getLong("id");
            pendingNow=b.getBoolean("now");lyricTarget=b.getString("lyricTarget","");
            restoreIndex=b.getInt("scroll");restoreTop=b.getInt("top");
            if(tab==CLOUD){cloudIndex=restoreIndex;cloudTop=restoreTop;restoreIndex=-1;}
        }
        root=box(true);root.setBackgroundColor(BG);root.setFitsSystemWindows(true);
        base=put(root,box(true),FILL,FILL);
        bar=put(base,box(false),FILL,height()<500?48:54);pad(bar,10,0);
        rows=put(base,list(),FILL,0,1);
        mini=put(base,box(false),FILL,height()<500?52:64);buildMini();
        View line=put(base,new View(this),FILL,1);line.setBackgroundColor(SOFT);
        tabs=put(base,box(false),FILL,height()<500?54:62);tabs.setBackgroundColor(PANEL);
        setContentView(root);
        CloudMusic.initialize(this);
        bound=bindService(new Intent(this,PlayerService.class),connection,BIND_AUTO_CREATE);
        merge();
        show();
        if(prefs.getBoolean("scanned",false) && hasRead())scan(false);
        ensurePage();
    }
    @Override protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b);tools.save(b);lists.save(b);b.putString("group",group);b.putInt("grouping",grouping);
        b.putInt("page",page);b.putInt("origin",origin);b.putString("trail",trail.save());
        for(int i=0;i<4;i++){b.putInt("row"+i,rootIndex[i]);b.putInt("offset"+i,rootTop[i]);}
        b.putInt("tab",tab);b.putString("bucket",bucket);b.putString("filter",filter);
        b.putInt("cloudMode",cloudMode);b.putString("cloudQuery",cloudQuery);b.putLong("id",playlistId);
        b.putString("title",cloudTitle);b.putString("lyricTarget",lyricTarget);
        b.putBoolean("now",now!=null||pendingNow);
        b.putInt("scroll",rows.getFirstVisiblePosition());
        b.putInt("top",rows.getChildCount()>0?rows.getChildAt(0).getTop():0);
    }
    @Override protected void onStart(){super.onStart();tools.onStart();handler.post(tick);}
    @Override protected void onStop(){handler.removeCallbacks(tick);tools.onStop();super.onStop();}
    @Override protected void onDestroy(){
        destroyed=true;tools.close();cloud.close();requestId++;if(qrDialog!=null)qrDialog.close();
        if(passwordPrompt!=null)passwordPrompt.close();
        handler.removeCallbacksAndMessages(null);
        if(queueDialog!=null)queueDialog.dismiss();
        if(player!=null)player.setListener(null);
        if(bound)unbindService(connection);
        covers.close();io.shutdownNow();web.shutdownNow();
        super.onDestroy();
    }
    @Override public void onTrimMemory(int level){super.onTrimMemory(level);if(covers!=null)covers.trim();}
    @Override public void onBackPressed(){back();}
    private final BrowseTrail trail=new BrowseTrail();
    private int origin=HOME;
    private final int[] rootIndex=new int[4],rootTop=new int[4];
    private Hubs hubs;
    private String radioUri;
    private int cloudIndex=-1,cloudTop;
    private boolean homeLoading,profileLoading;
    private int homeRequest;
    private long homeAccount=-1;
    private List<CloudCatalog.Item> recommendations;
    private String homeFailure;

    private int listTop(){return rows.getChildCount()==0?0:rows.getChildAt(0).getTop();}
    private void rememberRoot(){
        if(tab>MINE ||group!=null||!bucket.isEmpty()||!filter.isEmpty())return;
        origin=tab;rootIndex[tab]=rows.getFirstVisiblePosition();rootTop[tab]=listTop();
    }
    private void leaveCloud(){
        requestId++;cloudLoading=false;cloudData=null;cloudError=null;cloudMode=0;
        page=0;cloudQuery="";playlistId=0;cloudTitle="";cloudIndex=-1;
    }
    private void visit(int mode,long id,String query,String name){
        if(destroyed)return;
        if(tab==CLOUD){
            trail.push(new BrowseTrail.Entry(cloudMode,page,cloudQuery,playlistId,cloudTitle,
                    rows.getFirstVisiblePosition(),listTop()));
        }else{
            rememberRoot();trail.clear();
        }
        leaveCloud();tab=CLOUD;cloudMode=mode;playlistId=id;cloudQuery=query;cloudTitle=name;
        bucket="";filter="";group=null;loadCloud();
    }
    void openPlaylist(long id,String name){visit(0,id,"",name);}
    void openCollection(){
        rememberRoot();
        if(tab!=MINE&&tab!=LOCAL)origin=LOCAL;
        trail.clear();leaveCloud();tab=COLLECTION;bucket="";filter="";group=null;show();
    }
    void back(){
        if(now!=null){hideNow();return;}
        if(tab==CLOUD){
            BrowseTrail.Entry before=trail.pop();
            if(before==null){switchTab(origin);return;}
            leaveCloud();cloudMode=before.mode;page=before.page;cloudQuery=before.query;
            playlistId=before.playlist;cloudTitle=before.title;cloudIndex=before.index;cloudTop=before.top;
            loadCloud();return;
        }
        if(!filter.isEmpty()){filter="";show();return;}
        if(!bucket.isEmpty()){bucket="";show();return;}
        if(group!=null){group=null;show();return;}
        if(tab==COLLECTION){switchTab(origin);return;}
        if(tab!=HOME){switchTab(HOME);return;}
        super.onBackPressed();
    }
    void switchTab(int index){
        int next=BrowseTrail.root(index);
        rememberRoot();
        boolean reset=tab==next;
        leaveCloud();trail.clear();group=null;bucket="";filter="";tab=origin=next;
        if(!reset){restoreIndex=rootIndex[next];restoreTop=rootTop[next];}
        prefs.edit().putInt("lastSection",next).apply();
        show();ensurePage();
    }
    private void ensurePage(){
        if(tab==CLOUD){loadCloud();return;}
        if(tab==HOME&&!homeLoading&&(recommendations==null||homeAccount!=CloudMusic.generation()))refreshHome();
        if(tab==MINE)profile();
    }
    private void profile(){
        if(profileLoading||destroyed||tab!=MINE)return;
        if(CloudMusic.isRestoring()){handler.postDelayed(this::profile,200);return;}
        if(!CloudMusic.signed()||CloudMusic.currentUser()!=null){showPreservingScroll();return;}
        profileLoading=true;
        long account=CloudMusic.generation();
        web.execute(()->{
            boolean invalid=false;
            try{CloudMusic.profile();}
            catch(CloudSession.AuthException expired){invalid=true;}
            catch(IOException|RuntimeException ignored){}
            final boolean expired=invalid;
            handler.post(()->{
                profileLoading=false;
                if(destroyed||CloudMusic.generation()!=account)return;
                if(expired){CloudMusic.logout(this);invalidateHome();}
                if(tab==MINE)showPreservingScroll();
            });
        });
    }
    private void invalidateHome(){
        homeRequest++;homeAccount=-1;recommendations=null;homeLoading=false;homeFailure=null;
    }
    void refreshHome(){
        if(homeLoading||destroyed)return;
        homeLoading=true;homeFailure=null;recommendations=null;
        int ticket=++homeRequest;
        if(tab==HOME)showPreservingScroll();
        requestHome(ticket);
    }
    private void requestHome(int ticket){
        if(destroyed||ticket!=homeRequest)return;
        if(CloudMusic.isRestoring()){handler.postDelayed(()->requestHome(ticket),220);return;}
        final long generation=CloudMusic.generation();
        web.execute(()->{
            List<CloudCatalog.Item> result=null;
            try{
                if(generation!=0)result=CloudMusic.browse(0,0,"",0).rows;
                else result=CloudCatalog.discover();
            }catch(IOException|RuntimeException ignored){}
            final List<CloudCatalog.Item> items=result;
            handler.post(()->{
                if(destroyed||ticket!=homeRequest)return;
                homeLoading=false;
                if(CloudMusic.generation()!=generation){if(tab==HOME)refreshHome();return;}
                homeAccount=generation;
                recommendations=items;
                if(items==null)homeFailure=Lang.local("暂时无法加载推荐歌单","Recommendations unavailable");
                if(tab==HOME)showPreservingScroll();
            });
        });
    }
    private void navigation(){hubs.navigation(tabs,BrowseTrail.active(tab,origin));}
    private void header(){
        bar.removeAllViews();
        if(tab==HOME){hubs.homeBar(bar);return;}
        if(tab==ROAM||tab==MINE){
            gap(bar,7);
            put(bar,text(Hubs.title(tab),23,INK,true),0,FILL,1);
            put(bar,icon("search",22,INK,Lang.t("搜索网易云音乐"),v->search()),48,48);
            put(bar,icon("settings",22,INK,Lang.t("设置"),v->settings.show()),48,48);
            return;
        }
        boolean sub=group!=null||!bucket.isEmpty()||!filter.isEmpty()||tab==CLOUD||tab==COLLECTION;
        String title;
        if(sub){
            put(bar,icon("back",23,INK,Lang.t("返回"),v->back()),48,48);
            if(tab==CLOUD){
                title=playlistId!=0?cloudTitle:!cloudQuery.isEmpty()?Lang.t("搜索 · ")+cloudQuery:
                    cloudMode==0?Lang.local("歌单广场","Playlists"):
                    cloudMode==CloudMusic.CREATED?Lang.local("我创建的歌单","Created playlists"):
                    cloudMode==CloudMusic.PERSONAL?Lang.local("云端歌单","Cloud playlists"):
                    Lang.t(CloudMusic.CATEGORIES[cloudMode]);
            }else title=!filter.isEmpty()?Lang.t("搜索 · ")+filter:group!=null&&bucket.isEmpty()?Lang.metadata(group):
                    bucket.isEmpty()?Lang.local("本机歌单","Local playlists"):bucketTitle(bucket);
        }else{
            gap(bar,7);title=Hubs.title(LOCAL);
        }
        put(bar,text(title,sub?19:23,INK,true),0,FILL,1);
        if(tab==COLLECTION && bucket.isEmpty()){
            put(bar,icon("add",24,INK,Lang.t("新建歌单"),v->newListMenu()),48,48);
        }else{
            put(bar,icon("search",22,INK,Lang.t("搜索"),v->search()),48,48);
        }
        if(!bucket.isEmpty()&&!bucket.startsWith(":")){
            put(bar,icon("more",22,INK,Lang.t("歌单操作"),v->listOptions(bucket)),48,48);
        }else if(tab==CLOUD && playlistId!=0){
            put(bar,icon("open",21,INK,Lang.t("前往网易云"),v->openCloud("playlist",playlistId)),48,48);
        }else{
            put(bar,icon("more",22,INK,Lang.t("更多操作"),v->options()),48,48);
        }
    }
    void search(){
        if(tab==CLOUD||tab==HOME||tab==ROAM||tab==MINE){
            prompt(Lang.t("搜索网易云音乐"),Lang.t("输入歌名或歌手"),cloudQuery,Lang.t("搜索"),q->visit(0,0,q,""));
        }else{
            prompt(Lang.t("搜索本地音乐"),Lang.t("输入歌名、歌手或专辑"),filter,Lang.t("搜索"),q->{filter=q;show();});
        }
    }
    private String bucketTitle(String name){
        return FAVORITES.equals(name)?Lang.t("我喜欢"):HISTORY.equals(name)?Lang.t("最近播放"):name;
    }
    void newListMenu(){
        choose(Lang.t("新建歌单"),new String[]{Lang.t("普通歌单"),Lang.t("智能歌单"),Lang.t("导入 M3U / M3U8")},i->{if(i==0)makeList(null);else if(i==1)lists.smart(null);else lists.read();});
    }
    private void options(){
        if(tab==CLOUD){
            choose(Lang.t("云音乐"),new String[]{CloudMusic.signed()?Lang.t("网易云账号"):Lang.t("扫码登录"),Lang.t("播放音质"),Lang.t("刷新"),Lang.t("打开公开歌单"),Lang.t("设置")},i->{
                if(i==0)account();else if(i==1)quality();else if(i==2)loadCloud();else if(i==3)importCloudId();else settings.show();
            });
            return;
        }
        choose("Netodia",new String[]{Lang.t("设置"),Lang.t("音频与播放"),Lang.t("扫描本地音乐"),Lang.t("选择音频文件"),Lang.t("管理音乐文件夹"),Lang.t("批量编辑标签"),Lang.t("新建或导入歌单"),Lang.t("关于 Netodia")},i->{
            switch(i){
                case 0:settings.show();break;
                case 1:AudioSettings.show(this);break;
                case 2:requestScan();break;
                case 3:pick(false);break;
                case 4:tools.folders();break;
                case 5:batch();break;
                case 6:newListMenu();break;
                case 7:about();break;
            }
        });
    }
    private void batch(){
        List<Track> src=new ArrayList<>();
        for(Track t:adapter.songs.isEmpty()?local:adapter.songs)if(!t.isCloud())src.add(t);
        if(src.isEmpty()){toast(Lang.t("请先在音乐库添加歌曲"));return;}
        String[] labels=new String[src.size()];
        for(int i=0;i<labels.length;i++)labels[i]=src.get(i).title+" · "+src.get(i).artist;
        boolean[] checked=new boolean[src.size()];
        new AlertDialog.Builder(this).setTitle(Lang.t("批量编辑标签")).setMultiChoiceItems(labels,checked,(d,i,c)->checked[i]=c)
            .setNegativeButton(Lang.t("取消"),null).setPositiveButton(Lang.t("编辑"),(d,k)->{
                ArrayList<Track> picked=new ArrayList<>();
                for(int i=0;i<checked.length;i++)if(checked[i])picked.add(src.get(i));
                if(picked.isEmpty())toast(Lang.t("请先选择歌曲"));else tools.edit(picked);
            }).show();
    }
    void about(){
        new AlertDialog.Builder(this).setTitle("Netodia  ·  Android 0.3.0")
            .setMessage(Lang.t("第三方音乐播放器   ·   Android 4.1+ \n\n本地曲库、歌单和播放记录保存在本机。云音乐搜索、曲库、歌词、播放和登录请求发送到网易云。播放取决于账号、地区和设备解码能力。密码不会保存在本机。\n\n本项目与网易云音乐无隶属关系。\n基于 HELPMEEADICE/Netodia 与 Melodia。\n© 2026 Kenan Salar 及贡献者\nAGPL-3.0-or-later\n二维码编码由 ZXing 提供 · Apache 2.0"))
            .setNegativeButton(Lang.t("安卓源码"),(d,i)->openUrl(PreferencesPanel.REPO))
            .setNeutralButton(Lang.t("上游项目"),(d,i)->openUrl("https://github.com/HELPMEEADICE/Netodia"))
            .setPositiveButton(Lang.t("知道了"),null).show();
    }

    void showPreservingScroll(){
        restoreIndex=rows.getFirstVisiblePosition();restoreTop=rows.getChildCount()==0?0:rows.getChildAt(0).getTop();show();
    }
    private void show(){
        if(destroyed)return;
        header();navigation();
        rows.setAdapter(null);
        LinearLayout head=box(true);head.setPadding(dp(16),dp(6),dp(16),0);
        if(lastHead!=null)rows.removeHeaderView(lastHead);
        lastHead=head;
        rows.addHeaderView(head,null,false);
        adapter=new MusicAdapter();
        if(tab==HOME)hubs.home(head,recommendations,homeLoading,homeFailure);
        else if(tab==ROAM)hubs.roam(head);
        else if(tab==MINE)hubs.me(head);
        else if(tab==CLOUD)cloudPage(head);
        else if(tab==COLLECTION && bucket.isEmpty())listPage(head);
        else libraryPage(head);
        rows.setAdapter(adapter);
        rows.setOnItemClickListener((parent,view,index,id)->adapter.click(index-1));
        rows.setOnItemLongClickListener((parent,view,index,id)->{
            int n=index-1;
            if(n<0||n>=adapter.getCount())return false;
            if(tab==CLOUD){
                CloudCatalog.Item item=adapter.online.get(n);
                if(item.song!=null)songOptions(item.song);else return false;
                return true;
            }
            songOptions(adapter.songs.get(n));return true;
        });
        if(restoreIndex>=0) {
            rows.setSelectionFromTop(Math.min(restoreIndex,adapter.getCount()),restoreTop);restoreIndex=-1;
        }else rows.setSelection(0);
    }
    private View lastHead;
    private void libraryPage(LinearLayout head){
        List<Track> source=bucket.isEmpty()?local:lists.songs(bucket);
        boolean home=group==null&&bucket.isEmpty()&&filter.isEmpty();
        if(home){
            boolean empty=source.isEmpty();
            boolean compact=height()<500;
            LinearLayout hero=put(head,box(true),FILL,compact?88:width()<340?130:148);
            hero.setGravity(Gravity.CENTER_VERTICAL);pad(hero,width()<340?14:20,0);
            hero.setBackground(new Sleeve(true,dp(20),0));
            put(hero,text(Lang.t("本地音乐"),compact?18:24,0xfff7f3ff,true),AUTO,AUTO);gap(hero,3);
            String info=busy?Lang.t("正在读取曲库…"):empty?Lang.t("从设备添加歌曲"):source.size()+Lang.t(" 首歌曲");
            if(!compact){
                put(hero,text(info,13,0xffe1d9f6,false),AUTO,AUTO);gap(hero,12);
            }
            TextView main=put(hero,button(empty?Lang.t("扫描音乐"):Lang.t("播放全部"),ACCENT,BG,v->{
                if(empty)requestScan();else play(0);
            }),AUTO,compact?36:40);
            symbol(main,empty?"search":"play",BG,17);
            gap(head,compact?8:14);
            shortcuts(head);
            LinearLayout playlists=put(head,box(false),FILL,compact?44:50);
            playlists.setBackground(touch(0,10));
            ImageView icon=put(playlists,new ImageView(this),19,19);icon.setImageDrawable(new Art("lists",ACCENT));gap(playlists,9);
            put(playlists,text(Lang.local("本机歌单","Local playlists"),15,INK,true),0,FILL,1);
            put(playlists,text(""+store.lists().size(),14,SUB,false),AUTO,FILL);gap(playlists,10);
            ImageView arrow=put(playlists,new ImageView(this),18,18);arrow.setImageDrawable(new Art("right",SUB));
            playlists.setFocusable(true);playlists.setOnClickListener(v->openCollection());
            gap(head,compact?2:10);
            if(!empty)groups(head);
        }
        String term=filter.toLowerCase(Locale.ROOT);
        for(Track t:source)if((group==null||!bucket.isEmpty()||group.equals(groupKey(t,grouping)))&&(term.isEmpty() || (t.title+"\n"+Mix.searchable(t.artist)+"\n"+Mix.searchable(t.album)).toLowerCase(Locale.ROOT).contains(term)))
            adapter.songs.add(t);
        LinearLayout strip=put(head,box(false),FILL,height()<500?42:50);
        put(strip,text(!filter.isEmpty()?Lang.t("搜索结果"):home?Lang.t("全部歌曲"):Lang.t("歌曲"),17,INK,true),AUTO,FILL);
        gap(strip,8);put(strip,text(""+adapter.songs.size(),14,HINT,false),0,FILL,1);
        if(!adapter.songs.isEmpty()){
            if(!home)put(strip,icon("play",21,ACCENT,Lang.t("播放全部"),v->play(0)),48,48);
            if(bucket.isEmpty())put(strip,icon("sort",22,SUB,Lang.t("排序"),v->sortMenu()),48,48);
            if(home)put(strip,icon("add",22,SUB,Lang.t("添加音乐"),v->options()),48,48);
            if(!bucket.isEmpty() && !bucket.startsWith(":")&&store.rule(bucket)==null)put(strip,icon("add",22,SUB,Lang.t("添加歌曲"),v->addToList(bucket)),48,48);
        }else if(!filter.isEmpty()){
            empty(head,Lang.t("没找到相关歌曲"),Lang.t("试试其他歌名、歌手或专辑"),Lang.t("重新搜索"),v->search());
        }else if(home){
            empty(head,busy?Lang.t("正在扫描…"):Lang.t("还没有歌曲"),Lang.t("也可以单独添加设备中的音频文件"),Lang.t("选择文件"),v->pick(false));
        }else if(bucket.startsWith(":")){
            empty(head,FAVORITES.equals(bucket)?Lang.t("还没有喜欢的歌曲"):Lang.t("还没有播放记录"),
                    FAVORITES.equals(bucket)?Lang.t("在播放页点爱心收藏歌曲"):Lang.t("播放过的本地歌曲会显示在这里"),Lang.t("去音乐库"),v->switchTab(LOCAL));
        }else if(group!=null&&bucket.isEmpty())empty(head,Lang.t("暂时没有内容"),"",Lang.t("返回"),v->back());
        else if(store.rule(bucket)!=null)empty(head,Lang.t("没有匹配的歌曲"),"",Lang.t("编辑筛选条件"),v->lists.smart(bucket));
        else empty(head,Lang.t("这张歌单还是空的"),Lang.t("从音乐库中挑选喜欢的歌曲"),Lang.t("添加歌曲"),v->addToList(bucket));
    }
    private String groupKey(Track t,int i){
        String name=i==0?t.artist:i==1?t.album:i==2?t.genre:t.folder;
        return name.isEmpty()?Lang.t("未知"):name;
    }
    private void groups(LinearLayout head){
        LinearLayout row=put(head,box(false),FILL,44);
        String[] labels={Lang.t("歌手"),Lang.t("专辑"),Lang.t("流派"),Lang.t("文件夹")};
        for(int i=0;i<labels.length;i++){
            int idx=i;
            TextView chip=put(row,button(labels[i],0,ACCENT,v->{
                Map<String,Integer> keys=new TreeMap<>(Collator.getInstance(Locale.CHINA));
                for(Track t:local){String key=groupKey(t,idx);keys.put(key,keys.containsKey(key)?keys.get(key)+1:1);}
                ArrayList<String> names=new ArrayList<>(keys.keySet());
                String[] items=new String[names.size()];
                for(int n=0;n<items.length;n++)items[n]=Lang.metadata(names.get(n))+"  ·  "+keys.get(names.get(n));
                choose(labels[idx],items,n->{grouping=idx;group=names.get(n);show();});
            }),0,FILL,1);
            pad(chip,0,0);
        }
    }
    private void shortcuts(LinearLayout head){
        LinearLayout shortcuts=put(head,box(false),FILL,height()<500?42:54);
        quick(shortcuts,"liked",ROSE,Lang.t("我喜欢"),FAVORITES);gap(shortcuts,10);
        quick(shortcuts,"history",AQUA,Lang.t("最近播放"),HISTORY);
    }
    private void quick(LinearLayout parent,String icon,int color,String caption,String name){
        LinearLayout v=put(parent,box(false),0,FILL,1);
        v.setGravity(Gravity.CENTER);v.setBackground(touch(PANEL,14));
        ImageView mark=put(v,new ImageView(this),19,19);mark.setImageDrawable(new Art(icon,color));
        gap(v,8);put(v,text(caption,14,INK,true),AUTO,FILL);
        v.setOnClickListener(x->{bucket=name;filter="";show();});v.setFocusable(true);
    }
    private void empty(LinearLayout p,String title,String desc,String action,View.OnClickListener click){
        gap(p,height()<540?6:20);
        put(p,text(title,16,SUB,true),AUTO,AUTO);gap(p,5);put(p,words(desc,13,HINT),FILL,AUTO);
        if(action!=null){gap(p,16);put(p,button(action,SOFT,ACCENT,click),AUTO,44);}
        gap(p,22);
    }

    private void listPage(LinearLayout head){
        shortcuts(head);gap(head,8);
        LinearLayout actions=put(head,box(false),FILL,44);
        put(actions,button(Lang.t("智能歌单"),0,ACCENT,v->this.lists.smart(null)),0,FILL,1);
        put(actions,button(Lang.t("导入歌单"),0,ACCENT,v->this.lists.read()),0,FILL,1);
        Map<String,Integer> lists=store.lists();
        LinearLayout strip=put(head,box(false),FILL,50);
        put(strip,text(Lang.t("创建的歌单"),17,INK,true),0,FILL,1);
        put(strip,text(lists.size()+Lang.t(" 张"),13,HINT,false),AUTO,FILL);
        if(lists.isEmpty())empty(head,Lang.t("收藏属于你的声音"),Lang.t("将本地歌曲整理到不同的歌单"),Lang.t("新建歌单"),v->makeList(null));
        int index=0;
        for(Map.Entry<String,Integer> e:lists.entrySet()){
            String key=e.getKey();
            LinearLayout line=put(head,box(false),FILL,74);line.setBackground(touch(0,12));
            ImageView pic=put(line,new Cover(this,dp(10)),52,52);pic.setBackground(new Sleeve(false,dp(10),index++));
            io.execute(()->{
                byte[] artwork=store.artwork(key);
                if(artwork==null)return;
                android.graphics.Bitmap cover=android.graphics.BitmapFactory.decodeByteArray(artwork,0,artwork.length);
                handler.post(()->{
                    if(destroyed||head!=lastHead||cover==null)return;
                    pic.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    pic.setImageBitmap(cover);
                });
            });
            String count=store.rule(key)==null?e.getValue()+Lang.t(" 首歌曲"):Lang.t("智能歌单 · ")+this.lists.songs(key).size();
            gap(line,14);LinearLayout meta=put(line,box(true),0,AUTO,1);
            put(meta,text(key,16,INK,true),FILL,AUTO);gap(meta,3);put(meta,text(count,13,SUB,false),FILL,AUTO);
            put(line,icon("more",21,SUB,Lang.t("歌单选项"),v->listOptions(key)),48,48);
            line.setOnClickListener(v->{bucket=key;show();});line.setOnLongClickListener(v->{listOptions(key);return true;});
        }
    }
    private void listOptions(String key){lists.menu(key);}
    void openList(String name){
        if(tab!=COLLECTION){rememberRoot();if(tab!=MINE)origin=LOCAL;trail.clear();leaveCloud();}
        tab=COLLECTION;bucket=name;group=null;filter="";show();
    }
    private void makeList(Track item){
        prompt(Lang.t("新建歌单"),Lang.t("歌单名称"),"",Lang.t("创建"),name->{
            if(!store.create(name)){toast(Lang.t("名称已存在或以冒号开头"));return;}
            if(item!=null){store.add(name,item);toast(Lang.t("已添加至「")+name+Lang.t("」"));}
            else if(now==null){openList(name);return;}
            show();
        });
    }
    void addToList(String key){
        if(local.isEmpty()){toast(Lang.t("请先在音乐库添加歌曲"));switchTab(LOCAL);return;}
        List<Track> snapshot=new ArrayList<>(local);
        String[] labels=new String[snapshot.size()];
        boolean[] selected=new boolean[labels.length];
        Set<String> items=new HashSet<>();
        for(Track t:store.tracks(key))items.add(t.uri);
        for(int i=0;i<labels.length;i++) {
            Track t=snapshot.get(i);labels[i]=t.title+" · "+Lang.artist(t.artist);selected[i]=items.contains(t.uri);
        }
        new AlertDialog.Builder(this).setTitle(Lang.t("编辑「")+key+Lang.t("」"))
                .setMultiChoiceItems(labels,selected,(d,i,checked)->selected[i]=checked)
                .setNegativeButton(Lang.t("取消"),null).setPositiveButton(Lang.t("完成"),(d,j)->{
                    io.execute(()->{
                        for(int i=0;i<selected.length;i++){
                            Track t=snapshot.get(i);
                            if(selected[i]!=items.contains(t.uri)){
                                if(selected[i])store.add(key,t);else store.remove(key,t);
                            }
                        }
                        handler.post(()->{if(!destroyed)show();});
                    });
                }).show();
    }
    void toggleLike(Track t){
        if(t.isCloud()){cloud.toggleLike(t);return;}
        if(store.contains(FAVORITES,t))store.remove(FAVORITES,t);else store.add(FAVORITES,t);
        if(now!=null)now.refresh();
        if(FAVORITES.equals(bucket)||store.rule(bucket)!=null)showPreservingScroll();
    }
    boolean canRemoveTrack(){return !bucket.isEmpty() && now==null && store.rule(bucket)==null;}
    void removeFromList(Track t){
        store.remove(canRemoveTrack()?bucket:FILES,t);merge();showPreservingScroll();toast(Lang.t("已移除记录，原文件保留"));
    }
    void addToLocalList(Track t){
        List<String> keys=new ArrayList<>();keys.add(Lang.t("＋  新建歌单"));
        for(String k:store.lists().keySet())if(store.rule(k)==null)keys.add(k);
        choose(Lang.t("添加到歌单"),keys.toArray(new String[0]),at->{
            if(at==0)makeList(t);
            else{store.add(keys.get(at),t);toast(Lang.t("已添加至「")+keys.get(at)+Lang.t("」"));showPreservingScroll();}
        });
    }
    void songOptions(Track t){
        if(t.isCloud()){cloud.songOptions(t);return;}
        boolean liked=store.contains(FAVORITES,t);
        List<String> names=new ArrayList<>(Arrays.asList(liked?Lang.t("取消喜欢"):Lang.t("加入我喜欢"),Lang.t("下一首播放"),Lang.t("添加到队列"),Lang.t("添加到歌单"),Lang.t("歌曲信息"),Lang.t("编辑标签"),Lang.t("匹配云端歌词"),Lang.t("音频与播放")));
        if(canRemoveTrack())names.add(HISTORY.equals(bucket)?Lang.t("移除播放记录"):Lang.t("从列表移除"));
        else if(store.contains(FILES,t))names.add(Lang.t("移除手动添加的记录"));
        choose(t.title,names.toArray(new String[0]),i->{
            switch(i){
                case 0:toggleLike(t);toast(liked?Lang.t("已取消喜欢"):Lang.t("已加入我喜欢"));break;
                case 1:if(ready()){player.insertNext(t);toast(Lang.t("已设为下一首"));}break;
                case 2:if(ready()){player.append(t);toast(Lang.t("已添加到队列"));}break;
                case 3:addToLocalList(t);break;
                case 4:tools.details(t);break;
                case 5:tools.edit(t);break;
                case 6:cloud.userSearchLyrics(t);break;
                case 7:AudioSettings.show(this);break;
                case 8:removeFromList(t);break;
            }
        });
    }
    void cloudLyricsChanged(Track t){if(now!=null&&(t==null||player!=null&&player.current()!=null&&player.current().uri.equals(t.uri)))now.invalidateLyrics();}
    void cloudChanged(){
        if(destroyed)return;
        if(now!=null)now.refresh();
        if(tab==CLOUD&&playlistId==0&&cloudQuery.isEmpty()&&(cloudMode==CloudMusic.LIKED||cloudMode==CloudMusic.ALBUMS||cloudMode==CloudMusic.ARTISTS))loadCloud();
        else if(adapter!=null)adapter.notifyDataSetChanged();
    }
    private void sortMenu(){
        new AlertDialog.Builder(this).setTitle(Lang.t("歌曲排序")).setSingleChoiceItems(Lang.labels(SORTS),sorting,(d,i)->{
            d.dismiss();sorting=i;prefs.edit().putInt("sort",i).apply();merge();show();
        }).show();
    }
    private int mergeId;
    private void merge(){
        int generation=++mergeId;
        int order=sorting;
        List<Track> source=new ArrayList<>(scanned);
        io.execute(()->{
            Map<String,Track> all=new LinkedHashMap<>();
            for(Track t:source)all.put(t.uri,t);
            for(Track t:store.tracks(FILES))all.put(t.uri,t);
            LocalLibrary.augment(this,all);
            ArrayList<Track> sorted=new ArrayList<>(all.values());
            Collator language=Collator.getInstance(Locale.CHINA);
            Collections.sort(sorted,(a,b)->{
                int c=order==1?language.compare(a.artist,b.artist):order==2?language.compare(a.album,b.album):
                        order==3?(b.duration==a.duration?0:b.duration>a.duration?1:-1):0;
                return c!=0?c:language.compare(a.title,b.title);
            });
            handler.post(()->{
                if(destroyed||generation!=mergeId)return;
                local.clear();local.addAll(sorted);
                if(tab==LOCAL||tab==COLLECTION||tab==MINE)showPreservingScroll();
            });
        });
    }
    private String permission(){
        return Build.VERSION.SDK_INT>=33?Manifest.permission.READ_MEDIA_AUDIO:Manifest.permission.READ_EXTERNAL_STORAGE;
    }
    private boolean hasRead(){
        return Build.VERSION.SDK_INT<23||checkSelfPermission(permission())==PackageManager.PERMISSION_GRANTED;
    }
    private void requestScan(){
        if(busy)return;
        if(Build.VERSION.SDK_INT>=23 && !hasRead())requestPermissions(new String[]{permission()},READ_MUSIC);
        else scan(true);
    }
    @Override public void onRequestPermissionsResult(int request,String[] names,int[] results) {
        if(request==AudioSettings.VISUALIZER_PERMISSION){
            AudioSettings.permissionResult(this,results.length>0&&results[0]==PackageManager.PERMISSION_GRANTED);return;
        }
        if(request!=READ_MUSIC)return;
        if(hasRead())scan(true);
        else confirm(Lang.t("无法扫描音乐"),Lang.t("扫描需要读取音频权限。也可以用文件选择器单独添加。"),Lang.t("选择文件"),()->pick(false));
    }
    private void scan(boolean report){
        if(busy)return;
        busy=true;
        if(report && tab==LOCAL)show();
        io.execute(()->{
            try{
                List<Track> result=LocalLibrary.scan(this);
                handler.post(()->{
                    if(destroyed)return;
                    busy=false;scanned.clear();scanned.addAll(result);merge();
                    prefs.edit().putBoolean("scanned",true).apply();
                    if(report){
                        if(tab==LOCAL){group=null;filter="";bucket="";}
                        toast(result.isEmpty()?Lang.t("系统媒体库中未发现音乐，可以手动添加"):Lang.t("扫描到 ")+result.size()+Lang.t(" 首歌曲"));
                    }
                    if(tab==LOCAL||tab==COLLECTION||tab==MINE)showPreservingScroll();
                });
            }catch(Exception ex){handler.post(()->{if(!destroyed){busy=false;toast(Lang.t("无法读取音乐，请检查权限或选择文件"));show();}});}
        });
    }
    void pickLyrics(){
        if(player==null||player.current()==null)return;
        lyricTarget=player.current().uri;pick(true);
    }
    private void pick(boolean lyric){
        if(Build.VERSION.SDK_INT<19){LegacyPicker.show(this,lyric);return;}
        boolean document=Build.VERSION.SDK_INT>=19;
        Intent i=new Intent(document?Intent.ACTION_OPEN_DOCUMENT:Intent.ACTION_GET_CONTENT)
                .setType(lyric?"*/*":"audio/*").addCategory(Intent.CATEGORY_OPENABLE)
                .putExtra(Intent.EXTRA_LOCAL_ONLY,true).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        if(document){
            i.addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            if(!lyric)i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
        }
        int code=lyric?PICK_LYRICS:PICK_AUDIO;
        try {startActivityForResult(i,code);}
        catch(ActivityNotFoundException ex){
            i.setAction(Intent.ACTION_GET_CONTENT).setFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try {startActivityForResult(i,code);}
            catch(ActivityNotFoundException missing){toast(Lang.t("系统没有可用的文件管理器"));}
        }
    }
    void legacyChosen(boolean lyric,Uri uri){
        receive(lyric?PICK_LYRICS:PICK_AUDIO,new Intent().setData(uri));
    }
    @Override protected void onActivityResult(int request,int status,Intent data){
        super.onActivityResult(request,status,data);
        if(tools.result(request,status,data)||lists.result(request,status,data))return;
        if(status!=RESULT_OK||data==null||(request!=PICK_AUDIO&&request!=PICK_LYRICS))return;
        receive(request,data);
    }
    private void receive(int request,Intent data){
        Set<Uri> links=new LinkedHashSet<>();
        if(data.getData()!=null)links.add(data.getData());
        ClipData items=data.getClipData();
        if(items!=null)for(int i=0;i<items.getItemCount();i++)links.add(items.getItemAt(i).getUri());
        for(Iterator<Uri> it=links.iterator();it.hasNext();){
            Uri uri=it.next();if(!LocalLibrary.isLocal(uri)){it.remove();continue;}
            if(Build.VERSION.SDK_INT>=19 && "content".equals(uri.getScheme())
                    && (data.getFlags()&Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)!=0){
                try{getContentResolver().takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);}
                catch(SecurityException ignored){ /* Some document providers only grant temporary access. */ }
            }
        }
        if(links.isEmpty()){toast(Lang.t("请选择本机文件"));return;}
        if(request==PICK_LYRICS){
            final String target=lyricTarget;
            Uri uri=links.iterator().next();
            io.execute(()->{
                try{
                    Lyrics parsed=Lyrics.read(this,uri);
                    if(parsed.size()==0)throw new IOException();
                    Lyrics.clearOverride(this,target);store.link(target,uri.toString());
                    handler.post(()->{if(!destroyed){toast(Lang.t("歌词已关联"));if(now!=null)now.invalidateLyrics();}});
                }catch(Exception e){handler.post(()->toast(Lang.t("无法读取歌词，请选择 LRC 或 TXT 文件")));}
            });return;
        }
        if(links.size()>1)toast(Lang.t("正在添加文件…"));
        io.execute(()->{
            int success=0;
            for(Uri uri:links){
                if(Thread.currentThread().isInterrupted())return;
                try{store.add(FILES,LocalLibrary.importTrack(this,uri));success++;}
                catch(Exception ignored){}
            }
            int count=success;
            handler.post(()->{
                if(destroyed)return;
                merge();switchTab(LOCAL);
                toast(count==0?Lang.t("未能读取音频，请检查格式或权限"):Lang.t("已添加 ")+count+Lang.t(" 首歌曲")+(count<links.size()?Lang.t("，部分文件读取失败"):""));
            });
        });
    }

    void importCloudId(){
        prompt(Lang.t("打开网易云歌单"),Lang.t("输入歌单 ID 或分享链接"),"",Lang.t("打开"),value->{
            java.util.regex.Matcher m=java.util.regex.Pattern.compile("(?:^|[?&]id=|/playlist/)([0-9]{1,18})(?:\\D|$)").matcher(value);
            if(!m.find()){toast(Lang.t("请填写数字 ID 或包含 id 的歌单链接"));return;}
            long id=Long.parseLong(m.group(1));
            if(id==0){toast(Lang.t("歌单 ID 无效"));return;}
            openPlaylist(id,Lang.t("歌单 · ")+id);
        });
    }

    private int page;
    private boolean hasMore;
    private QrLogin qrDialog;
    private AccountLogin passwordPrompt;
    void passwordLogin(Runnable success){
        if(!destroyed && !isFinishing())passwordPrompt=new AccountLogin(this,success);
    }
    void account(){
        if(CloudMusic.isRestoring()){toast(Lang.t("正在恢复登录状态"));return;}
        if(!CloudMusic.signed()){login(null);return;}
        CloudSession.Profile u=CloudMusic.currentUser();
        choose(u==null?Lang.t("网易云音乐"):u.nickname,new String[]{Lang.t("我的歌单"),Lang.t("喜欢的音乐"),Lang.t("每日推荐"),Lang.t("云端最近播放"),Lang.t("播放音质"),Lang.t("退出登录")},i->{
            if(i<=3){cloudCategory(new int[]{CloudMusic.PERSONAL,CloudMusic.LIKED,CloudMusic.DAILY,CloudMusic.RECENT}[i]);}
            else if(i==4)quality();
            else confirm(Lang.t("退出网易云音乐？"),Lang.t("将清除本机登录信息并停止当前云端播放。本地歌单和播放记录会保留。"),Lang.t("退出登录"),this::logout);
        });
    }
    private void logout(){
        CloudMusic.logout(this);
        if(player!=null&&player.current()!=null&&player.current().isCloud())player.stop();
        invalidateHome();switchTab(MINE);
    }
    void login(Runnable after){
        if(CloudMusic.isRestoring()){toast(Lang.t("正在恢复登录状态，请稍后重试"));return;}
        if(CloudMusic.signed()){if(after!=null)after.run();return;}
        if(qrDialog!=null)qrDialog.close();
        qrDialog=new QrLogin(this,()->{
            toast(Lang.t("已登录 · ")+CloudMusic.currentUser().nickname);
            invalidateHome();
            if(after!=null){
                int last=requestId;after.run();
                if(tab==CLOUD&&last==requestId)loadCloud();
                else if(tab==MINE||tab==ROAM)showPreservingScroll();
                else if(tab==HOME)refreshHome();
            }else if(tab==CLOUD)loadCloud();
            else {showPreservingScroll();ensurePage();}
        });
    }
    void quality(){
        new AlertDialog.Builder(this).setTitle(Lang.t("云端播放音质"))
            .setSingleChoiceItems(Lang.labels(CloudMusic.QUALITY),prefs.getInt("quality",2),(d,i)->{
                d.dismiss();prefs.edit().putInt("quality",i).apply();
                if(player!=null)player.reloadQuality();
                toast(Lang.t("已切换音质，实际音质取决于账号权限和设备解码能力"));
            }).setNegativeButton(Lang.t("取消"),null).show();
    }
    void cloudCategory(int mode){
        if(mode>=CloudMusic.PERSONAL&&!CloudMusic.signed()){
            login(()->visit(mode,0,"",""));return;
        }
        visit(mode,0,"","");
    }
    private void loadCloud(){
        int ticket=++requestId;
        cloudData=null;cloudError=null;cloudLoading=true;hasMore=false;show();
        if(CloudMusic.isRestoring()){
            handler.postDelayed(()->{
                if(destroyed||ticket!=requestId)return;
                if(tab==CLOUD)loadCloud();else cloudLoading=false;
            },250);
            return;
        }
        final int selected=cloudMode;final long id=playlistId;final String q=cloudQuery;final int pageNumber=page;
        final boolean authenticated=CloudMusic.signed();
        web.execute(()->{
            try{
                if(authenticated){
                    if(CloudMusic.currentUser()==null)CloudMusic.profile();
                    CloudMusic.Page result=CloudMusic.browse(selected,id,q,pageNumber);
                    handler.post(()->completeCloud(ticket,result.rows,null,result.more));
                }else{
                    if(selected>=CloudMusic.PERSONAL&&id==0&&q.isEmpty()){
                        handler.post(()->completeCloud(ticket,Collections.emptyList(),Lang.t("请登录网易云音乐查看个人曲库"),false));return;
                    }
                    List<CloudCatalog.Item> data=id>0?CloudCatalog.playlist(id):!q.isEmpty()?CloudCatalog.search(q):
                            selected==1?CloudCatalog.charts():CloudCatalog.discover();
                    handler.post(()->completeCloud(ticket,data,null,false));
                }
            }catch(CloudSession.AuthException invalid){
                handler.post(()->{
                    if(destroyed||ticket!=requestId)return;
                    CloudMusic.logout(this);invalidateHome();
                    completeCloud(ticket,Collections.emptyList(),Lang.t("登录已过期，请重新扫码"),false);
                });
            }catch(Exception e){
                String message=(e instanceof javax.net.ssl.SSLException)?
                        Lang.t("此设备无法建立安全连接，请检查日期或系统证书。"):
                        Lang.t("请检查网络或账号权限。也可以继续播放本地音乐。");
                handler.post(()->completeCloud(ticket,Collections.emptyList(),message,false));
            }
        });
    }
    private void completeCloud(int ticket,List<CloudCatalog.Item> data,String error,boolean more){
        if(destroyed||ticket!=requestId)return;
        cloudLoading=false;cloudData=data;cloudError=error;hasMore=more;
        if(cloudIndex>=0){restoreIndex=cloudIndex;restoreTop=cloudTop;cloudIndex=-1;}
        if(tab==CLOUD)show();
    }
    private void cloudPage(LinearLayout head){
        boolean signed=CloudMusic.signed();
        if(!signed&&(!cloudQuery.isEmpty()||playlistId!=0)){
            TextView note=words(Lang.t("登录网易云音乐后即可在应用内播放"),13,SUB);
            pad(note,0,8);put(head,note,FILL,AUTO);note.setOnClickListener(v->account());
        }
        if(cloudLoading){empty(head,Lang.t("正在加载…"),"",null,null);return;}
        if(cloudError!=null){
            boolean auth=cloudError.contains("登录")||cloudError.toLowerCase(Locale.ROOT).contains("sign in")||cloudError.startsWith("Session expired");
            empty(head,auth?Lang.t("需要登录"):Lang.t("云音乐暂时不可用"),cloudError,auth?Lang.t("扫码登录"):Lang.t("重试"),v->{if(auth)login(null);else loadCloud();});
            return;
        }
        if(signed&&cloudData!=null&&!cloudData.isEmpty()&&cloudData.get(0).song!=null){
            put(head,button(Lang.t("筛选、排序与随机播放"),PANEL,ACCENT,v->cloud.playlistOptions(cloudMode,playlistId,cloudQuery,cloudData)),FILL,44);
            gap(head,6);
        }
        if(page>0||hasMore){
            LinearLayout pager=put(head,box(false),FILL,48);
            if(page>0)put(pager,button(Lang.t("上一页"),PANEL,SUB,v->{page--;loadCloud();}),AUTO,38);
            TextView num=put(pager,text(Lang.t("第 ")+(page+1)+Lang.t(" 页"),13,HINT,false),0,FILL,1);num.setGravity(Gravity.CENTER);
            if(hasMore)put(pager,button(Lang.t("下一页"),PANEL,SUB,v->{page++;loadCloud();}),AUTO,38);
        }
        if(cloudData==null||cloudData.isEmpty())empty(head,Lang.t("暂时没有内容"),Lang.t("可以换个关键词搜索"),Lang.t("搜索"),v->search());
        else adapter.online.addAll(cloudData);
    }
    private void playCloud(List<CloudCatalog.Item> results,int at){
        cloud.play(results,at,cloudMode,playlistId,cloudQuery,page);
    }
    void openUrl(String url){
        try {startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}
        catch(ActivityNotFoundException e){toast(Lang.t("请先安装浏览器或相应的应用"));}
    }
    private void openCloud(String type,long id){
        Intent target=new Intent(Intent.ACTION_VIEW,Uri.parse("orpheus://"+type+"/"+id));
        target.setPackage("com.netease.cloudmusic");
        try{startActivity(target);}
        catch(ActivityNotFoundException|SecurityException e){openUrl("https://music.163.com/"+type+"?id="+id);}
    }
    private class SongRow {
        final LinearLayout line;
        final ImageView image,action;
        final TextView title,subtitle;
        SongRow(){
            line=box(false);
            line.setPadding(dp(16),dp(9),dp(6),dp(9));
            image=put(line,new Cover(MainActivity.this,dp(10)),48,48);
            gap(line,12);
            LinearLayout stack=put(line,box(true),0,AUTO,1);
            title=put(stack,text("",16,INK,false),FILL,AUTO);gap(stack,3);
            subtitle=put(stack,text("",13,SUB,false),FILL,AUTO);
            action=put(line,icon("more",22,SUB,Lang.t("歌曲选项"),null),48,48);
            action.setFocusable(false);line.setTag(this);
        }
    }
    private class MusicAdapter extends BaseAdapter{
        final List<CloudCatalog.Item> online=new ArrayList<>();
        final List<Track> songs=new ArrayList<>();
        @Override public int getCount(){return songs.size()+online.size();}
        @Override public Object getItem(int n){return online.isEmpty()?songs.get(n):online.get(n);}
        @Override public long getItemId(int n){return n;}
        void click(int n){
            if(n<0||n>=getCount())return;
            if(online.isEmpty()){play(n);return;}
            CloudCatalog.Item s=online.get(n);
            if(cloud.openEntity(s))return;
            if(s.playlist)openPlaylist(s.id,s.title);
            else playCloud(online,n);
        }
        @Override public View getView(int n, View recycled, ViewGroup parent){
            SongRow row=recycled==null?new SongRow():(SongRow)recycled.getTag();
            if(online.isEmpty()){
                Track s=songs.get(n);
                boolean current=player!=null && player.current()!=null && s.uri.equals(player.current().uri);
                row.title.setText(s.title);row.title.setTextColor(current?ACCENT:INK);
                row.subtitle.setText(Lang.artist(s.artist)+(s.duration>0?"  ·  "+clock(s.duration):""));
                row.image.setImageDrawable(new Sleeve(false,dp(10),s.title.hashCode()));
                covers.load(row.image,s,dp(56));
                row.action.setImageDrawable(new Art("more",SUB));
                row.action.setBackground(touch(0,24));
                row.action.setContentDescription(s.title+Lang.t(" 的选项"));row.action.setOnClickListener(v->songOptions(s));
            }else{
                CloudCatalog.Item s=online.get(n);
                row.title.setText(s.title);row.title.setTextColor(INK);
                row.subtitle.setText(s.subtitle.isEmpty()?Lang.t("网易云音乐"):s.subtitle);
                row.image.setImageDrawable(new Sleeve(false,dp(10),n));covers.load(row.image,s,dp(56));
                row.action.setImageDrawable(new Art(s.song==null?"right":"more",HINT));
                row.action.setContentDescription(s.kind==CloudCatalog.ALBUM?Lang.t("查看专辑"):s.kind==CloudCatalog.ARTIST?Lang.t("查看歌手"):s.playlist?Lang.t("查看歌单"):Lang.t("歌曲选项"));
                row.action.setOnClickListener(v->{if(s.song==null)click(n);else songOptions(s.song);});
            }
            return row.line;
        }
    }
    private boolean ready(){
        if(player!=null)return true;
        toast(Lang.t("播放器正在初始化，请稍后重试"));return false;
    }
    private void play(int at){
        if(!ready() || at<0 || at>=adapter.songs.size())return;
        ArrayList<Track> selected=new ArrayList<>(adapter.songs);
        if(selected.get(at).isCloud())login(()->{if(ready())player.play(selected,at);});
        else player.play(selected,at);
    }
    private void buildMini(){
        mini.setBackgroundColor(PANEL);mini.setPadding(dp(16),0,dp(6),0);
        mini.setOnClickListener(v->showNow());
        miniArt=put(mini,new Cover(this,dp(9)),42,42);gap(mini,12);
        LinearLayout stack=put(mini,box(true),0,AUTO,1);
        miniTitle=put(stack,text("",15,INK,true),FILL,AUTO);
        miniSubtitle=put(stack,text("",12,SUB,false),FILL,AUTO);
        miniPlay=put(mini,icon("play",26,ACCENT,Lang.t("播放"),v->{if(ready()){if(player.current()!=null && player.current().isCloud() && !player.isPlaying())login(()->player.toggle());else player.toggle();}}),48,48);
        put(mini,icon("next",22,INK,Lang.t("下一首"),v->{if(ready())player.next();}),48,48);
        put(mini,icon("lists",22,INK,Lang.t("播放队列"),v->showQueue()),48,48);
        mini.setVisibility(View.GONE);
    }
    void showNow(){
        if(now!=null || player==null || player.current()==null)return;
        pendingNow=false;base.setVisibility(View.GONE);
        now=new NowPlaying(this);put(root,now.root,FILL,FILL);
        now.tick();
    }
    private void hideNow(){
        pendingNow=false;
        if(now!=null){
            root.removeView(now.root);now=null;base.setVisibility(View.VISIBLE);
        }
    }
    @Override public void onPlayerChanged(){
        if(destroyed||player==null)return;
        Track current=player.current();
        String nextUri=current!=null&&current.isCloud()?current.uri:null;
        if(!android.text.TextUtils.equals(radioUri,nextUri)){
            radioUri=nextUri;if(tab==ROAM)showPreservingScroll();
        }
        if(queueAdapter!=null)queueAdapter.notifyDataSetChanged();
        if(current==null){
            mini.setVisibility(View.GONE);miniUri=null;
            if(now!=null)hideNow();
            if(queueDialog!=null)queueDialog.dismiss();
        }else{
            mini.setVisibility(View.VISIBLE);
            Track shown=LocalLibrary.display(this,current);
            miniTitle.setText(shown.title);
            miniSubtitle.setText(player.isPreparing()?Lang.t("正在载入…"):Lang.artist(shown.artist));
            if(!current.uri.equals(miniUri)){
                miniUri=current.uri;
                miniArt.setImageDrawable(new Sleeve(false,dp(9),current.title.hashCode()));
                covers.load(miniArt,current,dp(56));
            }
            miniPlay.setImageDrawable(new Art(player.isPlaying()?"pause":"play",ACCENT));
            miniPlay.setContentDescription(player.isPlaying()?Lang.t("暂停"):Lang.t("播放"));
            if(pendingNow)showNow();else if(now!=null)now.refresh();
        }
        if(adapter!=null && tab!=CLOUD)adapter.notifyDataSetChanged();
    }
    @Override public void onPlayerError(String message){toast(message);}
    void showQueue(){
        if(!ready() || player.queue().isEmpty())return;
        ListView queue=list();
        queueAdapter=new BaseAdapter(){
            @Override public int getCount(){return player==null?0:player.queue().size();}
            @Override public Object getItem(int i){return player.queue().get(i);}
            @Override public long getItemId(int i){return i;}
            @Override public View getView(int n,View old,ViewGroup parent){
                Track t=player.queue().get(n);
                LinearLayout l=box(false);l.setPadding(dp(18),dp(4),dp(8),dp(4));
                boolean current=player.index()==n;
                put(l,text("≡ "+(n+1),14,current?ACCENT:HINT,false),44,48);
                LinearLayout info=put(l,box(true),0,AUTO,1);
                put(info,text(t.title,15,current?ACCENT:INK,current),FILL,AUTO);
                put(info,text(Lang.artist(t.artist),12,SUB,false),FILL,AUTO);
                ImageView remove=put(l,icon("close",18,SUB,Lang.t("移出队列"),v->{
                    if(player!=null && n<getCount())player.removeAt(n);
                }),48,48);
                remove.setFocusable(false);return l;
            }
        };
        queue.setAdapter(queueAdapter);
        new DragRows(queue,(from,to)->{if(player!=null)player.move(from,to);});
        queue.setOnItemClickListener((l,v,i,id)->{if(player!=null)player.playAt(i);});
        queue.setSelection(Math.max(0,player.index()-2));
        queueDialog=new AlertDialog.Builder(this).setTitle(Lang.t("播放队列")).setView(queue)
                .setNegativeButton(Lang.t("存为歌单"),(d,i)->{if(player!=null)lists.create(player.queue());})
                .setPositiveButton(Lang.t("完成"),null).setNeutralButton(Lang.t("清空队列"),(d,i)->
                    confirm(Lang.t("清空队列？"),Lang.t("将停止播放并清空当前队列。"),Lang.t("清空"),()->{if(player!=null)player.clear();})).create();
        queueDialog.setOnDismissListener(d->{queueDialog=null;queueAdapter=null;});
        queueDialog.show();
    }
}
