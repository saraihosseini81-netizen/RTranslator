package nie.translator.rtranslator.voice_translation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class UtteranceTimingCoordinatorTest {
    @Test
    public void newerUtteranceRejectsStaleAsrDoneAgainstActiveOnlyStages() {
        UtteranceTimingCoordinator coordinator = new UtteranceTimingCoordinator();
        UtteranceTimingCoordinator.Trace first = coordinator.beginVoiceStart();
        coordinator.markVoiceEnd(first.id);
        UtteranceTimingCoordinator.Trace second = coordinator.beginVoiceStart();
        assertNotEquals(first.id, second.id);
        assertEquals(second.id, coordinator.activeUtteranceId());
        // ASR_DONE is allowed on retained first id so late callbacks still correlate.
        assertTrue(coordinator.mark(first.id, UtteranceTimingCoordinator.Stage.ASR_DONE, 10));
        assertTrue(coordinator.mark(second.id, UtteranceTimingCoordinator.Stage.ASR_DONE, 11));
    }

    @Test
    public void unknownIdIsIgnored() {
        UtteranceTimingCoordinator coordinator = new UtteranceTimingCoordinator();
        coordinator.beginVoiceStart();
        assertFalse(coordinator.mark("missing-id", UtteranceTimingCoordinator.Stage.VOICE_END));
    }

    @Test
    public void resultBindingResolvesPlaybackCorrelation() {
        UtteranceTimingCoordinator coordinator = new UtteranceTimingCoordinator();
        UtteranceTimingCoordinator.Trace trace = coordinator.beginVoiceStart();
        coordinator.bindResultId(trace.id, 42L);
        assertEquals(trace.id, coordinator.utteranceIdForResult(42L));
        assertTrue(coordinator.mark(trace.id, UtteranceTimingCoordinator.Stage.PLAYBACK_START));
        coordinator.unbindResultId(42L);
        assertNull(coordinator.utteranceIdForResult(42L));
        assertNotNull(trace.id);
    }
}
