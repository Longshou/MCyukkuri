package io.github.longshou.mcyukkuri.status;

import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.human.Custody;
import io.github.longshou.mcyukkuri.human.HumanNpc;
import io.github.longshou.mcyukkuri.perception.DangerMath;
import io.github.longshou.mcyukkuri.perception.DangerMath.WitnessKind;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.mind.ForcedCall;
import io.github.longshou.mcyukkuri.pet.rules.Penance;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.social.ProtectivePuff;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import java.util.Set;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

import static io.github.longshou.mcyukkuri.social.SocialDisposition.ramp;

/** One response to a committed event. The relation remembers the actor; existing goals own any flight. */
public final class PunishmentReaction {
    /** Fear of a human taught by an incident without a hurt (and by a flick), and by a strike or heavier blow, before the resistance shift. */
    private static final int LIGHT_FEAR = 12, BLOW_FEAR = 25;

    private enum Response {
        DEFIANT(YukkuriAction.PUFF, "puff_open", "puff"),
        FREEZE(YukkuriAction.BRACE, "horrified", ""),
        ENDURE(YukkuriAction.BRACE, "endure", ""),
        PLEAD(YukkuriAction.BEG, "teary", "plea_spare"),
        ESCAPE(YukkuriAction.TREMBLE, "afraid", "afraid_human"),
        SHRINK(YukkuriAction.DROOP, "teary_frown", ""),
        TURN_TO_KIN(YukkuriAction.BRACE, "teary", ""),
        PROTECT(YukkuriAction.PUFF, "puff_open", "protect_taunt");

        final YukkuriAction action;
        final String face, line;
        Response(YukkuriAction action, String face, String line) {
            this.action = action;
            this.face = face;
            this.line = line;
        }

        void show(YukkuriEntity body, LivingEntity focus) {
            body.getLookControl().setLookAt(focus, 30, 30);
            body.forceReaction(action, face, line, focus);
        }
    }

    public static boolean isHuman(Entity actor) { return actor instanceof Player || actor instanceof HumanNpc; }

    public static boolean decidesAsPlantParent(YukkuriEntity parent, YukkuriEntity child, LivingEntity actor) {
        return isHuman(actor) && Custody.samePlantStock(parent, child) && ProtectivePuff.parentOf(child, parent);
    }

    public static void human(YukkuriEntity target, LivingEntity punisher, String incident) {
        target.status().reactions().threat().humanIncident(punisher, incident);
    }

    /**
     * Repeated forced greeting or unwanted naming that reached torment.
     * Right after a house-rule misdeed by its own owner, the whole streak counts as ONE mild, woundless punishment;
     * otherwise it is cruelty only (no obedience lesson, witnesses still react).
     */
    public static void forcedCall(YukkuriEntity target, LivingEntity caller, ForcedCall.Outcome outcome, String incident) {
        if (!target.isAlive() || target.body().dying() || caller == null) return;
        boolean human = isHuman(caller);
        if (human && target.pet().ownedBy(caller.getUUID())) {
            var age = target.pet().conscience().breachAge(caller.getUUID());
            boolean freshBreach = age.isPresent() && age.getAsLong() <= 1200;
            if (freshBreach && outcome.countPunishment()) {
                int fear = Math.max(2, outcome.fearGain() / 2);
                target.pet().disciplined(caller.getUUID(), false, fear, 0.7f);
                target.pet().conscience().treatedBy(caller, Penance.Verdict.PUNISHED, false);
                GameplayLog.event(target, "punishment", "victim actor={} incident={} response=mild_lesson breach_age={} stage={}",
                        caller.getUUID(), incident, age.getAsLong(), outcome.stage());
            } else if (!freshBreach && outcome.countPunishment()) {
                GameplayLog.event(target, "punishment", "victim actor={} incident={} response=cruelty stage={}",
                        caller.getUUID(), incident, outcome.stage());
            }
        } else if (outcome.countPunishment()) {
            GameplayLog.event(target, "punishment", "victim actor={} incident={} response=cruelty stage={}",
                    caller.getUUID(), incident, outcome.stage());
        }
        witness(target, caller, incident, WitnessKind.FORCED, false, 0f);
    }

