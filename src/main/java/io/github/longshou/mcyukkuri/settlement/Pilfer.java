package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.human.Custody;
import io.github.longshou.mcyukkuri.human.HumanNpc;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * One body's side of food found outdoors ({@link WildFood}): which of the finds it would go for and in what order
 * ({@link ForageChoice}), the places it has seen or smelled good things at, what it makes of a field or a picnic that is
 * somebody's, the field it lets be, and how it answers being caught with what it took. Ownership is read from what stands there
 * and from people it sees, never from a list. The reads ({@link #rank}, {@link #leavesPicnic}, {@link #takesField}) change
 * nothing, so an offer may ask them. Nothing is saved: a reload forgets the visits and the places.
 */
public final class Pilfer {
    /** Looked at from a field: a person this close to it is there to be seen. */
    private static final int PERSON_REACH = 16;
    /** One visit takes one find from a field; that field is let be this long. */
    private static final int FIELD_REACH = 12, FIELD_REST = 6000;
    /** A field gone round politely is let be a shorter while. */
    private static final int LEFT_REST = 1200;
    /** Places remembered, how long, how near two count as one, and how long a picked one is left to grow back. */
    private static final int SPOTS = 8, SPOT_MEMORY = 48000, SAME_SPOT = 6, REGROWS = 12000, NO_WAY = 6000;
    /** How long after taking it the body still minds who comes. */
    private static final int MINDS = 600;
    /** A person this near is heard coming, and one this near matters even standing still. */
    private static final double HEARD = 5, CLOSE = 8;

    private final YukkuriEntity entity;
    private final Map<BlockPos, Long> visited = new HashMap<>();
    /** A good place it knows of: what it saw there, how well it likes that, not to be tried before {@code from}, forgotten at {@code until}. */
    private record Spot(BlockPos pos, WildFood.Kind kind, double liking, long from, long until) {}
    private final List<Spot> spots = new ArrayList<>(SPOTS);
    private BlockPos taken;
    private long takenAt;
    private ForageChoice.Caught answer;
    private LivingEntity caughtBy;
    private long askedAt = Long.MIN_VALUE / 2;

    public Pilfer(YukkuriEntity entity) { this.entity = entity; }

    private ServerLevel level() { return (ServerLevel) entity.level(); }

    private double hunger() { return ForageChoice.hunger(entity.life().nutrition()); }

    /** Whether hunger (or {@code need}, such as an empty store) presses hard enough for grass and fern; a kept one grazes as before. */
    public boolean makeshift(double need) {
        return !entity.status().identity().free() || ForageChoice.makeshift(Math.max(need, hunger()),
                entity.life().pickiness() / 100.0, entity.getUUID().getMostSignificantBits());
    }

    /** The finds it would go for, best first; the person it would have to ask at a field it goes round; a field so gone round. */
    public record Ranked(List<BlockPos> finds, @Nullable LivingEntity ask, @Nullable BlockPos left) {}

    /**
     * The finds among {@code plants} this body would go for, best first: what it likes weighed against the way, grass and fern only
     * after everything better and only when {@code grass}. A field it may not or will not take from is left out. Changes nothing.
     */
    public Ranked rank(List<BlockPos> plants, double reach, boolean grass) {
        var level = level();
        var t = entity.life().personality().temperament();
        double hunger = hunger();
        var seenFields = new HashMap<BlockPos, Boolean>();
        var people = new HashMap<BlockPos, LivingEntity>();
        var likes = new HashMap<WildFood.Kind, Map<net.minecraft.world.item.Item, Double>>();
        var accepted = new HashMap<net.minecraft.world.item.Item, Boolean>();
        record Scored(BlockPos pos, boolean grass, double worth) {}
        var out = new ArrayList<Scored>();
        LivingEntity ask = null;
        BlockPos left = null;
        // A kept yukkuri does not strip a garden: out on its own it grazes as before.
        boolean free = entity.status().identity().free();
        for (var pos : plants) {
            var state = level.getBlockState(pos);
            var kind = WildFood.kind(state);
            if (kind == null || !free && kind != WildFood.Kind.GRASS || !grass && kind == WildFood.Kind.GRASS) continue;
            var serving = WildFood.serving(state);
            if (!accepted.computeIfAbsent(serving.getItem(), ignored -> entity.life().seeksFood(serving))) continue;
            if (kind == WildFood.Kind.HONEY && !ForageChoice.dares(t.timid(), hunger)) continue;
            if (kind.field()) {
                if (letBe(pos) || entity.life().avoidsField(pos)) continue;
                if (WildFood.owned(level, pos, kind, seenFields)) {
                    var cell = new BlockPos(pos.getX() >> 2, pos.getY(), pos.getZ() >> 2);
                    var person = people.computeIfAbsent(cell, ignored -> personBy(pos));
                    var manner = manner(person != null);
                    if (!manner.takes()) {
                        if (manner == ForageChoice.Manner.ASK) ask = person;
                        left = pos;
                        continue;
                    }
                }
            }
            double liking = likes.computeIfAbsent(kind, ignored -> new HashMap<>())
                    .computeIfAbsent(serving.getItem(), ignored -> WildFood.liking(entity, kind, serving));
            double worth = ForageChoice.worth(liking, Math.sqrt(entity.blockPosition().distSqr(pos)), reach, hunger);
            if (kind == WildFood.Kind.HONEY) worth -= ForageChoice.sting(t.timid(), hunger);
            out.add(new Scored(pos, kind == WildFood.Kind.GRASS, worth));
        }
        // With a field it will take from in view, the others are not gone round: it is that one it goes to.
        if (out.stream().anyMatch(find -> WildFood.kind(level.getBlockState(find.pos())).field())) left = null;
        out.sort(Comparator.comparing(Scored::grass).thenComparing(Comparator.comparingDouble(Scored::worth).reversed()));
        return new Ranked(out.stream().map(Scored::pos).toList(), ask, left);
    }

    // ---- places it knows ----
    /** What it sees or smells of the good things among {@code finds} stays with it; grass is everywhere and is not kept. */
    public void note(List<BlockPos> finds) {
        long now = level().getGameTime();
        spots.removeIf(spot -> spot.until() <= now);
        for (var pos : finds) {
            var state = level().getBlockState(pos);
            var kind = WildFood.kind(state);
            if (kind == null || kind == WildFood.Kind.GRASS) continue;
            var same = near(pos);
            if (same != null && same.from() > now) continue;
            double liking = WildFood.liking(entity, kind, WildFood.serving(state));
            if (same != null) {
                if (same.liking() > liking) continue;
                spots.remove(same);
            } else if (spots.size() >= SPOTS) {
                var least = spots.stream().min(Comparator.comparingDouble(Spot::liking)).orElseThrow();
                if (least.liking() >= liking) continue;
                spots.remove(least);
            }
            spots.add(new Spot(pos.immutable(), kind, liking, now, now + SPOT_MEMORY));
        }
    }

    @Nullable private Spot near(BlockPos pos) {
        return spots.stream().filter(spot -> spot.pos().closerThan(pos, SAME_SPOT)).findFirst().orElse(null);
    }

    /** The remembered place most worth going to within {@code reach} that satisfies {@code allowed}, or null. */
    @Nullable public BlockPos recall(double reach, Predicate<BlockPos> allowed) {
        long now = level().getGameTime();
        double hunger = hunger();
        BlockPos best = null;
        double bestWorth = 0;
        for (var spot : spots) {
            if (spot.from() > now || spot.until() <= now || entity.life().avoidsField(spot.pos()) || !allowed.test(spot.pos())) continue;
            double distance = Math.sqrt(entity.blockPosition().distSqr(spot.pos()));
            if (distance > reach || !ForageChoice.goes(spot.liking(), distance, hunger)) continue;
            double worth = ForageChoice.worth(spot.liking(), distance, hunger);
            if (worth > bestWorth) { bestWorth = worth; best = spot.pos(); }
        }
        return best;
    }

    /** Whether going to the remembered place is worth more than the grass at {@code plant}. */
    public boolean betterThan(BlockPos spot, BlockPos plant) {
        var known = near(spot);
        var state = level().getBlockState(plant);
        if (known == null || WildFood.kind(state) != WildFood.Kind.GRASS) return false;
        double hunger = hunger();
        var here = entity.blockPosition();
        return ForageChoice.worth(known.liking(), Math.sqrt(here.distSqr(known.pos())), hunger)
                > ForageChoice.worth(WildFood.liking(entity, WildFood.Kind.GRASS, WildFood.serving(state)), Math.sqrt(here.distSqr(plant)), hunger);
    }

    /** It has been to the remembered place, or found no way there: what grows again is tried again later, the rest is forgotten. */
    public void visited(BlockPos pos, boolean reached) {
        var spot = near(pos);
        if (spot == null) return;
        spots.remove(spot);
        long now = level().getGameTime();
        boolean regrows = spot.kind() == WildFood.Kind.BERRY || spot.kind() == WildFood.Kind.GLOW_BERRY
                || spot.kind() == WildFood.Kind.HONEY || spot.kind() == WildFood.Kind.CROP;
        if (!reached || regrows) spots.add(new Spot(spot.pos(), spot.kind(), spot.liking(), now + (reached ? REGROWS : NO_WAY), spot.until()));
    }

    // ---- fields and picnics ----
    private boolean letBe(BlockPos pos) {
        long now = level().getGameTime();
        return visited.entrySet().stream().anyMatch(field -> field.getValue() > now && field.getKey().closerThan(pos, FIELD_REACH));
    }

    /** It goes round the field at {@code pos} for a while, without having been scolded by anybody. */
    public void leave(BlockPos pos) {
        long now = level().getGameTime();
        visited.values().removeIf(until -> until <= now);
        if (letBe(pos)) return;
        visited.put(pos.immutable(), now + LEFT_REST);
        GameplayLog.event(entity, "forage", "left field be source={} nutrition={}", pos.toShortString(), entity.life().nutrition());
    }

    public ForageChoice.Manner manner(boolean personSeen) {
        var t = entity.life().personality().temperament();
        return ForageChoice.manner(t.caring(), t.selfish(), t.cocky(), t.timid(), hunger(), personSeen);
    }

    /** Whether it would take from the field at {@code pos}: not one just visited, and not somebody's that it leaves be. */
    public boolean takesField(BlockPos pos, Map<BlockPos, Boolean> seen) {
        if (letBe(pos)) return false;
        return !WildFood.owned(level(), pos, WildFood.Kind.CROP, seen) || manner(personBy(pos) != null).takes();
    }

    /** What it does about the field at {@code pos}: FREE when the field is nobody's. */
    public ForageChoice.Manner mannerAt(BlockPos pos) {
        var kind = WildFood.kind(level().getBlockState(pos));
        return kind == null ? ForageChoice.Manner.FREE : mannerAt(pos, kind, new HashMap<>(), new HashMap<>());
    }

    /** As {@link #mannerAt(BlockPos)}, sharing field ownership and visible-person lookups across one search. */
    ForageChoice.Manner mannerAt(BlockPos pos, WildFood.Kind kind, Map<BlockPos, Boolean> seenFields, Map<BlockPos, LivingEntity> people) {
        if (!kind.field() || !WildFood.owned(level(), pos, kind, seenFields)) return ForageChoice.Manner.FREE;
        var cell = new BlockPos(pos.getX() >> 2, pos.getY(), pos.getZ() >> 2);
        var person = people.computeIfAbsent(cell, ignored -> personBy(pos));
        return manner(person != null);
    }

    /** The person whose picnic {@code item} lies on, or null: only a free body minds whose food it is. */
    @Nullable public HumanNpc picnicHost(ItemEntity item) {
        if (!entity.status().identity().free()) return null;
        return level().getEntitiesOfClass(HumanNpc.class, item.getBoundingBox().inflate(4, 2, 4),
                npc -> npc.isAlive() && npc.picnicActive()).stream().findFirst().orElse(null);
    }

    /** Food a person has set out on their picnic is theirs as a field is: whether this body leaves it where it lies. */
    public boolean leavesPicnic(ItemEntity item) {
        var host = picnicHost(item);
        return host != null && !manner(Senses.sees(entity, host)).takes();
    }

    /** The host this body would ask for some: one whose food it sees lying within {@code reach}, wants, and will not just take. */
    @Nullable public HumanNpc picnicToAsk(double reach) {
        if (!entity.status().identity().free()) return null;
        for (var item : level().getEntitiesOfClass(ItemEntity.class, entity.getBoundingBox().inflate(reach, 3, reach),
                item -> item.isAlive() && entity.life().seeksFood(item.getItem()) && Senses.sees(entity, item, Cue.Need.FOOD))) {
            var host = picnicHost(item);
            if (host != null && manner(Senses.sees(entity, host)) == ForageChoice.Manner.ASK) return host;
        }
        return null;
    }

    /** Whether this body can politely ask {@code person} now (read-only check matching {@link #ask}). */
    public boolean canAsk(@Nullable LivingEntity person) {
        return person != null && person.isAlive() && level().getGameTime() - askedAt >= 2400 && Senses.sees(entity, person);
    }

    /** A portion of a picnic is in this mouth: theirs, declared or regretted and minded like a field's. */
    public void tookPicnic(ItemEntity item, ItemStack serving) {
        var host = picnicHost(item);
        if (host == null) return;
        var manner = manner(Senses.sees(entity, host));
        GameplayLog.event(entity, "forage", "picnic take item={} host={} manner={} nutrition={}",
                serving.getItem(), host.getUUID(), manner, entity.life().nutrition());
        theirs(item.blockPosition(), manner);
    }

    private void theirs(BlockPos pos, ForageChoice.Manner manner) {
        taken = pos.immutable();
        takenAt = level().getGameTime();
        answer = null;
        var t = entity.life().personality().temperament();
        if (manner == ForageChoice.Manner.CLAIM) entity.speakCue("forage_claim", null, 2);
        else if (ForageChoice.ashamed(t.caring(), t.selfish(), manner)) entity.speakCue("forage_ashamed", null, 2);
    }

    /** A person this body sees by {@code place}, or null. */
    @Nullable private LivingEntity personBy(BlockPos place) {
        var box = new AABB(place).inflate(PERSON_REACH, 6, PERSON_REACH);
        LivingEntity nearest = null;
        for (var person : people(box)) {
            if (nearest != null && entity.distanceToSqr(person) >= entity.distanceToSqr(nearest)) continue;
            if (Senses.sees(entity, person)) nearest = person;
        }
        return nearest;
    }

    private List<LivingEntity> people(AABB box) {
        var out = new ArrayList<LivingEntity>(level().getEntitiesOfClass(HumanNpc.class, box, HumanNpc::isAlive));
        var owner = Custody.view(entity).owner();
        out.addAll(level().getEntitiesOfClass(Player.class, box, p -> p.isAlive() && !p.isSpectator()));
        out.removeIf(person -> person.getUUID().equals(owner));
        return out;
    }

    /** A decent body that left food because somebody is there asks them for some, now and then. The answer is theirs. */
    public void ask(@Nullable LivingEntity person) {
        if (!canAsk(person)) return;
        entity.getLookControl().setLookAt(person, 30, 30);
        if (!entity.speakCue("forage_ask_field", null, 2)) return;
        // Asked only once the words were heard.
        askedAt = level().getGameTime();
        GameplayLog.event(entity, "forage", "asked for food person={} nutrition={}", person.getUUID(), entity.life().nutrition());
    }

    /** A portion has just left the plant at {@code pos} for this mouth: the field is visited, and somebody's is declared or regretted. */
    public void took(BlockPos pos, WildFood.Kind kind, ItemStack serving) {
        boolean owned = kind.field() && WildFood.owned(level(), pos, kind, new HashMap<>());
        long now = level().getGameTime();
        visited.values().removeIf(until -> until <= now);
        if (kind.field()) visited.put(pos.immutable(), now + FIELD_REST);
        visited(pos, true);
        var manner = owned ? manner(personBy(pos) != null) : ForageChoice.Manner.FREE;
        GameplayLog.event(entity, "forage", "wild take kind={} item={} count={} source={} owned={} manner={} nutrition={}",
                kind, serving.getItem(), serving.getCount(), pos.toShortString(), owned, manner, entity.life().nutrition());
        if (!owned) return;
        theirs(pos, manner);
        if (!entity.settlement().settlementMember()) HumanNpc.witnessedCropTheft(entity, pos);
    }

    /** The person the last {@link #caught} answered. */
    public LivingEntity caughtBy() { return caughtBy; }

    private boolean minds() {
        return taken != null && level().getGameTime() - takenAt <= MINDS && entity.status().identity().free();
    }

    /** Caught, it chose to run with what it took: it keeps hold of it through that flight. */
    public boolean holdsOn() { return minds() && answer == ForageChoice.Caught.RUN; }

    /** Sees or hears a person coming while it still has another's food on its mind: how it answers, once; null otherwise. */
    @Nullable public ForageChoice.Caught caught() {
        if (!minds() || answer != null) return null;
        for (var person : people(entity.getBoundingBox().inflate(PERSON_REACH, 6, PERSON_REACH))) {
            double distance = entity.distanceTo(person);
            Vec3 toward = entity.position().subtract(person.position()).multiply(1, 0, 1).normalize();
            boolean coming = distance <= CLOSE || person.getDeltaMovement().multiply(1, 0, 1).dot(toward) > .05;
            if (!coming || distance > HEARD && !Senses.sees(entity, person)) continue;
            return answer(person);
        }
        return null;
    }

    /** Somebody has spoken up at it for what it took: the answer it already gave, or gives now; null when nothing of another's is on its mind. */
    @Nullable public ForageChoice.Caught warned(LivingEntity person) {
        if (!minds()) return null;
        return answer != null ? answer : answer(person);
    }

    private ForageChoice.Caught answer(LivingEntity person) {
        caughtBy = person;
        var t = entity.life().personality().temperament();
        var personality = entity.life().personality();
        answer = ForageChoice.caught(t.caring(), t.cocky(), t.timid(), personality.fear(person.getUUID()) / 100.0,
                personality.trust(person.getUUID()) / 100.0, hunger());
        entity.getLookControl().setLookAt(person, 30, 30);
        if (answer == ForageChoice.Caught.APOLOGISE) entity.speakCue("forage_caught_sorry", null, 3);
        else if (answer == ForageChoice.Caught.TALK_BACK) entity.speakCue("forage_caught_defy", null, 3);
        if (answer != ForageChoice.Caught.TALK_BACK) entity.life().avoidField(taken);
        GameplayLog.event(entity, "forage", "caught person={} answer={} source={}", person.getUUID(), answer, taken.toShortString());
        return answer;
    }
}
