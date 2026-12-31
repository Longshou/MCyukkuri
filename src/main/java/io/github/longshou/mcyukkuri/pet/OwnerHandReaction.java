package io.github.longshou.mcyukkuri.pet;

import io.github.longshou.mcyukkuri.dialogue.SpeechAddress.HumanRelation;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import java.util.Locale;

/**
 * Pure stat- and relationship-driven reactions for the four owner hand moments (F16):
 * picked up (gentle LIFT), put down (gentle RELEASE from LIFT), let go after a grip (RELEASE/end from GRIP),
 * and abandoned (ABANDON). Uses deterministic per-individual interval cutoffs and matches dialogue event variants
 * directly so face, clip, motion and voiced line agree. Hostile address ("家伙") is gated strictly to
 * {@link HumanRelation#OWNER_HOSTILE}. Zero Minecraft runtime dependencies.
 */
public final class OwnerHandReaction {
    public enum Moment {
        PICKED_UP("owner_picked_up"),
        PUT_DOWN("owner_put_down"),
        GRIP_RELEASE("owner_grip_release"),
        ABANDONED("owner_abandoned");

        public final String event;

        Moment(String event) { this.event = event; }

        public String id() { return name().toLowerCase(Locale.ROOT); }
    }

    /** Existing owner relation, personality traits (0-100), dread (0-1), age and individual seed. */
    public record Subject(
            HumanRelation relation,
            double dread,
            int attachment,
            int obedience,
            int boldness,
            int friendliness,
            int selfControl,
            int closeness,
            boolean warmed,
            boolean adult,
            long seed) {}

    /** Chosen visible beat, dialogue variant, clip length floor and optional walk outcome. */
    public record Beat(
            Moment moment,
            String variant,
            YukkuriAction clip,
            String face,
            int clipTicks,
            boolean boltAway,
            boolean chaseOwner) {
        public String event() { return moment.event; }
    }

    // Overlapping per-individual interval bounds.
    private static final double PICK_STIFF_DREAD_LO = 0.26, PICK_STIFF_DREAD_HI = 0.36;
    private static final double PICK_STIFF_SHY_LO = 0.16, PICK_STIFF_SHY_HI = 0.24;
    private static final double PICK_MELT_ATT_LO = 56.0, PICK_MELT_ATT_HI = 68.0;
    private static final double PICK_SHY_BOLD_LO = 36.0, PICK_SHY_BOLD_HI = 46.0;

    private static final double PUT_MORE_ATT_LO = 56.0, PUT_MORE_ATT_HI = 68.0;
    private static final double PUT_RELIEF_DREAD_LO = 0.16, PUT_RELIEF_DREAD_HI = 0.26;
    private static final double PUT_RELIEF_BOLD_LO = 36.0, PUT_RELIEF_BOLD_HI = 46.0;
    private static final double PUT_POLITE_CTRL_LO = 56.0, PUT_POLITE_CTRL_HI = 68.0;
    private static final double PUT_POLITE_OBEY_LO = 64.0, PUT_POLITE_OBEY_HI = 76.0;

    private static final double GRIP_RUN_BOLD_LO = 44.0, GRIP_RUN_BOLD_HI = 56.0;
    private static final double GRIP_RUN_DREAD_LO = 0.32, GRIP_RUN_DREAD_HI = 0.42;
    private static final double GRIP_RUN_OBEY_LO = 52.0, GRIP_RUN_OBEY_HI = 64.0;
    private static final double GRIP_TREMBLE_DREAD_LO = 0.16, GRIP_TREMBLE_DREAD_HI = 0.26;
    private static final double GRIP_TREMBLE_BOLD_LO = 36.0, GRIP_TREMBLE_BOLD_HI = 48.0;

    private static final double ABANDON_CHASE_ATT_LO = 62.0, ABANDON_CHASE_ATT_HI = 74.0;
    private static final double ABANDON_CHASE_CLOSE_LO = 16.0, ABANDON_CHASE_CLOSE_HI = 28.0;
    private static final double ABANDON_CHASE_DREAD_LO = 0.28, ABANDON_CHASE_DREAD_HI = 0.38;
    private static final double ABANDON_CHASE_BOLD_LO = 34.0, ABANDON_CHASE_BOLD_HI = 46.0;
    private static final double ABANDON_BEG_DREAD_LO = 0.20, ABANDON_BEG_DREAD_HI = 0.30;
    private static final double ABANDON_BEG_OBEY_LO = 58.0, ABANDON_BEG_OBEY_HI = 70.0;
    private static final double ABANDON_BEG_ATT_LO = 38.0, ABANDON_BEG_ATT_HI = 50.0;

