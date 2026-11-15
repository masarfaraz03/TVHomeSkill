package com.gathin.tvagent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PhrasesTest {
    @Test public void claudeOnlyWhenNamed() {
        assertEquals("open netflix", Agent.claudeRequest("Ask Claude to open Netflix"));
        assertEquals("what is on tv", Agent.claudeRequest("Hey Claude, what is on TV?"));
        assertEquals("", Agent.claudeRequest("Claude"));
        assertNull(Agent.claudeRequest("open netflix"));
        assertNull(Agent.claudeRequest("play surah yaseen"));
    }

    @Test public void appNamesScore() {
        assertEquals(100, LocalCommands.score("netflix", "netflix"));
        assertEquals(90, LocalCommands.score("glorious quran", "the glorious quran"));
        assertTrue(LocalCommands.score("prime video", "prime video") >= 90);
        assertEquals(0, LocalCommands.score("spotify", "netflix"));
    }

    @Test public void normalize() {
        assertEquals("al baqarah", LocalCommands.normalize("Al-Baqarah!"));
        assertEquals("open youtube", LocalCommands.normalize("  Open   YouTube. "));
    }
}
