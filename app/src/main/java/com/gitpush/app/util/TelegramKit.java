package com.gitpush.app.util;

import java.security.SecureRandom;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Pure helpers for the Telegram-bot-on-Vercel workflow (webhook architecture only; Vercel Functions cannot poll). */
public final class TelegramKit {
    private TelegramKit() {}

    public static final String WEBHOOK_PATH = "/api/webhook";

    public static boolean validToken(String t) { return t != null && t.trim().matches("\\d{6,12}:[A-Za-z0-9_-]{30,}"); }

    public static String mask(String token) {
        if (token == null || token.length() < 12) return "••••";
        int c = token.indexOf(':');
        return (c > 0 ? token.substring(0, Math.min(c, 10)) : token.substring(0, 4)) + ":••••" + token.substring(token.length() - 3);
    }

    /** Random webhook secret: Telegram allows A-Z a-z 0-9 _ - (1–256 chars). */
    public static String newSecret() {
        String a = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_-";
        SecureRandom r = new SecureRandom();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 48; i++) sb.append(a.charAt(r.nextInt(a.length())));
        return sb.toString();
    }

    public static String webhookUrl(String host) {
        String h = host == null ? "" : host.trim().replace("https://", "").replace("http://", "");
        while (h.endsWith("/")) h = h.substring(0, h.length() - 1);
        return "https://" + h + WEBHOOK_PATH;
    }

    public static boolean validWebhookUrl(String u) { return u != null && u.startsWith("https://") && !u.contains(" ") && u.length() < 512; }

    /** Plain-language troubleshooting from getWebhookInfo values. */
    public static String troubleshoot(String url, int pending, String lastError, String lastErrorDate) {
        StringBuilder sb = new StringBuilder();
        if (url == null || url.isEmpty()) return "No webhook is set. Use \"Set webhook\" after the deployment is Ready.";
        sb.append("Webhook: ").append(url).append('\n');
        sb.append("Pending updates: ").append(pending).append('\n');
        if (lastError == null || lastError.isEmpty()) { sb.append("\nNo delivery errors reported. If the bot is silent, check the function's runtime logs and that /start reaches the webhook."); return sb.toString(); }
        sb.append("Last error: ").append(lastError).append('\n');
        if (lastErrorDate != null && !lastErrorDate.isEmpty()) sb.append("When: ").append(lastErrorDate).append('\n');
        String l = lastError.toLowerCase(Locale.ROOT);
        sb.append('\n');
        if (l.contains("401") || l.contains("403")) sb.append("• The URL answered 401/403: either the secret token differs from TELEGRAM_WEBHOOK_SECRET, or Vercel Authentication protects this URL. Turn protection off for production and re-run \"Set webhook\" (it re-sends the secret).\n");
        if (l.contains("404")) sb.append("• 404: the path is wrong. Your function lives at /api/webhook and the project must have deployed to production.\n");
        if (l.contains("500") || l.contains("502") || l.contains("503")) sb.append("• The function crashed or is not configured: open Runtime logs for the latest deployment and check TELEGRAM_BOT_TOKEN / TELEGRAM_WEBHOOK_SECRET exist (redeploy after adding variables).\n");
        if (l.contains("timeout") || l.contains("timed out")) sb.append("• Telegram waited too long: the handler must answer fast (Vercel Functions are request-driven and time-limited). Do slow work asynchronously elsewhere.\n");
        if (l.contains("ssl") || l.contains("certificate")) sb.append("• TLS problem: use the .vercel.app or a verified custom domain with a valid certificate.\n");
        if (l.contains("wrong response") || l.contains("bad request")) sb.append("• The function returned something Telegram didn't accept; return HTTP 200 for every update.\n");
        if (l.contains("resolve host") || l.contains("name or service")) sb.append("• DNS can't resolve the host – check the domain spelling and that it is verified on Vercel.\n");
        if (pending > 0) sb.append("• ").append(pending).append(" update(s) are queued; they'll be delivered once the endpoint answers 200.\n");
        return sb.toString();
    }

    /** Files of the deployable bot template (Node.js, zero dependencies, webhook-validated, structured logs). */
    public static Map<String, String> template(String botUsername) {
        Map<String, String> f = new LinkedHashMap<>();
        String u = botUsername == null || botUsername.isEmpty() ? "your_bot" : botUsername;
        f.put("api/webhook.js", WEBHOOK_JS);
        f.put("package.json", "{\n  \"name\": \"telegram-bot-" + u.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "-") + "\",\n  \"version\": \"1.0.0\",\n  \"private\": true,\n  \"engines\": { \"node\": \">=18\" }\n}\n");
        f.put("vercel.json", "{\n  \"functions\": { \"api/webhook.js\": { \"maxDuration\": 10 } }\n}\n");
        f.put(".env.example", "TELEGRAM_BOT_TOKEN=\nTELEGRAM_WEBHOOK_SECRET=\n");
        f.put("index.html", "<!doctype html><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>@" + u + "</title><body style=\"font-family:system-ui;padding:2rem\"><h1>@" + u + "</h1><p>Telegram bot webhook is deployed on Vercel.</p>");
        f.put("README.md", "# @" + u + "\n\nTelegram bot running as a Vercel Function (webhook mode).\n\n## How it works\n- Telegram sends every update to `POST /api/webhook`.\n- The function checks the `X-Telegram-Bot-Api-Secret-Token` header against `TELEGRAM_WEBHOOK_SECRET`.\n- Vercel Functions are request-driven and time-limited (10 s here): there is no long polling and no always-on process.\n\n## Environment variables\n`TELEGRAM_BOT_TOKEN`, `TELEGRAM_WEBHOOK_SECRET` (changes apply to new deployments only – redeploy after editing).\n\n## Commands\n/start /help /ping /id /echo <text>\n");
        return f;
    }

    private static final String WEBHOOK_JS = "// Telegram webhook on Vercel – request-driven, no polling.\n"
            + "const crypto = require('crypto');\n"
            + "const TOKEN = process.env.TELEGRAM_BOT_TOKEN;\n"
            + "const SECRET = process.env.TELEGRAM_WEBHOOK_SECRET;\n\n"
            + "function log(level, msg, extra) {\n  console.log(JSON.stringify(Object.assign({ level, msg, t: new Date().toISOString() }, extra || {})));\n}\n\n"
            + "function safeEqual(a, b) {\n  const x = Buffer.from(String(a || '')), y = Buffer.from(String(b || ''));\n  return x.length === y.length && crypto.timingSafeEqual(x, y);\n}\n\n"
            + "async function tg(method, payload) {\n"
            + "  const r = await fetch('https://api.telegram.org/bot' + TOKEN + '/' + method, {\n    method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify(payload)\n  });\n"
            + "  const j = await r.json().catch(() => ({}));\n  if (!j.ok) log('error', 'telegram api error', { method, status: r.status, description: j.description });\n  return j;\n}\n\n"
            + "const commands = {\n"
            + "  start: (m) => 'Hi ' + ((m.from && m.from.first_name) || 'there') + '! I am running on Vercel. Try /help',\n"
            + "  help: () => 'Commands:\\n/start – greeting\\n/ping – health check\\n/id – your chat id\\n/echo <text> – repeat text',\n"
            + "  ping: () => 'pong ' + new Date().toISOString(),\n"
            + "  id: (m) => 'chat id: ' + m.chat.id + '\\nuser id: ' + (m.from ? m.from.id : '?'),\n"
            + "  echo: (m, arg) => arg || 'Usage: /echo <text>'\n};\n\n"
            + "async function handle(update) {\n  const m = update.message || update.edited_message;\n  if (!m || !m.text) return;\n"
            + "  const match = m.text.match(/^\\/(\\w+)(?:@\\w+)?(?:\\s+([\\s\\S]*))?$/);\n"
            + "  const reply = match && commands[match[1].toLowerCase()] ? commands[match[1].toLowerCase()](m, (match[2] || '').trim()) : (match ? 'Unknown command. Try /help' : null);\n"
            + "  log('info', 'update', { update_id: update.update_id, chat: m.chat.id, command: match ? match[1] : null });\n"
            + "  if (reply) await tg('sendMessage', { chat_id: m.chat.id, text: reply });\n}\n\n"
            + "module.exports = async (req, res) => {\n"
            + "  if (req.method !== 'POST') return res.status(200).send('Telegram webhook is live (POST only).');\n"
            + "  if (!TOKEN || !SECRET) { log('error', 'missing TELEGRAM_BOT_TOKEN or TELEGRAM_WEBHOOK_SECRET'); return res.status(500).json({ error: 'not configured' }); }\n"
            + "  if (!safeEqual(req.headers['x-telegram-bot-api-secret-token'], SECRET)) { log('warn', 'rejected: bad secret token'); return res.status(401).json({ error: 'unauthorized' }); }\n"
            + "  try { await handle(req.body || {}); } catch (e) { log('error', 'handler failed', { message: e.message }); }\n"
            + "  return res.status(200).json({ ok: true });\n};\n";
}
