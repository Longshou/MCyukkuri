package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.HeadcountMath.Choice;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.perception.CompanionMemory;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/**
 * What a parent knows of how many children she has with her: her memory of the ones she has, against what she perceives now (a
 * child in her sight or ear, at her side, or on her body). The difference is who is missing; how far she can count
 * ({@code Skills.cap}) decides whether she notices it at all and whether she can say who. Nothing here reads a child's own state to
 * decide what she knows: a child she has not perceived is not counted, a child out of sight is only still counted while it was last at
 * her side and her grace has not run out.
 *
 * <p>Every child is in one account: {@code NONE} (with her, or not yet accounted for), {@code HOME} (heard or seen in its own home),
 * {@code ANSWERED} (it answered her call and she knows where), {@code LEFT_RETURN} (she left it on purpose and means to come back),
 * {@code LEFT_FINAL} (she left it on purpose). A missing child is a {@code NONE} one she does not perceive. What a decision made is not
 * decided again by the parent's own movement or by the child coming and going in her view: only evidence from the child (it answers,
 * it cries from another place, it comes to her side) opens an account again.
 *
 * <p>Only a caller that counts her family ({@link #observe}) feeds it; a family nobody counts is not recorded.
 */
public final class Headcount {
    public enum Account { NONE, HOME, ANSWERED, LEFT_RETURN, LEFT_FINAL }
    public enum Basis { DEPARTURE, WATCH, CRY, SEEK }

    /** What she can tell at one count: how many she expects and perceives, how far she can count, and who is missing. */
    public record Tally(int expected, int perceived, int cap, boolean exact, List<UUID> missing) {}

    /** A child she should deal with now and why. */
    public record Due(UUID child, Basis basis) {}

    private static final class Kid {
        BlockPos seen;
        /** Last tick she perceived it (-1: never), whether it was at her side then, and whether it stood on dry ground. */
        long tick = -1;
        boolean near, ashore;
        Account account = Account.NONE;
        int tried;
        long leftAt, noticedAt = -1, cryAt = -1;
        long region = Long.MIN_VALUE;
        /** The size her hull refused it at (0: none): she does not set out again for it until it has grown (the hull is placed anew at each
         *  landing, so its identity cannot key this). */
        float fullSize;
        /** How many departures in a row her hull left it on the bank (reset when it is aboard on any trip). */
        int lefts;
        /** She decided to go and find it. */
        boolean seek;
        /** Since she left it, she has been apart from it once (out of its company or away from where she left it): only then is being
         *  with it again a reunion. A child told to wait beside her is not "found" while she has not gone anywhere. */
        boolean apart;
        /** Where she told this unaccounted child to stay on the bank during a ferry trip (transient), or null. */
        BlockPos toldStayAt;
        /** Her hat UUID when she last heard this child call out that it is convoying on its own hat, and when (transient). */
        UUID convoyHat;
        long convoyAt = -1;
    }

    private static final int MAX = 16, SEEN_NOW = 12, CRY_KEPT = 900, CONVOY_HEARD = 600;
    /** Squared distance from where she left a child beyond which she has gone away from it (well past "at her side"). */
    private static final int APART_SQ = 8 * 8;
    /** How long after leaving a child her full hull refused she waits before she sets out for the same refusal again (ticks). */
    private static final int RETRY = 2400;

    private final FamilyLife family;
    private final Map<UUID, Kid> kids = new LinkedHashMap<>();
    private boolean active;
    private long observed = -1;
    /** When she last got back a child she had left for her full hull (transient: a reload forgets it, the per-child hold stays). */
    private long fetchedAt = Long.MIN_VALUE / 2;
    private int[] lastTally = {-1, -1, -1};

    Headcount(FamilyLife family) { this.family = family; }

    private YukkuriEntity body() { return family.entity(); }
    private long now() { return family.level().getGameTime(); }

    // ---------------------------------------------------------------------------------------------- perception

