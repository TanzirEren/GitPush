package com.gitpush.app.util;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** v2.6.0 pure logic: Vercel project tools and Telegram bot control. No Android classes, no org.json (JVM-testable). */
public final class ProKit {
    private ProKit() {}

    // =============================================================== Vercel: deployments
    public static final class Dep {
        public String id = "", target = "", state = "", branch = "";
        public long created, ready;
        public boolean current;
        public Dep() {}
        public Dep(String id, String target, String state, long created, boolean current) { this.id = id; this.target = target; this.state = state; this.created = created; this.current = current; }
    }

    /** Ids to delete: never the live (current) one; keeps the newest [keep] per target; only deployments older than [days]. */
    public static List<String> cleanupIds(List<Dep> deps, int keep, int days, boolean previewsOnly, boolean failedOnly, long now) {
        List<Dep> sorted = new ArrayList<>(deps);
        Collections.sort(sorted, new Comparator<Dep>() { public int compare(Dep a, Dep b) { return Long.compare(b.created, a.created); } });
        Map<String, Integer> seen = new LinkedHashMap<>();
        List<String> out = new ArrayList<>();
        long limit = now - days * 86400000L;
        for (Dep d : sorted) {
            String t = d.target == null || d.target.isEmpty() ? "preview" : d.target;
            int n = seen.containsKey(t) ? seen.get(t) : 0;
            seen.put(t, n + 1);
            if (d.current) continue;
            if (previewsOnly && t.equals("production")) continue;
            if (failedOnly && !("ERROR".equals(d.state) || "CANCELED".equals(d.state))) continue;
            if (n < keep) continue;
            if (d.created > limit) continue;
            out.add(d.id);
        }
        return out;
    }

    public static final class Stats { public int total, ready, error, canceled; public long avgMs, medianMs, maxMs; public int ratePct; }

    public static Stats stats(List<Dep> deps) {
        Stats s = new Stats();
        List<Long> times = new ArrayList<>();
        for (Dep d : deps) {
            s.total++;
            if ("READY".equals(d.state)) s.ready++; else if ("ERROR".equals(d.state)) s.error++; else if ("CANCELED".equals(d.state)) s.canceled++;
            if ("READY".equals(d.state) && d.ready > d.created) times.add(d.ready - d.created);
        }
        int finished = s.ready + s.error;
        s.ratePct = finished == 0 ? 0 : Math.round(100f * s.ready / finished);
        if (!times.isEmpty()) {
            Collections.sort(times);
            long sum = 0;
            for (long t : times) sum += t;
            s.avgMs = sum / times.size();
            s.medianMs = times.get(times.size() / 2);
            s.maxMs = times.get(times.size() - 1);
        }
        return s;
    }

    public static String secs(long ms) { return ms <= 0 ? "–" : ms < 60000 ? (ms / 1000) + "s" : (ms / 60000) + "m " + ((ms / 1000) % 60) + "s"; }

    /** Groups deployments by branch: "branch  ·  n deploys  ·  last STATE". Newest first. */
    public static List<String> branchSummary(List<Dep> deps) {
        Map<String, int[]> counts = new LinkedHashMap<>();
        Map<String, String> last = new LinkedHashMap<>();
        List<Dep> sorted = new ArrayList<>(deps);
        Collections.sort(sorted, new Comparator<Dep>() { public int compare(Dep a, Dep b) { return Long.compare(b.created, a.created); } });
        for (Dep d : sorted) {
            String b = d.branch == null || d.branch.isEmpty() ? "(no git branch)" : d.branch;
            if (!counts.containsKey(b)) { counts.put(b, new int[1]); last.put(b, d.state); }
            counts.get(b)[0]++;
        }
        List<String> out = new ArrayList<>();
        for (String b : counts.keySet()) out.add(b + "  ·  " + counts.get(b)[0] + " deploy" + (counts.get(b)[0] == 1 ? "" : "s") + "  ·  last " + last.get(b));
        return out;
    }

