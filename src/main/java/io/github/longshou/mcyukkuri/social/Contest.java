package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.dialogue.NativeDialogue;
import io.github.longshou.mcyukkuri.dialogue.SpeechTurn;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.FaceMood;
import io.github.longshou.mcyukkuri.entity.presentation.FaceTier;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.entity.presentation.PresentationFit;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.motor.action.Face;
import io.github.longshou.mcyukkuri.social.ContestOdds.Level;
import io.github.longshou.mcyukkuri.social.ContestOdds.Side;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;

/**
 * The shared contest performance of two bodies after one {@link Prize} (a bed at its lip, a loose food portion, a free play
 * station, an ownerless doll), played inside a {@link GroupInteractionGoal} bout. The odds are drawn once at the start
 * ({@link ContestOdds}): the gap of will and might decides who is ahead, and the pair's heat decides which of the five ways they
 * settle it — a polite bow, a complaining give-way, a friendly sumo, a cheek-puffing standoff, or a short real fight. The prize
 * says only what it is, how badly a body wants it and what the verdict does to each body.
 */
public final class Contest {
    static final int VERDICT_LAG = 10;
    /** A winner's smug beat is seen for this long before it reaches for the prize (the low end of a short face hold), so the prize's own first face cannot paint over it. */
    public static final int GLOAT_TICKS = 30;
    private static final int SHOVE_ENERGY = 2;
    /** The polite bow and the winner's thanks, then the prize is taken. */
    private static final int POLITE_BOW = 30, POLITE_THANKS = 64, POLITE_END = 96;
    /** The loser's complaint and the winner's claim. */
    private static final int COMPLAIN_LINE = 30, COMPLAIN_END = 86;
    /** Three shoves at contact, then the decisive push-out that hands over the prize; a steady 1.4 s beat reads as a push, not a jolt. */
    private static final int SUMO_START = 6, SUMO_FIRST_SHOVE = 48, SUMO_SHOVE_EVERY = 28, SUMO_SHOVES = 3, SUMO_END = 120;
    /** Both bodies puff in place until the loser gives way; the last puff gets its full action before the verdict. */
    private static final int PUFF_FIRST = 40, PUFF_EVERY = 40, PUFF_ACTION = 56;
    /** The opening glare starts on tick one, published by tick two. Let its bridge finish before the warning. */
    private static final int ATTACK_THREAT = 2 + PresentationFit.RULES.bridgeHold();
    /** One full warning beat before the first charge; a wounded or winded loser breaks off at once. */
    private static final int ATTACK_EVERY = 30, ATTACK_FIRST = ATTACK_THREAT + ATTACK_EVERY, ATTACK_ROUNDS = 3;
    private static final ClipMarkers.Clip RAM = ClipMarkers.of(YukkuriAction.LUNGE_RAM.id());
    /** One exchange of blows costs both bodies this much wind, the fight's own drain toward the break-off. */
    private static final int ATTACK_ENERGY = 4;

    /** What two bodies contest: the prize owns its own take-over and give-way, the contest owns the performance. */
    public interface Prize {
        /** Log and beat label: {@code bed}, {@code food}, {@code toy}, {@code doll}. */
        String kind();
        /** Where it lies, for the log. */
        String where();
        /** False once it is gone or taken by a third body: the contest ends with no verdict. */
        boolean present(YukkuriEntity probe);
        /** 0..100: how badly {@code body} wants it right now (tiredness for a bed, hunger for food, boredom for a toy). */
        int need(YukkuriEntity body);
        /** 0..100: how much the prize itself matters to {@code body} in its present state (its category's pull plus the real need). */
        int importance(YukkuriEntity body);
        /** The line a winner speaks over its smug face. */
        String winLine();
        /** The verdict: the winner takes it the way an uncontested arrival would, the loser gives way and goes on. */
        void settle(YukkuriEntity body, boolean won, UUID rival);
    }

    private final YukkuriEntity first, second, winner, loser;
    private final Prize prize;
    private final Level level;
    private final double gap, heat;
    private final int puffRounds;
    private int elapsed, rounds, endAt, chargeAt = -ATTACK_EVERY;
    private String lastPushedFace = "";

