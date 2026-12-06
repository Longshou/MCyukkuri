package io.github.longshou.mcyukkuri.interaction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.interaction.WheelWaitMath.AfterQuestion;
import io.github.longshou.mcyukkuri.interaction.WheelWaitMath.Role;
import io.github.longshou.mcyukkuri.interaction.WheelWaitMath.Subject;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class WheelWaitMathTest {
    private static Subject subject(Role role, int badge, int selfControl, int boldness, int obedience,
                                   int closeness, int fear, double dread, double wariness, long seed) {
        return new Subject(role, badge, selfControl, boldness, obedience, closeness, fear, dread, wariness, seed);
    }

    @Test void questionTicksRespectRoleAndBadgeBoundsAcrossSeeds() {
        for (long seed : new long[] {0L, 1L, 42L, -99999L, 0x123456789ABCDEFL}) {
            for (int sc : new int[] {0, 20, 50, 80, 100}) {
                for (int obey : new int[] {0, 50, 100}) {
                    int ownUnbadged = WheelWaitMath.questionTicks(subject(Role.OWN_PET, 0, sc, 50, obey, 10, 0, 0, 0.1, seed));
                    assertTrue(ownUnbadged >= WheelWaitMath.OWN_UNBADGED_MIN && ownUnbadged <= WheelWaitMath.OWN_UNBADGED_MAX,
                            "own unbadged out of range: " + ownUnbadged);

                    int ownBronze = WheelWaitMath.questionTicks(subject(Role.OWN_PET, 1, sc, 50, obey, 10, 0, 0, 0.1, seed));
                    assertTrue(ownBronze >= WheelWaitMath.OWN_BADGED_MIN && ownBronze <= WheelWaitMath.OWN_BADGED_MAX,
                            "own badged out of range: " + ownBronze);
                    assertTrue(ownBronze > ownUnbadged, "bronze badge must extend initial courtesy wait");

                    int ownDiamond = WheelWaitMath.questionTicks(subject(Role.OWN_PET, 4, sc, 50, obey, 10, 0, 0, 0.1, seed));
                    assertTrue(ownDiamond >= ownBronze && ownDiamond <= WheelWaitMath.OWN_BADGED_MAX);
                }

                int otherUnbadged = WheelWaitMath.questionTicks(subject(Role.OTHER_PET, 0, sc, 50, 50, 0, 0, 0, 0.3, seed));
                assertTrue(otherUnbadged >= WheelWaitMath.OTHER_UNBADGED_MIN && otherUnbadged <= WheelWaitMath.OTHER_UNBADGED_MAX);

                int otherBadged = WheelWaitMath.questionTicks(subject(Role.OTHER_PET, 1, sc, 50, 50, 0, 0, 0, 0.3, seed));
                assertTrue(otherBadged >= WheelWaitMath.OTHER_BADGED_MIN && otherBadged <= WheelWaitMath.OTHER_BADGED_MAX);
                assertTrue(otherBadged > otherUnbadged);

                int stray = WheelWaitMath.questionTicks(subject(Role.STRAY, 0, sc, 50, 50, 0, 0, 0, 0.4, seed));
                assertTrue(stray >= WheelWaitMath.STRAY_MIN && stray <= WheelWaitMath.STRAY_MAX);
            }
        }
    }

    @Test void patientWaitsLongerAndOwnPetOutwaitsStray() {
        long seed = 77L;
        for (Role role : Role.values()) {
            int impulsive = WheelWaitMath.questionTicks(subject(role, 0, 10, 50, 50, 5, 0, 0, 0.2, seed));
            int patient = WheelWaitMath.questionTicks(subject(role, 0, 90, 50, 50, 5, 0, 0, 0.2, seed));
            assertTrue(patient > impulsive, role + ": patient must wait longer before questioning");
        }
        int own = WheelWaitMath.questionTicks(subject(Role.OWN_PET, 0, 50, 50, 50, 5, 0, 0, 0.2, seed));
        int other = WheelWaitMath.questionTicks(subject(Role.OTHER_PET, 0, 50, 50, 50, 5, 0, 0, 0.2, seed));
        int stray = WheelWaitMath.questionTicks(subject(Role.STRAY, 0, 50, 50, 50, 5, 0, 0, 0.2, seed));
        assertTrue(own > other && other > stray, "expected own > other > stray, got " + own + "/" + other + "/" + stray);
    }

    @Test void totalWaitAndFollowStayWithinHardTimeoutCap() {
        for (Role role : Role.values()) {
            for (int badge : new int[] {0, 1, 4}) {
                var s = subject(role, badge, 100, 50, 100, 50, 0, 0, 0.0, 123L);
                int q = WheelWaitMath.questionTicks(s);
                int f = WheelWaitMath.followTicks(s);
                int e = WheelWaitMath.extraWaitTicks(s);
                assertTrue(f >= 35, "follow pause must let tilted-head beat read");
                assertTrue(q + f < WheelWaitMath.MAX_TOTAL_TICKS, "question + follow must stay below hard cap");
                assertTrue(e >= 80 && e <= 370, "extra wait timeout must stay bounded");
            }
        }
    }

    @Test void afterQuestionSplitsByClosenessObedienceFearAndRole() {
        for (long seed : new long[] {0L, 17L, -42L, 999999L}) {
            // High closeness own pet keeps waiting
            assertEquals(AfterQuestion.KEEP_WAITING,
                    WheelWaitMath.afterQuestion(subject(Role.OWN_PET, 0, 50, 50, 40, 35, 0, 0.0, 0.0, seed)));
            // Obedient badged own pet keeps waiting
            assertEquals(AfterQuestion.KEEP_WAITING,
                    WheelWaitMath.afterQuestion(subject(Role.OWN_PET, 1, 60, 50, 80, 5, 0, 0.0, 0.0, seed)));
            // Very fearful own pet (high owner dread) stays frozen rather than wandering off
            assertEquals(AfterQuestion.KEEP_WAITING,
                    WheelWaitMath.afterQuestion(subject(Role.OWN_PET, 0, 50, 30, 35, -5, 50, 0.85, 0.6, seed)));
            // Distant, disobedient, unafraid own pet wanders off on its own
            assertEquals(AfterQuestion.WANDER_OFF,
                    WheelWaitMath.afterQuestion(subject(Role.OWN_PET, 0, 30, 70, 20, -5, 0, 0.0, 0.0, seed)));
            // Unfamiliar stray wanders off
            assertEquals(AfterQuestion.WANDER_OFF,
                    WheelWaitMath.afterQuestion(subject(Role.STRAY, 0, 50, 50, 50, 0, 0, 0.0, 0.4, seed)));
            // Very close trusting stray keeps waiting
            assertEquals(AfterQuestion.KEEP_WAITING,
                    WheelWaitMath.afterQuestion(subject(Role.STRAY, 0, 60, 60, 50, 30, 0, 0.0, 0.05, seed)));
            // Unfamiliar other owner's pet wanders off
            assertEquals(AfterQuestion.WANDER_OFF,
                    WheelWaitMath.afterQuestion(subject(Role.OTHER_PET, 1, 50, 50, 50, 0, 0, 0.0, 0.35, seed)));
        }
    }

    @Test void fearfulNonOwnersKeepComfortDistanceWithinWheelReach() {
        // Own pets never back off while waiting for their keeper
        assertEquals(0.0, WheelWaitMath.comfortDistance(subject(Role.OWN_PET, 0, 50, 20, 50, 0, 50, 0.7, 0.8, 1L)));
        // Calm bold stray stands its ground
        assertEquals(0.0, WheelWaitMath.comfortDistance(subject(Role.STRAY, 0, 50, 80, 50, 10, 0, 0.0, 0.2, 1L)));
        // Fearful stray and wary other pet keep distance inside 5-block wheel reach
        double strayDist = WheelWaitMath.comfortDistance(subject(Role.STRAY, 0, 50, 20, 50, 0, 35, 0.0, 0.75, 1L));
        double otherDist = WheelWaitMath.comfortDistance(subject(Role.OTHER_PET, 0, 50, 35, 50, 0, 20, 0.0, 0.55, 1L));
        assertTrue(strayDist >= WheelWaitMath.COMFORT_MIN && strayDist <= WheelWaitMath.COMFORT_MAX);
        assertTrue(otherDist >= WheelWaitMath.COMFORT_MIN && otherDist <= WheelWaitMath.COMFORT_MAX);
        assertTrue(strayDist > otherDist, "more fearful and timid stray keeps wider distance");
    }

    @Test void questionAndLeaveBeatsUseValidClipsFacesAndExistingEvents() {
        Set<String> validFaces = Set.of("closed_smile", "teary", "teary_frown", "shy_peek", "thinking", "confused_small", "hmph", "pursed", "");
        for (Role role : Role.values()) {
            var calm = subject(role, 1, 75, 50, 60, 15, 0, 0.0, 0.1, 3L);
            var fearful = subject(role, 0, 30, 25, 30, -5, 40, role == Role.OWN_PET ? 0.7 : 0.0, 0.75, 3L);
            var boldImpatient = subject(role, 0, 20, 80, 20, 0, 0, 0.0, 0.1, 3L);
            for (var s : new Subject[] {calm, fearful, boldImpatient}) {
                assertTrue(validFaces.contains(WheelWaitMath.openingFace(s)));
                var q = WheelWaitMath.questionBeat(s);
                assertEquals(YukkuriAction.THINK, q.clip());
                assertTrue(validFaces.contains(q.face()) && !q.face().isEmpty());
                assertEquals("heard", q.line());
                var leave = WheelWaitMath.leaveBeat(s);
                assertTrue(leave.clip() == YukkuriAction.SHY || leave.clip() == YukkuriAction.LOOK_AROUND
                        || leave.clip() == YukkuriAction.SULK);
                assertTrue(validFaces.contains(leave.face()) && !leave.face().isEmpty());
                assertTrue(leave.line().equals("wait_impatient") || leave.line().equals("sulk_huff"));
                int distance = WheelWaitMath.departureDistance(s);
                assertTrue(distance >= 3 && distance <= 6, "walk-off distance out of range: " + distance);
            }
        }
    }

    @Test void closingBeatTiltsWhileDecidingAndBowsOtherwise() {
        Set<String> validFaces = Set.of("closed_smile", "teary", "teary_frown", "shy_peek", "");
        for (Role role : Role.values()) {
            var s = subject(role, 1, 75, 50, 60, 15, 0, 0.0, 0.1, 3L);
            var puzzled = WheelWaitMath.closingBeat(s, WheelWaitMath.Closing.QUESTIONED);
            assertEquals(YukkuriAction.THINK, puzzled.clip());
            assertEquals("confused_small", puzzled.face());
            assertTrue(puzzled.line().isEmpty());
            for (var when : new WheelWaitMath.Closing[] {WheelWaitMath.Closing.ATTENDED, WheelWaitMath.Closing.KEPT}) {
                var beat = WheelWaitMath.closingBeat(s, when);
                assertEquals(YukkuriAction.BOW, beat.clip());
                assertTrue(validFaces.contains(beat.face()));
                assertTrue(beat.line().isEmpty());
            }
        }
    }
}
