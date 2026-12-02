package com.gitpush.app.data;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okio.BufferedSink;

import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/** Vercel REST API (https://api.vercel.com). Blocking – call from a background thread. Token = a Vercel access token. */
public final class VercelApi {
    private static final String BASE = "https://api.vercel.com";
    private static final MediaType JSON = MediaType.get("application/json");
    private final String token, team;

    public VercelApi(String token, String team) { this.token = token == null ? "" : token; this.team = team == null ? "" : team; }

    public static VercelApi of(Store s) { return new VercelApi(s.vercelToken(), s.vercelTeam()); }
    public boolean connected() { return !token.isEmpty(); }
    public String team() { return team; }

    private String url(String path) {
        String u = BASE + path;
        if (!team.isEmpty()) u += (u.contains("?") ? "&" : "?") + "teamId=" + GitHubApi.enc2(team);
        return u;
    }

    /** Last rate-limit headers seen (shown in diagnostics). */
    public static volatile String rateInfo = "";

    private static void rate(Response r) {
        String rem = r.header("x-ratelimit-remaining"), lim = r.header("x-ratelimit-limit");
        if (rem != null) rateInfo = rem + (lim == null ? "" : " / " + lim) + " requests left";
    }

    /** Seconds to wait after a 429 (Retry-After or X-RateLimit-Reset), capped. */
    static long waitSeconds(Response r, int attempt) {
        long w = 0;
        try { String ra = r.header("Retry-After"); if (ra != null) w = Long.parseLong(ra.trim()); } catch (Exception ignored) { }
        if (w <= 0) try { String rs = r.header("X-RateLimit-Reset"); if (rs != null) w = Long.parseLong(rs.trim()) - System.currentTimeMillis() / 1000; } catch (Exception ignored) { }
        if (w <= 0) w = 1L << attempt;
        return Math.min(w, 8);
    }

    /** Returns the parsed JSON (object or array) or an empty object for empty bodies. 429 responses are retried with back-off. */
    public Object call(String method, String path, Object body) throws ApiException {
        if (token.isEmpty()) throw new ApiException(401, "Vercel is not connected. Open Vercel → ⋯ → Accounts.");
        for (int attempt = 0; ; attempt++) {
            RequestBody rb = null;
            if (body != null) rb = RequestBody.create(body.toString(), JSON);
            else if (!method.equals("GET") && !method.equals("DELETE")) rb = RequestBody.create("{}", JSON);
            Request req = new Request.Builder().url(url(path)).header("Authorization", "Bearer " + token).header("Accept", "application/json")
                    .header("User-Agent", "GitPush-Android").method(method, rb).build();
            try (Response r = GitHubApi.CLIENT.newCall(req).execute()) {
                rate(r);
                String t = r.body() == null ? "" : r.body().string();
                if (r.code() == 429 && attempt < 3) { try { Thread.sleep(waitSeconds(r, attempt) * 1000); } catch (InterruptedException ie) { throw new ApiException(-1, "Interrupted"); } continue; }
                if (!r.isSuccessful()) throw new ApiException(r.code(), message(r.code(), t));
                t = t.trim();
                if (t.isEmpty()) return new JSONObject();
                if (t.startsWith("[")) return new JSONArray(t);
                if (t.startsWith("{")) return new JSONObject(t);
                return new JSONObject().put("text", t);   // NDJSON etc.
            } catch (IOException e) { throw new ApiException(-1, "Network error: " + (e.getMessage() == null ? "request failed" : e.getMessage())); }
            catch (JSONException e) { throw new ApiException(-3, "Unexpected Vercel response"); }
        }
    }

    private static String message(int code, String body) {
        try {
            JSONObject e = new JSONObject(body).optJSONObject("error");
            if (e != null) {
                String m = e.optString("message", "Vercel error " + code);
                if (code == 429) m = "Vercel rate limit reached – wait a moment and retry.";
                if (code == 403 && e.optString("code").equals("forbidden")) m += " (check the token's scope/team)";
                return m;
            }
        } catch (Exception ignored) { }
        return code == 401 ? "Vercel rejected the token (401)." : "Vercel error " + code;
    }

