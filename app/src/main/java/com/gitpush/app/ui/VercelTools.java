package com.gitpush.app.ui;

import android.app.Activity;

import com.gitpush.app.FeatureActivity;
import com.gitpush.app.GitPushApp;
import com.gitpush.app.data.CodespacesApi;
import com.gitpush.app.data.GitHubApi;
import com.gitpush.app.data.Models.ContentItem;
import com.gitpush.app.data.Models.Repo;
import com.gitpush.app.data.SecretsPush;
import com.gitpush.app.data.Store;
import com.gitpush.app.data.VercelApi;
import com.gitpush.app.util.VercelKit;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** GitHub ↔ Vercel ↔ Codespaces glue: connect, link a repo, CI workflow, env sync, token and hook storage. */
public final class VercelTools {
    private VercelTools() {}

    private static Store store() { return GitPushApp.get().state.store; }
    private static VercelApi vc() { return VercelApi.of(store()); }
    private static GitHubApi gh() { return GitPushApp.get().state.api(); }

    // ------------------------------------------------------------------ connect / team / account
    /** Connect = add a Vercel account (several can be stored; the active one is used everywhere). */
    public static void connect(final Activity a, final Runnable done) { addAccount(a, done); }

    public static void addAccount(final Activity a, final Runnable done) {
        Form.show(a, "Add Vercel account", "🚀", "Connect", Form.list(Form.text("n", "Name (e.g. Personal, Client A)", "").plain(), Form.secret("t", "Vercel access token")), m -> {
            final String t = m.get("t").trim(), name = m.get("n").trim();
            if (t.isEmpty()) return;
            Ui.async(() -> new VercelApi(t, "").user(), u -> {
                String who = u.optString("username", u.optString("email"));
                store().vercelAdd(name.isEmpty() ? who : name, t);
                Ui.toast(a, "Connected as " + who);
                chooseTeam(a, done);
            }, e -> Ui.toast(a, e.getMessage() + "\n\nCreate a token at vercel.com/account/tokens (full account access, or scoped to the team you use)."));
        });
    }

    public static void chooseTeam(final Activity a, final Runnable done) {
        Ui.async(() -> vc().teams(), teams -> {
            if (teams.length() == 0) { if (done != null) done.run(); return; }
            final String[] names = new String[teams.length() + 1], ids = new String[teams.length() + 1];
            names[0] = "👤  Personal account"; ids[0] = "";
            for (int i = 0; i < teams.length(); i++) { JSONObject t = teams.optJSONObject(i); names[i + 1] = "👥  " + t.optString("name", t.optString("slug")); ids[i + 1] = t.optString("id"); }
            Ui.pickList(a, "Vercel scope", names, i -> { store().vercelTeam(ids[i], names[i].substring(4)); Ui.toast(a, "Using " + names[i].substring(4)); if (done != null) done.run(); });
        }, e -> { Ui.toast(a, e.getMessage()); if (done != null) done.run(); });
    }

    public static void account(final Activity a) {
        Ui.async(() -> vc().user(), u -> new GlassDialog(a).setTitle("Vercel account").setIcon("👤")
                .setMessage("User: " + u.optString("username") + "\nEmail: " + u.optString("email") + "\nName: " + u.optString("name") + "\nScope: " + store().vercelTeamName())
                .setPositiveButton("OK", null).show(), e -> Ui.toast(a, e.getMessage()));
    }

    public static void disconnect(Activity a, Runnable done) {
        Ui.confirm(a, "Disconnect this account?", "The active account's token is removed from this device (other accounts stay).", "Disconnect", () -> { store().vercelToken(""); if (done != null) done.run(); });
    }

    // ------------------------------------------------------------------ repo menu (Control center)
    public static void repoMenu(final Activity a, final String owner, final String repo) {
        if (!vc().connected()) { connect(a, () -> repoMenu(a, owner, repo)); return; }
        final Repo r = GitPushApp.get().state.findRepo(owner, repo);
        String[] items = {"🚀  Link this repo to a Vercel project", "⚙  GitHub Actions workflow for Vercel", "🔑  Save VERCEL_TOKEN for Codespaces", "📥  Import .env from this repo → Vercel", "📡  Deployments (GitHub)", "🌐  Open my Vercel projects"};
        Ui.pickList(a, "Vercel for " + repo, items, i -> {
            if (r == null && i < 4) { Ui.toast(a, "Open the Repos tab once so the repository is loaded"); return; }
            if (i == 0) createProject(a, r, null);
            else if (i == 1) workflow(a, r);
            else if (i == 2) tokenToCodespaces(a);
            else if (i == 3) pickProject(a, (id, name) -> importEnvFromRepo(a, r, id, name));
            else if (i == 4) FeatureActivity.open(a, "ghdeploys", owner, repo);
            else FeatureActivity.open(a, "vprojects", "", "");
        });
    }

