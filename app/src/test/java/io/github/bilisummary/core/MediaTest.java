package io.github.bilisummary.core;

import static org.junit.Assert.*;

import io.github.bilisummary.Transcriber;

import okhttp3.*;

import org.junit.*;
import org.junit.rules.TemporaryFolder;

import java.io.*;
import java.nio.file.Files;
import java.util.*;

public class MediaTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private static final String PATH = "/upgcxcode/01/02/123/main.m4s";
    private static final String URL = "https://a.bilivideo.com" + PATH;
    private final List<Request> seen = new ArrayList<>();

    private Net fake(Interceptor handler) {
        return new Net(
                new OkHttpClient.Builder()
                        .followRedirects(false)
                        .addInterceptor(
                                c -> {
                                    seen.add(c.request());
                                    return handler.intercept(c);
                                })
                        .build());
    }

    private Response.Builder reply(Interceptor.Chain c, int code) {
        return new Response.Builder()
                .request(c.request())
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message("test")
                .body(ResponseBody.create("data", MediaType.get("audio/mp4")));
    }

    @Test
    public void webMediaFollowsSamePathWithoutCredentials() throws Exception {
        Net net =
                fake(
                        c ->
                                seen.size() == 1
                                        ? reply(c, 302)
                                                .header(
                                                        "Location",
                                                        "https://zz12.yirujs.com" + PATH + "?v=2")
                                                .build()
                                        : reply(c, 206)
                                                .header("Content-Range", "bytes 0-3/4")
                                                .build());
        File out = temp.newFile();
        net.download(URL, out, new TaskToken());
        assertEquals("data", new String(Files.readAllBytes(out.toPath()), java.nio.charset.StandardCharsets.UTF_8));
        assertEquals(2, seen.size());
        for (Request r : seen) {
            assertFalse(r.header("User-Agent").contains("Mobile"));
            assertEquals("bytes=0-", r.header("Range"));
            assertEquals("https://www.bilibili.com/", r.header("Referer"));
            assertNull(r.header("Authorization"));
            assertNull(r.header("Cookie"));
        }
    }

    @Test
    public void unsafeRedirectsStopBeforeSecondRequest() throws Exception {
        for (String location :
                List.of(
                        "http://a.bilivideo.com" + PATH,
                        "https://zz12.yirujs.com.example.org" + PATH,
                        "https://b.bilivideo.com/other",
                        "https://example.org" + PATH)) {
            seen.clear();
            Net net = fake(c -> reply(c, 302).header("Location", location).build());
            assertThrows(
                    IOException.class, () -> net.download(URL, temp.newFile(), new TaskToken()));
            assertEquals(1, seen.size());
        }
    }

    @Test
    public void failuresAreGroupedWithoutSignedQueryOrErrorBodies() throws Exception {
        Net net =
                fake(
                        c ->
                                reply(c, seen.size() < 3 ? 403 : 206)
                                        .header("Content-Range", "bytes 0-3/10")
                                        .build());
        Settings s = new Settings();
        s.consent = true;
        s.transcriptionApiKey = UUID.randomUUID().toString();
        Transcriber service = new Transcriber(net, s, temp.getRoot());
        IOException e =
                assertThrows(
                        IOException.class,
                        () ->
                                service.run(
                                        List.of(URL + "?private", URL, URL),
                                        new TaskToken(),
                                        p -> {}));
        assertTrue(e.getMessage().contains("HTTP 403 × 2"));
        assertTrue(e.getMessage().contains("分段不完整"));
        assertFalse(e.getMessage().contains("private"));
        assertEquals(0, temp.getRoot().list().length);
    }

    @Test
    public void cancellationStopsRedirect() {
        TaskToken t = new TaskToken();
        Net net =
                fake(
                        c -> {
                            t.cancel();
                            return reply(c, 302).header("Location", URL).build();
                        });
        assertThrows(InterruptedIOException.class, () -> net.download(URL, temp.newFile(), t));
        assertEquals(1, seen.size());
    }

    @Test
    public void watchLaterMatchesAcrossPartsButRejectsConflicts() {
        Video current = new Video(), item = new Video();
        current.bvid = item.bvid = "BV1qW411N7FU";
        item.aid = 1;
        current.cid = 2;
        item.cid = 3;
        assertSame(item, BiliApi.watchLaterMatch(current, List.of(item)));
        current.aid = 2;
        assertNull(BiliApi.watchLaterMatch(current, List.of(item)));
        current.aid = 1;
        item.bvid = "BV1xx411c7mD";
        assertNull(BiliApi.watchLaterMatch(current, List.of(item)));
    }

    @Test
    public void titleGuidanceKeepsProtocol() throws Exception {
        Video v = new Video();
        v.title = "你不知道的三个技巧";
        Transcript t = new Transcript();
        t.add(0, 1, "原文");
        t.build(500);
        String p = Summary.messages(v, t, "request123").getJSONObject(1).getString("content");
        for (String part : List.of("疑似隐藏清单", "request123", "mismatch", "T001", "原文", "没有正面回答"))
            assertTrue(p.contains(part));
        v.title += "？";
        assertFalse(
                Summary.messages(v, t, "request123")
                        .getJSONObject(1)
                        .getString("content")
                        .contains("疑似隐藏清单"));
    }
}
