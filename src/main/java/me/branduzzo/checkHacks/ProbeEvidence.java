package me.branduzzo.checkHacks;

import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

public final class ProbeEvidence {

    private ProbeEvidence() {}

    public static String newMarker() {
        return "CH" + Long.toUnsignedString(ThreadLocalRandom.current().nextLong(1L << 40), 36);
    }

    public static boolean matchesBatch(String marker, String[] lines) {
        return marker != null && lines != null && lines.length == 4 && marker.equals(lines[3]);
    }

    public static HackResult classify(String response, String key, String fallback, Set<String> positives) {
        if (response == null || response.isBlank()) return HackResult.PROTECTED;
        if (fallback.equals(response) || key.equals(response)) return HackResult.NOT_DETECTED;
        if (response.startsWith("⟦") || response.startsWith("key.")) return HackResult.PROTECTED;
        return positives.contains(response) ? HackResult.DETECTED : HackResult.PROTECTED;
    }

    public static boolean canEnforce(boolean enabled, boolean confirmation, HackResult result) {
        return enabled && confirmation && result == HackResult.DETECTED;
    }
}
