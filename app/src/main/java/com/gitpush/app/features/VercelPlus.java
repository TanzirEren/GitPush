package com.gitpush.app.features;

import com.gitpush.app.FeatureActivity;
import com.gitpush.app.GitPushApp;
import com.gitpush.app.Transfers;
import com.gitpush.app.data.ApiException;
import com.gitpush.app.data.Store;
import com.gitpush.app.data.TelegramApi;
import com.gitpush.app.data.VercelApi;
import com.gitpush.app.data.VercelDeployer;
import com.gitpush.app.ui.Form;
import com.gitpush.app.ui.LogViewer;
import com.gitpush.app.ui.Ui;
import com.gitpush.app.ui.VercelPro;
import com.gitpush.app.ui.VercelTools;
import com.gitpush.app.util.TelegramKit;
import com.gitpush.app.util.VercelKit;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** v2.5.0 Vercel screens: accounts, DNS, routing/crons (vercel.json in the repo), firewall, activity, API inspector, Telegram bots. */
public final class VercelPlus {
    private VercelPlus() {}

    static Store store() { return GitPushApp.get().state.store; }

    // ============================================================================================ accounts
    public static class Accounts extends VercelFeatures.Base {
        @Override public String title() { return "Vercel accounts"; }
        @Override public String subtitle() { return "Tokens are encrypted on this device"; }
        @Override public boolean canAdd() { return true; }
        @Override public String icon() { return "👤"; }
        @Override public String empty() { return "No Vercel account yet. Tap ＋ and paste an access token (vercel.com/account/tokens)."; }

        @Override public List<Row> load() {
            List<Store.VAccount> l = store().vercelAccounts();
            List<Row> out = new ArrayList<>();
            int act = store().vercelActiveIndex();
            for (int i = 0; i < l.size(); i++) {
                Store.VAccount x = l.get(i);
                out.add(new Row(x.name, "Scope: " + x.teamName + "  ·  token …" + x.token.substring(Math.max(0, x.token.length() - 4)), i == act ? "Active" : "", null));
            }
            return out;
        }

        @Override public void onAdd() { VercelTools.addAccount(a, a::reload); }

        @Override public void onRow(final Row r) {
            final int idx = shownIndex(r);
            Ui.pickList(a, r.title, new String[]{"✔  Use this account", "👥  Choose team / scope", "🩺  Test connection", "✏  Rename", "🗑  Remove"}, i -> {
                if (i == 0) { store().vercelSwitch(idx); Ui.toast(a, "Switched to " + r.title); a.reload(); }
                else if (i == 1) { store().vercelSwitch(idx); VercelTools.chooseTeam(a, a::reload); }
                else if (i == 2) { store().vercelSwitch(idx); a.run(() -> v().user(), u -> Ui.toast(a, "OK – " + (u == null ? "connected" : u.optString("username", u.optString("email"))))); }
                else if (i == 3) Ui.prompt(a, "Rename account", "Name", r.title, n -> { store().vercelRename(idx, n); a.reload(); });
                else Ui.confirmDanger(a, "Remove " + r.title + "?", "Its token is deleted from this device (the token itself stays valid on Vercel – revoke it there if needed).", "Remove", () -> { store().vercelRemove(idx); a.reload(); });
            });
        }

        private int shownIndex(Row r) {
            List<Store.VAccount> l = store().vercelAccounts();
            for (int i = 0; i < l.size(); i++) if (l.get(i).name.equals(r.title)) return i;
            return 0;
        }
    }

    // ============================================================================================ DNS records
    public static class Dns extends VercelFeatures.Base {
        String domain() { return a.owner; }
        @Override public String title() { return "DNS records"; }
        @Override public String subtitle() { return domain(); }
        @Override public boolean canAdd() { return true; }
        @Override public boolean hasMenu() { return true; }
        @Override public String icon() { return "🌐"; }
        @Override public String empty() { return "No DNS records. (Only domains using Vercel nameservers can be edited here.)"; }

        @Override public List<Row> load() throws Exception {
            JSONArray arr;
            try { arr = v().dnsRecords(domain()); }
            catch (ApiException e) { throw new Exception(e.getMessage() + "\n\nDNS records can only be managed here for domains whose nameservers point to Vercel. For other domains, edit the records at your DNS host/registrar."); }
            List<Row> out = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject r = arr.optJSONObject(i);
                if (r == null) continue;
                String name = s(r, "name").isEmpty() ? "@" : s(r, "name");
                out.add(new Row(s(r, "type") + "  " + name, s(r, "value") + (r.optInt("mxPriority") > 0 ? "  (priority " + r.optInt("mxPriority") + ")" : "") + "  ·  TTL " + (r.optInt("ttl") == 0 ? "auto" : String.valueOf(r.optInt("ttl"))), s(r, "type"), r));
            }
            return out;
        }

