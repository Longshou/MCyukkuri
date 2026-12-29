package io.github.longshou.mcyukkuri.explore;

import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriGroundNavigation;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.family.FamilyLife.Stage;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.DriveMath;
import io.github.longshou.mcyukkuri.intent.ExecutorGate.Step;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.life.BehaviorContinuity;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.perception.CompanionMemory;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Hearing;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.social.DailyLife;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.social.Temperament;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.subspecies.SubspeciesLife.Congenital;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * One juvenile Marisa's longer stroll; a party is only juveniles (the captain too). Only the caller chooses a destination. A companion
 * knows the call and its last sight of her. Only the juvenile stage starts or joins a party (a subadult
 * no longer does); one who grows past it mid-trip finishes the trip.
 */
public final class ExpeditionDrive extends DriveGoal {
    private static final int SIGHT_MEMORY = 240;
    /** How far it walks toward a seen/remembered companion before the rally call (blocks). */
    private static final double APPROACH_DISTANCE = 16;
    /** The rally is a call to someone, ahead of ambient chatter ({@link Facts#priority}). */
    private static final int CALL_PRIORITY = 2;
    /** How near a companion still answers a rally: one who heard it on a stroll of her own may be some steps further off before she turns. */
    private static final double JOIN_REACH = 16;
    /** How long after the rally a party still counts as setting out, for kin who were busy when it was called. */
    private static final int SEE_OFF_TICKS = 240;
    /** One look to a side: long enough to turn there and take in what is in view. */
    private static final int LOOK_TICKS = 20;
    private static final double CALL_REACH = Hearing.radius(Cue.COMPANION_CALL.loudness, 100, false, false, false, 0);
    private static final class Recall {
        Vec3 at;
        long seenAt;
        Recall(Vec3 at, long seenAt) { this.at = at; this.seenAt = seenAt; }
    }
    private final YukkuriEntity body;
    private long nextCheck, deadline, lastSeen, answerAt, returnedAt = -1;
    private boolean returnedSpoken, arrived;
    private final Map<UUID, Recall> sightings = new LinkedHashMap<>();
    private UUID approachId;
    private long approachStart;
    private Vec3 approachFrom, approachPoint;

    private double pressure;
    private UUID addressee;
    /** The call this body last saw off from the side (its caller and the tick she spoke): one see-off per call. */
    private UUID sentOffCaller;
    private long sentOffAt = -1;
    /** The tick this captain's rally was spoken (-1: none) and who saw or heard it then: a call once heard stays heard while it is open. */
    private long rallyAt = -1, openingWaitUntil;
    private static final int OPENING_DEFER_LIMIT = 170;
    private Set<UUID> rallyWitnesses = Set.of();
    /** The tick this captain reached home; members who still follow her see it and come home themselves. */
    private long homeAt = -1;
    private boolean catchingUp;
    private BlockPos origin, waypoint;
    /** The shared dry-route walk toward the waypoint or home, one leg at a time. */
    private final GoTo.Travel route = new GoTo.Travel();
    private Vec3 anchor;
    private enum Opening { LOOK, HOP, PROUD, APPROACH, CALL }
    private Opening opening;
    private String homeward;
    private long turnedAt;
    /** What a captain is doing about one who is not behind her: standing and looking back, walking back, looking round where she last saw her. */
    private enum Search { WAIT, BACK, ROUND }
    private Search search;
    private long searchSince, nextGlance;
    /** Since when this body stands where it last saw the other and looks round for her (-1: it is not there). */
    private long roundSince = -1;

    public ExpeditionDrive(YukkuriEntity body) {
        super(body);
        this.body = body;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private ServerLevel level() { return (ServerLevel) body.level(); }
    private long now() { return body.level().getGameTime(); }
    private Temperament traits() { return body.life().personality().temperament(); }
    /** How the leader shows its pride (both the rally and the return): a cocky one struts (smug), the rest beam. */
    private String proudBand() { return traits().cocky() >= Temperament.LOW35 ? "proud" : "beaming"; }
    public boolean active() { return origin != null; }
    /** True while standing for the rally opening beats (look, hop, proud, call, or the rally clip before stepping out). */
    public boolean openingBeat() {
        return active() && opening != null && (opening != Opening.APPROACH
                || body.hasReaction() && body.reactionEntry().startsWith("joy.explore_rally"));
    }
    public boolean separated() { return active() && "lost_captain".equals(homeward); }
    private boolean departing() {
        return now() <= answerAt || body.hasReaction() && body.reactionEntry().startsWith("joy.explore_depart");
    }
    public boolean seeking() { return active() && opening == null && homeward == null && !departing(); }
    public void save(CompoundTag tag) { tag.putLong("YukkuriExpeditionNextCheck", nextCheck); }
    public void load(CompoundTag tag) { nextCheck = tag.getLong("YukkuriExpeditionNextCheck"); }
    private CompanionMemory companions() { return body.component(YukkuriComponents.COMPANION_MEMORY); }
    /** The captain this body remembers setting out behind (itself when it leads), or null. */
    private UUID captain() { return companions().captain(); }
    private boolean leading() { return body.getUUID().equals(captain()); }
    public boolean with(YukkuriEntity other) {
        UUID c = captain();
        return active() && other.expedition().active() && c != null && c.equals(other.expedition().captain());
    }
    public String describe() {
        return "expedition=" + active() + " pressure=" + pressure + " captain=" + captain() + " waypoint=" + waypoint
                + " anchor=" + anchor + " homeward=" + homeward;
    }

    /** First try the horizon she is looking at, then neighbouring headings. */
    private BlockPos destination() {
        var here = body.blockPosition();
        int near = 24, limit = 48;
        for (int i = 0; i < 12; i++) {
            double yaw = Math.toRadians(body.getYRot() + i * 30);
            int distance = near + body.getRandom().nextInt(limit - near + 1);
            var point = here.offset((int) Math.round(-Math.sin(yaw) * distance), 0, (int) Math.round(Math.cos(yaw) * distance));
            if (!level().hasChunkAt(point)) continue;
            var goal = level().getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, point);
            double range = goal.distSqr(here);
            if (range < near * near || range > limit * limit || !body.life().dryStand(goal)) continue;
            if (body.life().dryTravelPath(Set.of(goal)) != null) return goal;
        }
        return null;
    }

