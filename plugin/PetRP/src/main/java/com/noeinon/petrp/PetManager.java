package com.noeinon.petrp;

import io.papermc.paper.entity.TeleportFlag;
import org.bukkit.Bukkit;
import org.bukkit.Input;
import org.bukkit.Location;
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
        boolean sneakHeld;
        boolean ending;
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
            if (pet.body.equals(e) || pet.seat.equals(e)) {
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
        if (model && plugin.models().attach(pet.body, chosen)) {
            pet.body.setInvisible(true);
        } else if (model) {
            p.sendMessage("Model gagal dimuat, cek console.");
        }
        pet.sneakHeld = p.getCurrentInput().isSneak();
        pets.put(p.getUniqueId(), pet);
        p.getInventory().setItemInMainHand(null);   // peluit hilang selama pet keluar
        p.getPersistentDataContainer().set(plugin.outKey(), PersistentDataType.BYTE, (byte) 1);
        pet.body.addPassenger(p);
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
            if (!pet.body.getPassengers().contains(p)) {
                end(p);
                continue;
            }
            move(p, pet);
        }
    }

    private void move(Player p, Pet pet) {
        Input in = p.getCurrentInput();
        Location from = pet.body.getLocation();
        float yaw = p.getLocation().getYaw();
        float pitch = p.getLocation().getPitch();
        Vector look = p.getLocation().getDirection();
        Vector step = new Vector();
        boolean pressed = in.isSneak() && !pet.sneakHeld;
        pet.sneakHeld = in.isSneak();
        if (pressed && !pet.ending && nearGround(from, 1.0)) {
            dismiss(p, pet);
        }
        if (!pet.ending) {
            if (in.isForward()) {
                step = look.multiply(plugin.getConfig().getDouble(in.isSprint() ? "sprint-speed" : "speed", 0.6));
            } else if (in.isBackward()) {
                step = look.multiply(-plugin.getConfig().getDouble("back-speed", 0.2));
            }
            if (in.isJump()) {
                step.setY(plugin.getConfig().getDouble("descend-speed", 0.35));
            }
            if (in.isSneak()) {
                step.setY(-plugin.getConfig().getDouble("descend-speed", 0.35));
            }
        }
        // Gerakkan per sumbu supaya meluncur di dinding, bukan menembus.
        Location to = from.clone();
        if (free(to.clone().add(step.getX(), 0, 0))) {
            to.add(step.getX(), 0, 0);
        }
        if (free(to.clone().add(0, 0, step.getZ()))) {
            to.add(0, 0, step.getZ());
        }
        if (free(to.clone().add(0, step.getY(), 0))) {
            to.add(0, step.getY(), 0);
        } else if (step.getY() < 0) {
            to.setY(Math.floor(to.getY()));   // menempel di tanah
        }
        to.setYaw(yaw);
        // Badan miring mengikuti kamera saat terbang, datar saat di tanah.
        float tilt = onGround(to) ? 0 : pitch;
        to.setPitch(plugin.getConfig().getBoolean("invert-pitch", true) ? -tilt : tilt);
        pet.body.teleport(to, TeleportFlag.EntityState.RETAIN_PASSENGERS);
        pet.seat.teleport(seatLocation(to), TeleportFlag.EntityState.RETAIN_PASSENGERS);
        p.sendActionBar(net.kyori.adventure.text.Component.text(nearGround(to, 1.0)
                ? "Tekan Shift: simpan pet | W / Spasi: terbang"
                : "W: terbang | Spasi: naik | Shift: turun"));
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
