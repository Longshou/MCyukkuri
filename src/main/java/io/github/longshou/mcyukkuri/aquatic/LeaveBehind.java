package io.github.longshou.mcyukkuri.aquatic;

import io.github.longshou.mcyukkuri.dialogue.ReactionSpeech;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.family.DrivenOut;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Intent;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Method;
import io.github.longshou.mcyukkuri.intent.Step;
import io.github.longshou.mcyukkuri.life.SpeciesLife;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.mind.Ousting;
import io.github.longshou.mcyukkuri.motor.action.Face;
import io.github.longshou.mcyukkuri.motor.action.Push;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.social.Departure;
import io.github.longshou.mcyukkuri.social.SeveranceReaction;
import io.github.longshou.mcyukkuri.social.SeveranceReaction.ParentStepInAnswer;
import io.github.longshou.mcyukkuri.social.SeveranceCues;
import io.github.longshou.mcyukkuri.social.SeveranceVerdict;
import io.github.longshou.mcyukkuri.social.SeveranceVerdict.Verdict;
import io.github.longshou.mcyukkuri.social.Temperament;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/**
 * The parent's choice after her hull went over from its load: the child {@link AquaticLife#overloadCapsized} picked is dealt with
 * in view. Once she stands on support (ashore, or on her righted hull) with the child in sight she turns to it and holds the look:
 * a keeper smiles through tears and stays ({@code keep_child}); a tearful driver says her sorry ({@code drive_child_tearful}) once
 * the child stands ashore; a cold one flicks her face away and says the hat cannot carry it at once, the water deciding the child's fate.
 * At the end of her words she gives the order and the child owns its departure ({@link DrivenOut}: it answers by its own
 * temperament, walks away, and the tie is cut only when it is truly gone). She watches it go ({@link Watch}) and turns away a pleader who
 * steps up to her: the cold one shoves it off, the tearful one turns her back.
 * The same look and one short line by her temperament (wait here, or stay), with no cut, is played for the young her full hull leaves on the bank as she sets out ({@link #leftAshore}); the child answers by its own temperament and is told to wait where it stands. A verdict not played out within {@link #MEMO} ticks (not counted while she saves her young, {@link #keep})
 * (child or parent out of reach, an incident stepping in) is dropped without a cut and the next capsize draws a new one.
 */
final class LeaveBehind implements Intent {
    /** The beat a keeper's or a tearful parent's look lasts; a cold one's (ticks); how far past it the intent may run. */
    private static final int WARM_BEAT = 80, COLD_BEAT = 50, GRACE = 40;
    /** How long she holds the look after the left-ashore child answered (ticks): its answer is seen first. */
    private static final int HEAR_WARM = 60;
    /** Speech priority of her verdict words: above the rescue chatter still running as she turns. */
    private static final int SAY_PRIORITY = 4;
    /** How long a drawn verdict waits to be played out (ticks); how many interrupted beats it survives; how far the child may be (blocks). */
    private static final int MEMO = 3600, TRIES = 2, SIGHT = 16;
    /** How long she watches a child go (ticks: the plea, in which a pleader may take up to a minute to reach her, and the early walk); how far she shoves a pleader off (blocks). */
    private static final int WATCH = 2400, SHOVE = 3, PLEA_WAIT = 1500;
    /** Holds (ticks) when answering an interceding sibling: soothing beat, cold ignore/blocked-nudge flick, and speech-turn wait. */
    private static final int SOOTHE_HOLD = 50, IGNORE_HOLD = 36, ANSWER_QUIET_WAIT = 180;
    /** Tearful drive-off choreography: tick within verdict beat to turn aside (matches mood_droop 2.4 s), reluctant bow-nudge hold before turning back (0.7 s),
     *  and aside yaw offset (degrees) held until the child pleads. */
    private static final int VERDICT_TURN_AT = 48, NUDGE_BEAT_TICKS = 14;
    private static final float ASIDE_YAW = -65f;

    private enum Stage { FIRST, AGAIN, LAST }

