package io.github.bilisummary.core;

import okhttp3.*;

import org.json.JSONObject;

import java.io.*;
import java.util.concurrent.TimeUnit;

public final class Net {
    public static final String UA =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko)"
                    + " Chrome/124.0.0.0 Mobile Safari/537.36";
    public static final MediaType JSON = MediaType.get("application/json; charset=utf-8");
    private final OkHttpClient client;

    public Net(int timeout) {
        client =
                new OkHttpClient.Builder()
                        .connectTimeout(30, TimeUnit.SECONDS)
                        .readTimeout(timeout, TimeUnit.SECONDS)
                        .writeTimeout(timeout, TimeUnit.SECONDS)
                        .callTimeout(timeout, TimeUnit.SECONDS)
                        .followRedirects(false)
                        .followSslRedirects(false)
                        .build();
    }

    public interface Reader<T> {
        T read(Response response) throws Exception;
    }

    Net(OkHttpClient client) {
        this.client = client;
    }

    public <T> T execute(Request req, TaskToken token, Reader<T> reader) throws Exception {
        token.check();
        if (!req.url().isHttps()) throw new IOException("拒绝非 HTTPS 请求。");
        Call call = client.newCall(req);
        token.attach(call);
        try (Response r = call.execute()) {
            token.check();
            if (!r.isSuccessful())
                throw new IOException(
                        "请求 " + req.url().host() + " 失败（HTTP " + r.code() + "）。请检查服务地址、密钥或网络。");
            return reader.read(r);
        } finally {
            token.detach(call);
        }
    }

    public JSONObject json(Request r, TaskToken t) throws Exception {
        return execute(r, t, res -> new JSONObject(readBounded(res.body(), 24 * 1024 * 1024)));
    }

    public JSONObject get(String url, TaskToken t) throws Exception {
        return json(request(url).build(), t);
    }

    public static Request.Builder request(String url) {
        return new Request.Builder()
                .url(url)
                .header("User-Agent", UA)
                .header("Cache-Control", "no-cache, no-store");
    }

    public static String readBounded(ResponseBody body, int limit) throws Exception {
        if (body == null) throw new IOException("服务器没有返回内容。");
        try (InputStream in = body.byteStream();
                ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) != -1) {
                if (out.size() + n > limit) throw new IOException("服务器返回内容过大。");
                out.write(b, 0, n);
            }
            return out.toString("UTF-8");
        }
    }

    // The web playurl CDN rejects Android Mobile UAs on some mirrors (HTTP 403).
    private static final String MEDIA_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko)"
                    + " Chrome/131.0.0.0 Safari/537.36";
    private static final long MAX_MEDIA = 512L * 1024 * 1024;

    private static final class MediaFailure extends IOException {
        MediaFailure(String reason) {
            super(reason);
        }
    }

    public void download(String url, File file, TaskToken t) throws IOException {
        try {
            downloadMedia(url, file, t);
        } catch (IOException e) {
            t.check();
            if (e instanceof MediaFailure) throw e;
            if (e instanceof java.net.UnknownHostException) throw new MediaFailure("DNS 解析失败");
            if (e instanceof javax.net.ssl.SSLException) throw new MediaFailure("TLS 连接失败");
            if (e instanceof InterruptedIOException) throw new MediaFailure("超时");
            if (e instanceof FileNotFoundException) throw new MediaFailure("无法写入缓存");
            throw new MediaFailure("传输失败");
        }
    }

    private void downloadMedia(String url, File file, TaskToken t) throws IOException {
        if (!BiliApi.allowedMedia(url)) throw new MediaFailure("非受信音频地址");
        HttpUrl current = HttpUrl.get(url);
        for (int hop = 0; hop <= 3; hop++) {
            t.check();
            Request req =
                    request(current.toString())
                            .header("User-Agent", MEDIA_UA)
                            .header("Referer", "https://www.bilibili.com/")
                            .header("Accept", "*/*")
                            .header("Range", "bytes=0-")
                            .build();
            Call call = client.newCall(req);
            t.attach(call);
            try (Response r = call.execute()) {
                t.check();
                if (r.isRedirect()) {
                    HttpUrl next = current.resolve(r.header("Location", ""));
                    // Some upos mirrors delegate the same signed media path to zzNN.yirujs.com.
                    if (next == null
                            || !next.isHttps()
                            || !next.username().isEmpty()
                            || !next.password().isEmpty()
                            || !next.encodedPath().equals(current.encodedPath())
                            || !(BiliApi.allowedMedia(next.toString())
                                    || (next.port() == 443
                                            && next.host().matches("zz[0-9]+[.]yirujs[.]com")
                                            && next.encodedPath().startsWith("/upgcxcode/"))))
                        throw new MediaFailure("HTTP " + r.code() + " 跳转地址不受信");
                    current = next;
                    continue;
                }
                if (r.code() != 200 && r.code() != 206) throw new MediaFailure("HTTP " + r.code());
                ResponseBody body = r.body();
                if (body == null || body.contentLength() == 0) throw new MediaFailure("空文件");
                if (body.contentType() != null
                        && (body.contentType().type().equals("text")
                                || body.contentType().subtype().equals("json")))
                    throw new MediaFailure("返回非音频内容");
                long expected = body.contentLength();
                if (r.code() == 206) {
                    var range =
                            java.util.regex.Pattern.compile("bytes 0-([0-9]{1,18})/([0-9]{1,18})")
                                    .matcher(r.header("Content-Range", ""));
                    if (!range.matches()
                            || Long.parseLong(range.group(1)) + 1 != Long.parseLong(range.group(2)))
                        throw new MediaFailure("音频分段不完整");
                    expected = Long.parseLong(range.group(2));
                }
                if (expected > MAX_MEDIA) throw new MediaFailure("超过 512 MB");
                try (InputStream in = body.byteStream();
                        OutputStream out = new FileOutputStream(file)) {
                    byte[] b = new byte[65536];
                    long size = 0;
                    int n;
                    while ((n = in.read(b)) != -1) {
                        t.check();
                        size += n;
                        if (size > MAX_MEDIA) throw new MediaFailure("超过 512 MB");
                        out.write(b, 0, n);
                    }
                    t.check();
                    if (size == 0 || (expected >= 0 && size != expected))
                        throw new MediaFailure("音频不完整");
                    return;
                }
            } finally {
                t.detach(call);
            }
        }
        throw new MediaFailure("跳转次数过多");
    }

    public String resolveShort(String url, TaskToken token) throws Exception {
        HttpUrl current = HttpUrl.get(url);
        for (int i = 0; i < 6; i++) {
            if (!current.isHttps()
                    || !(current.host().equals("b23.tv") || host(current.host(), "bilibili.com")))
                throw new IOException("分享链接未跳转到 B 站。");
            String bv = VideoInput.bvid(current.toString());
            if (!bv.isEmpty()) return current.toString();
            Call call = client.newCall(request(current.toString()).build());
            token.attach(call);
            try (Response r = call.execute()) {
                token.check();
                String location = r.header("Location");
                if (!r.isRedirect() || location == null)
                    throw new IOException("无法解析这个短链接，请直接粘贴 BV 号。");
                HttpUrl next = current.resolve(location);
                if (next == null) throw new IOException("短链接跳转地址无效。");
                current = next;
            } finally {
                token.detach(call);
            }
        }
        throw new IOException("短链接跳转次数过多。");
    }

    public static boolean host(String candidate, String domain) {
        return candidate.equals(domain) || candidate.endsWith("." + domain);
    }
}