    public JSONObject obj(String method, String path, Object body) throws ApiException {
        Object o = call(method, path, body);
        return o instanceof JSONObject ? (JSONObject) o : new JSONObject();
    }

    private static String e(String s) { return GitHubApi.enc2(s); }

    // ------------------------------------------------------------ account
    public JSONObject user() throws ApiException { return obj("GET", "/v2/user", null).optJSONObject("user"); }
    public JSONArray teams() throws ApiException { JSONArray a = obj("GET", "/v2/teams?limit=50", null).optJSONArray("teams"); return a == null ? new JSONArray() : a; }

    // ------------------------------------------------------------ projects
    public JSONArray projects() throws ApiException { JSONArray a = obj("GET", "/v9/projects?limit=100", null).optJSONArray("projects"); return a == null ? new JSONArray() : a; }
    public JSONObject project(String id) throws ApiException { return obj("GET", "/v9/projects/" + e(id), null); }
    public JSONObject createProject(JSONObject body) throws ApiException { return obj("POST", "/v11/projects", body); }
    public JSONObject updateProject(String id, JSONObject patch) throws ApiException { return obj("PATCH", "/v9/projects/" + e(id), patch); }
    public void deleteProject(String id) throws ApiException { call("DELETE", "/v9/projects/" + e(id), null); }
    public void pause(String id, boolean pause) throws ApiException { call("POST", "/v1/projects/" + e(id) + (pause ? "/pause" : "/unpause"), null); }

    // ------------------------------------------------------------ deployments
    public JSONArray deployments(String projectId, String target, int limit) throws ApiException {
        String q = "/v6/deployments?projectId=" + e(projectId) + "&limit=" + limit + (target == null || target.isEmpty() ? "" : "&target=" + target);
        JSONArray a = obj("GET", q, null).optJSONArray("deployments");
        return a == null ? new JSONArray() : a;
    }
    public JSONObject deployment(String id) throws ApiException { return obj("GET", "/v13/deployments/" + e(id), null); }
    public JSONObject createDeployment(JSONObject body) throws ApiException { return obj("POST", "/v13/deployments?forceNew=1&skipAutoDetectionConfirmation=1", body); }

    /** Redeploy an existing deployment (optionally skipping the build cache). */
    public JSONObject redeploy(String deploymentId, String projectName, String target, boolean noCache) throws ApiException {
        try {
            JSONObject b = new JSONObject().put("name", projectName).put("deploymentId", deploymentId).put("target", target == null ? "preview" : target);
            if (noCache) b.put("build", new JSONObject().put("env", new JSONObject().put("VERCEL_FORCE_NO_BUILD_CACHE", "1")));
            return createDeployment(b);
        } catch (JSONException ex) { throw new ApiException(-3, ex.getMessage()); }
    }
    public void cancel(String id) throws ApiException { call("PATCH", "/v12/deployments/" + e(id) + "/cancel", null); }
    public void deleteDeployment(String id) throws ApiException { call("DELETE", "/v13/deployments/" + e(id), null); }
    public void promote(String projectId, String deploymentId) throws ApiException { call("POST", "/v10/projects/" + e(projectId) + "/promote/" + e(deploymentId), null); }
    public void rollback(String projectId, String deploymentId) throws ApiException { call("POST", "/v9/projects/" + e(projectId) + "/rollback/" + e(deploymentId), null); }

    /** Build events as plain text lines. */
    public String buildLog(String deploymentId) throws ApiException {
        Object o = call("GET", "/v3/deployments/" + e(deploymentId) + "/events?builds=1&direction=forward&limit=-1", null);
        StringBuilder sb = new StringBuilder();
        JSONArray a = o instanceof JSONArray ? (JSONArray) o : null;
        if (a == null) {
            String t = o instanceof JSONObject ? ((JSONObject) o).optString("text") : "";
            for (String line : t.split("\n")) try { String x = new JSONObject(line).optString("text"); if (!x.isEmpty()) sb.append(x).append('\n'); } catch (Exception ignored) { }
            return sb.toString();
        }
        for (int i = 0; i < a.length(); i++) {
            JSONObject ev = a.optJSONObject(i);
            if (ev == null) continue;
            String t = ev.optString("text");
            if (t.isEmpty()) { JSONObject p = ev.optJSONObject("payload"); if (p != null) t = p.optString("text"); }
            if (!t.isEmpty()) sb.append(t).append('\n');
        }
        return sb.toString();
    }

