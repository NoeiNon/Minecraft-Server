package com.noeinon.builderrp;

import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Menampilkan blueprint sebagai hologram blok (BlockDisplay) HANYA untuk builder pemilik site,
 * dan hanya untuk layer yang sedang dikerjakan. Blok yang sudah benar tidak ditampilkan lagi.
 */
public final class HologramService {

    private static final String TAG = "builderrp_holo";

    private static final class Holo {
        BlockDisplay entity;
        boolean wrong;
    }

    private static final class View {
        int layer = -1;
        int rot = -1;
        int x;
        int y;
        int z;
        int layerTotal;
        int layerDone;
        boolean sawIncomplete;
        final Map<Long, Holo> holos = new HashMap<>();
    }

    private final BuilderRP plugin;
    private final SiteManager sites;
    private final Catalog catalog;
    private final Map<UUID, View> views = new HashMap<>();
    private final Set<UUID> finished = new HashSet<>();

    public HologramService(BuilderRP plugin, SiteManager sites, Catalog catalog) {
        this.plugin = plugin;
        this.sites = sites;
        this.catalog = catalog;
    }

    // ------------------------------------------------------------------ loop

    public void tickAll() {
        for (SiteManager.Site s : sites.all()) {
            update(s);
        }
    }

    public void update(SiteManager.Site s) {
        Player owner = Bukkit.getPlayer(s.owner);
        World w = sites.world(s);
        Blueprint bp = catalog.get(s.blueprintId);
        if (owner == null || w == null || bp == null || !owner.getWorld().equals(w)) {
            clear(s.id);
            return;
        }
        double cx = s.x + bp.width(s.rotation) / 2.0;
        double cz = s.z + bp.length(s.rotation) / 2.0;
        double dist = Math.hypot(owner.getLocation().getX() - cx, owner.getLocation().getZ() - cz);
        double reach = plugin.getConfig().getDouble("view-distance", 64.0)
                + Math.max(bp.width(s.rotation), bp.length(s.rotation)) / 2.0;
        if (dist > reach) {
            clear(s.id);
            return;
        }

        View v = views.computeIfAbsent(s.id, k -> new View());
        if (v.layer != s.layer) {
            v.sawIncomplete = false;
        }
        if (v.layer != s.layer || v.rot != s.rotation || v.x != s.x || v.y != s.y || v.z != s.z) {
            removeEntities(v);
            v.layer = s.layer;
            v.rot = s.rotation;
            v.x = s.x;
            v.y = s.y;
            v.z = s.z;
        }
        refresh(s, bp, w, owner, v);

        // Pindah layer otomatis HANYA saat layer ini berubah dari belum selesai menjadi selesai.
        // (Layer yang sudah selesai lalu dipilih manual tidak akan dilompati lagi.)
        if (v.layerTotal > 0 && v.layerDone < v.layerTotal) {
            v.sawIncomplete = true;
        } else if (v.sawIncomplete && v.layerTotal > 0 && plugin.getConfig().getBoolean("auto-layer", true)
                && s.layer < bp.height() - 1) {
            int next = s.layer + 1;
            while (next < bp.height() - 1 && bp.layer(next, s.rotation).isEmpty()) {
                next++;
            }
            s.layer = next;
            sites.save();
            plugin.actionBar(owner, "<green>Layer selesai! Lanjut ke layer " + (s.layer + 1) + "/" + bp.height());
            return;
        }

        if (s.layer >= bp.height() - 1 && v.layerTotal > 0 && v.layerTotal == v.layerDone) {
            if (finished.add(s.id)) {
                plugin.send(owner, "<green>Bangunan <gold>" + BuilderRP.esc(s.blueprintId) + "<green> selesai dibangun!");
            }
        } else {
            finished.remove(s.id);
        }
    }

