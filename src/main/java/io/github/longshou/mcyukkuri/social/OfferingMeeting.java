package io.github.longshou.mcyukkuri.social;

/**
 * The offerer's side of the offering as a meeting with the recipient (pure; no Minecraft types, unit-tested directly): CALL (it walks to its stand
 * of the shared {@code Rendezvous} site and calls, the recipient comes by its own decision or not) then ASK, INSIST and GIVE. The meeting is
 * kept only while both stand in place; losing it sends the offerer back to CALL. Only GIVE is bound (the core has given out): every earlier
 * stage ends clean through {@link #preempt} or its own verdict, leaving nothing on either body.
 */
final class OfferingMeeting {
    enum Stage { CALL, ASK, INSIST, GIVE, ENDED }
    /** What happened on a step, for the executor to act on. */
    enum Beat { NONE, ASK, INSIST, INSIST_CRY, WAVER_CHECK, GIVE, SPARED, UNWILLING, NO_MEETING }

    static final int INSIST_TICKS = 70, CRY_TICK = 32, WAVER_TICK = 35;

    /** What the offerer perceives this tick. */
    record Look(boolean spared, boolean met, boolean unwilling, boolean wavers, boolean late) {}

    private Stage stage = Stage.CALL;
    private Beat verdict = Beat.NONE;
    private final int askTicks;
    private int held;
    private boolean waverRolled;

    OfferingMeeting(int askTicks) { this.askTicks = askTicks; }

    /** A dying body's own gift: the split is already under way. */
    static OfferingMeeting dedicated() {
        var m = new OfferingMeeting(0);
        m.stage = Stage.GIVE;
        return m;
    }

    Stage stage() { return stage; }
    /** Ticks held in the present ASK or INSIST. */
    int held() { return held; }
    /** How the meeting ended before the split ({@link Beat#NONE} while it stands or after it was given). */
    Beat verdict() { return verdict; }
    boolean ended() { return stage == Stage.ENDED; }
    /** True once the irreversible split is under way: nothing yields to it. */
    boolean bound() { return stage == Stage.GIVE; }

    Beat step(Look look) {
        switch (stage) {
            case CALL -> {
                if (look.spared()) return end(Beat.SPARED);
                if (look.met()) { stage = Stage.ASK; held = 0; return Beat.ASK; }
                if (look.late()) return end(Beat.NO_MEETING);
            }
            case ASK -> {
                if (look.spared()) return end(Beat.SPARED);
                if (!look.met()) return lose();
                if (++held >= askTicks) {
                    if (look.unwilling()) return end(Beat.UNWILLING);
                    stage = Stage.INSIST; held = 0;
                    return Beat.INSIST;
                }
            }
            case INSIST -> {
                if (look.spared()) return end(Beat.SPARED);
                if (!look.met()) return lose();
                held++;
                if (held == CRY_TICK) return Beat.INSIST_CRY;
                if (held == WAVER_TICK && !waverRolled && look.wavers()) return Beat.WAVER_CHECK;
                if (held >= INSIST_TICKS) { stage = Stage.GIVE; return Beat.GIVE; }
            }
            default -> { }
        }
        return Beat.NONE;
    }

    /** The result of the {@link Beat#WAVER_CHECK} roll. */
    Beat wavered(boolean gaveWay) {
        waverRolled = true;
        return gaveWay ? end(Beat.UNWILLING) : Beat.NONE;
    }

    /** Something stronger took the offerer before the split: true when the meeting ended clean, false while bound. */
    boolean preempt() {
        if (stage == Stage.GIVE) return false;
        if (stage != Stage.ENDED) { stage = Stage.ENDED; verdict = Beat.NONE; }
        return true;
    }

    private Beat lose() { stage = Stage.CALL; held = 0; return Beat.NONE; }

    private Beat end(Beat why) { stage = Stage.ENDED; verdict = why; return why; }
}
