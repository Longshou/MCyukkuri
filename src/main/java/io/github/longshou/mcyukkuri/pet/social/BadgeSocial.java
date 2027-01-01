package io.github.longshou.mcyukkuri.pet.social;

import io.github.longshou.mcyukkuri.dialogue.ReactionSpeech;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.pet.PetScenes;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.pet.BadgeGrade;
import io.github.longshou.mcyukkuri.event.WildEventData;
import io.github.longshou.mcyukkuri.event.WildEvents;
import io.github.longshou.mcyukkuri.life.Sweets;
import io.github.longshou.mcyukkuri.life.YukkuriConfig;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.pet.social.BadgeArcPolicy.Arc;
import io.github.longshou.mcyukkuri.settlement.Rumours;
import io.github.longshou.mcyukkuri.settlement.SettlementData;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Set;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** Sightings of badges (and of lost ones), turned into silent ledger records, rare one-liners or multi-beat arcs. Server only, driven by PetLife's 2-second
 *  tick; nothing here depends on rendering. Redesign of the old poll-and-perform scan: docs/FEATURES.md */
public final class BadgeSocial {
    /** Social and arc rank: a void or ownerless badge on a stray is not envied as a real grade; a disqualified pet badge still reacts as an item. */
    public static BadgeGrade visibleRank(YukkuriEntity subject) {
        var pet = subject.pet();
        return pet.voidBadge() || pet.owner() == null ? BadgeGrade.NONE : pet.visibleGrade();
    }

    public static String reactionLine(YukkuriEntity speaker, String event, Entity subject) {
        if (subject instanceof YukkuriEntity peer && peer.isAlive() && peer.level() == speaker.level())
            return ReactionSpeech.addressed(event, visibleRank(speaker).id(), visibleRank(peer).id(), peer.status().identity());
        return ReactionSpeech.addressed(event, visibleRank(speaker).id(), BadgeGrade.NONE.id(), null);
    }
    /** Affinity moved by badge reactions stays inside these guard rails: far from the bully (-20) and nuzzle (+10) thresholds. */
    public static final int FLOOR = -10, CEILING = 8;
    private static final int SCAN_RADIUS = 8, DWELL_TICKS = 40, FORGET_VIEW_TICKS = 100, ROLL_EVERY = 200, AUDIENCE_RADIUS = 32;
    private static final double NEAR_SIGHT_SQR = 2.5 * 2.5;
    private static final class View {
        final long since;
        final int grade;
        long last, nextRoll;
        boolean reported;
        View(long t, int grade) { since = t; last = t; this.grade = grade; }
    }
    private static final Map<UUID, Map<UUID, View>> VIEWS = new HashMap<>();
    private static long clock;
    private static BadgeBudget budget;
    private BadgeSocial() {}

    // configuration (read defensively: checks that run before any config is loaded fall back to the defaults)
    public static boolean enabled() { try { return YukkuriConfig.BADGE_SOCIAL.get(); } catch (RuntimeException e) { return true; } }
    static boolean snatchEnabled() { try { return YukkuriConfig.BADGE_SNATCH.get(); } catch (RuntimeException e) { return false; } }
    static boolean homeClaimEnabled() { try { return YukkuriConfig.BADGE_HOME_CLAIM.get(); } catch (RuntimeException e) { return true; } }
    public static BadgeBudget.Settings settings() {
        try {
            return new BadgeBudget.Settings(YukkuriConfig.BADGE_REFILL_TICKS.get(), YukkuriConfig.BADGE_CAPACITY.get(), YukkuriConfig.BADGE_OBSERVER_COOLDOWN.get(),
                    YukkuriConfig.BADGE_PAIR_COOLDOWN.get(), YukkuriConfig.BADGE_TARGET_COOLDOWN.get(), YukkuriConfig.BADGE_TARGET_PER_DAY.get(),
                    YukkuriConfig.BADGE_WORLD_REFILL_TICKS.get(), YukkuriConfig.BADGE_WORLD_CAPACITY.get());
        } catch (RuntimeException e) { return BadgeBudget.Settings.defaults(); }
    }
    public static BadgeBudget budget() {
        if (budget == null) budget = new BadgeBudget(() -> clock, settings());
        return budget;
    }
    public static void reset() {
        VIEWS.clear(); budget = null; BadgeArcs.reset(); BadgePraise.reset();
    }
    public static void forget(Set<UUID> ids) {
        VIEWS.keySet().removeAll(ids);
        VIEWS.values().forEach(views -> views.keySet().removeAll(ids));
        if (budget != null) budget.forget(ids);
        BadgeArcs.forget(ids); BadgePraise.forget(ids);
    }

