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
    public String input = "", failedUrl = "";
    public int tab;
    public String lastClipboard = "";

    // Only the latest successful transcription is retained in memory. Recheck playback first.
    private volatile RecentTranscript recent;

    private record RecentTranscript(List<String> identity, long created, Transcript transcript) {}

    public void clearTranscript() {
        recent = null;
    }

    private Transcript transcribe(
            Video video,
            Settings settings,
            Net net,
            BiliApi bili,
            TaskToken token,
            java.util.function.Consumer<String> progress)
            throws Exception {
        progress.accept("正在获取音频地址…");
        List<String> urls = bili.audio(video, settings.useTemporaryUpload(), token);
        token.check();
        List<String> identity =
                Arrays.asList(
                        video.key(),
                        String.valueOf(video.page),
                        String.valueOf(video.duration),
                        settings.transcriptionProvider,
                        settings.transcriptionEndpoint(),
                        settings.transcriptionModel,
                        String.valueOf(settings.effectiveChunkSeconds()));
        RecentTranscript hit = recent;
        if (hit != null
                && hit.identity.equals(identity)
                && System.nanoTime() - hit.created < TimeUnit.HOURS.toNanos(1)) {
            progress.accept("正在复用本次会话的转写…");
            return hit.transcript;
        }
        Transcript result =
                new Transcriber(net, settings, getCacheDir()).run(urls, token, progress);
        token.check();
        if (!result.lines.isEmpty()
                && result.lines.size() <= 15000
                && result.lines.stream().mapToLong(line -> line.text().length()).sum() <= 300000)
            recent = new RecentTranscript(identity, System.nanoTime(), result);
        return result;
    }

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
        startInputs(inputs, refresh, false);
    }

    public void fromAudio(String url) {
        startInputs(Collections.singletonList(url), true, true);
    }

    private void startInputs(List<String> inputs, boolean refresh, boolean audioOnly) {
        cancel();
        TaskToken token = new TaskToken();
        active = token;
        running = true;
        record = null;
        failedUrl = "";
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
                        String stage = "读取视频信息";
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
                            if (!refresh && Summary.canReuse(cached, video)) {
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
                            stage = "读取字幕";
                            settings.validateSummary();
                            post(
                                    token,
                                    () ->
                                            status =
                                                    prefix
                                                            + (audioOnly
                                                                    ? "正在准备音轨 · "
                                                                    : "正在读取字幕 · ")
                                                            + video.title);
                            Transcript transcript;
                            String subtitleReason = "B 站未返回可读取的独立字幕（画面内嵌文字不属于独立字幕）。";
                            try {
                                transcript =
                                        audioOnly ? new Transcript() : bili.subtitles(video, token);
                            } catch (BiliApi.SubtitleAccessException e) {
                                token.check();
                                subtitleReason = e.getMessage();
                                transcript = new Transcript();
                            }
                            if (transcript.lines.isEmpty()) {
                                stage = "音频转写";
                                settings.validateTranscription(
                                        audioOnly ? "已选择音频总结。" : subtitleReason);
                                if (refresh) clearTranscript();
                                transcript =
                                        transcribe(
                                                video,
                                                settings,
                                                net,
                                                bili,
                                                token,
                                                text -> post(token, () -> status = prefix + text));
                            }
                            token.check();
                            if (video.duration > 0
                                    && transcript.lines.stream()
                                            .anyMatch(
                                                    l ->
                                                            l.start() > video.duration + 5
                                                                    || l.end()
                                                                            > video.duration + 5))
                                throw new IllegalArgumentException("原文时间超出视频时长，请用音频重新总结。");
                            stage = "生成总结";
                            String requestId = UUID.randomUUID().toString().substring(0, 8);
                            transcript.build(settings.maxTranscriptChars);
                            post(token, () -> status = prefix + "正在生成总结…");
                            StringBuilder partial = new StringBuilder();
                            long[] lastUpdate = {0};
                            String raw =
                                    new LlmClient(net, settings)
                                            .complete(
                                                    Summary.messages(video, transcript, requestId),
                                                    true,
                                                    token,
                                                    delta -> {
                                                        partial.append(delta);
                                                        long now = System.nanoTime();
                                                        if (now - lastUpdate[0] > 120_000_000L) {
                                                            lastUpdate[0] = now;
                                                            String part = partial.toString();
                                                            String p =
                                                                    part.contains(requestId)
                                                                            ? Summary
                                                                                    .overviewPreview(
                                                                                            part)
                                                                            : "";
                                                            post(token, () -> preview = p);
                                                        }
                                                    });
                            token.check();
                            JSONObject summary = Summary.parse(raw, transcript.anchors, requestId);
                            JSONObject result =
                                    new JSONObject()
                                            .put("protocol", Summary.PROTOCOL)
                                            .put("contentVersion", Summary.CONTENT_VERSION)
                                            .put("video", video.json())
                                            .put("summary", summary)
                                            .put("source", transcript.source)
                                            .put("clipped", transcript.clipped)
                                            .put("createdAt", System.currentTimeMillis())
                                            .put("model", settings.model)
                                            .put("transcript", transcript.text)
                                            .put("qa", new JSONArray());
                            token.check();
                            stage = "保存总结";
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
                            String reason = stage + "失败 · " + safeError(e);
                            failures.add(VideoInput.bvid(queue.get(index)) + "：" + reason);
                            if (queue.size() == 1)
                                post(
                                        token,
                                        () -> {
                                            error = reason;
                                            failedUrl = queue.get(0);
                                        });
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