    private void refresh(SiteManager.Site s, Blueprint bp, World w, Player owner, View v) {
        BlockData[] pal = bp.palette(s.rotation);
        List<Blueprint.Cell> cells = bp.layer(s.layer, s.rotation);
        int max = plugin.getConfig().getInt("max-holograms", 1500);
        boolean exact = "exact".equalsIgnoreCase(plugin.getConfig().getString("match-mode", "material"));
        int wy = s.y + s.layer;
        int total = cells.size();
        int done = 0;
        Set<Long> seen = new HashSet<>();

        for (Blueprint.Cell c : cells) {
            int wx = s.x + c.dx();
            int wz = s.z + c.dz();
            if (!w.isChunkLoaded(wx >> 4, wz >> 4)) {
                total--;   // chunk belum dimuat: tidak dihitung
                continue;
            }
            Block b = w.getBlockAt(wx, wy, wz);
            BlockData want = pal[c.palette()];
            long key = ((long) c.dx() << 32) | (c.dz() & 0xFFFFFFFFL);
            if (matches(b, want, exact)) {
                done++;
                continue;
            }
            boolean wrong = !(b.getType().isAir() || b.isReplaceable());
            seen.add(key);
            Holo h = v.holos.get(key);
            if (h != null && !h.entity.isValid()) {
                v.holos.remove(key);   // entity hilang (chunk di-unload, dll): buat ulang
                h = null;
            }
            if (h == null) {
                if (v.holos.size() >= max) {
                    continue;
                }
                h = new Holo();
                h.wrong = wrong;
                h.entity = spawn(w, wx, wy, wz, want, wrong, owner);
                v.holos.put(key, h);
            } else {
                if (!owner.canSee(h.entity)) {
                    owner.showEntity(plugin, h.entity);   // visibilitas bisa hilang saat keluar/masuk jarak render
                }
                if (h.wrong != wrong) {
                    h.wrong = wrong;
                    if (plugin.getConfig().getBoolean("glow", true)) {
                        h.entity.setGlowColorOverride(wrong ? Color.RED : Color.WHITE);
                    }
                }
            }
        }

        Iterator<Map.Entry<Long, Holo>> it = v.holos.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Long, Holo> en = it.next();
            if (!seen.contains(en.getKey())) {
                en.getValue().entity.remove();
                it.remove();
            }
        }
        v.layerTotal = total;
        v.layerDone = done;
    }

    private BlockDisplay spawn(World w, int x, int y, int z, BlockData data, boolean wrong, Player owner) {
        float scale = (float) plugin.getConfig().getDouble("hologram-scale", 0.6);
        float offset = (1f - scale) / 2f;
        boolean glow = plugin.getConfig().getBoolean("glow", true);
        BlockDisplay d = w.spawn(new Location(w, x, y, z), BlockDisplay.class, e -> {
            e.setVisibleByDefault(false);
            e.setPersistent(false);
            e.addScoreboardTag(TAG);
            e.setBlock(data);
            e.setBrightness(new Display.Brightness(15, 15));
            e.setTransformation(new Transformation(
                    new Vector3f(offset, offset, offset), new AxisAngle4f(),
                    new Vector3f(scale, scale, scale), new AxisAngle4f()));
            if (glow) {
                e.setGlowing(true);
                e.setGlowColorOverride(wrong ? Color.RED : Color.WHITE);
            }
        });
        owner.showEntity(plugin, d);
        return d;
    }

    // ------------------------------------------------------------------ hitung

    public static boolean matches(Block b, BlockData want, boolean exact) {
        return exact ? b.getBlockData().matches(want) : b.getType() == want.getMaterial();
    }

    /** {selesai, total} pada satu layer (hanya chunk yang sudah dimuat). */
    private int[] count(SiteManager.Site s, Blueprint bp, World w, int layer) {
        BlockData[] pal = bp.palette(s.rotation);
        boolean exact = "exact".equalsIgnoreCase(plugin.getConfig().getString("match-mode", "material"));
        int done = 0;
        int total = 0;
        for (Blueprint.Cell c : bp.layer(layer, s.rotation)) {
            int wx = s.x + c.dx();
            int wz = s.z + c.dz();
            if (!w.isChunkLoaded(wx >> 4, wz >> 4)) {
                continue;
            }
            total++;
            if (matches(w.getBlockAt(wx, s.y + layer, wz), pal[c.palette()], exact)) {
                done++;
            }
        }
        return new int[] {done, total};
    }

    /** {selesai, total} untuk seluruh bangunan (dipakai /bld progress), atau null jika gagal. */
    public int[] progress(SiteManager.Site s) {
        World w = sites.world(s);
        Blueprint bp = catalog.get(s.blueprintId);
        if (w == null || bp == null) {
            return null;
        }
        int done = 0;
        int total = 0;
        for (int y = 0; y < bp.height(); y++) {
            int[] c = count(s, bp, w, y);
            done += c[0];
            total += c[1];
        }
        return new int[] {done, total};
    }

    /** Teks status layer untuk action bar, atau null jika hologram site ini tidak tampil. */
    public String layerStatus(SiteManager.Site s) {
        View v = views.get(s.id);
        Blueprint bp = catalog.cached(s.blueprintId);
        if (v == null || bp == null) {
            return null;
        }
        return "Layer " + (s.layer + 1) + "/" + bp.height() + " (Y=" + (s.y + s.layer) + ") - "
                + v.layerDone + "/" + v.layerTotal + " blok";
    }

    // ------------------------------------------------------------------ bersih-bersih

    public void clear(UUID siteId) {
        View v = views.remove(siteId);
        if (v != null) {
            removeEntities(v);
        }
    }

    private static void removeEntities(View v) {
        for (Holo h : v.holos.values()) {
            if (h.entity != null) {
                h.entity.remove();
            }
        }
        v.holos.clear();
    }

    public void clearAll() {
        for (View v : views.values()) {
            removeEntities(v);
        }
        views.clear();
        finished.clear();
    }

    /** Membuang hologram sisa (mis. setelah server crash) di semua dunia. */
    public void purgeLeftovers() {
        for (World w : Bukkit.getWorlds()) {
            for (BlockDisplay d : w.getEntitiesByClass(BlockDisplay.class)) {
                if (d.getScoreboardTags().contains(TAG)) {
                    d.remove();
                }
            }
        }
    }
}
