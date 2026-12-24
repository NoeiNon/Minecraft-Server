package com.noeinon.racerp;

import com.noeinon.racerp.Race.AbilitySpec;
import com.noeinon.racerp.Race.AvianFlightSpec;
import com.noeinon.racerp.Race.CombatBuffSpec;
import com.noeinon.racerp.Race.DrainSpec;
import com.noeinon.racerp.Race.EffectSpec;
import com.noeinon.racerp.Race.FallSpec;
import com.noeinon.racerp.Race.FlightSpec;
import com.noeinon.racerp.Race.KnockbackCounterSpec;
import com.noeinon.racerp.Race.MoistureSpec;
import com.noeinon.racerp.Race.PackEffectSpec;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffectType;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Membaca races.yml dan menyimpan ras tiap pemain (di data permanen pemain). */
public final class RaceManager {

    private final RaceRP plugin;
    private final Conditions conditions;
    private final NamespacedKey raceKey;
    private final Map<String, Race> races = new LinkedHashMap<>();
    private final Map<String, String> categories = new LinkedHashMap<>();

    public RaceManager(RaceRP plugin, Conditions conditions) {
        this.plugin = plugin;
        this.conditions = conditions;
        this.raceKey = new NamespacedKey(plugin, "race");
    }

    // ------------------------------------------------------------------ pemain

    /** Ras pemain, atau null jika belum punya (atau id-nya sudah tidak ada di config). */
    public Race getRace(Player p) {
        String id = p.getPersistentDataContainer().get(raceKey, PersistentDataType.STRING);
        return id == null ? null : races.get(id);
    }

    public void setRace(Player p, Race race) {
        p.getPersistentDataContainer().set(raceKey, PersistentDataType.STRING, race.id());
    }

    public void clearRace(Player p) {
        p.getPersistentDataContainer().remove(raceKey);
    }

    // ------------------------------------------------------------------ daftar

    public Race find(String id) {
        return id == null ? null : races.get(id.toLowerCase(Locale.ROOT));
    }

    public Collection<Race> all() {
        return races.values();
    }

    public Map<String, String> categories() {
        return categories;
    }

    public String categoryName(String id) {
        return categories.getOrDefault(id, id);
    }

    // ------------------------------------------------------------------ memuat

    public void load() {
        File file = new File(plugin.getDataFolder(), "races.yml");
        if (!file.exists()) {
            plugin.saveResource("races.yml", false);
        }
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);

        categories.clear();
        races.clear();

        ConfigurationSection cs = yml.getConfigurationSection("categories");
        if (cs != null) {
            for (String k : cs.getKeys(false)) {
                categories.put(k.toLowerCase(Locale.ROOT), cs.getString(k, k));
            }
        }

