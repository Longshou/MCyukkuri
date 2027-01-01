package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.HeadcountMath.Choice;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.perception.CompanionMemory;
import io.github.longshou.mcyukkuri.perception.CompanionMath;
import io.github.longshou.mcyukkuri.perception.Sight;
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

/** The parent's separation decisions. All knowledge, including the roster, belongs to CompanionMemory. */
public final class Headcount {
    public enum Account { NONE, HOME, ANSWERED, LEFT_RETURN, LEFT_FINAL, OUT }
    public enum Basis { DEPARTURE, WATCH, CRY, SEEK }
    public record Tally(int expected, int perceived, int cap, List<UUID> missing) {
        HeadcountMath.Gap gap() { return HeadcountMath.gap(perceived, expected, cap); }
        public boolean unnamedGap() { return gap() == HeadcountMath.Gap.UNNAMED; }
    }
    /** A null child means she noticed a difference but cannot name anyone. */
    public record Due(UUID child, Basis basis) {}

    static final class Episode {
        Account account = Account.NONE;
        int tried, lefts, worry, glass;
        /** How many other places she has looked for it since she found its last one empty. */
        int places;
        /** Farthest gap (blocks) during this separation and whether danger was perceived; scales the reunion's relief. */
        double maxDistance;
        boolean danger;
        boolean seek, apart, dismissed;
        long leftAt, noticedAt = -1, searchedAt = -1, triedRegion = Long.MIN_VALUE;
        BlockPos toldStayAt;
        /** Place and quantized family-load key when this child was chosen to stay ashore for a full hull (stays chosen until either changes). */
        BlockPos fullStayAt;
        int fullStayLoad = -1;

        void clear() {
            account = Account.NONE;
            tried = worry = glass = places = 0;
            maxDistance = 0;
            danger = false;
            seek = apart = dismissed = false;
            noticedAt = searchedAt = -1;
            triedRegion = Long.MIN_VALUE;
            toldStayAt = null;
            fullStayAt = null;
            fullStayLoad = -1;
        }
    }

    private static final int CONVOY_HEARD = 2400;
    private final FamilyLife family;
    private final Map<UUID, Episode> episodes = new LinkedHashMap<>();
    private long anonymousLook = -1;

    Headcount(FamilyLife family) { this.family = family; }

    private YukkuriEntity body() { return family.entity(); }
    private long now() { return family.level().getGameTime(); }
    CompanionMemory memory() { return body().component(YukkuriComponents.COMPANION_MEMORY); }
    Episode episode(UUID id) { return episodes.computeIfAbsent(id, key -> new Episode()); }
    Episode existing(UUID id) { return episodes.get(id); }
    List<UUID> roster() { return memory().dependents(); }

    int glassTicks(UUID id) {
        var e = episodes.get(id);
        return e == null ? 0 : e.glass;
    }

    boolean spent(UUID id, long tick) {
        var episode = episodes.get(id);
        return episode != null && episode.searchedAt >= tick;
    }

    boolean searchingAllowed(UUID id) {
        var episode = episodes.get(id);
        var entry = memory().entry(id);
        return entry != null && entry.dependent() && (episode == null || !episode.dismissed);
    }

    public void forget(UUID id) {
        body().clearSpeechMatter("child_search:" + id);
        memory().forget(id);
        episodes.remove(id);
    }

    /** A watch may answer a remembered cue after the current activity. Later sightings never renew it. */
    boolean edgeCall(UUID id, long after) {
        var m = memory();
        var e = m.entry(id);
        var p = body().life().personality();
        return m.local(e) && !m.vacant(id) && HeadcountMath.edgeCallDue(now(), e.edgeCall(), after,
                CompanionMath.retentionTicks(p.intelligence(), p.attachment()));
    }

    private int outAllowance() {
        var p = body().life().personality();
        return HeadcountMath.exploreWaitTicks(p.attachment(), p.selfControl(), p.boldness(), body().mind().unease());
    }

    private boolean outOverdue(UUID id) {
        var e = episodes.get(id);
        return e != null && e.account == Account.OUT && now() - e.leftAt >= outAllowance();
    }

    /** She saw this young go out exploring and still waits for it: no cry since, and it is not overdue. */
    boolean out(UUID id) { return account(id) == Account.OUT && !outOverdue(id); }

