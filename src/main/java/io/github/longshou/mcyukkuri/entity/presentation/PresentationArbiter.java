package io.github.longshou.mcyukkuri.entity.presentation;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriControl;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriGroundNavigation;
import io.github.longshou.mcyukkuri.entity.presentation.PresentationGoals.Actions;
import io.github.longshou.mcyukkuri.event.HomeClaim;
import io.github.longshou.mcyukkuri.family.LiveBirthGeometry;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.family.StemDrop;
import io.github.longshou.mcyukkuri.interaction.HeldPain;
import io.github.longshou.mcyukkuri.interaction.OperationLife;
import io.github.longshou.mcyukkuri.life.WaterDistress;
import io.github.longshou.mcyukkuri.life.YukkuriConfig;
import io.github.longshou.mcyukkuri.life.YukkuriLife;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.motor.action.Breathe;
import io.github.longshou.mcyukkuri.motor.action.GlassPress;
import io.github.longshou.mcyukkuri.motor.action.Pin;
import io.github.longshou.mcyukkuri.motor.surface.Occupancy;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.pose.BirthWay;
import io.github.longshou.mcyukkuri.settlement.BanditLook;
import io.github.longshou.mcyukkuri.social.BondLevels;
import io.github.longshou.mcyukkuri.social.EcologyPresentation;
import io.github.longshou.mcyukkuri.social.OwnerFear;
import io.github.longshou.mcyukkuri.social.PeerDefense;
import io.github.longshou.mcyukkuri.social.RumpDancer;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.TraceRecorder;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import java.util.Locale;
import net.minecraft.nbt.CompoundTag;

/**
 * Server presentation: fixed physical takeovers, persistent states, then actual running Goal order.
 *
 * <p>MAP (sections in file order; list them with {@code grep -n '// ==== '}):
 * <pre>
 * state               - fields and the Beat queue, constructor
 * beats and tick      - admission (lead, admits), struck, note/noteLast, tick
 * publishing          - settled, publish, shown
 * fit and moments     - fit, traceWhy, reaction, carriedState, publishMoment
 * face precedence     - face, comfort, breathless, reacting, angerOnFlight, debugSnapshot
 * ordinary layers     - PersistentLayer, presentOrdinary, continuing poses, publishOrdinary
 * distress and panic  - waterStruggle/waterDistress, pinnedState, panic, predator flight, shell, agitation
 * ordinary performance - ordinary, hatRiderAction, onBrim
 * actions and walk    - ActionPose, actionPose, predatorAnimation, walking, stationaryAction
 * </pre>
 */
public final class PresentationArbiter {
    // ==== state ====
    private static final String EMOTION_GOAL = "goal." + PresentationGoals.EMOTION.id();
    private final PresentationAccess state;
    /** Server only: the faces the body showed (FaceRules): a beat is admitted against it before it starts, a background face passes it. */
    private final FaceRules.Gate gate = new FaceRules.Gate();
    /** Server only: the face and clip the `[presentation] fit` trace judges (PresentationFit). */
    private final PresentationFit.Watch fitWatch = new PresentationFit.Watch();
    /** This tick's face is a body state or a takeover's own face: it is not held to the mood's reach. */
    private boolean exempt;
    /** Server only: until when the body shows the face of the hit it just took ({@link #struck}), and whether that hit wounded it. */
    private long struckUntil;
    private boolean struckWound, struckFierce;
    /** This tick's face is a physical override (a hit, a freeze, a pin, a death, an operation or a takeover): it may cut the face floor at once. */
    private boolean overrideNow;
    /** A transition rule stands in for this tick's background face (a held face, a bridge, the mood's reach): beats wait for it to settle. */
    private boolean bridging;
    /** The moment this tick plays changed to a new clip with an authored face, so that face is a new beat and not held back. */
    private boolean momentFresh;
    /** A performed beat waits at most this long for the face to settle before it is logged with the face shown. */
    private static final int BEAT_WAIT = 60;
    /** Non-reflex urgent takeover seam tracking and its short leaving face (server only, never saved). */
    private long seamWaitStart = -1, seamForReaction = -1, leavingUntil = -1;
    private String leavingFace = "";
    private boolean activePerformance() {
        return state.reactionTicks() > 0 && !state.reactionDecorative() && !state.reactionMoment().isEmpty();
    }
    /** Whether a physical takeover cleared seam waiting or a leaving face this tick. */
    private void clearPreemptionState() {
        seamWaitStart = -1;
        seamForReaction = -1;
        leavingUntil = -1;
        leavingFace = "";
    }
    /** What picked the face {@link #face} returned: the kind of source and its id (observation only; the trace records it on change). */
    private String whyKind = "", whyId = "";
    private String tracedWhy = "";
    /** The face the precedence asked for last tick, before the rules (a fighter's glare after its hurt flash). */
    private String lastWant = "";
    // Observation only, never loaded or used by gameplay. Serialization shares the D4 view gate.
    private String lastSource;
    private int lastEntityTick;
    private long lastGameTick;
    private String lastBirthBehavior;
    private String lastBirthClip;
    private static final int WALK_HOLD = 3;
    private int travelTicks, stillTicks;
    /** A route or steer is still in hand: a pause on the way keeps the walk clip longer than a stop. */
    private boolean travelling;

    /** A performed beat awaiting the next settled face, so its log line carries the face that was really shown. */
    private record Beat(String name, String line, String detail, long at) {}
    private final java.util.ArrayDeque<Beat> noted = new java.util.ArrayDeque<>();

    public PresentationArbiter(PresentationAccess state) { this.state = state; }

    // ==== beats and tick ====
    /**
     * The lead-in a beat (a row or a reaction) opening on {@code face} needs now ("": it opens as authored), decided once before it
     * starts (FaceRules#lead) against the faces this body showed and its mood. A body in a physical state (dying, frozen, seized, held,
     * operated on, struck) plays it as authored: the state already owns its face.
     */
    public String lead(String face) {
        var e = state.owner();
        boolean physical = e.body().dying() || e.coldStiff() || e.mind().active() || e.operations().active() || struckNow()
                || !pinnedState(e).isEmpty();
        return FaceRules.lead(e.visibleFace(face), gate, e.mind().mood(), e.level().getGameTime(), physical);
    }

    /** Whether a beat opening on {@code face} could start now as authored, with no lead-in. */
    public boolean admits(String face) { return lead(face).isEmpty() && FaceRules.reaches(face, state.owner().mind().mood()); }

    /** Whether a beat opening on {@code face} would show it from its first tick: admitted, and the face before it has read. */
    public boolean ready(String face) {
        return admits(face) && gate.floorServed(state.owner().visibleFace(face), state.owner().level().getGameTime());
    }

    /** Whether a non-urgent beat opening on {@code face} respects the 10-tick reading floor of a different family shown just before it. */
    public boolean beatFloorServed(String face) {
        return face == null || face.isEmpty()
                || gate.beatFloorServed(state.owner().visibleFace(face), state.owner().level().getGameTime());
    }

    /** The gladdest face of a glad beat opening on {@code want} that this body admits now ({@link FaceRules#glad}); {@code want} itself when it admits it. */
    public String gladFace(String want) { return FaceRules.glad(want, this::admits); }

    /**
     * The instant any body takes a hit (YukkuriDamage, the one door of every blow, bite, ram, bout and falling thing): it shows the
     * face of the hit for a span of its own (a wincing, attached or uncontrolled body longer), over every other face and state but a
     * frozen, broken or held one, then whatever reaction follows shows. A wound tears the eyes; a knock without loss only squeezes them.
     * Returns the span in ticks (for the log).
     */
    public int struck(boolean wound) {
        var e = state.owner();
        var p = e.life().personality();
        long now = e.level().getGameTime();
        boolean fierce = e.fightsOn();
        int span = FaceRules.struckSpan(FaceRules.lean(fierce ? FaceRules.Mood.FEAR : FaceRules.Mood.SAD,
                p.attachment(), p.selfControl(), p.boldness(), p.friendliness()), e.getUUID().hashCode());
        struckWound = wound || now < struckUntil && struckWound;
        struckFierce = fierce;
        struckUntil = Math.max(struckUntil, now + span);
        return span;
    }

    private boolean struckNow() { return state.owner().level().getGameTime() < struckUntil; }

    /** Records one beat of a performance (its line event, and {@code detail} for the log): a new event, logged with the face shown once that
     *  face has settled. */
    public void note(String name, String line, String detail) {
        if (noted.size() < 8) noted.add(new Beat(name, line.isEmpty() ? "none" : line, detail, state.owner().level().getGameTime()));
    }

    /** Whether a beat still waits for its face to settle. */
    public boolean beatPending() { return !noted.isEmpty(); }

    /**
     * The last beat of a stiff body that leaves the world this tick (a shell shattered, a lift into the basket): no later frame would log it,
     * so it is logged now with the face the body still shows.
     */
    public void noteLast(String name, String line) {
        GameplayLog.event(state.owner(), "choreo", "beat={} face={} line={}", name, face("last"), line.isEmpty() ? "none" : line);
    }

    /** Publishes the controls already advanced by the entity; no gameplay clocks or navigation writes. */
    public void tick(YukkuriControl.Frame frame, double travelledX, double travelledZ, boolean passive, boolean driven) {
        // passive: this tick's travel is contact (a shove or separation shift), not the body's own walk; driven: it is the own walk.
        travelling = state.owner().getNavigation() instanceof YukkuriGroundNavigation ground && ground.walking();
        var motion = passive && !travelling ? new Motion(0, 0) : new Motion(travelledX, travelledZ);
        boolean step = GaitHysteresis.isMoving(motion.distanceSquared(), gaitClip(state.owner()));
        boolean moving = step && state.owner().onGround();
        travelTicks = step ? travelTicks + 1 : 0;
        stillTicks = moving ? 0 : stillTicks + 1;
        switch (frame.takeover()) {
            case WATER_DISTRESS -> publish("water_distress", waterDistress(state, motion));
            case PANIC -> publish("panic", panic(state, frame.panicTicks(), motion));
            case SHELL -> publish("shell", shell(state, motion));
            case AGITATION -> publish("agitation", agitation(state, motion));
            case NONE -> presentOrdinary(driven ? motion : settled(motion));
        }
    }

    // ==== publishing ====
    /**
     * A body that stands in its clip keeps it through a short passive shift (a shove, knockback): the walk clip is
     * published only once the travel has held three ticks; a body still walking by its own route or steer keeps walking without the hold
     * (one that has stopped and is only pushed shows its standing clip). A body's own
     * drive (steering input) is no shift: it walks from its first step, so no idle pose of a feeling shows while it moves.
     */
    private Motion settled(Motion motion) {
        return travelTicks >= WALK_HOLD || travelling ? motion : new Motion(0, 0);
    }

