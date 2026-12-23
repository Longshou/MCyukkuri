package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.dialogue.ReactionSpeech;
import io.github.longshou.mcyukkuri.dialogue.SpeechTurn;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.mind.EmotionEvent;
import io.github.longshou.mcyukkuri.mind.Ousting;
import io.github.longshou.mcyukkuri.mind.Ousting.Answer;
import io.github.longshou.mcyukkuri.motor.ContactGeometry;
import io.github.longshou.mcyukkuri.social.SeveranceVerdict.Verdict;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * The one way a driven-out individual leaves: it stares at whoever drove it, pleads or protests by its own character (a pleader steps
 * up to the driver, which turns it away), turns and walks off with looks back the more attached it is, and is done once it stands
 * dry and beyond the range it was driven out of. The mould exile ({@code settlement/MoldExile}) and the overload severance
 * ({@code family/DrivenOut}) both run this; each decides, from its own facts, when the walk counts as a departure.
 */
public final class Departure {
    public enum Status { RUNNING, OUT, FAILED }

    /**
     * What one departure is from. {@code about} is whom its hurt is about, {@code power} how hard it hits; {@code repeat} marks a second
     * leave-taking (it neither pleads nor protests again); {@code severance} is the overload severance's own kind (a parent driving her child
     * out), which adds its beats and keeps an aloof child's sulk; {@code approach} lets a pleader step up to the driver; {@code resistLine}
     * is what a protester says (none for a driven child); {@code onTurn} is told the answer when it turns to go.
     */
    public record Terms(String category, String label, Vec3 centre, int radius, YukkuriEntity driver, UUID about, float power,
                        boolean repeat, boolean byGuardian, boolean severance, boolean approach, String resistLine,
                        Consumer<Answer> onTurn, BooleanSupplier interceding) {
        public Terms(String category, String label, Vec3 centre, int radius, YukkuriEntity driver, UUID about, float power,
                     boolean repeat, boolean byGuardian, boolean severance, boolean approach, String resistLine, Consumer<Answer> onTurn) {
            this(category, label, centre, radius, driver, about, power, repeat, byGuardian, severance, approach, resistLine, onTurn, () -> false);
        }
    }

    /** Ticks it keeps walking beyond the range once a caller extends it; ticks a turned-away pleader still stands after a rebuff. */
    private static final int EXIT_CLEARANCE = 1, REBUFF_HOLD = 30, APPROACH_AFTER = 10, REBUFF_WAIT = 40;
    /** Maximum window (ticks) a driven child delays turning while a bold sibling steps in, pleads, and yields (a plea, never a veto). */
    private static final long INTERCEDE_WINDOW = 360;
    /** Total deadline window (ticks) for a pleader closing in on its driver (60 s: the 16 blocks she watches it from). */
    private static final long APPROACH_WINDOW = 1200;
    /** The temper a shove adds (a pleader with boldness 45 and self-control 70 sits at .23 and flares at .5; one with boldness 30 never does). */
    private static final double SHOVE_ANGER = .3;
    /** Ticks its turning-away face is kept before a look back or mid-walk mutter may replace it; blocks it must walk before either. */
    private static final int TURN_SHOW = 40, SHOCK_HOLD = 45, FLICK_PAUSE = 24;
    /** The cold sulker's hmph is renewed in this long a hold across the walk, so it never drops to a plain face before its mutter. */
    private static final int SULK_FACE_HOLD = 60;
    private static final double LOOK_BACK_WALK = 2.0;
    /** Speech priority for severance/departure beats so a line is not muted by the beat that just ended. */
    private static final int SAY_PRIORITY = 4;
    /** Total deadline window (ticks) for the walk out. Progress failures come from {@link GoTo.Travel}. */
    private static final long WALK_WINDOW = 4000;
    private static final int[] EXIT_ANGLES = {0, 45, -45, 90, -90, 135, -135, 180};

