package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.random.ModRandom;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.human.HumanNpc;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.interaction.ItemContact;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.event.EventHooks;

/**
 * Sustainable grazing (project design). Eating a plant never deletes it for good: it falls back one growth stage and
 * grows again on game time (so {@code /tick rate} and {@code /tick sprint} move it like everything else).
 * <ul>
 * <li>tall grass / large fern: back to short grass / fern, returns to tall after {@link #TALL_DELAY};</li>
 * <li>short grass / fern: back to bare turf, returns after {@link #SHORT_DELAY};</li>
 * <li>seagrass (the aquatic body's plant, {@link Diet}): back to plain water, returns after {@link #SHORT_DELAY};</li>
 * <li>crop: back one stage, then ripens again with vanilla random ticks (no ledger needed);</li>
 * <li>sweet berry bush: already left at age 1 by the berry foragers.</li>
 * </ul>
 * Vanilla never regrows short grass on its own (only bonemeal and world generation place it), which is why the old
 * "eat = delete the block" rule was a permanent loss. The return ledger lives in per-dimension saved data.
 */
public final class Grazing {
    /** Game ticks until bare turf grows a tuft again (plus up to half again at random): 0.5 to 0.75 day. */
    public static final int SHORT_DELAY = 12000;
    /** Game ticks until a grazed tall plant is tall again (plus up to half again at random): 1 to 1.5 days. */
    public static final int TALL_DELAY = 24000;
    private static final int SCAN = 100, MAX_ENTRIES = 4096;
    private enum Kind { SHORT_GRASS, FERN, TALL_GRASS, LARGE_FERN, SEAGRASS, TALL_SEAGRASS, LILY_PAD }

    /** True for a plant a yukkuri may graze. A double plant counts only through its lower half. */
    public static boolean edible(BlockState state) {
        if (state.is(Blocks.SHORT_GRASS) || state.is(Blocks.FERN)) return true;
        return (state.is(Blocks.TALL_GRASS) || state.is(Blocks.LARGE_FERN)) && state.getValue(DoublePlantBlock.HALF) == DoubleBlockHalf.LOWER;
    }
    /** The ration one grazed plant gives. */
    public static ItemStack yield(BlockState state) { return edible(state) ? new ItemStack(Items.SHORT_GRASS) : ItemStack.EMPTY; }

