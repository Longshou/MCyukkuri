package io.github.longshou.mcyukkuri.motor;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.longshou.mcyukkuri.motor.geom.AbilityMath;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Flight is a species capability in {@code body/ability.json}, not a species check in code, and a fledgling's share of
 *  it grows with its practice and fitness. */
class FlightAbilityTest {
    private static final double EPS = 1e-9;

    /** The shipped data is the only source of the capability: the winged hunters have it, the walking species do not. */
    @Test void onlyTheWingedHuntersCarryTheFlightCapability() throws IOException {
        JsonObject modifiers = AbilityTableData.modifiers();
        for (String winged : List.of("remilia", "flandre")) {
            var species = AbilityTableData.species(modifiers, winged);
            assertTrue(species.flag(AbilityModifier.FLIGHT), winged + " cannot learn to fly");
        }
        for (String wingless : List.of("aquatic_marisa", "reimu", "marisa", "chen", "myon")) {
            assertFalse(AbilityTableData.species(modifiers, wingless).flag(AbilityModifier.FLIGHT),
                    wingless + " must not carry flight");
        }
    }

    @Test void aWinglessSpeciesNeverFliesHoweverWellItIsDoing() {
        assertEquals(0, AbilityMath.flightCapability(false, true, 1, 1), EPS);
        assertEquals(0, AbilityMath.flightCapability(false, false, 1, 1), EPS);
    }

    @Test void anAdultAtFullFitnessFliesAsWellAsABodyCan() {
        assertEquals(1, AbilityMath.flightCapability(true, true, 0, 1), EPS);
        assertEquals(.6, AbilityMath.flightCapability(true, true, 0, .6), EPS);
    }

    @Test void aFledglingEarnsItsWingsWithPracticeAndIsAlwaysBehindAnAdult() {
        double bare = AbilityMath.flightCapability(true, false, 0, 1);
        double half = AbilityMath.flightCapability(true, false, .5, 1);
        double ready = AbilityMath.flightCapability(true, false, 1, 1);
        assertEquals(AbilityMath.FLEDGLING_WINGS, bare, EPS);
        assertEquals((AbilityMath.FLEDGLING_WINGS + 1) / 2, half, EPS);
        assertEquals(1, ready, EPS);
        assertTrue(bare < half && half < ready);
        assertEquals(half * .5, AbilityMath.flightCapability(true, false, .5, .5), EPS);
        // Practice is a share, never a count that runs past a whole pair of wings.
        assertEquals(ready, AbilityMath.flightCapability(true, false, 3, 1), EPS);
    }

    /** Reads the same modifier blocks the reload listener reads, without Minecraft's resource manager. */
    private static final class AbilityTableData {
        static JsonObject modifiers() throws IOException {
            try (InputStream file = AbilityTableData.class.getResourceAsStream(
                    "/data/mcyukkuri/body/ability.json")) {
                assertTrue(file != null, "the shipped ability data is missing");
                return JsonParser.parseString(new String(file.readAllBytes(), StandardCharsets.UTF_8))
                        .getAsJsonObject().getAsJsonObject("modifiers");
            }
        }

        static AbilityMath.Multipliers species(JsonObject modifiers, String key) {
            if (!modifiers.has(key)) return AbilityMath.Multipliers.IDENTITY;
            var factors = new TreeMap<String, Double>();
            for (var entry : modifiers.getAsJsonObject(key).entrySet())
                factors.put(entry.getKey(), entry.getValue().getAsDouble());
            return new AbilityMath.Multipliers(Map.copyOf(factors));
        }
    }
}
