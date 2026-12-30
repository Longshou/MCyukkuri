package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.dialogue.SpeechAddress;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.family.FamilyLife.Leash;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.life.SpeciesLife;
import io.github.longshou.mcyukkuri.motor.Action;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.Outcome;
import io.github.longshou.mcyukkuri.motor.action.Gesture;
import io.github.longshou.mcyukkuri.motor.action.Hop;
import io.github.longshou.mcyukkuri.motor.action.PlaceProp;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.settlement.ForageTrip;
import io.github.longshou.mcyukkuri.social.Temperament;
import io.github.longshou.mcyukkuri.social.WaitAnswer;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * Family closeness as one drive shared by every family body. A dependent young that is not kept to a home wanders around its
 * family anchor (the caring parent while it is out and awake, else the nest or the caregiver at home) instead of around itself,
 * in a comfort band widened by age and shifted by curiosity, timidity and attachment: at the edge it looks back, beyond the band
 * it hops back and now and then calls. A caring parent glances at its young and calls one that drifts to the band edge, so a warm
 * family stays gathered while a cold or selfish parent's young loosen. A young left at home watches a caregiver leave alone with
 * a short beat; its greeting on the caregiver's return is {@link io.github.longshou.mcyukkuri.social.DailyLife#welcomeHome}.
 *
 * <p>The band (far at most 8 blocks) stops short of the young's lost gate ({@link KinReunion#nearby}: near within 8 blocks in
 * sight or a caregiver present within 16 blocks): a child held here is never lost and never a search target. The
 * young's own wander is the existing {@link io.github.longshou.mcyukkuri.entity.RoamingGoal} aimed at this anchor; a parent's call
 * is the existing {@link ChildCall} beckon and the child's existing answer. Transient: a reload starts with no anchor remembered.
 */
final class FamilyTether {
    /** The young looks back at the edge, hops back beyond the band and says a line now and then, each on its own pace (ticks). */
    private static final int GLANCE = 60, HOP = 200, LINE = 1200;
    /** A young at home that sees a caregiver leave alone watches it go once per outing (ticks; blocks). */
    private static final int DEPARTURE = 1200, WATCH_LEAVE = 40;
    private static final double DEPARTURE_RANGE = 16;
    /** A caring parent looks over its young about every half minute; a cold or selfish one never does (ticks). */
    private static final int WATCH = 400, WATCH_ROUND = 120;
    /** How far into the band the young notices its edge. */
    private static final double EDGE = .65;

    /** What a young remembers of a parent it watched leave (its own sight, not the family's account): where it stood, when and where it
     *  last saw her, and whether it was told to wait (and coldly). The anchor and the lost gate read it; nothing else does. */
    private static final class Wait {
        BlockPos spot;
        Vec3 parentAt;
        long seen;
        boolean told, cold;
        /** She is still on the bank gathering her young (they come to her), not yet sitting in her hat afloat. */
        boolean gathering = true;
        /** Since it began waiting it has seen her sit in her hat afloat: only then is her being beside it again her return. A young told
         *  to wait while she still stands beside it keeps its spot until she has gone and come back. */
        boolean parted;

        Wait(BlockPos spot, Vec3 parentAt, long seen) {
            this.spot = spot;
            this.parentAt = parentAt;
            this.seen = seen;
        }
    }

    /** How often a waiting young looks back toward where she went, and how often a young holding the spot after its patience calls (ticks). */
    private static final int WAIT_LOOK = 160, WAIT_CALL = 400;

    private final FamilyLife o;
    /** Where a young on its own feet was when it last had a caregiver by it: without nest or parent it holds near this (transient). */
    private BlockPos settleSpot;
    /** The caregiver the young currently orbits (transient); null: the home holds it. */
    private UUID leashParent;
    /** The body last resolved on the young's own clock, null for the nest. */
    private YukkuriEntity anchorActor;
    /** Caregivers this young already watched leave on their current outing (transient, cleared once they are back). */
    private final Set<UUID> seenLeaving = new HashSet<>(2);
    private long nextGlance, nextHop, nextLine, nextDeparture, nextWatch, watchUntil, nextWaitLook, nextWaitCall;
    private boolean hopping;
    /** The parent this young watched leave (transient), or null. */
    private Wait wait;
    private final MotorOwner body = new MotorOwner() {
        @Override public String ownerId() { return "family_tether"; }
        @Override public boolean active() { return hopping; }
        @Override public void finished(Action action, Outcome outcome) { hopping = false; }
    };

