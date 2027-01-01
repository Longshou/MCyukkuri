package io.github.longshou.mcyukkuri.pet.social;

import io.github.longshou.mcyukkuri.social.Temperament;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.social.BondLevels;
import java.util.ArrayList;
import java.util.List;

/** Pure decision: given plain numbers about the observer, the subject, what the observer remembers and the surroundings, which arc (if any) does
 *  one sighting turn into. No Minecraft types, so every branch can be checked without a world. Most sightings are silent records. */
public final class BadgeArcPolicy {
    public enum Arc {
        GLANCE("glance", 1), ENVY("envy", 1), BOAST("boast", 1), BEG_BITE("beg_bite", 2), PROVOKE("provoke", 2), PLEA("plea", 2),
        PITY("pity", 1), ELDER_WARN("elder_warn", 1), HOME_CLAIM("home_claim", 2), SNATCH("snatch", 2);
        public final String id;
        /** Budget tokens: 1 = one-liner scene, 2 = multi-beat arc. */
        public final int cost;
        Arc(String id, int cost) { this.id = id; this.cost = cost; }
        public static Arc byId(String id) { for (var a : values()) if (a.id.equals(id)) return a; return null; }
        public boolean optionalPerformance() {
            return switch (this) {
                case GLANCE, ENVY, BOAST, PLEA, PITY, ELDER_WARN -> true;
                case BEG_BITE, PROVOKE, HOME_CLAIM, SNATCH -> false;
            };
        }
    }

    /** Needs are 0..100; grade runs from 0 (none) to 4 (platinum). */
    public record Observer(boolean pet, boolean child, boolean elder, boolean childNear, Temperament temperament,
                           int nutrition, int ownGrade, int sizePercent) {}
    public record Subject(int grade, boolean pet, boolean eating, boolean ownerNear, boolean trustedPlayerNear, boolean homeNear, boolean aloneFromOwner,
                          boolean hasAccessory, int sizePercent) {}
    /** What the observer remembers (ledger) plus the directed affinity. {@code cooling}: an arc with this subject played within the last game day. */
    public record Relation(int affinity, double wariness, double confidence, double insistence,
                           boolean related, boolean first, boolean changed, boolean lapsed, boolean cooling, int flags, int seenCount) {}
    public record Context(boolean playerNear, boolean waryRumour, boolean kindRumour, boolean snatchEnabled, boolean homeClaimEnabled) {}
    public record Candidate(Arc arc, String variant, double probability) {}
    public record Choice(Arc arc, String variant) {
        public static final Choice SILENT = new Choice(null, "");
        public boolean silent() { return arc == null; }
    }

    private static final double CAP = .9;

    private BadgeArcPolicy() {}

    private static double clamp01(double v) { return Math.max(0, Math.min(1, v)); }

    public static double begBiteChance(Observer o, Subject s, Relation r, boolean sweet) {
        if (r.cooling() || !s.eating() || !begs(o.nutrition(), sweet)) return 0;
        return clamp01(.75 + (50 - o.nutrition()) / 35.0
                + r.affinity() / 100.0 - .6 * r.wariness() - .15 * r.confidence());
    }

    /** Plain food is asked for in hunger, a sweet by anybody with room for one. */
    public static boolean begs(float nutrition, boolean sweet) { return nutrition >= 12 && nutrition < (sweet ? 95 : 50); }

    /** What good table manners add to a pet's readiness to share its bite, by its grade in them. */
    public static final int SHARE_PER_GRADE = 10;

    enum BegAnswer { SHARE, REFUSE, HELP }
    enum BegRefusal { LEAVE, PESTER, SNATCH }

    static BegAnswer begAnswer(float nutrition, int share, double wariness, Temperament temperament, boolean kin, boolean human) {
        if (wariness >= .5 || temperament.is(Gate.SHY_REFUSAL) && !kin) return human ? BegAnswer.HELP : BegAnswer.REFUSE;
        return nutrition >= 40 && share >= 50 ? BegAnswer.SHARE : BegAnswer.REFUSE;
    }

    static BegRefusal begRefusal(float nutrition, double wariness, double confidence, double insistence, int fearBand,
                                 boolean impulsive, int harshness, boolean ableToSnatch) {
        if (wariness >= .5 || confidence < .25 || fearBand > 0) return BegRefusal.LEAVE;
        return ableToSnatch && confidence >= .4 && impulsive && (nutrition < 30 || insistence >= .35 && harshness >= 20)
                ? BegRefusal.SNATCH : BegRefusal.PESTER;
    }

