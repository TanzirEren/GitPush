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
}