    FamilyTether(FamilyLife owner) { o = owner; }

    private YukkuriEntity entity() { return o.entity(); }

    /** Where this young's idle wandering is held and how wide its comfort band is, or null when it may roam as it likes. */
    Leash leash() { return leash(false); }

    private Leash leash(boolean remember) {
        if (!dependent()) return null;
        var anchor = anchor(remember);
        if (anchor == null) return null;
        var band = band(entity());
        return new Leash(anchor, band.nearBlocks(), band.farBlocks());
    }

    /** A dependent young that is not kept to a home: the only young whose wander the family anchor holds. */
    private boolean dependent() {
        var e = entity();
        var family = e.family();
        return !family.adult() && e.childhood().shouldStayWithParents()
                && hasCaregiver() && !family.keptHome() && !e.isPassenger() && !e.isInWaterOrBubble()
                && !family.familyTravelling() && !family.emergencyForaging() && !e.settlement().underway()
                && (!e.expedition().active() || e.expedition().separated());
    }

    private boolean hasCaregiver() {
        for (var id : entity().family().caregiverIds()) if (id != null) return true;
        return false;
    }

    /** Smooth maturity in [0, 1] from loaded age and current body scale relative to adult size. */
    static double maturity(YukkuriEntity young) {
        var family = young.family();
        return FamilyTetherMath.maturity(family.age(), family.scale(), family.adultScale());
    }

    /** Smooth comfort band growing with age, body size, mobility/vitality and temperament (far capped at 8 blocks). */
    static FamilyTetherMath.Band band(YukkuriEntity young) {
        var traits = young.life().personality().temperament();
        double maxHealth = Math.max(1.0, young.getMaxHealth());
        return FamilyTetherMath.band(maturity(young), traits.curious(), traits.timid(), traits.attached(),
                young.life().energy(), young.getHealth() / maxHealth, young.crawler());
    }

    /** Smooth maximum distance this young will trail behind a caregiver on foot during ordinary {@code follow_parent}. */
    double trailReach() {
        var e = entity();
        var traits = e.life().personality().temperament();
        double m = maturity(e);
        double maxHealth = Math.max(1.0, e.getMaxHealth());
        double far = band(e).far();
        return FamilyTetherMath.trailReach(m, far, traits.curious(), traits.timid(), traits.attached(),
                e.life().energy(), e.getHealth() / maxHealth, e.crawler());
    }

    /** True when {@code parent} is farther than this young's current on-foot follow reach: stay near the anchor instead of trailing. */
    boolean holdsBackFromFollow(YukkuriEntity parent) {
        var e = entity();
        if (parent == null || e.family().adult() || !e.childhood().shouldStayWithParents()
                || e.isPassenger() || e.isInWaterOrBubble() || !hasCaregiver() || e.family().keptHome()) return false;
        if (!dependent() && !Fetch.prefersLift(e)) return false;
        return e.distanceTo(parent) > trailReach();
    }

    private static double edge(FamilyTetherMath.Band band) { return band.near() + EDGE * (band.far() - band.near()); }

    /** The family anchor: a perceived (or briefly remembered) caregiver within take/keep reach, a watched departure within patience,
     *  or (while not lost or lonely) the home caregiver, occupied home nest, or brief settle spot. */
    private BlockPos anchor(boolean remember) {
        var e = entity();
        var parent = presentCaregiver();
        if (remember) {
            anchorActor = parent;
            leashParent = parent == null ? null : parent.getUUID();
        }
        if (parent != null) {
            if (remember) settleSpot = null;
            return parent.blockPosition();
        }
        if (toldToStay() || waiting()) return wait.spot;
        if (o.isLost() || e.mind().seekingCompany()) {
            if (remember) anchorActor = null;
            return null;
        }
        var atHome = homeCaregiver();
        if (remember) anchorActor = atHome;
        if (atHome != null) return atHome.blockPosition();
        var nest = e.family().nestStand();
        if (nest != null && FamilySeparation.atHome(e) && expectsReturnAtHome()) return nest;
        return settleSpot;
    }

