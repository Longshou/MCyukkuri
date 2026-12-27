package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.DomainHooks;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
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
import io.github.longshou.mcyukkuri.perception.ThreatEvidence;
import io.github.longshou.mcyukkuri.social.PersonMath.Attitude;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.status.CoverSearch;
import io.github.longshou.mcyukkuri.status.GameplayLog;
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
import net.minecraft.world.phys.Vec3;

/**
 * What a body does about the person it has in mind ({@link PersonAwareness}): it looks at one it has just noticed, keeps its room, stands
 * by its young, and once it has lost them looks round whether they have gone. Its strength is the attitude's own, so it stands in the
 * ranking beside every other want. A person who sent the body off (a scold, a refused meal) is stepped back from the same way. A body
 * that sits in a hat on the water looks and asks from its seat; its hull gives it its room (the aquatic drive reads the same awareness).
 */
public final class PersonGoal extends DriveGoal {
    private enum Act { KEEP_OFF, STAND_BY, WATCH, CHECK, CURIOUS_APPROACH, INGRATIATE, INSOLENT_SHOO }
    /**
     * Lost this long (ticks) it wonders where the person is, later each time it found them still there. First it glances where they were;
     * with nobody there it asks, and looks round this long.
     */
    private static final int LOST = 60, GLANCE = 24, LOOK_ROUND = 100;
    /** The least a person must have been on its mind for it to make sure they are gone, and to say so and be glad of it. */
    private static final double MINDED = .25;
    /** How long it keeps its eyes on the person once it has its room again. */
    private static final int SETTLE = 40, STAND_BY = 160, PUFF_EVERY = 240, WALK_LIMIT = 160, ACT_HOLD = 45, SHOO_COOLDOWN = 240;
    private static final double CURIOUS_STOP = 2.8, INGRATIATE_STOP = 2.6, SHOO_RANGE = 7.5;

    private final YukkuriEntity body;
    private Act act;
    private LivingEntity from;
    /** Its wariness of the one it draws back from, as this began. */
    private double wary;
    private Vec3 stand;
    private final Set<BlockPos> tried = new HashSet<>();
    private int ticks, settled;
    private boolean cowers, acted;
    /** The look, words and one-shot acts belong to one stir; spoken stage+reason keys belong to one person matter. */
    private long watchedFor = -1, spokenFor = -1, askedFor = -1, glancesFor = -1, actedFor = -1, shooReadyAt, puffAt;
    private String spokenReason = "";
    private UUID saidPerson;
    private long saidMatter = -1;
    private final Set<String> saidKeys = new HashSet<>();
    private int glances;

