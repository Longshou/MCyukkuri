package io.github.longshou.mcyukkuri.pet.rules;

import io.github.longshou.mcyukkuri.badge.BadgeConduct;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.interaction.WheelWait;
import io.github.longshou.mcyukkuri.life.BehaviorContinuity;
import io.github.longshou.mcyukkuri.mind.Sweetness;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.pet.PetScenes;
import io.github.longshou.mcyukkuri.pet.rules.RulesMath.Choice;
import io.github.longshou.mcyukkuri.pet.social.BadgeSocial;
import io.github.longshou.mcyukkuri.registry.ModParticles;
import io.github.longshou.mcyukkuri.registry.ModSounds;
import io.github.longshou.mcyukkuri.social.ProtectivePuff;
import io.github.longshou.mcyukkuri.social.RumpDancer;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.social.Temperament;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.PunishmentReaction;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.UUID;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public final class Conscience {
    private final YukkuriEntity pet;
    private final HouseRule.Policy policy = new HouseRule.Policy();
    private final Map<HouseRule, Long> cautionUntil = new EnumMap<>(HouseRule.class);
    private HouseRule guilt;
    private UUID guiltOwner;
    private long at;
    /** What the pet itself knows of its secret and what the owner really perceived of it (see {@link GuiltState}, {@link OwnerEvidence}). */
    private final Guilt secret = new Guilt();
    private long reactAfter;
    /** Ten seconds: a catch the pet cannot freeze for within this (a long meal, a flight) is lost, not replayed late. */
    private static final int CATCH_PATIENCE = 200;
    /** How far from its young a parent that is paying penance can see the owner treat them. */
    private static final int PARENT_RANGE = 16;
    /** How far from the owner the "sync to nearby own pets" button reaches. */
    public static final int SYNC_RANGE = 16;
    /** Brief debounce before answering a rule toggle: lets rapid double-clicks settle on the final rule state without a bogus bow. */
    private static final int ANSWER_DEBOUNCE = 16;
    /** A secret act this fresh (ten seconds) is still being committed: the owner's voice or hand on the pet stops it and is the catch. */
    private static final int ACTIVE_BREACH = 200;
    /** A catch is remembered as unresolved for a day. */
    private static final int DAY = 24000;
    private UUID lastOwnerId;
    private net.minecraft.world.phys.Vec3 lastOwnerPos;
    private long lastHumAt = -100;
    private long nextHumNoteAt = -1;
    private long catchAt = -1;
    /** How the pending catch is staged: by sight, owned up or slipped under questioning, or a denial broken (see {@link Penance.Entrance}). */
    private Penance.Entrance catchEntrance = Penance.Entrance.CAUGHT;
    private boolean catchSlip;
    /** The owner has been told on screen that they found this breach. */
    private boolean announced;
    /** The newest answer to a question: an older one still waiting to be shown is stale. */
    private int replySeq;
    /** In a gold exam nothing is to be eaten unasked, whatever its owner's own rules say. Runtime only. */
    private boolean examined;
    /** When the owner's last question or stroke that is answered by a reply came in (the answer's latency is measured from it). */
    private long askedAt;
    private Penance penance;
    private Penance.Verdict early;
    private boolean earlyBlow, earlyBadge;
    /** The young whose treatment was an answer given before the penance opened, or null when the owner's own hand gave it. */
    private YukkuriEntity earlyChild;
    /** The owner before whom the pet stands waiting for its opening line; the owner's hand or its child's treatment is already its answer. */
    private LivingEntity awaitingAnswer;
    private long answerHoldUntil;
    private LivingEntity answerFocus;
    /** Five seconds: after a walk-up ends without an answer (the owner looked away, the path was blocked) the pet gathers itself and tries again. */
    private static final int APPROACH_COOLDOWN = 100;
    private static final int GUILT_TICKS = 4;
    private final Map<BadgeConduct.Case, Long> approachReady = new HashMap<>();
    /** Guilt over a secret brood awaiting confession, 0-1: it rises each tick while the confession is pending (see {@link #tickGuilt}). */
    private float guiltPressure;

    final Elopement departure;
    private final WheelWait wheelWait;
    public Conscience(YukkuriEntity pet) { this.pet = pet; departure = new Elopement(pet); wheelWait = new WheelWait(pet); }

    public WheelWait wheelWait() { return wheelWait; }

    public void ownerIntervened(UUID actor) { departure.counter(actor); }
    public void sprayedBy(Player sprayer) { departure.sprayedBy(sprayer); }
    public boolean trystWith(YukkuriEntity peer) { return departure.trystWith(peer); }

    /** Per-pet independent house rules. */
    public int ruleMask() { return policy.mask(); }
    public boolean ruleEnabled(HouseRule rule) { return policy.enabled(rule); }
    public int ruleVersion() { return policy.version(); }
    public boolean told() { return policy.told(pet.pet().owner()); }
    public boolean binds(HouseRule rule) { return binds(rule, false); }
    private boolean binds(HouseRule rule, boolean permitted) {
        return pet.pet().isPet() && (policy.binds(pet.pet().owner(), rule, permitted)
                || examined && rule == HouseRule.NO_EATING_UNASKED && !permitted);
    }

    public void examined(boolean now) { examined = now; }

    /** The rule it has broken since then, or null. */
    public HouseRule brokenSince(long time) { return guilt != null && at >= time ? guilt : null; }

    /** Reset this pet's rules back to default without any reaction (scenario setup only). */
    public void resetRules() {
        policy.reset();
        cautionUntil.clear();
        clearAnswerHold();
    }

    /**
     * Copy this pet's current rules onto every other loaded pet owned by {@code owner} within {@link #SYNC_RANGE}. Rules stay
     * independent per pet afterwards. Synced pets that see or hear the owner (shared perception layer) notice immediately and
     * react as with any rule change; sleeping or out-of-earshot pets keep the synced rules as untold until they meet the owner.
     */
    public int syncNearby(Player owner) {
        if (!pet.pet().isPet() || !pet.pet().owned(owner) || !(owner.level() instanceof ServerLevel level)) return 0;
        int mask = policy.mask(), synced = 0, delay = ANSWER_DEBOUNCE;
        for (var peer : level.getEntitiesOfClass(YukkuriEntity.class, owner.getBoundingBox().inflate(SYNC_RANGE),
                y -> y != pet && y.isAlive() && !y.body().dying() && y.pet().isPet() && y.pet().owned(owner))) {
            var via = Senses.perceives(peer, owner.getEyePosition(), null, Cue.RULE_CHANGE);
            boolean perceived = via != null && !peer.isPassenger();
            int result = peer.pet().conscience().applySync(owner, mask, perceived, via, delay);
            if (result > 0) {
                synced++;
                if (result == 2) delay += 12;
            }
        }
        GameplayLog.event(pet, "rules", "sync owner={} mask={} synced={}", owner.getUUID(), mask, synced);
        return synced;
    }

    /** Returns 0 when nothing changed, 1 when synced silently (untold or no affected rule), 2 when synced with a reaction. */
    private int applySync(Player owner, int mask, boolean perceived, Senses.Via via, int delay) {
        boolean wasTold = told();
        int diff = policy.sync(owner.getUUID(), mask, perceived);
        if (diff == 0 && wasTold) return 0;
        int version = policy.version();
        GameplayLog.event(pet, "rules", "synced owner={} mask={} diff={} perceived={} via={} version={}",
                owner.getUUID(), mask, diff, perceived, via == null ? "NONE" : via, version);
        if (!perceived || diff == 0) return 1;
        HouseRule picked = null;
        double bestUrge = -1;
        for (var rule : HouseRule.values()) {
            if ((diff & rule.bit()) == 0 || !affectedBy(rule)) continue;
            double u = urge(rule);
            if (picked == null || u > bestUrge || (u == bestUrge && policy.enabled(rule) && !policy.enabled(picked))) {
                picked = rule;
                bestUrge = u;
            }
        }
        if (picked == null) return 1;
        var chosen = picked;
        boolean loosened = !policy.enabled(chosen);
        GameplayLog.event(pet, "rules", "change noticed rule={} via={} version={} source=sync", chosen.key(), via, version);
        holdRuleAnswer(owner, delay + 40);
        PetScenes.later(pet, delay, () -> {
            if (policy.version() == version) ruleChanged(owner, chosen, loosened, version);
        });
        return 2;
    }

    /**
     * Toggle one house rule for THIS pet alone. An awake pet hears it at once and answers by its own numbers; a sleeping pet
     * keeps "untold" until it wakes and meets the owner. Nearby owned housemates who see or hear the change through the shared
     * perception layer react as onlookers without their own rules changing.
     */
    public void toggle(Player owner, HouseRule rule) {
        if (!pet.pet().isPet() || !pet.pet().owned(owner)) return;
        boolean awake = !pet.life().isSleeping() && !pet.isPassenger();
        boolean on = policy.toggle(owner.getUUID(), rule, awake);
        int version = policy.version();
        boolean loosened = !on;
        GameplayLog.event(pet, "rules", "set owner={} rule={} on={} version={}", owner.getUUID(), rule.key(), on, version);
        if (awake) {
            GameplayLog.event(pet, "rules", "change noticed rule={} via=SAW version={}", rule.key(), version);
            holdRuleAnswer(owner, ANSWER_DEBOUNCE + 40);
            PetScenes.later(pet, ANSWER_DEBOUNCE, () -> {
                if (policy.version() == version) ruleChanged(owner, rule, loosened, version);
            });
        }
        int delay = ANSWER_DEBOUNCE + 10;
        for (var witness : Senses.witnesses((ServerLevel) owner.level(), owner.getEyePosition(), null, Cue.RULE_CHANGE, pet)) {
            var peer = witness.body();
            if (!peer.pet().owned(owner)) continue;
            GameplayLog.event(peer, "rules", "change witnessed target={} rule={} on={} via={}", pet.getUUID(), rule.key(), on, witness.via());
            int wait = delay;
            PetScenes.later(peer, wait, () -> {
                if (pet.isAlive() && policy.version() == version) peer.pet().conscience().ruleWitnessed(owner, pet, rule, loosened, version);
            });
            delay += 10;
        }
    }

    public void tell(Player owner) {
        if (HumanSight.sees(owner, pet)) toldBy(owner);
    }

    /** An untold pet (for example one that was asleep when its rule changed) learns its current rules on meeting the owner. */
    void toldBy(Player owner) {
        if (!pet.pet().isPet() || !pet.pet().owned(owner) || told() || pet.life().isSleeping() || pet.isPassenger()) return;
        if (!policy.markTold(owner.getUUID())) return;
        PetScenes.act(pet, YukkuriAction.BOW, policy.hasRestrictions() ? "ashamed" : "shy_peek", "", 40, owner);
        GameplayLog.event(pet, "rules", "told version={} owner={}", policy.version(), owner.getUUID());
    }

    /** Movement/look hold while this pet is playing its rule-change or witness answer, so roaming does not waddle away mid-bow. */
    public boolean answeringRule() {
        if (answerHoldUntil <= 0) return false;
        long now = pet.level().getGameTime();
        if (now >= answerHoldUntil || !pet.isAlive() || !pet.pet().calm() || catchPending() || penance != null
                || answerFocus == null || !answerFocus.isAlive() || answerFocus.level() != pet.level()) {
            clearAnswerHold();
            return false;
        }
        return true;
    }

    LivingEntity answerFocus() { return answerFocus; }

    /** The pet stands and turns to {@code focus} for {@code ticks} (the beat that says it heard a click), unless it has something heavier to do. */
    public void attend(LivingEntity focus, int ticks) {
        holdRuleAnswer(focus, ticks);
    }

    void holdRuleAnswer(LivingEntity focus, int ticks) {
        if (focus == null || !focus.isAlive()) return;
        answerFocus = focus;
        answerHoldUntil = Math.max(answerHoldUntil, pet.level().getGameTime() + ticks);
    }

    void clearAnswerHold() {
        answerHoldUntil = 0;
        answerFocus = null;
    }

    /** Clears both the short rule/click attend hold and any active care-wheel wait (e.g. when penance begins or owner changes). */
    void clearAllHolds(String reason) {
        clearAnswerHold();
        wheelWait.cancel(reason);
    }

    /** How far from the owner's rule change a partner still counts as one this pet could turn to. */
    private static final int PARTNER_RANGE = 12;
    /** The pause between the two beats of one answer; how long the witness and bystander beats and the gap between beats wait for a held face or the previous line; the retry step. */
    private static final int BEAT_GAP = 6, NEXT_PATIENCE = 500, RETRY_TICKS = 20;
    /** How long a click's answer waits for a held face before it gives up (the acknowledgement of the click covers the wait): never a long block. */
    private static final int ANSWER_PATIENCE = 40;

    /** How much this pet wants what the rule withholds, 0-1: the same pressure that tempts it to break the rule. */
    private double urge(HouseRule rule) {
        var personality = pet.life().personality();
        return Math.clamp(switch (rule) {
            case NO_SUKKIRI -> pet.family().pentUp() / 100;
            case NO_SINGING -> pet.dailyLife().boredom() / 100.0;
            case NO_LEAVING_YARD -> Math.max(pet.dailyLife().boredom() / 100.0, personality.temperament().curious());
            case NO_EATING_UNASKED -> 1 - pet.life().nutrition() / 100;
            case NO_BULLYING -> personality.escalationScore() / 100.0;
            case NO_TUB_WHEN_HEALTHY -> Math.max(pet.dailyLife().boredom() / 100.0, pet.mind().unease() / 100.0);
            case NO_TUB_WHEN_HURT -> Math.max(pet.body().condition().painSeverity() / 3.0, 1 - pet.body().healthRatio());
            case GIVE_WAY -> 0;
            case NO_DANCING -> RumpDancer.eagerness(pet);
        }, 0, 1);
    }

    /** Whether the rule changes anything for this pet: only a fertile adult at ease has a say about the breeding ban. */
    private boolean affectedBy(HouseRule rule) {
        if (rule != HouseRule.NO_SUKKIRI) return true;
        var family = pet.family();
        return pet.status().identity().canConceive() && family.adult() && !family.sterile() && !family.elder() && family.brood() == null
                && family.recovery() == 0 && !family.carryingOrLifting() && family.carrying().isEmpty();
    }

    /** One rule change as this pet answers it: the beats its numbers chose, whom it glances at, and the revision that makes it stale. */
    private record Answer(Player owner, HouseRule rule, boolean loosened, int version, List<RuleReaction.Beat> beats, YukkuriEntity partner) {
        String change() { return loosened ? "loosened" : "tightened"; }
    }

    /**
     * This pet's own rule was just changed while it was awake: it answers once by its own numbers ({@link RuleReaction}),
     * the same for every rule. A breeding rule change glances at the nearest compatible partner afterwards.
     */
    private void ruleChanged(Player owner, HouseRule rule, boolean loosened, int version) {
        if (!told() || !pet.isAlive() || !pet.pet().calm() || !affectedBy(rule) || !PetScenes.ready(pet, "rule_change", 200)) return;
        var temper = pet.life().personality().temperament();
        int obedience = pet.pet().obedience(), fear = pet.life().personality().fear(owner.getUUID());
        double urge = urge(rule);
        YukkuriEntity partner = null;
        if (rule == HouseRule.NO_SUKKIRI) {
            var family = pet.family();
            partner = pet.level().getEntitiesOfClass(YukkuriEntity.class, pet.getBoundingBox().inflate(PARTNER_RANGE),
                            y -> y.isAlive() && family.compatibleWith(y) && pet.hasLineOfSight(y))
                    .stream().min(Comparator.comparingDouble(pet::distanceToSqr)).orElse(null);
        }
        var beats = RuleReaction.choose(loosened, urge, obedience, fear, temper, rule == HouseRule.NO_SUKKIRI ? "permit_glad" : "rule_loosen");
        var answer = new Answer(owner, rule, loosened, version, beats, partner);
        GameplayLog.event(pet, "rules", "rule reaction rule={} change={} beats={} urge={} obedience={} fear={} boldness={} partner={}",
                rule.key(), answer.change(), beats.size(), urge, obedience, fear, pet.life().personality().boldness(),
                partner == null ? "-" : partner.getUUID());
        showRuleBeat(answer, 0, 0);
    }

    /**
     * One beat of this pet's answer to its own rule change, after {@code delay} ticks. One wait with one absolute deadline
     * ({@link #NEXT_PATIENCE}): the beat is shown the first tick this pet's speech clock is open for a rank-2 line (its own gap and the
     * nearest speaker's turn) and its face is free, or on the deadline; a newer revision supersedes it at once.
     */
    private void showRuleBeat(Answer answer, int index, int delay) {
        long since = now();
        holdRuleAnswer(answer.owner(), delay + RETRY_TICKS);
        var beat = answer.beats().get(index);
        long deadline = since + delay + NEXT_PATIENCE;
        PetScenes.await(pet, since + delay, deadline, expired -> tryBeat(
                beat, answer.owner(), answer.owner(), answer.owner(),
                () -> pet.isAlive() && pet.pet().calm() && pet.pet().ownedBy(answer.owner().getUUID()) && policy.version() == answer.version(),
                expired, deadline, since,
                (said, spoken) -> GameplayLog.event(pet, "rules",
                        "rule reaction speech beat={} event={} tick={} holdEnd={} spoken={}",
                        beat.name(), said.line(), said.tick() < 0 ? "none" : said.tick(), said.holdEnd(), spoken),
                (shown, waited) -> GameplayLog.event(pet, "rules",
                        "rule reaction rule={} change={} beat={} face={} line={} shown={} waited={}",
                        answer.rule().key(), answer.change(), beat.name(), beat.face(), beat.event(), shown, waited),
                lineDone -> {
                    var glance = answer.partner();
                    if (beat.toward() && glance != null) {
                        PetScenes.later(pet, beat.ticks(), () -> { if (pet.isAlive() && glance.isAlive()) pet.pet().glanceAt(glance, 40); });
                    }
                    if (index + 1 < answer.beats().size()) nextRuleBeat(answer, index + 1, lineDone, beat.ticks() + BEAT_GAP);
                }));
    }

    /** The next beat starts once the one before it has said its line and the shared speech clock is free, so its own line is heard. */
    private void nextRuleBeat(Answer answer, int index, boolean[] lineDone, int wait) {
        holdRuleAnswer(answer.owner(), wait + RETRY_TICKS);
        long start = now() + wait;
        PetScenes.await(pet, start, start + NEXT_PATIENCE, expired -> {
            if (policy.version() != answer.version()) { clearAnswerHold(); return true; }
            if (!(lineDone[0] && pet.quiet()) && !expired) {
                holdRuleAnswer(answer.owner(), RETRY_TICKS);
                return false;
            }
            showRuleBeat(answer, index, 0);
            return true;
        });
    }

    private record BeatLine(String line, long tick, long holdEnd) {}

    /**
     * Unified runner for rule-change, witness, and bystander beats: gates on {@code nextSpeech(2)} ({@code listener}: the owner a pet answers, null for an onlooker's remark), holds at least
     * {@link FaceRules.Tier#MEDIUM} so deferred speech always fits, and retries or drops the beat together with its line
     * if the line could not be spoken (never leaving a half-played silent beat).
     */
    private boolean tryBeat(RuleReaction.Beat beat, Player lineOwner, LivingEntity focus, LivingEntity listener,
                            java.util.function.BooleanSupplier valid, boolean expired, long deadline, long since,
                            java.util.function.BiConsumer<BeatLine, Boolean> logSpeech,
                            java.util.function.BiConsumer<Boolean, Long> logShown,
                            java.util.function.Consumer<boolean[]> onStarted) {
        if (!valid.getAsBoolean()) {
            clearAnswerHold();
            return true;
        }
        if (!expired && (pet.nextSpeech(2, listener) > now() || pet.hasDelayedLine())) {
            holdRuleAnswer(focus, RETRY_TICKS);
            return false;
        }
        long waited = now() - since;
        String line = BadgeSocial.reactionLine(pet, beat.event(), lineOwner);
        holdRuleAnswer(focus, beat.ticks() + 20);
        pet.getLookControl().setLookAt(focus, 30, 30);
        var tier = beat.ticks() >= 160 ? FaceRules.Tier.LONG : FaceRules.Tier.MEDIUM;
        var lineDone = new boolean[1];
        boolean shown = pet.showWithDeferredLine(beat.action(), beat.ticks(), beat.face(), line, tier, 2, null, listener, said -> {
            logSpeech.accept(new BeatLine(line, said.tick(), said.holdEnd()), said.spoken());
            if (said.spoken()) {
                lineDone[0] = true;
                logShown.accept(true, waited);
                onStarted.accept(lineDone);
                return;
            }
            // Drop the half-played pose together with its unspoken line, then retry if within the deadline.
            if (!pet.isPanicking() && !inPenance() && !catchPending() && pet.reactionAction() == beat.action()) {
                pet.cancelReaction();
            }
            if (now() < deadline && valid.getAsBoolean()) {
                holdRuleAnswer(focus, RETRY_TICKS);
                PetScenes.await(pet, now() + RETRY_TICKS, deadline,
                        exp -> tryBeat(beat, lineOwner, focus, listener, valid, exp, deadline, since, logSpeech, logShown, onStarted));
            } else {
                clearAnswerHold();
                logShown.accept(false, waited);
            }
        });
        if (!shown) {
            if (!expired) {
                holdRuleAnswer(focus, RETRY_TICKS);
                return false;
            }
            clearAnswerHold();
            logShown.accept(false, waited);
            return true;
        }
        pet.beat("rule_" + beat.name(), beat.event());
        return true;
    }

    /**
     * Another owned pet saw or heard the owner change a housemate's rule. This pet's own rules stay unchanged; it reacts as an
     * onlooker (envious if left forbidden, wary/sympathetic on tightening, or a silent glance if indifferent).
     */
    private void ruleWitnessed(Player owner, YukkuriEntity target, HouseRule rule, boolean loosened, int targetVersion) {
        if (!pet.isAlive() || !pet.pet().calm() || !pet.pet().owned(owner) || !target.isAlive()
                || target.pet().conscience().ruleVersion() != targetVersion || !affectedBy(rule)) return;
        var temper = pet.life().personality().temperament();
        int obedience = pet.pet().obedience(), fear = pet.life().personality().fear(owner.getUUID());
        var beats = RuleReaction.witness(loosened, policy.enabled(rule), urge(rule), obedience, fear, temper);
        String change = loosened ? "loosened" : "tightened";
        if (beats.isEmpty()) {
            pet.pet().glanceAt(target, 40);
            GameplayLog.event(pet, "rules", "rule witness rule={} change={} beat=glance face=- line=- shown=true target={}",
                    rule.key(), change, target.getUUID());
            return;
        }
        if (!PetScenes.ready(pet, "rule_witness", 200)) return;
        var beat = beats.get(0);
        LivingEntity focus = beat.toward() ? target : owner;
        int ownVersion = policy.version(); // a change of its own rules makes the remark about the housemate stale
        long since = now(), deadline = since + NEXT_PATIENCE;
        PetScenes.await(pet, since, deadline, expired -> tryBeat(
                beat, owner, focus, null,
                () -> pet.isAlive() && pet.pet().calm() && pet.pet().ownedBy(owner.getUUID())
                        && policy.version() == ownVersion && target.isAlive() && target.pet().conscience().ruleVersion() == targetVersion,
                expired, deadline, since,
                (said, spoken) -> GameplayLog.event(pet, "rules",
                        "rule witness speech beat={} event={} tick={} holdEnd={} spoken={} target={}",
                        beat.name(), said.line(), said.tick() < 0 ? "none" : said.tick(), said.holdEnd(), spoken, target.getUUID()),
                (shown, waited) -> GameplayLog.event(pet, "rules",
                        "rule witness rule={} change={} beat={} face={} line={} shown={} target={}",
                        rule.key(), change, beat.name(), beat.face(), beat.event(), shown, target.getUUID()),
                ignored -> {
                    if (beat.toward()) {
                        PetScenes.later(pet, beat.ticks() / 2, () -> { if (pet.isAlive() && owner.isAlive()) pet.getLookControl().setLookAt(owner, 30, 30); });
                    }
                }));
    }

    /**
     * Expressive restraint when this pet chooses {@link Choice#HOLD} on a tempted rule (singing, leaving yard, bullying, tub).
     * Cooldown-gated so repeated temptations never spam speech or faces.
     */
    public void showHold(HouseRule rule, double pressure, LivingEntity look) {
        if (!pet.isAlive() || !pet.pet().calm() || !PetScenes.ready(pet, "rule_hold", 160)) return;
        var owner = pet.pet().presentOwner();
        int fear = owner == null ? 0 : pet.life().personality().fear(owner.getUUID());
        var beat = RuleReaction.hold(rule, pressure, pet.pet().obedience(), fear, pet.life().personality().temperament());
        LivingEntity focus = look != null && look.isAlive() ? look : owner;
        if (focus != null) pet.getLookControl().setLookAt(focus, 30, 30);
        String line = BadgeSocial.reactionLine(pet, beat.event(), owner);
        boolean shown = pet.showWithDeferredLine(beat.action(), beat.ticks(), beat.face(), line, FaceRules.Tier.SHORT, 2,
                said -> GameplayLog.event(pet, "rules", "hold speech rule={} beat={} event={} spoken={}",
                        rule.key(), beat.name(), line, said.spoken()));
        GameplayLog.event(pet, "rules", "hold reaction rule={} beat={} face={} line={} shown={}",
                rule.key(), beat.name(), beat.face(), beat.event(), shown);
    }

    /** Temporary extra restraint for a specific rule after witnessing a housemate caught or punished for breaking it. */
    public double cautionBonus(HouseRule rule) {
        if (rule == null) return 0;
        Long until = cautionUntil.get(rule);
        if (until == null) return 0;
        long left = until - pet.level().getGameTime();
        if (left <= 0) {
            cautionUntil.remove(rule);
            return 0;
        }
        return RulesMath.cautionBonus(left);
    }

    private void addCaution(HouseRule rule, int ticks) {
        if (rule == null || ticks <= 0) return;
        long target = pet.level().getGameTime() + ticks;
        cautionUntil.merge(rule, target, Math::max);
    }

    /**
     * Same-owner pets who see or hear this pet caught or punished (shared perception layer) learn a little: small rise in
     * obedience and fear of the owner, temporary extra caution for that rule, and a stat-driven flinch/glance/line.
     */
    void witnessDiscipline(LivingEntity owner, HouseRule rule, boolean punished, boolean blow) {
        if (owner == null || !owner.isAlive() || !(pet.level() instanceof ServerLevel level)) return;
        int delay = 12;
        String eventName = punished ? (blow ? "punished_blow" : "punished_scold") : "caught";
        String cooldownKey = punished ? "rule_deter_punish" : "rule_deter_caught";
        for (var witness : Senses.witnesses(level, pet.getEyePosition(), null, Cue.RULE_CHANGE, pet)) {
            var peer = witness.body();
            if (!peer.pet().isPet() || !peer.pet().ownedBy(owner.getUUID())) continue;
            if (peer.pet().conscience().taking(owner)) continue;
            if (punished && ProtectivePuff.parentOf(pet, peer)) continue;
            if (!PetScenes.ready(peer, cooldownKey, 200)) continue;
            int obBefore = peer.pet().obedience();
            int fearBefore = peer.life().personality().fear(owner.getUUID());
            var gain = peer.pet().witnessedDiscipline(owner.getUUID(), punished, blow);
            peer.pet().conscience().addCaution(rule, gain.cautionTicks());
            GameplayLog.event(peer, "rules", "bystander learned event={} rule={} target={} via={} ob={} -> {} fear={} -> {} caution={}",
                    eventName, rule == null ? "-" : rule.key(), pet.getUUID(), witness.via(),
                    obBefore, peer.pet().obedience(), fearBefore, peer.life().personality().fear(owner.getUUID()), gain.cautionTicks());
            int wait = delay;
            delay += 10;
            PetScenes.later(peer, wait, () -> {
                if (peer.isAlive() && owner.isAlive()) peer.pet().conscience().bystanderReact(owner, pet, rule, eventName, punished, blow);
            });
        }
    }

    private void bystanderReact(LivingEntity owner, YukkuriEntity target, HouseRule rule, String eventName, boolean punished, boolean blow) {
        if (!pet.isAlive() || !pet.pet().calm() || !pet.pet().ownedBy(owner.getUUID()) || taking(owner)) {
            String reason = !pet.isAlive() ? "dead" : !pet.pet().calm() ? "not_calm"
                    : !pet.pet().ownedBy(owner.getUUID()) ? "owner_changed" : "taking";
            GameplayLog.event(pet, "rules", "bystander skipped event={} rule={} reason={} target={}",
                    eventName, rule == null ? "-" : rule.key(), reason, target.getUUID());
            return;
        }
        var beat = RuleReaction.bystander(punished, blow, pet.pet().obedience(),
                pet.life().personality().fear(owner.getUUID()), pet.life().personality().temperament());
        LivingEntity firstFocus = target.isAlive() ? target : owner;
        Player lineOwner = owner instanceof Player player ? player : null;
        long since = now(), deadline = since + NEXT_PATIENCE;
        PetScenes.await(pet, since, deadline, expired -> tryBeat(
                beat, lineOwner, firstFocus, null,
                () -> pet.isAlive() && pet.pet().calm() && pet.pet().ownedBy(owner.getUUID()) && !taking(owner),
                expired, deadline, since,
                (said, spoken) -> GameplayLog.event(pet, "rules",
                        "bystander speech event={} beat={} line={} tick={} holdEnd={} spoken={} target={}",
                        eventName, beat.name(), said.line(), said.tick() < 0 ? "none" : said.tick(), said.holdEnd(), spoken, target.getUUID()),
                (shown, waited) -> GameplayLog.event(pet, "rules",
                        "bystander reaction event={} rule={} beat={} face={} line={} shown={} target={}",
                        eventName, rule == null ? "-" : rule.key(), beat.name(), beat.face(), beat.event(), shown, target.getUUID()),
                ignored -> {
                    if (beat.toward() && firstFocus != owner) {
                        PetScenes.later(pet, beat.ticks() / 2, () -> {
                            if (pet.isAlive() && owner.isAlive()) {
                                answerFocus = owner;
                                pet.getLookControl().setLookAt(owner, 30, 30);
                            }
                        });
                    }
                }));
    }

    public Choice tempted(HouseRule rule, double pressure, double restraint) {
        return tempted(rule, pressure, restraint, false);
    }

    public Choice tempted(HouseRule rule, double pressure, double restraint, boolean permitted) {
        if (!binds(rule, permitted)) return Choice.ALLOW;
        var temper = pet.life().personality().temperament();
        double hold = RulesMath.hold(temper.patient(), pet.pet().obedience(), pressure, cautionBonus(rule));
        boolean watched = HumanSight.watching(pet);
        var choice = RulesMath.choose(pet.getRandom().nextDouble(), hold, temper.clever(), watched, restraint);
        GameplayLog.limited(pet, "rules", rule.key(), 100, "tempted rule={} pressure={} hold={} choice={} watched={}",
                rule.key(), pressure, hold * restraint, choice, watched);
        if (choice == Choice.HOLD) GameplayLog.event(pet, "rules", "held rule={}", rule.key());
        return choice;
    }

    public boolean breach(HouseRule rule) {
        if (!binds(rule)) return false;
        guilt = rule;
        at = pet.level().getGameTime();
        guiltOwner = pet.pet().owner();
        announced = false;
        secret.breach();
        catchAt = -1;
        early = null;
        earlyChild = null;
        resetCatch();
        lastOwnerPos = null; // where the owner stood for an earlier act is not a step taken during this one
        reactAfter = at;
        boolean watched = HumanSight.watching(pet);
        GameplayLog.event(pet, "rules", "breach rule={} watched={} owner={}", rule.key(), watched, guiltOwner);
        ownerPerceives(cueOf(rule));
        return true;
    }

    /** The sound a rule's breach makes, or null for one that makes none (it can only be seen). */
    private static Cue cueOf(HouseRule rule) {
        return switch (rule) {
            case NO_SINGING -> Cue.FORBIDDEN_SING;
            case NO_TUB_WHEN_HEALTHY, NO_TUB_WHEN_HURT -> Cue.FORBIDDEN_SPLASH;
            default -> null;
        };
    }

    private long now() { return pet.level().getGameTime(); }

    private void resetCatch() {
        catchEntrance = Penance.Entrance.CAUGHT;
        catchSlip = false;
        nextHumNoteAt = -1;
        pet.setSilencedOwner(-1);
    }

    /** How clearly a pet hears footsteps behind her back while absorbed in a secret act, 0-1. */
    static double stepHearingScale(HouseRule rule) {
        if (rule == null) return 1.0;
        return switch (rule) {
            case NO_SINGING -> .55;
            case NO_TUB_WHEN_HEALTHY, NO_TUB_WHEN_HURT -> .60;
            case NO_EATING_UNASKED -> .65;
            case NO_DANCING -> .70;
            case NO_BULLYING -> .75;
            case NO_LEAVING_YARD, NO_SUKKIRI, GIVE_WAY -> .90;
        };
    }

    /** True when the owner walked (neither stationary, nor sneaking, nor teleported) since the last check. */
    private boolean ownerStepping(LivingEntity owner) {
        var pos = owner.position();
        boolean sameOwner = owner.getUUID().equals(lastOwnerId);
        var prev = lastOwnerPos;
        lastOwnerId = owner.getUUID();
        lastOwnerPos = pos;
        if (!sameOwner || prev == null || owner.isShiftKeyDown()) return false;
        double dx = pos.x - prev.x, dz = pos.z - prev.z;
        double moveSq = dx * dx + dz * dz;
        return moveSq > 1e-4 && moveSq < 9.0;
    }

    /** True when the real forbidden song (audio, voice, bubble, singer note) must be held back from {@code player} behind a wall. */
    public boolean hidesSongFrom(Player player) {
        // The same line-of-sight test the client runs (EcologyAudio.songHidden), so a player never gets both songs or neither.
        return player != null && pet.silencedOwnerId() == player.getId() && !player.hasLineOfSight(pet);
    }

    /**
     * The owner's own senses on a secret act under way. Only what the pet actually saw or heard counts as a catch: she notices
     * an owner inside her sight (a sneaking owner behind her back avoids the close blind-spot sense) or footsteps close behind
     * when not sneaking. What the owner sees or hears behind the pet's back is only the owner's evidence; the pet carries on.
     */
    private void ownerPerceives(Cue cue) {
        var owner = pet.pet().presentOwner();
        if (owner == null || secret.state(now()) != GuiltState.SECRET) {
            pet.setSilencedOwner(-1);
            return;
        }
        boolean stepping = ownerStepping(owner);
        boolean seen = HumanSight.sees(owner, pet);
        // Behind a wall the real song is never the owner's to hear: the muffled hum within earshot, nothing beyond it. In a clear
        // line, facing away or not, the song sounds as it is.
        boolean walled = !seen && cue == Cue.FORBIDDEN_SING && owner instanceof ServerPlayer && !owner.hasLineOfSight(pet);
        pet.setSilencedOwner(walled ? owner.getId() : -1);
        if (seen) {
            if (Senses.seesInCone(pet, owner)) caught("sight");
            else if (stepping && Senses.hears(pet, Senses.soundPoint(owner), null, Cue.OWNER_STEP, stepHearingScale(guilt))) caught("heard_steps");
            else noted(OwnerEvidence.SAW_SECRET_ACT, owner);
        } else if (cue != null && Senses.perceives(owner, pet, cue) != null) {
            noted(OwnerEvidence.HEARD_ACT, owner);
            if (walled) emitMuffledHum((ServerPlayer) owner);
        }
    }

    /**
     * Single place where an owner hears a forbidden song through a wall: a low muffled hum with its vanilla subtitle (Option A)
     * and, now and then, a faint translucent note on the owner's own side of the wall toward the sound (Option B).
     */
    private void emitMuffledHum(ServerPlayer listener) {
        long t = now();
        if (t - lastHumAt >= 40) {
            lastHumAt = t;
            listener.connection.send(new ClientboundSoundPacket(
                    BuiltInRegistries.SOUND_EVENT.wrapAsHolder(ModSounds.event("ecology.song.muffled")),
                    SoundSource.NEUTRAL, pet.getX(), pet.getY(), pet.getZ(), .22f, .82f, pet.getRandom().nextLong()));
            GameplayLog.event(pet, "rules", "muffled hum heard rule={} owner={} through_wall=true", guilt.key(), listener.getUUID());
        }
        if (t >= nextHumNoteAt && listener.level() instanceof ServerLevel serverLevel) {
            Vec3 eye = listener.getEyePosition();
            var hit = serverLevel.clip(new ClipContext(eye, pet.getEyePosition(), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, listener));
            if (hit.getType() == HitResult.Type.BLOCK) {
                Vec3 toWall = hit.getLocation().subtract(eye);
                Vec3 pos = hit.getLocation().subtract(toWall.normalize().scale(Math.min(0.35, toWall.length() * 0.4)));
                serverLevel.sendParticles(listener, ModParticles.MUFFLED_NOTE.get(), false, pos.x, pos.y, pos.z, 1, .05, .03, .05, 0);
                nextHumNoteAt = t + 28 + pet.getRandom().nextInt(33);
                GameplayLog.event(pet, "rules", "muffled note sent rule={} owner={} through_wall=true", guilt.key(), listener.getUUID());
            }
        }
    }

    /** The line above the owner's hotbar, once a breach: whom they found out and which rule it broke. */
    private void announce(String how) {
        if (announced || !policy.enabled(guilt) || !(pet.pet().presentOwner() instanceof Player owner)) return;
        announced = true;
        owner.displayClientMessage(Component.translatable("rules.mcyukkuri." + how, pet.getDisplayName(),
                Component.translatable("rules.mcyukkuri." + guilt.key())), true);
        GameplayLog.event(pet, "rules", "owner told how={} rule={} owner={}", how, guilt.key(), owner.getUUID());
    }

    private void noted(OwnerEvidence found, LivingEntity owner) {
        if (secret.perceived(found, now()))
            GameplayLog.event(pet, "rules", "owner evidence kind={} rule={} owner={}", found, guilt.key(), owner.getUUID());
        if (found == OwnerEvidence.SAW_SECRET_ACT) announce("broken");
    }

    /**
     * The owner's blow, scold or probing question reaches a pet still at its secret act, or one that already denied: it perceives that
     * it is found out (the act stopped, or the denial broken by the owner's hand) and that is the catch.
     */
    private boolean atSecretAct(LivingEntity actor) {
        if (guilt == null || !pet.pet().ownedBy(actor.getUUID()) || !pet.pet().ownedBy(guiltOwner)) return false;
        var state = secret.state(now());
        return state == GuiltState.SUSPECTED || state == GuiltState.SECRET && now() - at <= ACTIVE_BREACH;
    }

    /** Whether the owner's scold would land on a pet at its secret act (it is then not too busy to answer: the scold is the catch). */
    public boolean secretActBy(LivingEntity actor) { return atSecretAct(actor); }

    /** The owner's voice or hand on the pet while it is at its secret act is the catch; true when it was. */
    public boolean interrupted(LivingEntity actor, String how) {
        if (!atSecretAct(actor)) return false;
        GameplayLog.event(pet, "rules", "secret act interrupted by={} rule={} age={}", how, guilt.key(), now() - at);
        caught(how);
        return true;
    }

    public OptionalLong breachAge(UUID owner) {
        return guilt != null && owner.equals(guiltOwner) ? OptionalLong.of(pet.level().getGameTime() - at) : OptionalLong.empty();
    }

    /**
     * Every few ticks while a secret act is fresh (the song, the meal, the soak, the scuffle: any breach), the owner's own senses on it
     * again: an owner who comes into mutual sight, or into earshot, mid-act is the catch or the evidence, as at the breach itself.
     */
    public void tickAct() {
        expireCatch();
        departure.perceive();
        if (guilt != null && pet.pet().ownedBy(guiltOwner) && now() - at <= ACTIVE_BREACH && secret.state(now()) == GuiltState.SECRET
                && (guilt != HouseRule.NO_SINGING || pet.dailyLife().active())) {
            ownerPerceives(cueOf(guilt));
        } else if (pet.silencedOwnerId() != -1) {
            pet.setSilencedOwner(-1);
        }
    }

    void witnessedYard(long crossing) {
        if (guilt == HouseRule.NO_LEAVING_YARD && at == crossing && pet.pet().ownedBy(guiltOwner)) ownerPerceives(null);
    }

    boolean undiscovered() {
        return guilt != null && secret.state(now()) == GuiltState.SECRET && pet.pet().ownedBy(guiltOwner) && now() - at < DAY;
    }

    /** When the matter now open was committed: every new breach is a new matter, whatever the verdict on the last one was. */
    public long matterAt() { return at; }

    /** The owner questioned this pet and it denied: the matter stays open for the owner to press or let go. */
    public boolean suspected(LivingEntity owner) {
        return guilt != null && pet.pet().ownedBy(owner.getUUID()) && pet.pet().ownedBy(guiltOwner) && secret.state(now()) == GuiltState.SUSPECTED;
    }

    /** The owner the pet itself sees close by while its secret is still open: the pet's own view admits it, never the owner's sight of the pet. */
    LivingEntity encounter() {
        if (!undiscovered() || pet.level().getGameTime() < reactAfter || !pet.pet().canWelcomeOwner()) return null;
        var owner = pet.pet().presentOwner();
        return owner != null && pet.distanceToSqr(owner) <= 36 && HumanSight.watching(pet) ? owner : null;
    }

    void reacted() {
        reactAfter = pet.level().getGameTime() + 1200;
        GameplayLog.event(pet, "rules", "arc cooldown ticks=1200 until={}", reactAfter);
    }

    boolean responseDue() { return pet.level().getGameTime() >= reactAfter; }

    /**
     * One tick of the guilt a parent carries for a secret brood whose young are born. It rises every tick while that
     * confession is pending, scaled by the pet's attachment, obedience and intelligence (each the shared 0-1 ramp; a
     * parent short on any of them feels little pull and may dither long past the others or never come to terms with it).
     */
    void tickGuilt(YukkuriEntity pet, boolean pending) {
        if (!pending || !pet.pet().isPet()) {
            guiltPressure = 0;
            return;
        }
        if (guiltPressure >= 1f) return;
        var temper = pet.life().personality().temperament();
        double push = temper.attached() * Temperament.ramp(pet.pet().obedience(), 20, 80) * temper.clever();
        guiltPressure = Math.min(1f, guiltPressure + (float) (push * push / GUILT_TICKS));
        if (guiltPressure >= 1f)
            GameplayLog.event(pet, "rules", "arc guilt full push={} attachment={} obedience={} intelligence={}",
                    Math.round(push * 100) / 100.0, temper.attachment(), pet.pet().obedience(), temper.intelligence());
    }

    boolean guiltDue() { return guiltPressure >= 1f; }
    float guiltPressure() { return guiltPressure; }

    /** A secret-brood confession has risen high enough to take the body away from ordinary wants (see ConscienceGoal). */
    public boolean confessionUrgent() { return guiltPressure >= 1f; }

    /** A secret brood still to be confessed weighs on it, from the first tick: no time to show off a badge. */
    public boolean confessionPending() { return guiltPressure > 0; }

    /** An open secret-brood response is ready for ConscienceGoal to start now: ordinary social/daily routines yield. */
    public boolean broodResponseUrgent() {
        return confessionUrgent() || ConscienceGoal.broodResponseReady(pet);
    }

    boolean mayApproach(BadgeConduct.Case brood) {
        return pet.level().getGameTime() >= approachReady.getOrDefault(brood, 0L);
    }
    void approachEnded(BadgeConduct.Case brood) {
        approachReady.put(brood, pet.level().getGameTime() + APPROACH_COOLDOWN);
    }
    void retainApproaches(List<BadgeConduct.Case> open) { approachReady.keySet().retainAll(open); }

    boolean confesses() { return pet.pet().obedience() >= 60 && pet.life().personality().temperament().is(Gate.CLEVER); }

    public void react() {
        var owner = encounter();
        if (owner == null || confesses()) return;
        reacted();
        // The pet does not know it is found out: it shies and mutters to itself, and whatever the owner sees or hears of that is only evidence.
        if (HumanSight.sees(owner, pet)) noted(OwnerEvidence.SAW_AFTERMATH, owner);
        String line = BadgeSocial.reactionLine(pet, "rule_guilty_shy", owner);
        boolean shown;
        if (pet.pet().obedience() < 40 && pet.life().personality().temperament().is(Gate.BOLD)) {
            var away = pet.position().scale(2).subtract(owner.position());
            pet.getLookControl().setLookAt(away.x, pet.getEyeY(), away.z);
            shown = pet.showReaction(YukkuriAction.TURN, "down_angry", "", 50, FaceRules.Tier.ofTicks(50));
        } else {
            pet.getLookControl().setLookAt(owner, 30, 30);
            shown = pet.showReaction(YukkuriAction.TREMBLE, "afraid", "", 50, FaceRules.Tier.ofTicks(50));
        }
        if (shown) {
            if (pet.subspecies().congenital() == io.github.longshou.mcyukkuri.subspecies.SubspeciesLife.Congenital.NORMAL)
                pet.speakCueThen(line, null, () -> {
                    if (owner.isAlive() && Senses.perceives(owner, pet, Cue.GUILTY_MUTTER) != null) noted(OwnerEvidence.HEARD_MUTTER, owner);
                });
            else pet.speakCue(line, null);
        }
    }

    public Component memory(Player reader) {
        if (!pet.pet().owned(reader) || !pet.pet().isPet()) return Component.empty();
        var line = Component.literal("\n").append(Component.translatable(told() ? "rules.mcyukkuri.told" : "rules.mcyukkuri.untold"));
        if (told()) for (var rule : HouseRule.values()) {
            if (policy.enabled(rule)) line.append(" · ").append(Component.translatable("rules.mcyukkuri." + rule.key()));
        }
        if (secret.state(now()) == GuiltState.EXPOSED && pet.pet().ownedBy(guiltOwner)) line.append("\n").append(Component.translatable("rules.mcyukkuri.memory",
                at / 24000 + 1, Component.translatable("rules.mcyukkuri." + guilt.key())));
        return line;
    }

    /**
     * The one entry of every house rule: the owner saw or heard the breach, or the pet owned up to it. A catch queues the penance
     * (the goal runs it as soon as the pet is free); a confession is the goal's own walk and starts its penance on arrival.
     */
    void caught(String evidence) { caught(evidence, true); }

    /** {@code learns} false: the lesson comes from the brood's verdict (see {@link #broodDiscovered}), which is decided by this very catch. */
    private void caught(String evidence, boolean learns) {
        // A pet that denied when asked and is caught anyway has lied: the performance and the lesson are harder.
        boolean denied = secret.state(now()) == GuiltState.SUSPECTED;
        if (denied && catchEntrance == Penance.Entrance.CAUGHT) catchEntrance = Penance.Entrance.CAUGHT_LIE;
        secret.expose();
        announce(evidence.equals("confession") || catchEntrance == Penance.Entrance.ACCUSED ? "owned_up" : "broken");
        pet.setSilencedOwner(-1);
        nextHumNoteAt = -1;
        replySeq++;
        clearAnswerHold();
        if (learns) {
            if (denied) pet.pet().exposedLie(guiltOwner); else pet.pet().caught(guiltOwner);
        }
        pet.pet().waiveWelcome();
        if (!evidence.equals("confession")) {
            catchAt = now();
            early = null;
            earlyChild = null;
            GameplayLog.event(pet, "rules", "caught rule={} evidence={} owner={} entrance={}", guilt.key(), evidence, guiltOwner, catchEntrance);
            // Stop forbidden singing or dancing on tick 0 so the pet never keeps performing after gasping (logged after caught).
            if (guilt == HouseRule.NO_SINGING || guilt == HouseRule.NO_DANCING) pet.dailyLife().stop();
            // The face is the pet's from this very tick (the song's or the chewing's face is cut); the goal takes over once the pet is free.
            Performances.play(pet, "fear.caught_rule", Facts.of(""));
            witnessDiscipline(guiltyOwner(), guilt, denied, false);
            pet.drive().urgent();
        } else {
            GameplayLog.event(pet, "rules", "caught rule={} evidence={} owner={} entrance={}", guilt.key(), evidence, guiltOwner, catchEntrance);
        }
    }

    /** The performance a pending catch opens with, by how the pet was found out; its staging is spent with it. */
    Penance openPenance(LivingEntity owner) {
        return switch (catchEntrance) {
            case ACCUSED -> Penance.accused(pet, owner, guilt.key(), guilt, catchSlip);
            case CAUGHT_LIE -> Penance.caughtLie(pet, owner, guilt.key(), guilt);
            default -> guilt != HouseRule.NO_SUKKIRI && Penance.naiveJustifies(pet, owner)
                    ? Penance.boast(pet, owner, null, guilt.key(), guilt, () -> {})
                    : Penance.caught(pet, owner, guilt.key(), guilt);
        };
    }

    // ---- the owner's questions ----------------------------------------------------------------------

    /** One answer of the pet that is not a penance: its clip, face, the line event and how long it holds. */
    private record Reply(String name, YukkuriAction clip, String face, String event, int ticks) {}

    /** {@code threatens}: a very low-quality pet ({@link io.github.longshou.mcyukkuri.pet.PetLife#lowQuality}) denies with a threat puff at its
     *  owner; any other pet denies with a sulky twist (M1: a puff is a threat, at an owner only from the lowest). */
    private static Reply replyOf(Interrogation.Outcome outcome, boolean threatens) {
        return switch (outcome) {
            case INNOCENT_PROUD -> new Reply("proud", YukkuriAction.PROUD, "smug", "ask_good_proud", 60);
            case INNOCENT_CONFUSED -> new Reply("confused", YukkuriAction.THINK, "confused_small", "question_confused", 60);
            case INNOCENT_SAD -> new Reply("wronged", YukkuriAction.DROOP, "cry", "question_wronged", 80);
            case INNOCENT_SCARED -> new Reply("scared", YukkuriAction.TREMBLE, "teary_frown", "question_scared", 60);
            case SWEAT -> new Reply("sweat", YukkuriAction.SHY, "fawn_stiff", "ask_good_sweat", 60);
            case BLUFF -> new Reply("bluff", YukkuriAction.PROUD, "smug", "ask_good_bluff", 60);
            // Step one of a guilty pet: the nervy one stammers that all is well, the bold clever one changes the subject.
            case STAMMER -> new Reply("stammer", YukkuriAction.TREMBLE, "teary_frown", "ask_stammer", 60);
            case DEFLECT -> new Reply("deflect", YukkuriAction.TURN, "feigned_innocence", "ask_deflect", 60);
            case DENY -> threatens ? new Reply("deny", YukkuriAction.PUFF, "puff", "question_deny_puff", 60)
                    : new Reply("deny", YukkuriAction.SULK, "annoyed", "question_deny", 60);
            case LIE -> new Reply("excuse", YukkuriAction.TURN, "fawn_aside", "question_lie", 60);
            default -> throw new IllegalArgumentException(outcome.name());
        };
    }

    private Interrogation.Subject subject(LivingEntity owner) {
        var personality = pet.life().personality();
        return new Interrogation.Subject(pet.pet().obedience(), personality.attachment(), personality.boldness(), personality.intelligence(),
                personality.selfControl(), SocialDisposition.ownerDread(pet, owner.getUUID()));
    }

    /**
     * The owner asks. A question that finds the pet at its secret act stops it (the catch); otherwise the pet answers by its own
     * numbers, what it knows of its own record and what the owner really holds ({@link Interrogation}). Returns false when the plain
     * answer of the question must follow, true when the pet has answered already.
     */
    public boolean questioned(Player owner, Interrogation.Kind kind) {
        askedAt = now();
        // The press after a denial is the question itself; only a fresh secret act is cut short by it.
        if (kind != Interrogation.Kind.ASK && !suspected(owner) && interrupted(owner, "question")) return true;
        // A parent hiding its young is guilty at every step of the ladder, not only at the stern question.
        var hidden = guilt == null || guilt == HouseRule.NO_SUKKIRI ? pet.pet().discovery().hidden(pet, owner) : null;
        if (hidden != null && guilt == null) {
            // A parent hiding its young has a secret even when no rule recorded one.
            guilt = HouseRule.NO_SUKKIRI;
            guiltOwner = owner.getUUID();
            at = now() - ACTIVE_BREACH - 1;
            announced = false;
            secret.breach();
        }
        var state = guilt != null && pet.pet().ownedBy(guiltOwner) ? secret.state(now()) : GuiltState.NONE;
        if (state == GuiltState.EXPOSED && now() - at >= DAY) state = GuiltState.NONE;
        boolean evidence = secret.hasEvidence() || hidden != null && hidden.evidence();
        // The tension is the pet's own unease: the steps before this one left it there (and calm life lets it drain).
        double tension = Interrogation.tension(pet.mind().unease());
        boolean guilty = state == GuiltState.SECRET || state == GuiltState.SUSPECTED;
        var standing = new Interrogation.Standing(state, secret.lied(), evidence, tension);
        var subject = subject(owner);
        var outcome = Interrogation.decide(kind, subject, standing, pet.getRandom().nextDouble());
        // A parent whose young the owner has seen with it cannot keep a denial standing.
        if (hidden != null && hidden.evidence() && (outcome == Interrogation.Outcome.DENY || outcome == Interrogation.Outcome.LIE))
            outcome = Interrogation.Outcome.EXPOSED_LIE;
        // Every step leaves its weight on the pet for the next one (a how-are-you costs a pet with nothing to hide nothing), damped by recent questioning.
        float gain = Interrogation.gain(kind, guilty);
        float felt = 0;
        if (gain > 0) {
            var channel = kind == Interrogation.Kind.QUESTION ? Sweetness.Channel.HUMILIATION : Sweetness.Channel.DREAD;
            felt = pet.mind().impulse(channel, gain * Interrogation.sensitivity(subject), owner.getUUID(), "question", null, Interrogation.QUESTION_TAU, 100).felt();
        }
        GameplayLog.event(pet, "rules", "questioned kind={} state={} evidence={} tension={} outcome={} owner={}",
                kind, state, evidence, Math.round(tension * 100) / 100.0, outcome, owner.getUUID());
        GameplayLog.event(pet, "interrogation", "step={} kind={} guilty={} tension={} gain={} outcome={} felt={} stats={}",
                kind.ordinal() + 1, kind, guilty, Math.round(tension * 100) / 100.0, gain, outcome, Math.round(felt * 100) / 100.0, subject);
        switch (outcome) {
            case PLAIN -> { return false; }
            case SLIP_UP -> {
                noted(OwnerEvidence.HEARD_MUTTER, owner);
                accuse(owner, Penance.Entrance.ACCUSED, true, hidden, "confession");
            }
            case CONFESS_UNDER_PRESSURE -> accuse(owner, Penance.Entrance.ACCUSED, false, hidden, "confession");
            case EXPOSED_LIE -> accuse(owner, Penance.Entrance.CAUGHT_LIE, false, hidden, hidden != null && hidden.heardCall() ? "lie_exposed" : "babies");
            case DENY, LIE -> {
                secret.suspect(outcome == Interrogation.Outcome.LIE, now());
                answer(owner, outcome);
            }
            default -> answer(owner, outcome);
        }
        return true;
    }

    /** The pet owns up (or its mouth runs away with it) in front of the owner: found out by its own words, performed as a penance. */
    private void accuse(Player owner, Penance.Entrance entrance, boolean slip, Discovery.Hidden hidden, String cause) {
        catchEntrance = entrance;
        catchSlip = slip;
        caught(entrance == Penance.Entrance.CAUGHT_LIE ? "lie_broken" : slip ? "question_slip" : "question_confess", hidden == null);
        // A hiding parent's brood is decided by what it said or what the owner saw of it, at this moment: not when the penance ends.
        if (hidden != null) pet.pet().discovery().exposed(pet, owner, hidden.entry(), cause);
    }

    /** A guilty or innocent pet's visible answer to a question that does not decide the matter. */
    private void answer(Player owner, Interrogation.Outcome outcome) {
        reply(owner, replyOf(outcome, !pet.getVariant().isPredator() && pet.pet().lowQuality()), ++replySeq);
    }

    /**
     * Shows the answer. A face or clip the pet is still holding (a greeting, a feeling) is not cut short for it: the answer waits for it
     * (bounded by {@link #ANSWER_PATIENCE}, the click's acknowledgement covers the wait), and a newer question or a catch makes a waiting answer stale.
     */
    private void reply(Player owner, Reply reply, int seq) {
        long since = now();
        PetScenes.await(pet, since, since + ANSWER_PATIENCE, expired -> tryReply(owner, reply, seq, since, expired));
    }

    private boolean tryReply(Player owner, Reply reply, int seq, long since, boolean expired) {
        if (!pet.isAlive() || seq != replySeq || !pet.pet().ownedBy(owner.getUUID())) return true;
        long waited = now() - since;
        pet.ownerAction(); // the answer to the owner's question or stroke: its line is not dropped for the speech gaps
        holdRuleAnswer(owner, reply.ticks() + 20);
        pet.getLookControl().setLookAt(owner, 30, 30);
        String line = BadgeSocial.reactionLine(pet, reply.event(), owner);
        var tier = reply.ticks() >= 160 ? FaceRules.Tier.LONG : FaceRules.Tier.MEDIUM;
        boolean shown = pet.showWithDeferredLine(reply.clip(), reply.ticks(), reply.face(), line, tier, 2,
                said -> GameplayLog.event(pet, "rules", "question speech beat={} event={} tick={} holdEnd={} spoken={}",
                        reply.name(), line, said.tick() < 0 ? "none" : said.tick(), said.holdEnd(), said.spoken()));
        if (!shown && !expired) return false;
        GameplayLog.event(pet, "interrogation", "answer latency={} beat={} shown={}", now() - askedAt, reply.name(), shown);
        if (shown) pet.beat("question_" + reply.name(), reply.event());
        GameplayLog.event(pet, "rules", "question answer beat={} face={} line={} shown={} waited={} owner={}",
                reply.name(), reply.face(), reply.event(), shown, waited, owner.getUUID());
        return true;
    }

    /**
     * The owner drops a denied matter with a stroke: a clinging, obedient pet is struck by the trust and owns up after the hand lets
     * go; a selfish, bold one is quietly relieved. False when no matter was open.
     */
    public boolean letGo(Player owner) {
        if (!suspected(owner)) return false;
        askedAt = now();
        secret.letGo(now());
        var outcome = Interrogation.mercy(subject(owner), pet.getRandom().nextDouble());
        GameplayLog.event(pet, "rules", "let go mercy={} rule={} owner={}", outcome, guilt.key(), owner.getUUID());
        if (outcome == Interrogation.Mercy.GUILT_CONFESS) {
            PetScenes.later(pet, 42, () -> {
                if (pet.isAlive() && undiscovered() && pet.pet().ownedBy(owner.getUUID())) accuse(owner, Penance.Entrance.ACCUSED, false, null, "confession");
            });
        } else reply(owner, new Reply("relief", YukkuriAction.SWAY, "closed_smile", "question_relief", 60), ++replySeq);
        return true;
    }

    /** A catch waiting for the pet to be free to freeze (it does not wait out a long meal). */
    public boolean catchPending() {
        return catchAt >= 0 && pet.level().getGameTime() - catchAt < CATCH_PATIENCE && pet.pet().ownedBy(guiltOwner);
    }

    /**
     * A catch that was never answered (the pet stayed busy or the owner changed) is dropped, not replayed late: the pet shows
     * its ordinary life again once the held startle face runs out, and the memory page keeps "caught". Logs why, once.
     */
    void expireCatch() {
        if (catchAt < 0 || catchPending()) return;
        boolean owned = pet.pet().ownedBy(guiltOwner);
        GameplayLog.event(pet, "rules", "catch expired reason={} waited={} rule={}", owned ? "patience" : "owner_changed",
                pet.level().getGameTime() - catchAt, guilt.key());
        catchAt = -1;
        early = null;
        earlyChild = null;
        resetCatch();
        pet.cancelReaction();
    }

    LivingEntity guiltyOwner() { return pet.pet().presentOwner(); }

    String guiltRule() { return guilt.key(); }

    HouseRule guiltRuleEnum() { return guilt; }

    void startedPenance(Penance running) {
        clearAllHolds("penance");
        catchAt = -1;
        resetCatch();
        penance = running;
        awaitingAnswer = null;
        // An owner who answered before the penance opened (it was still chewing, or standing before them waiting for its turn to speak)
        // is answered once it has.
        if (early != null) {
            if (earlyChild != null) running.judgedViaChild(earlyChild, early, earlyBlow);
            else if (earlyBadge) running.stripped();
            else running.judged(early, earlyBlow);
        }
        early = null;
        earlyChild = null;
    }

    /** The pet has reached the owner and stands before them waiting for its opening line (see ConscienceGoal). */
    void awaitAnswer(LivingEntity owner) { awaitingAnswer = owner; }
    void endAwait() {
        awaitingAnswer = null;
        if (penance == null) {
            early = null;
            earlyChild = null;
        }
    }

    void endedPenance() {
        if (penance != null) pet.pet().waiveWelcome();
        penance = null;
        awaitingAnswer = null;
    }

    /** The performance under way (also while the goal waits for the owner's hand to let go), or null. */
    Penance running() { return penance; }
    public boolean inPenance() { return penance != null; }

    /**
     * The owner's stroke, scold or blow reaches a pet that is paying penance (or about to): true when the performance took it as its
     * verdict, so the generic reaction (the stranger-wariness retreat, the pleased rub face) stays silent.
     */
    public boolean judged(LivingEntity actor, Penance.Verdict verdict, boolean blow) {
        if (!taking(actor)) return false;
        if (penance != null) return penance.judged(verdict, blow);
        if (early == null) {
            early = verdict;
            earlyBlow = blow;
            earlyBadge = false;
            earlyChild = null;
        }
        return true;
    }

    /** The owner takes the badge from a pet that is paying penance to them (or about to): true when that is their answer to the breach. */
    public boolean badgeTaken(LivingEntity actor) {
        if (!taking(actor)) return false;
        if (penance != null) penance.stripped();
        else if (early == null) {
            early = Penance.Verdict.PUNISHED;
            earlyBlow = false;
            earlyBadge = true;
            earlyChild = null;
        }
        return true;
    }

    /** Punished for it, the pet keeps this rule better for a day, for two when it cost the badge. */
    void minds(HouseRule rule, boolean badge) { addCaution(rule, (badge ? 2 : 1) * RulesMath.CAUTION_WINDOW); }
    void unminds(HouseRule rule) { cautionUntil.remove(rule); }

    /**
     * The owner's stroke, scold or blow on this young reaches each parent that is paying penance to that owner and sees or
     * hears it (its face may be on the floor in a bow): the child's treatment is the parent's verdict. Once per act, at the one place each act passes (the care
     * actions, the scold, and {@link PunishmentReaction#recordHuman} for every strike); outside a penance the parent is only a witness.
     */
    public void treatedBy(LivingEntity actor, Penance.Verdict verdict, boolean blow) {
        if (!pet.isAlive() || pet.body().dying()) return;
        for (var parent : pet.level().getEntitiesOfClass(YukkuriEntity.class, pet.getBoundingBox().inflate(PARENT_RANGE),
                e -> e != pet && e.pet().conscience().payingTo(actor) && ProtectivePuff.parentOf(pet, e)
                        && Senses.perceives(e, pet.getEyePosition(), null, verdict == Penance.Verdict.PUNISHED ? Cue.BLOW : Cue.OWNER_ATTENDS) != null))
            parent.pet().conscience().judgedViaChild(pet, verdict, blow);
    }

    private void judgedViaChild(YukkuriEntity young, Penance.Verdict verdict, boolean blow) {
        if (penance != null && !penance.finished()) {
            boolean taken = penance.judgedViaChild(young, verdict, blow);
            GameplayLog.event(pet, "rules", "penance child treated child={} verdict={} blow={} taken={}", young.getUUID(), verdict, blow, taken);
            return;
        }
        if (awaitingAnswer == null || early != null) return;
        early = verdict;
        earlyBlow = blow;
        earlyChild = young;
        GameplayLog.event(pet, "rules", "penance child treated child={} verdict={} blow={} taken=true", young.getUUID(), verdict, blow);
    }

    /** A penance to this owner is running or about to open (the pet stands before the owner waiting to speak). */
    public boolean payingTo(LivingEntity actor) {
        return pet.pet().ownedBy(actor.getUUID()) && (penance != null && !penance.finished() || awaitingAnswer != null);
    }

    /**
     * The one gate of the owner's scold and blow: the owner's hand on a pet that is caught or paying penance is its punishment,
     * so the generic answers (the stranger retreat, the flight or angry puff of a struck pet) stay silent.
     */
    public boolean taking(LivingEntity actor) {
        return pet.pet().ownedBy(actor.getUUID()) && (penance != null && !penance.finished() || catchPending() || awaitingAnswer != null);
    }

    /**
     * Danger that ends a short duty. Between the owner's answer and the end of a penance the owner's own hand (the stroke's
     * contact, a scold's flinch, a blow's panic and hurt) is no emergency: only the world's hazards count.
     */
    public boolean endangered() {
        if (penance != null && penance.ownerHand()) return BehaviorContinuity.hazard(pet, pet.pet().owner());
        return BehaviorContinuity.emergency(pet) || pet.hurtTime > 0;
    }

    public void broodDiscovered(UUID owner) {
        if (guilt == HouseRule.NO_SUKKIRI && owner.equals(guiltOwner)) secret.expose();
        pet.pet().caught(owner);
    }

    public void forgetOwner() {
        departure.forgetOwner();
        policy.reset();
        cautionUntil.clear();
        clearAllHolds("owner_changed");
        guilt = null;
        guiltOwner = null;
        secret.clear();
        guiltPressure = 0;
        approachReady.clear();
        catchAt = -1;
        early = null;
        earlyChild = null;
        awaitingAnswer = null;
        lastOwnerId = null;
        lastOwnerPos = null;
        resetCatch();
    }

    public CompoundTag save() {
        var tag = new CompoundTag();
        departure.save(tag);
        tag.putBoolean("HasRules", true);
        tag.putInt("RulesMask", policy.mask());
        tag.putInt("RuleVersion", policy.version());
        if (policy.owner() != null) tag.putUUID("RulesOwner", policy.owner());
        var instruction = policy.instruction();
        if (instruction.owner() != null) {
            tag.putUUID("ToldOwner", instruction.owner());
            tag.putInt("Version", instruction.version());
        }
        if (!cautionUntil.isEmpty()) {
            long now = pet.level().getGameTime();
            var caution = new CompoundTag();
            for (var entry : cautionUntil.entrySet()) {
                if (entry.getValue() > now) caution.putLong(entry.getKey().key(), entry.getValue());
            }
            if (!caution.isEmpty()) tag.put("RuleCaution", caution);
        }
        if (guilt != null) {
            tag.putString("Rule", guilt.key());
            tag.putUUID("Owner", guiltOwner);
            tag.putLong("At", at);
            tag.putString("Guilt", secret.saved().name());
            tag.putInt("Evidence", secret.mask());
            tag.putLong("ReactAfter", reactAfter);
        }
        return tag;
    }

    public void load(CompoundTag tag) {
        forgetOwner();
        departure.load(tag);
        var instruction = tag.hasUUID("ToldOwner")
                ? new HouseRule.Instruction(tag.getUUID("ToldOwner"), tag.getInt("Version"))
                : new HouseRule.Instruction(null, 0);
        policy.restore(tag.hasUUID("RulesOwner") ? tag.getUUID("RulesOwner") : null,
                tag.getInt("RuleVersion"), tag.getInt("RulesMask"), tag.getBoolean("HasRules"), instruction);
        if (tag.contains("RuleCaution")) {
            var caution = tag.getCompound("RuleCaution");
            for (var rule : HouseRule.values()) {
                if (caution.contains(rule.key())) cautionUntil.put(rule, caution.getLong(rule.key()));
            }
        }
        if (tag.hasUUID("Owner")) {
            for (var rule : HouseRule.values()) if (rule.key().equals(tag.getString("Rule"))) guilt = rule;
            guiltOwner = tag.getUUID("Owner");
            at = tag.getLong("At");
            secret.restore(GuiltState.valueOf(tag.getString("Guilt")), tag.getInt("Evidence"));
            reactAfter = tag.getLong("ReactAfter");
        }
    }
}
