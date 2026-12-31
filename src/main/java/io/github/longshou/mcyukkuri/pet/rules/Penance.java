package io.github.longshou.mcyukkuri.pet.rules;

import io.github.longshou.mcyukkuri.dialogue.NativeDialogue;
import io.github.longshou.mcyukkuri.dialogue.SpeechAddress;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.status.CoverSearch;
import io.github.longshou.mcyukkuri.pet.social.BadgeSocial;
import io.github.longshou.mcyukkuri.social.Temperament;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.Set;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/**
 * The one bound performance of owning a fault in front of the owner, used by every house rule and both entrances: being caught
 * (the pet freezes, stops what it was doing and is startled) and confessing (it walked up and bowed by itself). After the opening
 * the pet lies low and shivers while it waits for the owner's answer: a stroke forgives, a scold or a blow punishes, silence leaves
 * it to withdraw uneasily. Obedience, attachment, fear and boldness pick the posture, the lines and how long it waits. When the
 * answer comes through the pet's own young (the owner scolds or strikes the child, or strokes it), a stroke is the same pardon, and a
 * punishment first makes the parent torn between guarding the child and trusting the owner ({@link StruggleOdds}). Driven by
 * {@link ConscienceGoal}; it owns the pet's face, clip and line from start to end and hands the body back to self-drive.
 */
public final class Penance {
    /** ACCUSED: owned up or slipped under the owner's questioning. CAUGHT_LIE: a denial the owner's evidence broke. */
    public enum Entrance { CAUGHT, CONFESSION, BOAST, ACCUSED, CAUGHT_LIE }
    public enum Verdict { FORGIVEN, PUNISHED }
    private enum Phase { STARTLE, MUTTER, PLEA, EXCUSE, VOW, BOW, BOAST_SHOW, BOAST_EXPECT, WAIT, AFRAID, TORN, ACT, RESOLVE, SETTLE, DONE }

    private static final int STARTLE_TICKS = 24, MUTTER_TICKS = 50, AFRAID_TICKS = 24, BOAST_SHOCK_TICKS = 50, RESOLVE_TICKS = 80, CONTACT_PATIENCE = 60;
    /** The posture a pet settles into once the owner has answered: held long enough for its last line to be heard. */
    private static final int SETTLE_TICKS = 80;
    /** The struggle looks from the child to the owner and back every second. */
    private static final int GLANCE_TICKS = 20;
    /** Stepping in front of the child or running off gives up after four seconds; the beat after the arrival holds one and a half. */
    private static final int ACT_TICKS = 120, ARRIVAL_TICKS = 30;
    /** The face of a parent torn between its child and its owner; one that will not threaten its owner keeps it while it shields. */
    private static final String TORN_FACE = "teary";
    /** The parent was not the one struck: a fright of the owner, not the victim's twenty-five. */
    private static final int TORN_FEAR_SCOLD = 8, TORN_FEAR_BLOW = 12;
    /** A punishment after a broken lie weighs this much more on its aftermath than one after a plain catch (.4 -> .55). */
    private static final float LIE_WEIGHT = .15f;
    /** Losing the badge is felt this much longer than a scold. */
    private static final float BADGE_WEIGHT = .15f;
    /** Farther than this from the owner the pet has lost its audience. */
    static final double AUDIENCE_SQ = 24 * 24;
    /** Eight seconds for the most defiant, fifteen for the most guilty; a broken lie waits three seconds longer. */
    private static final int MIN_WAIT = 160, WAIT_SPREAD = 140, LIE_WAIT = 60;
    /** The hopeful peek up at the owner: 1.2 s plus up to 0.8 s for attachment, cut by fear; a beat never shorter than the face floor. */
    private static final int PEEK_TICKS = 24, PEEK_SPAN = 16;
    /** The hopeful hop or lean after the peek: 1.2 s plus up to 0.8 s for attachment. */
    private static final int HOPE_TICKS = 24, HOPE_SPAN = 16;

    private final YukkuriEntity pet;
    private final LivingEntity owner;
    private final Entrance entrance;
    private final String rule;
    private final HouseRule houseRule;
    private final YukkuriEntity boastChild;
    private final Runnable onResolved;
    private final long startedAt;
    private Phase phase;
    private boolean fearful, mutters, guilty;
    private int window, segment;
    private long waitUntil = -1, judgedAt = -1;
    private Verdict verdict;
    private boolean blow, stripped, shown, reported, voiced, asked;
    // The child whose treatment was the answer (null when the owner's hand was on the parent), and how the parent ends its struggle.
    private YukkuriEntity child;
    private StruggleOdds.Choice struggle;
    private Vec3 stand, standFor;
    private long settledAt;
    private String outcome = "";
    // The beat on show: its clip, face and line, and when it started.
    private String beat = "", face = "", line = "";
    // The line of the beat on show is asked for and has not ended yet (said, or lost in the body's own speech slot).
    private boolean awaited;
    private YukkuriAction clip = YukkuriAction.IDLE;
    private long beatAt, holdUntil;
    private int beatTicks;