    private Contest(YukkuriEntity first, YukkuriEntity second, YukkuriEntity winner, Prize prize, Level level, double gap,
            double heat, int puffRounds) {
        this.first = first; this.second = second; this.winner = winner; this.loser = winner == first ? second : first;
        this.prize = prize; this.level = level; this.gap = gap; this.heat = heat; this.puffRounds = puffRounds;
        endAt = switch (level) {
            case POLITE_YIELD -> POLITE_END;
            case COMPLAIN_YIELD -> COMPLAIN_END;
            case SUMO_DECIDE -> SUMO_END;
            case PUFF_DECIDE -> PUFF_FIRST + PUFF_EVERY * (puffRounds - 1) + PUFF_ACTION + VERDICT_LAG;
            case ATTACK_DECIDE -> ATTACK_FIRST + ATTACK_EVERY * (ATTACK_ROUNDS - 1) + VERDICT_LAG;
        };
    }

    /** Whether this contest is settled by sumo, whose landed ready and push moments then play. */
    boolean sumo() { return level == Level.SUMO_DECIDE; }

    /** True once the sumo has begun to push, which plays the landed push moment. */
    boolean shoving() { return sumo() && elapsed >= SUMO_FIRST_SHOVE; }

    /** True once the pair is actually trading contact: a sumo or a real attack, not a stare or a puff. */
    boolean fighting() { return level == Level.SUMO_DECIDE || level == Level.ATTACK_DECIDE; }

    boolean facingOff() { return level == Level.ATTACK_DECIDE || level == Level.PUFF_DECIDE; }

    /** Whether {@code body} steps in this tick to close the distance for contact. */
    boolean approaching(YukkuriEntity body) {
        if (level == Level.SUMO_DECIDE) return body == winner && rounds < SUMO_SHOVES;
        return level == Level.ATTACK_DECIDE && elapsed < endAt && elapsed - chargeAt >= RAM.ticks("settled");
    }

    /** The distance at which the two bodies really touch: the bout steps in to it and a blow needs it. */
    static double reach(YukkuriEntity a, YukkuriEntity b) {
        return (a.getBbWidth() + b.getBbWidth()) * .5 + .30;
    }

    /** The one body strength: a contest, a sumo bout and a self-defence all read it. */
    static double might(YukkuriEntity body) {
        return ContestOdds.might(body.getBbWidth(), body.species().traits().might(), body.body().healthRatio(), body.life().energy());
    }

    private static Side side(YukkuriEntity own, YukkuriEntity other, Prize prize) {
        var traits = own.life().personality();
        return new Side(might(own), traits.boldness(), traits.friendliness(), traits.fear(other.getUUID()), prize.need(own));
    }

    /** Whether {@code a} would win {@code prize} over {@code b} when no performance is staged: the same gap, ties broken by identity. */
    public static boolean beats(YukkuriEntity a, YukkuriEntity b, Prize prize) {
        double gap = ContestOdds.gap(side(a, b, prize), side(b, a, prize));
        return gap > 0 || gap == 0 && a.getUUID().compareTo(b.getUUID()) > 0;
    }

    /** A pair owned by one hand never trades blows; every other pair may. */
    static boolean mayPush(YukkuriEntity a, YukkuriEntity b) {
        return !(a.pet().isPet() && b.pet().isPet() && a.pet().owner() != null && a.pet().ownedBy(b.pet().owner()));
    }

    private static boolean sameOwner(YukkuriEntity a, YukkuriEntity b) {
        return a.pet().isPet() && b.pet().isPet() && a.pet().owner() != null && a.pet().ownedBy(b.pet().owner());
    }

    private static boolean gentle(YukkuriEntity yielder, YukkuriEntity winner, Prize prize, YukkuriWorldData relations) {
        var traits = yielder.life().personality();
        return traits.friendliness() >= 52 || relations.affinity(yielder.getUUID(), winner.getUUID()) >= 10
                || traits.boldness() <= 25 && prize.need(yielder) < 45;
    }

