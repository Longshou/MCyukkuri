package io.github.longshou.mcyukkuri.event;

import io.github.longshou.mcyukkuri.social.PuffAnswer;
import static io.github.longshou.mcyukkuri.social.Temperament.ramp;

/**
 * Pure weighing for a kept pet noticing one or more intruders (stray, wild, or bandit crew)
 * entering her learned home or approaching her master's food. Zero Minecraft imports so every
 * trade-off, mind-change and intruder answer can be pinned by unit tests.
 * Designed generally so later yard gang raids (package 3c) plug straight into {@link IntruderKind}.
 */
public final class HomeGuardMath {
    private HomeGuardMath() {}

    /** General intruder classification shared by single strays, wild visitors, and raiding bandit gangs. */
    public enum IntruderKind {
        STRAY, WILD, BANDIT;

        public boolean hostile() { return this == BANDIT; }
    }

    /** The four possible home-guard choices by a pet at home. */
    public enum Action {
        BLOCK_PUFF,
        CALL_MASTER,
        HIDE,
        JOIN_MEAL
    }

    /** How the intruder answers when challenged at the home or bowl. */
    public enum IntruderAnswer {
        FLEE,
        PUFF_BACK,
        BEG
    }

    /** Full weighing inputs taken strictly from what the pet perceives and remembers. */
    public record Inputs(
            boolean adult,
            boolean frail,
            boolean carryingYoung,
            boolean myon,
            boolean foodTargeted,
            boolean masterPresent,
            boolean masterHeard,
            boolean formerlyLost,
            boolean canEatNow,
            int boldness,
            int friendliness,
            int selfControl,
            int attachment,
            int obedience,
            int masterCloseness,
            double ownerDread,
            int strayCloseness,
            int fearOfIntruder,
            float nutrition,
            double ownMight,
            double totalIntruderMight,
            int intruderCount,
            IntruderKind kind
    ) {}

    /** Scored breakdown for logging and unit tests. */
    public record Weighing(Action choice, double blockPuff, double callMaster, double hide, double joinMeal) {}

    /** Intruder answer inputs taken strictly from the intruder's own state and what it sees. */
    public record IntruderInputs(
            int boldness,
            int friendliness,
            int fearOfDefender,
            float nutrition,
            double ownMight,
            double defenderMight,
            int crewCount,
            IntruderKind kind,
            boolean masterPresent,
            boolean lostPuff,
            boolean weak
    ) {}

    /**
     * Weighs all four actions continuously. High courage, loyalty to master, strict education (high obedience),
     * strength edge, Myon overprotectiveness, and master arrival push toward {@link Action#BLOCK_PUFF}.
     * High attachment and closeness to master when outnumbered or outmatched push toward {@link Action#CALL_MASTER}
     * (only eligible when the master is not already standing here and could hear the call).
     * Low courage, frailty, fear, losing nerve mid-meeting, or overwhelming numbers push toward {@link Action#HIDE}.
     * Hunger, friendliness, lenient education (low obedience), and prior friendship with a non-bandit intruder
     * touching food push toward {@link Action#JOIN_MEAL}.
     */
    public static Weighing weigh(Inputs in) {
        double bold = Math.clamp(in.boldness(), 0, 100) / 100.0;
        double friendly = Math.clamp(in.friendliness(), 0, 100) / 100.0;
        double control = Math.clamp(in.selfControl(), 0, 100) / 100.0;
        double attach = Math.clamp(in.attachment(), 0, 100) / 100.0;
        double strict = Math.clamp(in.obedience(), 0, 100) / 100.0;
        double lenient = 1.0 - strict;
        double loyalty = ramp(in.masterCloseness(), -10, 40);
        double dread = Math.clamp(in.ownerDread(), 0.0, 1.0);
        double friendBond = ramp(in.strayCloseness(), 0, 25);
        double fear = ramp(in.fearOfIntruder(), 0, 60);
        double hunger = 1.0 - ramp(in.nutrition(), 15, 70);
        double ratio = Math.clamp(in.ownMight() / Math.max(0.10, in.totalIntruderMight()), 0.25, 2.0);
        double edge = ramp(ratio, 0.40, 1.40);
        double outnumbered = ramp(Math.max(1, in.intruderCount()), 1, 4);
        double bandit = in.kind() == IntruderKind.BANDIT ? 1.0 : 0.0;
        boolean vulnerable = !in.adult() || in.frail() || in.carryingYoung();

        double block = 0.48 * bold
                + 0.24 * edge
                + 0.16 * loyalty * (1.0 - 0.65 * dread)
                + 0.16 * strict
                + 0.08 * control
                + (in.foodTargeted() ? 0.08 : 0.0)
                + (in.myon() ? 0.32 : 0.0)
                + (in.masterPresent() ? 0.24 : 0.0)
                - 0.22 * outnumbered
                - 0.32 * fear
                - 0.26 * friendBond * (1.0 - bandit)
                - (vulnerable ? 0.38 : 0.0)
                - (in.formerlyLost() ? 0.45 : 0.0);

        double call = -1.0;
        if (!in.masterPresent() && in.masterHeard()) {
            double needsHelp = Math.max(outnumbered, 1.0 - edge);
            call = 0.26
                    + 0.30 * attach
                    + 0.22 * loyalty * (1.0 - 0.80 * dread)
                    + 0.16 * needsHelp
                    + 0.12 * strict
                    + (in.foodTargeted() ? 0.10 : 0.0)
                    + (bandit > 0 ? 0.14 : 0.0)
                    + (in.formerlyLost() ? 0.12 : 0.0)
                    - (in.myon() ? 0.16 : 0.0)
                    - 0.28 * dread
                    - 0.30 * friendBond * (1.0 - bandit);
        }

        double hide = 0.48 * (1.0 - bold)
                + 0.32 * fear
                + 0.22 * (1.0 - edge)
                + 0.20 * outnumbered
                + 0.12 * bandit
                + 0.18 * dread
                + (vulnerable ? 0.36 : 0.0)
                + (in.formerlyLost() ? 0.32 : 0.0)
                - (in.myon() ? 0.28 : 0.0)
                - (in.masterPresent() ? 0.24 : 0.0);

        double join = -1.0;
        if (in.foodTargeted() && in.canEatNow() && in.kind() != IntruderKind.BANDIT) {
            join = 0.12
                    + 0.44 * hunger
                    + 0.24 * friendly
                    + 0.24 * lenient
                    + 0.34 * friendBond
                    - 0.24 * strict
                    - 0.18 * loyalty
                    - 0.10 * fear
                    - (in.myon() ? 0.26 : 0.0);
        }

        Action best = Action.HIDE;
        double top = hide;
        if (block > top) { top = block; best = Action.BLOCK_PUFF; }
        if (call > top) { top = call; best = Action.CALL_MASTER; }
        if (join > top) { top = join; best = Action.JOIN_MEAL; }
        return new Weighing(best, block, call, hide, join);
    }

