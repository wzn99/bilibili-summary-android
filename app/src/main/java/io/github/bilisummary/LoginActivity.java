package io.github.bilisummary;

import android.annotation.SuppressLint;
import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.webkit.*;
import android.widget.*;

import io.github.bilisummary.core.*;

import java.util.concurrent.*;

/** Official web login only. No password interception and no JavaScript bridge. */
public final class LoginActivity extends Activity {
    private WebView web;
    private Button done;
    private TextView status;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final TaskToken token = new TaskToken();

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    public void onCreate(Bundle state) {
        try {
            Ui.applyTheme(this, ((BiliApp) getApplication()).store.settings().appearance);
        } catch (Exception e) {
            Ui.applyTheme(this, "system");
        }
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        root.setFitsSystemWindows(true);
        status = new TextView(this);
        status.setText("在 B 站官方页面完成登录后，点击下方按钮。");
        status.setTextSize(15);
        status.setTextColor(Ui.INK);
        status.setPadding(24, 24, 24, 24);
        root.addView(status);
        web = new WebView(this);
        web.setBackgroundColor(Ui.BG);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setAllowFileAccess(false);
        web.getSettings().setAllowContentAccess(false);
        web.getSettings().setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        web.getSettings().setSafeBrowsingEnabled(true);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        web.setWebViewClient(
                new WebViewClient() {
                    @Override
                    public boolean shouldOverrideUrlLoading(
                            WebView view, WebResourceRequest request) {
                        Uri u = request.getUrl();
                        String host = u.getHost();
                        return !"https".equals(u.getScheme())
                                || host == null
                                || !(Net.host(host, "bilibili.com")
                                        || Net.host(host, "geetest.com")
                                        || Net.host(host, "biligame.com"));
                    }

                    @Override
                    public void onReceivedError(
                            WebView v, WebResourceRequest r, WebResourceError e) {
                        if (r.isForMainFrame()) status.setText("登录页加载失败，请检查网络后重试。");
                    }
                });
        root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        done = new Button(this);
        done.setText("已完成登录，返回应用");
        done.setOnClickListener(v -> verify());
        root.addView(done);
        Button reload = new Button(this);
        reload.setText("重新加载登录页");
        reload.setOnClickListener(v -> web.loadUrl("https://passport.bilibili.com/login"));
        root.addView(reload);
        setContentView(root);
        web.loadUrl("https://passport.bilibili.com/login");
    }

    private void verify() {
        CookieManager.getInstance().flush();
        String cookie = CookieManager.getInstance().getCookie("https://www.bilibili.com");
        if (cookie == null || !cookie.contains("SESSDATA=")) {
            status.setText("尚未检测到登录，请先在官方页面完成登录。");
            return;
        }
        done.setEnabled(false);
        status.setText("正在验证登录状态…");
        executor.execute(
                () -> {
                    try {
                        String name = new BiliApi(new Net(30), cookie).profile(token);
                        token.check();
                        BiliApp app = (BiliApp) getApplication();
                        app.store.cookie(cookie);
                        app.store.username(name);
                        runOnUiThread(
                                () -> {
                                    if (!isFinishing()) {
                                        setResult(RESULT_OK);
                                        finish();
                                    }
                                });
                    } catch (Exception e) {
                        runOnUiThread(
                                () -> {
                                    if (!isFinishing()) {
                                        done.setEnabled(true);
                                        status.setText(BiliApp.safeError(e));
                                    }
                                });
                    }
                });
    }

    @Override
    protected void onDestroy() {
        token.cancel();
        executor.shutdownNow();
        if (web != null) {
            web.stopLoading();
            if (!isChangingConfigurations()) {
                web.clearCache(true);
                CookieManager.getInstance()
                        .removeAllCookies(value -> CookieManager.getInstance().flush());
                WebStorage.getInstance().deleteAllData();
            }
            web.destroy();
        }
        super.onDestroy();
    }
}
