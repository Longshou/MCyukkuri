package io.github.longshou.mcyukkuri.play;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.Facilities;
import io.github.longshou.mcyukkuri.play.RollingToyPhysics.SurfaceKind;
import io.github.longshou.mcyukkuri.play.RollingToyPhysics.ToyKind;
import io.github.longshou.mcyukkuri.registry.ModEntities;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.item.ItemTossEvent;
import org.joml.Quaternionf;

/**
 * A round toy (yarn ball or glass marble) in the world: rolls with inertia when pushed by a player or a yukkuri's body,
 * decelerates according to the ground beneath it, stops against blocks and bodies, and is picked back up on player right-click.
 * Each entity holds exactly one item stack; it never despawns, and burns away in fire or lava.
 */
public final class RollingToyEntity extends Entity {
    private static final EntityDataAccessor<ItemStack> TOY =
            SynchedEntityData.defineId(RollingToyEntity.class, EntityDataSerializers.ITEM_STACK);
    private static final int PLAYER_BUMP_COOLDOWN_TICKS = 5;
    private static final int LIVING_BUMP_COOLDOWN_TICKS = 14;

    private final Map<UUID, Long> bumpCooldown = new HashMap<>();
    private boolean rollActive;
    private String rollBy = "none";
    private SurfaceKind rollSurface = SurfaceKind.HARD;
    private String rollBlock = "";
    private double rollStartSpeed;
    private double rollDistance;
    private int rollTicks;
    private String rollStopCause = "friction";

    // Client-side interpolation and true world-space roll orientation (60 FPS smooth).
    private double lerpX, lerpY, lerpZ;
    private int lerpSteps;
    private final Quaternionf prevRoll = new Quaternionf();
    private final Quaternionf currRoll = new Quaternionf();

    public RollingToyEntity(EntityType<? extends RollingToyEntity> type, Level level) {
        super(type, level);
        blocksBuilding = true;
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) { builder.define(TOY, ItemStack.EMPTY); }

    public ItemStack toy() { return entityData.get(TOY); }

    public void toy(ItemStack stack) {
        entityData.set(TOY, stack.isEmpty() ? ItemStack.EMPTY : stack.copyWithCount(1));
        refreshDimensions();
    }

    public ToyKind kind() {
        var stack = toy();
        if (stack.isEmpty()) return ToyKind.YARN_BALL;
        return ToyKind.byId(BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath());
    }

    public float radius() { return (float) kind().radius(); }

    public boolean isRolling() { return getDeltaMovement().horizontalDistance() > RollingToyPhysics.STOP_SPEED; }

    /** True when the ball is already rolling noticeably away from {@code body} (just pushed or kicked). */
    public boolean isMovingAwayFast(Entity body) {
        var vel = getDeltaMovement();
        double speed = vel.horizontalDistance();
        if (speed <= 0.12) return false;
        var away = position().subtract(body.position()).multiply(1, 0, 1);
        double dist = away.length();
        return dist > 1e-4 && (vel.x * away.x + vel.z * away.z) / (speed * dist) > 0.35;
    }

