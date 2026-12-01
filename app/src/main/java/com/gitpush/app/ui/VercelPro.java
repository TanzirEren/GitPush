package com.gitpush.app.ui;

import android.app.Activity;

import com.gitpush.app.GitPushApp;
import com.gitpush.app.Transfers;
import com.gitpush.app.data.ApiException;
import com.gitpush.app.data.Models.Repo;
import com.gitpush.app.data.Store;
import com.gitpush.app.data.VercelApi;
import com.gitpush.app.util.VercelKit;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;

/** v2.5.0 Vercel tools: project overview + health, deployment inspector, compare, logs, git config, diagnostics. */
public final class VercelPro {
    private VercelPro() {}

    private static Store store() { return GitPushApp.get().state.store; }
    private static VercelApi vc() { return VercelApi.of(store()); }

    private static String s(JSONObject o, String k) { return o == null || o.isNull(k) ? "" : o.optString(k, ""); }
    private static JSONObject o(JSONObject o, String k) { JSONObject r = o == null ? null : o.optJSONObject(k); return r == null ? new JSONObject() : r; }
    public static String state(JSONObject d) { return s(d, "readyState").isEmpty() ? (s(d, "state").isEmpty() ? s(d, "status") : s(d, "state")) : s(d, "readyState"); }
    public static String depId(JSONObject d) { return s(d, "uid").isEmpty() ? s(d, "id") : s(d, "uid"); }

    // ------------------------------------------------------------------ project overview + health
    public static void overview(final Activity a, final JSONObject p) {
        Ui.toast(a, "Reading project…");
        Ui.async(() -> {
            VercelApi v = vc();
            String id = s(p, "id");
            JSONObject full = v.project(id);
            JSONArray deps = v.deployments(id, "", 10);
            JSONArray doms = new JSONArray();
            try { doms = v.domains(id); } catch (Exception ignored) { }
            int envCount = -1;
            try { envCount = v.envs(id).length(); } catch (Exception ignored) { }
            return new Object[]{full, deps, doms, envCount};
        }, r -> {
            JSONObject f = (JSONObject) r[0];
            JSONArray deps = (JSONArray) r[1], doms = (JSONArray) r[2];
            int envCount = (Integer) r[3];
            int failed = 0; boolean prodReady = false; JSONObject lastProd = null;
            for (int i = 0; i < deps.length(); i++) {
                JSONObject d = deps.optJSONObject(i);
                if (d == null) continue;
                if ("ERROR".equals(state(d))) failed++;
                if (lastProd == null && "production".equals(s(d, "target"))) { lastProd = d; prodReady = "READY".equals(state(d)); }
            }
            int unver = 0;
            for (int i = 0; i < doms.length(); i++) if (!doms.optJSONObject(i).optBoolean("verified")) unver++;
            JSONObject link = o(f, "link");
            JSONObject sso = f.optJSONObject("ssoProtection");
            boolean protectsProd = sso != null && "all".equals(sso.optString("deploymentType"));
            VercelKit.Health h = VercelKit.health(prodReady, failed, unver, f.optBoolean("paused"), !link.optString("repo").isEmpty(), protectsProd);
            StringBuilder sb = new StringBuilder();
            sb.append("Health: ").append(h.score).append("/100 – ").append(VercelKit.healthLabel(h.score)).append('\n');
            for (String n : h.notes) sb.append("  • ").append(n).append('\n');
            sb.append("\nFramework: ").append(s(f, "framework").isEmpty() ? "none" : s(f, "framework"));
            sb.append("\nNode.js: ").append(s(f, "nodeVersion")).append("   Region: ").append(s(f, "serverlessFunctionRegion").isEmpty() ? "default" : s(f, "serverlessFunctionRegion"));
            sb.append("\nGit: ").append(link.optString("repo").isEmpty() ? "not connected" : link.optString("org") + "/" + link.optString("repo") + " (prod branch " + (s(link, "productionBranch").isEmpty() ? "default" : s(link, "productionBranch")) + ")");
            sb.append("\nBuild: ").append(s(f, "buildCommand").isEmpty() ? "auto" : s(f, "buildCommand")).append("   Output: ").append(s(f, "outputDirectory").isEmpty() ? "auto" : s(f, "outputDirectory")).append("   Root: ").append(s(f, "rootDirectory").isEmpty() ? "/" : s(f, "rootDirectory"));
            sb.append("\nEnv variables: ").append(envCount < 0 ? "?" : String.valueOf(envCount)).append("   Domains: ").append(doms.length()).append(unver > 0 ? " (" + unver + " unverified)" : "");
            JSONObject crons = o(f, "crons");
            JSONArray cd = crons.optJSONArray("definitions");
            sb.append("\nCron jobs: ").append(cd == null ? 0 : cd.length());
            if (lastProd != null) sb.append("\n\nLatest production: ").append(VercelKit.stateLabel(state(lastProd))).append(" · ").append(Ui.ago(lastProd.optLong("created"))).append("\n").append(VercelKit.https(s(lastProd, "url")));
            sb.append("\n\nRecent deployments:");
            for (int i = 0; i < Math.min(deps.length(), 6); i++) {
                JSONObject d = deps.optJSONObject(i);
                String msg = s(o(d, "meta"), "githubCommitMessage");
                if (msg.contains("\n")) msg = msg.substring(0, msg.indexOf('\n'));
                sb.append("\n  ").append(VercelKit.stateLabel(state(d))).append(" · ").append("production".equals(s(d, "target")) ? "prod" : "preview").append(" · ").append(Ui.ago(d.optLong("created"))).append(msg.isEmpty() ? "" : " · " + (msg.length() > 40 ? msg.substring(0, 40) + "…" : msg));
            }
            LogViewer.text(a, s(p, "name") + " · overview", sb.toString());
        }, e -> Ui.toast(a, e.getMessage()));
    }

