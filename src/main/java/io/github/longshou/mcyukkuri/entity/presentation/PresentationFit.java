package io.github.longshou.mcyukkuri.entity.presentation;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Whether a shown face or clip fits the body showing it, read from {@code presentation_fit.json} (exported from the vocabulary
 * {@code presentation/emotions.json}, the transition rules {@code presentation/transitions.json}, the faces' tags and intensity and the
 * clips' fit classes). It only names misfits for the {@code [presentation] fit} trace; nothing here changes what is shown (a later
 * package switches enforcement on per family). Pure: the arbiter owns one {@link Watch} per body and logs what it returns.
 */
public final class PresentationFit {
    /** A classified face: its family, meaning tags, intensity (0-4) and the forms or stage it is exclusive to (null: any). */
    public record Face(String family, List<String> tags, int intensity, Set<String> forms, String stage) {}

    /** A classified clip: the feelings its body motion carries (family to tags, "*" any tag), their intensity range, the highest
     *  intensity any feeling may ride on it (-1: none), the ticks before a one-shot gesture may repeat, its own body situation and
     *  the forms or stage it is exclusive to. */
    public record Clip(String fit, Map<String, Set<String>> families, int low, int high, int carry, int repeat, String situation,
                       Set<String> forms, String stage) {}

    /** The whole table. {@code minHold} is indexed by intensity; {@code course} maps an emotion course stage to the highest intensity
     *  a face of the opposite pole may show then (-1: none); {@code cites} names the docs/PERFORMANCE_RULES.md entry of each reason. */
    public record Rules(Map<String, Face> faces, Map<String, String> situations, Map<String, Clip> clips, Map<String, String> tagFamily,
                        Map<String, Set<String>> tagFits, Map<String, String> entries, Map<String, String> poles, Set<String> sudden,
                        int[] minHold, int riseInto, int riseFrom, int riseWindow, int crossFrom, int crossWindow, int bridgeMax,
                        int bridgeHold, Map<String, String> courseKinds, Map<String, Integer> course, Map<String, String> cites) {
        boolean sudden(Face face) { return face.tags.stream().anyMatch(sudden::contains); }
        /** The pole of a face's family (transitions.json places every family). */
        String pole(Face face) { return poles.get(face.family); }
    }

    /** One finding: a stable key for the rate limit and the text of the log line. */
    public record Misfit(String key, String text) {}

    /** The log text of a finding with the rule entry its reason checks: {@code reason=cross rule=T1 face=...}. */
    public static String line(Rules r, Misfit misfit) {
        String reason = misfit.text().substring("reason=".length(), misfit.text().indexOf(' '));
        return "reason=" + reason + " rule=" + r.cites().get(reason) + misfit.text().substring(misfit.text().indexOf(' '));
    }

    public static final Rules RULES = read();

    private PresentationFit() {}

    /** Whether a face may ride on a clip: its family carries one of the face's tags at its intensity, the face is the clip's own
     *  situation, or the clip lets a feeling of this intensity ride on it. */
    public static boolean fits(Rules r, String faceId, Face face, Clip clip) {
        if (clip.situation != null && clip.situation.equals(r.situations.get(faceId))) return true;
        if (face.intensity >= clip.low && face.intensity <= clip.high)
            for (String tag : face.tags) {
                Set<String> allowed = clip.families.get(r.tagFamily.get(tag));
                if (allowed != null && (allowed.contains("*") || allowed.contains(tag))) return true;
            }
        return face.intensity <= clip.carry;
    }

    /**
     * What a performance entry selects against its own cause and the body: the opening face carries no tag that fits the entry's
     * cause (a cry for a lane given way), or the face or clip is exclusive to other forms or another stage.
     */
    public static List<Misfit> entry(Rules r, String semantic, String row, String faceId, String clipId, String form, boolean adult) {
        var out = new ArrayList<Misfit>();
        Face face = r.faces.get(faceId);
        String cause = r.entries.get(semantic);
        if (face != null && cause != null && face.tags.stream().noneMatch(t -> r.tagFits.get(t).contains(cause)))
            out.add(new Misfit("cause:" + semantic, "reason=cause semantic=" + semantic + " row=" + row + " face=" + faceId
                    + " cause=" + cause + " tags=" + face.tags));
        out.addAll(scope(face, faceId, "face", form, adult));
        Clip clip = r.clips.get(clipId);
        if (clip != null) out.addAll(scope(clip.forms, clip.stage, clipId, "clip", form, adult));
        return out;
    }

    private static List<Misfit> scope(Face face, String id, String kind, String form, boolean adult) {
        return face == null ? List.of() : scope(face.forms, face.stage, id, kind, form, adult);
    }

    private static List<Misfit> scope(Set<String> forms, String stage, String id, String kind, String form, boolean adult) {
        var out = new ArrayList<Misfit>(1);
        if (forms != null && !forms.contains(form))
            out.add(new Misfit("scope:" + id, "reason=scope " + kind + "=" + id + " form=" + form + " allowed=" + forms));
        if (stage != null && stage.equals("adult") != adult)
            out.add(new Misfit("scope:" + id, "reason=scope " + kind + "=" + id + " stage=" + (adult ? "adult" : "young") + " allowed=" + stage));
        return out;
    }

