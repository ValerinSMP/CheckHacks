package me.branduzzo.checkHacks;

import org.junit.Test;

import java.util.Set;

import static org.junit.Assert.*;

public class ProbeEvidenceTest {

    @Test
    public void rejectsRepliesFromAnotherBatchOrWithoutMarker() {
        assertFalse(ProbeEvidence.matchesBatch("CHcurrent", new String[]{"F6", "", "", "CHold"}));
        assertFalse(ProbeEvidence.matchesBatch("CHcurrent", new String[]{"F6", "", ""}));
        assertFalse(ProbeEvidence.matchesBatch(null, new String[]{"F6", "", "", null}));
        assertTrue(ProbeEvidence.matchesBatch("CHcurrent", new String[]{"F6", "", "", "CHcurrent"}));
    }

    @Test
    public void souxzzsRepliesNeverConfirmTheWrongMods() {
        assertEquals(HackResult.PROTECTED, ProbeEvidence.classify(
                "key.xtoxray.toggle", "config.autofishplus.title", "⟦NO_AUTOFISH_PLUS⟧", Set.of("AutoFish+")));
        assertEquals(HackResult.PROTECTED, ProbeEvidence.classify(
                "⟦NO_AUTOFISH_PLUS⟧", "key.zergatul.freecam.toggle", "⟦NO_FREECAM_ZERGATUL⟧", Set.of("F6")));
    }

    @Test
    public void separatesAbsenceUnknownAndExplicitPositiveEvidence() {
        String key = "key.zergatul.freecam.toggle";
        String fallback = "⟦NO_FREECAM_ZERGATUL⟧";
        assertEquals(HackResult.NOT_DETECTED, ProbeEvidence.classify(key, key, fallback, Set.of("F6")));
        assertEquals(HackResult.NOT_DETECTED, ProbeEvidence.classify(fallback, key, fallback, Set.of("F6")));
        assertEquals(HackResult.PROTECTED, ProbeEvidence.classify(null, key, fallback, Set.of("F6")));
        assertEquals(HackResult.PROTECTED, ProbeEvidence.classify("F6", key, fallback, Set.of()));
        assertEquals(HackResult.PROTECTED, ProbeEvidence.classify("F4", key, fallback, Set.of("F6")));
        assertEquals(HackResult.DETECTED, ProbeEvidence.classify("F6", key, fallback, Set.of("F6")));
    }

    @Test
    public void requiresExplicitEnforcementAndPositiveConfirmation() {
        assertFalse(ProbeEvidence.canEnforce(false, true, HackResult.DETECTED));
        assertFalse(ProbeEvidence.canEnforce(true, false, HackResult.DETECTED));
        assertFalse(ProbeEvidence.canEnforce(true, true, HackResult.PROTECTED));
        assertFalse(ProbeEvidence.canEnforce(true, true, HackResult.SKIPPED));
        assertTrue(ProbeEvidence.canEnforce(true, true, HackResult.DETECTED));
    }
}
