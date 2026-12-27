package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.cognition.Ability;
import io.github.longshou.mcyukkuri.cognition.Cognition;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.settlement.DenSeal;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.intent.AskLedger;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.subspecies.SubspeciesLife;
import io.github.longshou.mcyukkuri.motor.AbilityModifier;
import io.github.longshou.mcyukkuri.motor.Action;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.MouthGates;
import io.github.longshou.mcyukkuri.motor.Outcome;
import io.github.longshou.mcyukkuri.motor.action.Hop;
import io.github.longshou.mcyukkuri.motor.geom.NestFooting;
import io.github.longshou.mcyukkuri.registry.ModBlocks;
import io.github.longshou.mcyukkuri.social.YukkuriPersonality.Trait;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.phys.Vec3;
import io.github.longshou.mcyukkuri.life.LargeNestBlock;
import io.github.longshou.mcyukkuri.life.Participation;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.geom.Ballistic;
import io.github.longshou.mcyukkuri.motor.action.Gesture;
import io.github.longshou.mcyukkuri.motor.Motor;
import java.util.List;
import java.util.ArrayList;
import io.github.longshou.mcyukkuri.intent.Desire;

/**
 * Server-owned newborn care and grounded crawling.
 *
 * <p>The normal family age/nourishment clock remains the source of growth. This class records the
 * things that elapsed time alone must not grant: an actually settled birth, a successfully swallowed
 * first meal, the one assisted first toilet and grounded crawling. The subadult
 * capability gate is a practical qualification, not a fourth saved stage.</p>
 */
public final class ChildhoodLife implements CareGoal.Work {
    /** Nutrition remains a practical capacity gate; entering subadulthood itself is age-only. */
    public static final int INDEPENDENCE_NOURISHMENT_NUMERATOR = 9;
    public static final int INDEPENDENCE_NOURISHMENT_DENOMINATOR = 16;

    /** Uninterrupted rear-contact ticks before the newborn begins its separate release phase. */
    /** Ground distance, rather than a wait, required to learn basic crawling. */
    public static final double CRAWL_DISTANCE_REQUIRED = .75;

    private enum Task { NONE, FIRST_TOILET, CRAWL, BEG }
    /** A hungry baby asks its parent again after this long; the parent's own draw whether to answer is unchanged. */
    private static final int BEG_TICKS = 40, BEG_PAUSE = 240;

    private final YukkuriEntity entity;
    private Task task = Task.NONE;
    private UUID careTarget;
    private static final int PRACTICE_TICKS = 240;
    private final GoTo.Travel crawl = new GoTo.Travel();
    private BlockPos practiceTarget;
    private Vec3 lastPosition;
    private double crawlDistance;
    private int taskTicks;
    private boolean newborn, landed, firstMealDone = true, firstToiletDone = true, crawled;
    private int practiceRest;
    private long begAfter;
    private boolean kinWater;
    private double wingPractice;
    private boolean fledged;
    private long flapDay, nextPractice;
    private int flapBouts;
    private final MotorOwner branchHop = new MotorOwner() {
        public String ownerId() { return "branch_hop"; }
        public boolean active() { return entity.predator().practisingHop(); }
        public void finished(Action action, Outcome outcome) {
            if (outcome instanceof Outcome.Done && ((Hop)action).contacted()) practise(true);
        }
    };

    /** A young that has just fallen and is crying out for its parent (set by the fall's own reaction; heard only while it lasts). */
    private boolean cryingOut;
    /** When the young last fell and cried (game tick, 0 when never): a new fall is a new call for care. */
    private long fellAt;
    public void cryOut() { cryingOut = true; fellAt = entity.level().getGameTime(); }
    public long fellAt() { return fellAt; }
    /** How long a hurt young left on the ground keeps calling, and the cadence of its calls after the first (ticks). */
    private static final long STRANDED_CALLING = 3000, CALL_CYCLE = 200, CALL_LENGTH = 60;
    /** Whether the young is crying out now: the first cry with its fall, then a call every few seconds while it lies hurt and uncarried. */
    public boolean crying() {
        if (!cryingOut) return false;
        long since = entity.level().getGameTime() - fellAt;
        if (entity.isPassenger() || since > STRANDED_CALLING) cryingOut = false;
        return cryingOut && (entity.hasReaction() || since % CALL_CYCLE < CALL_LENGTH);
    }

