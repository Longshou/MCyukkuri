package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;

import io.github.longshou.mcyukkuri.status.GameplayLog;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.Encounter;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.headwear.JunkHeadwear;
import io.github.longshou.mcyukkuri.body.MouthPlacement;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.ExecutorGate.Step;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.interaction.ItemContact;
import io.github.longshou.mcyukkuri.motor.ContactGeometry;
import io.github.longshou.mcyukkuri.motor.Feasibility;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.action.Face;
import io.github.longshou.mcyukkuri.motor.action.Pick;
import io.github.longshou.mcyukkuri.motor.action.PlaceMouthItem;
import io.github.longshou.mcyukkuri.motor.geom.YieldRule;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.life.BehaviorContinuity;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.event.WildEvents;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy.Purpose;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.settlement.Homes;
import io.github.longshou.mcyukkuri.settlement.ShelterBlockEntity;
import io.github.longshou.mcyukkuri.status.Identity;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;

/**
 * Personal treasures (komicolle 11518880: any small thing, gem or plain stone, may be collected as a treasure; the numbers are project
 * design). A free-living individual with a home is sometimes drawn to a tagged item lying nearby, carries it into its nest, lowers its
 * head beside the bed and sets it down with the mouth ({@link PlaceMouthItem}); it then lies flat on the floor as a
 * {@link PlacedTreasureEntity}, at most {@link #MAX} of them per owner. Those displays are the only store (the owner counts its own from
 * the world), so a player's right-click pops one out and the owner answers the take as a theft ({@link #displayTaken}). At night near home
 * it looks at them. Taking one away (a player sneaking at the home, {@link #confiscate}; a peer that wins a bullying bout, {@link #snatchFrom})
 * is a loss: fear and distrust of the taker, stress, crying, and between peers a lasting grudge. Kept pets are excluded, so this never
 * overlaps with the {@code PetLife} toys (an owner's gift) and nothing is counted twice.
 */
