package io.github.longshou.mcyukkuri.motor;

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.motor.geom.Vec;
import io.github.longshou.mcyukkuri.pose.PresentationModels;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

/** Authored clip timing: a clip's own length, loop flag and markers are the server clock, so an action and the drawn clip agree. Read once and kept per clip name; {@code YukkuriAction} stores none of them. */
public final class ClipMarkers {
    /** One clip: its authored length in seconds, whether it loops, its named markers in seconds and, for a braid-key clip, its tuft end per sample
     *  ({@code tip}: t, x, y, z rows flattened, model units). */
    public record Clip(float seconds, boolean loop, Map<String, Float> markers, Map<String, Float> parameters, float[] tip) {
        /** A marker in game ticks, or {@code fallback} when the clip does not author it. */
        public int ticks(String marker, int fallback) {
            Float at = markers.get(marker);
            return at == null ? fallback : Math.max(0, Math.round(at * 20f));
        }

        public int length() { return Math.max(1, Math.round(seconds * 20f)); }

        /** The whole game ticks that cover the clip (rounded up; the float's representation error never adds a tick). */
        public int ceilTicks() { return (int) Math.ceil(seconds * 20.0 - 1e-3); }

        public int ticks(String marker) { return Math.round(markers.get(marker) * 20f); }

        /** The tuft end at {@code at} seconds (model units), linear between the exported samples and held past either end. */
        public Vec tip(float at) {
            int last = tip.length / 4 - 1, i = 0;
            while (i < last && tip[4 * (i + 1)] <= at) i++;
            float q = i == last ? 0 : Math.clamp((at - tip[4 * i]) / (tip[4 * i + 4] - tip[4 * i]), 0, 1);
            int a = 4 * i, b = 4 * Math.min(i + 1, last);
            return new Vec(tip[a + 1] + (tip[b + 1] - tip[a + 1]) * q, tip[a + 2] + (tip[b + 2] - tip[a + 2]) * q, tip[a + 3] + (tip[b + 3] - tip[a + 3]) * q);
        }
    }

    /** A clip the file does not author: one second and no markers, so every {@link Clip#ticks} call uses its fallback. */
    private static final Clip MISSING = new Clip(1f, false, Map.of(), Map.of(), new float[0]);
    private record Data(Map<String, Clip> clips, Map<String, Clip> tipped, Map<String, Clip> byModel) {}
    private static volatile Data data;

    /** The clip authored under {@code clip}, or the {@link #MISSING} default when the data has no such clip. */
    public static Clip of(String clip) { return loaded().clips().getOrDefault(clip == null ? "" : clip, MISSING); }

    /** The clip authored for a specific model, falling back to the shared clip entry. */
    public static Clip of(String model, String clip) {
        if (model != null && clip != null) {
            var hit = loaded().byModel().get(model + "/" + clip);
            if (hit != null) return hit;
        }
        return of(clip);
    }

    /** Whether {@code model} specifically authors {@code clip} in the presentation layers. */
    public static boolean authored(String model, String clip) {
        return model != null && clip != null && loaded().byModel().containsKey(model + "/" + clip);
    }

    /** Whether the data authors {@code clip} at all (otherwise {@link #of} answers the one-second default). */
    public static boolean authored(String clip) { return loaded().clips().containsKey(clip); }

    /** Whether the model {@code model} has its own authored tuft track for {@code clip} (the braid-key clips are authored per model). */
    public static boolean tipped(String model, String clip) { return loaded().tipped().containsKey(model + "/" + clip); }

    public static Clip tuftClip(String model, String clip) { return loaded().tipped().get(model + "/" + clip); }

    private static Data loaded() {
        var loaded = data;
        if (loaded == null) synchronized (ClipMarkers.class) {
            if ((loaded = data) == null) data = loaded = read();
        }
        return loaded;
    }

