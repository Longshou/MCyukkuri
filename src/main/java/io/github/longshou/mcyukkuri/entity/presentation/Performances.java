package io.github.longshou.mcyukkuri.entity.presentation;

import io.github.longshou.mcyukkuri.motor.surface.SurfaceHost;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.pet.PetScenes;
import io.github.longshou.mcyukkuri.social.BondLevels;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.social.Disposition;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.social.Temperament;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.TraceRecorder;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

/**
 * The one entry of a performance: the body, a semantic id and its facts. The selector (simply {@code moments.json}) picks the row;
 * Java writes no face, clip, tick or tier. The row is admitted before it starts (FaceRules#lead, presentation/README.md 过渡规则): when
 * its opening face would cross from the side the body last showed, or lies out of its mood's reach, the export-generated variant of the
 * same row that opens with the crossing's lead-in plays instead, line, clip and effects starting together. A form that cannot play the
 * row's clip descends the fallback chain (clip base, then the family's default row, then idle with the family's face); in this package
 * the chain is only recorded, so nothing visible changes.
 */
public final class Performances {
    private static final Set<String> FALLBACKS = ConcurrentHashMap.newKeySet();

    public static boolean play(YukkuriEntity body, String semantic, Facts facts) {
        return play(body, semantic, facts, 0, () -> true);
    }

    /** As {@link #play(YukkuriEntity, String, Facts)}, re-checking {@code stillTrue} before any deferred milestone retry plays. */
    public static boolean play(YukkuriEntity body, String semantic, Facts facts, BooleanSupplier stillTrue) {
        return play(body, semantic, facts, 0, stillTrue);
    }

    private static final int MILESTONE_RETRY_FROM = 10, MILESTONE_RETRY_STEP = 20, MILESTONE_RETRY_LIMIT = 160;

    /** Whether {@code semantic} is a milestone that can defer and retry when momentarily blocked (e.g. by a 10-tick face floor). */
    public static boolean canDefer(YukkuriEntity body, String semantic) {
        return Moments.milestone(semantic) && canDeferMilestone(body, semantic, () -> true);
    }

    private static boolean canDeferMilestone(YukkuriEntity body, String semantic, BooleanSupplier stillTrue) {
        boolean inWater = !body.isPassenger() && body.inHostileWater();
        boolean inCustody = body.operations().active() || body.isLeashed();
        boolean carried = ParentCarry.carriedByParent(body) || (body.isPassenger() && !(body.getVehicle() instanceof SurfaceHost));
        boolean hurting = body.hurtTime > 0 || body.body().condition().needsPainExpression();
        boolean mealValid = !"joy.meal_joy".equals(semantic) || body.life().mealTicks() > 0;
        return Moments.allowDeferredMilestone(new Moments.MilestoneState(
                body.isAlive(), body.isRemoved(), body.body().dying(), body.coldStiff(), body.mind().active(),
                body.life().isSleeping(), body.isPanicking(), body.grieving(), body.mind().feeling().mourning(),
                hurting, body.body().weak(), inWater, inCustody, carried,
                body.fighting() || body.fightsOn(), body.predator().pressingHunt(), PresentationArbiter.inDanger(body),
                body.status().reactions().threat().heldBack(), mealValid && stillTrue.getAsBoolean()));
    }

    /** Show the reaction immediately even when the listener needs a moment to answer aloud. */
    public static boolean play(YukkuriEntity body, String semantic, Facts facts, int speechDelay) {
        return play(body, semantic, facts, speechDelay, () -> true);
    }

    private static boolean play(YukkuriEntity body, String semantic, Facts facts, int speechDelay, BooleanSupplier stillTrue) {
        boolean defer = Moments.milestone(semantic) && canDeferMilestone(body, semantic, stillTrue);
        if (playOnce(body, semantic, facts, speechDelay, !defer)) return true;
        if (defer) {
            long now = body.level().getGameTime();
            long[] next = {now + MILESTONE_RETRY_FROM};
            PetScenes.await(body, now + MILESTONE_RETRY_FROM, now + MILESTONE_RETRY_LIMIT, expired -> {
                long tick = body.level().getGameTime();
                if (!expired && tick < next[0]) return false;
                next[0] = tick + MILESTONE_RETRY_STEP;
                if (!canDeferMilestone(body, semantic, stillTrue)) {
                    Facts toned = withTone(body, facts);
                    reportOutcome(body, semantic, Moments.performanceRow(semantic, toned), toned, false);
                    if (facts.onSpoken() != null) facts.onSpoken().accept(false);
                    return true;
                }
                if (playOnce(body, semantic, facts, speechDelay, expired)) return true;
                if (expired && facts.onSpoken() != null) facts.onSpoken().accept(false);
                return expired;
            });
        }
        return false;
    }