public final class TreasureLife extends DriveGoal implements MotorOwner {
    public static final TagKey<Item> TAG = TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("mcyukkuri", "yukkuri_treasure"));
    public static final int MAX = 3;
    /** The displays of one owner lie in its nest: the cells of a den are a few blocks deep, so a dozen covers any of them. */
    private static final double DISPLAY_RANGE = 12;
    private static final int COUNT_CACHE = 10;
    /** A list time far enough back that the next look is always fresh (not Long.MIN_VALUE, which overflows the age). */
    private static final long NEVER = -1_000_000;
    /** One standing place at the nest: the bed it lies by, the doorway heading, the mouth's reach and the floor's height there. */
    private record Spot(Vec3 stand, BlockPos bed, float inward, double reach, double floor) {}

    private final YukkuriEntity entity;
    private ItemEntity target;
    private BlockPos blockedDropAt;
    /** Where this owner last saw each of its displays: a theft it did not witness shows as a bare place it later looks at. */
    private final KeptLook kept = new KeptLook();
    private int cooldown, scanWait, gazeWait, elapsed;
    private double closestHome;
    private Spot spot;
    /** The point the head turns to, fixed once the body stands at the spot and the free landing is known. */
    private Vec3 aim;
    /** Which of the nest's standing places it has reached: a place that turns out taken or unreachable sends it on to the next. */
    private int standIdx;
    private PlaceMouthItem placeAction;
    private boolean placing, picking;
    private UUID spotted;
    private boolean announce;
    private long listedAt = NEVER;
    private List<PlacedTreasureEntity> listed = List.of();

    public TreasureLife(YukkuriEntity entity) {
        super(entity);
        this.entity = entity; setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        scanWait = 40 + entity.getRandom().nextInt(100);
    }
    @Override public String ownerId() { return "treasure"; }

    // ==== the displays ====
    /** This owner's displays in and around its home (or where it stands without one), refreshed by {@link #clock()} and {@link #refreshDisplays()}. Pure read. */
    public List<PlacedTreasureEntity> displays() {
        return listed.stream().filter(d -> d.isAlive()).toList();
    }
    private void refreshDisplays() {
        listedAt = entity.level().getGameTime();
        var home = Homes.of(entity);
        var at = home == null ? entity.blockPosition() : home.getBlockPos();
        listed = !level().hasChunkAt(at) ? List.of() : level().getEntitiesOfClass(PlacedTreasureEntity.class,
                new AABB(at).inflate(DISPLAY_RANGE, 4, DISPLAY_RANGE), d -> d.belongsTo(entity));
    }
    private void relist() {
        listedAt = NEVER;
        if (entity.level() instanceof ServerLevel) refreshDisplays();
    }
    public int count() { return displays().size(); }
    public List<ItemStack> items() { return displays().stream().map(PlacedTreasureEntity::item).toList(); }
    /** At the limit, or the place its displays lie in is out of reach of the world's loaded chunks (then it is not known). */
    public boolean full() {
        var home = Homes.of(entity);
        return count() >= MAX || home != null && !level().hasChunkAt(home.getBlockPos());
    }
    private ItemStack carried() { return entity.component(YukkuriComponents.MOUTH).stack(Purpose.FIND); }
    @Override public boolean active() { return target != null || placing || picking || !carried().isEmpty(); }
    /** Carrying a found treasure home in the mouth (for the homecoming it announces). */
    public boolean carryingHome() { return !carried().isEmpty() && treasure(carried()); }
    /** Held inventory and a short gaze reaction do not own this Goal's presentation. */
    @Nullable public String activity() {
        if (placing) return Behaviors.KEEPSAKE_SET;
        if (!carried().isEmpty()) return Behaviors.TREASURE_RETURN;
        return target != null && target.isAlive() ? Behaviors.TREASURE_SEEK : null;
    }

    public static boolean treasure(ItemStack stack) { return !stack.isEmpty() && stack.is(TAG); }
    /** Direct insertion (status writer): the treasure is laid where it stands, or at the nest. Null when stored, else why not. */
    @Nullable public String add(ItemStack stack) {
        if (!treasure(stack)) return "not a treasure item";
        if (full()) return "already holding three, or the home is not loaded";
        var home = Homes.of(entity);
        var bed = home == null ? null : home.bed(entity.getUUID());
        var from = bed == null ? entity.position() : home.restSpot(bed);
        var ground = ItemContact.releaseSurface(entity, from.add(0, .3, 0), from.y);
        if (ground == null) return "no floor to lay it on";
        if (PlacedTreasureEntity.place(level(), stack, ground, entity.getYRot(), entity.getUUID()) == null) return "the world refused the display";
        refreshDisplays();
        GameplayLog.event(entity, "treasure", "stored item={} count=1 held={}", stack.getItem(), count());
        return null;
    }
    private ServerLevel level() { return (ServerLevel) entity.level(); }

    /** Why it is or is not looking for finds right now (status observation). */
    public String describe() {
        return "held=" + count() + " eligible=" + canCollect() + " home=" + (homePos() != null) + " scan=" + scanWait + " cooldown=" + cooldown
                + " carrying=" + !carried().isEmpty() + " target=" + (target != null);
    }
    private boolean mustStop() {
        return BehaviorContinuity.emergency(entity) || entity.life().isSleeping() || entity.life().hasUrgentNeed();
    }

    private boolean canCollect() {
        return !mustStop() && !entity.inert() && !entity.profile().houseBody() && !entity.pet().isPet()
                && !entity.operations().active() && !entity.groupInteraction().active() && !entity.dailyLife().active()
                && !entity.playLife().active() && !entity.family().active()
                && !WildEvents.reserved(entity) && entity.life().activity().equals(Behaviors.IDLE);
    }
    private BlockPos homePos() {
        var home = Homes.of(entity);
        return home == null ? null : home.entrance();
    }

    /** Every tick from the entity: cooldowns, display cache refresh, and the bedtime look at the treasures. */
    public void clock() {
        if (entity.level().isClientSide) return;
        if (entity.level().getGameTime() - listedAt >= COUNT_CACHE) refreshDisplays();
        if (cooldown > 0) cooldown--;
        // Water can refuse a drop. On dry ground an urgent need still prevents the treasure goal from starting.
        if (!picking && !placing && !carried().isEmpty() && entity.onGround() && !entity.isInWaterOrBubble()
                && (blockedDropAt != null || mustStop())) releaseFind();
        if (entity.expedition().seeking()) scanWait = Math.min(scanWait, 10);
        if (scanWait > 0) scanWait--;
        if (entity.tickCount % 10 == 0) for (var ignored : kept.lookOver(entity, shown())) discovered();
        if (gazeWait > 0) { gazeWait--; return; }
        gazeWait = 100;
        if (count() == 0 || !level().isNight() || active() || !canCollect() || entity.getRandom().nextInt(6) != 0) return;
        var home = homePos();
        if (home == null || entity.blockPosition().distSqr(home) > 36) return;
        entity.getNavigation().stop();
        Performances.play(entity, "joy.good_thing_found", Facts.of("thing_san"));
    }

    @Override protected boolean eligible() {
        return keepRunningOr(() -> {
            if (!carried().isEmpty()) return blockedDropAt == null && canCollect();
            boolean looking = entity.expedition().seeking();
            if (entity.expedition().active() ? !looking : !entity.family().adult()) return false;
            if (scanWait > 0 || !canCollect() || !mouthFree() || !EventHooks.canEntityGrief(level(), entity)) return false;
            return wantsJunk() || cooldown == 0 && !full() && homePos() != null;
        });
    }

    static double carryingWant(double attached, double cocky, float nutrition) {
        double fed = Math.clamp((nutrition - 25) / 55.0, 0, 1);
        return 58 + 10 * Math.clamp(attached, 0, 1) + 8 * Math.clamp(cocky, 0, 1) + 6 * fed;
    }

    static double findWant(boolean junk, boolean exploring, double curious, double cocky, double boredom) {
        return (exploring && !junk ? 48 : 32) + 10 * Math.clamp(curious, 0, 1) + (junk ? 8 : 6) * Math.clamp(cocky, 0, 1)
                + 8 * Math.clamp(boredom / 100.0, 0, 1);
    }

    /** Pure read: this explorer sees a reachable treasure she can pick up right now. */
    public boolean expeditionFind() {
        if (!entity.expedition().seeking() || scanWait > 0 || !canCollect() || !mouthFree() || cooldown != 0 || full() || homePos() == null)
            return false;
        if (entity.drive().failed("social", "treasure", null) || !EventHooks.canEntityGrief(level(), entity)) return false;
        var item = peekItem();
        return item != null && treasure(item.getItem());
    }

    @Override protected List<Desire> wants() {
        if (!eligible()) return List.of();
        var t = entity.life().personality().temperament();
        double boredom = entity.dailyLife().boredom();
        boolean exploring = entity.expedition().seeking();
        if (!carried().isEmpty() || committed()) {
            double want = !carried().isEmpty()
                    ? carryingWant(t.attached(), t.cocky(), entity.life().nutrition())
                    : findWant(target != null && JunkHeadwear.isItem(target.getItem()), exploring, t.curious(), t.cocky(), boredom);
            return List.of(Desire.offer("social", "treasure", null, want, 0, Tier.ORDINARY,
                    () -> List.of(entity.blockPosition(), !carried().isEmpty()), () -> "treasure"));
        }
        ItemEntity item = peekItem();
        if (item == null) return List.of();
        double want = findWant(JunkHeadwear.isItem(item.getItem()), exploring, t.curious(), t.cocky(), boredom);
        return List.of(Desire.offer("social", "treasure", null, want, 0, Tier.ORDINARY,
                () -> List.of(entity.blockPosition(), false), () -> "treasure"));
    }

    private ItemEntity peekItem() {
        boolean looking = entity.expedition().seeking();
        boolean junk = wantsJunk();
        boolean treasure = cooldown == 0 && !full() && homePos() != null;
        if (!junk && !treasure) return null;
        ItemEntity best = null; double bestDist = 1e9;
        for (var item : level().getEntitiesOfClass(ItemEntity.class, entity.getBoundingBox().inflate(16, 3, 16),
                i -> i.isAlive() && !i.hasPickUpDelay() && (junk && JunkHeadwear.isItem(i.getItem()) || treasure && treasure(i.getItem())))) {
            double d = entity.distanceToSqr(item);
            if (d >= bestDist) continue;
            if (JunkHeadwear.isItem(item.getItem())) {
                if (d > 36 || !entity.hasLineOfSight(item) || !SurfaceApproach.canApproach(entity, ItemContact.approach(entity, item.position()))) continue;
            } else if (looking && !Senses.sees(entity, item) || !entity.life().reachable(item.blockPosition(), false)) continue;
            best = item; bestDist = d;
        }
        return best;
    }

    @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        if (!prepare()) return false;
        closestHome = Double.POSITIVE_INFINITY;
        return true;
    }

    private boolean prepare() {
        if (!carried().isEmpty()) return blockedDropAt == null && canCollect();
        boolean looking = entity.expedition().seeking();
        if (entity.expedition().active() ? !looking : !entity.family().adult()) return false;
        if (scanWait > 0 || !canCollect() || !mouthFree()
                || !EventHooks.canEntityGrief(level(), entity)) return false;
        boolean junk = wantsJunk();
        boolean treasure = cooldown == 0 && !full() && homePos() != null;
        if (!junk && !treasure) return false;
        scanWait = looking ? 10 : 200 + entity.getRandom().nextInt(100);
        treasure &= looking || entity.getRandom().nextInt(10) == 0; // an explorer is already looking for finds
        if (!junk && !treasure) return false;
        boolean collectTreasure = treasure;
        ItemEntity best = null; double bestDist = 1e9;
        for (var item : level().getEntitiesOfClass(ItemEntity.class, entity.getBoundingBox().inflate(16, 3, 16),
                i -> i.isAlive() && !i.hasPickUpDelay() && (junk && JunkHeadwear.isItem(i.getItem()) || collectTreasure && treasure(i.getItem())))) {
            double d = entity.distanceToSqr(item);
            if (d >= bestDist) continue;
            if (JunkHeadwear.isItem(item.getItem())) {
                if (d > 36 || !entity.hasLineOfSight(item) || !SurfaceApproach.canApproach(entity, ItemContact.approach(entity, item.position()))) continue;
            } else if (looking && !Senses.sees(entity, item) || !entity.life().reachable(item.blockPosition(), false)) continue;
            best = item; bestDist = d;
        }
        if (best == null) return false;
        target = best; elapsed = 0;
        announce = looking && treasure(best.getItem()) && !best.getUUID().equals(spotted);
        return true;
    }

    private boolean mouthFree() {
        return entity.component(YukkuriComponents.MOUTH).freeForExternalWork();
    }

    private boolean wantsJunk() {
        return entity.status().identity() == Identity.STRAY && !entity.profile().dangerToYukkuri()
                && JunkHeadwear.fits(entity) && JunkHeadwear.available(entity)
                && JunkHeadwear.accepts(entity, SocialDisposition.contact(entity, null));
    }

    public boolean wantsCrawl() {
        return target != null && target.isAlive() && JunkHeadwear.isItem(target.getItem()) && entity.distanceToSqr(target) < 1;
    }

    /** This individual is walking to this loose piece right now; a resident's tidy-up leaves it to them. */
    public boolean hunting(ItemEntity piece) { return target == piece; }

    @Override public boolean busy() { return (picking || placing) && !mustStop(); }

    @Override public boolean stillValid() {
        if (mustStop()) return false;
        if (placing || picking) return true;
        if (elapsed > 400) return false;
        return !carried().isEmpty() && blockedDropAt == null || target != null && target.isAlive()
                && (treasure(target.getItem()) || JunkHeadwear.isItem(target.getItem()) && wantsJunk());
    }
    @Override public Step advance() {
        stepBody();
        return stillValid() ? Step.RUNNING : Step.DONE;
    }
    private void stepBody() {
        elapsed++;
        var mouth = entity.component(YukkuriComponents.MOUTH);
        if (placing) {
            if (entity.motor().owner() == this && entity.motor().current() != null) return;
            if (carried().isEmpty()) delivered();
            else stop();
            return;
        }
        if (picking) {
            if (entity.motor().owner() == this && entity.motor().current() != null) return;
            picking = false;
            if (carried().isEmpty()) { stop(); return; }
            GameplayLog.event(entity, "treasure", "picked up drop={} item={} remaining={} holder=mouth", target.getUUID(),
                    carried().getItem(), target.isAlive() ? target.getItem().getCount() : 0);
            target = null; elapsed = 0;
            entity.expedition().foundTreasure();
            return;
        }
        var carried = carried();
        if (carried.isEmpty()) {
            if (target == null) return;
            if (announce) {
                announce = false;
                spotted = target.getUUID();
                SurfaceApproach.stopWalking(entity);
                entity.getLookControl().setLookAt(target, 30, 30);
                Performances.play(entity, "joy.good_thing_found", Facts.of(""));
                GameplayLog.event(entity, "treasure", "spotted drop={} item={}", target.getUUID(), target.getItem().getItem());
                return;
            }
            if (entity.hasReaction() && entity.reactionEntry().startsWith("joy.good_thing_found")) {
                SurfaceApproach.stopWalking(entity);
                entity.getLookControl().setLookAt(target, 30, 30);
                return;
            }
            entity.getLookControl().setLookAt(target, 30, 30);
            boolean junk = JunkHeadwear.isItem(target.getItem());
            if (junk) {
                if (ItemContact.reaches(entity, target) && JunkHeadwear.onDryGround(entity)) {
                    if (!mouthFree() || target.hasPickUpDelay() || !EventHooks.canEntityGrief(level(), entity)) { stop(); return; }
                    var stack = target.getItem().copy();
                    mouth.set(Purpose.FIND, stack.split(1));
                    GameplayLog.event(entity, "treasure", "picked up drop={} item={} remaining={} holder=mouth", target.getUUID(), carried().getItem(), stack.getCount());
                    if (stack.isEmpty()) target.discard(); else target.setItem(stack);
                    target = null; elapsed = 0;
                    SurfaceApproach.stopWalking(entity);
                } else {
                    var stand = ItemContact.approach(entity, target.position());
                    SurfaceApproach.walk(entity, stand, 1);
                    if (SurfaceApproach.lastResult(entity, stand) == SurfaceApproach.Result.BLOCKED) stop();
                }
                return;
            }
            if (ContactGeometry.inMouthReach(entity, target)) {
                if (!mouthFree() || target.hasPickUpDelay() || !EventHooks.canEntityGrief(level(), entity)) { stop(); return; }
                SurfaceApproach.stopWalking(entity);
                float yaw = SurfaceApproach.yaw(entity.position(), target.position());
                if (Math.abs(Mth.wrapDegrees(yaw - entity.yBodyRot)) > Face.FACE_ARRIVED) {
                    if (entity.motor().owner() != this || entity.motor().current() == null) entity.motor().run(this, new Face(yaw));
                    return;
                }
                boolean started = entity.motor().run(this, new Pick(target, one -> {
                    if (!mouth.canHold(Purpose.FIND)) return false;
                    mouth.set(Purpose.FIND, one);
                    return true;
                }));
                if (started) picking = true; else stop();
                return;
            }
            var stand = ItemContact.approach(entity, target.position());
            if (SurfaceApproach.walkResult(entity, stand, null, 1.0) == SurfaceApproach.Result.BLOCKED) stop();
            return;
        }
        if (JunkHeadwear.isItem(carried)) {
            var contact = SocialDisposition.contact(entity, null);
            if (entity.status().identity() == Identity.STRAY && JunkHeadwear.available(entity) && JunkHeadwear.fits(entity)
                    && JunkHeadwear.onDryGround(entity) && JunkHeadwear.accepts(entity, contact)) {
                var piece = mouth.takeFirst(Purpose.FIND);
                if (!JunkHeadwear.fit(entity, null, contact, piece)) mouth.set(Purpose.FIND, piece);
            }
            stop();
            return;
        }
        if (spot == null && (spot = spot()) == null) { stop(); return; }
        double dist = spot.stand().subtract(entity.position()).horizontalDistance();
        if (dist > .35) {
            // A long delivery can outlast the 400-tick search. Only a new closest approach earns more time.
            if (dist * dist < closestHome) {
                closestHome = dist * dist;
                elapsed = 1;
            }
            if (SurfaceApproach.walkResult(entity, spot.stand(), null, 1.0) == SurfaceApproach.Result.BLOCKED) {
                // A body standing in the home's one-cell way in plugs the way, not this stand: another stand would be the same walk, so
                // it asks that body to make room and waits (the 400-tick budget). Held up short of the way in with nobody in it, it waits;
                // already inside with nobody in it, the stand itself is the trouble and the next place round the bed is tried.
                var home = Homes.of(entity);
                if (home == null || !askWayIn(home) && inside(home)) nextStand();
            }
            return;
        }
        SurfaceApproach.stopWalking(entity);
        if (aim == null) {
            // The real landing is under the mouth of the body as it stands now, so it is chosen here and not at the pick-up.
            var dir = TreasureSpots.direction(plan(entity.position()), spot.reach(), spot.inward(), lying(), p -> lands(p, spot.floor()));
            if (dir == null) { nextStand(); return; }
            aim = entity.position().add(dir.x(), 0, dir.z());
        }
        float yaw = SurfaceApproach.yaw(entity.position(), aim);
        if (Math.abs(Mth.wrapDegrees(yaw - entity.yBodyRot)) > Face.FACE_ARRIVED) {
            if (entity.motor().owner() != this || entity.motor().current() == null) entity.motor().run(this, new Face(yaw));
            return;
        }
        placeAction = new PlaceMouthItem(Purpose.FIND, new Site(spot, aim));
        if (entity.motor().run(this, placeAction)) {
            placing = true;
            elapsed = 1;
        } else stop();
    }

    /**
     * The next place in the owner's own nest from which a treasure can be set down: judged from the home (the bed's floor height and the
     * rest spot), not from where the owner picked the find up, so every find that reaches home has a place.
     */
    private Spot spot() {
        var home = Homes.of(entity);
        var bed = home == null ? null : home.bed(entity.getUUID());
        if (bed == null) return null;
        Vec3 rest = home.restSpot(bed);
        float inward = SurfaceApproach.yaw(rest, Vec3.atBottomCenterOf(home.entrance()));
        double reach = Math.max(.18, MouthPlacement.position(entity).subtract(entity.position()).horizontalDistance());
        var stands = TreasureSpots.stands(plan(rest), inward);
        Spot fallback = null;
        for (; standIdx < stands.size(); standIdx++) {
            var stand = new Vec3(stands.get(standIdx).x(), rest.y, stands.get(standIdx).z());
            if (standIdx > 0 && !fits(stand)
                    || TreasureSpots.direction(stands.get(standIdx), reach, inward, lying(), p -> lands(p, rest.y)) == null) continue;
            var candidate = new Spot(stand, bed, inward, reach, rest.y);
            if (!crowded(stand)) return candidate;
            if (fallback == null) fallback = candidate;
        }
        return fallback;
    }

    /** Another living body stands right on this bed-side spot. */
    private boolean crowded(Vec3 stand) {
        var box = entity.getBoundingBox().move(stand.subtract(entity.position())).deflate(.05);
        return !level().getEntitiesOfClass(YukkuriEntity.class, box, other -> other != entity && other.isAlive()).isEmpty();
    }

    /** This spot was taken, crowded or unreachable: on to the next place round the bed. */
    private void nextStand() {
        standIdx++;
        spot = null; aim = null;
        closestHome = Double.POSITIVE_INFINITY;
        elapsed = 1;
        SurfaceApproach.stopWalking(entity);
    }

    /** In its home's own space: a residential, doorway or store cell, or the cavity they span. */
    private boolean inside(ShelterBlockEntity home) {
        return home.contains(entity.blockPosition()) || home.interior().contains(entity.position());
    }

    /**
     * A body standing in the home's one-cell way in (the mouth and the doorway cell behind it) is asked by the shared
     * {@link Encounter#makeRoom} to step in beside the lane, far enough from where it stood that a walk it held up is no longer
     * refused ({@link YieldRule#refusalLifted}). One that cannot (asleep, in a paired contact, no free stand) is waited for.
     * Returns whether a body was asked.
     */
    private boolean askWayIn(ShelterBlockEntity home) {
        var lane = new AABB(home.getBlockPos()).minmax(new AABB(home.entrance()));
        var inward = Vec3.atLowerCornerOf(home.facing().getOpposite().getNormal());
        var doorway = Vec3.atBottomCenterOf(home.getBlockPos());
        for (var occupant : level().getEntitiesOfClass(YukkuriEntity.class, lane, o -> o != entity && o.isAlive())) {
            var stood = occupant.position();
            double clearance = occupant.getBbWidth() + entity.getBbWidth();
            if (Encounter.makeRoom(occupant, entity, doorway, inward, at -> !occupant.getBoundingBox().move(at.subtract(stood)).intersects(lane)
                    && YieldRule.refusalLifted(true, true, at.distanceTo(stood), clearance))) {
                GameplayLog.event(entity, "treasure", "way in asked occupant={} at={}", occupant.getUUID(), GameplayLog.at(stood));
                return true;
            }
        }
        return false;
    }

    private static TreasureSpots.Point plan(Vec3 at) { return new TreasureSpots.Point(at.x, at.z); }
    private List<TreasureSpots.Point> lying() { return displays().stream().map(d -> plan(d.position())).toList(); }

    /** The body can stand there: no block overlaps it at that height. */
    private boolean fits(Vec3 stand) {
        var box = entity.getBoundingBox().move(stand.subtract(entity.position())).deflate(.05);
        return !level().getBlockCollisions(entity, box).iterator().hasNext();
    }

    /** A picture can lie flat at {@code point}: dry floor at the nest's height and no block over its 0.4 square. */
    private boolean lands(TreasureSpots.Point point, double floor) {
        var box = new AABB(point.x() - .2, floor + .02, point.z() - .2, point.x() + .2, floor + .3, point.z() + .2);
        return ItemContact.releaseSurface(entity, new Vec3(point.x(), floor + .25, point.z()), floor) != null
                && !level().getBlockCollisions(null, box).iterator().hasNext();
    }

    /** The one treasure has left the mouth and lies on the floor: it is stored, and only now the find is celebrated. */
    private void delivered() {
        var shown = placeAction.released();
        placing = false;
        placeAction = null;
        relist();
        cooldown = 1200;
        var trip = entity.expedition();
        if (shown instanceof PlacedTreasureEntity display) {
            GameplayLog.event(entity, "treasure", "stored item={} count=1 held={} display={} bed={}", display.item().getItem(), count(),
                    display.getUUID(), spot.bed().toShortString());
            trip.storedTreasure();
            if (!Performances.play(entity, "joy.treasure_found", Facts.of("thing_san").whenSpoken(trip::announcedTreasure)))
                trip.announcedTreasure(false);
        }
        stop();
    }

    /** The mouth lets go of one treasure on the supported floor under it and the display takes its place in the same tick. */
    private final class Site implements PlaceMouthItem.Site {
        private final Spot place;
        private final Vec3 at;
        Site(Spot place, Vec3 at) { this.place = place; this.at = at; }
        @Override public Vec3 at() { return at; }
        @Override public Feasibility mouthAt(YukkuriEntity actor, Vec3 mouth) { return Feasibility.pass(); }
        @Override public Entity release(YukkuriEntity actor, ItemStack one) {
            var ground = ItemContact.releaseSurface(actor, MouthPlacement.position(actor));
            var display = ground == null ? null
                    : PlacedTreasureEntity.place(level(), one, ground, SurfaceApproach.yaw(ground, actor.position()), actor.getUUID());
            relist();
            return display;
        }
        @Override public String detail() { return "bed=" + place.bed(); }
    }
    @Override public void end(String reason) {
        if (placing && placeAction.released() != null && carried().isEmpty()) { delivered(); return; }
        if (entity.motor().owner() == this) entity.motor().cancel(this, "treasure_stop");
        picking = false;
        placing = false;
        placeAction = null;
        spot = null; aim = null; standIdx = 0;
        releaseFind();
        target = null; elapsed = 0; SurfaceApproach.stopWalking(entity);
    }

    private void releaseFind() {
        // A find that could not be taken home is put down where the individual stands, never destroyed.
        if (!carried().isEmpty() && entity.isAlive() && !entity.level().isClientSide && !entity.blockPosition().equals(blockedDropAt)) {
            if (entity.component(YukkuriComponents.MOUTH).releaseItems(Purpose.FIND, 40)) {
                cooldown = 1200;
                blockedDropAt = null;
            }
            else blockedDropAt = entity.blockPosition();
        }
    }

    /** A player sneaking in reaches into the nest and takes every treasure lying there. Returns how many were taken. */
    public int confiscate(Player player) {
        var lying = displays();
        if (lying.isEmpty()) return 0;
        var at = lying.getFirst().position();
        int taken = 0;
        for (var display : lying) {
            var stack = display.withdraw();
            if (!player.getInventory().add(stack)) player.drop(stack, false);
            taken++;
        }
        relist();
        GameplayLog.event(entity, "treasure", "confiscated player={} taken={} held={}", player.getUUID(), taken, count());
        robbedBy(player, at);
        return taken;
    }

    /** A player popped a display out with a hand: whoever it belonged to answers if it is loaded and perceived the take. */
    static void displayTaken(Player player, ServerLevel level, @Nullable UUID ownerId, Vec3 at) {
        if (ownerId != null && level.getEntity(ownerId) instanceof YukkuriEntity owner && owner.isAlive() && !owner.inert())
            owner.treasure().robbedBy(player, at);
    }

    private Map<UUID, Vec3> shown() {
        var out = new HashMap<UUID, Vec3>();
        for (var display : displays()) out.put(display.getUUID(), display.position());
        return out;
    }

    /** A theft by a player: seen or heard, it is answered at once as a loss; unseen, the owner finds the place bare when it next looks. */
    private void robbedBy(Player player, Vec3 at) {
        relist();
        if (Senses.perceives(entity, at, null, Cue.PICKUP_ITEM) == null) {
            GameplayLog.event(entity, "treasure", "taken unseen player={} at={}", player.getUUID(), GameplayLog.at(at));
            return;
        }
        kept.answered(level());
        grieve(player);
        entity.life().personality().treasureTaken(player.getUUID());
        entity.mind().feeling().wronged(player.getUUID(), .7f);
        GameplayLog.event(entity, "treasure", "taken seen player={} held={}", player.getUUID(), count());
    }

    /** The loss itself, the same whether the taker was seen or not: stress and the face of its own temper. */
    private void grieve(@Nullable Player thief) {
        entity.mind().add(15, thief == null ? "treasure_missed" : "treasure_taken");
        entity.showReaction(EmotionCourse.onsetFace(entity.mind().feeling().wrongedKind()), "treasure_stolen", FaceRules.Tier.LONG);
    }

    /** The place of a treasure it did not see taken is in view again: it is gone, and it grieves for it. */
    private void discovered() {
        grieve(null);
        GameplayLog.event(entity, "treasure", "missing found held={}", count());
    }
    /**
     * What a theft does to the one robbed, shared by the treasure snatch and the keepsake snatch: stress, the onset face of its
     * own temper, distrust of the taker and a lasting grudge. Returns the face it actually showed.
     */
    public static String aftermath(YukkuriEntity thief, YukkuriEntity victim, String what) {
        victim.mind().add(15, "treasure_stolen");
        String face = EmotionCourse.onsetFace(victim.mind().feeling().wrongedKind());
        String line = "doll".equals(what) ? "doll_stolen" : "treasure_stolen";
        victim.showReaction(face, line, FaceRules.Tier.LONG);
        victim.mind().feeling().robbed(thief.getUUID(), .7f);
        if (victim.level() instanceof ServerLevel level) YukkuriWorldData.get(level).relate(victim.getUUID(), thief.getUUID(), -12);
        GameplayLog.event(victim, "social", "aftermath what={} taker={} face={} closeness={}",
                what, thief.getUUID(), face, victim.life().personality().relation(thief.getUUID()).closeness());
        return face;
    }
    /**
     * A peer that wins a bullying bout takes one treasure lying within its mouth's reach (the loser's own, where the bout is);
     * it keeps it in its mouth and carries it home like any find. True if it did.
     */
    public boolean snatchFrom(YukkuriEntity victim) {
        if (victim == entity || full() || !mouthFree()) return false;
        var best = victim.treasure().displays().stream().filter(d -> ContactGeometry.inMouthReach(entity, d))
                .min(Comparator.comparingDouble(entity::distanceToSqr)).orElse(null);
        if (best == null) return false;
        var stack = best.withdraw();
        entity.component(YukkuriComponents.MOUTH).set(Purpose.FIND, stack);
        relist();
        victim.treasure().relist();
        aftermath(entity, victim, "treasure");
        Performances.play(entity, "joy.good_thing_found", Facts.of("thing_san"));
        GameplayLog.event(entity, "treasure", "snatched victim={} item={} held={} victimHeld={} holder=mouth",
                victim.getUUID(), stack.getItem(), count(), victim.treasure().count());
        return true;
    }
    /** The owner's treasures become loose items where they lie (its death, or a status clear). */
    public void dropAll() {
        if (entity.level().isClientSide) return;
        var lying = displays();
        int spawned = 0;
        for (var display : lying) if (display.release("owner_gone")) spawned++;
        relist();
        if (!lying.isEmpty()) GameplayLog.event(entity, "treasure", "drop attempted={} spawned={} held={}", lying.size(), spawned, count());
    }

    public CompoundTag save() {
        var tag = new CompoundTag(); tag.putInt("Cooldown", cooldown); return tag;
    }
    public void load(CompoundTag tag) {
        target = null; blockedDropAt = null; kept.clear(); listedAt = NEVER; listed = List.of();
        cooldown = Math.clamp(tag.getInt("Cooldown"), 0, 24000);
    }
}
