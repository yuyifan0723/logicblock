package com.logicblock;

import java.util.Random;

/**
 * Wear and failure model for flash storage. Writes below the endurance budget are exact; past
 * it, every write has a small chance of damaging one page by one level, and the deeper the
 * damage the more bits of that page may read back wrong.
 */
public final class DiskWear {
    public static final double DAMAGE_CHANCE = 0.0005; // 0.05 % per write once worn out
    public static final int MAX_PAGE_DAMAGE = 8;

    private DiskWear() {
    }

    public static boolean shouldDamagePage(long writes, int endurance, Random random) {
        if (writes <= endurance) {
            return false;
        }
        return random.nextDouble() < DAMAGE_CHANCE;
    }

    public static int nextDamage(int current) {
        return Math.min(MAX_PAGE_DAMAGE, current + 1);
    }

    /**
     * Corrupts a stored byte according to the page damage level. Damage 0 returns the value
     * unchanged; deeper damage raises both the chance and the number of flipped bits.
     */
    public static int readWithDamage(int stored, int damage, Random random) {
        if (damage <= 0) {
            return stored & 0xFF;
        }
        double chance = Math.min(0.6, 0.05 * damage);
        if (random.nextDouble() >= chance) {
            return stored & 0xFF;
        }
        int value = stored & 0xFF;
        int bits = 1 + random.nextInt(Math.min(MAX_PAGE_DAMAGE, damage));
        for (int i = 0; i < bits; i++) {
            value ^= 1 << random.nextInt(8);
        }
        return value & 0xFF;
    }

    public static String describe(int damage) {
        return damage <= 0 ? "healthy" : "damaged level " + damage;
    }
}
