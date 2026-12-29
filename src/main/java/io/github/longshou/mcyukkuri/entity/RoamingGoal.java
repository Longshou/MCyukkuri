package io.github.longshou.mcyukkuri.entity;

import io.github.longshou.mcyukkuri.body.RemainsRot;
import io.github.longshou.mcyukkuri.family.FamilyLife.Leash;
import io.github.longshou.mcyukkuri.family.FamilyLife.Stage;
import io.github.longshou.mcyukkuri.human.Custody;
import io.github.longshou.mcyukkuri.human.HumanNpc;
import io.github.longshou.mcyukkuri.human.TownMarkers;
import io.github.longshou.mcyukkuri.life.BehaviorContinuity;
import io.github.longshou.mcyukkuri.life.NeedDesire;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.TravelRange;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.perception.Sight;
import io.github.longshou.mcyukkuri.pet.exam.ExamSession;
import io.github.longshou.mcyukkuri.pet.PetScenes;
import io.github.longshou.mcyukkuri.pet.BadgeGrade;
import io.github.longshou.mcyukkuri.pet.rules.HouseRule;
import io.github.longshou.mcyukkuri.pet.rules.RulesMath.Choice;
import io.github.longshou.mcyukkuri.play.PlayBlock;
import io.github.longshou.mcyukkuri.play.PlayBlockEntity;
import io.github.longshou.mcyukkuri.play.PlayLife;
import io.github.longshou.mcyukkuri.play.PlayWant;
import io.github.longshou.mcyukkuri.settlement.ShelterBlock;
import io.github.longshou.mcyukkuri.settlement.StreetDraw;
import io.github.longshou.mcyukkuri.settlement.VillageStrays;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.Identity;
import io.github.longshou.mcyukkuri.status.WeatherReaction;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.ExecutorGate.Step;
import io.github.longshou.mcyukkuri.intent.Tier;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.EnumSet;
import java.util.Comparator;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.util.LandRandomPos;
import net.minecraft.world.phys.Vec3;

/** Ordinary idle walking around a home, family or companion. */
public final class RoamingGoal extends Goal {
    // One minute between optional stops leaves ordinary strolls time to take the animal elsewhere.
    private static final int PLAZA_INTERVAL = 1200;
    private static final int PLAYGROUND_INTERVAL = 200;
    private static final int PLAYGROUND_SCAN = 24;
    private static final int PATH_PROBES = 4;
    private final YukkuriEntity animal;
    private BlockPos origin, destination;
    private BlockPos yard;
    private Choice yardChoice;
    /** Runtime only (a reload falls back to the home anchor): the street spell's end, and when a new one may start. */
    private long streetUntil, streetBlockedUntil, streetFrom;
    private int streetStrolls, streetMisses;
    /** Why the last stroll choice found nothing: no point, refused site, anchor rule, dry/rain, no route. */
    private int[] refusals = new int[5];
    /** Where this stroll is drawn to instead of the home (the village heart in a spell, or a food holder), and how far it strolls there. */
    private BlockPos draw;
    /** The family anchor and comfort band of a dependent young this stroll orbits, else null. */
    private Leash leash;
    /** The unweaned young or near-term mate this adult's own stroll orbits instead of the home stand, else null ({@code FamilyLife.strollAnchor}). */
    private BlockPos nurseAnchor;
    private int radius, homeRadius, elapsed, drawRadius;
    /** {@code nextWalk}: no stroll of any kind before it. {@code nextIdle}: the rest after a plain stroll, which only the next plain one waits for. */
    private long nextWalk, nextIdle, nextPlaza, nextPlayground, nextPlazaNotice;
    private TownMarkers.BadgePlaza plaza;
    private PlayBlockEntity playground;
    private int plazaPause;
    /** The stop is a stray's look from the ring outside the paving, not a pet's visit to a bench stand. */
    private boolean browsing;
    /** Until this tick the stray stands on the ring stand it reached: it still holds a place at the ring through its pause. */
    private long ringPauseUntil;
    /** What drew the stray to the ring was its envy (hungry and friendly), not its cockiness: it looks wistfully, it does not sneer. */
    private boolean browsingEnvy;
    /** What the stroll is for: "idle" for the plain Goal, else the intent of the destination it was begun for. */
    private String purpose = "idle";
    private boolean active;
    private String result = "none";
    private Vec3 progressPosition;
    private BlockPos detour;
    private int stuckTicks, detourTicks;
    /** The stroll stands aside for another ({@link Encounter}), which drops the route in hand: it is asked for again afterwards. */
    private boolean gaveWay;

    public RoamingGoal(YukkuriEntity animal) {
        this.animal = animal;
        setFlags(EnumSet.of(Flag.MOVE));
    }
    public boolean walkingToPlayground() { return active && playground != null; }
    /** Walking to the ring outside a plaza, or standing there through the pause: the state that takes one of its stray places. */
    public boolean atPlazaRing() { return browsing && plaza != null || animal.level().getGameTime() < ringPauseUntil; }
    public String activity() { return active ? Behaviors.ROAM : null; }
    public String describe() {
        return "active=" + active + " " + animal.expedition().describe()
                + " normalRadius=" + TravelRange.stroll(animal) + " radius=" + radius + " leash=" + leash
                + " result=" + result + " origin=" + origin + " destination=" + destination + " detour=" + detour + " stuckTicks=" + stuckTicks;
    }
    private boolean available() {
        return animal.isAlive() && !animal.inert() && !animal.isPassenger() && animal.childhood().canLearn()
                && !animal.pet().care().walk().onOwnerLead() && !animal.outing().onOuting() &&!ExamSession.running(animal)
                && (!animal.profile().houseBody() || animal.house().homeless())
                && !animal.life().hasUrgentNeed() && !animal.life().isSleeping() && !animal.life().groggyScoldPending() && !animal.body().weak()
                && !animal.family().active() && !animal.family().holdingSpot() && !animal.isCommandPlaying() && !animal.operations().active()
                && !performing()
                && !BehaviorContinuity.emergency(animal) && outsideFoundShelter(animal.blockPosition());
    }
    /** A joy jump or a sumo bout's end pose plays out before the next stroll starts. */
    private boolean performing() {
        var action = animal.reactionAction();
        if (action != null && (animal.reactionEntry().startsWith("joy.explore_return")
                || animal.reactionEntry().startsWith("fear.explore_family_watch"))) return true;
        return action == YukkuriAction.JOY_JUMP || action != null && action.sumoEnd();
    }
    private boolean outsideFoundShelter(BlockPos pos) { return ShelterBlock.foundInterior(animal.level(), pos) == null; }
    /** No stroll, plain or to a destination, goes off from those the body still has a line to say to. Concrete destinations compete through DestinationGoal. */
    @Override public boolean canUse() {
        return !active && animal.level().getGameTime() >= Math.max(nextWalk, nextIdle) && !animal.hasDelayedLine() && available();
    }

