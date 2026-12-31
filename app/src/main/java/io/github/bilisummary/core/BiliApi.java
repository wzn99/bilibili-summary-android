package io.github.bilisummary.core;

import okhttp3.*;

import org.json.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

public final class BiliApi {
    private final Net net;
    private final String cookie;

    public BiliApi(Net net, String cookie) {
        this.net = net;
        this.cookie = cookie;
    }

    private JSONObject request(String path, TaskToken t) throws Exception {
        Request.Builder b =
                Net.request("https://api.bilibili.com" + path)
                        .header("Referer", "https://www.bilibili.com/");
        if (!cookie.trim().isEmpty()) b.header("Cookie", cookie);
        return net.json(b.build(), t);
    }

    private JSONObject data(JSONObject r) throws Exception {
        int code = r.optInt("code", -1);
        if (code != 0) {
            if (code == -101) throw new IOException("B 站登录已失效，请重新登录。");
            if (code == -111) throw new IOException("B 站登录校验失败，请重新登录后再试。");
            if (code == -404 || code == 62002) throw new IOException("视频不存在、已删除或不可见。");
            if (code == -352 || code == -412 || code == -403)
                throw new IOException("B 站暂时限制了访问，请稍后重试或登录后再试（" + code + "）。");
            throw new IOException("B 站接口返回错误（" + code + "）：" + r.optString("message", "请稍后重试"));
        }
        JSONObject d = r.optJSONObject("data");
        if (d == null) throw new IOException("B 站返回了空数据。");
        return d;
    }

    public Video video(String input, TaskToken t) throws Exception {
        String id = VideoInput.bvid(input), resolved = input;
        if (id.isEmpty() && !VideoInput.shortUrl(input).isEmpty()) {
            resolved = net.resolveShort(VideoInput.shortUrl(input), t);
            id = VideoInput.bvid(resolved);
        }
        if (id.isEmpty()) throw new IllegalArgumentException("请输入有效 BV 号或 B 站分享链接。");
        Video v = Video.from(data(request("/x/web-interface/view?bvid=" + id, t)));
        if (!id.equals(v.bvid)) throw new IOException("视频信息与请求的 BV 号不符，已停止总结，请重试。");
        v.selectPage(VideoInput.page(resolved));
        if (v.cid <= 0) throw new IOException("视频没有有效的内容编号，已停止总结。");
        return v;
    }

    public String profile(TaskToken t) throws Exception {
        return data(request("/x/web-interface/nav", t)).optString("uname", "B站用户");
    }

    public List<Video> watchLater(TaskToken t) throws Exception {
        JSONObject d = data(request("/x/v2/history/toview?ps=1000", t));
        List<Video> result = new ArrayList<>();
        JSONArray list = d.optJSONArray("list");
        if (list != null)
            for (int i = 0; i < list.length(); i++) {
                JSONObject j = list.optJSONObject(i);
                if (j != null && !j.optString("bvid").trim().isEmpty()) result.add(Video.from(j));
            }
        return result;
    }

    public static Video watchLaterMatch(Video current, List<Video> items) {
        for (Video item : items) {
            if (item.aid > 0
                    && !item.bvid.isEmpty()
                    && item.bvid.equals(current.bvid)
                    && (current.aid <= 0 || current.aid == item.aid)) return item;
        }
        return null;
    }

    public void removeWatchLater(Video video, TaskToken t) throws Exception {
        if (video.aid <= 0) throw new IOException("该视频缺少 AV ID，请刷新稍后再看列表后重试。");
        String csrf = cookieValue(cookie, "bili_jct");
        if (!csrf.matches("[A-Za-z0-9]{16,64}")) throw new IOException("登录状态缺少 CSRF 令牌，请重新登录后再试。");
        FormBody form =
                new FormBody.Builder()
                        .add("aid", Long.toString(video.aid))
                        .add("csrf", csrf)
                        .build();
        Request.Builder builder =
                Net.request("https://api.bilibili.com/x/v2/history/toview/del")
                        .header("Referer", "https://www.bilibili.com/")
                        .header("Cookie", cookie)
                        .post(form);
        JSONObject response = net.json(builder.build(), t);
        if (response.optInt("code", -1) != 0) data(response);
    }

