package io.github.bilisummary;

import static org.junit.Assert.*;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.os.Looper;
import android.view.*;
import android.widget.*;

import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class AppSmokeTest {
    @Test
    public void startPageDefaultsToWatchLaterAndPersistsOptOut() throws Exception {
        BiliApp app = (BiliApp) RuntimeEnvironment.getApplication();
        try (ActivityController<MainActivity> controller =
                Robolectric.buildActivity(MainActivity.class).setup()) {
            assertEquals(1, app.tab);
            View root = controller.get().getWindow().getDecorView();
            assertNotNull(find(root, "前往 B 站登录"));
            findDescription(root, "设置").performClick();
            CheckBox option = (CheckBox) find(root, "启动时默认打开「稍后再看」");
            assertTrue(option.isChecked());
            option.performClick();
            find(root, "保存设置").performClick();
            assertFalse(app.store.settings().startWithWatchLater);
        }
        try (ActivityController<MainActivity> controller =
                Robolectric.buildActivity(MainActivity.class).setup()) {
            assertEquals(0, app.tab);
            findDescription(controller.get().getWindow().getDecorView(), "历史").performClick();
            controller.recreate();
            assertEquals(2, app.tab);
        }
    }

    @Test
    public void explicitDarkAppearanceAppliesPaletteAndSettingsSelection() throws Exception {
        BiliApp app = (BiliApp) RuntimeEnvironment.getApplication();
        io.github.bilisummary.core.Settings settings = app.store.settings();
        settings.appearance = "dark";
        app.store.save(settings);
        try (ActivityController<MainActivity> controller =
                Robolectric.buildActivity(MainActivity.class).setup()) {
            View content = controller.get().findViewById(android.R.id.content);
            View root = ((ViewGroup) content).getChildAt(0);
            assertEquals(
                    0xff121316,
                    ((android.graphics.drawable.ColorDrawable) root.getBackground()).getColor());
            assertEquals(0xff121316, controller.get().getWindow().getStatusBarColor());
            findDescription(root, "设置").performClick();
            Spinner appearance =
                    (Spinner) findDescription(controller.get().getWindow().getDecorView(), "颜色模式");
            assertNotNull(appearance);
            assertEquals(2, appearance.getSelectedItemPosition());
            assertEquals("深色", appearance.getSelectedItem().toString());
        } finally {
            settings.appearance = "system";
            app.store.save(settings);
        }
    }

    @Test
    @Config(sdk = 28, qualifiers = "night")
    public void systemAppearanceFollowsCurrentNightMode() throws Exception {
        BiliApp app = (BiliApp) RuntimeEnvironment.getApplication();
        io.github.bilisummary.core.Settings settings = app.store.settings();
        settings.appearance = "system";
        app.store.save(settings);
        try (ActivityController<MainActivity> controller =
                Robolectric.buildActivity(MainActivity.class).setup()) {
            View content = controller.get().findViewById(android.R.id.content);
            View root = ((ViewGroup) content).getChildAt(0);
            assertEquals(
                    0xff121316,
                    ((android.graphics.drawable.ColorDrawable) root.getBackground()).getColor());
        }
    }

    @Test
    public void oldResultCanShowOriginalTextForMismatchInvestigation() throws Exception {
        BiliApp app = (BiliApp) RuntimeEnvironment.getApplication();
        app.record =
                new JSONObject(
                        "{\"video\":{\"bvid\":\"BV1BY4o6cEXE\",\"cid\":41333097018,\"title\":\"技术视频\"},\"source\":\"字幕\",\"transcript\":\"[T001"
                            + " 00:00] 校园日常\",\"summary\":{\"overview\":\"概览\",\"chapters\":[]}}");
        try (ActivityController<MainActivity> controller =
                Robolectric.buildActivity(MainActivity.class).setup()) {
            findDescription(controller.get().getWindow().getDecorView(), "总结").performClick();
            find(controller.get().getWindow().getDecorView(), "查看原文").performClick();
            AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
            assertNotNull(
                    find(
                            dialog.getWindow().getDecorView(),
                            io.github.bilisummary.core.Summary.sourceText(app.record)));
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            ClipboardManager clipboard =
                    (ClipboardManager)
                            controller
                                    .get()
                                    .getSystemService(android.content.Context.CLIPBOARD_SERVICE);
            assertTrue(
                    clipboard.getPrimaryClip().getItemAt(0).getText().toString().contains("校园日常"));
            assertFalse(app.running);
        }
    }

    @Test
    public void watchLaterOffersJustSummarize() throws Exception {
        try (ActivityController<MainActivity> controller =
                Robolectric.buildActivity(MainActivity.class).setup()) {
            LinearLayout area = new LinearLayout(controller.get());
            java.lang.reflect.Method render =
                    MainActivity.class.getDeclaredMethod(
                            "renderWatchList", LinearLayout.class, java.util.List.class);
            render.setAccessible(true);
            render.invoke(
                    controller.get(),
                    area,
                    java.util.List.of(
                            io.github.bilisummary.core.Video.from(
                                    new JSONObject(
                                            "{\"aid\":123,\"bvid\":\"BV1xx411c7mD\",\"title\":\"测试\",\"pages\":[{\"cid\":1,\"page\":1},{\"cid\":2,\"page\":2}]}"))));
            assertNotNull(find(area, "总结"));
            assertNotNull(find(area, "从稍后再看移除"));
            find(area, "从稍后再看移除").performClick();
            assertNotNull(
                    find(
                            ShadowAlertDialog.getLatestAlertDialog().getWindow().getDecorView(),
                            "从稍后再看移除？"));
            assertNull(find(area, "查看分 P / 总结"));
        }
    }

    @Test
    public void watchLaterOpensMatchingSavedSummary() throws Exception {
        BiliApp app = (BiliApp) RuntimeEnvironment.getApplication();
        app.store.clearHistory();
        io.github.bilisummary.core.Video video =
                io.github.bilisummary.core.Video.from(
                        new JSONObject(
                                "{\"aid\":123,\"bvid\":\"BV1xx411c7mD\",\"cid\":62131,\"title\":\"已总结视频\"}"));
        JSONObject record =
                new JSONObject()
                        .put("protocol", io.github.bilisummary.core.Summary.PROTOCOL)
                        .put("contentVersion", io.github.bilisummary.core.Summary.CONTENT_VERSION)
                        .put("video", video.json())
                        .put("transcript", "[T001 00:00] 原文")
                        .put(
                                "summary",
                                new JSONObject()
                                        .put("overview", "已有总结")
                                        .put("chapters", new org.json.JSONArray())
                                        .put("highlights", new org.json.JSONArray()));
        app.store.put(record);
        try (ActivityController<MainActivity> controller =
                Robolectric.buildActivity(MainActivity.class).setup()) {
            LinearLayout area = new LinearLayout(controller.get());
            java.lang.reflect.Method render =
                    MainActivity.class.getDeclaredMethod(
                            "renderWatchList", LinearLayout.class, java.util.List.class);
            render.setAccessible(true);
            render.invoke(
                    controller.get(), area, new java.util.ArrayList<>(java.util.List.of(video)));
            assertNull(find(area, "总结"));
            find(area, "查看总结").performClick();
            assertEquals(record.toString(), app.record.toString());
            assertFalse(app.running);
        } finally {
            app.store.clearHistory();
        }
    }

    @Test
    public void guestCanOpenHomeWithoutLoginOrKeys() {
        try (ActivityController<MainActivity> controller =
                Robolectric.buildActivity(MainActivity.class).setup()) {
            findDescription(controller.get().getWindow().getDecorView(), "总结").performClick();
            assertNotNull(find(controller.get().getWindow().getDecorView(), "开始总结  →"));
            assertNotNull(find(controller.get().getWindow().getDecorView(), "免登录使用"));
            assertFalse(((BiliApp) controller.get().getApplication()).running);
        }
    }

    @Test
    public void cachedHighlightOpensClientAtItsTimestampAndPart() throws Exception {
        // Existing cache schema: the user must not have to regenerate a summary for this fix.
        BiliApp app = (BiliApp) RuntimeEnvironment.getApplication();
        app.record =
                new JSONObject(
                        "{\"video\":{\"bvid\":\"BV1xx411c7mD\",\"cid\":123,\"page\":3,\"title\":\"测试视频\"},\"summary\":{\"overview\":\"概览\",\"chapters\":[],\"highlights\":[{\"quote\":\"测试原话\",\"seconds\":125}]}}");
        try (ActivityController<MainActivity> controller =
                Robolectric.buildActivity(MainActivity.class).setup()) {
            View decor = controller.get().getWindow().getDecorView();
            findDescription(controller.get().getWindow().getDecorView(), "总结").performClick();
            find(decor, "亮点").performClick();
            assertTrue(find(decor, "亮点").isSelected());
            View highlight = find(controller.get().getWindow().getDecorView(), "02:05  回到这一刻 ↗");
            assertNotNull(highlight);
            highlight.performClick();
            Intent launch = Shadows.shadowOf(controller.get()).getNextStartedActivity();
            assertNotNull(launch);
            assertEquals("tv.danmaku.bili", launch.getPackage());
            assertEquals("125000", launch.getData().getQueryParameter("start_progress"));
            assertEquals("125", launch.getData().getQueryParameter("t"));
            assertEquals("3", launch.getData().getQueryParameter("p"));
        }
    }

    @Test
    public void shareIntentPrefillsInputWithoutStartingPaidTask() {
        Intent intent =
                new Intent(Intent.ACTION_SEND)
                        .putExtra(
                                Intent.EXTRA_TEXT,
                                "https://www.bilibili.com/video/BV1xx411c7mD/?p=2");
        try (ActivityController<MainActivity> controller =
                Robolectric.buildActivity(MainActivity.class, intent).setup()) {
            BiliApp app = (BiliApp) controller.get().getApplication();
            assertEquals(0, app.tab);
            assertTrue(app.input.contains("p=2"));
            assertFalse(app.running);
        }
    }

    @Test
    public void settingsAndGuestWatchLaterAreReachable() {
        try (ActivityController<MainActivity> controller =
                Robolectric.buildActivity(MainActivity.class).setup()) {
            View root = controller.get().getWindow().getDecorView();
            findDescription(root, "设置").performClick();
            assertNotNull(find(controller.get().getWindow().getDecorView(), "保存设置"));
            assertNotNull(find(controller.get().getWindow().getDecorView(), "API Key（无需密钥的服务可留空）"));
            findDescription(controller.get().getWindow().getDecorView(), "稍后再看").performClick();
            assertNotNull(find(controller.get().getWindow().getDecorView(), "前往 B 站登录"));
        }
    }

    @Test
    public void bottomNavigationLabelIsCenteredBelowItsIcon() {
        try (ActivityController<MainActivity> controller =
                Robolectric.buildActivity(MainActivity.class).setup()) {
            View tab = findDescription(controller.get().getWindow().getDecorView(), "设置");
            assertTrue(tab instanceof LinearLayout);
            LinearLayout item = (LinearLayout) tab;
            assertEquals(LinearLayout.VERTICAL, item.getOrientation());
            View label = find(item, "设置");
            assertTrue(label instanceof TextView);
            assertEquals(Gravity.CENTER, ((TextView) label).getGravity());
            assertEquals(
                    Gravity.CENTER_HORIZONTAL,
                    ((LinearLayout.LayoutParams) label.getLayoutParams()).gravity);
        }
    }

    @Test
    public void inputSurvivesActivityRecreation() {
        try (ActivityController<MainActivity> controller =
                Robolectric.buildActivity(MainActivity.class).setup()) {
            BiliApp app = (BiliApp) controller.get().getApplication();
            app.input = "BV1xx411c7mD";
            controller.recreate();
            assertEquals("BV1xx411c7mD", ((BiliApp) controller.get().getApplication()).input);
        }
    }

    @Test
    public void foregroundClipboardPromptsAndDeclineDoesNotStartTask() {
        ClipboardManager clipboard =
                (ClipboardManager)
                        RuntimeEnvironment.getApplication()
                                .getSystemService(android.content.Context.CLIPBOARD_SERVICE);
        clipboard.setPrimaryClip(ClipData.newPlainText("video", "BV1xx411c7mD"));
        try (ActivityController<MainActivity> controller =
                Robolectric.buildActivity(MainActivity.class)
                        .setup()
                        .visible()
                        .windowFocusChanged(true)) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
            assertNotNull(dialog);
            assertTrue(dialog.isShowing());
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
            assertFalse(((BiliApp) controller.get().getApplication()).running);
            assertEquals(
                    "BV1xx411c7mD", ((BiliApp) controller.get().getApplication()).lastClipboard);
        }
    }

    @Test
    public void resultTabsAndSelectionAreScopedToTheText() throws Exception {
        BiliApp app = (BiliApp) RuntimeEnvironment.getApplication();
        app.record =
                new JSONObject(
                        """
{"video":{"bvid":"BV1xx411c7mD","cid":567,"title":"片名"},
 "summary":{"overview":"可以选中的正文","chapters":[{"title":"开场","seconds":0,"summary":"章节正文"}]}}
""");
        try (ActivityController<MainActivity> controller =
                Robolectric.buildActivity(MainActivity.class).setup()) {
            View root = controller.get().getWindow().getDecorView();
            findDescription(controller.get().getWindow().getDecorView(), "总结").performClick();
            assertTrue(find(root, "章节").isSelected());
            assertSame(find(root, "重新生成总结").getParent(), find(root, "用音频重新总结").getParent());
            assertNull(find(root, "从稍后再看移除"));
            TextView text = (TextView) find(root, "可以选中的正文");
            assertNotNull(text.getCustomSelectionActionModeCallback());
            assertNotNull(((TextView) find(root, "章节正文")).getCustomSelectionActionModeCallback());
            find(root, "问答").performClick();
            assertTrue(find(root, "问答").isSelected());
            assertFalse(find(root, "章节").isSelected());
            find(root, "向视频提问").performClick();
            assertNotNull(ShadowAlertDialog.getLatestAlertDialog());
        }
    }

    @Test
    public void progressIsNotQuestionContent() {
        BiliApp app = (BiliApp) RuntimeEnvironment.getApplication();
        app.running = true;
        app.status = "正在转写测试";
        try (ActivityController<MainActivity> controller =
                Robolectric.buildActivity(MainActivity.class).setup()) {
            findDescription(controller.get().getWindow().getDecorView(), "总结").performClick();
            TextView text =
                    (TextView) find(controller.get().getWindow().getDecorView(), app.status);
            assertFalse(text.isTextSelectable());
            assertNull(text.getCustomSelectionActionModeCallback());
        } finally {
            app.cancel();
        }
    }

    @Test
    public void providerSwitchRestoresDraftAndNeverCarriesKey() throws Exception {
        BiliApp app = (BiliApp) RuntimeEnvironment.getApplication();
        app.store.save(new io.github.bilisummary.core.Settings());
        try (ActivityController<MainActivity> controller =
                Robolectric.buildActivity(MainActivity.class).setup()) {
            View root = controller.get().getWindow().getDecorView();
            findDescription(root, "设置").performClick();
            root = controller.get().getWindow().getDecorView();
            Spinner spinner = (Spinner) findDescription(root, "转写服务");
            assertEquals(1, spinner.getSelectedItemPosition());
            EditText key = (EditText) findDescription(root, "转写 API Key");
            assertNotNull(key.getTransformationMethod());
            key.setText("draft");
            spinner.setSelection(0);
            spinner.getOnItemSelectedListener().onItemSelected(spinner, null, 0, 0);
            assertEquals("", key.getText().toString());
            assertNotNull(find(root, "openai/whisper-large-v3-turbo"));
            spinner.setSelection(1);
            spinner.getOnItemSelectedListener().onItemSelected(spinner, null, 1, 1);
            assertEquals("draft", key.getText().toString());
            assertNotNull(find(root, "qwen-audio-3.1-asr-flash-filetrans"));
        }
    }

    private static View find(View root, String text) {
        if (root instanceof TextView && text.contentEquals(((TextView) root).getText()))
            return root;
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                View result = find(group.getChildAt(i), text);
                if (result != null) return result;
            }
        }
        return null;
    }

    private static View findDescription(View root, String text) {
        if (text.contentEquals(
                root.getContentDescription() == null ? "" : root.getContentDescription()))
            return root;
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                View result = findDescription(group.getChildAt(i), text);
                if (result != null) return result;
            }
        }
        return null;
    }
}