    private Desire offer(String purpose, BlockPos at, double score) {
        return Desire.offer("roam", purpose, at, score, 0, Tier.ORDINARY,
                () -> purpose.equals("growth") ? animal.subspecies().nearbySpaceSignature()
                        : List.of(animal.blockPosition(), at, animal.level().getBlockState(at)),
                () -> "destination=" + at.toShortString());
    }

    public List<Desire> offers() {
        if (!available()) return List.of();
        var held = animal.drive().held();
        if (active && held != null && held.desire().domain().equals("roam")) return List.of(held.desire());
        var out = new ArrayList<Desire>();
        var space = animal.subspecies().expansionDestination();
        if (space != null) out.add(offer("growth", space, 42));
        var level = (ServerLevel)animal.level();
        long now = level.getGameTime();
        if (now < nextWalk || animal.settlement().underway() || animal.hasDelayedLine()) return out;
        var p = animal.life().personality();
        var origin = animal.blockPosition();
        var leash = animal.family().roamingLeash();
        var nurse = animal.family().strollAnchor();
        boolean band = animal.habitat().roaming();
        var anchor = band ? animal.settlement().group().center : nurse != null ? nurse
                : leash != null ? leash.anchor() : animal.life().homeStand();
        int range = band ? 12 : nurse != null ? TravelRange.nurseRadius(animal)
                : leash != null ? leash.far() : TravelRange.stroll(animal);
        boolean outside = anchor != null && origin.distSqr(anchor) > range * range;
        if (outside && !animal.danger().homeEvacuated() && (leash != null || !animal.life().fliesHome(anchor)))
            out.add(offer(band ? "camp" : "home", anchor, NeedDesire.homeward(p.attachment())));
        if (animal.family().adult() && animal.danger().scoutDue() && p.boldness() >= 45) {
            var scoutAnchor = io.github.longshou.mcyukkuri.settlement.HomeGround.anchor(animal);
            if (scoutAnchor != null && origin.distSqr(scoutAnchor) > 100) out.add(offer("scout_home", scoutAnchor, 36 + .2 * p.boldness()));
        }
        if (animal.family().stage() == Stage.BABY) return out;
        if (!outside && leash == null) {
            var companion = companionSpot();
            if (companion != null) out.add(offer("companion", companion, .2 * p.attachment()));
            if (animal.family().singleAdult()) {
                var suit = singleSuitSpot();
                if (suit != null) out.add(offer("companion", suit.pos(), suit.score()));
            }
        }
        if (leash == null && !band && nurse == null && now >= streetBlockedUntil && VillageStrays.walksStreet(animal)) {
            double daylight = StreetDraw.daylight(level.getDayTime());
            if (daylight > 0) {
                var holder = VillageStrays.holder(animal, animal.life().foodNoticeRange());
                if (holder != null) out.add(offer("holder", holder.blockPosition(), 18 + .15 * p.boldness()));
                var heart = VillageStrays.heart(animal);
                if (heart != null && !animal.life().avoidsField(heart)) out.add(offer("street", heart,
                        onStreetSpell() ? 24 : 10 + .1 * p.boldness()));
            }
        }
        if (!outside && now >= nextPlaza && TownMarkers.plazaLeisure(level)
                && (plazaReady() || VillageStrays.browsesPlaza(animal))) {
            var site = TownMarkers.badgePlaza(level, animal, TravelRange.stroll(animal));
            if (site != null && !site.paving().contains(animal.position()) && (plazaReady()
                    || !site.badged().isEmpty() && site.strayRoom(level, animal)))
                out.add(offer("plaza", site.marker().blockPosition(),
                        16 + .1 * (animal.dailyLife().boredom() + p.friendliness()) + 8 * p.temperament().cocky()));
        }
        if (canWalkToPlayground()) {
            var play = visiblePlayground(PLAYGROUND_SCAN);
            if (play != null) out.add(offer("playground", play.facility().getBlockPos(), 22 + .25 * animal.dailyLife().boredom()));
        }
        return out;
    }

    public boolean begin(Desire choice) {
        if (!plan(choice)) return false;
        depart("growth".equals(choice.intentId()));
        return true;
    }

