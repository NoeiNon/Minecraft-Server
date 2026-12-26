package com.noeinon.petrp;

import io.papermc.paper.entity.TeleportFlag;
import org.bukkit.Bukkit;
import org.bukkit.Input;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Phantom;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

final class PetManager {

    static final class Pet {
        LivingEntity body;
        ArmorStand seat;
        LivingEntity mount;      // yang diduduki pemilik (pelana untuk bbmodel)
        double rideHeight;       // tinggi pelana dari kaki pet
        float yaw;               // arah hadap pet, mengejar kamera pelan-pelan
        float pitch;
        double speed;            // kecepatan sekarang, naik turun bertahap
        boolean sneakHeld;
        boolean ending;
        Object tracker;          // null kalau pet tidak memakai bbmodel
        String state = "idle";
        String playing;          // animasi yang sedang diputar di atas idle
        boolean canFly = true;   // bbmodel: hanya kalau punya animasi terbang
        boolean canSwim;         // bbmodel: hanya kalau punya animasi renang
        double fall;             // kecepatan jatuh / lompat pet darat
    }

    private final PetRP plugin;
    private final Map<UUID, Pet> pets = new HashMap<>();
    private final Set<UUID> summoning = new HashSet<>();

    PetManager(PetRP plugin) {
        this.plugin = plugin;
    }

    Pet of(Player p) {
        return pets.get(p.getUniqueId());
    }

    /** Pet yang badan atau kursinya adalah entity ini. */
    Pet byEntity(Entity e) {
        for (Pet pet : pets.values()) {
            if (pet.body.equals(e) || pet.mount.equals(e) || pet.seat.equals(e)) {
                return pet;
            }
        }
        return null;
    }