    private Penance(YukkuriEntity pet, LivingEntity owner, Entrance entrance, String rule, HouseRule houseRule,
                    YukkuriEntity boastChild, Runnable onResolved) {
        this.pet = pet;
        this.owner = owner;
        this.entrance = entrance;
        this.rule = rule;
        this.houseRule = houseRule;
        this.boastChild = boastChild;
        this.onResolved = onResolved;
        startedAt = now();
        stance();
    }

    /** Caught in the act: startled first, then the posture its stats choose. */
    static Penance caught(YukkuriEntity pet, LivingEntity owner, String rule, HouseRule houseRule) {
        var penance = new Penance(pet, owner, Entrance.CAUGHT, rule, houseRule, null, () -> {});
        pet.interruptSpeech();
        // The pet registers the owner at once: it freezes, flinches and turns to face them (see tick), gasping in its own voice.
        penance.enter(Phase.STARTLE, "startle", YukkuriAction.STARTLE, penance.mutters ? "surprise" : "horrified", "rule_gasp", STARTLE_TICKS);
        return penance;
    }

    /**
     * Owned up under the owner's questioning: it crumples and bows with its confession, or (a slip) is startled by its own words and
     * gasps. The owner is at its side, so there is no walk; the rest is the same posture, wait and answer.
     */
    static Penance accused(YukkuriEntity pet, LivingEntity owner, String rule, HouseRule houseRule, boolean slip) {
        var penance = new Penance(pet, owner, Entrance.ACCUSED, rule, houseRule, null, () -> {});
        pet.interruptSpeech();
        if (slip) penance.enter(Phase.STARTLE, "startle", YukkuriAction.STARTLE, "surprise", "question_slip", STARTLE_TICKS);
        else penance.enter(Phase.BOW, "bow", YukkuriAction.BOW, "side_teary", "question_confess", YukkuriAction.BOW.durationTicks());
        return penance;
    }

    /** The owner's evidence broke the pet's denial: it is startled like any catch, then waits longer for its answer. */
    static Penance caughtLie(YukkuriEntity pet, LivingEntity owner, String rule, HouseRule houseRule) {
        var penance = new Penance(pet, owner, Entrance.CAUGHT_LIE, rule, houseRule, null, () -> {});
        pet.interruptSpeech();
        penance.enter(Phase.STARTLE, "startle", YukkuriAction.STARTLE, penance.mutters ? "surprise" : "horrified", "lie_broken", STARTLE_TICKS);
        return penance;
    }

    /** Walked up to the owner by itself: bows with {@code openingLine} (see {@link #voiced()}), then lies low and waits. */
    static Penance confession(YukkuriEntity pet, LivingEntity owner, String rule, HouseRule houseRule, String openingLine, Runnable onResolved) {
        var penance = new Penance(pet, owner, Entrance.CONFESSION, rule, houseRule, null, onResolved);
        penance.enter(Phase.BOW, "bow", YukkuriAction.BOW, "side_teary", openingLine, YukkuriAction.BOW.durationTicks());
        return penance;
    }

    /** Whether a pet caught breaking a non-brood rule honestly thinks it was fine (smart enough to plead its case, not fearful). */
    static boolean naiveJustifies(YukkuriEntity pet, LivingEntity owner) {
        var personality = pet.life().personality();
        return personality.intelligence() > 25
                && ArcStyle.boasts(personality.temperament(), pet.pet().obedience())
                && personality.fear(owner.getUUID()) < 25;
    }

    /** Brood boasts keep their brood-specific lines; every other house rule uses generic naive self-justification lines. */
    private boolean broodBoast() { return houseRule == HouseRule.NO_SUKKIRI; }

    /**
     * Self-centred, naive pet that does not realize its breach broke a rule (replaces defiant talk-back): shows off what it did
     * (or its babies), asks the owner to be "yukkuri" and understand, expects praise, then resolves differently on pat / scold / flick / ignore.
     */
    static Penance boast(YukkuriEntity pet, LivingEntity owner, YukkuriEntity broodChild, String rule, HouseRule houseRule, Runnable onResolved) {
        var penance = new Penance(pet, owner, Entrance.BOAST, rule, houseRule, broodChild, onResolved);
        boolean bold = pet.life().personality().boldness() >= 70;
        penance.enter(Phase.BOAST_SHOW, "boast_show", bold ? YukkuriAction.PROUD : YukkuriAction.GREET,
                bold ? "smug" : "open_smile", penance.broodBoast() ? "sukkiri_boast" : "rule_boast", 55);
        return penance;
    }