    /**
     * One body's recent faces and clips. {@link #observe} is called with what the body shows each tick; it answers only when the face
     * or the clip (or a restart of the clip) changed, so a held face is judged once.
     */
    public static final class Watch {
        private record Shown(String id, Face face, long since) {}
        private static final int KEEP = 8;
        /** Newest first; the faces shown within the longest rule window. */
        private final ArrayDeque<Shown> recent = new ArrayDeque<>();
        private String face, clip;
        private long clipStart = Long.MIN_VALUE;
        /** The last start of each clip that must not repeat soon. */
        private final Map<String, Long> starts = new HashMap<>();

        /**
         * The misfits of what changed: {@code course} and {@code stage} are the body's emotion course (null or NONE: none runs),
         * {@code clipStart} the tick the clip last started (a restart of the same clip counts as a new play).
         */
        public List<Misfit> observe(Rules r, String faceId, String clipId, long clipStart, String form, boolean adult, String course,
                                    String stage, long now) {
            boolean newFace = !faceId.equals(face), newClip = !clipId.equals(clip) || clipStart != this.clipStart;
            if (!newFace && !newClip) return List.of();
            var out = new ArrayList<Misfit>();
            Face shown = r.faces.get(faceId);
            Clip playing = r.clips.get(clipId);
            if (newFace && shown != null) {
                out.addAll(scope(shown, faceId, "face", form, adult));
                out.addAll(course(r, faceId, shown, course, stage));
                out.addAll(transition(r, faceId, shown, now));
            }
            if (newClip && playing != null) {
                out.addAll(scope(playing.forms, playing.stage, clipId, "clip", form, adult));
                if (playing.repeat > 0) {
                    Long last = starts.put(clipId, clipStart);
                    if (last != null && clipStart - last < playing.repeat)
                        out.add(new Misfit("repeat:" + clipId, "reason=repeat clip=" + clipId + " again_after=" + (clipStart - last)
                                + " min=" + playing.repeat));
                }
            }
            if (shown != null && playing != null && !fits(r, faceId, shown, playing))
                out.add(new Misfit("clip:" + faceId + "/" + clipId, "reason=clip face=" + faceId + " clip=" + clipId + " fit=" + playing.fit
                        + " family=" + shown.family + " intensity=" + shown.intensity));
            if (newFace) {
                recent.addFirst(new Shown(faceId, shown, now));
                long window = Math.max(r.riseWindow, r.crossWindow);
                while (recent.size() > KEEP || recent.size() > 1 && now - recent.peekLast().since > window) recent.removeLast();
            }
            face = faceId;
            clip = clipId;
            this.clipStart = clipStart;
            return out;
        }

        private static List<Misfit> course(Rules r, String id, Face face, String course, String stage) {
            if (course == null || stage == null || !r.course.containsKey(stage)) return List.of();
            String family = r.courseKinds.get(course);
            String pole = r.poles.get(family), own = r.pole(face);
            boolean opposite = pole.equals("positive") && own.equals("negative") || pole.equals("negative") && own.equals("positive");
            int most = r.course.get(stage);
            if (!opposite || face.intensity <= most) return List.of();
            return List.of(new Misfit("course:" + id, "reason=course face=" + id + " family=" + face.family + " intensity=" + face.intensity
                    + " course=" + course + " stage=" + stage + " max=" + most));
        }

        /** Hold, rise and cross against the faces shown before this one (newest first in {@link #recent}). */
        private List<Misfit> transition(Rules r, String id, Face face, long now) {
            var out = new ArrayList<Misfit>();
            if (recent.isEmpty()) return out;
            boolean sudden = r.sudden(face);
            Shown last = recent.peekFirst();
            if (last.face != null && !sudden && !last.face.family.equals(face.family) && now - last.since < r.minHold[last.face.intensity])
                out.add(new Misfit("hold:" + last.id, "reason=hold face=" + id + " after=" + last.id + " held=" + (now - last.since)
                        + " min=" + r.minHold[last.face.intensity]));
            if (face.intensity >= r.riseInto && !sudden) {
                int before = -1;
                for (var s : recent)
                    if (s.face != null && now - s.since <= r.riseWindow) before = Math.max(before, s.face.intensity);
                if (before < r.riseFrom)
                    out.add(new Misfit("rise:" + id, "reason=rise face=" + id + " intensity=" + face.intensity + " from=" + Math.max(before, 0)
                            + " need=" + r.riseFrom));
            }
            String pole = r.pole(face);
            if (pole.equals("positive") || pole.equals("negative") && !sudden) {
                // Walk back from the newest: a calm enough face held long enough between is a bridge; a strong face of the other pole
                // before any bridge is the swing.
                long end = now;
                for (var s : recent) {
                    if (s.face == null || now - s.since > r.crossWindow) break;
                    String other = r.pole(s.face);
                    boolean opposite = !other.equals(pole) && (other.equals("positive") || other.equals("negative"));
                    if (opposite && Math.max(s.face.intensity, face.intensity) >= r.crossFrom) {
                        out.add(new Misfit("cross:" + s.id + ">" + id, "reason=cross face=" + id + " after=" + s.id + " gap="
                                + (now - s.since) + " bridge=none"));
                        break;
                    }
                    boolean calm = s.face.intensity <= r.bridgeMax && (!other.equals("positive") && !other.equals("negative")
                            || s.face.family.equals(face.family));
                    if (calm && end - s.since >= r.bridgeHold) break;
                    end = s.since;
                }
            }
            return out;
        }
    }

