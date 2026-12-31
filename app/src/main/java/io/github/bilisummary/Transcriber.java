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
        if (s.transcriptionProvider.equals("dashscope_filetrans") && !s.useTemporaryUpload())
            return dashscope(urls.get(0), token, progress);
        File source = File.createTempFile("bili-audio-", ".media", temp);
        try {
            boolean downloaded = false;
            Map<String, Integer> failures = new LinkedHashMap<>();
            int indexOfUrl = 0;
            for (String url : urls) {
                token.check();
                try {
                    progress.accept("正在下载音频 · 线路 " + (++indexOfUrl) + "/" + urls.size());
                    net.download(url, source, token);
                    downloaded = true;
                    break;
                } catch (IOException e) {
                    token.check();
                    failures.merge(e.getMessage(), 1, Integer::sum);
                }
            }
            if (!downloaded) {
                StringJoiner reasons = new StringJoiner("，");
                failures.forEach((reason, count) -> reasons.add(reason + " × " + count));
                throw new IOException("音频下载失败（" + reasons + "）。");
            }
            token.check();
            if (s.useTemporaryUpload()) {
                progress.accept("正在上传原始音轨至百炼临时存储…");
                String audio = uploadTemporary(source, token);
                return dashscope(audio, token, progress);
            }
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

    private String uploadTemporary(File source, TaskToken t) throws Exception {
        HttpUrl policyUrl =
                HttpUrl.get(s.transcriptionEndpoint())
                        .newBuilder()
                        .encodedPath("/api/v1/uploads")
                        .addQueryParameter("action", "getPolicy")
                        .addQueryParameter("model", s.transcriptionModel)
                        .build();
        JSONObject data =
                net.json(
                                Net.request(policyUrl.toString())
                                        .header("Authorization", "Bearer " + s.transcriptionApiKey)
                                        .build(),
                                t)
                        .getJSONObject("data");
        String host = "https://dashscope-file-mgr.oss-cn-beijing.aliyuncs.com";
        if (!host.equals(data.optString("upload_host").replaceAll("/+$", ""))
                || !"private".equals(data.optString("x_oss_object_acl"))
                || data.optString("upload_dir").isEmpty()) {
            throw new IOException("百炼未返回有效的北京区私有上传凭证，请检查服务地域。");
        }
        String name = UUID.randomUUID() + ".m4a";
        String key = data.getString("upload_dir") + "/" + name;
        RequestBody form =
                new MultipartBody.Builder()
                        .setType(MultipartBody.FORM)
                        .addFormDataPart("OSSAccessKeyId", data.getString("oss_access_key_id"))
                        .addFormDataPart("Signature", data.getString("signature"))
                        .addFormDataPart("policy", data.getString("policy"))
                        .addFormDataPart("x-oss-object-acl", "private")
                        .addFormDataPart(
                                "x-oss-forbid-overwrite", data.getString("x_oss_forbid_overwrite"))
                        .addFormDataPart("key", key)
                        .addFormDataPart("success_action_status", "200")
                        .addFormDataPart(
                                "file",
                                name,
                                RequestBody.create(source, MediaType.get("audio/mp4")))
                        .build();
        net.execute(Net.request(host).post(form).build(), t, res -> null);
        return "oss://" + key;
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
        Request.Builder submit =
                Net.request(endpoint)
                        .header("Authorization", "Bearer " + s.transcriptionApiKey)
                        .header("X-DashScope-Async", "enable");
        if (s.useTemporaryUpload()) submit.header("X-DashScope-OssResourceResolve", "enable");
        JSONObject response =
                net.json(submit.post(RequestBody.create(payload.toString(), Net.JSON)).build(), t);
        JSONObject output = response.optJSONObject("output");
        String id = output == null ? "" : output.optString("task_id");
        if (id.isEmpty()) throw new IOException("转写服务没有返回任务编号，请检查模型和转写服务配置。");
        HttpUrl task =
                HttpUrl.get(endpoint)
                        .newBuilder()
                        .encodedPath("/api/v1/tasks")
                        .addPathSegment(id)
                        .build();
        long start = System.nanoTime();
        while ((System.nanoTime() - start) / 1_000_000_000L < s.pollTimeout) {
            long elapsed = (System.nanoTime() - start) / 1_000_000_000L;
            t.sleep(elapsed < 15 ? Math.min(2, s.pollInterval) : s.pollInterval);
            t.check();
            JSONObject r =
                    net.json(
                            Net.request(task.toString())
                                    .header("Authorization", "Bearer " + s.transcriptionApiKey)
                                    .build(),
                            t);
            JSONObject o = r.optJSONObject("output");
            if (o == null) throw new IOException("转写状态响应无效。");
            if (o.has("task_id") && !id.equals(o.optString("task_id")))
                throw new IOException("转写任务编号不匹配，已丢弃结果。");
            String status = o.optString("task_status");
            if (status.equals("PENDING") || status.equals("RUNNING")) {
                progress.accept(
                        (status.equals("PENDING") ? "正在排队" : "正在转写")
                                + " · 已等待 "
                                + (System.nanoTime() - start) / 1_000_000_000L
                                + " 秒");
                continue;
            }
            checkFile(o);
            if (status.equals("SUCCEEDED")) {
                progress.accept("正在读取转写结果…");
                return dashscopeResult(o, t);
            }
            if (status.equals("FAILED") || status.equals("CANCELED"))
                throw new IOException("云端转写失败或取消。若音频被拒绝访问，请改用 OpenAI 兼容上传模式。");
        }
        throw new IOException("转写等待超时，可在设置中增加等待时间。");
    }

    private void checkFile(JSONObject data) throws IOException {
        if (data.optString("code").contains("FILE_403_FORBIDDEN")
                || data.optString("message").contains("FILE_403_FORBIDDEN"))
            throw new IOException(
                    s.useTemporaryUpload()
                            ? "百炼无法读取临时音轨（403），请确认使用北京地域的密钥和服务地址。"
                            : "服务无法读取 B 站直链（403），请改用百炼北京区预设或 OpenAI 兼容上传。");
        if ("FAILED".equals(data.optString("subtask_status")))
            throw new IOException("文件转写失败，请检查音频和模型设置。");
    }

    private Transcript dashscopeResult(JSONObject output, TaskToken t) throws Exception {
        Transcript result = new Transcript();
        result.source = "音频转写";
        JSONArray items = output.optJSONArray("results");
        if (items != null && items.length() > 1) throw new IOException("单条音轨返回了多个文件，已停止总结。");
        if (items != null)
            for (int i = 0; i < items.length(); i++) {
                t.check();
                JSONObject item = items.getJSONObject(i);
                checkFile(item);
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
