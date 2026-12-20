package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Moments;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.entity.presentation.StateOverrides;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.life.EcologyMovement;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.perception.ThreatEvidence;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.world.entity.ai.goal.Goal;

/** Transient self-defence owned by the group component; it never reserves the attacker's movement. */
public final class PeerDefense extends Goal {
    /** Project design: at or below forty percent health, survival always wins over courage. */
    public static final float FLEE_HEALTH = .4f;
    /** Ticks between two answered puffs: a puff-back clip is 56 ticks and a teary one 64, plus a breath, so a repeated puff is answered again. */
    private static final int PUFF_COOLDOWN = 70;
    /** Whose puffs leave no lasting fear: blood and care kin, mates and the same family household (the same set that is "not a peer" elsewhere). */
    private static final Set<Bonds.Kin> FAMILY = EnumSet.of(Bonds.Kin.BIO, Bonds.Kin.CARE, Bonds.Kin.MATE, Bonds.Kin.HOUSEHOLD);
    private static final int ATTACKER_MEMORY = 80;
    private final YukkuriEntity entity;
    private final ThreatEvidence attackerEvidence = new ThreatEvidence();
    private final GoTo.Travel chaseTravel = new GoTo.Travel();
    private YukkuriEntity attacker;
    private long until;
    private int strikeWait;
    private String decision = "none";
    private double score;
    private boolean puffBack;
    private long nextPuffResponse;

