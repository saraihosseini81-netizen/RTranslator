package nie.translator.rtranslator.voice_translation;

import org.junit.Test;
import static org.junit.Assert.*;

public class SpeechQueueTest {
    @Test public void switchesLanguagesInOrderAndRejectsOldCallbacks() {
        SpeechQueue<String> queue = new SpeechQueue<>();
        queue.add("fa"); queue.add("fi");
        assertEquals("fa", queue.start());
        long first = queue.token();
        assertNull(queue.start());
        assertEquals("fa", queue.complete(first));
        assertEquals("fi", queue.start());
        assertNull(queue.complete(first));
        assertEquals("fi", queue.complete(queue.token()));
    }

    @Test public void pauseRequeuesAndStopRejectsStaleCompletion() {
        SpeechQueue<String> queue = new SpeechQueue<>();
        queue.add("fa"); queue.add("en");
        assertEquals("fa", queue.start());
        long original = queue.token();
        assertEquals("fa", queue.pause());
        assertNull(queue.complete(original));
        assertNull(queue.start());
        queue.resume();
        assertEquals("fa", queue.start());
        long resumed = queue.token();
        assertEquals("fa", queue.stop());
        assertNull(queue.complete(resumed));
        assertNull(queue.start());
    }

    @Test public void failedItemCanBeCompletedWithoutLosingNextItem() {
        SpeechQueue<String> queue = new SpeechQueue<>();
        queue.add("fa"); queue.add("fi");
        assertEquals("fa", queue.start());
        assertEquals("fa", queue.complete(queue.token()));
        assertEquals("fi", queue.start());
        assertEquals("fi", queue.complete(queue.token()));
    }

    @Test public void cancelBetweenItemsClearsPendingAndRejectsStaleCallback() {
        SpeechQueue<String> queue = new SpeechQueue<>();
        queue.add("fa"); queue.add("fi");
        assertEquals("fa", queue.start());
        long first = queue.token();
        assertEquals("fa", queue.complete(first));
        assertFalse(queue.isEmpty());
        assertNull(queue.stop());
        assertTrue(queue.isEmpty());
        assertNull(queue.complete(first));
        assertNull(queue.start());
    }
}
