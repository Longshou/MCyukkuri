package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.human.Custody;
import io.github.longshou.mcyukkuri.human.HumanNpc;
import io.github.longshou.mcyukkuri.human.PicnicFood;
import io.github.longshou.mcyukkuri.life.HungerDrive;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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
    /** How long after taking it the body still minds who comes. */
    private static final int MINDS = 600;
    /** A person this near is heard coming, and one this near matters even standing still. */
    private static final double HEARD = 5, CLOSE = 8;

    private final YukkuriEntity entity;
    private final Map<BlockPos, Long> visited = new HashMap<>();
    /** The single transient memory of outdoor food places (good finds and searched-empty ground). */
    private final FoodPlaces places = new FoodPlaces();
    private BlockPos taken;
    private long takenAt;
    private ForageChoice.Caught answer;
    private LivingEntity caughtBy;
    private long askedAt = Long.MIN_VALUE / 2;
    private UUID askedPerson;
    private long askedUntil;

    public Pilfer(YukkuriEntity entity) { this.entity = entity; }

    private ServerLevel level() { return (ServerLevel) entity.level(); }

    private double hunger() { return ForageChoice.hunger(entity.life().nutrition()); }

    /** Current outdoor risk factors: night, active/remembered threat fear, and young waiting at home. */
    ForageChoice.Risk risk() {
        double fear = entity.isPanicking() || entity.status().reactions().threat().remembered() != null ? 1.0 : 0.0;
        return new ForageChoice.Risk(level().isNight(), fear, entity.family().hasDependentYoung());
    }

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
            if (kind == null || !kind.land() || !free && kind != WildFood.Kind.GRASS || !grass && kind == WildFood.Kind.GRASS) continue;
            var serving = WildFood.serving(state);
            if (!accepted.computeIfAbsent(serving.getItem(), ignored -> entity.life().seeksFood(serving))) continue;
            if (kind == WildFood.Kind.HONEY && !ForageChoice.dares(t.timid(), hunger)) continue;
            if (kind.field()) {
                if (letBe(pos) || entity.life().avoidsField(pos)) continue;
                if (WildFood.owned(entity, pos, kind, seenFields)) {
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
        // When hunger is urgent, let worth() decide distance vs liking instead of marching past grass at her feet for a distant berry.
        if (entity.life().nutrition() < HungerDrive.URGENT) {
            out.sort(Comparator.comparingDouble(Scored::worth).reversed());
        } else {
            out.sort(Comparator.comparing(Scored::grass).thenComparing(Comparator.comparingDouble(Scored::worth).reversed()));
        }
        return new Ranked(out.stream().map(Scored::pos).toList(), ask, left);
    }

    // ---- places it knows ----
    /** What it sees or smells of the good things among {@code finds} stays with it; grass is everywhere and is not kept. */
    public void note(List<BlockPos> finds) {
        long now = level().getGameTime();
        for (var pos : finds) {
            var state = level().getBlockState(pos);
            var kind = WildFood.kind(state);
            if (kind == null || kind == WildFood.Kind.GRASS) continue;
            double liking = WildFood.liking(entity, kind, WildFood.serving(state));
            places.noteGood(pos.getX(), pos.getY(), pos.getZ(), kind.ordinal(), regrows(kind), liking, now);
        }
    }

    private static boolean regrows(WildFood.Kind kind) {
        return kind == WildFood.Kind.BERRY || kind == WildFood.Kind.GLOW_BERRY
                || kind == WildFood.Kind.HONEY || kind == WildFood.Kind.CROP || kind == WildFood.Kind.CANE;
    }

    /** Records ground searched and found empty in the shared place memory. */
    public void noteBare(BlockPos pos, long now) { places.noteBare(pos.getX(), pos.getZ(), now); }

    /** Whether {@code pos} lies in remembered searched-empty ground (read-only). */
    public boolean isBare(BlockPos pos, long now) { return places.isBare(pos.getX(), pos.getZ(), now); }

    /** Clears remembered empty-ground marks without dropping known good places. */
    public void forgetBare() { places.forgetBare(); }

    /** The remembered place most worth going to within {@code reach} that satisfies {@code allowed}, or null. */
    @Nullable public BlockPos recall(double reach, Predicate<BlockPos> allowed) {
        var here = entity.blockPosition();
        var best = places.recall(here.getX(), here.getY(), here.getZ(), reach, hunger(), risk(), level().getGameTime(), spot -> {
            var pos = new BlockPos(spot.x(), spot.y(), spot.z());
            return !entity.life().avoidsField(pos) && allowed.test(pos);
        });
        return best == null ? null : new BlockPos(best.x(), best.y(), best.z());
    }

    /** Whether going to the remembered place is worth more than the grass at {@code plant}. */
    public boolean betterThan(BlockPos spot, BlockPos plant) {
        var known = places.nearGood(spot.getX(), spot.getY(), spot.getZ());
        var state = level().getBlockState(plant);
        if (known == null || WildFood.kind(state) != WildFood.Kind.GRASS) return false;
        double hunger = hunger();
        var risk = risk();
        var here = entity.blockPosition();
        var knownPos = new BlockPos(known.x(), known.y(), known.z());
        return ForageChoice.worth(known.liking(), Math.sqrt(here.distSqr(knownPos)), hunger, risk)
                > ForageChoice.worth(WildFood.liking(entity, WildFood.Kind.GRASS, WildFood.serving(state)), Math.sqrt(here.distSqr(plant)), hunger, risk);
    }

    /** It has been to the remembered place, or found no way there: what grows again is tried again later, the rest is forgotten. */
    public void visited(BlockPos pos, boolean reached) {
        places.visited(pos.getX(), pos.getY(), pos.getZ(), reached, level().getGameTime());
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
        return !WildFood.owned(entity, pos, WildFood.Kind.CROP, seen) || manner(personBy(pos) != null).takes();
    }

    /** What it does about the field at {@code pos}: FREE when the field is nobody's. */
    public ForageChoice.Manner mannerAt(BlockPos pos) {
        var kind = WildFood.kind(level().getBlockState(pos));
        return kind == null ? ForageChoice.Manner.FREE : mannerAt(pos, kind, new HashMap<>(), new HashMap<>());
    }

    /** As {@link #mannerAt(BlockPos)}, sharing field ownership and visible-person lookups across one search. */
    ForageChoice.Manner mannerAt(BlockPos pos, WildFood.Kind kind, Map<BlockPos, Boolean> seenFields, Map<BlockPos, LivingEntity> people) {
        if (!kind.field() || !WildFood.owned(entity, pos, kind, seenFields)) return ForageChoice.Manner.FREE;
        var cell = new BlockPos(pos.getX() >> 2, pos.getY(), pos.getZ() >> 2);
        var person = people.computeIfAbsent(cell, ignored -> personBy(pos));
        return manner(person != null);
    }

    /** The person whose picnic {@code item} lies on, or null: only marked picnic food by an active seated picnic counts, never a player's toss. */
    @Nullable public HumanNpc picnicHost(ItemEntity item) {
        if (!entity.status().identity().free() || !PicnicFood.marked(item.getItem())) return null;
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

    /** A portion of a picnic is in this mouth: theirs, declared or regretted and minded like a field's. Returns whether it was owned. */
    public boolean tookPicnic(ItemEntity item, ItemStack serving) {
        var host = picnicHost(item);
        if (host == null) return false;
        var manner = manner(Senses.sees(entity, host));
        GameplayLog.event(entity, "forage", "picnic take item={} host={} manner={} nutrition={}",
                serving.getItem(), host.getUUID(), manner, entity.life().nutrition());
        theirs(item.blockPosition(), manner);
        return true;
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
        long now = level().getGameTime();
        askedAt = now;
        askedPerson = person.getUUID();
        askedUntil = now + 160;
        GameplayLog.event(entity, "forage", "asked for food person={} nutrition={}", person.getUUID(), entity.life().nutrition());
    }

    /** Whether this body has an unanswered polite food request out to {@code person} (read-only). */
    public boolean asking(@Nullable LivingEntity person) {
        return person != null && person.getUUID().equals(askedPerson) && level().getGameTime() < askedUntil;
    }

    /** Clears a pending polite food request once {@code person} has answered it. */
    public void answered(@Nullable LivingEntity person) {
        if (person != null && person.getUUID().equals(askedPerson)) askedUntil = 0;
    }

    /** A portion has just left the plant at {@code pos} for this mouth: the field is visited, and somebody's is declared or regretted. Returns whether this body knew it was owned. */
    public boolean took(BlockPos pos, WildFood.Kind kind, ItemStack serving) {
        boolean believedOwned = kind.field() && WildFood.owned(entity, pos, kind, new HashMap<>());
        boolean actuallyOwned = kind.field() && (believedOwned || WildFood.owned(level(), pos, kind, new HashMap<>()));
        long now = level().getGameTime();
        visited.values().removeIf(until -> until <= now);
        if (kind.field()) visited.put(pos.immutable(), now + FIELD_REST);
        visited(pos, true);
        var manner = believedOwned ? manner(personBy(pos) != null) : ForageChoice.Manner.FREE;
        GameplayLog.event(entity, "forage", "wild take kind={} item={} count={} source={} owned={} manner={} nutrition={}",
                kind, serving.getItem(), serving.getCount(), pos.toShortString(), believedOwned, manner, entity.life().nutrition());
        if (believedOwned) theirs(pos, manner);
        if (actuallyOwned && !entity.settlement().settlementMember()) HumanNpc.witnessedCropTheft(entity, pos);
        return believedOwned;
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
