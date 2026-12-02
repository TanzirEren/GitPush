package com.gitpush.app.ui;

import android.app.Activity;

import com.gitpush.app.GitPushApp;
import com.gitpush.app.Notifier;
import com.gitpush.app.Transfers;
import com.gitpush.app.data.ApiException;
import com.gitpush.app.data.GitHubApi;
import com.gitpush.app.data.Models;
import com.gitpush.app.data.TelegramApi;
import com.gitpush.app.data.VercelApi;
import com.gitpush.app.data.VercelDeployer;
import com.gitpush.app.util.BotTemplates;
import com.gitpush.app.util.ProKit;
import com.gitpush.app.util.TelegramKit;
import com.gitpush.app.util.VercelKit;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** v2.6.0 Telegram bot control. A bot record lives in Store.tgBots(): username, token, project, secret, webhook, template, config, audience, cron. */
public final class BotTools {
    private BotTools() {}

    private static VercelApi vc() { return VercelApi.of(GitPushApp.get().state.store); }
    private static GitHubApi gh() { return GitPushApp.get().state.api(); }
    private static String s(JSONObject o, String k) { return o == null || o.isNull(k) ? "" : o.optString(k, ""); }
    private static <T> void run(Activity a, Ui.Task<T> t, Ui.Cb<T> ok) { Ui.async(t, ok, e -> Ui.toast(a, e.getMessage() == null ? "Failed" : e.getMessage())); }

    // ================================================================= bot records
    public static JSONArray bots() { try { return new JSONArray(GitPushApp.get().state.store.tgBots()); } catch (Exception e) { return new JSONArray(); } }
    private static void save(JSONArray b) { GitPushApp.get().state.store.tgBots(b.toString()); }

    public static JSONObject byUser(String user) {
        JSONArray b = bots();
        for (int i = 0; i < b.length(); i++) if (user.equals(b.optJSONObject(i).optString("username"))) return b.optJSONObject(i);
        return null;
    }

    public static void put(String token, String key, Object val) {
        JSONArray b = bots();
        try { for (int i = 0; i < b.length(); i++) if (b.optJSONObject(i).optString("token").equals(token)) b.optJSONObject(i).put(key, val); } catch (Exception ignored) { }
        save(b);
    }

    private static JSONObject cfg(JSONObject bot) { JSONObject c = bot.optJSONObject("config"); return c == null ? new JSONObject() : c; }
    private static JSONArray audience(JSONObject bot) { JSONArray c = bot.optJSONArray("audience"); return c == null ? new JSONArray() : c; }
    private static String template(JSONObject bot) { return s(bot, "template").isEmpty() ? "configurable" : s(bot, "template"); }
    private static TelegramApi api(JSONObject bot) { return new TelegramApi(s(bot, "token")); }
    private static String pretty(JSONObject j) { try { return j.toString(2).replace("\\/", "/"); } catch (Exception e) { return j.toString(); } }

    private static String chatLabel(JSONObject ch) {
        String t = s(ch, "title"), u = s(ch, "username"), n = (s(ch, "first_name") + " " + s(ch, "last_name")).trim();
        return (!t.isEmpty() ? t : !n.isEmpty() ? n : !u.isEmpty() ? "@" + u : "chat") + (u.isEmpty() || !t.isEmpty() ? "" : "");
    }

    // ================================================================= profile
    /** 1 · Everything Telegram knows about the bot. */
    public static void profile(final Activity a, final JSONObject bot) {
        run(a, () -> {
            TelegramApi t = api(bot);
            JSONObject me = t.me();
            StringBuilder sb = new StringBuilder();
            sb.append("@").append(s(me, "username")).append("  ·  id ").append(me.optLong("id")).append("\nName: ").append(s(t.getName(""), "name")).append("\n\nShort description:\n").append(s(t.getShortDescription(""), "short_description")).append("\n\nDescription:\n").append(s(t.getDescription(""), "description"));
            sb.append("\n\nCan join groups: ").append(me.optBoolean("can_join_groups")).append("\nReads all group messages (privacy off): ").append(me.optBoolean("can_read_all_group_messages")).append("\nInline mode: ").append(me.optBoolean("supports_inline_queries"));
            try { sb.append("\nMenu button: ").append(s(t.getMenuButton(), "type")); } catch (Exception ignored) { }
            JSONObject wi = t.webhookInfo();
            sb.append("\n\nWebhook: ").append(s(wi, "url").isEmpty() ? "none" : s(wi, "url")).append("\nPending updates: ").append(wi.optInt("pending_update_count"));
            if (!s(bot, "project").isEmpty()) sb.append("\nVercel project: ").append(s(bot, "project")).append("   template: ").append(template(bot));
            return sb.toString();
        }, text -> LogViewer.text(a, "@" + s(bot, "username"), text));
    }

    /** 2 · Name, short description (profile card) and description (empty chat screen). */
    public static void editProfile(final Activity a, final JSONObject bot) {
        Ui.pickList(a, "Edit what?", new String[]{"✏  Name", "📝  Short description (profile card)", "📄  Description (empty chat screen)"}, i -> {
            final String[] hints = {"Bot name (max 64)", "Short description (max 120)", "Description (max 512)"};
            Form.show(a, "Edit", "✏", "Save", Form.list(Form.multi("v", hints[i], "").plain(), Form.text("l", "Language code (empty = default, e.g. bn, en)", "").plain()), m -> {
                final String v = m.get("v"), lang = m.get("l");
                if (v.length() > new int[]{64, 120, 512}[i]) { Ui.toast(a, "Too long for Telegram's limit"); return; }
                run(a, () -> { TelegramApi t = api(bot); if (i == 0) t.setName(v, lang); else if (i == 1) t.setShortDescription(v, lang); else t.setDescription(v, lang); return ""; }, x -> Ui.toast(a, "Saved"));
            });
        });
    }

    /** 3 · Command menu per scope and language. */
    public static void commands(final Activity a, final JSONObject bot) {
        Form.show(a, "Command menu", "📋", "Load", Form.list(Form.choice("s", "Scope", ProKit.SCOPES, 0), Form.text("l", "Language code (empty = default)", "").plain()), m -> {
            final String scope = m.get("s"), lang = m.get("l");
            run(a, () -> api(bot).getCommands(scope, lang), arr -> {
                List<String[]> cur = new ArrayList<>();
                for (int i = 0; i < arr.length(); i++) cur.add(new String[]{arr.optJSONObject(i).optString("command"), arr.optJSONObject(i).optString("description")});
                Form.show(a, "Commands · " + scope, "📋", "Save", Form.list(Form.multi("c", "One per line: command - description (empty = delete all)", ProKit.commandsText(cur)).plain()), m2 -> {
                    final List<String[]> cmds = ProKit.parseCommands(m2.get("c"));
                    String problem = ProKit.commandsProblem(cmds);
                    if (problem != null) { Ui.toast(a, problem); return; }
                    run(a, () -> { if (cmds.isEmpty()) api(bot).deleteCommands(scope, lang); else api(bot).setCommands(cmds, scope, lang); return ""; }, x -> Ui.toast(a, "Saved " + cmds.size() + " command(s)"));
                });
            });
        });
    }

    /** 4 · The button next to the message box. */
    public static void menuButton(final Activity a, final JSONObject bot) {
        Ui.pickList(a, "Menu button", new String[]{"📋  Show the command list", "⚪  Telegram default", "🧩  Open a Mini App / web page…"}, i -> {
            if (i < 2) run(a, () -> { api(bot).setMenuButton(i == 0 ? "commands" : "default", "", ""); return ""; }, x -> Ui.toast(a, "Updated"));
            else Form.show(a, "Web app button", "🧩", "Set", Form.list(Form.text("t", "Button text", "Open app").plain(), Form.text("u", "https:// URL", "").url()), m -> {
                if (!m.get("u").startsWith("https://")) { Ui.toast(a, "Telegram requires an https:// URL"); return; }
                run(a, () -> { api(bot).setMenuButton("web_app", m.get("t"), m.get("u")); return ""; }, x -> Ui.toast(a, "Updated"));
            });
        });
    }

