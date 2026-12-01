package com.gitpush.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.gitpush.app.util.TelegramKit;
import com.gitpush.app.util.VercelKit;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

public class VercelProTest {
    @Test public void sha1MatchesKnownVector() {
        assertEquals("a9993e364706816aba3e25717850c26c9cd0d89d", VercelKit.sha1("abc".getBytes()));
        assertEquals("da39a3ee5e6b4b0d3255bfef95601890afd80709", VercelKit.sha1(new byte[0]));
    }

    @Test public void ignoresGeneratedFolders() {
        assertTrue(VercelKit.ignoredPath("node_modules/x/index.js"));
        assertTrue(VercelKit.ignoredPath("app/.git/config"));
        assertTrue(VercelKit.ignoredPath(".DS_Store"));
        assertFalse(VercelKit.ignoredPath("src/index.js"));
    }

    @Test public void envFilesAreDetected() {
        assertTrue(VercelKit.isEnvFile(".env"));
        assertTrue(VercelKit.isEnvFile("app/.env.production"));
        assertFalse(VercelKit.isEnvFile(".env.example"));
        assertFalse(VercelKit.isEnvFile("src/env.js"));
    }

    @Test public void stripsSingleTopFolder() {
        assertEquals("proj/", VercelKit.commonRoot(Arrays.asList("proj/a.txt", "proj/src/b.txt")));
        assertEquals("", VercelKit.commonRoot(Arrays.asList("proj/a.txt", "other/b.txt")));
        assertEquals("", VercelKit.commonRoot(Arrays.asList("index.html", "proj/b.txt")));
    }

    @Test public void preflightCatchesProblems() {
        List<String> ok = Arrays.asList("package.json", "package-lock.json", "src/app.js");
        assertFalse(VercelKit.hasFail(VercelKit.preflight(ok, 2048, 0, 0, Arrays.asList("API_URL"), "", "", "")));
        assertTrue(VercelKit.hasFail(VercelKit.preflight(Arrays.asList("notes/readme.txt"), 10, 0, 0, new ArrayList<String>(), "", "", "")));
        assertTrue(VercelKit.hasFail(VercelKit.preflight(ok, 2048, 0, 0, Arrays.asList("NEXT_PUBLIC_SECRET_KEY"), "", "", "")));
        assertTrue(VercelKit.hasFail(VercelKit.preflight(new ArrayList<String>(), 0, 0, 0, null, "", "", "")));
        assertTrue(VercelKit.hasFail(VercelKit.preflight(ok, 1, 0, 0, Arrays.asList("1BAD"), "", "", "")));
    }

    @Test public void secretNaming() {
        assertTrue(VercelKit.looksSecret("STRIPE_SECRET_KEY"));
        assertTrue(VercelKit.looksSecret("GITHUB_TOKEN"));
        assertFalse(VercelKit.looksSecret("NEXT_PUBLIC_API_URL"));
        assertTrue(VercelKit.clientExposed("VITE_X"));
        assertFalse(VercelKit.clientExposed("DATABASE_URL"));
    }

    @Test public void envGapsListMissingEnvironments() {
        Map<String, Set<String>> m = new LinkedHashMap<>();
        m.put("A", new TreeSet<>(Arrays.asList("production", "preview", "development")));
        m.put("B", new TreeSet<>(Arrays.asList("production")));
        List<String> gaps = VercelKit.envGaps(m);
        assertEquals(1, gaps.size());
        assertTrue(gaps.get(0).startsWith("B:"));
        assertTrue(gaps.get(0).contains("preview"));
    }

    @Test public void diagnosesCommonFailures() {
        assertTrue(VercelKit.diagnose("Error: Module not found: Can't resolve './x'").size() >= 1);
        assertTrue(VercelKit.diagnose("ERR_PNPM_OUTDATED_LOCKFILE Cannot install").get(0).contains("pnpm"));
        assertTrue(VercelKit.diagnose("all fine").isEmpty());
        assertTrue(VercelKit.diagnose("Error: No Output Directory named \"dist\" found").get(0).contains("Output"));
    }

    @Test public void redactsSecrets() {
        String r = VercelKit.redact("Authorization: Bearer abcdefghijklmnop and token=hunter2hunter2 mytoken123456", "mytoken123456");
        assertFalse(r.contains("abcdefghijklmnop"));
        assertFalse(r.contains("hunter2hunter2"));
        assertFalse(r.contains("mytoken123456"));
        assertFalse(VercelKit.redact("bot 123456789:AAHdqTcvCH1vGWJxfSeofSAs0K5PALDsaw5 here").contains("AAHdqTcvCH1vGWJxfSeofSAs0K5PALDsaw5"));
        assertEquals("plain text stays", VercelKit.redact("plain text stays"));
    }

    @Test public void filtersLogLines() {
        String log = "start\nwarn: slow\nError: boom\nend";
        assertEquals("Error: boom\n", VercelKit.filterLines(log, "", 1));
        assertEquals("warn: slow\nError: boom\n", VercelKit.filterLines(log, "", 2));
        assertEquals("end\n", VercelKit.filterLines(log, "END", 0));
    }