    /** Draws the odds, the heat and the way of settling at {@code prize}; {@code mayPush} is false for a pair that must not fight. */
    static Contest begin(YukkuriEntity first, YukkuriEntity second, Prize prize, boolean mayPush) {
        double gap = ContestOdds.gap(side(first, second, prize), side(second, first, prize));
        var relations = YukkuriWorldData.get((ServerLevel) first.level());
        int importanceFirst = prize.importance(first), importanceSecond = prize.importance(second);
        int pairImportance = ContestOdds.pairImportance(importanceFirst, importanceSecond);
        var a = first.life().personality();
        var b = second.life().personality();
        double avgTemper = (ContestOdds.temper(a.boldness(), a.friendliness(), a.selfControl())
                + ContestOdds.temper(b.boldness(), b.friendliness(), b.selfControl())) / 2;
        double bondBrake = ContestOdds.bondBrake(relations.affinity(first.getUUID(), second.getUUID()),
                relations.affinity(second.getUUID(), first.getUUID()), sameOwner(first, second),
                Bonds.careKin(first, second) || Bonds.careKin(second, first));
        int jitter = ContestOdds.jitter(first.getUUID(), second.getUUID());
        double heat = ContestOdds.heat(pairImportance, avgTemper, bondBrake, jitter);
        boolean fit = ContestOdds.fitToFight(first.getHealth(), first.getMaxHealth(), first.life().energy())
                && ContestOdds.fitToFight(second.getHealth(), second.getMaxHealth(), second.life().energy());
        YukkuriEntity higher = gap > 0 || gap == 0 && first.getUUID().compareTo(second.getUUID()) > 0 ? first : second;
        YukkuriEntity lower = higher == first ? second : first;
        boolean gentle = gentle(lower, higher, prize, relations);
        Level level = ContestOdds.level(gap, heat, mayPush, fit, gentle);
        // A yield goes to the needier body; the sumo's shove pushes with might, so its verdict must follow the same comparison.
        boolean firstWins = switch (level) {
            case POLITE_YIELD, COMPLAIN_YIELD -> higher == first;
            case SUMO_DECIDE -> might(first) >= might(second);
            default -> ContestOdds.firstWins(gap, first.getRandom().nextDouble());
        };
        double chance = ContestOdds.winChance(gap);
        double yieldGap = ContestOdds.yieldGap(heat);
        int puffRounds = ContestOdds.puffRounds(gap, heat);
        var contest = new Contest(first, second, firstWins ? first : second, prize, level, gap, heat, puffRounds);
        GameplayLog.event(first, "social",
                "contest begin prize={} at={} level={} gap={} chance={} heat={} pairImportance={} importance={}/{} jitter={} brake={} yieldGap={} puffs={} winner={} loser={} peer={} boldness={}/{} need={}/{} fit={}",
                prize.kind(), prize.where(), level, Math.round(gap * 10) / 10.0, Math.round(chance * 100) / 100.0,
                Math.round(heat * 10) / 10.0, pairImportance, importanceFirst, importanceSecond, jitter,
                Math.round(bondBrake * 10) / 10.0, Math.round(yieldGap * 10) / 10.0, puffRounds,
                contest.winner.getUUID(), contest.loser.getUUID(), second.getUUID(),
                first.life().personality().boldness(), second.life().personality().boldness(), prize.need(first), prize.need(second), fit);
        return contest;
    }

    /** One tick of the bout clock ({@code t} counts from 1); true when the contest is over. */
    boolean tick(int t) {
        elapsed = t;
        if (!prize.present(first)) { gone(); return true; }
        if (t == 1) faceoff();
        switch (level) {
            case POLITE_YIELD -> polite(t);
            case COMPLAIN_YIELD -> complain(t);
            case SUMO_DECIDE -> sumo(t);
            case PUFF_DECIDE -> puff(t);
            case ATTACK_DECIDE -> attack(t);
        }
        if (t < endAt) return false;
        if (facingOff() && rounds == 0) {
            GameplayLog.event(first, "social", "contest no_exchange prize={} level={} peer={} distance={}",
                    prize.kind(), level, second.getUUID(), first.distanceTo(second));
            return true;
        }
        ending();
        return true;
    }

    private void faceoff() {
        String winnerFace, loserFace;
        switch (level) {
            case POLITE_YIELD -> { winnerFace = "happy"; loserFace = "closed_smile"; }
            case COMPLAIN_YIELD -> { winnerFace = "angry"; loserFace = "pursed"; }
            default -> { winnerFace = standoff(winner); loserFace = standoff(loser); }
        }
        // The face-off is silent and forced: a greeting or a yield of the approach must not hide the first look of the bout.
        opening(winner, winnerFace);
        opening(loser, loserFace);
    }

