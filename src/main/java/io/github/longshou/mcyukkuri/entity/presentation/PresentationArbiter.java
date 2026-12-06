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
import io.github.longshou.mcyukkuri.interaction.OperationLife;
import io.github.longshou.mcyukkuri.life.WaterDistress;
import io.github.longshou.mcyukkuri.life.YukkuriConfig;
import io.github.longshou.mcyukkuri.life.YukkuriLife;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.action.Pin;
import io.github.longshou.mcyukkuri.motor.surface.Occupancy;
import io.github.longshou.mcyukkuri.social.BondLevels;
import io.github.longshou.mcyukkuri.social.EcologyPresentation;
import io.github.longshou.mcyukkuri.social.OwnerFear;
import io.github.longshou.mcyukkuri.social.RumpDancer;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import net.minecraft.nbt.CompoundTag;

/** Server presentation: fixed physical takeovers, persistent states, then actual running Goal order. */
public final class PresentationArbiter {
    private static final String EMOTION_GOAL = "goal." + PresentationGoals.EMOTION.id();
    /** The frozen face of a body stiffened by the cold (frost-rimmed closed eyes, chilled blue lips). */
    private static final String STIFF_FACE = "frozen";
    private final PresentationAccess state;
    /** Server only: what the body recently felt, and how far above it a face may rise (FaceGate); {@link #face} sets how the face it returned counts. */
    private final FaceGate gate = new FaceGate();
    private boolean exempt, feeds;
    // Observation only, never loaded or used by gameplay. Serialization shares the D4 view gate.
    private String lastSource;
    private int lastEntityTick;
    private long lastGameTick;
    private String lastBirthBehavior;
    private String lastBirthClip;
    private static final int WALK_HOLD = 3, STILL_HOLD = 2;
    private int travelTicks, stillTicks;
    /** A route or steer is still in hand: only then does a tick of zero travel keep the walk clip (a collision bounce, not a stop). */
    private boolean travelling;

    /** A performed beat awaiting the next published face, so its log line can carry the face that was really shown. */
    private record Beat(String name, String face, String line) {}
    private final java.util.ArrayDeque<Beat> noted = new java.util.ArrayDeque<>();

    public PresentationArbiter(PresentationAccess state) { this.state = state; }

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

    /** Records one beat of a performance (declared face and line event); the next published frame logs it with the face actually shown. */
    public void note(String name, String face, String line) {
        if (noted.size() < 8) noted.add(new Beat(name, face, line.isEmpty() ? "none" : line));
    }

    /**
     * The last beat of a stiff body that leaves the world this tick (a shell shattered, a lift into the basket): no later frame would log it,
     * so it is logged now with the face the body still shows against the stiff face it declares.
     */
    public void noteLast(String name, String line) {
        GameplayLog.event(state.owner(), "choreo", "beat={} face={} line={} declared={}", name, face("last"), line.isEmpty() ? "none" : line, STIFF_FACE);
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
        publishMoment(id);
        var e = state.owner();
        String shown = face(id);
        if (!e.level().isClientSide) shown = gated(id, shown);
        state.expression(shown);
        if (e.level().isClientSide) return;
        e.predator().observeFace(shown);
        e.playLife().observeFace(shown);
        e.keepsake().observeFace(shown);
        e.life().observeUrge(shown);
        e.status().reactions().weather().observeFace(shown);
        e.status().sneeze().observeFace(shown);
        e.waterDistress().observePresentation(e.getAnimationId(), e.getAnimationStartTick(), shown);
        e.offering().observePresentation(e.getAnimationId(), shown);
        if (e.getNavigation() instanceof YukkuriGroundNavigation nav) nav.observeFace(shown);
        for (var beat = noted.poll(); beat != null; beat = noted.poll())
            GameplayLog.event(e, "choreo", "beat={} face={} line={} declared={}", beat.name(), shown, beat.line(), beat.face());
        e.family().carry().observeFace(shown);
        e.pet().observeFace(shown);
        e.mind().feeling().observeActivity(id.equals(EMOTION_GOAL) ? e.getBehaviorId() : null);
        String behavior = e.family().laboring() || e.getBehaviorId().equals(Behaviors.POSTPARTUM) ? e.getBehaviorId() : null;
        String clip = e.getAnimationId();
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
        var p = e.life().personality();
        var temper = new FaceGate.Temper(p.attachment(), p.selfControl(), e.mind().unease());
        String held = e.mind().feeling().moodFace();
        if (held != null) gate.feed(held, now, temper);
        boolean takeover = switch (source) {
            case "panic", "shell", "agitation" -> true;
            case "water_distress" -> e.waterDistress().phase() != WaterDistress.Phase.RECOVER;
            default -> false;
        };
        String shown = gate.limit(want, feeds, exempt || takeover, now, temper);
        if (!shown.equals(want))
            GameplayLog.limited(e, "face", "gated", 40, "gated want={} shown={} low={} ceiling={}",
                    () -> new Object[]{want, shown, Math.round(gate.low(now, temper) * 100) / 100f, Math.round(gate.ceiling(now, temper) * 100) / 100f});
        return shown;
    }