    /** Records that this parent saw or heard her child leave exploring, so she waits calmly within her trait-based range. */
    public void sawOut(YukkuriEntity child) {
        if (child == null || !family.adult() || !family.caresFor(child) || !body().life().canRecognize(child)) return;
        var id = child.getUUID();
        memory().look(child);
        if (memory().entry(id) == null) memory().heard(child, Cue.COMPANION_CALL, null);
        var entry = memory().entry(id);
        if (entry == null || !entry.dependent()) return;
        var episode = episode(id);
        if (episode.account == Account.OUT && now() - episode.leftAt < 200) return;
        episode.account = Account.OUT;
        episode.leftAt = now();
        episode.worry = 0;
        episode.seek = false;
        episode.apart = false;
        GameplayLog.event(body(), "family", "headcount saw out child={} allowance={}", id, outAllowance());
    }

    FamilySearchPolicy.Assessment assess(UUID id) {
        var m = memory();
        var e = m.entry(id);
        var p = body().life().personality();
        boolean here = m.local(e);
        var account = account(id);
        boolean planned = account == Account.LEFT_RETURN || account == Account.LEFT_FINAL || account == Account.HOME
                || account == Account.OUT && !outOverdue(id);
        // A birth is known before the mother can necessarily see the landing. It supplies no search point.
        boolean delivering = e != null && e.maternal() && e.lastPos() == null && e.newbornCare() >= 0
                && (family.laboring() || now() - e.newbornCare() <= HeadcountMath.grace(p.intelligence()));
        boolean convoy = here && e.convoy() != null && body().getVehicle() instanceof PlacedHatEntity hat
                && heardConvoyFor(id, hat.getUUID());
        var ep = episodes.get(id);
        return FamilySearchPolicy.assess(here ? e.observation() : CompanionMath.Observation.sound(),
                here ? e.age(now()) : Long.MAX_VALUE, here ? body().distanceToSqr(e.lastPos()) : Double.MAX_VALUE,
                m.current(id), m.vacant(id), HeadcountMath.grace(p.intelligence()),
                CompanionMath.retentionTicks(p.intelligence(), p.attachment()), convoy, planned || delivering, edgeCall(id, -1),
                ep != null && ep.danger);
    }

    /** A witnessed need lasts through brief occlusion. Neither an unanswered call nor unloading renews it. */
    public List<UUID> nursing() {
        var p = body().life().personality();
        long retention = CompanionMath.retentionTicks(p.intelligence(), p.attachment());
        return roster().stream().filter(id -> {
            var e = memory().entry(id);
            return e.newbornCare() >= 0 && now() - e.newbornCare() < retention
                    && (e.lastPos() == null || memory().local(e));
        }).toList();
    }

    public List<CompanionMemory.Entry> protectedChildren() {
        return memory().children().stream().filter(e -> assess(e.id()).protectedNear())
                .sorted(Comparator.comparingDouble(e -> body().distanceToSqr(e.lastPos()))).toList();
    }

    public static void cry(YukkuriEntity child) {
        if (!(child.level() instanceof ServerLevel level)) return;
        var witnesses = Senses.witnesses(level, child.getEyePosition(), null, Cue.LOST_CRY, child);
        GameplayLog.event(child, "family", "lost cry cue={} witnesses={}", Cue.LOST_CRY, witnesses.size());
        for (var witness : witnesses) {
            var body = witness.body();
            body.component(YukkuriComponents.COMPANION_MEMORY).heard(child, Cue.LOST_CRY, null);
            if (FamilySearchPolicy.wakesForChildCry(body.family().adult(), body.family().caresFor(child),
                    body.life().canRecognize(child), body.life().wakeableByVoice()))
                body.life().wakeForAlarm(child, "child_cry");
        }
    }

