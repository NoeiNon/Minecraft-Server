package com.noeinon.racerp;

import com.noeinon.racerp.Race.AbilitySpec;
import com.noeinon.racerp.Race.CombatBuffSpec;
import com.noeinon.racerp.Race.DrainSpec;
import com.noeinon.racerp.Race.EffectSpec;
import com.noeinon.racerp.Race.FlightSpec;
import com.noeinon.racerp.Race.KnockbackCounterSpec;
import com.noeinon.racerp.Race.MoistureSpec;
import com.noeinon.racerp.Race.PackEffectSpec;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.World;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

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
    }

    private final RaceRP plugin;
    private final RaceManager races;
    private final Conditions cond;
    private final CombatTracker combat;
    private final Map<UUID, Runtime> runtime = new HashMap<>();

    private int refreshTicks = 40;
    private boolean particles = false;

    public RaceEngine(RaceRP plugin, RaceManager races, Conditions cond, CombatTracker combat) {
        this.plugin = plugin;
        this.races = races;
        this.cond = cond;
        this.combat = combat;
    }

    public void configure(double effectDurationSeconds, boolean showParticles) {
        this.refreshTicks = Math.max(20, (int) Math.round(effectDurationSeconds * 20.0));
        this.particles = showParticles;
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

        applyEffects(p, rt, desired);
        handleDrains(p, rt, race, now);
        handleMoisture(p, rt, race.moisture(), now, dtSec);
        handleFlight(p, rt, race);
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
            // ambient=false, particles=configurable (default false), icon=true -> tanpa suara efek
            p.addPotionEffect(new PotionEffect(type, targetDuration, amp, false, particles, true));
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

    // ------------------------------------------------------------------ bersih-bersih

    private void cleanup(Player p, Runtime rt) {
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
        Runtime rt = runtime.remove(p.getUniqueId());
        if (rt != null) {
            cleanup(p, rt);
        }
    }

    public void resetAll() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            reset(p);
        }
    }
}
