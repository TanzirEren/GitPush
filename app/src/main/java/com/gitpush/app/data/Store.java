package com.gitpush.app.data;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.security.crypto.EncryptedSharedPreferences;
import androidx.security.crypto.MasterKey;

import com.gitpush.app.data.Models.Account;
import com.gitpush.app.data.Models.HistoryEntry;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Tokens live in EncryptedSharedPreferences (Android Keystore-backed AES-256).
 * If the Keystore is unavailable the tokens are kept in memory only (never written in plain text).
 */
public class Store {
    private final Context ctx;
    private final SharedPreferences secure;
    public final SharedPreferences prefs;
    private String memAccounts = "[]";
    private String memActive = "";
    private String memAiKey = "";

    public Store(Context ctx) {
        this.ctx = ctx.getApplicationContext();
        this.prefs = ctx.getSharedPreferences("gitpush_settings", Context.MODE_PRIVATE);
        this.secure = openSecure();
    }

    private SharedPreferences create() throws Exception {
        MasterKey key = new MasterKey.Builder(ctx).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build();
        return EncryptedSharedPreferences.create(ctx, "gitpush_secure", key,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM);
    }

    private SharedPreferences openSecure() {
        try { return create(); } catch (Exception e) {
            try { ctx.deleteSharedPreferences("gitpush_secure"); return create(); } catch (Exception e2) { return null; }
        }
    }