    /** A scan changes the observer alone. No call, greeting, movement or peer reaction. */
    public void look() {
        var m = memory();
        m.scan();
        if (!family.adult() || !Senses.awake(body())) return;
        var roster = roster();
        episodes.keySet().removeIf(id -> m.entry(id) != null && !m.entry(id).dependent()
                || !FamilyData.get(family.level()).acknowledgesChild(body().getUUID(), id));
        for (var id : roster) {
            // A young she sees walking out with its party is on its way exploring, whether or not she took in the call.
            if (family.level().getEntity(id) instanceof YukkuriEntity child && child.expedition().seeking() && assess(id).visible()) sawOut(child);
            var episode = episodes.get(id);
            if (episode == null) continue;
            var e = m.entry(id);
            var a = assess(id);
            if (a.contact()) {
                episode.toldStayAt = null;
                if (body().isPassenger()) episode.lefts = 0;
            }
            var at = lastSeen(id);
            long region = region(id);
            boolean changed = region != Long.MIN_VALUE && region != episode.triedRegion;
            if (changed && episode.account == Account.NONE && !episode.seek) episode.tried = 0;
            if (episode.account == Account.HOME && (a.visible() && !e.observation().home() || m.vacant(id))
                    || changed && e.cry() > episode.leftAt && left(episode))
                reopen(id, episode, "new_evidence");
            if (left(episode) && !a.contact() && (body().isPassenger() || at != null && body().blockPosition().distSqr(at) > 64))
                episode.apart = true;
            if (episode.account == Account.LEFT_RETURN && !body().isPassenger() && !away(id, episode)
                    && pull(id) >= 1 && !a.counted()) reopen(id, episode, "return");
            if (episode.account == Account.OUT) {
                if (!a.contact() && (at != null && body().blockPosition().distSqr(at) > 64
                        || !a.visible() && now() - episode.leftAt >= 300))
                    episode.apart = true;
                if (e.cry() > episode.leftAt) reopen(id, episode, "cry");
                else if (outOverdue(id)) reopen(id, episode, "out_overdue");
                else if (episode.apart && !body().isPassenger() && (a.visible() && a.near() || a.contact())) close(id);
            }
        }
    }

    public long region(UUID id) {
        var at = lastSeen(id);
        return at == null ? Long.MIN_VALUE : HeadcountMath.region(at.getX(), at.getZ());
    }

    private static boolean left(Episode e) {
        return e.account == Account.LEFT_RETURN || e.account == Account.LEFT_FINAL;
    }

    private void reopen(UUID id, Episode episode, String cause) {
        boolean apart = episode.apart;
        episode.clear();
        episode.apart = apart;
        GameplayLog.event(body(), "family", "headcount reopened child={} cause={}", id, cause);
    }

    /** A count, escort or landing can greet at the same real reach as a land search. */
    public void meet() {
        for (var id : roster()) {
            var e = episodes.get(id);
            if (e == null || !e.apart || !memory().current(id)) continue;
            if (!(family.level().getEntity(id) instanceof YukkuriEntity child) || !child.isAlive()) continue;
            memory().look(child);
            var a = assess(id);
            if (HeadcountMath.reunited(e.apart, a.contact(), a.sight() == Sight.Line.CLEAR,
                    a.visible() && family.reached(child), body().isPassenger()))
                family.greetReturned(child);
        }
    }

    boolean close(UUID id) {
        body().clearSpeechMatter("child_search:" + id);
        var e = episodes.get(id);
        if (e == null || !e.apart) return false;
        e.clear();
        GameplayLog.event(body(), "family", "headcount settled child={} how=reunited at={}", id, lastSeen(id));
        return true;
    }

    private List<YukkuriEntity> loaded(Predicate<UUID> filter) {
        var out = new ArrayList<YukkuriEntity>();
        for (var id : roster())
            if (filter.test(id) && family.level().getEntity(id) instanceof YukkuriEntity child && child.isAlive()) out.add(child);
        return out;
    }

    /** Marks a remembered dependent as left behind during danger so a baby on dry ground is not treated as safely parked. */
    void leftInDanger(UUID id) {
        if (memory().local(memory().entry(id))) episode(id).danger = true;
    }

    public boolean counted(UUID id) { return assess(id).counted(); }

    /** She left it lying on dry ground at a place she has not found empty: she knows where it is, however long ago she saw it. */
    boolean lying(UUID id) {
        var e = memory().entry(id);
        return memory().local(e) && !memory().vacant(id) && e.observation().lying();
    }

