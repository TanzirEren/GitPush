package com.gitpush.app.data;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;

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

    /** Returns the parsed JSON (object or array) or an empty object for empty bodies. */
    public Object call(String method, String path, Object body) throws ApiException {
        if (token.isEmpty()) throw new ApiException(401, "Vercel is not connected. Open Vercel → ⋯ → Connect.");
        RequestBody rb = null;
        if (body != null) rb = RequestBody.create(body.toString(), JSON);
        else if (!method.equals("GET") && !method.equals("DELETE")) rb = RequestBody.create("{}", JSON);
        Request req = new Request.Builder().url(url(path)).header("Authorization", "Bearer " + token).header("Accept", "application/json")
                .header("User-Agent", "GitPush-Android").method(method, rb).build();
        try (Response r = GitHubApi.CLIENT.newCall(req).execute()) {
            String t = r.body() == null ? "" : r.body().string();
            if (!r.isSuccessful()) throw new ApiException(r.code(), message(r.code(), t));
            t = t.trim();
            if (t.isEmpty()) return new JSONObject();
            if (t.startsWith("[")) return new JSONArray(t);
            if (t.startsWith("{")) return new JSONObject(t);
            return new JSONObject().put("text", t);   // NDJSON etc.
        } catch (IOException e) { throw new ApiException(-1, "Network error: " + (e.getMessage() == null ? "request failed" : e.getMessage())); }
        catch (JSONException e) { throw new ApiException(-3, "Unexpected Vercel response"); }
    }

    private static String message(int code, String body) {
        try {
            JSONObject e = new JSONObject(body).optJSONObject("error");
            if (e != null) {
                String m = e.optString("message", "Vercel error " + code);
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
}
