package io.github.bilisummary.core;

import okhttp3.*;

import org.json.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

public final class LlmClient {
    private final Net net;
    private final Settings settings;

    public LlmClient(Net net, Settings s) {
        this.net = net;
        settings = s;
    }

    public String complete(
            JSONArray messages, boolean json, TaskToken token, Consumer<String> delta)
            throws Exception {
        settings.validateSummary();
        String endpoint = settings.chatEndpoint();
        JSONObject payload =
                new JSONObject()
                        .put("model", settings.model)
                        .put("stream", true)
                        .put("max_tokens", json ? 5000 : 2400)
                        .put("messages", messages);
        if (HttpUrl.get(endpoint).host().equals("api.deepseek.com")) {
            payload.put("thinking", new JSONObject().put("type", "disabled"));
            if (json) payload.put("response_format", new JSONObject().put("type", "json_object"));
        }
        Request.Builder req =
                Net.request(endpoint).post(RequestBody.create(payload.toString(), Net.JSON));
        if (!settings.apiKey.isEmpty()) req.header("Authorization", "Bearer " + settings.apiKey);
        return net.execute(
                req.build(),
                token,
                response -> {
                    if (response.body() == null) throw new IOException("模型没有返回内容。");
                    String type = response.header("Content-Type", "");
                    if (type.contains("application/json")) {
                        JSONObject result =
                                new JSONObject(Net.readBounded(response.body(), 4 * 1024 * 1024));
                        JSONObject choice = result.getJSONArray("choices").getJSONObject(0);
                        validateFinish(choice);
                        String value = choice.getJSONObject("message").optString("content");
                        if (value.trim().isEmpty()) throw new IOException("模型返回了空内容。");
                        delta.accept(value);
                        return value;
                    }
                    return readSse(
                            new BufferedReader(
                                    new InputStreamReader(
                                            response.body().byteStream(), StandardCharsets.UTF_8)),
                            token,
                            delta);
                });
    }

    static void validateFinish(JSONObject choice) throws IOException {
        if ("length".equals(choice.optString("finish_reason")))
            throw new IOException("模型输出达到长度上限，结果不完整，请改用适合长视频的模型。");
        if ("content_filter".equals(choice.optString("finish_reason")))
            throw new IOException("服务商没有提供完整结果。");
    }

    static String readSse(BufferedReader reader, TaskToken token, Consumer<String> delta)
            throws Exception {
        StringBuilder all = new StringBuilder(), event = new StringBuilder();
        String line;
        boolean done = false;
        while ((line = reader.readLine()) != null) {
            token.check();
            if (line.isEmpty()) {
                if (event.length() > 0) {
                    done = event(event.toString(), all, delta);
                    event.setLength(0);
                    if (done) break;
                }
            } else if (line.startsWith("data:")) {
                if (event.length() > 0) event.append('\n');
                event.append(line.substring(5).trim());
            }
            if (event.length() > 1024 * 1024 || all.length() > 4 * 1024 * 1024)
                throw new IOException("模型输出过长，已停止读取。");
        }
        if (!done && event.length() > 0) event(event.toString(), all, delta);
        token.check();
        if (all.toString().trim().isEmpty())
            throw new IOException("模型返回了空内容。请确认该模型支持 Chat Completions。");
        return all.toString();
    }

    private static boolean event(String payload, StringBuilder out, Consumer<String> delta)
            throws Exception {
        if (payload.equals("[DONE]")) return true;
        JSONObject e = new JSONObject(payload);
        if (e.has("error")) throw new IOException("模型服务返回错误，请检查模型、密钥、额度后重试。");
        JSONArray choices = e.optJSONArray("choices");
        if (choices == null || choices.length() == 0) return false;
        JSONObject choice = choices.getJSONObject(0);
        validateFinish(choice);
        JSONObject d = choice.optJSONObject("delta");
        String value = d == null ? "" : d.optString("content", "");
        if (!value.isEmpty()) {
            out.append(value);
            delta.accept(value);
        }
        return false;
    }
}