    private boolean plan(Desire choice) {
        long now = animal.level().getGameTime();
        purpose = choice == null ? "idle" : choice.intentId();
        BlockPos aim = choice == null ? null : (BlockPos) choice.target();
        nextWalk = now + 80 + animal.getRandom().nextInt(80);
        origin = animal.blockPosition().immutable();
        radius = TravelRange.stroll(animal);
        plaza = null; playground = null; browsing = false; ringPauseUntil = 0;
        elapsed = 0;
        // A dependent young strolls around its family anchor in its comfort band; a street draw never takes it away from kin.
        leash = animal.settlement().underway() ? null : animal.family().roamingLeash();
        if (leash != null) {
            radius = leash.far();
            animal.family().tetherEdge(leash);
        }
        // A parent of unweaned young strolls around the nearest one, and one whose mate is about to give birth around her (never the
        // home stand, which it may have left on its own nurse errand); other adults with a home stroll around it outside migration.
        nurseAnchor = animal.family().strollAnchor();
        homeRadius = nurseAnchor != null ? TravelRange.nurseRadius(animal) : radius;
        draw = null;
        if (streetUntil > 0 && (now >= streetUntil || !VillageStrays.walksStreet(animal) || StreetDraw.daylight(animal.level().getDayTime()) == 0))
            endSpell(now, "expired");
        if (purpose.equals("street") || purpose.equals("holder")) {
            if (!drawToStreet(now, aim, purpose.equals("holder"))) return false;
            homeRadius = drawRadius;
        }
        if (purpose.equals("companion") && !singleSuitNear(aim) && animal.getRandom().nextInt(100) >= animal.life().personality().attachment()) return false;
        destination = purpose.equals("growth") || purpose.equals("scout_home") ? aim : choose(purpose, aim);
        if (destination == null && draw != null) {
            // One refused stroll is a bad draw of random points (water, fences, a rise): wait for the next. Three in a row
            // is no walkable way toward the aim: drop it for a while instead of standing pinned or walking back to the burrow.
            GameplayLog.limited(animal, "move", "street_refused", 200, "street stroll refused origin={} aim={} misses={} refused(noPoint,site,anchor,wet,route)={}",
                    origin, draw, streetMisses + 1, java.util.Arrays.toString(refusals));
            if (++streetMisses < StreetDraw.MISSES) return false;
            endSpell(now, "no_route");
            streetBlockedUntil = now + StreetDraw.BLOCKED_TICKS;
            draw = null;
            return false;
        }
        if (destination != null) streetMisses = 0;
        yard = animal.life().homeStand();
        yardChoice = null;
        if (yard != null && (!insideYard(animal.position()) || !animal.pet().conscience().binds(HouseRule.NO_LEAVING_YARD))) yard = null;
        if (yard != null && destination != null && !insideYard(Vec3.atBottomCenterOf(destination))) {
            chooseYard();
            if (yardChoice == Choice.WAIT) return false;
            if (yardChoice == Choice.HOLD) {
                var center = Vec3.atBottomCenterOf(yard);
                var direction = Vec3.atBottomCenterOf(destination).subtract(center).multiply(1, 0, 1).normalize();
                var edge = BlockPos.containing(center.add(direction.scale(7))).atY(destination.getY());
                if (animal.getRandom().nextInt(4) == 0 && animal.life().dryStand(edge) && animal.life().reachable(edge, false)
                        && animal.family().allowsIdleWalk(Vec3.atBottomCenterOf(edge)) && outsideFoundShelter(edge)) {
                    destination = edge;
                    plaza = null;
                }
                else { hesitate(); return false; }
            }
        }
        result = destination == null ? "no_reachable_destination" : "planned";
        if (destination != null && draw != null && streetUntil > 0) streetStrolls++;
        return destination != null;
    }
    /** Whether a street spell is running (read by the food search, which pulls a starving stray toward the heart). */
    public boolean onStreetSpell() { return streetUntil > animal.level().getGameTime(); }
    private void endSpell(long now, String reason) {
        if (streetUntil == 0) return;
        streetUntil = 0;
        GameplayLog.event(animal, "move", "street spell end reason={} ticks={} strolls={} nutrition={}", reason, now - streetFrom,
                streetStrolls, animal.life().nutrition());
    }
    /**
     * A village stray in daylight is drawn to the street at every stroll start: a food holder it would react to (chance by hunger and
     * nerve) first, else the village bell while a spell lasts. A spell starts with chance {@link StreetDraw#chance} and ends at dusk,
     * in rain or cold, on a scold, or when the body stops being a free rooted stray (adopted, picked up, hurt, with young).
     */
    private boolean drawToStreet(long now, BlockPos aim, boolean toHolder) {
        draw = null;
        double daylight = StreetDraw.daylight(animal.level().getDayTime());
        var life = animal.life();
        var traits = life.personality();
        float nutrition = life.nutrition();
        if (toHolder) {
            if (animal.getRandom().nextDouble() >= StreetDraw.holderChance(nutrition, traits.boldness(), daylight)) return false;
            draw = aim;
            drawRadius = StreetDraw.HOLDER_RADIUS;
            GameplayLog.limited(animal, "move", "street_holder", 600, "drawn to a food holder at={} nutrition={}", aim, nutrition);
            return true;
        }
        boolean starting = streetUntil == 0;
        double p = StreetDraw.chance(nutrition, traits.boldness(), traits.friendliness(), daylight);
        if (starting && animal.getRandom().nextDouble() >= p) return false;
        var heart = aim;
        if (starting) {
            int ticks = StreetDraw.ticks(nutrition);
            streetUntil = now + ticks;
            streetFrom = now;
            streetStrolls = 0;
            GameplayLog.event(animal, "move", "street spell start aim={} p={} ticks={} nutrition={} boldness={} friendliness={}",
                    heart, Math.round(p * 100) / 100.0, ticks, nutrition, traits.boldness(), traits.friendliness());
        }
        draw = heart.atY(animal.getBlockY());
        drawRadius = radius;
        return true;
    }
    private record SuitSpot(BlockPos pos, double score) {}
    private SuitSpot singleSuitSpot() {
        return animal.level().getEntitiesOfClass(YukkuriEntity.class,
                        animal.getBoundingBox().inflate(io.github.longshou.mcyukkuri.family.PairingWish.STAY_NEAR_RANGE),
                        peer -> peer != animal && peer.isAlive() && !peer.isInWaterOrBubble() && !peer.isPassenger()
                                && peer.status().marks().dirt() < 2
                                && io.github.longshou.mcyukkuri.perception.Senses.sees(animal, peer))
                .stream()
                .map(peer -> new SuitSpot(peer.blockPosition(), animal.family().singleStayScore(peer)))
                .filter(s -> s.score() > 0)
                .max(Comparator.comparingDouble(SuitSpot::score))
                .orElse(null);
    }
    private boolean singleSuitNear(BlockPos aim) {
        if (aim == null || !animal.family().singleAdult()) return false;
        return animal.level().getEntitiesOfClass(YukkuriEntity.class,
                        animal.getBoundingBox().inflate(io.github.longshou.mcyukkuri.family.PairingWish.STAY_NEAR_RANGE),
                        peer -> peer != animal && peer.isAlive() && peer.blockPosition().distSqr(aim) <= 4
                                && peer.status().marks().dirt() < 2
                                && io.github.longshou.mcyukkuri.perception.Senses.sees(animal, peer)
                                && animal.family().singleStayScore(peer) > 0)
                .stream().findAny().isPresent();
    }
    /**
     * An attached individual (with probability attachment/100) strolls near its mate, else the most trusted friend it sees
     * within 16 (a faltering friend ranks before trust), so companions stay within sight of each other instead of drifting apart.
     */
    private BlockPos companionSpot() {
        var p = animal.life().personality();
        if (animal.family().partner() != null && animal.level() instanceof ServerLevel level
                && level.getEntity(animal.family().partner()) instanceof YukkuriEntity mate && mate.isAlive()
                && !mate.isInWaterOrBubble() && !mate.isPassenger()
                && Senses.sees(animal, mate) && animal.life().canRecognize(mate) && animal.distanceToSqr(mate) <= 576) return mate.blockPosition();
        return animal.level().getEntitiesOfClass(YukkuriEntity.class, animal.getBoundingBox().inflate(16), peer -> peer != animal
                && peer.isAlive() && !peer.isInWaterOrBubble() && !peer.isPassenger()
                && Senses.sees(animal, peer) && animal.life().canRecognize(peer)
                && p.trust(peer.getUUID()) > 0).stream()
                .max(Comparator.comparing((YukkuriEntity peer) -> peer.life().faltering())
                        .thenComparingInt(peer -> p.trust(peer.getUUID())))
                .map(YukkuriEntity::blockPosition).orElse(null);
    }
    /** The reeking bodies around this walk choice with what the walker bears of each, gathered once per choice (not per candidate cell). */
    private List<RemainsRot.Source> smells = List.of();
    /** A spot where the smell is more than it bears (kin and mourners bear more beside a body); a walk never ends there. */
    private boolean reeksAt(Vec3 at) { return RemainsRot.worst(smells, at) != null; }
    private BlockPos choose(String purpose, BlockPos aim) {
        boolean baby = animal.family().stage() == Stage.BABY;
        var home = baby ? animal.life().homeStand() : null;
        var shelter = baby ? animal.habitat().shelter() : null;
        boolean preferInside = baby && home != null && animal.getRandom().nextInt(5) != 0;
        boolean band = animal.habitat().roaming();
        if (band) homeRadius = 12;
        BlockPos anchor = band ? animal.settlement().group().center
                : baby || animal.settlement().underway() ? null
                : nurseAnchor != null ? nurseAnchor
                : leash != null ? leash.anchor() : draw != null ? draw : animal.life().homeStand();
        // Already outside the home range: head back toward the home instead of choosing another point out there.
        boolean outside = anchor != null && origin.distSqr(anchor) > homeRadius * homeRadius;
        int paths = 0;
        BlockPos companion = purpose.equals("companion") ? aim : null;
        var allowed = animal.life().quietSites(origin, radius);
        refusals = new int[5];
        // A playground walk steps up to 12 blocks toward its goal, so gather at least that far.
        smells = RemainsRot.sources(animal, animal.position(), Math.max(radius, 16));
        if (purpose.equals("plaza") && animal.level() instanceof ServerLevel level && plazaReady()
                && TownMarkers.plazaLeisure(level)) {
            var site = TownMarkers.badgePlaza(level, animal, radius);
            if (site != null && aim.equals(site.marker().blockPosition())) {
                var peer = site.company(animal).stream().max(Comparator.comparingInt(
                        y -> animal.life().personality().trust(y.getUUID()))).orElse(null);
                var personality = animal.life().personality();
                var bond = personality.relation(peer == null ? null : peer.getUUID());
                double wary = SocialDisposition.wariness(animal, bond);
                double company = peer == null ? 0 : .15 + .20 * SocialDisposition.ramp(bond.closeness(), 0, 20);
                double leisure = (animal.dailyLife().boredom() + personality.friendliness()) / 200.0;
                double chance = (.10 + .45 * leisure + company) * (1 - wary);
                double roll = animal.getRandom().nextDouble();
                GameplayLog.limited(animal, "badge", "plaza_roll", 200, "plaza visit weighed chance={} roll={} company={} wary={}", chance, roll, company, wary);
                if (roll < chance) {
                    nextPlaza = level.getGameTime() + PLAZA_INTERVAL;
                    Predicate<BlockPos> local = pos -> allowed.test(pos) && origin.distSqr(pos) <= radius * radius
                            && (anchor == null || pos.distSqr(anchor) <= homeRadius * homeRadius)
                            && animal.family().allowsIdleWalk(Vec3.atBottomCenterOf(pos)) && outsideFoundShelter(pos)
                            && animal.life().dryStand(pos) && !reeksAt(Vec3.atBottomCenterOf(pos));
                    // Half of the ordinary path budget stays available to the rest of the walk choices.
                    for (var pos : site.stands(level, animal, 1).filter(local).limit(PATH_PROBES / 2).toList()) {
                        paths++;
                        if (!animal.life().reachableAndBack(pos)) continue;
                        plaza = site;
                        plazaPause = TownMarkers.plazaPause(wary);
                        return pos;
                    }
                }
            }
        }
        if (purpose.equals("plaza")) return browseRing(allowed, anchor);
        if (purpose.equals("playground")) return playgroundWalk(allowed, aim);
        if (outside && purpose.equals("idle") && !baby) return null;
        for (int attempt = 0; attempt < 16; attempt++) {
            // Every way refused brings the next look nearer: one fenced in strolls about its yard, it does not stand there for the ground outside.
            Vec3 point = outside ? LandRandomPos.getPosTowards(animal, radius, 3, Vec3.atBottomCenterOf(anchor))
                    : companion == null ? LandRandomPos.getPos(animal, Math.max(1, radius / (1 + refusals[4])), 3)
                    : LandRandomPos.getPosTowards(animal, radius, 3, Vec3.atBottomCenterOf(companion));
            if (point == null) { refusals[0]++; continue; }
            BlockPos pos = BlockPos.containing(point);
            if (!allowed.test(pos) || origin.distSqr(pos) > radius * radius || !outsideFoundShelter(pos)
                    || !TravelRange.babyDestination(animal,pos) || PlayBlock.facility(animal.level(), pos) != null) { refusals[1]++; continue; }
            if (draw != null && animal.life().avoidsField(pos)) { refusals[1]++; continue; }
            if (anchor != null && (outside ? pos.distSqr(anchor) >= origin.distSqr(anchor) : pos.distSqr(anchor) > homeRadius * homeRadius)) { refusals[2]++; continue; }
            if (!animal.family().allowsIdleWalk(point)) continue;
            if (companion != null && companion.distSqr(pos) > 64) continue;
            if (preferInside && !(shelter != null ? shelter.contains(pos) : pos.distSqr(home) <= 4 && animal.life().covered(pos))) continue;
            if (WeatherReaction.rainAt(animal,pos) || !animal.life().dryStand(pos)) { refusals[3]++; continue; }
            if (reeksAt(Vec3.atBottomCenterOf(pos))) continue;
            if (tooCloseToStray(Vec3.atBottomCenterOf(pos))) continue;
            if (++paths > 4) break;
            if (!animal.life().reachableAndBack(pos)) { refusals[4]++; continue; }
            return pos.immutable();
        }
        return null;
    }