    private final YukkuriEntity entity;
    private final GoTo.Travel approachWalk = new GoTo.Travel();
    private final GoTo.Travel retreatWalk = new GoTo.Travel();
    private Terms terms;
    private Vec3 destination, outward, turnPos;
    /** The dry stands beyond the range not tried yet, the shortest way first, and where they were surveyed from. */
    private final Deque<Vec3> exits = new ArrayDeque<>();
    private Vec3 surveyedAt;
    private int ticks, extra, shockTicks, answerTicks, lookBacks, lookBackTicks, atDriver, turnedAt = -TURN_SHOW;
    private long turnExpiresAt, intercedeUntil, approachDeadline, walkDeadline;
    private boolean resists, pleads, turned, rebuffed, listened, muttered, approachGaveUp;
    private Answer answer;
    private String failure = "";

    public Departure(YukkuriEntity entity) {
        this.entity = entity;
    }

    /** Decides the beats of a fresh departure from the individual's own character. */
    public void begin(Terms terms) {
        this.terms = terms;
        var t = entity.life().personality().temperament();
        ticks = extra = lookBackTicks = atDriver = 0;
        forgetExits();
        turnExpiresAt = intercedeUntil = approachDeadline = walkDeadline = 0;
        approachWalk.stop();
        retreatWalk.stop();
        turned = rebuffed = listened = muttered = approachGaveUp = false;
        turnedAt = -TURN_SHOW;
        failure = "";
        resists = !terms.repeat() && t.is(Gate.PROTESTS_EXILE);
        // Whether it begs is its own character: attached or fond of the one driving it, and not too proud or selfish to ask.
        pleads = !resists && terms.driver() != null && !t.is(Gate.HARSH) && (t.is(Gate.ATTACHED)
                || YukkuriWorldData.get((net.minecraft.server.level.ServerLevel) entity.level())
                        .affinity(entity.getUUID(), terms.driver().getUUID()) >= BondLevels.AFFINITY_CLOSE);
        answer = Ousting.answer(t);
        boolean severedFresh = terms.severance() && !terms.repeat();
        shockTicks = severedFresh && !resists && answer != Answer.SHRUG ? SHOCK_HOLD : 0;
        answerTicks = resists ? 50 + t.boldness() / 3
                : pleads ? shockTicks + 50 + t.attachment() / 2
                : severedFresh && answer == Answer.SHRUG ? 45 + (100 - t.attachment()) / 3
                : !terms.repeat() && answer != Answer.SHRUG ? shockTicks + 40 + (100 - t.boldness()) / 3 : 0;
        lookBacks = answer == Answer.FAREWELL ? t.is(Gate.DEVOTED_KIN) ? 2 : 1 : 0;
        if (terms.repeat() && terms.driver() == null) {
            ticks = answerTicks + 1;
            lookBacks = 0;
        }
        aim();
    }

    /** A departure cut short goes on where it stopped: a plea and a turn already made are not repeated. */
    public void resume(Terms terms) {
        this.terms = terms;
        ticks = turned ? answerTicks : 0;
        turnedAt = -TURN_SHOW;
        turnExpiresAt = intercedeUntil = approachDeadline = walkDeadline = 0;
        listened = approachGaveUp = false;
        lookBackTicks = atDriver = 0;
        forgetExits();
        approachWalk.stop();
        retreatWalk.stop();
        aim();
    }

    private void aim() {
        var centre = terms.centre();
        outward = entity.position().subtract(centre).multiply(1, 0, 1).normalize();
        if (outward.lengthSqr() == 0 && terms.driver() != null)
            outward = entity.position().subtract(terms.driver().position()).multiply(1, 0, 1).normalize();
        if (outward.lengthSqr() == 0) outward = new Vec3(0, 0, 1);
    }

    public boolean turned() { return turned; }
    public boolean pleads() { return pleads; }
    public boolean resists() { return resists; }
    public Answer answer() { return answer; }
    public int lookBacks() { return lookBacks; }
    public String failure() { return failure; }
    /** The pleader has stepped up to its driver and stands within her reach. */
    public boolean atDriver() { return atDriver > 0; }
    /** Whether it is still in the hold of its plea or protest, before it turns to go. */
    public boolean holding() { return ticks <= answerTicks && !turned; }