    /** Move a directed affinity by a badge reaction without ever passing the guard rails (a change that points back toward 0 is always allowed). */
    public static void nudge(YukkuriWorldData world, UUID from, UUID to, int delta) {
        int now = world.affinity(from, to);
        if (delta < 0 && now + delta < FLOOR) delta = Math.min(0, FLOOR - now);
        if (delta > 0 && now + delta > CEILING) delta = Math.max(0, CEILING - now);
        if (delta != 0) world.relate(from, to, delta);
    }

    public static Player ownerWithin(ServerLevel level, YukkuriEntity pet, double radius) {
        var id = pet.pet().owner();
        if (id == null) return null;
        var p = level.getPlayerByUUID(id);
        return p != null && p.isAlive() && !p.isSpectator() && p.distanceToSqr(pet) <= radius * radius ? p : null;
    }

    /** Called every 2 seconds for each individual (PetLife.tickPerformance): only newly visible badge-holders produce a sighting. */
    public static void scan(YukkuriEntity o) {
        if (!enabled() || !(o.level() instanceof ServerLevel level) || o.profile().dangerToYukkuri() || !o.profile().petable()) return;
        long now = level.getGameTime(); clock = now;
        if (!o.pet().calm() || !WildEventData.get(level).opportunitySlot(o.getUUID())) return;
        var views = VIEWS.computeIfAbsent(o.getUUID(), id -> new HashMap<>());
        views.values().removeIf(v -> now - v.last > FORGET_VIEW_TICKS);
        if (VIEWS.size() > 256) VIEWS.entrySet().removeIf(e -> e.getValue().isEmpty() && level.getEntity(e.getKey()) == null);
        int mine = visibleRank(o).id();
        var ledger = o.pet().badgeLedger();
        List<YukkuriEntity> seen = new ArrayList<>();
        for (var y : level.getEntitiesOfClass(YukkuriEntity.class, o.getBoundingBox().inflate(SCAN_RADIUS, 3, SCAN_RADIUS), peer -> peer != o && peer.isAlive() && !peer.isRemoved()
                && !peer.isPassenger() && peer.profile().petable() && !peer.life().isSleeping()
                && !peer.outing().onEscortLead())) {
            if (!Senses.sees(o, y)) continue;
            int theirs = visibleRank(y).id();
            var known = ledger.get(y.getUUID(), now);
            // Relevant: a badge to notice, a badge of my own to show off, or a badge I remember that is gone.
            if (theirs > 0 || o.pet().isPet() && mine > 0 || known != null && known.lastGrade() > theirs) seen.add(y);
        }
        var viewer = level.getNearestPlayer(o, AUDIENCE_RADIUS);
        for (var y : seen) {
            var v = views.get(y.getUUID());
            int grade = visibleRank(y).id();
            if (v == null || v.grade != grade) {
                v = new View(now, grade);
                views.put(y.getUUID(), v);
            }
            v.last = now;
            if (!v.reported && (o.distanceToSqr(y) <= NEAR_SIGHT_SQR || now - v.since >= DWELL_TICKS)) {
                v.reported = true;
                boolean busy = sighted(level, o, y, viewer, seen, now, true);
                v.nextRoll = now + (busy ? 80 : ROLL_EVERY);
            }
            else if (v.reported && now >= v.nextRoll) {
                boolean busy = sighted(level, o, y, viewer, seen, now, false);
                v.nextRoll = now + (busy ? 80 : ROLL_EVERY + o.getRandom().nextInt(100));
            }
        }
    }

