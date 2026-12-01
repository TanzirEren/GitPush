package com.gitpush.app.util;

import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.Locale;
import java.util.Map;

/** Pure helpers for Vercel features (no Android classes). */
public final class VercelKit {
    private VercelKit() {}

    public static final String[] FRAMEWORKS = {"Auto-detect", "nextjs", "vite", "create-react-app", "nuxtjs", "sveltekit-1", "astro", "remix", "gatsby", "angular", "vue", "docusaurus-2", "other"};
    public static final String[] HOOK_EVENTS = {"deployment.created", "deployment.succeeded", "deployment.error", "deployment.canceled", "deployment.promoted", "project.created", "project.removed", "domain.created"};

    public static String joinEvents() { StringBuilder sb = new StringBuilder(); for (String e : HOOK_EVENTS) { if (sb.length() > 0) sb.append(", "); sb.append(e); } return sb.toString(); }

    /** READY -> "Ready" etc. */
    public static String stateLabel(String s) {
        if (s == null || s.isEmpty()) return "Unknown";
        switch (s) {
            case "READY": return "Ready";
            case "ERROR": return "Failed";
            case "BUILDING": return "Building";
            case "QUEUED": return "Queued";
            case "INITIALIZING": return "Starting";
            case "CANCELED": return "Canceled";
            default: return s.substring(0, 1) + s.substring(1).toLowerCase(Locale.ROOT);
        }
    }

    public static boolean inProgress(String s) { return "BUILDING".equals(s) || "QUEUED".equals(s) || "INITIALIZING".equals(s); }
    public static boolean finished(String s) { return "READY".equals(s) || "ERROR".equals(s) || "CANCELED".equals(s); }

    public static String https(String host) {
        if (host == null || host.isEmpty()) return "";
        return host.startsWith("http") ? host : "https://" + host;
    }

    public static boolean validEnvKey(String k) { return k != null && k.matches("[A-Za-z_][A-Za-z0-9_]*"); }

