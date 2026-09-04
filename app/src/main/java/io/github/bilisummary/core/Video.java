package io.github.bilisummary.core;

import org.json.*;

import java.util.*;

public final class Video {
    public String bvid, title, owner, cover;
    public long aid, cid;
    public int page = 1, duration;
    public final List<Part> parts = new ArrayList<>();

    public record Part(long cid, int page, String title, int duration) {}

    public String key() {
        return bvid + ":" + cid;
    }

    public String url(int seconds) {
        long positionSeconds = Math.max(0L, seconds);
        // The Android client reads start_progress in milliseconds. Keep t (seconds)
        // for web players; t alone is ignored when the HTTPS link opens in the app.
        return "https://www.bilibili.com/video/"
                + bvid
                + "/?p="
                + page
                + "&t="
                + positionSeconds
                + "&start_progress="
                + positionSeconds * 1000L;
    }

    public static Video from(JSONObject j) {
        Video v = new Video();
        v.bvid = j.optString("bvid");
        v.aid = j.optLong("aid", j.optLong("id"));
        v.title = j.optString("title");
        v.cid = j.optLong("cid");
        v.duration = j.optInt("duration");
        v.cover = j.optString("pic", j.optString("cover"));
        v.owner =
                j.optJSONObject("owner") == null
                        ? j.optString("ownerName")
                        : j.optJSONObject("owner").optString("name");
        v.page = j.optInt("page", 1);
        JSONArray p = j.optJSONArray("pages");
        if (p != null)
            for (int i = 0; i < p.length(); i++) {
                JSONObject a = p.optJSONObject(i);
                if (a != null)
                    v.parts.add(
                            new Part(
                                    a.optLong("cid"),
                                    a.optInt("page", i + 1),
                                    a.optString("part"),
                                    a.optInt("duration")));
            }
        return v;
    }

    public void selectPage(int wanted) {
        if (parts.isEmpty()) return;
        Part part =
                parts.stream()
                        .filter(p -> p.page == wanted)
                        .findFirst()
                        .orElseThrow(() -> new IllegalArgumentException("视频没有第 " + wanted + " P。"));
        cid = part.cid;
        page = part.page;
        duration = part.duration;
        if (parts.size() > 1) title += " · P" + page + " " + part.title;
    }

    public JSONObject json() throws Exception {
        return new JSONObject()
                .put("bvid", bvid)
                .put("aid", aid)
                .put("cid", cid)
                .put("page", page)
                .put("title", title)
                .put("ownerName", owner)
                .put("cover", cover)
                .put("duration", duration);
    }
}
