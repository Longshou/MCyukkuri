package io.github.longshou.mcyukkuri.mind;

import io.github.longshou.mcyukkuri.entity.DomainHooks;
import io.github.longshou.mcyukkuri.social.TreasureUrge;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.entity.presentation.StateOverrides;
import io.github.longshou.mcyukkuri.settlement.BanditLook;
import net.minecraft.world.level.biome.Biome;

import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.body.BodyFood;
import io.github.longshou.mcyukkuri.body.RemainsRot;
import io.github.longshou.mcyukkuri.dialogue.NativeDialogue;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.RemainsEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.component.Interrupt;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.family.FamilyLife;
import io.github.longshou.mcyukkuri.family.Headcount;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.human.HumanNpc;
import io.github.longshou.mcyukkuri.interaction.OperationLife;
import io.github.longshou.mcyukkuri.life.Consumables;
import io.github.longshou.mcyukkuri.life.Poops;
import io.github.longshou.mcyukkuri.life.Sweets;
import io.github.longshou.mcyukkuri.life.Taste;
import io.github.longshou.mcyukkuri.motor.action.Pin;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.registry.ModItems;
import io.github.longshou.mcyukkuri.social.BondLevels;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.social.OwnerFear;
import io.github.longshou.mcyukkuri.social.OrphanBalance;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.Identity;
import io.github.longshou.mcyukkuri.status.PunishmentReaction;
import io.github.longshou.mcyukkuri.status.Sky;
import io.github.longshou.mcyukkuri.status.ThreatReaction;
import io.github.longshou.mcyukkuri.status.StatusEvents;
import io.github.longshou.mcyukkuri.status.YukkuriStatus;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * "Cannot take it easy" (ゆっくりできない): the one unease value every individual carries, wild, stray, settler, house
 * yukkuri and pet alike (docs/FEATURES.md).
 *
 * <p>Lecture basis (komicolle 40720 No.11518890): whenever a yukkuri feels it cannot take it easy its filling turns
 * sweeter; when that goes too far it goes mad, can only scream "yukkuri", and its filling becomes foul. No.11518802
 * lists this sickness (非油症, non-yukkuri syndrome) as one of the few things that kill without touching the core.
 *
 * <p>The value is authoritative here; {@code PetLife.stress} is now a view of it (status key {@code mood.unease}).
 * Pressures and reliefs come from two places: a slow sampler of real conditions (hunger, wounds, missing accessory,
 * fear, cold, rain, crowding, corpses, waste, home) and explicit {@link EmotionEvent} causes raised by gameplay
 * (bereavement, fright, being driven out, treatment, a returned accessory...).
 */
public final class MindLife {
    public enum Stage { CALM, UNEASY, DISTRESS, NON_YUKKURI }
    public enum Course { NONE, FRENZY, WITHERING }

    /** Unease thresholds. Ordinary life with a home and food settles near 0; see the balance table in the doc. The breaking point is each body's own ({@link #breakpoint}). */
    public static final float UNEASY = 35, DISTRESS = Sweetness.DISTRESS, RECOVERED = 70;
    /** How far below its breaking point a body is already on the edge ({@link #edge}): the warning band before the sickness. */
    public static final float EDGE = 8;
    /** The hope a shock must use up (a contrast of 1.5 or more) for the body to feel betrayed. */
    private static final float BETRAYED_HOPE = .5f;
    /** Ticks at the top before the mind breaks; the course after it (frenzy, withering, death) is {@link NonYukkuriCourse}. */
    public static final int ONSET_TICKS = 1200;
    private static final long PREVENTION_TICKS = 72000;
    /** One game day: how long an event-identity high-water mark stays active for shock deduplication (docs/features/behavior-and-mind.md). */
    private static final long EVENT_DEDUPE_TTL = 24000;
    private static final int SAMPLE = 100;
    /** Per minute while bound: about +4 over a 12 s pin and +7 over a 20 s board or box, on top of the start fright. */
    private static final float RESTRAINED = 20;
    private static final float PER_SAMPLE = SAMPLE / 1200f; // rates below are "per minute" (1200 ticks)
    /** Sampler steps in one minute: the `[mind] sweet` line sums one minute. */
    private static final int MINUTE = 1200 / SAMPLE;

    private final YukkuriEntity entity;
    private float unease, sweetness, sampleRate, lossLoad;
    private int breakingTicks, courseTicks, namings, shoutClock, moanClock, idleClock = -1, witherClock, poseTicks;
    /** Steady comfort paid out between two sampler steps outside it ({@link #soothe}); the next step counts it with its own causes. Transient. */
    private float soothed;
    /** This minute's sweetening, steady fall and one-off fall, and the steps it has run, for the `[mind] sweet` line. Transient. */
    private float minuteGain, minuteSteady, minuteRelief;
    private int minuteSteps;
    /** Loaded ticks this young one has spent awake with no kin, peaceful peer or kind human near; company heals it slowly. */
    private int aloneTicks;
    private int aloneCallClock;
    private boolean lonely;
    private boolean lonelySleepHold;
    public boolean lonely() { return lonely; }
    public int aloneTicks() { return aloneTicks; }
    public boolean seekingCompany() {
        var temp = entity.life().personality().temperament();
        return Loneliness.ageWeight(entity.family().age()) > 0f && aloneTicks > Loneliness.graceTicks(temp);
    }
    public float aloneness() {
        return Loneliness.aloneness(aloneTicks, Loneliness.graceTicks(entity.life().personality().temperament()));
    }
    private long preventionUntil;
    private Course course = Course.NONE;
    /** In the motionless lock-up (true) or the tremble bout (false) of the course, and the ticks left of it. Transient: a reload starts a fresh bout. */
    private int frenzyRecovery;
    private Loneliness.Company frenzyCompany = Loneliness.Company.NONE;
    private boolean rigid;
    private String heldAction = "";
    private int heldTicks;
    private Stage reported = Stage.CALM;
    /** A betrayal a shock felt (the hope it used, whose hand, when), shown on the next tick, after the hit's own reaction (transient). */
    private float betrayedHope;
    private UUID betrayer;
    private long betrayedAt;
    private boolean migrated;
    /** Last contribution per cause, rounded per minute, for status and traces. Transient. */
    private final Map<String, Float> causes = new LinkedHashMap<>();
    /** Until when the scream of a broken body no longer unsettles this one ({@link #heard}). Transient. */
    private long heardUntil;
    /** What this body has felt and hoped lately, and how numb it is (design: sweetness §3); only hope and numbness are saved. */
    private final Sweetness math = new Sweetness();
    private final ExcitedLeakState leak;
    private final EmotionCourse feeling;
    /** Comfort and activation (user 12-16 好受程度、激动程度): the one authority of how far a feeling may show now; saved. */
    private final MindMood mood = new MindMood();
    /** Shared escalation pressure for repeated forced greetings and unwanted naming (transient runtime state). */
    private final ForcedCall forcedCall = new ForcedCall();
    /** The comfort band last logged (`[mind] mood`), so a band change is one line. Transient. */
    private int moodBand;
    /** Hysteresis band for resting/walking sorrow faces ({@link SorrowFace}). Transient. */
    private SorrowFace.Band sorrowBand = SorrowFace.Band.NONE;

    public MindLife(YukkuriEntity entity) { this.entity = entity; leak = new ExcitedLeakState(entity); feeling = new EmotionCourse(entity); }

    /** The course of the current strong feeling (grief, fright, anger, joy) and its stages. */
    public EmotionCourse feeling() { return feeling; }
    /** The two mood numbers (MindMood): the face admission (FaceRules) and the status read them. */
    public MindMood mood() { return mood; }
    /** Shared escalation state for repeated forced greetings and unwanted naming. */
    public ForcedCall forcedCall() { return forcedCall; }

    // ---- reads ----------------------------------------------------------------------------------------------------
    public float unease() { return unease; }
    /** Rounded view used by the pet systems (former {@code PetLife.stress}). */
    public int stressView() { return Math.round(unease); }
    /** Accumulated sweetening of the filling, 0-100: rises only in distress, falls only by the comfort the body feels (the sampler and {@link #add}). */
    public float sweetness() { return sweetness; }
    /** Sustained unhealed emotional loss load (0..{@link UneaseLevels#MAX_LOSS_LOAD}) feeding {@code loss_grief}. */
    public float lossLoad() { return lossLoad; }
    /** Trait and life-stage snapshot used by {@link UneaseLevels}. */
    public UneaseLevels.Traits traits() {
        var p = entity.life().personality();
        var st = entity.family().stage();
        return new UneaseLevels.Traits(p.selfControl(), p.boldness(), p.attachment(),
                st == FamilyLife.Stage.BABY, st == FamilyLife.Stage.JUVENILE, st == FamilyLife.Stage.ADULT);
    }
    /** True when this body believes it has a living carer (owner, foster parent, or non-gone/non-severed parent). */
    public boolean hasLivingCarer() {
        if (entity.pet().isPet()) return true;
        var fam = entity.family();
        var foster = fam.fosterParent();
        if (foster != null && !fam.absenceGone(foster)) return true;
        return (fam.mother() != null || fam.father() != null) && !fam.disowned() && !fam.orphaned();
    }
    /** Whether this body is unable to live on its own and its carer is gone (never true for a healthy adult or from hunger/luck). */
    public float helplessness(boolean carerGoneOverride) {
        boolean carerGone = carerGoneOverride || !hasLivingCarer();
        boolean baby = entity.family().stage() == FamilyLife.Stage.BABY;
        boolean crippled = entity.body().footBurned();
        boolean blind = entity.hasEffect(MobEffects.BLINDNESS);
        boolean heldFast = Pin.predatorHeld(entity) != null || ParentCarry.predatorHeld(entity) != null
                || switch (entity.operations().pose()) {
                    case PIN, FIXED, HOOK -> true;
                    case BOX -> !entity.operations().calmInBox();
                    default -> false;
                };
        return UneaseLevels.helplessness(baby, crippled, blind, heldFast, carerGone);
    }
    private UneaseLevels.LossContext lossContext(Loneliness.Company nearCompany) {
        var fam = entity.family();
        boolean hasYoung = fam.hasDependentYoung();
        boolean hasKinLeft = hasYoung || nearCompany == Loneliness.Company.KIN || fam.hasLivingKnownKin();
        boolean hasNewCarer = entity.pet().isPet()
                || fam.fosterParent() != null && !fam.absenceGone(fam.fosterParent())
                || (fam.orphaned() || fam.disowned()) && nearCompany != Loneliness.Company.NONE;
        return new UneaseLevels.LossContext(helplessness(false), hasKinLeft, hasYoung, hasNewCarer, comforted());
    }
    /** The unease this body breaks at, 88-96 by its current self-control (Sweetness#breakpoint); never stored. */
    public float breakpoint() { return Sweetness.breakpoint(entity.life().personality().selfControl()); }
    /** On the edge: not broken, and within {@link #EDGE} of its breaking point or past it while the onset clock runs. */
    public boolean edge() { return !nonYukkuri() && unease >= breakpoint() - EDGE; }
    public Course course() { return course; }
    public int courseTicks() { return courseTicks; }
    public int namings() { return namings; }
    private String givenName = "";
    /** Own sound-alike name (zh key into {@link GivenNames}); empty until drawn. */
    public String givenName() { return givenName; }
    /** Draw the own name once (first server tick); no-op when already set. */
    public void ensureGivenName() { if (givenName.isEmpty()) givenName = GivenNames.draw(entity); }
    public String givenLabel() {
        var e = GivenNames.find(entity.getVariant().dialogueSpecies(), givenName);
        return e == null ? "" : e.zh() + "/" + e.ja() + "/" + e.en();
    }
    public boolean nonYukkuri() { return course != Course.NONE; }
    public boolean inFrenzy() { return course == Course.FRENZY; }
    public boolean rigid() { return rigid; }
    /** Stage-1 lonely young may stagger toward remembered kin, home or company between rigid bouts; WITHERING and adult cases stay rooted. */
    public boolean seeksInFrenzy() { return inFrenzy() && !rigid && seekingCompany(); }
    public long preventionRemaining() { return Math.max(0, preventionUntil - entity.level().getGameTime()); }
    public Stage stage() {
        if (course != Course.NONE) return Stage.NON_YUKKURI;
        return unease >= DISTRESS ? Stage.DISTRESS : unease >= UNEASY ? Stage.UNEASY : Stage.CALM;
    }
    public String stageId() {
        return course == Course.NONE ? stage().name().toLowerCase(Locale.ROOT) : "non_yukkuri_" + course.name().toLowerCase(Locale.ROOT);
    }
    public String causesText() {
        if (causes.isEmpty()) return "none";
        var text = new StringBuilder();
        causes.forEach((k, v) -> { if (Math.abs(v) >= .05f) text.append(text.length() == 0 ? "" : " ").append(k).append(v > 0 ? "+" : "").append(Math.round(v * 10) / 10f); });
        return text.length() == 0 ? "none" : text.toString();
    }
    /** Foul once the mind has broken. */
    public boolean foulFilling() { return nonYukkuri(); }