    @Override public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (TOY.equals(key)) refreshDimensions();
    }

    @Override public EntityDimensions getDimensions(Pose pose) {
        float d = (float) kind().diameter();
        return EntityDimensions.scalable(d, d);
    }

    @Override public float maxUpStep() { return RollingToyPhysics.MAX_UP_STEP; }

    @Override public boolean isPickable() { return !isRemoved(); }

    /** Comfortable hand-click target even for the smaller glass marble. */
    @Override public float getPickRadius() { return .18f; }

    @Override public boolean isPushable() { return false; }

    @Override public void lerpTo(double x, double y, double z, float yaw, float pitch, int steps) {
        lerpX = x;
        lerpY = y;
        lerpZ = z;
        lerpSteps = Math.clamp(steps, 1, 3);
    }

    /** Client-side interpolated roll orientation for smooth rendering between ticks. */
    public Quaternionf interpolatedRoll(float partialTick) {
        return new Quaternionf(prevRoll).slerp(currRoll, partialTick);
    }

    /** Player right-click picks the toy back up into the inventory. */
    @Override public InteractionResult interact(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND || isRemoved() || player.isSpectator()) return InteractionResult.PASS;
        if (level().isClientSide) return InteractionResult.SUCCESS;
        return take(player) ? InteractionResult.CONSUME : InteractionResult.PASS;
    }

    /** Player left-click kicks/pushes the toy forward; fire/lava destroys it; nothing else hurts it. */
    @Override public boolean hurt(DamageSource source, float amount) {
        if (isRemoved() || level().isClientSide) return false;
        if (source.is(DamageTypeTags.IS_FIRE)) {
            destroyByFire("fire");
            return true;
        }
        if (!(source.getEntity() instanceof Player player) || player.isSpectator()) return false;
        var look = player.getLookAngle().multiply(1, 0, 1);
        var away = position().subtract(player.position()).multiply(1, 0, 1);
        var dir = RollingToyPhysics.pushDirection(look.lengthSqr() > 1e-4 ? look.x : away.x,
                look.lengthSqr() > 1e-4 ? look.z : away.z, away.x, away.z);
        push(player, "player_kick", new Vec3(dir.x(), 0, dir.z()), RollingToyPhysics.playerKickSpeed(kind()));
        return true;
    }

    /**
     * Conservation-safe pickup: the entity is removed only when the single item fits into the player's inventory,
     * so there is never duplication or loss.
     */
    public boolean take(Player player) {
        if (level().isClientSide || isRemoved() || player.isSpectator()) return false;
        var stack = toy().copy();
        if (stack.isEmpty()) return false;
        var item = stack.getItem();
        var inventory = player.getInventory();
        // Creative Inventory.add reports success even when it deletes an item that did not fit.
        if (player.hasInfiniteMaterials() && inventory.getFreeSlot() < 0 && inventory.getSlotWithRemainingSpace(stack) < 0) return false;
        if (!inventory.add(stack)) return false;
        var at = position();
        finishRoll("picked_up");
        discard();
        level().playSound(null, at.x, at.y, at.z, SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, .35f, 1.15f);
        GameplayLog.event(this, "play", "rolling toy picked_up player={} item={} at={}", player.getUUID(), item, GameplayLog.at(at));
        return true;
    }

    /** Imparts a horizontal rolling push from {@code pusher} along {@code direction} at {@code speed} (blocks/tick). */
    public void push(@Nullable Entity pusher, String by, Vec3 direction, double speed) {
        if (level().isClientSide || isRemoved()) return;
        double len = Math.hypot(direction.x, direction.z);
        if (len < 1e-6 || speed <= RollingToyPhysics.STOP_SPEED) return;
        if (rollActive) finishRoll("repush");
        var clamped = RollingToyPhysics.clampSpeed(direction.x / len * speed, direction.z / len * speed);
        setDeltaMovement(clamped.x(), getDeltaMovement().y, clamped.z());
        hasImpulse = true;
        var groundPos = groundPos();
        var groundState = level().getBlockState(groundPos);
        rollActive = true;
        rollBy = by;
        rollSurface = classifySurface(groundState, groundPos);
        rollBlock = BuiltInRegistries.BLOCK.getKey(groundState.getBlock()).toString();
        rollStartSpeed = clamped.length();
        rollDistance = 0;
        rollTicks = 0;
        rollStopCause = "friction";
        if (pusher != null) {
            int cd = pusher instanceof Player ? PLAYER_BUMP_COOLDOWN_TICKS : LIVING_BUMP_COOLDOWN_TICKS;
            bumpCooldown.put(pusher.getUUID(), level().getGameTime() + cd);
        }
        playPushSound();
        GameplayLog.event(this, "play", "rolling toy pushed item={} by={} pusher={} speed={} surface={} block={} at={}",
                toy().getItem(), by, pusher == null ? "none" : pusher.getUUID(),
                String.format(Locale.ROOT, "%.3f", rollStartSpeed), rollSurface, rollBlock, GameplayLog.at(position()));
    }

    private void playPushSound() {
        var sound = kind() == ToyKind.GLASS_MARBLE ? SoundEvents.GLASS_HIT : SoundEvents.WOOL_STEP;
        float pitch = kind() == ToyKind.GLASS_MARBLE ? 1.65f : 1.15f;
        level().playSound(null, getX(), getY(), getZ(), sound, SoundSource.NEUTRAL, .3f, pitch);
    }

    @Override public void tick() {
        super.tick();
        if (level().isClientSide) {
            tickClient();
            return;
        }
        if (isRemoved()) return;
        if (toy().isEmpty()) {
            discard();
            return;
        }
        if (isInLava() || isOnFire() || level().getBlockState(blockPosition()).is(BlockTags.FIRE)) {
            destroyByFire(isInLava() ? "lava" : "fire");
            return;
        }
        if (getY() < level().getMinBuildHeight() - 64) {
            finishRoll("void");
            discard();
            return;
        }

        // 1. Gravity or water damping (always press slightly downward on dry ground so sub-steps preserve onGround()).
        Vec3 vel = getDeltaMovement();
        if (isInWater()) {
            double vy = kind() == ToyKind.YARN_BALL ? Math.min(0.03, vel.y + 0.015) : Math.max(-0.04, vel.y - 0.01);
            vel = new Vec3(vel.x * RollingToyPhysics.WATER_DRAG, vy, vel.z * RollingToyPhysics.WATER_DRAG);
        } else {
            double hDrag = onGround() ? 1.0 : RollingToyPhysics.AIR_DRAG;
            double vy = Math.max(-0.8, vel.y - RollingToyPhysics.GRAVITY);
            vel = new Vec3(vel.x * hDrag, vy, vel.z * hDrag);
        }

        // 2. Sub-stepped movement so the ball stops against blocks and never tunnels through walls or bodies.
        Vec3 startPos = position();
        int steps = RollingToyPhysics.substeps(vel.x, vel.z, kind().radius());
        boolean hitWall = false;
        boolean hitBody = false;
        boolean grounded = false;
        for (int i = 0; i < steps; i++) {
            double stepX = vel.x / steps;
            double stepY = vel.y / steps;
            double stepZ = vel.z / steps;
            Vec3 before = position();
            move(MoverType.SELF, new Vec3(stepX, stepY, stepZ));
            if (onGround()) grounded = true;
            Vec3 actual = position().subtract(before);
            boolean blockedX = Math.abs(stepX) > 1e-5 && Math.abs(actual.x - stepX) > 1e-4;
            boolean blockedZ = Math.abs(stepZ) > 1e-5 && Math.abs(actual.z - stepZ) > 1e-4;
            if (blockedX || blockedZ) {
                var afterWall = RollingToyPhysics.resolveWallHit(vel.x, vel.z, blockedX, blockedZ);
                vel = new Vec3(afterWall.x(), vel.y, afterWall.z());
                hitWall = true;
            }
            setDeltaMovement(vel);
            boolean bodyTouched = resolveEntityContacts();
            vel = getDeltaMovement();
            if (bodyTouched) hitBody = true;
        }
        if (grounded && vel.y < 0) vel = new Vec3(vel.x, 0, vel.z);

        // 3. Ground rolling resistance according to the surface under the ball.
        if (grounded && !isInWater()) {
            var groundPos = groundPos();
            var state = level().getBlockState(groundPos);
            float vanillaFriction = state.getFriction(level(), groundPos, this);
            float speedFactor = state.getBlock().getSpeedFactor();
            var surface = classifySurface(state, groundPos);
            if (rollActive && rollBlock.isEmpty()) {
                rollSurface = surface;
                rollBlock = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
            }
            var slowed = RollingToyPhysics.applyGroundFriction(vel.x, vel.z, vanillaFriction, speedFactor, surface, kind());
            vel = new Vec3(slowed.x(), 0, slowed.z());
        } else if (grounded && Math.hypot(vel.x, vel.z) <= RollingToyPhysics.STOP_SPEED) {
            vel = new Vec3(0, 0, 0);
        }
        setDeltaMovement(vel);

        // 4. Track active roll summary (logged once when a roll finishes, never per-tick).
        double moved = position().subtract(startPos).horizontalDistance();
        if (moved > 1e-5) hasImpulse = true;
        if (rollActive) {
            rollDistance += moved;
            rollTicks++;
            if (hitWall) rollStopCause = "wall";
            else if (hitBody) rollStopCause = "body";
            if (grounded && vel.horizontalDistance() <= RollingToyPhysics.STOP_SPEED) {
                setDeltaMovement(0, 0, 0);
                finishRoll(rollStopCause);
            }
        }
    }

    private void tickClient() {
        double ox = getX(), oz = getZ();
        if (lerpSteps > 0) {
            double nx = getX() + (lerpX - getX()) / lerpSteps;
            double ny = getY() + (lerpY - getY()) / lerpSteps;
            double nz = getZ() + (lerpZ - getZ()) / lerpSteps;
            lerpSteps--;
            setPos(nx, ny, nz);
        }
        prevRoll.set(currRoll);
        double dx = getX() - ox;
        double dz = getZ() - oz;
        double dist = Math.hypot(dx, dz);
        if (dist > 1e-5) {
            float r = Math.max(0.05f, radius());
            // Left-multiply world-space rolling delta so the ball always rolls true to its travel heading.
            var delta = new Quaternionf().fromAxisAngleRad((float) (dz / dist), 0f, (float) (-dx / dist), (float) (dist / r));
            currRoll.premul(delta).normalize();
        }
    }

    /** Separates the toy from overlapping living bodies / other toys, blocks pass-through, and handles walk-into pushes. */
    private boolean resolveEntityContacts() {
        double r = kind().radius();
        AABB scan = getBoundingBox().inflate(0.08, 0.05, 0.08);
        boolean impactedBody = false;
        long now = level().getGameTime();
        if (!bumpCooldown.isEmpty() && now % 20 == 0) bumpCooldown.values().removeIf(until -> until <= now);

        for (Entity other : level().getEntities(this, scan, e -> e.isAlive() && !e.isSpectator() && !e.isPassenger())) {
            if (other instanceof RollingToyEntity ball) {
                var hit = RollingToyPhysics.collideBalls(
                        getX(), getZ(), r, getDeltaMovement().x, getDeltaMovement().z,
                        ball.getX(), ball.getZ(), ball.kind().radius(), ball.getDeltaMovement().x, ball.getDeltaMovement().z);
                if (hit == null) continue;
                move(MoverType.SELF, new Vec3(-hit.sepX(), 0, -hit.sepZ()));
                ball.move(MoverType.SELF, new Vec3(hit.sepX(), 0, hit.sepZ()));
                setDeltaMovement(hit.ax(), getDeltaMovement().y, hit.az());
                ball.setDeltaMovement(hit.bx(), ball.getDeltaMovement().y, hit.bz());
                hasImpulse = ball.hasImpulse = true;
                impactedBody = true;
                continue;
            }
            if (!(other instanceof LivingEntity body)) continue;
            AABB box = body.getBoundingBox();
            if (box.maxY <= getBoundingBox().minY || box.minY >= getBoundingBox().maxY) continue;
            Vec3 vel = getDeltaMovement();
            var contact = RollingToyPhysics.bodyContact(getX(), getZ(), r, vel.x, vel.z,
                    box.minX, box.maxX, box.minZ, box.maxZ);
            if (contact == null) continue;

            // Separate cleanly outside the body's AABB (collision-checked so walls are never penetrated).
            double sep = contact.penetration() + 0.01;
            move(MoverType.SELF, new Vec3(contact.nx() * sep, 0, contact.nz() * sep));

            if (body instanceof Player player) {
                Vec3 known = player.getKnownMovement();
                if (known.x * contact.nx() + known.z * contact.nz() > 0
                        && now >= bumpCooldown.getOrDefault(player.getUUID(), 0L)) {
                    var dir = RollingToyPhysics.pushDirection(contact.nx(), contact.nz(), known.x, known.z);
                    double speed = RollingToyPhysics.playerBumpSpeed(known.horizontalDistance(), kind());
                    push(player, "player", new Vec3(dir.x(), 0, dir.z()), speed);
                } else if (contact.impacted()) {
                    setDeltaMovement(contact.vx(), vel.y, contact.vz());
                    impactedBody = true;
                }
            } else if (body instanceof YukkuriEntity y && y.social().playingWith(this)) {
                // Active player's own body-push owns the impulse; only stop the ball from rolling through it.
                if (contact.impacted()) {
                    setDeltaMovement(contact.vx(), vel.y, contact.vz());
                    impactedBody = true;
                }
            } else {
                // Any other living body: never pass through it; if the body walked into a slow/resting ball, bump it away.
                Vec3 known = body.getKnownMovement();
                double bodySpeed = known.horizontalDistance();
                if (contact.impacted()) {
                    setDeltaMovement(contact.vx(), vel.y, contact.vz());
                    impactedBody = true;
                } else if (bodySpeed > 0.015 && vel.horizontalDistance() < 0.08
                        && now >= bumpCooldown.getOrDefault(body.getUUID(), 0L)) {
                    var dir = RollingToyPhysics.pushDirection(contact.nx(), contact.nz(), known.x, known.z);
                    if (level().noCollision(this, getBoundingBox().move(dir.x() * 0.15, 0.02, dir.z() * 0.15))) {
                        double bump = Math.clamp(bodySpeed * 1.3 * kind().pushFactor(), 0.12, 0.24);
                        push(body, "bump", new Vec3(dir.x(), 0, dir.z()), bump);
                    }
                }
            }
        }
        return impactedBody;
    }

    private BlockPos groundPos() {
        BlockPos at = blockPosition();
        BlockState state = level().getBlockState(at);
        if (state.is(BlockTags.WOOL_CARPETS) || state.is(BlockTags.SNOW)) return at;
        return getBlockPosBelowThatAffectsMyMovement();
    }

    private SurfaceKind classifySurface(BlockState state, BlockPos pos) {
        float friction = state.getFriction(level(), pos, this);
        if (friction >= 0.90f || state.is(BlockTags.ICE)) return SurfaceKind.ICE;
        if (friction >= 0.75f || state.is(Blocks.SLIME_BLOCK)) return SurfaceKind.SLIME;
        if (state.is(BlockTags.SAND) || state.is(BlockTags.SNOW) || state.is(BlockTags.WOOL)
                || state.is(BlockTags.WOOL_CARPETS) || state.is(BlockTags.LEAVES)
                || state.is(Blocks.GRAVEL) || state.is(Blocks.MUD)
                || state.is(Blocks.SOUL_SAND) || state.is(Blocks.SOUL_SOIL)
                || state.is(Blocks.HAY_BLOCK) || state.is(Blocks.HONEY_BLOCK)
                || state.getBlock().getSpeedFactor() < 0.95f) {
            return SurfaceKind.SOFT;
        }
        if (state.is(BlockTags.DIRT) || state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.DIRT_PATH)
                || state.is(Blocks.FARMLAND) || state.is(Blocks.MOSS_BLOCK)) {
            return SurfaceKind.GRASS;
        }
        return SurfaceKind.HARD;
    }

    private void finishRoll(String stopped) {
        if (!rollActive) return;
        GameplayLog.event(this, "play", "rolling toy rolled item={} by={} surface={} block={} start_speed={} distance={} ticks={} stopped={}",
                toy().getItem(), rollBy, rollSurface, rollBlock,
                String.format(Locale.ROOT, "%.3f", rollStartSpeed),
                String.format(Locale.ROOT, "%.2f", rollDistance), rollTicks, stopped);
        rollActive = false;
        rollDistance = 0;
        rollTicks = 0;
    }

    private void destroyByFire(String cause) {
        finishRoll(cause);
        GameplayLog.event(this, "play", "rolling toy destroyed cause={} item={} at={}",
                cause, toy().getItem(), GameplayLog.at(position()));
        discard();
    }

    @Override protected void addAdditionalSaveData(CompoundTag tag) {
        if (!toy().isEmpty()) tag.put("Item", toy().save(registryAccess()));
    }

    @Override protected void readAdditionalSaveData(CompoundTag tag) {
        toy(ItemStack.parseOptional(registryAccess(), tag.getCompound("Item")));
    }

    /** Spawns one rolling toy in the world at {@code at} with optional initial velocity; preserves a single item stack. */
    @Nullable public static RollingToyEntity place(ServerLevel level, ItemStack stack, Vec3 at, Vec3 velocity) {
        if (stack.isEmpty() || !Facilities.rollingToy(stack)) return null;
        var entity = ModEntities.ROLLING_TOY.get().create(level);
        if (entity == null) return null;
        entity.setPos(at.x, at.y, at.z);
        entity.toy(stack.copyWithCount(1));
        if (!level.getWorldBorder().isWithinBounds(entity.getBoundingBox()) || !level.noCollision(entity)) return null;
        if (velocity != null && velocity.lengthSqr() > 1e-8) {
            var clamped = RollingToyPhysics.clampSpeed(velocity.x, velocity.z);
            entity.setDeltaMovement(clamped.x(), Mth.clamp(velocity.y, -0.5, 0.35), clamped.z());
            entity.hasImpulse = true;
        }
        if (!level.addFreshEntity(entity)) return null;
        GameplayLog.event(entity, "play", "rolling toy placed item={} at={}", stack.getItem(), GameplayLog.at(at));
        return entity;
    }

    /** Tossing a single round toy with Q spawns the rolling entity directly so it lands and rolls instead of auto-picking back up. */
    public static void onItemToss(ItemTossEvent event) {
        var item = event.getEntity();
        if (!(item.level() instanceof ServerLevel level)) return;
        var stack = item.getItem();
        if (stack.getCount() != 1 || !Facilities.rollingToy(stack)) return;
        var placed = place(level, stack, item.position(), item.getDeltaMovement());
        if (placed != null) {
            event.setCanceled(true);
            var h = placed.getDeltaMovement();
            if (h.horizontalDistance() > RollingToyPhysics.STOP_SPEED) {
                placed.rollActive = true;
                placed.rollBy = "player_toss";
                placed.rollStartSpeed = h.horizontalDistance();
                placed.rollStopCause = "friction";
            }
        }
    }
}