    public interface ProjectCb { void on(String id, String name); }

    public static void pickProject(final Activity a, final ProjectCb cb) {
        Ui.async(() -> vc().projects(), arr -> {
            if (arr.length() == 0) { Ui.toast(a, "No Vercel projects yet"); return; }
            final String[] names = new String[arr.length()], ids = new String[arr.length()];
            for (int i = 0; i < names.length; i++) { JSONObject p = arr.optJSONObject(i); names[i] = "▲  " + p.optString("name"); ids[i] = p.optString("id"); }
            Ui.pickList(a, "Vercel project", names, i -> cb.on(ids[i], names[i].substring(3)));
        }, e -> Ui.toast(a, e.getMessage()));
    }

    // ------------------------------------------------------------------ create project from a GitHub repo
    public static void createProject(final Activity a, final Repo r, final Runnable done) {
        if (r == null) { RepoPicker.pick(a, "Link which repository?", x -> createProject(a, x, done)); return; }
        Form.show(a, "New Vercel project", "🚀", "Create", Form.list(Form.text("n", "Project name", VercelKit.projectSlug(r.name)).plain(),
                Form.choice("f", "Framework", VercelKit.FRAMEWORKS, 0), Form.text("root", "Root directory (optional)", "").plain(),
                Form.text("b", "Build command (optional)", "").plain(), Form.text("i", "Install command (optional)", "").plain(), Form.text("o", "Output directory (optional)", "").plain()), m -> {
            final String name = VercelKit.projectSlug(m.get("n"));
            if (name.isEmpty()) { Ui.toast(a, "Enter a project name"); return; }
            Ui.async(() -> {
                JSONObject b = new JSONObject().put("name", name).put("gitRepository", new JSONObject().put("type", "github").put("repo", r.fullName));
                if (!m.get("f").equals(VercelKit.FRAMEWORKS[0])) b.put("framework", m.get("f").equals("other") ? JSONObject.NULL : m.get("f"));
                if (!m.get("root").trim().isEmpty()) b.put("rootDirectory", m.get("root").trim());
                if (!m.get("b").trim().isEmpty()) b.put("buildCommand", m.get("b").trim());
                if (!m.get("i").trim().isEmpty()) b.put("installCommand", m.get("i").trim());
                if (!m.get("o").trim().isEmpty()) b.put("outputDirectory", m.get("o").trim());
                return vc().createProject(b);
            }, p -> {
                Ui.toast(a, "Project " + p.optString("name") + " created");
                if (done != null) done.run();
                new GlassDialog(a).setTitle("Deploy now?").setIcon("🚀").setMessage("Push to " + r.defaultBranch + " deploys automatically. Deploy " + r.defaultBranch + " to production right now?")
                        .setPositiveButton("Deploy", (d, w) -> deployBranch(a, p, r.defaultBranch, true)).setNegativeButton("Later", null).show();
            }, e -> Ui.toast(a, e.getMessage() + (e.getMessage() != null && e.getMessage().toLowerCase().contains("github") ? "\n\nInstall the Vercel GitHub App for this repo: github.com/apps/vercel" : "")));
        });
    }

    /** Starts a git-based deployment of [branch]. [project] is the project JSON (needs link.repoId). */
    public static void deployBranch(final Activity a, final JSONObject project, final String branch, final boolean prod) {
        final JSONObject link = project.optJSONObject("link");
        if (link == null || link.optString("repoId").isEmpty()) { Ui.toast(a, "This project is not connected to a GitHub repo."); return; }
        Ui.toast(a, "Starting deployment…");
        Ui.async(() -> {
            JSONObject b = new JSONObject().put("name", project.optString("name")).put("project", project.optString("id"))
                    .put("gitSource", new JSONObject().put("type", "github").put("ref", branch).put("repoId", link.optString("repoId")));
            if (prod) b.put("target", "production");
            return vc().createDeployment(b);
        }, d -> { Ui.toast(a, "Deployment " + VercelKit.stateLabel(d.optString("readyState", d.optString("status")))); watch(d.optString("id"), project.optString("name")); },
                e -> Ui.toast(a, e.getMessage()));
    }

    /** Background watcher: notifies when the deployment finishes. */
    public static void watch(final String deploymentId, final String projectName) {
        if (deploymentId == null || deploymentId.isEmpty()) return;
        com.gitpush.app.Transfers.submit("Watch", "Vercel · " + projectName, t -> {
            for (int i = 0; i < 360; i++) {
                t.check();
                JSONObject d = vc().deployment(deploymentId);
                String s = d.optString("readyState", d.optString("status"));
                t.note = VercelKit.stateLabel(s);
                t.progress(0, 0);
                if (VercelKit.finished(s)) { t.note = "Deployment " + VercelKit.stateLabel(s).toLowerCase() + (d.optString("url").isEmpty() ? "" : "\n" + VercelKit.https(d.optString("url"))); return; }
                Thread.sleep(5000);
            }
            t.note = "Still building after 30 minutes – stopped watching.";
        });
    }

