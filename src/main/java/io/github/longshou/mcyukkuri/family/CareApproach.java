package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.life.LargeNestBlock;
import io.github.longshou.mcyukkuri.life.Participation;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.ToiletContact;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.motor.SideContact;
import io.github.longshou.mcyukkuri.motor.action.Face;
import io.github.longshou.mcyukkuri.motor.geom.SideProfile;
import io.github.longshou.mcyukkuri.motor.surface.Floor;
import io.github.longshou.mcyukkuri.motor.surface.SurfaceHost;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import java.util.Comparator;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;

/** One transient agreement between two living actors, including reachable standing places. */
public final class CareApproach {
    public enum Kind { FEED, REAR, RUB_SIDE }
    public enum Result { APPROACHING, CONTACT, FAILED }
    private record Places(Vec3 child, Vec3 parent, Float rubYaw) {
        Places(Vec3 child, Vec3 parent) { this(child, parent, null); }
    }
    private record Refusal(long until, Places failedAt) {}
    private record OtherRider(UUID id, Vec3 local, float yaw, float width, float height) {}
    private record MeetCache(UUID hostId, Kind kind, Vec3 hostPos, Vec3 parentLocal, Vec3 childLocal,
                             float parentLocalYaw, float childLocalYaw,
                             float parentWidth, float parentHeight, float childWidth, float childHeight,
                             List<OtherRider> others, boolean ok) {}
    private static final int RETRY_MEMORY = 16;
    /** How long both wait at the meeting for the contact itself (ticks). */
    private static final long CONTACT_WAIT_TICKS = 70;
    /** A changed approach must start appreciably elsewhere, past arrival error and ordinary collision jitter. */
    private static final double NEW_START_SQR = .25 * .25;
    private final YukkuriEntity owner;
    private final Map<UUID, Refusal> blocked = new LinkedHashMap<>();
    private final Map<UUID, MeetCache> meetCache = new LinkedHashMap<>();
    private final List<Vec3> rejected = new ArrayList<>();
    private CareApproach incoming;
    private YukkuriEntity child;
    private Kind kind;
    private final ContactInterval contact = new ContactInterval();
    private final GoTo.Travel walk = new GoTo.Travel();
    private final GoTo.Travel receiverWalk = new GoTo.Travel();

    public int contactTicks() { return contact.ticks(); }
    /** What the two do while they touch, and since when: both bodies play it on this one clock. Null outside a contact. */
    private CareAct.Work work;
    private CareAct act;
    private long actSince;
    private int actTicks() { return (int) (owner.level().getGameTime() - actSince); }
    /** Whether an act is on, as the one that does it. */
    public boolean acting() { return act != null; }
    /** What the act is for has been done (the licked young may let go, the food is through). */
    public boolean actDone() { return act != null && actTicks() >= act.done(); }
    /** The licked young has had the time it needs to let go. */
    boolean released() { return act != null && actTicks() >= act.done() + ToiletContact.RELEASE_TICKS; }
    /** The relieved young hops now. */
    boolean reliefHop() {
        if (act == null) return false;
        var turn = act.receiver(actTicks());
        return released() && turn != null && actTicks() - turn.from() == ClipMarkers.of(turn.clip()).ticks("hop", -1);
    }
    /** The act has been played to its end, or was broken off. */
    public boolean actOver() { return act == null || actTicks() + 1 >= act.length(); }
    /** The next thing done to the same young begins anew at the next touching tick. */
    void nextAct() { act = null; }
    private static boolean isFeedOrRub(Kind k) { return k == Kind.FEED || k == Kind.RUB_SIDE; }
    private static boolean childOnRight(YukkuriEntity parent, YukkuriEntity target) {
        Vec3 pFwd = Vec3.directionFromRotation(0, parent.yBodyRot).multiply(1, 0, 1);
        if (pFwd.lengthSqr() < 1e-6) return false;
        pFwd = pFwd.normalize();
        Vec3 left = new Vec3(pFwd.z, 0, -pFwd.x);
        return target.position().subtract(parent.position()).multiply(1, 0, 1).dot(left) < 0;
    }
    /** The clip this body plays in the act it is in, as the one that does it or as the one it is done to, and the tick it began; null outside one. */
    public record Shown(String clip, long since) {}
    public Shown shown() {
        if (act != null) return new Shown(act.giver(owner, act == CareAct.RUB_SIDE && child != null && childOnRight(owner, child)), actSince);
        if (incoming == null || incoming.act == null) return null;
        boolean mirrored = incoming.act == CareAct.RUB_SIDE && childOnRight(incoming.owner, owner);
        var turn = incoming.act.receiver(incoming.actTicks(), mirrored);
        return turn == null ? null : new Shown(turn.clip(), incoming.actSince + turn.from());
    }
    int feedingTarget() { return kind == Kind.FEED ? child.getId() : -1; }
    private Places places;
    private List<Vec3> floorRoute;
    private int retries, bodyContacts;
    private long lease, started, contactDeadline;

