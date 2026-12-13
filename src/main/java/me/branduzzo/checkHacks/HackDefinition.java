package me.branduzzo.checkHacks;

import net.kyori.adventure.text.Component;

import java.util.Locale;
import java.util.Set;

public class HackDefinition {

    private final String id;
    private final String displayName;
    private final String key;
    private final DetectionMode mode;
    private final String fallback;
    private final Set<String> positiveResponses;
    private volatile Component component;

    public HackDefinition(String id, String displayName, String key, DetectionMode mode, Set<String> positiveResponses) {
        this.id            = id;
        this.displayName   = displayName;
        this.key           = key;
        this.mode          = mode;
        this.fallback      = "\u27e6NO_" + id.toUpperCase(Locale.ROOT).replace("-", "_") + "\u27e7";
        this.positiveResponses = Set.copyOf(positiveResponses);
    }

    public String getId()           { return id; }
    public String getDisplayName()  { return displayName; }
    public String getKey()          { return key; }
    public DetectionMode getMode()  { return mode; }
    public String getFallback()     { return fallback; }
    public Set<String> getPositiveResponses() { return positiveResponses; }

    public Component getComponent() {
        Component cached = component;
        if (cached != null) return cached;
        cached = switch (mode) {
            case KEYBIND -> Component.keybind(key);
            default -> Component.translatable(key, fallback);
        };
        component = cached;
        return cached;
    }
}
