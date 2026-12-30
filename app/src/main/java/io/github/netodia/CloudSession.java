// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import android.annotation.SuppressLint;
import android.os.Build;
import android.util.Base64;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.Charset;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.GZIPInputStream;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLException;

/**
 * In-memory login for one account, ported from netodia-net/src/netease/{client,crypto}.rs.
 * Only fixed NetEase hosts receive cookies, including the separately opt-in listening endpoint.
 * Network calls belong on a worker.
 */
final class CloudSession {
    private static final String SITE = "https://music.163.com/";
    private static final String EAPI_HOST = "https://interfacepc.music.163.com/";
    private static final String QR_KEY = "/api/login/qrcode/unikey";
    private static final String QR_CHECK = "/api/login/qrcode/client/login";
    private static final String PHONE_LOGIN = "/api/w/login/cellphone";
    private static final String EMAIL_LOGIN = "/api/w/login";
    private static final String APP = "3.1.17.204416";
    private static final String OS = "Microsoft-Windows-10-Professional-build-19045-64bit";
    private static final String EAPI_AGENT = "NeteaseMusic 9.0.90/5038 (iPhone; iOS 16.2; zh_CN)";
    private static final String WEB_AGENT = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36 Edg/124.0.0.0";
    private static final int RESPONSE_LIMIT = 2 * 1024 * 1024;
    private static final Charset UTF8 = Charset.forName("UTF-8");
    @SuppressLint("TrulyRandom") // Jelly Bean reads /dev/urandom in randomBytes() below.
    private static final SecureRandom RANDOM = Build.VERSION.SDK_INT >= 19 ? new SecureRandom() : null;

    // Pre-KitKat builds can have an unseeded platform PRNG. Read from the
    // system entropy source directly, without changing app-wide providers.
    private static void randomBytes(byte[] out) {
        if (RANDOM != null) {
            RANDOM.nextBytes(out);
            return;
        }
        try {
            java.io.DataInputStream source = new java.io.DataInputStream(
                    new java.io.FileInputStream("/dev/urandom"));
            try { source.readFully(out); } finally { source.close(); }
        } catch (IOException ex) {
            throw new IllegalStateException(Lang.t("无法获取安全随机数"));
        }
    }

    private final Map<String, String> cookies = new TreeMap<>();
    private String deviceId = randomHex(26, true);
    private final String clientId = randomString("abcdefghijklmnopqrstuvwxyz", 6)
            + "." + System.currentTimeMillis() + ".01.0";
    private String pendingKey;
    private long generation;

    static final class AuthException extends IOException {
        AuthException() { super(Lang.t("登录已失效，请重新扫码")); }
    }

    /** Only locally defined messages are safe to present to the user. */
    static final class LoginException extends IOException {
        private LoginException(String message) { super(message); }
        private LoginException() { this(Lang.t("登录未获确认，请在网易云音乐完成验证或改用扫码登录")); }
    }

    static final class Profile {
        final long userId;
        final String nickname, avatar;

        private Profile(JSONObject value) {
            userId = value.optLong("userId");
            nickname = value.isNull("nickname") ? Lang.t("网易云用户") : value.optString("nickname");
            avatar = CloudCatalog.normalizeCover(value.optString("avatarUrl"));
        }
    }

    synchronized boolean isSignedIn() {
        return cookies.containsKey("MUSIC_U");
    }

    /** Invalidates all pending requests, including polls for a dismissed or replaced QR code. */
    synchronized void logout() {
        generation++;
        cookies.clear();
        pendingKey = null;
    }

    /** Call on a worker, then call logout() even if the server cannot be reached. */
    void revoke() throws IOException {
        request("/api/logout", new JSONObject());
    }