    // ---- accounts ----
    public List<Account> loadAccounts() {
        List<Account> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(secure != null ? secure.getString("accounts", "[]") : memAccounts);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                out.add(new Account(o.getString("login"), o.isNull("name") ? null : o.optString("name"), o.optString("avatar"),
                        o.getString("token"), o.optString("scopes"), o.optString("type", "pat")));
            }
        } catch (Exception ignored) { }
        return out;
    }

    public void saveAccounts(List<Account> list, String active) {
        JSONArray arr = new JSONArray();
        try {
            for (Account a : list) {
                arr.put(new JSONObject().put("login", a.login).put("name", a.name == null ? JSONObject.NULL : a.name)
                        .put("avatar", a.avatar).put("token", a.token).put("scopes", a.scopes).put("type", a.authType));
            }
        } catch (Exception ignored) { }
        if (secure != null) secure.edit().putString("accounts", arr.toString()).putString("active", active == null ? "" : active).apply();
        else { memAccounts = arr.toString(); memActive = active == null ? "" : active; }
    }

    public String activeLogin() { return secure != null ? secure.getString("active", "") : memActive; }

    // ---- settings ----
    public String theme() { return prefs.getString("theme", "system"); }
    public void theme(String v) { prefs.edit().putString("theme", v).apply(); }
    public int accent() { return prefs.getInt("accent", 0); }
    public void accent(int v) { prefs.edit().putInt("accent", v).apply(); }
    public boolean compact() { return prefs.getBoolean("compact", false); }
    public void compact(boolean v) { prefs.edit().putBoolean("compact", v).apply(); }
    public boolean haptics() { return prefs.getBoolean("haptics", true); }
    public void haptics(boolean v) { prefs.edit().putBoolean("haptics", v).apply(); }
    public boolean onboardingDone() { return prefs.getBoolean("onboarding_done", false); }
    public void onboardingDone(boolean v) { prefs.edit().putBoolean("onboarding_done", v).apply(); }
    public String clientId() { return prefs.getString("client_id", ""); }
    public void clientId(String v) { prefs.edit().putString("client_id", v).apply(); }

    // ---- Vercel accounts (tokens stored encrypted; the old single token is migrated on first read) ----
    private String memVercel = "", memVAccounts = "";

    public static final class VAccount {
        public String name = "", token = "", team = "", teamName = "Personal";
    }

    private String vRaw() { return secure != null ? secure.getString("vercel_accounts", "") : memVAccounts; }

    public List<VAccount> vercelAccounts() {
        List<VAccount> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(vRaw().isEmpty() ? "[]" : vRaw());
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                VAccount a = new VAccount();
                a.name = o.optString("name"); a.token = o.optString("token"); a.team = o.optString("team"); a.teamName = o.optString("teamName", "Personal");
                if (!a.token.isEmpty()) out.add(a);
            }
        } catch (Exception ignored) { }
        if (out.isEmpty()) {   // migrate the v2.4 single token
            String legacy = secure != null ? secure.getString("vercel_token", "") : memVercel;
            if (!legacy.isEmpty()) {
                VAccount a = new VAccount();
                a.name = "Account 1"; a.token = legacy; a.team = prefs.getString("vercel_team", ""); a.teamName = prefs.getString("vercel_team_name", "Personal");
                out.add(a);
                vercelSave(out, 0);
                if (secure != null) secure.edit().remove("vercel_token").apply(); else memVercel = "";
            }
        }
        return out;
    }

    public void vercelSave(List<VAccount> list, int active) {
        JSONArray arr = new JSONArray();
        try { for (VAccount a : list) arr.put(new JSONObject().put("name", a.name).put("token", a.token).put("team", a.team).put("teamName", a.teamName)); } catch (Exception ignored) { }
        if (secure != null) secure.edit().putString("vercel_accounts", arr.toString()).apply(); else memVAccounts = arr.toString();
        prefs.edit().putInt("vercel_active", Math.max(0, Math.min(active, Math.max(0, list.size() - 1)))).apply();
    }

    public int vercelActiveIndex() { return prefs.getInt("vercel_active", 0); }

    public VAccount vercelActive() {
        List<VAccount> l = vercelAccounts();
        if (l.isEmpty()) return null;
        int i = vercelActiveIndex();
        return l.get(i >= 0 && i < l.size() ? i : 0);
    }

    public void vercelAdd(String name, String token) {
        List<VAccount> l = vercelAccounts();
        VAccount a = new VAccount();
        a.name = name == null || name.trim().isEmpty() ? "Account " + (l.size() + 1) : name.trim(); a.token = token;
        l.add(a);
        vercelSave(l, l.size() - 1);
    }

    public void vercelRemove(int i) {
        List<VAccount> l = vercelAccounts();
        if (i < 0 || i >= l.size()) return;
        int act = vercelActiveIndex();
        l.remove(i);
        vercelSave(l, i < act ? act - 1 : act);
    }

    public void vercelSwitch(int i) { prefs.edit().putInt("vercel_active", i).apply(); }

    public void vercelRename(int i, String name) {
        List<VAccount> l = vercelAccounts();
        if (i >= 0 && i < l.size() && name != null && !name.trim().isEmpty()) { l.get(i).name = name.trim(); vercelSave(l, vercelActiveIndex()); }
    }

    /** Token of the active account ("" = not connected). */
    public String vercelToken() { VAccount a = vercelActive(); return a == null ? "" : a.token; }

    /** Sets the token of the active account; "" removes the active account. */
    public void vercelToken(String v) {
        if (v == null || v.isEmpty()) { vercelRemove(vercelActiveIndex()); return; }
        List<VAccount> l = vercelAccounts();
        if (l.isEmpty()) { vercelAdd("Account 1", v); return; }
        l.get(Math.min(vercelActiveIndex(), l.size() - 1)).token = v;
        vercelSave(l, vercelActiveIndex());
    }

    /** Selected Vercel team id of the active account ("" = personal). */
    public String vercelTeam() { VAccount a = vercelActive(); return a == null ? "" : a.team; }
    public String vercelTeamName() { VAccount a = vercelActive(); return a == null ? "Personal" : a.teamName; }
    public void vercelTeam(String id, String name) {
        List<VAccount> l = vercelAccounts();
        if (l.isEmpty()) return;
        VAccount a = l.get(Math.min(vercelActiveIndex(), l.size() - 1));
        a.team = id == null ? "" : id; a.teamName = name == null ? "Personal" : name;
        vercelSave(l, vercelActiveIndex());
    }

    // ---- Telegram bots managed from the Vercel module (tokens encrypted) ----
    private String memTg = "";
    public String tgBots() { return secure != null ? secure.getString("tg_bots", "[]") : (memTg.isEmpty() ? "[]" : memTg); }
    public void tgBots(String json) { if (secure != null) secure.edit().putString("tg_bots", json).apply(); else memTg = json; }

    // ---- AI assistant (key is stored encrypted) ----
    public String aiProvider() { return prefs.getString("ai_provider", "anthropic"); }
    public String aiBase() { return prefs.getString("ai_base", "https://api.anthropic.com"); }
    public String aiModel() { return prefs.getString("ai_model", "claude-sonnet-5-5"); }
    public String aiKey() { return secure != null ? secure.getString("ai_key", "") : memAiKey; }
    public void aiConfig(String provider, String base, String model, String key) {
        prefs.edit().putString("ai_provider", provider).putString("ai_base", base).putString("ai_model", model).apply();
        if (secure != null) secure.edit().putString("ai_key", key).apply(); else memAiKey = key;
    }

    // ---- download folder (SAF tree uri) ----
    public String downloadTree() { return prefs.getString("download_tree", ""); }
    public void downloadTree(String v) { prefs.edit().putString("download_tree", v == null ? "" : v).apply(); }

    // ---- key vault (keystores + passwords, kept in the encrypted store; in memory only if the Keystore is unavailable) ----
    private String memVault = "[]";
    public String vaultJson() { return secure != null ? secure.getString("key_vault", "[]") : memVault; }
    public void vaultJson(String v) { if (secure != null) secure.edit().putString("key_vault", v).apply(); else memVault = v; }

    // ---- favourite repos ----
    public java.util.Set<String> favorites() { return new java.util.HashSet<>(prefs.getStringSet("favorites", new java.util.HashSet<>())); }
    public void favorites(java.util.Set<String> v) { prefs.edit().putStringSet("favorites", v).apply(); }

    // ---- upload history (not secret) ----
    public List<HistoryEntry> loadHistory() {
        List<HistoryEntry> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(prefs.getString("history", "[]"));
            for (int i = 0; i < arr.length(); i++) out.add(HistoryEntry.fromJson(arr.getJSONObject(i)));
        } catch (Exception ignored) { }
        return out;
    }

    public void saveHistory(List<HistoryEntry> list) {
        JSONArray arr = new JSONArray();
        for (int i = 0; i < list.size() && i < 300; i++) arr.put(list.get(i).toJson());
        prefs.edit().putString("history", arr.toString()).apply();
    }
}