    // ---- writes ---------------------------------------------------------------------------------------------------
    /** Prevents onset for three game days; an existing course continues under its normal rules. */
    public void preventSyndrome() {
        preventionUntil = entity.level().getGameTime() + PREVENTION_TICKS;
        breakingTicks = 0;
    }

    /**
     * A felt pressure or a one-off comfort (pet systems, naming, gameplay events). Every positive push follows the one rule
     * ({@link UneaseLevels#push}) toward its cause's target level. Relief works at half strength once the mind has broken.
     * A relief is comfort the body feels: it takes {@link Sweetness#FALL} sweetness per point when it leaves the body out of distress
     * ({@link #relieved}). A write that is no comfort (a command, a scene) goes through {@link #set}.
     */
    public void add(float delta, String cause) {
        if (entity.level().isClientSide) return;
        if (delta > 0) delta = UneaseLevels.push(delta, unease, UneaseLevels.level(cause, traits()));
        addRaw(delta, cause);
    }
    private void addRaw(float delta, String cause) {
        if (delta < 0 && nonYukkuri()) delta *= .5f;
        unease = Math.clamp(unease + delta, 0f, 100f);
        if (cause != null && Math.abs(delta) >= 1) note(cause + (delta > 0 ? " +" : " ") + Math.round(delta * 10) / 10f);
        if (delta < 0 && unease < DISTRESS && relieves()) relieved(-delta, cause);
    }
    /**
     * Steady comfort that a system pays out in small steps outside the sampler (a nest shared with kin, a clean swaddle, a keepsake by the
     * bed, a lick): it eases unease at once like {@link #add}, but lowers sweetness as the sampler's steady comfort does, only while calm.
     */
    public void soothe(float amount, String cause) {
        if (entity.level().isClientSide) return;
        unease = Math.clamp(unease - (nonYukkuri() ? amount * .5f : amount), 0f, 100f);
        soothed += amount;
        if (cause != null && amount >= 1) note(cause + " -" + Math.round(amount * 10) / 10f);
    }
    /**
     * Sweetness falls by comfort only in a body that can feel it: not broken, not held still (cold-stiff, carried, a scene hold: the sweetness
     * is frozen there), and not at the onset or peak of a grief, fright or anger.
     */
    private boolean relieves() {
        if (nonYukkuri() || entity.inert()) return false;
        var kind = feeling.kind();
        var stage = feeling.stage();
        return !(kind == EmotionCourse.Kind.GRIEF || kind == EmotionCourse.Kind.TERROR || kind == EmotionCourse.Kind.RAGE)
                || stage != EmotionCourse.Stage.ONSET && stage != EmotionCourse.Stage.PEAK;
    }
    /** A one-off comfort of {@code relief} unease that left the body out of distress. */
    private void relieved(float relief, String cause) {
        float fall = Math.min(sweetness, Sweetness.fall(relief));
        if (fall <= 0) return;
        sweetness -= fall;
        minuteRelief += fall;
        if (fall >= 1) GameplayLog.event(entity, "mind", "sweet relief cause={} relief={} fall={} unease={} sweetness={}",
                cause, round(relief), round(fall), round(unease), round(sweetness));
    }
    /** The pit role's own dirt/contempt/waste pressure stays visible without sweetening on its own; other causes still add normally. */
    public void addSlavePressure(float delta, String cause) {
        if (entity.settlement().society().pitPressureProtected() && delta > 0) {
            float lvl = Math.min(UNEASY, UneaseLevels.level(cause, traits()));
            addRaw(UneaseLevels.push(delta, unease, lvl), cause);
            return;
        }
        add(delta, cause);
    }
    /** A direct write that is no felt comfort (status command, scene setup): sweetness does not move. */
    public boolean set(float value) { unease = Math.clamp(value, 0f, 100f); if (unease < breakpoint()) breakingTicks = 0; return true; }
    public boolean setSweetness(float value) { sweetness = Math.clamp(value, 0f, 100f); return true; }
    /** Testing door: start the sickness now (frenzy) or jump to the withering course. */
    public boolean force(String what) {
        switch (what) {
            case "frenzy" -> { unease = 100; begin(); }
            case "withering" -> { unease = 100; begin(); courseTicks = frenzyTicks(); course = Course.WITHERING; }
            case "recover" -> { course = Course.NONE; courseTicks = 0; breakingTicks = 0; lossLoad = 0; unease = Math.min(unease, RECOVERED); }
            default -> { return false; }
        }
        return true;
    }