    private void publish(String id, Presentation result) {
        result.publish();
        var e = state.owner();
        long now = e.level().getGameTime();
        if (!e.level().isClientSide && !e.isBaby()) {
            // Rule 6: young-only clips (the cradle and brim play) never play on an adult, whichever source chose the clip.
            String chosen = e.getAnimationId();
            String allowed = BodyStateRules.eligibleClip(chosen, true, e.getVehicle() instanceof PlacedHatEntity,
                    ExpressionClips.hasClip(e.subspecies().assetId(), YukkuriAction.BOAT_DRIFT.id()));
            if (!allowed.equals(chosen)) {
                state.animation(YukkuriAction.byId(allowed).orElseThrow());
                GameplayLog.limited(e, "presentation", "young_only:" + chosen, 200,
                        "young_only clip={} shown={} adult=true", chosen, allowed);
            }
        }
        // A startled body flinches while its action holds still (YukkuriEntity#flinch); a reaction playing its own clip keeps it.
        if (!e.level().isClientSide && (id.startsWith("goal.") || id.startsWith("state.")) && e.motor().flinching()
                && e.reactionAction() == null && state.reactionMoment().isEmpty()) {
            state.animation(YukkuriAction.STARTLE);
            state.animationStart(e.motor().flinchStart());
        }
        publishMoment(id);
        String want = face(id);
        now = e.level().getGameTime();
        String clip = e.getAnimationId();
        // E3: a work clip (paddle, carry, dig...) keeps its own face; a passing smile rests while the work goes on.
        // A wary look_around likewise does not wear a lingering high-intensity joy face (i >= 3) not authored on it.
        if (!e.level().isClientSide && FaceRules.Mood.of(want) == FaceRules.Mood.JOY
                && (PresentationFit.work(PresentationFit.RULES, clip) || lookAroundSuppresses(e, clip, want, now))
                && !whyKind.equals("clip") && !suppressesClipFace(e, clip)) {
            want = ExpressionClips.sample(e.subspecies().assetId(), clip, Math.max(0, now - e.getAnimationStartTick()) / 20f,
                    StateOverrides.face("rest"));
            whyKind = "clip";
            whyId = clip;
        }
        String shown = e.level().isClientSide ? want : shown(id, want);
        lastWant = want;
        state.expression(shown);
        if (e.level().isClientSide) return;
        fit(e, shown);
        if (TraceRecorder.mode() != TraceRecorder.Mode.OFF) traceWhy(e, want, shown);
        e.predator().observeFace(shown);
        e.life().observeUrge(shown);
        e.status().sneeze().observeFace(shown);
        e.waterDistress().observePresentation(e.getAnimationId(), e.getAnimationStartTick(), shown);
        e.offering().observePresentation(e.getAnimationId(), shown);
        for (var beat = noted.peek(); beat != null && (!bridging || now - beat.at() >= BEAT_WAIT); beat = noted.peek()) {
            noted.poll();
            GameplayLog.event(e, "choreo", "beat={} face={} line={} {}", beat.name(), shown, beat.line(), beat.detail());
        }
        e.mind().feeling().observeActivity(id.equals(EMOTION_GOAL) ? e.getBehaviorId() : null);
        String behavior = e.family().laboring() || e.getBehaviorId().equals(Behaviors.POSTPARTUM) ? e.getBehaviorId() : null;
        if (behavior != null && (!behavior.equals(lastBirthBehavior) || !clip.equals(lastBirthClip)))
            GameplayLog.event(e, "family", "birth presentation source={} behavior={} clip={} delivery={} animationStart={} host={}",
                    id, behavior, clip, e.liveDeliveryTicks(), e.getAnimationStartTick(),
                    e.getVehicle() == null ? null : e.getVehicle().getUUID());
        lastBirthBehavior = behavior;
        lastBirthClip = clip;
        if (YukkuriConfig.SPEC.isLoaded() && YukkuriConfig.DEBUG_ENTITY_SAVE_VIEWS.get()) {
            lastSource = id;
            lastEntityTick = state.owner().tickCount;
            lastGameTick = state.owner().level().getGameTime();
        }
    }

    /**
     * The face published for {@code asked} (FaceRules): the face of an admitted beat (a row, a reaction or the hold it leaves) and a
     * physical takeover show as they are; any other face is kept within the body's mood (out of reach it falls to the nearest resting
     * face), a crossing first shows the plain bridge, a face that has begun to read keeps its floor and an eye that cannot jump passes its
     * bridge. Physical states and the takeover presenters of flight, shell, agitation and the water are exempt from the mood's reach; a
     * takeover may also cut the floor. A transition rule logs `[presentation] fit enforced`; a one-shot gesture started again too soon
     * keeps its finished pose.
     */
    private String shown(String source, String asked) {
        var e = state.owner();
        long now = e.level().getGameTime();
        boolean takeover = source.equals("water_distress")
                ? StateOverrides.bypass(StateOverrides.waterState(e.waterDistress().phase().name()))
                : StateOverrides.bypass(source);
        overrideNow = overrideNow || takeover;
        String clip = e.getAnimationId();
        // A body shivering with cold shows the cold on its trembling clip.
        boolean chilled = (clip.equals(YukkuriAction.TREMBLE.id()) || clip.equals(YukkuriAction.COLD_SHIVER.id())) && e.life().temperature().cold();
        if (chilled) overrideNow = true;
        // The history records the face the body really shows (a predator's puffed face is already its stare here), not the request.
        String want = e.visibleFace(chilled && !PresentationFit.fits(asked, clip) ? physical("chilled") : asked);
        String last = gate.lastFace();
        // A body that begins fleeing, hiding or cowering while holding an angry face drops the anger hold at once (HD-04).
        if (last != null && angerOnFlight(e, last) && !angerOnFlight(e, want)) overrideNow = true;
        // A smile from before does not carry over onto a work clip (E3) or a wary look_around (i >= 3): its own plain face starts as a new beat.
        boolean workStart = (PresentationFit.work(PresentationFit.RULES, clip) || lookAroundSuppresses(e, clip, last, now))
                && last != null && FaceRules.Mood.of(last) == FaceRules.Mood.JOY;
        // Only a moment whose own authored face is the one asked for starts a new beat; resuming an idle loop without one is no beat.
        String momentFace = e.getMomentId().isEmpty() ? ""
                : Moments.face(e.getMomentId(), Math.max(0, now - e.getAnimationStartTick()) / 20f, "");
        // A fighter answering a blow resumes its glare when the hurt flash ends. A bout has its own charge beats.
        boolean answering = !struckNow() && FaceRules.Mood.of(want) == FaceRules.Mood.ANGRY
                && tradingBlows(e) && lastWant.equals(StateOverrides.face("struck.wound"));
        // The face of a row or reaction (or the hold it leaves) was admitted before it started: it plays as authored.
        boolean beat = whyKind.equals("row") || whyKind.equals("reaction") || whyKind.equals("linger");
        // A new background event is a new beat (FACE-MOTION rule 2), so the longer hold of the face before it does not apply: a beat
        // waiting for its face, a moment's own authored face on its new clip (the dance's smile, not an idle loop resumed), a work
        // clip's start, a fighter's answer.
        boolean fresh = answering || beatPending()
                || momentFresh && want.equals(momentFace)
                || workStart;
        // A clip's or a moment row's authored face timeline is judged at its opening only; once its face shows it plays as authored.
        String timeline = whyKind.equals("clip") || whyKind.equals("moment") ? whyKind + ":" + whyId + ":" + e.getAnimationStartTick() : "";
        var shown = gate.show(want, new FaceRules.Ask(exempt || takeover, overrideNow, beat, fresh, timeline), now, e.mind().mood());
        if (!shown.detail().isEmpty())
            GameplayLog.limited(e, "presentation", "enforced:" + shown.rule() + ":" + want, 200, "fit enforced reason={} rule={} {}",
                    shown.rule(), PresentationFit.RULES.cites().get(shown.rule()), shown.detail());
        boolean leading = (whyKind.equals("row") || whyKind.equals("reaction") || whyKind.equals("linger")) && state.inLead();
        bridging = !shown.rule().isEmpty() || leading;
        var out = new java.util.ArrayList<PresentationFit.Misfit>(1);
        long start = e.getAnimationStartTick();
        long shownStart = fitWatch.repeatStart(PresentationFit.RULES, clip, start, now,
                YukkuriAction.byId(clip).map(YukkuriAction::durationTicks).orElse(0), out);
        if (shownStart != start) state.animationStart(shownStart);
        for (var misfit : out)
            GameplayLog.limited(e, "presentation", "enforced:" + misfit.key(), 200, "fit enforced {}", PresentationFit.line(PresentationFit.RULES, misfit));
        return shown.face();
    }

    // ==== fit and moments ====
    /** The `[presentation] fit` trace of the published face and clip (PresentationFit): its exclusivity and whether the clip carries it. */
    private void fit(YukkuriEntity e, String shown) {
        for (var misfit : fitWatch.observe(PresentationFit.RULES, shown, e.getAnimationId(), e.getAnimationStartTick(), e.assetId(), !e.isBaby()))
            GameplayLog.limited(e, "presentation", misfit.key(), 200, "fit {}", PresentationFit.line(PresentationFit.RULES, misfit));
    }

    /**
     * Records what picked the shown face when that changes (trace only). A mood face counts as the running course's stage while a course
     * runs short of its fading tail, else as the unease of the mind; a course face names its kind and stage. Only pure reads here: the
     * course's own face is not asked again (it reads who is in sight, which would refresh a clock behaviour also reads).
     */
    private void traceWhy(YukkuriEntity e, String want, String shown) {
        var feeling = e.mind().feeling();
        String kind = whyKind.equals("mood") ? (feeling.kind() != null && !feeling.fading() ? "course" : "mind") : whyKind;
        String id = kind.equals("course") ? feeling.kind().name().toLowerCase(Locale.ROOT) + "."
                + feeling.stage().name().toLowerCase(Locale.ROOT) : whyKind.equals("mood") ? "unease" : whyId;
        String key = kind + ':' + id + (want.equals(shown) ? "" : '>' + want);
        if (key.equals(tracedWhy)) return;
        tracedWhy = key;
        TraceRecorder.faceSource(e, kind, id, shown, want);
    }

    /** Names the source of the face being returned (see {@link #traceWhy}). */
    private String from(String kind, String id, String face) { whyKind = kind; whyId = id; return face; }

    /** The running reaction's face: the row a semantic performance selected, else the dialogue event the reaction was shown with. */
    private String reaction(String face) {
        String row = state.reactionMoment();
        return row.isEmpty() ? from("reaction", state.reactionEvent(), face) : from("row", row, face);
    }

    /** A physical state's own face: the table says whether it is exempt from the mood's reach. */
    private String physical(String state) { exempt = StateOverrides.bypass(state); return from("state", state, StateOverrides.face(state)); }

    /** A face value already chosen by the body (a taunt, a mind hold, a clip's authored span): exempt from the mood's reach. */
    private String physicalFace(String face) { exempt = true; return face; }

    /** A physical reflex (hit, pain, spice, chill, cough, spit): cuts across mood holds and cross-pole bridges immediately. */
    private String reflex(String state) { overrideNow = true; return physical(state); }

    /** As {@link #reflex(String)}, for an already resolved face value. */
    private String reflexFace(String face) { overrideNow = true; return physicalFace(face); }

    /** A physical discomfort while asleep keeps eyes shut (teary_sleep); awake, it breaks straight through as a reflex. */
    private String discomfort(YukkuriEntity e, String state) {
        return e.life().isSleeping() ? reflexFace(from("state", "sleep.teary", StateOverrides.face("sleep.teary"))) : reflex(state);
    }

    /** Whether an active semantic reaction row explicitly overrides its clip's default opening face. */
    private boolean rowOverridesClipFace(String clip) {
        String row = state.reactionMoment();
        if (row.isEmpty() || !clip.equals(Moments.clip(row))) return false;
        String face = Moments.face(row, Moments.lead(row) > 0 ? Moments.leadTicks(row) / 20f : 0, "");
        return !face.isEmpty() && !face.equals(StateOverrides.clipFace(clip));
    }