    /** The listening endpoint receives a distinct allowlist, never the full cookie jar. */
    void reportListening(android.content.Context app, Track track, long heard, boolean completed,
                         boolean started, long observedAt) throws IOException {
        Map<String,String> fields = new TreeMap<>();
        final long current;
        synchronized (this) {
            current = authenticatedGeneration();
            for (String name : new String[]{"MUSIC_U","JSESSIONID-WYYY","NMTID","__csrf","clientSign"})
                fields.put(name,cookies.containsKey(name)?cookies.get(name):"");
            fields.put("deviceId",deviceId);
            fields.put("WNMCID",clientId);
        }
        fields.put("appver","3.1.35.205293");
        fields.put("os","pc");
        fields.put("osver",OS);
        fields.put("channel","netease");
        fields.put("mode","Netodia");
        fields.put("WEVNSM","1.0.0");
        fields.put("_iuqxldmzr_","33");
        fields.put("_ntes_nnid",",");
        fields.put("_ntes_nuid","");
        fields.put("ntes_kaola_ad","1");
        try {
            CloudListen.send(fields,track,heard,completed,started,observedAt,()->{
                synchronized(CloudSession.this) { checkGeneration(current); }
                CloudMusic.ensure(this);
                if(!app.getSharedPreferences("ui",0).getBoolean("reportListening",false))
                    throw new InterruptedIOException();
            });
        } finally { fields.clear(); }
    }

    static void fillRandom(byte[] bytes) { randomBytes(bytes); }

    /** Secret. Never log it or write it to unencrypted storage. Excludes pending QR keys. */
    synchronized String exportSession() {
        if (!isSignedIn()) return "";
        Map<String, String> values = new TreeMap<>(cookies);
        values.put("deviceId", deviceId);
        return new JSONObject(values).toString();
    }

    /** Accepts only the app's own decrypted export. Confirm with profile() before showing it. */
    synchronized void restoreSession(String exported) throws IOException {
        logout();
        if (exported == null || exported.length() > 32768) throw new AuthException();
        try {
            JSONObject obj = new JSONObject(exported);
            String device = obj.optString("deviceId");
            if (!device.matches("[0-9A-F]{52}")) throw new AuthException();
            Map<String, String> restored = new TreeMap<>();
            Iterator<?> keys = obj.keys();
            while (keys.hasNext()) {
                String name = (String) keys.next();
                if ("deviceId".equals(name)) continue;
                Object value = obj.opt(name);
                if (!(value instanceof String) || !validCookie(name, (String) value)) throw new AuthException();
                restored.put(name, (String) value);
            }
            if (!restored.containsKey("MUSIC_U")) throw new AuthException();
            deviceId = device;
            cookies.putAll(restored);
        } catch (JSONException invalid) {
            throw new AuthException();
        }
    }

