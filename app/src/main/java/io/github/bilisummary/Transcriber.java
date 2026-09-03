package io.github.bilisummary;

import io.github.bilisummary.core.*;

import okhttp3.*;

import org.json.*;

import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.function.Consumer;

public final class Transcriber {
    private final Net net;
    private final Settings s;
    private final File temp;

    public Transcriber(Net net, Settings s, File temp) {
        this.net = net;
        this.s = s;
        this.temp = temp;
    }

    public Transcript run(List<String> urls, TaskToken token, Consumer<String> progress)
            throws Exception {
        s.validateTranscription();
        if (s.transcriptionProvider.equals("dashscope_filetrans"))
            return dashscope(urls.get(0), token, progress);
        File source = File.createTempFile("bili-audio-", ".media", temp);
        try {
            boolean downloaded = false;
            for (String url : urls) {
                token.check();
                try {
                    progress.accept("正在下载音频…");
                    net.download(url, source, token);
                    downloaded = true;
                    break;
                } catch (Exception e) {
                    token.check();
                }
            }
            if (!downloaded) throw new IOException("所有音频线路均下载失败，请稍后重试或重新登录。");
            progress.accept("正在准备音频分片…");
            Transcript transcript = new Transcript();
            transcript.source = "音频转写";
            AudioDecoder.decode(
                    source,
                    temp,
                    s.effectiveChunkSeconds(),
                    token,
                    (wav, offset, index) -> {
                        progress.accept("正在转写第 " + index + " 段 · " + VideoInput.time(offset));
                        transcript.appendTranscription(upload(wav, token), offset);
                    });
            return transcript;
        } finally {
            source.delete();
        }
    }

    private JSONObject upload(File wav, TaskToken t) throws Exception {
        String endpoint = s.transcriptionEndpoint();
        RequestBody body;
        if (Net.host(HttpUrl.get(endpoint).host(), "openrouter.ai")) {
            String b64 = Base64.getEncoder().encodeToString(Files.readAllBytes(wav.toPath()));
            JSONObject payload =
                    new JSONObject()
                            .put("model", s.transcriptionModel)
                            .put(
                                    "input_audio",
                                    new JSONObject().put("data", b64).put("format", "wav"))
                            .put("response_format", "verbose_json")
                            .put("timestamp_granularities", new JSONArray().put("segment"));
            body = RequestBody.create(payload.toString(), Net.JSON);
        } else
            body =
                    new MultipartBody.Builder()
                            .setType(MultipartBody.FORM)
                            .addFormDataPart("model", s.transcriptionModel)
                            .addFormDataPart("response_format", "verbose_json")
                            .addFormDataPart("timestamp_granularities[]", "segment")
                            .addFormDataPart(
                                    "file",
                                    wav.getName(),
                                    RequestBody.create(wav, MediaType.get("audio/wav")))
                            .build();
        return net.json(
                Net.request(endpoint)
                        .header("Authorization", "Bearer " + s.transcriptionApiKey)
                        .post(body)
                        .build(),
                t);
    }

    private Transcript dashscope(String audio, TaskToken t, Consumer<String> progress)
            throws Exception {
        String endpoint = s.transcriptionEndpoint();
        progress.accept("正在提交 DashScope 转写任务…");
        JSONObject payload =
                new JSONObject()
                        .put("model", s.transcriptionModel)
                        .put(
                                "input",
                                new JSONObject().put("file_urls", new JSONArray().put(audio)));
        JSONObject response =
                net.json(
                        Net.request(endpoint)
                                .header("Authorization", "Bearer " + s.transcriptionApiKey)
                                .header("X-DashScope-Async", "enable")
                                .post(RequestBody.create(payload.toString(), Net.JSON))
                                .build(),
                        t);
        JSONObject output = response.optJSONObject("output");
        String id = output == null ? "" : output.optString("task_id");
        if (id.isEmpty()) throw new IOException("转写服务没有返回任务编号，请检查模型和转写服务配置。");
        HttpUrl task =
                HttpUrl.get(endpoint).newBuilder().encodedPath("/api/v1/tasks/" + id).build();
        long start = System.nanoTime();
        while ((System.nanoTime() - start) / 1_000_000_000L < s.pollTimeout) {
            t.sleep(s.pollInterval);
            progress.accept("正在等待云端转写完成…");
            JSONObject r =
                    net.json(
                            Net.request(task.toString())
                                    .header("Authorization", "Bearer " + s.transcriptionApiKey)
                                    .build(),
                            t);
            JSONObject o = r.optJSONObject("output");
            if (o == null) throw new IOException("转写状态响应无效。");
            String status = o.optString("task_status");
            if (status.equals("SUCCEEDED")) return dashscopeResult(o, t);
            if (status.equals("FAILED") || status.equals("CANCELED"))
                throw new IOException("云端转写失败或取消。若音频被拒绝访问，请改用 OpenAI 兼容上传模式。");
        }
        throw new IOException("转写等待超时，可在设置中增加等待时间。");
    }

    private Transcript dashscopeResult(JSONObject output, TaskToken t) throws Exception {
        Transcript result = new Transcript();
        result.source = "音频转写";
        JSONArray items = output.optJSONArray("results");
        if (items != null)
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.getJSONObject(i);
                JSONObject nested = item.optJSONObject("output");
                if (nested != null) item = nested;
                if (item.has("transcription_url")) {
                    String url = item.getString("transcription_url");
                    if (!HttpUrl.get(url).isHttps()) throw new IOException("转写结果地址不安全。");
                    JSONArray transcripts = net.get(url, t).optJSONArray("transcripts");
                    if (transcripts != null)
                        for (int k = 0; k < transcripts.length(); k++)
                            appendSentences(result, transcripts.getJSONObject(k));
                } else appendSentences(result, item);
            }
        if (result.lines.isEmpty()) throw new IOException("转写成功但没有返回文本。");
        return result;
    }

    private static void appendSentences(Transcript result, JSONObject item) {
        JSONArray a = item.optJSONArray("sentences");
        int before = result.lines.size();
        if (a != null)
            for (int i = 0; i < a.length(); i++) {
                JSONObject j = a.optJSONObject(i);
                if (j != null)
                    result.add(
                            j.optDouble("begin_time", 0) / 1000,
                            j.optDouble("end_time", 0) / 1000,
                            j.optString("text"));
            }
        if (before == result.lines.size()) result.add(0, 0, item.optString("text"));
    }
}