    // ------------------------------------------------------------ environment variables
    public JSONArray envs(String projectId) throws ApiException { JSONArray a = obj("GET", "/v10/projects/" + e(projectId) + "/env?decrypt=false", null).optJSONArray("envs"); return a == null ? new JSONArray() : a; }
    public JSONObject envValue(String projectId, String envId) throws ApiException { return obj("GET", "/v1/projects/" + e(projectId) + "/env/" + e(envId), null); }
    /** Body = one env object or a JSON array of them. Existing keys are updated (upsert). */
    public void addEnv(String projectId, Object body) throws ApiException { call("POST", "/v10/projects/" + e(projectId) + "/env?upsert=true", body); }
    public void updateEnv(String projectId, String envId, JSONObject patch) throws ApiException { call("PATCH", "/v9/projects/" + e(projectId) + "/env/" + e(envId), patch); }
    public void deleteEnv(String projectId, String envId) throws ApiException { call("DELETE", "/v9/projects/" + e(projectId) + "/env/" + e(envId), null); }

    // ------------------------------------------------------------ domains
    public JSONArray domains(String projectId) throws ApiException { JSONArray a = obj("GET", "/v9/projects/" + e(projectId) + "/domains", null).optJSONArray("domains"); return a == null ? new JSONArray() : a; }
    public JSONObject addDomain(String projectId, String name, String redirect) throws ApiException {
        try { JSONObject b = new JSONObject().put("name", name); if (redirect != null && !redirect.isEmpty()) b.put("redirect", redirect); return obj("POST", "/v10/projects/" + e(projectId) + "/domains", b); }
        catch (JSONException ex) { throw new ApiException(-3, ex.getMessage()); }
    }
    public void removeDomain(String projectId, String name) throws ApiException { call("DELETE", "/v9/projects/" + e(projectId) + "/domains/" + e(name), null); }
    public JSONObject verifyDomain(String projectId, String name) throws ApiException { return obj("POST", "/v9/projects/" + e(projectId) + "/domains/" + e(name) + "/verify", null); }
    public JSONObject domainConfig(String name) throws ApiException { return obj("GET", "/v6/domains/" + e(name) + "/config", null); }

    // ------------------------------------------------------------ deploy hooks / webhooks
    public JSONObject createHook(String projectId, String name, String ref) throws ApiException {
        try { return obj("POST", "/v1/projects/" + e(projectId) + "/deploy-hooks", new JSONObject().put("name", name).put("ref", ref)); }
        catch (JSONException ex) { throw new ApiException(-3, ex.getMessage()); }
    }
    public void deleteHook(String projectId, String hookId) throws ApiException { call("DELETE", "/v1/projects/" + e(projectId) + "/deploy-hooks/" + e(hookId), null); }
    /** POST the hook's URL (no auth needed). */
    public static void trigger(String hookUrl) throws ApiException {
        Request req = new Request.Builder().url(hookUrl).header("User-Agent", "GitPush-Android").post(RequestBody.create("", JSON)).build();
        try (Response r = GitHubApi.CLIENT.newCall(req).execute()) { if (!r.isSuccessful()) throw new ApiException(r.code(), "Hook returned " + r.code()); }
        catch (IOException ex) { throw new ApiException(-1, "Network error: " + ex.getMessage()); }
    }
    public JSONArray webhooks() throws ApiException { Object o = call("GET", "/v1/webhooks", null); return o instanceof JSONArray ? (JSONArray) o : new JSONArray(); }
    public JSONObject createWebhook(String hookUrl, JSONArray events, JSONArray projectIds) throws ApiException {
        try { JSONObject b = new JSONObject().put("url", hookUrl).put("events", events); if (projectIds != null && projectIds.length() > 0) b.put("projectIds", projectIds); return obj("POST", "/v1/webhooks", b); }
        catch (JSONException ex) { throw new ApiException(-3, ex.getMessage()); }
    }
    public void deleteWebhook(String id) throws ApiException { call("DELETE", "/v1/webhooks/" + e(id), null); }