    PeerDefense(YukkuriEntity entity) {
        this.entity = entity;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    public boolean active() { return attacker != null; }
    /** The peer it answers, or null; a puff-back display faces the same opponent. */
    public UUID opponent() { return attacker == null ? null : attacker.getUUID(); }
    /** Face while actively fighting or puffing back: fierce for harsh/bold fighters, angry for ordinary defenders. */
    public String activityFace() {
        if (!active()) return "";
        return puffBack ? StateOverrides.activity("defense.puff_back") : StateOverrides.activity("defense.fight", fierceAttacker() ? "fierce" : "");
    }
    private boolean fierceAttacker() {
        var t = entity.life().personality().temperament();
        return t.is(Gate.HARSH) || t.is(Gate.BOLD);
    }
    /** Existing strike cooldown, only while its combat goal still owns the response. */
    public int observedStrikeWait() { return active() && !puffBack ? strikeWait : 0; }
    public String activity() { return !active() ? null : puffBack ? Behaviors.SANCTION_DECLARE : Behaviors.SELF_DEFENSE; }
    public String detail() {
        return "defense=" + (attacker == null ? "none" : attacker.getUUID()) + " decision=" + decision + " score=" + Math.round(score);
    }

    /**
     * The answer to a directed puff that this body perceived ({@link Provocation#puffAt}, which owns the sight/hearing judgement).
     * Every answer is visible except mid-emergency, where the emergency is the answer (see {@link PuffAnswer}). Returns the answer it
     * gave, or "none" when the body cannot answer at all (asleep, in a procedure, riding, or a puff within its last {@link #PUFF_COOLDOWN} ticks).
     * {@code jeer}: the provocation is a jeer ({@link Provocation#jeerAt}); everything is decided the same way, but a flinch or a cry shows the
     * jeer's own performance (tears only in real terror, by age and self-control).
     */
    String receive(YukkuriEntity source, boolean jeer) {
        long now = entity.level().getGameTime();
        if (source == null || source == entity || !source.isAlive() || source.level() != entity.level()
                || !entity.isAlive() || entity.inert() || entity.life().isSleeping()
                || entity.operations().active() || entity.isCommandPlaying() || entity.isPassenger()) return "none";
        if (now < nextPuffResponse) {
            // Inside the answer cooldown the puff is still seen: a glance, unless the body is already showing its answer. The glance
            // face only displaces what may be displaced, so repeated puffs cannot strip a pain, danger or bound face.
            if (!active() && !entity.predator().hunting()) {
                entity.getLookControl().setLookAt(source, 30, 30);
                if (Performances.play(entity, "fear.puff_glance", Facts.of(""))) entity.beat("puff_glance", "");
            }
            return "none";
        }
        nextPuffResponse = now + PUFF_COOLDOWN;
        // What it was doing when the puff came decides whose words it answers with (asked before any answer stops it).
        boolean eatingCarrion = entity.cannibalism().eatingCarrion(), guarding = entity.cannibalism().guardingAgainst(source);
        var p = entity.life().personality();
        double size = Math.clamp(entity.getBbWidth() / Math.max(.01, source.getBbWidth()) - 1, -1, 1);
        // The puff itself frightens, and the fear lasts: it is in the relation before this answer is read, so repeats wear a body down.
        int arrival = PuffAnswer.arrivalFear(p.boldness(), size, Bonds.kin(entity, source, FAMILY));
        if (arrival > 0) p.relationshipChanged(source.getUUID(), 0, arrival);
        var bond = p.relation(source.getUUID());
        double esteem = SocialDisposition.selfEsteem(entity);
        double wariness = SocialDisposition.wariness(entity, bond);
        double insistence = SocialDisposition.insistence(p, esteem, wariness, bond);
        double hunger = contestingFood() ? PuffAnswer.hungerDesperation(entity.life().nutrition()) : 0;
        double confidence = SocialDisposition.confidence(esteem) * (1 - wariness);
        double combat = combatScore(source, bond.fear());
        var answer = PuffAnswer.decide(new PuffAnswer.Inputs(emergency(),
                entity.body().healthRatio() <= FLEE_HEALTH, wariness, confidence, size, p.intelligence(), p.boldness(), entity.newbornStage(), entity.pet().owner() != null,
                insistence >= .52 && combat >= 50 && refusal() == null && Contest.mayPush(entity, source), hunger));
        // Predators do not puff (user 2026-12-13): if a predator does not fight back, it meets a puff with a steady glance instead.
        if (answer == PuffAnswer.Answer.PUFF_BACK && entity.profile().dangerToYukkuri()) answer = PuffAnswer.Answer.CALM;
        String result = answer.id();
        GameplayLog.event(entity, "social", "puff response={} source={} sizeRatio={} intelligence={} calm={} friendliness={} boldness={} hunger={} fear={} esteem={} wariness={} closeness={} insistence={} combat={}",
                result, source.getUUID(), entity.getBbWidth()/Math.max(.01,source.getBbWidth()), p.intelligence(),
                PuffAnswer.calm(p.intelligence(), wariness), p.friendliness(), p.boldness(), hunger,
                bond.fear(), esteem, wariness, bond.closeness(), insistence, combat);
        switch (answer) {
            case DANGER_FIRST -> { return result; }
            case CALM -> {
                // A glance at the puffer: the plan goes on, but the puff was seen.
                entity.getLookControl().setLookAt(source, 30, 30);
                answerFace("puff_" + result, null, "pursed", "");
                return result;
            }
            case CRY, FLINCH -> {
                entity.getLookControl().setLookAt(source, 30, 30);
                boolean flinch = answer == PuffAnswer.Answer.FLINCH;
                if (jeer) jeerFlinch(entity.mind().feeling().terrified()
                        && (!flinch || entity.getRandom().nextDouble() >= Temperament.ramp(p.selfControl(), 30, 70)));
                else answerFace("puff_" + result, YukkuriAction.STARTLE, flinch ? "surprise" : "cry", flinch && eatingCarrion ? "corpse_eater_ashamed" : "afraid");
                // Only a body that was eating or going to eat a yukkuri's flesh is cut off from it: every other flinch is the startle alone.
                if (flinch && entity.cannibalism().eatingFlesh()) shrinkFromFlesh(source, p.boldness());
                return result;
            }
            case FLEE -> {
                // The fright shows at once, over any face it was holding (a smug hold must not ride the flight).
                // A guard that flees gives its watch up with its own words; a carrion eater is ashamed to have been caught.
                if (guarding) entity.cannibalism().guardYielded(source);
                answerFace("puff_flee", YukkuriAction.STARTLE, "surprise", guarding ? "corpse_guard_give_up" : eatingCarrion ? "corpse_eater_ashamed" : "afraid");
                var fix = perceivedFix(source);
                stop(); entity.cannibalism().driven(source); entity.life().interrupt(); entity.fleeFrom(fix); return result;
            }
            case ATTACK, PUFF_BACK -> {
                if (guarding) {
                    // The watch goes on whatever the eater answers: the guard only shows that it was met (a flight alone ends it, see FLEE).
                    entity.getLookControl().setLookAt(source, 30, 30);
                    var facts = Facts.of("").band(entity.cannibalism().guardAttacks() ? "harsh" : "plain");
                    Performances.play(entity, "anger.puff_guard_answer", facts);
                    entity.beat("puff_" + result, "");
                    return result;
                }
            }
        }
        // Preserve the same combat and interruption machinery used after a real peer attack.
        decision = result;
        score = combat;
        attacker = source;
        attackerEvidence.perceive(source, now, ATTACKER_MEMORY, false, source.profile().dangerToYukkuri(), false);
        puffBack = result.equals("puff_back");
        until = now + (puffBack ? YukkuriAction.PUFF.durationTicks() : 240);
        strikeWait = 12;
        entity.groupInteraction().stop(); entity.sanction().halt(); entity.cannibalism().driven(source);
        entity.social().stop(); entity.dailyLife().stop(); entity.playLife().stop(); entity.life().interrupt();
        // The answer shows now, forced over a smug or hold face it was wearing; a puff-back also plays its puff in start().
        // A carrion eater that stands up to the guard says so in its own words.
        entity.getLookControl().setLookAt(source, 30, 30);
        if (puffBack) {
            var facts = Facts.of(eatingCarrion ? "corpse_eater_defiant" : "puff");
            Performances.play(entity, "anger.puff_answer", facts);
            entity.beat("puff_" + result, facts.line());
        } else {
            var facts = Facts.of(eatingCarrion ? "corpse_eater_defiant" : "").band(fierceAttacker() ? "harsh" : "plain");
            Performances.play(entity, "anger.puff_stand", facts);
            entity.beat("puff_" + result, facts.line());
        }
        return result;
    }

    /** The visible answer to a jeer that startles or makes it cry: the jeer's own performance, forced over any face it held. */
    private void jeerFlinch(boolean tearful) {
        String line = tearful ? "shaken_after" : "";
        var facts = Facts.of(line).band(tearful ? "tearful" : "")
                .whenSpoken(spoken -> GameplayLog.event(entity, "social", "jeer flinch line={} spoken={}", line, spoken));
        boolean shown = Performances.play(entity, "fear.taunt_flinch", facts);
        GameplayLog.event(entity, "social", "jeer flinch shown={} face={} clip={}", shown,
                Moments.face(Moments.performanceRow("fear.taunt_flinch", facts), 0f, ""), Performances.clip("fear.taunt_flinch", facts));
    }

    /** The visible answer to a puff: forced over any face the body was holding, and logged as a beat so the shown face can be checked. */
    private void answerFace(String beat, YukkuriAction action, String face, String line) {
        if (action == null) entity.forceReaction(face, line, FaceRules.Tier.SHORT);
        else entity.forceReaction(action, face, line, FaceRules.Tier.SHORT);
        entity.beat(beat, line);
    }

    /** A true emergency is its own visible answer (a hunt beat in progress keeps its hunt face and speaks no startle line); nothing else outranks a puff. */
    private boolean emergency() {
        return entity.isPanicking() || entity.isOnFire() || entity.isInWaterOrBubble() || entity.family().prioritizesBirth()
                || entity.grief().protecting() || entity.life().hotFloor().active() || entity.predator().hunting();
    }

    /** Eating, or going to eat, a corpse or live prey: the puff is about that meal. */
    private boolean contestingFood() { return entity.cannibalism().eatingFlesh() || entity.life().mealTicks() > 0; }

    /**
     * A flinch at the puff of a body whose flesh it is eating or approaching breaks the meal: the bite goes back or is spat out as for any
     * interruption, and it takes a step back from the puffer, a timid one a little further (2.5-3.5 blocks).
     */
    private void shrinkFromFlesh(YukkuriEntity source, int boldness) {
        entity.cannibalism().driven(source);
        entity.life().interrupt();
        double reach = 2.5 + (1 - Temperament.ramp(boldness, 20, 85));
        var fix = perceivedFix(source);
        var route = fix == null ? null : entity.status().reactions().threat().flight().retreatRoute(fix.at(), reach);
        boolean back = route != null && SurfaceApproach.startRetreat(entity, route, 1.1);
        GameplayLog.event(entity, "social", "puff flinch broke meal source={} stepBack={} reach={}", source.getUUID(), back, reach);
    }

    /** Called only after a real hit, push, theft or drive-off attempt. No random draw or unconditional counter-hit. */
    public boolean respond(YukkuriEntity aggressor) {
        if (aggressor == null || aggressor == entity || !aggressor.isAlive() || aggressor.level() != entity.level()) return false;
        var personality = entity.life().personality();
        double ownPower = Contest.might(entity), otherPower = Contest.might(aggressor);
        score = combatScore(personality.boldness(), personality.fear(aggressor.getUUID()), ownPower, otherPower);
        String refusal = refusal();
        boolean defend = refusal == null && score >= 50;
        decision = defend ? "counterattack" : refusal == null ? "outmatched_or_afraid" : refusal;
        if (defend) {
            puffBack = false;
            boolean fresh = attacker != aggressor;
            attacker = aggressor;
            attackerEvidence.perceive(aggressor, entity.level().getGameTime(), ATTACKER_MEMORY, false, aggressor.profile().dangerToYukkuri(), true);
            until = entity.level().getGameTime() + 240;
            if (fresh) strikeWait = 12;
            entity.groupInteraction().stop();
            entity.sanction().halt();
            entity.social().stop();
            entity.dailyLife().stop();
            entity.playLife().stop();
            entity.life().interrupt();
            entity.life().personality().decided("defend_self");
            // It chose to hit back: the fright this blow raised becomes anger about this attacker instead (HD-04).
            entity.mind().feeling().fightBack(aggressor.getUUID());
            var counter = Facts.of("").band(fierceAttacker() ? "harsh" : "plain");
            Performances.play(entity, "anger.defense_counter", counter);
            entity.beat("defense_counter", "");
        } else stop();
        GameplayLog.limited(entity, "social", "defense_" + decision, 40,
                "self defense decision={} attacker={} health={}/{} energy={} boldness={} fear={} ownPower={} attackerPower={} score={}", () -> new Object[]{
                    decision, aggressor.getUUID(), entity.getHealth(), entity.getMaxHealth(), entity.life().energy(),
                    personality.boldness(), personality.fear(aggressor.getUUID()), ownPower, otherPower, score});
        return defend;
    }

    private double combatScore(YukkuriEntity aggressor, int fear) {
        return combatScore(entity.life().personality().boldness(), fear, Contest.might(entity), Contest.might(aggressor));
    }
    private static double combatScore(int boldness, int fear, double ownPower, double otherPower) {
        return boldness - fear * .5 + ContestOdds.mightEdge(ownPower, otherPower);
    }

    private String refusal() {
        if (entity.body().healthRatio() <= FLEE_HEALTH) return "low_health";
        if (!entity.isAlive() || entity.body().dying()) return "dying";
        if (entity.body().weak() || !entity.body().coreIntact()) return "body_unfit";
        if (entity.life().energy() < 15 || entity.life().nutrition() < 15) return "exhausted";
        if (entity.isOnFire() || entity.isInWaterOrBubble()) return "environment_danger";
        if (entity.inert() || entity.isPassenger() || entity.operations().active() || entity.isCommandPlaying()) return "movement_unavailable";
        return null;
    }

    /** Health can fall from wounds between hits, so the emergency handoff also runs from the component clock. */
    void clock() {
        if (strikeWait > 0) strikeWait--;
        checkOpponent();
    }

    /** A visibly routed opponent ends the exchange even if this body's last effort just spent its fighting reserve. */
    private void checkOpponent() {
        if (attacker == null) return;
        if (!attacker.isAlive() || attacker.isRemoved() || attacker.level() != entity.level()) { stop(); return; }
        if (!puffBack && endOnRetreat(false)) return;
        String reason = puffBack ? null : refusal();
        if (reason != null) retreat(reason);
        else if (!valid()) stop();
    }

    /** Any visible retreat ends pursuit. Only seeing its own landed blow drive that peer away changes learned fear. */
    private boolean endOnRetreat(boolean struck) {
        if (!entity.status().reactions().threat().acknowledgeRetreat(attacker)) return false;
        if (struck && attacker.isPanicking() && attacker.getLastHurtByMob() == entity) {
            var personality = entity.life().personality();
            UUID peer = attacker.getUUID();
            int before = personality.fear(peer);
            int after = personality.temperament().fearAfterVictory(before);
            if (after < before) {
                personality.relationshipChanged(peer, 0, after - before);
                GameplayLog.event(entity, "social", "self defense drove off attacker={} fear={} -> {} boldness={}",
                        peer, before, personality.fear(peer), personality.boldness());
            }
        }
        decision = "opponent_fled";
        stop();
        return true;
    }

    private ThreatEvidence.Fix perceivedFix(YukkuriEntity source) {
        long now = entity.level().getGameTime();
        if (Senses.sees(entity, source)) {
            return ThreatEvidence.Fix.of(source, now, false, source.profile().dangerToYukkuri());
        }
        var own = attackerEvidence.fix(now);
        if (own != null && own.id().equals(source.getUUID())) return own;
        var threat = entity.status().reactions().threat().evidence();
        return threat != null && threat.id().equals(source.getUUID()) ? threat : null;
    }

    private ThreatEvidence.Fix attackerFix() {
        if (attacker == null) return null;
        long now = entity.level().getGameTime();
        if (Senses.sees(entity, attacker)) {
            attackerEvidence.perceive(attacker, now, ATTACKER_MEMORY, false, attacker.profile().dangerToYukkuri(), false);
        }
        return attackerEvidence.fix(now);
    }

    private void retreat(String reason) {
        var threatId = attacker.getUUID();
        var fix = attackerFix();
        decision = reason;
        stop();
        entity.fleeFrom(fix);
        GameplayLog.event(entity, "social", "self defense retreat attacker={} reason={} health={}/{} energy={}",
                threatId, reason, entity.getHealth(), entity.getMaxHealth(), entity.life().energy());
    }

    private boolean valid() {
        var fix = attackerFix();
        return fix != null && entity.isAlive() && !entity.inert() && !entity.body().dying() && !entity.life().isSleeping()
                && !entity.isOnFire() && !entity.isInWaterOrBubble() && !entity.isPanicking()
                && fix.distanceSqr(entity) <= 144 && entity.level().getGameTime() < until;
    }

    @Override public boolean canUse() {
        checkOpponent();
        return active();
    }
    @Override public boolean canContinueToUse() { return canUse(); }
    @Override public boolean requiresUpdateEveryTick() { return true; }
    @Override public void start() {
        if (puffBack && attacker != null) {
            Provocation.puffAt(entity, attacker);
        }
    }
    @Override public void tick() {
        if (!canUse()) return;
        var target = attacker;
        var fix = attackerFix();
        if (fix == null) { stop(); return; }
        if (fix.perceived()) entity.getLookControl().setLookAt(fix.live(), 30, 30);
        else entity.getLookControl().setLookAt(fix.at().x, fix.at().y, fix.at().z, 30, 30);
        if (puffBack) { chaseTravel.stop(); EcologyMovement.halt(entity); return; }
        double reach = (entity.getBbWidth() + target.getBbWidth()) * .5 + .18;
        if (fix.distanceSqr(entity) > reach * reach || !fix.perceived() || !entity.hasLineOfSight(fix.live())) {
            if (!fix.perceived() && fix.distanceSqr(entity) <= reach * reach) { chaseTravel.stop(); return; }
            var at = fix.at();
            if (!chaseTravel.admits(entity, at)) return;
            var res = chaseTravel.tick("peer_defense_chase", entity, at, 1.2, until,
                    () -> entity.position().distanceToSqr(at) <= reach * reach);
            if (res == IntentRunner.Result.EXHAUSTED) GameplayLog.limited(entity, "social", "defense_path", 100,
                    "self defense approach blocked attacker={} distanceSqr={}", () -> new Object[]{fix.id(), fix.distanceSqr(entity)});
            return;
        }
        chaseTravel.stop();
        entity.getNavigation().stop();
        if (strikeWait > 0) return;
        strikeWait = 30;
        if (!entity.life().spendEnergy(2)) return;
        float before = target.getHealth();
        boolean accepted = target.hurt(entity.damageSources().mobAttack(entity), 1);
        GameplayLog.event(entity, "social", "self defense strike attacker={} accepted={} health={} -> {} energy={}",
                target.getUUID(), accepted, before, target.getHealth(), entity.life().energy());
        if (accepted) {
            Performances.play(entity, "anger.defense_strike", Facts.of("").band(fierceAttacker() ? "harsh" : "plain"));
            target.knockback(.25, entity.getX() - target.getX(), entity.getZ() - target.getZ());
            target.hurtMarked = true;
            if (attacker == target && target.isAlive() && !target.body().dying()) endOnRetreat(true);
        }
    }

    @Override public void stop() {
        if (attacker == null) return;
        GameplayLog.event(entity, "social", "self defense ended attacker={} decision={} health={} energy={}",
                attacker.getUUID(), decision, entity.getHealth(), entity.life().energy());
        attacker = null;
        attackerEvidence.clear();
        chaseTravel.stop();
        puffBack = false;
        entity.getNavigation().stop();
    }
}