    /** A cry only a child can make is heard: whoever perceives it and cares for the child hears it (the sound, never the child's state). */
    public static void cry(YukkuriEntity child) {
        if (!(child.level() instanceof ServerLevel level)) return;
        var witnesses = Senses.witnesses(level, child.getEyePosition(), null, Cue.LOST_CRY, child);
        GameplayLog.event(child, "family", "lost cry cue={} witnesses={}", Cue.LOST_CRY, witnesses.size());
        for (var witness : witnesses) {
            var parent = witness.body();
            if (parent.family().adult() && parent.family().caresFor(child) && parent.life().canRecognize(child))
                parent.family().headcount().heard(child, child.blockPosition());
        }
    }

    private void heard(YukkuriEntity child, BlockPos at) {
        if (!active) return;
        var kid = kid(child.getUUID());
        long region = HeadcountMath.region(at.getX(), at.getZ());
        if (kid.account == Account.LEFT_RETURN || kid.account == Account.LEFT_FINAL) {
            if (kid.region == region) {
                // the same place as before: she only looks that way
                body().getLookControl().setLookAt(Vec3.atCenterOf(at));
                return;
            }
            reopen(child.getUUID(), kid, "cry");
        } else if (kid.account == Account.NONE && kid.region != region) kid.tried = 0;
        kid.region = region;
        kid.seen = at;
        kid.cryAt = now();
    }

    /** One count of her family, at most every few ticks: what she perceives now is written down. */
    public void observe() {
        if (now() - observed < 10) return;
        refresh();
    }

    /** One count now (at a checkpoint, or after a look round). */
    public void refresh() {
        var e = body();
        long now = now();
        observed = now;
        active = true;
        if (e.life().isSleeping()) return;
        var present = new ArrayList<UUID>();
        var children = dependents();
        boolean allExpectedAboard = e.isPassenger() && children.stream().allMatch(c -> {
            var a = account(c.getUUID());
            return a == Account.HOME || a == Account.LEFT_FINAL || contact(e, c);
        });
        for (var child : children) {
            present.add(child.getUUID());
            boolean contact = contact(e, child);
            if (contact || Senses.sees(e, child) || paddlingAlong(e, child)) perceive(e, child, contact, allExpectedAboard, now);
        }
        // a child she left out of her sight: she has gone away from it once she is afloat or well away from where she left it
        for (var kid : kids.values())
            if (!kid.apart && (kid.account == Account.LEFT_RETURN || kid.account == Account.LEFT_FINAL)
                    && (e.isPassenger() || kid.seen != null && e.blockPosition().distSqr(kid.seen) > APART_SQ)) kid.apart = true;
        // a child that is loaded and no longer hers (or no longer dependent), or no longer alive, leaves the count; an unloaded one keeps its account
        var data = FamilyData.get(family.level());
        kids.keySet().removeIf(id -> {
            var person = data.person(id);
            return person == null || person.status != FamilyData.Status.ALIVE || !present.contains(id) && family.level().getEntity(id) != null;
        });
        // She went back to the bank where she left a child and did not find it near: it is missing now, and she decides about it
        // like any other (never while she is still across the water from where she left it, e.g. landed on a far food island).
        var p = e.life().personality();
        if (!e.isPassenger()) for (var entry : kids.entrySet()) {
            var kid = entry.getValue();
            if (kid.account == Account.LEFT_RETURN && !away(entry.getKey(), kid)
                    && HeadcountMath.ramp(now - kid.leftAt, HeadcountMath.returnLo(p.attachment()),
                            HeadcountMath.returnHi(p.attachment())) >= 1 && !counted(entry.getKey(), now)) reopen(entry.getKey(), kid, "return");
        }
    }

