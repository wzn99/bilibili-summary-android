package io.github.bilisummary.core;

import static org.junit.Assert.*;

import org.json.*;
import org.junit.Test;

import java.io.*;
import java.util.*;

public class CoreTest {
    @Test
    public void clipboardPreservesPart() {
        assertEquals(
                "BV1xx411c7mD?p=3",
                VideoInput.clipboardTarget(
                        "分享 https://www.bilibili.com/video/BV1xx411c7mD/?p=3&t=50"));
        assertEquals("", VideoInput.clipboardTarget("https://example.org/?p=3"));
    }

    @Test
    public void questionUsesRelevantAnchoredContext() throws Exception {
        StringBuilder source = new StringBuilder();
        for (int i = 0; i < 2000; i++)
            source.append("[T" + i + " 00:00] " + (i == 1850 ? "量子传感器" : "背景和介绍") + "\n");
        String excerpt = QuestionContext.excerpt(source.toString(), "量子传感器如何工作");
        assertTrue(excerpt.length() <= 16000);
        assertTrue(excerpt.contains("[T1850 00:00] 量子传感器"));
        assertTrue(
                excerpt.indexOf("T1849") >= 0
                        && excerpt.indexOf("T1849") < excerpt.indexOf("T1851"));
        String sampled = QuestionContext.excerpt(source.toString(), "什么结论");
        assertTrue(sampled.contains("T0 ") && sampled.contains("T1999 "));
        assertEquals("短视频", QuestionContext.excerpt("短视频", "测试"));
    }

    @Test
    public void appearanceModesNormalizeAndRoundTrip() throws Exception {
        assertEquals("system", Settings.from(new JSONObject()).appearance);
        assertEquals(
                "system", Settings.from(new JSONObject().put("appearance", "invalid")).appearance);
        Settings light = Settings.from(new JSONObject().put("appearance", "light"));
        assertEquals("light", light.appearance);
        assertEquals("light", light.json(false).getString("appearance"));
        Settings dark = Settings.from(new JSONObject().put("appearance", "dark"));
        assertEquals("dark", dark.appearance);
        assertEquals("dark", dark.json(false).getString("appearance"));
    }

    @Test
    public void wrongTopicOrReplayIsRejected() throws Exception {
        JSONObject obj =
                new JSONObject(summary("T001")).put("request_id", "abcd").put("mismatch", false);
        Summary.parse(obj.toString(), anchors(), "abcd");
        assertThrows(
                IllegalArgumentException.class,
                () -> Summary.parse(obj.toString(), anchors(), "other"));
        obj.put("mismatch", true);
        assertThrows(
                IllegalArgumentException.class,
                () -> Summary.parse(obj.toString(), anchors(), "abcd"));
    }

    @Test
    public void cacheRequiresCurrentContentVersionAndMatchingVideoAndPage() throws Exception {
        Video requested =
                Video.from(
                        new JSONObject(
                                "{\"bvid\":\"BV1BY4o6cEXE\",\"cid\":41333097018,\"page\":1}"));
        JSONObject record =
                new JSONObject()
                        .put("protocol", Summary.PROTOCOL)
                        .put("video", requested.json())
                        .put("transcript", "[T001 00:00] sparse attention");
        assertFalse(Summary.canReuse(record, requested));
        assertTrue(Summary.sourceText(record).contains("sparse attention"));
        record.put("contentVersion", Summary.CONTENT_VERSION);
        assertTrue(Summary.canReuse(record, requested));
        record.getJSONObject("video").put("bvid", "BV1xx411c7mD");
        assertFalse(Summary.canReuse(record, requested));
        record.put("video", requested.json().put("cid", 123));
        assertFalse(Summary.canReuse(record, requested));
        record.put("video", requested.json().put("page", 2));
        assertFalse(Summary.canReuse(record, requested));
    }

    @Test
    public void sourceInspectionShowsSavedTextWithoutSettingsOrCredentials() throws Exception {
        JSONObject record =
                new JSONObject()
                        .put(
                                "video",
                                new JSONObject()
                                        .put("bvid", "BV1BY4o6cEXE")
                                        .put("cid", 41333097018L))
                        .put("source", "音频转写")
                        .put("transcript", "[T001 00:00] 实际转写文字")
                        .put("apiKey", "never-export-test-key")
                        .put("cookie", "never-export-test-cookie");
        String source = Summary.sourceText(record);
        assertTrue(source.contains("41333097018"));
        assertTrue(source.contains("来源：音频转写"));
        assertTrue(source.contains("实际转写文字"));
        assertFalse(source.contains("never-export"));
    }

