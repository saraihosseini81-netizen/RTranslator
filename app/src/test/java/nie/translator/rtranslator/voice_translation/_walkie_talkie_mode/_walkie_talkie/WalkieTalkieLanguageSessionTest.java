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
        session.onUtteranceStart("fa", "fi", true, false);
        assertTrue(session.shouldProcessCallback());
        assertEquals("fa", session.getUtteranceFirstCode());
        assertEquals("fi", session.getUtteranceSecondCode());
        assertTrue(session.isUtteranceManualFirst());
        assertFalse(session.isUtteranceManualSecond());
    }

    @Test
    public void rejectsStaleCallbacksAfterLanguageChange() {
        WalkieTalkieLanguageSession session = new WalkieTalkieLanguageSession();
        session.onUtteranceStart("en", "fi", false, true);
        assertTrue(session.shouldProcessCallback());

        session.onLanguagesChanged();
        assertFalse(session.shouldProcessCallback());
        assertEquals(1, session.getConfiguredRevision());
    }

    @Test
    public void acceptsNewUtteranceAfterSwap() {
        WalkieTalkieLanguageSession session = new WalkieTalkieLanguageSession();
        session.onUtteranceStart("fa", "en", false, false);
        session.onLanguagesChanged();
        assertFalse(session.shouldProcessCallback());

        session.onUtteranceStart("en", "fa", false, false);
        assertTrue(session.shouldProcessCallback());
        assertEquals("en", session.getUtteranceFirstCode());
        assertEquals("fa", session.getUtteranceSecondCode());
        assertEquals(1, session.getConfiguredRevision());
    }

    @Test
    public void swapsLanguageCodes() {
        assertArrayEquals(new String[]{"fi", "fa"}, WalkieTalkieLanguageSession.swappedCodes("fa", "fi"));
    }
}
