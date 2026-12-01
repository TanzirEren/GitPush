package com.gitpush.app.ui;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;

import com.gitpush.app.data.GitHubApi;
import com.gitpush.app.data.Models.Asset;
import com.gitpush.app.util.PathUtils;

/** Everything you can do with one release asset: download, rename, label, replace the file, copy link, delete. */
public final class AssetActions {
    private AssetActions() {}

    public static final int REQ_REPLACE = 602;
    private static Asset target;

    public static String describe(Asset a) {
        return "📦  " + a.name + "\n" + PathUtils.formatSize(a.size) + "  ·  ⬇ " + a.downloads + (a.label == null || a.label.isEmpty() ? "" : "  ·  " + a.label);
    }

    public static void show(final BaseActivity a, final GitHubApi api, final String owner, final String repo, final long releaseId, final Asset s, final Runnable refresh) {
        String[] items = {"⬇  Download to device", "✏  Rename file", "🏷  Edit label", "🔄  Replace with another file…", "🔗  Copy download link", "🌐  Open in browser", "🗑  Delete asset"};
        Ui.pickList(a, s.name, items, i -> {
            if (i == 0) Downloader.request(a, api, "/repos/" + owner + "/" + repo + "/releases/assets/" + s.id, s.name, "application/octet-stream");
            else if (i == 1) Ui.prompt(a, "Rename asset", "File name", s.name, v -> {
                final String n = v.trim();
                if (n.isEmpty() || n.contains("/") || n.contains("\\")) { Ui.toast(a, "Enter a valid file name"); return; }
                if (n.equals(s.name)) return;
                Ui.async(() -> api.updateAsset(owner, repo, s.id, n, null), x -> { Ui.toast(a, "Renamed"); if (refresh != null) refresh.run(); }, e -> Ui.toast(a, e.getMessage()));
            });
            else if (i == 2) Ui.prompt(a, "Asset label", "Shown on GitHub instead of the file name", s.label == null ? "" : s.label, v ->
                    Ui.async(() -> api.updateAsset(owner, repo, s.id, null, v.trim()), x -> { Ui.toast(a, "Label saved"); if (refresh != null) refresh.run(); }, e -> Ui.toast(a, e.getMessage())));
            else if (i == 3) {
                target = s;
                a.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), REQ_REPLACE);
            }
            else if (i == 4) { Ui.copy(a, "url", s.url); Ui.toast(a, "Link copied"); }
            else if (i == 5) Ui.openUrl(a, s.url);
            else Ui.confirmDanger(a, "Delete " + s.name + "?", "This asset is removed from the release.", "Delete",
                        () -> Ui.async(() -> { api.deleteAsset(owner, repo, s.id); return "ok"; }, x -> { Ui.toast(a, "Asset deleted"); if (refresh != null) refresh.run(); }, e -> Ui.toast(a, e.getMessage())));
        });
    }

    /** Call from onActivityResult. Returns true when the result belonged to "Replace". */
    public static boolean onResult(final BaseActivity a, final GitHubApi api, final String owner, final String repo, final long releaseId, int req, int res, Intent data, final Runnable refresh) {
        if (req != REQ_REPLACE) return false;
        final Asset old = target;
        target = null;
        if (res != Activity.RESULT_OK || data == null || data.getData() == null || old == null) return true;
        final Uri u = data.getData();
        Ui.prompt(a, "Name of the new asset", "File name", old.name, v -> {
            String n = v.trim().isEmpty() ? old.name : v.trim();
            AssetUploader.replace(a, api, owner, repo, releaseId, old, u, n, refresh);
            Ui.toast(a, "Replacing in the background – see Transfers");
        });
        return true;
    }

    /** Multi-delete helper: confirm and delete the given assets one by one. */
    public static void deleteMany(final BaseActivity a, final GitHubApi api, final String owner, final String repo, final java.util.List<Asset> list, final Runnable refresh) {
        if (list.isEmpty()) return;
        Ui.confirmDanger(a, "Delete " + list.size() + " asset(s)?", "They are removed from the release.", "Delete", () -> Ui.async(() -> {
            int ok = 0;
            for (Asset x : list) { try { api.deleteAsset(owner, repo, x.id); ok++; } catch (Exception ignored) { } }
            return ok;
        }, n -> { Ui.toast(a, n + " deleted"); if (refresh != null) refresh.run(); }, e -> Ui.toast(a, e.getMessage())));
    }
}
