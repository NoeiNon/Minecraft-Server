package com.noeinon.builderrp;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;

/**
 * Menu pilih rumah (sementara berbentuk inventory; nanti bisa diganti HUD/LocoUI
 * dengan memanggil BuilderCommand/giveBlueprint yang sama).
 */
public final class BlueprintMenu implements InventoryHolder {

    private static final int PER_PAGE = 45;

    private final Catalog catalog;
    private final String client;
    private final int page;
    private final List<Catalog.Entry> entries;
    private Inventory inventory;

    public BlueprintMenu(Catalog catalog, String client, int page) {
        this.catalog = catalog;
        this.client = client;
        this.entries = catalog.all();
        int pages = Math.max(1, (entries.size() + PER_PAGE - 1) / PER_PAGE);
        this.page = Math.max(0, Math.min(page, pages - 1));
    }

    public String client() {
        return client;
    }

    public int page() {
        return page;
    }

    public void open(Player p) {
        int pages = Math.max(1, (entries.size() + PER_PAGE - 1) / PER_PAGE);
        inventory = Bukkit.createInventory(this, 54,
                BuilderRP.mm().deserialize("<dark_gray>Pilih Rumah <gray>(" + (page + 1) + "/" + pages + ")"));
        for (int i = 0; i < PER_PAGE; i++) {
            int idx = page * PER_PAGE + i;
            if (idx >= entries.size()) {
                break;
            }
            Catalog.Entry e = entries.get(idx);
            ItemStack icon = new ItemStack(e.icon());
            ItemMeta meta = icon.getItemMeta();
            meta.displayName(BlueprintItems.line("<gold>" + BuilderRP.esc(e.display())));
            List<net.kyori.adventure.text.Component> lore = new ArrayList<>();
            if (!e.description().isBlank()) {
                lore.add(BlueprintItems.line("<gray>" + BuilderRP.esc(e.description())));
            }
            Blueprint bp = catalog.cached(e.id());
            if (bp != null) {
                lore.add(BlueprintItems.line("<gray>Ukuran: <white>" + bp.rawWidth() + " x " + bp.height()
                        + " x " + bp.rawLength() + " <gray>(" + bp.solidCount() + " blok)"));
            }
            if (client != null && !client.isBlank()) {
                lore.add(BlueprintItems.line("<gray>Klien: <white>" + BuilderRP.esc(client)));
            }
            lore.add(BlueprintItems.line("<yellow>Klik untuk mengambil blueprint"));
            meta.lore(lore);
            icon.setItemMeta(meta);
            inventory.setItem(i, icon);
        }
        inventory.setItem(45, nav("<white>Halaman sebelumnya", page > 0));
        inventory.setItem(49, nav("<red>Tutup", true));
        inventory.setItem(53, nav("<white>Halaman berikutnya", page < pages - 1));
        p.openInventory(inventory);
    }

    /** Entri yang diklik di slot ini, atau null. */
    public Catalog.Entry entryAt(int slot) {
        if (slot < 0 || slot >= PER_PAGE) {
            return null;
        }
        int idx = page * PER_PAGE + slot;
        return idx < entries.size() ? entries.get(idx) : null;
    }

    private static ItemStack nav(String name, boolean enabled) {
        ItemStack it = new ItemStack(enabled ? Material.ARROW : Material.GRAY_STAINED_GLASS_PANE);
        ItemMeta meta = it.getItemMeta();
        meta.displayName(BlueprintItems.line(enabled ? name : "<dark_gray> "));
        it.setItemMeta(meta);
        return it;
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }
}
