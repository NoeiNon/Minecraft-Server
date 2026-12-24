package com.noeinon.racerp;

import org.bukkit.damage.DamageType;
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
        List<PackEffectSpec> packEffects,
        List<DrainSpec> drains,
        AbilitySpec ability,
        CombatBuffSpec combatBuff,
        KnockbackCounterSpec knockbackCounter,
        MoistureSpec moisture,
        FallSpec fall,
        FlightSpec flight,
        AvianFlightSpec avianFlight) {

    /** Efek potion pasif, aktif jika semua "when" benar dan tidak ada "unless" yang benar. */
    public record EffectSpec(PotionEffectType type, int amplifier, List<String> when, List<String> unless) {
    }

    /** Efek yang aktif/ter-stack jika ada pemain lain dengan ras sama dalam radius tertentu. */
    public record PackEffectSpec(PotionEffectType type,
                                 int baseAmplifier,
                                 double radius,
                                 int playersPerLevel,
                                 int maxLevel,
                                 boolean requireCombat) {
    }

    /** Efek knockback balasan 1x saat terkena hit dalam jendela awal masuk combat PvP (mis. Cattle). */
    public record KnockbackCounterSpec(int windowSeconds, double horizontal, double vertical) {
    }

    /** Debuff berupa damage berkala (mis. kepala keluar dari air). */
    public record DrainSpec(String id, List<String> when, List<String> unless,
                            double damage, double intervalSeconds, DamageType damageType, boolean visualFire) {
    }

    /** Kemampuan aktif dengan durasi dan cooldown (mis. Rush). */
    public record AbilitySpec(String name, List<EffectSpec> effects,
                              int durationSeconds, int cooldownSeconds, boolean cancelOnCombat) {
    }

    /** Buff otomatis saat masuk combat PvP dengan durasi maks dan cooldown (mis. Phantera). */
    public record CombatBuffSpec(String name, List<EffectSpec> effects,
                                 int durationSeconds, int cooldownSeconds, boolean stopOnCombatEnd) {
    }

    /** Mekanik kelembapan kulit untuk Amphibie (moisture, hujan, malam, terik matahari, hit PvP). */
    public record MoistureSpec(double durationSeconds,
                               double nightBonusSeconds,
                               double sunlightDrainMultiplier,
                               double rehydrateSeconds,
                               boolean rainRehydrates,
                               int hitThreshold,
                               double damage,
                               double damageIntervalSeconds) {
    }

    /** Pengali damage jatuh (efek Feather Falling). */
    public record FallSpec(double multiplier, List<String> unless, boolean noStackFeatherFalling) {
    }

    /** Kemampuan terbang. */
    public record FlightSpec(boolean enabled, List<String> unless) {
    }

    /** Mekanik terbang gaya elytra untuk Avian (Eagle, Owl). */
    public record AvianFlightSpec(double maxSpeed,
                                  double maxHeightAboveSurface,
                                  int takeoffJumpAmplifier,
                                  double takeoffUpwardBoost,
                                  double takeoffForwardBoost,
                                  double woundedSpeedMultiplier,
                                  double woundedGlideSeconds,
                                  double hoverSinkSpeed,
                                  double wetDrySeconds,
                                  double maxStaminaSeconds,
                                  double staminaCooldownSeconds,
                                  double espRadius) {
    }
}