    // =============================================================== Vercel: environment variables
    public static final class EnvDiff { public final List<String> add = new ArrayList<>(), update = new ArrayList<>(), remove = new ArrayList<>(); public boolean empty() { return add.isEmpty() && update.isEmpty() && remove.isEmpty(); } }

    public static EnvDiff envDiff(Map<String, String> current, Map<String, String> edited, boolean allowRemove) {
        EnvDiff d = new EnvDiff();
        for (Map.Entry<String, String> e : edited.entrySet()) {
            if (!current.containsKey(e.getKey())) d.add.add(e.getKey());
            else if (!current.get(e.getKey()).equals(e.getValue())) d.update.add(e.getKey());
        }
        if (allowRemove) for (String k : current.keySet()) if (!edited.containsKey(k)) d.remove.add(k);
        return d;
    }

    public static String envDiffText(EnvDiff d) {
        StringBuilder sb = new StringBuilder();
        for (String k : d.add) sb.append("+ ").append(k).append("  (new)\n");
        for (String k : d.update) sb.append("~ ").append(k).append("  (changed)\n");
        for (String k : d.remove) sb.append("- ").append(k).append("  (removed)\n");
        return sb.length() == 0 ? "No changes." : sb.toString().trim();
    }

    /** Keys present in [a] but not in [b] and the reverse. Result: [onlyA, onlyB, both]. */
    public static List<List<String>> keyCompare(Set<String> a, Set<String> b) {
        List<String> onlyA = new ArrayList<>(), onlyB = new ArrayList<>(), both = new ArrayList<>();
        for (String k : new java.util.TreeSet<>(a)) (b.contains(k) ? both : onlyA).add(k);
        for (String k : new java.util.TreeSet<>(b)) if (!a.contains(k)) onlyB.add(k);
        List<List<String>> r = new ArrayList<>();
        r.add(onlyA); r.add(onlyB); r.add(both);
        return r;
    }

    public static final String[] PRESET_NAMES = {"Supabase", "Firebase (web)", "Stripe", "OpenAI / compatible", "Anthropic", "Resend (email)", "Upstash Redis", "Postgres / Neon", "NextAuth / Auth.js", "Cloudinary", "Telegram bot", "Sentry"};
    private static final String[][] PRESET_KEYS = {
        {"SUPABASE_URL", "SUPABASE_ANON_KEY", "SUPABASE_SERVICE_ROLE_KEY"},
        {"FIREBASE_API_KEY", "FIREBASE_AUTH_DOMAIN", "FIREBASE_PROJECT_ID", "FIREBASE_APP_ID"},
        {"STRIPE_SECRET_KEY", "STRIPE_WEBHOOK_SECRET", "STRIPE_PUBLISHABLE_KEY"},
        {"OPENAI_API_KEY", "OPENAI_BASE_URL"},
        {"ANTHROPIC_API_KEY"},
        {"RESEND_API_KEY", "MAIL_FROM"},
        {"UPSTASH_REDIS_REST_URL", "UPSTASH_REDIS_REST_TOKEN"},
        {"DATABASE_URL", "DIRECT_URL"},
        {"AUTH_SECRET", "AUTH_URL", "AUTH_GITHUB_ID", "AUTH_GITHUB_SECRET"},
        {"CLOUDINARY_CLOUD_NAME", "CLOUDINARY_API_KEY", "CLOUDINARY_API_SECRET"},
        {"TELEGRAM_BOT_TOKEN", "TELEGRAM_WEBHOOK_SECRET", "TELEGRAM_OWNER_ID"},
        {"SENTRY_DSN", "SENTRY_AUTH_TOKEN"}};
    public static String[] presetKeys(int i) { return i < 0 || i >= PRESET_KEYS.length ? new String[0] : PRESET_KEYS[i]; }

