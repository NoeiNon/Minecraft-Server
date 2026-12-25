package com.noeinon.racerp;

import com.noeinon.racerp.Race.AbilitySpec;
import com.noeinon.racerp.Race.AvianFlightSpec;
import com.noeinon.racerp.Race.CombatBuffSpec;
import com.noeinon.racerp.Race.DrainSpec;
import com.noeinon.racerp.Race.EffectSpec;
import com.noeinon.racerp.Race.FlightSpec;
import com.noeinon.racerp.Race.KnockbackCounterSpec;
import com.noeinon.racerp.Race.MoistureSpec;
import com.noeinon.racerp.Race.PackEffectSpec;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.Equippable;
import net.kyori.adventure.key.Key;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.HeightMap;
import org.bukkit.Input;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Inti logika: tiap beberapa tick, menghitung efek apa yang seharusnya aktif untuk
 * tiap pemain, lalu menerapkan efek (2 detik looping, tanpa suara), debuff (drain),
 * moisture Amphibie, combat-buff (Phantera), terbang, dan kemampuan aktif.
 */
public final class RaceEngine {

    private enum AvianState {
        GROUNDED,
        TAKING_OFF,
        FLYING,
        WOUNDED_LOSING_FLIGHT,
        WOUNDED_SLOW_FALL,
        BROKEN_FALL
    }

    private static final class Runtime {
        final Set<PotionEffectType> applied = new HashSet<>();
        final Map<String, Long> lastDrain = new HashMap<>();
        boolean visualFire;
        boolean grantedFlight;

        // Ability aktif manual
        long abilityUntil;
        long cooldownUntil;

        // Combat-buff otomatis (mis. Phantera Strength, Cattle Speed II)
        long combatBuffUntil;
        long combatBuffCooldownUntil;

        // Knockback balasan 1x (Cattle)
        long kbWindowUntil;
        boolean kbUsed;

        // Moisture Amphibie
        long lastUpdateMs;
        double moisture = 1.0;
        long rehydrateStartMs;
        boolean rehydratingByWater;
        boolean rehydratingByRain;
        int pvpHitsReceived;
        boolean dryBleeding;
        long lastMoistureDamageMs;
        long lastRehydrateHintMs;

        // Avian elytra-like flight (Eagle, Owl)
        AvianState avianState = AvianState.GROUNDED;
        long avianTakeoffEndMs;
        long avianWoundedStartMs;
        long avianDryUntilMs;
        double avianStaminaSeconds = -1.0;
        long avianStaminaCooldownUntilMs;
        long lastAvianStaminaTickMs;
        long lastStaminaHudMs;
        long lastHeightHintMs;
        boolean modifiedGravity;
    }

    private static final byte DUMMY_GLIDER = 1;
    private static final byte PATCHED_GLIDER = 2;

    private final RaceRP plugin;
    private final RaceManager races;
    private final Conditions cond;
    private final CombatTracker combat;
    private final AvianEspManager esp;
    private final NamespacedKey tempGliderKey;
    private final Map<UUID, Runtime> runtime = new HashMap<>();
    private final Set<UUID> activeAvians = new HashSet<>();

    private int refreshTicks = 40;
    private boolean particles = false;
    private boolean icons = false;

    public RaceEngine(RaceRP plugin, RaceManager races, Conditions cond, CombatTracker combat) {
        this.plugin = plugin;
        this.races = races;
        this.cond = cond;
        this.combat = combat;
        this.esp = new AvianEspManager(plugin);
        this.tempGliderKey = new NamespacedKey(plugin, "temp_glider");
    }

    public void configure(double effectDurationSeconds, boolean showParticles, boolean showIcons) {
        this.refreshTicks = Math.max(20, (int) Math.round(effectDurationSeconds * 20.0));
        this.particles = showParticles;
        this.icons = showIcons;
    }

    // ------------------------------------------------------------------ loop

