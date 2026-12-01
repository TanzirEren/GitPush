package com.gitpush.app;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import com.gitpush.app.ui.BaseActivity;
import com.gitpush.app.ui.Ui;
import com.gitpush.app.util.PathUtils;

import java.util.List;

/** Live list of background transfers (downloads, uploads, watchers) plus the "keep running" battery setting. */
public class TransfersActivity extends BaseActivity {
    private LinearLayout list, battery;
    private boolean visible;
    private final Runnable tick = new Runnable() { @Override public void run() { if (!visible) return; render(); app.main.postDelayed(this, 800); } };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        buildScreen("Transfers", "Background work", true);
        addAction(R.drawable.i_trash, v -> { Transfers.clearFinished(); render(); });
        ScrollView sv = new ScrollView(this);
        LinearLayout col = Ui.vbox(this);
        col.setPadding(Ui.dp(this, 16), Ui.dp(this, 6), Ui.dp(this, 16), Ui.dp(this, 28));
        sv.addView(col);
        body.addView(sv);
        battery = Ui.card(this);
        col.addView(battery, Ui.lp(this, Ui.MATCH, Ui.WRAP, 0, 0, 0, 12));
        list = Ui.vbox(this);
        col.addView(list);
    }

    @Override protected void onResume() { super.onResume(); visible = true; render(); app.main.postDelayed(tick, 800); }
    @Override protected void onPause() { visible = false; super.onPause(); }

    private boolean ignoring() {
        try { return ((PowerManager) getSystemService(POWER_SERVICE)).isIgnoringBatteryOptimizations(getPackageName()); } catch (Exception e) { return false; }
    }

    private void render() {
        battery.removeAllViews();
        boolean ok = ignoring();
        battery.addView(Ui.label(this, "Keep running with the screen off"));
        battery.addView(Ui.muted(this, ok ? "Battery optimization is OFF for GitPush – transfers can keep going in the background."
                : "Android may pause GitPush when the screen is off. Allow unrestricted battery use so long downloads, uploads and watchers finish."), Ui.lp(this, Ui.MATCH, Ui.WRAP, 0, 4, 0, 0));
        if (!ok) battery.addView(Ui.button(this, "Allow background use", v -> {
            try { startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName()))); }
            catch (Exception e) { try { startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)); } catch (Exception e2) { Ui.toast(this, "Open Settings → Apps → GitPush → Battery"); } }
        }), Ui.lp(this, Ui.MATCH, Ui.WRAP, 0, 10, 0, 0));
        list.removeAllViews();
        List<Transfers.Task> all = Transfers.snapshot();
        if (all.isEmpty()) list.addView(Ui.muted(this, "No transfers yet. Downloads, asset uploads and watchers appear here and keep running when you leave the screen."));
        for (final Transfers.Task t : all) list.addView(card(t), Ui.lp(this, Ui.MATCH, Ui.WRAP, 0, 0, 0, 10));
    }

    private View card(final Transfers.Task t) {
        LinearLayout c = Ui.card(this);
        LinearLayout h = Ui.hbox(this);
        TextView title = Ui.title(this, t.title);
        title.setTextSize(14);
        h.addView(title, Ui.weight(1f));
        String[] names = {"Queued", "Running", "Done", "Failed", "Cancelled"};
        h.addView(Ui.pill(this, names[t.state], t.state == Transfers.FAILED ? R.attr.gpError : t.state == Transfers.DONE ? R.attr.gpText : R.attr.gpMuted), Ui.lp(this, Ui.WRAP, Ui.WRAP, 8, 0, 0, 0));
        c.addView(h);
        String sub = t.kind + (t.total > 0 ? "  ·  " + PathUtils.formatSize(t.state == Transfers.DONE ? t.total : t.done) + " / " + PathUtils.formatSize(t.total) : t.done > 0 ? "  ·  " + PathUtils.formatSize(t.done) : "");
        c.addView(Ui.text(this, sub + (t.ended > 0 ? "  ·  " + Ui.agoIso(iso(t.ended)) : ""), 12, false, R.attr.gpMuted), Ui.lp(this, Ui.MATCH, Ui.WRAP, 0, 4, 0, 0));
        if (t.state == Transfers.RUNNING) {
            ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
            pb.setIndeterminate(t.total <= 0);
            pb.setMax(100);
            if (t.total > 0) pb.setProgress((int) Math.min(100, t.done * 100 / t.total));
            c.addView(pb, Ui.lp(this, Ui.MATCH, Ui.WRAP, 0, 8, 0, 0));
        }
        if (!t.error.isEmpty() && t.state != Transfers.DONE) c.addView(Ui.text(this, t.error, 12, false, R.attr.gpError), Ui.lp(this, Ui.MATCH, Ui.WRAP, 0, 6, 0, 0));
        else if (!t.note.isEmpty()) c.addView(Ui.text(this, t.note, 12, false, R.attr.gpMuted), Ui.lp(this, Ui.MATCH, Ui.WRAP, 0, 6, 0, 0));
        LinearLayout row = Ui.hbox(this);
        if (t.active()) row.addView(Ui.outlineButton(this, "Cancel", v -> { Transfers.cancel(t); render(); }), Ui.lp(this, Ui.WRAP, Ui.dp(this, 38), 0, 0, 6, 0));
        if (t.retryable()) row.addView(Ui.outlineButton(this, "Retry", v -> { Transfers.retry(t); render(); }), Ui.lp(this, Ui.WRAP, Ui.dp(this, 38), 0, 0, 6, 0));
        if (t.state == Transfers.DONE && !t.openUri.isEmpty()) row.addView(Ui.button(this, "Open", v -> openFile(t)), Ui.lp(this, Ui.WRAP, Ui.dp(this, 38), 0, 0, 6, 0));
        if (!t.active()) row.addView(Ui.outlineButton(this, "Remove", v -> { Transfers.remove(t); render(); }), Ui.lp(this, Ui.WRAP, Ui.dp(this, 38), 0, 0, 0, 0));
        if (row.getChildCount() > 0) c.addView(row, Ui.lp(this, Ui.MATCH, Ui.WRAP, 0, 8, 0, 0));
        return c;
    }

    private static String iso(long ms) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US);
        f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        return f.format(new java.util.Date(ms));
    }

    private void openFile(Transfers.Task t) {
        try {
            Uri u = Uri.parse(t.openUri);
            String mime = com.gitpush.app.ui.Downloader.mimeFor(t.title);
            startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(u, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) { Ui.toast(this, "No app can open this file. Find it in your download folder."); }
    }
}
