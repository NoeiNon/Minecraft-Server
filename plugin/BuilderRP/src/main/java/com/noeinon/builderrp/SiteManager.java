package com.noeinon.builderrp;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Daftar "site": blueprint yang sedang dipasang builder di tanah. Disimpan di sites.yml. */
public final class SiteManager {

    /** Satu blueprint yang dipasang. (x,y,z) = sudut denah (x terkecil, y dasar, z terkecil) setelah rotasi. */
    public static final class Site {
        public final UUID id;
        public final UUID owner;
        public final String blueprintId;
        public final String client;
        public final String world;
        public int x;
        public int y;
        public int z;
        public int rotation;
        public int layer;
        public boolean locked;

        public Site(UUID id, UUID owner, String blueprintId, String client, String world, int x, int y, int z) {
            this.id = id;
            this.owner = owner;
            this.blueprintId = blueprintId;
            this.client = client;
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }

    private final BuilderRP plugin;
    private final File file;
    private final Map<UUID, Site> sites = new LinkedHashMap<>();

    public SiteManager(BuilderRP plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "sites.yml");
    }

    public Site get(UUID id) {
        return id == null ? null : sites.get(id);
    }

    public List<Site> all() {
        return new ArrayList<>(sites.values());
    }

    public List<Site> ownedBy(UUID owner) {
        List<Site> out = new ArrayList<>();
        for (Site s : sites.values()) {
            if (s.owner.equals(owner)) {
                out.add(s);
            }
        }
        return out;
    }

    public Site create(UUID owner, String blueprintId, String client, Location origin) {
        Site s = new Site(UUID.randomUUID(), owner, blueprintId, client,
                origin.getWorld().getName(), origin.getBlockX(), origin.getBlockY(), origin.getBlockZ());
        sites.put(s.id, s);
        save();
        return s;
    }

    public void remove(UUID id) {
        sites.remove(id);
        save();
    }

    /** Site milik pemain yang paling dekat (dan belum dikunci jika onlyUnlocked), atau null. */
    public Site nearest(UUID owner, Location from, double maxDistance, boolean onlyUnlocked) {
        Site best = null;
        double bestDist = maxDistance * maxDistance;
        for (Site s : sites.values()) {
            if (!s.owner.equals(owner) || (onlyUnlocked && s.locked) || !s.world.equals(from.getWorld().getName())) {
                continue;
            }
            double dx = s.x - from.getX();
            double dz = s.z - from.getZ();
            double d = dx * dx + dz * dz;
            if (d <= bestDist) {
                bestDist = d;
                best = s;
            }
        }
        return best;
    }

    public World world(Site s) {
        return plugin.getServer().getWorld(s.world);
    }

    // ------------------------------------------------------------------ simpan / muat

    public void load() {
        sites.clear();
        if (!file.exists()) {
            return;
        }
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection root = yml.getConfigurationSection("sites");
        if (root == null) {
            return;
        }
        for (String key : root.getKeys(false)) {
            ConfigurationSection c = root.getConfigurationSection(key);
            if (c == null) {
                continue;
            }
            try {
                Site s = new Site(UUID.fromString(key), UUID.fromString(c.getString("owner", "")),
                        c.getString("blueprint", ""), c.getString("client", ""), c.getString("world", ""),
                        c.getInt("x"), c.getInt("y"), c.getInt("z"));
                s.rotation = c.getInt("rotation", 0);
                s.layer = c.getInt("layer", 0);
                s.locked = c.getBoolean("locked", false);
                sites.put(s.id, s);
            } catch (IllegalArgumentException ex) {
                plugin.getLogger().warning("Site rusak dilewati: " + key);
            }
        }
    }

    public void save() {
        YamlConfiguration yml = new YamlConfiguration();
        for (Site s : sites.values()) {
            String p = "sites." + s.id + ".";
            yml.set(p + "owner", s.owner.toString());
            yml.set(p + "blueprint", s.blueprintId);
            yml.set(p + "client", s.client);
            yml.set(p + "world", s.world);
            yml.set(p + "x", s.x);
            yml.set(p + "y", s.y);
            yml.set(p + "z", s.z);
            yml.set(p + "rotation", s.rotation);
            yml.set(p + "layer", s.layer);
            yml.set(p + "locked", s.locked);
        }
        try {
            plugin.getDataFolder().mkdirs();
            yml.save(file);
        } catch (IOException ex) {
            plugin.getLogger().warning("Gagal menyimpan sites.yml: " + ex.getMessage());
        }
    }
}
