package io.github.longshou.mcyukkuri.entity;

import io.github.longshou.mcyukkuri.cognition.Ability;
import io.github.longshou.mcyukkuri.life.EcologyRoutines;
import io.github.longshou.mcyukkuri.life.FoodNoticeGoal;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.BehaviorContinuity;
import io.github.longshou.mcyukkuri.entity.presentation.PresentationGoals;
import io.github.longshou.mcyukkuri.pet.rules.ConscienceGoal;
import io.github.longshou.mcyukkuri.pet.rules.TrystGoal;
import io.github.longshou.mcyukkuri.event.HomeClaim;
import io.github.longshou.mcyukkuri.event.HomeClaimGoal;
import io.github.longshou.mcyukkuri.event.HomeTerritoryGoal;
import io.github.longshou.mcyukkuri.event.WildEventGoal;
import io.github.longshou.mcyukkuri.event.WildEvents;
import io.github.longshou.mcyukkuri.family.CareGoal;
import io.github.longshou.mcyukkuri.family.FarewellArbitration;
import io.github.longshou.mcyukkuri.family.LeaveHostGoal;
import io.github.longshou.mcyukkuri.intent.AskLedger;
import io.github.longshou.mcyukkuri.intent.Conductor;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.ExecutorGate.Step;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.life.AgitationLife;
import io.github.longshou.mcyukkuri.life.EscapeWater;
import io.github.longshou.mcyukkuri.social.YukkuriPersonality.Trait;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.mind.MindLife;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.motor.action.Pin;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.pet.PetAftermath;
import io.github.longshou.mcyukkuri.pet.PetCommandGoal;
import io.github.longshou.mcyukkuri.pet.PetLife;
import io.github.longshou.mcyukkuri.pet.PetSweetTease;
import io.github.longshou.mcyukkuri.pet.social.BadgeArcGoal;
import io.github.longshou.mcyukkuri.predator.PredatorLife;
import io.github.longshou.mcyukkuri.predator.PredatorPlayMove;
import io.github.longshou.mcyukkuri.settlement.ForageGoal;
import io.github.longshou.mcyukkuri.settlement.DenSeal;
import io.github.longshou.mcyukkuri.settlement.ForageTrip;
import io.github.longshou.mcyukkuri.social.BondLevels;
import io.github.longshou.mcyukkuri.social.Kindness;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.ThreatReaction;
import io.github.longshou.mcyukkuri.status.WeatherReaction;
import io.github.longshou.mcyukkuri.status.LearnedFear;
import io.github.longshou.mcyukkuri.social.HookRescueGoal;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.TemptGoal;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.phys.Vec3;

/** Existing ordered goals and their presentation identity bindings. No second component catalogue. */
final class YukkuriGoals {
    private Goal idleWalk, idleLook, playerLook, randomLook;
    private final YukkuriEntity owner;
    private final GoalSelector goalSelector;
    private PresentationGoals presentationGoals;
    private java.util.List<DomainHooks.Inputs> inputs;

