package io.github.longshou.mcyukkuri.entity;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.social.EcologyPresentation;
import io.github.longshou.mcyukkuri.social.PeerDefense;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.body.DetachedItems;

import io.github.longshou.mcyukkuri.random.ModRandom;

import java.util.Locale;
import net.minecraft.network.chat.Component;

import io.github.longshou.mcyukkuri.human.HumanCommerce;
import io.github.longshou.mcyukkuri.human.HumanNpc;

import io.github.longshou.mcyukkuri.life.EcologyRoutines;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.body.BodyFood;
import io.github.longshou.mcyukkuri.body.HurtResult;
import io.github.longshou.mcyukkuri.body.BodyLife;
import io.github.longshou.mcyukkuri.body.BodyWound;
import io.github.longshou.mcyukkuri.dialogue.DialogueStyle;
import io.github.longshou.mcyukkuri.dialogue.NativeDialogue;
import io.github.longshou.mcyukkuri.dialogue.ReactionSpeech;
import io.github.longshou.mcyukkuri.dialogue.SceneLabel;
import io.github.longshou.mcyukkuri.dialogue.SpeechAddress;
import io.github.longshou.mcyukkuri.dialogue.SpeechCount;
import io.github.longshou.mcyukkuri.dialogue.SpeechMode;
import io.github.longshou.mcyukkuri.dialogue.SpeechTiming;
import io.github.longshou.mcyukkuri.dialogue.SpeechTurn;
import io.github.longshou.mcyukkuri.life.TravelRange;
import io.github.longshou.mcyukkuri.entity.component.ComponentKey;
import io.github.longshou.mcyukkuri.entity.component.ComponentSpec;
import io.github.longshou.mcyukkuri.entity.component.Interrupt;
import io.github.longshou.mcyukkuri.entity.component.InterruptContext;
import io.github.longshou.mcyukkuri.entity.component.InterruptPhase;
import io.github.longshou.mcyukkuri.entity.component.LoadContext;
import io.github.longshou.mcyukkuri.entity.component.SyncSlot;
import io.github.longshou.mcyukkuri.entity.presentation.StateOverrides;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.entity.presentation.PresentationAccess;
import io.github.longshou.mcyukkuri.entity.presentation.Moments;
import io.github.longshou.mcyukkuri.entity.presentation.PresentationArbiter;
import io.github.longshou.mcyukkuri.entity.presentation.PresentationGoals;
import io.github.longshou.mcyukkuri.family.BirthStaging;
import io.github.longshou.mcyukkuri.family.CareApproach;
import io.github.longshou.mcyukkuri.family.ChildhoodLife;
import io.github.longshou.mcyukkuri.family.DrivenOut;
import io.github.longshou.mcyukkuri.cognition.Skills;
import io.github.longshou.mcyukkuri.body.Conditions;
import io.github.longshou.mcyukkuri.family.LeafSwaddle;
import io.github.longshou.mcyukkuri.shop.ShopWindow;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.family.FamilyLife;
import io.github.longshou.mcyukkuri.family.FamilyNest;
import io.github.longshou.mcyukkuri.family.KinProtection;
import io.github.longshou.mcyukkuri.family.KinWitness;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.action.Face;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.perception.DangerMemory;
import io.github.longshou.mcyukkuri.perception.PersonAwareness;
import io.github.longshou.mcyukkuri.perception.ThreatEvidence;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.ThreatReaction;
import io.github.longshou.mcyukkuri.status.StatusEvents;
import io.github.longshou.mcyukkuri.status.TraceRecorder;
import io.github.longshou.mcyukkuri.family.IndependenceLife;
import io.github.longshou.mcyukkuri.family.LiveBirthGeometry;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.headwear.Headwear;
import io.github.longshou.mcyukkuri.headwear.Sanction;
import io.github.longshou.mcyukkuri.settlement.MoldExile;
import io.github.longshou.mcyukkuri.house.HouseCrawlControl;
import io.github.longshou.mcyukkuri.house.YukkuriJumpControl;
import io.github.longshou.mcyukkuri.house.HouseCrawlMotion;
import io.github.longshou.mcyukkuri.house.HouseLife;
import io.github.longshou.mcyukkuri.interaction.OperationLife;
import io.github.longshou.mcyukkuri.life.AgitationLife;
import io.github.longshou.mcyukkuri.life.DutyClaim;
import io.github.longshou.mcyukkuri.life.Facilities;
import io.github.longshou.mcyukkuri.life.SpeciesLife;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.event.HomeClaimGoal;
import io.github.longshou.mcyukkuri.event.HomeTerritoryGoal;
import io.github.longshou.mcyukkuri.life.WaterDistress;
import io.github.longshou.mcyukkuri.life.YukkuriLife;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.mind.GriefMath;
import io.github.longshou.mcyukkuri.mind.MindLife;
import io.github.longshou.mcyukkuri.motor.BodyDriver;
import io.github.longshou.mcyukkuri.motor.Held;
import io.github.longshou.mcyukkuri.motor.action.Pin;
import io.github.longshou.mcyukkuri.motor.Attach;
import io.github.longshou.mcyukkuri.motor.AttachState;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.geom.Gait;
import io.github.longshou.mcyukkuri.motor.TravelMode;
import io.github.longshou.mcyukkuri.motor.surface.SurfaceHost;
import net.neoforged.neoforge.fluids.FluidType;
import io.github.longshou.mcyukkuri.pet.PetLife;
import io.github.longshou.mcyukkuri.pet.LeadFollow;
import io.github.longshou.mcyukkuri.pet.PetOuting;
import io.github.longshou.mcyukkuri.play.PlayLife;
import io.github.longshou.mcyukkuri.predator.PredatorLife;
import io.github.longshou.mcyukkuri.rare.KotatsuLife;
import io.github.longshou.mcyukkuri.rare.MyonLife;
import io.github.longshou.mcyukkuri.rare.RareForms;
import io.github.longshou.mcyukkuri.settlement.WinteringLife;
import io.github.longshou.mcyukkuri.settlement.ForageTrip;
import io.github.longshou.mcyukkuri.settlement.ForageGoal;
import io.github.longshou.mcyukkuri.settlement.HabitatLife;
import io.github.longshou.mcyukkuri.settlement.SettlementLife;
import io.github.longshou.mcyukkuri.settlement.VillageStrays;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.social.Cannibalism;
import io.github.longshou.mcyukkuri.social.DailyLife;
import io.github.longshou.mcyukkuri.social.RumpDancer;
import io.github.longshou.mcyukkuri.social.GriefLife;
import io.github.longshou.mcyukkuri.social.GroupInteractionGoal;
import io.github.longshou.mcyukkuri.social.PairContact;
import io.github.longshou.mcyukkuri.social.SelfOffering;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.social.KeepsakeLife;
import io.github.longshou.mcyukkuri.social.TreasureLife;
import io.github.longshou.mcyukkuri.explore.ExpeditionDrive;
import io.github.longshou.mcyukkuri.social.PeerCues;
import io.github.longshou.mcyukkuri.social.WoundComfort;
import io.github.longshou.mcyukkuri.social.Kindness;
import io.github.longshou.mcyukkuri.social.YukkuriSocial;
import io.github.longshou.mcyukkuri.status.StatusLife;
import io.github.longshou.mcyukkuri.status.YukkuriStatus;
import io.github.longshou.mcyukkuri.subspecies.ShellRetraction;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.headwear.PlacedHatView;
import io.github.longshou.mcyukkuri.subspecies.SubspeciesLife;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import io.github.longshou.mcyukkuri.intent.Drive;
import java.util.Set;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializer;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.MoverType;
import io.github.longshou.mcyukkuri.motor.FlightMoveControl;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import net.minecraft.world.entity.ai.navigation.FlyingPathNavigation;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import io.github.longshou.mcyukkuri.mind.EmotionEvent;
import io.github.longshou.mcyukkuri.mind.ExcitedLeak;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Server-owned behaviour and actions. Clients only sample synchronized poses.
 *
 * <p>MAP (sections in file order; list them with {@code grep -n '// ==== '}):
 * <pre>
 * state                  - item tags, component fields, reaction and speech state
 * construction and components - constructor, level hooks, component reads, interrupt, passenger views
 * activity and animation - activityFace, fleeing/fighting faces, animation/moment ids, pair contact
 * movement and shoving   - gaits and crawl, motor moves, travel, dismount, fear/flee, knockback/push/nudge
 * hat custody and preview - held record, hat kit, preview subject
 * passengers and dimensions - canAddPassenger/positionRider, dimensions, synced-state facade (contact, hat motion, wounds, growth, brood), fall damage, attributes, goals
 * action and tick        - playAction, shell retraction, tick/aiStep, head turn
 * reaction holds         - grieving/bereave, delayed cues and need tells, face holds, cancel
 * reaction api           - showReaction/showAmbient/forceReaction/startReaction, hold tiers
 * speech                 - speech tier and style, speak/speakCue, turn and admission, showSpeech
 * lifecycle and save     - heal and removal, leash, save/load, commands, status view
 * presentation adapter   - PresentationState and its goal/damage/kin accessors
 * </pre>
 */
public final class YukkuriEntity extends PathfinderMob implements YukkuriView {
    // ==== state ====
    public static final TagKey<Item> FOOD = TagKey.create(Registries.ITEM, MCYukkuri.id("yukkuri_food"));
    /** Water plants: food for the species whose diet picks them (settlement/Diet), not for the land menu. */
    public static final TagKey<Item> WATER_FOOD = TagKey.create(Registries.ITEM, MCYukkuri.id("water_food"));

    private final YukkuriVariant variant;
    private final PredatorLife predator = new PredatorLife(this);
    /** The one action driver of this body; a READY component, constructed before any peer is read. */
    private final BodyDriver motor = new BodyDriver(this);
    public BodyDriver motor() { return motor; }

    private final SubspeciesLife subspecies = new SubspeciesLife(this);
    private final YukkuriLife life;
    private final AgitationLife agitation = new AgitationLife(this);

    private final WaterDistress waterDistress = new WaterDistress(this);
    private final PetLife pet = new PetLife(this);
    private final YukkuriSocial social;
    private final DailyLife dailyLife = new DailyLife(this);
    private final SpeciesLife species = new SpeciesLife(this);
    private final WoundComfort woundComfort = new WoundComfort(this);
    private final PeerCues peerCues = new PeerCues(this);
    /** Created in registerGoals (it runs inside the Mob constructor, before field initialisers); deliberately no initialiser. */
    private TreasureLife treasure;
    public TreasureLife treasure() { return treasure; }
    public ExpeditionDrive expedition() { return component(YukkuriComponents.EXPEDITION); }
    /** The accessory as a second life and the community sanction (docs/FEATURES.md); created in registerGoals like treasure. */
    private Headwear headwear;
    private Sanction sanction;
    private MoldExile moldExile;
    private DrivenOut drivenOut;
    public Headwear headwear() { return headwear; }
    public Sanction sanction() { return sanction; }
    public MoldExile moldExile() { return moldExile; }
    public DrivenOut drivenOut() { return drivenOut; }
    /** Drawn accessory damage and fit (Headwear.visual). */
    public int visibleHeadwear() { return sync().visibleHeadwear(); }
    public void syncHeadwear(int packed) { sync().syncHeadwear(packed); }
    public long shellShake() { return sync().shellShake(); }
    public void triggerShellShake(int ticks) { if (!level().isClientSide) sync().triggerShellShake(ticks); }
    /** Smell of the dead, eating remains and hunting the hatless (created in registerGoals, like treasure). */
    private Cannibalism cannibalism;
    public Cannibalism cannibalism() { return cannibalism; }
    /** Last words to kin and sacrifice against predators (static hooks plus a clock). */
    private GriefLife grief;
    void createGrief() { grief = new GriefLife(this); }
    public GriefLife grief() { return grief; }
    public void beginProtectionApproach() { if (grief.protecting()) panicTicks = 0; }
    /** "Please eat me": a parent gives its body to a starving child (created in registerGoals). */
    private SelfOffering offering;
    public SelfOffering offering() { return offering; }
    private final GroupInteractionGoal groupInteraction = new GroupInteractionGoal(this);
    private final PlayLife playLife=new PlayLife(this);
    private final FamilyLife family;
    private final ChildhoodLife childhood;
    private final CareApproach careApproach = new CareApproach(this);
    private IndependenceLife independence;
    private WinteringLife wintering;
    private final SettlementLife settlement;
    private final HabitatLife habitat;
    private final HouseLife house;
    private final BodyLife body;
    private final StatusLife status = new StatusLife(this);
    /** Unease, sweetening and the non-yukkuri syndrome (docs/FEATURES.md); PetLife.stress is a view of it. */
    private final MindLife mind = new MindLife(this);

    private final OperationLife operations;

    // Force all legacy IDs before component slots; neither path constructs an entity or component.
    static {
        YukkuriSync.initializeLegacySchema();
        YukkuriComponents.installSyncSchema(YukkuriEntity::defineSyncedValue);
    }
    /** Assigned inside Mob's constructor. Deliberately has NO initializer, including no '= null'. */
    private YukkuriComponents components;
    /** Created in registerGoals, which the Mob constructor calls before field initialisers run. */
    private MyonLife myon;

    private YukkuriAction requestedAction;
    private int panicTicks;
    private final ShellRetraction shellRetraction = new ShellRetraction(this);
    private int reactionTicks;
    private final SpeechTiming speechTiming = new SpeechTiming();
    private String lastChorusKey = "";
    private long lastChorusTick = Long.MIN_VALUE / 2;

    /** Whether the reaction that opens this matter has been shown at {@code severity} or worse ({@link SpeechTiming#matterOpened}). */
    public boolean speechMatterOpened(String key, int severity) { return speechTiming.matterOpened(key, severity); }
    public boolean speechMatterOpenedUnder(String prefix, int severity) { return speechTiming.openedUnder(prefix, severity); }
    public void openSpeechMatter(String key, int severity) { speechTiming.openMatter(key, severity); }
    public void clearSpeechMatter(String key) { speechTiming.clearMatter(key); }
    /** Up to 16 distinct spoken keys, oldest first. */
    private static final int SPEECH_MEMORY = 16;
    /** A neighbour whose line ended less than this many ticks ago still holds the turn; the radius is the shared quiet range. */
    private static final int NEARBY_RADIUS = 16, NEARBY_QUIET_TICKS = 80;
    private final List<String> recentSpeech = new ArrayList<>();
    private String reactionExpression = "neutral";
    private String reactionEvent = "";
    /** The presentation row a semantic performance selected (see {@link Performances}); "" for a reaction chosen by its dialogue event. */
    private String reactionMoment = "";
    /** The performance entry (semantic id) whose row the running or lingering reaction shows; "" when none chose it. */
    private String reactionEntry = "";
    /** The running reaction is a decorative flourish (an ambient sparkle, a meal's face, a passing blink): its face yields to an activity face. */
    private boolean reactionDecorative;
    /** The running reaction is a fixed physical reflex (e.g. lifted sky wonder): it owns the face over discomfort without mood lead-in. */
    private boolean reactionReflex;
    /**
     * The hold behind the face of the last signal reaction (the arbiter's LINGER rank, see {@link FaceRules}): the face stays until
     * {@code holdEnd} (the tier hold, floored by the line spoken over it); after it the body's own background face shows, kept within
     * its mood (mind/MindMood). A bound performance (its clip owns the length) is replaced by nothing but pain and danger.
     */
    private FaceRules.Tier faceTier = FaceRules.Tier.SHORT;
    private boolean faceBound;
    private long holdEnd;
    private String holdFace = "";
    /**
     * The lead-in this reaction opened with (FaceRules#lead): its faces stand first, on the reaction's own clock from its start, then
     * its own face; part of the one admitted reaction, ending with it (empty: it opened as authored).
     */
    private List<FaceRules.Lead> reactionLead = List.of();
    /** Whether it was asleep or dying on the last tick: a hold ends when either begins. */
    private boolean faceQuiet;
    /** Lines asked for so far, in every body: neighbours whose lines wait say them in the order of asking. */
    private static long linesAsked;
    /** A line as it was asked for: {@code owner} when it answers what the owner did that very tick, {@code relation} to the person it is said to (or null),
     *  {@code listenerKind} the general class of the listener ({@code to_human}/{@code to_predator}/{@code to_mate}/{@code to_kin}/{@code to_peer}, or null). */
    private record Utterance(long number, String event, String tier, String style, String tone, int floor, boolean owner,
                             SpeechAddress.HumanRelation relation, String listenerKind, java.util.function.Consumer<Boolean> outcome,
                             UUID listenerId, String semantic, String reason, String phase) {}
    /** The body's one line that is not said yet: its clip has not reached it, or the gap or somebody's turn is still on. It belongs to the reaction it came with,
     *  unless that reaction gave up only its look ({@link #releaseReaction}). */
    private record WaitingLine(Utterance line, SpeechTurn.Rank rank, long due, long deadline, long plannedEnd, boolean muffled) {
        WaitingLine(Utterance line, SpeechTurn.Rank rank, long due, long deadline, long plannedEnd) {
            this(line, rank, due, deadline, plannedEnd, false);
        }
    }
    private WaitingLine waitingLine;
    private boolean nextSpeechMuffled;
    /** The number of the waiting line whose reaction gave up its look: it outlives the reactions that bring no words ({@link SpeechTurn#endsWaiting}). */
    private long releasedLine;
    /** The tick the owner last acted on this body (a click, a stroke): a line begun that same tick answers it. Never saved. */
    private long ownerActionTick = -1;
    // The bridge reads nothing during construction; component instances keep their original timing.
    private final PresentationArbiter presentation = new PresentationArbiter(new PresentationState());

    // ==== construction and components ====
    public YukkuriEntity(EntityType<? extends YukkuriEntity> type, Level level, YukkuriVariant variant) {
        super(type, level);
        this.variant = variant;
        this.life = new YukkuriLife(this);
        this.social = new YukkuriSocial(this);
        this.family = new FamilyLife(this);
        this.childhood = new ChildhoodLife(this);
        if (independence == null) independence = new IndependenceLife(this);
        if (wintering == null) wintering = new WinteringLife(this);
        this.settlement = new SettlementLife(this);
        this.habitat = new HabitatLife(this);
        this.house = new HouseLife(this);
        this.body = new BodyLife(this);
        this.operations = new OperationLife(this);
        this.navigation = new YukkuriGroundNavigation(this,level);
        this.moveControl = new HouseCrawlControl(this);
        this.lookControl = new YukkuriLookControl(this);
        this.jumpControl = new YukkuriJumpControl(this);
        setPathfindingMalus(PathType.WATER, -1);
        setPathfindingMalus(PathType.WATER_BORDER, 8);
        setPathfindingMalus(PathType.DANGER_FIRE, 16);
        setPathfindingMalus(PathType.DAMAGE_FIRE, -1);
        refreshDimensions();
        // Mob only calls registerGoals on the server. Clients only use the static sync schema.
        if (components != null) components.initializeReady();
        // A direct summon has no FamilyLife transition to trigger this.  Run only after READY components exist.
        body.syncStageHealth();
    }

    @Override public void onAddedToLevel() {
        super.onAddedToLevel();
        if (level().isClientSide) return;
        Long seed = TraceRecorder.runSeedForFirstAdd(getUUID());
        if (seed != null) ModRandom.seedEntity(this);
        VillageStrays.observe(this);
    }


    // Keep the allocation call in the owning entity class (also avoids NeoForge's foreign-owner warning).
    static <T> EntityDataAccessor<T> defineSyncedValue(EntityDataSerializer<T> serializer) {
        return SynchedEntityData.defineId(YukkuriEntity.class, serializer);
    }

    public <C> C component(ComponentKey<C> key) {
        if (components == null) throw new IllegalStateException("Components are server-owned: " + key.id());
        return components.get(key);
    }
    /** Single-phase reasons only; HURT and DEATH use explicit contexts and call-site phases. */
    public void interrupt(Interrupt reason) { interrupt(InterruptContext.of(reason), InterruptPhase.MAIN); }
    public void interrupt(InterruptContext context, InterruptPhase phase) {
        // Pain and danger end a held reaction: whatever they show next is not dropped.
        if (context.reason() == Interrupt.FRIGHT || context.reason() == Interrupt.HURT || context.reason() == Interrupt.BURNING
                || context.reason() == Interrupt.DEATH) faceBound = false;
        // A flight with the young bound to this parent (ParentCarry#bound) is not cut by a fright pulse: fear shows in face, voice and speed.
        if (context.reason() == Interrupt.FRIGHT && family.carry().bound() && !mind.nonYukkuri()) return;
        components.interrupt(context, phase);
    }

    public <T> T componentData(SyncSlot<T> slot) { return sync().componentData(slot); }
    public <T> void syncComponentData(SyncSlot<T> slot, T value) { sync().syncComponentData(slot, value); }

    /** Synchronized current action id ("" when idle); clients read it through YukkuriView. */
    public String motorAction() { return componentData(BodyDriver.MOTOR_ACTION).getString("Id"); }
    /** Synchronized start tick of the current action (clip phase). */
    public long motorStart() { return componentData(BodyDriver.MOTOR_ACTION).getLong("Start"); }
    public int motorMotionSource() { return componentData(BodyDriver.MOTOR_ACTION).getInt("Source"); }
    /** Synchronized attachment kind: 0 Free, 1 Airborne, 2 OnHost, 3 Held. */
    public byte attachKind() { return componentData(BodyDriver.ATTACH_KIND); }
    /** Synchronized carry record: which hold each carried child is in ({@link ParentCarry#HOLDS}). */
    public CompoundTag carryHolds() { return componentData(ParentCarry.HOLDS); }

