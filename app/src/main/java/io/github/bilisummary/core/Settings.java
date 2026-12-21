package io.github.bilisummary.core;

import org.json.JSONObject;

import java.net.URI;

/** The single normalization boundary, ported from extension 0.24.8. */
public final class Settings {
    public String baseUrl = "https://api.deepseek.com", model = "deepseek-v4-flash", apiKey = "";
    public String transcriptionProvider = "dashscope_filetrans", transcriptionApiKey = "";
    public String transcriptionBaseUrl, transcriptionModel;

    public Settings() {
        dashscopePreset();
    }

    public boolean useTemporaryUpload() {
        if (!"dashscope_filetrans".equals(transcriptionProvider)) return false;
        URI endpoint = URI.create(transcriptionEndpoint());
        String host = endpoint.getHost().toLowerCase(java.util.Locale.ROOT);
        return (endpoint.getPort() == -1 || endpoint.getPort() == 443)
                && (host.equals("dashscope.aliyuncs.com")
                        || host.matches("[a-z0-9-]+[.]cn-beijing[.]maas[.]aliyuncs[.]com"));
    }

    public String appearance = "system";
    public int chunkSeconds = 300,
            requestTimeout = 180,
            pollInterval = 5,
            pollTimeout = 3600,
            maxTranscriptChars = 120000;
    public boolean consent = false, clipboard = true, startWithWatchLater = true;

    public static Settings from(JSONObject j) {
        Settings s = new Settings();
        s.baseUrl = trim(j.optString("baseUrl", s.baseUrl));
        s.model = j.optString("model", s.model).trim();
        s.apiKey = key(j.optString("apiKey"));
        boolean legacy =
                j.has("transcriptionBaseUrl")
                        || j.has("transcriptionModel")
                        || !j.optString("transcriptionApiKey").trim().isEmpty();
        if (!"dashscope_filetrans"
                .equals(
                        j.optString(
                                "transcriptionProvider",
                                legacy ? "openai_compatible" : "dashscope_filetrans")))
            s.openAiPreset();
        s.transcriptionBaseUrl = trim(j.optString("transcriptionBaseUrl", s.transcriptionBaseUrl));
        s.transcriptionModel = j.optString("transcriptionModel", s.transcriptionModel).trim();
        s.transcriptionApiKey = key(j.optString("transcriptionApiKey"));
        String appearance = j.optString("appearance", "system");
        s.appearance =
                appearance.equals("light") || appearance.equals("dark") ? appearance : "system";
        if (s.transcriptionProvider.equals("dashscope_filetrans")
                && s.transcriptionBaseUrl.equals(
                        "https://openrouter.ai/api/v1/audio/transcriptions")
                && s.transcriptionModel.equals("openai/whisper-large-v3-turbo"))
            s.dashscopePreset();
        if (s.transcriptionProvider.equals("openai_compatible")
                && s.transcriptionBaseUrl.equals(
                        "https://dashscope.aliyuncs.com/api/v1/services/audio/asr/transcription")
                && (s.transcriptionModel.equals("qwen-audio-3.0-asr-flash-filetrans")
                        || s.transcriptionModel.equals("qwen-audio-3.1-asr-flash-filetrans")))
            s.openAiPreset();
        s.chunkSeconds = clamp(j, "transcriptionChunkSeconds", 60, 3600, 300);
        s.requestTimeout = clamp(j, "transcriptionRequestTimeoutSeconds", 30, 3600, 180);
        s.pollInterval = clamp(j, "transcriptionPollIntervalSeconds", 1, 60, 5);
        s.pollTimeout = clamp(j, "transcriptionPollTimeoutSeconds", 30, 7200, 3600);
        s.maxTranscriptChars = clamp(j, "maxTranscriptChars", 120000, 2000000, 120000);
        s.consent = j.optBoolean("providerDataConsent", false);
        s.startWithWatchLater = j.optBoolean("startWithWatchLater", true);
        s.clipboard = j.optBoolean("clipboardDetection", true);
        return s;
    }

    public void dashscopePreset() {
        transcriptionProvider = "dashscope_filetrans";
        transcriptionBaseUrl =
                "https://dashscope.aliyuncs.com/api/v1/services/audio/asr/transcription";
        transcriptionModel = "qwen-audio-3.1-asr-flash-filetrans";
    }

