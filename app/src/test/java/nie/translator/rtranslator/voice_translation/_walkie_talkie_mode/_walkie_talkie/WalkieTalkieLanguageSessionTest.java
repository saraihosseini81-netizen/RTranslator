package nie.translator.rtranslator.voice_translation._walkie_talkie_mode._walkie_talkie;

import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class WalkieTalkieLanguageSessionTest {

    @Test
    public void acceptsCallbacksForActiveUtterance() {
        WalkieTalkieLanguageSession session = new WalkieTalkieLanguageSession();
        session.onUtteranceStart("fa", "fi", true, false, "u1");
        assertTrue(session.shouldProcessCallback());
        assertTrue(session.shouldProcessCallback("u1"));
        assertFalse(session.shouldProcessCallback("other"));
        assertEquals("fa", session.getUtteranceFirstCode());
        assertEquals("fi", session.getUtteranceSecondCode());
        assertEquals("u1", session.getUtteranceId());
        assertTrue(session.isUtteranceManualFirst());
        assertFalse(session.isUtteranceManualSecond());
    }

    @Test
    public void rejectsStaleCallbacksAfterLanguageChange() {
        WalkieTalkieLanguageSession session = new WalkieTalkieLanguageSession();
        session.onUtteranceStart("en", "fi", false, true, "u2");
        assertTrue(session.shouldProcessCallback());

        session.onLanguagesChanged();
        assertFalse(session.shouldProcessCallback());
        assertEquals(1, session.getConfiguredRevision());
    }

    @Test
    public void acceptsNewUtteranceAfterSwap() {
        WalkieTalkieLanguageSession session = new WalkieTalkieLanguageSession();
        session.onUtteranceStart("fa", "en", false, false, "old");
        session.onLanguagesChanged();
        assertFalse(session.shouldProcessCallback());

        session.onUtteranceStart("en", "fa", false, false, "new");
        assertTrue(session.shouldProcessCallback());
        assertTrue(session.shouldProcessCallback("new"));
        assertEquals("en", session.getUtteranceFirstCode());
        assertEquals("fa", session.getUtteranceSecondCode());
        assertEquals(1, session.getConfiguredRevision());
    }

    @Test
    public void swapsLanguageCodes() {
        assertArrayEquals(new String[]{"fi", "fa"}, WalkieTalkieLanguageSession.swappedCodes("fa", "fi"));
    }
}
