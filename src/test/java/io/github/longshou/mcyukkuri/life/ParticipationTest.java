package io.github.longshou.mcyukkuri.life;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.body.BodyCondition;
import io.github.longshou.mcyukkuri.life.Participation.Kind;
import io.github.longshou.mcyukkuri.life.Participation.State;
import org.junit.jupiter.api.Test;

/** Pure checks for the shared {@link Participation} eligibility and partner-holds rules. */
class ParticipationTest {
    private static State calm() {
        return new State(
                true, false, true, false, false, false, false, false, false, false, false,
                false, false, false, false, false, false, false, false, false, false,
                false, false, false, false, false,
                70f, 70f, 10f, 0f
        );
    }

    private static State with(
            boolean awake, boolean passenger, boolean inWater, boolean onFire,
            boolean panicking, boolean commandPlaying, boolean operating, boolean dying,
            boolean sedated, boolean nonYukkuri, boolean weak, boolean pain, boolean severePain,
            boolean grieving, boolean subdued, boolean raging, boolean frightened,
            boolean partingGaze, boolean reserved, boolean urgentNeed, boolean carrying, boolean laboring,
            float nutrition, float energy, float toilet, float wetness
    ) {
        return new State(true, false, awake, false, passenger, false, inWater, onFire, panicking, commandPlaying,
                operating, dying, sedated, nonYukkuri, weak, pain, severePain, grieving, subdued, raging,
                frightened, partingGaze, reserved, urgentNeed, carrying, laboring, nutrition, energy, toilet, wetness);
    }

    @Test void calmBodyCanJoinEveryKind() {
        State s = calm();
        for (Kind kind : Kind.values()) {
            assertTrue(Participation.can(s, kind, false), kind.name());
            assertTrue(Participation.can(s, kind, true), kind.name());
            assertTrue(Participation.allowsPartner(s, kind, false, false), kind.name());
        }
    }

    @Test void comfortIsNotPlayForFrightenedAndGrievingBodies() {
        State frightened = with(true, false, false, false, false, false, false, false, false, false,
                false, false, false, false, true, false, true, false, false, false, false, false,
                70f, 70f, 10f, 0f);
        State grieving = with(true, false, false, false, false, false, false, false, false, false,
                false, false, false, true, true, false, false, false, false, false, false, false,
                70f, 70f, 10f, 0f);
        State raging = with(true, false, false, false, false, false, false, false, false, false,
                false, false, false, false, true, true, false, false, false, false, false, false,
                70f, 70f, 10f, 0f);

        assertFalse(Participation.can(frightened, Kind.PLAY, false));
        assertFalse(Participation.can(frightened, Kind.PLAY, true));
        assertFalse(Participation.can(frightened, Kind.CONTEST, false));
        assertFalse(Participation.allowsPartner(frightened, Kind.CONTEST, false, false));
        assertFalse(Participation.can(frightened, Kind.COMFORT, false));
        assertTrue(Participation.allowsPartner(frightened, Kind.COMFORT, false, false));
        assertFalse(Participation.allowsPartner(frightened, Kind.PLAY, false, false));

        assertFalse(Participation.can(grieving, Kind.PLAY, false));
        assertFalse(Participation.can(grieving, Kind.CONTEST, false));
        assertFalse(Participation.allowsPartner(grieving, Kind.CONTEST, false, false));
        assertFalse(Participation.can(grieving, Kind.COMFORT, false));
        assertTrue(Participation.allowsPartner(grieving, Kind.COMFORT, false, false));
        assertTrue(Participation.can(grieving, Kind.CARE, false));
        assertTrue(Participation.can(grieving, Kind.DUTY, false));

        assertFalse(Participation.can(raging, Kind.PLAY, false));
        assertFalse(Participation.allowsPartner(raging, Kind.COMFORT, false, false));
    }