    /** The state of a body held in the hand with no answer showing: crying or pleading from a pet that dreads its owner, uneasy from a wary
     *  one, content from a trusting one that is calm, plain otherwise; a hand that is not its owner's is the strange hand it always was. */
    private static String carriedState(YukkuriEntity e) {
        var holder = e.operations().operator();
        String look = StateOverrides.carriedState(e.pet().ownedBy(holder), SocialDisposition.ownerDread(e, holder), e.mind().unease(), SocialDisposition.ownerTie(e));
        // The hand that has just squeezed it is not smiled at.
        return e.operations().squeezedInHand() && !look.equals("carried.plead") ? "carried.wary" : look;
    }

    /** The face of a state of the body (hunger, weakness), not of a feeling: its mood is the mood's own business (MindLife pulls). */
    private String baseline(String state) { return from("state", state, StateOverrides.face(state)); }

    private void publishMoment(String source) {
        var e = state.owner();
        String id = "";
        if ((source.startsWith("goal.") || source.startsWith("state.")) && state.requestedAction() == null
                && !e.operations().active()) {
            String candidate = Moments.select("groups", e.getBehaviorId(), EcologyPresentation.moment(e.getBehaviorId()));
            if (!candidate.equals("fallback_idle") && e.getAnimationId().equals(Moments.clip(candidate))) id = candidate;
            else if (state.reactionTicks() > 0) {
                String selected = state.reactionMoment();
                candidate = selected.isEmpty() ? Moments.select("reactions", state.reactionEvent(), "fallback_idle") : selected;
                if (!candidate.equals("fallback_idle") && e.getAnimationId().equals(Moments.clip(candidate))) id = candidate;
            }
        }
        boolean changed = !id.equals(e.getMomentId());
        e.setMoment(id);
        momentFresh = false;
        if (id.isEmpty()) return;
        long start = e.momentStart(id), now = e.level().getGameTime();
        // A lead can start on a clip already playing (even idle). The client samples the row on this same clock.
        if (start != e.getAnimationStartTick()) state.animationStart(start);
        momentFresh = changed && !Moments.face(id, Math.max(0, now - start) / 20f, "").isEmpty();
        var frame = Moments.frame(id, (now-start)/20f);
        var previous = Moments.frame(id, (now-start-1)/20f);
        if (changed || frame.index() != previous.index() || frame.start() != previous.start())
            MomentEffects.start(e, id, frame);
    }

    // ==== face precedence ====
    /** An admitted row keeps its lead and its clip's spans together. Standalone clips use the animation clock directly. */
    private String clipFace(String clip, long start) {
        var e = state.owner();
        String row = state.reactionMoment(), fallback = StateOverrides.clipFace(clip);
        long now = e.level().getGameTime();
        if (!row.isEmpty() && clip.equals(Moments.clip(row)))
            return from("row", row, Moments.clipFace(row, e.assetId(), Math.max(0, now - e.momentStart(row)), fallback));
        return from("clip", clip, ExpressionClips.sample(e.assetId(), clip, Math.max(0, now - start) / 20f, fallback));
    }

