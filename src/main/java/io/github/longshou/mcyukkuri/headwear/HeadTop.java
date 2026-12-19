package io.github.longshou.mcyukkuri.headwear;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.body.WoundPlacement;
import io.github.longshou.mcyukkuri.family.PregnancyAttachments;
import io.github.longshou.mcyukkuri.pose.LipGrip;
import io.github.longshou.mcyukkuri.pose.Rig;
import io.github.longshou.mcyukkuri.subspecies.SubspeciesLife;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * The space a body takes with what it wears, measured on the geometry the client draws, at rest pose:
 * <ul><li>its own hat or ribbon: the worn accessory export (feet at zero), its rise above the crown grown with the hat's own
 * scale ({@link HatScale}, which carries the aquatic hat's multiplier);</li>
 * <li>junk headwear: the junk prop placed by its authored seat for this form ({@link WornSeat}, the same matrix YukkuriModel
 * applies on the features frame, which is the model frame at rest), grown with the body only.</li></ul>
 * Shelters admit a body only when this fits their interior.
 */
public final class HeadTop {
    /** Model height of every selected body export (body_geometry.json); accessory exports share its feet origin. */
    private static final double BODY_UNITS = 9.6;
    private static final Map<String, JsonObject> PROPS = new ConcurrentHashMap<>();
    private static final Map<String, double[]> EXTENT = new ConcurrentHashMap<>();
    private static final Map<String, float[]> MESH = new ConcurrentHashMap<>();

    /** Blocks from the feet to the highest worn point. */
    public static double height(YukkuriEntity y) {
        var worn = worn(y);
        return worn == null ? y.getBbHeight() : Math.max(y.getBbHeight(), worn[1]);
    }

    /**
     * Blocks from the body's vertical axis to the farthest point of the body or its headwear, whatever way it turns: a brim
     * wider than it is deep sweeps this circle as the body walks in sideways or turns on its spot.
     */
    public static double reach(YukkuriEntity y) {
        var worn = worn(y);
        return worn == null ? y.getBbWidth() / 2 : Math.max(y.getBbWidth() / 2, worn[0]);
    }

    /** Lowest worn vertex above the feet, including a brim or ribbon that hangs below the crown. */
    public static double brimBottom(YukkuriEntity y) {
        var worn = worn(y);
        return worn == null ? y.getBbHeight() : worn[2];
    }

    /** Horizontal reach from the body axis and top (blocks above the feet) of the worn piece, or null for a bare head. */
    private static double[] worn(YukkuriEntity y) {
        double body = y.growthScale() * y.getScale();
        String asset = SubspeciesLife.assetId(y.getVariant(), y.subspeciesFlags());
        var junk = y.life().custody().junk();
        if (junk != null) {
            var e = EXTENT.computeIfAbsent("junk_" + junk.id() + "@" + asset, key -> seated("junk_" + junk.id(), asset));
            // A full belly lifts the crown with everything on it (crownLift): measure from the real body top.
            return new double[]{e[0] * body, y.getBbHeight() + (e[1] - BODY_UNITS / 16) * body,
                    y.getBbHeight() + (e[2] - BODY_UNITS / 16) * body};
        }
        if (!wearsAccessoryExport(y)) return null;
        var e = EXTENT.computeIfAbsent("accessory_" + asset, HeadTop::accessory);
        double hat = HatScale.of(y.growthScale(), y.subspeciesFlags()) * y.getScale();
        return new double[]{e[0] * hat, y.getBbHeight() + Math.max(0, e[1] - BODY_UNITS / 16) * hat,
                y.getBbHeight() + (e[2] - BODY_UNITS / 16) * hat};
    }

    /** A house body's hat is part of its own body mesh (no separate accessory export), so it adds no worn extent. */
    private static boolean wearsAccessoryExport(YukkuriEntity y) { return y.life().hasAccessory() && !y.profile().houseBody(); }

    /** The junk prop's vertices through its seat for this form: reach from the body axis and top, in blocks at body scale 1. */
    private static double[] seated(String prop, String asset) {
        var data = prop(prop);
        var anchors = data.getAsJsonObject("anchors");
        if (anchors == null || !anchors.has(asset)) throw new IllegalStateException("No worn seat for " + prop + " on " + asset);
        return extent(data, WornSeat.read(anchors.getAsJsonObject(asset)).matrix());
    }

    /** The worn accessory export (feet origin, scale 1) as it is: reach from the body axis and top in blocks. */
    private static double[] accessory(String prop) { return extent(prop(prop), new Matrix4f()); }

    private static double[] extent(JsonObject data, Matrix4f place) {
        var v = data.getAsJsonArray("vertices");
        double reach = 0, top = -Double.MAX_VALUE, bottom = Double.MAX_VALUE;
        var p = new Vector3f();
        for (int i = 0; i + 2 < v.size(); i += 8) {
            place.transformPosition(p.set(v.get(i).getAsFloat() / 16, v.get(i + 1).getAsFloat() / 16, v.get(i + 2).getAsFloat() / 16));
            reach = Math.max(reach, Math.hypot(p.x, p.z)); top = Math.max(top, p.y);
            bottom = Math.min(bottom, p.y);
        }
        return new double[]{reach, top, bottom};
    }

    /** The worn triangles at the actual action pose, in blocks relative to the feet. */
    private static Vector3f[] posed(YukkuriEntity y, Matrix4f root, float yaw) {
        String asset = y.assetId();
        var junk = y.life().custody().junk();
        if (junk == null && !wearsAccessoryExport(y)) return new Vector3f[0];
        String name = junk == null ? "accessory_" + asset : "junk_" + junk.id();
        var points = MESH.computeIfAbsent(name, key -> Rig.floats(prop(key).getAsJsonArray("vertices")));
        var toModel = junk == null ? new Matrix4f().scale(HatScale.of(y.growthScale(), y.subspeciesFlags()) / y.growthScale())
                : new Matrix4f().scale(16).mul(WornSeat.read(prop(name).getAsJsonObject("anchors").getAsJsonObject(asset)).matrix())
                        .scale(1f / 16);
        var transform = new Matrix4f().rotateY((float) Math.toRadians(y.bodyYaw() - yaw))
                .mul(WoundPlacement.transform(y)).mul(root)
                .translate(PregnancyAttachments.crownLift(asset, y.livePregnancyProgress(), null)).mul(toModel);
        var mesh = new Vector3f[points.length / 8];
        for (int i = 0; i < mesh.length; i++)
            mesh[i] = transform.transformPosition(new Vector3f(points[i * 8], points[i * 8 + 1], points[i * 8 + 2]));
        return mesh;
    }

    /** A sheet can touch the baby's worn brim where it meets the back without having to pass through the hat. */
    public static Vec3 nearestWornPoint(YukkuriEntity y, Vec3 point) {
        var mesh = posed(y, WoundPlacement.posedRoot(y), y.bodyYaw());
        return mesh.length == 0 ? null : y.position().add(new Vec3(LipGrip.closestPoint(mesh, point.subtract(y.position()).toVector3f())));
    }

    /** Checks every posed worn triangle's bounds against actual overhead collision, keeping thin brim and tall crown separate. */
    public static boolean clearsOverhead(YukkuriEntity y, Vec3 feet, float yaw, Matrix4f root) {
        var mesh = posed(y, root, yaw);
        if (mesh.length == 0) return true;
        var low = new Vector3f(mesh[0]);
        var high = new Vector3f(mesh[0]);
        for (var point : mesh) { low.min(point); high.max(point); }
        var bounds = new AABB(new Vec3(low).add(feet), new Vec3(high).add(feet));
        for (var shape : y.level().getBlockCollisions(y, bounds)) for (var block : shape.toAabbs()) {
            // The supported body stand and wall-yield presentation own the side wall below this level.
            if (block.minY < feet.y + y.getBbHeight()) continue;
            for (int i = 0; i < mesh.length; i += 3) {
                low.set(mesh[i]).min(mesh[i + 1]).min(mesh[i + 2]);
                high.set(mesh[i]).max(mesh[i + 1]).max(mesh[i + 2]);
                if (block.intersects(low.x + feet.x, low.y + feet.y, low.z + feet.z,
                        high.x + feet.x, high.y + feet.y, high.z + feet.z)) return false;
            }
        }
        return true;
    }

    private static JsonObject prop(String prop) {
        return PROPS.computeIfAbsent(prop, name -> {
            try (var stream = HeadTop.class.getResourceAsStream("/assets/mcyukkuri/yukkuri_props/" + name + ".json")) {
                if (stream == null) throw new IllegalStateException("Missing worn prop export " + name);
                return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            } catch (IOException error) { throw new UncheckedIOException(error); }
        });
    }

    private HeadTop() {}
}