    /** Every arc the situation allows with its own probability (unscaled). Empty means a silent record. */
    public static List<Candidate> candidates(Observer o, Subject s, Relation r, Context c) {
        List<Candidate> out = new ArrayList<>();
        var t = o.temperament();
        if (r.lapsed()) {
            // The badge the observer remembers is gone (accessory lost, registry void or lapsed).
            if (t.is(Gate.SELFISH)) out.add(new Candidate(Arc.PITY, "scorn", .45));
            else out.add(new Candidate(Arc.PITY, "pity", t.is(Gate.KINDLY) ? .6 : .15));
            return out;
        }
        if (r.cooling()) return out;
        double nov = r.first() ? 1 : r.changed() ? .8 : .4;
        boolean novel = r.first() || r.changed() || r.seenCount() == 1;
        boolean hungry = o.nutrition() < 50;
        if (s.grade() > 0 && s.pet() && s.ownerNear() && o.elder() && o.childNear() && !o.pet() && novel)
            out.add(new Candidate(Arc.ELDER_WARN, c.kindRumour() && !c.waryRumour() ? "kind" : "warn", clamp01(.35 * (c.waryRumour() ? 1.5 : 1))));
        if (c.snatchEnabled() && !o.pet() && s.hasAccessory() && s.aloneFromOwner() && s.grade() > 0 && t.is(Gate.SELFISH)
                && r.seenCount() >= 2 && (r.flags() & (BadgeLedger.ENVIED | BadgeLedger.MOCKED)) != 0 && !r.related())
            out.add(new Candidate(Arc.SNATCH, "", .12));
        if (c.homeClaimEnabled() && !o.pet() && s.pet() && s.homeNear() && t.is(Gate.HARSH)
                && o.nutrition() < 60 && !r.related())
            out.add(new Candidate(Arc.HOME_CLAIM, "", .2));
        if (!o.pet() && s.grade() > 0) {
            if (s.trustedPlayerNear()) out.add(new Candidate(Arc.PLEA, "", clamp01(.4 * (c.waryRumour() ? .3 : c.kindRumour() ? 1.3 : 1))));
            else if (c.playerNear() && (r.flags() & (BadgeLedger.ADMIRED | BadgeLedger.FED_BY)) != 0 && t.is(Gate.ATTACHED))
                out.add(new Candidate(Arc.PLEA, "", .12 * (c.waryRumour() ? .3 : 1)));
        }
        if (!o.pet() && r.affinity() < BondLevels.AFFINITY_NEUTRAL && s.grade() > 0 && !r.related()
                && o.nutrition() >= 30 && o.sizePercent() * 10 >= s.sizePercent() * 9)
            out.add(new Candidate(Arc.PROVOKE, "", .45 * r.insistence()));
        if (!o.pet() && s.grade() > 0 && novel && !t.is(Gate.SELFISH))
            out.add(new Candidate(Arc.GLANCE, "", clamp01(nov * (.1 + .002 * t.intelligence() + .001 * (100 - t.boldness())
                    + (o.child() ? .12 : 0) + .05 * Math.max(0, s.grade() - o.ownGrade() - 1)))));
        boolean above = o.pet() ? s.grade() > o.ownGrade() : s.grade() > 0;
        // A first silent roll did not spend this opportunity. Continued sight can still matter, with the lower familiarity weight.
        if (above) {
            double p = .03 + .008 * (60 - t.friendliness()) + .12 * Math.max(0, s.grade() - o.ownGrade() - 1)
                    + (hungry ? .1 : 0) + .12 * r.confidence() - .18 * r.wariness() - r.affinity() / 300.0;
            if (p > .01) out.add(new Candidate(Arc.ENVY, "", clamp01(nov * p * (1 - t.attachment() / 200.0))));
        }
        if (o.pet() && o.ownGrade() > s.grade() && novel) {
            double show = r.confidence() * (1 - r.wariness());
            out.add(new Candidate(Arc.BOAST, "", nov * (.08 + .20 * show)));
        }
        return out;
    }

    /** One roll in [0,1) decides everything: the candidates share a cumulative scale (rescaled down if their sum exceeds .9). */
    public static Choice choose(Observer o, Subject s, Relation r, Context c, double roll) {
        var list = candidates(o, s, r, c);
        if (list.isEmpty()) return Choice.SILENT;
        double sum = 0; for (var cand : list) sum += cand.probability();
        double scale = sum > CAP ? CAP / sum : 1, at = 0;
        for (var cand : list) {
            at += cand.probability() * scale;
            if (roll < at) return new Choice(cand.arc(), cand.variant());
        }
        return Choice.SILENT;
    }
}