    /** A physical state's own face: the gate lets it through whatever the memory holds. */
    private String physical(String face) { exempt = true; return face; }

    /** The face of a body held in the hand with no answer showing: crying or pleading from a pet that dreads its owner, uneasy from a wary
     *  one, content from a trusting one that is calm, neutral otherwise; a hand that is not its owner's is the strange hand it always was. */
    private static String carriedFace(YukkuriEntity e) {
        var holder = e.operations().operator();
        if (!e.pet().ownedBy(holder)) return "surprise";
        double dread = SocialDisposition.ownerDread(e, holder);
        float unease = e.mind().unease();
        if (dread >= OwnerFear.PLEAD_DREAD) return "pin_cry";
        if (dread >= OwnerFear.SHRINK_DREAD || unease >= BondLevels.UNEASE_CARE_LIMIT) return "teary_frown";
        return SocialDisposition.ownerTie(e) >= .5 && unease < BondLevels.UNEASE_LOW_LIMIT ? "closed_smile" : "neutral";
    }

    /** The face of a state of the body (hunger, weakness), not of a feeling: it is not remembered as a low. */
    private String baseline(String face) { feeds = false; return face; }

    private void publishMoment(String source) {
        var e = state.owner();
        String id = "";
        if ((source.startsWith("goal.") || source.startsWith("state.")) && state.requestedAction() == null
                && !e.operations().active()) {
            String candidate = Moments.select("groups", e.getBehaviorId(), EcologyPresentation.moment(e.getBehaviorId()));
            if (!candidate.equals("fallback_idle") && e.getAnimationId().equals(Moments.clip(candidate))) id = candidate;
            else if (state.reactionTicks() > 0) {
                candidate = Moments.select("reactions", state.reactionEvent(), "fallback_idle");
                if (!candidate.equals("fallback_idle") && e.getAnimationId().equals(Moments.clip(candidate))) id = candidate;
            }
        }
        boolean changed = !id.equals(e.getMomentId());
        e.setMoment(id);
        if (id.isEmpty()) return;
        long start = e.getAnimationStartTick(), now = e.level().getGameTime();
        var frame = Moments.frame(id, (now-start)/20f);
        var previous = Moments.frame(id, (now-start-1)/20f);
        if (changed || frame.index() != previous.index() || frame.start() != previous.start())
            MomentEffects.start(e, id, frame);
    }

