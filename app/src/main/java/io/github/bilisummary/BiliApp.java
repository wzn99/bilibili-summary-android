package io.github.bilisummary;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;

import io.github.bilisummary.core.*;

import org.json.*;

import java.util.*;
import java.util.concurrent.*;

public final class BiliApp extends Application {
    public Store store;
    public final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    public interface Listener {
        void changed();
    }

    private Listener listener;
    private volatile TaskToken active;
    public boolean running;
    public String status = "", preview = "", error = "", batchReport = "";
    public JSONObject record;
    public String input = "";
    public int tab;
    public String lastClipboard = "";

    @Override
    public void onCreate() {
        super.onCreate();
        store = new Store(this);
        java.io.File[] stale =
                getCacheDir()
                        .listFiles(
                                (dir, name) ->
                                        (name.startsWith("bili-audio-") && name.endsWith(".media"))
                                                || (name.startsWith("chunk-")
                                                        && name.endsWith(".wav")));
        if (stale != null) for (java.io.File file : stale) file.delete();
    }

    public void listen(Listener l) {
        listener = l;
    }

    private void notifyUi() {
        if (listener != null) listener.changed();
    }

    private void post(TaskToken token, Runnable update) {
        main.post(
                () -> {
                    if (active != token || token.isCanceled()) return;
                    update.run();
                    notifyUi();
                });
    }

    public void cancel() {
        TaskToken t = active;
        if (t != null) t.cancel();
        active = null;
        if (running) {
            running = false;
            status = "已取消";
            preview = "";
            notifyUi();
        }
    }

    public void start(String input, boolean refresh) {
        startInputs(Collections.singletonList(input), refresh);
    }

    public void startInputs(List<String> inputs, boolean refresh) {
        cancel();
        TaskToken token = new TaskToken();
        active = token;
        running = true;
        record = null;
        error = "";
        preview = "";
        batchReport = "";
        status = "准备读取视频…";
        tab = 0;
        notifyUi();
        List<String> queue = new ArrayList<>(inputs);
        worker.execute(
                () -> {
                    int success = 0;
                    List<String> failures = new ArrayList<>();
                    JSONObject last = null;
                    for (int index = 0; index < queue.size(); index++) {
                        if (token.isCanceled()) return;
                        final String prefix =
                                queue.size() > 1
                                        ? "[" + (index + 1) + "/" + queue.size() + "] "
                                        : "";
                        try {
                            Settings settings = store.settings();
                            Net net = new Net(settings.requestTimeout);
                            BiliApi bili = new BiliApi(net, store.cookie());
                            post(
                                    token,
                                    () -> {
                                        preview = "";
                                        status = prefix + "正在读取视频信息…";
                                    });
                            Video video = bili.video(queue.get(index), token);
                            JSONObject cached = store.get(video.key());
                            if (!refresh
                                    && cached != null
                                    && Summary.PROTOCOL.equals(cached.optString("protocol"))) {
                                last = cached;
                                success++;
                                JSONObject item = last;
                                post(
                                        token,
                                        () -> {
                                            record = item;
                                            status = prefix + "已读取本地总结";
                                        });
                                continue;
                            }
                            settings.validateSummary();
                            post(token, () -> status = prefix + "正在读取字幕 · " + video.title);
                            Transcript transcript;
                            String subtitleReason = "B 站未返回可读取的独立字幕（画面内嵌文字不属于独立字幕）。";
                            try {
                                transcript = bili.subtitles(video, token);
                            } catch (BiliApi.SubtitleAccessException e) {
                                token.check();
                                subtitleReason = e.getMessage();
                                transcript = new Transcript();
                            }
                            if (transcript.lines.isEmpty()) {
                                settings.validateTranscription(subtitleReason);
                                transcript =
                                        new Transcriber(net, settings, getCacheDir())
                                                .run(
                                                        bili.audio(video, token),
                                                        token,
                                                        text ->
                                                                post(
                                                                        token,
                                                                        () ->
                                                                                status =
                                                                                        prefix
                                                                                                + text));
                            }
                            token.check();
                            transcript.build(settings.maxTranscriptChars);
                            post(token, () -> status = prefix + "正在生成总结…");
                            StringBuilder partial = new StringBuilder();
                            long[] lastUpdate = {0};
                            String raw =
                                    new LlmClient(net, settings)
                                            .complete(
                                                    Summary.messages(video, transcript),
                                                    true,
                                                    token,
                                                    delta -> {
                                                        partial.append(delta);
                                                        long now = System.nanoTime();
                                                        if (now - lastUpdate[0] > 120_000_000L) {
                                                            lastUpdate[0] = now;
                                                            String p =
                                                                    Summary.overviewPreview(
                                                                            partial.toString());
                                                            post(token, () -> preview = p);
                                                        }
                                                    });
                            token.check();
                            JSONObject summary = Summary.parse(raw, transcript.anchors);
                            JSONObject result =
                                    new JSONObject()
                                            .put("protocol", Summary.PROTOCOL)
                                            .put("video", video.json())
                                            .put("summary", summary)
                                            .put("source", transcript.source)
                                            .put("clipped", transcript.clipped)
                                            .put("createdAt", System.currentTimeMillis())
                                            .put("model", settings.model)
                                            .put("transcript", transcript.text)
                                            .put("qa", new JSONArray());
                            token.check();
                            store.put(result);
                            success++;
                            last = result;
                            post(
                                    token,
                                    () -> {
                                        record = result;
                                        status = prefix + "总结完成";
                                        preview = "";
                                    });
                        } catch (Exception e) {
                            if (token.isCanceled()) return;
                            String reason = safeError(e);
                            failures.add(VideoInput.bvid(queue.get(index)) + "：" + reason);
                            if (queue.size() == 1) post(token, () -> error = reason);
                        }
                    }
                    final int count = success;
                    final JSONObject finalRecord = last;
                    post(
                            token,
                            () -> {
                                running = false;
                                record = finalRecord;
                                preview = "";
                                status = count > 0 ? "总结完成" : "未能完成总结";
                                if (queue.size() > 1)
                                    batchReport =
                                            "已完成 "
                                                    + count
                                                    + " / "
                                                    + queue.size()
                                                    + " 个视频"
                                                    + (failures.isEmpty()
                                                            ? ""
                                                            : "\n" + String.join("\n", failures));
                            });
                });
    }

    public static String safeError(Exception e) {
        if (e instanceof java.net.UnknownHostException) return "无法连接服务器，请检查网络和服务地址。";
        if (e instanceof javax.net.ssl.SSLException) return "安全连接失败，请检查网络和服务证书。";
        if (e instanceof java.net.SocketTimeoutException
                || e instanceof java.io.InterruptedIOException) return "请求超时或已取消，可以重试或增加请求超时。";
        // JSON/parser messages can include upstream response fragments. Never display those.
        if (e instanceof JSONException) return "服务返回了无法识别的数据，请检查服务地址和模型设置。";
        if (e instanceof IllegalArgumentException || e instanceof java.io.IOException)
            return e.getMessage() == null ? "操作失败，请重试。" : e.getMessage();
        return "操作失败，请稍后重试。";
    }
}
