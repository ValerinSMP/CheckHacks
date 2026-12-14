package me.branduzzo.checkHacks;

import org.junit.Test;
import java.util.List;
import static org.junit.Assert.assertEquals;

public class ChannelHintsTest {

    @Test
    public void matchesAnnouncedClientAndUtilityNamespaces() {
        assertEquals(List.of("elytra-fly:hello", "wurst:register"),
                ChannelHints.matches(List.of("elytra-fly:hello", "WURST:register", "wurst:register")));
    }

    @Test
    public void ignoresMinimapsFairPlayAndMisleadingSubstrings() {
        assertEquals(List.of(), ChannelHints.matches(List.of(
                "xaerominimap:hello", "journeymap:hello", "legacyfreecam:hello",
                "fairplay-freecam:hello", "anti-xray:register", "other:wurst",
                "fabric:freecam", "minecraft:brand", "wurst:\nspoof")));
    }
}