    /** The first face of the bout, shown even over a reaction the approach left running. */
    private void opening(YukkuriEntity body, String face) {
        body.getLookControl().setLookAt(body == first ? second : first, 30, 30);
        body.beat("contest_faceoff", face, "");
        // Both fighters hold their ground through the warning, including the one listening in silence.
        body.forceReaction(face, "", level == Level.ATTACK_DECIDE ? FaceTier.Tier.MEDIUM : FaceTier.Tier.SHORT);
        GameplayLog.event(body, "social", "contest beat={} prize={} role={} face={} line=none accepted=true",
                "contest_faceoff", prize.kind(), body == winner ? "winner" : "loser", face);
    }

    private void polite(int t) {
        if (t == POLITE_BOW) {
            var lp = loser.life().personality();
            boolean timid = lp.boldness() < 50;
            deferredBeat(loser, timid ? YukkuriAction.SHY : YukkuriAction.BOW, "contest_lost",
                    timid ? "shy_peek" : "closed_smile", "contest_yield_polite", FaceTier.Tier.MEDIUM);
        }
        if (t == POLITE_THANKS) {
            deferredBeat(winner, YukkuriAction.JOY_HOP, "contest_thanks", "happy", "contest_thanks", FaceTier.Tier.MEDIUM);
        }
    }

    private void complain(int t) {
        if (t != COMPLAIN_LINE) return;
        var lp = loser.life().personality();
        String face = ContestOdds.contestLoserFace(lp.boldness(), lp.selfControl(), lp.friendliness());
        deferredBeat(loser, ContestOdds.defiant(lp.boldness()) ? YukkuriAction.SULK : YukkuriAction.DROOP,
                "contest_lost", face, "contest_yield_complain", FaceTier.Tier.LONG, FaceMood.lineStyle(face));
    }

    /** A body's focused or fierce standoff face for this bout, from its own boldness and self-control. */
    private String standoff(YukkuriEntity body) {
        var p = body.life().personality();
        return ContestOdds.standoffFace(level, p.boldness(), p.selfControl());
    }

    private void sumo(int t) {
        if (t == SUMO_START) {
            beat(winner, null, "sumo_start", standoff(winner), "contest_faceoff", FaceTier.Tier.SHORT);
            // The challenged body answers the declaration with its own straining cry.
            beat(loser, null, "sumo_start", standoff(loser), "contest_tussle", FaceTier.Tier.SHORT);
        }
        if (rounds < SUMO_SHOVES && t == SUMO_FIRST_SHOVE + SUMO_SHOVE_EVERY * rounds) shove(t);
    }

    private void shove(int t) {
        if (!first.life().spendEnergy(SHOVE_ENERGY) || !second.life().spendEnergy(SHOVE_ENERGY)) {
            endAt = Math.min(endAt, t + VERDICT_LAG);
            GameplayLog.event(winner, "social", "contest exhausted prize={} rounds={}/{}", prize.kind(), rounds, SUMO_SHOVES);
            return;
        }
        rounds++;
        GroupInteractionGoal.shove(loser, winner, rounds == SUMO_SHOVES ? .11 : .06);
        Performances.play(winner, "task.contest_shove", Facts.of(""));
        var pp = loser.life().personality();
        String face = ContestOdds.sumoPushedFace(pp.boldness(), pp.selfControl(), lastPushedFace, loser.getRandom().nextDouble());
        lastPushedFace = face;
        loser.forceReaction(face, "", FaceTier.Tier.SHORT);
        loser.beat("sumo_pushed_back", face, "");
        GameplayLog.event(loser, "social", "sumo pushed_back face={} round={} pusher={}", face, rounds, winner.getUUID());
        // The decisive last shove ends the bout at once; its win and push-out beats are the ending's.
        if (rounds == SUMO_SHOVES) endAt = Math.min(endAt, t + VERDICT_LAG);
    }

    private void puff(int t) {
        if (t < PUFF_FIRST || (t - PUFF_FIRST) % PUFF_EVERY != 0) return;
        int round = (t - PUFF_FIRST) / PUFF_EVERY;
        if (round >= puffRounds) return;
        if (!facing(first, second) || !facing(second, first)) {
            logFacing("puff_skipped");
            return;
        }
        if (!first.life().spendEnergy(SHOVE_ENERGY) || !second.life().spendEnergy(SHOVE_ENERGY)) {
            endAt = Math.min(endAt, t + VERDICT_LAG);
            GameplayLog.event(winner, "social", "contest exhausted prize={} puff={}/{}", prize.kind(), round + 1, puffRounds);
            return;
        }
        // A challenge and an answer. Keep puffing in silence when the reply would talk over the verdict.
        var speaker = rounds == 0 ? winner : rounds == 1 && replyFits(t) ? loser : null;
        rounds++;
        // Both stand planted and puff; only the speaker spends its breath on a taunt, so neither ever puffs while backing off.
        for (var body : new YukkuriEntity[]{winner, loser}) {
            if (body == speaker) deferredBeat(body, YukkuriAction.PUFF, "contest_puff", "cheek_puff", "contest_puff", FaceTier.Tier.MEDIUM);
            else beat(body, YukkuriAction.PUFF, "contest_puff", "cheek_puff", "", FaceTier.Tier.MEDIUM);
        }
        logFacing("puff");
    }

