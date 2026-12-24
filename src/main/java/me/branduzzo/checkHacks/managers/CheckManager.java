package me.branduzzo.checkHacks.managers;

import me.branduzzo.checkHacks.AlertMode;
import me.branduzzo.checkHacks.ChannelHints;
import me.branduzzo.checkHacks.CheckHacksPlugin;
import me.branduzzo.checkHacks.CheckPlayerData;
import me.branduzzo.checkHacks.HackDefinition;
import me.branduzzo.checkHacks.HackResult;
import me.branduzzo.checkHacks.ProbeEvidence;
import com.github.retrooper.packetevents.util.Vector3i;
import me.branduzzo.checkHacks.utils.FoliaScheduler;
import me.branduzzo.checkHacks.utils.NLoginSession;
import me.branduzzo.checkHacks.utils.PacketSignProbe;
import me.branduzzo.checkHacks.utils.WebhookUtil;
import me.branduzzo.checkHacks.utils.WrappedTask;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class CheckManager {

    private static final int LINES_PER_SIGN = 3;
    private static final MiniMessage MM = MiniMessage.miniMessage();
    private static final List<String> DEFAULT_BEDROCK_PREFIXES = List.of(".", "*");

    private static volatile boolean geyserResolved;
    private static volatile boolean geyserAvailable;
    private static volatile boolean floodgateResolved;
    private static volatile boolean floodgateAvailable;

    private final CheckHacksPlugin plugin;
    private final Map<UUID, CheckPlayerData> activeChecks = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastAutoCheck = new ConcurrentHashMap<>();
    private final Map<String, Long> lastDiscordAlert = new ConcurrentHashMap<>();

    public CheckManager(CheckHacksPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean isChecking(UUID uuid) { return activeChecks.containsKey(uuid); }

    public boolean canAutoCheck(UUID uuid) {
        long cooldownMs = plugin.getConfigManager().getFlagCooldownHours() * 3_600_000L;
        return System.currentTimeMillis() - lastAutoCheck.getOrDefault(uuid, 0L) >= cooldownMs;
    }

    public void startCheck(Player target, Player initiator,
                           List<HackDefinition> hacks, boolean autoCheck, String reason) {
        if (target.hasPermission("checkhacks.bypass") || hacks == null || hacks.isEmpty()) return;
        if (!NLoginSession.isAuthenticated(target)) {
            if (initiator != null) initiator.sendMessage("La sesión del jugador aún no está autenticada.");
            return;
        }
        UUID uuid = target.getUniqueId();

        if (activeChecks.containsKey(uuid) || plugin.getLangCheckManager().isChecking(uuid)) {
            if (initiator != null) {
                initiator.sendMessage(plugin.getMessageManager().get("already-checking",
                        Map.of("player", target.getName())));
            }
            return;
        }

        if (isBedrockPlayer(target)) {
            Component msg = plugin.getMessageManager().get("bedrock-skip",
                    Map.of("player", target.getName()));
            if (initiator != null) initiator.sendMessage(msg);
            else plugin.getMessageManager().broadcastAlerts(msg, false);
            return;
        }

        if (autoCheck && reason != null && reason.startsWith("Anticheat")) {
            lastAutoCheck.put(uuid, System.currentTimeMillis());
        }

        List<HackDefinition> probe = new ArrayList<>(hacks);
        List<List<HackDefinition>> batches = buildBatches(probe);
        CheckPlayerData data = new CheckPlayerData(uuid,
                initiator != null ? initiator.getUniqueId() : null,
                new ArrayList<>(hacks), batches, autoCheck, reason, false);
        if (activeChecks.putIfAbsent(uuid, data) != null) return;

        if (initiator != null) {
            initiator.sendMessage(plugin.getMessageManager().get("check-started",
                    Map.of("player", target.getName())));
        }

        if (batches.isEmpty()) {
            finishCheck(uuid);
            return;
        }

        FoliaScheduler.runAtEntity(plugin, target, () -> processBatch(target, data));
    }

    private List<List<HackDefinition>> buildBatches(List<HackDefinition> hacks) {
        List<List<HackDefinition>> batches = new ArrayList<>();
        for (int i = 0; i < hacks.size(); i += LINES_PER_SIGN) {
            batches.add(new ArrayList<>(hacks.subList(i, Math.min(i + LINES_PER_SIGN, hacks.size()))));
        }
        return batches;
    }

    private void processBatch(Player target, CheckPlayerData data) {
        UUID uuid = target.getUniqueId();
        if (activeChecks.get(uuid) != data || !target.isOnline()) return;
        String marker = ProbeEvidence.newMarker();
        List<HackDefinition> batch = data.getCurrentBatchHacks();

        Location signLoc = PacketSignProbe.findProbeLocation(target);
        List<Component> lines = new ArrayList<>(4);
        for (int i = 0; i < LINES_PER_SIGN; i++) {
            lines.add(i < batch.size() ? batch.get(i).getComponent() : Component.empty());
        }
        lines.add(Component.text(marker));

        data.setSignLocation(signLoc);
        data.setProbeMarker(marker);
        PacketSignProbe.place(target, signLoc, lines);
        FoliaScheduler.runAtEntityLater(plugin, target, () -> {
            if (activeChecks.get(uuid) != data || !data.isProbeActive(marker)
                    || !target.isOnline() || !signLoc.getWorld().equals(target.getWorld())) return;
            PacketSignProbe.openEditor(target, signLoc);
            // Close in the same server tick to reduce visible editor flashes.
            PacketSignProbe.close(target);
        }, 1L);

        WrappedTask timeout = FoliaScheduler.runAtEntityLater(plugin, target, () -> {
            CheckPlayerData current = activeChecks.get(uuid);
            if (current != data || !current.claimProbe(marker)) return;
            PacketSignProbe.restore(target, signLoc);
            current.setSignLocation(null);
            boolean retry = "Auto-join check".equals(current.getReason()) && current.retryTimedOutBatch();
            int rejected = current.takeRejectedReplies();
            if (plugin.getConfigManager().isProbeDiagnosticsEnabled()) {
                plugin.getLogger().info("Probe timeout player=" + target.getName()
                        + " batch=" + (current.getCurrentBatch() + 1)
                        + " rejectedReplies=" + rejected + " retry=" + retry
                        + " mods=" + batch.stream().map(HackDefinition::getId).toList());
            }
            if (retry) {
                FoliaScheduler.runAtEntityLater(plugin, target, () -> processBatch(target, current), 40L);
                return;
            }
            current.markProbeTimeout();
            for (HackDefinition hack : batch) current.getResults().put(hack.getId(), HackResult.PROTECTED);
            current.incrementBatch();
            scheduleNextOrFinish(uuid);
        }, Math.max(3L, plugin.getConfigManager().getTimeoutTicks()));

        data.setSignTimeoutTask(timeout);
    }

    public boolean acceptSignUpdate(Player target, Vector3i position, String[] lines) {
        return acceptSignUpdate(target, position.getX(), position.getY(), position.getZ(), lines);
    }

    public boolean acceptSignUpdate(Player target, int x, int y, int z, String[] lines) {
        CheckPlayerData data = activeChecks.get(target.getUniqueId());
        if (data == null) return false;
        Location loc = data.getSignLocation();
        if (loc == null) return false;
        if (loc.getBlockX() != x || loc.getBlockY() != y || loc.getBlockZ() != z) return false;
        if (!data.claimResponse(lines)) {
            data.recordRejectedReply();
            return false;
        }
        FoliaScheduler.runAtEntity(plugin, target, () -> handlePacketResponse(target, data, lines));
        return true;
    }

    private void handlePacketResponse(Player target, CheckPlayerData data, String[] lines) {
        UUID uuid = target.getUniqueId();
        if (activeChecks.get(uuid) != data) return;

        if (data.getSignTimeoutTask() != null) data.getSignTimeoutTask().cancel();
        Location loc = data.getSignLocation();
        if (loc != null) PacketSignProbe.restore(target, loc);
        data.setSignLocation(null);

        List<HackDefinition> batch = data.getCurrentBatchHacks();

        StringBuilder log = new StringBuilder("[CheckHacks] Batch ").append(data.getCurrentBatch())
                .append(" from ").append(target.getName());
        for (int i = 0; i < batch.size(); i++) {
            HackDefinition hack = batch.get(i);
            String response = lines[i];
            HackResult result = ProbeEvidence.classify(response, hack.getKey(), hack.getFallback(),
                    hack.getPositiveResponses());
            data.getResults().put(hack.getId(), result);
            log.append(' ').append(hack.getDisplayName()).append('=').append(result);
        }
        int rejected = data.takeRejectedReplies();
        if (plugin.getConfigManager().isProbeDiagnosticsEnabled()) {
            log.append(" rejectedReplies=").append(rejected);
            plugin.getLogger().info(log.toString());
        }

        data.incrementBatch();
        scheduleNextOrFinish(uuid);
    }

    private void scheduleNextOrFinish(UUID uuid) {
        CheckPlayerData data = activeChecks.get(uuid);
        if (data == null) return;
        if (data.hasMoreBatches()) {
            Player target = Bukkit.getPlayer(uuid);
            long delay = plugin.getConfigManager().getBetweenSignTicks();
            Runnable next = () -> {
                Player online = Bukkit.getPlayer(uuid);
                if (online != null && online.isOnline()) processBatch(online, data);
                else finishCheck(uuid);
            };
            if (target != null) FoliaScheduler.runAtEntityLater(plugin, target, next, Math.max(1L, delay));
            else FoliaScheduler.runGlobalLater(plugin, next, Math.max(1L, delay));
        } else {
            finishCheck(uuid);
        }
    }

    private void finishCheck(UUID uuid) {
        CheckPlayerData data = activeChecks.remove(uuid);
        if (data == null) return;

        Player targetPlayer = Bukkit.getPlayer(uuid);
        if (!NLoginSession.isAuthenticated(targetPlayer)) return;
        String targetName = targetPlayer != null ? targetPlayer.getName() : uuid.toString();
        String targetUUID = uuid.toString();
        String checkerName = data.getInitiatorUUID() != null
                ? Optional.ofNullable(Bukkit.getPlayer(data.getInitiatorUUID()))
                .map(Player::getName).orElse("Console")
                : (data.isAutoCheck() ? "AutoCheck" : "Console");

        List<HackDefinition> allHacks = data.getAllHacks();
        Map<String, HackResult> results = data.getResults();
        boolean anyDetected = false;
        boolean anyProtected = false;

        Component header = plugin.getMessageManager().get("check-complete", Map.of("player", targetName));
        plugin.getMessageManager().broadcastAlerts(header, false);
        notifyInitiator(data, header, false);

        for (HackDefinition hack : allHacks) {
            HackResult result = results.getOrDefault(hack.getId(), HackResult.SKIPPED);
            if (result == HackResult.DETECTED) anyDetected = true;
            if (result == HackResult.PROTECTED || result == HackResult.SKIPPED) anyProtected = true;

            String color = switch (result) {
                case DETECTED -> "<red>";
                case NOT_DETECTED -> "<green>";
                case PROTECTED -> "<yellow>";
                case SKIPPED -> "<gray>";
            };
            Component line = MM.deserialize(plugin.getConfigManager().getPrefix()
                    + "  <white>" + hack.getDisplayName() + ": " + color + result.name());
            boolean flagged = result == HackResult.DETECTED || result == HackResult.PROTECTED;
            plugin.getMessageManager().broadcastAlerts(line, flagged);
            notifyInitiator(data, line, flagged);
        }

        List<Object[]> dbRows = new ArrayList<>(allHacks.size());
        for (HackDefinition hack : allHacks) {
            dbRows.add(new Object[]{hack.getId(), hack.getDisplayName(),
                    results.getOrDefault(hack.getId(), HackResult.SKIPPED).name()});
        }
        List<Object[]> rows = List.copyOf(dbRows);
        boolean detectedFlag = anyDetected;
        String reason = data.getReason();
        FoliaScheduler.runAsync(plugin, () -> plugin.getDatabaseManager()
                .saveScanWithResults("hack", targetName, targetUUID, checkerName, reason, detectedFlag, rows));

        ConfigManager cfg = plugin.getConfigManager();

        if (cfg.isDoubleCheckEnabled() && !data.isConfirmScan() && anyDetected) {
            List<HackDefinition> flagged = new ArrayList<>();
            for (HackDefinition hack : allHacks) {
                HackResult result = results.getOrDefault(hack.getId(), HackResult.SKIPPED);
                if (result == HackResult.DETECTED) flagged.add(hack);
            }
            if (!flagged.isEmpty()) {
                Player online = Bukkit.getPlayer(uuid);
                if (online != null && online.isOnline() && startConfirmScan(online, data, flagged)) return;
            }
        }

        applyModeration(data, targetPlayer, targetName, anyDetected || anyProtected);
    }

    private boolean startConfirmScan(Player target, CheckPlayerData original, List<HackDefinition> flagged) {
        if (flagged.isEmpty()) return false;

        List<List<HackDefinition>> batches = buildBatches(flagged);
        if (batches.isEmpty()) return false;

        CheckPlayerData data = new CheckPlayerData(target.getUniqueId(),
                original.getInitiatorUUID(), new ArrayList<>(flagged), batches,
                false, original.getReason(), true);
        if (activeChecks.putIfAbsent(target.getUniqueId(), data) != null) return false;

        Component msg = plugin.getMessageManager().get("doublecheck", Map.of("player", target.getName()));
        plugin.getMessageManager().broadcastAlerts(msg, false);
        notifyInitiator(data, msg, false);

        FoliaScheduler.runAtEntity(plugin, target, () -> processBatch(target, data));
        return true;
    }

    private void applyModeration(CheckPlayerData data, Player target, String name, boolean needsReview) {
        ConfigManager cfg = plugin.getConfigManager();
        UUID uuid = data.getTargetUUID();
        HackDefinition selected = null;
        for (HackDefinition hack : data.getAllHacks()) {
            String label = cfg.kickLabel(hack.getId());
            if (!ProbeEvidence.canEnforce(!label.isBlank(), data.isConfirmScan(),
                    data.getResults().get(hack.getId()))) continue;
            if (selected == null) selected = hack;
            if (!cfg.banDuration(hack.getId()).isBlank()) {
                selected = hack;
                break;
            }
        }
        if (selected != null) {
            kickConfirmedMod(uuid, target, name, selected.getId(), cfg.kickLabel(selected.getId()));
            return;
        }
        if (data.isConfirmScan()) {
            String confirmed = data.getAllHacks().stream()
                    .filter(hack -> data.getResults().get(hack.getId()) == HackResult.DETECTED)
                    .map(HackDefinition::getDisplayName).distinct()
                    .collect(java.util.stream.Collectors.joining(", "));
            if (!confirmed.isEmpty()) {
                notifyDiscord(uuid, name, confirmed, "Firma confirmada en ambas pasadas", KickHistory.Action.NONE);
                return;
            }
        }
        if (cfg.isDiscordInconclusiveEnabled() && (needsReview || data.isConfirmScan())) {
            String detail = data.hadProbeTimeout()
                    ? "Una tanda no recibió respuesta a tiempo."
                    : "La respuesta de la prueba no se pudo validar.";
            notifyDiscord(uuid, name, "", detail + " No se confirmó ningún mod.", KickHistory.Action.NONE);
        }
    }

    public void reportChannelHints(Player player) {
        ConfigManager cfg = plugin.getConfigManager();
        if (!cfg.isDiscordEnabled() || !cfg.isDiscordUnsanctionedEnabled()
                || player.hasPermission("checkhacks.bypass") || isBedrockPlayer(player)) return;
        List<String> channels = ChannelHints.matches(player.getListeningPluginChannels());
        if (channels.isEmpty() || !reserveDiscordAlert(player.getUniqueId(), "channel")) return;
        String body = "## ℹ️ Coincidencia de nombre en canal\n"
                + "👤 **Jugador** " + player.getName() + "\n"
                + "🏰 **Servidor** " + cfg.getDiscordServerName() + "\n"
                + "📡 **Canales anunciados** `" + String.join("`, `", channels) + "`\n"
                + "⏳ **Resultado** Coincidencia de nombre. No confirma el mod ni su uso.\n"
                + "🛡️ **Acción** Sin sanción";
        WebhookUtil.sendRaw(cfg.getWebhookUrl(), 0x7289da, body, true);
    }

    private boolean reserveDiscordAlert(UUID uuid, String kind) {
        long now = System.currentTimeMillis();
        long cooldown = plugin.getConfigManager().getDiscordCooldownSeconds() * 1000L;
        lastDiscordAlert.entrySet().removeIf(entry -> now - entry.getValue() >= cooldown);
        return lastDiscordAlert.putIfAbsent(uuid + ":" + kind, now) == null;
    }

    private void notifyDiscord(UUID uuid, String player, String mod, String result, KickHistory.Action action) {
        ConfigManager cfg = plugin.getConfigManager();
        boolean sanctioned = action != KickHistory.Action.NONE;
        if (!cfg.isDiscordEnabled() || (!sanctioned && !cfg.isDiscordUnsanctionedEnabled())) return;
        boolean confirmed = !mod.isEmpty();
        if (!reserveDiscordAlert(uuid, sanctioned ? action.name() + ":" + mod : (confirmed ? "confirmed" : "inconclusive"))) return;
        String title = action == KickHistory.Action.BAN ? "🔨 Reincidencia confirmada" :
                (sanctioned ? "🚫 Mod no permitido" : (confirmed ? "🔎 Firma de mod detectada" : "⚠️ Comprobación inconclusa"));
        String body = "👤 **Jugador** " + player + "\n"
                + "🏰 **Servidor** " + cfg.getDiscordServerName() + "\n"
                + (confirmed ? "🧩 **Firma de** " + mod + "\n" : "")
                + (confirmed ? "✅ **Verificación** " : "⏳ **Resultado** ") + result + "\n"
                + switch (action) {
                    case BAN -> "🔨 **Acción** Baneo enviado a LiteBans";
                    case KICK -> "🔨 **Acción** Expulsión enviada a LiteBans";
                    case NONE -> "🛡️ **Acción** Sin sanción";
                };
        WebhookUtil.sendRaw(cfg.getWebhookUrl(), sanctioned ? 0xe05252 : 0xe2a740, "## " + title + "\n" + body, true);
    }

    private void kickConfirmedMod(UUID uuid, Player target, String name, String modId, String label) {
        var liteBans = Bukkit.getPluginManager().getPlugin("LiteBans");
        if (liteBans == null || !liteBans.isEnabled()) {
            plugin.getLogger().warning("Mod kick skipped: LiteBans is unavailable");
            return;
        }
        // The warning reference binds escalation to the exact signature across lobbies.
        String previousReason = "Este mod no se acepta en ValerinSMP. Mod: " + label
                + ". Desactívalo y vuelve a entrar.";
        String duration = plugin.getConfigManager().banDuration(modId);
        boolean banEligible = !duration.isBlank();
        String appeal = "\nSi crees que es un error, abre un ticket en discord.gg/valerinsmp.";
        String durationText = duration.endsWith("d") ? duration.substring(0, duration.length() - 1) + " días" : duration;
        String warning = banEligible ? "\nUna nueva detección confirmada de este mod después de 10 minutos resultará en un baneo de " + durationText + "." : "";
        String reason = "Este mod no se acepta en ValerinSMP.\nMod: " + label
                + "\n\nDesactívalo y vuelve a entrar." + warning + appeal
                + (banEligible ? "\nReferencia: auth:" + modId : "");
        String previousMeteorReason = "Estás usando Meteor Client, que no aceptamos en ValerinSMP. "
                + "Desactívalo y vuelve a entrar. Si volvemos a confirmarlo, el staff revisará un posible ban.";
        FoliaScheduler.runAsync(plugin, () -> {
            KickHistory.Incident incident;
            try {
                Long previous = KickHistory.latestKick(liteBans, uuid, reason);
                // Only a kick containing the explicit ban warning qualifies as a previous incident for a ban.
                if (!banEligible) {
                    Long oldPolicy = KickHistory.latestKick(liteBans, uuid, previousReason);
                    if (oldPolicy != null && (previous == null || oldPolicy > previous)) previous = oldPolicy;
                    if (label.equals("Meteor Client")) {
                        Long legacy = KickHistory.latestKick(liteBans, uuid, previousMeteorReason);
                        if (legacy != null && (previous == null || legacy > previous)) previous = legacy;
                    }
                }
                incident = KickHistory.classify(previous, System.currentTimeMillis());
            } catch (ReflectiveOperationException | java.sql.SQLException | RuntimeException error) {
                plugin.getLogger().warning("Mod kick skipped: could not verify LiteBans history ("
                        + error.getClass().getSimpleName() + ")");
                return;
            }
            FoliaScheduler.runGlobal(plugin, () -> {
                if (!label.equals(plugin.getConfigManager().kickLabel(modId))
                        || !duration.equals(plugin.getConfigManager().banDuration(modId))
                        || !NLoginSession.isAuthenticated(target) || Bukkit.getPlayer(uuid) != target
                        || !target.isOnline() || target.hasPermission("checkhacks.bypass")) return;
                KickHistory.Action action = KickHistory.action(incident, banEligible);
                String command = action == KickHistory.Action.BAN
                        ? "litebans:tempban -s " + name + " " + duration
                            + " Reincidencia confirmada: " + label + ". Apela en discord.gg/valerinsmp."
                        : "litebans:kick -s " + name + " " + reason;
                if (!Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command)) return;
                plugin.getLogger().info("Mod " + action + " requested mod=" + label + " player=" + name + " incident=" + incident);
                if (incident != KickHistory.Incident.RETRY) {
                    String result = action == KickHistory.Action.BAN
                            ? "Mismo mod confirmado tras otro incidente. Duración: " + duration
                            : (incident == KickHistory.Incident.REVIEW
                                ? "Mismo mod tras otro incidente. Nueva expulsión"
                                : "Firma confirmada en ambas pasadas. Primer aviso");
                    notifyDiscord(uuid, name, label, result, action);
                }
            });
        });
    }

    private void notifyInitiator(CheckPlayerData data, Component msg, boolean flagged) {
        if (data.getInitiatorUUID() == null) return;
        Player initiator = Bukkit.getPlayer(data.getInitiatorUUID());
        if (initiator == null || !initiator.isOnline()) return;
        boolean permission = initiator.hasPermission("checkhacks.alerts");
        if (!permission) {
            initiator.sendMessage(msg);
            return;
        }
        AlertMode mode = plugin.getAlertMode(initiator.getUniqueId());
        if (mode == AlertMode.OFF) {
            initiator.sendMessage(msg);
            return;
        }
        if (mode == AlertMode.ONLY_DETECTED && !flagged) return;
    }

    private void restoreCurrentSign(CheckPlayerData data) {
        Location loc = data.getSignLocation();
        if (loc == null) return;
        Player player = Bukkit.getPlayer(data.getTargetUUID());
        if (player != null && player.isOnline()) PacketSignProbe.restore(player, loc);
        data.setSignLocation(null);
        data.setProbeMarker(null);
    }

    public void forget(UUID uuid) {
        lastAutoCheck.remove(uuid);
        CheckPlayerData data = activeChecks.remove(uuid);
        if (data == null) return;
        if (data.getSignTimeoutTask() != null) data.getSignTimeoutTask().cancel();
        restoreCurrentSign(data);
    }

    public void cleanup() {
        for (CheckPlayerData data : activeChecks.values()) {
            if (data.getSignTimeoutTask() != null) data.getSignTimeoutTask().cancel();
            restoreCurrentSign(data);
        }
        activeChecks.clear();
        lastAutoCheck.clear();
    }

    private boolean isBedrockPlayer(Player target) {
        ConfigManager cfg = plugin.getConfigManager();
        if (cfg.isBedrockEnabled()) {
            String name = target.getName();
            for (String prefix : cfg.getBedrockPrefixes().isEmpty()
                    ? DEFAULT_BEDROCK_PREFIXES : cfg.getBedrockPrefixes()) {
                String trimmed = prefix.trim();
                if (!trimmed.isEmpty() && name.startsWith(trimmed)) return true;
            }
        }
        return isGeyserPlayer(target.getUniqueId()) || isFloodgatePlayer(target.getUniqueId());
    }

    private static boolean isGeyserPlayer(UUID uuid) {
        if (!geyserResolved) {
            geyserResolved = true;
            try {
                Class.forName("org.geysermc.geyser.api.GeyserApi").getMethod("api").invoke(null);
                geyserAvailable = true;
            } catch (Throwable t) {
                geyserAvailable = false;
            }
        }
        if (!geyserAvailable) return false;
        try {
            Class<?> type = Class.forName("org.geysermc.geyser.api.GeyserApi");
            Object api = type.getMethod("api").invoke(null);
            return (Boolean) type.getMethod("isBedrockPlayer", UUID.class).invoke(api, uuid);
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean isFloodgatePlayer(UUID uuid) {
        if (!floodgateResolved) {
            floodgateResolved = true;
            try {
                Class.forName("org.geysermc.floodgate.api.FloodgateApi")
                        .getMethod("getInstance").invoke(null);
                floodgateAvailable = true;
            } catch (Throwable t) {
                floodgateAvailable = false;
            }
        }
        if (!floodgateAvailable) return false;
        try {
            Class<?> type = Class.forName("org.geysermc.floodgate.api.FloodgateApi");
            Object api = type.getMethod("getInstance").invoke(null);
            return (Boolean) type.getMethod("isFloodgatePlayer", UUID.class).invoke(api, uuid);
        } catch (Throwable t) {
            return false;
        }
    }
}
