package com.noeinon.racerp;

import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Mengevaluasi kondisi teks dari races.yml.
 * Satu entri bisa berisi beberapa token yang digabung dengan "+" (dan),
 * dan token boleh diawali "!" untuk kebalikan.
 */
public final class Conditions {

    public static final Set<String> KNOWN = Set.of(
            "in_water", "underwater", "wet", "on_land", "in_rain", "in_water_or_rain",
            "on_ground", "airborne", "flying", "gliding", "sneaking", "sprinting",
            "in_combat", "recently_hit", "day", "night", "sunlight", "dark", "night_or_dark",
            "overworld", "nether", "end", "low_health", "hungry", "on_fire");

    private final CombatTracker combat;
    private boolean rainCountsAsWater;

    public Conditions(CombatTracker combat) {
        this.combat = combat;
    }

    public void configure(boolean rainCountsAsWater) {
        this.rainCountsAsWater = rainCountsAsWater;
    }

    /** Mengembalikan token yang tidak dikenal, atau null jika semuanya valid. */
    public String unknownToken(String entry) {
        for (String raw : entry.split("\\+")) {
            String t = raw.trim().toLowerCase(Locale.ROOT);
            if (t.startsWith("!")) {
                t = t.substring(1);
            }
            if (!KNOWN.contains(t)) {
                return t;
            }
        }
        return null;
    }

    /** Semua token di satu entri harus benar. */
    public boolean matches(String entry, Player p) {
        for (String raw : entry.split("\\+")) {
            String t = raw.trim().toLowerCase(Locale.ROOT);
            boolean negate = t.startsWith("!");
            if (negate) {
                t = t.substring(1);
            }
            if (eval(t, p) == negate) {
                return false;
            }
        }
        return true;
    }

    /** Semua entri dalam daftar harus cocok (daftar kosong = benar). */
    public boolean allMatch(List<String> entries, Player p) {
        for (String e : entries) {
            if (!matches(e, p)) {
                return false;
            }
        }
        return true;
    }

    /** Minimal satu entri cocok (daftar kosong = salah). */
    public boolean anyMatch(List<String> entries, Player p) {
        for (String e : entries) {
            if (matches(e, p)) {
                return true;
            }
        }
        return false;
    }

    private boolean eval(String token, Player p) {
        return switch (token) {
            case "in_water" -> isInWater(p);
            case "underwater" -> isUnderwater(p);
            case "wet" -> isWet(p);
            case "on_land" -> !isWet(p);
            case "in_rain" -> isInRain(p);
            case "in_water_or_rain" -> isInWater(p) || isInRain(p);
            case "on_ground" -> p.isOnGround();
            case "airborne" -> !p.isOnGround() && !isInWater(p);
            case "flying" -> p.isFlying() || p.isGliding();
            case "gliding" -> p.isGliding();
            case "sneaking" -> p.isSneaking();
            case "sprinting" -> p.isSprinting();
            case "in_combat" -> combat.inCombat(p.getUniqueId());
            case "recently_hit" -> combat.recentlyHit(p.getUniqueId());
            case "day" -> isDay(p.getWorld());
            case "night" -> isNight(p);
            case "sunlight" -> isSunlight(p);
            case "dark" -> isDark(p);
            case "night_or_dark" -> isNight(p) || isDark(p);
            case "overworld" -> p.getWorld().getEnvironment() == World.Environment.NORMAL;
            case "nether" -> p.getWorld().getEnvironment() == World.Environment.NETHER;
            case "end" -> p.getWorld().getEnvironment() == World.Environment.THE_END;
            case "low_health" -> p.getHealth() <= 6.0;
            case "hungry" -> p.getFoodLevel() <= 6;
            case "on_fire" -> p.getFireTicks() > 0;
            default -> false;
        };
    }

    public boolean isInWater(Player p) {
        return p.isInWater()
                || isWaterAt(p.getLocation().getBlock())
                || isWaterAt(p.getEyeLocation().getBlock());
    }

    public boolean isUnderwater(Player p) {
        return isWaterAt(p.getEyeLocation().getBlock());
    }

    public boolean isInRain(Player p) {
        return p.isInRain();
    }

    public boolean isNight(Player p) {
        return p.getWorld().getEnvironment() == World.Environment.NORMAL && !isDay(p.getWorld());
    }

    public boolean isSunlight(Player p) {
        World w = p.getWorld();
        return w.getEnvironment() == World.Environment.NORMAL
                && isDay(w)
                && !w.hasStorm()
                && p.getEyeLocation().getBlock().getLightFromSky() >= 15;
    }

    /** Area gelap: efektif cahaya <= 7 (gua, ruangan minim cahaya, atau malam tanpa obor). */
    public boolean isDark(Player p) {
        World w = p.getWorld();
        Block b = p.getEyeLocation().getBlock();
        int blockLight = b.getLightFromBlocks();
        int skyLight = b.getLightFromSky();
        int effectiveSky;
        if (w.getEnvironment() == World.Environment.NORMAL) {
            effectiveSky = isDay(w) ? skyLight : Math.min(skyLight, 4);
        } else {
            effectiveSky = 0;
        }
        return Math.max(blockLight, effectiveSky) <= 7;
    }

    private boolean isWet(Player p) {
        return isInWater(p) || (rainCountsAsWater && isInRain(p));
    }

    public static boolean isWaterAt(Block b) {
        Material m = b.getType();
        if (m == Material.WATER
                || m == Material.BUBBLE_COLUMN
                || m == Material.KELP
                || m == Material.KELP_PLANT
                || m == Material.SEAGRASS
                || m == Material.TALL_SEAGRASS) {
            return true;
        }
        return b.getBlockData() instanceof Waterlogged wl && wl.isWaterlogged();
    }

    private static boolean isDay(World w) {
        long t = w.getTime() % 24000L;
        return t < 12300L || t > 23850L;
    }
}