    private void stance() {
        var personality = pet.life().personality();
        var temper = personality.temperament();
        int obedience = pet.pet().obedience(), fear = personality.fear(owner.getUUID());
        fearful = Temperament.ramp(fear, 15, 50) >= .5 || temper.is(Gate.TIMID);
        double guilt = (Temperament.ramp(obedience, 20, 80) + temper.attached()) / 2;
        guilty = guilt >= .5;
        // Only a bold, disobedient pet that does not fear its owner answers a catch with a mutter.
        double defiance = (1 - temper.timid()) * (1 - Temperament.ramp(obedience, 10, 45)) * (1 - Temperament.ramp(fear, 10, 40));
        mutters = (entrance == Entrance.CAUGHT || entrance == Entrance.CAUGHT_LIE) && defiance >= .5;
        window = MIN_WAIT + (int) Math.round(WAIT_SPREAD * (entrance == Entrance.BOAST ? Math.max(.35, guilt) : guilt))
                + (entrance == Entrance.CAUGHT_LIE ? LIE_WAIT : 0);
        String posture = entrance == Entrance.BOAST ? "boast" : mutters ? "mutter" : fearful ? "cower" : guilty ? "guilty" : "wary";
        GameplayLog.event(pet, "rules", "penance begin entrance={} rule={} owner={} posture={} window={} obedience={} fear={} attachment={} boldness={}",
                entrance, rule, owner.getUUID(), posture, window, obedience, fear, personality.attachment(), personality.boldness());
    }

    // ---- the owner's answer -------------------------------------------------------------------------

    /** A stroke, a scold or a blow from the owner. True while the penance can still take it, so the generic reaction stays silent. */
    boolean judged(Verdict answer, boolean hit) {
        if (phase == Phase.DONE) return false;
        if (verdict == null) {
            verdict = answer;
            blow = hit;
            judgedAt = now();
            GameplayLog.event(pet, "rules", "penance verdict={} by={} phase={} after={} via={} child={}", answer,
                    answer == Verdict.FORGIVEN ? "stroke" : stripped ? "badge" : hit ? "blow" : "scold", phase, now() - startedAt,
                    child == null ? "owner" : "child", child == null ? "-" : child.getUUID());
            if (answer == Verdict.PUNISHED && child == null) {
                pet.pet().conscience().witnessDiscipline(owner, houseRule, true, hit);
                if (entrance == Entrance.CAUGHT_LIE) pet.pet().punishedLie(owner.getUUID());
            }
        }
        return true;
    }

    /** The owner takes its badge away for this: a punishment with an ending of its own. An answer already given stands. */
    void stripped() {
        if (phase == Phase.DONE || verdict != null) return;
        stripped = true;
        judged(Verdict.PUNISHED, false);
    }

    /** The owner's answer reached the pet through its own young: the same verdict, taken once, remembering whose treatment it was. */
    boolean judgedViaChild(YukkuriEntity young, Verdict answer, boolean hit) {
        if (phase == Phase.DONE || verdict != null) return false;
        child = young;
        return judged(answer, hit);
    }

    /** From the owner's first answer to the end: the owner's own hand on the body is no emergency. */
    boolean ownerHand() { return judgedAt >= 0 && phase != Phase.DONE; }

    boolean finished() { return phase == Phase.DONE; }

    LivingEntity owner() { return owner; }

    String outcome() { return outcome; }

    /** Whether the opening line of a confession was voiced and intelligible. */
    boolean voiced() { return voiced; }

    /** The reason this performance can no longer go on, or null. Its own errands wait; real danger and a lost audience do not. */
    String lapse() {
        if (!owner.isAlive() || owner.level() != pet.level()) return "owner_gone";
        if (!pet.pet().ownedBy(owner.getUUID())) return "owner_changed";
        if (pet.distanceToSqr(owner) > AUDIENCE_SQ) return "owner_away";
        if (pet.isPassenger()) return "mounted";
        if (pet.life().isSleeping()) return "sleeping";
        if (pet.life().hasUrgentNeed()) return "urgent_need";
        if (pet.pet().conscience().endangered()) return "danger";
        return null;
    }

    /** The goal ended without a resolution (danger, the owner left): drop the held face and clip so nothing stale lingers. */
    void abandon(String why) {
        if (phase == Phase.DONE) return;
        GameplayLog.event(pet, "rules", "penance abandoned reason={} phase={} entrance={} rule={}", why, phase, entrance, rule);
        phase = Phase.DONE;
        pet.cancelReaction();
    }

