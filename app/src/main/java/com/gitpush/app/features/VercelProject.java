package com.gitpush.app.features;

import com.gitpush.app.ui.ProjectTools;
import com.gitpush.app.ui.Ui;
import com.gitpush.app.ui.VercelPro;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** v2.6.0 Project control center: every per-project tool in one filterable list (owner = project name, repo = project id). */
public final class VercelProject extends VercelFeatures.Base {
    private static final String[] CATS = {"Deploy", "Env", "Domains", "Monitor", "Settings", "Tools"};
    /** category index, key, title, subtitle */
    private static final String[][] ACTIONS = {
        {"0", "redeploy", "🔄  Redeploy production now", "Same code again, one tap"},
        {"0", "rollback", "⏪  Instant rollback", "Make an earlier production deployment live again"},
        {"0", "promote", "⬆  Promote a preview to production", "Pick any ready preview"},
        {"0", "branch", "🌿  Deploy a branch (pick from list)", "Branches come from the linked GitHub repo"},
        {"0", "commit", "🔖  Deploy a specific commit", "Pick branch, then commit"},
        {"0", "cancel", "⛔  Cancel all running builds", "Queued and building deployments"},
        {"0", "cleanup", "🧹  Clean up old deployments", "Keep newest N, delete the rest in the background"},
        {"1", "enveditor", "📝  Edit variables as .env text", "Diff preview before anything is saved"},
        {"1", "envcopy", "📤  Copy variables to another project", "Pick keys, readable values only"},
        {"1", "envcompare", "⇄  Compare keys with another project", "What is missing where"},
        {"1", "envpreset", "🔑  Add service keys (Supabase, Stripe…)", "12 presets, secrets stored sensitive"},
        {"1", "envsensitive", "🔒  Make secrets Sensitive", "Bulk convert secret-looking variables"},
        {"2", "domainpair", "🌐  Add domain + www in one step", "With the redirect you choose"},
        {"2", "domainredirect", "↪  Domain redirects", "Edit or clear 301/302/307/308"},
        {"2", "aliases", "🔗  Aliases of the live deployment", "Assign or remove custom aliases"},
        {"2", "links", "📋  Open / copy site URLs", "Production, previews, all hosts"},
        {"3", "stats", "📈  Deployment stats", "Success rate, build times, chart"},
        {"3", "branches", "🌿  Branch overview", "Deploys per branch and last state"},
        {"3", "uptime", "💓  Uptime check", "All domains, status and speed"},
        {"3", "monitor", "📡  Uptime monitor (background)", "Notifies when the site goes down or returns"},
        {"3", "errors", "🐞  Runtime error scan", "Groups recent function errors"},
        {"4", "rename", "✏  Rename project", ""},
        {"4", "framework", "🧩  Framework preset", ""},
        {"4", "functions", "⚡  Functions: region, timeout, fluid", "Applies to new deployments"},
        {"4", "toggles", "🎚  Project switches", "Fork protection, LFS, comments, fast lane…"},
        {"4", "ignore", "⏭  Ignored build step", "Skip builds you don't need"},
        {"4", "prodbranch", "🌱  Production branch", "Endpoint unverified"},
        {"4", "protect", "🛡  Protection center", "Authentication, password, bypass secret"},
        {"5", "endpoint", "🧪  Endpoint tester", "Request your live site: status, ms, headers"},
        {"5", "cron", "⏰  Run a cron job now", "Calls the cron path with your secret"},
        {"5", "backup", "💾  Backup settings", "Copy or commit to the linked repo"},
        {"5", "restore", "♻  Restore settings", "From a GitPush backup"},
        {"5", "clone", "🧬  Clone this project", "Settings + readable variables"},
        {"5", "card", "📋  Status card", "Paste-ready summary"},
        {"5", "dashboard", "🌐  Open dashboard section", "15 deep links"}};

