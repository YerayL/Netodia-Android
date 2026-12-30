// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import android.graphics.Typeface;
import android.os.Build;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.util.Calendar;
import java.util.List;
import static io.github.netodia.Art.*;
import static io.github.netodia.Ui.*;
import static io.github.netodia.BrowseTrail.*;
import static io.github.netodia.CloudMusic.*;
import static io.github.netodia.Lang.local;
import static io.github.netodia.Lang.t;

/** The four primary destinations. Lists and search results open one level deeper. */
final class Hubs {
    private final MainActivity a;
    private final boolean compact;
    Hubs(MainActivity activity){
        a=activity;compact=a.height()<500||a.width()<342;
    }
    static String title(int tab){
        switch(tab){
            case ROAM:return local("漫游","Radio");
            case LOCAL:return local("本地","Local");
            case MINE:return local("我的","Me");
            default:return local("首页","Home");
        }
    }
    private void bind(View v,String label,View.OnClickListener action){
        v.setFocusable(true);v.setContentDescription(label);v.setOnClickListener(action);
    }
    private ImageView glyph(LinearLayout row,String name,int tint,int size){
        ImageView v=a.put(row,new ImageView(a),size,size);v.setImageDrawable(new Art(name,tint));return v;
    }
    void navigation(LinearLayout tabs,int selected){
        tabs.removeAllViews();
        String[] icons={"home","radio","lib","user"};
        for(int i=HOME;i<=MINE;i++){
            final int page=i;
            boolean active=selected==i;
            LinearLayout cell=a.put(tabs,a.box(true),0,FILL,1);
            cell.setGravity(Gravity.CENTER);cell.setSelected(active);cell.setBackground(a.touch(0,12));
            int tint=active?ACCENT:SUB;
            glyph(cell,icons[i],tint,compact?21:23);
            a.gap(cell,3);a.put(cell,a.text(title(i),12,tint,active),AUTO,AUTO);
            bind(cell,title(i),v->a.switchTab(page));
        }
    }
    void homeBar(LinearLayout bar){
        a.gap(bar,5);
        ImageView logo=a.put(bar,new ImageView(a),31,31);logo.setImageResource(R.drawable.netodia);
        a.gap(bar,10);
        LinearLayout search=a.put(bar,a.box(false),0,compact?38:42,1);
        a.pad(search,13,0);search.setBackground(a.touch(PANEL,23));
        glyph(search,"search",SUB,18);a.gap(search,8);
        a.put(search,a.text(local("搜索歌曲、歌手","Search songs or artists"),14,SUB,false),0,FILL,1);
        bind(search,t("搜索网易云音乐"),v->a.search());
        a.gap(bar,3);
        a.put(bar,a.icon("wave",21,INK,t("音频与播放"),v->AudioSettings.show(a)),48,48);
    }
    private void banner(LinearLayout parent,boolean radio){
        int h=radio?(compact?104:Math.min(238,Math.round(a.width()*.5f))):(compact?104:Math.min(178,Math.round(a.width()*.39f)));
        LinearLayout hero=a.put(parent,a.box(true),FILL,h);
        hero.setGravity(Gravity.CENTER_VERTICAL);
        a.pad(hero,compact?16:21,0);
        if(Build.VERSION.SDK_INT<18)hero.setLayerType(View.LAYER_TYPE_SOFTWARE,null);
        hero.setBackground(new Horizon(radio,a.dp(18)));
        Calendar today=Calendar.getInstance();
        String day=local((today.get(Calendar.MONTH)+1)+" 月 "+today.get(Calendar.DAY_OF_MONTH)+" 日",
                new java.text.SimpleDateFormat("MMM d",java.util.Locale.ENGLISH).format(today.getTime()));
        TextView eyebrow=a.put(hero,a.text(radio?"NETODIA  FM":day,compact?12:13,0xfff4e8ff,true),AUTO,AUTO);
        a.symbol(eyebrow,radio?"radio":"calendar",0xfff9edff,15);
        a.gap(hero,compact?3:5);
        String name=t(CATEGORIES[radio?FM:DAILY]);
        a.put(hero,a.text(name,compact?20:25,0xffffffff,true),AUTO,AUTO);
        a.gap(hero,compact?7:13);
        String action=radio?local("开始漫游","Play radio"):local("查看今日推荐","Open daily mix");
        TextView label=a.put(hero,a.text(action,13,0xff312642,true),AUTO,compact?29:34);
        a.pad(label,13,0);label.setBackground(a.round(0xfffaf3ff,20));a.symbol(label,radio?"play":"lists",0xff392750,15);
        bind(hero,name,v->{if(radio)a.cloud.startRadio(null,FM);else a.cloudCategory(DAILY);});
        hero.setOnFocusChangeListener((v,on)->v.setAlpha(on?.88f:1));
    }
    private LinearLayout shortcuts(LinearLayout parent){
        a.gap(parent,compact?7:13);
        return a.put(parent,a.box(false),FILL,compact?68:82);
    }
    private void shortcut(LinearLayout parent,String key,String label,int color,View.OnClickListener go){
        LinearLayout cell=a.put(parent,a.box(true),0,FILL,1);cell.setGravity(Gravity.CENTER);
        cell.setBackground(a.touch(0,12));
        int size=compact?36:43;
        ImageView mark=glyph(cell,key,color,size);a.pad(mark,compact?8:10,compact?8:10);
        mark.setBackground(a.round(blend(BG,color,14),size));
        a.gap(cell,5);
        TextView name=a.put(cell,a.text(label,compact?12:13,INK,false),FILL,AUTO);
        name.setGravity(Gravity.CENTER);
        bind(cell,label,go);
    }
    private LinearLayout heading(LinearLayout parent,String title){
        LinearLayout heading=a.put(parent,a.box(false),FILL,compact?44:52);
        a.put(heading,a.text(title,18,INK,true),0,FILL,1);return heading;
    }
    private void row(LinearLayout parent,String icon,int color,String name,String note,View.OnClickListener go){
        LinearLayout row=a.put(parent,a.box(false),FILL,compact?48:57);
        row.setBackground(a.touch(0,12));a.pad(row,6,0);
        glyph(row,icon,color,22);a.gap(row,12);
        a.put(row,a.text(name,15,INK,false),0,FILL,1);
        if(note!=null){a.put(row,a.text(note,13,HINT,false),AUTO,FILL);a.gap(row,5);}
        glyph(row,"right",HINT,17);bind(row,name,go);
    }
    private LinearLayout group(LinearLayout parent){
        LinearLayout block=a.put(parent,a.box(true),FILL,AUTO);
        a.pad(block,9,3);block.setBackground(a.round(PANEL,16));return block;
    }
    void home(LinearLayout parent,List<CloudCatalog.Item> data,boolean loading,String failure){
        banner(parent,false);
        LinearLayout links=shortcuts(parent);
        shortcut(links,"chart",t("排行榜"),ROSE,v->a.cloudCategory(1));
        shortcut(links,"lists",local("歌单广场","Playlists"),ACCENT,v->a.cloudCategory(0));
        shortcut(links,"radar",t("私人雷达"),AQUA,v->a.cloudCategory(RADAR));
        shortcut(links,"link",local("歌单 ID","Open ID"),ACCENT,v->a.importCloudId());
        LinearLayout section=heading(parent,t(CATEGORIES[0]));
        a.put(section,a.icon("refresh",18,SUB,t("刷新"),v->a.refreshHome()),44,44);
        if(data!=null&&!data.isEmpty()){
            int columns=a.width()>=640?5:a.width()<285?2:3;
            int count=Math.min(data.size(),columns*2);
            for(int i=0;i<count;i+=columns){
                LinearLayout grid=a.put(parent,a.box(false),FILL,AUTO);grid.setGravity(Gravity.TOP);
                for(int j=0;j<columns;j++){
                    if(j>0)a.gap(grid,10);
                    if(i+j>=count){a.spacer(grid);continue;}
                    coverTile(grid,data.get(i+j));
                }
                a.gap(parent,12);
            }
            a.put(parent,a.button(local("更多推荐歌单","More playlists"),PANEL,ACCENT,v->a.cloudCategory(0)),FILL,44);
        }else if(loading){
            LinearLayout wait=a.put(parent,a.box(false),FILL,56);wait.setGravity(Gravity.CENTER);
            a.put(wait,new ProgressBar(a),22,22);a.gap(wait,12);
            a.put(wait,a.text(t("正在加载…"),14,SUB,false),AUTO,AUTO);
        }else{
            LinearLayout fallback=group(parent);
            a.gap(fallback,8);
            a.put(fallback,a.words(failure==null?t("暂时没有内容"):failure,13,SUB),FILL,AUTO);
            a.gap(fallback,4);
            LinearLayout choices=a.put(fallback,a.box(false),FILL,44);
            a.put(choices,a.button(t("重试"),0,ACCENT,v->a.refreshHome()),0,FILL,1);
            a.put(choices,a.button(t("本地音乐"),0,AQUA,v->a.switchTab(LOCAL)),0,FILL,1);
        }
        a.gap(parent,14);
    }
    private void coverTile(LinearLayout grid,CloudCatalog.Item item){
        LinearLayout cell=a.put(grid,a.box(true),0,AUTO,1);cell.setBackground(a.touch(0,10));
        Cover cover=a.put(cell,new Cover(a,a.dp(11)){
            @Override protected void onMeasure(int width,int height){
                int side=MeasureSpec.getSize(width);setMeasuredDimension(side,side);
            }
        },FILL,AUTO);
        cover.setImageDrawable(new Sleeve(false,a.dp(11),(int)item.id));
        a.covers.load(cover,item,a.dp(134));a.gap(cell,5);
        TextView title=a.put(cell,a.text(item.title,13,INK,false),FILL,AUTO);
        title.setSingleLine(false);title.setMaxLines(2);title.setEllipsize(TextUtils.TruncateAt.END);
        title.setGravity(Gravity.START);
        bind(cell,item.title,v->a.openPlaylist(item.id,item.title));
    }
    void roam(LinearLayout parent){
        banner(parent,true);
        a.gap(parent,compact?2:8);
        LinearLayout section=heading(parent,local("更多听法","More ways to listen"));
        if(compact)section.getLayoutParams().height=a.dp(36);
        LinearLayout block=group(parent);
        row(block,"radio",ACCENT,local("漫游选曲","Radio tracks"),null,v->a.cloudCategory(FM));
        row(block,"heart",ROSE,t("心动模式"),null,v->a.cloudCategory(HEART));
        row(block,"radar",AQUA,t("私人雷达"),null,v->a.cloudCategory(RADAR));
        Track active=a.player==null?null:a.player.current();
        if(active!=null&&active.isCloud()){
            heading(parent,local("根据当前歌曲","Based on this track"));
            LinearLayout similar=group(parent);
            row(similar,"wave",ACCENT,active.title,local("相似歌曲","Similar"),v->a.cloud.startRadio(active,SIMILAR));
        }
        a.gap(parent,14);
    }
    void me(LinearLayout parent){
        CloudSession.Profile profile=currentUser();
        LinearLayout account=a.put(parent,a.box(false),FILL,compact?60:76);
        account.setBackground(a.touch(0,14));
        int side=compact?46:56;
        Cover pic=a.put(account,new Cover(a,a.dp(side)),side,side);
        pic.setImageDrawable(new Art("user",ACCENT));pic.setBackground(a.round(PANEL,side));a.pad(pic,11,11);
        if(profile!=null&&!profile.avatar.isEmpty()){
            a.pad(pic,0,0);a.covers.load(pic,new CloudCatalog.Item(profile.userId,profile.nickname,"",profile.avatar,true),a.dp(side));
        }
        a.gap(account,12);
        LinearLayout words=a.put(account,a.box(true),0,AUTO,1);
        String name=profile!=null?profile.nickname:isRestoring()?t("正在恢复登录状态"):signed()?t("网易云音乐"):t("登录网易云音乐");
        a.put(words,a.text(name,compact?17:19,INK,true),FILL,AUTO);a.gap(words,3);
        a.put(words,a.text(signed()?t("账号管理"):local("扫码、手机号或邮箱登录","QR, phone or email"),13,SUB,false),FILL,AUTO);
        glyph(account,"right",SUB,19);bind(account,name,v->a.account());
        LinearLayout links=shortcuts(parent);
        shortcut(links,"liked",t("我喜欢"),ROSE,v->a.cloudCategory(LIKED));
        shortcut(links,"history",t("最近播放"),AQUA,v->a.cloudCategory(RECENT));
        shortcut(links,"chart",t("最常播放"),ACCENT,v->a.cloudCategory(MOST_PLAYED));
        shortcut(links,"headphones",local("播放音质","Quality"),AQUA,v->a.quality());
        LinearLayout songs=heading(parent,local("云端歌单","Cloud playlists"));
        TextView all=a.put(songs,a.button(local("全部","All"),0,ACCENT,v->a.cloudCategory(PERSONAL)),AUTO,FILL);
        a.pad(all,10,0);
        LinearLayout blocks=group(parent);
        row(blocks,"lists",ACCENT,local("我创建的歌单","Created playlists"),null,v->a.cloudCategory(CREATED));
        row(blocks,"star",ROSE,local("我收藏的歌单","Saved playlists"),null,v->a.cloudCategory(COLLECTED));
        a.gap(parent,6);
        heading(parent,local("我的收藏","Saved"));
        LinearLayout saved=group(parent);
        row(saved,"disc",AQUA,t("收藏专辑"),null,v->a.cloudCategory(ALBUMS));
        row(saved,"artist",ACCENT,t("收藏歌手"),null,v->a.cloudCategory(ARTISTS));
        a.gap(parent,6);
        heading(parent,local("这台设备","On this device"));
        LinearLayout device=group(parent);
        row(device,"lib",AQUA,t("本地音乐"),""+a.local.size(),v->a.switchTab(LOCAL));
        row(device,"lists",ACCENT,local("本机歌单","Local playlists"),""+a.store.lists().size(),v->a.openCollection());
        a.gap(parent,15);
    }
}