    private boolean expectsReturnAtHome() {
        var absence = o.absence();
        for (var id : entity().family().caregiverIds()) {
            if (id != null && entity().family().expectsCare(id) && absence.expectingReturn(id) && !absence.overdue(id))
                return true;
        }
        return false;
    }

    private int patience() { return WaitMath.patience(entity().life().personality().selfControl(), wait.told && wait.cold); }

    private long sinceSeen() { return o.level().getGameTime() - wait.seen; }

    /** It still holds the spot where it watched her leave: it waits its patience, then calls for as long again. */
    private boolean holding() { return wait != null && WaitMath.holding(sinceSeen(), patience()); }

    /** It watched her leave (or was told to wait) and its patience is not used up: it waits where it stands, it is not lost. */
    boolean waiting() { return wait != null && !entity().isInWaterOrBubble() && WaitMath.waiting(sinceSeen(), patience()); }

    /** It stays where it is: she is away in her hat (or told it to wait) and its patience lasts, so it does not walk after her along the bank. */
    boolean staying() { return wait != null && !wait.gathering && waiting(); }

    /** She told it to wait where it stands and its patience lasts: it does not go after her hull until she is back at its side. */
    boolean toldToStay() { return wait != null && wait.told && waiting(); }

    /** A parent it knows and sees now, or null. */
    private YukkuriEntity seenCaregiver() {
        var e = entity();
        for (var id : e.family().caregiverIds()) {
            if (id == null || !e.family().expectsCare(id) || !(o.level().getEntity(id) instanceof YukkuriEntity parent) || !parent.isAlive()
                    || !e.life().canRecognize(parent) || exiledCaregiver(e, parent)) continue;
            if (Senses.sees(e, parent)) return parent;
        }
        return null;
    }

    /** Visibly preparing or aboard a hat boat: seated on an afloat hat, setting her hat down, or hopping onto a placed hat. */
    static boolean settingOut(YukkuriEntity parent) {
        if (parent.getVehicle() instanceof PlacedHatEntity hat && hat.afloat()) return true;
        var action = parent.motor().current();
        return action instanceof PlaceProp p && p.isProp("hat")
                || action instanceof Hop hop && hop.host() instanceof PlacedHatEntity;
    }

    /** She is going away from it: sitting in her hat afloat, setting her hat down, hopping onto a placed hat, or beckoning her young before she sails (observed, never reading her intent). */
    private boolean leaving(YukkuriEntity parent) {
        return settingOut(parent)
                || parent.family().isBeckoning() && entity().family().heardBeckon(parent);
    }

