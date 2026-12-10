package io.github.longshou.mcyukkuri.motor;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.longshou.mcyukkuri.motor.geom.AbilityMath;
import io.github.longshou.mcyukkuri.motor.geom.Gait;
import io.github.longshou.mcyukkuri.motor.geom.OutingPace;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The shipped ability data slows aquatic Marisa's land walk to 0.8 of a terrestrial body's, in what the body reads and in the
 *  ground it really covers (PD-08, user 2026-12-11: 「速度太快，应该是陆生种的 0.8 倍速左右」). */
class AquaticWalkSpeedTest {
    private static final double EPS = 1e-9;
    private static final String AQUATIC = "aquatic_marisa", TERRESTRIAL = "marisa";

    @Test void shippedDataGivesAquaticMarisaItsSlowerLandWalk() throws IOException {
        JsonObject modifiers = shippedModifiers();
        assertEquals(.8, species(modifiers, AQUATIC).factor("walk_speed"), EPS);
        assertEquals(1, species(modifiers, TERRESTRIAL).factor("walk_speed"), EPS, "a terrestrial body keeps its walk");
    }

    @Test void aquaticWalkSpeedReadsEightyPercentOfTerrestrial() throws IOException {
        JsonObject modifiers = shippedModifiers();
        var coefficients = AbilityMath.Coefficients.DEFAULTS;
        double aquatic = AbilityMath.compute(AbilityMath.Inputs.ADULT, coefficients, species(modifiers, AQUATIC)).walkSpeed();
        double terrestrial = AbilityMath.compute(AbilityMath.Inputs.ADULT, coefficients, species(modifiers, TERRESTRIAL)).walkSpeed();
        assertEquals(.8, aquatic / terrestrial, 1e-6);
    }

    @Test void aquaticGroundTravelIsEightyPercentOfTerrestrialAtEveryRequest() throws IOException {
        double factor = species(shippedModifiers(), AQUATIC).factor("walk_speed");
        double attribute = Gait.GROUND_ATTRIBUTE;
        // The species factor is the ground paceFactor BodyAbility.groundModifier hands Gait.groundControl.
        assertEquals(1, Gait.groundControl(attribute, 1) / attribute, EPS, "a terrestrial body keeps its walk");
        for (double request : new double[]{1, 1.15}) {
            double terrestrial = groundSpeed(attribute,
                    Gait.groundControl(attribute * request, 1) / attribute);
            double aquatic = groundSpeed(attribute,
                    Gait.groundControl(attribute * request, factor) / attribute);
            assertEquals(.8, aquatic / terrestrial, 1e-6, "request " + request);
        }
        assertTrue(Gait.groundControl(attribute * 1.15, 1) > Gait.groundControl(attribute, 1),
                "a stronger request still means a faster body");
    }

    /** Blocks a second at a control modifier, the law vanilla consumes. */
    private static double groundSpeed(double attribute, double modifier) {
        return OutingPace.groundSpeedPerSecond(attribute, modifier);
    }

    private static JsonObject shippedModifiers() throws IOException {
        try (InputStream file = AquaticWalkSpeedTest.class.getResourceAsStream(
                "/data/mcyukkuri/body/ability.json")) {
            assertTrue(file != null, "the shipped ability data is missing");
            return JsonParser.parseString(new String(file.readAllBytes(), StandardCharsets.UTF_8))
                    .getAsJsonObject().getAsJsonObject("modifiers");
        }
    }

    private static AbilityMath.Multipliers species(JsonObject modifiers, String key) {
        if (!modifiers.has(key)) return AbilityMath.Multipliers.IDENTITY;
        var factors = new TreeMap<String, Double>();
        for (var entry : modifiers.getAsJsonObject(key).entrySet())
            factors.put(entry.getKey(), entry.getValue().getAsDouble());
        return new AbilityMath.Multipliers(Map.copyOf(factors));
    }
}