    private static Data read() {
        var out = new HashMap<String, Clip>();
        var tipped = new HashMap<String, Clip>();
        var byModel = new HashMap<String, Clip>();
        try {
            readLayer("motion_corrections", out, tipped, byModel);
            // The drawn model takes the toilet-contact clips last (YukkuriModelLoader), so they replace same-named corrections here too.
            var toilet = new HashMap<String, Clip>();
            readLayer("toilet_contact", toilet, tipped, byModel);
            out.putAll(toilet);
        } catch (RuntimeException failure) {
            MCYukkuri.LOGGER.warn("[body] clip markers unreadable, using built-in timing: {}", failure.toString());
        }
        // Base clips are authored in the species model rather than in the correction layer.
        readSpeciesClips("reimu", "clips", out);
        readSpeciesClips("remilia", "behavior_clips", out);
        readSpeciesClips("marisa_tsumuri", "clips", out);  // shell_retract is authored only in the tsumuri model
        return new Data(Map.copyOf(out), Map.copyOf(tipped), Map.copyOf(byModel));
    }

    /** Every model's clips of one presentation layer: the first model to author a name keeps it. */
    private static void readLayer(String file, Map<String, Clip> out, Map<String, Clip> tipped, Map<String, Clip> byModel) {
        PresentationModels.each(file, (model, reader) -> {
            reader.beginObject();
            while (reader.hasNext()) {
                if (!reader.nextName().equals("clips")) { reader.skipValue(); continue; }
                reader.beginObject();
                while (reader.hasNext()) {
                    String name = reader.nextName();
                    var clip = clip(reader);
                    byModel.put(model + "/" + name, clip);
                    if (clip.tip().length > 0) tipped.put(model + "/" + name, clip);
                    out.putIfAbsent(name, clip);
                }
                reader.endObject();
            }
            reader.endObject();
        });
    }

    private static void readSpeciesClips(String species, String group, Map<String, Clip> out) {
        try (var stream = ClipMarkers.class.getResourceAsStream("/assets/mcyukkuri/yukkuri/" + species + ".json")) {
            var reader = new JsonReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
            reader.beginObject();
            while (reader.hasNext()) {
                if (!reader.nextName().equals(group)) { reader.skipValue(); continue; }
                reader.beginObject();
                while (reader.hasNext()) { String name = reader.nextName(); out.putIfAbsent(name, clip(reader)); }
                reader.endObject();
            }
            reader.endObject();
        } catch (IOException failure) { throw new java.io.UncheckedIOException(failure); }
    }

    private static Clip clip(JsonReader reader) throws IOException {
        float seconds = 1f;
        boolean loop = false;
        var markers = new HashMap<String, Float>();
        var parameters = new HashMap<String, Float>();
        var tip = new ArrayList<Float>();
        reader.beginObject();
        while (reader.hasNext()) {
            switch (reader.nextName()) {
                case "duration" -> seconds = (float) reader.nextDouble();
                case "loop" -> loop = reader.nextBoolean();
                case "markers" -> {
                    reader.beginObject();
                    while (reader.hasNext()) {
                        String key = reader.nextName();
                        if (reader.peek() == JsonToken.NUMBER) markers.put(key, (float) reader.nextDouble()); else reader.skipValue();
                    }
                    reader.endObject();
                }
                case "parameters" -> {
                    reader.beginObject();
                    while (reader.hasNext()) {
                        String key = reader.nextName();
                        // Structured observation contracts share this object with numeric motion parameters.
                        if (reader.peek() == JsonToken.NUMBER) parameters.put(key, (float) reader.nextDouble()); else reader.skipValue();
                    }
                    reader.endObject();
                }
                case "tip" -> {
                    reader.beginArray();
                    while (reader.hasNext()) {
                        reader.beginArray();
                        while (reader.hasNext()) tip.add((float) reader.nextDouble());
                        reader.endArray();
                    }
                    reader.endArray();
                }
                default -> reader.skipValue();
            }
        }
        reader.endObject();
        var rows = new float[tip.size()];
        for (int i = 0; i < rows.length; i++) rows[i] = tip.get(i);
        return new Clip(seconds, loop, Map.copyOf(markers), Map.copyOf(parameters), rows);
    }

    private ClipMarkers() {}
}
