package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.human.Custody;
import io.github.longshou.mcyukkuri.human.HumanNpc;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
 * ({@link ForageChoice}), what it makes of a field or a picnic that is somebody's, the field it has just been to, and how it
 * answers being caught with what it took. Ownership is read from what stands there and from people it sees, never from a list.
 * Nothing is saved: a reload forgets the visit.
 */
public final class Pilfer {
    /** Looked at from a field: a person this close to it is there to be seen. */
    private static final int PERSON_REACH = 16;
    /** One visit takes one find from a field; that field is let be this long. */
    private static final int FIELD_REACH = 12, FIELD_REST = 6000;
    /** How long after taking it the body still minds who comes. */
    private static final int MINDS = 600;
    /** A person this near is heard coming, and one this near matters even standing still. */
    private static final double HEARD = 5, CLOSE = 8;

    private final YukkuriEntity entity;
    private final Map<BlockPos, Long> visited = new HashMap<>();
    private BlockPos taken;
    private long takenAt;
    private boolean answered;
    private LivingEntity askOf, caughtBy;
    private long askedAt = Long.MIN_VALUE / 2;

    public Pilfer(YukkuriEntity entity) { this.entity = entity; }

    private ServerLevel level() { return (ServerLevel) entity.level(); }

    private double hunger() { return ForageChoice.hunger(entity.life().nutrition()); }

