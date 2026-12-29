package io.github.longshou.mcyukkuri.body;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.UUID;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

final class SqueezeMarksTest {
    private static WoundSurface reimu() { return WoundSurface.get("reimu"); }

    private static BodyWound.Site frontSite(WoundSurface mesh, float x, float y) {
        var hit = mesh.ray(new Vector3f(x, y, -12f), new Vector3f(0f, 0f, 1f), null, List.of());
        assertNotNull(hit, "expected front skin hit at (" + x + "," + y + ")");
        return new BodyWound.Site(hit.triangle(), hit.u(), hit.v());
    }

    @Test void gentleHoldCreatesNoMarksAndSoftnessOrdersByAge() {
        var mesh = reimu();
        var site = frontSite(mesh, 2.2f, 5.2f);
        var res = SqueezeMarks.press(mesh, List.of(), site, 0f, SqueezeMarks.softness(0.22, false), new UUID(0, 1), false);
        assertTrue(res.marks().isEmpty());
        assertFalse(res.triggeredBruise());

        float baby = SqueezeMarks.softness(0.22, false);
        float teen = SqueezeMarks.softness(0.55, false);
        float adult = SqueezeMarks.softness(1.00, false);
        float deibu = SqueezeMarks.softness(1.50, true);
        assertTrue(baby > teen && teen > adult && adult > deibu);

        int babyFade = SqueezeMarks.fadeDurationTicks(1f, baby);
        int adultFade = SqueezeMarks.fadeDurationTicks(1f, adult);
        assertTrue(babyFade > adultFade, "younger softer dough must keep squeeze marks longer");
        assertTrue(adultFade >= 1200 && babyFade <= 6000, "marks should fade over minutes: " + adultFade + " / " + babyFade);
    }

    @Test void fadeCurveStartsAtOneHalvesAtMidpointAndReachesZero() {
        var fresh = new SqueezeMarks.Mark(new UUID(0, 2), 0, 0.25f, 0.25f, 0.8f, 1000, 1000, 0.2f);
        assertEquals(1f, fresh.fade(), 1e-6f);
        assertEquals(0.8f, fresh.visibleAlpha(), 1e-6f);
        var half = fresh.decay(500);
        assertEquals(0.5f, half.fade(), 1e-6f);
        assertEquals(0.4f, half.visibleAlpha(), 1e-6f);
        var done = fresh.decay(1000);
        assertEquals(0f, done.fade(), 1e-6f);
        assertTrue(done.expired());
    }

    @Test void babiesBruiseSoonerAndRepeatedSqueezesAccumulate() {
        var mesh = reimu();
        var site = frontSite(mesh, 2.2f, 5.2f);
        int babyTick = ticksToBruise(mesh, site, SqueezeMarks.softness(0.22, false));
        int adultTick = ticksToBruise(mesh, site, SqueezeMarks.softness(1.00, false));
        assertTrue(babyTick > 0 && adultTick > babyTick,
                "baby must bruise sooner than adult: baby=" + babyTick + " adult=" + adultTick);

        // Repeated shorter squeezes separated by brief pauses accumulate strain onto the same site without a fixed squeeze count.
        List<SqueezeMarks.Mark> marks = List.of();
        boolean bruised = false;
        int rounds = 0;
        for (int round = 0; round < 6 && !bruised; round++) {
            rounds++;
            for (int t = 1; t <= 10; t++) {
                var r = SqueezeMarks.press(mesh, marks, site, SqueezeMarks.pressForce(t),
                        SqueezeMarks.softness(0.22, false), new UUID(0, 10 + round), false);
                marks = r.marks();
                if (r.triggeredBruise()) { bruised = true; break; }
            }
            if (!bruised) marks = marks.stream().map(m -> m.decay(20)).toList();
        }
        assertTrue(bruised && rounds >= 2, "repeated squeezes must accumulate strain to bruise in rounds=" + rounds);
    }

    private static int ticksToBruise(WoundSurface mesh, BodyWound.Site site, float softness) {
        List<SqueezeMarks.Mark> marks = List.of();
        for (int t = 1; t <= 200; t++) {
            var r = SqueezeMarks.press(mesh, marks, site, SqueezeMarks.pressForce(t), softness, new UUID(0, 99), false);
            marks = r.marks();
            if (r.triggeredBruise()) return t;
        }
        return -1;
    }

    @Test void dentWoundSuppressesOverlappingMarkWithoutHidingOppositeCheek() {
        var mesh = reimu();
        var rightCheek = frontSite(mesh, 2.5f, 4.8f);
        var leftCheek = frontSite(mesh, -2.5f, 4.8f);
        var rightMark = new SqueezeMarks.Mark(new UUID(0, 3), rightCheek.triangle(), rightCheek.u(), rightCheek.v(), 0.9f, 2000, 2000, 0.3f);
        var leftMark = new SqueezeMarks.Mark(new UUID(0, 4), leftCheek.triangle(), leftCheek.u(), leftCheek.v(), 0.9f, 2000, 2000, 0.3f);
        var bruise = new BodyWound(new UUID(0, 5), WoundKind.DENT, rightCheek.triangle(), rightCheek.u(), rightCheek.v(),
                1, 1f, 0f, 0f, 2, WoundShape.BLUNT);

        assertTrue(SqueezeMarks.coveredByDent(mesh, rightMark, List.of(bruise)));
        assertFalse(SqueezeMarks.coveredByDent(mesh, leftMark, List.of(bruise)));
        var visible = SqueezeMarks.visibleWithoutWounds(mesh, List.of(rightMark, leftMark), List.of(bruise));
        assertEquals(List.of(leftMark), visible);
    }

    @Test void visualChangedIgnoresTinyFadeWithinSameBucketAndDetectsRealChanges() {
        var a = new SqueezeMarks.Mark(new UUID(0, 7), 0, 0.2f, 0.2f, 0.8f, 1000, 1000, 0.2f);
        var sameBucket = a.decay(10);
        assertFalse(SqueezeMarks.visualChanged(List.of(a), List.of(sameBucket)));
        var lowerBucket = a.decay(400);
        assertTrue(SqueezeMarks.visualChanged(List.of(a), List.of(lowerBucket)));
        assertTrue(SqueezeMarks.visualChanged(List.of(a), List.of()));
    }
}
