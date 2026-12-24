package com.noeinon.racerp;

import com.noeinon.racerp.Race.AbilitySpec;
import com.noeinon.racerp.Race.DrainSpec;
import com.noeinon.racerp.Race.EffectSpec;
import com.noeinon.racerp.Race.FlightSpec;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Inti logika: tiap beberapa tick, menghitung efek apa yang seharusnya aktif untuk
 * tiap pemain, lalu menerapkan efek, debuff (drain), terbang, dan kemampuan aktif.
 */
public final class RaceEngine {

    private static final class Runtime {
        final Set<PotionEffectType> applied = new HashSet<>();
        final Map<String, Long> lastDrain = new HashMap<>();
        boolean visualFire;
        boolean grantedFlight;
        long abilityUntil;
        long cooldownUntil;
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

    public void configure(int tickInterval, boolean showParticles) {
        this.refreshTicks = Math.max(40, tickInterval * 4);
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
            return;
        }
        long now = System.currentTimeMillis();

        // 1. Efek pasif
        Map<PotionEffectType, Integer> desired = new HashMap<>();
        if (!cond.anyMatch(race.unless(), p)) {
            for (EffectSpec e : race.effects()) {
                if (isActive(e, p)) {
                    desired.merge(e.type(), e.amplifier(), Math::max);
                }
            }
        }

        // 2. Kemampuan aktif (Rush, dll)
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
        handleFlight(p, rt, race);
    }

    private boolean isActive(EffectSpec e, Player p) {
        return cond.allMatch(e.when(), p) && !cond.anyMatch(e.unless(), p);
    }

    // ------------------------------------------------------------------ efek

    private void applyEffects(Player p, Runtime rt, Map<PotionEffectType, Integer> desired) {
        for (Map.Entry<PotionEffectType, Integer> en : desired.entrySet()) {
            PotionEffectType type = en.getKey();
            int amp = en.getValue();
            PotionEffect current = p.getPotionEffect(type);
            // Jangan menimpa efek lain (mis. potion) yang lebih kuat atau lebih lama.
            if (current != null && !rt.applied.contains(type)) {
                boolean stronger = current.getAmplifier() > amp;
                boolean longer = current.getAmplifier() == amp && current.getDuration() > refreshTicks * 2;
                if (stronger || longer) {
                    continue;
                }
            }
            p.addPotionEffect(new PotionEffect(type, refreshTicks, amp, false, particles, true));
            rt.applied.add(type);
        }

        Iterator<PotionEffectType> it = rt.applied.iterator();
        while (it.hasNext()) {
            PotionEffectType type = it.next();
            if (!desired.containsKey(type)) {
                PotionEffect current = p.getPotionEffect(type);
                // Hanya cabut jika durasinya pendek (efek buatan plugin ini).
                if (current != null && current.getDuration() <= refreshTicks + 5) {
                    p.removePotionEffect(type);
                }
                it.remove();
            }
        }
    }

    // ------------------------------------------------------------------ drain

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
                // DRY_OUT bukan damage api, jadi Fire Resistance tidak menahannya.
                DamageSource source = DamageSource.builder(DamageType.DRY_OUT).build();
                p.damage(d.damage(), source);
            }
        }
        if (burning != rt.visualFire) {
            p.setVisualFire(burning);
            rt.visualFire = burning;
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

    /** Status kemampuan untuk /race info, atau null jika ras tidak punya kemampuan. */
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

    // ------------------------------------------------------------------ bersih-bersih

    private void cleanup(Player p, Runtime rt) {
        if (!rt.applied.isEmpty()) {
            for (PotionEffectType type : rt.applied) {
                PotionEffect current = p.getPotionEffect(type);
                if (current != null && current.getDuration() <= refreshTicks + 5) {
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

    /** Menghapus semua efek buatan plugin dan status kemampuan pemain ini. */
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