    private void perceive(YukkuriEntity e, YukkuriEntity child, boolean contact, boolean allExpectedAboard, long now) {
        var kid = kid(child.getUUID());
        // at her side: on her, or a few blocks from her (twice the distance this child ordinarily keeps to its parent, at least 3.5): she knows
        // by sound and by the corner of her eye that it is there, though she is not looking at it
        boolean near = contact || child.distanceTo(e) <= Math.max(3.5, 2 * child.family().followRadius());
        long region = HeadcountMath.region(child.getBlockX(), child.getBlockZ());
        // her own hull is no place to be reunited from: ashore, or the child is on her
        boolean together = near && (contact || !e.isPassenger());
        if (!together) kid.apart = true;
        switch (kid.account) {
            case LEFT_RETURN, LEFT_FINAL, ANSWERED -> {
                if (together && (kid.apart || kid.account == Account.ANSWERED)) {
                    // the child she left meaning to come back for is greeted when she is with it again (the shared reunion beat)
                    boolean fetched = kid.account == Account.LEFT_RETURN;
                    if (fetched) fetchedAt = now;
                    reunited(child.getUUID(), kid);
                    if (fetched) family.greetReturned(child);
                }
            }
            case HOME -> { if (!child.family().atHome()) kid.account = Account.NONE; }
            // found after she decided about it (waited, looked): a reunion; else a new place is fresh evidence for a later decision
            // a glimpse only updates where and when she saw it; being together again is the reunion, and a new place is fresh evidence
            case NONE -> { if (together && (kid.tried != 0 || kid.seek)) reunited(child.getUUID(), kid); else if (kid.region != region) kid.tried = 0; }
        }
        // it rides her hull (or her): only when every expected dependent is aboard with it has the hull carried it with the whole
        // family (ridden while a sibling waits elsewhere, or while another has not boarded yet, the hull-full refusal still stands)
        if (contact) { kid.toldStayAt = null; kid.convoyHat = null; }
        if (contact && e.isPassenger()) {
            if (allExpectedAboard) kid.fullSize = 0;
            kid.lefts = 0;
        }
        kid.seen = child.blockPosition();
        kid.tick = now;
        kid.near = near;
        kid.ashore = !child.isInWaterOrBubble() && !(child.getVehicle() instanceof PlacedHatEntity);
        kid.region = region;
        kid.cryAt = -1;
    }

    /** How far (blocks) she hears a child paddling its own hat beside her: twice the longest leash a convoying young keeps from her hull
     *  (six blocks), which also covers it lagging a few strokes behind when she moves off. */
    private static final double PADDLE_HEARD = 12;

    /** The child is on its own hat close by: she hears it paddle, though it is behind her, so it is with her. */
    private static boolean paddlingAlong(YukkuriEntity parent, YukkuriEntity child) {
        return child.getVehicle() instanceof PlacedHatEntity hat && hat.owner() == child && child.distanceTo(parent) <= PADDLE_HEARD;
    }

    /** On her, in her hull, or in her braid or mouth. */
    private static boolean contact(YukkuriEntity parent, YukkuriEntity child) {
        return child.getVehicle() == parent || parent.isPassenger() && child.getRootVehicle() == parent.getRootVehicle();
    }

    /** Her children that still look to her and still need to stay with her, alive and loaded. */
    private List<YukkuriEntity> dependents() {
        var e = body();
        var level = family.level();
        var out = new ArrayList<YukkuriEntity>();
        for (UUID id : FamilyData.get(level).children(e.getUUID()))
            if (level.getEntity(id) instanceof YukkuriEntity child && child.isAlive() && e.family().caresFor(child)
                    && child.childhood().shouldStayWithParents() && e.life().canRecognize(child)) out.add(child);
        return out;
    }

    private Kid kid(UUID id) {
        var kid = kids.get(id);
        if (kid != null) return kid;
        if (kids.size() >= MAX) kids.remove(kids.keySet().iterator().next());
        kid = new Kid();
        kids.put(id, kid);
        return kid;
    }

    // ---------------------------------------------------------------------------------------------- the count

    private boolean counted(UUID id, long now) {
        var kid = kids.get(id);
        if (kid == null || kid.tick < 0) return false;
        var p = body().life().personality();
        return now - kid.tick <= SEEN_NOW || kid.near && now - kid.tick <= HeadcountMath.grace(p.intelligence());
    }

