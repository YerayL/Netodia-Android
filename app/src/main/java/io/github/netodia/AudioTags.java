// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import android.content.Context;
import android.net.Uri;

import java.io.*;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Bounded metadata reader. The writer replaces selected fields in a new MP3 copy only. */
final class AudioTags {
    private static final int MAX_TAG = 8 * 1024 * 1024, MAX_TEXT = 512 * 1024;
    private static final Pattern GAIN = Pattern.compile("^[+-]?(?:[0-9]+\\.?[0-9]*|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?");
    final Map<String, String> fields = new LinkedHashMap<>();
    float trackGain = Float.NaN, albumGain = Float.NaN, trackPeak = Float.NaN, albumPeak = Float.NaN;
    int sampleRate, channels, depth;
    String format = "";
    boolean writable;

    static AudioTags inspect(Context context, Track track) throws IOException {
        Uri uri = Uri.parse(track.uri);
        if (track.isCloud() || !LocalLibrary.isLocal(uri)) throw new IOException(Lang.t("请使用本地音频"));
        InputStream in = context.getContentResolver().openInputStream(uri);
        if (in == null) throw new IOException(Lang.t("无法读取音频文件"));
        try { return read(in); } finally { in.close(); }
    }

    String get(String id) {
        String value = fields.get(id);
        return value == null ? "" : value;
    }

    static AudioTags read(InputStream source) throws IOException {
        AudioTags tags = new AudioTags();
        BufferedInputStream in = new BufferedInputStream(source, 16384);
        byte[] top = peek(in);
        boolean editable = true;
        if (prefix(top, "ID3")) {
            byte[] header = take(in, 10);
            int length = sync(header, 6);
            if (length > MAX_TAG) throw new IOException(Lang.t("ID3 标签过大"));
            editable = (header[3] == 3 || header[3] == 4) && header[5] == 0;
            if (header[3] >= 2 && header[3] <= 4 && (header[5] & 128) == 0) {
                if ((header[5] & 64) != 0 && header[3] >= 3) {
                    byte[] size = take(in, 4);
                    int n = header[3] == 4 ? sync(size, 0) : be(size, 0) + 4;
                    if (n < 4 || n > length) throw new IOException();
                    skip(in, n - 4);
                    length -= n;
                }
                tags.frames(in, header[3], length, null, null, false);
            } else skip(in, length);
            top = peek(in);
        }
        if (mpeg(top)) {
            tags.format = "MP3";
            tags.writable = editable;
            int hz = new int[]{44100,48000,32000}[(top[2] >> 2) & 3];
            tags.sampleRate = hz >> ((top[1] & 16) == 0 ? 2 : (top[1] & 8) == 0 ? 1 : 0);
            tags.channels = (top[3] & 192) == 192 ? 1 : 2;
        } else if (prefix(top, "fLaC")) {
            tags.format = "FLAC";
            tags.flac(in);
        } else if (prefix(top, "OggS")) {
            tags.format = "Ogg";
            tags.ogg(in);
        } else if (prefix(top, "RIFF")) {
            tags.format = "WAV";
            byte[] wave = take(in, 36);
            if (ascii(wave, 8, 8).equals("WAVEfmt ")) {
                tags.channels = le(wave, 22) & 0xffff;
                tags.sampleRate = le(wave, 24);
                tags.depth = (wave[34] & 255) + ((wave[35] & 255) << 8);
            }
        } else if (ascii(top, 4, 4).equals("ftyp")) {
            tags.format = "MPEG-4";
            tags.atoms(in, Long.MAX_VALUE, 0, new int[]{2048});
        }
        return tags;
    }

    private static boolean mpeg(byte[] h) {
        return (h[0] & 255) == 255 && (h[1] & 230) == 226 && (h[1] & 24) != 8
                && (h[2] & 240) != 240 && (h[2] & 12) != 12;
    }

    private static byte[] peek(BufferedInputStream in) throws IOException {
        in.mark(10);
        byte[] head = take(in, 10);
        in.reset();
        return head;
    }

    private static byte[] take(InputStream in, int n) throws IOException {
        if (n < 0 || n > MAX_TAG) throw new IOException(Lang.t("标签长度无效"));
        byte[] bytes = new byte[n];
        int p = 0;
        while (p < n) {
            int read = in.read(bytes, p, n - p);
            if (read <= 0) throw new EOFException();
            p += read;
        }
        return bytes;
    }