    // ------------------------------------------------------------ edge config
    public JSONArray edgeConfigs() throws ApiException { Object o = call("GET", "/v1/edge-config", null); return o instanceof JSONArray ? (JSONArray) o : new JSONArray(); }
    public JSONObject createEdgeConfig(String slug) throws ApiException { try { return obj("POST", "/v1/edge-config", new JSONObject().put("slug", slug)); } catch (JSONException ex) { throw new ApiException(-3, ex.getMessage()); } }
    public void deleteEdgeConfig(String id) throws ApiException { call("DELETE", "/v1/edge-config/" + e(id), null); }
    public JSONArray edgeItems(String id) throws ApiException { Object o = call("GET", "/v1/edge-config/" + e(id) + "/items", null); return o instanceof JSONArray ? (JSONArray) o : new JSONArray(); }
    /** operation: upsert | delete (value may be any JSON value for upsert). */
    public void edgeItem(String id, String operation, String key, Object value) throws ApiException {
        try {
            JSONObject it = new JSONObject().put("operation", operation).put("key", key);
            if (value != null) it.put("value", value);
            call("PATCH", "/v1/edge-config/" + e(id) + "/items", new JSONObject().put("items", new JSONArray().put(it)));
        } catch (JSONException ex) { throw new ApiException(-3, ex.getMessage()); }
    }

    // ============================================================ v2.5.0 additions
    /** All projects (follows Vercel's cursor pagination, up to ~600). */
    public JSONArray projectsAll() throws ApiException {
        JSONArray all = new JSONArray();
        String until = "";
        for (int page = 0; page < 6; page++) {
            JSONObject o = obj("GET", "/v9/projects?limit=100" + (until.isEmpty() ? "" : "&until=" + e(until)), null);
            JSONArray a = o.optJSONArray("projects");
            if (a != null) for (int i = 0; i < a.length(); i++) all.put(a.opt(i));
            JSONObject pg = o.optJSONObject("pagination");
            if (pg == null || pg.isNull("next") || a == null || a.length() == 0) break;
            until = String.valueOf(pg.optLong("next"));
        }
        return all;
    }

    public interface Src { InputStream open() throws IOException; }

    /** Uploads one file's bytes to the deployment file store (deduplicated by SHA-1 on Vercel's side). */
    public void uploadFile(final String sha1, final long size, final Src src) throws ApiException {
        if (token.isEmpty()) throw new ApiException(401, "Vercel is not connected.");
        for (int attempt = 0; ; attempt++) {
            RequestBody rb = new RequestBody() {
                @Override public MediaType contentType() { return MediaType.get("application/octet-stream"); }
                @Override public long contentLength() { return size; }
                @Override public void writeTo(BufferedSink sink) throws IOException {
                    try (InputStream in = src.open()) { byte[] buf = new byte[32768]; int n; while ((n = in.read(buf)) >= 0) sink.write(buf, 0, n); }
                }
            };
            Request req = new Request.Builder().url(url("/v2/files")).header("Authorization", "Bearer " + token).header("x-vercel-digest", sha1)
                    .header("User-Agent", "GitPush-Android").post(rb).build();
            try (Response r = GitHubApi.CLIENT.newCall(req).execute()) {
                rate(r);
                String t = r.body() == null ? "" : r.body().string();
                if (r.code() == 429 && attempt < 4) { try { Thread.sleep(waitSeconds(r, attempt) * 1000); } catch (InterruptedException ie) { throw new ApiException(-1, "Interrupted"); } continue; }
                if (!r.isSuccessful()) throw new ApiException(r.code(), message(r.code(), t));
                return;
            } catch (IOException ex) {
                if (attempt < 2) continue;
                throw new ApiException(-1, "Upload failed: " + (ex.getMessage() == null ? "network error" : ex.getMessage()));
            }
        }
    }

    /** Creates a deployment from previously uploaded files: files = [{file, sha, size}]. */
    public JSONObject deployFiles(String name, JSONArray files, JSONObject projectSettings, String target) throws ApiException {
        try {
            JSONObject b = new JSONObject().put("name", name).put("files", files).put("projectSettings", projectSettings == null ? new JSONObject() : projectSettings);
            if ("production".equals(target)) b.put("target", "production");
            return createDeployment(b);
        } catch (JSONException ex) { throw new ApiException(-3, ex.getMessage()); }
    }

