package com.gitpush.app;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.gitpush.app.data.AiClient;
import com.gitpush.app.data.GitHubApi;
import com.gitpush.app.data.Models.Asset;
import com.gitpush.app.data.Models.Branch;
import com.gitpush.app.data.Models.CommitInfo;
import com.gitpush.app.data.Models.Release;
import com.gitpush.app.ui.AiSettings;
import com.gitpush.app.ui.AssetActions;
import com.gitpush.app.ui.AssetUploader;
import com.gitpush.app.ui.BaseActivity;
import com.gitpush.app.ui.ProgressDlg;
import com.gitpush.app.ui.Ui;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Create or edit a release: tag, title, notes (template / GitHub auto-notes / AI), assets. */
public class ReleaseEditActivity extends BaseActivity {
    private static final int REQ_ASSETS = 601;
    private static Release editing;

    public static void open(Context c, String owner, String repo, Release existing) {
        editing = existing;
        c.startActivity(new Intent(c, ReleaseEditActivity.class).putExtra("owner", owner).putExtra("repo", repo));
    }

    private String owner, repo, target = "main";
    private GitHubApi api;
    private Release rel;
    private EditText tag, title, notes;
    private boolean draft, pre, moveHead, deleteOld, makeLatest;
    private EditText commitSha;
    private LinearLayout tagOpts;
    private LinearLayout flags, assetBox;
    private TextView targetBtn;
    private final List<Uri> assets = new ArrayList<>();
    private List<Branch> branches = new ArrayList<>();

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        owner = getIntent().getStringExtra("owner");
        repo = getIntent().getStringExtra("repo");
        api = st.api();
        rel = editing;
        buildScreen(rel == null ? "New release" : "Edit release", owner + "/" + repo, true);
        com.gitpush.app.data.Models.Repo r = st.findRepo(owner, repo);
        if (r != null) target = r.defaultBranch;
        if (rel != null) { draft = rel.draft; pre = rel.prerelease; if (rel.target != null && !rel.target.isEmpty()) target = rel.target; }

        ScrollView sv = new ScrollView(this);
        LinearLayout col = Ui.vbox(this);
        col.setPadding(Ui.dp(this, 16), Ui.dp(this, 4), Ui.dp(this, 16), Ui.dp(this, 28));
        sv.addView(col);
        body.addView(sv);

        LinearLayout c1 = Ui.card(this);
        c1.addView(Ui.text(this, "Release", 13, true, R.attr.gpPrimary));
        tag = Ui.input(this, "Tag (e.g. v1.0.0)", rel == null ? "" : rel.tag);
        tag.setSingleLine(true);
        c1.addView(tag, Ui.lp(this, Ui.MATCH, Ui.WRAP, 0, 8, 0, 0));
        if (rel != null) {
            // v2.1: the tag can now be changed – rename it, point it at another commit, or move it to the branch head
            tagOpts = Ui.vbox(this);
            c1.addView(tagOpts, Ui.lp(this, Ui.MATCH, Ui.WRAP, 0, 8, 0, 0));
            commitSha = Ui.input(this, "Tag at commit SHA (optional)", "");
            commitSha.setSingleLine(true);
            c1.addView(commitSha, Ui.lp(this, Ui.MATCH, Ui.WRAP, 0, 8, 0, 0));
            c1.addView(Ui.muted(this, "Change the tag name to rename it. A new name creates the tag at the commit SHA, or at the target branch head if the SHA is empty. \"Move tag\" force-moves an existing tag."), Ui.lp(this, Ui.MATCH, Ui.WRAP, 0, 6, 0, 0));
        }
        targetBtn = Ui.outlineButton(this, "", v -> pickTarget());
        c1.addView(targetBtn, Ui.lp(this, Ui.MATCH, Ui.WRAP, 0, 8, 0, 0));
        title = Ui.input(this, "Release title", rel == null ? "" : rel.name == null ? "" : rel.name);
        title.setSingleLine(true);
        c1.addView(title, Ui.lp(this, Ui.MATCH, Ui.WRAP, 0, 8, 0, 0));
        flags = Ui.hbox(this);
        c1.addView(flags, Ui.lp(this, Ui.MATCH, Ui.WRAP, 0, 10, 0, 0));
        col.addView(c1, Ui.lp(this, Ui.MATCH, Ui.WRAP, 0, 0, 0, 12));