    /**
     * The one order in which the sources of a face compete, top to bottom; the first source with a face wins: a physical operation or
     * hold, a hit, the authored faces of a playing clip, a running reaction, dying, a taunt with its water, pain, an embrace, a lingering reaction face, water
     * distress, the emotion course or mind, what the body is doing (an activity), an aftermath, weakness, the resting face. A decorative
     * reaction (an ambient flourish) offers its face only while no activity face is declared (YukkuriEntity#showAmbient).
     */
    private String face(String source){
        var e=state.owner();
        exempt=false;overrideNow=false;
        // A stiff body keeps its frost-rimmed closed eyes whatever else paints a face.
        if(e.coldStiff()){clearPreemptionState();overrideNow=true;return physical("stiff");}
        // A broken (非油症) mind holds one face from onset to death, over every other source (a hold, a clip, a blow, pain, hunger, dying).
        if(e.mind().active()){clearPreemptionState();overrideNow=true;return physical("seizure");}
        // At the mercy of a hand that has hurt it nothing it is made to say or feel shows as anger: the face it has goes on (HeldPain).
        String answered=state.reactionFace();
        if(e.operations().squeezedInHand())answered=HeldPain.faceAtMercy(answered,lastWant);
        // A stroke is answered by the face of the body's answer to it (a penance's thanks, a step of its recovery ladder): the gate still watches it.
        // A carried body shows its answer to a stroke or a word the same way.
        if(e.operations().active()&&(e.operations().pose()==OperationLife.Pose.RUB||e.operations().pose()==OperationLife.Pose.LIFT)
                &&!answered.isEmpty())return reaction(answered);
        // A pinned body keeps its own pain, fear and sweetness faces through the normal arbiter (no forced closed-eye face).
        if(e.operations().active()&&e.operations().pose()!=OperationLife.Pose.PIN){
            clearPreemptionState();
            overrideNow=true;
            var pose=e.operations().pose();
            // A mouth its own filling is pressed into can show no other answer.
            String pressed=e.operations().pressedMouth();
            if(!pressed.isEmpty())return physical(pressed);
            // Squeezed in the hand it cries, but what is done to it there (a scold, a flick, its hat pulled off) shows its own answer.
            if(!answered.isEmpty()&&switch(pose){case FIXED,WRAPPED,HOOK,VIBRATE,BOX,GRIP,SLIDE->true;default->false;})return physicalFace(reaction(answered));
            return physical(switch(pose){
                // Held up in the hand it settles by what it feels toward the one holding it (the sudden lift is a short surprise reaction of its own).
                case LIFT->carriedState(e);
                // The still rump shown by a body that would not or could not dance: a hurt one cries through it, any other is shy.
                case RUMP->RumpDancer.hurting(e)?"operation.rump_hurting":"operation.rump_shy";
                default->StateOverrides.operationState(pose.name());
            });
        }
        // Held under a predator's wing, the body cries through the hold on the hold clock; no other face interrupts it.
        String pinnedState=pinnedState(e);
        if(!pinnedState.isEmpty()){clearPreemptionState();overrideNow=true;return physical(pinnedState);}
        // The instant of a hit: its own face over every reaction, effort, activity and state below (E12); stiff, broken, held and pinned bodies, above, keep theirs.
        boolean predatorPress = e.predator().pressingHunt();
        if(struckNow()&&!e.body().dying()){clearPreemptionState();overrideNow=true;return physical(struckWound&&!struckFierce&&!predatorPress?"struck.wound":"struck.knock");}
        String clip=e.getAnimationId();
        long start=e.getAnimationStartTick();
        // Tipped out of its upright stance (Action#tipped) the body wears the face of that, whatever it feels, says or suffers meanwhile.
        if(e.motor().tipped()>0&&!e.body().dying()&&clip.equals(e.motor().current().pose().clip())){
            overrideNow=true;
            String look=e.motor().current().look();
            return physicalFace(look.isEmpty()?clipFace(clip,start):from("clip",clip,look));
        }
        // While the pane squashes the face (the clip's own span) the press's look stands: no mood, line or resting face changes it.
        if(!e.body().dying()&&e.motor().current() instanceof GlassPress press&&clip.equals(GlassPress.CLIP)
                &&!ExpressionClips.sample(e.assetId(),clip,Math.max(0,e.level().getGameTime()-start)/20f,"").isEmpty()){
            overrideNow=true;
            return physicalFace(from("activity",GlassPress.LOOK,press.look()));
        }
        // A body out of breath mid-fight pants through its fighting face; only a body at rest from the fight gasps teary (HD-04).
        // Out of breath is a background state: a reaction the body is having (a fright, a blow, its hold after) shows over it and the pant comes back after.
        if (e.species().catchingBreath() && !e.isInWaterOrBubble() && !e.fighting() && !reacting(e) && !e.life().isSleeping()
                && (YukkuriAction.WATER_GASP.id().equals(clip) || e.predatorFlying() && e.species().sprintRequested()
                    || e.onGround() && YukkuriAction.RUN.id().equals(clip)))
            return breathless(e); // Out of breath is a background body state: it never repaints the fright, grief or joy the body is in.
        // The climax and its daze are the body's own state: their authored faces follow each other as drawn.
        if(YukkuriAction.sukkiri(clip)&&!e.body().dying()){overrideNow=true;
            return physicalFace(from("clip",clip,ExpressionClips.sukkiri(e.subspecies().assetId(),clip,Math.max(0,e.level().getGameTime()-start)/20f)));}
        // A labour is acted to its end with its own faces; in the rest after it something that happens still shows on her.
        if((BirthWay.labour(clip)||BirthWay.resting(clip)&&state.reactionFace().isEmpty())&&!e.body().dying()){
            overrideNow=true;
            return physicalFace(from("clip",clip,e.family().birthFace(ExpressionClips.sample(e.assetId(),clip,Math.max(0,e.level().getGameTime()-start)/20f,StateOverrides.face("rest")))));
        }
        // Coming out of the shell it peeks, looks to either side and breathes out as the clip draws it; while it shuts, the fright shows.
        if(e.shellRetraction().emerging()&&YukkuriAction.SHELL_RETRACT.id().equals(clip)&&!e.body().dying()){
            overrideNow=true;
            return physicalFace(from("clip",clip,ExpressionClips.sample(e.assetId(),clip,Math.max(0,e.level().getGameTime()-start)/20f,StateOverrides.face("shell"))));
        }
        // Two faces pressed together strain, whatever either feels.
        if(YukkuriAction.SUMO_SHOVE.id().equals(clip)&&!e.body().dying()){overrideNow=true;return physicalFace(clipFace(clip,start));}
        // Only ready and win lock the authored sumo face. The ready clip's playful grin is for the opening of a friendly sumo: in a
        // contest, and once shoves fall, the bout's own faces (focused, a glare, thrown off balance) outrank it.
        if(YukkuriAction.sumoFixedFace(clip)&&!e.body().dying()
                &&!(YukkuriAction.SUMO_READY.id().equals(clip)&&e.groupInteraction().inEarnest()))
            return comfort(e,from("clip",clip,ExpressionClips.sample(e.subspecies().assetId(),clip,Math.max(0,e.level().getGameTime()-start)/20f,StateOverrides.clipFace(clip))));
        if((YukkuriAction.COUGH_MUKYU.id().equals(clip) || YukkuriAction.SNEEZE_C.id().equals(clip) || YukkuriAction.STAMP.id().equals(clip))
                && !rowOverridesClipFace(clip)
                || (YukkuriAction.COLD_THAW.id().equals(clip) || YukkuriAction.COLD_CURL.id().equals(clip)) && !e.body().dying())
            return reflexFace(clipFace(clip, start));
        if(YukkuriAction.BOAT_CARGO_FETCH.id().equals(clip)&&!e.body().dying()){
            // Open mouth at the bite; after it the cheeks show what is really inside: two or more portions are the full-mouth face, one is a plain carry.
            long elapsed=Math.max(0,e.level().getGameTime()-start);
            boolean bitten=elapsed>=ClipMarkers.of(clip).ticks("bite",10);
            String face=bitten&&e.component(YukkuriComponents.MOUTH).isStashedFull()?StateOverrides.face("mouth.full")
                    :ExpressionClips.sample(e.subspecies().assetId(),clip,elapsed/20f,StateOverrides.clipFace(clip));
            return physicalFace(from("clip",clip,face));
        }
        if((YukkuriAction.REJECT_OR_SPIT.id().equals(clip)||YukkuriAction.SPIT_ALONE.id().equals(clip)) && !rowOverridesClipFace(clip))
            return reflexFace(clipFace(clip, start));
        if (clip.equals(e.life().braidMealClip()))
            return from("clip", clip, ExpressionClips.sample(e.assetId(), clip, (e.level().getGameTime()-start)/20f, StateOverrides.clipFace(clip)));
        // Active biting/chewing owns the mouth and face over lingering receipt or care-accept smiles (G1, E3);
        // physical states above (stiff, hit, pain, spicy, cough, spit) and swallow/after-meal reactions keep precedence.
        if (YukkuriAction.EAT.id().equals(clip) && (e.life().activeEatingMouth() || Behaviors.FAMILY_CHEW.equals(e.getBehaviorId()))) {
            String chew = !e.getMomentId().isEmpty()
                    ? Moments.face(e.getMomentId(), Math.max(0, e.level().getGameTime() - start) / 20f, "")
                    : ExpressionClips.sample(e.assetId(), clip, Math.max(0, e.level().getGameTime() - start) / 20f, StateOverrides.clipFace(clip));
            if (!chew.isEmpty()) return comfort(e, from(e.getMomentId().isEmpty() ? "clip" : "moment",
                    e.getMomentId().isEmpty() ? clip : e.getMomentId(), EcologyPresentation.expression(e, chew)));
        }
        if (clip.equals(Behaviors.BIN_SNIFF) && !rowOverridesClipFace(clip) || clip.equals(Behaviors.BIN_NOSE_IN) || clip.equals(YukkuriAction.BIN_NOSE_IN_TAIL.id()))
            return from("clip", clip, ExpressionClips.sample(e.assetId(), clip, (e.level().getGameTime()-start)/20f, StateOverrides.clipFace(clip)));
        if (HomeClaim.declaring(e) && clip.equals(e.reactionAction().id()))
            return clipFace(clip, start);
        var orphan = e.component(YukkuriComponents.ORPHAN);
        if (orphan.activePose()) {
            String forced = orphan.faceOverride();
            if (forced != null) return from("clip", clip, forced);
            String drawn = ExpressionClips.sample(e.assetId(), clip, Math.max(0, e.level().getGameTime() - start) / 20f, "");
            if (!drawn.isEmpty()) return from("clip", clip, drawn);
        }
        if(e.getBehaviorId().equals(Behaviors.ALICE_WATCH)||e.getBehaviorId().equals(Behaviors.ALICE_APPROACH))return from("activity",e.getBehaviorId(),e.getExpressionId());
        // F14 self-offering GIVE / dedicate(): stat-chosen moment row is the single face authority, exempt from FaceRules and overriding poison/hurt/dying.
        if (Behaviors.SELF_OFFER_GIVE.equals(e.getBehaviorId()))
            return physicalFace(from("row", e.offering().giveMoment(),
                    Moments.face(e.offering().giveMoment(), Math.max(0, e.level().getGameTime() - start) / 20f, e.offering().giveStartFace())));
        long nowTick = e.level().getGameTime();
        if (nowTick < leavingUntil && !leavingFace.isEmpty() && !e.body().dying() && !source.equals("panic") && !source.equals("water_distress")) {
            exempt = true;
            return from("state", "leaving", leavingFace);
        }
        String reaction=state.reactionFace();
        boolean reflex=state.reactionReflex();
        if(!reaction.isEmpty()&&!angerOnFlight(e,reaction)&&!distressOnHunt(e,reaction)&&!joyOnDiscomfort(e,reaction,reflex))
            return reflex?physicalFace(reaction(reaction)):comfort(e,reaction(reaction));
        if(e.body().dying()){clearPreemptionState();overrideNow=true;return physical("death");}
        // Out of breath after an effort (motor Breathe) it pants, whatever it feels about it.
        if(YukkuriAction.CATCH_BREATH.id().equals(clip))return physicalFace(from("clip",clip,Breathe.face(e)));
        String taunt=e.mind().tauntLeakFace();
        if(!taunt.isEmpty())return reflexFace(from("leak","",taunt));
        // Pain outranks the chase, but a body fighting on through one light wound keeps its fighting face (HD-04).
        // A predator still pressing its hunt keeps its hunting face instead of crying (play-1227 mark #4).
        var condition = e.body().condition();
        if (condition.needsPainExpression() && !e.fightsOn() && !e.predator().pressingHunt()) {
            // A fierce body sitting out its anger bears a closed light wound (a dent, a small cut: no open or deep wound) with lowered
            // brows; tears wait for a fresh hit or an open wound (E1, T5).
            if (!e.life().isSleeping() && !e.fleeing() && condition.burns() == 0 && e.body().openWoundSeverity() == 0
                    && e.body().coreIntact() && e.body().healthRatio() > PeerDefense.FLEE_HEALTH) {
                String ache = e.mind().feeling().angryAcheFace();
                var traits = e.life().personality().temperament();
                if (ache != null && (traits.is(Gate.HARSH) || traits.is(Gate.BOLD)))
                    return reflexFace(from("state", "pain", ache));
            }
            return discomfort(e, "pain");
        }
        if(e.life().spicyTicks()>0)return discomfort(e, "spicy");
        // A body chilled through shivers in its face from the second half of its exposure on, until it curls and freezes (T2).
        if(e.life().temperature().shivering())return discomfort(e, "chilled");
        // Parent and young held together: the embrace leads both from their tears to rest as drawn, over the low they are still in; a word
        // said into it brings its own face.
        if(clip.equals(e.woundComfort().embraceClip())){
            String said=e.woundComfort().activityFace();
            return comfort(e,said.isEmpty()?physicalFace(clipFace(clip,start)):from("activity",e.getBehaviorId(),said));
        }
        // One in a care act shows the face of what its mouth and body are doing in it: licking, a small open mouth that gives or takes.
        var act = e.careApproach().shown();
        if (act != null && clip.equals(act.clip())) return comfort(e, physicalFace(clipFace(clip, start)));
        String linger=state.lingerFace();
        if(!linger.isEmpty()&&!angerOnFlight(e,linger)&&!distressOnHunt(e,linger)&&!joyOnDiscomfort(e,linger,false))return comfort(e,from("linger",state.reactionEvent(),linger));
        if (source.equals("water_distress")) {
            var phase = e.waterDistress().airbornePlunge() ? WaterDistress.Phase.IMPACT : e.waterDistress().phase();
            String water = StateOverrides.waterState(phase.name());
            String waterFace = StateOverrides.waterFace(e.profile().aquatic(), phase.name(), e.waterDistress().startled());
            if (e.profile().aquatic() || suppressesClipFace(e, clip)) return from("state", water, waterFace);
            return from("state", water, ExpressionClips.sample(e.subspecies().assetId(), clip,
                    Math.max(0, e.level().getGameTime() - start) / 20f, waterFace));
        }
        // The published emotion row, cover-hide peek cycle and the last frame of a flight precede the drain, weakness and resting faces.
        if (!source.equals(EMOTION_GOAL) && !source.equals("panic") && !Behaviors.COVER_HIDE.equals(e.getBehaviorId())
                && !e.predator().pressingHunt()) {
            String rest = StateOverrides.face("rest");
            String mood = e.mind().face(rest);
            if (!mood.equals(rest) && !angerOnFlight(e, mood)) return comfort(e, from("mood", "", mood));
        }
        // What the body is doing right now keeps its own face; hunger, tiredness and mild injury do not repaint it.
        if (e.life().grippingFood()) return physical("mouth.grip");
        String activity = e.activityFace();
        if (!activity.isEmpty() && !angerOnFlight(e, activity)) {
            // A predator on a hunt or feed beat keeps its own face; feed beats override a prior meal/finish smile held by T3.
            if (e.predator().hunting()) {
                exempt = true;
                if (Behaviors.PREDATOR_FEED.equals(e.predator().activity())) overrideNow = true;
            }
            return comfort(e, from("activity", e.getBehaviorId(), activity));
        }
        // Danger and contact keep their reaction faces; ordinary clips use the existing dry presets.
        // A drained body still chews its meal: the drain shows in its posture, the meal in its face.
        if(e.aftermathDrain()>0&&e.life().mealTicks()==0)switch(e.getBehaviorId()) {
            case Behaviors.FLEE, Behaviors.BOAT_ALARM_WAIT, Behaviors.ESCAPE_WATER, Behaviors.HAT_SLIPPING, Behaviors.SHELL_RETRACT,
                 Behaviors.PAIRING, Behaviors.HEAT_RELIEF, Behaviors.ALICE_ACT, Behaviors.RAPEM_HELD -> {}
            default -> { return baseline(e.life().isSleeping()?"sleep.teary":"aftermath.teary"); }
        }
        if(!source.equals("panic")&&(e.body().weak()||e.settlement().society().dejected()))return baseline(e.life().isSleeping()?"sleep.teary":"weak");
        // A predator's hunger and fatigue are the hunt's own drivers, never tears (PredatorLife#huntFace); only real exhaustion drowses it.
        if (!source.equals("panic") && !e.life().isSleeping() && e.life().weakness() >= YukkuriLife.WEAKNESS_WARNING
                && (e.life().energy() <= 25 || !e.getVariant().isPredator())) return baseline(weaknessBaseline(e));
        switch(e.getBehaviorId()){
            case Behaviors.TOILET,Behaviors.GROUND_TOILET,Behaviors.BOAT_TOILET,Behaviors.TOILET_ACCIDENT,
                 Behaviors.FIRST_TOILET_WAIT->{clip=e.getBehaviorId();start=e.getBehaviorStartTick();}
        }
        if (!e.getMomentId().isEmpty() && clip.equals(e.getAnimationId())) {
            String selected = Moments.face(e.getMomentId(), (e.level().getGameTime()-e.getAnimationStartTick())/20f, "");
            if (!selected.isEmpty()) return comfort(e, from("moment", e.getMomentId(), EcologyPresentation.expression(e, selected)));
        }
        // A fading course is only the quiet background: a row or clip that paints a face of its own keeps it.
        String quiet = e.mind().fadingFace();
        boolean course = quiet != null;
        if (!course) quiet = e.family().missingFace();
        String row = angerOnFlight(e, e.getExpressionId()) ? StateOverrides.face("rest") : e.getExpressionId();
        boolean fades = quiet != null && row.equals(StateOverrides.face("rest"));
        String fallback = fades ? quiet : row;
        String sampled = source.equals("panic") || suppressesClipFace(e, clip) ? fallback
                : ExpressionClips.sample(e.subspecies().assetId(), clip, Math.max(0, e.level().getGameTime() - start) / 20f, fallback);
        String shown = !sampled.equals(fallback) ? from("clip", clip, sampled)
                : fades ? from(course ? "course" : "activity", course ? "" : "search.walk", sampled) : from("presenter", e.getBehaviorId(), sampled);
        return comfort(e, shown);
    }

    /**
     * Rule 3: the baseline face of a weak body past the warning band: drowsy at low energy, tearful only for a real hurt (health),
     * else a dry tired face - fatigue, wetness or hunger alone never bring tears (E1, E5). The single map for every body, also read
     * by the hunger activity face.
     */
    public static String weaknessBaseline(YukkuriEntity e) {
        return BodyStateRules.weaknessState(e.life().energy() <= 25, e.body().healthRatio() < .85f);
    }

