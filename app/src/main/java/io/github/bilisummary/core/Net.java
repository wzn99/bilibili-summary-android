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

    public void download(String url, File file, TaskToken t) throws Exception {
        execute(
                request(url)
                        .header("Referer", "https://www.bilibili.com/")
                        .header("Range", "bytes=0-")
                        .build(),
                t,
                r -> {
                    if (r.body() == null) throw new IOException("音频为空。");
                    try (InputStream in = r.body().byteStream();
                            OutputStream out = new FileOutputStream(file)) {
                        byte[] b = new byte[65536];
                        int n;
                        long size = 0;
                        while ((n = in.read(b)) != -1) {
                            t.check();
                            size += n;
                            if (size > 512L * 1024 * 1024)
                                throw new IOException("音频超过 512 MB，请选择更短的分 P。");
                            out.write(b, 0, n);
                        }
                        if (size == 0) throw new IOException("音频为空。");
                    }
                    return null;
                });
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