    public void tickAll() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            update(p);
        }
    }

    public void update(Player p) {
        Runtime rt = runtime.computeIfAbsent(p.getUniqueId(), k -> new Runtime());
        Race race = races.getRace(p);
        GameMode gm = p.getGameMode();
        if (race == null || p.isDead() || gm == GameMode.CREATIVE || gm == GameMode.SPECTATOR) {
            cleanup(p, rt);
            rt.lastUpdateMs = System.currentTimeMillis();
            return;
        }
        long now = System.currentTimeMillis();
        double dtSec = rt.lastUpdateMs == 0L ? 0.0 : Math.max(0.0, Math.min(5.0, (now - rt.lastUpdateMs) / 1000.0));
        rt.lastUpdateMs = now;

        // 1. Efek pasif
        Map<PotionEffectType, Integer> desired = new HashMap<>();
        if (!cond.anyMatch(race.unless(), p)) {
            for (EffectSpec e : race.effects()) {
                if (isActive(e, p)) {
                    desired.merge(e.type(), e.amplifier(), Math::max);
                }
            }
            handlePackEffects(p, race, desired);
        }

        // 2. Combat-buff otomatis (mis. Strength Phantera saat combat PvP)
        handleCombatBuff(p, rt, race.combatBuff(), desired, now);

        // 3. Kemampuan aktif manual (jika ras memilikinya)
        AbilitySpec ab = race.ability();
        if (ab != null && rt.abilityUntil != 0) {
            if (now >= rt.abilityUntil) {
                finishAbility(p, rt, ab, now, "berakhir");
            } else if (ab.cancelOnCombat() && combat.inCombat(p.getUniqueId())) {
                finishAbility(p, rt, ab, now, "terhenti karena combat");
            } else {
                for (EffectSpec e : ab.effects()) {
                    desired.merge(e.type(), e.amplifier(), Math::max);
                }
            }
        }

        // 4. Matikan Slow Falling saat sedang terbang penuh (supaya tidak menyeret turun seperti jatuh)
        //    atau saat sayap Avian patah (terjun bebas).
        if (rt.avianState == AvianState.FLYING
                || rt.avianState == AvianState.WOUNDED_LOSING_FLIGHT
                || rt.avianState == AvianState.BROKEN_FALL) {
            desired.remove(PotionEffectType.SLOW_FALLING);
        }

        applyEffects(p, rt, desired);
        handleDrains(p, rt, race, now);
        handleMoisture(p, rt, race.moisture(), now, dtSec);
        handleFlight(p, rt, race);
        updateAvianWetState(p, rt, race.avianFlight(), now);
    }

    private boolean isActive(EffectSpec e, Player p) {
        return cond.allMatch(e.when(), p) && !cond.anyMatch(e.unless(), p);
    }

    // ------------------------------------------------------------------ efek

    // Night Vision berkedip di vanilla jika durasi < 200 tick (10 detik).
    // Durasi 12 detik mencegah kedip, tetapi tetap langsung dicabut saat keluar area gelap.
    private static final int NIGHT_VISION_REFRESH_TICKS = 240;

    private int durationFor(PotionEffectType type) {
        return type.equals(PotionEffectType.NIGHT_VISION)
                ? Math.max(refreshTicks, NIGHT_VISION_REFRESH_TICKS)
                : refreshTicks;
    }

    private void applyEffects(Player p, Runtime rt, Map<PotionEffectType, Integer> desired) {
        for (Map.Entry<PotionEffectType, Integer> en : desired.entrySet()) {
            PotionEffectType type = en.getKey();
            int amp = en.getValue();
            int targetDuration = durationFor(type);
            PotionEffect current = p.getPotionEffect(type);
            // Jangan menimpa efek eksternal (mis. potion) yang lebih kuat atau lebih lama,
            // bahkan jika tipe efek ini sebelumnya diberikan oleh plugin.
            if (current != null) {
                boolean stronger = current.getAmplifier() > amp;
                boolean longer = current.getAmplifier() == amp && current.getDuration() > targetDuration + 5;
                if (stronger || longer) {
                    rt.applied.remove(type);
                    continue;
                }
            }
            // ambient=false, particles=false, icon=false (default) -> tanpa partikel, tanpa ikon HUD, tanpa suara efek
            p.addPotionEffect(new PotionEffect(type, targetDuration, amp, false, particles, icons));
            rt.applied.add(type);
        }

        Iterator<PotionEffectType> it = rt.applied.iterator();
        while (it.hasNext()) {
            PotionEffectType type = it.next();
            if (!desired.containsKey(type)) {
                PotionEffect current = p.getPotionEffect(type);
                int maxPluginDuration = durationFor(type) + 5;
                // Hanya cabut jika durasinya milik efek plugin ini.
                if (current != null && current.getDuration() <= maxPluginDuration) {
                    p.removePotionEffect(type);
                }
                it.remove();
            }
        }
    }

    // ------------------------------------------------------------------ efek pack / koloni (Canids, Sheep)

    private void handlePackEffects(Player p, Race race, Map<PotionEffectType, Integer> desired) {
        if (race.packEffects().isEmpty()) {
            return;
        }
        boolean inCombat = combat.inCombat(p.getUniqueId());
        for (PackEffectSpec pe : race.packEffects()) {
            if (pe.requireCombat() && !inCombat) {
                continue;
            }
            int others = countNearbySameRace(p, race.id(), pe.radius());
            if (others <= 0) {
                continue;
            }
            int amp;
            if (pe.playersPerLevel() <= 0) {
                amp = pe.baseAmplifier();
            } else {
                int total = others + 1;
                int level = Math.min(pe.maxLevel(), Math.max(1, total / pe.playersPerLevel()));
                amp = pe.baseAmplifier() + level - 1;
            }
            desired.merge(pe.type(), amp, Math::max);
        }
    }

    private int countNearbySameRace(Player p, String raceId, double radius) {
        World w = p.getWorld();
        double radiusSq = radius * radius;
        int count = 0;
        for (Player other : w.getPlayers()) {
            if (other.equals(p) || other.isDead()) {
                continue;
            }
            GameMode gm = other.getGameMode();
            if (gm == GameMode.CREATIVE || gm == GameMode.SPECTATOR) {
                continue;
            }
            Race otherRace = races.getRace(other);
            if (otherRace == null || !otherRace.id().equals(raceId)) {
                continue;
            }
            if (other.getLocation().distanceSquared(p.getLocation()) <= radiusSq) {
                count++;
            }
        }
        return count;
    }

    // ------------------------------------------------------------------ knockback balasan (Cattle)

    /** Dipanggil saat pemain baru memasuki status combat PvP (transisi dari tidak combat -> combat). */
    public void onEnterCombat(Player p) {
        Race race = races.getRace(p);
        if (race == null || race.knockbackCounter() == null) {
            return;
        }
        Runtime rt = runtime.computeIfAbsent(p.getUniqueId(), k -> new Runtime());
        rt.kbWindowUntil = System.currentTimeMillis() + race.knockbackCounter().windowSeconds() * 1000L;
        rt.kbUsed = false;
    }

    /** Dipanggil saat pemain terkena hit dari player lain (PvP). Memicu knockback 1x dalam jendela awal combat. */
    public void tryKnockbackCounter(Player victim, Player attacker) {
        Race race = races.getRace(victim);
        if (race == null || race.knockbackCounter() == null) {
            return;
        }
        KnockbackCounterSpec kb = race.knockbackCounter();
        Runtime rt = runtime.computeIfAbsent(victim.getUniqueId(), k -> new Runtime());
        long now = System.currentTimeMillis();
        if (rt.kbUsed || now > rt.kbWindowUntil) {
            return;
        }
        rt.kbUsed = true;
        Vector dir = attacker.getLocation().toVector().subtract(victim.getLocation().toVector());
        dir.setY(0);
        if (dir.lengthSquared() < 1e-4) {
            dir = attacker.getLocation().getDirection().multiply(-1).setY(0);
        }
        if (dir.lengthSquared() < 1e-4) {
            dir = new Vector(1, 0, 0);
        }
        Vector push = dir.normalize().multiply(kb.horizontal()).setY(kb.vertical());
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (attacker.isOnline() && !attacker.isDead()) {
                attacker.setVelocity(push);
            }
        });
        plugin.actionBar(victim, "<gold>Knockback balasan aktif!");
    }

    // ------------------------------------------------------------------ combat-buff (Phantera)

    private void handleCombatBuff(Player p, Runtime rt, CombatBuffSpec cb,
                                  Map<PotionEffectType, Integer> desired, long now) {
        if (cb == null) {
            return;
        }
        boolean inCombat = combat.inCombat(p.getUniqueId());
        if (rt.combatBuffUntil != 0) {
            if (now >= rt.combatBuffUntil) {
                rt.combatBuffUntil = 0;
                rt.combatBuffCooldownUntil = now + cb.cooldownSeconds() * 1000L;
                plugin.actionBar(p, "<yellow>" + cb.name() + " berakhir. Cooldown " + cb.cooldownSeconds() + " detik.");
            } else if (cb.stopOnCombatEnd() && !inCombat) {
                rt.combatBuffUntil = 0;
                rt.combatBuffCooldownUntil = now + cb.cooldownSeconds() * 1000L;
                plugin.actionBar(p, "<yellow>" + cb.name() + " berhenti (keluar combat). Cooldown " + cb.cooldownSeconds() + " detik.");
            } else {
                for (EffectSpec e : cb.effects()) {
                    desired.merge(e.type(), e.amplifier(), Math::max);
                }
            }
        } else if (inCombat && now >= rt.combatBuffCooldownUntil) {
            rt.combatBuffUntil = now + cb.durationSeconds() * 1000L;
            plugin.actionBar(p, "<green>" + cb.name() + " aktif! (" + cb.durationSeconds() + " detik)");
            for (EffectSpec e : cb.effects()) {
                desired.merge(e.type(), e.amplifier(), Math::max);
            }
        }
    }

    // ------------------------------------------------------------------ drain (Aquatic, dll)

    private void handleDrains(Player p, Runtime rt, Race race, long now) {
        boolean burning = false;
        for (DrainSpec d : race.drains()) {
            if (!cond.allMatch(d.when(), p) || cond.anyMatch(d.unless(), p)) {
                continue;
            }
            burning |= d.visualFire();
            long last = rt.lastDrain.getOrDefault(d.id(), 0L);
            if (now - last >= (long) (d.intervalSeconds() * 1000.0)) {
                rt.lastDrain.put(d.id(), now);
                DamageSource source = DamageSource.builder(d.damageType()).build();
                p.damage(d.damage(), source);
            }
        }
        if (burning != rt.visualFire) {
            p.setVisualFire(burning);
            rt.visualFire = burning;
        }
    }

    // ------------------------------------------------------------------ moisture (Amphibie)

    private void handleMoisture(Player p, Runtime rt, MoistureSpec ms, long now, double dtSec) {
        if (ms == null) {
            return;
        }
        boolean underwater = cond.isUnderwater(p);
        boolean inRain = ms.rainRehydrates() && cond.isInRain(p);

        if (underwater) {
            if (!rt.rehydratingByWater) {
                rt.rehydrateStartMs = now;
                rt.rehydratingByWater = true;
                rt.rehydratingByRain = false;
            }
            double elapsed = (now - rt.rehydrateStartMs) / 1000.0;
            if (elapsed >= ms.rehydrateSeconds()) {
                boolean wasAffected = rt.moisture < 1.0 || rt.dryBleeding || rt.pvpHitsReceived > 0;
                rt.moisture = 1.0;
                rt.pvpHitsReceived = 0;
                rt.dryBleeding = false;
                if (wasAffected && now - rt.lastRehydrateHintMs >= 2000L) {
                    rt.lastRehydrateHintMs = now;
                    plugin.actionBar(p, "<aqua>Tubuhmu kembali lembap!");
                }
            } else if ((rt.moisture <= 0.0 || rt.dryBleeding || rt.moisture < 0.99)
                    && now - rt.lastRehydrateHintMs >= 1000L) {
                rt.lastRehydrateHintMs = now;
                int cur = Math.min((int) Math.ceil(ms.rehydrateSeconds()), (int) elapsed + 1);
                int req = (int) Math.ceil(ms.rehydrateSeconds());
                plugin.actionBar(p, "<aqua>Membasahi tubuh... " + cur + "/" + req + " detik");
            }
        } else if (inRain) {
            if (!rt.rehydratingByRain) {
                rt.rehydrateStartMs = now;
                rt.rehydratingByRain = true;
                rt.rehydratingByWater = false;
            }
            double elapsed = (now - rt.rehydrateStartMs) / 1000.0;
            if (elapsed >= ms.rehydrateSeconds() && (rt.dryBleeding || rt.pvpHitsReceived > 0)) {
                rt.pvpHitsReceived = 0;
                rt.dryBleeding = false;
                if (now - rt.lastRehydrateHintMs >= 2000L) {
                    rt.lastRehydrateHintMs = now;
                    plugin.actionBar(p, "<aqua>Air hujan memulihkan kulitmu!");
                }
            }
        } else {
            rt.rehydrateStartMs = 0L;
            rt.rehydratingByWater = false;
            rt.rehydratingByRain = false;

            if (dtSec > 0.0) {
                double drainPerSec;
                if (cond.isSunlight(p)) {
                    // Terik matahari langsung: moisture berkurang lebih cepat.
                    drainPerSec = ms.sunlightDrainMultiplier() / ms.durationSeconds();
                } else if (cond.isNight(p)) {
                    // Malam hari: lembap dari sekitar (+5 menit bertahan).
                    drainPerSec = 1.0 / (ms.durationSeconds() + ms.nightBonusSeconds());
                } else {
                    drainPerSec = 1.0 / ms.durationSeconds();
                }
                rt.moisture = Math.max(0.0, rt.moisture - drainPerSec * dtSec);
            }
        }

        // Damage kering: terjadi jika moisture habis atau kena 5x hit PvP (berdarah/kering).
        // Berhenti jika kepala menyelam 5 detik (sudah reset di atas) atau sedang terkena hujan langsung.
        boolean shouldDamage = !inRain && (rt.moisture <= 0.0 || rt.dryBleeding);
        if (shouldDamage && now - rt.lastMoistureDamageMs >= (long) (ms.damageIntervalSeconds() * 1000.0)) {
            rt.lastMoistureDamageMs = now;
            DamageSource source = DamageSource.builder(DamageType.STARVE).build();
            p.damage(ms.damage(), source);
        }
    }

    /** Dipanggil saat pemain terkena hit dari player lain (PvP). */
    public void onPvpHitReceived(Player victim) {
        Race race = races.getRace(victim);
        if (race == null || race.moisture() == null) {
            return;
        }
        MoistureSpec ms = race.moisture();
        Runtime rt = runtime.computeIfAbsent(victim.getUniqueId(), k -> new Runtime());
        if (rt.dryBleeding) {
            return;
        }
        rt.pvpHitsReceived++;
        if (rt.pvpHitsReceived >= ms.hitThreshold()) {
            rt.dryBleeding = true;
            rt.lastMoistureDamageMs = 0L;
            plugin.actionBar(victim, "<red>Kulitmu mengering dan berdarah! Berendam di air 5 detik atau hujan!");
        }
    }

    // ------------------------------------------------------------------ terbang

    private void handleFlight(Player p, Runtime rt, Race race) {
        FlightSpec f = race.flight();
        boolean wants = f != null && f.enabled() && !cond.anyMatch(f.unless(), p);
        if (wants) {
            if (!p.getAllowFlight()) {
                p.setAllowFlight(true);
                rt.grantedFlight = true;
            }
        } else if (rt.grantedFlight) {
            if (p.isFlying()) {
                p.setFlying(false);
            }
            p.setAllowFlight(false);
            rt.grantedFlight = false;
        }
    }

    // ------------------------------------------------------------------ kemampuan aktif

    public void activateAbility(Player p) {
        Race race = races.getRace(p);
        if (race == null || race.ability() == null) {
            plugin.send(p, "<red>Rasmu tidak punya kemampuan aktif.");
            return;
        }
        AbilitySpec ab = race.ability();
        Runtime rt = runtime.computeIfAbsent(p.getUniqueId(), k -> new Runtime());
        long now = System.currentTimeMillis();

        if (rt.abilityUntil != 0) {
            plugin.actionBar(p, "<yellow>" + ab.name() + " sedang aktif.");
            return;
        }
        if (now < rt.cooldownUntil) {
            long left = (rt.cooldownUntil - now + 999) / 1000;
            plugin.actionBar(p, "<red>" + ab.name() + " cooldown " + left + " detik.");
            return;
        }
        if (ab.cancelOnCombat() && combat.inCombat(p.getUniqueId())) {
            plugin.actionBar(p, "<red>" + ab.name() + " tidak bisa dipakai saat combat.");
            return;
        }
        rt.abilityUntil = now + ab.durationSeconds() * 1000L;
        plugin.actionBar(p, "<green>" + ab.name() + " aktif! (" + ab.durationSeconds() + " detik)");
        update(p);
    }

    private void finishAbility(Player p, Runtime rt, AbilitySpec ab, long now, String reason) {
        rt.abilityUntil = 0;
        rt.cooldownUntil = now + ab.cooldownSeconds() * 1000L;
        plugin.actionBar(p, "<yellow>" + ab.name() + " " + reason + ". Cooldown " + ab.cooldownSeconds() + " detik.");
    }

    // ------------------------------------------------------------------ status (/ras info)

    public String abilityStatus(Player p) {
        Race race = races.getRace(p);
        if (race == null || race.ability() == null) {
            return null;
        }
        Runtime rt = runtime.get(p.getUniqueId());
        if (rt == null) {
            return "siap";
        }
        long now = System.currentTimeMillis();
        if (rt.abilityUntil != 0) {
            return "aktif (" + ((rt.abilityUntil - now + 999) / 1000) + " detik lagi)";
        }
        if (now < rt.cooldownUntil) {
            return "cooldown (" + ((rt.cooldownUntil - now + 999) / 1000) + " detik lagi)";
        }
        return "siap";
    }

    public String combatBuffStatus(Player p) {
        Race race = races.getRace(p);
        if (race == null || race.combatBuff() == null) {
            return null;
        }
        Runtime rt = runtime.get(p.getUniqueId());
        if (rt == null) {
            return "siap (aktif saat combat PvP)";
        }
        long now = System.currentTimeMillis();
        if (rt.combatBuffUntil != 0) {
            return "aktif (" + ((rt.combatBuffUntil - now + 999) / 1000) + " detik lagi)";
        }
        if (now < rt.combatBuffCooldownUntil) {
            return "cooldown (" + ((rt.combatBuffCooldownUntil - now + 999) / 1000) + " detik lagi)";
        }
        return "siap (aktif saat combat PvP)";
    }

    public String moistureStatus(Player p) {
        Race race = races.getRace(p);
        if (race == null || race.moisture() == null) {
            return null;
        }
        MoistureSpec ms = race.moisture();
        Runtime rt = runtime.get(p.getUniqueId());
        if (rt == null) {
            return "100% | Hit PvP: 0/" + ms.hitThreshold();
        }
        String pct = String.format(Locale.ROOT, "%.0f%%", rt.moisture * 100.0);
        String state = rt.dryBleeding ? " (kering/berdarah!)"
                : rt.moisture <= 0.0 ? " (kering!)"
                : rt.rehydratingByWater ? " (menyelam)"
                : rt.rehydratingByRain ? " (kena hujan)"
                : "";
        return pct + state + " | Hit PvP: " + rt.pvpHitsReceived + "/" + ms.hitThreshold();
    }

    public String packStatus(Player p) {
        Race race = races.getRace(p);
        if (race == null || race.packEffects().isEmpty()) {
            return null;
        }
        PackEffectSpec pe = race.packEffects().get(0);
        int others = countNearbySameRace(p, race.id(), pe.radius());
        int total = others + 1;
        String base = total + " pemain dalam radius " + ((int) pe.radius()) + " blok";
        if (others <= 0) {
            return base + " (sendirian - efek mati)";
        }
        if (pe.playersPerLevel() > 0) {
            int level = Math.min(pe.maxLevel(), Math.max(1, total / pe.playersPerLevel()));
            return base + " (aktif, Lv " + (pe.baseAmplifier() + level) + "/" + pe.maxLevel() + ")";
        }
        if (pe.requireCombat() && !combat.inCombat(p.getUniqueId())) {
            return base + " (siap - aktif saat combat PvP)";
        }
        return base + " (aktif)";
    }

    public String knockbackStatus(Player p) {
        Race race = races.getRace(p);
        if (race == null || race.knockbackCounter() == null) {
            return null;
        }
        Runtime rt = runtime.get(p.getUniqueId());
        if (rt == null || !combat.inCombat(p.getUniqueId())) {
            return "siap (saat masuk combat PvP)";
        }
        long now = System.currentTimeMillis();
        if (rt.kbUsed) {
            return "terpakai (reset saat keluar combat)";
        }
        if (now <= rt.kbWindowUntil) {
            return "aktif (" + ((rt.kbWindowUntil - now + 999) / 1000) + " detik tersisa)";
        }
        return "habis waktu (reset saat keluar combat)";
    }

    public String avianStatus(Player p) {
        Race race = races.getRace(p);
        if (race == null || race.avianFlight() == null) {
            return null;
        }
        Runtime rt = runtime.get(p.getUniqueId());
        AvianFlightSpec spec = race.avianFlight();
        long now = System.currentTimeMillis();
        String staminaText;
        if (rt == null) {
            staminaText = "stamina " + formatSeconds(spec.maxStaminaSeconds());
        } else if (rt.avianStaminaCooldownUntilMs > now) {
            long left = (rt.avianStaminaCooldownUntilMs - now + 999) / 1000;
            staminaText = "cooldown stamina " + formatSeconds(left);
        } else {
            double rem = rt.avianStaminaSeconds < 0.0 ? spec.maxStaminaSeconds() : rt.avianStaminaSeconds;
            staminaText = "stamina " + formatSeconds(rem);
        }
        if (rt == null || rt.avianState == AvianState.GROUNDED) {
            if (cond.isInWater(p) || cond.isInRain(p)) {
                return "darat (basah - tidak bisa terbang | " + staminaText + ")";
            }
            if (rt != null && now < rt.avianDryUntilMs) {
                long left = (rt.avianDryUntilMs - now + 999) / 1000;
                return "darat (mengering " + left + " detik | " + staminaText + ")";
            }
            if (rt != null && rt.avianStaminaCooldownUntilMs > now) {
                return "darat (" + staminaText + ")";
            }
            if (combat.inCombat(p.getUniqueId())) {
                return "darat (terkunci combat " + combat.remainingCombatSeconds(p.getUniqueId()) + " detik | " + staminaText + ")";
            }
            return "siap (Shift + lompat | " + staminaText + ")";
        }
        return switch (rt.avianState) {
            case TAKING_OFF -> "lepas landas (" + staminaText + ")";
            case FLYING -> "terbang" + (spec.espRadius() > 0 ? " + ESP aktif" : "") + " (" + staminaText + ")";
            case WOUNDED_LOSING_FLIGHT -> "terluka (speed -50%, kehilangan daya terbang | " + staminaText + ")";
            case WOUNDED_SLOW_FALL -> "terluka / basah / lelah (slow falling | " + staminaText + ")";
            case BROKEN_FALL -> "sayap patah (terjun bebas! | " + staminaText + ")";
            case GROUNDED -> "siap (" + staminaText + ")";
        };
    }

    // ------------------------------------------------------------------ terbang gaya elytra (Avian: Eagle, Owl)

    private void syncAvianStaminaRecovery(Player p, Runtime rt, AvianFlightSpec spec, long now) {
        if (spec == null) {
            return;
        }
        if (rt.avianStaminaSeconds < 0.0) {
            rt.avianStaminaSeconds = spec.maxStaminaSeconds();
        }
        if (rt.avianStaminaCooldownUntilMs != 0L && now >= rt.avianStaminaCooldownUntilMs) {
            rt.avianStaminaCooldownUntilMs = 0L;
            rt.avianStaminaSeconds = spec.maxStaminaSeconds();
            plugin.actionBar(p, "<green>Stamina terbang pulih penuh (" + formatSeconds(spec.maxStaminaSeconds()) + ")!");
        }
    }

    private static String formatSeconds(double seconds) {
        long total = Math.max(0L, (long) Math.ceil(seconds));
        long mins = total / 60;
        long secs = total % 60;
        if (mins > 0) {
            return mins + "m " + secs + "d";
        }
        return secs + "d";
    }

    private void updateAvianWetState(Player p, Runtime rt, AvianFlightSpec spec, long now) {
        if (spec == null) {
            return;
        }
        syncAvianStaminaRecovery(p, rt, spec, now);
        if (spec.wetDrySeconds() <= 0.0) {
            return;
        }
        boolean inWater = cond.isInWater(p);
        boolean inRain = cond.isInRain(p);
        if (inWater || inRain) {
            rt.avianDryUntilMs = now + (long) (spec.wetDrySeconds() * 1000.0);
            if (inRain && (rt.avianState == AvianState.TAKING_OFF || rt.avianState == AvianState.FLYING
                    || rt.avianState == AvianState.WOUNDED_LOSING_FLIGHT)) {
                dropAvianBecauseWet(p, rt);
            }
        }
    }

    private void restoreAvianGravity(Player p, Runtime rt) {
        if (rt.modifiedGravity) {
            p.setGravity(true);
            rt.modifiedGravity = false;
        }
    }

    /**
     * Memberi komponen GLIDER sementara pada slot chestplate agar client benar-benar
     * mempertahankan pose terbang elytra (seperti pakai roket) tanpa mengayun tangan/kaki.
     * Tidak menampilkan model sayap elytra vanilla sehingga cocok untuk rig Figura.
     */
    private void enableTempGlider(Player p) {
        PlayerInventory inv = p.getInventory();
        ItemStack chest = inv.getChestplate();
        if (chest == null || chest.getType().isAir()) {
            ItemStack dummy = new ItemStack(Material.FEATHER);
            ItemMeta meta = dummy.getItemMeta();
            if (meta != null) {
                meta.setHideTooltip(true);
                meta.getPersistentDataContainer().set(tempGliderKey, PersistentDataType.BYTE, DUMMY_GLIDER);
                dummy.setItemMeta(meta);
            }
            dummy.setData(DataComponentTypes.EQUIPPABLE, Equippable.equippable(EquipmentSlot.CHEST)
                    .equipSound(Key.key("minecraft:intentionally_empty"))
                    .damageOnHurt(false)
                    .swappable(false)
                    .dispensable(false)
                    .equipOnInteract(false)
                    .build());
            dummy.setData(DataComponentTypes.GLIDER);
            inv.setChestplate(dummy);
        } else if (!chest.hasData(DataComponentTypes.GLIDER)) {
            ItemMeta meta = chest.getItemMeta();
            if (meta != null) {
                meta.getPersistentDataContainer().set(tempGliderKey, PersistentDataType.BYTE, PATCHED_GLIDER);
                chest.setItemMeta(meta);
            }
            chest.setData(DataComponentTypes.GLIDER);
            inv.setChestplate(chest);
        }
    }

    private void disableTempGlider(Player p) {
        PlayerInventory inv = p.getInventory();
        ItemStack chest = inv.getChestplate();
        if (chest == null || chest.getType().isAir()) {
            return;
        }
        byte tag = tempGliderTag(chest);
        if (tag == DUMMY_GLIDER) {
            inv.setChestplate(null);
        } else if (tag == PATCHED_GLIDER) {
            stripPatchedGlider(chest);
            inv.setChestplate(chest);
        }
    }

    public byte tempGliderTag(ItemStack item) {
        if (item == null || item.getType().isAir()) {
            return 0;
        }
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return 0;
        }
        Byte val = meta.getPersistentDataContainer().get(tempGliderKey, PersistentDataType.BYTE);
        return val == null ? 0 : val;
    }

    public void stripPatchedGlider(ItemStack item) {
        if (item == null || item.getType().isAir()) {
            return;
        }
        item.unsetData(DataComponentTypes.GLIDER);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.getPersistentDataContainer().remove(tempGliderKey);
            item.setItemMeta(meta);
        }
    }

    /** Membersihkan sisa temp glider dari seluruh inventory (aman setelah crash/death/quit). */
    public void scrubTempGliders(Player p) {
        PlayerInventory inv = p.getInventory();
        for (int i = 0; i < inv.getSize(); i++) {
            ItemStack item = inv.getItem(i);
            byte tag = tempGliderTag(item);
            if (tag == DUMMY_GLIDER) {
                inv.setItem(i, null);
            } else if (tag == PATCHED_GLIDER) {
                stripPatchedGlider(item);
                inv.setItem(i, item);
            }
        }
        disableTempGlider(p);
    }

    private void removePluginSlowFalling(Player p, Runtime rt) {
        PotionEffect sf = p.getPotionEffect(PotionEffectType.SLOW_FALLING);
        if (sf != null && sf.getDuration() <= durationFor(PotionEffectType.SLOW_FALLING) + 5) {
            p.removePotionEffect(PotionEffectType.SLOW_FALLING);
            rt.applied.remove(PotionEffectType.SLOW_FALLING);
        }
    }

    private void dropAvianBecauseWet(Player p, Runtime rt) {
        rt.avianState = AvianState.WOUNDED_SLOW_FALL;
        rt.lastAvianStaminaTickMs = 0L;
        restoreAvianGravity(p, rt);
        disableTempGlider(p);
        clearTempJumpBoost(p);
        if (p.isGliding()) {
            p.setGliding(false);
        }
        esp.clearViewer(p.getUniqueId());
        plugin.actionBar(p, "<aqua>Sayapmu basah! Tidak bisa terbang sampai kering 15 detik.");
    }

    private boolean consumeAvianStamina(Player p, Runtime rt, AvianFlightSpec spec, long now) {
        syncAvianStaminaRecovery(p, rt, spec, now);
        double dt = rt.lastAvianStaminaTickMs == 0L ? 0.0
                : Math.max(0.0, Math.min(1.0, (now - rt.lastAvianStaminaTickMs) / 1000.0));
        rt.lastAvianStaminaTickMs = now;
        rt.avianStaminaSeconds = Math.max(0.0, rt.avianStaminaSeconds - dt);

        if (rt.avianStaminaSeconds <= 0.0) {
            rt.avianStaminaCooldownUntilMs = now + (long) (spec.staminaCooldownSeconds() * 1000.0);
            rt.avianState = AvianState.WOUNDED_SLOW_FALL;
            rt.lastAvianStaminaTickMs = 0L;
            restoreAvianGravity(p, rt);
            disableTempGlider(p);
            clearTempJumpBoost(p);
            if (p.isGliding()) {
                p.setGliding(false);
            }
            esp.clearViewer(p.getUniqueId());
            plugin.actionBar(p, "<red>Stamina terbang habis! Cooldown " + formatSeconds(spec.staminaCooldownSeconds()) + ".");
            return false;
        }
        if (now - rt.lastStaminaHudMs >= 1000L && now - rt.lastHeightHintMs >= 2000L) {
            rt.lastStaminaHudMs = now;
            String color = rt.avianStaminaSeconds <= 15.0 ? "<red>" : "<aqua>";
            plugin.actionBar(p, color + "Stamina terbang: " + formatSeconds(rt.avianStaminaSeconds));
        }
        return true;
    }

    /** Dipanggil saat pemain melompat. Jika Avian + sneaking + kering + punya stamina + tidak combat -> lepas landas. */
    public void onAvianJump(Player p) {
        Race race = races.getRace(p);
        if (race == null || race.avianFlight() == null) {
            return;
        }
        GameMode gm = p.getGameMode();
        if (p.isDead() || gm == GameMode.CREATIVE || gm == GameMode.SPECTATOR) {
            return;
        }
        if (!p.isSneaking()) {
            return;
        }
        Runtime rt = runtime.computeIfAbsent(p.getUniqueId(), k -> new Runtime());
        if (rt.avianState == AvianState.TAKING_OFF
                || rt.avianState == AvianState.FLYING
                || rt.avianState == AvianState.WOUNDED_LOSING_FLIGHT) {
            return;
        }
        if (rt.avianState == AvianState.BROKEN_FALL) {
            plugin.actionBar(p, "<red>Sayapmu rusak! Kamu tidak bisa terbang sebelum mendarat.");
            return;
        }
        AvianFlightSpec spec = race.avianFlight();
        long now = System.currentTimeMillis();
        syncAvianStaminaRecovery(p, rt, spec, now);
        if (rt.avianStaminaCooldownUntilMs > now) {
            long left = (rt.avianStaminaCooldownUntilMs - now + 999) / 1000;
            plugin.actionBar(p, "<red>Stamina terbang sedang cooldown! (" + formatSeconds(left) + " lagi)");
            return;
        }
        if (rt.avianStaminaSeconds <= 0.0) {
            rt.avianStaminaCooldownUntilMs = now + (long) (spec.staminaCooldownSeconds() * 1000.0);
            plugin.actionBar(p, "<red>Stamina terbang habis! Cooldown " + formatSeconds(spec.staminaCooldownSeconds()) + ".");
            return;
        }
        if (spec.wetDrySeconds() > 0.0) {
            if (cond.isInWater(p) || cond.isInRain(p)) {
                rt.avianDryUntilMs = now + (long) (spec.wetDrySeconds() * 1000.0);
                plugin.actionBar(p, "<aqua>Sayapmu basah! Tidak bisa terbang di air atau hujan.");
                return;
            }
            if (now < rt.avianDryUntilMs) {
                long left = (rt.avianDryUntilMs - now + 999) / 1000;
                plugin.actionBar(p, "<aqua>Sayapmu masih basah! Tunggu kering " + left + " detik.");
                return;
            }
        } else if (cond.isInWater(p)) {
            return;
        }
        if (combat.inCombat(p.getUniqueId())) {
            long left = combat.remainingCombatSeconds(p.getUniqueId());
            plugin.actionBar(p, "<red>Tidak bisa terbang saat combat! (" + left + " detik lagi)");
            return;
        }

        rt.avianState = AvianState.TAKING_OFF;
        rt.avianTakeoffEndMs = now + 200L;
        activeAvians.add(p.getUniqueId());

        // Jump Boost V sementara khusus untuk pelontaran saat lepas landas
        p.addPotionEffect(new PotionEffect(PotionEffectType.JUMP_BOOST, 15, spec.takeoffJumpAmplifier(), false, particles, false));
        Vector forward = p.getLocation().getDirection().setY(0);
        if (forward.lengthSquared() > 1e-4) {
            forward.normalize().multiply(spec.takeoffForwardBoost());
        }
        Vector launch = forward.setY(spec.takeoffUpwardBoost());
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (p.isOnline() && !p.isDead() && rt.avianState == AvianState.TAKING_OFF) {
                p.setVelocity(launch);
            }
        });
    }

    /** Loop cepat (2 tick) untuk fisika terbang gaya elytra & ESP Eagle. */
    public void tickAvianFlight() {
        if (activeAvians.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        for (UUID id : new ArrayList<>(activeAvians)) {
            Player p = Bukkit.getPlayer(id);
            Runtime rt = runtime.get(id);
            if (p == null || !p.isOnline() || rt == null) {
                activeAvians.remove(id);
                esp.clearViewer(id);
                continue;
            }
            Race race = races.getRace(p);
            GameMode gm = p.getGameMode();
            if (race == null || race.avianFlight() == null || p.isDead()
                    || gm == GameMode.CREATIVE || gm == GameMode.SPECTATOR) {
                stopAvianFlight(p, rt, true);
                continue;
            }
            AvianFlightSpec spec = race.avianFlight();
            switch (rt.avianState) {
                case GROUNDED -> {
                    activeAvians.remove(id);
                    esp.clearViewer(id);
                }
                case TAKING_OFF -> {
                    if (now >= rt.avianTakeoffEndMs) {
                        clearTempJumpBoost(p);
                        if (combat.inCombat(id) || p.isOnGround() || cond.isInWater(p)) {
                            stopAvianFlight(p, rt, false);
                        } else {
                            rt.avianState = AvianState.FLYING;
                            rt.lastAvianStaminaTickMs = now;
                            removePluginSlowFalling(p, rt);
                            enableTempGlider(p);
                            p.setGravity(false);
                            rt.modifiedGravity = true;
                            p.setGliding(true);
                            p.setFallDistance(0.0f);
                            // Dorongan awal seperti roket elytra saat mulai meluncur
                            Vector boost = p.getLocation().getDirection().normalize().multiply(spec.maxSpeed());
                            p.setVelocity(boost);
                        }
                    }
                }
                case FLYING -> {
                    if (p.isOnGround() || cond.isInWater(p)) {
                        if (cond.isInWater(p) && spec.wetDrySeconds() > 0.0) {
                            rt.avianDryUntilMs = now + (long) (spec.wetDrySeconds() * 1000.0);
                        }
                        stopAvianFlight(p, rt, true);
                        continue;
                    }
                    if (spec.wetDrySeconds() > 0.0 && cond.isInRain(p)) {
                        rt.avianDryUntilMs = now + (long) (spec.wetDrySeconds() * 1000.0);
                        dropAvianBecauseWet(p, rt);
                        continue;
                    }
                    if (!consumeAvianStamina(p, rt, spec, now)) {
                        continue;
                    }
                    if (!p.isGliding()) {
                        p.setGliding(true);
                    }
                    if (p.isSprinting()) {
                        p.setSprinting(false);
                    }
                    p.setFallDistance(0.0f);
                    applyAvianGlideVelocity(p, rt, spec, spec.maxSpeed(), 0.0, now);
                    if (spec.espRadius() > 0.0) {
                        esp.update(p, spec.espRadius());
                    }
                }
                case WOUNDED_LOSING_FLIGHT -> {
                    if (p.isOnGround() || cond.isInWater(p)) {
                        if (cond.isInWater(p) && spec.wetDrySeconds() > 0.0) {
                            rt.avianDryUntilMs = now + (long) (spec.wetDrySeconds() * 1000.0);
                        }
                        stopAvianFlight(p, rt, true);
                        continue;
                    }
                    if (spec.wetDrySeconds() > 0.0 && cond.isInRain(p)) {
                        rt.avianDryUntilMs = now + (long) (spec.wetDrySeconds() * 1000.0);
                        dropAvianBecauseWet(p, rt);
                        continue;
                    }
                    if (!consumeAvianStamina(p, rt, spec, now)) {
                        continue;
                    }
                    double progress = (now - rt.avianWoundedStartMs) / (spec.woundedGlideSeconds() * 1000.0);
                    if (progress >= 1.0) {
                        rt.avianState = AvianState.WOUNDED_SLOW_FALL;
                        rt.lastAvianStaminaTickMs = 0L;
                        restoreAvianGravity(p, rt);
                        disableTempGlider(p);
                        p.setGliding(false);
                        esp.clearViewer(id);
                        plugin.actionBar(p, "<yellow>Daya terbang habis! Beralih ke Slow Falling.");
                    } else {
                        if (!p.isGliding()) {
                            p.setGliding(true);
                        }
                        if (p.isSprinting()) {
                            p.setSprinting(false);
                        }
                        p.setFallDistance(0.0f);
                        double startSpeed = spec.maxSpeed() * spec.woundedSpeedMultiplier();
                        double speed = startSpeed * (1.0 - 0.75 * progress);
                        double sinkBias = -0.06 - 0.16 * progress;
                        applyAvianGlideVelocity(p, rt, spec, speed, sinkBias, now);
                        if (spec.espRadius() > 0.0) {
                            esp.update(p, spec.espRadius());
                        }
                    }
                }
                case WOUNDED_SLOW_FALL, BROKEN_FALL -> {
                    if (p.isOnGround() || cond.isInWater(p)) {
                        if (cond.isInWater(p) && spec.wetDrySeconds() > 0.0) {
                            rt.avianDryUntilMs = now + (long) (spec.wetDrySeconds() * 1000.0);
                        }
                        stopAvianFlight(p, rt, true);
                    }
                }
            }
        }
    }

    private void applyAvianGlideVelocity(Player p, Runtime rt, AvianFlightSpec spec,
                                         double speed, double sinkBias, long now) {
        Input input = p.getCurrentInput();
        boolean pressingForward = input.isForward();
        boolean pressingBackward = input.isBackward();
        boolean pressingSneak = input.isSneak() || p.isSneaking();

        Vector target;
        boolean hovering = !pressingForward && !pressingBackward;
        if (hovering) {
            // Tidak menekan W atau S: diam di tempat ("ngepak di tempat") dan turun sangat lambat
            double hoverY = pressingSneak ? -0.15 : Math.min(-spec.hoverSinkSpeed(), sinkBias);
            target = new Vector(0.0, hoverY, 0.0);
        } else {
            double dirMult = pressingForward ? 1.0 : -0.5;
            target = p.getLocation().getDirection().normalize().multiply(speed * dirMult);
            if (pressingSneak) {
                target.multiply(0.5);
                target.setY(Math.min(target.getY(), -0.15));
            } else if (sinkBias < 0.0) {
                target.setY(Math.min(target.getY(), sinkBias));
            }
        }

        double maxY = averageSurfaceY(p.getLocation()) + spec.maxHeightAboveSurface();
        if (p.getLocation().getY() > maxY) {
            double over = p.getLocation().getY() - maxY;
            target.setY(Math.min(target.getY(), over > 3.0 ? -0.35 : -0.12));
            if (now - rt.lastHeightHintMs >= 2000L) {
                rt.lastHeightHintMs = now;
                plugin.actionBar(p, "<yellow>Batas ketinggian terbang tercapai ("
                        + (int) spec.maxHeightAboveSurface() + " blok dari permukaan).");
            }
        }

        if (hovering) {
            Vector prev = p.getVelocity();
            // Redam gerak horizontal cepat supaya benar-benar diam di tempat, dan jaga turun sangat pelan
            double vx = Math.abs(prev.getX()) < 0.01 ? 0.0 : prev.getX() * 0.25;
            double vz = Math.abs(prev.getZ()) < 0.01 ? 0.0 : prev.getZ() * 0.25;
            p.setVelocity(new Vector(vx, target.getY(), vz));
            return;
        }

        // Formula dorongan seperti roket elytra vanilla: meluncur lurus mengikuti arah pandang tanpa turun
        Vector cur = p.getVelocity();
        Vector vel = new Vector(
                cur.getX() + (target.getX() - cur.getX()) * 0.5,
                cur.getY() + (target.getY() - cur.getY()) * 0.5,
                cur.getZ() + (target.getZ() - cur.getZ()) * 0.5);
        p.setVelocity(vel);
    }

    /** Menghitung rata-rata Y permukaan di sekitar pemain (hanya chunk yang sudah termuat). */
    private static double averageSurfaceY(Location loc) {
        World w = loc.getWorld();
        int bx = loc.getBlockX();
        int bz = loc.getBlockZ();
        int[][] offsets = {{0, 0}, {8, 0}, {-8, 0}, {0, 8}, {0, -8}};
        double sum = 0.0;
        int count = 0;
        for (int[] off : offsets) {
            int x = bx + off[0];
            int z = bz + off[1];
            if (!w.isChunkLoaded(x >> 4, z >> 4)) {
                continue;
            }
            sum += w.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
            count++;
        }
        return count == 0 ? loc.getY() : sum / count;
    }

    /** Mencegah Minecraft mematikan pose elytra saat terbang tanpa item elytra. */
    public boolean shouldCancelGlideToggle(Player p, boolean becomingGliding) {
        if (becomingGliding) {
            return false;
        }
        Runtime rt = runtime.get(p.getUniqueId());
        return rt != null && (rt.avianState == AvianState.FLYING || rt.avianState == AvianState.WOUNDED_LOSING_FLIGHT);
    }

    /** Dipanggil saat Avian terkena hit dari player lain (PvP). */
    public void onAvianPvpHit(Player victim) {
        Race race = races.getRace(victim);
        if (race == null || race.avianFlight() == null) {
            return;
        }
        Runtime rt = runtime.get(victim.getUniqueId());
        if (rt == null) {
            return;
        }
        switch (rt.avianState) {
            case TAKING_OFF -> stopAvianFlight(victim, rt, false);
            case FLYING -> {
                rt.avianState = AvianState.WOUNDED_LOSING_FLIGHT;
                rt.avianWoundedStartMs = System.currentTimeMillis();
                restoreAvianGravity(victim, rt);
                plugin.actionBar(victim, "<yellow>Sayap terkena hit! Kecepatan -50%, perlahan kehilangan daya terbang...");
            }
            case WOUNDED_LOSING_FLIGHT, WOUNDED_SLOW_FALL -> {
                rt.avianState = AvianState.BROKEN_FALL;
                rt.lastAvianStaminaTickMs = 0L;
                restoreAvianGravity(victim, rt);
                disableTempGlider(victim);
                victim.setGliding(false);
                esp.clearViewer(victim.getUniqueId());
                removePluginSlowFalling(victim, rt);
                plugin.actionBar(victim, "<red>Sayap rusak! Slow Falling hilang — kamu terjun bebas!");
            }
            default -> {
            }
        }
    }

    private void stopAvianFlight(Player p, Runtime rt, boolean resetFall) {
        rt.avianState = AvianState.GROUNDED;
        rt.lastAvianStaminaTickMs = 0L;
        restoreAvianGravity(p, rt);
        disableTempGlider(p);
        activeAvians.remove(p.getUniqueId());
        esp.clearViewer(p.getUniqueId());
        clearTempJumpBoost(p);
        if (p.isGliding()) {
            p.setGliding(false);
        }
        if (resetFall) {
            p.setFallDistance(0.0f);
        }
    }

    private void clearTempJumpBoost(Player p) {
        PotionEffect jb = p.getPotionEffect(PotionEffectType.JUMP_BOOST);
        if (jb != null && jb.getDuration() <= 20) {
            p.removePotionEffect(PotionEffectType.JUMP_BOOST);
        }
    }

    public void removeEspTarget(UUID targetId) {
        esp.removeTarget(targetId);
    }

    // ------------------------------------------------------------------ bersih-bersih

    private void cleanup(Player p, Runtime rt) {
        if (rt.avianState != AvianState.GROUNDED) {
            stopAvianFlight(p, rt, false);
        } else {
            restoreAvianGravity(p, rt);
            disableTempGlider(p);
            activeAvians.remove(p.getUniqueId());
            esp.clearViewer(p.getUniqueId());
        }
        if (!rt.applied.isEmpty()) {
            for (PotionEffectType type : rt.applied) {
                PotionEffect current = p.getPotionEffect(type);
                if (current != null && current.getDuration() <= durationFor(type) + 5) {
                    p.removePotionEffect(type);
                }
            }
            rt.applied.clear();
        }
        if (rt.visualFire) {
            p.setVisualFire(false);
            rt.visualFire = false;
        }
        if (rt.grantedFlight) {
            GameMode gm = p.getGameMode();
            if (gm == GameMode.SURVIVAL || gm == GameMode.ADVENTURE) {
                if (p.isFlying()) {
                    p.setFlying(false);
                }
                p.setAllowFlight(false);
            }
            rt.grantedFlight = false;
        }
    }

    /** Menghapus semua efek buatan plugin dan seluruh status runtime ras pemain ini. */
    public void reset(Player p) {
        esp.removeTarget(p.getUniqueId());
        Runtime rt = runtime.remove(p.getUniqueId());
        if (rt != null) {
            cleanup(p, rt);
        } else {
            activeAvians.remove(p.getUniqueId());
            esp.clearViewer(p.getUniqueId());
        }
    }

    public void resetAll() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            reset(p);
        }
        esp.clearAll();
        activeAvians.clear();
    }
}
