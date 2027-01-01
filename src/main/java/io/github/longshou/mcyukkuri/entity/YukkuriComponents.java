package io.github.longshou.mcyukkuri.entity;

import io.github.longshou.mcyukkuri.life.DutyClaim;
import io.github.longshou.mcyukkuri.cognition.Skills;
import io.github.longshou.mcyukkuri.life.EcologyRoutines;
import io.github.longshou.mcyukkuri.entity.component.ComponentKey;
import io.github.longshou.mcyukkuri.entity.component.ComponentSpec;
import io.github.longshou.mcyukkuri.entity.component.ComponentSpec.TickPhase;
import io.github.longshou.mcyukkuri.entity.component.ComponentSpec.Initialization;
import io.github.longshou.mcyukkuri.entity.component.ComponentGoal;
import io.github.longshou.mcyukkuri.entity.component.LoadContext;
import io.github.longshou.mcyukkuri.entity.component.Interrupt;
import io.github.longshou.mcyukkuri.entity.component.InterruptContext;
import io.github.longshou.mcyukkuri.entity.component.InterruptPhase;
import io.github.longshou.mcyukkuri.entity.component.SyncSlot;
import io.github.longshou.mcyukkuri.entity.presentation.PresentationGoals;
import io.github.longshou.mcyukkuri.subspecies.SubspeciesLife;
import io.github.longshou.mcyukkuri.life.YukkuriLife;
import io.github.longshou.mcyukkuri.life.YukkuriConfig;
import io.github.longshou.mcyukkuri.life.WaterDistress;
import io.github.longshou.mcyukkuri.perception.CompanionMemory;
import io.github.longshou.mcyukkuri.perception.DangerMemory;
import io.github.longshou.mcyukkuri.perception.Vigilance;
import io.github.longshou.mcyukkuri.perception.PersonAwareness;
import io.github.longshou.mcyukkuri.perception.FixtureBelief;
import io.github.longshou.mcyukkuri.pet.PetLife;
import io.github.longshou.mcyukkuri.social.YukkuriSocial;
import io.github.longshou.mcyukkuri.interaction.OperationLife;
import io.github.longshou.mcyukkuri.family.FamilyLife;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.family.ChildhoodLife;
import io.github.longshou.mcyukkuri.house.HouseLife;
import io.github.longshou.mcyukkuri.settlement.SettlementLife;
import io.github.longshou.mcyukkuri.settlement.HabitatLife;
import io.github.longshou.mcyukkuri.social.GroupInteractionGoal;
import io.github.longshou.mcyukkuri.social.KeepsakeLife;
import io.github.longshou.mcyukkuri.social.TreasureLife;
import io.github.longshou.mcyukkuri.explore.ExpeditionDrive;
import io.github.longshou.mcyukkuri.headwear.Headwear;
import io.github.longshou.mcyukkuri.social.Cannibalism;
import io.github.longshou.mcyukkuri.social.FarewellLife;
import io.github.longshou.mcyukkuri.social.OrphanLife;
import io.github.longshou.mcyukkuri.social.GriefLife;
import io.github.longshou.mcyukkuri.social.SelfOffering;
import io.github.longshou.mcyukkuri.play.PlayLife;
import io.github.longshou.mcyukkuri.social.DailyLife;
import io.github.longshou.mcyukkuri.social.WoundComfort;
import io.github.longshou.mcyukkuri.predator.PredatorLife;
import io.github.longshou.mcyukkuri.status.StatusLife;
import io.github.longshou.mcyukkuri.life.SpeciesLife;
import io.github.longshou.mcyukkuri.rare.MyonLife;
import io.github.longshou.mcyukkuri.life.AgitationLife;
import io.github.longshou.mcyukkuri.mind.MindLife;
import io.github.longshou.mcyukkuri.motor.BodyDriver;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.motor.BodyRoll;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy;
import io.github.longshou.mcyukkuri.family.IndependenceLife;
import io.github.longshou.mcyukkuri.body.BodyLife;
import io.github.longshou.mcyukkuri.body.Conditions;
import io.github.longshou.mcyukkuri.headwear.Sanction;
import io.github.longshou.mcyukkuri.settlement.ForageTrip;
import io.github.longshou.mcyukkuri.family.CareApproach;
import io.github.longshou.mcyukkuri.family.LeafSwaddle;
import io.github.longshou.mcyukkuri.rare.KotatsuLife;
import io.github.longshou.mcyukkuri.settlement.WinteringLife;
import io.github.longshou.mcyukkuri.subspecies.ShellRetraction;
import io.github.longshou.mcyukkuri.shop.ShopWindow;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import net.minecraft.world.entity.ai.goal.Goal;
import io.github.longshou.mcyukkuri.human.Custody;

/** The sole component catalogue. New components declare their factory, independent lifecycle
 * orders, optional goals and sync slots here; the entity needs no additional field or getter.
 * Existing constructors and unmigrated goals stay in place until E6. Getters below only adapt those instances.
 */
