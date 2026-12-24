package io.github.longshou.mcyukkuri.motor.geom;

import com.google.gson.JsonArray;
import com.google.gson.JsonPrimitive;
import java.util.HashMap;
import java.util.Map;

/**
 * The measured shape of one body model (body_geometry.json, every model alike), in model units with the feet at zero and the face
 * toward -z. A form is only another shape: where a place of the standard body lies on this one is asked with {@link #at}, and which
 * locks it was grown with to reach with is asked here, never by the form's name.
 */
public record BodyShape(double halfWidth, double height, double front, double back, Vec outlet, boolean leftLock, boolean rightLock) {
    private static final Map<String, BodyShape> ALL = read();
    private static final BodyShape STANDARD = of("reimu");

    /** The shape of this body model. */
    public static BodyShape of(String model) {
        var shape = ALL.get(model);
        if (shape == null) throw new IllegalArgumentException("body_geometry.json: no body " + model);
        return shape;
    }

    /** Where a place measured on the standard body lies on this one, each half of an axis stretched to this body's own reach. */
    public Vec at(double x, double y, double z) {
        return new Vec(x * (halfWidth / STANDARD.halfWidth), y * (height / STANDARD.height),
                z * (z < 0 ? front / STANDARD.front : back / STANDARD.back));
    }

    private static Map<String, BodyShape> read() {
        var shapes = new HashMap<String, BodyShape>();
        for (var entry : GeometryJson.read("yukkuri_presentation/body_geometry.json").data().getAsJsonObject("variants").entrySet()) {
            var body = entry.getValue().getAsJsonObject();
            var bounds = body.getAsJsonArray("bounds");
            JsonArray x = bounds.get(0).getAsJsonArray(), z = bounds.get(2).getAsJsonArray(), outlet = body.getAsJsonArray("outlet"),
                    locks = body.getAsJsonArray("locks");
            shapes.put(entry.getKey(), new BodyShape((x.get(1).getAsDouble() - x.get(0).getAsDouble()) / 2, body.get("height").getAsDouble(),
                    -z.get(0).getAsDouble(), z.get(1).getAsDouble(),
                    new Vec(outlet.get(0).getAsDouble(), outlet.get(1).getAsDouble(), outlet.get(2).getAsDouble()),
                    locks.contains(new JsonPrimitive("left")), locks.contains(new JsonPrimitive("right"))));
        }
        return Map.copyOf(shapes);
    }
}
