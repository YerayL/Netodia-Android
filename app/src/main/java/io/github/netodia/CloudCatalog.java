// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import android.os.Build;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.Socket;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/** Public, read-only NetEase metadata. Call these blocking methods from a worker. */
final class CloudCatalog {
    private static final String SITE = "https://music.163.com/";
    private static final int MAX_BYTES = 1024 * 1024;
    static final int PLAYLIST_LIMIT = 100;
    private static final Pattern COVER = Pattern.compile(
            "https?://(p[0-9]+\\.music\\.126\\.net/[-_a-zA-Z0-9=/]+\\.(?:jpg|jpeg|png|webp))(?:\\?.*)?");

    private CloudCatalog() {}

    static final int SONG=0, PLAYLIST=1, ALBUM=2, ARTIST=3;

    static final class Item {
        final long id;
        final String title, subtitle, cover;
        final int kind;
        final boolean playlist;
        final Track song;

        Item(long id, String title, String subtitle, String cover, boolean playlist) {
            this(id,title,subtitle,cover,playlist?PLAYLIST:SONG,subtitle,"",0,-1);
        }

        Item(long id, String title, String subtitle, String cover, int kind) {
            this(id,title,subtitle,cover,kind,subtitle,"",0,-1);
        }

        /** View-only metadata such as rank or date must never replace the real song title. */
        Item(Item source, String prefix) {
            id=source.id;
            title=source.title;
            subtitle=join(prefix,source.subtitle);
            cover=source.cover;
            kind=source.kind;
            playlist=source.playlist;
            song=source.song;
        }

        private Item(long id, String title, String subtitle, String cover, int kind,
                     String artist, String album,long duration,long albumId) {
            this.id = id;
            this.title = title;
            this.subtitle = subtitle;
            this.cover = normalizeCover(cover);
            this.kind = kind;
            this.playlist = kind != SONG;
            this.song = playlist ? null : new Track(Track.CLOUD+id,title,artist.isEmpty()?"未知歌手":artist,
                    album,duration,albumId,this.cover);
        }
    }

    static List<Item> discover() throws IOException {
        return parse(request("personalized/playlist?limit=20").optJSONArray("result"), true);
    }

    static List<Item> charts() throws IOException {
        return parse(request("toplist").optJSONArray("list"), true);
    }

    static List<Item> search(String query) throws IOException {
        if (query == null || query.trim().isEmpty()) return Collections.emptyList();
        if (query.trim().length() > 160) throw new IOException(Lang.t("请缩短搜索词"));
        JSONObject response = request("cloudsearch/pc?type=1&limit=30&offset=0&s="
                + URLEncoder.encode(query.trim(), "UTF-8"));
        JSONObject result = response.optJSONObject("result");
        if (result == null) throw new IOException(Lang.t("未能读取搜索结果"));
        if (result.optInt("songCount", -1) == 0) return Collections.emptyList();
        return parse(result.optJSONArray("songs"), false);
    }

    static List<Item> playlist(long id) throws IOException {
        if (id <= 0) throw new IOException(Lang.t("无效的歌单编号"));
        JSONObject result = request("v6/playlist/detail?id=" + id + "&n=" + PLAYLIST_LIMIT + "&s=0")
                .optJSONObject("playlist");
        if (result == null || result.optLong("id") != id) throw new IOException(Lang.t("无法访问此歌单"));
        return parse(result.optJSONArray("tracks"), false);
    }

    static List<Item> parse(JSONArray data, boolean playlists) throws IOException {
        return parse(data, playlists, PLAYLIST_LIMIT);
    }

    static List<Item> parse(JSONArray data, boolean playlists, int limit) throws IOException {
        if (data == null) throw new IOException(Lang.t("云音乐数据格式有变，请稍后重试"));
        ArrayList<Item> items = new ArrayList<>();
        for (int i = 0; i < data.length() && items.size() < limit; i++) {
            JSONObject row = data.optJSONObject(i);
            long id = row == null ? 0 : row.optLong("id");
            String title = text(row, "name");
            if (id <= 0 || title.isEmpty()) continue;

            if (playlists) {
                int count = row.optInt("trackCount", -1);
                String status = text(row, "updateFrequency");
                String caption = count < 0 ? "" : count + Lang.t(" 首");
                String cover = text(row, "coverImgUrl");
                if (cover.isEmpty()) cover = text(row, "picUrl");
                items.add(new Item(id, title, join(caption, status), cover, true));
            } else {
                JSONArray artists = row.optJSONArray("ar");
                if (artists == null) artists = row.optJSONArray("artists");
                StringBuilder names = new StringBuilder();
                for (int n = 0; artists != null && n < artists.length() && names.length() < 120; n++) {
                    String name = text(artists.optJSONObject(n), "name");
                    if (!name.isEmpty()) {
                        if (names.length() > 0) names.append(" / ");
                        names.append(name);
                    }
                }
                JSONObject album = row.optJSONObject("al");
                if (album == null) album = row.optJSONObject("album");
                String caption = join(names.toString(), text(album, "name"));
                items.add(new Item(id, title, caption, text(album, "picUrl"), SONG, names.toString(),
                        text(album,"name"),row.optLong("dt",row.optLong("duration",0)),
                        album==null?-1:album.optLong("id",-1)));
            }
        }
        if (data.length() > 0 && items.isEmpty()) throw new IOException(Lang.t("无法读取云音乐列表"));
        return items;
    }

