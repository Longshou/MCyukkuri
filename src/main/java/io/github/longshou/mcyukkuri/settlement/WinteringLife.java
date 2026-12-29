package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.life.Sighting;
import io.github.longshou.mcyukkuri.life.WinterPolicy;
import io.github.longshou.mcyukkuri.status.GameplayLog;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.season.Season;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.ExecutorGate;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Tier;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import io.github.longshou.mcyukkuri.rare.RareForms;

/** Optional winter sheltering, not hibernation. Owns no items and grants no physiological rewards. */
public final class WinteringLife {
    private final YukkuriEntity entity;
    private BlockPos target;
    private boolean running, staying, mealRoute, yielded;
    private final GoTo.Travel travel = new GoTo.Travel();
    private final GoTo.Travel mealTravel = new GoTo.Travel();
    private static final long STAY_TICKS = 400;
    private long startedAt, stayUntil;
    private int mealTicks, yieldLeft;
    private long nextStay, nextMeal, probeAt;
    private BlockPos probed;
    /** Mouth contact with the home's forage pile while taking a stored meal. */
    private final PileContact mealContact;

    public WinteringLife(YukkuriEntity entity) {
        this.entity = entity;
        this.mealContact = new PileContact(entity);
    }
    private ServerLevel level() { return (ServerLevel) entity.level(); }
    public static boolean winter(YukkuriEntity entity) {
        return SettlementSeasons.is(entity, Season.WINTER);
    }
    public boolean active() { return running; }
    public String activity() { return staying ? Behaviors.WINTER_STAY : Behaviors.WINTER_RETURN; }
    public boolean usesWinterStores() {
        return !entity.level().isClientSide && winter(entity) && !entity.profile().houseBody() && !entity.profile().dangerToYukkuri()
                && entity.status().identity().free();
    }
    private boolean migrating() {
        var group = entity.settlement().group();
        return group != null && group.migrateTo != null;
    }
    private boolean ready() {
        return !entity.level().isClientSide && entity.isAlive() && !entity.inert()
                && !entity.profile().houseBody() && !entity.profile().dangerToYukkuri()
                && !entity.isPassenger() && !entity.isLeashed() && !entity.isPanicking() && !entity.isCommandPlaying()
                && !entity.operations().active() && !entity.shellRetraction().active()
                && !entity.family().active() && !entity.family().awaitingLanding()
                && !entity.isInWaterOrBubble() && !entity.isOnFire() && !entity.life().isSleeping()
                && entity.life().mealTicks() == 0 && entity.life().drugSleep() == 0 && entity.life().sprayDelay() == 0
                && !SettlementEvents.homeClaimHeld(entity) && !migrating() && !SettlementEvents.reserved(entity)
                && entity.status().identity().free();
    }
    public ShelterBlockEntity stockedHome() {
        if (!usesWinterStores()) return null;
        var home = entity.habitat().shelter();
        return home != null && home.owns(entity.getUUID()) && home.usable(entity) && home.hasFoodFor(entity) ? home : null;
    }
    private boolean reached(BlockPos bed) {
        return bed != null && entity.distanceToSqr(Vec3.atBottomCenterOf(bed)) < .64
                && entity.life().dryStand(entity.blockPosition());
    }
    private boolean comfortable() { return !entity.life().temperature().unsafeSleep(); }
    private boolean stayReady() {
        var temp = entity.life().temperature();
        boolean thermalOk = comfortable() || (temp.cold() && !temp.hot());
        return ready() && !entity.life().hasUrgentNeed() && !entity.life().needsFood()
                && entity.life().dryness() < 40 && entity.life().toiletPressure() < 70 && entity.life().spicyTicks() == 0
                && !entity.independence().householdOuting() && entity.habitat().carrying().isEmpty()
                && entity.settlement().duties().carrying().isEmpty() && thermalOk;
    }
    private boolean warmHome(ShelterBlockEntity home) {
        if (home == null || !home.insulated()) return false;
        var bed = home.bed(entity.getUUID());
        var temp = entity.life().temperature();
        return temp.comfortableAt(bed)
                || (temp.cold() && bed != null && entity.level().hasChunkAt(bed)
                        && temp.sample(bed).felt() >= temp.sample(entity.blockPosition()).felt() + 0.15);
    }
    /** Staying in a warm, stocked home: offered only once its bed is known to be reachable (refreshed by {@link #look()}). */
    public List<Desire> offers() {
        if (running) return canContinue() ? List.of(offer(target)) : List.of();
        long now = level().getGameTime();
        if (now < nextStay || !stayReady() || RareForms.winterActive(entity)) return List.of();
        return probed == null ? List.of() : List.of(offer(probed));
    }
    private Desire offer(BlockPos bed) {
        var temp = entity.life().temperature();
        double strength = running ? Math.max(40.0, WinterPolicy.winterStayWant(false, temp.cold(), true,
                temp.exposureShare(), entity.life().nutrition() >= 65f))
                : WinterPolicy.winterStayWant(RareForms.winterActive(entity), temp.cold(), warmHome(stockedHome()),
                        temp.exposureShare(), entity.life().nutrition() >= 65f);
        if (strength <= 0) strength = 40.0;
        return Desire.offer("winter", "stay", bed, strength, 0, Tier.ORDINARY, () -> List.of(entity.blockPosition(), bed), () -> "bed=" + bed);
    }
    private BlockPos probe() {
        var home = stockedHome();
        if (!warmHome(home)) return null;
        var bed = home.bed(entity.getUUID());
        return reached(bed) || entity.life().reachable(bed, false) ? bed.immutable() : null;
    }
    public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        var bed = (BlockPos) offer.desire().target();
        if (!bed.equals(probe())) { probeAt = 0; nextStay = level().getGameTime() + 100; return false; }
        long now = level().getGameTime();
        target = bed; running = true; staying = false; startedAt = now;
        GameplayLog.limited(entity, "winter", "shelter.start", 1200, "shelter started bed={} nutrition={} energy={}",
                target, entity.life().nutrition(), entity.life().energy());
        return true;
    }
    public boolean canContinue() {
        if (!running || !stayReady()) return false;
        var home = stockedHome();
        return home != null && target.equals(home.bed(entity.getUUID())) && home.insulated()
                && ((level().getGameTime() - startedAt) % 20 != 0 || warmHome(home));
    }
    public ExecutorGate.Step advance() {
        if (!canContinue()) { stop(); return ExecutorGate.Step.DONE; }
        staying = reached(target);
        if (staying) {
            travel.stop();
            entity.getNavigation().stop();
            if (stayUntil == 0) stayUntil = level().getGameTime() + STAY_TICKS;
            else if (level().getGameTime() >= stayUntil) { stop(); return ExecutorGate.Step.DONE; }
        } else {
            BlockPos bed = target;
            var move = travel.tick("winter_shelter", entity, Vec3.atBottomCenterOf(bed), 1, () -> reached(bed));
            if (move == IntentRunner.Result.EXHAUSTED || move == IntentRunner.Result.LOST) { stop(); return ExecutorGate.Step.FAILED; }
        }
        return ExecutorGate.Step.RUNNING;
    }
    public void stop() {
        if (running) GameplayLog.limited(entity, "winter", "shelter.stop", 1200,
                "shelter stopped bed={} staying={} elapsed={} nutrition={} energy={}",
                target, staying, level().getGameTime() - startedAt, entity.life().nutrition(), entity.life().energy());
        running = staying = false; target = null; startedAt = stayUntil = 0;
        nextStay = level().getGameTime() + 200;
        travel.stop();
        entity.getNavigation().stop();
    }

    private final Sighting<Boolean> pileSeen = new Sighting<>();

    private boolean mayMeal() {
        return level().getGameTime() >= nextMeal && ready() && entity.life().canEat()
                && !(entity.independence().householdOuting() && !entity.life().hasUrgentNeed());
    }

    /** The passive clock's look (YukkuriLife.tick): whether the own stock's pile or warm bed can be walked to, paced; offers only read the answers. */
    public void look() {
        long now = level().getGameTime();
        if (!running && now >= nextStay && stayReady() && !RareForms.winterActive(entity) && now >= probeAt) {
            probeAt = now + 100;
            probed = probe();
        }
        if (!mayMeal()) return;
        pileSeen.look(level().getGameTime(), 100, 100, () -> {
            var home = stockedHome();
            var pile = home == null ? null : home.pile();
            return pile != null && (mealContact.near(pile) || entity.life().reachable(pile.standCell(), false)) ? Boolean.TRUE : null;
        });
    }

    /** Whether a meal from the own stock can be walked to now: the stock is stocked and the pile was seen reachable. Reads only. */
    public boolean wantsMeal() { return mealTarget() != null; }
    /** The pile stand cell for a winter meal when one is wanted and reachable, else null. Reads only. */
    public BlockPos mealTarget() {
        if (!mayMeal() || pileSeen.get(level().getGameTime()) == null) return null;
        var home = stockedHome();
        var pile = home == null ? null : home.pile();
        return pile == null ? null : pile.standCell();
    }
    /** Called by the higher-priority life goal, after drink/toilet/thermal and family checks. */
    public boolean planMeal() {
        if (!wantsMeal()) return false;
        mealRoute = true; mealTicks = 0; mealContact.reset(); mealTravel.stop(); return true;
    }
    public boolean continueMeal() {
        return mealRoute && mealTicks < 240 && ready() && entity.life().canEat() && stockedHome() != null
                && (!entity.independence().householdOuting() || entity.life().hasUrgentNeed());
    }
    public boolean tickMeal() {
        if (!continueMeal()) return false;
        var home = stockedHome(); var pile = home.pile(); mealTicks++;
        if (pile == null) return false;
        // The stock is a pile outside the sleeping place: walk to its feeding side and touch it with the mouth first.
        if (!mealContact.near(pile)) {
            mealContact.reset();
            var result = mealTravel.tick("winter_meal", entity, Vec3.atBottomCenterOf(pile.standCell()), 1.15, () -> mealContact.near(pile));
            return result != IntentRunner.Result.EXHAUSTED && result != IntentRunner.Result.LOST;
        }
        mealTravel.stop();
        if (!mealContact.tick(pile)) return true;
        entity.getNavigation().stop();
        ItemStack portion = home.foodFor(entity);
        boolean priority = entity.life().nutrition() >= 30 && priorityResident(home, portion);
        if (!yielded && priority) {
            yielded = true; yieldLeft = 40;
            GameplayLog.limited(entity, "winter", "meal.yield", 1200,
                    "meal yielded home={} nutrition={} ticks={}", home.getBlockPos(), entity.life().nutrition(), yieldLeft);
        }
        if (priority && yieldLeft > 0) { yieldLeft--; return true; }
        if (home.beginStoredMeal(entity)) { yielded = false; yieldLeft = 0; }
        return false;
    }
    private boolean priorityResident(ShelterBlockEntity home, ItemStack portion) {
        return !level().getEntitiesOfClass(YukkuriEntity.class, home.interior().inflate(1), other ->
                other != entity && other.isAlive() && !other.inert() && !other.isPassenger()
                        && home.owns(other.getUUID()) && other.habitat().shelter() == home && home.usable(other)
                        && other.distanceToSqr(Vec3.atBottomCenterOf(home.bed(other.getUUID()))) < .64
                        && entity.life().canRecognize(other) && entity.hasLineOfSight(other)
                        && other.life().canEat() && other.life().acceptsFood(portion) && !other.life().isSleeping()
                        && !other.isOnFire() && !other.isInWaterOrBubble() && !other.operations().active()
                        && !other.isLeashed() && !other.shellRetraction().active() && other.life().drugSleep() == 0 && other.life().sprayDelay() == 0
                        && !SettlementEvents.reserved(other)
                        && !other.family().active() && !other.family().awaitingLanding() && !other.independence().householdOuting()
                        && !other.life().temperature().unsafeSleep() && other.life().dryness() < 40 && other.life().toiletPressure() < 70 && other.life().spicyTicks() == 0
                        && (other.life().nutrition() + 10 < entity.life().nutrition()
                            || entity.family().adult() && !other.family().adult() && other.life().nutrition() <= entity.life().nutrition()))
                .isEmpty();
    }
    public void stopMeal() { if (mealRoute) nextMeal = level().getGameTime() + 40; mealRoute = false; mealTicks = 0; mealContact.reset(); mealTravel.stop(); }
    public CompoundTag save() {
        var tag = new CompoundTag(); tag.putBoolean("Yielded", yielded); tag.putInt("YieldLeft", yieldLeft); return tag;
    }
    public void load(CompoundTag tag) {
        yielded = tag.getBoolean("Yielded"); yieldLeft = yielded ? Math.clamp(tag.getInt("YieldLeft"), 0, 40) : 0;
        mealRoute = running = staying = false; target = null; startedAt = stayUntil = 0; mealTicks = 0; nextStay = nextMeal = 0; pileSeen.forget(); travel.stop(); mealTravel.stop();
    }
    public Component observation() {
        String state = !usesWinterStores() ? "inactive" : mealRoute ? "meal" : running ? staying ? "staying" : "returning" : "available";
        var home = entity.habitat().shelter();
        return Component.translatable("notebook.mcyukkuri.winter", Component.translatable("winter.mcyukkuri." + state), home == null ? 0 : home.food());
    }
}
