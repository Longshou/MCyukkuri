package io.github.longshou.mcyukkuri.life;

import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HungryBegTest {
    @Test
    void lowEnergyStaysWearyRegardlessOfBoldnessOrFood() {
        var boldTired = HungryBeg.plan(new HungryBeg.Context(15, 14, 90, 90, 60, 0, true));
        assertEquals(HungryBeg.Stance.WEARY, boldTired.stance());
        assertEquals(0.0, boldTired.standDistance(), 1e-9);

        // Bold pushes through slightly lower energy than timid before lying weary.
        assertTrue(HungryBeg.wearyEnergy(90) < HungryBeg.wearyEnergy(10));
        var timidTired = HungryBeg.plan(new HungryBeg.Context(18, 24, 10, 50, 50, 0, false));
        var boldSameEnergy = HungryBeg.plan(new HungryBeg.Context(18, 24, 90, 50, 50, 0, false));
        assertEquals(HungryBeg.Stance.WEARY, timidTired.stance());
        assertEquals(HungryBeg.Stance.CLOSE, boldSameEnergy.stance());
    }

    @Test
    void fearAndTimidityKeepDistanceWhileBoldOrClingyComeClose() {
        var ordinary = HungryBeg.plan(new HungryBeg.Context(18, 90, 50, 50, 60, 0, false));
        var bold = HungryBeg.plan(new HungryBeg.Context(18, 90, 85, 50, 60, 0, false));
        var clingy = HungryBeg.plan(new HungryBeg.Context(18, 90, 45, 90, 60, 0, false));
        var fearful = HungryBeg.plan(new HungryBeg.Context(18, 90, 50, 50, 60, 20, false));
        var veryTimid = HungryBeg.plan(new HungryBeg.Context(18, 90, 5, 50, 60, 0, false));

        assertEquals(HungryBeg.Stance.PLEAD, ordinary.stance());
        assertEquals(HungryBeg.Stance.CLOSE, bold.stance());
        assertEquals(HungryBeg.Stance.CLOSE, clingy.stance());
        assertEquals(HungryBeg.Stance.TIMID, fearful.stance());
        assertEquals(HungryBeg.Stance.TIMID, veryTimid.stance());

        assertTrue(bold.standDistance() >= 1.35 && bold.standDistance() < ordinary.standDistance());
        assertTrue(ordinary.standDistance() < fearful.standDistance());
        assertTrue(fearful.standDistance() >= 3.2 && fearful.standDistance() <= 4.6);
    }

    @Test
    void holdDurationFollowsSelfControlHungerAndCaution() {
        var patient = HungryBeg.plan(new HungryBeg.Context(18, 90, 50, 50, 90, 0, false));
        var impulsive = HungryBeg.plan(new HungryBeg.Context(18, 90, 50, 50, 10, 0, false));
        var fearful = HungryBeg.plan(new HungryBeg.Context(18, 90, 50, 50, 60, 24, false));
        var calm = HungryBeg.plan(new HungryBeg.Context(18, 90, 50, 50, 60, 0, false));
        var heldFood = HungryBeg.plan(new HungryBeg.Context(18, 90, 50, 50, 60, 0, true));

        assertTrue(patient.holdTicks() > impulsive.holdTicks());
        assertTrue(calm.holdTicks() > fearful.holdTicks());
        assertTrue(heldFood.holdTicks() > calm.holdTicks());
        assertTrue(heldFood.engageRange() > calm.engageRange());
    }

    @Test
    void maxFearRisesWithHungerAndBoldness() {
        assertTrue(HungryBeg.maxFear(5, 50) > HungryBeg.maxFear(25, 50));
        assertTrue(HungryBeg.maxFear(18, 90) > HungryBeg.maxFear(18, 10));
    }

    @Test
    void memoryPreventsRepeatLoopsUntilConditionChangesOrFed() {
        var mem = new HungryBeg.Memory();
        var p1 = UUID.randomUUID();
        var p2 = UUID.randomUUID();
        assertTrue(mem.allows(p1, 100, 18, false));

        // Empty-handed give-up blocks immediate re-entry, even after cooldown if hunger did not worsen.
        mem.ended(p1, 100, 18, false);
        assertFalse(mem.allows(p1, 200, 18, false));
        assertFalse(mem.allows(p1, 100 + HungryBeg.FIRST_COOLDOWN, 15, false));
        // Pulling out food is a changed condition: allowed immediately.
        assertTrue(mem.allows(p1, 200, 18, true));
        // A different player is also a changed condition.
        assertTrue(mem.allows(p2, 200, 18, false));
        // After cooldown AND nutrition dropped by 8+: allowed again.
        assertTrue(mem.allows(p1, 100 + HungryBeg.FIRST_COOLDOWN, 10, false));

        // Giving up while the player WAS holding food blocks even when still holding food.
        mem.ended(p1, 500, 10, true);
        assertFalse(mem.allows(p1, 600, 10, true));
        assertFalse(mem.allows(p1, 500 + HungryBeg.FIRST_COOLDOWN, 1, true)); // doubled cooldown (800 ticks)
        assertTrue(mem.allows(p1, 500 + HungryBeg.FIRST_COOLDOWN * 2L, 1, true));

        // Third give-up caps the round until fed.
        mem.ended(p1, 1400, 1, true);
        assertFalse(mem.allows(p1, 10000, 0, true));

        // Eating back to urgent line resets the round.
        mem.fed(HungerDrive.URGENT - 1);
        assertFalse(mem.allows(p1, 10000, 0, true));
        mem.fed(HungerDrive.URGENT);
        assertTrue(mem.allows(p1, 10000, 20, false));
    }

    @Test
    void memoryStaysBounded() {
        var mem = new HungryBeg.Memory();
        for (int i = 0; i < 30; i++) mem.ended(UUID.randomUUID(), i, 18, false);
        assertEquals(HungryBeg.MEMORY_CAP, mem.size());
    }

    @Test
    void holdAndGiveUpEventsMatchStanceAndHeldFood() {
        assertEquals("forage_beg_weary", HungryBeg.holdEvent(HungryBeg.Stance.WEARY, false, false));
        assertEquals("forage_beg_weary", HungryBeg.holdEvent(HungryBeg.Stance.WEARY, true, true));
        assertEquals("forage_beg_timid", HungryBeg.holdEvent(HungryBeg.Stance.TIMID, false, false));
        assertEquals("forage_beg_timid", HungryBeg.holdEvent(HungryBeg.Stance.TIMID, true, true));
        assertEquals("forage_beg_empty", HungryBeg.holdEvent(HungryBeg.Stance.PLEAD, false, false));
        assertEquals("forage_beg_empty", HungryBeg.holdEvent(HungryBeg.Stance.CLOSE, true, false));
        assertEquals("human_food_ask", HungryBeg.holdEvent(HungryBeg.Stance.PLEAD, false, true));
        assertEquals("human_food_ask", HungryBeg.holdEvent(HungryBeg.Stance.CLOSE, false, true));
        assertEquals("ask_food", HungryBeg.holdEvent(HungryBeg.Stance.PLEAD, true, true));
        assertEquals("ask_food", HungryBeg.holdEvent(HungryBeg.Stance.CLOSE, true, true));
        assertEquals("forage_beg_giveup", HungryBeg.giveUpEvent());
    }
}
