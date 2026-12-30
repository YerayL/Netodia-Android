// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import java.util.*;

/** Lifecycle and result routing for the local library tools. */
final class LibraryTools {
    static final int FOLDER=830, ART=831, COPY=832, LRC=833;
    final MainActivity a;
    final LocalIndex index;
    final Runnable changed;
    private final FolderLibrary folders;
    private final TagEditor editor;
    private final List<AlertDialog> dialogs = new ArrayList<>();
    private volatile boolean closed;

    LibraryTools(MainActivity a,Runnable changed,Runnable rescan) {
        this.a=a;
        this.changed=changed;
        index=LocalIndex.get(a);
        folders=new FolderLibrary(this,rescan);
        editor=new TagEditor(this);
    }

    void onStart() { folders.start(); }
    void onStop() { folders.stop(); }
    void save(Bundle b) { editor.save(b); }
    void restore(Bundle b) { if (b!=null) editor.restore(b); }
    void close() {
        closed=true;
        folders.close();
        for (AlertDialog d:new ArrayList<>(dialogs)) d.dismiss();
        dialogs.clear();
    }

    boolean result(int code,int status,Intent data) {
        if (code<FOLDER || code>LRC) return false;
        if (status==Activity.RESULT_OK && data!=null && LocalLibrary.isLocal(data.getData())) {
            if (code==FOLDER) folders.add(data);
            else editor.result(code,data.getData());
        } else if (code!=FOLDER) editor.cancelResult(code);
        return true;
    }

    void folders() { folders.show(); }
    void details(Track t) { editor.open(Collections.singletonList(t),true); }
    void edit(Track t) { edit(Collections.singletonList(t)); }
    void edit(List<Track> tracks) {
        List<Track> local=new ArrayList<>();
        for (Track t:tracks) if (t!=null && !t.isCloud()) local.add(t);
        if (local.isEmpty()) a.toast(Lang.t("请选择本地歌曲"));
        else editor.open(local,false);
    }
    void lyrics(Track t,Lyrics sheet) { editor.lyrics(t,sheet); }

    boolean active() { return !closed && !a.isFinishing() && !a.io.isShutdown(); }
    void post(Runnable action) {
        if (!closed) a.runOnUiThread(() -> { if (active()) action.run(); });
    }
    AlertDialog dialog(AlertDialog.Builder builder) {
        AlertDialog d=builder.create();
        d.setOnDismissListener(ignored -> dialogs.remove(d));
        dialogs.add(d);
        if (active()) d.show();
        return d;
    }
}