        @Override public void menu() { Ui.pickList(a, "DNS", new String[]{"🌐  Open in Vercel dashboard", "📋  Copy all records"}, i -> {
            if (i == 0) VercelPro.dashboard(a, "", "");
            else a.run(() -> v().dnsRecords(domain()), arr -> { StringBuilder sb = new StringBuilder(); for (int k = 0; k < arr.length(); k++) { JSONObject r = arr.optJSONObject(k); sb.append(s(r, "type")).append('\t').append(s(r, "name").isEmpty() ? "@" : s(r, "name")).append('\t').append(s(r, "value")).append('\n'); } Ui.copy(a, "dns", sb.toString()); Ui.toast(a, "Copied"); });
        }); }

        @Override public void onAdd() {
            Form.show(a, "Add DNS record", "🌐", "Add", Form.list(Form.choice("t", "Type", VercelKit.DNS_TYPES, 0), Form.text("n", "Name (blank or @ = root)", "").plain(), Form.text("v", "Value", "").plain(),
                    Form.number("ttl", "TTL seconds (60–2147483647)", "60"), Form.number("mx", "MX priority (MX only)", "10")), m -> {
                final String type = m.get("t"), name = m.get("n").trim().equals("@") ? "" : m.get("n").trim(), value = m.get("v").trim();
                String problem = VercelKit.dnsProblem(type, name, value);
                if (problem != null) { Ui.toast(a, problem); return; }
                a.act(() -> {
                    JSONObject b = new JSONObject().put("type", type).put("name", name).put("value", value);
                    int ttl = 60;
                    try { ttl = Integer.parseInt(m.get("ttl").trim()); } catch (Exception ignored) { }
                    b.put("ttl", Math.max(60, ttl));
                    if (type.equals("MX")) b.put("mxPriority", m.get("mx").trim().isEmpty() ? 10 : Integer.parseInt(m.get("mx").trim()));
                    v().addDns(domain(), b);
                    return "";
                }, "Record added");
            });
        }

