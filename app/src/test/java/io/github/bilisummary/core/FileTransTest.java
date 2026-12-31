package io.github.bilisummary.core;

import static org.junit.Assert.*;

import io.github.bilisummary.Transcriber;

import okhttp3.*;

import okio.Buffer;

import org.json.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;

import java.io.*;
import java.util.*;

public class FileTransTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private final List<Request> requests = new ArrayList<>();
    private final Settings settings = new Settings();
    private static final String AUDIO = "https://a.bilivideo.com/audio.m4s";
    private static final String POLICY =
            """
            {"data":{"upload_host":"https://dashscope-file-mgr.oss-cn-beijing.aliyuncs.com",
             "upload_dir":"tmp","x_oss_object_acl":"private","x_oss_forbid_overwrite":"true",
             "oss_access_key_id":"id","signature":"signature","policy":"policy"}}
            """;
    private static final String TASK = "{\"output\":{\"task_id\":\"t1\"}}";

    private Transcriber fixture(String... replies) {
        Queue<String> queue = new ArrayDeque<>(Arrays.asList(replies));
        Net net =
                new Net(
                        new OkHttpClient.Builder()
                                .addInterceptor(
                                        chain -> {
                                            requests.add(chain.request());
                                            return new Response.Builder()
                                                    .request(chain.request())
                                                    .protocol(Protocol.HTTP_1_1)
                                                    .code(200)
                                                    .message("OK")
                                                    .body(
                                                            ResponseBody.create(
                                                                    queue.remove(),
                                                                    chain.request()
                                                                                    .url()
                                                                                    .host()
                                                                                    .equals(
                                                                                            "a.bilivideo.com")
                                                                            ? MediaType.get(
                                                                                    "audio/mp4")
                                                                            : Net.JSON))
                                                    .build();
                                        })
                                .build());
        settings.consent = true;
        settings.transcriptionApiKey = UUID.randomUUID().toString();
        settings.pollInterval = 1;
        return new Transcriber(net, settings, temp.getRoot());
    }

    @Test
    public void newAndExistingPresetsRemainDistinct() throws Exception {
        assertTrue(Settings.from(new JSONObject()).useTemporaryUpload());
        Settings old =
                Settings.from(new JSONObject().put("transcriptionProvider", "openai_compatible"));
        assertEquals("openai/whisper-large-v3-turbo", old.transcriptionModel);
        assertFalse(old.useTemporaryUpload());
        assertEquals(
                "qwen-audio-3.0-asr-flash-filetrans",
                Settings.from(
                                settings.json(false)
                                        .put(
                                                "transcriptionModel",
                                                "qwen-audio-3.0-asr-flash-filetrans"))
                        .transcriptionModel);
        settings.transcriptionBaseUrl = "https://example.cn-beijing.maas.aliyuncs.com";
        assertTrue(settings.useTemporaryUpload());
        settings.transcriptionBaseUrl += ".example.org";
        assertFalse(settings.useTemporaryUpload());
    }

    @Test
    public void onlyLowBandwidthStandaloneAudioIsEligible() throws Exception {
        JSONObject data =
                new JSONObject(
                        """
{"dash":{"audio":[
 {"mimeType":"audio/mp4","bandwidth":128000,"baseUrl":"https://a.bilivideo.com/high"},
 {"mime_type":"audio/mp4","bandwidth":64000,"base_url":"https://a.bilivideo.com/low"},
 {"mime_type":"audio/mp4","base_url":"https://invalid.example/audio"}]},
 "durl":[{"url":"https://a.bilivideo.com/video"}]}
""");
        assertEquals(
                Arrays.asList("https://a.bilivideo.com/low", "https://a.bilivideo.com/high"),
                BiliApi.audioUrls(data, true));
        data.remove("dash");
        assertThrows(IOException.class, () -> BiliApi.audioUrls(data, true));
        assertEquals(1, BiliApi.audioUrls(data, false).size());
    }

    @Test
    public void fileUploadIsPrivateAndTimesAreSeconds() throws Exception {
        Transcript result =
                fixture(
                                "audio",
                                POLICY,
                                "",
                                TASK,
                                """
{"output":{"task_status":"SUCCEEDED","results":[{"transcription_url":"https://result.example/transcript"}]}}
""",
                                """
{"transcripts":[{"sentences":[{"begin_time":1250,"end_time":3490,"text":"一句话"}]}]}
""")
                        .run(Collections.singletonList(AUDIO), new TaskToken(), s -> {});
        assertEquals(1.25, result.lines.get(0).start(), 0.001);
        assertEquals(3.49, result.lines.get(0).end(), 0.001);
        assertEquals(6, requests.size());
        for (Request r : requests) {
            assertNull(r.header("Cookie"));
            assertEquals(
                    r.url().host().equals("dashscope.aliyuncs.com"),
                    r.header("Authorization") != null);
        }
        assertTrue(requests.get(2).body() instanceof MultipartBody);
        Request submit = requests.get(3);
        assertEquals("enable", submit.header("X-DashScope-OssResourceResolve"));
        Buffer b = new Buffer();
        submit.body().writeTo(b);
        String url =
                new JSONObject(b.readUtf8())
                        .getJSONObject("input")
                        .getJSONArray("file_urls")
                        .getString(0);
        assertTrue(url.startsWith("oss://tmp/") && url.endsWith(".m4a"));
        assertEquals(0, temp.getRoot().list().length);
    }

    @Test
    public void rejectForeignUploadHostAndCleanUp() {
        Transcriber service =
                fixture("audio", POLICY.replace("aliyuncs.com", "aliyuncs.com.invalid"));
        assertThrows(
                IOException.class,
                () -> service.run(Collections.singletonList(AUDIO), new TaskToken(), s -> {}));
        assertEquals(2, requests.size());
        assertEquals(0, temp.getRoot().list().length);
    }

    @Test
    public void cancelBeforeUploadCleansUp() {
        TaskToken t = new TaskToken();
        Transcriber service = fixture("audio");
        assertThrows(
                InterruptedIOException.class,
                () ->
                        service.run(
                                Collections.singletonList(AUDIO),
                                t,
                                s -> {
                                    if (s.contains("上传")) t.cancel();
                                }));
        assertEquals(1, requests.size());
        assertEquals(0, temp.getRoot().list().length);
    }

    @Test
    public void customFiletransReportsFailedSubtaskWithoutUploading() {
        settings.transcriptionBaseUrl = "https://custom.example/api";
        Transcriber service =
                fixture(
                        TASK,
                        """
{"output":{"task_status":"SUCCEEDED","results":[{"subtask_status":"FAILED","code":"FILE_403_FORBIDDEN"}]}}
""");
        IOException error =
                assertThrows(
                        IOException.class,
                        () ->
                                service.run(
                                        Collections.singletonList(AUDIO),
                                        new TaskToken(),
                                        s -> {}));
        assertTrue(error.getMessage().contains("403"));
        assertEquals(2, requests.size());
    }

    @Test
    public void rejectsAnotherTask() {
        settings.transcriptionBaseUrl = "https://custom.example/api";
        Transcriber service =
                fixture(
                        TASK,
                        "{\"output\":{\"task_id\":\"other\",\"task_status\":\"SUCCEEDED\",\"results\":[{\"text\":\"wrong\"}]}}");
        assertTrue(
                assertThrows(
                                IOException.class,
                                () ->
                                        service.run(
                                                Collections.singletonList(AUDIO),
                                                new TaskToken(),
                                                s -> {}))
                        .getMessage()
                        .contains("任务编号"));
    }

    @Test
    public void rejectsIncompleteNonStreamingResponses() throws Exception {
        assertThrows(
                IOException.class,
                () -> LlmClient.validateFinish(new JSONObject().put("finish_reason", "length")));
        assertThrows(
                IOException.class,
                () ->
                        LlmClient.validateFinish(
                                new JSONObject().put("finish_reason", "content_filter")));
    }
}
