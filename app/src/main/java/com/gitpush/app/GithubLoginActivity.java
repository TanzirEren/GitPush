package com.gitpush.app;

import android.annotation.SuppressLint;
import android.os.Bundle;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;

import com.gitpush.app.ui.BaseActivity;
import com.gitpush.app.ui.CsIdeView;
import com.gitpush.app.ui.Ui;

/** One-time guided github.com sign-in for the Codespaces web IDE. Closes by itself as soon as the session exists. */
public class GithubLoginActivity extends BaseActivity {
    private WebView web;
    private boolean done;
    private ProgressBar bar;

    @SuppressLint("SetJavaScriptEnabled")
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        final String login = getIntent().getStringExtra("login") == null ? "" : getIntent().getStringExtra("login");
        buildScreen("Sign in to GitHub", "One time – GitPush keeps the session", true);
        LinearLayout col = Ui.vbox(this);
        col.addView(Ui.muted(this, "VS Code in the browser is authorised by a normal GitHub web sign-in (an API token can't do it). Sign in once"
                + (login.isEmpty() ? "" : " as " + login) + " – password + 2FA code or GitHub Mobile approval both work. This window closes by itself."), Ui.lp(this, Ui.MATCH, Ui.WRAP, 16, 8, 16, 8));
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        col.addView(bar, new LinearLayout.LayoutParams(Ui.MATCH, Ui.dp(this, 3)));
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        android.webkit.CookieManager cm = android.webkit.CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(web, true);
        web.setBackgroundColor(Ui.color(this, R.attr.gpBg));
        web.setWebChromeClient(new WebChromeClient() { @Override public void onProgressChanged(WebView v, int p) { bar.setProgress(p); } });
        web.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView v, String url) {
                if (!login.isEmpty()) v.evaluateJavascript("(function(){var f=document.getElementById('login_field');if(f&&!f.value){f.value=" + com.gitpush.app.util.CsJs.jsString(login) + ";var p=document.getElementById('password');if(p)p.focus();}})();", null);
                check();
            }
        });
        col.addView(web, new LinearLayout.LayoutParams(Ui.MATCH, 0, 1f));
        body.addView(col, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        addAction(R.drawable.i_refresh, v -> web.reload());
        web.loadUrl("https://github.com/login?return_to=https%3A%2F%2Fgithub.com%2Fcodespaces");
        poll();
    }

    private void poll() { app.main.postDelayed(() -> { if (!done && alive()) { check(); poll(); } }, 800); }

    private void check() {
        if (done || !GhSession.isLoggedIn()) return;
        done = true;
        GhSession.flush();
        setResult(RESULT_OK);
        Ui.toast(this, "Signed in – opening your codespace");
        finish();
    }

    @Override protected void onDestroy() { try { web.destroy(); } catch (Exception ignored) { } super.onDestroy(); }
}