    /** The young's own memory of a departure, on its 20-tick clock: it notes the parent leaving in its sight (the spot is where it stands
     *  until she is aboard), ends the wait when she is with it again or it let go, and never moves the body. */
    private void watchDeparture() {
        var e = entity();
        if (e.isPassenger()) { endWait("aboard"); return; }
        // a young in the water is not waiting: it is in trouble and cries as it always did
        if (e.isInWaterOrBubble() || e.waterDistress().active()) { endWait("in_water"); return; }
        // one that is no longer where it waits (carried or driven off its spot) is just a lost young again
        if (wait != null && leftSpot(wait.spot)) { endWait("left_spot"); return; }
        long now = o.level().getGameTime();
        var parent = seenCaregiver();
        // One she told to wait holds its spot until she has gone (sat in her hat) and is back at its side: seen across the water, or
        // still beside it before she went, she is not back. At its side again it is with her, even as she gathers for the next crossing.
        if (wait != null && wait.told) {
            if (wait.parted && parent != null && !parent.isPassenger() && e.distanceTo(parent) <= Math.max(3.5, 2 * o.followRadius()))
                endWait("reunited");
            else if (parent != null && leaving(parent)) {
                wait.parentAt = parent.position();
                wait.seen = now;
                if (parent.isPassenger()) wait.parted = true;
            } else if (!holding()) endWait("let_go");
            return;
        }
        if (parent != null && leaving(parent)) {
            if (wait == null) {
                wait = new Wait(e.blockPosition(), parent.position(), now);
                GameplayLog.event(e, "family", "child waits parent={} spot={} patience={}", parent.getUUID(), wait.spot, patience());
            } else {
                // she is still on the bank gathering: it stands where she placed it; once she sits in her hat the spot is fixed
                wait.gathering = !parent.isPassenger();
                if (wait.gathering) wait.spot = e.blockPosition();
                wait.parentAt = parent.position();
                wait.seen = now;
            }
        } else if (wait != null) {
            // in its sight and not leaving (she has landed and stands there), or truly beside it: she is with it again (or never
            // sailed). presentCaregiver() is a loose wander anchor, sticky out to a wide range for the youngs own roaming, and
            // must not stand in for actually seeing her come back (PD-29: she was still 13+ blocks off on the water, well short of
            // the child, and that stale anchor alone ended the wait, so the separation check flagged it lost before she ever told it).
            var beside = presentCaregiver();
            if (parent != null || beside != null && e.distanceTo(beside) <= Math.max(3.5, 2 * o.followRadius()))
                endWait("reunited");
            else if (!holding()) endWait("let_go");
        }
    }

    /** Carried or driven well off a spot it held to: the spot no longer says where it is. */
    private boolean leftSpot(BlockPos spot) {
        var e = entity();
        return e.distanceToSqr(Vec3.atBottomCenterOf(spot)) > square(2 * band(e).far());
    }

    private void endWait(String reason) {
        if (wait == null) return;
        GameplayLog.event(entity(), "family", "child wait ended reason={} spot={} since_seen={}", reason, wait.spot, sinceSeen());
        wait = null;
    }

    /** It was told to wait where it stands ("wait here"): from now its patience is counted on that order (a cold one shortens it). */
    void told(YukkuriEntity parent, boolean cold, boolean again, boolean answerNow) {
        var e = entity();
        if (wait == null) wait = new Wait(e.blockPosition(), parent.position(), o.level().getGameTime());
        wait.gathering = false;
        // a fresh order starts from where she is now: a parting left over from an earlier wait must not make her standing beside it
        // read as her return the moment it is told (the wait would end at once and the young would board her hull on its own)
        wait.parted = Senses.sees(e, parent) && parent.isPassenger();
        wait.told = true;
        wait.cold = cold;
        wait.seen = o.level().getGameTime();
        GameplayLog.event(e, "family", "child told to wait parent={} spot={} cold={} patience={}", parent.getUUID(), wait.spot, cold, patience());
        if (!answerNow) return;
        var answer = WaitAnswer.of(e.life().personality().temperament());
        String line = again ? answer.again() : answer.line();
        boolean shown;
        if (!line.isEmpty())
            shown = e.showWithDeferredLine(answer.clip(), answer.clip() == null ? 0 : answer.clip().durationTicks(), answer.face(), line,
                    FaceRules.Tier.MEDIUM, 2, null, parent.speechEnd(), said -> {
                        if (said.spoken()) o.call().deliverReply(null, Cue.FAMILY_CALL);
                        GameplayLog.event(e, "family", "overload left ashore answer speech tick={} event={} holdEnd={} spoken={}",
                                said.tick() < 0 ? "none" : said.tick(), line, said.holdEnd(), said.spoken());
                    });
        else if (answer.clip() != null && !e.isInWaterOrBubble())
            shown = e.showReaction(answer.clip(), answer.face(), "", answer.clip().durationTicks(), FaceRules.Tier.MEDIUM);
        else shown = e.showReaction(answer.face(), "", FaceRules.Tier.MEDIUM);
        e.getLookControl().setLookAt(parent, 30, 30);
        e.beat("left_ashore_answer", shown ? line : "");
        GameplayLog.event(e, "family", "overload left ashore child answers parent={} answer={}", parent.getUUID(), answer);
    }

