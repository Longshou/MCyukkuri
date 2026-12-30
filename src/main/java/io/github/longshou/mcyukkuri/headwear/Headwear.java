package io.github.longshou.mcyukkuri.headwear;

import io.github.longshou.mcyukkuri.random.ModRandom;

import io.github.longshou.mcyukkuri.mind.EmotionEvent;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.interaction.ItemContact;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy.Purpose;
import io.github.longshou.mcyukkuri.motor.MouthReach.Take;
import io.github.longshou.mcyukkuri.motor.action.JunkContact;
import io.github.longshou.mcyukkuri.motor.action.Stow;
import io.github.longshou.mcyukkuri.motor.Held;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.item.AccessoryItem;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.mind.MindLife;
import io.github.longshou.mcyukkuri.registry.ModItems;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.DriveWeights;
import io.github.longshou.mcyukkuri.intent.ExecutorGate;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.Tier;
import java.util.List;
import io.github.longshou.mcyukkuri.subspecies.SubspeciesLife;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.phys.Vec3;
import io.github.longshou.mcyukkuri.body.BodyPart;
import io.github.longshou.mcyukkuri.body.InjuryModel;
import net.minecraft.core.registries.BuiltInRegistries;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;

/**
 * The accessory as a second life (docs/FEATURES.md; komicolle 40720 No.11518829): it grows with the body, mends itself while
 * its owner can take it easy, can be torn and finally shatter, and its pieces are licked together and kept until they knit.
 * Without it the owner is not recognised as a yukkuri by anyone not clever enough ({@link Recognition}), and is scorned for it
 * ({@link Contempt}): that contempt is the root of every social consequence, the sanction (bullying) included.
 *
 * <p>Worn and boat-deployed condition lives with the owner. A loose accessory carries its physical damage and repair
 * progress, while loose fragments are interchangeable within their accessory kind. The numbers are project design.
 */
public final class Headwear implements MotorOwner {
    private final DriveGoal goal, contemptGoal, scornedGoal;
    public enum State { WORN, OFF, SHATTERED, REASSEMBLING, LOST }
    /** 0 intact, 1 frayed, 2 torn. One more and it shatters. */
    public static final int TORN = HeadwearWear.TORN;
    /** Mend progress needed per level; a calm owner adds 2 per tick, an uneasy one 1, a distressed or broken mind none. */
    public static final int MEND_FRAYED = 6000, MEND_TORN = 12000, REASSEMBLE = 12000;
    /** Without any found piece for three days the owner gives the hat up for lost. */
    public static final int GIVE_UP_TICKS = 72000;
    /** Project design: a bare recipient without an existing broken-hat tally needs three real fragments. */
    private static final int REPLACEMENT_SHARDS = 3;
    /** Smallest size of a worn hat relative to its owner; growth per second per feeling unit (lecture reply: it feeds on self-feeling). */
    public static final float MIN_FIT = .6f, GROWTH_PER_SECOND = .004f;

    private final YukkuriEntity entity;
    private int damage, mend, reassembly, shardsTotal, shardsHeld;
    private float shellLife = -1f, shellMaxLife = -1f, shellMend;
    private long lastShellHitTick = Long.MIN_VALUE / 2;
    private float fit = -1;
    private boolean shattered, lost;
    private UUID shardToken;
    private long lastProgress;
    private String cause = "";
    // shard gathering (goal)
    private ItemEntity target;
    private int elapsed, scanWait;
    /** The mouth stays this long at a piece it licks up. */
    private static final int LICK_TICKS = 31;
    private final ItemContact.Stand shardStand = new ItemContact.Stand();
    private final GoTo.Travel shardWalk = new GoTo.Travel();
    private String gatherCheck="not_checked";
    private long gatherScanTick=-1;
    private int gatherCandidates,gatherReachable;
    // contempt for the hatless this individual cannot recognise (Contempt)
    private int contemptWait;
    private Contempt.Sighting sighting;
    private long sightingUntil;
    /** This body's own last public act of contempt (the observer side; runtime only) and the contempt it has seen done to itself. */
    private Contempt.Act act;
    private Contempt.Witnessed witnessed;
    private long witnessedUntil;
    private final Map<UUID, Long> answeredActs = new HashMap<>();
    private String lastContact = "none";
    private static final int JUNK_REFIT_DELAY = 2400;
    private int junkBeatWait;
    private boolean junkMocked;
    private long junkRefitAt;
    /** Runtime-only pair contact record shared by passive contempt and peer greeting (not saved). */
    record Contact(long until, int rounds, long lastTick, String lastEvent) {}
    private final Map<UUID, Contact> hatlessContacts = new HashMap<>();
    /** Runtime-only target-side scorn history within {@link ScornLadder#HISTORY_WINDOW} (not saved). */
    private int scornedRounds;
    private long lastScornedTick;
    private long lastScornEventTick;
    private String lastScornEvent = "";
    /** Runtime-only avoidance of taunters after going numb or leaving (not saved). */
    private final Map<UUID, Long> scornAvoidUntil = new HashMap<>();
    /** Its young it saw lose the hat: young → that loss's custody tick ({@link HatCustody#since}); saved, it is what the parent knows. */
    private final Map<UUID, Long> sawBare = new HashMap<>();
    /** More young than a parent has bare at once; past it the oldest memory goes. */
    private static final int SAW_BARE_CAPACITY = 16;

    public Headwear(YukkuriEntity entity) {
        this.entity = entity; goal = new Executor(); contemptGoal = new ContemptExecutor(); scornedGoal = new ScornedExecutor();
        scanWait = 20 + entity.getRandom().nextInt(40);
        contemptWait = 40 + entity.getRandom().nextInt(80);
        junkBeatWait = 400 + entity.getRandom().nextInt(600);
    }

    /** This body's last public act of contempt, which its target may have seen; null when none. */
    public Contempt.Act act() { return act; }
    void perform(Contempt.Act done) { act = done; }

    /** A harsh peer just mocked this individual's junk headwear: it answers on its own next beat. */
    public void markMocked() { junkMocked = true; }

    boolean canRefitJunk() { return entity.level().getGameTime() >= junkRefitAt; }
    void delayJunkRefit() { junkRefitAt = entity.level().getGameTime() + JUNK_REFIT_DELAY; }

    public boolean fittingJunk() { return entity.component(YukkuriComponents.MOUTH).purpose() == Purpose.JUNK_FIT; }

