package com.gitpush.app.ui;

import android.app.Activity;
import android.content.Intent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.gitpush.app.GitPushApp;
import com.gitpush.app.R;
import com.gitpush.app.Notifier;
import com.gitpush.app.Transfers;
import com.gitpush.app.data.ApiException;
import com.gitpush.app.data.GitHubApi;
import com.gitpush.app.data.Models;
import com.gitpush.app.data.VercelApi;
import com.gitpush.app.util.ProKit;
import com.gitpush.app.util.VercelKit;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** v2.6.0 per-project Vercel tools (deploy control, env tools, domains, uptime, settings, protection, backup…). All network work runs in the background. */
public final class ProjectTools {
    private ProjectTools() {}

    private static VercelApi vc() { return VercelApi.of(GitPushApp.get().state.store); }
    private static GitHubApi gh() { return GitPushApp.get().state.api(); }
    private static String s(JSONObject o, String k) { return o == null || o.isNull(k) ? "" : o.optString(k, ""); }
    private static JSONObject o(JSONObject o, String k) { JSONObject r = o == null ? null : o.optJSONObject(k); return r == null ? new JSONObject() : r; }
    private static <T> void run(Activity a, Ui.Task<T> t, Ui.Cb<T> ok) { Ui.async(t, ok, e -> Ui.toast(a, e.getMessage() == null ? "Failed" : e.getMessage())); }
    private static String id(JSONObject d) { return VercelPro.depId(d); }
    private static long created(JSONObject d) { return d.optLong("created", d.optLong("createdAt")); }

    private static String label(JSONObject d) {
        JSONObject m = o(d, "meta");
        String msg = s(m, "githubCommitMessage");
        if (msg.contains("\n")) msg = msg.substring(0, msg.indexOf('\n'));
        if (msg.length() > 48) msg = msg.substring(0, 48) + "…";
        String ref = s(m, "githubCommitRef");
        return (msg.isEmpty() ? s(d, "url") : msg) + "\n" + (ref.isEmpty() ? "" : ref + "  ·  ") + Ui.ago(created(d));
    }