    /** One of her young sleeps on the bank close by, where she last saw it: she knows so while she faces another way, for it cannot have walked off. */
    public boolean sleeperNear() {
        return roster().stream().anyMatch(id -> {
            var e = memory().entry(id);
            return assess(id).protectedNear() && e.observation().still() && e.observation().shore() && body().distanceToSqr(e.lastPos()) <= 64;
        });
    }

    /** Whom she has with her: what a departure counts. */
    public Tally tally() { return tally(this::counted); }

    private Tally tally(Predicate<UUID> accounted) {
        int expected = 0, perceived = 0;
        var missing = new ArrayList<UUID>();
        for (var id : roster()) {
            if (account(id) != Account.NONE) continue;
            expected++;
            if (accounted.test(id)) perceived++;
            else missing.add(id);
        }
        int cap = body().skills().cap();
        return new Tally(expected, perceived, cap, HeadcountMath.exact(expected, cap) ? List.copyOf(missing) : List.of());
    }

    /** Pure: a child is missing at departure, and an unnamed gap was not looked into just now. */
    public boolean departureDue() { return gap(tally(), Basis.DEPARTURE) != null; }

    /** The same count as she makes it, with its log line. */
    public Due atDeparture() {
        var t = tally();
        GameplayLog.event(body(), "family", "headcount tally expected={} perceived={} cap={} exact={} basis=departure",
                t.expected(), t.perceived(), t.cap(), HeadcountMath.exact(t.expected(), t.cap()));
        return gap(t, Basis.DEPARTURE);
    }

    private Due gap(Tally t, Basis basis) {
        var p = body().life().personality();
        int notice = HeadcountMath.notice(p.attachment(), p.intelligence());
        return switch (t.gap()) {
            case NONE -> null;
            case UNNAMED -> anonymousLook >= 0 && now() - anonymousLook < notice ? null : new Due(null, basis);
            case NAMED -> t.missing().stream().filter(id -> {
                var e = episodes.get(id);
                return e == null || !e.seek;
            }).min(Comparator.comparingDouble(id -> lastSeen(id) == null ? Double.MAX_VALUE : body().blockPosition().distSqr(lastSeen(id))))
                    .map(id -> new Due(id, basis)).orElse(null);
        };
    }

    public Due due() {
        var p = body().life().personality();
        int notice = HeadcountMath.notice(p.attachment(), p.intelligence());
        boolean watch = false;
        for (var id : roster()) {
            var e = episodes.get(id);
            if (seeking(id)) return new Due(id, Basis.SEEK);
            if (!missing(id)) continue;
            var seen = memory().entry(id);
            if (memory().local(seen) && HeadcountMath.cryDue(now(), seen.cry(), e == null ? -1 : e.noticedAt)) return new Due(id, Basis.CRY);
            if (!lying(id) && seen.lastTick() >= 0 && seen.age(now()) >= notice
                    && (e == null || e.noticedAt < 0 || now() - e.noticedAt >= notice)) watch = true;
        }
        return watch ? gap(tally(id -> counted(id) || lying(id)), Basis.WATCH) : null;
    }

    public void noticed(UUID id, List<UUID> missing, Basis basis) {
        if (id == null) {
            anonymousLook = now();
            GameplayLog.event(body(), "family", "headcount gap unnamed basis={}", basis);
            return;
        }
        var e = episode(id);
        e.noticedAt = now();
        e.apart = true;
        GameplayLog.event(body(), "family", "headcount noticed missing={} basis={}", missing, basis.name().toLowerCase(Locale.ROOT));
    }

    /** She has looked round for it and shown her worry, and has seen or heard nothing of it since. */
    public boolean foundMissing(UUID id) {
        var e = episodes.get(id);
        return e != null && e.noticedAt >= 0 && memory().entry(id).lastTick() <= e.noticedAt;
    }

    public boolean missing(UUID id) {
        var entry = memory().entry(id);
        return entry != null && entry.dependent() && account(id) == Account.NONE && !counted(id);
    }

    public boolean unresolved(UUID id) { return missing(id) || seeking(id); }

    /** True when this parent has noticed a dependent child missing or is actively searching for one. */
    public boolean knowsMissingChild() {
        for (var id : roster()) {
            if (seeking(id) || missing(id) && foundMissing(id)) return true;
        }
        return false;
    }