    private boolean tooCloseToStray(Vec3 at) {
        if (!animal.pet().isPet()) return false;
        for (var peer : animal.level().getEntitiesOfClass(YukkuriEntity.class, animal.getBoundingBox().inflate(10, 3, 10),
                y -> y != animal && y.isAlive() && Senses.sees(animal, y))) {
            var dislike = SocialDisposition.strayDislike(animal, peer);
            if (dislike.avoids() && at.distanceTo(peer.position()) < dislike.keepDistance()) return true;
        }
        return false;
    }

    private boolean plazaReady() {
        if (browsing) return VillageStrays.browsesPlaza(animal);
        return !animal.isLeashed() && Custody.view(animal).ownerKind() != Custody.OwnerKind.NPC
                && animal.pet().humanRank() != BadgeGrade.NONE && animal.outing().readyForPlaza();
    }

    /**
     * A stray that may walk the street is drawn to a stand ring outside the plaza paving while a valid badge is on it. Interest is the
     * larger of envy (hunger times friendliness) and provocation (self-esteem and cockiness); the ring distance grows with shyness
     * (low boldness) and shrinks with interest. The drive to walk over is that interest suppressed by the stray's wariness of the human
     * standing at the plaza, so a bold stray walks up, a hungry friendly one is kept off by the keeper, and a timid one stops far off.
     */
    private BlockPos browseRing(java.util.function.Predicate<BlockPos> allowed, BlockPos anchor) {
        if (!(animal.level() instanceof ServerLevel level) || level.getGameTime() < nextPlaza || !VillageStrays.browsesPlaza(animal)
                || !TownMarkers.plazaLeisure(level)) return null;
        var site = TownMarkers.badgePlaza(level, animal, radius);
        if (site == null || site.badged().isEmpty() || !site.strayRoom(level, animal)) return null;
        var personality = animal.life().personality();
        double envy = StreetDraw.hunger(animal.life().nutrition()) * SocialDisposition.ramp(personality.friendliness(), 35, 75);
        double cocky = Math.min(SocialDisposition.confidence(SocialDisposition.selfEsteem(animal)), personality.temperament().cocky());
        double interest = Math.max(envy, cocky);
        double shy = 1 - SocialDisposition.ramp(personality.boldness(), 20, 70);
        double gap = TownMarkers.RING_NEAR + (TownMarkers.RING_FAR - TownMarkers.RING_NEAR) * shy * (1 - .4 * interest);
        double wary = humanWariness(level, site);
        double drive = interest * (1 - wary);
        GameplayLog.limited(animal, "badge", "ring_decision", 600,
                "plaza ring decision envy={} cocky={} shy={} interest={} gap={} wary={} drive={}",
                envy, cocky, shy, interest, gap, wary, drive);
        if (drive <= shy) return null;
        nextPlaza = level.getGameTime() + PLAZA_INTERVAL;
        for (var pos : site.ring(level, animal, gap).filter(p -> allowed.test(p) && origin.distSqr(p) <= radius * radius
                && (anchor == null || p.distSqr(anchor) <= homeRadius * homeRadius)
                && animal.family().allowsIdleWalk(Vec3.atBottomCenterOf(p)) && outsideFoundShelter(p)
                && animal.life().dryStand(p) && !reeksAt(Vec3.atBottomCenterOf(p)))
                .limit(PATH_PROBES / 2).toList()) {
            if (!animal.life().reachableAndBack(pos)) continue;
            plaza = site;
            browsing = true;
            browsingEnvy = envy >= cocky;
            plazaPause = TownMarkers.plazaPause(shy) + 160;
            return pos;
        }
        return null;
    }

