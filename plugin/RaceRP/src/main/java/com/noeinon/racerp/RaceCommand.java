package com.noeinon.racerp;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

public final class RaceCommand implements TabExecutor {

    private static final String ADMIN = "racerp.admin";

    private final RaceRP plugin;
    private final RaceManager races;
    private final RaceEngine engine;
    private final CombatTracker combat;

    public RaceCommand(RaceRP plugin, RaceManager races, RaceEngine engine, CombatTracker combat) {
        this.plugin = plugin;
        this.races = races;
        this.engine = engine;
        this.combat = combat;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (args.length == 0) {
            help(sender);
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "list" -> list(sender);
            case "info" -> info(sender, args);
            case "choose" -> choose(sender, args);
            case "ability" -> ability(sender);
            case "set" -> set(sender, args);
            case "clear" -> clear(sender, args);
            case "reload" -> reload(sender);
            default -> help(sender);
        }
        return true;
    }

    // ------------------------------------------------------------------ sub-perintah

    private void help(CommandSender s) {
        plugin.send(s, "<white>/ras list <gray>- daftar ras");
        plugin.send(s, "<white>/ras info [pemain] <gray>- info ras");
        plugin.send(s, "<white>/ras choose <ras> <gray>- pilih ras (jika diizinkan)");
        plugin.send(s, "<white>/ras ability <gray>- pakai kemampuan aktif (atau Shift+F)");
        if (s.hasPermission(ADMIN)) {
            plugin.send(s, "<white>/ras set <pemain> <ras> <gray>- atur ras pemain");
            plugin.send(s, "<white>/ras clear <pemain> <gray>- hapus ras pemain");
            plugin.send(s, "<white>/ras reload <gray>- muat ulang config");
        }
    }

    private void list(CommandSender s) {
        boolean admin = s.hasPermission(ADMIN);
        for (String cat : races.categories().keySet()) {
            List<String> names = new ArrayList<>();
            for (Race r : races.all()) {
                if (!r.category().equals(cat) || (r.adminOnly() && !admin)) {
                    continue;
                }
                names.add(r.id());
            }
            if (!names.isEmpty()) {
                plugin.send(s, "<aqua>" + RaceRP.esc(races.categoryName(cat)) + "<gray>: <white>" + String.join("<gray>, <white>", names));
            }
        }
    }

    private void info(CommandSender s, String[] args) {
        Player target;
        if (args.length >= 2) {
            if (!s.hasPermission(ADMIN)) {
                plugin.send(s, "<red>Kamu tidak punya izin.");
                return;
            }
            target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                plugin.send(s, "<red>Pemain tidak ditemukan.");
                return;
            }
        } else if (s instanceof Player self) {
            target = self;
        } else {
            plugin.send(s, "<red>Sebutkan nama pemain.");
            return;
        }

