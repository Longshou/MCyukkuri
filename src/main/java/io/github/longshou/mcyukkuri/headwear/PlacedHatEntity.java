package io.github.longshou.mcyukkuri.headwear;

import io.github.longshou.mcyukkuri.perception.CompanionMemory;
import io.github.longshou.mcyukkuri.random.ModRandom;

import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.family.FamilyLife;
import io.github.longshou.mcyukkuri.family.Headcount;
import io.github.longshou.mcyukkuri.family.ParentCarry;

import io.github.longshou.mcyukkuri.motor.Attach;
import io.github.longshou.mcyukkuri.motor.ContactResolver;
import io.github.longshou.mcyukkuri.motor.AttachState;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.CarrierSlot;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.motor.action.Grab;
import io.github.longshou.mcyukkuri.motor.action.Walk;
import io.github.longshou.mcyukkuri.motor.geom.Disc;
import io.github.longshou.mcyukkuri.motor.geom.Vec;
import io.github.longshou.mcyukkuri.motor.surface.SeatTarget;
import io.github.longshou.mcyukkuri.motor.geom.FloorShape;
import io.github.longshou.mcyukkuri.motor.geom.BodyFootprint;
import io.github.longshou.mcyukkuri.motor.geom.FloorSearch;
import io.github.longshou.mcyukkuri.motor.surface.Floor;
import io.github.longshou.mcyukkuri.subspecies.SubspeciesLife;
import io.github.longshou.mcyukkuri.motor.geom.HeightGrid;
import io.github.longshou.mcyukkuri.motor.geom.Squeeze;
import io.github.longshou.mcyukkuri.motor.surface.Container;
import io.github.longshou.mcyukkuri.motor.surface.HostContainer;
import io.github.longshou.mcyukkuri.motor.surface.HostFrame;
import io.github.longshou.mcyukkuri.motor.surface.Occupancy;
import io.github.longshou.mcyukkuri.motor.surface.Riders;
import io.github.longshou.mcyukkuri.motor.surface.SurfaceHost;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.intent.HostIntent;
import io.github.longshou.mcyukkuri.intent.Intent;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.family.LiveBirthGeometry;
import io.github.longshou.mcyukkuri.registry.ModEntities;
import io.github.longshou.mcyukkuri.registry.ModItems;
import io.github.longshou.mcyukkuri.item.AccessoryItem;
import io.github.longshou.mcyukkuri.interaction.ItemContact;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import net.minecraft.nbt.Tag;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;

/** One real hat (her own hat turned upside down, its soft crown pressed down: HatGeometry) set down by its Marisa owner: on
 *  the ground to catch her young, or on water where it floats ({@link PlacedHatBehavior}). Every body aboard keeps its own
 *  supported place in the {@link Riders} table; admission creates no reservations. A cradle taken back leaves the world. */
