package com.gitpush.app;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.gitpush.app.data.Stager;
import com.gitpush.app.data.Stager.StagedFile;
import com.gitpush.app.data.VercelApi;
import com.gitpush.app.data.VercelDeployer;
import com.gitpush.app.ui.BaseActivity;
import com.gitpush.app.ui.Form;
import com.gitpush.app.ui.GlassDialog;
import com.gitpush.app.ui.Ui;
import com.gitpush.app.ui.VercelTools;
import com.gitpush.app.util.VercelKit;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Direct deployment without Git: pick a ZIP or folder → preflight (files + env vars) → upload → deploy, in the background. */
public class VercelDeployActivity extends BaseActivity {
    public static void open(Context c, String projectName) {
        c.startActivity(new Intent(c, VercelDeployActivity.class).putExtra("name", projectName == null ? "" : projectName));
    }

    private static final int REQ_ZIP = 301, REQ_FOLDER = 302;
    private final List<StagedFile> staged = new ArrayList<>();
    private final List<VercelDeployer.Env> envs = new ArrayList<>();
    private final List<StagedFile> envFiles = new ArrayList<>();
    private String prefix = "", sourceName = "";
    private int ignored = 0;
    private long bytes = 0;
    private List<StagedFile> upload = new ArrayList<>();
    private boolean prod = true;
    private String framework = VercelKit.FRAMEWORKS[0];
    private LinearLayout sourceBox, envBox, checkBox;
    private EditText nameEt, buildEt, installEt, outputEt, rootEt;
    private TextView fwBtnLabel;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        buildScreen("Deploy from phone", "ZIP or folder → Vercel, no Git needed", true);
        ScrollView sv = new ScrollView(this);
        LinearLayout col = Ui.vbox(this);
        col.setPadding(Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 16), Ui.dp(this, 28));
        sv.addView(col);
        body.addView(sv);

        // 1 --- source
        col.addView(Ui.section(this, "1 · Project files"));
        LinearLayout c1 = Ui.card(this);
        LinearLayout r = Ui.hbox(this);
        LinearLayout.LayoutParams l1 = Ui.lp(this, 0, Ui.WRAP, 0, 0, 5, 0), l2 = Ui.lp(this, 0, Ui.WRAP, 5, 0, 0, 0);
        l1.weight = 1f; l2.weight = 1f;
        r.addView(Ui.button(this, "🗜  Pick ZIP", v -> pick(REQ_ZIP)), l1);
        r.addView(Ui.outlineButton(this, "📁  Pick folder", v -> pick(REQ_FOLDER)), l2);
        c1.addView(r);
        sourceBox = Ui.vbox(this);
        sourceBox.addView(Ui.muted(this, "Pick the folder that contains package.json / index.html (the project root). node_modules, .git and .env files are never uploaded."));
        c1.addView(sourceBox, Ui.lp(this, Ui.MATCH, Ui.WRAP, 0, 10, 0, 0));
        col.addView(c1);

        // 2 --- project + settings
        col.addView(Ui.section(this, "2 · Project & build settings"));
        LinearLayout c2 = Ui.card(this);
        nameEt = Ui.input(this, "Project name (created if new)", getIntent().getStringExtra("name"));
        nameEt.setSingleLine(true);
        c2.addView(nameEt);
        c2.addView(Ui.outlineButton(this, "▲  Use an existing project…", v -> VercelTools.pickProject(this, (id, name) -> nameEt.setText(name))), Ui.lp(this, Ui.MATCH, Ui.WRAP, 0, 8, 0, 0));
        LinearLayout tg = Ui.hbox(this);
        final TextView[] chips = new TextView[2];
        chips[0] = Ui.chip(this, "Production", prod, null);
        chips[1] = Ui.chip(this, "Preview", !prod, null);
        for (int i = 0; i < 2; i++) {
            final int k = i;
            chips[i].setOnClickListener(v -> { prod = k == 0; chips[0].setBackgroundResource(prod ? R.drawable.bg_chip_on : R.drawable.bg_chip_off); chips[1].setBackgroundResource(prod ? R.drawable.bg_chip_off : R.drawable.bg_chip_on); chips[0].setTextColor(Ui.color(this, prod ? R.attr.gpOnPrimary : R.attr.gpText)); chips[1].setTextColor(Ui.color(this, prod ? R.attr.gpText : R.attr.gpOnPrimary)); });
            tg.addView(chips[i], Ui.lp(this, Ui.WRAP, Ui.WRAP, 0, 0, 8, 0));
        }
        c2.addView(tg, Ui.lp(this, Ui.MATCH, Ui.WRAP, 0, 10, 0, 0));
        fwBtnLabel = Ui.muted(this, "Framework: " + framework);
        c2.addView(Ui.outlineButton(this, "⚙  Framework…", v -> Ui.pickList(this, "Framework", VercelKit.FRAMEWORKS, i -> { framework = VercelKit.FRAMEWORKS[i]; fwBtnLabel.setText("Framework: " + framework); })), Ui.lp(this, Ui.MATCH, Ui.WRAP, 0, 8, 0, 0));
        c2.addView(fwBtnLabel, Ui.lp(this, Ui.MATCH, Ui.WRAP, 4, 4, 0, 0));
        buildEt = Ui.input(this, "Build command (optional)", ""); installEt = Ui.input(this, "Install command (optional)", ""); outputEt = Ui.input(this, "Output directory (optional)", ""); rootEt = Ui.input(this, "Root directory inside the upload (optional)", "");
        for (EditText e : new EditText[]{buildEt, installEt, outputEt, rootEt}) { e.setSingleLine(true); c2.addView(e, Ui.lp(this, Ui.MATCH, Ui.WRAP, 0, 8, 0, 0)); }
        col.addView(c2);

        // 3 --- env vars
        col.addView(Ui.section(this, "3 · Environment variables (preflight)"));
        LinearLayout c3 = Ui.card(this);
        c3.addView(Ui.muted(this, "Set per environment before deploying. Values are sent to Vercel encrypted; sensitive ones can never be read back. Existing deployments are not changed."));
        envBox = Ui.vbox(this);
        c3.addView(envBox, Ui.lp(this, Ui.MATCH, Ui.WRAP, 0, 8, 0, 0));
        LinearLayout er = Ui.hbox(this);
        LinearLayout.LayoutParams e1 = Ui.lp(this, 0, Ui.WRAP, 0, 0, 5, 0), e2 = Ui.lp(this, 0, Ui.WRAP, 5, 0, 0, 0);
        e1.weight = 1f; e2.weight = 1f;
        er.addView(Ui.outlineButton(this, "＋  Add variable", v -> addEnv()), e1);
        er.addView(Ui.outlineButton(this, "📥  Paste .env", v -> pasteEnv()), e2);
        c3.addView(er, Ui.lp(this, Ui.MATCH, Ui.WRAP, 0, 8, 0, 0));
        col.addView(c3);

        // 4 --- checks + deploy
        col.addView(Ui.section(this, "4 · Preflight & deploy"));
        LinearLayout c4 = Ui.card(this);
        checkBox = Ui.vbox(this);
        c4.addView(checkBox);
        c4.addView(Ui.outlineButton(this, "🔎  Run preflight checks", v -> runChecks(true)), Ui.lp(this, Ui.MATCH, Ui.WRAP, 0, 8, 0, 0));
        c4.addView(Ui.button(this, "🚀  Deploy", v -> deploy()), Ui.lp(this, Ui.MATCH, Ui.WRAP, 0, 8, 0, 0));
        c4.addView(Ui.muted(this, "Runs in the background (notification with Cancel). Direct deployments are not connected to Git – use \"Deploy hooks\" or link a repo for automatic deploys."), Ui.lp(this, Ui.MATCH, Ui.WRAP, 0, 8, 0, 0));
        col.addView(c4);
        renderEnvs();
    }

    private void pick(int req) {
        Intent i;
        if (req == REQ_FOLDER) i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        else i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/zip", "application/x-zip-compressed", "application/octet-stream"});
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(i, req);
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        final Uri u = data.getData();
        sourceBox.removeAllViews();
        sourceBox.addView(Ui.muted(this, req == REQ_ZIP ? "Extracting ZIP…" : "Reading folder…"));
        async(() -> req == REQ_ZIP ? Stager.extractZip(this, u) : Stager.folderFromTree(this, u), files -> {
            staged.clear(); staged.addAll(files);
            if (req == REQ_ZIP) { String[] ns = Stager.nameAndSize(this, u); sourceName = ns[0].replaceAll("(?i)\\.zip$", ""); }
            else sourceName = files.isEmpty() ? "" : files.get(0).path.split("/")[0];
            if (nameEt.getText().toString().trim().isEmpty()) nameEt.setText(VercelKit.projectSlug(sourceName));
            analyse();
        }, e -> { sourceBox.removeAllViews(); sourceBox.addView(Ui.muted(this, "Couldn't read: " + msg(e))); });
    }

    /** Applies ignore rules, strips the single top folder, separates .env files. */
    private void analyse() {
        List<String> all = new ArrayList<>();
        for (StagedFile f : staged) if (!VercelKit.ignoredPath(f.path)) all.add(f.path);
        prefix = VercelKit.commonRoot(all);
        upload = new ArrayList<>(); envFiles.clear(); ignored = 0; bytes = 0;
        for (StagedFile f : staged) {
            if (VercelKit.ignoredPath(f.path)) { ignored++; continue; }
            String rel = f.path.substring(prefix.length());
            if (VercelKit.isEnvFile(rel)) { envFiles.add(f); continue; }
            if (rel.endsWith("/.gitkeep") || rel.isEmpty()) continue;
            upload.add(f); bytes += f.size;
        }
        sourceBox.removeAllViews();
        sourceBox.addView(Ui.body(this, sourceName + "\n" + upload.size() + " files · " + VercelKit.human(bytes) + (prefix.isEmpty() ? "" : "\nTop folder \"" + prefix + "\" is stripped") + (ignored > 0 ? "\n" + ignored + " ignored (node_modules, .git, …)" : "")));
        if (!envFiles.isEmpty()) {
            sourceBox.addView(Ui.outlineButton(this, "📥  Import " + envFiles.size() + " .env file(s) found in the project", v -> importEnvFiles()), Ui.lp(this, Ui.MATCH, Ui.WRAP, 0, 8, 0, 0));
        }
        runChecks(false);
    }

    private List<String> paths() {
        List<String> p = new ArrayList<>();
        for (StagedFile f : upload) p.add(f.path.substring(prefix.length()));
        return p;
    }

    private List<String> envKeys() { List<String> k = new ArrayList<>(); for (VercelDeployer.Env e : envs) k.add(e.key); return k; }

    private List<VercelKit.Check> checks() {
        return VercelKit.preflight(paths(), bytes, ignored, envFiles.size(), envKeys(), framework, buildEt.getText().toString().trim(), outputEt.getText().toString().trim());
    }

    private void runChecks(boolean toast) {
        checkBox.removeAllViews();
        if (staged.isEmpty()) { checkBox.addView(Ui.muted(this, "Pick a ZIP or folder first.")); return; }
        for (VercelKit.Check c : checks()) {
            TextView t = Ui.text(this, c.icon() + "  " + c.text, 13, c.level == VercelKit.FAIL, c.level == VercelKit.OK ? R.attr.gpText : R.attr.gpMuted);
            checkBox.addView(t, Ui.lp(this, Ui.MATCH, Ui.WRAP, 0, 3, 0, 3));
        }
    }

    // ---------------------------------------------------------------- env vars
    private void renderEnvs() {
        envBox.removeAllViews();
        if (envs.isEmpty()) envBox.addView(Ui.muted(this, "No variables yet."));
        for (final VercelDeployer.Env e : envs) {
            LinearLayout row = Ui.hbox(this);
            TextView t = Ui.body(this, e.key + "  ·  " + VercelKit.joinStr(e.targets).replace("production", "prod").replace("development", "dev") + "  ·  " + e.type);
            row.addView(t, Ui.weight(1f));
            row.addView(Ui.textButton(this, "Remove", R.attr.gpMuted, v -> { envs.remove(e); renderEnvs(); runChecks(false); }));
            envBox.addView(row);
        }
    }

    private void addEnv() {
        Form.show(this, "Environment variable", "🔐", "Add", Form.list(Form.text("k", "Name", "").plain(), Form.multi("v", "Value", ""), Form.choice("t", "Type", new String[]{"encrypted", "sensitive", "plain"}, 0),
                Form.toggle("p", "Production", true), Form.toggle("pr", "Preview", true), Form.toggle("d", "Development", true)), m -> {
            String key = m.get("k").trim();
            if (!VercelKit.validEnvKey(key)) { Ui.toast(this, "Name must be letters, digits and _"); return; }
            List<String> tg = new ArrayList<>();
            if ("true".equals(m.get("p"))) tg.add("production");
            if ("true".equals(m.get("pr"))) tg.add("preview");
            if ("true".equals(m.get("d"))) tg.add("development");
            if (tg.isEmpty()) { Ui.toast(this, "Pick at least one environment"); return; }
            setEnv(key, m.get("v"), m.get("t"), tg);
            renderEnvs(); runChecks(false);
        });
    }

    private void setEnv(String key, String value, String type, List<String> targets) {
        for (int i = envs.size() - 1; i >= 0; i--) if (envs.get(i).key.equals(key)) envs.remove(i);
        envs.add(new VercelDeployer.Env(key, value, type, targets));
    }

    private void pasteEnv() {
        Form.show(this, "Paste .env", "📥", "Add", Form.list(Form.multi("t", "KEY=VALUE per line", ""), Form.choice("ty", "Store as", new String[]{"encrypted", "sensitive", "plain"}, 0)), m -> addParsed(VercelKit.parseEnv(m.get("t")), m.get("ty")));
    }

    private void addParsed(Map<String, String> parsed, String type) {
        if (parsed.isEmpty()) { Ui.toast(this, "No KEY=VALUE lines found"); return; }
        for (Map.Entry<String, String> en : parsed.entrySet()) {
            List<String> all = new ArrayList<>();
            all.add("production"); all.add("preview"); all.add("development");
            setEnv(en.getKey(), en.getValue(), type, all);
        }
        renderEnvs(); runChecks(false);
        Ui.toast(this, parsed.size() + " variable(s) added");
    }

    private void importEnvFiles() {
        final String[] names = new String[envFiles.size()];
        for (int i = 0; i < names.length; i++) names[i] = envFiles.get(i).path.substring(prefix.length());
        Ui.pickList(this, "Import which file?", names, i -> async(() -> {
            try (java.io.InputStream in = envFiles.get(i).open(getApplicationContext())) {
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[8192]; int n;
                while ((n = in.read(buf)) >= 0) bo.write(buf, 0, n);
                return new String(bo.toByteArray(), "UTF-8");
            }
        }, text -> addParsed(VercelKit.parseEnv(text), "encrypted"), e -> Ui.toast(this, msg(e))));
    }

    // ---------------------------------------------------------------- deploy
    private void deploy() {
        final String name = VercelKit.projectSlug(nameEt.getText().toString());
        if (name.isEmpty()) { Ui.toast(this, "Enter a project name"); return; }
        if (staged.isEmpty()) { Ui.toast(this, "Pick a ZIP or folder first"); return; }
        if (!VercelApi.of(st.store).connected()) { VercelTools.connect(this, null); return; }
        final List<VercelKit.Check> cs = checks();
        runChecks(false);
        if (VercelKit.hasFail(cs)) { Ui.toast(this, "Fix the ✘ items first"); return; }
        int warns = 0;
        for (VercelKit.Check c : cs) if (c.level == VercelKit.WARN) warns++;
        String msg = upload.size() + " files (" + VercelKit.human(bytes) + ") → \"" + name + "\" as " + (prod ? "production" : "preview") + "\nScope: " + st.store.vercelTeamName() + (envs.isEmpty() ? "" : "\n" + envs.size() + " env var(s) will be saved first") + (warns > 0 ? "\n\n" + warns + " warning(s) – see the checks above." : "");
        new GlassDialog(this).setTitle("Deploy now?").setIcon("🚀").setMessage(msg).setPositiveButton("Deploy", (d, w) -> start(name)).setNegativeButton("Cancel", null).show();
    }

    private void start(final String name) {
        final VercelDeployer.Spec sp = new VercelDeployer.Spec();
        sp.name = name; sp.target = prod ? "production" : "preview"; sp.framework = framework.equals(VercelKit.FRAMEWORKS[0]) ? "" : framework;
        sp.build = buildEt.getText().toString().trim(); sp.install = installEt.getText().toString().trim(); sp.output = outputEt.getText().toString().trim(); sp.root = rootEt.getText().toString().trim();
        sp.envs.addAll(envs);
        final Context ctx = getApplicationContext();
        for (final StagedFile f : upload) sp.files.add(new VercelDeployer.Item(f.path.substring(prefix.length()), f.size, () -> f.open(ctx)));
        final VercelApi api = VercelApi.of(st.store);
        Transfers.submit("Deploy", "Vercel · " + name, t -> VercelDeployer.deploy(t, api, sp));
        Ui.toast(this, "Deploying in the background");
        startActivity(new Intent(this, TransfersActivity.class));
    }
}