    /**
     * The finds among {@code plants} this body would go for, best first: what it likes weighed against the way, grass and fern only
     * after everything better. A field it may not or will not take from is left out.
     */
    public List<BlockPos> rank(List<BlockPos> plants, double reach) {
        var level = level();
        var t = entity.life().personality().temperament();
        double hunger = hunger();
        var seenFields = new HashMap<BlockPos, Boolean>();
        var people = new HashMap<BlockPos, LivingEntity>();
        var likes = new HashMap<WildFood.Kind, Map<net.minecraft.world.item.Item, Double>>();
        var accepted = new HashMap<net.minecraft.world.item.Item, Boolean>();
        record Scored(BlockPos pos, boolean grass, double worth) {}
        var out = new ArrayList<Scored>();
        // A kept yukkuri does not strip a garden: out on its own it grazes as before.
        boolean free = entity.status().identity().free();
        long now = level.getGameTime();
        visited.values().removeIf(until -> until <= now);
        for (var pos : plants) {
            var state = level.getBlockState(pos);
            var kind = WildFood.kind(state);
            if (kind == null || !free && kind != WildFood.Kind.GRASS) continue;
            var serving = WildFood.serving(state);
            if (!accepted.computeIfAbsent(serving.getItem(), ignored -> entity.life().seeksFood(serving))) continue;
            if (kind == WildFood.Kind.HONEY && !ForageChoice.dares(t.timid(), hunger)) continue;
            if (kind.field()) {
                if (visited.keySet().stream().anyMatch(field -> field.closerThan(pos, FIELD_REACH)) || entity.life().avoidsField(pos)) continue;
                if (WildFood.owned(level, pos, kind, seenFields)) {
                    var cell = new BlockPos(pos.getX() >> 2, pos.getY(), pos.getZ() >> 2);
                    var person = people.computeIfAbsent(cell, ignored -> personBy(pos));
                    var manner = manner(person != null);
                    if (!manner.takes()) {
                        if (manner == ForageChoice.Manner.ASK) askOf = person;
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
        out.sort(Comparator.comparing(Scored::grass).thenComparing(Comparator.comparingDouble(Scored::worth).reversed()));
        return out.stream().map(Scored::pos).toList();
    }

    public ForageChoice.Manner manner(boolean personSeen) {
        var t = entity.life().personality().temperament();
        return ForageChoice.manner(t.caring(), t.selfish(), t.cocky(), t.timid(), hunger(), personSeen);
    }

    /** Whether it would take from the field at {@code pos}: not one just visited, and not somebody's that it leaves be. */
    public boolean takesField(BlockPos pos, Map<BlockPos, Boolean> seen) {
        if (visited.entrySet().stream().anyMatch(field -> field.getValue() > level().getGameTime() && field.getKey().closerThan(pos, FIELD_REACH)))
            return false;
        return !WildFood.owned(level(), pos, WildFood.Kind.CROP, seen) || manner(personBy(pos) != null).takes();
    }

    /** What it does about the field at {@code pos}: FREE when the field is nobody's. */
    public ForageChoice.Manner mannerAt(BlockPos pos) {
        return WildFood.owned(level(), pos) ? manner(personBy(pos) != null) : ForageChoice.Manner.FREE;
    }

    /** Food a person has set out on their picnic is theirs as a field is: whether this body leaves it where it lies. */
    public boolean leavesPicnic(ItemEntity item) {
        if (!entity.status().identity().free()) return false;
        var host = level().getEntitiesOfClass(HumanNpc.class, item.getBoundingBox().inflate(4, 2, 4),
                npc -> npc.isAlive() && npc.picnicActive()).stream().findFirst().orElse(null);
        if (host == null) return false;
        var manner = manner(Senses.sees(entity, host));
        if (manner == ForageChoice.Manner.ASK) askOf = host;
        return !manner.takes();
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

    /** A decent body that left a field because somebody is there asks them for some, now and then. The answer is theirs. */
    public void ask() {
        var person = askOf;
        askOf = null;
        long now = level().getGameTime();
        if (person == null || !person.isAlive() || now - askedAt < 2400 || !Senses.sees(entity, person)) return;
        askedAt = now;
        entity.getLookControl().setLookAt(person, 30, 30);
        boolean said = entity.speakCue("forage_ask_field", null, 2);
        GameplayLog.event(entity, "forage", "asked for food person={} nutrition={} said={}", person.getUUID(), entity.life().nutrition(), said);
    }

    /** A portion has just left the plant at {@code pos} for this mouth: the field is visited, and somebody's is declared or regretted. */
    public void took(BlockPos pos, WildFood.Kind kind, ItemStack serving) {
        boolean owned = kind.field() && WildFood.owned(level(), pos, kind, new HashMap<>());
        if (kind.field()) visited.put(pos.immutable(), level().getGameTime() + FIELD_REST);
        var manner = owned ? manner(personBy(pos) != null) : ForageChoice.Manner.FREE;
        GameplayLog.event(entity, "forage", "wild take kind={} item={} count={} source={} owned={} manner={} nutrition={}",
                kind, serving.getItem(), serving.getCount(), pos.toShortString(), owned, manner, entity.life().nutrition());
        if (!owned) return;
        taken = pos.immutable();
        takenAt = level().getGameTime();
        answered = false;
        var t = entity.life().personality().temperament();
        if (manner == ForageChoice.Manner.CLAIM) entity.speakCue("forage_claim", null, 2);
        else if (ForageChoice.ashamed(t.caring(), t.selfish(), manner)) entity.speakCue("forage_ashamed", null, 2);
        if (!entity.settlement().settlementMember()) HumanNpc.witnessedCropTheft(entity, pos);
    }

    /** The person the last {@link #caught} answered. */
    public LivingEntity caughtBy() { return caughtBy; }

    /** Sees or hears a person coming while it still has another's food on its mind: how it answers, once; null otherwise. */
    @Nullable public ForageChoice.Caught caught() {
        if (taken == null || answered || level().getGameTime() - takenAt > MINDS || !entity.status().identity().free()) return null;
        for (var person : people(entity.getBoundingBox().inflate(PERSON_REACH, 6, PERSON_REACH))) {
            double distance = entity.distanceTo(person);
            Vec3 toward = entity.position().subtract(person.position()).multiply(1, 0, 1).normalize();
            boolean coming = distance <= CLOSE || person.getDeltaMovement().multiply(1, 0, 1).dot(toward) > .05;
            if (!coming || distance > HEARD && !Senses.sees(entity, person)) continue;
            answered = true;
            caughtBy = person;
            var t = entity.life().personality().temperament();
            var personality = entity.life().personality();
            var how = ForageChoice.caught(t.caring(), t.cocky(), t.timid(), personality.fear(person.getUUID()) / 100.0,
                    personality.trust(person.getUUID()) / 100.0, hunger());
            entity.getLookControl().setLookAt(person, 30, 30);
            if (how == ForageChoice.Caught.APOLOGISE) entity.speakCue("forage_caught_sorry", null, 3);
            else if (how == ForageChoice.Caught.TALK_BACK) entity.speakCue("forage_caught_defy", null, 3);
            if (how != ForageChoice.Caught.TALK_BACK) entity.life().avoidField(taken);
            GameplayLog.event(entity, "forage", "caught person={} answer={} source={}", person.getUUID(), how, taken.toShortString());
            return how;
        }
        return null;
    }
}
