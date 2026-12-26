package com.noeinon.petrp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.MusicInstrument;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.MusicInstrumentMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;
import java.util.Locale;

public final class PetRP extends JavaPlugin {

    static final String TAG = "petrp";
    private NamespacedKey itemKey;
    static final String NPC_TAG = "petrp_npc";
    private PetManager pets;
    private Models models;
    private NamespacedKey activeKey;
    private NamespacedKey outKey;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        itemKey = new NamespacedKey(this, "item");
        activeKey = new NamespacedKey(this, "active");
        outKey = new NamespacedKey(this, "out");
        models = new Models(this);
        models.reload();
        pets = new PetManager(this);
        getServer().getPluginManager().registerEvents(new PetListener(this, pets), this);
        getServer().getScheduler().runTaskTimer(this, pets::tick, 1L, 1L);
        // Buang sisa pet kalau server sempat crash.
        Bukkit.getWorlds().forEach(w -> w.getEntities().stream()
                .filter(e -> e.getScoreboardTags().contains(TAG)).forEach(Entity::remove));
    }

    @Override
    public void onDisable() {
        if (pets != null) {
            pets.endAll();
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length > 0 ? args[0].toLowerCase(Locale.ROOT) : "";
        if (sub.equals("reload")) {
            models.reload();
            sender.sendMessage("Folder: " + new java.io.File(getDataFolder(), "models").getPath());
            sender.sendMessage("Pet terbaca: " + String.join(", ", models.ids()));
            sender.sendMessage("BetterModel: " + (getServer().getPluginManager().isPluginEnabled("BetterModel")
                    ? "aktif" : "TIDAK aktif"));
            return true;
        }
        if (!(sender instanceof Player p)) {
            return false;
        }
        if (sub.equals("npc")) {
            p.getWorld().spawn(p.getLocation(), Villager.class, v -> {
                v.addScoreboardTag(NPC_TAG);
                v.setAI(false);
                v.setInvulnerable(true);
                v.setSilent(true);
                v.setPersistent(true);
                v.setRemoveWhenFarAway(false);
                v.customName(Component.text("Penjaga Pet", NamedTextColor.GOLD));
                v.setCustomNameVisible(true);
            });
            sender.sendMessage("NPC dibuat.");
            return true;
        }
        if (sub.equals("npcremove")) {
            p.getNearbyEntities(4, 4, 4).stream()
                    .filter(e -> e.getScoreboardTags().contains(NPC_TAG)).forEach(Entity::remove);
            sender.sendMessage("NPC di dekatmu dihapus.");
            return true;
        }
        return false;
    }

    NamespacedKey outKey() {
        return outKey;
    }

    Models models() {
        return models;
    }

    boolean owns(Player p, String id) {
        return p.hasPermission("petrp.pet." + id);
    }

    /** Pet aktif pemain, atau null kalau belum pilih / sudah tidak dimiliki. */
    String active(Player p) {
        String id = p.getPersistentDataContainer().get(activeKey, PersistentDataType.STRING);
        return id != null && models.ids().contains(id) && owns(p, id) ? id : null;
    }

    void openMenu(Player p) {
        models.reload();   // file bbmodel baru langsung terbaca
        List<String> owned = models.ids().stream().filter(id -> owns(p, id)).toList();
        if (owned.isEmpty()) {
            p.sendMessage(Component.text("Kamu belum punya pet.", NamedTextColor.RED));
            return;
        }
        PetMenu.open(p, owned, active(p));
    }

    /** Memilih pet aktif (maksimal 1) dan memastikan pemain punya satu peluit. */
    void select(Player p, String id) {
        if (!owns(p, id)) {
            return;
        }
        pets.end(p);
        p.getPersistentDataContainer().set(activeKey, PersistentDataType.STRING, id);
        boolean has = is(p.getItemOnCursor(), "whistle");
        for (ItemStack it : p.getInventory().getContents()) {
            has |= is(it, "whistle");
        }
        if (!has) {
            p.getInventory().addItem(whistle()).values()
                    .forEach(left -> p.getWorld().dropItemNaturally(p.getLocation(), left));
        }
        p.sendMessage(Component.text("Pet yang dibawa: " + id, NamedTextColor.GREEN));
    }

    ItemStack whistle() {
        ItemStack it = item(Material.GOAT_HORN, "whistle", "Peluit Pet", "Klik kanan: panggil. Shift di tanah: simpan");
        MusicInstrumentMeta meta = (MusicInstrumentMeta) it.getItemMeta();
        meta.setInstrument(MusicInstrument.YEARN_GOAT_HORN);
        it.setItemMeta(meta);
        return it;
    }

    private ItemStack item(Material material, String type, String name, String lore) {
        ItemStack it = new ItemStack(material);
        ItemMeta meta = it.getItemMeta();
        meta.displayName(Component.text(name, NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(Component.text(lore, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)));
        meta.getPersistentDataContainer().set(itemKey, PersistentDataType.STRING, type);
        it.setItemMeta(meta);
        return it;
    }

    boolean is(ItemStack it, String type) {
        return it != null && it.hasItemMeta()
                && type.equals(it.getItemMeta().getPersistentDataContainer().get(itemKey, PersistentDataType.STRING));
    }
}
