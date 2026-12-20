package io.github.bilisummary.core;

import static org.junit.Assert.*;

import okhttp3.*;

import org.json.*;
import org.junit.Test;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.*;

public class BiliSubtitleTest {
    private static final String EMPTY = "{\"code\":0,\"data\":{\"subtitle\":{\"subtitles\":[]}}}";
    private static final String NAV =
            "{\"code\":0,\"data\":{\"isLogin\":true,\"wbi_img\":{\"img_url\":\"https://i0.hdslb.com/bfs/wbi/0123456789abcdef0123456789abcdef.png\",\"sub_url\":\"https://i0.hdslb.com/bfs/wbi/fedcba9876543210fedcba9876543210.png\"}}}";
    private static final String BODY =
            "{\"body\":[{\"from\":12.5,\"to\":15,\"content\":\"测试字幕\"}]}";
    private final List<Request> requests = new ArrayList<>();

    private BiliApi api(String cookie, String... replies) {
        Queue<String> queue = new ArrayDeque<>(Arrays.asList(replies));
        OkHttpClient client =
                new OkHttpClient.Builder()
                        .addInterceptor(
                                chain -> {
                                    requests.add(chain.request());
                                    if (queue.isEmpty())
                                        throw new AssertionError(
                                                "Unexpected request: "
                                                        + chain.request().url().encodedPath());
                                    return new Response.Builder()
                                            .request(chain.request())
                                            .protocol(Protocol.HTTP_1_1)
                                            .code(200)
                                            .message("OK")
                                            .body(ResponseBody.create(queue.remove(), Net.JSON))
                                            .build();
                                })
                        .build();
        return new BiliApi(new Net(client), cookie);
    }

    @Test
    public void wrongBodyAndTrackAreRejected() throws Exception {
        String a = tracks("https://aisubtitle.hdslb.com/a.json");
        assertThrows(
                IOException.class,
                () ->
                        api("", a, new JSONObject(BODY).put("cid", 999).toString())
                                .subtitles(video(), new TaskToken()));
        assertThrows(
                IOException.class,
                () ->
                        api("", tracks("https://aisubtitle.hdslb.com/a.json?cid=999"))
                                .subtitles(video(), new TaskToken()));
        assertEquals("AI 字幕", api("", a, BODY).subtitles(video(), new TaskToken()).source);
    }

    @Test
    public void wrongAudioCidRejected() throws Exception {
        String data =
                "{\"code\":0,\"data\":{\"durl\":[{\"url\":\"https://a.bilivideo.com/upgcxcode/11/22/999/a.mp4\"}]}}";
        assertThrows(IOException.class, () -> api("", data).audio(video(), false, new TaskToken()));
        assertEquals(
                1,
                api("", data.replace("999", "62131"))
                        .audio(video(), false, new TaskToken())
                        .size());
    }

    private Video video() throws Exception {
        return Video.from(new JSONObject("{\"bvid\":\"BV1xx411c7mD\",\"cid\":62131}"));
    }

    @Test
    public void removeWatchLaterPostsAidAndCsrfWithoutLeakingCookieInBody() throws Exception {
        Video video = video();
        video.aid = 117167932575111L;
        BiliApi api =
                api(
                        "SESSDATA=session-only; bili_jct=0123456789abcdef0123456789abcdef",
                        "{\"code\":0,\"data\":null}");
        api.removeWatchLater(video, new TaskToken());
        Request request = requests.get(0);
        assertEquals("POST", request.method());
        assertEquals("/x/v2/history/toview/del", request.url().encodedPath());
        FormBody body = (FormBody) request.body();
        assertEquals("aid", body.name(0));
        assertEquals("117167932575111", body.value(0));
        assertEquals("csrf", body.name(1));
        assertEquals("0123456789abcdef0123456789abcdef", body.value(1));
        assertFalse(body.value(0).contains("session-only"));
        assertEquals(
                "SESSDATA=session-only; bili_jct=0123456789abcdef0123456789abcdef",
                request.header("Cookie"));
    }