    public CareApproach(YukkuriEntity owner) { this.owner = owner; }
    /** Observe the existing incoming agreement without validating or cancelling it. */
    public UUID observedParent() { return incoming == null ? null : incoming.owner.getUUID(); }
    /** The receiver shares the caregiver's already accumulated contact; no eligibility probe. */
    public int observedContactProgress() { return incoming == null ? 0 : incoming.owner.childhood().careProgress(); }
    public boolean mayTry(YukkuriEntity target) {
        return mayTry(target, Kind.REAR);
    }
    public boolean mayTry(YukkuriEntity target, Kind requested) {
        var refusal = blocked.get(target.getUUID());
        if (refusal == null) return true;
        if (owner.level().getGameTime() < refusal.until()) return false;
        var at = refusal.failedAt();
        return at == null || !isFeedOrRub(requested) || owner.isPassenger() || target.isPassenger()
                || at.parent().distanceToSqr(owner.position()) >= NEW_START_SQR
                || at.child().distanceToSqr(target.position()) >= NEW_START_SQR;
    }

    /** Read-only check: whether a care meeting with {@code target} for {@code requested} is currently possible (same host route on boats). */
    public boolean canMeet(YukkuriEntity target, CareAct.Work requested) {
        if (target == null || target.level() != owner.level()) return false;
        Kind req = requested.kindFor(target);
        boolean mayTry = mayTry(target, req);
        boolean safe = !target.careApproach().waiting() && !Participation.beingTended(target, owner)
                && unsafeReason(owner) == null && unsafeReason(target) == null;
        boolean dry = dry(target);
        boolean sameHost = owner.getVehicle() instanceof SurfaceHost && sameFloor(owner, target);
        boolean hasRoute = false;
        if (mayTry && safe && dry && sameHost && Floor.standing(owner) && Floor.standing(target)) {
            var host = (SurfaceHost) owner.getVehicle();
            var hostId = host.entity().getUUID();
            var hostPos = host.entity().position();
            var parentLocal = host.riders().local(owner.getUUID());
            var childLocal = host.riders().local(target.getUUID());
            float parentLocalYaw = host.riders().yaw(owner.getUUID());
            float childLocalYaw = host.riders().yaw(target.getUUID());
            double tol = 0.05 / host.frame().unit();
            double tolSqr = tol * tol;
            var others = otherRiders(host, owner, target);
            var cached = meetCache.get(target.getUUID());
            if (cached != null && io.github.longshou.mcyukkuri.aquatic.WatersKeys.meetCacheValid(
                    cached.hostId(), hostId, cached.kind().name(), req.name(),
                    sameOthers(cached.others(), others, tolSqr),
                    cached.hostPos().distanceToSqr(hostPos),
                    cached.parentLocal().distanceToSqr(parentLocal),
                    cached.childLocal().distanceToSqr(childLocal), tolSqr,
                    Mth.wrapDegrees(parentLocalYaw - cached.parentLocalYaw()),
                    Mth.wrapDegrees(childLocalYaw - cached.childLocalYaw()),
                    Math.max(Math.abs(owner.getBbWidth() - cached.parentWidth()), Math.abs(owner.getBbHeight() - cached.parentHeight())),
                    Math.max(Math.abs(target.getBbWidth() - cached.childWidth()), Math.abs(target.getBbHeight() - cached.childHeight())),
                    cached.ok())) {
                hasRoute = cached.ok();
            } else {
                hasRoute = !floorRoute(host, owner, target, req).isEmpty();
                meetCache.put(target.getUUID(), new MeetCache(hostId, req, hostPos, parentLocal, childLocal,
                        parentLocalYaw, childLocalYaw, owner.getBbWidth(), owner.getBbHeight(),
                        target.getBbWidth(), target.getBbHeight(), others, hasRoute));
                if (meetCache.size() > 8) meetCache.remove(meetCache.keySet().iterator().next());
            }
        }
        return io.github.longshou.mcyukkuri.aquatic.WatersKeys.comfortAllowed(mayTry, safe, dry, sameHost, hasRoute);
    }

    private static List<OtherRider> otherRiders(SurfaceHost host, YukkuriEntity parent, YukkuriEntity receiver) {
        var out = new ArrayList<OtherRider>();
        for (var p : host.entity().getPassengers()) {
            if (!(p instanceof YukkuriEntity y) || y == parent || y == receiver) continue;
            var id = y.getUUID();
            out.add(new OtherRider(id, host.riders().local(id), host.riders().yaw(id), y.getBbWidth(), y.getBbHeight()));
        }
        out.sort(Comparator.comparing(OtherRider::id));
        return out;
    }

    private static boolean sameOthers(List<OtherRider> cached, List<OtherRider> live, double tolSqr) {
        if (cached.size() != live.size()) return false;
        for (int i = 0; i < cached.size(); i++) {
            var a = cached.get(i);
            var b = live.get(i);
            if (!a.id().equals(b.id())
                    || a.local().distanceToSqr(b.local()) >= tolSqr
                    || Math.abs(Mth.wrapDegrees(a.yaw() - b.yaw())) >= 5f
                    || Math.abs(a.width() - b.width()) >= 0.02f
                    || Math.abs(a.height() - b.height()) >= 0.02f) return false;
        }
        return true;
    }