    static String cookieValue(String cookie, String name) {
        for (String part : cookie.split(";")) {
            int separator = part.indexOf('=');
            if (separator > 0 && name.equals(part.substring(0, separator).trim()))
                return part.substring(separator + 1).trim();
        }
        return "";
    }

    public Transcript subtitles(Video v, TaskToken t) throws Exception {
        boolean emptyResponse = false, needsLogin = false, expired = false;
        Exception lookupError = null, downloadError = null;
        // A successful HTTP/API response can still omit subtitle tracks. Retry that case too.
        for (int attempt = 0; attempt < 3; attempt++) {
            t.check();
            try {
                String query = "bvid=" + v.bvid + "&cid=" + v.cid;
                if (attempt == 1) {
                    JSONObject navResponse = request("/x/web-interface/nav", t);
                    JSONObject nav = navResponse.optJSONObject("data");
                    expired |=
                            !cookie.trim().isEmpty()
                                    && (navResponse.optInt("code") == -101
                                            || (nav != null
                                                    && nav.has("isLogin")
                                                    && !nav.optBoolean("isLogin")));
                    JSONObject img = nav == null ? null : nav.optJSONObject("wbi_img");
                    if (img == null) continue;
                    query = wbi(v.bvid, v.cid, img, System.currentTimeMillis() / 1000);
                }
                JSONObject d =
                        data(
                                request(
                                        (attempt == 2 ? "/x/player/v2?" : "/x/player/wbi/v2?")
                                                + query,
                                        t));
                if ((d.has("cid") && d.optLong("cid") != v.cid)
                        || (d.has("bvid") && !v.bvid.equals(d.optString("bvid"))))
                    throw new ContentIdentityException();
                JSONObject sub = d.optJSONObject("subtitle");
                needsLogin |=
                        d.optBoolean("need_login_subtitle")
                                || (sub != null && sub.optBoolean("need_login_subtitle"));
                expired |=
                        !cookie.trim().isEmpty()
                                && d.has("login_mid")
                                && d.optLong("login_mid") == 0;
                JSONArray tracks = sub == null ? null : sub.optJSONArray("subtitles");
                if (tracks == null) throw new IOException("字幕接口返回不完整，请稍后重试。");
                if (tracks.length() == 0) {
                    emptyResponse = true;
                    continue;
                }
                // Never accept populated tracks without a verified BV/CID pair.
                if (!v.bvid.equals(d.optString("bvid")) || d.optLong("cid") != v.cid)
                    throw new ContentIdentityException();
                try {
                    return downloadSubtitles(v, tracks, t);
                } catch (Exception e) {
                    t.check();
                    if (e instanceof ContentIdentityException) throw e;
                    downloadError = e;
                }
            } catch (Exception e) {
                t.check();
                if (e instanceof ContentIdentityException) throw e;
                lookupError = e;
            }
        }
        if (downloadError != null) throw downloadError;
        if (expired || needsLogin)
            throw new SubtitleAccessException(
                    cookie.trim().isEmpty()
                            ? "B 站要求登录后读取字幕，请在稍后再看页面登录。"
                            : "当前登录状态无法读取字幕，请在稍后再看页面重新登录。");
        if (emptyResponse) return new Transcript();
        if (lookupError != null) throw lookupError;
        throw new IOException("未能读取字幕信息，请稍后重试。");
    }

    public static final class SubtitleAccessException extends IOException {
        public SubtitleAccessException(String message) {
            super(message);
        }
    }

    private static final class ContentIdentityException extends IOException {
        ContentIdentityException() {
            super("字幕或音轨来源与当前视频不符或无法确认，已停止总结，请重试。");
        }
    }

