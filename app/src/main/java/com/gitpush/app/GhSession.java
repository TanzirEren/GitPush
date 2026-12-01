package com.gitpush.app;

import android.webkit.CookieManager;

/**
 * GitHub's web IDE (github.dev) is authorised by a normal github.com browser session, not by an API token – there is no
 * API to mint one. GitPush therefore keeps one persistent web session in the app's WebView cookie store, checks it before
 * opening a codespace, and shows a guided one-time sign-in when it is missing, expired or belongs to another account.
 */
public final class GhSession {
    private GhSession() {}

    private static String cookies() {
        try { String c = CookieManager.getInstance().getCookie("https://github.com"); return c == null ? "" : c; } catch (Exception e) { return ""; }
    }

    public static boolean isLoggedIn() { return cookies().contains("logged_in=yes"); }

    /** github.com login of the signed-in web session ("" when unknown). */
    public static String user() {
        for (String part : cookies().split(";")) {
            String p = part.trim();
            if (p.startsWith("dotcom_user=")) return p.substring("dotcom_user=".length());
        }
        return "";
    }

    /** Signed in, and (when known) as the same account GitPush uses. */
    public static boolean matches(String appLogin) {
        if (!isLoggedIn()) return false;
        String u = user();
        return u.isEmpty() || appLogin == null || appLogin.isEmpty() || u.equalsIgnoreCase(appLogin);
    }

    public static void flush() { try { CookieManager.getInstance().flush(); } catch (Exception ignored) { } }

    public static void clear(Runnable done) {
        try { CookieManager.getInstance().removeAllCookies(v -> { flush(); if (done != null) done.run(); }); }
        catch (Exception e) { if (done != null) done.run(); }
    }
}