    private static List<Vec3> floorRoute(SurfaceHost host, YukkuriEntity parent, YukkuriEntity receiver, Kind kind) {
        if (kind == Kind.RUB_SIDE) {
            // Stay inside sideRubContact's +.18 outer tolerance so a rocking boat doesn't push the rider back out; try left then right.
            double min = FamilyFeedingContact.minimumMouthDistance(parent, receiver);
            double outerL = Math.max(FamilyFeedingContact.mouthDistance(parent, receiver), sideAcross(parent, receiver, false)) + .12;
            var route = Floor.approachSide(host, receiver, parent.position(), parent.yBodyRot, -90, min, outerL, 45);
            if (!route.isEmpty()) return route;
            double outerR = Math.max(FamilyFeedingContact.mouthDistance(parent, receiver), sideAcross(parent, receiver, true)) + .12;
            return Floor.approachSide(host, receiver, parent.position(), parent.yBodyRot, 90, min, outerR, 45);
        }
        double limit = CONE_MARGIN * Math.toDegrees(Math.acos(kind == Kind.REAR ? .97 : FamilyFeedingContact.MIN_FACING_DOT));
        return Floor.approach(host, receiver, parent.position(), parent.yBodyRot,
                FamilyFeedingContact.minimumMouthDistance(parent, receiver),
                FamilyFeedingContact.mouthDistance(parent, receiver), limit, kind == Kind.FEED ? 180 : 0);
    }
    /** Dry enough for a parent to come in contact with. */
    public static boolean dry(YukkuriEntity child){return child.life().wetness()<=40;}
    public static boolean sameFloor(YukkuriEntity parent,YukkuriEntity child) {
        return Participation.sameHost(parent, child);
    }
    /** Whether a child is physically ready to be fed right now (aligned with {@link #invalidReason()} for {@link Kind#FEED}). */
    public static boolean childFeedable(YukkuriEntity child, boolean allowCarried) {
        String unsafe = unsafeReason(child);
        if (unsafe != null && !(allowCarried && "passenger".equals(unsafe))) return false;
        return !child.body().dying() && dry(child)
                && (child.life().energy() >= 25 || !child.childhood().firstMealDone());
    }
    /** A caregiver on a shared floor keeps its place; the young approaches within its reach. */
    public static boolean seatedWith(YukkuriEntity parent,YukkuriEntity child) {
        return parent.getVehicle() instanceof SurfaceHost && sameFloor(parent,child) && parent.family().caresFor(child);
    }
    private static String unsafeReason(YukkuriEntity actor) {
        var s = Participation.snapshot(actor);
        return !s.alive()||s.removed()?"not_alive":s.inert()?"no_ai":s.passenger()&&!s.aboard()?"passenger":s.panicking()?"panic"
                :s.onFire()?"fire":s.inWater()?"water":s.commandPlaying()?"command":s.operating()?"operation"
                :!s.awake()?"sleeping":s.sedated()?"sedated":s.nonYukkuri()?"non_yukkuri":s.dying()?"dying":s.laboring()?"laboring":null;
    }
    private boolean valid() { return invalidReason()==null; }
    /** Preserve the original predicate order; callers log only when the agreement is actually stopped. */
    private String invalidReason() {
        if(child==null)return "child_missing";
        if(child.level()!=owner.level())return "different_level";
        String reason=unsafeReason(owner);
        if(reason!=null)return "parent_"+reason;
        reason=unsafeReason(child);
        if(reason!=null)return "child_"+reason;
        if(!owner.family().caresFor(child))return "care_relationship_lost";
        if(isFeedOrRub(kind)?!Participation.careContinuationReserve(Participation.snapshot(owner)):owner.life().hasUrgentNeed())
            return "parent_urgent_need";
        // A newborn is never too tired for its first meal or assisted first toilet: it is tended rather than put off.
        if(!(child.life().energy()>=25)&&(!isFeedOrRub(kind)||child.childhood().firstMealDone())
                &&!(kind==Kind.REAR&&child.childhood().needsAssistedFirstToilet()))return "child_low_energy";
        if(!dry(child))return "child_wet";
        return isFeedOrRub(kind)||!child.life().hasUrgentNeed()||child.childhood().needsAssistedFirstToilet()&&child.life().nutrition()>=30
                ?null:"child_urgent_need";
    }
    /** Another caregiver's agreement holds this receiver right now: a second one picks a different child instead. */
    public boolean heldByOther(YukkuriEntity caregiver) { return waiting()&&incoming.owner!=caregiver; }
    /** Read-only counterpart to {@link #waiting()}: never cancels an expired agreement (safe inside navigation/steer queries). */
    public boolean hasIncoming() {
        return incoming != null && incoming.lease >= owner.level().getGameTime() && incoming.invalidReason() == null;
    }
    public boolean waiting() {
        if (incoming==null) return false;
        String reason=incoming.invalidReason();
        if(reason==null&&incoming.lease<owner.level().getGameTime())reason="lease_expired";
        if(reason!=null){incoming.cancel(reason);return false;}
        return true;
    }
    public String activity() { return waiting() ? incoming.kind==Kind.REAR ? rearResponse() : Behaviors.CARE_WAIT : Behaviors.IDLE; }
    private String rearResponse() {
        // A swaddled child answers the leaf-swaddle care phase of this parent (open, assisted toilet, clean, rewrap).
        if (incoming.owner.leafSwaddle().caringFor(owner)) return incoming.owner.leafSwaddle().receiverActivity(owner);
        if (!incoming.acting()) return Behaviors.FIRST_TOILET_WAIT;
        return incoming.released() ? Behaviors.CARE_WAIT : incoming.actDone() ? Behaviors.GROUND_TOILET : Behaviors.FIRST_TOILET_STIMULATED;
    }
    /** The share of the contact cone's half angle a floor meeting point is chosen within. */
    private static final double CONE_MARGIN=.8;
    public void cancelIncoming() { receiverWalk.stop(); if (incoming!=null) incoming.cancel("receiver_cancelled"); }
    public boolean cooperatingWith(YukkuriEntity other){
        return child==other&&valid()&&lease>=owner.level().getGameTime() || waiting()&&incoming.owner==other;
    }
    public CompoundTag debug(){
        var tag=new CompoundTag();tag.putBoolean("Waiting",waiting());tag.putInt("Retries",retries);tag.putInt("BodyContacts",bodyContacts);
        if(child!=null)tag.putUUID("Child",child.getUUID());if(kind!=null)tag.putString("Kind",kind.name());
        if(places!=null){tag.putString("ParentStand",places.parent().toString());tag.putString("ChildStand",places.child().toString());}
        return tag;
    }

