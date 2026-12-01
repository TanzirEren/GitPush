package com.gitpush.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.PowerManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Background transfer engine: downloads, uploads and watchers run here, not inside an activity. Each task has its own
 * progress notification (with Cancel), the foreground service + a wake lock keep the process alive with the screen off,
 * and a short history survives restarts.
 */
public final class Transfers {
    private Transfers() {}

    public static final int QUEUED = 0, RUNNING = 1, DONE = 2, FAILED = 3, CANCELLED = 4;
    private static final String CH_PROGRESS = "transfers", CH_DONE = "transfers_done";

    public interface Work { void run(Task t) throws Exception; }

    public static final class Task {
        public final int id;
        public final String kind, title;
        public volatile int state = QUEUED;
        public volatile long done, total;
        public volatile String note = "", error = "", openUri = "";
        public volatile boolean cancelled;
        public final long created = System.currentTimeMillis();
        public volatile long ended;
        Work work;
        Runnable after;
        private long lastNotify;

        Task(int id, String kind, String title) { this.id = id; this.kind = kind; this.title = title; }

        public boolean active() { return state == QUEUED || state == RUNNING; }
        public boolean retryable() { return work != null && (state == FAILED || state == CANCELLED); }

        /** Call from the work loop; throws when the user cancelled. */
        public void check() throws IOException { if (cancelled) throw new IOException("Cancelled"); }

        /** Like check() but unchecked, for use inside progress callbacks. */
        public void check2() { if (cancelled) throw new RuntimeException("Cancelled"); }

        public void progress(long d, long t) {
            done = d; total = t;
            long now = System.currentTimeMillis();
            if (now - lastNotify > 700) { lastNotify = now; notifyProgress(this); }
        }
    }

    private static final List<Task> ALL = new CopyOnWriteArrayList<>();
    private static final ThreadPoolExecutor EX = new ThreadPoolExecutor(3, 3, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<Runnable>());
    private static int seq = 0, running = 0;
    private static boolean loaded;
    private static PowerManager.WakeLock wake;

    // ------------------------------------------------------------------ API
    public static Task submit(String kind, String title, Work w) { return submit(kind, title, w, null); }

    public static synchronized Task submit(String kind, String title, Work w, Runnable afterOk) {
        loadHistory();
        Task t = new Task(++seq, kind, title);
        t.work = w; t.after = afterOk;
        ALL.add(0, t);
        launch(t);
        return t;
    }

    public static List<Task> snapshot() { loadHistory(); return new ArrayList<>(ALL); }

    public static int activeCount() { int n = 0; for (Task t : ALL) if (t.active()) n++; return n; }

    public static void cancel(Task t) { t.cancelled = true; if (t.state == QUEUED) finish(t, CANCELLED, "Cancelled"); }

    public static synchronized void retry(Task t) {
        if (!t.retryable()) return;
        ALL.remove(t);
        submit(t.kind, t.title, t.work, t.after);
    }

    public static synchronized void remove(Task t) { if (!t.active()) { ALL.remove(t); persist(); } }

    public static synchronized void clearFinished() { for (Task t : new ArrayList<>(ALL)) if (!t.active()) ALL.remove(t); persist(); }

    public static void cancelById(int id) { for (Task t : ALL) if (t.id == id) cancel(t); }

    /** Wraps a stream so a cancelled task stops writing. */
    public static OutputStream guard(final OutputStream os, final Task t) {
        return new OutputStream() {
            @Override public void write(int b) throws IOException { t.check(); os.write(b); }
            @Override public void write(byte[] b, int off, int len) throws IOException { t.check(); os.write(b, off, len); }
            @Override public void flush() throws IOException { os.flush(); }
            @Override public void close() throws IOException { os.close(); }
        };
    }

    // ------------------------------------------------------------------ run
    private static void launch(final Task t) {
        final GitPushApp app = GitPushApp.get();
        EX.execute(() -> {
            if (t.cancelled) { finish(t, CANCELLED, "Cancelled"); return; }
            start(t);
            try { t.work.run(t); finish(t, t.cancelled ? CANCELLED : DONE, t.cancelled ? "Cancelled" : t.note); }
            catch (Throwable e) {
                String m = e.getMessage() == null ? e.toString() : e.getMessage();
                finish(t, t.cancelled || m.contains("Cancelled") ? CANCELLED : FAILED, m);
            }
        });
    }

