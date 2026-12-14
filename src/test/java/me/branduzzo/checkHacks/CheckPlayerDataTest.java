package me.branduzzo.checkHacks;

import org.junit.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.Assert.*;

public class CheckPlayerDataTest {

    @Test
    public void lateReplyCannotConsumeRetryAtSameLocation() {
        CheckPlayerData scan = scan(true, false);
        scan.setProbeMarker("CHfirst");
        assertTrue(scan.claimProbe("CHfirst"));
        assertTrue(scan.retryTimedOutBatch());
        scan.setProbeMarker("CHretry");

        assertFalse(scan.claimResponse(reply("CHfirst")));
        assertTrue(scan.claimResponse(reply("CHretry")));
        assertFalse(scan.claimResponse(reply("CHretry")));
        assertFalse(scan.claimProbe("CHretry"));
        assertFalse(scan.retryTimedOutBatch());
        assertEquals(0, scan.getCurrentBatch());
    }

    @Test
    public void malformedReplyDoesNotConsumeTheOutstandingProbe() {
        CheckPlayerData scan = scan(true, false);
        scan.setProbeMarker("CHcurrent");
        assertFalse(scan.claimResponse(null));
        assertFalse(scan.claimResponse(new String[]{"F6", "", ""}));
        assertFalse(scan.claimResponse(new String[]{"F6", "", "", null}));
        assertTrue(scan.claimResponse(reply("CHcurrent")));
    }

    @Test
    public void confirmationDoesNotAcceptReplyFromInitialScan() {
        CheckPlayerData first = scan(true, false);
        CheckPlayerData confirmation = scan(false, true);
        first.setProbeMarker("CHfirst");
        confirmation.setProbeMarker("CHconfirm");
        assertFalse(confirmation.claimResponse(reply("CHfirst")));
        assertTrue(confirmation.claimResponse(reply("CHconfirm")));
        assertFalse(confirmation.retryTimedOutBatch());
    }

    @Test
    public void autofishInThirdBatchCanUseTheJoinRetry() {
        CheckPlayerData automatic = scan(true, false);
        automatic.incrementBatch();
        automatic.incrementBatch();
        automatic.setProbeMarker("CHautofish");
        assertTrue(automatic.claimProbe("CHautofish"));
        assertTrue(automatic.retryTimedOutBatch());
        assertEquals(2, automatic.getCurrentBatch());

        automatic.setProbeMarker("CHautofishretry");
        assertFalse(automatic.claimResponse(reply("CHautofish")));
        assertTrue(automatic.claimResponse(reply("CHautofishretry")));
        assertFalse(automatic.retryTimedOutBatch());
    }

    @Test
    public void retryBudgetIsSharedAcrossBatchesAndManualChecksAreExcluded() {
        CheckPlayerData automatic = scan(true, false);
        assertTrue(automatic.retryTimedOutBatch());
        automatic.incrementBatch();
        assertFalse(automatic.retryTimedOutBatch());
        assertFalse(scan(false, false).retryTimedOutBatch());
        assertFalse(scan(true, true).retryTimedOutBatch());
    }

    @Test
    public void diagnosticCountersResetBetweenAttempts() {
        CheckPlayerData scan = scan(true, false);
        scan.recordRejectedReply();
        scan.recordRejectedReply();
        assertEquals(2, scan.takeRejectedReplies());
        assertEquals(0, scan.takeRejectedReplies());
        scan.recordRejectedReply();
        assertEquals(1, scan.takeRejectedReplies());
    }

    @Test
    public void deferredEditorActionsOnlyRunForTheActiveMarker() {
        CheckPlayerData scan = scan(true, false);
        scan.setProbeMarker("CHfirst");
        assertTrue(scan.isProbeActive("CHfirst"));
        assertTrue(scan.claimResponse(reply("CHfirst")));
        assertFalse(scan.isProbeActive("CHfirst"));
        scan.setProbeMarker("CHretry");
        assertFalse(scan.isProbeActive("CHfirst"));
        assertTrue(scan.isProbeActive("CHretry"));
    }

    private static CheckPlayerData scan(boolean automatic, boolean confirmation) {
        return new CheckPlayerData(UUID.randomUUID(), null, List.of(), List.of(),
                automatic, "Auto-join check", confirmation);
    }

    private static String[] reply(String marker) {
        return new String[]{"F6", "", "", marker};
    }
}