    /** The receiver owns its MOVE/LOOK goal too; normal wandering cannot fight a live handoff. */
    public void tickReceiver() {
        if (!waiting()) { receiverWalk.stop(); return; }
        var session = incoming;
        if(owner.getVehicle() instanceof SurfaceHost host&&sameFloor(owner,session.owner)) {
            if(!Floor.standing(owner)||!Floor.standing(session.owner))return;
            if(session.touching())return;
            if(session.floorRoute==null) {
                List<Vec3> route = floorRoute(host, session.owner, owner, session.kind);
                if(route.isEmpty()) {session.fail("no_reachable_meeting");return;}
                session.floorRoute=route;
                GameplayLog.event(owner,"care","floor approach parent={} kind={} target={} waypoints={}",
                        session.owner.getUUID(),session.kind,route.getLast(),route.size());
            }
            if(session.floorRoute.isEmpty()) {
                float facing = session.kind == Kind.RUB_SIDE ? session.owner.yBodyRot
                        : SurfaceApproach.yaw(owner.position(),session.owner.position())+(session.kind==Kind.REAR?180:0);
                if(faceOn(host,owner,facing)&&!session.touching()) {
                    if(session.kind==Kind.REAR)GameplayLog.limited(owner,"care","contact_lost."+session.owner.getUUID(),200,
                            "contact lost parent={} child={} why={}", () -> new Object[]{session.owner.getUUID(),owner.getUUID(),FamilyFeedingContact.rearRefusal(session.owner,owner)});
                    else if(session.kind==Kind.FEED)GameplayLog.limited(owner,"care","contact_lost."+session.owner.getUUID(),200,
                            "contact lost parent={} child={} why={}", () -> new Object[]{session.owner.getUUID(),owner.getUUID(),FamilyFeedingContact.mouthsApart(session.owner,owner)});
                    else GameplayLog.limited(owner,"care","contact_lost."+session.owner.getUUID(),200,
                            "contact lost parent={} child={} why={}", () -> new Object[]{session.owner.getUUID(),owner.getUUID(),sideRubRefusal(session.owner,owner)});
                    session.fail("contact_not_reached");
                }
            }
            else if(!Floor.follow(host,owner,session.floorRoute))session.fail("no_reachable_meeting");
            return;
        }
        if (session.places==null || owner.life().mealTicks()>0) { receiverWalk.stop(); SurfaceApproach.halt(owner); }
        else {
            var res = session.walkToMeeting(owner, session.places.child(), session.owner, .65, receiverWalk, "care_receive");
            if (res == WalkState.ARRIVED) {
                float yaw = session.kind == Kind.RUB_SIDE
                        ? (session.places.rubYaw() != null ? session.places.rubYaw() : session.owner.yBodyRot)
                        : SurfaceApproach.yaw(owner.position(), session.owner.position()) + (session.kind == Kind.REAR ? 180 : 0);
                SurfaceApproach.face(owner, yaw);
            } else if (res == WalkState.FAILED) {
                receiverWalk.stop();
                session.replan("stalled");
                if (++session.retries >= 3) session.fail("stalled_retry_limit");
            }
        }
    }