    /** The caregiver beside the young now, within this young's smooth take/keep reach and perceived (or briefly remembered). */
    private YukkuriEntity presentCaregiver() {
        var e = entity();
        double m = maturity(e), far = band(e).far();
        double take = FamilyTetherMath.takeRange(m, far), keep = FamilyTetherMath.keepRange(m, far);
        if (leashParent != null) {
            if (e.family().expectsCare(leashParent) && o.level().getEntity(leashParent) instanceof YukkuriEntity kept
                    && kept.isAlive() && e.life().canRecognize(kept) && !exiledCaregiver(e, kept)
                    && present(kept) && perceivedForTether(e, kept) && e.distanceToSqr(kept) <= square(keep)) return kept;
        }
        YukkuriEntity best = null;
        double nearest = square(take);
        for (var id : e.family().caregiverIds()) {
            if (id == null || !(o.level().getEntity(id) instanceof YukkuriEntity parent) || !parent.isAlive()) continue;
            if (!e.life().canRecognize(parent) || exiledCaregiver(e, parent) || !present(parent) || !perceivedForTether(e, parent)) continue;
            double at = e.distanceToSqr(parent);
            if (at < nearest) { best = parent; nearest = at; }
        }
        return best;
    }

    /** Seen, heard speaking, near in the same space, or seen within the brief occlusion grace (no omniscient hold through hills). */
    private boolean perceivedForTether(YukkuriEntity e, YukkuriEntity parent) {
        if (FamilySeparation.near(e, parent) || Senses.sees(e, parent)) return true;
        if (parent.speaking() && Senses.hears(e, parent.getEyePosition(), null, Cue.FAMILY_CALL)) return true;
        var memory = e.component(YukkuriComponents.COMPANION_MEMORY);
        var entry = memory.entry(parent.getUUID());
        return memory.local(entry) && !memory.vacant(parent.getUUID())
                && entry.age(o.level().getGameTime()) <= HeadcountMath.grace(e.life().personality().intelligence());
    }

    private static boolean exiledCaregiver(YukkuriEntity young, YukkuriEntity parent) {
        return parent.moldExile().leavesCareToResident(young) || young.moldExile().exiledFrom(parent);
    }

    /** Out and awake beside the young: not asleep, carried, swimming, or away alone on an errand. */
    private static boolean present(YukkuriEntity parent) {
        return !parent.life().isSleeping() && !parent.isPassenger() && !parent.isInWaterOrBubble() && !awayAlone(parent);
    }

    private static boolean awayAlone(YukkuriEntity parent) {
        return parent.forageTrip() != null && parent.forageTrip().outing()
                || parent.family().feeding().fetchingOutside()
                || parent.habitat().movingHome() || parent.outing().onOuting();
    }

    /** Heading out alone from home (excludes a returning forager so the watch does not fire on homecoming). */
    private static boolean leavingAlone(YukkuriEntity parent) {
        return parent.forageTrip() != null && parent.forageTrip().outing()
                && parent.forageTrip().phase() != ForageTrip.Phase.BACK
                || parent.habitat().movingHome() || parent.outing().onOuting();
    }

    /** The last anchor for a family without a nest: a caregiver at home near the young, even asleep. */
    private YukkuriEntity homeCaregiver() {
        var e = entity();
        for (var id : e.family().caregiverIds())
            if (id != null && o.level().getEntity(id) instanceof YukkuriEntity parent && parent.isAlive()
                    && e.life().canRecognize(parent) && !exiledCaregiver(e, parent)
                    && parent.family().atHome()
                    && (FamilySeparation.near(e, parent) || e.distanceToSqr(parent) <= square(FamilyTetherMath.KEEP_MAX) && Senses.sees(e, parent)))
                return parent;
        return null;
    }

    /** Whether this parent is the young's current anchor (read by the parent-side watch). */
    boolean anchoredOn(YukkuriEntity parent) { return anchorActor == parent && dependent(); }