    private Transcript downloadSubtitles(Video v, JSONArray a, TaskToken t) throws Exception {
        List<JSONObject> choices = new ArrayList<>();
        for (int i = 0; i < a.length(); i++)
            if (a.optJSONObject(i) != null) choices.add(a.getJSONObject(i));
        choices.sort(
                Comparator.comparingInt(
                        j ->
                                j.optString("lan").startsWith("zh")
                                        ? 0
                                        : j.optString("lan").contains("zh") ? 1 : 2));
        Exception error = null;
        for (JSONObject subItem : choices) {
            t.check();
            String url = subItem.optString("subtitle_url").trim();
            if (url.startsWith("//")) url = "https:" + url;
            if (url.startsWith("http://")) url = "https://" + url.substring(7);
            if (!allowedMedia(url)) continue;
            verifySource(v, subItem);
            String cid = HttpUrl.get(url).queryParameter("cid");
            if (cid != null && !cid.equals(Long.toString(v.cid)))
                throw new ContentIdentityException();
            try {
                JSONObject body =
                        net.json(
                                Net.request(url)
                                        .header("Referer", "https://www.bilibili.com/")
                                        .build(),
                                t);
                verifySource(v, body);
                Transcript transcript = Transcript.subtitles(body);
                if (!transcript.lines.isEmpty()) {
                    if (subItem.optString("lan").startsWith("ai-")) transcript.source = "AI 字幕";
                    return transcript;
                }
            } catch (Exception e) {
                t.check();
                if (e instanceof ContentIdentityException) throw e;
                error = e;
            }
        }
        throw new IOException("已找到字幕，但未能读取字幕内容，请稍后重试。", error);
    }

    private static void verifySource(Video v, JSONObject obj) throws ContentIdentityException {
        if ((obj.has("cid") && obj.optLong("cid") != v.cid)
                || (obj.has("bvid") && !v.bvid.equals(obj.optString("bvid"))))
            throw new ContentIdentityException();
    }

    public List<String> audio(Video v, boolean audioOnly, TaskToken t) throws Exception {
        JSONObject d =
                data(
                        request(
                                "/x/player/playurl?fnval=4048&fourk=1&qn=80&bvid="
                                        + v.bvid
                                        + "&cid="
                                        + v.cid,
                                t));
        verifySource(v, d);
        long ms = d.optLong("timelength");
        if (v.duration > 0 && ms > 0 && Math.abs(ms / 1000.0 - v.duration) > 5)
            throw new IOException("音轨时长与当前视频不符，已停止转写。");
        List<String> urls = audioUrls(d, audioOnly);
        urls.removeIf(
                url -> {
                    java.util.regex.Matcher match =
                            java.util.regex.Pattern.compile("/upgcxcode/[0-9]+/[0-9]+/([0-9]+)/")
                                    .matcher(HttpUrl.get(url).encodedPath());
                    return match.find() && !match.group(1).equals(Long.toString(v.cid));
                });
        if (urls.isEmpty()) throw new IOException("音轨编号与当前视频不符，已停止转写。");
        return urls;
    }

