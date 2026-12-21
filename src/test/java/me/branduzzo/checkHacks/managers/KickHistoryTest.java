package me.branduzzo.checkHacks.managers;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class KickHistoryTest {

    @Test
    public void firstKickRequiresAnExactMatchingHistoryEntry() {
        assertEquals(KickHistory.Incident.FIRST, KickHistory.classify(null, 900_000));
    }

    @Test
    public void liteBansStoresMultilineKickReasonsAsSingleSpacedText() {
        assertEquals("Mod: Meteor Client Desactívalo.", KickHistory.storedReason("Mod: Meteor Client\n\nDesactívalo."));
    }

    @Test
    public void onlyRepeatIncidentsOfExplicitlyEligibleModsCanEscalate() {
        assertEquals(KickHistory.Action.KICK, KickHistory.action(KickHistory.Incident.FIRST, true));
        assertEquals(KickHistory.Action.KICK, KickHistory.action(KickHistory.Incident.RETRY, true));
        assertEquals(KickHistory.Action.BAN, KickHistory.action(KickHistory.Incident.REVIEW, true));
        assertEquals(KickHistory.Action.KICK, KickHistory.action(KickHistory.Incident.REVIEW, false));
    }

    @Test
    public void retriesShareAWindowAndLaterIncidentsRequireReview() {
        assertEquals(KickHistory.Incident.RETRY, KickHistory.classify(100_000L, 699_999));
        assertEquals(KickHistory.Incident.REVIEW, KickHistory.classify(100_000L, 700_000));
    }
}