    /** Rule 1: a body wet in rain past its tolerance, actually cold or frightened lets no comfort face (joy) paint over its state. */
    public static boolean comfortBlocked(YukkuriEntity e) {
        return !exposureBand(e).isEmpty();
    }

    /** Wet in rain past this body's own tolerance, or panicking/in active terror (not fading). */
    public static boolean inDanger(YukkuriEntity e) {
        return soaked(e) || frightened(e);
    }

    /** Wet in rain past this body's own tolerance. */
    private static boolean soaked(YukkuriEntity e) {
        return e.life().rainOnBody() && e.life().wetPastTolerance();
    }

    private static boolean frightened(YukkuriEntity e) {
        var feeling = e.mind().feeling();
        return e.isPanicking() || feeling.kind() == EmotionCourse.Kind.TERROR && !feeling.fading();
    }

    /** The stat and age band of the exposure state of a body ("" when it is comfortable): bold adult endures, cold shivers, young/timid/frightened are afraid, others only look concerned. */
    private static String exposureBand(YukkuriEntity e) {
        var personality = e.life().personality();
        return BodyStateRules.exposureBand(!e.isBaby(), personality.boldness(), personality.temperament().is(Gate.TIMID),
                e.life().temperature().cold(), soaked(e), frightened(e));
    }

    /**
     * Rule 1: body state outranks comfort (G1). A comfort face about to be shown by an activity, course, row, clip or the presenter
     * (a smile, and while the body is in danger also a plain or work face) is replaced by the body's exposure face while it is
     * wet in rain past its tolerance, cold or frightened. Rain is deadly to a yukkuri: a paddler or a porter in it shows it
     * instead of its calm work face; cold alone only drives out smiles. Fighting and hits already sit above this.
     */
    private String comfort(YukkuriEntity e, String face) {
        if (face.isEmpty() || e.fighting() || e.fightsOn() || e.predator().pressingHunt()) return face;
        boolean danger = soaked(e) || frightened(e);
        if (!(FaceRules.Mood.of(face) == FaceRules.Mood.JOY || danger && BodyStateRules.calm(face))) return face;
        String band = exposureBand(e);
        if (band.isEmpty()) return face;
        // Rain exposure (non-reflex urgent danger) waits briefly for a clip seam before ending a running performance with a short leaving face.
        if (soaked(e) && !frightened(e) && activePerformance()
                && FaceRules.preempts(false, true, true, false, state.reactionTicks()) == FaceRules.Takeover.AT_SEAM) {
            long now = e.level().getGameTime();
            long started = state.reactionStartedAt();
            if (seamForReaction != started) {
                seamForReaction = started;
                seamWaitStart = now;
            }
            int clipTicks = e.reactionAction() != null ? e.reactionAction().durationTicks() : 0;
            if (!FaceRules.seamReady(Math.max(0, now - started), clipTicks, state.reactionTicks(), Math.max(0, now - seamWaitStart)))
                return face;
            seamForReaction = -1;
            seamWaitStart = -1;
            leavingFace = FaceRules.leaveFace(face);
            leavingUntil = now + FaceRules.LEAVE_FACE_TICKS;
            e.cancelReaction();
            exempt = true;
            return from("state", "leaving", leavingFace);
        }
        if (danger) clearPreemptionState();
        // The exposure face is the body's danger itself, not a feeling waiting on the mood (rain is deadly): it overrides comfort immediately.
        exempt = true;
        if (danger) overrideNow = true;
        return from("state", "exposure.damp", StateOverrides.activity("exposure.damp", band));
    }

    /**
     * The face of a body out of breath: the pant is a background body state, so the face it wears is the one its current feeling
     * already gives it (a frightened runner gasps on its panic or terror face, a mourner on its sorrow), and a body feeling nothing
     * keeps the mouth's own grip while it carries, else pants as spent as it is ({@link Breathe#face}). The work face is never a fallback (E3): it stays with the body that really exerts itself. A fleeing body keeps its
     * fright over an angry look (HD-04).
     */
    private String breathless(YukkuriEntity e) {
        if (e.isPanicking()) return from("state", "panic", e.panicFace());
        String mood = e.mind().feeling().moodFace();
        if (mood != null && !angerOnFlight(e, mood)) return comfort(e, from("mood", "", mood));
        if (e.life().grippingFood()) return physical("mouth.grip");
        // A calm band member out of breath keeps its rough look: fatigue alone never pulls it into a crying face (E1/E5).
        String rest = BanditLook.restCondition(e);
        if (rest != null) return physicalFace(from("activity", e.getBehaviorId(), EcologyPresentation.bandRestFace(e)));
        exempt = StateOverrides.bypass("breathless");
        return from("state", "breathless", Breathe.face(e));
    }

    /** A real blow from the opponent this body is still fighting (peer, person, or predator), never a contest shove or unrelated damage. */
    private static boolean tradingBlows(YukkuriEntity e) {
        var opponent = e.fightingOpponent();
        if (opponent == null || e.groupInteraction().contestRival() != null) return false;
        var source = e.getLastDamageSource();
        return source != null && source.getEntity() != null && opponent.equals(source.getEntity().getUUID());
    }

    /** Whether a reaction face (or the hold it leaves) is what the body shows now, over any background state of the body. */
    private boolean reacting(YukkuriEntity e) {
        String face = state.reactionFace().isEmpty() ? state.lingerFace() : state.reactionFace();
        boolean reflex = !state.reactionFace().isEmpty() && state.reactionReflex();
        return !face.isEmpty() && !angerOnFlight(e, face) && !distressOnHunt(e, face) && !joyOnDiscomfort(e, face, reflex);
    }

    /** A body bolting, hiding or cowering never wears an angry face (HD-04): a held angry-stare or puff beat yields to the fright. */
    private static boolean angerOnFlight(YukkuriEntity e,String face){
        return (e.fleeing()||Behaviors.THREAT_HIDE.equals(e.getBehaviorId())||YukkuriAction.COWER.id().equals(e.getAnimationId()))
                &&FaceRules.Mood.of(face)==FaceRules.Mood.ANGRY;
    }

    /** A body actively in pain (not fighting on or pressing a hunt) or suffering spice never wears a non-reflex joy reaction or linger. */
    private static boolean joyOnDiscomfort(YukkuriEntity e, String face, boolean reflex) {
        return FaceRules.blocksJoyOnDiscomfort(reflex, e.life().spicyTicks() > 0, e.body().condition().needsPainExpression(),
                e.fightsOn(), e.predator().pressingHunt(), face);
    }

    /** A predator pressing a hunt, dive or search never wears a crying or frightened face over its hunting face. */
    private static boolean distressOnHunt(YukkuriEntity e, String face) {
        if (!e.predator().pressingHunt()) return false;
        var mood = FaceRules.Mood.of(face);
        return mood == FaceRules.Mood.SAD || mood == FaceRules.Mood.FEAR || mood == FaceRules.Mood.BITTERSWEET
                || face.contains("cry") || face.contains("teary");
    }

    /**
     * Never re-runs a source. A skipped/dead tick cannot report an old winner as current.
     * For ordinary rows Source names the behavior provider; command/flight can still override its action.
     */
    public CompoundTag debugSnapshot() {
        var tag = new CompoundTag();
        boolean current = lastSource != null && lastEntityTick == state.owner().tickCount
                && lastGameTick == state.owner().level().getGameTime();
        tag.putBoolean("Current", current);
        if (lastSource != null) {
            tag.putString("LastSource", lastSource);
            tag.putLong("LastTick", lastGameTick);
        }
        if (current) tag.putString("Source", lastSource);
        tag.putString("Moment", state.owner().getMomentId());
        return tag;
    }

    // ==== ordinary layers ====
    /** Pure precedence of the persistent non-goal layers in {@link #presentOrdinary}: cold-stiff, thaw, water, then broken mind. */
    enum PersistentLayer {
        COLD_STIFF, COLD_THAW, WATER, MIND, NONE;

        static PersistentLayer select(boolean coldStiff, boolean thawingPose, boolean inWater,
                                      boolean onFire, boolean dying, boolean mindGoalRunning, boolean mindActive) {
            if (coldStiff) return COLD_STIFF;
            if (thawingPose && !inWater && !onFire && !dying) return COLD_THAW;
            if (inWater) return WATER;
            if (!mindGoalRunning && mindActive) return MIND;
            return NONE;
        }
    }

    /**
     * Keep independent physiology/contact alive when no corresponding Goal owns it. In particular,
     * Life.stopGoal clears its task but leaves a real meal, and Family.stop clears its task while
     * birth, hat motion, flight and delivery comfort continue on their own clocks.
     * These layers keep water above illness so a broken body in water keeps its water clip rather
     * than seizing (seizures resume on land): water, illness, life, family. A planned route
     * is not a continuing pose (Life.plan can even prepare a family task before its Goal starts).
     * Goal candidates follow; only the final family/newborn fallback is unconditional.
     */
    private void presentOrdinary(Motion motion) {
        var e = state.owner();
        var running = state.runningGoals(); // Exactly one snapshot; never ask canUse/continue/plan here.
        switch (PersistentLayer.select(e.coldStiff(), e.life().temperature().thawingPose(), e.inHostileWater(),
                e.isOnFire(), e.body().dying(), running.contains(PresentationGoals.MIND), e.mind().active())) {
            // Frozen stiff by the cold: nothing else of the body is running; hold the rigid curled pose inside the ice shell.
            case COLD_STIFF -> { publishOrdinary("state.cold_stiff", motion, Behaviors.COLD_STIFF, Actions.ORDINARY); return; }
            // Post-thaw recovery performance (still yields to walk/panic/water/fire/dying).
            case COLD_THAW -> { publishOrdinary("state.cold_thaw", motion, Behaviors.COLD_THAW, Actions.ORDINARY); return; }
            case WATER -> { publishOrdinary("state.water", motion, Behaviors.ESCAPE_WATER, Actions.ORDINARY); return; }
            case MIND -> { publishOrdinary("state.mind", motion, e.mind().activity(), Actions.ORDINARY); return; }
            case NONE -> {}
        }
        if (e.offering().giving()) {
            publishOrdinary("state.self_offering", motion, Behaviors.SELF_OFFER_GIVE, Actions.ORDINARY);
            return;
        }
        if (e.life().mealTicks() > 0) {
            publishOrdinary("state.meal", motion, e.life().activity(), Actions.ORDINARY);
            return;
        }
        if (!running.contains(PresentationGoals.LIFE)) {
            String behavior = e.life().activity();
            if (continuingLifePose(behavior)) {
                publishOrdinary("state.life", motion, behavior, Actions.ORDINARY);
                return;
            }
        }
        if (!running.contains(PresentationGoals.FAMILY) && e.family().active()) {
            String behavior = e.family().activity();
            if (continuingFamilyPose(e, behavior)) {
                publishOrdinary("state.family", motion, behavior, Actions.ORDINARY);
                return;
            }
        }
        if (ParentCarry.hidingBesideParent(e)) {
            publishOrdinary("state.cover_hide", motion,
                    ParentCarry.hidingInCoverBesideParent(e) ? Behaviors.COVER_HIDE : Behaviors.THREAT_HIDE, Actions.ORDINARY);
            return;
        }
        for (var candidate : running.candidates()) {
            String behavior = candidate.activity().get(); // At most once, in the final sorted order.
            if (behavior == null) continue;
            publishOrdinary("goal." + candidate.source().id(), motion, behavior, candidate.source().actions());
            return;
        }
        publishOrdinary("state.family_fallback", motion, e.family().activity(), Actions.ORDINARY);
    }

