// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import android.os.Build;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.Charset;
import java.util.Arrays;
import java.util.Map;
import javax.net.ssl.HttpsURLConnection;

/**
 * Netodia NCBL v3, from netodia-net/src/netease/{client/listening,ncbl}.rs.
 * One observed event per POST. No local log, replay queue, fallback or automatic retry.
 * The payload contains account credentials. This protocol must only travel over verified TLS.
 */
final class CloudListen {
    private CloudListen() {}
    private static final String ENDPOINT =
            "https://clientlog3.music.163.com/api/clientlog/encrypt/upload?multiupload=true";
    private static final String AGENT = "Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Safari/537.36 Chrome/91.0.4472.164 NeteaseMusicDesktop/3.1.35";
    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final BigInteger MODULUS = new BigInteger(
            "fd90bd466ff9bc8a3fec2fbcf263b90d5c564879fa5d7aab89b31c1d5cb4139d",16);

    interface Check { void check() throws IOException; }

    static String record(Track track,long heard,boolean completed,boolean started,long time) throws JSONException,IOException {
        if (track.cloudId()<=0 || heard<1000 || time<=0) throw new IOException(Lang.t("没有有效的播放时长"));
        long duration=Math.max(0,track.duration/1000);
        String id=Long.toString(track.cloudId());
        JSONObject row=new JSONObject().put("id",id).put("type","song").put("resource_time",duration)
                .put("source","list").put("sourceId",id).put("sourcetype","track").put("channel","netease")
                .put("mode","circulation").put("status","front").put("file",4).put("download",0)
                .put("is_listentogether",0).put("is_heart",0).put("rightSource",0).put("alg","")
                .put("resource_ratio","").put("musiceffect_id","").put("libra_abt","")
                .put("curStartChannel","").put("app_mode",started?2:1);
        if (!started) {
            long secs=duration>0?Math.min(duration,heard/1000):heard/1000;
            if (duration==0) row.put("resource_time",secs);
            row.put("time",secs).put("realtime",secs).put("end",completed?"playend":"interrupt");
        }
        return (time/1000)+(started?"\001_plv\001":"\001_pld\001")+row.toString();
    }

    static void send(Map<String,String> fields, Track track,long heard,boolean completed,
                     boolean started,long time,Check active) throws IOException {
        active.check();
        StringBuilder cookie=new StringBuilder();
        for(Map.Entry<String,String> part:fields.entrySet())
            cookie.append(part.getKey()).append('=').append(part.getValue()).append("; ");
        cookie.append("__remember_me=true");
        byte[] random=new byte[16];
        CloudSession.fillRandom(random);
        ByteBuffer nonce=ByteBuffer.wrap(random);
        String file="op_"+(10000+(nonce.getInt() & 0x7fffffff)%90000)+"_0_"+(1+(nonce.getInt()&0x7fffffffL));
        String boundary="netodia"+Long.toHexString(nonce.getLong());
        byte[] head=("--"+boundary+"\r\nContent-Disposition: form-data; name=\"file\"; filename=\""
                +file+"\"\r\nContent-Type: multipart/form-data\r\n\r\n").getBytes(UTF8);
        byte[] tail=("\r\n--"+boundary+"--\r\n").getBytes(UTF8);
        byte[] data=null;
        HttpsURLConnection connection=(HttpsURLConnection)new URL(ENDPOINT).openConnection();
        try {
            data=encode(new JSONObject(fields).toString().getBytes(UTF8),record(track,heard,completed,started,time));
            connection.setConnectTimeout(7000);
            connection.setReadTimeout(8000);
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setDoOutput(true);
            connection.setRequestMethod("POST");
            if (Build.VERSION.SDK_INT<21)
                connection.setSSLSocketFactory(new CloudCatalog.LegacyTls(connection.getSSLSocketFactory()));
            connection.setRequestProperty("Cookie",cookie.toString());
            connection.setRequestProperty("User-Agent",AGENT);
            connection.setRequestProperty("Referer","https://music.163.com/di");
            connection.setRequestProperty("Cache-Control","no-store");
            connection.setRequestProperty("Content-Type","multipart/form-data; boundary="+boundary);
            connection.setFixedLengthStreamingMode(head.length+data.length+tail.length);
            active.check();
            OutputStream out=connection.getOutputStream();
            try {
                active.check();
                out.write(head);
                out.write(data);
                out.write(tail);
            } finally { out.close(); }
            if(connection.getResponseCode()!=200) throw new IOException(Lang.t("云端未确认听歌记录"));
            InputStream in=connection.getInputStream();
            ByteArrayOutputStream result=new ByteArrayOutputStream();
            try {
                byte[] buf=new byte[2048];
                int count;
                while((count=in.read(buf))!=-1){
                    if(result.size()+count>65536)throw new IOException(Lang.t("回执过大"));
                    result.write(buf,0,count);
                }
            } finally { in.close(); }
            active.check();
            JSONObject reply=new JSONObject(result.toString("UTF-8"));
            JSONArray accepted=reply.getJSONObject("data").getJSONArray("successfiles");
            if(reply.optInt("code")==200)
                for(int i=0;i<accepted.length();i++)if(file.equals(accepted.optString(i)))return;
            throw new IOException(Lang.t("云端未确认听歌记录"));
        }catch(JSONException invalid){throw new IOException(Lang.t("无法处理听歌记录"));}
        finally{
            connection.disconnect();
            if(data!=null)Arrays.fill(data,(byte)0);
        }
    }