    // ---- reads ----------------------------------------------------------------------------------------------------
    public State state() {
        if (entity.life().hasAccessory()) return State.WORN;
        if (lost) return State.LOST;
        if (shattered) return shardsHeld >= shardsTotal ? State.REASSEMBLING : State.SHATTERED;
        return State.OFF;
    }
    public String stateId() { return state().name().toLowerCase(Locale.ROOT); }
    public int damage() { return damage; }
    public boolean isShell() { return entity.subspecies().kind() == SubspeciesLife.Kind.SHELL_MARISA; }
    public float computeShellMaxLife() {
        float age = switch (entity.family().stage()) { case BABY -> 0f; case JUVENILE -> 0.5f; case ADULT -> 1f; };
        return ShellLife.maxLife(entity.growthScale(), age);
    }
    /** Read-only shell life; derives the initial maximum from current size and age before initialization. */
    public float shellLife() {
        if (!isShell()) return 0f;
        if (shellMaxLife > 0f) return shellLife;
        float max = computeShellMaxLife();
        return ShellLife.lifeForGrade(Math.clamp(damage, 0, ShellLife.CRITICAL), max);
    }
    public float shellMaxLife() {
        if (!isShell()) return 0f;
        return shellMaxLife > 0f ? shellMaxLife : computeShellMaxLife();
    }
    private void ensureShellLife() {
        if (!isShell()) return;
        float target = computeShellMaxLife();
        if (shellMaxLife <= 0f) {
            shellMaxLife = target;
            shellLife = ShellLife.lifeForGrade(Math.clamp(damage, 0, ShellLife.CRITICAL), target);
            if (entity.life().hasAccessory() && shellLife <= 0f) shellLife = 0.01f;
            damage = Math.max(0, ShellLife.grade(shellLife, shellMaxLife));
        } else if (Math.abs(target - shellMaxLife) > 0.01f) {
            shellLife = ShellLife.rescale(shellLife, shellMaxLife, target);
            shellMaxLife = target;
            if (entity.life().hasAccessory() && shellLife <= 0f) shellLife = 0.01f;
            damage = Math.max(0, ShellLife.grade(shellLife, shellMaxLife));
        }
    }
    public boolean reassembling() { return state() == State.REASSEMBLING; }
    /** Snapshot before detaching, so held fragments and elapsed repair stay with the physical item. */
    public void writeAccessoryState(CompoundTag tag) {
        if (isShell()) {
            ensureShellLife();
            if (damage > 0) tag.putInt("HatDamage", damage);
            if (Math.round(shellMend) > 0) tag.putInt("HatMend", Math.round(shellMend));
            tag.putFloat(ShellItems.KEY_LIFE, shellLife);
            tag.putFloat(ShellItems.KEY_MAX, shellMaxLife);
            return;
        }
        if (reassembling()) {
            tag.putInt("HatDamage", TORN);
            tag.putInt("HatPieces", shardsTotal);
            tag.putInt("HatReassembly", reassembly);
        } else {
            if (damage > 0) tag.putInt("HatDamage", damage);
            if (mend > 0) tag.putInt("HatMend", mend);
        }
    }
    /** Called only after the removable physical state was copied into its item. */
    public void detachReassembly() {
        if (!reassembling()) return;
        GameplayLog.event(entity,"headwear","reassembling accessory detached held={} total={} progress={}",shardsHeld,shardsTotal,reassembly);
        clear();damage=0;target=null;
    }
    public void receiveAccessoryState(CompoundTag tag) {
        clear();
        fit=entity.family().scale();
        if (isShell()) {
            shellMaxLife = computeShellMaxLife();
            if (tag.contains(ShellItems.KEY_MAX) && tag.getFloat(ShellItems.KEY_MAX) > 0f) {
                shellLife = ShellLife.rescale(tag.getFloat(ShellItems.KEY_LIFE), tag.getFloat(ShellItems.KEY_MAX), shellMaxLife);
            } else {
                shellLife = ShellLife.lifeForGrade(Math.clamp(tag.getInt("HatDamage"), 0, ShellLife.CRITICAL), shellMaxLife);
            }
            if (shellLife <= 0f) shellLife = 0.01f;
            damage = Math.max(0, ShellLife.grade(shellLife, shellMaxLife));
            shellMend = Math.max(0f, tag.getInt("HatMend"));
            return;
        }
        damage=Math.clamp(tag.getInt("HatDamage"),0,TORN);
        mend=Math.max(0,tag.getInt("HatMend"));
        if (tag.getInt("HatPieces") > 0) {
            entity.life().removeAccessory();
            shattered=true;shardToken=ModRandom.identity(entity.getRandom());
            shardsTotal=shardsHeld=Math.clamp(tag.getInt("HatPieces"),2,3);
            reassembly=Math.clamp(tag.getInt("HatReassembly"),0,REASSEMBLE-1);
            lastProgress=entity.level().getGameTime();
            GameplayLog.event(entity,"headwear","reassembling accessory received held={} total={} progress={}",shardsHeld,shardsTotal,reassembly);
        }
    }
    public boolean intact() { return entity.life().hasAccessory() && damage == 0; }
    public int shardsHeld() { return shardsHeld; }
    public int shardsTotal() { return shardsTotal; }
    public UUID shardToken() { return shardToken; }
    /** Hat size relative to the owner's body (1 = fits). */
    public float relativeFit() {
        return relativeFit(fit, entity.family().scale());
    }
    private static float relativeFit(float fit, float body) {
        return body <= 0 || fit <= 0 ? 1 : Math.clamp(fit / body, MIN_FIT, 1f);
    }
    public String describe() {
        String shell = isShell() ? " shell=" + Math.round(shellLife() * 100) / 100f + "/" + shellMaxLife() : "";
        return stateId() + " damage=" + damage + " mend=" + (isShell() ? Math.round(shellMend) : mend) + shell + " fit=" + Math.round(relativeFit() * 100) / 100f
                + " shards=" + shardsHeld + "/" + shardsTotal + " reassembly=" + reassembly + (cause.isEmpty() ? "" : " cause=" + cause)
                + " " + entity.life().custody().detail() + (target != null ? " gathering" : "")
                + " gatherCheck=" + gatherCheck + " scanTick=" + gatherScanTick + " candidates=" + gatherCandidates + " reachable=" + gatherReachable;
    }
    /** Read-only encounter diagnostics; inspecting status never performs an observation or changes its cooldown. */
    public String contactDetail() {
        return "wait=" + Math.max(0, contemptWait) + " last=" + lastContact + " " + Contempt.describe(entity);
    }
    long contactWait(YukkuriEntity other) {
        var c = hatlessContacts.get(other.getUUID());
        return c == null ? 0L : Math.max(0L, c.until() - entity.level().getGameTime());
    }
    void recordContact(YukkuriEntity other, boolean monster) {
        lastContact = (monster ? "monster" : "scorn") + ":#" + other.getId() + "@" + entity.level().getGameTime();
    }
    /** Lasting pressure on the mind, per minute (MindLife.sample). */
    public float uneasePerMinute() {
        if (entity.life().custody().junk() != null) return 1f;
        return switch (state()) {
            case WORN -> damage >= ShellLife.CRITICAL ? 1.5f : damage >= TORN ? 1f : damage == 1 ? .5f : 0f;
            case OFF -> entity.life().accessoryCustodied() ? 0f : 3f;
            case SHATTERED -> 4f;
            case REASSEMBLING -> 1.5f;
            case LOST -> 5f;
        };
    }
    public String uneaseCause() {
        if (entity.life().custody().junk() != null) return "junk_headwear";
        return switch (state()) {
            case WORN -> "accessory_torn";
            case OFF -> "no_accessory";
            case SHATTERED -> "accessory_shattered";
            case REASSEMBLING -> "accessory_mending";
            case LOST -> "accessory_gone";
        };
    }
    /** Client view: bits 0-1 native damage, bits 4-10 relative fit, bits 11-12 junk appearance. */
    public int visual() {
        var s = state();
        int level = s == State.WORN ? damage : s == State.REASSEMBLING ? 3 : 0;
        var kotatsu = entity.kotatsu();
        return packVisual(level, relativeFit(), entity.life().custody().junk())
                | (kotatsu.glowing() ? KOTATSU_GLOW : 0) | (kotatsu.ripe() ? KOTATSU_STEW : 0) | (kotatsu.wrapped() ? KOTATSU_WRAP : 0)
                | kotatsu.pot() << KOTATSU_POT_SHIFT | (kotatsu.burnsHigh() ? KOTATSU_HIGH : 0);
    }
    /** Display bits above the hat's own: a kotatsu burning, its stew ripe on top, its quilt wrapped about a broken table's owner. */
    public static final int KOTATSU_GLOW = 1 << 13, KOTATSU_STEW = 1 << 14, KOTATSU_WRAP = 1 << 15, KOTATSU_HIGH = 1 << 19;
    private static final int KOTATSU_POT_SHIFT = 16;
    /** What is seen of the pot on her table ({@link io.github.longshou.mcyukkuri.rare.KotatsuRules#POT_FULL}). */
    public static int kotatsuPot(int packed) { return packed >> KOTATSU_POT_SHIFT & 7; }
    public static int savedVisual(CompoundTag tag, boolean worn, float bodyScale, JunkHeadwear junk) {
        boolean pieced = !tag.getBoolean("Lost") && tag.getBoolean("Shattered") && tag.hasUUID("ShardToken")
                && tag.getInt("ShardsHeld") >= tag.getInt("ShardsTotal");
        int maxDamage = tag.contains(ShellItems.KEY_MAX) ? ShellLife.CRITICAL : TORN;
        int level = worn ? Math.clamp(tag.getInt("Damage"), 0, maxDamage) : pieced ? 3 : 0;
        return packVisual(level, relativeFit(tag.getFloat("Fit"), bodyScale), junk);
    }
    private static int packVisual(int level, float fit, JunkHeadwear junk) {
        return level | Math.round(fit * 100) << 4 | (junk == null ? 0 : junk.visualId()) << 11;
    }
    public static JunkHeadwear visualJunk(int packed) { return JunkHeadwear.fromVisual(packed >> 11 & 3); }
    public static int nativeVisual(int packed) { return packed & 0x7ff; }
    public static int visualLevel(int packed) { return packed & 3; }
    public static float visualFit(int packed) { int p = packed >> 4 & 127; return p == 0 ? 1 : Math.clamp(p / 100f, MIN_FIT, 1f); }