    private static boolean continuingLifePose(String behavior) {
        return switch (behavior) {
            case Behaviors.SLEEP_ENTER, Behaviors.SLEEP, Behaviors.WAKE, Behaviors.DRINK,
                    Behaviors.TOILET, Behaviors.GROUND_TOILET, Behaviors.TOILET_ACCIDENT -> true;
            default -> false;
        };
    }

    private static boolean continuingFamilyPose(YukkuriEntity e, String behavior) {
        if (e.family().flying() || e.family().awaitingLanding()
                || e.family().careChewTicks() > 0 || e.careApproach().acting()) return true;
        if ((behavior.equals(Behaviors.PAIRING) || behavior.equals(Behaviors.PAIRING_ACCEPT))
                && e.family().courtAnimationStart() >= 0) return true;
        return switch (behavior) {
            case Behaviors.LABOR, Behaviors.POSTPARTUM, Behaviors.NUZZLE,
                    Behaviors.HAT_OFF, Behaviors.HAT_ON, Behaviors.HAT_ON_TOSS, Behaviors.HAT_OFF_SELF, Behaviors.HAT_ON_SELF,
                    Behaviors.HAT_OFF_AQ, Behaviors.HAT_ON_AQ, Behaviors.HAT_OFF_SELF_AQ, Behaviors.HAT_ON_SELF_AQ,
                    Behaviors.HAT_HOLD, Behaviors.HAT_HOLD_AQ -> true;
            default -> false;
        };
    }

    private void publishOrdinary(String id, Motion motion, String behavior, Actions actions) {
        publish(id, new Presentation(() -> ordinary(state, motion, behavior, actions)));
    }

    // ==== distress and panic ====
    private static YukkuriAction waterStruggle(YukkuriEntity e) {
        return e.waterDistress().tailFlail() ? YukkuriAction.WATER_STRUGGLE_TAIL : YukkuriAction.WATER_STRUGGLE;
    }

    private static Presentation waterDistress(PresentationAccess state, Motion m) {
        var e = state.owner();
        return new Presentation(() -> {
            // The water clock still records immersion and damage. A returning flier uses its real wings,
            // not the generic swimmer's hand bones (which are a predator's side locks).
            if (presentPredatorFlight(state)) { state.expression(StateOverrides.face("water.flight")); return; }
            boolean airborne = e.waterDistress().airbornePlunge();
            String distress = airborne ? Behaviors.HAT_SLIPPING : e.waterDistress().activity();
            state.behavior(distress);
            // A running water action (righting, climbing) shows its own clip from its phase; otherwise the distress phase's clip.
            var pose = actionPose(e);
            var impact = e.waterDistress().impactClip();
            boolean customImpact = impact != YukkuriAction.WATER_PLUNGE
                    && (airborne || e.waterDistress().phase() == WaterDistress.Phase.IMPACT);
            state.animation(pose != null ? pose.action()
                    : customImpact ? impact
                    : distress.equals(Behaviors.WATER_STRUGGLE) ? waterStruggle(e) : EcologyPresentation.action(distress));
            state.animationStart(pose != null ? pose.startTick() : e.waterDistressStartTick());
            var phase = airborne ? WaterDistress.Phase.IMPACT : e.waterDistress().phase();
            state.expression(StateOverrides.waterFace(e.profile().aquatic(), phase.name(), e.waterDistress().startled()));
            return;
        });
    }

    /** The state of a body in a predator's pin or in its play hold: the closed-eye impact bridges the first half second
     *  (no eye jump from a running cry), then one pin cry is held through the whole repetitive struggle; "" when free. */
    public static String pinnedState(YukkuriEntity e) {
        float held = Pin.heldTicks(e);
        if (held < 0) held = ParentCarry.predatorHeldTicks(e);
        return StateOverrides.pinnedState(held);
    }

    private Presentation panic(PresentationAccess state, int panicTicks, Motion m) {
        var e = state.owner();
        return new Presentation(() -> {
            // The panic owns nothing under a predator's hold: the body strains in place instead of running.
            String pinned = pinnedState(e);
            if (!pinned.isEmpty()) {
                state.animation(YukkuriAction.byId(StateOverrides.clip(pinned)).orElseThrow());
                state.expression(StateOverrides.face(pinned));
                state.behavior(Behaviors.FLEE);
                return;
            }
            if (presentPredatorFlight(state)) { state.expression(StateOverrides.face("panic.flight")); return; }
            var seal = e.status().reactions().threat().seal();
            if (seal.pressing() && seal.finishingThreatSeal()) {
                state.animation(EcologyPresentation.action(Behaviors.NEST_PRESS));
                state.behavior(Behaviors.NEST_PRESS);
                return;
            }
            boolean shell = e.shellRetraction().active();
            if (!shell && !e.inHostileWater() && e.status().reactions().threat().cornered(e.getLastHurtByMob())) {
                state.behavior(Behaviors.THREAT_HIDE);
                state.animation(EcologyPresentation.action(Behaviors.THREAT_HIDE));
                state.expression(StateOverrides.face("panic.cornered"));
                return;
            }
            if (!shell) {
                boolean water = e.inHostileWater();
                // An action that owns the body (a Grab lifting the young onto the brim, a climb) plays its own authored clip from
                // its clock; the fright still sets the behaviour and the face below. In water the struggle clip stays the panic's.
                var pose = water ? null : actionPose(e);
                YukkuriAction walkClip = e.isCrawling() && (e.body().weak() || e.body().footBurned()) ? YukkuriAction.WEAK_CRAWL
                        : BodyAbility.frail(e) && !BodyAbility.runsOnAdrenaline(e) ? YukkuriAction.FRAIL_WALK
                        : e.runningGait(Behaviors.FLEE) ? YukkuriAction.RUN : YukkuriAction.WADDLE;
                boolean carried = e.isPassenger() || Pin.heldTicks(e) >= 0 || ParentCarry.predatorHeldTicks(e) >= 0;
                boolean hasMove = GaitHysteresis.isMoving(m.distanceSquared(), walkClip.id());
                boolean showingWalk = isWalkGait(e.getAnimationId());
                boolean airborneStep = showingWalk && !e.onGround() && !water && !carried && hasMove && stillTicks < GaitHysteresis.STOP_TICKS;
                boolean panicMoving = hasMove && e.onGround();
                boolean showPanicWalk = GaitHysteresis.chooseWalk(panicMoving || airborneStep, showingWalk, stillTicks, travelling, carried, water, false)
                        && (e.onGround() || airborneStep);
                YukkuriAction panicAction = pose != null ? pose.action()
                        : water ? waterStruggle(e)
                        : e.onGround() && e.species().catchingBreath() && !hasMove
                        ? EcologyPresentation.catchBreath(e) : panicTicks > 100 || e.heeding() ? YukkuriAction.STARTLE
                        : showPanicWalk ? walkClip
                        : EcologyPresentation.action(Behaviors.THREAT_HIDE);
                if (pose == null && !water && showPanicWalk)
                    panicAction = heldGait(e, panicAction, panicMoving);
                state.animation(panicAction);
                if (pose != null) state.animationStart(pose.startTick());
            }
            // The frame retains the pre-decrement count used to choose the clip.
            state.expression(e.panicFace());
            state.behavior(e.inHostileWater() ? Behaviors.ESCAPE_WATER : shell ? Behaviors.SHELL_RETRACT : Behaviors.FLEE);
            return;
        });
    }

    private static boolean presentPredatorFlight(PresentationAccess state) {
        var e = state.owner();
        if (!e.predatorFlying()) return false;
        String animation = e.predator().animation();
        if (animation == null) return false;
        state.behavior(e.predator().activity());
        if (!e.getAnimationId().equals(animation)) { state.animationId(animation); state.animationStart(e.level().getGameTime()); }
        return true;
    }

    private static Presentation shell(PresentationAccess state, Motion m) {
        var e = state.owner();
        return new Presentation(() -> {
            // Keep the animation/start already sampled by ShellRetraction.tick.
            state.expression(StateOverrides.face("shell"));state.behavior(Behaviors.SHELL_RETRACT);return;
        });
    }

    private static Presentation agitation(PresentationAccess state, Motion m) {
        var e = state.owner();
        return new Presentation(() -> {
            state.behavior(e.agitation().activity());
            var action=e.agitation().action();
            var motion=actionPose(e);
            if(YukkuriAction.sukkiri(action.id())){
                state.animation(action);
                state.animationStart(e.agitation().presentationStart());
            }else if(motion!=null){
                state.animation(motion.action());
                state.animationStart(motion.startTick());
            }else if(e.agitation().hunting()&&GaitHysteresis.isMoving(m.distanceSquared(), YukkuriAction.WADDLE.id())){
                state.animation(YukkuriAction.SUKKIRI_ALICE_CHASE);
                state.animationStart(e.agitation().presentationStart());
            }else{
                String agWalk = gaitClip(e);
                state.animation(!e.agitation().hunting()&&GaitHysteresis.isMoving(m.distanceSquared(), agWalk)&&!e.agitation().poseLocked()
                        ? YukkuriAction.byId(agWalk).orElse(YukkuriAction.WADDLE) : action);
            }
            state.expression(e.agitation().expression());
            return;
        });
    }

