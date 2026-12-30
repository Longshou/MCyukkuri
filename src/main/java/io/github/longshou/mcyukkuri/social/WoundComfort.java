package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriGroundNavigation;
import io.github.longshou.mcyukkuri.event.WildEvents;
import io.github.longshou.mcyukkuri.family.BirthStaging;
import io.github.longshou.mcyukkuri.family.FamilyFeedingContact;
import io.github.longshou.mcyukkuri.family.FamilyLife;
import io.github.longshou.mcyukkuri.family.KinComfort;
import io.github.longshou.mcyukkuri.family.KinEmbrace;
import io.github.longshou.mcyukkuri.family.KinReunion;
import io.github.longshou.mcyukkuri.life.NestDoorway;
import io.github.longshou.mcyukkuri.life.Participation;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.YukkuriConfig;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.motor.ContactGeometry;
import io.github.longshou.mcyukkuri.motor.MouthGates;
import io.github.longshou.mcyukkuri.motor.SideContact;
import io.github.longshou.mcyukkuri.motor.action.Face;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.perception.Sight;
import io.github.longshou.mcyukkuri.settlement.SettlementSeasons;
import io.github.longshou.mcyukkuri.settlement.MoldExile;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.Reactions;
import io.github.longshou.mcyukkuri.status.ThreatReaction;
import io.github.longshou.mcyukkuri.family.CareGoal;
import io.github.longshou.mcyukkuri.family.CareScan;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Tier;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import io.github.longshou.mcyukkuri.entity.presentation.ExpressionClips;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.entity.presentation.StateOverrides;

/**
 * A mate, parent or child who notices an injured companion walks up and licks it, crying with worry.
 *
 * <p>The saliva is sugar water, and sweetness heals (komicolle 11518838: "facing any harm, yukkuri lick to heal or comfort"). A finished
 * lick closes one level of a mild wound (severity 1, or a scratch of severity 2) and returns a little health; each ease step
 * also restores a quarter point while a mild wound is open. The licker pays 3 nutrition. Deep tears and dents, serious burns,
 * mould and lost filling are beyond a lick: the licker still comforts (closeness and stress) but nothing mends. It never
 * replaces orange juice or flour paste, and does not touch hygiene. The saliva is sugar water that helps wounds close; this has
 * nothing to do with the sweetness of the licker's or the patient's own filling, which only the player and humans read. The wiki N65 note ("not a general treatment")
 * is kept for those deep injuries; komicolle wins for the mild ones (worldview decision C2). Config {@code lickHeals} turns the healing off.
 * Server-authoritative and transient: a session is never saved, only the two cooldowns are.</p>
 */
public final class WoundComfort implements CareGoal.Work {
    private final GoTo.Travel approach = new GoTo.Travel();
    /** Radius within which a kin notices a hurt one it can see. */
    private static final double NOTICE_RANGE = 10;
    private static final int SCAN_TICKS = 60;
    /** A hit this recent (ticks) still counts as seen by a kin that comes to the hurt one. */
    private static final int WITNESS_WINDOW = 300;
    /** Longest walk to the wounded one before the kin gives up. */
    private static final int APPROACH_LIMIT = 400;
    /** Consecutive ticks a non-hesitation meeting keeps retrying a missing stand or route before failing (3 s). */
    private static final int MEETING_RETRY_TICKS = 60;
    /** Uninterrupted mouth-contact ticks of one comforting session (10 s). */
    public static final int CONTACT_TICKS = 200;
    /** Contact may be lost this long (e.g. a bump) before the session ends. */
    private static final int LOST_CONTACT = 30;
    /** After a session the kin does not start another one for a minute; a failed attempt waits less. */
    private static final int KIN_COOLDOWN = 1200;
    private static final int FAILED_COOLDOWN = 600;
    /** Interrupted by something urgent (the hurt one bolted, a hunger emergency): the kin tries again soon, not after a minute. */
    private static final int INTERRUPTED_COOLDOWN = 80;
    /** A wounded one that was comforted is not licked again for three minutes. */
    private static final int RELIEF_COOLDOWN = 3600;
    /** After a lick that mended something but left more mild wounds, the next lick waits only this long. */
    private static final int RELIEF_SHORT = 400;
    /** Every this many contact ticks the wounded one is eased a little. */
    private static final int EASE_INTERVAL = 40;
    /**
     * The hurt one must be seen calm this long before the lick begins (a fright often pauses for a tick between a freeze and a flight):
     * a clinging kin goes in at the short end, a detached one at the long end.
     */
    private static final int SETTLE_MIN = 20, SETTLE_MAX = 60;
    /** While the hurt one shrinks away the kin waits this far off where it can see it, at most this long in all. */
    private static final double WATCH_DISTANCE = 2.0;
    private static final int WAIT_LIMIT = 400;
    /** A lick broken off by a fresh fright starts over once the hurt one settles, this many times. */
    private static final int RETRIES = 2;

    /** Pressed to its parent's side, the young may be nudged this far (blocks) off its stand before it steps back to it. */
    private static final double NUDGED = .1;
    /** Contact ticks after which the held parent's tears give way for good: her limb is round the young and she has breathed out. */
    private static final int HELD_TICKS = 80;
    /**
     * A reunion's words follow each other: the parent's relief as she stops for the young, its cry as it presses to her, then her second word
     * (a scolding or a comfort), no sooner than WORD_TICKS. So long she smiles through her tears; a scolding face stays SCOLD_TICKS.
     */
    private static final int WORD_TICKS = 50, SCOLD_TICKS = 50;
    /** The last steps of a reunion are run by both; this near (blocks) the parent stops and takes the young in. */
    private static final double RUN = 1.3, MEET = 2.6;

    private static final Map<ServerLevel, Set<Session>> OPEN_VISITS = new WeakHashMap<>();

    private static final class Session {
        final ServerLevel level;
        final YukkuriEntity licker, victim;
        final int settle;
        /** A young that came to its parent cowed by the owner (family/KinComfort): how close the pair is, and what the course was at its start. */
        final boolean kin;
        /** The young pressed to the parent it had lost: the same embrace, for the finding again and not for a hurt. */
        final boolean reunion;
        /** Whether this session carries tears (always for hurt/discipline comfort; gated by reunion relief for reunions). */
        final boolean teary;
        final float warmth;
        final int easedAtOpen, lengthAtOpen;
        /**
         * The young of a cowed parent presses to her side (MD-35): which one, those already tried (FRONT, the lick to her face, is always
         * left), the way the two face, hers when she takes it in, and the tick the pressing began.
         */
        KinEmbrace.Side side = KinEmbrace.Side.FRONT;
        final EnumSet<KinEmbrace.Side> tried = EnumSet.noneOf(KinEmbrace.Side.class);
        float yaw;
        long contactSince;
        /** The discipline beats both bodies had taken when they began to touch. */
        int scoldings;
        int elapsed, contact, apart, calm, waited, retries, meetingWait;
        boolean ended;
        /** The meeting's result, written once when it ends and read by each body on its own tick. */
        boolean completed;
        int endCooldown, victimRelief;
        String interruption;
        /** The hurt one's own side of the session: it has joined, has noted the contact, and has eased this many times. */
        boolean victimJoined, victimMet;
        /** A reunion: she has stopped, and the young has chosen the side it presses to. */
        boolean sided;
        /** A reunion: the parent has asked for her second word, and the contact tick at which she began to scold with it ({@link KinReunion#scolds}; 0: she does not). */
        boolean worded;
        int scoldedAt;
        int easedSteps;
        /** The last reason the lick had not started (see {@link #stalled}); named by an approach timeout. */
        String stall = "none";
        Vec3 watch;
        long watchAt;
        Session(YukkuriEntity licker, YukkuriEntity victim, boolean kin, boolean reunion) {
            this.level = (ServerLevel) licker.level();
            this.licker = licker; this.victim = victim; this.kin = kin; this.reunion = reunion;
            teary = !reunion || licker.family().reunionTeary(victim) || victim.family().reunionTeary(licker);
            settle = reunion ? 0 : (int) Math.round(SETTLE_MAX - (SETTLE_MAX - SETTLE_MIN) * Sight.ramp(licker.life().personality().attachment(), 30, 85));
            warmth = kin ? KinComfort.warmth(licker.life().personality().attachment(), victim.life().personality().attachment()) : 0;
            easedAtOpen = victim.mind().feeling().easedByKin();
            lengthAtOpen = victim.mind().feeling().courseLength();
            yaw = victim.yBodyRot;
            if (kin && !reunion) side = pickSide(this);
        }
    }

