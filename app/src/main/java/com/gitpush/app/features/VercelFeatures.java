package com.gitpush.app.features;

import com.gitpush.app.FeatureActivity;
import com.gitpush.app.data.AiClient;
import com.gitpush.app.data.CsAi;
import com.gitpush.app.data.VercelApi;
import com.gitpush.app.ui.AiSettings;
import com.gitpush.app.ui.Form;
import com.gitpush.app.ui.RepoPicker;
import com.gitpush.app.ui.Ui;
import com.gitpush.app.ui.VercelPro;
import com.gitpush.app.ui.VercelTools;
import com.gitpush.app.util.VercelKit;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Vercel control screens: projects, deployments, env vars, domains, deploy hooks, webhooks, Edge Config + GitHub deployments. */
public final class VercelFeatures {
    private VercelFeatures() {}

    static String iso(long ms) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US);
        f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        return f.format(new java.util.Date(ms));
    }

    abstract static class Base extends Feature {
        VercelApi v() { return VercelApi.of(a.st().store); }
        String pid() { return a.repo; }
        String pname() { return a.owner; }
        @Override public boolean needsRepo() { return false; }
        @Override public String subtitle() { return pname().isEmpty() ? "Vercel · " + a.st().store.vercelTeamName() : pname(); }
        @Override public String icon() { return "🚀"; }
    }

    // ============================================================================================ projects
    public static class Projects extends Base {
        @Override public String title() { return "Vercel"; }
        @Override public String blurb() { return "Projects, deployments, env vars, domains and more"; }
        @Override public boolean canAdd() { return true; }
        @Override public boolean hasMenu() { return true; }
        @Override public String empty() { return "No Vercel projects match. Tap ＋ to link a GitHub repo, or ⋯ → Deploy from phone."; }
        @Override public String[] filters() { return new String[]{"All", "Failed", "Paused", "No Git"}; }

        @Override public List<Row> load() throws Exception {
            if (!v().connected()) throw new Exception("Vercel is not connected yet.\nTap ⋯ → Connect Vercel and paste an access token (vercel.com/account/tokens).");
            JSONArray arr = v().projectsAll();
            List<Row> out = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject p = arr.optJSONObject(i);
                if (p == null) continue;
                JSONArray ld = p.optJSONArray("latestDeployments");
                JSONObject last = ld != null && ld.length() > 0 ? ld.optJSONObject(0) : null;
                String state = last == null ? "" : s(last, "readyState");
                JSONObject link = o(p, "link");
                if (filter == 1 && !"ERROR".equals(state)) continue;
                if (filter == 2 && !p.optBoolean("paused")) continue;
                if (filter == 3 && !link.optString("repo").isEmpty()) continue;
                JSONArray alias = last == null ? null : last.optJSONArray("alias");
                String site = alias != null && alias.length() > 0 ? alias.optString(0) : "";
                out.add(new Row(s(p, "name"), (s(p, "framework").isEmpty() ? "no framework" : s(p, "framework")) + (link.optString("repo").isEmpty() ? "" : "  ·  " + link.optString("org") + "/" + link.optString("repo"))
                        + (site.isEmpty() ? "" : "\n" + site) + (last == null ? "" : "  ·  " + Ui.ago(last.optLong("createdAt", last.optLong("created")))) + (p.optBoolean("paused") ? "\nPAUSED" : ""), state.isEmpty() ? "" : VercelKit.stateLabel(state), p));
            }
            return out;
        }

        @Override public void onAdd() { if (!v().connected()) { VercelTools.connect(a, a::reload); return; } RepoPicker.pick(a, "Link which repository?", r -> VercelTools.createProject(a, r, a::reload)); }

        @Override public void menu() {
            Ui.pickList(a, "Vercel", new String[]{"👤  Accounts (multiple tokens)", "⬆  Deploy from phone (ZIP / folder)", "🤖  Telegram bots", "🔔  Activity & notifications", "💻  API inspector", "🩺  API diagnostics", "👥  Switch team or scope", "🪝  Webhooks", "⚡  Edge Config", "🔗  Save VERCEL_TOKEN for Codespaces", "🌐  Open Vercel dashboard", "⛔  Disconnect active account"}, i -> {
                if (i == 0) FeatureActivity.open(a, "vaccounts", "", "");
                else if (i == 1) com.gitpush.app.VercelDeployActivity.open(a, "");
                else if (i == 2) FeatureActivity.open(a, "vtg", "", "");
                else if (i == 3) FeatureActivity.open(a, "vevents", "", "");
                else if (i == 4) FeatureActivity.open(a, "vapi", "", "");
                else if (i == 5) VercelPro.diagnostics(a);
                else if (i == 6) VercelTools.chooseTeam(a, a::reload);
                else if (i == 7) FeatureActivity.open(a, "vwebhooks", "", "");
                else if (i == 8) FeatureActivity.open(a, "vedge", "", "");
                else if (i == 9) VercelTools.tokenToCodespaces(a);
                else if (i == 10) VercelPro.dashboard(a, "", "");
                else VercelTools.disconnect(a, a::reload);
            });
        }

        @Override public void onRow(final Row r) {
            final JSONObject p = r.j;
            final String id = s(p, "id"), name = s(p, "name");
            final String[] items = {"🧭  Control center (35 tools)", "📊  Overview & health", "📜  Deployments", "🚀  Deploy a branch…", "⬆  Deploy files from phone…", "🔐  Environment variables", "🌐  Domains", "🔀  Routing, redirects & crons", "🛡  Firewall & attack mode", "🔔  Activity", "🔗  Git & runtime settings", "🪝  Deploy hooks", "⚙  Build settings", "🛡  Vercel Authentication (protect previews)", p.optBoolean("paused") ? "▶  Resume project" : "⏸  Pause project", "⚙  GitHub Actions workflow…", "🗑  Delete project"};
            Ui.pickList(a, name, items, i -> {
                String l = items[i];
                if (l.contains("Control center")) FeatureActivity.open(a, "vproject", name, id);
                else if (l.contains("Overview")) VercelPro.overview(a, p);
                else if (l.contains("Deployments")) FeatureActivity.open(a, "vdeploys", name, id);
                else if (l.contains("Deploy a branch")) deploy(p);
                else if (l.contains("Deploy files")) com.gitpush.app.VercelDeployActivity.open(a, name);
                else if (l.contains("Environment")) FeatureActivity.open(a, "venv", name, id);
                else if (l.contains("Domains")) FeatureActivity.open(a, "vdomains", name, id);
                else if (l.contains("Routing")) FeatureActivity.open(a, "vroute", name, id);
                else if (l.contains("Firewall")) FeatureActivity.open(a, "vfirewall", name, id);
                else if (l.contains("Activity")) FeatureActivity.open(a, "vevents", name, id);
                else if (l.contains("Git & runtime")) VercelPro.gitConfig(a, p, a::reload);
                else if (l.contains("Deploy hooks")) FeatureActivity.open(a, "vhooks", name, id);
                else if (l.contains("Build settings")) settings(p);
                else if (l.contains("Authentication")) protection(p);
                else if (l.contains("Resume") || l.contains("Pause")) a.act(() -> { v().pause(id, !p.optBoolean("paused")); return ""; }, p.optBoolean("paused") ? "Resumed" : "Paused");
                else if (l.contains("Actions workflow")) { JSONObject lk = o(p, "link"); com.gitpush.app.data.Models.Repo gr = a.st().findRepo(lk.optString("org"), lk.optString("repo")); if (gr == null) RepoPicker.pick(a, "Repository", x -> VercelTools.workflow(a, x)); else VercelTools.workflow(a, gr); }
                else Ui.confirmDanger(a, "Delete " + name + "?", "The project and ALL its deployments are removed from Vercel. The GitHub repo is untouched.", "Delete", () -> a.act(() -> { v().deleteProject(id); return ""; }, "Deleted"));
            });
        }

        private void deploy(final JSONObject p) {
            Form.show(a, "Deploy " + s(p, "name"), "🚀", "Deploy", Form.list(Form.text("b", "Git branch", "main").plain(), Form.choice("t", "Target", new String[]{"production", "preview"}, 0)), m -> VercelTools.deployBranch(a, p, m.get("b").trim(), m.get("t").equals("production")));
        }

        private void settings(final JSONObject p) {
            Form.show(a, "Build settings", "⚙", "Save", Form.list(Form.text("b", "Build command", s(p, "buildCommand")).plain(), Form.text("i", "Install command", s(p, "installCommand")).plain(),
                    Form.text("d", "Dev command", s(p, "devCommand")).plain(), Form.text("o", "Output directory", s(p, "outputDirectory")).plain(), Form.text("r", "Root directory", s(p, "rootDirectory")).plain(),
                    Form.choice("n", "Node.js", new String[]{"keep", "24.x", "22.x", "20.x", "18.x"}, 0)), m -> a.act(() -> {
                JSONObject patch = new JSONObject();
                String[][] map = {{"b", "buildCommand"}, {"i", "installCommand"}, {"d", "devCommand"}, {"o", "outputDirectory"}, {"r", "rootDirectory"}};
                for (String[] k : map) patch.put(k[1], m.get(k[0]).trim().isEmpty() ? JSONObject.NULL : m.get(k[0]).trim());
                if (!m.get("n").equals("keep")) patch.put("nodeVersion", m.get("n"));
                v().updateProject(s(p, "id"), patch);
                return "";
            }, "Settings saved"));
        }

        private void protection(final JSONObject p) {
            boolean on = !p.isNull("ssoProtection") && p.optJSONObject("ssoProtection") != null;
            Ui.confirm(a, "Vercel Authentication", on ? "Preview deployments currently require a Vercel login. Turn protection OFF?" : "Turn ON: preview deployment URLs require a Vercel login (production custom domains stay public).", on ? "Turn off" : "Turn on", () -> a.act(() -> {
                JSONObject patch = new JSONObject();
                patch.put("ssoProtection", on ? JSONObject.NULL : new JSONObject().put("deploymentType", "all_except_custom_domains"));
                v().updateProject(s(p, "id"), patch);
                return "";
            }, "Updated"));
        }
    }

    // ============================================================================================ deployments
    public static class Deploys extends Base {
        @Override public String title() { return "Deployments"; }
        @Override public String[] filters() { return new String[]{"All", "Production", "Preview"}; }
        @Override public boolean canAdd() { return true; }
        @Override public String empty() { return "No deployments."; }

        @Override public List<Row> load() throws Exception {
            JSONArray arr = v().deployments(pid(), filter == 1 ? "production" : filter == 2 ? "preview" : "", 50);
            List<Row> out = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject d = arr.optJSONObject(i);
                if (d == null) continue;
                JSONObject meta = o(d, "meta");
                String msg = s(meta, "githubCommitMessage");
                if (msg.contains("\n")) msg = msg.substring(0, msg.indexOf('\n'));
                String ref = s(meta, "githubCommitRef"), sha = s(meta, "githubCommitSha");
                String state = s(d, "state").isEmpty() ? s(d, "readyState") : s(d, "state");
                out.add(new Row(msg.isEmpty() ? s(d, "name") : msg, (ref.isEmpty() ? "" : ref + (sha.length() > 7 ? "@" + sha.substring(0, 7) : "") + "  ·  ") + (s(d, "target").isEmpty() ? "preview" : s(d, "target")) + "  ·  " + ago(iso(d.optLong("created"))) + "\n" + s(d, "url"), VercelKit.stateLabel(state), d));
            }
            return out;
        }

        @Override public void onAdd() { a.run(() -> v().project(pid()), p -> Form.show(a, "Deploy " + pname(), "🚀", "Deploy", Form.list(Form.text("b", "Git branch", "main").plain(), Form.choice("t", "Target", new String[]{"production", "preview"}, 0)), m -> VercelTools.deployBranch(a, p, m.get("b").trim(), m.get("t").equals("production")))); }

        @Override public void onRow(final Row r) {
            final JSONObject d = r.j;
            final String id = s(d, "uid").isEmpty() ? s(d, "id") : s(d, "uid"), url = VercelKit.https(s(d, "url")), state = s(d, "state").isEmpty() ? s(d, "readyState") : s(d, "state");
            final boolean prod = "production".equals(s(d, "target"));
            List<String> items = new ArrayList<>();
            items.add("📜  Build logs"); items.add("💻  Runtime logs"); items.add("ℹ  Details & inspector"); items.add("⇅  Compare with another deployment"); items.add("🌐  Open site"); items.add("📋  Copy URL"); items.add("🔄  Redeploy"); items.add("🧹  Redeploy without cache");
            if (!prod && "READY".equals(state)) items.add("⬆  Promote to production");
            if ("READY".equals(state)) items.add("⏪  Instant rollback to this");
            if (VercelKit.inProgress(state)) { items.add("⛔  Cancel build"); items.add("🔔  Notify me when done"); }
            if ("ERROR".equals(state)) items.add("✨  Explain failure with AI");
            items.add("🗑  Delete deployment");
            final String[] arr = items.toArray(new String[0]);
            Ui.pickList(a, r.title, arr, i -> {
                String l = arr[i];
                if (l.contains("Build logs")) VercelPro.buildLogs(a, id, r.title);
                else if (l.contains("Runtime logs")) VercelPro.runtimeLogs(a, pid(), id, r.title);
                else if (l.contains("Details")) VercelPro.details(a, id);
                else if (l.contains("Compare")) VercelPro.compare(a, pid(), id, r.title);
                else if (l.contains("Open site")) Ui.openUrl(a, url);
                else if (l.contains("Copy URL")) { Ui.copy(a, "url", url); Ui.toast(a, "Copied"); }
                else if (l.contains("without cache")) a.act(() -> { v().redeploy(id, pname(), prod ? "production" : "preview", true); return ""; }, "Redeploying without cache");
                else if (l.contains("Redeploy")) a.act(() -> { v().redeploy(id, pname(), prod ? "production" : "preview", false); return ""; }, "Redeploying");
                else if (l.contains("Promote")) a.act(() -> { v().promote(pid(), id); return ""; }, "Promoted to production");
                else if (l.contains("rollback")) Ui.confirm(a, "Instant rollback?", "Production will serve this deployment again.", "Rollback", () -> a.act(() -> { v().rollback(pid(), id); return ""; }, "Rolled back"));
                else if (l.contains("Cancel")) a.act(() -> { v().cancel(id); return ""; }, "Canceling");
                else if (l.contains("Notify")) { VercelTools.watch(id, pname()); Ui.toast(a, "You'll get a notification – see Transfers"); }
                else if (l.contains("Explain")) explain(id);
                else Ui.confirmDanger(a, "Delete deployment?", url, "Delete", () -> a.act(() -> { v().deleteDeployment(id); return ""; }, "Deleted"));
            });
        }

        private void logs(final String id, final String title) {
            Ui.toast(a, "Loading build log…");
            a.run(() -> v().buildLog(id), t -> showText("Build log", t.isEmpty() ? "No log lines yet." : t.length() > 30000 ? "…\n" + t.substring(t.length() - 30000) : t));
        }

        private void explain(final String id) {
            if (!AiClient.configured(a.st().store)) { AiSettings.show(a, () -> explain(id)); return; }
            Ui.toast(a, "Reading the log…");
            a.run(() -> CsAi.explain(a.st().store, v().buildLog(id), null), t -> showText("AI: why it failed", t));
        }
    }

    // ============================================================================================ env vars
    public static class Envs extends Base {
        @Override public String title() { return "Environment variables"; }
        @Override public boolean canAdd() { return true; }
        @Override public boolean hasMenu() { return true; }
        @Override public String empty() { return "No environment variables. Tap ＋ or ⋯ → Import."; }

        @Override public List<Row> load() throws Exception {
            JSONArray arr = v().envs(pid());
            List<Row> out = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject e = arr.optJSONObject(i);
                if (e == null) continue;
                out.add(new Row(s(e, "key"), VercelKit.targetLabel(e.optJSONArray("target")) + (s(e, "gitBranch").isEmpty() ? "" : "  ·  branch " + s(e, "gitBranch")) + (s(e, "comment").isEmpty() ? "" : "\n" + s(e, "comment")), s(e, "type"), e));
            }
            return out;
        }

        @Override public void onAdd() { form(null); }

        private void envAct(Ui.Task<?> task, String done) {
            a.async2(task, x -> { Ui.toast(a, done); a.reload(); VercelPro.envChanged(a, pid(), pname()); }, e -> Ui.toast(a, a.err(e)));
        }

        private void form(final JSONObject cur) {
            final boolean edit = cur != null;
            JSONArray t = edit ? cur.optJSONArray("target") : null;
            String tt = t == null ? "production,preview,development" : t.toString();
            Form.show(a, edit ? "Edit " + s(cur, "key") : "New variable", "🔐", "Save", Form.list(
                    Form.text("k", "Name", edit ? s(cur, "key") : "").plain(), Form.multi("v", edit ? "New value (blank = keep)" : "Value", ""),
                    Form.choice("ty", "Type", new String[]{"encrypted", "plain", "sensitive"}, edit && "plain".equals(s(cur, "type")) ? 1 : edit && "sensitive".equals(s(cur, "type")) ? 2 : 0),
                    Form.toggle("p", "Production", tt.contains("production")), Form.toggle("pr", "Preview", tt.contains("preview")), Form.toggle("d", "Development", tt.contains("development")),
                    Form.text("br", "Preview branch (optional)", edit ? s(cur, "gitBranch") : "").plain(), Form.text("c", "Comment (optional)", edit ? s(cur, "comment") : "").plain()), m -> {
                final String key = m.get("k").trim();
                if (!VercelKit.validEnvKey(key)) { Ui.toast(a, "Name must be letters, digits and _"); return; }
                if (!edit && m.get("v").isEmpty()) { Ui.toast(a, "Enter a value"); return; }
                envAct(() -> {
                    JSONArray tg = new JSONArray();
                    if ("true".equals(m.get("p"))) tg.put("production");
                    if ("true".equals(m.get("pr"))) tg.put("preview");
                    if ("true".equals(m.get("d"))) tg.put("development");
                    if (tg.length() == 0) throw new Exception("Pick at least one environment");
                    JSONObject b = new JSONObject().put("key", key).put("type", m.get("ty")).put("target", tg).put("comment", m.get("c"));
                    if (!m.get("v").isEmpty()) b.put("value", m.get("v"));
                    if (!m.get("br").trim().isEmpty() && "true".equals(m.get("pr")) && tg.length() == 1) b.put("gitBranch", m.get("br").trim());
                    if (edit) v().updateEnv(pid(), s(cur, "id"), b); else v().addEnv(pid(), b);
                    return "";
                }, "Saved");
            });
        }

        @Override public void menu() {
            Ui.pickList(a, "Variables", new String[]{"📥  Import .env (paste)", "📥  Import .env from a GitHub repo", "📤  Export / copy .env", "🔑  Copy to GitHub Actions secrets", "☁  Copy to Codespaces secrets", "⇅  Compare Production / Preview / Development", "🔎  Safety check (leaks, naming)", "🗑  Delete several…", "🔄  Redeploy production now"}, i -> {
                if (i == 0) VercelTools.importEnvText(a, pid(), a::reload);
                else if (i == 1) RepoPicker.pick(a, "Read .env from…", r -> VercelTools.importEnvFromRepo(a, r, pid(), pname()));
                else if (i == 2) VercelTools.exportEnv(a, pid(), pname());
                else if (i == 3 || i == 4) VercelTools.envToGithub(a, pid(), i == 4);
                else if (i == 5) a.run(() -> v().envs(pid()), arr -> {
                    java.util.Map<String, java.util.Set<String>> m = new java.util.LinkedHashMap<>();
                    for (int k = 0; k < arr.length(); k++) { JSONObject x = arr.optJSONObject(k); if (x == null) continue; java.util.Set<String> t = m.get(s(x, "key")); if (t == null) { t = new java.util.TreeSet<>(); m.put(s(x, "key"), t); } JSONArray tg = x.optJSONArray("target"); for (int q = 0; tg != null && q < tg.length(); q++) t.add(tg.optString(q)); }
                    List<String> gaps = VercelKit.envGaps(m);
                    StringBuilder sb = new StringBuilder();
                    sb.append(m.size()).append(" variable name(s).\n\n");
                    if (gaps.isEmpty()) sb.append("No gaps: every variable is set for the same environments.");
                    else { sb.append("Set in some environments but not others:\n\n"); for (String g : gaps) sb.append("• ").append(g).append('\n'); sb.append("\nThat is often intentional (e.g. a test key only in Preview) – double-check the ones your app needs everywhere."); }
                    showText("Environment comparison", sb.toString());
                });
                else if (i == 6) a.run(() -> v().envs(pid()), arr -> {
                    List<String> keys = new ArrayList<>();
                    for (int k = 0; k < arr.length(); k++) keys.add(s(arr.optJSONObject(k), "key"));
                    List<VercelKit.Check> cs = VercelKit.preflight(java.util.Collections.singletonList("package.json"), 1, 0, 0, keys, "", "", "");
                    StringBuilder sb = new StringBuilder();
                    for (VercelKit.Check c : cs) if (c.level != VercelKit.OK || c.text.contains("variable")) sb.append(c.icon()).append(' ').append(c.text).append("\n\n");
                    for (int k = 0; k < arr.length(); k++) { JSONObject x = arr.optJSONObject(k); if ("plain".equals(s(x, "type")) && VercelKit.looksSecret(s(x, "key"))) sb.append("⚠ ").append(s(x, "key")).append(" looks secret but is stored as plain text – edit it and choose type \"sensitive\" or \"encrypted\".\n\n"); }
                    showText("Safety check", sb.length() == 0 ? "No problems found." : sb.toString());
                });
                else if (i == 7) a.run(() -> v().envs(pid()), arr -> {
                    final String[] labels = new String[arr.length()], ids = new String[arr.length()];
                    for (int k = 0; k < labels.length; k++) { JSONObject x = arr.optJSONObject(k); labels[k] = s(x, "key") + "  (" + VercelKit.targetLabel(x.optJSONArray("target")) + ")"; ids[k] = s(x, "id"); }
                    com.gitpush.app.ui.MultiPick.show(a, "Delete variables", "Selected variables are removed from Vercel.", labels, new boolean[labels.length], "Delete", sel -> Ui.confirmDanger(a, "Delete selected?", "This cannot be undone.", "Delete", () -> envAct(() -> { int n = 0; for (int k = 0; k < sel.length; k++) if (sel[k]) { v().deleteEnv(pid(), ids[k]); n++; } return n; }, "Deleted")));
                });
                else VercelPro.redeployLatest(a, pid(), pname(), "production");
            });
        }

        @Override public void onRow(final Row r) {
            final JSONObject e = r.j;
            Ui.pickList(a, r.title, new String[]{"👁  Reveal value", "✏  Edit", "📋  Copy name", "🗑  Delete"}, i -> {
                if (i == 0) a.run(() -> v().envValue(pid(), s(e, "id")), j -> showText(r.title, "sensitive".equals(s(e, "type")) ? "Sensitive variables can't be read back." : s(j, "value").isEmpty() ? "(empty or not readable)" : s(j, "value")));
                else if (i == 1) form(e);
                else if (i == 2) { Ui.copy(a, "name", s(e, "key")); Ui.toast(a, "Copied"); }
                else Ui.confirmDanger(a, "Delete " + r.title + "?", "Removed from all selected environments. Live deployments keep the old value until you redeploy.", "Delete", () -> envAct(() -> { v().deleteEnv(pid(), s(e, "id")); return ""; }, "Deleted"));
            });
        }
    }

    // ============================================================================================ domains
    public static class Domains extends Base {
        @Override public String title() { return "Domains"; }
        @Override public boolean canAdd() { return true; }
        @Override public String empty() { return "No domains. Tap ＋ to add one."; }

        @Override public List<Row> load() throws Exception {
            JSONArray arr = v().domains(pid());
            List<Row> out = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject d = arr.optJSONObject(i);
                if (d == null) continue;
                out.add(new Row(s(d, "name"), (s(d, "redirect").isEmpty() ? "" : "redirects to " + s(d, "redirect") + "  ·  ") + (s(d, "gitBranch").isEmpty() ? "" : "branch " + s(d, "gitBranch")), d.optBoolean("verified") ? "Verified" : "Unverified", d));
            }
            return out;
        }

        @Override public void onAdd() {
            Form.show(a, "Add domain", "🌐", "Add", Form.list(Form.text("n", "Domain (example.com)", "").plain(), Form.text("r", "Redirect to (optional)", "").plain()), m -> {
                final String n = m.get("n").trim().toLowerCase();
                if (n.isEmpty()) return;
                a.run(() -> v().addDomain(pid(), n, m.get("r").trim()), j -> { Ui.toast(a, j.optBoolean("verified") ? "Added and verified" : "Added – set the DNS records, then Verify"); a.reload(); });
            });
        }

        @Override public void onRow(final Row r) {
            final String n = r.title;
            Ui.pickList(a, n, new String[]{"✔  Verify now", "🔎  DNS check", "🩺  Full diagnostics", "🌐  DNS records (Vercel DNS)…", "🌐  Open", "🗑  Remove"}, i -> {
                if (i == 0) a.run(() -> v().verifyDomain(pid(), n), j -> { Ui.toast(a, j.optBoolean("verified") ? "Verified" : "Not verified yet – check your DNS"); a.reload(); });
                else if (i == 1) a.run(() -> v().domainConfig(n), j -> showText("DNS for " + n, (j.optBoolean("misconfigured") ? "❌ DNS is not pointing at Vercel yet.\n\n" : "✅ DNS looks correct.\n\n") + "Config: " + s(j, "configuredBy") + "\nRecommended A: " + join(j.optJSONArray("recommendedIPv4"), "value") + "\nRecommended CNAME: " + s(j, "recommendedCNAME")));
                else if (i == 2) VercelPro.domainDiagnostics(a, pid(), n);
                else if (i == 3) Ui.prompt(a, "Domain whose DNS is on Vercel", "example.com", VercelKit.apex(n), d -> FeatureActivity.open(a, "vdns", d.trim(), d.trim()));
                else if (i == 4) Ui.openUrl(a, "https://" + n);
                else Ui.confirmDanger(a, "Remove " + n + "?", "It stops serving this project.", "Remove", () -> a.act(() -> { v().removeDomain(pid(), n); return ""; }, "Removed"));
            });
        }
    }

    // ============================================================================================ deploy hooks
    public static class Hooks extends Base {
        @Override public String title() { return "Deploy hooks"; }
        @Override public boolean canAdd() { return true; }
        @Override public String empty() { return "No deploy hooks. A hook is a secret URL that triggers a deployment."; }

        @Override public List<Row> load() throws Exception {
            JSONArray arr = o(v().project(pid()), "link").optJSONArray("deployHooks");
            if (arr == null) arr = new JSONArray();
            List<Row> out = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) { JSONObject h = arr.optJSONObject(i); if (h != null) out.add(new Row(s(h, "name"), "branch " + s(h, "ref") + "\n" + s(h, "url"), "", h)); }
            return out;
        }

        @Override public void onAdd() {
            Form.show(a, "New deploy hook", "🪝", "Create", Form.list(Form.text("n", "Name", "deploy").plain(), Form.text("r", "Git branch", "main").plain()), m -> a.act(() -> { v().createHook(pid(), m.get("n").trim(), m.get("r").trim()); return ""; }, "Hook created"));
        }

        @Override public void onRow(final Row r) {
            final String url = s(r.j, "url");
            Ui.pickList(a, r.title, new String[]{"📋  Copy URL", "▶  Trigger now", "🔑  Save as GitHub secret VERCEL_DEPLOY_HOOK", "🗑  Delete"}, i -> {
                if (i == 0) { Ui.copy(a, "hook", url); Ui.toast(a, "Copied"); }
                else if (i == 1) a.act(() -> { VercelApi.trigger(url); return ""; }, "Deployment triggered");
                else if (i == 2) VercelTools.hookToSecret(a, url);
                else a.act(() -> { v().deleteHook(pid(), s(r.j, "id")); return ""; }, "Deleted");
            });
        }
    }

    // ============================================================================================ webhooks
    public static class Webhooks extends Base {
        @Override public String title() { return "Vercel webhooks"; }
        @Override public boolean canAdd() { return true; }
        @Override public String empty() { return "No webhooks."; }

        @Override public List<Row> load() throws Exception {
            JSONArray arr = v().webhooks();
            List<Row> out = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) { JSONObject w = arr.optJSONObject(i); if (w != null) out.add(new Row(s(w, "url"), join(w.optJSONArray("events"), "x"), "", w)); }
            return out;
        }

        @Override public void onAdd() {
            Form.show(a, "New webhook", "🪝", "Create", Form.list(Form.text("u", "Receiver URL (https)", "https://").plain(), Form.multi("e", "Events (comma separated)", "deployment.succeeded,deployment.error")), m -> {
                final String u = m.get("u").trim();
                if (!u.startsWith("https://")) { Ui.toast(a, "The URL must start with https://"); return; }
                a.run(() -> v().createWebhook(u, list(m.get("e")), null), j -> { showText("Webhook created", "Signing secret (shown only once):\n" + s(j, "secret") + "\n\nEvents: " + VercelKit.joinEvents()); a.reload(); });
            });
        }

        @Override public void onRow(final Row r) {
            Ui.pickList(a, "Webhook", new String[]{"📋  Copy URL", "🗑  Delete"}, i -> {
                if (i == 0) { Ui.copy(a, "url", r.title); Ui.toast(a, "Copied"); }
                else Ui.confirmDanger(a, "Delete webhook?", r.title, "Delete", () -> a.act(() -> { v().deleteWebhook(s(r.j, "id")); return ""; }, "Deleted"));
            });
        }
    }

    // ============================================================================================ Edge Config
    public static class Edge extends Base {
        @Override public String title() { return "Edge Config"; }
        @Override public boolean canAdd() { return true; }
        @Override public String empty() { return "No Edge Config stores. Tap ＋ to create one."; }

        @Override public List<Row> load() throws Exception {
            JSONArray arr = v().edgeConfigs();
            List<Row> out = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) { JSONObject e = arr.optJSONObject(i); if (e != null) out.add(new Row(s(e, "slug"), e.optInt("itemCount") + " item(s)  ·  " + e.optLong("sizeInBytes") + " bytes", "", e)); }
            return out;
        }

        @Override public void onAdd() { Ui.prompt(a, "New Edge Config", "slug (letters, digits, _ -)", "", s -> a.act(() -> { v().createEdgeConfig(s.trim()); return ""; }, "Created")); }

        @Override public void onRow(final Row r) {
            Ui.pickList(a, r.title, new String[]{"🧩  Items", "🗑  Delete"}, i -> {
                if (i == 0) FeatureActivity.open(a, "vedgeitems", r.title, s(r.j, "id"));
                else Ui.confirmDanger(a, "Delete " + r.title + "?", "Projects reading it will break.", "Delete", () -> a.act(() -> { v().deleteEdgeConfig(s(r.j, "id")); return ""; }, "Deleted"));
            });
        }
    }

    public static class EdgeItems extends Base {
        @Override public String title() { return "Edge Config items"; }
        @Override public boolean canAdd() { return true; }
        @Override public String empty() { return "No items yet."; }

        @Override public List<Row> load() throws Exception {
            JSONArray arr = v().edgeItems(pid());
            List<Row> out = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) { JSONObject e = arr.optJSONObject(i); if (e != null) out.add(new Row(s(e, "key"), String.valueOf(e.opt("value")), "", e)); }
            return out;
        }

        private void upsert(String key, String init) {
            Form.show(a, "Item", "🧩", "Save", Form.list(Form.text("k", "Key", key).plain(), Form.multi("v", "Value (text, number, true/false or JSON)", init)), m -> a.act(() -> {
                String t = m.get("v").trim();
                Object val;
                try { val = t.startsWith("{") ? new JSONObject(t) : t.startsWith("[") ? new JSONArray(t) : t.equals("true") ? Boolean.TRUE : t.equals("false") ? Boolean.FALSE : t.matches("-?\\d+(\\.\\d+)?") ? (Object) Double.valueOf(t) : t; } catch (Exception e) { val = t; }
                v().edgeItem(pid(), "upsert", m.get("k").trim(), val);
                return "";
            }, "Saved"));
        }

        @Override public void onAdd() { upsert("", ""); }

        @Override public void onRow(final Row r) {
            Ui.pickList(a, r.title, new String[]{"✏  Edit", "🗑  Delete"}, i -> {
                if (i == 0) upsert(r.title, r.sub);
                else a.act(() -> { v().edgeItem(pid(), "delete", r.title, null); return ""; }, "Deleted");
            });
        }
    }

    // ============================================================================================ GitHub deployments
    public static class GhDeploys extends Feature {
        @Override public String title() { return "Deployments (GitHub)"; }
        @Override public String icon() { return "🚀"; }
        @Override public String blurb() { return "Vercel/Pages/Actions deployments recorded on GitHub"; }
        @Override public String empty() { return "No deployments recorded for this repository."; }

        @Override public List<Row> load() throws Exception {
            JSONArray arr = a.api.getArr(rp() + "/deployments?per_page=40");
            List<Row> out = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject d = arr.optJSONObject(i);
                if (d == null) continue;
                String state = "", url = "";
                if (i < 25) {
                    try {
                        JSONArray st = a.api.getArr(rp() + "/deployments/" + d.optLong("id") + "/statuses?per_page=1");
                        if (st.length() > 0) { state = s(st.optJSONObject(0), "state"); url = s(st.optJSONObject(0), "environment_url"); if (url.isEmpty()) url = s(st.optJSONObject(0), "target_url"); }
                    } catch (Exception ignored) { }
                }
                try { d.put("_url", url); d.put("_state", state); } catch (Exception ignored) { }
                String sha = s(d, "sha");
                out.add(new Row(s(d, "environment") + "  ·  " + s(d, "ref"), s(o(d, "creator"), "login") + (sha.length() > 7 ? "  ·  " + sha.substring(0, 7) : "") + "  ·  " + ago(s(d, "created_at")) + (url.isEmpty() ? "" : "\n" + url), state, d));
            }
            return out;
        }

        @Override public void onRow(final Row r) {
            final long id = r.j.optLong("id");
            final String url = s(r.j, "_url");
            Ui.pickList(a, r.title, new String[]{"🌐  Open deployment", "📋  Copy commit SHA", "⏹  Mark inactive", "🗑  Delete (inactive only)"}, i -> {
                if (i == 0) { if (url.isEmpty()) Ui.toast(a, "No URL recorded"); else Ui.openUrl(a, url); }
                else if (i == 1) { Ui.copy(a, "sha", s(r.j, "sha")); Ui.toast(a, "Copied"); }
                else if (i == 2) a.act(() -> a.api.send("POST", rp() + "/deployments/" + id + "/statuses", com.gitpush.app.data.GitHubApi.jo("state", "inactive")), "Marked inactive");
                else Ui.confirmDanger(a, "Delete deployment record?", r.title, "Delete", () -> a.act(() -> {
                    try { a.api.send("POST", rp() + "/deployments/" + id + "/statuses", com.gitpush.app.data.GitHubApi.jo("state", "inactive")); } catch (Exception ignored) { }
                    a.api.send("DELETE", rp() + "/deployments/" + id, null);
                    return "";
                }, "Deleted"));
            });
        }
    }
}