    @Override public String title() { return "Control center"; }
    @Override public String blurb() { return "All project tools"; }
    @Override public String icon() { return "🧭"; }
    @Override public String[] filters() { String[] f = new String[CATS.length + 1]; f[0] = "All"; System.arraycopy(CATS, 0, f, 1, CATS.length); return f; }
    @Override public String empty() { return "Nothing here."; }

    @Override public List<Row> load() {
        List<Row> out = new ArrayList<>();
        for (String[] x : ACTIONS) {
            if (filter > 0 && Integer.parseInt(x[0]) != filter - 1) continue;
            try { out.add(new Row(x[2], x[3], CATS[Integer.parseInt(x[0])], new JSONObject().put("k", x[1]))); } catch (Exception ignored) { }
        }
        return out;
    }

    @Override public void onRow(final Row r) {
        final String k = s(r.j, "k"), pid = pid(), name = pname();
        if (k.equals("redeploy")) { Ui.confirm(a, "Redeploy production?", "Rebuilds the latest production deployment of " + name + ".", "Redeploy", () -> VercelPro.redeployLatest(a, pid, name, "production")); return; }
        if (k.equals("rollback")) { ProjectTools.rollback(a, pid, name); return; }
        if (k.equals("promote")) { ProjectTools.promotePreview(a, pid, name); return; }
        if (k.equals("cancel")) { ProjectTools.cancelBuilds(a, pid, name); return; }
        if (k.equals("cleanup")) { ProjectTools.cleanup(a, pid, name); return; }
        if (k.equals("enveditor")) { ProjectTools.envEditor(a, pid, name); return; }
        if (k.equals("envcopy")) { ProjectTools.envCopy(a, pid, name); return; }
        if (k.equals("envcompare")) { ProjectTools.envCompare(a, pid, name); return; }
        if (k.equals("envpreset")) { ProjectTools.envPresets(a, pid, name); return; }
        if (k.equals("envsensitive")) { ProjectTools.envToSensitive(a, pid, name); return; }
        if (k.equals("domainpair")) { ProjectTools.domainPair(a, pid, name); return; }
        if (k.equals("domainredirect")) { ProjectTools.domainRedirect(a, pid, name); return; }
        if (k.equals("aliases")) { ProjectTools.aliases(a, pid, name); return; }
        if (k.equals("links")) { ProjectTools.quickLinks(a, pid, name); return; }
        if (k.equals("stats")) { ProjectTools.stats(a, pid, name); return; }
        if (k.equals("branches")) { ProjectTools.branches(a, pid, name); return; }
        if (k.equals("uptime")) { ProjectTools.uptimeCheck(a, pid, name); return; }
        if (k.equals("monitor")) { ProjectTools.uptimeMonitor(a, pid, name); return; }
        if (k.equals("errors")) { ProjectTools.runtimeErrors(a, pid, name); return; }
        if (k.equals("endpoint")) { ProjectTools.endpointTester(a, pid, name, "/", null); return; }
        if (k.equals("dashboard")) { ProjectTools.dashboardMenu(a, name); return; }
        // the rest need the project JSON
        a.run(() -> v().project(pid), p -> {
            switch (k) {
                case "branch": ProjectTools.deployPick(a, p, false); break;
                case "commit": ProjectTools.deployPick(a, p, true); break;
                case "rename": ProjectTools.rename(a, p, null); break;
                case "framework": ProjectTools.frameworkPreset(a, p); break;
                case "functions": ProjectTools.functionSettings(a, p); break;
                case "toggles": ProjectTools.toggles(a, p); break;
                case "ignore": ProjectTools.ignoredStep(a, p); break;
                case "prodbranch": ProjectTools.productionBranch(a, p); break;
                case "protect": ProjectTools.protection(a, p); break;
                case "cron": ProjectTools.runCron(a, p); break;
                case "backup": ProjectTools.backup(a, p); break;
                case "restore": ProjectTools.restore(a, p); break;
                case "clone": ProjectTools.clone(a, p); break;
                case "card": ProjectTools.shareCard(a, p); break;
                default: break;
            }
        });
    }
}