    /** The driver turned a pleader away: its plea is over after a short moment, and it turns to go. A shove is a hurt of its own: how
     *  it answers then is settled again with {@link #SHOVE_ANGER} added to its temper (a bold or quick-tempered pleader flares up, a meek
     *  or self-controlled one still cries or shrugs). */
    public void rebuff(boolean shoved) {
        rebuffed = true;
        answerTicks = Math.min(answerTicks, ticks + REBUFF_HOLD);
        if (!shoved) return;
        answer = Ousting.answer(entity.life().personality().temperament(), SHOVE_ANGER);
        if (answer != Answer.FAREWELL) lookBacks = 0;
    }

    /** It is not out yet: walks on for {@code blocks} more beyond the range. */
    public void extend(int blocks) {
        extra += blocks;
        forgetExits();
        retreatWalk.stop();
    }

    public void stop() {
        approachWalk.stop();
        retreatWalk.stop();
    }

    /** Whether it has been extended past the range it was driven out of (it keeps walking after the departure is settled). */
    public boolean extended() { return extra > 0; }

    public String activity() {
        if (ticks <= answerTicks) {
            if (resists) return Behaviors.MOLD_RESIST;
            if (shockTicks > 0 && ticks <= shockTicks) return null;
            if (answer == Answer.SHRUG) return null;
            return pleads || !terms.severance() ? Behaviors.MOLD_PLEAD : null;
        }
        return answer != Answer.FAREWELL ? null : lookBackTicks > 0 ? Behaviors.MOLD_LOOK_BACK : Behaviors.MOLD_LEAVE;
    }

    private int clearRange() { return terms.radius() + EXIT_CLEARANCE + extra; }

