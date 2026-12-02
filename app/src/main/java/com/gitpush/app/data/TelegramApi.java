package com.gitpush.app.data;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;

import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/** Telegram Bot API (api.telegram.org). Blocking. The bot token is only ever sent to Telegram and never shown in errors. */
public final class TelegramApi {
    private static final MediaType JSON = MediaType.get("application/json");
    private final String token;

    public TelegramApi(String token) { this.token = token == null ? "" : token.trim(); }

    private String scrub(String s) { return s == null ? "" : s.replace(token, "••••"); }

    public JSONObject call(String method, JSONObject body) throws ApiException {
        Request req = new Request.Builder().url("https://api.telegram.org/bot" + token + "/" + method).header("User-Agent", "GitPush-Android")
                .post(RequestBody.create(body == null ? "{}" : body.toString(), JSON)).build();
        try (Response r = GitHubApi.CLIENT.newCall(req).execute()) {
            String t = r.body() == null ? "" : r.body().string();
            JSONObject j;
            try { j = new JSONObject(t); } catch (JSONException e) { throw new ApiException(r.code(), "Telegram returned an unexpected response (" + r.code() + ")"); }
            if (!j.optBoolean("ok")) throw new ApiException(j.optInt("error_code", r.code()), scrub(j.optString("description", "Telegram error " + r.code())));
            return j;
        } catch (IOException e) { throw new ApiException(-1, "Network error: " + scrub(e.getMessage())); }
    }

    public JSONObject me() throws ApiException { return call("getMe", null).optJSONObject("result"); }
    public JSONObject webhookInfo() throws ApiException { return call("getWebhookInfo", null).optJSONObject("result"); }

    public void setWebhook(String url, String secret) throws ApiException {
        try { call("setWebhook", new JSONObject().put("url", url).put("secret_token", secret).put("allowed_updates", new JSONArray().put("message").put("edited_message")).put("drop_pending_updates", false).put("max_connections", 20)); }
        catch (JSONException e) { throw new ApiException(-3, e.getMessage()); }
    }

    public void deleteWebhook(boolean dropPending) throws ApiException {
        try { call("deleteWebhook", new JSONObject().put("drop_pending_updates", dropPending)); } catch (JSONException e) { throw new ApiException(-3, e.getMessage()); }
    }

    public void setCommands(String[][] cmds) throws ApiException {
        try {
            JSONArray a = new JSONArray();
            for (String[] c : cmds) a.put(new JSONObject().put("command", c[0]).put("description", c[1]));
            call("setMyCommands", new JSONObject().put("commands", a));
        } catch (JSONException e) { throw new ApiException(-3, e.getMessage()); }
    }

    public void send(String chatId, String text) throws ApiException {
        try { call("sendMessage", new JSONObject().put("chat_id", chatId).put("text", text)); } catch (JSONException e) { throw new ApiException(-3, e.getMessage()); }
    }

    // ============================================================ v2.6.0 additions
    private JSONArray arr(JSONObject r) { JSONArray a = r.optJSONArray("result"); return a == null ? new JSONArray() : a; }

    /** Full webhook options. [allowed] may be empty (= Telegram default), [ip] may be empty. */
    public void setWebhookFull(String url, String secret, String[] allowed, int maxConn, String ip, boolean dropPending) throws ApiException {
        try {
            JSONObject b = new JSONObject().put("url", url).put("secret_token", secret).put("max_connections", Math.max(1, Math.min(100, maxConn))).put("drop_pending_updates", dropPending);
            if (allowed != null && allowed.length > 0) { JSONArray a = new JSONArray(); for (String s : allowed) a.put(s); b.put("allowed_updates", a); }
            if (ip != null && !ip.isEmpty()) b.put("ip_address", ip);
            call("setWebhook", b);
        } catch (JSONException e) { throw new ApiException(-3, e.getMessage()); }
    }

    // ---- profile
    public JSONObject getName(String lang) throws ApiException { try { return call("getMyName", new JSONObject().put("language_code", lang == null ? "" : lang)).optJSONObject("result"); } catch (JSONException e) { throw new ApiException(-3, e.getMessage()); } }
    public JSONObject getDescription(String lang) throws ApiException { try { return call("getMyDescription", new JSONObject().put("language_code", lang == null ? "" : lang)).optJSONObject("result"); } catch (JSONException e) { throw new ApiException(-3, e.getMessage()); } }
    public JSONObject getShortDescription(String lang) throws ApiException { try { return call("getMyShortDescription", new JSONObject().put("language_code", lang == null ? "" : lang)).optJSONObject("result"); } catch (JSONException e) { throw new ApiException(-3, e.getMessage()); } }
    public void setName(String name, String lang) throws ApiException { try { call("setMyName", new JSONObject().put("name", name).put("language_code", lang == null ? "" : lang)); } catch (JSONException e) { throw new ApiException(-3, e.getMessage()); } }
    public void setDescription(String text, String lang) throws ApiException { try { call("setMyDescription", new JSONObject().put("description", text).put("language_code", lang == null ? "" : lang)); } catch (JSONException e) { throw new ApiException(-3, e.getMessage()); } }
    public void setShortDescription(String text, String lang) throws ApiException { try { call("setMyShortDescription", new JSONObject().put("short_description", text).put("language_code", lang == null ? "" : lang)); } catch (JSONException e) { throw new ApiException(-3, e.getMessage()); } }

