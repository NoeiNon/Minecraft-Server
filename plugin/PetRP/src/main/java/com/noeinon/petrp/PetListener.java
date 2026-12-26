package com.noeinon.petrp;

import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.EquipmentSlot;


final class PetListener implements Listener {

    private final PetRP plugin;
    private final PetManager pets;

    PetListener(PetRP plugin, PetManager pets) {
        this.plugin = plugin;
        this.pets = pets;
    }

    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        if (!plugin.is(e.getItem(), "whistle")) {
            return;
        }
        Action a = e.getAction();
        if (a != Action.RIGHT_CLICK_AIR && a != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        e.setUseItemInHand(Event.Result.DENY);
        e.setUseInteractedBlock(Event.Result.DENY);
        if (e.getHand() == EquipmentSlot.HAND && e.getPlayer().hasPermission("petrp.use")) {
            pets.summon(e.getPlayer());
        }
    }

    @EventHandler
    public void onNpc(PlayerInteractEntityEvent e) {
        if (!e.getRightClicked().getScoreboardTags().contains(PetRP.NPC_TAG)) {
            return;
        }
        e.setCancelled(true);
        if (e.getHand() == EquipmentSlot.HAND) {
            plugin.openMenu(e.getPlayer());
        }
    }

    @EventHandler
    public void onMenu(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof PetMenu menu)) {
            return;
        }
        e.setCancelled(true);
        String id = e.getClickedInventory() == e.getInventory() ? menu.at(e.getRawSlot()) : null;
        if (id != null && e.getWhoClicked() instanceof Player p) {
            p.closeInventory();
            plugin.select(p, id);
        }
    }

    @EventHandler
    public void onMenuDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof PetMenu) {
            e.setCancelled(true);
        }
    }

    /** Pemain lain klik kanan pet untuk ikut naik, seperti perahu. */
    @EventHandler
    public void onMount(PlayerInteractAtEntityEvent e) {
        PetManager.Pet pet = pets.byEntity(e.getRightClicked());
        if (pet == null || e.getHand() != EquipmentSlot.HAND) {
            return;
        }
        e.setCancelled(true);
        Player p = e.getPlayer();
        if (pets.of(p) == null && !p.isInsideVehicle() && pet.seat.getPassengers().isEmpty()) {
            pet.seat.addPassenger(p);
        }
    }

    /** Pemilik tidak bisa turun pakai Shift; Shift dipakai untuk turun dan menyimpan pet. */
    @EventHandler
    public void onDismount(EntityDismountEvent e) {
        if (e.getEntity() instanceof Player p && e.isCancellable() && !p.isDead() && p.isOnline()) {
            PetManager.Pet pet = pets.of(p);
            if (pet != null && pet.mount.equals(e.getDismounted()) && p.getCurrentInput().isSneak()) {
                e.setCancelled(true);
            }
        }
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        pets.end(e.getPlayer());   // peluit dikembalikan saat respawn
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        plugin.getServer().getScheduler().runTask(plugin, () -> pets.restoreWhistle(p));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        if (p.getVehicle() != null && pets.byEntity(p.getVehicle()) != null) {
            p.leaveVehicle();
        }
        pets.end(p);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        pets.restoreWhistle(e.getPlayer());   // sisa dari server crash
    }
}
