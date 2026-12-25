package com.noeinon.builderrp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Membuat dan membaca item blueprint (isinya hanya id, tidak pernah berisi data schematic). */
public final class BlueprintItems {

    private final BuilderRP plugin;
    private final NamespacedKey keyBlueprint;
    private final NamespacedKey keySite;
    private final NamespacedKey keyClient;

    public BlueprintItems(BuilderRP plugin) {
        this.plugin = plugin;
        this.keyBlueprint = plugin.key("blueprint");
        this.keySite = plugin.key("site");
        this.keyClient = plugin.key("client");
    }

    public ItemStack create(Catalog.Entry entry, String client, UUID siteId) {
        Material m = Material.matchMaterial(plugin.getConfig().getString("blueprint-item", "PAPER"));
        ItemStack item = new ItemStack(m == null ? Material.PAPER : m);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(line("<gold>Blueprint: <white>" + BuilderRP.esc(entry.display())));
        List<Component> lore = new ArrayList<>();
        if (client != null && !client.isBlank()) {
            lore.add(line("<gray>Klien: <white>" + BuilderRP.esc(client)));
        }
        lore.add(line("<gray>Klik kanan tanah: pasang blueprint"));
        lore.add(line("<gray>Klik kanan udara: layer naik"));
        lore.add(line("<gray>Shift + klik kanan: layer turun"));
        lore.add(line("<gray>Stick: geser posisi (sebelum /bld lock)"));
        meta.lore(lore);
        meta.getPersistentDataContainer().set(keyBlueprint, PersistentDataType.STRING, entry.id());
        if (client != null && !client.isBlank()) {
            meta.getPersistentDataContainer().set(keyClient, PersistentDataType.STRING, client);
        }
        if (siteId != null) {
            meta.getPersistentDataContainer().set(keySite, PersistentDataType.STRING, siteId.toString());
        }
        item.setItemMeta(meta);
        return item;
    }

    public String blueprintId(ItemStack item) {
        if (item == null || !item.hasItemMeta()) {
            return null;
        }
        return item.getItemMeta().getPersistentDataContainer().get(keyBlueprint, PersistentDataType.STRING);
    }

    public String client(ItemStack item) {
        if (item == null || !item.hasItemMeta()) {
            return "";
        }
        String c = item.getItemMeta().getPersistentDataContainer().get(keyClient, PersistentDataType.STRING);
        return c == null ? "" : c;
    }

    public UUID siteId(ItemStack item) {
        if (item == null || !item.hasItemMeta()) {
            return null;
        }
        String s = item.getItemMeta().getPersistentDataContainer().get(keySite, PersistentDataType.STRING);
        try {
            return s == null ? null : UUID.fromString(s);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    /** Menandai item ini sudah terpasang sebagai site tertentu. */
    public ItemStack bind(ItemStack item, UUID siteId) {
        ItemStack copy = item.clone();
        ItemMeta meta = copy.getItemMeta();
        meta.getPersistentDataContainer().set(keySite, PersistentDataType.STRING, siteId.toString());
        copy.setItemMeta(meta);
        return copy;
    }

    public static Component line(String mini) {
        return BuilderRP.mm().deserialize(mini).decoration(TextDecoration.ITALIC, false);
    }
}
