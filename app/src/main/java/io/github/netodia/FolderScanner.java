// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import android.annotation.TargetApi;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import org.json.JSONException;

import java.io.*;
import java.util.*;

/** Resolves one selected folder at a time; publish only after a complete traversal. */
final class FolderScanner {
    private static final int MAX_DIRS=4096, MAX_TRACKS=30000;
    private final Context context;
    private final Map<String,LocalIndex.Entry> cached;
    private final List<LocalIndex.Entry> seen = new ArrayList<>();
    private final Uri root;
    private final Progress progress;
    private int unreadable;

    interface Progress { void found(int n); }

    private static final class Node {
        final Uri uri;
        final String name;
        final boolean directory;
        final long stamp, size;
        Node(Uri uri,String name,boolean directory,long stamp,long size) {
            this.uri=uri; this.name=name; this.directory=directory; this.stamp=stamp; this.size=size;
        }
    }

    FolderScanner(Context context, Uri root, Progress progress) {
        this.context=context;
        this.root=root;
        this.progress=progress;
        cached=LocalIndex.get(context).files(root.toString());
    }

    private static void check() throws IOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
    }

    String run() throws IOException, JSONException {
        boolean legacy="file".equals(root.getScheme());
        if (!legacy && (Build.VERSION.SDK_INT<21 || !"content".equals(root.getScheme()))) throw new IOException();
        File base = legacy ? new File(root.getPath()).getCanonicalFile() : null;
        if (legacy && (base.getParent()==null || !base.isDirectory() || !base.canRead())) throw new IOException();
        Uri first = legacy ? Uri.fromFile(base) : Tree.first(root);
        String name = legacy ? base.getName() : LocalLibrary.displayName(context.getContentResolver(),first);
        if (name==null || name.isEmpty()) name=Lang.t("音乐文件夹");
        Queue<Node> queue=new ArrayDeque<>();
        queue.add(new Node(first,name,true,0,0));
        Set<String> visited=new HashSet<>();
        while (!queue.isEmpty()) {
            check();
            Node parent=queue.remove();
            if (!visited.add(parent.uri.toString())) continue;
            if (visited.size()>MAX_DIRS) throw new IOException(Lang.t("子目录过多，请选择更小的文件夹"));
            List<Node> children=legacy ? children(parent.uri,base) : Tree.children(context,root,parent.uri);
            Map<String,String> sidecars=new HashMap<>();
            for (Node child:children) {
                String filename=child.name.toLowerCase(Locale.US);
                if (!child.directory && filename.endsWith(".lrc")) sidecars.put(filename,child.uri.toString());
            }
            for (Node child:children) {
                check();
                if (child.directory) {
                    queue.add(new Node(child.uri,parent.name+"/"+child.name,true,0,0));
                    if (queue.size()>MAX_DIRS) throw new IOException(Lang.t("文件夹层级过多"));
                    continue;
                }
                if (!LegacyPicker.audio(child.name)) continue;
                String filename=child.name.toLowerCase(Locale.US);
                String sibling=sidecars.get(filename.substring(0,filename.lastIndexOf('.'))+".lrc");
                if (sibling==null) sibling=sidecars.get(filename+".lrc");
                LocalIndex.Entry old=cached.get(child.uri.toString());
                try {
                    Track track = old!=null && child.size>0 && child.stamp>0 && child.size==old.bytes &&
                            child.stamp==old.stamp ? old.track : LocalLibrary.importTrack(context,child.uri);
                    String folder=track.folder.isEmpty() ? parent.name : track.folder;
                    Track located=new Track(track.uri,track.title,track.artist,track.album,track.duration,
                            track.albumId,track.cover,track.genre,track.year,folder);
                    seen.add(new LocalIndex.Entry(located,child.stamp,child.size,sibling));
                    if (seen.size()%20==0 && progress!=null) progress.found(seen.size());
                } catch (IOException | RuntimeException failed) {
                    unreadable++;
                    if (old!=null) seen.add(old);
                }
                if (seen.size()>MAX_TRACKS) throw new IOException(Lang.t("歌曲过多，请选择更小的文件夹"));
            }
        }
        check();
        LocalIndex.get(context).replace(root.toString(),name,seen);
        return name+" · "+seen.size()+Lang.t(" 首")+(unreadable==0 ? "" : Lang.t("，")+unreadable+Lang.t(" 个文件读取失败"));
    }

    private static List<Node> children(Uri parent,File base) throws IOException {
        File dir=new File(parent.getPath());
        if (!dir.equals(dir.getCanonicalFile()) ||
                !(dir.equals(base) || dir.getPath().startsWith(base.getPath()+File.separator))) throw new IOException();
        File[] files=dir.listFiles();
        if (files==null) throw new IOException(Lang.t("无法读取文件夹"));
        List<Node> result=new ArrayList<>();
        for (File f:files) {
            check();
            if (f.isHidden() || !f.canRead() || !f.equals(f.getCanonicalFile())) continue;
            if (!f.isDirectory() && !f.isFile()) continue;
            result.add(new Node(Uri.fromFile(f),f.getName(),f.isDirectory(),f.lastModified(),f.length()));
        }
        return result;
    }

    @TargetApi(21)
    private static final class Tree {
        static Uri first(Uri root) {
            return DocumentsContract.buildDocumentUriUsingTree(root,DocumentsContract.getTreeDocumentId(root));
        }
        static List<Node> children(Context context,Uri root,Uri parent) throws IOException {
            Uri listing=DocumentsContract.buildChildDocumentsUriUsingTree(root,DocumentsContract.getDocumentId(parent));
            String[] cols={Document.COLUMN_DOCUMENT_ID,Document.COLUMN_DISPLAY_NAME,
                    Document.COLUMN_MIME_TYPE,Document.COLUMN_LAST_MODIFIED,Document.COLUMN_SIZE};
            Cursor c=context.getContentResolver().query(listing,cols,null,null,null);
            if (c==null) throw new IOException(Lang.t("无法读取授权目录"));
            List<Node> out=new ArrayList<>();
            try {
                android.os.Bundle extras=c.getExtras();
                if (extras!=null && extras.getBoolean(DocumentsContract.EXTRA_LOADING,false)) throw new IOException(Lang.t("文件夹尚未就绪"));
                while (c.moveToNext()) {
                    check();
                    String id=c.getString(0),name=c.getString(1);
                    if (id==null || name==null || name.startsWith(".")) continue;
                    Uri uri=DocumentsContract.buildDocumentUriUsingTree(root,id);
                    out.add(new Node(uri,name,Document.MIME_TYPE_DIR.equals(c.getString(2)),c.getLong(3),c.getLong(4)));
                }
            } finally { c.close(); }
            return out;
        }
    }
}
