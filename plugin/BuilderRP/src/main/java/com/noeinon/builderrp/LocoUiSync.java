package com.noeinon.builderrp;

import org.bukkit.Bukkit;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.stream.Collectors;

/** Menyamakan daftar rumah di builder.ui dengan isi folder schematics. */
final class LocoUiSync {

    private LocoUiSync() {
    }

    static void sync(BuilderRP plugin, Catalog catalog) {
        File loco = new File(plugin.getDataFolder().getParentFile(), "LocoUI");
        File page = new File(loco, "content/pages/builder.ui");
        if (!page.isFile()) {
            page = new File(loco, "pages/builder.ui");
        }
        if (!page.isFile()) {
            return;
        }
        List<Catalog.Entry> all = catalog.all();
        try {
            String old = Files.readString(page.toPath(), StandardCharsets.UTF_8);
            String text = replace(old, "IDS", list(all.stream().map(Catalog.Entry::id).collect(Collectors.toList())));
            text = replace(text, "NAMA", list(all.stream().map(Catalog.Entry::display).collect(Collectors.toList())));
            text = replace(text, "TOTAL", String.valueOf(all.size()));
            // Daftar sudah urut nama, jadi tiap kategori adalah satu blok berurutan.
            List<Integer> mulai = new ArrayList<>(List.of(0));
            List<Integer> jumlah = new ArrayList<>(List.of(all.size()));
            for (String kode : List.of("001", "002", "003", "004")) {
                int first = 0;
                int count = 0;
                for (int i = 0; i < all.size(); i++) {
                    if (all.get(i).id().startsWith(kode)) {
                        if (count == 0) {
                            first = i;
                        }
                        count++;
                    }
                }
                mulai.add(first);
                jumlah.add(count);
            }
            // Tab kategori kosong disembunyikan, sisanya dirapatkan.
            List<Integer> pos = new ArrayList<>();
            int slot = 0;
            for (int n : jumlah) {
                pos.add(slot);
                if (pos.size() == 1 || n > 0) {
                    slot++;
                }
            }
            text = replace(text, "POS", pos.toString());
            text = replace(text, "MULAI", mulai.toString());
            text = replace(text, "JUMLAH", jumlah.toString());
            boolean imagesChanged = false;
            List<String> gambar = new ArrayList<>();
            List<Integer> ada = new ArrayList<>();
            File target = imageFolder(plugin, loco);
            for (Catalog.Entry e : all) {
                File png = preview(e);
                if (png == null || target == null) {
                    gambar.add("./");
                    ada.add(0);
                    continue;
                }
                String file = e.id() + ".png";
                File copy = new File(target, file);
                if (!copy.isFile() || Files.mismatch(png.toPath(), copy.toPath()) != -1) {
                    Files.copy(png.toPath(), copy.toPath(), StandardCopyOption.REPLACE_EXISTING);
                    imagesChanged = true;
                }
                gambar.add(plugin.getConfig().getString("locoui-image-path", "./{file}").replace("{file}", file));
                ada.add(1);
            }
            text = replace(text, "GAMBAR", list(gambar));
            text = replace(text, "ADA", ada.toString());
            if (text.equals(old) && !imagesChanged) {
                return;
            }
            Files.writeString(page.toPath(), text, StandardCharsets.UTF_8);
            plugin.getLogger().info("builder.ui diperbarui: " + all.size() + " rumah.");
            String reload = plugin.getConfig().getString("locoui-reload-command", "");
            if (!reload.isBlank() && plugin.isEnabled()) {
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), reload);
            }
        } catch (IOException ex) {
            plugin.getLogger().warning("Gagal memperbarui builder.ui: " + ex.getMessage());
        }
    }

    /** PNG di folder schematics dengan nama yang sama seperti file .schem. */
    private static File preview(Catalog.Entry e) {
        File[] files = e.file().toFile().getParentFile().listFiles();
        if (files != null) {
            for (File f : files) {
                if (f.getName().replace(' ', '_').equalsIgnoreCase(e.id() + ".png")) {
                    return f;
                }
            }
        }
        return null;
    }

    private static File imageFolder(BuilderRP plugin, File loco) {
        String set = plugin.getConfig().getString("locoui-image-folder", "");
        for (String path : set.isBlank() ? List.of("content/images", "images", "content/textures", "textures") : List.of(set)) {
            File folder = new File(loco, path);
            if (folder.isDirectory()) {
                return folder;
            }
        }
        plugin.getLogger().warning("Folder gambar LocoUI tidak ditemukan. Isi 'locoui-image-folder' di config.yml. "
                + "Folder yang ada: " + Arrays.toString(loco.list()) + ", content: "
                + Arrays.toString(new File(loco, "content").list()));
        return null;
    }

    private static String replace(String text, String name, String value) {
        return text.replaceFirst("(?m)^([ \\t]*const " + name + "[ \\t]*=[ \\t]*)[^\\r\\n]*",
                "$1" + Matcher.quoteReplacement(value));
    }

    private static String list(List<String> values) {
        return values.stream()
                .map(v -> "\"" + v.replaceAll("[\"\\\\$<>{}]", "") + "\"")
                .collect(Collectors.joining(", ", "[", "]"));
    }
}