    /** Passive clock: read-only anchor telemetry and clearing ended outings. Never runs motor actions or writes look/speech. */
    void tick() {
        var e = entity();
        if (e.family().adult()) return;
        if (e.isPassenger() || e.isInWaterOrBubble()) settleSpot = null;
        else if (settleSpot == null && e.onGround() && !e.family().awaitingLanding() && !o.isLost() && !e.mind().seekingCompany()
                && presentCaregiver() != null) settleSpot = e.blockPosition();
        if (e.tickCount % 20 != 0) return;
        if (settleSpot != null && (!dependent() || leftSpot(settleSpot) || o.isLost() || e.mind().seekingCompany())) settleSpot = null;
        watchDeparture();
        seenLeaving.removeIf(id -> !(o.level().getEntity(id) instanceof YukkuriEntity parent) || !parent.isAlive() || !awayAlone(parent));
        if (e.isPassenger() || e.life().isSleeping() || e.isPanicking()) return;
        var leash = leash(true);
        if (leash == null) return;
        var center = Vec3.atBottomCenterOf(leash.anchor());
        double away = Math.sqrt(e.distanceToSqr(center));
        GameplayLog.limited(e, "family", "tether.young", 200,
                "tether young anchor={} parent={} near={} far={} distance={}",
                leash.anchor(), anchorActor == null ? "nest" : anchorActor.getUUID(), leash.near(), leash.far(), round(away));
    }

    /** Goal-phase edge reaction: looks back at the anchor near the edge, hops back and may call beyond the band. */
    void edgeCue(Leash leash) {
        edgeCue(leash, true);
    }

    /** As above; {@code mayHop} is false when a follow walk is starting this very tick so no gesture claims the feet first. */
    void edgeCue(Leash leash, boolean mayHop) {
        if (leash == null) return;
        var e = entity();
        long now = o.level().getGameTime();
        var center = Vec3.atBottomCenterOf(leash.anchor());
        double away = Math.sqrt(e.distanceToSqr(center));
        var band = band(e);
        if (wait != null && anchorActor == null && leash.anchor().equals(wait.spot)) waitCue(now);
        if (away < edge(band)) return;
        if (now >= nextGlance) {
            nextGlance = now + GLANCE;
            e.getLookControl().setLookAt(center);
            GameplayLog.limited(e, "family", "tether.edge", 200, "tether edge looks back at={} parent={} distance={} near={} far={}",
                    leash.anchor(), anchorActor == null ? "nest" : anchorActor.getUUID(), round(away), leash.near(), leash.far());
        }
        if (away <= leash.far()) return;
        if (mayHop && now >= nextHop && e.onGround() && e.motor().current() == null && BodyAbility.of(e).canJump()) {
            nextHop = now + HOP + e.getRandom().nextInt(HOP);
            hopping = true;
            if (!e.motor().run(body, new Gesture(Gesture.Kind.HOP_SMALL))) hopping = false;
            else GameplayLog.limited(e, "family", "tether.hop", 200, "tether young hops back distance={} far={}", round(away), leash.far());
        }
        if (now >= nextLine && e.quiet() && !e.status().reactions().threat().aware()) {
            nextLine = now + LINE + e.getRandom().nextInt(LINE);
            e.speakResolved(calls(), spoken -> {
                if (!spoken) return;
                o.call().deliverReply(null, Cue.TETHER_CALL);
                GameplayLog.limited(e, "family", "tether.line", 600, "tether young calls at the edge distance={}", round(away));
            });
        }
    }

    /** What it calls from too far off: the parent it stays with, or, tied to the nest, the one it waits for there; anyone else by the general word. */
    private String calls() {
        var e = entity();
        var kin = anchorActor == null ? null : SpeciesLife.kinAddress(e, anchorActor);
        if (kin != null) return SpeechAddress.kin(kin);
        return e.family().expectsCare(e.family().mother()) ? SpeechAddress.kin(SpeechAddress.Kin.MOTHER)
                : e.family().expectsCare(e.family().father()) ? SpeechAddress.kin(SpeechAddress.Kin.FATHER) : "caregiver";
    }

