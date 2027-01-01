package io.github.longshou.mcyukkuri.entity;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.google.gson.JsonParser;
import io.github.longshou.mcyukkuri.entity.presentation.Moments;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Objects;
import org.junit.jupiter.api.Test;

class BehaviorClipTest {
    /** A behaviour's clip is looked up by name at run time; one the enum lacks ends the server on the body's first tick of it. */
    @Test void everyMappedBehaviorHasItsClip() throws IOException {
        var missing = new ArrayList<String>();
        try (var reader = new InputStreamReader(Objects.requireNonNull(Moments.class.getResourceAsStream(
                "/assets/mcyukkuri/yukkuri_presentation/moments.json")), StandardCharsets.UTF_8)) {
            for (var behavior : JsonParser.parseReader(reader).getAsJsonObject().getAsJsonObject("behaviors").keySet()) {
                String clip = Moments.clip(Moments.select("behaviors", behavior, "fallback_idle"));
                if (YukkuriAction.byId(clip).isEmpty()) missing.add(behavior + " -> " + clip);
            }
        }
        assertEquals(java.util.List.of(), missing);
    }
}