    /** Her children she has not accounted for (with her or missing), alive and loaded. */
    public List<YukkuriEntity> unaccounted() {
        var out = new ArrayList<YukkuriEntity>();
        for (var child : dependents()) if (account(child.getUUID()) == Account.NONE) out.add(child);
        return out;
    }

    /** Whether she counts this child as with her now. */
    public boolean counted(UUID id) { return counted(id, now()); }

    /** What she can tell now: the children she has not accounted for, against the ones she counts. */
    public Tally tally() { return tally(id -> false); }

    /** The same, leaving out the children she knows why they are not with her (the caller's own reason, e.g. a full hull). */
    private Tally tally(Predicate<UUID> known) {
        long now = now();
        int expected = 0, perceived = 0;
        var missing = new ArrayList<UUID>();
        for (var child : dependents()) {
            var kid = kids.get(child.getUUID());
            if (kid != null && kid.account != Account.NONE || known.test(child.getUUID())) continue;
            expected++;
            if (counted(child.getUUID(), now)) perceived++;
            else missing.add(child.getUUID());
        }
        int cap = body().skills().cap();
        var tally = new Tally(expected, perceived, cap, HeadcountMath.exact(expected, cap), List.copyOf(missing));
        if (expected > 0 && (lastTally[0] != expected || lastTally[1] != perceived || lastTally[2] != cap)) {
            lastTally = new int[]{expected, perceived, cap};
            GameplayLog.event(body(), "family", "headcount tally expected={} perceived={} cap={} exact={}", expected, perceived, cap, tally.exact());
        }
        return tally;
    }

    /** The missing child she can deal with now as a departure count, or null: she notices the number only within what she counts. */
    public Due atDeparture(Predicate<UUID> known) {
        var tally = tally(known);
        if (tally.missing().isEmpty() || !HeadcountMath.noticed(tally.perceived(), tally.expected(), tally.cap())) return null;
        return new Due(nearestMissing(tally.missing()), Basis.DEPARTURE);
    }

    /** A child she should deal with now (decided to find it, heard crying, or gone from her view for long), or null. */
    public Due due() {
        long now = now();
        var p = body().life().personality();
        for (var entry : kids.entrySet()) {
            var kid = entry.getValue();
            if (kid.seek) return new Due(entry.getKey(), Basis.SEEK);
            if (kid.account != Account.NONE) continue;
            if (kid.cryAt >= 0 && now - kid.cryAt < CRY_KEPT && !counted(entry.getKey(), now)) return new Due(entry.getKey(), Basis.CRY);
        }
        int notice = HeadcountMath.notice(p.attachment(), p.intelligence());
        for (var entry : kids.entrySet()) {
            var kid = entry.getValue();
            if (kid.account != Account.NONE || kid.tick < 0 || now - kid.tick < notice || kid.noticedAt >= 0 && now - kid.noticedAt < notice
                    || counted(entry.getKey(), now)) continue;
            var tally = tally();
            return HeadcountMath.noticed(tally.perceived(), tally.expected(), tally.cap()) ? new Due(entry.getKey(), Basis.WATCH) : null;
        }
        return null;
    }

    private UUID nearestMissing(List<UUID> missing) {
        UUID best = missing.getFirst();
        double nearest = Double.MAX_VALUE;
        for (var id : missing) {
            var kid = kids.get(id);
            double distance = kid == null || kid.seen == null ? Double.MAX_VALUE / 2 : body().blockPosition().distSqr(kid.seen);
            if (distance < nearest) { nearest = distance; best = id; }
        }
        return best;
    }

    /** She turns to the count: the child's notice is spent (it is not noticed again before a notice interval has passed). */
    public void noticed(UUID id, List<UUID> missing, Basis basis) {
        var kid = kid(id);
        kid.noticedAt = now();
        kid.cryAt = -1;
        GameplayLog.event(body(), "family", "headcount noticed missing={} basis={}", missing, basis.name().toLowerCase(Locale.ROOT));
    }

    /** Whether she perceived the child at or after {@code since}. */
    public boolean sightedSince(UUID id, long since) {
        var kid = kids.get(id);
        return kid != null && kid.tick >= since;
    }

