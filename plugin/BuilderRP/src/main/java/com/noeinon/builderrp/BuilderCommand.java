package com.noeinon.builderrp;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

public final class BuilderCommand implements TabExecutor {

    private static final String PERM = "builderrp.builder";
    private static final String ADMIN = "builderrp.admin";

    private final BuilderRP plugin;
    private final Catalog catalog;
    private final SiteManager sites;
    private final HologramService holograms;
    private final BlueprintItems items;

    /** Klien yang diketik di /bld menu, dipakai saat builder memilih rumah dari HUD. */
    private final Map<UUID, String> pendingClient = new HashMap<>();

    public BuilderCommand(BuilderRP plugin, Catalog catalog, SiteManager sites,
                          HologramService holograms, BlueprintItems items) {
        this.plugin = plugin;
        this.catalog = catalog;
        this.sites = sites;
        this.holograms = holograms;
        this.items = items;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
        boolean admin = sender.hasPermission(ADMIN);
        if (!sub.equals("help") && !sender.hasPermission(PERM) && !admin) {
            plugin.send(sender, "<red>Kamu bukan builder.");
            return true;
        }
        switch (sub) {
            case "menu" -> menu(sender, args);
            case "pick" -> pick(sender, args);
            case "layer" -> layer(sender, args);
            case "rotate" -> rotate(sender);
            case "lock" -> lock(sender, true);
            case "unlock" -> lock(sender, false);
            case "progress" -> progress(sender);
            case "item" -> item(sender, args);
            case "sites" -> list(sender, args);
            case "remove" -> remove(sender, args);
            case "give" -> give(sender, args);
            case "list" -> catalogList(sender);
            case "reload" -> reload(sender);
            default -> help(sender);
        }
        return true;
    }

    private void help(CommandSender s) {
        plugin.send(s, "<white>/bld menu [klien] <gray>- pilih rumah (blueprint)");
        plugin.send(s, "<white>/bld layer <nomor|up|down> <gray>- ganti layer");
        plugin.send(s, "<white>/bld rotate <gray>- putar 90 derajat (sebelum lock)");
        plugin.send(s, "<white>/bld lock | unlock <gray>- kunci / buka posisi");
        plugin.send(s, "<white>/bld progress <gray>- persentase selesai");
        plugin.send(s, "<white>/bld sites <gray>- daftar blueprint aktifmu");
        plugin.send(s, "<white>/bld item <nomor> <gray>- ambil lagi item blueprint yang hilang");
        plugin.send(s, "<white>/bld remove <nomor> <gray>- hapus blueprint");
        if (s.hasPermission(ADMIN)) {
            plugin.send(s, "<white>/bld give <pemain> <id> [klien] <gray>- beri blueprint");
            plugin.send(s, "<white>/bld list | reload <gray>- admin");
        }
    }

    // ------------------------------------------------------------------ builder