    // ---- the clock ----------------------------------------------------------------------------------

    void tick() {
        if (phase == Phase.DONE) return;
        long now = now();
        if (child != null && (!child.isAlive() || child.body().dying() || child.level() != pet.level())) lostChild();
        // A parent that is stepping in front of the child or running walks; every other beat holds still and faces its focus.
        var focus = focus(now - beatAt);
        pet.getLookControl().setLookAt(focus, 30, 30);
        if (stand == null) {
            SurfaceApproach.halt(pet);
            SurfaceApproach.face(pet, SurfaceApproach.yaw(pet.position(), focus.position()));
        }
        if (!reported && !awaited && now - beatAt >= 2) report();
        long age = now - beatAt;
        // The startle is not a choice, and a struggle plays out once begun: neither takes another answer (nor does the settling after the verdict).
        // A confession's opening bow also finishes its line before an answer already given takes effect.
        boolean playing = phase == Phase.STARTLE || phase == Phase.AFRAID || phase == Phase.TORN || phase == Phase.ACT || phase == Phase.RESOLVE
                || phase == Phase.SETTLE || phase == Phase.BOW;
        if (verdict != null && !playing) {
            answer();
            return;
        }
        switch (phase) {
            case STARTLE -> { if (age >= STARTLE_TICKS && (verdict != null || line.isEmpty() || spent(now, age))) { if (verdict != null) answer(); else posture(); } }
            case MUTTER -> { if (spent(now, age)) excuse(); }
            case PLEA -> { if (spent(now, age)) { if (beat.equals("apology")) apologyFollows(); else lieLow(); } }
            case EXCUSE, VOW -> { if (spent(now, age)) lieLow(); }
            case BOW -> { if (spent(now, age)) { if (verdict != null) answer(); else lieLow(); } }
            case BOAST_SHOW -> { if (spent(now, age)) boastExpect(); }
            case BOAST_EXPECT -> { if (spent(now, age)) lieLow(); }
            case WAIT -> { if (now >= waitUntil) resolve(); else if (spent(now, age)) lieLow(); }
            case AFRAID -> { if (age >= beatTicks && (line.isEmpty() || spent(now, age))) resolve(); }
            case TORN -> { if (age >= beatTicks) act(); }
            case ACT -> acting(now, age);
            case RESOLVE -> resolving(now, age);
            case SETTLE -> { if (spent(now, age)) end(now); }
            default -> {}
        }
        if (phase == Phase.STARTLE && age >= STARTLE_TICKS && !awaited && clip == YukkuriAction.STARTLE) {
            clip = YukkuriAction.BRACE;
            show(false);
        }
        if (phase != Phase.DONE && phase != Phase.RESOLVE && (!pet.hasReaction() || now >= holdUntil - 4)) show(false);
    }

    /** Whom the head and body turn to: the owner, except while torn (child, owner, child ...), glancing at the boasted baby, and while the child is being pardoned. */
    private LivingEntity focus(long age) {
        if (phase == Phase.BOAST_EXPECT && boastChild != null && boastChild.isAlive() && age < beatTicks / 2) return boastChild;
        if (child == null) return owner;
        if (phase == Phase.TORN) return age / GLANCE_TICKS % 2 == 0 ? child : owner;
        return phase == Phase.RESOLVE && verdict == Verdict.FORGIVEN ? child : owner;
    }

    /** Second beat of a boasting pet: glances proudly toward its baby (if any), then back to the owner asking them to understand. */
    private void boastExpect() {
        boolean bold = pet.life().personality().boldness() >= 70;
        enter(Phase.BOAST_EXPECT, "boast_expect", YukkuriAction.SWAY, bold ? "open_smile" : "flushed_smile",
                broodBoast() ? "sukkiri_boast_ask" : "rule_boast_ask", 60);
    }

    /** The child died or went away under the answer: no struggle for it (grief is the body's own), the parent takes what is left of the ending. */
    private void lostChild() {
        GameplayLog.event(pet, "rules", "penance child lost child={} phase={} entrance={} rule={}", child.getUUID(), phase, entrance, rule);
        child = null;
        stand = null;
        if (phase == Phase.TORN || phase == Phase.ACT) {
            SurfaceApproach.halt(pet);
            resolve();
        }
    }

    /** After the startle: the defiant mutter, the afraid one's plea for mercy, or the apology. */
    private void posture() {
        if (mutters) enter(Phase.MUTTER, "mutter", YukkuriAction.BRACE, "down_angry", "rule_mutter", MUTTER_TICKS);
        else if (fearful) {
            String face = pet.life().personality().fear(owner.getUUID()) >= 25 ? "horrified" : "teary_frown";
            enter(Phase.PLEA, "plea", YukkuriAction.COWER, face, "rule_beg", 60);
        } else enter(Phase.PLEA, "apology", YukkuriAction.BOW, guilty ? "ashamed" : "side_teary", "caught_guilty", YukkuriAction.BOW.durationTicks());
    }

