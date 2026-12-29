package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.dialogue.SpeechTiming;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.DomainHooks;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.event.HomeClaim;
import io.github.longshou.mcyukkuri.event.WildEvents;
import io.github.longshou.mcyukkuri.family.KinProtection;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.ExecutorGate.Step;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.perception.PersonAwareness;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.perception.ThreatEvidence;
import io.github.longshou.mcyukkuri.social.PersonMath.Attitude;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.status.CoverSearch;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.Identity;
import io.github.longshou.mcyukkuri.status.Reactions;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * What a body does about the person it has in mind ({@link PersonAwareness}), in this order: when one comes to talking distance it stops,
 * turns to them and looks, then answers by what it is ({@link PersonMath#answer}) and goes back to its life; a later approach gets a small
 * sign. It keeps its room, stands by its young, says so once when it is followed, and once it has lost them looks round whether they have
 * gone. It speaks of them only for a reason, and only near by. A body that sits in a hat on the water looks and asks from its seat; its
 * hull gives it its room (the aquatic drive reads the same awareness).
 */
public final class PersonGoal extends DriveGoal {
    private enum Act { MEET, SIGN, FOLLOWED, KEEP_OFF, STAND_BY, WATCH, HESITATE, STRAY_ASK, COMFORT, CHECK, LEAVE }
    private enum HesitatePhase { APPROACH, LOOK, BACK, PEEP }
    private enum AskPhase { APPROACH, HOLD, REFUSED }
    /**
     * Lost this long (ticks) it wonders where the person is, later each time it found them still there. First it glances where they were;
     * with nobody there it asks, and looks round this long.
     */
    private static final int LOST = 60, GLANCE = 24, LOOK_ROUND = 100;
    /** The least a person must have been on its mind for it to make sure they are gone, and to say so and be glad of it. */
    private static final double MINDED = .25;
    /** How long it keeps its eyes on the person once it has its room again. */
    private static final int SETTLE = 40, STAND_BY = 160, PUFF_EVERY = 240, WALK_LIMIT = 160, ACT_HOLD = 45, SIGN_HOLD = 24, WARY_HOLD = 60, INSOLENT_WAIT = 180;
    /** The shortest look at one who presses in before it answers. */
    private static final int FIRST_LOOK = 16;
    /** A young one is reached for within {@link #REACH} (blocks). */
    private static final double REACH = 1.5;
    /** Coming on again this soon (ticks) after it had drawn back to its room is pressing on. */
    private static final long PRESSED_ON = 600;

    private final YukkuriEntity body;
    private Act act;
    /** What the meeting in hand has settled on, null while it still looks. */
    private PersonMath.Answer answer;
    private LivingEntity from;
    /** Its wariness of the one it draws back from, as this began. */
    private double wary, watchStop = Double.NaN;
    private Vec3 stand;
    /** How fast it draws back, and its pause before slipping away. */
    private double pace;
    private int startleBeat;
    private final Set<BlockPos> tried = new HashSet<>();
    private int ticks, settled;
    private boolean cowers, lookedBack, insolentStood;
    /** The look and words belong to one stir; which lines a person has had is the speech matter's to remember. */
    private long watchedFor = -1, spokenFor = -1, askedFor = -1, glancesFor = -1, drewBackAt, puffAt, insolentAt;
    /** Whom it last drew back from as far as it wanted, and whom it was last insolent toward. */
    private UUID drewBackFrom, insolentTo;
    private boolean roomed;
    private String spokenReason = "";
    private int glances;
    /** Shared state for HESITATE (want to, dare not), STRAY_ASK, and 「慢慢来」 COMFORT acts. */
    private HesitatePhase hesitatePhase = HesitatePhase.APPROACH;
    private double hesitateStop = 3.5;
    private int hesitateTicks;
    private Vec3 hesitateStand, askPlayerStart;
    private long hesitateRepeepAt = Long.MAX_VALUE / 2, askDoneFor = -1;
    private UUID hesitateRepeepFor;
    private AskPhase askPhase = AskPhase.APPROACH;
    private ContactMath.StrayStyle askStyle = ContactMath.StrayStyle.TIMID;
    private double askStandDist = 2.6, askStartDist = 8.0;
    private int askPatience = 260, askHoldTicks, askUnseenTicks, refuseTicks;
    private boolean askSpoke, askRepeated, askLooked;
    private Vec3 refuseStand;
    private String comfortReason = "";
    private int comfortStayTicks, comfortHeldTicks;
    private boolean comfortSpoke;

    public PersonGoal(YukkuriEntity body) {
        super(body);
        this.body = body;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private PersonAwareness person() { return body.person(); }
    private long now() { return body.level().getGameTime(); }

    /** What it shows between its reactions, or null. */
    public String activity() {
        return act == Act.CHECK ? Behaviors.THREAT_WATCH : act != null && cowers ? Behaviors.THREAT_HIDE : null;
    }

    @Override protected boolean eligible() {
        return (Reactions.free(body) || Reactions.freeInHat(body)) && !body.isPanicking() && !body.isLeashed() && !body.life().isSleeping()
                && !body.status().reactions().threat().responding() && !body.kinWitness().engaged()
                && !body.predator().hunting() && !HomeClaim.retreating(body);
    }

    @Override protected List<Desire> wants() {
        var fix = person().fix();
        if (committed() && act != null) {
            var target = from != null ? from.getUUID() : fix == null ? null : fix.id();
            // What it has begun it sees through: having its room again is not the moment it turns its back,
            // and a retreat already moving toward its stand stays urgent even if turning away drops perceived() for a scan.
            boolean holdUrgent = act == Act.KEEP_OFF && stand != null;
            return target == null ? List.of() : List.of(offer(act, target, act == Act.KEEP_OFF ? Math.max(60, want(act)) : want(act), holdUrgent));
        }
        var sender = body.isPassenger() ? null : person().sender();
        if (sender != null) return List.of(offer(Act.KEEP_OFF, sender.getUUID(), 88));
        var comfort = comfortOffer();
        if (comfort != null) return List.of(offer(Act.COMFORT, comfort.player().getUUID(), want(Act.COMFORT)));
        if (fix == null) return List.of();
        var wanted = choose(fix);
        return wanted == null ? List.of() : List.of(offer(wanted, fix.id(), want(wanted)));
    }

    private PersonAwareness.ComfortTarget comfortOffer() {
        if (body.isPassenger() || WildEvents.reserved(body) || body.life().begging()) return null;
        if (person().knowsHarm() || "came_running".equals(person().reason())) return null;
        return person().comfortTarget();
    }

    private boolean hasYoungToMind() {
        if (!body.family().adult()) return false;
        if (body.getPassengers().stream().anyMatch(e -> e instanceof YukkuriEntity y && y.isAlive() && body.family().caresFor(y)))
            return true;
        return body.family().headcount().perceivedNow().stream().anyMatch(y -> y.isAlive() && body.family().caresFor(y));
    }

    private double strayAskScore(ThreatEvidence.Fix fix, Attitude attitude) {
        if (fix == null || !fix.perceived() || !(fix.live() instanceof Player player)) return -1;
        if (attitude == Attitude.KEEP_OFF || attitude == Attitude.GUARD) return -1;
        if (body.isPassenger() || body.status().identity() != Identity.STRAY || body.settlement().society().slave()) return -1;
        if (WildEvents.reserved(body) || person().ward() != null || hasYoungToMind() || body.life().begging()) return -1;
        if (person().knowsHarm() || "came_running".equals(person().reason()) || !person().canAsk(player.getUUID())) return -1;
        double bold = body.life().personality().boldness() / 100.0;
        double wish = person().wish();
        if (fix.distance(body) > ContactMath.strayRange(wish, bold)) return -1;
        int askers = person().visibleAskers(player.getUUID());
        double score = ContactMath.strayAskWant(wish, person().feltWariness(), bold, askers);
        if (score <= 0 && askers > 0) {
            GameplayLog.limited(body, "social", "stray_crowd", 200,
                    "stray ask held back crowd={} player={} wish={} wary={}", askers, player.getUUID(), round(wish), round(person().feltWariness()));
        }
        return score;
    }

    private Act choose(ThreatEvidence.Fix fix) {
        boolean insolentGone = insolentTo != null && insolentTo.equals(fix.id()) && !person().knowsHarm()
                && (!fix.perceived() && fix.age(now()) >= LOST * 3 || fix.perceived() && fix.distance(body) > PersonMath.NEAR + 2);
        if (insolentGone) return Act.LEAVE;
        if (!fix.perceived()) return person().minded() >= MINDED && fix.age(now()) >= LOST * (1 + (glancesFor == person().stirredAt() ? glances : 0)) ? Act.CHECK : null;
        // Hunger overcoming fear yields directly to the one begging path in YukkuriLife.
        if (body.life().begging() && !person().knowsHarm() && !"came_running".equals(person().reason())) return null;
        // Stop, turn and look first before every peaceful answer (rushes and blows skip MEET in PersonAwareness.approach).
        var greeting = person().greeting();
        if (greeting == PersonAwareness.Greeting.MEET) return Act.MEET;
        var attitude = person().attitude();
        if (person().followed()) return Act.FOLLOWED;
        if (!body.isPassenger() && person().press() > 0) return Act.KEEP_OFF;
        if (attitude == Attitude.GUARD && person().ward() != null
                && person().ward().getVehicle() != body
                && (!body.isPassenger() || person().ward().getRootVehicle() == body.getRootVehicle())
                && fix.at().distanceTo(person().ward().position()) < 6) return Act.STAND_BY;
        if (body.isPassenger() && person().press() > 0 && DomainHooks.escapes(body)) return null;
        if (strayAskScore(fix, attitude) > 0 && askDoneFor != person().stirredAt()) return Act.STRAY_ASK;
        if (greeting == PersonAwareness.Greeting.SIGN) return Act.SIGN;
        if (attitude == Attitude.INSOLENT && insolentTo != null && insolentTo.equals(fix.id())
                && !insolentStood && now() - insolentAt >= INSOLENT_WAIT && fix.distance(body) <= PersonMath.NEAR) {
            return Act.WATCH;
        }
        boolean repeep = fix.id().equals(hesitateRepeepFor) && now() >= hesitateRepeepAt;
        if (attitude == Attitude.HESITATE && !body.isPassenger() && (watchedFor != person().stirredAt() || repeep)) return Act.HESITATE;
        return attitude != Attitude.EASY && watchedFor != person().stirredAt() ? Act.WATCH : null;
    }

    private double want(Act of) {
        return switch (of) {
            case MEET -> 70;
            case FOLLOWED -> 66;
            case SIGN -> 62;
            case COMFORT -> 72;
            case STRAY_ASK -> {
                var fix = person().fix();
                double score = act == Act.STRAY_ASK ? 0.5 : Math.max(0, strayAskScore(fix, person().attitude()));
                yield 48 + 30 * Math.clamp(score, 0, 1);
            }
            case KEEP_OFF -> PersonMath.keepOffWant(person().press());
            // Beside a person that has done nothing for a while it goes about its day again.
            case STAND_BY -> (58 + 24 * body.life().personality().attachment() / 100.0) * (1 - .6 * person().quiet());
            case HESITATE -> 42 + 28 * person().wish();
            case WATCH -> 30 + 35 * person().alert();
            case CHECK -> 55 + 25 * person().minded();
            case LEAVE -> 60;
        };
    }

    private Desire offer(Act of, UUID target, double want) { return offer(of, target, want, false); }
    private Desire offer(Act of, UUID target, double want, boolean holdUrgent) {
        // Noticing somebody comes before the errand in hand.
        var tier = of == Act.MEET || of == Act.SIGN || of == Act.FOLLOWED
                || of == Act.KEEP_OFF && (holdUrgent || want >= PersonMath.keepOffWant(PersonMath.URGENT_PRESS)) ? Tier.URGENT : Tier.ORDINARY;
        return Desire.offer("person", of.name().toLowerCase(Locale.ROOT), target, want, 0, tier,
                () -> List.of(body.blockPosition(), target), () -> person().describe());
    }

    @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        String actionName = offer.desire().intentId();
        var sender = person().sender();
        var fix = person().fix();
        boolean sent = sender != null && sender.getUUID().equals(offer.desire().target());
        boolean comforting = "comfort".equals(actionName);
        var comfort = comforting ? comfortOffer() : null;
        if (comforting && comfort == null) return false;
        if (!sent && !comforting && fix == null) return false;
        act = sent ? Act.KEEP_OFF : comforting ? Act.COMFORT : choose(fix);
        if (act == null) return false;
        from = sent ? sender : comforting ? comfort.player() : fix.live();
        if (act != Act.CHECK && act != Act.LEAVE && from == null) return false;
        wary = sent ? SocialDisposition.humanWariness(body, sender, body.life().personality().relation(sender.getUUID()))
                : comforting ? SocialDisposition.humanWariness(body, from, body.life().personality().relation(from.getUUID()))
                : person().wariness();
        answer = null;
        ticks = settled = 0;
        cowers = lookedBack = roomed = false;
        pace = 1.1;
        startleBeat = 16;
        watchStop = Double.NaN;
        stand = null;
        tried.clear();
        hesitatePhase = HesitatePhase.APPROACH;
        hesitateTicks = 0;
        hesitateStand = null;
        askPhase = AskPhase.APPROACH;
        askHoldTicks = askUnseenTicks = refuseTicks = 0;
        askSpoke = askRepeated = askLooked = false;
        askPlayerStart = null;
        refuseStand = null;
        comfortReason = comforting ? comfort.reason() : "";
        comfortHeldTicks = 0;
        comfortSpoke = false;
        still();
        String reason = sent ? "sent_off" : comforting ? comfortReason : person().reason();
        String tone = SocialDisposition.tone(body, from);
        switch (act) {
            case KEEP_OFF -> {
                if (sent) {
                    boolean afraid = wary >= .62 || body.mind().feeling().disciplined()
                            || body.life().personality().temperament().is(Gate.TIMID);
                    express(afraid, false, reason, tone);
                    person().clearSender();
                } else if (spokenFor != person().stirredAt() || !reason.equals(spokenReason)) {
                    express(wary >= PersonMath.FEARED, true, reason, tone);
                }
                pickStand();
            }
            case MEET -> {
                watchedFor = person().stirredAt();
                facePerson();
                look(reason, "noticed", tone);
                GameplayLog.event(body, "social", "human notices target={} distance={} wariness={} ticks={}",
                        from.getUUID(), round(body.distanceTo(from)), round(wary), PersonMath.look(wary));
            }
            case SIGN -> {
                person().greeted();
                facePerson();
                if (wary > .3) look(reason, "looked", tone);
                else {
                    Performances.play(body, "neutral.human_look", Facts.of("").to(from).reason(reason).phase("looked").tone(tone));
                    body.fillIdleReactionClip(YukkuriAction.NOD);
                }
                GameplayLog.event(body, "social", "human sign target={} distance={}", from.getUUID(), round(body.distanceTo(from)));
            }
            case FOLLOWED -> {
                facePerson();
                sayFollowed(tone);
            }
            case WATCH -> {
                watchedFor = person().stirredAt();
                if (person().attitude() == Attitude.INSOLENT && insolentTo != null && insolentTo.equals(from.getUUID())
                        && !insolentStood && now() - insolentAt >= INSOLENT_WAIT && body.distanceTo(from) <= PersonMath.NEAR) {
                    insolentStood = true;
                    facePerson();
                    Performances.play(body, "anger.territory_warn", Facts.of("person_insolent_stand").to(from).reason("insolent_stand").phase("wary").tone("insolent"));
                    GameplayLog.event(body, "social", "human insolent stand target={} distance={}", from.getUUID(), round(body.distanceTo(from)));
                } else if (wary > .3 || "careful".equals(tone) || body.life().personality().boldness() >= 50) {
                    look(reason, person().stage().id(), tone);
                }
                GameplayLog.event(body, "social", "human watch target={} wariness={} attitude={} stage={} reason={} tone={} ticks={}",
                        from.getUUID(), round(wary), person().attitude(), person().stage().id(), reason, tone, PersonMath.look(wary));
            }
            case HESITATE -> {
                watchedFor = person().stirredAt();
                hesitateRepeepAt = Long.MAX_VALUE / 2;
                hesitateRepeepFor = null;
                var t = body.life().personality().temperament();
                hesitateStop = ContactMath.hesitateStop(person().wish(), person().feltWariness(), t.boldness() / 100.0);
                hesitatePhase = HesitatePhase.APPROACH;
                hesitateTicks = 0;
                GameplayLog.event(body, "social", "human hesitate target={} wish={} wariness={} stop={}",
                        from.getUUID(), round(person().wish()), round(wary), round(hesitateStop));
            }
            case STRAY_ASK -> beginStrayAsk(false);
            case COMFORT -> {
                person().greeted();
                comfortStayTicks = ContactMath.comfortStayTicks(body.life().personality().temperament());
            }
            case CHECK -> {
                if (glancesFor != person().stirredAt()) { glancesFor = person().stirredAt(); glances = 0; }
                glances++;
                GameplayLog.event(body, "person", "looks whether it has gone person={} lost_for={} minded={}", fix.id(), fix.age(now()), round(person().minded()));
            }
            case STAND_BY -> GameplayLog.event(body, "person", "stands by its young person={} young={}", from.getUUID(), person().ward().getUUID());
            case LEAVE -> {
                insolentTo = null;
                insolentStood = false;
                Performances.play(body, "anger.human_retreat", Facts.of("person_insolent_leave").to(from).reason("insolent_leave").phase("ended").tone("insolent"));
                GameplayLog.event(body, "social", "human insolent leave target={}", fix.id());
            }
        }
        return true;
    }

    @Override public boolean stillValid() {
        return act == Act.CHECK || act == Act.LEAVE || act != null && from != null && from.isAlive() && from.level() == body.level();
    }

    @Override public Step advance() {
        ticks++;
        return switch (act) {
            case MEET -> meet();
            case SIGN -> hold(SIGN_HOLD);
            case FOLLOWED -> hold(ACT_HOLD);
            case KEEP_OFF -> keepOff();
            case STAND_BY -> standBy();
            case WATCH -> person().press() > 0 ? Step.DONE : hold(PersonMath.look(wary));
            case HESITATE -> hesitateStep(false);
            case STRAY_ASK -> strayAsk();
            case COMFORT -> comfortStep();
            case CHECK -> check();
            case LEAVE -> Step.DONE;
        };
    }

    /** It keeps its eyes on the person this long; one rushing in ends that. */
    private Step hold(int span) {
        if ("came_running".equals(person().reason())) return Step.DONE;
        watchPerson();
        return ticks >= span ? Step.DONE : Step.RUNNING;
    }

    // ---- meeting -----------------------------------------------------------------------------------------------------------------

    /** Turned to them it looks, then answers by what it is. A rush or a blow cuts it short: that is answered as what it is. */
    private Step meet() {
        if ("came_running".equals(person().reason()) || person().knowsHarm()) {
            person().greeted();
            return Step.DONE;
        }
        if (answer == null) {
            if (body.distanceTo(from) > PersonMath.NEAR + 3.0) {
                person().greeted();
                return Step.DONE;
            }
            facePerson();
            if (ticks < PersonMath.look(wary) && !(ticks >= FIRST_LOOK && person().press() >= PersonMath.URGENT_PRESS)) return Step.RUNNING;
            person().greeted();
            answerPerson();
            ticks = 0;
            return answer == PersonMath.Answer.BEG ? Step.DONE : Step.RUNNING;
        }
        return switch (answer) {
            case AVOID -> avoid();
            case WATCH -> watchCloser();
            case HESITATE -> hesitateStep(false);
            case INSULT, GREET -> hold(ACT_HOLD);
            case BEG -> Step.DONE;
        };
    }

    private void answerPerson() {
        var p = body.life().personality();
        var t = p.temperament();
        var relation = p.relation(from.getUUID());
        var group = SocialDisposition.group(body);
        boolean owned = group == Disposition.Group.OWNED;
        boolean known = relation.closeness() >= BondLevels.TRUST_AT_20;
        boolean harmed = person().knowsHarm();
        answer = PersonMath.answer(person().attitude(), person().begCourage(), harmed);
        // One in a hat on the water answers from its seat.
        if (body.isPassenger() && (answer == PersonMath.Answer.AVOID || answer == PersonMath.Answer.BEG))
            answer = PersonMath.Answer.WATCH;
        String reason = person().reason();
        String tone = SocialDisposition.tone(body, from);
        double felt = wary * (1 - .55 * person().quiet());
        // The look is over: its held face would refuse what it answers with.
        body.cancelReaction();
        GameplayLog.event(body, "social", "human meet target={} answer={} attitude={} distance={} tone={}",
                from.getUUID(), answer, person().attitude(), round(body.distanceTo(from)), tone);
        // After looking first, an eligible free stray proceeds directly through its attitude to ask.
        if (answer != PersonMath.Answer.AVOID && answer != PersonMath.Answer.BEG
                && askDoneFor != person().stirredAt() && strayAskScore(person().fix(), person().attitude()) > 0) {
            act = Act.STRAY_ASK;
            beginStrayAsk(true);
            return;
        }
        switch (answer) {
            case AVOID -> {
                String cry = body.getRandom().nextDouble() < PersonMath.cryChance(felt, t.timid()) ? "person_slip_cry" : "";
                Performances.play(body, "fear.human_retreat", Facts.of(cry).to(from).reason(reason).phase(PersonMath.Stage.DRAW_BACK.id()).tone(tone));
                pace = PersonMath.retreatPace(felt, t.timid());
                startleBeat = PersonMath.startleBeat(felt);
                lookedBack = body.getRandom().nextDouble() < PersonMath.lookBackChance(felt, t.curious());
            }
            case WATCH -> {
                watchStop = PersonMath.watchCloserStop(t.boldness() / 100.0, t.curious(), wary, harmed, group == Disposition.Group.STRAY);
                String watchLine = group == Disposition.Group.STRAY && body.life().seeksOfferedFood(from) ? "person_food_in_hand"
                        : Double.isFinite(watchStop) ? "person_curious_watch" : "";
                if (watchLine.isEmpty()) look(reason, "wary", tone);
                else react("fear.human_watch", watchLine, reason, "wary", tone, t.boldness() >= 50 ? "bold" : "");
                body.fillIdleReactionClip(YukkuriAction.LOOK_AROUND);
                GameplayLog.event(body, "social", "human watch target={} wariness={} attitude={} stage={} reason={} tone={} stop={}",
                        from.getUUID(), round(wary), person().attitude(), person().stage().id(), reason, tone,
                        Double.isNaN(watchStop) ? "stay" : round(watchStop));
            }
            case HESITATE -> {
                hesitateStop = ContactMath.hesitateStop(person().wish(), felt, t.boldness() / 100.0);
                hesitatePhase = HesitatePhase.APPROACH;
                hesitateTicks = 0;
                hesitateStand = null;
                GameplayLog.event(body, "social", "human hesitate target={} wish={} wariness={} stop={}",
                        from.getUUID(), round(person().wish()), round(wary), round(hesitateStop));
            }
            case INSULT -> {
                boolean food = body.life().seeksOfferedFood(from);
                String line = food ? "person_insolent_food" : "person_insolent_near";
                insolentTo = from.getUUID();
                insolentAt = now();
                insolentStood = false;
                Performances.play(body, "anger.territory_warn", Facts.of(line).to(from).reason(food ? "food_in_hand" : "insolent_near").phase("wary").tone("insolent"));
                body.fillIdleReactionClip(YukkuriAction.PUFF);
                TauntPee.trySpray(body, from);
                GameplayLog.event(body, "social", "human insult target={} line={} distance={}", from.getUUID(), line, round(body.distanceTo(from)));
            }
            case GREET -> {
                react(wary >= .32 ? "fear.human_greeting_wary" : "joy.human_greeting",
                        known ? "person_known_near" : "person_stranger_near",
                        known ? "known_near" : "stranger_near", "approached", tone, "");
                body.fillIdleReactionClip(owned ? YukkuriAction.BOW : YukkuriAction.GREET);
            }
            case BEG -> {
                // Hand straight off to the single HungryBeg path in YukkuriLife.
                body.life().replanNow();
                GameplayLog.event(body, "social", "human beg handoff target={} courage={} nutrition={}",
                        from.getUUID(), round(person().begCourage()), Math.round(body.life().nutrition()));
            }
        }
    }

    /** A short beat facing them (shorter when panicked), then off to parent, den, cover, or away. */
    private Step avoid() {
        if (ticks < startleBeat) {
            facePerson();
            return Step.RUNNING;
        }
        if (ticks == startleBeat) pickStand();
        return keepOff();
    }

    /** Watches from where it is; only an exceptionally bold and curious wild one edges slightly closer. */
    private Step watchCloser() {
        if (person().press() >= PersonMath.URGENT_PRESS || "came_running".equals(person().reason())) return Step.DONE;
        if (!Double.isNaN(watchStop) && !body.isPassenger()) {
            double dist = body.distanceTo(from);
            if (dist > watchStop + .4 && ticks < WALK_LIMIT / 2) {
                var dest = SurfaceApproach.beside(body, from, watchStop, 1.0);
                if (dest != null && SurfaceApproach.walkResult(body, dest, from, .8) == SurfaceApproach.Result.MOVING)
                    return Step.RUNNING;
            }
            watchStop = Double.NaN;
            still();
        }
        return hold(WARY_HOLD);
    }

    private void sayFollowed(String tone) {
        person().answerFollowing();
        react("fear.human_watch", "person_keeps_following", "keeps_following", "wary", tone, "");
        GameplayLog.event(body, "social", "human followed target={} distance={}", from.getUUID(), round(body.distanceTo(from)));
    }

    private void look(String reason, String phase, String tone) {
        react("fear.human_watch", "", reason, phase, tone, body.life().personality().boldness() >= 50 ? "bold" : "");
    }

    // ---- its room ----------------------------------------------------------------------------------------------------------------

    /**
     * Shows a reaction to the person, with its line only where this matter (that person, this reason, this stage or a lesser one) has
     * not had it: a look or a retreat begun again shows face and motion alone.
     */
    private void react(String semantic, String line, String reason, String phase, String tone, String band) {
        // Words to a person are said at talking distance; farther off it only watches.
        if (from != null && body.distanceTo(from) > PersonMath.NEAR && !reason.startsWith("struck")) line = "";
        var matter = from == null || line.isEmpty() ? null : matter(semantic, reason, phase);
        boolean opens = matter != null && !body.speechMatterOpened(matter.key(), matter.severity());
        boolean shown = Performances.play(body, semantic,
                Facts.of(opens ? line : "").to(from).band(band).reason(reason).phase(phase).tone(tone));
        if (shown && opens) body.openSpeechMatter(matter.key(), matter.severity());
    }

    /** The speech matter a reaction to the one it draws from belongs to, as the line's own gate reads it. */
    private SpeechTiming.Matter matter(String semantic, String reason, String phase) {
        return SpeechTiming.matterFor(semantic, "", from.getUUID().toString(), reason, phase, 1, 1);
    }

    /** What it says of a harm done it, by the cause. */
    private static String harmLine(String reason) {
        return switch (reason) {
            case "came_running" -> "person_came_running";
            case "struck_me" -> "person_struck_me";
            case "struck_kin" -> "person_struck_kin";
            case "struck_friend" -> "person_struck_friend";
            case "struck_known" -> "person_struck_known";
            case "struck_peer" -> "person_struck_peer";
            case "sent_off" -> "person_sent_off";
            default -> "";
        };
    }

    /**
     * It draws back. Words only for a reason: a rush, a blow, being sent off, or the person coming on again after it had drawn back;
     * otherwise face and motion alone.
     */
    private void express(boolean afraid, boolean stamp, String reason, String tone) {
        if (stamp) { spokenFor = person().stirredAt(); spokenReason = reason; }
        String line = harmLine(reason);
        // A stranger struck: most who see it move away without a word, only a badly frightened timid one cries out.
        if ("struck_peer".equals(reason)
                && !(body.life().personality().temperament().is(Gate.TIMID) && body.person().wariness() >= .55)) line = "";
        if (line.isEmpty() && from != null && from.getUUID().equals(drewBackFrom) && now() - drewBackAt < PRESSED_ON
                && !reason.startsWith("struck"))
            line = "insolent".equals(tone) ? "person_insolent_stand" : "person_keeps_following";
        if ("sent_off".equals(reason) && "insolent".equals(tone)) line = "person_insolent_refuse";
        if (afraid) react("fear.human_retreat", line, reason, PersonMath.Stage.DRAW_BACK.id(), tone, "");
        else react("anger.human_retreat", line, reason, PersonMath.Stage.DRAW_BACK.id(), tone,
                body.life().personality().boldness() >= 50 ? "bold" : "");
    }

    /** Young go behind their parent; others to their den, behind cover, or an escape stand. With none they cower where they are. */
    private void pickStand() {
        int far = (int) Math.ceil(Math.max(3, person().room() - body.distanceTo(from) + 2));
        for (int attempt = 0; attempt < 4; attempt++) {
            Vec3 next = behindParent();
            if (next == null && attempt == 0) next = toDen();
            if (next == null && attempt <= 1) {
                BlockPos cover = CoverSearch.findCover(body, from.position(), attempt, p -> !tried.contains(p));
                if (cover != null && cover.distSqr(body.blockPosition()) <= 256) next = Vec3.atBottomCenterOf(cover);
            }
            if (next == null || tried.contains(BlockPos.containing(next))) next = CoverSearch.escapeStand(body, from, far, tried);
            if (next == null) break;
            tried.add(BlockPos.containing(next));
            var walk = SurfaceApproach.retreatResult(body, next, from, pace);
            if (walk == SurfaceApproach.Result.BLOCKED || walk == SurfaceApproach.Result.ARRIVED) continue;
            stand = next;
            logRetreat("moving=true stand=" + GameplayLog.at(next));
            return;
        }
        stand = null;
        cowers = true;
        SurfaceApproach.halt(body);
        if (wary >= PersonMath.FEARED)
            Performances.play(body, "fear.cower", Facts.of("").to(from).reason(person().reason()).phase("draw_back").tone(SocialDisposition.tone(body, from)));
        else
            Performances.play(body, "anger.human_cower", Facts.of("").to(from).reason(person().reason()).phase("draw_back").tone(SocialDisposition.tone(body, from)));
        logRetreat("moving=false response=cower");
    }

    private Vec3 toDen() {
        var home = body.life().homeStand();
        if (home == null || tried.contains(home)) return null;
        Vec3 at = Vec3.atBottomCenterOf(home);
        double distNow = body.distanceTo(from);
        if (at.distanceTo(from.position()) <= distNow + 1.0 || body.position().distanceTo(at) < 1.2
                || body.position().distanceTo(at) > 20 || !body.life().reachable(home, false)) return null;
        return at;
    }

    private void logRetreat(String how) {
        GameplayLog.event(body, "social", "human retreat identity={} player={} wariness={} {}", body.status().identity().id(), from.getUUID(), round(wary), how);
    }

    private Vec3 behindParent() {
        if (body.family().adult()) return null;
        var parent = body.level().getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(8),
                y -> y.isAlive() && Bonds.parentOf(y, body) && body.hasLineOfSight(y)).stream()
                .min(Comparator.comparingDouble(body::distanceToSqr)).orElse(null);
        if (parent == null || parent.distanceTo(from) < 1.5) return null;
        var away = parent.position().subtract(from.position()).multiply(1, 0, 1).normalize();
        var side = SurfaceApproach.floor(body, parent.position().add(away.scale((parent.getBbWidth() + body.getBbWidth()) / 2 + .15)));
        return side == null || body.position().distanceTo(side) < .4 ? null : side;
    }

    private Step keepOff() {
        String currentReason = person().reason();
        roomed |= person().press() == 0;
        if (from != null && person().followed()) sayFollowed(SocialDisposition.tone(body, from));
        boolean urgentEscalation = ("came_running".equals(currentReason)
                || "struck_me".equals(currentReason) || "struck_kin".equals(currentReason) || "struck_friend".equals(currentReason))
                && (spokenFor != person().stirredAt() || !currentReason.equals(spokenReason));
        if (urgentEscalation && from != null) {
            wary = Math.max(wary, person().wariness());
            express(wary >= PersonMath.FEARED, true, currentReason, SocialDisposition.tone(body, from));
        }
        if (stand != null) {
            var walk = SurfaceApproach.retreatResult(body, stand, from, pace);
            if (walk == SurfaceApproach.Result.ARRIVED || ticks > WALK_LIMIT) { stand = null; SurfaceApproach.halt(body); }
            else if (walk == SurfaceApproach.Result.BLOCKED && body.onGround()) pickStand();
            return Step.RUNNING;
        }
        // It has its room, or can get none: curious/less-panicked bodies look back; others stay turned away.
        // If the person still presses inside its room, stay crouched or pick another stand without dropping to idle and restarting at once.
        if (lookedBack || cowers) facePerson();
        if (++settled < SETTLE) return Step.RUNNING;
        var fix = person().fix();
        if (fix != null && fix.perceived() && person().press() > 0 && ticks < WALK_LIMIT * 2) {
            if (cowers) return Step.RUNNING;
            settled = 0;
            pickStand();
            return Step.RUNNING;
        }
        return Step.DONE;
    }

    // ---- its young ----------------------------------------------------------------------------------------------------------------

    private Step standBy() {
        var young = person().ward();
        if (young == null || ticks > STAND_BY) return Step.DONE;
        if (!body.isPassenger()) {
            var at = KinProtection.shieldStand(body, young, from.position());
            if (at != null && !at.equals(body.position()) && SurfaceApproach.walkResult(body, at, young, 1) == SurfaceApproach.Result.MOVING) return Step.RUNNING;
            SurfaceApproach.halt(body);
        }
        facePerson();
        if (from.distanceTo(young) < REACH && now() >= puffAt) {
            puffAt = now() + PUFF_EVERY;
            react("anger.territory_warn", "person_young_beside", "young_beside", "wary", SocialDisposition.tone(body, from), "");
        }
        return Step.RUNNING;
    }

    // ---- gone? --------------------------------------------------------------------------------------------------------------------

    /**
     * First to where the person was, then round behind it; one in a hat turns only its eyes. It asks only once that first glance found
     * nobody, and once for what the person did; one still angry with them asks nothing.
     */
    private Step check() {
        var fix = person().fix();
        if (fix == null || fix.perceived()) return Step.DONE;
        var at = fix.at();
        if (ticks == GLANCE && fears(fix.id()) && askedFor != person().stirredAt()) {
            askedFor = person().stirredAt();
            body.showReaction(body.life().personality().temperament().is(Gate.TIMID) ? "teary" : "concerned", "shaken_check", FaceRules.Tier.MEDIUM);
        }
        if (ticks < LOOK_ROUND / 2) body.getLookControl().setLookAt(at.x, at.y + 1, at.z);
        else if (body.isPassenger()) {
            double ang = Math.toRadians(SurfaceApproach.yaw(body.position(), at) + 140);
            body.getLookControl().setLookAt(body.getX() - Math.sin(ang) * 4, body.getEyeY(), body.getZ() + Math.cos(ang) * 4);
        }
        if (!body.isPassenger())
            SurfaceApproach.face(body, SurfaceApproach.yaw(body.position(), at) + (ticks < LOOK_ROUND / 2 ? 0 : 140));
        if (ticks < LOOK_ROUND) return Step.RUNNING;
        boolean stillHostile = body.danger().isHostile(fix.id());
        if (stillHostile) {
            GameplayLog.event(body, "person", "lost sight of harmer person={} after={} strength={}",
                    fix.id(), fix.age(now()), round(body.danger().offenseOf(fix.id()).strength()));
        } else {
            GameplayLog.event(body, "person", "believes the person gone person={} after={} minded={}", fix.id(), fix.age(now()), round(person().minded()));
        }
        boolean wasAfraid = fears(fix.id());
        boolean eased = body.mind().feeling().outlived(fix.id());
        if (wasAfraid && eased && !stillHostile) Performances.play(body, "joy.mood_turn", Facts.of("shaken_over").band("closing").reason(person().reason()).phase("ended").tone(person().tone()));
        person().believeGone();
        return Step.DONE;
    }

    private boolean fears(UUID person) {
        return person().minded() >= PersonMath.FEARED && body.mind().feeling().fears(person);
    }

    private void facePerson() {
        body.getLookControl().setLookAt(from, 30, 30);
        if (!body.isPassenger()) SurfaceApproach.face(body, SurfaceApproach.yaw(body.position(), from.position()));
    }

    /** On its guard it looks at the person out of the corner of its eyes, half turned to go; at ease it faces them. */
    private void watchPerson() {
        if (wary > .3 && !body.isPassenger()) SurfaceApproach.glanceAt(body, from.position());
        else facePerson();
    }

    private void still() { if (!body.isPassenger()) SurfaceApproach.halt(body); }

    // ---- hesitate (wants to, dares not), stray contact requests & 「慢慢来」 comfort ---------------------------------------------

    /** Approaches part of the way, stops and looks, retreats a couple steps (or to nearby cover), then peeps back. */
    private Step hesitateStep(boolean strayAsking) {
        if (person().knowsHarm() || "came_running".equals(person().reason())
                || person().attitude() == Attitude.KEEP_OFF || person().attitude() == Attitude.GUARD
                || (!body.isPassenger() && person().press() >= PersonMath.URGENT_PRESS)) return Step.DONE;
        hesitateTicks++;
        var t = body.life().personality().temperament();
        double dist = body.distanceTo(from);
        switch (hesitatePhase) {
            case APPROACH -> {
                if (dist <= Math.max(1.8, hesitateStop - 1.2)) {
                    enterHesitateBack();
                    return Step.RUNNING;
                }
                if (dist > hesitateStop + .35 && hesitateTicks < 100 && !body.isPassenger()) {
                    var dest = SurfaceApproach.beside(body, from, hesitateStop, .8);
                    if (dest != null && SurfaceApproach.walkResult(body, dest, from, .8) == SurfaceApproach.Result.MOVING)
                        return Step.RUNNING;
                }
                still();
                hesitatePhase = HesitatePhase.LOOK;
                hesitateTicks = 0;
                facePerson();
                String line = strayAsking ? "stray_ask_hesitate" : "";
                Performances.play(body, strayAsking ? "sad.beg_plea_keep" : "fear.human_watch",
                        Facts.of(line).to(from).reason(strayAsking ? "stray_ask_hesitate" : "want_contact").phase("wary").tone("timid"));
                body.fillIdleReactionClip(YukkuriAction.SHY);
                return Step.RUNNING;
            }
            case LOOK -> {
                facePerson();
                if (dist < Math.max(1.8, hesitateStop - 1.0)
                        || hesitateTicks >= ContactMath.hesitateLookTicks(person().feltWariness(), t.curious())) {
                    enterHesitateBack();
                }
                return Step.RUNNING;
            }
            case BACK -> {
                if (hesitateStand != null && hesitateTicks < 60 && !body.isPassenger()) {
                    var walk = SurfaceApproach.retreatResult(body, hesitateStand, from, .95);
                    if (walk == SurfaceApproach.Result.MOVING) return Step.RUNNING;
                }
                still();
                hesitateStand = null;
                hesitatePhase = HesitatePhase.PEEP;
                hesitateTicks = 0;
                facePerson();
                body.showReaction("shy_peek", "", FaceRules.Tier.MEDIUM);
                GameplayLog.event(body, "social", "human hesitate peek target={} dist={} stray_ask={}",
                        from.getUUID(), round(body.distanceTo(from)), strayAsking);
                return Step.RUNNING;
            }
            case PEEP -> {
                facePerson();
                if (hesitateTicks >= ContactMath.hesitatePeekTicks(person().wish(), t.curious())) {
                    hesitateRepeepFor = from.getUUID();
                    hesitateRepeepAt = now() + 240 + (int) Math.round(160 * t.timid());
                    // Its own hiding/peeping is never a refusal; only the player actually walking away counts.
                    if (strayAsking && askPlayerStart != null && from.position().distanceTo(askPlayerStart) > 4.0) {
                        triggerRefusal(ContactMath.Refusal.WALKED_AWAY);
                        return Step.RUNNING;
                    }
                    return Step.DONE;
                }
                return Step.RUNNING;
            }
        }
        return Step.DONE;
    }

    private void beginStrayAsk(boolean looked) {
        var p = body.life().personality();
        var t = p.temperament();
        var relation = p.relation(from.getUUID());
        var disp = SocialDisposition.disposition(body, from, relation, Disposition.Target.PERSON, false);
        double wishNow = person().wish();
        double felt = person().feltWariness();
        int askers = person().visibleAskers(from.getUUID());
        askStyle = ContactMath.strayStyle(t, wishNow, felt, disp.insolence());
        askPatience = ContactMath.askPatience(askStyle, t);
        askStartDist = body.distanceTo(from);
        askPlayerStart = from.position();
        askPhase = AskPhase.APPROACH;
        askHoldTicks = askUnseenTicks = refuseTicks = 0;
        askSpoke = askRepeated = false;
        askLooked = looked;
        refuseStand = null;
        hesitatePhase = HesitatePhase.APPROACH;
        hesitateTicks = 0;
        hesitateStand = null;
        askStandDist = switch (askStyle) {
            case PESTER -> ContactMath.pesterStand(t.boldness() / 100.0);
            case TIMID -> ContactMath.timidStand(felt, wishNow);
            case HESITATE -> ContactMath.hesitateStop(wishNow, felt, t.boldness() / 100.0);
        };
        hesitateStop = askStandDist;
        person().setAsking(from.getUUID());
        person().greeted();
        watchedFor = person().stirredAt();
        askDoneFor = person().stirredAt();
        GameplayLog.event(body, "social", "stray ask start player={} style={} wish={} wariness={} crowd={} stand={} patience={}",
                from.getUUID(), askStyle, round(wishNow), round(felt), askers, round(askStandDist), askPatience);
    }

    private void enterHesitateBack() {
        hesitatePhase = HesitatePhase.BACK;
        hesitateTicks = 0;
        BlockPos cover = CoverSearch.findCover(body, from.position(), 0, p -> p.distSqr(body.blockPosition()) <= 36);
        if (cover != null && cover.distSqr(body.blockPosition()) >= 2) {
            hesitateStand = Vec3.atBottomCenterOf(cover);
        } else {
            hesitateStand = CoverSearch.escapeStand(body, from, 2, Set.of());
        }
    }

    private Step strayAsk() {
        if (body.status().identity() != Identity.STRAY || body.pet().isPet()) return Step.DONE;
        if (body.life().mealTicks() > 0 || body.life().hasMouthFood()) return Step.DONE;
        if (askPhase == AskPhase.REFUSED) {
            if (refuseStand != null && ++refuseTicks < 45 && !body.isPassenger()) {
                var walk = SurfaceApproach.retreatResult(body, refuseStand, from, 1.0);
                if (walk == SurfaceApproach.Result.MOVING) return Step.RUNNING;
            }
            still();
            return Step.DONE;
        }
        if (person().consumePushedRefusal(from.getUUID())) {
            triggerRefusal(ContactMath.Refusal.PUSHED_AWAY);
            return Step.RUNNING;
        }
        if (person().knowsHarm() || "came_running".equals(person().reason())
                || person().attitude() == Attitude.KEEP_OFF || person().attitude() == Attitude.GUARD
                || (!body.isPassenger() && person().press() >= PersonMath.URGENT_PRESS)) return Step.DONE;
        if (askStyle == ContactMath.StrayStyle.HESITATE) {
            if (askPlayerStart != null && from.position().distanceTo(askPlayerStart) > 6.0) {
                triggerRefusal(ContactMath.Refusal.WALKED_AWAY);
                return Step.RUNNING;
            }
            return hesitateStep(true);
        }
        double dist = body.distanceTo(from);
        if (dist > Math.max(8.5, askStartDist + 3.5)) {
            triggerRefusal(ContactMath.Refusal.WALKED_AWAY);
            return Step.RUNNING;
        }
        if (!Senses.sees(body, from)) {
            if (++askUnseenTicks > 60) {
                triggerRefusal(ContactMath.Refusal.WALKED_AWAY);
                return Step.RUNNING;
            }
        } else {
            askUnseenTicks = 0;
        }
        if (askPhase == AskPhase.APPROACH) {
            if (dist > askStandDist + .35 && ticks < 140 && !body.isPassenger()) {
                var dest = SurfaceApproach.beside(body, from, askStandDist, 1.0);
                if (dest != null && SurfaceApproach.walkResult(body, dest, from, 1.0) == SurfaceApproach.Result.MOVING)
                    return Step.RUNNING;
            }
            still();
            askPhase = AskPhase.HOLD;
            askHoldTicks = 0;
        }
        facePerson();
        if (!askLooked) {
            if (++askHoldTicks < PersonMath.look(wary)) return Step.RUNNING;
            askLooked = true;
            askHoldTicks = 0;
        }
        if (!askSpoke) {
            askSpoke = true;
            speakStrayAsk(false);
        }
        askHoldTicks++;
        if (askStyle == ContactMath.StrayStyle.PESTER) {
            if (!askRepeated && askHoldTicks >= askPatience / 2) {
                askRepeated = true;
                speakStrayAsk(true);
            }
            if (dist > askStandDist + 1.0 && dist <= 4.5 && !body.isPassenger()) {
                var dest = SurfaceApproach.beside(body, from, askStandDist, .9);
                if (dest != null) SurfaceApproach.walkResult(body, dest, from, .9);
            } else {
                still();
            }
        }
        if (askHoldTicks >= askPatience) {
            triggerRefusal(ContactMath.Refusal.WALKED_AWAY);
            return Step.RUNNING;
        }
        return Step.RUNNING;
    }

    private void speakStrayAsk(boolean repeat) {
        var p = body.life().personality();
        var disp = SocialDisposition.disposition(body, from, p.relation(from.getUUID()), Disposition.Target.PERSON, false);
        boolean insolent = askStyle == ContactMath.StrayStyle.PESTER && disp.insolence() >= .35;
        String line = askStyle == ContactMath.StrayStyle.PESTER ? "stray_ask_pester" : "stray_ask_timid";
        String tone = insolent ? "insolent" : askStyle == ContactMath.StrayStyle.TIMID ? "timid" : SocialDisposition.tone(body, from);
        String semantic = insolent ? "anger.territory_warn" : "sad.beg_plea_keep";
        String reason = repeat ? line + "_again" : line;
        Performances.play(body, semantic, Facts.of(line).to(from).reason(reason).phase("approached").tone(tone));
        body.fillIdleReactionClip(insolent
                ? (body.getVariant().isPredator() ? YukkuriAction.STAMP : YukkuriAction.PUFF)
                : askStyle == ContactMath.StrayStyle.TIMID ? YukkuriAction.SHY : YukkuriAction.BEG);
        GameplayLog.event(body, "social", "stray ask spoke player={} style={} line={} tone={} repeat={}",
                from.getUUID(), askStyle, line, tone, repeat);
    }

    private void triggerRefusal(ContactMath.Refusal refusal) {
        var p = body.life().personality();
        var disp = SocialDisposition.disposition(body, from, p.relation(from.getUUID()), Disposition.Target.PERSON, false);
        var reaction = ContactMath.refusalReaction(refusal, p.temperament(), disp.insolence());
        person().noteRefused(from.getUUID(), refusal);
        person().clearAsking();
        askPhase = AskPhase.REFUSED;
        refuseTicks = 0;
        refuseStand = CoverSearch.escapeStand(body, from, 3, Set.of());
        String line = switch (reaction) {
            case CURSE -> "stray_refuse_curse";
            case SLINK -> "stray_refuse_slink";
            case DROOP -> "stray_refuse_droop";
        };
        String semantic = switch (reaction) {
            case CURSE -> "anger.human_retreat";
            case SLINK -> "sad.stray_snubbed";
            case DROOP -> "sad.plea_declined";
        };
        String tone = switch (reaction) {
            case CURSE -> "insolent";
            case SLINK -> "timid";
            case DROOP -> "polite";
        };
        Performances.play(body, semantic, Facts.of(line).to(from).reason("stray_refused_" + refusal.name().toLowerCase(Locale.ROOT)).phase("ended").tone(tone));
        body.fillIdleReactionClip(switch (reaction) {
            case CURSE -> body.getVariant().isPredator() ? YukkuriAction.STAMP : YukkuriAction.PUFF;
            case SLINK -> YukkuriAction.SHY;
            case DROOP -> YukkuriAction.DROOP;
        });
        GameplayLog.event(body, "social", "stray ask refused player={} reason={} style={} reaction={} cooldown={}",
                from.getUUID(), refusal.name().toLowerCase(Locale.ROOT), askStyle, reaction,
                Math.max(0L, person().askReadyAt(from.getUUID()) - now()));
    }

    /** Rare innocent kind body walks up to a tired or angry player, says 「慢慢来」, stays a moment, then leaves. */
    private Step comfortStep() {
        if (person().knowsHarm() || "came_running".equals(person().reason())) return Step.DONE;
        double dist = body.distanceTo(from);
        if (dist > ContactMath.COMFORT_RANGE + 4.0) return Step.DONE;
        boolean owned = body.pet().ownedBy(from.getUUID());
        double standDist = ContactMath.comfortStand(wary, owned);
        if (!comfortSpoke) {
            if (dist > standDist + .45 && ticks < 140 && !body.isPassenger()) {
                var dest = SurfaceApproach.beside(body, from, standDist, 1.0);
                if (dest != null && SurfaceApproach.walkResult(body, dest, from, 1.0) == SurfaceApproach.Result.MOVING)
                    return Step.RUNNING;
            }
            still();
            facePerson();
            comfortSpoke = true;
            person().markComforted(from.getUUID());
            String line = "player_angry".equals(comfortReason) ? "take_it_easy_angry" : "take_it_easy_tired";
            String semantic = "player_angry".equals(comfortReason) ? "joy.human_greeting" : "joy.comfort_nuzzle";
            String tone = "player_angry".equals(comfortReason) ? "careful" : "welcoming";
            Performances.play(body, semantic, Facts.of(line).to(from).reason("curious_approach").phase("approached").tone(tone));
            body.fillIdleReactionClip(YukkuriAction.GREET);
            GameplayLog.event(body, "social", "comfort take_it_easy player={} reason={} group={} stay={} line={}",
                    from.getUUID(), comfortReason, SocialDisposition.group(body), comfortStayTicks, line);
            return Step.RUNNING;
        }
        facePerson();
        return ++comfortHeldTicks >= comfortStayTicks ? Step.DONE : Step.RUNNING;
    }

    @Override public void end(String reason) {
        still();
        if (act == Act.STRAY_ASK) person().clearAsking();
        if (roomed && from != null) {
            drewBackFrom = from.getUUID();
            drewBackAt = now();
        }
        roomed = false;
        answer = null;
        act = null;
        from = null;
        stand = null;
        hesitateStand = null;
        refuseStand = null;
        cowers = false;
        watchStop = Double.NaN;
    }

    private static double round(double v) { return Math.round(v * 100) / 100.0; }
}
