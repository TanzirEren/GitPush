package com.gitpush.app.ui;

import android.content.Intent;
import android.net.Uri;

import com.gitpush.app.GitPushApp;
import com.gitpush.app.Transfers;
import com.gitpush.app.data.GitHubApi;
import com.gitpush.app.data.Models.Asset;
import com.gitpush.app.data.Stager;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** Uploads picked files as release assets in the background (one transfer per file, with notifications). */
public final class AssetUploader {
    private AssetUploader() {}

    public static void upload(final BaseActivity a, final GitHubApi api, final String owner, final String repo, final long releaseId,
                              final List<Uri> uris, final Runnable done) {
        if (uris.isEmpty()) { if (done != null) done.run(); return; }
        final android.content.Context app = GitPushApp.get();
        final AtomicInteger left = new AtomicInteger(uris.size());
        for (final Uri u : uris) {
            try { a.getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION); } catch (Exception ignored) { }
            String[] ns = Stager.nameAndSize(a, u);
            final String name = ns[0];
            final long size = Long.parseLong(ns[1]);
            final String mime = a.getContentResolver().getType(u);
            Transfers.submit("Upload", name, t -> {
                try {
                    api.uploadAsset(owner, repo, releaseId, name, mime, size, () -> app.getContentResolver().openInputStream(u), (d, tt) -> { t.check2(); t.progress(d, tt > 0 ? tt : size); });
                    t.note = "Uploaded to " + repo;
                } finally { if (left.decrementAndGet() == 0 && done != null) GitPushApp.get().main.post(done); }
            });
        }
        Ui.toast(a, "Uploading " + uris.size() + " file(s) in the background – see Transfers");
    }

    /**
     * Replaces [old] with a new file: upload under a temporary name, delete the old asset, then give the new one the final name.
     * If the upload fails the old asset is untouched.
     */
    public static void replace(final BaseActivity a, final GitHubApi api, final String owner, final String repo, final long releaseId,
                               final Asset old, final Uri u, final String finalName, final Runnable done) {
        final android.content.Context app = GitPushApp.get();
        try { a.getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION); } catch (Exception ignored) { }
        String[] ns = Stager.nameAndSize(a, u);
        final long size = Long.parseLong(ns[1]);
        final String mime = a.getContentResolver().getType(u);
        Transfers.submit("Replace", finalName, t -> {
            String tmp = "gp-new-" + System.currentTimeMillis() + "-" + finalName;
            Asset n = api.uploadAsset(owner, repo, releaseId, tmp, mime, size, () -> app.getContentResolver().openInputStream(u), (d, tt) -> { t.check2(); t.progress(d, tt > 0 ? tt : size); });
            t.note = "Swapping with the old asset…";
            api.deleteAsset(owner, repo, old.id);
            api.updateAsset(owner, repo, n.id, finalName, old.label == null || old.label.isEmpty() ? null : old.label);
            t.note = "Replaced " + finalName;
        }, done);
    }
}