    // ------------------------------------------------------------------ GitHub Actions workflow + secrets
    public static void workflow(final Activity a, final Repo r) {
        pickProject(a, (pid, pname) -> Ui.confirm(a, "Set up CI deploy?", "Adds .github/workflows/vercel.yml to " + r.fullName + " and stores VERCEL_TOKEN, VERCEL_ORG_ID and VERCEL_PROJECT_ID as encrypted Actions secrets. Preview for PRs, production on " + r.defaultBranch + ".", "Set up", () ->
                Ui.async(() -> {
                    Store s = store();
                    VercelApi v = vc();
                    String org = s.vercelTeam().isEmpty() ? v.user().optString("id") : s.vercelTeam();
                    Map<String, String> m = new LinkedHashMap<>();
                    m.put("VERCEL_TOKEN", s.vercelToken()); m.put("VERCEL_ORG_ID", org); m.put("VERCEL_PROJECT_ID", pid);
                    SecretsPush.push(gh(), r.owner, r.name, null, m);
                    String path = ".github/workflows/vercel.yml", sha = null;
                    try { sha = gh().file(r.owner, r.name, path, r.defaultBranch).sha; } catch (Exception ignored) { }
                    gh().putText(r.owner, r.name, path, "Add Vercel deploy workflow [skip ci]", r.defaultBranch, sha, VercelKit.workflow(r.defaultBranch));
                    return "ok";
                }, x -> Ui.toast(a, "Workflow committed and secrets saved"), e -> Ui.toast(a, e.getMessage()))));
    }