    // =============================================================== Vercel: settings helpers
    public static final String[][] IGNORE_PRESETS = {
        {"Only build the main branch", "test \"$VERCEL_GIT_COMMIT_REF\" != \"main\""},
        {"Only build main and staging", "case \"$VERCEL_GIT_COMMIT_REF\" in main|staging) exit 1;; *) exit 0;; esac"},
        {"Skip when the commit says [skip ci]", "git log -1 --pretty=%B | grep -q \"\\[skip ci\\]\""},
        {"Skip markdown-only changes", "git diff --quiet HEAD^ HEAD -- . ':(exclude)*.md' ':(exclude)docs'"},
        {"Only build when a folder changed…", "git diff --quiet HEAD^ HEAD -- DIR"}};

    public static final String[] REGIONS = {"iad1 (Washington DC)", "sfo1 (San Francisco)", "cle1 (Cleveland)", "pdx1 (Portland)", "gru1 (São Paulo)", "lhr1 (London)", "cdg1 (Paris)", "fra1 (Frankfurt)", "arn1 (Stockholm)", "dub1 (Dublin)", "bom1 (Mumbai)", "sin1 (Singapore)", "hkg1 (Hong Kong)", "icn1 (Seoul)", "kix1 (Osaka)", "hnd1 (Tokyo)", "syd1 (Sydney)", "cpt1 (Cape Town)"};
    public static String regionId(String label) { int i = label == null ? -1 : label.indexOf(' '); return i > 0 ? label.substring(0, i) : (label == null ? "" : label); }

    /** [apex, www.apex] for one-tap pairs; input may be either form. */
    public static String[] domainPair(String domain) {
        String d = domain == null ? "" : domain.trim().toLowerCase(Locale.ROOT).replace("https://", "").replace("http://", "");
        while (d.endsWith("/")) d = d.substring(0, d.length() - 1);
        if (d.startsWith("www.")) d = d.substring(4);
        return new String[]{d, "www." + d};
    }

    public static boolean validDomain(String d) { return d != null && d.matches("(?i)([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,}"); }

    public static boolean up(int code) { return code >= 200 && code < 400; }

    public static String uptimeLine(String url, int code, long ms) {
        String s = code < 0 ? "✘ unreachable" : up(code) ? "✔ " + code : (code == 401 || code == 403) ? "🔒 " + code + " (protected)" : "✘ " + code;
        return s + "  ·  " + (ms < 0 ? "–" : ms + " ms") + "\n   " + url;
    }

    /** Joins a base host and a path for the endpoint tester. */
    public static String joinUrl(String host, String path) {
        String h = host == null ? "" : host.trim();
        if (!h.startsWith("http")) h = "https://" + h;
        while (h.endsWith("/")) h = h.substring(0, h.length() - 1);
        String p = path == null ? "" : path.trim();
        if (p.isEmpty()) return h;
        return h + (p.startsWith("/") ? p : "/" + p);
    }

    public static String statusCard(String name, String framework, String host, String state, String branch, String commit, long ageMs, String repo) {
        StringBuilder sb = new StringBuilder("▲ ").append(name).append('\n');
        if (!framework.isEmpty()) sb.append("Framework: ").append(framework).append('\n');
        if (!repo.isEmpty()) sb.append("Repo: ").append(repo).append('\n');
        sb.append("Status: ").append(state.isEmpty() ? "no deployment" : state).append('\n');
        if (!branch.isEmpty()) sb.append("Branch: ").append(branch).append('\n');
        if (!commit.isEmpty()) sb.append("Commit: ").append(commit).append('\n');
        if (!host.isEmpty()) sb.append("Live: https://").append(host.replace("https://", "")).append('\n');
        return sb.toString().trim();
    }

    // =============================================================== Telegram
    public static final String[] ALLOWED_UPDATES = {"message", "edited_message", "channel_post", "edited_channel_post", "callback_query", "inline_query", "chosen_inline_result", "my_chat_member", "chat_member", "chat_join_request", "poll", "poll_answer", "message_reaction", "pre_checkout_query", "shipping_query"};
    public static final String[] SCOPES = {"default", "all_private_chats", "all_group_chats", "all_chat_administrators"};

