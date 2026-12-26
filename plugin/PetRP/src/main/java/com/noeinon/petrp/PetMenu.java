package com.noeinon.petrp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.List;

/** Menu pilih pet: hanya menampilkan pet yang dimiliki pemain (maks. 54). */
final class PetMenu implements InventoryHolder {

    private final List<String> owned;
    private final Inventory inventory;

    PetMenu(List<String> owned, String active) {
        this.owned = owned;
        this.inventory = Bukkit.createInventory(this, 54, Component.text("Pilih Pet"));
        for (int i = 0; i < owned.size() && i < 54; i++) {
            String id = owned.get(i);
            ItemStack icon = new ItemStack(Material.SADDLE);
            ItemMeta meta = icon.getItemMeta();
            meta.displayName(Component.text(id, NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false));
            meta.lore(List.of(Component.text(id.equals(active) ? "Sedang dibawa" : "Klik untuk membawa",
                    id.equals(active) ? NamedTextColor.GREEN : NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, false)));
            meta.setEnchantmentGlintOverride(id.equals(active));
            icon.setItemMeta(meta);
            inventory.setItem(i, icon);
        }
    }

    String at(int slot) {
        return slot >= 0 && slot < owned.size() ? owned.get(slot) : null;
    }

    static void open(Player p, List<String> owned, String active) {
        p.openInventory(new PetMenu(owned, active).inventory);
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }
}
