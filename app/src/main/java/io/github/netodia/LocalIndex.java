// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import org.json.JSONException;
import org.json.JSONObject;
import java.util.*;

/** Independent from playlists. Removing an indexed folder never deletes files or playlists. */
final class LocalIndex extends SQLiteOpenHelper {
    private static LocalIndex instance;
    private volatile Map<String,JSONObject> edits;
    private final Context app;

    static synchronized LocalIndex get(Context c) {
        if (instance == null) instance = new LocalIndex(c.getApplicationContext());
        return instance;
    }

    private LocalIndex(Context c) { super(c, "local-index.db", null, 1); app=c; }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE roots (uri TEXT PRIMARY KEY,name TEXT,updated INTEGER)");
        db.execSQL("CREATE TABLE files (root TEXT, uri TEXT, stamp INTEGER, bytes INTEGER, " +
                "sidecar TEXT, data TEXT, PRIMARY KEY(root,uri))");
        db.execSQL("CREATE INDEX by_uri ON files(uri)");
        db.execSQL("CREATE TABLE edits (uri TEXT PRIMARY KEY,data TEXT)");
        db.execSQL("CREATE TABLE words (uri TEXT PRIMARY KEY,words TEXT)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {}

    Map<String,JSONObject> edits() {
        Map<String,JSONObject> cached = edits;
        if (cached != null) return cached;
        synchronized (this) {
            if (edits != null) return edits;
            Map<String,JSONObject> rows = new HashMap<>();
            Cursor c = getReadableDatabase().rawQuery("SELECT uri,data FROM edits",null);
            try {
                while (c.moveToNext()) {
                    try { rows.put(c.getString(0),new JSONObject(c.getString(1))); }
                    catch (JSONException ignored) {}
                }
            } finally { c.close(); }
            edits = rows;
            return rows;
        }
    }

    synchronized void apply(List<Track> tracks, Map<String,String> changes) throws JSONException {
        Map<String,JSONObject> snapshot = edits();
        Set<String> obsolete = new HashSet<>();
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            for (Track t : tracks) {
                if (t.isCloud()) continue;
                JSONObject old = snapshot.get(t.uri);
                if (old!=null && (changes==null || changes.containsKey("APIC"))) {
                    String image=old.optString("APIC");
                    if (image.matches("art-[a-f0-9-]{36}\\.jpg")) obsolete.add(image);
                }
                if (changes == null) {
                    db.delete("edits","uri=?",new String[]{t.uri});
                    lyrics(t.uri,null);
                    continue;
                }
                JSONObject data = old == null ? new JSONObject() : new JSONObject(old.toString());
                for (Map.Entry<String,String> item : changes.entrySet()) {
                    if (item.getKey().equals("USLT")) lyrics(t.uri,item.getValue());
                    else data.put(item.getKey(),item.getValue());
                }
                db.execSQL("INSERT OR REPLACE INTO edits VALUES (?,?)",new Object[]{t.uri,data.toString()});
            }
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); edits = null; }
        if (!obsolete.isEmpty()) {
            // Only app-generated replacements, and only after the database commit succeeded.
            for (JSONObject data:edits().values()) obsolete.remove(data.optString("APIC"));
            for (String name:obsolete) app.deleteFile(name);
        }
    }

    String lyrics(String uri) { return one("SELECT words FROM words WHERE uri=?",uri); }
    void lyrics(String uri,String value) {
        if (value == null || value.isEmpty()) getWritableDatabase().delete("words","uri=?",new String[]{uri});
        else getWritableDatabase().execSQL("INSERT OR REPLACE INTO words VALUES (?,?)",new Object[]{uri,value});
    }
    String sidecar(String uri) {
        return one("SELECT sidecar FROM files WHERE uri=? AND sidecar IS NOT NULL LIMIT 1",uri);
    }

    private String one(String sql, String uri) {
        Cursor c = getReadableDatabase().rawQuery(sql,new String[]{uri});
        try { return c.moveToFirst() ? c.getString(0) : null; }
        finally { c.close(); }
    }

    static final class Root {
        final String uri, name;
        final int count;
        final long updated;
        Root(Cursor c) {
            uri=c.getString(0); name=c.getString(1); count=c.getInt(2); updated=c.getLong(3);
        }
    }

    List<Root> roots() {
        List<Root> out = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery("SELECT r.uri,r.name,count(f.uri),r.updated FROM roots r " +
                "LEFT JOIN files f ON f.root=r.uri GROUP BY r.uri ORDER BY r.name",null);
        try { while (c.moveToNext()) out.add(new Root(c)); }
        finally { c.close(); }
        return out;
    }

    static final class Entry {
        final Track track;
        final long stamp, bytes;
        final String sidecar;
        Entry(Track t,long stamp,long bytes,String sidecar) {
            this.track=t; this.stamp=stamp; this.bytes=bytes; this.sidecar=sidecar;
        }
    }

    Map<String,Entry> files(String root) {
        Map<String,Entry> out = new LinkedHashMap<>();
        Cursor c = getReadableDatabase().rawQuery("SELECT data,stamp,bytes,sidecar FROM files"+
                (root==null ? "" : " WHERE root=?"),root==null ? null : new String[]{root});
        try {
            while (c.moveToNext()) {
                try {
                    Track t = Track.fromJson(new JSONObject(c.getString(0)));
                    out.put(t.uri,new Entry(t,c.getLong(1),c.getLong(2),c.getString(3)));
                } catch (JSONException ignored) {}
            }
        } finally { c.close(); }
        return out;
    }

    void replace(String uri,String name,Collection<Entry> entries) throws JSONException {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete("files","root=?",new String[]{uri});
            if (entries == null) db.delete("roots","uri=?",new String[]{uri});
            else {
                db.execSQL("INSERT OR REPLACE INTO roots VALUES(?,?,?)",new Object[]{uri,name,System.currentTimeMillis()});
                ContentValues v = new ContentValues();
                for (Entry item : entries) {
                    v.clear();
                    v.put("root",uri);
                    v.put("uri",item.track.uri);
                    v.put("stamp",item.stamp);
                    v.put("bytes",item.bytes);
                    v.put("sidecar",item.sidecar);
                    v.put("data",item.track.toJson().toString());
                    db.insertOrThrow("files",null,v);
                }
            }
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }
}
