package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;

import io.github.longshou.mcyukkuri.status.GameplayLog;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.headwear.JunkHeadwear;
import io.github.longshou.mcyukkuri.body.MouthPlacement;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.ExecutorGate.Step;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.interaction.ItemContact;
import io.github.longshou.mcyukkuri.motor.ContactGeometry;
import io.github.longshou.mcyukkuri.motor.Feasibility;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.action.Face;
import io.github.longshou.mcyukkuri.motor.action.Pick;
import io.github.longshou.mcyukkuri.motor.action.PlaceMouthItem;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.life.BehaviorContinuity;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.event.WildEvents;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy.Purpose;
import io.github.longshou.mcyukkuri.motor.MouthReach.Take;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.settlement.Homes;
import io.github.longshou.mcyukkuri.settlement.ShelterBlockEntity;
import io.github.longshou.mcyukkuri.status.Identity;
import io.github.longshou.mcyukkuri.family.FamilyLife;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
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
 * design). Hunting for them is for the young (user 12-27, 12-28; {@link TreasureUrge}): a free-living juvenile with a home is sometimes
 * drawn to a tagged item lying near home, or near the grown one it follows out, carries it into its nest, lowers its head beside the bed
 * and sets it down with the mouth ({@link PlaceMouthItem}); it then lies flat on the floor as a
 * {@link PlacedTreasureEntity}, at most {@link #MAX} of them per owner. Those displays are the only store (the owner counts its own from
 * the world), so a player's right-click pops one out and the owner answers the take as a theft ({@link #displayTaken}). At night near home
 * it looks at them. A bored young one (a baby in the nest too) picks up one of its own or of a housemate, holds it and lays it down
 * again; a sibling that wants the same one settles it by a toy contest. Grown ones only keep what they have. Taking one away (a player sneaking at the home, {@link #confiscate}; a peer that wins a bullying bout, {@link #snatchFrom})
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
    /** The kept treasure it is going to play with. */
    private PlacedTreasureEntity toy;
    /** Whose kept treasure is in the mouth for play (its own or a housemate's); it goes back down as that owner's. */
    private final TreasureLoan<Vec3> loan = new TreasureLoan<>();
    /** The display a contest was won over: the one to go on to. */
    private UUID won;
    private boolean playing;
    private int playWait, playCooldown, playTicks, claimTicks, lent;
    private final ItemContact.Stand itemStand = new ItemContact.Stand();
    private final GoTo.Travel itemWalk = new GoTo.Travel();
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
        // Only a housemate borrows, wherever it has got to with the thing.
        lent = home == null ? 0 : (int) home.residentIds().stream().filter(id -> level().getEntity(id) instanceof YukkuriEntity other
                && other != entity && other.isAlive() && other.treasure().holdsLoanOf(entity.getUUID())).count();
    }
    private boolean holdsLoanOf(UUID owner) { return owner.equals(loan.owner()) && !carried().isEmpty(); }
    private void relist() {
        listedAt = NEVER;
        if (entity.level() instanceof ServerLevel) refreshDisplays();
    }
    /** What it owns: the ones lying in its nest and the ones held just now for play. */
    public int count() { return displays().size() + lent + (holdsLoanOf(entity.getUUID()) ? 1 : 0); }
    public List<ItemStack> items() { return displays().stream().map(PlacedTreasureEntity::item).toList(); }
    /** At the limit, or the place its displays lie in is out of reach of the world's loaded chunks (then it is not known). */
    public boolean full() {
        var home = Homes.of(entity);
        return count() >= MAX || home != null && !level().hasChunkAt(home.getBlockPos());
    }
    private ItemStack carried() { return entity.component(YukkuriComponents.MOUTH).stack(Purpose.FIND); }
    @Override public boolean active() { return target != null || toy != null || placing || picking || !carried().isEmpty(); }
    /** Carrying a found treasure home in the mouth (for the homecoming it announces). */
    public boolean carryingHome() { return loan.owner() == null && !carried().isEmpty() && treasure(carried()); }
    /** Held inventory and a short gaze reaction do not own this Goal's presentation. */
    @Nullable public String activity() {
        if (placing) return Behaviors.KEEPSAKE_SET;
        if (!carried().isEmpty()) return loan.owner() == null ? Behaviors.TREASURE_RETURN : null;
        return target != null && target.isAlive() || toy != null && toy.isAlive() ? Behaviors.TREASURE_SEEK : null;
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
        return "held=" + count() + " eligible=" + canCollect() + " youth=" + youth() + " home=" + (homePos() != null) + " scan=" + scanWait
                + " cooldown=" + cooldown + " carrying=" + !carried().isEmpty() + " target=" + (target != null) + " play=" + playWait
                + "/" + playCooldown + " toy=" + (toy != null);
    }
    private boolean mustStop() {
        return BehaviorContinuity.emergency(entity) || entity.life().isSleeping() || entity.life().hasUrgentNeed();
    }

    private boolean canCollect() {
        return !mustStop() && !entity.inert() && !entity.profile().houseBody() && !entity.pet().isPet()
                && !entity.operations().active() && !entity.groupInteraction().active() && !entity.dailyLife().active()
                && !entity.playLife().active() && (!entity.family().active() || youth() > 0 && entity.family().errand())
                && !WildEvents.reserved(entity) && entity.life().activity().equals(Behaviors.IDLE);
    }
    private BlockPos homePos() {
        var home = Homes.of(entity);
        return home == null ? null : home.entrance();
    }
    private double curious() { return entity.life().personality().temperament().curious(); }
    private double youth() {
        var family = entity.family();
        return TreasureUrge.youth(family.adult(), family.subadult(), family.age(), curious());
    }

    private static double across(Vec3 from, BlockPos to) { return from.subtract(Vec3.atBottomCenterOf(to)).horizontalDistance(); }

    /** A young one goes no farther for a pretty thing than its family's tether allows: the den while it is kept home, the band round
     *  the grown one or nest it holds to, else a short way from home. */
    private boolean nearHome(Vec3 at) {
        var family = entity.family();
        var home = Homes.of(entity);
        if (family.keptHome()) return home != null && across(at, home.getBlockPos()) <= 5;
        var leash = family.roamingLeash();
        if (leash != null) return across(at, leash.anchor()) <= leash.far() + .5;
        var t = entity.life().personality().temperament();
        return home != null && across(at, home.entrance()) <= TreasureUrge.homeReach(t.curious(), t.timid());
    }

    /** Whether the walk to the bed is one it may take now: a young one out with a grown one holds its find until home is in reach. */
    private boolean homeInReach() {
        var leash = youth() > 0 ? entity.family().roamingLeash() : null;
        var home = Homes.of(entity);
        return leash == null || home == null || across(Vec3.atBottomCenterOf(home.entrance()), leash.anchor()) <= leash.far() + 2;
    }

    /** Every tick from the entity: cooldowns, display cache refresh, and the bedtime look at the treasures. */
    public void clock() {
        if (entity.level().isClientSide) return;
        if (entity.level().getGameTime() - listedAt >= COUNT_CACHE) refreshDisplays();
        if (cooldown > 0) cooldown--;
        if (playCooldown > 0) playCooldown--;
        if (playWait > 0) playWait--;
        if (claimTicks > 0) claimTicks--;
        if (entity.life().isSleeping() && entity.tickCount % 600 == 0 && displays().stream().anyMatch(d -> entity.distanceToSqr(d) <= 9))
            entity.mind().soothe(1, "treasure_sleep");
        if (loan.owner() != null && !picking && !placing && carried().isEmpty()) mouthLost();
        // Water can refuse a drop. On dry ground an urgent need still prevents the treasure goal from starting.
        if (!picking && !placing && !carried().isEmpty() && entity.onGround() && !entity.isInWaterOrBubble()
                && (blockedDropAt != null || mustStop() || loan.owner() != null && !playing)) releaseFind(false);
        if (entity.expedition().seeking()) scanWait = Math.min(scanWait, 10);
        if (scanWait > 0) scanWait--;
        if (entity.tickCount % 10 == 0) for (var ignored : kept.lookOver(entity, shown())) discovered();
        if (gazeWait > 0) { gazeWait--; return; }
        gazeWait = 100;
        if (count() == 0 || !level().isNight() || active() || !canCollect() || entity.getRandom().nextInt(6) != 0) return;
        var home = homePos();
        if (home == null || entity.blockPosition().distSqr(home) > 36) return;
        entity.getNavigation().stop();
        Performances.play(entity, "joy.good_thing_found", Facts.of("thing_san_admire"));
    }

    @Override protected boolean eligible() {
        return keepRunningOr(() -> {
            if (!carried().isEmpty()) return loan.owner() == null && blockedDropAt == null && canCollect()
                    && homeInReach() && homePos() != null && !entity.settlement().migrating();
            return mayFind() && scanWait == 0 || mayPlay();
        });
    }

    /** Whether it may pick up a loose thing at all: a grown stray its makeshift headwear, a young one (or an explorer) a treasure. */
    private boolean mayFind() {
        if (entity.expedition().active() && !entity.expedition().seeking()) return false;
        if (!canCollect() || !mouthFree() || !EventHooks.canEntityGrief(level(), entity)) return false;
        return junkWanted() || treasureWanted();
    }
    private boolean junkWanted() { return (entity.expedition().seeking() || entity.family().adult()) && wantsJunk(); }
    private boolean treasureWanted() {
        return youth() > 0 && entity.family().stage() != FamilyLife.Stage.BABY && cooldown == 0 && !full() && homePos() != null;
    }
    private boolean mayPlay() {
        return youth() > 0 && !entity.expedition().active() && (claimTicks > 0 || playWait == 0 && playCooldown == 0)
                && canCollect() && mouthFree() && EventHooks.canEntityGrief(level(), entity);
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
            if (toy != null || loan.owner() != null)
                return List.of(offer("treasure_play", TreasureUrge.playWant(t.curious(), boredom), true));
            double want = !carried().isEmpty()
                    ? carryingWant(t.attached(), t.cocky(), entity.life().nutrition())
                    : findWant(target != null && JunkHeadwear.isItem(target.getItem()), exploring, t.curious(), t.cocky(), boredom);
            return List.of(offer("treasure", want, !carried().isEmpty()));
        }
        var out = new ArrayList<Desire>(2);
        ItemEntity item = mayFind() && scanWait == 0 ? peekItem() : null;
        if (item != null)
            out.add(offer("treasure", findWant(JunkHeadwear.isItem(item.getItem()), exploring, t.curious(), t.cocky(), boredom), false));
        if (mayPlay() && peekToy() != null) out.add(offer("treasure_play", TreasureUrge.playWant(t.curious(), boredom), false));
        return out;
    }
    private Desire offer(String intent, double want, boolean holding) {
        return Desire.offer("social", intent, null, want, 0, Tier.ORDINARY,
                () -> List.of(entity.blockPosition(), holding), () -> intent);
    }

    private ItemEntity peekItem() {
        boolean junk = junkWanted();
        boolean treasure = treasureWanted();
        return junk || treasure ? nearest(entity.expedition().seeking(), junk, treasure) : null;
    }

    private ItemEntity nearest(boolean looking, boolean junk, boolean treasure) {
        ItemEntity best = null; double bestDist = 1e9;
        for (var item : level().getEntitiesOfClass(ItemEntity.class, entity.getBoundingBox().inflate(16, 3, 16),
                i -> i.isAlive() && !i.hasPickUpDelay() && !itemStand.refused(entity, i) && (junk && JunkHeadwear.isItem(i.getItem()) || treasure && treasure(i.getItem())))) {
            double d = entity.distanceToSqr(item);
            if (d >= bestDist) continue;
            if (JunkHeadwear.isItem(item.getItem())) {
                if (d > 36 || !entity.hasLineOfSight(item) || ItemContact.reachable(entity, item.position()) == null) continue;
            } else if (!Senses.sees(entity, item) || !looking && !nearHome(item.position())) continue;
            else if (!entity.life().reachable(item.blockPosition(), false)) continue;
            best = item; bestDist = d;
        }
        return best;
    }

    /** The kept treasure it would play with: the one it won, else the nearest of its own or a housemate's that it sees. */
    private PlacedTreasureEntity peekToy() {
        var home = Homes.of(entity);
        return level().getEntitiesOfClass(PlacedTreasureEntity.class, entity.getBoundingBox().inflate(8, 2, 8),
                        d -> d.isAlive() && !itemStand.refused(entity, d) && d.owner() != null
                                && (d.belongsTo(entity) || home != null && home.residentIds().contains(d.owner()))
                                && nearHome(d.position()) && playPlace(d) && Senses.sees(entity, d))
                .stream().min(Comparator.<PlacedTreasureEntity, Boolean>comparing(d -> claimTicks == 0 || !d.getUUID().equals(won))
                        .thenComparingDouble(entity::distanceToSqr)).orElse(null);
    }
    /** A baby plays with a treasure only when both are inside the nest. */
    private boolean playPlace(PlacedTreasureEntity display) {
        if (entity.family().stage() != FamilyLife.Stage.BABY) return true;
        var home = Homes.of(entity);
        return home != null && home.holds(entity)
                && (home.contains(display.blockPosition()) || home.interior().contains(display.position()));
    }

    @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        if (!(offer.desire().intentId().equals("treasure_play") ? preparePlay() : prepare())) return false;
        if (youth() > 0) entity.family().leaveErrand();
        closestHome = Double.POSITIVE_INFINITY;
        return true;
    }

    private boolean preparePlay() {
        if (!carried().isEmpty() || !mayPlay()) return false;
        boolean claimed = claimTicks > 0;
        playWait = 100 + entity.getRandom().nextInt(100);
        if (!claimed && entity.getRandom().nextDouble() >= playChance()) return false;
        var best = peekToy();
        if (best == null) return false;
        toy = best; itemStand.clear(); elapsed = 0;
        return true;
    }
    private double playChance() {
        return TreasureUrge.playChance(youth(), curious(), entity.dailyLife().boredom(), entity.life().nutrition(), entity.mind().unease());
    }

    private boolean prepare() {
        if (!carried().isEmpty()) return loan.owner() == null && blockedDropAt == null && canCollect() && homeInReach();
        boolean looking = entity.expedition().seeking();
        if (scanWait > 0 || !mayFind()) return false;
        boolean junk = junkWanted();
        boolean treasure = treasureWanted();
        scanWait = looking ? 10 : 200 + entity.getRandom().nextInt(100);
        // an explorer is already looking for finds
        treasure &= looking || entity.getRandom().nextDouble() < TreasureUrge.findChance(youth(), curious(), entity.dailyLife().boredom(),
                entity.life().nutrition(), entity.mind().unease());
        if (!junk && !treasure) return false;
        var best = nearest(looking, junk, treasure);
        if (best == null) return false;
        target = best; itemStand.clear(); elapsed = 0;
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
        if (loan.owner() != null) return playing && !carried().isEmpty();
        if (toy != null) return toy.isAlive();
        return !carried().isEmpty() && blockedDropAt == null && homeInReach() && !entity.settlement().migrating() || target != null && target.isAlive()
                && (treasure(target.getItem()) || JunkHeadwear.isItem(target.getItem()) && wantsJunk());
    }
    @Override public Step advance() {
        stepBody();
        return stillValid() ? Step.RUNNING : Step.DONE;
    }
    private void pickedUp() {
        GameplayLog.event(entity, "treasure", "picked up drop={} item={} remaining={} holder=mouth", target.getUUID(),
                carried().getItem(), target.getItem().getCount());
        target = null; itemStand.clear(); elapsed = 0;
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
            if (loan.owner() != null) { startPlaying(); return; }
            pickedUp();
            entity.expedition().foundTreasure();
            return;
        }
        var carried = carried();
        if (loan.owner() != null) {
            if (carried.isEmpty()) stop();
            else layBack();
            return;
        }
        if (toy != null) {
            comeToToy();
            return;
        }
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
            var way = itemStand.come("find", entity, target, 1, itemWalk);
            if (way == IntentRunner.Result.RUNNING) return;
            if (way != IntentRunner.Result.DONE || !mouthFree() || !EventHooks.canEntityGrief(level(), entity)) { stop(); return; }
            Predicate<ItemStack> into = one -> {
                if (!mouth.canHold(Purpose.FIND)) return false;
                mouth.set(Purpose.FIND, one);
                return true;
            };
            if (!JunkHeadwear.isItem(target.getItem())) {
                if (entity.motor().run(this, new Pick(target, into))) picking = true; else stop();
                return;
            }
            var took = JunkHeadwear.onDryGround(entity) ? ItemContact.take(entity, target, into) : Take.GONE;
            if (took == Take.GONE) stop();
            else if (took == Take.TAKEN) pickedUp();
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
                // Held up outside, the way in is the trouble and not this stand: another stand would be the same walk, so it waits (the
                // 400-tick budget). Inside, the stand itself is the trouble and the next place round the bed is tried.
                var home = Homes.of(entity);
                if (home == null || inside(home)) nextStand();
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

    /** To the kept treasure; a sibling that wants it too settles it by a contest, else the mouth takes it. */
    private void comeToToy() {
        if (!toy.isAlive()) { stop(); return; }
        entity.getLookControl().setLookAt(toy, 30, 30);
        var way = itemStand.come("play_treasure", entity, toy, 1, itemWalk);
        if (way == IntentRunner.Result.RUNNING) return;
        if (way != IntentRunner.Result.DONE || !mouthFree()) { stop(); return; }
        var display = toy;
        if (claimTicks == 0) {
            var rival = rivalFor(display);
            if (rival != null && entity.groupInteraction().contest(rival, new TreasurePrize(display))) {
                stop();
                return;
            }
        }
        // A contest winner speaks its claim before its mouth is full.
        if (entity.hasDelayedLine() || entity.speechBusyUntil() > entity.level().getGameTime()) return;
        var mouth = entity.component(YukkuriComponents.MOUTH);
        if (entity.motor().run(this, new Pick(source(display), one -> {
            if (!mouth.canHold(Purpose.FIND)) return false;
            mouth.set(Purpose.FIND, one);
            return true;
        }, YukkuriAction.MOUTH_ITEM_PICK.id()))) {
            picking = true;
        } else stop();
    }

    /** A young housemate beside the same treasure that is after it too, by its own boredom and temper. */
    private YukkuriEntity rivalFor(PlacedTreasureEntity display) {
        var home = Homes.of(entity);
        if (home == null) return null;
        return level().getEntitiesOfClass(YukkuriEntity.class, display.getBoundingBox().inflate(3, 1, 3),
                        other -> other != entity && other.isAlive() && home.residentIds().contains(other.getUUID())
                                && Senses.sees(entity, other) && Senses.sees(other, display) && other.treasure().alsoAfter(display))
                .stream().min(Comparator.comparingDouble(display::distanceToSqr)).orElse(null);
    }
    private boolean alsoAfter(PlacedTreasureEntity display) {
        return youth() > 0 && playCooldown == 0 && mouthFree() && !mustStop() && playPlace(display)
                && (toy == display || entity.getRandom().nextDouble() < playChance());
    }

    /** The display as the mouth takes it: the owner keeps owning it, and does not count it missing. */
    private Pick.Source source(PlacedTreasureEntity display) {
        return new Pick.Source() {
            @Override public ItemStack item() { return display.isAlive() ? display.item() : ItemStack.EMPTY; }
            @Override public double gap(YukkuriEntity body) { return ItemContact.gap(body, display); }
            @Override public void take() {
                loan.lend(display.owner(), display.getUUID(), display.position());
                if (level().getEntity(display.owner()) instanceof YukkuriEntity owner) owner.treasure().kept.forget(display.getUUID());
                var taken = display.withdraw();
                relist();
                // Logged at the bite: from this tick on the thing is in the mouth, not on the floor.
                GameplayLog.event(entity, "treasure", "play picked up item={} owner={} holder=mouth", taken.getItem(), loan.owner());
            }
            @Override public Vec3 at() { return display.position(); }
        };
    }

    private void startPlaying() {
        playing = true;
        toy = null; claimTicks = 0; itemStand.clear(); elapsed = 0;
        playTicks = 40 + entity.getRandom().nextInt(40) + (int) (40 * curious());
        SurfaceApproach.stopWalking(entity);
        Performances.play(entity, "joy.good_thing_found", Facts.of("thing_san_play"));
    }

    /** It holds the thing a while, then lays it down on free floor beside itself. */
    private void layBack() {
        SurfaceApproach.stopWalking(entity);
        if (playTicks > 0) {
            playTicks--;
            return;
        }
        if (aim == null) {
            double reach = Math.max(.18, MouthPlacement.position(entity).subtract(entity.position()).horizontalDistance());
            var around = level().getEntitiesOfClass(PlacedTreasureEntity.class, entity.getBoundingBox().inflate(2))
                    .stream().map(d -> plan(d.position())).toList();
            var dir = TreasureSpots.direction(plan(entity.position()), reach, entity.yBodyRot, around, p -> lands(p, entity.getY()));
            if (dir == null) { stop(); return; }
            aim = entity.position().add(dir.x(), 0, dir.z());
        }
        float yaw = SurfaceApproach.yaw(entity.position(), aim);
        if (Math.abs(Mth.wrapDegrees(yaw - entity.yBodyRot)) > Face.FACE_ARRIVED) {
            if (entity.motor().owner() != this || entity.motor().current() == null) entity.motor().run(this, new Face(yaw));
            return;
        }
        var at = aim;
        placeAction = new PlaceMouthItem(Purpose.FIND, new PlaceMouthItem.Site() {
            @Override public Vec3 at() { return at; }
            @Override public Feasibility mouthAt(YukkuriEntity actor, Vec3 mouth) { return Feasibility.pass(); }
            @Override public Entity release(YukkuriEntity actor, ItemStack one) { return lay(one, loan.owner()); }
            @Override public String detail() { return "play owner=" + loan.owner(); }
        });
        if (entity.motor().run(this, placeAction)) {
            placing = true;
            elapsed = 1;
        } else stop();
    }

    /** One display of {@code owner}'s on the floor under the mouth; null when that floor refuses it. */
    private PlacedTreasureEntity lay(ItemStack one, UUID owner) {
        var ground = ItemContact.releaseSurface(entity, MouthPlacement.position(entity));
        var display = ground == null ? null
                : PlacedTreasureEntity.place(level(), one, ground, SurfaceApproach.yaw(ground, entity.position()), owner);
        if (display != null) relist();
        return display;
    }

    private void playedOut() {
        var shown = placeAction.released();
        placing = false;
        placeAction = null;
        loan.letGo(true, false);
        playing = false;
        playCooldown = 1200 + entity.getRandom().nextInt(1200);
        entity.dailyLife().entertained(25);
        entity.showReaction("happy", "", FaceRules.Tier.MEDIUM);
        relist();
        GameplayLog.event(entity, "treasure", "play laid down display={} boredom={}", shown == null ? null : shown.getUUID(),
                entity.dailyLife().boredom());
        stop();
    }

    /** The verdict of a toy contest over {@code display}: the winner goes on to play with it, the loser gives way for a while. */
    void contested(PlacedTreasureEntity display, boolean won) {
        if (won && display.isAlive()) {
            claimTicks = 200;
            this.won = display.getUUID();
            playCooldown = 0;
        } else playCooldown = 1200;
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
        return home.holds(entity);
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
        if (loan.owner() != null) { playedOut(); return; }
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
        playing = false;
        // A young one whose grown one leads away keeps its find in its mouth and takes it home later.
        if (loan.owner() != null || mustStop() || homeInReach()) releaseFind(false);
        itemWalk.stop();
        toy = null;
        target = null; itemStand.clear(); elapsed = 0; SurfaceApproach.stopWalking(entity);
    }

    /** The mouth has to be empty now: whatever it was doing with the thing ends and the thing goes down. */
    public void putDown() {
        stop();
        releaseFind(true);
    }

    /** {@code forced}: the mouth has to be empty even where a borrowed treasure cannot be laid down as its owner's. */
    private void releaseFind(boolean forced) {
        // Borrowed for play, it goes down as its owner's treasure again, or stays in the mouth until there is floor for it.
        if (loan.owner() != null) {
            if (entity.level().isClientSide || !entity.isAlive()) return;
            if (carried().isEmpty()) { mouthLost(); return; }
            var mouth = entity.component(YukkuriComponents.MOUTH);
            boolean laid = lay(carried(), loan.owner()) != null;
            if (laid) mouth.takeFirst(Purpose.FIND);
            else if (!forced || !mouth.releaseItems(Purpose.FIND, 40)) return;
            else cooldown = 1200;
            tellOwner(loan.letGo(laid, forced), null);
            return;
        }
        // A find that could not be taken home is put down where the individual stands, never destroyed.
        if (!carried().isEmpty() && entity.isAlive() && !entity.level().isClientSide && !entity.blockPosition().equals(blockedDropAt)) {
            if (entity.component(YukkuriComponents.MOUTH).releaseItems(Purpose.FIND, 40)) {
                cooldown = 1200;
                blockedDropAt = null;
            }
            else blockedDropAt = entity.blockPosition();
        }
    }

    /** The thing left this mouth without going back down: it went with the remains, or something else emptied the mouth. */
    public void mouthLost() { tellOwner(loan.lose(), null); }

    private void tellOwner(TreasureLoan.Lent<Vec3> lost, @Nullable YukkuriEntity thief) {
        if (lost != null && level().getEntity(lost.owner()) instanceof YukkuriEntity owner && owner.isAlive() && owner != thief)
            owner.treasure().lentLost(lost, entity, thief);
    }

    /** A lent treasure is gone: a taker it sees or hears is answered at once, else it finds the place bare when it next looks. */
    private void lentLost(TreasureLoan.Lent<Vec3> lost, YukkuriEntity carrier, @Nullable YukkuriEntity thief) {
        relist();
        boolean seen = thief != null && Senses.perceives(entity, carrier.getEyePosition(), null, Cue.PICKUP_ITEM) != null;
        if (seen) aftermath(thief, entity, "treasure");
        else if (lost.display() != null) kept.lost(lost.display(), lost.lay());
        GameplayLog.event(entity, "treasure", "lent lost carrier={} seen={} held={}", carrier.getUUID(), seen, count());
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
        if (Senses.perceives(entity, at.add(0, io.github.longshou.mcyukkuri.perception.Hearing.FLOOR_CLEARANCE, 0), null, Cue.PICKUP_ITEM) == null) {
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
        // Or the one the victim holds in its own mouth to play with.
        if (best == null && (victim.treasure().loan.owner() == null || victim.treasure().carried().isEmpty()
                || !ContactGeometry.inMouthReach(entity, victim))) return false;
        ItemStack stack;
        TreasureLoan.Lent<Vec3> lent = null;
        if (best != null) stack = best.withdraw();
        else {
            stack = victim.component(YukkuriComponents.MOUTH).takeFirst(Purpose.FIND);
            lent = victim.treasure().loan.lose();
            victim.treasure().stop();
        }
        entity.component(YukkuriComponents.MOUTH).set(Purpose.FIND, stack);
        relist();
        victim.treasure().relist();
        aftermath(entity, victim, "treasure");
        // The one it belongs to loses it too, when that is someone else.
        if (lent != null && !lent.owner().equals(victim.getUUID())) victim.treasure().tellOwner(lent, entity);
        Performances.play(entity, "joy.good_thing_found", Facts.of("thing_snatch"));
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
        var tag = new CompoundTag(); tag.putInt("Cooldown", cooldown);
        if (loan.owner() != null) tag.putUUID("Borrowed", loan.owner());
        return tag;
    }
    public void load(CompoundTag tag) {
        target = null; toy = null; playing = false; claimTicks = 0; lent = 0; itemStand.clear(); blockedDropAt = null; kept.clear();
        listedAt = NEVER; listed = List.of();
        loan.letGo(true, false);
        if (tag.hasUUID("Borrowed")) loan.lend(tag.getUUID("Borrowed"), null, null);
        cooldown = Math.clamp(tag.getInt("Cooldown"), 0, 24000);
    }
}