    /** A verdict already drawn at a capsize, waiting for the parent to stand where she can play it out (never saved). */
    private static final class Memo {
        final UUID child;
        final Verdict verdict;
        long until;
        /** A child her full hull left standing on the bank (no cut: her face, her line and its own answer only). */
        final boolean ferry;
        /** Her temperament is the cold one (harsh, not attached): the words she leaves a child ashore with. */
        final boolean coldParent;
        int tries;
        /** The order is given: the child owns its departure and she only watches it go. */
        boolean ordered;
        /** How many times she has left it ashore by now: the look back is longer and heavier from the second, and heaviest at her last warning. */
        Stage stage = Stage.FIRST;
        /** A retry does not repeat an order she actually spoke. */
        boolean told;
        /** The verdict was drawn because she left this child ashore too many times (her words name that, not a capsize). */
        boolean leftTooOften;
        /** Public cue while this verdict is actively spoken aloud (cleared when ordered or ended). */
        long verdictStartedAt;
        int verdictBeatTicks;
        /** Public cue of the parent's answer to an interceding sibling's plea. */
        UUID answeredSibling;
        ParentStepInAnswer siblingAnswer;
        long siblingAnswerAt;

        Memo(UUID child, Verdict verdict, long until, boolean ferry, boolean coldParent) {
            this.child = child;
            this.coldParent = coldParent;
            this.verdict = verdict;
            this.until = until;
            this.ferry = ferry;
        }
    }

    private static final Map<YukkuriEntity, Memo> MEMOS = Collections.synchronizedMap(new WeakHashMap<>());

    static void remember(YukkuriEntity parent, YukkuriEntity child, Verdict verdict) {
        MEMOS.put(parent, new Memo(child.getUUID(), verdict, parent.level().getGameTime() + MEMO, false, false));
    }

    static SeveranceCues.ActiveVerdict activeVerdict(YukkuriEntity parent) {
        var memo = MEMOS.get(parent);
        if (memo == null || memo.ferry || memo.ordered || memo.verdict == Verdict.KEEP || memo.verdictStartedAt <= 0) return null;
        return new SeveranceCues.ActiveVerdict(memo.child, memo.verdict, memo.verdictStartedAt, memo.verdictBeatTicks);
    }

    static SeveranceCues.SiblingAnswerCue siblingAnswer(YukkuriEntity parent) {
        var memo = MEMOS.get(parent);
        if (memo == null || memo.answeredSibling == null || memo.siblingAnswer == null) return null;
        return new SeveranceCues.SiblingAnswerCue(memo.answeredSibling, memo.siblingAnswer, memo.siblingAnswerAt);
    }

    /** Her hull is too full for this young and she sets out without it: she looks back at it from the hull (a verdict still owed from
     *  a capsize goes first). The same trade-off as the capsize, played where the hull's load rule already decided. A child left again and
     *  again is looked back at harder (departure 2 on, and the last one before her limit is her visible last warning); at her limit a parent
     *  who can sever it turns the hull back and plays the overload verdict on the bank (the capsize path, over a hull that only ever carried
     *  too little); one who cannot, or would not, only keeps the wait. */
    static void leftAshore(YukkuriEntity parent, YukkuriEntity child) {
        var t = parent.life().personality().temperament();
        int count = parent.family().headcount().lefts(child.getUUID());
        var inputs = AquaticLife.weigh(parent, child, SeveranceVerdict.LEFT_ASHORE_SEVERITY);
        int limit = leftAshoreLimit(child, inputs);
        GameplayLog.event(parent, "family", "overload left ashore child={} count={} limit={}", child.getUUID(), count, limit);
        if (limit > 0 && count >= limit) {
            var verdict = SeveranceVerdict.decide(inputs);
            GameplayLog.event(parent, "family", "overload verdict child={} verdict={} resolve={} severity={} bond={} siblings={} cause=left_ashore count={} limit={}",
                    child.getUUID(), verdict, String.format(Locale.ROOT, "%.3f", SeveranceVerdict.resolve(inputs)),
                    String.format(Locale.ROOT, "%.3f", inputs.severity()), inputs.bond(), inputs.siblings(), count, limit);
            remember(parent, child, verdict);
            MEMOS.get(parent).leftTooOften = true;
            return;
        }
        var memo = new Memo(child.getUUID(), Verdict.KEEP, parent.level().getGameTime() + MEMO, true,
                !t.is(Temperament.Gate.ATTACHED) && t.is(Temperament.Gate.HARSH));
        memo.stage = limit > 0 && count == limit - 1 && count > 1 ? Stage.LAST : count > 1 ? Stage.AGAIN : Stage.FIRST;
        if (MEMOS.putIfAbsent(parent, memo) == null && memo.stage != Stage.FIRST)
            GameplayLog.event(parent, "family", "overload left ashore {} child={} count={} limit={}", memo.stage, child.getUUID(), count, limit);
    }