    /** A gameplay cause; dialogue playback never supplies or decodes this input. */
    public void felt(EmotionEvent event) { felt(event, false, true, 100); }
    /** {@code about}: whom the feeling is about, or null. */
    public void felt(EmotionEvent event, UUID about) { felt(event, false, true, 100, false, about); }
    /** A cause with a known actor: a reliever's comfort raises its hope, and a blow or word from the last reliever is felt up to double. */
    public void feltBy(EmotionEvent event, UUID actor) { felt(event, false, true, 100, false, actor); }
    public void feltBelow(EmotionEvent event, float ceiling) { felt(event, false, true, ceiling); }
    /** The same real event and cooldown, but as pressure intrinsic to the slave's pit conditions. */
    public void feltSlavePressure(EmotionEvent event) { felt(event, true, false, 100); }
    /** {@link #feltSlavePressure(EmotionEvent)} with an explicit magnitude and event identity for same-event dedupe. */
    public void feltSlavePressure(EmotionEvent event, float mag, String eventId) { felt(event, mag, eventId, true, false, 100, false, null); }
    /** Unease magnitude of losing {@code lost} (null: unborn stem brood) from this body's stats, bond and helplessness. */
    public float deathMag(UUID lost, UUID lostPartner) {
        var p = entity.life().personality();
        return UneaseLevels.emotionalBlow(Bonds.bondStrength(entity, lost, lostPartner),
                p.attachment(), p.selfControl(), p.boldness(), deathLivingBy(lost, lostPartner), helplessness(false), 1f);
    }
    private float deathLivingBy(UUID lost, UUID lostPartner) {
        if (lost == null || !(entity.level() instanceof ServerLevel)) return 1f;
        var rel = Bonds.lostRelation(entity, lost, lostPartner);
        return switch (rel) {
            case PARTNER, MOTHER, FATHER -> 1.15f;
            case CHILD -> 1.0f;
            case OTHER -> .85f;
        };
    }
    /**
     * An emotional blow (loss of kin/owner, abandonment/exile, witnessed torture or eating of kin):
     * goes through {@link Sweetness.Channel#LOSS} for event dedupe and mild repeat damping, adds to the sustained {@code lossLoad}
     * (which presses for days until healed by kin, young, new carer, comfort or time), and applies the immediate shock toward
     * the emotional ceiling (the one path allowed past {@link Sweetness#BREAK_LOW}).
     */
    public Sweetness.Felt emotionalBlow(float bond, float livingBy, float torture, float scale, boolean carerGoneOverride,
                                        String act, String eventId, UUID actor) {
        if (entity.level().isClientSide || !entity.isAlive() || entity.inert() || entity.body().dying()) return Sweetness.Felt.ZERO;
        var p = entity.life().personality();
        float h = helplessness(carerGoneOverride);
        float mag = UneaseLevels.emotionalBlow(bond, p.attachment(), p.selfControl(), p.boldness(), livingBy, h, torture) * Math.max(0f, scale);
        if (mag <= 0f) return Sweetness.Felt.ZERO;
        long now = entity.level().getGameTime();
        var felt = math.impulse(Sweetness.Channel.LOSS, now, mag, actor, false, act, eventId, GriefMath.LOSS_TAU, EVENT_DEDUPE_TTL);
        if (felt.felt() <= 0f) return felt;
        lossLoad = Math.min(UneaseLevels.MAX_LOSS_LOAD, lossLoad + felt.felt());
        float shockLvl = Math.max(UneaseLevels.LOSS_SHOCK_FLOOR, lossLoad * 1.08f);
        float delta = UneaseLevels.push(felt.felt() * UneaseLevels.LOSS_SHOCK_SHARE, unease, shockLvl);
        addRaw(delta, act);
        GameplayLog.event(entity, "mind", "emotional blow act={} bond={} helpless={} torture={} mag={} felt={} lossLoad={} delta={} unease={} event={}",
                act, round(bond), round(h), round(torture), round(mag), round(felt.felt()), round(lossLoad), round(delta), round(unease), eventId);
        if (felt.hope() >= BETRAYED_HOPE) { betrayedHope = felt.hope(); betrayer = actor; betrayedAt = now; }
        return felt;
    }
    /** Witnessing a close kin tortured by a human, predator or while held fast/pinned. */
    public void witnessedKinTorture(YukkuriEntity victim, Entity attacker, float loss) {
        if (entity.level().isClientSide || !entity.isAlive() || entity.inert() || entity.body().dying()) return;
        float bond = Bonds.bondStrength(entity, victim.getUUID(), victim.family().partner());
        if (bond < .45f) return;
        float livingBy = deathLivingBy(victim.getUUID(), victim.family().partner());
        float severity = .32f + .28f * Sweetness.ramp(loss, .5f, 3f);
        long now = entity.level().getGameTime();
        String eventId = "witness_torture:" + victim.getUUID() + ":" + (now / 100L);
        emotionalBlow(bond, livingBy, 1.35f, severity, false, "kin_tortured", eventId, attacker == null ? null : attacker.getUUID());
    }
    /** Witnessing a recognized kin's remains being eaten (credited once per corpse). */
    public void witnessedKinEaten(CompoundTag remainsData, Entity eater) {
        if (entity.level().isClientSide || !entity.isAlive() || entity.inert() || entity.body().dying()) return;
        if (!remainsData.hasUUID("Identity")) return;
        UUID dead = remainsData.getUUID("Identity");
        UUID deadPartner = remainsData.hasUUID("Partner") ? remainsData.getUUID("Partner") : null;
        float bond = Bonds.bondStrength(entity, dead, deadPartner);
        if (bond < .45f) return;
        float livingBy = deathLivingBy(dead, deadPartner);
        emotionalBlow(bond, livingBy, 1.25f, .65f, false, "kin_eaten", "witness_eaten:" + dead, eater == null ? null : eater.getUUID());
    }
    /** Losing a bonded owner in sight (custody release already cleared {@code isPet()}). */
    public void ownerDied(UUID ownerId) {
        float trust = entity.life().personality().trust(ownerId);
        float bond = .45f + .55f * Sweetness.ramp(trust, 0, 100);
        emotionalBlow(bond, 1.2f, 1f, 1f, true, "owner_died", GriefMath.kinLossId(ownerId), ownerId);
    }
    /** Being cast out or abandoned by its own parent or household. */
    public void castOut(UUID driver, boolean byGuardian) {
        float bond = byGuardian ? .9f : .55f;
        float livingBy = byGuardian ? 1.15f : 1f;
        long bucket = entity.level().getGameTime() / 2400L;
        emotionalBlow(bond, livingBy, 1f, 1f, byGuardian, "cast_out", "cast_out:" + driver + ":" + bucket, driver);
    }
    /**
     * A real wound on the body, graded by health {@code loss}. One still fighting on answers it with anger instead of taking fright
     * (YukkuriEntity#fightsOn). A person's blow is felt as the pain alone: whether anger or fright follows is decided with the stance
     * ({@code status/StruckResponse}), so the face cannot say something else than the body does.
     */
    public void wounded(boolean fightingOn, Entity attacker, float loss) {
        UUID actor = attacker == null ? null : attacker.getUUID();
        String eventId = EmotionEvent.woundEventId(PunishmentReaction.isHuman(attacker), actor, entity.level().getGameTime());
        if (PunishmentReaction.isHuman(attacker)) shockOnly(EmotionEvent.WOUND_DISTRESS, EmotionEvent.woundMagnitude(loss), eventId, actor);
        else felt(EmotionEvent.WOUND_DISTRESS, EmotionEvent.woundMagnitude(loss), eventId, false, true, 100, fightingOn, actor);
    }
    /** The shock and the reflex of an event without the course it would set off. */
    public void shockOnly(EmotionEvent event, float mag, String eventId, UUID actor) {
        if (entity.level().isClientSide) return;
        triggerStimulus(event, mag, eventId, actor, entity.level().getGameTime(), true, null, null);
        impulse(event.channel, mag, actor, event.byActor(), event.bucket, eventId, event.tau(), 100, false);
    }
    /** A stranger's scuffle gives a passing startle. Keep the shock and the scare reflex without starting or replacing a course.
     * The sight of the wound and of the blow can report the same hit. Credit its stronger report once. */
    public void witnessedScuffle(EmotionEvent event, UUID attacker) {
        long now = entity.level().getGameTime();
        String eventId = EmotionEvent.witnessEventId(attacker, now);
        triggerStimulus(event, event.delta, eventId, null, now, true, null, null);
        impulse(event.channel, event.delta, null, event.bucket, eventId, event.tau(), 100);
    }
    /**
     * Witnessed harm to {@code victim} by {@code attacker}, scaled by injury {@code loss} and bond closeness, and deduped with
     * {@link #witnessedScuffle} by shared same-tick event id (#24). Returns false when the victim is a hostile predator unrelated to the witness.
     */
    public boolean feltWitnessed(EmotionEvent event, YukkuriEntity victim, Entity attacker, float loss, float ceiling) {
        if (entity.level().isClientSide) return false;
        float closeness = victim == null ? 0f : Bonds.closeness(entity, victim.getUUID(), null);
        if (victim != null && victim.profile().dangerToYukkuri() && closeness < .15f) return false;
        float scale = EmotionEvent.witnessScale(loss, closeness);
        UUID actor = attacker == null ? null : attacker.getUUID();
        long now = entity.level().getGameTime();
        String eventId = EmotionEvent.witnessEventId(actor, now);
        triggerStimulus(event, event.delta * scale, eventId, actor, now, true, null, null);
        if (event.course != null && !entity.life().isSleeping()) feeling.begin(event, actor, scale);
        if (!event.marker()) {
            impulse(event.channel, event.delta * scale, actor, event.byActor(), event.bucket, eventId, event.tau(), ceiling, false);
        }
        return true;
    }
    /** The last shock in either of the two channels used by an onlooker. */
    public long sinceWitnessShock() {
        return Math.min(since(null, EmotionEvent.WITNESSED_WOUND.bucket), since(null, EmotionEvent.FRIGHTENED.bucket));
    }
    /**
     * The same cause at another magnitude ({@code mag}, above 0: the unease of a shock, the unease a relief takes off), for one real event that
     * one place reports as {@code eventId} (null: its own event): its other reports and later, larger stages are credited once ({@link Sweetness#impulse}).
     */
    public void felt(EmotionEvent event, float mag, String eventId) { felt(event, mag, eventId, false, true, 100, false, null); }
    /** Same as {@link #felt(EmotionEvent, float, String)} with the actor whose hand caused it (betrayal contrast and per-hand buckets). */
    public void felt(EmotionEvent event, float mag, String eventId, UUID actor) {
        felt(event, mag, eventId, false, true, 100, false, actor);
    }
    /**
     * Same as {@link #feltBy(EmotionEvent, UUID)} with the recency damping {@code factor} (0..1) of this click already read from
     * {@link #careDamping} (one click, one fatigue step), and optional {@code eventId} for same-tick dedupe.
     */
    public void feltScaled(EmotionEvent event, float factor, UUID actor, String eventId) {
        if (entity.level().isClientSide) return;
        long now = entity.level().getGameTime();
        if (factor >= .5f) triggerStimulus(event, Math.abs(event.delta) * factor, eventId, actor, now, true, null, null);
        if (event.resolves() != null) feeling.resolve(event.resolves());
        var eventCourse = event.course;
        if (eventCourse != null && !entity.life().isSleeping() && factor > 0) {
            if (eventCourse.kind() == EmotionCourse.Kind.JOY) math.joy(now, eventCourse.power() * factor, actor);
            feeling.begin(event, actor);
        }
        if (event.marker()) return;
        if (event.delta < 0) easeScaled(Math.abs(event.delta), factor, event.bucket, actor);
        else impulseWithFactor(event.channel, event.delta, factor, actor, event.bucket, eventId, 100);
    }
    private void felt(EmotionEvent event, boolean slavePressure, boolean askLeak, float ceiling) {
        felt(event, slavePressure, askLeak, ceiling, false, null);
    }
    private void felt(EmotionEvent event, boolean slavePressure, boolean askLeak, float ceiling, boolean fightBack, UUID actor) {
        felt(event, Math.abs(event.delta), null, slavePressure, askLeak, ceiling, fightBack, actor);
    }
    /** Variant allowing callers with a sharper live stimulus (predator, thunder distance) to pass it once while preserving flinch and mood rules. */
    public void feltWithStimulus(EmotionEvent event, float intensity, float suddenness, boolean joy, String label, UUID about) {
        if (entity.level().isClientSide) return;
        felt(event, Math.abs(event.delta), null, false, true, 100, false, about,
                new ExcitedLeak.StimulusParams(intensity, suddenness, joy), label);
    }
    private void triggerStimulus(EmotionEvent event, float mag, String eventId, UUID actor, long now, boolean askLeak,
                                 ExcitedLeak.StimulusParams override, String overrideLabel) {
        if (!askLeak) return;
        if (event == EmotionEvent.WITNESSED_WOUND && sinceWitnessShock() >= event.cooldown) startle();
        boolean predator = "predator".equals(overrideLabel);
        boolean fresh = math.since(now, event.byActor() ? actor : null, event.bucket) >= event.cooldown;
        // Restore origin/main mood activation (FRIGHTENED, INSULTED, PRAISED) and fresh TERROR flinch exactly.
        if (ExcitedLeak.startsMood(event.name()) && (fresh || predator)) startle(predator ? 4 : SPIKE);
        if (ExcitedLeak.shouldFlinch(fresh, event.channel == null ? null : event.channel.name())) entity.flinch();
        if (!fresh && !predator) return;
        boolean isJoy = override != null ? override.joy()
                : event.course != null && event.course.kind() == EmotionCourse.Kind.JOY;
        float joyPower = isJoy && event.course != null ? event.course.power() : 0f;
        var params = override != null ? override
                : ExcitedLeak.fromEvent(event.channel == null ? null : event.channel.name(), mag, isJoy, joyPower);
        if (params == null) return;
        String label = overrideLabel != null ? overrideLabel : event.bucket;
        String eventKey = predator ? "predator" : (eventId != null ? "ev:" + eventId : event.bucket);
        long holdTicks = Math.max(200L, event.cooldown);
        leak.spike(params.intensity(), params.suddenness(), params.joy(), label, eventKey, holdTicks, now);
    }
    /**
     * {@code fightBack}: the wound landed on a body fighting on, so its anger at the attacker answers it instead of a fright. An acute cause
     * (positive) is a shock that habituates by its bucket, a relief eases by its giver's bucket; a marker only starts its course.
     */
    private void felt(EmotionEvent event, float mag, String eventId, boolean slavePressure, boolean askLeak, float ceiling,
                      boolean fightBack, UUID actor) {
        felt(event, mag, eventId, slavePressure, askLeak, ceiling, fightBack, actor, null, null);
    }
    private void felt(EmotionEvent event, float mag, String eventId, boolean slavePressure, boolean askLeak, float ceiling,
                      boolean fightBack, UUID actor, ExcitedLeak.StimulusParams override, String overrideLabel) {
        if (entity.level().isClientSide) return;
        long now = entity.level().getGameTime();
        triggerStimulus(event, mag, eventId, actor, now, askLeak, override, overrideLabel);
        // A relief whose cause is gone resolves the course that cause set off, before its own joy begins.
        if (event.resolves() != null) feeling.resolve(event.resolves());
        var eventCourse = event.course;
        if (eventCourse != null && !entity.life().isSleeping()) {
            if (eventCourse.kind() == EmotionCourse.Kind.JOY) math.joy(now, eventCourse.power(), actor);
            if (fightBack && eventCourse.kind() == EmotionCourse.Kind.TERROR) feeling.fightBack(entity.fightingOpponent());
            else feeling.begin(event, actor);
        }
        if (event.marker()) return;
        if (event.delta < 0) ease(mag, event.bucket, actor, event.tau());
        else impulse(event.channel, mag, actor, event.byActor(), event.bucket, eventId, event.tau(), ceiling, slavePressure);
    }

