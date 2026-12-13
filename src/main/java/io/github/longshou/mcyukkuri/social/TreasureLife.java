package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.entity.presentation.FaceTier;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;

import io.github.longshou.mcyukkuri.status.GameplayLog;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.headwear.JunkHeadwear;
import io.github.longshou.mcyukkuri.body.MouthPlacement;
import io.github.longshou.mcyukkuri.interaction.ItemContact;
import io.github.longshou.mcyukkuri.motor.ContactGeometry;
import io.github.longshou.mcyukkuri.motor.Feasibility;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.action.Face;
import io.github.longshou.mcyukkuri.motor.action.PlaceMouthItem;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.event.WildEvents;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy.Purpose;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.settlement.Homes;
import io.github.longshou.mcyukkuri.status.Identity;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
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
import net.minecraft.world.entity.ai.goal.Goal;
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
public final class TreasureLife extends Goal implements MotorOwner {
    public static final TagKey<Item> TAG = TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("mcyukkuri", "yukkuri_treasure"));
    public static final int MAX = 3;
    /** The displays of one owner lie in its nest: the cells of a den are a few blocks deep, so a dozen covers any of them. */
    private static final double DISPLAY_RANGE = 12;
    private static final int COUNT_CACHE = 10;
    /** A list time far enough back that the next look is always fresh (not Long.MIN_VALUE, which overflows the age). */
    private static final long NEVER = -1_000_000;
    /** Where one treasure is put down: the standing cell and the point the head turns to. */
    private record Spot(Vec3 stand, Vec3 at, BlockPos bed) {}

    private final YukkuriEntity entity;
    private ItemEntity target;
    private BlockPos blockedDropAt, missedAt;
    private int cooldown, scanWait, gazeWait, elapsed;
    private double closestHome;
    private Spot spot;
    private PlaceMouthItem placeAction;
    private boolean placing;
    private long listedAt = NEVER;
    private List<PlacedTreasureEntity> listed = List.of();

    public TreasureLife(YukkuriEntity entity) {
        this.entity = entity; setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        scanWait = 40 + entity.getRandom().nextInt(100);
    }
    @Override public String ownerId() { return "treasure"; }

    // ==== the displays ====
    /** This owner's displays in and around its home (or where it stands without one); empty while that place is not loaded. */
    public List<PlacedTreasureEntity> displays() {
        long now = entity.level().getGameTime();
        if (now - listedAt >= COUNT_CACHE) {
            listedAt = now;
            var home = Homes.of(entity);
            var at = home == null ? entity.blockPosition() : home.getBlockPos();
            listed = !level().hasChunkAt(at) ? List.of() : level().getEntitiesOfClass(PlacedTreasureEntity.class,
                    new AABB(at).inflate(DISPLAY_RANGE, 4, DISPLAY_RANGE), d -> d.belongsTo(entity));
        }
        return listed.stream().filter(d -> d.isAlive()).toList();
    }
    private void relist() { listedAt = NEVER; }
    public int count() { return displays().size(); }
    public List<ItemStack> items() { return displays().stream().map(PlacedTreasureEntity::item).toList(); }
    /** At the limit, or the place its displays lie in is out of reach of the world's loaded chunks (then it is not known). */
    public boolean full() {
        var home = Homes.of(entity);
        return count() >= MAX || home != null && !level().hasChunkAt(home.getBlockPos());
    }
    private ItemStack carried() { return entity.component(YukkuriComponents.MOUTH).stack(Purpose.FIND); }
    @Override public boolean active() { return target != null || placing || !carried().isEmpty(); }
    /** Held inventory and a short gaze reaction do not own this Goal's presentation. */
    @Nullable public String activity() {
        if (placing) return Behaviors.KEEPSAKE_SET;
        if (!carried().isEmpty()) return Behaviors.TREASURE_RETURN;
        return target != null && target.isAlive() ? Behaviors.TREASURE_SEEK : null;
    }

    public static boolean treasure(ItemStack stack) { return !stack.isEmpty() && stack.is(TAG); }
    /** Direct insertion (status writer): the treasure is laid where it stands, or at the nest. */
    public boolean add(ItemStack stack) {
        if (!treasure(stack) || full()) return false;
        var home = Homes.of(entity);
        var bed = home == null ? null : home.bed(entity.getUUID());
        var from = bed == null ? entity.position() : home.restSpot(bed);
        var ground = ItemContact.releaseSurface(entity, from.add(0, .3, 0));
        if (ground == null || PlacedTreasureEntity.place(level(), stack, ground, entity.getYRot(), entity.getUUID()) == null) return false;
        relist();
        GameplayLog.event(entity, "treasure", "stored item={} count=1 held={}", stack.getItem(), count());
        return true;
    }
    private ServerLevel level() { return (ServerLevel) entity.level(); }

    /** Why it is or is not looking for finds right now (status observation). */
    public String describe() {
        return "held=" + count() + " eligible=" + eligible() + " home=" + (homePos() != null) + " scan=" + scanWait + " cooldown=" + cooldown
                + " carrying=" + !carried().isEmpty() + " target=" + (target != null);
    }
    private boolean eligible() {
        return entity.isAlive() && !entity.inert() && !entity.isPanicking() && !entity.isCommandPlaying()
                && !entity.profile().houseBody() && !entity.pet().isPet() && !entity.life().isSleeping() && !entity.life().hasUrgentNeed()
                && !entity.operations().active() && !entity.groupInteraction().active() && !entity.dailyLife().active()
                && !entity.playLife().active() && !entity.family().active() && !entity.isInWaterOrBubble()
                && !WildEvents.reserved(entity) && entity.life().activity().equals(Behaviors.IDLE);
    }
    private BlockPos homePos() {
        var home = Homes.of(entity);
        return home == null ? null : home.entrance();
    }

    /** Every tick from the entity: cooldowns, and the bedtime look at the treasures. */
    public void clock() {
        if (entity.level().isClientSide) return;
        if (cooldown > 0) cooldown--;
        if (entity.expedition().seeking()) scanWait = Math.min(scanWait, 10);
        if (scanWait > 0) scanWait--;
        if (missedAt != null && Senses.awake(entity) && Senses.sees(entity, Vec3.atCenterOf(missedAt), (BlockPos) null, null)) discovered();
        if (gazeWait > 0) { gazeWait--; return; }
        gazeWait = 100;
        if (count() == 0 || !level().isNight() || active() || !eligible() || entity.getRandom().nextInt(6) != 0) return;
        var home = homePos();
        if (home == null || entity.blockPosition().distSqr(home) > 36) return;
        entity.getNavigation().stop();
        Performances.play(entity, "joy.good_thing_found", Facts.of("thing_san"));
    }

    @Override public boolean canUse() {
        if (!carried().isEmpty()) return eligible() && !entity.blockPosition().equals(blockedDropAt);
        boolean looking = entity.expedition().seeking();
        if (entity.expedition().active() ? !looking : !entity.family().adult()) return false;
        if (scanWait > 0 || !eligible() || !mouthFree()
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

    @Override public void start() { closestHome = Double.POSITIVE_INFINITY; }

    @Override public boolean canContinueToUse() {
        if (!entity.isAlive() || entity.isPanicking() || entity.life().isSleeping()) return false;
        if (placing) return true;
        if (elapsed > 400) return false;
        return !carried().isEmpty() && !entity.blockPosition().equals(blockedDropAt) || target != null && target.isAlive()
                && (treasure(target.getItem()) || JunkHeadwear.isItem(target.getItem()) && wantsJunk());
    }
    @Override public boolean requiresUpdateEveryTick() { return true; }
    @Override public void tick() {
        elapsed++;
        var mouth = entity.component(YukkuriComponents.MOUTH);
        if (placing) {
            if (entity.motor().owner() == this && entity.motor().current() != null) return;
            if (carried().isEmpty()) delivered();
            else stop();
            return;
        }
        var carried = carried();
        if (!carried.isEmpty() && blockedDropAt != null) { stop(); return; }
        if (carried.isEmpty()) {
            if (target == null) return;
            entity.getLookControl().setLookAt(target, 30, 30);
            boolean junk = JunkHeadwear.isItem(target.getItem());
            if (junk ? ItemContact.reaches(entity, target) && JunkHeadwear.onDryGround(entity) : entity.distanceToSqr(target) < 1.2) {
                if (!mouthFree() || target.hasPickUpDelay() || !EventHooks.canEntityGrief(level(), entity)) { stop(); return; }
                var stack = target.getItem().copy();
                mouth.set(Purpose.FIND, stack.split(1));
                GameplayLog.event(entity, "treasure", "picked up drop={} item={} remaining={} holder=mouth", target.getUUID(), carried().getItem(), stack.getCount());
                if (stack.isEmpty()) target.discard(); else target.setItem(stack);
                target = null; elapsed = 0;
                if (junk) SurfaceApproach.stopWalking(entity);
                else entity.expedition().foundTreasure();
            } else if (junk) {
                var stand = ItemContact.approach(entity, target.position());
                SurfaceApproach.walk(entity, stand, 1);
                if (SurfaceApproach.lastResult(entity, stand) == SurfaceApproach.Result.BLOCKED) stop();
            } else if (elapsed % 10 == 1 && !entity.life().navigate(target.blockPosition(), 1, false)) stop();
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
            if (SurfaceApproach.walkResult(entity, spot.stand(), null, 1.0) == SurfaceApproach.Result.BLOCKED) stop();
            return;
        }
        SurfaceApproach.stopWalking(entity);
        float yaw = SurfaceApproach.yaw(entity.position(), spot.at());
        if (Math.abs(Mth.wrapDegrees(yaw - entity.yBodyRot)) > Face.FACE_ARRIVED) {
            if (entity.motor().owner() != this || entity.motor().current() == null) entity.motor().run(this, new Face(yaw));
            return;
        }
        placeAction = new PlaceMouthItem(Purpose.FIND, new Site(spot));
        if (entity.motor().run(this, placeAction)) {
            placing = true;
            elapsed = 1;
        } else stop();
    }

    /** The treasure leaves the mouth onto the nest floor beside the bed: the owner's own home, never anyone else's. */
    private Spot spot() {
        var home = Homes.of(entity);
        var bed = home == null ? null : home.bed(entity.getUUID());
        if (bed == null) return null;
        Vec3 stand = home.restSpot(bed);
        float inward = SurfaceApproach.yaw(stand, Vec3.atBottomCenterOf(home.entrance()));
        double reach = Math.max(.18, MouthPlacement.position(entity).subtract(entity.position()).horizontalDistance());
        var lying = displays();
        // The first free place toward the doorway, then to each side and further round: one treasure never covers another.
        for (float turn : new float[] {0, 50, -50, 100, -100, 150, -150}) {
            double angle = Math.toRadians(inward + turn);
            var dir = new Vec3(-Math.sin(angle), 0, Math.cos(angle));
            var point = stand.add(dir.scale(reach));
            if (lying.stream().anyMatch(d -> d.position().subtract(point).horizontalDistance() < .4)
                    || !ItemContact.hasReleaseSupport(entity, point.add(0, .25, 0))) continue;
            return new Spot(stand, stand.add(dir), bed);
        }
        return null;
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
        Site(Spot place) { this.place = place; }
        @Override public Vec3 at() { return place.at(); }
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
    @Override public void stop() {
        if (placing && placeAction.released() != null && carried().isEmpty()) { delivered(); return; }
        if (entity.motor().owner() == this) entity.motor().cancel(this, "treasure_stop");
        placing = false;
        placeAction = null;
        spot = null;
        // A find that could not be taken home is put down where the individual stands, never destroyed.
        if (!carried().isEmpty() && entity.isAlive() && !entity.level().isClientSide && !entity.blockPosition().equals(blockedDropAt)) {
            if (entity.component(YukkuriComponents.MOUTH).releaseItems(Purpose.FIND, 40)) {
                cooldown = 1200;
                blockedDropAt = null;
            }
            else blockedDropAt = entity.blockPosition();
        }
        target = null; elapsed = 0; SurfaceApproach.stopWalking(entity);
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

    /** A theft by a player: seen or heard, it is answered at once as a loss; unseen, the owner finds the place bare when it next looks. */
    private void robbedBy(Player player, Vec3 at) {
        relist();
        if (Senses.perceives(entity, at, null, Cue.PICKUP_ITEM) == null) {
            missedAt = BlockPos.containing(at);
            GameplayLog.event(entity, "treasure", "taken unseen player={} at={}", player.getUUID(), GameplayLog.at(at));
            return;
        }
        grieve(player);
        entity.life().personality().treasureTaken(player.getUUID());
        entity.mind().feeling().wronged(player.getUUID(), .7f);
        GameplayLog.event(entity, "treasure", "taken seen player={} held={}", player.getUUID(), count());
    }

    /** The loss itself, the same whether the taker was seen or not: stress and the face of its own temper. */
    private void grieve(@Nullable Player thief) {
        entity.mind().add(15, thief == null ? "treasure_missed" : "treasure_taken");
        entity.showReaction(EmotionCourse.onsetFace(entity.mind().feeling().wrongedKind()), "treasure_stolen", FaceTier.Tier.LONG);
    }

    /** The place of a treasure it did not see taken is in view again: it is gone, and it grieves for it. */
    private void discovered() {
        missedAt = null;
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
        victim.showReaction(face, line, FaceTier.Tier.LONG);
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
        target = null; blockedDropAt = null; missedAt = null; relist();
        cooldown = Math.clamp(tag.getInt("Cooldown"), 0, 24000);
    }
}