        LinearLayout c2 = Ui.card(this);
        c2.addView(Ui.text(this, "Release notes (Markdown)", 13, true, R.attr.gpPrimary));
        notes = Ui.input(this, "Describe what's new…", rel == null || rel.body == null ? "" : rel.body);
        notes.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        notes.setMinLines(9); notes.setGravity(Gravity.TOP);
        c2.addView(notes, Ui.lp(this, Ui.MATCH, Ui.WRAP, 0, 8, 0, 0));
        LinearLayout tools = Ui.hbox(this);
        tools.addView(Ui.chip(this, "📝 Template", false, v -> template()), Ui.lp(this, Ui.WRAP, Ui.WRAP, 0, 0, 6, 0));
        tools.addView(Ui.chip(this, "⚡ Auto notes", false, v -> autoNotes()), Ui.lp(this, Ui.WRAP, Ui.WRAP, 0, 0, 6, 0));
        tools.addView(Ui.chip(this, "✨ AI notes", false, v -> aiNotes()));
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.addView(tools);
        c2.addView(hs, Ui.lp(this, Ui.MATCH, Ui.WRAP, 0, 10, 0, 0));
        col.addView(c2, Ui.lp(this, Ui.MATCH, Ui.WRAP, 0, 0, 0, 12));

        LinearLayout c3 = Ui.card(this);
        c3.addView(Ui.text(this, rel == null ? "Assets (APK, ZIP…)" : "Assets – edit, replace, delete", 13, true, R.attr.gpPrimary));
        assetBox = Ui.vbox(this);
        c3.addView(assetBox, Ui.lp(this, Ui.MATCH, Ui.WRAP, 0, 6, 0, 0));
        c3.addView(Ui.outlineButton(this, "＋ Add files", v -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), REQ_ASSETS)), Ui.lp(this, Ui.MATCH, Ui.WRAP, 0, 8, 0, 0));
        col.addView(c3, Ui.lp(this, Ui.MATCH, Ui.WRAP, 0, 0, 0, 16));

        col.addView(Ui.button(this, rel == null ? "🚀  Publish release" : "💾  Save changes", v -> save()));
        renderFlags(); renderAssets();
        async(() -> api.branches(owner, repo), list -> branches = list, null);
    }

    private void renderFlags() {
        flags.removeAllViews();
        targetBtn.setText("Target branch: " + target + "  ▾");
        flags.addView(Ui.chip(this, "Draft", draft, v -> { draft = !draft; renderFlags(); }), Ui.lp(this, Ui.WRAP, Ui.WRAP, 0, 0, 8, 0));
        flags.addView(Ui.chip(this, "Pre-release", pre, v -> { pre = !pre; renderFlags(); }), Ui.lp(this, Ui.WRAP, Ui.WRAP, 0, 0, 8, 0));
        flags.addView(Ui.chip(this, "Latest", makeLatest, v -> { makeLatest = !makeLatest; renderFlags(); }));
        if (tagOpts != null) {
            tagOpts.removeAllViews();
            LinearLayout row = Ui.hbox(this);
            row.addView(Ui.chip(this, "Move tag to branch head", moveHead, v -> { moveHead = !moveHead; renderFlags(); }), Ui.lp(this, Ui.WRAP, Ui.WRAP, 0, 0, 8, 0));
            row.addView(Ui.chip(this, "Delete old tag on rename", deleteOld, v -> { deleteOld = !deleteOld; renderFlags(); }));
            android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
            hs.setHorizontalScrollBarEnabled(false);
            hs.addView(row);
            tagOpts.addView(hs);
        }
    }

    private boolean selecting;
    private final java.util.Set<Long> picked = new java.util.HashSet<>();

    private void reloadAssets() {
        if (rel == null) return;
        async(() -> api.release(owner, repo, rel.id), r -> { rel.assets.clear(); rel.assets.addAll(r.assets); picked.clear(); renderAssets(); }, e -> Ui.toast(this, msg(e)));
    }

    private void renderAssets() {
        assetBox.removeAllViews();
        if (rel != null) {
            assetBox.addView(Ui.text(this, "On GitHub now (" + rel.assets.size() + ")", 12, true, R.attr.gpMuted), Ui.lp(this, Ui.MATCH, Ui.WRAP, 0, 2, 0, 4));
            if (rel.assets.isEmpty()) assetBox.addView(Ui.muted(this, "This release has no assets yet."));
            for (final Asset a : rel.assets) {
                LinearLayout r = Ui.hbox(this);
                r.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
                if (selecting) r.addView(Ui.text(this, picked.contains(a.id) ? "✔" : "☐", 16, true, R.attr.gpText), Ui.lp(this, Ui.WRAP, Ui.WRAP, 0, 0, 10, 0));
                r.addView(Ui.body(this, AssetActions.describe(a)), Ui.weight(1f));
                if (!selecting) r.addView(Ui.textButton(this, "Manage", R.attr.gpPrimary, v -> AssetActions.show(this, api, owner, repo, rel.id, a, this::reloadAssets)));
                r.setOnClickListener(v -> {
                    if (selecting) { if (!picked.remove(a.id)) picked.add(a.id); renderAssets(); }
                    else AssetActions.show(this, api, owner, repo, rel.id, a, this::reloadAssets);
                });
                assetBox.addView(r);
            }
            if (!rel.assets.isEmpty()) {
                LinearLayout bar = Ui.hbox(this);
                bar.addView(Ui.chip(this, selecting ? "Cancel selection" : "☑ Select several", selecting, v -> { selecting = !selecting; picked.clear(); renderAssets(); }), Ui.lp(this, Ui.WRAP, Ui.WRAP, 0, 6, 8, 0));
                if (selecting) bar.addView(Ui.chip(this, "🗑 Delete selected (" + picked.size() + ")", false, v -> {
                    java.util.List<Asset> del = new ArrayList<>();
                    for (Asset a : rel.assets) if (picked.contains(a.id)) del.add(a);
                    selecting = false;
                    AssetActions.deleteMany(this, api, owner, repo, del, this::reloadAssets);
                }), Ui.lp(this, Ui.WRAP, Ui.WRAP, 0, 6, 0, 0));
                assetBox.addView(bar);
            }
            assetBox.addView(Ui.text(this, "New files to upload", 12, true, R.attr.gpMuted), Ui.lp(this, Ui.MATCH, Ui.WRAP, 0, 12, 0, 4));
        }
        if (assets.isEmpty()) assetBox.addView(Ui.muted(this, "No new files selected."));
        for (int i = 0; i < assets.size(); i++) {
            final int idx = i;
            String name = com.gitpush.app.data.Stager.nameAndSize(this, assets.get(i))[0];
            LinearLayout r = Ui.hbox(this);
            r.addView(Ui.body(this, "⬆  " + name), Ui.weight(1f));
            r.addView(Ui.textButton(this, "✕", R.attr.gpError, v -> { assets.remove(idx); renderAssets(); }));
            assetBox.addView(r);
        }
    }

    private void pickTarget() {
        if (branches.isEmpty()) { Ui.toast(this, "Loading branches…"); return; }
        String[] n = new String[branches.size()];
        for (int i = 0; i < n.length; i++) n[i] = branches.get(i).name;
        Ui.pickList(this, "Target branch", n, i -> { target = branches.get(i).name; renderFlags(); });
    }

    private void template() {
        String t = tag.getText().toString().trim();
        notes.setText("## ✨ Highlights\n- \n\n## 🐞 Fixes\n- \n\n## 📲 Install\nDownload the APK from **Assets** below" + (t.isEmpty() ? "" : " (" + t + ")") + ".\n\n## ⚠️ Known issues\n- \n");
    }

    private void autoNotes() {
        final String t = tag.getText().toString().trim();
        if (t.isEmpty()) { Ui.toast(this, "Enter a tag first"); return; }
        final ProgressDlg dlg = new ProgressDlg(this, "Generating notes", "⚡", null);
        async(() -> {
            String prev = null;
            for (String x : api.tags(owner, repo)) if (!x.equals(t)) { prev = x; break; }
            return api.generateNotes(owner, repo, t, target, prev);
        }, r -> { dlg.close(); notes.setText(r[1]); if (title.getText().toString().trim().isEmpty() && !r[0].isEmpty()) title.setText(r[0]); },
                e -> { dlg.close(); Ui.toast(this, msg(e)); });
    }

    private void aiNotes() {
        if (!AiClient.configured(st.store)) { AiSettings.show(this, this::aiNotes); return; }
        final String t = tag.getText().toString().trim();
        final ProgressDlg dlg = new ProgressDlg(this, "AI is writing notes", "✨", null);
        dlg.set("Reading recent commits…", -1f);
        async(() -> {
            List<CommitInfo> commits = api.commits(owner, repo, target, 1, null);
            StringBuilder sb = new StringBuilder("Repository: " + owner + "/" + repo + "\nNew version tag: " + (t.isEmpty() ? "(not set)" : t) + "\n\nRecent commit messages (newest first):\n");
            for (CommitInfo c : commits) sb.append("- ").append(c.firstLine()).append('\n');
            return AiClient.stripFence(AiClient.complete(st.store,
                    "You write concise, friendly GitHub release notes in Markdown. Group changes under headings like Highlights, Improvements and Fixes using emojis sparingly. "
                            + "Only mention changes supported by the commit messages. Add a short Install section telling users to download the APK or file from Assets. Return only the Markdown.",
                    sb.toString(), 1500));
        }, text -> { dlg.close(); notes.setText(text); }, e -> { dlg.close(); Ui.toast(this, msg(e)); });
    }

    private void save() {
        final String t = tag.getText().toString().trim();
        if (t.isEmpty()) { Ui.toast(this, "Enter a tag name"); return; }
        if (t.contains(" ") || t.contains("..") || t.startsWith("/") || t.endsWith("/") || t.endsWith(".lock")) { Ui.toast(this, "That is not a valid git tag name"); return; }
        final String name = title.getText().toString().trim(), body = notes.getText().toString();
        final String sha = commitSha == null ? "" : commitSha.getText().toString().trim();
        final ProgressDlg dlg = new ProgressDlg(this, rel == null ? "Publishing release" : "Saving", "🏷", null);
        async(() -> {
            if (rel == null) return api.createRelease(owner, repo, t, target, name.isEmpty() ? t : name, body, draft, pre, false);
            final String oldTag = rel.tag;
            final boolean renamed = !t.equals(oldTag);
            // 1) make sure the (new) tag points where the user wants it
            if (!sha.isEmpty() || moveHead) {
                String at = sha;
                if (at.isEmpty()) {
                    com.gitpush.app.data.Models.RefResult rr = api.ref(owner, repo, target);
                    if (rr.kind != com.gitpush.app.data.Models.RefResult.FOUND) throw new com.gitpush.app.data.ApiException(404, "Branch " + target + " was not found");
                    at = rr.sha;
                }
                api.setTag(owner, repo, t, at);
            }
            JSONObject patch = new JSONObject().put("name", name).put("body", body).put("draft", draft).put("prerelease", pre).put("target_commitish", target);
            if (renamed) patch.put("tag_name", t);
            if (makeLatest && !draft && !pre) patch.put("make_latest", "true");
            com.gitpush.app.data.Models.Release out = api.updateRelease(owner, repo, rel.id, patch);
            // 2) optionally remove the old tag after a rename
            if (renamed && deleteOld) { try { api.deleteTag(owner, repo, oldTag); } catch (Exception ignored) { } }
            return out;
        }, r -> {
            dlg.close();
            Ui.toast(this, rel == null ? "Release created" : "Saved");
            if (assets.isEmpty()) finish();
            else AssetUploader.upload(this, api, owner, repo, r.id, assets, null);
            if (!assets.isEmpty()) finish();
        }, e -> { dlg.close(); Ui.toast(this, msg(e)); });
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (rel != null && AssetActions.onResult(this, api, owner, repo, rel.id, req, res, data, () -> app.main.postDelayed(this::reloadAssets, 4000))) return;
        if (req != REQ_ASSETS || res != RESULT_OK || data == null) return;
        if (data.getClipData() != null) for (int i = 0; i < data.getClipData().getItemCount(); i++) assets.add(data.getClipData().getItemAt(i).getUri());
        else if (data.getData() != null) assets.add(data.getData());
        renderAssets();
    }
}
