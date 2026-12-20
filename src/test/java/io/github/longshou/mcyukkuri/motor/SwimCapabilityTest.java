package io.github.longshou.mcyukkuri.motor;

import com.google.gson.JsonParser;
import io.github.longshou.mcyukkuri.motor.geom.AbilityMath;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** The swim capability is authored in the ability data: only the aquatic form has it, as it had the aquatic profile flag. */
class SwimCapabilityTest {
    private static AbilityMath.Multipliers authored(String species) {
        var root = JsonParser.parseReader(new InputStreamReader(
                SwimCapabilityTest.class.getResourceAsStream("/data/mcyukkuri/body/ability.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        var modifiers = root.getAsJsonObject("modifiers");
        if (!modifiers.has(species)) return AbilityMath.Multipliers.IDENTITY;
        var factors = new java.util.TreeMap<String, Double>();
        modifiers.getAsJsonObject(species).entrySet().forEach(e -> factors.put(e.getKey(), e.getValue().getAsDouble()));
        return new AbilityMath.Multipliers(factors);
    }

    @Test void onlyTheAquaticFormSwimsOutIntoOpenWater() {
        assertTrue(AbilityModifier.FLAGS.contains(AbilityModifier.SWIM));
        assertTrue(authored("aquatic_marisa").flag(AbilityModifier.SWIM));
        for (var species : new String[] {"marisa", "reimu", "remilia", "flandre", "chen", "myon", "shell_marisa"})
            assertFalse(authored(species).flag(AbilityModifier.SWIM), species);
    }
}