    private static void skip(InputStream in, long count) throws IOException {
        while (count > 0) {
            long n = in.skip(count);
            if (n <= 0) {
                if (in.read() < 0) throw new EOFException();
                n = 1;
            }
            count -= n;
        }
    }

    private static boolean prefix(byte[] src, String s) {
        if (src.length < s.length()) return false;
        for (int i = 0; i < s.length(); i++) if ((src[i] & 255) != s.charAt(i)) return false;
        return true;
    }

    private static String ascii(byte[] b, int i, int n) throws IOException {
        return new String(b, i, n, "ISO-8859-1");
    }

    private static int be(byte[] b, int i) {
        return b[i] << 24 | (b[i+1] & 255) << 16 | (b[i+2] & 255) << 8 | (b[i+3] & 255);
    }

    private static int le(byte[] b, int i) {
        return b[i+3] << 24 | (b[i+2] & 255) << 16 | (b[i+1] & 255) << 8 | (b[i] & 255);
    }

    private static int sync(byte[] b, int i) throws IOException {
        if ((be(b,i) & 0x80808080) != 0) throw new IOException(Lang.t("ID3 长度无效"));
        return b[i] << 21 | b[i+1] << 14 | b[i+2] << 7 | b[i+3];
    }

    private static void sync(DataOutputStream out, int n) throws IOException {
        for (int shift = 21; shift >= 0; shift -= 7) out.writeByte((n >>> shift) & 127);
    }

    private void frames(InputStream in, int version, int remaining, ByteArrayOutputStream keep,
                        Map<String,String> edits, boolean replaceCover) throws IOException {
        int h = version == 2 ? 6 : 10;
        int count = 0;
        while (remaining >= h) {
            if (++count > 4096) throw new IOException(Lang.t("ID3 帧数超限"));
            byte[] header = take(in, h);
            remaining -= h;
            if (header[0] == 0) break;
            String id = ascii(header, 0, version == 2 ? 3 : 4);
            int n = version == 2 ? (be(header, 2) & 0xffffff)
                    : version == 4 ? sync(header, 4) : be(header, 4);
            if (n < 0 || n > remaining || !id.matches("[A-Z0-9]{3,4}")) throw new IOException(Lang.t("ID3 帧无效"));
            remaining -= n;
            if (id.equals("TDRC")) id = "TYER";
            if (id.equals("ULT")) id = "USLT";
            if (id.equals("TXX")) id = "TXXX";
            if (keep != null) {
                if (edits.containsKey(id) || (replaceCover && id.equals("APIC"))
                        || (edits.containsKey("USLT") && id.equals("SYLT"))) {
                    skip(in, n);
                } else {
                    keep.write(header);
                    transfer(in, keep, n);
                }
            } else if (n > 0 && n <= MAX_TEXT && (version == 2 || header[9] == 0)
                    && (id.startsWith("T") || id.equals("USLT") || id.equals("SYLT") || id.equals("COMM"))) {
                decode(id, take(in, n));
            } else skip(in, n);
        }
        skip(in, remaining);
    }

    private static int terminator(byte[] data, int start, int width) {
        for (int p = start; p + width <= data.length; p += width) {
            if (data[p] == 0 && (width == 1 || data[p+1] == 0)) return p;
        }
        return data.length;
    }

    private void decode(String id, byte[] data) throws IOException {
        int enc = data[0];
        if (enc < 0 || enc > 3) return;
        String charset = new String[]{"ISO-8859-1","UTF-16","UTF-16BE","UTF-8"}[enc];
        int width = (enc == 1 || enc == 2) ? 2 : 1;
        boolean synced = id.equals("SYLT");
        int start = synced ? 6 : id.equals("USLT") || id.equals("COMM") ? 4 : 1;
        if (start >= data.length) return;
        String name = "";
        if (start > 1 || id.equals("TXXX")) {
            int end = terminator(data, start, width);
            name = new String(data, start, end - start, charset);
            if (enc == 1 && end >= start + 2 && data[start] == -1 && data[start+1] == -2) charset = "UTF-16LE";
            start = end + width;
        }
        if (start >= data.length) return;
        if (synced) {
            if (data[4] != 2) return;
            StringBuilder lrc = new StringBuilder();
            while (start < data.length && lrc.length() < MAX_TEXT) {
                int end = terminator(data, start, width);
                if (end + width + 4 > data.length) break;
                String part = new String(data, start, end - start, charset).replace("\ufeff", "").trim();
                int ms = be(data, end + width);
                if (ms >= 0 && !part.isEmpty()) lrc.append(Lyrics.stamp(ms)).append(part).append('\n');
                start = end + width + 4;
            }
            if (lrc.length() > 0) fields.put("SYLT", lrc.toString());
            return;
        }
        String value = new String(data, start, data.length-start, charset).replace("\ufeff", "").trim();
        if (id.equals("TXXX")) comment(name, value);
        else if (!value.isEmpty()) fields.put(id, value.replace('\0', '/'));
    }

