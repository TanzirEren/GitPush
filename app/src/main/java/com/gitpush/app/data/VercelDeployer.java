package com.gitpush.app.data;

import com.gitpush.app.Transfers;
import com.gitpush.app.util.VercelKit;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Direct deployment engine (no Git): ensure project → set env vars → hash + upload files → create deployment → wait.
 * Runs inside a Transfers task so it survives leaving the screen and shows a notification with Cancel.
 */
public final class VercelDeployer {
    private VercelDeployer() {}

    public static final class Item {
        public final String path; public final long size; public final VercelApi.Src src;
        public String sha = "";
        public Item(String path, long size, VercelApi.Src src) { this.path = path; this.size = size; this.src = src; }
    }

    public static final class Env {
        public final String key, value, type; public final List<String> targets;
        public Env(String key, String value, String type, List<String> targets) { this.key = key; this.value = value; this.type = type; this.targets = targets; }
    }

    public static final class Spec {
        public String name = "", target = "production", framework = "", root = "", build = "", install = "", output = "";
        public List<Item> files = new ArrayList<>();
        public List<Env> envs = new ArrayList<>();
    }

    /** Returns the final deployment JSON; "_host" holds the best public host and "_project" the project id. */
    public static JSONObject deploy(final Transfers.Task t, final VercelApi v, Spec s) throws Exception {
        // 1 --- project
        t.note = "Preparing project…"; t.progress(0, 0);
        JSONObject project;
        try {
            project = v.project(s.name);
            JSONObject patch = new JSONObject();
            if (!s.build.isEmpty()) patch.put("buildCommand", s.build);
            if (!s.install.isEmpty()) patch.put("installCommand", s.install);
            if (!s.output.isEmpty()) patch.put("outputDirectory", s.output);
            if (!s.root.isEmpty()) patch.put("rootDirectory", s.root);
            if (!s.framework.isEmpty() && !s.framework.equals(VercelKit.FRAMEWORKS[0])) patch.put("framework", s.framework.equals("other") ? JSONObject.NULL : s.framework);
            if (patch.length() > 0) v.updateProject(project.optString("id"), patch);
        } catch (ApiException e) {
            if (e.code != 404) throw e;
            JSONObject b = new JSONObject().put("name", s.name);
            if (!s.framework.isEmpty() && !s.framework.equals(VercelKit.FRAMEWORKS[0])) b.put("framework", s.framework.equals("other") ? JSONObject.NULL : s.framework);
            if (!s.build.isEmpty()) b.put("buildCommand", s.build);
            if (!s.install.isEmpty()) b.put("installCommand", s.install);
            if (!s.output.isEmpty()) b.put("outputDirectory", s.output);
            if (!s.root.isEmpty()) b.put("rootDirectory", s.root);
            project = v.createProject(b);
        }
        final String pid = project.optString("id");
        t.check();

        // 2 --- environment variables (applies to THIS and future deployments only)
        if (!s.envs.isEmpty()) {
            t.note = "Saving " + s.envs.size() + " environment variable(s)…";
            JSONArray body = new JSONArray();
            for (Env e : s.envs) {
                JSONArray tg = new JSONArray();
                for (String x : e.targets) if (!(e.type.equals("sensitive") && x.equals("development"))) tg.put(x);   // sensitive vars can't target development
                if (tg.length() == 0) continue;
                body.put(new JSONObject().put("key", e.key).put("value", e.value).put("type", e.type).put("target", tg));
            }
            if (body.length() > 0) v.addEnv(pid, body);
        }
        t.check();

        // 3 --- hash
        long total = 0;
        for (Item it : s.files) total += it.size;
        long hashed = 0;
        for (Item it : s.files) {
            t.check();
            t.note = "Hashing files…";
            it.sha = VercelKit.sha1(it.src.open());
            hashed += it.size;
            t.progress(hashed, Math.max(1, total));
        }

        // 4 --- upload (unique contents, 4 in parallel)
        final Map<String, Item> unique = new LinkedHashMap<>();
        for (Item it : s.files) if (!unique.containsKey(it.sha)) unique.put(it.sha, it);
        long upTotal = 0;
        for (Item it : unique.values()) upTotal += it.size;
        final long upTotalF = Math.max(1, upTotal);
        final AtomicLong sent = new AtomicLong();
        final long[] failedAt = {0};
        final Exception[] failure = {null};
        ExecutorService pool = Executors.newFixedThreadPool(4);
        List<Future<?>> fs = new ArrayList<>();
        t.note = "Uploading " + unique.size() + " file(s)…";
        for (final Item it : unique.values()) {
            fs.add(pool.submit(() -> {
                if (failure[0] != null || t.cancelled) return;
                try { v.uploadFile(it.sha, it.size, it.src); sent.addAndGet(it.size); t.progress(sent.get(), upTotalF); }
                catch (Exception e) { synchronized (failedAt) { if (failure[0] == null) failure[0] = e; } }
            }));
        }
        pool.shutdown();
        try {
            while (!pool.awaitTermination(300, TimeUnit.MILLISECONDS)) { if (t.cancelled) { pool.shutdownNow(); break; } }
        } catch (InterruptedException ie) { pool.shutdownNow(); }
        t.check();
        if (failure[0] != null) throw failure[0];

        // 5 --- create the deployment
        t.note = "Creating deployment…"; t.progress(0, 0);
        JSONArray files = new JSONArray();
        for (Item it : s.files) files.put(new JSONObject().put("file", it.path).put("sha", it.sha).put("size", it.size));
        JSONObject settings = new JSONObject();
        if (!s.build.isEmpty()) settings.put("buildCommand", s.build);
        if (!s.install.isEmpty()) settings.put("installCommand", s.install);
        if (!s.output.isEmpty()) settings.put("outputDirectory", s.output);
        if (!s.root.isEmpty()) settings.put("rootDirectory", s.root);
        if (!s.framework.isEmpty() && !s.framework.equals(VercelKit.FRAMEWORKS[0])) settings.put("framework", s.framework.equals("other") ? JSONObject.NULL : s.framework);
        JSONObject dep = v.deployFiles(s.name, files, settings, s.target);
        final String id = dep.optString("id", dep.optString("uid"));

        // 6 --- wait for the build
        String state = dep.optString("readyState", dep.optString("status"));
        for (int i = 0; i < 240 && !VercelKit.finished(state); i++) {
            t.check();
            t.note = "Build: " + VercelKit.stateLabel(state);
            Thread.sleep(4000);
            dep = v.deployment(id);
            state = dep.optString("readyState", dep.optString("status"));
        }
        if (!"READY".equals(state)) {
            String why = dep.optString("errorMessage");
            throw new Exception("Deployment " + VercelKit.stateLabel(state).toLowerCase() + (why.isEmpty() ? "" : ": " + why) + " (open Deployments → Build logs)");
        }
        List<String> aliases = new ArrayList<>();
        JSONArray al = dep.optJSONArray("alias");
        if (al != null) for (int i = 0; i < al.length(); i++) aliases.add(al.optString(i));
        if (aliases.isEmpty()) try { JSONArray a2 = v.aliases(id); for (int i = 0; i < a2.length(); i++) aliases.add(a2.optJSONObject(i).optString("alias")); } catch (Exception ignored) { }
        dep.put("_host", VercelKit.bestHost(aliases, s.name, dep.optString("url")));
        dep.put("_project", pid);
        t.note = "Live at " + VercelKit.https(dep.optString("_host"));
        return dep;
    }
}
