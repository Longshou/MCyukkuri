package io.github.longshou.mcyukkuri.plant;

import io.github.longshou.mcyukkuri.body.CorpseFood;
import io.github.longshou.mcyukkuri.entity.RemainsEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.items.ItemStackHandler;

/**
 * F: the press vat (carried by its south-west part). A body set inside waits 40 ticks, is pressed 160 ticks (stage 1, a cramming hurt every
 * 20 ticks, never lethal by design though a weak body may die) and then 40 ticks under the full plate (stage 2) before the last squeeze.
 * Death goes through the ordinary death flow; the remains it leaves inside the vat become bone meal, as many as the body's immutable
 * capacity (at least one), in a nine slot output a hopper pulls from below.
 */
public final class PressVatBlockEntity extends PlantBlockEntity implements PlantSink {
    public static final int WAIT = 40, PRESS = 160, PLATE = 40, HURT_EVERY = 20;
    private static final double WALL = 2 / 16.0, FLOOR = 2 / 16.0;
    private final ItemStackHandler output = new ItemStackHandler(9);
    private UUID occupant;
    private int ticks, stage, lost;
    private static final int LOST_TICKS = 200;

    public PressVatBlockEntity(BlockPos pos, BlockState state) { super(PlantWorld.PRESS_ENTITY.get(), pos, state); }

    public ItemStackHandler output() { return output; }

    /** The vat floor's top, world y. */
    public double floorY() { return getBlockPos().getY() + FLOOR; }

    /** The vat interior centre at floor level (the drop point), world coordinates. */
    public net.minecraft.world.phys.Vec3 centre() { return new net.minecraft.world.phys.Vec3(getBlockPos().getX() + 1.0, floorY(), getBlockPos().getZ()); }

    private AABB interior() {
        var at = getBlockPos();
        return new AABB(at.getX() + WALL, at.getY() + FLOOR, at.getZ() - 1 + WALL, at.getX() + 2 - WALL, at.getY() + 1.5, at.getZ() + 1 - WALL);
    }

    private boolean outputFull() {
        for (int i = 0; i < output.getSlots(); i++) if (output.getStackInSlot(i).getCount() < output.getStackInSlot(i).getMaxStackSize() || output.getStackInSlot(i).isEmpty()) return false;
        return true;
    }

    @Override public boolean free() { return stage == 0 && occupant == null && !outputFull(); }

    private void setStage(ServerLevel level, int value) {
        if (stage == value) return;
        stage = value;
        for (var part : PressVatBlock.Part.values()) {
            var pos = PressVatBlock.at(getBlockPos(), part);
            var state = level.getBlockState(pos);
            if (state.hasProperty(PressVatBlock.STAGE)) level.setBlock(pos, state.setValue(PressVatBlock.STAGE, value), 3);
        }
        GameplayLog.world(level, PlantKeys.LOG, "press stage={} cell={}", value, getBlockPos().toShortString());
    }

    @Override public void serverTick(ServerLevel level) {
        var box = interior();
        YukkuriEntity body = occupant == null ? null : level.getEntity(occupant) instanceof YukkuriEntity found && found.isAlive() ? found : null;
        if (occupant == null) {
            for (YukkuriEntity candidate : level.getEntitiesOfClass(YukkuriEntity.class, box, c -> c.isAlive() && !c.isPassenger()
                    && c.getY() <= box.minY + 1)) {
                body = candidate; occupant = candidate.getUUID(); ticks = 0;
                PlantHold.claim(candidate, "press");
                GameplayLog.event(candidate, PlantKeys.LOG, "press_start");
                setChanged();
                break;
            }
        }
        if (occupant != null && body == null) {
            // The occupant is gone from the world: its remains (if the press made them) are ours to take, else the cycle ends.
            harvest(level, box);
            return;
        }
        if (body == null) return;
        ticks++;
        if (ticks >= WAIT && stage == 0) setStage(level, 1);
        if (stage == 1 && ticks >= WAIT && (ticks - WAIT) % HURT_EVERY == 0) {
            body.hurt(level.damageSources().cramming(), Math.max(1f, .1f * body.getMaxHealth()));
        }
        if (ticks >= WAIT + PRESS && stage == 1) setStage(level, 2);
        if (stage == 2 && ticks >= WAIT + PRESS + PLATE) body.hurt(level.damageSources().cramming(), body.getHealth() + 1);
    }

    private void harvest(ServerLevel level, AABB box) {
        var remains = level.getEntitiesOfClass(RemainsEntity.class, box.inflate(.3, .5, .3), RemainsEntity::isAlive);
        if (remains.isEmpty()) {
            // A body that left the world without remains: wait a while for the death flow, then end the cycle.
            if (++lost > LOST_TICKS) reset(level, "occupant_gone");
            return;
        }
        for (var entity : remains) {
            ItemStack stack = entity.remains();
            // Bones do not depend on what was left to eat: the bone meal follows the size of the body (its immutable capacity), at least one.
            float portions = CorpseFood.capacity(stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag());
            int meal = Math.max(1, Math.round(portions));
            ItemStack left = new ItemStack(Items.BONE_MEAL, meal);
            for (int slot = 0; slot < output.getSlots() && !left.isEmpty(); slot++) left = output.insertItem(slot, left, false);
            GameplayLog.world(level, PlantKeys.LOG, "press_done portions={} bone_meal={} overflow={}", portions, meal, left.getCount());
            if (!left.isEmpty()) net.minecraft.world.Containers.dropItemStack(level, entity.getX(), entity.getY() + .5, entity.getZ(), left);
            entity.discard();
        }
        reset(level, "pressed");
    }

    @Override public void blockRemoved() {
        if (occupant != null && level instanceof ServerLevel server && server.getEntity(occupant) instanceof YukkuriEntity body)
            PlantHold.release(body, "press_removed");
        occupant = null; ticks = 0; lost = 0;
    }

    private void reset(ServerLevel level, String cause) {
        if (occupant != null && level.getEntity(occupant) instanceof YukkuriEntity body) PlantHold.release(body, "press_" + cause);
        occupant = null; ticks = 0; lost = 0;
        setStage(level, 0);
        setChanged();
    }

    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("Output", output.serializeNBT(registries));
        if (occupant != null) tag.putUUID("Occupant", occupant);
        tag.putInt("Ticks", ticks);
        tag.putInt("Stage", stage);
    }

    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        output.deserializeNBT(registries, tag.getCompound("Output"));
        occupant = tag.hasUUID("Occupant") ? tag.getUUID("Occupant") : null;
        ticks = tag.getInt("Ticks");
        stage = tag.getInt("Stage");
    }
}