    /** Stores the Vercel token as a Codespaces secret so `vercel` works in the terminal. */
    public static void tokenToCodespaces(final Activity a) {
        final List<Repo> repos = GitPushApp.get().state.repos;
        if (repos.isEmpty()) { Ui.toast(a, "Open the Repos tab once so repositories are loaded"); return; }
        String[] labels = new String[repos.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = repos.get(i).fullName;
        MultiPick.show(a, "VERCEL_TOKEN in Codespaces", "Which repositories' codespaces may read the token? (sealed on your device, GitHub never shows it back)", labels, new boolean[labels.length], "Save", sel -> {
            final List<Long> ids = new ArrayList<>();
            for (int i = 0; i < sel.length; i++) if (sel[i]) ids.add(repos.get(i).id);
            final long[] arr = new long[ids.size()];
            for (int i = 0; i < arr.length; i++) arr[i] = ids.get(i);
            Ui.async(() -> { new CodespacesApi(gh()).putSecret("", "", "VERCEL_TOKEN", store().vercelToken(), arr); return "ok"; }, x -> Ui.toast(a, "VERCEL_TOKEN saved for " + arr.length + " repo(s)"), e -> Ui.toast(a, e.getMessage()));
        });
    }

    // ------------------------------------------------------------------ env sync
    public static void importEnvText(final Activity a, final String projectId, final Runnable done) {
        Form.show(a, "Import .env", "📥", "Next", Form.list(Form.multi("t", "Paste .env content", "")), m -> {
            Map<String, String> parsed = VercelKit.parseEnv(m.get("t"));
            if (parsed.isEmpty()) { Ui.toast(a, "No KEY=VALUE lines found"); return; }
            uploadEnv(a, projectId, parsed, done);
        });
    }

    public static void importEnvFromRepo(final Activity a, final Repo r, final String projectId, final String projectName) {
        Ui.async(() -> {
            List<ContentItem> items = gh().contents(r.owner, r.name, "", r.defaultBranch);
            List<String> names = new ArrayList<>();
            for (ContentItem c : items) if (!c.isDir && c.name.startsWith(".env")) names.add(c.name);
            return names;
        }, names -> {
            if (names.isEmpty()) { Ui.toast(a, "No .env* files in the repo root"); return; }
            final String[] arr = names.toArray(new String[0]);
            Ui.pickList(a, "Which file?", arr, i -> Ui.async(() -> new String(gh().file(r.owner, r.name, arr[i], r.defaultBranch).bytes, "UTF-8"), text -> {
                Map<String, String> parsed = VercelKit.parseEnv(text);
                if (parsed.isEmpty()) { Ui.toast(a, "No variables found in " + arr[i]); return; }
                uploadEnv(a, projectId, parsed, null);
            }, e -> Ui.toast(a, e.getMessage())));
        }, e -> Ui.toast(a, e.getMessage()));
    }

    private static void uploadEnv(final Activity a, final String projectId, final Map<String, String> parsed, final Runnable done) {
        final String[] keys = parsed.keySet().toArray(new String[0]);
        boolean[] all = new boolean[keys.length];
        java.util.Arrays.fill(all, true);
        MultiPick.show(a, "Variables to upload", "Values are stored encrypted on Vercel for Production, Preview and Development.", keys, all, "Upload", sel -> Ui.async(() -> {
            JSONArray body = new JSONArray();
            for (int i = 0; i < keys.length; i++) if (sel[i]) body.put(new JSONObject().put("key", keys[i]).put("value", parsed.get(keys[i])).put("type", "encrypted").put("target", new JSONArray().put("production").put("preview").put("development")));
            if (body.length() == 0) throw new Exception("Nothing selected");
            vc().addEnv(projectId, body);
            return body.length();
        }, n -> { Ui.toast(a, n + " variable(s) uploaded"); if (done != null) done.run(); }, e -> Ui.toast(a, e.getMessage())));
    }

    /** Readable (non-sensitive) variables as a name→value map. */
    public static Map<String, String> readableEnv(String projectId) throws Exception {
        Map<String, String> out = new LinkedHashMap<>();
        JSONArray envs = vc().envs(projectId);
        for (int i = 0; i < envs.length() && out.size() < 60; i++) {
            JSONObject e = envs.optJSONObject(i);
            String type = e.optString("type");
            if (type.equals("sensitive") || type.equals("system")) continue;
            try { JSONObject full = vc().envValue(projectId, e.optString("id")); String v = full.optString("value"); if (!v.isEmpty() && !out.containsKey(e.optString("key"))) out.put(e.optString("key"), v); } catch (Exception ignored) { }
        }
        return out;
    }

    public static void exportEnv(final Activity a, final String projectId, final String projectName) {
        Ui.toast(a, "Reading variables…");
        Ui.async(() -> readableEnv(projectId), m -> {
            if (m.isEmpty()) { Ui.toast(a, "No readable variables (sensitive ones can't be read back)"); return; }
            final String text = VercelKit.toEnv(m);
            new GlassDialog(a).setTitle(".env (" + m.size() + ")").setIcon("📤").setMessage("Sensitive variables are never readable, so they're left out.")
                    .setPositiveButton("Copy", (d, w) -> { Ui.copy(a, ".env", text); Ui.toast(a, "Copied"); })
                    .setNegativeButton("Save file", (d, w) -> Downloader.requestWrite(a, projectName + ".env", (os, cb) -> os.write(text.getBytes("UTF-8")))).show();
        }, e -> Ui.toast(a, e.getMessage()));
    }

    /** Copies readable Vercel variables into GitHub Actions secrets or Codespaces secrets of one repository. */
    public static void envToGithub(final Activity a, final String projectId, final boolean codespaces) {
        RepoPicker.pick(a, codespaces ? "Codespaces secrets of…" : "Actions secrets of…", r -> {
            Ui.toast(a, "Reading variables…");
            Ui.async(() -> readableEnv(projectId), m -> {
                if (m.isEmpty()) { Ui.toast(a, "No readable variables"); return; }
                final String[] keys = m.keySet().toArray(new String[0]);
                MultiPick.show(a, "Copy to " + r.fullName, "Values are sealed on your device before upload.", keys, new boolean[keys.length], "Copy", sel -> Ui.async(() -> {
                    Map<String, String> pick = new LinkedHashMap<>();
                    for (int i = 0; i < keys.length; i++) if (sel[i]) pick.put(keys[i], m.get(keys[i]));
                    if (pick.isEmpty()) throw new Exception("Nothing selected");
                    if (!codespaces) return SecretsPush.push(gh(), r.owner, r.name, null, pick);
                    CodespacesApi cs = new CodespacesApi(gh());
                    for (Map.Entry<String, String> en : pick.entrySet()) cs.putSecret(r.owner, r.name, en.getKey(), en.getValue(), null);
                    return pick.size();
                }, n -> Ui.toast(a, n + " secret(s) written to " + r.fullName), e -> Ui.toast(a, e.getMessage())));
            }, e -> Ui.toast(a, e.getMessage()));
        });
    }

    public static void hookToSecret(final Activity a, final String hookUrl) {
        RepoPicker.pick(a, "Save VERCEL_DEPLOY_HOOK in…", r -> Ui.async(() -> {
            Map<String, String> m = new LinkedHashMap<>();
            m.put("VERCEL_DEPLOY_HOOK", hookUrl);
            return SecretsPush.push(gh(), r.owner, r.name, null, m);
        }, n -> Ui.toast(a, "Saved as an Actions secret in " + r.fullName), e -> Ui.toast(a, e.getMessage())));
    }
}
