package io.github.longshou.mcyukkuri.pet;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.human.HumanNpc;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.ExecutorGate;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.life.BehaviorContinuity;
import io.github.longshou.mcyukkuri.life.PetNestBlock;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.geom.OutingPace;
import io.github.longshou.mcyukkuri.play.PlayBlockEntity;
import io.github.longshou.mcyukkuri.play.PlayWant;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.LearnedFear;
import io.github.longshou.mcyukkuri.status.CoverSearch;
import java.util.EnumSet;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import io.github.longshou.mcyukkuri.pet.rules.OutingPerformance;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * A companion follows outside its comfort distance. If separated, it remembers the way into its yard. The follow and the way home are
 * one offer of the pet's own chooser, made only while its own body is free (no need, meal, sleep, panic or foreign lead); a resident's
 * call is an addressed order and is offered urgent, every other follow is an ordinary want that the play and daily wants compete with.
 */
public final class PetOuting extends DriveGoal {
    /** How strongly a companion wants to keep up with its escort or get back to its yard. */
    private static final double FOLLOW_WANT = 80;
    private final YukkuriEntity pet;
    private BlockPos home, blockedAt, escortAt;
    private HumanNpc escort, owner;
    private Vec3 stand;
    /** A pet with no stand beside its owner looks again this often: the crowd round the owner and its own place change while the owner sits still. */
    private static final int RESAMPLE_TICKS = 20;
    private static final double CROWDED_YARD_SQR = 16;
    private Vec3 doorwayStand;
    private boolean shelter;
    private boolean closeApproach;