    /** How many departures leaving this child ashore she bears before she severs it (0: never; a child that is independent is not hers to
     *  weigh here, one that sails but is still her family child counts like any other when it neither squeezes aboard nor convoys). */
    static int leftAshoreLimit(YukkuriEntity parent, YukkuriEntity child) {
        return leftAshoreLimit(child, AquaticLife.weigh(parent, child, SeveranceVerdict.LEFT_ASHORE_SEVERITY));
    }

    private static int leftAshoreLimit(YukkuriEntity child, SeveranceVerdict.Inputs inputs) {
        return child.childhood().canSail() && AquaticLife.selfReliant(child) ? 0 : SeveranceVerdict.leftAshoreLimit(inputs);
    }

    /** She is saving her young: a verdict still owed waits for them and does not run out meanwhile (the rescue's own deadlines bound
     *  it), so it is played out once they are safe. */
    static void keep(YukkuriEntity parent) {
        var memo = MEMOS.get(parent);
        long now = parent.level().getGameTime();
        if (memo != null && now <= memo.until) memo.until = Math.max(memo.until, now + MEMO / 2);
    }

    /** Expiry and rescue extensions run once at input time. */
    static void update(YukkuriEntity parent, boolean saving) {
        if (saving) keep(parent);
        var memo = MEMOS.get(parent);
        if (memo == null) return;
        var level = (ServerLevel) parent.level();
        var child = level.getEntity(memo.child) instanceof YukkuriEntity y ? y : null;
        String lapsed = level.getGameTime() > memo.until ? "timeout"
                : memo.tries >= TRIES ? "interrupted"
                : child == null || !child.isAlive() ? "child_gone"
                : memo.ordered ? parent.getUUID().equals(child.drivenOut().driver()) ? null : "departure_over"
                : !Bonds.parentOf(parent, child) ? "not_acknowledged"
                : child.getVehicle() instanceof PlacedHatEntity ? "child_aboard" : null;
        if (lapsed == null) return;
        MEMOS.remove(parent);
        GameplayLog.event(parent, "family", "overload verdict expired reason={} child={} verdict={}", lapsed, memo.child, memo.verdict);
    }

    /** Whether this afloat parent holds a capsize drive verdict that must be played out on dry ground. */
    static boolean wantsAshore(YukkuriEntity parent) {
        var memo = MEMOS.get(parent);
        return memo != null && !memo.ferry && memo.verdict != Verdict.KEEP && !memo.ordered;
    }

    /** Where she last saw or heard the child her verdict is for: the bank she comes ashore on. */
    static BlockPos ashoreAt(YukkuriEntity parent) {
        return wantsAshore(parent) ? parent.family().headcount().lastSeen(MEMOS.get(parent).child) : null;
    }

    /** Coming ashore for a verdict, look toward the remembered child before the next scan.
     *  Only the ensuing sight can admit the confrontation. */
    static Face lookAshore(YukkuriEntity parent) {
        if (!wantsAshore(parent)) return null;
        if (((ServerLevel) parent.level()).getEntity(MEMOS.get(parent).child) instanceof YukkuriEntity child && Senses.sees(parent, child)) return null;
        var at = ashoreAt(parent);
        return at == null ? null : new Face(SurfaceApproach.yaw(parent.position(), Vec3.atCenterOf(at)));
    }