    /** Whether the child is still unaccounted for and not at her side. */
    public boolean missing(UUID id) {
        var kid = kids.get(id);
        return (kid == null || kid.account == Account.NONE) && !counted(id, now());
    }

    /** Whether there is still something to do about this child: it is missing, or she means to go to it and is not at its side yet (seen
     *  across the bank is not reached). */
    public boolean unresolved(UUID id) {
        var kid = kids.get(id);
        return missing(id) || kid != null && kid.seek && !(kid.near && counted(id, now()));
    }

    public Account account(UUID id) {
        var kid = kids.get(id);
        return kid == null ? Account.NONE : kid.account;
    }

    /** Where she last saw or heard it (headcount memory, else shared {@link CompanionMemory}), or null. */
    public BlockPos lastSeen(UUID id) {
        var kid = kids.get(id);
        if (kid != null && kid.seen != null) return kid.seen;
        for (var entry : body().component(YukkuriComponents.COMPANION_MEMORY).all(CompanionMemory.Relation.CHILD))
            if (entry.id().equals(id)) return BlockPos.containing(entry.lastPos());
        return null;
    }

    /** Whether she perceives this child right now (physical contact, sight via {@link Senses}, or hearing it paddle alongside). */
    public boolean perceivesNow(YukkuriEntity child) {
        var e = body();
        return contact(e, child) || Senses.sees(e, child) || paddlingAlong(e, child);
    }

    /** Her alive loaded dependents she perceives right now, nearest first (never an unseen child). */
    public List<YukkuriEntity> perceivedNow() {
        var e = body();
        var out = new ArrayList<YukkuriEntity>();
        for (var child : dependents()) if (perceivesNow(child)) out.add(child);
        out.sort(Comparator.comparingDouble(e::distanceToSqr));
        return out;
    }

    /** Whether she perceives this child now or remembers it within {@code nearRange} blocks of where she last saw it
     *  (within her headcount grace or shared {@link CompanionMemory}; never reads an unseen child's live position). */
    public boolean awareNear(YukkuriEntity child, double nearRange) {
        var e = body();
        if (perceivesNow(child)) return true;
        double rangeSq = nearRange * nearRange;
        var kid = kids.get(child.getUUID());
        if (counted(child.getUUID(), now()) && kid != null && kid.seen != null
                && e.position().distanceToSqr(Vec3.atCenterOf(kid.seen)) <= rangeSq) return true;
        for (var entry : e.component(YukkuriComponents.COMPANION_MEMORY).all(CompanionMemory.Relation.CHILD))
            if (entry.id().equals(child.getUUID())) return e.position().distanceToSqr(entry.lastPos()) <= rangeSq;
        return false;
    }

    /** Her alive loaded dependents she perceives now or remembers being within {@code nearRange} blocks of her, without scanning unseen
     *  children in the world. */
    public List<YukkuriEntity> perceivedNear(double nearRange) {
        var out = new ArrayList<YukkuriEntity>();
        for (var child : dependents()) if (awareNear(child, nearRange)) out.add(child);
        return out;
    }

    /** Remembers that she told this child to wait on the bank at {@code at}; returns true the first time for this bank. */
    public boolean tellStay(UUID id, BlockPos at) {
        var kid = kid(id);
        if (kid.toldStayAt != null && kid.toldStayAt.distSqr(at) <= APART_SQ) return false;
        kid.toldStayAt = at;
        return true;
    }

    /** Whether she told this unaccounted child to wait on this bank (her own memory against her own position, never the child's live position). */
    public boolean stayingHere(UUID id) {
        var kid = kids.get(id);
        return kid != null && kid.account == Account.NONE && kid.toldStayAt != null
                && body().blockPosition().distSqr(kid.toldStayAt) <= APART_SQ;
    }

    /** She heard this child announce it is preparing its own hat to convoy alongside {@code hatId} (via {@link Senses}; hearing counts as seeing). */
    public void heardConvoy(YukkuriEntity child, UUID hatId) {
        long now = now();
        var kid = kid(child.getUUID());
        kid.seen = child.blockPosition();
        kid.tick = now;
        kid.near = true;
        kid.convoyHat = hatId;
        kid.convoyAt = now;
    }