    public Account account(UUID id) {
        var e = episodes.get(id);
        return e == null ? Account.NONE : e.account;
    }

    public BlockPos lastSeen(UUID id) {
        var e = memory().entry(id);
        return memory().local(e) ? BlockPos.containing(e.lastPos()) : null;
    }

    /** Search effort consumes this waypoint for land and boat alike. Other uses keep the evidence. */
    public long waypointTick(UUID id) {
        var e = memory().entry(id);
        return memory().local(e) && !spent(id, e.lastTick()) ? e.lastTick() : -1;
    }

    public void checked(UUID id, long tick) {
        if (tick < 0 || !searchingAllowed(id)) return;
        var e = episode(id);
        if (tick > e.searchedAt) e.places = 0;
        e.searchedAt = Math.max(e.searchedAt, tick);
    }

    public boolean perceivesNow(YukkuriEntity child) { return memory().current(child.getUUID()); }

    public List<YukkuriEntity> perceivedNow() {
        var out = loaded(memory()::current);
        out.sort(Comparator.comparingDouble(body()::distanceToSqr));
        return out;
    }

    /** The boarding wait needs a current sighting or fresh company, not general protection range. */
    public List<YukkuriEntity> awaited() {
        return loaded(id -> memory().current(id) || assess(id).near());
    }

    /** The young she calls in to her: in view now, or still remembered near (trailing behind her back, past a wall). */
    List<YukkuriEntity> withinCall() {
        return loaded(id -> memory().current(id) || assess(id).protectedNear());
    }

    /** The young she has with her, by what she saw or heard of them lately (one trailing behind her back too): none that is at home
     *  while she is out, exploring or left for good. A mobile child that merely stepped off the spot she last saw it on is still
     *  with her until that sighting grows old. One she left to come back for is with her again once she is back beside it. */
    public List<YukkuriEntity> company() {
        var p = body().life().personality();
        long retention = CompanionMath.retentionTicks(p.intelligence(), p.attachment());
        return loaded(id -> {
            var e = memory().entry(id);
            if (e == null || !memory().local(e)) return false;
            var a = assess(id);
            boolean kept = memory().current(id) || a.protectedNear()
                    || e.age(now()) < retention && e.observation().couldWalkOff();
            if (!kept) return false;
            var account = account(id);
            return account == Account.NONE && (a.near() || !e.observation().home())
                    || account == Account.LEFT_RETURN && !away(id, episode(id));
        });
    }

    public void tellStay(UUID id, BlockPos at) {
        if (searchingAllowed(id)) episode(id).toldStayAt = at;
    }

    /** Marks this child as chosen to stay ashore for a full hull at {@code at} under {@code loadKey}. */
    public void holdForFull(UUID id, BlockPos at, int loadKey) {
        if (at == null) return;
        var e = episode(id);
        e.fullStayAt = at.immutable();
        e.fullStayLoad = loadKey;
    }

    /** True while this child remains the one chosen to stay ashore for a full hull at this place and load. */
    public boolean heldForFull(UUID id, BlockPos here, int loadKey) {
        var e = episodes.get(id);
        return e != null && e.fullStayAt != null && e.fullStayLoad == loadKey && here.distSqr(e.fullStayAt) <= 64;
    }

    /** True when this child was left ashore here for a full hull (place unchanged, load not re-evaluated). */
    public boolean leftHereForFull(UUID id, BlockPos here) {
        var e = episodes.get(id);
        return e != null && e.fullStayAt != null && here.distSqr(e.fullStayAt) <= 64;
    }

    /** Clears any full-hull stay choices whose place or load no longer matches. */
    public void syncFullStay(BlockPos here, int loadKey) {
        for (var e : episodes.values()) {
            if (e.fullStayAt != null && (e.fullStayLoad != loadKey || here.distSqr(e.fullStayAt) > 64)) {
                e.fullStayAt = null;
                e.fullStayLoad = -1;
            }
        }
    }

    public boolean stayingHere(UUID id) {
        var e = episodes.get(id);
        return e != null && e.account == Account.NONE && e.toldStayAt != null && body().blockPosition().distSqr(e.toldStayAt) <= 64;
    }