    /** While a peer holds an offerable bite, hungry onlookers can ask for it as they become available. */
    public static boolean mealSeen(YukkuriEntity subject) {
        if (!enabled() || !(subject.level() instanceof ServerLevel level)
                || subject.profile().dangerToYukkuri() || !subject.profile().petable()
                || subject.isLeashed() || !subject.family().canEatIndependently()) return false;
        long now = level.getGameTime(); clock = now;
        var viewer = level.getNearestPlayer(subject, AUDIENCE_RADIUS);
        for (var o : level.getEntitiesOfClass(YukkuriEntity.class, subject.getBoundingBox().inflate(SCAN_RADIUS, 3, SCAN_RADIUS), peer -> peer != subject && peer.isAlive()
                && !peer.isRemoved() && !peer.isPassenger() && peer.profile().petable() && !peer.profile().dangerToYukkuri() && !peer.life().isSleeping()
                && BadgeArcPolicy.begs(peer.life().nutrition(), Sweets.is(subject.life().mouth())))) {
            if (!Senses.sees(o, subject) || BadgeArcs.check(level, Arc.BEG_BITE, o, subject, viewer, null) != null) continue;
            sighted(level, o, subject, viewer, List.of(subject), now, false, true);
            if (subject.life().mealTicks() == 0) return true; // the admitted pair now owns the carried serving
        }
        return false;
    }

    private static boolean sighted(ServerLevel level, YukkuriEntity o, YukkuriEntity s, Player viewer, List<YukkuriEntity> seen, long now, boolean edge) {
        return sighted(level, o, s, viewer, seen, now, edge, false);
    }

    private static boolean sighted(ServerLevel level, YukkuriEntity o, YukkuriEntity s, Player viewer, List<YukkuriEntity> seen, long now, boolean edge, boolean meal) {
        var ledger = o.pet().badgeLedger();
        int grade = visibleRank(s).id();
        BadgeLedger.Sighting sight;
        if (edge) sight = ledger.note(s.getUUID(), grade, now);
        else { var e = ledger.ensure(s.getUUID(), grade, now); sight = new BadgeLedger.Sighting(e, false, false, false, e.lastGrade()); }
        var entry = sight.entry();
        var observer = observer(o, seen);
        var subject = subject(level, o, s, viewer);
        var personality = o.life().personality();
        var bond = personality.relation(s.getUUID());
        double esteem = SocialDisposition.selfEsteem(o);
        double wariness = SocialDisposition.wariness(o, bond);
        var relation = new BadgeArcPolicy.Relation(bond.closeness(), wariness, SocialDisposition.confidence(esteem),
                SocialDisposition.insistence(personality, esteem, wariness, bond), Bonds.careKin(o, s),
                sight.first(), sight.changed(), sight.lapsed(), entry.sinceArc(now) < 24000L, entry.flags(), entry.seenCount());
        var group = o.settlement().group();
        var context = new BadgeArcPolicy.Context(viewer != null, Rumours.strength(group, Rumours.WARY_HUMAN, now) > 0, Rumours.strength(group, Rumours.BADGE_FED, now) > 0,
                snatchEnabled(), homeClaimEnabled());
        BadgeArcPolicy.Choice choice;
        if (!meal) {
            double roll = o.getRandom().nextDouble();
            choice = BadgeArcPolicy.choose(observer, subject, relation, context, roll);
            GameplayLog.limited(o, "badge", "sight." + s.getUUID(), 100,
                    "badge sight subject={} grade={} first={} esteem={} wariness={} closeness={} roll={} choice={}",
                    s.getUUID(), grade, sight.first(), esteem, wariness, bond.closeness(), roll,
                    choice.silent() ? "silent" : choice.arc().id);
        }
        else {
            double chance = BadgeArcPolicy.begBiteChance(observer, subject, relation, Sweets.is(s.life().mouth()));
            if (chance == 0) return false;
            double roll = o.getRandom().nextDouble();
            GameplayLog.limited(o, "badge", "bite." + s.getUUID(), 100,
                    "badge bite subject={} grade={} nutrition={} esteem={} wariness={} closeness={} chance={} roll={}",
                    s.getUUID(), grade, observer.nutrition(), esteem, wariness, bond.closeness(), chance, roll);
            if (roll >= chance) return false;
            choice = new BadgeArcPolicy.Choice(Arc.BEG_BITE, "");
        }
        if (choice.silent()) { glance(o, s, edge && (sight.first() || sight.changed())); return false; }
        var arc = choice.arc();
        UUID viewerId = viewer == null ? null : viewer.getUUID();
        // Begging acts on a real bite. Its existing pair memory and the held meal govern repeats.
        if (arc != Arc.BEG_BITE) {
            var verdict = budget().check(viewerId, arc.cost, o.getUUID(), s.getUUID());
            if (verdict != BadgeBudget.Verdict.OK) {
                GameplayLog.limited(o, "badge", "budget." + arc.id, 100, "badge arc deferred arc={} reason={}", arc.id, verdict);
                glance(o, s, edge);
                return verdict == BadgeBudget.Verdict.TARGET_COOLDOWN;
            }
        }
        YukkuriEntity extra = extraFor(level, arc, o, s);
        var scene = BadgeArcs.start(level, arc, choice.variant(), o, s, viewer, extra);
        if (scene == null) { glance(o, s, edge); return true; }
        if (arc != Arc.BEG_BITE) budget().commit(viewerId, arc.cost, o.getUUID(), s.getUUID());
        if (arc != Arc.BEG_BITE) ledger.arc(s.getUUID(), arc.id, now);
        return false;
    }