    /** Waiting at the spot: it looks back toward where she went now and then; past its patience, holding the spot, it calls for her. */
    private void waitCue(long now) {
        var e = entity();
        if (waiting()) {
            if (now < nextWaitLook) return;
            nextWaitLook = now + WAIT_LOOK + e.getRandom().nextInt(WAIT_LOOK);
            e.getLookControl().setLookAt(wait.parentAt);
            GameplayLog.limited(e, "family", "tether.wait.look", 600, "child waiting looks toward where she went spot={} since_seen={}", wait.spot, sinceSeen());
        } else if (now >= nextWaitCall && e.quiet()) {
            nextWaitCall = now + WAIT_CALL + e.getRandom().nextInt(WAIT_CALL);
            e.getLookControl().setLookAt(wait.parentAt);
            var spot = wait.spot;
            long elapsed = sinceSeen();
            e.speakResolved(calls(), spoken -> {
                if (!spoken) return;
                o.call().deliverReply(null, Cue.FAMILY_CALL);
                GameplayLog.limited(e, "family", "tether.wait.call", 600, "child holding its spot calls for her spot={} since_seen={}", spot, elapsed);
            });
        }
    }

    void cancelHop() {
        if (!hopping) return;
        o.entity().motor().cancel(body, "tether_ended");
        hopping = false;
    }

    /** A caregiver this young at home sees heading out alone (once per outing), or null. */
    YukkuriEntity leavingParent() {
        var e = entity();
        long now = o.level().getGameTime();
        if (now < nextDeparture || e.family().adult() || !e.childhood().shouldStayWithParents()
                || !e.family().atHome() || e.isPassenger() || e.life().isSleeping() || e.isPanicking()
                || e.life().hasUrgentNeed() || e.life().mealTicks() > 0 || e.dailyLife().active()
                || e.playLife().active() || e.groupInteraction().active()
                || e.body().condition().needsPainExpression()) return null;
        YukkuriEntity best = null;
        double nearest = DEPARTURE_RANGE * DEPARTURE_RANGE;
        for (var id : e.family().caregiverIds()) {
            if (id == null || seenLeaving.contains(id)
                    || !(o.level().getEntity(id) instanceof YukkuriEntity parent) || !parent.isAlive()) continue;
            if (!e.life().canRecognize(parent) || exiledCaregiver(e, parent) || !leavingAlone(parent)) continue;
            double at = e.distanceToSqr(parent);
            if (at <= nearest && Senses.sees(e, parent)) { best = parent; nearest = at; }
        }
        return best;
    }

    /** Plays the short see-off beat (existing greet clip, trait-driven face and deferred wait_family line). */
    void beginWatchLeave(YukkuriEntity parent) {
        var e = entity();
        long now = o.level().getGameTime();
        nextDeparture = now + DEPARTURE;
        UUID id = parent.getUUID();
        seenLeaving.add(id);
        var traits = e.life().personality().temperament();
        String face = e.family().stage() == FamilyLife.Stage.BABY
                || traits.is(Temperament.Gate.TIMID) || traits.is(Temperament.Gate.ATTACHED) ? "teary" : "open_smile";
        double distance = round(Math.sqrt(e.distanceToSqr(parent)));
        boolean shown = e.showWithDeferredLine(YukkuriAction.GREET, YukkuriAction.GREET.durationTicks(),
                face, "wait_family_see_off", FaceRules.Tier.MEDIUM, 2,
                result -> GameplayLog.event(e, "family",
                        "tether young watches a caregiver leave parent={} distance={} face={} spoken={}",
                        id, distance, face, result.spoken()));
        if (shown) e.beat("tether_see_off", "wait_family");
        else GameplayLog.event(e, "family",
                "tether young watches a caregiver leave parent={} distance={} face=none spoken=false",
                id, distance);
    }

    boolean watchLeaveContinues(YukkuriEntity parent, int ticks) {
        return parent != null && parent.isAlive() && parent.level() == o.level() && ticks < WATCH_LEAVE;
    }

    static int watchLeaveTicks() { return WATCH_LEAVE; }