    /** Goes to the young, and from the tick they touch does this to it, one act after the other as long as they do. */
    public Result tick(YukkuriEntity target, CareAct.Work requested) {
        var result = approach(target, requested.kindFor(target));
        long now = owner.level().getGameTime();
        contact.observe(now, result == Result.CONTACT);
        if (result != Result.CONTACT || work != requested) act = null;
        work = requested;
        if (result == Result.CONTACT && (act == null || actTicks() >= act.length())) {
            act = CareAct.choose(owner, child, work);
            actSince = now;
            GameplayLog.limited(owner, "care", "act." + act, 200, "care act {} clip={} child={}", act, act.giver(owner), child.getUUID());
        }
        return result;
    }

    private Result approach(YukkuriEntity target, Kind requested) {
        if (child!=target || kind!=requested) {
            cancel("agreement_changed");
            String reason=!mayTry(target,requested)?"retry_unavailable":target.careApproach().waiting()?"receiver_already_waiting":Participation.beingTended(target,owner)?"receiver_being_tended":null;
            if(reason!=null){
                GameplayLog.limited(owner,"care","refused."+reason,200,
                        "agreement refused child={} kind={} reason={}",target.getUUID(),requested,reason);
                return Result.FAILED;
            }
            blocked.remove(target.getUUID());
            child=target; kind=requested; child.careApproach().incoming=this;
            started=owner.level().getGameTime();
            GameplayLog.limited(owner,"care","reserved",200,
                    "agreement reserved child={} kind={}",child.getUUID(),kind);
        }
        lease=owner.level().getGameTime()+10;
        String reason=invalidReason();
        if(reason!=null)return fail(reason);
        if(owner.getVehicle() instanceof SurfaceHost host&&sameFloor(owner,child))return aboard(host);
        if (kind==Kind.FEED && FamilyFeedingContact.atCanopyRim(owner,child)
                && owner.level().getGameTime()-started>=CanopyMeeting.APPROACH_TICKS) return fail("rim_meeting_timeout");
        boolean touching=touching();
        boolean supportedContact=touching && owner.onGround() && child.onGround()
                && SurfaceApproach.supported(owner, owner.position()) && SurfaceApproach.supported(child, child.position());
        // A real meeting reached on the way is better than pushing past the receiver to an
        // obsolete far-side stand. Both participants consume this same Places agreement;
        // the receiver's next tick therefore holds the new position too. Keep the original
        // line-of-sight, mouth separation and facing checks, plus full actual floor support.
        if (isFeedOrRub(kind) && supportedContact) {
            places=new Places(child.position(), owner.position(), kind == Kind.RUB_SIDE ? owner.yBodyRot : null);
            walk.stop();
            SurfaceApproach.halt(owner); SurfaceApproach.halt(child);
            bodyContacts=0; contactDeadline=0;
        }
        if (places!=null && (!SurfaceApproach.supported(owner, places.parent()) || !SurfaceApproach.supported(child, places.child()))) replan("support_lost");
        if (places==null && (places=choosePlaces())==null) return fail("no_reachable_meeting");
        // Vanilla paths do not route around this cooperating receiver. At a ledge they can
        // approach a valid far-side stand through the child, whose real collision then pushes
        // both bodies back and forth. That motion is not route progress. Reject this meeting
        // after repeated body contacts, while retaining normal collision and the real serving.
        boolean meetingReached=SurfaceApproach.arrived(owner, places.parent()) && SurfaceApproach.arrived(child, places.child());
        // Conservative body boxes may overlap during legitimate service. Never let the
        // approach watchdog interrupt its uninterrupted mouth/rear-contact interval.
        if (meetingReached || supportedContact) bodyContacts=0;
        else if (owner.getBoundingBox().intersects(child.getBoundingBox()) && ++bodyContacts >= 12) {
            replan("body_contacts"); if (++retries>=3) return fail("body_contact_retry_limit"); return Result.APPROACHING;
        }
        // A frightened/pushed child invalidates the meeting rather than becoming an endlessly moving target.
        if (child.position().distanceToSqr(places.child())>16) return fail("child_left_meeting");
        boolean ready = SurfaceApproach.arrived(child, places.child());
        if (!ready) { walk.stop(); SurfaceApproach.halt(owner); return Result.APPROACHING; }
        var walking = walkToMeeting(owner, places.parent(), child, .9, walk, "care_approach");
        if (walking == WalkState.FAILED) {
            if (isFeedOrRub(kind)) {
                replan("route_blocked");
                if (++retries >= 3) return fail("route_retry_limit");
            } else {
                replan("stalled");
                if (++retries >= 3) return fail("stalled_retry_limit");
            }
            return Result.APPROACHING;
        }
        if (walking != WalkState.ARRIVED) { contactDeadline = 0; return Result.APPROACHING; }
        float towardChild = SurfaceApproach.yaw(owner.position(), child.position());
        if (kind == Kind.RUB_SIDE) {
            float yaw = places.rubYaw() != null ? places.rubYaw() : owner.yBodyRot;
            SurfaceApproach.face(owner, yaw);
            SurfaceApproach.face(child, yaw);
        } else {
            SurfaceApproach.face(owner, towardChild);
            SurfaceApproach.face(child, kind==Kind.FEED ? towardChild+180 : towardChild);
        }
        boolean contact = touching();
        if (contact) { contactDeadline = 0; return Result.CONTACT; }
        long now = owner.level().getGameTime();
        if (contactDeadline == 0) contactDeadline = now + CONTACT_WAIT_TICKS;
        else if (now >= contactDeadline) { replan("contact_not_reached"); if (++retries>=3) return fail("contact_retry_limit"); }
        return Result.APPROACHING;
    }

