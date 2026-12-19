package io.github.bilisummary.core;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class VideoInput {
    private static final Pattern BV =
            Pattern.compile("(?<![A-Za-z0-9])([bB][vV][A-Za-z0-9]{10})(?![A-Za-z0-9])");
    private static final Pattern SHORT =
            Pattern.compile("https://b23\\.tv/[A-Za-z0-9]+(?=[^A-Za-z0-9/]|$)");

    public static String bvid(String text) {
        Matcher m = BV.matcher(text == null ? "" : text);
        return m.find() ? "BV" + m.group(1).substring(2) : "";
    }

    public static String clipboardTarget(String text) {
        String id = bvid(text);
        int part = page(text);
        return !id.isEmpty() && part > 1 ? id + "?p=" + part : id;
    }

    public static String shortUrl(String text) {
        Matcher m = SHORT.matcher(text == null ? "" : text);
        return m.find() ? m.group() : "";
    }

    public static int page(String text) {
        Matcher m = Pattern.compile("[?&]p=(\\d+)").matcher(text == null ? "" : text);
        if (!m.find()) return 1;
        try {
            return Math.max(1, Integer.parseInt(m.group(1)));
        } catch (Exception e) {
            return 1;
        }
    }

    public static String time(double seconds) {
        int n = Math.max(0, (int) seconds);
        return n >= 3600
                ? String.format(
                        java.util.Locale.ROOT, "%d:%02d:%02d", n / 3600, n / 60 % 60, n % 60)
                : String.format(java.util.Locale.ROOT, "%02d:%02d", n / 60, n % 60);
    }
}