    /**
     * One perceived acute event: it lifts unease by what the body feels of it (habituation, fatigue, numbness and a betrayed hope meter it);
     * it never sweetens by itself, only the distress it leaves does (the sampler). Nothing happens to a body that is cold-stiff, held by a
     * scene, dying or loaded away, and word and sight channels need it awake (pain still wakes a sleeper).
     * {@code actor}: whoever caused it (null: no one, so no contrast); {@code bucket}: the act, so that repeating it habituates.
     */
    public void shock(Sweetness.Channel channel, float magnitude, UUID actor, String bucket) {
        impulse(channel, magnitude, actor, bucket, null, 300, 100);
    }
    /**
     * The one entry of an acute, repeat-prone event that has a hand behind it: {@link #shock} with the act's own fade {@code tau} (ticks), an
     * {@code eventId} when several writers or stages report one real event (credited once, by its high-water mark) and a {@code ceiling} unease
     * it cannot lift the body past. The act habituates per {@code actor} (null: for everyone alike).
     */
    public Sweetness.Felt impulse(Sweetness.Channel channel, float magnitude, UUID actor, String act, String eventId, int tau, float ceiling) {
        return impulse(channel, magnitude, actor, true, act, eventId, tau, ceiling, false);
    }
    /**
     * {@link #impulse} with the recency damping {@code factor} (0..1) of this click already read from {@link #careDamping} (one click, one
     * fatigue step): does not touch any habituation bucket again, while still applying channel gating, event dedupe, betrayal contrast and numbness.
     */
    public Sweetness.Felt impulseWithFactor(Sweetness.Channel channel, float magnitude, float factor, UUID actor, String act, String eventId, float ceiling) {
        if (entity.level().isClientSide || !entity.isAlive() || entity.inert() || entity.body().dying()
                || channel.needsAwake() && entity.life().isSleeping()) return Sweetness.Felt.ZERO;
        long now = entity.level().getGameTime();
        var felt = math.impulseWithFactor(now, magnitude, factor, actor, eventId, EVENT_DEDUPE_TTL);
        if (felt.felt() <= 0) return felt;
        float lvl = Math.min(ceiling, UneaseLevels.level(act, traits()));
        float delta = UneaseLevels.push(felt.felt(), unease, lvl);
        addRaw(delta, act);
        GameplayLog.event(entity, "mind", "shock ch={} mag={} felt={} h={} f={} hope={} unease={} act={} actor={} event={}", channel, magnitude, round(felt.felt()),
                round(felt.h()), round(felt.f()), round(felt.hope()), round(unease), act, actor, eventId);
        if (felt.hope() >= BETRAYED_HOPE) { betrayedHope = felt.hope(); betrayer = actor; betrayedAt = now; }
        return felt;
    }
    private Sweetness.Felt impulse(Sweetness.Channel channel, float magnitude, UUID actor, boolean byActor, String act, String eventId, int tau,
                                   float ceiling, boolean slavePressure) {
        if (entity.level().isClientSide || !entity.isAlive() || entity.inert() || entity.body().dying()
                || channel.needsAwake() && entity.life().isSleeping()) return Sweetness.Felt.ZERO;
        long now = entity.level().getGameTime();
        // felt.hope() is the hope this shock used up: 0.5 or more is the betrayal of the hand that had just comforted it.
        var felt = math.impulse(channel, now, magnitude, actor, byActor, act, eventId, tau, EVENT_DEDUPE_TTL);
        if (felt.felt() <= 0) return felt;
        float lvl = Math.min(ceiling, UneaseLevels.level(act, traits()));
        if (slavePressure && entity.settlement().society().pitPressureProtected()) lvl = Math.min(lvl, UNEASY);
        float delta = UneaseLevels.push(felt.felt(), unease, lvl);
        addRaw(delta, act);
        GameplayLog.event(entity, "mind", "shock ch={} mag={} felt={} h={} f={} hope={} unease={} act={} actor={} event={}", channel, magnitude, round(felt.felt()),
                round(felt.h()), round(felt.f()), round(felt.hope()), round(unease), act, actor, eventId);
        if (felt.hope() >= BETRAYED_HOPE) { betrayedHope = felt.hope(); betrayer = actor; betrayedAt = now; }
        return felt;
    }

    /**
     * A comfort of {@code amount} unease from {@code actor}, damped by what that hand has just given ({@code tau} ticks: the bucket's fade;
     * 0: never damped, as a returned accessory). One click, one bucket step: a caller that already read the damping of its click passes the
     * factor to {@link #easeScaled}. Returns the unease it took off.
     */
    public float ease(float amount, String act, UUID actor, int tau) {
        float factor = tau == 0 ? 1 : math.careDamping(entity.level().getGameTime(), actor, act, tau).factor();
        return easeScaled(amount, factor, act, actor);
    }
    /** {@link #ease} with the damping {@code factor} (0..1) of this click already read from {@link #careDamping}. */
    public float easeScaled(float amount, float factor, String act, UUID actor) {
        if (entity.level().isClientSide) return 0;
        float relief = amount * factor;
        if (actor != null) {
            var personality = entity.life().personality();
            math.relief(entity.level().getGameTime(), relief, actor, personality.trust(actor), personality.intelligence() / 100f, personality.fear(actor));
        }
        add(-relief, act);
        GameplayLog.event(entity, "mind", "ease act={} actor={} amount={} factor={} relief={} unease={}", act, actor, round(amount), round(factor), round(relief), round(unease));
        return relief;
    }
    /** One care click by {@code actor} in the group {@code act}: its damping factor and what it met; read once per click. */
    public Sweetness.Damp careDamping(UUID actor, String act, int tau) { return math.careDamping(entity.level().getGameTime(), actor, act, tau); }
    /** Ticks since {@code actor} last did {@code act} to this body ({@link Long#MAX_VALUE}: not lately). */
    public long since(UUID actor, String act) { return math.since(entity.level().getGameTime(), actor, act); }
    /**
     * The hand that had just comforted it hurts it (the hope it raised was used up by the blow or the cruel word): it stands blank or ashamed
     * by its wits, as in the discipline contrast, and says so. Shown a tick after the shock: a real blow is felt inside the damage, before the
     * struck reaction cuts speech and picks its own face. When the discipline already played that startle for the same act, only the line is added.
     */
    private void betrayed() {
        UUID actor = betrayer;
        betrayer = null;
        if (nonYukkuri() || entity.life().isSleeping() || entity.body().dying()) return;
        String line = pick("betrayed", "");
        if (feeling.contrastSince(betrayedAt)) { if (!line.isEmpty()) entity.speak(line); }
        else entity.forceReaction(CourseFaces.contrast(Chastening.understands(entity.life().personality().intelligence())), line, FaceRules.Tier.MEDIUM);
        GameplayLog.event(entity, "mind", "betrayed hope={} actor={}", round(betrayedHope), actor);
    }
    /** Predators never sweeten; the young sweeten faster than the adult yardstick and a big body slower. */
    private float size() { return entity.getVariant().isPredator() ? 0 : Sweetness.size(BodyFood.capacity(entity)); }
    private static float round(float value) { return Math.round(value * 100) / 100f; }

    /** A sudden impact or sight raises activation at once. Comfort still falls at its own speed. */
    public void startle() { startle(SPIKE); }
    private void startle(float level) { if (!entity.inert()) mood.spike(level); }

    /** The shared physiological reflex, including physical sensations that do not write unease (drops, grips, dying). */
    public void senseStimulus(float intensity, float suddenness, boolean joy, String label, String eventKey, long holdTicks) {
        if (entity.level().isClientSide) return;
        leak.spike(intensity, suddenness, joy, label, eventKey, holdTicks, entity.level().getGameTime());
        startle(SPIKE);
    }

    /** A squeezing hand's question to the bladder ({@link ExcitedLeakState#squeezed}). */
    public void senseSqueeze(float force, int ticks, float fear, long heldSince) { leak.squeezed(force, ticks, fear, heldSince); }

    public boolean leakCooling() { return leak.cooling(entity.level().getGameTime()); }

    public void deliberateLeak(float amount, float width) {
        if (!entity.level().isClientSide) leak.deliberate(amount, width, entity.level().getGameTime());
    }

    /** A real urine release on another path (the toilet trips) leaves the same skin-drawn flow the startle leak uses. */
    public void wetLeak() {
        if (!entity.level().isClientSide) leak.wet(entity.level().getGameTime());
    }

    /** A full bladder wet a closed leaf or cloth wrap: same reaction and cooldown as an excited leak, no ground puddle or bare flow. */
    public void wetWrap(float amount) {
        if (!entity.level().isClientSide) leak.wetWrap(amount, entity.level().getGameTime());
    }

    /** Whether it is leaking or still taking in that it did. */
    public boolean leaking() { return leak.occupies(entity.level().getGameTime()); }
    /** The face of a leak made on purpose; "" for one that happens to the body, which never has a face. */
    public String tauntLeakFace() { return leak.tauntFace(entity.level().getGameTime()); }