        Race r = races.getRace(target);
        if (r == null) {
            plugin.send(s, "<yellow>" + RaceRP.esc(target.getName()) + " belum punya ras.");
            return;
        }
        plugin.send(s, "<gold>" + RaceRP.esc(r.display()) + " <gray>(" + RaceRP.esc(races.categoryName(r.category())) + ")");
        if (!r.description().isBlank()) {
            plugin.send(s, "<white>" + RaceRP.esc(r.description()));
        }
        if (s.hasPermission(ADMIN) && !r.reservedFor().isBlank()) {
            plugin.send(s, "<gray>Dicadangkan untuk: " + RaceRP.esc(r.reservedFor()));
        }
        String status = engine.abilityStatus(target);
        if (status != null) {
            plugin.send(s, "<white>Kemampuan " + RaceRP.esc(r.ability().name()) + ": <green>" + status);
        }
        String cbStatus = engine.combatBuffStatus(target);
        if (cbStatus != null) {
            plugin.send(s, "<white>" + RaceRP.esc(r.combatBuff().name()) + ": <green>" + cbStatus);
        }
        String mStatus = engine.moistureStatus(target);
        if (mStatus != null) {
            plugin.send(s, "<white>Kelembapan: <aqua>" + mStatus);
        }
        String pStatus = engine.packStatus(target);
        if (pStatus != null) {
            plugin.send(s, "<white>Pack/Koloni: <aqua>" + pStatus);
        }
        String kbStatus = engine.knockbackStatus(target);
        if (kbStatus != null) {
            plugin.send(s, "<white>Knockback: <gold>" + kbStatus);
        }
        String avStatus = engine.avianStatus(target);
        if (avStatus != null) {
            plugin.send(s, "<white>Terbang: <aqua>" + avStatus);
        }
        long combatLeft = combat.remainingCombatSeconds(target.getUniqueId());
        if (combatLeft > 0) {
            plugin.send(s, "<white>Status combat PvP: <red>" + combatLeft + " detik lagi");
        }
    }

    private void choose(CommandSender s, String[] args) {
        if (!(s instanceof Player p)) {
            plugin.send(s, "<red>Hanya untuk pemain.");
            return;
        }
        boolean admin = p.hasPermission(ADMIN);
        if (!admin && !plugin.getConfig().getBoolean("allow-self-choose", true)) {
            plugin.send(p, "<red>Pemilihan ras mandiri dimatikan.");
            return;
        }
        if (args.length < 2) {
            plugin.send(p, "<red>Pakai: /ras choose <ras>");
            return;
        }
        Race r = races.find(args[1]);
        if (r == null || (r.adminOnly() && !admin)) {
            plugin.send(p, "<red>Ras '" + RaceRP.esc(args[1]) + "' tidak ditemukan.");
            return;
        }
        if (races.getRace(p) != null && !admin && !plugin.getConfig().getBoolean("allow-rechoose", false)) {
            plugin.send(p, "<red>Kamu sudah punya ras dan tidak bisa menggantinya.");
            return;
        }
        assign(p, r);
        plugin.send(p, "<green>Rasmu sekarang: <gold>" + RaceRP.esc(r.display()));
    }

    private void ability(CommandSender s) {
        if (!(s instanceof Player p)) {
            plugin.send(s, "<red>Hanya untuk pemain.");
            return;
        }
        engine.activateAbility(p);
    }

    private void set(CommandSender s, String[] args) {
        if (!s.hasPermission(ADMIN)) {
            plugin.send(s, "<red>Kamu tidak punya izin.");
            return;
        }
        if (args.length < 3) {
            plugin.send(s, "<red>Pakai: /ras set <pemain> <ras>");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            plugin.send(s, "<red>Pemain tidak ditemukan (harus online).");
            return;
        }
        Race r = races.find(args[2]);
        if (r == null) {
            plugin.send(s, "<red>Ras '" + RaceRP.esc(args[2]) + "' tidak ditemukan.");
            return;
        }
        assign(target, r);
        plugin.send(s, "<green>" + RaceRP.esc(target.getName()) + " sekarang ras <gold>" + RaceRP.esc(r.display()));
        if (!s.equals(target)) {
            plugin.send(target, "<green>Rasmu diubah menjadi <gold>" + RaceRP.esc(r.display()));
        }
    }

    private void clear(CommandSender s, String[] args) {
        if (!s.hasPermission(ADMIN)) {
            plugin.send(s, "<red>Kamu tidak punya izin.");
            return;
        }
        if (args.length < 2) {
            plugin.send(s, "<red>Pakai: /ras clear <pemain>");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            plugin.send(s, "<red>Pemain tidak ditemukan (harus online).");
            return;
        }
        races.clearRace(target);
        engine.reset(target);
        plugin.send(s, "<green>Ras " + RaceRP.esc(target.getName()) + " dihapus.");
    }

    private void reload(CommandSender s) {
        if (!s.hasPermission(ADMIN)) {
            plugin.send(s, "<red>Kamu tidak punya izin.");
            return;
        }
        plugin.reloadAll();
        plugin.send(s, "<green>Config dimuat ulang (" + races.all().size() + " ras). Cek konsol jika ada peringatan.");
    }

    /** Memasang ras ke pemain dan langsung menerapkan efeknya. */
    private void assign(Player p, Race r) {
        engine.reset(p);
        races.setRace(p, r);
        engine.update(p);
    }

    // ------------------------------------------------------------------ tab

    @Override
    public List<String> onTabComplete(CommandSender s, Command cmd, String alias, String[] args) {
        boolean admin = s.hasPermission(ADMIN);
        if (args.length == 1) {
            List<String> subs = new ArrayList<>(List.of("list", "info", "choose", "ability"));
            if (admin) {
                subs.addAll(List.of("set", "clear", "reload"));
            }
            return filter(subs, args[0]);
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 2) {
            if (sub.equals("choose")) {
                return filter(raceIds(admin), args[1]);
            }
            if (admin && (sub.equals("set") || sub.equals("clear") || sub.equals("info"))) {
                return filter(playerNames(), args[1]);
            }
        }
        if (args.length == 3 && admin && sub.equals("set")) {
            return filter(raceIds(true), args[2]);
        }
        return List.of();
    }

    private List<String> raceIds(boolean includeAdmin) {
        return races.all().stream()
                .filter(r -> includeAdmin || !r.adminOnly())
                .map(Race::id)
                .collect(Collectors.toList());
    }

    private static List<String> playerNames() {
        return Bukkit.getOnlinePlayers().stream().map(Player::getName).collect(Collectors.toList());
    }

    private static List<String> filter(List<String> options, String prefix) {
        String p = prefix.toLowerCase(Locale.ROOT);
        return options.stream().filter(o -> o.toLowerCase(Locale.ROOT).startsWith(p)).collect(Collectors.toList());
    }
}