    /** Walks {@link FacePrecedence} top to bottom: the first source with a face wins. */
    private String face(String source){
        var e=state.owner();
        exempt=false;feeds=true;
        // A stiff body keeps its frost-rimmed closed eyes whatever else paints a face.
        if(e.coldStiff())return physical(STIFF_FACE);
        // A broken (非油症) mind holds one face from onset to death, over every other source (a hold, a clip, a blow, pain, hunger, dying).
        if(e.mind().active())return physical(e.mind().heldFace());
        // A stroke is answered by the face of the body's answer to it (a penance's thanks, a step of its recovery ladder): the gate still watches it.
        // A carried body shows its answer to a stroke or a word the same way.
        if(e.operations().active()&&(e.operations().pose()==OperationLife.Pose.RUB||e.operations().pose()==OperationLife.Pose.LIFT)
                &&!state.reactionFace().isEmpty())return state.reactionFace();
        // A pinned body keeps its own pain, fear and sweetness faces through the normal arbiter (no forced closed-eye face).
        if(e.operations().active()&&e.operations().pose()!=OperationLife.Pose.PIN)return physical(switch(e.operations().pose()){
            case HAT_REMOVE->"teary";
            case HAT_RETURN,RUB->"closed_smile";
            case FIXED->!state.reactionFace().isEmpty()?state.reactionFace():"pressed_hidden";
            case WRAPPED,HOOK->!state.reactionFace().isEmpty()?state.reactionFace():"pin_cry";
            case VIBRATE,BOX->!state.reactionFace().isEmpty()?state.reactionFace():"surprise";
            // Squeezed in the hand it cries, but what is done to it there (a scold, a flick, its hat pulled off) shows its own answer.
            case GRIP->!state.reactionFace().isEmpty()?state.reactionFace():"pressed_cry";
            // Held up in the hand it settles by what it feels toward the one holding it (the sudden lift is a short surprise reaction of its own).
            case LIFT->carriedFace(e);
            case ASSIST->"cry";
            // The still rump shown by a body that would not or could not dance: a hurt one cries through it, any other is shy.
            case RUMP->RumpDancer.hurting(e)?"cry":"ashamed";
            case SLIDE->!state.reactionFace().isEmpty()?state.reactionFace():"impact_teary";
            case ROLL->"flick_dull";
            default->"surprise";
        });
        // Held under a predator's wing, the body cries through the hold on the hold clock; no other face interrupts it.
        String pinnedFace=pinnedFace(e);
        if(!pinnedFace.isEmpty())return physical(pinnedFace);
        String clip=e.getAnimationId();
        long start=e.getAnimationStartTick();
        // A body out of breath mid-fight pants through its fighting face; only a body at rest from the fight gasps teary (HD-04).
        if (e.species().catchingBreath() && !e.isInWaterOrBubble() && !e.fighting()
                && (YukkuriAction.WATER_GASP.id().equals(clip) || e.predatorFlying() && e.species().sprintRequested()
                    || e.onGround() && (YukkuriAction.WADDLE.id().equals(clip) || YukkuriAction.RUN.id().equals(clip))))
            return physical("teary_pant"); // The face library plays both authored tear frames.
        if(YukkuriAction.sukkiri(clip)&&!e.body().dying())
            return physical(ExpressionClips.sukkiri(e.subspecies().assetId(),clip,Math.max(0,e.level().getGameTime()-start)/20f));
        // Only ready and win lock the authored sumo face; shove and push-out let the pushed-back body show its varied reaction face (the pusher still gets smug from group_sumo_push).
        if(YukkuriAction.sumoFixedFace(clip)&&!e.body().dying())
            return ExpressionClips.sample(e.subspecies().assetId(),clip,Math.max(0,e.level().getGameTime()-start)/20f,"smug");
        if(YukkuriAction.COUGH_MUKYU.id().equals(clip))
            return physical(ExpressionClips.sample(e.subspecies().assetId(),clip,Math.max(0,e.level().getGameTime()-start)/20f,"teary"));
        if(YukkuriAction.SNEEZE_C.id().equals(clip))
            return physical(ExpressionClips.sample(e.subspecies().assetId(),clip,Math.max(0,e.level().getGameTime()-start)/20f,"neutral"));
        if((YukkuriAction.COLD_THAW.id().equals(clip)||YukkuriAction.COLD_CURL.id().equals(clip))&&!e.body().dying())
            return physical(ExpressionClips.sample(e.subspecies().assetId(),clip,Math.max(0,e.level().getGameTime()-start)/20f,"cold"));
        if(YukkuriAction.STAMP.id().equals(clip))
            return physical(ExpressionClips.sample(e.subspecies().assetId(),clip,Math.max(0,e.level().getGameTime()-start)/20f,"angry"));
        if(YukkuriAction.REJECT_OR_SPIT.id().equals(clip)||YukkuriAction.SPIT_ALONE.id().equals(clip))
            return physical(ExpressionClips.sample(e.subspecies().assetId(),clip,Math.max(0,e.level().getGameTime()-start)/20f,"distaste_grimace"));
        if (clip.equals(e.life().braidMealClip()))
            return ExpressionClips.sample(e.assetId(), clip, (e.level().getGameTime()-start)/20f, "look_down");
        if (clip.equals(Behaviors.BIN_SNIFF) || clip.equals(Behaviors.BIN_NOSE_IN) || clip.equals(YukkuriAction.BIN_NOSE_IN_TAIL.id()))
            return ExpressionClips.sample(e.assetId(), clip, (e.level().getGameTime()-start)/20f, "neutral");
        if (HomeClaim.declaring(e) && clip.equals(e.reactionAction().id()))
            return ExpressionClips.sample(e.assetId(), clip, (e.level().getGameTime()-start)/20f, "smug");
        if(e.getBehaviorId().equals(Behaviors.ALICE_WATCH)||e.getBehaviorId().equals(Behaviors.ALICE_APPROACH))return e.getExpressionId();
        // F14 self-offering GIVE / dedicate(): stat-chosen moment row is the single face authority, exempt from FaceGate and overriding poison/hurt/dying.
        if (Behaviors.SELF_OFFER_GIVE.equals(e.getBehaviorId()))
            return physical(Moments.face(e.offering().giveMoment(), Math.max(0, e.level().getGameTime() - start) / 20f, e.offering().giveStartFace()));
        String reaction=state.reactionFace();
        if(!reaction.isEmpty()&&!angerOnFlight(e,reaction))return reaction;
        if(e.body().dying())return physical("blank_cry");
        String leakFace=e.mind().leakFace();
        if(!leakFace.isEmpty())return physical(leakFace);
        // Pain outranks the chase, but a body fighting on through one light wound keeps its fighting face (HD-04).
        if(e.body().condition().needsPainExpression()&&!e.fightsOn())return physical("cry");
        if(e.life().spicyTicks()>0)return physical("teary_tongue");
        String linger=state.lingerFace();
        if(!linger.isEmpty()&&!angerOnFlight(e,linger))return linger;
        if (source.equals("water_distress")) {
            var phase = e.waterDistress().airbornePlunge() ? WaterDistress.Phase.IMPACT : e.waterDistress().phase();
            if (e.profile().aquatic()) return aquaticWaterFace(phase);
            return ExpressionClips.sample(e.subspecies().assetId(), clip,
                    Math.max(0, e.level().getGameTime() - start) / 20f, nonAquaticWaterFace(phase));
        }
        // The published emotion row and the last frame of a flight precede the drain, weakness and resting faces.
        if (!source.equals(EMOTION_GOAL) && !source.equals("panic")) {
            String mood = e.mind().face("neutral");
            if (!mood.equals("neutral") && !angerOnFlight(e, mood)) return mood;
        }
        // What the body is doing right now keeps its own face; hunger, tiredness and mild injury do not repaint it.
        String activity = e.activityFace();
        if (!activity.isEmpty()) return activity;
        // Danger and contact keep their reaction faces; ordinary clips use the existing dry presets.
        // A drained body still chews its meal: the drain shows in its posture, the meal in its face.
        if(e.aftermathDrain()>0&&e.life().mealTicks()==0)switch(e.getBehaviorId()) {
            case Behaviors.FLEE, Behaviors.BOAT_ALARM_WAIT, Behaviors.ESCAPE_WATER, Behaviors.HAT_SLIPPING, Behaviors.SHELL_RETRACT,
                 Behaviors.PAIRING, Behaviors.HEAT_RELIEF, Behaviors.ALICE_ACT, Behaviors.RAPEM_HELD -> {}
            default -> { return baseline(e.aftermathDrain()==1?"teary":"blank_frown"); }
        }
        if(e.body().weak()||e.settlement().society().dejected())return baseline("teary");
        if (!e.life().isSleeping() && e.life().weakness() >= YukkuriLife.WEAKNESS_WARNING)
            return baseline(e.life().energy() <= 25 ? "sleepy" : "teary");
        switch(e.getBehaviorId()){
            case Behaviors.TOILET,Behaviors.GROUND_TOILET,Behaviors.BOAT_TOILET,Behaviors.TOILET_ACCIDENT,
                 Behaviors.FIRST_TOILET_ASSIST,Behaviors.FIRST_TOILET_WAIT,Behaviors.FIRST_TOILET_STIMULATED->{clip=e.getBehaviorId();start=e.getBehaviorStartTick();}
        }
        if (!e.getMomentId().isEmpty() && clip.equals(e.getAnimationId())) {
            String selected = Moments.face(e.getMomentId(), (e.level().getGameTime()-e.getAnimationStartTick())/20f, "");
            if (!selected.isEmpty()) return EcologyPresentation.expression(e, selected);
        }
        // A fading course is only the quiet background: a row or clip that paints a face of its own keeps it.
        String quiet = e.mind().fadingFace();
        String row = e.getExpressionId();
        // A boat call is a wait, not a farewell: the clip's authored tear spans are not the calling body's feeling (PD08).
        if (Behaviors.BOAT_CALL.equals(clip)) return quiet != null && row.equals("neutral") ? quiet : row;
        return ExpressionClips.sample(e.subspecies().assetId(),clip,Math.max(0,e.level().getGameTime()-start)/20f,
                quiet != null && row.equals("neutral") ? quiet : row);
    }