    // ---- commands per scope + language
    private static JSONObject scope(String scope) throws JSONException { return new JSONObject().put("type", scope == null || scope.isEmpty() ? "default" : scope); }
    public JSONArray getCommands(String scope, String lang) throws ApiException {
        try { return arr(call("getMyCommands", new JSONObject().put("scope", scope(scope)).put("language_code", lang == null ? "" : lang))); } catch (JSONException e) { throw new ApiException(-3, e.getMessage()); }
    }
    public void setCommands(java.util.List<String[]> cmds, String scope, String lang) throws ApiException {
        try {
            JSONArray a = new JSONArray();
            for (String[] c : cmds) a.put(new JSONObject().put("command", c[0]).put("description", c[1]));
            call("setMyCommands", new JSONObject().put("commands", a).put("scope", scope(scope)).put("language_code", lang == null ? "" : lang));
        } catch (JSONException e) { throw new ApiException(-3, e.getMessage()); }
    }
    public void deleteCommands(String scope, String lang) throws ApiException {
        try { call("deleteMyCommands", new JSONObject().put("scope", scope(scope)).put("language_code", lang == null ? "" : lang)); } catch (JSONException e) { throw new ApiException(-3, e.getMessage()); }
    }

    // ---- menu button: type = commands | default | web_app
    public JSONObject getMenuButton() throws ApiException { return call("getChatMenuButton", null).optJSONObject("result"); }
    public void setMenuButton(String type, String text, String url) throws ApiException {
        try {
            JSONObject mb = new JSONObject().put("type", type);
            if (type.equals("web_app")) mb.put("text", text).put("web_app", new JSONObject().put("url", url));
            call("setChatMenuButton", new JSONObject().put("menu_button", mb));
        } catch (JSONException e) { throw new ApiException(-3, e.getMessage()); }
    }

    // ---- reading updates (only works while no webhook is set)
    public JSONArray getUpdates(int limit) throws ApiException {
        try { return arr(call("getUpdates", new JSONObject().put("limit", limit).put("timeout", 0))); } catch (JSONException e) { throw new ApiException(-3, e.getMessage()); }
    }

    // ---- chats
    public JSONObject getChat(String chat) throws ApiException { try { return call("getChat", new JSONObject().put("chat_id", chat)).optJSONObject("result"); } catch (JSONException e) { throw new ApiException(-3, e.getMessage()); } }
    public int memberCount(String chat) throws ApiException { try { return call("getChatMemberCount", new JSONObject().put("chat_id", chat)).optInt("result"); } catch (JSONException e) { throw new ApiException(-3, e.getMessage()); } }
    public JSONArray admins(String chat) throws ApiException { try { return arr(call("getChatAdministrators", new JSONObject().put("chat_id", chat))); } catch (JSONException e) { throw new ApiException(-3, e.getMessage()); } }
    public JSONObject member(String chat, long userId) throws ApiException { try { return call("getChatMember", new JSONObject().put("chat_id", chat).put("user_id", userId)).optJSONObject("result"); } catch (JSONException e) { throw new ApiException(-3, e.getMessage()); } }
    public void leave(String chat) throws ApiException { try { call("leaveChat", new JSONObject().put("chat_id", chat)); } catch (JSONException e) { throw new ApiException(-3, e.getMessage()); } }

    // ---- sending and editing
    /** Sends text. parse = "" | HTML | MarkdownV2. buttons = rows of {label, url}. Returns the sent message. */
    public JSONObject sendRich(String chat, String text, String parse, java.util.List<java.util.List<String[]>> buttons, boolean noPreview, boolean silent, boolean protect) throws ApiException {
        try {
            JSONObject b = new JSONObject().put("chat_id", chat).put("text", text).put("disable_web_page_preview", noPreview).put("disable_notification", silent).put("protect_content", protect);
            if (parse != null && !parse.isEmpty()) b.put("parse_mode", parse);
            if (buttons != null && !buttons.isEmpty()) b.put("reply_markup", new JSONObject().put("inline_keyboard", keyboard(buttons)));
            return call("sendMessage", b).optJSONObject("result");
        } catch (JSONException e) { throw new ApiException(-3, e.getMessage()); }
    }