    /**
     * One interactive attempt, on a worker. The password array is consumed and cleared.
     * No automatic retries. Only a confirmed session with a valid profile may be retained.
     */
    Profile signIn(String account, String countryCode, char[] password, boolean email) throws IOException {
        final long attempt;
        JSONObject fields = new JSONObject();
        try {
            synchronized (this) {
                if (isSignedIn()) throw new LoginException(Lang.t("请先退出当前账号"));
                logout();
                attempt = generation;
            }
            String name = account == null ? "" : account.trim();
            if (password == null || password.length == 0) throw new LoginException(Lang.t("请输入密码"));
            if (email) {
                if (!name.matches("[^\\s@]+@[^\\s@]+")) throw new LoginException(Lang.t("请输入完整邮箱地址"));
                fields.put("type", "0").put("username", name).put("rememberLogin", "true");
            } else {
                String region = countryCode == null ? "" : countryCode.trim().replaceFirst("^\\+", "");
                if (!region.matches("[0-9]+") || !name.matches("[0-9]+")) {
                    throw new LoginException(Lang.t("请分别填写国家或地区代码和手机号"));
                }
                fields.put("type", "1").put("phone", name).put("countrycode", region).put("remember", "true");
            }
            fields.put("https", "true").put("password", loginDigest(password));
        } catch (JSONException | GeneralSecurityException invalid) {
            throw new LoginException(Lang.t("无法创建登录请求，请改用扫码登录"));
        } finally {
            if (password != null) Arrays.fill(password, '\0');
        }

        boolean confirmed = false;
        try {
            try {
                send(email ? EMAIL_LOGIN : PHONE_LOGIN, fields, attempt, email);
            } finally { fields.remove("password"); }
            synchronized (this) {
                checkGeneration(attempt);
                if (!isSignedIn()) throw new LoginException();
            }
            Profile result = profile();
            synchronized (this) {
                checkGeneration(attempt);
                confirmed = true;
            }
            return result;
        } catch (LoginException failure) {
            throw failure;
        } catch (AuthException denied) {
            throw new LoginException();
        } catch (SSLException failure) {
            throw new SSLException(Lang.t("安全连接失败，请检查系统日期和证书"));
        } catch (IOException failure) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            throw new IOException(Lang.t("未能完成登录，请检查网络或改用扫码登录"));
        } finally {
            synchronized (this) {
                if (!confirmed && attempt == generation) logout();
            }
        }
    }

    // Matches upstream's password field on the wire. Never convert the password to a String.
    private static String loginDigest(char[] password) throws GeneralSecurityException, LoginException {
        ByteBuffer encoded = ByteBuffer.allocate(password.length * 3);
        byte[] digest = null;
        try {
            if (!UTF8.newEncoder().encode(CharBuffer.wrap(password), encoded, true).isUnderflow()) {
                throw new LoginException(Lang.t("无法读取密码，请重新输入"));
            }
            MessageDigest md = MessageDigest.getInstance("MD5");
            md.update(encoded.array(), 0, encoded.position());
            digest = md.digest();
            return hex(digest, false);
        } finally {
            Arrays.fill(encoded.array(), (byte) 0);
            if (digest != null) Arrays.fill(digest, (byte) 0);
        }
    }

    String qrKey() throws IOException {
        final long attempt;
        synchronized (this) {
            if (isSignedIn()) throw new IOException(Lang.t("请先退出当前账号"));
            logout();
            attempt = generation;
        }
        JSONObject payload = new JSONObject();
        try {
            payload.put("type", 3);
        } catch (JSONException invalid) {
            throw new IOException(Lang.t("无法创建扫码请求"));
        }
        JSONObject response = send(QR_KEY, payload, attempt, true);
        String key = response.optString("unikey");
        if (!key.matches("[A-Za-z0-9_.~-]{8,512}")) throw new IOException(Lang.t("无法获取二维码，请重试"));
        synchronized (this) {
            checkGeneration(attempt);
            pendingKey = key;
        }
        return key;
    }

    /** Render locally. Do not load this URL with a browser, image server or external QR service. */
    static String qrUrl(String key) {
        if (key == null || !key.matches("[A-Za-z0-9_.~-]{8,512}")) throw new IllegalArgumentException();
        return SITE + "login?codekey=" + key;
    }

    /** 800 expired, 801 waiting, 802 scanned, 803 authorized. */
    int qrCheck(String key) throws IOException {
        final long attempt;
        synchronized (this) {
            if (pendingKey == null || !pendingKey.equals(key)) throw new InterruptedIOException();
            attempt = generation;
        }
        JSONObject payload = new JSONObject();
        try {
            payload.put("type", 3).put("key", key);
        } catch (JSONException invalid) {
            throw new IOException(Lang.t("无法确认扫码请求"));
        }
        return send(QR_CHECK, payload, attempt, true).optInt("code");
    }

    Profile profile() throws IOException {
        JSONObject value = request("/api/nuser/account/get", new JSONObject()).optJSONObject("profile");
        if (value == null || value.optLong("userId") <= 0) throw new AuthException();
        return new Profile(value);
    }

    /** Authenticated WEAPI call. Only a relative /api/... path is accepted, never a complete URL. */
    JSONObject request(String path, JSONObject payload) throws IOException {
        if (path == null || path.length() > 200 || !path.matches("/api/[a-zA-Z0-9_/-]+")
                || path.contains("//") || path.startsWith("/api/login/") || path.startsWith(EMAIL_LOGIN)) {
            throw new IOException(Lang.t("无效的请求路径"));
        }
        return send(path, payload, authenticatedGeneration(), false);
    }

    /** Only these authenticated catalog endpoints use the same EAPI transport as the QR flow. */
    JSONObject eapi(String path, JSONObject payload) throws IOException {
        if (!"/api/v6/playlist/detail".equals(path) && !"/api/cloudsearch/pc".equals(path)
                && !"/api/song/lyric".equals(path)) throw new IOException(Lang.t("无效的请求路径"));
        return send(path, payload, authenticatedGeneration(), true);
    }

    private synchronized long authenticatedGeneration() throws AuthException {
        if (!isSignedIn()) throw new AuthException();
        return generation;
    }

    private void checkGeneration(long current) throws InterruptedIOException {
        if (current != generation || Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
    }

    private JSONObject send(String path, JSONObject input, long current, boolean useEapi) throws IOException {
        final Map<String, String> context;
        final String device;
        synchronized (this) {
            checkGeneration(current);
            context = new TreeMap<>(cookies);
            device = deviceId;
        }
        String url = (useEapi ? EAPI_HOST + "eapi/" : SITE + "weapi/") + path.substring(5);
        HttpsURLConnection connection = (HttpsURLConnection) new URL(url).openConnection();
        try {
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(12000);
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setDoOutput(true);
            connection.setRequestMethod("POST");
            if (Build.VERSION.SDK_INT < 21) {
                connection.setSSLSocketFactory(new CloudCatalog.LegacyTls(connection.getSSLSocketFactory()));
            }
            connection.setRequestProperty("User-Agent", useEapi ? EAPI_AGENT : WEB_AGENT);
            if (!useEapi) connection.setRequestProperty("Referer", SITE);
            connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            connection.setRequestProperty("Cache-Control", "no-store");
            connection.setRequestProperty("Accept-Encoding", "identity");
            JSONObject body = input == null ? new JSONObject() : new JSONObject(input.toString());
            body.put("e_r", false);
            connection.setRequestProperty("Cookie", buildContext(context, device, body, useEapi));
            byte[] form = (useEapi ? encodeEapi(path, body.toString()) : weapi(body.toString())).getBytes(UTF8);
            connection.setFixedLengthStreamingMode(form.length);
            synchronized (this) { checkGeneration(current); }
            try {
                OutputStream out = connection.getOutputStream();
                try { out.write(form); } finally { out.close(); }
            } finally { Arrays.fill(form, (byte) 0); }
            boolean login = PHONE_LOGIN.equals(path) || EMAIL_LOGIN.equals(path);
            int status = connection.getResponseCode();
            if (login && status >= 400 && status < 500) throw new LoginException();
            if (status == 401) throw new AuthException();
            if (status != 200) throw new IOException(Lang.t("云音乐服务暂时不可用（HTTP ") + status + Lang.t("）"));
            if (connection.getContentLength() > RESPONSE_LIMIT) throw new IOException(Lang.t("云音乐数据过大"));
            JSONObject result = decode(read(connection.getInputStream()), useEapi);
            int code = result.optInt("code", -1);
            boolean poll = QR_CHECK.equals(path);
            synchronized (this) {
                checkGeneration(current);
                if (login && code != 200) {
                    if (code == 502) throw new LoginException(Lang.t("请检查账号和密码，或改用扫码登录"));
                    throw new LoginException();
                }
                if (code == 301 || code == 401) throw new AuthException();
                if (poll ? code < 800 || code > 803 : code != 200) {
                    throw new IOException(Lang.t("云音乐服务未接受请求（") + code + Lang.t("）"));
                }
                if (code == 800) {
                    logout();
                } else {
                    mergeCookies(connection, !QR_KEY.equals(path) && (!poll || code == 803));
                    if (code == 803) {
                        pendingKey = null;
                        generation++;
                        if (!isSignedIn()) throw new AuthException();
                    }
                }
            }
            return result;
        } catch (JSONException | GeneralSecurityException invalid) {
            // JSON errors may include response bodies, so do not propagate their text or cause.
            throw new IOException(Lang.t("无法处理云音乐登录数据"));
        } finally {
            connection.disconnect();
        }
    }

    private String buildContext(Map<String, String> jar, String device, JSONObject body, boolean useEapi)
            throws JSONException {
        long now = System.currentTimeMillis();
        String csrf = jar.containsKey("__csrf") ? jar.get("__csrf") : "";
        jar.put("os", "pc");
        jar.put("appver", APP);
        jar.put("osver", OS);
        jar.put("channel", "netease");
        jar.put("versioncode", "140");
        jar.put("mobilename", "");
        jar.put("resolution", "1920x1080");
        jar.put("deviceId", device);
        jar.put("buildver", Long.toString(now / 1000));
        jar.put("__csrf", csrf);
        if (useEapi) {
            JSONObject header = new JSONObject(jar);
            header.put("requestId", now + "_0" + randomString("0123456789", 3));
            body.put("header", header);
        } else {
            body.put("csrf_token", csrf);
        }
        String nuid = randomHex(32, false);
        jar.put("_ntes_nuid", nuid);
        jar.put("_ntes_nnid", nuid + "," + now);
        jar.put("WNMCID", clientId);
        jar.put("__remember_me", "true");
        jar.put("ntes_kaola_ad", "1");
        jar.put("WEVNSM", "1.0.0");
        if (!jar.containsKey("MUSIC_U") && !jar.containsKey("MUSIC_A")) jar.put("MUSIC_A", "");
        StringBuilder header = new StringBuilder();
        for (Map.Entry<String, String> pair : jar.entrySet()) {
            if (header.length() > 0) header.append("; ");
            header.append(pair.getKey()).append('=').append(pair.getValue());
        }
        return header.toString();
    }

    private static boolean validCookie(String name, String value) {
        if (!("MUSIC_U".equals(name) || "__csrf".equals(name) || "NMTID".equals(name)
                || "MUSIC_A".equals(name) || "MUSIC_R_T".equals(name))) return false;
        if (value.isEmpty() || value.length() > 8192) return false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c <= 32 || c >= 127 || c == ';' || c == ',' || c == '\\' || c == '"') return false;
        }
        return true;
    }

    private void mergeCookies(HttpsURLConnection connection, boolean authorized) {
        for (Map.Entry<String, List<String>> field : connection.getHeaderFields().entrySet()) {
            if (!"Set-Cookie".equalsIgnoreCase(field.getKey())) continue;
            for (String header : field.getValue()) {
                String[] parts = header.split(";");
                if (parts.length == 0) continue;
                int split = parts[0].indexOf('=');
                if (split <= 0) continue;
                String name = parts[0].substring(0, split).trim();
                if ("MUSIC_U".equals(name) && !authorized) continue;
                String value = parts[0].substring(split + 1).trim();
                boolean expired = value.isEmpty();
                for (String attr : parts) expired |= "Max-Age=0".equalsIgnoreCase(attr.trim());
                if (expired) cookies.remove(name);
                else if (validCookie(name, value)) cookies.put(name, value);
            }
        }
    }

    private static byte[] read(InputStream input) throws IOException {
        try {
            ByteArrayOutputStream data = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                if (data.size() + count > RESPONSE_LIMIT) throw new IOException(Lang.t("云音乐数据过大"));
                data.write(buffer, 0, count);
            }
            return data.toByteArray();
        } finally { input.close(); }
    }

    private static JSONObject decode(byte[] raw, boolean useEapi)
            throws IOException, JSONException, GeneralSecurityException {
        if (raw.length >= 2 && raw[0] == 31 && raw[1] == (byte) 139) {
            raw = read(new GZIPInputStream(new ByteArrayInputStream(raw)));
        }
        try {
            return new JSONObject(new String(raw, UTF8));
        } catch (JSONException invalid) {
            if (!useEapi) throw invalid;
            byte[] plain = qrCipher(Cipher.DECRYPT_MODE, raw);
            if (plain.length >= 2 && plain[0] == 31 && plain[1] == (byte) 139) {
                plain = read(new GZIPInputStream(new ByteArrayInputStream(plain)));
            }
            return new JSONObject(new String(plain, UTF8));
        }
    }

    // Fixed wire encodings from the upstream client. TLS protects the transport.
    // Never use these protocol constants or encodings for local credential storage.
    @SuppressLint("GetInstance")
    private static byte[] qrCipher(int mode, byte[] data) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/ECB/PKCS5Padding");
        cipher.init(mode, new SecretKeySpec("e82ckenh8dichen8".getBytes(UTF8), "AES"));
        return cipher.doFinal(data);
    }

    private static String encodeEapi(String path, String text) throws GeneralSecurityException {
        String message = "nobody" + path + "use" + text + "md5forencrypt";
        String digest = hex(MessageDigest.getInstance("MD5").digest(message.getBytes(UTF8)), false);
        String payload = path + "-36cd479b6b5-" + text + "-36cd479b6b5-" + digest;
        return "params=" + hex(qrCipher(Cipher.ENCRYPT_MODE, payload.getBytes(UTF8)), true);
    }

    private static String webEncrypt(String text, String key) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key.getBytes(UTF8), "AES"),
                new IvParameterSpec("0102030405060708".getBytes(UTF8)));
        return Base64.encodeToString(cipher.doFinal(text.getBytes(UTF8)), Base64.NO_WRAP);
    }

    private static final BigInteger WEB_PUBLIC_MODULUS = new BigInteger(
            "e0b509f6259df8642dbc35662901477df22677ec152b5ff68ace615bb7b72515"
            + "2b3ab17a876aea8a5aa76d2e417629ec4ee341f56135fccf695280104e0312ec"
            + "bda92557c93870114af6c9d05c4f7f0c3685b7a46bee255932575cce10b424d8"
            + "13cfe4875d3e82047b97ddef52741d546b8e289dc6935b3ece0462db0a22b8e7", 16);

    private static String weapi(String text) throws GeneralSecurityException, IOException {
        String key = randomString("abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789", 16);
        String params = webEncrypt(webEncrypt(text, "0CoJUm6Qyw8W8jud"), key);
        byte[] reversed = new StringBuilder(key).reverse().toString().getBytes(UTF8);
        String wrapped = new BigInteger(1, reversed).modPow(BigInteger.valueOf(65537), WEB_PUBLIC_MODULUS).toString(16);
        StringBuilder form = new StringBuilder("params=");
        form.append(URLEncoder.encode(params, "UTF-8")).append("&encSecKey=");
        for (int i = wrapped.length(); i < 256; i++) form.append('0');
        return form.append(wrapped).toString();
    }

    private static String randomHex(int count, boolean upper) {
        byte[] bytes = new byte[count];
        randomBytes(bytes);
        return hex(bytes, upper);
    }

    private static String randomString(String chars, int length) {
        StringBuilder value = new StringBuilder(length);
        int bound = 256 - 256 % chars.length();
        byte[] batch = new byte[length + 8];
        while (value.length() < length) {
            randomBytes(batch);
            for (byte b : batch) {
                int n = b & 255;
                if (n < bound) value.append(chars.charAt(n % chars.length()));
                if (value.length() == length) break;
            }
        }
        return value.toString();
    }

    private static String hex(byte[] bytes, boolean upper) {
        String chars = upper ? "0123456789ABCDEF" : "0123456789abcdef";
        StringBuilder result = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) result.append(chars.charAt((b & 255) >>> 4)).append(chars.charAt(b & 15));
        return result.toString();
    }
}