    /** The mutterer gives its reason, still bracing, and apologises small: it is afraid of the owner's answer even if it will not say so. */
    private void excuse() {
        enter(Phase.EXCUSE, "excuse", YukkuriAction.BRACE, "down_angry", "rule_excuse_defiant", 50);
    }

    /** The apology goes on: a guilty pet swears never again with its face hidden, a wary one gives its small reason. */
    private void apologyFollows() {
        if (guilty) enter(Phase.VOW, "vow", YukkuriAction.HIDE_FACE, "side_teary", "rule_vow", 50);
        else enter(Phase.EXCUSE, "excuse", YukkuriAction.DROOP, "confused_small", "rule_excuse", 50);
    }

    /** Whether the beat on show has run its time and its line (if any) has been said: only then the next beat may start. */
    private boolean spent(long now, long age) {
        return age >= beatTicks && !awaited && now >= pet.speechEnd();
    }

    /** The owner answered: a scold or blow shatters a boasting pet's naive illusion or a mutterer's bravado before resolving. */
    private void answer() {
        if (verdict == Verdict.PUNISHED && child != null) torn();
        else if (verdict == Verdict.PUNISHED && entrance == Entrance.BOAST) {
            pet.interruptSpeech();
            fearful = true;
            enter(Phase.AFRAID, "afraid", YukkuriAction.TREMBLE, blow ? "horrified" : "surprise",
                    broodBoast() ? "sukkiri_boast_shock" : "rule_boast_shock", BOAST_SHOCK_TICKS);
        } else if (verdict == Verdict.PUNISHED && mutters && !fearful) {
            pet.interruptSpeech();
            fearful = true;
            enter(Phase.AFRAID, "afraid", YukkuriAction.TREMBLE, "horrified", "", AFRAID_TICKS);
        } else resolve();
    }

    /**
     * The owner punished the pet's own young in front of it: the parent is torn between guarding the child and trusting the owner.
     * Its numbers pick how it ends once, here ({@link StruggleOdds}); the fear it takes is how obedience is taught, not a penalty on the owner.
     */
    private void torn() {
        pet.interruptSpeech();
        var personality = pet.life().personality();
        int obedience = pet.pet().obedience(), fear = personality.fear(owner.getUUID());
        double guilt = (Temperament.ramp(obedience, 20, 80) + personality.temperament().attached()) / 2;
        var scores = StruggleOdds.score(personality.attachment(), personality.boldness(), personality.trust(child.getUUID()), fear,
                obedience, guilt, mobile());
        struggle = scores.choice();
        pet.pet().disciplined(owner.getUUID(), blow, blow ? TORN_FEAR_BLOW : TORN_FEAR_SCOLD);
        int ticks = scores.struggleTicks();
        GameplayLog.event(pet, "rules", "penance torn choice={} child={} guard={} trust={} shield={} plead={} escape={} ticks={} blow={} entrance={} rule={}",
                struggle, child.getUUID(), scores.guard(), scores.trust(), scores.shield(), scores.plead(), scores.escape(), ticks, blow,
                entrance, rule);
        enter(Phase.TORN, "torn", YukkuriAction.TREMBLE, TORN_FACE, "", ticks);
    }

    /** A body that can step in front of the child or run: not weak, leashed, off the ground or carrying. */
    private boolean mobile() {
        return pet.onGround() && !pet.isLeashed() && !pet.body().weak() && !pet.family().carry().carrying();
    }

    /** How the struggle ends: in front of the child, begging the owner, bowing to the owner's right, or (rarely) running. */
    private void act() {
        stand = null;
        settledAt = -1;
        switch (struggle) {
            case SHIELD -> {
                // A puff at its own owner is a threat (M1): only a low-quality or arrogant non-predator puffs through its tears;
                // predators and ordinary parents brace in front of the child, still torn (E10).
                boolean threatens = !pet.getVariant().isPredator() && pet.pet().puffsAtOwner();
                enter(Phase.ACT, "shield", threatens ? YukkuriAction.PUFF : YukkuriAction.BRACE, threatens ? "puff_teary" : TORN_FACE,
                        threatens ? "protect_threat" : "protect_shield", ACT_TICKS);
                if (inFront(pet.position()) && pet.distanceToSqr(child) <= 2.25) settledAt = now();
                else if ((stand = shieldStand()) == null) settledAt = now();
                GameplayLog.event(pet, "rules", "penance step toward=child stand={} child={}", stand != null, child.getUUID());
            }
            case PLEAD -> enter(Phase.ACT, "plead", YukkuriAction.BEG, "teary", "plea_spare", 50);
            case SUBMIT -> enter(Phase.ACT, "submit", YukkuriAction.BOW, "ashamed", "", YukkuriAction.BOW.durationTicks());
            case ESCAPE -> {
                enter(Phase.ACT, "flee", YukkuriAction.FLEE, "horrified", "", ACT_TICKS);
                stand = CoverSearch.escapeStand(pet, owner, 6, Set.of());
                if (stand == null) settledAt = now();
                GameplayLog.event(pet, "rules", "penance step toward=away stand={} child={}", stand != null, child.getUUID());
            }
        }
    }