    // ---- the table ------------------------------------------------------------------------------------------------------------------

    private static Rules read() {
        var stream = PresentationFit.class.getResourceAsStream("/assets/mcyukkuri/yukkuri_presentation/presentation_fit.json");
        if (stream == null) throw new IllegalStateException("Missing presentation_fit.json (scripts/export_moments.py)");
        try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            return parse(JsonParser.parseReader(reader).getAsJsonObject());
        } catch (java.io.IOException e) {
            throw new IllegalStateException("Unreadable presentation_fit.json", e);
        }
    }

    static Rules parse(JsonObject root) {
        var faces = new HashMap<String, Face>();
        for (var e : root.getAsJsonObject("faces").entrySet()) {
            var f = e.getValue().getAsJsonObject();
            faces.put(e.getKey(), new Face(f.get("family").getAsString(), strings(f.getAsJsonArray("tags")), f.get("intensity").getAsInt(),
                    f.has("forms") ? Set.copyOf(strings(f.getAsJsonArray("forms"))) : null, f.has("stage") ? f.get("stage").getAsString() : null));
        }
        var clips = new HashMap<String, Clip>();
        for (var e : root.getAsJsonObject("motions").entrySet()) {
            var c = e.getValue().getAsJsonObject();
            var families = new HashMap<String, Set<String>>();
            for (var f : c.getAsJsonObject("families").entrySet()) families.put(f.getKey(), Set.copyOf(strings(f.getValue().getAsJsonArray())));
            var range = c.getAsJsonArray("intensity");
            clips.put(e.getKey(), new Clip(c.get("fit").getAsString(), Map.copyOf(families), range.get(0).getAsInt(), range.get(1).getAsInt(),
                    c.get("carry").getAsInt(), c.has("repeat") ? c.get("repeat").getAsInt() * 20 : 0,
                    c.has("situation") ? c.get("situation").getAsString() : null,
                    c.has("forms") ? Set.copyOf(strings(c.getAsJsonArray("forms"))) : null, c.has("stage") ? c.get("stage").getAsString() : null));
        }
        var tagFamily = new HashMap<String, String>();
        var tagFits = new HashMap<String, Set<String>>();
        for (var e : root.getAsJsonObject("tags").entrySet()) {
            var t = e.getValue().getAsJsonObject();
            tagFamily.put(e.getKey(), t.get("family").getAsString());
            tagFits.put(e.getKey(), Set.copyOf(strings(t.getAsJsonArray("fits"))));
        }
        var hold = root.getAsJsonObject("min_hold");
        int[] minHold = new int[5];
        for (int i = 0; i < minHold.length; i++) minHold[i] = hold.get(Integer.toString(i)).getAsInt();
        var rise = root.getAsJsonObject("rise");
        var cross = root.getAsJsonObject("cross");
        var course = root.getAsJsonObject("course");
        var stages = new HashMap<String, Integer>();
        for (var e : course.getAsJsonObject("stages").entrySet()) stages.put(e.getKey(), e.getValue().getAsInt());
        return new Rules(Map.copyOf(faces), stringMap(root.getAsJsonObject("situations")), Map.copyOf(clips), Map.copyOf(tagFamily),
                Map.copyOf(tagFits), stringMap(root.getAsJsonObject("entries")), stringMap(root.getAsJsonObject("poles")),
                Set.copyOf(strings(root.getAsJsonArray("sudden"))), minHold, rise.get("into").getAsInt(), rise.get("from").getAsInt(),
                rise.get("window").getAsInt(), cross.get("from").getAsInt(), cross.get("window").getAsInt(), cross.get("bridge_max").getAsInt(),
                cross.get("bridge_hold").getAsInt(), stringMap(course.getAsJsonObject("kinds")), Map.copyOf(stages),
                stringMap(root.getAsJsonObject("cites")));
    }

    private static List<String> strings(JsonArray array) {
        var out = new ArrayList<String>(array.size());
        for (JsonElement e : array) out.add(e.getAsString());
        return List.copyOf(out);
    }

    private static Map<String, String> stringMap(JsonObject object) {
        var out = new HashMap<String, String>();
        for (var e : object.entrySet()) out.put(e.getKey(), e.getValue().getAsString());
        return Map.copyOf(out);
    }
}