    private enum WalkState { MOVING, ARRIVED, FAILED }

    private boolean touching() {
        return switch (kind) {
            case FEED -> FamilyFeedingContact.mouthsMeet(owner, child);
            case REAR -> ChildhoodLife.toiletContact(owner, child);
            case RUB_SIDE -> sideRubContact(owner, child);
        };
    }

    private static double sideAcross(YukkuriEntity parent, YukkuriEntity child, boolean right) {
        double lift = child.getY() - parent.getY();
        var pBody = new SideProfile.Body(parent.subspecies().assetId(), parent.growthScale() * parent.getScale() / 16.0, parent.livePregnancyProgress());
        var cBody = new SideProfile.Body(child.subspecies().assetId(), child.growthScale() * child.getScale() / 16.0, child.livePregnancyProgress());
        var contact = SideProfile.nuzzle(right ? cBody : pBody, right ? pBody : cBody, right ? -lift : lift);
        return contact != null ? contact.across() : FamilyFeedingContact.mouthDistance(parent, child);
    }

    /** Side-by-side cheek contact for a half-grown or older young on either side of the parent, both facing the same way. */
    private static boolean sideRubContact(YukkuriEntity parent, YukkuriEntity child) {
        return sideRubRefusal(parent, child) == null;
    }

    private static String sideRubRefusal(YukkuriEntity parent, YukkuriEntity child) {
        if (parent == child || !parent.isAlive() || !child.isAlive() || parent.level() != child.level()) return "not_a_pair";
        if (!parent.hasSightTo(child) || !child.hasSightTo(parent)) return "no_sight";
        double dy = Math.abs(child.getY() - parent.getY());
        if (dy > FamilyFeedingContact.MAX_MOUTH_HEIGHT_DELTA) return "height=" + dy;
        Vec3 delta = child.position().subtract(parent.position()).multiply(1, 0, 1);
        double dist = delta.length();
        Vec3 pFwd = Vec3.directionFromRotation(0, parent.yBodyRot).multiply(1, 0, 1).normalize();
        Vec3 cFwd = Vec3.directionFromRotation(0, child.yBodyRot).multiply(1, 0, 1).normalize();
        double dot = pFwd.dot(cFwd);
        if (dot < .85) return "heading_dot=" + dot;
        Vec3 left = new Vec3(pFwd.z, 0, -pFwd.x);
        double side = delta.dot(left);
        if (dist < 1e-4 || Math.abs(side) <= dist * .5) return "not_beside";
        boolean right = side < 0;
        double across = sideAcross(parent, child, right);
        boolean aboard = child.getVehicle() instanceof SurfaceHost;
        double minDist = aboard ? FamilyFeedingContact.minimumMouthDistance(parent, child) : Math.max(.02, across - .12);
        double maxDist = Math.max(FamilyFeedingContact.mouthDistance(parent, child), across) + .18;
        if (dist < minDist || dist > maxDist) return "distance=" + dist + " range=" + minDist + ".." + maxDist;
        return null;
    }

    private WalkState walkToMeeting(YukkuriEntity walker, Vec3 stand, YukkuriEntity peer, double speed,
                                    GoTo.Travel travel, String id) {
        if (kind==Kind.FEED && FamilyFeedingContact.atCanopyRim(owner,child) && !SurfaceApproach.at(walker,stand)
                && !SurfaceApproach.crossesBody(walker,walker.position(),stand,peer.getBoundingBox())
                && SurfaceApproach.tryStraightStep(walker,stand,speed)) {
            travel.stop();
            return WalkState.MOVING;
        }
        var result = travel.tick(id, walker, stand, speed, () -> SurfaceApproach.arrived(walker, stand), peer);
        return switch (result) {
            case DONE -> WalkState.ARRIVED;
            case EXHAUSTED, LOST -> WalkState.FAILED;
            default -> WalkState.MOVING;
        };
    }

    /** Contact from the caregiver's existing place; only the receiver's goal moves or turns the young. */
    private Result aboard(SurfaceHost host) {
        if(!Floor.standing(owner)||!Floor.standing(child))return Result.APPROACHING;
        if(!touching())return Result.APPROACHING;
        GameplayLog.limited(owner,"care","aboard_contact."+kind,200,
                "aboard contact child={} kind={} parentLocal={} childLocal={} parentYaw={} childYaw={} parentLocalYaw={}", () -> new Object[]{
                    child.getUUID(),kind,host.riders().local(owner.getUUID()),host.riders().local(child.getUUID()),owner.yBodyRot,child.yBodyRot,
                    host.riders().yaw(owner.getUUID())});
        return Result.CONTACT;
    }
    private static boolean faceOn(SurfaceHost host,YukkuriEntity body,float yaw) {
        float left=Mth.wrapDegrees(yaw-body.yBodyRot),rate=(float)BodyAbility.of(body).turnRate();
        Floor.turnInPlace(host,body,Math.clamp(left,-rate,rate));
        return Math.abs(Mth.wrapDegrees(yaw-body.yBodyRot))<=Face.FACE_ARRIVED;
    }

