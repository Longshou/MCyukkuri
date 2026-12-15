package io.github.longshou.mcyukkuri.entity.presentation;

import io.github.longshou.mcyukkuri.aquatic.BrimHuddle;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriControl;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriGroundNavigation;
import io.github.longshou.mcyukkuri.entity.presentation.PresentationGoals.Actions;
import io.github.longshou.mcyukkuri.event.HomeClaim;
import io.github.longshou.mcyukkuri.family.LiveBirthGeometry;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.interaction.OperationLife;
import io.github.longshou.mcyukkuri.life.WaterDistress;
import io.github.longshou.mcyukkuri.life.YukkuriConfig;
import io.github.longshou.mcyukkuri.life.YukkuriLife;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.motor.action.Pin;
import io.github.longshou.mcyukkuri.motor.surface.Occupancy;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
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
import net.minecraft.world.damagesource.DamageTypes;

/**
 * Server presentation: fixed physical takeovers, persistent states, then actual running Goal order.
 *
 * <p>MAP (sections in file order; list them with {@code grep -n '// ==== '}):
 * <pre>
 * state               - fields and the Beat queue, constructor
 * beats and tick      - relish, the settled gate, note/noteLast, tick
 * publishing          - settled, publish, gated, temper, resolved, shownFace
 * fit and moments     - enforced, fit, traceWhy, reaction, carriedState, publishMoment
 * face precedence     - face, declared, felt, reacting, angerOnFlight, debugSnapshot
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
    /** Server only: what the body recently felt, and how far above it a face may rise (FaceGate); {@link #face} sets how the face it returned counts. */
    private final FaceGate gate = new FaceGate();
    /** Server only: the recent faces and clips the `[presentation] fit` rules judge the next one against (PresentationFit). */
    private final PresentationFit.Watch fitWatch = new PresentationFit.Watch();
    private boolean exempt, feeds;
    /** Server only: until when the body shows the face of the hit it just took ({@link #struck}), and whether that hit wounded it. */
    private long struckUntil;
    private boolean struckWound, struckFierce;
    /** This tick's face is a body state or a takeover's own face: the transition rules keep only the rise for it. */
    private boolean physicalNow;
    /** This tick's face is a physical override (a hit, a freeze, a pin, a death, an operation or a takeover): it may cut the face floor at once. */
    private boolean overrideNow;
    /** The face shown this tick stands in for another (a held face, a rise's step, a bridge): beats wait for the face they declared. */
    private boolean bridging;
    /** The moment this tick plays changed to a new clip with an authored face, so that face is a new beat and not held back. */
    private boolean momentFresh;
    /** A performed beat waits at most this long for its declared face before it is logged with the face shown. */
    private static final int BEAT_WAIT = 60;
    /** What picked the face {@link #face} returned: the kind of source and its id (observation only; the trace records it on change). */
    private String whyKind = "", whyId = "";
    private String tracedWhy = "";
    /** The face the gate or the transition rules substituted for this tick's requested face (null: none). */
    private Substitution substituted;
    /** The face this tick's precedence asked for before any substitution (for a body state that outranks a beat). */
    private String wantedFace = "";
    /** The rule of the last substitution {@link #enforced} made ("" when it left the face alone). */
    private String enforcedRule = "";
    // Observation only, never loaded or used by gameplay. Serialization shares the D4 view gate.
    private String lastSource;
    private int lastEntityTick;
    private long lastGameTick;
    private String lastBirthBehavior;
    private String lastBirthClip;
    private static final int WALK_HOLD = 3;
    private int travelTicks, stillTicks;
    /** A route or steer is still in hand: only then does a tick of zero travel keep the walk clip (a collision bounce, not a stop). */
    private boolean travelling;

    /** A performed beat awaiting the next published face, so its log line can carry the face that was really shown. */
    private record Beat(String name, String face, String line, long at) {}
    /** The requested face this tick and the face a rule showed instead (the gate, a hold, a rise's step, a bridge). */
    private record Substitution(String requested, String shown, String rule) {}
    private final java.util.ArrayDeque<Beat> noted = new java.util.ArrayDeque<>();

    public PresentationArbiter(PresentationAccess state) { this.state = state; }

    // ==== beats and tick ====
    /** A meal it finds very good lifts what it may show for a while (cause: the food's relish, see Taste#relish). */
    public void relish(float cause) {
        var e = state.owner();
        var p = e.life().personality();
        gate.boost(cause, e.level().getGameTime(), new FaceGate.Temper(p.attachment(), p.selfControl(), e.mind().unease()));
    }

    /** A step of the recovery ladder (mind/EmotionCourse): the low the gate remembers rises to the rung the body has just left. */
    public void settled(String face) {
        var e = state.owner();
        var p = e.life().personality();
        gate.lift(face, e.level().getGameTime(), new FaceGate.Temper(p.attachment(), p.selfControl(), e.mind().unease()));
    }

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
        int span = FaceTier.struckBeat(FaceTier.lean(fierce ? FaceMood.FEAR : FaceMood.SAD,
                p.attachment(), p.selfControl(), p.boldness(), p.friendliness()), e.getUUID().hashCode());
        struckWound = wound || now < struckUntil && struckWound;
        struckFierce = fierce;
        struckUntil = Math.max(struckUntil, now + span);
        return span;
    }

    private boolean struckNow() { return state.owner().level().getGameTime() < struckUntil; }

    /** Records one beat of a performance (declared face and line event); the next published frame logs it with the face actually shown. */
    public void note(String name, String face, String line) {
        if (noted.size() < 8) noted.add(new Beat(name, face, line.isEmpty() ? "none" : line, state.owner().level().getGameTime()));
    }

    /**
     * The last beat of a stiff body that leaves the world this tick (a shell shattered, a lift into the basket): no later frame would log it,
     * so it is logged now with the face the body still shows against the stiff face it declares.
     */
    public void noteLast(String name, String line) {
        GameplayLog.event(state.owner(), "choreo", "beat={} face={} line={} declared={}", name, face("last"), line.isEmpty() ? "none" : line, StateOverrides.face("stiff"));
    }

    /** Publishes the controls already advanced by the entity; no gameplay clocks or navigation writes. */
    public void tick(YukkuriControl.Frame frame, double travelledX, double travelledZ, boolean passive, boolean driven) {
        // passive: this tick's travel is contact (a shove or separation shift), not the body's own walk; driven: it is the own walk.
        travelling = state.owner().getNavigation() instanceof YukkuriGroundNavigation ground && ground.walking();
        var motion = passive && !travelling ? new Motion(0, 0) : new Motion(travelledX, travelledZ);
        boolean moving = motion.distanceSquared() > 0.000001 && state.owner().onGround();
        travelTicks = motion.distanceSquared() > 0.000001 ? travelTicks + 1 : 0;
        stillTicks = moving ? 0 : stillTicks + 1;
        switch (frame.takeover()) {
            case WATER_DISTRESS -> publish("water_distress", waterDistress(state, motion));
            case PANIC -> publish("panic", panic(state, frame.panicTicks()));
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
        publishMoment(id);
        String want = face(id);
        if (!e.level().isClientSide) want = staged(e, want);
        now = e.level().getGameTime();
        String clip = e.getAnimationId();
        // E3: a work clip (paddle, carry, dig...) keeps its own face; a passing smile rests while the work goes on.
        if (!e.level().isClientSide && FaceMood.of(want) == FaceMood.JOY && PresentationFit.work(PresentationFit.RULES, clip)
                && !whyKind.equals("clip")) {
            want = ExpressionClips.sample(e.subspecies().assetId(), clip, Math.max(0, now - e.getAnimationStartTick()) / 20f,
                    StateOverrides.face("rest"));
            whyKind = "clip";
            whyId = clip;
        }
        String gatedWant = e.level().isClientSide ? want : gated(id, want);
        String shown = e.level().isClientSide ? want : enforced(e, gatedWant);
        wantedFace = want;
        substituted = shown.equals(want) ? null
                : new Substitution(want, shown, !gatedWant.equals(want) ? "gate" : enforcedRule);
        state.expression(shown);
        if (e.level().isClientSide) return;
        fit(e, shown);
        if (TraceRecorder.mode() != TraceRecorder.Mode.OFF) traceWhy(e, want, shown);
        e.predator().observeFace(shown);
        e.playLife().observeFace(shown);
        e.keepsake().observeFace(shown, bridging);
        e.life().observeUrge(shown);
        e.status().reactions().weather().observeFace(shown);
        e.status().sneeze().observeFace(shown);
        e.waterDistress().observePresentation(e.getAnimationId(), e.getAnimationStartTick(), shown);
        e.offering().observePresentation(e.getAnimationId(), shown);
        if (e.getNavigation() instanceof YukkuriGroundNavigation nav) nav.observeFace(shown);
        for (var beat = noted.peek(); beat != null && (!bridging || now - beat.at() >= BEAT_WAIT); beat = noted.peek()) {
            noted.poll();
            String declared = declared(e, beat.face());
            YukkuriEntity.FaceHold holder = shown.equals(declared) ? null : e.faceHold(shown, declared);
            GameplayLog.event(e, "choreo", "beat={} face={} line={} declared={}{}", beat.name(), shown, beat.line(), declared,
                    holder == null ? "" : " held_by=" + holder.source() + " held_face=" + holder.face());
        }
        e.family().carry().observeFace(shown, bridging);
        e.pet().observeFace(shown);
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
     * The one entry gate of the published face (FaceGate): a face that would leap far above the low the body has just been in is
     * replaced by the nearest rung of its ladder. Physical states pass untouched (and still feed the memory), as do the takeover
     * presenters of flight, shell and agitation and the distress of the water; the course it is held in feeds the memory every tick.
     */
    private String gated(String source, String want) {
        var e = state.owner();
        long now = e.level().getGameTime();
        var temper = temper(e);
        String held = e.mind().feeling().moodFace();
        if (held != null) gate.feed(held, now, temper);
        boolean takeover = source.equals("water_distress")
                ? StateOverrides.bypass(StateOverrides.waterState(e.waterDistress().phase().name()))
                : StateOverrides.bypass(source);
        physicalNow = exempt || takeover;
        overrideNow = overrideNow || takeover;
        // A face that resolves the remembered low in the body's favour (the triumph of the quarrel it was angry about) is not held back.
        // A small joy the body's own reaction asks for (a forgiven pet's closed smile) is the first step up after a hurt (T1); stronger
        // joy still climbs the ladder.
        String shown = gate.limit(want, feeds, physicalNow || resolved(e, want, now, temper), now, temper);
        if (!shown.equals(want))
            GameplayLog.limited(e, "face", "gated", 40, "gated want={} shown={} low={} ceiling={}",
                    () -> new Object[]{want, shown, Math.round(gate.low(now, temper) * 100) / 100f, Math.round(gate.ceiling(now, temper) * 100) / 100f});
        return shown;
    }

    private FaceGate.Temper temper(YukkuriEntity e) {
        var p = e.life().personality();
        return new FaceGate.Temper(p.attachment(), p.selfControl(), e.mind().unease());
    }

    private boolean resolved(YukkuriEntity e, String want, long now, FaceGate.Temper temper) {
        return gate.low(now, temper) < 1 && (PresentationFit.resolves(PresentationFit.RULES, gate.lowMood().name(), want)
                || PresentationFit.firstStep(PresentationFit.RULES, want) && want.equals(e.presentedFace()));
    }

    /**
     * The face the gate lets a running reaction show for {@code want} (nothing remembered): what a clip must carry, since the motion
     * follows the face actually shown, not the one asked for ({@link io.github.longshou.mcyukkuri.entity.YukkuriSync}).
     */
    public String shownFace(String want) {
        var e = state.owner();
        long now = e.level().getGameTime();
        var temper = temper(e);
        return resolved(e, want, now, temper) ? want : gate.peek(want, now, temper);
    }

    /**
     * The rule that showed {@code shown} in place of the {@code declared} face this tick (the gate, a hold, a rise's step
     * or a bridge); null when the requested face was the one published, or when the substitution was of another face.
     */
    public YukkuriEntity.FaceHold substitutedFor(String shown, String declared) {
        var sub = substituted;
        if (sub != null && sub.shown().equals(shown) && sub.requested().equals(declared))
            return new YukkuriEntity.FaceHold(sub.rule(), null, shown);
        // A body state (pain, dying, hunger...) outranks a performance's own face (G1): it is what the body really shows.
        if ("state".equals(whyKind) && shown.equals(wantedFace))
            return new YukkuriEntity.FaceHold("state:" + whyId, null, shown);
        return null;
    }

    /**
     * Rule T2/T3: a long-held emotion face (a body state override, a long-hold moment row or a LONG reaction hold) follows the
     * running emotion course's stage face for this individual instead of freezing while the course advances through onset, peak,
     * easing and fading. Body-condition faces (cold, sleepy, bad taste, dull, plain/task) never restage (G1); a joy course never
     * paints over a body state.
     */
    private String staged(YukkuriEntity e, String want) {
        boolean longHold = switch (whyKind) {
            case "state" -> BodyStateRules.stagesState(whyId);
            case "moment" -> {
                String moment = e.getMomentId();
                boolean loop = Moments.loop(moment);
                yield BodyStateRules.stagesMoment(loop, loop ? 0f : Moments.duration(moment));
            }
            case "reaction", "row", "linger" -> state.reactionTier() == FaceTier.Tier.LONG;
            default -> false;
        };
        if (!BodyStateRules.stagesFace(want, longHold)) return want;
        String stageFace = e.mind().feeling().stagedFace();
        if (stageFace.isEmpty() || stageFace.equals(want)) return want;
        GameplayLog.limited(e, "presentation", "stage:" + whyKind + ":" + whyId, 200,
                "stage face={} shown={} source={}:{}", want, stageFace, whyKind, whyId);
        return stageFace;
    }

    // ==== fit and moments ====
    /**
     * The published face and clip after the fit rules (PresentationFit): a face exclusive to other forms shows as this form's look of
     * it, a face does not replace one that has begun to read before its hold, an extreme shows its step first and a swing across poles
     * a calmer face first; a one-shot gesture started again too soon keeps its finished pose. Each substitution logs
     * `[presentation] fit enforced`.
     */
    private String enforced(YukkuriEntity e, String want) {
        var rules = PresentationFit.RULES;
        var out = new java.util.ArrayList<PresentationFit.Misfit>(2);
        long now = e.level().getGameTime();
        String clip = e.getAnimationId();
        boolean override = overrideNow;
        if ((clip.equals(YukkuriAction.TREMBLE.id()) || clip.equals(YukkuriAction.COLD_SHIVER.id()))
                && e.life().temperature().cold()) {
            physicalNow = true;
            override = true;
            if (!PresentationFit.fits(want, clip)) want = physical("chilled");
        }
        String face = want;
        // A face a beat just declared is a new event: the hold of the face before it does not apply.
        String shownFace = face;
        String keepsake = e.keepsake().pendingDeclared();
        String weather = e.status().reactions().weather().pendingDeclared();
        String encounter = e.getNavigation() instanceof YukkuriGroundNavigation nav ? nav.pendingDeclared() : "";
        // A smile from before does not carry over onto a work clip (E3): its own plain face starts as a new beat.
        boolean workStart = PresentationFit.work(rules, clip) && fitWatch.lastFace() != null
                && FaceMood.of(fitWatch.lastFace()) == FaceMood.JOY;
        // A one-shot declares its face at preparation. A loop can keep only a compatible previous face.
        String row = state.reactionMoment();
        // Only a moment whose own authored face is the one asked for starts a new beat; resuming an idle loop without one is no beat.
        String momentFace = e.getMomentId().isEmpty() ? ""
                : Moments.face(e.getMomentId(), Math.max(0, now - e.getAnimationStartTick()) / 20f, "");
        // A fighter answering a blow resumes its glare when the hurt flash ends. A bout has its own charge beats.
        boolean answering = !struckNow() && FaceMood.of(shownFace) == FaceMood.ANGRY
                && tradingBlows(e) && wantedFace.equals(StateOverrides.face("struck.wound"));
        boolean fresh = (!row.isEmpty() && clip.equals(Moments.clip(row)) && shownFace.equals(state.reactionFace())
                && (e.getAnimationStartTick() == now && !Moments.loop(row) || !fitWatch.canCarry(rules, clip)))
                || answering
                || (!keepsake.isEmpty() && declared(e, keepsake).equals(shownFace))
                || (!weather.isEmpty() && declared(e, weather).equals(shownFace))
                || (!encounter.isEmpty() && declared(e, encounter).equals(shownFace))
                || (!noted.isEmpty() && noted.stream().anyMatch(b -> declared(e, b.face()).equals(shownFace)))
                // A moment that changed to a new clip whose authored face is the one asked for declares a new beat: the dance's smile
                // is not held back to the face of the drift before it, while resuming an idle loop with no face is no beat.
                || momentFresh && shownFace.equals(momentFace)
                || workStart;
        String held = fitWatch.enforce(rules, face, override, fresh, now, out);
        long leadIn = fitWatch.recoilLeadIn(rules, clip);
        if (leadIn >= 0) {
            state.animation(YukkuriAction.NERVOUS);
            state.animationStart(leadIn);
            clip = e.getAnimationId();
        }
        bridging = !held.equals(face);
        var last = out.isEmpty() ? null : out.get(out.size() - 1);
        enforcedRule = !bridging ? "" : last == null ? "bridge" : last.key().substring(0, last.key().indexOf(':'));
        long start = e.getAnimationStartTick();
        long shownStart = fitWatch.repeatStart(rules, clip, start, now,
                YukkuriAction.byId(clip).map(YukkuriAction::durationTicks).orElse(0), out);
        if (shownStart != start) state.animationStart(shownStart);
        for (var misfit : out)
            GameplayLog.limited(e, "presentation", "enforced:" + misfit.key(), 200, "fit enforced {}", PresentationFit.line(rules, misfit));
        return held;
    }

    /**
     * The `[presentation] fit` trace of the published face and clip (PresentationFit): its exclusivity, the emotion course it is shown
     * in and the transition rules against the faces before it, after the substitutions of {@link #enforced}.
     */
    private void fit(YukkuriEntity e, String shown) {
        var course = e.mind().feeling();
        var stage = course.stage();
        for (var misfit : fitWatch.observe(PresentationFit.RULES, shown, e.getAnimationId(), e.getAnimationStartTick(), e.assetId(), !e.isBaby(),
                course.kind() == null ? null : course.kind().name(), stage.name(), e.level().getGameTime()))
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

    /** A physical state's own face: the table says whether the gate lets it through whatever the memory holds. */
    private String physical(String state) { exempt = StateOverrides.bypass(state); return from("state", state, StateOverrides.face(state)); }

    /** A face value already chosen by the body (a leak, a mind hold, a clip's authored span): exempt from the gate. */
    private String physicalFace(String face) { exempt = true; return face; }

    /** The state of a body held in the hand with no answer showing: crying or pleading from a pet that dreads its owner, uneasy from a wary
     *  one, content from a trusting one that is calm, plain otherwise; a hand that is not its owner's is the strange hand it always was. */
    private static String carriedState(YukkuriEntity e) {
        var holder = e.operations().operator();
        return StateOverrides.carriedState(e.pet().ownedBy(holder), SocialDisposition.ownerDread(e, holder), e.mind().unease(), SocialDisposition.ownerTie(e));
    }

    /** The face of a state of the body (hunger, weakness), not of a feeling: it is not remembered as a low. */
    private String baseline(String state) { feeds = false; return from("state", state, StateOverrides.face(state)); }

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
        long start = e.getAnimationStartTick(), now = e.level().getGameTime();
        momentFresh = changed && !id.isEmpty() && !Moments.face(id, Math.max(0, now - start) / 20f, "").isEmpty();
        if (id.isEmpty()) return;
        var frame = Moments.frame(id, (now-start)/20f);
        var previous = Moments.frame(id, (now-start-1)/20f);
        if (changed || frame.index() != previous.index() || frame.start() != previous.start())
            MomentEffects.start(e, id, frame);
    }

    // ==== face precedence ====
    /** Walks {@link FacePrecedence} top to bottom: the first source with a face wins. */
    private String face(String source){
        var e=state.owner();
        exempt=false;feeds=true;overrideNow=false;
        // A stiff body keeps its frost-rimmed closed eyes whatever else paints a face.
        if(e.coldStiff()){overrideNow=true;return physical("stiff");}
        // A broken (非油症) mind holds one face from onset to death, over every other source (a hold, a clip, a blow, pain, hunger, dying).
        if(e.mind().active()){overrideNow=true;return physical("seizure");}
        // A stroke is answered by the face of the body's answer to it (a penance's thanks, a step of its recovery ladder): the gate still watches it.
        // A carried body shows its answer to a stroke or a word the same way.
        if(e.operations().active()&&(e.operations().pose()==OperationLife.Pose.RUB||e.operations().pose()==OperationLife.Pose.LIFT)
                &&!state.reactionFace().isEmpty())return reaction(state.reactionFace());
        // A pinned body keeps its own pain, fear and sweetness faces through the normal arbiter (no forced closed-eye face).
        if(e.operations().active()&&e.operations().pose()!=OperationLife.Pose.PIN){
            overrideNow=true;
            var pose=e.operations().pose();
            String answer=state.reactionFace();
            // Squeezed in the hand it cries, but what is done to it there (a scold, a flick, its hat pulled off) shows its own answer.
            if(!answer.isEmpty()&&switch(pose){case FIXED,WRAPPED,HOOK,VIBRATE,BOX,GRIP,SLIDE->true;default->false;})return physicalFace(reaction(answer));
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
        if(!pinnedState.isEmpty()){overrideNow=true;return physical(pinnedState);}
        // The instant of a hit: its own face over every reaction, effort, activity and state below (E12); stiff, broken, held and pinned bodies, above, keep theirs.
        if(struckNow()&&!e.body().dying()){overrideNow=true;return physical(struckWound&&!struckFierce?"struck.wound":"struck.knock");}
        String clip=e.getAnimationId();
        long start=e.getAnimationStartTick();
        // A body out of breath mid-fight pants through its fighting face; only a body at rest from the fight gasps teary (HD-04).
        // Out of breath is a background state: a reaction the body is having (a fright, a blow, its hold after) shows over it and the pant comes back after.
        if (e.species().catchingBreath() && !e.isInWaterOrBubble() && !e.fighting() && !reacting(e) && !e.life().isSleeping()
                && (YukkuriAction.WATER_GASP.id().equals(clip) || e.predatorFlying() && e.species().sprintRequested()
                    || e.onGround() && YukkuriAction.RUN.id().equals(clip)))
            return breathless(e); // Out of breath is a background body state: it never repaints the fright, grief or joy the body is in.
        if(YukkuriAction.sukkiri(clip)&&!e.body().dying())
            return physicalFace(from("clip",clip,ExpressionClips.sukkiri(e.subspecies().assetId(),clip,Math.max(0,e.level().getGameTime()-start)/20f)));
        // Only ready and win lock the authored sumo face; shove and push-out let the pushed-back body show its varied reaction face (the pusher still gets smug from group_sumo_push).
        // A contest's sumo is its own bout: its declared standoff face (focused for a friendly sumo, a glare for a fierce one)
        // outranks the ready clip's playful grin instead of being repainted by it.
        if(YukkuriAction.sumoFixedFace(clip)&&!e.body().dying()
                &&!(YukkuriAction.SUMO_READY.id().equals(clip)&&e.groupInteraction().contestRival()!=null))
            return from("clip",clip,ExpressionClips.sample(e.subspecies().assetId(),clip,Math.max(0,e.level().getGameTime()-start)/20f,StateOverrides.clipFace(clip)));
        if(YukkuriAction.COUGH_MUKYU.id().equals(clip))
            return physicalFace(from("clip",clip,ExpressionClips.sample(e.subspecies().assetId(),clip,Math.max(0,e.level().getGameTime()-start)/20f,StateOverrides.clipFace(clip))));
        if(YukkuriAction.SNEEZE_C.id().equals(clip))
            return physicalFace(from("clip",clip,ExpressionClips.sample(e.subspecies().assetId(),clip,Math.max(0,e.level().getGameTime()-start)/20f,StateOverrides.clipFace(clip))));
        if((YukkuriAction.COLD_THAW.id().equals(clip)||YukkuriAction.COLD_CURL.id().equals(clip))&&!e.body().dying())
            return physicalFace(from("clip",clip,ExpressionClips.sample(e.subspecies().assetId(),clip,Math.max(0,e.level().getGameTime()-start)/20f,StateOverrides.clipFace(clip))));
        if(YukkuriAction.STAMP.id().equals(clip))
            return physicalFace(from("clip",clip,ExpressionClips.sample(e.subspecies().assetId(),clip,Math.max(0,e.level().getGameTime()-start)/20f,StateOverrides.clipFace(clip))));
        if(YukkuriAction.BOAT_CARGO_FETCH.id().equals(clip)&&!e.body().dying()){
            // Open mouth at the bite; after it the cheeks show what is really inside: two or more portions are the full-mouth face, one is a plain carry.
            long elapsed=Math.max(0,e.level().getGameTime()-start);
            boolean bitten=elapsed>=ClipMarkers.of(clip).ticks("bite",10);
            String face=bitten&&e.component(YukkuriComponents.MOUTH).isStashedFull()?StateOverrides.face("mouth.full")
                    :ExpressionClips.sample(e.subspecies().assetId(),clip,elapsed/20f,StateOverrides.clipFace(clip));
            return physicalFace(from("clip",clip,face));
        }
        if(YukkuriAction.REJECT_OR_SPIT.id().equals(clip)||YukkuriAction.SPIT_ALONE.id().equals(clip))
            return physicalFace(from("clip",clip,ExpressionClips.sample(e.subspecies().assetId(),clip,Math.max(0,e.level().getGameTime()-start)/20f,StateOverrides.clipFace(clip))));
        if (clip.equals(e.life().braidMealClip()))
            return from("clip", clip, ExpressionClips.sample(e.assetId(), clip, (e.level().getGameTime()-start)/20f, StateOverrides.clipFace(clip)));
        if (clip.equals(Behaviors.BIN_SNIFF) || clip.equals(Behaviors.BIN_NOSE_IN) || clip.equals(YukkuriAction.BIN_NOSE_IN_TAIL.id()))
            return from("clip", clip, ExpressionClips.sample(e.assetId(), clip, (e.level().getGameTime()-start)/20f, StateOverrides.clipFace(clip)));
        if (HomeClaim.declaring(e) && clip.equals(e.reactionAction().id()))
            return from("clip", clip, ExpressionClips.sample(e.assetId(), clip, (e.level().getGameTime()-start)/20f, StateOverrides.clipFace(clip)));
        if(e.getBehaviorId().equals(Behaviors.ALICE_WATCH)||e.getBehaviorId().equals(Behaviors.ALICE_APPROACH))return from("activity",e.getBehaviorId(),e.getExpressionId());
        // F14 self-offering GIVE / dedicate(): stat-chosen moment row is the single face authority, exempt from FaceGate and overriding poison/hurt/dying.
        if (Behaviors.SELF_OFFER_GIVE.equals(e.getBehaviorId()))
            return physicalFace(from("row", e.offering().giveMoment(),
                    Moments.face(e.offering().giveMoment(), Math.max(0, e.level().getGameTime() - start) / 20f, e.offering().giveStartFace())));
        String reaction=felt(e,state.reactionFace());
        if(!reaction.isEmpty()&&!angerOnFlight(e,reaction))return comfort(e,reaction(reaction));
        if(e.body().dying()){overrideNow=true;return physical("death");}
        String leakFace=e.mind().leakFace();
        if(!leakFace.isEmpty())return physicalFace(from("leak","",leakFace));
        // Pain outranks the chase, but a body fighting on through one light wound keeps its fighting face (HD-04).
        var condition = e.body().condition();
        if (condition.needsPainExpression() && !e.fightsOn()) {
            // A fierce body sitting out its anger bears a closed light wound (a dent, a small cut: no open or deep wound) with lowered
            // brows; tears wait for a fresh hit or an open wound (E1, T5).
            if (!e.fleeing() && condition.burns() == 0 && e.body().openWoundSeverity() == 0
                    && e.body().coreIntact() && e.body().healthRatio() > PeerDefense.FLEE_HEALTH) {
                String ache = e.mind().feeling().angryAcheFace();
                var traits = e.life().personality().temperament();
                if (ache != null && (traits.is(Gate.HARSH) || traits.is(Gate.BOLD)))
                    return physicalFace(from("state", "pain", ache));
            }
            return physical("pain");
        }
        if(e.life().spicyTicks()>0)return physical("spicy");
        // A body chilled through shivers in its face from the second half of its exposure on, until it curls and freezes (T2).
        if(e.life().temperature().shivering())return physical("chilled");
        String linger=felt(e,state.lingerFace());
        if(!linger.isEmpty()&&!angerOnFlight(e,linger))return comfort(e,from("linger",state.reactionEvent(),linger));
        if (source.equals("water_distress")) {
            var phase = e.waterDistress().airbornePlunge() ? WaterDistress.Phase.IMPACT : e.waterDistress().phase();
            String water = StateOverrides.waterState(phase.name());
            String waterFace = StateOverrides.waterFace(e.profile().aquatic(), phase.name(), e.waterDistress().startled());
            if (e.profile().aquatic()) return from("state", water, waterFace);
            return from("state", water, ExpressionClips.sample(e.subspecies().assetId(), clip,
                    Math.max(0, e.level().getGameTime() - start) / 20f, waterFace));
        }
        // The published emotion row and the last frame of a flight precede the drain, weakness and resting faces.
        if (!source.equals(EMOTION_GOAL) && !source.equals("panic")) {
            String rest = StateOverrides.face("rest");
            String mood = e.mind().face(rest);
            if (!mood.equals(rest) && !angerOnFlight(e, mood)) return comfort(e, from("mood", "", mood));
        }
        // What the body is doing right now keeps its own face; hunger, tiredness and mild injury do not repaint it.
        if (e.life().grippingFood()) return physical("mouth.grip");
        String activity = e.activityFace();
        if (!activity.isEmpty()) {
            // A predator pursuing prey keeps its own hunt/tease face (angry_stare -> playful open_smile) without FaceGate clamping it to a gentle closed_smile.
            if (e.predator().hunting() && e.predator().pursuing()) exempt = true;
            return comfort(e, from("activity", e.getBehaviorId(), activity));
        }
        // Danger and contact keep their reaction faces; ordinary clips use the existing dry presets.
        // A drained body still chews its meal: the drain shows in its posture, the meal in its face.
        if(e.aftermathDrain()>0&&e.life().mealTicks()==0)switch(e.getBehaviorId()) {
            case Behaviors.FLEE, Behaviors.BOAT_ALARM_WAIT, Behaviors.ESCAPE_WATER, Behaviors.HAT_SLIPPING, Behaviors.SHELL_RETRACT,
                 Behaviors.PAIRING, Behaviors.HEAT_RELIEF, Behaviors.ALICE_ACT, Behaviors.RAPEM_HELD -> {}
            default -> { return baseline(e.aftermathDrain()==1?"aftermath.teary":"aftermath.blank"); }
        }
        if(e.body().weak()||e.settlement().society().dejected())return baseline("weak");
        // A predator's hunger and fatigue are the hunt's own drivers, never tears (PredatorLife#huntFace); only real exhaustion drowses it.
        if (!e.life().isSleeping() && e.life().weakness() >= YukkuriLife.WEAKNESS_WARNING
                && (e.life().energy() <= 25 || !e.getVariant().isPredator())) return baseline(weaknessBaseline(e));
        switch(e.getBehaviorId()){
            case Behaviors.TOILET,Behaviors.GROUND_TOILET,Behaviors.BOAT_TOILET,Behaviors.TOILET_ACCIDENT,
                 Behaviors.FIRST_TOILET_ASSIST,Behaviors.FIRST_TOILET_WAIT,Behaviors.FIRST_TOILET_STIMULATED->{clip=e.getBehaviorId();start=e.getBehaviorStartTick();}
        }
        if (!e.getMomentId().isEmpty() && clip.equals(e.getAnimationId())) {
            String selected = Moments.face(e.getMomentId(), (e.level().getGameTime()-e.getAnimationStartTick())/20f, "");
            if (!selected.isEmpty()) return comfort(e, from("moment", e.getMomentId(), EcologyPresentation.expression(e, selected)));
        }
        // A fading course is only the quiet background: a row or clip that paints a face of its own keeps it.
        String quiet = e.mind().fadingFace();
        String row = e.getExpressionId();
        boolean fades = quiet != null && row.equals(StateOverrides.face("rest"));
        String fallback = fades ? quiet : row;
        String sampled = ExpressionClips.sample(e.subspecies().assetId(),clip,Math.max(0,e.level().getGameTime()-start)/20f,fallback);
        String shown = !sampled.equals(fallback) ? from("clip", clip, sampled)
                : fades ? from("course", "", sampled) : from("presenter", e.getBehaviorId(), sampled);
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

    /** The stat and age band of the exposure state of a body ("" when it is comfortable): bold adult endures, cold shivers, young/timid/frightened are afraid, others only look concerned. */
    private static String exposureBand(YukkuriEntity e) {
        var life = e.life();
        var feeling = e.mind().feeling();
        boolean cold = life.temperature().cold();
        boolean soaked = life.rainOnBody() && life.wetPastTolerance();
        boolean frightened = e.isPanicking() || feeling.kind() == EmotionCourse.Kind.TERROR && !feeling.fading();
        var personality = e.life().personality();
        return BodyStateRules.exposureBand(!e.isBaby(), personality.boldness(), personality.temperament().is(Gate.TIMID),
                cold, soaked, frightened);
    }

    /**
     * Rule 1: body state outranks comfort (G1). A joyful face about to be shown by an activity, course, row, clip or the presenter is
     * replaced by the body's exposure face while it is wet in rain past its tolerance, cold or frightened; actual work clips (E3),
     * fighting and hits (E5/E12) already sit above this and keep their own faces.
     */
    private String comfort(YukkuriEntity e, String face) {
        if (face.isEmpty() || FaceMood.of(face) != FaceMood.JOY || e.fighting() || e.fightsOn()) return face;
        String band = exposureBand(e);
        if (band.isEmpty() || PresentationFit.work(PresentationFit.RULES, e.getAnimationId())) return face;
        feeds = false;
        return from("state", "exposure.damp", StateOverrides.activity("exposure.damp", band));
    }

    /**
     * The face of a body out of breath: the pant is a background body state, so the face it wears is the one its current feeling
     * already gives it (a frightened runner gasps on its panic or terror face, a mourner on its sorrow), and a body feeling nothing
     * keeps the mouth's own grip while it carries, else shows the state table's exhaust face (teary_pant, the registry face tagged
     * exhausted). The work face is never a fallback (E3): it stays with the body that really exerts itself. The pant and the grip
     * are not feelings and are not remembered by the face gate (T1). A fleeing body keeps its fright over an angry look (HD-04).
     */
    private String breathless(YukkuriEntity e) {
        if (e.isPanicking()) return from("state", "panic", e.panicFace());
        String mood = e.mind().feeling().moodFace();
        if (mood != null && !angerOnFlight(e, mood)) return comfort(e, from("mood", "", mood));
        // The pant and its exertion are body states, not feelings: they are not remembered as a low (T1), so a later good thing still shows.
        feeds = false;
        if (e.life().grippingFood()) return physical("mouth.grip");
        // A calm band member out of breath keeps its rough look: fatigue alone never pulls it into a crying face (E1/E5).
        String rest = BanditLook.restCondition(e);
        if (rest != null) return physicalFace(from("activity", e.getBehaviorId(), EcologyPresentation.bandRestFace(e)));
        return physical("breathless");
    }

    /** A sanction or defense blow from the peer this body is still fighting, never a shove or unrelated damage. */
    private static boolean tradingBlows(YukkuriEntity e) {
        var opponent = e.fightingOpponent();
        if (opponent == null || e.groupInteraction().contestRival() != null) return false;
        var source = e.getLastDamageSource();
        return source != null && source.is(DamageTypes.MOB_ATTACK) && source.getDirectEntity() instanceof YukkuriEntity peer
                && opponent.equals(peer.getUUID());
    }

    /** A beat's declared face as this body shows it: no stronger than the running entry says is felt. */
    private String declared(YukkuriEntity e, String face) {
        String semantic = state.reactionEntry();
        if (!semantic.isEmpty()) face = PresentationFit.cap(PresentationFit.RULES, face, PresentationFit.feeling(PresentationFit.RULES, semantic));
        return face;
    }

    /**
     * A face of the reaction a performance entry chose, or of the hold it leaves, no stronger than what the entry says is felt
     * (PresentationFit#cap): a row that wails over a lane given way shows the step it may.
     */
    private String felt(YukkuriEntity e, String face) {
        String semantic = state.reactionEntry();
        if (face.isEmpty() || semantic.isEmpty()) return face;
        var entry = PresentationFit.feeling(PresentationFit.RULES, semantic);
        String shown = PresentationFit.cap(PresentationFit.RULES, face, entry);
        if (!shown.equals(face))
            GameplayLog.limited(e, "presentation", "cap:" + semantic + "/" + face, 200, "fit enforced reason=cause rule={} semantic={} face={} shown={} entry={}",
                    PresentationFit.RULES.cites().get("cause"), semantic, face, shown, entry);
        return shown;
    }

    /** Whether a reaction face (or the hold it leaves) is what the body shows now, over any background state of the body. */
    private boolean reacting(YukkuriEntity e) {
        String face = state.reactionFace().isEmpty() ? state.lingerFace() : state.reactionFace();
        return !face.isEmpty() && !angerOnFlight(e, face);
    }

    /** A body bolting or in a threat response never wears an angry face (HD-04): a held angry-stare or puff beat yields to the fright. */
    private static boolean angerOnFlight(YukkuriEntity e,String face){
        return e.fleeing()&&FaceMood.of(face)==FaceMood.ANGRY;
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
        switch (PersistentLayer.select(e.coldStiff(), e.life().temperature().thawingPose(), e.isInWaterOrBubble(),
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
                || e.family().careChewTicks() > 0 || e.family().careContactProgress() > 0) return true;
        if ((behavior.equals(Behaviors.PAIRING) || behavior.equals(Behaviors.PAIRING_ACCEPT))
                && e.family().courtAnimationStart() >= 0) return true;
        return switch (behavior) {
            case Behaviors.LABOR, Behaviors.POSTPARTUM, Behaviors.NUZZLE,
                    Behaviors.HAT_OFF, Behaviors.HAT_ON, Behaviors.HAT_OFF_SELF, Behaviors.HAT_ON_SELF,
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
    private static String pinnedState(YukkuriEntity e) {
        float held = Pin.heldTicks(e);
        if (held < 0) held = ParentCarry.predatorHeldTicks(e);
        return StateOverrides.pinnedState(held);
    }

    private static Presentation panic(PresentationAccess state, int panicTicks) {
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
            if (!shell && !e.isInWaterOrBubble() && e.status().reactions().threat().flight().cornered(e.getLastHurtByMob())) {
                state.behavior(Behaviors.THREAT_HIDE);
                state.animation(EcologyPresentation.action(Behaviors.THREAT_HIDE));
                state.expression(StateOverrides.face("panic.cornered"));
                return;
            }
            if (!shell) {
                boolean water = e.isInWaterOrBubble();
                // An action that owns the body (a Grab lifting the young onto the brim, a climb) plays its own authored clip from
                // its clock; the fright still sets the behaviour and the face below. In water the struggle clip stays the panic's.
                var pose = water ? null : actionPose(e);
                state.animation(pose != null ? pose.action()
                        : water ? waterStruggle(e)
                        : e.onGround() && e.species().catchingBreath() && e.getDeltaMovement().horizontalDistanceSqr() <= 0.000001
                        ? EcologyPresentation.catchBreath(e) : panicTicks > 100 ? YukkuriAction.STARTLE
                        : e.isCrawling() && (e.body().weak() || e.body().footBurned()) ? YukkuriAction.WEAK_CRAWL
                        : BodyAbility.frail(e) ? YukkuriAction.FRAIL_WALK
                        : e.runningGait(Behaviors.FLEE) ? YukkuriAction.RUN : YukkuriAction.WADDLE);
                if (pose != null) state.animationStart(pose.startTick());
            }
            // The frame retains the pre-decrement count used to choose the clip.
            state.expression(e.panicFace());
            state.behavior(e.isInWaterOrBubble() ? Behaviors.ESCAPE_WATER : shell ? Behaviors.SHELL_RETRACT : Behaviors.FLEE);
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
            }else if(e.agitation().hunting()&&m.distanceSquared()>.000001){
                state.animation(YukkuriAction.SUKKIRI_ALICE_CHASE);
                state.animationStart(e.agitation().presentationStart());
            }else{
                state.animation(!e.agitation().hunting()&&m.distanceSquared()>.000001&&!e.agitation().poseLocked()
                        ? (e.isCrawling() && (e.body().weak() || e.body().footBurned()) ? YukkuriAction.WEAK_CRAWL
                        : BodyAbility.frail(e) ? YukkuriAction.FRAIL_WALK : YukkuriAction.WADDLE) : action);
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
        YukkuriAction stationary = contested != null ? contested
                : actions == Actions.GROUP ? EcologyPresentation.group(behavior) : stationaryAction(state, behavior, actions);
        // Decide walk/idle by actual travel: any translation on the ground shows the walk clip even when pressed against a wall/body;
        // a walk already showing bridges only a few ticks of shuffle (GaitHysteresis.STOP_TICKS), then the standing clip shows at
        // once with no lingering walk. A facility movement is not the body's walk: the facility's declared behaviour keeps its own
        // clip for the whole movement.
        boolean movingHere = m.distanceSquared() > 0.000001 && e.onGround();
        boolean stopWalk = GaitHysteresis.showWalk(false, isWalkGait(e.getAnimationId()), stillTicks) && e.onGround()
                && (stationary == YukkuriAction.IDLE || stationary == YukkuriAction.SWAGGER_IDLE
                    || stationary == e.mind().feeling().idle());
        boolean showWalk = !e.coldStiff() && !e.life().isSleeping() && !e.playLife().inFacilityMovement()
                && !e.component(YukkuriComponents.BODY_ROLL).tumbling()
                && !behavior.equals(Behaviors.PROTECT_TAUNT)
                && Pin.heldTicks(e) < 0 && ParentCarry.predatorHeldTicks(e) < 0 && (
                // A shove's recoil is not the pushed body's walk: it keeps the sumo shove clip as it slides back, unless it
                // is really steering somewhere itself.
                movingHere && !(behavior.equals(Behaviors.SUMO_PUSH) && !e.getNavigation().isInProgress())
                || stopWalk);
        YukkuriAction action = state.requestedAction() != null ? state.requestedAction()
                : pose != null ? pose.action()
                : HomeClaim.declaring(e) ? e.reactionAction()
                : e.getVehicle() instanceof PlacedHatEntity placed ? hatRiderAction(state, placed, behavior)
                : e.isInWaterOrBubble() ? waterStruggle(e)
                // A bout's end pose plays through the loser's knock-back slide as well: the slide is the push-out.
                : e.reactionAction() != null && e.reactionAction().sumoEnd() && !e.life().isSleeping() ? e.reactionAction()
                // The exhaustion gasp clip belongs to a threat retreat still trying to get away (panic and the water have their
                // own branches): an exhausted body's moving pant rides its walking clip, and a body standing still after a meal
                // or rest keeps its ordinary stand.
                : e.species().catchingBreath() && e.onGround() && !e.isPassenger() && m.distanceSquared() <= 0.000001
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
            // Partners sample the authoritative contraction, rescaling the shorter hat clips.
            int phase = action == YukkuriAction.LABOR || action == YukkuriAction.BOAT_LABOR ? e.liveDeliveryTicks()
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
        if (state.requestedAction() == null && pose == null) {
            boolean contactGoal = behavior.equals(Behaviors.PEER) || behavior.equals(Behaviors.SEEK_AFFECTION)
                    || behavior.equals(Behaviors.NUZZLE) || behavior.equals(Behaviors.SING)
                    || behavior.equals(Behaviors.LISTEN_SONG) || behavior.equals(Behaviors.EXERCISE_WATCH)
                    || behavior.equals(Behaviors.UNUN_EXERCISE) || behavior.equals(Behaviors.RUMP_DANCE) || behavior.equals(Behaviors.LISTEN_DANCE);
            if (contactGoal && e.social().greeting()) {
                state.animationId(e.social().greetingClip());
                state.animationStart(e.social().greetStart());
            }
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
        boolean brim = e.isBaby() && onBrim(hat, e);
        return switch (BodyStateRules.hatRider(!e.isBaby(), behavior.equals(Behaviors.LABOR), e.family().cabinBirth(),
                behavior.equals(Behaviors.POSTPARTUM), behavior.equals(Behaviors.HAT_WALK), e.life().isSleeping(),
                e.life().mealTicks() > 0, toilet, state.reactionTicks() > 0, brim, drift)) {
            // A supported mother's delivery keeps the same clip and phase as on land; riding only supplies the hull tilt.
            case BOAT_LABOR -> YukkuriAction.BOAT_LABOR;
            case LABOR -> YukkuriAction.LABOR;
            case POSTPARTUM, HAT_WALK, MEAL, TOILET -> EcologyPresentation.action(behavior);
            case SLEEP -> YukkuriAction.SLEEP;
            // Its own reaction keeps its own clip aboard: startled by the rocking hull, afraid, relieved after a rescue, a
            // newborn's first wake. Only a reaction with a real clip replaces the seated pose.
            case REACTION -> {
                YukkuriAction reaction = EcologyPresentation.reaction(state.reactionEvent());
                // Seated, the land puff would sink the braid into the hull: the seated puff keeps it at its boat rest.
                if (reaction == YukkuriAction.PUFF) reaction = YukkuriAction.BOAT_PUFF;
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
    /** The running motor action's own clip as a known action; the single source of action clips and phases. */
    private record ActionPose(YukkuriAction action, long startTick) {}
    private static ActionPose actionPose(YukkuriEntity e) {
        var current = e.motor().current();
        // The step that ended this tick keeps its final pose through the completion frame: a repeated stroke or a seated wait has no
        // one-tick gap back to the seat or idle pose between two steps (BodyDriver#endedPose).
        var pose = current == null ? e.motor().endedPose() : current.pose();
        // A young huddled against her makes her drift a shelter, on its clock (aquatic/BrimHuddle).
        String clip = BrimHuddle.clip(e, pose.clip());
        long start = clip.equals(pose.clip()) ? pose.startTick() : BrimHuddle.start(e, pose.startTick());
        return YukkuriAction.byId(clip).map(a -> new ActionPose(a, start)).orElse(null);
    }

    /** Losing a hunt is not ownership, but real flight and the existing post-contact bite clock persist. */
    private static String predatorAnimation(YukkuriEntity e, Actions actions) {
        String animation = e.predator().animation();
        return actions == Actions.PREDATOR || e.predatorFlying() || "predator_bite".equals(animation)
                || Behaviors.PREDATOR_FLAP.equals(animation) ? animation : null;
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
            if(e.family().stemDepletionWarning())return YukkuriAction.TREMBLE;
            if(e.aftermathDrain()==3)return YukkuriAction.DROOP;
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
        // A semantic performance row owns both its face and its clip while it holds (its face outranks the course's own row): a
        // running emotion-course behaviour clip does not cut the row's clip short.
        if (reaction != null && action != YukkuriAction.IDLE && behavior.equals(e.mind().feeling().activity())
                && !state.reactionMoment().isEmpty() && !state.reactionFace().isEmpty() && e.faceHeld()
                && !behavior.startsWith(Behaviors.HOUSE_PREFIX) && actions != Actions.PREDATOR && !e.isPassenger())
            return reaction;
        // House behaviors and predator hunts own their body clips on the client.
        if (action != YukkuriAction.IDLE || behavior.startsWith(Behaviors.HOUSE_PREFIX) || actions == Actions.PREDATOR || e.isPassenger()) return action;
        if (reaction != null) return reaction;
        if (state.reactionTicks() > 0) action = EcologyPresentation.reaction(state.reactionEvent());
        if (action == YukkuriAction.IDLE && (e.operations().pinStruggling() || Pin.heldTicks(e) >= 0)) return YukkuriAction.STRUGGLE;
        // A strong feeling still running its course (mind/EmotionCourse) shows in the idle pose: drooping, trembling, sulking.
        var felt = action == YukkuriAction.IDLE && !e.life().isSleeping() ? e.mind().feeling().idle() : null;
        if (felt != null) return felt;
        // The droop reads the real body state: no accessory, weak, dying, or hungry/tired past the warning band.
        boolean droop = !e.life().hasAccessory() && !e.life().accessoryCustodied() && BanditLook.restCondition(e) == null
                || e.body().weak() || e.body().dying()
                || !e.life().isSleeping() && e.life().weakness() >= YukkuriLife.WEAKNESS_WARNING;
        // A band's boss and bold members stand with their own swagger while nothing else is on them (G1: a weak or hurt body
        // never swaggers); the timid stay ordinary.
        if (action == YukkuriAction.IDLE && !droop && BanditLook.swaggers(e)) return YukkuriAction.SWAGGER_IDLE;
        return action == YukkuriAction.IDLE && droop ? YukkuriAction.DROOP : action;
    }
}
