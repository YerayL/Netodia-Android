// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import java.io.*;
import java.util.*;

/** Metadata-only fixtures. No playable recording or Android media APIs are needed. */
public final class AudioTagsTest {
    private static final byte[] SENTINEL = {(byte)255,(byte)251,(byte)144,0,1,2,3,4,5,6,7,8,9,10};
    private static int checks;

    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("Failed check #" + (checks+1));
        checks++;
    }

    private static byte[] raw(String text) throws Exception { return text.getBytes("ISO-8859-1"); }
    private static byte[] joined(byte[]... chunks) throws Exception {
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        for (byte[] part:chunks) out.write(part);
        return out.toByteArray();
    }
    private static byte[] int32(int n) {
        return new byte[]{(byte)(n>>24),(byte)(n>>16),(byte)(n>>8),(byte)n};
    }
    private static byte[] little(int n) { return int32(Integer.reverseBytes(n)); }
    private static byte[] sync(int n) {
        return new byte[]{(byte)(n>>21),(byte)(n>>14&127),(byte)(n>>7&127),(byte)(n&127)};
    }
    private static AudioTags parse(byte[] data) throws Exception {
        return AudioTags.read(new ByteArrayInputStream(data));
    }
    private static byte[] frame(String id,byte[] data) throws Exception {
        return joined(raw(id),int32(data.length),new byte[2],data);
    }
    private static byte[] id3(int version,byte[] data) throws Exception {
        return joined(raw("ID3"),new byte[]{(byte)version,0,0},sync(data.length),data,SENTINEL);
    }
    private static byte[] edit(byte[] before,Map<String,String> fields,byte[] jpeg) throws Exception {
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        AudioTags.rewrite(new ByteArrayInputStream(before),out,fields,jpeg);
        byte[] after=out.toByteArray();
        check(Arrays.equals(SENTINEL,Arrays.copyOfRange(after,after.length-SENTINEL.length,after.length)));
        return after;
    }
    private static void invalid(byte[] bytes) throws Exception {
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        try {
            AudioTags.rewrite(new ByteArrayInputStream(bytes),out,Collections.<String,String>emptyMap(),null);
            throw new AssertionError("Accepted incompatible or corrupt input");
        } catch (IOException expected) { check(out.size()==0); }
    }

    private static void tags() throws Exception {
        Map<String,String> edits=new LinkedHashMap<>();
        edits.put("TIT2","测试 A");
        edits.put("TPE1","作者");
        edits.put("TCON","示例分类");
        edits.put("TYER","2024");
        edits.put("COMM","备注");
        edits.put("USLT","[00:00.040]A\n[00:01.250]B");
        edits.put("TALB",new String(new char[200]).replace('\0','x'));
        for (int version:new int[]{3,4}) {
            byte[] before=id3(version,joined(frame("PRIV",raw("KEEP")),
                    frame("TXXX",raw("\0REPLAYGAIN_TRACK_GAIN\0-6.25 dB")),
                    frame("TXXX",raw("\0replaygain_track_peak\0" + "0.88"))));
            byte[] output=edit(before,edits,raw("FAKE_JPEG"));
            check(output[3]==version);
            String record=new String(output,"ISO-8859-1");
            check(record.contains("FAKE_JPEG") && record.contains("KEEP"));
            AudioTags meta=parse(output);
            check(meta.writable && meta.sampleRate==44100 && meta.channels==2);
            for (String key:edits.keySet()) check(edits.get(key).equals(meta.get(key)));
            check(meta.trackGain==-6.25f && meta.trackPeak==.88f);
            check(Float.isNaN(meta.albumPeak));
            byte[] changed=edit(output,Collections.singletonMap("TIT2","B"),null);
            check(parse(changed).get("TIT2").equals("B"));
            check(parse(changed).get("USLT").equals(edits.get("USLT")));
            check(new String(changed,"ISO-8859-1").contains("FAKE_JPEG"));
            byte[] cleared=edit(changed,Collections.singletonMap("USLT",""),new byte[0]);
            check(parse(cleared).get("USLT").isEmpty());
            check(!new String(cleared,"ISO-8859-1").contains("FAKE_JPEG"));
        }
        check(parse(edit(SENTINEL,edits,null)).get("TIT2").equals("测试 A"));
        byte[] sylt=joined(raw("\003und\002\001\0A\0"),int32(2350),raw("B\0"),int32(3090));
        check(parse(id3(3,frame("SYLT",sylt))).get("SYLT").equals("[00:02.350]A\n[00:03.090]B\n"));
        invalid(new byte[12]);
        invalid(id3(2,new byte[0]));
        invalid(joined(raw("ID3\003\0\0"),sync(9000000),SENTINEL));
        invalid(id3(3,joined(raw("TIT2"),int32(65535),new byte[2])));
        byte[] flagged=id3(4,new byte[0]);
        flagged[5]=(byte)128;
        invalid(flagged);
    }

    private static byte[] atom(String type,byte[] content) throws Exception {
        return joined(int32(8+content.length),raw(type),content);
    }

    private static void containers() throws Exception {
        byte[] album=raw("REPLAYGAIN_ALBUM_GAIN=+2.5 dB"), peak=raw("REPLAYGAIN_ALBUM_PEAK=1.04");
        byte[] words="LYRICS=测试".getBytes("UTF-8");
        byte[] comments=joined(little(0),little(3),little(album.length),album,little(peak.length),peak,
                little(words.length),words);
        AudioTags flac=parse(joined(raw("fLaC"),new byte[]{(byte)132,0,0,(byte)comments.length},comments));
        check(flac.albumGain==2.5f && flac.albumPeak==1.04f);
        check(flac.get("USLT").equals("测试") && !flac.writable);
        byte[] packet=joined(raw("OpusTags"),comments);
        AudioTags opus=parse(joined(raw("OggS"),new byte[22],new byte[]{1,(byte)packet.length},packet));
        check(opus.get("USLT").equals("测试") && opus.albumGain==2.5f);
        byte[] lyrics=atom("©lyr",atom("data",joined(new byte[8],raw("A"))));
        byte[] gain=atom("----",joined(atom("name",joined(new byte[4],raw("REPLAYGAIN_TRACK_GAIN"))),
                atom("data",joined(new byte[8],raw("-1.2 dB")))));
        byte[] list=atom("ilst",joined(lyrics,gain));
        AudioTags mp4=parse(joined(atom("ftyp",new byte[4]),atom("moov",atom("udta",atom("meta",joined(new byte[4],list))))));
        check(mp4.get("USLT").equals("A") && mp4.trackGain==-1.2f);
        AudioTags wav=parse(joined(raw("RIFF"),little(36),raw("WAVEfmt "),little(16),raw("\001\0\002\0"),
                little(48000),little(192000),raw("\004\0\020\0")));
        check(wav.channels==2 && wav.sampleRate==48000 && wav.depth==16);
    }

    public static void main(String[] args) throws Exception {
        tags();
        containers();
        System.out.println("AudioTags: "+checks+" checks passed");
    }
}