    private static float value(String text) {
        Matcher m = GAIN.matcher(text.trim());
        if (!m.find()) return Float.NaN;
        try {
            float value = Float.parseFloat(m.group());
            return Float.isInfinite(value) ? Float.NaN : value;
        } catch (NumberFormatException bad) { return Float.NaN; }
    }

    private void comment(String raw, String value) {
        String name = raw.trim().toUpperCase(Locale.US);
        switch (name) {
            case "REPLAYGAIN_TRACK_GAIN": trackGain = value(value); break;
            case "REPLAYGAIN_ALBUM_GAIN": albumGain = value(value); break;
            case "REPLAYGAIN_TRACK_PEAK": trackPeak = value(value); break;
            case "REPLAYGAIN_ALBUM_PEAK": albumPeak = value(value); break;
            case "LYRICS": case "UNSYNCEDLYRICS": case "UNSYNCED LYRICS": fields.put("USLT",value); break;
            case "SYNCEDLYRICS": fields.put("SYLT",value); break;
            case "TITLE": fields.put("TIT2",value); break;
            case "ARTIST": fields.put("TPE1",value); break;
            case "ALBUM": fields.put("TALB",value); break;
            case "GENRE": fields.put("TCON",value); break;
            case "DATE": case "YEAR": fields.put("TYER",value); break;
            case "TRACKNUMBER": fields.put("TRCK",value); break;
            case "ALBUMARTIST": fields.put("TPE2",value); break;
            case "COMPOSER": fields.put("TCOM",value); break;
        }
    }

    private void vorbis(byte[] bytes, int start) throws IOException {
        int i = start;
        if (i + 4 > bytes.length) return;
        int vendor = le(bytes, i);
        if (vendor < 0 || vendor > bytes.length - i - 8) return;
        i += vendor + 4;
        int count = Math.min(4096, le(bytes, i));
        i += 4;
        for (int k=0; k < count && i + 4 <= bytes.length; k++) {
            int size = le(bytes, i);
            i += 4;
            if (size < 0 || size > bytes.length - i) return;
            if (size <= MAX_TEXT) {
                String value = new String(bytes, i, size, "UTF-8");
                int split = value.indexOf('=');
                if (split > 0) comment(value.substring(0, split), value.substring(split+1));
            }
            i += size;
        }
    }

    private void flac(InputStream in) throws IOException {
        skip(in, 4);
        for (int i=0; i<128; i++) {
            byte[] h = take(in,4);
            int type = h[0] & 127, size = be(h,0) & 0xffffff;
            if (type == 0 && size == 34) {
                int packed = be(take(in, size), 10);
                sampleRate = packed >>> 12;
                channels = ((packed >>> 9)&7) + 1;
                depth = ((packed >>> 4)&31) + 1;
            } else if (type == 4 && size <= 2 * MAX_TEXT) {
                vorbis(take(in,size),0);
                return;
            } else skip(in,size);
            if ((h[0] & 128) != 0) return;
        }
    }

    private void ogg(InputStream in) throws IOException {
        ByteArrayOutputStream packet = new ByteArrayOutputStream();
        for (int page=0; page<20; page++) {
            byte[] header = take(in,27);
            if (!prefix(header,"OggS")) return;
            for (byte entry : take(in,header[26]&255)) {
                int length = entry&255;
                packet.write(take(in,length));
                if (packet.size()>2 * MAX_TEXT) return;
                if (length == 255) continue;
                byte[] bytes = packet.toByteArray();
                if (prefix(bytes,"OpusTags")) { vorbis(bytes,8); return; }
                if (prefix(bytes,"\003vorbis")) { vorbis(bytes,7); return; }
                if (prefix(bytes,"OpusHead")) format = "Opus";
                else if (prefix(bytes,"\001vorbis")) format = "Vorbis";
                else return;
                packet.reset();
            }
        }
    }