    /** 5 · BotFather-only settings: copy the command and open the chat. */
    public static void botFather(final Activity a, final JSONObject bot) {
        String[] items = new String[ProKit.BOTFATHER.length];
        for (int i = 0; i < items.length; i++) items[i] = ProKit.BOTFATHER[i][0] + "   " + ProKit.BOTFATHER[i][1];
        Ui.pickList(a, "BotFather (@" + s(bot, "username") + ")", items, i -> { Ui.copy(a, "Command", ProKit.BOTFATHER[i][1]); Ui.toast(a, "Copied " + ProKit.BOTFATHER[i][1] + " – paste it in BotFather and pick @" + s(bot, "username")); Ui.openUrl(a, "https://t.me/BotFather"); });
    }

    // ================================================================= sending
    private static String[] audienceLabels(JSONObject bot) {
        JSONArray au = audience(bot);
        String[] l = new String[au.length()];
        for (int i = 0; i < l.length; i++) l[i] = s(au.optJSONObject(i), "label") + "  " + s(au.optJSONObject(i), "id");
        return l;
    }

    private static String firstId(String chatField) { List<String> l = ProKit.parseChatIds(chatField); return l.isEmpty() ? "" : l.get(0); }

    /** 6 · Rich text message with buttons. */
    public static void compose(final Activity a, final JSONObject bot) {
        Form.show(a, "Send message", "💬", "Send", Form.list(Form.text("c", "Chat id or @channel", defaultChat(bot)).plain(), Form.multi("t", "Text", "").plain(), Form.choice("p", "Format", new String[]{"Plain", "HTML", "MarkdownV2"}, 0),
                Form.multi("b", "Buttons: Label | https://url (one per line, && for same row)", "").plain(), Form.toggle("s", "Silent (no sound)", false), Form.toggle("n", "No link preview", false), Form.toggle("x", "Protect from forwarding", false)), m -> {
            final String chat = firstId(m.get("c"));
            if (chat.isEmpty()) { Ui.toast(a, "Enter a valid chat id or @channel"); return; }
            if (m.get("t").isEmpty()) { Ui.toast(a, "Write a message"); return; }
            final String parse = m.get("p").equals("Plain") ? "" : m.get("p");
            run(a, () -> api(bot).sendRich(chat, m.get("t"), parse, ProKit.buttonRows(m.get("b")), "true".equals(m.get("n")), "true".equals(m.get("s")), "true".equals(m.get("x"))), r -> Ui.toast(a, "Sent · message id " + r.optLong("message_id")));
        });
    }

    private static String defaultChat(JSONObject bot) { JSONArray au = audience(bot); return au.length() > 0 ? s(au.optJSONObject(0), "id") : s(cfg(bot), "owner"); }

    /** 7 · Photo, document, video, audio or animation from a public URL. */
    public static void media(final Activity a, final JSONObject bot) {
        Form.show(a, "Send media", "🖼", "Send", Form.list(Form.text("c", "Chat id or @channel", defaultChat(bot)).plain(), Form.choice("k", "Type", new String[]{"photo", "document", "video", "audio", "animation"}, 0), Form.text("u", "Public https:// file URL", "").url(), Form.multi("t", "Caption (optional)", "").plain()), m -> {
            final String chat = firstId(m.get("c"));
            if (chat.isEmpty() || !m.get("u").startsWith("http")) { Ui.toast(a, "Enter a chat id and an http(s) URL"); return; }
            run(a, () -> api(bot).sendMedia(chat, m.get("k"), m.get("u"), m.get("t"), ""), r -> Ui.toast(a, "Sent · message id " + r.optLong("message_id")));
        });
    }

    /** 8 · Poll. */
    public static void poll(final Activity a, final JSONObject bot) {
        Form.show(a, "Send poll", "📊", "Send", Form.list(Form.text("c", "Chat id or @channel", defaultChat(bot)).plain(), Form.text("q", "Question", ""), Form.multi("o", "Options, one per line (2–10)", "").plain(), Form.toggle("a", "Anonymous", true), Form.toggle("m", "Multiple answers", false)), m -> {
            final String chat = firstId(m.get("c"));
            final List<String> opts = new ArrayList<>();
            for (String o : m.get("o").split("\n")) if (!o.trim().isEmpty()) opts.add(o.trim());
            if (chat.isEmpty() || m.get("q").isEmpty() || opts.size() < 2 || opts.size() > 10) { Ui.toast(a, "Need a chat, a question and 2–10 options"); return; }
            run(a, () -> api(bot).sendPoll(chat, m.get("q"), opts, "true".equals(m.get("a")), "true".equals(m.get("m"))), r -> Ui.toast(a, "Poll sent · message id " + r.optLong("message_id")));
        });
    }

    /** 9 · Edit, delete or pin an existing message. */
    public static void messageTools(final Activity a, final JSONObject bot) {
        Form.show(a, "Manage a message", "🛠", "Run", Form.list(Form.text("c", "Chat id or @channel", defaultChat(bot)).plain(), Form.number("i", "Message id (shown after sending)", ""), Form.choice("a", "Action", new String[]{"Edit text", "Delete", "Pin", "Pin silently", "Unpin", "Unpin all"}, 0), Form.multi("t", "New text (for Edit)", "").plain()), m -> {
            final String chat = firstId(m.get("c")), act = m.get("a");
            final long mid = parseLong(m.get("i"));
            if (chat.isEmpty() || (mid <= 0 && !act.equals("Unpin all"))) { Ui.toast(a, "Enter the chat and the message id"); return; }
            if (act.equals("Edit text") && m.get("t").isEmpty()) { Ui.toast(a, "Enter the new text"); return; }
            run(a, () -> {
                TelegramApi t = api(bot);
                switch (act) {
                    case "Edit text": t.editText(chat, mid, m.get("t"), ""); break;
                    case "Delete": t.deleteMessage(chat, mid); break;
                    case "Pin": t.pin(chat, mid, false); break;
                    case "Pin silently": t.pin(chat, mid, true); break;
                    case "Unpin": t.unpin(chat, mid); break;
                    default: t.unpinAll(chat);
                }
                return "";
            }, x -> Ui.toast(a, "Done"));
        });
    }

    private static long parseLong(String v) { try { return Long.parseLong(v.trim()); } catch (Exception e) { return 0; } }

    /** 10 · Send one message to many saved chats in the background (paced, cancellable). */
    public static void broadcast(final Activity a, final JSONObject bot) {
        final JSONArray au = audience(bot);
        if (au.length() == 0) { Ui.toast(a, "Your audience is empty. Add chats first (Chats → Audience)."); return; }
        final String[] labels = audienceLabels(bot);
        final boolean[] on = new boolean[labels.length];
        java.util.Arrays.fill(on, true);
        MultiPick.show(a, "Send to…", "Telegram allows about 30 messages per second overall. GitPush paces the sends.", labels, on, "Next", sel -> Form.show(a, "Broadcast", "📣", "Send", Form.list(Form.multi("t", "Message", "").plain(), Form.choice("p", "Format", new String[]{"Plain", "HTML", "MarkdownV2"}, 0),
                Form.multi("b", "Buttons: Label | https://url", "").plain(), Form.toggle("s", "Silent", false)), m -> {
            final List<String> ids = new ArrayList<>();
            for (int i = 0; i < sel.length; i++) if (sel[i]) ids.add(s(au.optJSONObject(i), "id"));
            if (ids.isEmpty() || m.get("t").isEmpty()) { Ui.toast(a, "Pick chats and write a message"); return; }
            final String parse = m.get("p").equals("Plain") ? "" : m.get("p");
            Ui.confirm(a, "Send to " + ids.size() + " chat(s)?", m.get("t").length() > 160 ? m.get("t").substring(0, 160) + "…" : m.get("t"), "Send", () -> {
                final TelegramApi t = api(bot);
                final long gap = ProKit.broadcastDelayMs(ids.size());
                Transfers.submit("Broadcast", "@" + s(bot, "username") + " → " + ids.size() + " chats", task -> {
                    int ok = 0, blocked = 0, failed = 0;
                    for (int i = 0; i < ids.size(); i++) {
                        task.check();
                        try { t.sendRich(ids.get(i), m.get("t"), parse, ProKit.buttonRows(m.get("b")), false, "true".equals(m.get("s")), false); ok++; }
                        catch (ApiException e) {
                            if (e.code == 429) { Thread.sleep(ProKit.retryAfter(e.getMessage()) * 1000L); i--; continue; }
                            if (e.code == 403) blocked++; else failed++;
                        }
                        task.progress(i + 1, ids.size());
                        task.note = ok + " sent · " + blocked + " blocked/left · " + failed + " failed";
                        Thread.sleep(gap);
                    }
                    task.note = "Done: " + ok + " sent, " + blocked + " blocked or left the bot, " + failed + " failed";
                });
                Ui.toast(a, "Broadcasting in the background – see Transfers");
            });
        }));
    }