    private void menu(CommandSender s, String[] args) {
        if (!(s instanceof Player p)) {
            plugin.send(s, "<red>Hanya untuk pemain.");
            return;
        }
        if (catalog.all().isEmpty()) {
            plugin.send(p, "<red>Belum ada schematic di server.");
            return;
        }
        String client = args.length >= 2 ? String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length)) : "";
        if (Bukkit.getPluginManager().isPluginEnabled("LocoUI")) {
            pendingClient.put(p.getUniqueId(), client);
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "locoui open builder " + p.getName());
            return;
        }
        new BlueprintMenu(catalog, client, 0).open(p);
    }

    /** Dipanggil kartu di HUD LocoUI: /bld pick <id> */
    private void pick(CommandSender s, String[] args) {
        if (!(s instanceof Player p)) {
            plugin.send(s, "<red>Hanya untuk pemain.");
            return;
        }
        Catalog.Entry e = args.length >= 2 ? catalog.entry(args[1]) : null;
        if (e == null) {
            plugin.send(p, "<red>Rumah tidak ditemukan di server.");
            return;
        }
        String client = pendingClient.getOrDefault(p.getUniqueId(), "");
        p.getInventory().addItem(items.create(e, client, null))
                .values().forEach(left -> p.getWorld().dropItemNaturally(p.getLocation(), left));
        plugin.send(p, "<green>Blueprint " + BuilderRP.esc(e.display()) + " diambil.");
    }

    /** Site yang sedang dikerjakan: yang paling dekat dengan pemain. */
    private SiteManager.Site active(Player p) {
        SiteManager.Site s = sites.nearest(p.getUniqueId(), p.getLocation(), 256, false);
        if (s == null) {
            plugin.send(p, "<red>Tidak ada blueprint aktifmu di dekat sini. Lihat /bld sites.");
        }
        return s;
    }

    private void layer(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) {
            plugin.send(sender, "<red>Hanya untuk pemain.");
            return;
        }
        SiteManager.Site s = active(p);
        if (s == null) {
            return;
        }
        Blueprint bp = catalog.get(s.blueprintId);
        if (bp == null) {
            return;
        }
        if (args.length < 2) {
            plugin.send(p, "<gray>Layer sekarang " + (s.layer + 1) + "/" + bp.height() + ". Pakai /bld layer <nomor|up|down>");
            return;
        }
        int target;
        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "up" -> target = s.layer + 1;
            case "down" -> target = s.layer - 1;
            default -> {
                try {
                    target = Integer.parseInt(args[1]) - 1;
                } catch (NumberFormatException ex) {
                    plugin.send(p, "<red>Masukkan nomor layer, up, atau down.");
                    return;
                }
            }
        }
        s.layer = Math.max(0, Math.min(bp.height() - 1, target));
        sites.save();
        holograms.update(s);
        plugin.send(p, "<green>Layer " + (s.layer + 1) + "/" + bp.height());
    }

    private void rotate(CommandSender sender) {
        if (!(sender instanceof Player p)) {
            plugin.send(sender, "<red>Hanya untuk pemain.");
            return;
        }
        SiteManager.Site s = active(p);
        if (s == null) {
            return;
        }
        if (s.locked) {
            plugin.send(p, "<red>Posisi terkunci. Buka dulu dengan /bld unlock.");
            return;
        }
        Blueprint bp = catalog.get(s.blueprintId);
        if (bp == null) {
            return;
        }
        // Putar dengan titik tengah denah tetap di tempat.
        int cx = s.x + bp.width(s.rotation) / 2;
        int cz = s.z + bp.length(s.rotation) / 2;
        s.rotation = (s.rotation + 1) % 4;
        s.x = cx - bp.width(s.rotation) / 2;
        s.z = cz - bp.length(s.rotation) / 2;
        sites.save();
        holograms.update(s);
        plugin.send(p, "<green>Diputar 90 derajat searah jarum jam.");
    }

    private void lock(CommandSender sender, boolean lock) {
        if (!(sender instanceof Player p)) {
            plugin.send(sender, "<red>Hanya untuk pemain.");
            return;
        }
        SiteManager.Site s = active(p);
        if (s == null) {
            return;
        }
        s.locked = lock;
        sites.save();
        plugin.send(p, lock ? "<green>Posisi dikunci. Stick tidak menggeser lagi."
                : "<green>Posisi dibuka. Stick bisa menggeser lagi.");
    }

    private void progress(CommandSender sender) {
        if (!(sender instanceof Player p)) {
            plugin.send(sender, "<red>Hanya untuk pemain.");
            return;
        }
        SiteManager.Site s = active(p);
        if (s == null) {
            return;
        }
        int[] pr = holograms.progress(s);
        if (pr == null || pr[1] == 0) {
            plugin.send(p, "<red>Tidak bisa menghitung progres (chunk belum dimuat?).");
            return;
        }
        plugin.send(p, "<gold>" + BuilderRP.esc(s.blueprintId) + "<gray>: <white>" + pr[0] + "/" + pr[1]
                + " blok <gray>(" + (pr[0] * 100 / pr[1]) + "%)");
    }

    private void list(CommandSender sender, String[] args) {
        UUID target;
        if (args.length >= 2 && sender.hasPermission(ADMIN)) {
            Player t = Bukkit.getPlayerExact(args[1]);
            if (t == null) {
                plugin.send(sender, "<red>Pemain tidak ditemukan.");
                return;
            }
            target = t.getUniqueId();
        } else if (sender instanceof Player p) {
            target = p.getUniqueId();
        } else {
            plugin.send(sender, "<red>Sebutkan nama pemain.");
            return;
        }
        List<SiteManager.Site> own = sites.ownedBy(target);
        if (own.isEmpty()) {
            plugin.send(sender, "<yellow>Belum ada blueprint aktif.");
            return;
        }
        for (int i = 0; i < own.size(); i++) {
            SiteManager.Site s = own.get(i);
            plugin.send(sender, "<white>" + (i + 1) + ". <gold>" + BuilderRP.esc(s.blueprintId)
                    + " <gray>@ " + s.world + " " + s.x + ", " + s.y + ", " + s.z
                    + (s.client.isBlank() ? "" : " <gray>(klien " + BuilderRP.esc(s.client) + ")")
                    + (s.locked ? " <gray>[terkunci]" : ""));
        }
    }

    private SiteManager.Site byNumber(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) {
            plugin.send(sender, "<red>Hanya untuk pemain.");
            return null;
        }
        if (args.length < 2) {
            plugin.send(p, "<red>Pakai: /bld " + args[0] + " <nomor> (lihat /bld sites)");
            return null;
        }
        List<SiteManager.Site> own = sites.ownedBy(p.getUniqueId());
        try {
            int n = Integer.parseInt(args[1]);
            if (n >= 1 && n <= own.size()) {
                return own.get(n - 1);
            }
        } catch (NumberFormatException ignored) {
            // jatuh ke pesan di bawah
        }
        plugin.send(p, "<red>Nomor tidak valid (lihat /bld sites).");
        return null;
    }

    private void item(CommandSender sender, String[] args) {
        SiteManager.Site s = byNumber(sender, args);
        Catalog.Entry e = s == null ? null : catalog.entry(s.blueprintId);
        if (s == null || e == null) {
            return;
        }
        Player p = (Player) sender;
        ItemStack it = items.create(e, s.client, s.id);
        p.getInventory().addItem(it).values().forEach(left -> p.getWorld().dropItemNaturally(p.getLocation(), left));
        plugin.send(p, "<green>Item blueprint diberikan.");
    }

    private void remove(CommandSender sender, String[] args) {
        SiteManager.Site s = byNumber(sender, args);
        if (s == null) {
            return;
        }
        holograms.clear(s.id);
        sites.remove(s.id);
        plugin.send(sender, "<green>Blueprint " + BuilderRP.esc(s.blueprintId) + " dihapus (blok yang sudah dibangun tetap).");
    }

    // ------------------------------------------------------------------ admin

    private void give(CommandSender s, String[] args) {
        if (!s.hasPermission(ADMIN)) {
            plugin.send(s, "<red>Kamu tidak punya izin.");
            return;
        }
        if (args.length < 3) {
            plugin.send(s, "<red>Pakai: /bld give <pemain> <id> [klien]");
            return;
        }
        Player t = Bukkit.getPlayerExact(args[1]);
        Catalog.Entry e = catalog.entry(args[2]);
        if (t == null || e == null) {
            plugin.send(s, "<red>Pemain atau id schematic tidak ditemukan (/bld list).");
            return;
        }
        String client = args.length >= 4 ? String.join(" ", java.util.Arrays.copyOfRange(args, 3, args.length)) : "";
        t.getInventory().addItem(items.create(e, client, null))
                .values().forEach(left -> t.getWorld().dropItemNaturally(t.getLocation(), left));
        plugin.send(s, "<green>Blueprint " + BuilderRP.esc(e.display()) + " diberikan ke " + BuilderRP.esc(t.getName()) + ".");
    }

    private void catalogList(CommandSender s) {
        if (!s.hasPermission(ADMIN)) {
            plugin.send(s, "<red>Kamu tidak punya izin.");
            return;
        }
        List<String> ids = catalog.all().stream().map(Catalog.Entry::id).collect(Collectors.toList());
        plugin.send(s, "<white>" + ids.size() + " schematic: <gray>" + (ids.isEmpty() ? "-" : BuilderRP.esc(String.join(", ", ids))));
    }

    private void reload(CommandSender s) {
        if (!s.hasPermission(ADMIN)) {
            plugin.send(s, "<red>Kamu tidak punya izin.");
            return;
        }
        plugin.reloadAll();
        plugin.send(s, "<green>Dimuat ulang (" + catalog.all().size() + " schematic). Cek konsol jika ada peringatan.");
    }

    // ------------------------------------------------------------------ tab

    @Override
    public List<String> onTabComplete(CommandSender s, Command cmd, String alias, String[] args) {
        boolean admin = s.hasPermission(ADMIN);
        if (args.length == 1) {
            List<String> subs = new ArrayList<>(List.of("menu", "layer", "rotate", "lock", "unlock",
                    "progress", "item", "sites", "remove"));
            if (admin) {
                subs.addAll(List.of("give", "list", "reload"));
            }
            return filter(subs, args[0]);
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 2 && sub.equals("layer")) {
            return filter(List.of("up", "down"), args[1]);
        }
        if (admin && sub.equals("give")) {
            if (args.length == 2) {
                return filter(Bukkit.getOnlinePlayers().stream().map(Player::getName).collect(Collectors.toList()), args[1]);
            }
            if (args.length == 3) {
                return filter(catalog.all().stream().map(Catalog.Entry::id).collect(Collectors.toList()), args[2]);
            }
        }
        return List.of();
    }

    private static List<String> filter(List<String> options, String prefix) {
        String p = prefix.toLowerCase(Locale.ROOT);
        return options.stream().filter(o -> o.toLowerCase(Locale.ROOT).startsWith(p)).collect(Collectors.toList());
    }
}