    /** A body bolting or in a threat response never wears an angry face (HD-04): a held fierce or puff beat yields to the fright. */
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
        publish(id, new Presentation(() -> ordinary(state, motion, behavior, actions, travelling && stillTicks < STILL_HOLD)));
    }

    private static YukkuriAction waterStruggle(YukkuriEntity e) {
        return e.waterDistress().tailFlail() ? YukkuriAction.WATER_STRUGGLE_TAIL : YukkuriAction.WATER_STRUGGLE;
    }

    private static Presentation waterDistress(PresentationAccess state, Motion m) {
        var e = state.owner();
        return new Presentation(() -> {
            // The water clock still records immersion and damage. A returning flier uses its real wings,
            // not the generic swimmer's hand bones (which are a predator's side locks).
            if (presentPredatorFlight(state)) { state.expression("teary"); return; }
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
            state.expression(e.profile().aquatic() ? aquaticWaterFace(phase) : nonAquaticWaterFace(phase));
            return;
        });
    }

    private static String aquaticWaterFace(WaterDistress.Phase phase) {
        return switch (phase) {
            case IMPACT -> "surprise";
            case EXHAUSTED -> "teary_pant";
            case RECOVER -> "closed_smile";
            default -> "neutral";
        };
    }

    private static String nonAquaticWaterFace(WaterDistress.Phase phase) {
        return switch (phase) {
            case IMPACT, STRUGGLE -> "horrified";
            case EXHAUSTED -> "pin_cry";
            case RECOVER -> "teary";
            default -> "horrified";
        };
    }

    /** The face of a body in a predator's pin or in its play hold: the closed-eye impact_teary bridges the first half second
     *  (no eye jump from a running cry), then one pin_cry is held through the whole repetitive struggle. */
    private static String pinnedFace(YukkuriEntity e) {
        float held = Pin.heldTicks(e);
        if (held < 0) held = ParentCarry.predatorHeldTicks(e);
        return held < 0 ? "" : held < 10 ? "impact_teary" : "pin_cry";
    }

    private static Presentation panic(PresentationAccess state, int panicTicks) {
        var e = state.owner();
        return new Presentation(() -> {
            // The panic owns nothing under a predator's hold: the body strains in place instead of running.
            String pinned = pinnedFace(e);
            if (!pinned.isEmpty()) {
                state.animation(YukkuriAction.STRUGGLE);
                state.expression(pinned);
                state.behavior(Behaviors.FLEE);
                return;
            }
            if (presentPredatorFlight(state)) { state.expression("surprise"); return; }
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
                state.expression("teary");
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
            state.expression("neutral");state.behavior(Behaviors.SHELL_RETRACT);return;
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

    /** One common action/start/expression tail for the selected ordinary behavior. */
    private static void ordinary(PresentationAccess state, Motion m, String behavior, Actions actions, boolean holdWalk) {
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
        // while still travelling (a route or steer in hand), hold the clip through STILL_HOLD ticks of zero travel against one-tick flicker;
        // a body that has stopped shows its standing clip at once. A facility movement is not the body's walk: the facility's declared
        // behaviour keeps its own clip for the whole movement.
        boolean showWalk = !e.coldStiff() && !e.life().isSleeping() && !e.playLife().inFacilityMovement()
                && Pin.heldTicks(e) < 0 && ParentCarry.predatorHeldTicks(e) < 0 && (
                m.distanceSquared() > 0.000001 && e.onGround()
                || holdWalk && stationary == YukkuriAction.IDLE);
        YukkuriAction action = state.requestedAction() != null ? state.requestedAction()
                : pose != null ? pose.action()
                : HomeClaim.declaring(e) ? e.reactionAction()
                : e.getVehicle() instanceof PlacedHatEntity placed ? hatRiderAction(state, placed, behavior)
                : e.isInWaterOrBubble() ? waterStruggle(e)
                // A bout's end pose plays through the loser's knock-back slide as well: the slide is the push-out.
                : e.reactionAction() != null && e.reactionAction().sumoEnd() && !e.life().isSleeping() ? e.reactionAction()
                : e.species().catchingBreath() && e.onGround() && !e.isPassenger() && m.distanceSquared() <= 0.000001
                        && (e.species().sprintRequested() || behavior.equals(Behaviors.THREAT_RETREAT) || behavior.equals(Behaviors.IDLE))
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
                        : e.body().dying() ? "blank_cry" : e.mind().face(e.body().weak() ||
                        e.settlement().society().dejected() ? "teary" : "neutral")));
    }

    /**
     * A young riding the placed catch hat: real sleep and meals win over a lingering newborn reaction, then cradle or brim by
     * where its feet are actually supported. The hat's owner never rides a cradle.
     */
    private static YukkuriAction hatRiderAction(PresentationAccess state, PlacedHatEntity hat, String behavior) {
        var e = state.owner();
        // A supported mother's delivery keeps the same clip and phase as on land; riding only supplies the hull tilt.
        if (behavior.equals(Behaviors.LABOR)) return e.family().cabinBirth() ? YukkuriAction.BOAT_LABOR : YukkuriAction.LABOR;
        if (behavior.equals(Behaviors.POSTPARTUM)) return EcologyPresentation.action(behavior);
        if (behavior.equals(Behaviors.HAT_WALK)) return EcologyPresentation.action(behavior);
        if (e.life().isSleeping()) return YukkuriAction.SLEEP;
        if (e.life().mealTicks() > 0) return EcologyPresentation.action(behavior);
        // Crawling, hopping and the first-toilet beats keep their own clips inside the hat.
        if (behavior.equals(Behaviors.NEWBORN_CRAWL) || behavior.equals(Behaviors.BOAT_TOILET) || behavior.equals(Behaviors.BOAT_RUMP_DANCE)
                || behavior.equals(Behaviors.FIRST_TOILET_WAIT) || behavior.equals(Behaviors.FIRST_TOILET_STIMULATED))
            return EcologyPresentation.action(behavior);
        // Its own reaction keeps its own clip aboard: startled by the rocking hull, afraid, relieved after a rescue, a
        // newborn's first wake. Only a reaction with a real clip replaces the seated pose.
        if (state.reactionTicks() > 0) {
            YukkuriAction reaction = EcologyPresentation.reaction(state.reactionEvent());
            // Seated, the land puff would sink the braid into the hull: the seated puff keeps it at its boat rest.
            if (reaction == YukkuriAction.PUFF) reaction = YukkuriAction.BOAT_PUFF;
            // Seated, a joy's dance is the hull's rump dance (face down in the hollow, rear over the brim), not the standing one.
            if (reaction == YukkuriAction.RUMP_DANCE) reaction = YukkuriAction.BOAT_RUMP_DANCE;
            if (reaction != YukkuriAction.IDLE) return reaction;
        }
        if (onBrim(hat, e)) return YukkuriAction.HAT_BRIM;
        return YukkuriAction.HAT_CRADLE;
    }
    /** The rider's feet are supported at the brim's top edge rather than down in the cavity. */
    public static boolean onBrim(PlacedHatEntity hat, YukkuriEntity e) {
        var support = hat.support(hat.frame().toLocal(e.position()), e);
        return support.isPresent() && support.getAsDouble() >= hat.profile().rimY() - 1e-6;
    }

    /** The running motor action's own clip as a known action; the single source of action clips and phases. */
    private record ActionPose(YukkuriAction action, long startTick) {}
    private static ActionPose actionPose(YukkuriEntity e) {
        var current = e.motor().current();
        if (current == null) return null;
        var pose = current.pose();
        return YukkuriAction.byId(pose.clip()).map(a -> new ActionPose(a, pose.startTick())).orElse(null);
    }

    /** Losing a hunt is not ownership, but real flight and the existing post-contact bite clock persist. */
    private static String predatorAnimation(YukkuriEntity e, Actions actions) {
        String animation = e.predator().animation();
        return actions == Actions.PREDATOR || e.predatorFlying() || "predator_bite".equals(animation)
                || Behaviors.PREDATOR_FLAP.equals(animation) ? animation : null;
    }

    /** The walk, or a reaction clip that carries its own steps (YukkuriAction.walks) played in its place while travelling. */
    private static YukkuriAction walking(YukkuriEntity e, String behavior) {
        if (e.isCrawling() && (e.body().weak() || e.body().footBurned())) return YukkuriAction.WEAK_CRAWL;
        if (BodyAbility.frail(e)) return YukkuriAction.FRAIL_WALK;
        var reaction = e.reactionAction();
        return e.runningGait(behavior) ? YukkuriAction.RUN : reaction != null && reaction.walks() ? reaction : YukkuriAction.WADDLE;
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
        // House behaviors and predator hunts own their body clips on the client.
        if (action != YukkuriAction.IDLE || behavior.startsWith(Behaviors.HOUSE_PREFIX) || actions == Actions.PREDATOR || e.isPassenger()) return action;
        if (reaction != null) return reaction;
        if (state.reactionTicks() > 0) action = EcologyPresentation.reaction(state.reactionEvent());
        if (action == YukkuriAction.IDLE && (e.operations().pinStruggling() || Pin.heldTicks(e) >= 0)) return YukkuriAction.STRUGGLE;
        // A strong feeling still running its course (mind/EmotionCourse) shows in the idle pose: drooping, trembling, sulking.
        var felt = action == YukkuriAction.IDLE && !e.life().isSleeping() ? e.mind().feeling().idle() : null;
        if (felt != null) return felt;
        return action == YukkuriAction.IDLE && (!e.life().hasAccessory() && !e.life().accessoryCustodied()
                || e.body().weak() || e.body().dying()
                || !e.life().isSleeping() && e.life().weakness() >= YukkuriLife.WEAKNESS_WARNING) ? YukkuriAction.DROOP : action;
    }
}