    // ================================================================= chats
    /** 11 · Find chat ids: pauses the webhook, reads recent messages, restores the webhook. */
    public static void findChats(final Activity a, final JSONObject bot) {
        final TelegramApi t = api(bot);
        run(a, () -> t.webhookInfo(), wi -> {
            final String url = s(wi, "url"), secret = s(bot, "secret");
            if (!url.isEmpty() && secret.isEmpty()) { Ui.toast(a, "This bot's webhook has no saved secret, so GitPush can't restore it afterwards. Use Webhook options → Set webhook first."); return; }
            final Runnable read = () -> run(a, () -> t.getUpdates(100), ups -> {
                final Map<String, JSONObject> chats = new LinkedHashMap<>();
                for (int i = 0; i < ups.length(); i++) {
                    JSONObject u = ups.optJSONObject(i), m = u.optJSONObject("message");
                    if (m == null) m = u.optJSONObject("channel_post");
                    if (m == null) m = u.optJSONObject("edited_message");
                    if (m == null && u.optJSONObject("my_chat_member") != null) m = u.optJSONObject("my_chat_member");
                    if (m == null || m.optJSONObject("chat") == null) continue;
                    chats.put(m.optJSONObject("chat").optString("id"), m.optJSONObject("chat"));
                }
                restoreHook(a, t, url, secret);
                if (chats.isEmpty()) { Ui.toast(a, "No messages found. Send one to the bot and try again."); return; }
                final List<JSONObject> list = new ArrayList<>(chats.values());
                String[] items = new String[list.size()];
                for (int i = 0; i < items.length; i++) items[i] = chatLabel(list.get(i)) + "  ·  " + s(list.get(i), "type") + "  ·  " + s(list.get(i), "id");
                Ui.pickList(a, "Chats that wrote to the bot", items, i -> addToAudience(a, bot, s(list.get(i), "id"), chatLabel(list.get(i))));
            });
            Runnable go = () -> run(a, () -> { if (!url.isEmpty()) t.deleteWebhook(false); return ""; }, x -> new GlassDialog(a).setTitle("Send a message now").setIcon("📨")
                    .setMessage("The webhook is paused. Open Telegram, send any message (or add the bot to a group and write there), then tap Read. The webhook is restored automatically.")
                    .setPositiveButton("Read", (d, w) -> read.run()).setNegativeButton("Restore & close", (d, w) -> restoreHook(a, t, url, secret)).setCancelable(false).show());
            if (url.isEmpty()) go.run(); else Ui.confirm(a, "Pause the webhook briefly?", "Telegram only lets one method read messages. GitPush pauses your webhook, reads, then restores it with the saved secret. Messages sent meanwhile are queued, not lost.", "Pause", go);
        });
    }

    private static void restoreHook(final Activity a, final TelegramApi t, final String url, final String secret) {
        if (url.isEmpty()) return;
        Ui.async(() -> { t.setWebhook(url, secret); return ""; }, x -> { }, e -> Ui.toast(a, "Could not restore the webhook: " + e.getMessage() + " – use Webhook options."));
    }

    private static void addToAudience(final Activity a, final JSONObject bot, final String id, final String label) {
        Ui.prompt(a, "Save chat " + id, "Label", label, l -> {
            JSONArray au = audience(bot);
            for (int i = 0; i < au.length(); i++) if (s(au.optJSONObject(i), "id").equals(id)) { Ui.toast(a, "Already saved"); return; }
            try { au.put(new JSONObject().put("id", id).put("label", l.trim().isEmpty() ? id : l.trim())); } catch (Exception ignored) { }
            put(s(bot, "token"), "audience", au);
            Ui.toast(a, "Saved to audience");
        });
    }

    /** 12 · Saved chats used by broadcast and quick-send. */
    public static void audienceManager(final Activity a, final JSONObject bot) {
        final JSONArray au = audience(bot);
        String[] items = new String[au.length() + 2];
        for (int i = 0; i < au.length(); i++) items[i] = "💬  " + s(au.optJSONObject(i), "label") + "  ·  " + s(au.optJSONObject(i), "id");
        items[au.length()] = "＋  Add chat id…";
        items[au.length() + 1] = "📥  Import ids (paste a list)…";
        Ui.pickList(a, "Audience (" + au.length() + ")", items, i -> {
            if (i == au.length()) Form.show(a, "Add chat", "💬", "Save", Form.list(Form.text("i", "Chat id or @channel", "").plain(), Form.text("l", "Label", "").plain()), m -> { if (!ProKit.validChatId(m.get("i"))) Ui.toast(a, "Not a valid chat id"); else addToAudience(a, bot, m.get("i").trim(), m.get("l").isEmpty() ? m.get("i") : m.get("l")); });
            else if (i == au.length() + 1) Form.show(a, "Import ids", "📥", "Import", Form.list(Form.multi("t", "Ids separated by commas or lines (a label may follow each id)", "").plain()), m -> {
                List<String> ids = ProKit.parseChatIds(m.get("t"));
                JSONArray cur = audience(bot);
                try { for (String id : ids) { boolean have = false; for (int k = 0; k < cur.length(); k++) if (s(cur.optJSONObject(k), "id").equals(id)) have = true; if (!have) cur.put(new JSONObject().put("id", id).put("label", id)); } } catch (Exception ignored) { }
                put(s(bot, "token"), "audience", cur);
                Ui.toast(a, ids.size() + " id(s) processed");
            });
            else Ui.confirmDanger(a, "Remove from audience?", s(au.optJSONObject(i), "label"), "Remove", () -> {
                JSONArray n = new JSONArray();
                for (int k = 0; k < au.length(); k++) if (k != i) n.put(au.opt(k));
                put(s(bot, "token"), "audience", n);
                Ui.toast(a, "Removed");
            });
        });
    }

    /** 13 · Chat details, member count and the bot's own rights. */
    public static void inspectChat(final Activity a, final JSONObject bot) {
        Form.show(a, "Inspect a chat", "🔍", "Inspect", Form.list(Form.text("c", "Chat id or @channel", defaultChat(bot)).plain()), m -> {
            final String chat = firstId(m.get("c"));
            if (chat.isEmpty()) { Ui.toast(a, "Enter a valid chat id or @channel"); return; }
            run(a, () -> {
                TelegramApi t = api(bot);
                JSONObject ch = t.getChat(chat);
                StringBuilder sb = new StringBuilder(chatLabel(ch)).append("\nType: ").append(s(ch, "type")).append("\nId: ").append(s(ch, "id"));
                if (!s(ch, "username").isEmpty()) sb.append("\nUsername: @").append(s(ch, "username"));
                if (!s(ch, "description").isEmpty()) sb.append("\n\n").append(s(ch, "description"));
                try { sb.append("\n\nMembers: ").append(t.memberCount(chat)); } catch (Exception ignored) { }
                try {
                    JSONObject me = t.member(chat, t.me().optLong("id"));
                    sb.append("\n\nBot status here: ").append(s(me, "status"));
                    if ("administrator".equals(s(me, "status"))) sb.append("\nCan post: ").append(me.optBoolean("can_post_messages", true)).append("\nCan delete messages: ").append(me.optBoolean("can_delete_messages")).append("\nCan restrict members: ").append(me.optBoolean("can_restrict_members")).append("\nCan pin: ").append(me.optBoolean("can_pin_messages"));
                } catch (Exception ignored) { }
                try { JSONArray ad = t.admins(chat); sb.append("\n\nAdmins (").append(ad.length()).append("):"); for (int i = 0; i < ad.length() && i < 15; i++) { JSONObject u = ad.optJSONObject(i).optJSONObject("user"); sb.append("\n  ").append(u == null ? "?" : (s(u, "first_name") + (s(u, "username").isEmpty() ? "" : " @" + s(u, "username")))); } } catch (Exception ignored) { }
                return sb.toString();
            }, text -> LogViewer.text(a, "Chat " + chat, text));
        });
    }