    /**
     * Called by LifeMeal at the step a meal is swallowed. {@code petSweet}: Sweets.eaten already eased a pet. {@code glad}: the swallow
     * was pleasant and not grudging, reluctant, guarded or chastened; only a glad swallow comforts (a tearful one is food, not ease).
     */
    public void ate(ItemStack swallowed, boolean petSweet, int taste, boolean glad) {
        if (entity.level().isClientSide) return;
        var entry = io.github.longshou.mcyukkuri.life.FoodTable.entry(swallowed, entity);
        if (entry.spicy() || Consumables.kind(swallowed) == Consumables.Kind.SPICY) { add(6, "spicy"); return; }
        if (entry.sweet() || Sweets.is(swallowed)) { if (!petSweet && glad) add(-8, "sweets"); return; }
        if (entry.spoilt() || entry.toxic()) {
            impulse(Sweetness.Channel.PAIN, EmotionEvent.BITTER_TASTE.delta(), null, "bitter", null, EmotionEvent.BITTER_TASTE.tau(), 100);
            return;
        }
        if (entry.grassLike()) {
            float delta = Taste.grassUnease(taste, -3f, EmotionEvent.BITTER_TASTE.delta());
            if (delta > 0) impulse(Sweetness.Channel.PAIN, delta, null, "bitter", null, EmotionEvent.BITTER_TASTE.tau(), 100);
            else if (delta < 0 && glad) add(delta, "meal");
            return;
        }
        if (entry.waste() || swallowed.is(ModItems.WASTE.get())) { addSlavePressure(10, "waste_meal"); return; }
        if (glad) add(entry.warm() ? -5 : -3, "meal");
    }

    /**
     * The delayed swallow of a non-item bite from a living body or remains: always yukkuri filling (BodyFood.live, CorpseFood.bite).
     * It is a predator's ordinary meal; an ordinary yukkuri eating its own kind feels no comfort from it (its guilt is Cannibalism's).
     */
    public void ate(BodyFood.Bite swallowed) {
        if (entity.level().isClientSide || swallowed == null || swallowed.isEmpty()) return;
        if ("foul".equals(swallowed.taste()) || swallowed.odor() >= 90) { add(12, "foul_filling"); return; }
        if ("stale".equals(swallowed.taste()) || swallowed.odor() >= 60) { add(6, "stale_filling"); return; }
        // Tasted only here, never fed back into choosePrey (#137): a sweeter bite is no more nutrition, only a happier predator.
        if (entity.getVariant().isPredator()) {
            add(-Sweetness.relish(swallowed.sweetness()), "meal");
            mood.relish(Sweetness.moodRelish(swallowed.sweetness()));
        }
    }

    /** Speech while broken: frenzy screams; withering fades into faint whispers ({@code non_yukkuri_wither}). */
    public String voice(String event) {
        if (!nonYukkuri() || event == null || event.isEmpty() || event.equals("non_yukkuri") || event.equals("non_yukkuri_wither")) return event;
        return nonYukkuriEvent();
    }
    private String nonYukkuriEvent() {
        return course == Course.WITHERING ? pick("non_yukkuri_wither", "non_yukkuri") : pick("non_yukkuri", "afraid");
    }
    /** Locked in the motionless lock-up: a broken body says nothing then (only its dying cry is let through). */
    public boolean muted() { return nonYukkuri() && rigid && !entity.body().dying(); }
    /** The resting face when nothing else is shown. */
    public String face(String fallback) {
        String felt = feeling.fading() ? null : feeling.face();
        if ((felt == null && !feeling.fading() || feeling.kind() == EmotionCourse.Kind.RAGE && feeling.fading())
                && !entity.life().hasAccessory() && entity.headwear().uneasePerMinute() > 0 && BanditLook.restCondition(entity) == null) return tearyFace();
        if (felt != null) return felt;
        if ("neutral".equals(fallback)) {
            if (unease >= DISTRESS) return tearyFace();
            if (entity.life().mealTicks() == 0 && !entity.playLife().active() && !entity.social().greeting()) {
                return sorrowRestFace(fallback);
            }
        }
        return fallback;
    }
    /** Resting/walking face graded by loss, aloneness and unease, shifted by temperament with hysteresis ({@link SorrowFace}). */
    private String sorrowRestFace(String fallback) {
        boolean parentlessYoung = !entity.family().adult() && entity.family().orphaned() && !hasLivingCarer();
        sorrowBand = SorrowFace.nextBand(sorrowBand, new SorrowFace.Inputs(
                lossLoad, aloneness(), unease, parentlessYoung, entity.life().personality().temperament()));
        if (sorrowBand == SorrowFace.Band.NONE) return fallback;
        if (entity.life().isSleeping()) return sorrowBand.tearful() ? StateOverrides.face("sleep.teary") : fallback;
        if (edge()) return "glazed_teary";
        return sorrowBand.face();
    }
    /** The tearful resting face: eyes stay closed while asleep; awake on the edge of breaking it is the glazed one. */
    private String tearyFace() { return entity.life().isSleeping() ? StateOverrides.face("sleep.teary") : edge() ? "glazed_teary" : "teary"; }
    /** The quiet face of a course in its last stage: the arbiter shows it only where the row or clip declares no face of its own. */
    public String fadingFace() { return feeling.fading() ? feeling.face() : null; }
    public boolean active() { return nonYukkuri() && entity.isAlive(); }
    public String activity() { return rigid ? Behaviors.NON_YUKKURI_RIGID : Behaviors.NON_YUKKURI; }

    /** First available catalogued event for this voice, else the fallback (new events wait for the speech agent's lines). */
    public String pick(String wanted, String fallback) {
        String species = entity.getVariant().dialogueSpecies();
        return NativeDialogue.choices(species, entity.speechTier(), entity.myon().quirk(), wanted).isEmpty() ? fallback : wanted;
    }

    /** Most body clips loop and a played action is held until replaced: play one for {@code ticks}, then hand back to idle. */
    public boolean perform(String action, int ticks) {
        // A broken mind plays no held mood or idle action (a weak body's slump, a pet's sulk): its tremble and lock-up are its whole body.
        if (nonYukkuri() || !entity.playAction(action)) return false;
        heldAction = action; heldTicks = ticks; return true;
    }
    private void releaseAction() {
        if (heldTicks > 0 && --heldTicks == 0 && entity.isCommandPlaying() && entity.getAnimationId().equals(heldAction)) entity.playAction("idle");
    }

    // ---- clock ----------------------------------------------------------------------------------------------------
    public void tick() {
        if (entity.level().isClientSide || !entity.isAlive()) return;
        leak.tick(entity.level().getGameTime());
        if (entity.inert()) return;
        releaseAction();
        if (betrayer != null) betrayed();
        feeling.tick(comforted(), entity.woundComfort().kinWarmth());
        moodTick();
        if (nonYukkuri()) courseTick();
        else {
            boolean activelyEased = entity.life().isSleeping() || comforted()
                    || causes.getOrDefault("company", 0f) < 0f
                    || causes.getOrDefault("family_shelter", 0f) < 0f;
            breakingTicks = NonYukkuriCourse.stepBreakingTicks(breakingTicks, preventionRemaining() != 0,
                    unease, breakpoint(), activelyEased, sampleRate);
            if (breakingTicks >= ONSET_TICKS) begin();
        }
        if (entity.tickCount % SAMPLE == 37) sample();
        if (entity.tickCount % 20 == 0) {
            long nowTick = entity.level().getGameTime();
            boolean resting = entity.life().isSleeping()
                    || (calm() && entity.life().activity().equals(Behaviors.IDLE)
                        && nowTick - forcedCall.lastPressAt() >= ForcedCall.STREAK_WINDOW);
            forcedCall.decay(nowTick, resting);
        }
        if (entity.tickCount % 24000 == 23999) namings = Math.max(0, namings - 1); // one naming forgiven per game day
        Stage now = stage();
        if (now != reported) {
            GameplayLog.limited(entity, "mind", "stage", 600, "stage {} -> {} (unease {}, sweetness {})", () -> new Object[]{
                        reported.name().toLowerCase(Locale.ROOT), stageId(), Math.round(unease), Math.round(sweetness)});
            if (now == Stage.DISTRESS && reported.ordinal() < now.ordinal() && calm()) {
                Performances.play(entity, "sad.distress_stage", Facts.of(pick("uneasy_distress", "mood_bad")));
                if (entity.life().activity().equals(Behaviors.IDLE)) perform("droop", 80);
            }
            reported = now;
        }
    }

    /** The activation a fresh fright, blow or leak raises the mood to at once (a predator's: the top). */
    private static final float SPIKE = 3;

    /**
     * One step of the mood (design §2): the causes it feels now, each once and sampled live (no copy of any of them is kept): the course
     * it is in, dying and pain, flight and a threat in view, cold, rain past its tolerance, hunger and unease pull it down; comfort, sleep
     * and a good meal soothe and its joy pulls it up. A change of comfort band is logged once.
     */
    private void moodTick() {
        var pulls = new MindMood.Pulls();
        float course = feeling.pull();
        if (feeling.kind() == EmotionCourse.Kind.JOY) pulls.positive(course);
        else if (course > 0) pulls.negative(course, feeling.family());
        var body = entity.body();
        var life = entity.life();
        if (body.dying()) pulls.acute(1, "sad");
        else if (body.condition().needsPainExpression()) pulls.acute(Math.max(PAIN, 1 - body.healthRatio()), "sad");
        if (entity.isPanicking() || entity.fleeing() || entity.status().reactions().threat().stage() != ThreatReaction.Stage.NONE)
            pulls.acute(DANGER, "fear");
        if (life.temperature().shivering()) pulls.negative(SHIVER, "fear");
        else if (life.temperature().cold()) pulls.negative(CHILL, "fear");
        if (life.rainOnBody() && life.wetPastTolerance()) pulls.negative(SOAKED, "fear");
        // A predator's hunger is its hunt drive, never sorrow (matches PresentationArbiter's dry predator baseline).
        if (!entity.getVariant().isPredator()) {
            if (life.nutrition() < 10) pulls.negative(STARVING, "sad");
            else if (life.nutrition() < 25) pulls.negative(HUNGRY, "sad");
            float malMood = entity.conditions().effects().mood();
            if (malMood < 0f) pulls.negative(-malMood, "sad");
        }
        if (unease > UNEASY) pulls.negative(UNEASE * Math.min(1, (unease - UNEASY) / (100 - UNEASY)), "fear");
        if (comforted()) pulls.positive(COMFORT).soothing();
        if (life.isSleeping()) pulls.soothing();
        var p = life.personality();
        pulls.content(TreasureUrge.content(entity.treasure().count(), p.temperament().attached()));
        mood.advance(pulls, new MindMood.Traits(p.boldness(), p.selfControl(), p.attachment(), p.friendliness(), unease, entity.isBaby(),
                entity.getUUID().hashCode()));
        // Bands outside every resting point (-0.2..0.2), so a body at rest never flickers between two.
        int band = mood.comfort() < -.6f ? -2 : mood.comfort() < -.25f ? -1 : mood.comfort() > .4f ? 1 : 0;
        if (band != moodBand) {
            moodBand = band;
            GameplayLog.limited(entity, "mind", "mood", 20, "mood band={} {}", band, mood.describe());
        }
    }