    @Test void careContinuationMatchesFirstMealReserveAndDryness() {
        State hungryMother = with(true, false, false, false, false, false, false, false, false, false,
                false, false, false, false, false, false, false, false, false, true, false, false,
                20f, 20f, 40f, 0f);
        assertFalse(Participation.can(hungryMother, Kind.CARE, false));
        assertTrue(Participation.can(hungryMother, Kind.CARE, true));
        assertTrue(Participation.careContinuationReserve(hungryMother));

        State wetChild = with(true, false, false, false, false, false, false, false, false, false,
                false, false, false, false, false, false, false, false, false, true, false, false,
                20f, 40f, 10f, 55f);
        assertFalse(Participation.allowsPartner(wetChild, Kind.CARE, true, false));
        assertFalse(Participation.can(wetChild, Kind.CARE, true));

        State sameBoatChild = with(true, true, false, false, false, false, false, false, false, false,
                false, false, false, false, false, false, false, false, false, false, false, false,
                60f, 60f, 10f, 0f);
        assertFalse(Participation.allowsPartner(sameBoatChild, Kind.CARE, false, false));
        assertTrue(Participation.allowsPartner(sameBoatChild, Kind.CARE, false, true));
    }

    private static State seated(State s, boolean aboard, boolean laboring) {
        return new State(s.alive(), s.removed(), s.awake(), s.inert(), true, aboard, s.inWater(), s.onFire(), s.panicking(), s.commandPlaying(),
                s.operating(), s.dying(), s.sedated(), s.nonYukkuri(), s.weak(), s.pain(), s.severePain(), s.grieving(), s.subdued(), s.raging(),
                s.frightened(), s.partingGaze(), s.reserved(), s.urgentNeed(), s.carrying(), laboring, s.nutrition(), s.energy(),
                s.toiletPressure(), s.wetness());
    }

    @Test void aLeanOrTiredParentStillTendsItsYoungAshoreAndAboard() {
        State lean = with(true, false, false, false, false, false, false, false, false, false,
                false, true, false, true, true, false, true, false, false, false, true, false,
                32f, 28f, 10f, 0f);
        assertTrue(Participation.can(lean, Kind.CARE, false));
        assertFalse(Participation.can(lean, Kind.PLAY, false));
        assertTrue(Participation.can(seated(lean, true, false), Kind.CARE, false));
        assertFalse(Participation.can(seated(lean, false, false), Kind.CARE, false), "carried on another's head");
        assertFalse(Participation.can(seated(lean, true, true), Kind.CARE, false), "in labour");
    }

    @Test void comfortReachesABoatMateButNotOneHeldByAScene() {
        assertTrue(Participation.allowsPartner(seated(calm(), true, false), Kind.COMFORT, true, true));
        assertFalse(Participation.allowsPartner(seated(calm(), true, false), Kind.COMFORT, true, false));
        State inScene = with(true, false, false, false, false, false, false, false, false, false,
                false, false, false, false, false, false, false, false, true, false, false, false,
                70f, 70f, 10f, 0f);
        assertFalse(Participation.allowsPartner(inScene, Kind.COMFORT, true, false));
    }

    @Test void aStarvingYoungSlumpingWhereItLiesIsStillGivenTo() {
        State slumping = with(true, false, false, false, false, true, false, false, false, false,
                true, false, false, false, false, false, false, false, false, true, false, false,
                0f, 90f, 10f, 0f);
        assertTrue(Participation.allowsPartner(slumping, Kind.DUTY, true, false));
        assertFalse(Participation.can(slumping, Kind.DUTY, true), "it does no duty itself meanwhile");
    }

    @Test void aLongingLookKeepsFromPlayNotFromTheNuzzleUnderWay() {
        State longing = with(true, false, false, false, false, false, false, false, false, false,
                false, false, false, false, false, false, false, true, false, false, false, false,
                70f, 70f, 10f, 0f);
        assertFalse(Participation.can(longing, Kind.PLAY, true));
        assertTrue(Participation.can(longing, Kind.COMFORT, true));
        assertFalse(Participation.audience(longing, true));

        State reserved = with(true, false, false, false, false, false, false, false, false, false,
                false, false, false, false, false, false, false, false, true, false, false, false,
                70f, 70f, 10f, 0f);
        assertFalse(Participation.audience(reserved, true));
        assertTrue(Participation.audience(seated(calm(), true, false), true));
        assertFalse(Participation.audience(seated(calm(), true, false), false));
    }