    public void hold() {
        lease=owner.level().getGameTime()+10;
        String reason=invalidReason();
        if(reason!=null){cancel(reason);return;}
        SurfaceApproach.halt(owner); SurfaceApproach.halt(child);
    }
    private void replan(String reason) {
        logBoundary("replan",reason);
        if (places!=null) rejected.add(places.parent());
        places=null; bodyContacts=0; contactDeadline=0;
        walk.stop();
        SurfaceApproach.halt(owner);
    }
    private Result fail(String reason) {
        if (child != null) {
            boolean groundMeetingFailed = isFeedOrRub(kind) && !owner.isPassenger() && !child.isPassenger()
                    && (reason.equals("no_reachable_meeting") || reason.equals("rim_meeting_timeout") || reason.endsWith("_retry_limit"));
            blocked.remove(child.getUUID());
            blocked.put(child.getUUID(), new Refusal(owner.level().getGameTime()+160,
                    groundMeetingFailed ? new Places(child.position(), owner.position()) : null));
            if (blocked.size() > RETRY_MEMORY) blocked.remove(blocked.keySet().iterator().next());
        }
        cancel(reason); return Result.FAILED;
    }
    public void cancel() { cancel("external_or_owner_finished"); }
    private void cancel(String reason) {
        if(child!=null)logBoundary("stopped",reason);
        if (child!=null && child.careApproach().incoming==this) child.careApproach().incoming=null;
        if (child!=null) SurfaceApproach.halt(owner);
        contact.clear();
        walk.stop();
        child=null; kind=null; act=null; places=null; floorRoute=null; rejected.clear(); retries=bodyContacts=0; contactDeadline=0;
        blocked.values().removeIf(refusal -> refusal.failedAt() == null && refusal.until() <= owner.level().getGameTime());
    }
    private void logBoundary(String boundary,String reason){
        GameplayLog.limited(owner,"care",boundary+"."+reason,200,
                "approach {} child={} kind={} reason={} retries={} bodyContacts={} parentStand={} childStand={} childPosition={} childNutrition={} childEnergy={} parentPosition={} parentYaw={} childYaw={}", () -> new Object[]{
                    boundary,child==null?null:child.getUUID(),kind,reason,retries,bodyContacts,
                    places==null?null:places.parent(),places==null?null:places.child(),child==null?null:child.position(),
                    child==null?null:child.life().nutrition(),child==null?null:child.life().energy(),owner.position(),owner.getYHeadRot(),child==null?null:child.getYHeadRot()});
    }