    private final YukkuriEntity entity;
    private Session session;
    private int cooldown, relief;
    /** Its last run to a parent found no way to her: it does not run again until that pause is over. */
    private boolean ranInVain;
    private final CareScan scan = new CareScan();
    /** Mouth-contact ticks of the last lick this body gave (0: it never touched); the outcome its reunion reports (family/KinWitness). */
    private int lastContact;
    /**
     * Why the last lick this body began was broken off by something else (null: it was not): "own_fright" when its own fright held the
     * body, otherwise "other". A reunion that finds this set after no contact begins the lick again (family/KinWitness).
     */
    private String interruption;
    private long hurtAt = -1;
    /** Tracks the hurt body's fright state so nearby kin notice as soon as it calms down. */
    private boolean wasFrightened;
    /** The young this kin itself saw hurt (a parent that begged for it in a person's hand), and when: its own witness, not the young's record. */
    private UUID sawHurt;
    private long sawHurtAt;
    /** The cowed parent this young first saw (null: none), when, and how long it hesitates before it comes (-1: it does not). */
    private UUID kinSeen;
    private long kinSeenAt, kinLast;
    private int kinDelay;
    /** The cowed parent its last way to was shut (null: none): it goes again once something about that way has changed. */
    private UUID kinShut;
    /** A cowed parent out of reach this long (ticks, 15 s) is a parent it lost sight of: its hesitation starts over. */
    private static final int KIN_GRACE = 300;
    /** Where the young looks for a parent that left its sight: it turns through this many quarters, this long on each, before giving up. */
    private static final int LOOKS = 4, LOOK_TICKS = 30;

    /** A young whose hesitation ran out with its parent out of sight: on its way to where it last saw or heard her, then looking there. */
    private static final class Seek {
        final YukkuriEntity parent;
        final Vec3 at, stand;
        int listened;
        float yaw;
        boolean listening;
        Seek(YukkuriEntity parent, Vec3 at, Vec3 stand) { this.parent = parent; this.at = at; this.stand = stand; }
    }
    private Seek seek;

    public WoundComfort(YukkuriEntity entity) { this.entity = entity; }

    /** While its own young presses to it after the owner's discipline: how close the pair is (0 otherwise); the course runs faster by it. */
    public float kinWarmth() { return receiving() && session.kin && inContact() ? session.warmth : 0; }
    /** The clip of the side embrace this body plays while the two are pressed together (MD-35): the parent holding, the young held. Null otherwise. */
    public String embraceClip() {
        if (!active() || !session.kin || session.contact == 0) return null;
        return licking() ? KinEmbrace.nestle(session.side) : hug(session);
    }
    /**
     * The face a reunion shows beyond the embrace's own ("" none): the young cries out as it runs to its parent; she takes it in smiling
     * through her tears, and scolds it for the fright, if she does, through them too.
     */
    public String activityFace() {
        if (!active() || !session.reunion) return "";
        if (licking()) return session.contact == 0 ? StateOverrides.activity("reunion.run", session.teary ? "missed" : "") : "";
        if (session.scoldedAt > 0 && session.contact - session.scoldedAt < SCOLD_TICKS) return StateOverrides.activity("reunion.scold", session.teary ? "missed" : "");
        return session.contact < WORD_TICKS || session.side == KinEmbrace.Side.FRONT ? StateOverrides.activity("reunion.nuzzle", session.teary ? "missed" : "") : "";
    }
    /** The tick the two bodies of the session began to touch; both play the embrace on it. */
    public long contactSince() { return active() ? session.contactSince : 0; }

    private static double size(Session s) {
        return (double) s.licker.growthScale() * s.licker.getScale() / (s.victim.growthScale() * s.victim.getScale());
    }
    private static Predicate<String> clipsOf(YukkuriEntity body) { return clip -> ExpressionClips.hasClip(body.assetId(), clip); }
    /** Whether she takes a young on that side in with a limb: her model carries that embrace, and the lock it is made with is there (wings are no hair). */
    private static boolean gathers(YukkuriEntity body, KinEmbrace.Side side) {
        return KinEmbrace.gathers(side, clipsOf(body))
                && (body.getVariant().isPredator() || ContactGeometry.hasLock(body, side == KinEmbrace.Side.RIGHT));
    }
    private static String hug(Session s) { return KinEmbrace.hug(s.side, size(s), gathers(s.victim, s.side)); }

    /** The next side with level floor the young can walk to: first the one where her braid, lock or wing reaches round it, else the nearer one. */
    private static KinEmbrace.Side pickSide(Session s) {
        boolean right = gathers(s.victim, KinEmbrace.Side.RIGHT), left = gathers(s.victim, KinEmbrace.Side.LEFT);
        if (right == left) right = s.licker.distanceToSqr(stand(s, KinEmbrace.Side.RIGHT)) <= s.licker.distanceToSqr(stand(s, KinEmbrace.Side.LEFT));
        for (var side : right ? List.of(KinEmbrace.Side.RIGHT, KinEmbrace.Side.LEFT) : List.of(KinEmbrace.Side.LEFT, KinEmbrace.Side.RIGHT)) {
            if (!s.tried.add(side)) continue;
            var stand = stand(s, side);
            if (Math.abs(stand.y - s.victim.getY()) < .1 && SurfaceApproach.supported(s.licker, stand)
                    && !SurfaceApproach.filled(s.licker, stand, s.victim) && SurfaceApproach.canApproach(s.licker, stand))
                return side;
        }
        return KinEmbrace.Side.FRONT;
    }
    /** She has stopped for the young that ran to her: hemmed in where she stands, she turns as little as gives it a side to press to. */
    private static void takeSide(Session s) {
        s.sided = true;
        float as = s.yaw;
        for (int turn : new int[] {0, 45, -45, 90, -90}) {
            s.yaw = as + turn;
            s.tried.clear();
            s.side = pickSide(s);
            if (s.side != KinEmbrace.Side.FRONT) return;
        }
        s.yaw = as;
    }
    /** That side cannot be reached after all: the other one, then her face. */
    private void nextSide(Session s) {
        approach.stop();
        s.side = pickSide(s);
        GameplayLog.event(s.licker, "kin", "comfort side fallback child={} parent={} side={}", s.licker.getId(), s.victim.getId(), s.side.id);
    }
    private static Vec3 stand(Session s, KinEmbrace.Side side) {
        Vec3 raw = SideContact.embrace(s.licker, s.victim, s.yaw, side == KinEmbrace.Side.RIGHT);
        Vec3 floor = SurfaceApproach.floor(s.licker, raw);
        return floor != null ? floor : raw;
    }

    public boolean active() { return session != null && !session.ended; }
    public int lastContact() { return lastContact; }
    public String interruption() { return interruption; }
    public boolean licking() { return active() && session.licker == entity; }
    public boolean receiving() { return active() && session.victim == entity; }
    public boolean receivingFrom(YukkuriEntity licker) { return receiving() && session.licker == licker; }
    public boolean receivingFrom(UUID id) { return receiving() && session.licker.getUUID().equals(id); }
    /** True while a session holds this body with someone other than {@code asker}. */
    public boolean tendedByOther(YukkuriEntity asker) { return active() && session.licker != asker && session.victim != asker; }
    /** The ordinary goals may only drive a ground session; a hurt one shrinking away is not held still (its fright has the body). */
    public boolean groundLicking() { return licking(); }
    public boolean groundReceiving() { return receiving() && !frightened(entity); }
    /** True while a comforting lick is touching the wounded one. */
    public boolean inContact() { return active() && session.contact > 0 && session.apart == 0; }
    /** Recently comforted: the cry gives way to a calmer face and the one is not licked again for a while. */
    public boolean soothed() { return relief > 0; }
    public int victimId() { return licking() ? session.victim.getId() : -1; }
    public boolean helping(YukkuriEntity target) { return licking() && session.victim == target; }
    /** What this body shows while it looks for the parent it lost sight of (null: it is not looking). */
    public String seekActivity() { return seek == null ? null : seek.listening ? Behaviors.CALL_LISTEN : Behaviors.SEARCH_FAMILY; }
    public String activity() {
        if (!active()) return Behaviors.IDLE;
        if (licking()) return inContact() ? Behaviors.COMFORT_LICK : Behaviors.CAREGIVER;
        // The drooping head of one that is comforted is not a parent's who has its young back: she watches it come, and nuzzles it when it
        // cannot press to her side.
        if (session.reunion && session.contact == 0) return Behaviors.IDLE;
        return session.reunion && session.side == KinEmbrace.Side.FRONT ? Behaviors.NUZZLE : Behaviors.COMFORT_RECEIVE;
    }

    private ServerLevel level() { return (ServerLevel) entity.level(); }