    /** Runtime (function) logs: reads the stream for a few seconds and returns formatted lines. */
    public String runtimeLogs(String projectId, String deploymentId) throws ApiException {
        if (token.isEmpty()) throw new ApiException(401, "Vercel is not connected.");
        OkHttpClient c = GitHubApi.CLIENT.newBuilder().readTimeout(10, TimeUnit.SECONDS).callTimeout(30, TimeUnit.SECONDS).build();
        Request req = new Request.Builder().url(url("/v1/projects/" + e(projectId) + "/deployments/" + e(deploymentId) + "/runtime-logs"))
                .header("Authorization", "Bearer " + token).header("Accept", "application/stream+json").header("User-Agent", "GitPush-Android").build();
        StringBuilder sb = new StringBuilder();
        try (Response r = c.newCall(req).execute()) {
            if (!r.isSuccessful()) throw new ApiException(r.code(), message(r.code(), r.body() == null ? "" : r.body().string()));
            okio.BufferedSource src = r.body().source();
            int n = 0;
            try {
                String line;
                while (n < 500 && (line = src.readUtf8Line()) != null) {
                    line = line.trim();
                    if (line.isEmpty()) continue;
                    try {
                        JSONObject j = new JSONObject(line);
                        String time = j.optLong("timestampInMs") > 0 ? com.gitpush.app.util.VercelKit.clock(j.optLong("timestampInMs")) : "";
                        String req2 = j.optString("requestMethod").isEmpty() ? "" : j.optString("requestMethod") + " " + j.optString("requestPath") + (j.optInt("responseStatusCode") > 0 ? " → " + j.optInt("responseStatusCode") : "") + "  ";
                        sb.append(time).append("  [").append(j.optString("level", "info")).append("]  ").append(req2).append(j.optString("message")).append('\n');
                        n++;
                    } catch (JSONException ignored) { sb.append(line).append('\n'); n++; }
                }
            } catch (java.io.InterruptedIOException done) { /* stream idle – that's all we have */ }
        } catch (IOException ex) {
            if (sb.length() == 0) throw new ApiException(-1, "Network error: " + ex.getMessage());
        }
        return sb.toString();
    }

    // ---- DNS (works only for domains whose DNS is hosted by Vercel)
    public JSONArray dnsRecords(String domain) throws ApiException { JSONArray a = obj("GET", "/v4/domains/" + e(domain) + "/records?limit=100", null).optJSONArray("records"); return a == null ? new JSONArray() : a; }
    public JSONObject addDns(String domain, JSONObject rec) throws ApiException { return obj("POST", "/v2/domains/" + e(domain) + "/records", rec); }
    public void removeDns(String domain, String id) throws ApiException { call("DELETE", "/v2/domains/" + e(domain) + "/records/" + e(id), null); }
    public JSONObject domainInfo(String domain) throws ApiException { JSONObject d = obj("GET", "/v5/domains/" + e(domain), null).optJSONObject("domain"); return d == null ? new JSONObject() : d; }
    public JSONObject projectDomain(String projectId, String domain) throws ApiException { return obj("GET", "/v9/projects/" + e(projectId) + "/domains/" + e(domain), null); }

    // ---- activity, aliases, firewall, git link
    public JSONArray events(String projectId, int limit) throws ApiException {
        JSONArray a = obj("GET", "/v3/events?limit=" + limit + (projectId == null || projectId.isEmpty() ? "" : "&projectIds=" + e(projectId)), null).optJSONArray("events");
        return a == null ? new JSONArray() : a;
    }
    public JSONArray aliases(String deploymentId) throws ApiException { JSONArray a = obj("GET", "/v2/deployments/" + e(deploymentId) + "/aliases", null).optJSONArray("aliases"); return a == null ? new JSONArray() : a; }
    public JSONObject firewall(String projectId) throws ApiException { return obj("GET", "/v1/security/firewall/config/active?projectId=" + e(projectId), null); }
    public void attackMode(String projectId, boolean on) throws ApiException {
        try { call("POST", "/v1/security/attack-mode", new JSONObject().put("projectId", projectId).put("attackModeEnabled", on)); } catch (JSONException ex) { throw new ApiException(-3, ex.getMessage()); }
    }
    public void linkRepo(String projectId, String fullName) throws ApiException {
        try { call("POST", "/v9/projects/" + e(projectId) + "/link", new JSONObject().put("type", "github").put("repo", fullName)); } catch (JSONException ex) { throw new ApiException(-3, ex.getMessage()); }
    }
    public void unlinkRepo(String projectId) throws ApiException { call("DELETE", "/v9/projects/" + e(projectId) + "/link", null); }