    public void openAiPreset() {
        transcriptionProvider = "openai_compatible";
        transcriptionBaseUrl = "https://openrouter.ai/api/v1/audio/transcriptions";
        transcriptionModel = "openai/whisper-large-v3-turbo";
    }

    public JSONObject json(boolean secrets) throws Exception {
        JSONObject j =
                new JSONObject()
                        .put("baseUrl", baseUrl)
                        .put("model", model)
                        .put("transcriptionProvider", transcriptionProvider)
                        .put("transcriptionBaseUrl", transcriptionBaseUrl)
                        .put("transcriptionModel", transcriptionModel)
                        .put("transcriptionChunkSeconds", chunkSeconds)
                        .put("transcriptionRequestTimeoutSeconds", requestTimeout)
                        .put("transcriptionPollIntervalSeconds", pollInterval)
                        .put("transcriptionPollTimeoutSeconds", pollTimeout)
                        .put("maxTranscriptChars", maxTranscriptChars)
                        .put("appearance", appearance)
                        .put("providerDataConsent", consent)
                        .put("startWithWatchLater", startWithWatchLater)
                        .put("clipboardDetection", clipboard);
        if (secrets) j.put("apiKey", apiKey).put("transcriptionApiKey", transcriptionApiKey);
        return j;
    }

    public int effectiveChunkSeconds() {
        return Math.min(540, Math.max(60, chunkSeconds));
    }

    public void validateSummary() {
        if (!consent) throw new IllegalArgumentException("请先在设置中允许将视频内容发送给你配置的服务。");
        chatEndpoint();
        if (model.trim().isEmpty()) throw new IllegalArgumentException("请填写总结模型名称。");
        validateKey(apiKey);
    }

    public void validateTranscription() {
        validateTranscription("B 站未返回可读取的独立字幕（画面内嵌文字不属于独立字幕）。");
    }

    public void validateTranscription(String subtitleReason) {
        if (!consent) throw new IllegalArgumentException("请先在设置中允许发送视频内容。");
        transcriptionEndpoint();
        if (transcriptionApiKey.trim().isEmpty() || transcriptionModel.trim().isEmpty())
            throw new IllegalArgumentException(subtitleReason + "也可在设置中填写音频转写 API Key 和模型，使用音频总结。");
        validateKey(transcriptionApiKey);
    }

    public String chatEndpoint() {
        return complete(baseUrl, "chat/completions");
    }

    public String transcriptionEndpoint() {
        String url = https(transcriptionBaseUrl);
        if (!transcriptionProvider.equals("dashscope_filetrans"))
            return complete(url, "audio/transcriptions");
        URI u = URI.create(url);
        if (u.getPath().isEmpty()
                || u.getPath().equals("/api")
                || u.getPath().equals("/api/v1")
                || u.getPath().contains("/compatible-mode"))
            return u.getScheme()
                    + "://"
                    + u.getRawAuthority()
                    + "/api/v1/services/audio/asr/transcription";
        return url;
    }

    static String complete(String base, String suffix) {
        String url = https(base);
        if (url.endsWith("/" + suffix)) return url;
        if (url.endsWith("/v1")) return url + "/" + suffix;
        return url + "/v1/" + suffix;
    }

    public static String https(String value) {
        try {
            URI u = URI.create(trim(value));
            if (!"https".equalsIgnoreCase(u.getScheme())
                    || u.getHost() == null
                    || u.getRawUserInfo() != null
                    || u.getQuery() != null
                    || u.getFragment() != null) throw new Exception();
            return trim(value);
        } catch (Exception e) {
            throw new IllegalArgumentException("服务地址必须是有效的 HTTPS URL，且不含用户名、查询参数或片段。");
        }
    }

    public static String key(String v) {
        return v.trim().replaceFirst("(?i)^Bearer\\s+", "").trim();
    }

    private static String trim(String v) {
        return v.trim().replaceAll("/+$", "");
    }

    private static void validateKey(String key) {
        if (!key.chars().allMatch(c -> c >= 33 && c <= 126))
            throw new IllegalArgumentException("API Key 含有空格或非英文字符。");
    }

    private static int clamp(JSONObject j, String k, int min, int max, int def) {
        double n = j.optDouble(k, def);
        return Double.isFinite(n) ? (int) Math.min(max, Math.max(min, n)) : def;
    }
}