    /** How wary this stray is of the nearest human standing at the plaza; an empty plaza leaves the drive unsuppressed. */
    private double humanWariness(ServerLevel level, TownMarkers.BadgePlaza site) {
        var personality = animal.life().personality();
        return level.getEntitiesOfClass(HumanNpc.class, site.paving().inflate(4, 2, 4)).stream()
                .mapToDouble(human -> SocialDisposition.humanWariness(animal, human, personality.relation(human.getUUID())))
                .max().orElse(0);
    }

    /** The local play goal gets first choice, as does a stray already on its way to a more distant toy. */
    public boolean drawnToPlay() {
        if (walkingToPlayground() || animal.playLife().active() || animal.playLife().waiting()) return true;
        if (!PlayWant.wants(animal) && !PlayWant.wantsTub(animal)) return false;
        return visiblePlayground(canWalkToPlayground() ? PLAYGROUND_SCAN : 8) != null;
    }

    private boolean canWalkToPlayground() {
        var level = animal.level();
        return level.getGameTime() >= nextPlayground && !animal.outing().onOuting() && !animal.isLeashed()
                && animal.status().identity() == Identity.STRAY && level.isDay() && !level.isRaining()
                && animal.life().nutrition() >= 40 && PlayWant.wants(animal);
    }

    private record Playground(PlayBlockEntity facility, double score) {}