    private static final int SALT_PICK_STIFF = 1601, SALT_PICK_SHY_DREAD = 1602, SALT_PICK_MELT = 1603, SALT_PICK_SHY_BOLD = 1604;
    private static final int SALT_PUT_MORE = 1611, SALT_PUT_RELIEF_D = 1612, SALT_PUT_RELIEF_B = 1613, SALT_PUT_CTRL = 1614, SALT_PUT_OBEY = 1615;
    private static final int SALT_GRIP_RUN_B = 1621, SALT_GRIP_RUN_D = 1622, SALT_GRIP_RUN_O = 1623, SALT_GRIP_TREM_D = 1624, SALT_GRIP_TREM_B = 1625;
    private static final int SALT_AB_CHASE_A = 1631, SALT_AB_CHASE_C = 1632, SALT_AB_CHASE_D = 1633, SALT_AB_CHASE_B = 1634;
    private static final int SALT_AB_BEG_D = 1635, SALT_AB_BEG_O = 1636, SALT_AB_BEG_A = 1637;

    private OwnerHandReaction() {}

    public static Beat decide(Moment moment, Subject s) {
        return switch (moment) {
            case PICKED_UP -> pickedUp(s);
            case PUT_DOWN -> putDown(s);
            case GRIP_RELEASE -> gripReleased(s);
            case ABANDONED -> abandoned(s);
        };
    }

    private static Beat pickedUp(Subject s) {
        if (s.relation() == HumanRelation.OWNER_HOSTILE) {
            return beat(Moment.PICKED_UP, "hostile", YukkuriAction.BRACE, "braced_glare", 24, false, false);
        }
        double stiffAt = cut(PICK_STIFF_DREAD_LO, PICK_STIFF_DREAD_HI, s.seed(), SALT_PICK_STIFF, (s.boldness() - 50) / 100.0);
        double shyDreadAt = cut(PICK_STIFF_SHY_LO, PICK_STIFF_SHY_HI, s.seed(), SALT_PICK_SHY_DREAD, (s.boldness() - 50) / 100.0);
        if (s.dread() >= stiffAt || (!s.warmed() && s.dread() >= shyDreadAt && s.boldness() < 45)) {
            return beat(Moment.PICKED_UP, "stiff", YukkuriAction.TREMBLE, "afraid", 28, false, false);
        }
        double meltAt = cut(PICK_MELT_ATT_LO, PICK_MELT_ATT_HI, s.seed(), SALT_PICK_MELT, (50 - s.friendliness()) / 100.0);
        if (s.warmed() || (s.relation() == HumanRelation.OWNER_FOND && s.attachment() >= meltAt && s.dread() < 0.16 && s.closeness() >= 15)) {
            return beat(Moment.PICKED_UP, "melt", YukkuriAction.SWAY, "closed_smile", 30, false, false);
        }
        double shyBoldAt = cut(PICK_SHY_BOLD_LO, PICK_SHY_BOLD_HI, s.seed(), SALT_PICK_SHY_BOLD, 0);
        if (s.boldness() < shyBoldAt || s.dread() >= 0.12) {
            return beat(Moment.PICKED_UP, "shy", YukkuriAction.SHY, "shy_peek", 26, false, false);
        }
        return beat(Moment.PICKED_UP, "plain", YukkuriAction.GREET, s.closeness() >= 20 ? "happy" : "neutral", 24, false, false);
    }

    private static Beat putDown(Subject s) {
        if (s.relation() == HumanRelation.OWNER_HOSTILE) {
            return beat(Moment.PUT_DOWN, "hostile", YukkuriAction.SHAKE, "hmph", 26, false, false);
        }
        double moreAt = cut(PUT_MORE_ATT_LO, PUT_MORE_ATT_HI, s.seed(), SALT_PUT_MORE, (50 - s.friendliness()) / 100.0);
        if (s.relation() == HumanRelation.OWNER_FOND && s.attachment() >= moreAt && s.dread() < 0.18
                && (s.warmed() || s.friendliness() >= 45 || s.closeness() >= 25)) {
            return beat(Moment.PUT_DOWN, "more", YukkuriAction.JOY_JUMP, "happy", 28, false, false);
        }
        double reliefDreadAt = cut(PUT_RELIEF_DREAD_LO, PUT_RELIEF_DREAD_HI, s.seed(), SALT_PUT_RELIEF_D, 0);
        double reliefBoldAt = cut(PUT_RELIEF_BOLD_LO, PUT_RELIEF_BOLD_HI, s.seed(), SALT_PUT_RELIEF_B, 0);
        if (s.dread() >= reliefDreadAt || s.boldness() < reliefBoldAt) {
            return beat(Moment.PUT_DOWN, "relieved", YukkuriAction.SHAKE, "relieved", 28, false, false);
        }
        double ctrlAt = cut(PUT_POLITE_CTRL_LO, PUT_POLITE_CTRL_HI, s.seed(), SALT_PUT_CTRL, 0);
        double obeyAt = cut(PUT_POLITE_OBEY_LO, PUT_POLITE_OBEY_HI, s.seed(), SALT_PUT_OBEY, 0);
        if (s.selfControl() >= ctrlAt || s.obedience() >= obeyAt) {
            return beat(Moment.PUT_DOWN, "polite", YukkuriAction.BOW, "closed_smile", 28, false, false);
        }
        return beat(Moment.PUT_DOWN, "plain", YukkuriAction.SWAY, "closed_smile", 26, false, false);
    }