    public boolean nestling() {
        return AbilityModifier.flag(entity, AbilityModifier.FLIGHT)
                && FledgeMath.learning(!entity.family().adult() && !entity.family().subadult(),wingPractice,fledged);
    }
    public boolean readyToFly() {
        return !nestling() || practiceAge() && wingPractice >= FledgeMath.threshold(entity.life().personality().trait(Trait.BOLDNESS));
    }
    private boolean practiceAge() { return entity.family().stage() != FamilyLife.Stage.BABY && entity.growthScale() >= .35; }
    public boolean practiceDue() {
        return practiceAge() && entity.level().getGameTime() >= nextPractice && entity.onGround()
                && !entity.family().awaitingLanding() && !entity.life().hasUrgentNeed();
    }
    public boolean canFlap() { return flapDay != entity.level().getDayTime() / 24000 || flapBouts < 6; }
    public void restWings() {
        var temperament = entity.life().personality().temperament();
        int neighbours = entity.level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(1)).size();
        // Older, curious young in a crowded nest take shorter pauses between bouts.
        nextPractice = entity.level().getGameTime() + (long)(200 / (1 + entity.growthScale() + temperament.curious() + neighbours * .25));
    }
    public void practise(boolean hop) {
        if (!hop) {
            long day = entity.level().getDayTime() / 24000;
            if (flapDay != day) { flapDay = day; flapBouts = 0; }
            flapBouts++;
        }
        wingPractice = FledgeMath.practise(wingPractice, hop);
        GameplayLog.event(entity, "childhood", "fledge {} progress={} threshold={}", hop ? "hop" : "flap", wingPractice,
                FledgeMath.threshold(entity.life().personality().trait(Trait.BOLDNESS)));
    }
    public boolean hopTo(Vec3 feet) { return entity.motor().run(branchHop, new Hop(feet)); }
    public boolean hopping() { return entity.motor().owner() == branchHop; }
    public void stopHop() { entity.motor().cancel(branchHop, "practice_ended"); }
    public void fledged() { fledged = true; entity.setPersistenceRequired(); }
    public double wingPractice() { return wingPractice; }
    public float fallingHeight(float height) { return nestling() ? FledgeMath.effectiveFall(height, wingPractice) : height; }

    /** The pad itself is the receiver for feeding and birth. */
    public BlockPos padUnderfoot() {
        return footingUnderfoot(false);
    }
    /** The nest's own origin (the shared corner of its four cells), not the raw neighbour cell: every quarter of a 2x2
     *  aerie answers {@code is(PREDATOR_NEST)}, so a branch beside any one of its cells must resolve to the same pad. */
    public BlockPos adjacentPad(BlockPos stand) {
        for (var side : Direction.Plane.HORIZONTAL) {
            var at = stand.relative(side);
            var state = entity.level().getBlockState(at);
            if (state.is(ModBlocks.PREDATOR_NEST.get())) return LargeNestBlock.origin(state, at);
        }
        return null;
    }
    public BlockPos footingUnderfoot(boolean branches) {
        var cell = entity.blockPosition();
        int depth=NestFooting.depth(i -> {
            var at=cell.below(i);
            var state=entity.level().getBlockState(at);
            if (state.isAir()) return NestFooting.Surface.AIR;
            if (state.is(ModBlocks.PREDATOR_NEST.get())) return NestFooting.Surface.PAD;
            if (branches && (state.is(BlockTags.LOGS) || state.is(BlockTags.LEAVES))
                    && adjacentPad(at.above()) != null) return NestFooting.Surface.BRANCH;
            return NestFooting.Surface.OTHER;
        },branches);
        if (depth<0) return null;
        var at = cell.below(depth);
        var state = entity.level().getBlockState(at);
        // Normalised to the nest's origin so the per-tick confinement span (Motor.nestStep) and every identity
        // comparison (PredatorLife.choosePractice's onPad, familyPad) agree on one pad address, whichever of the
        // four cells the body is actually standing on.
        return state.is(ModBlocks.PREDATOR_NEST.get()) ? LargeNestBlock.origin(state, at) : at;
    }

    public ChildhoodLife(YukkuriEntity entity) { this.entity = entity; }

    /** Called only when a new birth has created this entity; existing saves use {@link #load}. */
    public void newborn() {
        if (entity.profile().houseBody() || entity.profile().dangerToYukkuri()) {
            newborn = false; landed = firstMealDone = firstToiletDone = crawled = true;
            crawlDistance = CRAWL_DISTANCE_REQUIRED;
            return;
        }
        newborn = true;
        landed = false;
        firstMealDone = false;
        firstToiletDone = false;
        crawled = false;
        practiceRest = 0;
        crawlDistance = 0;
        taskTicks = 0;
        careTarget = null;
        practiceTarget = null;
        lastPosition = null;
        // The newborn arrives with its first stool already stored (project original). It is released only after the
        // first mash has actually been swallowed, so a prepared or interrupted serving cannot unlock rear care.
        entity.life().primeFirstStool();
        entity.setPersistenceRequired();
    }

    /** Updates settled-birth and actual movement evidence after the regular entity physics tick. */
    public void tick() {
        if (entity.level().isClientSide) return;
        var skills = entity.skills();
        if (!skills.knows(Ability.DEN_SEAL) && !skills.assessed(Ability.DEN_SEAL) && entity.isAlive() && canLearnDenSeal()) assessDenSeal();
        if (!newborn) return;
        if(practiceRest>0)practiceRest--;
        if (!landed && settled()) {
            landed = true;
            GameplayLog.event(entity, "childhood", "birth settled vehicle={}", entity.getVehicle() == null ? null : entity.getVehicle().getUUID());
            entity.setPersistenceRequired();
        }
        if (!landed) return;
        observeMovement();
        if (entity.tickCount % 120 == 0 && childAvailable(entity)) {
            if (needsAssistedFirstToilet()) Performances.play(entity, "sad.child_need_toilet", Facts.of("need_toilet"));
            else if (entity.family().needsMash() && entity.life().nutrition() < 45) Performances.play(entity, "sad.child_hungry", Facts.of("hungry"));
        }
    }

    public int denSealPressTicks() { return DenSeal.WORK_TICKS; }

    public boolean canLearnDenSeal() {
        var profile = entity.profile();
        return (entity.family().subadult() || entity.family().adult())
                && !profile.houseBody() && !profile.aquatic() && !profile.dangerToYukkuri();
    }

    private void assessDenSeal() {
        var traits = entity.life().personality();
        // Natural discovery is less reliable than a demonstration, with a head start for Reimu.
        double chance = traits.learningProbability(entity.mind().stressView())
                * (.20 + .005 * traits.selfControl() + (entity.getVariant() == YukkuriVariant.REIMU ? .20 : 0));
        double roll = entity.getRandom().nextDouble();
        entity.skills().discover(Ability.DEN_SEAL, roll < chance, "subadult");
        GameplayLog.event(entity, "childhood", "den seal discovery age={} intelligence={} self_control={} chance={} roll={} learned={}",
                entity.family().age(), traits.intelligence(), traits.selfControl(), chance, roll, entity.skills().knows(Ability.DEN_SEAL));
    }

    /** The parent finished a real seal that this learner watched from the den. */
    public void sawDenSeal(YukkuriEntity parent) {
        var skills = entity.skills();
        if (!skills.watched(Ability.DEN_SEAL)) return;
        var traits = entity.life().personality();
        double roll = entity.getRandom().nextDouble();
        double attention = .65 + .0035 * traits.attachment();
        if (Cognition.learningSucceeds(entity, roll / attention)) skills.practise(Ability.DEN_SEAL, 2, "watch");
        GameplayLog.event(entity, "childhood", "den seal demonstration parent={} intelligence={} attention={} chance={} roll={} learned={}",
                parent.getUUID(), traits.intelligence(), attention, attention * traits.learningProbability(entity.mind().stressView()),
                roll, skills.knows(Ability.DEN_SEAL));
    }

    private boolean settled() {
        if (entity.family().awaitingLanding()) return false;
        return entity.onGround() || entity.isPassenger();
    }

    private void observeMovement() {
        Vec3 here = entity.position();
        if (task == Task.CRAWL && lastPosition != null && !entity.isPassenger() && entity.onGround() && safePracticeState()) {
            double moved = here.subtract(lastPosition).horizontalDistance();
            // A teleport or a stationary timer is not crawling practice.
            if (moved > 1.0e-6 && moved <= .20) {
                int before=(int)(crawlDistance/.25);
                crawlDistance = Math.min(CRAWL_DISTANCE_REQUIRED, crawlDistance + moved);
                if((int)(crawlDistance/.25)>before){practiceRest=20;stop();}
                completeCrawl();
            }
        }
        lastPosition = here;
    }

    /** True only for a newborn introduced through the current birth path. */
    public boolean isNewborn() { return newborn; }
    public boolean landed() { return landed; }
    public boolean crawled() { return crawled; }
    public boolean firstMealDone() { return firstMealDone; }
    public boolean firstToiletDone() { return firstToiletDone; }
    /** The first meal and assisted toilet must both finish before the family returns to the water. */
    public boolean needsNewbornCare() { return newborn && (!firstMealDone || !firstToiletDone); }
    public boolean active() { return task != Task.NONE; }
    public CompoundTag debug() {
        var tag=save();tag.putString("Task",task.name());tag.putInt("TaskTicks",taskTicks);
        return tag;
    }
    /** Current parent being sought or providing care; null outside a live care action. */
    public UUID careTargetId() { return careTarget; }
    /** Consecutive verified first-toilet contact ticks, for presentation only. */
    public int careProgress() { return task == Task.FIRST_TOILET ? entity.careApproach().contactTicks() : 0; }
    @Override public boolean inContact() { return careProgress() > 0; }
    @Override public double progress() {
        if (task == Task.FIRST_TOILET) return Math.clamp(careProgress() / (float) FIRST_TOILET_CONTACT_TICKS, 0, 1);
        if (task == Task.CRAWL) return Math.clamp(taskTicks / (float) PRACTICE_TICKS, 0, 1);
        return 0;
    }

    /** Called only from the actual food-settlement step, never from a handoff or mouth presentation. */
    public void firstMealSwallowed() {
        if (!newborn || firstMealDone) return;
        firstMealDone = true;
        GameplayLog.event(entity, "childhood", "first meal swallowed nutrition={} bladder={}", entity.life().nutrition(), entity.life().bowel());
        entity.setPersistenceRequired();
    }

    /** The child asks for its assisted first toilet only after a settled first meal and its actual stored urge. */
    public boolean needsAssistedFirstToilet() {
        return newborn && landed && firstMealDone && entity.life().mealTicks() == 0
                && !firstToiletDone && entity.life().bowel() >= 10;
    }

    /** A first toilet or unfinished ground movement keeps a current newborn in the care phase. */
    public boolean needsCare() {
        return newborn && (!landed || !firstToiletDone || !movementReady());
    }

    /** Solid food remains governed by FamilyLife's existing dual age/nourishment gate. */
    public boolean canEatSolid() {
        return (!newborn || landed) && entity.family().canEatIndependently();
    }

    /** A newborn hops from the moment it has settled on the ground (hopping is not learned; the small hop is scaled by its body in
     *  {@code BodyAbility}); a shell form never does. */
    public boolean canJump() {
        if (!newborn) return true;
        return landed && !shellForm();
    }

    /** Gymnastics and play must follow the assisted first toilet and learned movement. */
    public boolean canExercise() {
        return !newborn || firstToiletDone && movementReady();
    }

    /** Wandering and lessons are deferred until the same safe early movement boundary. */
    public boolean canLearn() { return canExercise(); }

    /** It sails its own hat: an adult does, a young once its first voyage came back (AQUATIC 初航; the own-hat ways out of the
     *  water need it). */
    public boolean canSail() {
        return AbilityModifier.flag(entity, AbilityModifier.HAT_BOAT)
                && (entity.skills().knows(Ability.SAILING) || entity.family().adult());
    }

    /** Its first voyage came back: from now on it sails. */
    public void learnSailing(String how) {
        if (entity.skills().knows(Ability.SAILING)) return;
        entity.skills().practise(Ability.SAILING, 2, "voyage");
        GameplayLog.event(entity, "childhood", "sailing learned how={} scale={}", how, entity.family().scale());
        entity.setPersistenceRequired();
    }

    /**
     * A JUVENILE becomes a capable subadult without changing the persisted stage enum. Adults stay
     * eligible through this method so the existing IndependenceLife flow remains compatible.
     */
    public boolean canLiveIndependently() {
        if (entity.family().adult()) return !newborn || canEatSolid() && firstToiletDone && movementReady();
        long maturity = Math.max(1, entity.family().maturityAge());
        return entity.family().subadult()
                && entity.family().nourishment() >= maturity * INDEPENDENCE_NOURISHMENT_NUMERATOR / INDEPENDENCE_NOURISHMENT_DENOMINATOR
                && canEatSolid() && firstToiletDone && movementReady();
    }

    /** Family-follow and the shared childhood bed apply until the child has this independent capability. */
    public boolean shouldStayWithParents() { return !entity.family().adult() && !canLiveIndependently()
            && !entity.independence().independent() && !entity.family().disowned(); }

    /** Only a real current action surfaces as activity; identity/state never masks other systems. */
    public String activity() {
        return switch (task) {
            case FIRST_TOILET -> relieved || entity.careApproach().actDone() ? Behaviors.CARE_FINISH : inContact() ? Behaviors.FIRST_TOILET_ASSIST : Behaviors.FIRST_TOILET_SEEK;
            case BEG -> Behaviors.BEG_FOOD;
            case CRAWL -> Behaviors.NEWBORN_CRAWL;
            default -> Behaviors.IDLE;
        };
    }

    /** Development and help are separate bids. A waiting receiver uses its own care goal. */
    @Override public List<Desire> offers() {
        if (!entity.isAlive() || entity.inert() || active()) return List.of();
        var offers = new ArrayList<Desire>();
        if (parentAvailable(entity) && mouthFree(entity) && !entity.family().hasUrgentlyHungryChild() && !entity.family().birthDuty()) {
            for (var child : ((ServerLevel) entity.level()).getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(10),
                    other -> entity.family().caresFor(other) && CareApproach.sameFloor(entity, other) && childAvailable(other)
                            && other.childhood().needsAssistedFirstToilet() && other.life().nutrition() >= 30
                            && !careRefused(other) && entity.careApproach().mayTry(other) && !Participation.beingTended(other, entity))) {
                double pressure = Math.max(child.life().bowel(), 100 * entity.life().personality().helpProbability(true, true));
                offers.add(CareGoal.offer(entity, child, "first_toilet", pressure, true));
            }
        }
        if (!newborn || !landed || !childAvailable(entity) || needsAssistedFirstToilet()) return offers;
        if (!entity.isPassenger() && entity.tickCount >= begAfter && hungryForCare()) {
            var parent = availableParent();
            if (parent != null && entity.hasLineOfSight(parent) && !Participation.beingTended(entity, null))
                offers.add(CareGoal.offer(entity, parent, "beg_food", 100 - entity.life().nutrition(), !firstMealDone));
        }
        if (!crawled && practiceRest <= 0 && firstToiletDone && !entity.isPassenger() && safePracticeState() && hasPracticeTarget())
            offers.add(CareGoal.offer(entity, entity, "crawl", 46 + 16 * Math.clamp(entity.life().energy() / 100.0, 0, 1), false));
        return offers;
    }

    @Override public boolean startCare(String need, YukkuriEntity other) {
        switch (need) {
            case "first_toilet" -> {
                if (!acceptsCare(other)) return false;
                task = Task.FIRST_TOILET;
                careTarget = other.getUUID();
                GameplayLog.event(entity, "childhood", "first toilet approach child={} bladder={}", careTarget, other.life().bowel());
                BirthStaging.caption(entity, "赤油已吞咽首餐；亲油走到后侧，开始舔舐促进第一次排便");
            }
            case "beg_food" -> {
                task = Task.BEG;
                careTarget = other.getUUID();
                begAfter = entity.tickCount + BEG_PAUSE;
                GameplayLog.limited(entity, "childhood", "beg", 200, "hungry baby begs parent={} nutrition={} firstMealDone={}", careTarget, entity.life().nutrition(), firstMealDone);
            }
            case "crawl" -> task = Task.CRAWL;
            default -> throw new IllegalArgumentException(need);
        }
        taskTicks = 0;
        return true;
    }

    private boolean careRefused(YukkuriEntity child) {
        return entity.family().careDecisions().refused(child,CareDecisionLedger.Need.FIRST_TOILET);
    }

    /** First-toilet help is chosen exactly once after a real child and safe contact path are available. */
    private boolean acceptsCare(YukkuriEntity child) {
        boolean urgent=child.life().bowel()>=70||!child.childhood().firstToiletDone();
        return entity.family().careDecisions().decide(child,CareDecisionLedger.Need.FIRST_TOILET,urgent).accepted();
    }

    public boolean canContinue() {
        var target = person(careTarget);
        return switch (task) {
            case FIRST_TOILET -> relieved ? target != null && target.isAlive() : (inContact() || taskTicks < 300) && parentAvailable(entity) && mouthFree(entity) && target != null
                    && entity.family().caresFor(target) && CareApproach.sameFloor(entity,target) && childAvailable(target) && target.childhood().needsAssistedFirstToilet();
            case BEG -> taskTicks < BEG_TICKS && !entity.isPassenger() && childAvailable(entity) && hungryForCare() && entity.careApproach().observedParent() == null && target != null && childAvailable(target);
            case CRAWL -> !crawled && taskTicks < PRACTICE_TICKS && !entity.isPassenger() && safePracticeState() && firstToiletDone;
            default -> false;
        };
    }

    public void tickGoal() {
        if (!canContinue()) { stop(); return; }
        taskTicks++;
        switch (task) {
            case FIRST_TOILET -> tickFirstToilet();
            case BEG -> {
                var parent = person(careTarget);
                SurfaceApproach.halt(entity);
                SurfaceApproach.face(entity, SurfaceApproach.yaw(entity.position(), parent.position()));
            }
            case CRAWL -> tickCrawl();
            default -> { }
        }
    }

    public void stop() {
        if (task == Task.FIRST_TOILET) GameplayLog.limited(entity, "childhood", "care.stop", 200,
                "first toilet goal stopped child={} contact={} elapsed={}", careTarget, careProgress(), taskTicks);
        if (task == Task.FIRST_TOILET) entity.careApproach().cancel();
        crawl.stop();
        if (task != Task.NONE) entity.getNavigation().stop();
        task = Task.NONE;
        careTarget = null;
        practiceTarget = null;
        taskTicks = 0;
        relieved = false;
    }

    /** The step of a relieved young, a share of its width. */
    private static final double RELIEF_STEP = .75;
    /** The young she licked has let go: she stays to see it, glad for it, to the end of the act. */
    private boolean relieved;

    private void tickFirstToilet() {
        var child = person(careTarget);
        if (child == null) { stop(); return; }
        if (relieved) {
            entity.careApproach().hold();
            if (entity.careApproach().reliefHop()) hopOff(child);
            if (entity.careApproach().actOver()) stop();
            return;
        }
        entity.family().careDecisions().touch(child,CareDecisionLedger.Need.FIRST_TOILET);
        var approach=entity.careApproach().tick(child,CareAct.Work.LICK);
        if(approach==CareApproach.Result.FAILED){
            GameplayLog.limited(entity, "childhood", "care.approach_failed", 200,
                    "first toilet approach failed child={} elapsed={}", careTarget, taskTicks);
            stop();return;
        }
        if(approach!=CareApproach.Result.CONTACT)return;
        entity.careApproach().hold();
        if (careProgress() == 1) GameplayLog.limited(entity, "childhood", "care.contact", 200,
                "first toilet contact child={} elapsed={}", careTarget, taskTicks);
        if (!entity.careApproach().released()) return;
        relieved = child.childhood().completeAssistedFirstToilet(entity);
        if (!relieved) stop();
    }

    /** The relieved young's hop takes it a step off what it left behind it, so that this lies in the open; not on a hull or where nothing holds it. */
    private static void hopOff(YukkuriEntity child) {
        var way = Vec3.directionFromRotation(0, child.yBodyRot);
        double step = RELIEF_STEP * child.getBbWidth();
        if (child.isPassenger() || !child.onGround() || !SurfaceApproach.supported(child, child.position().add(way.scale(step)))) return;
        double lift = Gesture.smallHopImpulse(child);
        if (lift > 0) Motor.velocity(child, way.scale(step / Math.max(1, Ballistic.airTicks(lift, 0))).add(0, lift, 0), "relief_hop");
    }

    /** The caregiver's mouth reaches the child's rear; ordinary proximity or face-to-face contact is insufficient. */
    public static boolean toiletContact(YukkuriEntity parent, YukkuriEntity child) {
        return FamilyFeedingContact.rearContact(parent, child);
    }

    /** Only a successful physical drop retires the first-toilet contract. */
    public boolean assistedReleaseReady(YukkuriEntity parent) {
        return needsAssistedFirstToilet() && childAvailable(entity) && parentAvailable(parent) && mouthFree(parent)
                && parent.family().caresFor(entity) && parent.childhood().task == Task.FIRST_TOILET
                && entity.getUUID().equals(parent.childhood().careTarget)
                && parent.careApproach().released()
                && toiletContact(parent, entity);
    }

    public boolean completeAssistedFirstToilet(YukkuriEntity parent) {
        if (!assistedReleaseReady(parent) || !entity.life().completeAssistedFirstToilet(parent)) return false;
        firstToiletDone = true;
        parent.family().careDecisions().complete(entity,CareDecisionLedger.Need.FIRST_TOILET);
        GameplayLog.event(entity, "childhood", "first toilet completed parent={} bladder={}", parent.getUUID(), entity.life().bowel());
        BirthStaging.caption(parent, "赤油在吞咽首餐后排出了第一次便便，首便完成");
        entity.setPersistenceRequired();
        return true;
    }

    private void tickCrawl() {
        if (practiceTarget == null) practiceTarget = nextPracticeTarget();
        if (practiceTarget == null) { practiceRest = 200; stop(); return; }
        var stand = Vec3.atBottomCenterOf(practiceTarget);
        var result = crawl.tick("crawl", entity, stand, .40, () -> entity.distanceToSqr(stand) < .09);
        if (result == IntentRunner.Result.DONE) practiceTarget = null;
        else if (result != IntentRunner.Result.RUNNING) {
            practiceTarget = null;
            practiceRest = 200;
            stop();
        }
    }

    private void completeCrawl() {
        if (crawlDistance < CRAWL_DISTANCE_REQUIRED) return;
        if (!crawled) GameplayLog.event(entity, "childhood", "crawl learned distance={}", crawlDistance);
        crawled = true;
    }

    private boolean movementReady() { return !newborn || landed && crawled; }
    private boolean shellForm() { return entity.subspecies().kind() == SubspeciesLife.Kind.SHELL_MARISA; }

    private boolean safePracticeState() {
        return entity.isAlive() && !entity.inert() && !entity.isPanicking() && !entity.isCommandPlaying()
                && !entity.isOnFire() && !entity.isInWaterOrBubble() && !entity.life().isSleeping()
                && entity.life().mealTicks() == 0 && !entity.life().hasUrgentNeed() && !ParentCarry.awaitsCarrier(entity)
                && !entity.family().gathering() && !kinInWater();
    }

    /** A family member within sight has an open water incident: a young looks to it and does not practise. Asked every ten ticks. */
    private boolean kinInWater() {
        if (entity.tickCount % 10 != 0) return kinWater;
        var ledger = AskLedger.server();
        return kinWater = !entity.level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(16),
                kin -> kin != entity && Bonds.careKin(entity, kin) && ledger.openOf(kin.getUUID(), "water") != null).isEmpty();
    }

    static boolean childAvailable(YukkuriEntity child) {
        var s = Participation.snapshot(child);
        return s.physicalBase(true, false, false) && child.life().mealTicks() == 0 && !child.family().awaitingLanding();
    }

    static boolean parentAvailable(YukkuriEntity parent) {
        if (parent == null) return false;
        return Participation.can(parent, Participation.Kind.CARE, false)
                && parent.life().mealTicks() == 0 && !parent.family().awaitingLanding()
                && parent.family().adult() && !parent.predator().active() && !parent.independence().active();
    }

    /** A mouth holding food or an item cannot lick the newborn clean; only the first-toilet steps read this. */
    static boolean mouthFree(YukkuriEntity parent) {
        return MouthGates.allowsFirstToiletParent(parent.component(YukkuriComponents.MOUTH).freeForExternalWork());
    }

    private YukkuriEntity person(UUID id) {
        return id != null && entity.level() instanceof ServerLevel server && server.getEntity(id) instanceof YukkuriEntity other ? other : null;
    }

    /** A never-fed baby, or one that has fallen below a settled belly, waits for a parent's care meal. */
    private boolean hungryForCare() { return entity.life().canReceiveCareFood() && (!firstMealDone || entity.life().nutrition() < 45); }

    private YukkuriEntity availableParent() {
        var mother = entity.family().expectsCare(entity.family().mother()) ? person(entity.family().mother()) : null;
        if (parentAvailable(mother) && CareApproach.sameFloor(mother,entity) && entity.distanceToSqr(mother) <= 144) return mother;
        var father = entity.family().expectsCare(entity.family().father()) ? person(entity.family().father()) : null;
        return parentAvailable(father) && CareApproach.sameFloor(father,entity) && entity.distanceToSqr(father) <= 144 ? father : null;
    }

    private boolean hasPracticeTarget() {
        BlockPos center = entity.habitat().shelter() == null ? entity.blockPosition() : entity.habitat().shelter().bed(entity.getUUID());
        if (center == null) center = entity.blockPosition();
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
            if (dx == 0 && dz == 0) continue;
            BlockPos candidate = center.offset(dx, 0, dz);
            if (entity.life().dryStand(candidate) && crawl.admits(entity, Vec3.atBottomCenterOf(candidate))) return true;
        }
        return false;
    }

    private BlockPos nextPracticeTarget() {
        BlockPos center = entity.habitat().shelter() == null ? entity.blockPosition() : entity.habitat().shelter().bed(entity.getUUID());
        if (center == null) center = entity.blockPosition();
        for (int attempt = 0; attempt < 8; attempt++) {
            int dx = entity.getRandom().nextInt(5) - 2;
            int dz = entity.getRandom().nextInt(5) - 2;
            if (dx == 0 && dz == 0) continue;
            BlockPos candidate = center.offset(dx, 0, dz);
            if (entity.life().dryStand(candidate) && crawl.admits(entity, Vec3.atBottomCenterOf(candidate))) return candidate;
        }
        return null;
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Version", 2);
        tag.putBoolean("Newborn", newborn);
        tag.putBoolean("Landed", landed);
        tag.putBoolean("FirstMealDone", firstMealDone);
        tag.putBoolean("FirstToiletDone", firstToiletDone);
        tag.putBoolean("Crawled", crawled);
        tag.putInt("PracticeRest", practiceRest);
        tag.putDouble("CrawlDistance", crawlDistance);
        if (entity.getVariant().isPredator()) {
            tag.putDouble("WingPractice", wingPractice);
            tag.putBoolean("Fledged", fledged);
            tag.putLong("FlapDay", flapDay);
            tag.putInt("FlapBouts", flapBouts);
            tag.putLong("NextWingPractice", nextPractice);
        }
        return tag;
    }

    /** Entities without a recorded birth-care contract (spawn eggs, commands) are not newborns; only real births opt in. */
    public void load(CompoundTag tag) {
        stop();
        lastPosition = null;
        wingPractice = Math.clamp(tag.getDouble("WingPractice"), 0, 1);
        fledged = tag.getBoolean("Fledged");
        flapDay = tag.getLong("FlapDay");
        flapBouts = tag.getInt("FlapBouts");
        nextPractice = tag.getLong("NextWingPractice");
        if (!tag.contains("Version")) {
            newborn = false;
            landed = firstMealDone = firstToiletDone = crawled = true;
            crawlDistance = CRAWL_DISTANCE_REQUIRED;
            return;
        }
        newborn = tag.getBoolean("Newborn");
        landed = tag.getBoolean("Landed");
        firstToiletDone = tag.getBoolean("FirstToiletDone");
        // Version 1 saved the first-toilet result but had no first-meal evidence. Preserve a completed
        // contract; every unfinished one waits for a newly observed swallow instead of inferring from bladder.
        firstMealDone = firstToiletDone || tag.contains("FirstMealDone") && tag.getBoolean("FirstMealDone");
        crawled = tag.getBoolean("Crawled");
        practiceRest = Math.clamp(tag.getInt("PracticeRest"), 0, 20);
        crawlDistance = Math.clamp(tag.getDouble("CrawlDistance"), 0, CRAWL_DISTANCE_REQUIRED);
        if (!newborn) {
            // A non-newborn has no first-toilet contract; never let missing booleans lock ordinary adults.
            firstMealDone = firstToiletDone = crawled = true;
            landed = true;
            crawlDistance = CRAWL_DISTANCE_REQUIRED;
        }
    }
}