    private Playground visiblePlayground(int range) {
        var level = animal.level();
        var center = animal.blockPosition();
        // A station this body just won is known without a look: it is the first choice (it counts as seen, wherever the gaze is).
        var won = animal.playLife().wonStation();
        if (won != null && Math.abs(won.getBlockPos().getX() - center.getX()) <= range && Math.abs(won.getBlockPos().getZ() - center.getZ()) <= range) {
            double score = PlayWant.preference(animal, won, null);
            if (score > 0) return new Playground(won, won.occupiedByOther(animal) ? score * 0.5 : score);
        }
        Playground best = null;
        for (var pos : BlockPos.betweenClosed(center.offset(-range, -2, -range), center.offset(range, 2, range))) {
            if (!level.hasChunkAt(pos)) continue;
            if (!(level.getBlockEntity(pos) instanceof PlayBlockEntity found)) continue;
            if (animal.playLife().avoids(found)) continue;
            double score = PlayWant.preference(animal, found, null);
            if (score <= 0) continue;
            if (!Senses.sees(animal, found.getBlockPos().getCenter(), p -> PlayBlock.facility(level, p) == found, Cue.Need.PLAY)) continue;
            double adjusted = found.occupiedByOther(animal) ? score * 0.5 : score;
            if (best == null || adjusted > best.score()) best = new Playground(found, adjusted);
        }
        return best;
    }

    private BlockPos playgroundWalk(Predicate<BlockPos> allowed, BlockPos aim) {
        var level = animal.level();
        if (!(level.getBlockEntity(aim) instanceof PlayBlockEntity best)) return null;
        double boredomShare = Math.clamp((animal.dailyLife().boredom() - PlayWant.boredomFloor(animal)) / 60.0, 0, 1);
        // A stray at its floor walks over about every other look (every 40 ticks); one at full boredom always does.
        double chance = 0.5 + 0.5 * boredomShare;
        if (animal.getRandom().nextDouble() >= chance) {
            nextPlayground = level.getGameTime() + 40;
            GameplayLog.limited(animal, "play", "stray_walk_roll", 200, "stray playground walk skipped reason=roll_missed kind={} chance={}",
                    best.kind(), String.format(Locale.ROOT, "%.2f", chance));
            return null;
        }
        nextPlayground = level.getGameTime() + PLAYGROUND_INTERVAL;
        Vec3 entry = PlayLife.entryStand(best);
        Vec3 goal = entry;
        if (animal.position().distanceToSqr(entry) > 196) {
            // Vanilla GroundPathNavigation caps single-path reach near 16 blocks: step 12 blocks toward a distant playground.
            Vec3 toward = entry.subtract(animal.position()).multiply(1, 0, 1).normalize();
            goal = animal.position().add(toward.scale(12));
        }
        Vec3 stand = SurfaceApproach.beside(animal, goal, 2.5, at -> {
            BlockPos p = BlockPos.containing(at);
            return allowed.test(p) && outsideFoundShelter(p) && animal.life().dryStand(p)
                    && PlayBlock.facility(level, p) == null
                    && !reeksAt(at);
        });
        if (stand == null) {
            GameplayLog.limited(animal, "play", "stray_walk_no_stand", 200, "stray playground walk skipped reason=no_stand kind={}", best.kind());
            return null;
        }
        BlockPos dest = BlockPos.containing(stand).immutable();
        if (!animal.life().reachable(dest, false)) {
            GameplayLog.limited(animal, "play", "stray_walk_unreachable", 200, "stray playground walk skipped reason=unreachable kind={} dest={}",
                    best.kind(), dest.toShortString());
            return null;
        }
        playground = best;
        GameplayLog.event(animal, "play", "stray playground walk kind={} at={} stand={} score={}",
                best.kind(), best.getBlockPos(), dest.toShortString(), String.format(Locale.ROOT, "%.2f", PlayWant.preference(animal, best, null)));
        return dest;
    }

