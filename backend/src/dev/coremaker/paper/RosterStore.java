package dev.coremaker.paper;

import dev.coremaker.shared.BotIdentity;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.configuration.file.YamlConfiguration;
import java.nio.file.*;
import java.io.*;
import java.util.*;

public final class RosterStore {
    private final Path path;
    public YamlConfiguration data;
    public RosterStore(Path path) throws IOException { this.path = path; reload(); }
    public void reload() throws IOException { try { var next = new YamlConfiguration(); next.load(path.toFile()); data = next; } catch (org.bukkit.configuration.InvalidConfigurationException e) { throw new IOException("Invalid data.yml: " + e.getMessage(), e); } }
    public List<BotIdentity> roster() {
        var list = new ArrayList<BotIdentity>();
        for (Map<?, ?> row : data.getMapList("roster")) try {
            list.add(new BotIdentity(UUID.fromString(row.get("uuid").toString()), row.get("name").toString(), row.get("home").toString(), row.get("ip").toString(), ((Number) row.get("port")).intValue(), ((Number) row.get("ping")).intValue()));
        } catch (RuntimeException e) { throw new IllegalArgumentException("Invalid roster entry: " + row.get("name"), e); }
        return list;
    }
    public void roster(Collection<BotIdentity> bots) {
        data.set("roster", bots.stream().map(b -> Map.of("uuid", b.id().toString(), "name", b.name(), "home", b.home(), "ip", b.ip(), "port", b.port(), "ping", b.ping())).toList());
    }
    public void save() throws IOException {
        Path temp = path.resolveSibling(path.getFileName() + ".tmp");
        Files.writeString(temp, data.saveToString());
        try { Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
        catch (AtomicMoveNotSupportedException e) { Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING); }
    }
    public Location location() {
        var section = data.getConfigurationSection("locations");
        if (section != null) {
            record Point(Location location, int weight) {}
            List<Point> points = new ArrayList<>(); int total = 0;
            for (String key : section.getKeys(false)) {
                String p = key + "."; var world = Bukkit.getWorld(section.getString(p + "world", ""));
                int weight = Math.clamp(section.getInt(p + "weight", 1), 1, 100000);
                if (world != null) { total += weight; points.add(new Point(new Location(world, section.getDouble(p + "x"), section.getDouble(p + "y"), section.getDouble(p + "z"), (float) section.getDouble(p + "yaw"), (float) section.getDouble(p + "pitch")), weight)); }
            }
            if (total > 0) { int roll = java.util.concurrent.ThreadLocalRandom.current().nextInt(total); for (Point point : points) { if ((roll -= point.weight()) < 0) return point.location(); } }
        }
        return Bukkit.getWorlds().getFirst().getSpawnLocation();
    }
    public void addLocation(String name, Location location, int weight) {
        if (!name.matches("[A-Za-z0-9_-]{1,32}") || weight < 1 || weight > 100000) throw new IllegalArgumentException("Use a location name of letters/numbers/_/- and a weight 1..100000");
        String p = "locations." + name + ".";
        data.set(p + "world", location.getWorld().getName()); data.set(p + "x", location.getX()); data.set(p + "y", location.getY()); data.set(p + "z", location.getZ());
        data.set(p + "yaw", location.getYaw()); data.set(p + "pitch", location.getPitch()); data.set(p + "weight", weight);
    }
}
