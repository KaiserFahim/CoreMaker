/*
 * Decompiled with CFR 0.152.
 */
package dev.coremaker.paper;

import dev.coremaker.shared.BotIdentity;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

public final class RosterStore {
    private final Path path;
    public YamlConfiguration data;

    public RosterStore(Path path) throws IOException {
        this.path = path;
        this.reload();
    }

    public void reload() throws IOException {
        try {
            YamlConfiguration yamlConfiguration = new YamlConfiguration();
            yamlConfiguration.load(this.path.toFile());
            this.data = yamlConfiguration;
        }
        catch (InvalidConfigurationException invalidConfigurationException) {
            throw new IOException("Invalid data.yml: " + invalidConfigurationException.getMessage(), invalidConfigurationException);
        }
    }

    public List<BotIdentity> roster() {
        ArrayList<BotIdentity> arrayList = new ArrayList<BotIdentity>();
        for (Map map : this.data.getMapList("roster")) {
            try {
                arrayList.add(new BotIdentity(UUID.fromString(map.get("uuid").toString()), map.get("name").toString(), map.get("home").toString(), map.get("ip").toString(), ((Number)map.get("port")).intValue(), ((Number)map.get("ping")).intValue()));
            }
            catch (RuntimeException runtimeException) {
                throw new IllegalArgumentException("Invalid roster entry: " + String.valueOf(map.get("name")), runtimeException);
            }
        }
        return arrayList;
    }

    public void roster(Collection<BotIdentity> collection) {
        this.data.set("roster", collection.stream().map(botIdentity -> Map.of("uuid", botIdentity.id().toString(), "name", botIdentity.name(), "home", botIdentity.home(), "ip", botIdentity.ip(), "port", botIdentity.port(), "ping", botIdentity.ping())).toList());
    }

    public void save() throws IOException {
        Path path = this.path.resolveSibling(String.valueOf(this.path.getFileName()) + ".tmp");
        Files.writeString(path, (CharSequence)this.data.saveToString(), new OpenOption[0]);
        try {
            Files.move(path, this.path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        }
        catch (AtomicMoveNotSupportedException atomicMoveNotSupportedException) {
            Files.move(path, this.path, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    public Location location() {
        ConfigurationSection configurationSection = this.data.getConfigurationSection("locations");
        if (configurationSection != null) {
            record Point(Location location, int weight) {
            }
            ArrayList<Point> arrayList = new ArrayList<Point>();
            int n = 0;
            for (Object object : configurationSection.getKeys(false)) {
                String object2 = (String)object + ".";
                World world = Bukkit.getWorld((String)configurationSection.getString(object2 + "world", ""));
                int n2 = Math.clamp((long)configurationSection.getInt(object2 + "weight", 1), 1, 100000);
                if (world == null) continue;
                n += n2;
                arrayList.add(new Point(new Location(world, configurationSection.getDouble(object2 + "x"), configurationSection.getDouble(object2 + "y"), configurationSection.getDouble(object2 + "z"), (float)configurationSection.getDouble(object2 + "yaw"), (float)configurationSection.getDouble(object2 + "pitch")), n2));
            }
            if (n > 0) {
                int n3 = ThreadLocalRandom.current().nextInt(n);
                for (Point point : arrayList) {
                    if ((n3 -= point.weight()) >= 0) continue;
                    return point.location();
                }
            }
        }
        return ((World)Bukkit.getWorlds().getFirst()).getSpawnLocation();
    }

    public void addLocation(String string, Location location, int n) {
        if (!string.matches("[A-Za-z0-9_-]{1,32}") || n < 1 || n > 100000) {
            throw new IllegalArgumentException("Use a location name of letters/numbers/_/- and a weight 1..100000");
        }
        String string2 = "locations." + string + ".";
        this.data.set(string2 + "world", (Object)location.getWorld().getName());
        this.data.set(string2 + "x", (Object)location.getX());
        this.data.set(string2 + "y", (Object)location.getY());
        this.data.set(string2 + "z", (Object)location.getZ());
        this.data.set(string2 + "yaw", (Object)Float.valueOf(location.getYaw()));
        this.data.set(string2 + "pitch", (Object)Float.valueOf(location.getPitch()));
        this.data.set(string2 + "weight", (Object)n);
    }
}