    private boolean explorer() {
        return body.getVariant().dialogueSpecies().equals("marisa") && body.status().identity().free()
                && !body.profile().houseBody() && !body.profile().aquatic() && !body.profile().dangerToYukkuri()
                && body.subspecies().congenital() == Congenital.NORMAL && body.family().stage() == Stage.JUVENILE;
    }

    private boolean free() { return busyReason() == null; }

    /** Pure gate: a chilled body or one urgently seeking warmth never starts, joins, or continues an outing. */
    static boolean temperatureAllowsOuting(boolean cold, boolean seekingUrgentWarmth) {
        return !cold && !seekingUrgentWarmth;
    }

    /** What keeps this body from an expedition's walk right now, or null when it is free. */
    private String busyReason() {
        if (!Senses.awake(body)) return "asleep";
        if (body.inert()) return "inert";
        if (!body.childhood().canLearn()) return "cannot_learn";
        if (body.isPassenger()) return "passenger";
        if (body.pet().care().walk().towed()) return "towed";
        if (body.settlement().underway()) return "settlement";
        if (body.family().carryingOrLifting()) return "carrying_young";
        if (body.life().hasUrgentNeed()) return "urgent_need";
        if (!temperatureAllowsOuting(body.life().temperature().cold(), body.life().temperature().seekingUrgentWarmth())) return "cold";
        if (body.life().mealTicks() != 0) return "eating";
        if (body.family().active() && !body.family().errand()) return "family_task";
        if (body.operations().active()) return "operation";
        if (body.duty().claimed()) return "duty";
        if (body.treasure().active() || body.treasure().expeditionFind()) return "treasure";
        if (BehaviorContinuity.emergency(body)) return "emergency";
        if (body.status().reactions().threat().responding()) return "threat";
        return null;
    }

    private boolean ready() { return unready() == null; }

    /** What keeps this body from joining or starting an expedition right now, or null when it is ready. */
    private String unready() {
        if (!explorer() || body.family().subadult()) return "not_explorer";
        var busy = busyReason();
        if (busy != null) return busy;
        if (body.family().tendsUnweaned()) return "tends_unweaned";
        if (body.dailyLife().active()) return "daily_life";
        if (body.groupInteraction().active()) return "group_interaction";
        if (body.grieving()) return "grieving";
        if (!DailyLife.wellAndFree(body, false)) return "unwell_or_busy";
        if (body.roaming().drawnToPlay()) return "drawn_to_play";
        return null;
    }

    private boolean daylight() { return level().isDay() && !level().isRaining(); }

    @Override protected boolean eligible() {
        if (active()) return free();
        if (heardCall() != null || sendOff() != null)
            return temperatureAllowsOuting(body.life().temperature().cold(), body.life().temperature().seekingUrgentWarmth());
        return now() >= nextCheck && ready() && daylight() && traits().is(Gate.EXPLORER)
                && body.life().nutrition() >= 50 && body.life().energy() >= 60;
    }

    static double expeditionWant(boolean seeingOff, boolean ongoing, double curious, double attached, double caring, double boredom) {
        double bored = Math.clamp(boredom / 100.0, 0, 1);
        if (seeingOff) return 48 + 16 * Math.clamp(attached, 0, 1) + 8 * Math.clamp(caring, 0, 1);
        if (ongoing) return 48 + 12 * Math.clamp(curious, 0, 1) + 8 * bored;
        return 40 + 14 * Math.clamp(curious, 0, 1) + 10 * bored;
    }

    @Override protected List<Desire> wants() {
        if (!eligible()) return List.of();
        var t = traits();
        var caller = active() ? null : heardCall();
        double want;
        if (caller != null) {
            var relation = body.life().personality().relation(caller.getUUID());
            long age = Math.max(0, now() - caller.expedition().rallyAt);
            want = ExpeditionRecruit.joinWant(body.dailyLife().boredom(), body.life().personality().boldness(),
                    t.curious(), relation.closeness(), age, CALL_WINDOW);
        } else {
            want = expeditionWant(sendOff() != null, active(), t.curious(), t.attached(), t.caring(), body.dailyLife().boredom());
        }
        return List.of(Desire.offer("explore", "expedition", null, want, 0, Tier.ORDINARY,
                () -> List.of(body.blockPosition(), active(), now() >= nextCheck), () -> "expedition"));
    }

