package io.github.longshou.mcyukkuri.body;

import io.github.longshou.mcyukkuri.entity.RemainsEntity;
import io.github.longshou.mcyukkuri.family.RemainsStem;
import io.github.longshou.mcyukkuri.registry.ModItems;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/**
 * The one mutable food balance carried by a dead body, whether it lies in the
 * world or is being carried as an item.  It never creates a loose filling
 * stack: callers retain the returned bite until it is swallowed or processed.
 */
public final class CorpseFood {
    public static final String REMAINING = "FoodRemaining";
    public static final String CAPACITY = "FoodCapacity";
    /** Food in the left half of remains that lie in two halves (see {@link HalfFood}); absent for whole remains. */
    public static final String LEFT = "FoodLeft";

    private CorpseFood() {}

    /** Remaining edible portions. */
    public static float remaining(CompoundTag remains) {
        return finitePortions(remains.getFloat(REMAINING));
    }

    /** Immutable body-size reference used only for visual fullness. It never restores old remains. */
    public static float capacity(CompoundTag remains) {
        if (remains.contains(CAPACITY)) return finitePortions(remains.getFloat(CAPACITY));
        return remaining(remains);
    }

    /**
     * Whether anyone may still eat from these remains: something is left, they have not rotted through and the water has not dissolved
     * them (user ruling 2026-12-03: remains rotten past a point are eaten by nobody). Ordinary yukkuri also take the foul stale body
     * (see {@link #bite}); the predators' stricter rule (fresh, not foul) lives in their own choice.
     */
    public static boolean edible(CompoundTag remains) {
        return edible(remaining(remains), RemainsRot.stage(remains), RemainsWater.stage(remains));
    }
    /** The same rule on plain values (unit-tested without Minecraft). */
    static boolean edible(float remaining, int rotStage, int waterStage) {
        return remaining > 0 && rotStage < RemainsRot.ROTTEN && waterStage < RemainsWater.DISSOLVING;
    }

    /** Atomically removes up to {@code requested} portions from world remains (from the fuller half when they lie in two halves). */
    public static BodyFood.Bite take(RemainsEntity remains, float requested) { return take(remains, requested, null); }

    /** The same from one half only: never more than that half holds, the far half is not touched (null side: as {@link #take(RemainsEntity, float)}). */
    public static BodyFood.Bite take(RemainsEntity remains, float requested, HalfFood.Side side) {
        if (remains == null || remains.level().isClientSide || !edible(remains.data())) return BodyFood.Bite.EMPTY;
        ItemStack stack = remains.remains();
        BodyFood.Bite bite = take(stack, requested, side);
        if (bite.isEmpty()) return bite;
        remains.setRemains(stack);
        return bite.from(remains.getUUID(), bite.side());
    }