    /** Offered while a verdict is owed, the parent stands on support (dry ground for capsize drive verdicts so the child can step up and
     *  be rebuffed) and the child is in sight; a tearful driver waits until the child stands ashore, a keeper or a cold one does not. Once
     *  the order is given, offered again as the watch over the child's departure, while it is on its way or a sibling still stands up for
     *  it before her: that one is owed her answer, whether or not she can still make out the child she sent off. */
    static void offer(List<Desire> out, YukkuriEntity parent, boolean steady) {
        var memo = MEMOS.get(parent);
        if (memo == null) return;
        if (!steady || !(((ServerLevel) parent.level()).getEntity(memo.child) instanceof YukkuriEntity child)
                || !(memo.ordered && seesPleader(parent, child))
                && (parent.distanceTo(child) > SIGHT || !Senses.sees(parent, child))) return;
        if (memo.ordered) {
            if (child.drivenOut().phase() == DrivenOut.Phase.NONE || child.isInWaterOrBubble() || child.species().catchingBreath()) return;
            out.add(Desire.urgent(AquaticGoal.DOMAIN, "watch_leave", AquaticGoal.num("leave_want", 100), () -> List.of(memo.child, memo.tries),
                    () -> "child=" + memo.child, () -> new Watch(parent, child, memo)).on(memo.child));
            return;
        }
        if (child.isPassenger() || !memo.ferry && memo.verdict != Verdict.KEEP && !AquaticLife.ashore(parent)
                || memo.verdict == Verdict.DRIVE_TEARFUL && !AquaticLife.ashore(child)) return;
        out.add(Desire.of(AquaticGoal.DOMAIN, "leave_behind", AquaticGoal.num("leave_want", 100), () -> List.of(memo.child, memo.verdict, memo.tries),
                () -> "child=" + memo.child + " verdict=" + memo.verdict, () -> new LeaveBehind(parent, child, memo)).on(memo.child));
    }

    private final YukkuriEntity parent, child;
    private final Memo memo;
    private final long started;
    private final int beat, hear;

    private LeaveBehind(YukkuriEntity parent, YukkuriEntity child, Memo memo) {
        this.parent = parent;
        this.child = child;
        this.memo = memo;
        started = parent.level().getGameTime();
        // a child left again and again is looked at longer, the last time longest (she hesitates on the hull before she goes)
        beat = memo.verdict == Verdict.DRIVE_COLD ? COLD_BEAT : memo.stage == Stage.LAST ? 2 * WARM_BEAT : memo.stage == Stage.AGAIN ? 3 * WARM_BEAT / 2 : WARM_BEAT;
        // only a child the hull left ashore answers on the spot; a driven child answers when it stands to go (DrivenOut)
        hear = memo.ferry ? memo.stage == Stage.FIRST ? HEAR_WARM : 3 * HEAR_WARM / 2 : 0;
        String face, line;
        YukkuriAction clip = null;
        switch (memo.verdict) {
            case KEEP -> {
                // A ferry trip is not a separation: the look back at the child the hull leaves on the bank is ordinary by her
                // attachment and by how often it already happened (encouraging, worried, or set), never weeping.
                if (memo.ferry) {
                    int attachment = parent.life().personality().attachment();
                    face = memo.coldParent ? "pursed" : memo.stage == Stage.LAST ? "admonish"
                            : memo.stage == Stage.AGAIN ? attachment >= 50 ? "look_down" : "admonish"
                            : attachment >= 50 ? "closed_smile" : "neutral";
                } else {
                    face = memo.stage == Stage.FIRST ? "puff_teary" : memo.coldParent ? "flick_dull" : "teary_frown";
                }
                line = memo.ferry ? ReactionSpeech.leftAshore(memo.coldParent, memo.stage != Stage.FIRST, memo.stage == Stage.LAST) : "keep_child";
            }
            case DRIVE_TEARFUL -> { face = "teary_frown"; line = memo.leftTooOften ? "drive_child_tearful_left" : "drive_child_tearful"; clip = YukkuriAction.MOOD_DROOP; }
            default -> { face = "angry"; line = memo.leftTooOften ? "drive_child_cold_left" : "drive_child_cold"; clip = YukkuriAction.MOOD_FLICK; }
        }
        // Her verdict look holds now; the rescue chatter still running as she turns would otherwise swallow the line (Encounter.sulk).
        // The clock consumes the first tick immediately. Keep the bow through the last tick before the order.
        int clipTicks = memo.verdict == Verdict.DRIVE_TEARFUL ? beat + 1 : beat;
        parent.showWithDeferredLine(clip, clipTicks, face, line, FaceRules.Tier.LONG, SAY_PRIORITY, said -> {
                if (memo.ferry && !memo.told && said.spoken()) {
                    memo.told = true;
                    child.family().hearWait(parent, memo.coldParent, memo.stage != Stage.FIRST, true);
                }
                GameplayLog.event(parent, "family", "overload verdict speech tick={} beat=verdict event={} face={} holdEnd={} spoken={}",
                        said.tick() < 0 ? "none" : said.tick(), line, face, said.holdEnd(), said.spoken());
        });
        parent.beat("verdict", line);
        if (!memo.ferry && memo.verdict != Verdict.KEEP) {
            memo.verdictStartedAt = started;
            memo.verdictBeatTicks = beat;
        }
        GameplayLog.event(parent, "family", "overload beat start child={} verdict={} ferry={} distance={} child_in_water={}",
                child.getUUID(), memo.verdict, memo.ferry, Math.round(parent.distanceTo(child)), child.isInWaterOrBubble());
    }

