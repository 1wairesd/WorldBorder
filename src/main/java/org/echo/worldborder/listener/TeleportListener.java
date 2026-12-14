package org.echo.worldborder.listener;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.vehicle.VehicleMoveEvent;
import org.echo.worldborder.Main;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class TeleportListener implements Listener {

    private final Main plugin;

    // Cooldown чтобы не спамить сообщением когда игрок упирается в границу
    private final Map<UUID, Long> messageCooldown = new HashMap<>();
    private static final long COOLDOWN_MS = 1000;

    public TeleportListener(Main plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onPlayerTeleport(PlayerTeleportEvent event) {
        Location to = event.getTo();
        if (to == null) return;

        if (!plugin.getManager().isInBorder(to)) return;

        PlayerTeleportEvent.TeleportCause cause = event.getCause();

        // Эти причины блокируем всегда — игрок намеренно использует механику для обхода
        boolean alwaysBlock = cause == PlayerTeleportEvent.TeleportCause.ENDER_PEARL
                || cause == PlayerTeleportEvent.TeleportCause.CHORUS_FRUIT;

        // Остальные телепорты (команды, плагины) — только если включено в конфиге
        boolean blockByConfig = plugin.getMyConfig().isDisableOutOfBorderTeleport();

        if (alwaysBlock || blockByConfig) {
            event.setCancelled(true);
            sendMessage(event.getPlayer(), plugin.getMessages().getOutOfBorderTeleport(to.getWorld().getName()));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onGameModeChange(PlayerGameModeChangeEvent event) {
        // Если игрок переключается в Spectator, проверяем не стоит ли он на/за границей
        if (event.getNewGameMode() != GameMode.SPECTATOR) {
            return;
        }

        Player player = event.getPlayer();
        Location loc = player.getLocation();

        if (plugin.getManager().isInBorder(loc)) {
            // Откидываем игрока к центру на 3 блока от текущей позиции
            Location safe = pushTowardCenter(loc);
            // Телепортируем на следующий тик, чтобы смена гейммода уже применилась
            plugin.getServer().getScheduler().runTask(plugin, () -> {
                player.teleport(safe);
                sendMessage(player, plugin.getMessages().getSpectatorOutOfBorder(loc.getWorld().getName()));
            });
        }
    }

    /**
     * Сдвигает позицию на 3 блока к центру бордера.
     */
    private Location pushTowardCenter(Location loc) {
        org.echo.worldborder.Border border = plugin.getMyConfig().getBorder(loc.getWorld().getName());
        if (border == null) {
            return loc.clone();
        }

        double cx = border.getCenterX();
        double cz = border.getCenterZ();
        double dx = cx - loc.getX();
        double dz = cz - loc.getZ();
        double dist = Math.sqrt(dx * dx + dz * dz);

        Location safe = loc.clone();
        if (dist > 0) {
            double push = 3.0;
            safe.setX(loc.getX() + (dx / dist) * push);
            safe.setZ(loc.getZ() + (dz / dist) * push);
        }
        return safe;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();

        Location from = event.getFrom();
        Location to = event.getTo();
        if (to == null) return;

        // Пропускаем если игрок только повернул голову — блок не изменился
        if (from.getBlockX() == to.getBlockX()
                && from.getBlockZ() == to.getBlockZ()) {
            return;
        }

        if (!plugin.getManager().isInBorder(to)) return;

        UUID uid = player.getUniqueId();

        if (player.getGameMode() == GameMode.SPECTATOR) {
            // Спектатор — возвращаем на прежнюю позицию
            Location safe = from.clone();
            safe.setYaw(to.getYaw());
            safe.setPitch(to.getPitch());
            event.setTo(safe);

            long now = System.currentTimeMillis();
            if (now - messageCooldown.getOrDefault(uid, 0L) >= COOLDOWN_MS) {
                messageCooldown.put(uid, now);
                sendMessage(player, plugin.getMessages().getSpectatorOutOfBorder(to.getWorld().getName()));
            }
        } else {
            // Обычный игрок (в т.ч. на элитре) — возвращаем назад
            Location safe = from.clone();
            safe.setYaw(to.getYaw());
            safe.setPitch(to.getPitch());
            event.setTo(safe);

            long now = System.currentTimeMillis();
            if (now - messageCooldown.getOrDefault(uid, 0L) >= COOLDOWN_MS) {
                messageCooldown.put(uid, now);
                sendMessage(player, plugin.getMessages().getOutOfBorderTeleport(to.getWorld().getName()));
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onVehicleMove(VehicleMoveEvent event) {
        Location to = event.getTo();

        // Проверяем только если транспорт вышел за границу
        if (!plugin.getManager().isInBorder(to)) {
            return;
        }

        Location from = event.getFrom();

        // Телепортируем транспорт обратно
        event.getVehicle().teleport(from);

        // Уведомляем пассажиров-игроков
        for (Entity passenger : event.getVehicle().getPassengers()) {
            if (!(passenger instanceof Player)) continue;
            Player player = (Player) passenger;

            UUID uid = player.getUniqueId();
            long now = System.currentTimeMillis();
            if (now - messageCooldown.getOrDefault(uid, 0L) >= COOLDOWN_MS) {
                messageCooldown.put(uid, now);
                sendMessage(player, plugin.getMessages().getOutOfBorderTeleport(to.getWorld().getName()));
            }
        }
    }

    /**
     * Отправляет сообщение игроку только если оно непустое.
     */
    private void sendMessage(Player player, String message) {
        if (message != null && !message.isEmpty()) {
            player.sendMessage(message);
        }
    }
}