    public PersonGoal(YukkuriEntity body) {
        super(body);
        this.body = body;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private PersonAwareness person() { return body.person(); }
    private long now() { return body.level().getGameTime(); }

    /** What it shows between its reactions, or null. */
    public String activity() {
        return act == Act.CHECK ? Behaviors.THREAT_WATCH : act == Act.KEEP_OFF && cowers ? Behaviors.THREAT_HIDE : null;
    }

    @Override protected boolean eligible() {
        return (Reactions.free(body) || Reactions.freeInHat(body)) && !body.isPanicking() && !body.isLeashed() && !body.life().isSleeping()
                && !body.status().reactions().threat().responding() && !body.kinWitness().engaged()
                && !body.predator().hunting();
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
        if (fix == null) return List.of();
        var wanted = choose(fix);
        return wanted == null ? List.of() : List.of(offer(wanted, fix.id(), want(wanted)));
    }

    private Act choose(ThreatEvidence.Fix fix) {
        if (!fix.perceived()) return person().minded() >= MINDED && fix.age(now()) >= LOST * (1 + (glancesFor == person().stirredAt() ? glances : 0)) ? Act.CHECK : null;
        var attitude = person().attitude();
        double distance = fix.distance(body);
        var live = fix.live();
        if (!body.isPassenger() && person().press() > 0) return Act.KEEP_OFF;
        if (attitude == Attitude.GUARD && person().ward() != null
                && person().ward().getVehicle() != body
                && (!body.isPassenger() || person().ward().getRootVehicle() == body.getRootVehicle())
                && fix.at().distanceTo(person().ward().position()) < 6) return Act.STAND_BY;
        if (body.isPassenger() && person().press() > 0 && DomainHooks.escapes(body)) return null;
        if (!body.isPassenger() && live != null && distance <= SHOO_RANGE && now() >= shooReadyAt
                && actedFor != person().stirredAt() && person().quiet() < .6
                && body.life().personality().relation(live.getUUID()).closeness() < BondLevels.TRUST_AT_20
                && !body.mind().feeling().subdued() && body.life().personality().boldness() >= 60
                && !person().knowsHarm() && SocialDisposition.disposition(body, live).insolence() >= .38)
            return Act.INSOLENT_SHOO;
        if (!body.isPassenger() && actedFor != person().stirredAt()) {
            if (attitude == Attitude.CURIOUS) return Act.CURIOUS_APPROACH;
            if (attitude == Attitude.INGRATIATE) return Act.INGRATIATE;
        }
        return attitude != Attitude.EASY && attitude != Attitude.INGRATIATE && watchedFor != person().stirredAt() ? Act.WATCH : null;
    }

    private double want(Act of) {
        return switch (of) {
            case KEEP_OFF -> PersonMath.keepOffWant(person().press());
            case INSOLENT_SHOO -> 54;
            // Beside a person that has done nothing for a while it goes about its day again.
            case STAND_BY -> (58 + 24 * body.life().personality().attachment() / 100.0) * (1 - .6 * person().quiet());
            case CURIOUS_APPROACH, INGRATIATE -> 38 + 22 * (1 - person().quiet());
            case WATCH -> 30 + 35 * person().alert();
            case CHECK -> 55 + 25 * person().minded();
        };
    }

    private Desire offer(Act of, UUID target, double want) { return offer(of, target, want, false); }
    private Desire offer(Act of, UUID target, double want, boolean holdUrgent) {
        var tier = of == Act.KEEP_OFF && (holdUrgent || want >= PersonMath.keepOffWant(PersonMath.URGENT_PRESS)) ? Tier.URGENT : Tier.ORDINARY;
        return Desire.offer("person", of.name().toLowerCase(Locale.ROOT), target, want, 0, tier,
                () -> List.of(body.blockPosition(), target), () -> person().describe());
    }

    @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        var sender = person().sender();
        var fix = person().fix();
        boolean sent = sender != null && sender.getUUID().equals(offer.desire().target());
        if (!sent && fix == null) return false;
        act = sent ? Act.KEEP_OFF : choose(fix);
        if (act == null) return false;
        from = sent ? sender : fix.live();
        wary = sent ? SocialDisposition.humanWariness(body, sender, body.life().personality().relation(sender.getUUID())) : person().wariness();
        ticks = settled = 0;
        cowers = false;
        acted = false;
        stand = null;
        tried.clear();
        still();
        String reason = sent ? "sent_off" : person().reason();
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
            case INSOLENT_SHOO -> {
                actedFor = person().stirredAt();
                shooReadyAt = now() + SHOO_COOLDOWN;
                spokenFor = person().stirredAt();
                spokenReason = reason;
                facePerson();
                Performances.play(body, "anger.territory_warn", Facts.of(claimSpeech("draw_back:insolent_shoo") ? "person_insolent_shoo" : "").to(from)
                        .reason("insolent_stand").phase(PersonMath.Stage.DRAW_BACK.id()).tone(tone));
                body.fillIdleReactionClip(YukkuriAction.PUFF);
                GameplayLog.event(body, "social", "human insolent shoo target={} distance={} tone={}", from.getUUID(), round(body.distanceTo(from)), tone);
            }
            case CURIOUS_APPROACH -> {
                actedFor = person().stirredAt();
                GameplayLog.event(body, "social", "human curious approach target={} distance={} tone={}", from.getUUID(), round(body.distanceTo(from)), tone);
            }
            case INGRATIATE -> {
                actedFor = person().stirredAt();
                GameplayLog.event(body, "social", "human ingratiate target={} distance={} tone={}", from.getUUID(), round(body.distanceTo(from)), tone);
            }
            case WATCH -> {
                watchedFor = person().stirredAt();
                var stage = person().stage();
                String watchKey = (stage == PersonMath.Stage.NOTICED || stage == PersonMath.Stage.LOOKED ? "notice" : stage.id()) + ":" + reason;
                boolean calmNotice = stage == PersonMath.Stage.NOTICED || stage == PersonMath.Stage.LOOKED;
                if (wary > .3 || "careful".equals(tone) || "struck_peer".equals(reason) || "struck_known".equals(reason)) {
                    String line = "";
                    boolean silentStranger = "struck_peer".equals(reason)
                            && !(body.life().personality().temperament().is(Gate.TIMID) && wary >= .55);
                    if (!silentStranger && claimSpeech(watchKey) && !(calmNotice && saidKeys.contains("approached:curious_approach"))) {
                        line = calmNotice && "stranger_near".equals(reason) && wary < .45 && !"insolent".equals(tone)
                                ? "person_curious_watch" : personLine(reason, tone);
                    }
                    Performances.play(body, "fear.human_watch", Facts.of(line).to(from)
                            .band(body.life().personality().boldness() >= 50 ? "bold" : "")
                            .reason(reason).phase(stage.id()).tone(tone));
                    body.fillIdleReactionClip(YukkuriAction.LOOK_AROUND);
                } else if (body.life().personality().boldness() >= 50) {
                    Performances.play(body, "neutral.human_look", Facts.of("").to(from)
                            .reason(reason).phase(stage.id()).tone(tone));
                }
                GameplayLog.event(body, "social", "human watch target={} wariness={} attitude={} stage={} reason={} tone={} ticks={}",
                        from.getUUID(), round(wary), person().attitude(), stage.id(), reason, tone, PersonMath.look(wary));
            }
            case CHECK -> {
                if (glancesFor != person().stirredAt()) { glancesFor = person().stirredAt(); glances = 0; }
                glances++;
                GameplayLog.event(body, "person", "looks whether it has gone person={} lost_for={} minded={}", fix.id(), fix.age(now()), round(person().minded()));
            }
            case STAND_BY -> GameplayLog.event(body, "person", "stands by its young person={} young={}", from.getUUID(), person().ward().getUUID());
        }
        return true;
    }

    @Override public boolean stillValid() {
        return act == Act.CHECK || act != null && from != null && from.isAlive() && from.level() == body.level();
    }

    @Override public Step advance() {
        ticks++;
        return switch (act) {
            case KEEP_OFF -> keepOff();
            case STAND_BY -> standBy();
            case INSOLENT_SHOO -> {
                if ("came_running".equals(person().reason())) yield Step.DONE;
                facePerson();
                yield ticks >= ACT_HOLD ? Step.DONE : Step.RUNNING;
            }
            case CURIOUS_APPROACH -> approachAndAct(CURIOUS_STOP, true);
            case INGRATIATE -> approachAndAct(INGRATIATE_STOP, false);
            case WATCH -> {
                if (person().press() > 0 || "came_running".equals(person().reason())) yield Step.DONE;
                watchPerson();
                yield ticks >= PersonMath.look(wary) ? Step.DONE : Step.RUNNING;
            }
            case CHECK -> check();
        };
    }

    // ---- its room ----------------------------------------------------------------------------------------------------------------

    /** Claims one spoken key per person matter so restarting an act in the same stage/reason does not repeat the line, while a new matter after leaving can speak again. */
    private boolean claimSpeech(String key) {
        UUID who = from == null ? null : from.getUUID();
        if (who == null) return false;
        long currentMatter = person().fix() != null ? person().matter() : saidMatter;
        if (!who.equals(saidPerson) || currentMatter != saidMatter) {
            saidPerson = who;
            saidMatter = currentMatter;
            saidKeys.clear();
        }
        return saidKeys.add(key);
    }

    /** Cause-specific person dialogue event for the current reason and settled tone (never bare "afraid"). */
    private static String personLine(String reason, String tone) {
        return switch (reason) {
            case "came_running" -> "person_came_running";
            case "struck_me" -> "person_struck_me";
            case "struck_kin" -> "person_struck_kin";
            case "struck_friend" -> "person_struck_friend";
            case "struck_known" -> "person_struck_known";
            case "struck_peer" -> "person_struck_peer";
            case "keeps_following" -> "person_keeps_following";
            case "sent_off" -> "person_sent_off";
            case "young_beside" -> "person_young_beside";
            case "food_in_hand" -> "person_food_in_hand";
            case "tool_in_hand" -> "person_tool_in_hand";
            case "curious_approach" -> "person_curious_approach";
            case "ingratiate" -> "person_ingratiate";
            case "insolent_stand" -> "person_insolent_stand";
            case "known_near" -> "person_known_near";
            default -> "welcoming".equals(tone) || "polite".equals(tone) ? "person_curious_watch" : "person_stranger_near";
        };
    }

    /** Why it draws back is said and shown once per matter+stage+reason escalation; flickering calm reasons do not repeat a retreat line. */
    private void express(boolean afraid, boolean stamp, String reason, String tone) {
        if (stamp) { spokenFor = person().stirredAt(); spokenReason = reason; }
        boolean escalation = "came_running".equals(reason) || "keeps_following".equals(reason)
                || "struck_me".equals(reason) || "struck_kin".equals(reason) || "struck_friend".equals(reason) || "sent_off".equals(reason);
        boolean firstRetreat = saidKeys.stream().noneMatch(k -> k.startsWith("draw_back:"));
        // Most strangers watching a blow only watch or move away silently; only a timid alarmed witness speaks.
        boolean silentStranger = "struck_peer".equals(reason)
                && !(body.life().personality().temperament().is(Gate.TIMID) && body.person().wariness() >= .55);
        String line = !silentStranger && (escalation || firstRetreat) && claimSpeech(PersonMath.Stage.DRAW_BACK.id() + ":" + reason)
                ? personLine(reason, tone) : "";
        var facts = Facts.of(line).to(from).reason(reason).phase(PersonMath.Stage.DRAW_BACK.id()).tone(tone);
        if (afraid) Performances.play(body, "fear.human_retreat", facts);
        else Performances.play(body, "anger.human_retreat", facts.band(body.life().personality().boldness() >= 50 ? "bold" : ""));
    }

    /** CURIOUS and INGRATIATE as real visible acts: edge closer (stopping safely short) then greet/peek or bow/beg with settled tone. */
    private Step approachAndAct(double stopDist, boolean curious) {
        if (person().press() > 0 || "came_running".equals(person().reason())) return Step.DONE;
        if (!acted) {
            double dist = body.distanceTo(from);
            if (dist > stopDist + .4 && ticks < WALK_LIMIT) {
                var dest = SurfaceApproach.beside(body, from, stopDist, 1.0);
                if (dest != null && SurfaceApproach.walkResult(body, dest, from, .85) == SurfaceApproach.Result.MOVING)
                    return Step.RUNNING;
            }
            acted = true;
            ticks = 0;
            still();
            facePerson();
            String tone = SocialDisposition.tone(body, from);
            boolean offered = body.life().seeksOfferedFood(from);
            boolean owned = SocialDisposition.group(body) == Disposition.Group.OWNED;
            if (curious) {
                boolean warm = "welcoming".equals(tone) || "polite".equals(tone);
                String line = claimSpeech("approached:curious_approach") ? (warm ? "person_curious_approach" : "person_curious_watch") : "";
                var facts = Facts.of(line).to(from).reason("curious_approach").phase("approached").tone(tone);
                Performances.play(body, warm ? "joy.human_greeting" : "fear.human_watch", facts);
                body.fillIdleReactionClip(warm ? YukkuriAction.GREET : YukkuriAction.LOOK_AROUND);
            } else if (owned) {
                String line = claimSpeech("approached:curious_approach") ? "person_curious_approach" : "";
                var facts = Facts.of(line).to(from).reason("stranger_near").phase("approached").tone("polite");
                Performances.play(body, "joy.human_greeting", facts);
                body.fillIdleReactionClip(YukkuriAction.BOW);
            } else {
                String actReason = offered ? "food_in_hand" : "ingratiate";
                String line = claimSpeech("approached:" + actReason) ? (offered ? "person_food_in_hand" : "person_ingratiate") : "";
                var facts = Facts.of(line).to(from).reason(actReason).phase("approached").tone(tone);
                if (offered) Performances.play(body, "sad.beg_food", facts.band("ask"));
                else Performances.play(body, "fear.human_greeting_wary", facts);
                body.fillIdleReactionClip(YukkuriAction.BEG);
            }
            return Step.RUNNING;
        }
        facePerson();
        return ticks >= ACT_HOLD ? Step.DONE : Step.RUNNING;
    }

    /** A young one goes behind the parent it sees; any other to a stand that gives it its room. With none it cowers where it is. */
    private void pickStand() {
        int far = (int) Math.ceil(Math.max(3, person().room() - body.distanceTo(from) + 2));
        for (int attempt = 0; attempt < 3; attempt++) {
            var next = behindParent();
            if (next == null || tried.contains(BlockPos.containing(next))) next = CoverSearch.escapeStand(body, from, far, tried);
            if (next == null) break;
            tried.add(BlockPos.containing(next));
            var walk = SurfaceApproach.retreatResult(body, next, from, 1.1);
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
        boolean urgentEscalation = ("came_running".equals(currentReason) || "keeps_following".equals(currentReason)
                || "struck_me".equals(currentReason) || "struck_kin".equals(currentReason) || "struck_friend".equals(currentReason))
                && (spokenFor != person().stirredAt() || !currentReason.equals(spokenReason));
        if (urgentEscalation && from != null) {
            wary = Math.max(wary, person().wariness());
            express(wary >= PersonMath.FEARED, true, currentReason, SocialDisposition.tone(body, from));
        }
        if (stand != null) {
            var walk = SurfaceApproach.retreatResult(body, stand, from, 1.1);
            if (walk == SurfaceApproach.Result.ARRIVED || ticks > WALK_LIMIT) { stand = null; SurfaceApproach.halt(body); }
            else if (walk == SurfaceApproach.Result.BLOCKED && body.onGround()) pickStand();
            return Step.RUNNING;
        }
        // It has its room, or can get none: it keeps its eyes on the person a moment before it goes on with its day.
        // If the person still presses inside its room, stay crouched or pick another stand without dropping to idle and restarting at once.
        facePerson();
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
        if (from.distanceTo(young) < 3 && now() >= puffAt) {
            puffAt = now() + PUFF_EVERY;
            String line = claimSpeech("wary:young_beside") ? "person_young_beside" : "";
            Performances.play(body, "anger.territory_warn", Facts.of(line).to(from).reason("young_beside").phase("wary").tone(SocialDisposition.tone(body, from)));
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
        GameplayLog.event(body, "person", "believes the person gone person={} after={} minded={}", fix.id(), fix.age(now()), round(person().minded()));
        boolean wasAfraid = fears(fix.id());
        boolean eased = body.mind().feeling().outlived(fix.id());
        if (wasAfraid && eased) Performances.play(body, "joy.mood_turn", Facts.of("shaken_over").band("closing").reason(person().reason()).phase("ended").tone(person().tone()));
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

    @Override public void end(String reason) {
        still();
        act = null;
        from = null;
        stand = null;
        cowers = false;
    }

    private static double round(double v) { return Math.round(v * 100) / 100.0; }
}