    // ---- API inspector
    public static final class Raw { public int code; public long ms; public String body = "", headers = ""; }

    /** Sends any request to api.vercel.com and returns status, timing, rate-limit headers and the (unparsed) body. */
    public Raw raw(String method, String path, String body) throws ApiException {
        if (token.isEmpty()) throw new ApiException(401, "Vercel is not connected.");
        if (!path.startsWith("/")) throw new ApiException(-2, "Path must start with /");
        RequestBody rb = null;
        if (!method.equals("GET") && !method.equals("DELETE")) rb = RequestBody.create(body == null || body.trim().isEmpty() ? "{}" : body, JSON);
        Request req = new Request.Builder().url(url(path)).header("Authorization", "Bearer " + token).header("Accept", "application/json").header("User-Agent", "GitPush-Android").method(method, rb).build();
        long t0 = System.currentTimeMillis();
        try (Response r = GitHubApi.CLIENT.newCall(req).execute()) {
            Raw out = new Raw();
            out.ms = System.currentTimeMillis() - t0;
            out.code = r.code();
            rate(r);
            String t = r.body() == null ? "" : r.body().string();
            StringBuilder h = new StringBuilder();
            for (String k : new String[]{"x-ratelimit-limit", "x-ratelimit-remaining", "x-ratelimit-reset", "x-vercel-id", "retry-after"}) if (r.header(k) != null) h.append(k).append(": ").append(r.header(k)).append('\n');
            out.headers = h.toString();
            out.body = t.length() > 60000 ? t.substring(0, 60000) + "\n…(truncated)" : t;
            try { if (t.trim().startsWith("{")) out.body = new JSONObject(t).toString(2).replace("\\/", "/"); else if (t.trim().startsWith("[")) out.body = new JSONArray(t).toString(2).replace("\\/", "/"); } catch (JSONException ignored) { }
            return out;
        } catch (IOException ex) { throw new ApiException(-1, "Network error: " + ex.getMessage()); }
    }

    /** HTTP status of a public URL (no auth), or -1. */
    public static int status(String url) {
        Request req = new Request.Builder().url(url).header("User-Agent", "GitPush-Android").get().build();
        try (Response r = GitHubApi.CLIENT.newCall(req).execute()) { return r.code(); } catch (Exception ex) { return -1; }
    }

    // ============================================================ v2.6.0 additions
    /** One page of deployments (newest first). [until] = created-timestamp cursor from the previous page, 0 for the first. */
    public JSONArray deploymentsPage(String projectId, int limit, long until) throws ApiException {
        JSONArray a = obj("GET", "/v6/deployments?projectId=" + e(projectId) + "&limit=" + limit + (until > 0 ? "&until=" + until : ""), null).optJSONArray("deployments");
        return a == null ? new JSONArray() : a;
    }

    /** Deployments of a project filtered by state (BUILDING, QUEUED, INITIALIZING, ERROR, READY, CANCELED). */
    public JSONArray deploymentsByState(String projectId, String states, int limit) throws ApiException {
        JSONArray a = obj("GET", "/v6/deployments?projectId=" + e(projectId) + "&limit=" + limit + "&state=" + e(states), null).optJSONArray("deployments");
        return a == null ? new JSONArray() : a;
    }

    /** Assigns a custom alias (a domain already on this project/team) to a deployment. */
    public JSONObject assignAlias(String deploymentId, String alias) throws ApiException {
        try { return obj("POST", "/v2/deployments/" + e(deploymentId) + "/aliases", new JSONObject().put("alias", alias)); }
        catch (JSONException ex) { throw new ApiException(-3, ex.getMessage()); }
    }
    public void removeAlias(String aliasId) throws ApiException { call("DELETE", "/v2/aliases/" + e(aliasId), null); }