        ConfigurationSection rs = yml.getConfigurationSection("races");
        if (rs == null) {
            plugin.getLogger().warning("races.yml tidak punya bagian 'races'.");
            return;
        }
        for (String rawId : rs.getKeys(false)) {
            ConfigurationSection s = rs.getConfigurationSection(rawId);
            if (s == null) {
                continue;
            }
            String id = rawId.toLowerCase(Locale.ROOT);
            try {
                races.put(id, parseRace(id, s));
            } catch (RuntimeException ex) {
                plugin.getLogger().warning("Ras '" + id + "' dilewati karena error: " + ex.getMessage());
            }
        }
        plugin.getLogger().info("Memuat " + races.size() + " ras.");
    }

    private Race parseRace(String id, ConfigurationSection s) {
        return new Race(
                id,
                s.getString("display", id),
                s.getString("category", "other").toLowerCase(Locale.ROOT),
                s.getString("description", ""),
                s.getString("reserved-for", ""),
                s.getBoolean("admin-only", false),
                checked(s.getStringList("unless"), id),
                parseEffects(s.getMapList("effects"), id),
                parsePackEffects(s.getMapList("pack-effects"), id),
                parseDrains(s.getMapList("drains"), id),
                parseAbility(s.getConfigurationSection("ability"), id),
                parseCombatBuff(s.getConfigurationSection("combat-buff"), id),
                parseKnockbackCounter(s.getConfigurationSection("knockback-counter")),
                parseMoisture(s.getConfigurationSection("moisture")),
                parseFall(s.getConfigurationSection("fall-damage"), id),
                parseFlight(s.getConfigurationSection("flight"), id),
                parseAvianFlight(s.getConfigurationSection("avian-flight")));
    }

    private List<EffectSpec> parseEffects(List<Map<?, ?>> raw, String raceId) {
        List<EffectSpec> out = new ArrayList<>();
        for (Map<?, ?> m : raw) {
            String name = String.valueOf(m.get("type")).toLowerCase(Locale.ROOT);
            PotionEffectType type = null;
            try {
                type = Registry.EFFECT.get(NamespacedKey.minecraft(name));
            } catch (IllegalArgumentException ignored) {
                // nama tidak valid, ditangani di bawah
            }
            if (type == null) {
                plugin.getLogger().warning("[" + raceId + "] efek tidak dikenal: '" + name + "'");
                continue;
            }
            out.add(new EffectSpec(
                    type,
                    (int) num(m.get("amplifier"), 0),
                    checked(strings(m.get("when")), raceId),
                    checked(strings(m.get("unless")), raceId)));
        }
        return List.copyOf(out);
    }

    private List<PackEffectSpec> parsePackEffects(List<Map<?, ?>> raw, String raceId) {
        List<PackEffectSpec> out = new ArrayList<>();
        for (Map<?, ?> m : raw) {
            String name = String.valueOf(m.get("type")).toLowerCase(Locale.ROOT);
            PotionEffectType type = null;
            try {
                type = Registry.EFFECT.get(NamespacedKey.minecraft(name));
            } catch (IllegalArgumentException ignored) {
                // nama tidak valid, ditangani di bawah
            }
            if (type == null) {
                plugin.getLogger().warning("[" + raceId + "] pack-effect tidak dikenal: '" + name + "'");
                continue;
            }
            out.add(new PackEffectSpec(
                    type,
                    (int) num(m.get("base-amplifier"), 0),
                    Math.max(1.0, num(m.get("radius"), 10.0)),
                    (int) num(m.get("players-per-level"), 0),
                    Math.max(1, (int) num(m.get("max-level"), 1)),
                    bool(m.get("require-combat"), false)));
        }
        return List.copyOf(out);
    }

    private KnockbackCounterSpec parseKnockbackCounter(ConfigurationSection s) {
        if (s == null) {
            return null;
        }
        return new KnockbackCounterSpec(
                Math.max(1, s.getInt("window-seconds", 5)),
                Math.max(0.1, s.getDouble("horizontal", 1.2)),
                Math.max(0.0, s.getDouble("vertical", 0.45)));
    }

    private List<DrainSpec> parseDrains(List<Map<?, ?>> raw, String raceId) {
        List<DrainSpec> out = new ArrayList<>();
        int index = 0;
        for (Map<?, ?> m : raw) {
            Object idObj = m.get("id");
            String id = idObj == null ? "drain" + index : String.valueOf(idObj);
            Object typeObj = m.get("damage-type");
            DamageType damageType = parseDamageType(typeObj == null ? "starve" : String.valueOf(typeObj), raceId);
            out.add(new DrainSpec(
                    id,
                    checked(strings(m.get("when")), raceId),
                    checked(strings(m.get("unless")), raceId),
                    num(m.get("damage"), 1.0),
                    num(m.get("interval-seconds"), 2.0),
                    damageType,
                    bool(m.get("visual-fire"), false)));
            index++;
        }
        return List.copyOf(out);
    }

    private DamageType parseDamageType(String raw, String raceId) {
        String name = raw.toLowerCase(Locale.ROOT);
        try {
            DamageType dt = Registry.DAMAGE_TYPE.get(NamespacedKey.minecraft(name));
            if (dt != null) {
                return dt;
            }
        } catch (IllegalArgumentException ignored) {
            // fallback ke starve di bawah
        }
        plugin.getLogger().warning("[" + raceId + "] damage-type tidak dikenal: '" + name + "', memakai 'starve'.");
        return DamageType.STARVE;
    }

    private AbilitySpec parseAbility(ConfigurationSection s, String raceId) {
        if (s == null) {
            return null;
        }
        return new AbilitySpec(
                s.getString("name", "Ability"),
                parseEffects(s.getMapList("effects"), raceId),
                s.getInt("duration-seconds", 30),
                s.getInt("cooldown-seconds", 15),
                s.getBoolean("cancel-on-combat", true));
    }

    private CombatBuffSpec parseCombatBuff(ConfigurationSection s, String raceId) {
        if (s == null) {
            return null;
        }
        return new CombatBuffSpec(
                s.getString("name", "Combat Buff"),
                parseEffects(s.getMapList("effects"), raceId),
                Math.max(1, s.getInt("duration-seconds", 60)),
                Math.max(0, s.getInt("cooldown-seconds", 300)),
                s.getBoolean("stop-on-combat-end", true));
    }

    private MoistureSpec parseMoisture(ConfigurationSection s) {
        if (s == null) {
            return null;
        }
        return new MoistureSpec(
                Math.max(1.0, s.getDouble("duration-seconds", 1800.0)),
                Math.max(0.0, s.getDouble("night-bonus-seconds", 300.0)),
                Math.max(1.0, s.getDouble("sunlight-drain-multiplier", 3.0)),
                Math.max(0.5, s.getDouble("rehydrate-seconds", 5.0)),
                s.getBoolean("rain-rehydrates", true),
                Math.max(1, s.getInt("hit-threshold", 5)),
                Math.max(0.5, s.getDouble("damage", 1.0)),
                Math.max(0.5, s.getDouble("damage-interval-seconds", 1.5)));
    }

    private FallSpec parseFall(ConfigurationSection s, String raceId) {
        if (s == null) {
            return null;
        }
        return new FallSpec(
                s.getDouble("multiplier", 1.0),
                checked(s.getStringList("unless"), raceId),
                s.getBoolean("no-stack-feather-falling", true));
    }

    private FlightSpec parseFlight(ConfigurationSection s, String raceId) {
        if (s == null) {
            return null;
        }
        return new FlightSpec(s.getBoolean("enabled", true), checked(s.getStringList("unless"), raceId));
    }

    private AvianFlightSpec parseAvianFlight(ConfigurationSection s) {
        if (s == null) {
            return null;
        }
        return new AvianFlightSpec(
                Math.max(0.1, s.getDouble("max-speed", 0.5)),
                Math.max(5.0, s.getDouble("max-height-above-surface", 30.0)),
                Math.max(0, s.getInt("takeoff-jump-amplifier", 4)),
                Math.max(0.2, s.getDouble("takeoff-upward-boost", 0.95)),
                Math.max(0.0, s.getDouble("takeoff-forward-boost", 0.65)),
                Math.max(0.1, Math.min(1.0, s.getDouble("wounded-speed-multiplier", 0.5))),
                Math.max(0.5, s.getDouble("wounded-glide-seconds", 3.0)),
                Math.max(0.005, s.getDouble("hover-sink-speed", 0.035)),
                Math.max(0.0, s.getDouble("wet-dry-seconds", 15.0)),
                Math.max(1.0, s.getDouble("max-stamina-seconds", 90.0)),
                Math.max(0.0, s.getDouble("stamina-cooldown-seconds", 60.0)),
                Math.max(0.0, s.getDouble("esp-radius", 0.0)));
    }

    // ------------------------------------------------------------------ util

    /** Memperingatkan di log jika ada kondisi yang salah ketik. */
    private List<String> checked(List<String> list, String raceId) {
        for (String entry : list) {
            String bad = conditions.unknownToken(entry);
            if (bad != null) {
                plugin.getLogger().warning("[" + raceId + "] kondisi tidak dikenal: '" + bad + "' (di '" + entry + "')");
            }
        }
        return List.copyOf(list);
    }

    private static List<String> strings(Object o) {
        List<String> out = new ArrayList<>();
        if (o instanceof List<?> l) {
            for (Object x : l) {
                out.add(String.valueOf(x));
            }
        } else if (o instanceof String s) {
            out.add(s);
        }
        return out;
    }

    private static double num(Object o, double def) {
        return o instanceof Number n ? n.doubleValue() : def;
    }

    private static boolean bool(Object o, boolean def) {
        return o instanceof Boolean b ? b : def;
    }
}