    public PetOuting(YukkuriEntity pet) {
        super(pet);
        this.pet = pet;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private double independence() {
        var traits = pet.life().personality();
        return (100 + traits.boldness() - traits.attachment()) / 200.0;
    }

    public double outerDistance() { return 2 + 4 * independence(); }
    private double innerDistance() { return 1 + 2 * independence(); }

    public boolean sound() {
        return pet.family().adult() && leisureHealth(false) && freeOfOtherLead();
    }

    private boolean leisureHealth(boolean socialOk) {
        var body = pet.body().condition();
        return pet.isAlive() && !pet.inert() && pet.family().brood() == null
                && !pet.family().tendsUnweaned() && !pet.isPassenger() && !pet.isVehicle()
                && !pet.profile().aquatic() && pet.profile().petable() && !pet.profile().dangerToYukkuri()
                && body.readyForPlay() && !body.weak() && !body.dying() && !body.sick() && !body.hasSicknessPressure()
                && !body.footBurned() && pet.body().toxin() == 0 && !pet.life().temperature().cold()
                && !pet.life().hasUrgentNeed() && !pet.isPanicking() && (socialOk || !pet.pet().busy()) && !pet.operations().active();
    }

    /** An optional stop can yield earlier than an ordinary escort when the pet would rather eat. */
    public boolean readyForPlaza() {
        return leisureHealth(false) && !tired() && pet.life().nutrition() > picnicBand() && pet.pet().calm()
                && !BehaviorContinuity.emergency(pet);
    }

    /** Resting at the plaza the pet may be mid-way through a badge exchange with a passer-by; only its body and real danger end the visit. */
    public boolean restsAtPlaza() {
        return pet.family().adult() && leisureHealth(true) && freeOfOtherLead() && !pet.life().isSleeping() && !tired()
                && pet.life().nutrition() > picnicBand() && !BehaviorContinuity.danger(pet);
    }

    public double restBand() { return 45 - 15 * independence(); }
    public double picnicBand() { return 50 - pet.life().personality().boldness() / 5.0; }
    public boolean tired() { return pet.life().energy() < restBand(); }
    public boolean fit() { return sound() && !pet.life().isSleeping() && !tired(); }

    public boolean restsHere() {
        var resident = escort();
        return resident != null && resident.parkLingering() && tired() && sound() && pet.level().getDayTime() % 24000 <= 11000;
    }

    public PlayBlockEntity parkFacility() {
        var resident = escort();
        return resident == null ? null : resident.parkFacility();
    }

    /** The escorting owner's body, or null off an outing. */
    public Entity escortBody() { return escort(); }

    public Vec3 ownerPosition() {
        var resident = escort();
        return resident == null ? null : resident.position();
    }

    public List<PlayBlockEntity> parkFacilities() {
        var resident = escort();
        return resident == null ? List.of() : resident.parkFacilities();
    }

    private boolean nearAnyFacility(List<PlayBlockEntity> facilities) {
        for (var facility : facilities) {
            if (!facility.isRemoved() && pet.distanceToSqr(facility.getBlockPos().getCenter()) <= 576) return true;
        }
        return false;
    }

    public boolean calledByOwner() {
        var resident = escort();
        return resident == null || resident.callingPet(pet) || wantsPicnic(resident);
    }

    /** The park facilities the pet may play on now (none while led, tired, called or about to picnic). Pure. */
    public List<PlayBlockEntity> parkPlayFacilities() {
        var resident = escort();
        var facilities = resident == null ? List.<PlayBlockEntity>of() : resident.parkFacilities();
        if (facilities.isEmpty() || onEscortLead() || tired() || wantsPicnic(resident) || resident.callingPet(pet)) return List.of();
        return facilities;
    }

    public boolean doneAtPark() {
        var facilities = parkFacilities();
        return !pet.life().isSleeping() && !pet.life().outingResting() && pet.life().mealTicks() == 0
                && !pet.species().catchingBreath() && !pet.playLife().active()
                && !pet.playLife().waiting()
                && (tired() || !PlayWant.wants(pet) || pet.playLife().parkExhausted(facilities));
    }

    public boolean wants(HumanNpc resident) {
        var traits = pet.life().personality();
        return home == null && fit() && !pet.playLife().active() && pet.pet().calm() && !LearnedFear.waryOf(pet, resident)
                && pet.dailyLife().boredom() >= 70 - (traits.boldness() + traits.attachment()) / 8.0;
    }

    public void leave(HumanNpc resident, BlockPos yard) {
        escort = resident;
        home = yard;
        blockedAt = null;
        pet.playLife().resetParkMemory();
        GameplayLog.event(pet, "pet", "outing joined yard={} follow={}..{}", yard.toShortString(), innerDistance(), outerDistance());
    }

    public void forget() { home = null; escort = null; pet.playLife().resetParkMemory(); }
    /** Until it is back in its yard it neither searches for a home nor claims a bed, so the way back is not cut short by a bed claim. */
    public boolean onOuting() { return home != null; }
    public boolean escorted() { return escort() != null; }
    public boolean onEscortLead() { return pet.getLeashHolder() instanceof HumanNpc holder && holder == escort(); }
    public boolean permitsPerformance(boolean optional) { return OutingPerformance.allowed(onEscortLead(), optional); }
    private boolean away() { return home != null && pet.blockPosition().distSqr(home) > 36; }

    void releaseVacatedNest() {
        if (!away() || pet.life().home() == null) return;
        var bed = pet.life().homeStand();
        if (bed != null && pet.level().getBlockState(bed).getBlock() instanceof PetNestBlock) pet.life().releaseHome();
    }

    HumanNpc escort() {
        return escort != null && escort.level() == pet.level() && !escort.isRemoved()
                && escort.strollingWith(pet) ? escort : null;
    }

    private boolean freeOfOtherLead() {
        var resident = escort();
        return !pet.isLeashed() || resident != null && pet.getLeashHolder() == resident;
    }

    private boolean free() {
        return home != null && freeOfOtherLead() && !pet.isPassenger() && !pet.isPanicking()
                && !pet.operations().active() && !pet.isCommandPlaying()
                && !pet.life().isSleeping() && pet.life().mealTicks() == 0;
    }

    private boolean running() {
        var held = pet.drive().held();
        return held != null && held.executor() == this;
    }

    /** Free to follow its escort past the outer comfort distance (back inside the inner one once it has), or to make for its yard. */
    @Override protected boolean eligible() {
        if (!free()) return false;
        var escort = escort();
        if (escort != null) return (!running() || owner == escort) && shouldFollow(escort, running() ? innerDistance() : outerDistance());
        return running() ? stand != null && owner == null : !pet.blockPosition().equals(blockedAt);
    }

    @Override protected List<Desire> wants() {
        var held = pet.drive().held();
        if (held != null && held.executor() == this) return List.of(held.desire());
        var escort = escort();
        if (escort == null)
            return List.of(Desire.offer("pet", "outing_home", home, FOLLOW_WANT, 0, Tier.ORDINARY, () -> java.util.Arrays.asList(home, blockedAt), () -> "yard=" + home));
        var tier = escort.callingPet(pet) || onEscortLead()
                && pet.distanceTo(escort) >= OutingPace.LEAD_WAIT_CAP - OutingPace.WAIT_RELEASE_MARGIN ? Tier.URGENT : Tier.ORDINARY;
        return List.of(Desire.offer("pet", "outing_follow", escort.getUUID(), FOLLOW_WANT, pet.distanceTo(escort), tier,
                () -> List.of(escort.blockPosition(), pet.blockPosition()), () -> "escort=" + escort.getUUID()));
    }

    private boolean shouldFollow(HumanNpc owner, double comfortDistance) {
        if (owner.doorFollowerStand(pet) != null) return true;
        if (owner.callingPet(pet) || owner.gatheringForReturn() || (owner.holdsPicnicFood() && wantsPicnic(owner)))
            return pet.distanceToSqr(owner) > 4 || !pet.hasLineOfSight(owner);
        var paving = owner.plazaPaving();
        // The owner sits on a bench beside the plaza: the pet stays on the paving, where the strays can see its badge.
        if (paving != null) return !onPaving(paving, pet.position());
        var facilities = owner.parkFacilities();
        double limit = OutingPace.followComfort(comfortDistance, onEscortLead());
        return (pet.distanceTo(owner) > limit || pet.getLeashHolder() == owner && !pet.hasLineOfSight(owner))
                && (facilities.isEmpty() || !PlayWant.wants(pet) || !nearAnyFacility(facilities));
    }

    private static AABB restPaving(AABB paving) { return paving.inflate(-.6, 0, -.6); }
    private static boolean onPaving(AABB paving, Vec3 at) { return restPaving(paving).contains(at); }

    private boolean wantsPicnic(HumanNpc resident) {
        return resident.parkLingering() && (resident.holdsPicnicFood() || resident.picnicActive())
                && pet.life().nutrition() <= picnicBand();
    }

    @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        owner = escort();
        if (owner != null) return true;
        // Home already, or no stand and no cover: each leaves its fact behind (the outing is over, or the spot is remembered as blocked).
        if (atHome()) { arrived("home"); return false; }
        stand = SurfaceApproach.beside(pet, Vec3.atBottomCenterOf(home), 1.5,
                at -> seesYard(at.add(0, pet.getEyeHeight(), 0)));
        if (stand == null) seekShelter();
        return stand != null;
    }

