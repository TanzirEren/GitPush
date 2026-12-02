package com.gitpush.app;

import static org.junit.Assert.*;

import com.gitpush.app.util.BotTemplates;
import com.gitpush.app.util.ProKit;
import com.gitpush.app.util.VercelKit;

import org.junit.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class ProTest {
    private static final long DAY = 86400000L;

    @Test public void cleanupKeepsLiveAndNewest() {
        long now = 100 * DAY;
        List<ProKit.Dep> d = new ArrayList<>();
        d.add(new ProKit.Dep("live", "production", "READY", now - 40 * DAY, true));
        d.add(new ProKit.Dep("p1", "preview", "READY", now - 1 * DAY, false));
        d.add(new ProKit.Dep("p2", "preview", "READY", now - 20 * DAY, false));
        d.add(new ProKit.Dep("p3", "preview", "ERROR", now - 30 * DAY, false));
        d.add(new ProKit.Dep("p4", "preview", "READY", now - 50 * DAY, false));
        d.add(new ProKit.Dep("old", "production", "READY", now - 60 * DAY, false));
        List<String> r = ProKit.cleanupIds(d, 1, 14, true, false, now);
        assertTrue(r.contains("p2") && r.contains("p3") && r.contains("p4"));
        assertFalse(r.contains("p1")); assertFalse(r.contains("live")); assertFalse(r.contains("old"));
        List<String> failed = ProKit.cleanupIds(d, 1, 14, true, true, now);
        assertEquals(1, failed.size()); assertEquals("p3", failed.get(0));
        assertTrue(ProKit.cleanupIds(d, 1, 14, false, false, now).contains("old"));
    }

    @Test public void statsAndBranches() {
        List<ProKit.Dep> d = new ArrayList<>();
        ProKit.Dep a = new ProKit.Dep("a", "production", "READY", 1000, false); a.ready = 31000; a.branch = "main";
        ProKit.Dep b = new ProKit.Dep("b", "preview", "ERROR", 2000, false); b.branch = "dev";
        ProKit.Dep c = new ProKit.Dep("c", "preview", "READY", 3000, false); c.ready = 13000; c.branch = "dev";
        d.add(a); d.add(b); d.add(c);
        ProKit.Stats s = ProKit.stats(d);
        assertEquals(3, s.total); assertEquals(67, s.ratePct); assertEquals(20000, s.avgMs); assertEquals(30000, s.maxMs);
        List<String> br = ProKit.branchSummary(d);
        assertEquals(2, br.size()); assertTrue(br.get(0).startsWith("dev"));
        assertEquals("1m 5s", ProKit.secs(65000)); assertEquals("–", ProKit.secs(0));
    }

    @Test public void envDiffAndCompare() {
        Map<String, String> cur = new LinkedHashMap<>(), ed = new LinkedHashMap<>();
        cur.put("A", "1"); cur.put("B", "2"); cur.put("C", "3");
        ed.put("A", "1"); ed.put("B", "9"); ed.put("D", "4");
        ProKit.EnvDiff x = ProKit.envDiff(cur, ed, true);
        assertEquals("[D]", x.add.toString()); assertEquals("[B]", x.update.toString()); assertEquals("[C]", x.remove.toString());
        assertTrue(ProKit.envDiff(cur, ed, false).remove.isEmpty());
        assertTrue(ProKit.envDiff(cur, cur, true).empty());
        assertTrue(ProKit.envDiffText(x).contains("+ D"));
        Set<String> p = new LinkedHashSet<>(), q = new LinkedHashSet<>();
        p.add("X"); p.add("Y"); q.add("Y"); q.add("Z");
        List<List<String>> k = ProKit.keyCompare(p, q);
        assertEquals("[X]", k.get(0).toString()); assertEquals("[Z]", k.get(1).toString()); assertEquals("[Y]", k.get(2).toString());
        assertEquals(3, ProKit.presetKeys(2).length); assertEquals(0, ProKit.presetKeys(99).length);
    }

    @Test public void domainsAndUrls() {
        assertEquals("example.com", ProKit.domainPair("https://www.Example.com/")[0]);
        assertEquals("www.example.com", ProKit.domainPair("example.com")[1]);
        assertTrue(ProKit.validDomain("a.example.co.uk")); assertFalse(ProKit.validDomain("not a domain")); assertFalse(ProKit.validDomain("localhost"));
        assertEquals("https://x.app/api/a", ProKit.joinUrl("x.app/", "api/a")); assertEquals("https://x.app", ProKit.joinUrl("https://x.app", ""));
        assertEquals("iad1", ProKit.regionId("iad1 (Washington DC)"));
        assertTrue(ProKit.up(200) && ProKit.up(301) && !ProKit.up(404) && !ProKit.up(-1));
        assertTrue(ProKit.uptimeLine("https://a", 401, 12).contains("protected"));
        assertTrue(ProKit.statusCard("p", "nextjs", "p.vercel.app", "Ready", "main", "msg", 0, "o/r").contains("Live: https://p.vercel.app"));
    }

    @Test public void commandParsing() {
        List<String[]> c = ProKit.parseCommands("/Start - Say hello\nhelp List\nping: health\n\n9abc - x");
        assertEquals("start", c.get(0)[0]); assertEquals("Say hello", c.get(0)[1]); assertEquals("List", c.get(1)[1]); assertEquals("health", c.get(2)[1]);
        assertNull(ProKit.commandsProblem(c.subList(0, 3)));
        assertNotNull(ProKit.commandsProblem(c));
        List<String[]> dup = ProKit.parseCommands("a - x\na - y");
        assertNotNull(ProKit.commandsProblem(dup));
        assertEquals("start - Say hello\nhelp - List\nping - health", ProKit.commandsText(c.subList(0, 3)));
    }

    @Test public void buttonsAndChatIds() {
        List<List<String[]>> rows = ProKit.buttonRows("Site | https://a.com && Docs | https://b.com\nBad | ftp://x\nNoBar");
        assertEquals(1, rows.size()); assertEquals(2, rows.get(0).size()); assertEquals("Docs", rows.get(0).get(1)[0]);
        assertEquals(2, ProKit.parseButtonSpec("A=https://a.com ; B=https://b.com ; C=nope").size());
        assertTrue(ProKit.validChatId("-1001234567890") && ProKit.validChatId("@my_channel") && !ProKit.validChatId("abc") && !ProKit.validChatId("@a"));
        List<String> ids = ProKit.parseChatIds("123 Ann, -100456\n@chan; 123; junk");
        assertEquals("[123, -100456, @chan]", ids.toString());
        assertEquals("a&lt;b&amp;c", ProKit.htmlEscape("a<b&c")); assertEquals("a\\.b\\!", ProKit.mdv2Escape("a.b!"));
        assertEquals(60, ProKit.broadcastDelayMs(500)); assertEquals(40, ProKit.broadcastDelayMs(10));
        assertEquals(7, ProKit.retryAfter("Too Many Requests: retry after 7")); assertEquals(1, ProKit.retryAfter("x")); assertEquals(60, ProKit.retryAfter("retry after 999"));
    }

    @Test public void noCodeConfigFormats() {
        List<String[]> c = ProKit.parseCustomCommands("price | Cheap\\nand good | Shop=https://s.com ; Docs=https://d.com\n/Rules | Be nice\nbad name | x\nnoreply |");
        assertEquals(2, c.size());
        assertEquals("price", c.get(0)[0]); assertEquals("Cheap\nand good", c.get(0)[1]); assertTrue(c.get(0)[2].startsWith("Shop="));
        assertEquals("rules", c.get(1)[0]);
        assertEquals("price | Cheap\\nand good | Shop=https://s.com ; Docs=https://d.com\nrules | Be nice", ProKit.customCommandsText(c));
        List<String[]> k = ProKit.parseKeywords("hello | Hi there\nx |\n| y\nprice | 5\\n6");
        assertEquals(2, k.size()); assertEquals("5\n6", k.get(1)[1]);
        assertEquals("[a, b]", ProKit.parseWords("a, b\na").toString());
    }

    @Test public void botStatsFromLogs() {
        String logs = "{\"level\":\"info\",\"msg\":\"update\",\"t\":\"2026-12-01T10:00:00.000Z\",\"update_id\":1,\"chat\":5,\"command\":\"start\"}\n"
                + "{\"level\":\"info\",\"msg\":\"update\",\"t\":\"2026-12-01T10:05:00.000Z\",\"update_id\":2,\"chat\":6,\"command\":\"start\"}\n"
                + "{\"level\":\"info\",\"msg\":\"update\",\"t\":\"2026-12-01T11:00:00.000Z\",\"update_id\":3,\"chat\":5,\"command\":null}\n"
                + "{\"level\":\"warn\",\"msg\":\"rejected: bad secret token\"}\n{\"level\":\"error\",\"msg\":\"handler failed\"}";
        ProKit.BotStats s = ProKit.botStats(logs);
        assertEquals(3, s.updates); assertEquals(2, s.chats.size()); assertEquals(1, s.errors); assertEquals(1, s.warns); assertEquals(1, s.rejected);
        assertEquals(2, (int) s.commands.get("start"));
        String t = ProKit.botStatsText(s);
        assertTrue(t.contains("/start  ×2")); assertTrue(t.contains("2026-12-01 10:00"));
        assertTrue(ProKit.botStatsText(ProKit.botStats("")).startsWith("No bot activity"));
    }

    @Test public void doctorChecks() {
        List<VercelKit.Check> ok = ProKit.doctor(true, "https://h/api/webhook", "https://h/api/webhook", 0, "", true, true, 200, false, 0);
        assertFalse(VercelKit.hasFail(ok));
        List<VercelKit.Check> bad = ProKit.doctor(true, "", "https://h/api/webhook", 50, "Wrong response from the webhook: 401", true, false, 401, true, 3);
        assertTrue(VercelKit.hasFail(bad));
        String t = ProKit.checksText(bad);
        assertTrue(t.contains("Vercel Authentication") && t.contains("No webhook is set") && t.contains("50 updates"));
        assertTrue(VercelKit.hasFail(ProKit.doctor(false, "", "", 0, "", false, false, 0, false, 0)));
    }

    @Test public void jsonString() {
        assertEquals("\"a\\\"b\\n\\\\\"", ProKit.jstr("a\"b\n\\"));
        assertEquals("\"\\u0001\"", ProKit.jstr("\u0001"));
    }

    @Test public void templatesProduceCompleteProjects() {
        assertEquals(8, BotTemplates.LIST.length); assertEquals(8, BotTemplates.titles().length);
        for (String[] t : BotTemplates.LIST) {
            Map<String, String> f = BotTemplates.files(t[0], "my_bot", "{}\n", t[0].equals("scheduler") ? "0 9 * * *" : "");
            assertTrue(t[0], f.containsKey("api/webhook.js") && f.containsKey("api/_tg.js") && f.containsKey("config.json") && f.containsKey("vercel.json") && f.containsKey("package.json"));
            assertTrue(f.get("api/webhook.js").contains("module.exports"));
            assertTrue(f.get(".env.example").startsWith("TELEGRAM_BOT_TOKEN="));
            for (String e : BotTemplates.extraEnv(t[0])) assertTrue(f.get(".env.example").contains(e + "="));
        }
        assertTrue(BotTemplates.files("scheduler", "b", "{}", "0 6 * * *").get("vercel.json").contains("\"schedule\": \"0 6 * * *\""));
        assertTrue(BotTemplates.files("scheduler", "b", "{}", "").containsKey("api/cron.js"));
        assertTrue(BotTemplates.files("github", "b", "{}", "").containsKey("api/github.js"));
        assertTrue(BotTemplates.files("vercel", "b", "{}", "").containsKey("api/vercel.js"));
        assertTrue(BotTemplates.files("miniapp", "b", "{}", "").get("index.html").contains("telegram-web-app.js"));
        assertTrue(BotTemplates.files("ai", "b", "{}", "").get("vercel.json").contains("30"));
        assertTrue(BotTemplates.usesConfig("configurable") && !BotTemplates.usesConfig("utility"));
    }
}
