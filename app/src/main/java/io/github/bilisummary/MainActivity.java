package io.github.bilisummary;

import static io.github.bilisummary.Ui.*;

import android.app.*;
import android.content.*;
import android.content.ClipboardManager;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.WebStorage;
import android.widget.*;

import io.github.bilisummary.core.*;

import org.json.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;

public final class MainActivity extends Activity implements BiliApp.Listener {
    private BiliApp app;
    private LinearLayout root, body, nav, resultArea, progressArea;
    private TextView status, preview, startButton, errorView;
    private EditText input;
    private JSONObject shownRecord;
    private boolean clipboardChecked, clipboardDialog, started;
    private TaskToken pageToken, membershipToken;
    private LinearLayout membershipArea;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Set<String> selected = new LinkedHashSet<>();
    private final Map<String, EditText> settingFields = new LinkedHashMap<>();
    private CheckBox consent, clipboardSetting, startWithWatchLater;
    private Spinner provider, appearance;
    private int resultTab;
    private String resultKey = "";
    private String exportText = "";

    @Override
    public void onCreate(Bundle state) {
        app = (BiliApp) getApplication();
        Settings launch = new Settings();
        try {
            launch = app.store.settings();
            applyTheme(this, launch.appearance);
        } catch (Exception e) {
            applyTheme(this, "system");
        }
        super.onCreate(state);
        if (state != null) {
            app.tab = state.getInt("tab", 0);
            app.input = state.getString("input", app.input);
            resultTab = state.getInt("resultTab", 0);
            resultKey = state.getString("resultKey", "");
        } else {
            app.tab = launch.startWithWatchLater ? 1 : 0;
            handleIntent(getIntent());
        }
        // onStart renders the other tabs, including the watch-later network request.
        if (app.tab == 0) render();
    }