    /** Whether she recently heard this child announce it is preparing to convoy alongside {@code hatId}. */
    public boolean heardConvoyFor(UUID id, UUID hatId) {
        var kid = kids.get(id);
        return kid != null && hatId.equals(kid.convoyHat) && kid.convoyAt >= 0 && now() - kid.convoyAt <= CONVOY_HEARD;
    }

    /** Whether she decided to go and find this child. */
    public boolean seeking(UUID id) {
        var kid = kids.get(id);
        return kid != null && kid.seek;
    }

    /** Whether she has already decided to go and find at least one child. */
    public boolean seekingAny() {
        for (var kid : kids.values()) if (kid.seek) return true;
        return false;
    }

    /** Whether this child is one she keeps with her: at her side while counted, or left on purpose (nobody else carries it home). */
    public boolean accompanies(YukkuriEntity child) {
        var kid = kids.get(child.getUUID());
        if (kid == null) return false;
        return kid.account == Account.LEFT_RETURN || kid.account == Account.LEFT_FINAL
                || kid.account == Account.NONE && kid.near && counted(child.getUUID(), now());
    }

    // ---------------------------------------------------------------------------------------------- what she decides

    /** The choice for a missing child, from her own numbers and the pressure of the day (the caller knows the domain). A wait is spent once. */
    public HeadcountMath.Decision decide(YukkuriEntity child, double pressure) {
        var kid = kid(child.getUUID());
        var p = body().life().personality();
        var decision = HeadcountMath.choose(p.attachment(), ParentCarry.needsCarry(child), pressure, p.selfControl(), p.friendliness(),
                p.intelligence(), kid.tried);
        if (decision.choice() == Choice.WAIT) kid.tried |= HeadcountMath.TRIED_WAIT;
        if (decision.choice() == Choice.SEARCH) kid.tried |= HeadcountMath.TRIED_SEARCH;
        GameplayLog.event(body(), "family", "headcount decision child={} choice={} will={} weight={} pressure={} self_control={} wait={}",
                child.getUUID(), decision.choice(), Math.round(decision.will()), Math.round(decision.weight()), Math.round(pressure),
                p.selfControl(), decision.choice() == Choice.WAIT ? decision.waitTicks() : 0);
        return decision;
    }

    /** She goes to find it; afloat, that first means the bank. */
    public void seek(UUID id) { kid(id).seek = true; }

    /** It answered her call: in its own home she lets it be; elsewhere she knows where it is and means to go to it. */
    public void answered(UUID id, BlockPos at, boolean atHome) {
        var kid = kid(id);
        kid.account = atHome ? Account.HOME : Account.ANSWERED;
        kid.seen = at;
        kid.region = HeadcountMath.region(at.getX(), at.getZ());
        kid.tried = 0;
        kid.seek = !atHome;
        kid.cryAt = -1;
        kid.toldStayAt = null;
        kid.convoyHat = null;
        GameplayLog.event(body(), "family", "headcount settled child={} how={} at={}", id, atHome ? "at_home" : "answered", at);
    }

    /** She goes without it (hull full, asleep, did not come) and does or does not mean to come back for it. */
    public void leave(UUID id, String reason, boolean returns, float size) {
        var kid = kid(id);
        if (kid.account == Account.HOME) return;
        kid.account = returns ? Account.LEFT_RETURN : Account.LEFT_FINAL;
        kid.apart = false;
        kid.leftAt = now();
        kid.seek = false;
        kid.cryAt = -1;
        kid.toldStayAt = null;
        kid.convoyHat = null;
        if ("hull_full".equals(reason)) {
            kid.fullSize = size;
            kid.lefts++;
        }
        if (kid.seen != null) kid.region = HeadcountMath.region(kid.seen.getX(), kid.seen.getZ());
        GameplayLog.event(body(), "family", "headcount left child={} reason={} returns={} lefts={}", id, reason, returns, kid.lefts);
    }

