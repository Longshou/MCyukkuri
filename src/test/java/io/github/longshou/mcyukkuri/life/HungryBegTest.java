package io.github.longshou.mcyukkuri.life;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
        assertEquals("person_insolent_food", HungryBeg.holdEvent(HungryBeg.Stance.CLOSE, false, true, true));
    }

    @Test
    void weighRequiresHungerNoLooseFoodAndOvercomesFear() {
        assertTrue(HungryBeg.weigh(30f, 0.0, 90, true, false, false) <= 0, "not hungry never begs");
        assertTrue(HungryBeg.weigh(90f, 0.0, 90, true, false, false) <= 0, "fed never begs");
        assertTrue(HungryBeg.weigh(5f, 0.1, 90, true, true, false) <= 0, "loose food found nearby beats begging");
        assertTrue(HungryBeg.weigh(5f, 0.1, 90, true, false, true) <= 0, "harmed body never begs");
        assertTrue(HungryBeg.weigh(10f, 0.85, 20, false, false, false) <= 0, "timid starving avoids empty-handed");
        assertTrue(HungryBeg.weigh(10f, 0.55, 80, false, false, false) > 0, "bold starving overcomes fear");
        assertTrue(HungryBeg.weigh(12f, 0.72, 50, true, false, false) > 0, "held food tips starving balance");
        assertTrue(HungryBeg.weigh(12f, 0.72, 50, false, false, false) <= 0, "same starving body avoids empty-handed");

        var cautious = HungryBeg.plan(new HungryBeg.Context(12, 90, 20, 40, 50, 20, true));
        assertTrue(cautious.stagePauseTicks() > 0 && cautious.stageWalkTicks() < 80);
    }
}
