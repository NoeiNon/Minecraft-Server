package com.noeinon.racerp;

import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

public final class RaceRP extends JavaPlugin {

    private static final MiniMessage MM = MiniMessage.miniMessage();
    private static final String PREFIX = "<gradient:#6fcf97:#2d9cdb>[Ras]</gradient> <gray>";

    private CombatTracker combat;
    private Conditions conditions;
    private RaceManager races;
    private RaceEngine engine;
    private BukkitTask task;
    private BukkitTask flightTask;

    @Override
    public void onEnable() {
        saveDefaultConfig();

        combat = new CombatTracker();
        conditions = new Conditions(combat);
        races = new RaceManager(this, conditions);
        engine = new RaceEngine(this, races, conditions, combat);

        reloadAll();

        getServer().getPluginManager().registerEvents(
                new RaceListener(this, races, engine, conditions, combat), this);

        PluginCommand cmd = getCommand("race");
        if (cmd != null) {
            RaceCommand handler = new RaceCommand(this, races, engine, combat);
            cmd.setExecutor(handler);
            cmd.setTabCompleter(handler);
        }
    }

    @Override
    public void onDisable() {
        if (task != null) {
            task.cancel();
        }
        if (flightTask != null) {
            flightTask.cancel();
        }
        if (engine != null) {
            engine.resetAll();
        }
    }

    /** Memuat ulang config.yml dan races.yml, lalu menjadwalkan ulang loop. */
    public void reloadAll() {
        reloadConfig();
        int interval = Math.max(2, getConfig().getInt("tick-interval-ticks", 10));

        combat.configure(
                getConfig().getDouble("combat-seconds", 60.0),
                getConfig().getDouble("hit-suppress-seconds", 60.0));
        conditions.configure(getConfig().getBoolean("rain-counts-as-water", false));
        engine.configure(
                getConfig().getDouble("effect-duration-seconds", 2.0),
                getConfig().getBoolean("show-effect-particles", false),
                getConfig().getBoolean("show-effect-icons", false));

        engine.resetAll();
        races.load();

        if (task != null) {
            task.cancel();
        }
        if (flightTask != null) {
            flightTask.cancel();
        }
        task = getServer().getScheduler().runTaskTimer(this, engine::tickAll, 20L, interval);
        flightTask = getServer().getScheduler().runTaskTimer(this, engine::tickAvianFlight, 10L, 1L);
    }

    // ------------------------------------------------------------------ pesan

    public void send(CommandSender to, String mini) {
        to.sendMessage(MM.deserialize(PREFIX + mini));
    }

    public void actionBar(Player p, String mini) {
        p.sendActionBar(MM.deserialize(mini));
    }

    /** Mengamankan teks dari pengguna agar tidak dibaca sebagai tag MiniMessage. */
    public static String esc(String text) {
        return MM.escapeTags(text);
    }
}