    @Override public void start() {
        if (plan(null)) depart(false);
    }

    private void depart(boolean growth) {
        active = true; result = "outbound";
        progressPosition = animal.position(); detour = null; stuckTicks = detourTicks = 0; gaveWay = false;
        if (plaza != null) GameplayLog.event(animal, "badge", "plaza {} origin={} stand={} grade={}", browsing ? "ring_walk" : "walk",
                origin.toShortString(), destination.toShortString(), animal.pet().humanRank());
        if (!growth && !animal.life().navigate(destination, purpose.equals("scout_home") ? .75 : 1, false)) result = "path_failed";
    }
    @Override public boolean requiresUpdateEveryTick() { return true; }
    private boolean insideYard(Vec3 point) {
        return point.subtract(Vec3.atBottomCenterOf(yard)).horizontalDistanceSqr() <= 64;
    }
    private void chooseYard() {
        double pressure = Math.max(animal.dailyLife().boredom() / 100.0, animal.life().personality().temperament().curious());
        yardChoice = animal.pet().conscience().tempted(HouseRule.NO_LEAVING_YARD, pressure, 1);
    }
    private void hesitate() {
        double pressure = Math.max(animal.dailyLife().boredom() / 100.0, animal.life().personality().temperament().curious());
        animal.pet().conscience().showHold(HouseRule.NO_LEAVING_YARD, pressure, null);
        if (!animal.holdingAddressLook())
            animal.getLookControl().setLookAt(yard.getX() + .5, animal.getEyeY(), yard.getZ() + .5);
    }
    @Override public boolean canContinueToUse() {
        if (!active || !available() || !outsideFoundShelter(destination) || detour != null && !outsideFoundShelter(detour)
                || elapsed >= 600) return false;
        if (!animal.family().allowsIdleWalk(Vec3.atBottomCenterOf(destination))) return false;
        // A stroll for company is over as soon as company comes up to greet the stroller.
        if (purpose.equals("companion") && animal.social().greetingComes()) return false;
        if (plaza != null && (!plazaReady() || !animal.level().isDay() || animal.level().isRaining())) return false;
        if (playground != null && (playground.isRemoved() || !animal.level().isDay() || animal.level().isRaining()
                || animal.life().nutrition() < 40 || !PlayWant.wants(animal))) return false;
        return true;
    }

    public Step advance() {
        tick();
        return active ? Step.RUNNING : result.equals("blocked") || result.equals("path_failed") ? Step.FAILED : Step.DONE;
    }