public final class PlacedHatEntity extends Entity implements PlacedHatView, SurfaceHost {
    /** CRADLE: a Marisa's hat turned over on dry ground, its soft crown pressed flat under it, to catch young.
     *  RESCUED: taken back onto its owner's head. Ordinals are synced: append only. */
    public enum State { CRADLE, RESCUED }
    private static final EntityDataAccessor<String> FORM = SynchedEntityData.defineId(PlacedHatEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> STATE = SynchedEntityData.defineId(PlacedHatEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Optional<UUID>> OWNER = SynchedEntityData.defineId(PlacedHatEntity.class, EntityDataSerializers.OPTIONAL_UUID);
    private static final EntityDataAccessor<Float> SCALE = SynchedEntityData.defineId(PlacedHatEntity.class, EntityDataSerializers.FLOAT);
    /** The deployed hat's own wear (headwear damage 0 intact, 1 frayed, 2 torn), drawn on the hull like a worn hat. */
    private static final EntityDataAccessor<Integer> HULL_DAMAGE = SynchedEntityData.defineId(PlacedHatEntity.class, EntityDataSerializers.INT);
    /** Every rider's local spot (hat units) keyed by rider entity id: the client's {@code positionRider} input, written once a tick when it changed. */
    private static final EntityDataAccessor<CompoundTag> RIDERS = SynchedEntityData.defineId(PlacedHatEntity.class, EntityDataSerializers.COMPOUND_TAG);
    /** The hull's tilt in degrees (HostFrame roll and pitch), written by its behaviour: riders and the drawn hull share it. */
    private static final EntityDataAccessor<Float> ROLL = SynchedEntityData.defineId(PlacedHatEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> PITCH = SynchedEntityData.defineId(PlacedHatEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Boolean> INVERTED = SynchedEntityData.defineId(PlacedHatEntity.class, EntityDataSerializers.BOOLEAN);
    /** Current behaviour needs the immersed hull dimensions; synced so both sides rebuild the same vanilla box. */
    private static final EntityDataAccessor<Boolean> AFLOAT = SynchedEntityData.defineId(PlacedHatEntity.class, EntityDataSerializers.BOOLEAN);
    /** What its behaviour keeps in the hollow besides riders (an add-on's stores), written by that behaviour, for drawing only. */
    private static final EntityDataAccessor<CompoundTag> CONTENTS = SynchedEntityData.defineId(PlacedHatEntity.class, EntityDataSerializers.COMPOUND_TAG);
    /** The one rider table of this host: local spot and yaw per body. */
    private final Riders riders = new Riders();
    /** Cached cavity of {@link #container()}; rebuilt when the hat size changes. */
    private Container container;
    private double containerUnit;
    /** {@link #unloadRequested(YukkuriEntity)} cached for one game tick: derived from running intents, never stored. */
    private long unloadTick = Long.MIN_VALUE;
    private final Set<UUID> unloadTargets = new HashSet<>();
    private boolean attendWanted;
    private UUID accessoryToken;
    /** Who set the hat down to catch: a helper beside it, or the mother before her own outlet. */
    private HatGeometry.Role role = HatGeometry.Role.HELPER;
    private double lerpX, lerpY, lerpZ;
    private float lerpYaw, lerpPitch;
    private int lerpSteps;
    /** The behaviour running this hat and its provider (null: on the ground), picked once a tick; this hat's one instance of
     *  each provider's behaviour; the saved motion until the instance it belongs to exists; the tilt one tick ago. */
    private PlacedHatBehavior behavior = PlacedHatBehavior.LAND;
    private PlacedHatBehavior.Provider provider, lastProvider;
    private final Map<PlacedHatBehavior.Provider, PlacedHatBehavior> instances = new LinkedHashMap<>();
    private CompoundTag savedMotion;
    private int behaviorTick = -1;
    private boolean behaviorPicked;
    private float rollO, pitchO;
    /** The behaviour that ran last tick and its provider's id: what it keeps is released when another takes over. */
    private PlacedHatBehavior ran;
    private String ranId = "ground";
    /** Riders pressed on by others, and for how many ticks running; bodies squeezed off, and the tick from which contact may
     *  seat them here again. Transient: not saved, bounded by the riders and the cooldown. */
    private final Map<UUID, Integer> crowding = new HashMap<>();
    private int clampedShoves;
    private final Map<UUID, Long> reseat = new HashMap<>();
    /** The stick this hat keeps for its owner (HatCustody's kit while worn); one place at a time. */
    private final CarrierSlot<ItemStack> kit = new CarrierSlot<>();
    /** The physical accessory while deployed; its type and wear survive independently of the owner's loaded entity. */
    private ItemStack accessory = ItemStack.EMPTY;

    public PlacedHatEntity(EntityType<? extends PlacedHatEntity> type, Level level) { super(type, level); blocksBuilding = true; }
    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        ModRandom.construct(this);
        builder.define(STATE, State.CRADLE.ordinal()); builder.define(OWNER, Optional.empty()); builder.define(SCALE, 1f);
        builder.define(RIDERS, new CompoundTag()); builder.define(HULL_DAMAGE, 0); builder.define(ROLL, 0f); builder.define(PITCH, 0f);
        builder.define(CONTENTS, new CompoundTag()); builder.define(FORM, HullProfile.CURRENT);
        builder.define(INVERTED, false); builder.define(AFLOAT, false);
    }
    @Override public void onSyncedDataUpdated(EntityDataAccessor<?> data) {
        super.onSyncedDataUpdated(data);
        if (SCALE.equals(data) || FORM.equals(data)) container = null;
        if (SCALE.equals(data) || FORM.equals(data) || AFLOAT.equals(data)) refreshDimensions();
    }
    @Override public EntityDimensions getDimensions(Pose pose) {
        if (entityData.get(AFLOAT) && profile().seated()) {
            double scale = hullScale() / HullBounds.SCALE;
            return EntityDimensions.scalable((float) (2 * HullBounds.RADIUS * scale),
                    (float) ((HullBounds.BRIM - HullBounds.KEEL) * scale));
        }
        return super.getDimensions(pose).scale(hullScale());
    }
    @Override protected AABB makeBoundingBox() {
        var box = super.makeBoundingBox();
        if (!profile().seated()) return box;
        return box.move(0, HullBounds.KEEL * hullScale() / HullBounds.SCALE, 0);
    }

    @Override public String formId() { return entityData.get(FORM); }
    public void formId(String id) { entityData.set(FORM, HullProfile.of(id).id()); }
    /** The profile of the synced form, looked up again only when the form changes: the surface loops read it per sample. Written
     *  first from the entity constructor (the bounding box), so no initializer. */
    private HullProfile profile;
    private String profileForm;
    @Override public HullProfile profile() {
        var id = formId();
        if (!id.equals(profileForm)) { profile = HullProfile.of(id); profileForm = id; }
        return profile;
    }

    public void syncOwner(Optional<UUID> owner) { entityData.set(OWNER, owner); }
    public void syncHullScale(float scale) { entityData.set(SCALE, scale); }
    public UUID launchToken() { return accessoryToken; }
    public void launchToken(UUID token) { accessoryToken = token; }
    public void launchRole(HatGeometry.Role next) { role = next; }
    public HatGeometry.Role role() { return role; }
    public float previousYaw() { return yRotO; }

    // ---------------------------------------------------------------- the host (SurfaceHost)
    /** How much two foot circles must overlap before they conflict. */
    private static final double ROOM_SLACK = .02;
    @Override public double roomGap() { return ROOM_SLACK; }

    /** Blocks per hat unit (the prop's units at this hat's size). */
    public double unit() { return hullScale()/16; }
    public float turn() { return (float) Math.toRadians(180 - getYRot()); }
    public Vec3 toWorld(Vec3 local) { return frame().toWorld(local); }
    public Vec3 toLocal(Vec3 world) { return frame().toLocal(world); }

    @Override public Entity entity() { return this; }
    @Override public HostFrame frame() { return new HostFrame(position(), unit(), turn(), roll(), pitch()); }
    @Override public HostFrame frameAfter(int ticks) { return ticks == 0 ? frame() : behavior().frameAfter(this, ticks); }
    public float roll() { return entityData.get(ROLL); }
    public float pitch() { return entityData.get(PITCH); }
    @Override public float roll(float partial) { return Mth.rotLerp(partial, rollO, roll()); }
    @Override public float pitch(float partial) { return Mth.rotLerp(partial, pitchO, pitch()); }
    /** The behaviour's pose for this tick (degrees); written only when it changed. */
    @Override public void pose(float roll, float pitch) {
        if (roll != roll()) entityData.set(ROLL, roll);
        if (pitch != pitch()) entityData.set(PITCH, pitch);
    }
    /** Its behaviour's synced stores: drawing only. */
    @Override public CompoundTag contents() { return entityData.get(CONTENTS); }
    public void contents(CompoundTag tag) { entityData.set(CONTENTS, tag); }
    /** Turned crown up: the hollow faces the water and nothing stands in it. */
    @Override public boolean upsideDown() { return entityData.get(INVERTED); }
    public void inverted(boolean inverted) { entityData.set(INVERTED, inverted); }
    /** The behaviour running this hat now: the first registered provider that applies, else the land one (once a tick). */
    public PlacedHatBehavior behavior() {
        if (behaviorTick == tickCount) return behavior;
        behaviorTick = tickCount;
        PlacedHatBehavior.Provider next = null;
        for (var candidate : PlacedHatBehavior.PROVIDERS) if (candidate.applies(this, behavior)) { next = candidate; break; }
        if (next != provider || !behaviorPicked) {
            if (behaviorPicked) GameplayLog.event(this, "hat", "entered {} from {} riders={} owner={} roll={} pitch={}",
                    next == null ? "ground" : next.id(), provider == null ? "ground" : provider.id(), getPassengers().size(), ownerYukkuri(),
                    roll(), pitch());
            behavior = next == null ? PlacedHatBehavior.LAND : instances.computeIfAbsent(next, created -> {
                var made = created.create(this);
                if (savedMotion != null && created.id().equals(savedMotion.getString("Kind"))) { made.load(savedMotion); savedMotion = null; }
                return made;
            });
            provider = next;
            entityData.set(AFLOAT, behavior.afloat(this));
            if (next != null) lastProvider = next;
            behaviorPicked = true;
        }
        return behavior;
    }
    /** All support, room and movement use the same body-only columns in hat units. */
    private BodyFootprint shape(YukkuriEntity body) {
        return Floor.shape(this, body);
    }
    private BodyFootprint shape(YukkuriEntity body,float yaw) {
        return BodyFootprint.of(body.assetId(),body.getBbWidth()/unit(),tallOf(body),Math.toRadians(yaw-getYRot()));
    }
    @Override public OptionalDouble support(Vec3 local, double r) {
        double y=upsideDown()?Double.NaN:profile().footprint(local.x,local.z,r/unit());
        return Double.isFinite(y)?OptionalDouble.of(y):OptionalDouble.empty();
    }
    @Override public OptionalDouble support(Vec3 local, YukkuriEntity body) {
        return behavior().support(this, local, body);
    }
    @Override public List<Vec3> hopStops(YukkuriEntity body) { return profile().surface().hopStops(this, body); }
    @Override public boolean settled(YukkuriEntity body) { return profile().surface().settled(this, body); }
    @Override public boolean mountable(YukkuriEntity body) { return profile().surface().mountable(this, body); }
    @Override public Vec3 landingSpot(YukkuriEntity body, Vec3 edge) { return profile().surface().landingSpot(this, body, edge); }
    @Override public List<double[]> walkRoute(YukkuriEntity body, Vec3 target, boolean aroundRiders) {
        return profile().surface().walkRoute(this, body, target, aroundRiders);
    }
    @Override public ContactResolver.Contact contact(YukkuriEntity body, Vec3 spot, Vec3 feet) {
        return profile().surface().contact(this, body, spot, feet);
    }
    OptionalDouble shapedSupport(Vec3 local, YukkuriEntity body) { return support(local, shape(body)); }
    @Override public double contactHeight(YukkuriEntity body, Vec3 feet, List<AABB> envelope) {
        return profile().surface().contactHeight(this, body, feet, envelope);
    }
    /** A rider's last seat search, good for as long as everything it read is the same ({@link #seatFacts}). */
    private record Seats(List<Object> facts, int limit, List<SeatTarget> spots) {}
    private final Map<YukkuriEntity, Seats> seats = new WeakHashMap<>();
    @Override public List<SeatTarget> restSpots(YukkuriEntity body, int limit) {
        // The captain's one seat also depends on the blocks around the hull and is no search.
        if (body.getUUID().equals(ownerYukkuri())) return profile().surface().restSpots(this, body, limit);
        var facts = seatFacts(body);
        var last = seats.get(body);
        if (last == null || !last.facts().equals(facts) || last.limit() < limit && last.spots().size() == last.limit())
            seats.put(body, last = new Seats(facts, limit, profile().surface().restSpots(this, body, limit)));
        return last.spots().size() > limit ? last.spots().subList(0, limit) : last.spots();
    }
    private List<Object> seatFacts(YukkuriEntity body) {
        var facts = new ArrayList<Object>(List.of(formId(), hullScale(), bears(body), Floor.yaw(this, body)));
        measure(facts, body);
        var captain = owner();
        if (captain != null) {
            measure(facts, captain);
            facts.addAll(List.of(settled(captain), captain.family().holdsBirthStation(), captain.careApproach().cooperatingWith(body)));
        }
        for (var p : getPassengers()) if (p instanceof YukkuriEntity rider) {
            measure(facts, rider);
            facts.addAll(List.of(riders.local(rider.getUUID()), riders.yaw(rider.getUUID())));
        }
        return facts;
    }
    private static void measure(List<Object> facts, YukkuriEntity y) {
        facts.addAll(List.of(y.getUUID(), y.assetId(), y.subspeciesFlags(), y.getBbWidth(), y.getBbHeight(), y.growthScale(), y.getScale(), y.hasVisibleAccessory()));
    }
    @Override public YukkuriEntity placeCarrier() {
        var captain = owner();
        return captain != null && captain.getVehicle() == this ? captain : null;
    }
    /** The brim places this body plays from (the round hull also keeps its worn hat clear of the captain and the riders). */
    public List<SeatTarget> playSeats(YukkuriEntity body, int limit) { return profile().surface().playSeats(this, body, limit); }
    @Override public List<SeatTarget> places(YukkuriEntity body, SeatTarget.Kind kind, int limit) {
        if (body.getUUID().equals(ownerYukkuri()) && kind != SeatTarget.Kind.CABIN) return List.of();
        if (kind == SeatTarget.Kind.BRIM) return hopStops(body).stream().map(p -> new SeatTarget(this, p, kind))
                .filter(p -> p.available(body)).limit(limit).toList();
        if (kind != SeatTarget.Kind.HEAD) return SurfaceHost.super.places(body, kind, limit);
        // The head is the anti-clipping overflow for a young that cannot get onto the brim by itself, and the largest of those takes it
        // (user 2026-11-05); one that can hop takes the brim instead, so it is never seated on the head.
        if (body.family().adult() || body.family().stage() != FamilyLife.Stage.BABY && BodyAbility.of(body).canJump()) return List.of();
        var captain = placeCarrier();
        return captain == null || !bears(body) ? List.of()
                : ParentCarry.headPlaces(captain, body, limit).stream().map(p -> new SeatTarget(this, p, kind)).toList();
    }
    @Override public SeatTarget restEntry(YukkuriEntity body) {
        if (!profile().seated() || !body.getUUID().equals(ownerYukkuri())) return restSpot(body);
        var height = support(Vec3.ZERO, body);
        return height.isEmpty() ? null : new SeatTarget(this, new Vec3(0, height.getAsDouble(), 0), SeatTarget.Kind.CABIN);
    }
    @Override public float restFacing(YukkuriEntity body) {
        return profile().seated() && body.getUUID().equals(ownerYukkuri()) ? getYRot() : body.bodyYaw();
    }
    @Override public boolean insideFloor(Vec3 local) {
        return profile().inOpening(local.x, local.z) && local.y - profile().floor() <= Occupancy.MARGIN / unit();
    }
    @Override public boolean holdsSeat(YukkuriEntity body, Vec3 local) {
        return profile().seated() && body != null && body.getUUID().equals(ownerYukkuri()) && HullSurface.onCaptainSeat(this, local);
    }
    @Override public boolean needsLevelFloor(YukkuriEntity body, Vec3 local) {
        if (!profile().seated() || local == null || !profile().inOpening(local.x, local.z) || holdsSeat(body, local)) return false;
        double floorTop = profile().floor() + behavior().seatLift(this, body) + Occupancy.MARGIN / unit();
        return local.y > floorTop || !turnable(local, body);
    }
    @Override public Vec3 levelTarget(YukkuriEntity body) {
        return profile().seated() && body.getUUID().equals(ownerYukkuri()) ? Floor.point(HullBounds.HOME.scale(1 / unit())) : Vec3.ZERO;
    }
    @Override public boolean insideFloor(YukkuriEntity body, Vec3 local) {
        if (local == null || !profile().inOpening(local.x, local.z)) return false;
        if (holdsSeat(body, local)) {
            var support = support(local, body);
            return support.isPresent() && Math.abs(local.y - support.getAsDouble()) <= Occupancy.MARGIN / unit();
        }
        return local.y - (profile().floor() + behavior().seatLift(this, body)) <= Occupancy.MARGIN / unit();
    }
    @Override public OptionalDouble turnSupport(Vec3 at, YukkuriEntity body, float yaw) {
        if (!profile().seated()) return SurfaceHost.super.turnSupport(at, body, yaw);
        return support(at, BodyFootprint.envelope(body.assetId(), body.getBbWidth() / unit(), body.getBbHeight() / unit(), Math.toRadians(yaw)));
    }
    /** Whether this body can turn a whole circle in place at {@code local} with the envelope {@link #turnSupport} turns with, within
     *  the floor margin {@code Floor.plan} allows a turn step to rise ({@link HullProfile#turnable}). Every cabin place offered to a
     *  rider is one. */
    public boolean turnable(Vec3 local, YukkuriEntity body) {
        double width = body.getBbWidth() / unit(), tall = tallOf(body);
        return profile().turnable(local.x, local.z, BodyFootprint.of(body.assetId(), width, tall, 0),
                BodyFootprint.envelope(body.assetId(), width, tall, 0), Occupancy.MARGIN / unit());
    }
    public double loadRatio() {
        return HullBounds.loadRatio(hullScale() / HullBounds.SCALE, sizes(riders(null)));
    }
    /** Every rider but the captain; a young still carried by a rider counts where it rides. */
    private List<YukkuriEntity> riders(YukkuriEntity except) {
        return getSelfAndPassengers().filter(p -> !p.getUUID().equals(ownerYukkuri()) && p != except)
                .filter(p -> p instanceof YukkuriEntity).map(p -> (YukkuriEntity) p).toList();
    }
    /** The size each body's weight is taken at. */
    private static List<Double> sizes(List<YukkuriEntity> bodies) {
        return bodies.stream().map(y -> (double) (y.growthScale() * y.getScale())).toList();
    }
    /** How the reader sees this hull loaded with {@code bodies}: the real ratio against what she makes of it ({@link LoadSense}), and
     *  the limit she accepts it within (this hat's {@link PlacedHatBehavior#loadLimit} warning line plus her margin). A hull
     *  whose limit is not below 1 is read exactly. */
    private LoadSense.Read loadRead(YukkuriEntity reader, List<YukkuriEntity> bodies) {
        return read(reader, getUUID(), behavior().loadLimit(this), hullScale() / HullBounds.SCALE, bodies);
    }
    /** The hull as its current riders load it. */
    public LoadSense.Read loadRead(YukkuriEntity reader) { return loadRead(reader, riders(null)); }

    /** Her actual load plus one child at the size she remembers on the far bank. */
    public boolean canFetch(YukkuriEntity reader, UUID child, double size) {
        var aboard = riders(null);
        var ids = new ArrayList<>(aboard.stream().map(YukkuriEntity::getUUID).toList());
        if (ids.contains(child)) return false;
        var sizes = new ArrayList<>(sizes(aboard));
        ids.add(child);
        sizes.add(size);
        return estimate(reader, behavior().loadLimit(this), hullScale() / HullBounds.SCALE, ids, sizes).accepts();
    }
    /** One read of {@code bodies} on a hull of {@code scale}; {@code hull} is her own id when the hull is the hat she would put down. */
    public static LoadSense.Read read(YukkuriEntity reader, UUID hull, double warning, double scale, List<YukkuriEntity> bodies) {
        var read = evaluateRead(reader, warning, scale, bodies);
        if (warning < 1) {
            int misses = LoadSense.misses(reader);
            long seed = LoadSense.seed(reader.getUUID(), misses, bodies.stream().map(YukkuriEntity::getUUID).toList());
            GameplayLog.limited(reader, "aquatic", "load.estimate." + Long.toHexString(seed) + "." + Math.round(read.real() * 20), 600,
                    "load estimate hat={} riders={} real={} est={} sigma={} margin={} limit={} accept={}", hull, bodies.size(),
                    String.format(Locale.ROOT, "%.3f", read.real()), String.format(Locale.ROOT, "%.3f", read.perceived()),
                    String.format(Locale.ROOT, "%.3f", read.sigma()), String.format(Locale.ROOT, "%.3f", read.margin()),
                    String.format(Locale.ROOT, "%.3f", read.limit()), read.accepts());
        }
        return read;
    }
    private static LoadSense.Read evaluateRead(YukkuriEntity reader, double warning, double scale, List<YukkuriEntity> bodies) {
        return estimate(reader, warning, scale, bodies.stream().map(YukkuriEntity::getUUID).toList(), sizes(bodies));
    }
    /** The same judgement is available for a prospective ferry load known only by remembered sizes. */
    public static LoadSense.Read estimate(YukkuriEntity reader, double warning, double scale, List<UUID> ids, List<Double> sizes) {
        double ratio = HullBounds.loadRatio(scale, sizes);
        if (warning >= 1) return new LoadSense.Read(ratio, ratio, 0, 0, warning);
        var personality = reader.life().personality();
        int misses = LoadSense.misses(reader);
        long seed = LoadSense.seed(reader.getUUID(), misses, ids);
        return LoadSense.read(ratio, warning, personality.intelligence(), personality.boldness(), personality.attachment(), misses, seed);
    }
    private String refusal(LoadSense.Read read) {
        double capacity = HullBounds.capacity(hullScale() / HullBounds.SCALE);
        return read.accepts() ? null : String.format(Locale.ROOT, "load=%.4f capacity=%.4f limit=%.4f", read.real() * capacity, capacity, read.limit() * capacity);
    }
    /** The bodies the hull would carry once this body is aboard: the riders already there plus what she brings, a young her own
     *  and a captain only the young she carries, her own body being the hull's design weight (the same exclusion
     *  {@code HullAfloat.loadChanged} makes). */
    private List<YukkuriEntity> boardingBodies(YukkuriEntity boarder) {
        var bodies = new ArrayList<>(riders(null));
        boarder.getPassengers().stream().filter(p -> p instanceof YukkuriEntity y && !y.getUUID().equals(ownerYukkuri()))
                .forEach(p -> bodies.add((YukkuriEntity) p));
        return bodies;
    }
    /** The load rule a carer's own choice follows: her young may only be put down while the hull still carries it, with what she
     *  brings aboard herself when she is not aboard yet (she puts it down from her seat). */
    @Override public String loadRefusal(YukkuriEntity carer, YukkuriEntity child) { return refusal(loadReadWith(carer, child)); }
    /** How the carer reads the hull with this young in her hold, without the shore-baby capacity reservation: used by water rescue
     *  so an unperceived swimming victim is never diverted to a bank detour by dry shore babies. */
    public LoadSense.Read directLoadRead(YukkuriEntity carer, YukkuriEntity child) {
        return loadRead(carer, directLoadBodiesFor(carer, child, true));
    }
    /** How the carer reads the hull with this young put down on it ({@link #loadRefusal}'s own read). For a non-baby boarding
     *  from dry shore, the captain reserves capacity for any perceived awake boardable BABY-stage children waiting ashore so
     *  larger juveniles cannot crowd helpless newborns off the hull. */
    public LoadSense.Read loadReadWith(YukkuriEntity carer, YukkuriEntity child) {
        return loadRead(carer, loadBodiesFor(carer, child, true));
    }
    /** Snapshot of the real load ratio (without {@code child}) and deterministic rider-set seed (with {@code child}) for
     *  {@code BoardingLoad}, computed in one pass so shore-baby reachability is never probed twice per tick. */
    public record BoardingSnapshot(double loadRatio, long seed) {}
    public BoardingSnapshot boardingSnapshot(YukkuriEntity carer, YukkuriEntity child) {
        var bodies = loadBodiesFor(carer, child, false);
        double ratio = HullBounds.loadRatio(hullScale() / HullBounds.SCALE, sizes(bodies));
        if (child != null) bodies.add(child);
        long seed = LoadSense.seed(carer.getUUID(), LoadSense.misses(carer), bodies.stream().map(YukkuriEntity::getUUID).toList());
        return new BoardingSnapshot(ratio, seed);
    }
    private record ReachKey(UUID babyId, UUID anchorId) {}
    private record BabyReach(BlockPos anchorPos, BlockPos babyPos, long until, boolean reachable) {}
    private static final int BABY_REACH_KEEP = 20;
    private final Map<ReachKey, BabyReach> shoreBabyReach = new HashMap<>();
    private List<YukkuriEntity> directLoadBodiesFor(YukkuriEntity carer, YukkuriEntity child, boolean includeChild) {
        var bodies = new ArrayList<>(riders(child));
        if (carer.getVehicle() != this) for (var p : carer.getPassengers())
            if (p instanceof YukkuriEntity y && y != child && !y.getUUID().equals(ownerYukkuri())) bodies.add(y);
        if (includeChild && child != null) bodies.add(child);
        return bodies;
    }
    private List<YukkuriEntity> loadBodiesFor(YukkuriEntity carer, YukkuriEntity child, boolean includeChild) {
        var bodies = directLoadBodiesFor(carer, child, false);
        // Never read live water/passenger state off an unperceived child; a visible water rescue or carried/riding child bypasses reservation.
        boolean childPerceived = carer == null || child != null && carer.family().headcount().perceivesNow(child);
        if (child != null && child.getVehicle() != this && child.family().stage() != FamilyLife.Stage.BABY
                && (!childPerceived || !child.isInWaterOrBubble() && !child.isPassenger()))
            bodies.addAll(reservedShoreBabies(carer, child, childPerceived, bodies));
        if (includeChild && child != null) bodies.add(child);
        return bodies;
    }
    private List<YukkuriEntity> reservedShoreBabies(YukkuriEntity carer, YukkuriEntity child, boolean childPerceived, List<YukkuriEntity> current) {
        if (carer == null || !carer.isAlive()) return List.of();
        double warning = behavior().loadLimit(this), scale = hullScale() / HullBounds.SCALE;
        var headcount = carer.family().headcount();
        var probe = new ArrayList<>(current);
        var reserved = new ArrayList<YukkuriEntity>();
        for (var baby : headcount.perceivedNow()) {
            if (probe.contains(baby) || baby.family().stage() != FamilyLife.Stage.BABY) continue;
            if (baby.isPassenger() || baby.isInWaterOrBubble() || !baby.onGround()) continue;
            if (baby.life().isSleeping() || baby.family().waitingForParent() || baby.childhood().needsNewbornCare()) continue;
            var account = headcount.account(baby.getUUID());
            if (account == Headcount.Account.HOME || account == Headcount.Account.LEFT_RETURN || account == Headcount.Account.LEFT_FINAL) continue;
            if (baby.distanceTo(this) > 16 || !reachableShoreBaby(carer, child, childPerceived, baby)) continue;
            probe.add(baby);
            if (evaluateRead(carer, warning, scale, probe).accepts()) reserved.add(baby);
            else probe.remove(probe.size() - 1);
        }
        return reserved;
    }
    /** A perceived shore baby only reserves hull capacity when the hull has a seat for it and the baby is reachable from the shore. */
    private boolean reachableShoreBaby(YukkuriEntity carer, YukkuriEntity child, boolean childPerceived, YukkuriEntity baby) {
        if (restSpot(baby) == null) return false;
        Entity anchor = !carer.isPassenger() && !carer.isInWaterOrBubble() ? carer
                : childPerceived && !child.isPassenger() && !child.isInWaterOrBubble() ? child : this;
        long now = level().getGameTime();
        var anchorPos = anchor.blockPosition();
        var babyPos = baby.blockPosition();
        var key = new ReachKey(baby.getUUID(), anchor.getUUID());
        var cached = shoreBabyReach.get(key);
        if (cached != null && now < cached.until()
                && cached.anchorPos().equals(anchorPos) && cached.babyPos().equals(babyPos))
            return cached.reachable();
        boolean reachable;
        if (anchor instanceof YukkuriEntity walker) {
            reachable = SurfaceApproach.canApproach(walker, baby.position());
        } else {
            double rim = getBbWidth() * .5 + baby.getBbWidth() * .5 + .35;
            reachable = SurfaceApproach.beside(baby, this, rim, 1.5) != null;
        }
        if (shoreBabyReach.size() > 32) shoreBabyReach.entrySet().removeIf(e -> now >= e.getValue().until());
        shoreBabyReach.put(key, new BabyReach(anchorPos, babyPos, now + BABY_REACH_KEEP, reachable));
        return reachable;
    }
    @Override public void loadChanged(YukkuriEntity body, String event) { behavior().loadChanged(this, body, event); }
    @Override public OptionalDouble support(Vec3 local, BodyFootprint body) {
        if (upsideDown()) return OptionalDouble.empty();
        double height = profile().support(local.x, local.z, body);
        return Double.isFinite(height) ? OptionalDouble.of(height) : OptionalDouble.empty();
    }
    @Override public boolean room(YukkuriEntity body, Vec3 local, double top, float yaw) {
        return profile().surface().room(this, body, local, top, yaw);
    }
    @Override public boolean stepRoom(YukkuriEntity body, Vec3 from, Vec3 to) {
        return profile().surface().stepRoom(this, body, from, to);
    }
    boolean shapedRoom(YukkuriEntity body, Vec3 local, double top, float yaw) {
        return clear(Floor.shape(this, body, yaw), local, body, Math.max(0, top-local.y-tallOf(body)));
    }
    /** Room after one body reaches a proposed stand; uses the same shaped overlap as actual riders. */
    public boolean room(BodyFootprint body,Vec3 at,YukkuriEntity mover,Vec3 stand,float yaw){
        var p=frame().toLocal(stand);
        return clear(body,at,mover,0)&&!body.overlaps(at.x,at.y,at.z,shape(mover,yaw),p.x,p.y,p.z,ROOM_SLACK);
    }
    private boolean clear(BodyFootprint body, Vec3 at, Entity except, double rise) {
        for (var other : getPassengers()) if (other != except && other instanceof YukkuriEntity y) {
            var p = riders.local(y.getUUID());
            if (body.overlaps(at.x, at.y, at.z, shape(y), p.x, p.y, p.z, ROOM_SLACK, rise)) return false;
        }
        return true;
    }
    /** Squeezed off this hat a moment ago: it does not bear it again yet, so no contact seats it here. */
    boolean cooling(YukkuriEntity body) {
        Long until = reseat.get(body.getUUID());
        if (until == null) return false;
        if (level().getGameTime() < until) return true;
        reseat.remove(body.getUUID());
        return false;
    }
    /** No rider's footprint but {@code except}'s overlaps this one (hat units,
     *  circles and heights). */
    public boolean clear(Disc foot, Entity except) {
        for (var other : getPassengers()) if (other != except && other instanceof YukkuriEntity y) {
            var p = riders.local(y.getUUID());
            if (shape(y).overlaps(p.x,p.y,p.z,foot,ROOM_SLACK)) return false;
        }
        return true;
    }
    /** The tilt the walk grid's heights are taken at, in steps of this many degrees (part of its cache key). */
    private static final float GRID_TILT = 2;
    /** Spec 6's walk grid, centred on the hat over its brim's reach, sampled lazily so world blocks and riders are always read live. */
    public HeightGrid walkGrid(YukkuriEntity walker, boolean aroundRiders) {
        double foot = Occupancy.foot(walker.getBbWidth());
        float roll = Math.round(roll() / GRID_TILT) * GRID_TILT, pitch = Math.round(pitch() / GRID_TILT) * GRID_TILT;
        return sampleGrid(foot, roll, pitch, walker, aroundRiders);
    }
    /** Cells of min(GRID_CELL, the foot radius) in hat units and at least 8 across the opening; each cell's height is the floor
     *  under that foot raised to world-up at this tilt, so a slope counts toward the step a walker can take. Cells that collide with
     *  world blocks, or with another rider when routing around riders, are unsupported. */
    private HeightGrid sampleGrid(double foot, float roll, float pitch, YukkuriEntity walker, boolean aroundRiders) {
        float[] o = profile().opening(), brim = profile().brim();
        double feet = foot / unit(), cell = Math.min(Math.min(GRID_CELL / unit(), feet), Math.min(o[1] - o[0], o[3] - o[2]) / 8);
        var tilt = new HostFrame(Vec3.ZERO, 1, 0, roll, pitch);
        var live = frame();
        int nx = (int) Math.ceil(2 * brim[0] / cell), nz = (int) Math.ceil(2 * brim[1] / cell);
        double x0 = -nx * cell / 2, z0 = -nz * cell / 2;
        var room = aroundRiders ? profile().surface().roomAt(this, walker) : null;
        return HeightGrid.lazy(x0, z0, x0 + (nx - .5) * cell, z0 + (nz - .5) * cell, cell, (x, z) -> {
            var height = support(new Vec3(x, 0, z), walker);
            if (height.isEmpty()) return Double.NaN;
            var at = new Vec3(x, height.getAsDouble(), z);
            if (room != null && !room.test(at) || !Motor.clearAt(walker, live.toWorld(at))) return Double.NaN;
            return tilt.toWorld(at).y;
        });
    }
    /** The brim's top edge in 24 directions, through the current frame so a placed yaw is included. */
    private HullProfile rimForm;
    private final Map<HostFrame,List<Vec3>> rims=new LinkedHashMap<>(4,.75f,true) {
        @Override protected boolean removeEldestEntry(Map.Entry<HostFrame,List<Vec3>> entry){return size()>4;}
    };
    @Override public List<Vec3> rim() { return rim(frame()); }
    public boolean blocksWalking(double feetY) { return profile().blocksWalking(feetY, rim().stream().mapToDouble(p -> p.y).max().orElseThrow()); }
    public List<Vec3> rim(HostFrame pose) {
        if(rimForm!=profile()){rims.clear();rimForm=profile();}
        return rims.computeIfAbsent(pose,p->profile().rimPoints().stream().map(v->p.toWorld(new Vec3(v.x(),v.y(),v.z()))).toList());
    }
    /** Named places, hat units: the middle of the cavity, and the brim edge on the owner's side. Targets only. */
    @Override public Map<String, Vec3> spots() {
        var out = new LinkedHashMap<String, Vec3>();
        out.put("centre", new Vec3(0, profile().surface(0, 0), 0));
        double dx = 0, dz = -1;
        var owner = owner();
        if (owner != null) {
            var local = toLocal(owner.position());
            double length = Math.hypot(local.x, local.z);
            if (length > 1e-6) { dx = local.x / length; dz = local.z / length; }
        }
        double reach = Math.max(0, profile().reach(Math.atan2(dz, dx)) - .125);
        out.put("exit", new Vec3(dx * reach, profile().surface(dx * reach,dz * reach), dz * reach));
        return Map.copyOf(out);
    }
    /** The cavity's own floor and brim heights (hat units) and, as its radius, the authored brim extent. */
    @Override public Container container() {
        if (container == null || containerUnit != unit()) {
            double radius=Math.min(profile().reach(0),profile().reach(Math.PI/2))*unit();
            container = new HostContainer(this, new FloorShape.Circle(radius), profile().floor(), profile().rimY());
            containerUnit = unit();
        }
        return container;
    }
    @Override public Riders riders() { return riders; }
    @Override public boolean steady() { return state() != State.RESCUED && behavior().steady(this); }
    /** A rider the hull keeps dry (the behaviour decides: afloat, upright, its brim above the water). */
    @Override public boolean shelters(YukkuriEntity body) { return behavior().shelters(this, body); }
    @Override public boolean capsized() { return upsideDown(); }
    @Override public boolean right(YukkuriEntity by, double progress, String cause) { return behavior().right(this, by, progress, cause); }
    @Override public void stopRight(YukkuriEntity by) { behavior().stopRight(this, by); }
    @Override public boolean thrust(YukkuriEntity by, Vec3 drive, float turn) { return behavior().thrust(this, by, drive, turn); }
    @Override public boolean drivable() { return behavior().drivable(this); }
    @Override public boolean holds(Item item) { return kit().is(item) || behavior().holds(this, item); }
    /** The stick it keeps, or empty. */
    public ItemStack kit() { return kit.contents().orElse(ItemStack.EMPTY); }
    /** Keeps one stick (picked up by its owner): true when it had none. */
    public boolean stow(ItemStack one) {
        if (one.isEmpty() || level().isClientSide || !kit.acquire(one.copyWithCount(1))) return false;
        GameplayLog.event(this, "hat", "kit stowed item={} owner={}", one.getItem(), ownerYukkuri());
        return true;
    }
    /** Forced spill, including when the hull itself is destroyed. */
    public void dropKit(Vec3 at, Vec3 v, String cause) {
        if (kit.isEmpty() || level().isClientSide) return;
        var stack = kit();
        kit.consume();
        spawnKit(stack, at, v, cause);
    }

    /** A reversible handoff only completes once the dropped kit exists. */
    public boolean releaseKit(Vec3 at, Vec3 v, String cause) {
        return kit.isEmpty() || kit.release(stack -> spawnKit(stack, at, v, cause));
    }

    private boolean spawnKit(ItemStack stack, Vec3 at, Vec3 v, String cause) {
        if (ItemContact.release(this, stack, at, v) == null) {
            GameplayLog.limited(this, "hat", "kit_drop_refused", 200, "kit drop refused cause={} at={} item={}", () -> new Object[]{
                        cause, GameplayLog.at(at), stack.getItem()});
            return false;
        }
        GameplayLog.event(this, "hat", "kit dropped cause={} at={} spawned=true", cause, GameplayLog.at(at));
        return true;
    }
    @Override public boolean isPushable() { return !isRemoved() && behavior().pushable(this); }
    /** No vanilla soft push: afloat the behaviour's own contact pass is the one place bodies and the hull are separated. */
    @Override public void push(Entity other) {}
    /** How far (blocks) a running unload is looked for when {@link #unloadRequested(YukkuriEntity)} derives its answer. */
    private static final double UNLOAD_RANGE = 16;
    @Override public boolean unloadRequested(YukkuriEntity child) { asked(); return child != null && unloadTargets.contains(child.getUUID()); }
    @Override public boolean attended() { asked(); return attendWanted; }
    /** What the yukkuri this near run on this hat now, outer or innermost {@code HostIntent}: per-child unload asks, or only attending
     *  its young; read once a tick (derived, never stored). Only the cradle's young are asked by intent. */
    private void asked() {
        long now = level().getGameTime();
        if (unloadTick == now) return;
        unloadTick = now;
        unloadTargets.clear();
        attendWanted = false;
        if (level().isClientSide) return;
        for (var body : level().getEntitiesOfClass(YukkuriEntity.class, getBoundingBox().inflate(UNLOAD_RANGE))) {
            if (!(body.motor().owner() instanceof IntentRunner runner) || !runner.active()) continue;
            for (var intent : new Intent[]{runner.intent(), runner.innermost().intent()})
                if (intent instanceof HostIntent onHost && onHost.host().entity() == this) {
                    var target = onHost.unloadTarget();
                    if (target != null) unloadTargets.add(target); else attendWanted = true;
                }
        }
    }
    /** The local spot with its height set to the hat surface under these feet, when there is one. */
    Vec3 snapped(Vec3 local, YukkuriEntity body) {
        var height = support(local, body);
        return height.isPresent() ? new Vec3(local.x, height.getAsDouble(), local.z) : local;
    }
    private double footOf(YukkuriEntity body) { return Occupancy.foot(body.getBbWidth()) / unit(); }
    /** The body's height in hat units. */
    private double tallOf(Entity body) { return body.getBbHeight() / unit(); }
    /** The spot this rider stands on (hat units), or null when there is none: the server table, the client sync slot. */
    private Riders.Spot riderPlace(Entity passenger) {
        return level().isClientSide ? Riders.readSync(entityData.get(RIDERS)).get(passenger.getId())
                : riders.spot(passenger.getUUID());
    }
    /** Writes the rider table's sync slot at most once a tick, and only when a spot changed. */
    private void syncRiders() {
        if (!riders.dirty()) return;
        var tag = riders.syncTag(this::riderEntityId);
        entityData.set(RIDERS, tag);
        // A spot whose body is not attached yet stays dirty, so it is sent once the passenger link exists.
        if (tag.getAllKeys().size() == riders.size()) riders.clearDirty();
    }
    private Integer riderEntityId(UUID id) {
        for (var p : getPassengers()) if (p.getUUID().equals(id)) return p.getId();
        return null;
    }
    /** Supported receiver candidates, centre first then concentric rings; occupancy is checked by qualification. */
    public List<Vec3> hollowPlaces(FamilyData.BirthKind kind, FamilyData.Child child) {
        return profile().surface().hollowPlaces(this, kind, child);
    }
    List<Vec3> cavityPlaces(FamilyData.BirthKind kind, FamilyData.Child child) {
        var size=LiveBirthGeometry.unbornDimensions(kind,child);
        var body=BodyFootprint.of(SubspeciesLife.assetId(child.variant,child.subspeciesFlags),size.width()/unit(),size.height()/unit(),0);
        var centre=spots().get("centre");
        return FloorSearch.spots(profile()::support, profile().floor(), Occupancy.MARGIN / unit(), body,
                Floor.others(this, null), new Vec(centre.x, centre.y, centre.z),
                Math.hypot(profile().brim()[0],profile().brim()[1]), true, ROOM_SLACK, Integer.MAX_VALUE).stream()
                .map(p -> frame().toWorld(new Vec3(p.x(),p.y(),p.z())))
                .filter(p -> catches() || Occupancy.at(container(),p,size.width(),true)==Occupancy.INSIDE_SUPPORTED).toList();
    }
    /** I2: the rider table's keys are this host's passengers. A mismatch is reported, never "fixed" by moving a body. */
    private void checkRiders(YukkuriEntity subject) {
        if (level().isClientSide) return;
        var keys = riders.keys();
        for (var p : getPassengers()) if (!keys.contains(p.getUUID())) {
            if (p instanceof YukkuriEntity y) Motor.invariant(y, "I2", "rider spot missing for passenger " + p.getUUID());
            return;
        }
        for (var id : keys) if (getPassengers().stream().noneMatch(p -> p.getUUID().equals(id))) {
            Motor.invariant(subject, "I2", "rider spot without passenger " + id);
            return;
        }
    }

    // ---------------------------------------------------------------- bodies, authority and admission
    /** The owner's own acknowledged young (as mother or father), not yet adult and not being driven out. */
    public boolean young(YukkuriEntity y) {
        UUID owner = ownerYukkuri();
        if (owner == null || y.family().adult()) return false;
        if (!owner.equals(y.family().mother()) && !owner.equals(y.family().father())) return false;
        if (level() instanceof ServerLevel server) {
            if (!FamilyData.get(server).acknowledgesChild(owner, y.getUUID())) return false;
            if (owner.equals(y.drivenOut().driver())) return false;
        }
        return true;
    }
    /** Physical boarding authority: the birth family of the owner, and only while the load still carries the young boarding herself
     *  (a young a carer holds is weighed by that carer's own placement instead). A cradle grants no other relation. */
    public boolean admits(YukkuriEntity child) {
        return child != null && !child.family().adult() && young(child) && boardingRefusal(child) == null;
    }
    /** Why this hull does not take a body that climbs aboard by her own means: the over-capacity detail, or null while it carries
     *  what she brings ({@link #boardingBodies}). The captain is weighed too: she does not climb onto a hull she reads as too full for her margin.
     *  A young's boarding is the captain's own choice. */
    @Override public String boardingRefusal(YukkuriEntity body) {
        if (body.getVehicle() instanceof YukkuriEntity) return null;
        if (body.getUUID().equals(ownerYukkuri())) return refusal(loadRead(body, boardingBodies(body)));
        var captain = placeCarrier();
        return captain == null ? null : loadRefusal(captain, body);
    }
    public int youngAboard() { return (int) getPassengers().stream().filter(p -> !p.getUUID().equals(ownerYukkuri())).count(); }
    @Override protected void addPassenger(Entity passenger) {
        super.addPassenger(passenger);
        if (level().isClientSide || !(passenger instanceof YukkuriEntity y)) return;
        // The riders table is the only place a body has aboard; a spot loaded from NBT is kept as saved.
        // A spot already in the table is a rider read back from the save, not one that just boarded.
        boolean boarded = !riders.contains(y.getUUID());
        if (boarded)
            Motor.spot(this, y, profile().surface().boarded(this, y), Mth.wrapDegrees(y.getYRot() - getYRot()), "boarded");
        if (boarded) updateCompany(y, true);
        if (boarded) GameplayLog.event(this, "hat", "boarded rider={} own={} riders={} owner={}", y.getUUID(), y.getUUID().equals(ownerYukkuri()),
                getPassengers().size(), ownerYukkuri());
    }
    @Override protected void removePassenger(Entity passenger) {
        super.removePassenger(passenger);
        if (level().isClientSide) return;
        riders.remove(passenger.getUUID());
        if (!isRemoved() && !passenger.isRemoved() && passenger instanceof YukkuriEntity y) updateCompany(y, false);
        checkRiders(passenger instanceof YukkuriEntity y ? y : null);
        if (!isRemoved() && !passenger.isRemoved()) GameplayLog.event(this, "hat", "left rider={} at={} riders={} owner={}", passenger.getUUID(),
                GameplayLog.at(passenger.position()), getPassengers().size(), ownerYukkuri());
    }

    private void updateCompany(YukkuriEntity rider, boolean boarded) {
        var captain = owner();
        if (captain == rider) rider.family().headcount().look();
        else CompanionMemory.changedCompany(rider, false, !boarded && captain != null && hasPassenger(captain) ? captain : null);
    }

    // ---------------------------------------------------------------- riders and the surface
    public List<Entity> youngPassengers() { return getPassengers().stream().filter(p -> !p.getUUID().equals(ownerYukkuri())).toList(); }
    public UUID ownerYukkuri() { return entityData.get(OWNER).orElse(null); }
    @Override public Vec3 getDismountLocationForPassenger(LivingEntity passenger){
        // Motor.dismount keeps the body where its feet actually are; vanilla's relocation to the hull centre would teleport it.
        if (Motor.DISMOUNTING.get()) return passenger.position();
        return super.getDismountLocationForPassenger(passenger);
    }
    @Override public boolean isPickable() { return !isRemoved(); }
    /** The thin hull box is its own aim target: only an empty land cradle is widened, so no inflated afloat volume hides the
     *  bodies aboard it from a click. */
    @Override public float getPickRadius() { return catches() && !isVehicle() ? .4f : 0; }
    public boolean isCradle() { return state() == State.CRADLE; }
    /** Set down by its owner to catch young, on the ground; afloat it is her boat (PlacedHatBehavior.catches). */
    public boolean catches() { return isCradle() && behavior().catches(this); }
    @Override protected boolean canAddPassenger(Entity passenger) { return passenger instanceof YukkuriEntity y && bears(y); }
    /** One admission predicate: its owner's own young, and the owner herself on her boat (not on the catch she sets down, not
     *  while it lies crown up), none squeezed off it a moment ago. Where it stands and whether that spot is free is the
     *  contact's, the climb's or the squeeze's. */
    @Override public boolean bears(YukkuriEntity y) {
        if (state() == State.RESCUED || y == null || upsideDown()) return false;
        return profile().surface().bears(this, y);
    }
    @Override public LivingEntity getControllingPassenger() {
        for (var p : getPassengers()) if (p instanceof YukkuriEntity y && y.getUUID().equals(ownerYukkuri())) return y;
        return null;
    }
    @Override protected void positionRider(Entity passenger, MoveFunction move) {
        // Server and client use the same saved/synced rider coordinates.
        if (!hasPassenger(passenger)) return;
        var place = riderPlace(passenger);
        if (place == null) return;
        var at = frame().toWorld(place.local());
        move.accept(passenger, at.x, at.y, at.z);
        Motor.riderFacing(passenger, getYRot() + place.yaw());
    }

    // ---------------------------------------------------------------- custody
    /** The placed hat this owner rides or has set down; a pure read of her {@code HatCustody}. */
    public static PlacedHatEntity find(YukkuriEntity y) {
        if (y.getVehicle() instanceof PlacedHatEntity placed && placed.ownsPhysicalHat(y)) return placed;
        return owned(y);
    }
    /** The hat her custody names while it is set down, if it is loaded; no scan, no side effect. */
    private static PlacedHatEntity owned(YukkuriEntity y) {
        if (!(y.level() instanceof ServerLevel server)) return null;
        UUID id = y.life().custody().boat();
        return id != null && server.getEntity(id) instanceof PlacedHatEntity placed && placed.ownsPhysicalHat(y) ? placed : null;
    }
    public boolean ownsPhysicalHat(YukkuriEntity actor){
        return actor != null && actor.getUUID().equals(ownerYukkuri()) && actor.life().matchesAccessory(ownerYukkuri(),accessoryToken);
    }
    /** Put the hat back on: it must be empty and its owner beside it. */
    public boolean retrieve(YukkuriEntity owner) {
        if (level().isClientSide || !owner.getUUID().equals(ownerYukkuri()) || !behavior().retrievable(this, owner) || owner.distanceToSqr(this) > 16)
            return false;
        if (!getPassengers().isEmpty()) return false;
        var custody = owner.life().custody();
        if (!kit.isEmpty() && !custody.kit().isEmpty()
                && (!owner.life().matchesAccessory(ownerYukkuri(), accessoryToken)
                    || !releaseKit(owner.position(), Vec3.ZERO, "retrieve_full"))) return false;
        if (!owner.life().returnAccessory(ownerYukkuri(), accessoryToken, null)) return false;
        owner.headwear().receiveAccessoryState(accessory.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag());
        custody.reclaimKit(kit);
        release("retrieved");
        state(State.RESCUED); return true;
    }
    /** What every behaviour keeps for this hat falls out where it lies, as real items (taken back, or destroyed). */
    private void release(String cause) {
        for (var held : instances.values()) held.release(this, cause);
    }
    /** An empty hull becomes its one physical accessory item, retaining its type and wear even while its owner is unloaded. */
    public void dropAsItem(String cause) {
        var owner = owner();
        var stack = accessory;
        var drop = ModRandom.created(new ItemEntity(level(), getX(), getY(), getZ(), stack), getRandom());
        Motor.velocity(drop, getDeltaMovement(), cause);
        drop.setDefaultPickUpDelay();
        if (!level().addFreshEntity(drop)) {
            GameplayLog.limited(this, "hat", "refused.item_spawn", 200, "pickup refused reason=item_spawn_failed owner={}", () -> new Object[]{ownerYukkuri()});
            return;
        }
        if (owner != null && ownsPhysicalHat(owner)) owner.life().removeAccessory(cause);
        else if (owner == null && ownerYukkuri() != null) YukkuriWorldData.get((ServerLevel)level()).accessoryTransferred(ownerYukkuri(), accessoryToken, drop.getUUID());
        accessory = ItemStack.EMPTY;
        GameplayLog.event(this, "hat", "pickup cause={} item={} count=1 owner={} inverted={}", cause, stack.getItem(), ownerYukkuri(), upsideDown());
        discard();
    }
    /** Destroyed (killed or discarded, a taken-back hat included) it drops what it held; unloaded to its chunk it keeps it saved. */
    @Override public void remove(RemovalReason reason) {
        if (!level().isClientSide && reason.shouldDestroy()) { release("removed"); dropKit(position(), getDeltaMovement(), "removed"); }
        super.remove(reason);
    }

    /**
     * The one way a catching hat comes into the world: an empty upside-down hat set down by its Marisa owner's braid on dry
     * ground. Every failure is logged with its real reason and leaves the hat on her head, so the delivery goes on without it.
     */
    public static PlacedHatEntity setDown(YukkuriEntity owner, Vec3 at, float yaw, HatGeometry.Role role) {
        if (!(owner.level() instanceof ServerLevel level)) return null;
        if (owner.getVariant() != YukkuriVariant.MARISA) return refusePlacement(owner, at, "not_marisa", "");
        if (!owner.isAlive()) return refusePlacement(owner, at, "not_alive", "");
        var blocked = placerBlock(owner);
        if (blocked != null) return refusePlacement(owner, at, blocked, "");
        if (!owner.life().hasAccessory()) return refusePlacement(owner, at, "no_accessory", "");
        if (owner.life().custody().custodied()) return refusePlacement(owner, at, "existing_hat", "");
        var spot = BlockPos.containing(at);
        if (!level.hasChunkAt(spot)) return refusePlacement(owner, at, "spot_unloaded", spot.toShortString());
        // Open water carries a hat set down on it (it floats, PlacedHatBehavior); a catch on land asks HatProp.fits for dry ground.
        boolean water = level.getFluidState(spot).is(FluidTags.WATER) && level.getFluidState(spot.above()).isEmpty();
        if (water && !PlacedHatBehavior.waterFits(level, at, HatGeometry.wornForm(owner), HatScale.of(owner)))
            return refusePlacement(owner, at, "not_carried_water", spot.toShortString());
        if (!water && !level.getFluidState(spot).isEmpty()) return refusePlacement(owner, at, "spot_in_fluid", spot.toShortString());
        if (!water && !level.getBlockState(spot.below()).isFaceSturdy(level, spot.below(), Direction.UP))
            return refusePlacement(owner, at, "no_sturdy_floor", spot.below().toShortString() + " " + level.getBlockState(spot.below()).getBlock());
        var hat = ModEntities.PLACED_HAT.get().create(level);
        if (hat == null) return refusePlacement(owner, at, "entity_creation_failed", "");
        hat.setUUID(ModRandom.identity(owner.getRandom()));
        ModRandom.seedEntity(hat);
        hat.setYRot(yaw);
        hat.formId(HatGeometry.wornForm(owner).id());
        hat.syncHullScale(HatScale.of(owner));
        // A round hull hangs its keel below its origin: on the ground it stands on the keel.
        double lift = !water && hat.profile().seated() ? -HullBounds.KEEL * hat.hullScale() / HullBounds.SCALE : 0;
        hat.setPos(at.x, water ? spot.getY() + level.getFluidState(spot).getHeight(level, spot) : spot.getY() + lift, at.z);
        hat.setYRot(yaw);
        hat.launchRole(role);
        hat.formId(HatGeometry.wornForm(owner).id());
        hat.syncHullScale(HatScale.of(owner));
        hat.syncOwner(Optional.of(owner.getUUID()));
        hat.syncAccessoryIdentity(owner);
        hat.state(State.CRADLE);
        if (!level.addFreshEntity(hat)) return refusePlacement(owner, at, "entity_add_failed", "");
        hat.launchToken(owner.life().stowAccessory(hat.getUUID()));
        if (hat.launchToken() == null) {
            owner.life().returnAccessory(owner.getUUID(), null, null);
            hat.discard();
            return refusePlacement(owner, at, "accessory_transfer_failed", "");
        }
        owner.life().custody().deployKit(hat.kit);
        GameplayLog.event(owner, "hat", "placed owner={} hat={} at={} yaw={} scale={} hullBox={} form={} role={} water={} kit={}",
                owner.getUUID(), hat.getUUID(), hat.position(), yaw, hat.hullScale(), hat.getBoundingBox(), hat.formId(), role, water, hat.kit().getItem());
        return hat;
    }
    /**
     * A player sets an aquatic hat item down on open water: the same water check as her own set-down, an empty hull with no
     * captain and no custody. The item's stack stays in the hull (its wear, size and the individual it left), so taking the hull
     * back or an owner recognising it ({@link #recognisedBy}) loses nothing. Null with {@link #lastRefusal} when the water does not fit.
     */
    public static PlacedHatEntity setDownFromItem(ServerLevel level, ItemStack item, Player by, Vec3 at, float yaw) {
        return placeFromItem(level, item, at, yaw, by.getRandom(), by.getUUID(), null);
    }
    /** Place an aquatic hat item without a player (e.g. left floating where its wearer's remains dissolved in water). */
    public static PlacedHatEntity setDownFromItem(ServerLevel level, ItemStack item, Vec3 at, float yaw, RandomSource random, String placer) {
        return placeFromItem(level, item, at, yaw, random, null, placer);
    }
    private static PlacedHatEntity placeFromItem(ServerLevel level, ItemStack item, Vec3 at, float yaw,
                                                 RandomSource random, UUID playerId, String placer) {
        var kind = ModItems.aquaticHatKind(item);
        var form = HullProfile.of(kind.hullForm());
        float scale = AccessoryItem.scaleOf(item);
        var spot = BlockPos.containing(at);
        if (!PlacedHatBehavior.waterFits(level, at, form, scale)) {
            lastRefusal = "not_carried_water " + spot.toShortString();
            GameplayLog.world(level, "hat", "hat refused reason=not_carried_water by={} at={} item={}",
                    playerId != null ? playerId : placer, GameplayLog.at(at), item.getItem());
            return null;
        }
        var hat = ModEntities.PLACED_HAT.get().create(level);
        hat.setUUID(ModRandom.identity(random));
        ModRandom.seedEntity(hat);
        hat.formId(form.id());
        hat.syncHullScale(scale);
        hat.setPos(at.x, spot.getY() + level.getFluidState(spot).getHeight(level, spot), at.z);
        hat.setYRot(yaw);
        hat.launchRole(HatGeometry.Role.SELF);
        hat.accessory = item.copyWithCount(1);
        hat.syncAccessoryDamage();
        hat.state(State.CRADLE);
        if (!level.addFreshEntity(hat)) {
            lastRefusal = "entity_add_failed";
            return null;
        }
        if (playerId != null) GameplayLog.event(hat, "hat", "placed by_player={} hat={} at={} scale={} form={} item_owner={}", playerId, hat.getUUID(),
                GameplayLog.at(hat.position()), hat.hullScale(), hat.formId(), AccessoryItem.ownerOf(hat.accessory));
        else GameplayLog.event(hat, "hat", "placed by={} hat={} at={} scale={} form={} item_owner={}", placer, hat.getUUID(),
                GameplayLog.at(hat.position()), hat.hullScale(), hat.formId(), AccessoryItem.ownerOf(hat.accessory));
        return hat;
    }

    /**
     * An empty hull a player set down from an item that left this individual: seeing it, the individual knows it for its own and
     * it is its set-down hat again (custody back on this hull, so the ordinary reclaim runs). Only a hatless owner whose hat is lost
     * knows it; anyone else sees a hat. False when nothing changed.
     */
    public boolean recognisedBy(YukkuriEntity y) {
        if (level().isClientSide || !recognisableBy(y)) return false;
        var token = y.life().redeployAccessory(getUUID());
        if (token == null) return false;
        accessoryToken = token;
        syncOwner(Optional.of(y.getUUID()));
        GameplayLog.event(y, "hat", "recognised own placed hat hat={} at={} token={}", getUUID(), GameplayLog.at(position()), token);
        return true;
    }
    /** Pure: an empty hull without an owner that this hatless individual would know for its own on seeing it. */
    public boolean recognisableBy(YukkuriEntity y) {
        return !isRemoved() && ownerYukkuri() == null && state() != State.RESCUED && getPassengers().isEmpty()
                && y.getUUID().equals(AccessoryItem.ownerOf(accessory)) && AccessoryItem.matchesRecipient(y, accessory)
                && y.headwear().state() == Headwear.State.OFF;
    }
    /** Why this Marisa cannot take her hat off and set it down from where she is, or null: held in another body's arms, riding
     *  something that is not a steady hull (a guest standing on a steady hull may), or in the air. */
    public static String placerBlock(YukkuriEntity owner) {
        if (owner.getVehicle() instanceof YukkuriEntity) return "held";
        if (owner.isPassenger() && !(owner.getVehicle() instanceof SurfaceHost host && host.steady())) return "unsupported";
        return Floor.standing(owner) ? null : "airborne";
    }
    /** The reason and detail of the last placement {@link #setDown} refused, for a caller that must tell its own player why. */
    private static String lastRefusal = "none";
    public static String lastRefusal() { return lastRefusal; }
    private static PlacedHatEntity refusePlacement(YukkuriEntity owner, Vec3 at, String reason, String detail) {
        lastRefusal = detail.isEmpty() ? reason : reason + " " + detail;
        GameplayLog.limited(owner, "headwear", "hat.refused." + reason, 200,
                "hat refused reason={} detail={} at={} distanceSquared={} accessory={} custody={}", () -> new Object[]{
                    reason, detail, at, owner.distanceToSqr(at), owner.life().hasAccessory(), owner.life().custody().state()});
        return null;
    }

    // ---------------------------------------------------------------- identity and wear
    private void syncAccessoryIdentity(YukkuriEntity owner) {
        accessory = new ItemStack(ModItems.accessoryFor(owner));
        AccessoryItem.markSource(accessory, owner);
        syncAccessoryDamage();
    }
    private void syncAccessoryDamage() {
        entityData.set(HULL_DAMAGE, accessory.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getInt("HatDamage"));
    }
    public int hullDamage() { return entityData.get(HULL_DAMAGE); }
    public State state() { return State.values()[Mth.clamp(entityData.get(STATE), 0, State.values().length-1)]; }
    public void state(State next) { entityData.set(STATE, next.ordinal()); }
    /** The hat's size, the same in every form (HatScale). */
    public float hullScale() { return entityData.get(SCALE); }
    /** Its behaviour carries it on water now (the immersed hull box, not a hat lying dry). */
    public boolean afloat() { return entityData.get(AFLOAT); }
    public YukkuriEntity owner() {
        return ownerYukkuri() != null && level() instanceof ServerLevel server && server.getEntity(ownerYukkuri()) instanceof YukkuriEntity y ? y : null;
    }

    @Override public InteractionResult interact(Player player, InteractionHand hand) {
        GameplayLog.detail(this,"hat.use."+getUUID()+"."+player.getUUID()+"."+hand,20,
                "hat use received player="+player.getUUID()+" hand="+hand+" empty="+player.getItemInHand(hand).isEmpty()
                        +" state="+state()+" distanceSqr="+player.distanceToSqr(this)+" spectator="+player.isSpectator());
        if (hand != InteractionHand.MAIN_HAND)
            return playerInteractionResult(player,hand,"off_hand",false,InteractionResult.PASS);
        if (player.distanceToSqr(this) > 36)
            return playerInteractionResult(player,hand,"out_of_reach",false,InteractionResult.PASS);
        // A body the look reaches through the opening takes the click, the way it would take it without the hull around it.
        var lookedAt = lookedAt(player);
        if (lookedAt != null) {
            var body = lookedAt.interact(player, hand);
            if (body.consumesAction()) return playerInteractionResult(player,hand,"body",true,body);
        }
        var held = player.getItemInHand(hand);
        // Food goes into the hollow (or is refused with its reason); empty hands and anything else rock a hat that rocks.
        if (!held.isEmpty() && behavior().store(this, held, player))
            return playerInteractionResult(player,hand,"store",true,InteractionResult.sidedSuccess(level().isClientSide));
        if (behavior().shake(this, player))
            return playerInteractionResult(player,hand,"shake",true,InteractionResult.sidedSuccess(level().isClientSide));
        if (!held.isEmpty())
            return playerInteractionResult(player,hand,"cradle_requires_empty_hand",false,InteractionResult.PASS);
        if (!level().isClientSide) {
            var message = behavior().statusMessage(this);
            if (message != null) player.displayClientMessage(Component.literal(message), true);
            else {
                var keeper=owner();
                player.displayClientMessage(Component.literal("接生帽：幼体 "+youngPassengers().size()+"；"
                        +(keeper==null?"帽主未在加载范围内":keeper.family().birthDuty()?"正在接生或安置幼体":"等待帽主接回")),true);
            }
        }
        return playerInteractionResult(player,hand,behavior().statusMessage(this)!=null?"hull_status":"cradle_status",true,InteractionResult.sidedSuccess(level().isClientSide));
    }
    /** Record the executed branch and its real result, including consumed clicks that produced no physical change. */
    private InteractionResult playerInteractionResult(Player player,InteractionHand hand,String action,boolean applied,InteractionResult result){
        if(!level().isClientSide)GameplayLog.limited(this,"interaction","hat_use."+hand,20,
                "hat use result player={} hand={} action={} applied={} result={} state={} empty={} distanceSqr={} passengers={}", () -> new Object[]{
                    player.getUUID(),hand,action,applied,result,state(),player.getItemInHand(hand).isEmpty(),player.distanceToSqr(this),
                    getPassengers().size()});
        return result;
    }

    /** The body aboard that the player's own look reaches directly: riders on the brim or above the opening (y >= 0) are
     *  hit from any angle; riders tucked inside the hollow (y < 0) only when the look enters through the opening, never through
     *  the outer bowl cloth. */
    private Entity lookedAt(Player player) {
        var from = player.getEyePosition();
        var end = from.add(player.getViewVector(1).scale(player.entityInteractionRange()));
        var pose = frame();
        var eye = pose.toLocal(from);
        var ray = pose.toLocal(end).subtract(eye);
        boolean throughOpening = false;
        if (Math.abs(ray.y) >= 1e-9) {
            double crossing = -eye.y / ray.y;
            if (crossing >= 0 && crossing <= 1) {
                var mouth = eye.add(ray.scale(crossing));
                throughOpening = profile().inOpening(mouth.x, mouth.z);
            }
        }
        var bodies = new ArrayList<Entity>();
        for (var passenger : getPassengers()) if (passenger instanceof YukkuriEntity) {
            bodies.add(passenger);
            bodies.addAll(passenger.getPassengers());
        }
        Entity found = null;
        double nearest = Double.MAX_VALUE;
        for (var body : bodies) {
            var hit = body.getBoundingBox().clip(from, end);
            if (hit.isEmpty()) continue;
            var hitAt = hit.get();
            if (!HullBounds.riderHitVisible(throughOpening, pose.toLocal(hitAt).y)) continue;
            double distance = from.distanceToSqr(hitAt);
            if (distance < nearest) { nearest = distance; found = body; }
        }
        return found;
    }

    /** A player's blow: a body its look reaches through the opening takes it exactly as a hit on that body, otherwise the
     *  cloth does, and an empty floating hull rocks until it becomes its item ({@link PlacedHatBehavior#hit}). */
    @Override public boolean hurt(DamageSource source, float amount) {
        if (level().isClientSide || isRemoved() || !(source.getEntity() instanceof Player player)) return false;
        var aimed = lookedAt(player);
        if (aimed != null) return aimed.hurt(source, amount);
        return behavior().hit(this, player);
    }

    @Override protected void doWaterSplashEffect() {
        super.doWaterSplashEffect();
        if (!level().isClientSide) behavior().waterEntered(this, -getDeltaMovement().y);
    }

    @Override public void tick() {
        rollO = roll(); pitchO = pitch();
        super.tick();
        if (level().isClientSide) {
            if (lerpSteps > 0) {
                setPos(getX()+(lerpX-getX())/lerpSteps,getY()+(lerpY-getY())/lerpSteps,getZ()+(lerpZ-getZ())/lerpSteps);
                setYRot(getYRot()+Mth.wrapDegrees(lerpYaw-getYRot())/lerpSteps);setXRot(getXRot()+(lerpPitch-getXRot())/lerpSteps);
                lerpSteps--;
            }
            return;
        }
        tickServer();
    }
    private void tickServer() {
        if (isRemoved()) return;
        var accessoryOwner=owner();
        // Vanilla restores passengers one at a time; validate only after the host enters the world tick.
        checkRiders(accessoryOwner);
        if (state() == State.RESCUED) { if (tickCount % 20 == 0) discard(); return; }
        syncRiders();
        var now = behavior();
        // Another behaviour took over (the hat left the water): what the last one kept for the hat falls out where it lies.
        if (ran != null && ran != now) ran.release(this, "left_" + ranId);
        ran = now;
        ranId = provider == null ? "ground" : provider.id();
        now.tick(this);
        for (var p : getPassengers()) if (p instanceof YukkuriEntity rider) { rider.getNavigation().stop(); rider.fallDistance = 0; }
        profile().surface().tickRiders(this);
        escapeBlocked();
    }
    private Set<YukkuriEntity> liftedRiders() {
        var lifted = new HashSet<YukkuriEntity>();
        for (var carrier : level().getEntitiesOfClass(YukkuriEntity.class, getBoundingBox().inflate(2)))
            if (carrier.motor().current() instanceof Grab grab) lifted.add(grab.target());
        return lifted;
    }
    private record BlockHit(BlockPos pos, String block, AABB blockBox, AABB riderBox, Vec3 away) {}
    private BlockHit blockHit(YukkuriEntity y, Vec3 worldAt) {
        var box = y.getBoundingBox().move(worldAt.subtract(y.position()));
        var check = box.deflate(0.001);
        BlockPos hitPos = null;
        String hitBlock = "none";
        AABB hitBox = null;
        double ax = 0, az = 0, worst = 0;
        var level = level();
        var center = position();
        for (var pos : BlockPos.betweenClosed(
                BlockPos.containing(check.minX, check.minY, check.minZ),
                BlockPos.containing(check.maxX, check.maxY, check.maxZ))) {
            var state = level.getBlockState(pos);
            var shape = state.getCollisionShape(level, pos);
            if (shape.isEmpty()) continue;
            for (var localBox : shape.toAabbs()) {
                var b = localBox.move(pos);
                double ox = Math.min(check.maxX, b.maxX) - Math.max(check.minX, b.minX);
                double oy = Math.min(check.maxY, b.maxY) - Math.max(check.minY, b.minY);
                double oz = Math.min(check.maxZ, b.maxZ) - Math.max(check.minZ, b.minZ);
                if (ox <= 0 || oy <= 0 || oz <= 0) continue;
                double pen = Math.min(ox, Math.min(oy, oz));
                if (pen > worst) {
                    worst = pen;
                    hitPos = pos.immutable();
                    hitBlock = state.toString();
                    hitBox = b;
                }
                if (ox < oz) {
                    double sign = center.x < (b.minX + b.maxX) * 0.5 ? -1 : 1;
                    ax = sign * Math.max(Math.abs(ax), ox);
                } else {
                    double sign = center.z < (b.minZ + b.maxZ) * 0.5 ? -1 : 1;
                    az = sign * Math.max(Math.abs(az), oz);
                }
            }
        }
        return hitPos == null ? null : new BlockHit(hitPos, hitBlock, hitBox, box, new Vec3(ax, 0, az));
    }
    private static String fmtBox(AABB b) {
        return String.format(Locale.ROOT, "[%.3f,%.3f,%.3f..%.3f,%.3f,%.3f]", b.minX, b.minY, b.minZ, b.maxX, b.maxY, b.maxZ);
    }
    /** A standing rider whose box ended up inside a block (room lost to terrain, growth or a moved host) eases a floating hull
     *  away from the block through its ordinary movement, or moves one ordinary step per tick toward the nearest clear supported
     *  turnable spot on this hat (her seat for a seated hull's captain), never teleporting. */
    private void escapeBlocked() {
        if (upsideDown() || getPassengers().isEmpty()) return;
        var lifted = liftedRiders();
        double unit = unit(), reach = 2 * Math.hypot(profile().brim()[0], profile().brim()[1]);
        boolean afloat = behavior().afloat(this);
        var pose = frame();
        for (var p : getPassengers()) {
            if (!(p instanceof YukkuriEntity y) || !Floor.standing(y) || lifted.contains(y)
                    || y.motor().current() instanceof Walk || !riders.contains(y.getUUID())
                    || !(Attach.of(y) instanceof AttachState.OnHost on) || on.host() != this) continue;
            var spot = riders.spot(y.getUUID());
            var from = spot.local();
            var worldAt = pose.toWorld(from);
            if (Motor.clearAt(y, worldAt)) continue;
            var hit = blockHit(y, worldAt);
            if (afloat && hit != null && hit.away().horizontalDistanceSqr() > 1e-8 && behavior().easeFromBlock(this, hit.away())) {
                GameplayLog.limited(this, "hat", "wall_escape_hull." + y.getUUID(), 100,
                        "hull eased away from block rider={} block={} state={} blockBox={} riderBox={} push={}",
                        y.getUUID(), hit.pos(), hit.block(), fmtBox(hit.blockBox()), fmtBox(hit.riderBox()), GameplayLog.at(hit.away()));
                continue;
            }
            double speed = y.crawler() ? y.crawlSpeed() : BodyAbility.of(y).walkSpeed();
            if (speed <= 0) continue;
            var bodyShape = shape(y);
            var envelope = profile().seated() ? BodyFootprint.envelope(y.assetId(), y.getBbWidth() / unit, tallOf(y), 0) : null;
            boolean isCaptain = y.getUUID().equals(ownerYukkuri());
            boolean fromCabin = insideFloor(y, from) || from.y < profile().rimY() - Occupancy.MARGIN / unit;
            double seatLift = behavior().seatLift(this, y);
            FloorSearch.Surface surface = (x, z, fp) -> {
                var h = support(new Vec3(x, 0, z), fp);
                if (h.isEmpty()) return Double.NaN;
                var at = new Vec3(x, h.getAsDouble(), z);
                if (!profile().escapeTargetOk(unit, seatLift, isCaptain, fromCabin, at.x, at.y, at.z, bodyShape, envelope, Occupancy.MARGIN))
                    return Double.NaN;
                return Motor.clearAt(y, pose.toWorld(at)) ? h.getAsDouble() : Double.NaN;
            };
            var targets = FloorSearch.spots(surface, container().floorY() / unit, Occupancy.MARGIN / unit,
                    bodyShape, Floor.others(this, y), Floor.vec(from), reach, false, ROOM_SLACK, 1);
            if (targets.isEmpty()) targets = FloorSearch.spots(surface, container().floorY() / unit, Occupancy.MARGIN / unit,
                    bodyShape, List.of(), Floor.vec(from), reach, false, ROOM_SLACK, 1);
            if (targets.isEmpty()) {
                GameplayLog.limited(this, "hat", "wall_escape_none." + y.getUUID(), 100,
                        "rider blocked with no clear spot on hat rider={} at={} block={} state={} blockBox={} riderBox={}",
                        y.getUUID(), from, hit == null ? "none" : hit.pos(), hit == null ? "none" : hit.block(),
                        hit == null ? "none" : fmtBox(hit.blockBox()), hit == null ? "none" : fmtBox(hit.riderBox()));
                continue;
            }
            var target = targets.getFirst();
            double dx = target.x() - from.x, dz = target.z() - from.z, dist = Math.hypot(dx, dz);
            if (dist < 1e-6) continue;
            double step = Math.min(dist, speed / unit);
            Vec3 moved = null;
            for (var dir : new double[][]{{dx / dist, dz / dist}, {Math.signum(dx), 0}, {0, Math.signum(dz)}}) {
                if (dir[0] == 0 && dir[1] == 0) continue;
                var candidate = new Vec3(from.x + dir[0] * step, 0, from.z + dir[1] * step);
                var h = support(candidate, y);
                if (h.isEmpty()) continue;
                candidate = new Vec3(candidate.x, h.getAsDouble(), candidate.z);
                if (!profile().escapeTargetOk(unit, seatLift, isCaptain, fromCabin, candidate.x, candidate.y, candidate.z, bodyShape, envelope, Occupancy.MARGIN))
                    continue;
                if (Motor.clearStep(this, y, candidate)) { moved = candidate; break; }
            }
            if (moved == null) continue;
            Motor.spot(this, y, moved, spot.yaw(), "wall_escape");
            Vec3 to = moved;
            GameplayLog.limited(this, "hat", "wall_escape." + y.getUUID(), 100,
                    "rider moved toward clear spot rider={} from={} to={} target={} block={} state={} blockBox={} riderBox={}",
                    y.getUUID(), from, to, target, hit == null ? "none" : hit.pos(), hit == null ? "none" : hit.block(),
                    hit == null ? "none" : fmtBox(hit.blockBox()), hit == null ? "none" : fmtBox(hit.riderBox()));
        }
    }
    /** Ticks a rider must have been pressed on, already at the rim, before the press pushes it off; ticks before contact may
     *  seat a body squeezed off here again; the least speed (blocks a tick) it leaves with, so it clears the brim's edge; how
     *  deep (share of its foot radius) an overlap must be to count as pressing on it. */
    private static final int SQUEEZE_OFF_TICKS = 20, RESEAT_TICKS = 40;
    private static final double CLEAR_SPEED = .1, PRESSED = .1;
    /**
     * Land cradle riders whose footprints overlap at a shared height (one landed among the others, they grew; a newborn low in the hollow
     * under the owner standing over it does not) ease apart in the hat's own plane through
     * {@link Squeeze}: a quarter of the overlap a tick at most, the lighter one, and on a tilted floor the lower one, yielding
     * more (the owner too); each moves at most its walk pace, its height the floor under it.
     * Only bodies standing on this hat take part (not one being lifted out by a grab). A rider pressed toward the rim stops at
     * it and the others part from it as from a wall; only one pressed {@link #SQUEEZE_OFF_TICKS} ticks running while at the rim
     * is pushed off: it leaves where its foot crosses the rim, moving outward ({@code Motor.dismount}), and contact may not seat
     * it here again for {@link #RESEAT_TICKS}. Only rider spots are written.
     */
    void squeeze() {
        if (upsideDown() || getPassengers().isEmpty()) { crowding.clear(); clampedShoves = 0; return; }
        var lifted = liftedRiders();
        for (var p : getPassengers()) if (p instanceof YukkuriEntity y && Floor.standing(y) && !lifted.contains(y)) {
            var spot = riders.spot(y.getUUID());
            var at = snapped(spot.local(), y);
            if (!at.equals(spot.local()) && Motor.clearSpot(this, y, at)) Motor.spot(this, y, at, spot.yaw(), "rest_height");
        }
        if (!crowded()) { crowding.clear(); clampedShoves = 0; return; }
        var bodies = new ArrayList<YukkuriEntity>();
        var feet = new ArrayList<Squeeze.Body>();
        double unit = unit();
        for (var p : getPassengers()) if (p instanceof YukkuriEntity y && Floor.standing(y) && !lifted.contains(y) && riders.contains(y.getUUID())
                && Attach.of(y) instanceof AttachState.OnHost on && on.host() == this) {
            var at = riders.local(y.getUUID());
            bodies.add(y);
            feet.add(new Squeeze.Body(at.x, at.z, Math.max(footOf(y),shape(y).radius()), y.getBbWidth() * y.getBbWidth() * y.getBbHeight(),
                    BodyAbility.of(y).walkSpeed() / unit, at.y, at.y + tallOf(y)));
        }
        var footprints = new HashMap<Disc,BodyFootprint>();
        for(int i=0;i<feet.size();i++)footprints.put(Squeeze.disc(feet.get(i)),shape(bodies.get(i)));
        Squeeze.Contact contact = (a,b,dx,dz) -> {
            var body=footprints.get(a); var other=footprints.get(b);
            double y=support(new Vec3(a.x()+dx,a.bottom(),a.z()+dz),body).orElse(a.bottom());
            return other==null ? body.overlaps(a.x()+dx,y,a.z()+dz,b,ROOM_SLACK)
                    : body.overlaps(a.x()+dx,y,a.z()+dz,other,b.x(),b.bottom(),b.z(),ROOM_SLACK);
        };
        var pose = frame();
        var down = pose.toLocal(position().add(0, -1, 0)).scale(unit);
        var moves = Squeeze.separate(feet, List.of(), ROOM_SLACK, down.x, down.z, contact);
        int clamped = 0;
        for (var move : moves) clamped += (int) move[3];
        boolean[] atRim = new boolean[bodies.size()];
        var walls = new ArrayList<Disc>();
        for (int i = 0; i < bodies.size(); i++) if (toRim(feet.get(i), moves[i], bodies.get(i))) {
            atRim[i] = true;
            var f = feet.get(i);
            walls.add(new Disc(f.x(), f.z(), f.r(), f.bottom(), f.top()));
        }
        if (!walls.isEmpty()) {
            // The ones held at the rim stay; the others part from them as from a wall.
            var free = new ArrayList<Squeeze.Body>();
            for (int i = 0; i < bodies.size(); i++) if (!atRim[i]) free.add(feet.get(i));
            var again = Squeeze.separate(free, walls, ROOM_SLACK, down.x, down.z, contact);
            for (var move : again) clamped += (int) move[3];
            for (int i = 0, k = 0; i < bodies.size(); i++) if (!atRim[i]) {
                moves[i][0] = again[k][0];
                moves[i][1] = again[k++][1];
                if (toRim(feet.get(i), moves[i], bodies.get(i))) moves[i][0] = moves[i][1] = 0;
            }
        }
        var pressed = new HashSet<UUID>();
        YukkuriEntity most = null;
        double mostStep = 0;
        for (int i = 0; i < bodies.size(); i++) {
            var y = bodies.get(i);
            var spot = riders.spot(y.getUUID());
            var from = spot.local();
            int ticks = 0;
            if (moves[i][2] > PRESSED * feet.get(i).r()) { ticks = crowding.merge(y.getUUID(), 1, Integer::sum); pressed.add(y.getUUID()); }
            if (atRim[i]) {
                if (ticks >= SQUEEZE_OFF_TICKS) squeezeOff(y, pose, from, rimCrossing(from, feet.get(i), moves[i], y), ticks);
                continue;
            }
            double step = Math.hypot(moves[i][0], moves[i][1]);
            if (step < 1e-6) continue;
            if (step > mostStep) { mostStep = step; most = y; }
            var next = snapped(new Vec3(from.x + moves[i][0], from.y, from.z + moves[i][1]), y);
            if (Motor.clearSpot(this, y, next)) Motor.spot(this, y, next, spot.yaw(), "squeeze");
        }
        crowding.keySet().retainAll(pressed);
        if (clamped != clampedShoves) GameplayLog.limited(this, "hat", "squeeze_clamp", 100,
                "squeeze clamp zeroed={} previous={} riders={}", clamped, clampedShoves, bodies.size());
        clampedShoves = clamped;
        if (most != null || !pressed.isEmpty()) {
            int suppressed = GameplayLog.admit(this, "hat", "squeeze", 100);
            if (suppressed >= 0) GameplayLog.limitedEvent(this, "hat", suppressed,
                    "squeeze pressed={} most={} step={} riders={} tilt={}/{} clamped={}", pressed.size(), most == null ? "none" : most.getUUID(),
                    String.format(Locale.ROOT, "%.3f", mostStep), bodies.size(), roll(), pitch(), clamped);
        }
    }
    /** A move that would take this foot off the hat: shortened to the farthest point its foot still touches it (false), or, with
     *  no way left toward it, the body is at the rim (true). Moves that stay on the hat are left alone (false). */
    private boolean toRim(Squeeze.Body body, double[] move, YukkuriEntity rider) {
        double step = Math.hypot(move[0], move[1]);
        if (step < 1e-6 || support(new Vec3(body.x() + move[0], 0, body.z() + move[1]), rider).isPresent()) return false;
        double inside = rimShare(body, move, rider)[0];
        if (inside * step <= 1e-3) return true;
        move[0] *= inside;
        move[1] *= inside;
        return false;
    }
    /** Along a move off the hat: the share of it its foot still touches the hat, and the share at which it no longer does. */
    private double[] rimShare(Squeeze.Body body, double[] move, YukkuriEntity rider) {
        double inside = 0, outside = 1;
        for (int k = 0; k < 12; k++) {
            double mid = (inside + outside) / 2;
            if (support(new Vec3(body.x() + move[0] * mid, 0, body.z() + move[1] * mid), rider).isPresent()) inside = mid; else outside = mid;
        }
        return new double[]{inside, outside};
    }
    /** Where the press would carry a body held at the rim off the hat: its foot's crossing along the first pass's move. */
    private Vec3 rimCrossing(Vec3 from, Squeeze.Body body, double[] move, YukkuriEntity rider) {
        double outside = rimShare(body, move, rider)[1];
        return new Vec3(from.x + move[0] * outside, from.y, from.z + move[1] * outside);
    }
    /** Pressed at the rim long enough: it leaves where its foot crosses the rim, moving outward at least {@link #CLEAR_SPEED}. */
    private void squeezeOff(YukkuriEntity y, HostFrame pose, Vec3 from, Vec3 crossing, int ticks) {
        var at = pose.toWorld(crossing);
        if (!Motor.clearAt(y, at)) {
            GameplayLog.limited(this, "hat", "squeeze_off_blocked." + y.getUUID(), 100,
                    "squeeze off blocked rider={} at={} pressed_ticks={} riders={}", y.getUUID(), GameplayLog.at(at), ticks, getPassengers().size());
            return;
        }
        var outward = at.subtract(pose.toWorld(from)).multiply(1, 0, 1);
        double speed = Math.max(outward.length(), CLEAR_SPEED);
        var slide = (outward.lengthSqr() < 1e-12 ? at.subtract(position()).multiply(1, 0, 1) : outward).normalize().scale(speed)
                .add(getDeltaMovement());
        crowding.remove(y.getUUID());
        long now = level().getGameTime();
        reseat.values().removeIf(until -> until <= now);
        reseat.put(y.getUUID(), now + RESEAT_TICKS);
        Motor.dismount(y, at, slide, "squeezed");
        GameplayLog.event(this, "hat", "squeezed off rider={} at={} slide={} pressed_ticks={} riders={} tilt={}/{}", y.getUUID(),
                GameplayLog.at(at), GameplayLog.at(slide), ticks, getPassengers().size(), roll(), pitch());
    }
    /** How far (blocks) under a hat's surface feet must be to count as under the hat. */
    private static final double UNDER = .05;
    /**
     * Nobody stays under a hat lying on the ground (it has no collision): a free body whose footprint ({@link Occupancy#foot})
     * overlaps the brim ({@link HullProfile#clearance}, the rule the stands beside a hat keep their margin from) with its feet
     * under the hat's top is eased out along the line from the hat's middle until its footprint clears the brim, by
     * {@link Squeeze}'s rule with the brim as a fixed circle (a quarter of the way a tick, at most its walk pace), through Motor.
     * A mother holding her birth place is moved only once her middle is over the brim (a stem hat's near brim may lie under her
     * front), and one in flight is left alone (its contact is the flight's). The land behaviour's contact pass; afloat the
     * hull's own pass keeps bodies out.
     */
    public void clearUnder() {
        if (level().isClientSide) return;
        var pose = frame();
        double unit = unit(), reach = Math.hypot(profile().brim()[0], profile().brim()[1]) * unit;
        for (var y : level().getEntitiesOfClass(YukkuriEntity.class, getBoundingBox().inflate(reach, 1, reach))) {
            if (y.isPassenger() || !y.isAlive() || Attach.of(y) instanceof AttachState.Airborne) continue;
            var local = pose.toLocal(y.position());
            double foot = footOf(y), clearance = profile().clearance(local.x, local.z);
            if (clearance >= foot || local.y >= profile().rimY() - UNDER / unit) continue;
            if (clearance > 0 && y.family().holdsBirthStation()) continue;
            double d = Math.hypot(local.x, local.z), dx = d > 1e-6 ? local.x / d : 1, dz = d > 1e-6 ? local.z / d : 0;
            // where its footprint clears the brim in its direction, a little beyond, so the quarter steps carry it past
            double edge = profile().clear(dx, dz, foot) + .125;
            var move = Squeeze.separate(List.of(new Squeeze.Body(local.x, local.z, foot, 1, BodyAbility.of(y).walkSpeed() / unit)),
                    List.of(new Disc(0, 0, edge - foot + ROOM_SLACK)), ROOM_SLACK, 0, 0)[0];
            var step = pose.toWorld(new Vec3(local.x + move[0], local.y, local.z + move[1])).subtract(y.position()).multiply(1, 0, 1);
            var moved = Motor.move(y, step, "hat_under");
            int suppressed = GameplayLog.admit(this, "hat", "under." + y.getUUID(), 100);
            if (suppressed >= 0) GameplayLog.limitedEvent(this, "hat", suppressed, "eased out from under body={} at={} step={} moved={} owner={}",
                    y.getUUID(), GameplayLog.at(y.position()), GameplayLog.at(step), GameplayLog.at(moved), ownerYukkuri());
        }
    }
    /** The same column contact as room() and squeeze(), excluding each rider itself. */
    private boolean crowded() {
        for(var other:getPassengers())if(other instanceof YukkuriEntity y && riders.contains(y.getUUID())
                && !clear(shape(y),riders.local(y.getUUID()),y,0))return true;
        return false;
    }
    /** Yaw and pitch ease over the same steps as the position, so riders do not judder on each packet. */
    @Override public void lerpTo(double x,double y,double z,float yaw,float pitch,int steps) {
        lerpX=x;lerpY=y;lerpZ=z;lerpYaw=yaw;lerpPitch=pitch;lerpSteps=Math.max(1,steps);
    }
    @Override protected void addAdditionalSaveData(CompoundTag tag) {
        if(ownerYukkuri()!=null)tag.putUUID("OwnerYukkuri",ownerYukkuri());
        if(accessoryToken!=null)tag.putUUID("AccessoryToken",accessoryToken);
        tag.putString("State",state().name());tag.putFloat("HullScale",hullScale());
        tag.putString("Role",role.name());tag.putString("HullForm",formId());
        tag.put("Riders",riders.save());
        tag.putFloat("Roll",roll());tag.putFloat("Pitch",pitch());
        tag.putBoolean("Inverted",upsideDown());
        if(!kit.isEmpty())tag.put("Kit",kit().save(registryAccess()));
        if(!accessory.isEmpty())tag.put("Accessory",accessory.save(registryAccess()));
        // The behaviour it last floated with keeps its state (stores included) while it lies on the ground.
        if(lastProvider!=null){var motion=instances.get(lastProvider).save();motion.putString("Kind",lastProvider.id());tag.put("Motion",motion);}
        else if(savedMotion!=null)tag.put("Motion",savedMotion.copy());
    }
    @Override protected void readAdditionalSaveData(CompoundTag tag) {
        entityData.set(OWNER,tag.hasUUID("OwnerYukkuri")?Optional.of(tag.getUUID("OwnerYukkuri")):Optional.empty());
        accessoryToken=tag.hasUUID("AccessoryToken")?tag.getUUID("AccessoryToken"):null;
        try{state(State.valueOf(tag.getString("State")));}catch(IllegalArgumentException invalid){state(State.CRADLE);}
        entityData.set(SCALE,Math.clamp(tag.getFloat("HullScale"),.1f,2.5f));
        role="SELF".equals(tag.getString("Role"))?HatGeometry.Role.SELF:HatGeometry.Role.HELPER;
        String form=tag.contains("HullForm",Tag.TAG_STRING)?tag.getString("HullForm"):HullProfile.CURRENT;
        if(!HullProfile.known(form))GameplayLog.event(this,"hat","unknown saved form={} uuid={}",form,getUUID());
        formId(form);
        riders.load(tag.getList("Riders",Tag.TAG_COMPOUND));
        pose(Mth.wrapDegrees(tag.getFloat("Roll")),Mth.wrapDegrees(tag.getFloat("Pitch")));
        inverted(tag.getBoolean("Inverted"));
        rollO=roll();pitchO=pitch();
        var savedKit = ItemStack.parseOptional(registryAccess(), tag.getCompound("Kit"));
        kit.restore(savedKit.isEmpty() ? null : savedKit);
        accessory=ItemStack.parseOptional(registryAccess(),tag.getCompound("Accessory"));
        syncAccessoryDamage();
        savedMotion=tag.contains("Motion",Tag.TAG_COMPOUND)?tag.getCompound("Motion"):null;
        // The recreated provider consumes savedMotion once; reading never releases the replaced in-memory state.
        instances.clear(); provider=lastProvider=null; behaviorPicked=false; behaviorTick=-1; ran=null;
    }
}