    public void clock() {
        if (entity.level().isClientSide) return;
        if (cooldown > 0) cooldown--;
        if (relief > 0) relief--;
        scan.tick();
        // The moment of a hit (or the comforting that follows it) is what a kin that saw it comes for.
        if (entity.hurtTime > 0 || receiving() && hurtAt >= 0) hurtAt = entity.level().getGameTime();
        boolean nowFrightened = frightened(entity);
        if (wasFrightened && !nowFrightened && (entity.body().condition().hasSkinOrBurnDamage()
                || entity.body().dying() || entity.body().mold() > 0
                || hurtAt >= 0 && entity.level().getGameTime() - hurtAt <= WITNESS_WINDOW)) {
            for (var other : level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(NOTICE_RANGE),
                    o -> o != entity && o.isAlive() && Bonds.comfortFamily(o, entity) && Senses.sees(o, entity))) {
                other.woundComfort().noticeNow();
            }
        }
        wasFrightened = nowFrightened;
        if (licking() && session.victim.getUUID().equals(sawHurt)) sawHurtAt = entity.level().getGameTime();
        // Riding the cowed parent is never losing sight of her: keep the hesitation clock alive while carried.
        if (kinSeen != null && entity.getVehicle() != null && entity.getVehicle().getUUID().equals(kinSeen))
            kinLast = entity.level().getGameTime();
        // Seen to be over it, she is nobody to go looking for.
        if (kinSeen != null && entity.tickCount % PERCEIVE_EVERY == 0 && level().getEntity(kinSeen) instanceof YukkuriEntity parent
                && needReason(parent) == null && Senses.sees(entity, parent)) kinSeen = null;
    }

    /** How often a hurt body looks round for a kin that has set out to lick it. */
    private static final int PERCEIVE_EVERY = 5;
    /** Close enough to feel the licker without looking. */
    private static final double TOUCH_SQR = 4;

    /**
     * The body's own deciding pass: a session this body is in ends or goes on, the hurt one takes in a visit it perceives (or declines
     * it), and each side lets go of a session that ended.
     */
    public void decide() {
        if (active() && !valid()) stop();
        else if (session != null && session.ended) leave();
        else if (receiving()) receiveOwn();
        else if (session == null && entity.tickCount % PERCEIVE_EVERY == 0) perceiveVisit();
    }

    /** A kin walking up to lick this body: it joins the shared session by its own decision, unless it fears that kin. */
    private void perceiveVisit() {
        var open = OPEN_VISITS.get(level());
        if (open == null || open.isEmpty()) return;
        double maxSqr = (NOTICE_RANGE + 2) * (NOTICE_RANGE + 2);
        YukkuriEntity found = null;
        double best = Double.POSITIVE_INFINITY;
        var it = open.iterator();
        while (it.hasNext()) {
            var s = it.next();
            var other = s.licker;
            if (s.ended || !other.isAlive() || other.isRemoved()) { it.remove(); continue; }
            if (s.victim != entity || other == entity || other.level() != entity.level()) continue;
            double d = entity.distanceToSqr(other);
            if (d <= maxSqr && d < best && (d <= TOUCH_SQR || Senses.sees(entity, other))) {
                best = d;
                found = other;
            }
        }
        if (open.isEmpty()) OPEN_VISITS.remove(level());
        if (found == null) return;
        var kin = found;
        // She runs to meet the young she looked for and stops when it is a leap away.
        if (kin.woundComfort().session.reunion && entity.family().searchingChild() && entity.distanceToSqr(kin) > MEET * MEET) return;
        if (entity.life().personality().fear(kin.getUUID()) >= 60 || !entity.isAlive() || entity.inert()) {
            GameplayLog.limited(entity, "comfort", "visit_declined", 200, "visit declined licker={} fear={}", () -> new Object[]{
                    kin.getUUID(), entity.life().personality().fear(kin.getUUID())});
            return;
        }
        session = kin.woundComfort().session;
    }

    /** The hurt one's own side of a session a kin opened: it takes the visit in, feels each ease and the end, and writes only itself. */
    private void receiveOwn() {
        var s = session;
        var licker = s.licker;
        if (!s.victimJoined) {
            s.victimJoined = true;
            s.yaw = entity.yBodyRot;
            entity.life().personality().protectRelation(licker.getUUID());
            entity.social().stop();
            if (entity.family().yieldsToComfort()) entity.family().stopGoal();
            if (s.reunion && (licker.family().lastReunionTeary() || entity.family().lastReunionTeary())) entity.speakTo("reunion_relief", licker);
        }
        if (s.contact == 0) s.victimMet = false;
        else if (!s.victimMet) {
            s.victimMet = true;
            entity.family().metChildAtComfortContact(licker);
            // Pressed to her, the young stays; she takes it in, still shaken (priority 2: the two take turns).
            if (s.kin && !s.reunion) entity.speak("kin_comfort_received");
        }
        if (s.reunion && !s.worded && s.contact >= WORD_TICKS && !entity.hasDelayedLine() && entity.nextSpeech(2) <= level().getGameTime()) {
            s.worded = true;
            var me = entity.life().personality();
            boolean scolds = KinReunion.scolds(me.friendliness(), me.boldness(), me.selfControl(), licker.mind().unease());
            entity.speakResolved(scolds ? "reunion_scold" : "reunion_comfort", spoken -> { if (scolds && spoken) s.scoldedAt = s.contact; });
        }
        easeOwn(s);
    }

    /** The mood eased by each full interval of contact so far, each once. */
    private void easeOwn(Session s) {
        int steps = s.contact / EASE_INTERVAL;
        if (steps > s.easedSteps) {
            entity.dailyLife().comfort(8);
            entity.mind().soothe(1, "pet");
        }
        s.easedSteps = steps;
        if (s.kin && s.contact >= HELD_TICKS && scoldings(s) == s.scoldings) entity.mind().feeling().heldByKin();
    }

    /** This body lets go of its own part of a session that ended (the other side does the same on its own tick). */
    private void leave() {
        var s = session;
        session = null;
        approach.stop();
        if (s.licker == entity) {
            var open = OPEN_VISITS.get(s.level);
            if (open != null && open.remove(s) && open.isEmpty()) OPEN_VISITS.remove(s.level);
            lastContact = s.contact;
            entity.life().personality().releaseRelation(s.victim.getUUID());
            cooldown = Math.max(cooldown, s.endCooldown);
            if (s.interruption != null) interruption = s.interruption;
        } else {
            if (s.victimJoined) entity.life().personality().releaseRelation(s.licker.getUUID());
            easeOwn(s);
            if (s.completed) {
                relief = s.victimRelief;
                entity.dailyLife().comfort(10);
                // A parent still cowed by its owner keeps the face of its aftermath (the embrace shortens it, it does not end it).
                if (!s.kin) Performances.play(entity, "joy.lick_wound", Facts.of(""));
                if (s.reunion) {
                    // A word it has not got out yet comes with the nod. One without a nest has no home to take it to and goes on from there.
                    Performances.play(entity, "joy.reunion_home", Facts.of(s.worded ? "" : "reunion_comfort").to(s.licker));
                    if (entity.life().homeStand() != null) entity.kinWitness().takeHome(s.licker);
                }
                entity.life().personality().relationshipChanged(s.licker.getUUID(), 4, -3);
            }
        }
        entity.getNavigation().stop();
    }

    /**
     * Shrinking away from a fright (bolting, retreating, hiding, or holding a struck stance). Unlike
     * {@link Participation#frightened} (which gates initiating play/contests), a hurt body merely shaking in terror peak or
     * watching in place is still comforted rather than waited out past {@link #WITNESS_WINDOW}.
     */
    static boolean frightened(YukkuriEntity e) {
        if (e.isPanicking()) return true;
        var threat = e.status().reactions().threat();
        return threat.holdingStance() || switch (threat.stage()) {
            case RETREAT, HIDE, STRUCK -> true;
            case NONE, WATCH -> false;
        };
    }

    /**
     * Why this one cannot take part right now (an emergency or another activity wins); null when calm. A hurt one's fright is no reason
     * here: the session waits it out ({@link #tickGoal}), and its other doings are judged again once it settles.
     */
    private static String busyReason(YukkuriEntity e, boolean hurtOne) {
        return busyReason(e, hurtOne, false);
    }
    private static String busyReason(YukkuriEntity e, boolean hurtOne, boolean relaxedNeed) {
        var s = Participation.snapshot(e);
        if (!s.alive() || s.removed()) return "dead";
        if (s.inert()) return "noai";
        if (s.passenger()) return "passenger";
        if (s.onFire()) return "fire";
        if (s.inWater()) return "water";
        if (s.sedated()) return "sedated";
        if (s.nonYukkuri() && !(hurtOne && e.mind().inFrenzy())) return "non_yukkuri";
        if (!hurtOne && s.dying()) return "dying";
        if (hurtOne && frightened(e)) return null;
        if (!e.onGround()) return "airborne";
        if (s.panicking()) return "panic";
        if (s.commandPlaying()) return "command_action";
        if (s.operating()) return "operation";
        if (e.predator().active()) return "predator";
        if (e.pet().lessons().directed()) return "social_hold";
        if (!(hurtOne && e.mind().inFrenzy())
                && (seesThrough(e) || relaxedNeed ? s.nutrition() < 15 || s.energy() < 15 : s.urgentNeed())) return "urgent_need";
        if (!s.awake()) return "sleeping";
        if (e.life().mealTicks() != 0) return "meal";
        if (!e.life().activity().equals(Behaviors.IDLE)) return "life_" + e.life().activity();
        if (e.family().active() && !e.family().yieldsToComfort()) return "family_" + e.family().activity();
        if (e.family().awaitingLanding()) return "awaiting_landing";
        if (e.childhood().active()) return "childhood";
        if (e.careApproach().observedParent() != null) return "care_approach";
        if (e.house().active()) return "house";
        if (e.habitat().active()) return "habitat";
        if (e.independence().active()) return "independence";
        if (e.settlement().active() || e.settlement().duties().active()) return "settlement";
        if (e.moldExile().active()) return "mold_exile";
        if (e.groupInteraction().active()) return "group";
        if (e.playLife().active()) return "play";
        if (e.pet().busy()) return "pet";
        if (e.dailyLife().active()) return "daily";
        if (WildEvents.reserved(e)) return "wild_event";
        if (SettlementSeasons.confined(e)) return "confined";
        return null;
    }

    /** One in the middle of a comforting, or a young that has its lost parent before it, is not turned away by a hunger or a tiredness it can bear. */
    private static boolean seesThrough(YukkuriEntity e) { return e.woundComfort().active() || e.family().regained() != null; }

    /** A kin that is itself hurt, hungry or tired needs care before it can give any; an actively leaking kin lifts the margin (docs: care checks only urgent need). */
    private static String unableReason(YukkuriEntity licker) { return unableReason(licker, false); }
    private static String unableReason(YukkuriEntity licker, boolean urgentVictim) {
        var busy = busyReason(licker, false, urgentVictim);
        if (busy != null) return "licker_" + busy;
        if (!MouthGates.allowsLick(licker.component(YukkuriComponents.MOUTH).freeForExternalWork())) return "licker_mouth_busy";
        var s = Participation.snapshot(licker);
        boolean continuing = seesThrough(licker) || urgentVictim;
        if (!Participation.hasReserve(s, continuing)) return s.nutrition() < (continuing ? 15 : 40) ? "licker_hungry" : "licker_tired";
        if (urgentVictim ? s.weak() || s.dying() || licker.body().condition().painSeverity() > 2 : !licker.body().condition().readyToLick())
            return "licker_hurt";
        if (licker.life().spicyTicks() != 0) return "licker_spicy";
        if (!(licker.family().adult() || licker.family().stage() != FamilyLife.Stage.BABY && licker.childhood().canJump())) return "licker_too_young";
        return null;
    }


    /**
     * Who is worth a kin's comfort: a visible wound, a dying body, or one hit a moment ago that the kin can see (comfort only,
     * nothing to mend unless a mild wound is open).
     */
    private String needReason(YukkuriEntity victim) {
        if (entity.family().regained() == victim && !ownErrand(victim)) return "reunited";
        if (victim.mind().inFrenzy()) return "non_yukkuri_frenzy";
        if (victim.body().condition().hasSkinOrBurnDamage()) return "wound";
        if (victim.body().dying()) return "dying";
        if (victim.body().mold() > 0) return "mold";
        long now = victim.level().getGameTime();
        if (victim.woundComfort().hurtAt >= 0 && now - victim.woundComfort().hurtAt <= WITNESS_WINDOW
                || victim.getUUID().equals(sawHurt) && now - sawHurtAt <= WITNESS_WINDOW) return "witnessed_hurt";
        // Low over its owner's scold, slight, penance or its hat taken, and not yet through the worst of it (EmotionCourse.cowed): its own young comes.
        return victim.mind().feeling().cowed() ? "chastened" : null;
    }

    /**
     * A cowed parent her owner has sent somewhere (to her nest) has an errand of her own: the receiving would hold her still and pin her
     * from it, so her young does not come while it runs and leaves if it is given in the middle; it comes once she is done.
     */
    private static boolean ownErrand(YukkuriEntity victim) {
        return victim.pet().care().commands().active();
    }

    /** A cowed one is comforted by its own young only (not one grown up), which sees it so and is not busy with a grip's aftermath (family/KinWitness). */
    private String chastenedReason(YukkuriEntity parent, boolean noticing) {
        if (!Bonds.parentOf(parent, entity)) return "not_my_parent";
        if (entity.family().adult()) return "grown";
        if (entity.kinWitness().engaged() || parent.kinWitness().engaged()) return "kin_witness";
        return noticing && !Senses.sees(entity, parent) ? "not_seen" : null;
    }

    /**
     * A visible wound, not a newborn (the birth staging already comforts a fallen newborn), nobody licking it yet. A kin that only
     * notices it does not set out after one running or cowering; a parent that watched it suffer goes to it all the same.
     */
    private String victimReason(YukkuriEntity victim, boolean noticing) {
        if (victim.family().stage() == FamilyLife.Stage.BABY && !victim.mind().inFrenzy()) return "newborn";
        if (Participation.beingTended(victim, entity)) return "being_licked";
        String need = needReason(victim);
        if (need == null) return "no_wound";
        if (victim.woundComfort().relief != 0 && !need.equals("reunited")) return "already_soothed";
        if (noticing && frightened(victim)) return "victim_frightened";
        var busy = busyReason(victim, true);
        return busy == null ? null : "victim_" + busy;
    }


    /**
     * Mate (mutual), parent or child, who does not dislike it and actually recognises it: without its accessory a
     * kin is known only by an observer clever enough ({@link io.github.longshou.mcyukkuri.headwear.Recognition}); kin are no
     * exception (user correction 2026-10-18).
     */
    private String kinReason(YukkuriEntity victim) {
        UUID me = entity.getUUID(), other = victim.getUUID();
        if (!entity.life().canRecognize(victim)) return "unrecognized";
        if (!(Bonds.comfortFamily(entity, victim))) return "not_kin";
        if (MoldExile.avoids(entity, victim)) return "avoids_mold";
        if (YukkuriWorldData.get(level()).affinity(me, other) < BondLevels.AFFINITY_NEUTRAL) return "dislikes";
        return null;
    }

    private double strangerFrenzyChance(YukkuriEntity victim) {
        if (!victim.mind().inFrenzy() || !entity.family().adult() || entity.profile().dangerToYukkuri()
                || !entity.life().canRecognize(victim) || MoldExile.avoids(entity, victim)
                || entity.danger().isHostile(victim.getUUID())) return 0.0;
        var p = entity.life().personality();
        int affinity = YukkuriWorldData.get(level()).affinity(entity.getUUID(), victim.getUUID());
        return io.github.longshou.mcyukkuri.mind.NonYukkuriCourse.strangerComfortChance(
                p.friendliness(), p.attachment(), p.boldness(), p.selfControl(),
                !victim.family().adult(), affinity, p.fear(victim.getUUID()));
    }

    /** Kin always qualify (unchanged); for a screaming stage-1 frenzy case, a peaceful non-kin adult may step in by temper. */
    private String comforterReason(YukkuriEntity victim) {
        String why = kinReason(victim);
        if (why == null) return null;
        return victim.mind().inFrenzy() && strangerFrenzyChance(victim) > 0.0 ? null : why;
    }

    /** Whether hearing a stage-1 frenzy scream can prompt this body to scan right away for comforting (kin or temper-willing peaceful adult). */
    public boolean canNoticeFrenzy(YukkuriEntity victim) {
        return victim.mind().inFrenzy() && (Bonds.comfortFamily(entity, victim) || strangerFrenzyChance(victim) > 0.0);
    }

    private boolean kin(YukkuriEntity victim) { return kinReason(victim) == null; }

    /** Why this one is not licking {@code victim} right now (null: it would start). Diagnostic and plan share it. */
    public String whyNot(YukkuriEntity victim) { return whyNot(victim, true); }

    /** {@code noticing}: found by looking round, so it must be in sight and calm; a reunion already knows where its young is. */
    private String whyNot(YukkuriEntity victim, boolean noticing) {
        if (victim == entity) return "self";
        var unable = unableReason(entity, victim.body().hasLeakingWound());
        if (unable != null) return unable;
        var v = victimReason(victim, noticing);
        if (v != null) return v;
        var k = comforterReason(victim);
        if (k != null) return k;
        if (noticing && !entity.hasLineOfSight(victim)) return "no_line_of_sight";
        if (cooldown > 0) return "cooldown_" + cooldown;
        return "chastened".equals(needReason(victim)) ? chastenedReason(victim, noticing) : null;
    }

    /**
     * A hurt kin this body can see and could comfort, judged apart from this body's own ordinary errand: an errand to its own bed
     * yields to it ({@link #startCare} makes the decision and the session once the body is free). Only the injured-companion path is
     * offered (a cowed parent has its own hesitation clock), and only a kin that does not fear this body. No scan clock, no roll.
     */
    public boolean kinToComfort() {
        if (entity.level().isClientSide || active() || cooldown > 0) return false;
        // Everything that would keep this body from licking, except the return home the comfort is yielding (a bed, an errand).
        String unable = unableReason(entity, true);
        if (unable != null && !unable.equals("licker_life_" + Behaviors.RETURN_HOME)) return false;
        return level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(NOTICE_RANGE),
                        other -> other != entity && needReason(other) != null && !"chastened".equals(needReason(other)))
                .stream().anyMatch(other -> {
                    String forOther = unableReason(entity, other.body().hasLeakingWound());
                    return (forOther == null || forOther.equals("licker_life_" + Behaviors.RETURN_HOME))
                            && victimReason(other, true) == null && comforterReason(other) == null
                            && other.life().personality().fear(entity.getUUID()) < 60 && entity.hasLineOfSight(other);
                });
    }

    /** An errand has just yielded to a hurt kin in sight: the next planning tick makes the decision. */
    public void noticeNow() { scan.defer(0); }

    public String describe() {
        var candidates = entity.level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(NOTICE_RANGE),
                        other -> other != entity && Bonds.comfortFamily(entity, other))
                .stream().limit(6).map(other -> "#" + other.getId() + ":" + whyNot(other)).toList();
        return "active=" + active() + " licking=" + licking() + " scan=" + scan.remaining()
                + " cooldown=" + cooldown + " relief=" + relief + " kin=" + String.join(",", candidates);
    }

    /** Kin hear the last words: the next planning tick looks at the dying one (a dying body lasts only ~80 ticks). */
    public void noticeDying() { noticeNow(); }

    @Override public boolean canContinue() { return seek != null ? unableReason(entity) == null : groundLicking() && valid(); }

    @Override public List<Desire> offers() {
        if (active()) return canContinue() ? List.of(offer(session.victim)) : List.of();
        // The parent it had lost is before it: no looking round, no hesitation.
        var regained = entity.family().regained();
        if (regained != null && whyNotRunTo(regained) == null) return List.of(offer(regained));
        if (cooldown > 0 || unableReason(entity, true) != null) return List.of();
        var found = scan.nearby(entity, NOTICE_RANGE, SCAN_TICKS + Math.floorMod(entity.getId(), 20),
                other -> other != entity && needReason(other) != null && whyNot(other) == null && !hesitates(other))
                .stream().map(this::offer).toList();
        var unseen = unableReason(entity, false) == null ? unseenParent() : null;
        if (unseen == null) return found;
        var all = new ArrayList<>(found);
        var at = remembered(unseen.getUUID());
        all.add(Desire.offer("care", "seek_parent", unseen.getUUID(), 100 * entity.life().personality().helpProbability(true, false),
                entity.position().distanceTo(at), Tier.ORDINARY, () -> List.of(entity.blockPosition(), BlockPos.containing(at)),
                () -> "seek_parent target=" + unseen.getUUID()));
        return all;
    }

    /** Where this young last saw or heard {@code id}, from its own memory (null: nowhere it could go). */
    private Vec3 remembered(UUID id) {
        var memory = entity.component(YukkuriComponents.COMPANION_MEMORY);
        var entry = memory.entry(id);
        return memory.local(entry) ? entry.lastPos() : null;
    }

    /**
     * The cowed parent it has made up its mind to go to and cannot see: its hesitation has run out, not so long ago that the moment has
     * passed. Where she is now it does not know.
     */
    private YukkuriEntity unseenParent() {
        if (kinSeen == null || kinDelay < 0 || entity.family().adult() || entity.kinWitness().engaged()) return null;
        long due = kinSeenAt + kinDelay, now = level().getGameTime();
        if (now < due || now - Math.max(due, kinLast) > KIN_GRACE || remembered(kinSeen) == null) return null;
        if (!(level().getEntity(kinSeen) instanceof YukkuriEntity parent) || !parent.isAlive() || kinReason(parent) != null
                || Senses.sees(entity, parent)) return null;
        // Already in earshot with something holding it back, there is nothing to look for: it waits where it is.
        return entity.component(YukkuriComponents.COMPANION_MEMORY).current(kinSeen) && heldBack(parent) != null ? null : parent;
    }

    /** Why this young, perceiving the parent it decided on, does not set out to press to it now (null: it may). */
    private String heldBack(YukkuriEntity parent) {
        if (needReason(parent) == null) return "no_need";
        String why = victimReason(parent, false);
        if (why == null) why = chastenedReason(parent, false);
        if (why == null && ownErrand(parent)) why = "victim_command";
        return why == null && wayShut(parent) ? "shut_out" : why;
    }

    private boolean startSeek(YukkuriEntity parent) {
        if (active() || seek != null) return false;
        var at = remembered(parent.getUUID());
        var stand = SurfaceApproach.lookStand(entity, at);
        seek = new Seek(parent, at, stand == null ? at : stand);
        entity.social().stop();
        if (entity.family().yieldsToComfort()) entity.family().stop();
        // One it hears right beside it needs no setting out after.
        if (!entity.component(YukkuriComponents.COMPANION_MEMORY).current(parent.getUUID())) entity.speak("kin_comfort_come");
        GameplayLog.event(entity, "kin", "comfort seek child={} parent={} last_at={}", entity.getId(), parent.getId(), GameplayLog.at(at));
        return true;
    }

    /** Walk to the last place, then look and listen all round; perceiving her there, or on the way, ends the search. */
    private void tickSeek() {
        var s = seek;
        var memory = entity.component(YukkuriComponents.COMPANION_MEMORY);
        memory.look(s.parent);
        if (memory.current(s.parent.getUUID())) {
            foundParent(s.parent);
            return;
        }
        if (!s.listening) {
            var walked = approach.tick("comfort_seek", entity, s.stand, 1.0, () -> SurfaceApproach.arrived(entity, s.stand));
            if (walked != IntentRunner.Result.RUNNING) {
                s.listening = true;
                s.yaw = entity.getYRot();
                SurfaceApproach.halt(entity);
                Performances.play(entity, "sad.search_lost_parent", Facts.of("lost_parent"));
                GameplayLog.event(entity, "kin", "comfort seek listening child={} parent={} at={} walk={}", entity.getId(), s.parent.getId(),
                        GameplayLog.at(entity.position()), walked);
            }
            return;
        }
        SurfaceApproach.face(entity, s.yaw + 90f * (s.listened / LOOK_TICKS));
        if (++s.listened < LOOKS * LOOK_TICKS) return;
        endSeek();
        kinSeen = null;
        cooldown = FAILED_COOLDOWN;
        Performances.play(entity, "sad.search_abandoned", Facts.of(""));
        BirthStaging.tears(entity);
        GameplayLog.event(entity, "kin", "comfort seek gave up child={} parent={} at={}", entity.getId(), s.parent.getId(),
                GameplayLog.at(entity.position()));
    }

    /** It perceives her again: comfort her if she is still low and lets it, by the same reasons as any time. */
    private void foundParent(YukkuriEntity parent) {
        endSeek();
        kinLast = level().getGameTime();
        String why = heldBack(parent);
        GameplayLog.event(entity, "kin", "comfort seek found child={} parent={} held={}", entity.getId(), parent.getId(), why == null ? "no" : why);
        if ("no_need".equals(why)) kinSeen = null;
        else if (why == null && begin(parent, true)) approachCowed(parent);
        else cooldown = INTERRUPTED_COOLDOWN;
    }

    private void endSeek() {
        seek = null;
        approach.stop();
        SurfaceApproach.halt(entity);
    }

    private void approachCowed(YukkuriEntity parent) {
        GameplayLog.event(entity, "kin", "comfort approach child={} parent={} waited={} course={}", entity.getId(), parent.getId(),
                level().getGameTime() - kinSeenAt, parent.mind().feeling().describe());
        kinSeen = null;
        kinShut = null;
    }

    /** No way to the cowed parent it set out for: the wait it has served stands, with no pause on top of it. */
    private void shutOut(Session s) {
        boolean hesitated = s.kin && !s.reunion;
        if (hesitated) {
            kinSeen = kinShut = s.victim.getUUID();
            kinLast = level().getGameTime();
        }
        failed("no_reachable_meeting", hesitated ? 0 : FAILED_COOLDOWN);
    }

    /**
     * Why this young does not run to {@code parent} now (null: it does): the reasons of any embrace, but no pause since one that went
     * well, and never while she is on her owner's errand, which would break the run off as it began.
     */
    private String whyNotRunTo(YukkuriEntity parent) {
        String why = ownErrand(parent) ? "victim_command" : ranInVain && cooldown > 0 ? "ran_in_vain" : unableReason(entity);
        if (why == null) why = victimReason(parent, false);
        return why == null ? kinReason(parent) : why;
    }

    /** This young has its lost parent before it and is about to run to her: she waits for it. */
    public boolean runsTo(YukkuriEntity parent) { return helping(parent) || entity.family().regained() == parent && whyNotRunTo(parent) == null; }

    private Desire offer(YukkuriEntity victim) {
        if (active() ? session.reunion : "reunited".equals(needReason(victim))) return CareGoal.offer(entity, victim, "reunion", 90, true);
        if (!kin(victim) && victim.mind().inFrenzy()) {
            double chance = strangerFrenzyChance(victim);
            return CareGoal.offer(entity, victim, "comfort", 25 + 25 * chance, false).aside(Math.min(1, entity.distanceTo(victim) / NOTICE_RANGE));
        }
        boolean urgent = victim.body().dying() || victim.body().healthRatio() < .35f || victim.body().hasLeakingWound();
        double pressure = Math.max(1 - victim.body().healthRatio(), entity.life().personality().helpProbability(true, urgent));
        // It has it before its eyes: like any thing at a known place it draws the body away from a lesser errand at once.
        return CareGoal.offer(entity, victim, "comfort", 100 * pressure, urgent).aside(Math.min(1, entity.distanceTo(victim) / NOTICE_RANGE));
    }

    @Override public boolean startCare(String need, YukkuriEntity found) {
        if (active()) return helping(found) && valid();
        if ("seek_parent".equals(need)) return startSeek(found);
        if ("reunion".equals(need)) {
            if (whyNotRunTo(found) != null || !open(new Session(entity, found, true, true))) return false;
            if (!entity.family().answeredCall(found) && !entity.status().reactions().threat().hiding()
                    && !found.status().reactions().threat().hiding()) entity.speakTo("child_sees_parent", found);
            return true;
        }
        scan.defer(SCAN_TICKS + entity.getRandom().nextInt(20));
        if ("chastened".equals(needReason(found))) return comeToCowedParent(found);
        float roll=entity.getRandom().nextFloat();
        double chance=!kin(found) && found.mind().inFrenzy() ? strangerFrenzyChance(found)
                : entity.life().personality().helpProbability(true,found.body().healthRatio()<.35f);
        if (roll >= chance) {
            cooldown = KIN_COOLDOWN;
            entity.life().personality().decided("comfort_declined");
            GameplayLog.event(entity,"comfort","help declined; victim={} roll={} chance={}",found.getUUID(),roll,chance);
            return false;
        }
        return begin(found, false);
    }

    /**
     * Its own parent, cowed by the owner, is in sight (F 6.2.10): the young hesitates by how it clings and how bold it is (never, if it
     * does not cling), a parent that dreads the owner and a harder discipline drawing it in sooner ({@link KinComfort#hesitation}); the
     * wait counts from the first scan that found the parent cowed, and any scan that does not restarts it. Meanwhile it goes on with
     * what it does. False for any other hurt one.
     */
    private boolean hesitates(YukkuriEntity parent) {
        if (!"chastened".equals(needReason(parent))) return false;
        long now = level().getGameTime();
        // With both parents cowed it has its mind on the one it saw first; the other's turn comes when that one is better, comforted, lost to
        // it or out of its reach.
        if (kinSeen != null && !parent.getUUID().equals(kinSeen) && now - kinLast <= KIN_GRACE
                && !(level().getEntity(kinSeen) instanceof YukkuriEntity first && wayShut(first))) return true;
        var feeling = parent.mind().feeling();
        // The wait is the young's own hesitation: scans that find the parent out of reach (the young busy, the parent in the middle of a
        // beat) do not restart it, only a long gap does (it lost sight of her for good).
        boolean fresh = !parent.getUUID().equals(kinSeen) || now - kinLast > KIN_GRACE;
        kinLast = now;
        if (fresh) {
            kinShut = null;
            var me = entity.life().personality();
            float eager = KinComfort.eagerness(me.attachment(), me.boldness(), entity.family().growthProgress());
            double dread = feeling.about() == null ? 0 : SocialDisposition.ownerDread(parent, feeling.about());
            kinSeen = parent.getUUID();
            kinSeenAt = now;
            kinDelay = KinComfort.hesitation(eager, dread, feeling.strength());
            GameplayLog.event(entity, "kin", "comfort notice child={} parent={} eager={} delay={} dread={} strength={} attachment={} boldness={}",
                    entity.getId(), parent.getId(), Math.round(eager * 100) / 100.0, kinDelay < 0 ? "never" : kinDelay, Math.round(dread * 100) / 100.0,
                    Math.round(feeling.strength() * 100) / 100.0, me.attachment(), me.boldness());
        }
        return KinComfort.holdsBack(kinDelay, now - kinSeenAt, () -> wayShut(parent));
    }

    /**
     * This parent cannot be reached now: the walk to it failed, and since then neither the meeting stand, the young nor who is on the
     * stand has changed. Asked by every way of setting out to it.
     */
    private boolean wayShut(YukkuriEntity parent) {
        if (!parent.getUUID().equals(kinShut)) return false;
        var spot = FamilyFeedingContact.approachSpot(entity, parent);
        return spot == null || !approach.admits(entity, spot);
    }

    /** It has made up its mind to go to its cowed parent. No chance roll: it comes by its own numbers or not at all. Returns whether the session has begun. */
    private boolean comeToCowedParent(YukkuriEntity parent) {
        if (ownErrand(parent)) {
            GameplayLog.limited(entity, "kin", "comfort_held_victim_command", 200, "comfort held back child={} parent={} reason=victim_command",
                    () -> new Object[]{entity.getId(), parent.getId()});
            return false;
        }
        // A refused start keeps the hesitation already served: the next scan tries again rather than waiting it all over.
        if (!begin(parent, true)) return false;
        entity.speak("kin_comfort_come_cowed");
        approachCowed(parent);
        return true;
    }

    /**
     * A parent that just begged for its young in a person's hand goes to lick it the moment it is let go (family/KinWitness): no noticing
     * scan and no chance to decline, and the ordeal counts as a hurt it saw. The same walk, contact and receiver as any comfort: a young
     * still shaking or bolting is waited for until the parent sees it settle. Returns why it cannot (null: the session has begun).
     * {@code again}: the lick was broken off before it touched; the ordeal is not seen afresh (the young must still be hurt or seen
     * hurt within the witness window) and the short pause after an interruption does not apply.
     */
    public String reunite(YukkuriEntity child, boolean again) {
        if (again) cooldown = 0;
        else { sawHurt = child.getUUID(); sawHurtAt = entity.level().getGameTime(); }
        String why = whyNot(child, false);
        if (why != null) return why;
        return begin(child, false) ? null : "begin_refused";
    }

    static final boolean DEBUG = false;

    private boolean begin(YukkuriEntity victim, boolean kin) {
        if (active() || victim.woundComfort().session != null || victim.life().personality().fear(entity.getUUID()) >= 60) {
            GameplayLog.limited(entity,"comfort","begin_refused",200,"start refused; victim={} self_active={} victim_active={} victim_fear={}", () -> new Object[]{
                        victim.getUUID(),active(),victim.woundComfort().session!=null,victim.life().personality().fear(entity.getUUID())});return false;
        }
        return open(new Session(entity, victim, kin, false));
    }
    private boolean open(Session next) {
        var victim = next.victim;
        if (active() || victim.woundComfort().session != null || victim.life().personality().fear(entity.getUUID()) >= 60) return false;
        session = next;
        OPEN_VISITS.computeIfAbsent(next.level, k -> new HashSet<>()).add(next);
        ranInVain = false;
        lastContact = 0;
        interruption = null;
        entity.life().personality().protectRelation(victim.getUUID());
        // The session is one shared record: the hurt one is named in it and joins it by its own decision (perceiveVisit).
        entity.social().stop();
        // Everyday errands (waiting for the child, following the parent) are put down for the comforting.
        if (entity.family().yieldsToComfort()) entity.family().stop();
        entity.setPersistenceRequired();
        GameplayLog.event(entity,"comfort","approach started; victim=#{} uuid={} cause={} wounds={} health={}",
                victim.getId(),victim.getUUID(),needReason(victim),victim.body().wounds().size(),victim.getHealth());
        return true;
    }

    public boolean valid() {
        var why = invalidReason();
        if (why != null && DEBUG) MCYukkuri.LOGGER.info("[comfort-debug] session {} end: {}", entity.getId(), why);
        return why == null;
    }

    private String invalidReason() {
        if (!active()) return "inactive";
        var s = session;
        if (s.elapsed > APPROACH_LIMIT + CONTACT_TICKS + LOST_CONTACT) return "timeout";
        var licker = s.licker;
        var victim = s.victim;
        if (licker.level() != victim.level() || licker.distanceToSqr(victim) > 144) return "far";
        if (victim.life().personality().fear(licker.getUUID()) >= 60) return "fear";
        // Sight comes and goes on the way (a wall, a corner): the walk and the watch go to where it sees the hurt one, and the lick
        // itself needs the mouths to meet.
        // The lick only continues while the same wound is still there to worry about.
        var able = unableReason(licker, victim.body().hasLeakingWound());
        if (able != null) return able;
        var busy = busyReason(victim, true);
        if (busy != null) return "victim_" + busy;
        if (victim.woundComfort().session != null && victim.woundComfort().session != s && !victim.woundComfort().session.ended) return "victim_taken";
        if (s.kin && ownErrand(victim)) return "victim_command";
        // A new scold, blow or taken ornament on either breaks the embrace: it cries again, and the young comes anew.
        if (s.kin && s.contact > 0 && scoldings(s) != s.scoldings) return "scolded";
        if (s.reunion) return null;
        // A young that has come to its cowed parent stays pressed to her while her course still runs, even into its fading tail
        // (a late, timid young must not touch her and leave at once); the session's own contact length still ends it.
        if (licker.woundComfort().needReason(victim) == null && !(s.kin && victim.mind().feeling().kind() != null)) return "healed";
        return null;
    }

    private static int scoldings(Session s) { return s.licker.mind().feeling().scoldings() + s.victim.mind().feeling().scoldings(); }

    private boolean touching(Session s) {
        if (!s.licker.onGround() || !s.victim.onGround()) return false;
        if (s.side != KinEmbrace.Side.FRONT) {
            var stand = stand(s, s.side);
            if (s.contact > 0) return s.licker.position().subtract(stand).horizontalDistance() <= NUDGED;
            // They come together once: on the stand itself, the parent holding still for it, both turned the same way.
            return s.victimJoined && GoTo.at(s.licker, stand, s.yaw) && Math.abs(Mth.wrapDegrees(s.yaw - s.victim.yBodyRot)) <= Face.FACE_ARRIVED;
        }
        return FamilyFeedingContact.mouthsMeet(s.licker, s.victim);
    }

    /** Licker side: walk up beside the hurt one without teleporting, then lick. The hurt one is held still by {@link #tickReceiver()}. */
    public void tickGoal() {
        if (seek != null) {
            tickSeek();
            return;
        }
        if (!licking() || !valid()) { stop(); return; }
        var s = session;
        var victim = s.victim;
        boolean beside = s.side != KinEmbrace.Side.FRONT;
        if (!beside) entity.getLookControl().setLookAt(victim, 30, 30);
        if (frightened(victim)) {
            approach.stop();
            // It shrinks away: the kin is not one more thing to flee from. It waits where it can see it, and a lick it broke off starts
            // over once it has settled again.
            if (s.contact > 0) {
                if (++s.retries > RETRIES) { failed("victim_unsettled"); return; }
                GameplayLog.event(entity, "comfort", "lick broken off; victim={} contact={} retry={}", victim.getUUID(), s.contact, s.retries);
                s.contact = s.apart = s.elapsed = 0;
            }
            s.calm = 0;
            if (++s.waited > WAIT_LIMIT) { failed("victim_unsettled"); return; }
            watch(s);
            return;
        }
        // Calm is what the kin sees: it counts only while the hurt one is in its sight.
        if (s.calm < s.settle && Senses.sees(entity, victim) && ++s.calm == s.settle)
            GameplayLog.event(entity, "comfort", "victim settled; victim={} settle={} waited={} elapsed={}", victim.getUUID(), s.settle, s.waited, s.elapsed);
        s.elapsed++;
        if (s.reunion && !s.sided && s.victimJoined && s.contact == 0) { approach.stop(); takeSide(s); beside = s.side != KinEmbrace.Side.FRONT; }
        if (s.contact == 0 && (s.calm < s.settle || !touching(s))) {
            if (s.elapsed > APPROACH_LIMIT) { failed("approach_timeout stalled=" + s.stall); return; }
            if (s.reunion && !s.sided) { runToMeet(victim); return; }
            if (beside) { walkToSide(s); return; }
            var spot = FamilyFeedingContact.approachSpot(entity, victim);
            if (spot == null) {
                if (retryMeeting(s, "no_meeting_spot")) return;
                shutOut(s);
                return;
            }
            var route = approach.tick("comfort", entity, spot, .9,
                    () -> SurfaceApproach.arrived(entity, spot), victim);
            if (route == IntentRunner.Result.DONE) {
                s.meetingWait = 0;
                FamilyFeedingContact.faceEachOther(entity, victim);
            } else if (route != IntentRunner.Result.RUNNING) {
                if (retryMeeting(s, "route_" + route)) return;
                shutOut(s);
                return;
            } else {
                s.meetingWait = 0;
            }
            stalled(s, route == IntentRunner.Result.DONE ? SurfaceApproach.Result.ARRIVED : SurfaceApproach.Result.MOVING);
            return;
        }
        approach.stop();
        boolean touching = touching(s);
        // Nudged off her side it steps straight back to it; she goes on holding it meanwhile.
        if (beside && !touching) SurfaceApproach.walkAgainst(entity, stand(s, s.side), victim, .9);
        else SurfaceApproach.halt(entity);
        if (!beside) FamilyFeedingContact.faceEachOther(entity, victim);
        else if (touching) SurfaceApproach.face(entity, s.yaw);
        if (!touching) {
            if (++s.apart > LOST_CONTACT) failed("contact_lost");
            return;
        }
        s.apart = 0;
        if(s.contact==0){
            s.contactSince = level().getGameTime();
            s.scoldings = scoldings(s);
            // Pressed together they need no hello afterwards.
            entity.social().noteContact(victim);
            victim.social().noteContact(entity);
            GameplayLog.event(entity,"comfort","mouth contact started; victim={} elapsed={}",victim.getUUID(),s.elapsed);
        }
        // The young presses its cheek beside its parent and she gathers it in with her species' hair, braid, wing or body (MD-35).
        if (s.kin && s.contact == 0) {
            // Pressed to her, the young stays; she takes it in, still shaken (priority 2: the two take turns).
            if (!entity.status().reactions().threat().hiding() && !victim.status().reactions().threat().hiding()) {
                String line = s.reunion ? (s.teary ? "reunion_child" : null) : "kin_comfort_pressed";
                if (line != null) entity.speakTo(line, victim);
            }
            if (s.reunion) entity.family().embraced();
            GameplayLog.event(entity, "kin", "embrace child={} parent={} warmth={} rate={} side={} child_clip={} parent_clip={}", entity.getId(),
                    victim.getId(), Math.round(s.warmth * 100) / 100.0, KinComfort.rate(s.warmth), s.side.id,
                    beside ? KinEmbrace.nestle(s.side) : Behaviors.COMFORT_LICK,
                    beside ? hug(s) : Behaviors.COMFORT_RECEIVE);
        }
        s.contact++;
        // Held, it soon stops crying too.
        if (s.teary && s.contact % 30 == 1 && (!beside || s.contact < HELD_TICKS)) BirthStaging.tears(entity);
        if (s.contact % EASE_INTERVAL == 0) ease(victim);
        if (s.contact >= CONTACT_TICKS) complete();
    }

    /**
     * One failed meeting stand or route does not end the comforting at once: a kin still inside a nest steps out through its doorway
     * toward the other first, and a non-hesitation visit waits briefly (within {@link #APPROACH_LIMIT}) for a passing block or landing.
     */
    private boolean retryMeeting(Session s, String stall) {
        var here = NestDoorway.leaving(entity);
        boolean leavingNest = here != null && here != NestDoorway.at(s.victim, s.victim.position());
        if (s.kin && !s.reunion && !leavingNest) return false;
        approach.stop();
        if (leavingNest && entity.getNavigation() instanceof YukkuriGroundNavigation ground && ground.exitBed(.9)) {
            s.meetingWait = 0;
            s.stall = "leaving_nest";
            return true;
        }
        if (s.meetingWait >= MEETING_RETRY_TICKS) return false;
        s.meetingWait++;
        s.stall = stall;
        SurfaceApproach.halt(entity);
        SurfaceApproach.face(entity, SurfaceApproach.yaw(entity.position(), s.victim.position()));
        return true;
    }

    /** Straight to a parent that comes running too; while neither finds a way it keeps its eyes on her. */
    private void runToMeet(YukkuriEntity parent) {
        entity.getLookControl().setLookAt(parent, 30, 30);
        var spot = FamilyFeedingContact.approachSpot(entity, parent);
        if (spot != null) approach.tick("comfort", entity, spot, RUN, () -> SurfaceApproach.arrived(entity, spot), parent);
    }

    /**
     * To the parent's side: the stand lies against her body, so only her middle is kept off the route, and the last steps end on it
     * exactly; there the young turns the way she faces and waits for her to hold still. A side it cannot reach gives way to the next.
     */
    private void walkToSide(Session s) {
        var stand = stand(s, s.side);
        double left = entity.position().subtract(stand).horizontalDistance();
        SurfaceApproach.Result walked;
        if (left > GoTo.CONTACT_ARRIVED) {
            entity.getLookControl().setLookAt(s.victim, 30, 30);
            var route = approach.tickAgainst("comfort", entity, stand, s.reunion ? RUN : .9,
                    () -> entity.position().subtract(stand).horizontalDistance() <= GoTo.CONTACT_ARRIVED, s.victim);
            walked = route == IntentRunner.Result.RUNNING || route == IntentRunner.Result.DONE ? SurfaceApproach.Result.MOVING : SurfaceApproach.Result.BLOCKED;
        } else {
            approach.stop();
            walked = SurfaceApproach.walkAgainst(entity, stand, s.victim, .9);
            if (walked == SurfaceApproach.Result.ARRIVED) {
                SurfaceApproach.halt(entity);
                SurfaceApproach.face(entity, s.yaw);
            }
        }
        if (walked == SurfaceApproach.Result.BLOCKED) nextSide(s);
        else s.stall = s.calm < s.settle ? "unsettled" : walked == SurfaceApproach.Result.ARRIVED ? "parent_turning" : "walk_" + walked;
    }

    /**
     * What keeps the lick from starting this tick: the hurt one not yet seen calm, the walk to the stand, or, on the stand, the first
     * meeting test that fails. Logged when the kin stands on its stand and the mouths still do not meet.
     */
    private void stalled(Session s, SurfaceApproach.Result walking) {
        var victim = s.victim;
        String apart = !entity.onGround() || !victim.onGround() ? "airborne" : FamilyFeedingContact.mouthsApart(entity, victim);
        s.stall = s.calm < s.settle ? "unsettled" : walking != SurfaceApproach.Result.ARRIVED ? "walk_" + walking : "meet_" + apart;
        if (walking == SurfaceApproach.Result.ARRIVED && s.calm >= s.settle && apart != null)
            GameplayLog.limited(entity, "comfort", "stalled_" + apart, 200,
                    "approach stalled on the stand; victim={} condition={} distance={} window={}..{} elapsed={}", () -> new Object[]{
                            victim.getUUID(), apart, String.format(Locale.ROOT, "%.3f", entity.position().subtract(victim.position()).horizontalDistance()),
                            String.format(Locale.ROOT, "%.3f", FamilyFeedingContact.minimumMouthDistance(entity, victim)),
                            String.format(Locale.ROOT, "%.3f", FamilyFeedingContact.mouthDistance(entity, victim)), s.elapsed});
    }

    /** A stand a little off the shrinking one with it in sight; there (or with no way nearer) the kin stops and watches it. */
    private void watch(Session s) {
        var victim = s.victim;
        long now = entity.level().getGameTime();
        boolean near = entity.position().subtract(victim.position()).horizontalDistance() <= WATCH_DISTANCE + .5;
        if (!(near && Senses.sees(entity, victim))) {
            if (s.watch == null || now >= s.watchAt) { s.watch = SurfaceApproach.beside(entity, victim, WATCH_DISTANCE, 1.0); s.watchAt = now + 10; }
            if (s.watch != null && SurfaceApproach.walkResult(entity, s.watch, victim, .9) != SurfaceApproach.Result.BLOCKED) return;
        }
        SurfaceApproach.halt(entity);
        SurfaceApproach.face(entity, SurfaceApproach.yaw(entity.position(), victim.position()));
    }

    /** The hurt one waits for its kin and turns its face to it; it is not chased while fleeing (see {@link #frightened}). */
    public void tickReceiver() {
        if (!receiving() || frightened(entity)) return;
        var licker = session.licker;
        SurfaceApproach.halt(entity);
        if (session.side != KinEmbrace.Side.FRONT) {
            // Its young comes to her side: she keeps facing as she did, head and body (a look at it would turn both and move the stand away).
            SurfaceApproach.face(entity, session.yaw);
            return;
        }
        SurfaceApproach.face(entity, SurfaceApproach.yaw(entity.position(), licker.position()));
        entity.getLookControl().setLookAt(licker, 30, 30);
    }

    /**
     * The hurt one's goal lost the body: to a fright (the threat goal takes it before its stage is set), the session only pauses and
     * the kin waits for it to settle; to anything else, it ends.
     */
    public void receiverYielded() {
        if (receiving() && !frightened(entity) && !entity.status().reactions().threat().responding()) stop();
    }

    /** While a mild wound is open, a little health from the sugar-water saliva (the hurt one's mood eases on its own tick). */
    private void ease(YukkuriEntity victim) {
        if (YukkuriConfig.LICK_HEALS.get() && victim.body().canLickMend()) victim.heal(.25f);
    }

    private void complete() {
        var s = session;
        var victim = s.victim;
        var licker = s.licker;
        float beforeHealth=victim.getHealth(),beforeNutrition=licker.life().nutrition();
        // Pressed to its parent's side the young licked nothing, and it leaves her content instead of dwelling on her wound.
        boolean licked = s.side == KinEmbrace.Side.FRONT && !s.reunion;
        boolean mended = licked && YukkuriConfig.LICK_HEALS.get() && victim.body().canLickMend() && victim.body().lickMend();
        if (mended) licker.life().spendNutrition(3);
        // Mild wounds still open after a good lick are licked again soon; deep ones only wait the full comfort cooldown.
        s.victimRelief = s.reunion ? 0 : (victim.mind().inFrenzy() || mended && victim.body().canLickMend()) ? RELIEF_SHORT : RELIEF_COOLDOWN;
        s.completed = true;
        licker.dailyLife().comfort(10);
        if (licked) Performances.play(licker, "sad.wound_licked", Facts.of(""));
        BirthStaging.affection(licker);
        var relations = YukkuriWorldData.get(level());
        relations.relate(licker.getUUID(), victim.getUUID(), 1);
        GameplayLog.event(licker,"comfort","completed; victim={} mended={} final_heal_health={} -> {} nutrition={} -> {} contact={} elapsed={} relief={}",
                victim.getUUID(),mended,beforeHealth,victim.getHealth(),beforeNutrition,licker.life().nutrition(),s.contact,s.elapsed,s.victimRelief);
        end(s.reunion ? INTERRUPTED_COOLDOWN : KIN_COOLDOWN);
    }

    private void failed(String reason) { failed(reason, FAILED_COOLDOWN); }

    private void failed(String reason, int pause) {
        if(active())GameplayLog.event(session.licker,"comfort","failed; victim={} reason={} elapsed={} contact={} apart={}",
                session.victim.getUUID(),reason,session.elapsed,session.contact,session.apart);
        if (active() && session.reunion) session.licker.woundComfort().ranInVain = true;
        end(pause);
    }

    public void stop() {
        if (DEBUG && session != null && !session.ended) {
            var trace = new Throwable().getStackTrace();
            MCYukkuri.LOGGER.info("[comfort-debug] stop entity {} contact {} elapsed {} by {} <- {} <- {}", entity.getId(), session.contact, session.elapsed,
                    trace.length > 1 ? trace[1] : "?", trace.length > 2 ? trace[2] : "?", trace.length > 3 ? trace[3] : "?");
        }
        // Broken off while looking, it may take the search up again while the moment lasts.
        if (seek != null) {
            endSeek();
            cooldown = INTERRUPTED_COOLDOWN;
        }
        if (session == null) return;
        if (!session.ended) {
            GameplayLog.event(session.licker,"comfort","interrupted; victim={} condition={} elapsed={} contact={}",
                    session.victim.getUUID(),invalidReason(),session.elapsed,session.contact);
            session.interruption = session.licker.mind().feeling().shaking() ? "own_fright" : "other";
            end(INTERRUPTED_COOLDOWN);
        } else leave();
    }

    private void end(int kinCooldown) {
        var s = session;
        if (s == null || s.ended) return;
        s.ended = true;
        s.endCooldown = kinCooldown;
        if (s.kin) {
            int gained = s.victim.mind().feeling().easedByKin() - s.easedAtOpen;
            GameplayLog.event(s.victim, "course", "eased_by_kin parent={} child={} contact={} gained={} len={} course={}", s.victim.getId(),
                    s.licker.getId(), s.contact, gained, s.lengthAtOpen - gained, s.victim.mind().feeling().describe());
        }
        leave();
    }

    public CompoundTag save() {
        var tag = new CompoundTag();
        tag.putInt("Cooldown", cooldown); tag.putInt("Relief", relief);
        return tag;
    }

    public void load(CompoundTag tag) {
        stop();
        cooldown = Math.clamp(tag.getInt("Cooldown"), 0, KIN_COOLDOWN);
        relief = Math.clamp(tag.getInt("Relief"), 0, RELIEF_COOLDOWN);
    }
}