    private boolean atHome() { return withinYard(6.25); }

    /** In sight of the bowl on the ground within {@code sqr} (squared blocks) of it. */
    private boolean withinYard(double sqr) {
        return pet.distanceToSqr(Vec3.atBottomCenterOf(home)) <= sqr && pet.onGround() && seesYard(pet.getEyePosition());
    }

    private boolean seesYard(Vec3 eye) {
        return pet.level().clip(new ClipContext(eye, home.getCenter(), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, pet))
                .getBlockPos().equals(home);
    }

    private void seekShelter() {
        var roof = CoverSearch.findCover(pet, null, 0);
        stand = roof == null ? null : Vec3.atBottomCenterOf(roof);
        shelter = true;
        if (stand == null) blockedReturn();
    }

    private void blockedReturn() {
        blockedAt = pet.blockPosition();
        stand = null;
        GameplayLog.event(pet, "pet", "outing return blocked yard={}", home.toShortString());
    }

    private void arrived(String where) {
        GameplayLog.event(pet, "pet", "outing reached {} yard={}", where, home.toShortString());
        forget();
    }

    @Override public ExecutorGate.Step advance() {
        step();
        return ExecutorGate.Step.RUNNING;
    }

    private void step() {
        if (owner != null) {
            var through = owner.doorFollowerStand(pet);
            if (through != null) {
                if (!through.equals(doorwayStand)) {
                    doorwayStand = through;
                    stand = SurfaceApproach.restingFloor(pet, through);
                    escortAt = null;
                }
                if (stand != null) SurfaceApproach.walkResult(pet, stand, null, 1.15);
                return;
            }
            doorwayStand = null;
            var paving = owner.plazaPaving();
            if (paving != null) {
                if (stand == null && pet.tickCount % RESAMPLE_TICKS == 0)
                    stand = SurfaceApproach.beside(pet, new Vec3(paving.getCenter().x, paving.minY, paving.getCenter().z), 1.2,
                            at -> onPaving(paving, at));
                if (stand != null) {
                    var result = SurfaceApproach.walkResult(pet, stand, null, 1.15);
                    if (result == SurfaceApproach.Result.BLOCKED || result == SurfaceApproach.Result.ARRIVED) stand = null;
                }
                return;
            }
            boolean close = owner.callingPet(pet) || owner.gatheringForReturn() || wantsPicnic(owner);
            if (!owner.blockPosition().equals(escortAt) || close != closeApproach || stand == null && pet.tickCount % RESAMPLE_TICKS == 0) {
                escortAt = owner.blockPosition();
                closeApproach = close;
                double reach = close ? 1.5 : innerDistance();
                Predicate<Vec3> sees = at -> !close && pet.getLeashHolder() != owner
                        || pet.level().clip(new ClipContext(at.add(0, pet.getEyeHeight(), 0),
                                owner.getEyePosition(), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, pet)).getType() == HitResult.Type.MISS;
                stand = SurfaceApproach.beside(pet, owner, reach, 1, Double.POSITIVE_INFINITY, sees);
                if (stand == null && owner.getY() > pet.getY() + .35)
                    stand = SurfaceApproach.beside(pet, new Vec3(owner.getX(), pet.getY(), owner.getZ()), reach, owner, sees);
            }
            // This leg ends at a fixed stand sampled behind the resident. Moving the resident's body
            // must not invalidate its path between samples.
            if (stand != null) {
                double speed = closeApproach || pet.distanceTo(owner) > 4.0 ? 1.15 : 1.0;
                var result = SurfaceApproach.walkResult(pet, stand, null, speed);
                if (result == SurfaceApproach.Result.BLOCKED || result == SurfaceApproach.Result.ARRIVED) stand = null;
            }
        } else if (stand != null) {
            var result = SurfaceApproach.walkResult(pet, stand, null, 1);
            if (atHome()) arrived("home");
            else if (shelter && result == SurfaceApproach.Result.ARRIVED) arrived("shelter");
            else if (result == SurfaceApproach.Result.BLOCKED || result == SurfaceApproach.Result.ARRIVED) {
                // Pets already home stand beside the bowl: a pet in sight of it within four blocks has reached a crowded yard.
                if (!shelter && withinYard(CROWDED_YARD_SQR)) arrived("home");
                else if (!shelter) seekShelter();
                else blockedReturn();
            }
        }
    }

    @Override public void end(String reason) { SurfaceApproach.stopWalking(pet); owner = null; escortAt = null; doorwayStand = null; stand = null; shelter = false; }

    public void save(CompoundTag tag) {
        if (home != null) {
            tag.putLong("OutingYard", home.asLong());
            tag.putString("OutingDimension", pet.level().dimension().location().toString());
        }
    }

    public void load(CompoundTag tag) {
        forget();
        home = tag.contains("OutingYard") && pet.level().dimension().location().toString().equals(tag.getString("OutingDimension"))
                ? BlockPos.of(tag.getLong("OutingYard")) : null;
    }
}
