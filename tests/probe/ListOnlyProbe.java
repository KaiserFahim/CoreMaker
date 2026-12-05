package dev.coremaker.test;

import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import java.util.*;

/** Independent Bukkit consumer: confirms player APIs without world entity registration. */
public final class ListOnlyProbe extends JavaPlugin {
    private int checks, failures;
    private final List<String> expected = List.of("Ninjaman", "AMIR", "Astrea", "Npro__", "Fawaz");
    private final Map<UUID, Integer> playtime = new HashMap<>();
    private void check(boolean value, String label) { checks++; if (!value) failures++; getLogger().info((value ? "PASS " : "FAIL ") + label); }
    @Override public void onEnable() {
        Bukkit.getScheduler().runTaskLater(this, () -> {
            for (String name : expected) {
                Player player = Bukkit.getPlayerExact(name);
                check(player != null && player.isOnline(), name + " online by name"); if (player == null) continue;
                check(Bukkit.getPlayer(player.getUniqueId()) == player, name + " online by UUID");
                check(player.getWorld().getPlayers().contains(player), name + " included in world player API");
                check(player.getWorld().getEntity(player.getUniqueId()) == null, name + " has no world entity/body");
                check(player.getWorld().getEntities().stream().noneMatch(e -> e.getUniqueId().equals(player.getUniqueId())), name + " absent from world entity collection");
                check(player.getPing() >= 50 && player.getPing() <= 90, name + " ping exposed");
                playtime.put(player.getUniqueId(), player.getStatistic(Statistic.PLAY_ONE_MINUTE));
            }
            check(Bukkit.getOnlinePlayers().stream().filter(p -> p.hasMetadata("coremaker-bot")).count() == 5, "five bots included in global online API");
            Bukkit.getScheduler().runTaskLater(this, () -> {
                for (var e : playtime.entrySet()) { Player p = Bukkit.getPlayer(e.getKey()); check(p != null && p.getStatistic(Statistic.PLAY_ONE_MINUTE) > e.getValue(), "playtime advances without an entity for " + e.getKey()); }
                getLogger().info("RESULT: " + (checks - failures) + "/" + checks + " checks passed");
            }, 60);
        }, 200);
    }
}