    /** On the owner's side of the child, where the owner's hand would meet the parent first. */
    private boolean inFront(Vec3 at) {
        var toOwner = owner.position().subtract(child.position()).multiply(1, 0, 1).normalize();
        var side = at.subtract(child.position()).multiply(1, 0, 1).normalize();
        return side.dot(toOwner) > .8;
    }

    /** A stand on the owner's side of the child where it is now (a scolded child runs, so the stand follows it). */
    private Vec3 shieldStand() {
        standFor = child.position();
        // The owner stands between the mother and the far-side stand as often as not: the stand keeps clear of the owner
        // and the search routes round that body so the parent does not push into them.
        return SurfaceApproach.beside(pet, standFor, (pet.getBbWidth() + child.getBbWidth()) / 2 + .1, owner,
                at -> inFront(at) && !overlapsChild(at));
    }

    private boolean overlapsChild(Vec3 at) {
        return pet.getBoundingBox().move(at.subtract(pet.position())).deflate(.005).intersects(child.getBoundingBox());
    }

    private void acting(long now, long age) {
        if (stand != null && struggle == StruggleOdds.Choice.SHIELD && child.position().distanceToSqr(standFor) > 1) {
            var moved = shieldStand();
            if (moved != null) stand = moved;
        }
        if (stand != null) {
            var result = struggle == StruggleOdds.Choice.ESCAPE ? SurfaceApproach.retreatResult(pet, stand, owner, .9)
                    : SurfaceApproach.walkResult(pet, stand, owner, .9);
            if (result == SurfaceApproach.Result.ARRIVED || result == SurfaceApproach.Result.BLOCKED) {
                GameplayLog.event(pet, "rules", "penance step end result={} after={} gap={} toward={}", result, age,
                        pet.distanceTo(struggle == StruggleOdds.Choice.ESCAPE ? owner : child), struggle == StruggleOdds.Choice.ESCAPE ? "owner" : "child");
                stand = null;
                settledAt = now;
            }
        }
        // After the arrival the pose holds a moment, then the owner's answer is taken; a walk that never arrives gives up with the beat.
        if (settledAt >= 0 ? now - settledAt >= ARRIVAL_TICKS : age >= beatTicks) {
            if (stand != null) GameplayLog.event(pet, "rules", "penance step cut after={} toward={}", age,
                    struggle == StruggleOdds.Choice.ESCAPE ? "owner" : "child");
            stand = null;
            resolve();
        }
    }