    @Test
    public void bvInShareTextAndCasePreservation() {
        assertEquals(
                "BV1xx411c7mD",
                VideoInput.bvid("【测试视频】https://www.bilibili.com/video/BV1xx411c7mD/?p=2"));
        assertEquals("BV1xx411c7mD", VideoInput.bvid(" bv1xx411c7mD "));
    }

    @Test
    public void invalidBvBoundaries() {
        for (String s :
                Arrays.asList("BV123", "BV1xx411c7mDextra", "xxBV1xx411c7mD", "BV1xx411c7m!", ""))
            assertEquals("", VideoInput.bvid(s));
    }

    @Test
    public void linksAndParts() {
        assertEquals(3, VideoInput.page("https://www.bilibili.com/video/BV1xx411c7mD/?p=3&x=1"));
        assertEquals(1, VideoInput.page("?p=999999999999999999999"));
        assertEquals("https://b23.tv/abc123", VideoInput.shortUrl("分享 https://b23.tv/abc123 测试"));
        assertEquals("", VideoInput.shortUrl("https://b23.tv.evil.org/abc123"));
    }

    @Test
    public void exactSettingsBounds() throws Exception {
        Settings s =
                Settings.from(
                        new JSONObject()
                                .put("transcriptionChunkSeconds", 9000)
                                .put("transcriptionRequestTimeoutSeconds", 0)
                                .put("transcriptionPollIntervalSeconds", 90)
                                .put("transcriptionPollTimeoutSeconds", 2)
                                .put("maxTranscriptChars", 4));
        assertEquals(3600, s.chunkSeconds);
        assertEquals(540, s.effectiveChunkSeconds());
        assertEquals(30, s.requestTimeout);
        assertEquals(60, s.pollInterval);
        assertEquals(30, s.pollTimeout);
        assertEquals(120000, s.maxTranscriptChars);
    }

    @Test
    public void malformedNumbersUseDefaults() throws Exception {
        Settings s =
                Settings.from(
                        new JSONObject()
                                .put("transcriptionChunkSeconds", "oops")
                                .put("transcriptionPollTimeoutSeconds", "NaN"));
        assertEquals(300, s.chunkSeconds);
        assertEquals(3600, s.pollTimeout);
    }

    @Test
    public void unknownProviderAndConsent() throws Exception {
        Settings s = Settings.from(new JSONObject().put("transcriptionProvider", "evil"));
        assertEquals("openai_compatible", s.transcriptionProvider);
        assertFalse(s.consent);
        assertThrows(IllegalArgumentException.class, s::validateSummary);
    }

    @Test
    public void exportNeverContainsSecrets() throws Exception {
        Settings s =
                Settings.from(
                        new JSONObject()
                                .put("apiKey", "secret-a")
                                .put("transcriptionApiKey", "secret-b"));
        String json = s.json(false).toString();
        assertFalse(json.contains("secret"));
        assertFalse(s.json(false).has("apiKey"));
        assertFalse(s.json(false).has("transcriptionApiKey"));
    }

    @Test
    public void keyNormalization() throws Exception {
        assertEquals("abc", Settings.from(new JSONObject().put("apiKey", " Bearer abc ")).apiKey);
        Settings s = new Settings();
        s.consent = true;
        s.apiKey = "abc\nX-Header: secret";
        assertThrows(IllegalArgumentException.class, s::validateSummary);
    }

    @Test
    public void endpoints() throws Exception {
        for (String url :
                Arrays.asList(
                        "https://example.com",
                        "https://example.com/v1/",
                        "https://example.com/v1/chat/completions")) {
            Settings s = Settings.from(new JSONObject().put("baseUrl", url));
            assertEquals("https://example.com/v1/chat/completions", s.chatEndpoint());
        }
        Settings s =
                Settings.from(new JSONObject().put("baseUrl", "https://example.com/custom/v1"));
        assertEquals("https://example.com/custom/v1/chat/completions", s.chatEndpoint());
    }

    @Test
    public void unsafeEndpointsRejected() {
        for (String url :
                Arrays.asList(
                        "http://example.com",
                        "file:///tmp/a",
                        "https://key@example.com",
                        "https://example.com?key=secret",
                        "https://example.com#x"))
            assertThrows(IllegalArgumentException.class, () -> Settings.https(url));
    }

    @Test
    public void dashscopePathNormalization() throws Exception {
        Settings s =
                Settings.from(
                        new JSONObject()
                                .put("transcriptionProvider", "dashscope_filetrans")
                                .put(
                                        "transcriptionBaseUrl",
                                        "https://dashscope.aliyuncs.com/compatible-mode/v1"));
        assertEquals(
                "https://dashscope.aliyuncs.com/api/v1/services/audio/asr/transcription",
                s.transcriptionEndpoint());
    }