public final class YukkuriComponents {
    public static final int SAVE_VERSION = 1;
    public static final ComponentKey<MouthOccupancy> MOUTH = new ComponentKey<>("mouth", MouthOccupancy.class);
    public static final ComponentKey<SubspeciesLife> SUBSPECIES = new ComponentKey<>("subspecies", SubspeciesLife.class);
    public static final ComponentKey<YukkuriLife> LIFE = new ComponentKey<>("life", YukkuriLife.class);
    public static final ComponentKey<WaterDistress> WATER_DISTRESS = new ComponentKey<>("waterDistress", WaterDistress.class);
    public static final ComponentKey<PetLife> PET = new ComponentKey<>("pet", PetLife.class);
    public static final ComponentKey<YukkuriSocial> SOCIAL = new ComponentKey<>("social", YukkuriSocial.class);
    public static final ComponentKey<OperationLife> OPERATIONS = new ComponentKey<>("operations", OperationLife.class);
    public static final ComponentKey<FamilyLife> FAMILY = new ComponentKey<>("family", FamilyLife.class);
    public static final ComponentKey<ChildhoodLife> CHILDHOOD = new ComponentKey<>("childhood", ChildhoodLife.class);
    public static final ComponentKey<HouseLife> HOUSE = new ComponentKey<>("house", HouseLife.class);
    public static final ComponentKey<SettlementLife> SETTLEMENT = new ComponentKey<>("settlement", SettlementLife.class);
    public static final ComponentKey<HabitatLife> HABITAT = new ComponentKey<>("habitat", HabitatLife.class);
    public static final ComponentKey<GroupInteractionGoal> GROUP_INTERACTION = new ComponentKey<>("groupInteraction", GroupInteractionGoal.class);
    public static final ComponentKey<TreasureLife> TREASURE = new ComponentKey<>("treasure", TreasureLife.class);
    public static final ComponentKey<ExpeditionDrive> EXPEDITION = new ComponentKey<>("expedition", ExpeditionDrive.class);
    public static final ComponentKey<KeepsakeLife> KEEPSAKE = new ComponentKey<>("keepsake", KeepsakeLife.class);
    public static final ComponentKey<Headwear> HEADWEAR = new ComponentKey<>("headwear", Headwear.class);
    public static final ComponentKey<Cannibalism> CANNIBALISM = new ComponentKey<>("cannibalism", Cannibalism.class);
    public static final ComponentKey<GriefLife> GRIEF = new ComponentKey<>("grief", GriefLife.class);
    public static final ComponentKey<FarewellLife> FAREWELL = new ComponentKey<>("farewell", FarewellLife.class);
    public static final ComponentKey<OrphanLife> ORPHAN = new ComponentKey<>("orphan", OrphanLife.class);
    public static final ComponentKey<SelfOffering> OFFERING = new ComponentKey<>("offering", SelfOffering.class);
    public static final ComponentKey<PlayLife> PLAY_LIFE = new ComponentKey<>("playLife", PlayLife.class);
    public static final ComponentKey<DailyLife> DAILY_LIFE = new ComponentKey<>("dailyLife", DailyLife.class);
    public static final ComponentKey<WoundComfort> WOUND_COMFORT = new ComponentKey<>("woundComfort", WoundComfort.class);
    public static final ComponentKey<FixtureBelief> FIXTURE_BELIEF = new ComponentKey<>("fixtureBelief", FixtureBelief.class);
    public static final ComponentKey<CompanionMemory> COMPANION_MEMORY = new ComponentKey<>("companionMemory", CompanionMemory.class);
    public static final ComponentKey<DangerMemory> DANGER = new ComponentKey<>("danger", DangerMemory.class);
    public static final ComponentKey<Vigilance> VIGILANCE = new ComponentKey<>("vigilance", Vigilance.class);
    public static final ComponentKey<PersonAwareness> PERSON = new ComponentKey<>("person", PersonAwareness.class);
    public static final ComponentKey<PredatorLife> PREDATOR = new ComponentKey<>("predator", PredatorLife.class);
    public static final ComponentKey<StatusLife> STATUS = new ComponentKey<>("status", StatusLife.class);
    public static final ComponentKey<SpeciesLife> SPECIES = new ComponentKey<>("species", SpeciesLife.class);
    public static final ComponentKey<MyonLife> MYON = new ComponentKey<>("myon", MyonLife.class);
    public static final ComponentKey<AgitationLife> AGITATION = new ComponentKey<>("agitation", AgitationLife.class);
    public static final ComponentKey<MindLife> MIND = new ComponentKey<>("mind", MindLife.class);
    public static final ComponentKey<IndependenceLife> INDEPENDENCE = new ComponentKey<>("independence", IndependenceLife.class);
    public static final ComponentKey<BodyLife> BODY = new ComponentKey<>("body", BodyLife.class);
    public static final ComponentKey<Conditions> CONDITIONS = new ComponentKey<>("conditions", Conditions.class);
    public static final ComponentKey<Sanction> SANCTION = new ComponentKey<>("sanction", Sanction.class);
    public static final ComponentKey<ForageTrip> FORAGE_TRIP = new ComponentKey<>("forageTrip", ForageTrip.class);
    public static final ComponentKey<CareApproach> CARE_APPROACH = new ComponentKey<>("careApproach", CareApproach.class);
    public static final ComponentKey<WinteringLife> WINTERING = new ComponentKey<>("wintering", WinteringLife.class);
    /** The one action driver of a body; never saved, interrupts stop the running action. */
    public static final ComponentKey<BodyDriver> MOTOR = new ComponentKey<>("motor", BodyDriver.class);
    /** Shared axis-aligned body roll and knock-tumble dynamics (player rolling and predator swat tumbles). */
    public static final ComponentKey<BodyRoll> BODY_ROLL = new ComponentKey<>("bodyRoll", BodyRoll.class);
    public static final ComponentKey<ShellRetraction> SHELL_RETRACTION = new ComponentKey<>("shellRetraction", ShellRetraction.class);
    public static final ComponentKey<KotatsuLife> KOTATSU = new ComponentKey<>("kotatsu", KotatsuLife.class);
    public static final ComponentKey<LeafSwaddle> LEAF_SWADDLE = new ComponentKey<>("leafSwaddle", LeafSwaddle.class);
    public static final ComponentKey<ShopWindow> SHOP_WINDOW = new ComponentKey<>("shopWindow", ShopWindow.class);
    public static final ComponentKey<DutyClaim> DUTY = new ComponentKey<>("duty", DutyClaim.class);
    public static final ComponentKey<Skills> SKILLS = new ComponentKey<>("skills", Skills.class);
    /** The body's one chooser: the add-ons' offers compete in it, their executor Goals run the winner; never saved. */
    public static final ComponentKey<Drive> DRIVE = new ComponentKey<>("drive", Drive.class);
    private static final ComponentKey<YukkuriEntity> HOOKS = new ComponentKey<>("entityHooks", YukkuriEntity.class);