    /** A recent non-urgent reaction to this same hatless target prevents another social approach or contempt line. */
    public boolean readyForHatlessContact(YukkuriEntity target) {
        if (target == null) return false;
        var c = hatlessContacts.get(target.getUUID());
        return c == null || c.until() <= entity.level().getGameTime();
    }

    /** Next contempt round for this observer-target pair; resets to 1 after {@link ScornLadder#HISTORY_WINDOW} quiet ticks. */
    int nextScornRound(YukkuriEntity target) {
        long now = entity.level().getGameTime();
        var c = hatlessContacts.get(target.getUUID());
        return c == null || now - c.lastTick() > ScornLadder.HISTORY_WINDOW ? 1 : c.rounds() + 1;
    }

    /** Last spoken contempt event from this observer to {@code target} within the active window, or empty. */
    String lastPairScornEvent(YukkuriEntity target) {
        long now = entity.level().getGameTime();
        var c = hatlessContacts.get(target.getUUID());
        return c == null || now - c.lastTick() > ScornLadder.HISTORY_WINDOW ? "" : c.lastEvent();
    }

    /** Record a scorn round for this observer-target pair (cooldown is applied by {@link #coolHatlessContact}). */
    void recordScorn(YukkuriEntity target, int rounds, String event) {
        long now = entity.level().getGameTime();
        var prev = hatlessContacts.get(target.getUUID());
        String remembered = event == null || event.isEmpty() ? (prev == null ? "" : prev.lastEvent()) : event;
        hatlessContacts.put(target.getUUID(), new Contact(prev == null ? now : prev.until(), rounds, now, remembered));
        pruneContacts(now);
    }

    /** Target-side: increment and return how many times this body was scorned within {@link ScornLadder#HISTORY_WINDOW}. */
    int recordScorned() {
        long now = entity.level().getGameTime();
        scornedRounds = now - lastScornedTick > ScornLadder.HISTORY_WINDOW ? 1 : scornedRounds + 1;
        lastScornedTick = now;
        return scornedRounds;
    }

    /** Target-side: the tick of the last spoken scorn event recorded by this body (0 when never). */
    long lastScornEventTick() { return lastScornEventTick; }

    /** Target-side: last spoken scorn event heard by this body within the window, or empty. */
    String lastScornEvent() {
        return entity.level().getGameTime() - lastScornEventTick > ScornLadder.HISTORY_WINDOW ? "" : lastScornEvent;
    }

    void recordTargetScornEvent(String event, long tick) {
        if (event != null && !event.isEmpty()) { lastScornEvent = event; lastScornEventTick = tick; }
    }

    /** Target-side: avoid approaching {@code taunter} for {@code ticks} after going numb or leaving. */
    void avoidTaunter(UUID taunter, int ticks) {
        if (taunter == null || ticks <= 0) return;
        long now = entity.level().getGameTime();
        scornAvoidUntil.put(taunter, now + ticks);
        if (scornAvoidUntil.size() > 24) {
            scornAvoidUntil.entrySet().removeIf(entry -> entry.getValue() <= now);
            if (scornAvoidUntil.size() > 24) scornAvoidUntil.entrySet().stream().min(Comparator.comparingLong(Map.Entry::getValue))
                    .ifPresent(entry -> scornAvoidUntil.remove(entry.getKey()));
        }
    }

    public boolean avoidsTaunter(YukkuriEntity other) {
        return other != null && scornAvoidUntil.getOrDefault(other.getUUID(), 0L) > entity.level().getGameTime();
    }

    /** Keep pair-specific social noise out of saves; its only purpose is to settle the current encounter. */
    public void coolHatlessContact(YukkuriEntity target, int ticks) {
        if (target == null || ticks <= 0) return;
        long now = entity.level().getGameTime();
        var prev = hatlessContacts.get(target.getUUID());
        int rounds = prev == null || now - prev.lastTick() > ScornLadder.HISTORY_WINDOW ? 0 : prev.rounds();
        long lastTick = prev == null ? 0L : prev.lastTick();
        String lastEvent = prev == null || now - prev.lastTick() > ScornLadder.HISTORY_WINDOW ? "" : prev.lastEvent();
        hatlessContacts.put(target.getUUID(), new Contact(now + ticks, rounds, lastTick, lastEvent));
        pruneContacts(now);
    }

    private void pruneContacts(long now) {
        if (hatlessContacts.size() <= 24) return;
        hatlessContacts.entrySet().removeIf(entry -> entry.getValue().until() <= now && now - entry.getValue().lastTick() > ScornLadder.HISTORY_WINDOW);
        if (hatlessContacts.size() > 24) hatlessContacts.entrySet().stream().min(Comparator.comparingLong(e -> e.getValue().until()))
                .ifPresent(entry -> hatlessContacts.remove(entry.getKey()));
    }

    /** Lecture: the hat feeds on the feeling of being able to take it easy. */
    private int feeling() {
        if (entity.mind().nonYukkuri()) return 0;
        float u = entity.mind().unease();
        return u < MindLife.UNEASY ? 2 : u < MindLife.DISTRESS ? 1 : 0;
    }

    // ---- recognition (package 7): Recognition owns the shared identity rule ---------------------------------------
    /** Unrecognised, and nobody's property: the test for driving off, bullying or treating as food (C11: pets and owned are safe). */
    public static boolean fairGame(YukkuriEntity observer, YukkuriEntity target) { return Recognition.fairGame(observer, target); }
    /** Remains count as a yukkuri (kin or same species) when the hat was on at death, or for an observer clever enough. */
    public static boolean remainsRecognized(YukkuriEntity observer, CompoundTag remains) { return Recognition.remainsRecognized(observer, remains); }

