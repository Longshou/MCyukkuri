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
                1, 1f, 0, 0L, 2, WoundShape.BLUNT);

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

    @Test void keptDeformationFollowsWoundStateContinuouslyAndSlowsMobility() {
        // No DENT/BLUNT wound => zero kept deformation (shape and wound never disagree).
        assertEquals(0f, SqueezeMarks.maxKeptForWounds(List.of()), 1e-6f);
        assertEquals(0f, SqueezeMarks.recoverKept(0.4f, 0f, 20, 1f, 0), 1e-6f);

        var id = new UUID(0, 20);
        var sev1 = new BodyWound(id, WoundKind.DENT, 0, 0.2f, 0.2f, 1, 1f, 0, 0, 1, WoundShape.BLUNT, 1f);
        var sev2 = new BodyWound(id, WoundKind.DENT, 0, 0.2f, 0.2f, 2, 1f, 0, 0, 2, WoundShape.BLUNT, 3f);
        var sev3 = new BodyWound(id, WoundKind.DENT, 0, 0.2f, 0.2f, 3, 1f, 0, 0, 3, WoundShape.BLUNT, 6f);
        float c1 = SqueezeMarks.maxKeptForWounds(List.of(sev1));
        float c2 = SqueezeMarks.maxKeptForWounds(List.of(sev2));
        float c3 = SqueezeMarks.maxKeptForWounds(List.of(sev3));
        assertTrue(c1 > 0f && c1 < c2 && c2 < c3 && c3 <= SqueezeMarks.MAX_KEPT,
                "kept cap must increase continuously with wound weight: " + c1 + " < " + c2 + " < " + c3);
        // After a ~3.5 s full squeeze on a baby (2 bruise sites -> >=2.0 pts, or merged >=1.5 pts), kept waist must exceed 1/3 of full pinch.
        var baby2 = new BodyWound(new UUID(0, 21), WoundKind.DENT, 0, 0.2f, 0.2f, 1, 1f, 0, 0, 1, WoundShape.BLUNT, 1f);
        assertTrue(SqueezeMarks.maxKeptForWounds(List.of(sev1, baby2)) >= 0.40f,
                "2-site baby bruise must allow clearly visible waist (>= 0.40)");
        float babyHeld = 0f;
        float babySoft = SqueezeMarks.softness(0.26, false);
        for (int t = 1; t <= 70; t++) babyHeld = Math.min(SqueezeMarks.MAX_KEPT, babyHeld + SqueezeMarks.keptGainPerTick(SqueezeMarks.pressForce(t), babySoft));
        float babyAfter35s = Math.min(babyHeld, SqueezeMarks.maxKeptForWounds(List.of(sev1, baby2)));
        assertTrue(babyAfter35s >= 1f / 3f, "baby kept deformation after 3.5 s full hold must be >= 1/3 pinch: " + babyAfter35s);

        // Babies give way faster than adults.
        assertTrue(SqueezeMarks.keptGainPerTick(1f, SqueezeMarks.softness(0.22, false))
                > SqueezeMarks.keptGainPerTick(1f, SqueezeMarks.softness(1.00, false)));

        // Rest/care speeds up recovery; grade 3 stays visibly bent until treated while grade 2 heals back toward 0.
        float normal = SqueezeMarks.recoverKept(c2, c2, 200, 1f, 2);
        float rested = SqueezeMarks.recoverKept(c2, c2, 200, 3f, 2);
        assertTrue(rested < normal && normal < c2);
        float sev3Long = SqueezeMarks.recoverKept(c3, c3, 20000, 3f, 3);
        assertEquals(c3 * 0.55f, sev3Long, 1e-4f);

        // Mobility drops continuously with kept deformation.
        assertEquals(1f, SqueezeMarks.mobilityFactor(0f, 0f), 1e-6f);
        assertTrue(SqueezeMarks.mobilityFactor(0.25f, 0f) < 1f);
        assertEquals(0.55f, SqueezeMarks.mobilityFactor(SqueezeMarks.MAX_KEPT, 0f), 1e-5f);

        // Dual-axis stacking stays strictly positive and bounded.
        var both = new io.github.longshou.mcyukkuri.pose.SqueezeDeform.State(
                io.github.longshou.mcyukkuri.pose.SqueezeDeform.Mode.GRIP, 1.08f, 0.55f, 0.55f);
        assertTrue(both.scaleX() > 0.5f && both.scaleY() > 0.5f && both.scaleZ() > 0.5f);
    }

    @Test void crackDirectionFollowsDeformationAndTearsProgressMonotonically() {
        var mesh = reimu();
        var frame = SqueezeMarks.frameFor(mesh);
        var cheek = new Vector3f(4.8f, 4.4f, -4.83f);
        var frontNormal = new Vector3f(0f, 0f, -1f);
        var clampState = new io.github.longshou.mcyukkuri.pose.SqueezeDeform.State(
                io.github.longshou.mcyukkuri.pose.SqueezeDeform.Mode.CLAMP, 1.0f, 0f, 0f);
        var gripState = new io.github.longshou.mcyukkuri.pose.SqueezeDeform.State(
                io.github.longshou.mcyukkuri.pose.SqueezeDeform.Mode.GRIP, 1.0f, 0f, 0f);

        // CLAMP side press stretches vertically -> crack slit runs predominantly vertically (|y| > |x|).
        var clampStretch = io.github.longshou.mcyukkuri.pose.SqueezeDeform.principalStretch(clampState, frame, cheek, frontNormal);
        assertTrue(clampStretch.maxStretch() > 1.2f && clampStretch.minStretch() < 0.7f);
        assertTrue(Math.abs(clampStretch.maxDir().y) > Math.abs(clampStretch.maxDir().x) * 3f,
                "CLAMP crack must run vertically from Jacobian: " + clampStretch.maxDir());

        // GRIP top/bottom press stretches horizontally (compresses vertically at the pinched center; bulges laterally at cheeks).
        var frontCenter = new Vector3f(0f, 4.4f, -5.8f);
        var gripStretch = io.github.longshou.mcyukkuri.pose.SqueezeDeform.principalStretch(gripState, frame, frontCenter, frontNormal);
        assertTrue(gripStretch.maxStretch() > 1.2f && gripStretch.minStretch() < 0.7f,
                "GRIP center stretch unexpected: max=" + gripStretch.maxStretch() + " min=" + gripStretch.minStretch());
        assertTrue(Math.abs(gripStretch.maxDir().x) > Math.abs(gripStretch.maxDir().y) * 3f,
                "GRIP crack must follow horizontal elongation from Jacobian: " + gripStretch.maxDir());
        var gripCheek = io.github.longshou.mcyukkuri.pose.SqueezeDeform.principalStretch(gripState, frame, cheek, frontNormal);
        assertTrue(gripCheek.maxStretch() > 1.2f && Math.abs(gripCheek.maxDir().x) > Math.abs(gripCheek.maxDir().y) * 3f,
                "GRIP cheek stretch must still run horizontally: " + gripCheek);

        // Tear sites sit on visible bare front skin outside the eyes/mouth and split along the stretch: down between two hands, across under one.
        var clampSites = SqueezeMarks.pickTearSites(mesh, clampState, frame, false, SqueezeMarks.MAX_SQUEEZE_TEARS);
        assertFalse(clampSites.isEmpty());
        for (var s : clampSites) {
            var p = mesh.anchor(s.site().triangle(), s.site().u(), s.site().v());
            assertTrue(Math.abs(p.x) >= 0.34f * frame.halfWidth(), "tear site must stay off center face: " + p);
            var n = mesh.normal(s.site().triangle());
            var baseU = WoundSurface.tangent(n);
            var baseV = new Vector3f(n).cross(baseU);
            var slit = new Vector3f(baseU).mul((float) Math.cos(s.crackAngle())).fma((float) Math.sin(s.crackAngle()), baseV);
            assertTrue(Math.abs(slit.y) > Math.abs(slit.x) * 2f, "selected CLAMP tear must align vertically: " + slit);
        }
        var gripSites = SqueezeMarks.pickTearSites(mesh, gripState, frame, false, SqueezeMarks.MAX_SQUEEZE_TEARS);
        assertFalse(gripSites.isEmpty());
        for (var s : gripSites) {
            var n = mesh.normal(s.site().triangle());
            var baseU = WoundSurface.tangent(n);
            var baseV = new Vector3f(n).cross(baseU);
            var slit = new Vector3f(baseU).mul((float) Math.cos(s.crackAngle())).fma((float) Math.sin(s.crackAngle()), baseV);
            assertTrue(Math.abs(slit.x) > Math.abs(slit.y) * 2f, "selected GRIP tear must run across: " + slit);
        }
        for (boolean burst : new boolean[]{false, true}) for (var s : SqueezeMarks.pickTearSites(mesh, gripState, frame, burst, 3)) {
            var wound = new BodyWound(new UUID(0, 5), WoundKind.TEAR, s.site().triangle(), s.site().u(), s.site().v(), 2, 1f, 0, 0, 2, WoundShape.CUT, 1f, s.crackAngle());
            assertTrue(Math.abs(SkinInk.crack(mesh, wound).plane().v.y) < .5f, "the drawn split runs across");
            // Squeezed later from the sides it widens along the split it has.
            var full = new java.util.ArrayList<BodyWound>();
            for (int i = 0; i < SqueezeMarks.MAX_SQUEEZE_TEARS; i++) full.add(wound);
            assertEquals(s.crackAngle(), SqueezeMarks.nextTearTarget(mesh, clampState, frame, full).crackAngle());
        }

        assertTrue(SqueezeMarks.tearStrainPerTick(1f, 1.0f) > SqueezeMarks.tearStrainPerTick(0.5f, 1.0f));
        assertTrue(SqueezeMarks.tearStrainPerTick(1f, SqueezeMarks.softness(0.22, false))
                > SqueezeMarks.tearStrainPerTick(1f, SqueezeMarks.softness(1.0, false)));

        // First target opens a thin grade-1 crack; once max sites exist, next target deepens the least severe crack.
        var first = SqueezeMarks.nextTearTarget(mesh, clampState, frame, List.of());
        assertNotNull(first);
        var w1 = new BodyWound(new UUID(0, 31), WoundKind.TEAR, first.site().triangle(), first.site().u(), first.site().v(),
                1, 1f, 0, 0, 1, WoundShape.CUT, 1f, first.crackAngle());
        assertTrue(w1.squeezeCrack());
        assertFalse(BodySigns.open(w1));
        assertTrue(BodySigns.open(w1.withSeverity(2)));
        assertTrue(Float.isFinite(w1.withSeverity(2).crackAngle()));
    }

    @Test void squeezeVomitScalesByForceFullnessTraitSoftnessAndConservesFillingLoss() {
        float softBaby = SqueezeMarks.softness(0.25, false);
        float firmAdult = SqueezeMarks.softness(1.0, false);

        // Zero below gentle squeeze threshold.
        assertEquals(0f, SqueezeMarks.vomitBuildupPerTick(0.2f, 1f, 0f, softBaby), 1e-6f);
        // Strictly monotone in force, fullness, SpeciesTraits.vomit, and softness.
        assertTrue(SqueezeMarks.vomitBuildupPerTick(1.0f, 1f, 0f, firmAdult)
                > SqueezeMarks.vomitBuildupPerTick(0.5f, 1f, 0f, firmAdult));
        assertTrue(SqueezeMarks.vomitBuildupPerTick(1.0f, 1f, 0f, firmAdult)
                > SqueezeMarks.vomitBuildupPerTick(1.0f, 0.3f, 0f, firmAdult));
        assertTrue(SqueezeMarks.vomitBuildupPerTick(1.0f, 1f, 1f, firmAdult)
                > SqueezeMarks.vomitBuildupPerTick(1.0f, 1f, 0f, firmAdult));
        assertTrue(SqueezeMarks.vomitBuildupPerTick(1.0f, 1f, 0f, softBaby)
                > SqueezeMarks.vomitBuildupPerTick(1.0f, 1f, 0f, firmAdult));

        // Cheek swell telegraphs hold-back smoothly before gush.
        assertEquals(0f, SqueezeMarks.cheekFillFor(0.1f), 1e-6f);
        assertTrue(SqueezeMarks.cheekFillFor(0.6f) > 0.3f && SqueezeMarks.cheekFillFor(0.6f) < 0.7f);
        assertEquals(1f, SqueezeMarks.cheekFillFor(1.0f), 1e-6f);

        // Emitted filling units never exceed remaining health, and baby reaches danger sooner than adult.
        float babyStart = 3.0f, babyMax = 3.0f, adultStart = 10.0f, adultMax = 10.0f;
        float babyLoss = SqueezeMarks.vomitLossUnits(babyMax, babyStart / babyMax, 1f, 0f);
        float adultLoss = SqueezeMarks.vomitLossUnits(adultMax, adultStart / adultMax, 1f, 0f);
        assertTrue(babyLoss > 0f && babyLoss <= babyStart);
        assertTrue((babyLoss / babyMax) > (adultLoss / adultMax),
                "baby must lose larger share of filling per gush and reach danger sooner: baby="
                        + (babyLoss / babyMax) + " adult=" + (adultLoss / adultMax));
        float lowCap = SqueezeMarks.vomitLossUnits(babyMax, 0.05f, 1f, 0f);
        assertTrue(lowCap <= babyMax * 0.05f + 1e-5f, "loss must conserve remaining filling units");
    }

    @Test void squeezeDeathDependsOnBodyStateNotTimeAndBurstTargetsFreeEnds() {
        var mesh = reimu();
        var frame = SqueezeMarks.frameFor(mesh);
        var dent = new BodyWound(new UUID(0, 41), WoundKind.DENT, 0, 0.3f, 0.3f, 2, 1f, 0, 0, 2, WoundShape.BLUNT, 1f);
        var crack = new BodyWound(new UUID(0, 42), WoundKind.TEAR, 0, 0.3f, 0.3f, 2, 1f, 0, 0, 2, WoundShape.CUT, 1f, 1.57f);

        // Healthy body never dies from squeezing regardless of force; letting go (force = 0) never triggers death unless empty.
        assertFalse(SqueezeMarks.isSqueezeLethal(10f, 10f, List.of(dent, crack), 1f));
        assertFalse(SqueezeMarks.isSqueezeLethal(4f, 10f, List.of(dent, crack), 1f));
        assertFalse(SqueezeMarks.isSqueezeLethal(1.2f, 10f, List.of(dent, crack), 0f));

        // Glazing warns before death (low health/filling or two severe open cracks).
        assertFalse(SqueezeMarks.isSqueezeGlazing(0.8f, List.of(dent)));
        assertTrue(SqueezeMarks.isSqueezeGlazing(0.25f, List.of(dent)));
        var crack2 = new BodyWound(new UUID(0, 43), WoundKind.TEAR, 3, 0.3f, 0.3f, 2, 1f, 0, 0, 2, WoundShape.CUT, 1f, 1.57f);
        assertTrue(SqueezeMarks.isSqueezeGlazing(0.42f, List.of(dent, crack, crack2)));

        // Depleted + cracked body under pressure crosses death; same health without cracks is still hurt & saveable.
        assertFalse(SqueezeMarks.isSqueezeLethal(1.2f, 10f, List.of(dent), 1f));
        assertTrue(SqueezeMarks.isSqueezeLethal(1.2f, 10f, List.of(dent, crack), 1f));
        assertTrue(SqueezeMarks.isSqueezeLethal(0.03f, 10f, List.of(), 1f));

        // Death burst cracks target visible outer cheeks or lower chin edges outside center face.
        var clampState = new io.github.longshou.mcyukkuri.pose.SqueezeDeform.State(
                io.github.longshou.mcyukkuri.pose.SqueezeDeform.Mode.CLAMP, 1.0f, 0f, 0.35f);
        var freeSites = SqueezeMarks.pickTearSites(mesh, clampState, frame, true, 2);
        assertFalse(freeSites.isEmpty());
        float h = frame.halfHeight() * 2f;
        for (var s : freeSites) {
            var p = mesh.anchor(s.site().triangle(), s.site().u(), s.site().v());
            assertTrue(Math.abs(p.x) >= 0.30f * frame.halfWidth() && (Math.abs(p.x) >= 0.70f * frame.halfWidth() || p.y <= 0.25f * h || p.y >= 0.58f * h),
                    "death burst crack must land on visible outer cheek/chin/brow edge: " + p);
        }
    }
}
