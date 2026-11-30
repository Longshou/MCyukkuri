package io.github.longshou.mcyukkuri.plant;

import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * The claw a loading arm lowers on its rope. It holds one passenger, collides with nothing and feels no gravity. Its position is written
 * by one caller only, {@link #driveTo}, from the arm's block entity (a vehicle's position, never a body's). Its position is the passenger's
 * seat: the rider's feet. The renderer draws the trolley on the rail above it, the rope and the jaws around the rider's head.
 */
public final class ArmClaw extends Entity {
    private static final EntityDataAccessor<Integer> RAIL_Y = SynchedEntityData.defineId(ArmClaw.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> HEADING = SynchedEntityData.defineId(ArmClaw.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> GRIP_HEIGHT = SynchedEntityData.defineId(ArmClaw.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> GRIP_WIDTH = SynchedEntityData.defineId(ArmClaw.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Boolean> CLOSED = SynchedEntityData.defineId(ArmClaw.class, EntityDataSerializers.BOOLEAN);
    /** Ticks a claw may live before its arm block must answer for it. */
    private static final int GRACE = 100;
    private BlockPos arm;

    public ArmClaw(EntityType<? extends ArmClaw> type, Level level) {
        super(type, level);
        noPhysics = true;
        addTag(PlantKeys.CLAW);
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(RAIL_Y, 0).define(HEADING, 0f).define(GRIP_HEIGHT, .5f).define(GRIP_WIDTH, .5f).define(CLOSED, false);
    }

    public BlockPos arm() { return arm; }
    public void setArm(BlockPos arm, int railY) { this.arm = arm.immutable(); entityData.set(RAIL_Y, railY); }
    public int railY() { return entityData.get(RAIL_Y); }
    public float heading() { return entityData.get(HEADING); }
    public float gripHeight() { return entityData.get(GRIP_HEIGHT); }
    public float gripWidth() { return entityData.get(GRIP_WIDTH); }
    public boolean closed() { return entityData.get(CLOSED); }
    public void setClosed(boolean closed) { if (closed != closed()) entityData.set(CLOSED, closed); }
    public void setHeading(float degrees) { if (degrees != heading()) entityData.set(HEADING, degrees); }
    public void setGrip(float height, float width) {
        if (height != gripHeight()) entityData.set(GRIP_HEIGHT, height);
        if (width != gripWidth()) entityData.set(GRIP_WIDTH, width);
    }

    /** The one writer of this claw's position. */
    public void driveTo(Vec3 at) {
        setPos(at.x, at.y, at.z);
    }

    public YukkuriEntity rider() { return getFirstPassenger() instanceof YukkuriEntity body ? body : null; }

    @Override public void tick() {
        super.tick();
        if (level().isClientSide || tickCount < GRACE) return;
        // The arm adopts its claw (LoadingArmBlockEntity); a claw whose arm block is gone lets its rider fall and goes.
        if (arm == null || !(level().getBlockEntity(arm) instanceof LoadingArmBlockEntity block) || !block.owns(this)) {
            var rider = rider();
            if (rider != null) {
                Motor.dismount(rider, rider.position(), Vec3.ZERO, "arm_lost");
                GameplayLog.event(rider, PlantKeys.LOG, "release cause=arm_removed");
            }
            discard();
        }
    }

    @Override protected boolean canAddPassenger(Entity passenger) { return getPassengers().isEmpty(); }
    @Override protected Vec3 getPassengerAttachmentPoint(Entity rider, EntityDimensions dimensions, float scale) { return Vec3.ZERO; }
    /** A rider leaves where it stands, never moved aside by vanilla. */
    @Override public Vec3 getDismountLocationForPassenger(net.minecraft.world.entity.LivingEntity passenger) { return passenger.position(); }
    @Override public boolean isPickable() { return false; }
    @Override public boolean isPushable() { return false; }
    @Override public boolean isNoGravity() { return true; }
    @Override public boolean canBeCollidedWith() { return false; }
    @Override public boolean displayFireAnimation() { return false; }

    @Override protected void readAdditionalSaveData(CompoundTag tag) {
        if (tag.contains("Arm")) arm = BlockPos.of(tag.getLong("Arm"));
        entityData.set(RAIL_Y, tag.getInt("RailY"));
    }

    @Override protected void addAdditionalSaveData(CompoundTag tag) {
        if (arm != null) tag.putLong("Arm", arm.asLong());
        tag.putInt("RailY", railY());
    }
}
