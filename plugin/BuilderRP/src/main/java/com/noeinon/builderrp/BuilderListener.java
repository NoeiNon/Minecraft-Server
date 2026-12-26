package com.noeinon.builderrp;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

public final class BuilderListener implements Listener {

    private static final String PERM = "builderrp.builder";
    private static final String ADMIN = "builderrp.admin";

    private final BuilderRP plugin;
    private final Catalog catalog;
    private final SiteManager sites;
    private final HologramService holograms;
    private final BlueprintItems items;

    public BuilderListener(BuilderRP plugin, Catalog catalog, SiteManager sites,
                           HologramService holograms, BlueprintItems items) {
        this.plugin = plugin;
        this.catalog = catalog;
        this.sites = sites;
        this.holograms = holograms;
        this.items = items;
    }

    // ------------------------------------------------------------------ loop 1 detik

    public void tick() {
        holograms.tickAll();
        for (Player p : Bukkit.getOnlinePlayers()) {
            ItemStack hand = p.getInventory().getItemInMainHand();
            SiteManager.Site s = null;
            if (items.blueprintId(hand) != null) {
                s = sites.get(items.siteId(hand));
            } else if (hand.getType() == Material.STICK) {
                s = sites.nearest(p.getUniqueId(), p.getLocation(), 128, true);
            }
            if (s != null && s.owner.equals(p.getUniqueId())) {
                String status = holograms.layerStatus(s);
                if (status != null) {
                    plugin.actionBar(p, "<gold>" + status + (s.locked ? " <gray>(terkunci)" : " <yellow>(bisa digeser)"));
                }
            }
        }
    }