    @Override public String id() { return "leave_behind"; }
    @Override public long deadline() { return started + beat + hear + GRACE; }
    @Override public Commitment commitment() { return Commitment.HARD; }
    @Override public boolean satisfied() { return parent.level().getGameTime() - started >= beat + hear; }
    @Override public List<Method> methods() { return List.of(Plan.of("leave_behind", this::derive)); }

    private float yaw() { return SurfaceApproach.yaw(parent.position(), child.position()); }

    /** She turns to the child and holds the look; a tearful driver bows with her words and turns partway aside; a child the hull left ashore answers at the end of her words and she keeps looking a
     *  moment, and only then does the intent end. */
    private List<Supplier<Step>> derive() {
        if (memo.verdict == Verdict.DRIVE_TEARFUL) {
            return List.of(() -> new Step.Do(new Face(yaw())),
                    () -> new Step.Wait(() -> parent.level().getGameTime() - started >= VERDICT_TURN_AT, VERDICT_TURN_AT + 16, null),
                    () -> new Step.Do(new Face(yaw() + ASIDE_YAW)),
                    () -> new Step.Wait(() -> parent.level().getGameTime() - started >= beat, beat + GRACE, null));
        }
        return List.of(() -> new Step.Do(new Face(yaw())),
                () -> new Step.Wait(() -> parent.level().getGameTime() - started >= beat, beat + GRACE, null),
                () -> {
                    if (hear == 0) return null;
                    return new Step.Wait(this::satisfied, hear + GRACE, null);
                });
    }

    @Override public void ended(IntentRunner.Result result) {
        memo.verdictStartedAt = 0;
        memo.verdictBeatTicks = 0;
        if (result != IntentRunner.Result.DONE) {
            memo.tries++;
            GameplayLog.event(parent, "family", "overload beat interrupted child={} result={} tries={}", child.getUUID(), result, memo.tries);
            return;
        }
        if (memo.verdict == Verdict.KEEP) {
            MEMOS.remove(parent);
            GameplayLog.event(parent, "family", "{} child={} verdict=KEEP", memo.ferry ? "overload leaves child ashore" : "overload keeps", child.getUUID());
            return;
        }
        if (!child.isAlive() || child.getVehicle() instanceof PlacedHatEntity) {
            MEMOS.remove(parent);
            GameplayLog.event(parent, "family", "overload verdict expired reason={} child={} verdict={}",
                    child.isAlive() ? "child_aboard" : "child_gone", child.getUUID(), memo.verdict);
            return;
        }
        // The order is given; from here the child owns its departure and the cut falls only when it is truly gone.
        memo.ordered = true;
        memo.tries = 0;
        child.drivenOut().order(parent, memo.verdict, "boat_overload");
        if (memo.verdict == Verdict.DRIVE_TEARFUL) {
            Departure.partingCourse(parent, child);
            sustainGrief(parent);
        }
        GameplayLog.event(parent, "family", "overload orders child out child={} verdict={} in_water={}",
                child.getUUID(), memo.verdict, child.isInWaterOrBubble());
    }