    @Test
    public void removeWatchLaterRequiresAidAndCsrf() throws Exception {
        Video video = video();
        BiliApi api = api("SESSDATA=session-only");
        assertTrue(
                assertThrows(IOException.class, () -> api.removeWatchLater(video, new TaskToken()))
                        .getMessage()
                        .contains("AV ID"));
        video.aid = 123;
        assertTrue(
                assertThrows(IOException.class, () -> api.removeWatchLater(video, new TaskToken()))
                        .getMessage()
                        .contains("CSRF"));
        assertTrue(requests.isEmpty());
    }

    @Test
    public void cookieValueUsesExactName() {
        assertEquals(
                "right",
                BiliApi.cookieValue("not_bili_jct=wrong; bili_jct=right; x=1", "bili_jct"));
        assertEquals("", BiliApi.cookieValue("not_bili_jct=wrong", "bili_jct"));
    }

    private String tracks(String url) throws Exception {
        return new JSONObject()
                .put("code", 0)
                .put(
                        "data",
                        new JSONObject()
                                .put("bvid", "BV1xx411c7mD")
                                .put("cid", 62131)
                                .put(
                                        "subtitle",
                                        new JSONObject()
                                                .put(
                                                        "subtitles",
                                                        new JSONArray()
                                                                .put(
                                                                        new JSONObject()
                                                                                .put("lan", "ai-zh")
                                                                                .put(
                                                                                        "subtitle_url",
                                                                                        url)))))
                .toString();
    }

    @Test
    public void wrongBvWithSameCidStopsBeforeSubtitleDownload() throws Exception {
        String wrong =
                tracks("https://aisubtitle.hdslb.com/wrong.json")
                        .replace("BV1xx411c7mD", "BV1BY4o6cEXE");
        BiliApi client = api("", wrong);
        assertTrue(
                assertThrows(IOException.class, () -> client.subtitles(video(), new TaskToken()))
                        .getMessage()
                        .contains("来源"));
        assertEquals(1, requests.size());
    }

    @Test
    public void populatedTracksWithoutIdentityAreRejected() throws Exception {
        JSONObject response = new JSONObject(tracks("https://aisubtitle.hdslb.com/wrong.json"));
        response.getJSONObject("data").remove("cid");
        BiliApi client = api("", response.toString());
        assertThrows(IOException.class, () -> client.subtitles(video(), new TaskToken()));
        assertEquals(1, requests.size());
    }

    @Test
    public void reportedVideosLargeCidIsPreservedAndTruncatedCidRejected() throws Exception {
        Video reported =
                Video.from(new JSONObject("{\"bvid\":\"BV1BY4o6cEXE\",\"cid\":41333097018}"));
        JSONObject response = new JSONObject(tracks("https://aisubtitle.hdslb.com/test.json"));
        response.getJSONObject("data").put("bvid", reported.bvid).put("cid", reported.cid);
        assertEquals(
                1,
                api("", response.toString(), BODY)
                        .subtitles(reported, new TaskToken())
                        .lines
                        .size());
        assertEquals("41333097018", requests.get(0).url().queryParameter("cid"));
        requests.clear();
        response.getJSONObject("data").put("cid", (int) reported.cid);
        BiliApi client = api("", response.toString());
        assertThrows(IOException.class, () -> client.subtitles(reported, new TaskToken()));
        assertEquals(1, requests.size());
    }

    @Test
    public void wrongVideoMetadataStopsBeforeReadingContent() throws Exception {
        BiliApi client = api("", "{\"code\":0,\"data\":{\"bvid\":\"BV1xx411c7mD\",\"cid\":62131}}");
        assertThrows(IOException.class, () -> client.video("BV1BY4o6cEXE", new TaskToken()));
        assertEquals(1, requests.size());
    }

    @Test
    public void successfulEmptyResponseRetriesSignedWithSameCidAndCookiesStayOnApi()
            throws Exception {
        Transcript result =
                api(
                                "SESSDATA=test-only",
                                EMPTY,
                                NAV,
                                tracks("//aisubtitle.hdslb.com/bfs/subtitle/test.json"),
                                BODY)
                        .subtitles(video(), new TaskToken());
        assertEquals("测试字幕", result.lines.get(0).text());
        assertEquals(12.5, result.lines.get(0).start(), 0.001);
        assertNotNull(requests.get(2).url().queryParameter("w_rid"));
        assertEquals("62131", requests.get(2).url().queryParameter("cid"));
        for (Request r : requests) {
            assertEquals("https://www.bilibili.com/", r.header("Referer"));
            assertEquals(
                    r.url().host().equals("api.bilibili.com") ? "SESSDATA=test-only" : null,
                    r.header("Cookie"));
        }
    }