    private static void reportOutcome(YukkuriEntity body, String semantic, String row, Facts facts, boolean shown) {
        if (TraceRecorder.mode() != TraceRecorder.Mode.OFF)
            GameplayLog.event(body, "presentation", "play semantic={} row={} face={} tone={} line={} shown={}",
                    semantic, row, face(semantic, facts), facts.tone(), facts.line(), shown);
        TraceRecorder.performed(body, semantic, row, facts, shown);
    }

    private static boolean playOnce(YukkuriEntity body, String semantic, Facts facts, int speechDelay, boolean logMiss) {
        facts = withTone(body, facts);
        String family = Moments.performanceFamily(semantic);
        String opening = Moments.face(Moments.performanceRow(semantic, facts), 0, Moments.familyFace(family));
        // A glad opening this body does not admit is answered by the entry's quieter authored row (the mood fact), chosen before the lead is computed.
        String quieter = body.gladFace(opening);
        if (!quieter.equals(opening)) facts = facts.mood(quieter);
        String authored = Moments.performanceRow(semantic, facts);
        String lead = body.crossingLead(Moments.face(authored, 0, Moments.familyFace(family)));
        if (!lead.isEmpty() && Moments.decorative(authored)) {
            // A flourish that would need a lead-in to open is a refused cosmetic request: it is not shown and adds nothing.
            GameplayLog.limited(body, "presentation", "lead_refused:" + semantic, 200, "lead refused semantic={} row={} lead={} {}",
                    semantic, authored, lead, body.mind().mood().describe());
            TraceRecorder.performed(body, semantic, authored, facts, false);
            return false;
        }
        String row = lead.isEmpty() ? authored : Moments.performanceRow(semantic, facts.lead(lead));
        if (!ExpressionClips.hasClip(body.assetId(), Moments.clip(row))) fallback(body, semantic, row, family);
        fit(body, semantic, authored, family);
        boolean shown = body.showPerformance(semantic, row, face(semantic, facts), facts.line(), facts.listener(),
                facts.onSpoken(), facts.priority(), speechDelay, facts.tone(), facts.reason(), facts.phase());
        if (!lead.isEmpty() && (shown || logMiss))
            GameplayLog.limited(body, "presentation", "lead:" + semantic, 40, "lead semantic={} row={} lead={} {}",
                    semantic, row, lead, body.mind().mood().describe());
        if (shown || logMiss) reportOutcome(body, semantic, row, facts, shown);
        return shown;
    }

    /**
     * {@link #play} for one of several bodies that meet the same event on the same tick (a family, a party, the witnesses of one hit):
     * each answers after its own noticing time ({@link #notice}), so they do not start the same face and line in one frame (G4). The
     * row is still chosen by each body's own facts when it plays.
     */
    public static void playNoticed(YukkuriEntity body, String semantic, Facts facts) {
        PetScenes.later(body, notice(body), () -> {
            if (body.isAlive() && !play(body, semantic, facts) && facts.onSpoken() != null)
                facts.onSpoken().accept(false);
        });
    }

    /** The quickest and slowest noticing time (ticks) and the individual spread on top: one second at most, so the answer still reads as
     *  the answer to the event, and at least a few ticks apart between a quick and a slow body so their beats do not start as one. */
    private static final int NOTICE_QUICK = 2, NOTICE_SLOW = 16, NOTICE_SPREAD = 5;

    /** How long this body takes to take in an event: the bold and clever (Temperament.curious) quickest, plus its own fixed spread. */
    public static int notice(YukkuriEntity body) {
        double quick = body.life().personality().temperament().curious();
        var id = body.getUUID();
        int spread = (int) Math.floorMod(id.getMostSignificantBits() ^ id.getLeastSignificantBits(), (long) NOTICE_SPREAD + 1);
        return NOTICE_QUICK + (int) Math.round((NOTICE_SLOW - NOTICE_QUICK) * (1 - quick)) + spread;
    }

    /**
     * The relation fact of {@code body} to {@code party}, the one an event happened to (G3, P1: a witness reacts by its relation, below
     * the party): {@code kin} for a recognised mate or care kin, {@code friend} for a recognised attached friend, else none ("").
     */
    public static String relation(YukkuriEntity body, YukkuriEntity party) {
        if (!(body.level() instanceof ServerLevel level) || !body.life().canRecognize(party)) return "";
        if (Bonds.careOrMate(body, party)) return "kin";
        return YukkuriWorldData.get(level).affinity(body.getUUID(), party.getUUID()) >= BondLevels.AFFINITY_ATTACHED ? "friend" : "";
    }

    /** Familiar closeness floor for own young/kin or self-directed events (zeros stranger guard in Disposition.reckon). */
    private static final int KIN_CLOSENESS = 20;

    /** The single settled tone id for {@code body} addressing {@code listener} (non-kin, kin, or self). */
    public static String tone(YukkuriEntity body, Entity listener) {
        return toneFor(body, listener);
    }

    /** Ensures {@code facts.tone()} is settled once before row selection and speech; preserves any caller-supplied tone. */
    static Facts withTone(YukkuriEntity body, Facts facts) {
        return facts.tone().isEmpty() ? facts.tone(toneFor(body, facts.listener())) : facts;
    }

