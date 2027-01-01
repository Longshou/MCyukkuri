package io.github.longshou.mcyukkuri.mind;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class ExcitedLeakTest {
    private static ExcitedLeak.Inputs base(float urine, long sinceRelieved, float growth, float intensity, float suddenness) {
        return new ExcitedLeak.Inputs(urine, sinceRelieved, growth, intensity, suddenness,
                50, 50, 80f, false, false, false, false);
    }

    @Test void emptyOrFreshlyRelievedOrTrivialStimulusNeverLeaks() {
        assertEquals(0f, ExcitedLeak.chance(base(0f, Long.MAX_VALUE, 0f, 1f, 1f)));
        assertEquals(0f, ExcitedLeak.chance(base(90f, 0L, 0f, 1f, 1f)));
        assertEquals(0f, ExcitedLeak.chance(base(90f, ExcitedLeak.FRESH_RELIEF_TICKS - 1, 0f, 1f, 1f)));
        assertEquals(0f, ExcitedLeak.chance(base(90f, Long.MAX_VALUE, 0f, 0.05f, 0.5f)));
    }

    @Test void olderIsRarerAndAdultsLeakOnlyInExtremes() {
        float baby = ExcitedLeak.chance(base(65f, Long.MAX_VALUE, 0f, 0.7f, 0.85f));
        float juvenile = ExcitedLeak.chance(base(65f, Long.MAX_VALUE, 0.5f, 0.7f, 0.85f));
        float adult = ExcitedLeak.chance(base(65f, Long.MAX_VALUE, 1f, 0.7f, 0.85f));
        assertTrue(baby > juvenile && juvenile > adult && adult > 0f);
        assertTrue(ExcitedLeak.chance(base(65f, Long.MAX_VALUE, 1f, 0.4f, 0.7f)) < 0.04f,
                "calm adult facing mild scare should almost never leak");
        var extremeAdult = new ExcitedLeak.Inputs(95f, Long.MAX_VALUE, 1f, 0.95f, 0.95f,
                15, 15, 20f, false, true, true, false);
        assertTrue(ExcitedLeak.chance(extremeAdult) > 0.70f,
                "extreme adult (full, low ctrl/bold, tired, weak, squeezed) should often leak");
    }

    @Test void everyStateFactorMovesChanceContinuously() {
        var norm = base(65f, Long.MAX_VALUE, 0.2f, 0.7f, 0.8f);
        float cNorm = ExcitedLeak.chance(norm);
        assertTrue(ExcitedLeak.chance(new ExcitedLeak.Inputs(65f, Long.MAX_VALUE, 0.2f, 0.7f, 0.8f, 10, 50, 80f, false, false, false, false)) > cNorm);
        assertTrue(ExcitedLeak.chance(new ExcitedLeak.Inputs(65f, Long.MAX_VALUE, 0.2f, 0.7f, 0.8f, 50, 10, 80f, false, false, false, false)) > cNorm);
        assertTrue(ExcitedLeak.chance(new ExcitedLeak.Inputs(65f, Long.MAX_VALUE, 0.2f, 0.7f, 0.8f, 50, 50, 15f, false, false, false, false)) > cNorm);
        assertTrue(ExcitedLeak.chance(new ExcitedLeak.Inputs(65f, Long.MAX_VALUE, 0.2f, 0.7f, 0.8f, 50, 50, 80f, true, false, false, false)) > cNorm);
        assertTrue(ExcitedLeak.chance(new ExcitedLeak.Inputs(65f, Long.MAX_VALUE, 0.2f, 0.7f, 0.8f, 50, 50, 80f, false, true, false, false)) > cNorm);
        assertTrue(ExcitedLeak.chance(new ExcitedLeak.Inputs(65f, Long.MAX_VALUE, 0.2f, 0.7f, 0.8f, 50, 50, 80f, false, false, true, false)) > cNorm);
    }

    @Test void frightenedFamilyDoesNotAlwaysAllLeak() {
        // Baby with moderate bladder under predator scare stays well below 100%, so a brood does not all leak every time.
        float babyPred = ExcitedLeak.chance(base(40f, Long.MAX_VALUE, 0f, 0.95f, 0.90f));
        assertTrue(babyPred > 0.10f && babyPred < 0.65f, "babyPred=" + babyPred);
    }

    /** The chance a squeeze has reached: the body's age and temper, its bladder, and how hard, long and frightening the hand. */
    private static float squeeze(float growth, int selfControl, int boldness, float urine, float force, int ticks, float fear) {
        return ExcitedLeak.chance(new ExcitedLeak.Inputs(urine, Long.MAX_VALUE, growth,
                ExcitedLeak.squeezeIntensity(force, ticks, fear, ExcitedLeak.holdsOut(growth, selfControl, urine)), 1f, selfControl, boldness, 90f, false, false, true, false));
    }

    /** When (ticks) a body under a full squeeze first may give way, and when the squeeze has worn it out. */
    private static int first(float growth, int selfControl, float urine) {
        for (int t = 1; ; t++) if (squeeze(growth, selfControl, 50, urine, 1f, t, 0f) > 0) return t;
    }

    @Test void squeezingIsLikelierHarderLongerMoreFrightenedAndFuller() {
        float base = squeeze(.4f, 50, 50, 60f, .6f, 70, .2f);
        assertTrue(base > 0);
        assertTrue(squeeze(.4f, 50, 50, 60f, 1f, 70, .2f) > base);
        assertTrue(squeeze(.4f, 50, 50, 60f, .6f, 90, .2f) > base);
        assertTrue(squeeze(.4f, 50, 50, 60f, .6f, 70, .9f) > base);
        assertTrue(squeeze(.4f, 50, 50, 90f, .6f, 70, .2f) > base);
        assertEquals(0f, squeeze(.4f, 50, 50, 60f, 0f, 160, 1f), "no pressure, no leak");
        assertEquals(0f, squeeze(0f, 0, 0, 0f, 1f, 160, 1f), "an empty bladder never leaks");
        int worn = Math.round(1.5f * ExcitedLeak.holdsOut(.4f, 50, 60f)) + 1;
        assertEquals(squeeze(.4f, 50, 50, 60f, 1f, worn, .2f), squeeze(.4f, 50, 50, 60f, 1f, worn * 3, .2f), "time stops weighing once worn");
    }

    @Test void theSmallGiveWaySoonAndTheGrownHoldOutManySeconds() {
        for (float urine : new float[]{60, 80, 100}) for (int control : new int[]{10, 50, 90}) {
            int baby = first(0f, control, urine), young = first(.43f, control, urine), grown = first(1f, control, urine);
            assertTrue(baby < young && young < grown, baby + " " + young + " " + grown);
            assertTrue(baby <= 30, "a baby cannot hold it: " + baby);
            assertTrue(grown >= 2 * young && grown >= 60, "a grown one holds out clearly longer: " + grown + " against " + young);
        }
        assertEquals(0f, squeeze(1f, 50, 50, 100f, 1f, 80, 0f), "four seconds are nothing to a grown one");
        assertTrue(squeeze(.43f, 5, 10, 100f, 1f, 40, 0f) > .5f, "two seconds are much for a timid young one");
        assertTrue(squeeze(1f, 30, 30, 90f, 1f, 240, .6f) > .5f, "a timid grown one under a long hard squeeze");
    }

    @Test void strongSelfControlHoldsOut() {
        assertTrue(first(1f, 90, 90f) > first(1f, 10, 90f) + 40);
        float weak = squeeze(1f, 10, 50, 90f, 1f, 160, .3f), strong = squeeze(1f, 100, 50, 90f, 1f, 160, .3f);
        assertTrue(weak > 2 * strong, "weak=" + weak + " strong=" + strong);
    }

    @Test void aLeakHasNoFaceOfItsOwnAndIsGoneAfterwards() {
        var beat = new ExcitedLeak.Beat(10, 18, 58, 138, .5f, 20, false, false);
        for (long now = 0; now < 200; now++) assertEquals("", beat.tauntFace(now), "it happens to the body, whatever it feels");
        assertTrue(beat.occupies(137));
        assertFalse(beat.occupies(138));
        assertTrue(beat.cooling(1209));
        assertFalse(beat.cooling(1210));
        var taunt = new ExcitedLeak.Beat(10, 10, 10, 60, .4f, 15, false, true);
        assertEquals("smug", taunt.tauntFace(10));
        assertEquals("smug", taunt.tauntFace(59));
        assertEquals("", taunt.tauntFace(60));
        assertEquals(255, ExcitedLeak.opacity(600));
        assertEquals(255, ExcitedLeak.opacity(-60), "while it runs");
        assertEquals(153, ExcitedLeak.opacity(700));
        assertEquals(51, ExcitedLeak.opacity(799), "the last faint step");
        assertEquals(0, ExcitedLeak.opacity(800));
        assertEquals(ExcitedLeak.FADE_STEPS, java.util.stream.LongStream.range(600, 800).mapToInt(ExcitedLeak::opacity).distinct().count(), "it goes in steps");
    }

    @Test void selfAndBystanderReactionsAndTauntPee() {
        assertEquals(LeakReaction.SelfStyle.HAPPY_GIGGLE, LeakReaction.self(0f, 50, 50, 50, 50, true, false));
        assertEquals(LeakReaction.SelfStyle.TAUNT, LeakReaction.self(0.3f, 10, 20, 85, 10, false, true));
        assertEquals(LeakReaction.SelfStyle.CRY, LeakReaction.self(0f, 10, 60, 15, 50, false, false));
        assertEquals(LeakReaction.SelfStyle.ASHAMED, LeakReaction.self(1f, 80, 60, 40, 60, false, false));
        assertEquals(LeakReaction.SelfStyle.UNBOTHERED, LeakReaction.self(1f, 10, 20, 80, 20, false, false));

        assertEquals(LeakReaction.BystanderAction.CLEAN, LeakReaction.bystander(LeakReaction.BystanderRole.MOTHER, 80, 50, 60, 80, false, true));
        assertEquals(LeakReaction.BystanderAction.LAUGH, LeakReaction.bystander(LeakReaction.BystanderRole.SIBLING, 15, 85, 20, 30, false, true));
        assertEquals(LeakReaction.BystanderAction.SHRINK, LeakReaction.bystander(LeakReaction.BystanderRole.SIBLING, 75, 15, 70, 60, false, true));
        assertEquals(LeakReaction.BystanderAction.DISGUST, LeakReaction.bystander(LeakReaction.BystanderRole.STRANGER, 50, 50, 50, 50, false, true));
        assertEquals(LeakReaction.BystanderAction.ADMONISH, LeakReaction.bystander(LeakReaction.BystanderRole.MOTHER, 70, 50, 70, 60, true, false));

        assertEquals(0f, LeakReaction.tauntPeeChance(0.3f, 5f, 10, 10, 85, true));
        assertEquals(0f, LeakReaction.tauntPeeChance(0.3f, 60f, 80, 80, 30, false));
        assertEquals(0f, LeakReaction.tauntPeeChance(0.3f, 60f, 10, 10, 85, false),
                "non-scoundrel offspring must never taunt-pee");
        assertEquals(0f, LeakReaction.tauntPeeChance(1.0f, 60f, 10, 10, 85, true),
                "grown adults must never taunt-pee");
        assertTrue(LeakReaction.tauntPeeChance(0.3f, 60f, 10, 10, 85, true) > 0.2f);
    }

    @Test void moodActivationAndFlinchMatchOriginMain() {
        assertTrue(ExcitedLeak.startsMood("FRIGHTENED"));
        assertTrue(ExcitedLeak.startsMood("INSULTED"));
        assertTrue(ExcitedLeak.startsMood("PRAISED"));
        assertFalse(ExcitedLeak.startsMood("COLD"));
        assertFalse(ExcitedLeak.startsMood("FAMILY_DEATH"));
        assertTrue(ExcitedLeak.shouldFlinch(true, "TERROR"));
        assertFalse(ExcitedLeak.shouldFlinch(false, "TERROR"));
        assertFalse(ExcitedLeak.shouldFlinch(true, "PAIN"));
    }

    @Test void eventDeduperPicksStrongestAndHoldsDryAcrossTicks() {
        var deduper = new ExcitedLeak.EventDeduper();
        // Same tick: weaker call followed by stronger call collapses to the strongest shock, tracking both keys.
        assertTrue(deduper.offer("afraid", 0.45f, 0.70f, false, "scare", 600, 100));
        assertTrue(deduper.offer("handling", 0.80f, 0.90f, false, "squeezed", 120, 100));
        var picked = deduper.consumePending();
        assertNotNull(picked);
        assertEquals("squeezed", picked.label());
        assertEquals(0.80f, picked.intensity());
        deduper.recordHandled(picked, 100);
        // Dry answer holds for every contributing key until its hold window expires (monotonic game time).
        assertTrue(deduper.isHeld("handling", 219));
        assertFalse(deduper.isHeld("handling", 220));
        assertTrue(deduper.offer("handling", 0.72f, 0.90f, false, "sudden_lift", 120, 220));
        assertFalse(deduper.offer("afraid", 0.95f, 0.95f, false, "scare", 600, 300));
        assertTrue(deduper.isHeld("afraid", 699));
        assertFalse(deduper.isHeld("afraid", 700));
    }

    @Test void fromEventMapsChannelsWithoutHardWhitelist() {
        var terror = ExcitedLeak.fromEvent("TERROR", 3f, false, 0f);
        var pain = ExcitedLeak.fromEvent("PAIN", 6f, false, 0f);
        var joy = ExcitedLeak.fromEvent(null, 0f, true, 0.8f);
        assertNotNull(terror);
        assertNotNull(pain);
        assertNotNull(joy);
        assertTrue(pain.intensity() > terror.intensity());
        assertTrue(joy.joy());
        assertNull(ExcitedLeak.fromEvent(null, 0f, false, 0f));
    }
}