    /** Whether she sees a sibling standing up for the child, on its way to her or before her. */
    private static boolean seesPleader(YukkuriEntity parent, YukkuriEntity child) {
        var sibling = DrivenOut.intercedingSibling(parent, child);
        return sibling != null && Senses.sees(parent, sibling);
    }

    /** Hand off on the outgoing beat's last tick so a background course cannot flash between two sad poses. */
    private static void sustainGrief(YukkuriEntity parent) {
        if (parent.isPanicking() || parent.life().isSleeping()) return;
        if (!parent.hasReaction() || parent.finishingReaction(YukkuriAction.MOOD_DROOP)
                || parent.finishingReaction(YukkuriAction.TURN_AWAY_TEARFUL) || parent.finishingReaction(YukkuriAction.DROOP))
            Performances.play(parent, "sad.rebuff_child", Facts.of("").band("wait"));
    }

    /**
     * She watches the driven child go. A pleader that steps up to her is turned away: the cold parent shoves it off with the same push as
     * the mould exile, the tearful one turns her back; then she looks after it until it is gone (it is cut at that moment, by the child).
     */
    private static final class Watch implements Intent {
        private final YukkuriEntity parent, child;
        private final Memo memo;
        private final long started;
        private boolean turnedBack, answeredSibling, rebuffedChild, answeredLook;

        Watch(YukkuriEntity parent, YukkuriEntity child, Memo memo) {
            this.parent = parent;
            this.child = child;
            this.memo = memo;
            started = parent.level().getGameTime();
        }

        @Override public String id() { return "watch_leave"; }
        @Override public long deadline() { return started + WATCH; }
        @Override public Commitment commitment() {
            return child.drivenOut().phase() == DrivenOut.Phase.WAITING || child.drivenOut().holding()
                    || DrivenOut.intercessionActive(parent, child) ? Commitment.HARD : Commitment.SOFT;
        }
        @Override public boolean satisfied() {
            return !child.isAlive() || !parent.getUUID().equals(child.drivenOut().driver())
                    || child.drivenOut().phase() == DrivenOut.Phase.NONE
                    || !child.drivenOut().holding() && child.drivenOut().phase() != DrivenOut.Phase.WAITING
                            && !seesPleader(parent, child)
                            && (parent.distanceTo(child) > SIGHT || !parent.hasLineOfSight(child));
        }
        @Override public List<Method> methods() { return List.of(Plan.of("watch_leave", this::derive)); }

        private boolean readyToRebuffChild() {
            return !rebuffedChild && child.drivenOut().pleaderAtParent()
                    && DrivenOut.intercedingSibling(parent, child) == null;
        }

        private List<Supplier<Step>> derive() {
            if (!answeredSibling) {
                var sib = DrivenOut.pleadingSibling(parent, child);
                if (sib != null) return answerSibling(sib);
            }
            if (readyToRebuffChild()) {
                rebuffedChild = true;
                return rebuffSteps();
            }
            // A child can still be holding after the rebuff. Do not turn back toward it mid-clip.
            if (!turnedBack && (child.drivenOut().phase() == DrivenOut.Phase.WAITING || child.drivenOut().holding())) {
                sustainGrief();
                float lookYaw = SurfaceApproach.yaw(parent.position(), child.position())
                        + (memo.verdict == Verdict.DRIVE_TEARFUL ? ASIDE_YAW : 0);
                return List.of(() -> new Step.Do(new Face(lookYaw)),
                        () -> new Step.Wait(() -> {
                            if (satisfied() || !answeredSibling && DrivenOut.pleadingSibling(parent, child) != null
                                    || readyToRebuffChild()
                                    || child.drivenOut().phase() == DrivenOut.Phase.GOING && !child.drivenOut().holding()) return true;
                            sustainGrief();
                            return false;
                        }, PLEA_WAIT, null));
            }
            return List.of(() -> new Step.Wait(this::watchingDone, WATCH, null),
                    () -> {
                        if (satisfied() || !turnedBack) return null;
                        // The farewell reached her. Finish the turn away before looking after the departing child.
                        turnedBack = false;
                        return new Step.Do(new Face(SurfaceApproach.yaw(parent.position(), child.position())));
                    });
        }

