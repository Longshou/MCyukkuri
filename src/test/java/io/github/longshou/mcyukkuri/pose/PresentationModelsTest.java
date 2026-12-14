package io.github.longshou.mcyukkuri.pose;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PresentationModelsTest {
    private static final String ROOT = "/assets/mcyukkuri/yukkuri_presentation/";

    private static JsonObject whole(String file) throws Exception {
        try (var stream = PresentationModelsTest.class.getResourceAsStream(ROOT + file + ".json")) {
            assertNotNull(stream, file);
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    @Test void revisionMatchesTheWholeFileParseForEachLayer() throws Exception {
        var models = Map.of("placement_fit", "reimu", "motion_corrections", "marisa", "house_ecology", "house_reimu",
                "toilet_contact", "reimu", "face_library", "reimu");
        for (String file : PresentationModels.FILES) {
            String model = models.get(file);
            String expected = whole(file).getAsJsonObject("models").getAsJsonObject(model).toString();
            assertEquals(expected, PresentationModels.revision(file, model).toString(), file + "/" + model);
            assertNull(PresentationModels.revision(file, "no_such_model"));
        }
        var assets = Path.of("src/main/resources/assets/mcyukkuri");
        assertEquals(PresentationModels.revision("house_ecology", "house_marisa").toString(),
                PresentationModels.revision(assets, "house_ecology", "house_marisa").toString());
        assertNull(PresentationModels.revision(assets, "house_ecology", "reimu"));
    }

    @Test void eachStreamsEveryModelValueLikeTheWholeFile() throws Exception {
        String file = "toilet_contact";
        var expected = new HashMap<String, String>();
        for (var entry : whole(file).getAsJsonObject("models").entrySet()) expected.put(entry.getKey(), entry.getValue().toString());
        var actual = new HashMap<String, String>();
        PresentationModels.each(file, (model, reader) -> actual.put(model, JsonParser.parseReader(reader).toString()));
        assertEquals(expected, actual);
    }

    @Test void fieldReadsATopLevelContractWithoutTheModels() throws Exception {
        String stool = whole("toilet_contact").get("stool").toString();
        assertEquals(stool, PresentationModels.field("toilet_contact", "stool").toString());
        assertNull(PresentationModels.field("toilet_contact", "no_such_field"));
    }
}