    @Test
    public void mismatchedPresetsAndCustomValues() throws Exception {
        Settings s =
                Settings.from(new JSONObject().put("transcriptionProvider", "dashscope_filetrans"));
        assertEquals("qwen-audio-3.1-asr-flash-filetrans", s.transcriptionModel);
        Settings c =
                Settings.from(
                        new JSONObject()
                                .put("transcriptionProvider", "dashscope_filetrans")
                                .put("transcriptionBaseUrl", "https://custom.example/asr")
                                .put("transcriptionModel", "custom-model"));
        assertEquals("custom-model", c.transcriptionModel);
        assertEquals("https://custom.example/asr", c.transcriptionBaseUrl);
    }

    @Test
    public void subtitleAnchorsSorted() throws Exception {
        Transcript t =
                Transcript.subtitles(
                        new JSONObject(
                                "{\"body\":[{\"from\":30,\"to\":31,\"content\":\"后\"},{\"from\":0,\"to\":2,\"content\":\"前\"}]}"));
        t.build(1000);
        assertEquals(0, t.anchors.get("T001"), 0);
        assertEquals(30, t.anchors.get("T002"), 0);
        assertTrue(t.text.indexOf("前") < t.text.indexOf("后"));
    }

    @Test
    public void chunkOffsetsAndTextOnlyFallback() throws Exception {
        Transcript t = new Transcript();
        t.appendTranscription(
                new JSONObject("{\"segments\":[{\"start\":2,\"end\":4,\"text\":\"片段\"}]}"), 540);
        t.appendTranscription(new JSONObject("{\"text\":\"无时间戳\"}"), 1080);
        t.build(1000);
        assertEquals(542, t.anchors.get("T001"), 0);
        assertEquals(1080, t.anchors.get("T002"), 0);
    }

    @Test
    public void clippingOnlyAtCompleteLine() {
        Transcript t = new Transcript();
        t.add(0, 1, "第一句");
        t.add(2, 3, "第二句话比较长");
        t.build(22);
        assertTrue(t.clipped);
        assertEquals(1, t.anchors.size());
        assertTrue(t.text.endsWith("第一句\n"));
    }

    @Test
    public void emptyTranscriptRejected() {
        assertThrows(IllegalArgumentException.class, () -> new Transcript().build(1000));
    }

    private LinkedHashMap<String, Double> anchors() {
        LinkedHashMap<String, Double> a = new LinkedHashMap<>();
        a.put("T001", 0.0);
        a.put("T002", 30.0);
        return a;
    }

    private String summary(String anchor) {
        return "{\"overview\":\"概览\",\"chapters\":[{\"start_anchor\":\""
                + anchor
                + "\",\"title\":\"标题\",\"summary\":\"内容\"}],\"highlights\":[]}";
    }

    @Test
    public void validSummaryUsesTrustedTimestamp() throws Exception {
        JSONObject s = Summary.parse(summary("T001"), anchors());
        assertEquals(0, s.getJSONArray("chapters").getJSONObject(0).getInt("seconds"));
    }

    @Test
    public void fakeOrLateFirstAnchorRejected() {
        assertThrows(
                IllegalArgumentException.class, () -> Summary.parse(summary("T999"), anchors()));
        assertThrows(
                IllegalArgumentException.class, () -> Summary.parse(summary("T002"), anchors()));
    }

    @Test
    public void malformedAndMissingSummaryRejected() {
        assertThrows(IllegalArgumentException.class, () -> Summary.parse("{bad", anchors()));
        assertThrows(
                IllegalArgumentException.class,
                () -> Summary.parse("{\"overview\":\"内容\"}", anchors()));
    }

    @Test
    public void invalidHighlightDoesNotCreateTimestamp() throws Exception {
        JSONObject j = new JSONObject(summary("T001"));
        j.put(
                "highlights",
                new JSONArray()
                        .put(new JSONObject().put("start_anchor", "T999").put("quote", "fake")));
        assertEquals(0, Summary.parse(j.toString(), anchors()).getJSONArray("highlights").length());
    }

    @Test
    public void mediaHostWhitelist() {
        assertTrue(BiliApi.allowedMedia("https://a.bilivideo.com/audio"));
        assertFalse(BiliApi.allowedMedia("https://bilivideo.com.evil.org/a"));
        assertFalse(BiliApi.allowedMedia("http://a.bilivideo.com/a"));
        assertFalse(BiliApi.allowedMedia("https://example.com/a"));
    }