    /** 14 · Make the bot leave a group or channel. */
    public static void leaveChat(final Activity a, final JSONObject bot) {
        Form.show(a, "Leave a chat", "🚪", "Leave", Form.list(Form.text("c", "Chat id or @channel", "").plain()), m -> {
            final String chat = firstId(m.get("c"));
            if (chat.isEmpty()) { Ui.toast(a, "Enter a valid chat id"); return; }
            Ui.confirmDanger(a, "Leave " + chat + "?", "The bot leaves and must be added again by an admin.", "Leave", () -> run(a, () -> { api(bot).leave(chat); return ""; }, x -> Ui.toast(a, "Left")));
        });
    }

    // ================================================================= deploy engine
    private static String configJson(JSONObject c) { return pretty(c) + "\n"; }

    private static String envType(String key) { return VercelKit.looksSecret(key) ? "sensitive" : "encrypted"; }

    /** Deploys [template] with [cfg]; registers webhook + commands when [register]. Runs inside a Transfers task. Returns the production host. */
    static String deployCore(Transfers.Task t, VercelApi v, JSONObject bot, String template, JSONObject cfg, Map<String, String> extraEnv, String cron, boolean register) throws Exception {
        final String token = s(bot, "token"), user = s(bot, "username");
        final String name = s(bot, "project").isEmpty() ? VercelKit.projectSlug("tg-" + user) : s(bot, "project");
        final String secret = s(bot, "secret").isEmpty() ? TelegramKit.newSecret() : s(bot, "secret");
        VercelDeployer.Spec sp = new VercelDeployer.Spec();
        sp.name = name; sp.target = "production"; sp.framework = "other";
        for (Map.Entry<String, String> f : BotTemplates.files(template, user, configJson(cfg), cron).entrySet()) {
            final byte[] bytes = f.getValue().getBytes("UTF-8");
            sp.files.add(new VercelDeployer.Item(f.getKey(), bytes.length, () -> new java.io.ByteArrayInputStream(bytes)));
        }
        List<String> all = new ArrayList<>();
        all.add("production"); all.add("preview");
        boolean skipCore = extraEnv != null && extraEnv.remove("__skipcore") != null && !s(bot, "project").isEmpty();
        if (!skipCore) { sp.envs.add(new VercelDeployer.Env("TELEGRAM_BOT_TOKEN", token, "sensitive", all)); sp.envs.add(new VercelDeployer.Env("TELEGRAM_WEBHOOK_SECRET", secret, "sensitive", all)); }
        if (extraEnv != null) for (Map.Entry<String, String> e : extraEnv.entrySet()) if (!e.getValue().isEmpty()) sp.envs.add(new VercelDeployer.Env(e.getKey(), e.getValue(), envType(e.getKey()), all));
        JSONObject dep = VercelDeployer.deploy(t, v, sp);
        String host = dep.optString("_host"), url = TelegramKit.webhookUrl(host);
        put(token, "project", name); put(token, "secret", secret); put(token, "template", template); put(token, "config", cfg);
        if (cron != null && !cron.isEmpty()) put(token, "cron", cron);
        if (!register) { t.note = "Deployed: https://" + host; return host; }
        t.note = "Checking " + url + "…";
        int code = VercelApi.status(url);
        if (code != 200) { t.note = "Deployed, but " + url + " answered " + code + (code == 401 || code == 403 ? " – Vercel Authentication is probably ON for production. Turn it off (Control center → Protection center), then use Webhook options → Fix webhook." : ". Use Webhook options → Fix webhook when it returns 200."); return host; }
        TelegramApi tg = new TelegramApi(token);
        tg.setWebhook(url, secret);
        put(token, "webhook", url);
        try {
            List<String[]> cmds = commandList(template, cfg);
            if (!cmds.isEmpty()) tg.setCommands(cmds, "default", "");
            if (template.equals("miniapp")) tg.setMenuButton("web_app", cfg.optString("button", "Open app"), "https://" + host);
        } catch (Exception ignored) { }
        t.note = "Live: @" + user + " → " + url;
        return host;
    }

    private static List<String[]> commandList(String template, JSONObject cfg) {
        List<String[]> out = new ArrayList<>();
        if (template.equals("configurable")) {
            out.add(new String[]{"start", "Say hello"}); out.add(new String[]{"help", "List commands"}); out.add(new String[]{"ping", "Health check"}); out.add(new String[]{"id", "Show your chat id"});
            JSONArray c = cfg.optJSONArray("commands");
            if (c != null) for (int i = 0; i < c.length() && out.size() < 100; i++) { String n = c.optJSONObject(i).optString("c"); String d = c.optJSONObject(i).optString("d", c.optJSONObject(i).optString("r")); boolean dup = false; for (String[] o : out) if (o[0].equals(n)) dup = true; if (!dup) out.add(new String[]{n, d.length() > 120 ? d.substring(0, 120) : d}); }
        } else if (template.equals("utility")) {
            String[][] u = {{"help", "List tools"}, {"ping", "Health check"}, {"id", "Show your chat id"}, {"time", "UTC time"}, {"uuid", "Random UUID"}, {"hash", "SHA-256 of text"}, {"b64", "Base64 encode"}, {"unb64", "Base64 decode"}, {"pass", "Password generator"}, {"calc", "Calculator"}, {"dice", "Roll a die"}, {"coin", "Flip a coin"}, {"qr", "QR code"}};
            for (String[] c : u) out.add(c);
        } else if (template.equals("ai")) { out.add(new String[]{"start", "Say hello"}); out.add(new String[]{"ask", "Ask the AI"}); out.add(new String[]{"id", "Show your chat id"}); }
        else if (template.equals("miniapp")) { out.add(new String[]{"start", "Open the app"}); out.add(new String[]{"app", "Open the app"}); }
        else { out.add(new String[]{"id", "Show your chat id"}); }
        return out;
    }

    private static void deployTask(final Activity a, final JSONObject bot, final String template, final JSONObject cfg, final Map<String, String> envs, final String cron, final boolean skipCoreEnv) {
        if (!vc().connected()) { VercelTools.connect(a, null); return; }
        final VercelApi v = vc();
        final Map<String, String> ex = new LinkedHashMap<>(envs);
        if (skipCoreEnv) ex.put("__skipcore", "1");
        Transfers.submit("Telegram", "@" + s(bot, "username") + " · " + template, t -> deployCore(t, v, bot, template, cfg, ex, cron, true));
        Ui.toast(a, "Deploying in the background – see Transfers");
        a.startActivity(new android.content.Intent(a, com.gitpush.app.TransfersActivity.class));
    }

    private static List<Form.F> extraFields(String template) {
        List<Form.F> f = new ArrayList<>();
        switch (template) {
            case "support": f.add(Form.text("TELEGRAM_OWNER_ID", "Your chat id (messages are forwarded here)", "").plain()); break;
            case "github": case "vercel": f.add(Form.text("TELEGRAM_CHAT_ID", "Chat id that receives notifications", "").plain()); break;
            case "ai": f.add(Form.secret("AI_API_KEY", "AI API key (stored sensitive)")); f.add(Form.text("AI_BASE_URL", "API base URL (empty = OpenAI)", "").url()); f.add(Form.text("AI_MODEL", "Model (empty = gpt-4o-mini)", "").plain()); f.add(Form.text("ALLOWED_IDS", "Allowed user ids, comma separated (empty = everyone)", "").plain()); break;
            case "miniapp": f.add(Form.text("WEBAPP_URL", "Mini App URL (empty = this project's production URL)", "").url()); break;
            case "configurable": f.add(Form.text("TELEGRAM_OWNER_ID", "Owner chat id (optional: enables /say, skips moderation)", "").plain()); break;
            default: break;
        }
        return f;
    }

    /** 15 · Pick a template, fill its settings, deploy (new project or update). */
    public static void deployTemplate(final Activity a, final JSONObject bot) {
        Ui.pickList(a, "Template", BotTemplates.titles(), ti -> {
            final String id = BotTemplates.LIST[ti][0];
            final List<Form.F> fields = extraFields(id);
            final Runnable go = () -> {
                if (id.equals("github")) { githubNotifier(a, bot); return; }
                if (id.equals("vercel")) { vercelNotifier(a, bot); return; }
                if (fields.isEmpty()) confirmDeploy(a, bot, id, new LinkedHashMap<String, String>());
                else Form.show(a, BotTemplates.LIST[ti][1], "🚀", "Next", fields, m -> confirmDeploy(a, bot, id, m));
            };
            LogViewer.text(a, BotTemplates.LIST[ti][1], BotTemplates.LIST[ti][2] + "\n\nOne template per Vercel project. Deploying replaces the files of project " + (s(bot, "project").isEmpty() ? "(new)" : s(bot, "project")) + "; your custom commands and texts are kept in config.json.");
            go.run();
        });
    }

