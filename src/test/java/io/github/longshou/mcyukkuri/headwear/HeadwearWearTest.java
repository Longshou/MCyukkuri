package io.github.longshou.mcyukkuri.headwear;

import static org.junit.jupiter.api.Assertions.*;

import io.github.longshou.mcyukkuri.headwear.HeadwearWear.Blow;
import io.github.longshou.mcyukkuri.headwear.HeadwearWear.Wear;
import org.junit.jupiter.api.Test;

final class HeadwearWearTest {
    @Test
    void repeatedFlicksNeverWearOrBreakAnAccessory() {
        for (int start = 0; start <= HeadwearWear.TORN; start++) {
            int damage = start;
            for (int i = 0; i < 1000; i++) {
                boolean hitTop = (i & 1) == 0;
                var wear = HeadwearWear.assess(Blow.FLICK, 0.5f, hitTop, i % 100);
                assertEquals(Wear.NONE, wear, "flick must deal no headwear wear");
                damage = HeadwearWear.nextDamage(damage, wear.levels());
                assertEquals(start, damage, "repeated flicks must leave damage unchanged and never shatter");
                assertFalse(HeadwearWear.knocksJunk(Blow.FLICK, 0.5f, hitTop), "flick must not knock off junk headwear");
            }
        }
    }

    @Test
    void sixFlicksFollowedByOneStrikeNeverShatterIntactRibbon() {
        int damage = 0;
        for (int i = 0; i < 6; i++) {
            var flick = HeadwearWear.assess(Blow.FLICK, 0.5f, true, 0);
            damage = HeadwearWear.nextDamage(damage, flick.levels());
        }
        assertEquals(0, damage);
        var strike = HeadwearWear.assess(Blow.STRIKE, 1.5f, true, 0);
        assertEquals(new Wear(1, "struck", false), strike);
        damage = HeadwearWear.nextDamage(damage, strike.levels());
        assertEquals(1, damage, "one real strike after six flicks frays at most to 1 and cannot shatter");
    }

    @Test
    void realStrikesKeepExistingWearAndShatterThresholds() {
        assertEquals(70, HeadwearWear.wearChance(Blow.STRIKE, 1.5f, true));
        assertEquals(0, HeadwearWear.wearChance(Blow.STRIKE, 1.5f, false));
        assertEquals(15, HeadwearWear.wearChance(Blow.STRIKE, 3.0f, false));
        assertEquals(new Wear(1, "struck", false), HeadwearWear.assess(Blow.STRIKE, 1.5f, true, 69));
        assertEquals(Wear.NONE, HeadwearWear.assess(Blow.STRIKE, 1.5f, true, 70));
        assertEquals(new Wear(1, "struck", false), HeadwearWear.assess(Blow.STRIKE, 3.0f, false, 14));
        assertEquals(Wear.NONE, HeadwearWear.assess(Blow.STRIKE, 3.0f, false, 15));
        assertEquals(new Wear(2, "struck", false), HeadwearWear.assess(Blow.STRIKE, 5.0f, false, 0));

        // Three 1-level hits shatter (0 -> 1 -> 2 -> -1); two 2-level hits shatter (0 -> 2 -> -1).
        int d = 0;
        d = HeadwearWear.nextDamage(d, 1); assertEquals(1, d);
        d = HeadwearWear.nextDamage(d, 1); assertEquals(2, d);
        d = HeadwearWear.nextDamage(d, 1); assertEquals(-1, d);
        assertEquals(-1, HeadwearWear.nextDamage(HeadwearWear.nextDamage(0, 2), 2));

        assertTrue(HeadwearWear.knocksJunk(Blow.STRIKE, 1.5f, true));
        assertFalse(HeadwearWear.knocksJunk(Blow.STRIKE, 1.5f, false));
        assertTrue(HeadwearWear.knocksJunk(Blow.STRIKE, 3.0f, false));
    }

    @Test
    void predatorFireExplosionCrushAndFallKeepExistingRules() {
        // Predator
        assertEquals(70, HeadwearWear.wearChance(Blow.PREDATOR, 2.5f, true));
        assertEquals(45, HeadwearWear.wearChance(Blow.PREDATOR, 2.5f, false));
        assertEquals(new Wear(1, "bitten", false), HeadwearWear.assess(Blow.PREDATOR, 2.5f, false, 44));
        assertEquals(Wear.NONE, HeadwearWear.assess(Blow.PREDATOR, 2.5f, false, 45));
        assertEquals(new Wear(2, "bitten", false), HeadwearWear.assess(Blow.PREDATOR, 5.0f, true, 0));
        assertTrue(HeadwearWear.knocksJunk(Blow.PREDATOR, 2.5f, true));
        assertFalse(HeadwearWear.knocksJunk(Blow.PREDATOR, 2.5f, false));
        assertTrue(HeadwearWear.knocksJunk(Blow.PREDATOR, 3.0f, false));

        // Fire
        assertEquals(35, HeadwearWear.wearChance(Blow.FIRE, 1.0f, false));
        assertEquals(new Wear(1, "fire", true), HeadwearWear.assess(Blow.FIRE, 1.0f, false, 34));
        assertEquals(Wear.NONE, HeadwearWear.assess(Blow.FIRE, 1.0f, false, 35));
        assertFalse(HeadwearWear.knocksJunk(Blow.FIRE, 1.0f, true));

        // Explosion & crush
        assertEquals(new Wear(2, "explosion", false), HeadwearWear.assess(Blow.EXPLOSION, 5.9f, false, 99));
        assertEquals(new Wear(3, "explosion", false), HeadwearWear.assess(Blow.EXPLOSION, 6.0f, false, 99));
        assertEquals(-1, HeadwearWear.nextDamage(0, 3));
        assertTrue(HeadwearWear.knocksJunk(Blow.EXPLOSION, 2.0f, false));
        assertEquals(new Wear(2, "crushed", false), HeadwearWear.assess(Blow.CRUSH, 1.0f, false, 99));
        assertTrue(HeadwearWear.knocksJunk(Blow.CRUSH, 1.0f, false));

        // Fall, attrition/other, and non-positive amounts
        assertEquals(0, HeadwearWear.wearChance(Blow.FALL, 8.0f, true));
        assertEquals(Wear.NONE, HeadwearWear.assess(Blow.FALL, 8.0f, true, 0));
        assertFalse(HeadwearWear.knocksJunk(Blow.FALL, 8.0f, true));
        assertEquals(0, HeadwearWear.wearChance(Blow.OTHER, 8.0f, true));
        assertEquals(0, HeadwearWear.wearChance(Blow.STRIKE, 0f, true));
        assertFalse(HeadwearWear.knocksJunk(Blow.STRIKE, 0f, true));
    }

    @Test
    void shardDesireDropsWhileLeakingOrCriticallyWeak() {
        assertEquals(60.0, HeadwearWear.shardDesire(60.0, false, false), 1e-9);
        assertEquals(25.0, HeadwearWear.shardDesire(60.0, true, false), 1e-9);
        assertEquals(40.0, HeadwearWear.shardDesire(60.0, false, true), 1e-9);
        assertEquals(5.0, HeadwearWear.shardDesire(60.0, true, true), 1e-9);
    }
}