    // ------------------------------------------------------------------ deployment inspector / compare
    private static String facts(JSONObject d) {
        JSONObject meta = o(d, "meta"), creator = o(d, "creator");
        StringBuilder sb = new StringBuilder();
        sb.append("State: ").append(VercelKit.stateLabel(state(d))).append("   Target: ").append(s(d, "target").isEmpty() ? "preview" : s(d, "target"));
        sb.append("\nURL: ").append(VercelKit.https(s(d, "url")));
        long c = d.optLong("createdAt", d.optLong("created")), rd = d.optLong("ready", d.optLong("buildingAt") > 0 ? d.optLong("ready") : 0);
        sb.append("\nCreated: ").append(c > 0 ? Ui.ago(c) : "?");
        String bt = VercelKit.buildTime(d.optLong("buildingAt", c), rd);
        if (!bt.isEmpty()) sb.append("   Build time: ").append(bt);
        if (!s(meta, "githubCommitRef").isEmpty()) sb.append("\nBranch: ").append(s(meta, "githubCommitRef")).append("   Commit: ").append(s(meta, "githubCommitSha").length() > 7 ? s(meta, "githubCommitSha").substring(0, 7) : s(meta, "githubCommitSha"));
        if (!s(meta, "githubCommitMessage").isEmpty()) sb.append("\nMessage: ").append(s(meta, "githubCommitMessage").split("\n")[0]);
        if (!s(meta, "githubCommitAuthorLogin").isEmpty()) sb.append("\nAuthor: ").append(s(meta, "githubCommitAuthorLogin"));
        if (!s(creator, "username").isEmpty()) sb.append("\nCreated by: ").append(s(creator, "username"));
        JSONArray regions = d.optJSONArray("regions");
        if (regions != null && regions.length() > 0) sb.append("\nRegions: ").append(regions.toString().replace("\"", "").replace("[", "").replace("]", ""));
        JSONArray al = d.optJSONArray("alias");
        if (al != null && al.length() > 0) sb.append("\nAliases: ").append(al.toString().replace("\"", "").replace("\\/", "/").replace("[", "").replace("]", "").replace(",", ", "));
        JSONArray builds = d.optJSONArray("builds");
        if (builds != null && builds.length() > 0) sb.append("\nBuild outputs: ").append(builds.length());
        if (!s(d, "errorCode").isEmpty() || !s(d, "errorMessage").isEmpty()) sb.append("\nError: ").append(s(d, "errorCode")).append(' ').append(s(d, "errorMessage"));
        if (d.optBoolean("readySubstate", false)) sb.append("\nPromoted: yes");
        else if (!s(d, "readySubstate").isEmpty()) sb.append("\nSubstate: ").append(s(d, "readySubstate"));
        return sb.toString();
    }