    public Status tick() {
        ticks++;
        var driver = terms.driver();
        // A begging, shocked, scoffing or protesting one starts at once, to the face of the one driving it; non-guardian shrugs just turn to go.
        // Each beat that speaks waits for its own last line (and the gap after it) and for its neighbours' turn.
        boolean speakingBeat = extra == 0 && (ticks == 1 && answerTicks > 0 && !terms.repeat()
                || shockTicks > 0 && ticks == shockTicks + 1 && !terms.repeat()
                || ticks == answerTicks + 1);
        if (speakingBeat) {
            long now = entity.level().getGameTime();
            if (turnExpiresAt == 0) turnExpiresAt = now + SpeechTurn.MAX_WAIT;
            if (!entity.quiet() || entity.speechTurn(turnExpiresAt).defer()) {
                if (driver != null && ticks <= answerTicks) entity.getLookControl().setLookAt(driver, 30, 30);
                if (!listened && ticks == 1 && terms.severance() && !terms.repeat()) {
                    listened = true;
                    String face = SeveranceReaction.childListenFace(entity.life().personality().temperament(), resists, answer);
                    entity.forceReaction(face, "", FaceRules.Tier.MEDIUM);
                }
                ticks--;
                return Status.RUNNING;
            }
            turnExpiresAt = 0;
        }
        if (ticks <= answerTicks) {
            hold(driver);
            return Status.RUNNING;
        }
        if (ticks == answerTicks + 1 && !turned) turnAway();
        if (entity.reactionAction() == YukkuriAction.STAMP
                || entity.reactionAction() == YukkuriAction.MOOD_FLICK && ticks - turnedAt < FLICK_PAUSE) return Status.RUNNING;
        // A severed aloof child keeps its sulk the whole walk: the turn's hold is topped up as it lapses, so the cold face cannot drop to a
        // plain one between the turn and the mid-walk mutter (a running clip or another beat's hold refuses the top-up).
        if (terms.severance() && !terms.repeat() && answer == Answer.SHRUG && turned && entity.reactionAction() == null)
            entity.holdReaction("hmph", "", SULK_FACE_HOLD);
        if (lookBackTicks > 0) {
            retreatWalk.stop();
            SurfaceApproach.stopWalking(entity);
            SurfaceApproach.face(entity, SurfaceApproach.yaw(entity.position(), terms.centre()));
            lookBackTicks--;
            return Status.RUNNING;
        }
        // Looks back at about half way and near the edge of the range (attached ones), the goodbye at the last, once it has actually walked.
        // One that was told near the edge is beyond it before its turn has been seen or its plea is out: it says its goodbye there.
        double out = Math.sqrt(entity.position().subtract(terms.centre()).horizontalDistanceSqr()) / terms.radius();
        boolean walked = turnPos == null || entity.position().subtract(turnPos).horizontalDistanceSqr() >= LOOK_BACK_WALK * LOOK_BACK_WALK;
        int clear = clearRange();
        boolean beyond = entity.position().subtract(terms.centre()).horizontalDistanceSqr() >= clear * clear
                && entity.onGround() && SurfaceApproach.stands(entity, entity.position());
        if (lookBacks > 0 && (walked || beyond) && ticks - turnedAt >= TURN_SHOW && out >= (lookBacks == 2 ? .45 : .8) && entity.quiet()) {
            lookBacks = beyond ? 0 : lookBacks - 1;
            lookBackTicks = 40 + entity.life().personality().attachment() / 4;
            retreatWalk.stop();
            SurfaceApproach.stopWalking(entity);
            String line = lookBacks == 0 ? (terms.severance() ? "sever_look_back" : "mold_leave") : "";
            String style = terms.severance() ? SeveranceReaction.speechStyle(entity.life().personality().temperament()) : null;
            // The look back keeps the walk's tearful face (a long hold: the turn's own face must not drop to the default mid-walk).
            Performances.play(entity, "sad.look_back", Facts.of(""));
            boolean spoken = !line.isEmpty() && entity.speakCue(line, style, SAY_PRIORITY);
            entity.beat("look_back", spoken ? line : "");
            GameplayLog.event(entity, terms.category(), "{} looked back left={} out={}", terms.label(), lookBacks, Math.round(out * 100) / 100.0);
            return Status.RUNNING;
        }
        // An aloof severed child never looks back, but mutters once mid-walk so its sulk carries through the whole departure without tears.
        if (terms.severance() && !terms.repeat() && answer == Answer.SHRUG && !muttered && walked && ticks - turnedAt >= TURN_SHOW
                && out >= .55 && entity.quiet()) {
            muttered = true;
            String style = SeveranceReaction.speechStyle(entity.life().personality().temperament());
            var mutter = Facts.of("");
            Performances.play(entity, "anger.depart_mutter", mutter);
            boolean spoken = entity.speakCue("sever_cold_mutter", style, SAY_PRIORITY);
            entity.beat("sulk_mutter", spoken ? "sever_cold_mutter" : "");
            GameplayLog.event(entity, terms.category(), "{} sulk muttered out={}", terms.label(), Math.round(out * 100) / 100.0);
        }
        long now = entity.level().getGameTime();
        if (walkDeadline == 0) walkDeadline = now + WALK_WINDOW;
        if (beyond) {
            retreatWalk.stop();
            SurfaceApproach.stopWalking(entity);
            return lookBacks > 0 && now < walkDeadline ? Status.RUNNING : Status.OUT;
        }
        if (now >= walkDeadline) return fail("walk_limit");
        if (destination == null && !nextRetreat()) return fail("no_dry_exit");
        var target = destination;
        var outcome = retreatWalk.tick("departure_retreat", entity, target, 1, walkDeadline,
                () -> SurfaceApproach.arrived(entity, target));
        if (outcome == IntentRunner.Result.DONE) destination = null;
        else if (outcome == IntentRunner.Result.EXHAUSTED || outcome == IntentRunner.Result.LOST) {
            destination = null;
        }
        return Status.RUNNING;
    }