    private static JSONArray keyboard(java.util.List<java.util.List<String[]>> rows) throws JSONException {
        JSONArray kb = new JSONArray();
        for (java.util.List<String[]> row : rows) { JSONArray r = new JSONArray(); for (String[] b : row) r.put(new JSONObject().put("text", b[0]).put("url", b[1])); kb.put(r); }
        return kb;
    }

    /** kind = photo | document | video | audio | animation, [url] is a public https URL (or file_id). */
    public JSONObject sendMedia(String chat, String kind, String url, String caption, String parse) throws ApiException {
        try {
            JSONObject b = new JSONObject().put("chat_id", chat).put(kind, url);
            if (caption != null && !caption.isEmpty()) b.put("caption", caption);
            if (parse != null && !parse.isEmpty()) b.put("parse_mode", parse);
            return call("send" + Character.toUpperCase(kind.charAt(0)) + kind.substring(1), b).optJSONObject("result");
        } catch (JSONException e) { throw new ApiException(-3, e.getMessage()); }
    }

    public JSONObject sendPoll(String chat, String question, java.util.List<String> options, boolean anonymous, boolean multiple) throws ApiException {
        try {
            JSONArray o = new JSONArray();
            for (String s : options) o.put(new JSONObject().put("text", s));
            return call("sendPoll", new JSONObject().put("chat_id", chat).put("question", question).put("options", o).put("is_anonymous", anonymous).put("allows_multiple_answers", multiple)).optJSONObject("result");
        } catch (JSONException e) { throw new ApiException(-3, e.getMessage()); }
    }

    public void editText(String chat, long messageId, String text, String parse) throws ApiException {
        try { JSONObject b = new JSONObject().put("chat_id", chat).put("message_id", messageId).put("text", text); if (parse != null && !parse.isEmpty()) b.put("parse_mode", parse); call("editMessageText", b); } catch (JSONException e) { throw new ApiException(-3, e.getMessage()); }
    }
    public void deleteMessage(String chat, long messageId) throws ApiException { try { call("deleteMessage", new JSONObject().put("chat_id", chat).put("message_id", messageId)); } catch (JSONException e) { throw new ApiException(-3, e.getMessage()); } }
    public void pin(String chat, long messageId, boolean silent) throws ApiException { try { call("pinChatMessage", new JSONObject().put("chat_id", chat).put("message_id", messageId).put("disable_notification", silent)); } catch (JSONException e) { throw new ApiException(-3, e.getMessage()); } }
    public void unpin(String chat, long messageId) throws ApiException { try { call("unpinChatMessage", new JSONObject().put("chat_id", chat).put("message_id", messageId)); } catch (JSONException e) { throw new ApiException(-3, e.getMessage()); } }
    public void unpinAll(String chat) throws ApiException { try { call("unpinAllChatMessages", new JSONObject().put("chat_id", chat)); } catch (JSONException e) { throw new ApiException(-3, e.getMessage()); } }
    public JSONObject copyMessage(String chat, String fromChat, long messageId) throws ApiException { try { return call("copyMessage", new JSONObject().put("chat_id", chat).put("from_chat_id", fromChat).put("message_id", messageId)).optJSONObject("result"); } catch (JSONException e) { throw new ApiException(-3, e.getMessage()); } }
    public void action(String chat, String action) throws ApiException { try { call("sendChatAction", new JSONObject().put("chat_id", chat).put("action", action)); } catch (JSONException e) { throw new ApiException(-3, e.getMessage()); } }

    /** Posts a signed synthetic update to the bot's own webhook (end-to-end self test). Returns the HTTP status or -1. */
    public static int selfTest(String webhookUrl, String secret, String chatId) {
        try {
            long now = System.currentTimeMillis() / 1000;
            JSONObject upd = new JSONObject().put("update_id", 0).put("message", new JSONObject().put("message_id", 0).put("date", now)
                    .put("chat", new JSONObject().put("id", Long.parseLong(chatId)).put("type", "private"))
                    .put("from", new JSONObject().put("id", Long.parseLong(chatId)).put("first_name", "GitPush").put("is_bot", false)).put("text", "/ping"));
            Request req = new Request.Builder().url(webhookUrl).header("User-Agent", "GitPush-Android").header("X-Telegram-Bot-Api-Secret-Token", secret).post(RequestBody.create(upd.toString(), JSON)).build();
            try (Response r = GitHubApi.CLIENT.newCall(req).execute()) { return r.code(); }
        } catch (Exception e) { return -1; }
    }
}