    private static String toneFor(YukkuriEntity body, Entity listener) {
        if (listener != null && !(listener instanceof YukkuriEntity peer && Bonds.careOrMate(body, peer)))
            return SocialDisposition.tone(body, listener);
        var p = body.life().personality();
        int closeness = KIN_CLOSENESS, fear = 0;
        if (listener instanceof YukkuriEntity peer) {
            var rel = p.relation(peer.getUUID());
            closeness = rel.closeness() < 0 ? rel.closeness() : Math.max(rel.closeness(), KIN_CLOSENESS);
            fear = rel.fear();
        }
        var feeling = body.mind().feeling();
        var in = new Disposition.Inputs(p.temperament(), SocialDisposition.group(body), SocialDisposition.speciesLean(body),
                SocialDisposition.grown(body), closeness, fear, false, false, SocialDisposition.selfEsteem(body),
                body.mind().unease(), body.body().healthRatio(), 0, 0, Disposition.Target.PEER, false);
        return KinTone.resolve(in, feeling.kind() == EmotionCourse.Kind.RAGE, feeling.kind() == EmotionCourse.Kind.JOY, feeling.subdued());
    }

    /** Pure kin/self tone helper (no Minecraft types) so JUnit can verify it directly. */
    static final class KinTone {
        private KinTone() {}

        /**
         * Runs {@link Disposition#reckon} and {@link Disposition#tone} with no stranger guard, then lets a distinctly
         * timid or proud character show through where {@link Disposition#tone} would flatten a zero-guard bond.
         */
        static String resolve(Disposition.Inputs in, boolean angry, boolean joy, boolean subdued) {
            Disposition.Answer answer = Disposition.reckon(in);
            Disposition.Tone base = Disposition.tone(answer, in, angry, joy, subdued);
            Temperament t = in.temperament();
            if (base == Disposition.Tone.WELCOMING || base == Disposition.Tone.POLITE) {
                if (t.is(Temperament.Gate.TIMID) && !angry) return Disposition.Tone.TIMID.id();
                if (!t.is(Temperament.Gate.WARM) && t.is(Temperament.Gate.BOLD) && in.unease() < 40
                        && !(in.group() == Disposition.Group.OWNED && (t.is(Temperament.Gate.CLEVER) || t.is(Temperament.Gate.PATIENT))))
                    return Disposition.Tone.PROUD.id();
            }
            return base.id();
        }
    }

    /** The face the same facts select for {@code body}, with tone settled as {@link #play} settles it. */
    public static String face(YukkuriEntity body, String semantic, Facts facts) {
        return face(semantic, withTone(body, facts));
    }

    /** The clip the same facts select for {@code body}, with tone settled as {@link #play} settles it. */
    public static String clip(YukkuriEntity body, String semantic, Facts facts) {
        return clip(semantic, withTone(body, facts));
    }

    /** The face the same facts select, for a beat or a log that names the face the performance declares: the row's opening face as authored. */
    public static String face(String semantic, Facts facts) {
        return Moments.face(Moments.performanceRow(semantic, facts), 0, Moments.familyFace(Moments.performanceFamily(semantic)));
    }

    /** The clip the same facts select, for a beat or a log that names the action the performance declares before it may be refused. */
    public static String clip(String semantic, Facts facts) {
        return Moments.clip(Moments.performanceRow(semantic, facts));
    }

    /** The `[presentation] fit` trace of the selected row against the entry's cause and the body's form and stage: log only. */
    private static void fit(YukkuriEntity body, String semantic, String row, String family) {
        for (var misfit : PresentationFit.entry(PresentationFit.RULES, semantic, row, Moments.face(row, 0, Moments.familyFace(family)),
                Moments.clip(row), body.assetId(), !body.isBaby()))
            GameplayLog.limited(body, "presentation", misfit.key(), 200, "fit {}", PresentationFit.line(PresentationFit.RULES, misfit));
    }

    /** One line per form and row (a missing clip is a data gap, not a per-call event). */
    private static void fallback(YukkuriEntity body, String semantic, String row, String family) {
        String target = target(body.assetId(), Moments.clip(row), family);
        if (FALLBACKS.add(body.assetId()+'|'+row))
            GameplayLog.event(body, "presentation", "presentation_fallback semantic={} row={} form={} target={}",
                    semantic, row, body.assetId(), target);
    }

    private static String target(String asset, String clip, String family) {
        for (String base = Moments.clipBase(clip); !base.isEmpty(); base = Moments.clipBase(base))
            if (ExpressionClips.hasClip(asset, base)) return "clip_base:"+base;
        String row = Moments.familyDefault(family);
        return ExpressionClips.hasClip(asset, Moments.clip(row)) ? "family_default:"+row : "idle:"+Moments.familyFace(family);
    }

    private Performances() {}
}