    static List<String> audioUrls(JSONObject d, boolean audioOnly) throws Exception {
        LinkedHashSet<String> urls = new LinkedHashSet<>();
        JSONObject dash = d.optJSONObject("dash");
        JSONArray audio = dash == null ? null : dash.optJSONArray("audio");
        List<JSONObject> tracks = new ArrayList<>();
        if (audio != null)
            for (int i = 0; i < audio.length(); i++) {
                JSONObject track = audio.optJSONObject(i);
                if (track == null) continue;
                String mime = track.optString("mimeType", track.optString("mime_type"));
                if (!audioOnly || mime.equalsIgnoreCase("audio/mp4")) tracks.add(track);
            }
        tracks.sort(Comparator.comparingInt(a -> a.optInt("bandwidth", Integer.MAX_VALUE)));
        for (JSONObject item : tracks) {
            addUrl(urls, item.optString("baseUrl", item.optString("base_url")));
            JSONArray backup = item.optJSONArray("backupUrl");
            if (backup == null) backup = item.optJSONArray("backup_url");
            if (backup != null)
                for (int k = 0; k < backup.length(); k++) addUrl(urls, backup.optString(k));
        }
        if (audioOnly) {
            if (urls.isEmpty()) throw new IOException("没有独立 M4A 音轨，请改用 OpenAI 兼容上传模式。");
            List<String> ordered = new ArrayList<>(urls);
            ordered.sort(Comparator.comparingInt(BiliApi::rank));
            return ordered;
        }
        // Progressive MP4/FLV streams are decoded by MediaExtractor as a fallback.
        JSONArray durl = d.optJSONArray("durl");
        // Multiple durl entries are consecutive media segments, NOT backup URLs.
        // Never silently summarize only the first segment of such a video.
        if (urls.isEmpty() && durl != null && durl.length() > 1)
            throw new IOException("该视频只提供多段视频流，暂无法完整提取音频。请尝试登录或选择独立分 P。");
        if (durl != null && durl.length() == 1)
            for (int i = 0; i < durl.length(); i++)
                if (durl.optJSONObject(i) != null)
                    addUrl(urls, durl.getJSONObject(i).optString("url"));
        List<String> result = new ArrayList<>(urls);
        result.sort(Comparator.comparingInt(BiliApi::rank));
        if (result.isEmpty()) throw new IOException("没有可读取的音频。该视频可能需要登录或访问权限，请登录后重试。");
        return result;
    }

    private static void addUrl(Set<String> urls, String url) {
        if (url.startsWith("http://")) url = "https://" + url.substring(7);
        if (allowedMedia(url)) urls.add(url);
    }

    public static boolean allowedMedia(String url) {
        try {
            HttpUrl u = HttpUrl.get(url);
            return u.isHttps()
                    && u.username().isEmpty()
                    && u.password().isEmpty()
                    && Arrays.asList(
                                    "bilivideo.com",
                                    "bilivideo.cn",
                                    "hdslb.com",
                                    "akamaized.net",
                                    "bilibili.com")
                            .stream()
                            .anyMatch(d -> Net.host(u.host(), d));
        } catch (Exception e) {
            return false;
        }
    }

    private static int rank(String url) {
        HttpUrl u = HttpUrl.get(url);
        return Net.host(u.host(), "bilivideo.com") && u.port() == 443 ? 0 : u.port() == 443 ? 1 : 2;
    }

    static String wbi(String bvid, long cid, JSONObject img, long now) throws Exception {
        String raw = filename(img.getString("img_url")) + filename(img.getString("sub_url"));
        int[] table = {
            46, 47, 18, 2, 53, 8, 23, 32, 15, 50, 10, 31, 58, 3, 45, 35, 27, 43, 5, 49, 33, 9, 42,
            19, 29, 28, 14, 39, 12, 38, 41, 13, 37, 48, 7, 16, 24, 55, 40, 61, 26, 17, 0, 1, 60, 51,
            30, 4, 22, 25, 54, 21, 56, 59, 6, 63, 57, 62, 11, 36, 20, 34, 44, 52
        };
        StringBuilder key = new StringBuilder();
        for (int i = 0; i < 32; i++) key.append(raw.charAt(table[i]));
        String query = "bvid=" + bvid + "&cid=" + cid + "&wts=" + now;
        byte[] digest =
                MessageDigest.getInstance("MD5")
                        .digest((query + key).getBytes(StandardCharsets.UTF_8));
        StringBuilder hex = new StringBuilder();
        for (byte b : digest) hex.append(String.format(Locale.ROOT, "%02x", b));
        return query + "&w_rid=" + hex;
    }

    private static String filename(String url) {
        String p = HttpUrl.get(url).encodedPath();
        return p.substring(p.lastIndexOf('/') + 1, p.lastIndexOf('.'));
    }
}
