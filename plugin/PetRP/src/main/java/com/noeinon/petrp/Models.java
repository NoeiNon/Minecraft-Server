package com.noeinon.petrp;

import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.logging.Level;

/** Daftar pet dari plugins/PetRP/models, dan sambungan ke BetterModel (lewat reflection). */
final class Models {

    /** Pet bawaan untuk tes kalau belum ada file bbmodel. */
    static final String DEFAULT = "phantom";

    private final PetRP plugin;
    private final List<String> ids = new ArrayList<>();

    Models(PetRP plugin) {
        this.plugin = plugin;
    }

    List<String> ids() {
        return ids.isEmpty() ? List.of(DEFAULT) : List.copyOf(ids);
    }

    boolean isModel(String id) {
        return ids.contains(id);
    }

    void reload() {
        ids.clear();
        File source = new File(plugin.getDataFolder(), "models");
        source.mkdirs();
        File[] files = source.listFiles((dir, name) -> name.toLowerCase(Locale.ROOT).endsWith(".bbmodel"));
        if (files == null || files.length == 0) {
            return;
        }
        File target = new File(plugin.getDataFolder().getParentFile(), "BetterModel/models");
        boolean better = target.isDirectory();
        if (!better) {
            plugin.getLogger().warning("Folder plugins/BetterModel/models tidak ada, model belum bisa tampil.");
        }
        boolean changed = false;
        for (File file : files) {
            String id = file.getName().substring(0, file.getName().length() - ".bbmodel".length())
                    .toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "_");
            File copy = new File(target, id + ".bbmodel");
            try {
                if (better && (!copy.isFile() || Files.mismatch(file.toPath(), copy.toPath()) != -1)) {
                    Files.copy(file.toPath(), copy.toPath(), StandardCopyOption.REPLACE_EXISTING);
                    changed = true;
                }
                ids.add(id);
            } catch (IOException ex) {
                plugin.getLogger().warning("Gagal menyalin " + file.getName() + ": " + ex.getMessage());
            }
        }
        ids.sort(String::compareTo);
        if (changed) {
            // Tunggu semua plugin aktif sebelum menyuruh BetterModel memuat ulang.
            Bukkit.getScheduler().runTaskLater(plugin,
                    () -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "bettermodel reload"), 40L);
        }
    }

    /** Menempelkan model ke entity. Mengembalikan tracker BetterModel, atau null kalau gagal. */
    Object attach(Entity entity, String id) {
        Plugin better = Bukkit.getPluginManager().getPlugin("BetterModel");
        if (better == null || !better.isEnabled()) {
            return null;
        }
        try {
            ClassLoader loader = better.getClass().getClassLoader();
            Class<?> api = Class.forName("kr.toxicity.model.api.BetterModel", true, loader);
            Object renderer = ((Optional<?>) api.getMethod("model", String.class).invoke(null, id)).orElse(null);
            if (renderer == null) {
                plugin.getLogger().warning("Model '" + id + "' belum dimuat BetterModel. Coba /bettermodel reload.");
                return null;
            }
            Class<?> adapter = Class.forName("kr.toxicity.model.api.bukkit.platform.BukkitAdapter", true, loader);
            Object adapted = call(adapter, null, "adapt", entity);
            return call(renderer.getClass(), renderer, "getOrCreate", adapted);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            plugin.getLogger().log(Level.WARNING, "Gagal memasang model BetterModel", ex);
            return null;
        }
    }

    /** true kalau model punya salah satu animasi ini. */
    boolean has(Object tracker, List<String> animations) {
        try {
            Object renderer = tracker.getClass().getMethod("renderer").invoke(tracker);
            for (String name : animations) {
                if (((Optional<?>) call(renderer.getClass(), renderer, "animation", name)).isPresent()) {
                    return true;
                }
            }
        } catch (ReflectiveOperationException | RuntimeException ex) {
            plugin.getLogger().log(Level.WARNING, "Gagal membaca daftar animasi", ex);
        }
        return false;
    }

    /** Memutar animasi. false kalau model tidak punya animasi dengan nama itu. */
    boolean play(Object tracker, String animation) {
        try {
            return (Boolean) call(tracker.getClass(), tracker, "animate", animation);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            plugin.getLogger().log(Level.WARNING, "Gagal memutar animasi " + animation, ex);
            return false;
        }
    }

    void stop(Object tracker, String animation) {
        try {
            call(tracker.getClass(), tracker, "stopAnimation", animation);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            plugin.getLogger().log(Level.WARNING, "Gagal menghentikan animasi " + animation, ex);
        }
    }

    /** Memanggil method satu parameter yang cocok dengan argumennya. */
    private static Object call(Class<?> type, Object target, String name, Object arg)
            throws ReflectiveOperationException {
        for (Method m : type.getMethods()) {
            if (m.getName().equals(name) && m.getParameterCount() == 1
                    && m.getParameterTypes()[0].isInstance(arg)) {
                m.setAccessible(true);
                return m.invoke(target, arg);
            }
        }
        throw new NoSuchMethodException(type.getName() + "." + name);
    }
}