    /** Scenario setup only: she has already left this child ashore this many departures in a row. */
    public void seedLefts(UUID id, int lefts) { kid(id).lefts = lefts; }

    /** How many departures in a row her full hull left this child on the bank. */
    public int lefts(UUID id) {
        var kid = kids.get(id);
        return kid == null ? 0 : kid.lefts;
    }

    private void reunited(UUID id, Kid kid) {
        kid.account = Account.NONE;
        kid.tried = 0;
        kid.seek = false;
        kid.toldStayAt = null;
        kid.convoyHat = null;
        GameplayLog.event(body(), "family", "headcount settled child={} how=reunited at={}", id, kid.seen);
    }

    private void reopen(UUID id, Kid kid, String cause) {
        kid.account = Account.NONE;
        kid.tried = 0;
        kid.seek = false;
        kid.toldStayAt = null;
        kid.convoyHat = null;
        GameplayLog.event(body(), "family", "headcount reopened child={} cause={}", id, cause);
    }

    // ---------------------------------------------------------------------------------------------- what pulls her back

    /** A child she means to come back for, or that she went to find, pulls her to the bank: 1 while she seeks, the ramp for a child she left. */
    public double pull(UUID id) {
        var kid = kids.get(id);
        if (kid == null) return 0;
        if (family.level().getEntity(id) instanceof YukkuriEntity child && contact(body(), child)) return 0;
        if (kid.seek) return 1;
        if (kid.account != Account.LEFT_RETURN) return 0;
        var p = body().life().personality();
        return HeadcountMath.ramp(now() - kid.leftAt, HeadcountMath.returnLo(p.attachment()), HeadcountMath.returnHi(p.attachment()));
    }

    /** Children she decided to find or left meaning to return, with the pull each puts on her now. */
    public Map<UUID, Double> pulls() {
        var out = new LinkedHashMap<UUID, Double>();
        for (var id : kids.keySet()) {
            double pull = pull(id);
            if (pull > 0) out.put(id, pull);
        }
        return out;
    }

    /** Children she sees standing on dry ground that she has not accounted for (they follow her and cannot come aboard). */
    public List<UUID> stranded() {
        long now = now();
        var out = new ArrayList<UUID>();
        for (var entry : kids.entrySet()) {
            var kid = entry.getValue();
            if (kid.account == Account.NONE && kid.ashore && kid.tick >= 0 && now - kid.tick <= SEEN_NOW) out.add(entry.getKey());
        }
        return out;
    }

    /** A child her hull refused is not left behind for again at once (the same refusal after she lands the family is not a reason to set
     *  out): she waits with the family until the child has grown. Only a parent whose patience with it can run out ({@code wearsOut}) sets out
     *  again for the same refusal, {@link #RETRY} ticks after she left it (each try is counted, see {@link #lefts}, and ends at her limit);
     *  one who would never sever it just waits. She reads the child's size as she would to load it. */
    public boolean noRoomHeld(Predicate<YukkuriEntity> wearsOut, Predicate<List<YukkuriEntity>> hullTakes) {
        // Having just gone back for a child, with the family together again and her hull unable to take them all, she does not set out
        // again to leave one (the other, this time) ashore: nothing changed since the refusal that sent her back, so the outing has
        // no errand. It is not the same child each cycle, so the per-child hold below cannot see it.
        if (now() - fetchedAt < RETRY && !hullTakes.test(withHer())) return true;        for (var entry : kids.entrySet()) {
            var kid = entry.getValue();
            if (kid.fullSize > 0 && (kid.account == Account.NONE || kid.account == Account.LEFT_RETURN) && !away(entry.getKey(), kid)
                    && family.level().getEntity(entry.getKey()) instanceof YukkuriEntity child
                    && child.growthScale() * child.getScale() < kid.fullSize * 1.1f
                    && (now() - kid.leftAt < RETRY || !wearsOut.test(child))) {
                // what the hull refused is the child with the children who are with her now: it refuses the same family again only if it
                // still cannot take them all (the siblings she left across the water are no reason to leave this one again)
                var with = new ArrayList<>(withHer());
                if (!with.contains(child)) with.add(child);
                if (!hullTakes.test(with)) return true;
            }
        }
        return false;
    }

