// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.widget.*;
import android.view.*;
import java.io.*;
import java.util.*;
import org.json.*;
import static io.github.netodia.Art.*;
import static io.github.netodia.Ui.*;

final class PlaylistTools {
    final MainActivity a;
    final LibraryStore db;
    private String pending;
    private static final int IMPORT=841, EXPORT=842, IMAGE=843, REPORT=844;
    PlaylistTools(MainActivity a){this.a=a;db=a.store;}
    void save(Bundle b){b.putString("playlistFile",pending);}
    void restore(Bundle b){pending=b.getString("playlistFile");}
    List<Track> songs(String name){
        String rule=db.rule(name);
        if(rule==null)return LocalLibrary.overrides(a,db.tracks(name));
        return Mix.select(rule,a.local,db.tracks(LibraryStore.FAVORITES));
    }
    void smart(String name){
        boolean create=name==null;
        JSONObject spec;
        try{spec=create?new JSONObject():new JSONObject(db.rule(name));}catch(Exception e){return;}
        ScrollView scroll=new ScrollView(a);
        LinearLayout body=a.box(true);scroll.addView(body);a.pad(body,20,8);
        EditText title=new EditText(a);title.setSingleLine();title.setHint(Lang.t("歌单名称"));
        if(create)a.put(body,title,FILL,AUTO);
        a.put(body,a.words(Lang.t("匹配以下所有条件，留空则不限。曲库更新后自动重新筛选。"),13,SUB),FILL,AUTO);
        String[] keys={"artist","album","genre","folder","title","year","min","max"};
        String[] names={Lang.t("歌手"),Lang.t("专辑"),Lang.t("流派"),Lang.t("文件夹"),Lang.t("歌名"),Lang.t("年份"),Lang.t("最短秒数"),Lang.t("最长秒数")};
        EditText[] edits=new EditText[keys.length];
        for(int i=0;i<keys.length;i++){
            EditText field=edits[i]=a.put(body,new EditText(a),FILL,AUTO);
            field.setSingleLine();field.setHint(names[i]);field.setText(spec.optString(keys[i]));
            if(i>=5)field.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        }
        CheckBox liked=a.put(body,new CheckBox(a),FILL,AUTO);liked.setText(Lang.t("仅我喜欢的歌曲"));liked.setChecked(spec.optBoolean("liked"));
        AlertDialog d=new AlertDialog.Builder(a).setTitle(create?Lang.t("新建智能歌单"):name).setView(scroll)
                .setPositiveButton(Lang.t("保存"),null).setNegativeButton(Lang.t("取消"),null).show();
        d.getButton(-1).setOnClickListener(v->{
            try{
                String key=create?title.getText().toString().trim():name;
                for(int i=0;i<keys.length;i++)spec.put(keys[i],edits[i].getText().toString().trim());
                spec.put("liked",liked.isChecked());
                if(create&&!db.create(key)){title.setError(Lang.t("请换一个歌单名称"));return;}
                db.rule(key,spec.toString());d.dismiss();a.openList(key);
            }catch(JSONException ignored){}
        });
    }
    void menu(String name){
        boolean auto=db.rule(name)!=null;
        a.choose(name,new String[]{auto?Lang.t("编辑筛选条件"):Lang.t("添加歌曲"),Lang.t("重命名"),Lang.t("更换歌单封面"),Lang.t("重置封面"),
                Lang.t("导出 M3U8"),auto?Lang.t("另存为普通歌单"):Lang.t("拖动排序"),Lang.t("删除歌单")},i->{
            switch(i){
                case 0:if(auto)smart(name);else a.addToList(name);break;
                case 1:a.prompt(Lang.t("重命名"),Lang.t("歌单名称"),name,Lang.t("保存"),next->{
                    if(db.rename(name,next))a.openList(next);else a.toast(Lang.t("请换一个歌单名称"));
                });break;
                case 2:pending=name;pick(IMAGE);break;
                case 3:db.artwork(name,null);a.showPreservingScroll();break;
                case 4:pending=name;output(EXPORT,"Netodia.m3u8");break;
                case 5:if(auto)create(songs(name));else reorder(name);break;
                case 6:a.confirm(Lang.t("删除歌单？"),Lang.t("删除列表后仍会保留音频文件。"),Lang.t("删除"),()->{db.delete(name);a.openList("");});break;
            }
        });
    }
    void create(List<Track> tracks){
        ArrayList<Track> saved=new ArrayList<>(tracks);
        a.prompt(Lang.t("另存为普通歌单"),Lang.t("歌单名称"),"",Lang.t("保存"),name->{
            if(!db.create(name)){a.toast(Lang.t("请换一个歌单名称"));return;}
            db.replaceList(name,saved);a.openList(name);
        });
    }
    void reorder(String name){
        List<Track> items=songs(name);
        if(items.size()<2){a.toast(Lang.t("至少需要两首歌曲"));return;}
        ListView list=a.list();
        BaseAdapter rows=new BaseAdapter(){
            public int getCount(){return items.size();}
            public Object getItem(int i){return items.get(i);}
            public long getItemId(int i){return i;}
            public View getView(int i,View old,ViewGroup parent){
                LinearLayout row=a.box(false);
                a.put(row,a.button("≡",0,ACCENT,null),54,54);
                a.put(row,a.text(items.get(i).title,15,INK,false),0,54,1);
                return row;
            }
        };
        list.setAdapter(rows);
        new DragRows(list,(i,j)->{items.add(j,items.remove(i));rows.notifyDataSetChanged();});
        new AlertDialog.Builder(a).setTitle(Lang.t("拖动左侧手柄排序")).setView(list).setNegativeButton(Lang.t("取消"),null)
                .setPositiveButton(Lang.t("保存"),(d,i)->{db.replaceList(name,items);a.showPreservingScroll();}).show();
    }
    void read(){pick(IMPORT);}
    private void pick(int req){
        if(Build.VERSION.SDK_INT<19){LegacyPicker.extra(a,req==IMAGE);return;}
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType(req==IMAGE?"image/*":"*/*")
                .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_LOCAL_ONLY,true);
        try{a.startActivityForResult(i,req);}catch(ActivityNotFoundException ex){LegacyPicker.extra(a,req==IMAGE);}
    }
    void legacy(boolean image,Uri uri){process(image?IMAGE:IMPORT,uri);}
    void diagnostics(){output(REPORT,"Netodia.txt");}
    private void output(int req,String title){
        if(Build.VERSION.SDK_INT>=19){
            Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType(req==REPORT?"text/plain":"audio/x-mpegurl")
                    .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,title);
            try{a.startActivityForResult(i,req);return;}catch(ActivityNotFoundException ignored){}
        }
        process(req,null);
    }
    boolean result(int req,int status,Intent data){
        if(req<IMPORT||req>REPORT)return false;
        if(status==Activity.RESULT_OK&&data!=null&&data.getData()!=null&&"content".equals(data.getData().getScheme()))
            process(req,data.getData());
        return true;
    }
    private void process(int req,Uri uri){
        String key=pending;
        String report=req==REPORT?PreferencesPanel.report(a):null;
        List<Track> library=new ArrayList<>(a.local);
        a.io.execute(()->{
            try{
                ContentResolver cr=a.getContentResolver();
                if(req==IMAGE){
                    BitmapFactory.Options opt=new BitmapFactory.Options();opt.inJustDecodeBounds=true;
                    try(InputStream in=cr.openInputStream(uri)){BitmapFactory.decodeStream(in,null,opt);}
                    if(opt.outWidth<=0||opt.outHeight<=0)throw new IOException();
                    opt.inJustDecodeBounds=false;opt.inSampleSize=1;
                    while(Math.max(opt.outWidth,opt.outHeight)/opt.inSampleSize>256)opt.inSampleSize*=2;
                    Bitmap b;
                    try(InputStream in=cr.openInputStream(uri)){b=BitmapFactory.decodeStream(in,null,opt);}
                    if(b==null)throw new IOException();
                    ByteArrayOutputStream data=new ByteArrayOutputStream();
                    b.compress(Bitmap.CompressFormat.JPEG,88,data);b.recycle();
                    db.artwork(key,data.toByteArray());
                    update(a::showPreservingScroll);
                }else if(req==IMPORT){
                    String input;
                    try(InputStream in=cr.openInputStream(uri)){
                        ByteArrayOutputStream buf=new ByteArrayOutputStream();
                        byte[] tmp=new byte[8192];int n;
                        while((n=in.read(tmp))>0){if(buf.size()+n>2097152)throw new IOException();buf.write(tmp,0,n);}
                        input=buf.toString("UTF-8");
                    }
                    List<Track> found=Mix.read(input,library);
                    update(()->{
                        if(found.isEmpty()){a.toast(Lang.t("未匹配到歌曲，请先扫描本地音乐"));return;}
                        a.confirm(Lang.t("导入歌单"),Lang.t("已匹配 ")+found.size()+Lang.t(" 首歌曲。未匹配的路径将跳过。"),Lang.t("继续"),()->create(found));
                    });
                }else{
                    byte[] data=(req==REPORT?report:Mix.export(songs(key))).getBytes("UTF-8");
                    File dst=null;
                    if(uri==null){
                        File dir=a.getExternalFilesDir(null);
                        if(dir==null)throw new IOException();
                        dst=File.createTempFile("Netodia-",req==REPORT?".txt":".m3u8",dir);
                    }
                    try(OutputStream stream=uri!=null?cr.openOutputStream(uri,"wt"):new FileOutputStream(dst)){
                        stream.write(data);
                    }
                    String path=dst==null?"":dst.getAbsolutePath();
                    update(()->{if(path.isEmpty())a.toast(Lang.t("已导出"));else new AlertDialog.Builder(a).setTitle(Lang.t("已导出")).setMessage(path).setPositiveButton(Lang.t("确定"),null).show();});
                }
            }catch(Exception ex){update(()->a.toast(Lang.t("文件操作失败，请检查文件和访问权限")));}
        });
    }
    private void update(Runnable task){a.runOnUiThread(()->{if(!a.destroyed)task.run();});}
}
