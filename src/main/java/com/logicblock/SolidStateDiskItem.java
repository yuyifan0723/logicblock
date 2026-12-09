package com.logicblock;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import org.jetbrains.annotations.Nullable;

/**
 * A solid state disk. The item carries the identity of its image file, the flash grade, the
 * erase budget that has been used and the per-page damage table, so the data itself lives on
 * disk instead of in the item or on the heap.
 */
public class SolidStateDiskItem extends Item {
    public static final String KEY_ID = "DiskId";
    public static final String KEY_GRADE = "Grade";
    public static final String KEY_SIZE = "SizeBytes";
    public static final String KEY_WRITES = "Writes";
    public static final String KEY_FORMATTED = "Formatted";
    public static final String KEY_DAMAGE = "Damage";
    public static final String KEY_DEAD = "Dead";

    public SolidStateDiskItem(Properties properties) {
        super(properties);
    }

    public static ItemStack create(FlashGrade grade, int sizeBytes) {
        ItemStack stack = new ItemStack(LogicBlockMod.SOLID_STATE_DISK.get());
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            tag.putUUID(KEY_ID, UUID.randomUUID());
            tag.putString(KEY_GRADE, grade.serializedName);
            tag.putInt(KEY_SIZE, sizeBytes);
            tag.putLong(KEY_WRITES, 0L);
            tag.putBoolean(KEY_FORMATTED, false);
            tag.put(KEY_DAMAGE, new ListTag());
        });
        return stack;
    }

    private static CompoundTag tag(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data == null ? new CompoundTag() : data.copyTag();
    }

    public static UUID getId(ItemStack stack) {
        CompoundTag tag = tag(stack);
        return tag.hasUUID(KEY_ID) ? tag.getUUID(KEY_ID) : null;
    }

    public static FlashGrade getGrade(ItemStack stack) {
        return FlashGrade.bySerializedName(tag(stack).getString(KEY_GRADE));
    }

    public static int getSizeBytes(ItemStack stack) {
        int size = tag(stack).getInt(KEY_SIZE);
        return size > 0 ? size : StorageSettings.diskSizeMb() * 1024 * 1024;
    }

    public static long getWrites(ItemStack stack) {
        return tag(stack).getLong(KEY_WRITES);
    }

    public static boolean isFormatted(ItemStack stack) {
        return tag(stack).getBoolean(KEY_FORMATTED);
    }

    public static boolean isDead(ItemStack stack) {
        return tag(stack).getBoolean(KEY_DEAD);
    }

    /** Test and repair hook: force one page's damage level. */
    static void debugSetDamage(ItemStack stack, int page, int level) {
        Map<Integer, Integer> damage = damageMap(stack);
        damage.put(page, level);
        storeDamage(stack, damage);
    }

    public static Map<Integer, Integer> damageMap(ItemStack stack) {
        Map<Integer, Integer> damage = new LinkedHashMap<>();
        for (Tag entry : tag(stack).getList(KEY_DAMAGE, Tag.TAG_INT_ARRAY)) {
            int[] pair = ((net.minecraft.nbt.IntArrayTag) entry).getAsIntArray();
            if (pair.length >= 2) {
                damage.put(pair[0], pair[1]);
            }
        }
        return damage;
    }

    private static void storeDamage(ItemStack stack, Map<Integer, Integer> damage) {
        ListTag list = new ListTag();
        for (Map.Entry<Integer, Integer> entry : damage.entrySet()) {
            list.add(new net.minecraft.nbt.IntArrayTag(new int[] {entry.getKey(), entry.getValue()}));
        }
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.put(KEY_DAMAGE, list));
    }

    public static DiskStore store(ItemStack stack) throws IOException {
        UUID id = getId(stack);
        if (id == null) {
            throw new IOException("disk item has no identity");
        }
        return DiskStore.open(id, getSizeBytes(stack));
    }

    public static void format(ItemStack stack) throws IOException {
        try (DiskStore disk = store(stack)) {
            disk.format();
        }
        CustomData.update(DataComponents.CUSTOM_DATA, stack, t -> t.putBoolean(KEY_FORMATTED, true));
    }

    /** Writes a page and applies the endurance model; returns the damage level of that page. */
    public static int writePage(ItemStack stack, int page, byte[] data, Random random) throws IOException {
        try (DiskStore disk = store(stack)) {
            disk.writePage(page, data);
        }
        return registerWrite(stack, random);
    }

    public static int registerWrite(ItemStack stack) {
        return registerWrite(stack, new Random());
    }

    /**
     * Charges the disk one erase and lets the wear model roll for a new bad page. Every write
     * path goes through here so a disk cannot be written without paying for it.
     */
    public static int registerWrite(ItemStack stack, Random random) {
        Random dice = random == null ? new Random() : random;
        CompoundTag current = tag(stack);
        long writes = current.getLong(KEY_WRITES) + 1;
        Map<Integer, Integer> damage = damageMap(stack);
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putLong(KEY_WRITES, writes));
        int page = 0;
        if (DiskWear.shouldDamagePage(writes, getGrade(stack).enduranceWrites, dice)) {
            page = dice.nextInt(Math.max(1, diskPages(stack)));
            damage.put(page, DiskWear.nextDamage(damage.getOrDefault(page, 0)));
            storeDamage(stack, damage);
        }
        return damage.getOrDefault(page, 0);
    }

    /**
     * Reports the disk to its owner: a dead one is remembered in the item so an advancement can
     * see it, and the operator gets the trophy for having run one into the ground.
     */
    public static void notifyDiskState(@Nullable net.minecraft.world.level.Level level,
            @Nullable net.minecraft.world.entity.player.Player player, ItemStack stack) {
        if (!isFullyDamaged(stack)) {
            return;
        }
        if (!tag(stack).getBoolean(KEY_DEAD)) {
            CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putBoolean(KEY_DEAD, true));
            if (player != null) {
                LogicBlockMod.STORAGE_EVENT.get().fire(player, StorageEventTrigger.BREAK_DISK);
            }
        }
    }

    public static byte[] readPage(ItemStack stack, int page, Random random) throws IOException {
        try (DiskStore disk = store(stack)) {
            return disk.readPageDamaged(page, damageMap(stack), random);
        }
    }

    public static int diskPages(ItemStack stack) {
        return Math.max(1, getSizeBytes(stack) / DiskStore.PAGE_SIZE);
    }

    public static boolean isFullyDamaged(ItemStack stack) {
        Map<Integer, Integer> damage = damageMap(stack);
        if (damage.isEmpty()) {
            return false;
        }
        for (int page = 0; page < diskPages(stack); page++) {
            if (damage.getOrDefault(page, 0) < DiskWear.MAX_PAGE_DAMAGE) {
                return false;
            }
        }
        return true;
    }

    @Override
    public Component getName(ItemStack stack) {
        return Component.translatable("item.logicblock.solid_state_disk",
                getGrade(stack).serializedName.toUpperCase(), getSizeBytes(stack) / (1024 * 1024));
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable(isFormatted(stack)
                        ? "tooltip.logicblock.disk_formatted" : "tooltip.logicblock.disk_unformatted",
                getWrites(stack))
                .withStyle(ChatFormatting.GRAY));
        int damaged = damageMap(stack).size();
        if (damaged > 0) {
            tooltip.add(Component.translatable("tooltip.logicblock.disk_damaged", damaged)
                    .withStyle(ChatFormatting.RED));
        }
    }
}