    @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        if (!prepare()) return false;
        beginPrepared();
        return true;
    }

    private boolean prepare() {
        if (active()) return free();
        if (heardCall() != null || sendOff() != null) return true;
        if (now() < nextCheck) return false;
        nextCheck = now() + 200; // one look per boredom increment
        if (!ready() || !daylight() || !traits().is(Gate.EXPLORER) || body.life().nutrition() < 50 || body.life().energy() < 60)
            return false;
        double rate = traits().curious() * Temperament.ramp(body.dailyLife().boredom(), 20, 85);
        pressure += rate;
        if (pressure < 1) return false;
        pressure = 0;
        waypoint = destination();
        if (waypoint == null) {
            GameplayLog.limited(body, "explore", "no_route", 1200, "no dry destination from={}", body.blockPosition());
            return false;
        }
        return true;
    }

    private void begin(YukkuriEntity caller) {
        companions().followCaptain(caller.getUUID());
        catchingUp = false;
        roundSince = -1;
        returnedAt = -1;
        returnedSpoken = false;
        homeAt = -1;
        rallyAt = -1;
        // A party comes home to where it set out: a listener who answered from further along the way does not turn back only that far.
        origin = caller == body ? body.blockPosition() : caller.expedition().origin;
        body.family().leaveOnTrip();
        deadline = now() + 4600; // the former long trip budget includes time given over to errands and flight
        homeward = null;
        pressure = 0;
    }

    private void beginPrepared() {
        if (active()) return; // resuming after an errand
        var caller = heardCall();
        if (caller != null) {
            join(caller);
            return;
        }
        var leaving = sendOff();
        if (leaving != null) {
            seeOff(leaving);
            return;
        }
        begin(body);
        GameplayLog.event(body, "explore", "spark curiosity={} boredom={} origin={} waypoint={}",
                traits().curious(), body.dailyLife().boredom(), origin, waypoint);
        opening = Opening.LOOK;
        sightings.clear();
        rememberCompanions();
        // Face a familiar Marisa through the invitation. Who answers is up to the witnesses at the call.
        addressee = level().getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(10),
                peer -> peer != body && peer.isAlive() && peer.getVariant().dialogueSpecies().equals("marisa")
                        && body.distanceToSqr(peer) <= 100 && Senses.sees(body, peer) && body.life().canRecognize(peer))
                .stream().min(Comparator.comparingDouble(body::distanceToSqr)).map(YukkuriEntity::getUUID).orElse(null);
        if (!Performances.play(body, "joy.explore_spark", Facts.of(""), () -> active() && opening == Opening.LOOK)) {
            if (Performances.canDefer(body, "joy.explore_spark")) openingWaitUntil = now() + OPENING_DEFER_LIMIT;
            else finish("distracted");
        }
    }

    @Override public Commitment commitment() { return arrived ? Commitment.HARD : opening != null ? Commitment.SOFT : Commitment.NONE; }
    @Override public boolean stillValid() { return active() && free(); }
    @Override public void end(String reason) {
        SurfaceApproach.stopWalking(body);
        route.stop();
        // A member that leaves the walk to eat: the others notice, or do not.
        if (reason.equals("drive_switch:life:meal"))
            GameplayLog.event(body, "explore", "stops for food captain={} nutrition={}", captain(), body.life().nutrition());
        if (opening != null) finish("interrupted_call");
    }

    private void finish(String reason) {
        GameplayLog.event(body, "explore", "ended reason={} captain={} homeward={}", reason, captain(), homeward);
        // Four minutes around the midpoint, shifted by up to half a minute each way by patience.
        nextCheck = now() + 4200 + Math.round(1200 * traits().patient());
        addressee = null;
        arrived = false;
        companions().leaveParty();
        opening = null;
        openingWaitUntil = 0;
        search = null;
        origin = waypoint = null;
        route.stop();
        anchor = null;
        approachId = null;
        approachFrom = approachPoint = null;
        sightings.clear();
    }

    /** The clock only ages this body's intention and sight memory, including while another goal owns movement. */
    public void clock() {
        if (!active() || arrived) return;
        // Lifted off by a predator she is still one of the party: her companions lose her, not the trip.
        boolean taken = body.getVehicle() instanceof YukkuriEntity lifter && lifter.profile().dangerToYukkuri();
        if (now() >= deadline || !explorer() || body.settlement().underway() || body.isPassenger() && !taken || body.life().isSleeping()) {
            finish(now() >= deadline ? "timeout" : "unavailable");
            return;
        }
        if (homeward == null) {
            if (!daylight()) turn(level().isRaining() ? "rain" : "dusk");
            else if (body.life().energy() < 40 || body.life().nutrition() < 35 || body.life().hasUrgentNeed()) turn("needs");
            else if (!leading()) {
                if (level().getEntity(captain()) instanceof YukkuriEntity peer && peer.isAlive() && Senses.sees(body, peer)) {
                    anchor = peer.position();
                    lastSeen = now();
                    var trip = peer.expedition();
                    // Seeing her home is greeted by the own goal's tick; losing her is decided where she was last seen (follow).
                    if (!(trip.homeAt >= 0 && now() - trip.homeAt <= 100) && !trip.leading()) turn("dispersed");
                }
            }
        }
    }

    private void turn(String reason) {
        homeward = reason;
        turnedAt = now();
        opening = null;
        openingWaitUntil = 0;
        route.stop();
        GameplayLog.event(body, "explore", "turn reason={} origin={} nutrition={} energy={}", reason, origin,
                body.life().nutrition(), body.life().energy());
    }

    public void foundTreasure() {
        if (seeking()) turn("pickup");
    }

    /** The tick this body came home (a treasure stored, or the walk's end), or -1; kin who perceive the returner gather round her and welcome her. */
    public long returnedAt() { return returnedAt; }
    /** Whether the returner's line at home was actually spoken (then kin may hear her; before that only sight draws them). */
    public boolean returnedSpoken() { return returnedSpoken; }

    /** Publishes the return: what kin perceive of it is their own welcome to give (family WelcomeAttendance). */
    private void returned(boolean spoken) {
        returnedAt = now();
        returnedSpoken = spoken;
    }

    public void storedTreasure() {
        if (active() && "pickup".equals(homeward)) {
            turn("treasure");
            returned(false);
        }
    }

    /** The announcement at the door can wait for a speaking turn after the shard has changed slots. */
    public void announcedTreasure(boolean spoken) {
        if (active() && "treasure".equals(homeward)) returnedSpoken = spoken;
    }

    /** A sighting, a heard warning or direct flight can each be the first sign of danger. */
    public boolean alarm() {
        if (!active() || mourning() || "loss".equals(homeward) || "alarm".equals(homeward)) return false;
        turn("alarm");
        return true;
    }

    public void witnessedDeath(YukkuriEntity member, boolean kin) {
        if (!companions().together(member)) return;
        if (member.getUUID().equals(captain())) companions().leaveParty();
        // Kin bereave immediately. A fleeing companion droops when flight gives her the ground back.
        turn(kin ? "loss" : Performances.relation(body, member).equals("friend") ? "friend_dead" : "member_dead");
    }

    private boolean mourning() { return "friend_dead".equals(homeward) || "member_dead".equals(homeward); }

    private Facts answer() {
        // The captain already lifted her chin at the rally. She nods to set off.
        return Facts.of("explore_depart").band(!leading() && traits().is(Gate.BOLDISH) ? "bold" : "");
    }

    /** A rally stays open long enough for an eager listener to sustain the ordinary switch window (100 ticks) and still answer. */
    private static final int CALL_WINDOW = DriveMath.SUSTAIN_EVALUATIONS * DriveMath.EVALUATE_EVERY + 100;
    /** Whether this captain's rally is still in the air (a hearer perceives it herself, see {@link #heardCall}). */
    private boolean calling() { return rallyAt >= 0 && now() - rallyAt <= CALL_WINDOW && leading(); }

    /** Whether this captain's party is still setting out: someone who was busy at the call can still see her off while she is in sight. */
    private boolean settingOut() { return rallyAt >= 0 && now() - rallyAt <= SEE_OFF_TICKS && leading() && active(); }

    /** The caller whose fresh rally this body perceives and would answer, or null: a pure read the join admission and start share. */
    public YukkuriEntity heardCall() {
        if (!explorer()) return null;
        for (var caller : level().getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(JOIN_REACH),
                c -> c != body && c.isAlive() && c.expedition().calling())) {
            if (perceivesCall(caller) && answers(caller)) return caller;
        }
        return null;
    }

    private boolean answers(YukkuriEntity caller) {
        var unready = unready();
        if (unready == null && body.distanceToSqr(caller) > JOIN_REACH * JOIN_REACH) unready = "out_of_reach";
        if (unready == null && !body.life().canRecognize(caller)) unready = "unrecognized_caller";
        if (unready != null) return false;
        var relation = body.life().personality().relation(caller.getUUID());
        return ExpeditionRecruit.willing(traits(), relation.closeness(), SocialDisposition.wariness(body, relation));
    }

    /** The witness's own begin: it heard the call, remembers the caller as its captain and answers. */
    private void join(YukkuriEntity caller) {
        var relation = body.life().personality().relation(caller.getUUID());
        GameplayLog.event(body, "explore", "decision=join caller={} curiosity={} friendliness={} wariness={} timid={}",
                caller.getUUID(), traits().curious(), traits().friendliness(), SocialDisposition.wariness(body, relation), traits().timid());
        begin(caller);
        lastSeen = now();
        anchor = caller.position();
        SurfaceApproach.halt(body);
        // The call answers her cry for company. The cry's longer face hold must not reject her shorter reply.
        if (body.reactionEntry().equals("sad.child_lost")) body.cancelReaction();
        answerAt = now() + Performances.notice(body);
        Performances.playNoticed(body, "joy.explore_depart", answer().to(caller).whenSpoken(this::noteDeparture));
    }

    /** A follower who sees her captain home comes home with her and greets whoever else is there. */
    private boolean greetAtHome(YukkuriEntity captainBody) {
        if (!body.life().canRecognize(captainBody) || body.grieving() || BehaviorContinuity.emergency(body)) return false;
        Performances.playNoticed(body, "joy.explore_return", Facts.of("").to(captainBody));
        returned(false);
        finish("rejoined_home");
        return true;
    }

    private boolean seesCaptainHome() {
        if (!(level().getEntity(captain()) instanceof YukkuriEntity peer) || !peer.isAlive() || !Senses.sees(body, peer)) return false;
        var trip = peer.expedition();
        return trip.homeAt >= 0 && now() - trip.homeAt <= 100 && greetAtHome(peer);
    }

    /** Whether this body has come home with a find and is delivering it before the family welcome. */
    public boolean treasureHomecoming() {
        return active() && ("pickup".equals(homeward) || "treasure".equals(homeward));
    }

    /** A juvenile Marisa this explorer recognizes as a possible companion (sibling or friend, by her own sight and relation). */
    private boolean companion(YukkuriEntity peer) {
        return ExpeditionRecruit.candidate(peer == body, peer.isAlive(), peer.getVariant().dialogueSpecies().equals("marisa"),
                peer.family().stage() == Stage.JUVENILE && !peer.family().subadult(), body.life().canRecognize(peer),
                body.life().personality().relation(peer.getUUID()).closeness());
    }

    private YukkuriEntity companion(UUID id) {
        return id != null && level().getEntity(id) instanceof YukkuriEntity peer && peer.isAlive() && companion(peer) ? peer : null;
    }

    /** Sightings in view now refresh memory; sightings past the memory window are forgotten. */
    private void rememberCompanions() {
        long current = now();
        for (var peer : level().getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(16),
                peer -> companion(peer) && Senses.sees(body, peer))) {
            var memory = sightings.get(peer.getUUID());
            if (memory == null) sightings.put(peer.getUUID(), new Recall(peer.position(), current));
            else { memory.at = peer.position(); memory.seenAt = current; }
        }
        sightings.values().removeIf(memory -> current - memory.seenAt > ExpeditionRecruit.RECENT);
    }

    /** Within the call's open-air hearing and in line of sight: the companion hears this call. */
    private boolean canCall(YukkuriEntity peer) {
        return body.distanceToSqr(peer) <= CALL_REACH * CALL_REACH && body.hasLineOfSight(peer);
    }

    private ExpeditionRecruit.Sighting chosenSighting() {
        long current = now();
        var list = new ArrayList<ExpeditionRecruit.Sighting>(sightings.size());
        for (var entry : sightings.entrySet()) {
            var peer = companion(entry.getKey());
            var memory = entry.getValue();
            var at = memory.at;
            list.add(new ExpeditionRecruit.Sighting(entry.getKey(), body.position().distanceToSqr(at), current - memory.seenAt,
                    peer != null && canCall(peer), entry.getKey().equals(addressee)));
        }
        return ExpeditionRecruit.choose(list);
    }

    private boolean beginApproach(YukkuriEntity peer) {
        approachId = peer.getUUID();
        approachStart = now();
        approachFrom = body.position();
        approachPoint = sightings.containsKey(approachId) ? sightings.get(approachId).at : peer.position();
        opening = Opening.APPROACH;
        GameplayLog.event(body, "explore", "recruit approach companion={} distance={} view={}", peer.getUUID(),
                Math.round(body.distanceTo(peer) * 10) / 10.0, body.hasLineOfSight(peer) ? "open" : "blocked");
        return true;
    }

    /** False when the chosen companion is already in earshot or none is remembered; true when the opening walks toward her. */
    private boolean startApproach() {
        rememberCompanions();
        var pick = chosenSighting();
        if (pick == null || pick.inCall()) return false;
        var peer = companion(pick.id());
        return peer != null && beginApproach(peer);
    }

    private void approachTick() {
        if (approachId == null) {
            // The search is over (reached or given up).
            SurfaceApproach.stopWalking(body);
            rally();
            return;
        }
        var peer = companion(approachId);
        if (peer == null) { approachGaveUp("gone", null); return; }
        if (canCall(peer)) {
            route.stop();
            SurfaceApproach.stopWalking(body);
            Motor.face(body, SurfaceApproach.yaw(body.position(), peer.position()));
            addressee = approachId;
            anchor = peer.position();
            GameplayLog.event(body, "explore", "recruit approach reached companion={} distance={} ticks={}", peer.getUUID(),
                    Math.round(body.distanceTo(peer) * 10) / 10.0, now() - approachStart);
            approachId = null;
            rally();
            return;
        }
        if (body.position().distanceTo(approachFrom) > APPROACH_DISTANCE) { approachGaveUp("too_far", peer); return; }
        if (Senses.sees(body, peer)) approachPoint = peer.position();
        else if (sightings.get(approachId) != null) approachPoint = sightings.get(approachId).at;
        Motor.face(body, SurfaceApproach.yaw(body.position(), approachPoint));
        double gap = body.position().distanceTo(approachPoint);
        if (route.tick("recruit_approach", body, approachPoint, gap >= 7 ? 1.25 : 1.0, () -> canCall(peer)) == IntentRunner.Result.EXHAUSTED)
            approachGaveUp("blocked", peer);
    }

    private void approachGaveUp(String reason, YukkuriEntity peer) {
        route.stop();
        SurfaceApproach.stopWalking(body);
        GameplayLog.event(body, "explore", "recruit approach gave up companion={} reason={} distance={} ticks={} walked={}",
                approachId, reason, peer == null ? -1 : Math.round(body.distanceTo(peer) * 10) / 10.0,
                now() - approachStart, Math.round(body.position().distanceTo(approachFrom) * 10) / 10.0);
        approachId = null;
    }

    private void rally() {
        opening = Opening.CALL;
        if (!Performances.play(body, "joy.explore_rally", Facts.of("explore_rally").priority(CALL_PRIORITY).whenSpoken(this::recruit),
                () -> active() && opening == Opening.CALL)) {
            if (Performances.canDefer(body, "joy.explore_rally")) openingWaitUntil = now() + OPENING_DEFER_LIMIT;
            else finish("interrupted_call");
        }
    }

    private List<Senses.Witness> witnesses(boolean spoken) {
        var witnesses = Senses.witnesses(level(), body.getEyePosition(), null, Cue.COMPANION_CALL, body);
        if (!spoken) witnesses.removeIf(w -> w.via() != Senses.Via.SAW);
        return witnesses;
    }

    private void recruit(boolean spoken) {
        rallyAt = now();
        rallyWitnesses = witnesses(spoken).stream().map(w -> w.body().getUUID()).collect(Collectors.toSet());
        GameplayLog.event(body, "explore", "rally listeners={} destination={}", rallyWitnesses.size(), waypoint);
    }

    private void noteDeparture(boolean spoken) {
        for (var witness : witnesses(spoken))
            witness.body().family().headcount().sawOut(body);
    }

    /** Whether this body took in {@code caller}'s fresh rally, or sees her now (the join and the see-off share this). */
    private boolean perceivesCall(YukkuriEntity caller) {
        var trip = caller.expedition();
        return trip.calling() && trip.rallyWitnesses.contains(body.getUUID())
                || Senses.perceives(body, caller.getEyePosition(), null, Cue.COMPANION_CALL) == Senses.Via.SAW;
    }

    /**
     * The caller whose departure this body, staying behind, sees off: kin who took in her rally and did not join. The beat is its own
     * (its temperament), chosen by the selector like a join; one beat per call.
     */
    private YukkuriEntity sendOff() {
        if (active() || !Senses.awake(body) || body.hasReaction() || BehaviorContinuity.emergency(body) || heardCall() != null) return null;
        for (var caller : level().getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(JOIN_REACH),
                c -> c != body && c.isAlive() && c.expedition().settingOut())) {
            if (caller.getUUID().equals(sentOffCaller) && caller.expedition().rallyAt == sentOffAt) continue;
            if (body.life().canRecognize(caller) && Bonds.careOrMate(body, caller) && perceivesCall(caller)) return caller;
        }
        return null;
    }

    private void seeOff(YukkuriEntity caller) {
        sentOffCaller = caller.getUUID();
        sentOffAt = caller.expedition().rallyAt;
        body.family().headcount().sawOut(caller);
        var t = traits();
        boolean shown = t.is(Gate.ATTACHED) || !t.is(Gate.BOLDISH)
                ? Performances.play(body, "fear.explore_family_watch", Facts.of("wait_family").band(t.is(Gate.TIMID) ? "timid" : "").to(caller))
                : Performances.play(body, "joy.farewell_bless", Facts.of("farewell_bless").to(caller));
        if (shown) GameplayLog.event(body, "explore", "see-off captain={} member={} via={}", caller.getUUID(), body.getUUID(),
                Senses.perceives(body, caller.getEyePosition(), null, Cue.COMPANION_CALL));
    }

    private void follow() {
        // Stroll around the last perceived companion spot. Close the gap faster outside the band; without sight of the leader, walk to
        // the last seen spot (a corner hides her) instead of idling inside the band until sight memory runs out.
        double gap = body.distanceToSqr(anchor);
        var leader = level().getEntity(captain()) instanceof YukkuriEntity peer && peer.isAlive() ? peer : null;
        boolean sees = leader != null && Senses.sees(body, leader);
        catchingUp = gap >= 49 || catchingUp && gap > 25;
        // Starts at the very spot: one step short of it the corner that hid her hides her still. A nudge does not end the look round.
        if (!sees && (SurfaceApproach.arrived(body, anchor) || roundSince >= 0 && gap <= 1)) {
            if (lookedRound() && now() - lastSeen > SIGHT_MEMORY) loseCaptain();
            return;
        }
        roundSince = -1;
        if (sees && gap <= 9) {
            SurfaceApproach.stopWalking(body);
            Motor.face(body, SurfaceApproach.yaw(body.position(), anchor));
        } else if (SurfaceApproach.walkResult(body, anchor, null, catchingUp || !sees ? 1.25 : 1) == SurfaceApproach.Result.BLOCKED
                && now() - lastSeen > SIGHT_MEMORY) loseCaptain();
    }

    /** She is not where this body last saw her and not in sight from there: it is on its own and goes home. */
    private void loseCaptain() {
        companions().leaveParty();
        turn("lost_captain");
    }

    /** Stands and turns to each quarter in turn; true once every side has had its look. */
    private boolean lookedRound() {
        SurfaceApproach.stopWalking(body);
        if (roundSince < 0) roundSince = now();
        long looked = now() - roundSince;
        Motor.face(body, looked / LOOK_TICKS % 4 * 90);
        return looked >= 4 * LOOK_TICKS;
    }

    /**
     * A captain keeps in mind who set out with her. Every so often she stops and looks back; for one who is not close behind she waits,
     * then walks back to where she last saw her, as far as she minds, and goes home when she is not there either. True while it holds her walk.
     */
    private boolean mindsParty() {
        for (var member : sightings.entrySet())
            if (level().getEntity(member.getKey()) instanceof YukkuriEntity peer && peer.isAlive() && Senses.sees(body, peer)) {
                member.getValue().at = peer.position();
                member.getValue().seenAt = now();
                if (search != null && peer.expedition().separated()) {
                    turn("member_found"); // she had given up and is on her way home crying: the captain goes home with her
                    return true;
                }
            }
        double heed = ExpeditionRecruit.heed(traits());
        if (search == null) {
            if (sightings.isEmpty() || now() < nextGlance) return false;
            route.stop();
            search(Search.WAIT);
        }
        var behind = sightings.entrySet().stream()
                .filter(m -> m.getValue().seenAt < searchSince || body.distanceToSqr(m.getValue().at) > 49).findFirst().orElse(null);
        if (behind == null) return goesOn(heed);
        var last = behind.getValue();
        boolean seen = last.seenAt == now();
        long since = now() - searchSince;
        switch (search) {
            case WAIT -> {
                SurfaceApproach.stopWalking(body);
                Motor.face(body, SurfaceApproach.yaw(body.position(), last.at));
                if (since == LOOK_TICKS && !seen) Performances.play(body, "fear.explore_regroup", Facts.of("wait_family"));
                if (since < ExpeditionRecruit.waitsFor(traits())) return true;
                if (seen) return goesOn(heed);
                if (body.position().distanceTo(last.at) > ExpeditionRecruit.searchReach(heed)) {
                    GameplayLog.event(body, "explore", "goes on without member={} heed={} distance={}", behind.getKey(), heed,
                            body.position().distanceTo(last.at));
                    sightings.remove(behind.getKey());
                    return goesOn(heed);
                }
                search(Search.BACK);
                GameplayLog.event(body, "explore", "goes back for member={} heed={} distance={}", behind.getKey(), heed,
                        body.position().distanceTo(last.at));
            }
            case BACK -> {
                if (seen) search(Search.WAIT);
                else if (SurfaceApproach.arrived(body, last.at)
                        || SurfaceApproach.walkResult(body, last.at, null, 1) == SurfaceApproach.Result.BLOCKED) {
                    roundSince = -1;
                    search(Search.ROUND);
                }
            }
            case ROUND -> {
                if (seen) search(Search.WAIT);
                else if (lookedRound()) turn("member_missing");
            }
        }
        return true;
    }

    private void search(Search next) {
        search = next;
        searchSince = now();
    }

    private boolean goesOn(double heed) {
        search = null;
        nextGlance = now() + ExpeditionRecruit.glanceEvery(heed);
        return false;
    }

    private void walk(BlockPos target, int reach) {
        var result = route.tick("expedition_leg", body, Vec3.atBottomCenterOf(target), .85,
                () -> body.blockPosition().distSqr(target) <= reach);
        if (result == IntentRunner.Result.EXHAUSTED || result == IntentRunner.Result.LOST) blocked();
    }

    private void blocked() {
        if (homeward == null) turn("blocked");
        // Kin fill the mouth of her den and she cannot get back out to where she set out: she is home where she stands.
        else if (body.family().atHome()) arrive();
        else finish("home_blocked");
    }

    @Override public Step advance() {
        stepBody();
        return active() && free() ? Step.RUNNING : Step.DONE;
    }
    private void stepBody() {
        if (!active()) return;
        if (opening != null) {
            rememberCompanions();
            if (opening == Opening.APPROACH) {
                if (body.hasReaction() && body.reactionEntry().startsWith("joy.explore_rally")) return;
                approachTick();
                return;
            }
            if (addressee != null && level().getEntity(addressee) instanceof YukkuriEntity peer && peer.isAlive() && Senses.sees(body, peer))
                anchor = peer.position();
            // Do not fight a passing step-aside turn while standing for the opening beats.
            if (!(body.getNavigation() instanceof YukkuriGroundNavigation nav && nav.yielding()))
                Motor.face(body, SurfaceApproach.yaw(body.position(), anchor != null ? anchor : Vec3.atBottomCenterOf(waypoint)));
            if (body.hasReaction() || opening == Opening.CALL && body.hasDelayedLine()) {
                openingWaitUntil = 0;
                return; // the call has to be out before anyone answers it
            }
            if (openingWaitUntil > 0) {
                if (now() < openingWaitUntil) return;
                openingWaitUntil = 0;
            }
            if (opening == Opening.LOOK && traits().curious() >= Temperament.TOP16) {
                opening = Opening.HOP;
                if (!Performances.play(body, "joy.explore_spark", Facts.of("").band("high"), () -> active() && opening == Opening.HOP)
                        && Performances.canDefer(body, "joy.explore_spark"))
                    openingWaitUntil = now() + OPENING_DEFER_LIMIT;
            } else if ((opening == Opening.LOOK || opening == Opening.HOP) && traits().is(Gate.BOLDISH)) {
                opening = Opening.PROUD;
                if (!Performances.play(body, "joy.explore_rally", Facts.of("").band(proudBand()), () -> active() && opening == Opening.PROUD)
                        && Performances.canDefer(body, "joy.explore_rally"))
                    openingWaitUntil = now() + OPENING_DEFER_LIMIT;
            } else if (opening != Opening.CALL) {
                if (!startApproach()) rally();
            } else {
                // Wait for a deferred rally beat to fire recruit() before judging who answered.
                if (rallyAt < 0) return;
                // The hearers answer from their own goals: she waits while one who would answer has not yet started (the call's own
                // window bounds that), then her company is whoever set out with her.
                var near = level().getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(JOIN_REACH), c -> c != body && c.isAlive());
                if (near.stream().anyMatch(c -> !c.expedition().active() && c.expedition().heardCall() != null)) return;
                sightings.clear();
                for (var c : near) if (c.expedition().active() && companions().together(c)) sightings.put(c.getUUID(), new Recall(c.position(), now()));
                if (sightings.isEmpty() && !traits().is(Gate.BOLDISH)) {
                    finish("no_company");
                    return;
                }
                opening = null;
                openingWaitUntil = 0;
                goesOn(ExpeditionRecruit.heed(traits()));
                // The call clip has finished. Its longer face hold must not reject the shorter departure.
                if (body.reactionEntry().startsWith("joy.explore_rally")) body.cancelReaction();
                Performances.play(body, "joy.explore_depart", answer().whenSpoken(this::noteDeparture));
                GameplayLog.event(body, "explore", "depart destination={}", waypoint);
            }
            return;
        }
        if (departing()) {
            SurfaceApproach.halt(body);
            if (!leading()) Motor.face(body, SurfaceApproach.yaw(body.position(), anchor));
            return;
        }
        if (arrived) {
            SurfaceApproach.stopWalking(body);
            if (openingWaitUntil > 0 && !body.hasReaction() && now() < openingWaitUntil) return;
            openingWaitUntil = 0;
            if (!body.hasReaction() || !body.reactionEntry().startsWith("joy.explore_return")) {
                arrived = false;
                finish("home");
            }
            return;
        }
        // Alone now: she stands a moment, and the family's own separation check takes up the cry.
        if (separated() && now() - turnedAt <= LOOK_TICKS
                || body.hasReaction() && (body.reactionEntry().startsWith("joy.treasure_found")
                || body.reactionEntry().startsWith("fear.explore_regroup") || body.reactionEntry().startsWith("fear.explore_lost")
                || body.reactionEntry().startsWith("sad.explore_member_dead"))) {
            // Drop the running leg while pausing for the reaction clip so its 40-tick NO_PROGRESS clock cannot exhaust mid-cry.
            route.stop();
            SurfaceApproach.stopWalking(body);
            return;
        }
        if (mourning()) {
            SurfaceApproach.stopWalking(body);
            Performances.play(body, "sad.explore_member_dead", Facts.of("").relation("friend_dead".equals(homeward) ? "friend" : ""));
            turn("loss");
        } else if ("alarm".equals(homeward)) {
            SurfaceApproach.stopWalking(body);
            if (body.mind().feeling().untilEased() > 0 || body.status().reactions().threat().aware()) return;
            Performances.play(body, "fear.explore_regroup", Facts.of("wait_family")
                    .band(traits().is(Gate.TIMID) ? "scared" : ""));
            turn("shaken");
        } else if (leading() && (homeward == null || "waypoint".equals(homeward)) && mindsParty()) {
            return;
        } else if (homeward != null) {
            if (body.blockPosition().distSqr(origin) <= 9) arrive();
            else walk(origin, 9);
        } else if (!leading()) {
            if (!seesCaptainHome()) follow();
        }
        else if (body.blockPosition().distSqr(waypoint) <= 4) turn("waypoint");
        else walk(waypoint, 4);
    }

    private void arrive() {
        SurfaceApproach.stopWalking(body);
        if (leading()) homeAt = now();
        boolean playing = false;
        boolean deferred = false;
        if (("waypoint".equals(homeward) || "treasure".equals(homeward) || "dispersed".equals(homeward)) && !body.grieving()) {
            // The treasure's return was published when it was stored; any other return is published here, kin welcome her themselves.
            boolean treasure = "treasure".equals(homeward);
            if (!treasure) returned(false);
            if (leading()) {
                arrived = true;
                playing = Performances.play(body, "joy.explore_return",
                        Facts.of(treasure ? "" : "explore_return").band(proudBand()).whenSpoken(spoken -> { if (!treasure) returnedSpoken = spoken; }),
                        () -> arrived && active());
                deferred = !playing && Performances.canDefer(body, "joy.explore_return");
            }
        }
        body.dailyLife().entertained(20);
        if (playing && body.hasReaction() && body.reactionEntry().startsWith("joy.explore_return") || deferred) {
            // Hold the body still until the return pose finishes so stay_home/waddle do not overwrite it.
            arrived = true;
            openingWaitUntil = deferred ? now() + OPENING_DEFER_LIMIT : 0;
            return;
        }
        finish("home");
    }
}