        private boolean watchingDone() {
            if (satisfied()) return true;
            sustainGrief();
            if (parent.isPanicking() || parent.life().isSleeping()) return false;
            if (turnedBack) {
                if (!child.drivenOut().turned() || parent.reactionAction() != YukkuriAction.DROOP) return false;
                return child.speechEnd() > parent.level().getGameTime()
                        ? Senses.perceives(parent, child.getEyePosition(), null, Cue.DEPARTURE_CRY) != null
                        : Senses.sees(parent, child);
            }
            parent.getLookControl().setLookAt(child, 30, 30);
            // A visible backward glance draws one answering bow, even if the child looks back more than once.
            if (!answeredLook && memo.verdict == Verdict.DRIVE_TEARFUL
                    && Behaviors.MOLD_LOOK_BACK.equals(child.drivenOut().activity())
                    && parent.reactionAction() == YukkuriAction.DROOP && Senses.sees(parent, child)) {
                answeredLook = true;
                Performances.play(parent, "sad.rebuff_child", Facts.of("").band("farewell"));
            }
            return false;
        }

        /** A wait can outlast several face holds. */
        private void sustainGrief() {
            if (memo.verdict == Verdict.DRIVE_TEARFUL) LeaveBehind.sustainGrief(parent);
        }

        /** Answers a bold attached sibling who stepped between her and the driven child: soothes, nudges back (shared Push with
         *  dry-step fallback), or ignores by her own temperament, then returns to the severance (a plea, never a veto). */
        private List<Supplier<Step>> answerSibling(YukkuriEntity sib) {
            answeredSibling = true;
            var answer = SeveranceReaction.parentStepInAnswer(parent.life().personality().temperament(),
                    memo.verdict == Verdict.DRIVE_TEARFUL);
            long[] quietEnd = {0}, holdEnd = {0};
            return List.of(
                    () -> new Step.Do(new Face(SurfaceApproach.yaw(parent.position(), sib.position()))),
                    () -> {
                        quietEnd[0] = parent.level().getGameTime() + ANSWER_QUIET_WAIT;
                        return new Step.Wait(() -> {
                            long now = parent.level().getGameTime();
                            if (sib.isAlive()) parent.getLookControl().setLookAt(sib, 30, 30);
                            return !sib.isAlive() || now >= quietEnd[0]
                                    || parent.quiet() && sib.speechEnd() <= now;
                        }, ANSWER_QUIET_WAIT + 10, null);
                    },
                    () -> {
                        if (!sib.isAlive()) return null;
                        var t = parent.life().personality().temperament();
                        var kin = SpeciesLife.siblingKin(sib, child);
                        String line = answer.line(kin);
                        YukkuriAction clip = answer.clip();
                        if (answer == ParentStepInAnswer.NUDGE_BACK) {
                            var push = new Push(sib);
                            var feasible = push.check(parent);
                            if (feasible.ok()) {
                                parent.forceReaction(answer.face(), "", FaceRules.Tier.LONG);
                                boolean spoken = parent.speakCue(line, SeveranceReaction.speechStyle(t), SAY_PRIORITY);
                                parent.beat(answer.beat(), spoken ? line : "");
                                GameplayLog.event(parent, "family", "overload answers interceding sibling={} answer={} kin={} pushed=true",
                                        sib.getUUID(), answer, kin);
                                return new Step.Do(push);
                            }
                            clip = YukkuriAction.MOOD_FLICK;
                            GameplayLog.event(parent, "family", "overload answers interceding sibling={} answer={} kin={} pushed=false reason={}",
                                    sib.getUUID(), answer, kin, feasible.detail());
                        } else {
                            GameplayLog.event(parent, "family", "overload answers interceding sibling={} answer={} kin={}",
                                    sib.getUUID(), answer, kin);
                        }
                        if (clip != null) parent.forceReaction(clip, answer.face(), "", FaceRules.Tier.LONG);
                        else parent.forceReaction(answer.face(), "", FaceRules.Tier.LONG);
                        boolean spoken = parent.speakCue(line, SeveranceReaction.speechStyle(t), SAY_PRIORITY);
                        parent.beat(answer.beat(), spoken ? line : "");
                        int hold = answer == ParentStepInAnswer.SOOTHE ? SOOTHE_HOLD : IGNORE_HOLD;
                        holdEnd[0] = parent.level().getGameTime() + hold;
                        return new Step.Wait(() -> {
                            if (sib.isAlive()) parent.getLookControl().setLookAt(sib, 30, 30);
                            return !sib.isAlive() || parent.level().getGameTime() >= holdEnd[0];
                        }, hold + 10, null);
                    },
                    () -> {
                        memo.answeredSibling = sib.getUUID();
                        memo.siblingAnswer = answer;
                        memo.siblingAnswerAt = parent.level().getGameTime();
                        return null;
                    });
        }