    /** The whole waiting window: a boasting parent waits expectantly then gets puzzled; a guilty one lies low and shivers. */
    private void lieLow() {
        if (waitUntil < 0) waitUntil = now() + window;
        long left = waitUntil - now();
        if (entrance == Entrance.BOAST) {
            int seg = segment++;
            if (seg == 0) {
                enter(Phase.WAIT, "boast_wait", YukkuriAction.SWAY, "open_smile", "", (int) Math.min(50, left));
            } else if (seg == 1) {
                asked = true;
                enter(Phase.WAIT, "boast_puzzle", YukkuriAction.THINK, "confused_small",
                        broodBoast() ? "sukkiri_boast_wait" : "rule_boast_wait", (int) Math.min(55, left));
            } else if (seg % 2 == 0) {
                String face = pet.life().personality().temperament().attached() >= .5 ? "side_teary" : "confused_small";
                enter(Phase.WAIT, "boast_uneasy", YukkuriAction.SHY, face, "", (int) Math.min(50, left));
            } else {
                enter(Phase.WAIT, "boast_puzzle", YukkuriAction.THINK, "confused_small", "", (int) Math.min(50, left));
            }
            return;
        }
        if (mutters && !fearful) {
            // Rotate between bracing with a frown and staring ahead with nothing left to say so defiant waiting stays alive, never frozen.
            if (segment++ % 2 == 0) enter(Phase.WAIT, "stiff", YukkuriAction.BRACE, "down_angry", "", (int) Math.min(60, left));
            else enter(Phase.WAIT, "glare_away", YukkuriAction.THINK, "speechless", "", (int) Math.min(50, left));
            return;
        }
        double fright = Temperament.ramp(pet.life().personality().fear(owner.getUUID()), 15, 50);
        double attached = pet.life().personality().temperament().attached();
        switch (segment++ % 4) {
            case 0 -> enter(Phase.WAIT, "prostrate", fearful ? YukkuriAction.COWER : guilty ? YukkuriAction.HIDE_FACE : YukkuriAction.DROOP,
                    fearful ? "horrified" : guilty ? "ashamed" : "side_teary", "",
                    (int) Math.min(Math.round(50 - 20 * fright), left));
            case 1 -> {
                // The first shiver asks, small, whether the owner is angry (the stiff defiant one says nothing).
                String asks = asked ? "" : "rule_wait";
                asked = true;
                enter(Phase.WAIT, "shiver", YukkuriAction.TREMBLE, fearful ? "horrified" : "teary_frown", asks,
                        (int) Math.min(Math.round(24 + 26 * fright), left));
            }
            case 2 -> enter(Phase.WAIT, "peek", YukkuriAction.SHY, "shy_peek", "",
                    (int) Math.min(PEEK_TICKS + (int) Math.round(PEEK_SPAN * attached * (1 - fright)), left));
            default -> {
                // The hope after the peek: a small hop for the attached and unafraid, a shy lean otherwise; the next prostrate shrinks back.
                boolean eager = !fearful && fright < .5 && attached >= .5;
                enter(Phase.WAIT, "hope", eager ? YukkuriAction.HOP : YukkuriAction.SWAY, "teary_smile", "",
                        (int) Math.min(HOPE_TICKS + (int) Math.round(HOPE_SPAN * attached), left));
            }
        }
    }

    /** What the owner did decides the ending; the pet's own state decides how it shows it. */
    private void resolve() {
        if (phase == Phase.RESOLVE) return;
        phase = Phase.RESOLVE;
        shown = false;
        // The ending is only reported once the owner's hand has let go and it is really on show (see resolving).
        reported = true;
        beatAt = now();
        pet.interruptSpeech();
        onResolved.run();
        double fear = Temperament.ramp(pet.life().personality().fear(owner.getUUID()), 15, 50);
        boolean scared = fearful || fear >= .5;
        if (verdict == Verdict.PUNISHED && child != null) {
            // The child was the one punished: its parent aches for it in silence, the struggle already said what it had to say.
            outcome = blow ? "punished_child_blow" : "punished_child_scold";
            declare("ache", scared ? YukkuriAction.COWER : YukkuriAction.DROOP, scared ? "horrified" : "teary", "");
        } else if (verdict == Verdict.PUNISHED) {
            outcome = stripped ? "punished_badge" : blow ? "punished_blow" : "punished_scold";
            if (stripped) declare("badge_lost", scared ? YukkuriAction.COWER : YukkuriAction.BEG, scared ? "horrified" : "open_cry", "badge_taken");
            else declare("punished", scared ? YukkuriAction.COWER : YukkuriAction.DROOP,
                    scared ? "horrified" : blow ? "impact_teary" : "teary_frown",
                    blow && scared ? "hurt_plea" : "scolded");
            // The punishment leaves its aftermath once the performance has shown it (a broken lie weighs heavier).
            pet.mind().feeling().disciplined(owner, EmotionCourse.Discipline.PENANCE,
                    EmotionCourse.Discipline.PENANCE.power + (entrance == Entrance.CAUGHT_LIE ? LIE_WEIGHT : 0) + (stripped ? BADGE_WEIGHT : 0));
            pet.pet().conscience().minds(houseRule, stripped);
        } else if (verdict == Verdict.FORGIVEN) {
            outcome = "forgiven";
            indulged(entrance == Entrance.BOAST);
            if (entrance == Entrance.BOAST) {
                declare("forgiven", !pet.body().weak() ? YukkuriAction.JOY_JUMP : YukkuriAction.BOW, "happy",
                        broodBoast() ? "sukkiri_boast_praised" : "rule_boast_praised");
            } else {
                declare("forgiven", fear < .5 && !pet.body().weak() ? YukkuriAction.JOY_JUMP : YukkuriAction.BOW, "teary_smile", "rule_thanks");
                // Owning up and being forgiven leaves a cautious teary-smile tail, not a leap into joy.
                pet.mind().feeling().forgiven(owner);
            }
            pet.pet().addStress(-6);
        } else {
            outcome = "withdrew";
            indulged(false);
            GameplayLog.event(pet, "rules", "penance verdict=IGNORED by=none phase=WAIT after={}", now() - startedAt);
            declare("withdraw", YukkuriAction.LOOK_AROUND, entrance == Entrance.BOAST ? "confused_small" : "side_teary", "");
            pet.pet().addStress(6);
        }
        beatTicks = RESOLVE_TICKS;
    }

