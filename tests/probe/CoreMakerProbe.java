package dev.coremaker.test;

import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.*;
import org.bukkit.plugin.java.JavaPlugin;
import java.util.*;

/** Separate consumer plugin tests only public Bukkit interfaces, not CoreMaker internals. */
public final class CoreMakerProbe extends JavaPlugin implements Listener {
    private int failures, checks, joins, quits;
    private final Map<UUID, Integer> before = new HashMap<>();
    @Override public void onEnable() {
        Bukkit.getPluginManager().registerEvents(this, this);
        Bukkit.getScheduler().runTaskLater(this, () -> {
            for (Player p : Bukkit.getOnlinePlayers()) if (p.hasMetadata("coremaker-bot")) before.put(p.getUniqueId(), p.getStatistic(Statistic.PLAY_ONE_MINUTE));
            check(before.size() >= 3, "same three bots restored from disk");
            command("coremaker verify"); command("coremaker spawn ProbeCharacter");
            Bukkit.getScheduler().runTaskLater(this, this::registered, 140);
        }, 180);
    }
    @EventHandler public void join(PlayerJoinEvent e) { if (e.getPlayer().getName().equals("ProbeCharacter")) joins++; }
    @EventHandler public void quit(PlayerQuitEvent e) { if (e.getPlayer().getName().equals("ProbeCharacter")) quits++; }
    private void command(String command) { Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command); }
    private void check(boolean condition, String description) { checks++; if (!condition) failures++; getLogger().info((condition ? "PASS " : "FAIL ") + description); }
    private void registered() {
        Player probe = Bukkit.getPlayerExact("ProbeCharacter"); check(probe != null && probe.isOnline(), "bot is a Bukkit online Player");
        if (probe == null) { finish(); return; }
        check(probe.getWorld().getPlayers().contains(probe), "world player list includes bot");
        check(probe.hasPermission("coremaker.bot") && probe.hasMetadata("coremaker-bot"), "bot marker and permission");
        check(probe.getAddress() != null && probe.getAddress().getPort() >= 30000, "usable synthetic address");
        check(probe.getPing() >= 50 && probe.getPing() <= 90, "ping visible to another plugin in configured range");
        check(joins == 1, "normal PlayerJoinEvent fires once");
        for (var entry : before.entrySet()) { Player p = Bukkit.getPlayer(entry.getKey()); check(p != null && p.getStatistic(Statistic.PLAY_ONE_MINUTE) > entry.getValue(), "native playtime advances for " + entry.getKey()); }
        int previous = probe.getPing();
        command("coremaker reload"); check(Bukkit.getPlayerExact("ProbeCharacter") == probe, "reload preserves player instance");
        UUID id = probe.getUniqueId(); command("coremaker kick ProbeCharacter");
        check(Bukkit.getPlayer(id) == null, "kick removes Bukkit registry entry");
        check(probe.getWorld().getPlayers().stream().noneMatch(p -> p.getUniqueId().equals(id)), "kick removes world player entry");
        check(quits == 1, "normal PlayerQuitEvent fires once");
        command("coremaker verify");
        Player death = Bukkit.getPlayerExact("MossyBuilder");
        if (death != null) {
            command("coremaker set bots.invulnerable false"); death.setInvulnerable(false); death.setHealth(0);
            Bukkit.getScheduler().runTaskLater(this, () -> { Player restored = Bukkit.getPlayerExact("MossyBuilder"); check(restored != null && !restored.isDead(), "dead bot respawns"); check(restored != null && restored.getUniqueId().equals(death.getUniqueId()), "respawn retains identity"); command("coremaker set bots.invulnerable true"); finish(); }, 180);
        } else finish();
    }
    private void finish() { getLogger().info("RESULT: " + (checks - failures) + "/" + checks + " checks passed; failures=" + failures); }
}