    private static void glance(YukkuriEntity o, YukkuriEntity s, boolean worthIt) {
        if (worthIt && budget().microAllowed(o.getUUID())) o.pet().glanceAt(s, 30);
    }

    private static YukkuriEntity extraFor(ServerLevel level, Arc arc, YukkuriEntity o, YukkuriEntity s) {
        if (arc != Arc.GLANCE && arc != Arc.ELDER_WARN) return null;
        if (arc == Arc.GLANCE && o.family().adult()) return null;
        var candidates = level.getEntitiesOfClass(YukkuriEntity.class, o.getBoundingBox().inflate(SCAN_RADIUS, 3, SCAN_RADIUS),
                p -> p != o && p != s && p.isAlive() && !p.isRemoved() && !p.isPassenger() && !p.life().isSleeping()
                        && Senses.sees(o, p)
                        && (arc == Arc.GLANCE ? WildEvents.childOf(p, o) && p.status().identity().free() : WildEvents.childOf(o, p)));
        return candidates.isEmpty() ? null : candidates.getFirst();
    }

    static BadgeArcPolicy.Observer observer(YukkuriEntity o, List<YukkuriEntity> around) {
        var group = o.settlement().group();
        boolean childNear = around.stream().anyMatch(y -> WildEvents.childOf(o, y));
        boolean elder = o.family().adult() && (group != null && o.getUUID().equals(group.leader) || childNear);
        return new BadgeArcPolicy.Observer(o.pet().isPet(), !o.family().adult(), elder, childNear, o.life().personality().temperament(),
                Math.round(o.life().nutrition()), visibleRank(o).id(),
                Math.round(o.getBbWidth() * 100));
    }

    static BadgeArcPolicy.Subject subject(ServerLevel level, YukkuriEntity o, YukkuriEntity s, Player viewer) {
        boolean pet = s.pet().isPet();
        boolean eating = s.life().canOfferMeal();
        boolean ownerNear = ownerWithin(level, s, 12) != null;
        boolean ownerOnScene = ownerWithin(level, s, 24) != null;
        boolean trusted = false;
        if (viewer != null && WildEvents.playerNear(o, viewer) && viewer.distanceToSqr(o) <= 100) trusted = WildEvents.canAdopt(o, viewer);
        var home = s.life().home();
        boolean homeNear = pet && home != null && !s.life().naturalHome() && home.dimension().equals(level.dimension()) && home.pos().distSqr(o.blockPosition()) <= 36;
        return new BadgeArcPolicy.Subject(visibleRank(s).id(), pet, eating, ownerNear, trusted, homeNear, pet && !ownerNear && ownerOnScene,
                s.life().hasAccessory(), Math.round(s.getBbWidth() * 100));
    }

