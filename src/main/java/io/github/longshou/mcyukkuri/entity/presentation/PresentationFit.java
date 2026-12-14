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
 * clips' fit classes), and the face or clip shown in place of one that does not: a form's own look of a face ({@link #inForm}), a face
 * no stronger than what a performance entry says is felt ({@link #cap}), a clip that carries the face ({@link #clipFor}), and the
 * hold, rise and bridge of {@link Watch#enforce}. Pure: the arbiter owns one {@link Watch} per body and logs what it returns.
 */
public final class PresentationFit {
    /** A classified face: its family, meaning tags, intensity (0-4), the forms or stage it is exclusive to (null: any),
     *  its body situation (null: a feeling face any form can wear) and its place in the
     *  registry (the earlier of two equal faces is the plainer, more usual one). */
    public record Face(String family, List<String> tags, int intensity, Set<String> forms, String stage, String situation,
                       int order) {}

    /** A classified clip: the feelings its body motion carries (family to tags, "*" any tag), their intensity range, the highest
     *  intensity any feeling may ride on it (-1: none), the ticks before a one-shot gesture may repeat, its own body situation and
     *  the forms or stage it is exclusive to. */
    public record Clip(String fit, Map<String, Set<String>> families, int low, int high, int carry, int repeat, String situation,
                       Set<String> forms, String stage, String other) {}

    /** What a performance entry says the body feels: the cause, the meaning tag and its intensity (moments.json performances). */
    public record Entry(String cause, String tag, int intensity) {}

    /** The whole table. {@code minHold} is indexed by intensity; {@code course} maps an emotion course stage to the highest intensity
     *  a face of the opposite pole may show then (-1: none); {@code cites} names the docs/PERFORMANCE_RULES.md entry of each reason. */
    public record Rules(Map<String, Face> faces, Map<String, String> situations, Map<String, Clip> clips, Map<String, String> tagFamily,
                        Map<String, Set<String>> tagFits, Map<String, Entry> entries, Map<String, String> poles, Set<String> sudden,
                        int[] minHold, int holdFrom, int riseInto, int riseFrom, int riseWindow, Map<String, String> riseSteps, int riseHold,
                        int crossFrom, int crossWindow, int bridgeMax, int bridgeHold, Map<String, String> courseKinds,
                        Map<String, Integer> course, Map<String, String> cites, Set<String> tearFamilies, int tearsFrom, String floor,
                        String bridge, Map<String, Set<String>> gateResolves,
                        String firstStepFamily, int firstStepIntensity, Set<String> onsetTags, int onsetTicks) {
        boolean sudden(Face face) { return face.tags.stream().anyMatch(sudden::contains); }
        /** An onset face (transitions.json onset): the startle of a reaction, shown for a short opening only. */
        boolean onset(Face face) { return face.tags.stream().anyMatch(onsetTags::contains); }
        /** The pole of a face's family (transitions.json places every family). */
        String pole(Face face) { return poles.get(face.family); }
        /** A crying face (transitions.json step_down.tears: the sad levels from tearful up, and the tearful smile). */
        boolean cries(Face face) { return tearFamilies.contains(face.family) && face.intensity >= tearsFrom; }
        /** Whether one of the face's tags may be shown for this cause. */
        boolean fitsCause(Face face, String cause) { return face.tags.stream().anyMatch(t -> tagFits.get(t).contains(cause)); }
    }

    /** One finding: a stable key for the rate limit and the text of the log line. */
    public record Misfit(String key, String text) {}

    /** The log text of a finding with the rule entry its reason checks: {@code reason=cross rule=T1 face=...}. */
    public static String line(Rules r, Misfit misfit) {
        String reason = misfit.text().substring("reason=".length(), misfit.text().indexOf(' '));
        return "reason=" + reason + " rule=" + r.cites().get(reason) + misfit.text().substring(misfit.text().indexOf(' '));
    }

    public static final Rules RULES = read();

    public static boolean fits(String face, String clip) {
        return fits(RULES, face, RULES.faces.get(face), RULES.clips.get(clip));
    }

    public static int minimumHold(String face) { return RULES.minHold[RULES.faces.get(face).intensity]; }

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
     * Whether {@code faceId} resolves a low of {@code mood} in the body's favour (transitions.json gate.resolves: the triumph of the
     * quarrel it was angry about), so the face gate does not hold it back.
     */
    public static boolean resolves(Rules r, String mood, String faceId) {
        Face face = r.faces.get(faceId);
        Set<String> tags = r.gateResolves.get(mood);
        return face != null && tags != null && face.tags.stream().anyMatch(tags::contains);
    }

    /** Whether {@code faceId} resolves the low that {@code fromFaceId}'s family left: the quarrel it was angry about won. */
    public static boolean resolvesFrom(Rules r, String fromFaceId, String faceId) {
        Face from = r.faces.get(fromFaceId);
        if (from == null) return false;
        // The mood comes from the face's own family (a plain-rung face has no FaceMood rung): anger resolved by its win is not bridged.
        String mood = from.family.equals(FaceMood.SAD.name().toLowerCase(java.util.Locale.ROOT)) ? FaceMood.SAD.name()
                : switch (from.family) {
                    case "anger" -> "ANGRY";
                    case "fear" -> "FEAR";
                    case "joy" -> "JOY";
                    case "bittersweet" -> "BITTERSWEET";
                    default -> "NEUTRAL";
                };
        return resolves(r, mood, faceId);
    }

    /** Whether {@code clipId} is a work clip (E3: its own face rests, a passing smile or tear does not paint over it). */
    public static boolean work(Rules r, String clipId) {
        Clip clip = r.clips.get(clipId);
        return clip != null && "work".equals(clip.fit());
    }

    /**
     * Whether {@code faceId} is the first step up after a hurt (transitions.json gate.first_step, T1: a good thing first shows plain or a
     * small joy): a face of that family no stronger than that intensity, which the gate lets through when the body's own reaction asks
     * for it.
     */
    public static boolean firstStep(Rules r, String faceId) {
        Face face = r.faces.get(faceId);
        return face != null && face.family.equals(r.firstStepFamily) && face.intensity <= r.firstStepIntensity;
    }

    /** Whether {@code faceId} shows a bad feeling (a face of the negative pole: sad, angry, afraid, disgusted). */
    public static boolean troubled(Rules r, String faceId) {
        Face face = r.faces.get(faceId);
        return face != null && "negative".equals(r.pole(face));
    }

    /** Whether {@code faceId} is an onset face (tagged in transitions.json onset): a reaction shows it only a short opening (rule 2). */
    public static boolean onset(Rules r, String faceId) {
        Face face = r.faces.get(faceId);
        return face != null && r.onset(face);
    }

    /**
     * Rule 2: the face a reaction still offers after {@code elapsed} ticks. An onset face (surprise, startle) is offered only for its
     * short opening (transitions.json onset.ticks, 10-20 ticks); after that it offers nothing (""), so the arbiter hands over to the
     * running course's sustained stage face or back to the face before it. Any other face is offered as it is.
     */
    public static String afterOnset(Rules r, String faceId, long elapsed) {
        return onset(r, faceId) && elapsed > r.onsetTicks() ? "" : faceId;
    }

    private static final Map<String, String> CAPS = new java.util.concurrent.ConcurrentHashMap<>();

    /** The suffix of a feeling key whose row a fact chose (see {@link #feeling}). */
    public static final String CHOSEN = "#chosen";

    /**
     * What a performance's feeling key says is felt (null: unclassified): the entry's classification for its default row; for a row a
     * fact chose (a scared, bold or fled individual's own row) the same cause and tag at any intensity, so only a crying face the cause
     * does not fit steps down.
     */
    public static Entry feeling(Rules r, String key) {
        if (!key.endsWith(CHOSEN)) return r.entries.get(key);
        Entry entry = r.entries.get(key.substring(0, key.length() - CHOSEN.length()));
        return entry == null ? null : new Entry(entry.cause, entry.tag, 4);
    }

    /**
     * The face shown for {@code faceId} while a performance entry runs (transitions.json step_down): a face stronger than the entry's
     * intensity, or a crying face for a cause none of its tags fits, steps down to the strongest face no stronger than both that carries
     * the entry's tag, else one of its own family whose tags fit the cause, else one of the tag's family that does, else the floor
     * face. A face that fits is returned as is; the candidates are faces any form wears (no scope; a body situation face only when it
     * carries the entry's tag and nothing else does), never a crying one the cause does not fit.
     */
    public static String cap(Rules r, String faceId, Entry entry) {
        Face face = r.faces.get(faceId);
        if (face == null || entry == null || face.intensity <= entry.intensity && !(r.cries(face) && !r.fitsCause(face, entry.cause)))
            return faceId;
        // Rank: a face with the entry's own tag, else of its own family, else of the tag's family, whose tags fit the cause, else a body
        // situation face with the entry's tag (the cold face for a cold complaint); then the strongest, then the one sharing more of the
        // face's own tags, then the earlier in the registry.
        return CAPS.computeIfAbsent(faceId + "|" + entry, k -> {
            int most = Math.min(face.intensity, entry.intensity);
            String best = null;
            long bestKey = Long.MAX_VALUE;
            String tagFamily = r.tagFamily.get(entry.tag);
            for (var e : r.faces.entrySet()) {
                Face c = e.getValue();
                if (c.forms != null || c.stage != null || c.intensity > most) continue;
                boolean fits = r.fitsCause(c, entry.cause);
                if (r.cries(c) && !fits) continue;
                boolean tag = c.tags.contains(entry.tag);
                int rank = c.situation == null ? (tag ? 0 : !fits ? 4 : c.family.equals(face.family) ? 1 : c.family.equals(tagFamily) ? 2 : 4)
                        : tag ? 3 : 4;
                if (rank == 4) continue;
                int shared = (int) c.tags.stream().filter(face.tags::contains).count();
                long key = (((long) rank * 8 + (4 - c.intensity)) * 8 + (3 - shared)) * 1024 + c.order;
                if (key < bestKey) { best = e.getKey(); bestKey = key; }
            }
            return best != null ? best : r.floor;
        });
    }

    /**
     * The clip shown for {@code clipId} under {@code faceId}: a clip whose motion does not carry the bad feeling the face shows gives way
     * to its {@code else} clip (motions/tiers.json) when that one does (a sulk is a sulky twist, not a puff; a worried body does not
     * sing); otherwise the clip stays. A plain or glad face never changes the clip (it may be the face the clip is about to paint).
     */
    public static String clipFor(Rules r, String clipId, String faceId) { return clipFor(r, clipId, faceId, false); }

    /** As above; {@code gated}: the face is the one the face gate holds a stronger asked-for face down to, which any clip with an {@code else} must carry too. */
    public static String clipFor(Rules r, String clipId, String faceId, boolean gated) {
        Clip clip = r.clips.get(clipId);
        Face face = r.faces.get(faceId);
        if (clip == null || clip.other == null || face == null || !(gated || troubled(r, faceId)) || fits(r, faceId, face, clip)) return clipId;
        Clip other = r.clips.get(clip.other);
        return other != null && fits(r, faceId, face, other) ? clip.other : clipId;
    }

    /**
     * What a performance entry selects against its own cause and the body: the opening face carries no tag that fits the entry's
     * cause (a cry for a lane given way), or the face or clip is exclusive to other forms or another stage.
     */
    public static List<Misfit> entry(Rules r, String semantic, String row, String faceId, String clipId, String form, boolean adult) {
        var out = new ArrayList<Misfit>();
        Face face = r.faces.get(faceId);
        Entry classified = r.entries.get(semantic);
        String cause = classified == null ? null : classified.cause;
        if (face != null && cause != null && !r.fitsCause(face, cause))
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
        private static final class Shown {
            final String id;
            final Face face;
            final long since;
            /** The last tick the face was still shown: the history window counts from here, not from a long hold's start. */
            long lastSeen;
            Shown(String id, Face face, long since) { this.id = id; this.face = face; this.since = since; this.lastSeen = since; }
            int hold(Rules r, Face next) {
                return r.minHold[face.family.equals(next.family) ? 0 : face.intensity];
            }
        }
        private static final int KEEP = 8;
        /** Newest first; the faces shown within the longest rule window. */
        private final ArrayDeque<Shown> recent = new ArrayDeque<>();
        private String face, clip;
        private long clipStart = Long.MIN_VALUE;
        /** The last start shown of each clip that must not repeat soon ({@link #repeatStart}). */
        private final Map<String, Long> played = new HashMap<>();
        /** A calmer face shown before {@code to} until {@code until} (a rise's step or a bridge between poles). */
        private record Bridge(String to, String face, long until) {}
        private Bridge bridge;

        /** The face shown before this tick (null: none yet). */
        public String lastFace() {
            Shown last = recent.peekFirst();
            return last == null ? null : last.id;
        }

        /** A held face cannot follow a new gesture across an incompatible change of motion. */
        public boolean canCarry(Rules r, String nextClip) {
            Shown last = recent.peekFirst();
            return last == null || last.face == null || fits(r, last.id, last.face, r.clips.get(nextClip));
        }

        /** A cold body opens its eyes in a worried pose before the recoil starts. */
        public long recoilLeadIn(Rules r, String clip) {
            return clip.equals("startle") && bridge != null && bridge.face.equals("confused_small")
                    ? bridge.until - r.minHold[0] : -1;
        }

        /**
         * A look that has begun to read gets the base hold even within its family, the intensity hold across families.
         * An extreme reached without its step first shows the step
         * ({@code rise.steps}) for {@code rise.hold} ticks; a strong swing across poles first shows
         * the bridge face (step_down.bridge) for {@code bridge_hold} ticks. A sudden face (a fright, a blow, a leak) passes at once; a body's
         * physical state ({@code physical}) keeps only the rise. A face a new beat declares ({@code fresh}: a new event, so a new
         * beat, FACE-MOTION rule 2) is not held back by the face before it. A substitution adds its misfit to {@code out}.
         */
        public String enforce(Rules r, String want, boolean physical, boolean fresh, long now, List<Misfit> out) {
            Face wanted = r.faces.get(want);
            if (bridge != null) {
                if (bridge.to.equals(want) && now < bridge.until) return bridge.face;
                bridge = null;
            }
            if (wanted == null || recent.isEmpty()) return want;
            boolean sudden = r.sudden(wanted);
            String step = r.riseSteps.get(want);
            if (step != null && !sudden && strongest(r, now) < r.riseFrom) {
                bridge = new Bridge(want, step, now + r.riseHold);
                out.add(new Misfit("rise:" + want, "reason=rise enforced=" + step + " face=" + want + " hold=" + r.riseHold));
                return step;
            }
            // Let the eyes open partway between a shiver and a startle. Either eases before returning to rest.
            if (face.equals("cold") && want.equals("surprise")
                    || (face.equals("cold") || face.equals("surprise")) && want.equals("neutral")) {
                bridge = new Bridge(want, "confused_small", now + r.minHold[0]);
                return bridge.face;
            }
            if (physical || want.equals(face)) return want;
            Shown last = recent.peekFirst();
            if (last.face != null) {
                // Returning to afraid within a continuing fear is not a new startle.
                boolean suddenIn = sudden && !(want.equals("afraid") && last.face.family.equals(wanted.family));
                if (!suddenIn) {
                    long held = now - last.since;
                    int min = last.hold(r, wanted);
                    // No face shows shorter than the readability floor unless a physical state takes over; a fresh beat only waives the longer hold.
                    int floor = r.minHold[0];
                    if (held < floor || !fresh && held >= r.holdFrom && held < min) {
                        int need = held < floor ? floor : min;
                        out.add(new Misfit("hold:" + last.id, "reason=hold enforced=" + last.id + " face=" + want + " held=" + held
                                + " min=" + need));
                        return last.id;
                    }
                }
            }
            if (sudden) return want;
            String left = swing(r, want, wanted, now);
            if (left != null) {
                bridge = new Bridge(want, r.bridge, now + r.bridgeHold);
                out.add(new Misfit("cross:" + left + ">" + want, "reason=cross enforced=" + r.bridge + " face=" + want + " after=" + left));
                return r.bridge;
            }
            return want;
        }

        /** The strongest face shown within the rise window (-1: none). */
        private int strongest(Rules r, long now) {
            int most = -1;
            // The face still shown counts however long it has been shown: a shiver held past the window is still the step below the freeze.
            boolean current = true;
            for (var s : recent) {
                if (s.face != null && (current || now - s.since <= r.riseWindow)) most = Math.max(most, s.face.intensity);
                current = false;
            }
            return most;
        }

        /** The strong face of the other pole {@code face} would swing from with no bridge between (null: none). */
        private String swing(Rules r, String wantedId, Face face, long now) {
            String pole = r.pole(face);
            if (!pole.equals("positive") && !pole.equals("negative")) return null;
            long end = now;
            for (var s : recent) {
                if (s.face == null || now - s.lastSeen > r.crossWindow) return null;
                String other = r.pole(s.face);
                boolean opposite = !other.equals(pole) && (other.equals("positive") || other.equals("negative"));
                // A strong swing, or any negative face (a tearful eye or a state face) giving way to a positive one, needs the bridge.
                boolean exitNegative = other.equals("negative") && pole.equals("positive");
                if (opposite && (Math.max(s.face.intensity, face.intensity) >= r.crossFrom || exitNegative)
                        && !resolvesFrom(r, s.id, wantedId)) return s.id;
                boolean calm = s.face.intensity <= r.bridgeMax && (!other.equals("positive") && !other.equals("negative")
                        || s.face.family.equals(face.family));
                if (calm && end - s.since >= r.bridgeHold) return null;
                end = s.since;
            }
            return null;
        }

        /**
         * The start tick to show a clip from: a one-shot gesture that must not repeat soon ({@code repeat}) and is started again inside
         * that time keeps its finished pose ({@code length} ticks before now) instead of replaying (a head dropped twice reads as a bow).
         */
        public long repeatStart(Rules r, String clipId, long start, long now, int length, List<Misfit> out) {
            Clip clip = r.clips.get(clipId);
            if (clip == null || clip.repeat <= 0) return start;
            Long last = played.get(clipId);
            if (last != null && start != last && start - last < clip.repeat) {
                long held = now - length;
                played.put(clipId, held);
                out.add(new Misfit("repeat:" + clipId, "reason=repeat enforced=hold clip=" + clipId + " again_after=" + (start - last)
                        + " min=" + clip.repeat));
                return held;
            }
            played.put(clipId, start);
            return start;
        }

        /**
         * The misfits of what changed: {@code course} and {@code stage} are the body's emotion course (null or NONE: none runs),
         * {@code clipStart} the tick the clip last started (a restart of the same clip counts as a new play).
         */
        public List<Misfit> observe(Rules r, String faceId, String clipId, long clipStart, String form, boolean adult, String course,
                                    String stage, long now) {
            boolean newFace = !faceId.equals(face), newClip = !clipId.equals(clip) || clipStart != this.clipStart;
            if (!newFace) {
                Shown newest = recent.peekFirst();
                if (newest != null) newest.lastSeen = now;
            }
            if (!newFace && !newClip) return List.of();
            var out = new ArrayList<Misfit>();
            Face shown = r.faces.get(faceId);
            Clip playing = r.clips.get(clipId);
            if (newFace && shown != null) {
                out.addAll(scope(shown, faceId, "face", form, adult));
                out.addAll(course(r, faceId, shown, course, stage));
                out.addAll(transition(r, faceId, shown, now));
            }
            if (newClip && playing != null) out.addAll(scope(playing.forms, playing.stage, clipId, "clip", form, adult));
            if (shown != null && playing != null && !fits(r, faceId, shown, playing))
                out.add(new Misfit("clip:" + faceId + "/" + clipId, "reason=clip face=" + faceId + " clip=" + clipId + " fit=" + playing.fit
                        + " family=" + shown.family + " intensity=" + shown.intensity));
            if (newFace) {
                recent.addFirst(new Shown(faceId, shown, now));
                long window = Math.max(r.riseWindow, r.crossWindow);
                while (recent.size() > KEEP || recent.size() > 1 && now - recent.peekLast().lastSeen > window) recent.removeLast();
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
            if (last.face != null && !sudden && now - last.since < last.hold(r, face))
                out.add(new Misfit("hold:" + last.id, "reason=hold face=" + id + " after=" + last.id + " held=" + (now - last.since)
                        + " min=" + last.hold(r, face)));
            if (face.intensity >= r.riseInto && !sudden) {
                int before = strongest(r, now);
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
                    if (s.face == null || now - s.lastSeen > r.crossWindow) break;
                    String other = r.pole(s.face);
                    boolean opposite = !other.equals(pole) && (other.equals("positive") || other.equals("negative"));
                    boolean exitNegative = other.equals("negative") && pole.equals("positive");
                    if (opposite && (Math.max(s.face.intensity, face.intensity) >= r.crossFrom || exitNegative)
                            && !resolvesFrom(r, s.id, id)) {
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
                    f.has("forms") ? Set.copyOf(strings(f.getAsJsonArray("forms"))) : null, f.has("stage") ? f.get("stage").getAsString() : null,
                    f.has("situation") ? f.get("situation").getAsString() : null,
                    faces.size()));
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
                    c.has("forms") ? Set.copyOf(strings(c.getAsJsonArray("forms"))) : null, c.has("stage") ? c.get("stage").getAsString() : null,
                    c.has("else") ? c.get("else").getAsString() : null));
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
        var entries = new HashMap<String, Entry>();
        for (var e : root.getAsJsonObject("entries").entrySet()) {
            var x = e.getValue().getAsJsonObject();
            entries.put(e.getKey(), new Entry(x.get("cause").getAsString(), x.get("tag").getAsString(), x.get("intensity").getAsInt()));
        }
        var step = root.getAsJsonObject("step_down");
        var tears = step.getAsJsonObject("tears");
        return new Rules(Map.copyOf(faces), stringMap(root.getAsJsonObject("situations")), Map.copyOf(clips), Map.copyOf(tagFamily),
                Map.copyOf(tagFits), Map.copyOf(entries), stringMap(root.getAsJsonObject("poles")),
                Set.copyOf(strings(root.getAsJsonArray("sudden"))), minHold, root.get("hold_from").getAsInt(), rise.get("into").getAsInt(),
                rise.get("from").getAsInt(), rise.get("window").getAsInt(), stringMap(rise.getAsJsonObject("steps")), rise.get("hold").getAsInt(),
                cross.get("from").getAsInt(), cross.get("window").getAsInt(), cross.get("bridge_max").getAsInt(),
                cross.get("bridge_hold").getAsInt(), stringMap(course.getAsJsonObject("kinds")), Map.copyOf(stages),
                stringMap(root.getAsJsonObject("cites")), Set.copyOf(strings(tears.getAsJsonArray("families"))), tears.get("from").getAsInt(),
                step.get("floor").getAsString(), step.get("bridge").getAsString(), resolvesOf(root.getAsJsonObject("gate_resolves")),
                root.getAsJsonObject("gate_first_step").get("family").getAsString(), root.getAsJsonObject("gate_first_step").get("intensity").getAsInt(),
                Set.copyOf(strings(root.getAsJsonObject("onset").getAsJsonArray("tags"))), root.getAsJsonObject("onset").get("ticks").getAsInt());
    }

    private static Map<String, Set<String>> resolvesOf(JsonObject object) {
        var out = new HashMap<String, Set<String>>();
        for (var e : object.entrySet()) out.put(e.getKey(), Set.copyOf(strings(e.getValue().getAsJsonArray())));
        return Map.copyOf(out);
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
