package com.noeinon.racerp;

import com.destroystokyo.paper.event.player.PlayerJumpEvent;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.AreaEffectCloud;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityToggleGlideEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.ItemStack;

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

    /**
     * Mencatat hit dan combat khusus PvP (sesama player).
     * Serangan terhadap mob atau dari mob tidak memicu status combat maupun efek ras PvP.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        Entity damager = resolveDamager(e.getDamager());
        if (!(e.getEntity() instanceof Player victim) || !(damager instanceof Player attacker)) {
            return;
        }
        if (attacker.equals(victim)) {
            return;
        }
        boolean victimWasInCombat = combat.inCombat(victim.getUniqueId());
        boolean attackerWasInCombat = combat.inCombat(attacker.getUniqueId());

        combat.markHit(victim.getUniqueId());
        combat.markCombat(attacker.getUniqueId());

        if (!victimWasInCombat) {
            engine.onEnterCombat(victim);
        }
        if (!attackerWasInCombat) {
            engine.onEnterCombat(attacker);
        }
        engine.onPvpHitReceived(victim);
        engine.onAvianPvpHit(victim);
        engine.tryKnockbackCounter(victim, attacker);

        refreshNextTick(victim);
        refreshNextTick(attacker);
    }

    private static Entity resolveDamager(Entity raw) {
        if (raw instanceof Projectile proj && proj.getShooter() instanceof Entity shooter) {
            return shooter;
        }
        if (raw instanceof TNTPrimed tnt && tnt.getSource() != null) {
            return tnt.getSource();
        }
        if (raw instanceof AreaEffectCloud cloud && cloud.getSource() instanceof Entity shooter) {
            return shooter;
        }
        return raw;
    }

    /** Efek "Feather Falling" ras tertentu (mis. Feline, Avian). Tidak stack dengan sepatu Feather Falling bila diaktifkan. */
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
        double raceMult = Math.max(0.0, Math.min(1.0, race.fall().multiplier()));
        if (race.fall().noStackFeatherFalling()) {
            ItemStack boots = p.getInventory().getBoots();
            int ffLevel = boots == null ? 0 : boots.getEnchantmentLevel(Enchantment.FEATHER_FALLING);
            if (ffLevel > 0) {
                // Feather Falling vanilla: 3 EPF/level * 4% = 12% pengurangan per level (maks 80%).
                double bootsReduction = Math.min(0.80, ffLevel * 0.12);
                double raceReduction = 1.0 - raceMult;
                if (bootsReduction >= raceReduction) {
                    return; // Sepatu sudah sama/lebih kuat -> tidak stack
                }
                // Kompensasi supaya total akhir tetap = raceReduction (bukan hasil perkalian/stack).
                double compensated = (1.0 - raceReduction) / (1.0 - bootsReduction);
                e.setDamage(e.getDamage() * compensated);
                return;
            }
        }
        e.setDamage(e.getDamage() * raceMult);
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

    /** Avian: Shift + lompat sekali untuk lepas landas gaya elytra. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onJump(PlayerJumpEvent e) {
        engine.onAvianJump(e.getPlayer());
    }

    /** Mencegah pose elytra Avian terhenti otomatis tanpa item elytra. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onToggleGlide(EntityToggleGlideEvent e) {
        if (e.getEntity() instanceof Player p && engine.shouldCancelGlideToggle(p, e.isGliding())) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        refreshNextTick(e.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        engine.reset(e.getPlayer());
        engine.removeEspTarget(e.getPlayer().getUniqueId());
        combat.clear(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        engine.reset(e.getPlayer());
        engine.removeEspTarget(e.getPlayer().getUniqueId());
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
