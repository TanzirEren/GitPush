package com.gitpush.app.features;

import com.gitpush.app.ui.BotTools;
import com.gitpush.app.ui.Ui;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** v2.6.0 Telegram bot control center (owner = bot username). */
public final class TelegramBot extends VercelFeatures.Base {
    private static final String[] CATS = {"Profile", "Messages", "Chats", "Deploy", "Health"};
    /** category, key, title, subtitle */
    private static final String[][] ACTIONS = {
        {"0", "profile", "🤖  Bot profile", "Name, descriptions, privacy, menu, webhook"},
        {"0", "editprofile", "✏  Edit name & descriptions", "Per language"},
        {"0", "commands", "📋  Command menu", "Per scope and language"},
        {"0", "menu", "🧩  Menu button", "Commands, default or Mini App"},
        {"0", "botfather", "🎩  BotFather shortcuts", "Privacy, groups, inline, token"},
        {"1", "compose", "💬  Send message", "Formats, buttons, silent, protect"},
        {"1", "media", "🖼  Send photo / file / video", "From a public URL"},
        {"1", "poll", "📊  Send poll", ""},
        {"1", "msgtools", "🛠  Edit / delete / pin a message", ""},
        {"1", "broadcast", "📣  Broadcast to saved chats", "Paced, cancellable, with report"},
        {"2", "findchats", "🔎  Find chat ids", "Reads recent messages, restores webhook"},
        {"2", "audience", "👥  Audience (saved chats)", "Used by broadcast and schedules"},
        {"2", "inspect", "🔍  Inspect a chat", "Members, admins, bot rights"},
        {"2", "leave", "🚪  Leave a chat", ""},
        {"3", "template", "🚀  Deploy a template (8)", "Configurable, support, AI, utility…"},
        {"3", "redeploy", "🔄  Redeploy with saved settings", ""},
        {"3", "customcmd", "⌨  Custom commands (no code)", "cmd | reply | buttons"},
        {"3", "keywords", "🔤  Keyword auto-replies", ""},
        {"3", "texts", "💬  Start text, group welcome, format", ""},
        {"3", "moderation", "🛡  Anti-link & blocked words", "For groups"},
        {"3", "schedule", "⏰  Scheduled message (Cron)", "Daily/weekly to your chats"},
        {"3", "github", "🐙  GitHub → Telegram notifier", "Creates the GitHub webhook"},
        {"3", "vercel", "▲  Vercel → Telegram notifier", "Creates the Vercel webhook"},
        {"3", "miniapp", "🧩  Mini App starter", "Deploys page + menu button"},
        {"3", "rotatetoken", "🔁  Rotate bot token", "Vercel env + redeploy + webhook"},
        {"3", "rotatesecret", "🔐  Rotate webhook secret", ""},
        {"3", "config", "💾  Export / import / clone settings", ""},
        {"4", "doctor", "🩺  Doctor", "One-screen check with fixes"},
        {"4", "fixhook", "🔧  Fix webhook", "Re-register at the live URL"},
        {"4", "watchdog", "🐕  Watchdog (background)", "Repairs webhook, notifies"},
        {"4", "selftest", "🧪  End-to-end self test", "Signed update through the webhook"},
        {"4", "stats", "📈  Activity stats", "From runtime logs"},
        {"4", "errors", "🐞  Errors & warnings", ""},
        {"4", "hookopts", "🔗  Webhook options", "Allowed updates, connections, IP"},
        {"4", "droppending", "🗑  Discard queued updates", ""}};

    @Override public String title() { return "@" + pname() + " control"; }
    @Override public String blurb() { return "Bot tools"; }
    @Override public String icon() { return "🎛"; }
    @Override public String[] filters() { String[] f = new String[CATS.length + 1]; f[0] = "All"; System.arraycopy(CATS, 0, f, 1, CATS.length); return f; }
    @Override public String empty() { return "Nothing here."; }

    @Override public List<Row> load() {
        List<Row> out = new ArrayList<>();
        for (String[] x : ACTIONS) {
            if (filter > 0 && Integer.parseInt(x[0]) != filter - 1) continue;
            try { out.add(new Row(x[2], x[3], CATS[Integer.parseInt(x[0])], new JSONObject().put("k", x[1]))); } catch (Exception ignored) { }
        }
        return out;
    }

    @Override public void onRow(Row r) {
        final JSONObject bot = BotTools.byUser(pname());
        if (bot == null) { Ui.toast(a, "This bot is no longer saved on this device."); return; }
        switch (s(r.j, "k")) {
            case "profile": BotTools.profile(a, bot); break;
            case "editprofile": BotTools.editProfile(a, bot); break;
            case "commands": BotTools.commands(a, bot); break;
            case "menu": BotTools.menuButton(a, bot); break;
            case "botfather": BotTools.botFather(a, bot); break;
            case "compose": BotTools.compose(a, bot); break;
            case "media": BotTools.media(a, bot); break;
            case "poll": BotTools.poll(a, bot); break;
            case "msgtools": BotTools.messageTools(a, bot); break;
            case "broadcast": BotTools.broadcast(a, bot); break;
            case "findchats": BotTools.findChats(a, bot); break;
            case "audience": BotTools.audienceManager(a, bot); break;
            case "inspect": BotTools.inspectChat(a, bot); break;
            case "leave": BotTools.leaveChat(a, bot); break;
            case "template": BotTools.deployTemplate(a, bot); break;
            case "redeploy": BotTools.redeploy(a, bot); break;
            case "customcmd": BotTools.customCommands(a, bot); break;
            case "keywords": BotTools.keywords(a, bot); break;
            case "texts": BotTools.texts(a, bot); break;
            case "moderation": BotTools.moderation(a, bot); break;
            case "schedule": BotTools.scheduler(a, bot); break;
            case "github": BotTools.githubNotifier(a, bot); break;
            case "vercel": BotTools.vercelNotifier(a, bot); break;
            case "miniapp": BotTools.miniApp(a, bot); break;
            case "rotatetoken": BotTools.rotateToken(a, bot); break;
            case "rotatesecret": BotTools.rotateSecret(a, bot); break;
            case "config": BotTools.configBackup(a, bot); break;
            case "doctor": BotTools.doctor(a, bot); break;
            case "fixhook": BotTools.fixWebhook(a, bot); break;
            case "watchdog": BotTools.watchdog(a, bot); break;
            case "selftest": BotTools.selfTest(a, bot); break;
            case "stats": BotTools.stats(a, bot); break;
            case "errors": BotTools.errorLogs(a, bot); break;
            case "hookopts": BotTools.webhookOptions(a, bot); break;
            default: BotTools.dropPending(a, bot);
        }
    }
}
