package io.github.longshou.mcyukkuri.pet;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PetWindowWordsTest {
    private static final List<String> LOCALES = List.of("zh_cn", "ja_jp", "en_us");

    private JsonObject lang(String locale) throws IOException {
        try (var reader = new InputStreamReader(getClass().getResourceAsStream("/assets/mcyukkuri/lang/" + locale + ".json"),
                StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }

    @Test
    void everyReasonForAGreyedLessonHasItsWords() throws IOException {
        for (String locale : LOCALES) {
            var lang = lang(locale);
            for (var obstacle : PetLessons.Obstacle.values())
                assertTrue(lang.has("window.mcyukkuri.unready." + obstacle.key()), locale + " " + obstacle);
            assertTrue(lang.has("window.mcyukkuri.unready.far"), locale);
        }
    }

    @Test
    void theExamNamesAThingWithTheWordTheWheelAndTheSkillsUse() throws IOException {
        var same = Map.of("come", "wheel.mcyukkuri.label.cmd_come", "stay", "wheel.mcyukkuri.label.cmd_stay",
                "count", "pet.mcyukkuri.skill.counting", "point", "pet.mcyukkuri.skill.read_hand",
                "snack", "pet.mcyukkuri.skill.wait", "manners", "pet.mcyukkuri.skill.greeting");
        for (String locale : LOCALES) {
            var lang = lang(locale);
            for (var entry : same.entrySet())
                assertEquals(lang.get(entry.getValue()).getAsString(), lang.get("exam.mcyukkuri.item." + entry.getKey()).getAsString(),
                        locale + " " + entry.getKey());
        }
    }
}