    @Test public void cronValidationAndText() {
        assertTrue(VercelKit.validCron("0 5 * * *"));
        assertTrue(VercelKit.validCron("*/15 * * * *"));
        assertTrue(VercelKit.validCron("0 0 1 1 0"));
        assertFalse(VercelKit.validCron("60 * * * *"));
        assertFalse(VercelKit.validCron("* * * *"));
        assertFalse(VercelKit.validCron("0 5 * * MON"));
        assertEquals("daily at 05:00 UTC", VercelKit.cronHuman("0 5 * * *"));
        assertEquals("every 15 minutes", VercelKit.cronHuman("*/15 * * * *"));
        assertEquals("every Monday at 09:30 UTC", VercelKit.cronHuman("30 9 * * 1"));
        assertEquals("invalid schedule", VercelKit.cronHuman("nope"));
    }

    @Test public void apexDomainGuess() {
        assertEquals("example.com", VercelKit.apex("www.blog.example.com"));
        assertEquals("example.co.uk", VercelKit.apex("shop.example.co.uk"));
        assertEquals("example.com", VercelKit.apex("example.com"));
    }

    @Test public void dnsValidation() {
        assertNull(VercelKit.dnsProblem("A", "www", "76.76.21.21"));
        assertTrue(VercelKit.dnsProblem("A", "www", "999.1.1.1") != null);
        assertTrue(VercelKit.dnsProblem("CNAME", "", "cname.vercel-dns.com") != null);
        assertNull(VercelKit.dnsProblem("CNAME", "www", "cname.vercel-dns.com"));
        assertTrue(VercelKit.dnsProblem("TXT", "x", "") != null);
        assertTrue(VercelKit.dnsProblem("CNAME", "www", "https://x.com") != null);
    }

    @Test public void healthScore() {
        VercelKit.Health good = VercelKit.health(true, 0, 0, false, true, false);
        assertEquals(100, good.score);
        VercelKit.Health bad = VercelKit.health(false, 5, 2, true, false, false);
        assertTrue(bad.score < 30);
        assertEquals("Healthy", VercelKit.healthLabel(100));
        assertEquals("Unhealthy", VercelKit.healthLabel(10));
    }

    @Test public void picksBestHost() {
        assertEquals("bot.vercel.app", VercelKit.bestHost(Arrays.asList("bot-git-main.vercel.app", "bot.vercel.app"), "bot", "x.vercel.app"));
        assertEquals("example.com", VercelKit.bestHost(Arrays.asList("bot-x.vercel.app", "example.com"), "bot", "x"));
        assertEquals("fallback.vercel.app", VercelKit.bestHost(new ArrayList<String>(), "bot", "https://fallback.vercel.app"));
    }

    @Test public void humanSizes() {
        assertEquals("512 B", VercelKit.human(512));
        assertEquals("1.5 KB", VercelKit.human(1536));
        assertEquals("2.0 MB", VercelKit.human(2 * 1048576));
    }

    @Test public void telegramTokenAndSecret() {
        assertTrue(TelegramKit.validToken("123456789:AAHdqTcvCH1vGWJxfSeofSAs0K5PALDsaw5"));
        assertFalse(TelegramKit.validToken("not a token"));
        String s = TelegramKit.newSecret();
        assertEquals(48, s.length());
        assertTrue(s.matches("[A-Za-z0-9_-]{48}"));
        assertFalse(TelegramKit.mask("123456789:AAHdqTcvCH1vGWJxfSeofSAs0K5PALDsaw5").contains("AAHdq"));
        assertEquals("https://bot.vercel.app/api/webhook", TelegramKit.webhookUrl("https://bot.vercel.app/"));
        assertTrue(TelegramKit.validWebhookUrl("https://bot.vercel.app/api/webhook"));
        assertFalse(TelegramKit.validWebhookUrl("http://bot.vercel.app/api/webhook"));
    }

    @Test public void telegramTemplateIsComplete() {
        Map<String, String> t = TelegramKit.template("my_bot");
        assertTrue(t.containsKey("api/webhook.js") && t.containsKey("package.json") && t.containsKey("vercel.json") && t.containsKey("README.md"));
        String js = t.get("api/webhook.js");
        assertTrue(js.contains("x-telegram-bot-api-secret-token"));
        assertTrue(js.contains("TELEGRAM_WEBHOOK_SECRET"));
        assertFalse(js.contains("getUpdates"));   // webhook only, never polling
    }

    @Test public void telegramTroubleshooting() {
        assertTrue(TelegramKit.troubleshoot("", 0, "", "").contains("No webhook"));
        assertTrue(TelegramKit.troubleshoot("https://x/api/webhook", 3, "Wrong response from the webhook: 401 Unauthorized", "").contains("401"));
        assertTrue(TelegramKit.troubleshoot("https://x/api/webhook", 0, "Wrong response from the webhook: 500", "").contains("Runtime logs"));
    }
}