    static int recordHuman(YukkuriEntity target, LivingEntity punisher, String incident, float loss) {
        var mind = target.life().personality();
        int before = mind.fear(punisher.getUUID());
        if (target.isAlive() && !target.body().dying()) {
            double resistance = (2 * mind.boldness() + mind.selfControl()) / 3.0;
            // A flick (half a heart) teaches the fear of a scold, a strike (1.5) and anything heavier the full fear of a blow (I 6).
            double base = loss <= 0 ? LIGHT_FEAR : LIGHT_FEAR + (BLOW_FEAR - LIGHT_FEAR) * ramp(loss, .5, 1.5);
            float factor = target.mind().careDamping(punisher.getUUID(), "blow", 300).factor();
            int gain = (int) Math.round(base * (1.25 - .5 * ramp(resistance, 35, 70)) * factor);
            target.pet().disciplined(punisher.getUUID(), loss > 0, gain, factor);
        } else GameplayLog.event(target, "punishment", "victim actor={} incident={} response=collapse", punisher.getUUID(), incident);
        // A parent paying penance to this very owner takes the child's punishment as its own verdict (before it is a mere witness).
        target.pet().conscience().treatedBy(punisher, Penance.Verdict.PUNISHED, loss > 0);
        target.person().harmed(punisher, target, loss);
        witness(target, punisher, incident, WitnessKind.HURT, loss > 0, loss);
        return before;
    }

    public static final int PEER_FEAR_GAIN = 12;

    public static void peer(YukkuriEntity target, YukkuriEntity punisher, String incident, boolean handled) {
        // Sanction already recorded its affinity change and handed active bullying choices off; an accepted bite recorded its damage relation.
        if (handled) witness(target, punisher, incident, WitnessKind.HURT, false, 0.5f);
        else respond(target, punisher, incident, 0, PEER_FEAR_GAIN, false);
    }

    /** A handover has a visible response without adding a punishment memory. */
    public static String handover(YukkuriEntity target, LivingEntity other, String defiantLine) {
        var contact = SocialDisposition.contact(target, other);
        double control = ramp(target.life().personality().selfControl(), 30, 80);
        double unease = ramp(target.mind().unease(), 35, 80);
        double freeze = contact.wariness() * (.35 + .65 * control);
        double plead = (.4 * contact.wariness() + .6 * unease) * (1 - .65 * control);
        double insult = contact.insistence();
        var response = insult > Math.max(freeze, plead) ? Response.DEFIANT : plead > freeze ? Response.PLEAD : Response.FREEZE;
        target.interruptSpeech();
        target.getLookControl().setLookAt(other, 30, 30);
        // Being handed over is not a blow: a plea asks not to be taken away, not to be spared.
        target.forceReaction(response.action, response.face, switch (response) {
            case DEFIANT -> defiantLine;
            case PLEAD -> "handover_plea";
            default -> response.line;
        }, other);
        return response.name();
    }

    private static void respond(YukkuriEntity target, YukkuriEntity punisher, String incident,
                                int closenessChange, int fearGain, boolean humanInjury) {
        if (!target.isAlive() || target.body().dying()) {
            GameplayLog.event(target, "punishment", "victim actor={} incident={} response=collapse",
                    punisher.getUUID(), incident);
            witness(target, punisher, incident, WitnessKind.HURT, humanInjury, 0.5f);
            return;
        }
        if (target.mind().nonYukkuri()) {
            GameplayLog.event(target, "punishment", "victim actor={} incident={} response=non_yukkuri",
                    punisher.getUUID(), incident);
            witness(target, punisher, incident, WitnessKind.HURT, humanInjury, 0.5f);
            return;
        }
        var personality = target.life().personality();
        int before = personality.fear(punisher.getUUID());
        personality.relationshipChanged(punisher.getUUID(), closenessChange, fearGain);
        int fear = personality.fear(punisher.getUUID());
        if (!ThreatHide.shouldOverwritePeer(false, target.groupInteraction().defense().active(), target.isPanicking())) {
            GameplayLog.event(target, "punishment", "victim actor={} incident={} response=kept_active fear={} -> {}",
                    punisher.getUUID(), incident, before, fear);
            witness(target, punisher, incident, WitnessKind.HURT, humanInjury, 0.5f);
            return;
        }
        double wary = ramp(fear, 15, 65);
        double esteem = ramp(SocialDisposition.selfEsteem(target), 40, 65);
        double bold = ramp(personality.boldness(), 30, 80);
        double control = ramp(personality.selfControl(), 30, 80);
        double unease = ramp(target.mind().unease(), 40, 85);
        int wounds = target.body().condition().painSeverity();
        double sound = ramp(target.body().healthRatio(), .45, .95) * (1 - .3 * ramp(wounds, 0, 5));
        double energy = ramp(target.life().energy(), 25, 60);
        boolean exit = target.isPanicking() && energy > 0 && Reactions.free(target)
                && target.onGround() && !target.isLeashed() && !target.body().weak()
                && !target.shellRetraction().available() && !target.grief().protecting()
                && CoverSearch.escapeStand(target, punisher, 5, Set.of()) != null;
        var response = Response.DEFIANT;
        double best = (.45 * esteem + .32 * bold + .23 * sound) * (1 - wary) * (1 - .45 * unease);
        double freeze = (.28 + .38 * (1 - bold) + .34 * unease) * (.55 + .45 * wary) * (exit ? .65 : 1);
        if (freeze > best) { best = freeze; response = Response.FREEZE; }
        double endure = control * (.28 + .37 * sound + .35 * (1 - unease)) * (1 - .5 * wary);
        if (endure > best) { best = endure; response = Response.ENDURE; }
        double plead = (.43 * wary + .37 * unease + .20 * (1 - bold)) * (1 - .62 * control)
                * (1 - .35 * esteem) * (.9 + .25 * (1 - sound));
        if (plead > best && Senses.sees(target, punisher)) { best = plead; response = Response.PLEAD; }
        double escape = (.52 * wary + .28 * unease + .20 * energy) * (.55 + .45 * sound);
        if (exit && escape > best) response = Response.ESCAPE;

        var feeling = target.mind().feeling();
        switch (response) {
            case DEFIANT, PROTECT -> feeling.begin(EmotionCourse.Kind.RAGE, .6f, punisher.getUUID(), target.blockPosition());
            case FREEZE, ENDURE, PLEAD, SHRINK, TURN_TO_KIN, ESCAPE -> {
                target.setLastHurtByMob(punisher);
                feeling.frightened(.6f);
            }
        }
        target.interruptSpeech();
        response.show(target, punisher);
        GameplayLog.event(target, "punishment", "victim actor={} incident={} response={} fear={} -> {} health={} wounds={} unease={} exit={}",
                punisher.getUUID(), incident, response, before, fear, target.getHealth(), wounds, target.mind().unease(), exit);
        witness(target, punisher, incident, WitnessKind.HURT, humanInjury, 0.5f);
    }

