// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.List;

/**
 * JVM test using synthetic JSON only. Put a working org.json jar before the Android
 * SDK's android.jar on the runtime classpath. No network, account, or media is used.
 */
public final class CloudTest {
    private static final long ID = 4294967297L;
    private static final String HOST = "fixture.music.126.net";
    private static final String URL = "https://" + HOST + "/placeholder";
    private static int checks;

    private static void equal(Object expected, Object actual) {
        if (!expected.equals(actual)) throw new AssertionError(expected + " != " + actual);
        checks++;
    }

    private static JSONObject ticket() throws JSONException {
        return new JSONObject().put("id", ID).put("code", 200)
                .put("url", URL).put("freeTrialInfo", JSONObject.NULL);
    }

    private static JSONObject response(JSONObject... rows) throws JSONException {
        JSONArray data = new JSONArray();
        for (JSONObject row : rows) data.put(row);
        return new JSONObject().put("code", 200).put("data", data);
    }

    private static void rejected(String reason, JSONObject answer) throws Exception {
        try {
            CloudMusic.authorizedUrl(answer, ID);
            throw new AssertionError("Accepted " + reason);
        } catch (CloudMusic.PlaybackException expected) {
            if (expected.getMessage().contains("placeholder")) throw new AssertionError("URL in error");
            checks++;
        }
    }

    private static void playbackPolicy() throws Exception {
        JSONObject other = ticket().put("id", ID + 1).put("code", 403);
        equal(URL, CloudMusic.authorizedUrl(response(other, ticket()), ID));
        equal(URL, CloudMusic.authorizedUrl(response(ticket().put("url", "http://" + HOST + "/placeholder")), ID));
        String tls = "https://fixture.music.163.com:443/placeholder";
        equal(tls, CloudMusic.authorizedUrl(response(ticket().put("url", tls)), ID));

        rejected("missing data", new JSONObject());
        rejected("empty data", response());
        rejected("different song", response(ticket().put("id", ID + 1)));
        rejected("rejected status", response(ticket().put("code", 403)));
        JSONObject noStatus = ticket();
        noStatus.remove("code");
        rejected("missing status", response(noStatus));
        rejected("malformed status", response(ticket().put("code", "invalid")));
        rejected("empty URL", response(ticket().put("url", "")));
        rejected("null URL", response(ticket().put("url", JSONObject.NULL)));
        rejected("trial only", response(ticket().put("freeTrialInfo", new JSONObject().put("end", 30))));
        rejected("foreign host", response(ticket().put("url", "https://fixture.invalid/placeholder")));
        rejected("misleading suffix", response(ticket().put("url", "https://" + HOST + ".invalid/placeholder")));
        rejected("userinfo", response(ticket().put("url", "https://example.invalid@" + HOST + "/placeholder")));
        rejected("nonstandard port", response(ticket().put("url", "https://" + HOST + ":8443/placeholder")));
        rejected("wrong scheme", response(ticket().put("url", "ftp://" + HOST + "/placeholder")));
        rejected("fragment", response(ticket().put("url", URL + "#fragment")));
        rejected("malformed input", response(ticket().put("url", "invalid URI")));
    }

    private static void queueAndCatalog() throws Exception {
        JSONArray artists = new JSONArray().put(new JSONObject().put("name", "甲"))
                .put(new JSONObject().put("name", "乙"));
        JSONObject album = new JSONObject().put("name", "样例专辑");
        // Even if a row contains a transient URL, the queue must only retain its stable identity.
        JSONObject row = ticket().put("name", "样例").put("ar", artists).put("al", album).put("dt", 123456);
        List<CloudCatalog.Item> items = CloudCatalog.parse(new JSONArray().put(new JSONObject()).put(row), false);
        equal(1, items.size());
        Track song = items.get(0).song;
        String json = song.toJson().toString();
        equal(false, json.contains(HOST));
        equal(false, json.contains("placeholder"));
        Track restored = Track.fromJson(new JSONObject(json));
        equal(true, restored.isCloud());
        equal(ID, restored.cloudId());
        equal("netodia://song/" + ID, restored.uri);
        equal("样例", restored.title);
        equal("甲 / 乙", restored.artist);
        equal("样例专辑", restored.album);
        equal(123456L, restored.duration);
        equal(-1L, restored.albumId);

        CloudCatalog.Item list = CloudCatalog.parse(new JSONArray().put(row), true).get(0);
        equal(true, list.playlist);
        equal(true, list.song == null);
        Track local = new Track("content://fixture.invalid/placeholder", "A", "B", "C", 5000L, 42L);
        JSONObject oldRecord = local.toJson();
        oldRecord.remove("cover");
        Track old = Track.fromJson(new JSONObject(oldRecord.toString()));
        equal(false, old.isCloud());
        equal(0L, old.cloudId());
        equal(local.uri, old.uri);
        equal(42L, old.albumId);
        equal("", old.cover);
        equal(0L, Track.fromJson(oldRecord.put("uri", Track.CLOUD + "invalid")).cloudId());
    }

    public static void main(String[] args) throws Exception {
        playbackPolicy();
        queueAndCatalog();
        System.out.println("Cloud: " + checks + " checks passed");
    }
}