    private static List<ProKit.Dep> deps(JSONArray arr, String currentId) {
        List<ProKit.Dep> out = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject d = arr.optJSONObject(i);
            if (d == null) continue;
            ProKit.Dep x = new ProKit.Dep(id(d), s(d, "target").isEmpty() ? "preview" : s(d, "target"), VercelPro.state(d), created(d), id(d).equals(currentId));
            x.ready = d.optLong("ready", d.optLong("buildingAt") > 0 && "READY".equals(x.state) ? d.optLong("ready") : 0);
            x.branch = s(o(d, "meta"), "githubCommitRef");
            out.add(x);
        }
        return out;
    }

    /** Newest READY production deployment id ("" if none). */
    private static String liveId(JSONArray prod) {
        for (int i = 0; i < prod.length(); i++) if ("READY".equals(VercelPro.state(prod.optJSONObject(i)))) return id(prod.optJSONObject(i));
        return "";
    }

    /** All hosts that serve the project: custom domains, aliases of the live deployment and name.vercel.app. */
    static List<String> hosts(String pid, String name) throws Exception {
        Set<String> out = new LinkedHashSet<>();
        JSONArray prod = vc().deployments(pid, "production", 5);
        String live = liveId(prod);
        if (!live.isEmpty()) { JSONArray al = vc().aliases(live); for (int i = 0; i < al.length(); i++) out.add(s(al.optJSONObject(i), "alias")); }
        try { JSONArray dm = vc().domains(pid); for (int i = 0; i < dm.length(); i++) out.add(s(dm.optJSONObject(i), "name")); } catch (Exception ignored) { }
        if (out.isEmpty() && prod.length() > 0) out.add(s(prod.optJSONObject(0), "url"));
        out.remove("");
        return new ArrayList<>(out);
    }

    private static String bestHost(String pid, String name) throws Exception {
        List<String> h = hosts(pid, name);
        if (h.isEmpty()) throw new ApiException(404, "This project has no production deployment yet.");
        return VercelKit.bestHost(h, name, h.get(0));
    }

    // ================================================================= deploy control
    /** 1 · Instant rollback: pick an earlier READY production deployment and make it live again. */
    public static void rollback(final Activity a, final String pid, final String name) {
        run(a, () -> vc().deployments(pid, "production", 30), arr -> {
            final List<JSONObject> ready = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) if ("READY".equals(VercelPro.state(arr.optJSONObject(i)))) ready.add(arr.optJSONObject(i));
            if (ready.size() < 2) { Ui.toast(a, "There is no earlier ready production deployment to go back to."); return; }
            String[] items = new String[ready.size() - 1];
            for (int i = 1; i < ready.size(); i++) items[i - 1] = (i == 1 ? "⏪  Previous: " : "⏪  ") + label(ready.get(i)).replace("\n", "  ·  ");
            Ui.pickList(a, "Roll back to…", items, i -> {
                final JSONObject d = ready.get(i + 1);
                Ui.confirm(a, "Roll back production?", "Production will serve this deployment again immediately (no rebuild):\n\n" + label(d), "Roll back", () -> run(a, () -> { vc().rollback(pid, id(d)); return ""; }, x -> Ui.toast(a, "Rolled back")));
            });
        });
    }

    /** 2 · Promote any ready preview deployment to production. */
    public static void promotePreview(final Activity a, final String pid, final String name) {
        run(a, () -> vc().deployments(pid, "preview", 30), arr -> {
            final List<JSONObject> ready = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) if ("READY".equals(VercelPro.state(arr.optJSONObject(i)))) ready.add(arr.optJSONObject(i));
            if (ready.isEmpty()) { Ui.toast(a, "No ready preview deployments."); return; }
            String[] items = new String[ready.size()];
            for (int i = 0; i < items.length; i++) items[i] = "👁  " + label(ready.get(i)).replace("\n", "  ·  ");
            Ui.pickList(a, "Promote to production", items, i -> {
                final JSONObject d = ready.get(i);
                Ui.confirm(a, "Promote to production?", label(d), "Promote", () -> run(a, () -> { vc().promote(pid, id(d)); return ""; }, x -> Ui.toast(a, "Promoted")));
            });
        });
    }

    private static void target(final Activity a, final String title, final Ui.Cb<Boolean> prod) {
        Ui.pickList(a, title, new String[]{"🚀  Production", "👁  Preview"}, i -> prod.on(i == 0));
    }

    /** 3 + 4 · Deploy a branch (picked from a list) or one specific commit of the linked GitHub repo. */
    public static void deployPick(final Activity a, final JSONObject p, final boolean commitLevel) {
        final JSONObject link = o(p, "link");
        if (s(link, "repoId").isEmpty()) { Ui.toast(a, "This project is not connected to a GitHub repo (Git & runtime settings → connect)."); return; }
        final String org = s(link, "org"), repo = s(link, "repo");
        run(a, () -> gh().branches(org, repo), bl -> {
            if (bl.isEmpty()) { Ui.toast(a, "The repository has no branches."); return; }
            final String[] names = new String[bl.size()];
            for (int i = 0; i < names.length; i++) names[i] = "🌿  " + bl.get(i).name;
            Ui.pickList(a, "Branch of " + repo, names, bi -> {
                final String branch = bl.get(bi).name;
                if (!commitLevel) { target(a, "Deploy " + branch, prod -> VercelTools.deployBranch(a, p, branch, prod)); return; }
                run(a, () -> gh().commits(org, repo, branch, 1, ""), cl -> {
                    if (cl.isEmpty()) { Ui.toast(a, "No commits on " + branch); return; }
                    String[] items = new String[cl.size()];
                    for (int i = 0; i < items.length; i++) items[i] = cl.get(i).sha.substring(0, 7) + "  " + cl.get(i).firstLine();
                    Ui.pickList(a, "Commit on " + branch, items, ci -> {
                        final Models.CommitInfo c = cl.get(ci);
                        target(a, "Deploy " + c.sha.substring(0, 7), prod -> run(a, () -> {
                            JSONObject b = new JSONObject().put("name", s(p, "name")).put("project", s(p, "id"))
                                    .put("gitSource", new JSONObject().put("type", "github").put("ref", branch).put("sha", c.sha).put("repoId", s(link, "repoId")));
                            if (prod) b.put("target", "production");
                            return vc().createDeployment(b);
                        }, d -> { Ui.toast(a, "Deployment started"); VercelTools.watch(id(d), s(p, "name")); }));
                    });
                });
            });
        });
    }

    /** 5 · Cancel every build that is queued or running. */
    public static void cancelBuilds(final Activity a, final String pid, final String name) {
        run(a, () -> vc().deploymentsByState(pid, "BUILDING,QUEUED,INITIALIZING", 50), arr -> {
            if (arr.length() == 0) { Ui.toast(a, "No builds are running."); return; }
            Ui.confirm(a, "Cancel " + arr.length() + " build(s)?", "All queued and running builds of " + name + " are stopped.", "Cancel builds", () -> run(a, () -> {
                int n = 0;
                for (int i = 0; i < arr.length(); i++) { try { vc().cancel(id(arr.optJSONObject(i))); n++; } catch (Exception ignored) { } }
                return n;
            }, n -> Ui.toast(a, n + " build(s) cancelled")));
        });
    }

    /** 6 · Delete old deployments in the background (keeps the live one and the newest few). */
    public static void cleanup(final Activity a, final String pid, final String name) {
        Form.show(a, "Clean up deployments", "🧹", "Preview", Form.list(Form.number("k", "Keep the newest (per environment)", "5"), Form.number("d", "Only older than (days)", "14"),
                Form.toggle("p", "Previews only (never touch production)", true), Form.toggle("f", "Only failed or cancelled", false)), m -> {
            final int keep = Math.max(1, parseInt(m.get("k"), 5)), days = Math.max(0, parseInt(m.get("d"), 14));
            final boolean prevOnly = "true".equals(m.get("p")), failed = "true".equals(m.get("f"));
            run(a, () -> {
                JSONArray all = new JSONArray();
                long until = 0;
                for (int page = 0; page < 5; page++) {
                    JSONArray part = vc().deploymentsPage(pid, 100, until);
                    for (int i = 0; i < part.length(); i++) all.put(part.opt(i));
                    if (part.length() < 100) break;
                    until = created(part.optJSONObject(part.length() - 1));
                }
                JSONArray prod = new JSONArray();
                for (int i = 0; i < all.length(); i++) if ("production".equals(s(all.optJSONObject(i), "target"))) prod.put(all.opt(i));
                return ProKit.cleanupIds(deps(all, liveId(prod)), keep, days, prevOnly, failed, System.currentTimeMillis());
            }, ids -> {
                if (ids.isEmpty()) { Ui.toast(a, "Nothing matches – no deployment would be deleted."); return; }
                Ui.confirmDanger(a, "Delete " + ids.size() + " deployment(s)?", "They are removed from Vercel permanently (live production is never included). It runs in the background – see Transfers.", "Delete", () -> {
                    final VercelApi api = vc();
                    Transfers.submit("Cleanup", "Vercel · " + name, t -> {
                        int ok = 0;
                        for (int i = 0; i < ids.size(); i++) {
                            t.check();
                            try { api.deleteDeployment(ids.get(i)); ok++; } catch (ApiException e) { if (e.code != 404) t.note = "Skipped one: " + e.getMessage(); }
                            t.progress(i + 1, ids.size());
                            Thread.sleep(150);
                        }
                        t.note = "Deleted " + ok + " of " + ids.size() + " deployments";
                    });
                    Ui.toast(a, "Cleaning up in the background");
                });
            });
        });
    }

    private static int parseInt(String v, int d) { try { return Integer.parseInt(v.trim()); } catch (Exception e) { return d; } }

    /** 7 · Success rate, build times and a chart of the last builds. */
    public static void stats(final Activity a, final String pid, final String name) {
        run(a, () -> vc().deploymentsPage(pid, 100, 0), arr -> {
            final List<ProKit.Dep> list = deps(arr, "");
            final ProKit.Stats st = ProKit.stats(list);
            LinearLayout box = Ui.vbox(a);
            box.addView(Ui.body(a, "Last " + st.total + " deployments\n✔ " + st.ready + " ready   ✘ " + st.error + " failed   ⛔ " + st.canceled + " cancelled\nSuccess rate: " + st.ratePct + "%\nBuild time: avg " + ProKit.secs(st.avgMs) + " · median " + ProKit.secs(st.medianMs) + " · slowest " + ProKit.secs(st.maxMs)));
            List<Float> vals = new ArrayList<>();
            List<String> labs = new ArrayList<>();
            for (int i = Math.min(list.size(), 30) - 1; i >= 0; i--) { ProKit.Dep d = list.get(i); if ("READY".equals(d.state) && d.ready > d.created) { vals.add((d.ready - d.created) / 1000f); labs.add(""); } }
            if (vals.size() > 1) {
                float[] v = new float[vals.size()];
                for (int i = 0; i < v.length; i++) v[i] = vals.get(i);
                BarChartView ch = new BarChartView(a);
                ch.setData(v, labs.toArray(new String[0]), Ui.color(a, R.attr.gpText), Ui.color(a, R.attr.gpText), Ui.color(a, R.attr.gpMuted), Ui.color(a, R.attr.gpOutline));
                box.addView(Ui.muted(a, "Build seconds, oldest → newest"), Ui.lp(a, Ui.MATCH, Ui.WRAP, 0, 10, 0, 0));
                box.addView(ch, Ui.lp(a, Ui.MATCH, Ui.dp(a, 140), 0, 4, 0, 0));
            }
            new GlassDialog(a).setTitle("Deployment stats · " + name).setIcon("📈").setView(box).setPositiveButton("Close", null).show();
        });
    }

    /** 8 · Deployments grouped by Git branch. */
    public static void branches(final Activity a, final String pid, final String name) {
        run(a, () -> vc().deploymentsPage(pid, 100, 0), arr -> LogViewer.text(a, "Branches · " + name, ProKit.branchSummary(deps(arr, "")).isEmpty() ? "No deployments." : String.join("\n", ProKit.branchSummary(deps(arr, "")))));
    }

    // ================================================================= aliases and links
    /** 9 · Aliases of the live deployment: assign a custom one or remove one. */
    public static void aliases(final Activity a, final String pid, final String name) {
        run(a, () -> {
            String live = liveId(vc().deployments(pid, "production", 10));
            if (live.isEmpty()) throw new ApiException(404, "No ready production deployment.");
            return new Object[]{live, vc().aliases(live)};
        }, r -> {
            final String live = (String) r[0];
            final JSONArray al = (JSONArray) r[1];
            String[] items = new String[al.length() + 1];
            for (int i = 0; i < al.length(); i++) items[i] = "🔗  " + s(al.optJSONObject(i), "alias");
            items[al.length()] = "＋  Assign another alias…";
            Ui.pickList(a, "Aliases of the live deployment", items, i -> {
                if (i == al.length()) Form.show(a, "Assign alias", "🔗", "Assign", Form.list(Form.text("x", "Alias (a domain on this project/team)", "").plain()), m -> {
                    final String x = m.get("x").trim().toLowerCase();
                    if (!ProKit.validDomain(x)) { Ui.toast(a, "That doesn't look like a domain"); return; }
                    run(a, () -> vc().assignAlias(live, x), j -> Ui.toast(a, "Alias assigned"));
                });
                else { final JSONObject al1 = al.optJSONObject(i); Ui.confirmDanger(a, "Remove alias?", s(al1, "alias") + " will stop pointing at this deployment.", "Remove", () -> run(a, () -> { vc().removeAlias(s(al1, "uid")); return ""; }, x -> Ui.toast(a, "Removed"))); }
            });
        });
    }

    /** 34 · Open or copy the project's URLs. */
    public static void quickLinks(final Activity a, final String pid, final String name) {
        run(a, () -> { List<String> h = hosts(pid, name); return h; }, h -> {
            if (h.isEmpty()) { Ui.toast(a, "No production deployment yet."); return; }
            final String best = VercelKit.bestHost(h, name, h.get(0));
            Ui.pickList(a, name, new String[]{"🌐  Open " + best, "📋  Copy production URL", "📋  Copy all URLs (" + h.size() + ")", "👁  Open latest preview"}, i -> {
                if (i == 0) Ui.openUrl(a, VercelKit.https(best));
                else if (i == 1) { Ui.copy(a, "URL", VercelKit.https(best)); Ui.toast(a, "Copied"); }
                else if (i == 2) { StringBuilder sb = new StringBuilder(); for (String x : h) sb.append(VercelKit.https(x)).append('\n'); Ui.copy(a, "URLs", sb.toString().trim()); Ui.toast(a, "Copied"); }
                else run(a, () -> vc().deployments(pid, "preview", 1), arr -> { if (arr.length() == 0) Ui.toast(a, "No preview deployments"); else Ui.openUrl(a, VercelKit.https(s(arr.optJSONObject(0), "url"))); });
            });
        });
    }

    /** 28 · A plain-text status card you can paste into chats. */
    public static void shareCard(final Activity a, final JSONObject p) {
        final String pid = s(p, "id"), name = s(p, "name");
        run(a, () -> {
            JSONArray dl = vc().deployments(pid, "production", 1);
            JSONObject d = dl.length() > 0 ? dl.optJSONObject(0) : null;
            String host = "";
            try { host = bestHost(pid, name); } catch (Exception ignored) { }
            JSONObject link = o(p, "link"), meta = d == null ? new JSONObject() : o(d, "meta");
            String msg = s(meta, "githubCommitMessage");
            if (msg.contains("\n")) msg = msg.substring(0, msg.indexOf('\n'));
            return ProKit.statusCard(name, s(p, "framework"), host, d == null ? "" : VercelKit.stateLabel(VercelPro.state(d)), s(meta, "githubCommitRef"), msg, 0, link.optString("repo").isEmpty() ? "" : s(link, "org") + "/" + s(link, "repo"));
        }, card -> {
            new GlassDialog(a).setTitle("Status card").setIcon("📋").setMessage(card).setPositiveButton("Share", (dd, w) -> {
                Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, card);
                a.startActivity(Intent.createChooser(i, "Share status"));
            }).setNegativeButton("Copy", (dd, w) -> { Ui.copy(a, "Status", card); Ui.toast(a, "Copied"); }).show();
        });
    }

    // ================================================================= environment variables
    private static final String[] ENV_SCOPES = {"Production + Preview + Development", "Production only", "Production + Preview", "Preview + Development"};

    private static JSONArray targets(int scope) {
        JSONArray t = new JSONArray();
        if (scope == 0) { t.put("production"); t.put("preview"); t.put("development"); }
        else if (scope == 1) t.put("production");
        else if (scope == 2) { t.put("production"); t.put("preview"); }
        else { t.put("preview"); t.put("development"); }
        return t;
    }

    private static String envType(String key) { return VercelKit.looksSecret(key) ? "sensitive" : "encrypted"; }

    private static JSONArray targetsFor(String type, int scope) {
        JSONArray t = targets(scope), r = new JSONArray();
        for (int i = 0; i < t.length(); i++) if (!(type.equals("sensitive") && t.optString(i).equals("development"))) r.put(t.opt(i));
        return r;
    }

    /** 10 · Edit all readable variables as one .env text, review the diff, apply. */
    public static void envEditor(final Activity a, final String pid, final String name) {
        run(a, () -> VercelTools.readableEnv(pid), cur -> Form.show(a, "Edit .env · " + name, "📝", "Review changes", Form.list(
                Form.multi("t", "KEY=value per line (secret/sensitive values are not shown)", VercelKit.toEnv(cur)).plain(), Form.toggle("r", "Delete keys I removed from the text", false), Form.choice("s", "New variables apply to", ENV_SCOPES, 0)), m -> {
            final Map<String, String> edited = VercelKit.parseEnv(m.get("t"));
            final boolean remove = "true".equals(m.get("r"));
            final int scope = indexOf(ENV_SCOPES, m.get("s"));
            final ProKit.EnvDiff diff = ProKit.envDiff(cur, edited, remove);
            if (diff.empty()) { Ui.toast(a, "No changes"); return; }
            Ui.confirm(a, "Apply these changes?", ProKit.envDiffText(diff), "Apply", () -> run(a, () -> {
                VercelApi v = vc();
                for (String k : diff.add) if (VercelKit.validEnvKey(k)) v.putEnv(pid, k, edited.get(k), envType(k), targetsFor(envType(k), scope));
                for (String k : diff.update) v.putEnv(pid, k, edited.get(k), envType(k), targetsFor(envType(k), 0));
                if (!diff.remove.isEmpty()) {
                    JSONArray all = v.envs(pid);
                    for (int i = 0; i < all.length(); i++) { JSONObject e = all.optJSONObject(i); if (diff.remove.contains(s(e, "key"))) v.deleteEnv(pid, s(e, "id")); }
                }
                return "";
            }, x -> { Ui.toast(a, "Saved"); VercelPro.envChanged(a, pid, name); }));
        }));
    }

    private static int indexOf(String[] arr, String v) { for (int i = 0; i < arr.length; i++) if (arr[i].equals(v)) return i; return 0; }

    /** 11 · Copy readable variables to another project. */
    public static void envCopy(final Activity a, final String pid, final String name) {
        VercelTools.pickProject(a, (otherId, otherName) -> {
            if (otherId.equals(pid)) { Ui.toast(a, "Pick a different project"); return; }
            run(a, () -> VercelTools.readableEnv(pid), cur -> {
                if (cur.isEmpty()) { Ui.toast(a, "No readable variables here (sensitive values can't be read back)."); return; }
                final String[] keys = cur.keySet().toArray(new String[0]);
                final boolean[] on = new boolean[keys.length];
                java.util.Arrays.fill(on, true);
                MultiPick.show(a, "Copy to " + otherName, "Sensitive variables can't be read from Vercel and are never copied.", keys, on, "Copy", sel -> run(a, () -> {
                    int n = 0;
                    for (int i = 0; i < keys.length; i++) if (sel[i]) { vc().putEnv(otherId, keys[i], cur.get(keys[i]), envType(keys[i]), targetsFor(envType(keys[i]), 0)); n++; }
                    return n;
                }, n -> { Ui.toast(a, n + " variable(s) copied – redeploy " + otherName + " to apply"); }));
            });
        });
    }

    /** 12 · Which keys exist in this project but not in another. */
    public static void envCompare(final Activity a, final String pid, final String name) {
        VercelTools.pickProject(a, (otherId, otherName) -> run(a, () -> {
            Set<String> mine = new LinkedHashSet<>(), theirs = new LinkedHashSet<>();
            JSONArray x = vc().envs(pid), y = vc().envs(otherId);
            for (int i = 0; i < x.length(); i++) mine.add(s(x.optJSONObject(i), "key"));
            for (int i = 0; i < y.length(); i++) theirs.add(s(y.optJSONObject(i), "key"));
            return ProKit.keyCompare(mine, theirs);
        }, r -> LogViewer.text(a, name + " vs " + otherName, "Only in " + name + " (" + r.get(0).size() + "):\n" + VercelKit.joinStr(r.get(0)) + "\n\nOnly in " + otherName + " (" + r.get(1).size() + "):\n" + VercelKit.joinStr(r.get(1)) + "\n\nIn both: " + r.get(2).size())));
    }

    /** 13 · Add the usual keys of a service in one form. */
    public static void envPresets(final Activity a, final String pid, final String name) {
        String[] labels = new String[ProKit.PRESET_NAMES.length];
        for (int i = 0; i < labels.length; i++) labels[i] = "🔑  " + ProKit.PRESET_NAMES[i];
        Ui.pickList(a, "Add variables for…", labels, pi -> {
            final String[] keys = ProKit.presetKeys(pi);
            List<Form.F> fields = new ArrayList<>();
            for (String k : keys) fields.add(VercelKit.looksSecret(k) ? Form.secret(k, k) : Form.text(k, k, "").plain());
            fields.add(Form.choice("s", "Apply to", ENV_SCOPES, 0));
            Form.show(a, ProKit.PRESET_NAMES[pi], "🔑", "Save", fields, m -> run(a, () -> {
                int n = 0;
                for (String k : keys) { String val = m.get(k) == null ? "" : m.get(k).trim(); if (!val.isEmpty()) { vc().putEnv(pid, k, val, envType(k), targetsFor(envType(k), indexOf(ENV_SCOPES, m.get("s")))); n++; } }
                return n;
            }, n -> { Ui.toast(a, n + " variable(s) saved"); if (n > 0) VercelPro.envChanged(a, pid, name); }));
        });
    }

    /** 14 · Convert secret-looking variables to Sensitive (value can never be read again). */
    public static void envToSensitive(final Activity a, final String pid, final String name) {
        run(a, () -> {
            List<JSONObject> hit = new ArrayList<>();
            JSONArray all = vc().envs(pid);
            for (int i = 0; i < all.length(); i++) { JSONObject e = all.optJSONObject(i); if (!"sensitive".equals(s(e, "type")) && !"system".equals(s(e, "type")) && VercelKit.looksSecret(s(e, "key"))) hit.add(e); }
            return hit;
        }, hit -> {
            if (hit.isEmpty()) { Ui.toast(a, "No secret-looking variables are left to protect."); return; }
            StringBuilder sb = new StringBuilder();
            for (JSONObject e : hit) sb.append("• ").append(s(e, "key")).append('\n');
            Ui.confirm(a, "Make " + hit.size() + " variable(s) Sensitive?", sb + "\nSensitive values are hidden forever (also from this app) and can't target Development. This can't be undone.", "Convert", () -> run(a, () -> {
                int n = 0;
                for (JSONObject e : hit) {
                    JSONObject patch = new JSONObject().put("type", "sensitive");
                    JSONArray t = e.optJSONArray("target"), nt = new JSONArray();
                    if (t != null) for (int i = 0; i < t.length(); i++) if (!"development".equals(t.optString(i))) nt.put(t.opt(i));
                    if (nt.length() > 0) patch.put("target", nt);
                    try { vc().updateEnv(pid, s(e, "id"), patch); n++; } catch (ApiException ex) { if (ex.code == 401) throw ex; }
                }
                return n;
            }, n -> { Ui.toast(a, n + " converted"); if (n > 0) VercelPro.envChanged(a, pid, name); }));
        });
    }

    // ================================================================= domains and uptime
    /** 15 · Add apex and www in one step with the redirect you want. */
    public static void domainPair(final Activity a, final String pid, final String name) {
        Form.show(a, "Add domain + www", "🌐", "Add", Form.list(Form.text("d", "Domain (example.com)", "").plain(), Form.choice("r", "Redirect", new String[]{"www → example.com", "example.com → www", "No redirect (both serve the site)"}, 0)), m -> {
            final String[] pair = ProKit.domainPair(m.get("d"));
            if (!ProKit.validDomain(pair[0])) { Ui.toast(a, "That doesn't look like a domain"); return; }
            final int mode = indexOf(new String[]{"www → example.com", "example.com → www", "No redirect (both serve the site)"}, m.get("r"));
            run(a, () -> {
                vc().addDomain(pid, pair[0], null);
                vc().addDomain(pid, pair[1], null);
                if (mode == 0) vc().setDomainRedirect(pid, pair[1], pair[0], 308);
                else if (mode == 1) vc().setDomainRedirect(pid, pair[0], pair[1], 308);
                return "";
            }, x -> { Ui.toast(a, "Added " + pair[0] + " and " + pair[1]); VercelPro.domainDiagnostics(a, pid, pair[0]); });
        });
    }

    /** 16 · Edit or clear a domain's redirect. */
    public static void domainRedirect(final Activity a, final String pid, final String name) {
        run(a, () -> vc().domains(pid), arr -> {
            if (arr.length() == 0) { Ui.toast(a, "No domains on this project."); return; }
            final String[] names = new String[arr.length()];
            for (int i = 0; i < names.length; i++) names[i] = "🌐  " + s(arr.optJSONObject(i), "name") + (s(arr.optJSONObject(i), "redirect").isEmpty() ? "" : "  →  " + s(arr.optJSONObject(i), "redirect"));
            Ui.pickList(a, "Domain", names, i -> {
                final JSONObject d = arr.optJSONObject(i);
                Form.show(a, "Redirect for " + s(d, "name"), "↪", "Save", Form.list(Form.text("t", "Redirect to (empty = serve the site)", s(d, "redirect")).plain(), Form.choice("c", "Status", new String[]{"308", "307", "301", "302"}, 0)), m -> {
                    final String to = m.get("t").trim().toLowerCase();
                    if (!to.isEmpty() && !ProKit.validDomain(to)) { Ui.toast(a, "Enter a domain like example.com"); return; }
                    run(a, () -> vc().setDomainRedirect(pid, s(d, "name"), to, parseInt(m.get("c"), 308)), x -> Ui.toast(a, "Saved"));
                });
            });
        });
    }

    /** 17 · One-shot uptime check of every host. */
    public static void uptimeCheck(final Activity a, final String pid, final String name) {
        Ui.toast(a, "Checking…");
        run(a, () -> {
            StringBuilder sb = new StringBuilder();
            int up = 0, total = 0;
            for (String h : hosts(pid, name)) {
                String url = VercelKit.https(h);
                long[] r = VercelApi.ping(url);
                total++;
                if (ProKit.up((int) r[0])) up++;
                sb.append(ProKit.uptimeLine(url, (int) r[0], r[1])).append("\n\n");
            }
            return (total == 0 ? "No hosts yet." : up + " of " + total + " hosts are up\n\n" + sb.toString().trim());
        }, text -> LogViewer.text(a, "Uptime · " + name, text));
    }

    /** 18 · Background monitor: notifies when the site goes down or comes back. */
    public static void uptimeMonitor(final Activity a, final String pid, final String name) {
        Form.show(a, "Uptime monitor · " + name, "📡", "Start", Form.list(Form.choice("i", "Check every", new String[]{"1 minute", "5 minutes", "15 minutes"}, 1), Form.choice("h", "Watch for", new String[]{"1 hour", "3 hours", "8 hours"}, 1)), m -> {
            final int every = new int[]{60, 300, 900}[indexOf(new String[]{"1 minute", "5 minutes", "15 minutes"}, m.get("i"))];
            final int hours = new int[]{1, 3, 8}[indexOf(new String[]{"1 hour", "3 hours", "8 hours"}, m.get("h"))];
            run(a, () -> hosts(pid, name), hs -> {
                if (hs.isEmpty()) { Ui.toast(a, "No production host to watch."); return; }
                final String host = VercelKit.https(VercelKit.bestHost(hs, name, hs.get(0)));
                Transfers.submit("Monitor", name + " · uptime", t -> {
                    boolean wasUp = true;
                    int rounds = hours * 3600 / every;
                    for (int i = 0; i < rounds; i++) {
                        t.check();
                        long[] r = VercelApi.ping(host);
                        boolean up = ProKit.up((int) r[0]) || r[0] == 401 || r[0] == 403;
                        t.note = (up ? "Up" : "DOWN") + " · " + (r[0] < 0 ? "unreachable" : r[0] + " · " + r[1] + " ms") + "\n" + host;
                        t.progress(i + 1, rounds);
                        if (up != wasUp) Notifier.show(GitPushApp.get(), up ? "✔ " + name + " is back" : "✘ " + name + " is down", host + (r[0] < 0 ? " is unreachable" : " answered " + r[0]));
                        wasUp = up;
                        for (int s = 0; s < every; s++) { t.check(); Thread.sleep(1000); }
                    }
                });
                Ui.toast(a, "Monitoring " + host + " – see Transfers");
            });
        });
    }

    // ================================================================= project settings
    private static void patch(final Activity a, final String pid, final Ui.Task<JSONObject> build, final String done) { run(a, () -> vc().updateProject(pid, build.run()), x -> Ui.toast(a, done)); }

    /** 19 */
    public static void rename(final Activity a, final JSONObject p, final Runnable done) {
        Ui.prompt(a, "Rename project", "New name", s(p, "name"), v -> {
            final String n = VercelKit.projectSlug(v);
            if (n.isEmpty() || n.equals(s(p, "name"))) return;
            run(a, () -> vc().updateProject(s(p, "id"), new JSONObject().put("name", n)), x -> { Ui.toast(a, "Renamed to " + n); if (done != null) done.run(); });
        });
    }

    /** 20 */
    public static void frameworkPreset(final Activity a, final JSONObject p) {
        final String[] f = VercelKit.FRAMEWORKS;
        Ui.pickList(a, "Framework preset (now: " + (s(p, "framework").isEmpty() ? "none" : s(p, "framework")) + ")", f, i -> patch(a, s(p, "id"), () -> new JSONObject().put("framework", i == 0 ? JSONObject.NULL : f[i]), "Framework updated"));
    }

    /** 21 */
    public static void functionSettings(final Activity a, final JSONObject p) {
        final JSONObject rc = o(p, "resourceConfig");
        String cur = s(p, "serverlessFunctionRegion");
        int idx = 0;
        for (int i = 0; i < ProKit.REGIONS.length; i++) if (ProKit.regionId(ProKit.REGIONS[i]).equals(cur)) idx = i;
        Form.show(a, "Functions", "⚡", "Save", Form.list(Form.choice("r", "Region", ProKit.REGIONS, idx), Form.number("t", "Default max duration, seconds (empty = keep)", rc.has("functionDefaultTimeout") ? rc.optString("functionDefaultTimeout") : ""),
                Form.toggle("f", "Fluid compute", rc.optBoolean("fluid", false))), m -> patch(a, s(p, "id"), () -> {
            JSONObject b = new JSONObject().put("serverlessFunctionRegion", ProKit.regionId(m.get("r")));
            JSONObject r = new JSONObject().put("fluid", "true".equals(m.get("f")));
            if (!m.get("t").trim().isEmpty()) r.put("functionDefaultTimeout", parseInt(m.get("t"), 10));
            return b.put("resourceConfig", r);
        }, "Saved (affects new deployments)"));
    }

    /** 22 */
    public static void toggles(final Activity a, final JSONObject p) {
        final String[][] keys = {{"autoExposeSystemEnvs", "Expose system env variables (VERCEL_*)"}, {"directoryListing", "Directory listing"}, {"enablePreviewFeedback", "Comments on previews"}, {"enableProductionFeedback", "Comments on production"},
                {"productionDeploymentsFastLane", "Prioritise production builds"}, {"gitForkProtection", "Fork protection"}, {"gitLFS", "Git LFS"}, {"publicSource", "Public source (/_src)"}};
        List<Form.F> fields = new ArrayList<>();
        for (String[] k : keys) fields.add(Form.toggle(k[0], k[1], p.optBoolean(k[0], false)));
        Form.show(a, "Project switches", "🎚", "Save", fields, m -> patch(a, s(p, "id"), () -> {
            JSONObject b = new JSONObject();
            for (String[] k : keys) { boolean now = "true".equals(m.get(k[0])); if (now != p.optBoolean(k[0], false)) b.put(k[0], now); }
            if (b.length() == 0) throw new ApiException(-2, "Nothing changed");
            return b;
        }, "Saved"));
    }

    /** 23 */
    public static void ignoredStep(final Activity a, final JSONObject p) {
        String[] items = new String[ProKit.IGNORE_PRESETS.length + 2];
        for (int i = 0; i < ProKit.IGNORE_PRESETS.length; i++) items[i] = "⏭  " + ProKit.IGNORE_PRESETS[i][0];
        items[items.length - 2] = "✏  Custom command…";
        items[items.length - 1] = "🧹  Clear (always build)";
        Ui.pickList(a, "Ignored build step", items, i -> {
            if (i == items.length - 1) patch(a, s(p, "id"), () -> new JSONObject().put("commandForIgnoringBuildStep", JSONObject.NULL), "Cleared");
            else if (i == items.length - 2) Ui.prompt(a, "Command (exit 0 = skip build, exit 1 = build)", "e.g. git diff --quiet HEAD^ HEAD -- app", s(p, "commandForIgnoringBuildStep"), c -> patch(a, s(p, "id"), () -> new JSONObject().put("commandForIgnoringBuildStep", c.trim()), "Saved"));
            else if (ProKit.IGNORE_PRESETS[i][1].endsWith("DIR")) Ui.prompt(a, "Folder to watch", "e.g. app or packages/web", "", d -> patch(a, s(p, "id"), () -> new JSONObject().put("commandForIgnoringBuildStep", ProKit.IGNORE_PRESETS[i][1].replace("DIR", d.trim().isEmpty() ? "." : d.trim())), "Saved"));
            else patch(a, s(p, "id"), () -> new JSONObject().put("commandForIgnoringBuildStep", ProKit.IGNORE_PRESETS[i][1]), "Saved");
        });
    }

    /** 24 · (endpoint unverified) */
    public static void productionBranch(final Activity a, final JSONObject p) {
        Ui.prompt(a, "Production branch (unverified endpoint)", "main", s(o(p, "link"), "productionBranch"), b -> {
            final String br = b.trim();
            if (br.isEmpty()) return;
            Ui.async(() -> vc().updateProject(s(p, "id"), new JSONObject().put("productionBranch", br)), x -> Ui.toast(a, "Production branch: " + br),
                    e -> Ui.confirm(a, "Vercel refused the change", (e.getMessage() == null ? "" : e.getMessage()) + "\n\nThis API field is unverified. Change it in Settings → Git on the dashboard instead?", "Open dashboard", () -> VercelPro.dashboard(a, s(p, "name"), "settings/git")));
        });
    }

    /** 25 */
    public static void protection(final Activity a, final JSONObject p) {
        final String[] items = {"🔓  Vercel Authentication: off", "🛡  Protect previews only", "🛡  Protect previews + production URLs", "🛡  Protect everything", "🛡  Everything except custom domains", "🔑  Password protection… (paid add-on)", "🧩  Generate automation bypass secret"};
        final String[] types = {null, "preview", "prod_deployment_urls_and_all_previews", "all", "all_except_custom_domains"};
        Ui.pickList(a, "Protection center", items, i -> {
            if (i < 5) patch(a, s(p, "id"), () -> new JSONObject().put("ssoProtection", types[i] == null ? JSONObject.NULL : new JSONObject().put("deploymentType", types[i])), "Protection updated");
            else if (i == 5) Form.show(a, "Password protection", "🔑", "Save", Form.list(Form.secret("p", "Password (empty = turn off)")), m -> patch(a, s(p, "id"), () -> new JSONObject().put("passwordProtection", m.get("p").isEmpty() ? JSONObject.NULL : new JSONObject().put("deploymentType", "all_except_custom_domains").put("password", m.get("p"))), "Saved"));
            else Ui.confirm(a, "Generate bypass secret?", "Lets automated tools (health checks, e2e tests) reach protected deployments with the x-vercel-protection-bypass header. Endpoint unverified.", "Generate", () -> run(a, () -> vc().bypassSecret(s(p, "id")), j -> LogViewer.text(a, "Bypass secret", "Response (copy the secret now):\n" + j.toString())));
        });
    }

    // ================================================================= tools
    /** 26 · Send a request to your own production site and see status, timing and headers. */
    public static void endpointTester(final Activity a, final String pid, final String name, final String presetPath, final String presetBearer) {
        Form.show(a, "Endpoint tester", "🧪", "Send", Form.list(Form.choice("m", "Method", new String[]{"GET", "POST", "PUT", "DELETE", "HEAD"}, 0), Form.text("p", "Path", presetPath == null ? "/" : presetPath).plain(),
                Form.multi("h", "Headers (Key: Value per line)", "").plain(), Form.multi("b", "Body (POST/PUT)", "").plain(), Form.secret("t", "Authorization bearer (optional)")), m -> run(a, () -> {
            String host = bestHost(pid, name);
            Map<String, String> hd = new LinkedHashMap<>();
            for (String line : m.get("h").split("\n")) { int c = line.indexOf(':'); if (c > 0) hd.put(line.substring(0, c).trim(), line.substring(c + 1).trim()); }
            if (!m.get("t").trim().isEmpty()) hd.put("Authorization", "Bearer " + m.get("t").trim());
            if (!m.get("b").trim().isEmpty() && !hd.containsKey("Content-Type")) hd.put("Content-Type", "application/json");
            String url = ProKit.joinUrl(host, m.get("p"));
            VercelApi.Raw r = VercelApi.probe(m.get("m"), url, hd, m.get("b"));
            return m.get("m") + " " + url + "\nHTTP " + r.code + " · " + r.ms + " ms\n\n" + r.headers + "\n" + r.body;
        }, out -> LogViewer.text(a, "Response", VercelKit.redact(out, presetBearer == null ? "" : presetBearer))));
    }

    /** 27 · Run one of the project's cron jobs right now. */
    public static void runCron(final Activity a, final JSONObject p) {
        final String pid = s(p, "id"), name = s(p, "name");
        JSONArray defs = o(p, "crons").optJSONArray("definitions");
        if (defs == null || defs.length() == 0) { Ui.prompt(a, "Cron path", "/api/cron", "/api/cron", path -> endpointTester(a, pid, name, path.trim(), null)); return; }
        final String[] paths = new String[defs.length()];
        for (int i = 0; i < paths.length; i++) paths[i] = s(defs.optJSONObject(i), "path");
        Ui.pickList(a, "Run which cron now?", paths, i -> endpointTester(a, pid, name, paths[i], null));
    }

    /** 33 · Group recent runtime errors of the live deployment. */
    public static void runtimeErrors(final Activity a, final String pid, final String name) {
        run(a, () -> {
            String live = liveId(vc().deployments(pid, "production", 10));
            if (live.isEmpty()) throw new ApiException(404, "No ready production deployment.");
            String logs = vc().runtimeLogs(pid, live);
            Map<String, Integer> groups = new LinkedHashMap<>();
            int lines = 0;
            for (String l : logs.split("\n")) {
                lines++;
                boolean bad = l.contains("[error]") || l.contains("→ 5") || l.contains("[fatal]");
                if (!bad) continue;
                String key = l.replaceFirst("^\\S+\\s+", "");
                if (key.length() > 110) key = key.substring(0, 110) + "…";
                Integer n = groups.get(key);
                groups.put(key, n == null ? 1 : n + 1);
            }
            if (groups.isEmpty()) return "No errors in the last " + lines + " runtime log lines.";
            StringBuilder sb = new StringBuilder("Errors in the last " + lines + " runtime log lines:\n\n");
            for (Map.Entry<String, Integer> e : groups.entrySet()) sb.append("×").append(e.getValue()).append("  ").append(e.getKey()).append("\n\n");
            return sb.toString().trim();
        }, text -> LogViewer.text(a, "Runtime errors · " + name, text));
    }

    /** 32 */
    public static void dashboardMenu(final Activity a, final String name) {
        final String[][] t = {{"Deployments", "deployments"}, {"Logs", "logs"}, {"Observability", "observability"}, {"Analytics", "analytics"}, {"Speed Insights", "speed-insights"}, {"Storage", "stores"}, {"Firewall", "firewall"},
                {"Settings · General", "settings"}, {"Settings · Git", "settings/git"}, {"Settings · Environment", "settings/environment-variables"}, {"Settings · Domains", "settings/domains"}, {"Settings · Functions", "settings/functions"},
                {"Settings · Cron Jobs", "settings/cron-jobs"}, {"Settings · Security", "settings/security"}, {"Settings · Integrations", "settings/integrations"}};
        String[] items = new String[t.length];
        for (int i = 0; i < t.length; i++) items[i] = "🌐  " + t[i][0];
        Ui.pickList(a, "Open in Vercel", items, i -> VercelPro.dashboard(a, name, t[i][1]));
    }

    // ================================================================= backup, restore, clone
    private static final String[] COPY_FIELDS = {"framework", "buildCommand", "installCommand", "devCommand", "outputDirectory", "rootDirectory", "nodeVersion", "serverlessFunctionRegion", "commandForIgnoringBuildStep", "autoExposeSystemEnvs", "directoryListing", "gitForkProtection", "gitLFS", "publicSource"};

    /** 29 · Settings, domains and env KEYS (never values) as JSON; can be committed to the linked repo. */
    public static void backup(final Activity a, final JSONObject p) {
        final String pid = s(p, "id"), name = s(p, "name");
        run(a, () -> {
            JSONObject b = new JSONObject().put("gitpush", "vercel-backup").put("version", 1).put("name", name);
            JSONObject st = new JSONObject();
            for (String f : COPY_FIELDS) if (p.has(f) && !p.isNull(f)) st.put(f, p.get(f));
            b.put("settings", st);
            JSONObject lk = o(p, "link");
            if (!s(lk, "repo").isEmpty()) b.put("git", new JSONObject().put("repo", s(lk, "org") + "/" + s(lk, "repo")).put("productionBranch", s(lk, "productionBranch")));
            JSONArray dm = new JSONArray(), dl = vc().domains(pid);
            for (int i = 0; i < dl.length(); i++) { JSONObject d = dl.optJSONObject(i); dm.put(new JSONObject().put("name", s(d, "name")).put("redirect", s(d, "redirect"))); }
            b.put("domains", dm);
            JSONArray ev = new JSONArray(), el = vc().envs(pid);
            for (int i = 0; i < el.length(); i++) { JSONObject e = el.optJSONObject(i); ev.put(new JSONObject().put("key", s(e, "key")).put("type", s(e, "type")).put("target", e.opt("target"))); }
            b.put("envKeys", ev);
            return b.toString(2).replace("\\/", "/");
        }, json -> {
            final JSONObject link = o(p, "link");
            GlassDialog d = new GlassDialog(a).setTitle("Backup · " + name).setIcon("💾").setMessage("Settings, domains and variable names only – no values, safe to store.\n\n" + (json.length() > 1500 ? json.substring(0, 1500) + "\n…" : json))
                    .setPositiveButton("Copy", (x, w) -> { Ui.copy(a, "Vercel backup", json); Ui.toast(a, "Copied"); });
            if (!s(link, "repo").isEmpty()) d.setNegativeButton("Commit to repo", (x, w) -> run(a, () -> {
                Models.Repo r = gh().repo(s(link, "org"), s(link, "repo"));
                String path = ".gitpush/vercel-" + name + ".json", sha = "";
                try { JSONObject ex = gh().getObj("/repos/" + GitHubApi.enc2(s(link, "org")) + "/" + GitHubApi.enc2(s(link, "repo")) + "/contents/" + path + "?ref=" + GitHubApi.enc2(r.defaultBranch)); sha = ex.optString("sha"); } catch (ApiException ignored) { }
                gh().putText(s(link, "org"), s(link, "repo"), path, "Vercel settings backup [skip ci]", r.defaultBranch, sha, json + "\n");
                return path;
            }, path -> Ui.toast(a, "Committed " + path)));
            d.show();
        });
    }

    /** 30 · Restore settings and domains from a backup JSON. */
    public static void restore(final Activity a, final JSONObject p) {
        Form.show(a, "Restore backup", "♻", "Review", Form.list(Form.multi("j", "Paste the backup JSON", "").plain()), m -> {
            final JSONObject b;
            try { b = new JSONObject(m.get("j").trim()); } catch (Exception e) { Ui.toast(a, "That is not valid JSON"); return; }
            if (!"vercel-backup".equals(b.optString("gitpush"))) { Ui.toast(a, "Not a GitPush Vercel backup"); return; }
            final JSONObject st = o(b, "settings");
            final JSONArray dm = b.optJSONArray("domains"), ek = b.optJSONArray("envKeys");
            Ui.confirm(a, "Restore into " + s(p, "name") + "?", st.length() + " setting(s) and " + (dm == null ? 0 : dm.length()) + " domain(s) will be applied. " + (ek == null ? 0 : ek.length()) + " variable name(s) are listed but values are never restored.", "Restore", () -> run(a, () -> {
                int domains = 0;
                if (st.length() > 0) vc().updateProject(s(p, "id"), st);
                if (dm != null) for (int i = 0; i < dm.length(); i++) {
                    JSONObject d = dm.optJSONObject(i);
                    try { vc().addDomain(s(p, "id"), s(d, "name"), s(d, "redirect")); domains++; } catch (ApiException ex) { if (ex.code == 401) throw ex; }
                }
                return domains;
            }, n -> Ui.toast(a, "Restored (" + n + " domains added)")));
        });
    }

    /** 31 · Copy this project's settings (and readable variables) into a new project. */
    public static void clone(final Activity a, final JSONObject p) {
        Form.show(a, "Clone project", "🧬", "Clone", Form.list(Form.text("n", "New project name", s(p, "name") + "-copy").plain(), Form.toggle("e", "Copy readable env variables", true), Form.toggle("g", "Connect the same GitHub repo", false)), m -> {
            final String n = VercelKit.projectSlug(m.get("n"));
            if (n.isEmpty()) { Ui.toast(a, "Enter a name"); return; }
            final boolean env = "true".equals(m.get("e")), git = "true".equals(m.get("g"));
            run(a, () -> {
                JSONObject b = new JSONObject().put("name", n);
                for (String f : new String[]{"framework", "buildCommand", "installCommand", "devCommand", "outputDirectory", "rootDirectory", "nodeVersion"}) if (p.has(f) && !p.isNull(f)) b.put(f, p.get(f));
                JSONObject lk = o(p, "link");
                if (git && !s(lk, "repo").isEmpty()) b.put("gitRepository", new JSONObject().put("type", "github").put("repo", s(lk, "org") + "/" + s(lk, "repo")));
                JSONObject created = vc().createProject(b);
                int copied = 0;
                if (env) for (Map.Entry<String, String> e : com.gitpush.app.ui.VercelTools.readableEnv(s(p, "id")).entrySet()) { vc().putEnv(s(created, "id"), e.getKey(), e.getValue(), envType(e.getKey()), targetsFor(envType(e.getKey()), 0)); copied++; }
                return copied;
            }, c -> Ui.toast(a, "Created " + n + (c > 0 ? " with " + c + " variables" : "") + ". Sensitive values can't be copied."));
        });
    }
}