    private static void confirmDeploy(final Activity a, final JSONObject bot, final String id, final Map<String, String> envs) {
        Ui.confirm(a, "Deploy " + id + "?", "Creates or updates the Vercel project, saves the variables (secrets as Sensitive), uploads the files, then registers the webhook.", "Deploy", () -> {
            Map<String, String> ex = new LinkedHashMap<>(envs);
            if (id.equals("scheduler")) ex.put("CRON_SECRET", TelegramKit.newSecret());
            String cron = id.equals("scheduler") ? (s(bot, "cron").isEmpty() ? "0 9 * * *" : s(bot, "cron")) : s(bot, "cron");
            JSONObject c = cfg(bot);
            deployTask(a, bot, id, c, ex, cron, false);
        });
    }

    /** Redeploy the current template with the saved config (env vars stay as they are). */
    public static void redeploy(final Activity a, final JSONObject bot) {
        if (s(bot, "project").isEmpty()) { Ui.toast(a, "Deploy a template first."); return; }
        deployTask(a, bot, template(bot), cfg(bot), new LinkedHashMap<String, String>(), s(bot, "cron"), true);
    }

    private static void applyPrompt(final Activity a, final String token) {
        final JSONObject bot = byUser(userOf(token));
        if (bot == null || s(bot, "project").isEmpty()) { Ui.toast(a, "Saved. Deploy a template to make it live."); return; }
        Ui.confirm(a, "Redeploy to apply?", "The new settings are in config.json: they go live with the next deployment of " + s(bot, "project") + ".", "Redeploy now", () -> redeploy(a, bot));
    }

    private static String userOf(String token) {
        JSONArray b = bots();
        for (int i = 0; i < b.length(); i++) if (b.optJSONObject(i).optString("token").equals(token)) return b.optJSONObject(i).optString("username");
        return "";
    }

    // ================================================================= no-code configuration
    private static void saveCfg(Activity a, JSONObject bot, JSONObject c) {
        put(s(bot, "token"), "config", c);
        if (!BotTemplates.usesConfig(template(bot))) Ui.toast(a, "Saved. The current template (" + template(bot) + ") ignores most of these – switch to \"Configurable bot\".");
        applyPrompt(a, s(bot, "token"));
    }

    /** 16 · Custom commands without code. */
    public static void customCommands(final Activity a, final JSONObject bot) {
        final JSONObject c = cfg(bot);
        List<String[]> cur = new ArrayList<>();
        JSONArray arr = c.optJSONArray("commands");
        if (arr != null) for (int i = 0; i < arr.length(); i++) { JSONObject x = arr.optJSONObject(i); StringBuilder bs = new StringBuilder(); JSONArray bt = x.optJSONArray("buttons"); if (bt != null) for (int k = 0; k < bt.length(); k++) { JSONArray row = bt.optJSONArray(k); if (row != null && row.length() > 0) { if (bs.length() > 0) bs.append(" ; "); bs.append(row.optJSONObject(0).optString("text")).append('=').append(row.optJSONObject(0).optString("url")); } } cur.add(new String[]{x.optString("c"), x.optString("r"), bs.toString()}); }
        Form.show(a, "Custom commands", "⌨", "Save", Form.list(Form.multi("t", "cmd | reply | Label=https://url ; Label2=https://url  (use \\n for a new line; {name} {username} {id} {date} work in replies)", ProKit.customCommandsText(cur)).plain()), m -> {
            List<String[]> parsed = ProKit.parseCustomCommands(m.get("t"));
            try {
                JSONArray out = new JSONArray();
                for (String[] p : parsed) {
                    JSONObject x = new JSONObject().put("c", p[0]).put("r", p[1]);
                    List<List<String[]>> rows = ProKit.parseButtonSpec(p[2]);
                    if (!rows.isEmpty()) { JSONArray kb = new JSONArray(); for (List<String[]> r : rows) { JSONArray row = new JSONArray(); for (String[] b : r) row.put(new JSONObject().put("text", b[0]).put("url", b[1])); kb.put(row); } x.put("buttons", kb); }
                    out.put(x);
                }
                c.put("commands", out);
            } catch (Exception e) { Ui.toast(a, "Could not save"); return; }
            saveCfg(a, bot, c);
        });
    }

    /** 17 · Keyword auto-replies. */
    public static void keywords(final Activity a, final JSONObject bot) {
        final JSONObject c = cfg(bot);
        List<String[]> cur = new ArrayList<>();
        JSONArray arr = c.optJSONArray("keywords");
        if (arr != null) for (int i = 0; i < arr.length(); i++) cur.add(new String[]{arr.optJSONObject(i).optString("k"), arr.optJSONObject(i).optString("r")});
        Form.show(a, "Keyword replies", "🔤", "Save", Form.list(Form.multi("t", "word | reply  (one per line, matches inside any message, case-insensitive)", ProKit.keywordsText(cur)).plain()), m -> {
            try { JSONArray out = new JSONArray(); for (String[] k : ProKit.parseKeywords(m.get("t"))) out.put(new JSONObject().put("k", k[0]).put("r", k[1])); c.put("keywords", out); } catch (Exception e) { return; }
            saveCfg(a, bot, c);
        });
    }

    /** 18 · Start text, group welcome, reply format and owner. */
    public static void texts(final Activity a, final JSONObject bot) {
        final JSONObject c = cfg(bot);
        Form.show(a, "Texts & owner", "💬", "Save", Form.list(Form.multi("w", "/start reply ({name} {username} {id} {chat} {date})", c.optString("welcome", "Hi {name}! Try /help")).plain(), Form.multi("g", "Welcome text for new group members (empty = off)", c.optString("groupWelcome")).plain(),
                Form.choice("p", "Reply format", new String[]{"Plain", "HTML", "MarkdownV2"}, c.optString("parse").equals("HTML") ? 1 : c.optString("parse").equals("MarkdownV2") ? 2 : 0), Form.text("o", "Owner chat id (optional)", c.optString("owner")).plain()), m -> {
            try {
                c.put("welcome", m.get("w")).put("groupWelcome", m.get("g")).put("parse", m.get("p").equals("Plain") ? "" : m.get("p")).put("owner", m.get("o"));
            } catch (Exception e) { return; }
            saveCfg(a, bot, c);
        });
    }

    /** 19 · Group moderation: links and blocked words. */
    public static void moderation(final Activity a, final JSONObject bot) {
        final JSONObject c = cfg(bot);
        JSONArray bw = c.optJSONArray("blocked");
        StringBuilder words = new StringBuilder();
        if (bw != null) for (int i = 0; i < bw.length(); i++) { if (i > 0) words.append(", "); words.append(bw.optString(i)); }
        Form.show(a, "Group moderation", "🛡", "Save", Form.list(Form.toggle("l", "Delete messages with links (admins are exempt)", c.optBoolean("antiLink")), Form.toggle("w", "Post a short warning after deleting", c.optBoolean("warn", true)),
                Form.multi("b", "Blocked words, comma separated", words.toString()).plain()), m -> {
            try {
                JSONArray out = new JSONArray();
                for (String w : ProKit.parseWords(m.get("b"))) out.put(w);
                c.put("antiLink", "true".equals(m.get("l"))).put("warn", "true".equals(m.get("w"))).put("blocked", out);
            } catch (Exception e) { return; }
            Ui.toast(a, "The bot must be a group admin with \"Delete messages\" and group privacy OFF (BotFather).");
            saveCfg(a, bot, c);
        });
    }

