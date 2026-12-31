package io.github.longshou.mcyukkuri.entity;

import io.github.longshou.mcyukkuri.cognition.Ability;
import io.github.longshou.mcyukkuri.life.EcologyRoutines;
import io.github.longshou.mcyukkuri.life.FoodNoticeGoal;
import io.github.longshou.mcyukkuri.rare.KotatsuHostGoal;
import io.github.longshou.mcyukkuri.rare.KotatsuStewGoal;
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
import io.github.longshou.mcyukkuri.family.LeaveHostGoal;
import io.github.longshou.mcyukkuri.intent.AskLedger;
import io.github.longshou.mcyukkuri.intent.Conductor;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.ExecutorGate.Step;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.life.AgitationLife;
import io.github.longshou.mcyukkuri.life.EscapeWater;
import io.github.longshou.mcyukkuri.life.NeedDesire;
import io.github.longshou.mcyukkuri.social.YukkuriPersonality.Trait;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.mind.MindLife;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.motor.action.Pin;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.pet.PetAftermath;
import io.github.longshou.mcyukkuri.pet.PetCommandGoal;
import io.github.longshou.mcyukkuri.pet.TidyGoal;
import io.github.longshou.mcyukkuri.pet.PetLife;
import io.github.longshou.mcyukkuri.pet.PetSweetTease;
import io.github.longshou.mcyukkuri.pet.social.BadgeArcGoal;
import io.github.longshou.mcyukkuri.predator.PredatorLife;
import io.github.longshou.mcyukkuri.predator.PredatorPlayMove;
import io.github.longshou.mcyukkuri.settlement.ForageGoal;
import io.github.longshou.mcyukkuri.settlement.DenSeal;
import io.github.longshou.mcyukkuri.social.BondLevels;
import io.github.longshou.mcyukkuri.social.Kindness;
import io.github.longshou.mcyukkuri.social.PersonGoal;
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
    /** One vanilla priority for every voluntary executor: below fixed reflex/control (0-2), above idle wandering/looks (9-11). */
    static final int VOLUNTARY_PRIORITY = 3;

    private Goal idleWalk, idleLook, playerLook, randomLook;
    private final YukkuriEntity owner;
    private final GoalSelector goalSelector;
    private PresentationGoals presentationGoals;
    private java.util.List<DomainHooks.Inputs> inputs;

    void updateInputs() {
        for (var source : inputs) source.updateInputs();
        if (leaveHost != null) leaveHost.tickClock();
    }
    private RoamingGoal roaming;
    private WildLookAroundGoal wildLook;
    private Kindness kindness;
    private ForageGoal forage;
    private io.github.longshou.mcyukkuri.settlement.EgressGoal egress;
    private HomeTerritoryGoal homeTerritory;
    private HomeClaimGoal homeClaim;
    private TemptGoal tempt;
    private FoodNoticeGoal foodNotice;
    private HookRescueGoal hookRescue;
    private io.github.longshou.mcyukkuri.family.ColdRescueGoal coldRescue;
    private LeaveHostGoal leaveHost;
    RoamingGoal roaming() { return roaming; }
    WildLookAroundGoal wildLook() { return wildLook; }
    Kindness kindness() { return kindness; }
    ForageGoal forage() { return forage; }
    io.github.longshou.mcyukkuri.settlement.EgressGoal egress() { return egress; }
    io.github.longshou.mcyukkuri.family.ColdRescueGoal coldRescue() { return coldRescue; }
    HomeTerritoryGoal homeTerritory() { return homeTerritory; }
    HomeClaimGoal homeClaim() { return homeClaim; }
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
        executor(leaveHost = new LeaveHostGoal(owner));
        goalSelector.addGoal(0, new HotFloorGoal());
        goalSelector.addGoal(0, new HouseExitGoal());
        goalSelector.addGoal(0, new OperationGoal());
        owner.createGrief();
        goalSelector.addGoal(1, presentationGoals.bind(PresentationGoals.PROTECTION, owner.grief().goal()));
        goalSelector.addGoal(1, new FleeGoal());
        owner.createMyon();
        goalSelector.addGoal(1, owner.myon().goal());
        executor(owner.myon().stickGoal());
        goalSelector.addGoal(1, presentationGoals.bind(PresentationGoals.MIND, new MindLife.FrenzyGoal(owner)));
        owner.createSanction();
        executor(presentationGoals.bind(PresentationGoals.SANCTION, owner.sanction().goal()));
        owner.createHeadwear();
        executor(presentationGoals.bind(PresentationGoals.HEADWEAR, owner.headwear().goal()));
        executor(owner.headwear().contemptGoal());
        executor(owner.headwear().scornedGoal());
        // A soiled coat licked clean, its own or a companion's.
        executor(new io.github.longshou.mcyukkuri.social.Grooming(owner));
        goalSelector.addGoal(2, owner.headwear().regripGoal());
        // Fetching its own lost hat is a strong ordinary want driven by attachment, pride and hunger.
        executor(presentationGoals.bind(PresentationGoals.SOCIAL, new AccessoryGoal()));
        var hookRescue = this.hookRescue = new HookRescueGoal(owner);
        executor(hookRescue);
        var coldRescue = this.coldRescue = new io.github.longshou.mcyukkuri.family.ColdRescueGoal(owner);
        executor(coldRescue);
        executor(owner.kinProtection());
        // A parent pleading for its young in a hand, going to lick it when let go and huddling home with it.
        executor(presentationGoals.bind(PresentationGoals.KIN, owner.kinWitness()));
        // The person it has in mind: watched, kept off, looked for once out of sight.
        executor(presentationGoals.bind(PresentationGoals.PERSON, new PersonGoal(owner)));
        goalSelector.addGoal(1, presentationGoals.bind(PresentationGoals.THREAT, new ThreatReaction.ThreatGoal(owner, hookRescue)));
        executor(new LearnedFear.RetreatGoal(owner));
        executor(presentationGoals.bind(PresentationGoals.WEATHER, new WeatherReaction.WeatherGoal(owner)));
        goalSelector.addGoal(1, presentationGoals.bind(PresentationGoals.LIFE, new FatigueGoal()));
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
        executor(presentationGoals.bind(PresentationGoals.PREDATOR, new PredatorLife.PredatorExecutor(owner)));
        var development = new CareGoal(owner, owner::childhood);
        var swaddle = new CareGoal(owner, owner::leafSwaddle);
        var comfort = new CareGoal(owner, owner::woundComfort);
        executor(presentationGoals.bind(PresentationGoals.CHILDHOOD, development));
        executor(presentationGoals.bind(PresentationGoals.LEAF_SWADDLE, swaddle));
        executor(presentationGoals.bind(PresentationGoals.COMFORT_GIVER, comfort));
        executor(presentationGoals.bind(PresentationGoals.LIFE, new LifeExecutor()));
        executor(presentationGoals.bind(PresentationGoals.FOUND_SHELTER, new FoundShelterExecutor()));
        // Rule catches, confessions and penances compete as urgent Drive offers.
        executor(presentationGoals.bind(PresentationGoals.CONSCIENCE, new ConscienceGoal(owner)));
        executor(presentationGoals.bind(PresentationGoals.TRYST, new TrystGoal(owner)));
        // One executor driven by the course's current stage (peak holds/watches/gazes; easing sits idle-level so needs win).
        executor(presentationGoals.bind(PresentationGoals.EMOTION, new EmotionCourse.CourseGoal(owner)));
        executor(presentationGoals.bind(PresentationGoals.DEN_SEAL, new DenSeal.FamilyGoal(owner)));
        owner.createMoldExile();
        // An order or sentence addressed to this individual competes as urgent Drive work.
        executor(presentationGoals.bind(PresentationGoals.MOLD_EXILE, owner.moldExile()));
        owner.createDrivenOut();
        executor(presentationGoals.bind(PresentationGoals.DRIVEN_OUT, owner.drivenOut()));
        // A slave kept in the waste pit stays in it (settlement/PitSlave).
        executor(presentationGoals.bind(PresentationGoals.PIT_SLAVE, new PitSlaveGoal()));
        homeTerritory = new HomeTerritoryGoal(owner);
        executor(presentationGoals.bind(PresentationGoals.HOME_TERRITORY, homeTerritory));
        homeClaim = new HomeClaimGoal(owner);
        executor(presentationGoals.bind(PresentationGoals.HOME_CLAIM, homeClaim));
        // The owner's voice command (come, follow, stay, nest) competes through Drive.
        executor(new PetCommandGoal(owner));
        executor(presentationGoals.bind(PresentationGoals.TIDY, new TidyGoal(owner)));
        tempt = new TemptGoal(owner, 1.15, stack -> io.github.longshou.mcyukkuri.life.FoodTable.feedableTo(stack, owner), false) {
            private Player teaseOwner;
            private PetSweetTease.Mode teaseMode;
            private int teaseTicks;
            private Player watchedFood;
            private int watchedFoodTicks;
            private final GoTo.Travel teaseTravel = new GoTo.Travel();

            private io.github.longshou.mcyukkuri.life.FeedingResponse.Approach approachFor(Player p) {
                var contact = io.github.longshou.mcyukkuri.social.SocialDisposition.contact(owner, p);
                return io.github.longshou.mcyukkuri.life.FeedingResponse.approach(
                        owner.pet().owned(p), owner.life().nutrition() < io.github.longshou.mcyukkuri.life.HungerDrive.STARVING,
                        contact.closeness(), contact.wariness(), owner.life().personality().temperament());
            }

            @Override public boolean canUse() {
                // A free stray has its own wider, line-of-sight scan (FoodNoticeGoal); this one keeps pets, house bodies and the wild.
                if (owner.isPassenger() || owner.life().widensFoodNotice()
                        || !(owner.life().canEat() || owner.life().canTakeAnySweet()) || !super.canUse()) return false;
                boolean sweetHold = owner.life().holdsSweet(player);
                if (!owner.life().canEat() && !sweetHold) return false;
                if (!owner.life().seeksOfferedFood(player)) return false;
                if (!(LearnedFear.hungerOverrides(owner) || !LearnedFear.waryOf(owner, player)))
                    return false;
                if (approachFor(player) == io.github.longshou.mcyukkuri.life.FeedingResponse.Approach.SHY_BACK) return false;
                if (sweetHold && owner.pet().isPet() && owner.pet().owned(player)) return true;
                return !owner.social().takeFoodApproach(player);
            }
            @Override public boolean canContinueToUse() {
                // Vanilla's continuation calls canUse() again, including the same contact handoff.
                return !owner.isPassenger() && (owner.life().canEat() || owner.life().canTakeAnySweet()) && super.canContinueToUse();
            }
            @Override public void start() {
                super.start();
                teaseTravel.stop();
                teaseOwner = null;
                teaseMode = null;
                teaseTicks = 0;
                watchedFood = player;
                watchedFoodTicks = 0;
            }
            @Override public void tick() {
                if (player != null && owner.pet().isPet() && owner.pet().owned(player) && owner.life().holdsSweet(player)) {
                    if (teaseOwner != player || teaseMode == null) {
                        var p = owner.life().personality();
                        int waitGrade = owner.skills().grade(Ability.WAIT);
                        teaseOwner = player;
                        teaseMode = PetSweetTease.assess(new PetSweetTease.Subject(
                                waitGrade, p.selfControl(), owner.pet().obedience(), p.boldness(),
                                owner.life().pickiness(), owner.getUUID().getLeastSignificantBits()));
                        teaseTicks = 0;
                        teaseTravel.stop();
                        GameplayLog.event(owner, "tease", "mode={} owner={} wait_grade={} self_control={} obedience={} pickiness={}",
                                teaseMode.id(), player.getUUID(), waitGrade, p.selfControl(), owner.pet().obedience(), owner.life().pickiness());
                    }
                    teaseTicks++;
                    if (teaseMode == PetSweetTease.Mode.WAIT) {
                        teaseTravel.stop();
                        super.tick();
                        if (owner.distanceToSqr(player) <= 3.5 * 3.5) owner.getNavigation().stop();
                        if (teaseTicks == 1 || teaseTicks % 40 == 0) owner.showAmbient("drool", "", 36);
                    } else {
                        double distSqr = owner.distanceToSqr(player);
                        if (distSqr > 1.5 * 1.5 && distSqr < 6.25) {
                            owner.getLookControl().setLookAt(player, owner.getMaxHeadYRot() + 20, owner.getMaxHeadXRot());
                            Player target = player;
                            if (teaseTravel.admits(owner, target.position())) {
                                teaseTravel.tick("tease_lunge", owner, target.position(), 1.15,
                                        () -> owner.distanceToSqr(target) <= 1.5 * 1.5 || owner.distanceToSqr(target) >= 6.25);
                            }
                        } else {
                            teaseTravel.stop();
                            super.tick();
                        }
                        if (teaseTicks == 1 || teaseTicks % 36 == 0) owner.showAmbient("open_drool", "", 34);
                        // The eager pet's own hop: the less self-control it has, the more often it springs; the height is its body's.
                        if (teaseTicks >= 8 && owner.distanceToSqr(player) <= 4.0 * 4.0
                                && owner.getRandom().nextInt(100) < (100 - owner.life().personality().selfControl()) / 10)
                            if (Motor.hopInPlace(owner, "tease_lunge"))
                                GameplayLog.event(owner, "tease", "hop owner={} self_control={}", player.getUUID(), owner.life().personality().selfControl());
                    }
                    return;
                }
                teaseTravel.stop();
                if (player != null) {
                    watchedFood = player;
                    if (owner.distanceToSqr(player) <= 16.0) watchedFoodTicks++;
                    if (approachFor(player) == io.github.longshou.mcyukkuri.life.FeedingResponse.Approach.CAUTIOUS
                            && owner.distanceToSqr(player) <= 2.4 * 2.4) {
                        owner.getNavigation().stop();
                        owner.getLookControl().setLookAt(player, 25, 25);
                        if (watchedFoodTicks == 1 || watchedFoodTicks % 40 == 0)
                            owner.showAmbient("confused_small", "", 36);
                        return;
                    }
                }
                super.tick();
            }
            @Override public void stop() {
                teaseTravel.stop();
                Player watched = teaseOwner;
                PetSweetTease.Mode mode = teaseMode;
                int held = teaseTicks;
                Player pulled = watchedFood;
                int pulledTicks = watchedFoodTicks;
                teaseOwner = null;
                teaseMode = null;
                teaseTicks = 0;
                watchedFood = null;
                watchedFoodTicks = 0;
                super.stop();
                if (watched != null && mode == PetSweetTease.Mode.LUNGE && held >= PetSweetTease.TEASE_TICKS
                        && watched.isAlive() && !owner.life().holdsSweet(watched)
                        && !owner.life().hasMouthFood() && owner.life().mealTicks() == 0
                        && owner.isAlive() && !owner.life().isSleeping() && !owner.isPanicking()
                        && Senses.sees(owner, watched)) {
                    if (owner.mind().feeling().petAftermath(PetAftermath.Kind.TEASE_MISS, owner.blockPosition())) {
                        GameplayLog.event(owner, "tease", "miss course=GRIEF owner={} ticks={}", watched.getUUID(), held);
                    }
                } else if (pulled != null && mode == null && pulledTicks >= 20
                        && pulled.isAlive() && !owner.life().holdsFoodFor(pulled)
                        && !owner.life().hasMouthFood() && owner.life().mealTicks() == 0
                        && owner.isAlive() && !owner.life().isSleeping() && !owner.isPanicking()
                        && Senses.sees(owner, pulled)) {
                    var t = owner.life().personality().temperament();
                    String face = t.selfish() >= 0.55 ? "hmph" : t.timid() >= 0.55 ? "teary" : "confused_small";
                    owner.showAmbient(face, "", 40);
                    GameplayLog.event(owner, "tease", "food_withdrawn player={} ticks={} face={}", pulled.getUUID(), pulledTicks, face);
                }
            }
        };
        executor(presentationGoals.bind(PresentationGoals.TEMPT, new TemptExecutor()));
        foodNotice = new FoodNoticeGoal(owner);
        executor(presentationGoals.bind(PresentationGoals.TEMPT, foodNotice));
        executor(presentationGoals.bind(PresentationGoals.TEMPT, new KotatsuStewGoal(owner)));
        executor(presentationGoals.bind(PresentationGoals.TEMPT, new KotatsuHostGoal(owner)));
        executor(presentationGoals.bind(PresentationGoals.FAMILY, new FamilyExecutor()));
        executor(new AgitationLife.BehaviorGoal(owner));
        goalSelector.addGoal(1, new AgitationLife.HeldGoal(owner));
        executor(presentationGoals.bind(PresentationGoals.HOUSE, new HouseGoal()));
        owner.createForageTrip();
        executor(presentationGoals.bind(PresentationGoals.FORAGE_TRIP, owner.forageTrip()));
        forage = new ForageGoal(owner);
        executor(presentationGoals.bind(PresentationGoals.FORAGE, forage));
        egress = new io.github.longshou.mcyukkuri.settlement.EgressGoal(owner);
        executor(egress);
        owner.createTreasure();
        executor(presentationGoals.bind(PresentationGoals.TREASURE, owner.treasure()));
        owner.createCannibalism();
        executor(presentationGoals.bind(PresentationGoals.CANNIBALISM, owner.cannibalism()));
        owner.createOffering();
        executor(presentationGoals.bind(PresentationGoals.SELF_OFFERING, owner.offering()));
        owner.createIndependence();
        // A reply and departure compete as Drive offers; the parent's reply yields to claimed duties and emergencies.
        executor(presentationGoals.bind(PresentationGoals.INDEPENDENCE, owner.independence().seeOffGoal()));
        executor(presentationGoals.bind(PresentationGoals.HABITAT, new HabitatGoal()));
        executor(presentationGoals.bind(PresentationGoals.INDEPENDENCE, owner.independence()));
        executor(presentationGoals.bind(PresentationGoals.DUTIES, new SettlementDutyGoal()));
        executor(presentationGoals.bind(PresentationGoals.SETTLEMENT, new SettlementGoal()));
        executor(presentationGoals.bind(PresentationGoals.WILD_EVENT, new BadgeArcGoal(owner)));
        executor(presentationGoals.bind(PresentationGoals.WILD_EVENT, new WildEventGoal(owner)));
        kindness = new Kindness(owner);
        executor(new KindnessGoal());
        executor(owner.outing());
        executor(owner.lead());
        executor(presentationGoals.bind(PresentationGoals.PLAY, new PlaygroundGoal()));
        executor(presentationGoals.bind(PresentationGoals.DAILY, new DailyGoal()));
        executor(presentationGoals.bind(PresentationGoals.SOCIAL, new PeerGoal()));
        executor(presentationGoals.bind(PresentationGoals.SOCIAL, new SocialGoal()));
        executor(new io.github.longshou.mcyukkuri.mind.LonelinessSeekGoal(owner));
        executor(presentationGoals.bind(PresentationGoals.GROUP, new GroupGoal()));
        executor(presentationGoals.bind(PresentationGoals.KEEPSAKE, new KeepsakeGoal()));
        owner.createWintering();
        executor(presentationGoals.bind(PresentationGoals.WINTERING, new WinteringGoal()));
        executor(new PetLife.VigilGoal(owner));
        executor(new PetLife.StepAwayGoal(owner));
        executor(new PetLife.SeekOwnerGoal(owner));
        roaming = new RoamingGoal(owner);
        var destination = new DestinationGoal();
        presentationGoals.bind(PresentationGoals.ROAMING, destination, roaming);
        executor(destination);
        // Plain incidental looks and an undirected stroll stay below all chosen work.
        wildLook = new WildLookAroundGoal(owner);
        goalSelector.addGoal(9, idleLook = presentationGoals.bind(PresentationGoals.WILD_LOOK_AROUND, idleGoal(wildLook, true), wildLook));
        goalSelector.addGoal(9, idleWalk = presentationGoals.bind(PresentationGoals.ROAMING, idleGoal(roaming, false), roaming));
        goalSelector.addGoal(10, playerLook = idleGoal(new LookAtPlayerGoal(owner, Player.class, 6.0F), true));
        goalSelector.addGoal(11, randomLook = idleGoal(new RandomLookAroundGoal(owner), true));
    }

    /** Register every voluntary executor at the one shared priority below fixed reflex/control and above idle wandering/looks. */
    private void executor(DriveGoal goal) {
        goalSelector.addGoal(VOLUNTARY_PRIORITY, goal);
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
            return !owner.pet().care().walk().towed() && basicFree(committed());
        }
    }

    /** Idle wandering and incidental looks stay plain low-priority goals that yield while towed, under a claimed duty, or (for look goals) holding an addressee or active goal look. */
    private Goal idleGoal(Goal delegate, boolean lookGoal) {
        boolean walks = delegate.getFlags().contains(Goal.Flag.MOVE);
        return new Goal() {
            { setFlags(delegate.getFlags()); }
            private void runIdle(Runnable action) {
                if (lookGoal && owner.getLookControl() instanceof YukkuriLookControl look) look.runAsIdle(action);
                else action.run();
            }
            @Override public boolean canUse() {
                return !(walks && owner.pet().care().walk().towed())
                        && !(lookGoal && (owner.holdingAddressLook() || owner.activeGoalLook()))
                        && basicFree(false) && delegate.canUse();
            }
            @Override public boolean canContinueToUse() {
                return !(walks && owner.pet().care().walk().towed())
                        && !(lookGoal && (owner.holdingAddressLook() || owner.activeGoalLook()))
                        && delegate.canContinueToUse();
            }
            @Override public boolean isInterruptable() { return delegate.isInterruptable(); }
            @Override public boolean requiresUpdateEveryTick() { return delegate.requiresUpdateEveryTick(); }
            @Override public void start() { runIdle(delegate::start); }
            @Override public void tick() { runIdle(delegate::tick); }
            @Override public void stop() { delegate.stop(); }
            @Override public String toString() { return delegate.getClass().getSimpleName(); }
        };
    }

    private final class TemptExecutor extends LandExecutor {
        TemptExecutor() { super(Flag.MOVE, Flag.LOOK); }
        private Player nearbyHolder() {
            Player best = null;
            double bestDist = 100.0;
            for (var p : owner.level().players()) {
                if (!p.isAlive() || p.isSpectator()) continue;
                double d = owner.distanceToSqr(p);
                if (d > bestDist) continue;
                if (!owner.life().holdsFoodFor(p)) continue;
                boolean sweetHold = owner.life().holdsSweet(p);
                if (!owner.life().canEat() && !sweetHold) continue;
                if (!owner.life().seeksOfferedFood(p)) continue;
                if (!(LearnedFear.hungerOverrides(owner) || !LearnedFear.waryOf(owner, p)))
                    continue;
                best = p;
                bestDist = d;
            }
            return best;
        }
        @Override protected boolean eligible() {
            return super.eligible() && !owner.isPassenger() && !owner.life().widensFoodNotice()
                    && (owner.life().canEat() || owner.life().canTakeAnySweet())
                    && (tempt.isRunning() || nearbyHolder() != null);
        }
        @Override protected List<Desire> wants() {
            Player p = nearbyHolder();
            if (p == null && !tempt.isRunning()) return List.of();
            boolean sweetHold = p != null && owner.life().holdsSweet(p);
            double want = sweetHold
                    ? NeedDesire.sweetTempt(owner.life().personality().temperament().patient(), owner.life().pickiness())
                    : Math.max(40, NeedDesire.meal(owner.life().nutrition()));
            return List.of(Desire.offer("life", "tempt", null, want, 0, Tier.ORDINARY,
                    () -> List.of(owner.blockPosition(), p == null ? "" : p.getUUID(), (int) (owner.life().nutrition() / 10)),
                    () -> sweetHold ? "sweet_hold" : "tempt"));
        }
        @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
            if (!tempt.canUse()) return false;
            tempt.start();
            return true;
        }
        @Override public boolean stillValid() { return tempt.canContinueToUse(); }
        @Override public Step advance() {
            tempt.tick();
            return tempt.canContinueToUse() ? Step.RUNNING : Step.DONE;
        }
        @Override public void end(String reason) { tempt.stop(); }
        @Override public String toString() { return "TemptGoal"; }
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
                && !owner.waterDistress().active() && !owner.family().laboring() && !owner.family().birthDuty() && !owner.family().awaitingLanding()
                && !owner.grief().protecting() && !owner.cannibalism().guarding() && !owner.cannibalism().wouldGuard() && !owner.shellRetracts() && !owner.isPassenger()
                && !owner.family().carry().shelteredFrom(owner.status().reactions().threat().evidence()); }
        @Override public void start() {
            var hurter = owner.getLastHurtByMob();
            var fix = hurter == null ? owner.status().reactions().threat().evidence() : owner.status().reactions().threat().contact(hurter);
            // A harmless peer puff (no blow, not a predator or hostile human) flees briefly without launching a bound carry flight through rain.
            if (fix != null && (hurter != null || fix.predator() || fix.human() && owner.danger().isHostile(fix.id())))
                owner.grief().protectOrFlee("panic", fix);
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
                    owner.speak("plea_spare_pinned");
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
        @Override public boolean canUse() { return owner.life().hotFloor().active() && !owner.isInWaterOrBubble() && !owner.coldStiff() && !owner.inert() && Pin.predatorHeld(owner) == null; }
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
        @Override public double progress() { return owner.life().progress(); }
        @Override public boolean stillValid() { return owner.life().valid(); }
        @Override public Commitment commitment() { return owner.life().commitment(); }
        @Override protected boolean interruptible() { return owner.life().interruptible(); }
        @Override public Step advance() { return owner.life().advance(); }
        @Override public void end(String reason) {
            owner.life().stopGoal();
            // Given up for a stronger want, which may be its own: only a task that failed or ended by itself waits before the next plan.
            if (reason.startsWith("drive_switch")) owner.life().replanNow();
        }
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
            return super.eligible() && !HomeClaim.holds(owner) && !owner.settlement().duties().pit().penned()
                    && (committed() || !owner.agitation().hunting());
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
        @Override public boolean refusesWhenDeclined() { return true; }
        @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) { return owner.settlement().duties().pit().begin(offer); }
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
                    && (committed() || !owner.agitation().hunting());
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
    private final class KeepsakeGoal extends DriveGoal {
        KeepsakeGoal() { super(owner); setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }
        @Override protected boolean eligible() {
            return !owner.agitation().hunting() && !owner.mind().feeling().subdued() && owner.keepsake().canOffer();
        }
        @Override protected List<Desire> wants() {
            if (!eligible()) return List.of();
            return List.of(Desire.offer("social", "keepsake", null, owner.keepsake().offerWant(), 0, Tier.ORDINARY,
                    () -> List.of(owner.blockPosition(), owner.keepsake().phaseName()), () -> "keepsake"));
        }
        @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) { return owner.keepsake().canUse(); }
        @Override public boolean stillValid() { return owner.keepsake().canContinue(); }
        @Override public boolean busy() { return owner.keepsake().committing() && !BehaviorContinuity.emergency(owner); }
        @Override protected boolean interruptible() {
            return BehaviorContinuity.emergency(owner) || owner.pet().conscience().catchPending()
                    || owner.pet().conscience().confessionUrgent() || !owner.keepsake().committing();
        }
        @Override public Step advance() { owner.keepsake().tickGoal(); return owner.keepsake().canContinue() ? Step.RUNNING : Step.DONE; }
        @Override public void end(String reason) { owner.keepsake().stop(); }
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
            return BehaviorContinuity.emergency(owner) || owner.groupInteraction().commitment() != Commitment.HARD
                    || owner.pet().conscience().catchPending() || owner.pet().conscience().confessionUrgent();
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
        @Override public boolean refusesWhenDeclined() { return true; }
        @Override public boolean stillValid() { return roaming.canContinueToUse(); }
        @Override public Step advance() { return roaming.advance(); }
        @Override public void end(String reason) { roaming.stop(); }
    }

    private final class AccessoryGoal extends DriveGoal {
        AccessoryGoal() { super(owner); setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }
        @Override protected boolean eligible() {
            return owner.social().retrievingAccessory() || owner.social().canOfferAccessory();
        }
        @Override protected List<Desire> wants() {
            if (!eligible()) return List.of();
            return List.of(Desire.offer("social", "accessory", null, owner.social().accessoryWant(), 0, Tier.ORDINARY,
                    () -> List.of(owner.blockPosition(), owner.life().hasAccessory()), () -> "own_accessory"));
        }
        @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) { return owner.social().startAccessory(); }
        @Override public boolean stillValid() { return owner.social().retrievingAccessory() && owner.social().canContinue(); }
        @Override protected boolean interruptible() { return BehaviorContinuity.emergency(owner); }
        @Override public Step advance() {
            owner.social().tickGoal();
            return owner.social().retrievingAccessory() && owner.social().canContinue() ? Step.RUNNING : Step.DONE;
        }
        @Override public void end(String reason) { owner.social().endFromGoal(); }
    }
    private final class SocialGoal extends LandExecutor {
        SocialGoal() { super(Flag.MOVE, Flag.LOOK); }
        @Override protected boolean eligible() {
            return super.eligible() && !owner.mind().feeling().subdued() && owner.social().canOfferHuman();
        }
        @Override protected List<Desire> wants() {
            if (!eligible()) return List.of();
            return List.of(Desire.offer("social", "human", null, owner.social().humanOfferWant(), 0, Tier.ORDINARY,
                    () -> List.of(owner.blockPosition(), owner.social().humanContact()), () -> "social"));
        }
        @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) { return owner.social().canUse(); }
        @Override public boolean stillValid() { return owner.social().canContinue(); }
        @Override protected boolean interruptible() {
            return BehaviorContinuity.emergency(owner) || owner.social().humanContact() || !owner.social().active()
                    || owner.family().canAnswerDenial() || owner.pet().conscience().broodResponseUrgent();
        }
        @Override public Step advance() {
            owner.social().tickGoal();
            return owner.social().canContinue() ? Step.RUNNING : Step.DONE;
        }
        @Override public void end(String reason) { owner.social().endFromGoal(); }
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
            return intent != null && intent.ownsBodyInWater() || owner.social().ownsBodyInWater()
                    || owner.motor().current() instanceof io.github.longshou.mcyukkuri.motor.action.WadeAcross;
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
     *  commits it. Only the stretches {@code FamilyLife.bound()} names are held (HARD) against an ordinary want; attendance and
     *  every other errand are offers (SOFT while running) that yield to a more pressing one, and an emergency breaks even the bound ones. */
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
        @Override public boolean refusesWhenDeclined() { return owner.family().takeFailed(); }
        @Override public double progress() { return owner.family().progress(); }
        @Override public boolean stillValid() { return owner.family().canContinue(); }
        // A child in the mouth or mid-lift (not one riding a migration) is an indivisible stretch: the chooser may not evict it for a higher-scoring want
        // the way it could a never-started one (the same guard CareGoal keeps for its own in-contact work). Not while a
        // set-down is due: ExecutorGate's isInterruptable short-circuits to false on busy() before it ever reads
        // interruptible(), which would otherwise block ParentCarry.setDownGoal() (priority 2, vanilla, outside the
        // chooser) from ever preempting to run the actual release -- the carry_home "children held" regression.
        @Override public boolean busy() {
            return owner.family().carryIndivisible() && !BehaviorContinuity.emergency(owner) && !owner.family().carry().setDownDue();
        }
        @Override protected boolean interruptible() { return BehaviorContinuity.emergency(owner) || !owner.family().bound(); }
        @Override public Commitment commitment() {
            return owner.family().bound() || owner.family().awaited() ? Commitment.HARD
                    : owner.family().active() && !owner.family().waitingChild() ? Commitment.SOFT : Commitment.NONE;
        }
        @Override public Step advance() {
            owner.family().tickGoal();
            if (owner.family().takeFailed()) return Step.FAILED;
            return owner.family().active() ? Step.RUNNING : Step.DONE;
        }
        @Override public void end(String reason) { owner.family().stopGoal(); }
    }
    /**
     * Both roles of a running birth: while the current beat casts this body, it runs the beat's intent for it with
     * its own IntentRunner and reports the end to the choreography; a role with nothing to run holds still and plays its beat.
     * A hurt newborn's comfort is an ordinary family offer, not a duty of this goal.
     */
    private final class BirthGoal extends Goal {
        private IntentRunner runner;
        private Conductor.Role runnerRole;
        BirthGoal() { setFlags(EnumSet.of(Flag.MOVE,Flag.LOOK)); }
        @Override public boolean canUse() { return owner.family().birthRole()!=null; }
        @Override public boolean requiresUpdateEveryTick() { return true; }
        @Override public void tick() {
            var role=owner.family().birthRole();
            if(role==null){ release("role_ended"); return; }
            var intent=role.choreography().intentFor(owner.getUUID());
            if(runner!=null&&runner.intent()!=intent) release("beat_changed");
            if(intent==null){ owner.family().holdBirthRole(role); return; }
            if(owner.life().mealTicks()>0)return;
            if(runner==null){ runner=new IntentRunner(owner,intent,"birth_"+role.role()); runnerRole=role; runner.start(); owner.family().birthIntentStarted(role,intent); }
            runner.tick();
            owner.family().watchBirth(role);
            if(runner.result()!=IntentRunner.Result.RUNNING){ role.choreography().report(owner.getUUID(),intent,runner.result()); runner=null; }
        }
        @Override public void stop() { release("birth_goal_stop"); }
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