    @Test
    public void legacyEndpointCanRecoverEmptySignedResponse() throws Exception {
        Transcript result =
                api(
                                "",
                                EMPTY,
                                NAV,
                                EMPTY,
                                tracks("http://aisubtitle.hdslb.com/bfs/subtitle/test.json"),
                                BODY)
                        .subtitles(video(), new TaskToken());
        assertEquals(1, result.lines.size());
        assertEquals("/x/player/v2", requests.get(3).url().encodedPath());
        assertTrue(requests.get(4).url().isHttps());
    }

    @Test
    public void realEmptyResponsesStillAllowAudioFallback() throws Exception {
        assertTrue(
                api("", EMPTY, NAV, EMPTY, EMPTY)
                        .subtitles(video(), new TaskToken())
                        .lines
                        .isEmpty());
    }

    @Test
    public void loginRequiredIsNotReportedAsNoSubtitles() throws Exception {
        String login = EMPTY.replace("\"subtitle\":", "\"need_login_subtitle\":true,\"subtitle\":");
        BiliApi client = api("", login, NAV, EMPTY, EMPTY);
        BiliApi.SubtitleAccessException e =
                assertThrows(
                        BiliApi.SubtitleAccessException.class,
                        () -> client.subtitles(video(), new TaskToken()));
        assertTrue(e.getMessage().contains("要求登录"));
    }

    @Test
    public void expiredSessionIsExplainedEvenWithSuccessfulPlayerResponses() throws Exception {
        BiliApi client =
                api(
                        "SESSDATA=test-only",
                        EMPTY,
                        NAV.replace("\"isLogin\":true", "\"isLogin\":false"),
                        EMPTY,
                        EMPTY);
        assertTrue(
                assertThrows(
                                BiliApi.SubtitleAccessException.class,
                                () -> client.subtitles(video(), new TaskToken()))
                        .getMessage()
                        .contains("重新登录"));
    }

    @Test
    public void malformedMetadataDoesNotTriggerTranscription() throws Exception {
        BiliApi client =
                api(
                        "",
                        "{\"code\":0,\"data\":{}}",
                        NAV,
                        "{\"code\":0,\"data\":{}}",
                        "{\"code\":0,\"data\":{}}");
        assertTrue(
                assertThrows(IOException.class, () -> client.subtitles(video(), new TaskToken()))
                        .getMessage()
                        .contains("不完整"));
    }

    @Test
    public void invalidSubtitleBodyDoesNotBecomeNoSubtitles() throws Exception {
        BiliApi client =
                api("", tracks("https://aisubtitle.hdslb.com/test.json"), "{}", NAV, EMPTY, EMPTY);
        assertTrue(
                assertThrows(IOException.class, () -> client.subtitles(video(), new TaskToken()))
                        .getMessage()
                        .contains("已找到字幕"));
    }

    @Test
    public void untrustedSubtitleUrlIsNeverRequested() throws Exception {
        BiliApi client =
                api("", tracks("https://hdslb.com.example.org/test.json"), NAV, EMPTY, EMPTY);
        assertThrows(IOException.class, () -> client.subtitles(video(), new TaskToken()));
        assertTrue(requests.stream().allMatch(r -> r.url().host().equals("api.bilibili.com")));
    }

    @Test
    public void cancelledLookupDoesNotRetry() throws Exception {
        TaskToken token = new TaskToken();
        token.cancel();
        BiliApi client = api("", EMPTY);
        assertThrows(InterruptedIOException.class, () -> client.subtitles(video(), token));
        assertTrue(requests.isEmpty());
    }

    @Test
    public void loginReasonPreservedAndConfiguredGuestCanUseAudio() throws Exception {
        Settings settings = Settings.from(new JSONObject().put("providerDataConsent", true));
        assertTrue(
                assertThrows(
                                IllegalArgumentException.class,
                                () -> settings.validateTranscription("请登录读取字幕。"))
                        .getMessage()
                        .contains("请登录读取字幕"));
        settings.transcriptionApiKey = "test-only";
        settings.transcriptionModel = "whisper-1";
        settings.validateTranscription("请登录读取字幕。");
    }
}
