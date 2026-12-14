package me.branduzzo.checkHacks;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class ChannelHints {

    private static final Set<String> NAMES = Set.of(
            "wurst", "wurstclient", "meteor", "meteorclient", "meteorplus", "meteorist",
            "liquidbounce", "thunderhack", "thunderhackrecode", "thunderhackreborn",
            "bleachhack", "aoba", "aobaclient", "shoreline", "rusherhack", "aristois",
            "cheatutils", "catlean", "futureclient", "impactclient", "tweakeroo",
            "freecam", "easyfreecam", "zergatulfreecam", "xray", "advancedxray",
            "xtoxray", "xrayorevision", "autofish", "autofishplus", "xplusautofish",
            "autoclicker", "autoclick", "autofly", "elytrafly", "elytraflight",
            "elytraautofly", "elytraboost");

    private ChannelHints() {}

    public static List<String> matches(Collection<String> channels) {
        return channels.stream().map(channel -> channel.toLowerCase(Locale.ROOT))
                .filter(channel -> channel.matches("[a-z0-9_.-]{1,64}:[a-z0-9/_.-]{1,96}"))
                .filter(channel -> NAMES.contains(channel.substring(0, channel.indexOf(':'))
                        .replace("-", "").replace("_", "")))
                .distinct().sorted().limit(5).toList();
    }
}