    private Status fail(String reason) {
        approachWalk.stop();
        retreatWalk.stop();
        failure = reason;
        return Status.FAILED;
    }

    private void hold(YukkuriEntity driver) {
        if (driver != null) entity.getLookControl().setLookAt(driver, 30, 30);
        var t = entity.life().personality().temperament();
        if (terms.severance() && !terms.repeat()) {
            if (ticks == 1) {
                var open = SeveranceReaction.childOpening(t, resists, pleads, answer);
                String line = resists && terms.resistLine() != null ? terms.resistLine() : open.line();
                FaceRules.Tier tier = answer == Answer.SHRUG ? FaceRules.Tier.LONG : FaceRules.Tier.MEDIUM;
                playBeat(open.beat(), open.clip(), open.face(), line, tier, SeveranceReaction.speechStyle(t));
            } else if (shockTicks > 0 && ticks == shockTicks + 1) {
                var follow = SeveranceReaction.childFollow(t, pleads);
                playBeat(follow.beat(), follow.clip(), follow.face(), follow.line(), FaceRules.Tier.MEDIUM, SeveranceReaction.speechStyle(t));
            }
        } else if (ticks == 1 && !terms.repeat()) {
            String line = resists ? terms.resistLine() == null ? "" : terms.resistLine() : pleads ? "mold_plea" : "";
            // One medium beat; a line longer than the beat keeps the face to its end, and the turn waits for the line (see tick).
            var facts = Facts.of(line).band(resists ? "resists" : "pleads");
            if (Performances.play(entity, "sad.scold_resist", facts))
                entity.beat(resists ? "resist" : pleads ? "plead" : "stare", line);
        }
        if (pleads && terms.approach() && driver != null && !rebuffed && ticks >= shockTicks + APPROACH_AFTER) stepUp(driver);
        // While a bold sibling is actively stepping in and pleading, hold before turning so the parent can answer it (bounded by one deadline).
        if (holdForInterceding() && ticks >= answerTicks) answerTicks = ticks + 1;
    }

    private boolean holdForInterceding() {
        if (!terms.severance() || terms.repeat() || rebuffed || !terms.interceding().getAsBoolean()) return false;
        long now = entity.level().getGameTime();
        if (intercedeUntil == 0) intercedeUntil = now + INTERCEDE_WINDOW;
        return now < intercedeUntil;
    }

    private void playBeat(String beat, YukkuriAction clip, String face, String line, FaceRules.Tier tier, String style) {
        if (clip != null) entity.forceReaction(clip, face, "", tier);
        else entity.forceReaction(face, "", tier);
        boolean spoken = !line.isEmpty() && entity.speakCue(line, style, SAY_PRIORITY);
        entity.beat(beat, spoken ? line : "");
    }

    /** A pleader goes up to the one driving it, as close as her mouth reaches, and stays there until she answers. */
    private void stepUp(YukkuriEntity driver) {
        if (ContactGeometry.inMouthReach(driver, entity)) {
            approachWalk.stop();
            SurfaceApproach.stopWalking(entity);
            if (++atDriver == 1) GameplayLog.event(entity, terms.category(), "{} pleader at parent driver={} distance={}", terms.label(),
                    driver.getUUID(), Math.round(entity.distanceTo(driver) * 100) / 100.0);
            if (holdForInterceding()) {
                atDriver = Math.min(atDriver, 1);
                if (ticks >= answerTicks) answerTicks = ticks + 1;
                return;
            }
            if (atDriver <= REBUFF_WAIT && ticks >= answerTicks) answerTicks = ticks + 1;
            return;
        }
        atDriver = 0;
        if (approachGaveUp) return;
        double spacing = (entity.getBbWidth() + driver.getBbWidth()) * .5 + .1;
        var stand = SurfaceApproach.beside(entity, driver, spacing, ContactGeometry.GRAB_HEIGHT, Double.POSITIVE_INFINITY);
        if (stand == null) return;
        long now = entity.level().getGameTime();
        if (approachDeadline == 0) approachDeadline = now + APPROACH_WINDOW;
        var result = approachWalk.tick("departure_approach", entity, stand, 1, approachDeadline,
                () -> ContactGeometry.inMouthReach(driver, entity), driver);
        if (result == IntentRunner.Result.EXHAUSTED || result == IntentRunner.Result.LOST) {
            approachGaveUp = true;
            GameplayLog.event(entity, terms.category(), "{} pleader gave up short of parent driver={} distance={}",
                    terms.label(), driver.getUUID(), Math.round(entity.distanceTo(driver) * 100) / 100.0);
            return;
        }
        if (now < approachDeadline && ticks >= answerTicks) answerTicks = ticks + 1;
    }