    /** The weights (0-1) of the live pulls: a pain's least, a danger in view, shivering and plain cold, soaked, starving and hungry, unease at its worst, a comforting touch. */
    private static final float PAIN = .3f, DANGER = .7f, SHIVER = .5f, CHILL = .3f, SOAKED = .5f, STARVING = .35f, HUNGRY = .2f, UNEASE = .6f,
            COMFORT = .5f;

    private void sample() {
        causes.clear();
        var life = entity.life();
        var identity = YukkuriStatus.identity(entity);
        boolean pitPressure = entity.settlement().society().pitPressureProtected();
        var traits = traits();
        var nearCompany = company();
        var lossCtx = lossContext(nearCompany);
        lossLoad = UneaseLevels.decayLossLoad(lossLoad, SAMPLE, lossCtx);
        float effLossLevel = UneaseLevels.lossLevel(lossLoad, lossCtx);
        if (lossLoad > 0.5f) put("loss_grief", UneaseLevels.lossRate(effLossLevel));
        if (life.nutrition() < 10) put("starving", 8f); else if (life.nutrition() < 25) put("hungry", 2f);
        int hurt = entity.body().condition().painSeverity();
        if (hurt > 0) put("injury", Math.min(5f, 1.5f * hurt));
        if (entity.body().healthRatio() <= .6f) put("health_loss", 2.5f);
        if (entity.body().condition().hasSicknessPressure()) put("sickness", 1.5f);
        float malUnease = entity.conditions().effects().unease();
        if (malUnease > 0f) put("malnutrition", malUnease);
        // Missing, broken, lost or merely torn accessory: the rate and its name come from headwear.Headwear (package 6).
        float hat = entity.headwear().uneasePerMinute();
        if (hat > 0 && !pitPressure) put(entity.headwear().uneaseCause(), hat);
        if (entity.isPanicking()) put("panic", 2);
        var threat = entity.status().reactions().threat().stage();
        if (threat != ThreatReaction.Stage.NONE) put("threat", 1.5f);
        if (life.temperature().cold()) put("cold", 1.5f);
        if (life.wetness() >= 60) put("soaked", 1);
        // Rain wetting presses only when water reaches skin; thunder frightens outdoors regardless of a raincoat.
        var openSky = Sky.open(entity.level(), entity.blockPosition());
        if (Sky.rainOn(entity) && openSky == Sky.STORM) put("thunder", 5);
        else if (life.rainOnBody()) {
            if (openSky.wet()) put("rain", 2.5f);
            else if (entity.habitat().leaking()) put("rain", 2.5f);
        }
        if (entity.habitat().vagrant()) put("homeless", .5f);
        // Operation tools (OperationLife): a binding it cannot leave presses on it for the whole hold; the sling soothes a fed
        // one and troubles a hungry one; a calm one dozes in the box. Hair cut off by shears stays missing.
        boolean hungry = life.nutrition() < OperationLife.SLING_HUNGER;
        switch (entity.operations().pose()) {
            case PIN, FIXED, HOOK -> put("restrained", RESTRAINED);
            case BOX -> put(entity.operations().calmInBox() ? "sleep" : "restrained", entity.operations().calmInBox() ? -1 : RESTRAINED);
            case WRAPPED -> put(hungry ? "restrained" : "comfort", hungry ? RESTRAINED / 2 : -3);
            default -> {}
        }
        // A predator's wing-mantle restrains the body exactly as a human pin does; it is remembered under its own cause.
        if (Pin.predatorHeld(entity) != null) put("predator_pinned", RESTRAINED);
        // The mouth hold of a playful lift restrains it too, remembered as its own cause.
        if (ParentCarry.predatorHeld(entity) != null) put("predator_held", RESTRAINED);
        int cut = Integer.bitCount(entity.body().hairLoss() & 7);
        if (cut > 0) put("hair_cut", cut == 3 ? 1 : .5f);
        if (entity.settlement().groupId() != null && entity.settlement().society().dejected()
                && !pitPressure) put("shunned", 1);
        surroundings(identity);
        alone(nearCompany, traits);
        float longing = DomainHooks.longing(entity);
        if (longing > 0) put("away_from_home", longing);
        // reliefs
        put("ease", -1);
        if (life.isSleeping() && !lonelySleepHold) put("sleep", -1);
        // Its graded bed (life/NestComfort): softness and relief against hurt pride or feeling unworthy of it.
        if (life.isSleeping() && !lonelySleepHold && life.bedRead() != null) put("bed", life.bedRead().unease());
        // a house's comfort gives way little by little as the longing for another home grows
        if (atHome(identity) && !lonely && !lonelySleepHold && longing < 1) put("home", longing - 1);
        if (lonelySleepHold) put("lonely_sleep", 1);
        if (!Sky.rainOn(entity) && Sky.open(entity.level(), entity.blockPosition()).wet() && hasKinNearby(6))
            put("family_shelter", -1.5f);
        if (comforted()) put("comfort", -6);
        float rate = 0, comfort = soothed;
        for (var e : causes.entrySet()) {
            float val = e.getValue();
            float applied;
            if (val < 0) applied = nonYukkuri() ? val * .5f : val;
            else if (e.getKey().equals("lonely_sleep")) applied = val;
            else if (e.getKey().equals("loss_grief")) applied = UneaseLevels.push(val, unease, effLossLevel);
            else applied = UneaseLevels.push(val, unease, UneaseLevels.level(e.getKey(), traits));
            rate += applied;
            // The comfort it really feels this step: every cause but the base ease and an ordinary sleep (dozing in an empty box is no happiness),
            // with hunger, cold and the other pressures set against it.
            if (!e.getKey().equals("ease") && !e.getKey().equals("sleep")) comfort -= applied * PER_SAMPLE;
        }
        soothed = 0;
        sampleRate = rate;
        unease = Math.clamp(unease + rate * PER_SAMPLE, pitPressure ? UNEASY : 0f, 100f);
        sweeten(comfort);
        math.sample(entity.level().getGameTime(), unease < UNEASY || life.isSleeping());
        if (!nonYukkuri() && unease >= DISTRESS && --moanClock <= 0 && calm()) {
            moanClock = 18 + entity.getRandom().nextInt(18); // every 1.5-3 minutes
            // On the edge it mutters to itself with a glazed look instead of the ordinary moan.
            String line = edge() ? pick("edge_mutter", "uneasy_distress") : pick("uneasy_distress", "mood_bad");
            if (entity.showReaction(tearyFace(), line, FaceRules.Tier.MEDIUM) && edge())
                GameplayLog.event(entity, "mind", "edge mutter face={} line={} unease={} B={}", tearyFace(), line, round(unease), round(breakpoint()));
        } else if (!nonYukkuri() && unease >= UNEASY && unease < DISTRESS && --moanClock <= 0 && calm()) {
            moanClock = 36 + entity.getRandom().nextInt(36);
            if (entity.getRandom().nextInt(3) == 0) Performances.play(entity, "fear.unease_moan", Facts.of(pick("uneasy", "mood_bad")));
        } else if (!nonYukkuri() && unease < UNEASY && calm() && !life.isSleeping()
                && life.activity().equals(Behaviors.IDLE) && !entity.hasReaction()
                && !entity.mouthObstructed() && !entity.isPassenger() && !entity.isInWaterOrBubble()) {
            // Seldom, quiet ambient murmur (priority 0): yields to every beat and never forces a face.
            if (idleClock < 0) idleClock = 6 + entity.getRandom().nextInt(18);
            else if (--idleClock <= 0) {
                idleClock = 18 + entity.getRandom().nextInt(24);
                entity.speakCue("idle");
            }
        }
    }

    /**
     * Lecture: the filling turns sweet while it cannot take it easy. This is the one place sweetness rises: in distress, by how deep
     * (Sweetness#gainPerMinute), up to a broken mind, after which it neither rises nor falls. It falls here by this step's steady comfort
     * ({@code comfort}, in unease points) only while calm; one-off comforts fall in {@link #add}. The minute's sums go to one log line.
     */
    private void sweeten(float comfort) {
        if (!nonYukkuri()) {
            float gain = Sweetness.gainPerMinute(unease, breakpoint(), size()) * PER_SAMPLE;
            if (gain > 0) {
                gain = Math.min(gain, 100 - sweetness);
                sweetness += gain; minuteGain += gain;
            } else if (unease < UNEASY && comfort > 0 && relieves()) {
                float fall = Math.min(sweetness, Sweetness.fall(comfort));
                sweetness -= fall; minuteSteady += fall;
            }
        }
        if (++minuteSteps < MINUTE) return;
        if (minuteGain > 0 || minuteSteady > 0 || minuteRelief > 0)
            GameplayLog.event(entity, "mind", "sweet gain={} steady={} relief={} unease={} B={} sweetness={}", round(minuteGain),
                    round(minuteSteady), round(minuteRelief), round(unease), round(breakpoint()), round(sweetness));
        minuteGain = minuteSteady = minuteRelief = 0;
        minuteSteps = 0;
    }

    private void put(String cause, float perMinute) { causes.merge(cause, perMinute, Float::sum); }

    /** Body contact that soothes: a nuzzle, a comforting lick, a rain huddle or a keeper's rub. */
    public boolean comforted() {
        return entity.dailyLife().nuzzlePartnerId() >= 0 && entity.dailyLife().inContact() || entity.woundComfort().receiving() && entity.woundComfort().inContact()
                || entity.status().reactions().weather().huddled() || entity.contactPose().equals("RUB")
                || entity.component(YukkuriComponents.ORPHAN).inPairContact();
    }

    /** One look around: strangers pressing close, corpses (永遠不能油庫里) and waste (超級不能油庫里) nearby. */
    private void surroundings(Identity identity) {
        if (!(entity.level() instanceof ServerLevel level)) return;
        int strangers = 0; boolean corpse = false, waste = false;
        for (Entity other : level.getEntities(entity, entity.getBoundingBox().inflate(6))) {
            double d = other.distanceToSqr(entity);
            if (other instanceof YukkuriEntity y) {
                if (d <= 9 && y.leafSwaddle().smells()) waste = true;
                var group = entity.settlement().groupId();
                if (d <= 6.25 && y.isAlive() && !Bonds.recordedMate(entity, y) && (group == null || !group.equals(y.settlement().groupId()))
                        && !Bonds.biological(entity, y)) strangers++;
            } else if (other instanceof RemainsEntity remains && d <= 36 && RemainsRot.reeks(entity, remains.data()) && entity.hasLineOfSight(other)) corpse = true;
            else if (other instanceof ItemEntity item && d <= 9 && item.getItem().is(ModItems.WASTE.get())) waste = true;
        }
        // Kept and house individuals live in pens and colonies by design; their keepers manage the pressure.
        if (identity.free()) {
            if (strangers >= 10) put("crowded", 2); else if (strangers >= 6) put("crowded", 1);
        }
        if (corpse) put("corpse", 1.5f);
        // The smell carries farther than sight and needs no line of sight; what counts as a corpse (sight too) is body/RemainsRot.reeks, and only the part above what the body bears is felt.
        float stench = RemainsRot.feltPressure(entity, entity.position());
        if (stench > 0) put("stench", stench * 1.3f);
        // Droppings lying on the ground (life/Poops) smell like loose ones within three blocks.
        if (!waste && !Poops.near(level, entity.blockPosition(), 3, 2).isEmpty()) waste = true;
        if (waste && !entity.settlement().society().pitPressureProtected()) put("waste", .8f);
    }

