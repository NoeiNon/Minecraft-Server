package com.noeinon.racerp;

import org.bukkit.potion.PotionEffectType;

import java.util.List;

/** Definisi satu ras, dibaca dari races.yml. */
public record Race(
        String id,
        String display,
        String category,
        String description,
        String reservedFor,
        boolean adminOnly,
        List<String> unless,
        List<EffectSpec> effects,
        List<DrainSpec> drains,
        AbilitySpec ability,
        FallSpec fall,
        FlightSpec flight) {

    /** Efek potion pasif, aktif jika semua "when" benar dan tidak ada "unless" yang benar. */
    public record EffectSpec(PotionEffectType type, int amplifier, List<String> when, List<String> unless) {
    }

    /** Debuff berupa damage berkala (mis. kering di darat). */
    public record DrainSpec(String id, List<String> when, List<String> unless,
                            double damage, double intervalSeconds, boolean visualFire) {
    }

    /** Kemampuan aktif dengan durasi dan cooldown (mis. Rush Feline). */
    public record AbilitySpec(String name, List<EffectSpec> effects,
                              int durationSeconds, int cooldownSeconds, boolean cancelOnCombat) {
    }

    /** Pengali damage jatuh (efek Feather Falling). */
    public record FallSpec(double multiplier, List<String> unless) {
    }

    /** Kemampuan terbang. */
    public record FlightSpec(boolean enabled, List<String> unless) {
    }
}