    // MPEG-4 iTunes metadata, including ©lyr and the freeform ReplayGain entries.
    private void atoms(InputStream in, long remaining, int depth, int[] budget) throws IOException {
        if (depth > 6) return;
        while (remaining >= 8 && --budget[0] > 0) {
            byte[] h;
            try { h = take(in,8); } catch (EOFException end) { return; }
            long total = be(h,0) & 0xffffffffL;
            if (total < 8 || total > remaining) return;
            String type = ascii(h,4,4);
            remaining -= total;
            long size = total - 8;
            if (type.equals("moov") || type.equals("udta") || type.equals("meta") || type.equals("ilst")) {
                if (type.equals("meta")) {
                    if (size < 4) return;
                    skip(in,4);
                    size -= 4;
                }
                atoms(in,size,depth+1,budget);
                return;
            }
            if ((type.equals("©lyr") || type.equals("----")) && size <= MAX_TEXT) {
                byte[] bytes = take(in,(int)size);
                String key = type.equals("©lyr") ? "LYRICS" : "";
                for (int j=0;j+12<=bytes.length;) {
                    int n = be(bytes,j);
                    if (n<12 || n>bytes.length-j) break;
                    String tag = ascii(bytes,j+4,4);
                    if (tag.equals("name")) key=new String(bytes,j+12,n-12,"UTF-8");
                    if (tag.equals("data") && n>=16) comment(key,new String(bytes,j+16,n-16,"UTF-8"));
                    j+=n;
                }
            } else skip(in,size);
        }
    }

    private static void transfer(InputStream in, OutputStream out, long length) throws IOException {
        byte[] buf = new byte[16384];
        while (length != 0) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            int n = in.read(buf,0,(int)(length < 0 ? buf.length : Math.min(buf.length,length)));
            if (n <= 0) {
                if (length > 0) throw new EOFException();
                break;
            }
            out.write(buf,0,n);
            if (length > 0) length -= n;
        }
    }

    private static void frame(DataOutputStream out, String id, int version, byte[] data) throws IOException {
        out.writeBytes(id);
        if (version == 4) sync(out, data.length);
        else out.writeInt(data.length);
        out.writeShort(0);
        out.write(data);
    }

    /** Caller supplies a distinct, empty output. Input is never opened for writing. */
    static void rewrite(InputStream source, OutputStream target, Map<String,String> edits, byte[] jpeg)
            throws IOException {
        BufferedInputStream in = new BufferedInputStream(source);
        ByteArrayOutputStream frames = new ByteArrayOutputStream();
        int version = 3;
        byte[] head = peek(in);
        if (prefix(head,"ID3")) {
            version = head[3];
            int size = sync(head,6);
            if ((version != 3 && version != 4) || head[5] != 0 || size > MAX_TAG) {
                throw new IOException(Lang.t("暂不支持此版本的 ID3 标签"));
            }
            skip(in,10);
            new AudioTags().frames(in,version,size,frames,edits,jpeg!=null);
        }
        if (!mpeg(peek(in))) throw new IOException(Lang.t("仅支持标准 MP3 文件"));
        DataOutputStream body = new DataOutputStream(frames);
        for (Map.Entry<String,String> pair : edits.entrySet()) {
            String key = pair.getKey(), value = pair.getValue();
            if (value.isEmpty() || !key.matches("T[A-Z0-9]{3}|COMM|USLT")) continue;
            if (key.equals("TYER") && version == 4) key = "TDRC";
            ByteArrayOutputStream text = new ByteArrayOutputStream();
            text.write(version == 4 ? 3 : 1);
            if (key.equals("USLT") || key.equals("COMM")) {
                text.write(new byte[]{'u','n','d'});
                if (version == 3) text.write(new byte[]{-2,-1,0});
                text.write(0);
            }
            text.write(value.getBytes(version == 4 ? "UTF-8" : "UTF-16"));
            frame(body,key,version,text.toByteArray());
        }
        if (jpeg != null && jpeg.length > 0) {
            ByteArrayOutputStream apic = new ByteArrayOutputStream();
            apic.write("\0image/jpeg\0\003\0".getBytes("ISO-8859-1"));
            apic.write(jpeg);
            frame(body,"APIC",version,apic.toByteArray());
        }
        if (frames.size() > MAX_TAG) throw new IOException(Lang.t("标签过大，请更换封面"));
        DataOutputStream out = new DataOutputStream(target);
        out.writeBytes("ID3");
        out.writeByte(version);
        out.writeShort(0);
        sync(out, frames.size());
        frames.writeTo(out);
        transfer(in,out,-1);
        out.flush();
    }
}
