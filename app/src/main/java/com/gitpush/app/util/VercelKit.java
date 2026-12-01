package com.gitpush.app.util;

import java.util.LinkedHashMap;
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
}
