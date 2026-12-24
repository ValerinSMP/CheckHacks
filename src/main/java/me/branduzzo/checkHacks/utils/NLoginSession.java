package me.branduzzo.checkHacks.utils;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

public final class NLoginSession {
    private NLoginSession() {}

    public static boolean isAuthenticated(Player player) {
        if (player == null || !player.isOnline() || Bukkit.getPlayer(player.getUniqueId()) != player) return false;
        Plugin login = Bukkit.getPluginManager().getPlugin("nLogin");
        if (login == null || !login.isEnabled()) return false;
        try {
            Class<?> type = login.getClass().getClassLoader().loadClass("com.nickuc.login.api.nLoginAPI");
            Object api = type.getMethod("getApi").invoke(null);
            return Boolean.TRUE.equals(type.getMethod("isAvailable").invoke(api))
                    && Boolean.TRUE.equals(type.getMethod("isAuthenticated", String.class).invoke(api, player.getName()));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            return false;
        }
    }
}
