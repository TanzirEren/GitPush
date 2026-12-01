package com.gitpush.app.ui;

import android.app.Activity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.gitpush.app.R;

/** Checkbox-style multi selection dialog (chips). */
public final class MultiPick {
    private MultiPick() {}

    public static void show(final Activity a, String title, String hint, final String[] labels, final boolean[] checked, String positive, final Ui.Cb<boolean[]> done) {
        final boolean[] sel = checked.clone();
        LinearLayout box = Ui.vbox(a);
        if (hint != null && !hint.isEmpty()) box.addView(Ui.muted(a, hint));
        LinearLayout tools = Ui.hbox(a);
        final TextView[] chips = new TextView[labels.length];
        tools.addView(Ui.chip(a, "All", false, v -> { for (int i = 0; i < sel.length; i++) { sel[i] = true; paint(a, chips[i], labels[i], true); } }), Ui.lp(a, Ui.WRAP, Ui.WRAP, 0, 6, 8, 0));
        tools.addView(Ui.chip(a, "None", false, v -> { for (int i = 0; i < sel.length; i++) { sel[i] = false; paint(a, chips[i], labels[i], false); } }), Ui.lp(a, Ui.WRAP, Ui.WRAP, 0, 6, 0, 0));
        box.addView(tools);
        for (int i = 0; i < labels.length; i++) {
            final int k = i;
            chips[i] = Ui.chip(a, "", sel[i], null);
            paint(a, chips[i], labels[i], sel[i]);
            chips[i].setOnClickListener(v -> { sel[k] = !sel[k]; paint(a, chips[k], labels[k], sel[k]); });
            box.addView(chips[i], Ui.lp(a, Ui.WRAP, Ui.WRAP, 0, 6, 0, 0));
        }
        ScrollView sv = new ScrollView(a);
        sv.addView(box);
        LinearLayout wrap = Ui.vbox(a);
        wrap.addView(sv, Ui.lp(Ui.MATCH, Ui.dp(a, 380)));
        new GlassDialog(a).setTitle(title).setView(wrap).setPositiveButton(positive, (d, w) -> done.on(sel)).setNegativeButton("Cancel", null).show();
    }

    private static void paint(Activity a, TextView c, String label, boolean on) {
        c.setText((on ? "✔ " : "☐ ") + label);
        c.setBackgroundResource(on ? R.drawable.bg_chip_on : R.drawable.bg_chip_off);
        c.setTextColor(Ui.color(a, on ? R.attr.gpOnPrimary : R.attr.gpText));
    }
}