        @Override public void onRow(final Row r) {
            Ui.pickList(a, r.title, new String[]{"📋  Copy value", "🗑  Delete record"}, i -> {
                if (i == 0) { Ui.copy(a, "value", s(r.j, "value")); Ui.toast(a, "Copied"); }
                else Ui.confirmDanger(a, "Delete record?", r.title + "\n" + s(r.j, "value"), "Delete", () -> a.act(() -> { v().removeDns(domain(), s(r.j, "id")); return ""; }, "Deleted"));
            });
        }
    }

    // ============================================================================================ routing + crons (vercel.json in the linked repo)
    public static class Routing extends VercelFeatures.Base {
        private JSONObject cfg = new JSONObject();
        private String sha, owner = "", repoName = "", branch = "";

        @Override public String title() { return "Routing & crons"; }
        @Override public String subtitle() { return pname() + " · vercel.json"; }
        @Override public String[] filters() { return new String[]{"Redirects", "Rewrites", "Headers", "Crons", "Raw"}; }
        @Override public boolean canAdd() { return true; }
        @Override public boolean hasMenu() { return true; }
        @Override public String icon() { return "🔀"; }
        @Override public String empty() { return "Nothing configured here yet. Tap ＋. Changes are committed to vercel.json in your repo and take effect on the next deployment."; }

        private static final String[] KEYS = {"redirects", "rewrites", "headers", "crons"};

        @Override public List<Row> load() throws Exception {
            JSONObject p = v().project(pid());
            JSONObject link = o(p, "link");
            owner = s(link, "org"); repoName = s(link, "repo"); branch = s(link, "productionBranch");
            if (repoName.isEmpty()) throw new Exception("This project is not linked to a GitHub repo.\nVercel's API cannot edit redirects, rewrites, headers or crons – they live in vercel.json. Link a repo (project ⋯ → Git & runtime) so GitPush can commit vercel.json for you, or deploy a vercel.json file with \"Deploy from phone\".");
            if (branch.isEmpty()) branch = a.api.repo(owner, repoName).defaultBranch;
            try { com.gitpush.app.data.Models.FileData f = a.api.file(owner, repoName, "vercel.json", branch); sha = f.sha; cfg = new JSONObject(new String(f.bytes, "UTF-8")); }
            catch (ApiException e) { if (e.code != 404) throw e; sha = null; cfg = new JSONObject(); }
            List<Row> out = new ArrayList<>();
            if (filter == 4) { out.add(new Row("vercel.json", cfg.length() == 0 ? "(file does not exist yet)" : pretty(cfg), sha == null ? "new" : "", cfg)); return out; }
            JSONArray arr = cfg.optJSONArray(KEYS[filter]);
            if (arr == null) return out;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject r = arr.optJSONObject(i);
                if (r == null) continue;
                if (filter == 0) out.add(new Row(s(r, "source") + "  →  " + s(r, "destination"), (r.optBoolean("permanent") || r.optInt("statusCode") == 308 || r.optInt("statusCode") == 301 ? "permanent (308)" : "temporary (307)"), "", r));
                else if (filter == 1) out.add(new Row(s(r, "source") + "  →  " + s(r, "destination"), "rewrite (URL stays the same)", "", r));
                else if (filter == 2) { JSONArray hs = r.optJSONArray("headers"); StringBuilder sb = new StringBuilder(); if (hs != null) for (int k = 0; k < hs.length(); k++) sb.append(s(hs.optJSONObject(k), "key")).append(": ").append(s(hs.optJSONObject(k), "value")).append('\n'); out.add(new Row(s(r, "source"), sb.toString().trim(), "", r)); }
                else out.add(new Row(s(r, "path"), s(r, "schedule") + "  ·  " + VercelKit.cronHuman(s(r, "schedule")), "", r));
            }
            return out;
        }

        interface Th { void run(Map<String, String> m) throws Exception; }
        private Ui.Cb<Map<String, String>> safe(final Th th) { return m -> { try { th.run(m); } catch (Exception e) { Ui.toast(a, e.getMessage()); } }; }

        private static String pretty(JSONObject j) { try { return j.toString(2).replace("\\/", "/"); } catch (Exception e) { return j.toString(); } }

        private void commit(final JSONObject next, final String msg) {
            a.act(() -> {
                a.api.putText(owner, repoName, "vercel.json", msg, branch, sha, pretty(next) + "\n");
                return "";
            }, "Committed to " + owner + "/" + repoName + " – Vercel will redeploy");
        }

        @Override public void menu() {
            Ui.pickList(a, "vercel.json", new String[]{"📋  Copy vercel.json", "🌐  Open project in Vercel dashboard"}, i -> {
                if (i == 0) { Ui.copy(a, "vercel.json", pretty(cfg)); Ui.toast(a, "Copied"); }
                else VercelPro.dashboard(a, pname(), "settings");
            });
        }

        @Override public void onAdd() {
            if (repoName.isEmpty()) { Ui.toast(a, "Link a GitHub repo first"); return; }
            if (filter == 4) { Ui.toast(a, "Use the other tabs to add rules"); return; }
            edit(-1, new JSONObject());
        }

        private void edit(final int idx, final JSONObject cur) {
            final String key = KEYS[filter];
            if (filter == 0) Form.show(a, "Redirect", "🔀", "Save", Form.list(Form.text("s", "Source (/old or /blog/:slug)", s(cur, "source")).plain(), Form.text("d", "Destination (/new or https://…)", s(cur, "destination")).plain(),
                    Form.toggle("p", "Permanent (308) – cached by browsers", cur.length() == 0 || cur.optBoolean("permanent", true))), safe(m -> {
                if (!VercelKit.validRoute(m.get("s").trim()) || m.get("d").trim().isEmpty()) { Ui.toast(a, "Source must start with / and destination is required"); return; }
                save(key, idx, new JSONObject().put("source", m.get("s").trim()).put("destination", m.get("d").trim()).put("permanent", "true".equals(m.get("p"))), "redirect");
            }));
            else if (filter == 1) Form.show(a, "Rewrite", "🔀", "Save", Form.list(Form.text("s", "Source (/api/:path*)", s(cur, "source")).plain(), Form.text("d", "Destination (path or https://…)", s(cur, "destination")).plain()), safe(m -> {
                if (!VercelKit.validRoute(m.get("s").trim()) || m.get("d").trim().isEmpty()) { Ui.toast(a, "Source must start with / and destination is required"); return; }
                save(key, idx, new JSONObject().put("source", m.get("s").trim()).put("destination", m.get("d").trim()), "rewrite");
            }));
            else if (filter == 2) {
                StringBuilder init = new StringBuilder();
                JSONArray hs = cur.optJSONArray("headers");
                if (hs != null) for (int k = 0; k < hs.length(); k++) init.append(s(hs.optJSONObject(k), "key")).append(": ").append(s(hs.optJSONObject(k), "value")).append('\n');
                Form.show(a, "Headers", "🔀", "Save", Form.list(Form.text("s", "Path pattern (/(.*) = everything)", s(cur, "source").isEmpty() ? "/(.*)" : s(cur, "source")).plain(), Form.multi("h", "One header per line: Name: value", init.toString().trim())), safe(m -> {
                    JSONArray arr = new JSONArray();
                    for (String line : m.get("h").split("\n")) { int c = line.indexOf(':'); if (c > 0 && !line.substring(0, c).trim().isEmpty()) arr.put(new JSONObject().put("key", line.substring(0, c).trim()).put("value", line.substring(c + 1).trim())); }
                    if (!VercelKit.validRoute(m.get("s").trim()) || arr.length() == 0) { Ui.toast(a, "Need a path starting with / and at least one header"); return; }
                    save(key, idx, new JSONObject().put("source", m.get("s").trim()).put("headers", arr), "headers");
                }));
            } else Form.show(a, "Cron job", "⏱", "Save", Form.list(Form.text("p", "Path of the function (/api/cron)", s(cur, "path")).plain(), Form.text("c", "Schedule (5 fields, UTC) e.g. 0 5 * * *", s(cur, "schedule")).plain()), safe(m -> {
                if (!VercelKit.validRoute(m.get("p").trim())) { Ui.toast(a, "Path must start with /"); return; }
                if (!VercelKit.validCron(m.get("c"))) { Ui.toast(a, "Invalid schedule. Use 5 numeric fields: minute hour day month weekday"); return; }
                save(key, idx, new JSONObject().put("path", m.get("p").trim()).put("schedule", m.get("c").trim().replaceAll("\\s+", " ")), "cron job (" + VercelKit.cronHuman(m.get("c")) + ")");
            }));
        }

        private void save(String key, int idx, JSONObject rule, String what) throws Exception {
            JSONObject next = new JSONObject(cfg.toString());
            JSONArray arr = next.optJSONArray(key);
            if (arr == null) arr = new JSONArray();
            if (idx >= 0) arr.put(idx, rule); else arr.put(rule);
            next.put(key, arr);
            commit(next, (idx >= 0 ? "Update " : "Add ") + what + " in vercel.json");
        }

        @Override public void onRow(final Row r) {
            if (filter == 4) { LogViewer.text(a, "vercel.json", pretty(cfg)); return; }
            final int idx = indexOf(r);
            Ui.pickList(a, r.title, new String[]{"✏  Edit", "🗑  Delete"}, i -> {
                if (i == 0) edit(idx, r.j);
                else Ui.confirmDanger(a, "Delete rule?", r.title, "Delete & commit", () -> {
                    try {
                        JSONObject next = new JSONObject(cfg.toString());
                        JSONArray old = next.optJSONArray(KEYS[filter]), neu = new JSONArray();
                        for (int k = 0; old != null && k < old.length(); k++) if (k != idx) neu.put(old.opt(k));
                        if (neu.length() == 0) next.remove(KEYS[filter]); else next.put(KEYS[filter], neu);
                        commit(next, "Remove rule from vercel.json");
                    } catch (Exception e) { Ui.toast(a, e.getMessage()); }
                });
            });
        }

        private int indexOf(Row r) {
            JSONArray arr = cfg.optJSONArray(KEYS[filter]);
            for (int i = 0; arr != null && i < arr.length(); i++) if (arr.optJSONObject(i) == r.j || (arr.optJSONObject(i) != null && arr.optJSONObject(i).toString().equals(r.j.toString()))) return i;
            return -1;
        }
    }

    // ============================================================================================ firewall
    public static class Firewall extends VercelFeatures.Base {
        @Override public String title() { return "Firewall"; }
        @Override public String icon() { return "🛡"; }
        @Override public String empty() { return "Nothing to show."; }

        @Override public List<Row> load() throws Exception {
            JSONObject p = v().project(pid());
            boolean attack = o(p, "security").optBoolean("attackModeEnabled");
            List<Row> out = new ArrayList<>();
            out.add(new Row("Attack Challenge Mode", attack ? "ON – every visitor must pass a challenge. Tap to turn off." : "OFF – tap to turn on during an attack (blocks bots, may affect API clients/webhooks).", attack ? "On" : "Off", null));
            try {
                JSONObject cfg = v().firewall(pid());
                JSONArray rules = cfg.optJSONArray("rules");
                if (rules != null) for (int i = 0; i < rules.length(); i++) {
                    JSONObject r = rules.optJSONObject(i);
                    if (r == null) continue;
                    JSONObject act = o(r, "action");
                    out.add(new Row(s(r, "name").isEmpty() ? "Rule " + (i + 1) : s(r, "name"), (s(r, "description").isEmpty() ? "" : s(r, "description") + "\n") + "action: " + (s(act, "mitigate").isEmpty() ? s(act, "type") : s(o(act, "mitigate"), "action")), r.optBoolean("active", true) ? "Active" : "Off", r));
                }
                JSONArray ips = cfg.optJSONArray("ips");
                if (ips != null) for (int i = 0; i < ips.length(); i++) { JSONObject r = ips.optJSONObject(i); if (r != null) out.add(new Row("IP " + s(r, "ip"), s(r, "action") + (s(r, "hostname").isEmpty() ? "" : " · " + s(r, "hostname")), "IP rule", r)); }
            } catch (ApiException e) { out.add(new Row("Firewall rules", "Not readable with this token/plan: " + e.getMessage() + "\nOpen the dashboard to manage custom rules.", "Dashboard", null)); }
            return out;
        }

        @Override public void onRow(final Row r) {
            if (r.j == null && r.title.startsWith("Attack")) {
                final boolean on = !"On".equals(r.pill);
                Ui.confirm(a, on ? "Turn on Attack Challenge Mode?" : "Turn it off?", on ? "All visitors get a security check. Use only while under attack." : "Normal traffic resumes.", on ? "Turn on" : "Turn off", () -> a.act(() -> { v().attackMode(pid(), on); return ""; }, on ? "Attack mode ON" : "Attack mode OFF"));
            } else if (r.j == null) VercelPro.dashboard(a, pname(), "firewall");
            else LogViewer.text(a, r.title, r.j.toString().length() > 3000 ? r.j.toString().substring(0, 3000) : r.j.toString());
        }
    }

    // ============================================================================================ activity / notifications
    public static class Events extends VercelFeatures.Base {
        @Override public String title() { return "Activity"; }
        @Override public String subtitle() { return pid().isEmpty() ? "Account activity · " + a.st().store.vercelTeamName() : pname(); }
        @Override public String[] filters() { return new String[]{"All", "Deployments", "Domains", "Env & project", "Security"}; }
        @Override public boolean hasMenu() { return true; }
        @Override public String icon() { return "🔔"; }
        @Override public String empty() { return "No activity found (the token needs access to the team's audit events)."; }

        @Override public List<Row> load() throws Exception {
            JSONArray arr = v().events(pid(), 100);
            List<Row> out = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject e = arr.optJSONObject(i);
                if (e == null) continue;
                String type = s(e, "type").toLowerCase(java.util.Locale.ROOT);
                boolean ok = filter == 0 || (filter == 1 && type.contains("deployment")) || (filter == 2 && (type.contains("domain") || type.contains("alias") || type.contains("dns"))) || (filter == 3 && (type.contains("env") || type.contains("project"))) || (filter == 4 && (type.contains("token") || type.contains("login") || type.contains("firewall") || type.contains("security") || type.contains("member")));
                if (!ok) continue;
                String text = s(e, "text").isEmpty() ? s(e, "type") : s(e, "text");
                out.add(new Row(text, Ui.ago(e.optLong("createdAt")) + "  ·  " + s(e, "type"), type.contains("error") || type.contains("fail") ? "Failed" : "", e));
            }
            return out;
        }

        @Override public void menu() {
            Ui.pickList(a, "Notifications", new String[]{"🔔  Notify me when the next deployment finishes…", "📜  Open Transfers (watchers + history)"}, i -> {
                if (i == 0) VercelTools.pickProject(a, (id, name) -> { VercelPro.watchNext(id, name); Ui.toast(a, "You'll get a notification when the next deployment of " + name + " finishes"); });
                else a.startActivity(new android.content.Intent(a, com.gitpush.app.TransfersActivity.class));
            });
        }

        @Override public void onRow(Row r) { LogViewer.text(a, "Event", r.title + "\n\n" + r.sub + "\n\n" + r.j.toString().replace("\\/", "/")); }
    }

    // ============================================================================================ API inspector
    public static class Inspector extends VercelFeatures.Base {
        static final class Entry { String method, path, body, resp, headers; int code; long ms, at; }
        static final List<Entry> HISTORY = new ArrayList<>();

        @Override public String title() { return "API inspector"; }
        @Override public String subtitle() { return "api.vercel.com · your token never leaves the device except to Vercel"; }
        @Override public boolean canAdd() { return true; }
        @Override public String icon() { return "💻"; }
        @Override public String empty() { return "No requests yet. Tap ＋ to try e.g. GET /v9/projects?limit=3"; }

        @Override public List<Row> load() {
            List<Row> out = new ArrayList<>();
            for (int i = HISTORY.size() - 1; i >= 0; i--) { Entry e = HISTORY.get(i); out.add(new Row(e.method + " " + e.path, e.ms + " ms  ·  " + Ui.ago(e.at), String.valueOf(e.code), null)); }
            return out;
        }

        @Override public void onAdd() { request("GET", "/v2/user", ""); }

        private void request(String method, String path, String body) {
            final String[] ms = {"GET", "POST", "PATCH", "PUT", "DELETE"};
            int mi = 0;
            for (int i = 0; i < ms.length; i++) if (ms[i].equals(method)) mi = i;
            Form.show(a, "API request", "💻", "Send", Form.list(Form.choice("m", "Method", ms, mi), Form.text("p", "Path (e.g. /v9/projects)", path).plain(), Form.multi("b", "JSON body (POST/PATCH/PUT)", body)), m -> {
                final String me = m.get("m"), pa = m.get("p").trim(), bo = m.get("b");
                if (!pa.startsWith("/")) { Ui.toast(a, "Path must start with /"); return; }
                Runnable send = () -> a.async2(() -> v().raw(me, pa, bo), r -> {
                    Entry e = new Entry(); e.method = me; e.path = pa; e.body = bo; e.resp = r.body; e.headers = r.headers; e.code = r.code; e.ms = r.ms; e.at = System.currentTimeMillis();
                    HISTORY.add(e);
                    while (HISTORY.size() > 30) HISTORY.remove(0);
                    a.reload();
                    show(e);
                }, ex -> Ui.toast(a, a.err(ex)));
                if (me.equals("GET")) send.run();
                else Ui.confirmDanger(a, me + " " + pa, "This sends a real " + me + " request to your Vercel account.", "Send", send);
            });
        }

        private void show(Entry e) { LogViewer.show(a, e.code + " · " + e.method + " " + e.path + " · " + e.ms + " ms", (e.headers.isEmpty() ? "" : e.headers + "\n") + e.resp, false); }

        @Override public void onRow(final Row r) {
            final Entry e = HISTORY.get(HISTORY.size() - 1 - indexOf(r));
            Ui.pickList(a, r.title, new String[]{"👁  View response", "🔄  Run again / edit", "📋  Copy as curl", "📋  Copy response (redacted)"}, i -> {
                if (i == 0) show(e);
                else if (i == 1) request(e.method, e.path, e.body == null ? "" : e.body);
                else if (i == 2) { Ui.copy(a, "curl", "curl -X " + e.method + " -H \"Authorization: Bearer $VERCEL_TOKEN\" " + ((e.body == null || e.body.trim().isEmpty() || e.method.equals("GET")) ? "" : "-H \"Content-Type: application/json\" -d '" + e.body.replace("'", "'\\''") + "' ") + "\"https://api.vercel.com" + e.path + "\""); Ui.toast(a, "Copied (token placeholder only)"); }
                else { Ui.copy(a, "response", VercelKit.redact(e.resp, store().vercelToken())); Ui.toast(a, "Copied"); }
            });
        }

        private int indexOf(Row r) { int n = 0; List<Row> rows = load(); for (int i = 0; i < rows.size(); i++) if (rows.get(i).title.equals(r.title) && rows.get(i).sub.equals(r.sub)) return i; return n; }
    }

    // ============================================================================================ Telegram bots
    public static class Telegram extends VercelFeatures.Base {
        @Override public String title() { return "Telegram bots"; }
        @Override public String subtitle() { return "Webhook bots on Vercel Functions"; }
        @Override public boolean canAdd() { return true; }
        @Override public boolean hasMenu() { return true; }
        @Override public String icon() { return "🤖"; }
        @Override public String empty() { return "No bots yet. Tap ＋ to add a bot token from @BotFather, or ⋯ → Deployment wizard."; }

        static JSONArray bots() { try { return new JSONArray(store().tgBots()); } catch (Exception e) { return new JSONArray(); } }
        static void save(JSONArray a) { store().tgBots(a.toString()); }

        @Override public List<Row> load() {
            JSONArray b = bots();
            List<Row> out = new ArrayList<>();
            for (int i = 0; i < b.length(); i++) {
                JSONObject x = b.optJSONObject(i);
                out.add(new Row("@" + s(x, "username"), (s(x, "project").isEmpty() ? "no Vercel project yet" : "project " + s(x, "project")) + "  ·  token " + TelegramKit.mask(s(x, "token")), s(x, "webhook").isEmpty() ? "No webhook" : "Webhook", x));
            }
            return out;
        }

        @Override public void menu() {
            Ui.pickList(a, "Telegram bots", new String[]{"🚀  Deployment wizard (new bot project)", "📖  How it works & limits"}, i -> {
                if (i == 0) wizard(null);
                else LogViewer.text(a, "Telegram on Vercel", "Vercel Functions are request-driven: Telegram calls your webhook (HTTPS POST) for every message, your function replies, and it stops. There is no permanent polling loop and no always-running process on Vercel.\n\nConsequences:\n• Every update must finish within the function time limit (this template sets 10 s).\n• Use a webhook secret (X-Telegram-Bot-Api-Secret-Token) – the wizard generates one and stores it as a sensitive env var.\n• Env changes need a redeploy.\n• For long jobs, answer fast and hand the work to a queue/cron.\n• The webhook URL must be publicly reachable: keep Vercel Authentication OFF for production.\n\nYour bot token is stored encrypted on this device and sent only to Telegram and to your Vercel project's env vars.");
            });
        }

        @Override public void onAdd() {
            Form.show(a, "Add bot", "🤖", "Add", Form.list(Form.secret("t", "Bot token from @BotFather")), m -> {
                final String tok = m.get("t").trim();
                if (!TelegramKit.validToken(tok)) { Ui.toast(a, "That doesn't look like a bot token (123456:ABC…)"); return; }
                a.run(() -> new TelegramApi(tok).me(), me -> { addBot(tok, me.optString("username")); a.reload(); Ui.toast(a, "Added @" + me.optString("username")); });
            });
        }

        static void addBot(String tok, String username) {
            JSONArray b = bots();
            try {
                for (int i = 0; i < b.length(); i++) if (b.optJSONObject(i).optString("token").equals(tok)) return;
                b.put(new JSONObject().put("username", username).put("token", tok).put("project", "").put("secret", "").put("webhook", ""));
            } catch (Exception ignored) { }
            save(b);
        }

        static void update(String token, String key, String val) {
            JSONArray b = bots();
            try { for (int i = 0; i < b.length(); i++) if (b.optJSONObject(i).optString("token").equals(token)) b.optJSONObject(i).put(key, val); } catch (Exception ignored) { }
            save(b);
        }

        @Override public void onRow(final Row r) {
            Ui.pickList(a, "@" + s(r.j, "username"), new String[]{"🎛  Bot control center (35 tools)", "⚙  Quick actions (webhook, test, remove…)"}, k -> {
                if (k == 0) FeatureActivity.open(a, "vtgbot", s(r.j, "username"), "");
                else classic(r);
            });
        }

        private void classic(final Row r) {
            final String tok = s(r.j, "token"), user = s(r.j, "username"), project = s(r.j, "project"), secret = s(r.j, "secret");
            Ui.pickList(a, "@" + user, new String[]{"ℹ  Webhook status & troubleshooting", "🔗  Set webhook…", "⛔  Delete webhook", "💬  Send test message…", "📋  Set default commands", "🚀  Deploy / redeploy template…", "💻  Runtime logs of the project", "🗑  Remove bot from this app"}, i -> {
                final TelegramApi t = new TelegramApi(tok);
                if (i == 0) a.run(() -> t.webhookInfo(), j -> LogViewer.text(a, "@" + user + " webhook", TelegramKit.troubleshoot(s(j, "url"), j.optInt("pending_update_count"), s(j, "last_error_message"), j.optLong("last_error_date") > 0 ? Ui.ago(j.optLong("last_error_date") * 1000) : "")));
                else if (i == 1) setWebhook(r.j);
                else if (i == 2) Ui.confirm(a, "Delete webhook?", "The bot stops receiving messages until a webhook is set again.", "Delete", () -> a.run(() -> { t.deleteWebhook(false); return ""; }, x -> { update(tok, "webhook", ""); a.reload(); Ui.toast(a, "Webhook deleted"); }));
                else if (i == 3) Form.show(a, "Test message", "💬", "Send", Form.list(Form.text("c", "Chat id (send /id to the bot, or use your numeric id)", "").plain(), Form.multi("m", "Message", "Hello from GitPush 👋")), m -> a.run(() -> { t.send(m.get("c").trim(), m.get("m")); return ""; }, x -> Ui.toast(a, "Sent")));
                else if (i == 4) a.run(() -> { t.setCommands(new String[][]{{"start", "Say hello"}, {"help", "List commands"}, {"ping", "Health check"}, {"id", "Show your chat id"}, {"echo", "Repeat a text"}}); return ""; }, x -> Ui.toast(a, "Commands updated"));
                else if (i == 5) wizard(r.j);
                else if (i == 6) {
                    if (project.isEmpty()) { Ui.toast(a, "This bot has no Vercel project yet"); return; }
                    a.run(() -> v().deployments(project, "production", 1), arr -> { if (arr.length() == 0) Ui.toast(a, "No production deployment"); else VercelPro.runtimeLogs(a, project, VercelPro.depId(arr.optJSONObject(0)), project); });
                }
                else Ui.confirmDanger(a, "Remove @" + user + "?", "Deletes the token from this device only. The webhook and Vercel project stay as they are.", "Remove", () -> { JSONArray b = bots(), n = new JSONArray(); for (int k = 0; k < b.length(); k++) if (!b.optJSONObject(k).optString("token").equals(tok)) n.put(b.opt(k)); save(n); a.reload(); });
            });
        }

        private void setWebhook(final JSONObject bot) {
            final String tok = s(bot, "token"), project = s(bot, "project");
            String guess = project.isEmpty() ? "" : TelegramKit.webhookUrl(project + ".vercel.app");
            Form.show(a, "Set webhook", "🔗", "Set", Form.list(Form.text("u", "Webhook URL (https://…/api/webhook)", guess).plain(), Form.text("s", "Secret token (must equal TELEGRAM_WEBHOOK_SECRET)", s(bot, "secret")).plain()), m -> {
                final String u = m.get("u").trim(), sec = m.get("s").trim();
                if (!TelegramKit.validWebhookUrl(u)) { Ui.toast(a, "URL must be https:// without spaces"); return; }
                if (sec.isEmpty() || !sec.matches("[A-Za-z0-9_-]{1,256}")) { Ui.toast(a, "Secret: 1–256 chars A-Z a-z 0-9 _ -"); return; }
                a.run(() -> { new TelegramApi(tok).setWebhook(u, sec); return ""; }, x -> { update(tok, "webhook", u); update(tok, "secret", sec); a.reload(); Ui.toast(a, "Webhook set"); });
            });
        }

        /** Guided deployment: bot → project → env vars → template deploy → webhook → check. [existing] may be null. */
        private void wizard(final JSONObject existing) {
            if (!v().connected()) { VercelTools.connect(a, null); return; }
            if (existing != null) wizardName(s(existing, "token"), s(existing, "username"), s(existing, "project"), s(existing, "secret"));
            else Form.show(a, "Step 1 · Bot token", "🤖", "Next", Form.list(Form.secret("t", "Bot token from @BotFather")), m -> {
                final String tok = m.get("t").trim();
                if (!TelegramKit.validToken(tok)) { Ui.toast(a, "That doesn't look like a bot token (123456:ABC…)"); return; }
                a.run(() -> new TelegramApi(tok).me(), me -> { addBot(tok, me.optString("username")); wizardName(tok, me.optString("username"), "", ""); });
            });
        }

        private void wizardName(final String tok, final String user, final String project, final String secret0) {
            Form.show(a, "Step 2 · Vercel project", "🚀", "Deploy", Form.list(Form.text("n", "Project name", project.isEmpty() ? VercelKit.projectSlug("tg-" + user) : project).plain()), m -> {
                final String name = VercelKit.projectSlug(m.get("n"));
                if (name.isEmpty()) { Ui.toast(a, "Enter a project name"); return; }
                final String secret = secret0.isEmpty() ? TelegramKit.newSecret() : secret0;
                Ui.confirm(a, "Deploy @" + user + "?", "GitPush will:\n1. create/update project \"" + name + "\"\n2. save TELEGRAM_BOT_TOKEN and TELEGRAM_WEBHOOK_SECRET as sensitive env vars\n3. upload the bot template (Node.js, webhook mode)\n4. wait for the build\n5. register the webhook with Telegram\n\nIt runs in the background – watch Transfers.", "Start", () -> {
                    final VercelApi api = v();
                    Transfers.submit("Telegram", "@" + user + " → " + name, t -> {
                        VercelDeployer.Spec sp = new VercelDeployer.Spec();
                        sp.name = name; sp.target = "production"; sp.framework = "other";
                        for (Map.Entry<String, String> f : TelegramKit.template(user).entrySet()) {
                            final byte[] bytes = f.getValue().getBytes("UTF-8");
                            sp.files.add(new VercelDeployer.Item(f.getKey(), bytes.length, () -> new java.io.ByteArrayInputStream(bytes)));
                        }
                        List<String> all = new ArrayList<>();
                        all.add("production"); all.add("preview");
                        sp.envs.add(new VercelDeployer.Env("TELEGRAM_BOT_TOKEN", tok, "sensitive", all));
                        sp.envs.add(new VercelDeployer.Env("TELEGRAM_WEBHOOK_SECRET", secret, "sensitive", all));
                        JSONObject dep = VercelDeployer.deploy(t, api, sp);
                        String host = dep.optString("_host"), url = TelegramKit.webhookUrl(host);
                        update(tok, "project", name); update(tok, "secret", secret);
                        t.note = "Checking " + url + "…";
                        int code = VercelApi.status(url);
                        if (code != 200) { t.note = "Deployed, but " + url + " answered " + code + (code == 401 || code == 403 ? " – Vercel Authentication is probably ON for production. Turn it off (project ⋯ → Vercel Authentication), then use \"Set webhook\"." : ". Use \"Set webhook\" once it returns 200."); return; }
                        TelegramApi tg = new TelegramApi(tok);
                        tg.setWebhook(url, secret);
                        try { tg.setCommands(new String[][]{{"start", "Say hello"}, {"help", "List commands"}, {"ping", "Health check"}, {"id", "Show your chat id"}, {"echo", "Repeat a text"}}); } catch (Exception ignored) { }
                        update(tok, "webhook", url);
                        t.note = "Live: @" + user + " is connected to " + url + "\nSend /start to the bot.";
                    });
                    Ui.toast(a, "Deploying in the background – see Transfers");
                    a.startActivity(new android.content.Intent(a, com.gitpush.app.TransfersActivity.class));
                });
            });
        }
    }
}