    /** Parses a .env file: KEY=VALUE, quotes, "export ", comments, blank lines. */
    public static Map<String, String> parseEnv(String text) {
        Map<String, String> out = new LinkedHashMap<>();
        if (text == null) return out;
        for (String raw : text.replace("\r\n", "\n").split("\n")) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            if (line.startsWith("export ")) line = line.substring(7).trim();
            int eq = line.indexOf('=');
            if (eq <= 0) continue;
            String k = line.substring(0, eq).trim(), v = line.substring(eq + 1).trim();
            if (v.length() >= 2 && ((v.startsWith("\"") && v.endsWith("\"")) || (v.startsWith("'") && v.endsWith("'")))) {
                boolean dq = v.startsWith("\"");
                v = v.substring(1, v.length() - 1);
                if (dq) v = v.replace("\\n", "\n").replace("\\\"", "\"");
            } else { int h = v.indexOf(" #"); if (h >= 0) v = v.substring(0, h).trim(); }
            if (validEnvKey(k)) out.put(k, v);
        }
        return out;
    }

    public static String toEnv(Map<String, String> m) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : m.entrySet()) {
            String v = e.getValue() == null ? "" : e.getValue();
            boolean q = v.isEmpty() || v.contains(" ") || v.contains("#") || v.contains("\n") || v.contains("\"");
            sb.append(e.getKey()).append('=').append(q ? "\"" + v.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"" : v).append('\n');
        }
        return sb.toString();
    }

    /** Names must be lowercase letters, digits, '.', '_' or '-' and <= 100 chars. */
    public static String projectSlug(String s) {
        String t = (s == null ? "" : s.toLowerCase(Locale.ROOT)).replaceAll("[^a-z0-9._-]+", "-").replaceAll("^-+|-+$", "");
        return t.length() > 100 ? t.substring(0, 100) : t;
    }

    public static String targetLabel(org.json.JSONArray t) {
        if (t == null || t.length() == 0) return "all";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < t.length(); i++) { if (i > 0) sb.append(", "); sb.append(t.optString(i).replace("production", "prod").replace("development", "dev")); }
        return sb.toString();
    }

    /** GitHub Actions workflow that deploys to Vercel: preview for PRs and branches, production on the default branch. */
    public static String workflow(String branch) {
        String b = branch == null || branch.isEmpty() ? "main" : branch;
        return "name: Vercel Deploy\n"
                + "on:\n  push:\n    branches: [" + b + "]\n  pull_request:\n"
                + "env:\n  VERCEL_ORG_ID: ${{ secrets.VERCEL_ORG_ID }}\n  VERCEL_PROJECT_ID: ${{ secrets.VERCEL_PROJECT_ID }}\n"
                + "jobs:\n  deploy:\n    runs-on: ubuntu-latest\n    steps:\n"
                + "      - uses: actions/checkout@v4\n"
                + "      - uses: actions/setup-node@v4\n        with:\n          node-version: 20\n"
                + "      - run: npm install --global vercel@latest\n"
                + "      - name: Pull Vercel settings\n        run: vercel pull --yes --environment=${{ github.ref == 'refs/heads/" + b + "' && 'production' || 'preview' }} --token=${{ secrets.VERCEL_TOKEN }}\n"
                + "      - name: Build\n        run: vercel build ${{ github.ref == 'refs/heads/" + b + "' && '--prod' || '' }} --token=${{ secrets.VERCEL_TOKEN }}\n"
                + "      - name: Deploy\n        run: vercel deploy --prebuilt ${{ github.ref == 'refs/heads/" + b + "' && '--prod' || '' }} --token=${{ secrets.VERCEL_TOKEN }}\n";
    }

    // ============================================================ v2.5.0: pure helpers (no Android / org.json)
    public static String clock(long ms) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("HH:mm:ss", Locale.US);
        return f.format(new java.util.Date(ms));
    }

    public static String hex(byte[] d) { StringBuilder sb = new StringBuilder(); for (byte b : d) sb.append(String.format(Locale.US, "%02x", b & 0xff)); return sb.toString(); }

    public static String sha1(byte[] data) {
        try { return hex(MessageDigest.getInstance("SHA-1").digest(data)); } catch (Exception e) { throw new IllegalStateException(e); }
    }

    public static String sha1(InputStream in) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] buf = new byte[32768]; int n;
            while ((n = in.read(buf)) >= 0) md.update(buf, 0, n);
            return hex(md.digest());
        } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
        finally { try { in.close(); } catch (Exception ignored) { } }
    }

    /** Paths that must never be uploaded in a direct deployment. */
    public static boolean ignoredPath(String path) {
        if (path == null) return true;
        String p = path.replace('\\', '/');
        for (String seg : p.split("/")) if (seg.equals("node_modules") || seg.equals(".git") || seg.equals(".vercel") || seg.equals(".next") || seg.equals("__MACOSX") || seg.equals(".gradle") || seg.equals(".idea")) return true;
        String name = p.substring(p.lastIndexOf('/') + 1);
        return name.equals(".DS_Store") || name.equals("Thumbs.db") || name.endsWith(".log") && name.startsWith("npm-debug");
    }

    /** Local .env files hold secrets: they go to Vercel env vars, never into the uploaded files. */
    public static boolean isEnvFile(String path) {
        String name = path.substring(path.lastIndexOf('/') + 1);
        return name.equals(".env") || (name.startsWith(".env.") && !name.endsWith(".example") && !name.endsWith(".sample") && !name.endsWith(".template"));
    }

    /** If every path sits under one top-level folder (typical ZIP), returns "folder/" to strip, else "". */
    public static String commonRoot(List<String> paths) {
        String root = null;
        for (String p : paths) {
            int i = p.indexOf('/');
            if (i < 0) return "";
            String r = p.substring(0, i + 1);
            if (root == null) root = r; else if (!root.equals(r)) return "";
        }
        return root == null ? "" : root;
    }

    // ---- preflight ---------------------------------------------------------------------------
    public static final int OK = 0, WARN = 1, FAIL = 2;

    public static final class Check {
        public final int level; public final String text;
        public Check(int level, String text) { this.level = level; this.text = text; }
        public String icon() { return level == OK ? "✔" : level == WARN ? "⚠" : "✘"; }
    }

    public static boolean looksSecret(String key) {
        String k = key.toUpperCase(Locale.ROOT);
        return k.contains("SECRET") || k.contains("PASSWORD") || k.contains("PRIVATE") || k.contains("TOKEN") || k.endsWith("_KEY") && !k.contains("PUBLIC") || k.contains("API_KEY") && !k.contains("PUBLIC");
    }

    public static boolean clientExposed(String key) {
        return key.startsWith("NEXT_PUBLIC_") || key.startsWith("VITE_") || key.startsWith("REACT_APP_") || key.startsWith("PUBLIC_") || key.startsWith("NUXT_PUBLIC_") || key.startsWith("EXPO_PUBLIC_");
    }

    /**
     * Checks a direct-deployment before upload. [paths] are the final upload paths (after stripping the root folder),
     * [envKeys] the variables the user configured, [framework] "" / auto or a Vercel framework slug.
     */
    public static List<Check> preflight(List<String> paths, long bytes, int ignored, int envFiles, List<String> envKeys, String framework, String buildCmd, String outputDir) {
        List<Check> out = new ArrayList<>();
        Set<String> set = new TreeSet<>(paths);
        boolean pkg = set.contains("package.json"), html = set.contains("index.html") || set.contains("public/index.html"), api = false, py = set.contains("requirements.txt");
        for (String p : paths) if (p.startsWith("api/")) { api = true; break; }
        if (paths.isEmpty()) { out.add(new Check(FAIL, "No files to upload.")); return out; }
        out.add(new Check(OK, paths.size() + " files, " + human(bytes) + " will be uploaded" + (ignored > 0 ? " (" + ignored + " skipped: node_modules, .git, …)" : "") + "."));
        if (paths.size() > 15000) out.add(new Check(FAIL, "More than 15,000 files – Vercel rejects very large uploads. Remove generated folders or deploy through Git."));
        else if (paths.size() > 5000) out.add(new Check(WARN, "Over 5,000 files: the upload will be slow on mobile data."));
        if (bytes > 100L * 1024 * 1024) out.add(new Check(WARN, "Total size is over 100 MB; deployments this large may be rejected on some plans."));
        if (!pkg && !html && !api && !py) out.add(new Check(FAIL, "No package.json, index.html, api/ folder or requirements.txt found – check that you picked the project root (not a parent folder)."));
        if (pkg && !set.contains("package-lock.json") && !set.contains("yarn.lock") && !set.contains("pnpm-lock.yaml") && !set.contains("bun.lockb")) out.add(new Check(WARN, "package.json has no lockfile: builds may pull different dependency versions."));
        if (pkg && (framework == null || framework.isEmpty() || framework.equals("Auto-detect")) && (buildCmd == null || buildCmd.isEmpty()) && (outputDir == null || outputDir.isEmpty())) out.add(new Check(OK, "Framework will be auto-detected from package.json."));
        if (set.contains("vercel.json")) out.add(new Check(OK, "vercel.json found – its rewrites/redirects/crons apply to this deployment."));
        if (envFiles > 0) out.add(new Check(WARN, envFiles + " local .env file(s) were left out of the upload (they contain secrets). Import them into the variables below instead."));
        if (set.contains("node_modules/.bin")) out.add(new Check(WARN, "node_modules was uploaded – remove it, Vercel installs dependencies itself."));
        int leaks = 0;
        if (envKeys != null) for (String k : envKeys) {
            if (!validEnvKey(k)) out.add(new Check(FAIL, "Invalid variable name: " + k));
            else if (k.startsWith("VERCEL_")) out.add(new Check(WARN, k + " starts with VERCEL_ – that prefix is reserved for system variables."));
            else if (clientExposed(k) && looksSecret(k)) { leaks++; out.add(new Check(FAIL, k + " looks secret but its prefix exposes it to browser code. Rename it without the public prefix.")); }
        }
        if (envKeys != null && !envKeys.isEmpty() && leaks == 0) out.add(new Check(OK, envKeys.size() + " environment variable(s) configured. Existing deployments are NOT changed by env edits; only this new deployment gets them."));
        if (envKeys == null || envKeys.isEmpty()) out.add(new Check(WARN, "No environment variables set. That is fine if your project needs none."));
        return out;
    }

    public static boolean hasFail(List<Check> c) { for (Check x : c) if (x.level == FAIL) return true; return false; }

    public static String human(long b) {
        if (b < 1024) return b + " B";
        if (b < 1024 * 1024) return String.format(Locale.US, "%.1f KB", b / 1024.0);
        if (b < 1024L * 1024 * 1024) return String.format(Locale.US, "%.1f MB", b / 1048576.0);
        return String.format(Locale.US, "%.2f GB", b / 1073741824.0);
    }

    // ---- env analysis -------------------------------------------------------------------------
    /** Keys defined for some environments but missing in others, e.g. "API_URL: in Production, missing in Preview". */
    public static List<String> envGaps(Map<String, Set<String>> keyToTargets) {
        List<String> out = new ArrayList<>();
        String[] all = {"production", "preview", "development"};
        for (Map.Entry<String, Set<String>> e : keyToTargets.entrySet()) {
            List<String> have = new ArrayList<>(), miss = new ArrayList<>();
            for (String t : all) (e.getValue().contains(t) ? have : miss).add(t);
            if (!miss.isEmpty() && !have.isEmpty()) out.add(e.getKey() + ": set for " + joinStr(have) + ", missing in " + joinStr(miss));
        }
        return out;
    }

    public static String joinStr(List<String> l) { StringBuilder sb = new StringBuilder(); for (String x : l) { if (sb.length() > 0) sb.append(", "); sb.append(x); } return sb.toString(); }

    // ---- logs: diagnosis + redaction ----------------------------------------------------------
    /** Plain-language explanations for common Vercel build failures found in [log]. Empty list = nothing recognised. */
    public static List<String> diagnose(String log) {
        List<String> out = new ArrayList<>();
        if (log == null) return out;
        String l = log.toLowerCase(Locale.ROOT);
        if (l.contains("err_pnpm_outdated_lockfile") || l.contains("frozen-lockfile")) out.add("Lockfile out of date: run `pnpm install` locally and commit pnpm-lock.yaml (or set the install command to `pnpm install --no-frozen-lockfile`).");
        if (l.contains("npm err! code eresolve") || l.contains("could not resolve dependency")) out.add("npm peer-dependency conflict: fix the versions, or set the install command to `npm install --legacy-peer-deps`.");
        if (l.contains("module not found") || l.contains("cannot find module") || l.contains("can't resolve")) out.add("A module/import can't be found: check the import path and letter-case (Linux is case-sensitive), and that the package is in dependencies, not only devDependencies.");
        if (l.contains("no output directory named") || l.contains("output directory") && l.contains("not found")) out.add("Output directory missing: set Output Directory in Build settings (e.g. dist, build, out or public) to where your build writes files.");
        if (l.contains("enoent") && l.contains("package.json")) out.add("package.json not found: the Root Directory setting probably points to the wrong folder.");
        if (l.contains("command \"") && l.contains("exited with")) out.add("The build/install command exited with an error – read the lines just above it, that's the real cause.");
        if (l.contains("type error") || l.contains("ts2") && l.contains("error")) out.add("TypeScript error stops the build: fix the type error shown above (or relax checks in tsconfig / next.config).");
        if (l.contains("eslint") && (l.contains("error") || l.contains("failed to compile"))) out.add("ESLint errors fail the build: fix them, or disable lint-on-build in your framework config.");
        if (l.contains("process.env") && l.contains("undefined") || l.contains("missing required environment") || l.contains("environment variable") && l.contains("not set")) out.add("An environment variable is missing at build time: add it under Environment variables (Production/Preview) and redeploy.");
        if (l.contains("heap out of memory") || l.contains("javascript heap") || l.contains("killed") && l.contains("memory")) out.add("Build ran out of memory: reduce bundle size, or set NODE_OPTIONS=--max-old-space-size=4096 as an env var.");
        if (l.contains("unsupported engine") || l.contains("node.js version") || l.contains("requires node")) out.add("Node.js version mismatch: change Node.js in Build settings or set \"engines\" in package.json.");
        if (l.contains("function") && l.contains("exceeds") && l.contains("size")) out.add("A serverless function is too large (250 MB unzipped): remove heavy dependencies or move assets to storage.");
        if (l.contains("no such file or directory") && !l.contains("package.json")) out.add("A file the build expects is missing – confirm it is committed/uploaded (ignored files, .gitignore and .env files are not included).");
        if (l.contains("modulenotfounderror") || l.contains("no module named")) out.add("Python module missing: add it to requirements.txt.");
        if (l.contains("build exceeded") || l.contains("timed out")) out.add("The build timed out: cache dependencies, trim the build, or check for a step that waits for input.");
        if (l.contains("repository not found") || l.contains("could not read from remote")) out.add("Vercel can't read the Git repo: install/authorise the Vercel GitHub App for this repository.");
        if (l.contains("invalid vercel.json") || l.contains("should not have additional property") || l.contains("`rewrites`") && l.contains("invalid")) out.add("vercel.json is invalid: validate the JSON and the property names (redirects, rewrites, headers, crons, functions).");
        return out;
    }

    /** Masks bearer tokens, URL credentials, obvious keys and every string in [secrets] before sharing text. */
    public static String redact(String text, String... secrets) {
        if (text == null) return "";
        String t = text;
        if (secrets != null) for (String s : secrets) if (s != null && s.length() >= 6) t = t.replace(s, "••••");
        t = t.replaceAll("(?i)(bearer\\s+)[A-Za-z0-9._\\-]{8,}", "$1••••");
        t = t.replaceAll("(?i)((?:token|secret|password|passwd|api[_-]?key|authorization)\\s*[=:]\\s*)[^\\s\"',;]{4,}", "$1••••");
        t = t.replaceAll("(https?://)[^/\\s:@]+:[^/\\s@]+@", "$1••••@");
        t = t.replaceAll("\\b\\d{6,12}:[A-Za-z0-9_-]{30,}\\b", "••••:••••");
        t = t.replaceAll("\\bgh[pousr]_[A-Za-z0-9]{20,}\\b", "••••");
        t = t.replaceAll("\\bsk-[A-Za-z0-9_-]{20,}\\b", "••••");
        return t;
    }

    /** Lines of [text] containing [q] (case-insensitive); level 1 = errors only, 2 = warnings + errors. */
    public static String filterLines(String text, String q, int level) {
        StringBuilder sb = new StringBuilder();
        String lq = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
        for (String line : text.split("\n")) {
            String l = line.toLowerCase(Locale.ROOT);
            boolean err = l.contains("error") || l.contains("failed") || l.contains("exception") || l.contains("[error]") || l.contains("fatal");
            boolean warn = l.contains("warn");
            if (level == 1 && !err) continue;
            if (level == 2 && !err && !warn) continue;
            if (!lq.isEmpty() && !l.contains(lq)) continue;
            sb.append(line).append('\n');
        }
        return sb.toString();
    }

    // ---- cron / dns / domains ----------------------------------------------------------------
    private static boolean cronField(String f, int min, int max) {
        for (String part : f.split(",")) {
            String p = part, step = null;
            int sl = p.indexOf('/');
            if (sl >= 0) { step = p.substring(sl + 1); p = p.substring(0, sl); if (!step.matches("\\d+") || Integer.parseInt(step) == 0) return false; }
            if (p.equals("*")) continue;
            if (p.matches("\\d+-\\d+")) { String[] r = p.split("-"); int a = Integer.parseInt(r[0]), b = Integer.parseInt(r[1]); if (a < min || b > max || a > b) return false; continue; }
            if (p.matches("\\d+")) { int v = Integer.parseInt(p); if (v < min || v > max) return false; continue; }
            return false;
        }
        return true;
    }

    /** Vercel cron expressions: 5 numeric fields (no month/day names). */
    public static boolean validCron(String expr) {
        if (expr == null) return false;
        String[] f = expr.trim().split("\\s+");
        if (f.length != 5) return false;
        int[][] r = {{0, 59}, {0, 23}, {1, 31}, {1, 12}, {0, 7}};
        for (int i = 0; i < 5; i++) if (!cronField(f[i], r[i][0], r[i][1])) return false;
        return true;
    }

    public static String cronHuman(String expr) {
        if (!validCron(expr)) return "invalid schedule";
        String[] f = expr.trim().split("\\s+");
        if (expr.trim().equals("* * * * *")) return "every minute";
        if (f[0].startsWith("*/") && f[1].equals("*") && f[2].equals("*") && f[3].equals("*") && f[4].equals("*")) return "every " + f[0].substring(2) + " minutes";
        if (f[0].matches("\\d+") && f[1].equals("*") && f[2].equals("*") && f[3].equals("*") && f[4].equals("*")) return "every hour at minute " + f[0];
        if (f[0].matches("\\d+") && f[1].matches("\\d+") && f[2].equals("*") && f[3].equals("*") && f[4].equals("*")) return "daily at " + two(f[1]) + ":" + two(f[0]) + " UTC";
        if (f[0].matches("\\d+") && f[1].matches("\\d+") && f[2].equals("*") && f[3].equals("*") && f[4].matches("[0-7]")) return "every " + new String[]{"Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"}[Integer.parseInt(f[4])] + " at " + two(f[1]) + ":" + two(f[0]) + " UTC";
        if (f[0].matches("\\d+") && f[1].matches("\\d+") && f[2].matches("\\d+") && f[3].equals("*") && f[4].equals("*")) return "monthly on day " + f[2] + " at " + two(f[1]) + ":" + two(f[0]) + " UTC";
        return "custom schedule (UTC)";
    }

    private static String two(String n) { return n.length() < 2 ? "0" + n : n; }

    public static boolean validRoute(String s) { return s != null && s.startsWith("/") && !s.contains(" "); }

    /** Registrable domain guess: a.b.example.com → example.com, x.co.uk → x.co.uk. */
    public static String apex(String host) {
        if (host == null) return "";
        String h = host.toLowerCase(Locale.ROOT).trim();
        if (h.endsWith(".")) h = h.substring(0, h.length() - 1);
        String[] p = h.split("\\.");
        if (p.length <= 2) return h;
        String last2 = p[p.length - 2] + "." + p[p.length - 1];
        Set<String> two = new TreeSet<>(java.util.Arrays.asList("co.uk", "org.uk", "ac.uk", "com.au", "net.au", "co.in", "co.jp", "com.br", "com.bd", "net.bd", "org.bd", "co.nz", "co.za", "com.sg", "com.tr", "com.mx"));
        int keep = two.contains(last2) ? 3 : 2;
        StringBuilder sb = new StringBuilder();
        for (int i = p.length - keep; i < p.length; i++) { if (sb.length() > 0) sb.append('.'); sb.append(p[i]); }
        return sb.toString();
    }

    public static final String[] DNS_TYPES = {"A", "AAAA", "CNAME", "TXT", "MX", "SRV", "CAA", "ALIAS", "NS"};

    /** null = fine, otherwise the problem. */
    public static String dnsProblem(String type, String name, String value) {
        if (value == null || value.trim().isEmpty()) return "Enter a value.";
        String v = value.trim();
        if (name != null && name.contains(" ")) return "Name must not contain spaces.";
        if (type.equals("A") && !v.matches("(\\d{1,3}\\.){3}\\d{1,3}")) return "A records need an IPv4 address like 76.76.21.21.";
        if (type.equals("A")) for (String o : v.split("\\.")) if (Integer.parseInt(o) > 255) return "IPv4 octets must be 0–255.";
        if (type.equals("AAAA") && !v.contains(":")) return "AAAA records need an IPv6 address.";
        if ((type.equals("CNAME") || type.equals("ALIAS") || type.equals("NS")) && (v.contains(" ") || v.startsWith("http"))) return type + " value must be a bare hostname (no spaces, no https://).";
        if (type.equals("CNAME") && (name == null || name.isEmpty() || name.equals("@"))) return "A CNAME can't be set on the root domain – use an A or ALIAS record.";
        return null;
    }

    // ---- project health + deployment facts --------------------------------------------------
    public static final class Health {
        public int score = 100; public final List<String> notes = new ArrayList<>();
    }

    public static Health health(boolean prodReady, int failedOfLast10, int unverifiedDomains, boolean paused, boolean hasGit, boolean protectionOnProd) {
        Health h = new Health();
        if (paused) { h.score -= 50; h.notes.add("Project is paused – nothing is being served."); }
        if (!prodReady) { h.score -= 30; h.notes.add("Latest production deployment is not Ready."); }
        if (failedOfLast10 > 0) { h.score -= Math.min(30, failedOfLast10 * 6); h.notes.add(failedOfLast10 + " of the last 10 deployments failed."); }
        if (unverifiedDomains > 0) { h.score -= 10 * Math.min(3, unverifiedDomains); h.notes.add(unverifiedDomains + " domain(s) not verified."); }
        if (!hasGit) h.notes.add("Not linked to a Git repo (deployments are manual).");
        if (protectionOnProd) h.notes.add("Production is behind Vercel Authentication – the public can't open it.");
        if (h.score < 0) h.score = 0;
        return h;
    }

    public static String healthLabel(int score) { return score >= 85 ? "Healthy" : score >= 60 ? "Needs attention" : "Unhealthy"; }

    /** Build duration text from epoch-ms values, "" when unknown. */
    public static String buildTime(long created, long ready) { return created > 0 && ready > created ? (ready - created) / 1000 + "s" : ""; }

    /** Best public host for a deployment's aliases: prefers project.vercel.app, then any custom alias, else the deployment url. */
    public static String bestHost(List<String> aliases, String projectName, String fallbackUrl) {
        for (String a : aliases) if (a.equals(projectName + ".vercel.app")) return a;
        for (String a : aliases) if (!a.endsWith(".vercel.app")) return a;
        if (!aliases.isEmpty()) return aliases.get(0);
        return fallbackUrl == null ? "" : fallbackUrl.replace("https://", "");
    }
}