    // Numeric orders follow the lifecycle baseline, with gaps for explicit insertions.
    // Wintering is saved/loaded by Life; the subspecies has one owner and is not persisted twice.
    // Cannibalism cooldown and Sanction respite already have their own persistence owners.
    private static final List<ComponentSpec<?>> SPECS = List.of(
        ComponentSpec.ready(MOUTH, MouthOccupancy::new)
                .save(5, (c, tag) -> tag.put("YukkuriMouth", c.save()))
                .load(5, (c, ctx) -> c.load(ctx.root()))
                .interrupt(Interrupt.FRIGHT, InterruptPhase.MAIN, 95, (c, ctx) -> c.interruptWork("fright"))
                .interrupt(Interrupt.HURT, InterruptPhase.AFTER_ATTACK_NOTIFICATIONS, 95, (c, ctx) -> c.interruptWork("hurt"))
                .interrupt(Interrupt.COMMAND, InterruptPhase.MAIN, 95, (c, ctx) -> c.interruptWork("command"))
                .interrupt(Interrupt.DEATH, InterruptPhase.DEATH_ONCE, 65, (c, ctx) -> c.releaseAtDeath())
                .interrupt(Interrupt.BURNING, InterruptPhase.MAIN, 95, (c, ctx) -> c.interruptWork("burning")).build(),
        ComponentSpec.ready(SUBSPECIES, YukkuriEntity::subspecies)
                .tick(10, SubspeciesLife::tick)
                .save(40, (c, tag) -> tag.put("YukkuriSubspecies", c.save()))
                .load(10, (c, ctx) -> c.load(ctx.root().getCompound("YukkuriSubspecies"))).build(),
        ComponentSpec.ready(LIFE, YukkuriEntity::life)
                .tick(30, YukkuriLife::tick)
                .save(10, (c, tag) -> tag.put("YukkuriLife", c.save()))
                .load(20, (c, ctx) -> c.load(ctx.root().getCompound("YukkuriLife")))
                .interrupt(Interrupt.FRIGHT, InterruptPhase.MAIN, 80, (c, ctx) -> c.interrupt())
                .interrupt(Interrupt.COMMAND, InterruptPhase.MAIN, 80, (c, ctx) -> c.interrupt())
                .interrupt(Interrupt.HURT, InterruptPhase.AFTER_ATTACK_NOTIFICATIONS, 20, (c, ctx) -> c.interrupt())
                .interrupt(Interrupt.BURNING, InterruptPhase.MAIN, 20, (c, ctx) -> c.interrupt())
                .interrupt(Interrupt.PET_LOCK, InterruptPhase.MAIN, 10, (c, ctx) -> c.interrupt())
                .interrupt(Interrupt.DEATH, InterruptPhase.DEATH_FINISH, 10, (c, ctx) -> c.interrupt())
                .interrupt(Interrupt.DEATH, InterruptPhase.DEATH_FINISH, 30, (c, ctx) -> c.releaseHome()).build(),
        ComponentSpec.ready(WATER_DISTRESS, YukkuriEntity::waterDistress)
                .tick(40, WaterDistress::tick)
                .save(20, (c, tag) -> tag.put("WaterDistress", c.save()))
                .load(250, (c, ctx) -> c.load(ctx.root().getCompound("WaterDistress"))).build(),
        ComponentSpec.ready(PET, YukkuriEntity::pet)
                .tick(60, PetLife::tick)
                .save(50, (c, tag) -> tag.put("YukkuriPet", c.save()))
                .load(40, (c, ctx) -> c.load(ctx.root().getCompound("YukkuriPet")))
                .interrupt(Interrupt.DEATH, InterruptPhase.DEATH_PREPARE, 10, (c, ctx) -> c.care().died())
                .interrupt(Interrupt.DEATH, InterruptPhase.DEATH_ONCE, 15, (c, ctx) -> c.abandonBroodExchange()).build(),
        ComponentSpec.ready(SOCIAL, YukkuriEntity::social)
                .tick(70, YukkuriSocial::tick)
                .save(340, YukkuriSocial::save)
                .load(360, (c, ctx) -> c.load(ctx.root()))
                .interrupt(Interrupt.FRIGHT, InterruptPhase.MAIN, 70, (c, ctx) -> c.stop())
                .interrupt(Interrupt.COMMAND, InterruptPhase.MAIN, 90, (c, ctx) -> c.stop())
                .interrupt(Interrupt.HURT, InterruptPhase.AFTER_ATTACK_NOTIFICATIONS, 30, (c, ctx) -> c.stop())
                .interrupt(Interrupt.BURNING, InterruptPhase.MAIN, 30, (c, ctx) -> c.stop())
                .interrupt(Interrupt.PET_LOCK, InterruptPhase.MAIN, 20, (c, ctx) -> c.stop())
                .interrupt(Interrupt.DEATH, InterruptPhase.DEATH_FINISH, 20, (c, ctx) -> c.stop()).build(),
        ComponentSpec.ready(OPERATIONS, YukkuriEntity::operations)
                .tick(80, OperationLife::tick)
                .save(270, (c, tag) -> tag.put("YukkuriOperations", c.save()))
                .load(240, (c, ctx) -> c.load(ctx.root().getCompound("YukkuriOperations")))
                .interrupt(Interrupt.FRIGHT, InterruptPhase.MAIN, 20, (c, ctx) -> c.interrupt())
                .interrupt(Interrupt.COMMAND, InterruptPhase.MAIN, 30, (c, ctx) -> c.end())
                .interrupt(Interrupt.DEATH, InterruptPhase.DEATH_CLEANUP, 60, (c, ctx) -> c.died()).build(),
        ComponentSpec.ready(FAMILY, YukkuriEntity::family)
                .sync(ParentCarry.HOLDS)
                .tick(90, FamilyLife::tick)
                .save(150, (c, tag) -> tag.put("YukkuriFamily", c.save()))
                .load(170, (c, ctx) -> { if (ctx.root().contains("YukkuriFamily")) c.load(ctx.root().getCompound("YukkuriFamily")); })
                // The carry's ordinary put-downs (the carry's own interruptions go through the MOTOR bridge, Release.interrupted).
                .goal(2, EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK), (c, entity) -> c.carry().setDownGoal())
                // The threat flight with the young: one bound performance above every response and course (ParentCarry#flightGoal).
                .goal(0, EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK), (c, entity) -> c.carry().flightGoal(), PresentationGoals.CARRY_FLIGHT)
                .interrupt(Interrupt.HURT, InterruptPhase.BEFORE_INJURY, 15, (c, ctx) -> c.interruptCourtship())
                .interrupt(Interrupt.REMOVED, InterruptPhase.MAIN, 25, (c, ctx) -> c.interruptCourtship())
                .interrupt(Interrupt.DEATH, InterruptPhase.DEATH_ONCE, 20, (c, ctx) -> c.died(ctx.source())).build(),
        ComponentSpec.ready(CHILDHOOD, YukkuriEntity::childhood)
                .tick(100, ChildhoodLife::tick)
                .save(170, (c, tag) -> tag.put("YukkuriChildhood", c.save()))
                .load(180, (c, ctx) -> c.load(ctx.root().getCompound("YukkuriChildhood"))).build(),
        ComponentSpec.ready(SKILLS, Skills::new)
                .tick(25, Skills::cap)
                .save(175, (c, tag) -> tag.put("YukkuriSkills", c.save()))
                .load(185, (c, ctx) -> c.load(ctx.root().getCompound("YukkuriSkills"))).build(),
        ComponentSpec.ready(HOUSE, YukkuriEntity::house)
                .tick(110, EcologyRoutines::tick)
                .save(180, (c, tag) -> tag.put("YukkuriHouse", c.save()))
                .load(200, (c, ctx) -> { if (ctx.root().contains("YukkuriHouse")) c.load(ctx.root().getCompound("YukkuriHouse")); })
                .interrupt(Interrupt.DEATH, InterruptPhase.DEATH_ONCE, 30, (c, ctx) -> c.dropCarrying()).build(),
        ComponentSpec.ready(SETTLEMENT, YukkuriEntity::settlement)
                .tick(120, SettlementLife::tick)
                .save(280, (c, tag) -> tag.put("YukkuriSettlement", c.save()))
                .load(270, (c, ctx) -> c.load(ctx.root().getCompound("YukkuriSettlement")))
                .interrupt(Interrupt.DEATH, InterruptPhase.DEATH_ONCE, 60, (c, ctx) -> c.duties().dropCarrying()).build(),
        ComponentSpec.ready(HABITAT, YukkuriEntity::habitat)
                .tick(130, HabitatLife::tick)
                .save(290, (c, tag) -> tag.put("YukkuriHabitat", c.save()))
                .load(280, (c, ctx) -> c.load(ctx.root().getCompound("YukkuriHabitat")))
                .interrupt(Interrupt.HURT, InterruptPhase.AFTER_DANGER_STRIKE, 40, (c, ctx) -> c.interruptOnHurt())
                .interrupt(Interrupt.DEATH, InterruptPhase.DEATH_ONCE, 40, (c, ctx) -> c.dropCarrying()).build(),
        ComponentSpec.ready(GROUP_INTERACTION, YukkuriEntity::groupInteraction)
                .goal(1, EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK), (c, entity) -> c.defense(), PresentationGoals.SELF_DEFENSE)
                .tick(140, GroupInteractionGoal::clock)
                .save(120, (c, tag) -> tag.put("YukkuriGroupInteraction", c.save()))
                .load(120, (c, ctx) -> c.load(ctx.root().getCompound("YukkuriGroupInteraction")))
                .interrupt(Interrupt.FRIGHT, InterruptPhase.MAIN, 30, (c, ctx) -> c.interrupt())
                .interrupt(Interrupt.COMMAND, InterruptPhase.MAIN, 40, (c, ctx) -> c.interrupt())
                .interrupt(Interrupt.HURT, InterruptPhase.AFTER_STATUS_HURT, 10, (c, ctx) -> c.stop())
                .interrupt(Interrupt.PET_LOCK, InterruptPhase.MAIN, 30, (c, ctx) -> c.interrupt())
                .interrupt(Interrupt.DEATH, InterruptPhase.DEATH_CLEANUP, 10, (c, ctx) -> c.interrupt())
                .interrupt(Interrupt.REMOVED, InterruptPhase.MAIN, 55, (c, ctx) -> c.interrupt()).build(),
        ComponentSpec.ready(EXPEDITION, ExpeditionDrive::new)
                .tick(149, ExpeditionDrive::clock)
                .save(75, ExpeditionDrive::save)
                .load(65, (c, ctx) -> c.load(ctx.root()))
                .goal(YukkuriGoals.VOLUNTARY_PRIORITY, EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK), (drive, entity) -> drive, PresentationGoals.EXPEDITION)
                .build(),
        ComponentSpec.ready(TREASURE, YukkuriEntity::treasure)
                .tick(150, TreasureLife::clock)
                .save(80, (c, tag) -> tag.put("YukkuriTreasure", c.save()))
                .load(70, (c, ctx) -> c.load(ctx.root().getCompound("YukkuriTreasure")))
                .interrupt(Interrupt.DEATH, InterruptPhase.DEATH_PREPARE, 20, (c, ctx) -> c.dropAll()).build(),
        ComponentSpec.ready(KEEPSAKE, KeepsakeLife::new)
                .tick(155, KeepsakeLife::clock)
                .save(85, (c, tag) -> tag.put("YukkuriKeepsake", c.save()))
                .load(75, (c, ctx) -> c.load(ctx.root().getCompound("YukkuriKeepsake")))
                .interrupt(Interrupt.FRIGHT, InterruptPhase.MAIN, 65, (c, ctx) -> c.stop())
                .interrupt(Interrupt.HURT, InterruptPhase.AFTER_STATUS_HURT, 42, (c, ctx) -> c.stop())
                .interrupt(Interrupt.COMMAND, InterruptPhase.MAIN, 75, (c, ctx) -> c.stop())
                .interrupt(Interrupt.BURNING, InterruptPhase.MAIN, 35, (c, ctx) -> c.stop())
                .interrupt(Interrupt.PET_LOCK, InterruptPhase.MAIN, 42, (c, ctx) -> c.stop())
                .interrupt(Interrupt.DEATH, InterruptPhase.DEATH_CLEANUP, 42, (c, ctx) -> c.stop())
                .interrupt(Interrupt.REMOVED, InterruptPhase.MAIN, 42, (c, ctx) -> c.stop()).build(),
        ComponentSpec.ready(HEADWEAR, YukkuriEntity::headwear)
                .tick(160, Headwear::clock)
                .save(90, (c, tag) -> tag.put("YukkuriHeadwear", c.save()))
                .load(80, (c, ctx) -> c.load(ctx.root().getCompound("YukkuriHeadwear"))).build(),
        ComponentSpec.ready(CANNIBALISM, YukkuriEntity::cannibalism)
                .tick(170, Cannibalism::clock)
                .interrupt(Interrupt.REMOVED, InterruptPhase.MAIN, 20, (c, ctx) -> c.stop()).build(),
        ComponentSpec.ready(GRIEF, YukkuriEntity::grief)
                .tick(180, GriefLife::clock).build(),
        ComponentSpec.ready(FAREWELL, FarewellLife::new)
                .tick(181, FarewellLife::clock)
                .save(102, (c, tag) -> tag.put("YukkuriFarewell", c.save()))
                .load(92, (c, ctx) -> c.load(ctx.root().getCompound("YukkuriFarewell")))
                .goal(YukkuriGoals.VOLUNTARY_PRIORITY, EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK), (fw, entity) -> fw, PresentationGoals.FAREWELL)
                .interrupt(Interrupt.FRIGHT, InterruptPhase.MAIN, 58, (c, ctx) -> c.interrupt("fright"))
                .interrupt(Interrupt.HURT, InterruptPhase.AFTER_STATUS_HURT, 44, (c, ctx) -> c.interrupt("hurt"))
                .interrupt(Interrupt.COMMAND, InterruptPhase.MAIN, 68, (c, ctx) -> c.interrupt("command"))
                .interrupt(Interrupt.DEATH, InterruptPhase.DEATH_CLEANUP, 44, (c, ctx) -> c.interrupt("death"))
                .interrupt(Interrupt.REMOVED, InterruptPhase.MAIN, 44, (c, ctx) -> c.interrupt("removed")).build(),
        ComponentSpec.ready(ORPHAN, OrphanLife::new)
                .tick(182, OrphanLife::clock)
                .goal(YukkuriGoals.VOLUNTARY_PRIORITY, EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK), (o, entity) -> o, PresentationGoals.ORPHAN)
                .interrupt(Interrupt.FRIGHT, InterruptPhase.MAIN, 59, (c, ctx) -> c.interrupt("fright"))
                .interrupt(Interrupt.HURT, InterruptPhase.AFTER_STATUS_HURT, 45, (c, ctx) -> c.interrupt("hurt"))
                .interrupt(Interrupt.COMMAND, InterruptPhase.MAIN, 69, (c, ctx) -> c.interrupt("command"))
                .interrupt(Interrupt.DEATH, InterruptPhase.DEATH_CLEANUP, 45, (c, ctx) -> c.interrupt("death"))
                .interrupt(Interrupt.REMOVED, InterruptPhase.MAIN, 45, (c, ctx) -> c.interrupt("removed")).build(),
        ComponentSpec.ready(OFFERING, YukkuriEntity::offering)
                .tick(190, SelfOffering::clock)
                .save(100, (c, tag) -> tag.put("YukkuriOffering", c.save()))
                .load(90, (c, ctx) -> c.load(ctx.root().getCompound("YukkuriOffering"))).build(),
        ComponentSpec.ready(PLAY_LIFE, YukkuriEntity::playLife)
                .tick(200, PlayLife::clock)
                .save(140, (c, tag) -> tag.put("YukkuriPlay", c.save()))
                .load(140, (c, ctx) -> c.load(ctx.root().getCompound("YukkuriPlay")))
                .interrupt(Interrupt.FRIGHT, InterruptPhase.MAIN, 60, (c, ctx) -> c.stop())
                .interrupt(Interrupt.COMMAND, InterruptPhase.MAIN, 70, (c, ctx) -> c.stop())
                .interrupt(Interrupt.HURT, InterruptPhase.AFTER_STATUS_HURT, 40, (c, ctx) -> c.stop())
                .interrupt(Interrupt.PET_LOCK, InterruptPhase.MAIN, 40, (c, ctx) -> c.stop())
                .interrupt(Interrupt.DEATH, InterruptPhase.DEATH_CLEANUP, 40, (c, ctx) -> c.stop()).build(),
        ComponentSpec.ready(DAILY_LIFE, YukkuriEntity::dailyLife)
                .tick(210, DailyLife::clock)
                .save(60, (c, tag) -> tag.put("YukkuriDailyLife", c.save()))
                .load(50, (c, ctx) -> c.load(ctx.root().getCompound("YukkuriDailyLife")))
                .interrupt(Interrupt.FRIGHT, InterruptPhase.MAIN, 40, (c, ctx) -> c.stop())
                .interrupt(Interrupt.COMMAND, InterruptPhase.MAIN, 50, (c, ctx) -> c.stop())
                .interrupt(Interrupt.HURT, InterruptPhase.AFTER_STATUS_HURT, 20, (c, ctx) -> c.stop())
                .interrupt(Interrupt.PET_LOCK, InterruptPhase.MAIN, 50, (c, ctx) -> c.stop())
                .interrupt(Interrupt.REMOVED, InterruptPhase.MAIN, 40, (c, ctx) -> c.stop())
                .interrupt(Interrupt.DEATH, InterruptPhase.DEATH_CLEANUP, 20, (c, ctx) -> c.stop()).build(),
        ComponentSpec.ready(WOUND_COMFORT, YukkuriEntity::woundComfort)
                .tick(220, WoundComfort::clock)
                .save(110, (c, tag) -> tag.put("YukkuriWoundComfort", c.save()))
                .load(110, (c, ctx) -> c.load(ctx.root().getCompound("YukkuriWoundComfort")))
                .interrupt(Interrupt.FRIGHT, InterruptPhase.MAIN, 50, (c, ctx) -> c.stop())
                .interrupt(Interrupt.COMMAND, InterruptPhase.MAIN, 60, (c, ctx) -> c.stop())
                .interrupt(Interrupt.BURNING, InterruptPhase.MAIN, 40, (c, ctx) -> c.stop())
                .interrupt(Interrupt.PET_LOCK, InterruptPhase.MAIN, 52, (c, ctx) -> c.stop())
                .interrupt(Interrupt.REMOVED, InterruptPhase.MAIN, 41, (c, ctx) -> c.stop())
                .interrupt(Interrupt.HURT, InterruptPhase.AFTER_STATUS_HURT, 30, (c, ctx) -> c.stop())
                .interrupt(Interrupt.DEATH, InterruptPhase.DEATH_CLEANUP, 30, (c, ctx) -> c.stop()).build(),
        ComponentSpec.ready(FIXTURE_BELIEF, FixtureBelief::new).build(),
        ComponentSpec.ready(COMPANION_MEMORY, CompanionMemory::new)
                .save(151, CompanionMemory::save)
                .load(171, (c, ctx) -> c.load(ctx.root())).build(),
        ComponentSpec.ready(DANGER, DangerMemory::new)
                .save(152, DangerMemory::save)
                .load(172, (c, ctx) -> c.load(ctx.root())).build(),
        ComponentSpec.ready(VIGILANCE, Vigilance::new).build(),
        ComponentSpec.ready(PERSON, PersonAwareness::new)
                .save(153, PersonAwareness::save)
                .load(173, (c, ctx) -> c.load(ctx.root())).build(),
        ComponentSpec.ready(PREDATOR, YukkuriEntity::predator)
                .tick(230, EcologyRoutines::tick)
                .interrupt(Interrupt.HURT, InterruptPhase.AFTER_ATTACK_NOTIFICATIONS, 95, (c, ctx) -> c.interrupted())
                .interrupt(Interrupt.FRIGHT, InterruptPhase.MAIN, 95, (c, ctx) -> c.interrupted())
                .interrupt(Interrupt.COMMAND, InterruptPhase.MAIN, 95, (c, ctx) -> c.interrupted())
                .interrupt(Interrupt.BURNING, InterruptPhase.MAIN, 95, (c, ctx) -> c.interrupted())
                .interrupt(Interrupt.PET_LOCK, InterruptPhase.MAIN, 60, (c, ctx) -> c.stop())
                .interrupt(Interrupt.REMOVED, InterruptPhase.MAIN, 50, (c, ctx) -> c.stop())
                .interrupt(Interrupt.DEATH, InterruptPhase.DEATH_CLEANUP, 30, (c, ctx) -> c.releaseAtDeath()).build(),
        ComponentSpec.ready(STATUS, YukkuriEntity::status)
                .tick(260, StatusLife::tick)
                .sync(StatusLife.IDENTITY)
                .sync(StatusLife.OUTLOOK)
                .sync(StatusLife.MOOD)
                .interrupt(Interrupt.DEATH, InterruptPhase.DEATH_CLEANUP, 5, (c, ctx) -> c.died())
                .save(230, (c, tag) -> tag.put("YukkuriStatus", c.save()))
                .load(220, (c, ctx) -> c.load(ctx.root().getCompound("YukkuriStatus"))).build(),
        ComponentSpec.ready(SPECIES, YukkuriEntity::species)
                .tick(270, SpeciesLife::tick)
                .save(70, (c, tag) -> tag.put("YukkuriSpecies", c.save()))
                .load(60, (c, ctx) -> c.load(ctx.root().getCompound("YukkuriSpecies"))).build(),
        ComponentSpec.ready(MYON, YukkuriEntity::myon)
                .tick(280, MyonLife::tick)
                .save(250, (c, tag) -> tag.put("YukkuriMyon", c.save()))
                .load(100, (c, ctx) -> c.load(ctx.root().getCompound("YukkuriMyon")))
                .interrupt(Interrupt.DEATH, InterruptPhase.DEATH_PREPARE, 30, (c, ctx) -> c.died()).build(),
        ComponentSpec.ready(AGITATION, YukkuriEntity::agitation)
                .tick(310, AgitationLife::clock)
                .save(30, (c, tag) -> tag.put("YukkuriAgitation", c.save()))
                .load(310, (c, ctx) -> c.load(ctx.root().getCompound("YukkuriAgitation")))
                .interrupt(Interrupt.FRIGHT, InterruptPhase.MAIN, 10, (c, ctx) -> c.stop())
                .interrupt(Interrupt.COMMAND, InterruptPhase.MAIN, 20, (c, ctx) -> c.stop())
                .interrupt(Interrupt.HURT, InterruptPhase.BEFORE_INJURY, 10, (c, ctx) -> c.stop())
                .interrupt(Interrupt.REMOVED, InterruptPhase.MAIN, 24, (c, ctx) -> c.stop())
                .interrupt(Interrupt.DEATH, InterruptPhase.DEATH_PREPARE, 40, (c, ctx) -> c.stop()).build(),
        ComponentSpec.ready(MIND, YukkuriEntity::mind)
                .tick(330, MindLife::tick)
                .save(240, (c, tag) -> tag.put("YukkuriMind", c.save()))
                .load(230, (c, ctx) -> c.load(ctx.root().getCompound("YukkuriMind"), ctx.root().getCompound("YukkuriPet"))).build(),
        ComponentSpec.ready(INDEPENDENCE, YukkuriEntity::independence)
                .tick(340, IndependenceLife::clock)
                .save(300, (c, tag) -> tag.put("YukkuriIndependence", c.save()))
                .load(290, (c, ctx) -> c.load(ctx.root().getCompound("YukkuriIndependence")))
                .interrupt(Interrupt.FRIGHT, InterruptPhase.MAIN, 65, (c, ctx) -> c.interruptContact())
                .interrupt(Interrupt.COMMAND, InterruptPhase.MAIN, 80, (c, ctx) -> c.interruptContact())
                .interrupt(Interrupt.HURT, InterruptPhase.AFTER_STATUS_HURT, 50, (c, ctx) -> c.interruptContact())
                .interrupt(Interrupt.PET_LOCK, InterruptPhase.MAIN, 70, (c, ctx) -> c.interruptContact())
                .interrupt(Interrupt.REMOVED, InterruptPhase.MAIN, 45, (c, ctx) -> c.interruptContact())
                .interrupt(Interrupt.DEATH, InterruptPhase.DEATH_ONCE, 50, (c, ctx) -> c.abandon()).build(),
        ComponentSpec.ready(CONDITIONS, Conditions::new)
                .sync(Conditions.ACTIVE_MASK)
                .tick(355, Conditions::tick)
                .save(215, (c, tag) -> { CompoundTag saved = c.save(); if (!saved.isEmpty()) tag.put("YukkuriConditions", saved); })
                .load(205, (c, ctx) -> c.load(ctx.root().getCompound("YukkuriConditions"))).build(),
        ComponentSpec.ready(BODY, YukkuriEntity::body)
                .tick(360, BodyLife::tick)
                .save(220, (c, tag) -> tag.put("YukkuriBody", c.save()))
                .load(210, (c, ctx) -> { if (ctx.root().contains("YukkuriBody")) c.load(ctx.root().getCompound("YukkuriBody")); })
                .interrupt(Interrupt.DEATH, InterruptPhase.DEATH_ONCE, 70, (c, ctx) -> c.died(ctx.source(), ctx.stemDepletion(), ctx.sukkiriExhaustion(), ctx.stems(), ctx.noRemains())).build(),
        ComponentSpec.ready(SANCTION, YukkuriEntity::sanction)
                .interrupt(Interrupt.FRIGHT, InterruptPhase.MAIN, 55, (c, ctx) -> c.halt())
                .interrupt(Interrupt.PET_LOCK, InterruptPhase.MAIN, 55, (c, ctx) -> c.halt())
                .interrupt(Interrupt.DEATH, InterruptPhase.DEATH_ONCE, 55, (c, ctx) -> c.halt())
                .interrupt(Interrupt.REMOVED, InterruptPhase.MAIN, 10, (c, ctx) -> c.halt()).build(),
        ComponentSpec.ready(FORAGE_TRIP, YukkuriEntity::forageTrip)
                .save(330, ForageTrip::saveLoad)
                .load(350, (c, ctx) -> c.loadCarried(ctx.root()))
                .interrupt(Interrupt.HURT, InterruptPhase.AFTER_DANGER_STRIKE, 45, (c, ctx) -> c.abortOnDanger("hurt"))
                .interrupt(Interrupt.FRIGHT, InterruptPhase.MAIN, 96, (c, ctx) -> c.abortOnDanger("fright"))
                .interrupt(Interrupt.DEATH, InterruptPhase.DEATH_ONCE, 45, (c, ctx) -> c.abortOnDanger("death")).build(),
        ComponentSpec.ready(CARE_APPROACH, YukkuriEntity::careApproach)
                .goal(2, EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK), (care, entity) -> new Goal() {
                    { setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }
                    @Override public boolean canUse() { return care.waiting(); }
                    @Override public boolean canContinueToUse() { return care.waiting(); }
                    @Override public boolean requiresUpdateEveryTick() { return true; }
                    @Override public void tick() { care.tickReceiver(); }
                    @Override public void stop() { care.cancelIncoming(); }
                }, PresentationGoals.CARE_RECEIVER)
                .interrupt(Interrupt.REMOVED, InterruptPhase.MAIN, 30, (c, ctx) -> c.cancelIncoming())
                .interrupt(Interrupt.REMOVED, InterruptPhase.MAIN, 40, (c, ctx) -> c.cancel()).build(),
        ComponentSpec.ready(WINTERING, YukkuriEntity::wintering).build(),
        ComponentSpec.ready(DUTY, DutyClaim::new).tick(85, DutyClaim::tick).build(),
        ComponentSpec.ready(DRIVE, Drive::new)
                .interrupt(Interrupt.FRIGHT, InterruptPhase.MAIN, 8, (c, ctx) -> c.urgent())
                .interrupt(Interrupt.COMMAND, InterruptPhase.MAIN, 8, (c, ctx) -> c.urgent())
                .interrupt(Interrupt.BURNING, InterruptPhase.MAIN, 8, (c, ctx) -> c.urgent())
                .interrupt(Interrupt.HURT, InterruptPhase.AFTER_ATTACK_NOTIFICATIONS, 8, (c, ctx) -> c.urgent())
                .interrupt(Interrupt.DEATH, InterruptPhase.DEATH_PREPARE, 8, (c, ctx) -> c.clear())
                .interrupt(Interrupt.REMOVED, InterruptPhase.MAIN, 8, (c, ctx) -> c.clear()).build(),
        // Body driver: no passive tick, no save; the interrupts stop the
        // running action; display slots expose its snapshot and attachment through YukkuriView.
        ComponentSpec.ready(MOTOR, YukkuriEntity::motor)
                .sync(BodyDriver.MOTOR_ACTION)
                .sync(BodyDriver.ATTACH_KIND)
                .interrupt(Interrupt.FRIGHT, InterruptPhase.MAIN, 5, (c, ctx) -> c.interrupt("fright"))
                .interrupt(Interrupt.COMMAND, InterruptPhase.MAIN, 5, (c, ctx) -> c.interrupt("command"))
                .interrupt(Interrupt.PET_LOCK, InterruptPhase.MAIN, 5, (c, ctx) -> c.interrupt("pet_lock"))
                .interrupt(Interrupt.BURNING, InterruptPhase.MAIN, 5, (c, ctx) -> c.interrupt("burning"))
                .interrupt(Interrupt.HURT, InterruptPhase.AFTER_ATTACK_NOTIFICATIONS, 5, (c, ctx) -> c.hurt(ctx.source()))
                .interrupt(Interrupt.DEATH, InterruptPhase.DEATH_PREPARE, 5, (c, ctx) -> c.interrupt("death"))
                .build(),
        ComponentSpec.ready(BODY_ROLL, BodyRoll::new)
                .sync(BodyRoll.STATE)
                .tick(12, BodyRoll::tick)
                .interrupt(Interrupt.DEATH, InterruptPhase.DEATH_ONCE, 20, (c, ctx) -> c.stop("death"))
                .interrupt(Interrupt.REMOVED, InterruptPhase.MAIN, 20, (c, ctx) -> c.stop("removed"))
                .build(),
        ComponentSpec.ready(KOTATSU, KotatsuLife::new)
                .tick(346, KotatsuLife::tick)
                .save(321, (c, tag) -> tag.put("YukkuriKotatsu", c.save()))
                .load(341, (c, ctx) -> c.load(ctx.root().getCompound("YukkuriKotatsu")))
                .interrupt(Interrupt.DEATH, InterruptPhase.DEATH_ONCE, 25, (c, ctx) -> c.spill("death"))
                .build(),
        ComponentSpec.ready(LEAF_SWADDLE, LeafSwaddle::new)
                .tick(345, LeafSwaddle::tick)
                .save(320, (c, tag) -> tag.put("YukkuriLeafSwaddle", c.save()))
                .load(340, (c, ctx) -> c.load(ctx.root().getCompound("YukkuriLeafSwaddle")))
                .interrupt(Interrupt.FRIGHT, InterruptPhase.MAIN, 85, (c, ctx) -> c.stop("fright"))
                .interrupt(Interrupt.COMMAND, InterruptPhase.MAIN, 85, (c, ctx) -> c.stop("command"))
                .interrupt(Interrupt.HURT, InterruptPhase.AFTER_STATUS_HURT, 45, (c, ctx) -> c.stop("hurt"))
                .interrupt(Interrupt.PET_LOCK, InterruptPhase.MAIN, 45, (c, ctx) -> c.stop("pet_lock"))
                .interrupt(Interrupt.DEATH, InterruptPhase.DEATH_ONCE, 80, (c, ctx) -> c.died())
                .interrupt(Interrupt.REMOVED, InterruptPhase.MAIN, 45, (c, ctx) -> c.stop("removed")).build(),
        // Shop stock at its window (docs/FEATURES.md, 宠物店): competes in the body's Drive at the shared voluntary priority.
        ComponentSpec.ready(SHOP_WINDOW, ShopWindow::new)
                .tick(346, ShopWindow::clock)
                .goal(YukkuriGoals.VOLUNTARY_PRIORITY, EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK), (window, entity) -> window.createGoal(entity),
                        PresentationGoals.SHOP_WINDOW)
                .interrupt(Interrupt.FRIGHT, InterruptPhase.MAIN, 87, (c, ctx) -> c.stop())
                .interrupt(Interrupt.COMMAND, InterruptPhase.MAIN, 87, (c, ctx) -> c.stop())
                .interrupt(Interrupt.HURT, InterruptPhase.AFTER_STATUS_HURT, 47, (c, ctx) -> c.stop())
                .interrupt(Interrupt.PET_LOCK, InterruptPhase.MAIN, 47, (c, ctx) -> c.stop())
                .interrupt(Interrupt.DEATH, InterruptPhase.DEATH_CLEANUP, 85, (c, ctx) -> c.stop())
                .interrupt(Interrupt.REMOVED, InterruptPhase.MAIN, 47, (c, ctx) -> c.stop()).build(),
        ComponentSpec.ready(SHELL_RETRACTION, YukkuriEntity::shellRetraction)
                .interrupt(Interrupt.COMMAND, InterruptPhase.MAIN, 10, (c, ctx) -> c.reset()).build(),
        ComponentSpec.ready(HOOKS, e -> e)
                .tick(TickPhase.BEFORE_ALIVE_CHECK, 0, Custody::tick)
                .tick(50, YukkuriEntity::syncWaterDistress)
                .tick(240, YukkuriEntity::syncFamily)
                .tick(290, YukkuriEntity::syncKanroken)
                .tick(320, YukkuriEntity::syncAgitation)
                .tick(350, YukkuriEntity::syncCare)
                .tick(370, YukkuriEntity::syncBody)
                .tick(TickPhase.AFTER_ALIVE_CHECK, 400, YukkuriEntity::syncAppearance)
                .tick(TickPhase.AFTER_ALIVE_CHECK, 410, YukkuriEntity::tickFireAndShellCommand)
                .tick(TickPhase.AFTER_ALIVE_CHECK, 430, YukkuriEntity::tickShellRetraction)
                .save(155, YukkuriEntity::saveCower)
                .save(160, YukkuriEntity::saveDeathRecorded)
                .save(190, (e, tag) -> { if (debugViewsEnabled()) e.saveDebugGoals(tag); })
                .save(200, (e, tag) -> { if (debugViewsEnabled() && e.forageTrip() != null) tag.put("YukkuriForageView", e.forageTrip().debug()); })
                .save(210, (e, tag) -> { if (debugViewsEnabled()) tag.put("YukkuriHabitatView", e.habitat().debug()); })
                .save(260, (e, tag) -> { if (debugViewsEnabled()) e.saveStatusView(tag); })
                .save(310, (e, tag) -> { if (EcologyRoutines.predator(e)) tag.put("YukkuriPredator", e.predator().save()); })
                .load(30, (e, ctx) -> e.resetLoadedCommands())
                .load(150, (e, ctx) -> e.resetLoadedPresentation(ctx.root()))
                .load(190, (e, ctx) -> e.loadDeathRecorded(ctx.root()))
                .load(260, (e, ctx) -> e.syncWaterDistress())
                .load(300, (e, ctx) -> { if (EcologyRoutines.predator(e)) { e.predator().load(ctx.root().getCompound("YukkuriPredator")); e.setNoGravity(false); } })
                .load(320, (e, ctx) -> e.syncAgitation())
                .load(330, (e, ctx) -> e.syncHairLoss())
                .interrupt(Interrupt.HURT, InterruptPhase.AFTER_ATTACK_NOTIFICATIONS, 10, (c, ctx) -> c.clearRequestedActionOnHurt())
                .interrupt(Interrupt.BURNING, InterruptPhase.MAIN, 10, (c, ctx) -> c.clearRequestedAction())
                .interrupt(Interrupt.DEATH, InterruptPhase.DEATH_PREPARE, 50, (c, ctx) -> c.syncAgitation())
                .interrupt(Interrupt.DEATH, InterruptPhase.DEATH_CLEANUP, 50, (c, ctx) -> c.clearRequestedAction())
                .interrupt(Interrupt.DEATH, InterruptPhase.DEATH_FINISH, 40, (c, ctx) -> c.resetDeathPresentation())
                .interrupt(Interrupt.REMOVED, InterruptPhase.MAIN, 60, (c, ctx) -> c.cancelRemovedBrood()).build()
    );

    private static boolean debugViewsEnabled() {
        return YukkuriConfig.SPEC.isLoaded() && YukkuriConfig.DEBUG_ENTITY_SAVE_VIEWS.get();
    }

    private static final List<SyncSlot<?>> SYNC_SLOTS = SPECS.stream().flatMap(spec -> spec.syncSlots().stream()).toList();
    private static final int SLOT_COUNT = SPECS.stream().mapToInt(spec -> spec.key().slot()).max().orElse(-1) + 1;
    private static boolean schemaInstalled;
    static {
        var ids = new HashSet<String>();
        for (var spec : SPECS) {
            if (!ids.add(spec.key().id())) throw new IllegalStateException("Duplicate component ID: " + spec.key().id());
        }
        if (new HashSet<>(SYNC_SLOTS).size() != SYNC_SLOTS.size()) throw new IllegalStateException("Duplicate component sync slot");
    }

    /** Called exactly once, after YukkuriEntity has declared all legacy accessors. */
    static void installSyncSchema(SyncSlot.Allocator allocator) {
        if (schemaInstalled) throw new IllegalStateException("Component schema already installed");
        for (var slot : SYNC_SLOTS) slot.install(allocator);
        schemaInstalled = true;
    }

    static void defineSynchedData(SynchedEntityData.Builder builder) {
        for (var slot : SYNC_SLOTS) slot.define(builder);
    }

    private record InterruptCall(Interrupt reason, InterruptPhase phase, int order,
            Consumer<InterruptContext> action) {}
    private record TickCall(TickPhase phase, int order, Runnable action) {}
    private record OrderedCall<T>(int order, Consumer<T> action) {}
    private final YukkuriEntity owner;
    private final Object[] instances = new Object[SLOT_COUNT];
    private final List<TickCall> ticks = new ArrayList<>();
    private final List<OrderedCall<CompoundTag>> saves = new ArrayList<>();
    private final List<OrderedCall<LoadContext>> loads = new ArrayList<>();
    private final List<InterruptCall> interruptions = new ArrayList<>();
    private final List<Runnable> goalBindings = new ArrayList<>();
    private boolean goalsRegistered;
    private boolean ready;

    YukkuriComponents(YukkuriEntity owner) { this.owner = owner; }

    public <C> C get(ComponentKey<C> key) {
        int slot = key.slot();
        Object value = slot < instances.length ? instances[slot] : null;
        return key.type().cast(Objects.requireNonNull(value, "Component not initialized: " + key.id()));
    }

    void registerGoals(GoalSelector selector, PresentationGoals presentationGoals) {
        if (goalsRegistered) throw new IllegalStateException("Component goals already registered");
        goalsRegistered = true;
        for (var spec : SPECS) if (spec.initialization() == Initialization.EARLY) initialize(spec);
        for (var spec : SPECS) registerGoals(spec, selector, presentationGoals);
    }

    private <C> void registerGoals(ComponentSpec<C> spec, GoalSelector selector, PresentationGoals presentationGoals) {
        for (var goal : spec.goals()) {
            var bridge = new ComponentGoal(goal.flags());
            selector.addGoal(goal.priority(), bridge);
            goalBindings.add(() -> {
                C component = get(spec.key());
                var created = goal.factory().apply(component, owner);
                bridge.bind(created);
                if (created instanceof Drive.Executor executor) get(DRIVE).bind(List.of(executor));
                goal.presentation().ifPresent(source -> presentationGoals.bind(source.forComponent(component), bridge));
            });
        }
    }

    /** The participating executor Goals, bound to the body's drive once every READY instance exists. */
    void bindDriveExecutors(List<? extends Drive.Executor> executors) {
        goalBindings.add(() -> get(DRIVE).bind(executors));
    }

    void initializeReady() {
        if (ready || !goalsRegistered) throw new IllegalStateException("Invalid component initialization order");
        for (var spec : SPECS) if (spec.initialization() == Initialization.READY) initialize(spec);
        // Bind only after ALL instances exist, never from a parent-constructor method reference.
        goalBindings.forEach(Runnable::run);
        goalBindings.clear();
        ticks.sort(Comparator.comparing(TickCall::phase).thenComparingInt(TickCall::order));
        saves.sort(Comparator.comparingInt(call -> call.order()));
        loads.sort(Comparator.comparingInt(call -> call.order()));
        interruptions.sort(Comparator.comparing(InterruptCall::reason)
                .thenComparing(InterruptCall::phase).thenComparingInt(InterruptCall::order));
        ready = true;
    }

    private <C> void initialize(ComponentSpec<C> spec) {
        C instance = Objects.requireNonNull(spec.factory().apply(owner), "Null component: " + spec.key().id());
        int slot = spec.key().slot();
        if (instances[slot] != null) throw new IllegalStateException("Component initialized twice: " + spec.key().id());
        instances[slot] = instance;
        for (var action : spec.interruptions()) interruptions.add(new InterruptCall(action.reason(), action.phase(),
                action.order(), context -> action.action().accept(instance, context)));
        for (var tick : spec.ticks()) ticks.add(new TickCall(tick.phase(), tick.order(), () -> tick.action().accept(instance)));
        for (var save : spec.saves()) saves.add(new OrderedCall<>(save.order(), tag -> save.action().accept(instance, tag)));
        for (var load : spec.loads()) loads.add(new OrderedCall<>(load.order(), ctx -> load.action().accept(instance, ctx)));
    }

    void interrupt(InterruptContext context, InterruptPhase phase) {
        for (var call : interruptions) {
            if (call.reason() == context.reason() && call.phase() == phase) call.action().accept(context);
        }
    }

    void tick(TickPhase phase) {
        for (var call : ticks) if (call.phase() == phase) call.action().run();
    }
    void save(CompoundTag root) { for (var call : saves) call.action().accept(root); }
    void load(LoadContext context) { for (var call : loads) call.action().accept(context); }
}
