package com.noeinon.racerp;

import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;

public final class RaceListener implements Listener {

    private final RaceRP plugin;
    private final RaceManager races;
    private final RaceEngine engine;
    private final Conditions cond;
    private final CombatTracker combat;

    public RaceListener(RaceRP plugin, RaceManager races, RaceEngine engine, Conditions cond, CombatTracker combat) {
        this.plugin = plugin;
        this.races = races;
        this.engine = engine;
        this.cond = cond;
        this.combat = combat;
    }

    /** Mencatat hit dan combat, lalu langsung menghitung ulang efek (tanpa menunggu tick berikutnya). */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        Entity damager = e.getDamager();
        if (damager instanceof Projectile proj && proj.getShooter() instanceof Entity shooter) {
            damager = shooter;
        }

        if (e.getEntity() instanceof Player victim) {
            combat.markHit(victim.getUniqueId());
            if (damager instanceof Player) {
                combat.markPvpCombat(victim.getUniqueId());
            }
            refreshNextTick(victim);
        }
        if (damager instanceof Player attacker && !attacker.equals(e.getEntity())) {
            if (e.getEntity() instanceof Player) {
                combat.markPvpCombat(attacker.getUniqueId());
            } else {
                combat.markCombat(attacker.getUniqueId());
            }
            refreshNextTick(attacker);
        }
    }

    /** Efek "Feather Falling" ras tertentu (mis. Avian). */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFall(EntityDamageEvent e) {
        if (e.getCause() != EntityDamageEvent.DamageCause.FALL || !(e.getEntity() instanceof Player p)) {
            return;
        }
        Race race = races.getRace(p);
        if (race == null || race.fall() == null) {
            return;
        }
        if (cond.anyMatch(race.fall().unless(), p)) {
            return;
        }
        e.setDamage(e.getDamage() * race.fall().multiplier());
    }

    /** Shift + F untuk memakai kemampuan aktif ras. */
    @EventHandler
    public void onSwap(PlayerSwapHandItemsEvent e) {
        if (!plugin.getConfig().getBoolean("ability-key-sneak-swap", true)) {
            return;
        }
        Player p = e.getPlayer();
        if (!p.isSneaking()) {
            return;
        }
        Race race = races.getRace(p);
        if (race == null || race.ability() == null) {
            return;
        }
        e.setCancelled(true);
        engine.activateAbility(p);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        engine.reset(e.getPlayer());
        combat.clear(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        engine.reset(e.getPlayer());
        combat.clear(e.getPlayer().getUniqueId());
    }

    private void refreshNextTick(Player p) {
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (p.isOnline()) {
                engine.update(p);
            }
        });
    }
}