    private static String text(JSONObject obj, String key) {
        Object value = obj == null ? null : obj.opt(key);
        return value instanceof String ? ((String) value).trim() : "";
    }

    private static String join(String a, String b) {
        return a.isEmpty() ? b : b.isEmpty() ? a : a + " · " + b;
    }

    static String normalizeCover(String raw) {
        if (raw == null || raw.length() > 512) return "";
        java.util.regex.Matcher match = COVER.matcher(raw);
        return match.matches() ? "https://" + match.group(1) + "?param=180y180" : "";
    }

    /** Returns a validated image connection. The caller must disconnect it after decoding. */
    static HttpURLConnection openCover(String cover) throws IOException {
        String url = normalizeCover(cover);
        if (url.isEmpty()) throw new IOException(Lang.t("没有可用封面"));
        return open(url, true);
    }

    private static JSONObject request(String path) throws IOException {
        HttpsURLConnection connection = open(SITE + "api/" + path, false);
        try {
            InputStream input = connection.getInputStream();
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try {
                byte[] buffer = new byte[8192];
                int n;
                while ((n = input.read(buffer)) != -1) {
                    if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                    if (bytes.size() + n > MAX_BYTES) throw new IOException(Lang.t("此列表过大，请在网易云音乐中打开"));
                    bytes.write(buffer, 0, n);
                }
            } finally {
                input.close();
            }
            JSONObject body = new JSONObject(bytes.toString("UTF-8"));
            if (body.optInt("code") != 200) throw new IOException(Lang.t("云音乐暂时无法提供此内容"));
            return body;
        } catch (JSONException e) {
            throw new IOException(Lang.t("无法读取云音乐数据"), e);
        } finally {
            connection.disconnect();
        }
    }

    private static HttpsURLConnection open(String url, boolean image) throws IOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
        HttpsURLConnection connection = (HttpsURLConnection) new URL(url).openConnection();
        connection.setConnectTimeout(7000);
        connection.setReadTimeout(10000);
        connection.setInstanceFollowRedirects(false);
        connection.setUseCaches(false);
        connection.setRequestProperty("User-Agent", "Netodia/1.0 (Android)");
        connection.setRequestProperty("Referer", SITE);
        connection.setRequestProperty("Accept", image ? "image/*" : "application/json");
        if (Build.VERSION.SDK_INT < 21) {
            connection.setSSLSocketFactory(new LegacyTls(connection.getSSLSocketFactory()));
        }
        boolean ok = false;
        try {
            if (connection.getResponseCode() != 200) throw new IOException(Lang.t("云音乐服务暂时不可用"));
            if (connection.getContentLength() > MAX_BYTES) throw new IOException(Lang.t("返回内容过大"));
            String type = connection.getContentType();
            if (image && (type == null || !type.startsWith("image/"))) throw new IOException(Lang.t("封面格式不支持"));
            ok = true;
            return connection;
        } finally {
            if (!ok) connection.disconnect();
        }
    }

    // Android 4.x ships TLS 1.2 with some builds leaving it disabled by default.
    // Keep the system trust store and hostname verification unchanged.
    static final class LegacyTls extends SSLSocketFactory {
        private final SSLSocketFactory base;

        LegacyTls(SSLSocketFactory base) { this.base = base; }

        private Socket enable(Socket socket) throws IOException {
            if (socket instanceof SSLSocket) {
                SSLSocket ssl = (SSLSocket) socket;
                for (String protocol : ssl.getSupportedProtocols()) {
                    if ("TLSv1.2".equals(protocol)) {
                        ssl.setEnabledProtocols(new String[] {protocol});
                        return ssl;
                    }
                }
            }
            socket.close();
            throw new IOException(Lang.t("此设备不支持 TLS 1.2"));
        }

        @Override public String[] getDefaultCipherSuites() { return base.getDefaultCipherSuites(); }
        @Override public String[] getSupportedCipherSuites() { return base.getSupportedCipherSuites(); }
        @Override public Socket createSocket() throws IOException { return enable(base.createSocket()); }
        @Override public Socket createSocket(Socket s, String host, int port, boolean close) throws IOException {
            return enable(base.createSocket(s, host, port, close));
        }
        @Override public Socket createSocket(String host, int port) throws IOException {
            return enable(base.createSocket(host, port));
        }
        @Override public Socket createSocket(String host, int port, InetAddress local, int lp) throws IOException {
            return enable(base.createSocket(host, port, local, lp));
        }
        @Override public Socket createSocket(InetAddress host, int port) throws IOException {
            return enable(base.createSocket(host, port));
        }
        @Override public Socket createSocket(InetAddress host, int port, InetAddress local, int lp) throws IOException {
            return enable(base.createSocket(host, port, local, lp));
        }
    }
}
