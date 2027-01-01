package io.github.longshou.mcyukkuri.pose.cli;

import com.google.gson.*;
import io.github.longshou.mcyukkuri.body.ModelFingerprint;
import io.github.longshou.mcyukkuri.pose.*;
import io.github.longshou.mcyukkuri.pose.check.PoseChecks;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Authored offline pose, using the same splice, sampling, composition, skin and approach to another body as the client. */
final class OfflineModel implements Overlays.Contact {
    private static final Map<String, Template> CACHE = Collections.synchronizedMap(new LinkedHashMap<>(4, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Template> eldest) { return size() > 4; }
    });
    private static final Map<String, JsonObject> VARIANTS = Collections.synchronizedMap(new HashMap<>());
    private record Template(JsonObject data, String id, String fingerprint, Rig.Bone[] bones, float[][] defaults, float[] vertices,
            Skin.Binding[] bindings, int[] features, boolean[] featureBones, int root, Vector3f mouth, List<Integer> floor,
            Map<String, Clips.Clip> clips, java.util.function.ToDoubleFunction<Vector3f> restSkin,
            String[] partNames, int[] partStarts, int[] partCounts) {}
    private final Template template;
    final JsonObject data;
    final String id, fingerprint;
    final Rig.Bone[] bones;
    final float[][] pose, defaults;
    final Matrix4f[] world;
    final Compose compose;
    final float[] vertices;
    final Skin.Binding[] bindings;
    final int[] features;
    final Matrix4f[] featureTransforms;
    private final Matrix4f featureInverse = new Matrix4f();
    final int root;
    final Vector3f mouth, scratch = new Vector3f();
    final List<Integer> floor;

    static JsonObject read(Path path) throws IOException {
        try (var reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) { return JsonParser.parseReader(reader).getAsJsonObject(); }
    }
    private static JsonObject variant(Path assets, String id) throws IOException {
        String key = assets.toAbsolutePath().normalize().toString();
        synchronized (VARIANTS) {
            var living = VARIANTS.get(key + "\0living");
            if (living == null) {
                living = read(assets.resolve("yukkuri_presentation/living.json")).getAsJsonObject("variants");
                VARIANTS.put(key + "\0living", living);
            }
            var v = living.getAsJsonObject(id);
            if (v != null) return v;
            var sub = VARIANTS.get(key + "\0sub");
            if (sub == null) {
                sub = read(assets.resolve("yukkuri_presentation/subspecies.json"));
                VARIANTS.put(key + "\0sub", sub);
            }
            return sub.getAsJsonObject(id);
        }
    }
    private static Template load(Path assets, String id) throws IOException {
        byte[] base = Files.readAllBytes(assets.resolve("yukkuri/" + id + ".json"));
        var hash = ModelFingerprint.of(base);
        var data = JsonParser.parseString(new String(base, StandardCharsets.UTF_8)).getAsJsonObject();
        var chain = new StringBuilder(hash.lf());
        for (String file : PresentationModels.FILES) {
            var revision = PresentationModels.revision(assets, file, id);
            if (revision == null) continue; // A model may have no revision in a resource.
            boolean applied = file.equals("placement_fit") ? Splice.fit(data, revision, hash::matches) : Splice.revision(data, revision);
            if (!applied) throw new IllegalArgumentException("incompatible " + file + " for " + id);
            chain.append('\n').append(file).append('\n').append(revision);
        }
        String fingerprint = ModelFingerprint.of(chain.toString().getBytes(StandardCharsets.UTF_8)).lf();
        var bones = Rig.bones(data.getAsJsonArray("bones"));
        int root = -1;
        for (int i = 0; i < bones.length; i++) if (bones[i].name.equals("root")) { root = i; break; }
        if (root < 0) throw new IllegalArgumentException("missing bone: root");
        var featureBones = new boolean[bones.length];
        var defaults = Rig.values(bones.length);
        var vertices = Rig.floats(data.getAsJsonArray("vertices"));
        var weights = data.getAsJsonArray("weights");
        var bindings = new Skin.Binding[weights.size()];
        var features = new int[weights.size()];
        Arrays.fill(features, -1);
        for (int i = 0; i < bindings.length; i++) { var w = weights.get(i).getAsJsonArray(); bindings[i] = new Skin.Binding(w.get(0).getAsInt(), w.get(1).getAsInt(), w.get(2).getAsFloat()); }
        var floor = new ArrayList<Integer>();
        var parts = data.getAsJsonArray("parts");
        int n = parts.size();
        var partNames = new String[n]; var partStarts = new int[n]; var partCounts = new int[n];
        for (int i = 0; i < n; i++) {
            var p = parts.get(i).getAsJsonObject();
            String name = p.get("name").getAsString();
            int start = p.get("start").getAsInt(), count = p.get("count").getAsInt();
            partNames[i] = name; partStarts[i] = start; partCounts[i] = count;
            if (group(name).equals("body")) for (int v = start; v < start + count; v++) floor.add(v);
            if (p.has("feature_bone")) { int b = p.get("feature_bone").getAsInt(); Arrays.fill(features, start, start + count, b); featureBones[b] = true; }
        }
        var variant = variant(assets, id);
        var mouth = variant == null ? null : new Vector3f(Rig.floats(variant.getAsJsonArray("mouth")));
        var clips = Collections.synchronizedMap(new HashMap<String, Clips.Clip>());
        var idle = Clips.read(data.getAsJsonObject("clips").getAsJsonObject("idle"), bones.length);
        clips.put("idle", idle);
        idle.sample(0, defaults);
        var restSkin = HairSim.skin(vertices, bindings, partNames, partStarts, partCounts);
        return new Template(data, id, fingerprint, bones, defaults, vertices, bindings, features, featureBones, root, mouth, List.copyOf(floor), clips, restSkin, partNames, partStarts, partCounts);
    }
    OfflineModel(Path assets, String id) throws IOException {
        if (!id.matches("[a-z0-9_]+")) throw new IllegalArgumentException("invalid model id");
        String key = assets.toAbsolutePath().normalize().toString() + "\0" + id;
        Template t;
        synchronized (CACHE) { t = CACHE.get(key); }
        if (t == null) {
            t = load(assets, id);
            synchronized (CACHE) { CACHE.put(key, t); }
        }
        template = t;
        this.id = t.id;
        this.data = t.data;
        this.fingerprint = t.fingerprint;
        this.bones = t.bones;
        this.defaults = t.defaults;
        this.vertices = t.vertices;
        this.bindings = t.bindings;
        this.features = t.features;
        this.root = t.root;
        this.mouth = t.mouth;
        this.floor = t.floor;
        featureTransforms = new Matrix4f[bones.length];
        for (int b = 0; b < bones.length; b++) if (t.featureBones[b]) featureTransforms[b] = new Matrix4f();
        pose = Rig.values(bones.length);
        world = Rig.matrices(bones.length);
        compose = new Compose(bones);
    }
    private int bone(String name) { for (int i = 0; i < bones.length; i++) if (bones[i].name.equals(name)) return i; throw new IllegalArgumentException("missing bone: " + name); }
    JsonObject clip(String name) {
        var overrides = data.getAsJsonObject("behavior_clips");
        return overrides != null && overrides.has(name) ? overrides.getAsJsonObject(name) : PoseChecks.obj(data.getAsJsonObject("clips"), name);
    }
    private Clips.Clip readClip(String name) {
        var cached = template.clips.get(name);
        if (cached != null) return cached;
        var parsed = Clips.read(clip(name), bones.length);
        template.clips.put(name, parsed);
        return parsed;
    }
    void sample(String name, float t) { sample(name, t, 1); }
    /** With the share of a motion of two that falls to this one ({@link SkinGap#part}). */
    void sample(String name, float t, float part) {
        for (int i = 0; i < pose.length; i++) System.arraycopy(defaults[i], 0, pose[i], 0, 9);
        var clip = readClip(name);
        SkinGap.sample(ways(clip), clip, t, part, defaults, pose); compose(); updateFeatures();
    }
    private Map<String, Clips.Clip> ways(Clips.Clip clip) {
        var ways = new HashMap<String, Clips.Clip>();
        for (var way : new String[]{clip.pair.still(), clip.pair.lively()}) if (!way.isEmpty()) ways.put(way, readClip(way));
        return ways;
    }
    /** Another body this one does something to: its clip on the same clock, its size and where it stands (model units, degrees). */
    record Tended(OfflineModel body, String clip, float scale, Vector3f at, float yaw) {}
    private SkinGap.Body gapBody;
    private SkinGap.Body gapBody() {
        if (gapBody == null) {
            var skin = new ArrayList<Integer>(); var met = new ArrayList<Integer>();
            for (var raw : data.getAsJsonArray("parts")) {
                var p = raw.getAsJsonObject(); String name = p.get("name").getAsString();
                if (name.contains("body_surface")) { skin.add(p.get("start").getAsInt()); skin.add(p.get("count").getAsInt()); }
                if ((!p.has("anatomy") || p.get("anatomy").getAsString().isEmpty()) && !name.startsWith("face_") && !name.startsWith("puff_")) { met.add(p.get("start").getAsInt()); met.add(p.get("count").getAsInt()); }
            }
            gapBody = SkinGap.body(vertices, skin.stream().mapToInt(Integer::intValue).toArray(), met.stream().mapToInt(Integer::intValue).toArray());
        }
        return gapBody;
    }
    /** Brings this body to the one it tends, as its clip says; how far their skins are apart then (model units, negative: inside each other). */
    float approach(String name, float t, Tended other) {
        var clip = Clips.read(clip(name), bones.length);
        var theirs = new Matrix4f().translate(other.at).rotateY((float) Math.toRadians(other.yaw)).scale(other.scale).mul(other.body.world[other.body.root]);
        SkinGap.approach(pose[root], ways(clip), clip, t, SkinGap.part(1 / other.scale), gapBody(), world[root], other.body.gapBody(), theirs, other.at);
        compose(); updateFeatures();
        return SkinGap.between(gapBody(), world[root], other.body.gapBody(), theirs, new Vector3f(other.at.x, 0, other.at.z).normalize(), 0);
    }
    public void compose() { compose.world(pose, world, -1, 1, null); }
    /** How far a point is off the body of this form at rest. */
    java.util.function.ToDoubleFunction<Vector3f> restSkin() { return template.restSkin; }
    /** The hard things this form wears or lives in, or null. */
    RigidParts rigid() { return RigidParts.of(id, template.partNames, template.partStarts, template.partCounts, bindings, vertices, bones); }
    private void updateFeatures() { Compose.features(bones, world, featureTransforms, featureInverse); }
    Vector3f skin(int index) { var p = new Vector3f(); Skin.base(index, p, scratch, vertices, bindings, world, null, 0, null, features, featureTransforms); return p; }
    public float minimumY() { float min = Float.POSITIVE_INFINITY; for (int i : floor) min = Math.min(min, skin(i).y); return min; }
    public Vector3f mouth() { return world[root].transformPosition(new Vector3f(mouth)); }
    public float restMouthY() { return mouth.y; }
    // Preserve the exact float value through JSON -> double replay, not Float.toString's shorter decimal.
    static JsonArray array(float[] v) { var a = new JsonArray(); for (float x : v) a.add((double) x); return a; }
    static JsonArray matrix(Matrix4f m) { return array(m.get(new float[16])); }
    static String group(String name) {
        if (name.startsWith("braid_lock")) return "braid";
        if (LeashRing.bodySurface(name)) return "body";
        if (name.contains("hair") || name.startsWith("bang") || name.startsWith("back_lock")) return "hair";
        if (name.startsWith("hat_") || name.startsWith("brim_") || name.startsWith("bow_")) return "hat";
        return "other";
    }
    JsonObject meshes(float scale, Vector3f offset) { return meshes(scale, offset, 0); }
    JsonObject meshes(float scale, Vector3f offset, float yaw) {
        var meshes = new JsonObject();
        for (var raw : data.getAsJsonArray("parts")) {
            var part = raw.getAsJsonObject(); String group = group(part.get("name").getAsString());
            if (group.equals("other")) continue;
            if (!meshes.has(group)) { var m = new JsonObject(); m.addProperty("closed", group.equals("body")); m.add("triangles", new JsonArray()); meshes.add(group, m); }
            var ts = meshes.getAsJsonObject(group).getAsJsonArray("triangles");
            int start = part.get("start").getAsInt(), end = start + part.get("count").getAsInt();
            for (int i = start; i < end; i += 3) {
                var tri = new JsonArray(); for (int j = 0; j < 3; j++) { var p = skin(i + j).mul(scale).rotateY((float) Math.toRadians(yaw)).add(offset); tri.add(array(new float[]{p.x, p.y, p.z})); } ts.add(tri);
            }
        }
        return meshes;
    }
    JsonArray rootRing() {
        var points = new ArrayList<Vector3f>();
        for (var raw : data.getAsJsonArray("parts")) {
            var p = raw.getAsJsonObject();
            if (!List.of("braid_lock_root", "braid_lock_root_outer").contains(p.get("name").getAsString())) continue;
            int start = p.get("start").getAsInt(), end = start + p.get("count").getAsInt();
            for (int i = start; i < end; i++) points.add(skin(i));
        }
        var out = new JsonArray();
        if (points.isEmpty()) return out;
        var min = new Vector3f(Float.POSITIVE_INFINITY); var max = new Vector3f(Float.NEGATIVE_INFINITY);
        for (var p : points) { min.min(p); max.max(p); }
        var center = min.add(max).mul(.5f); float radius = 0;
        for (var p : points) radius = Math.max(radius, p.distance(center));
        var region = new JsonObject(); region.add("center", array(new float[]{center.x, center.y, center.z}));
        region.addProperty("radius", (double) radius); region.addProperty("why", "authored braid root ring bounds"); out.add(region); return out;
    }
    JsonObject frame(String clip, double seconds, int index, Tended tended) {
        sample(clip, (float) seconds, tended == null ? 1 : SkinGap.part(1 / tended.scale)); var f = new JsonObject(); var c = clip(clip);
        if (tended != null) { tended.body.sample(tended.clip, (float) seconds, SkinGap.part(tended.scale)); f.addProperty("touch", approach(clip, (float) seconds, tended)); }
        f.addProperty("v", 1); f.addProperty("k", "pose"); f.addProperty("src", "offline"); f.addProperty("run", "offline"); f.addProperty("u", id); f.add("win", JsonNull.INSTANCE); f.addProperty("dim", "offline"); f.addProperty("seq", index);
        f.addProperty("t", Math.floor(seconds * 20)); f.addProperty("pt", seconds * 20 - Math.floor(seconds * 20)); f.addProperty("f", index);
        f.addProperty("model", id); f.addProperty("fp", fingerprint); f.addProperty("clip", clip); f.addProperty("ct", Clips.read(c, bones.length).time((float) seconds));
        f.add("clip_markers", c.has("markers") ? c.get("markers") : new JsonObject()); f.add("markers", new JsonArray()); f.add("phase", JsonNull.INSTANCE);
        f.add("parameters", c.has("parameters") ? c.get("parameters") : new JsonObject());
        f.addProperty("contact", "UPRIGHT"); f.addProperty("yawsrc", "body");
        var forward = world[root].transformDirection(new Vector3f(0, 0, 1));
        f.addProperty("yaw", Math.toDegrees(Math.atan2(forward.x, forward.z))); f.addProperty("transition", false);
        f.add("root", matrix(world[root])); var sup = new JsonObject(); sup.addProperty("kind", "ground"); sup.add("host", JsonNull.INSTANCE); sup.add("frame", matrix(new Matrix4f())); f.add("sup", sup);
        f.add("item", JsonNull.INSTANCE); f.add("water", JsonNull.INSTANCE);
        var matrices = new JsonObject(); for (int i = 0; i < bones.length; i++) matrices.add(bones[i].name, matrix(world[i])); f.add("bones", matrices);
        var skin = new JsonObject(); skin.addProperty("puff", 0); skin.addProperty("belly", 0); skin.addProperty("contraction", 0);
        skin.add("expression", JsonNull.INSTANCE); skin.add("wound", JsonNull.INSTANCE); f.add("skin", skin);
        return f;
    }
}
