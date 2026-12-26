package com.noeinon.builderrp;

import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.NamespacedKey;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

public final class BuilderRP extends JavaPlugin {

    private static final MiniMessage MM = MiniMessage.miniMessage();
    private static final String PREFIX = "<gradient:#f2994a:#f2c94c>[Builder]</gradient> <gray>";

    private Catalog catalog;
    private SiteManager sites;
    private HologramService holograms;
    private BlueprintItems items;
    private BukkitTask task;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        if (!new java.io.File(getDataFolder(), "catalog.yml").exists()) {
            saveResource("catalog.yml", false);
        }

        catalog = new Catalog(this);
        sites = new SiteManager(this);
        holograms = new HologramService(this, sites, catalog);
        items = new BlueprintItems(this);

        catalog.reload();
        LocoUiSync.sync(this, catalog);
        sites.load();
        holograms.purgeLeftovers();

        BuilderListener listener = new BuilderListener(this, catalog, sites, holograms, items);
        getServer().getPluginManager().registerEvents(listener, this);

        PluginCommand cmd = getCommand("builder");
        if (cmd != null) {
            BuilderCommand handler = new BuilderCommand(this, catalog, sites, holograms, items);
            cmd.setExecutor(handler);
            cmd.setTabCompleter(handler);
        }

        task = getServer().getScheduler().runTaskTimer(this, listener::tick, 20L, 20L);
    }

    @Override
    public void onDisable() {
        if (task != null) {
            task.cancel();
        }
        if (holograms != null) {
            holograms.clearAll();
        }
        if (sites != null) {
            sites.save();
        }
    }

    public void reloadAll() {
        reloadConfig();
        holograms.clearAll();
        catalog.reload();
        LocoUiSync.sync(this, catalog);
        sites.load();
    }

    public void send(CommandSender to, String mini) {
        to.sendMessage(MM.deserialize(PREFIX + mini));
    }

    public void actionBar(Player p, String mini) {
        p.sendActionBar(MM.deserialize(mini));
    }

    public static MiniMessage mm() {
        return MM;
    }

    /** Mengamankan teks dari pengguna agar tidak dibaca sebagai tag MiniMessage. */
    public static String esc(String text) {
        return MM.escapeTags(text);
    }

    public NamespacedKey key(String name) {
        return new NamespacedKey(this, name);
    }
}
