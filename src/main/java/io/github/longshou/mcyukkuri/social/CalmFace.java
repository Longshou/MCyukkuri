package io.github.longshou.mcyukkuri.social;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure selector for calm background faces (no Minecraft types):
 * <ul>
 *   <li>Wanting company ({@code affectionNeed} past the body's attachment-shifted threshold) never cries (E1): a predator wears its
 *       own dry aloof/watchful look, a proud or detached one hides it, a warm one looks after others or sighs softly, a timid one peeks,
 *       and an ordinary one looks about and sighs — zero tears (young long-alone distress is handled separately by {@code MindLife}).</li>
 *   <li>Calm, healthy, hat-wearing moments vary across existing approved faces by character, age, and species (soft weights, never
 *       hard species walls), keeping two pole-consistent camps so idle expression shifts never cross {@code positive<->negative}.</li>
 * </ul>
 * Every returned face is an A-frame face selectable on all models with no tears, fangs-only mouths, or species/stage locks.
 */
public final class CalmFace {
    public enum Age { BABY, JUVENILE, ADULT, ELDER }

    public record Inputs(
            boolean predator,
            String species,
            Age age,
            Temperament temperament,
            int affectionNeed,
            float comfort,
            float unease,
            boolean hasLow,
            boolean hatless,
            boolean working,
            boolean fadingOrMissing,
            boolean inDanger,
            boolean cold,
            boolean wounded,
            long clock,
            int seed) {}

    record Entry(String face, int weight) {}

    private CalmFace() {}

    /** Attachment-shifted floor at which wanting company shows on a calm body: 60 (clinging) to 85 (detached). */
    public static int longingFloor(int attachment) {
        return 60 + (100 - Math.clamp(attachment, 0, 100)) / 4;
    }

    /** True when the body's calm longing for company crosses its attachment-shifted floor. */
    public static boolean wantingCompany(Inputs in) {
        return in.affectionNeed() >= longingFloor(in.temperament().attachment());
    }

    /** Deterministic calm-expression bucket length in ticks (9.0s to 15.35s, shifted per body so peers do not flip in lockstep). */
    public static int period(int seed) {
        return 180 + Integer.remainderUnsigned(seed, 128);
    }

    /** Chooses the calm background face for this body at {@code in.clock()}. */
    public static String choose(Inputs in) {
        if (in.working() || in.fadingOrMissing() || in.inDanger()) return "neutral";
        if (wantingCompany(in)) return pick(longingPalette(in), in.clock(), in.seed());
        return pick(calmPalette(in), in.clock(), in.seed());
    }

    /** Buffer below {@link #longingFloor(int)} where Camp B holds neutral/shy faces so rising affection never jumps joy->negative. */
    public static final int LONGING_BUFFER = 15;

    private static boolean coolOrDetached(Inputs in) {
        var t = in.temperament();
        return in.predator()
                || (t.friendliness() < 30 && t.attachment() < 35)
                || t.attachment() <= 40
                || t.cocky() >= 0.35
                || (t.boldness() >= 65 && t.friendliness() < 50 && t.selfControl() >= 50);
    }

    /** Package-visible for unit tests: the dry palette shown when wanting company (never contains any crying/teary face). */
    static List<Entry> longingPalette(Inputs in) {
        var t = in.temperament();
        var list = new ArrayList<Entry>(6);
        if (in.predator()) {
            add(list, "cold_look", t.attachment() <= 40 ? 4 : 2);
            add(list, "wary_squint", t.boldness() >= 50 ? 3 : 2);
            add(list, "listening", 2 + (t.intelligence() >= 60 ? 1 : 0));
            add(list, "curious", t.curious() >= 0.55 || in.age() == Age.BABY || in.age() == Age.JUVENILE ? 2 : 1);
            add(list, "speechless", t.attachment() <= 40 ? 2 : 0);
            add(list, "neutral", 1);
            return list;
        }
        if (coolOrDetached(in)) {
            add(list, "neutral", 3);
            add(list, "cold_look", t.attachment() <= 40 || t.cocky() >= 0.35 ? 3 : 2);
            add(list, "speechless", t.selfControl() >= 55 ? 2 : 1);
            add(list, "hmph", t.cocky() >= 0.35 || t.selfControl() < 50 ? 2 : 1);
            add(list, "thinking", t.selfControl() >= 65 ? 2 : 1);
            return list;
        }
        if (t.caring() >= 0.60 || t.attachment() >= 70) {
            add(list, "concerned", 3);
            add(list, "look_down", 2);
            add(list, "disappointed", 2);
            add(list, "listening", 2);
            add(list, "neutral", 1);
            return list;
        }
        if (t.timid() >= 0.65 || t.boldness() <= 30) {
            add(list, "shy_peek", 3);
            add(list, "look_down", 3);
            add(list, "confused_small", 2);
            add(list, "listening", 1);
            return list;
        }
        add(list, "curious", 2 + (t.curious() >= 0.55 ? 1 : 0));
        add(list, "listening", 2);
        add(list, "look_down", 3);
        add(list, "disappointed", 2);
        add(list, "neutral", 1);
        return list;
    }

    /**
     * Package-visible for unit tests: the calm resting palette split into pole-consistent camps:
     * Camp A (predator / cool-detached / proud) uses only {@code neutral} + dry {@code anger/fear} (never smiles, so longing never flips poles);
     * Camp B (ordinary / friendly / young) uses pure {@code neutral/shy} whenever wounded, cold, hatless, uneasy, low-spirit, or approaching longing,
     * and adds mild {@code joy (i=1)} only when healthy, unwounded, comfortable, hatted, and well below {@link #longingFloor(int)}.
     */
    static List<Entry> calmPalette(Inputs in) {
        var t = in.temperament();
        var list = new ArrayList<Entry>(10);
        boolean young = in.age() == Age.BABY || in.age() == Age.JUVENILE;
        boolean elder = in.age() == Age.ELDER;
        String sp = in.species() == null ? "" : in.species();

        // Camp A: predator or proud/cool-detached adults stay cool/watchful (never flip between positive joy and negative anger).
        if (in.predator()) {
            boolean playful = "flandre".equals(sp) || young;
            add(list, "wary_squint", t.boldness() >= 55 ? 3 : 2);
            add(list, "cold_look", t.attachment() <= 45 ? 3 : 1);
            add(list, "listening", 2 + (t.intelligence() >= 60 ? 1 : 0));
            add(list, "curious", (playful || t.curious() >= 0.55) ? 3 : 1);
            add(list, "thinking", t.intelligence() >= 55 ? 2 : 1);
            add(list, "speechless", t.attachment() <= 35 && !playful ? 2 : 1);
            add(list, "neutral", 2);
            return list;
        }
        if (coolOrDetached(in)) {
            add(list, "neutral", 2);
            add(list, "cold_look", 3);
            add(list, "speechless", 2);
            add(list, "hmph", t.selfControl() < 50 ? 2 : 0);
            add(list, "thinking", t.intelligence() >= 55 ? 2 : 1);
            add(list, "listening", 1);
            return list;
        }

        // Wounded, cold, uneasy, low-spirit, hatless, or entering the longing buffer: pure neutral/shy (no joy->negative pole swings).
        boolean nearLonging = in.affectionNeed() >= longingFloor(t.attachment()) - LONGING_BUFFER;
        if (in.wounded() || in.cold() || in.hatless() || in.unease() >= 35 || in.comfort() < -0.05f || in.hasLow() || nearLonging) {
            add(list, "neutral", 2);
            add(list, "thinking", 1 + (t.clever() >= 0.55 ? 2 : 0));
            add(list, "listening", 2);
            add(list, "curious", young ? 2 : 1);
            add(list, "shy_peek", t.timid() >= 0.5 ? 2 : 1);
            return list;
        }

        // Camp B: calm, healthy, hatted ordinary body — neutral + shy + mild joy (i <= 1), zero negative-pole crossings.
        add(list, "neutral", 2);
        add(list, "curious", 1 + (t.curious() >= 0.55 ? 2 : 0) + (young ? 2 : 0) + (sp.equals("chen") || sp.equals("marisa") ? 1 : 0));
        add(list, "listening", 1 + (t.patient() >= 0.55 ? 2 : 0) + (sp.equals("myon") || sp.equals("patchouli") ? 2 : 0) + (elder ? 1 : 0));
        add(list, "thinking", 1 + (t.clever() >= 0.55 ? 2 : 0) + (sp.equals("patchouli") || sp.equals("alice") ? 2 : 0) + (in.age() == Age.ADULT ? 1 : 0));
        add(list, "shy_peek", (t.timid() >= 0.55 ? 3 : 0) + (young ? 2 : 0) + (sp.equals("chen") ? 1 : 0));
        add(list, "quiet_content", 1 + (t.friendliness() >= 50 ? 2 : 0) + (in.comfort() > 0f ? 1 : 0) + (sp.equals("reimu") ? 1 : 0) + (elder ? 2 : 0));
        add(list, "closed_smile", 1 + (t.friendliness() >= 55 ? 2 : 0) + (t.caring() >= 0.55 ? 1 : 0) + (sp.equals("reimu") || sp.equals("alice") ? 1 : 0));
        add(list, "satisfied", (in.comfort() >= 0.08f ? 2 : 1) + (elder ? 1 : 0) + (sp.equals("reimu") ? 1 : 0));
        add(list, "relieved", t.patient() >= 0.60 ? 2 : 1);
        add(list, "fond_look", (t.attachment() >= 60 && t.caring() >= 0.55 ? 2 : 0) + (elder ? 1 : 0));
        return list;
    }

    private static void add(List<Entry> list, String face, int weight) {
        if (weight > 0) list.add(new Entry(face, weight));
    }

    private static String pick(List<Entry> palette, long clock, int seed) {
        int total = 0;
        for (var e : palette) total += e.weight();
        if (total <= 0) return "neutral";
        int span = period(seed);
        long phase = Integer.remainderUnsigned(seed * 31, span);
        long bucket = Math.floorDiv(clock + phase, span);
        long mix = bucket * 0x9E3779B97F4A7C15L ^ (seed * 0xBF58476D1CE4E5B9L);
        mix = (mix ^ (mix >>> 30)) * 0xBF58476D1CE4E5B9L;
        mix = (mix ^ (mix >>> 27)) * 0x94D049BB133111EBL;
        mix = mix ^ (mix >>> 31);
        int slot = (int) Long.remainderUnsigned(mix, total);
        for (var e : palette) {
            slot -= e.weight();
            if (slot < 0) return e.face();
        }
        return palette.getFirst().face();
    }
}