    private static byte[] encode(byte[] metadata,String record) throws IOException {
        byte[] key=new byte[32], uuid=new byte[16], sequence=new byte[2];
        CloudSession.fillRandom(key);
        CloudSession.fillRandom(uuid);
        CloudSession.fillRandom(sequence);
        // The upstream format constrains the first key byte and uses a version 4 UUID.
        while((key[0]&255)>0xa2)CloudSession.fillRandom(key);
        uuid[6]=(byte)((uuid[6]&15)|64);
        uuid[8]=(byte)((uuid[8]&63)|128);
        try {
            return encodeFile(metadata,record,key,uuid,(sequence[0]&255)|((sequence[1]&255)<<8));
        } finally { Arrays.fill(key,(byte)0); Arrays.fill(metadata,(byte)0); }
    }

    /** Pure byte encoding kept separate so the upstream synthetic interoperability vector can run offline. */
    static byte[] encodeFile(byte[] metadata,String record,byte[] key,byte[] uuid,int sequence) throws IOException {
        byte[] payload=record.getBytes(UTF8);
        int header=74+metadata.length;
        if(header>65535 || payload.length>32768-12 || key.length!=32 || uuid.length!=16)
            throw new IOException(Lang.t("听歌记录格式错误"));
        // Single raw Zstandard block, no compression or native dependency.
        int block=(payload.length<<3)|1;
        byte[] frame=ByteBuffer.allocate(12+payload.length).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0xfd2fb528).put((byte)0xa0).putInt(payload.length)
                .putShort((short)block).put((byte)(block>>>16)).put(payload).array();
        byte[] wrapped=new byte[32];
        byte[] bytes=new BigInteger(1,key).modPow(BigInteger.valueOf(65537),MODULUS).toByteArray();
        int count=Math.min(bytes.length,32);
        System.arraycopy(bytes,bytes.length-count,wrapped,32-count,count);
        apply(metadata,wrapped,uuid);
        apply(frame,key,uuid);
        return ByteBuffer.allocate(header+6+frame.length).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x4c42434e).putInt(3).putShort((short)header).put(uuid).put(wrapped)
                .putInt(sequence).putInt(sequence).putInt(frame.length+6)
                .putShort((short)0x4343).putShort((short)metadata.length).put(metadata)
                .putShort((short)frame.length).putInt(sequence).put(frame).array();
    }

    // IETF ChaCha20 for the wire format only. Android 4.x does not offer this cipher in JCA.
    private static void apply(byte[] data,byte[] key,byte[] uuid){
        int[] state=new int[16], x=new int[16];
        state[0]=0x61707865;state[1]=0x3320646e;state[2]=0x79622d32;state[3]=0x6b206574;
        ByteBuffer.wrap(key).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().get(state,4,8);
        ByteBuffer iv=ByteBuffer.wrap(uuid).order(ByteOrder.LITTLE_ENDIAN);
        state[13]=iv.getInt();state[14]=iv.getInt();state[15]=iv.getInt();
        state[12]=iv.getInt()>>>2;
        for(int at=0;at<data.length;at+=64){
            System.arraycopy(state,0,x,0,16);
            for(int round=0;round<10;round++){
                quarter(x,0,4,8,12);quarter(x,1,5,9,13);quarter(x,2,6,10,14);quarter(x,3,7,11,15);
                quarter(x,0,5,10,15);quarter(x,1,6,11,12);quarter(x,2,7,8,13);quarter(x,3,4,9,14);
            }
            for(int i=0;i<16;i++)x[i]+=state[i];
            for(int i=0;i<64 && at+i<data.length;i++)data[at+i]^=(byte)(x[i>>>2]>>>(8*(i&3)));
            state[12]++;
        }
        Arrays.fill(x,0);
        Arrays.fill(state,0);
    }

    private static void quarter(int[] x,int a,int b,int c,int d){
        x[a]+=x[b];x[d]=Integer.rotateLeft(x[d]^x[a],16);
        x[c]+=x[d];x[b]=Integer.rotateLeft(x[b]^x[c],12);
        x[a]+=x[b];x[d]=Integer.rotateLeft(x[d]^x[a],8);
        x[c]+=x[d];x[b]=Integer.rotateLeft(x[b]^x[c],7);
    }
}