    /** The children she counts at her side now (on her, on her hull, or a few blocks off), alive and loaded. */
    public List<YukkuriEntity> withHer() {
        long now = now();
        var out = new ArrayList<YukkuriEntity>();
        for (var entry : kids.entrySet())
            if (entry.getValue().near && counted(entry.getKey(), now) && family.level().getEntity(entry.getKey()) instanceof YukkuriEntity child && child.isAlive())
                out.add(child);
        return out;
    }

    /** How far (blocks) from where she last saw a child she left, she has to be to know it is across the water from her and not beside her. */
    private static final double AWAY = 6;

    /** She left it meaning to come back for it, and she is not with it now: it is where she left it, out of her reach. */
    private boolean away(UUID id, Kid kid) {
        if (family.level().getEntity(id) instanceof YukkuriEntity child && contact(body(), child)) return false;
        return kid.account == Account.LEFT_RETURN && kid.seen != null && !(kid.near && counted(id, now()))
                && body().blockPosition().distSqr(kid.seen) > AWAY * AWAY;
    }

    /** The children she left meaning to come back for that she is away from now, alive and loaded. */
    public List<YukkuriEntity> away() {
        var out = new ArrayList<YukkuriEntity>();
        for (var entry : kids.entrySet())
            if (away(entry.getKey(), entry.getValue()) && family.level().getEntity(entry.getKey()) instanceof YukkuriEntity child && child.isAlive())
                out.add(child);
        return out;
    }

    /** The stable facts of the accounts (never who is in view now): what a failed desire is read from. */
    public List<String> summary() {
        var out = new ArrayList<String>();
        for (var entry : kids.entrySet()) {
            var kid = entry.getValue();
            out.add(entry.getKey() + ":" + kid.account + ":" + kid.tried + ":" + kid.seek);
        }
        return out;
    }

    public String describe() {
        var out = new ArrayList<String>();
        for (var entry : kids.entrySet()) out.add(entry.getKey() + "=" + entry.getValue().account + "/" + entry.getValue().tried);
        return out.toString();
    }

    // ---------------------------------------------------------------------------------------------- saving

    void save(CompoundTag tag) {
        var list = new ListTag();
        kids.forEach((id, kid) -> {
            var value = new CompoundTag();
            value.putUUID("Child", id);
            if (kid.seen != null) value.putLong("Seen", kid.seen.asLong());
            value.putLong("Tick", kid.tick);
            value.putInt("Account", kid.account.ordinal());
            value.putInt("Tried", kid.tried);
            value.putLong("LeftAt", kid.leftAt);
            value.putFloat("FullSize", kid.fullSize);
            value.putInt("Lefts", kid.lefts);
            value.putBoolean("Seek", kid.seek);
            value.putBoolean("Apart", kid.apart);
            list.add(value);
        });
        if (!list.isEmpty()) tag.put("Headcount", list);
    }

    void load(CompoundTag tag) {
        kids.clear();
        for (var raw : tag.getList("Headcount", Tag.TAG_COMPOUND)) {
            var value = (CompoundTag) raw;
            if (!value.hasUUID("Child") || kids.size() >= MAX) continue;
            var kid = new Kid();
            if (value.contains("Seen")) kid.seen = BlockPos.of(value.getLong("Seen"));
            kid.tick = value.getLong("Tick");
            kid.account = Account.values()[Math.clamp(value.getInt("Account"), 0, Account.values().length - 1)];
            kid.tried = Math.clamp(value.getInt("Tried"), 0, 3);
            kid.leftAt = value.getLong("LeftAt");
            kid.fullSize = value.getFloat("FullSize");
            kid.lefts = value.getInt("Lefts");
            kid.seek = value.getBoolean("Seek");
            kid.apart = value.getBoolean("Apart");
            kids.put(value.getUUID("Child"), kid);
        }
    }
}