    void updateInputs() { for (var source : inputs) source.updateInputs(); }
    private RoamingGoal roaming;
    private WildLookAroundGoal wildLook;
    private Kindness kindness;
    private ForageGoal forage;
    private HomeTerritoryGoal homeTerritory;
    private TemptGoal tempt;
    private FoodNoticeGoal foodNotice;
    private HookRescueGoal hookRescue;
    RoamingGoal roaming() { return roaming; }
    WildLookAroundGoal wildLook() { return wildLook; }
    Kindness kindness() { return kindness; }
    ForageGoal forage() { return forage; }
    HomeTerritoryGoal homeTerritory() { return homeTerritory; }
    boolean tempting() { return tempt != null && tempt.isRunning() || foodNotice != null && foodNotice.active(); }
    YukkuriGoals(YukkuriEntity owner, GoalSelector goalSelector) {
        this.owner = owner;
        this.goalSelector = goalSelector;
    }
    void registerGoals() {
        owner.initializeComponents();
        presentationGoals = new PresentationGoals(owner);
        goalSelector.addGoal(0, new EscapeWaterGoal());
        // A young the catch hat is unloading leaves on its own (walk to the brim or hop out); the taker's own goal only signals it.
        executor(2, new LeaveHostGoal(owner));
        goalSelector.addGoal(0, new HotFloorGoal());
        goalSelector.addGoal(0, new HouseExitGoal());
        goalSelector.addGoal(0, new OperationGoal());
        owner.createGrief();
        goalSelector.addGoal(1, presentationGoals.bind(PresentationGoals.PROTECTION, owner.grief().goal()));
        goalSelector.addGoal(1, new FleeGoal());
        owner.createMyon();
        goalSelector.addGoal(1, owner.myon().goal());
        executor(5, owner.myon().stickGoal());
        goalSelector.addGoal(1, presentationGoals.bind(PresentationGoals.MIND, new MindLife.FrenzyGoal(owner)));
        owner.createSanction();
        executor(2, presentationGoals.bind(PresentationGoals.SANCTION, owner.sanction().goal()));
        owner.createHeadwear();
        executor(3, presentationGoals.bind(PresentationGoals.HEADWEAR, owner.headwear().goal()));
        executor(3, owner.headwear().contemptGoal());
        executor(3, owner.headwear().scornedGoal());
        // Fetching its own lost hat outranks the grief that losing it started (the course's peak is 3) and every errand.
        goalSelector.addGoal(2, landBinding(PresentationGoals.SOCIAL, new AccessoryGoal()));
        var hookRescue = this.hookRescue = new HookRescueGoal(owner);
        executor(1, hookRescue);
        executor(2, owner.kinProtection());
        // A parent pleading for its young in a hand, going to lick it when let go and huddling home with it (above the fright course, 3).
        executor(2, owner.kinWitness());
        goalSelector.addGoal(1, presentationGoals.bind(PresentationGoals.THREAT, new ThreatReaction.ThreatGoal(owner, hookRescue)));
        executor(2, new LearnedFear.RetreatGoal(owner));
        executor(2, presentationGoals.bind(PresentationGoals.WEATHER, new WeatherReaction.WeatherGoal(owner)));
        goalSelector.addGoal(1, landBinding(PresentationGoals.LIFE, new FatigueGoal()));
        goalSelector.addGoal(1, new ShellGoal());
        // A player holding the care wheel open: the body stops and attends, above every errand and every daily goal. It yields
        // to the urgent reactions above the errands (logged reason) and the selector cannot start those while it holds the flags.
        goalSelector.addGoal(1, new WheelWaitGoal());
        goalSelector.addGoal(2, new HoldActionGoal());
        goalSelector.addGoal(2, presentationGoals.bind(PresentationGoals.FAMILY, new BirthGoal()));
        // Component goals retain the CareReceiver insertion point; EARLY factories may only retain the owner here.
        owner.registerComponentGoals(goalSelector, presentationGoals);
        // Add-on domain goals (the aquatic life): registered by the registration entry, never named here.
        inputs = DomainHooks.addGoals(owner, goalSelector, presentationGoals);
        goalSelector.addGoal(2, presentationGoals.bind(PresentationGoals.COMFORT_RECEIVER, new ComfortReceiverGoal()));
        goalSelector.addGoal(2, new PetLife.SessionGoal(owner));
        executor(3, presentationGoals.bind(PresentationGoals.PREDATOR, new PredatorLife.PredatorExecutor(owner)));
        var development = new CareGoal(owner, owner::childhood);
        var swaddle = new CareGoal(owner, owner::leafSwaddle);
        var comfort = new CareGoal(owner, owner::woundComfort);
        owner.bindDriveExecutors(List.of(development, swaddle, comfort));
        goalSelector.addGoal(3, presentationGoals.bind(PresentationGoals.CHILDHOOD, development));
        goalSelector.addGoal(3, presentationGoals.bind(PresentationGoals.LEAF_SWADDLE, swaddle));
        goalSelector.addGoal(3, presentationGoals.bind(PresentationGoals.COMFORT_GIVER, comfort));
        executor(3, presentationGoals.bind(PresentationGoals.LIFE, new LifeExecutor()));
        executor(3, presentationGoals.bind(PresentationGoals.FOUND_SHELTER, new FoundShelterExecutor()));
        // Above the life errands (3) and every daily goal: a pet caught breaking a rule, or owning up to it, is not drawn away.
        goalSelector.addGoal(2, landBinding(PresentationGoals.CONSCIENCE, new ConscienceGoal(owner)));
        goalSelector.addGoal(TrystGoal.PRIORITY, landBinding(PresentationGoals.TRYST, new TrystGoal(owner)));
        // A strong feeling's peak holds the body above errands; its easing idles listlessly above roaming (mind/EmotionCourse).
        goalSelector.addGoal(3, landBinding(PresentationGoals.EMOTION, new EmotionCourse.CourseGoal(owner, 3)));
        goalSelector.addGoal(6, landBinding(PresentationGoals.EMOTION, new EmotionCourse.CourseGoal(owner, 6)));
        goalSelector.addGoal(3, landBinding(PresentationGoals.DEN_SEAL, new DenSeal.FamilyGoal(owner)));
        owner.createMoldExile();
        // An order or sentence addressed to this individual answers above the childhood practice, the life errands and the course goals (3).
        goalSelector.addGoal(2, landBinding(PresentationGoals.MOLD_EXILE, owner.moldExile()));
        owner.createDrivenOut();
        goalSelector.addGoal(2, landBinding(PresentationGoals.DRIVEN_OUT, owner.drivenOut()));
        // Below the life needs, above every errand: a slave kept in the waste pit stays in it (settlement/PitSlave).
        executor(4, presentationGoals.bind(PresentationGoals.PIT_SLAVE, new PitSlaveGoal()));
        homeTerritory = new HomeTerritoryGoal(owner);
        goalSelector.addGoal(3, landBinding(PresentationGoals.HOME_TERRITORY, homeTerritory));
        goalSelector.addGoal(3, voluntaryLandBinding(PresentationGoals.HOME_CLAIM, new HomeClaimGoal(owner)));
        // The owner's voice command (come, follow, stay, nest): above every errand, behind the life needs, danger and penance registered before it.
        executor(3, new PetCommandGoal(owner));
        tempt = new TemptGoal(owner, 1.15, Ingredient.of(YukkuriEntity.FOOD), false) {
            private Player teaseOwner;
            private PetSweetTease.Mode teaseMode;
            private int teaseTicks;

            @Override public boolean canUse() {
                // A free stray has its own wider, line-of-sight scan (FoodNoticeGoal); this one keeps pets, house bodies and the wild.
                if (owner.isPassenger() || owner.life().widensFoodNotice()
                        || !(owner.life().canEat() || owner.life().canTakeAnySweet()) || !super.canUse()) return false;
                boolean sweetHold = owner.life().holdsSweet(player);
                if (!owner.life().canEat() && !sweetHold) return false;
                if (!owner.life().seeksOfferedFood(player)) return false;
                if (!(LearnedFear.hungerOverrides(owner) || owner.life().personality().fear(player.getUUID()) < BondLevels.SOCIAL_FEAR_LIMIT))
                    return false;
                if (sweetHold && owner.pet().isPet() && owner.pet().owned(player)) return true;
                return !owner.social().takeFoodApproach(player);
            }
            @Override public boolean canContinueToUse() {
                // Vanilla's continuation calls canUse() again, including the same contact handoff.
                return !owner.isPassenger() && (owner.life().canEat() || owner.life().canTakeAnySweet()) && super.canContinueToUse();
            }
            @Override public void start() {
                super.start();
                teaseOwner = null;
                teaseMode = null;
                teaseTicks = 0;
            }
            @Override public void tick() {
                super.tick();
                if (player != null && owner.pet().isPet() && owner.pet().owned(player) && owner.life().holdsSweet(player)) {
                    if (teaseOwner != player || teaseMode == null) {
                        var p = owner.life().personality();
                        int waitGrade = owner.skills().grade(Ability.WAIT);
                        teaseOwner = player;
                        teaseMode = PetSweetTease.assess(new PetSweetTease.Subject(
                                waitGrade, p.selfControl(), owner.pet().obedience(), p.boldness(),
                                owner.life().pickiness(), owner.getUUID().getLeastSignificantBits()));
                        teaseTicks = 0;
                        GameplayLog.event(owner, "tease", "mode={} owner={} wait_grade={} self_control={} obedience={} pickiness={}",
                                teaseMode.id(), player.getUUID(), waitGrade, p.selfControl(), owner.pet().obedience(), owner.life().pickiness());
                    }
                    teaseTicks++;
                    if (teaseMode == PetSweetTease.Mode.WAIT) {
                        if (owner.distanceToSqr(player) <= 3.5 * 3.5) owner.getNavigation().stop();
                        if (teaseTicks == 1 || teaseTicks % 40 == 0) owner.showAmbient("drool", "", 36);
                    } else {
                        if (owner.distanceToSqr(player) > 1.5 * 1.5 && owner.distanceToSqr(player) < 6.25)
                            owner.getNavigation().moveTo(player, 1.15);
                        if (teaseTicks == 1 || teaseTicks % 36 == 0) owner.showAmbient("open_drool", "", 34);
                        // The eager pet's own hop: the less self-control it has, the more often it springs; the height is its body's.
                        if (teaseTicks >= 8 && owner.distanceToSqr(player) <= 4.0 * 4.0
                                && owner.getRandom().nextInt(100) < (100 - owner.life().personality().selfControl()) / 10)
                            if (Motor.hopInPlace(owner, "tease_lunge"))
                                GameplayLog.event(owner, "tease", "hop owner={} self_control={}", player.getUUID(), owner.life().personality().selfControl());
                    }
                }
            }
            @Override public void stop() {
                Player watched = teaseOwner;
                PetSweetTease.Mode mode = teaseMode;
                int held = teaseTicks;
                teaseOwner = null;
                teaseMode = null;
                teaseTicks = 0;
                super.stop();
                if (watched != null && mode == PetSweetTease.Mode.LUNGE && held >= PetSweetTease.TEASE_TICKS
                        && watched.isAlive() && !owner.life().holdsSweet(watched)
                        && !owner.life().hasMouthFood() && owner.life().mealTicks() == 0
                        && owner.isAlive() && !owner.life().isSleeping() && !owner.isPanicking()
                        && Senses.sees(owner, watched)) {
                    if (owner.mind().feeling().petAftermath(PetAftermath.Kind.TEASE_MISS, owner.blockPosition())) {
                        GameplayLog.event(owner, "tease", "miss course=GRIEF owner={} ticks={}", watched.getUUID(), held);
                    }
                }
            }
        };
        goalSelector.addGoal(4, basicBinding(PresentationGoals.TEMPT, tempt));
        foodNotice = new FoodNoticeGoal(owner);
        goalSelector.addGoal(4, basicBinding(PresentationGoals.TEMPT, foodNotice));
        executor(5, presentationGoals.bind(PresentationGoals.FAMILY, new FamilyExecutor()));
        goalSelector.addGoal(5, new AgitationLife.BehaviorGoal(owner));
        goalSelector.addGoal(1, new AgitationLife.HeldGoal(owner));
        executor(4, presentationGoals.bind(PresentationGoals.HOUSE, new HouseGoal()));
        owner.createForageTrip();
        goalSelector.addGoal(ForageTrip.GOAL_PRIORITY, basicBinding(PresentationGoals.FORAGE_TRIP, owner.forageTrip()));
        forage = new ForageGoal(owner);
        goalSelector.addGoal(4, basicBinding(PresentationGoals.FORAGE, forage));
        owner.createTreasure();
        goalSelector.addGoal(4, landBinding(PresentationGoals.TREASURE, owner.treasure()));
        owner.createCannibalism();
        executor(2, presentationGoals.bind(PresentationGoals.CANNIBALISM, owner.cannibalism()));
        owner.createOffering();
        executor(2, presentationGoals.bind(PresentationGoals.SELF_OFFERING, owner.offering()));
        owner.createIndependence();
        // A reply may displace errands. Earlier priority-3 owners win ties, and the reply yields to active duties.
        goalSelector.addGoal(FarewellArbitration.ANSWER_PRIORITY, landBinding(PresentationGoals.INDEPENDENCE, owner.independence().seeOffGoal()));
        executor(4, presentationGoals.bind(PresentationGoals.HABITAT, new HabitatGoal()));
        // Priority 4: at 6 the (also priority 6) social goals kept the move flag whenever the child was seeking its parents' company, so the leave-taking never got its turn.
        goalSelector.addGoal(FarewellArbitration.DEPARTURE_PRIORITY, landBinding(PresentationGoals.INDEPENDENCE, owner.independence()));
        executor(6, presentationGoals.bind(PresentationGoals.DUTIES, new SettlementDutyGoal()));
        // A migration (discussion, packing, march) outranks daily, social and family routines by its want; the life needs still come first.
        executor(4, presentationGoals.bind(PresentationGoals.SETTLEMENT, new SettlementGoal()));
        executor(3, presentationGoals.bind(PresentationGoals.WILD_EVENT, new BadgeArcGoal(owner)));
        executor(5, presentationGoals.bind(PresentationGoals.WILD_EVENT, new WildEventGoal(owner)));
        kindness = new Kindness(owner);
        executor(4, new KindnessGoal());
        executor(4, owner.outing());
        // Above non-DriveGoal emotion/forage goals (CourseGoal 3, ForageGoal 4) so a pet towed on a real lead still answers it; DriveGoals compete inside Drive.
        executor(2, owner.lead());
        // Play outranks daily SING/EXERCISE while a wanted facility is reachable; PetOuting (4) still outranks play for picnic and recall.
        executor(5, presentationGoals.bind(PresentationGoals.PLAY, new PlaygroundGoal()));
        executor(5, presentationGoals.bind(PresentationGoals.DAILY, new DailyGoal()));
        executor(6, presentationGoals.bind(PresentationGoals.SOCIAL, new PeerGoal()));
        goalSelector.addGoal(6, basicBinding(PresentationGoals.SOCIAL, new SocialGoal()));
        executor(5, presentationGoals.bind(PresentationGoals.GROUP, new GroupGoal()));
        goalSelector.addGoal(6, landBinding(PresentationGoals.KEEPSAKE, new KeepsakeGoal()));
        owner.createWintering();
        executor(7, presentationGoals.bind(PresentationGoals.WINTERING, new WinteringGoal()));
        // Needs and duties can take the flags from a parent that is watching its child leave.
        goalSelector.addGoal(EmotionCourse.PARTING_PRIORITY, basicBinding(PresentationGoals.EMOTION,
                new EmotionCourse.CourseGoal(owner, EmotionCourse.PARTING_PRIORITY)));
        executor(8, new PetLife.VigilGoal(owner));
        roaming = new RoamingGoal(owner);
        var destination = new DestinationGoal();
        presentationGoals.bind(PresentationGoals.ROAMING, destination, roaming);
        executor(8, destination);
        // Plain incidental looks and an undirected stroll stay below all chosen work.
        wildLook = new WildLookAroundGoal(owner);
        goalSelector.addGoal(9, idleLook = basicBinding(PresentationGoals.WILD_LOOK_AROUND, wildLook));
        goalSelector.addGoal(9, idleWalk = basicBinding(PresentationGoals.ROAMING, roaming));
        goalSelector.addGoal(10, playerLook = landGoal(new LookAtPlayerGoal(owner, Player.class, 6.0F), true));
        goalSelector.addGoal(11, randomLook = landGoal(new RandomLookAroundGoal(owner), true));
    }