    /**
     * Mid-meeting reassessment: returns true when the newly weighed choice replaces the running one
     * (for instance, the pet lost courage after a puff contest, or the master arrived to back her up).
     */
    public static boolean shouldSwitch(Action current, Weighing next, boolean masterJustArrived, boolean justLost) {
        if (next.choice() == current) return false;
        if (masterJustArrived || justLost) return true;
        double curScore = scoreOf(current, next);
        double nextScore = scoreOf(next.choice(), next);
        return nextScore >= curScore + 0.14;
    }

    private static double scoreOf(Action action, Weighing w) {
        return switch (action) {
            case BLOCK_PUFF -> w.blockPuff();
            case CALL_MASTER -> w.callMaster();
            case HIDE -> w.hide();
            case JOIN_MEAL -> w.joinMeal();
        };
    }

    /**
     * Intruder's answer when challenged by the home's pet (reuses {@link PuffAnswer#defiance} and {@link PuffAnswer#fearWariness}).
     * Losers, frail bodies, and intruders facing the arriving master flee; hungry non-bandit strays may beg;
     * bold, strong or crew-backed intruders puff back.
     */
    public static IntruderAnswer intruderAnswer(IntruderInputs in) {
        if (in.lostPuff() || in.weak()) return IntruderAnswer.FLEE;
        double wariness = PuffAnswer.fearWariness(in.fearOfDefender());
        if (in.masterPresent()) {
            double nerve = Math.clamp(in.boldness() / 100.0 + 0.08 * Math.clamp(in.crewCount(), 0, 3) - wariness, 0.0, 1.0);
            if (in.kind() != IntruderKind.BANDIT || nerve < 0.75) return IntruderAnswer.FLEE;
        }
        double sizeEdge = Math.clamp(in.ownMight() / Math.max(0.10, in.defenderMight()) - 1.0, -1.0, 1.0);
        double crewBoost = 0.08 * Math.clamp(in.crewCount(), 0, 3);
        double hungerDesp = PuffAnswer.hungerDesperation(in.nutrition());
        double defiance = Math.clamp(PuffAnswer.defiance(in.boldness(), 0.5, sizeEdge, wariness, hungerDesp) + crewBoost, 0.0, 1.0);
        boolean hungry = in.nutrition() < 55.0;
        if (in.kind() != IntruderKind.BANDIT && hungry && (in.friendliness() >= 45 || defiance < 0.55) && wariness < 0.70) {
            return IntruderAnswer.BEG;
        }
        if (defiance >= PuffAnswer.DEFIANT_AT + 0.08 && wariness < 0.62) {
            return IntruderAnswer.PUFF_BACK;
        }
        return IntruderAnswer.FLEE;
    }

    /**
     * Whether a master's reaction after {@code action} counts as reinforcing praise (vs scolding)
     * through the existing {@code PetCare}/{@code PetLessons}/{@code PetLife} feedback path.
     * Guarding/calling welcomes praise; joining an intruder's meal welcomes scolding.
     */
    public static boolean praiseWorthy(Action action) {
        return action == Action.BLOCK_PUFF || action == Action.CALL_MASTER;
    }

    public static boolean scoldWorthy(Action action) {
        return action == Action.JOIN_MEAL;
    }
}
