package com.gitpush.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.gitpush.app.util.ShellKit;
import com.gitpush.app.util.VercelKit;

import org.junit.Test;

import java.util.Map;

public class VercelTest {
    @Test public void parsesEnvFiles() {
        Map<String, String> m = VercelKit.parseEnv("# c\nA=1\nexport B=\"two words\"\nC='x#y'\nD=val # note\n\nbad line\n1X=no\n");
        assertEquals(4, m.size());
        assertEquals("1", m.get("A"));
        assertEquals("two words", m.get("B"));
        assertEquals("x#y", m.get("C"));
        assertEquals("val", m.get("D"));
    }

    @Test public void envRoundTrip() {
        Map<String, String> m = VercelKit.parseEnv("A=1\nB=\"has space\"\n");
        Map<String, String> back = VercelKit.parseEnv(VercelKit.toEnv(m));
        assertEquals(m, back);
    }

    @Test public void labelsAndNames() {
        assertEquals("Ready", VercelKit.stateLabel("READY"));
        assertEquals("Failed", VercelKit.stateLabel("ERROR"));
        assertTrue(VercelKit.inProgress("BUILDING"));
        assertTrue(VercelKit.finished("CANCELED"));
        assertFalse(VercelKit.finished("QUEUED"));
        assertEquals("my-app.v2", VercelKit.projectSlug(" My App.v2 "));
        assertEquals("https://x.vercel.app", VercelKit.https("x.vercel.app"));
        assertTrue(VercelKit.validEnvKey("API_KEY_1"));
        assertFalse(VercelKit.validEnvKey("1KEY"));
        assertFalse(VercelKit.validEnvKey("a-b"));
    }

    @Test public void workflowYaml() {
        String y = VercelKit.workflow("main");
        assertTrue(y.contains("branches: [main]"));
        assertTrue(y.contains("secrets.VERCEL_TOKEN"));
        assertTrue(y.contains("vercel deploy --prebuilt"));
        assertTrue(y.contains("refs/heads/main"));
    }

    @Test public void exportPaths() {
        assertTrue(ShellKit.safePath("app/build/outputs/apk/debug/*.apk"));
        assertTrue(ShellKit.safePath("~/work/out.zip"));
        assertFalse(ShellKit.safePath("a.zip; rm -rf /"));
        assertFalse(ShellKit.safePath("a | b"));
        assertFalse(ShellKit.safePath("$(x)"));
        assertFalse(ShellKit.safePath(""));
        String c = ShellKit.exportFiles("app/*.apk");
        assertTrue(c.contains("cp -f app/*.apk /tmp/gp/dl/"));
        assertTrue(c.contains("tee /tmp/gp/out.txt"));
        assertTrue(ShellKit.health().contains("nproc"));
    }
}