    private static int longestLine(YukkuriEntity speaker, String event) {
        var species = speaker.getVariant().dialogueSpecies();
        var tier = speaker.speechTier();
        return NativeDialogue.choices(species, tier, speaker.myon().quirk(), event).stream()
                .mapToInt(line -> line.ticksFor(species, tier)).max().orElse(0);
    }

    private boolean replyFits(int t) {
        long afterReply = loser.nextSpeech(2) + 2 + longestLine(loser, "contest_puff") + SpeechTurn.TURN_BREATH;
        return afterReply <= loser.level().getGameTime() + endAt - t + PresentationFit.RULES.bridgeHold();
    }

    private static float error(YukkuriEntity body, YukkuriEntity peer) {
        return Math.abs(Mth.wrapDegrees(SurfaceApproach.yaw(body.position(), peer.position()) - body.yBodyRot));
    }

    static boolean facing(YukkuriEntity body, YukkuriEntity peer) {
        return error(body, peer) <= Face.FACE_ARRIVED;
    }

    private void logFacing(String phase) {
        GameplayLog.event(winner, "social",
                "contest facing phase={} peer={} errors={}/{} tolerance={} distance={} reach={} clips={}/{} starts={}/{}",
                phase, loser.getUUID(), error(winner, loser), error(loser, winner), Face.FACE_ARRIVED,
                Math.sqrt(first.distanceToSqr(second)), reach(first, second), winner.getAnimationId(), loser.getAnimationId(),
                winner.getAnimationStartTick(), loser.getAnimationStartTick());
    }

    private boolean ready() {
        double reach = reach(first, second);
        return first.onGround() && second.onGround() && first.distanceToSqr(second) <= reach * reach
                && facing(first, second) && facing(second, first);
    }

    private void attack(int t) {
        if (t == ATTACK_THREAT) {
            beat(winner, null, "contest_threat", standoff(winner), "contest_threat", FaceTier.Tier.MEDIUM);
        }
        if (t - chargeAt == RAM.ticks("impact")) {
            impact();
            return;
        }
        if (t >= endAt || t < ATTACK_FIRST || t - chargeAt < ATTACK_EVERY || !ready()) return;
        if (first.life().energy() < ATTACK_ENERGY || second.life().energy() < ATTACK_ENERGY) {
            endAt = t;
            GameplayLog.event(winner, "social", "contest exhausted prize={} rounds={}/{}", prize.kind(), rounds, ATTACK_ROUNDS);
            return;
        }
        first.life().spendEnergy(ATTACK_ENERGY);
        second.life().spendEnergy(ATTACK_ENERGY);
        chargeAt = t;
        // Even a late charge can finish its own recoil, but cannot start another outside the bout's deadline.
        endAt = Math.max(endAt, chargeAt + RAM.ticks("settled"));
        // The lunge is the next beat of the threat's own performance: the same tier, so its face is not dropped by the warning still held.
        beat(winner, YukkuriAction.LUNGE_RAM, "contest_attack", standoff(winner), "", FaceTier.Tier.MEDIUM);
        beat(loser, YukkuriAction.LUNGE_RAM, "contest_attack", standoff(loser), "", FaceTier.Tier.MEDIUM);
        logFacing("windup");
    }