    /**
     * Babies and juveniles (fading smoothly across subadults, zero for adults): awake with no kin, peaceful yukkuri,
     * kind human or own owner seen or heard near grows restless after a few game hours, calls/whimpers, and reaches
     * 非油症 after about three to five days shifted by character. Company eases immediately and heals slowly.
     */
    private void alone(Loneliness.Company company, UneaseLevels.Traits traits) {
        long age = entity.family().age();
        float ageWeight = Loneliness.ageWeight(age);
        if (ageWeight <= 0f) {
            aloneTicks = 0; aloneCallClock = 0; lonely = false; lonelySleepHold = false;
            return;
        }
        var temp = entity.life().personality().temperament();
        int grace = Loneliness.graceTicks(temp);
        if (entity.life().isSleeping()) {
            if (company == Loneliness.Company.NONE) {
                lonelySleepHold = aloneTicks > grace;
            } else {
                lonelySleepHold = false;
                lonely = false;
                aloneTicks = Math.max(0, aloneTicks - Loneliness.healTicks(company, SAMPLE) / 2);
            }
            return;
        }
        lonelySleepHold = false;
        if (company != Loneliness.Company.NONE) {
            if (aloneTicks > 0) {
                put("company", -Loneliness.easeRate(company, aloneTicks));
                aloneTicks = Math.max(0, aloneTicks - Loneliness.healTicks(company, SAMPLE));
            }
            if (lonely) {
                lonely = false;
                aloneCallClock = 0;
                GameplayLog.limited(entity, "mind", "company", 600, "company={} eased loneliness (aloneTicks={} unease={})",
                        company.name().toLowerCase(Locale.ROOT), aloneTicks, Math.round(unease));
            }
            return;
        }
        aloneTicks = Math.min(1_000_000, aloneTicks + SAMPLE);
        if (aloneTicks <= grace) return;
        float rate = UneaseLevels.lonelyRate(traits, aloneTicks, grace, ageWeight);
        put("lonely", rate);
        float aloneness = Loneliness.aloneness(aloneTicks, grace);
        if (!lonely) {
            lonely = true;
            aloneCallClock = 0;
            GameplayLog.limited(entity, "mind", "lonely", 1200, "alone {} ticks, lonely +{}/min (unease {} ageWeight {})",
                    aloneTicks, Math.round(rate * 10) / 10f, Math.round(unease), Math.round(ageWeight * 100) / 100f);
        }
        if (aloneCallClock > 0) { aloneCallClock -= SAMPLE; return; }
        if (nonYukkuri() || entity.body().dying() || entity.isPassenger() || entity.life().hasUrgentNeed() || !calm()) return;
        // Orphans express loneliness quietly through OrphanLife's spaced lone_sob rounds instead of frequent spoken calls.
        if (entity.family().orphaned()) {
            aloneCallClock = OrphanBalance.SOB_PAUSE_MIN;
            return;
        }
        aloneCallClock = Loneliness.callInterval(temp, aloneness);
        if (!entity.family().isLost()) Headcount.cry(entity);
        boolean played;
        if (entity.family().disowned())
            played = Performances.play(entity, "fear.lost_parent", Facts.of("disowned_alone"));
        else if ((entity.family().mother() != null || entity.family().father() != null) && entity.getRandom().nextBoolean())
            played = Performances.play(entity, "fear.lost_parent", Facts.of("lost_parent"));
        else
            played = Performances.play(entity, "sad.alone_call", Facts.of("alone_call").band(aloneness >= .4f ? "whimper" : "call"));
        if (!played && entity.life().activity().equals(Behaviors.IDLE)) perform(YukkuriAction.LOOK_AROUND.id(), 60);
        GameplayLog.limited(entity, "mind", "lonely_call", 400, "lonely call aloneTicks={} unease={} played={}",
                aloneTicks, Math.round(unease), played);
    }

    /** Classifies another entity as kin/owner, a peaceful peer/kind human, or no company at all. Shared with {@link LonelinessSeekGoal}. */
    public Loneliness.Company companyKind(Entity other) {
        if (other == entity || !other.isAlive()) return Loneliness.Company.NONE;
        var p = entity.life().personality();
        if (other instanceof YukkuriEntity y) {
            if (y.body().dying() || y.mind().nonYukkuri() || y.agitation().hunting() || y.getTarget() == entity
                    || entity.danger().isHostile(y.getUUID())
                    || p.fear(y.getUUID()) >= BondLevels.SOCIAL_FEAR_LIMIT
                    || p.trust(y.getUUID()) < BondLevels.AFFINITY_HOSTILE) return Loneliness.Company.NONE;
            boolean kin = Bonds.biological(entity, y) || Bonds.recordedMate(entity, y)
                    || Bonds.currentCarePair(entity, y) || y.getUUID().equals(entity.family().fosterParent())
                    || Bonds.sameHousehold(entity, y);
            if (!kin && y.profile().dangerToYukkuri()) return Loneliness.Company.NONE;
            return kin ? Loneliness.Company.KIN : Loneliness.Company.PEACEFUL;
        }
        if (other instanceof Player player) {
            if (player.isSpectator()) return Loneliness.Company.NONE;
            if (entity.pet().isPet() && player.getUUID().equals(entity.pet().owner()))
                return Loneliness.ownerCompany(SocialDisposition.ownerDread(entity, player.getUUID()), OwnerFear.REFUGE_DREAD);
            if (entity.danger().isHostile(player.getUUID()) || entity.person().shuns(player)) return Loneliness.Company.NONE;
            var rel = p.relation(player.getUUID());
            return Loneliness.kindHuman(rel.closeness(), rel.fear(), BondLevels.TRUST_FAMILIAR, BondLevels.AFFECTION_FEAR_LIMIT)
                    ? Loneliness.Company.PEACEFUL : Loneliness.Company.NONE;
        }
        if (other instanceof HumanNpc npc) {
            if (entity.danger().isHostile(npc.getUUID()) || entity.person().shuns(npc)) return Loneliness.Company.NONE;
            var rel = p.relation(npc.getUUID());
            return Loneliness.kindHuman(rel.closeness(), rel.fear(), BondLevels.TRUST_FAMILIAR, BondLevels.AFFECTION_FEAR_LIMIT)
                    ? Loneliness.Company.PEACEFUL : Loneliness.Company.NONE;
        }
        return Loneliness.Company.NONE;
    }

    /** Perceived by sight within {@link Loneliness#SIGHT}, or by ear ONLY while a yukkuri is actively speaking (no silent wall-hearing). */
    public boolean perceivesCompany(Entity other) {
        if (other.distanceToSqr(entity) <= Loneliness.SIGHT * Loneliness.SIGHT && Senses.sees(entity, other)) return true;
        return other instanceof YukkuriEntity y && y.speaking()
                && Senses.hears(entity, y.getEyePosition(), null, Cue.FAMILY_CALL);
    }

    /** Strongest company seen, heard speaking right now, briefly remembered in {@code CompanionMemory}, or near in line of sight while rigid. */
    private Loneliness.Company company() {
        if (!(entity.level() instanceof ServerLevel level)) return Loneliness.Company.NONE;
        var best = Loneliness.Company.NONE;
        double scan = Math.max(Loneliness.SIGHT, Cue.FAMILY_CALL.loudness);
        boolean rigidCheck = inFrenzy();
        for (Entity other : level.getEntities(entity, entity.getBoundingBox().inflate(scan))) {
            var kind = companyKind(other);
            if (kind == Loneliness.Company.NONE) continue;
            boolean perceived = perceivesCompany(other)
                    || rigidCheck && other.distanceToSqr(entity) <= 64 && entity.hasLineOfSight(other);
            if (!perceived) continue;
            if (kind == Loneliness.Company.KIN) return kind;
            best = kind;
        }
        if (!entity.component(YukkuriComponents.COMPANION_MEMORY).recentKin(Loneliness.MEMORY_TICKS).isEmpty())
            return Loneliness.Company.KIN;
        return best;
    }

