package io.github.longshou.mcyukkuri.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.entity.YukkuriView;
import io.github.longshou.mcyukkuri.entity.presentation.StateOverrides;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.server.packs.resources.ResourceManager;
import org.slf4j.LoggerFactory;

/** Client-only frame clock with per-frame durations; the synchronized expression remains the authored face id. */
final class FaceLibrary {
    private record Anim(int[] ticks, String[] frames, int cycle, boolean holdLast) {}

    private static Map<String, Set<String>> selectable;
    private static Map<String, Anim> animations;
    private static Map<String, String> labels;
    private static Set<String> openMouth;
    private static Map<String, String> marks;

    static JsonObject reload(ResourceManager manager) {
        try (var reader = manager.getResourceOrThrow(MCYukkuri.id("yukkuri_presentation/face_library.json")).openAsReader()) {
            var library = JsonParser.parseReader(reader).getAsJsonObject();
            var models = library.getAsJsonObject("models");
            var faces = new HashMap<String, Set<String>>();
            for (var model : models.entrySet()) {
                var ids = new HashSet<String>();
                for (var face : model.getValue().getAsJsonObject().getAsJsonArray("selectable")) ids.add(face.getAsString());
                faces.put(model.getKey(), ids);
            }
            var parsedAnims = new HashMap<String, Anim>();
            for (var animation : library.getAsJsonObject("animations").entrySet()) {
                var spec = animation.getValue().getAsJsonObject();
                var tickJson = spec.getAsJsonArray("frame_ticks");
                int[] ticks = new int[tickJson.size()];
                int cycle = 0;
                for (int i = 0; i < ticks.length; i++) {
                    int duration = tickJson.get(i).getAsInt();
                    ticks[i] = duration;
                    cycle += duration;
                }
                var frameJson = spec.getAsJsonArray("frames");
                String[] frames = new String[frameJson.size()];
                for (int i = 0; i < frames.length; i++) frames[i] = frameJson.get(i).getAsString();
                parsedAnims.put(animation.getKey(), new Anim(ticks, frames, cycle, spec.has("hold_last")));
            }
            var names = new HashMap<String, String>();
            for (var label : library.getAsJsonObject("labels").entrySet()) {
                var pair = label.getValue().getAsJsonArray();
                names.put(label.getKey(), pair.get(0).getAsString() + " · " + pair.get(1).getAsString());
            }
            var open = new HashSet<String>();
            for (var face : library.getAsJsonArray("open_mouth")) open.add(face.getAsString());
            var kept = new HashMap<String, String>();
            for (var mark : library.getAsJsonObject("marks").entrySet()) kept.put(mark.getKey(), mark.getValue().getAsString());
            openMouth = open;
            marks = kept;
            selectable = faces;
            animations = parsedAnims;
            labels = names;
            return models;
        } catch (IOException error) { throw new UncheckedIOException("Cannot load face library", error); }
    }

    /** Faces one form can wear, for the menu's picker. */
    static Set<String> selectable(String asset) { return selectable.get(asset); }

    /** `组 · 名` for a face with a preset; a legacy face keeps its raw id. */
    static String label(String face) { return labels.getOrDefault(face, face); }

    /** Faces whose open mouth cannot coexist with an item held in the mouth (registry `open_mouth`). */
    static boolean openMouth(String face) { return openMouth.contains(face); }

    /** The symbol a face keeps at the temple (registry `mark`), "" without one; the stare of a hunter at its prey is no anger. */
    static String mark(YukkuriView entity, String face) {
        return entity.getVariant().isPredator() && face.equals(StateOverrides.activity("hunt.stare")) ? "" : marks.getOrDefault(face, "");
    }

    static String expression(YukkuriView entity, String expression) {
        if (!selectable.get(entity.assetId()).contains(expression)) {
            LoggerFactory.getLogger(FaceLibrary.class).error("Unknown face id {} on {}", expression, entity.assetId());
            throw new IllegalArgumentException("Unknown face id: " + expression);
        }
        var animation = animations.get(expression);
        if (animation != null) {
            // One duration per frame (e.g. a long welling hold, then a short running drop).
            long now = entity.level().getGameTime();
            long tick = animation.holdLast
                    ? Math.min(now - entity.getExpressionStartTick(), animation.cycle - 1)
                    : now % animation.cycle;
            int frame = 0;
            while (tick >= animation.ticks[frame]) tick -= animation.ticks[frame++];
            expression = animation.frames[frame];
        }
        return expression;
    }

    private FaceLibrary() {}
}