    public static boolean validChatId(String c) { return c != null && (c.trim().matches("-?\\d{1,20}") || c.trim().matches("@[A-Za-z][A-Za-z0-9_]{3,31}")); }

    public static boolean validCommandName(String c) { return c != null && c.matches("[a-z][a-z0-9_]{0,31}"); }

    /** Parses lines like "start - Say hello", "/help List commands" or "ping: health" into [command, description] pairs. */
    public static List<String[]> parseCommands(String text) {
        List<String[]> out = new ArrayList<>();
        if (text == null) return out;
        for (String line : text.split("\n")) {
            String l = line.trim();
            if (l.isEmpty()) continue;
            if (l.startsWith("/")) l = l.substring(1);
            int cut = -1;
            for (int i = 0; i < l.length(); i++) { char c = l.charAt(i); if (c == ' ' || c == '-' || c == ':' || c == '–' || c == '—') { cut = i; break; } }
            String cmd = (cut < 0 ? l : l.substring(0, cut)).toLowerCase(Locale.ROOT);
            String desc = cut < 0 ? "" : l.substring(cut).replaceFirst("^[\\s\\-:–—]+", "").trim();
            out.add(new String[]{cmd, desc});
        }
        return out;
    }

    /** Null when valid, else a plain-language problem (Telegram: max 100 commands, name 1–32 [a-z0-9_], description 1–256). */
    public static String commandsProblem(List<String[]> cmds) {
        if (cmds.size() > 100) return "Telegram allows at most 100 commands.";
        Set<String> seen = new HashSet<>();
        for (String[] c : cmds) {
            if (!validCommandName(c[0])) return "\"" + c[0] + "\": use 1–32 characters a-z, 0-9, _ and start with a letter.";
            if (c[1].isEmpty()) return "/" + c[0] + " needs a description.";
            if (c[1].length() > 256) return "/" + c[0] + ": description is longer than 256 characters.";
            if (!seen.add(c[0])) return "/" + c[0] + " appears twice.";
        }
        return null;
    }

    public static String commandsText(List<String[]> cmds) {
        StringBuilder sb = new StringBuilder();
        for (String[] c : cmds) sb.append(c[0]).append(" - ").append(c[1]).append('\n');
        return sb.toString().trim();
    }

    /** Inline-keyboard text: one button per line "Label | https://url"; put "&&" between buttons to keep them on one row. */
    public static List<List<String[]>> buttonRows(String text) {
        List<List<String[]>> rows = new ArrayList<>();
        if (text == null) return rows;
        for (String line : text.split("\n")) {
            if (line.trim().isEmpty()) continue;
            List<String[]> row = new ArrayList<>();
            for (String part : line.split("&&")) {
                int bar = part.lastIndexOf('|');
                if (bar < 0) continue;
                String label = part.substring(0, bar).trim(), url = part.substring(bar + 1).trim();
                if (!label.isEmpty() && (url.startsWith("https://") || url.startsWith("http://") || url.startsWith("tg://"))) row.add(new String[]{label, url});
            }
            if (!row.isEmpty()) rows.add(row);
        }
        return rows;
    }