    /** Found out and let off: the rule weighs less from now on, least of all after praise. */
    private void indulged(boolean praisedBoast) {
        pet.pet().indulged(owner.getUUID(), RulesMath.indulgence(entrance == Entrance.CONFESSION, praisedBoast));
        pet.pet().conscience().unminds(houseRule);
    }

    /** The beat shows once the owner's hand has let go (a stroke is a 40-tick contact, a blow a flinch), so the beat shows its own face. */
    private void resolving(long now, long age) {
        if (!shown) {
            if ((pet.operations().active() || pet.hurtTime > 0) && age < CONTACT_PATIENCE) return;
            beatAt = now;
            shown = true;
            reported = false;
            show(true);
            return;
        }
        if (age >= RESOLVE_TICKS && !awaited && now >= pet.speechEnd()) {
            if (outcome.startsWith("punished_child")) end(now); else settle();
        } else if (!pet.hasReaction() || now >= holdUntil - 4) show(false);
    }

    /**
     * The performance ends in a posture it holds, not in the verdict's pose: the pardoned bows low in relieved thanks, the punished
     * stays bowed or trembling, the ignored one slinks off apologising; a bold, disobedient pet that was not afraid keeps a tense frown.
     */
    private void settle() {
        double fear = Temperament.ramp(pet.life().personality().fear(owner.getUUID()), 15, 50);
        boolean sulky = mutters && !fearful && fear < .5;
        switch (outcome) {
            case "forgiven" -> enter(Phase.SETTLE, "settle", YukkuriAction.BOW,
                    entrance == Entrance.BOAST ? (pet.body().weak() ? "closed_smile" : "open_smile")
                            : (sulky || fearful ? "shy_peek" : "closed_smile"), "", SETTLE_TICKS);
            case "withdrew" -> enter(Phase.SETTLE, "settle", YukkuriAction.DROOP, "sad", "rule_withdraw", SETTLE_TICKS);
            default -> enter(Phase.SETTLE, "settle", sulky ? YukkuriAction.DROOP : fearful ? YukkuriAction.TREMBLE : YukkuriAction.BOW,
                    sulky ? "down_angry" : fearful ? "teary" : "ashamed", "rule_accept", SETTLE_TICKS);
        }
    }

    private void end(long now) {
        phase = Phase.DONE;
        GameplayLog.event(pet, "rules", "penance end outcome={} entrance={} rule={} ticks={}", outcome, entrance, rule, now - startedAt);
    }

    // ---- showing a beat -----------------------------------------------------------------------------

    private void declare(String name, YukkuriAction action, String expression, String event) {
        beat = name;
        clip = action;
        face = expression;
        line = event;
    }

    private void enter(Phase next, String name, YukkuriAction action, String expression, String event, int ticks) {
        phase = next;
        declare(name, action, expression, event);
        beatAt = now();
        beatTicks = Math.max(1, ticks);
        reported = false;
        show(true);
    }

    private void show(boolean speak) {
        long left = beatAt + beatTicks - now();
        // Hold comfortably past beatTicks and refresh before expiry (see tick) so no 1-tick idle gap flickers while waiting on speech.
        int ticks = speak ? Math.max(beatTicks, 120) + 10 : (int) Math.max(left, 60) + 10;
        holdUntil = now() + ticks;
        pet.holdReaction(clip, face, "", ticks);
        if (!speak) return;
        // The pose comes first; its line is an answer to the owner and waits only for the gap after the beat before it. The beat is not over
        // until the line has ended (spent).
        voiced = false;
        if (line.isEmpty()) return;
        awaited = true;
        pet.speakCueTo(BadgeSocial.reactionLine(pet, line, owner), FaceRules.Mood.lineStyle(face), 2, owner, said -> {
            awaited = false;
            var heard = NativeDialogue.byKey(pet.getDialogueKey());
            voiced = said && heard != null && (heard.events().contains(line)
                    || heard.events().contains(SpeechAddress.toward(line, pet.humanRelation(owner))));
        });
    }

    /** One line per beat with the face and clip really shown a moment after it began, and the clip the beat asked for. */
    private void report() {
        reported = true;
        GameplayLog.event(pet, "rules", "penance beat={} face={} line={} spoke={} clip={} declaredClip={} entrance={} rule={} focus={}",
                beat, pet.getExpressionId(), line.isEmpty() ? "-" : line, voiced, pet.getAnimationId(), clip.id(), entrance, rule,
                focus(now() - beatAt) == child ? "child" : "owner");
    }

    private long now() { return pet.level().getGameTime(); }
}