    private void blink(Player p) {
        p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 25, 0, false, false, false));
    }

    void summon(Player p) {
        UUID id = p.getUniqueId();
        if (plugin.active(p) == null) {
            p.sendMessage("Pilih pet dulu di Penjaga Pet.");
            return;
        }
        if (pets.containsKey(id) || p.isInsideVehicle() || !summoning.add(id)) {
            return;
        }
        blink(p);
        p.getWorld().playSound(p.getLocation(), Sound.ITEM_GOAT_HORN_SOUND_6, 1f, 1f);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            summoning.remove(id);
            // Peluit harus masih dipegang (tidak mati, keluar, atau pindah slot).
            if (!p.isOnline() || p.isDead() || p.isInsideVehicle()
                    || !plugin.is(p.getInventory().getItemInMainHand(), "whistle")) {
                return;
            }
            spawn(p);
        }, 8L);
    }

    private void spawn(Player p) {
        String chosen = plugin.active(p);
        if (chosen == null) {
            return;
        }
        boolean model = plugin.models().isModel(chosen);
        Location at = p.getLocation().add(0, 0.5, 0);
        String path = model ? "model-base" : "entity";
        String fallback = model ? "ARMOR_STAND" : "PHANTOM";
        EntityType type;
        try {
            type = EntityType.valueOf(plugin.getConfig().getString(path, fallback).toUpperCase());
        } catch (IllegalArgumentException ex) {
            type = EntityType.valueOf(fallback);
        }
        if (type.getEntityClass() == null || !LivingEntity.class.isAssignableFrom(type.getEntityClass())) {
            type = EntityType.valueOf(fallback);
        }
        Pet pet = new Pet();
        pet.body = (LivingEntity) at.getWorld().spawnEntity(at, type);
        pet.body.addScoreboardTag(PetRP.TAG);
        pet.body.setPersistent(false);
        pet.body.setInvulnerable(true);
        pet.body.setSilent(true);
        pet.body.setGravity(false);
        pet.body.setCollidable(false);
        if (pet.body instanceof Mob mob) {
            mob.setAI(false);
        }
        if (pet.body instanceof Phantom phantom) {
            phantom.setShouldBurnInDay(false);
        }
        AttributeInstance scale = pet.body.getAttribute(Attribute.SCALE);
        if (scale != null && !model) {
            scale.setBaseValue(plugin.getConfig().getDouble("scale", 3.0));
        }
        pet.seat = at.getWorld().spawn(seatLocation(at), ArmorStand.class, s -> {
            s.addScoreboardTag(PetRP.TAG);
            s.setPersistent(false);
            s.setInvisible(true);
            s.setMarker(true);
            s.setGravity(false);
            s.setInvulnerable(true);
        });
        if (model) {
            pet.tracker = plugin.models().attach(pet.body, chosen);
            if (pet.tracker != null) {
                pet.body.setInvisible(true);
                pet.canFly = plugin.models().has(pet.tracker, plugin.getConfig().getStringList("animations.fly"));
                pet.canSwim = plugin.models().has(pet.tracker, plugin.getConfig().getStringList("animations.swim"));
            } else {
                p.sendMessage("Model gagal dimuat, cek console.");
            }
        }
        pet.yaw = p.getLocation().getYaw();
        pet.mount = pet.body;
        if (pet.tracker != null) {
            // bbmodel: pelana terpisah supaya tinggi duduk bisa diatur.
            pet.rideHeight = cfg("ride-heights." + chosen, cfg("ride-height", 1.0));
            pet.mount = at.getWorld().spawn(at.clone().add(0, pet.rideHeight, 0), ArmorStand.class, a -> {
                a.addScoreboardTag(PetRP.TAG);
                a.setPersistent(false);
                a.setInvisible(true);
                a.setMarker(true);
                a.setGravity(false);
                a.setInvulnerable(true);
            });
        }
        pet.sneakHeld = p.getCurrentInput().isSneak();
        pets.put(p.getUniqueId(), pet);
        p.getInventory().setItemInMainHand(null);   // peluit hilang selama pet keluar
        p.getPersistentDataContainer().set(plugin.outKey(), PersistentDataType.BYTE, (byte) 1);
        pet.mount.addPassenger(p);
    }

    private Location seatLocation(Location body) {
        Vector back = body.getDirection().setY(0);
        if (back.lengthSquared() > 0) {
            back.normalize().multiply(-plugin.getConfig().getDouble("seat-back", 1.2));
        }
        return body.clone().add(back).add(0, plugin.getConfig().getDouble("seat-up", 0.2), 0);
    }

    static boolean onGround(Location l) {
        return solid(l.clone().add(0, -0.3, 0));
    }

    private static boolean solid(Location l) {
        return !l.getBlock().isPassable() || l.getBlock().isLiquid();
    }

    /** Ada tanah atau air dalam jarak sekian blok di bawah. */
    private static boolean nearGround(Location l, double distance) {
        for (double d = 0.3; d <= distance; d += 0.5) {
            if (solid(l.clone().add(0, -d, 0))) {
                return true;
            }
        }
        return false;
    }

    /** Shift ditekan (bukan ditahan) saat sudah di tanah: simpan pet. */
    private void dismiss(Player p, Pet pet) {
        pet.ending = true;
        blink(p);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (pets.get(p.getUniqueId()) == pet) {
                end(p);
            }
        }, 8L);
    }

    void tick() {
        for (UUID id : new ArrayList<>(pets.keySet())) {
            Player p = Bukkit.getPlayer(id);
            Pet pet = pets.get(id);
            if (p == null) {
                continue;
            }
            if (!pet.body.isValid() || !p.getWorld().equals(pet.body.getWorld())) {
                end(p);
                continue;
            }
            // Terlepas karena teleport dsb: simpan pet, jangan tarik pemain kembali.
            if (!pet.mount.getPassengers().contains(p)) {
                end(p);
                continue;
            }
            move(p, pet);
        }
    }

    private enum Mode { GROUND, WATER, AIR }

    private double cfg(String path, double def) {
        return plugin.getConfig().getDouble(path, def);
    }

    private static boolean water(Location l) {
        return l.getBlock().getType() == Material.WATER;
    }

    /** Berdiri di atas blok padat (air tidak dihitung). */
    private static boolean onLand(Location l) {
        return !l.clone().add(0, -0.3, 0).getBlock().isPassable();
    }

    private void move(Player p, Pet pet) {
        Input in = p.getCurrentInput();
        Location from = pet.body.getLocation();
        boolean inWater = water(from);
        boolean pressed = in.isSneak() && !pet.sneakHeld;
        pet.sneakHeld = in.isSneak();
        // Di air, Shift dipakai untuk menyelam, bukan menyimpan pet.
        if (pressed && !pet.ending && !inWater && nearGround(from, 1.0)) {
            dismiss(p, pet);
        }

        boolean forward = !pet.ending && in.isForward();
        boolean back = !pet.ending && in.isBackward() && !forward;
        boolean up = !pet.ending && in.isJump();
        boolean down = !pet.ending && in.isSneak();
        boolean sprint = forward && in.isSprint();

        Mode mode = inWater ? Mode.WATER
                : pet.canFly && (up || !onLand(from)) ? Mode.AIR : Mode.GROUND;

        double speed = switch (mode) {
            case GROUND -> sprint ? cfg("run-speed", 0.4) : cfg("walk-speed", 0.22);
            case WATER -> sprint ? cfg("swim-sprint-speed", 0.25) : cfg("swim-speed", 0.15);
            case AIR -> sprint ? cfg("sprint-speed", 1.0) : cfg("speed", 0.6);
        };
        if (back) {
            speed = -Math.min(speed, cfg("back-speed", 0.2));
        }

        // Pet berbelok bertahap, hanya saat berjalan (kamera bisa lihat-lihat saat diam).
        if (forward || back) {
            float turn = (float) (mode == Mode.GROUND ? cfg("turn-speed", 8) : cfg("fly-turn-speed", 5));
            float diff = ((p.getLocation().getYaw() - pet.yaw) % 360 + 540) % 360 - 180;
            pet.yaw += Math.max(-turn, Math.min(turn, diff));
            float tiltDiff = p.getLocation().getPitch() - pet.pitch;
            pet.pitch += Math.max(-turn, Math.min(turn, tiltDiff));
        }
        // Akselerasi dan rem.
        double target = forward || back ? speed : 0;
        double accel = mode == Mode.GROUND ? cfg("acceleration", 0.04) : cfg("fly-acceleration", 0.03);
        pet.speed += Math.max(-accel, Math.min(accel, target - pet.speed));

        // Terbang dan menyelam mengikuti arah pandang, jalan hanya mendatar.
        boolean free3d = mode == Mode.AIR || (mode == Mode.WATER && pet.canSwim);
        Location facing = from.clone();
        facing.setYaw(pet.yaw);
        facing.setPitch(free3d ? pet.pitch : 0);
        Vector step = facing.getDirection().multiply(pet.speed);

        if (free3d) {
            pet.fall = 0;
            double vertical = cfg("descend-speed", 0.35);
            if (mode == Mode.WATER) {
                vertical = cfg("swim-speed", 0.15);
            }
            if (up) {
                step.setY(vertical);
            }
            if (down) {
                step.setY(-vertical);
            }
        } else if (mode == Mode.WATER) {
            // Tidak bisa renang: hanya mengapung ke permukaan.
            pet.fall = 0;
            if (water(from.clone().add(0, 0.6, 0))) {
                step.setY(0.1);
            }
        } else if (up && onLand(from)) {
            pet.fall = cfg("jump-power", 0.5);
            step.setY(pet.fall);
        } else if (!onLand(from) || pet.fall > 0) {
            pet.fall = Math.max(pet.fall - 0.08, -1.0);
            step.setY(pet.fall);
        } else {
            pet.fall = 0;
        }

        // Gerakkan per sumbu supaya meluncur di dinding, bukan menembus.
        Location to = from.clone();
        boolean blocked = false;
        if (free(to.clone().add(step.getX(), 0, 0))) {
            to.add(step.getX(), 0, 0);
        } else {
            blocked = true;
        }
        if (free(to.clone().add(0, 0, step.getZ()))) {
            to.add(0, 0, step.getZ());
        } else {
            blocked = true;
        }
        // Naik otomatis satu blok saat jalan.
        if (blocked && mode == Mode.GROUND && onLand(from)
                && free(from.clone().add(step.getX(), 1.0, step.getZ()))) {
            to = from.clone().add(step.getX(), 1.0, step.getZ());
        }
        if (free(to.clone().add(0, step.getY(), 0))) {
            to.add(0, step.getY(), 0);
        } else {
            if (step.getY() < 0) {
                to.setY(Math.floor(to.getY()));   // menempel di tanah
            }
            pet.fall = 0;
        }

        to.setYaw(pet.yaw);
        // Badan miring mengikuti kamera saat terbang atau menyelam, datar saat di tanah.
        float tilt = free3d && !onGround(to) ? pet.pitch : 0;
        to.setPitch(plugin.getConfig().getBoolean("invert-pitch", true) ? -tilt : tilt);
        pet.body.teleport(to, TeleportFlag.EntityState.RETAIN_PASSENGERS);
        if (pet.mount != pet.body) {
            pet.mount.teleport(to.clone().add(0, pet.rideHeight, 0), TeleportFlag.EntityState.RETAIN_PASSENGERS);
        }
        pet.seat.teleport(seatLocation(to).add(0, pet.rideHeight, 0), TeleportFlag.EntityState.RETAIN_PASSENGERS);
        animate(pet, mode, forward || back, sprint);
        p.sendActionBar(net.kyori.adventure.text.Component.text(hint(pet, mode)));
    }

    private static String hint(Pet pet, Mode mode) {
        return switch (mode) {
            case GROUND -> pet.canFly ? "W: jalan | Spasi: terbang | Shift: simpan pet"
                    : "W: jalan | Spasi: lompat | Shift: simpan pet";
            case WATER -> pet.canSwim ? "W: renang | Spasi: naik | Shift: menyelam" : "W: mengapung";
            case AIR -> "W: terbang | Spasi: naik | Shift: turun";
        };
    }

    /** Pilih animasi sesuai gerakan, hanya diganti saat keadaannya berubah. */
    private void animate(Pet pet, Mode mode, boolean moving, boolean sprint) {
        if (pet.tracker == null) {
            return;
        }
        String state = switch (mode) {
            case GROUND -> !moving ? "idle" : sprint ? "run" : "walk";
            case WATER -> !pet.canSwim ? (moving ? "walk" : "idle") : moving ? "swim" : "swim_idle";
            case AIR -> !moving ? "hover" : sprint ? "dash" : "fly";
        };
        if (state.equals(pet.state)) {
            return;
        }
        pet.state = state;
        String next = null;
        // Urutan di config = prioritas; dipakai nama pertama yang ada di model.
        for (String name : plugin.getConfig().getStringList("animations." + state)) {
            if (name.equals(pet.playing) || plugin.models().play(pet.tracker, name)) {
                next = name;
                break;
            }
        }
        if (pet.playing != null && !pet.playing.equals(next)) {
            plugin.models().stop(pet.tracker, pet.playing);
        }
        pet.playing = next;
    }

    private boolean free(Location l) {
        return l.getBlock().isPassable() && l.clone().add(0, 1.5, 0).getBlock().isPassable();
    }

    /** Menghilangkan pet dan mengembalikan peluit. */
    void end(Player p) {
        Pet pet = pets.remove(p.getUniqueId());
        if (pet == null) {
            return;
        }
        if (!onGround(pet.body.getLocation()) && !p.isDead()) {
            p.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING, 200, 0));
        }
        for (Entity rider : new ArrayList<>(pet.seat.getPassengers())) {
            if (rider instanceof Player other && !onGround(pet.body.getLocation())) {
                other.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING, 200, 0));
            }
        }
        pet.seat.remove();
        pet.mount.remove();
        pet.body.remove();
        restoreWhistle(p);
    }

    /** Kembalikan peluit kalau sedang "dipakai" pet (juga setelah mati atau crash). */
    void restoreWhistle(Player p) {
        boolean out = p.getPersistentDataContainer().has(plugin.outKey(), PersistentDataType.BYTE);
        // Bersihkan bulu "Kendali Pet" dari versi lama.
        ItemStack[] items = p.getInventory().getContents();
        for (int i = 0; i < items.length; i++) {
            if (plugin.is(items[i], "reins")) {
                p.getInventory().setItem(i, null);
                out = true;
            }
        }
        if (!out || p.isDead()) {
            return;
        }
        p.getPersistentDataContainer().remove(plugin.outKey());
        p.getInventory().addItem(plugin.whistle()).values()
                .forEach(left -> p.getWorld().dropItemNaturally(p.getLocation(), left));
    }

    void endAll() {
        for (UUID id : new ArrayList<>(pets.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                end(p);
            }
        }
    }
}
