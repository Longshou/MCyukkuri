package io.github.longshou.mcyukkuri.pet;

import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import java.util.Locale;

/**
 * Sequential wet-cloth wipe progression (F16 chain 9): a shy or wary yukkuri flinches from the cold cloth on its first
 * wipe(s), relaxes into squinted comfort as gentle wiping continues, and cheers with an accessory sway once clean.
 * Pure decision over existing stats and wipe progress (no parallel mood counter; dirt/hygiene remain the real state).
 */
public final class WashProgression {
    /** Consecutive wipes within this window (ticks) continue the same wash session. */
    public static final int SESSION_WINDOW = 240;
    /** Hygiene restored by each wipe (4 wipes clean a filthy body from 0 to 100 while stepping grime 3 -> 0). */
    public static final float HYGIENE_PER_WIPE = 25f;

    public static final double FLINCH_ONE_LO = 0.22, FLINCH_ONE_HI = 0.30;
    public static final double FLINCH_TWO_LO = 0.44, FLINCH_TWO_HI = 0.50;
    public static final double BIG_CHEER_COCKY_LO = 0.28, BIG_CHEER_COCKY_HI = 0.40;
    public static final double BIG_CHEER_BOLD_LO = 50.0, BIG_CHEER_BOLD_HI = 64.0;
    public static final double BIG_CHEER_ATT_LO = 45.0, BIG_CHEER_ATT_HI = 58.0;

    private static final int SALT_FLINCH_ONE = 901;
    private static final int SALT_FLINCH_TWO = 902;
    private static final int SALT_CHEER_COCKY = 903;
    private static final int SALT_CHEER_BOLD = 904;
    private static final int SALT_CHEER_ATT = 905;

    public enum Stage {
        FLINCH, EASE, FRESH_CHEER;

        public String id() { return name().toLowerCase(Locale.ROOT); }
    }

    /** Existing individual numbers read at the moment of a wipe (traits 0-100, dread/wariness/cocky 0-1). */
    public record Subject(
            double dread,
            double wariness,
            int boldness,
            int attachment,
            int friendliness,
            double cocky,
            boolean beautyAccessory,
            boolean hasAccessory,
            long seed) {}

    public record Beat(
            Stage stage,
            YukkuriAction clip,
            String face,
            String line,
            int clipTicks,
            boolean accessorySway,
            boolean bigCheer,
            int flinchCap) {}

    private WashProgression() {}

    /** Cold-cloth tension score in [0, 1] from shyness, dread/wariness and low attachment. */
    public static double tension(Subject s) {
        double shy = 1.0 - Math.clamp(s.boldness(), 0, 100) / 100.0;
        double fear = Math.clamp(Math.max(s.dread(), s.wariness()), 0.0, 1.0);
        double detached = 1.0 - Math.clamp(s.attachment(), 0, 100) / 100.0;
        return 0.45 * shy + 0.35 * fear + 0.20 * detached;
    }

    /** How many initial wipes this individual flinches on before easing (0 for bold trusting, 1 for ordinary, 2 for timid/fearful). */
    public static int flinchWipes(Subject s) {
        double score = tension(s);
        double low = cutoff(FLINCH_ONE_LO, FLINCH_ONE_HI, s.seed(), SALT_FLINCH_ONE, (50 - s.friendliness()) / 100.0);
        if (score < low) return 0;
        double high = cutoff(FLINCH_TWO_LO, FLINCH_TWO_HI, s.seed(), SALT_FLINCH_TWO, (50 - s.attachment()) / 100.0);
        return score < high ? 1 : 2;
    }

    /** Chooses the wipe beat for a 1-based {@code streak} and whether this wipe finished cleaning the body. */
    public static Beat decide(Subject s, int streak, boolean cleanNow) {
        int flinches = flinchWipes(s);
        if (cleanNow) {
            boolean vain = s.beautyAccessory()
                    || s.cocky() >= cutoff(BIG_CHEER_COCKY_LO, BIG_CHEER_COCKY_HI, s.seed(), SALT_CHEER_COCKY, 0);
            boolean lively = s.boldness() >= cutoff(BIG_CHEER_BOLD_LO, BIG_CHEER_BOLD_HI, s.seed(), SALT_CHEER_BOLD, 0)
                    && s.attachment() >= cutoff(BIG_CHEER_ATT_LO, BIG_CHEER_ATT_HI, s.seed(), SALT_CHEER_ATT, 0);
            boolean bigCheer = (vain || lively) && s.dread() < 0.35;
            boolean sway = s.hasAccessory();
            YukkuriAction clip = bigCheer ? YukkuriAction.JOY_JUMP : sway ? YukkuriAction.SWAY : YukkuriAction.SHAKE;
            String face = bigCheer && s.beautyAccessory() ? "sparkle" : bigCheer ? "happy" : "closed_smile";
            return new Beat(Stage.FRESH_CHEER, clip, face, "washed", Math.max(24, clip.durationTicks()), sway, bigCheer, flinches);
        }
        if (streak <= flinches) {
            YukkuriAction clip = streak <= 1 ? YukkuriAction.STARTLE : YukkuriAction.COWER;
            String face = s.dread() >= 0.35 || s.boldness() < 35 ? "impact_teary" : "surprise";
            return new Beat(Stage.FLINCH, clip, face, "wash_cold", Math.max(16, clip.durationTicks()), false, false, flinches);
        }
        return new Beat(Stage.EASE, YukkuriAction.SWAY, "closed_smile", "wash_ease", Math.max(20, YukkuriAction.SWAY.durationTicks()), false, false, flinches);
    }

    /** The face of one that has the cloth on it once the first cold touch is over: at ease, or bearing it near tears or with its mouth shut tight. */
    public static String underCloth(Subject s, Stage stage) {
        if (stage != Stage.FLINCH) return "closed_smile";
        return s.dread() >= 0.35 || s.boldness() < 35 ? "teary_frown" : "pursed";
    }

    private static double cutoff(double lo, double hi, long seed, int salt, double shift) {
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
