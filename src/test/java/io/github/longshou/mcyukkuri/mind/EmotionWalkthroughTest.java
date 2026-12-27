package io.github.longshou.mcyukkuri.mind;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.entity.presentation.Moments;
import io.github.longshou.mcyukkuri.entity.presentation.PresentationFit;
import io.github.longshou.mcyukkuri.mind.EmotionCourse.Kind;
import io.github.longshou.mcyukkuri.mind.EmotionCourse.Stage;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * The six walkthroughs of the design (emotion-regulation §5; user 12-16: no jump from one extreme to the other, a beat admitted before
 * it starts, crossings carried by the admitted row, physical states cut in, bold and timid visibly different), played tick by tick
 * through the same pure pieces the game uses: the mood (MindMood), the course's stage faces and pull (CourseFaces, Stage.pull), the
 * admission (FaceRules.lead) and the published face (FaceRules.Gate). Each story is the face stream a bold and a timid adult show;
 * {@link #trajectories} prints them (scripts/build_player_entries.py `cross_showcase` quotes them).
 */
class EmotionWalkthroughTest {
    /** A bold, self-controlled, detached adult and a timid, impulsive, clinging one; same friendliness, same hash. */
    static final MindMood.Traits BOLD = MindMoodTest.BOLD, TIMID = MindMoodTest.TIMID;

    /** One face step the body showed: the face and how many ticks it stood. */
    record Phase(String face, int ticks) {
        @Override public String toString() { return face + "×" + ticks; }
    }

    /** One body living through a story: its mood, the faces it showed, the beat it plays, the course it is in and what it is doing. */
    static final class Body {
        final MindMood.Traits t;
        final MindMood mood = new MindMood();
        final FaceRules.Gate gate = new FaceRules.Gate();
        final List<String> faces = new ArrayList<>();
        long now;
        /** The beat: its row, when it started, when its clip ends and when its face hold ends, and the face it holds after. */
        String row = "", opening = "", holdFace = "";
        long start, end, holdEnd;
        /** The course it is in (null: none), its strength, length and start; whether it is a weak, untargeted fright. */
        Kind kind;
        float strength;
        int length;
        long courseStart;
        boolean weak;
        /** The face its doing shows when nothing else does, whether that face is a body state (exempt from the mood), the live pulls. */
        String activity = "neutral";
        boolean state;
        Consumer<MindMood.Pulls> conditions = p -> {};
        /** A physical takeover's face, shown at once (a hit, a freeze), or null. */
        String physical;

        Body(MindMood.Traits t, float comfort) {
            this.t = t;
            mood.restore(comfort, .3f, null);
        }

        float lean(FaceRules.Mood of) { return FaceRules.lean(of, t.attachment(), t.selfControl(), t.boldness(), t.friendliness()); }

        void course(Kind kind, float strength, int length, boolean weak) {
            this.kind = kind;
            this.strength = strength;
            this.length = Math.round(length * FaceRules.recovery(t.attachment(), t.selfControl(), t.unease()));
            this.courseStart = now;
            this.weak = weak;
        }

        /** A course resolved by its cause: it jumps to its fading stage (EmotionCourse#resolve). */
        void resolve() {
            int fading = 100 + (int) Math.ceil(.65f * (length - 100));
            courseStart = Math.min(courseStart, now - fading);
        }

        /** Performances.play: the row the entry selects, admitted before it starts (its lead-in variant when it would cross). */
        String play(String semantic, String band) {
            String base = row(semantic, band);
            String opened = Moments.face(base, 0, Moments.familyFace(Moments.performanceFamily(semantic)));
            String lead = FaceRules.lead(opened, gate, mood, now, physical != null);
            row = lead.isEmpty() ? base : base + "~" + lead;
            opening = opened;
            int leadTicks = Moments.leadTicks(row);
            var tier = FaceRules.Tier.valueOf(Moments.hold(row));
            int hold = FaceRules.hold(tier, Moments.lean(row, opened, t.attachment(), t.selfControl(), t.boldness(), t.friendliness()), t.seed())
                    + leadTicks;
            int ticks = Moments.loop(row) ? Moments.ticks(row, hold) : Moments.ticks(row);
            start = now;
            end = now + ticks;
            holdEnd = now + Math.max(ticks, hold);
            holdFace = Moments.loop(row) ? opened : Moments.face(row, Moments.duration(row), opened);
            return lead;
        }

        static String row(String semantic, String band) {
            String chosen = null;
            for (var spec : Rows.entry(semantic)) {
                var when = spec.when();
                if (when.isEmpty() || when.equals("band=" + band)) { chosen = spec.row(); break; }
            }
            return chosen;
        }

        String courseFace() {
            if (kind == null) return null;
            int elapsed = (int) (now - courseStart);
            if (elapsed >= length) { kind = null; return null; }
            var stage = Stage.at(elapsed, length);
            // A fading course is only the quiet background: an activity that paints a face of its own keeps it (MindLife#face).
            if (stage == Stage.FADING && !activity.equals("neutral")) return null;
            float lean = lean(switch (kind) {
                case GRIEF, PARTING -> FaceRules.Mood.SAD;
                case TERROR -> FaceRules.Mood.FEAR;
                case RAGE -> FaceRules.Mood.ANGRY;
                case JOY -> FaceRules.Mood.JOY;
            });
            return weak && stage != Stage.FADING ? CourseFaces.weakFright(stage, lean) : CourseFaces.face(kind, stage, lean);
        }

        void run(int ticks) {
            for (int i = 0; i < ticks; i++) tick();
        }

        void tick() {
            var pulls = new MindMood.Pulls();
            if (kind != null) {
                float pull = Stage.pull(strength, (int) (now - courseStart), length);
                if (kind == Kind.JOY) pulls.positive(pull);
                else pulls.negative(pull, switch (kind) { case GRIEF, PARTING -> "sad"; case TERROR -> "fear"; default -> "anger"; });
            }
            conditions.accept(pulls);
            mood.advance(pulls, t);
            String want = "";
            boolean beat = false, exempt = false, override = physical != null;
            if (physical != null) want = physical;
            else if (now < end) {
                float seconds = Moments.lead(row) > 0 ? (now - start) / 20f : (now - start) / 20f;
                want = FaceRules.afterOnset(Moments.face(row, seconds, opening), now - start);
                beat = !want.isEmpty();
            } else if (now < holdEnd) {
                want = FaceRules.afterOnset(holdFace, now - start);
                beat = !want.isEmpty();
            }
            if (want.isEmpty()) {
                String course = courseFace();
                want = course != null ? course : activity;
                exempt = course == null && state;
            }
            faces.add(gate.show(want, new FaceRules.Ask(exempt, override, beat, false, ""), now, mood).face());
            now++;
        }

        /** The face stream from tick {@code from} on, each run of one face as one phase. */
        List<Phase> phases(int from) {
            var out = new ArrayList<Phase>();
            for (int i = from; i < faces.size(); i++) {
                String face = faces.get(i);
                if (!out.isEmpty() && out.getLast().face().equals(face)) out.set(out.size() - 1, new Phase(face, out.getLast().ticks() + 1));
                else out.add(new Phase(face, 1));
            }
            return out;
        }
    }

    /** The runtime performance entries, read the way Moments selects (the derived lead fact aside). */
    static final class Rows {
        record Spec(String when, String row) {}

        static List<Spec> entry(String semantic) {
            var out = new ArrayList<Spec>();
            for (var spec : RUNTIME.getAsJsonObject("performances").getAsJsonObject(semantic).getAsJsonArray("rows")) {
                var o = spec.getAsJsonObject();
                var when = o.getAsJsonObject("when");
                if (when != null && when.has("lead")) continue;
                out.add(new Spec(when == null ? "" : when.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue().getAsString())
                        .reduce((a, b) -> a + "," + b).orElse(""), o.get("row").getAsString()));
            }
            return out;
        }

        private static final com.google.gson.JsonObject RUNTIME = read();

        private static com.google.gson.JsonObject read() {
            try (var in = EmotionWalkthroughTest.class.getResourceAsStream("/assets/mcyukkuri/yukkuri_presentation/moments.json")) {
                return com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8))
                        .getAsJsonObject();
            } catch (java.io.IOException failure) { throw new java.io.UncheckedIOException(failure); }
        }
    }

    // ==== the six stories ====
    /** The tick the event of every story happens at: the body has shown its opening face for two seconds before it. */
    static final int AT = 40;

    /** 1. A parent laughing at play sees its child hurt: the startle is the in-between, then worry and fright, then it settles. */
    static Body childHurt(MindMood.Traits t) {
        var b = new Body(t, .6f);
        b.activity = "happy";
        b.conditions = p -> { if (b.now < AT) p.positive(.6f); };
        b.run(AT);
        b.mood.spike(3);
        b.course(Kind.TERROR, .6f, 900, false);
        b.play("fear.newborn_hurt_turn", "");
        b.activity = "confused_small";
        b.run(20 * 30);
        return b;
    }

    /** 2. A calm body hears one thunderclap: the startle, the fright of its own character, wary, then calm again. */
    static Body thunder(MindMood.Traits t) {
        var b = new Body(t, .1f);
        b.run(AT);
        b.mood.spike(3);
        b.course(Kind.TERROR, .2f, 600, true);
        b.play("fear.thunder_clap", "");
        b.run(20 * 30);
        return b;
    }

    /** 3. A crying child is comforted by its parent: the tears thin, the tearful smile, the smile once it is really better. */
    static Body comforted(MindMood.Traits t) {
        var b = new Body(t, -.8f);
        b.mood.restore(-.8f, 3, "sad");
        b.course(Kind.GRIEF, .7f, 2400, false);
        b.activity = "closed_smile";
        b.run(AT);
        b.resolve();
        b.conditions = p -> p.positive(.5f).soothing();
        b.run(10);
        b.play("joy.comfort_nuzzle", "");
        b.run(20 * 30);
        return b;
    }

    /** 4. A confident puff loses to a larger one: the puff, the faltering glare, the startle, the fold, then its aftermath. */
    static Body contestLoss(MindMood.Traits t, int nerve) {
        var b = new Body(t, .2f);
        b.activity = "angry";
        b.play("anger.contest_puff_size", "s2");
        b.run(nerve);
        b.play("anger.contest_puff_falter", "");
        b.run(40);
        b.mood.spike(3);
        b.play("fear.contest_puff_startle", "");
        b.run(12);
        b.play("fear.contest_puff_fold", "");
        b.activity = "neutral";
        b.run(20 * 25);
        return b;
    }

    /** 5. A content adult slowly freezing: its danger face by its character, the complaint, the shiver, the curl and the stiff body. */
    static Body freezing(MindMood.Traits t, boolean brave) {
        var b = new Body(t, .15f);
        b.activity = "satisfied";
        b.run(AT);
        b.state = true;
        b.activity = brave ? "endure" : "afraid";
        b.conditions = p -> p.negative(.3f, "fear");
        b.run(40);
        b.play("sad.cold_complaint", "");
        b.run(20 * 20);
        b.conditions = p -> p.negative(.5f, "fear");
        b.activity = "cold";
        b.run(20 * 30);
        b.physical = "cold";
        b.run(20 * 10);
        b.physical = "frozen";
        b.run(20 * 5);
        return b;
    }

    /** 6. Joy cut by a genuinely dazing shock: a blank look before the dull stare, then plain until it can smile at its play again. */
    static Body dazed(MindMood.Traits t) {
        var b = new Body(t, .6f);
        b.activity = "happy";
        // The play pulls it up; the shock is a live cause while its dazed beat runs (three seconds), then the play goes on.
        b.conditions = p -> {
            if (b.now < AT || b.now >= AT + 60) p.positive(.4f);
            else p.negative(.5f, "fear");
        };
        b.run(AT);
        b.mood.spike(2);
        b.play("vacant.flick_stunned", "");
        b.run(20 * 20);
        return b;
    }

    /** The bold and the timid body of every story, from the event on (the two seconds before it are one opening phase). */
    static List<List<List<Phase>>> stories() {
        var out = new ArrayList<List<List<Phase>>>();
        out.add(List.of(childHurt(BOLD).phases(AT - 20), childHurt(TIMID).phases(AT - 20)));
        out.add(List.of(thunder(BOLD).phases(AT - 20), thunder(TIMID).phases(AT - 20)));
        out.add(List.of(comforted(BOLD).phases(AT - 20), comforted(TIMID).phases(AT - 20)));
        out.add(List.of(contestLoss(BOLD, 40).phases(0), contestLoss(TIMID, 20).phases(0)));
        out.add(List.of(freezing(BOLD, true).phases(AT - 20), freezing(TIMID, false).phases(AT - 20)));
        out.add(List.of(dazed(BOLD).phases(AT - 20), dazed(TIMID).phases(AT - 20)));
        return out;
    }

    @Test void trajectories() {
        var names = new String[] {"childHurt", "thunder", "comforted", "contestLoss", "freezing", "dazed"};
        var all = stories();
        for (int i = 0; i < all.size(); i++) {
            for (var phases : all.get(i)) {
                assertFalse(phases.isEmpty());
                for (var phase : phases) assertTrue(PresentationFit.RULES.faces().containsKey(phase.face()) || phase.face().equals("frozen"),
                        names[i] + " shows a classified face: " + phase.face());
            }
            if (Boolean.getBoolean("walkthrough.print")) System.out.println("WALK " + names[i] + " bold=" + all.get(i).get(0) + " timid=" + all.get(i).get(1));
        }
    }

    @Test void theShowcaseQuotesTheseTrajectories() {
        // scripts/build_player_entries.py WALKTHROUGHS (the live-player page `cross_showcase`) quotes exactly these face streams.
        var expected = List.of(
            "[happy×20, surprise×100, afraid×138, wary_turned×220, confused_small×142] | [happy×20, surprise×16, horrified×357, teary×227]",
            "[neutral×20, surprise×100, afraid×84, wary_turned×133, confused_small×116, neutral×167] | [neutral×20, surprise×16, horrified×84, afraid×174, wary_turned×277, confused_small×49]",
            "[teary×20, neutral×10, teary_smile×20, closed_smile×47, neutral×12, satisfied×10, closed_smile×511] | [teary×20, neutral×10, teary_smile×20, closed_smile×47, neutral×53, satisfied×10, closed_smile×470]",
            "[puff_open×40, braced_glare×40, surprise×12, afraid×79, neutral×421] | [puff_open×20, braced_glare×40, surprise×12, afraid×121, neutral×379]",
            "[satisfied×20, neutral×20, endure×20, cold×100, neutral×10, endure×290, neutral×10, cold×790, frozen×100] | [satisfied×20, neutral×20, afraid×20, cold×100, afraid×300, cold×800, frozen×100]",
            "[happy×20, blank_confused×20, flick_dull×45, neutral×82, satisfied×228, happy×25] | [happy×20, blank_confused×20, flick_dull×45, neutral×211, satisfied×124]");
        var all = stories();
        for (int i = 0; i < all.size(); i++) assertEquals(expected.get(i), all.get(i).get(0) + " | " + all.get(i).get(1), "story " + (i + 1));
    }

    private static int first(List<Phase> phases, String face) {
        int at = 0;
        for (var phase : phases) {
            if (phase.face().equals(face)) return at;
            at += phase.ticks();
        }
        return -1;
    }

    private static List<String> order(List<Phase> phases) { return phases.stream().map(Phase::face).toList(); }

    @Test void noStoryJumpsFromOneSideStraightIntoAStrongFaceOfTheOther() {
        // User 12-16: no jump from one extreme to the other. Leaving a smile for tears or fright, a tear or fright for a smile, or either
        // for a blank stare, one of the two faces is a mild one (worry, a blank look, a small smile) or the new one is a startle.
        for (var story : stories())
            for (var phases : story)
                for (int i = 1; i < phases.size(); i++) {
                    String a = phases.get(i - 1).face(), b = phases.get(i).face();
                    var pa = PresentationFit.RULES.faces().get(a);
                    var pb = PresentationFit.RULES.faces().get(b);
                    if (pa == null || pb == null) continue;
                    String from = PresentationFit.RULES.poles().get(pa.family()), to = PresentationFit.RULES.poles().get(pb.family());
                    boolean crosses = from.equals("positive") && (to.equals("negative") || to.equals("vacant"))
                            || from.equals("negative") && (to.equals("positive") || to.equals("vacant"));
                    boolean mild = pb.intensity() <= 1 || pb.tags().contains("startle") || pa.intensity() <= 1;
                    assertFalse(crosses && !mild, a + " -> " + b + " in " + order(phases));
                }
    }

    @Test void theSmileOfAParentStopsOnTheStartleThenTheTimidOneIsHorrified() {
        for (var t : new MindMood.Traits[] {BOLD, TIMID}) {
            var phases = childHurt(t).phases(AT - 20);
            assertEquals("happy", phases.getFirst().face());
            assertEquals("surprise", phases.get(1).face(), "the startle is the in-between step " + order(phases));
        }
        assertTrue(order(childHurt(BOLD).phases(AT - 20)).contains("confused_small"), "the bold one is soon only worried");
        assertTrue(first(childHurt(TIMID).phases(AT - 20), "horrified") >= 0, "the timid one is horrified " + order(childHurt(TIMID).phases(AT - 20)));
    }

    @Test void theComfortedChildSmilesThroughTearsFirstAndTheBoldSooner() {
        for (var t : new MindMood.Traits[] {BOLD, TIMID}) {
            var phases = comforted(t).phases(AT - 20);
            int tearful = first(phases, "teary_smile"), smile = first(phases, "closed_smile");
            assertTrue(tearful >= 0 && smile > tearful, "the comfort row opens on its lead-in " + order(phases));
        }
        var bold = comforted(BOLD).phases(AT - 20);
        var timid = comforted(TIMID).phases(AT - 20);
        assertTrue(first(bold, "satisfied") < first(timid, "satisfied"), "the bold child is content again sooner " + bold + " " + timid);
    }

    @Test void theThunderStartlesBothAndTheTimidStaysAfraidLonger() {
        var bold = thunder(BOLD);
        var timid = thunder(TIMID);
        assertEquals("surprise", bold.phases(AT - 20).get(1).face());
        assertEquals("surprise", timid.phases(AT - 20).get(1).face());
        assertTrue(fearful(bold.faces) < fearful(timid.faces), fearful(bold.faces) + " vs " + fearful(timid.faces));
        assertTrue(bold.mood.comfort() > timid.mood.comfort(), "the bold one is further back to calm");
    }

    private static int fearful(List<String> faces) {
        int n = 0;
        for (var face : faces) if (FaceRules.Mood.of(face) == FaceRules.Mood.FEAR) n++;
        return n;
    }

    @Test void theDazedStareComesThroughABlankLook() {
        for (var t : new MindMood.Traits[] {BOLD, TIMID}) {
            var phases = dazed(t).phases(AT - 20);
            int blank = first(phases, "blank_confused"), dull = first(phases, "flick_dull");
            assertTrue(blank > 0 && dull > blank, order(phases).toString());
        }
    }

    @Test void theFreezingBodyShowsItsCharacterThenTheColdCutsIn() {
        var bold = order(freezing(BOLD, true).phases(AT - 20));
        var timid = order(freezing(TIMID, false).phases(AT - 20));
        assertTrue(bold.contains("endure") && !bold.contains("afraid"), bold.toString());
        assertTrue(timid.contains("afraid"), timid.toString());
        assertEquals("frozen", bold.getLast());
        assertEquals("frozen", timid.getLast());
    }

    @Test void theLoserFoldsAndTheTimidStaysCowedLonger() {
        var bold = contestLoss(BOLD, 40).phases(0);
        var timid = contestLoss(TIMID, 20).phases(0);
        for (var phases : List.of(order(bold), order(timid))) {
            assertEquals("puff_open", phases.getFirst());
            assertTrue(phases.contains("braced_glare") && phases.contains("surprise") && phases.contains("afraid"), phases.toString());
        }
        assertTrue(bold.get(order(bold).indexOf("afraid")).ticks() < timid.get(order(timid).indexOf("afraid")).ticks(), bold + " " + timid);
    }

    @Test void anInterruptedLeadInGivesWayToTheNextBeatWithNothingLeftBehind() {
        // A comfort row is cut by a fright in the middle of its tearful lead-in: the fright's own startle shows, and the smile the lead-in
        // was leading to never shows afterwards (nothing was parked behind the lead).
        var b = new Body(BOLD, -.8f);
        b.mood.restore(-.8f, 2, "sad");
        b.gate.show("cry", new FaceRules.Ask(false, false, true, false, ""), 0, b.mood);
        b.now = 40;
        assertEquals("teary_smile", b.play("joy.comfort_nuzzle", ""));
        b.run(10);
        assertEquals("teary_smile", b.faces.getLast());
        b.mood.spike(3);
        b.play("fear.thunder_clap", "");
        b.activity = "confused_small";
        b.run(200);
        var phases = order(b.phases(0));
        assertEquals("surprise", phases.get(1), phases.toString());
        assertFalse(phases.contains("closed_smile"), "the interrupted lead's smile is gone with it " + phases);
        // A background crossing interrupted by a beat: the bridge stops where it is and the beat plays as authored.
        var g = new FaceRules.Gate();
        var calm = new MindMood();
        calm.restore(.3f, 1, null);
        g.show("cry", new FaceRules.Ask(false, false, true, false, ""), 0, calm);
        assertEquals("neutral", g.show("happy", new FaceRules.Ask(false, false, false, false, ""), 40, calm).face());
        assertEquals("surprise", g.show("surprise", new FaceRules.Ask(false, false, true, false, ""), 45, calm).face());
    }

    @Test void aReloadInTheMiddleOfARecoveryStillHoldsTheSmileBack() {
        // The mood is saved (MindLife.save/load); the faces shown are not. A body reloaded while still low does not smile at once: the
        // saved comfort holds the smile its idle asks for, as it did before the reload, with no bridge invented for the faces it lost.
        var before = new Body(TIMID, -.8f);
        before.mood.restore(-.8f, 2, "sad");
        before.activity = "closed_smile";
        before.run(20 * 5);
        assertFalse(before.faces.getLast().equals("closed_smile"), before.faces.getLast());
        var reloaded = new Body(TIMID, 0);
        reloaded.mood.restore(before.mood.comfort(), before.mood.activation(), before.mood.low());
        reloaded.activity = "closed_smile";
        reloaded.run(1);
        assertEquals(before.faces.getLast(), reloaded.faces.getLast(), "the same resting face after the reload");
        var forgotten = new Body(TIMID, .1f);
        forgotten.activity = "closed_smile";
        forgotten.run(1);
        assertEquals("closed_smile", forgotten.faces.getLast(), "only the saved low holds it back");
        int climb = 0;
        while (!reloaded.faces.getLast().equals("closed_smile") && climb++ < 20 * 120) reloaded.tick();
        assertTrue(climb > 20 * 10 && climb < 20 * 120, "it smiles once its comfort has climbed back: " + climb);
    }
}