    /** It turns to go: the hurt of it, by character, and whatever the caller does with the answer (an onlooker's cry). */
    private void turnAway() {
        turned = true;
        turnedAt = ticks;
        turnPos = entity.position();
        approachWalk.stop();
        SurfaceApproach.stopWalking(entity);
        entity.mind().felt(EmotionEvent.OUSTED); // its own course begins after it has left (feltLoss)
        String line = ReactionSpeech.ousted(answer, terms.byGuardian());
        String style = terms.severance() ? SeveranceReaction.speechStyle(entity.life().personality().temperament()) : null;
        // The turn's face is one forced hold for the whole walk out (calming after it), not a renewal loop: the performance's
        // own beat is not refused by a reaction of another writer.
        var facts = answer == Answer.SHRUG ? Facts.of("").band(terms.severance() ? "flick" : "plain") : Facts.of("");
        String face = switch (answer) {
            case CURSE -> { Performances.play(entity, "anger.depart_curse", facts); yield Performances.face("anger.depart_curse", facts); }
            case FAREWELL -> { Performances.play(entity, "sad.parting_sob", facts); yield Performances.face("sad.parting_sob", facts); }
            case SHRUG -> { Performances.play(entity, "anger.depart_shrug", facts); yield Performances.face("anger.depart_shrug", facts); }
        };
        boolean spoken = !line.isEmpty() && entity.speakCue(line, style, SAY_PRIORITY);
        entity.beat("turn_away", spoken ? line : "");
        // The walk out starts on this one hold (no renewal loop): log the beat the scene checks for its face.
        entity.beat("walk_out", "");
        GameplayLog.event(entity, terms.category(), "{} answer={} fumes={}", terms.label(), answer, answer == Answer.CURSE);
        terms.onTurn().accept(answer);
    }

    /** After it has truly left sight, the grief or anger course begins (never before, so it neither pins nor slows the walk out).
     *  In the overload severance an aloof sulker ({@link Answer#SHRUG}) keeps a cool hmph hold and never breaks into tears, and one that
     *  cursed keeps its anger; a mould exile takes the old course whatever its answer. */
    public void feltLoss() {
        if (terms == null) return;
        var at = BlockPos.containing(terms.centre());
        if (terms.severance() && answer == Answer.SHRUG) {
            Performances.play(entity, "anger.depart_loss", Facts.of(""));
            return;
        }
        if (terms.severance() && answer == Answer.CURSE) {
            entity.mind().feeling().begin(EmotionCourse.Kind.RAGE, terms.power(), terms.about(), at);
            return;
        }
        entity.mind().feeling().wronged(terms.about(), terms.power(), at);
    }

    /**
     * A finished departure, the one place it is written: the tie is severed both ways ({@link Bonds#sever}: she does not take it back, it
     * no longer expects her, it is a stray), and a tearful parent is left with the parting feeling, which watches the road it took.
     */
    public static void parted(YukkuriEntity parent, YukkuriEntity child, Verdict verdict, String reason) {
        parted((ServerLevel) parent.level(), parent.getUUID(), parent, child, verdict, reason);
    }

