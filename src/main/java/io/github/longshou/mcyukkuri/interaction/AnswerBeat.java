package io.github.longshou.mcyukkuri.interaction;

import io.github.longshou.mcyukkuri.entity.presentation.FaceTier;
import io.github.longshou.mcyukkuri.social.OwnerFear;

/**
 * What a pet shows at once for a wheel click: the "I heard you" beat of an accepted verbal click, the answer of a refusal that comes from
 * its own state, and the praised face. Pure choice by the pet's own numbers; {@link WheelAnswers} reads the pet and shows the beat.
 * {@code event} is the dialogue event of the designed line, {@code interim} an existing event spoken until that event has lines.
 */
public record AnswerBeat(String face, String variant, String event, String interim, FaceTier.Tier tier) {
    /** The numbers that split the beats: dread of the owner (0-1), traits (0-100), and whether the body is drowsy or in urgent need. */
    public record Stats(double dread, int obedience, int selfControl, int boldness, int attachment, boolean drowsy, boolean needy) {}

    /** Clicks this close together (ticks) are one run: each further one shows a more visible beat (never more stats). */
    public static final int RUN_WINDOW = 60;
    /** Obedience below this pushes back at an invite it does not want; at or above it declines politely. */
    private static final int DEFIANT_OBEDIENCE = 40, PLIABLE_OBEDIENCE = 50;
    /** Self-control from which a disobedient pet declines coolly instead of puffing its cheeks. */
    private static final int COOL_SELF_CONTROL = 50;
    /** Boldness or attachment from which a pet looks up at its owner's voice. */
    private static final int LOOKS_UP = 55;

    /** The beat for an accepted verbal click; {@code harsh} for a scold or a stern question, {@code escalated} from the second click of a run. */
    public static AnswerBeat ack(Stats s, boolean harsh, boolean escalated) {
        // Always a notice: the answer that follows the click must be able to replace it.
        var tier = FaceTier.Tier.SHORT;
        if (s.dread() >= OwnerFear.SHRINK_DREAD) return new AnswerBeat(escalated ? "teary_frown" : "surprise", "stiffen", "", "", tier);
        if (s.drowsy()) return new AnswerBeat(escalated ? "waking" : "sleepy", "half_wake", "", "", tier);
        if (s.boldness() >= LOOKS_UP || s.attachment() >= LOOKS_UP) {
            if (harsh) return new AnswerBeat(escalated ? "confused_small" : "thinking", "look_up", "", "", tier);
            return new AnswerBeat(escalated ? "happy" : "open_smile", "perk_up", "", "", tier);
        }
        return new AnswerBeat(escalated ? "confused_small" : harsh ? "surprise" : "neutral", "attend", "", "", tier);
    }

    /** The answer to a refusal from the pet's own state ({@code fear}, {@code occupied}, {@code leisure}); {@code invite} for sing, exercise, lie down, show rump. */
    public static AnswerBeat refusal(String reason, boolean invite, Stats s, boolean escalated) {
        var tier = escalated ? FaceTier.Tier.MEDIUM : FaceTier.Tier.SHORT;
        String event = invite ? "invite_refuse" : reason.equals("fear") ? "afraid" : "busy";
        String interim = invite ? (reason.equals("fear") ? "afraid" : reason.equals("leisure") ? "refuse" : "busy") : event;
        if (reason.equals("fear")) {
            if (s.dread() >= OwnerFear.PLEAD_DREAD || s.obedience() >= PLIABLE_OBEDIENCE)
                return new AnswerBeat("teary_frown", "tremble_apology", event, interim, tier);
            if (s.boldness() >= 60 && s.dread() < OwnerFear.SHRINK_DREAD) return new AnswerBeat("cheek_puff", "defiant", event, interim, tier);
            return new AnswerBeat("surprise", "flinch", event, interim, tier);
        }
        if (s.drowsy()) return new AnswerBeat(escalated ? "waking" : "sleepy", "slow_turn", event, interim, tier);
        if (s.needy() && !reason.equals("leisure")) return new AnswerBeat("teary", "needy", event, interim, tier);
        if (invite || reason.equals("leisure")) {
            if (s.obedience() >= DEFIANT_OBEDIENCE) return new AnswerBeat("closed_smile", "polite_decline", event, interim, tier);
            if (s.selfControl() >= COOL_SELF_CONTROL) return new AnswerBeat("hmph", "cool_decline", event, interim, tier);
            return new AnswerBeat("cheek_puff", "pushback", event, interim, tier);
        }
        return new AnswerBeat("surprise", "busy", event, interim, tier);
    }

    /** The face of a plain praise that lands: relief from a pet that dreads its owner, pride from a bold loose one, joy from a clinging one. */
    public static AnswerBeat praised(Stats s) {
        if (s.dread() >= OwnerFear.SHRINK_DREAD) return new AnswerBeat("teary_smile", "relieved", "pet_praised", "caregiver", FaceTier.Tier.MEDIUM);
        if (s.boldness() >= 60 && s.attachment() < 50) return new AnswerBeat("smug", "proud", "pet_praised", "caregiver", FaceTier.Tier.MEDIUM);
        if (s.attachment() >= 50) return new AnswerBeat("happy", "glad", "pet_praised", "caregiver", FaceTier.Tier.MEDIUM);
        return new AnswerBeat("closed_smile", "shy", "pet_praised", "caregiver", FaceTier.Tier.MEDIUM);
    }

    /** Whether a click this many ticks after the last one of the run continues it. */
    public static boolean continuesRun(long sinceLast) { return sinceLast >= 0 && sinceLast <= RUN_WINDOW; }
}