    // ------------------------------------------------------------------ interaksi

    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) {
            return;
        }
        Player p = e.getPlayer();
        ItemStack item = e.getItem();
        if (item == null) {
            return;
        }

        String bpId = items.blueprintId(item);
        if (bpId != null) {
            handleBlueprint(e, p, item, bpId);
            return;
        }
        if (item.getType() == Material.STICK && p.hasPermission(PERM)) {
            handleStick(e, p);
        }
    }

    private void handleBlueprint(PlayerInteractEvent e, Player p, ItemStack item, String bpId) {
        Action a = e.getAction();
        if (a != Action.RIGHT_CLICK_AIR && a != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        e.setUseInteractedBlock(Event.Result.DENY);
        e.setUseItemInHand(Event.Result.DENY);
        if (!p.hasPermission(PERM)) {
            plugin.send(p, "<red>Kamu bukan builder.");
            return;
        }

        SiteManager.Site site = sites.get(items.siteId(item));
        if (site == null) {
            // Belum dipasang: klik kanan tanah untuk memasang.
            if (a != Action.RIGHT_CLICK_BLOCK || e.getClickedBlock() == null) {
                plugin.actionBar(p, "<yellow>Klik kanan tanah untuk memasang blueprint.");
                return;
            }
            place(p, item, bpId, e.getClickedBlock(), e.getBlockFace());
            return;
        }
        if (!site.owner.equals(p.getUniqueId()) && !p.hasPermission(ADMIN)) {
            plugin.actionBar(p, "<red>Blueprint ini milik builder lain.");
            return;
        }
        Blueprint bp = catalog.get(site.blueprintId);
        if (bp == null) {
            return;
        }
        int delta = p.isSneaking() ? -1 : 1;
        site.layer = Math.max(0, Math.min(bp.height() - 1, site.layer + delta));
        sites.save();
        holograms.update(site);
        String status = holograms.layerStatus(site);
        plugin.actionBar(p, "<gold>" + (status == null ? "Layer " + (site.layer + 1) + "/" + bp.height() : status));
    }

    private void place(Player p, ItemStack item, String bpId, Block clicked, BlockFace face) {
        Blueprint bp = catalog.get(bpId);
        if (bp == null) {
            plugin.send(p, "<red>Schematic '" + BuilderRP.esc(bpId) + "' tidak bisa dimuat. Hubungi admin.");
            return;
        }
        int max = plugin.getConfig().getInt("max-sites-per-builder", 3);
        if (!p.hasPermission(ADMIN) && sites.ownedBy(p.getUniqueId()).size() >= max) {
            plugin.send(p, "<red>Kamu sudah punya " + max + " blueprint aktif. Hapus satu dengan /bld remove <nomor>.");
            return;
        }
        Block base = clicked.getRelative(face == null ? BlockFace.UP : face);
        Location origin = new Location(base.getWorld(),
                base.getX() - bp.width(0) / 2, base.getY(), base.getZ() - bp.length(0) / 2);
        SiteManager.Site s = sites.create(p.getUniqueId(), bpId, items.client(item), origin);
        p.getInventory().setItemInMainHand(items.bind(item, s.id));
        holograms.update(s);
        plugin.send(p, "<green>Blueprint dipasang. Geser dengan <white>stick<green> (klik / sneak+scroll), putar dengan <white>/bld rotate<green>, "
                + "lalu <white>/bld lock<green> jika posisi sudah pas.");
    }

    private void handleStick(PlayerInteractEvent e, Player p) {
        SiteManager.Site s = sites.nearest(p.getUniqueId(), p.getLocation(), 128, true);
        if (s == null) {
            return;   // stick biasa
        }
        Action a = e.getAction();
        boolean right = a == Action.RIGHT_CLICK_AIR || a == Action.RIGHT_CLICK_BLOCK;
        boolean left = a == Action.LEFT_CLICK_AIR || a == Action.LEFT_CLICK_BLOCK;
        if (!right && !left) {
            return;
        }
        e.setCancelled(true);
        move(p, s, right ? 1 : -1);     // kanan = dorong, kiri = tarik
    }

    /** Sneak + scroll sambil memegang stick, seperti Litematica. */
    @EventHandler(ignoreCancelled = true)
    public void onScroll(PlayerItemHeldEvent e) {
        Player p = e.getPlayer();
        ItemStack held = p.getInventory().getItem(e.getPreviousSlot());
        if (!p.isSneaking() || held == null || held.getType() != Material.STICK
                || items.blueprintId(held) != null || !p.hasPermission(PERM)) {
            return;
        }
        // 1 = scroll ke bawah, 8 = scroll ke atas. Lainnya (tombol angka) tetap ganti slot.
        int diff = (e.getNewSlot() - e.getPreviousSlot() + 9) % 9;
        if (diff != 1 && diff != 8) {
            return;
        }
        SiteManager.Site s = sites.nearest(p.getUniqueId(), p.getLocation(), 128, true);
        if (s == null) {
            return;
        }
        e.setCancelled(true);
        move(p, s, diff == 8 ? 1 : -1);
    }

    /** Geser 1 blok searah pandangan (6 arah). sign -1 = arah sebaliknya. */
    private void move(Player p, SiteManager.Site s, int sign) {
        float pitch = p.getLocation().getPitch();
        BlockFace face;
        if (pitch <= -45) {
            face = BlockFace.UP;
        } else if (pitch >= 45) {
            face = BlockFace.DOWN;
        } else {
            face = p.getFacing();
        }
        s.x += face.getModX() * sign;
        s.y += face.getModY() * sign;
        s.z += face.getModZ() * sign;
        sites.save();
        holograms.update(s);
        plugin.actionBar(p, "<gray>Posisi: <white>" + s.x + ", " + s.y + ", " + s.z);
    }

    // ------------------------------------------------------------------ menu

    @EventHandler
    public void onMenuClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof BlueprintMenu menu)) {
            return;
        }
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || e.getClickedInventory() != e.getInventory()) {
            return;
        }
        int slot = e.getRawSlot();
        if (slot == 45) {
            new BlueprintMenu(catalog, menu.client(), menu.page() - 1).open(p);
        } else if (slot == 53) {
            new BlueprintMenu(catalog, menu.client(), menu.page() + 1).open(p);
        } else if (slot == 49) {
            p.closeInventory();
        } else {
            Catalog.Entry entry = menu.entryAt(slot);
            if (entry != null && p.hasPermission(PERM)) {
                p.getInventory().addItem(items.create(entry, menu.client(), null))
                        .values().forEach(left -> p.getWorld().dropItemNaturally(p.getLocation(), left));
                plugin.send(p, "<green>Blueprint <gold>" + BuilderRP.esc(entry.display()) + "<green> diambil.");
                p.closeInventory();
            }
        }
    }

    @EventHandler
    public void onMenuDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof BlueprintMenu) {
            e.setCancelled(true);
        }
    }
}