    private Places choosePlaces() {
        if (kind == Kind.FEED && owner.getVariant().isPredator() && child.childhood().nestling()) {
            var pad = child.childhood().padUnderfoot();
            if (pad != null) {
                var padState = child.level().getBlockState(pad);
                var northWest = padState.getBlock() instanceof LargeNestBlock ? LargeNestBlock.northWest(padState, pad) : pad;
                var centre = LargeNestBlock.centreOf(northWest);
                double padTop = padState.getCollisionShape(child.level(), pad).max(Direction.Axis.Y);
                var sides = new ArrayList<Direction>(4);
                var ownerSide = Direction.getNearest(owner.getX() - centre.x, 0, owner.getZ() - centre.z);
                if (ownerSide.getAxis().isHorizontal()) sides.add(ownerSide);
                var entrance = owner.life().homeEntrance(pad);
                if (entrance != null) {
                    var entranceSide = Direction.getNearest(entrance.x - centre.x, 0, entrance.z - centre.z);
                    if (entranceSide.getAxis().isHorizontal() && !sides.contains(entranceSide)) sides.add(entranceSide);
                }
                for (var dir : Direction.Plane.HORIZONTAL) if (!sides.contains(dir)) sides.add(dir);
                for (var dir : sides) {
                    var outward = new Vec3(dir.getStepX(), 0, dir.getStepZ());
                    var side = new Vec3(-outward.z, 0, outward.x);
                    for (var meeting : CanopyMeeting.candidates(owner.getBbWidth(), SurfaceApproach.supportRadius(owner),
                            SurfaceApproach.supportRadius(child), FamilyFeedingContact.rimSpacing(owner, child),
                            SurfaceApproach.ARRIVAL, owner.position().subtract(centre).dot(side), child.position().subtract(centre).dot(side))) {
                        var row = centre.add(side.scale(meeting.side()));
                        var parentFeet = row.add(outward.scale(meeting.parent()));
                        var childFeet = row.add(outward.scale(meeting.child())).add(0, padTop, 0);
                        if (rejected.stream().anyMatch(at -> at.distanceTo(parentFeet) <= SurfaceApproach.ARRIVAL)
                                || !SurfaceApproach.supported(owner, parentFeet) || !SurfaceApproach.supported(child, childFeet)
                                || !parentFeet.equals(SurfaceApproach.stand(owner, parentFeet))
                                || !childFeet.equals(SurfaceApproach.stand(child, childFeet))
                                || !FamilyFeedingContact.standFits(owner, parentFeet, child, childFeet)) continue;
                        // The chick walks first while the adult holds the shelf. Then the adult closes the remaining gap.
                        var childBox = child.getBoundingBox().move(childFeet.subtract(child.position()));
                        if ((SurfaceApproach.at(child, childFeet) || Double.isFinite(SurfaceApproach.routeLength(child, childFeet, owner.getBoundingBox())))
                                && (SurfaceApproach.at(owner, parentFeet) || Double.isFinite(SurfaceApproach.routeLength(owner, parentFeet, childBox)))) {
                            GameplayLog.event(owner, "care", "rim meeting child={} parentStand={} childStand={}", child.getUUID(), parentFeet, childFeet);
                            return new Places(childFeet, parentFeet);
                        }
                    }
                }
            }
        }
        // Prefer the child's current safe position. Relocate by walking only when no parent can stand beside it.
        var current = around(child.position());
        if (current!=null) return current;
        List<Vec3> candidates = new ArrayList<>();
        for (var pos:BlockPos.betweenClosed(child.blockPosition().offset(-3,-1,-3),child.blockPosition().offset(3,1,3))) {
            var at=SurfaceApproach.floor(child,Vec3.atBottomCenterOf(pos));
            if(at==null)continue;
            if (at.distanceToSqr(child.position())>12 || !child.childhood().canJump() && at.y>child.getY()+.1) continue;
            if (SurfaceApproach.supported(child, at) && SurfaceApproach.canApproach(child,at)) candidates.add(at);
        }
        candidates.sort(Comparator.comparingDouble(at->at.distanceToSqr(child.position())));
        for (var at:candidates) { var plan=around(at); if (plan!=null) return plan; }
        return null;
    }
    private Places around(Vec3 childFeet) {
        if (!SurfaceApproach.supported(child,childFeet)) return null;
        if (kind == Kind.RUB_SIDE) {
            float[] yaws = Math.abs(Mth.wrapDegrees(owner.yBodyRot - child.yBodyRot)) > 15
                    ? new float[]{owner.yBodyRot, child.yBodyRot} : new float[]{owner.yBodyRot};
            Places best = null;
            double bestDist = Double.POSITIVE_INFINITY;
            for (float yaw : yaws) {
                for (boolean right : new boolean[]{false, true}) {
                    Vec3 stand = right ? SideContact.nuzzle(owner, child, yaw, 0) : SideContact.nuzzle(child, owner, yaw, 0);
                    if (stand == null) continue;
                    // Left: shift childStand back from owner so child stays at childFeet. Right: shift parentStand to childFeet.
                    Vec3 raw = right ? childFeet.add(stand.subtract(child.position()))
                            : childFeet.subtract(stand.subtract(owner.position()));
                    Vec3 parentStand = SurfaceApproach.floor(owner, raw);
                    if (parentStand == null || Math.abs(parentStand.y - childFeet.y) > FamilyFeedingContact.MAX_MOUTH_HEIGHT_DELTA
                            || rejected.stream().anyMatch(old -> old.distanceToSqr(parentStand) < .04)
                            || !Double.isFinite(SurfaceApproach.routeLength(owner, parentStand, null))) continue;
                    double d = owner.position().distanceToSqr(parentStand);
                    if (d < bestDist) { bestDist = d; best = new Places(childFeet, parentStand, yaw); }
                }
                if (best != null) return best;
            }
            return null;
        }
        double radius=FamilyFeedingContact.standingDistance(owner,child);
        List<Vec3> candidates=new ArrayList<>();
        for (var direction:Direction.Plane.HORIZONTAL) {
            for (double dy:new double[]{0,-.5,.5}) {
                Vec3 at=SurfaceApproach.floor(owner,childFeet.add(direction.getStepX()*radius,dy,direction.getStepZ()*radius));
                if(at==null)continue;
                if (kind==Kind.FEED ? !FamilyFeedingContact.standFits(owner,at,child,childFeet) : Math.abs(at.y-childFeet.y)>.18) continue;
                if (rejected.stream().anyMatch(old->old.distanceToSqr(at)<.04)) continue;
                var childBox = kind == Kind.FEED ? child.getBoundingBox().move(childFeet.subtract(child.position())) : null;
                double length = SurfaceApproach.routeLength(owner, at, childBox);
                if (Double.isFinite(length)) candidates.add(at);
            }
        }
        return candidates.stream().min(Comparator.comparingDouble(at->owner.position().distanceToSqr(at)))
                .map(at->new Places(childFeet,at)).orElse(null);
    }
}