    private void impact() {
        logFacing("impact");
        int settled = chargeAt + RAM.ticks("settled");
        String ram = YukkuriAction.LUNGE_RAM.id();
        if (!ready() || !ram.equals(first.getAnimationId()) || !ram.equals(second.getAnimationId())) {
            GameplayLog.event(winner, "social", "contest missed peer={} clips={}/{} grounded={}/{}",
                    loser.getUUID(), first.getAnimationId(), second.getAnimationId(), first.onGround(), second.onGround());
            endAt = settled;
            return;
        }
        boolean hit = loser.hurtInBout(((ServerLevel) first.level()).damageSources().mobAttack(winner), 1);
        if (hit) {
            rounds++;
            GroupInteractionGoal.shove(loser, winner, .22);
        }
        GameplayLog.event(winner, "social", "contest attack round={} hit={} loserHealth={}/{} loserEnergy={} distance={} winnerEnergy={}",
                rounds, hit, loser.getHealth(), loser.getMaxHealth(), loser.life().energy(),
                Math.sqrt(first.distanceToSqr(second)), winner.life().energy());
        boolean broken = loser.getHealth() <= Math.max(3, loser.getMaxHealth() * ContestOdds.FIGHT_HEALTH)
                || loser.life().energy() < ContestOdds.FIGHT_ENERGY;
        if (!hit || broken || rounds == ATTACK_ROUNDS) endAt = settled;
    }

    private void ending() {
        var relations = YukkuriWorldData.get((ServerLevel) first.level());
        String levelName = level.name();
        GameplayLog.event(winner, "social", "contest verdict prize={} at={} level={} winner={} loser={} heat={} gap={} rounds={}",
                prize.kind(), prize.where(), levelName, winner.getUUID(), loser.getUUID(),
                Math.round(heat * 10) / 10.0, Math.round(gap * 10) / 10.0, rounds);
        switch (level) {
            case POLITE_YIELD -> {
                relations.relate(loser.getUUID(), winner.getUUID(), 1);
                relations.relate(winner.getUUID(), loser.getUUID(), 1);
            }
            case COMPLAIN_YIELD -> {
                relations.relate(loser.getUUID(), winner.getUUID(), -2);
                relations.relate(winner.getUUID(), loser.getUUID(), -1);
                claim("smug");
            }
            case SUMO_DECIDE -> {
                relations.relate(loser.getUUID(), winner.getUUID(), -1);
                sumoEnd();
            }
            case PUFF_DECIDE -> {
                relations.relate(loser.getUUID(), winner.getUUID(), -3);
                relations.relate(winner.getUUID(), loser.getUUID(), -2);
                if (prize.need(loser) >= 45) loser.mind().add(4, "contest_puff");
                YukkuriSocial.quarrelled(winner, loser);
                var lp = loser.life().personality();
                String loserFace = ContestOdds.contestLoserFace(lp.boldness(), lp.selfControl(), lp.friendliness());
                // The claim belongs over the first smug look, before the winner reaches for the prize.
                long claimAt = Math.max(winner.nextSpeech(2), winner.level().getGameTime() + PresentationFit.RULES.bridgeHold());
                claim("smug", claimAt);
                long answerAt = claimAt + longestLine(winner, prize.winLine()) + SpeechTurn.TURN_BREATH;
                deferredBeat(loser, ContestOdds.defiant(lp.boldness()) ? YukkuriAction.SULK : YukkuriAction.DROOP,
                        "contest_lost", loserFace, "contest_yield_complain", FaceTier.Tier.LONG, FaceMood.lineStyle(loserFace), answerAt);
            }
            default -> {
                relations.relate(loser.getUUID(), winner.getUUID(), -8);
                relations.relate(winner.getUUID(), loser.getUUID(), -5);
                loser.life().personality().relationshipChanged(winner.getUUID(), 0, 15);
                loser.mind().add(10, "contest_attack");
                YukkuriSocial.quarrelled(winner, loser);
                var lp = loser.life().personality();
                String loserFace = ContestOdds.contestLoserFace(lp.boldness(), lp.selfControl(), lp.friendliness());
                loser.fleeFrom(winner);
                // A bold body runs with a grudge at a peer, not the terror a monster leaves: the fright it just raised gives
                // way to its anger at the one that beat it (fightBack clears that onset terror and starts the rage).
                if (ContestOdds.defiant(lp.boldness()) && !winner.profile().dangerToYukkuri())
                    loser.mind().feeling().fightBack(winner.getUUID());
                deferredBeat(loser, YukkuriAction.FLEE, "contest_lost", loserFace, "contest_lost", FaceTier.Tier.LONG,
                        loserFace.equals("teary") ? "timid" : "proud");
                claim("smug");
            }
        }
        prize.settle(winner, true, loser.getUUID());
        prize.settle(loser, false, winner.getUUID());
        if (level == Level.ATTACK_DECIDE) GroupInteractionGoal.witnessedAttack(loser, winner);
    }