    // ---- damage ----------------------------------------------------------------------------------------------------
    /** A blow the owner survived (YukkuriEntity.hurt). {@code part} is the body region hit, or null. */
    public void struck(DamageSource source, float amount, BodyPart part) {
        if (entity.level().isClientSide || amount <= 0) return;
        var blow = classify(source);
        boolean hitTop = part == BodyPart.TOP;
        var custody = entity.life().custody();
        if (custody.junk() != null) {
            if (HeadwearWear.knocksJunk(blow, amount, hitTop) && custody.putDownJunk())
                GameplayLog.event(entity, "headwear", "junk knocked off");
            return;
        }
        // The shell has its own life and only takes blows that land on the shell itself; hitting the body never wears it.
        // The water exception: swimming or riding its floating hull the body is wounded as usual but the hat takes no wear.
        if (isShell() || !custody.worn() || waterborne()) return;
        int chance = HeadwearWear.wearChance(blow, amount, hitTop);
        if (chance <= 0) return;
        int roll = chance >= 100 ? 0 : entity.getRandom().nextInt(100);
        var wear = HeadwearWear.assess(blow, amount, hitTop, roll);
        if (wear.levels() > 0) harm(wear.levels(), wear.cause(), wear.burn());
    }
    private HeadwearWear.Blow classify(DamageSource source) {
        if (entity.operations().settlingFlick()) return HeadwearWear.Blow.FLICK;
        if (source.is(DamageTypeTags.IS_FIRE)) return HeadwearWear.Blow.FIRE;
        if (source.is(DamageTypeTags.IS_EXPLOSION)) return HeadwearWear.Blow.EXPLOSION;
        if (source.is(DamageTypes.FALLING_ANVIL) || source.is(DamageTypes.FALLING_BLOCK) || source.is(DamageTypes.FALLING_STALACTITE))
            return HeadwearWear.Blow.CRUSH;
        if (source.is(DamageTypeTags.IS_FALL)) return HeadwearWear.Blow.FALL;
        if (source.getEntity() == null || InjuryModel.attrition(source)) return HeadwearWear.Blow.OTHER;
        if (source.getEntity() instanceof YukkuriEntity y && y.profile().dangerToYukkuri()) return HeadwearWear.Blow.PREDATOR;
        return HeadwearWear.Blow.STRIKE;
    }
    /** Worn while the water carries the owner: immersed in it, or riding a hull that floats on it. On land, in a nest or on a
     *  dry floor the shared accessory rules apply untouched. */
    public boolean waterborne() {
        return entity.isInWaterOrBubble() || entity.getVehicle() instanceof PlacedHatEntity hat && hat.afloat();
    }
    /** Apply impact wear. The struck response owns the victim's face and voice. */
    public boolean harm(int levels, String why, boolean burn) {
        if (entity.level().isClientSide || levels <= 0 || !entity.life().hasAccessory()) return false;
        if (isShell()) {
            ensureShellLife();
            if (levels >= 3 || burn && damage >= TORN) return shatterShell(why, null, null);
            int before = damage;
            int nextGrade = before + levels;
            if (nextGrade > ShellLife.CRITICAL) return shatterShell(why, null, null);
            shellLife = ShellLife.lifeForGrade(nextGrade, shellMaxLife);
            damage = nextGrade;
            shellMend = 0f;
            cause = why;
            Vec3 at = entity.position().add(0, entity.getBbHeight() * 0.8, 0);
            if (entity.level() instanceof ServerLevel srv) ShellEffects.crack(srv, at, entity.getRandom());
            entity.mind().add(2f * levels, damage >= TORN ? "accessory_torn" : "accessory_frayed");
            entity.syncHeadwear(visual());
            GameplayLog.event(entity, "headwear", "shell damaged before={} after={} life={}/{} cause={}", before, damage, shellLife, shellMaxLife, why);
            return true;
        }
        int next = HeadwearWear.nextDamage(damage, levels);
        mend = 0; cause = why;
        if (next < 0) return shatter(why, burn);
        int before = damage;
        damage = next;
        entity.mind().add(4f * levels, damage >= TORN ? "accessory_torn" : "accessory_frayed");
        GameplayLog.event(entity, "headwear", "damaged before={} after={} cause={}", before, damage, why);
        return true;
    }
    /**
     * A directional blow, projectile or shove landed on the shell first: only the shell loses life,
     * hollow knock sound and shell-coloured chips play, and at zero the shell shatters with no shards.
     * @return true when a blow landed on the worn shell (whether it cracked or shattered); false if ignored.
     */
    public boolean damageShell(float amount, LivingEntity attacker, Vec3 hitAt, Vec3 normal, DamageSource source) {
        if (entity.level().isClientSide || !isShell() || !entity.life().hasAccessory() || waterborne() || !Float.isFinite(amount) || amount <= 0f) return false;
        long now = entity.level().getGameTime();
        if (!ShellLife.hitReady(lastShellHitTick, now)) return false;
        lastShellHitTick = now;
        ensureShellLife();
        float before = shellLife;
        var res = ShellLife.hit(shellLife, shellMaxLife, amount);
        shellMend = 0f;
        Vec3 at = hitAt != null ? hitAt : entity.position().add(0, entity.getBbHeight() * 0.8, 0);
        String why = source == null ? "shove" : source.getMsgId();
        if (res.shattered()) return shatterShell(why, at, attacker);
        shellLife = res.life();
        damage = res.afterGrade();
        cause = why;
        float scale = entity.growthScale() * entity.getScale();
        if (entity.level() instanceof ServerLevel srv) {
            ShellEffects.knock(srv, at, normal, amount, scale, entity.getRandom());
            if (res.afterGrade() > res.beforeGrade()) ShellEffects.crack(srv, at, entity.getRandom());
        }
        if (res.afterGrade() > res.beforeGrade())
            entity.mind().add(2f * (res.afterGrade() - res.beforeGrade()), damage >= TORN ? "accessory_torn" : "accessory_frayed");
        entity.syncHeadwear(visual());
        GameplayLog.event(entity, "headwear", "shell struck life={} -> {}/{} grade={} -> {} amount={} cause={} attacker={}",
                before, shellLife, shellMaxLife, res.beforeGrade(), res.afterGrade(), amount, why, attacker == null ? "none" : attacker.getUUID());
        return true;
    }
    /** The shell breaks completely and is gone: particles and sound, no shards, no reassembly, no body harm. */
    private boolean shatterShell(String why, Vec3 hitAt, LivingEntity attacker) {
        if (entity.level().isClientSide || !entity.life().hasAccessory()) return false;
        Vec3 at = hitAt != null ? hitAt : entity.position().add(0, entity.getBbHeight() * 0.75, 0);
        float scale = entity.growthScale() * entity.getScale();
        entity.life().removeAccessory(why);
        entity.shellRetraction().reset();
        if (entity.isVehicle()) entity.motor().interrupt("hat_shattered");
        damage = 0; mend = 0; shellMend = 0f; shellLife = 0f; reassembly = 0; shardsHeld = 0; shardsTotal = 0;
        shattered = false; lost = true; shardToken = null; cause = why;
        lastProgress = entity.level().getGameTime();
        if (entity.level() instanceof ServerLevel srv) ShellEffects.shatter(srv, at, scale, entity.getRandom());
        UUID lossId = ModRandom.identity(entity.getRandom());
        if (entity.isAlive()) {
            entity.mind().felt(EmotionEvent.ACCESSORY_LOST, 15, "accessory_loss:" + lossId);
            if (!"cut".equals(why)) Performances.play(entity, "sad.accessory_lost", Facts.of(""));
        }
        entity.syncHeadwear(visual());
        GameplayLog.event(entity, "headwear", "shell shattered cause={} attacker={} shards=0", why, attacker == null ? "none" : attacker.getUUID());
        return true;
    }
    /**
     * The hat breaks apart: two or three pieces fall around the owner, who is now a stranger to everyone that cannot see past a
     * missing hat, except a parent that saw or heard it break ({@link Recognition#via}).
     */
    private boolean shatter(String why, boolean burned) {
        if (entity.level().isClientSide || !entity.life().hasAccessory()) return false;
        var item = new ItemStack(ModItems.accessoryFor(entity));
        entity.life().removeAccessory();
        // The hat is gone: its children come down through the motor's interrupt bridge, where they are.
        if (entity.isVehicle()) entity.motor().interrupt("hat_shattered");
        damage = 0; mend = 0; reassembly = 0; shardsHeld = 0; cause = why;
        lastProgress = entity.level().getGameTime();
        shattered = !burned; lost = burned;
        shardToken = burned ? null : ModRandom.identity(entity.getRandom());
        shardsTotal = burned ? 0 : 2 + entity.getRandom().nextInt(2);
        int emitted=0;
        for (int piece = 0; piece < shardsTotal; piece++) if(dropShard(item, piece))emitted++;
        // The pieces become pickable after 40 ticks; scan just after that so the first one is targeted as soon as it settles.
        scanWait = 41;
        UUID lossId = shardToken != null ? shardToken : ModRandom.identity(entity.getRandom());
        if (entity.isAlive()) {
            entity.mind().felt(EmotionEvent.ACCESSORY_LOST, burned ? 20 : 15, "accessory_loss:" + lossId);
            if (!"cut".equals(why)) Performances.play(entity, "sad.accessory_lost", Facts.of(""));
        }
        GameplayLog.event(entity, "headwear", "accessory destroyed burned={} cause={} pieces={} emitted={} token={}", burned, why, shardsTotal, emitted, shardToken);
        return true;
    }
    /** @return whether the world accepted this one physical fragment. */
    private boolean dropShard(ItemStack hat, int piece) {
        var stack = new ItemStack(ModItems.ACCESSORY_SHARD.get());
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            tag.putString("Variant", entity.getVariant().assetId());
            tag.putString("SourceModel", ModItems.accessoryModelFor(entity));
            tag.putString("Accessory", BuiltInRegistries.ITEM.getKey(hat.getItem()).toString());
            // Its own piece number keeps the pieces from merging into one pile on the ground.
            tag.putInt("Piece", piece);
        });
        var drop = ModRandom.created(new ItemEntity(entity.level(), entity.getX(), entity.getEyeY(), entity.getZ(), stack), entity.getRandom());
        double angle = entity.getRandom().nextDouble() * Math.PI * 2;
        drop.setDeltaMovement(Math.cos(angle) * .12, .2, Math.sin(angle) * .12);
        drop.setPickUpDelay(40);
        return entity.level().addFreshEntity(drop);
    }

    // ---- shards ----------------------------------------------------------------------------------------------------
    /** One compatible physical piece, whether found on the ground or handed over. */
    public boolean takeShard(ItemStack stack, Player giver) {
        if (!(entity.level() instanceof ServerLevel) || transferredShardRefusalReason(stack) != null) return false;
        int required = shardsTotal >= 2 && shardsTotal <= 3 ? shardsTotal : REPLACEMENT_SHARDS;
        if (shardsHeld + 1 >= required && !entity.life().custody().putDownJunk()) return false;
        if (state() != State.SHATTERED) {
            State previous = state();
            // Retire a genuinely lost hat's old return capability only after accepting replacement material.
            // A still-custodied hat is rejected above; scanning never alters ownership or repair state.
            entity.life().removeAccessory();
            shattered = true; lost = false;
            damage = mend = reassembly = 0;
            if (shardsTotal < 2 || shardsTotal > 3) shardsTotal = REPLACEMENT_SHARDS;
            if (shardToken == null) shardToken = ModRandom.identity(entity.getRandom());
            cause = "replacement_fragments";
            GameplayLog.event(entity,"headwear","fragment replacement started previous={} held={} total={} token={}",
                    previous,shardsHeld,shardsTotal,shardToken);
        }
        int before=shardsHeld;
        shardsHeld++; lastProgress = entity.level().getGameTime();
        boolean complete = shardsHeld >= shardsTotal;
        if (complete && giver != null) entity.life().personality().accessoryReturned(giver.getUUID());
        entity.mind().add(complete ? -8 : -3, "shard_gathered");
        if (complete) Performances.play(entity, "joy.shard_gathered", Facts.of("shard_gathered"));
        else Performances.play(entity, "sad.shard_partial", Facts.of("shard_partial"));
        GameplayLog.event(entity, "headwear", "piece gathered held={} -> {} total={} token={} giver={}", before, shardsHeld, shardsTotal, shardToken, giver == null ? null : giver.getUUID());
        return true;
    }
    public boolean canReceiveTransferredShard(ItemStack stack) { return transferredShardRefusalReason(stack)==null; }
    /** Read-only category shared by player transfer and the actual gathering goal. */
    public String transferredShardRefusalReason(ItemStack stack) {
        if(stack.isEmpty()||!stack.is(ModItems.ACCESSORY_SHARD.get()))return "kind";
        var tag=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();
        var id=ResourceLocation.tryParse(tag.getString("Accessory"));
        var item=id==null?null:BuiltInRegistries.ITEM.getOptional(id).orElse(null);
        if(item==null)return "kind";
        String incompatible=AccessoryItem.recipientProfileMismatchReason(entity,item,tag);
        if(incompatible!=null)return "incompatible_"+incompatible;
        return shardReceiptRefusalReason();
    }
    /** Missing hats can be rebuilt from compatible material; worn, knitting and custodied hats need none. */
    private String shardReceiptRefusalReason() {
        if (isShell()) return "shell";
        String unavailable=entity.life().accessoryReceiptRefusalReason();
        if(unavailable!=null)return unavailable;
        if(state()==State.REASSEMBLING)return "already_full";
        if(state()==State.SHATTERED&&shardToken==null)return "missing_recipient_token";
        int required=shardsTotal>=2&&shardsTotal<=3?shardsTotal:REPLACEMENT_SHARDS;
        return shardsHeld>=required?"already_full":null;
    }
    /**
     * A whole compatible accessory is about to replace this shattered one.  The fragments already gathered in this
     * entity are still real repair material, so release them one by one before accepting the replacement.  Each
     * successful spawn is immediately reflected in {@code shardsHeld}; a failed spawn leaves the rest held and makes
     * the caller refuse the replacement rather than allowing {@link #clock()} to erase them.
     */
    public boolean releaseHeldShardsForWholeAccessory() {
        if (shardsHeld == 0) return true;
        if (shardsTotal <= 0 || shardsHeld > shardsTotal) {
            GameplayLog.limited(entity, "headwear", "replacement_held_shards_invalid", 40,
                    "whole accessory replacement refused reason=invalid_held_shard_count held={} total={}", shardsHeld, shardsTotal);
            return false;
        }
        var hat = new ItemStack(ModItems.accessoryFor(entity));
        int initiallyHeld = shardsHeld;
        while (shardsHeld > 0) {
            if (!dropShard(hat, shardsHeld)) {
                GameplayLog.limited(entity, "headwear", "replacement_held_shards_drop_failed", 40,
                        "whole accessory replacement refused reason=held_shard_drop_failed released={} remaining={} token={}",
                        initiallyHeld - shardsHeld, shardsHeld, shardToken);
                return false;
            }
            shardsHeld--;
        }
        target = null;
        GameplayLog.event(entity, "headwear", "held fragments released for whole accessory replacement released={} token={}",
                initiallyHeld, shardToken);
        return true;
    }
    /** Lose the remaining pieces for good (destroyed shard item, test door). */
    public void loseForGood(String why) {
        loseForGood(why, EmotionEvent.ACCESSORY_LOST.delta(), shardToken);
    }
    private void loseForGood(String why, float mag, UUID lossId) {
        if (entity.life().hasAccessory() || lost) return;
        UUID id = lossId != null ? lossId : ModRandom.identity(entity.getRandom());
        lost = true; shattered = false; shardToken = null; cause = why;
        if (entity.isAlive()) {
            entity.mind().felt(EmotionEvent.ACCESSORY_LOST, mag, "accessory_loss:" + id);
            Performances.play(entity, "sad.accessory_lost", Facts.of(""));
        }
        GameplayLog.event(entity, "headwear", "accessory lost permanently cause={}", why);
    }
    /** Positive destruction of the actual deployed hat invalidates its sole token, even after an earlier drift loss. */
    public boolean deployedDestroyed(UUID owner, UUID token, String why) {
        if (entity.level().isClientSide || !entity.life().matchesAccessory(owner, token)) return false;
        entity.life().removeAccessory(why);
        damage = mend = reassembly = shardsHeld = shardsTotal = 0;
        loseForGood(why, "burned".equals(why) ? 20 : EmotionEvent.ACCESSORY_LOST.delta(), token);
        return true;
    }
    private boolean restore() {
        if (!entity.life().wearAccessory()) return false;
        shattered = false; lost = false; shardsTotal = shardsHeld = 0; reassembly = 0; shardToken = null; mend = 0;
        damage = TORN; // the seams still show; it mends from here as a worn hat
        entity.mind().felt(EmotionEvent.ACCESSORY_RETURNED); Performances.play(entity, "joy.jewel_returned", Facts.of("accessory_reassembled"));
        GameplayLog.event(entity, "headwear", "accessory reassembled damage={}", damage);
        return true;
    }

    // ---- writes for status and tests -------------------------------------------------------------------------------
    private void shatterForStatus(boolean burned) {
        if (isShell()) shatterShell("status", null, null);
        else shatter("status", burned);
    }
    public String force(String what) {
        switch (what) {
            case "shatter" -> { if (!entity.life().hasAccessory()) return "not worn"; shatterForStatus(false); }
            case "burn" -> { if (!entity.life().hasAccessory()) return "not worn"; shatterForStatus(true); }
            case "lose" -> { if (entity.life().hasAccessory()) return "worn"; if (!shattered && !lost) { shattered = true; } loseForGood("status"); }
            case "gather" -> { if (state() != State.SHATTERED) return "not shattered"; if (!entity.life().custody().putDownJunk()) return "no junk drop"; shardsHeld = shardsTotal; lastProgress = entity.level().getGameTime(); }
            case "knit" -> { if (state() != State.REASSEMBLING) return "not reassembling"; if (!restore()) return "no junk drop"; }
            case "restore" -> { if (!entity.life().wearAccessory()) return "no junk drop"; clear(); damage = 0; if (isShell()) { shellMaxLife = computeShellMaxLife(); shellLife = shellMaxLife; } }
            default -> { return "shatter, burn, lose, gather, knit or restore"; }
        }
        return null;
    }
    public String setDamage(int value) {
        if (isShell()) {
            if (value < 0 || value > ShellLife.CRITICAL) return "0-3";
            if (!entity.life().hasAccessory()) return "not worn";
            shellMaxLife = computeShellMaxLife();
            shellLife = ShellLife.lifeForGrade(value, shellMaxLife);
            damage = value; shellMend = 0f; entity.syncHeadwear(visual()); return null;
        }
        if (value < 0 || value > 3) return "0-3 (3 shatters)";
        if (!entity.life().hasAccessory()) return "not worn";
        if (value == 3) { shatterForStatus(false); return null; }
        damage = value; mend = 0; return null;
    }
    public String setShellLife(float value) {
        if (!isShell()) return "not shell";
        if (!entity.life().hasAccessory()) return "not worn";
        if (!Float.isFinite(value) || value < 0f) return "need >= 0";
        ensureShellLife();
        if (value <= 0f) { shatterShell("status", null, null); return null; }
        shellLife = Math.min(shellMaxLife, value);
        damage = Math.max(0, ShellLife.grade(shellLife, shellMaxLife));
        shellMend = 0f;
        entity.syncHeadwear(visual());
        return null;
    }
    public String setFit(float ratio) {
        if (!(ratio >= MIN_FIT && ratio <= 1)) return "ratio " + MIN_FIT + "-1";
        fit = ratio * entity.family().scale(); return null;
    }
    private void clear() { shattered = lost = false; shardsTotal = shardsHeld = 0; reassembly = 0; shardToken = null; mend = 0; shellMend = 0f; cause = ""; }

    private void mendStep(int feeling, String where) {
        if (isShell()) {
            ensureShellLife();
            var result = ShellLife.tickMend(shellLife, shellMaxLife, shellMend,
                    ShellLife.mendRate(entity.life().nutrition(), feeling, entity.mind().nonYukkuri()));
            shellMend = result.progress();
            if (result.mended()) {
                float before = shellLife;
                shellLife = result.life();
                damage = result.afterGrade();
                if (entity.isAlive()) Performances.play(entity, "joy.jewel_joy", Facts.of(damage == 0 ? "accessory_mended" : ""));
                GameplayLog.event(entity, "headwear", "shell mended life={} -> {}/{} grade={} -> {} where={}",
                        before, shellLife, shellMaxLife, result.beforeGrade(), result.afterGrade(), where);
            }
            return;
        }
        if (damage > 0 && feeling > 0 && (mend += feeling) >= (damage >= TORN ? MEND_TORN : MEND_FRAYED)) {
            damage--; mend = 0;
            if (entity.isAlive()) Performances.play(entity, "joy.jewel_joy", Facts.of(damage == 0 ? "accessory_mended" : "")); // a partial mend is not "all fixed"
            GameplayLog.event(entity, "headwear", "accessory mended damage={} -> {} where={}", damage + 1, damage, where);
        }
    }

    // ---- every tick --------------------------------------------------------------------------------------------------
    public void clock() {
        if (entity.level().isClientSide) return;
        if (scanWait > 0) scanWait--;
        if (target != null && (!target.isAlive() || !canReceiveTransferredShard(target.getItem()))) target = null;
        // Find a dropped piece even while a stronger course holds the body, so it can give way the moment one is reachable.
        if (target == null && scanWait == 0) {
            String blocked = shardReceiptRefusalReason();
            if (blocked == null) blocked = inabilityReason();
            if (blocked != null) gatherCheck = blocked; else scanForShard();
        }
        entity.sanction().notice();
        if (sighting != null && (entity.tickCount > sightingUntil || !Contempt.stands(entity, sighting))) sighting = null;
        if (sighting == null && --contemptWait <= 0) {
            // A look only remembers whom it saw; the reaction is the observer's own act, offered below and run when chosen.
            sighting = Contempt.look(entity);
            if (sighting == null) contemptWait = Contempt.idleWait();
            else { sightingUntil = entity.tickCount + 40; contemptWait = 40; }
        }
        if (witnessed != null && (entity.tickCount > witnessedUntil || !Contempt.stands(entity, witnessed, answeredActs))) witnessed = null;
        if (witnessed == null && entity.tickCount % 10 == 0 && entity.isAlive()) {
            witnessed = Contempt.witness(entity, answeredActs);
            if (witnessed != null) witnessedUntil = entity.tickCount + Contempt.ACT_TTL;
        }
        if (entity.life().custody().junk() == null) junkMocked = false;
        else if (junkBeatWait > 0) junkBeatWait--;
        boolean worn = entity.life().hasAccessory();
        if (worn && (shattered || lost)) clear(); // put back on by some other path
        float body = entity.family().scale();
        if (fit <= 0 || fit > body) fit = body; // the hat never outgrows its owner
        int feeling = feeling();
        if (worn && isShell()) ensureShellLife();
        if (isShell() && state() == State.SHATTERED) { shattered = false; lost = true; shardToken = null; shardsTotal = shardsHeld = 0; }
        if (worn) {
            if (fit < body && feeling > 0 && entity.tickCount % 20 == 0) fit = Math.min(body, fit + GROWTH_PER_SECOND * feeling * Math.max(.3f, body));
            mendStep(feeling, "worn");
        } else if (state() == State.REASSEMBLING) {
            // Kept close and knitting even while miserable; only a broken mind stops it (recovery is not meant to be cruel).
            if (!entity.mind().nonYukkuri() && (reassembly += Math.max(1, feeling)) >= REASSEMBLE) restore();
        } else if (state() == State.SHATTERED && entity.level().getGameTime() - lastProgress > GIVE_UP_TICKS) loseForGood("gave_up");
        entity.syncHeadwear(visual());
    }

    /** Low mood: the mind is already uneasy, so a cover that does not belong on it is more than a haughty one can bear. */
    /** A proud body made to wear junk, mocked or uneasy, shakes it off rather than answering it. */
    private boolean shakesOff() {
        return JunkHeadwear.band(SocialDisposition.contact(entity, null)) == JunkHeadwear.Band.HAUGHTY && (junkMocked || lowMood());
    }
    /**
     * How much this body wants to answer the junk on its head. Fitting or a plain answer is the ordinary want; the proud body's shake is an
     * affront answered: its own hurt pride (mockery most, then the unease it carries) lifts it clear of a company or errand it is in the middle of.
     */
    private double junkDesire() {
        double base = DriveWeights.of("headwear", "junk", 55);
        if (!shakesOff()) return base;
        double unease = Math.min(1, Math.max(0, (entity.mind().unease() - MindLife.UNEASY) / (100 - MindLife.UNEASY)));
        return base + JUNK_AFFRONT + (junkMocked ? JUNK_MOCKED : 0) + JUNK_UNEASE * unease;
    }
    private static final double JUNK_AFFRONT = 15, JUNK_MOCKED = 10, JUNK_UNEASE = 10;
    private boolean lowMood() { return entity.mind().unease() >= MindLife.UNEASY; }

    // ---- goal: lick the pieces together ----------------------------------------------------------------------------
    @Override public String ownerId() { return "headwear"; }
    @Override public boolean active() { return target != null || entity.motor().current() instanceof JunkContact; }
    public String activity() { return target == null ? Behaviors.IDLE : entity.component(YukkuriComponents.MOUTH).isDown() ? Behaviors.SHARD_LICK : Behaviors.SHARD_SEEK; }
    private String inabilityReason() {
        if(!entity.isAlive())return "not_alive";
        if(entity.inert())return "no_ai";
        if(entity.isPanicking())return "panicking";
        if(entity.status().reactions().threat().responding()||entity.danger().perceivedNow())return "danger";
        if(entity.isCommandPlaying())return "command";
        if(entity.isPassenger())return "passenger";
        if(entity.life().isSleeping())return "sleeping";
        if(entity.life().mealTicks()>0)return "eating";
        if(entity.operations().active())return "operation";
        if(entity.mind().nonYukkuri())return "mind_broken";
        if(!entity.childhood().canLearn())return "movement_not_learned";
        return null;
    }
    private boolean able() { return inabilityReason()==null; }
    private boolean junkReady() {
        return (fittingJunk() || entity.life().custody().junk() != null)
                && JunkHeadwear.available(entity) && !entity.hasReaction() && entity.motor().current() == null
                && (fittingJunk() || JunkHeadwear.canAnswer(entity) && (junkMocked || junkBeatWait == 0)
                && JunkHeadwear.onDryGround(entity));
    }

    public DriveGoal goal() { return goal; }
    public DriveGoal contemptGoal() { return contemptGoal; }

    /** A stick left in her mouth by a hand-over that was cut short (a set-down stopped mid-beat, a young that left the braid by
     *  itself) goes back to her free braid as soon as the body has a moment: a full mouth takes no food. */
    public Goal regripGoal() {
        return new Goal() {
            private Stow back;
            private final MotorOwner tidy = new MotorOwner() {
                @Override public String ownerId() { return "kit_tidy"; }
                @Override public boolean active() { return back != null && entity.motor().current() == back; }
                @Override public boolean yields() { return true; }
            };
            @Override public boolean canUse() {
                if (entity.life().custody().kitPlace() != Held.Place.MOUTH || entity.motor().current() != null
                        || entity.life().isSleeping() || entity.isPanicking()) return false;
                back = Stow.regrip(entity, "tidy");
                return back != null && back.check(entity).ok();
            }
            @Override public void start() { entity.motor().run(tidy, back); }
            @Override public boolean canContinueToUse() { return tidy.active(); }
        };
    }
    public DriveGoal scornedGoal() { return scornedGoal; }

    /** Answering a contempt this body saw done to itself: its own performance and change of regard, no walking. */
    private final class ScornedExecutor extends DriveGoal {
        ScornedExecutor() { super(entity); setFlags(EnumSet.of(Flag.LOOK)); }
        @Override protected boolean eligible() {
            return witnessed != null && entity.isAlive() && !entity.inert() && entity.life().mealTicks() == 0
                    && !entity.life().isSleeping() && !entity.life().inSleepTask();
        }
        @Override protected List<Desire> wants() {
            var seen = witnessed;
            if (seen == null) return List.of();
            var kind = seen.act().kind();
            String kindName = kind.name();
            boolean hurts = ScornLadder.urgentAnswer(kindName);
            String key = hurts ? "answer" : kind == Contempt.Kind.DIRT ? "answer_dirt" : "answer_mild";
            return List.of(Desire.offer("contempt", "answer", seen.observer().getUUID(),
                    DriveWeights.of("contempt", key, ScornLadder.answerDesire(kindName)), 0,
                    hurts ? Tier.URGENT : Tier.ORDINARY,
                    () -> List.of(entity.blockPosition(), seen.observer().blockPosition()), () -> kind + " seen from " + seen.observer().getUUID()));
        }
        @Override public boolean stillValid() { return false; }
        @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
            var seen = witnessed;
            if (seen == null || !seen.observer().getUUID().equals(offer.desire().target()) || !Contempt.stands(entity, seen, answeredActs)) return false;
            witnessed = null;
            long now = entity.level().getGameTime();
            answeredActs.put(seen.observer().getUUID(), seen.act().tick());
            if (answeredActs.size() > 8) answeredActs.values().removeIf(t -> now - t > 200);
            Contempt.answer(entity, seen);
            return true;
        }
        @Override public ExecutorGate.Step advance() { return ExecutorGate.Step.DONE; }
        @Override public void end(String reason) {}
    }

    /** Reacting to a hatless stranger, a junk cover or dirt it has just sighted: a performance and a change of regard, no walking. */
    private final class ContemptExecutor extends DriveGoal {
        ContemptExecutor() { super(entity); setFlags(EnumSet.of(Flag.LOOK)); }
        @Override protected boolean eligible() { return sighting != null && entity.isAlive() && !entity.inert(); }
        @Override protected List<Desire> wants() {
            var seen = sighting;
            if (seen == null) return List.of();
            boolean monster = seen.kind() == Contempt.Kind.HATLESS && Recognition.grotesque(seen.target());
            boolean mild = ScornLadder.isMildSight(seen.kind().name());
            return List.of(Desire.offer("contempt", seen.kind().name().toLowerCase(Locale.ROOT), seen.target().getUUID(),
                    DriveWeights.of("contempt", mild ? "dirt" : "react", ScornLadder.sightDesire(seen.kind().name())),
                    mild ? 0 : entity.distanceToSqr(seen.target()), monster ? Tier.URGENT : Tier.ORDINARY,
                    () -> List.of(entity.blockPosition(), seen.target().blockPosition()), () -> seen.kind() + " sighted " + seen.target().getUUID()));
        }
        @Override public boolean stillValid() { return false; }
        @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
            var seen = sighting;
            if (seen == null || !seen.target().getUUID().equals(offer.desire().target()) || !Contempt.stands(entity, seen)) return false;
            sighting = null;
            contemptWait = Contempt.react(entity, seen);
            return true;
        }
        @Override public ExecutorGate.Step advance() { return ExecutorGate.Step.DONE; }
        @Override public void end(String reason) {}
    }

    /**
     * The headwear errands as offers: licking up a dropped piece the clock has already found ({@code target}), and answering a junk
     * cover (fitting it, or the haughty shake-off). Both are read-only until chosen; the piece scan is the clock's.
     */
    private final class Executor extends DriveGoal {
        Executor() { super(entity); setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }
        @Override protected boolean eligible() { return entity.isAlive() && !entity.inert(); }
        @Override protected List<Desire> wants() {
            if (gatheringShard()) {
                var piece = target;
                double desire = HeadwearWear.shardDesire(DriveWeights.of("headwear", "shard", 60),
                        entity.body().hasLeakingWound(), entity.body().weak());
                return List.of(Desire.offer("headwear", "shard", piece.getUUID(), desire,
                        entity.distanceToSqr(piece), Tier.ORDINARY, () -> List.of(entity.blockPosition(), piece.blockPosition()),
                        () -> "dropped piece " + piece.getUUID()));
            }
            if (target == null && !(entity.motor().current() instanceof JunkContact) && junkReady())
                return List.of(Desire.offer("headwear", "junk", null, junkDesire(), 0, Tier.ORDINARY,
                        () -> List.of(entity.blockPosition()), () -> "junk cover on the head"));
            return List.of();
        }
        @Override public boolean stillValid() { return continues(); }
        @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) { return offer.desire().intentId().equals("shard") ? beginShard() : beginJunk(); }
        @Override public ExecutorGate.Step advance() { return stepGoal(); }
        @Override public void end(String reason) { stopGoal(); }
    }
    /** Look for a dropped piece this body can reach; the goal licks it up, and the grief peak yields the body to it. */
    private void scanForShard() {
        scanWait = 60;
        var candidates = entity.level().getEntitiesOfClass(ItemEntity.class, entity.getBoundingBox().inflate(12, 4, 12),
                item -> item.isAlive() && !item.hasPickUpDelay() && canReceiveTransferredShard(item.getItem()));
        gatherCandidates=candidates.size();gatherReachable=0;gatherScanTick=entity.level().getGameTime();
        for(var item:candidates){
            if(shardStand.refused(entity,item)||!entity.life().reachable(item.blockPosition(),false))continue;
            gatherReachable++;
            if(target==null||entity.distanceToSqr(item)<entity.distanceToSqr(target))target=item;
        }
        gatherCheck=target!=null?"target_selected":candidates.isEmpty()?"no_compatible_fragments":"no_reachable_fragments";
        if(target==null&&!candidates.isEmpty())GameplayLog.limited(entity,"headwear","shard_scan_no_path",200,
                "shard scan blocked reason=no_reachable_fragments candidates={} sampleDrop={} samplePosition={} held={} total={}", () -> new Object[]{
                    gatherCandidates,candidates.getFirst().getUUID(),candidates.getFirst().blockPosition(),shardsHeld,shardsTotal});
        elapsed = 0;
    }
    /** A dropped piece this body can still walk to and lick up right now. */
    public boolean gatheringShard() {
        return target != null && target.isAlive() && canReceiveTransferredShard(target.getItem()) && able();
    }
    private boolean continues() {
        return entity.motor().current() instanceof JunkContact && JunkHeadwear.available(entity) && JunkHeadwear.onDryGround(entity)
                || target != null && target.isAlive() && canReceiveTransferredShard(target.getItem()) && elapsed < 600 && able();
    }
    private boolean beginShard() {
        if (!gatheringShard()) return false;
        entity.social().stop();
        GameplayLog.event(entity,"headwear","shard gathering started drop={} count={} state={} held={} total={}",
                target.getUUID(),target.getItem().getCount(),stateId(),shardsHeld,shardsTotal);
        return true;
    }
    private boolean beginJunk() {
        entity.social().stop();
        SurfaceApproach.stopWalking(entity);
        if (fittingJunk()) {
            if (JunkHeadwear.bareHead(entity) && JunkHeadwear.onDryGround(entity))
                entity.motor().run(this, new JunkContact(YukkuriAction.THINK, "look_down",
                        JunkHeadwear.line(entity, "junk_unsure", "shy"), () -> JunkHeadwear.finishFit(entity)));
            if (entity.motor().current() instanceof JunkContact) return true;
            // It cannot fit the piece here (hat back, wet or loose ground, or the motor refused): it sets the piece down, so the offer does not return every tick.
            stopGoal();
            return false;
        }
        if (shakesOff()) {
            boolean mocked = junkMocked;
            if (!entity.motor().run(this, new JunkContact(YukkuriAction.SHAKE, "angry",
                    JunkHeadwear.line(entity, "junk_indignant", "request_sulk"), () -> JunkHeadwear.shakeOff(entity, mocked)))) { junkBeatWait = 20; return false; }
            junkBeatWait = 600;
        } else junkBeatWait = JunkHeadwear.answer(entity, junkMocked);
        junkMocked = false;
        return true;
    }
    private ExecutorGate.Step stepGoal() {
        if (target == null) return entity.motor().current() instanceof JunkContact ? ExecutorGate.Step.RUNNING : ExecutorGate.Step.DONE;
        elapsed++;
        entity.getLookControl().setLookAt(target, 30, 30);
        int before = target.getItem().getCount();
        var took = shardStand.fetch("shard_gather", entity, target, 1, shardWalk, LICK_TICKS, one -> takeShard(one, null));
        if (took == Take.WAITING) return ExecutorGate.Step.RUNNING;
        if (took == Take.TAKEN) GameplayLog.event(entity,"headwear","ground shard consumed drop={} count={} -> {}",target.getUUID(),before,target.getItem().getCount());
        target = null;
        // Move on to the next piece at once instead of drooping with nothing to do between them.
        if (state() == State.SHATTERED) scanWait = 5;
        return ExecutorGate.Step.DONE;
    }
    private void stopGoal() {
        entity.motor().cancel(this, "headwear_goal_stopped");
        if (target == null && fittingJunk() && entity.isAlive()) {
            var mouth = entity.component(YukkuriComponents.MOUTH);
            if (ItemContact.release(entity, mouth.stack(Purpose.JUNK_FIT), entity.position(), Vec3.ZERO) != null)
                mouth.clear(Purpose.JUNK_FIT);
        }
        if(target!=null)GameplayLog.limited(entity,"headwear","shard_gather_interrupted",100,
                "shard gathering interrupted drop={} alive={} elapsed={} held={} total={}",target.getUUID(),target.isAlive(),
                elapsed,shardsHeld,shardsTotal);
        target = null; shardWalk.stop(); entity.getNavigation().stop();
    }

    // ---- what it saw of its young's hats (Recognition) -------------------------------------------------------------------
    /** It saw (or heard) its young {@code young}'s hat come off in the loss stamped {@code since}. */
    void rememberBare(UUID young, long since) {
        sawBare.put(young, since);
        if (sawBare.size() > SAW_BARE_CAPACITY)
            sawBare.entrySet().stream().min(Map.Entry.comparingByValue()).ifPresent(oldest -> sawBare.remove(oldest.getKey()));
    }

    /** {@code young} is bare from the very loss it saw: the same hatless spell, not a later one it missed. */
    boolean sawGoBare(YukkuriEntity young) {
        Long since = sawBare.get(young.getUUID());
        return since != null && since == young.life().custody().since();
    }

    // ---- save ----------------------------------------------------------------------------------------------------
    public CompoundTag save() {
        var tag = new CompoundTag();
        tag.putInt("Damage", damage); tag.putInt("Mend", mend); tag.putFloat("Fit", fit);
        if (isShell() && shellMaxLife > 0f) {
            tag.putFloat(ShellItems.KEY_LIFE, shellLife);
            tag.putFloat(ShellItems.KEY_MAX, shellMaxLife);
            tag.putFloat("ShellMend", shellMend);
        }
        tag.putBoolean("Shattered", shattered); tag.putBoolean("Lost", lost);
        if (shardToken != null) tag.putUUID("ShardToken", shardToken);
        tag.putInt("ShardsTotal", shardsTotal); tag.putInt("ShardsHeld", shardsHeld); tag.putInt("Reassembly", reassembly);
        tag.putLong("LastProgress", lastProgress); tag.putString("Cause", cause);
        if (junkRefitAt > entity.level().getGameTime()) tag.putLong("JunkRefitAt", junkRefitAt);
        if (junkMocked) tag.putBoolean("JunkMocked", true);
        if (!sawBare.isEmpty()) {
            var list = new ListTag();
            sawBare.forEach((young, since) -> { var e = new CompoundTag(); e.putUUID("Young", young); e.putLong("Since", since); list.add(e); });
            tag.put("SawBare", list);
        }
        return tag;
    }
    public void load(CompoundTag tag) {
        int maxDamage = isShell() ? ShellLife.CRITICAL : TORN;
        damage = Math.clamp(tag.getInt("Damage"), 0, maxDamage); mend = Math.max(0, tag.getInt("Mend"));
        if (isShell() && tag.contains(ShellItems.KEY_MAX) && tag.getFloat(ShellItems.KEY_MAX) > 0f) {
            shellMaxLife = Math.max(ShellLife.MIN_MAX, tag.getFloat(ShellItems.KEY_MAX));
            shellLife = Math.clamp(tag.getFloat(ShellItems.KEY_LIFE), 0f, shellMaxLife);
            shellMend = Math.max(0f, tag.getFloat("ShellMend"));
            damage = Math.max(0, ShellLife.grade(shellLife, shellMaxLife));
        } else {
            shellMaxLife = -1f; shellLife = -1f; shellMend = 0f;
        }
        fit = tag.contains("Fit") ? tag.getFloat("Fit") : -1; if (!Float.isFinite(fit)) fit = -1;
        shattered = tag.getBoolean("Shattered"); lost = tag.getBoolean("Lost");
        shardToken = tag.hasUUID("ShardToken") ? tag.getUUID("ShardToken") : null;
        shardsTotal = Math.clamp(tag.getInt("ShardsTotal"), 0, 3); shardsHeld = Math.clamp(tag.getInt("ShardsHeld"), 0, shardsTotal);
        reassembly = Math.max(0, tag.getInt("Reassembly")); lastProgress = tag.getLong("LastProgress"); cause = tag.getString("Cause");
        junkRefitAt = tag.getLong("JunkRefitAt");
        junkMocked = tag.getBoolean("JunkMocked");
        sawBare.clear();
        for (var e : tag.getList("SawBare", Tag.TAG_COMPOUND)) {
            var entry = (CompoundTag) e;
            sawBare.put(entry.getUUID("Young"), entry.getLong("Since"));
        }
        if (shattered && (isShell() || shardToken == null)) { shattered = false; lost = true; shardToken = null; shardsTotal = shardsHeld = 0; }
        target = null; hatlessContacts.clear(); scornedRounds = 0; lastScornedTick = 0; lastScornEventTick = 0; lastScornEvent = ""; scornAvoidUntil.clear();
        gatherCheck="not_checked";gatherScanTick=-1;gatherCandidates=gatherReachable=0;
    }
}
