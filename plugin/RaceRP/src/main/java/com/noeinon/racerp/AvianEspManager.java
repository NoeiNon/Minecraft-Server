package com.noeinon.racerp;

import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Mengelola ESP khusus Eagle saat terbang: menampilkan kotak outline bercahaya
 * (BlockDisplay per-viewer, hanya terlihat oleh Eagle tersebut) pada player lain
 * dalam radius tertentu. Tidak mendeteksi mob dan tidak tersimpan ke chunk.
 */
public final class AvianEspManager {

    private static final Color GLOW_COLOR = Color.fromRGB(255, 215, 0);
    private static final float BOX_WIDTH = 0.6f;
    private static final float HALF_WIDTH = BOX_WIDTH / 2.0f;

    private static final Transformation STAND_TRANSFORM = new Transformation(
            new Vector3f(-HALF_WIDTH, 0.0f, -HALF_WIDTH),
            new AxisAngle4f(),
            new Vector3f(BOX_WIDTH, 1.8f, BOX_WIDTH),
            new AxisAngle4f());

    private static final Transformation SNEAK_TRANSFORM = new Transformation(
            new Vector3f(-HALF_WIDTH, 0.0f, -HALF_WIDTH),
            new AxisAngle4f(),
            new Vector3f(BOX_WIDTH, 1.5f, BOX_WIDTH),
            new AxisAngle4f());

    private final RaceRP plugin;
    private final Map<UUID, Map<UUID, BlockDisplay>> viewerMarkers = new HashMap<>();
    private final Map<UUID, Boolean> lastSneaking = new HashMap<>();

    public AvianEspManager(RaceRP plugin) {
        this.plugin = plugin;
    }

    public void update(Player viewer, double radius) {
        World world = viewer.getWorld();
        Location viewerLoc = viewer.getLocation();
        double radiusSq = radius * radius;

        Map<UUID, BlockDisplay> markers = viewerMarkers.computeIfAbsent(viewer.getUniqueId(), k -> new HashMap<>());
        Set<UUID> seen = new HashSet<>();

        for (Player target : world.getPlayers()) {
            if (target.equals(viewer) || target.isDead() || target.getGameMode() == GameMode.SPECTATOR) {
                continue;
            }
            if (target.getLocation().distanceSquared(viewerLoc) > radiusSq) {
                continue;
            }
            UUID tid = target.getUniqueId();
            seen.add(tid);

            Location loc = target.getLocation().clone();
            loc.setYaw(0.0f);
            loc.setPitch(0.0f);

            BlockDisplay display = markers.get(tid);
            if (display == null || !display.isValid() || !display.getWorld().equals(world)) {
                if (display != null && display.isValid()) {
                    display.remove();
                }
                display = spawnMarker(viewer, world, loc, target.isSneaking());
                markers.put(tid, display);
                lastSneaking.put(keyOf(viewer.getUniqueId(), tid), target.isSneaking());
            } else {
                display.teleport(loc);
                UUID key = keyOf(viewer.getUniqueId(), tid);
                boolean sneaking = target.isSneaking();
                Boolean prev = lastSneaking.put(key, sneaking);
                if (prev == null || prev != sneaking) {
                    display.setTransformation(sneaking ? SNEAK_TRANSFORM : STAND_TRANSFORM);
                }
            }
        }

        // Hapus marker target yang sudah keluar radius / world / mati / quit
        Iterator<Map.Entry<UUID, BlockDisplay>> it = markers.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, BlockDisplay> entry = it.next();
            if (!seen.contains(entry.getKey())) {
                BlockDisplay d = entry.getValue();
                if (d != null && d.isValid()) {
                    d.remove();
                }
                lastSneaking.remove(keyOf(viewer.getUniqueId(), entry.getKey()));
                it.remove();
            }
        }
    }

    private BlockDisplay spawnMarker(Player viewer, World world, Location loc, boolean sneaking) {
        return world.spawn(loc, BlockDisplay.class, d -> {
            d.setBlock(Material.WHITE_STAINED_GLASS.createBlockData());
            d.setTransformation(sneaking ? SNEAK_TRANSFORM : STAND_TRANSFORM);
            d.setGlowing(true);
            d.setGlowColorOverride(GLOW_COLOR);
            d.setBrightness(new Display.Brightness(15, 15));
            d.setTeleportDuration(2);
            d.setPersistent(false);
            d.setVisibleByDefault(false);
            viewer.showEntity(plugin, d);
        });
    }

    public void clearViewer(UUID viewerId) {
        Map<UUID, BlockDisplay> markers = viewerMarkers.remove(viewerId);
        if (markers == null) {
            return;
        }
        for (Map.Entry<UUID, BlockDisplay> e : markers.entrySet()) {
            BlockDisplay d = e.getValue();
            if (d != null && d.isValid()) {
                d.remove();
            }
            lastSneaking.remove(keyOf(viewerId, e.getKey()));
        }
    }

    public void removeTarget(UUID targetId) {
        for (Map.Entry<UUID, Map<UUID, BlockDisplay>> entry : viewerMarkers.entrySet()) {
            BlockDisplay d = entry.getValue().remove(targetId);
            if (d != null && d.isValid()) {
                d.remove();
            }
            lastSneaking.remove(keyOf(entry.getKey(), targetId));
        }
    }

    public void clearAll() {
        for (Map<UUID, BlockDisplay> markers : viewerMarkers.values()) {
            for (BlockDisplay d : markers.values()) {
                if (d != null && d.isValid()) {
                    d.remove();
                }
            }
        }
        viewerMarkers.clear();
        lastSneaking.clear();
    }

    private static UUID keyOf(UUID viewerId, UUID targetId) {
        return new UUID(viewerId.getMostSignificantBits() ^ targetId.getMostSignificantBits(),
                viewerId.getLeastSignificantBits() ^ targetId.getLeastSignificantBits());
    }
}