    /** The winner's claim over its smug face, for a prize taken at once rather than through the sumo's own win line. The state is
     *  LONG like the loser's verdict beat, so a fight's warning still speaking at the verdict does not swallow the claim line. */
    private void claim(String face) {
        claim(face, 0);
    }

    private void claim(String face, long notBefore) {
        String style = winner.life().personality().boldness() >= 50 ? "proud" : "plain";
        deferredBeat(winner, YukkuriAction.PROUD, "contest_won", face, prize.winLine(), FaceTier.Tier.LONG, style, notBefore);
    }

    /** The contest push-out end: resource-claim and yield lines matching the prize and the loser's real pushed face. */
    private void sumoEnd() {
        var lp = loser.life().personality();
        String endFace = ContestOdds.sumoPushedFace(lp.boldness(), lp.selfControl(), lastPushedFace, loser.getRandom().nextDouble());
        lastPushedFace = endFace;
        String winStyle = winner.life().personality().boldness() >= 50 ? "proud" : "plain";
        deferredBeat(winner, YukkuriAction.SUMO_WIN, "sumo_win", "smug", prize.winLine(), FaceTier.Tier.MEDIUM, winStyle);
        deferredBeat(loser, YukkuriAction.SUMO_PUSH_OUT, "sumo_push_out", endFace, "contest_yield_complain", FaceTier.Tier.MEDIUM,
                FaceMood.lineStyle(endFace));
        GameplayLog.event(winner, "social", "sumo completed prize={} winner={} loser={} winnerHealth={} loserHealth={} loserFace={}",
                prize.kind(), winner.getUUID(), loser.getUUID(), winner.getHealth(), loser.getHealth(), endFace);
    }

    /** The prize went away mid-contest: nobody won it, nobody lost anything. */
    private void gone() {
        GameplayLog.event(first, "social", "contest prize_gone prize={} at={} peer={}", prize.kind(), prize.where(), second.getUUID());
        beat(first, null, "contest_gone", "confused", "", FaceTier.Tier.SHORT);
        beat(second, null, "contest_gone", "confused", "", FaceTier.Tier.SHORT);
    }

    /** One beat: the declared face and line are noted for the arbiter, which logs the face really shown beside them. */
    private void beat(YukkuriEntity body, YukkuriAction action, String name, String face, String line, FaceTier.Tier tier) {
        body.getLookControl().setLookAt(body == first ? second : first, 30, 30);
        body.beat(name, face, line);
        boolean shown = action == null ? body.showReaction(face, line, tier) : body.showReaction(action, face, line, action.durationTicks(), tier);
        finishBeat(body, action, name, face, line, shown);
    }

    private void finishBeat(YukkuriEntity body, YukkuriAction action, String name, String face, String line, boolean shown) {
        // Each charge has a fresh impact clock. An overlapping puff extends the hold without rewinding the clip.
        if (shown && (action == YukkuriAction.LUNGE_RAM || action == YukkuriAction.PUFF))
            body.publishReactionStart(action, action == YukkuriAction.LUNGE_RAM);
        GameplayLog.event(body, "social", "contest beat={} prize={} role={} face={} line={} accepted={}",
                name, prize.kind(), body == winner ? "winner" : "loser", face, line.isEmpty() ? "none" : line, shown);
    }

    /** A beat whose line waits for the first open speech slot inside the action, so a previous cry never swallows it. */
    private void deferredBeat(YukkuriEntity body, YukkuriAction action, String name, String face, String line, FaceTier.Tier tier) {
        deferredBeat(body, action, name, face, line, tier, null);
    }

    private void deferredBeat(YukkuriEntity body, YukkuriAction action, String name, String face, String line, FaceTier.Tier tier, String style) {
        deferredBeat(body, action, name, face, line, tier, style, 0);
    }

    private void deferredBeat(YukkuriEntity body, YukkuriAction action, String name, String face, String line, FaceTier.Tier tier, String style,
                              long notBefore) {
        String role = body == winner ? "winner" : "loser";
        body.getLookControl().setLookAt(body == first ? second : first, 30, 30);
        body.beat(name, face, line);
        boolean shown = body.showWithDeferredLine(action, action.durationTicks(), face, line, tier, 2, style, notBefore,
                res -> GameplayLog.event(body, "social", "contest speech prize={} role={} event={} spoken={}",
                        prize.kind(), role, line, res.spoken()));
        finishBeat(body, action, name, face, line, shown);
    }
}
