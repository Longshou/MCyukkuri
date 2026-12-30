package io.github.longshou.mcyukkuri.perception;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.CareBlock;
import io.github.longshou.mcyukkuri.life.CareBlockEntity;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import io.github.longshou.mcyukkuri.pet.PetRequests;
import net.minecraft.core.BlockPos;

/**
 * What one body believes about the contents of the waterers and bowls it knows of: the last time it looked. The world keeps the
 * real contents; this is only a bounded cache of looks, not saved (a reloaded body has to look again).
 */
public final class FixtureBelief {
    private final YukkuriEntity body;
    private final Map<BlockPos, Belief.Entry> looks = new LinkedHashMap<>(Belief.CAPACITY, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<BlockPos, Belief.Entry> eldest) { return size() > Belief.CAPACITY; }
    };

    public FixtureBelief(YukkuriEntity body) { this.body = body; }

    /** What the fixture holds for this body: a waterer has water, a bowl has food it seeks. */
    public static boolean stocked(CareBlockEntity care, YukkuriEntity body) {
        return care.kind() == CareBlock.Kind.WATERER ? care.water() > 0 : care.hasFood(body.life()::seeksFood);
    }

    public static Cue.Need need(CareBlock.Kind kind) {
        return kind == CareBlock.Kind.WATERER ? Cue.Need.WATER : Cue.Need.FOOD;
    }

    /** The belief after a look: a body that sees the fixture now reads it, otherwise it goes by its last look. */
    public Belief.State state(CareBlockEntity care) {
        var pos = care.getBlockPos();
        var need = need(care.kind());
        long now = body.level().getGameTime();
        long decay = Belief.decay(Senses.urgency(body, need));
        if (Senses.sees(body, pos, need)) {
            boolean stocked = stocked(care, body);
            var prev = looks.get(pos);
            var before = Belief.state(prev, now, decay);
            looks.put(pos.immutable(), new Belief.Entry(now, stocked, prev == null ? null : prev.filler()));
            // Finding stocked what it did not know or thought empty, while it wants it: a beat about the supply itself.
            if (stocked && before != Belief.State.FULL && Senses.felt(body, need))
                body.pet().care().requests().found(need == Cue.Need.WATER ? PetRequests.Kind.WATER : PetRequests.Kind.FOOD);
        }
        return Belief.state(looks.get(pos), now, decay);
    }

    /** The body saw or heard the fixture being filled. */
    public void noticed(CareBlockEntity care) {
        noticed(care, null);
    }

    /** The body saw or heard {@code actor} (nullable) fill the fixture; preserves the prior known filler when {@code actor} is null. */
    public void noticed(CareBlockEntity care, UUID actor) {
        var pos = care.getBlockPos().immutable();
        var prev = looks.get(pos);
        UUID filler = actor != null ? actor : (prev == null ? null : prev.filler());
        looks.put(pos, new Belief.Entry(body.level().getGameTime(), stocked(care, body), filler));
    }

    /** Read-only check: whether this body remembers seeing or hearing {@code actor} stock {@code pos}. */
    public boolean filledBy(BlockPos pos, UUID actor) {
        if (actor == null || pos == null) return false;
        var entry = looks.get(pos);
        return entry != null && actor.equals(entry.filler());
    }

    /** Read-only check: the nearest bowl this body has learned of (seen stocked, or seen filled by {@code owner}) within {@code radius} blocks of {@code center}, or null. */
    public BlockPos learnedBowlNear(BlockPos center, double radius, UUID owner) {
        if (center == null) return null;
        double maxSq = radius * radius;
        BlockPos best = null;
        double bestSq = Double.MAX_VALUE;
        for (var e : looks.entrySet()) {
            var pos = e.getKey();
            var entry = e.getValue();
            if (owner != null && !owner.equals(entry.filler()) && !entry.stocked()) continue;
            double d = pos.distSqr(center);
            if (d <= maxSq && d < bestSq && body.level().hasChunkAt(pos)
                    && body.level().getBlockEntity(pos) instanceof CareBlockEntity care && care.kind() == CareBlock.Kind.BOWL) {
                best = pos;
                bestSq = d;
            }
        }
        return best;
    }

    /** Read-only check of whether this body currently remembers the fixture as stocked (no sight scan or side effects). */
    public boolean believesStocked(BlockPos pos, Cue.Need need) {
        long now = body.level().getGameTime();
        return Belief.state(looks.get(pos), now, Belief.decay(Senses.urgency(body, need))) == Belief.State.FULL;
    }

    /** Whether the body holds a look at this fixture that has not faded (a site it knows of), as against one it has only not ruled out. Reads only. */
    public boolean knows(CareBlockEntity care) {
        var need = need(care.kind());
        return Belief.state(looks.get(care.getBlockPos()), body.level().getGameTime(), Belief.decay(Senses.urgency(body, need))) != Belief.State.UNKNOWN;
    }

    /** Whether the fixture counts as a place to get what the body needs, under the given reading of what it knows. */
    public boolean counts(CareBlockEntity care, Knowledge knowledge) {
        if (knowledge == Knowledge.ACTUAL) return stocked(care, body);
        var state = state(care);
        return knowledge == Knowledge.KNOWN_STOCKED ? state == Belief.State.FULL : state != Belief.State.EMPTY;
    }
}
