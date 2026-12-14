package me.branduzzo.checkHacks.managers;

import org.bukkit.plugin.Plugin;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.UUID;

final class KickHistory {

    private static final long INCIDENT_WINDOW = Duration.ofMinutes(10).toMillis();

    private KickHistory() {}

    static Incident classify(Long previousKick, long now) {
        if (previousKick == null) return Incident.FIRST;
        return now - previousKick < INCIDENT_WINDOW ? Incident.RETRY : Incident.REVIEW;
    }

    static Long latestKick(Plugin liteBans, UUID uuid, String reason)
            throws ReflectiveOperationException, SQLException {
        Class<?> type = Class.forName("litebans.api.Database", true, liteBans.getClass().getClassLoader());
        Object database = type.getMethod("get").invoke(null);
        try (PreparedStatement statement = (PreparedStatement) type.getMethod("prepareStatement", String.class)
                .invoke(database, "SELECT time FROM {kicks} WHERE uuid = ? AND reason = ? ORDER BY time DESC LIMIT 1")) {
            statement.setString(1, uuid.toString());
            statement.setString(2, reason);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next() ? rows.getLong(1) : null;
            }
        }
    }

    enum Incident { FIRST, RETRY, REVIEW }
}