    /** 20 · Daily/weekly scheduled message with Vercel Cron. */
    public static void scheduler(final Activity a, final JSONObject bot) {
        final JSONObject c = cfg(bot);
        JSONObject sc = c.optJSONObject("schedule") == null ? new JSONObject() : c.optJSONObject("schedule");
        String[] presets = new String[ProKit.CRON_PRESETS.length];
        for (int i = 0; i < presets.length; i++) presets[i] = ProKit.CRON_PRESETS[i][0];
        JSONArray ch = sc.optJSONArray("chats");
        StringBuilder chats = new StringBuilder();
        if (ch != null) for (int i = 0; i < ch.length(); i++) { if (i > 0) chats.append(", "); chats.append(ch.optString(i)); }
        Form.show(a, "Scheduled message", "⏰", "Save & deploy", Form.list(Form.choice("p", "When (UTC)", presets, 1), Form.multi("t", "Message ({date} = today)", sc.optString("text")).plain(), Form.multi("c", "Chat ids, comma separated (empty = whole saved audience)", chats.toString()).plain()), m -> {
            List<String> ids = ProKit.parseChatIds(m.get("c"));
            if (ids.isEmpty()) { JSONArray au = audience(bot); for (int i = 0; i < au.length(); i++) ids.add(s(au.optJSONObject(i), "id")); }
            if (ids.isEmpty() || m.get("t").isEmpty()) { Ui.toast(a, "Write a message and give at least one chat"); return; }
            String cron = ProKit.CRON_PRESETS[0][1];
            for (String[] p : ProKit.CRON_PRESETS) if (p[0].equals(m.get("p"))) cron = p[1];
            try { JSONArray arr = new JSONArray(); for (String id : ids) arr.put(id); c.put("schedule", new JSONObject().put("text", m.get("t")).put("chats", arr)); } catch (Exception e) { return; }
            put(s(bot, "token"), "cron", cron);
            put(s(bot, "token"), "config", c);
            final String fcron = cron;
            Ui.confirm(a, "Deploy the schedule?", "Adds /api/cron with Vercel Cron (" + VercelKit.cronHuman(fcron) + ") and a CRON_SECRET. Vercel's free plan allows daily schedules only.", "Deploy", () -> {
                Map<String, String> ex = new LinkedHashMap<>();
                ex.put("CRON_SECRET", TelegramKit.newSecret());
                deployTask(a, byUser(s(bot, "username")), template(bot), c, ex, fcron, true);
            });
        });
    }

    // ================================================================= integrations
    /** 21 · GitHub → Telegram: deploys the notifier and creates the GitHub webhook. */
    public static void githubNotifier(final Activity a, final JSONObject bot) {
        if (!vc().connected()) { VercelTools.connect(a, null); return; }
        RepoPicker.pick(a, "Notify about which repository?", repo -> Form.show(a, "GitHub → @" + s(bot, "username"), "🐙", "Set up", Form.list(Form.text("c", "Chat id that receives the messages", defaultChat(bot)).plain()), m -> {
            final String chat = firstId(m.get("c"));
            if (chat.isEmpty()) { Ui.toast(a, "Enter a valid chat id"); return; }
            Ui.confirm(a, "Set up notifications for " + repo.fullName + "?", "1. deploys the notifier (project " + (s(bot, "project").isEmpty() ? "new" : s(bot, "project")) + ")\n2. creates a GitHub webhook (push, issues, pull requests, releases, workflow runs, stars, forks)\n\nThe webhook is signed with a secret stored as a Sensitive env var.", "Set up", () -> {
                final VercelApi v = vc();
                final GitHubApi g = gh();
                final String ghSecret = TelegramKit.newSecret();
                Transfers.submit("Telegram", "GitHub → @" + s(bot, "username"), t -> {
                    Map<String, String> ex = new LinkedHashMap<>();
                    ex.put("TELEGRAM_CHAT_ID", chat); ex.put("GITHUB_WEBHOOK_SECRET", ghSecret);
                    String host = deployCore(t, v, bot, "github", new JSONObject(), ex, "", true);
                    t.note = "Creating the GitHub webhook…";
                    JSONObject cfgHook = new JSONObject().put("url", "https://" + host + "/api/github").put("content_type", "json").put("secret", ghSecret).put("insecure_ssl", "0");
                    JSONArray events = new JSONArray(); for (String e : new String[]{"push", "issues", "pull_request", "release", "workflow_run", "star", "fork"}) events.put(e);
                    g.send("POST", "/repos/" + GitHubApi.enc2(repo.owner) + "/" + GitHubApi.enc2(repo.name) + "/hooks", new JSONObject().put("name", "web").put("active", true).put("events", events).put("config", cfgHook));
                    t.note = "Done: GitHub events of " + repo.fullName + " now arrive in the chat (a ping message confirms it).";
                });
                Ui.toast(a, "Setting up in the background – see Transfers");
            });
        }));
    }

    /** 22 · Vercel → Telegram: deploys the notifier and creates the Vercel webhook. */
    public static void vercelNotifier(final Activity a, final JSONObject bot) {
        if (!vc().connected()) { VercelTools.connect(a, null); return; }
        Form.show(a, "Vercel → @" + s(bot, "username"), "▲", "Set up", Form.list(Form.text("c", "Chat id that receives the messages", defaultChat(bot)).plain(), Form.choice("s", "Watch", new String[]{"All projects", "Only this bot's project"}, 0)), m -> {
            final String chat = firstId(m.get("c"));
            if (chat.isEmpty()) { Ui.toast(a, "Enter a valid chat id"); return; }
            final boolean onlyOwn = m.get("s").startsWith("Only") && !s(bot, "project").isEmpty();
            final VercelApi v = vc();
            Transfers.submit("Telegram", "Vercel → @" + s(bot, "username"), t -> {
                Map<String, String> ex = new LinkedHashMap<>();
                ex.put("TELEGRAM_CHAT_ID", chat); ex.put("VERCEL_WEBHOOK_SECRET", "pending");
                String host = deployCore(t, v, bot, "vercel", new JSONObject(), ex, "", true);
                t.note = "Creating the Vercel webhook…";
                JSONArray events = new JSONArray(); for (String e : new String[]{"deployment.created", "deployment.succeeded", "deployment.error", "deployment.canceled", "deployment.promoted"}) events.put(e);
                JSONArray pids = new JSONArray();
                if (onlyOwn) { JSONObject p = v.project(s(byUser(s(bot, "username")), "project")); pids.put(p.optString("id")); }
                JSONObject hook = v.createWebhook("https://" + host + "/api/vercel", events, pids);
                String secret = hook.optString("secret");
                if (secret.isEmpty()) { t.note = "The webhook was created, but Vercel returned no secret – add VERCEL_WEBHOOK_SECRET manually (Vercel dashboard → Webhooks)."; return; }
                JSONArray tg = new JSONArray(); tg.put("production"); tg.put("preview");
                v.putEnv(v.project(s(byUser(s(bot, "username")), "project")).optString("id"), "VERCEL_WEBHOOK_SECRET", secret, "sensitive", tg);
                t.note = "Applying the webhook secret…";
                Map<String, String> none = new LinkedHashMap<>();
                none.put("__skipcore", "1");
                deployCore(t, v, byUser(s(bot, "username")), "vercel", new JSONObject(), none, "", true);
                t.note = "Done: deployment events " + (onlyOwn ? "of the bot's project" : "of all projects") + " now arrive in the chat.";
            });
            Ui.toast(a, "Setting up in the background – see Transfers");
        });
    }

    /** 23 · Mini App starter: deploys it and sets the menu button. */
    public static void miniApp(final Activity a, final JSONObject bot) {
        Form.show(a, "Mini App", "🧩", "Deploy", Form.list(Form.text("b", "Menu button text", "Open app").plain(), Form.multi("w", "Message sent on /start", "Open the app:").plain()), m -> {
            JSONObject c = cfg(bot);
            try { c.put("button", m.get("b")).put("welcome", m.get("w")); } catch (Exception ignored) { }
            deployTask(a, bot, "miniapp", c, new LinkedHashMap<String, String>(), s(bot, "cron"), false);
        });
    }

