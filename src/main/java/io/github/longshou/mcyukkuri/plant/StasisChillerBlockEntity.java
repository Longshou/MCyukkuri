package io.github.longshou.mcyukkuri.plant;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.FaceTier;
import io.github.longshou.mcyukkuri.family.FamilyLife;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.items.ItemStackHandler;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;

/**
 * 2E: a young shaved Reimu or Marisa set on top is put to sleep in mist and, after {@link #TOTAL} ticks, becomes a manju: its custody token
 * rides in the item (nothing is lost: the token holds the individual until a later package gives the manju a use). The one-slot output is
 * pulled from below by a hopper.
 */
public final class StasisChillerBlockEntity extends PlantBlockEntity implements PlantSink {
    public static final int TOTAL = 140, MIST_END = 60;
    private final ItemStackHandler output = new ItemStackHandler(1);
    private UUID occupant, rejected;
    private int progress;

    public StasisChillerBlockEntity(BlockPos pos, BlockState state) { super(PlantWorld.CHILLER_ENTITY.get(), pos, state); }

    public ItemStackHandler output() { return output; }

    @Override public boolean free() { return occupant == null && output.getStackInSlot(0).isEmpty(); }

    @Override public boolean accepts(YukkuriEntity body) { return free() && ManjuAdmission.ok(body); }

    private AABB top() {
        var at = getBlockPos();
        return new AABB(at.getX(), at.getY() + .9, at.getZ(), at.getX() + 1, at.getY() + 2.2, at.getZ() + 1);
    }

    private boolean onTop(YukkuriEntity body) {
        var box = top();
        return body.getX() >= box.minX && body.getX() <= box.maxX && body.getZ() >= box.minZ && body.getZ() <= box.maxZ
                && body.getY() >= box.minY && body.getY() <= box.minY + 1;
    }

    @Override public void serverTick(ServerLevel level) {
        YukkuriEntity body = null;
        if (occupant != null) {
            body = level.getEntity(occupant) instanceof YukkuriEntity found && found.isAlive() && onTop(found) ? found : null;
            if (body == null) {
                GameplayLog.world(level, PlantKeys.LOG, "stasis_abort cause=occupant_gone cell={}", getBlockPos().toShortString());
                occupant = null; progress = 0; setChanged();
            }
        } else if (output.getStackInSlot(0).isEmpty()) {
            for (YukkuriEntity candidate : level.getEntitiesOfClass(YukkuriEntity.class, top(), c -> c.isAlive() && !c.isPassenger() && onTop(c))) {
                if (candidate.getUUID().equals(rejected) || !ManjuAdmission.ok(candidate)) continue;
                body = candidate; occupant = candidate.getUUID(); progress = 0;
                PlantHold.claim(candidate, "chiller");
                GameplayLog.event(candidate, PlantKeys.LOG, "stasis_start");
                setChanged();
                break;
            }
        }
        boolean active = body != null;
        var state = getBlockState();
        if (state.getValue(StationBlock.ACTIVE) != active) level.setBlock(getBlockPos(), state.setValue(StationBlock.ACTIVE, active), 3);
        if (body == null) return;
        if (progress < MIST_END) {
            level.sendParticles(ParticleTypes.CLOUD, getBlockPos().getX() + .5, getBlockPos().getY() + 1.4, getBlockPos().getZ() + .5, 2, .25, .2, .25, .01);
            if (progress % 20 == 0) Performances.play(body, "joy.stasis_chiller_block_entity_closed_smile", Facts.of(""));
        }
        if (++progress >= TOTAL) commit(level, body);
    }

    @Override public void blockRemoved() {
        if (occupant == null) return;
        if (level instanceof ServerLevel server && server.getEntity(occupant) instanceof YukkuriEntity body)
            PlantHold.release(body, "chiller_removed");
        occupant = null; progress = 0;
    }

    private void commit(ServerLevel level, YukkuriEntity body) {
        boolean baby = body.family().stage() == FamilyLife.Stage.BABY;
        PlantHold.release(body, "chiller_commit");
        UUID token = YukkuriWorldData.get(level).capture(body);
        occupant = null; progress = 0;
        if (token == null) {
            rejected = body.getUUID();
            GameplayLog.event(body, PlantKeys.LOG, "stasis_refused");
            return;
        }
        var stack = new ItemStack(baby ? PlantWorld.SMALL_MANJU.get() : PlantWorld.LARGE_MANJU.get());
        var tag = new CompoundTag();
        tag.putUUID("Token", token);
        float sweetness = body.mind().sweetness();
        int tier = tier(sweetness);
        tag.putFloat(SWEETNESS_KEY, sweetness);
        tag.putInt(TIER_KEY, tier);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        output.setStackInSlot(0, stack);
        setChanged();
        GameplayLog.world(level, PlantKeys.LOG, "stasis_commit body={} token={} item={} sweetness={} tier={}", body.getUUID(), token, stack.getItem(), sweetness, tier);
    }

    public static final String SWEETNESS_KEY = "Sweetness";
    public static final String TIER_KEY = "SweetnessTier";

    /** Manju look by the body's sweetness at freezing: below 30, 30-60, 60-85, 85 and up map to 0-3. */
    static int tier(float sweetness) {
        return sweetness < 30 ? 0 : sweetness < 60 ? 1 : sweetness < 85 ? 2 : 3;
    }

    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("Output", output.serializeNBT(registries));
        if (occupant != null) tag.putUUID("Occupant", occupant);
        tag.putInt("Progress", progress);
    }

    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        output.deserializeNBT(registries, tag.getCompound("Output"));
        occupant = tag.hasUUID("Occupant") ? tag.getUUID("Occupant") : null;
        progress = tag.getInt("Progress");
    }
}