    private static synchronized void start(Task t) {
        t.state = RUNNING;
        running++;
        Context c = GitPushApp.get();
        KeepAliveService.begin(c, t.kind + ": " + t.title);
        try {
            if (wake == null) { PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE); wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "gitpush:transfers"); wake.setReferenceCounted(false); }
            wake.acquire(60 * 60 * 1000L);
        } catch (Exception ignored) { }
        persist();
        notifyProgress(t);
    }

    private static synchronized void finish(final Task t, int state, String msg) {
        boolean wasRunning = t.state == RUNNING;
        t.state = state;
        t.ended = System.currentTimeMillis();
        if (state == FAILED || state == CANCELLED) t.error = msg == null ? "" : msg;
        Context c = GitPushApp.get();
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        try { nm.cancel(5000 + t.id); } catch (Exception ignored) { }
        if (wasRunning) {
            running = Math.max(0, running - 1);
            KeepAliveService.end(c);
            if (running == 0) { try { if (wake != null && wake.isHeld()) wake.release(); } catch (Exception ignored) { } }
        }
        persist();
        if (state == DONE) {
            done(c, t, "✓ " + t.kind + " finished", t.title + (t.note.isEmpty() ? "" : "\n" + t.note));
            if (t.after != null) GitPushApp.get().main.post(t.after);
        } else if (state == FAILED) done(c, t, "✗ " + t.kind + " failed", t.title + "\n" + t.error);
    }

    // ------------------------------------------------------------------ notifications
    private static PendingIntent open(Context c, int id) {
        int f = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        return PendingIntent.getActivity(c, id, new Intent(c, TransfersActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), f);
    }

    @SuppressWarnings("deprecation")
    private static Notification.Builder builder(Context c, String ch, String name, int imp) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) { nm.createNotificationChannel(new NotificationChannel(ch, name, imp)); return new Notification.Builder(c, ch); }
        return new Notification.Builder(c);
    }

    private static boolean canNotify(Context c) {
        return !(Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED);
    }

    @SuppressWarnings("deprecation")
    static void notifyProgress(Task t) {
        Context c = GitPushApp.get();
        if (!canNotify(c) || t.state != RUNNING) return;
        Notification.Builder b = builder(c, CH_PROGRESS, "Transfers in progress", NotificationManager.IMPORTANCE_LOW);
        b.setSmallIcon(t.kind.startsWith("Up") || t.kind.equals("Replace") ? android.R.drawable.stat_sys_upload : android.R.drawable.stat_sys_download)
                .setContentTitle(t.kind + ": " + t.title).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open(c, t.id));
        String txt = t.total > 0 ? com.gitpush.app.util.PathUtils.formatSize(t.done) + " / " + com.gitpush.app.util.PathUtils.formatSize(t.total) : t.done > 0 ? com.gitpush.app.util.PathUtils.formatSize(t.done) : (t.note.isEmpty() ? "Working…" : t.note);
        b.setContentText(txt);
        if (t.total > 0) b.setProgress(100, (int) Math.min(100, t.done * 100 / t.total), false); else b.setProgress(0, 0, true);
        int f = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent cancel = PendingIntent.getBroadcast(c, 9000 + t.id, new Intent(c, TransferReceiver.class).putExtra("id", t.id), f);
        b.addAction(new Notification.Action.Builder(null, "Cancel", cancel).build());
        try { ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).notify(5000 + t.id, b.build()); } catch (Exception ignored) { }
        if (t.total > 0) KeepAliveService.update(c, t.kind + ": " + t.title, (int) Math.min(100, t.done * 100 / t.total));
    }

    @SuppressWarnings("deprecation")
    private static void done(Context c, Task t, String title, String text) {
        if (!canNotify(c)) return;
        Notification.Builder b = builder(c, CH_DONE, "Transfer results", NotificationManager.IMPORTANCE_DEFAULT);
        b.setSmallIcon(t.state == DONE ? android.R.drawable.stat_sys_download_done : android.R.drawable.stat_notify_error).setContentTitle(title).setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text)).setAutoCancel(true).setContentIntent(open(c, 100 + t.id));
        try { ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).notify(7000 + t.id, b.build()); } catch (Exception ignored) { }
    }

    // ------------------------------------------------------------------ history (survives restarts)
    private static synchronized void loadHistory() {
        if (loaded) return;
        loaded = true;
        try {
            JSONArray a = new JSONArray(GitPushApp.get().state.store.prefs.getString("transfers", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Task t = new Task(++seq, o.optString("k"), o.optString("t"));
                int s = o.optInt("s");
                t.state = s == RUNNING || s == QUEUED ? FAILED : s;
                t.error = s == RUNNING || s == QUEUED ? "Interrupted – the app was closed or Android stopped it. Start it again." : o.optString("e");
                t.total = o.optLong("n"); t.done = t.state == DONE ? t.total : 0; t.ended = o.optLong("d"); t.openUri = o.optString("u");
                ALL.add(t);
            }
        } catch (Exception ignored) { }
    }

    private static synchronized void persist() {
        JSONArray a = new JSONArray();
        int n = 0;
        try {
            for (Task t : ALL) {
                if (n++ >= 40) break;
                a.put(new JSONObject().put("k", t.kind).put("t", t.title).put("s", t.state).put("e", t.error).put("n", t.total).put("d", t.ended).put("u", t.openUri));
            }
        } catch (Exception ignored) { }
        GitPushApp.get().state.store.prefs.edit().putString("transfers", a.toString()).apply();
    }
}