    // ================================================================= secrets
    /** 24 · New bot token: updates the Vercel env var, redeploys and re-registers the webhook. */
    public static void rotateToken(final Activity a, final JSONObject bot) {
        if (s(bot, "project").isEmpty()) { Ui.toast(a, "This bot has no Vercel project. Just remove it and add the new token."); return; }
        Form.show(a, "Rotate bot token", "🔁", "Rotate", Form.list(Form.secret("t", "New token from @BotFather (/revoke)")), m -> {
            final String nt = m.get("t").trim();
            if (!TelegramKit.validToken(nt)) { Ui.toast(a, "That doesn't look like a bot token"); return; }
            final String old = s(bot, "token");
            final VercelApi v = vc();
            Transfers.submit("Telegram", "Rotate token · @" + s(bot, "username"), t -> {
                JSONObject me = new TelegramApi(nt).me();
                if (!s(me, "username").equals(s(bot, "username"))) throw new ApiException(-2, "That token belongs to @" + s(me, "username") + ", not @" + s(bot, "username"));
                JSONObject p = v.project(s(bot, "project"));
                JSONArray tg = new JSONArray(); tg.put("production"); tg.put("preview");
                t.note = "Updating TELEGRAM_BOT_TOKEN…";
                v.putEnv(p.optString("id"), "TELEGRAM_BOT_TOKEN", nt, "sensitive", tg);
                put(old, "token", nt);
                JSONObject nb = byUser(s(bot, "username"));
                Map<String, String> none = new LinkedHashMap<>();
                none.put("__skipcore", "1");
                deployCore(t, v, nb, template(nb), cfg(nb), none, s(nb, "cron"), true);
                t.note = "Token rotated, project redeployed and webhook re-registered.";
            });
            Ui.toast(a, "Rotating in the background – see Transfers");
        });
    }

    /** 25 · New webhook secret everywhere. */
    public static void rotateSecret(final Activity a, final JSONObject bot) {
        if (s(bot, "project").isEmpty()) { Ui.toast(a, "Deploy a template first."); return; }
        Ui.confirm(a, "Rotate the webhook secret?", "Creates a new secret, saves it as TELEGRAM_WEBHOOK_SECRET, redeploys and re-registers the webhook. The bot is briefly unreachable.", "Rotate", () -> {
            final VercelApi v = vc();
            Transfers.submit("Telegram", "Rotate secret · @" + s(bot, "username"), t -> {
                String sec = TelegramKit.newSecret();
                JSONObject p = v.project(s(bot, "project"));
                JSONArray tg = new JSONArray(); tg.put("production"); tg.put("preview");
                v.putEnv(p.optString("id"), "TELEGRAM_WEBHOOK_SECRET", sec, "sensitive", tg);
                put(s(bot, "token"), "secret", sec);
                JSONObject nb = byUser(s(bot, "username"));
                Map<String, String> none = new LinkedHashMap<>();
                none.put("__skipcore", "1");
                deployCore(t, v, nb, template(nb), cfg(nb), none, s(nb, "cron"), true);
                t.note = "Secret rotated and webhook re-registered.";
            });
            Ui.toast(a, "Rotating in the background – see Transfers");
        });
    }

    /** 26 · Export / import the bot's settings (never the token or secret). */
    public static void configBackup(final Activity a, final JSONObject bot) {
        Ui.pickList(a, "Bot settings", new String[]{"📤  Export (copy JSON)", "📥  Import from JSON…", "🧬  Clone to another bot token…"}, i -> {
            if (i == 0) {
                try {
                    JSONObject o = new JSONObject().put("gitpush", "bot-config").put("template", template(bot)).put("config", cfg(bot)).put("audience", audience(bot)).put("cron", s(bot, "cron"));
                    final String json = pretty(o);
                    LogViewer.text(a, "Bot settings (no token, no secret)", json);
                } catch (Exception e) { Ui.toast(a, "Export failed"); }
            } else if (i == 1) Form.show(a, "Import settings", "📥", "Import", Form.list(Form.multi("j", "Paste the exported JSON", "").plain()), m -> {
                try {
                    JSONObject o = new JSONObject(m.get("j"));
                    if (!"bot-config".equals(o.optString("gitpush"))) { Ui.toast(a, "Not a GitPush bot export"); return; }
                    put(s(bot, "token"), "config", o.optJSONObject("config") == null ? new JSONObject() : o.optJSONObject("config"));
                    put(s(bot, "token"), "audience", o.optJSONArray("audience") == null ? new JSONArray() : o.optJSONArray("audience"));
                    put(s(bot, "token"), "template", o.optString("template", "configurable"));
                    put(s(bot, "token"), "cron", o.optString("cron"));
                    applyPrompt(a, s(bot, "token"));
                } catch (Exception e) { Ui.toast(a, "That is not valid JSON"); }
            });
            else Form.show(a, "Clone to a new bot", "🧬", "Clone", Form.list(Form.secret("t", "Token of the other bot")), m -> {
                final String tok = m.get("t").trim();
                if (!TelegramKit.validToken(tok)) { Ui.toast(a, "That doesn't look like a bot token"); return; }
                run(a, () -> new TelegramApi(tok).me(), me -> {
                    try {
                        JSONArray b = bots();
                        boolean have = false;
                        for (int k = 0; k < b.length(); k++) if (b.optJSONObject(k).optString("token").equals(tok)) have = true;
                        if (!have) { b.put(new JSONObject().put("username", me.optString("username")).put("token", tok).put("project", "").put("secret", "").put("webhook", "")); save(b); }
                        put(tok, "config", cfg(bot)); put(tok, "audience", audience(bot)); put(tok, "template", template(bot)); put(tok, "cron", s(bot, "cron"));
                    } catch (Exception ignored) { }
                    final JSONObject nb = byUser(me.optString("username"));
                    Ui.toast(a, "@" + me.optString("username") + " added with the same settings");
                    if (nb != null) deployTemplate(a, nb);
                });
            });
        });
    }

    // ================================================================= health
    private static String latestProdId(String project) throws Exception {
        JSONArray arr = vc().deployments(project, "production", 3);
        for (int i = 0; i < arr.length(); i++) if ("READY".equals(VercelPro.state(arr.optJSONObject(i)))) return VercelPro.depId(arr.optJSONObject(i));
        return "";
    }

    /** 27 · One-screen health check with fixes. */
    public static void doctor(final Activity a, final JSONObject bot) {
        Ui.toast(a, "Checking…");
        run(a, () -> {
            TelegramApi t = api(bot);
            boolean tokenOk = true;
            JSONObject wi = new JSONObject();
            try { t.me(); wi = t.webhookInfo(); } catch (ApiException e) { if (e.code == 401) tokenOk = false; else throw e; }
            String project = s(bot, "project"), expected = "";
            boolean ready = false, protectedProd = false;
            int endpoint = 0, runtimeErrors = 0;
            if (!project.isEmpty()) {
                JSONArray dl = vc().deployments(project, "production", 1);
                ready = dl.length() > 0 && "READY".equals(VercelPro.state(dl.optJSONObject(0)));
                try { JSONObject p = vc().project(project); protectedProd = p.optJSONObject("ssoProtection") != null && !"preview".equals(p.optJSONObject("ssoProtection").optString("deploymentType")); } catch (Exception ignored) { }
                try { expected = TelegramKit.webhookUrl(VercelKit.bestHost(ProjectTools.hosts(project, project), project, project + ".vercel.app")); } catch (Exception ignored) { }
                if (!expected.isEmpty()) endpoint = VercelApi.status(expected);
                try { String live = latestProdId(project); if (!live.isEmpty()) runtimeErrors = ProKit.botStats(vc().runtimeLogs(project, live)).errors; } catch (Exception ignored) { }
            }
            String le = s(wi, "last_error_message");
            return ProKit.checksText(ProKit.doctor(tokenOk, s(wi, "url"), expected, wi.optInt("pending_update_count"), le, !project.isEmpty(), ready, endpoint, protectedProd, runtimeErrors));
        }, text -> new GlassDialog(a).setTitle("@" + s(bot, "username") + " health").setIcon("🩺").setMessage(text).setPositiveButton("Fix webhook", (d, w) -> fixWebhook(a, bot))
                .setNegativeButton("Redeploy", (d, w) -> redeploy(a, bot)).setNeutralButton("Close", null).show());
    }

    /** Re-registers the webhook at the project's production URL with the stored secret. */
    public static void fixWebhook(final Activity a, final JSONObject bot) {
        if (s(bot, "project").isEmpty() || s(bot, "secret").isEmpty()) { Ui.toast(a, "No project or secret saved. Deploy a template first."); return; }
        run(a, () -> {
            String url = TelegramKit.webhookUrl(VercelKit.bestHost(ProjectTools.hosts(s(bot, "project"), s(bot, "project")), s(bot, "project"), s(bot, "project") + ".vercel.app"));
            int code = VercelApi.status(url);
            if (code != 200) throw new ApiException(code, url + " answered " + code + ". Fix that first (deployment, protection, logs).");
            api(bot).setWebhook(url, s(bot, "secret"));
            put(s(bot, "token"), "webhook", url);
            return url;
        }, url -> Ui.toast(a, "Webhook set: " + url));
    }