    public YukkuriVariant getVariant() { return variant; }
    @Override public Component getTypeName() {
        var kind=subspeciesKind();
        return kind!=kind.behaviorKind()?Component.translatable("subspecies.mcyukkuri.kind."+kind.name().toLowerCase(Locale.ROOT)):super.getTypeName();
    }
    public SpeciesProfile profile() { return SpeciesProfile.of(variant, subspeciesKind()); }
    public float bodyYaw() { return yBodyRot; }
    public float previousBodyYaw() { return yBodyRotO; }
    public float previousHeadYaw() { return yHeadRotO; }
    public float previousYaw() { return yRotO; }
    public int ageTicks() { return tickCount; }
    public int hurtTicks() { return hurtTime; }
    public int deathTicks() { return deathTime; }
    public int vehicleId() { return getVehicle() == null ? -1 : getVehicle().getId(); }
    public YukkuriView vehicleYukkuri() { return getVehicle() instanceof YukkuriView view ? view : null; }
    public PlacedHatView vehicleHat() { return getVehicle() instanceof PlacedHatView hat ? hat : null; }
    /** Standing on a physical surface host (such as a placed hat or boat), not carried by another body. */
    public boolean onSurface() { return getVehicle() instanceof SurfaceHost; }
    public List<YukkuriView> passengerViews() {
        var out = new ArrayList<YukkuriView>();
        for (var rider : getPassengers()) if (rider instanceof YukkuriView view) out.add(view);
        return out;
    }
    public boolean hasPassengerId(UUID passenger) {
        return getPassengers().stream().anyMatch(rider -> rider.getUUID().equals(passenger));
    }
    public boolean hasSightTo(YukkuriView other) {
        return other instanceof Entity target && hasLineOfSight(target);
    }
    public boolean clearColliderPath(Vec3 from, Vec3 to) {
        return level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, this)).getType() == HitResult.Type.MISS;
    }
    public WaterDistress waterDistress() { return waterDistress; }
    public AgitationLife agitation() { return agitation; }
    public CompoundTag agitationState() { return sync().agitationState(); }
    @Override public CompoundTag courtshipState() { return sync().courtshipState(); }
    public int aftermathDrain() { return sync().aftermathDrain(); }
    @Override public int conditionMask() { return sync().componentData(Conditions.ACTIVE_MASK); }
    @Override public int sterilization() { return sync().sterilization(); }
    public boolean stemDepletionWarning() { return sync().stemDepletionWarning(); }
    public String waterDistressPhase() { return sync().waterDistressPhase(); }
    public long waterDistressStartTick() { return sync().waterDistressStartTick(); }
    public boolean waterDistressEffort() { return sync().waterDistressEffort(); }
    // Compatibility views return the actual whole synchronized tag, without re-encoding snapshots.

    public YukkuriSyncState.Agitation agitationSync() { return sync().agitationSync(); }
    public YukkuriSyncState.WaterDistress waterDistressSync() { return sync().waterDistressSync(); }
    public YukkuriSyncState.LiveChildren liveChildrenSync() { return sync().liveChildrenSync(); }

    void syncWaterDistress() { sync().syncWaterDistress(); }
    public PredatorLife predator() { return predator; }
    // ==== activity and animation ====
    /**
     * What this body is doing right now, as a face ("" when no activity declares one). A behavior opts in by exposing an
     * activityFace() here; the arbiter shows it above the weakness faces and below dying, leak, pain and the emotion course.
     */
    public String activityFace() {
        String face = predator.activityFace();
        if (face.isEmpty()) face = sanction().activityFace();
        if (face.isEmpty()) face = groupInteraction.defense().activityFace();
        if (face.isEmpty()) face = playLife.activityFace();
        if (face.isEmpty()) face = keepsake().activityFace();
        if (face.isEmpty()) face = offering.activityFace();
        if (face.isEmpty()) face = cannibalism.activityFace();
        if (face.isEmpty() && component(YukkuriComponents.MOUTH).isStashedFull())
            face = StateOverrides.face(isPanicking() || status().reactions().threat().responding() ? "mouth.full_worried"
                    : pet().conscience().catchPending() || pet().conscience().inPenance() ? "mouth.full_ashamed" : "mouth.full");
        if (face.isEmpty()) face = woundComfort.activityFace();
        if (face.isEmpty()) face = family.activityFace();
        if (face.isEmpty()) face = homeTerritory().activityFace();
        if (face.isEmpty()) face = life.urgeFace();
        if (face.isEmpty() && !life.watchMoment().isEmpty()) face = Moments.face(life.watchMoment(), 0, "");
        return face.isEmpty() ? EcologyPresentation.hungerActivityFace(this) : face;
    }
    /** Bolting or in a threat response (retreating, hiding): a body in flight is not fighting, scorning or sanctioning. */
    public boolean fleeing() {
        var stage = status().reactions().threat().stage();
        return isPanicking() || stage == ThreatReaction.Stage.RETREAT || stage == ThreatReaction.Stage.HIDE;
    }
    /** What anyone looking on takes for giving a fight up, or for being past one: it bolts, leaves by air, bears or begs off the blows, sleeps or is dying. */
    public boolean yields() {
        var threat = status().reactions().threat();
        return fleeing() || predator.withdrawing() || threat.holdingStance() && !threat.fightingBack() || life.isSleeping() || body().dying();
    }
    /**
     * The one this body is trading blows with right now, or null: the accused it is sanctioning, the peer it answers or puffs
     * back at, the attacker it fights back against, the attacker it defies for kin, Myon's foe, or a contest rival it is pushing
     * over a prize. A contest still standing face to face is not yet a fight, a body in flight is running from something whatever
     * its sanction still names, and a dangerous species is never in this rule.
     */
    public UUID fightingOpponent() {
        if (fleeing() || profile().dangerToYukkuri()) return null;
        if (sanction().active()) return sanction().target().getUUID();
        UUID defended = groupInteraction().defense().opponent();
        if (defended != null) return defended;
        UUID struckBack = status().reactions().threat().fightingOpponent();
        if (struckBack != null) return struckBack;
        UUID kinDefended = kinWitness().fightingOpponent();
        if (kinDefended != null) return kinDefended;
        UUID myonFoe = myon().foe();
        if (myonFoe != null) return myonFoe;
        return groupInteraction().contestRival();
    }
    public boolean fighting() { return fightingOpponent() != null; }
    /** The share of its health even the boldest, harshest fighter spends before a hurt breaks its fighting face. */
    private static final double FIGHT_ON_BUDGET = .65;
    /**
     * Whether it is fighting on through the hurt (HD-04): it must be attacking or answering one now, with no burn and no more
     * than one level-one wound, and the damage within what its nerve can take. Boldness and harshness give that health budget;
     * the fear it has of this particular opponent takes it away, so a frightened or timid body is in tears again at the first
     * scratch while a fierce one keeps its angry face down to about .35 health, where its own fight-or-flee gives out. The pain
     * face and the emotion of the wound both read this one rule.
     */
    public boolean fightsOn() {
        UUID opponent = fightingOpponent();
        var condition = body().condition();
        if (opponent == null || condition.burns() > 0 || condition.wound() > 1) return false;
        var personality = life().personality();
        var t = personality.temperament();
        double nerve = .6 * t.boldness() / 100. + .4 * t.selfish();
        double budget = FIGHT_ON_BUDGET * nerve * (1 - personality.fear(opponent) / 100.);
        return body().healthRatio() > 1 - budget;
    }
    public KeepsakeLife keepsake() { return component(YukkuriComponents.KEEPSAKE); }
    public boolean predatorFlying() { return sync().predatorFlying(); }
    public void setPredatorFlying(boolean flying) {
        if (level().isClientSide || variant == null || !SpeciesProfile.of(variant).dangerToYukkuri() || predatorFlying() == flying) return;
        navigation.stop();
        sync().predatorFlight(flying); setNoGravity(flying); fallDistance = 0;
        if (flying) {
            var flight = new FlyingPathNavigation(this, level()) {
                @Override public boolean shouldRecomputePath(BlockPos changed) {
                    status().reactions().threat().flight().collisionChanged(changed);
                    return super.shouldRecomputePath(changed);
                }

                @Override protected void followThePath() {
                    super.followThePath();
                    skipClearNodes();
                }

                @Override public boolean moveTo(net.minecraft.world.level.pathfinder.Path newPath, double speed) {
                    boolean started = super.moveTo(newPath, speed);
                    if (started) skipClearNodes();
                    return started;
                }

                private void skipClearNodes() {
                    if (path == null || path.isDone()) return;
                    var from = getTempMobPos();
                    int next = path.getNextNodeIndex();
                    int limit = Math.min(path.getNodeCount() - 1, next + 6);
                    for (int i = limit; i > next; i--) {
                        if (canMoveDirectly(from, path.getEntityPosAtNode(mob, i))) {
                            path.setNextNodeIndex(i);
                            break;
                        }
                    }
                }
            };
            flight.setCanPassDoors(!TravelRange.staysBehindDoors(this));
            // A way through a crown of leaves goes round and over it: the ground walker's small search ends at the first wall.
            flight.setMaxVisitedNodesMultiplier(4);
            navigation = flight;
        } else navigation = new YukkuriGroundNavigation(this, level());
        moveControl = flying ? new FlightMoveControl(this, 30, true)
                : new HouseCrawlControl(this);
        Motor.velocity(this, getDeltaMovement().scale(.25), "predator_takeoff");
    }
    public String getAnimationId() {
        var pose = sync().pairedPose();
        return pose == PairContact.Pose.NONE ? sync().getAnimationId() : pose.clip();
    }
    public long getAnimationStartTick() { return pairedContact() ? sync().pairStart() : sync().getAnimationStartTick(); }
    public String getMomentId() {
        String id = sync().getMomentId();
        // A peer publication can replace the clip after this actor's moment was chosen.
        return id.isEmpty() || Moments.clip(id).equals(getAnimationId()) ? id : "";
    }
    public void setMoment(String id) { sync().moment(id); }
    public long getExpressionStartTick() { return sync().getExpressionStartTick(); }
    public String getExpressionId() { return sync().getExpressionId(); }
    @Override public long leakTraceAt() { return sync().leakTraceAt(); }
    @Override public long leakFlowAt() { return sync().leakFlowAt(); }
    public void syncLeakTrace(long flowAt, long at) { sync().leakTrace(flowAt, at); }
    @Override public String identityTranslationKey() { return componentData(StatusLife.IDENTITY); }
    @Override public String outlookId() { return componentData(StatusLife.OUTLOOK); }
    @Override public CompoundTag moodReadout() { return componentData(StatusLife.MOOD); }
    public String getBehaviorId() {
        var pose = sync().pairedPose();
        return pose == PairContact.Pose.NONE ? sync().getBehaviorId() : pose.behavior();
    }
    public long getBehaviorStartTick() { return pairedContact() ? sync().pairStart() : sync().getBehaviorStartTick(); }
    @Override public int silencedOwnerId() { return sync().silencedOwnerId(); }
    public void setSilencedOwner(int id) { if (!level().isClientSide) sync().silencedOwnerId(id); }
    public int nuzzlePartnerId() { return sync().nuzzlePartnerId(); }
    public boolean pairedContact() { return sync().pairedPose() != PairContact.Pose.NONE; }
    public void showPairContact(YukkuriEntity peer, PairContact.Pose pose, long start) {
        sync().showPairContact(peer, pose, start);
    }
    public void clearPairContact() { sync().clearPairContact(); }
    public int carePartnerId() { return sync().carePartnerId(); }
    public BlockPos occupiedBed() { return level().isClientSide ? sync().occupiedBed() : FamilyNest.occupiedBed(this); }
    public float boardingDistance(BlockPos bed) { return level().isClientSide ? sync().boardingDistance() : life().boardingDistance(bed); }
    public boolean careContact() { return sync().careContact(); }
    public float toiletVolume() { return level().isClientSide?sync().toiletVolume():(float)DetachedItems.wasteAmount(this); }
    public boolean isCrawling() { return sync().isCrawling(); }
    // ==== movement and shoving ====
    public boolean runningGait(String behavior) {
        boolean wasRunning = YukkuriAction.RUN.id().equals(getAnimationId());
        return moveControl instanceof HouseCrawlControl ground && Gait.isRunning(isCrawling(), childhood.canJump() && !BodyAbility.cannotSpring(this),
                ground.lastRequestedSpeed(), behavior.equals(Behaviors.FLEE) || behavior.equals(Behaviors.THREAT_RETREAT)
                        || behavior.equals(Behaviors.RAIN_RUN), wasRunning);
    }
    public long getCrawlStartTick() { return sync().getCrawlStartTick(); }
    /** Blocks the crawl gait covers per tick on average: one stroke's travel spread over its period, at this body's size and speed. */
    public double crawlSpeed() { return HouseCrawlMotion.TRAVEL_UNITS / 16 / HouseCrawlMotion.PERIOD_TICKS * crawlScale(); }
    /** Blocks the crawl gait covers this tick, on its own stroke clock from the crawl's start. */
    public double crawlStep() { return HouseCrawlMotion.advance(level().getGameTime()-getCrawlStartTick()) * crawlScale(); }
    /** Keep the crawl's short contact stroke throughout growth, with a smaller stride for young bodies. */
    private double crawlScale() {
        double growth = BodyAbility.growthPace(this);
        double mobility = getAttributeValue(Attributes.MOVEMENT_SPEED)
                / Math.max(.0001, getAttributeBaseValue(Attributes.MOVEMENT_SPEED) * Math.sqrt(growth));
        // The crawl's own stroke is the slowdown of a weak body or baked sole: its walk penalty is not applied a second time.
        double hurt = body.mobility();
        if (hurt > 0) mobility /= hurt;
        return getScale() * Math.max(1, growthScale()) * (.7 + .3 * growth)
                * mobility * BodyAbility.temperament(this) * BodyAbility.carrying(this);
    }
    /** Decides nothing and starts nothing: deliberately NoAI, in the scene start hold (see SceneHold), or frozen stiff by the cold. */
    public boolean inert() { return SceneHold.inert(this) || coldStiff(); }
    /** Frozen stiff by the cold (TemperatureLife): immobile and inert until it thaws or its window is spent. */
    public boolean coldStiff() { return life != null && life.temperature().stiff(); }
    /** The hold skips the AI step but not travel: the body keeps falling, floating and being pushed. A stiff body is held the same way. */
    @Override protected boolean isImmobile() { return super.isImmobile() || SceneHold.held(this) || coldStiff(); }
    public boolean canCrawlNow() { return !isPassenger() && crawler(); }
    /** The crawl is this body's gait now: on the ground, or riding a host's surface (a hat floor), where the host walk drives it. */
    public boolean crawler() {
        return (SpeciesProfile.of(variant).houseBody() || childhood != null && !childhood.canJump() || body != null && (body.footBurned() || body.weak())) && isAlive() &&
                !inert() && (!isPassenger() || onSurface()) && !isCommandPlaying()
                && !isInWaterOrBubble() && !isOnFire() && hurtTime == 0
                && contactPose().equals("NONE");
    }
    public void syncCrawl(boolean active) { sync().syncCrawl(active); }

    @Override public void jumpFromGround() {
        if (body != null && BodyAbility.cannotSpring(this) && !isInWaterOrBubble()) { // a baked sole or a frail body never springs
            if (!level().isClientSide)
                GameplayLog.limited(this, "body", "frail_jump", 200, "step jump withheld frail={} sole={} energy={} nutrition={} health={}",
                        BodyAbility.frail(this), body.footBurned(), life().energy(), life().nutrition(), getHealth());
            return;
        }
        if (childhood == null || childhood.canJump() || isInWaterOrBubble() || isOnFire()) {
            super.jumpFromGround();
            if (!level().isClientSide && body != null && body.keptDeformTotal() > 0.05f && !isInWaterOrBubble()) {
                float r = Math.clamp(body.keptDeformTotal() / io.github.longshou.mcyukkuri.body.SqueezeMarks.MAX_KEPT, 0f, 1f);
                var dm = getDeltaMovement();
                float skew = ((tickCount / 10 & 1) == 0 ? 1f : -1f) * 0.05f * r * Math.max(0.45f, growthScale());
                double yawRad = Math.toRadians(yBodyRot);
                setDeltaMovement(dm.x + Math.cos(yawRad) * skew, dm.y * (1.0 - 0.25 * r), dm.z + Math.sin(yawRad) * skew);
            }
        }
    }

    @Override public void moveRelative(float acceleration, Vec3 input) {
        Vec3 before = getDeltaMovement();
        super.moveRelative(acceleration, input);
        Vec3 after = getDeltaMovement();
        double dx = after.x - before.x, dz = after.z - before.z;
        // Vanilla ground control supplies getSpeed() as forward input as well as its acceleration.
        if (!level().isClientSide && (dx != 0 || dz != 0))
            motor.propulsion(dx, 0, dz, acceleration * Math.min(1, getSpeed()));
    }

    @Override public void move(MoverType type, Vec3 delta) {
        Vec3 from = position();
        // A step straight onto its goal (Motor.step) has no forward input and is a walk all the same.
        drivenThisTick |= type == MoverType.SELF && (xxa != 0 || zza != 0 || isCrawling());
        super.move(type, type == MoverType.SELF ? Motor.groundTravel(this, delta, drivenThisTick) : delta);
        if (!level().isClientSide && type == MoverType.SELF) {
            motor.contact.finishMove();
            motor.stride.resolved(tickCount, delta.x, delta.y, delta.z, getX() - from.x, getY() - from.y, getZ() - from.z);
        }
    }

    /** Action sweeps and contact motion have already been solved by the motor. */
    public void moveByMotor(Vec3 delta) {
        super.move(MoverType.SELF, delta);
    }

    @Override public void travel(Vec3 input) {
        // A body on its back has no legs to walk with: stale move-control input (zza/speed) must not keep translating it.
        if (!level().isClientSide && component(YukkuriComponents.BODY_ROLL).lying()) {
            xxa = yya = zza = 0;
            setSpeed(0);
            input = Vec3.ZERO;
        }
        if (!level().isClientSide && motor.tickTravel(input) == TravelMode.CONSUMED) return;
        if (!level().isClientSide && family.birthTravel()) return;
        if (!level().isClientSide && fallDistance > 1 && !isInWaterOrBubble()) predator.catchFall();
        if (!level().isClientSide && isInWaterOrBubble() && !predatorFlying()) predator.escapeWater();
        if (ParentCarry.bracingForPickup(this)) {
            SurfaceApproach.halt(this);
            crawlNudgeX = crawlNudgeZ = 0;
            super.travel(Vec3.ZERO);
        } else if (predatorFlying()) {
            if (isControlledByLocalInstance()) {
                Vec3 controlled = level().isClientSide ? null : predator.flightStep(getDeltaMovement());
                Motor.fly(this, input, controlled);
                fallDistance = 0;
            }
        } else if (!level().isClientSide && isCrawling() && canCrawlNow() && onGround() && moveControl.getSpeedModifier() > 0) {
            double distance = crawlStep() * species.stride(moveControl.getSpeedModifier());
            var way = Motor.ahead(this, new Vec3(moveControl.getWantedX()-getX(), 0, moveControl.getWantedZ()-getZ()), distance);
            motor.propulsion(way.x, 0, way.z, distance);
            Motor.velocity(this, new Vec3(way.x+crawlNudgeX, getDeltaMovement().y, way.z+crawlNudgeZ), "crawl");
            crawlNudgeX*=.546;crawlNudgeZ*=.546;
            super.travel(Vec3.ZERO); // Vanilla move still resolves collision, gravity and steps.
        } else {
            if (!level().isClientSide) Motor.brakeFledglingFall(this);
            Vec3 move = !level().isClientSide && family.freeFalling() ? Vec3.ZERO
                    : !level().isClientSide && profile().amphibious() && isInWaterOrBubble() && !isPassenger()
                    ? calmWaterMove(input) : input;
            super.travel(move);
        }
    }

    /** Scales fluid travel input so amphibious bodies walk calmly across the bed at ~half their land pace (compensating for vanilla's 0.003 horizontal stop). */
    private Vec3 calmWaterMove(Vec3 input) {
        double len = Math.hypot(input.x, input.z);
        if (len <= 1e-6) return input;
        double desired = BodyAbility.expectedTravelPace(this, Math.max(0.2, moveControl.getSpeedModifier()));
        // LivingEntity.aiStep() zeroes |vx| and |vz| below 0.003 before travel, dropping slow bodies' steady-state carry every tick.
        double cur = Math.hypot(getDeltaMovement().x, getDeltaMovement().z);
        double need = Math.max(0.0, desired - cur);
        double factor = Math.min(0.95, need * 50.0) / len;
        return new Vec3(input.x * factor, input.y, input.z * factor);
    }

    /** While {@link Motor#dismount} runs the passenger stays where it actually stands; vanilla must not move it to the carrier centre. */
    @Override public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
        if (Motor.DISMOUNTING.get()) return passenger.position();
        return super.getDismountLocationForPassenger(passenger);
    }

    public String getDialogueKey() { return sync().getDialogueKey(); }
    public long speechStart() { return sync().speechStart(); }
    public long speechEnd() { return sync().speechEnd(); }
    public long speechBusyUntil() { return Math.max(speechEnd(), waitingLine == null ? 0L : waitingLine.plannedEnd()); }
    /** True when no line is running, queued, or still inside its post-line gap. */
    public boolean speechIdle() { return waitingLine == null && speechTiming.idle(level().getGameTime()); }
    /** Remaining ticks of the currently spoken line (0 when silent). */
    public long speechRemaining() { return Math.max(0L, speechEnd() - level().getGameTime()); }
    public int speechSequence() { return sync().speechSequence(); }
    public String speechVoiceTier() { return sync().speechVoiceTier(); }
    @Override public boolean speechMuffled() { return sync().speechMuffled(); }
    public void muffleSpeech(boolean value) { if (!level().isClientSide) sync().speechMuffled(value); }
    public void muffleNextSpeech() { if (!level().isClientSide) nextSpeechMuffled = true; }
    public boolean hasQueuedMuffle() { return waitingLine != null && waitingLine.muffled(); }
    public ItemStack getMouthItem() { return sync().getMouthItem(); }
    public boolean foodOnBraid() { return level().isClientSide ? sync().foodOnBraid() : life.braidHasFood(); }
    public BlockPos braidMealBin() { return sync().braidMealBin(); }
    public Vec3 dishContact() { return sync().dishContact(); }
    public float mouthDown() { return sync().mouthDown(); }
    public BodyFood.Bite getMouthBodyFood() { return sync().getMouthBodyFood(); }
    /** Synchronizes a transient non-item mouthful after the server has committed its bite. */
    public void syncMouthBodyFood(BodyFood.Bite bite) { sync().syncMouthBodyFood(bite); }
    public int visibleMedal() { return sync().visibleMedal(); }
    public boolean visibleDisqualified() { return sync().visibleDisqualified(); }
    @Override public Optional<UUID> reservedBy() { return sync().reservedBy(); }
    public void showReservation(UUID player) { sync().showReservation(player); }
    public boolean hasVisibleAccessory() { return sync().hasVisibleAccessory(); }
    public boolean isPanicking() { return panicTicks > 0 && (body == null || !body.dying()); } // a dying body no longer bolts
    public ShellRetraction shellRetraction() { return shellRetraction; }
    public KotatsuLife kotatsu() { return component(YukkuriComponents.KOTATSU); }
    public boolean isCommandPlaying() { return requestedAction != null; }
    public YukkuriLife life() { return life; }
    public PetLife pet() { return pet; }
    @Override public boolean removeWhenFarAway(double distance) {
        return !VillageStrays.rooted(this) && !coldStiff() && !keepsake().carrying() && super.removeWhenFarAway(distance);
    }
    private PetOuting outing;
    public PetOuting outing() { if (outing == null) outing = new PetOuting(this); return outing; }
    private LeadFollow lead;
    public LeadFollow lead() { if (lead == null) lead = new LeadFollow(this); return lead; }
    public DailyLife dailyLife() { return dailyLife; }
    /** Species profile: behaviour coefficients, retching, speech hooks (worldview package 4). */
    public SpeciesLife species() { return species; }
    public WoundComfort woundComfort() { return woundComfort; }
    public PeerCues peerCues() { return peerCues; }
    public YukkuriSocial social() { return social; }
    public Kindness kindness() { return goals.kindness(); }
    public ForageGoal forage() { return goals.forage(); }
    public io.github.longshou.mcyukkuri.settlement.EgressGoal egress() { return goals.egress(); }
    public io.github.longshou.mcyukkuri.family.ColdRescueGoal coldRescue() { return goals == null ? null : goals.coldRescue(); }
    public boolean temptingFood() { return goals.tempting(); }
    public HomeTerritoryGoal homeTerritory() { return goals.homeTerritory(); }
    public HomeClaimGoal homeClaim() { return goals.homeClaim(); }
    public boolean walkingToPlayground() { return goals.roaming() != null && goals.roaming().walkingToPlayground(); }
    public GroupInteractionGoal groupInteraction() { return groupInteraction; }
    public PlayLife playLife(){return playLife;}
    public void frightenFrom(YukkuriEntity threat) {
        if(level().isClientSide||!isAlive()||life.isSleeping()||status.reactions().threat().holdingStance())return;
        if(grief.protecting()||cannibalism.holdsGroundFrom(threat))return;
        // Carried by its parent, held still for her lift, or lying low with its young or beside its hiding parent (ParentCarry): a
        // fright pulse does not make it bolt (it cannot, or it would give them away); a blow still does.
        if(family.carry().lyingLow()||ParentCarry.bracingForPickup(this)||ParentCarry.carriedByParent(this))return;
        if(myon.confront(threat))return; // a brave Myon turns on the threat instead of bolting
        fleeFrom(threat);
    }
    /** A chosen retreat must not be replaced by a species' stand-ground override. */
    public void fleeFrom(LivingEntity threat) {
        // A broken mind or a body in water distress, labour, birth duty, or awaiting landing stays under that owner.
        if(level().isClientSide||!isAlive()||mind.nonYukkuri()||waterDistress().active()
                ||family.laboring()||family.birthDuty()||family.awaitingLanding())return;
        // A predator's pin or play hold already holds the body: the fright stays real (panic, the memory of who holds it)
        // but never tears the hold down; only the hold itself lets go.
        if(Pin.predatorHeld(this)!=null||ParentCarry.predatorHeld(this)!=null){
            setLastHurtByMob(threat);panicTicks=Math.max(panicTicks,100);
            mind.feeling().fledFrom(threat);
            if (threat instanceof YukkuriEntity peer) cannibalism.fledFrom(peer);
            return;
        }
        interrupt(Interrupt.FRIGHT);
        dropOrdinaryLines();
        setLastHurtByMob(threat);panicTicks=100;
        mind.feeling().fledFrom(threat);
        if (threat instanceof YukkuriEntity peer) cannibalism.fledFrom(peer);
        life.involuntaryRelease("fright", false);
    }
    /** A body that bolts stops the ordinary line it was saying or had waiting (T4); a cry it just raised (rank 3 and up) stays. */
    private void dropOrdinaryLines() {
        if (waitingLine != null && waitingLine.rank() != SpeechTurn.Rank.URGENT) endWaiting("muted");
        if (speechTiming.ordinaryRunning(level().getGameTime())) cutSpeech();
    }

    /** Retreat from the body's perceived threat fix (its live entity only while perceived, else the remembered point). */
    public void fleeFrom(ThreatEvidence.Fix fix) {
        if (level().isClientSide || !isAlive() || mind.nonYukkuri() || waterDistress().active()
                || family.laboring() || family.birthDuty() || family.awaitingLanding()) return;
        boolean held = Pin.predatorHeld(this) != null || ParentCarry.predatorHeld(this) != null;
        if (!held) {
            interrupt(Interrupt.FRIGHT);
            dropOrdinaryLines();
        }
        setLastHurtByMob(fix == null ? null : fix.live());
        panicTicks = held ? Math.max(panicTicks, 100) : 100;
        if (fix != null) {
            status.reactions().threat().rememberFix(fix);
            mind.feeling().fledFrom(fix.id(), fix.predator());
            cannibalism.fledFrom(fix.id());
        } else {
            mind.feeling().fledFrom(null, false);
        }
        if (!held) life.involuntaryRelease("fright", false);
    }
    /** Actual bullying shares the same numeric choice as a peer's accepted attack. */
    public boolean respondToBullying(YukkuriEntity threat) {
        if(level().isClientSide||!isAlive()||body().dying())return false;
        boolean defend=myon.confront(threat)||getVariant()!=YukkuriVariant.MYON&&groupInteraction().defense().respond(threat);
        if(defend)panicTicks=0;
        else fleeFrom(threat);
        return defend;
    }
    public FamilyLife family() { return family; }
    @Override public boolean canCollideWith(Entity other) {
        // During a checked rim transfer the detailed hat surface replaces its coarse entity box.
        return super.canCollideWith(other) && !(other instanceof PlacedHatEntity hat
                && family != null && family.boardingThrough(hat));
    }
    /** A host that keeps this rider dry (SurfaceHost.shelters): every water check, drowning included, sees it out of the water. */
    @Override public boolean isInWater() { return super.isInWater() && !Attach.sheltered(this); }
    /** Raw fluid query for observation, without the host shelter override. */
    public boolean rawInWater() { return super.isInWater(); }
    /** In water that harms or drives out this body (false for amphibious bodies that live underwater). */
    public boolean inHostileWater() { return isInWaterOrBubble() && !profile().amphibious(); }
    @Override public boolean canDrownInFluidType(FluidType type) {
        return !Attach.sheltered(this) && !(profile().amphibious() && type == net.minecraft.world.level.material.Fluids.WATER.getFluidType())
                && super.canDrownInFluidType(type);
    }
    public ChildhoodLife childhood() { return childhood; }
    public CareApproach careApproach() { return careApproach; }
    /** A newborn crossing from its mother's outlet to the hat is not shoved off its arc by the body it overlaps; a pinned body stays on its pin. */
    @Override public boolean isPushable() { return !(family != null && family.newbornLaunching()) && !coldStiff() && !(operations != null && operations.pinned()) && super.isPushable(); }
    /** The value every random stand is drawn by: a cell shut on both sides and open at both ends is a way for others, and standing still in it costs. */
    @Override public float getWalkTargetValue(BlockPos pos, LevelReader level) {
        return shut(pos.north(), level) == shut(pos.south(), level) && shut(pos.east(), level) == shut(pos.west(), level)
                && shut(pos.north(), level) != shut(pos.east(), level) ? 0 : 1;
    }
    private static boolean shut(BlockPos pos, LevelReader level) { return !level.getBlockState(pos).getCollisionShape(level, pos).isEmpty(); }
    @Override public void knockback(double strength, double x, double z) {
        if (operations != null && operations.pinned()) return;
        super.knockback(strength, x, z);
    }
    @Override public void push(double x, double y, double z) {
        if (operations != null && operations.pinned()) return;
        super.push(x, y, z);
    }
    @Override public void push(Entity other) {
        if (other instanceof YukkuriEntity peer) {
            if (!level().isClientSide && peer != this) {
                pushedBy(peer);
                peer.pushedBy(this);
            }
        } else {
            if (!level().isClientSide && other instanceof Player p
                    && person().isAsking(p.getUUID()) && p.getKnownMovement().horizontalDistanceSqr() > 4.0E-4) {
                person().notePushedBy(p);
            }
            super.push(other);
        }
    }
    /** Bodies that move on their own may be shoved; carried, boarded or launched ones follow their own carrier. */
    public boolean nudgeable() {
        return isPushable()&&!isPassenger()&&!isVehicle()&&!predatorFlying()&&!family.freeFalling();
    }
    private void pushedBy(YukkuriEntity peer) {
        var motion = getDeltaMovement();
        motor.contact.pushedBy(peer, isCrawling() ? crawlNudgeX : motion.x,
                isCrawling() ? crawlNudgeZ : motion.z);
    }
    /** A walking nudge. The crawl gait rewrites the horizontal velocity every tick, so crawlers keep a decaying carry. */
    public void nudge(double x,double z) {
        if(level().isClientSide)return;
        if(isCrawling()){crawlNudgeX+=x;crawlNudgeZ+=z;}
        else push(x,0,z);
    }
    public boolean crawlShoved() { return crawlNudgeX * crawlNudgeX + crawlNudgeZ * crawlNudgeZ > 1.0E-6; }
    private double crawlNudgeX,crawlNudgeZ;
    public IndependenceLife independence() { return independence; }
    public WinteringLife wintering() { return wintering; }
    public SubspeciesLife subspecies() { return subspecies; }
    /** Myon traits (saved tic, stick sword, bravery); inert for other species except the saved tic slot. */
    public MyonLife myon() { return myon; }
    public boolean visibleKanroken() { return sync().visibleKanroken(); }
    /** The synchronized stack she holds; empty when she holds none. Where it is: {@link #heldPlace()}. */
    public ItemStack getHeldItem() { return sync().getHeldItem(); }
    /** Where the stack she holds physically is, as the server synchronized it (the client draws it there only). */
    public Held heldPlace() { return sync().held(); }
    // ==== hat custody and preview ====
    /** The server's record of where her kit is: her custody's place and spot, the hat it lies in, and the beat moving it now. */
    public Held heldRecord() {
        return heldRecord(hatKit());
    }
    Held heldRecord(ItemStack kit) {
        if (kit.isEmpty()) return Held.NONE;
        var custody = life.custody();
        var move = motor().current() == null ? null : motor().current().heldMove();
        var beat = move == null ? null : move.beat();
        var place = custody.kitPlace();
        boolean into = move != null && beat.to() == Held.Place.HAT;
        var spot = place == Held.Place.HAT ? custody.kitSpot() : into ? move.spot() : null;
        var dir = place == Held.Place.HAT ? custody.kitDir() : into ? move.dir() : null;
        var hat = spot == null ? null : PlacedHatEntity.find(this);
        return new Held(place, hat == null ? -1 : hat.getId(), hat == null ? null : spot, hat == null ? null : dir, beat);
    }
    /** The one stack her hats keep for her and she therefore holds: the worn hat's kit, else her own set-down hat's. */
    public ItemStack hatKit() {
        var kit = life.custody().kit();
        if (!kit.isEmpty()) return kit;
        var hat = PlacedHatEntity.find(this);
        return hat == null ? ItemStack.EMPTY : hat.kit();
    }
    public int subspeciesFlags() { return sync().subspeciesFlags(); }
    public void syncSubspecies(int flags) { sync().syncSubspecies(flags); }
    /** Menu preview subject only; never added to a level. */
    public void preview(int flags, String clip, long start, String face) {
        if (!level().isClientSide) throw new IllegalStateException("Preview subject is client-only");
        sync().previewSubspecies(flags);
        sync().animationId(clip);
        sync().animationStart(start);
        sync().expression(face);
    }
    public SettlementLife settlement() { return settlement; }
    /** The leaf swaddle on a child and its parents' care for it (docs/FEATURES.md). */
    public LeafSwaddle leafSwaddle() { return component(YukkuriComponents.LEAF_SWADDLE); }
    public DutyClaim duty() { return component(YukkuriComponents.DUTY); }
    /** The body's one chooser (server). */
    public Drive drive() { return component(YukkuriComponents.DRIVE); }
    /** The person it has in mind, as far as it knows. */
    public PersonAwareness person() { return component(YukkuriComponents.PERSON); }
    /** The one lasting, saved memory of danger (humans, hunters, hostile kin, dangerous places, home wear). */
    public DangerMemory danger() { return component(YukkuriComponents.DANGER); }
    public Skills skills() { return component(YukkuriComponents.SKILLS); }
    public Conditions conditions() { return component(YukkuriComponents.CONDITIONS); }
    /** Shop stock at its window: customers met by its own drives, a neighbour's departure seen off (docs/FEATURES.md). */
    public ShopWindow shopWindow() { return component(YukkuriComponents.SHOP_WINDOW); }
    public HabitatLife habitat() { return habitat; }
    private ForageTrip forageTrip;
    /** Foraging trips of a household with young (father far, mother when short); read by status and the museum. */
    public ForageTrip forageTrip() { return forageTrip; }

    @Override public SpawnGroupData finalizeSpawn(ServerLevelAccessor level,
            DifficultyInstance difficulty, MobSpawnType reason,
            SpawnGroupData data) {
        var result = super.finalizeSpawn(level, difficulty, reason, data);
        subspecies.onNaturalSpawn(reason);
        if (reason == MobSpawnType.NATURAL || reason == MobSpawnType.CHUNK_GENERATION) {
            EcologyRoutines.naturalSpawn(this);
            DomainHooks.spawned(this, reason == MobSpawnType.NATURAL ? "natural" : "chunk_generation");
        }
        return result;
    }
    public HouseLife house(){return house;}
    public ItemStack getCarriedItem(){ return sync().getCarriedItem(); }
    public BodyLife body(){return body;}
    /** The status hub's per-individual part: lasting marks, perception and reactions (see the status package). */
    public StatusLife status(){return status;}
    public MindLife mind(){return mind;}
    /** Dirt patches and scars drawn on the skin (synced; kinds dirt and scar). */
    public List<BodyWound> visibleMarks(){ return sync().visibleMarks(); }
    public void syncMarks(CompoundTag marks){ sync().syncMarks(marks); }
    public List<io.github.longshou.mcyukkuri.body.SqueezeMarks.Mark> visibleSqueezeMarks(){ return sync().visibleSqueezeMarks(); }
    public float keptGrip(){ return level().isClientSide ? sync().keptGrip() : (body != null ? body.keptGrip() : 0f); }
    public float keptClamp(){ return level().isClientSide ? sync().keptClamp() : (body != null ? body.keptClamp() : 0f); }
    public float squeezeCheekFill(){ return level().isClientSide ? sync().squeezeCheekFill() : (body != null ? body.squeezeCheekFill() : 0f); }
    @Override public boolean mouthSmearGoes(){ return sync().mouthSmearGoes(); }
    public float squeezeMouthSmear(){ return level().isClientSide ? sync().squeezeMouthSmear() : (body != null ? body.squeezeMouthSmear() : 0f); }
    public float squeezeStruggle(){ return level().isClientSide ? sync().squeezeStruggle() : (body != null ? body.squeezeStruggle() : 0f); }
    public int squeezeStruggleFlags(){ return level().isClientSide ? sync().squeezeStruggleFlags() : (body != null ? body.squeezeStruggleFlags() : 0); }
    public void syncSqueezeMarks(CompoundTag marks){ sync().syncSqueezeMarks(marks); }
    public OperationLife operations(){return operations;}
    // ==== passengers and dimensions ====
    @Override protected boolean canAddPassenger(Entity passenger){
        return ParentCarry.canSeat(this,passenger);
    }
    @Override public LivingEntity getControllingPassenger(){return null;}
    /** A rider's seat belongs to the carrier's route, including seats outside its collision box; a real hit still releases it. */
    @Override public boolean isInWall(){return !(getVehicle() instanceof YukkuriEntity)&&super.isInWall();}
    /** Raw collision query for observation, without the carrier override. */
    public boolean rawInWall(){return super.isInWall();}
    /** A young held in a Reimu's mouth is not drawn, so it is not picked either: the click goes to its carrier. */
    @Override public boolean isPickable(){return super.isPickable()&&!ParentCarry.hiddenInMouth(this);}
    @Override protected void positionRider(Entity passenger,MoveFunction move){
        if(passenger instanceof YukkuriEntity child&&ParentCarry.riding(this,child)){
            var point=ParentCarry.seat(this,child);
            // No clear seat this tick: the child stays where it last was clear, never inside the carrier's own body.
            if(point==null)point=child.position();
            move.accept(passenger,point.x,point.y,point.z);
        }else super.positionRider(passenger,move);
    }
    public String contactPose(){ return sync().contactPose(); }
    public float contactTurn(){ return sync().contactTurn(); }
    public int contactOperator(){ return sync().contactOperator(); }
    public String hatMotion(){ return sync().hatMotion(); }
    public float hatPhase(){ return sync().hatPhase(); }
    public float hatPhase(float partial){ return sync().hatPhase(partial); }
    public void syncHatMotion(String motion,float phase){ sync().syncHatMotion(motion, phase); }
    public int visibleHairLoss(){ return sync().visibleHairLoss(); }
    public void syncOperation(String pose,float turn){ sync().syncOperation(pose, turn); }
    public void syncOperationOperator(int entityId){ sync().syncOperationOperator(entityId); }
    public void syncOperationAnchor(BlockPos anchor){ sync().syncOperationAnchor(anchor); }
    public BlockPos contactAnchor(){ return sync().contactAnchor(); }
    public void syncOperationWound(UUID wound){sync().syncOperationWound(wound);}
    public UUID contactWound(){return sync().contactWound();}
    public void syncTableTool(String pose){sync().syncTableTool(pose);}
    public String tableTool(){return sync().tableTool();}
    public int visibleWound(){ return sync().visibleWound(); }
    public List<BodyWound> visibleWounds() { return sync().visibleWounds(); }
    public int visibleFilling(){ return sync().visibleFilling(); }
    public void syncBody() { sync().syncBody(); }
    private <T> void setChanged(EntityDataAccessor<T> key, T value) { sync().setChanged(key, value); }
    public int visibleSigns(){ return sync().visibleSigns(); }
    public int visibleColdStiff(){ return sync().visibleColdStiff(); }
    public long coldStiffStartTick(){ return sync().coldStiffStartTick(); }
    public boolean visibleSyndromePrevention() { return sync().visibleSyndromePrevention(); }
    /** Vanilla would reject this hit as a repeat inside the hurt cooldown (LivingEntity.hurt); the body must not analyse it. */
    public boolean repeatHitIgnored(DamageSource source,float amount){ return damage().repeatHitIgnored(source, amount); }
    public float growthScale() { return sync().growthScale(); }
    public int lifeStage() { return sync().lifeStage(); }
    public List<YukkuriView.StalkView> stalks(float partialTick) { return sync().stalks(partialTick); }
    public int broodCount() { return sync().broodCount(); }
    public int broodBornMask() { return sync().broodBornMask(); }
    public float broodProgress() { return sync().broodProgress(); }
    public float broodProgress(float partialTick) { return sync().broodProgress(partialTick); }
    public float broodVariation() { return sync().broodVariation(); }
    public boolean hasSpentStem() { return sync().hasSpentStem(); }
    public float livePregnancyProgress() { return sync().livePregnancyProgress(); }
    public int liveDeliveryTicks() { return sync().liveDeliveryTicks(); }
    public float liveDeliveryTicks(float partialTick) { return sync().liveDeliveryTicks(partialTick); }
    public float stemTicks(float partialTick) { return sync().stemTicks(partialTick); }
    public int liveChildCount() { return sync().liveChildCount(); }
    public float birthChildScale(int index) { return sync().birthChildScale(index); }
    public int liveBornMask() { return sync().liveBornMask(); }
    public YukkuriVariant liveChildVariant(int index) { return sync().liveChildVariant(index); }
    public String liveChildAssetId(int index) { return sync().liveChildAssetId(index); }
    public YukkuriVariant broodVariant(int index) { return sync().broodVariant(index); }
    public void syncFamily() { if(body!=null)body.syncStageHealth();sync().syncFamily(); }
    @Override protected EntityDimensions getDefaultDimensions(Pose pose) {
        if(family==null||subspecies==null||variant==null)return super.getDefaultDimensions(pose);
        var dims = LiveBirthGeometry.bodyDimensions(this,growthScale(),livePregnancyProgress());
        float g = keptGrip(), c = keptClamp();
        if (g > 0.005f || c > 0.005f) {
            float fx = io.github.longshou.mcyukkuri.pose.SqueezeDeform.axisScaleX(g, c);
            float fy = io.github.longshou.mcyukkuri.pose.SqueezeDeform.axisScaleY(g, c);
            float fz = io.github.longshou.mcyukkuri.pose.SqueezeDeform.axisScaleZ(g, c);
            return dims.scale(Math.max(fx, fz), fy);
        }
        return dims;
    }
    @Override public boolean fudgePositionAfterSizeChange(EntityDimensions previous) {
        // Live gestation normally checks the next body at these feet. Explicit scenario changes may still collide.
        if(level().noCollision(this,getBoundingBox()))return true;
        Vec3 before=position();
        GameplayLog.limited(this,"move","resize_started",200,
                "body resize collision search started oldWidth={} width={} oldHeight={} height={} at={}",
                previous.width(),getBbWidth(),previous.height(),getBbHeight(),before);
        long started=System.nanoTime();
        boolean moved=BodyResizeSpace.adjust(this,previous);
        long millis=(System.nanoTime()-started)/1_000_000;
        GameplayLog.limited(this,"move","resize_result",200,
                "body resize collision search finished oldWidth={} width={} elapsedMs={} adjusted={} from={} to={} reason={}",
                previous.width(),getBbWidth(),millis,moved,before,position(),moved?"space_found":"no_free_position");
        return moved;
    }
    @Override public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        sync().onSyncedDataUpdated(key);
    }
    @Override public boolean isBaby() { return lifeStage()!=FamilyLife.Stage.ADULT.ordinal(); }
    @Override
    protected void checkFallDamage(double dy, boolean landed, BlockState surface, BlockPos at) {
        float startle = ExcitedLeak.STARTLED_FALL_DISTANCE;
        if (!landed && !isInWaterOrBubble() && fallDistance < startle && fallDistance - dy >= startle) {
            float dropDist = (float) (fallDistance - dy);
            float intensity = Math.clamp(0.65f + 0.08f * (dropDist - startle), 0.65f, 0.98f);
            mind.senseStimulus(intensity, 0.90f, false, "drop", "drop", 60L);
        }
        super.checkFallDamage(dy, landed, surface, at);
    }
    @Override public boolean causeFallDamage(float distance,float multiplier,DamageSource damage) {
        if (predator != null && predator.breaksFall()) return false;
        return family!=null&&family.awaitingLanding()?false:super.causeFallDamage(childhood.fallingHeight(distance),multiplier*Facilities.landing(Facilities.floor(this)),damage);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        ModRandom.construct(this);
        YukkuriSync.defineSynchedData(builder);
        YukkuriComponents.defineSynchedData(builder);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return PathfinderMob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 10.0)
                .add(Attributes.MOVEMENT_SPEED, Gait.GROUND_ATTRIBUTE)
                .add(Attributes.FLYING_SPEED, Gait.FLIGHT_ATTRIBUTE)
                .add(Attributes.FOLLOW_RANGE, 16.0)
                .add(Attributes.STEP_HEIGHT, 1.0);
    }

    @Override
    protected void registerGoals() {
        kinProtection = new KinProtection(this);
        kinWitness = new KinWitness(this);
        goals = new YukkuriGoals(this, goalSelector);
        goals.registerGoals();
    }

    public KinProtection kinProtection() { return kinProtection; }
    public KinWitness kinWitness() { return kinWitness; }

    // ==== action and tick ====
    /** True while no urgent need, sleep, sedation, lock, meal, panic, labour, breakdown, flight or restraint holds the body. */
    public boolean unoccupied() {
        return isAlive() && !inert() && (body == null || !body.dying()) && !isPanicking() && !isPassenger()
                && !predatorFlying() && !waterDistress().active() && !isCommandPlaying()
                && !operations().active() && !pet().busy() && !mind().nonYukkuri()
                && !family().laboring() && !family().birthDuty()
                && !life().hasUrgentNeed() && !life().isSleeping() && !life().sedated()
                && life().mealTicks() == 0;
    }

    /** Clip-only playback for non-command beats: never fires Interrupt.COMMAND, never clears panic, and refuses while held or distressed. */
    public boolean playAction(String id) { return playAction(id, true); }

    /** As above; {@code voiced} false leaves out the clip's own line, for a beat that brings its line with it. */
    public boolean playAction(String id, boolean voiced) {
        if (level().isClientSide || !isAlive()) return false;
        var action = YukkuriAction.byId(id);
        if (action.isEmpty()) return false;
        YukkuriAction next = action.get();
        if (next != YukkuriAction.IDLE && (inert() || (body != null && body.dying()) || isPanicking()
                || isOnFire() || isInWaterOrBubble() || life().isSleeping() || life().sedated()
                || operations().active())) return false;
        return applyAction(id, next, voiced);
    }

    /** Explicit player/operator command playback: interrupts running activities, stops navigation, and clears panic. */
    public boolean playCommandAction(String id) {
        if (level().isClientSide || !isAlive()) return false;
        var action = YukkuriAction.byId(id);
        if (action.isEmpty()) return false;
        YukkuriAction next = action.get();
        if (next == YukkuriAction.SHELL_RETRACT
                && (!shellRetraction.hasShell() || isInWaterOrBubble() || isOnFire())) return false;
        interrupt(Interrupt.COMMAND);
        panicTicks = 0;
        navigation.stop();
        return applyAction(id, next, true);
    }

    private boolean applyAction(String id, YukkuriAction next, boolean voiced) {
        if (next == YukkuriAction.SHELL_RETRACT
                && (!shellRetraction.hasShell() || isInWaterOrBubble() || isOnFire())) return false;
        long elapsedRetractionTicks = 0;
        if (id.startsWith("anatomy_") && id.endsWith("_retract")) {
            String extension = id.replace("_retract", "_extend");
            if (requestedAction == null || !requestedAction.id().equals(extension)) {
                // Retracting an already hidden part must not reveal its fully extended first frame.
                next = YukkuriAction.IDLE;
            } else {
                double extensionProgress = Mth.clamp((level().getGameTime() - getAnimationStartTick())
                        / (requestedAction.duration() * 20.0), 0.0, 1.0);
                // Both source clips use symmetric smoothstep curves; reverse from the current pose.
                elapsedRetractionTicks = Math.round((1.0 - extensionProgress) * next.duration() * 20.0);
            }
        }
        // A hop this body cannot spring plays as idle (see YukkuriSync#clipFor), so it is no command to hold either.
        requestedAction = next == YukkuriAction.IDLE || next.hops() && BodyAbility.cannotSpring(this) ? null : next;
        setAnimation(next, true);
        sync().animationStart(level().getGameTime() - elapsedRetractionTicks);
        if (next == YukkuriAction.PUFF && voiced) speak("puff");
        return true;
    }

    void setAnimation(YukkuriAction action, boolean restart) { sync().setAnimation(action, restart); }

    /** BodyRoll's supine knock-down clip: holds the animation slot without the command side effects (no interrupt, no panic reset). */
    public void holdKnockdown(YukkuriAction action) {
        requestedAction = action;
        setAnimation(action, true);
    }

    /** Releases the knock-down clip slot when the supine sequence ends or is interrupted. */
    public void releaseKnockdown() {
        if (requestedAction != null && requestedAction.knockdown()) requestedAction = null;
    }

    /** The shell controller samples one existing clip; holding does not restart its inward movement. */
    public void poseShellRetraction(int frame) {
        if(level().isClientSide||!shellRetraction.hasShell()||frame<0)return;
        setAnimation(YukkuriAction.SHELL_RETRACT,false);
        sync().animationStart(level().getGameTime()-frame);
    }

    @Override
    public void tick() {
        super.tick();
        if (!level().isClientSide) {
            sync().syncBodyYaw(yBodyRot);
            sync().syncColdStiff();
            seatUntickedRiders();
        } else sync().tickHatPhase();
        HumanCommerce.tickAnimal(this);
    }

    /** Vanilla seats a rider only on the rider's own tick, so one picked up out of a chunk beyond the simulation (or swung into one at
     *  its edge) would stay where it lay while its carrier walked off, and its carry could never end: she seats that rider herself. */
    private void seatUntickedRiders() {
        for (var rider : getPassengers())
            if (!((ServerLevel) level()).isPositionEntityTicking(rider.blockPosition())) positionRider(rider);
    }

    /** The motor owns the body's facing on the server; the client draws the facing it synchronized, never vanilla's own estimate
     *  (which lags a turn in place by up to 50 degrees, so every braid, mouth and brim point the server chose was drawn turned away). */
    @Override
    protected float tickHeadTurn(float yRot, float animStep) {
        if (!level().isClientSide) {
            // Forward flight faces where the flight control turned it; Motor.flyFacing holds the body when hovering or backing off.
            if (predatorFlying()) return Motor.flightBodyTurn(this) ? animStep : super.tickHeadTurn(yRot, animStep);
            Motor.bodyTurn(this);
            return animStep;
        }
        yBodyRot = sync().bodyYaw();
        return animStep;
    }

    /** Told at once: a body that has just come into the world is drawn before its first tick is over. */
    @Override
    public void setYBodyRot(float yaw) {
        super.setYBodyRot(yaw);
        if (!level().isClientSide) sync().syncBodyYaw(yaw);
    }

    /** Told at once as well: a newborn comes into the world asleep and in the shape it was last drawn in on its way. */
    public void showNewborn(String behavior) {
        setBehavior(behavior);
        setAnimation(EcologyPresentation.action(behavior), true);
        sync().expression("sleep");
    }

    private boolean drivenThisTick;

    /** The motor stepped this body toward a goal this tick: it is its own walk, shown from the first step (not a shove or a slide). */
    public void markDriven() { drivenThisTick = true; }

    @Override
    public void aiStep() {
        if (!level().isClientSide && !crawler()) syncCrawl(false);
        if (!isCrawling()) crawlNudgeX = crawlNudgeZ = 0;
        double movementX = getX(), movementZ = getZ();
        boolean wasDeciding = BodyDriver.deciding();
        BodyDriver.deciding(true);
        try {
            if (!level().isClientSide && isAlive()) {
                status().observeKin();
                if (!inert()) goals.updateInputs();
                groupInteraction.takePush();
                woundComfort().decide();
                peerCues.decide();
                family.carry().yieldToLift();
                family.takeFosterHome();
                family.noticeAftermath();
                kinWitness.tickPending();
                sulkTurn();
                addressTurn();
            }
            super.aiStep();
        } finally { BodyDriver.deciding(wasDeciding); }
        double travelledX = getX() - movementX, travelledZ = getZ() - movementZ;
        if (level().isClientSide) return;
        if (!isAlive()) return;
        species.finishStride(motor.stride.ran(tickCount));
        boolean firstReactionTick = reactionStartedAt == level().getGameTime();
        if (!firstReactionTick && reactionTicks > 0 && --reactionTicks == 0 && reactionAfter != null) {
            var follow = reactionAfter;
            var event = reactionEvent;
            holdEnd = 0; // the clip it followed is over: its follow-up is shown over its own hold
            faceBound = false;
            showReaction(follow, reactionExpression, "");
            setAnimation(follow, true);
            reactionEvent = event;
            faceBound = true;
        }
        if (waitingLine != null && level().getGameTime() >= waitingLine.due()) {
            var due = waitingLine;
            waitingLine = null;
            // Only a cry comes out of a body that has fallen asleep or broken down meanwhile.
            if (due.rank() != SpeechTurn.Rank.URGENT && (life().isSleeping() || body().dying())) lost(due.line(), due.rank(), "muted");
            else {
                nextSpeechMuffled = due.muffled();
                say(due.line(), SpeechMode.DEFERRED, due.deadline());
            }
        }
        if (level().getGameTime() >= speechEnd()) sync().dialogue("");
        if (tickCount % 20 == 0) {
            // A matter ends when it is really over, not when the act about it stops or starts again.
            boolean nobodyInMind = person().fix() == null;
            UUID owner = pet().owner();
            var menace = status().reactions().threat().remembered();
            boolean protectActive = kinProtection.active() || kinWitness.engaged() || status().reactions().threat().responding();
            var feeling = mind.feeling();
            boolean terrorOpen = feeling.kind() == EmotionCourse.Kind.TERROR && !feeling.fading();
            boolean reunionOpen = woundComfort.active() || family.searchingChild();
            boolean spottedOpen = reunionOpen || family.lost();
            speechTiming.clearMatchingMatters(k ->
                    // Its owner is never "a person in mind" (PersonAwareness leaves it out), so nothing holds that matter open.
                    k.startsWith("human:") && (nobodyInMind || owner != null && k.startsWith("human:" + owner + ":"))
                    || k.startsWith("wait_child:") && family.waitChildResolved(k.substring("wait_child:".length()))
                    || k.startsWith("child_search:") && family.childSearchResolved(k.substring("child_search:".length()))
                    || "lost_parent".equals(k) && !family.missesKin()
                    || ("protect".equals(k) || k.startsWith("protect:")) && !protectActive
                            && (menace == null || k.startsWith("protect:") && !k.endsWith(menace.id().toString()))
                    || "shaken_after".equals(k) && !terrorOpen
                    || k.startsWith("spotted:") && !spottedOpen
                    || k.startsWith("reunion:") && !reunionOpen);
        }
        components.tick(ComponentSpec.TickPhase.BEFORE_ALIVE_CHECK);
        if (!isAlive()) return;
        components.tick(ComponentSpec.TickPhase.AFTER_ALIVE_CHECK);
        if (reactionTicks > 0 && reactionEvent.equals("need_tell") && !status().reactions().allowsNeedTell()) cancelReaction();
        // A joy's dance ends the moment a child gets on its body (or any other setting fact comes true), as every dance does.
        if (reactionTicks > 0 && reactionAction == YukkuriAction.RUMP_DANCE && RumpDancer.facts(this).never()) {
            GameplayLog.event(this, "daily", "joy dance ended reason={}", RumpDancer.facts(this).reason());
            cancelReaction();
        }
        boolean faceEnds = life().isSleeping() || body().dying();
        if (faceEnds && !faceQuiet) endFaceHold();
        faceQuiet = faceEnds;
        // A shove or the neighbour-separation shift is contact, not travel: it must not flip a standing clip to the walk.
        boolean driven = drivenThisTick;
        boolean passive = !driven && (motor.contact.recoiling() || motor.contact.pushedThisTick(level().getGameTime()));
        drivenThisTick = false;
        presentation.tick(YukkuriControl.advance(this), travelledX, travelledZ, passive, driven);
        sync().syncHeldItem();
    }

    /** Shell Marisa withdraws where it is instead of fleeing (development plan 4.4). */
    public boolean shellRetracts() {
        return shellRetraction.available();
    }

    private void setBehavior(String behavior) { sync().setBehavior(behavior); }

    // ==== reaction holds ====
    /** The shown reaction is grief over a death (lost newborn, died kin, dying kin): the face is not replaced by another errand. */
    public boolean grieving() {
        return bereaving() || reactionTicks > 0 && (reactionEvent.equals("family_died") || reactionEvent.equals("kin_dying")
                || reactionEvent.equals("stem_detached") || reactionEvent.equals("owner_died"));
    }

    public boolean bereaving() { return reactionTicks > 0 && reactionEvent.equals("birth_lost"); }

    /**
     * A death in the family before its eyes (a newborn lost at birth, a kin dying in sight): depth follows {@link Bonds#closeness}
     * via {@link EmotionCourse.GriefBand}: deep bonds play the full bereaved clip + grief course; brief bonds droop briefly and enter
     * a short easing-only sadness; cold survivors react with brief distaste/hmph and no grief course (letting stench drive them off).
     */
    public void bereave(EmotionEvent loss, UUID lost, BlockPos where) {
        bereave(loss, lost, where, false);
    }

    /** Same as {@link #bereave(EmotionEvent, UUID, BlockPos)}, with {@code tortured} amplifying the emotional blow when witnessed. */
    public void bereave(EmotionEvent loss, UUID lost, BlockPos where, boolean tortured) {
        if (level().isClientSide) return;
        component(YukkuriComponents.MOUTH).spitForAlarm("bereave");
        UUID lostPartner = null;
        if (lost != null && level() instanceof ServerLevel server) {
            var person = FamilyData.get(server).person(lost);
            if (person != null) lostPartner = person.partner();
        }
        float closeness = Bonds.closeness(this, lost, lostPartner);
        float jitter = EmotionCourse.GriefBand.jitter(getUUID(), lost);
        var band = EmotionCourse.GriefBand.classify(closeness, jitter);
        if (band == EmotionCourse.GriefBand.COLD) {
            var cold = Facts.of("kin_died_cold").band(life.personality().friendliness() + jitter * 10f < 15f ? "sour" : "plain");
            Performances.play(this, "anger.kin_died_cold", cold);
            GameplayLog.event(this, "emotion", "bereave band=cold closeness={} face={} lost={}",
                    Math.round(closeness * 100) / 100f, Performances.face("anger.kin_died_cold", cold), lost);
            return;
        }
        float bond = Bonds.bondStrength(this, lost, lostPartner);
        float livingBy = switch (lost == null ? io.github.longshou.mcyukkuri.mind.GriefVow.Lost.OTHER : Bonds.lostRelation(this, lost, lostPartner)) {
            case PARTNER, MOTHER, FATHER -> 1.15f;
            case CHILD -> 1.0f;
            case OTHER -> .85f;
        };
        float tortureMult = tortured ? 1.45f : 1f;
        String eventId = lost == null ? null : GriefMath.kinLossId(lost);
        String act = loss == EmotionEvent.BIRTH_LOSS ? "birth_lost" : "family_died";
        if (band == EmotionCourse.GriefBand.BRIEF) {
            Performances.play(this, "sad.kin_died_brief", Facts.of("kin_died_brief"));
            var felt = mind.emotionalBlow(bond, livingBy, tortureMult, 1f, false, act, eventId, null);
            mind.feeling().mourn(lost, where);
            GameplayLog.event(this, "emotion", "bereave band=brief closeness={} bond={} felt={} tortured={} lost={}",
                    Math.round(closeness * 100) / 100f, Math.round(bond * 100) / 100f, Math.round(felt.felt() * 10) / 10f, tortured, lost);
            return;
        }
        startReaction("surprise", "birth_lost", 100, FaceRules.Tier.MEDIUM, 100, presentation.lead("surprise"));
        faceBound = true;
        mind.emotionalBlow(bond, livingBy, tortureMult, 1f, false, act, eventId, null);
        sayAfter(asked("family_died", null, 0, null, null), 32);
        mind.feeling().mourn(lost, where);
    }

    /** A reaction whose line is spoken after a delay. */
    public void showReactionDelayed(String expression, String event, int ticks, int speechDelayTicks) {
        if (level().isClientSide || !displaces(FaceRules.Tier.ofTicks(ticks), urgent(event), false, false, expression)) return;
        startReaction(expression, event, ticks);
        sayAfter(asked(event, null, 0, null, null), speechDelayTicks);
    }

    /** How a deferred line ended: the tick it was spoken ({@code -1} when the face's hold ended before the speech gap opened), the face
     *  hold's end and whether it was said. */
    public record DeferredLine(long tick, long holdEnd, boolean spoken) {}

    /**
     * A face (with a clip, if one is given) shown now, and its line deferred to the first tick the shared speech clock opens a gap for
     * it, while the face's hold still runs: a beat that must be heard waits instead of losing its line. {@code clipTicks} is the clip's
     * own run (unused without a clip). The line is left unsaid only when the hold ends before the gap does. Returns whether the face was
     * shown; every outcome of the line goes to {@code ended}.
     */
    public boolean showWithDeferredLine(YukkuriAction clip, int clipTicks, String face, String line, FaceRules.Tier tier,
                                        int priorityFloor, java.util.function.Consumer<DeferredLine> ended) {
        return showWithDeferredLine(clip, clipTicks, face, line, tier, priorityFloor, null, ended);
    }

    /** As above, picking the deferred line in {@code style} when non-null. */
    public boolean showWithDeferredLine(YukkuriAction clip, int clipTicks, String face, String line, FaceRules.Tier tier,
                                        int priorityFloor, String style, java.util.function.Consumer<DeferredLine> ended) {
        return showWithDeferredLine(clip, clipTicks, face, line, tier, priorityFloor, style, 0, ended);
    }

    /** As above, for a line said to {@code listener}. */
    public boolean showWithDeferredLine(YukkuriAction clip, int clipTicks, String face, String line, FaceRules.Tier tier,
                                        int priorityFloor, String style, Entity listener, java.util.function.Consumer<DeferredLine> ended) {
        return showWithDeferredLine(clip, clipTicks, face, line, tier, priorityFloor, style, 0, listener, ended);
    }

    /** A timed exchange may leave room for a transition or another speaker before its own line. */
    public boolean showWithDeferredLine(YukkuriAction clip, int clipTicks, String face, String line, FaceRules.Tier tier,
                                        int priorityFloor, String style, long notBefore, java.util.function.Consumer<DeferredLine> ended) {
        return showWithDeferredLine(clip, clipTicks, face, line, tier, priorityFloor, style, notBefore, null, ended);
    }

    private boolean showWithDeferredLine(YukkuriAction clip, int clipTicks, String face, String line, FaceRules.Tier tier, int priorityFloor,
                                         String style, long notBefore, Entity listener, java.util.function.Consumer<DeferredLine> ended) {
        if (level().isClientSide) return false;
        int hold = personalHold(tier, face);
        long now = level().getGameTime(), due = Math.max(notBefore, nextSpeech(priorityFloor, listener, now + hold - 2)) + 2;
        boolean fits = due <= now + hold;
        if (!displaces(tier, urgent(line), clip != null, fits, face)) return false;
        // The clip owns the reaction ticks, the face its whole hold. Only a timed beat keeps its event over the clip.
        startReaction(face, fits && (clip == null || notBefore != 0) ? line : "", clip == null ? hold : clipTicks, tier, hold, presentation.lead(face));
        reactionAction = clip;
        var asked = asked(line, style, priorityFloor, listener,
                spoken -> ended.accept(new DeferredLine(fits ? level().getGameTime() : -1, now + hold, spoken)));
        if (fits) keepWaiting(new WaitingLine(asked, rank(asked), due, Math.min(now + hold, due + SpeechTurn.MAX_WAIT), due + expectedTicks(asked)), "superseded");
        else lost(asked, rank(asked), "hold");
        return true;
    }

    /** Yield only this beat's look to a new activity, without cutting its voice (heard now or still waiting for its turn) or an intervening reaction. */
    public boolean releaseReaction(String event) {
        if (!faceHeld() || !reactionEvent.equals(event)) return false;
        if (waitsToSay(event)) releasedLine = waitingLine.line().number();
        reactionTicks = 0;
        endFaceHold();
        return true;
    }

    /** Yield only a held performance row's look (such as a silent lane courtesy notice) to a new activity. */
    public boolean releasePerformance(String entry) {
        if (!faceHeld() || !reactionEntry.equals(entry)) return false;
        reactionTicks = 0;
        reactionMoment = "";
        reactionEntry = "";
        endFaceHold();
        return true;
    }

    public void showNeedTell(YukkuriAction action, String face, int ticks) {
        startReaction(face, "need_tell", ticks);
        reactionAction = action;
        decorate(); // a need tell is an ambient cue: a hunting predator keeps its hunt face over its hunger tell
    }

    public boolean hasReaction() { return reactionTicks > 0 && !reactionEvent.equals("need_tell"); }
    /** Called from a goal before aiStep decrements the timer and publishes this tick's pose.
     *  Only the owner of the outgoing clip may hand off early, never across an authored follow-up. */
    public boolean finishingReaction(YukkuriAction clip) {
        return reactionTicks == 1 && reactionAction == clip && reactionAfter == null
                && reactionStartedAt != level().getGameTime();
    }
    /** A reaction face is still being held (not an ambient need tell): an ambient cue must wait for it to finish. */
    public boolean faceHeld() { return !reactionDecorative && level().getGameTime() < holdEnd; }
    /** Logs one beat of a performance (its line event, {@code ""} for none) with the face the body really shows for it. */
    public void beat(String name, String line) { beat(name, line, ""); }
    /** As above, the log line closing with {@code detail}. */
    public void beat(String name, String line, String detail) { presentation.note(name, line, detail); }
    /** Whether a beat of its own still waits for its face to settle. */
    public boolean beatPending() { return presentation.beatPending(); }
    /** The last beat of a stiff body that leaves the world this tick (see PresentationArbiter#noteLast). */
    public void beatLast(String name, String line) { presentation.noteLast(name, line); }
    /** The body has just taken a hit: it shows the hit face at once (see PresentationArbiter#struck). */
    int struckBeat(boolean wound) { return presentation.struck(wound); }

    /**
     * A fright it saw or heard (the shared perception, through a fresh fright in its mind) interrupts what it is doing: its current
     * action holds still for a span of its own character (the timid longer, holds.json {@code flinch}) while it flinches with the
     * startle clip, then goes on or yields to whatever the fright makes it do. Whatever it holds stays held. Only a body standing on
     * the ground or on a host flinches: not asleep, held, carried, in water, in the air, already fleeing, broken or past feeling.
     */
    public void flinch() {
        var at = Attach.of(this);
        boolean standing = at instanceof AttachState.OnHost || at instanceof AttachState.Free free && !free.inWater() && onGround();
        if (level().isClientSide || !standing || life.isSleeping() || coldStiff() || mind.active() || body().dying()
                || operations().active() || predatorFlying() || isPanicking() || fleeing()) return;
        var p = life.personality();
        int span = FaceRules.flinchSpan(FaceRules.lean(FaceRules.Mood.FEAR, p.attachment(), p.selfControl(), p.boldness(), p.friendliness()),
                getUUID().hashCode());
        if (motor().flinch(span)) GameplayLog.event(this, "presentation", "flinch span={} action={}", span, motor().current().id());
    }
    private long heedUntil;
    /** Spoken to by its owner while bolting: it cannot stop to answer, so the flight shows a startle for a moment (PresentationArbiter). */
    public void heed() {
        heedUntil = level().getGameTime() + YukkuriAction.STARTLE.durationTicks();
        GameplayLog.event(this, "presentation", "heeds owner while panicking until={}", heedUntil);
    }
    public boolean heeding() { return level().getGameTime() < heedUntil; }
    /** A very good meal pulls the mood up for a while and speeds its climb out of a low (mind/MindMood#relish). */
    public void relish(float cause) { mind.mood().relish(cause); }
    /** The lead-in a beat opening on {@code face} needs before it starts ("": it opens as authored; PresentationArbiter#lead). */
    public String crossingLead(String face) { return presentation.lead(face); }
    /** The gladdest face a glad beat opening on {@code want} may show now: {@code want}, or a quieter smile the mood admits (PresentationArbiter#gladFace). */
    public String gladFace(String want) { return presentation.gladFace(want); }
    private YukkuriAction reactionAction, reactionAfter;
    private long reactionStartedAt = -1;
    private long lastSulkStart = Long.MIN_VALUE;
    private UUID reactionListenerId;
    private UUID speechListenerId;
    private UUID addressLookTarget;
    private long addressLookUntil;
    private final MotorOwner addressFace = new MotorOwner() {
        @Override public String ownerId() { return "address"; }
        @Override public boolean active() { return motor.current() instanceof Face; }
        @Override public boolean yields() { return true; }
    };

    private static boolean purposefulTurnAwayFace(String face) {
        return "ashamed".equals(face) || "sulk".equals(face) || "pout".equals(face);
    }

    private static boolean sidePressClip(String clip) {
        return PairContact.Pose.LEFT.clip().equals(clip) || PairContact.Pose.RIGHT.clip().equals(clip);
    }

    private boolean canFaceAddressee(boolean wantBodyTurn) {
        String anim = getAnimationId();
        String ownerId = motor.owner() == null ? "" : motor.owner().ownerId();
        boolean physicalLock = coldStiff() || mind.active() || body().dying() || life.isSleeping()
                || operations().active() || isPassenger() || Pin.heldTicks(this) >= 0 || ParentCarry.predatorHeldTicks(this) >= 0;
        boolean fleeingOrPanicking = isPanicking() || fleeing() || runningGait(getBehaviorId());
        boolean purposefulAway = YukkuriAction.SULK.id().equals(anim) || YukkuriAction.SHY.id().equals(anim)
                || purposefulTurnAwayFace(presentedFace())
                || "sulk".equals(ownerId) || "nest_sulk".equals(ownerId) || "feed_refusal".equals(ownerId);
        boolean moving = predatorFlying() || getNavigation() instanceof YukkuriGroundNavigation g && g.walking();
        boolean motorFree = motor.current() == null || motor.owner() == addressFace;
        return FaceRules.shouldFaceAddressee(physicalLock, fleeingOrPanicking, purposefulAway, sidePressClip(anim),
                BodyAbility.of(this).turnRate() > 0, moving, motorFree, wantBodyTurn);
    }

    private boolean activeLookOverride() {
        return danger().nearbyDangerSpot(10.0) != null || Behaviors.THREAT_WATCH.equals(getBehaviorId());
    }

    private Entity resolveAddressTarget(ServerLevel server) {
        long now = level().getGameTime();
        if (now >= speechEnd()) speechListenerId = null;
        if (now >= addressLookUntil) addressLookTarget = null;
        UUID targetId = now < speechEnd() && speechListenerId != null ? speechListenerId
                : reactionTicks > 0 && reactionListenerId != null ? reactionListenerId
                : addressLookTarget;
        if (targetId == null) return null;
        Entity target = server.getEntity(targetId);
        if (target == null || !target.isAlive() || target == this) return null;
        double distSq = distanceToSqr(target);
        return distSq > 0.04 && distSq <= 24.0 * 24.0 ? target : null;
    }

    /** Whether {@link #addressTurn} owns head look this tick; idle look goals must yield so two writers never alternate. */
    public boolean holdingAddressLook() {
        return level() instanceof ServerLevel server
                && FaceRules.lookOwner(!canFaceAddressee(false), activeLookOverride(), resolveAddressTarget(server) != null)
                == FaceRules.LookOwner.ADDRESS;
    }

    /** True while a non-address, non-idle goal look owns head look; idle look goals and address turns must yield. */
    public boolean activeGoalLook() {
        return getLookControl() instanceof YukkuriLookControl look && look.activeGoalLook();
    }

    public void lookAtAddress(Entity target) {
        if (getLookControl() instanceof YukkuriLookControl look) look.setAddressLookAt(target, 30, 30);
        else getLookControl().setLookAt(target, 30, 30);
    }

    /** Turns/holds look (and body when standing free) toward whoever this body is speaking to, reacting to, or acknowledging. */
    private void addressTurn() {
        if (!(level() instanceof ServerLevel server)) return;
        Entity target = resolveAddressTarget(server);
        if (FaceRules.lookOwner(!canFaceAddressee(false), activeLookOverride() || activeGoalLook(), target != null) != FaceRules.LookOwner.ADDRESS) {
            if (activeGoalLook() && motor.current() instanceof Face && motor.owner() == addressFace)
                motor.cancel(addressFace, "goal_look");
            return;
        }
        lookAtAddress(target);
        if (!canFaceAddressee(true) || motor.goalTurnedRecently()) return;
        float yaw = SurfaceApproach.yaw(position(), target.position());
        if (Math.abs(Mth.wrapDegrees(yaw - yBodyRot)) <= Face.FACE_ARRIVED) return;
        if (motor.current() instanceof Face existing && motor.owner() == addressFace
                && Math.abs(Mth.wrapDegrees(yaw - existing.target())) <= 8f) return;
        motor.run(addressFace, new Face(yaw));
    }

    /** Receiver-side answer when addressed aloud and perceived: turns to look at the speaker if free. */
    void acknowledgeAddress(YukkuriEntity speaker) {
        if (speaker == this || !speaker.isAlive() || !Senses.awake(this) || !canFaceAddressee(false)) return;
        if (fighting() || predator().pressingHunt() || grieving() || life.mealTicks() > 0 || reactionTicks > 0 || faceHeld() || speaking()) return;
        addressLookTarget = speaker.getUUID();
        addressLookUntil = level().getGameTime() + 40;
        if (!activeLookOverride() && !activeGoalLook()) lookAtAddress(speaker);
        GameplayLog.limited(this, "social", "addressed_look:" + speaker.getUUID(), 100,
                "looked at speaker from={} dist={}", speaker.getUUID(), Math.round(distanceTo(speaker) * 10) / 10.0);
    }

    private static boolean operationAllowsReaction(OperationLife.Pose pose) {
        return switch (pose) {
            case RUB, LIFT, PIN, FIXED, WRAPPED, HOOK, VIBRATE, BOX, GRIP, SLIDE -> true;
            default -> false;
        };
    }

    private static boolean isWakeEvent(String semantic, String dialogue) {
        return semantic.endsWith(".wake") || "wake".equals(dialogue) || "awake".equals(dialogue);
    }

    /** Turns the body smoothly away via shared {@link io.github.longshou.mcyukkuri.motor.action.Face} once per sulk clip start. */
    private void sulkTurn() {
        if (!YukkuriAction.SULK.id().equals(getAnimationId())) return;
        long start = getAnimationStartTick();
        if (start == lastSulkStart) return;
        lastSulkStart = start;
        UUID fromId = Behaviors.MEAL_GRUDGE.equals(getBehaviorId()) ? life.swallowGiver() : reactionListenerId;
        Entity from = fromId != null && level() instanceof ServerLevel server ? server.getEntity(fromId) : null;
        io.github.longshou.mcyukkuri.motor.action.Face.turnAway(this, from, 150f, "sulk");
    }
    public YukkuriAction reactionAction() { return reactionTicks > 0 ? reactionAction : null; }
    public boolean reactingTo(String event) { return reactionTicks > 0 && reactionEvent.equals(event); }
    public String reactionEvent() { return reactionTicks > 0 ? reactionEvent : ""; }
    /** The row a semantic performance selected for the running reaction ("" when the dialogue event chooses it). */
    public String reactionMoment() { return reactionTicks > 0 ? reactionMoment : ""; }
    /** The performance entry of the running reaction or of the hold it leaves ("" when none chose it). */
    public String reactionEntry() { return reactionEntry; }
    /** The face the body shows or is about to show: a running reaction's own face, else the face published last. */
    public String presentedFace() { return reactionTicks > 0 && !reactionExpression.isEmpty() ? reactionExpression : getExpressionId(); }
    /** The face the body really shows when {@code face} is requested (a predator never shows a puffed-cheek face). */
    public String visibleFace(String face) { return sync().visible(face); }
    /** Whether a beat opening on {@code face} could start now as authored: no crossing to bridge and within the mood's reach. */
    public boolean canShowFace(String face) { return presentation.admits(face); }
    /** {@link #canShowFace}, and the face shown before it has been held long enough to read. */
    public boolean faceReady(String face) { return presentation.ready(face); }

    /** The reaction slot's own face, when the precedence order would show it (an ambient one yields to a declared activity face or a real water distress). */
    private String reactionFace() {
        if (reactionTicks <= 0 || reactionExpression.isEmpty()
                || reactionDecorative && strongFace()) return "";
        if (reactionMoment.isEmpty()) return onsetHandover(leadFace(reactionExpression));
        String clip = Moments.clip(reactionMoment);
        long now = level().getGameTime();
        // A row's lead-in runs on the reaction's own clock (its clip restarted with it); an authored row follows the clip it plays.
        float elapsed = Moments.lead(reactionMoment) > 0 ? Math.max(0, now - reactionStartedAt)/20f
                : clip.equals(getAnimationId()) ? Math.max(0, now-getAnimationStartTick())/20f : 0;
        return onsetHandover(Moments.face(reactionMoment, elapsed, reactionExpression));
    }

    /** The tick the moment {@code id} started: a row with a lead-in on its reaction's clock, any other on its clip's. */
    public long momentStart(String id) {
        return reactionTicks > 0 && id.equals(reactionMoment) && Moments.lead(id) > 0 ? reactionStartedAt : getAnimationStartTick();
    }

    /** The face of the reaction's lead-in while it stands ({@link #reactionLead}), else {@code face}. */
    private String leadFace(String face) {
        long at = level().getGameTime() - reactionStartedAt;
        for (var step : reactionLead) {
            if (at < step.ticks()) return step.face();
            at -= step.ticks();
        }
        return face;
    }

    /** Whether the active reaction, linger hold, or moment row is still inside its admit-time lead-in before its own face begins. */
    private boolean inLead() {
        if (reactionStartedAt < 0) return false;
        long at = level().getGameTime() - reactionStartedAt;
        if (at < 0) return false;
        if (!reactionMoment.isEmpty() && reactionTicks > 0) {
            int lead = Moments.leadTicks(reactionMoment);
            return lead > 0 && at < lead;
        }
        if (reactionTicks <= 0 && level().getGameTime() >= holdEnd) return false;
        int lead = 0;
        for (var step : reactionLead) lead += step.ticks();
        return lead > 0 && at < lead;
    }

    /**
     * Rule 2: an onset face (transitions.json onset: surprise, startle) shown by a reaction lasts only its short opening (10-20 ticks);
     * after that the slot offers nothing, so the arbiter hands over to the running course's sustained stage face or back to the face
     * before it. A reaction never holds an onset face for seconds; the authored startle motion and the hold clock are untouched.
     */
    private String onsetHandover(String face) {
        if (face.isEmpty()) return face;
        long started = reactionStartedAt < 0 ? level().getGameTime() : reactionStartedAt;
        return FaceRules.afterOnset(face, level().getGameTime() - started);
    }

    /**
     * Something takes this body's whole heart right now: a flight, a stand for its food or home, the search for its missing young, a reunion
     * or a comforting, a grief, rage or terror at work. Everyday lines and manners ({@link NativeDialogue#everyday}) wait until it is over.
     */
    public boolean strongMoment() {
        var feeling = mind.feeling();
        return isPanicking() || fleeing() || body.dying() || woundComfort.active() || family.searchingChild() || family.regained() != null
                || homeTerritory().active() || family.laboring() || waterDistress().active() || mind.nonYukkuri()
                || body.condition().needsPainExpression()
                || feeling.kind() != null && feeling.kind() != EmotionCourse.Kind.JOY && !feeling.fading();
    }

    /** A face the body's real state declares over an ambient flourish: what it is doing right now, or the water it is in. */
    private boolean strongFace() { return !activityFace().isEmpty() || waterDistress().active(); }

    /** The face a finished reaction still holds until its hold ends; after it the background face shows, within the body's mood. */
    private String lingerFace() {
        if (reactionTicks > 0 || level().getGameTime() >= holdEnd) return "";
        return onsetHandover(leadFace(holdFace));
    }

    public boolean waitsToSay(String event) { return waitingLine != null && waitingLine.line().event().equals(event); }

    /** A new walk or a successful arrival ends any complaint still waiting for a gap in speech. */
    public void resumeTrip() {
        if (!waitsToSay("lane_giveup")) return;
        endWaiting("trip_resumed");
        if (reactionAction == YukkuriAction.SULK || reactionAction == YukkuriAction.DROOP || reactionAction == YukkuriAction.MOOD_FLICK)
            cancelReaction();
    }

    public void cancelReaction() {
        if (waitingLine != null && waitingLine.rank() != SpeechTurn.Rank.URGENT) endWaiting("reaction_ended");
        reactionTicks = 0;
        reactionMoment = "";
        reactionEntry = "";
        endFaceHold();
        reactionAction = reactionAfter = null;
    }

    /** The hold ends now, and nothing guards the next face. */
    private void endFaceHold() {
        holdEnd = 0;
        holdFace = "";
        reactionLead = List.of();
        faceBound = false;
        reactionReflex = false;
        if (reactionTicks > 0) reactionExpression = "";
    }

    // ==== reaction api ====
    /** Publish an admitted paired beat on its shared tick, even if this body already took its AI turn.
     *  A deferred line can be accepted without its clip. Never displace the action that actually won. */
    public void publishReactionStart(YukkuriAction clip, boolean restart) {
        if (reactionAction() != clip) return;
        reactionStartedAt = level().getGameTime();
        setAnimation(clip, restart);
    }

    /** An ordinary reaction pose. Movement, active contact and danger can still take priority. */
    public boolean showReaction(YukkuriAction action, String expression, String dialogue) {
        return showReaction(action, expression, dialogue, (Entity) null);
    }

    /** An ordinary reaction pose whose line is addressed to {@code listener} via {@link SpeechAddress}. */
    public boolean showReaction(YukkuriAction action, String expression, String dialogue, Entity listener) {
        int clipTicks = Math.max(1, (int) Math.ceil(action.duration() * 20));
        if (level().isClientSide || !displaces(FaceRules.Tier.ofTicks(clipTicks), urgent(dialogue), true, false, expression)) return false;
        startReaction(expression, dialogue, clipTicks);
        reactionListenerId = listener == null ? null : listener.getUUID();
        speakTo(reactionEvent, listener);
        reactionAction = action;
        return true;
    }

    /** A clip of {@code clipTicks} with a face of the given tier: the clip owns the reaction ticks, the face's hold goes on after it. */
    public boolean showReaction(YukkuriAction action, String expression, String dialogue, int clipTicks, FaceRules.Tier tier) {
        return showReaction(action, expression, dialogue, clipTicks, tier, null);
    }

    /** A clip reaction whose line is addressed to {@code listener} via {@link SpeechAddress}. */
    public boolean showReaction(YukkuriAction action, String expression, String dialogue, int clipTicks, FaceRules.Tier tier, Entity listener) {
        return showReaction(action, expression, dialogue, clipTicks, tier, listener, null);
    }

    /** A clip reaction whose line is picked in {@code style} when non-null and addressed to {@code listener}. */
    public boolean showReaction(YukkuriAction action, String expression, String dialogue, int clipTicks, FaceRules.Tier tier, Entity listener, String style) {
        if (level().isClientSide || !displaces(tier, urgent(dialogue), true, false, expression)) return false;
        startReaction(expression, dialogue, clipTicks, tier, personalHold(tier, expression), presentation.lead(expression));
        reactionListenerId = listener == null ? null : listener.getUUID();
        sayNow(asked(reactionEvent, style, 0, listener, null));
        reactionAction = action;
        return true;
    }

    /** A reaction with a timed line at the start of the clip. */
    public void showReactionCue(YukkuriAction action, String expression, String event) {
        if (level().isClientSide || !displaces(FaceRules.Tier.ofTicks(action.durationTicks()), urgent(event), true, false, expression)) return;
        startReaction(expression, event, action.durationTicks());
        reactionAction = action;
        speakCue(event);
    }

    /**
     * A decorative reaction (an ambient flourish, never the body's answer to what happened to it): dropped, face and line, while an activity face is
     * declared, and its face yields if one is declared later. Returns whether it was published.
     */
    public boolean showAmbient(String expression, String dialogue, int ticks) {
        if (ambientDropped(expression) || !presentation.admits(expression)) return false;
        if (level().isClientSide || !displaces(FaceRules.Tier.ofTicks(ticks), urgent(dialogue), false, false, expression)) return false;
        startReaction(expression, dialogue, ticks);
        speak(reactionEvent);
        decorate(); // only a signal's face lingers through its line
        return true;
    }

    /** As {@link #showAmbient(String, String, int)}, as a clip with a timed line at its start. */
    public boolean showAmbientCue(YukkuriAction action, String expression, String event) {
        if (ambientDropped(expression) || !presentation.admits(expression) || level().isClientSide
                || !displaces(FaceRules.Tier.ofTicks(action.durationTicks()), urgent(event), true, false, expression)) return false;
        showReactionCue(action, expression, event);
        decorate();
        return true;
    }

    /** A decorative reaction never repaints a declared activity face or a real water distress and never replaces a signal reaction that is
     *  still running; one that would need a lead-in to open (a crossing, or out of the mood's reach) is a refused flourish and adds nothing. */
    private boolean ambientDropped(String expression) {
        boolean signalRunning = reactionTicks > 0 && !reactionDecorative;
        if (!signalRunning && !strongFace()) return false;
        GameplayLog.limited(this, "face", "ambient_dropped", 200, "ambient_dropped face={} activity={} running={}", expression, activityFace(),
                signalRunning ? reactionEvent + "/" + reactionExpression : "none");
        return true;
    }

    /** A newborn's first wake after it landed (the first_wake clip and its first greeting). */
    public boolean firstWaking() { return reactionTicks > 0 && "newborn".equals(reactionEvent); }
    /** A reaction and its line; while a held one runs it is dropped, unless it is pain or danger ({@link #forceReaction}).
     *  An empty or {@code null} dialogue is a face-only reaction: it shows the face and says nothing. */
    public boolean showReaction(String expression, String dialogue, FaceRules.Tier tier) {
        return showReaction(expression, dialogue, tier, null);
    }
    /** A reaction whose line is addressed to {@code listener} via {@link SpeechAddress}. */
    public boolean showReaction(String expression, String dialogue, FaceRules.Tier tier, Entity listener) {
        return showReaction(expression, dialogue, tier, listener, null);
    }
    /** A reaction whose line is picked in {@code style} when non-null and addressed to {@code listener}. */
    public boolean showReaction(String expression, String dialogue, FaceRules.Tier tier, Entity listener, String style) {
        if (level().isClientSide || !displaces(tier, urgent(dialogue), false, false, expression)) return false;
        // Topping up an active face-only reaction with the same face extends its hold without restarting its admit-time lead-in.
        if ((dialogue == null || dialogue.isEmpty()) && reactionEvent.isEmpty()
                && reactionAction == null && reactionAfter == null && reactionMoment.isEmpty()
                && !reactionDecorative && expression != null && expression.equals(holdFace)
                && (reactionTicks > 0 || level().getGameTime() < holdEnd)) {
            int hold = personalHold(tier, expression);
            reactionExpression = expression;
            reactionTicks = Math.max(reactionTicks, hold);
            faceTier = tier;
            holdEnd = Math.max(holdEnd, level().getGameTime() + hold);
            return true;
        }
        forceReaction(expression, dialogue, tier, listener, style);
        return true;
    }
    /** A reaction whose line uses a pre-settled {@code tone} (never re-derived in DialogueStyle.preferences) and is addressed to {@code listener}. */
    public boolean showReactionTone(String expression, String dialogue, FaceRules.Tier tier, Entity listener, String tone) {
        if (level().isClientSide || !displaces(tier, urgent(dialogue), false, false, expression)) return false;
        int hold = personalHold(tier, expression);
        startReaction(expression, dialogue, hold, tier, hold, presentation.lead(expression));
        reactionListenerId = listener == null ? null : listener.getUUID();
        sayNow(asked(reactionEvent, null, tone, 0, listener, null));
        return true;
    }
    /** A reaction that ends any held one (pain, danger, panic); its line is spoken, or nothing when it has none
     *  ({@code ""} or {@code null}, the entry callers use for a face-only reaction). */
    public void forceReaction(String expression, String dialogue, FaceRules.Tier tier) {
        forceReaction(expression, dialogue, tier, null, null);
    }
    /** A forced reaction whose line is addressed to {@code listener} via {@link SpeechAddress}. */
    public void forceReaction(String expression, String dialogue, FaceRules.Tier tier, Entity listener) {
        forceReaction(expression, dialogue, tier, listener, null);
    }
    /** A forced reaction whose line is picked in {@code style} when non-null and addressed to {@code listener}. */
    public void forceReaction(String expression, String dialogue, FaceRules.Tier tier, Entity listener, String style) {
        if (level().isClientSide) return;
        int hold = personalHold(tier, expression);
        startReaction(expression, dialogue, hold, tier, hold, presentation.lead(expression));
        reactionListenerId = listener == null ? null : listener.getUUID();
        sayNow(asked(reactionEvent, style, 0, listener, null));
    }
    /** A selected presentation row: a looped clip stays for the individual's hold, a one-shot clip plays its length and the face holds
     *  the row's tier; the line is the separate dialogue event and the row is the authority the arbiter shows. A row already admitted
     *  with its lead-in (Performances#play) plays it first on its own clock, its clip restarted with it, and holds the lead's ticks longer. */
    public boolean showPerformance(String semantic, String moment, String face, String dialogue, Entity listener,
                                   java.util.function.Consumer<Boolean> onSpoken, int priorityFloor, int speechDelay) {
        return showPerformance(semantic, moment, face, dialogue, listener, onSpoken, priorityFloor, speechDelay, "", "", "");
    }

    /** A selected presentation row with an optional pre-settled {@code tone} handed unchanged to dialogue selection. */
    public boolean showPerformance(String semantic, String moment, String face, String dialogue, Entity listener,
                                   java.util.function.Consumer<Boolean> onSpoken, int priorityFloor, int speechDelay, String tone) {
        return showPerformance(semantic, moment, face, dialogue, listener, onSpoken, priorityFloor, speechDelay, tone, "", "");
    }

    /** A selected presentation row carrying settled {@code tone} plus episode {@code reason} and {@code phase} for the speech matter gate. */
    public boolean showPerformance(String semantic, String moment, String face, String dialogue, Entity listener,
                                   java.util.function.Consumer<Boolean> onSpoken, int priorityFloor, int speechDelay,
                                   String tone, String reason, String phase) {
        if (level().isClientSide) return false;
        boolean decorative = Moments.decorative(moment);
        if (decorative && ambientDropped(face)) return false;
        boolean forced = Moments.force(moment);
        boolean isUrgent = urgent(dialogue);
        boolean hasLine = dialogue != null && !dialogue.isEmpty();
        long nowTick = level().getGameTime();
        boolean bodyLocked = coldStiff() || mind().active() || body().dying() && !isUrgent
                || !PresentationArbiter.pinnedState(this).isEmpty() && !isUrgent
                || operations().active() && !operationAllowsReaction(operations().pose());
        boolean mouthBlocked = hasLine && !isUrgent && mouthObstructed() && !"greet_mouth_full".equals(dialogue);
        boolean blockedQueue = hasLine && !isUrgent && waitingLine != null
                && !SpeechTurn.Rank.of(Math.max(priorityFloor, NativeDialogue.priority(dialogue)), false, ownerLine(), humanRelation(listener) != null)
                        .replaces(waitingLine.rank());
        if (!FaceRules.canBeginRow(forced, isUrgent, ownerLine(), bodyLocked,
                life().isSleeping() && !isWakeEvent(semantic, dialogue), life().activeEatingMouth(),
                mouthBlocked, hasLine, nowTick < speechEnd(), blockedQueue, mind().muted())) return false;
        var tier = FaceRules.Tier.valueOf(Moments.hold(moment));
        if (!forced && (Moments.milestone(semantic) ? !milestoneAdmitted() || !isUrgent && !presentation.beatFloorServed(face)
                : !displaces(tier, isUrgent, true, false, face))) return false;
        int ticks = Moments.ticks(moment);
        int lead = Moments.leadTicks(moment);
        int hold = decorative ? ticks : personalHold(tier, face, moment) + lead;
        if (!decorative) ticks = Moments.ticks(moment, Moments.loop(moment) ? hold : ticks);
        startReaction(face, dialogue, ticks, tier, hold, List.of());
        reactionListenerId = listener == null ? null : listener.getUUID();
        // Once a one-shot row has played, the hold goes on in the face it ended on (not snapping back to its opening one).
        if (!decorative && !Moments.loop(moment)) holdFace = Moments.face(moment, Moments.duration(moment), face);
        reactionMoment = moment;
        reactionEntry = semantic;
        if (!Moments.clip(moment).equals(YukkuriAction.IDLE.id()))
            reactionAction = YukkuriAction.byId(Moments.clip(moment)).orElse(YukkuriAction.IDLE);
        if (lead > 0 && reactionAction != null) setAnimation(reactionAction, true);
        String after = Moments.after(moment);
        if (!after.isEmpty()) {
            reactionStartedAt = level().getGameTime();
            reactionAfter = YukkuriAction.byId(after).orElse(null);
            if (reactionAction != null) setAnimation(reactionAction, true);
        }
        faceBound = Moments.bound(moment);
        int delay = Math.max(Moments.delay(moment), speechDelay);
        if (hasLine && !isUrgent && listener != null && listener != this && canFaceAddressee(true)) {
            double distSq = distanceToSqr(listener);
            if (distSq > 0.04 && distSq <= 24.0 * 24.0) {
                float yaw = SurfaceApproach.yaw(position(), listener.position());
                double err = Math.abs(Mth.wrapDegrees(yaw - yBodyRot));
                if (err > 45.0) {
                    if (!activeLookOverride() && !activeGoalLook()) lookAtAddress(listener);
                    double rate = Math.max(1.0, BodyAbility.of(this).turnRate());
                    delay = Math.max(delay, (int) Math.min(12, Math.ceil((err - 25.0) / rate)));
                }
            }
        }
        var line = asked(reactionEvent, null, tone, priorityFloor, listener, onSpoken, semantic, reason, phase);
        if (delay > 0 && !dialogue.isEmpty()) sayAfter(line, delay);
        else sayNow(line);
        if (decorative) decorate();
        return true;
    }

    private boolean mayJoinChorus(String key, boolean urgent) {
        long now = level().getGameTime();
        int count = 0;
        for (var other : speakersWithin(SpeechTurn.TURN_RADIUS)) {
            if (other.lastChorusKey.equals(key) && now - other.lastChorusTick <= SpeechTurn.CHORUS_WINDOW) count++;
        }
        return SpeechTurn.mayJoinChorus(count, urgent);
    }

    /** Sets a visible clip on an active performance whose authored row clip is still {@code idle}, without triggering a command lock. */
    public void fillIdleReactionClip(YukkuriAction action) {
        if (action != null && reactionAction == null && !reactionMoment.isEmpty()
                && Moments.clip(reactionMoment).equals(YukkuriAction.IDLE.id()))
            reactionAction = action;
    }
    /** The face flight itself shows: a newborn cries, a weak body tears up, a body in real terror (a predator's full fright at its onset
     *  or peak) shows dread, anyone else is startled. */
    public String panicFace() { return switch (panicBand()) { case "newborn" -> "cry"; case "weak" -> "teary"; case "terrified" -> "horrified"; default -> "surprise"; }; }
    /** Which way flight shows in this body (the band the flight performances select their face by): a newborn, a weak body, a body in real terror, or a plain panic. */
    public String panicBand() { return newbornStage() ? "newborn" : body().weak() ? "weak" : mind.feeling().terrified() ? "terrified" : "panic"; }

    private void traceSpeechCut(long now) {
        // The trace records the cut beside the spoken line, so a recording ends the line's subtitle where the client's ends.
        if (StatusEvents.trace() && now < speechTiming.end()) GameplayLog.event(this, "speech", "line cut until={}", speechTiming.end());
    }

    /** Stop the speech already projected to clients, including a recording longer than its subtitle. */
    public void interruptSpeech() {
        endWaiting("interrupted");
        cutSpeech();
    }

    /** Stop the line being said; one that waits for its turn stays. */
    private void cutSpeech() {
        traceSpeechCut(level().getGameTime());
        speechTiming.interrupt();
        speechListenerId = null;
        sync().dialogue("");
        sync().speechEnd(0);
        sync().speechSequence(speechSequence() + 1);
    }

    public void struckReaction(YukkuriAction action, String face, String line, int ticks) {
        struckReaction(action, face, line, ticks, null);
    }

    public void struckReaction(YukkuriAction action, String face, String line, int ticks, Entity attacker) {
        reactionStartedAt = level().getGameTime();
        startReaction(face, line, ticks, FaceRules.Tier.ofTicks(ticks), ticks, List.of());
        sayNow(asked(line, null, NativeDialogue.priority("wounded"), attacker, null));
        reactionAction = action;
        faceBound = true;
        setAnimation(action, true);
    }

    /** A reaction of a literal length: its face holds exactly that long (plus the line floor), in the tier that length sits in. */
    private void startReaction(String expression, String dialogue, int ticks) {
        startReaction(expression, dialogue, ticks, FaceRules.Tier.ofTicks(ticks), ticks, presentation.lead(expression));
    }

    /**
     * The one place a reaction and its face hold begin: the reaction rank shows {@code ticks}, the hold (at least as long) goes on in
     * LINGER. A reaction admitted with a lead-in ({@code lead}, FaceRules#lead: a crossing from the side the body last showed) shows the
     * lead's faces first on its own clock while its clip and line start at once, and holds the lead's ticks longer.
     */
    private void startReaction(String expression, String dialogue, int ticks, FaceRules.Tier tier, int hold, String lead) {
        startReaction(expression, dialogue, ticks, tier, hold, FaceRules.leadFaces(lead));
        if (!lead.isEmpty()) GameplayLog.limited(this, "presentation", "lead:" + expression, 40, "lead reaction face={} event={} lead={} {}",
                expression, reactionEvent, lead, mind.mood().describe());
    }

    private void startReaction(String expression, String dialogue, int ticks, FaceRules.Tier tier, int hold, List<FaceRules.Lead> lead) {
        if (waitingLine != null && waitingLine.rank() != SpeechTurn.Rank.URGENT
                && SpeechTurn.endsWaiting(waitingLine.line().number(), releasedLine, dialogue)
                && (reactionDecorative || dialogue == null || dialogue.isEmpty() || ownerLine()
                        || SpeechTurn.Rank.of(NativeDialogue.priority(dialogue), NativeDialogue.priority(dialogue) >= 3, false, false)
                                .compareTo(waitingLine.rank()) >= 0)) endWaiting("reaction_replaced");
        reactionStartedAt = level().getGameTime();
        reactionAction = reactionAfter = null;
        reactionListenerId = null;
        reactionMoment = "";
        reactionEntry = "";
        reactionTicks = ticks; reactionExpression = expression; reactionEvent = dialogue == null ? "" : dialogue;
        reactionDecorative = false;
        reactionReflex = false;
        faceTier = tier; faceBound = false; holdFace = expression;
        reactionLead = lead;
        int leadTicks = 0;
        for (var step : lead) leadTicks += step.ticks();
        holdEnd = level().getGameTime() + Math.max(ticks, hold) + leadTicks;
    }

    /** The tier's hold for this individual: its range shifted by the traits the face's mood leans on, +-10% by its own hash. */
    private int personalHold(FaceRules.Tier tier, String face) {
        var p = life().personality();
        float lean = FaceRules.lean(FaceRules.Mood.of(face), p.attachment(), p.selfControl(), p.boldness(), p.friendliness());
        return FaceRules.hold(tier, lean, getUUID().hashCode());
    }

    /** A performance row's hold: the row's own lean drives it when it writes one, else the face's mood. */
    private int personalHold(FaceRules.Tier tier, String face, String moment) {
        var p = life().personality();
        float lean = Moments.lean(moment, face, p.attachment(), p.selfControl(), p.boldness(), p.friendliness());
        return FaceRules.hold(tier, lean, getUUID().hashCode());
    }

    /** An ambient flourish: its face is shortest of all, never lingers, and never clips a beat. */
    private void decorate() {
        reactionDecorative = true;
        faceTier = FaceRules.Tier.SHORT;
        holdEnd = 0;
    }

    /**
     * Whether a reaction of this tier may replace what is shown now: anything urgent, anything over a hold that has run out, else a tier
     * not lower than the running one (a bound performance is never replaced). Rule 4: while the face's own line is still being spoken a
     * plain reaction waits until the line ends (not queued; the stale request is dropped); a performance row, a deferred line that waits
     * for its turn in the speech gap, and an urgent event still pass.
     */
    private boolean displaces(FaceRules.Tier incoming, boolean urgent) {
        return displaces(incoming, urgent, false, false);
    }
    private boolean displaces(FaceRules.Tier incoming, boolean urgent, boolean row) {
        return displaces(incoming, urgent, row, false);
    }
    private boolean displaces(FaceRules.Tier incoming, boolean urgent, boolean row, boolean waitsForTurn) {
        return displaces(incoming, urgent, row, waitsForTurn, "");
    }
    private boolean displaces(FaceRules.Tier incoming, boolean urgent, boolean row, boolean waitsForTurn, String incomingFace) {
        long now = level().getGameTime();
        boolean open = reactionTicks <= 0 && now >= holdEnd;
        boolean lingering = reactionTicks <= 0 && !open;
        boolean speaking = !open && speakingFace();
        long held = reactionStartedAt < 0 ? 0 : Math.max(0, now - reactionStartedAt);
        long remaining = Math.max(0, holdEnd - now);
        if (!reactionDecorative && !reactionReflex && FaceRules.blocksCrossPolarityUnderHold(urgent, open, faceBound, held,
                FaceRules.minimumHold(holdFace), holdFace, incomingFace)) return false;
        if (!urgent && !presentation.beatFloorServed(incomingFace)) return false;
        return FaceRules.displaces(urgent, open, row, waitsForTurn, speaking, faceBound, faceTier, incoming,
                lingering, remaining, held, FaceRules.minimumHold(holdFace), FaceRules.intensity(holdFace), FaceRules.intensity(incomingFace));
    }
    private boolean milestoneAdmitted() {
        long now = level().getGameTime();
        boolean open = reactionTicks <= 0 && now >= holdEnd;
        return FaceRules.milestoneDisplaces(open, reactionDecorative, now < speechEnd(), faceBound);
    }

    /** Whether the face now held belongs to a line still sounding: its face stays for the line (rule 4). */
    private boolean speakingFace() {
        return level().getGameTime() < speechEnd() && !reactionDecorative && !holdFace.isEmpty();
    }
    public void forceReaction(YukkuriAction action, String expression, String dialogue) {
        forceReaction(action, expression, dialogue, (Entity) null);
    }
    public void forceReaction(YukkuriAction action, String expression, String dialogue, Entity listener) {
        forceReaction(action, expression, dialogue, listener, "");
    }
    /** A forced action and face whose line uses a pre-settled {@code tone} when non-empty. */
    public void forceReaction(YukkuriAction action, String expression, String dialogue, Entity listener, String tone) {
        if (level().isClientSide) return;
        startReaction(expression, dialogue, action.durationTicks());
        sayNow(asked(reactionEvent, null, tone, 0, listener, null));
        reactionAction = action;
    }
    /** A forced clip of the action's length with a face of the given tier: the clip plays for its length, the face holds for the tier. */
    public void forceReaction(YukkuriAction action, String expression, String dialogue, FaceRules.Tier tier) {
        if (level().isClientSide) return;
        int hold = personalHold(tier, expression);
        startReaction(expression, dialogue, action.durationTicks(), tier, hold, presentation.lead(expression));
        speak(reactionEvent);
        reactionAction = action;
    }
    /** Same as {@link #forceReaction(YukkuriAction, String, String, FaceRules.Tier)}, addressed to {@code listener}. */
    public void forceReaction(YukkuriAction action, String expression, String dialogue, FaceRules.Tier tier, Entity listener) {
        if (level().isClientSide) return;
        int hold = personalHold(tier, expression);
        startReaction(expression, dialogue, action.durationTicks(), tier, hold, presentation.lead(expression));
        reactionListenerId = listener == null ? null : listener.getUUID();
        sayNow(asked(reactionEvent, null, 0, listener, null));
        reactionAction = action;
    }
    /** The same reaction, held for all its ticks: any reaction but pain or danger shown meanwhile is dropped, so the face cannot
     *  flip back and forth. */
    public void holdReaction(String expression, String dialogue, int ticks) {
        if (level().isClientSide || faceBound && (reactionTicks > 0 || level().getGameTime() < holdEnd)) return;
        startReaction(expression, dialogue, ticks, FaceRules.Tier.ofTicks(ticks), ticks, presentation.lead(expression));
        faceBound = true;
        speak(reactionEvent);
    }
    /** A clip, face and line a bound performance owns for its ticks: it replaces whatever reaction runs, and ordinary reactions
     *  shown meanwhile are dropped (pain and danger still win). Returns whether the line was voiced. */
    public boolean holdReaction(YukkuriAction action, String expression, String dialogue, int ticks) {
        if (level().isClientSide) return false;
        cancelReaction();
        startReaction(expression, dialogue, ticks, FaceRules.Tier.ofTicks(ticks), ticks, presentation.lead(expression));
        boolean voiced = speakCue(reactionEvent, null, 2);
        reactionAction = action;
        faceBound = true;
        return voiced;
    }
    /** Fixed reflex (no mood lead-in, overrides prior reaction and speech, bound so concurrent beats cannot overwrite it until ended). */
    public boolean reflexReaction(YukkuriAction action, String expression, String event, String style, int ticks) {
        if (level().isClientSide) return false;
        if (level().getGameTime() < speechEnd()) interruptSpeech();
        cancelReaction();
        startReaction(expression, event, ticks, FaceRules.Tier.ofTicks(ticks), ticks, List.of());
        reactionAction = action;
        faceBound = true;
        reactionReflex = true;
        return sayNow(asked(event, style, 0, null, null));
    }
    /** Pain and danger, the reactions a held one gives way to: the hurt line and the urgent speech classes (wounds, fright, loss). */
    private static boolean urgent(String event) { return event != null && (event.equals("hurt") || NativeDialogue.priority(event) >= 3); }

    // ==== speech ====
    /** Dialogue tier from the life stage: baby, juvenile and adult; an adult kept childish by voice flags stays "young". */
    public String speechTier() {
        int stage = lifeStage();
        if (stage == FamilyLife.Stage.BABY.ordinal()) return "baby";
        if (stage == FamilyLife.Stage.JUVENILE.ordinal()) return "juvenile";
        return family.youngVoice() ? "young" : "adult";
    }

    /** Which wording fits this individual right now: a bold, pleased one; a wary, low one; or the plain line. */
    public String speechStyle() {
        var feeling = mind.feeling();
        return DialogueStyle.legacy(feeling.subdued(), feeling.kind() == EmotionCourse.Kind.JOY,
                life.personality().temperament(), mind.unease());
    }

    /** Ordered dialogue style and identity preferences for line selection. */
    public List<String> speechStyleOrder() {
        var feeling = mind.feeling();
        return DialogueStyle.preferences(life.personality().temperament(), status.identity(),
                feeling.subdued(), feeling.kind() == EmotionCourse.Kind.JOY,
                feeling.kind() == EmotionCourse.Kind.RAGE, mind.unease(), variant.dialogueSpecies());
    }

    /** Context-enriched style preference chain for {@code event} and {@code listenerKind}, reading only variants present in {@code choices}. */
    private List<String> speechStyleOrder(String event, String listenerKind, List<NativeDialogue.Line> choices, String tone) {
        List<String> base = tone != null && !tone.isEmpty()
                ? DialogueStyle.forTone(tone, status.identity())
                : speechStyleOrder();
        boolean checkYoung = false;
        boolean checkAgain = false;
        boolean checkHurt = false;
        boolean checkOther = false;
        for (var line : choices) {
            String v = line.variant();
            if (v == null) continue;
            if ("with_young".equals(v)) checkYoung = true;
            else if ("again".equals(v)) checkAgain = true;
            else if ("hurt_bad".equals(v)) checkHurt = true;
            else if (v.startsWith("to_")) checkOther = true;
        }
        boolean badlyHurt = checkHurt && body().healthRatio() <= PeerDefense.FLEE_HEALTH;
        boolean again = checkAgain && spokenEventRecently(event);
        boolean withYoung = checkYoung && hasNearbyYoung();
        String other = checkOther ? (listenerKind != null ? listenerKind : calledParentKind(event)) : null;
        List<String> order = DialogueStyle.withContext(base, life.personality().temperament(), badlyHurt, again, withYoung, other);
        if (subspecies.deibu() && !badlyHurt) {
            for (var line : choices) {
                if ("deibu".equals(line.variant())) {
                    List<String> withDeibu = new ArrayList<>(order.size() + 1);
                    withDeibu.add("deibu");
                    withDeibu.addAll(order);
                    return List.copyOf(withDeibu);
                }
            }
        }
        return order;
    }

    private boolean spokenEventRecently(String event) {
        for (String key : recentSpeech) {
            var line = NativeDialogue.byKey(key);
            if (line != null && line.events().contains(event)) return true;
        }
        return false;
    }

    private boolean hasNearbyYoung() {
        for (Entity passenger : getPassengers()) {
            if (passenger instanceof YukkuriEntity y && y.isAlive() && family.caresFor(y)) return true;
        }
        return !level().getEntitiesOfClass(YukkuriEntity.class, getBoundingBox().inflate(12),
                y -> y != this && y.isAlive() && family.caresFor(y)).isEmpty();
    }

    private String listenerKind(Entity listener) {
        if (listener == null) return null;
        if (listener instanceof Player || listener instanceof HumanNpc) return "to_human";
        if (listener instanceof YukkuriEntity y) {
            if (y.profile().dangerToYukkuri()) return "to_predator";
            if (y.getUUID().equals(family.partner())) return "to_mate";
            if (!family.adult()) {
                String parentVar = SpeechAddress.listenerKinVariant(y.getUUID(), family.mother(), family.father(),
                        family.knowsParent(family.mother()), family.knowsParent(family.father()));
                if (parentVar != null) return parentVar;
            }
            if (family.caresFor(y) || y.family().caresFor(this)
                    || (level() instanceof ServerLevel sl && FamilyData.get(sl).related(getUUID(), y.getUUID()))) return "to_kin";
            return "to_peer";
        }
        return null;
    }

    /** Parent variant when a child calls out without a specific listener entity (only if the known parent is unambiguous). */
    private String calledParentKind(String event) {
        if (family.adult() || event == null) return null;
        return switch (event) {
            case "lost_parent", "child_answer_here", "child_answer_cry", "glass_child_answer",
                 "child_sees_parent", "reunion_child" ->
                    SpeechAddress.parentVariant(family.knowsParent(family.mother()), family.knowsParent(family.father()));
            default -> null;
        };
    }
    /** A line can still sound like an echo once the nearby quiet gap ends. */
    private Set<String> nearbySpeech(long now) {
        Set<String> heard = new HashSet<>();
        for (YukkuriEntity other : level().getEntitiesOfClass(YukkuriEntity.class, getBoundingBox().inflate(8),
                y -> y != this && y.isAlive() && distanceToSqr(y) <= 64 && y.speechEnd() != 0
                        && now < y.speechEnd() + 200)) {
            heard.add(other.getDialogueKey());
        }
        return heard;
    }

    /** Say a quantity up to this body's counting ability (see {@link SpeechCount}). */
    public boolean speakCount(String base, int quantity) {
        String event = SpeechCount.event(base, quantity, skills().speechCap());
        return event != null && speak(event);
    }

    /** Shared human-address relation toward {@code listener} (null for non-humans or null). */
    public SpeechAddress.HumanRelation humanRelation(Entity listener) {
        if (listener instanceof Player || listener instanceof HumanNpc) {
            return humanRelation(listener.getUUID(), listener instanceof HumanNpc npc && npc.attitude() == HumanNpc.Attitude.CRUEL);
        }
        return null;
    }

    /** Shared human-address relation toward a human identified by UUID. */
    public SpeechAddress.HumanRelation humanRelation(UUID humanId, boolean cruelNpc) {
        if (humanId == null) return null;
        var bond = life().personality().relation(humanId);
        boolean owned = HumanCommerce.ownedBy(this, humanId);
        double dread = owned ? SocialDisposition.ownerDread(this, humanId) : 0;
        return SpeechAddress.relation(owned, bond.fear(), bond.closeness(), dread, cruelNpc);
    }

    public boolean speak(String event) { return speak(event, speechTier()); }

    /** Speak an event addressed to {@code listener}, routing shared events to owner events when {@code listener} is the owner. */
    public boolean speakTo(String event, Entity listener) {
        return sayNow(asked(event, null, 0, listener, null));
    }

    /** A timed presentation line cannot consume the random stream of the behavior it accompanies. */
    public boolean speakCue(String event) {
        return speakCue(event, null);
    }

    public boolean speakCue(String event, String style) {
        return speakCue(event, style, 0);
    }

    public boolean speakCue(String event, String style, int priorityFloor) {
        return speakCueTo(event, style, priorityFloor, null);
    }

    /** Runs the effect only when this cue is spoken, including after a deferred speech turn. */
    public void speakCueThen(String event, String style, Runnable effect) { speakCueThen(event, style, 0, effect); }
    public void speakCueThen(String event, String style, int priorityFloor, Runnable effect) { speakCueThen(event, style, priorityFloor, null, effect); }
    public void speakCueThen(String event, String style, int priorityFloor, Entity listener, Runnable effect) {
        String routed = SpeechAddress.toward(event, humanRelation(listener));
        speakCueTo(event, style, priorityFloor, listener, spoken -> {
            if (!spoken) return;
            var line = NativeDialogue.byKey(sync().getDialogueKey());
            if (line != null && (line.events().contains(event) || line.events().contains(routed)
                    || line.events().contains("redeye_sound")
                    || "dialogue.mcyukkuri.deficient.babble".equals(line.key()))) effect.run();
        });
    }

    /** Queues a listener-addressed cue up to {@code waitTicks} so another speaker's greeting does not drop it on {@code gap}. */
    public void speakCueQueued(String event, String style, int waitTicks, Entity listener, Runnable effect) {
        String routed = SpeechAddress.toward(event, humanRelation(listener));
        say(asked(event, style, 0, listener, spoken -> {
            if (!spoken) return;
            var line = NativeDialogue.byKey(sync().getDialogueKey());
            if (line != null && (line.events().contains(event) || line.events().contains(routed)
                    || line.events().contains("redeye_sound")
                    || "dialogue.mcyukkuri.deficient.babble".equals(line.key()))) effect.run();
        }), SpeechMode.DEFERRED, level().getGameTime() + waitTicks);
    }

    public boolean speakCueTo(String event, String style, Entity listener) {
        return speakCueTo(event, style, 0, listener);
    }

    public boolean speakCueTo(String event, String style, int priorityFloor, Entity listener) {
        return speakCueTo(event, style, priorityFloor, listener, null);
    }

    /** As above; {@code outcome} hears once how the line ended, now or after the turn it waited for. Returns whether it is said now. */
    public boolean speakCueTo(String event, String style, int priorityFloor, Entity listener, java.util.function.Consumer<Boolean> outcome) {
        boolean spoken = sayNow(asked(event, style, priorityFloor, listener, outcome));
        if (StatusEvents.trace()) GameplayLog.event(this, "speech", "cue event={} spoken={}", event, spoken);
        return spoken;
    }

    /** Clip markers shared by simultaneous speakers. A missed beat is never queued behind a cry. */
    public boolean speakSynchronizedCue(String event) {
        return say(asked(event, null, 2, null, null), SpeechMode.SYNCHRONIZED, 0);
    }

    /** Say a line of this event in the given voice tier (its fallback chain as {@link NativeDialogue#select}). */
    public boolean speak(String event, String tier) {
        return sayNow(new Utterance(++linesAsked, event, tier, null, null, 0, ownerLine(), null, null, null, null, "", "", ""));
    }

    /** Say a line through ordinary turn-taking and report its real outcome once: said now, said after waiting for its turn, or not said. */
    public void speakResolved(String event, java.util.function.Consumer<Boolean> result) {
        speakResolved(event, 0, result);
    }

    /** A performance that already waited for nextSpeech uses the same priority when it takes its turn. */
    public void speakResolved(String event, int priorityFloor, java.util.function.Consumer<Boolean> result) {
        sayNow(asked(event, null, priorityFloor, null, result));
    }

    /** As above, addressed to {@code listener} so relationship and parent variants ({@code to_mother}/{@code to_father}) apply. */
    public void speakResolvedTo(String event, int priorityFloor, Entity listener, java.util.function.Consumer<Boolean> result) {
        sayNow(asked(event, null, priorityFloor, listener, result));
    }

    /** Whether it is between lines: none running and the gap after the last one over (a beat that must be heard waits for this). */
    public boolean quiet() { return speechTiming.idle(level().getGameTime()); }

    /** A line of its own still waits to be said. */
    public boolean hasDelayedLine() { return waitingLine != null; }

    /** A line of its own waits or is being said: the beat after it comes once it is out. */
    public boolean speaking() { return hasDelayedLine() || level().getGameTime() < speechEnd(); }

    /** The tick this body may next say a line of the given priority: a beat that must be heard defers to it instead of losing the line. */
    public long nextSpeech(int priority) { return nextSpeech(priority, null); }

    /** As above for a line said to {@code listener}: an answer to a person does not wait for what the neighbours say among themselves. */
    public long nextSpeech(int priority, Entity listener) { return nextSpeech(priority, listener, Long.MAX_VALUE); }

    private long nextSpeech(int priority, Entity listener, long deadline) {
        var rank = SpeechTurn.Rank.of(priority, priority >= 3, ownerLine(), humanRelation(listener) != null);
        return nextSpeech(priority, rank, ownerLine(), Long.MAX_VALUE, deadline, priority >= 3, "", false, false);
    }

    /** A beat whose moment would be over by its turn ({@code deadline}) is said over the neighbours' talk, though never over an answer to a person. */
    private long nextSpeech(int priority, SpeechTurn.Rank rank, boolean owner, long number, long deadline, boolean urgent, String event, boolean freshCall, boolean breaksRunning) {
        long now = level().getGameTime();
        if (owner && rank == SpeechTurn.Rank.ADDRESSED) return speechTiming.ownerStart(now, ownerDwell());
        long own = speechTiming.nextStart(now, priority, urgent, event, freshCall, breaksRunning);
        // Nobody chats or answers while it is tipped off its balance; only a cry comes out.
        if (priority <= 2) own = Math.max(own, now + motor().tipped());
        if (priority < 2) {
            long busy = nearbyBusyUntil(now, NEARBY_RADIUS, NEARBY_QUIET_TICKS);
            return busy > 0 ? Math.max(own, busy + NEARBY_QUIET_TICKS) : own;
        }
        if (priority > 2) return own;
        long turn = Math.max(own, SpeechTurn.nextSlot(now, turnHeldUntil(rank, number)));
        return turn > deadline && rank == SpeechTurn.Rank.BEAT ? nextSpeech(priority, SpeechTurn.Rank.ADDRESSED, owner, number, deadline, urgent, event, freshCall, breaksRunning) : turn;
    }

    /** The owner or whoever holds its lead has just acted on this body (a click, a stroke, a question, a pull): the line it begins this tick is the answer to that, so it
     *  is not dropped for a gap, a neighbour's quiet or turn, and may cut a running line below the urgent rank after its minimum dwell. */
    /** Marks this tick as an answer to the owner (or the examiner asking for the owner): running non-cry lines yield via {@link SpeechTiming#ownerStart}. */
    public void ownerAction() { ownerActionTick = level().getGameTime(); }

    public long lastOwnerAction() { return ownerActionTick; }

    private boolean ownerLine() { return ownerActionTick == level().getGameTime(); }

    /** How long a running line is heard before an owner's reply may cut it, 15-30 ticks: a patient body finishes more of it. */
    private int ownerDwell() { return 15 + (int) Math.round(15 * life().personality().temperament().patient()); }

    /** Until when the neighbours have the turn before a line of {@code rank} this body would say now ({@code number}: its place in the order of asking). */
    private long turnHeldUntil(SpeechTurn.Rank rank, long number) {
        long held = 0;
        for (var other : speakersWithin(SpeechTurn.TURN_RADIUS)) held = Math.max(held, other.holdsTurn(rank, number));
        return held;
    }

    /** Until when this body has the turn before another body's line: while it speaks, and for its own waiting line when that comes first.
     *  An answer to a person yields only to another such answer. */
    private long holdsTurn(SpeechTurn.Rank asking, long number) {
        boolean answer = asking == SpeechTurn.Rank.ADDRESSED;
        long spoken = answer && !speechTiming.addressed() ? 0 : speechEnd();
        var next = waitingLine;
        boolean first = next != null && (!answer || next.rank() == asking)
                && SpeechTurn.goesFirst(level().getGameTime(), next.due(), next.line().number(), number);
        return first ? Math.max(spoken, next.plannedEnd()) : spoken;
    }

    private List<YukkuriEntity> speakersWithin(double radius) {
        return level().getEntitiesOfClass(YukkuriEntity.class, getBoundingBox().inflate(radius),
                other -> other != this && other.isAlive() && distanceToSqr(other) <= radius * radius);
    }

    private long nearbyBusyUntil(long now, double radius, int gap) {
        long busy = 0;
        for (var other : speakersWithin(radius)) {
            long until = other.speechBusyUntil();
            if (until > 0 && now < until + gap && until > busy) busy = until;
        }
        return busy;
    }

    private void extendHoldForTurn(long now, long dueTick) {
        if (!reactionDecorative && !holdFace.isEmpty() && holdEnd > now && holdEnd < dueTick + 10) holdEnd = dueTick + 10;
    }

    /** Ordinary speech takes turns locally; only urgent lines (wounds, fright, loss) bypass the gap after the last line. A retry is
     *  staggered without consuming the ecology/behaviour random stream. */
    private boolean admitSpeech(long now, int priority, boolean urgent, String event, boolean freshCall, boolean breaksRunning, SpeechMode mode) {
        if (!mode.canSpeak(speechTiming, now, priority, urgent, event, freshCall, breaksRunning)) return false;
        if (priority < 2 && nearbyBusyUntil(now, NEARBY_RADIUS, NEARBY_QUIET_TICKS) > 0) {
            speechTiming.defer(now + 40 + Math.floorMod(getUUID().hashCode(), 41));
            return false;
        }
        return true;
    }

    /** A line of this body asked for now. */
    private Utterance asked(String event, String style, int floor, Entity listener, java.util.function.Consumer<Boolean> outcome) {
        return asked(event, style, null, floor, listener, outcome, "", "", "");
    }

    private Utterance asked(String event, String style, String tone, int floor, Entity listener, java.util.function.Consumer<Boolean> outcome) {
        return asked(event, style, tone, floor, listener, outcome, "", "", "");
    }

    private Utterance asked(String event, String style, String tone, int floor, Entity listener, java.util.function.Consumer<Boolean> outcome,
                            String semantic, String reason, String phase) {
        return new Utterance(++linesAsked, event, speechTier(), style, tone, floor, ownerLine(), humanRelation(listener), listenerKind(listener), outcome,
                listener == null ? null : listener.getUUID(), semantic == null ? "" : semantic, reason == null ? "" : reason, phase == null ? "" : phase);
    }

    private static SpeechTurn.Rank rank(Utterance line) {
        int natural = NativeDialogue.priority(line.event());
        return SpeechTurn.Rank.of(Math.max(line.floor(), natural), natural >= 3, line.owner(), line.relation() != null);
    }

    /** How long this body takes on average for what it may say to the event: the next speaker plans by it before the line itself is chosen. */
    private int expectedTicks(Utterance line) {
        String tier = NativeDialogue.resolveTier(line.event(), line.tier(), false, family.pairingEligible());
        if (tier == null) return 0;
        return (int) NativeDialogue.resolve(variant.dialogueSpecies(), tier, myon.quirk(), mind.voice(line.event()), line.relation()).choices().stream()
                .mapToInt(choice -> choice.ticksFor(variant.dialogueSpecies(), tier)).average().orElse(SpeechTurn.LINE_TICKS);
    }

    private boolean sayNow(Utterance line) { return say(line, SpeechMode.NORMAL, level().getGameTime() + SpeechTurn.MAX_WAIT); }

    /** The line comes when the reaction just begun has run for {@code delay} ticks, from then on in turn. */
    private void sayAfter(Utterance line, int delay) {
        long due = level().getGameTime() + delay;
        keepWaiting(new WaitingLine(line, rank(line), due, due + SpeechTurn.MAX_WAIT, 0), "superseded");
    }

    /** The one place a line starts to wait; the line it replaces is not said any more. */
    private void keepWaiting(WaitingLine next, String reason) {
        var ended = waitingLine;
        waitingLine = next;
        if (ended != null) lost(ended.line(), ended.rank(), reason);
    }

    private void endWaiting(String reason) { keepWaiting(null, reason); }

    /** The line ends unsaid: whoever asked for it is told, and the log says why (chatter that finds no room is nothing to report). */
    private boolean lost(Utterance line, SpeechTurn.Rank rank, String reason) {
        logSpeech("lost", line, rank, reason);
        return said(line, false);
    }

    private static boolean said(Utterance line, boolean spoken) {
        if (line.outcome() != null) line.outcome().accept(spoken);
        return spoken;
    }

    private void logSpeech(String end, Utterance line, SpeechTurn.Rank rank, String reason) {
        if (rank != SpeechTurn.Rank.CHATTER && !line.event().isEmpty()) GameplayLog.limited(this, "arbiter", "speech:" + reason + ":" + line.event(), 200,
                "speech {} event={} class={} by={} reason={}", () -> new Object[] {end, line.event(), rank, speechHeldBy(rank), reason});
    }

    /** Who has the mouth or the turn, for the log. */
    private String speechHeldBy(SpeechTurn.Rank rank) {
        long now = level().getGameTime();
        if (waitingLine != null) return "own:" + waitingLine.line().event();
        if (now < speechEnd()) return "own:" + spokenEvent();
        for (var other : speakersWithin(SpeechTurn.TURN_RADIUS))
            if (now < other.holdsTurn(rank, Long.MAX_VALUE)) return "#" + other.getId() + ":" + other.spokenEvent();
        return "none";
    }

    /** What the running line answers; a deficient body's babble answers nothing and goes by its own name. */
    public String spokenEvent() {
        var line = NativeDialogue.byKey(getDialogueKey());
        return line == null ? "none" : line.events().isEmpty() ? line.id() : line.events().getFirst();
    }

    /** Mouth is obstructed by stashed food (2+ portions) or young inside a multi-mouth carrier's mouth (M5); a single item,
     *  or a young another body holds in its lips, leaves it talking. */
    public boolean mouthObstructed() {
        return component(YukkuriComponents.MOUTH).isStashedFull()
                || io.github.longshou.mcyukkuri.family.ParentCarry.multi(this)
                && io.github.longshou.mcyukkuri.family.ParentCarry.mouthCarrying(this);
    }

    /**
     * The one way a line is said: now, later from {@link #waitingLine}, or not at all. Whoever asked hears the end exactly once; true only when it is said now.
     * A cry (rank 3 and up) breaks in or is lost, chatter needs a free moment. A beat waits for this body's own gap and its neighbours' turn, an answer
     * to a person only for its own gap and another such answer, one to the owner's act only until the running line has been heard for a moment. None waits past
     * {@code deadline}: a beat that was already waiting, or that its asker gave the floor of one, is then said over the neighbours' talk, any other is lost.
     * One whose asker reads the answer at once and gave a floor has chosen its moment itself and does not wait at all.
     */
    private boolean say(Utterance asked, SpeechMode mode, long deadline) {
        boolean muffled = nextSpeechMuffled;
        nextSpeechMuffled = false;
        // An empty event is "no line": a reaction that shows only its face says nothing at all, in every voice
        // (a deficient yukkuri's babble is a line for a real event, not for a missing one).
        if (level().isClientSide || asked.event().isEmpty()) return said(asked, false);
        // A body frozen stiff says nothing, whatever layer asks (its last words come before the freeze).
        // A broken body is also mute while its limbs are locked (MindLife#muted), congenital babble included.
        if (!isAlive() || coldStiff() || mind.muted()) return lost(asked, rank(asked), "muted");
        // Small talk and lane manners do not break into a moment that takes the whole heart.
        if (NativeDialogue.everyday(asked.event()) && strongMoment()) return lost(asked, rank(asked), "strong_moment");
        long now = level().getGameTime();
        boolean babbles = subspecies.congenital() != SubspeciesLife.Congenital.NORMAL;
        boolean redEyeMute = !babbles && RareForms.redEye(this);
        // A newborn's first words: its kind's childish hello when it has one, else its newborn line (FamilyLife.firstWords).
        boolean first = asked.event().equals("newborn") && family.firstWords().equals("hello");
        String tier = NativeDialogue.resolveTier(asked.event(), asked.tier(), first, family.pairingEligible());
        if (tier == null) return lost(asked, rank(asked), "immature");
        var resolved = NativeDialogue.resolve(variant.dialogueSpecies(), tier, myon.quirk(),
                mind.voice(first ? "hello_newborn" : asked.event()), asked.relation()); // a broken mind can only scream
        String event = resolved.event();
        var choices = resolved.choices();
        int natural = NativeDialogue.priority(event);
        boolean urgent = natural >= 3;
        // A sleeping body emits only its falling-asleep cue, urgent cries (alarms, pain, dying), or a sleepy reply to its owner (never while drugged).
        if (life().isSleeping() && !urgent && !"sleep".equals(event) && !"sleep".equals(asked.event())
                && !(asked.owner() && life().drugSleep() <= 0))
            return lost(asked, rank(asked), "sleeping");
        if (!babbles && mouthObstructed() && !"greet_mouth_full".equals(event)) {
            // Cheeks full of food: chatter stays silent and every other line comes out as a muffled interjection.
            // The forced mouth-full greeting reflex keeps its own muffled greeting word instead of generic mouth_muffle.
            event = ReactionSpeech.mouthMuffled(natural);
            if (event.isEmpty()) return said(asked, false);
            choices = NativeDialogue.resolve(variant.dialogueSpecies(), tier, myon.quirk(), event, asked.relation()).choices();
            natural = NativeDialogue.priority(event);
        } else if (!babbles && !redEyeMute && profile().amphibious() && isInWaterOrBubble()
                && ((natural <= 1 && !"mouth_muffle".equals(event) && !"sleep".equals(event)) || "shell_underwater".equals(event))
                && !"shell_underwater_joy".equals(event) && !"shell_underwater_fear".equals(event)) {
            // Amphibious bodies speaking ordinary lines underwater emit muffled bubbly lines that differ by joy/fright.
            var feeling = mind.feeling();
            boolean frightened = isPanicking() || fleeing() || feeling.kind() == EmotionCourse.Kind.TERROR;
            boolean joyful = feeling.kind() == EmotionCourse.Kind.JOY;
            event = ReactionSpeech.shellUnderwater(frightened, joyful);
            choices = NativeDialogue.resolve(variant.dialogueSpecies(), tier, myon.quirk(), event, asked.relation()).choices();
            natural = NativeDialogue.priority(event);
        }
        int priority = Math.max(asked.floor(), natural);
        // Single episode-matter and nearby-chorus gate for every speech path (showPerformance, forceReaction, showReaction, speak, PetScenes.act).
        // Muffled grunts replace event with mouth_muffle so they never consume the real matter.
        var temp = life().temperature();
        float food = life().nutrition();
        boolean humanListener = asked.relation() != null || "to_human".equals(asked.listenerKind());
        SpeechTiming.Matter matter = "mouth_muffle".equals(event) ? null : SpeechTiming.matterFor(
                asked.semantic(), event, asked.listenerId() == null ? null : asked.listenerId().toString(),
                humanListener, asked.reason(), asked.phase(),
                temp.curlingCold() ? 3 : temp.shivering() ? 2 : 1,
                food < 10 ? 3 : food < 20 ? 2 : 1);
        String chorusKey = matter != null ? matter.key()
                : !asked.semantic().isEmpty() ? asked.semantic()
                : SpeechTiming.chorusKey(event, asked.listenerId() == null ? null : asked.listenerId().toString());
        if (!asked.owner()) {
            // Lines with an onSpoken callback own their trigger/gating (e.g. a lost child crying to parents, cold complaint to a parent).
            if (asked.outcome() == null && matter != null && !speechTiming.allowsMatter(matter.key(), matter.severity())) return said(asked, false);
            // A line addressed directly to one yukkuri (mate, kin, peer) is personal, not a group chorus; human/predator crowd calls still share the cap.
            boolean partnerLine = "to_mate".equals(asked.listenerKind())
                    || "to_kin".equals(asked.listenerKind())
                    || "to_mother".equals(asked.listenerKind())
                    || "to_father".equals(asked.listenerKind())
                    || "to_peer".equals(asked.listenerKind());
            if (asked.outcome() == null && !partnerLine && !chorusKey.isEmpty() && !mayJoinChorus(chorusKey, urgent)) {
                if (matter != null) speechTiming.admitMatter(matter.key(), matter.severity());
                return said(asked, false);
            }
        }
        boolean synchronizedBeat = mode == SpeechMode.SYNCHRONIZED;
        var rank = SpeechTurn.Rank.of(priority, urgent, asked.owner(), asked.relation() != null);
        if (waitingLine != null && !synchronizedBeat
                && (waitingLine.line().event().equals(asked.event()) || waitingLine.line().event().equals(event))) return said(asked, false);
        if (waitingLine != null && !synchronizedBeat && !rank.replaces(waitingLine.rank())) return lost(asked, rank, "slot");
        // A red-eyed Myon never speaks words: keep the original event's timing and priority, emit only wordless sounds.
        var spokenChoices = redEyeMute && !choices.isEmpty() && !"mouth_muffle".equals(event)
                ? NativeDialogue.choices("myon", tier, null, "redeye_sound") : choices;
        if ("greet_angry".equals(event) && !io.github.longshou.mcyukkuri.social.GreetingReflex.allowsGreetSlur(this, asked.listenerId())) {
            var clean = spokenChoices.stream().filter(l -> !"cocky".equals(l.variant())).toList();
            if (!clean.isEmpty()) spokenChoices = clean;
        }
        // The grunt of a full mouth is over once the mouth is empty: the line that was waiting for it (the relish after a swallow) takes over.
        if (!spokenChoices.isEmpty() && !event.equals("mouth_muffle") && muffledRunning(now)) cutSpeech();
        boolean freshCall = NativeDialogue.ignoresGap(event);
        boolean breaksRunning = NativeDialogue.breaksRunning(speechTiming.event(), event);
        boolean distinctCry = rank == SpeechTurn.Rank.URGENT && !speechTiming.startedAt(now) && (speechTiming.distinct(event) || freshCall || breaksRunning);
        boolean waits = !synchronizedBeat && (mode == SpeechMode.DEFERRED && rank == SpeechTurn.Rank.URGENT || distinctCry
                || (rank == SpeechTurn.Rank.BEAT || rank == SpeechTurn.Rank.ADDRESSED)
                        && (asked.owner() || asked.floor() < 2 || asked.outcome() != null || mode == SpeechMode.DEFERRED));
        long window = rank == SpeechTurn.Rank.URGENT && mode != SpeechMode.DEFERRED ? now + SpeechTurn.CRY_WAIT : deadline;
        long over = mode == SpeechMode.DEFERRED || asked.floor() >= 2 ? window : Long.MAX_VALUE;
        long at = waits ? nextSpeech(priority, rank, asked.owner(), asked.number(), over, urgent, event, freshCall, breaksRunning)
                : admitSpeech(now, priority, urgent, event, freshCall, breaksRunning, mode) ? now : Long.MAX_VALUE;
        if (at > Math.max(now, waits ? window : 0)) return lost(asked, rank, mode == SpeechMode.DEFERRED ? "expired" : "gap");
        var line = babbles ? null : NativeDialogue.select(spokenChoices,
                redEyeMute && !"mouth_muffle".equals(event)
                        ? List.of(natural >= 3 ? "urgent" : "calm", "plain")
                        : DialogueStyle.forRelation(asked.style() == null ? speechStyleOrder(event, asked.listenerKind(), choices, asked.tone()) : List.of(asked.style(), "plain"),
                                asked.relation(),
                                asked.relation() != null && asked.relation().owner() ? SpeechAddress.ownerTerm(getUUID(), asked.listenerId()) : null,
                                asked.style() != null),
                asked.style() != null, recentSpeech, nearbySpeech(now), RandomSource.create(getUUID().getLeastSignificantBits() ^ now ^ event.hashCode()));
        if (line == null && !babbles) return lost(asked, rank, "no_line");
        int duration = babbles ? 40 : line.ticksFor(variant.dialogueSpecies(), tier);
        if (at > now) {
            logSpeech("queued", asked, rank, "turn");
            extendHoldForTurn(now, at);
            keepWaiting(new WaitingLine(asked, rank, at, window, at + duration, muffled), "superseded");
            return false; // the outcome comes with the turn
        }
        if (synchronizedBeat) traceSpeechCut(now);
        speechTiming.begin(now, duration, priority, rank == SpeechTurn.Rank.ADDRESSED, event);
        endWaiting("superseded");
        if (!asked.owner()) {
            if (matter != null) speechTiming.admitMatter(matter.key(), matter.severity());
            if (!chorusKey.isEmpty()) {
                lastChorusKey = chorusKey;
                lastChorusTick = now;
            }
        }
        showSpeech(event, babbles ? "dialogue.mcyukkuri.deficient.babble" : line.key(), tier, now, muffled);
        speechListenerId = asked.listenerId();
        if (asked.listenerId() != null && level() instanceof ServerLevel server
                && server.getEntity(asked.listenerId()) instanceof YukkuriEntity partner
                && partner != this && partner.isAlive()) {
            Cue cue = event.contains("call") || event.contains("hail") || natural >= 2 ? Cue.FAMILY_CALL : Cue.HOUSEMATE_VOICE;
            partner.peerCues().offer(this, cue, receiver -> receiver.acknowledgeAddress(this));
        }
        if (asked.event().equals("newborn")) BirthStaging.greeting(this);
        return said(asked, true);
    }

    private boolean muffledRunning(long now) {
        var line = now < speechTiming.end() ? NativeDialogue.byKey(getDialogueKey()) : null;
        return line != null && line.events().contains("mouth_muffle");
    }

    private void showSpeech(String event, String key, String tier, long now, boolean muffled) {
        // A beat's face holds at least until the line spoken over it has finished and its tail (LINGER rank).
        if (!reactionDecorative && !holdFace.isEmpty() && (level().getGameTime() < holdEnd || reactionTicks > 0))
            holdEnd = Math.max(holdEnd, speechTiming.end() + faceTier.tail());
        recentSpeech.remove(key);
        if (recentSpeech.size() == SPEECH_MEMORY) recentSpeech.removeFirst();
        recentSpeech.add(key);
        sync().dialogue(key);
        sync().speechVoiceTier(tier);
        sync().speechMuffled(muffled);
        sync().speechStart(now); sync().speechEnd(speechTiming.end());
        sync().speechSequence(speechSequence() + 1);
        if (TraceRecorder.mode() != TraceRecorder.Mode.OFF) {
            var entry = NativeDialogue.byKey(key);
            String lineId = entry != null ? entry.id() : key;
            String shown = NativeDialogue.shown(key, variant.dialogueSpecies(), !adult(), newbornStage(),
                    SceneLabel.selfName(getCustomName()), subspecies.deibu());
            GameplayLog.event(this, "speech", "line event={} line={} key={} until={} voiceTier={} shown={}",
                    event, lineId, key, speechTiming.end(), tier, shown);
        }
    }

    /** Marks only the immediately following synchronous hurt/die call, never persistent data. */
    public void markSukkiriExhaustion() { damage().markSukkiriExhaustion(); }

    public HurtResult hurtInBoutResult(DamageSource source,float amount) { return damage().hurtInBoutResult(source, amount); }
    public boolean hurtInBout(DamageSource source,float amount) { return damage().hurtInBout(source, amount); }
    public boolean hurtInternal(DamageSource source,float amount) { return damage().hurtInternal(source,amount); }
    public boolean hurtTerminal(DamageSource source,float amount) { return damage().hurtTerminal(source,amount); }
    public BodyFood.Bite hurtBite(DamageSource source,float amount) { return damage().hurtBite(source,amount); }
    public HurtResult hurtBiteWoundResult(DamageSource source,float amount) { return damage().hurtBiteWoundResult(source,amount); }
    public boolean hurtBiteWound(DamageSource source,float amount) { return damage().hurtBiteWound(source,amount); }
    /** A blunt blow of a body part that is not a mouth (a wing swat): it dents, it never leaves a bite mark. */
    public boolean hurtBlow(DamageSource source,float amount) { return damage().hurtBlow(source,amount); }
    @Override
    public boolean hurt(DamageSource source, float amount) { return damage().hurt(source, amount); }
    /** A yukkuri goes in under a sweet berry bush for its fruit: the thorns neither scratch it nor hold it. */
    @Override public void makeStuckInBlock(BlockState state, Vec3 motion) {
        if (!state.is(Blocks.SWEET_BERRY_BUSH)) super.makeStuckInBlock(state, motion);
    }
    @Override public boolean isInvulnerableTo(DamageSource source) {
        return source.is(DamageTypes.SWEET_BERRY_BUSH) || super.isInvulnerableTo(source);
    }
    public BodyWound hurtForAttachment(DamageSource source,float amount) { return damage().hurtForAttachment(source,amount); }

    // ==== lifecycle and save ====
    @Override
    public void heal(float amount) {
        if (body != null && !body.coreIntact()) return;
        super.heal(amount);
    }

    @Override
    public void die(DamageSource source) { damage().die(source); }
    /** Dies leaving no corpse: the carried items fall where it stood (BodyLife#died); every other part of the death is the ordinary one. */
    public void dieWithoutRemains(DamageSource source) { damage().dieWithoutRemains(source); }

    @Override
    public void remove(Entity.RemovalReason reason) { damage().remove(reason); }

    @Override
    public void onRemovedFromLevel() {
        endWaiting("removed");
        recentSpeech.clear();
        speechTiming.clearAllMatters();
        super.onRemovedFromLevel();
    }

    void cancelRemovedBrood() { damage().cancelRemovedBrood(); }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) { return interactions().mobInteract(player, hand); }

    // worn gear and the lead (docs/FEATURES.md): the lead is tied to the body at the back, never to an accessory
    public int visibleWear() { return sync().visibleWear(); }
    /** Server: everything worn on the body, as YukkuriView.visibleWear bits (cloth swaddle, leaf swaddle, plain-gap paper cover). */
    public int wornBits() { return pet().care().wearBits() | leafSwaddle().wearBits() | life().paperCoverWearBits(); }
    public void syncWear() { sync().setWear(wornBits()); }
    /** Only a pet or an unowned individual can be led; InteractionDispatch checks who may attach the lead. */
    @Override public boolean canBeLeashed() { return interactions().canBeLeashed(); }
    @Override public boolean handleLeashAtDistance(Entity holder, float distance) {
        // Stiff, inert, restrained, sleeping, sedated, laboring, broken or dying bodies are not yanked along until the lead breaks.
        boolean heldStill = coldStiff() || inert() || operations().restrained()
                || life().isSleeping() || life().sedated()
                || family().laboring() || family().birthDuty()
                || mind().nonYukkuri() || (body != null && body.dying());
        if (heldStill && distance <= Leashable.LEASH_TOO_FAR_DIST) return false;
        // Outings use neither the vanilla moving restriction nor its close-range navigation.
        return holder instanceof HumanNpc npc && npc.strollingWith(this) || super.handleLeashAtDistance(holder, distance);
    }
    @Override public void closeRangeLeashBehaviour(Entity holder) {
        if (holder instanceof HumanNpc npc && npc.strollingWith(this)) return;
        if (life().pursuingFoodOnLead()) return;
        if (!shouldStayCloseToLeashHolder() || lead().holdsBody()) return;
        super.closeRangeLeashBehaviour(holder);
    }
    @Override protected Vec3 getLeashOffset() { return interactions().getLeashOffset(); }
    /** It does not follow while something is urgent or it is busy: the lead only holds it back past 6 blocks. */
    @Override protected boolean shouldStayCloseToLeashHolder() { return interactions().shouldStayCloseToLeashHolder(); }
    /** The lead goes back into the hands that held it instead of lying on the ground. */
    @Override public void dropLeash(boolean broadcast, boolean dropItem) { interactions().dropLeash(broadcast, dropItem); }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("YukkuriVersion", YukkuriComponents.SAVE_VERSION);
        components.save(tag);
        // Command poses and transient anatomy states never survive a world reload.
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        // Entity.load restores NeoForgeData before this override (NeoForge 21.1 / MC 1.21.1).
        getPersistentData().remove("SukkiriExhaustion");
        damage().resetLoadedExhaustion();
        // Invalidate send signatures before component load, including equal-value set/no-callback loads.
        // Decoded snapshots still describe entityData; retain them until a slot actually changes.
        sync().invalidateSentStructures();
        components.load(new LoadContext(tag, tag.getInt("YukkuriVersion")));
        // Vanilla attributes can only be normalized after every component loader has completed.
        body.syncStageHealth();
    }

    // Lifecycle seams: the single component catalogue owns their ordering.
    void syncKanroken() { sync().syncKanroken(); }
    void syncAgitation() { sync().syncAgitation(); }
    void syncHairLoss() { sync().syncHairLoss(); }
    void tickShellRetraction() { shellRetraction.tick(panicTicks); }
    void syncCare() { sync().syncCare(); }

    void syncAppearance() { sync().syncAppearance(); }

    void tickFireAndShellCommand() {
        if (isOnFire() && panicTicks < 100) {
            panicTicks = 100;
            interrupt(Interrupt.BURNING);
        }
        if(requestedAction==YukkuriAction.SHELL_RETRACT
                &&(!shellRetraction.hasShell()||isInWaterOrBubble()||isOnFire()))requestedAction=null;
    }

    void clearRequestedAction() { requestedAction = null; }
    /** A hit does not cut a supine knock-down clip short: the body is still down and keeps getting up. BodyRoll itself ends the hat straightening that follows. */
    void clearRequestedActionOnHurt() { if (requestedAction == null || !requestedAction.knockdown()) requestedAction = null; }
    void resetDeathPresentation() { sync().resetDeathPresentation(); }

    void resetLoadedCommands() {
        requestedAction = null;
        panicTicks = 0;
        endFaceHold();
        reactionTicks = 0;
        reactionMoment = "";
        reactionEntry = "";
        shellRetraction.reset();
    }

    void saveCower(CompoundTag tag) {
        if (YukkuriAction.COWER.id().equals(getAnimationId()) && mind.feeling().kind() == EmotionCourse.Kind.TERROR)
            tag.putLong("YukkuriCowerTicks", level().getGameTime() - getAnimationStartTick());
    }

    void resetLoadedPresentation(CompoundTag tag) { sync().resetLoadedPresentation(tag); }

    void saveDeathRecorded(CompoundTag tag) { damage().saveDeathRecorded(tag); }
    void loadDeathRecorded(CompoundTag tag) { damage().loadDeathRecorded(tag); }
    void saveDebugGoals(CompoundTag tag) { goals.saveDebugGoals(tag); }

    void saveStatusView(CompoundTag tag) {
        if (level() instanceof ServerLevel) try {
            var view = YukkuriStatus.snapshot(this);
            view.put("Presentation", presentation.debugSnapshot());
            tag.put("YukkuriStatusView", view);
        } catch (RuntimeException ignored) {}
    }

    // ==== presentation adapter ====
    /** Private adapter, not another owner of command/reaction/panic or synchronized state. */
    private final class PresentationState implements PresentationAccess {
        @Override public YukkuriEntity owner() { return YukkuriEntity.this; }
        @Override public PresentationGoals.Running runningGoals() { return goals.runningGoals(); }
        @Override public YukkuriAction requestedAction() { return requestedAction; }
        @Override public int reactionTicks() { return reactionTicks; }
        @Override public String reactionEvent() { return reactionEvent; }
        @Override public String reactionExpression() { return reactionExpression; }
        @Override public String reactionMoment() { return YukkuriEntity.this.reactionMoment(); }
        @Override public String reactionFace() { return YukkuriEntity.this.reactionFace(); }
        @Override public String lingerFace() { return YukkuriEntity.this.lingerFace(); }
        @Override public boolean inLead() { return YukkuriEntity.this.inLead(); }
        @Override public boolean reactionReflex() { return reactionReflex; }
        @Override public boolean reactionDecorative() { return reactionDecorative; }
        @Override public long reactionStartedAt() { return reactionStartedAt; }
        @Override public void behavior(String behavior) { setBehavior(behavior); }
        @Override public void animation(YukkuriAction action) { setAnimation(action, false); }
        @Override public void animationId(String animation) { sync().animationId(animation); }
        @Override public void animationStart(long tick) { sync().animationStart(tick); }
        @Override public void expression(String expression) { sync().expression(expression); }
    }

    // Lazy owner-only helpers also work from superclass callbacks; no field initializer may replace them.
    private YukkuriSync sync;
    private YukkuriDamage damage;
    private YukkuriInteractions interactions;
    // Assigned only inside Mob.registerGoals; it owns the selector's exact Goal identity bindings.
    private YukkuriGoals goals;
    private KinProtection kinProtection;
    private KinWitness kinWitness;
    public RoamingGoal roaming() { return goals == null ? null : goals.roaming(); }
    public WildLookAroundGoal wildLook() { return goals == null ? null : goals.wildLook(); }
    /** Actual selector entries only; observing never starts or probes a Goal. */
    public List<String> runningGoalIds() { return goals.runningGoalIds(); }
    /** The actual running Goal owning MOVE right now, or null (exact identity, never a trace string or priority cutoff). */
    public Goal moveOwner() { return goals.moveOwner(); }
    public boolean isIdleMoveOwner(Goal goal) { return goals.isIdleMoveOwner(goal); }
    public boolean holdsExclusiveMove() { return goals.holdsExclusiveMove(); }
    public boolean holdsExclusiveControl() { return goals.holdsExclusiveControl(); }
    private YukkuriSync sync() {
        if (sync == null) sync = new YukkuriSync(this);
        return sync;
    }
    private YukkuriDamage damage() {
        if (damage == null) damage = new YukkuriDamage(this);
        return damage;
    }
    private YukkuriInteractions interactions() {
        if (interactions == null) interactions = new YukkuriInteractions(this);
        return interactions;
    }

    // These hooks expose the inherited field/base operation, never a recursively dispatched facade.
    PathNavigation directNavigation() { return navigation; }
    float lastHurtValue() { return lastHurt; }
    int panicTicksValue() { return panicTicks; }
    public int panicTicks() { return panicTicks; }
    public void setPanicTicks(int ticks) { panicTicks = ticks; }
    public boolean newbornStage() { return lifeStage() == FamilyLife.Stage.BABY.ordinal(); }
    YukkuriAction requestedActionValue() { return requestedAction; }
    boolean hurtBase(DamageSource source, float amount) {
        int previousHurt = hurtTime, previousDuration = hurtDuration;
        Vec3 previousMotion = getDeltaMovement();
        boolean accepted = super.hurt(source, amount);
        if (YukkuriLife.isWaterDamage(source)) Motor.velocity(this, previousMotion, "water_hurt");
        else if (operations != null && operations.pinned()) Motor.velocity(this, Vec3.ZERO, "pin_hold");
        if (source.is(DamageTypes.STARVE) || YukkuriLife.isWaterDamage(source) || BodyLife.isSilentLoss(source)) { hurtTime = previousHurt; hurtDuration = previousDuration; }
        return accepted;
    }
    @Override public void handleDamageEvent(DamageSource source) {
        if (!source.is(DamageTypes.STARVE) && !YukkuriLife.isWaterDamage(source) && !BodyLife.isSilentLoss(source)) super.handleDamageEvent(source);
    }
    @Override protected void playHurtSound(DamageSource source) {
        if (!source.is(DamageTypes.STARVE) && !BodyLife.isSilentLoss(source)) super.playHurtSound(source);
    }
    void dieBase(DamageSource source) { super.die(source); }
    void removeBase(Entity.RemovalReason reason) { super.remove(reason); }
    InteractionResult mobInteractBase(Player player, InteractionHand hand) { return super.mobInteract(player, hand); }
    void dropLeashBase(boolean broadcast, boolean dropItem) { super.dropLeash(broadcast, dropItem); }
    void initializeComponents() { components = new YukkuriComponents(this); }
    void registerComponentGoals(GoalSelector selector, PresentationGoals presentationGoals) {
        components.registerGoals(selector, presentationGoals);
    }
    void bindDriveExecutors(List<? extends Drive.Executor> executors) { components.bindDriveExecutors(executors); }
    void createMyon() { myon = new MyonLife(this); }
    void createSanction() { sanction = new Sanction(this); }
    void createMoldExile() { moldExile = new MoldExile(this); }
    void createDrivenOut() { drivenOut = new DrivenOut(this); }
    void createHeadwear() { headwear = new Headwear(this); }
    void createForageTrip() { forageTrip = new ForageTrip(this); }
    void createTreasure() { treasure = new TreasureLife(this); }
    void createCannibalism() { cannibalism = new Cannibalism(this); }
    void createOffering() { offering = new SelfOffering(this); }
    void createIndependence() { independence = new IndependenceLife(this); }
    void createWintering() { wintering = new WinteringLife(this); }
}