    // ==== ordinary performance ====
    /** One common action/start/expression tail for the selected ordinary behavior. */
    private void ordinary(PresentationAccess state, Motion m, String behavior, Actions actions) {
        var e = state.owner();
        var court=state.requestedAction()==null&&behavior.equals(Behaviors.PAIRING)?e.family().courtContactAction():null;
        // Contact locks its clip to the real shared clock. Commands retain their own pose.
        var pose = court!=null?new ActionPose(court,e.family().courtAnimationStart()):state.requestedAction()==null?actionPose(e):null;
        if (pose == null && state.requestedAction() == null) {
            var braid = switch (e.life().braidMealClip()) {
                case Behaviors.BRAID_EAT -> YukkuriAction.BRAID_EAT;
                case Behaviors.BRAID_EAT_BIN -> YukkuriAction.BRAID_EAT_BIN;
                default -> null;
            };
            if (braid != null) pose = new ActionPose(braid, e.life().braidMealStart());
        }
        if (state.requestedAction() == null && e.isPassenger() && e.social().greeting()
                && (e.motor().current() == null || e.motor().current().interruptible()))
            pose = new ActionPose(YukkuriAction.GREET, e.social().greetStart());
        // A contest's own beats (the puff, the ram, the bow, the sulk) are the clip the bout declared; the group rows cover every
        // other group interaction and the bouts with no declared action.
        YukkuriAction contested = actions == Actions.GROUP ? e.groupInteraction().contestPose() : null;
        YukkuriAction groupBase = actions == Actions.GROUP ? EcologyPresentation.group(behavior) : null;
        YukkuriAction stationary = contested != null ? contested
                : actions == Actions.GROUP ? (e.reactionAction() != null && groupBase == YukkuriAction.IDLE ? e.reactionAction() : groupBase)
                : stationaryAction(state, behavior, actions);
        // Decide walk/idle by real horizontal displacement (GaitHysteresis.isMoving): sub-pixel drift and wall-scrape never keep a
        // walk clip alive; a walk already showing bridges a brief stop (STOP_TICKS) or pause with its way in hand (PAUSE_TICKS).
        // A facility movement is not the body's walk: the facility's declared behaviour keeps its own clip for the whole movement.
        String walkId = walking(e, behavior).id();
        boolean hasMove = GaitHysteresis.isMoving(m.distanceSquared(), walkId);
        boolean carried = e.isPassenger() || Pin.heldTicks(e) >= 0 || ParentCarry.predatorHeldTicks(e) >= 0;
        boolean inWater = e.inHostileWater();
        boolean showingWalk = isWalkGait(e.getAnimationId());
        boolean airborneStep = showingWalk && !e.onGround() && !inWater && !carried
                && hasMove && stillTicks < GaitHysteresis.STOP_TICKS;
        boolean movingHere = hasMove && e.onGround()
                && (showingWalk || travelTicks >= WALK_HOLD || !GaitHysteresis.waitsToWalk(e.getAnimationId()));
        boolean pauseAllowed = stationary == e.mind().feeling().idle()
                || e.reactionAction() != stationary && GaitHysteresis.yieldsToPause(stationary.id());
        boolean stopWalk = GaitHysteresis.chooseWalk(false, showingWalk, stillTicks, travelling, carried, inWater, false)
                && pauseAllowed && (e.onGround() || airborneStep);
        boolean showWalk = !e.coldStiff() && !e.life().isSleeping() && !e.playLife().inFacilityMovement()
                && !e.component(YukkuriComponents.BODY_ROLL).tumbling()
                && e.reactionAction() != YukkuriAction.LUNGE_RAM
                && !carried && !inWater && (
                movingHere || airborneStep || stopWalk);
        YukkuriAction action = state.requestedAction() != null ? state.requestedAction()
                : pose != null ? pose.action()
                : HomeClaim.declaring(e) ? e.reactionAction()
                : e.getVehicle() instanceof PlacedHatEntity placed ? hatRiderAction(state, placed, behavior)
                : inWater ? waterStruggle(e)
                // The winner of a bout stands in its pose for its whole length.
                : e.reactionAction() != null && e.reactionAction().sumoEnd() && !e.life().isSleeping() ? e.reactionAction()
                // The exhaustion gasp clip belongs to a threat retreat still trying to get away (panic and the water have their
                // own branches): an exhausted body's moving pant rides its walking clip, and a body standing still after a meal
                // or rest keeps its ordinary stand.
                : e.species().catchingBreath() && e.onGround() && !carried && !hasMove
                        && behavior.equals(Behaviors.THREAT_RETREAT)
                ? EcologyPresentation.catchBreath(e)
                // The sneeze is planted: it holds only while no walk clip is due, so a body that starts walking mid-clip shows its walk.
                : e.reactionAction() == YukkuriAction.SNEEZE_C && !showWalk && !e.life().isSleeping() && e.life().mealTicks() == 0
                        && e.life().braidMealClip().isEmpty() && !e.playLife().inFacilityMovement() && !e.predator().active()
                ? YukkuriAction.SNEEZE_C
                : contested != null ? contested
                : showWalk ? walking(e, behavior)
                : stationary;
        // A body wearing a prop hat (the aquatic Marisa's wide basin) dances with its face down under that brim: the worn hat's shape
        // picks the clip (user 12-01 水生摇臀), whichever path asked for the dance (a session, a joined song, a joy).
        if (action == YukkuriAction.RUMP_DANCE && e.life().custody().worn() && e.subspeciesKind().hatProp() != null)
            action = YukkuriAction.RUMP_DANCE_AQ;
        // Labour and the rest after it look as was drawn for this birth.
        if (action == YukkuriAction.LABOR || action == YukkuriAction.BOAT_LABOR || action == YukkuriAction.POSTPARTUM)
            action = YukkuriAction.byId(e.family().birthWay().clip(action.id())).orElseThrow();
        String flightAnimation = state.requestedAction() == null && pose == null ? predatorAnimation(e, actions) : null;
        if (flightAnimation == null && state.requestedAction() == null && pose == null && !e.isPassenger() && !HomeClaim.declaring(e))
            action = heldGait(e, action, movingHere);
        if (flightAnimation != null) {
            // The old raw flight write has the reverse order of setAnimation: ID, then start.
            if (!e.getAnimationId().equals(flightAnimation)) { state.animationId(flightAnimation); state.animationStart(e.level().getGameTime()); }
        } else {
            state.animation(action);
            if (pose != null) state.animationStart(pose.startTick());
            else if(behavior.equals(Behaviors.PAIRING_ACCEPT)&&action==YukkuriAction.GREET
                    ||behavior.equals(Behaviors.PAIRING)&&action==YukkuriAction.NUZZLE) {
                long start=e.family().courtAnimationStart();
                if(start>=0&&e.getAnimationStartTick()!=start)state.animationStart(start);
            }
            // A pressed pair samples one clip clock, so the two shiver in step.
            else if(action==YukkuriAction.RAIN_HUDDLE_LEFT||action==YukkuriAction.RAIN_HUDDLE_RIGHT) {
                long start=e.status().reactions().weather().huddleClock();
                if(start>=0&&e.getAnimationStartTick()!=start)state.animationStart(start);
            }
            // Turning to her child she takes a step; then she breathes on where she was, not from the last press again.
            else if (BirthWay.resting(action.id()) && e.family().restSince() >= 0) {
                if (e.getAnimationStartTick() != e.family().restSince()) state.animationStart(e.family().restSince());
            }
            // Partners sample the authoritative contraction, rescaling the shorter hat clips.
            int phase = BirthWay.labour(action.id()) ? e.liveDeliveryTicks()
                    : (action == YukkuriAction.MIDWIFE || action == YukkuriAction.HAT_HOLD || action == YukkuriAction.HAT_HOLD_AQ)
                    && e.family().midwifeTarget() != null ? e.family().midwifeTarget().liveDeliveryTicks() : -1;
            if (phase >= 0) {
                long frame = Math.round(action == YukkuriAction.HAT_HOLD || action == YukkuriAction.HAT_HOLD_AQ
                        ? LiveBirthGeometry.hatAnimationTick(phase)
                        : action == YukkuriAction.MIDWIFE ? LiveBirthGeometry.partnerTick(phase)
                        : LiveBirthGeometry.animationTick(phase));
                long start = e.level().getGameTime() - frame;
                if (e.getAnimationStartTick() != start) state.animationStart(start);
            }
        }
        // Social/daily requests observe an executed contact. They never create a command goal or own movement.
        // A body that is actively walking (e.g. stepping aside or back to its partner) keeps its walk clip instead of gliding in a pose.
        if (state.requestedAction() == null && pose == null && !showWalk) {
            boolean contactGoal = behavior.equals(Behaviors.PEER) || behavior.equals(Behaviors.SEEK_AFFECTION)
                    || behavior.equals(Behaviors.NUZZLE) || behavior.equals(Behaviors.SING)
                    || behavior.equals(Behaviors.LISTEN_SONG) || behavior.equals(Behaviors.EXERCISE_WATCH)
                    || behavior.equals(Behaviors.UNUN_EXERCISE) || behavior.equals(Behaviors.RUMP_DANCE) || behavior.equals(Behaviors.LISTEN_DANCE);
            if (contactGoal && e.social().greeting()) {
                state.animationId(e.social().greetingClip());
                state.animationStart(e.social().greetStart());
            }
            String embrace = e.woundComfort().embraceClip();
            if (embrace != null && (behavior.equals(Behaviors.COMFORT_RECEIVE) || behavior.equals(Behaviors.COMFORT_LICK))) {
                state.animationId(embrace);
                state.animationStart(e.woundComfort().contactSince());
            }
        }
        // Two in a care act play its two clips on the one clock of their contact, whatever holds them there (the ground, a hull).
        var act = state.requestedAction() == null ? e.careApproach().shown() : null;
        if (act == null && state.requestedAction() == null) act = e.component(YukkuriComponents.ORPHAN).shown();
        if (act != null) {
            state.animationId(act.clip());
            state.animationStart(act.since());
        }
        // EcologyPresentation.expression reads this new behavior/start; keep fallback evaluation here.
        state.behavior(behavior);
        state.expression(EcologyPresentation.expression(e,
                !state.reactionFace().isEmpty() ? state.reactionFace()
                        : e.body().dying() ? StateOverrides.face("death") : e.mind().face(e.body().weak() ||
                        e.settlement().society().dejected() ? StateOverrides.face("weak") : StateOverrides.face("rest"))));
    }

    /**
     * A young riding the placed catch hat: real sleep and meals win over a lingering newborn reaction, then cradle or brim by
     * where its feet are actually supported. The hat's owner never rides a cradle.
     */
    private static YukkuriAction hatRiderAction(PresentationAccess state, PlacedHatEntity hat, String behavior) {
        var e = state.owner();
        boolean toilet = behavior.equals(Behaviors.NEWBORN_CRAWL) || behavior.equals(Behaviors.BOAT_TOILET)
                || behavior.equals(Behaviors.BOAT_RUMP_DANCE) || behavior.equals(Behaviors.FIRST_TOILET_WAIT)
                || behavior.equals(Behaviors.FIRST_TOILET_STIMULATED);
        boolean drift = ExpressionClips.hasClip(e.subspecies().assetId(), YukkuriAction.BOAT_DRIFT.id());
        boolean brood = behavior.equals(Behaviors.TEND_BROOD);
        boolean hasBrood = ExpressionClips.hasClip(e.subspecies().assetId(), YukkuriAction.BOAT_BROOD.id());
        boolean brim = e.isBaby() && onBrim(hat, e);
        return switch (BodyStateRules.hatRider(!e.isBaby(), behavior.equals(Behaviors.LABOR), e.family().cabinBirth(),
                behavior.equals(Behaviors.POSTPARTUM), behavior.equals(Behaviors.HAT_WALK), e.life().isSleeping(),
                e.life().mealTicks() > 0, toilet, state.reactionTicks() > 0, brood, hasBrood, brim, drift)) {
            // A supported mother's delivery keeps the same clip and phase as on land; riding only supplies the hull tilt.
            case BOAT_LABOR -> YukkuriAction.BOAT_LABOR;
            case LABOR -> YukkuriAction.LABOR;
            case POSTPARTUM, HAT_WALK, MEAL, TOILET -> EcologyPresentation.action(behavior);
            case SLEEP -> YukkuriAction.SLEEP;
            case BOAT_BROOD -> YukkuriAction.BOAT_BROOD;
            // Its own reaction keeps its own clip aboard: startled by the rocking hull, afraid, relieved after a rescue, a
            // newborn's first wake. Only a reaction with a real clip replaces the seated pose.
            case REACTION -> {
                YukkuriAction reaction = e.reactionAction();
                if (reaction == null || reaction == YukkuriAction.IDLE)
                    reaction = EcologyPresentation.reaction(state.reactionEvent());
                // Seated, the land puff would sink the braid into the hull: the seated puff keeps it at its boat rest.
                if (YukkuriAction.puffClip(reaction.id())) reaction = YukkuriAction.BOAT_PUFF;
                // Seated, a joy's dance is the hull's rump dance (face down in the hollow, rear over the brim), not the standing one.
                if (reaction == YukkuriAction.RUMP_DANCE) reaction = YukkuriAction.BOAT_RUMP_DANCE;
                if (reaction != YukkuriAction.IDLE) yield reaction;
                yield switch (BodyStateRules.hatRider(!e.isBaby(), false, false, false, false, false, false, false, false, brim, drift)) {
                    case BRIM -> YukkuriAction.HAT_BRIM;
                    case CRADLE -> YukkuriAction.HAT_CRADLE;
                    case DRIFT -> YukkuriAction.BOAT_DRIFT;
                    default -> YukkuriAction.IDLE;
                };
            }
            // Rule 6: a captain (adult) resting on the placed hat never falls into the young-only cradle or brim play; its
            // supported rest is the hull's seated drift when the form has it, else the plain standing rest.
            case DRIFT -> YukkuriAction.BOAT_DRIFT;
            case IDLE -> YukkuriAction.IDLE;
            case BRIM -> YukkuriAction.HAT_BRIM;
            case CRADLE -> YukkuriAction.HAT_CRADLE;
        };
    }
    /** The rider's feet are supported at the brim's top edge rather than down in the cavity. */
    public static boolean onBrim(PlacedHatEntity hat, YukkuriEntity e) {
        var support = hat.support(hat.frame().toLocal(e.position()), e);
        return support.isPresent() && support.getAsDouble() >= hat.profile().rimY() - 1e-6;
    }

