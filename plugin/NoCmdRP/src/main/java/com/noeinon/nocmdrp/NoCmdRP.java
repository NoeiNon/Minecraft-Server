package com.noeinon.nocmdrp;

import com.destroystokyo.paper.event.server.AsyncTabCompleteEvent;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerCommandSendEvent;
import org.bukkit.event.server.TabCompleteEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Memblokir seluruh command dan daftar command (tab-complete / peek / "/")
 * bagi player biasa yang tidak memiliki permission {@code nocmdrp.bypass}.
 */
public final class NoCmdRP extends JavaPlugin implements Listener {

    private static final String BYPASS = "nocmdrp.bypass";
    private static final String ADMIN = "nocmdrp.admin";
    private static final MiniMessage MM = MiniMessage.miniMessage();

    // Immutable & volatile agar aman dibaca dari AsyncTabCompleteEvent (async thread).
    private volatile boolean enabled = true;
    private volatile boolean blockNamespaced = true;
    private volatile String blockMessage = "<red>Kamu tidak punya izin menggunakan perintah.";
    private volatile Set<String> allowed = Collections.emptySet();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        loadSettings();
        getServer().getPluginManager().registerEvents(this, this);

        PluginCommand cmd = getCommand("nocmdrp");
        if (cmd != null) {
            cmd.setExecutor(this);
            cmd.setTabCompleter(this);
        }
        syncOnlinePlayers();
    }

    private void loadSettings() {
        reloadConfig();
        this.enabled = getConfig().getBoolean("enabled", true);
        this.blockNamespaced = getConfig().getBoolean("block-namespaced-commands", true);
        this.blockMessage = getConfig().getString("block-message", "<red>Kamu tidak punya izin menggunakan perintah.");

        Set<String> set = new HashSet<>();
        for (String raw : getConfig().getStringList("allowed-commands")) {
            if (raw == null) {
                continue;
            }
            String clean = raw.trim().toLowerCase(Locale.ROOT);
            if (clean.startsWith("/")) {
                clean = clean.substring(1);
            }
            if (!clean.isEmpty()) {
                set.add(clean);
            }
        }
        this.allowed = Collections.unmodifiableSet(set);
    }

    private void syncOnlinePlayers() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.updateCommands();
        }
    }

    private boolean isAllowedCommand(String rawCommand) {
        if (rawCommand == null || rawCommand.isEmpty()) {
            return false;
        }
        String cmd = rawCommand.toLowerCase(Locale.ROOT);
        if (cmd.startsWith("/")) {
            cmd = cmd.substring(1);
        }
        if (cmd.isEmpty()) {
            return false;
        }
        if (cmd.indexOf(':') >= 0 && blockNamespaced && !allowed.contains(cmd)) {
            return false;
        }
        return allowed.contains(cmd);
    }

    private static String extractRoot(String buffer) {
        String s = buffer == null ? "" : buffer.trim();
        if (s.startsWith("/")) {
            s = s.substring(1);
        }
        int space = s.indexOf(' ');
        if (space >= 0) {
            s = s.substring(0, space);
        }
        return s.toLowerCase(Locale.ROOT);
    }

    // ------------------------------------------------------------------ sembunyikan command tree

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onCommandSend(PlayerCommandSendEvent e) {
        if (!enabled || e.getPlayer().hasPermission(BYPASS)) {
            return;
        }
        e.getCommands().removeIf(cmd -> !isAllowedCommand(cmd));
    }

    // ------------------------------------------------------------------ blokir tab-complete / peek

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTabComplete(TabCompleteEvent e) {
        if (!enabled || !(e.getSender() instanceof Player p) || p.hasPermission(BYPASS)) {
            return;
        }
        String buffer = e.getBuffer();
        if (buffer.startsWith("/") && !buffer.contains(" ")) {
            e.setCancelled(true);
            return;
        }
        String root = extractRoot(buffer);
        if (!isAllowedCommand(root)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onAsyncTabComplete(AsyncTabCompleteEvent e) {
        if (!enabled || !e.isCommand() || !(e.getSender() instanceof Player p) || p.hasPermission(BYPASS)) {
            return;
        }
        String buffer = e.getBuffer();
        if (!buffer.contains(" ")) {
            e.setCancelled(true);
            return;
        }
        String root = extractRoot(buffer);
        if (!isAllowedCommand(root)) {
            e.setCancelled(true);
        }
    }

    // ------------------------------------------------------------------ blokir eksekusi command

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommandPreprocess(PlayerCommandPreprocessEvent e) {
        if (!enabled) {
            return;
        }
        Player p = e.getPlayer();
        if (p.hasPermission(BYPASS)) {
            return;
        }
        String root = extractRoot(e.getMessage());
        if (isAllowedCommand(root)) {
            return;
        }
        e.setCancelled(true);
        String msg = blockMessage;
        if (msg != null && !msg.isBlank()) {
            p.sendMessage(MM.deserialize(msg));
        }
    }

    // ------------------------------------------------------------------ admin command

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission(ADMIN)) {
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            loadSettings();
            syncOnlinePlayers();
            sender.sendMessage(MM.deserialize(
                    "<green>[NoCmdRP] Config dimuat ulang. Enabled=" + enabled
                            + ", Whitelist=" + allowed.size() + " command."));
            return true;
        }
        sender.sendMessage(MM.deserialize("<yellow>[NoCmdRP] Pakai: /nocmdrp reload"));
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (sender.hasPermission(ADMIN) && args.length == 1) {
            return List.of("reload");
        }
        return List.of();
    }
}