    /** Out of a hand that has crushed it, whoever's it was: away from it, or a shaking heap; never a word against it yet. */
    public static Beat gripReleased(Subject s) {
        double runBoldAt = cut(GRIP_RUN_BOLD_LO, GRIP_RUN_BOLD_HI, s.seed(), SALT_GRIP_RUN_B, 0);
        double runDreadAt = cut(GRIP_RUN_DREAD_LO, GRIP_RUN_DREAD_HI, s.seed(), SALT_GRIP_RUN_D, 0);
        double runObeyAt = cut(GRIP_RUN_OBEY_LO, GRIP_RUN_OBEY_HI, s.seed(), SALT_GRIP_RUN_O, 0);
        // One that hates the hand is out of it as fast as the bold ones: what it thinks of its owner waits until it is safe.
        if (s.relation() == HumanRelation.OWNER_HOSTILE || s.boldness() >= runBoldAt || (s.dread() >= runDreadAt && s.obedience() < runObeyAt)) {
            return beat(Moment.GRIP_RELEASE, "run", YukkuriAction.STARTLE, "afraid", 24, true, false);
        }
        double tremDreadAt = cut(GRIP_TREMBLE_DREAD_LO, GRIP_TREMBLE_DREAD_HI, s.seed(), SALT_GRIP_TREM_D, 0);
        double tremBoldAt = cut(GRIP_TREMBLE_BOLD_LO, GRIP_TREMBLE_BOLD_HI, s.seed(), SALT_GRIP_TREM_B, 0);
        if (s.dread() >= tremDreadAt || s.boldness() < tremBoldAt) {
            return beat(Moment.GRIP_RELEASE, "tremble", YukkuriAction.COWER, "squeezed_sob", 38, false, false);
        }
        return beat(Moment.GRIP_RELEASE, "shaken", YukkuriAction.TREMBLE, "teary_pant", 32, false, false);
    }

    private static Beat abandoned(Subject s) {
        if (s.relation() == HumanRelation.OWNER_HOSTILE) {
            return beat(Moment.ABANDONED, "hostile", YukkuriAction.PROUD, "smug", 36, false, false);
        }
        double chaseAttAt = cut(ABANDON_CHASE_ATT_LO, ABANDON_CHASE_ATT_HI, s.seed(), SALT_AB_CHASE_A, 0);
        double chaseCloseAt = cut(ABANDON_CHASE_CLOSE_LO, ABANDON_CHASE_CLOSE_HI, s.seed(), SALT_AB_CHASE_C, 0);
        double chaseDreadAt = cut(ABANDON_CHASE_DREAD_LO, ABANDON_CHASE_DREAD_HI, s.seed(), SALT_AB_CHASE_D, 0);
        double chaseBoldAt = cut(ABANDON_CHASE_BOLD_LO, ABANDON_CHASE_BOLD_HI, s.seed(), SALT_AB_CHASE_B, 0);
        if (s.attachment() >= chaseAttAt && s.closeness() >= chaseCloseAt && s.dread() < chaseDreadAt
                && (s.boldness() >= chaseBoldAt || !s.adult())) {
            return beat(Moment.ABANDONED, "chase", YukkuriAction.RUN, "cry", 36, false, true);
        }
        double begDreadAt = cut(ABANDON_BEG_DREAD_LO, ABANDON_BEG_DREAD_HI, s.seed(), SALT_AB_BEG_D, 0);
        double begObeyAt = cut(ABANDON_BEG_OBEY_LO, ABANDON_BEG_OBEY_HI, s.seed(), SALT_AB_BEG_O, 0);
        double begAttAt = cut(ABANDON_BEG_ATT_LO, ABANDON_BEG_ATT_HI, s.seed(), SALT_AB_BEG_A, 0);
        if (s.dread() >= begDreadAt || (s.obedience() >= begObeyAt && s.attachment() >= begAttAt)) {
            return beat(Moment.ABANDONED, "beg", YukkuriAction.BEG, "teary", 40, false, false);
        }
        return beat(Moment.ABANDONED, "confused", YukkuriAction.LOOK_AROUND, "confused_small", 36, false, false);
    }

    private static Beat beat(Moment moment, String variant, YukkuriAction clip, String face,
                             int minTicks, boolean boltAway, boolean chaseOwner) {
        return new Beat(moment, variant, clip, face, Math.max(minTicks, clip.durationTicks()), boltAway, chaseOwner);
    }

    private static double cut(double lo, double hi, long seed, int salt, double shift) {
        double half = (hi - lo) * 0.5;
        double mix = 0.5 * domainOffset(seed, salt) + 0.5 * Math.clamp(shift, -1.0, 1.0);
        return Math.clamp(lo + half + half * mix, lo, hi);
    }

    private static double domainOffset(long seed, int salt) {
        long z = seed ^ (salt * 0x9E3779B97F4A7C15L);
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        z = z ^ (z >>> 31);
        double u = (z >>> 11) * (1.0 / (1L << 53));
        return u * 2.0 - 1.0;
    }
}