    public boolean heardConvoyFor(UUID id, UUID hatId) {
        var e = memory().entry(id);
        return memory().local(e) && hatId.equals(e.convoy()) && now() - e.announced() <= CONVOY_HEARD;
    }

    public boolean seeking(UUID id) {
        var e = episodes.get(id);
        return e != null && e.seek;
    }

    public boolean seekingAny() { return roster().stream().anyMatch(this::seeking); }

    public boolean accompanies(YukkuriEntity child) {
        var id = child.getUUID();
        var e = episodes.get(id);
        return e != null && left(e) || account(id) == Account.NONE && assess(id).near();
    }

    /** The choice for a missing child, from her own numbers and the pressure of the day (the caller knows the domain). A wait is spent once. */
    public HeadcountMath.Decision decide(UUID id, double pressure) {
        var kid = episode(id);
        kid.triedRegion = region(id);
        var p = body().life().personality();
        var decision = HeadcountMath.choose(p.attachment(), memory().entry(id).observation().needsCarry(), pressure, p.selfControl(), p.friendliness(),
                p.intelligence(), kid.tried);
        if (decision.choice() == Choice.WAIT) kid.tried |= HeadcountMath.TRIED_WAIT;
        if (decision.choice() == Choice.SEARCH) kid.tried |= HeadcountMath.TRIED_SEARCH;
        GameplayLog.event(body(), "family", "headcount decision child={} choice={} will={} weight={} pressure={} self_control={} wait={}",
                id, decision.choice(), Math.round(decision.will()), Math.round(decision.weight()), Math.round(pressure),
                p.selfControl(), decision.choice() == Choice.WAIT ? decision.waitTicks() : 0);
        return decision;
    }

    /** She goes to find it; afloat, that first means the bank. */
    public void seek(UUID id) {
        var e = episode(id);
        e.seek = true;
        e.apart = true;
    }

    /** Only a reply received for this call can redirect it. A response is not contact. */
    public void answered(UUID id) {
        var e = episode(id);
        boolean home = memory().entry(id).observation().home();
        e.account = home ? Account.HOME : Account.ANSWERED;
        e.seek = !home;
        e.toldStayAt = null;
        GameplayLog.event(body(), "family", "headcount settled child={} how={} at={}", id, home ? "at_home" : "answered", lastSeen(id));
    }

    /** She goes without it (hull full, asleep, did not come) and does or does not mean to come back for it. */
    public void leave(UUID id, String reason, boolean returns) {
        var kid = episode(id);
        if (kid.account == Account.HOME) return;
        kid.account = returns ? Account.LEFT_RETURN : Account.LEFT_FINAL;
        kid.apart |= !assess(id).near();
        kid.leftAt = now();
        kid.seek = false;
        kid.toldStayAt = null;
        if ("hull_full".equals(reason)) kid.lefts++;
        kid.triedRegion = region(id);
        GameplayLog.event(body(), "family", "headcount left child={} reason={} returns={} lefts={}", id, reason, returns, kid.lefts);
    }

    /** Scenario setup only: she has already left this child ashore this many departures in a row. */
    public void seedLefts(UUID id, int lefts) { episode(id).lefts = lefts; }

    /** How many departures in a row her full hull left this child on the bank. */
    public int lefts(UUID id) {
        var kid = episodes.get(id);
        return kid == null ? 0 : kid.lefts;
    }

    private double pull(UUID id) {
        var e = episodes.get(id);
        if (e == null || assess(id).contact() || lastSeen(id) == null) return 0;
        if (e.seek) return 1;
        if (e.account != Account.LEFT_RETURN) return 0;
        var p = body().life().personality();
        return HeadcountMath.ramp(now() - e.leftAt, HeadcountMath.returnLo(p.attachment()), HeadcountMath.returnHi(p.attachment()));
    }

    public Map<UUID, Double> pulls() {
        var out = new LinkedHashMap<UUID, Double>();
        for (var id : roster()) {
            double pull = pull(id);
            if (pull > 0) out.put(id, pull);
        }
        return out;
    }

    public List<UUID> stranded() {
        return roster().stream().filter(id -> account(id) == Account.NONE && assess(id).ashore()).toList();
    }

    /** The children she counts at her side now (on her, on her hull, or a few blocks off), alive and loaded. */
    public List<YukkuriEntity> withHer() { return loaded(id -> assess(id).near()); }