    /** Read-only: whether {@link #watchTarget} could start a glance now (the throttle, temperament and a drifting child all
     *  pass); the actual pick still rolls a willingness chance and advances the throttle only when truly attempted. */
    boolean canWatch() {
        var e = entity();
        if (!e.family().adult() || e.isPassenger() || e.life().isSleeping() || e.isPanicking()
                || e.life().hasUrgentNeed() || e.life().mealTicks() > 0 || e.playLife().active()
                || e.groupInteraction().active() || o.carryingOrLifting()) return false;
        if (o.level().getGameTime() < nextWatch) return false;
        var traits = e.life().personality().temperament();
        if (!traits.is(Temperament.Gate.KINDLY) || traits.is(Temperament.Gate.HARSH)) return false;
        return driftingChild() != null;
    }

    /** The child this parent calls before it is lost, or null: a caring parent's glance at its young beyond its band edge. */
    YukkuriEntity watchTarget() {
        var e = entity();
        if (!e.family().adult() || e.isPassenger() || e.life().isSleeping() || e.isPanicking()
                || e.life().hasUrgentNeed() || e.life().mealTicks() > 0 || e.playLife().active()
                || e.groupInteraction().active() || o.carryingOrLifting()) return null;
        long now = o.level().getGameTime();
        if (now < nextWatch) return null;
        // An unloving parent does not look: cold (low caring) or harsh (selfish) leaves its young to its own wander.
        var traits = e.life().personality().temperament();
        if (!traits.is(Temperament.Gate.KINDLY) || traits.is(Temperament.Gate.HARSH)) {
            nextWatch = now + WATCH;
            return null;
        }
        var child = driftingChild();
        if (child == null) {
            nextWatch = now + 60;
            return null;
        }
        nextWatch = now + WATCH + e.getRandom().nextInt(WATCH);
        double watchful = .6 * traits.caring() + .4 * traits.patient();
        if (e.getRandom().nextDouble() >= watchful) return null;
        // A round starts at her next speaking turn. Subsequent interruptions cannot extend this deadline.
        watchUntil = o.call().beckonReady() + WATCH_ROUND;
        var point = o.headcount().memory().entry(child.getUUID());
        GameplayLog.event(e, "family", "tether watch child={} distance={} watchfulness={}",
                child.getUUID(), round(e.position().distanceTo(point.lastPos())), String.format(Locale.ROOT, "%.2f", watchful));
        return child;
    }

    /** A young calling from its own edge supplies a direction even behind her back. */
    private YukkuriEntity driftingChild() {
        var e = entity();
        var memory = o.headcount().memory();
        for (var id : o.headcount().roster()) {
            var seen = memory.entry(id);
            if (o.headcount().edgeCall(id, watchUntil)
                    && e.distanceToSqr(seen.lastPos()) <= square(FamilyTetherMath.KEEP_MAX)
                    && o.level().getEntity(id) instanceof YukkuriEntity child && child.isAlive()
                    && (!memory.current(id) || !child.life().isSleeping() && !child.isPanicking())) return child;
        }
        return o.headcount().perceivedNow().stream()
                .filter(child -> e.distanceToSqr(child) <= square(FamilyTetherMath.KEEP_MAX) && child.family().stage() != FamilyLife.Stage.BABY
                        && !child.life().isSleeping() && !child.isPanicking() && child.life().mealTicks() == 0
                        && !child.playLife().active() && !child.groupInteraction().active() && !child.dailyLife().active()
                        && child.family().tether().anchoredOn(e) && e.distanceToSqr(child) > square(edge(band(child))))
                .findFirst().orElse(null);
    }

    /** The intent may finish its call toward the remembered point after the child moves out of view. */
    boolean watchContinues(YukkuriEntity child) {
        if (child == null || o.level().getGameTime() >= watchUntil) return false;
        var id = child.getUUID();
        var memory = o.headcount().memory();
        return o.headcount().searchingAllowed(id) && memory.local(memory.entry(id))
                && (!memory.current(id) || !child.life().isSleeping() && !child.isPanicking()
                        && child.family().tether().anchoredOn(entity()));
    }

    private static double square(double value) { return value * value; }

    private static double round(double value) { return Math.round(value * 10) / 10.0; }
}