    /** Register the same object with vanilla and the READY chooser. Each executor keeps its own flags. */
    private void executor(int priority, DriveGoal goal) {
        goalSelector.addGoal(priority, goal);
        owner.bindDriveExecutors(List.of(goal));
    }

    private boolean basicFree(boolean continuing) {
        // A claimed duty (the family's WATCH included) holds the body; the family errands compete as offers, not as a veto.
        return continuing || !owner.duty().claimed();
    }

    private abstract class LandExecutor extends DriveGoal {
        LandExecutor(Flag first, Flag... rest) {
            super(owner);
            setFlags(EnumSet.of(first, rest));
        }

        @Override protected boolean eligible() {
            return !owner.pet().care().walk().towed() && basicFree(owner.drive().activeGoal() == this);
        }
    }

    /** The bound wrapper retains its selector identity and delegates the real goal only in its land territory. */
    private <G extends Goal> Goal landBinding(PresentationGoals.Source<G> source, G delegate) {
        return presentationGoals.bind(source, landGoal(delegate, false), delegate);
    }
    /** As {@link #landBinding}, behind the towed-on-a-lead gate of {@link #landGoal(Goal, boolean, boolean)}. */
    private <G extends Goal> Goal voluntaryLandBinding(PresentationGoals.Source<G> source, G delegate) {
        return presentationGoals.bind(source, landGoal(delegate, false, true), delegate);
    }
    private <G extends Goal> Goal basicBinding(PresentationGoals.Source<G> source, G delegate) {
        return presentationGoals.bind(source, landGoal(delegate, true), delegate);
    }
    private Goal landGoal(Goal delegate, boolean basic) { return landGoal(delegate, basic, basic); }
    /**
     * The one admission gate of the ordinary-life goals. {@code voluntary} walking goals (strolls, company walks, play, daily and social
     * walks, foraging, habitat, tempt and food notice: every {@code basic} goal with the MOVE flag, and Kindness) are neither started
     * nor continued while the body is towed on a person's lead: the lead's follow, hop and bouts (pet/LeadFollow) are its only movers.
     * Needs, danger, family and story goals are admitted as before.
     */
    private Goal landGoal(Goal delegate, boolean basic, boolean voluntary) {
        boolean walks = voluntary && delegate.getFlags().contains(Goal.Flag.MOVE);
        return new Goal() {
            { setFlags(delegate.getFlags()); }
            @Override public boolean canUse() {
                return !(walks && owner.pet().care().walk().towed()) && (!basic || basicFree(false)) && delegate.canUse();
            }
            @Override public boolean canContinueToUse() {
                return !(walks && owner.pet().care().walk().towed()) && (!basic || basicFree(true))
                        && delegate.canContinueToUse();
            }
            @Override public boolean isInterruptable() { return delegate.isInterruptable(); }
            @Override public boolean requiresUpdateEveryTick() { return delegate.requiresUpdateEveryTick(); }
            @Override public void start() { delegate.start(); }
            @Override public void tick() { delegate.tick(); }
            @Override public void stop() { delegate.stop(); }
            @Override public String toString() { return delegate.getClass().getSimpleName(); }
        };
    }
    private final class OperationGoal extends Goal {
        OperationGoal(){setFlags(EnumSet.of(Flag.MOVE,Flag.LOOK));}
        @Override public boolean canUse(){return owner.operations().controlling();}
        @Override public boolean canContinueToUse(){return owner.operations().controlling();}
        @Override public boolean requiresUpdateEveryTick(){return true;}
        @Override public void start(){owner.directNavigation().stop(); owner.operations().driveRoll();}
        @Override public void tick(){owner.directNavigation().stop(); owner.operations().driveRoll();}
    }
    private final class HoldActionGoal extends Goal {
        HoldActionGoal() { setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }
        @Override public boolean canUse() {
            // A running bereavement holds the body here whenever the grief peak goal does not (peak given way to hunger/injury, carried, hurt, past the peak).
            return owner.requestedActionValue() != null || owner.bereaving() && !owner.mind().feeling().holdsBereavement()
                    || HomeClaim.declaring(owner) && !homeTerritory.active() && !homeTerritory.declarationChallenged();
        }
        @Override public boolean requiresUpdateEveryTick() { return true; }
        @Override public void start() { tick(); }
        @Override public void tick() {
            owner.directNavigation().stop();
            if (HomeClaim.declaring(owner)) SurfaceApproach.halt(owner);
        }
        @Override public void stop() {
            if (!homeTerritory.active()) HomeClaim.interruptDeclaration(owner);
        }
    }
    private final class ShellGoal extends Goal {
        ShellGoal(){setFlags(EnumSet.of(Flag.MOVE,Flag.LOOK));}
        @Override public boolean canUse(){return owner.shellRetraction().controlsMovement();}
        @Override public boolean canContinueToUse(){return owner.shellRetraction().controlsMovement();}
        @Override public boolean requiresUpdateEveryTick(){return true;}
        @Override public void tick(){owner.directNavigation().stop();}
    }
    private final class WheelWaitGoal extends Goal {
        WheelWaitGoal() { setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }
        private io.github.longshou.mcyukkuri.interaction.WheelWait wheelWait() { return owner.pet().conscience().wheelWait(); }
        @Override public boolean canUse() { return wheelWait().claimable(); }
        @Override public boolean canContinueToUse() {
            if (!wheelWait().running()) return false;
            // The selector never runs a same-or-higher-priority goal's canUse while this holds the flags: ask the wait itself.
            String why = wheelWait().yieldReason(hookRescue.due());
            if (why == null) return true;
            wheelWait().yieldTo(why);
            return false;
        }
        @Override public void start() { wheelWait().goalStarted(); }
        @Override public void tick() { wheelWait().tickGoal(); }
        @Override public void stop() { wheelWait().goalStopped(); }
        @Override public boolean requiresUpdateEveryTick() { return true; }
    }
    private final class FleeGoal extends Goal {
        private int pinWait;
        FleeGoal() { setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }
        @Override public boolean canUse() { return Pin.predatorHeld(owner) != null
                || owner.panicTicksValue() > 0 && !owner.predator().recoveringFlight()
                && !owner.grief().protecting() && !owner.cannibalism().guarding() && !owner.cannibalism().wouldGuard() && !owner.shellRetracts() && !owner.isPassenger()
                && !owner.family().carry().shelteredFrom(owner.status().reactions().threat().evidence()); }
        @Override public void start() {
            var hurter = owner.getLastHurtByMob();
            var fix = hurter == null ? owner.status().reactions().threat().evidence() : owner.status().reactions().threat().contact(hurter);
            if (fix != null) owner.grief().protectOrFlee("panic", fix);
        }
        @Override public boolean requiresUpdateEveryTick() { return true; }
        @Override public void tick() {
            // A predator's wing-mantle owns the body: it struggles on its own clock and cries, and cannot run until let go.
            Pin pin = Pin.predatorHeld(owner);
            if (pin != null) {
                owner.directNavigation().stop();
                int interval = PredatorPlayMove.struggleInterval(owner.life().personality().boldness(),
                        pin.attacker().species().traits().might());
                if (++pinWait >= interval) {
                    pinWait = 0;
                    Pin.struggle(owner);
                    owner.speak("plea_spare");
                    GameplayLog.event(owner, "threat", "pin struggle predator={} held_ticks={} interval={} boldness={}",
                            pin.attacker().getUUID(), Pin.heldTicks(owner), interval, owner.life().personality().boldness());
                }
                return;
            }
            pinWait = 0;
            if (owner.grief().protecting() || owner.cannibalism().guarding()) return;
            if (owner.panicTicksValue() > 100) { owner.directNavigation().stop(); return; }
            if (owner.status().reactions().threat().heldBack()) return;
            // A skilled resident that has reached its den can seal while fleeing, whatever drove it home.
            if (owner.status().reactions().threat().seal().drive(owner.getLastHurtByMob())) return;
            var hurter = owner.getLastHurtByMob();
            var flight = owner.status().reactions().threat().flight();
            // A body that took a blow flees the one it knows struck it, from where it last perceived it (contact is a perception);
            // with no live hurter it flees its threat evidence point, or from nothing in particular.
            var fix = hurter == null ? owner.status().reactions().threat().evidence() : owner.status().reactions().threat().contact(hurter);
            if (fix == null) flight.fleeWithoutSource();
            else if (fix.distanceSqr(owner) <= 576) flight.flee(fix);
            else SurfaceApproach.halt(owner);
        }
        @Override public void stop() {
            owner.family().carry().endFlight();
            owner.status().reactions().threat().seal().reset();
            owner.status().reactions().threat().flight().forgetRoute();
            owner.directNavigation().stop();
        }
    }
    private final class HotFloorGoal extends Goal {
        HotFloorGoal() { setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP)); }
        @Override public boolean canUse() { return owner.life().hotFloor().active() && !owner.isInWaterOrBubble(); }
        @Override public boolean requiresUpdateEveryTick() { return true; }
        @Override public void start() { owner.life().wakeForDanger("hot_floor"); owner.life().interrupt(); }
        @Override public void tick() { owner.life().hotFloor().tick(); }
        @Override public void stop() { owner.directNavigation().stop(); }
    }
    private final class FatigueGoal extends Goal {
        FatigueGoal() { setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP)); }
        @Override public boolean canUse() { return owner.life().wantsCollapse(); }
        @Override public boolean canContinueToUse() { return owner.life().fatigueActive() && owner.life().canFatigueRest(); }
        @Override public boolean requiresUpdateEveryTick() { return true; }
        @Override public void start() { owner.life().startFatigueRest(); }
        @Override public void tick() { owner.life().tickFatigueRest(); }
        @Override public void stop() { owner.life().stopFatigueRest(); }
    }
    /** The body's own needs (drink, relief, warmth, rest, meals, errands for food) as offers of the one chooser; see {@code YukkuriLife}. */
    private final class LifeExecutor extends DriveGoal {
        LifeExecutor() {
            super(owner);
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }
        @Override protected boolean eligible() { return owner.life().eligible(); }
        @Override protected List<Desire> wants() { return owner.life().offers(); }
        @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) { return owner.life().begin(offer); }
        /** A want that could not begin stays out of the ranking until the body's own facts change (not retried every evaluation). */
        @Override public boolean refusesWhenDeclined() { return true; }
        @Override public boolean stillValid() { return owner.life().valid(); }
        @Override public Commitment commitment() { return owner.life().commitment(); }
        @Override protected boolean interruptible() { return owner.life().interruptible(); }
        @Override public Step advance() { return owner.life().advance(); }
        @Override public void end(String reason) { owner.life().stopGoal(); }
    }
    private final class FoundShelterExecutor extends DriveGoal {
        FoundShelterExecutor() {
            super(owner);
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }
        @Override protected boolean eligible() { return owner.life().foundCover().eligible(); }
        @Override protected List<Desire> wants() { return owner.life().foundCover().offers(); }
        @Override public boolean refusesWhenDeclined() { return true; }
        @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) { return owner.life().foundCover().begin(offer); }
        @Override public boolean stillValid() { return owner.life().foundCover().stillValid(); }
        @Override public Commitment commitment() { return owner.life().foundCover().commitment(); }
        @Override protected boolean interruptible() { return owner.life().foundCover().interruptible(); }
        @Override public Step advance() { return owner.life().foundCover().advance(); }
        @Override public void end(String reason) { owner.life().foundCover().stop(); }
    }
    private final class HabitatGoal extends LandExecutor {
        HabitatGoal() { super(Flag.MOVE, Flag.LOOK); }
        @Override protected boolean eligible() {
            return super.eligible() && !HomeClaim.holds(owner) && (owner.drive().activeGoal() == this || !owner.agitation().hunting());
        }
        @Override protected List<Desire> wants() {
            var held = owner.drive().held();
            if (held != null && held.executor() == this && owner.habitat().canContinue()) return List.of(held.desire());
            return owner.habitat().offers();
        }
        @Override public boolean refusesWhenDeclined() { return true; }
        @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) { return owner.habitat().begin(offer); }
        @Override public boolean stillValid() { return owner.habitat().canContinue(); }
        @Override public Step advance() { return owner.habitat().advance(); }
        @Override public void end(String reason) { owner.habitat().stop(); }
    }
    private final class WinteringGoal extends LandExecutor {
        WinteringGoal() { super(Flag.MOVE, Flag.LOOK); }
        @Override protected List<Desire> wants() { return owner.wintering().offers(); }
        @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) { return owner.wintering().begin(offer); }
        @Override public boolean stillValid() { return owner.wintering().canContinue(); }
        @Override public Step advance() { return owner.wintering().advance(); }
        @Override public void end(String reason) { owner.wintering().stop(); }
    }
    private final class PitSlaveGoal extends DriveGoal {
        PitSlaveGoal() { super(owner); setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }
        @Override protected boolean eligible() { return true; }
        @Override protected List<Desire> wants() { return owner.settlement().duties().pit().offers(); }
        @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) { return true; }
        @Override public boolean stillValid() { return owner.settlement().duties().pit().stillValid(); }
        @Override public Step advance() { return owner.settlement().duties().pit().advance(); }
        @Override public void end(String reason) { owner.settlement().duties().pit().stop(); }
    }
    private final class SettlementDutyGoal extends LandExecutor {
        SettlementDutyGoal() { super(Flag.MOVE, Flag.LOOK); }
        @Override protected boolean eligible() { return super.eligible() && !owner.agitation().hunting(); }
        @Override protected List<Desire> wants() { return owner.settlement().duties().offers(); }
        @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) { return owner.settlement().duties().begin(offer); }
        @Override public boolean stillValid() { return owner.settlement().duties().stillValid(); }
        @Override public Step advance() { return owner.settlement().duties().advance(); }
        @Override public void end(String reason) { owner.settlement().duties().stop(); }
    }
    /** One settlement walk: ordinary life at the settlement, and the same walk while this member takes part in a migration that has
     *  not reached the new site (which wants more than daily, social and family routines). The clock looks; this commits. */
    private final class SettlementGoal extends LandExecutor {
        SettlementGoal() { super(Flag.MOVE, Flag.LOOK); }
        @Override protected boolean eligible() {
            // A body on its owner's outing walks the outing's way, not the settlement's: the outing alone carries it home.
            return super.eligible() && !owner.outing().onOuting() && !HomeClaim.holds(owner)
                    && (owner.drive().activeGoal() == this || !owner.agitation().hunting());
        }
        @Override protected List<Desire> wants() { return owner.settlement().offers(); }
        @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) { return owner.settlement().begin(offer); }
        @Override public boolean stillValid() { return owner.settlement().canContinue(); }
        @Override public Commitment commitment() { return owner.settlement().commitment(); }
        @Override public Step advance() { return owner.settlement().advance(); }
        @Override public void end(String reason) { owner.settlement().stop(); }
    }
    private final class PlaygroundGoal extends LandExecutor {
        PlaygroundGoal() { super(Flag.MOVE, Flag.LOOK, Flag.JUMP); }
        @Override protected List<Desire> wants() { return owner.playLife().offers(); }
        @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) { return owner.playLife().beginOffer(offer.desire()); }
        @Override public boolean stillValid() { return owner.playLife().canContinue(); }
        @Override public Commitment commitment() { return owner.playLife().commitment(); }
        @Override protected boolean interruptible() {
            return BehaviorContinuity.emergency(owner) || owner.pet().conscience().catchPending() || owner.pet().conscience().confessionUrgent();
        }
        @Override public Step advance() { return owner.playLife().advance(); }
        @Override public void end(String reason) { owner.playLife().stop(); }
    }
    private final class KeepsakeGoal extends Goal {
        @Override public boolean isInterruptable() { return BehaviorContinuity.emergency(owner) || owner.pet().conscience().catchPending()
                || owner.pet().conscience().confessionUrgent() || !owner.keepsake().committing(); }
        KeepsakeGoal() { setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }
        @Override public boolean canUse() { return !owner.agitation().hunting() && !owner.mind().feeling().subdued() && owner.keepsake().canUse(); }
        @Override public boolean canContinueToUse() { return owner.keepsake().canContinue(); }
        @Override public boolean requiresUpdateEveryTick() { return true; }
        @Override public void tick() { owner.keepsake().tickGoal(); }
        @Override public void stop() { owner.keepsake().stop(); }
    }
    private final class GroupGoal extends LandExecutor {
        GroupGoal() { super(Flag.MOVE, Flag.LOOK); }
        @Override protected List<Desire> wants() {
            var group = owner.groupInteraction();
            return group.active() || !owner.agitation().hunting() && !owner.mind().feeling().subdued() ? group.offers() : List.of();
        }
        @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) { return owner.groupInteraction().beginOffer(offer.desire()); }
        @Override public boolean stillValid() { return owner.groupInteraction().canContinueToUse(); }
        @Override public Commitment commitment() { return owner.groupInteraction().commitment(); }
        @Override protected boolean interruptible() {
            return BehaviorContinuity.emergency(owner) || owner.pet().conscience().catchPending() || owner.pet().conscience().confessionUrgent();
        }
        @Override public Step advance() { return owner.groupInteraction().advance(); }
        @Override public void end(String reason) { owner.groupInteraction().stop(); }
    }
    /** The injured companion stays and faces the kin that came to lick it. */
    private final class ComfortReceiverGoal extends Goal {
        @Override public boolean isInterruptable() { return BehaviorContinuity.emergency(owner) || !(owner.woundComfort().inContact()); }
        ComfortReceiverGoal() { setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }
        @Override public boolean canUse() { return owner.woundComfort().groundReceiving(); }
        @Override public boolean canContinueToUse() { return owner.woundComfort().groundReceiving(); }
        @Override public boolean requiresUpdateEveryTick() { return true; }
        @Override public void tick() { owner.woundComfort().tickReceiver(); }
        @Override public void stop() { owner.woundComfort().receiverYielded(); }
    }
    private final class DailyGoal extends LandExecutor {
        DailyGoal() { super(Flag.MOVE, Flag.LOOK); }
        @Override protected List<Desire> wants() { return owner.dailyLife().offers(); }
        @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) { return owner.dailyLife().beginOffer(offer); }
        @Override public boolean stillValid() { return owner.dailyLife().valid(); }
        @Override public Commitment commitment() { return owner.dailyLife().commitment(); }
        @Override protected boolean interruptible() { return owner.dailyLife().allowInterrupt(); }
        @Override public Step advance() { return owner.dailyLife().tickStep(); }
        @Override public void end(String reason) { owner.dailyLife().endFromGoal(); }
    }

    private final class PeerGoal extends LandExecutor {
        PeerGoal() { super(Flag.MOVE, Flag.LOOK); }
        @Override protected List<Desire> wants() { return owner.social().peerOffers(); }
        @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) { return owner.social().beginPeer(offer.desire()); }
        @Override public boolean stillValid() { return owner.social().peerTask() && owner.social().canContinue(); }
        @Override public Commitment commitment() { return owner.social().greeting() ? Commitment.HARD : Commitment.NONE; }
        @Override protected boolean interruptible() { return !owner.social().greeting() || BehaviorContinuity.emergency(owner); }
        @Override public Step advance() { return owner.social().stepPeer(); }
        @Override public void end(String reason) { owner.social().endFromGoal(); }
    }

    private final class KindnessGoal extends LandExecutor {
        KindnessGoal() { super(Flag.MOVE, Flag.LOOK); }
        @Override protected boolean eligible() { return !owner.pet().care().walk().towed(); }
        @Override protected List<Desire> wants() { return kindness.offers(); }
        @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) { return kindness.begin(offer.desire()); }
        @Override public boolean stillValid() { return kindness.continues(); }
        @Override public Commitment commitment() { return kindness.commitment(); }
        @Override public Step advance() { return kindness.advance(); }
        @Override public void end(String reason) { kindness.stop(); }
    }

    private final class DestinationGoal extends LandExecutor {
        DestinationGoal() { super(Flag.MOVE); }
        @Override protected List<Desire> wants() { return roaming.offers(); }
        @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) { return roaming.begin(offer.desire()); }
        @Override public boolean stillValid() { return roaming.canContinueToUse(); }
        @Override public Step advance() { return roaming.advance(); }
        @Override public void end(String reason) { roaming.stop(); }
    }

    private final class AccessoryGoal extends Goal {
        AccessoryGoal() { setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }
        @Override public boolean canUse() { return owner.social().startAccessory(); }
        @Override public boolean canContinueToUse() { return owner.social().retrievingAccessory() && owner.social().canContinue(); }
        @Override public boolean isInterruptable() { return BehaviorContinuity.emergency(owner); }
        @Override public boolean requiresUpdateEveryTick() { return true; }
        @Override public void tick() { owner.social().tickGoal(); }
        @Override public void stop() { owner.social().endFromGoal(); }
    }
    private final class SocialGoal extends Goal {
        @Override public boolean isInterruptable() {
            return BehaviorContinuity.emergency(owner) || owner.social().humanContact() || !owner.social().active()
                    || owner.family().canAnswerDenial() || owner.pet().conscience().broodResponseUrgent();
        }
        SocialGoal() { setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }
        @Override public boolean canUse() { return !owner.mind().feeling().subdued() && owner.social().canUse(); }
        @Override public boolean canContinueToUse() { return owner.social().canContinue(); }
        @Override public boolean requiresUpdateEveryTick() { return true; }
        @Override public void tick() { owner.social().tickGoal(); }
        @Override public void stop() { owner.social().endFromGoal(); }
    }
    /** In water the body works its way out through one EscapeWater run per fall; exhaustion does not renew its attempts within the fall
     *  (a finished run is dropped only once the body stops struggling, so the next fall gets its own).
     *  Out of the water it holds still
     *  for the breath. The edges whose climb failed are remembered here across runs. It owns the fall's incident: opened
     *  once the plunge's impact is over and the body works its way out, so helpers near decide once each, and settled once the body
     *  is out (aboard, held, ashore). */
    private final class EscapeWaterGoal extends Goal {
        private final Map<BlockPos, Long> avoid = new HashMap<>();
        private IntentRunner runner;
        private String incident;
        EscapeWaterGoal() { setFlags(EnumSet.of(Flag.MOVE, Flag.JUMP, Flag.LOOK)); }
        @Override public boolean canUse() {
            var water = owner.waterDistress();
            // A failed last step on the dry lip must give other movement goals a turn.
            boolean seekingBank = water.escaping() && (owner.isInWaterOrBubble() || runner == null);
            return (seekingBank || water.climbing() || water.restingBreath() || incident != null && out()
                    || runner != null && runner.active()) && !bodyOwnedInWater() && !owner.predatorFlying();
        }
        @Override public void start() {
            if (owner.isInWaterOrBubble() && runner != null && !runner.active()) runner = null;
        }
        private boolean bodyOwnedInWater() {
            var intent = Drive.running(owner, "aquatic");
            return intent != null && intent.ownsBodyInWater() || owner.social().ownsBodyInWater();
        }
        @Override public boolean requiresUpdateEveryTick() { return true; }
        @Override public void tick() {
            boolean struggles = owner.waterDistress().struggles();
            // out (standing, aboard, held): the fall is over, and a fall during the breath is a new incident
            if (incident != null && out()) settle();
            // After the plunge's impact, or as soon as a wading body can work its way out.
            if (incident == null && struggles) incident = AskLedger.server().open(owner, "water",
                    "stage=" + owner.family().stage() + " landing=" + owner.family().landingOutcome() + " last=" + owner.motor().lastDetail());
            if (!struggles && (runner == null || owner.isInWaterOrBubble() || out())) {
                halt(out() ? "escape_safe" : "escape_unavailable"); owner.getNavigation().stop();
                // plunged again after a finished run: this fall is new and gets its own run once its impact is over
                if (runner != null && runner.result() != IntentRunner.Result.RUNNING) runner = null;
                return;
            }
            if (runner == null) {
                runner = new IntentRunner(owner, new EscapeWater(owner, avoid), "escape_water").target(() -> EscapeWater.target(owner));
                runner.start();
            }
            if (runner != null) runner.tick();
        }
        private void halt(String why) { if (runner != null) runner.stop(why); }
        @Override public void stop() {
            halt(out() ? "escape_safe" : "escape_stop");
            owner.directNavigation().stop();
            if (incident != null && out()) settle();
            else if (runner != null && runner.result() == IntentRunner.Result.INTERRUPTED) runner = null;
        }
        /** Out of the fall: standing or aboard (a hat, a carrier); a body still in the air settles once it lands (its breath). */
        private boolean out() { return EscapeWater.safe(owner); }
        private void settle() {
            halt("escape_safe");
            runner = null;
            AskLedger.server().settle(incident, owner.getVehicle() instanceof YukkuriEntity ? "held" : owner.isPassenger() ? "aboard" : "ashore");
            if (owner.isAlive()) owner.life().personality().experienced(Trait.BOLDNESS, 1, "water_escape");
            incident = null;
        }
    }
    private final class HouseExitGoal extends Goal {
        HouseExitGoal(){setFlags(EnumSet.of(Flag.MOVE));}
        @Override public boolean canUse(){return owner.house().mustExit();}
        @Override public boolean canContinueToUse(){return owner.house().mustExit();}
        @Override public boolean requiresUpdateEveryTick(){return true;}
        @Override public void tick(){owner.house().tickExit();}
        @Override public void stop(){owner.house().stopExit();}
    }
    /** The house routine: the clock plans the next round from what the resident sees; this offers it and runs it once chosen. */
    private final class HouseGoal extends LandExecutor {
        HouseGoal() { super(Flag.MOVE, Flag.LOOK); }
        @Override protected boolean eligible() { return super.eligible() && !owner.agitation().hunting() && owner.house().eligible(); }
        @Override protected List<Desire> wants() { return owner.house().offers(); }
        @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) { return owner.house().begin(); }
        @Override public boolean stillValid() { return owner.house().canContinue(); }
        @Override public Commitment commitment() { return owner.house().active() ? Commitment.SOFT : Commitment.NONE; }
        @Override public Step advance() { return owner.house().stepGoal(); }
        @Override public void end(String reason) { owner.house().stop(); }
    }
    /** Care, search, following, attendance and courtship as one offer: {@link io.github.longshou.mcyukkuri.family.FamilyLife#offers}
     *  peeks the next errand (ATTEND included, since it preempts the rest exactly as the deleted AttendGoal did), {@code begin}
     *  commits it. Interruptability is per task, not a blanket flag: a running tableau (ATTEND) only yields to danger or the
     *  birth-priority comfort beat; an ordinary errand also yields whenever the body would yield it to comfort anyway. */
    private final class FamilyExecutor extends DriveGoal {
        FamilyExecutor() { super(owner); setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }
        @Override protected boolean eligible() {
            return !owner.family().prioritizesBirth() && (!WildEvents.reserved(owner) || owner.life().hasUrgentNeed());
        }
        @Override protected List<Desire> wants() {
            // Re-offer the held choice unconditionally while committed: offers() itself returns nothing once a task is
            // running (task != NONE), so gating this on canContinue() would drop the offer to score 0 on any momentary
            // blip (a chew tick, a hunger threshold crossing) during a long errand (a multi-child carry), nudging the
            // chooser's hysteresis toward switching away mid-carry. stillValid() (canContinue()) still ends the task the
            // same tick it genuinely should, through the gate's own continuation check.
            var held = owner.drive().held();
            if (held != null && held.executor() == this) return List.of(owner.family().heldDesire(held.desire()));
            return owner.family().offers();
        }
        @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) { return owner.family().begin(offer.desire()); }
        @Override public boolean stillValid() { return owner.family().canContinue(); }
        // A child in the mouth or mid-lift (not one riding a migration) is an indivisible stretch: the chooser may not evict it for a higher-scoring want
        // the way it could a never-started one (the same guard CareGoal keeps for its own in-contact work). Not while a
        // set-down is due: ExecutorGate's isInterruptable short-circuits to false on busy() before it ever reads
        // interruptible(), which would otherwise block ParentCarry.setDownGoal() (priority 2, vanilla, outside the
        // chooser) from ever preempting to run the actual release -- the carry_home "children held" regression.
        @Override public boolean busy() {
            return owner.family().carryIndivisible() && !BehaviorContinuity.emergency(owner) && !owner.family().carry().setDownDue();
        }
        @Override protected boolean interruptible() {
            if (owner.family().attending()) return BehaviorContinuity.emergency(owner) || owner.family().prioritizesBirth();
            return BehaviorContinuity.emergency(owner) || owner.family().carry().setDownDue()
                    || owner.family().watchingHome() || owner.family().searchingFood() || owner.family().yieldsToComfort();
        }
        @Override public Commitment commitment() { return interruptible() ? Commitment.NONE : Commitment.HARD; }
        @Override public Step advance() { owner.family().tickGoal(); return Step.RUNNING; }
        @Override public void end(String reason) { owner.family().stopGoal(); }
    }
    /**
     * Both roles of a running birth: while the current beat casts this body, it runs the beat's intent for it with
     * its own IntentRunner and reports the end to the choreography; a role with nothing to run holds still and plays its beat.
     * Otherwise the birth-priority family duty (comforting a hurt newborn).
     */
    private final class BirthGoal extends Goal {
        private IntentRunner runner;
        private Conductor.Role runnerRole;
        BirthGoal() { setFlags(EnumSet.of(Flag.MOVE,Flag.LOOK)); }
        @Override public boolean canUse() { return owner.family().birthRole()!=null||owner.family().prioritizesBirth()&&owner.family().birthComfortDue(); }
        @Override public boolean canContinueToUse() { return owner.family().birthRole()!=null||owner.family().prioritizesBirth()&&owner.family().canContinue(); }
        @Override public boolean requiresUpdateEveryTick() { return true; }
        // The displaced ordinary family goal may have stopped after canUse; reacquire the same birth duty.
        @Override public void start() { if(owner.family().birthRole()==null)owner.family().startBirthComfort(); }
        @Override public void tick() {
            var role=owner.family().birthRole();
            if(role==null){ release("role_ended"); owner.family().tickGoal(); return; }
            var intent=role.choreography().intentFor(owner.getUUID());
            if(runner!=null&&runner.intent()!=intent) release("beat_changed");
            if(intent==null){ owner.family().holdBirthRole(role); return; }
            if(owner.life().mealTicks()>0)return;
            if(runner==null){ runner=new IntentRunner(owner,intent,"birth_"+role.role()); runnerRole=role; runner.start(); owner.family().birthIntentStarted(role,intent); }
            runner.tick();
            owner.family().watchBirth(role);
            if(runner.result()!=IntentRunner.Result.RUNNING){ role.choreography().report(owner.getUUID(),intent,runner.result()); runner=null; }
        }
        @Override public void stop() { release("birth_goal_stop"); owner.family().stopBirthGoal(); }
        // A runner cut off (the body panics, is carried, the goal yields) reports INTERRUPTED, so its beat branches at once; a stale one is ignored.
        private void release(String why) { if(runner!=null){ runner.stop(why); runnerRole.choreography().report(owner.getUUID(),runner.intent(),runner.result()); runner=null; } }
    }
    void saveDebugGoals(CompoundTag tag) {
        if (EcologyRoutines.house(owner)) {
            // Read-only observation for operators and automated checks: which goals are running right now.
            var running = new ListTag();
            goalSelector.getAvailableGoals().stream().filter(WrappedGoal::isRunning)
                    .forEach(goal -> running.add(StringTag.valueOf(goal.getGoal().getClass().getSimpleName() + "@" + goal.getPriority())));
            tag.put("YukkuriDebugGoals", running);
        }
    }
    PresentationGoals.Running runningGoals() {
        return presentationGoals.running(goalSelector.getAvailableGoals());
    }
    List<String> runningGoalIds() {
        return goalSelector.getAvailableGoals().stream().filter(WrappedGoal::isRunning)
                .map(goal -> goal.getGoal().toString() + "@" + goal.getPriority()).toList();
    }
    Goal moveOwner() {
        for (var slot : goalSelector.getAvailableGoals())
            if (slot.isRunning() && slot.getFlags().contains(Goal.Flag.MOVE)) return slot.getGoal();
        return null;
    }

    boolean isIdleMoveOwner(Goal goal) {
        return goal == idleWalk || goal == idleLook || goal == randomLook;
    }

    boolean holdsExclusiveMove() {
        var goal = moveOwner();
        return goal != null && !isIdleMoveOwner(goal) && (!(goal instanceof DriveGoal) || !goal.isInterruptable());
    }

    boolean holdsExclusiveControl() {
        for (var slot : goalSelector.getAvailableGoals()) {
            if (!slot.isRunning() || slot.getGoal() == playerLook || isIdleMoveOwner(slot.getGoal())) continue;
            if (slot.getFlags().contains(Goal.Flag.MOVE) || slot.getFlags().contains(Goal.Flag.LOOK)) return true;
        }
        return false;
    }
}