    /** A deliberate greeting between two individuals (YukkuriSocial): always a silent record; only a budgeted one-liner is performed.
     *  True when a badge reaction replaced the ordinary greeting. */
    public static boolean greeting(YukkuriEntity o, YukkuriEntity peer) {
        if (!enabled() || !(o.level() instanceof ServerLevel level) || !o.pet().calm()
                || !peer.isAlive() || peer.pet().busy() || peer.life().isSleeping()) return false;
        int mine = visibleRank(o).id(), theirs = visibleRank(peer).id();
        if (mine == 0 && theirs == 0) return false;
        long now = level.getGameTime(); clock = now;
        var ledger = o.pet().badgeLedger();
        ledger.note(peer.getUUID(), theirs, now);
        var viewer = level.getNearestPlayer(o, AUDIENCE_RADIUS);
        UUID viewerId = viewer == null ? null : viewer.getUUID();
        if (budget().check(viewerId, 1, o.getUUID(), peer.getUUID()) != BadgeBudget.Verdict.OK) return false;
        var personality = o.life().personality();
        var relation = personality.relation(peer.getUUID());
        double esteem = SocialDisposition.selfEsteem(o);
        double wariness = SocialDisposition.wariness(o, relation);
        if (wariness >= .5) return false; // the ordinary greeting owns the wary response
        double insistence = SocialDisposition.insistence(personality, esteem, wariness, relation);
        boolean antagonistic = insistence >= .2 && !Bonds.careKin(o, peer);
        int flag = 0;
        if (theirs > mine) {
            flag = antagonistic ? BadgeLedger.ENVIED : BadgeLedger.ADMIRED;
            PetScenes.act(o, antagonistic ? "ignore" : "beg", antagonistic ? "envy" : "open_smile",
                    antagonistic ? "badge_envy" : "badge_admire", 80, peer);
        } else if (mine > theirs && antagonistic) PetScenes.act(o, "proud", "smug", "badge_proud", 80, peer);
        else PetScenes.act(o, mine > theirs ? "bow" : "greet", "closed_smile", "peer_badge_greet", 80, peer);
        nudge(YukkuriWorldData.get(level), o.getUUID(), peer.getUUID(), antagonistic && mine != theirs ? -1 : 1);
        if (antagonistic && mine != theirs) o.life().deferSocial(200);
        budget().commit(viewerId, 1, o.getUUID(), peer.getUUID());
        ledger.arc(peer.getUUID(), "greeting", now);
        if (flag != 0) ledger.flag(peer.getUUID(), flag, now);
        GameplayLog.event(o, "badge", "badge greeting subject={} grades={}->{} esteem={} wariness={} closeness={} flag={}",
                peer.getUUID(), mine, theirs, esteem, wariness, relation.closeness(), flag);
        return true;
    }

    /** Command / test entry: why an arc could not start (null = it was started). Bypasses the roll and the budget, never the safety checks. */
    public static String force(ServerLevel level, Arc arc, YukkuriEntity o, YukkuriEntity s, Player viewer) {
        clock = level.getGameTime();
        String why = BadgeArcs.check(level, arc, o, s, viewer, null);
        if (why != null) return why;
        var scene = BadgeArcs.start(level, arc, arc == Arc.PITY ? "pity" : arc == Arc.ELDER_WARN ? "warn" : "", o, s, viewer, null);
        if (scene == null) return "start_refused";
        if (arc != Arc.BEG_BITE) {
            o.pet().badgeLedger().ensure(s.getUUID(), visibleRank(s).id(), clock);
            o.pet().badgeLedger().arc(s.getUUID(), arc.id, clock);
        }
        return null;
    }

    /** Budget lines for the admin command. */
    public static List<String> status(ServerLevel level, Player viewer) {
        clock = level.getGameTime();
        var b = budget(); var st = b.settings();
        List<String> lines = new ArrayList<>();
        lines.add(String.format("tokens near you %.2f/%d (+1 per %d ticks), far from players %.2f/%d (+1 per %d)", b.tokens(viewer == null ? null : viewer.getUUID()), st.capacity(),
                st.refillTicks(), b.tokens(null), st.worldCapacity(), st.worldRefillTicks()));
        lines.add("observer " + st.observerCooldown() + ", pair " + st.pairCooldown() + ", target " + st.targetCooldown() + " (max " + st.targetPerDay() + "/day) ticks");
        return lines;
    }

    /** The witness's community (if any) hears about a settled arc. */
    static void spread(ServerLevel level, YukkuriEntity witness, int kind, UUID subject, int strength) {
        var group = witness.settlement().group();
        if (group == null) return;
        Rumours.add(SettlementData.get(level), group, kind, subject, strength, level.getGameTime());
    }
}
