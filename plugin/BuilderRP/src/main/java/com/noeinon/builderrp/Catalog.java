package com.noeinon.builderrp;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

/** Daftar rumah yang tersedia (dari folder schematic + catalog.yml) dan cache blueprint yang sudah dimuat. */
public final class Catalog {

    public record Entry(String id, String display, String description, Material icon, Path file) {
    }

    private final BuilderRP plugin;
    private final Map<String, Entry> entries = new TreeMap<>();
    private final Map<String, Blueprint> cache = new HashMap<>();
    private final Map<String, String> failed = new HashMap<>();

    public Catalog(BuilderRP plugin) {
        this.plugin = plugin;
    }

    public List<Entry> all() {
        return new ArrayList<>(entries.values());
    }

    public Entry entry(String id) {
        return id == null ? null : entries.get(id.toLowerCase(Locale.ROOT));
    }

    /** Blueprint yang sudah ada di memori (tanpa memuat dari disk), atau null. */
    public synchronized Blueprint cached(String id) {
        return cache.get(id);
    }

    public synchronized void reload() {
        entries.clear();
        cache.clear();
        failed.clear();

        File folder = new File(plugin.getDataFolder(), plugin.getConfig().getString("schematics-folder", "schematics"));
        if (!folder.exists() && !folder.mkdirs()) {
            plugin.getLogger().warning("Tidak bisa membuat folder " + folder);
        }

        YamlConfiguration meta = YamlConfiguration.loadConfiguration(new File(plugin.getDataFolder(), "catalog.yml"));
        ConfigurationSection houses = meta.getConfigurationSection("houses");

        try (Stream<Path> files = Files.list(folder.toPath())) {
            for (Path p : (Iterable<Path>) files::iterator) {
                String name = p.getFileName().toString();
                String lower = name.toLowerCase(Locale.ROOT);
                if (lower.endsWith(".schem")) {
                    String base = name.substring(0, name.length() - 6).replace(' ', '_');
                    String id = base.toLowerCase(Locale.ROOT);
                    ConfigurationSection s = houses == null ? null : houses.getConfigurationSection(id);
                    Material icon = Material.OAK_DOOR;
                    if (s != null && s.getString("icon") != null) {
                        Material m = Material.matchMaterial(s.getString("icon", ""));
                        if (m != null && m.isItem()) {
                            icon = m;
                        }
                    }
                    entries.put(id, new Entry(
                            id,
                            s == null ? prettify(base) : s.getString("display", prettify(base)),
                            s == null ? "" : s.getString("description", ""),
                            icon,
                            p));
                } else if (lower.endsWith(".schematic") || lower.endsWith(".litematic")) {
                    plugin.getLogger().warning("Format belum didukung, dilewati: " + name
                            + " (buka di WorldEdit lalu simpan ulang dengan //schem save agar menjadi .schem)");
                }
            }
        } catch (IOException ex) {
            plugin.getLogger().warning("Gagal membaca folder schematic: " + ex.getMessage());
        }
        plugin.getLogger().info("Katalog: " + entries.size() + " schematic.");

        if (plugin.getConfig().getBoolean("preload-on-start", false)) {
            for (String id : entries.keySet()) {
                get(id);
            }
        }
    }

    /** Memuat (dan menyimpan di cache) blueprint, atau null jika gagal. */
    public synchronized Blueprint get(String id) {
        Entry e = entry(id);
        if (e == null) {
            return null;
        }
        Blueprint bp = cache.get(e.id());
        if (bp != null) {
            return bp;
        }
        if (failed.containsKey(e.id())) {
            return null;
        }
        try {
            bp = SchematicLoader.load(e.id(), e.file(), plugin.getLogger());
            cache.put(e.id(), bp);
            return bp;
        } catch (IOException | RuntimeException ex) {
            failed.put(e.id(), ex.getMessage());
            plugin.getLogger().warning("Gagal memuat schematic '" + e.id() + "': " + ex.getMessage());
            return null;
        }
    }

    private static String prettify(String id) {
        StringBuilder sb = new StringBuilder();
        for (String part : id.split("_")) {
            if (!part.isEmpty()) {
                sb.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1)).append(' ');
            }
        }
        return sb.toString().trim();
    }
}