    public static String htmlEscape(String s) { return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"); }

    /** Escapes text for Telegram MarkdownV2. */
    public static String mdv2Escape(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        for (char c : s.toCharArray()) { if ("_*[]()~`>#+-=|{}.!\\".indexOf(c) >= 0) sb.append('\\'); sb.append(c); }
        return sb.toString();
    }

    /** Parses "123456, -100123, @channel" or one per line into unique valid chat ids (first token of each line can carry a label after a space). */
    public static List<String> parseChatIds(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        for (String tok : text.split("[,\\n;]")) {
            String t = tok.trim();
            int sp = t.indexOf(' ');
            if (sp > 0) t = t.substring(0, sp);
            if (validChatId(t) && !out.contains(t)) out.add(t);
        }
        return out;
    }

    /** Broadcast pause between messages (Telegram: ~30 msg/s overall, 1 msg/s per chat; groups 20/min). */
    public static long broadcastDelayMs(int recipients) { return recipients > 200 ? 60 : 40; }

    public static final String[][] CRON_PRESETS = {{"Every day 06:00 UTC", "0 6 * * *"}, {"Every day 09:00 UTC", "0 9 * * *"}, {"Every day 18:00 UTC", "0 18 * * *"}, {"Weekdays 08:00 UTC", "0 8 * * 1-5"}, {"Every Monday 07:00 UTC", "0 7 * * 1"}, {"Every hour (needs Pro plan)", "0 * * * *"}};

    // ---- bot statistics from structured runtime logs written by the GitPush templates
    public static final class BotStats {
        public int updates, errors, warns, rejected;
        public final Set<String> chats = new HashSet<>();
        public final Map<String, Integer> commands = new TreeMap<>();
        public final Map<String, Integer> hours = new TreeMap<>();
    }

    private static final Pattern P_CHAT = Pattern.compile("\"chat\":(-?\\d+)"), P_CMD = Pattern.compile("\"command\":\"([A-Za-z0-9_]+)\""), P_HOUR = Pattern.compile("\"t\":\"(\\d{4}-\\d\\d-\\d\\dT\\d\\d)");

    public static BotStats botStats(String logs) {
        BotStats s = new BotStats();
        if (logs == null) return s;
        for (String line : logs.split("\n")) {
            if (line.contains("\"level\":\"error\"")) s.errors++;
            else if (line.contains("\"level\":\"warn\"")) { s.warns++; if (line.contains("bad secret")) s.rejected++; }
            if (!line.contains("\"msg\":\"update\"")) continue;
            s.updates++;
            Matcher m = P_CHAT.matcher(line);
            if (m.find()) s.chats.add(m.group(1));
            m = P_CMD.matcher(line);
            if (m.find()) { String c = m.group(1).toLowerCase(Locale.ROOT); Integer n = s.commands.get(c); s.commands.put(c, n == null ? 1 : n + 1); }
            m = P_HOUR.matcher(line);
            if (m.find()) { Integer n = s.hours.get(m.group(1)); s.hours.put(m.group(1), n == null ? 1 : n + 1); }
        }
        return s;
    }

    public static String botStatsText(BotStats s) {
        if (s.updates == 0 && s.errors == 0 && s.warns == 0) return "No bot activity found in the recent runtime logs.\nSend your bot a message, then try again. (Only bots deployed from GitPush templates write the structured log lines this report reads.)";
        StringBuilder sb = new StringBuilder();
        sb.append("Updates: ").append(s.updates).append("\nUnique chats: ").append(s.chats.size()).append("\nErrors: ").append(s.errors).append("\nWarnings: ").append(s.warns);
        if (s.rejected > 0) sb.append("  (").append(s.rejected).append(" rejected: wrong or missing secret token)");
        if (!s.commands.isEmpty()) {
            List<Map.Entry<String, Integer>> es = new ArrayList<>(s.commands.entrySet());
            Collections.sort(es, new Comparator<Map.Entry<String, Integer>>() { public int compare(Map.Entry<String, Integer> a, Map.Entry<String, Integer> b) { return b.getValue() - a.getValue(); } });
            sb.append("\n\nTop commands:");
            for (int i = 0; i < es.size() && i < 8; i++) sb.append("\n  /").append(es.get(i).getKey()).append("  ×").append(es.get(i).getValue());
        }
        if (!s.hours.isEmpty()) {
            sb.append("\n\nBusiest hours (UTC):");
            List<Map.Entry<String, Integer>> hs = new ArrayList<>(s.hours.entrySet());
            Collections.sort(hs, new Comparator<Map.Entry<String, Integer>>() { public int compare(Map.Entry<String, Integer> a, Map.Entry<String, Integer> b) { return b.getValue() - a.getValue(); } });
            for (int i = 0; i < hs.size() && i < 3; i++) sb.append("\n  ").append(hs.get(i).getKey().replace('T', ' ')).append(":00  ×").append(hs.get(i).getValue());
        }
        return sb.toString();
    }

    // ---- bot doctor: turns facts into a checklist with a suggested fix
    public static List<VercelKit.Check> doctor(boolean tokenOk, String webhookUrl, String expectedUrl, int pending, String lastError, boolean hasProject, boolean prodReady, int endpointCode, boolean authProtected, int runtimeErrors) {
        List<VercelKit.Check> c = new ArrayList<>();
        c.add(tokenOk ? new VercelKit.Check(VercelKit.OK, "Bot token works (Telegram answered getMe).") : new VercelKit.Check(VercelKit.FAIL, "Telegram rejected the token. Rotate it in @BotFather and use \"Rotate token\"."));
        if (!hasProject) c.add(new VercelKit.Check(VercelKit.WARN, "No Vercel project is linked to this bot. Use the deployment wizard."));
        else c.add(prodReady ? new VercelKit.Check(VercelKit.OK, "Latest production deployment is Ready.") : new VercelKit.Check(VercelKit.FAIL, "Latest production deployment is not Ready. Open build logs and redeploy."));
        if (authProtected) c.add(new VercelKit.Check(VercelKit.FAIL, "Vercel Authentication protects production, so Telegram gets 401. Turn it off in Protection center."));
        if (webhookUrl == null || webhookUrl.isEmpty()) c.add(new VercelKit.Check(VercelKit.FAIL, "No webhook is set. Use \"Fix webhook\"."));
        else {
            c.add(new VercelKit.Check(VercelKit.OK, "Webhook is set: " + webhookUrl));
            if (expectedUrl != null && !expectedUrl.isEmpty() && !expectedUrl.equals(webhookUrl)) c.add(new VercelKit.Check(VercelKit.WARN, "Webhook points to a different URL than this bot's project (" + expectedUrl + "). Use \"Fix webhook\" if that's unintended."));
        }
        if (endpointCode > 0) c.add(endpointCode == 200 ? new VercelKit.Check(VercelKit.OK, "Endpoint answers HTTP 200.") : new VercelKit.Check(VercelKit.FAIL, "Endpoint answered HTTP " + endpointCode + (endpointCode == 404 ? " (wrong path or not deployed)." : endpointCode >= 500 ? " (function crashed or env vars missing)." : ".")));
        else if (endpointCode < 0 && expectedUrl != null && !expectedUrl.isEmpty()) c.add(new VercelKit.Check(VercelKit.FAIL, "Endpoint is unreachable from this phone."));
        if (pending > 10) c.add(new VercelKit.Check(VercelKit.WARN, pending + " updates are waiting. They arrive once the endpoint answers 200."));
        if (lastError != null && !lastError.isEmpty()) c.add(new VercelKit.Check(VercelKit.WARN, "Telegram's last delivery error: " + lastError));
        if (runtimeErrors > 0) c.add(new VercelKit.Check(VercelKit.WARN, runtimeErrors + " error line(s) in recent runtime logs."));
        return c;
    }

    public static String checksText(List<VercelKit.Check> checks) {
        StringBuilder sb = new StringBuilder();
        for (VercelKit.Check k : checks) sb.append(k.icon()).append("  ").append(k.text).append("\n\n");
        return sb.toString().trim();
    }

    // ---- BotFather deep links
    public static final String[][] BOTFATHER = {
        {"Change bot token", "/revoke"}, {"Group privacy on/off", "/setprivacy"}, {"Allow adding to groups", "/setjoingroups"},
        {"Inline mode", "/setinline"}, {"Bot profile picture", "/setuserpic"}, {"Domain for Login Widget", "/setdomain"},
        {"Create a Mini App", "/newapp"}, {"Edit commands (BotFather)", "/setcommands"}, {"Delete this bot", "/deletebot"}};

    // ---- no-code bot config text formats
    /** Lines "cmd | reply | Label=https://url ; Label2=https://url2" -> {cmd, reply, buttonsSpec}. "\\n" inside a reply becomes a line break. Invalid command names are dropped. */
    public static List<String[]> parseCustomCommands(String text) {
        List<String[]> out = new ArrayList<>();
        if (text == null) return out;
        for (String line : text.split("\n")) {
            String[] p = line.split("\\|", 3);
            if (p.length < 2) continue;
            String c = p[0].trim().toLowerCase(Locale.ROOT);
            if (c.startsWith("/")) c = c.substring(1);
            if (!validCommandName(c) || p[1].trim().isEmpty()) continue;
            out.add(new String[]{c, p[1].trim().replace("\\n", "\n"), p.length > 2 ? p[2].trim() : ""});
        }
        return out;
    }

    public static String customCommandsText(List<String[]> cmds) {
        StringBuilder sb = new StringBuilder();
        for (String[] c : cmds) sb.append(c[0]).append(" | ").append(c[1].replace("\n", "\\n")).append(c[2].isEmpty() ? "" : " | " + c[2]).append('\n');
        return sb.toString().trim();
    }

    /** "Label=https://url ; Label2=https://url2" -> one button per row. */
    public static List<List<String[]>> parseButtonSpec(String spec) {
        List<List<String[]>> rows = new ArrayList<>();
        if (spec == null) return rows;
        for (String part : spec.split(";")) {
            int eq = part.indexOf('=');
            if (eq < 1) continue;
            String label = part.substring(0, eq).trim(), url = part.substring(eq + 1).trim();
            if (!label.isEmpty() && (url.startsWith("https://") || url.startsWith("http://") || url.startsWith("tg://"))) { List<String[]> r = new ArrayList<>(); r.add(new String[]{label, url}); rows.add(r); }
        }
        return rows;
    }

    /** Lines "word | reply" -> {word, reply}. */
    public static List<String[]> parseKeywords(String text) {
        List<String[]> out = new ArrayList<>();
        if (text == null) return out;
        for (String line : text.split("\n")) {
            String[] p = line.split("\\|", 2);
            if (p.length < 2 || p[0].trim().isEmpty() || p[1].trim().isEmpty()) continue;
            out.add(new String[]{p[0].trim(), p[1].trim().replace("\\n", "\n")});
        }
        return out;
    }

    public static String keywordsText(List<String[]> kws) {
        StringBuilder sb = new StringBuilder();
        for (String[] k : kws) sb.append(k[0]).append(" | ").append(k[1].replace("\n", "\\n")).append('\n');
        return sb.toString().trim();
    }

    /** Comma/line separated words, trimmed, unique. */
    public static List<String> parseWords(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        for (String w : text.split("[,\\n]")) { String t = w.trim(); if (!t.isEmpty() && !out.contains(t)) out.add(t); }
        return out;
    }

    /** Telegram "retry after N" from a 429 description, else 1. */
    public static int retryAfter(String description) {
        if (description == null) return 1;
        Matcher m = Pattern.compile("retry after (\\d+)").matcher(description);
        return m.find() ? Math.min(60, Integer.parseInt(m.group(1))) : 1;
    }

    // ---- tiny JSON string helper for generated files
    public static String jstr(String s) {
        StringBuilder sb = new StringBuilder("\"");
        if (s != null) for (char c : s.toCharArray()) {
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default: if (c < 0x20) sb.append(String.format(Locale.US, "\\u%04x", (int) c)); else sb.append(c);
            }
        }
        return sb.append('"').toString();
    }
}