    public static void details(final Activity a, final String id) {
        Ui.async(() -> vc().deployment(id), d -> LogViewer.text(a, "Deployment details", facts(d)), e -> Ui.toast(a, e.getMessage()));
    }

    /** Pick another deployment of the same project and show a side-by-side diff. */
    public static void compare(final Activity a, final String projectId, final String idA, final String labelA) {
        Ui.async(() -> vc().deployments(projectId, "", 30), arr -> {
            final List<String> ids = new ArrayList<>(), names = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject d = arr.optJSONObject(i);
                if (d == null || depId(d).equals(idA)) continue;
                String msg = s(o(d, "meta"), "githubCommitMessage");
                if (msg.contains("\n")) msg = msg.substring(0, msg.indexOf('\n'));
                ids.add(depId(d));
                names.add(VercelKit.stateLabel(state(d)) + " · " + Ui.ago(d.optLong("created")) + " · " + (msg.isEmpty() ? s(d, "url") : msg.length() > 36 ? msg.substring(0, 36) + "…" : msg));
            }
            if (ids.isEmpty()) { Ui.toast(a, "No other deployment to compare with"); return; }
            Ui.pickList(a, "Compare with…", names.toArray(new String[0]), i -> Ui.async(() -> new JSONObject[]{vc().deployment(idA), vc().deployment(ids.get(i))}, pair -> LogViewer.text(a, "Compare deployments", diff(pair[0], pair[1])), e -> Ui.toast(a, e.getMessage())));
        }, e -> Ui.toast(a, e.getMessage()));
    }

    private static void row(StringBuilder sb, String label, String x, String y) { sb.append(x.equals(y) ? "  = " : "  ≠ ").append(label).append(": ").append(x.equals(y) ? x : "\n        A: " + x + "\n        B: " + y).append('\n'); }

    static String diff(JSONObject a, JSONObject b) {
        StringBuilder sb = new StringBuilder("A = selected deployment, B = the one you compared with\n\n");
        JSONObject ma = o(a, "meta"), mb = o(b, "meta");
        row(sb, "State", VercelKit.stateLabel(state(a)), VercelKit.stateLabel(state(b)));
        row(sb, "Target", s(a, "target").isEmpty() ? "preview" : s(a, "target"), s(b, "target").isEmpty() ? "preview" : s(b, "target"));
        row(sb, "Branch", s(ma, "githubCommitRef"), s(mb, "githubCommitRef"));
        row(sb, "Commit", s(ma, "githubCommitSha").length() > 7 ? s(ma, "githubCommitSha").substring(0, 7) : s(ma, "githubCommitSha"), s(mb, "githubCommitSha").length() > 7 ? s(mb, "githubCommitSha").substring(0, 7) : s(mb, "githubCommitSha"));
        row(sb, "Message", s(ma, "githubCommitMessage").split("\n")[0], s(mb, "githubCommitMessage").split("\n")[0]);
        row(sb, "Build time", VercelKit.buildTime(a.optLong("buildingAt"), a.optLong("ready")), VercelKit.buildTime(b.optLong("buildingAt"), b.optLong("ready")));
        row(sb, "Regions", String.valueOf(a.optJSONArray("regions")), String.valueOf(b.optJSONArray("regions")));
        row(sb, "Framework", s(o(a, "projectSettings"), "framework"), s(o(b, "projectSettings"), "framework"));
        row(sb, "Node.js", s(o(a, "projectSettings"), "nodeVersion"), s(o(b, "projectSettings"), "nodeVersion"));
        row(sb, "Build command", s(o(a, "projectSettings"), "buildCommand"), s(o(b, "projectSettings"), "buildCommand"));
        row(sb, "Output dir", s(o(a, "projectSettings"), "outputDirectory"), s(o(b, "projectSettings"), "outputDirectory"));
        long ca = a.optLong("createdAt", a.optLong("created")), cb = b.optLong("createdAt", b.optLong("created"));
        sb.append("\n  Created: A ").append(Ui.ago(ca)).append(", B ").append(Ui.ago(cb)).append('\n');
        return sb.toString();
    }

    // ------------------------------------------------------------------ logs
    public static void buildLogs(final Activity a, final String id, final String title) {
        Ui.toast(a, "Loading build log…");
        Ui.async(() -> vc().buildLog(id), t -> LogViewer.show(a, "Build log · " + title, t, true), e -> Ui.toast(a, e.getMessage()));
    }

    public static void runtimeLogs(final Activity a, final String projectId, final String id, final String title) {
        Ui.toast(a, "Reading runtime logs (up to ~10 s)…");
        Ui.async(() -> vc().runtimeLogs(projectId, id), t -> LogViewer.show(a, "Runtime logs · " + title, t.isEmpty() ? "No runtime log lines yet. Logs appear after the deployment receives requests." : t, false), e -> Ui.toast(a, e.getMessage()));
    }

    // ------------------------------------------------------------------ env change => redeploy reminder
    public static void envChanged(final Activity a, final String projectId, final String projectName) {
        new GlassDialog(a).setTitle("Redeploy to apply?").setIcon("🔄")
                .setMessage("Environment variable changes only affect NEW deployments. The live deployment keeps using the old values until you redeploy.")
                .setPositiveButton("Redeploy production", (d, w) -> redeployLatest(a, projectId, projectName, "production")).setNegativeButton("Later", null).show();
    }

    public static void redeployLatest(final Activity a, final String projectId, final String projectName, final String target) {
        Ui.async(() -> {
            JSONArray arr = vc().deployments(projectId, target, 1);
            if (arr.length() == 0) throw new ApiException(404, "No " + target + " deployment to redeploy yet.");
            JSONObject d = arr.optJSONObject(0);
            return vc().redeploy(depId(d), projectName, target, false);
        }, d -> { Ui.toast(a, "Redeploying…"); VercelTools.watch(depId(d), projectName); }, e -> Ui.toast(a, e.getMessage()));
    }

    /** Notification when the next deployment of [projectId] finishes (background, see Transfers). */
    public static void watchNext(final String projectId, final String projectName) {
        final long since = System.currentTimeMillis() - 5000;
        Transfers.submit("Watch", "Next deploy · " + projectName, t -> {
            for (int i = 0; i < 360; i++) {
                t.check();
                JSONArray arr = vc().deployments(projectId, "", 3);
                for (int k = 0; k < arr.length(); k++) {
                    JSONObject d = arr.optJSONObject(k);
                    if (d == null || d.optLong("created") < since) continue;
                    String st = state(d);
                    t.note = VercelKit.stateLabel(st); t.progress(0, 0);
                    if (VercelKit.finished(st)) { t.note = "Deployment " + VercelKit.stateLabel(st).toLowerCase() + "\n" + VercelKit.https(s(d, "url")); return; }
                }
                Thread.sleep(6000);
            }
            t.note = "No new deployment finished within 36 minutes.";
        });
    }

    // ------------------------------------------------------------------ git configuration
    public static void gitConfig(final Activity a, final JSONObject p, final Runnable done) {
        final String id = s(p, "id");
        JSONObject link = o(p, "link");
        final boolean linked = !link.optString("repo").isEmpty();
        String[] items = {linked ? "🔗  Connected: " + link.optString("org") + "/" + link.optString("repo") + " (tap to disconnect)" : "🔗  Connect a GitHub repository…", "⚙  Git options (fork protection, LFS, system envs)", "🌐  Serverless function region", "⚙  Node.js version"};
        Ui.pickList(a, "Git & runtime", items, i -> {
            if (i == 0) {
                if (linked) Ui.confirm(a, "Disconnect Git?", "Pushes will no longer deploy. Existing deployments stay.", "Disconnect", () -> Ui.async(() -> { vc().unlinkRepo(id); return ""; }, x -> { Ui.toast(a, "Disconnected"); if (done != null) done.run(); }, e -> Ui.toast(a, e.getMessage())));
                else RepoPicker.pick(a, "Connect which repo?", r -> Ui.async(() -> { vc().linkRepo(id, r.fullName); return ""; }, x -> { Ui.toast(a, "Connected to " + r.fullName); if (done != null) done.run(); }, e -> Ui.toast(a, e.getMessage() + "\n\nInstall the Vercel GitHub App for this repo: github.com/apps/vercel")));
            } else if (i == 1) {
                Form.show(a, "Git options", "⚙", "Save", Form.list(Form.toggle("fp", "Fork protection (PRs from forks need approval)", p.optBoolean("gitForkProtection", true)), Form.toggle("lfs", "Git LFS", p.optBoolean("gitLFS")),
                        Form.toggle("env", "Expose system env vars (VERCEL_*)", p.optBoolean("autoExposeSystemEnvs", true)), Form.toggle("pub", "Public source (logs & source viewable)", p.optBoolean("publicSource"))), m -> Ui.async(() -> {
                    JSONObject patch = new JSONObject().put("gitForkProtection", "true".equals(m.get("fp"))).put("gitLFS", "true".equals(m.get("lfs"))).put("autoExposeSystemEnvs", "true".equals(m.get("env"))).put("publicSource", "true".equals(m.get("pub")));
                    vc().updateProject(id, patch);
                    return "";
                }, x -> { Ui.toast(a, "Saved"); if (done != null) done.run(); }, e -> Ui.toast(a, e.getMessage())));
            } else if (i == 2) {
                final String[] regions = {"iad1", "sfo1", "cle1", "pdx1", "fra1", "lhr1", "cdg1", "arn1", "dub1", "sin1", "bom1", "hnd1", "icn1", "syd1", "gru1", "hkg1"};
                Ui.pickList(a, "Function region (new deployments)", regions, k -> Ui.async(() -> { vc().updateProject(id, new JSONObject().put("serverlessFunctionRegion", regions[k])); return ""; }, x -> { Ui.toast(a, "Region " + regions[k] + " – redeploy to apply"); if (done != null) done.run(); }, e -> Ui.toast(a, e.getMessage())));
            } else {
                final String[] nodes = {"24.x", "22.x", "20.x", "18.x"};
                Ui.pickList(a, "Node.js version", nodes, k -> Ui.async(() -> { vc().updateProject(id, new JSONObject().put("nodeVersion", nodes[k])); return ""; }, x -> { Ui.toast(a, "Node " + nodes[k] + " – redeploy to apply"); if (done != null) done.run(); }, e -> Ui.toast(a, e.getMessage())));
            }
        });
    }

    // ------------------------------------------------------------------ domain diagnostics
    public static void domainDiagnostics(final Activity a, final String projectId, final String domain) {
        Ui.toast(a, "Checking " + domain + "…");
        Ui.async(() -> {
            StringBuilder sb = new StringBuilder();
            VercelApi v = vc();
            try {
                JSONObject pd = v.projectDomain(projectId, domain);
                sb.append("Verified: ").append(pd.optBoolean("verified") ? "yes ✔" : "NO ✘").append('\n');
                if (!s(pd, "redirect").isEmpty()) sb.append("Redirects to: ").append(s(pd, "redirect")).append('\n');
                JSONArray ver = pd.optJSONArray("verification");
                if (ver != null && ver.length() > 0) {
                    sb.append("\nAdd this DNS record to verify ownership:\n");
                    for (int i = 0; i < ver.length(); i++) { JSONObject x = ver.optJSONObject(i); sb.append("  ").append(s(x, "type")).append("  ").append(s(x, "domain")).append("  →  ").append(s(x, "value")).append('\n'); }
                }
            } catch (Exception e) { sb.append("Project domain: ").append(e.getMessage()).append('\n'); }
            try {
                JSONObject c = v.domainConfig(domain);
                sb.append("\nDNS: ").append(c.optBoolean("misconfigured") ? "NOT pointing at Vercel ✘" : "points at Vercel ✔").append('\n');
                sb.append("Managed by: ").append(s(c, "configuredBy").isEmpty() ? "–" : s(c, "configuredBy")).append('\n');
                JSONArray ips = c.optJSONArray("recommendedIPv4");
                if (ips != null && ips.length() > 0) { sb.append("Recommended A: "); for (int i = 0; i < ips.length(); i++) { JSONObject x = ips.optJSONObject(i); JSONArray vals = x == null ? null : x.optJSONArray("value"); if (vals != null) for (int k = 0; k < vals.length(); k++) sb.append(vals.optString(k)).append(' '); } sb.append('\n'); }
                if (!s(c, "recommendedCNAME").isEmpty()) sb.append("Recommended CNAME: ").append(c.optJSONArray("recommendedCNAME") != null ? c.optJSONArray("recommendedCNAME").toString().replace("\\/", "/") : s(c, "recommendedCNAME")).append('\n');
            } catch (Exception e) { sb.append("\nDNS config: ").append(e.getMessage()).append('\n'); }
            try {
                InetAddress[] ad = InetAddress.getAllByName(domain);
                sb.append("\nResolves on this phone to: ");
                for (InetAddress x : ad) sb.append(x.getHostAddress()).append(' ');
                sb.append('\n');
            } catch (Exception e) { sb.append("\nDoes not resolve on this phone yet (DNS not set or still propagating).\n"); }
            try {
                JSONObject info = v.domainInfo(VercelKit.apex(domain));
                JSONArray ns = info.optJSONArray("nameservers");
                sb.append("\nVercel-managed domain: ").append(info.length() == 0 ? "no" : "yes").append('\n');
                if (ns != null && ns.length() > 0) sb.append("Nameservers: ").append(ns.toString().replace("\"", "").replace("[", "").replace("]", "")).append('\n');
            } catch (Exception e) { sb.append("\nDNS records can only be edited here for domains whose nameservers are Vercel's. Otherwise edit them at your registrar / DNS host (").append(VercelKit.apex(domain)).append(").\n"); }
            return sb.toString();
        }, t -> LogViewer.text(a, "Diagnostics · " + domain, t), e -> Ui.toast(a, e.getMessage()));
    }

    // ------------------------------------------------------------------ API connection diagnostics
    public static void diagnostics(final Activity a) {
        Ui.toast(a, "Running checks…");
        Ui.async(() -> {
            VercelApi v = vc();
            StringBuilder sb = new StringBuilder();
            Store st = store();
            sb.append("Account: ").append(st.vercelActive() == null ? "none" : st.vercelActive().name).append("   Scope: ").append(st.vercelTeamName()).append("\n\n");
            String[][] probes = {{"Identity", "/v2/user"}, {"Teams", "/v2/teams?limit=1"}, {"Projects", "/v9/projects?limit=1"}, {"Deployments", "/v6/deployments?limit=1"}, {"Domains", "/v5/domains?limit=1"}, {"Webhooks", "/v1/webhooks"}, {"Edge Config", "/v1/edge-config"}, {"Activity", "/v3/events?limit=1"}};
            for (String[] p : probes) {
                try {
                    VercelApi.Raw r = v.raw("GET", p[1], null);
                    sb.append(r.code < 300 ? "✔ " : r.code == 403 ? "⛔ " : "✘ ").append(p[0]).append(" – ").append(r.code).append(" · ").append(r.ms).append(" ms");
                    if (r.code == 403) sb.append("  (token lacks access to this scope/feature or plan)");
                    else if (r.code == 401) sb.append("  (token invalid/expired)");
                    sb.append('\n');
                } catch (ApiException e) { sb.append("✘ ").append(p[0]).append(" – ").append(e.getMessage()).append('\n'); }
            }
            sb.append("\nRate limit: ").append(VercelApi.rateInfo.isEmpty() ? "no header seen" : VercelApi.rateInfo);
            sb.append("\n\nTips: a 403 on Teams/Webhooks usually means the token is scoped to one team – create a full-access token, or switch scope. Features marked ⛔ stay available through the Vercel dashboard.");
            return sb.toString();
        }, t -> LogViewer.text(a, "API diagnostics", t), e -> Ui.toast(a, e.getMessage()));
    }

    // ------------------------------------------------------------------ dashboard fallback
    /** Opens vercel.com/<scope>/<project>/<subpath> for features the API cannot do. */
    public static void dashboard(final Activity a, final String project, final String subpath) {
        Ui.async(() -> {
            String team = store().vercelTeam();
            if (team.isEmpty()) return s(vc().user(), "username");
            JSONArray ts = vc().teams();
            for (int i = 0; i < ts.length(); i++) if (team.equals(ts.optJSONObject(i).optString("id"))) return ts.optJSONObject(i).optString("slug");
            return "";
        }, slug -> Ui.openUrl(a, slug.isEmpty() ? "https://vercel.com/dashboard" : "https://vercel.com/" + slug + (project.isEmpty() ? "" : "/" + project + (subpath.isEmpty() ? "" : "/" + subpath))), e -> Ui.openUrl(a, "https://vercel.com/dashboard"));
    }
}
