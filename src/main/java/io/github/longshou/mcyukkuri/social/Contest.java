package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.dialogue.NativeDialogue;
import io.github.longshou.mcyukkuri.dialogue.SpeechTurn;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.headwear.HatScale;
import io.github.longshou.mcyukkuri.entity.presentation.FaceMood;
import io.github.longshou.mcyukkuri.entity.presentation.FaceTier;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.entity.presentation.PresentationFit;
import io.github.longshou.mcyukkuri.life.NestDoorway;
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
import net.minecraft.world.phys.Vec3;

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
    /** The opening glare starts on tick one, published by tick two. Let its bridge finish before the warning. */
    private static final int ATTACK_THREAT = 2 + PresentationFit.RULES.bridgeHold();
    /**
     * Both bodies puff in place, a beat every {@code PUFF_EVERY}. After the beat that tips the one out-puffed, its puff face is seen for
     * {@code PUFF_HOLD}, then it startles at the bigger puff and shrinks back for {@code WAVER_HOLD} (the startle, then the afraid face
     * held long enough to read) and gives way cowed for {@code BREAK_HOLD} (long enough for its line to be heard before the winner's
     * claim) while the winner stares. The first beat leaves the glare 14 ticks (0.7 s) after the opening bridge; at most
     * {@code ContestOdds.PUFF_BEATS} puff beats, so the last verdict lands on tick 230. The two stand apart by their swollen widths
     * before the first puff: they back off during the glare, which ends {@code ROOM_BY} ticks in.
     */
    private static final int PUFF_FIRST = ATTACK_THREAT + 14, PUFF_EVERY = 40, PUFF_HOLD = 30, WAVER_HOLD = 40, BREAK_HOLD = 44, ROOM_BY = PUFF_FIRST - 6;
    private static final int PUFF_END = PUFF_FIRST + PUFF_EVERY * (ContestOdds.PUFF_BEATS - 1) + PUFF_HOLD + WAVER_HOLD + BREAK_HOLD;
    /** The longest a puff bout can run, to the verdict on its last beat (ticks): a stake put down for it stays untouchable this long. */
    public static final int PUFF_BOUT_TICKS = PUFF_END;
    /** A line that cannot start within this many ticks of its beat is left unsaid rather than talking over a neighbour. */
    private static final int LINE_WAIT = 45;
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
        /** A prize whose two sides can only measure themselves by the size of a puff (a den's food against its thief). */
        default boolean puffOnly() { return false; }
        /** Crewmates {@code body} sees backing it now in this contest (0 for an ordinary prize). */
        default int backing(YukkuriEntity body, YukkuriEntity rival) { return 0; }
        /** The bout opens on its first tick: a prize whose puffer must free its mouth puts its stake down here. */
        default void opened(YukkuriEntity first, YukkuriEntity second) {}
        /** The bout ended without a verdict (interrupted): the prize restores whatever {@link #opened} put down. */
        default void abandoned(YukkuriEntity first, YukkuriEntity second) {}
        /** The line event a puffer speaks at its puff beat. */
        default String contestLine(YukkuriEntity speaker) { return "contest_puff"; }
        /** The semantic row family a puffer's own puff size beat wears; a raid thief wears its band's fierce puff face. */
        default String puffEntry(YukkuriEntity body) { return "anger.contest_puff_size"; }
    }

    private final YukkuriEntity first, second;
    /** The verdict pair; only a real collapse in the puff bout swaps them ({@link #collapse}). */
    private YukkuriEntity winner, loser;
    private final Prize prize;
    private final Level level;
    private final double gap, heat;
    private int elapsed, rounds, endAt, chargeAt = -ATTACK_EVERY;
    /** The puff bout's room: where each body backs off to (first, second), and the least clear air seen between the two swollen bodies. */
    private final Vec3[] roomAt = new Vec3[2];
    private double minGap = Double.MAX_VALUE;
    private String lastPushedFace = "";
    /** The puff bout (first, second): the biggest size each can blow, the size shown now, the loser's unease and when it wavers. */
    private final int[] puffCap = new int[2], puffSize = new int[2];
    private double unease;
    private int waverAt = -1, giveAt = -1, shrinkAt = -1;
    private boolean spent, settled, said;
    private ContestOdds.Yield manner;

    private Contest(YukkuriEntity first, YukkuriEntity second, YukkuriEntity winner, Prize prize, Level level, double gap,
            double heat, int capFirst, int capSecond) {
        this.first = first; this.second = second; this.winner = winner; this.loser = winner == first ? second : first;
        this.prize = prize; this.level = level; this.gap = gap; this.heat = heat;
        puffCap[0] = capFirst; puffCap[1] = capSecond;
        endAt = switch (level) {
            case POLITE_YIELD -> POLITE_END;
            case COMPLAIN_YIELD -> COMPLAIN_END;
            case SUMO_DECIDE -> SUMO_END;
            case PUFF_DECIDE -> PUFF_END;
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
        return new Side(might(own), traits.boldness(), traits.friendliness(), traits.fear(other.getUUID()), prize.need(own),
                prize.backing(own, other));
    }

    /** The biggest puff {@code body} could blow against {@code rival} over {@code prize} right now, crew backing included. */
    public static int puffCap(YukkuriEntity body, YukkuriEntity rival, Prize prize) {
        return ContestOdds.puffCap(might(body), ContestOdds.will(side(body, rival, prize)));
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
        var sideFirst = side(first, second, prize);
        var sideSecond = side(second, first, prize);
        double gap = ContestOdds.gap(sideFirst, sideSecond);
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
        Level level = prize.puffOnly() ? Level.PUFF_DECIDE : ContestOdds.level(gap, heat, mayPush, fit, gentle);
        // A yield goes to the needier body; the sumo's shove pushes with might, so its verdict must follow the same comparison.
        boolean firstWins = switch (level) {
            case POLITE_YIELD, COMPLAIN_YIELD -> higher == first;
            case SUMO_DECIDE -> might(first) >= might(second);
            default -> ContestOdds.firstWins(gap, first.getRandom().nextDouble());
        };
        double chance = ContestOdds.winChance(gap);
        double yieldGap = ContestOdds.yieldGap(heat);
        // The bigger puff wins: each body's biggest puff comes from its real body and its will, and the verdict's winner is made visibly bigger.
        int capFirst = ContestOdds.puffCap(might(first), ContestOdds.will(sideFirst));
        int capSecond = ContestOdds.puffCap(might(second), ContestOdds.will(sideSecond));
        int[] caps = ContestOdds.puffCaps(firstWins ? capFirst : capSecond, firstWins ? capSecond : capFirst);
        var contest = new Contest(first, second, firstWins ? first : second, prize, level, gap, heat,
                firstWins ? caps[0] : caps[1], firstWins ? caps[1] : caps[0]);
        GameplayLog.event(first, "social",
                "contest begin prize={} at={} level={} gap={} chance={} heat={} pairImportance={} importance={}/{} jitter={} brake={} yieldGap={} puffCaps={}/{} crew={}/{} winner={} loser={} peer={} boldness={}/{} need={}/{} fit={}",
                prize.kind(), prize.where(), level, Math.round(gap * 10) / 10.0, Math.round(chance * 100) / 100.0,
                Math.round(heat * 10) / 10.0, pairImportance, importanceFirst, importanceSecond, jitter,
                Math.round(bondBrake * 10) / 10.0, Math.round(yieldGap * 10) / 10.0, contest.puffCap[0], contest.puffCap[1],
                Math.min(sideFirst.crew(), ContestOdds.CREW_CAP), Math.min(sideSecond.crew(), ContestOdds.CREW_CAP),
                contest.winner.getUUID(), contest.loser.getUUID(), second.getUUID(),
                first.life().personality().boldness(), second.life().personality().boldness(), prize.need(first), prize.need(second), fit);
        prize.opened(first, second);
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
        if (level == Level.PUFF_DECIDE && giveAt >= 0 && t >= giveAt) watchEyes();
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
        body.forceReaction(face, "", level == Level.ATTACK_DECIDE || level == Level.PUFF_DECIDE ? FaceTier.Tier.MEDIUM : FaceTier.Tier.SHORT);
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

    private int idx(YukkuriEntity body) { return body == first ? 0 : 1; }

    private double flatDistance() { return Math.sqrt(first.position().subtract(second.position()).multiply(1, 0, 1).lengthSqr()); }

    /** The real puffed radius this body swells to: its own collision width, widened for a worn hat whose crown overhangs it
     *  (Marisa's brim), so two puffing hats are kept clear of each other, not just the bodies under them. */
    private static double puffWidth(YukkuriEntity body) {
        return body.getBbWidth() * (HatScale.wearingHat(body) ? HatScale.HAT_WIDTH_ROOM : 1);
    }

    /** The air between the two bodies swollen to their biggest puffs (hat crowns included); below zero they would pass through each other. */
    private double clearAir() {
        return flatDistance() - (puffWidth(first) * ContestOdds.puffScale(puffCap[0]) + puffWidth(second) * ContestOdds.puffScale(puffCap[1])) * .5;
    }

    /** A real, supported stand {@code back} along {@code away} from {@code body}'s own position, never inside someone's nest or
     *  its doorway rim (that would invoke door entry instead of a plain backward step); null when no such stand exists. */
    private static Vec3 room(YukkuriEntity body, Vec3 away, double back) {
        var candidate = SurfaceApproach.floor(body, body.position().add(away.scale(back + .03)));
        return candidate != null && NestDoorway.at(body, candidate) == null && NestDoorway.rimAt(body, candidate) == null
                ? candidate : null;
    }

    /**
     * Both backing-off stands at once: each side first tries half the shortfall; a side whose half lands nowhere real (no
     * supported ground, or a nest) gives up its share, and the other (free) side then takes the whole shortfall alone, so a
     * single blocked side never leaves the pair closer than planned. Neither side moves when the pair already stands clear.
     */
    private void planRoom() {
        double stand = ContestOdds.puffStand(puffWidth(first), puffCap[0], puffWidth(second), puffCap[1]);
        double shortfall = Math.max(0, stand - flatDistance());
        if (shortfall <= 0) { roomAt[0] = first.position(); roomAt[1] = second.position(); return; }
        var awayFirst = first.position().subtract(second.position()).multiply(1, 0, 1).normalize();
        var awaySecond = awayFirst.scale(-1);
        var halfFirst = room(first, awayFirst, shortfall / 2);
        var halfSecond = room(second, awaySecond, shortfall / 2);
        // Each takes its own half when both can move; the one blocked stays at null (falls back to its own position below), and
        // the other, free side then retries for the whole shortfall alone instead of leaving the pair short by the blocked half.
        roomAt[0] = halfFirst == null ? null : halfSecond != null ? halfFirst : room(first, awayFirst, shortfall);
        roomAt[1] = halfSecond == null ? null : halfFirst != null ? halfSecond : room(second, awaySecond, shortfall);
        if (roomAt[0] == null) roomAt[0] = first.position();
        if (roomAt[1] == null) roomAt[1] = second.position();
    }

    /**
     * The glare that opens a puff bout: a body too close to blow its biggest puff without touching the other backs off along the line of
     * centres, facing it, to a stand fixed on the first tick. False once the pair stands clear or the glare is over.
     */
    boolean backsOff(YukkuriEntity body) {
        if (level != Level.PUFF_DECIDE || elapsed >= ROOM_BY) return false;
        if (roomAt[0] == null && roomAt[1] == null) planRoom();
        return !SurfaceApproach.at(body, roomAt[idx(body)]);
    }

    Vec3 roomAt(YukkuriEntity body) { return roomAt[idx(body)]; }

    /** A pair that could not make all the room (a wall, a ledge) swells only as far as the room allows: the bigger puff still wins. */
    private void fitCaps() {
        int w = idx(winner), l = idx(loser);
        double gap;
        while ((gap = clearAir()) < 0 && puffCap[w] + puffCap[l] > 2) {
            if (puffCap[w] > puffCap[l] + 1 || puffCap[l] == 1) puffCap[w]--;
            else { puffCap[w]--; puffCap[l] = Math.max(1, puffCap[l] - 1); }
        }
        // Too tight even at the smallest caps, or only an equal pair fits: no puff would ever show a real winner, so the bout
        // ends here with neither side puffing (the same no-exchange exit a disappeared prize or a lost facing already uses).
        boolean fits = gap >= 0 && puffCap[w] != puffCap[l];
        if (!fits) endAt = Math.min(endAt, elapsed);
        GameplayLog.event(winner, "social", "contest room prize={} distance={} clear={} caps={}/{} fits={}", prize.kind(),
                Math.round(flatDistance() * 100) / 100.0, Math.round(gap * 100) / 100.0, puffCap[idx(first)], puffCap[idx(second)], fits);
    }

    private String role(YukkuriEntity body) { return body == winner ? "winner" : "loser"; }

    /** One slot of the bout's beat clock ({@code PUFF_FIRST + n * PUFF_EVERY}): puff beats, then the loser's waver, then its give-way. */
    private void puff(int t) {
        if (t == ROOM_BY) fitCaps();
        if (t >= PUFF_FIRST) minGap = Math.min(minGap, clearAir());
        if (t == giveAt) { giveWay(); return; }
        if (t == shrinkAt) { shrink(); return; }
        if (t == waverAt) { waver(t); return; }
        if (waverAt >= 0 || t < PUFF_FIRST || (t - PUFF_FIRST) % PUFF_EVERY != 0) return;
        int slot = (t - PUFF_FIRST) / PUFF_EVERY;
        if (slot >= ContestOdds.PUFF_BEATS) return;
        if (!facing(first, second) || !facing(second, first)) {
            logFacing("puff_skipped");
            // A bout that cannot puff again must still end with the loser giving way, inside the verdict's deadline — but only
            // once the winner would actually show a bigger puff than the loser at this beat (never a fold with nothing bigger shown).
            if (rounds > 0 && slot >= ContestOdds.PUFF_BEATS - 1
                    && ContestOdds.puffSize(puffCap[idx(winner)], rounds + 1) > ContestOdds.puffSize(puffCap[idx(loser)], rounds + 1))
                scheduleWaver(t);
            return;
        }
        var worn = !first.life().spendEnergy(SHOVE_ENERGY) ? first : !second.life().spendEnergy(SHOVE_ENERGY) ? second : null;
        if (worn != null) { collapse(worn, t); return; }
        // The one out-puffed sees the winner's bigger puff and takes it by its own nerve; at the last puff beat it has nothing bigger to give.
        int beat = rounds + 1;
        int sizeWinner = ContestOdds.puffSize(puffCap[idx(winner)], beat), sizeLoser = ContestOdds.puffSize(puffCap[idx(loser)], beat);
        var traits = loser.life().personality();
        unease += ContestOdds.puffUnease(sizeWinner - sizeLoser, traits.boldness(), traits.fear(winner.getUUID()));
        double nerve = ContestOdds.waverAt(ContestOdds.will(side(loser, winner, prize)));
        boolean tips = unease >= nerve || slot >= ContestOdds.PUFF_BEATS - 1 && sizeWinner > sizeLoser;
        // A challenge and an answer. Keep puffing in silence when the reply would still be running when the loser wavers (it needs its breath then).
        var speaker = rounds == 0 ? winner : rounds == 1 && !tips && replyFits(t) ? loser : null;
        rounds++;
        // Both stand planted and each blows the size its own body and will reach this beat; neither ever puffs while backing off.
        puffBeat(winner, sizeWinner, winner == speaker);
        puffBeat(loser, sizeLoser, loser == speaker);
        logFacing("puff");
        GameplayLog.event(winner, "social", "contest puff beat={} sizes={}/{} caps={}/{} unease={} waverAt={}", rounds,
                puffSize[idx(winner)], puffSize[idx(loser)], puffCap[idx(winner)], puffCap[idx(loser)], Math.round(unease * 100) / 100.0, Math.round(nerve * 100) / 100.0);
        if (tips) scheduleWaver(t);
    }

    private void scheduleWaver(int t) {
        waverAt = t + PUFF_HOLD;
        endAt = waverAt + WAVER_HOLD + BREAK_HOLD;
    }

    /** One body puffs at {@code size}; a bigger size than before swells afresh, the same size is held. */
    private void puffBeat(YukkuriEntity body, int size, boolean speaks) {
        boolean grew = size > puffSize[idx(body)];
        puffSize[idx(body)] = size;
        var facts = lineFacts(body, speaks ? prize.contestLine(body) : "").band("s" + size);
        boolean shown = perform(body, "contest_puff", Performances.face(puffEntry(body), facts), facts,
                playPuff(body, puffEntry(body), facts, wait(body, facts.line())));
        if (shown) body.publishReactionStart(YukkuriAction.PUFF, grew);
    }

    private String puffEntry(YukkuriEntity body) { return prize.puffEntry(body); }

    /** Plays the raid thief's fierce puff entry or the ordinary puff size entry, each as a literal request. */
    private static boolean playPuff(YukkuriEntity body, String entry, Facts facts, int delay) {
        return switch (entry) {
            case "anger.contest_puff_raid_size" -> Performances.play(body, "anger.contest_puff_raid_size", facts, delay);
            default -> Performances.play(body, "anger.contest_puff_size", facts, delay);
        };
    }

    /** A body that cannot pay for another puff is the one worn out: it wavers now, and loses the win if it held it. */
    private void collapse(YukkuriEntity worn, int t) {
        GameplayLog.event(worn, "social", "contest exhausted prize={} puff={} winnerWas={}", prize.kind(), rounds, winner.getUUID());
        if (worn == winner) { winner = loser; loser = worn; }
        rounds = Math.max(rounds, 1); // the worn body's waver is an exchange: the bout still ends with a verdict
        spent = true;
        waverAt = t;
        endAt = t + WAVER_HOLD + BREAK_HOLD;
        waver(t);
    }

    /** The loser sees the winner's bigger puff: it stops puffing and wavers, startling at it (worn out, it pants instead). */
    private void waver(int t) {
        giveAt = t + WAVER_HOLD;
        manner = ContestOdds.puffYield(spent || ContestOdds.winded(loser.life().energy(), loser.body().healthRatio()));
        puffSize[idx(loser)] = 0;
        // The loser's words come as its nerve goes (a full line takes about as long as the waver and the give-way together), so the
        // winner's claim after the verdict is not left waiting on it.
        var facts = lineFacts(loser, "contest_puff_fold");
        said = !facts.line().isEmpty();
        if (manner == ContestOdds.Yield.WINDED)
            perform(loser, "contest_waver", Performances.face("sad.contest_puff_winded", facts), facts,
                    Performances.play(loser, "sad.contest_puff_winded", facts, wait(loser, facts.line())));
        else {
            // It sees the bigger puff and flinches (one startle), then shrinks back afraid for the rest of the waver.
            shrinkAt = t + ClipMarkers.of(YukkuriAction.STARTLE.id()).length();
            perform(loser, "contest_waver", Performances.face("fear.contest_puff_startle", facts), facts,
                    Performances.play(loser, "fear.contest_puff_startle", facts, wait(loser, facts.line())));
        }
        // The winner keeps its puff at its full size and watches the other waver.
        var held = Facts.of("").band("s" + puffSize[idx(winner)]);
        perform(winner, "contest_puff_hold", Performances.face(puffEntry(winner), held), held, playPuff(winner, puffEntry(winner), held, 0));
        GameplayLog.event(winner, "social", "contest waver loser={} manner={} sizes={}/{} unease={}", loser.getUUID(), manner, puffSize[idx(winner)], puffSize[idx(loser)],
                Math.round(unease * 100) / 100.0);
    }

    /** The flinch is over: the loser shrinks back, trembling and afraid, until it gives way. */
    private void shrink() {
        var facts = Facts.of("");
        perform(loser, "contest_shrink", Performances.face("fear.contest_puff_waver", facts), facts,
                Performances.play(loser, "fear.contest_puff_waver", facts));
    }

    /**
     * From the give-way through the break before the verdict both bodies keep their look on each other, so the winner's watch
     * gaze holds across the whole handoff into the claim beat (yaw stays in the LookControl/Motor path).
     */
    private void watchEyes() {
        first.getLookControl().setLookAt(second, 30, 30);
        second.getLookControl().setLookAt(first, 30, 30);
    }

    /** The loser gives way in place (cowed or winded, never puffing), and the winner holds a steady stare. */
    private void giveWay() {
        // A line that found the lawn too busy at the waver gets one more try as the loser gives way.
        var facts = (said ? Facts.of("") : lineFacts(loser, "contest_puff_fold")).band(manner == ContestOdds.Yield.WINDED ? "fold" : "");
        boolean shown = switch (manner) {
            case WINDED -> perform(loser, "contest_lost", Performances.face("sad.contest_puff_winded", facts), facts,
                    Performances.play(loser, "sad.contest_puff_winded", facts, wait(loser, facts.line())));
            case AFRAID -> perform(loser, "contest_lost", Performances.face("fear.contest_puff_fold", facts), facts,
                    Performances.play(loser, "fear.contest_puff_fold", facts, wait(loser, facts.line())));
        };
        var watch = Facts.of("");
        perform(winner, "contest_watch", Performances.face("task.contest_puff_watch", watch), watch,
                Performances.play(winner, "task.contest_puff_watch", watch));
        GameplayLog.event(winner, "social", "contest give_way loser={} manner={} accepted={}", loser.getUUID(), manner, shown);
    }

    /** The facts of a beat whose line is spoken only if its turn comes soon enough; what happens to it is logged. */
    private Facts lineFacts(YukkuriEntity body, String event) {
        if (event.isEmpty()) return Facts.of("");
        if (wait(body, event) > LINE_WAIT) {
            GameplayLog.event(body, "social", "contest line_dropped prize={} role={} event={} wait={}", prize.kind(), role(body), event, wait(body, event));
            return Facts.of("");
        }
        return Facts.of(event).whenSpoken(spoken -> GameplayLog.event(body, "social", "contest speech prize={} role={} event={} spoken={}",
                prize.kind(), role(body), event, spoken));
    }

    /** Ticks until {@code body} may say a line of this beat's rank (0 when it has none): a delayed cue comes due a tick after its delay, so two ticks of margin. */
    private int wait(YukkuriEntity body, String line) {
        return line.isEmpty() ? 0 : (int) Math.max(0, body.nextSpeech(2) - body.level().getGameTime()) + 2;
    }

    /** Notes the beat the performance declared for the arbiter and logs whether the face layer took it. */
    private boolean perform(YukkuriEntity body, String name, String face, Facts facts, boolean shown) {
        body.getLookControl().setLookAt(body == first ? second : first, 30, 30);
        body.beat(name, face, facts.line());
        finishBeat(body, null, name, face, facts.line(), shown);
        return shown;
    }

    /** A bout that ends before its verdict (death, panic, a command, a third body) leaves nobody puffing at thin air. */
    void abandon() {
        if (!settled) prize.abandoned(first, second);
        if (level != Level.PUFF_DECIDE || settled) return;
        for (var body : new YukkuriEntity[]{first, second})
            if (body.isAlive() && !body.isPanicking() && body.reactionAction() == YukkuriAction.PUFF) body.cancelReaction();
    }

    private static int longestLine(YukkuriEntity speaker, String event) {
        var species = speaker.getVariant().dialogueSpecies();
        var tier = speaker.speechTier();
        return NativeDialogue.choices(species, tier, speaker.myon().quirk(), event).stream()
                .mapToInt(line -> line.ticksFor(species, tier)).max().orElse(0);
    }

    private boolean replyFits(int t) {
        long afterReply = loser.nextSpeech(2) + 2 + longestLine(loser, prize.contestLine(loser)) + SpeechTurn.TURN_BREATH;
        return afterReply <= loser.level().getGameTime() + PUFF_EVERY + PUFF_HOLD;
    }

    private static float error(YukkuriEntity body, YukkuriEntity peer) {
        return Math.abs(Mth.wrapDegrees(SurfaceApproach.yaw(body.position(), peer.position()) - body.yBodyRot));
    }

    static boolean facing(YukkuriEntity body, YukkuriEntity peer) {
        return error(body, peer) <= Face.FACE_ARRIVED;
    }

    private void logFacing(String phase) {
        GameplayLog.event(winner, "social",
                "contest facing phase={} peer={} errors={}/{} tolerance={} distance={} reach={} clips={}/{} starts={}/{} sizes={}/{}",
                phase, loser.getUUID(), error(winner, loser), error(loser, winner), Face.FACE_ARRIVED,
                Math.sqrt(first.distanceToSqr(second)), reach(first, second), winner.getAnimationId(), loser.getAnimationId(),
                winner.getAnimationStartTick(), loser.getAnimationStartTick(), puffSize[idx(winner)], puffSize[idx(loser)]);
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
        // The windup beat opens one impact marker (10 ticks) before the blow lands. A different face declared here would either be
        // held back by the 10-tick floor so the hit face cuts it short, or flood the gap with a sub-floor flash; an empty face let
        // the rage course's fallback mood leak. Both contestants therefore keep their standoff look through every windup, and the
        // verdict declares the loser's parting look once the exchange is really over.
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
        settled = true;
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
                foodQuarrel();
                claim("smug");
            }
            case SUMO_DECIDE -> {
                relations.relate(loser.getUUID(), winner.getUUID(), -1);
                foodQuarrel();
                sumoEnd();
            }
            case PUFF_DECIDE -> {
                GameplayLog.event(winner, "social", "contest puff_gap min={} caps={}/{} overlap={}", Math.round(minGap * 100) / 100.0,
                        puffCap[0], puffCap[1], minGap < 0);
                relations.relate(loser.getUUID(), winner.getUUID(), -3);
                relations.relate(winner.getUUID(), loser.getUUID(), -2);
                if (prize.need(loser) >= 45) loser.mind().add(4, "contest_puff");
                YukkuriSocial.quarrelled(winner, loser);
                // The loser gave way at the break and the winner held its stare through it (which also clears the swing from the
                // threat to the smug look); the claim follows the loser's own line.
                claim("smug", winner.nextSpeech(2));
            }
            default -> {
                relations.relate(loser.getUUID(), winner.getUUID(), -8);
                relations.relate(winner.getUUID(), loser.getUUID(), -5);
                loser.life().personality().relationshipChanged(winner.getUUID(), 0, 15);
                loser.mind().add(10, "contest_attack");
                YukkuriSocial.quarrelled(winner, loser);
                var lp = loser.life().personality();
                loser.fleeFrom(winner);
                // Align defeat words, flight and aftermath at the verdict (S1, T5, T6): the flight raises the loser's fright course,
                // and the verdict beat shows that course's own stage face for its words (a bold one startled then afraid, a timid one
                // horrified); no anger course is started here, so the flight never hides a rage under a fright face and a lingering
                // light wound is never repainted as a sulk.
                var feeling = loser.mind().feeling();
                String loserFace = feeling.moodFace();
                if (loserFace == null) loserFace = ContestOdds.contestLoserFace(lp.boldness(), lp.selfControl(), lp.friendliness());
                deferredBeat(loser, YukkuriAction.FLEE, "contest_lost", loserFace, "contest_lost", FaceTier.Tier.LONG,
                        FaceMood.lineStyle(loserFace));
                claim("smug");
            }
        }
        prize.settle(winner, true, loser.getUUID());
        prize.settle(loser, false, winner.getUUID());
        if (level == Level.ATTACK_DECIDE) GroupInteractionGoal.witnessedAttack(loser, winner);
    }

    /**
     * A food contest that ends in anyone going without leaves both bodies the record of a quarrel (the same record a puff or an
     * attack writes), so the existing makeup follows for a warm pair and a hostile one keeps its distance. A polite yield is no quarrel.
     */
    private void foodQuarrel() {
        if ("food".equals(prize.kind())) YukkuriSocial.quarrelled(winner, loser);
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