    @Override
    protected void onStart() {
        super.onStart();
        started = true;
        app.listen(this);
        if (app.tab != 0) render();
        else {
            changed();
            if (membershipArea != null && membershipToken == null)
                checkMembership(shownRecord, membershipArea);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        clipboardChecked = false;
        if (hasWindowFocus()) getWindow().getDecorView().post(this::checkClipboard);
    }

    @Override
    protected void onStop() {
        started = false;
        app.listen(null);
        if (!isChangingConfigurations()) app.cancel();
        cancelMembership();
        cancelPage();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        cancelPage();
        io.shutdownNow();
        super.onDestroy();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        out.putInt("tab", app.tab);
        out.putString("input", app.input);
        out.putInt("resultTab", resultTab);
        out.putString("resultKey", resultKey);
        super.onSaveInstanceState(out);
    }

    @Override
    public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus && started) getWindow().getDecorView().post(this::checkClipboard);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
        render();
    }

    private void handleIntent(Intent intent) {
        String value =
                Intent.ACTION_SEND.equals(intent.getAction())
                        ? intent.getStringExtra(Intent.EXTRA_TEXT)
                        : intent.getDataString();
        if (value != null
                && (!VideoInput.bvid(value).isEmpty() || !VideoInput.shortUrl(value).isEmpty())) {
            app.input = value;
            app.tab = 0;
            app.lastClipboard = VideoInput.clipboardTarget(value);
        }
    }

    private void checkClipboard() {
        if (clipboardChecked
                || clipboardDialog
                || isFinishing()
                || !hasWindowFocus()
                || app.running) return;
        clipboardChecked = true;
        try {
            if (!app.store.settings().clipboard) return;
            ClipboardManager manager = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            ClipData clip = manager.getPrimaryClip();
            if (clip == null || clip.getItemCount() == 0) return;
            CharSequence text = clip.getItemAt(0).getText();
            if (text == null) return;
            String id = VideoInput.clipboardTarget(text.toString());
            if (id.isEmpty() || id.equals(app.lastClipboard)) return;
            app.lastClipboard = id;
            clipboardDialog = true;
            new AlertDialog.Builder(this)
                    .setTitle("总结剪贴板中的视频？")
                    .setMessage("检测到 " + id + "，是否读取视频并生成总结？")
                    .setNegativeButton("暂不总结", (d, w) -> {})
                    .setPositiveButton(
                            "开始总结",
                            (d, w) -> {
                                app.input = id;
                                app.tab = 0;
                                render();
                                start(id, false);
                            })
                    .setOnDismissListener(d -> clipboardDialog = false)
                    .show();
        } catch (Exception ignored) {
        }
    }

    private void cancelPage() {
        if (pageToken != null) pageToken.cancel();
        pageToken = null;
    }

    private void navigate(int tab) {
        hideKeyboard();
        cancelPage();
        app.tab = tab;
        render();
    }

    private void render() {
        if (isFinishing()) return;
        cancelPage();
        cancelMembership();
        membershipArea = null;
        shownRecord = null;
        input = null;
        root = column(this);
        root.setBackgroundColor(BG);
        root.setFitsSystemWindows(true);
        root.setOnApplyWindowInsetsListener(
                (v, insets) -> {
                    v.setPadding(
                            insets.getSystemWindowInsetLeft(),
                            insets.getSystemWindowInsetTop(),
                            insets.getSystemWindowInsetRight(),
                            insets.getSystemWindowInsetBottom());
                    return insets.consumeSystemWindowInsets();
                });
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        body = column(this);
        body.setPadding(dp(this, 16), dp(this, 20), dp(this, 16), dp(this, 24));
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        nav = row(this);
        nav.setPadding(dp(this, 12), dp(this, 10), dp(this, 12), dp(this, 10));
        nav.setBackgroundColor(SURFACE);
        String[] labels = {"总结", "稍后再看", "历史", "设置"};
        for (int i = 0; i < 4; i++) {
            final int n = i;
            LinearLayout item = column(this);
            item.setGravity(Gravity.CENTER);
            item.setPadding(0, dp(this, 8), 0, dp(this, 8));
            if (app.tab == i) item.setBackground(shape(TINT, 14, this));
            item.addView(
                    new Icon(this, i, app.tab == i ? ACCENT : MUTED),
                    new LinearLayout.LayoutParams(dp(this, 23), dp(this, 23)));
            gap(item, 5);
            TextView navLabel =
                    text(this, labels[i], 11, app.tab == i ? ACCENT : MUTED, app.tab == i);
            navLabel.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(-2, -2);
            labelParams.gravity = Gravity.CENTER_HORIZONTAL;
            item.addView(navLabel, labelParams);
            item.setContentDescription(labels[i]);
            item.setFocusable(true);
            item.setOnClickListener(v -> navigate(n));
            nav.addView(item, new LinearLayout.LayoutParams(0, -2, 1));
        }
        root.addView(nav);
        setContentView(root);
        if (app.tab == 0) home();
        else if (app.tab == 1) watchLater();
        else if (app.tab == 2) history();
        else settings();
    }

    private void heading(String kicker, String title, String subtitle) {
        body.addView(text(this, kicker, 12, ACCENT, true));
        gap(body, 9);
        body.addView(text(this, title, 28, INK, true));
        gap(body, 9);
        body.addView(text(this, subtitle, 14, MUTED, false));
        gap(body, 25);
    }

    private void home() {
        LinearLayout brand = row(this);
        brand.addView(new Icon(this, 0, ACCENT), dp(this, 28), dp(this, 28));
        TextView heading = text(this, "视频总结", 23, INK, true);
        heading.setPadding(dp(this, 9), 0, 0, 0);
        brand.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        TextView mode = tag(this, app.store.username().isEmpty() ? "免登录使用" : "已登录");
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(-2, -2);
        mp.leftMargin = dp(this, 12);
        brand.addView(mode, mp);
        body.addView(brand);
        gap(body, 18);
        LinearLayout entry = card(this, body);
        input = field(this, entry, "", app.input, false);
        input.setHint("BV 号 / B站视频分享链接");
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_GO);
        input.setContentDescription("BV 号或 B 站链接");
        input.addTextChangedListener(watcher(value -> app.input = value));
        input.setOnEditorActionListener(
                (v, action, event) -> {
                    if (action == android.view.inputmethod.EditorInfo.IME_ACTION_GO
                            && !app.running) {
                        start(app.input, false);
                        return true;
                    }
                    return false;
                });
        startButton = button(this, "开始总结  →", true, () -> start(app.input, false));
        entry.addView(startButton, new LinearLayout.LayoutParams(-1, -2));
        gap(entry, 12);
        entry.addView(text(this, "优先使用字幕，无字幕时按设置转写音频", 11, MUTED, false));
        progressArea = card(this, body);
        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setIndeterminate(true);
        progressArea.addView(bar, new LinearLayout.LayoutParams(-1, dp(this, 4)));
        gap(progressArea, 14);
        status = text(this, "", 14, INK, true);
        progressArea.addView(status);
        gap(progressArea, 12);
        preview = text(this, "", 15, INK, false);
        progressArea.addView(preview);
        gap(progressArea, 12);
        progressArea.addView(button(this, "取消任务", false, app::cancel));
        errorView = text(this, "", 14, INK, false);
        errorView.setBackground(shape(TINT, 12, this));
        errorView.setPadding(dp(this, 14), dp(this, 12), dp(this, 14), dp(this, 12));
        body.addView(errorView);
        errorView.setOnClickListener(
                v -> {
                    if (!app.error.isEmpty() && !app.failedUrl.isEmpty())
                        confirmAudio(app.failedUrl);
                });
        resultArea = column(this);
        body.addView(resultArea);
        changed();
        if (app.record == null && !app.running) {
            LinearLayout hint = card(this, resultArea);
            hint.addView(text(this, "稍后再看", 17, INK, true));
            gap(hint, 9);
            hint.addView(text(this, "从列表中选择一个或多个视频，按顺序生成总结。", 14, MUTED, false));
            gap(hint, 16);
            hint.addView(button(this, "打开稍后再看", false, () -> navigate(1)));
            gap(hint, 14);
            hint.addView(text(this, "首次使用请在设置中配置总结服务。无需登录即可总结公开视频。", 12, MUTED, false));
        }
    }

    private void start(String value, boolean refresh) {
        if (VideoInput.bvid(value).isEmpty() && VideoInput.shortUrl(value).isEmpty()) {
            toast("请输入有效的 BV 号或 B 站分享链接");
            return;
        }
        hideKeyboard();
        if (resultArea != null) resultArea.removeAllViews();
        app.start(value, refresh);
    }

    @Override
    public void changed() {
        if (app.tab != 0 || progressArea == null) return;
        progressArea.setVisibility(app.running ? View.VISIBLE : View.GONE);
        status.setText(app.status);
        preview.setText(app.preview);
        preview.setVisibility(app.preview.isEmpty() ? View.GONE : View.VISIBLE);
        startButton.setEnabled(!app.running);
        startButton.setText(app.running ? "正在处理…" : app.error.isEmpty() ? "开始总结  →" : "重试总结  →");
        startButton.setAlpha(app.running ? 0.5f : 1);
        String error =
                app.error
                        + (app.batchReport.isEmpty()
                                ? ""
                                : (app.error.isEmpty() ? "" : "\n") + app.batchReport);
        errorView.setText(app.error.isEmpty() ? error : error + "\n点击此处用音频重新总结");
        errorView.setVisibility(error.isEmpty() ? View.GONE : View.VISIBLE);
        if (app.record != shownRecord) {
            cancelMembership();
            membershipArea = null;
            shownRecord = app.record;
            resultArea.removeAllViews();
            if (app.record != null) showRecord(app.record, resultArea);
        }
    }

    private void showRecord(JSONObject record, LinearLayout parent) {
        try {
            Video video = Video.from(record.getJSONObject("video"));
            JSONObject summary = record.getJSONObject("summary");
            if (!resultKey.equals(video.key())) {
                resultKey = video.key();
                resultTab = 0;
            }
            LinearLayout meta = card(this, parent);
            meta.addView(
                    tag(
                            this,
                            record.optString("source", "未知来源")
                                    + " · "
                                    + VideoInput.time(video.duration)));
            gap(meta, 12);
            meta.addView(text(this, video.title, 20, INK, true));
            gap(meta, 8);
            meta.addView(text(this, video.owner + "  /  " + video.bvid, 12, MUTED, false));
            gap(meta, 15);
            LinearLayout tools = row(this);
            meta.addView(tools);
            tools.addView(
                    button(this, "原视频 ↗", false, () -> openVideo(video, 0)),
                    new LinearLayout.LayoutParams(0, -2, 1));
            tools.addView(new View(this), dp(this, 8), 1);
            tools.addView(
                    button(this, "查看原文", false, () -> showSource(record)),
                    new LinearLayout.LayoutParams(0, -2, 1));
            gap(meta, 8);
            LinearLayout retry = row(this);
            meta.addView(retry);
            retry.addView(
                    button(
                            this,
                            "重新生成总结",
                            true,
                            () -> {
                                if (app.running) return;
                                app.input = video.url(0);
                                input.setText(app.input);
                                start(app.input, true);
                            }),
                    new LinearLayout.LayoutParams(0, -2, 1));
            retry.addView(new View(this), dp(this, 8), 1);
            retry.addView(
                    button(this, "用音频重新总结", false, () -> confirmAudio(video.url(0))),
                    new LinearLayout.LayoutParams(0, -2, 1));
            membershipArea = column(this);
            meta.addView(membershipArea);
            checkMembership(record, membershipArea);
            LinearLayout overview = card(this, parent);
            overview.addView(text(this, "内容概览", 16, INK, true));
            gap(overview, 10);
            TextView desc = text(this, summary.optString("overview"), 17, INK, false);
            enableQuote(desc, record);
            overview.addView(desc);
            if (record.optBoolean("clipped")) {
                gap(overview, 12);
                overview.addView(text(this, "文本超出配置上限，本次仅总结已读取的部分。", 12, ACCENT, false));
            }
            LinearLayout tabs = row(this);
            tabs.setBackground(shape(BG, 12, this));
            tabs.setPadding(dp(this, 4), dp(this, 4), dp(this, 4), dp(this, 4));
            gap(overview, 16);
            overview.addView(tabs);
            LinearLayout chapters = column(this), h = column(this), qaCard = column(this);
            LinearLayout[] sections = {chapters, h, qaCard};
            String[] labels = {"章节", "亮点", "问答"};
            for (int i = 0; i < sections.length; i++) {
                final int index = i;
                TextView tab =
                        button(this, labels[i], false, () -> selectSection(tabs, sections, index));
                tab.setPadding(0, 0, 0, 0);
                tabs.addView(tab, new LinearLayout.LayoutParams(0, -2, 1));
                overview.addView(sections[i]);
            }
            selectSection(tabs, sections, resultTab);
            JSONArray list = summary.getJSONArray("chapters");
            if (list.length() == 0) chapters.addView(text(this, "暂无章节", 14, MUTED, false));
            for (int i = 0; i < list.length(); i++) {
                JSONObject chapter = list.getJSONObject(i);
                gap(chapters, 18);
                int seconds = (int) chapter.optDouble("seconds");
                LinearLayout heading = row(this);
                heading.setMinimumHeight(dp(this, 48));
                heading.setOnClickListener(v -> openVideo(video, seconds));
                heading.setFocusable(true);
                TextView stamp = tag(this, VideoInput.time(seconds));
                stamp.setTypeface(android.graphics.Typeface.MONOSPACE);
                heading.addView(stamp);
                TextView title = text(this, chapter.optString("title"), 16, INK, true);
                title.setPadding(dp(this, 10), 0, 0, 0);
                heading.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
                chapters.addView(heading);
                TextView detail = text(this, chapter.optString("summary"), 15, MUTED, false);
                enableQuote(detail, record);
                chapters.addView(detail);
            }
            JSONArray highlights = summary.optJSONArray("highlights");
            if (highlights != null && highlights.length() > 0) {
                h.setPadding(0, dp(this, 2), 0, 0);
                for (int i = 0; i < highlights.length(); i++) {
                    JSONObject q = highlights.getJSONObject(i);
                    gap(h, 18);
                    TextView quote = text(this, "“" + q.optString("quote") + "”", 17, INK, false);
                    enableQuote(quote, record);
                    h.addView(quote);
                    int seconds = (int) q.optDouble("seconds");
                    TextView at =
                            button(
                                    this,
                                    VideoInput.time(seconds) + "  回到这一刻 ↗",
                                    false,
                                    () -> openVideo(video, seconds));
                    gap(h, 8);
                    h.addView(at);
                }
            } else {
                gap(h, 18);
                h.addView(text(this, "这段视频没有可定位的亮点原话。", 14, MUTED, false));
            }
            gap(qaCard, 16);
            qaCard.addView(button(this, "向视频提问", true, () -> ask(record, "")));
            qaCard.addView(text(this, "也可以长按总结正文，选中文字后点「提问」。", 12, MUTED, false));
            JSONArray questions = record.optJSONArray("qa");
            if (questions != null && questions.length() > 0) {
                // Keep the newest answer next to the question action.
                for (int i = questions.length() - 1; i >= 0; i--) {
                    JSONObject item = questions.getJSONObject(i);
                    gap(qaCard, 16);
                    qaCard.addView(text(this, item.optString("question"), 16, INK, true));
                    gap(qaCard, 8);
                    TextView answer = text(this, item.optString("answer"), 15, MUTED, false);
                    enableQuote(answer, record);
                    qaCard.addView(answer);
                }
            }
            LinearLayout actions = card(this, parent);
            actions.addView(button(this, "分享总结", true, () -> share(record)));
        } catch (Exception e) {
            parent.addView(text(this, "这条历史记录格式不完整。", 14, MUTED, false));
        }
    }

    private void selectSection(LinearLayout tabs, LinearLayout[] sections, int index) {
        resultTab = index;
        for (int i = 0; i < sections.length; i++) {
            boolean active = i == index;
            TextView tab = (TextView) tabs.getChildAt(i);
            tab.setSelected(active);
            tab.setTextColor(active ? INK : MUTED);
            tab.setBackground(active ? shape(SURFACE, 10, this) : null);
            sections[i].setVisibility(active ? View.VISIBLE : View.GONE);
        }
    }

    private void enableQuote(TextView view, JSONObject record) {
        view.setTextIsSelectable(true);
        view.setCustomSelectionActionModeCallback(
                new ActionMode.Callback() {
                    public boolean onCreateActionMode(ActionMode mode, Menu menu) {
                        menu.add(Menu.NONE, R.id.ask_selection, 0, "提问")
                                .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
                        return true;
                    }

                    public boolean onPrepareActionMode(ActionMode mode, Menu menu) {
                        return false;
                    }

                    public boolean onActionItemClicked(ActionMode mode, MenuItem item) {
                        if (item.getItemId() != R.id.ask_selection) return false;
                        int a = view.getSelectionStart(), b = view.getSelectionEnd();
                        if (a < 0 || b < 0 || a == b) return true;
                        String quote =
                                view.getText()
                                        .subSequence(Math.min(a, b), Math.max(a, b))
                                        .toString()
                                        .trim();
                        mode.finish();
                        if (!quote.isEmpty())
                            ask(record, quote.substring(0, Math.min(2000, quote.length())));
                        return true;
                    }

                    public void onDestroyActionMode(ActionMode mode) {}
                });
    }

    private void confirmAudio(String url) {
        if (app.running) return;
        new AlertDialog.Builder(this)
                .setTitle("用音频重新总结？")
                .setMessage("跳过字幕和缓存，重新获取音轨并发送给配置的转写服务，可能产生费用。成功后将替换该视频的总结和问答。")
                .setNegativeButton("取消", null)
                .setPositiveButton(
                        "继续",
                        (d, w) -> {
                            app.input = url;
                            app.tab = 0;
                            render();
                            app.fromAudio(url);
                        })
                .show();
    }

    private void showSource(JSONObject record) {
        String source = Summary.sourceText(record);
        TextView content = text(this, source, 15, INK, false);
        content.setTextIsSelectable(true);
        content.setPadding(dp(this, 20), dp(this, 12), dp(this, 20), dp(this, 12));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        new AlertDialog.Builder(this)
                .setTitle("总结所用原文")
                .setView(scroll)
                .setPositiveButton("关闭", null)
                .setNeutralButton(
                        "复制",
                        (dialog, which) -> {
                            ClipboardManager manager =
                                    (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                            manager.setPrimaryClip(ClipData.newPlainText("视频原文", source));
                            toast("已复制原文");
                        })
                .show();
    }

    private void watchLater() {
        heading("WATCH LATER", "稍后再看", "选择视频批量总结，或直接打开已有总结。");
        if (app.store.username().isEmpty()) {
            LinearLayout c = card(this, body);
            c.addView(text(this, "连接你的 B 站账号", 21, INK, true));
            gap(c, 12);
            c.addView(text(this, "登录后，这里会显示你的稍后再看列表。你可以选择一个或多个视频进行总结。", 15, MUTED, false));
            gap(c, 20);
            c.addView(
                    button(
                            this,
                            "前往 B 站登录",
                            true,
                            () -> startActivity(new Intent(this, LoginActivity.class))));
            gap(c, 12);
            c.addView(text(this, "使用 B 站官方登录页；会话仅保存在本机。", 12, MUTED, false));
            return;
        }
        LinearLayout account = card(this, body);
        account.addView(text(this, "你好，" + app.store.username(), 17, INK, true));
        gap(account, 12);
        account.addView(button(this, "刷新稍后再看", false, this::render));
        TextView loading = text(this, "正在读取列表…", 14, MUTED, false);
        body.addView(loading);
        LinearLayout listArea = column(this);
        body.addView(listArea);
        TaskToken token = new TaskToken();
        pageToken = token;
        io.execute(
                () -> {
                    try {
                        List<Video> items =
                                new BiliApi(new Net(45), app.store.cookie()).watchLater(token);
                        runOnUiThread(
                                () -> {
                                    if (!pageActive(token)) return;
                                    selected.retainAll(
                                            items.stream()
                                                    .map(v -> v.bvid)
                                                    .collect(java.util.stream.Collectors.toSet()));
                                    loading.setVisibility(View.GONE);
                                    renderWatchList(listArea, items);
                                });
                    } catch (Exception e) {
                        runOnUiThread(
                                () -> {
                                    if (pageActive(token)) {
                                        loading.setText(BiliApp.safeError(e));
                                        listArea.addView(
                                                button(
                                                        this,
                                                        "重新登录",
                                                        false,
                                                        () ->
                                                                startActivity(
                                                                        new Intent(
                                                                                this,
                                                                                LoginActivity
                                                                                        .class))));
                                    }
                                });
                    }
                });
    }

    private void renderWatchList(LinearLayout area, List<Video> videos) {
        if (videos.isEmpty()) {
            area.addView(text(this, "稍后再看还是空的。去 B 站添加视频，再回来刷新。", 16, MUTED, false));
            return;
        }
        LinearLayout tools = card(this, area);
        tools.addView(text(this, "共 " + videos.size() + " 个视频", 14, MUTED, false));
        gap(tools, 10);
        TextView run =
                button(
                        this,
                        "总结已选（" + selected.size() + "）",
                        true,
                        () -> {
                            if (selected.isEmpty()) {
                                toast("请先选择视频");
                                return;
                            }
                            List<String> inputs = new ArrayList<>(selected);
                            app.tab = 0;
                            render();
                            app.startInputs(inputs, false);
                        });
        tools.addView(run);
        CheckBox all = new CheckBox(this);
        all.setText("全选");
        all.setTextColor(INK);
        tools.addView(all);
        List<CheckBox> boxes = new ArrayList<>();
        for (Video video : videos) {
            LinearLayout c = card(this, area);
            CheckBox box = new CheckBox(this);
            box.setText(video.title);
            box.setTextColor(INK);
            box.setTextSize(16);
            box.setChecked(selected.contains(video.bvid));
            c.addView(box);
            boxes.add(box);
            gap(c, 6);
            c.addView(
                    text(
                            this,
                            video.owner
                                    + "  ·  "
                                    + VideoInput.time(video.duration)
                                    + "  ·  "
                                    + video.bvid,
                            12,
                            MUTED,
                            false));
            box.setOnCheckedChangeListener(
                    (b, checked) -> {
                        if (checked) selected.add(video.bvid);
                        else selected.remove(video.bvid);
                        run.setText(getString(R.string.summarize_selected, selected.size()));
                    });
            gap(c, 10);
            JSONObject saved = savedSummary(video);
            c.addView(
                    button(
                            this,
                            saved == null ? "总结" : "查看总结",
                            false,
                            () -> {
                                if (saved != null) {
                                    app.record = saved;
                                    navigate(0);
                                    return;
                                }
                                app.input = video.bvid;
                                navigate(0);
                                start(video.bvid, false);
                            }));
            gap(c, 8);
            TextView remove =
                    button(
                            this,
                            "从稍后再看移除",
                            false,
                            () ->
                                    confirmRemoveWatchLater(
                                            pageToken,
                                            video,
                                            () -> {
                                                videos.remove(video);
                                                area.removeAllViews();
                                                renderWatchList(area, videos);
                                            }));
            c.addView(remove);
        }
        all.setOnCheckedChangeListener(
                (b, checked) -> {
                    for (CheckBox box : boxes) box.setChecked(checked);
                });
    }

    private JSONObject savedSummary(Video video) {
        try {
            JSONObject record = app.store.get(video.key());
            return Summary.canReuse(record, video) ? record : null;
        } catch (Exception ignored) {
            return null;
        }
    }

    private void cancelMembership() {
        if (membershipToken != null) membershipToken.cancel();
        membershipToken = null;
        if (membershipArea != null) membershipArea.removeAllViews();
    }

    private void checkMembership(JSONObject record, LinearLayout area) {
        if (record == null || app.store.username().isEmpty()) return;
        JSONObject data = record.optJSONObject("video");
        if (data == null) return;
        Video current = Video.from(data);
        TaskToken token = new TaskToken();
        membershipToken = token;
        io.execute(
                () -> {
                    try {
                        List<Video> items =
                                new BiliApi(new Net(30), app.store.cookie()).watchLater(token);
                        Video match = BiliApi.watchLaterMatch(current, items);
                        if (match == null) return;
                        runOnUiThread(
                                () -> {
                                    if (!removalActive(token) || shownRecord != record) return;
                                    gap(area, 8);
                                    area.addView(
                                            button(
                                                    this,
                                                    "从稍后再看移除",
                                                    false,
                                                    () ->
                                                            confirmRemoveWatchLater(
                                                                    token,
                                                                    match,
                                                                    area::removeAllViews)));
                                });
                    } catch (Exception ignored) {
                        // Membership is optional. Never offer deletion without a confirmed match.
                    }
                });
    }

    private boolean removalActive(TaskToken token) {
        return token != null
                && !token.isCanceled()
                && !isFinishing()
                && (token == pageToken || token == membershipToken);
    }

    private void confirmRemoveWatchLater(TaskToken token, Video video, Runnable onRemoved) {
        new AlertDialog.Builder(this)
                .setTitle("从稍后再看移除？")
                .setMessage(video.title)
                .setNegativeButton("取消", null)
                .setPositiveButton(
                        "移除", (dialog, which) -> removeWatchLater(token, video, onRemoved))
                .show();
    }

    private void removeWatchLater(TaskToken token, Video video, Runnable onRemoved) {
        if (!removalActive(token)) return;
        io.execute(
                () -> {
                    try {
                        new BiliApi(new Net(45), app.store.cookie()).removeWatchLater(video, token);
                        runOnUiThread(
                                () -> {
                                    if (!removalActive(token)) return;
                                    selected.remove(video.bvid);
                                    onRemoved.run();
                                    toast("已从稍后再看移除");
                                });
                    } catch (Exception e) {
                        runOnUiThread(
                                () -> {
                                    if (removalActive(token)) toast(BiliApp.safeError(e));
                                });
                    }
                });
    }

    private void history() {
        heading("YOUR LIBRARY", "总结历史", "最近 100 条总结保存在本机，随时回看和搜索。");
        EditText query = field(this, body, "", "", false);
        query.setHint("搜索标题、UP 主、BV 号或问答");
        LinearLayout list = column(this);
        body.addView(list);
        TaskToken token = new TaskToken();
        pageToken = token;
        io.execute(
                () -> {
                    List<JSONObject> records = app.store.records();
                    runOnUiThread(
                            () -> {
                                if (!pageActive(token)) return;
                                showHistory(list, records, "");
                                query.addTextChangedListener(
                                        watcher(q -> showHistory(list, records, q)));
                            });
                });
    }

    private void showHistory(LinearLayout parent, List<JSONObject> records, String query) {
        parent.removeAllViews();
        int count = 0;
        String[] words = query.toLowerCase(Locale.ROOT).trim().split("\\s+");
        for (JSONObject record : records)
            try {
                Video video = Video.from(record.getJSONObject("video"));
                JSONObject summary = record.getJSONObject("summary");
                String hay =
                        (video.title
                                        + " "
                                        + video.owner
                                        + " "
                                        + video.bvid
                                        + " "
                                        + summary.toString()
                                        + " "
                                        + record.optString("qa"))
                                .toLowerCase(Locale.ROOT);
                boolean match = true;
                for (String word : words) {
                    if (!hay.contains(word)) match = false;
                }
                if (!match) continue;
                count++;
                LinearLayout c = card(this, parent);
                c.addView(text(this, video.title, 17, INK, true));
                gap(c, 10);
                TextView excerpt = text(this, summary.optString("overview"), 14, MUTED, false);
                excerpt.setMaxLines(3);
                excerpt.setEllipsize(TextUtils.TruncateAt.END);
                c.addView(excerpt);
                gap(c, 12);
                c.addView(
                        text(
                                this,
                                new SimpleDateFormat("MM月dd日 HH:mm", Locale.CHINA)
                                                .format(new Date(record.optLong("createdAt")))
                                        + "  ·  "
                                        + record.optString("source"),
                                11,
                                MUTED,
                                false));
                gap(c, 12);
                c.addView(
                        button(
                                this,
                                "查看总结",
                                false,
                                () -> {
                                    app.cancel();
                                    app.record = record;
                                    app.error = "";
                                    app.batchReport = "";
                                    navigate(0);
                                }));
                gap(c, 8);
                TextView delete = text(this, "删除记录", 12, MUTED, false);
                delete.setMinHeight(dp(this, 48));
                delete.setGravity(Gravity.CENTER_VERTICAL);
                delete.setOnClickListener(
                        v ->
                                new AlertDialog.Builder(this)
                                        .setTitle("删除这条本地总结？")
                                        .setNegativeButton("取消", null)
                                        .setPositiveButton(
                                                "删除",
                                                (d, w) -> {
                                                    app.clearTranscript();
                                                    app.store.delete(video.key());
                                                    if (app.record != null
                                                            && app.record.optJSONObject("video")
                                                                    != null
                                                            && video.key()
                                                                    .equals(
                                                                            Video.from(
                                                                                            app
                                                                                                    .record
                                                                                                    .optJSONObject(
                                                                                                            "video"))
                                                                                    .key()))
                                                        app.record = null;
                                                    render();
                                                })
                                        .show());
                c.addView(delete);
            } catch (Exception ignored) {
            }
        if (count == 0)
            parent.addView(
                    text(
                            this,
                            query.isEmpty() ? "还没有总结记录，粘贴一个 BV 号开始吧。" : "没有找到匹配的总结。",
                            15,
                            MUTED,
                            false));
    }

    private void settings() {
        heading("PREFERENCES", "设置", "选择外观，配置总结和音频转写服务。");
        settingFields.clear();
        Settings s;
        try {
            s = app.store.settings();
        } catch (Exception e) {
            s = new Settings();
            body.addView(text(this, BiliApp.safeError(e), 14, ACCENT, false));
        }
        LinearLayout appearanceCard = card(this, body);
        appearanceCard.addView(text(this, "外观与启动", 19, INK, true));
        gap(appearanceCard, 8);
        appearanceCard.addView(text(this, "选择应用使用的颜色模式。", 12, MUTED, false));
        gap(appearanceCard, 10);
        appearance = new Spinner(this);
        appearance.setContentDescription("颜色模式");
        appearance.setAdapter(
                new ArrayAdapter<>(
                        this,
                        android.R.layout.simple_spinner_dropdown_item,
                        new String[] {"跟随系统", "浅色", "深色"}));
        appearance.setSelection(
                s.appearance.equals("light") ? 1 : s.appearance.equals("dark") ? 2 : 0);
        appearanceCard.addView(appearance, new LinearLayout.LayoutParams(-1, dp(this, 52)));
        startWithWatchLater = new CheckBox(this);
        startWithWatchLater.setText("启动时默认打开「稍后再看」");
        startWithWatchLater.setTextColor(INK);
        startWithWatchLater.setChecked(s.startWithWatchLater);
        appearanceCard.addView(startWithWatchLater);
        LinearLayout summary = card(this, body);
        summary.addView(text(this, "总结服务", 19, INK, true));
        gap(summary, 18);
        setting(summary, "baseUrl", "Base URL", s.baseUrl, false);
        setting(summary, "model", "模型名称", s.model, false);
        setting(summary, "apiKey", "API Key（无需密钥的服务可留空）", s.apiKey, true);
        LinearLayout asr = card(this, body);
        asr.addView(text(this, "音频转写", 19, INK, true));
        gap(asr, 8);
        asr.addView(
                text(
                        this,
                        "仅在没有可用字幕时启用。百炼北京区会将独立音轨上传至私有临时存储，其他 Filetrans 服务会收到音频地址。",
                        12,
                        MUTED,
                        false));
        gap(asr, 14);
        provider = new Spinner(this);
        provider.setContentDescription("转写服务");
        provider.setAdapter(
                new ArrayAdapter<>(
                        this,
                        android.R.layout.simple_spinner_dropdown_item,
                        new String[] {"OpenAI 兼容上传（含 OpenRouter）", "阿里云百炼 · 推荐"}));
        provider.setSelection(s.transcriptionProvider.equals("dashscope_filetrans") ? 1 : 0);
        asr.addView(provider, new LinearLayout.LayoutParams(-1, dp(this, 52)));
        gap(asr, 10);
        setting(asr, "transcriptionBaseUrl", "转写 Base URL", s.transcriptionBaseUrl, false);
        setting(asr, "transcriptionModel", "转写模型", s.transcriptionModel, false);
        setting(asr, "transcriptionApiKey", "转写 API Key", s.transcriptionApiKey, true);
        settingFields.get("transcriptionApiKey").setContentDescription("转写 API Key");
        asr.addView(
                button(
                        this,
                        "填入所选服务的默认地址与模型",
                        false,
                        () -> {
                            Settings defaults = new Settings();
                            if (provider.getSelectedItemPosition() == 0) defaults.openAiPreset();
                            if (!defaults.transcriptionBaseUrl.equals(
                                    settingFields.get("transcriptionBaseUrl").getText().toString()))
                                settingFields.get("transcriptionApiKey").setText("");
                            settingFields
                                    .get("transcriptionBaseUrl")
                                    .setText(defaults.transcriptionBaseUrl);
                            settingFields
                                    .get("transcriptionModel")
                                    .setText(defaults.transcriptionModel);
                        }));
        gap(asr, 16);
        LinearLayout chunks = column(this), poll = column(this);
        asr.addView(chunks);
        number(chunks, "transcriptionChunkSeconds", "音频分片秒数（60–3600，实际最多 540）", s.chunkSeconds);
        number(asr, "transcriptionRequestTimeoutSeconds", "单次请求超时 / 秒（30–3600）", s.requestTimeout);
        asr.addView(poll);
        number(poll, "transcriptionPollIntervalSeconds", "云端轮询间隔 / 秒（1–60）", s.pollInterval);
        number(poll, "transcriptionPollTimeoutSeconds", "云端等待上限 / 秒（30–7200）", s.pollTimeout);
        bindProviders(chunks, poll);
        LinearLayout privacy = card(this, body);
        privacy.addView(text(this, "内容与隐私", 19, INK, true));
        gap(privacy, 14);
        number(privacy, "maxTranscriptChars", "文本字符上限（至少 120000）", s.maxTranscriptChars);
        consent = new CheckBox(this);
        consent.setText("允许把视频字幕、音频和问题发送给我配置的服务（可能产生费用）");
        consent.setTextColor(INK);
        consent.setChecked(s.consent);
        privacy.addView(consent);
        clipboardSetting = new CheckBox(this);
        clipboardSetting.setText(R.string.clipboard_detection);
        clipboardSetting.setTextColor(INK);
        clipboardSetting.setChecked(s.clipboard);
        privacy.addView(clipboardSetting);
        gap(privacy, 10);
        privacy.addView(
                text(
                        this,
                        "密钥与登录会话使用 Android Keystore 加密存储。应用无自建中转服务器，不上传历史记录。",
                        12,
                        MUTED,
                        false));
        gap(privacy, 16);
        privacy.addView(button(this, "保存设置", true, this::saveSettings));
        LinearLayout account = card(this, body);
        account.addView(text(this, "账号与数据", 19, INK, true));
        gap(account, 16);
        account.addView(
                button(
                        this,
                        app.store.username().isEmpty()
                                ? "登录 B 站"
                                : "重新登录 B 站 · " + app.store.username(),
                        false,
                        () -> startActivity(new Intent(this, LoginActivity.class))));
        gap(account, 10);
        account.addView(
                button(
                        this,
                        "退出 B 站登录",
                        false,
                        () -> {
                            app.cancel();
                            cancelPage();
                            app.clearTranscript();
                            app.store.logout();
                            CookieManager.getInstance()
                                    .removeAllCookies(value -> CookieManager.getInstance().flush());
                            WebStorage.getInstance().deleteAllData();
                            toast("已退出登录");
                            render();
                        }));
        gap(account, 10);
        account.addView(
                button(
                        this,
                        "导入插件配置 JSON",
                        false,
                        () -> {
                            Intent intent =
                                    new Intent(Intent.ACTION_OPEN_DOCUMENT)
                                            .setType("application/json")
                                            .addCategory(Intent.CATEGORY_OPENABLE);
                            startActivityForResult(intent, 101);
                        }));
        gap(account, 10);
        account.addView(
                button(
                        this,
                        "导出配置（不含密钥）",
                        false,
                        () -> {
                            try {
                                exportText = app.store.settings().json(false).toString(2);
                                Intent intent =
                                        new Intent(Intent.ACTION_CREATE_DOCUMENT)
                                                .setType("application/json")
                                                .putExtra(
                                                        Intent.EXTRA_TITLE,
                                                        "bili-summary-settings.json");
                                startActivityForResult(intent, 102);
                            } catch (Exception e) {
                                toast(BiliApp.safeError(e));
                            }
                        }));
        gap(account, 10);
        account.addView(
                button(
                        this,
                        "清空总结历史",
                        false,
                        () ->
                                new AlertDialog.Builder(this)
                                        .setTitle("清空全部本地总结？")
                                        .setMessage("此操作会删除总结与问答记录。")
                                        .setNegativeButton("取消", null)
                                        .setPositiveButton(
                                                "清空",
                                                (d, w) -> {
                                                    app.cancel();
                                                    app.clearTranscript();
                                                    app.store.clearHistory();
                                                    app.record = null;
                                                    toast("历史已清空");
                                                })
                                        .show()));
        gap(account, 10);
        account.addView(
                button(
                        this,
                        "重置本地凭据",
                        false,
                        () ->
                                new AlertDialog.Builder(this)
                                        .setTitle("清除密钥和登录状态？")
                                        .setMessage("总结历史和普通配置会保留。")
                                        .setNegativeButton("取消", null)
                                        .setPositiveButton(
                                                "重置",
                                                (d, w) -> {
                                                    app.cancel();
                                                    app.clearTranscript();
                                                    app.store.resetSecrets();
                                                    CookieManager.getInstance()
                                                            .removeAllCookies(null);
                                                    WebStorage.getInstance().deleteAllData();
                                                    render();
                                                })
                                        .show()));
        body.addView(
                text(
                        this,
                        "B站总结 1.1.1  ·  Android 8.0+\n"
                                + "支持字幕总结、音频转写和划词提问。\n"
                                + "总结时请保持应用在前台；离开应用会取消本地任务。",
                        12,
                        MUTED,
                        false));
    }

    private void bindProviders(LinearLayout chunks, LinearLayout poll) {
        int initial = provider.getSelectedItemPosition();
        chunks.setVisibility(initial == 0 ? View.VISIBLE : View.GONE);
        poll.setVisibility(initial == 1 ? View.VISIBLE : View.GONE);
        EditText url = settingFields.get("transcriptionBaseUrl");
        EditText model = settingFields.get("transcriptionModel");
        EditText key = settingFields.get("transcriptionApiKey");
        provider.setOnItemSelectedListener(
                new AdapterView.OnItemSelectedListener() {
                    private int current = initial;
                    private final Settings[] drafts = new Settings[2];

                    public void onNothingSelected(AdapterView<?> parent) {}

                    public void onItemSelected(
                            AdapterView<?> parent, View view, int position, long id) {
                        if (current == position) return;
                        Settings old = new Settings();
                        old.transcriptionBaseUrl = url.getText().toString();
                        old.transcriptionModel = model.getText().toString();
                        old.transcriptionApiKey = key.getText().toString();
                        drafts[current] = old;
                        current = position;
                        Settings next = drafts[position];
                        if (next == null) {
                            next = new Settings();
                            if (position == 0) next.openAiPreset();
                        }
                        url.setText(next.transcriptionBaseUrl);
                        model.setText(next.transcriptionModel);
                        key.setText(next.transcriptionApiKey);
                        chunks.setVisibility(position == 0 ? View.VISIBLE : View.GONE);
                        poll.setVisibility(position == 1 ? View.VISIBLE : View.GONE);
                    }
                });
    }

    private void setting(LinearLayout p, String key, String label, String value, boolean secret) {
        settingFields.put(key, field(this, p, label, value, secret));
    }

    private void number(LinearLayout p, String key, String label, int value) {
        setting(p, key, label, String.valueOf(value), false);
        settingFields.get(key).setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
    }

    private Settings formSettings() throws Exception {
        JSONObject j = new JSONObject();
        for (Map.Entry<String, EditText> e : settingFields.entrySet())
            j.put(e.getKey(), e.getValue().getText().toString().trim());
        j.put(
                        "transcriptionProvider",
                        provider.getSelectedItemPosition() == 1
                                ? "dashscope_filetrans"
                                : "openai_compatible")
                .put("providerDataConsent", consent.isChecked())
                .put("startWithWatchLater", startWithWatchLater.isChecked())
                .put("clipboardDetection", clipboardSetting.isChecked())
                .put(
                        "appearance",
                        appearance.getSelectedItemPosition() == 1
                                ? "light"
                                : appearance.getSelectedItemPosition() == 2 ? "dark" : "system");
        return Settings.from(j);
    }

    private void saveSettings() {
        try {
            String previousAppearance = app.store.settings().appearance;
            Settings s = formSettings();
            s.chatEndpoint();
            s.transcriptionEndpoint();
            app.store.save(s);
            hideKeyboard();
            toast("设置已保存");
            if (!previousAppearance.equals(s.appearance)) recreate();
            else render();
        } catch (Exception e) {
            toast(BiliApp.safeError(e));
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        try {
            if (request == 101) {
                String text = readDocument(data.getData());
                JSONObject raw = new JSONObject(text);
                JSONObject nested = raw.optJSONObject("settings");
                JSONObject incoming = nested == null ? raw : nested;
                Settings before = app.store.settings();
                JSONObject merged = before.json(true);
                Iterator<String> keys = incoming.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    if (merged.has(key)) merged.put(key, incoming.get(key));
                }
                Settings s = Settings.from(merged);
                if (!incoming.has("apiKey") && !before.baseUrl.equals(s.baseUrl)) s.apiKey = "";
                if (!incoming.has("transcriptionApiKey")
                        && (!before.transcriptionBaseUrl.equals(s.transcriptionBaseUrl)
                                || !before.transcriptionProvider.equals(s.transcriptionProvider)))
                    s.transcriptionApiKey = "";
                s.chatEndpoint();
                s.transcriptionEndpoint();
                app.store.save(s);
                toast("配置已导入，密钥只存本机");
                render();
            }
            if (request == 102) {
                try (OutputStream out = getContentResolver().openOutputStream(data.getData())) {
                    if (out == null) throw new IOException("无法写入文件");
                    out.write(exportText.getBytes(StandardCharsets.UTF_8));
                }
                toast("配置已导出，不包含密钥");
            }
        } catch (Exception e) {
            toast(BiliApp.safeError(e));
        }
    }

    private String readDocument(Uri uri) throws Exception {
        try (InputStream in = getContentResolver().openInputStream(uri);
                ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            if (in == null) throw new IOException("无法读取文件");
            byte[] b = new byte[4096];
            int n;
            while ((n = in.read(b)) != -1) {
                if (out.size() + n > 1024 * 1024) throw new IOException("配置文件超过 1 MB");
                out.write(b, 0, n);
            }
            return out.toString("UTF-8");
        }
    }

    private void ask(JSONObject record, String quote) {
        LinearLayout content = column(this);
        content.setPadding(dp(this, 20), dp(this, 12), dp(this, 20), 0);
        if (!quote.isEmpty()) {
            TextView snippet = text(this, quote, 14, MUTED, false);
            snippet.setMaxLines(4);
            snippet.setEllipsize(TextUtils.TruncateAt.END);
            content.addView(snippet);
            gap(content, 12);
        }
        EditText question = field(this, content, "问题", "", false);
        question.setHint("这个视频最核心的观点是什么？");
        question.setSingleLine(false);
        new AlertDialog.Builder(this)
                .setTitle("向视频提问")
                .setView(content)
                .setNegativeButton("取消", null)
                .setPositiveButton(
                        "发送",
                        (dialog, which) -> {
                            String q = question.getText().toString().trim();
                            if (!q.isEmpty())
                                answer(record, quote.isEmpty() ? q : "引用「" + quote + "」\n" + q);
                        })
                .show();
    }

    private void answer(JSONObject record, String question) {
        cancelPage();
        TaskToken token = new TaskToken();
        pageToken = token;
        TextView response = text(this, "正在思考…", 16, INK, false);
        response.setPadding(dp(this, 24), dp(this, 16), dp(this, 24), dp(this, 16));
        response.setTextIsSelectable(false);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(response);
        AlertDialog dialog =
                new AlertDialog.Builder(this)
                        .setTitle("视频回答")
                        .setView(scroll)
                        .setNegativeButton("关闭", (d, w) -> token.cancel())
                        .create();
        dialog.setOnDismissListener(d -> token.cancel());
        dialog.show();
        io.execute(
                () -> {
                    try {
                        Settings s = app.store.settings();
                        s.validateSummary();
                        JSONArray messages = QuestionContext.messages(record, question);
                        token.check();
                        StringBuilder buffer = new StringBuilder();
                        long[] time = {0};
                        String answer =
                                new LlmClient(new Net(s.requestTimeout), s)
                                        .complete(
                                                messages,
                                                false,
                                                token,
                                                part -> {
                                                    buffer.append(part);
                                                    if (System.nanoTime() - time[0]
                                                            > 120_000_000L) {
                                                        time[0] = System.nanoTime();
                                                        String text = buffer.toString();
                                                        runOnUiThread(
                                                                () -> {
                                                                    if (pageActive(token))
                                                                        response.setText(text);
                                                                });
                                                    }
                                                });
                        token.check();
                        JSONObject copy = new JSONObject(record.toString());
                        JSONArray qa = copy.optJSONArray("qa");
                        if (qa == null) qa = new JSONArray();
                        qa.put(new JSONObject().put("question", question).put("answer", answer));
                        while (qa.length() > 20) qa.remove(0);
                        copy.put("qa", qa);
                        app.store.put(copy);
                        runOnUiThread(
                                () -> {
                                    if (pageActive(token)) {
                                        response.setText(answer);
                                        response.setTextIsSelectable(true);
                                        resultTab = 2;
                                        app.record = copy;
                                        changed();
                                    }
                                });
                    } catch (Exception e) {
                        runOnUiThread(
                                () -> {
                                    if (pageActive(token)) response.setText(BiliApp.safeError(e));
                                });
                    }
                });
    }

    private void share(JSONObject record) {
        try {
            Intent intent =
                    new Intent(Intent.ACTION_SEND)
                            .setType("text/plain")
                            .putExtra(Intent.EXTRA_TEXT, Summary.markdown(record));
            startActivity(Intent.createChooser(intent, "分享视频总结"));
        } catch (Exception e) {
            toast(BiliApp.safeError(e));
        }
    }

    private void openVideo(Video video, int seconds) {
        Intent official =
                new Intent(Intent.ACTION_VIEW, Uri.parse(video.url(seconds)))
                        .setPackage("tv.danmaku.bili");
        // Resolve the handler in this (primary) profile and make the Intent explicit. This avoids
        // ordinary app choosers; an OEM-managed clone profile may still enforce its own picker.
        for (android.content.pm.ResolveInfo info :
                getPackageManager()
                        .queryIntentActivities(
                                official, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)) {
            if (info.activityInfo != null
                    && "tv.danmaku.bili".equals(info.activityInfo.packageName)) {
                official.setClassName(info.activityInfo.packageName, info.activityInfo.name);
                break;
            }
        }
        try {
            startActivity(official);
        } catch (ActivityNotFoundException e) {
            Intent web = new Intent(Intent.ACTION_VIEW, Uri.parse(video.url(seconds)));
            web.addCategory(Intent.CATEGORY_BROWSABLE);
            List<Intent> targets = new ArrayList<>();
            Set<String> packages = new HashSet<>();
            for (android.content.pm.ResolveInfo info :
                    getPackageManager().queryIntentActivities(web, 0)) {
                String name = info.activityInfo.packageName;
                if (!name.equals(getPackageName()) && packages.add(name))
                    targets.add(new Intent(web).setPackage(name));
            }
            if (targets.isEmpty()) {
                toast("未找到可打开链接的应用");
                return;
            }
            Intent chooser = Intent.createChooser(targets.remove(0), "打开 B 站视频");
            chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, targets.toArray(new Intent[0]));
            try {
                startActivity(chooser);
            } catch (ActivityNotFoundException ex) {
                toast("未找到可打开链接的应用");
            }
        }
    }

    private boolean pageActive(TaskToken token) {
        return pageToken == token && !token.isCanceled() && !isFinishing();
    }

    private void toast(String value) {
        Toast.makeText(this, value, Toast.LENGTH_LONG).show();
    }

    private void hideKeyboard() {
        View v = getCurrentFocus();
        if (v != null)
            ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
                    .hideSoftInputFromWindow(v.getWindowToken(), 0);
    }

    private interface TextConsumer {
        void accept(String text);
    }

    private TextWatcher watcher(TextConsumer action) {
        return new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int st, int c, int a) {}

            public void onTextChanged(CharSequence s, int st, int before, int count) {
                action.accept(s.toString());
            }

            public void afterTextChanged(Editable e) {}
        };
    }
}
