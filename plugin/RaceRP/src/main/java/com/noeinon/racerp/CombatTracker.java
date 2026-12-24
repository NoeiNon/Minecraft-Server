package com.noeinon.racerp;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Mencatat kapan pemain terakhir terkena hit dan terakhir terlibat combat. */
public final class CombatTracker {

    private final Map<UUID, Long> lastCombat = new HashMap<>();
    private final Map<UUID, Long> lastHit = new HashMap<>();
    private long combatMs = 10_000L;
    private long hitMs = 10_000L;

    public void configure(double combatSeconds, double hitSeconds) {
        this.combatMs = (long) (combatSeconds * 1000.0);
        this.hitMs = (long) (hitSeconds * 1000.0);
    }

    /** Pemain dipukul: dihitung sebagai terkena hit sekaligus combat. */
    public void markHit(UUID id) {
        long now = System.currentTimeMillis();
        lastHit.put(id, now);
        lastCombat.put(id, now);
    }

    /** Pemain memukul makhluk lain: hanya combat. */
    public void markCombat(UUID id) {
        lastCombat.put(id, System.currentTimeMillis());
    }

    public boolean inCombat(UUID id) {
        return within(lastCombat, id, combatMs);
    }

    public boolean recentlyHit(UUID id) {
        return within(lastHit, id, hitMs);
    }

    public void clear(UUID id) {
        lastCombat.remove(id);
        lastHit.remove(id);
    }

    private static boolean within(Map<UUID, Long> map, UUID id, long ms) {
        Long t = map.get(id);
        return t != null && System.currentTimeMillis() - t < ms;
    }
}