    /** As {@link #parted(YukkuriEntity, YukkuriEntity, Verdict, String)}, still cutting the bond when the parent is unloaded or dead. */
    public static void parted(ServerLevel level, UUID parentId, YukkuriEntity parent, YukkuriEntity child, Verdict verdict, String reason) {
        if (parentId != null) Bonds.sever(level, parentId, parent, child, reason);
        if (parent == null || verdict != Verdict.DRIVE_TEARFUL) return;
        parting(parent, child);
    }

    /** The tearful parent's first watch at the order. Only a completed departure can displace an ebbing scare. */
    public static void partingCourse(YukkuriEntity parent, YukkuriEntity child) {
        parent.mind().feeling().begin(EmotionCourse.Kind.PARTING, .5f, child.getUUID(), child.blockPosition());
    }

    /** A home range this individual was driven out of and must not claim, nest in, or stroll back into. */
    public record BannedRange(GlobalPos centre, int radius) {
        public boolean allows(Level level, BlockPos pos) {
            if (!centre.dimension().equals(level.dimension())) return true;
            return Vec3.atBottomCenterOf(pos).subtract(Vec3.atBottomCenterOf(centre.pos())).horizontalDistanceSqr() > (double) radius * radius;
        }

        public void save(CompoundTag tag, String key) {
            var nbt = new CompoundTag();
            FamilyData.putPosition(nbt, "Centre", centre);
            nbt.putInt("Radius", radius);
            tag.put(key, nbt);
        }

        public static BannedRange load(CompoundTag tag, String key) {
            if (!tag.contains(key)) return null;
            var nbt = tag.getCompound(key);
            var pos = FamilyData.position(nbt, "Centre");
            return pos == null ? null : new BannedRange(pos, Math.max(1, nbt.getInt("Radius")));
        }
    }

    /** One choke point for every home, roof, nest, shelter, and mourn-stroll check: neither a mould exile nor a severed child settles back in its old range. */
    public static boolean allowsAddress(YukkuriEntity entity, BlockPos pos) {
        return entity.moldExile().allowsAddress(pos) && entity.drivenOut().allowsAddress(pos);
    }

    /** The one who stays shows the parting face at once (over whatever a passing reaction still wears) and the beat records what is shown. */
    public static void parting(YukkuriEntity stays, YukkuriEntity leaving) {
        stays.mind().feeling().parted(leaving.getUUID(), leaving.blockPosition());
        String face = EmotionCourse.onsetFace(EmotionCourse.Kind.PARTING);
        stays.forceReaction(face, "", FaceRules.Tier.MEDIUM);
        stays.beat("parting_begins", "");
    }

    private void forgetExits() {
        destination = null;
        exits.clear();
        surveyedAt = null;
    }

    /** The next stand to try. Once all are used up they are surveyed again from another place, never twice from the same one. */
    private boolean nextRetreat() {
        if (exits.isEmpty() && (surveyedAt == null || surveyedAt.distanceToSqr(entity.position()) >= 1)) surveyExits();
        destination = exits.poll();
        return destination != null;
    }

    /** By the road there, not by the crow: from inside a den the way out is its door, not the ground behind its back wall. */
    private void surveyExits() {
        surveyedAt = entity.position();
        int clear = clearRange();
        record Exit(Vec3 stand, double road) {}
        var open = new ArrayList<Exit>();
        for (int angle : EXIT_ANGLES) {
            var aim = terms.centre().add(outward.yRot((float) Math.toRadians(angle)).scale(clear + 1));
            if (!entity.level().hasChunkAt(BlockPos.containing(aim))) continue;
            var stand = SurfaceApproach.floor(entity, aim);
            if (stand == null || stand.subtract(terms.centre()).horizontalDistanceSqr() < clear * clear
                    || !SurfaceApproach.hasDryBankBuffer(entity, stand, entity.getMaxFallDistance())) continue;
            double road = SurfaceApproach.routeLength(entity, stand, null);
            if (Double.isFinite(road)) open.add(new Exit(stand, road));
        }
        open.sort(Comparator.comparingDouble(Exit::road));
        for (var exit : open) exits.add(exit.stand());
    }
}
