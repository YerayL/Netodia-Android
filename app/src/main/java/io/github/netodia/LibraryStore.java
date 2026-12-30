// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import android.content.Context;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import org.json.JSONObject;
import org.json.JSONException;

/** User selections are independent of MediaStore scans. Never modifies the source files. */
final class LibraryStore extends SQLiteOpenHelper {
    static final String FAVORITES = ":favorites", HISTORY = ":history", FILES = ":files";
    private static LibraryStore instance;
    static synchronized LibraryStore get(Context context) {
        if (instance == null) instance = new LibraryStore(context.getApplicationContext());
        return instance;
    }

    private LibraryStore(Context c) {
        super(c, "library.db", null, 2);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE tracks (id INTEGER PRIMARY KEY AUTOINCREMENT, bucket TEXT NOT NULL, uri TEXT NOT NULL, data TEXT NOT NULL, UNIQUE(bucket,uri))");
        db.execSQL("CREATE TABLE lists (name TEXT PRIMARY KEY, rule TEXT, art BLOB)");
        db.execSQL("CREATE TABLE lyrics (uri TEXT PRIMARY KEY, link TEXT NOT NULL)");
    }
    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if(oldVersion<2){
            db.execSQL("ALTER TABLE lists ADD COLUMN rule TEXT");
            db.execSQL("ALTER TABLE lists ADD COLUMN art BLOB");
        }
    }

    String rule(String name){
        if(name.isEmpty()||name.startsWith(":"))return null;
        Cursor c=getReadableDatabase().rawQuery("SELECT rule FROM lists WHERE name=?",new String[]{name});
        try{return c.moveToFirst()?c.getString(0):null;}finally{c.close();}
    }

    void rule(String name,String json){
        ContentValues v=new ContentValues();v.put("rule",json);
        getWritableDatabase().update("lists",v,"name=?",new String[]{name});
    }

    byte[] artwork(String name){
        Cursor c=getReadableDatabase().rawQuery("SELECT art FROM lists WHERE name=?",new String[]{name});
        try{return c.moveToFirst()&&!c.isNull(0)?c.getBlob(0):null;}finally{c.close();}
    }

    void artwork(String name,byte[] jpeg){
        ContentValues v=new ContentValues();v.put("art",jpeg);
        getWritableDatabase().update("lists",v,"name=?",new String[]{name});
    }

    boolean rename(String name,String to){
        if(to.isEmpty()||to.startsWith(":")||name.startsWith(":"))return false;
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try{
            ContentValues v=new ContentValues();v.put("name",to);
            if(db.updateWithOnConflict("lists",v,"name=?",new String[]{name},SQLiteDatabase.CONFLICT_IGNORE)!=1)return false;
            v.clear();v.put("bucket",to);
            db.update("tracks",v,"bucket=?",new String[]{name});
            db.setTransactionSuccessful();
            return true;
        }finally{db.endTransaction();}
    }

    void replaceList(String name,List<Track> items){
        if(name.startsWith(":"))return;
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try{
            db.delete("tracks","bucket=?",new String[]{name});
            for(Track t:items)add(name,t);
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }

    static void record(Context context, Track t) {
        if (t == null) return;
        try {
            LibraryStore s = get(context);
            s.add(HISTORY, t);
            s.getWritableDatabase().execSQL("DELETE FROM tracks WHERE bucket=? AND id NOT IN " +
                    "(SELECT id FROM tracks WHERE bucket=? ORDER BY id DESC LIMIT 100)", new Object[]{HISTORY, HISTORY});
        } catch (RuntimeException ignored) { /* Full disk should not prevent playback. */ }
    }

    boolean create(String name) {
        if (name.isEmpty() || name.startsWith(":")) return false;
        ContentValues v = new ContentValues();
        v.put("name", name);
        return getWritableDatabase().insertWithOnConflict("lists", null, v, SQLiteDatabase.CONFLICT_IGNORE) >= 0;
    }

    void delete(String bucket) {
        if (bucket.startsWith(":")) return;
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete("lists", "name=?", new String[]{bucket});
            db.delete("tracks", "bucket=?", new String[]{bucket});
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }

    LinkedHashMap<String,Integer> lists() {
        LinkedHashMap<String,Integer> result = new LinkedHashMap<>();
        Cursor c = getReadableDatabase().rawQuery("SELECT name, count(t.id) FROM lists l LEFT JOIN tracks t ON t.bucket=l.name GROUP BY name ORDER BY l.rowid DESC",null);
        try {
            while (c.moveToNext()) result.put(c.getString(0), c.getInt(1));
        } finally { c.close(); }
        return result;
    }

    List<Track> tracks(String bucket) {
        ArrayList<Track> out = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery("SELECT data FROM tracks WHERE bucket=? ORDER BY id " +
                (HISTORY.equals(bucket) || FAVORITES.equals(bucket) ? "DESC" : "ASC"),new String[]{bucket});
        try {
            while (c.moveToNext()) {
                try { out.add(Track.fromJson(new JSONObject(c.getString(0)))); }
                catch (JSONException ignored) {}
            }
        } finally { c.close(); }
        return out;
    }

    boolean contains(String bucket, Track t) {
        Cursor c = getReadableDatabase().rawQuery("SELECT 1 FROM tracks WHERE bucket=? AND uri=?",new String[]{bucket,t.uri});
        try { return c.moveToFirst(); } finally { c.close(); }
    }

    void add(String bucket, Track t) {
        ContentValues v = new ContentValues();
        v.put("bucket",bucket);
        v.put("uri",t.uri);
        try { v.put("data",t.toJson().toString()); }
        catch (JSONException e) { throw new IllegalArgumentException(e); }
        getWritableDatabase().replaceOrThrow("tracks",null,v);
    }

    void remove(String bucket, Track t) {
        getWritableDatabase().delete("tracks","bucket=? AND uri=?",new String[]{bucket,t.uri});
    }

    String lyricUri(Track t) {
        Cursor c = getReadableDatabase().rawQuery("SELECT link FROM lyrics WHERE uri=?",new String[]{t.uri});
        try { return c.moveToFirst() ? c.getString(0) : null; } finally { c.close(); }
    }
    void link(String trackUri, String link) {
        ContentValues v = new ContentValues();
        v.put("uri", trackUri);
        v.put("link", link);
        getWritableDatabase().replaceOrThrow("lyrics", null, v);
    }
}