    /** Domain settings on a project: redirect target + status code (301/302/307/308) or null to clear. */
    public JSONObject setDomainRedirect(String projectId, String domain, String redirect, int status) throws ApiException {
        try {
            JSONObject b = new JSONObject();
            if (redirect == null || redirect.isEmpty()) b.put("redirect", JSONObject.NULL); else b.put("redirect", redirect).put("redirectStatusCode", status);
            return obj("PATCH", "/v9/projects/" + e(projectId) + "/domains/" + e(domain), b);
        } catch (JSONException ex) { throw new ApiException(-3, ex.getMessage()); }
    }

    /** Generates an automation bypass secret for protected deployments (endpoint unverified). */
    public JSONObject bypassSecret(String projectId) throws ApiException {
        try { return obj("PATCH", "/v1/projects/" + e(projectId) + "/protection-bypass", new JSONObject().put("generate", new JSONObject().put("note", "GitPush"))); }
        catch (JSONException ex) { throw new ApiException(-3, ex.getMessage()); }
    }

    /** Env var upsert helper for presets/copies: one variable. */
    public void putEnv(String projectId, String key, String value, String type, JSONArray targets) throws ApiException {
        try { addEnv(projectId, new JSONObject().put("key", key).put("value", value).put("type", type).put("target", targets)); }
        catch (JSONException ex) { throw new ApiException(-3, ex.getMessage()); }
    }

    /** Changes the type of an existing env var (e.g. to "sensitive"). */
    public void envType(String projectId, String envId, String type) throws ApiException {
        try { updateEnv(projectId, envId, new JSONObject().put("type", type)); } catch (JSONException ex) { throw new ApiException(-3, ex.getMessage()); }
    }

    /** Sends any request to an arbitrary public URL (endpoint tester). Returns status, ms, selected headers and a body excerpt. */
    public static Raw probe(String method, String url, java.util.Map<String, String> headers, String body) throws ApiException {
        RequestBody rb = null;
        if (!method.equals("GET") && !method.equals("HEAD") && !method.equals("DELETE")) rb = RequestBody.create(body == null ? "" : body, JSON);
        Request.Builder b = new Request.Builder().url(url).header("User-Agent", "GitPush-Android");
        if (headers != null) for (java.util.Map.Entry<String, String> h : headers.entrySet()) b.header(h.getKey(), h.getValue());
        Request req = b.method(method, rb).build();
        OkHttpClient c = GitHubApi.CLIENT.newBuilder().callTimeout(25, TimeUnit.SECONDS).build();
        long t0 = System.currentTimeMillis();
        try (Response r = c.newCall(req).execute()) {
            Raw out = new Raw();
            out.ms = System.currentTimeMillis() - t0;
            out.code = r.code();
            StringBuilder h = new StringBuilder();
            for (String k : new String[]{"content-type", "cache-control", "x-vercel-cache", "x-vercel-id", "server", "location", "age"}) if (r.header(k) != null) h.append(k).append(": ").append(r.header(k)).append('\n');
            out.headers = h.toString();
            String t = r.body() == null ? "" : r.body().string();
            out.body = t.length() > 20000 ? t.substring(0, 20000) + "\n…(truncated)" : t;
            return out;
        } catch (IOException ex) { throw new ApiException(-1, "Network error: " + (ex.getMessage() == null ? "request failed" : ex.getMessage())); }
    }

    /** Timed GET of a public URL: [status, ms] ([-1, -1] when unreachable). */
    public static long[] ping(String url) {
        Request req = new Request.Builder().url(url).header("User-Agent", "GitPush-Android").get().build();
        OkHttpClient c = GitHubApi.CLIENT.newBuilder().callTimeout(15, TimeUnit.SECONDS).build();
        long t0 = System.currentTimeMillis();
        try (Response r = c.newCall(req).execute()) { return new long[]{r.code(), System.currentTimeMillis() - t0}; } catch (Exception ex) { return new long[]{-1, -1}; }
    }
}
