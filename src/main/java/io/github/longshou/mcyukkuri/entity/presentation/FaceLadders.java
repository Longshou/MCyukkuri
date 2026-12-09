package io.github.longshou.mcyukkuri.entity.presentation;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * The face ladders and the rungs of the faces, as data: the {@code ladders} of {@code presentation/transitions.json} (calming chains, the
 * gate's rungs and floors, the course stages, scolds and hunger) and the {@code family}/{@code rung} of the registry faces, both exported
 * into {@code presentation_fit.json}. {@link FaceMood}, {@link FaceGate}, the emotion course and the hunger face read them here and
 * write no face table of their own. Pure: no entity types.
 */
public final class FaceLadders {
    private FaceLadders() {}

    private static final JsonObject ROOT = read();
    private static final JsonObject LADDERS = ROOT.getAsJsonObject("ladders");
    private static final JsonObject RUNGS = ROOT.getAsJsonObject("rungs");

    private static JsonObject read() {
        try (var stream = FaceLadders.class.getResourceAsStream("/assets/mcyukkuri/yukkuri_presentation/presentation_fit.json")) {
            if (stream == null) throw new IllegalStateException("Missing presentation_fit.json (scripts/export_moments.py)");
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
    }

    /** The registry family of a face off the plain rung (or the mixed face); null for every other face. */
    public static String family(String face) {
        var row = RUNGS.getAsJsonArray(face);
        return row == null ? null : row.get(0).getAsString();
    }

    /** The rung of a face on the one scale of how good it looks to feel, -1 (a wail) to 1 (beaming); a face not listed is plain (0). */
    public static float rung(String face) {
        var row = RUNGS.getAsJsonArray(face);
        return row == null ? 0f : row.get(1).getAsFloat();
    }

    /** A ladder node of {@code transitions.json}. */
    public static JsonElement node(String name) {
        var node = LADDERS.get(name);
        if (node == null) throw new IllegalStateException("No face ladder " + name);
        return node;
    }

    public static JsonObject object(String name) { return node(name).getAsJsonObject(); }

    /** A ladder that is a list of faces. */
    public static List<String> list(String name) { return strings(node(name).getAsJsonArray()); }

    /** A single face a ladder names. */
    public static String face(String name) { return node(name).getAsString(); }

    public static List<String> strings(JsonArray array) {
        var out = new ArrayList<String>();
        for (var item : array) out.add(item.getAsString());
        return List.copyOf(out);
    }
}
