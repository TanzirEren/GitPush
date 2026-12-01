package com.gitpush.app.ui;

import android.app.Activity;
import android.content.Intent;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.gitpush.app.GitPushApp;
import com.gitpush.app.data.AiClient;
import com.gitpush.app.data.CsAi;
import com.gitpush.app.util.VercelKit;

import java.util.List;

/** Log dialog: filter (all / warnings / errors), search, copy, redacted share and build-failure diagnosis. */
public final class LogViewer {
    private LogViewer() {}

    private static String secret() { return GitPushApp.get().state.store.vercelToken(); }

    public static void share(Activity a, String title, String text) {
        String safe = VercelKit.redact(text, secret());
        Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, title).putExtra(Intent.EXTRA_TEXT, safe);
        a.startActivity(Intent.createChooser(i, "Share redacted report"));
    }

    public static void diagnose(final Activity a, final String raw) {
        List<String> found = VercelKit.diagnose(raw);
        StringBuilder sb = new StringBuilder();
        if (found.isEmpty()) sb.append("No known failure pattern matched. Filter the log to \"Errors\" and read the first error – later ones are usually consequences.");
        else for (String f : found) sb.append("• ").append(f).append("\n\n");
        GlassDialog d = new GlassDialog(a).setTitle("Failure analysis").setIcon("🔎").setMessage(sb.toString().trim()).setPositiveButton("Close", null);
        if (AiClient.configured(GitPushApp.get().state.store)) d.setNegativeButton("Ask AI", (x, w) -> {
            Ui.toast(a, "Asking AI…");
            Ui.async(() -> CsAi.explain(GitPushApp.get().state.store, VercelKit.redact(tail(raw), secret()), null), t -> text(a, "AI: why it failed", t), e -> Ui.toast(a, e.getMessage()));
        });
        d.show();
    }

    private static String tail(String s) { return s.length() > 12000 ? s.substring(s.length() - 12000) : s; }

    /** Plain selectable text dialog (Copy + Close). */
    public static void text(Activity a, final String title, final String body) {
        TextView t = Ui.body(a, body);
        t.setTextSize(12); t.setTextIsSelectable(true); t.setTypeface(Ui.mono(a, false));
        ScrollView sv = new ScrollView(a);
        sv.addView(t);
        LinearLayout box = Ui.vbox(a);
        box.addView(sv, Ui.lp(Ui.MATCH, Ui.dp(a, 340)));
        new GlassDialog(a).setTitle(title).setView(box).setPositiveButton("Close", null).setNegativeButton("Copy", (d, w) -> { Ui.copy(a, title, body); Ui.toast(a, "Copied"); }).show();
    }

    public static void show(final Activity a, final String title, final String raw, final boolean diagnoseButton) {
        final String text = raw == null || raw.trim().isEmpty() ? "No log lines." : raw.length() > 120000 ? "…\n" + raw.substring(raw.length() - 120000) : raw;
        final LinearLayout box = Ui.vbox(a);
        final int[] level = {0};
        final EditText q = Ui.input(a, "Search in log", "");
        q.setSingleLine(true);
        final TextView body = Ui.body(a, text);
        body.setTextSize(11); body.setTextIsSelectable(true); body.setTypeface(Ui.mono(a, false));
        final TextView count = Ui.muted(a, "");
        final Runnable[] apply = new Runnable[1];
        LinearLayout chips = Ui.hbox(a);
        final String[] names = {"All", "Warnings+", "Errors"};
        final TextView[] cs = new TextView[3];
        apply[0] = () -> {
            String f = VercelKit.filterLines(text, q.getText().toString(), level[0]);
            body.setText(f.isEmpty() ? "No matching lines." : f);
            count.setText(f.isEmpty() ? "0 lines" : f.split("\n").length + " of " + text.split("\n").length + " lines");
        };
        for (int i = 0; i < 3; i++) {
            final int k = i;
            cs[i] = Ui.chip(a, names[i], i == 0, v -> { level[0] = k; for (int j = 0; j < 3; j++) { chips.removeView(cs[j]); } rebuild(a, chips, cs, names, level, apply[0]); apply[0].run(); });
            chips.addView(cs[i], Ui.lp(a, Ui.WRAP, Ui.WRAP, 0, 0, 8, 0));
        }
        q.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int x, int y, int z) { }
            public void onTextChanged(CharSequence s, int x, int y, int z) { }
            public void afterTextChanged(Editable e) { apply[0].run(); }
        });
        box.addView(chips); box.addView(q, Ui.lp(a, Ui.MATCH, Ui.WRAP, 0, 8, 0, 4)); box.addView(count);
        ScrollView sv = new ScrollView(a);
        sv.addView(body);
        box.addView(sv, Ui.lp(Ui.MATCH, Ui.dp(a, 300)));
        apply[0].run();
        GlassDialog d = new GlassDialog(a).setTitle(title).setView(box)
                .setPositiveButton("Copy", (x, w) -> { Ui.copy(a, title, body.getText().toString()); Ui.toast(a, "Copied"); })
                .setNegativeButton("Share redacted", (x, w) -> share(a, title, body.getText().toString()));
        if (diagnoseButton) d.setNeutralButton("Diagnose", (x, w) -> diagnose(a, text));
        d.show();
    }

    private static void rebuild(final Activity a, final LinearLayout chips, final TextView[] cs, final String[] names, final int[] level, final Runnable apply) {
        for (int i = 0; i < 3; i++) {
            final int k = i;
            cs[i] = Ui.chip(a, names[i], level[0] == i, v -> { level[0] = k; for (int j = 0; j < 3; j++) chips.removeView(cs[j]); rebuild(a, chips, cs, names, level, apply); apply.run(); });
            chips.addView(cs[i], Ui.lp(a, Ui.WRAP, Ui.WRAP, 0, 0, 8, 0));
        }
    }
}