    private static void witness(YukkuriEntity target, LivingEntity punisher, String incident, WitnessKind kind, boolean humanInjury, float loss) {
        int range = LearnedFear.WITNESS_RANGE;
        for (var observer : target.level().getEntitiesOfClass(YukkuriEntity.class, target.getBoundingBox().inflate(range),
                body -> Senses.perceivedHarm(body, target, punisher))) {
            // The visible choice is any awake seer's; the remembered fear keeps the witness-learning population.
            // The penance owns that parent's answer (struggle, then the ending): no witness reaction or learned flight over it.
            if (observer.pet().conscience().payingTo(punisher) && ProtectivePuff.parentOf(target, observer)) continue;
            // Same-owner housemates watching a rule-penance punishment learn and react via Conscience.witnessDiscipline instead of a silent shrink.
            if (target.pet().conscience().taking(punisher) && observer.pet().isPet() && observer.pet().ownedBy(punisher.getUUID())
                    && !ProtectivePuff.parentOf(target, observer)) continue;
            // Hearing the blow moves a witness; only seeing the punisher at it teaches fear of the punisher.
            if (Senses.sawHarm(observer, target, punisher)) {
                if (LearnedFear.eligible(observer) && !observer.operations().active())
                    LearnedFear.remember(observer, target, punisher, incident);
                if (DangerMath.recordsWitnessHarm(kind, isHuman(punisher))) observer.person().harmed(punisher, target, loss);
            }
            // One that stands up for its kin or pleads for it answers that way (family/KinWitness), not with a flinch of its own.
            if (observer.kinWitness().answers(target, punisher)) continue;
            boolean glass = !observer.hasLineOfSight(target) || !observer.hasLineOfSight(punisher);
            if (decidesAsPlantParent(observer, target, punisher)) {
                String choice = observer.kinProtection().witnessed(target, punisher, humanInjury);
                GameplayLog.event(observer, "punishment", "witness victim={} actor={} incident={} response={} glass={}",
                        target.getUUID(), punisher.getUUID(), incident, choice, glass);
                continue;
            }
            boolean parent = ProtectivePuff.parentOf(target, observer);
            var mind = observer.life().personality();
            double nerves = .55 * (1 - ramp(mind.boldness(), 25, 75))
                    + .25 * ramp(mind.fear(punisher.getUUID()), 0, 65) + .20 * ramp(observer.mind().unease(), 40, 85);
            double composure = .30 + .60 * ramp(mind.selfControl(), 30, 80);
            double attachment = ramp(mind.attachment(), 30, 80);
            boolean kin = observer.life().canRecognize(target) && Bonds.careOrMate(observer, target);
            var reaction = nerves > composure ? Response.SHRINK : Response.FREEZE;
            if (kin && attachment > Math.max(nerves, .45)) {
                reaction = parent && Senses.sees(target, observer)
                        && nerves < .4 ? Response.PROTECT : Response.TURN_TO_KIN;
            }
            if (parent && humanInjury && ProtectivePuff.humanWitness(observer, target, punisher)) reaction = Response.PROTECT;
            reaction.show(observer, reaction == Response.TURN_TO_KIN ? target : punisher);
            GameplayLog.event(observer, "punishment", "witness victim={} actor={} incident={} response={} glass={}",
                    target.getUUID(), punisher.getUUID(), incident, reaction, glass);
        }
    }

    private PunishmentReaction() {}
}
