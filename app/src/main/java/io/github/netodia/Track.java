// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import org.json.JSONException;
import org.json.JSONObject;

final class Track {
    static final String CLOUD="netodia://song/";
    final String uri, title, artist, album, cover;
    final long duration, albumId;

    Track(String uri, String title, String artist, String album, long duration, long albumId) {
        this(uri,title,artist,album,duration,albumId,"");
    }
    Track(String uri, String title, String artist, String album, long duration, long albumId, String cover) {
        this.uri = uri;
        this.title = title;
        this.artist = artist;
        this.album = album;
        this.duration = duration;
        this.albumId = albumId;
        this.cover = cover;
    }

    boolean isCloud() { return uri.startsWith(CLOUD); }
    long cloudId() {
        if (!isCloud()) return 0;
        try { return Long.parseLong(uri.substring(CLOUD.length())); }
        catch (NumberFormatException badId) { return 0; }
    }

    JSONObject toJson() throws JSONException {
        return new JSONObject().put("uri", uri).put("title", title).put("artist", artist)
                .put("album", album).put("duration", duration).put("albumId", albumId).put("cover",cover);
    }

    static Track fromJson(JSONObject obj) throws JSONException {
        return new Track(obj.getString("uri"), obj.getString("title"), obj.getString("artist"),
                obj.getString("album"), obj.optLong("duration"), obj.optLong("albumId", -1),obj.optString("cover",""));
    }
}