    /** 28 · Watchdog: checks every few minutes, repairs the webhook and notifies. */
    public static void watchdog(final Activity a, final JSONObject bot) {
        if (s(bot, "project").isEmpty() || s(bot, "secret").isEmpty()) { Ui.toast(a, "Deploy a template first so GitPush knows the webhook URL and secret."); return; }
        Form.show(a, "Bot watchdog", "🐕", "Start", Form.list(Form.choice("i", "Check every", new String[]{"5 minutes", "15 minutes"}, 0), Form.choice("h", "Watch for", new String[]{"1 hour", "4 hours", "12 hours"}, 1), Form.toggle("f", "Repair the webhook automatically", true)), m -> {
            final int every = m.get("i").startsWith("5") ? 300 : 900;
            final int hours = m.get("h").startsWith("1 ") ? 1 : m.get("h").startsWith("4") ? 4 : 12;
            final boolean fix = "true".equals(m.get("f"));
            final TelegramApi t = api(bot);
            final String url = s(bot, "webhook").isEmpty() ? "" : s(bot, "webhook"), secret = s(bot, "secret"), user = s(bot, "username");
            Transfers.submit("Monitor", "@" + user + " · watchdog", task -> {
                int rounds = hours * 3600 / every;
                long lastErrorSeen = 0;
                for (int i = 0; i < rounds; i++) {
                    task.check();
                    String status = "ok";
                    try {
                        JSONObject wi = t.webhookInfo();
                        long errAt = wi.optLong("last_error_date");
                        boolean missing = s(wi, "url").isEmpty();
                        boolean newError = errAt > lastErrorSeen && errAt * 1000 > System.currentTimeMillis() - every * 1000L * 2;
                        if (errAt > lastErrorSeen) lastErrorSeen = errAt;
                        if (missing || newError) {
                            status = missing ? "webhook missing" : "delivery error: " + s(wi, "last_error_message");
                            if (fix && !url.isEmpty() && VercelApi.status(url) == 200) { t.setWebhook(url, secret); status += " → repaired"; }
                            Notifier.show(GitPushApp.get(), "@" + user + ": " + status, "GitPush watchdog");
                        }
                    } catch (ApiException e) { status = "check failed: " + e.getMessage(); }
                    task.note = status + " · round " + (i + 1) + "/" + rounds;
                    task.progress(i + 1, rounds);
                    for (int s = 0; s < every; s++) { task.check(); Thread.sleep(1000); }
                }
            });
            Ui.toast(a, "Watchdog running – see Transfers");
        });
    }

    /** 29 · Signed test update through the real webhook. */
    public static void selfTest(final Activity a, final JSONObject bot) {
        if (s(bot, "webhook").isEmpty() || s(bot, "secret").isEmpty()) { Ui.toast(a, "No webhook or secret saved for this bot."); return; }
        Form.show(a, "End-to-end self test", "🧪", "Run", Form.list(Form.text("c", "Your numeric chat id (the bot replies there)", defaultChat(bot)).plain()), m -> {
            final String chat = m.get("c").trim();
            if (!chat.matches("-?\\d{1,20}")) { Ui.toast(a, "Enter your numeric chat id"); return; }
            run(a, () -> TelegramApi.selfTest(s(bot, "webhook"), s(bot, "secret"), chat), code -> {
                if (code == 200) Ui.toast(a, "Webhook answered 200 – the bot should send you \"pong\" now (it needs a /ping command; templates have one).");
                else Ui.toast(a, code < 0 ? "Webhook unreachable" : "Webhook answered " + code + (code == 401 ? " – the saved secret doesn't match TELEGRAM_WEBHOOK_SECRET" : ""));
            });
        });
    }

    /** 30 · Usage statistics from the bot's structured runtime logs. */
    public static void stats(final Activity a, final JSONObject bot) {
        if (s(bot, "project").isEmpty()) { Ui.toast(a, "This bot has no Vercel project."); return; }
        run(a, () -> { String live = latestProdId(s(bot, "project")); if (live.isEmpty()) throw new ApiException(404, "No ready production deployment."); return ProKit.botStatsText(ProKit.botStats(vc().runtimeLogs(s(bot, "project"), live))); }, text -> LogViewer.text(a, "@" + s(bot, "username") + " activity", text));
    }

    /** 31 · Only warnings and errors from the bot function. */
    public static void errorLogs(final Activity a, final JSONObject bot) {
        if (s(bot, "project").isEmpty()) { Ui.toast(a, "This bot has no Vercel project."); return; }
        run(a, () -> {
            String live = latestProdId(s(bot, "project"));
            if (live.isEmpty()) throw new ApiException(404, "No ready production deployment.");
            StringBuilder sb = new StringBuilder();
            for (String l : vc().runtimeLogs(s(bot, "project"), live).split("\n")) if (l.contains("[error]") || l.contains("[warn]") || l.contains("\"level\":\"error\"") || l.contains("\"level\":\"warn\"")) sb.append(l).append('\n');
            return sb.length() == 0 ? "No warnings or errors in the recent runtime logs." : sb.toString();
        }, text -> LogViewer.show(a, "@" + s(bot, "username") + " errors", text, true));
    }

    /** 32 · Webhook options: allowed updates, connections, drop pending. */
    public static void webhookOptions(final Activity a, final JSONObject bot) {
        final String url0 = s(bot, "webhook").isEmpty() && !s(bot, "project").isEmpty() ? TelegramKit.webhookUrl(s(bot, "project") + ".vercel.app") : s(bot, "webhook");
        Form.show(a, "Webhook options", "🔗", "Next", Form.list(Form.text("u", "Webhook URL (https://…/api/webhook)", url0).plain(), Form.text("s", "Secret token", s(bot, "secret")).plain(), Form.number("n", "Max connections (1–100)", "20"), Form.toggle("d", "Drop queued updates", false), Form.text("ip", "Fixed IP (optional)", "").plain()), m -> {
            final String u = m.get("u"), sec = m.get("s");
            if (!TelegramKit.validWebhookUrl(u)) { Ui.toast(a, "URL must be https:// without spaces"); return; }
            if (!sec.matches("[A-Za-z0-9_-]{1,256}")) { Ui.toast(a, "Secret: 1–256 chars A-Z a-z 0-9 _ -"); return; }
            final boolean[] on = new boolean[ProKit.ALLOWED_UPDATES.length];
            on[0] = true; on[1] = true;
            MultiPick.show(a, "Which updates should Telegram send?", "Templates handle message and edited_message; others are accepted and ignored.", ProKit.ALLOWED_UPDATES, on, "Set webhook", sel -> {
                final List<String> allowed = new ArrayList<>();
                for (int i = 0; i < sel.length; i++) if (sel[i]) allowed.add(ProKit.ALLOWED_UPDATES[i]);
                run(a, () -> { api(bot).setWebhookFull(u, sec, allowed.toArray(new String[0]), parseInt(m.get("n"), 20), m.get("ip"), "true".equals(m.get("d"))); return ""; }, x -> { put(s(bot, "token"), "webhook", u); put(s(bot, "token"), "secret", sec); Ui.toast(a, "Webhook set"); });
            });
        });
    }

    private static int parseInt(String v, int d) { try { return Integer.parseInt(v.trim()); } catch (Exception e) { return d; } }

    /** 33 · Delete the webhook and optionally discard queued updates, then set it again. */
    public static void dropPending(final Activity a, final JSONObject bot) {
        Ui.confirm(a, "Discard queued updates?", "Deletes the webhook with drop_pending_updates and sets it again. Messages that arrived while the bot was broken are lost (useful after a crash loop).", "Discard", () -> run(a, () -> {
            TelegramApi t = api(bot);
            String url = s(t.webhookInfo(), "url");
            t.deleteWebhook(true);
            if (!url.isEmpty() && !s(bot, "secret").isEmpty()) t.setWebhook(url, s(bot, "secret"));
            return url.isEmpty() ? "Queue cleared (no webhook was set)" : "Queue cleared and webhook restored";
        }, msg -> Ui.toast(a, msg)));
    }
}