    @Test void contestAllowsMinorScratchAndLowNeedsButNotSeverePainOrHazards() {
        var scratch = new BodyCondition(1, 0, 0, 50, false, false, false, false);
        var deep = new BodyCondition(2, 0, 0, 50, false, false, false, false);
        var dyingCond = new BodyCondition(0, 0, 0, 50, true, true, false, false);
        assertFalse(scratch.readyForGroupPlay());
        assertTrue(scratch.readyForContest());
        assertFalse(deep.readyForContest());
        assertFalse(dyingCond.readyForContest());

        State scratchedTired = with(true, false, false, false, false, false, false, false, false, false,
                false, true, false, false, false, false, false, false, false, true, false, false,
                10f, 10f, 10f, 0f);
        assertTrue(Participation.can(scratchedTired, Kind.CONTEST, false));
        assertFalse(Participation.can(scratchedTired, Kind.PLAY, false));

        State severelyHurt = with(true, false, false, false, false, false, false, false, false, false,
                false, true, true, false, false, false, false, false, false, false, false, false,
                70f, 70f, 10f, 0f);
        assertFalse(Participation.can(severelyHurt, Kind.CONTEST, false));

        State grieving = with(true, false, false, false, false, false, false, false, false, false,
                false, false, false, true, true, false, false, false, false, false, false, false,
                70f, 70f, 10f, 0f);
        State terrified = with(true, false, false, false, false, false, false, false, false, false,
                false, false, false, false, true, false, true, false, false, false, false, false,
                70f, 70f, 10f, 0f);
        State raging = with(true, false, false, false, false, false, false, false, false, false,
                false, false, false, false, true, true, false, false, false, false, false, false,
                70f, 70f, 10f, 0f);
        for (State upset : new State[]{grieving, terrified, raging}) {
            assertFalse(Participation.can(upset, Kind.CONTEST, false));
            assertFalse(Participation.allowsPartner(upset, Kind.CONTEST, false, false));
        }

        State weakReceiver = with(true, false, false, false, false, false, false, false, false, false,
                true, false, false, false, false, false, false, false, false, true, false, false,
                20f, 20f, 10f, 0f);
        assertTrue(Participation.allowsPartner(weakReceiver, Kind.COMFORT, false, false));
        assertTrue(Participation.allowsPartner(weakReceiver, Kind.CARE, false, false));
        assertTrue(Participation.allowsPartner(seated(weakReceiver, true, false), Kind.CARE, false, true));
        assertTrue(Participation.allowsPartner(seated(weakReceiver, true, false), Kind.COMFORT, false, true));
    }

    @Test void physicalBlockersAndStarvingDutyRecipientHoldProperly() {
        State starvingRecipient = with(true, false, false, false, false, false, false, false, false, false,
                true, false, false, false, false, false, false, false, false, true, false, false,
                1f, 10f, 95f, 50f);
        assertTrue(Participation.allowsPartner(starvingRecipient, Kind.DUTY, true, false));
        assertTrue(Participation.allowsPartner(starvingRecipient, Kind.COMFORT, true, false));

        State asleep = with(false, false, false, false, false, false, false, false, false, false,
                false, false, false, false, false, false, false, false, false, false, false, false,
                70f, 70f, 10f, 0f);
        State passenger = with(true, true, false, false, false, false, false, false, false, false,
                false, false, false, false, false, false, false, false, false, false, false, false,
                70f, 70f, 10f, 0f);
        State water = with(true, false, true, false, false, false, false, false, false, false,
                false, false, false, false, false, false, false, false, false, false, false, false,
                70f, 70f, 10f, 0f);
        State sedated = with(true, false, false, false, false, false, false, false, true, false,
                false, false, false, false, false, false, false, false, false, false, false, false,
                70f, 70f, 10f, 0f);
        for (State bad : new State[]{asleep, passenger, water, sedated}) {
            for (Kind kind : Kind.values()) {
                assertFalse(Participation.can(bad, kind, true), kind.name());
                assertFalse(Participation.allowsPartner(bad, kind, true, false), kind.name());
            }
        }
    }
}