    @Test
    public void streamingHandlesCommentsUsageAndDone() throws Exception {
        String s =
                ": ping\r\n\r\n"
                        + "data: {\"choices\":[{\"delta\":{\"content\":\"你好\"}}]}\r\n\r\n"
                        + "data: {\"choices\":[],\"usage\":{}}\n\n"
                        + "data: [DONE]\n\n";
        List<String> seen = new ArrayList<>();
        assertEquals(
                "你好",
                LlmClient.readSse(
                        new BufferedReader(new StringReader(s)), new TaskToken(), seen::add));
        assertEquals(Collections.singletonList("你好"), seen);
    }

    @Test
    public void streamingLastEventWithoutNewline() throws Exception {
        String s = "data: {\"choices\":[{\"delta\":{\"content\":\"tail\"}}]}";
        assertEquals(
                "tail",
                LlmClient.readSse(
                        new BufferedReader(new StringReader(s)), new TaskToken(), x -> {}));
    }

    @Test
    public void streamingMultilineEvent() throws Exception {
        String s = "data: {\"choices\":\n" + "data: [{\"delta\":{\"content\":\"ok\"}}]}\n\n";
        assertEquals(
                "ok",
                LlmClient.readSse(
                        new BufferedReader(new StringReader(s)), new TaskToken(), x -> {}));
    }

    @Test
    public void streamingLengthAndErrorRejected() {
        for (String s :
                Arrays.asList(
                        "data: {\"choices\":[{\"finish_reason\":\"length\"}]}\n\n",
                        "data: {\"error\":{\"message\":\"secret\"}}\n\n"))
            assertThrows(
                    IOException.class,
                    () ->
                            LlmClient.readSse(
                                    new BufferedReader(new StringReader(s)),
                                    new TaskToken(),
                                    x -> {}));
    }

    @Test
    public void cancellationIsStickyAndStopsSse() {
        TaskToken t = new TaskToken();
        t.cancel();
        assertTrue(t.isCanceled());
        assertThrows(InterruptedIOException.class, t::check);
        assertThrows(
                InterruptedIOException.class,
                () ->
                        LlmClient.readSse(
                                new BufferedReader(new StringReader("data: [DONE]\n\n")),
                                t,
                                x -> fail()));
    }

    @Test
    public void resamplingMaintainsTimingAcrossLongInput() throws Exception {
        PcmResampler r = new PcmResampler(48000);
        int[] count = {0};
        for (int i = 0; i < 48000 * 3; i++)
            r.sample(
                    0.5f,
                    value -> {
                        assertTrue(value > 16000 && value < 17000);
                        count[0]++;
                    });
        assertEquals(48000, count[0]);
    }

    @Test
    public void resamplerClampsAndHandles44100() throws Exception {
        PcmResampler r = new PcmResampler(44100);
        int[] count = {0};
        for (int i = 0; i < 44100; i++)
            r.sample(
                    2,
                    value -> {
                        assertEquals(32767, value);
                        count[0]++;
                    });
        assertEquals(16000, count[0]);
    }

    @Test
    public void partSelectionUsesPartDuration() throws Exception {
        Video v =
                Video.from(
                        new JSONObject(
                                "{\"bvid\":\"BV1xx411c7mD\",\"title\":\"合集\",\"duration\":600,\"pages\":[{\"page\":1,\"cid\":5,\"part\":\"一\",\"duration\":200},{\"page\":2,\"cid\":6,\"part\":\"二\",\"duration\":400}]}"));
        v.selectPage(2);
        assertEquals(6, v.cid);
        assertEquals(400, v.duration);
        assertTrue(v.url(30).endsWith("p=2&t=30&start_progress=30000"));
        assertThrows(IllegalArgumentException.class, () -> v.selectPage(3));
    }

    @Test
    public void playbackLinkUsesSecondsForWebAndMillisecondsForAndroid() throws Exception {
        Video v = Video.from(new JSONObject().put("bvid", "BV1xx411c7mD").put("page", 3));
        assertEquals(
                "https://www.bilibili.com/video/BV1xx411c7mD/?p=3&t=125&start_progress=125000",
                v.url(125));
        assertTrue(v.url(0).endsWith("t=0&start_progress=0"));
        assertTrue(v.url(-10).endsWith("t=0&start_progress=0"));
    }

    @Test
    public void playbackMillisecondsDoNotOverflowInteger() throws Exception {
        Video v = Video.from(new JSONObject().put("bvid", "BV1xx411c7mD"));
        assertTrue(v.url(Integer.MAX_VALUE).endsWith("start_progress=2147483647000"));
    }

    @Test
    public void previewDoesNotShowJsonScaffolding() {
        assertEquals("测试\n概览", Summary.overviewPreview("{\"overview\":\"测试\\n概览"));
        assertEquals("", Summary.overviewPreview("{\"chapters\":[]"));
    }
}
