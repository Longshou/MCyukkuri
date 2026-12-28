package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.registry.ModEntities;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * One treasure a yukkuri keeps, lying flat on the floor of its nest like an item in an item frame laid down. It is the world form
 * and the only store of that treasure ({@link TreasureLife} counts the owner's from these): put down by the owner's mouth, taken
 * out by a player's right-click (it pops out into the hand) or by a bully's mouth, or let go as a loose item when its floor goes
 * or it falls into fire or lava. The owner it belongs to is only a name here; it need not be loaded for a player to take it.
 */
public final class PlacedTreasureEntity extends Entity {
    private static final EntityDataAccessor<ItemStack> ITEM =
            SynchedEntityData.defineId(PlacedTreasureEntity.class, EntityDataSerializers.ITEM_STACK);
    private UUID owner;

    public PlacedTreasureEntity(EntityType<? extends PlacedTreasureEntity> type, Level level) { super(type, level); }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) { builder.define(ITEM, ItemStack.EMPTY); }

    public ItemStack item() { return entityData.get(ITEM); }
    @Nullable public UUID owner() { return owner; }
    /** Transfers ownership of a left-behind display in place when another household takes over the den. */
    public void setOwner(@Nullable UUID nextOwner) { owner = nextOwner; }

    @Override public boolean isPickable() { return !isRemoved(); }
    @Override public float getPickRadius() { return .2f; }

    @Override public InteractionResult interact(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND || isRemoved() || player.isSpectator()) return InteractionResult.PASS;
        if (level().isClientSide) return InteractionResult.SUCCESS;
        return take(player) ? InteractionResult.CONSUME : InteractionResult.PASS;
    }

    /** A player's blow pops it out the same as a click; other blows leave it lying. */
    @Override public boolean hurt(DamageSource source, float amount) {
        return !isRemoved() && source.getEntity() instanceof Player player && !player.isSpectator() && take(player);
    }

    /** Without a floor under it, or in fire or lava, the treasure is a loose item again (vanilla then decides what becomes of it). */
    @Override public void tick() {
        super.tick();
        if (level().isClientSide || isRemoved() || tickCount % 10 != 0) return;
        if (isInLava() || isOnFire() || level().getBlockState(blockPosition()).is(BlockTags.FIRE)
                || level().getBlockState(blockPosition().below()).getCollisionShape(level(), blockPosition().below()).isEmpty()
                && level().getBlockState(blockPosition()).getCollisionShape(level(), blockPosition()).isEmpty()) {
            release("floor_lost");
        }
    }

    /** The treasure becomes a loose item where it lies; false when the world refused the item (it then stays displayed). */
    public boolean release(String why) {
        var stack = item().copy();
        var drop = new ItemEntity(level(), getX(), getY() + .1, getZ(), stack);
        drop.setDefaultPickUpDelay();
        if (!level().addFreshEntity(drop)) return false;
        GameplayLog.event(this, "treasure", "display released why={} drop item={} count={} owner={} at={}", why, stack.getItem(),
                stack.getCount(), owner, GameplayLog.at(position()));
        discard();
        return true;
    }

    /** The player gets the item out of it, and the owner answers the take ({@link TreasureLife#displayTaken}). */
    public boolean take(Player player) {
        if (level().isClientSide || isRemoved() || player.isSpectator()) return false;
        var stack = item().copy();
        if (stack.isEmpty()) return false;
        var at = position();
        discard();
        level().playSound(null, at.x, at.y, at.z, SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, .3f, 1.1f);
        if (!player.getInventory().add(stack)) player.drop(stack, false);
        GameplayLog.event(this, "treasure", "display pickup player={} item={} count={} owner={} at={}", player.getUUID(),
                stack.getItem(), stack.getCount(), owner, GameplayLog.at(at));
        TreasureLife.displayTaken(player, (ServerLevel) level(), owner, at);
        return true;
    }

    /** A yukkuri's mouth takes it; the item goes to the taker's mouth and the display is gone in the same tick. */
    public ItemStack withdraw() {
        var stack = item().copy();
        discard();
        return stack;
    }

    @Override protected void addAdditionalSaveData(CompoundTag tag) {
        if (!item().isEmpty()) tag.put("Item", item().save(registryAccess()));
        if (owner != null) tag.putUUID("Owner", owner);
    }

    @Override protected void readAdditionalSaveData(CompoundTag tag) {
        entityData.set(ITEM, ItemStack.parseOptional(registryAccess(), tag.getCompound("Item")));
        owner = tag.hasUUID("Owner") ? tag.getUUID("Owner") : null;
    }

    /** The one way a treasure comes to lie in the world, flat on {@code at} (the floor top); null when the world refuses it. */
    @Nullable public static PlacedTreasureEntity place(ServerLevel level, ItemStack stack, Vec3 at, float yaw, UUID owner) {
        if (stack.isEmpty()) return null;
        var display = ModEntities.PLACED_TREASURE.get().create(level);
        if (display == null) return null;
        display.setPos(at.x, at.y, at.z);
        display.setYRot(yaw);
        display.owner = owner;
        display.entityData.set(ITEM, stack.copyWithCount(1));
        if (!level.addFreshEntity(display)) return null;
        GameplayLog.event(display, "treasure", "display placed drop={} item={} count=1 owner={} at={} yaw={}", display.getUUID(), stack.getItem(), owner,
                GameplayLog.at(at), Math.round(yaw));
        return display;
    }

    /** Whether {@code body} is the one this treasure belongs to. */
    public boolean belongsTo(YukkuriEntity body) { return body.getUUID().equals(owner); }
}