    // ==== actions and walk ====
    /** Whether {@code clip} is {@code look_around} and {@code face} is a high-intensity joy face (i >= 3) not authored on the running moment. */
    private static boolean lookAroundSuppresses(YukkuriEntity e, String clip, String face, long now) {
        if (!YukkuriAction.LOOK_AROUND.id().equals(clip) || face == null || FaceRules.Mood.of(face) != FaceRules.Mood.JOY)
            return false;
        var meta = PresentationFit.RULES.faces().get(face);
        if (meta == null || meta.intensity() < 3) return false;
        if (e.getMomentId().isEmpty() || !clip.equals(e.getAnimationId())) return true;
        return !face.equals(Moments.face(e.getMomentId(), Math.max(0, now - e.getAnimationStartTick()) / 20f, ""));
    }

    /** Whether the running (or just-ended) motor action supplies {@code clip} as body motion only and suppresses its clip face. */
    private static boolean suppressesClipFace(YukkuriEntity e, String clip) {
        var current = e.motor().current();
        var pose = current == null ? e.motor().endedPose() : current.pose();
        return !pose.clipFace() && clip.equals(pose.clip());
    }

    /** The running motor action's own clip as a known action; the single source of action clips and phases. */
    private record ActionPose(YukkuriAction action, long startTick) {}
    private static ActionPose actionPose(YukkuriEntity e) {
        var current = e.motor().current();
        // The step that ended this tick keeps its final pose through the completion frame: a repeated stroke or a seated wait has no
        // one-tick gap back to the seat or idle pose between two steps (BodyDriver#endedPose).
        var pose = current == null ? e.motor().endedPose() : current.pose();
        // A rider's pose beside the captain can shape her clip and its clock (the hull's behavior decides).
        String clip = pose.clip();
        long start = pose.startTick();
        if (e.getVehicle() instanceof PlacedHatEntity hat && e.getUUID().equals(hat.ownerYukkuri())) {
            clip = hat.behavior().captainClip(hat, clip);
            if (!clip.equals(pose.clip())) start = hat.behavior().captainClock(hat, start);
        }
        long shownStart = start;
        return YukkuriAction.byId(clip).map(a -> new ActionPose(a, shownStart)).orElse(null);
    }

    /** Losing a hunt is not ownership, but real flight and the existing post-contact bite clock persist. */
    private static String predatorAnimation(YukkuriEntity e, Actions actions) {
        String animation = e.predator().animation();
        return actions == Actions.PREDATOR || e.predatorFlying() || "predator_bite".equals(animation)
                || Behaviors.PREDATOR_FLAP.equals(animation) ? animation : null;
    }

    /** The body's base walking gait id for real-displacement thresholding. */
    private static String gaitClip(YukkuriEntity e) {
        if (e.isCrawling() && (e.body().weak() || e.body().footBurned())) return YukkuriAction.WEAK_CRAWL.id();
        return BodyAbility.frail(e) ? YukkuriAction.FRAIL_WALK.id() : YukkuriAction.WADDLE.id();
    }

    /** A walk clip: the gaits that carry the body across the ground (see GaitHysteresis). */
    private static boolean isWalkGait(String id) { return GaitHysteresis.isWalk(id); }

    /** Gait-clip hysteresis: a real standstill shows idle at once; the hold damps gait toggling only while still moving. */
    private static YukkuriAction heldGait(YukkuriEntity e, YukkuriAction want, boolean moving) {
        String current = e.getAnimationId();
        String held = GaitHysteresis.hold(current, want.id(), moving, e.level().getGameTime() - e.getAnimationStartTick());
        return held.equals(want.id()) ? want : YukkuriAction.byId(held).orElse(want);
    }

    /** The walk, or a reaction clip that carries its own steps (YukkuriAction.walks) played in its place while travelling. */
    private static YukkuriAction walking(YukkuriEntity e, String behavior) {
        if (e.isCrawling() && (e.body().weak() || e.body().footBurned())) return YukkuriAction.WEAK_CRAWL;
        if (BodyAbility.frail(e)) return YukkuriAction.FRAIL_WALK;
        var reaction = e.reactionAction();
        return e.runningGait(behavior) ? YukkuriAction.RUN : reaction != null && reaction.walks() ? reaction
                : BanditLook.swaggers(e) ? YukkuriAction.SWAGGER_WALK : YukkuriAction.WADDLE;
    }

    /** Behavior motion, else a short reaction, else the withdrawn droop of a yukkuri without its accessory. */
    private static YukkuriAction stationaryAction(PresentationAccess state, String behavior, Actions actions) {
        var e = state.owner();
        // A prey hanging in a predator's mouth struggles in place through the whole lift.
        if (ParentCarry.predatorHeld(e) != null) return YukkuriAction.STRUGGLE;
        if (state.reactionTicks() > 0 && state.reactionEvent().equals("birth_lost")) return YukkuriAction.BEREAVED;
        var reaction = e.reactionAction();
        if (behavior.equals(Behaviors.STRUCK)) {
            var action = e.status().reactions().threat().stanceAction();
            if (action != null) return action;
        }
        if (reaction == YukkuriAction.COUGH_MUKYU && e.life().mealTicks() > 0) return reaction;
        if(behavior.equals(Behaviors.IDLE)||behavior.equals(Behaviors.TEND_BROOD)){
            if(e.life().temperature().curlingCold())return YukkuriAction.COLD_CURL;
            // Under the heavy stalk she holds still until it is off: the fruit let go from where this pose has them.
            if(e.stemTicks(0)>StemDrop.HEAVY)return YukkuriAction.BROOD;
            if(e.family().stemDepletionWarning())return YukkuriAction.TREMBLE;
        }
        if(behavior.equals(Behaviors.COLD_SHIVER)&&e.life().temperature().curlingCold())return YukkuriAction.COLD_CURL;
        // A real successful conception gets a brief response before ordinary brooding resumes.
        // Food, sleep, danger, movement and other active duties retain their own presentation.
        if(state.reactionTicks()>60&&state.reactionEvent().equals("expecting")
                &&(behavior.equals(Behaviors.IDLE)||behavior.equals(Behaviors.TEND_BROOD)))return YukkuriAction.JOY_HOP;
        YukkuriAction action = behavior.equals(Behaviors.FORAGE_SEEK) ? YukkuriAction.NERVOUS : behavior.equals(Behaviors.FORAGE_HARVEST) ? YukkuriAction.BRACE : EcologyPresentation.action(behavior);
        // The ambient look-around is a filler stand: whatever reaction the body is having right now (a flinch, a shout and ram) plays over it.
        if (behavior.equals(Behaviors.WILD_LOOK_AROUND) && reaction != null) return reaction;
        // The initial flinch is part of watching the threat. Retreat still owns the running gait.
        if (behavior.equals(Behaviors.THREAT_WATCH) && reaction == YukkuriAction.STARTLE) return reaction;
        // A non-decorative performance row finishing its last second or two keeps its clip against ordinary activities
        // (eating before active chewing, tidying, avoiding, setting out, roam, look_around, droop) so it plays to its end.
        boolean ordinaryPreempt = !behavior.startsWith(Behaviors.HOUSE_PREFIX) && actions != Actions.PREDATOR && !e.isPassenger()
                && !e.life().isSleeping() && !e.life().activeEatingMouth() && !e.body().dying()
                && !e.operations().active() && !e.coldStiff() && !e.mind().active() && !e.isPanicking() && !e.fleeing()
                && !e.isInWaterOrBubble() && !e.inHostileWater() && !e.predator().active()
                && !behavior.equals(Behaviors.TOILET) && !behavior.equals(Behaviors.GROUND_TOILET)
                && !behavior.equals(Behaviors.TOILET_ACCIDENT) && !behavior.equals(Behaviors.DRINK)
                && !behavior.equals(Behaviors.LABOR) && !behavior.equals(Behaviors.POSTPARTUM)
                && !behavior.equals(Behaviors.STRUCK) && !behavior.equals(Behaviors.FLEE)
                && !behavior.equals(Behaviors.THREAT_HIDE) && !behavior.equals(Behaviors.COVER_HIDE)
                && !behavior.equals(Behaviors.ESCAPE_WATER);
        if (!state.reactionDecorative() && !state.reactionMoment().isEmpty() && !state.reactionFace().isEmpty()
                && ordinaryPreempt
                && FaceRules.preempts(false, false, true, false, state.reactionTicks()) == FaceRules.Takeover.WAIT)
            return reaction != null ? reaction : YukkuriAction.IDLE;
        // House behaviors and predator hunts own their body clips on the client.
        if (action != YukkuriAction.IDLE || behavior.startsWith(Behaviors.HOUSE_PREFIX) || actions == Actions.PREDATOR || e.isPassenger()) return action;
        if (reaction != null) return reaction;
        if (state.reactionTicks() > 0) action = EcologyPresentation.reaction(state.reactionEvent());
        if (action == YukkuriAction.IDLE && (e.operations().pinStruggling() || Pin.heldTicks(e) >= 0)) return YukkuriAction.STRUGGLE;
        // A strong feeling still running its course (mind/EmotionCourse) shows in the idle pose: drooping, trembling, sulking.
        var felt = action == YukkuriAction.IDLE && !e.life().isSleeping() ? e.mind().feeling().idle() : null;
        if (felt != null) return felt;
        // The droop reads the real body state: no accessory, weak, dying, or hungry/tired past the warning band.
        // Never drop a non-dying body showing an active or lingering joy face straight onto droop.
        boolean joyFace = !e.body().dying() && (FaceRules.Mood.of(e.getExpressionId()) == FaceRules.Mood.JOY
                || state.reactionTicks() > 0 && FaceRules.Mood.of(state.reactionFace()) == FaceRules.Mood.JOY);
        boolean droop = !e.life().hasAccessory() && !e.life().accessoryCustodied() && BanditLook.restCondition(e) == null
                || e.body().weak() || e.body().dying()
                || !e.life().isSleeping() && e.life().weakness() >= YukkuriLife.WEAKNESS_WARNING;
        // A band's boss and bold members stand with their own swagger while nothing else is on them (G1: a weak or hurt body
        // never swaggers); the timid stay ordinary.
        if (action == YukkuriAction.IDLE && !droop && BanditLook.swaggers(e)) return YukkuriAction.SWAGGER_IDLE;
        return action == YukkuriAction.IDLE && droop && !joyFace ? YukkuriAction.DROOP : action;
    }
}
