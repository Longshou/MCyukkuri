package io.github.longshou.mcyukkuri.perception;

import io.github.longshou.mcyukkuri.perception.DangerMath.SourceKind;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DangerLedgerTest {
    private static final UUID PREDATOR = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID HUMAN = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID POINT = UUID.fromString("00000000-0000-0000-0000-000000000003");

    @Test void d1HarmFreeSightingAndCryPersistForMemoryTicksOutOfSight() {
        AtomicLong clock = new AtomicLong(100L);
        DangerLedger mem = new DangerLedger(clock::get, () -> 50, () -> 50, () -> 50);
        mem.recordSighting(PREDATOR, SourceKind.PREDATOR, 4, 64, 0, 80, id -> false);
        clock.set(140L);
        var seen = mem.pickBest(clock.get(), true, id -> false);
        assertNotNull(seen, "seen predator must remain active 40 ticks out of sight (was forgotten after 6)");
        assertEquals(PREDATOR, seen.id);
        clock.set(185L);
        assertNull(mem.pickBest(clock.get(), true, id -> false), "harm-free predator sighting must expire once memoryTicks elapses");

        clock.set(300L);
        mem.recordCry(PREDATOR, SourceKind.PREDATOR, 6, 64, 0, 160, false, id -> false);
        clock.set(400L);
        assertNotNull(mem.pickBest(clock.get(), true, id -> false), "heard predator alarm must persist past 6 ticks");
        clock.set(465L);
        assertNull(mem.pickBest(clock.get(), true, id -> false), "heard predator alarm must expire after its window");
    }

    @Test void d2KillerLessDeathIsNotALethalDangerOrHomeBlow() {
        AtomicLong clock = new AtomicLong(100L);
        DangerLedger mem = new DangerLedger(clock::get, () -> 50, () -> 50, () -> 50);
        assertFalse(mem.recordDeath(null, SourceKind.POINT, 0, 64, 0, 0, 64, 0, true, id -> false));
        assertNull(mem.pickBest(clock.get(), true, id -> false), "hunger/age/cold/illness death must not create a fleeable threat");
        assertEquals(0, mem.homeBlows(), "grief-only death must not add home blows or evacuate home");
    }

    @Test void d3AlarmCryIsWeakerThanDirectHarmAndDoesNotStackOnRelay() {
        AtomicLong clock = new AtomicLong(100L);
        DangerLedger warn = new DangerLedger(clock::get, () -> 50, () -> 50, () -> 50);
        warn.recordCry(HUMAN, SourceKind.HUMAN, 3, 64, 0, 160, false, id -> false);
        assertFalse(warn.offenseOf(HUMAN).active(), "non-harm warning cry must not turn actor into a harmer");
        assertEquals(0, warn.blowsFrom(HUMAN));

        DangerLedger heard = new DangerLedger(clock::get, () -> 50, () -> 50, () -> 50);
        DangerLedger direct = new DangerLedger(clock::get, () -> 50, () -> 50, () -> 50);
        heard.recordCry(HUMAN, SourceKind.HUMAN, 3, 64, 0, 160, true, id -> false);
        direct.recordHarm(HUMAN, SourceKind.HUMAN, 3, 64, 0, true, 0, 64, 0, 0.5f, "struck_kin", false, false, id -> false);
        float firstHeard = heard.offenseOf(HUMAN).strength();
        assertTrue(firstHeard < direct.offenseOf(HUMAN).strength(), "heard cry must be weaker than witnessed harm");
        assertTrue(firstHeard < DangerMath.HAND_REFUSE_FLOOR, "one relayed cry alone must not cross hand-refuse threshold");
        assertTrue(heard.isHeardOnly(HUMAN));

        clock.set(160L);
        heard.recordCry(HUMAN, SourceKind.HUMAN, 3, 64, 0, 160, true, id -> false);
        assertEquals(1, heard.blowsFrom(HUMAN), "re-hearing the same relayed alarm must not stack blows");
        assertTrue(heard.offenseOf(HUMAN).strength() <= firstHeard + 1e-4f, "re-hearing must not amplify strength");
    }

    @Test void d4PointHazardNeverOverwritesActorKindOrFabricatesStruckMe() {
        AtomicLong clock = new AtomicLong(100L);
        DangerLedger mem = new DangerLedger(clock::get, () -> 50, () -> 50, () -> 50);
        mem.recordSighting(HUMAN, SourceKind.HUMAN, 2, 64, 0, 160, id -> false);
        mem.recordPoint(HUMAN, 5, 64, 0, 100, id -> false);
        assertFalse(mem.offenseOf(HUMAN).active(), "point refresh must not invent struck_me harm for an unharmed human");
        assertEquals(0, mem.blowsFrom(HUMAN));
        assertEquals(SourceKind.HUMAN, mem.entryIfActive(HUMAN, id -> false).kind, "point refresh must preserve HUMAN kind");

        mem.recordPoint(POINT, 8, 64, 2, 160, id -> false);
        assertNotNull(mem.pickBest(clock.get(), true, id -> false), "genuine collapse point remains a fleeable hazard");
        assertFalse(mem.offenseOf(POINT).active(), "a point is a place, not a person offense");
        assertEquals(0, mem.blowsFrom(POINT));
    }

    @Test void d6SafeFoodEasesStrengthWithoutResettingLastHarmClock() {
        AtomicLong clock = new AtomicLong(100L);
        DangerLedger mem = new DangerLedger(clock::get, () -> 50, () -> 50, () -> 50);
        mem.recordHarm(HUMAN, SourceKind.HUMAN, 2, 64, 0, true, 0, 64, 0, 1.0f, "struck_me", true, false, id -> false);
        clock.set(700L);
        var before = mem.offenseOf(HUMAN);
        assertEquals(600L, before.sinceHarmTicks());
        mem.easedByFood(HUMAN, DangerMath.SAFE_FOOD_DISTANCE + 1.0);
        var after = mem.offenseOf(HUMAN);
        assertTrue(after.strength() < before.strength(), "safe food must ease strength");
        assertEquals(600L, after.sinceHarmTicks(), "safe food must NOT reset lastHarmAt / restart the alarm clock");
        assertTrue(after.freshness() <= before.freshness() + 1e-4f, "safe food must never re-raise acute freshness");
    }

    @Test void a8QuietPresenceGraduallyEasesNonLethalHumanHarm() {
        AtomicLong clock = new AtomicLong(100L);
        DangerLedger mem = new DangerLedger(clock::get, () -> 50, () -> 50, () -> 50);
        mem.recordHarm(HUMAN, SourceKind.HUMAN, 2, 64, 0, true, 0, 64, 0, 0.5f, "struck_me", true, false, id -> false);
        float start = mem.offenseOf(HUMAN).strength();
        clock.set(600L);
        mem.easedByQuiet(HUMAN, 2000L);
        assertTrue(mem.offenseOf(HUMAN).strength() < start, "quiet time near a harmer must slowly ease distrust");
        assertEquals(500L, mem.offenseOf(HUMAN).sinceHarmTicks(), "quiet easing must not reset lastHarmAt");
    }

    @Test void greetingReflexSeamFollowsLedgerDirectHarmAndLeavesOwnerOut() {
        AtomicLong clock = new AtomicLong(100L);
        DangerLedger mem = new DangerLedger(clock::get, () -> 50, () -> 50, () -> 50);
        mem.recordHarm(HUMAN, SourceKind.HUMAN, 2, 64, 0, true, 0, 64, 0, 0.8f, "struck_me", true, false, id -> false);
        assertTrue(mem.struckMeBy(HUMAN, false), "direct non-owner slap colours the greeting reply");
        assertFalse(mem.struckMeBy(HUMAN, true), "own owner's slap stays with OwnerFear");

        // Still remembered well past the old 30 s (600 tick) window, fading strictly with the ledger.
        clock.set(1600L);
        assertTrue(mem.struckMeBy(HUMAN, false), "greeting still reflects lasting harm past 30 s");
        clock.set(5000L);
        assertFalse(mem.struckMeBy(HUMAN, false), "once faded out of the ledger the greeting clears");

        // Witnessed kin harm or relayed cry does not read as direct struck_me.
        DangerLedger kin = new DangerLedger(clock::get, () -> 50, () -> 50, () -> 50);
        kin.recordHarm(HUMAN, SourceKind.HUMAN, 2, 64, 0, true, 0, 64, 0, 0.8f, "struck_kin", false, false, id -> false);
        assertFalse(kin.struckMeBy(HUMAN, false));
    }

    @Test void nonHarmWarningHasNoHarmAndUsesBriefHide() {
        AtomicLong clock = new AtomicLong(100L);
        DangerLedger mem = new DangerLedger(clock::get, () -> 50, () -> 25, () -> 75);
        assertFalse(mem.hasHarm(null));
        assertEquals(290, mem.hideTicks(null, false, true, false), "boldness=25 with no actor uses brief warning hide");
        mem.recordSighting(HUMAN, SourceKind.HUMAN, 4, 64, 0, 160, id -> false);
        assertFalse(mem.hasHarm(HUMAN), "non-harm sighting/warning must not report harm");
        assertEquals(290, mem.hideTicks(HUMAN, false, true, false), "boldness=25 warning hides 290 ticks");
        mem.recordHarm(HUMAN, SourceKind.HUMAN, 4, 64, 0, true, 4, 64, 0, 1.0f, "struck_me", true, true, id -> false);
        assertTrue(mem.hasHarm(HUMAN), "real blow reports harm");
        assertTrue(mem.hideTicks(HUMAN, false, true, false) >= DangerMath.MIN_HARM_HIDE);
    }
}