    @Override public void tick() {
        if (!active) return;
        elapsed++;
        var path = animal.getNavigation().getPath();
        if (path != null && !path.isDone()
                && !animal.life().quietSite(BlockPos.containing(path.getNextEntityPos(animal)))) {
            stop();
            return;
        }
        if (yard != null) {
            if (yardChoice == null && path != null && !path.isDone() && !insideYard(path.getNextEntityPos(animal))) chooseYard();
            if ((yardChoice == Choice.HOLD || yardChoice == Choice.WAIT) && path != null && !path.isDone() && !insideYard(path.getNextEntityPos(animal))) {
                stop();
                if (yardChoice == Choice.HOLD) hesitate();
                return;
            }
            if (!insideYard(animal.position())) {
                if (yardChoice == Choice.BREAK) animal.pet().conscience().breach(HouseRule.NO_LEAVING_YARD);
                yard = null;
                yardChoice = null;
            }
        }
        var dangerSpot = animal.danger().nearbyDangerSpot(10.0);
        if (dangerSpot != null && !purpose.equals("growth")) {
            animal.getLookControl().setLookAt(dangerSpot.getX() + .5, dangerSpot.getY() + 1.0, dangerSpot.getZ() + .5, 18, 18);
        }
        if (purpose.equals("scout_home") && destination != null && animal.blockPosition().distSqr(destination) <= 64) {
            if (animal.status().reactions().threat().responding() || animal.danger().perceivedNow()) {
                animal.danger().homeScoutedDanger();
            } else {
                animal.danger().homeScoutedSafe();
                GameplayLog.event(animal, "threat", "home scouted safe at={}", destination.toShortString());
            }
            result = "scouted";
            active = false;
            animal.getNavigation().stop();
            return;
        }
        var key = animal.drive().activeKey();
        if (key != null && key.intentId().equals("growth")) {
            // Clearance was checked at the centre of this stand. Vanilla's wider arrival radius can leave the body wedged.
            var move = SurfaceApproach.walkResult(animal, Vec3.atBottomCenterOf(destination), null, 1);
            if (move == SurfaceApproach.Result.ARRIVED || move == SurfaceApproach.Result.BLOCKED) {
                result = move == SurfaceApproach.Result.ARRIVED ? "arrived" : "blocked";
                active = false;
            }
            return;
        }
        if (animal.getNavigation() instanceof YukkuriGroundNavigation nav && nav.yielding()) { gaveWay = true; return; }
        if (gaveWay) {
            gaveWay = false; detour = null; stuckTicks = 0;
            if (!animal.life().navigate(destination,1,false)) result = "path_failed";
        }
        if (elapsed % 20 == 0) {
            stuckTicks = animal.position().distanceToSqr(progressPosition) < .04 ? stuckTicks + 20 : 0;
            progressPosition = animal.position();
            if (stuckTicks >= 20 && detour == null) routeAroundPeer();
            if (plaza == null && animal.level() instanceof ServerLevel level
                    && level.getGameTime() >= nextPlaza && level.getGameTime() >= nextPlazaNotice
                    && VillageStrays.browsesPlaza(animal) && TownMarkers.plazaLeisure(level)) {
                var site = TownMarkers.badgePlaza(level, animal, radius);
                if (site != null && !site.badged().isEmpty() && site.strayRoom(level, animal)) {
                    nextPlazaNotice = level.getGameTime() + 120;
                    nextWalk = level.getGameTime();
                    result = "plaza_noticed";
                    active = false;
                    animal.getNavigation().stop();
                    return;
                }
            }
        }
        if (detour != null) {
            if (animal.distanceToSqr(Vec3.atBottomCenterOf(detour)) < .5) {
                detour = null;
                stuckTicks = 0;
                if (!animal.life().navigate(destination,1,false)) result = "path_failed";
            } else if (++detourTicks <= 100 && !animal.getNavigation().isDone()) return;
            else result = "blocked";
        }
        boolean reached = animal.distanceToSqr(Vec3.atBottomCenterOf(destination)) < 1;
        if (playground != null && (reached || animal.distanceToSqr(playground.getBlockPos().getCenter()) <= 36)) {
            animal.playLife().resetScan();
            result = "arrived";
            playground = null;
            active = false;
            animal.getNavigation().stop();
            return;
        }
        if (reached) {
            if (yardChoice == Choice.HOLD) hesitate();
            result = "arrived";
            finishPlaza(true);
            active = false; playground = null; animal.getNavigation().stop(); return;
        }
        if (stuckTicks >= 100 || result.equals("blocked") || result.equals("path_failed")
                || animal.getNavigation().isDone() && animal.onGround()) {
            result = "blocked";
            finishPlaza(false);
            active = false;
            animal.getNavigation().stop();
        }
    }
    private void routeAroundPeer() {
        var peers = animal.level().getEntitiesOfClass(YukkuriEntity.class,animal.getBoundingBox().inflate(.65,.1,.65),
                p -> p != animal && p.isAlive() && !p.isPassenger());
        if (peers.isEmpty()) return;
        var peer = peers.stream().min(Comparator.comparingDouble(animal::distanceToSqr)).orElseThrow();
        // Both actors turn to their own right; opposing traffic separates instead of choosing the same world-side cell.
        Vec3 forward = Vec3.atBottomCenterOf(destination).subtract(animal.position()).multiply(1,0,1).normalize();
        Vec3 side = new Vec3(-forward.z,0,forward.x);
        for (int sign : new int[]{1,-1}) {
            var point = animal.position().add(side.scale(sign * (animal.getBbWidth()+peer.getBbWidth()+1.2))).subtract(forward.scale(.6));
            var pos = BlockPos.containing(point);
            if (!outsideFoundShelter(pos) || !TravelRange.babyDestination(animal,pos)
                    || !WeatherReaction.allowsStep(animal,pos) || !animal.life().dryStand(pos)) continue;
            if (!animal.level().getEntitiesOfClass(YukkuriEntity.class,animal.getBoundingBox().move(Vec3.atBottomCenterOf(pos).subtract(animal.position())),p -> p!=animal).isEmpty()) continue;
            if (animal.life().navigate(pos,1,false)) {
                detour = pos; detourTicks = 0;
                GameplayLog.limited(animal,"explore","peer_detour",200,"walking detour peer={} destination={} detour={} stuckTicks={}",peer.getUUID(),destination,detour,stuckTicks);
                return;
            }
        }
    }
    @Override public void stop() {
        if (active) {
            finishPlaza(animal.distanceToSqr(Vec3.atBottomCenterOf(destination)) < 1);
            result = elapsed >= 600 ? "timeout" : "interrupted";
            // The short retry backoff for a refused
            // start; a stroll that actually ran needs a real rest afterward too, or an equal-priority idle goal
            // (WildLookAroundGoal) never gets a turn between strolls that can run up to 600 ticks. A plain stroll is broken
            // off for a destination that draws the body: its rest must not take that destination away again.
            long rested = animal.level().getGameTime() + restTicks();
            if (purpose.equals("idle")) nextIdle = rested;
            else nextWalk = Math.max(nextWalk, rested);
        }
        active = false; playground = null; leash = null; SurfaceApproach.stopWalking(animal);
    }
    /** How long a body rests once a stroll ends before the next one may start (ticks): timid bodies, who already
     *  scan around more often (VigilanceMath.idleInterval), rest a touch longer, leaving more of the gap idle. */
    private long restTicks() {
        double boldness = animal.life().personality().boldness();
        return Math.round(60 + 60 * (1 - Sight.ramp(boldness, 20, 80))) + animal.getRandom().nextInt(80);
    }

    private void finishPlaza(boolean reached) {
        if (plaza == null) return;
        var level = (ServerLevel) animal.level();
        boolean arrived = reached && plazaReady() && level.isDay() && !level.isRaining() && plaza.present(level)
                && (!browsing || !plaza.badged().isEmpty());
        if (arrived) nextWalk = level.getGameTime() + plazaPause;
        if (arrived && browsing) ringPauseUntil = level.getGameTime() + plazaPause;
        // The stray gazes at the nearest valid badge for the whole pause, so the sighting rules see it facing the plaza.
        if (arrived && browsing) plaza.badged().stream().min(Comparator.comparingDouble(animal::distanceToSqr))
                .ifPresent(wearer -> animal.pet().glanceAt(wearer, plazaPause));
        // An envious look murmurs once on arrival; a cocky one stays quiet until the sighting rules let it sneer.
        if (arrived && browsing && browsingEnvy) animal.speakCue("badge_plaza_gaze");
        GameplayLog.event(animal, "badge", "plaza {}{} stand={} grade={}", browsing ? "ring_" : "", arrived ? "arrived" : "left_route",
                destination.toShortString(), animal.pet().humanRank());
        plaza = null; playground = null; browsing = false;
    }
}
