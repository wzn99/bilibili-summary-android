package io.github.bilisummary.core;

import org.json.*;

import java.util.*;

public final class Transcript {
    public record Line(double start, double end, String text) {}

    public final List<Line> lines = new ArrayList<>();
    public final LinkedHashMap<String, Double> anchors = new LinkedHashMap<>();
    public String source = "字幕", text = "";
    public boolean clipped;

    public void add(double start, double end, String text) {
        if (text != null && !text.trim().isEmpty() && Double.isFinite(start))
            lines.add(new Line(Math.max(0, start), Math.max(start, end), text.trim()));
    }

    public Transcript build(int maxChars) {
        lines.sort(Comparator.comparingDouble(Line::start));
        anchors.clear();
        clipped = false;
        StringBuilder b = new StringBuilder();
        int index = 1;
        for (Line line : lines) {
            String id = String.format(Locale.ROOT, "T%03d", index);
            String row =
                    "["
                            + id
                            + " "
                            + VideoInput.time(line.start)
                            + "] "
                            + line.text.replaceAll("[\\r\\n]+", " ")
                            + "\n";
            if (b.length() + row.length() > maxChars) {
                clipped = true;
                break;
            }
            anchors.put(id, line.start);
            b.append(row);
            index++;
        }
        text = b.toString();
        if (text.trim().isEmpty()) throw new IllegalArgumentException("没有获得可用的字幕或转写文本。");
        return this;
    }

    public static Transcript subtitles(JSONObject json) {
        Transcript t = new Transcript();
        JSONArray a = json.optJSONArray("body");
        if (a != null)
            for (int i = 0; i < a.length(); i++) {
                JSONObject r = a.optJSONObject(i);
                if (r != null)
                    t.add(r.optDouble("from", 0), r.optDouble("to", 0), r.optString("content"));
            }
        return t;
    }

    public void appendTranscription(JSONObject json, double offset) {
        JSONArray segments = json.optJSONArray("segments");
        int before = lines.size();
        if (segments != null)
            for (int i = 0; i < segments.length(); i++) {
                JSONObject r = segments.optJSONObject(i);
                if (r != null)
                    add(
                            offset + r.optDouble("start", 0),
                            offset + r.optDouble("end", 0),
                            r.optString("text"));
            }
        if (lines.size() == before)
            add(offset, offset, json.optString("text", json.optString("transcript")));
    }
}