        /** A pleader at her feet is turned away (the child's plea then ends); a child that did not plead needs nothing. */
        private List<Supplier<Step>> rebuffSteps() {
            if (memo.verdict == Verdict.DRIVE_COLD) {
                return List.of(() -> {
                    if (!child.drivenOut().pleaderAtParent()) return new Step.Wait(() -> true, 1, null);
                    child.drivenOut().rebuffed(true);
                    // The shove is a beat of her verdict state: LONG, so it replaces the verdict's hold and renews it.
                    var rebuff = Facts.of("");
                    if (Performances.play(parent, "anger.rebuff_shove", rebuff))
                        parent.beat("rebuff_shove", "");
                    GameplayLog.event(parent, "family", "overload rebuffs pleader child={} how=shove", child.getUUID());
                    var centre = parent.position();
                    return new Step.Do(new Push(child, () -> SHOVE - child.position().subtract(centre).horizontalDistance()));
                });
            }
            float[] toward = {0};
            long[] nudgeUntil = {0};
            boolean[] fired = {false};
            // Face the pleader briefly for turn_away_tearful's reluctant forward bow-nudge, then turn 180 deg away so the clip's
            // shoulder look-back and drooping aftermath play cleanly on top of the turned-away body yaw.
            return List.of(
                    () -> {
                        if (!child.drivenOut().pleaderAtParent()) return new Step.Wait(() -> true, 1, null);
                        fired[0] = true;
                        child.drivenOut().rebuffed(false);
                        turnedBack = true;
                        var rebuff = Facts.of("");
                        if (Performances.play(parent, "sad.rebuff_child", rebuff))
                            parent.beat("rebuff_turn_back", "");
                        GameplayLog.event(parent, "family", "overload rebuffs pleader child={} how=turn_back", child.getUUID());
                        toward[0] = SurfaceApproach.yaw(parent.position(), child.position());
                        nudgeUntil[0] = parent.level().getGameTime() + NUDGE_BEAT_TICKS;
                        return new Step.Do(new Face(toward[0]));
                    },
                    () -> fired[0] ? new Step.Wait(() -> parent.level().getGameTime() >= nudgeUntil[0] || satisfied(), NUDGE_BEAT_TICKS + 6, null) : null,
                    () -> fired[0] ? new Step.Do(new Face(toward[0] + 180)) : null);
        }

        @Override public void ended(IntentRunner.Result result) {
            boolean departed = !parent.getUUID().equals(child.drivenOut().driver());
            if (result == IntentRunner.Result.DONE || departed) MEMOS.remove(parent);
            GameplayLog.event(parent, "family", "overload watch ended child={} result={} departed={}", child.getUUID(), result, departed);
        }
    }
}
