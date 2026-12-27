package io.github.longshou.mcyukkuri.body;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.longshou.mcyukkuri.MCYukkuri;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;

/**
 * Reload-listener facade over {@code data/mcyukkuri/yukkuri_body/conditions.json}.
 * Lazy-loads the bundled resource on first read (client, server, or pre-reload) and swaps live on {@code /reload}.
 */
public final class ConditionTable extends SimpleJsonResourceReloadListener {
    public static final String DIRECTORY = "yukkuri_body", FILE = "conditions";
    private static final Gson GSON = new Gson();
    private static volatile ConditionData.Table table;

    public ConditionTable() { super(GSON, DIRECTORY); }

    public static ConditionData.Table current() {
        ConditionData.Table cached = table;
        if (cached != null) return cached;
        synchronized (ConditionTable.class) {
            if (table == null) table = loadBundled();
            return table;
        }
    }

    /** Highest {@code dry_grade} among all bits set in {@code activeMask} (works identically on client and server). */
    public static int dryGrade(int activeMask) {
        if (activeMask == 0) return 0;
        int grade = 0;
        for (ConditionData.Spec spec : current().specs()) {
            if ((activeMask & spec.mask()) != 0) grade = Math.max(grade, spec.dryGrade());
        }
        return grade;
    }

    private static ConditionData.Table loadBundled() {
        try (var stream = ConditionTable.class.getResourceAsStream("/data/mcyukkuri/" + DIRECTORY + "/" + FILE + ".json")) {
            if (stream == null) {
                MCYukkuri.LOGGER.warn("[body] conditions resource missing {}/{}.json; using empty table", DIRECTORY, FILE);
                return ConditionData.Table.EMPTY;
            }
            try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                return ConditionData.parse(GSON.fromJson(reader, JsonObject.class));
            }
        } catch (RuntimeException | java.io.IOException broken) {
            MCYukkuri.LOGGER.warn("[body] bundled conditions table broken {}; using empty table", broken.toString());
            return ConditionData.Table.EMPTY;
        }
    }

    @Override protected void apply(Map<ResourceLocation, JsonElement> files, ResourceManager manager, ProfilerFiller profiler) {
        JsonElement element = files.get(ResourceLocation.fromNamespaceAndPath(MCYukkuri.MOD_ID, FILE));
        if (element == null) {
            MCYukkuri.LOGGER.warn("[body] conditions missing {}/{}.json; keeping bundled table", DIRECTORY, FILE);
            table = loadBundled();
            return;
        }
        try {
            ConditionData.Table parsed = ConditionData.parse(element.getAsJsonObject());
            table = parsed;
            MCYukkuri.LOGGER.info("[body] conditions table loaded count={}", parsed.specs().size());
        } catch (RuntimeException broken) {
            MCYukkuri.LOGGER.warn("[body] conditions table broken {}; keeping previous/bundled table", broken.toString());
            if (table == null) table = loadBundled();
        }
    }
}
