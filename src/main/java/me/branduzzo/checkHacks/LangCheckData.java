package me.branduzzo.checkHacks;

import me.branduzzo.checkHacks.utils.WrappedTask;
import org.bukkit.Location;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

public class LangCheckData {

    private final UUID targetUUID;
    private final UUID initiatorUUID;
    private final Map<String, String> languages;

    private volatile Location signLocation;
    private final AtomicReference<String> activeMarker = new AtomicReference<>();
    private WrappedTask timeoutTask;

    public LangCheckData(UUID targetUUID, UUID initiatorUUID, Map<String, String> languages) {
        this.targetUUID    = targetUUID;
        this.initiatorUUID = initiatorUUID;
        this.languages     = languages;
    }

    public UUID getTargetUUID()                { return targetUUID; }
    public UUID getInitiatorUUID()             { return initiatorUUID; }
    public Map<String, String> getLanguages()  { return languages; }
    public Location getSignLocation()          { return signLocation; }
    public void setSignLocation(Location l)    { this.signLocation = l; }
    public void setProbeMarker(String marker) { activeMarker.set(marker); }
    public boolean claimProbe(String marker) {
        String current = activeMarker.get();
        return current != null && current.equals(marker) && activeMarker.compareAndSet(current, null);
    }

    public boolean claimResponse(String[] lines) {
        String current = activeMarker.get();
        return ProbeEvidence.matchesBatch(current, lines) && activeMarker.compareAndSet(current, null);
    }
    public WrappedTask getTimeoutTask()         { return timeoutTask; }
    public void setTimeoutTask(WrappedTask t)   { this.timeoutTask = t; }
}