    private boolean hasKinNearby(double range) {
        if (!(entity.level() instanceof ServerLevel level)) return false;
        var group = entity.settlement().groupId();
        return !level.getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(range),
                other -> other != entity && other.isAlive() && entity.hasLineOfSight(other)
                        && (Bonds.biological(entity, other) || Bonds.recordedMate(entity, other)
                                || Bonds.currentCarePair(entity, other)
                                || group != null && group.equals(other.settlement().groupId()))).isEmpty();
    }

    private boolean atHome(Identity identity) {
        var shelter = entity.habitat().shelter();
        if (shelter != null && shelter.holds(entity)) return !shelter.leaking();
        var stand = entity.life().homeStand();
        if (stand != null && entity.blockPosition().distSqr(stand) <= 9) return true;
        if (identity == Identity.HOUSE && entity.house().homeStand() != null && entity.blockPosition().distSqr(entity.house().homeStand()) <= 16) return true;
        if (identity == Identity.PET) {
            var owner = entity.level().getPlayerByUUID(entity.pet().owner());
            return owner != null && owner.distanceToSqr(entity) <= 256;
        }
        return false;
    }

    private boolean calm() { return entity.pet().calm() && !entity.status().reactions().active(); }

    // ---- non-yukkuri syndrome --------------------------------------------------------------------------------------
    private int frenzyTicks() {
        var personality = entity.life().personality();
        return NonYukkuriCourse.frenzyTicks(personality.boldness(), personality.selfControl(), NonYukkuriCourse.jitter(entity.getUUID()));
    }
    private int boutTicks(boolean lockUp) {
        var personality = entity.life().personality();
        boolean withering = course == Course.WITHERING;
        float health = entity.body().healthRatio();
        return lockUp ? NonYukkuriCourse.rigidTicks(withering, personality.boldness(), personality.selfControl(), health)
                : NonYukkuriCourse.trembleTicks(withering, personality.boldness(), personality.selfControl(), health, entity.life().energy());
    }

    /**
     * Onset: no cloud-eye flash, the held face takes over at once. Whatever the mouth or the life was doing is let go through the shared
     * fright interrupt (care food, load, leaves, keepsake, meal, errands); young it carries are lowered by ParentCarry (carrier_broken)
     * before the body roots. It starts in a tremble bout and screams at once.
     */
    private void begin() {
        course = Course.FRENZY; courseTicks = 0; breakingTicks = 0; shoutClock = 0; witherClock = 0; frenzyRecovery = 0;
        frenzyCompany = Loneliness.Company.NONE; rigid = false;
        poseTicks = boutTicks(false);
        GameplayLog.event(entity, "mind", "non-yukkuri onset unease={} B={} sweetness={} causes={}",
                round(unease), round(breakpoint()), round(sweetness), causesText());
        entity.interrupt(Interrupt.FRIGHT);
        heldTicks = 1; // a mood or idle action still held (a weak body's slump) ends now, so the first bout is the seizure
        releaseAction();
    }

    /**
     * The course in place until death: tremble and lock-up bouts alternate (the lock-up share grows as it withers), it screams only while
     * trembling, and the frenzy gives way to the withering by the clock or by health. Starvation or the disease cap ends it.
     */
    private void courseTick() {
        courseTicks++;
        var personality = entity.life().personality();
        float jitter = NonYukkuriCourse.jitter(entity.getUUID());
        if (course == Course.FRENZY) {
            if (entity.tickCount % SAMPLE == 0) frenzyCompany = company();
            boolean carriedByKin = entity.getVehicle() instanceof YukkuriEntity carrier && companyKind(carrier) == Loneliness.Company.KIN;
            boolean hasKin = carriedByKin || frenzyCompany == Loneliness.Company.KIN;
            boolean hasPeaceful = frenzyCompany == Loneliness.Company.PEACEFUL;
            frenzyRecovery = NonYukkuriCourse.stepFrenzyRecovery(frenzyRecovery, entity.hurtTime > 0, comforted(), hasKin, hasPeaceful);
            int goal = NonYukkuriCourse.frenzyRecoveryGoal(personality.attachment(), personality.selfControl());
            if (frenzyRecovery >= goal) {
                int lasted = courseTicks;
                course = Course.NONE; courseTicks = 0; breakingTicks = 0; frenzyRecovery = 0;
                frenzyCompany = Loneliness.Company.NONE; rigid = false; poseTicks = 0;
                unease = Math.min(unease, RECOVERED);
                lossLoad = Math.min(lossLoad * .5f, 65f);
                aloneTicks = Loneliness.afterFrenzyRecovery(aloneTicks, Loneliness.graceTicks(personality.temperament()));
                lonely = false;
                GameplayLog.event(entity, "mind", "non-yukkuri recovered from frenzy ticks={} unease={} company={} comforted={}",
                        lasted, round(unease), hasKin ? "kin" : hasPeaceful ? "peaceful" : "comfort", comforted());
                if (hasKin) Performances.play(entity, "joy.kin_return", Facts.of("reunion_brief"));
                return;
            }
        }
        if (course == Course.FRENZY && NonYukkuriCourse.withering(courseTicks, frenzyTicks(), entity.body().healthRatio())) {
            course = Course.WITHERING; witherClock = 0;
            GameplayLog.event(entity, "mind", "non-yukkuri withering (no way back) ticks={} health={}", courseTicks, round(entity.body().healthRatio()));
        }
        boolean withering = course == Course.WITHERING;
        if (--poseTicks <= 0) {
            rigid = !rigid;
            poseTicks = boutTicks(rigid);
        }
        if (!rigid && --shoutClock <= 0) {
            shoutClock = NonYukkuriCourse.shoutInterval(withering, entity.getRandom().nextFloat());
            entity.speak(nonYukkuriEvent());
            hearing();
        }
        if (withering && ++witherClock >= NonYukkuriCourse.witherInterval(personality.selfControl(), entity.body().healthRatio())) {
            witherClock = 0;
            entity.hurtInternal(entity.damageSources().generic(), Math.min(.5f, Math.max(0, entity.getHealth() - 1)));
        }
        // Once: the course keeps ticking through the 80-tick collapse (its last cry), but the core gives way only once.
        if (!entity.body().dying() && courseTicks >= NonYukkuriCourse.fatalTicks(entity.family().stage() == FamilyLife.Stage.BABY, personality.selfControl(), jitter)) {
            MCYukkuri.LOGGER.info("[mind] {} #{} died of non-yukkuri syndrome", entity.getVariant().assetId(), entity.getId());
            // Lecture 11518802: the sickness is one of the few deaths that do not need the core to be struck; it reaches the core itself.
            entity.body().damageCore("non_yukkuri");
        }
    }

    /** The scream is heard by whoever perceives it (8 blocks of carry, halved through walls); it unsettles a calm listener, see {@link #heard}. */
    private void hearing() {
        if (!(entity.level() instanceof ServerLevel level)) return;
        for (var witness : Senses.witnesses(level, entity.getEyePosition(), null, Cue.NON_YUKKURI_SCREAM, entity)) {
            if (witness.body().mind().nonYukkuri()) continue;
            witness.body().mind().heard();
            if (inFrenzy() && witness.body().woundComfort().canNoticeFrenzy(entity)) witness.body().woundComfort().noticeNow();
        }
    }
    /**
     * A scream lifts a listener's unease by up to 1.5 (once per 200 ticks) but never above {@link #UNEASY}: a scream alone unsettles a
     * calm body and never breaks one, so one broken body cannot start a colony cascade. Real causes (kin death, wounds, hunger) still can.
     */
    void heard() {
        long now = entity.level().getGameTime();
        if (heardUntil > now) return;
        heardUntil = now + 200;
        float before = unease, delta = UneaseLevels.push(1.5f, unease, UNEASY);
        if (delta > 0) addRaw(delta, null);
        GameplayLog.event(entity, "mind", "heard non-yukkuri scream unease {} -> {}", round(before), round(unease));
    }

    private void note(String text) { StatusEvents.note(entity, "mind " + text + " -> unease " + Math.round(unease)); }

    /** Naming bookkeeping lives here so it is saved with the rest; the reaction itself is {@link Naming}. */
    int named() { return namings = Math.min(99, namings + 1); }

    // ---- save ------------------------------------------------------------------------------------------------------
    public CompoundTag save() {
        var tag = new CompoundTag();
        tag.putFloat("Unease", unease); tag.putFloat("Sweetness", sweetness);
        tag.putString("Course", course.name()); tag.putInt("CourseTicks", courseTicks); tag.putInt("BreakingTicks", breakingTicks);
        if (preventionUntil > 0) tag.putLong("PreventionUntil", preventionUntil);
        if (lossLoad > 0) tag.putFloat("LossLoad", lossLoad);
        if (aloneTicks > 0) tag.putInt("AloneTicks", aloneTicks);
        if (lonely) tag.putBoolean("Lonely", true);
        tag.putInt("Namings", namings); tag.putString("GivenName", givenName); tag.putBoolean("Migrated", true);
        var saved = math.saved(entity.level().getGameTime());
        tag.putFloat("Hope", saved.hope()); tag.putFloat("Numbness", saved.numbness());
        if (saved.reliever() != null) tag.putUUID("HopeReliever", saved.reliever());
        feeling.save(tag);
        leak.save(tag);
        tag.putFloat("Comfort", mood.comfort());
        tag.putFloat("Activation", mood.activation());
        if (mood.low() != null) tag.putString("MoodLow", mood.low());
        return tag;
    }
    /** {@code pet}: the old PetLife tag, whose Stress seeds unease once for saves written before the mind existed. */
    public void load(CompoundTag tag, CompoundTag pet) {
        preventionUntil = tag.getLong("PreventionUntil");
        if (tag.getBoolean("Migrated")) {
            unease = Math.clamp(tag.getFloat("Unease"), 0f, 100f); sweetness = Math.clamp(tag.getFloat("Sweetness"), 0f, 100f);
            lossLoad = Math.clamp(tag.getFloat("LossLoad"), 0f, UneaseLevels.MAX_LOSS_LOAD);
            try { course = Course.valueOf(tag.getString("Course")); } catch (IllegalArgumentException ex) { course = Course.NONE; }
            courseTicks = Math.max(0, tag.getInt("CourseTicks")); breakingTicks = Math.max(0, tag.getInt("BreakingTicks"));
            aloneTicks = Loneliness.ageWeight(entity.family().age()) > 0f ? Math.max(0, tag.getInt("AloneTicks")) : 0;
            lonely = aloneTicks > 0 && tag.getBoolean("Lonely");
            namings = Math.clamp(tag.getInt("Namings"), 0, 99); givenName = tag.getString("GivenName");
            math.restore(new Sweetness.Saved(Math.clamp(tag.getFloat("Hope"), 0f, 1f), tag.hasUUID("HopeReliever") ? tag.getUUID("HopeReliever") : null,
                    Math.clamp(tag.getFloat("Numbness"), 0f, 1f)));
        } else {
            unease = Math.clamp(pet.getInt("Stress"), 0, 100); sweetness = 0; course = Course.NONE; courseTicks = breakingTicks = namings = 0;
        }
        reported = stage(); causes.clear(); heardUntil = 0; math.clearTransient();
        // The bout clock is not saved: a body reloaded in its course starts a tremble bout (the first tick flips the lock-up state).
        rigid = true; poseTicks = 0;
        feeling.load(tag);
        leak.load(tag);
        mood.restore(tag.getFloat("Comfort"), tag.getFloat("Activation"), tag.getString("MoodLow"));
    }

    /**
     * While broken it keeps to the spot (priority 1, under water and operations): no errands, no walks, no hops; the course clock plays
     * tremble and lock-up in place ({@link #activity}). It yields only to what is already in progress on its own clock (a ride, a hold,
     * labour, a pet session, a command, young being set down, a predator landing).
     */
    public static final class FrenzyGoal extends Goal {
        private final YukkuriEntity y;
        public FrenzyGoal(YukkuriEntity y) { this.y = y; setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP)); }
        private boolean allowed() {
            return y.mind().active() && !y.isPassenger() && !y.isInWaterOrBubble() && !y.operations().active() && !y.body().dying()
                    && !y.family().laboring() && !y.pet().busy() && !y.isCommandPlaying() && y.life().mealTicks() == 0
                    && !y.family().carry().setDownDue() && !y.predatorFlying()
                    && !y.status().reactions().weather().urgentShelterInFrenzy()
                    && !y.mind().seeksInFrenzy();
        }
        @Override public boolean canUse() { return allowed(); }
        @Override public boolean canContinueToUse() { return allowed(); }
        @Override public boolean requiresUpdateEveryTick() { return true; }
        @Override public void start() { y.getNavigation().stop(); }
        @Override public void tick() { y.getNavigation().stop(); }
        @Override public void stop() { y.getNavigation().stop(); }
    }
}