    /**
     * Puts a bite taken from these world remains back into them (an interrupted or refused mouthful).
     * False when it is not this remains' bite, the remains are gone, or the water has already taken the filling.
     */
    public static boolean give(RemainsEntity remains, BodyFood.Bite bite) {
        if (remains == null || remains.isRemoved() || remains.level().isClientSide || bite == null || bite.isEmpty()
                || !remains.getUUID().equals(bite.source()) || RemainsWater.stage(remains.data()) >= RemainsWater.DISSOLVING) return false;
        ItemStack stack = remains.remains();
        float portions = bite.portions();
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            if (split(tag)) {
                write(tag, HalfFood.give(remaining(tag), left(tag), capacity(tag), portions, bite.side()));
                return;
            }
            float now = remaining(tag) + portions;
            tag.putFloat(CAPACITY, Math.max(capacity(tag), now));
            tag.putFloat(REMAINING, now);
        });
        remains.setRemains(stack);
        return true;
    }

    /** Atomically removes up to {@code requested} portions from carried remains (from the fuller half when they lie in two halves). */
    public static BodyFood.Bite take(ItemStack remains, float requested) { return take(remains, requested, null); }

    private static BodyFood.Bite take(ItemStack remains, float requested, HalfFood.Side side) {
        if (!isRemains(remains) || !Float.isFinite(requested) || requested <= 0) return BodyFood.Bite.EMPTY;
        CompoundTag data = data(remains);
        if (!edible(data)) return BodyFood.Bite.EMPTY;
        float portions;
        HalfFood.Side from = null;
        HalfFood.Balance after = null;
        if (split(data)) {
            var took = HalfFood.take(remaining(data), left(data), Math.max(capacity(data), remaining(data)), requested, side);
            portions = took.portions();
            from = took.side();
            after = took.after();
        } else portions = Math.min(remaining(data), requested);
        if (portions <= 0) return BodyFood.Bite.EMPTY;
        BodyFood.Bite bite = bite(data, portions);
        var balance = after;
        CustomData.update(DataComponents.CUSTOM_DATA, remains, tag -> {
            float current = remaining(tag);
            if (balance != null) write(tag, balance);
            else {
                tag.putFloat(CAPACITY, Math.max(capacity(tag), current));
                tag.putFloat(REMAINING, Math.max(0, current - portions));
            }
            if (current <= portions) tag.remove(RemainsStem.KEY);
        });
        return bite.from(null, from);
    }

    /** Whether these remains lie in two halves (an offered body, entity/RemainsEntity.snapshot): the left half's food is stored beside the total. */
    public static boolean split(CompoundTag remains) { return remains.contains(LEFT); }

    /** Food in the left half; the right is the rest of {@link #remaining}. Meaningful only when {@link #split}. */
    public static float left(CompoundTag remains) {
        return Math.min(finitePortions(remains.getFloat(LEFT)), remaining(remains));
    }

    /** Food in one half (the whole body's food when the remains are not split). */
    public static float half(CompoundTag remains, HalfFood.Side side) {
        if (!split(remains)) return remaining(remains);
        return side == HalfFood.Side.LEFT ? left(remains) : HalfFood.right(remaining(remains), left(remains));
    }

    /** Starts the two-half balance: {@code total} portions, half in each. */
    public static void divide(CompoundTag remains, float total) {
        remains.putFloat(LEFT, total * .5f);
    }

    /** The water took the filling: nothing is left in either half. */
    public static void dissolve(CompoundTag remains) {
        if (split(remains)) write(remains, HalfFood.soak(capacity(remains)));
        else remains.putFloat(REMAINING, 0);
    }

    private static void write(CompoundTag tag, HalfFood.Balance balance) {
        tag.putFloat(CAPACITY, balance.capacity());
        tag.putFloat(REMAINING, balance.total());
        tag.putFloat(LEFT, balance.left());
    }

    private static boolean isRemains(ItemStack stack) { return !stack.isEmpty() && stack.is(ModItems.REMAINS.get()); }

    private static CompoundTag data(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
    }

    private static BodyFood.Bite bite(CompoundTag remains, float portions) {
        int stage = RemainsRot.stage(remains);
        boolean offered = RemainsRot.offered(remains);
        boolean foul = remains.getBoolean("FoodFoul");
        if (foul) return new BodyFood.Bite(portions, portions * 30, 90, "foul");
        if (stage == RemainsRot.STALE) return new BodyFood.Bite(portions, portions * 40, 60, "stale");
        float nutrition = offered ? 60 : 50;
        return new BodyFood.Bite(portions, portions * nutrition, offered ? 0 : 30, "fresh", freshSweetness(remains));
    }

    /** What an eater tastes biting fresh remains (0 for foul/stale, handled above): the dead body's own frozen sweetness (#137, tasted only here). */
    private static int freshSweetness(CompoundTag remains) { return BodyFood.tastedSweetness(false, remains.getInt("FoodSweetness")); }

    private static float finitePortions(float value) {
        return Float.isFinite(value) ? Math.max(0, Math.min(value, 64)) : 0;
    }
}