    private boolean away(UUID id, Episode e) {
        var at = lastSeen(id);
        return e.account == Account.LEFT_RETURN && at != null && !assess(id).near() && body().blockPosition().distSqr(at) > 36;
    }

    /** Returning for someone is a promise to a remembered child, including across chunk unloads. */
    public List<UUID> away() {
        return roster().stream().filter(id -> episodes.containsKey(id) && away(id, episodes.get(id))).toList();
    }

    public double knownSize(UUID id) {
        return memory().entry(id).observation().size();
    }

    /** She set out specifically for this child and has not seen its waiting place empty. */
    public boolean waitingAcrossWater(UUID id) {
        var e = episodes.get(id);
        var seen = memory().entry(id);
        return e != null && e.seek && away(id, e) && !memory().vacant(id)
                && seen.observation().size() > 0 && !seen.observation().needsCarry();
    }

    /** The stable facts of the accounts (never who is in view now): what a failed desire is read from. */
    public List<String> summary() {
        var out = new ArrayList<String>();
        for (var entry : episodes.entrySet()) {
            var kid = entry.getValue();
            out.add(entry.getKey() + ":" + kid.account + ":" + kid.tried + ":" + kid.seek);
        }
        return out;
    }

    public String describe() {
        var out = new ArrayList<String>();
        for (var entry : episodes.entrySet()) out.add(entry.getKey() + "=" + entry.getValue().account + "/" + entry.getValue().tried);
        return out.toString();
    }

    // ---------------------------------------------------------------------------------------------- saving

    void save(CompoundTag tag) {
        var list = new ListTag();
        episodes.forEach((id, kid) -> {
            if (memory().entry(id) == null || !memory().entry(id).dependent()) return;
            var value = new CompoundTag();
            value.putUUID("Child", id);
            value.putInt("Worry", kid.worry);
            value.putInt("Places", kid.places);
            value.putInt("Glass", kid.glass);
            value.putDouble("MaxDistance", kid.maxDistance);
            value.putBoolean("Danger", kid.danger);
            value.putBoolean("Dismissed", kid.dismissed);
            value.putLong("SearchedAt", kid.searchedAt);
            value.putLong("NoticedAt", kid.noticedAt);
            value.putLong("TriedRegion", kid.triedRegion);
            if (kid.toldStayAt != null) value.putLong("Stay", kid.toldStayAt.asLong());
            value.putInt("Account", kid.account.ordinal());
            value.putInt("Tried", kid.tried);
            value.putLong("LeftAt", kid.leftAt);
            value.putInt("Lefts", kid.lefts);
            value.putBoolean("Seek", kid.seek);
            value.putBoolean("Apart", kid.apart);
            list.add(value);
        });
        if (!list.isEmpty()) tag.put("ChildEpisodes", list);
    }

    void load(CompoundTag tag) {
        episodes.clear();
        for (var raw : tag.getList("ChildEpisodes", Tag.TAG_COMPOUND)) {
            var value = (CompoundTag) raw;
            if (!value.hasUUID("Child")) continue;
            var kid = new Episode();
            kid.worry = value.getInt("Worry");
            kid.places = Math.max(0, value.getInt("Places"));
            kid.glass = value.getInt("Glass");
            kid.maxDistance = Math.max(0, value.getDouble("MaxDistance"));
            kid.danger = value.getBoolean("Danger");
            kid.dismissed = value.getBoolean("Dismissed");
            kid.searchedAt = value.getLong("SearchedAt");
            kid.noticedAt = value.getLong("NoticedAt");
            kid.triedRegion = value.getLong("TriedRegion");
            if (value.contains("Stay")) kid.toldStayAt = BlockPos.of(value.getLong("Stay"));
            kid.account = Account.values()[Math.clamp(value.getInt("Account"), 0, Account.values().length - 1)];
            kid.tried = Math.clamp(value.getInt("Tried"), 0, 3);
            kid.leftAt = value.getLong("LeftAt");
            kid.lefts = value.getInt("Lefts");
            kid.seek = value.getBoolean("Seek");
            kid.apart = value.getBoolean("Apart");
            episodes.put(value.getUUID("Child"), kid);
        }
    }
}
