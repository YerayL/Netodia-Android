// SPDX-License-Identifier: AGPL-3.0-or-later
// Android port of Netodia's crates/netodia-app/src/library/lyrics/{lrc,sidecar}.rs.
package io.github.netodia;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class Lyrics {
    // Keep a malformed file or many repeated timestamps from overwhelming an old phone.
    private static final int MAX_BYTES = 512 * 1024;
    private static final int MAX_ROWS = 5000;
    private static final int MAX_LINE = 4096;
    private static final String TIME = "([0-9]{1,6}):([0-9]{1,3})(?:[.,:]([0-9]*))?";
    private static final Pattern STAMP = Pattern.compile("\\[" + TIME + "\\]\\s*");
    private static final Pattern WORD = Pattern.compile("<" + TIME + ">");
    private static final Pattern TAG = Pattern.compile("(?i)\\[(al|ar|au|by|length|offset|re|ti|ve)\\s*:(.*)\\]");

    private static final class Row {
        int at, end = -1;
        final String text;

        Row(int at, String text) {
            this.at = at;
            this.text = text;
        }
    }

    private final List<Row> rows;

    private Lyrics(List<Row> rows) {
        this.rows = rows;
    }

    boolean timed() { return !rows.isEmpty() && rows.get(0).at >= 0; }
    int size() { return rows.size(); }
    String line(int i) { return rows.get(i).text; }
    int timeMs(int i) { return rows.get(i).at; }

    static String stamp(int ms) {
        return String.format(Locale.US, "[%02d:%02d.%03d]", ms / 60000, ms / 1000 % 60, ms % 1000);
    }

    String asLrc() {
        StringBuilder out = new StringBuilder();
        for (Row row : rows) {
            String prefix = row.at < 0 ? "" : stamp(row.at);
            out.append(prefix).append(row.text.replace("\n","\n" + prefix)).append('\n');
            if (row.end >= 0) out.append(stamp(row.end)).append('\n');
        }
        return out.toString();
    }

    static Lyrics parseCloud(String original, String translation, String romanization) {
        Lyrics base = parse(original);
        for (String extra : new String[]{romanization, translation}) {
            if (extra == null || extra.trim().isEmpty()) continue;
            Lyrics sheet;
            try { sheet = parse(extra); } catch (IllegalArgumentException malformed) { continue; }
            if (base.size() == 0) { base = sheet; continue; }
            if (base.timed() != sheet.timed() || (!base.timed() && base.size() != sheet.size())) continue;
            int j = 0;
            for (int i=0; i<base.size() && j<sheet.size(); i++) {
                Row row = base.rows.get(i);
                if (base.timed()) {
                    while (j+1 < sheet.size() && Math.abs((long)sheet.timeMs(j+1)-row.at)
                            < Math.abs((long)sheet.timeMs(j)-row.at)) j++;
                    if (Math.abs((long)sheet.timeMs(j)-row.at) > 150) continue;
                }
                String text = sheet.line(j++);
                if (text.isEmpty() || row.text.equals(text) || row.text.endsWith("\n"+text)) continue;
                Row joined = new Row(row.at, row.text + "\n" + text);
                joined.end = row.end;
                base.rows.set(i, joined);
            }
        }
        return base;
    }

    static Lyrics override(Context c, Track t) {
        try {
            String edited = LocalIndex.get(c).lyrics(t.uri);
            if (edited != null) return parse(edited);
        } catch (RuntimeException ignored) {}
        return null;
    }

    static void clearOverride(Context c, String uri) {
        LocalIndex.get(c).lyrics(uri, null);
    }

    static Lyrics local(Context c, Track t) {
        Lyrics own = override(c, t);
        if (own != null) return own;
        try {
            String link = LocalIndex.get(c).sidecar(t.uri);
            if (link != null && !link.isEmpty()) {
                Lyrics sheet = read(c, Uri.parse(link));
                if (sheet.size() > 0) return sheet;
            }
        } catch (IOException | RuntimeException ignored) {}
        Lyrics neighbor = sidecar(c, t);
        if (neighbor != null) return neighbor;
        try {
            AudioTags tags = AudioTags.inspect(c, t);
            Lyrics embedded = parse(tags.get("SYLT"));
            if (embedded.size() == 0) embedded = parse(tags.get("USLT"));
            if (embedded.size() != 0) return embedded;
        } catch (IOException | RuntimeException ignored) {}
        return null;
    }

    /** Return -1 during pauses, before the first timestamp, or on an untimed sheet. */
    int current(int ms) {
        if (!timed()) return -1;
        int lo = 0, hi = rows.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (rows.get(mid).at <= ms) lo = mid + 1;
            else hi = mid;
        }
        if (lo == 0) return -1;
        int end = rows.get(lo - 1).end;
        return end >= 0 && ms >= end ? -1 : lo - 1;
    }

    static Lyrics read(Context context, Uri uri) throws IOException {
        if (!LocalLibrary.isLocal(uri)) throw new IOException(Lang.t("请选择本机歌词文件"));
        try {
            InputStream input = context.getContentResolver().openInputStream(uri);
            if (input == null) throw new IOException(Lang.t("无法打开歌词文件"));
            try {
                return readStream(input);
            } finally {
                input.close();
            }
        } catch (SecurityException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new IOException(Lang.t("无法读取歌词文件"), e);
        }
    }

    static Lyrics readStream(InputStream input) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (out.size() + count > MAX_BYTES) throw new IOException(Lang.t("歌词文件不能超过 512 KB"));
            out.write(buffer, 0, count);
        }
        byte[] data = out.toByteArray();
        String text;
        if (data.length >= 2 && ((data[0] == -1 && data[1] == -2)
                || (data[0] == -2 && data[1] == -1))) {
            text = new String(data, "UTF-16");
        } else {
            try {
                text = Charset.forName("UTF-8").newDecoder().decode(ByteBuffer.wrap(data)).toString();
            } catch (CharacterCodingException e) {
                // Legacy Windows lyric editors often exported Simplified Chinese in GBK.
                String encoding = Charset.isSupported("GB18030") ? "GB18030" : "GBK";
                text = Charset.forName(encoding).newDecoder().decode(ByteBuffer.wrap(data)).toString();
            }
        }
        if (text.indexOf('\0') >= 0) throw new IOException(Lang.t("请选择文本歌词文件"));
        try {
            return parse(text);
        } catch (IllegalArgumentException e) {
            throw new IOException(e.getMessage(), e);
        }
    }

    /** Legacy file systems allow sibling lookup. On scoped storage use a user-selected document. */
    @SuppressWarnings("deprecation")
    static Lyrics sidecar(Context context, Track track) {
        if (Build.VERSION.SDK_INT >= 29 || track == null || track.uri == null) return null;
        try {
            Uri song = Uri.parse(track.uri);
            String path;
            if ("file".equals(song.getScheme())) {
                path = song.getPath();
            } else if ("media".equals(song.getAuthority()) && "content".equals(song.getScheme())) {
                Cursor cursor = context.getContentResolver().query(song,
                        new String[] {MediaStore.MediaColumns.DATA}, null, null, null);
                if (cursor == null) return null;
                try {
                    path = cursor.moveToFirst() ? cursor.getString(0) : null;
                } finally {
                    cursor.close();
                }
            } else return null;
            if (path == null || !new File(path).isAbsolute()) return null;
            int dot = path.lastIndexOf('.');
            String stem = dot > path.lastIndexOf('/') ? path.substring(0, dot) : path;
            for (String candidate : new String[] {stem + ".lrc", path + ".lrc", stem + ".LRC", path + ".LRC"}) {
                File file = new File(candidate);
                if (!file.isFile()) continue;
                try {
                    Lyrics lyrics = read(context, Uri.fromFile(file));
                    if (lyrics.size() > 0) return lyrics;
                } catch (IOException ignored) {
                    // A second naming convention may still resolve to a readable file.
                }
            }
        } catch (RuntimeException ignored) {
            // Missing legacy storage permissions or a removed SD card are normal.
        }
        return null;
    }

    static Lyrics parse(String text) {
        List<Row> plain = new ArrayList<>(), stamped = new ArrayList<>();
        if (text == null || text.isEmpty()) return new Lyrics(plain);
        if (text.startsWith("\ufeff")) text = text.substring(1);
        text = text.replace("\r\n", "\n").replace('\r', '\n');
        Integer offset = null;
        int expanded = 0;
        List<Integer> times = new ArrayList<>();
        for (int from = 0; from < text.length();) {
            int end = text.indexOf('\n', from);
            if (end < 0) end = text.length();
            if (end - from > MAX_LINE) throw new IllegalArgumentException(Lang.t("歌词单行过长"));
            String line = text.substring(from, end).trim();
            from = end + 1;
            Matcher tag = TAG.matcher(line);
            if (tag.matches()) {
                if (offset == null && tag.group(1).equalsIgnoreCase("offset")) {
                    try {
                        String value = tag.group(2).trim();
                        offset = Integer.valueOf(value.startsWith("+") ? value.substring(1) : value);
                    } catch (NumberFormatException ignored) {
                        offset = 0;
                    }
                }
                continue;
            }
            times.clear();
            Matcher stamp = STAMP.matcher(line);
            int start = 0;
            while (stamp.region(start, line.length()).lookingAt()) {
                times.add(stampMs(stamp));
                start = stamp.end();
            }
            if (times.isEmpty()) {
                if (stamped.isEmpty() && (!line.isEmpty() || !plain.isEmpty())) {
                    plain.add(new Row(-1, translated(line)));
                }
            } else {
                String words = line.substring(start);
                if (words.indexOf('<') >= 0) words = WORD.matcher(words).replaceAll("");
                words = translated(words.trim());
                expanded += times.size() * words.length();
                for (int ms : times) stamped.add(new Row(ms, words));
            }
            if (expanded > MAX_BYTES || stamped.size() + plain.size() > MAX_ROWS) {
                throw new IllegalArgumentException(Lang.t("歌词行数过多"));
            }
        }
        if (stamped.isEmpty()) {
            while (!plain.isEmpty() && plain.get(plain.size() - 1).text.isEmpty()) plain.remove(plain.size() - 1);
            return new Lyrics(plain);
        }

        // Netodia interprets a positive offset as displaying the sheet earlier.
        if (offset != null) {
            for (Row row : stamped) row.at = clamp((long) row.at - offset);
        }
        Collections.sort(stamped, new Comparator<Row>() {
            @Override public int compare(Row a, Row b) { return a.at - b.at; }
        });
        List<Row> result = new ArrayList<>();
        for (int i = 0; i < stamped.size();) {
            int at = stamped.get(i).at;
            StringBuilder group = new StringBuilder();
            while (i < stamped.size() && stamped.get(i).at == at) {
                String words = stamped.get(i++).text;
                if (words.isEmpty()) continue;
                if (group.length() > 0) group.append('\n');
                group.append(words);
                if (group.length() > MAX_LINE) throw new IllegalArgumentException(Lang.t("歌词单行过长"));
            }
            if (group.length() > 0) {
                result.add(new Row(at, group.toString()));
            } else if (!result.isEmpty()) {
                Row previous = result.get(result.size() - 1);
                if (previous.end < 0) previous.end = at;
            }
        }
        return new Lyrics(result);
    }

    private static int stampMs(Matcher stamp) {
        long ms = Integer.parseInt(stamp.group(1)) * 60000L + Integer.parseInt(stamp.group(2)) * 1000L;
        String digits = stamp.group(3);
        if (digits != null) {
            int place = 100;
            for (int i = 0; i < digits.length() && i < 3; i++, place /= 10) {
                ms += (digits.charAt(i) - '0') * place;
            }
        }
        return clamp(ms);
    }

    private static int clamp(long ms) {
        return (int) Math.max(0L, Math.min(ms, Integer.MAX_VALUE));
    }

    private static String translated(String line) {
        int split = line.indexOf('^');
        if (split <= 0 || split == line.length() - 1) return line;
        return line.substring(0, split).trim() + "\n" + line.substring(split + 1).trim();
    }
}