    /** Moves the plant at {@code pos} back one stage and queues its regrowth; false (nothing changed) when it is not grazable. */
    public static boolean graze(ServerLevel level, BlockPos pos) {
        var state = level.getBlockState(pos);
        if (!edible(state)) return false;
        var ledger = Ledger.get(level);
        if (state.is(Blocks.TALL_GRASS) || state.is(Blocks.LARGE_FERN)) {
            boolean grass = state.is(Blocks.TALL_GRASS);
            if (level.getBlockState(pos.above()).is(state.getBlock())) level.setBlock(pos.above(), Blocks.AIR.defaultBlockState(), 3);
            if (!level.setBlock(pos, (grass ? Blocks.SHORT_GRASS : Blocks.FERN).defaultBlockState(), 3)) return false;
            ledger.add(pos, level.getGameTime() + TALL_DELAY + ModRandom.world(level).nextInt(TALL_DELAY / 2), grass ? Kind.TALL_GRASS : Kind.LARGE_FERN);
        } else {
            boolean grass = state.is(Blocks.SHORT_GRASS);
            if (!level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3)) return false;
            ledger.add(pos, level.getGameTime() + SHORT_DELAY + ModRandom.world(level).nextInt(SHORT_DELAY / 2), grass ? Kind.SHORT_GRASS : Kind.FERN);
        }
        return true;
    }

    /** Takes one surface water plant (downgrading tall seagrass to short seagrass like land grass) and queues its regrowth. */
    static boolean pickWaterPlant(ServerLevel level, BlockPos pos) {
        var state = level.getBlockState(pos);
        if (state.is(Blocks.LILY_PAD)) {
            if (!level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3)) return false;
            Ledger.get(level).add(pos, level.getGameTime() + SHORT_DELAY + ModRandom.world(level).nextInt(SHORT_DELAY / 2), Kind.LILY_PAD);
            return true;
        }
        if (state.is(Blocks.TALL_SEAGRASS)) {
            var lower = state.getValue(DoublePlantBlock.HALF) == DoubleBlockHalf.UPPER ? pos.below() : pos;
            if (!level.getBlockState(lower).is(Blocks.TALL_SEAGRASS) || !level.getBlockState(lower.above()).is(Blocks.TALL_SEAGRASS)) return false;
            if (!level.setBlock(lower.above(), Blocks.WATER.defaultBlockState(), 3)) return false;
            if (!level.setBlock(lower, Blocks.SEAGRASS.defaultBlockState(), 3)) return false;
            Ledger.get(level).add(lower, level.getGameTime() + TALL_DELAY + ModRandom.world(level).nextInt(TALL_DELAY / 2), Kind.TALL_SEAGRASS);
            return true;
        }
        if (!state.is(Blocks.SEAGRASS) || !level.setBlock(pos, Blocks.WATER.defaultBlockState(), 3)) return false;
        Ledger.get(level).add(pos, level.getGameTime() + SHORT_DELAY + ModRandom.world(level).nextInt(SHORT_DELAY / 2), Kind.SEAGRASS);
        return true;
    }

    public static ItemStack cropFood(YukkuriEntity body, BlockState state) {
        if (!(state.getBlock() instanceof CropBlock crop) || crop.getAge(state) == 0) return ItemStack.EMPTY;
        var item = state.is(Blocks.WHEAT) ? Items.WHEAT : state.is(Blocks.CARROTS) ? Items.CARROT
                : state.is(Blocks.POTATOES) ? Items.POTATO : state.is(Blocks.BEETROOTS) ? Items.BEETROOT : null;
        if (item == null) return ItemStack.EMPTY;
        var serving = new ItemStack(item);
        return body.life().acceptsFood(serving) ? serving : ItemStack.EMPTY;
    }

    public static boolean cropAt(YukkuriEntity body, BlockPos pos) {
        var level = body.level();
        return level.hasChunkAt(pos) && level.getBlockState(pos.below()).is(Blocks.FARMLAND)
                && !body.life().avoidsField(pos) && !cropFood(body, level.getBlockState(pos)).isEmpty();
    }

    public static boolean streetForager(YukkuriEntity body) {
        return FoundShelter.streetUser(body);
    }

    /** Free street foragers use the same crop and bite as home claimants. No POI is needed for a real cultivated plot. */
    public static BlockPos nearbyCrop(YukkuriEntity body, int reach) {
        var here = body.blockPosition();
        var crops = new ArrayList<BlockPos>();
        int radius = Math.min(reach, 6);
        for (var at : BlockPos.betweenClosed(here.offset(-radius, -1, -radius), here.offset(radius, 1, radius)))
            if (cropAt(body, at)) crops.add(at.immutable());
        return crops.stream().sorted(Comparator.comparingDouble(at -> body.distanceToSqr(Vec3.atBottomCenterOf(at))))
                .limit(4).filter(at -> reachesCrop(body, at) || body.life().reachable(at, false)).findFirst().orElse(null);
    }

    public static boolean reachesCrop(YukkuriEntity body, BlockPos pos) {
        var target = Vec3.atBottomCenterOf(pos).add(0, .25, 0);
        return body.onGround() && body.distanceToSqr(target) <= 1.5 && ItemContact.clear(body, body.getEyePosition(), target)
                && SurfaceApproach.supportedGround(body, body.position());
    }

    public static boolean biteCrop(YukkuriEntity body, BlockPos pos) {
        var level = (ServerLevel) body.level();
        if (!body.status().identity().free() || !cropAt(body, pos) || !reachesCrop(body, pos)
                || !EventHooks.canEntityGrief(level, body)) return false;
        var state = level.getBlockState(pos);
        var crop = (CropBlock) state.getBlock();
        int age = crop.getAge(state);
        if (!body.life().beginCropMeal(cropFood(body, state),
                () -> level.getBlockState(pos) == state && level.setBlock(pos, crop.getStateForAge(age - 1), Block.UPDATE_ALL))) return false;
        GameplayLog.event(body, "forage", "crop bite source={} age={}->{} count=1 holder=mouth", pos.toShortString(), age, age - 1);
        if (!body.settlement().settlementMember()) HumanNpc.witnessedCropTheft(body, pos);
        return true;
    }

    /** Pending regrowths in this level (for tests and observation). */
    public static int pending(ServerLevel level) { return Ledger.get(level).entries.size(); }
    /**
     * Playground field clear only (command/PlaygroundTools): the rebuilt terrain already has its plants back, so pending regrowth
     * inside {@code box} is dropped instead of later sprouting into ground the scene expects bare.
     */
    public static void forget(ServerLevel level, AABB box) {
        var ledger = Ledger.get(level);
        if (ledger.entries.removeIf(entry -> inside(box, entry.pos))) {
            ledger.byDue.removeIf(entry -> inside(box, entry.pos));
            ledger.setDirty();
        }
    }
    private static boolean inside(AABB box, long packed) {
        var pos = BlockPos.of(packed);
        return box.contains(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5);
    }

    public static void tick(ServerTickEvent.Post event) {
        for (ServerLevel level : event.getServer().getAllLevels()) {
            if (level.getGameTime() % SCAN != 0) continue;
            var ledger = Ledger.get(level);
            if (ledger.entries.isEmpty()) continue;
            long now = level.getGameTime();
            List<Entry> due = new ArrayList<>();
            while (!ledger.byDue.isEmpty() && ledger.byDue.peek().due <= now) due.add(ledger.byDue.poll());
            // Apply simultaneous due work in the original insertion order (including short/tall stages at one cell).
            due.sort(Comparator.comparingLong(Entry::order));
            for (var entry : due) {
                BlockPos pos = BlockPos.of(entry.pos);
                if (!level.isLoaded(pos)) {
                    ledger.byDue.add(entry); // wait until the chunk is there again, without blocking other due work
                    continue;
                }
                if (entry.kind == Kind.LILY_PAD && !level.getEntities((Entity) null,
                        new AABB(pos.getX(), pos.getY() - 0.5, pos.getZ(), pos.getX() + 1, pos.getY() + 0.5, pos.getZ() + 1),
                        e -> e instanceof LivingEntity || e.isPickable()).isEmpty()) {
                    ledger.entries.remove(entry);
                    ledger.add(pos, now + SHORT_DELAY / 4, entry.kind);
                    continue;
                }
                regrow(level, pos, entry.kind);
                ledger.entries.remove(entry);
            }
            if (!due.isEmpty()) ledger.setDirty();
        }
    }
    private static void regrow(ServerLevel level, BlockPos pos, Kind kind) {
        var here = level.getBlockState(pos);
        switch (kind) {
            case SHORT_GRASS, FERN -> {
                Block block = kind == Kind.SHORT_GRASS ? Blocks.SHORT_GRASS : Blocks.FERN;
                if (here.isAir() && level.getBlockState(pos.below()).is(BlockTags.DIRT) && block.defaultBlockState().canSurvive(level, pos))
                    level.setBlock(pos, block.defaultBlockState(), 2);
            }
            case SEAGRASS -> {
                if (here.is(Blocks.WATER) && here.getFluidState().isSource() && Blocks.SEAGRASS.defaultBlockState().canSurvive(level, pos))
                    level.setBlock(pos, Blocks.SEAGRASS.defaultBlockState(), 2);
            }
            case LILY_PAD -> {
                var below = level.getFluidState(pos.below());
                if (here.isAir() && below.is(FluidTags.WATER) && below.isSource() && Blocks.LILY_PAD.defaultBlockState().canSurvive(level, pos))
                    level.setBlock(pos, Blocks.LILY_PAD.defaultBlockState(), 2);
            }
            case TALL_SEAGRASS -> {
                var above = level.getBlockState(pos.above());
                if (here.is(Blocks.SEAGRASS) && above.is(Blocks.WATER) && above.getFluidState().isSource()
                        && pos.getY() + 1 < level.getMaxBuildHeight()) {
                    level.setBlock(pos, Blocks.TALL_SEAGRASS.defaultBlockState().setValue(DoublePlantBlock.HALF, DoubleBlockHalf.LOWER), 2);
                    level.setBlock(pos.above(), Blocks.TALL_SEAGRASS.defaultBlockState().setValue(DoublePlantBlock.HALF, DoubleBlockHalf.UPPER), 2);
                }
            }
            case TALL_GRASS, LARGE_FERN -> {
                Block small = kind == Kind.TALL_GRASS ? Blocks.SHORT_GRASS : Blocks.FERN;
                Block tall = kind == Kind.TALL_GRASS ? Blocks.TALL_GRASS : Blocks.LARGE_FERN;
                if (here.is(small) && level.getBlockState(pos.above()).isAir() && pos.getY() + 1 < level.getMaxBuildHeight())
                    DoublePlantBlock.placeAt(level, tall.defaultBlockState(), pos, 2);
            }
        }
    }

    private record Entry(long pos, long due, Kind kind, long order) {}

    /** Per-dimension regrowth ledger. */
    private static final class Ledger extends SavedData {
        // Insertion order retains the old capacity eviction and save order; only scheduling is ordered by due time.
        final Set<Entry> entries = new LinkedHashSet<>();
        final PriorityQueue<Entry> byDue = new PriorityQueue<>(Comparator.comparingLong(Entry::due).thenComparingLong(Entry::order));
        private long nextOrder;
        static Ledger get(ServerLevel level) {
            return level.getDataStorage().computeIfAbsent(new Factory<>(Ledger::new, Ledger::load), "mcyukkuri_regrowth");
        }
        void add(BlockPos pos, long due, Kind kind) {
            if (entries.size() >= MAX_ENTRIES) {
                var oldest = entries.iterator().next(); // the oldest simply stays as it is
                entries.remove(oldest); byDue.remove(oldest);
            }
            enqueue(pos.asLong(), due, kind); setDirty();
        }
        private void enqueue(long pos, long due, Kind kind) {
            var entry = new Entry(pos, due, kind, nextOrder++);
            entries.add(entry); byDue.add(entry);
        }
        @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            var list = new ListTag();
            for (var entry : entries) {
                var one = new CompoundTag();
                one.putLong("Pos", entry.pos); one.putLong("Due", entry.due); one.putByte("Kind", (byte) entry.kind.ordinal());
                list.add(one);
            }
            tag.put("Entries", list); return tag;
        }
        static Ledger load(CompoundTag tag, HolderLookup.Provider registries) {
            var ledger = new Ledger();
            for (Tag raw : tag.getList("Entries", Tag.TAG_COMPOUND)) {
                var one = (CompoundTag) raw; int kind = one.getByte("Kind");
                if (kind >= 0 && kind < Kind.values().length) ledger.enqueue(one.getLong("Pos"), one.getLong("Due"), Kind.values()[kind]);
            }
            return ledger;
        }
    }
    private Grazing() {}
}
