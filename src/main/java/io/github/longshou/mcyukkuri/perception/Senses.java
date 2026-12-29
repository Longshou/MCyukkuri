package io.github.longshou.mcyukkuri.perception;

import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.human.HumanNpc;
import io.github.longshou.mcyukkuri.life.GlassSight;
import io.github.longshou.mcyukkuri.life.YukkuriLife;
import io.github.longshou.mcyukkuri.play.PlayWant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.Tags;

/**
 * Did this body perceive that? The one answer for sight (range, view cone, line of sight with one glass layer) and hearing (radius by
 * loudness, halved through each wall). Hearing counts as seeing: whoever perceives an event reacts as if it saw it. Sight is one rule:
 * a thing seen at the moment of an event and a still thing noticed on the way are judged alike, so a body that looks away sees neither.
 * The world's real state may score or drive a physical contact; it never decides what a body knows.
 * <p>A {@code need} (nullable) makes the body see and hear farther for what would answer a need it feels now.
 */
public final class Senses {
    public enum Via { SAW, HEARD }

    public record Witness(YukkuriEntity body, Via via) {}

    /** The longest any body can see or hear a cue: the keenest sight at full salience. */
    private static final double SEARCH = Sight.range(100, true);
    /** Food below this nutrition is felt as a need (the request line). */
    private static final float HUNGRY = 45;

    private Senses() {}

    public static boolean awake(YukkuriEntity body) {
        return body.isAlive() && !body.body().dying() && !body.life().isSleeping();
    }

    /** A need the body feels now (none for a null need). */
    public static boolean felt(YukkuriEntity body, Cue.Need need) {
        if (need == null) return false;
        if (need == Cue.Need.PLAY) return PlayWant.wants(body);
        var life = body.life();
        return need == Cue.Need.WATER ? life.dryness() >= YukkuriLife.THIRST_THRESHOLD : life.nutrition() < HUNGRY;
    }

    public static double urgency(YukkuriEntity body, Cue.Need need) {
        if (need == Cue.Need.PLAY) return Sight.ramp(body.dailyLife().boredom(), PlayWant.boredomFloor(body), 90);
        var life = body.life();
        return need == Cue.Need.WATER ? Belief.waterUrgency(life.dryness()) : Belief.foodUrgency(life.nutrition());
    }

    // sight

    /** An entity seen now: awake, in range, in the view cone (or very near) and in line of sight. */
    public static boolean sees(YukkuriEntity body, Entity target) { return sees(body, target, null); }

    public static boolean sees(YukkuriEntity body, Entity target, Cue.Need need) {
        return sight(body, target, need) != Sight.Line.HIDDEN;
    }

    /** An entity seen strictly inside the forward view cone (no all-round {@link Sight#NEAR} shortcut, so a sneaking figure right behind goes unseen). */
    public static boolean seesInCone(YukkuriEntity body, Entity target) {
        if (body.level() != target.level() || !awake(body)) return false;
        var personality = body.life().personality();
        double facing = Vec3.directionFromRotation(body.getXRot(), body.getYHeadRot())
                .dot(target.getBoundingBox().getCenter().subtract(body.getEyePosition()).normalize());
        boolean ahead = Sight.watching(body.component(YukkuriComponents.VIGILANCE).active(), personality.boldness(), facing);
        double range = Sight.range(personality.intelligence(), false, personality.boldness(), ahead);
        double coneCos = Sight.coneCos(personality.boldness(), body.isPanicking());
        if (body.distanceToSqr(target.getBoundingBox().getCenter()) > range * range || facing < coneCos - 1e-9) return false;
        var eye = body.getEyePosition();
        var end = target.getEyePosition();
        var hit = body.level().clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, body));
        return hit.getType() == HitResult.Type.MISS || GlassSight.glassHit(body, eye, end, hit) != null;
    }

    /** The same entity sight used by {@link #sees}, with the intervening glass distinguished from a clear ray. */
    public static Sight.Line sight(YukkuriEntity body, Entity target, Cue.Need need) {
        if (body.level() != target.level() || !inView(body, target.getBoundingBox().getCenter(), need)) return Sight.Line.HIDDEN;
        var eye = body.getEyePosition();
        var end = target.getEyePosition();
        var hit = body.level().clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, body));
        if (hit.getType() == HitResult.Type.MISS) return Sight.Line.CLEAR;
        return GlassSight.glassHit(body, eye, end, hit) != null ? Sight.Line.GLASS : Sight.Line.HIDDEN;
    }

    /** An entity seen now when the cells matched by {@code gaps} hide nothing: a loose screen the body stands right behind. */
    public static boolean seesPast(YukkuriEntity body, Entity target, Predicate<BlockPos> gaps) {
        return body.level() == target.level() && inView(body, target.getBoundingBox().getCenter(), null)
                && GlassSight.clearPast(body, target.getEyePosition(), gaps);
    }

    /** The one sight test for harm done to a body: the observer sees both the victim and the one who did it (a null actor needs only the victim). */
    public static boolean sawHarm(YukkuriEntity observer, Entity victim, Entity actor) {
        return sees(observer, victim) && (actor == null || sees(observer, actor));
    }

    /** The one perception test for harm done to a body: the observer sees both ends of it, or hears the blow land. A grieving observer is
     *  taken up by its own loss and perceives nothing of it. */
    public static boolean perceivedHarm(YukkuriEntity observer, YukkuriEntity victim, Entity actor) {
        return observer != victim && observer != actor && !observer.grieving()
                && (sawHarm(observer, victim, actor) || perceives(observer, victim.getEyePosition(), null, Cue.BLOW) != null);
    }

    /** A fixture or water cell seen now. */
    public static boolean sees(YukkuriEntity body, BlockPos fixture, Cue.Need need) {
        return sees(body, Vec3.atCenterOf(fixture), fixture, need);
    }

    /** Noticing an empty spot needs a look in that direction even inside the all-round near field. */
    public static boolean inspects(YukkuriEntity body, Vec3 point) {
        double facing = body.getViewVector(1).dot(point.subtract(body.getEyePosition()).normalize());
        return facing >= Sight.coneCos(body.life().personality().boldness(), body.isPanicking())
                && sees(body, point, (BlockPos) null, null);
    }

    /** A point seen now; a ray that ends on {@code accept}'s own shape (a fixture) is clear. */
    public static boolean sees(YukkuriEntity body, Vec3 point, BlockPos accept, Cue.Need need) {
        return inView(body, point, need) && GlassSight.clearTo(body, point, accept);
    }

    /** A point on a multi-block fixture seen now; any cell matched by {@code accept} counts as clear. */
    public static boolean sees(YukkuriEntity body, Vec3 point, Predicate<BlockPos> accept, Cue.Need need) {
        return inView(body, point, need) && GlassSight.clearTo(body, point, accept);
    }

    private static boolean inView(YukkuriEntity body, Vec3 at, Cue.Need need) {
        var personality = body.life().personality();
        double facing = body.getViewVector(1).dot(at.subtract(body.getEyePosition()).normalize());
        // Vigilance lengthens sight only inside the forward watch triangle; to the sides and behind sight is the ordinary cone.
        boolean ahead = Sight.watching(body.component(YukkuriComponents.VIGILANCE).active(), personality.boldness(), facing);
        return Sight.inView(awake(body), body.distanceToSqr(at), facing,
                Sight.range(personality.intelligence(), felt(body, need), personality.boldness(), ahead),
                Sight.coneCos(personality.boldness(), body.isPanicking()));
    }

    /** This body's longest sight range (blocks), lengthened while it is vigilant (just looked around), straight ahead. Only for
     *  the scan box and alarm-range checks that must not clip the longest sight: {@code ThreatReaction}; what is actually seen
     *  is decided by {@link #sees}. */
    public static double sightRange(YukkuriEntity body, Cue.Need need) {
        var personality = body.life().personality();
        var vigilance = body.component(YukkuriComponents.VIGILANCE);
        return Sight.range(personality.intelligence(), felt(body, need), personality.boldness(), vigilance.active());
    }

    // people

    /** A yukkuri (or any entity) seen now by a player or human NPC: awake, within {@link Sight#HUMAN_RANGE}, ahead of the head, in line of sight (one glass layer). */
    public static boolean sees(LivingEntity person, Entity target) {
        var facing = person instanceof Player ? person.getViewVector(1) : Vec3.directionFromRotation(person.getXRot(), person.getYHeadRot());
        return person.level() == target.level() && target.isAlive() && !target.isInvisible() && !person.isSpectator()
                && personInView(person, person.distanceToSqr(target), facing.dot(target.getEyePosition().subtract(person.getEyePosition()).normalize()))
                && GlassSight.sees(person, target);
    }

    /** A point on a solid fixture seen now by a person; a ray ending on {@code site} counts only within {@code slack} of the point. */
    public static boolean sees(LivingEntity person, Vec3 point, BlockPos site, double slack) {
        var facing = person instanceof Player ? person.getViewVector(1) : Vec3.directionFromRotation(person.getXRot(), person.getYHeadRot());
        return personInView(person, person.distanceToSqr(point), facing.dot(point.subtract(person.getEyePosition()).normalize()))
                && GlassSight.clearTo(person, point, site, slack);
    }

    private static boolean personInView(LivingEntity person, double distanceSq, double facingDot) {
        return Sight.humanInView(person.isAlive() && !person.isSleeping() && !(person instanceof HumanNpc npc && npc.resting()), distanceSq, facingDot);
    }

    // sound

    /** How this body perceived a sound made at a fixture; null when it neither saw nor heard it. */
    public static Via perceives(YukkuriEntity body, BlockPos source, Cue cue) {
        return perceives(body, Vec3.atCenterOf(source), source, cue);
    }

    /** How this body perceived a sound made at {@code at} ({@code accept}: the block it comes from, if any); null when it neither saw nor heard it. */
    public static Via perceives(YukkuriEntity body, Vec3 at, BlockPos accept, Cue cue) {
        if (!body.isAlive() || body.body().dying()) return null;
        if (sees(body, at, accept, cue.need)) return Via.SAW;
        return hears(body, at, accept, cue) ? Via.HEARD : null;
    }

    /**
     * Whether this body hears a cue made at {@code at}, by sound alone (sight is never asked: a body that could see the source but is
     * hard of hearing, or behind glass, does not hear). The one hearing check for a sound that must be heard to be answered.
     */
    public static boolean hears(YukkuriEntity body, Vec3 at, BlockPos accept, Cue cue) {
        return hears(body, at, accept, cue, 1.0);
    }

    /** As {@link #hears(YukkuriEntity, Vec3, BlockPos, Cue)}, scaling carry by {@code scale} (e.g. how absorbed the listener is). */
    public static boolean hears(YukkuriEntity body, Vec3 at, BlockPos accept, Cue cue, double scale) {
        if (!body.isAlive() || body.body().dying() || scale <= 0) return false;
        boolean asleep = !awake(body);
        if (asleep && !cue.loud) return false; // a mild sound does not wake a sleeper, so it cannot be answered in its sleep
        var personality = body.life().personality();
        boolean salient = felt(body, cue.need), panicking = body.isPanicking();
        double distance = body.distanceToSqr(at);
        if (!Hearing.audible(Hearing.radius(cue.loudness * scale, personality.boldness(), salient, asleep, panicking, 0), distance)) return false;
        int layers = layers(body.level(), at, accept, body);
        return Hearing.audible(Hearing.radius(cue.loudness * scale, personality.boldness(), salient, asleep, panicking, layers), distance);
    }

    /** Sound-ray origin for an entity, lifted above its supporting floor plane (mid-body, at least {@link Hearing#FLOOR_CLEARANCE}). */
    public static Vec3 soundPoint(Entity source) {
        return new Vec3(source.getX(), Hearing.soundY(source.getY(), source.getBbHeight()), source.getZ());
    }

    /**
     * How strongly a sleeper hears/feels an approaching {@code mover} within {@code maxRange} open-air blocks,
     * halved per solid wall layer (0 when out of earshot or behind too many walls).
     */
    public static double approachProximity(YukkuriEntity sleeper, LivingEntity mover, double maxRange) {
        if (!mover.isAlive() || mover.isSpectator() || sleeper.level() != mover.level()) return 0;
        return approachProximity(sleeper, mover.position(), soundPoint(mover), maxRange);
    }

    /** Point-based variant used when the emitter has just died (e.g. dying kin) so its final sound still carries. */
    public static double approachProximity(YukkuriEntity sleeper, Vec3 at, Vec3 rayFrom, double maxRange) {
        if (!sleeper.isAlive() || sleeper.body().dying() || maxRange <= 0) return 0;
        double distSq = sleeper.distanceToSqr(at);
        if (distSq > maxRange * maxRange) return 0;
        int layers = layers(sleeper.level(), rayFrom, null, sleeper);
        double effRange = maxRange * Math.pow(.5, Math.min(Math.max(layers, 0), Hearing.MAX_LAYERS));
        if (distSq > effRange * effRange) return 0;
        return Math.clamp(1.0 - Math.sqrt(distSq) / effRange, 0.0, 1.0);
    }

    /** Every yukkuri within the longest carry of the cue (any ear), for the caller to ask {@link #hears} of each. */
    public static List<YukkuriEntity> withinReach(ServerLevel level, Vec3 at, Cue cue, YukkuriEntity initiator) {
        double reach = Math.max(SEARCH, Hearing.radius(cue.loudness, 0, cue.need != null, false, false, 0));
        return level.getEntitiesOfClass(YukkuriEntity.class, new AABB(at, at).inflate(reach), y -> y != initiator);
    }

    /** Every body that saw or heard the cue, each with how. One call at the moment of the event. */
    public static List<Witness> witnesses(ServerLevel level, BlockPos source, Cue cue) {
        return witnesses(level, Vec3.atCenterOf(source), source, cue, null);
    }

    public static List<Witness> witnesses(ServerLevel level, Vec3 at, BlockPos accept, Cue cue) {
        return witnesses(level, at, accept, cue, null);
    }

    /** As above, never counting {@code initiator} (the body that made the event, which does not witness itself); null for none. */
    public static List<Witness> witnesses(ServerLevel level, Vec3 at, BlockPos accept, Cue cue, YukkuriEntity initiator) {
        var found = new ArrayList<Witness>();
        for (var body : withinReach(level, at, cue, initiator)) {
            var via = perceives(body, at, accept, cue);
            if (via != null) found.add(new Witness(body, via));
        }
        return found;
    }

    /** How a human or other living listener perceived a spoken cue from {@code speaker}: line of sight within loudness, or heard through walls. */
    public static Via perceives(LivingEntity listener, Entity speaker, Cue cue) {
        if (!listener.isAlive() || listener.isSleeping() && !cue.loud || listener.level() != speaker.level()) return null;
        var at = speaker.getEyePosition();
        double distance = listener.distanceToSqr(at);
        if (!listener.isSleeping() && distance <= cue.loudness * cue.loudness && listener.hasLineOfSight(speaker)) return Via.SAW;
        if (!Hearing.audible(Hearing.radius(cue.loudness, 50, false, listener.isSleeping(), false, 0), distance)) return null;
        int layers = layers(listener.level(), at, null, listener);
        return Hearing.audible(Hearing.radius(cue.loudness, 50, false, listener.isSleeping(), false, layers), distance) ? Via.HEARD : null;
    }

    /** Walls a sound passes on its way to this body's ear. */
    public static int wallLayers(Level level, Vec3 at, BlockPos accept, LivingEntity body) {
        return layers(level, at, accept, body);
    }

    /** Solid cells (full blocks other than leaves, glass, shut doors) between source and ear; open-sky pits also carry sound up through their mouth. */
    private static int layers(Level level, Vec3 at, BlockPos accept, LivingEntity body) {
        var earPos = body.getEyePosition();
        var source = BlockPos.containing(at);
        var ear = BlockPos.containing(earPos);
        int direct = rayWalls(level, at, earPos, source, accept, ear);
        if (direct <= 0 || Math.abs(earPos.y - at.y) < 3.0) return direct;
        Vec3 lower = at.y < earPos.y ? at : earPos;
        Vec3 upper = at.y < earPos.y ? earPos : at;
        Vec3 mouth = new Vec3(lower.x, upper.y, lower.z);
        int up = rayWalls(level, lower, mouth, source, accept, ear);
        int across = rayWalls(level, mouth, upper, source, accept, ear);
        return Hearing.shaftLayers(direct, up, across);
    }

    private static int rayWalls(Level level, Vec3 from, Vec3 to, BlockPos source, BlockPos accept, BlockPos ear) {
        int[] walls = {0};
        BlockGetter.traverseBlocks(from, to, level, (world, pos) -> {
            if (!pos.equals(source) && !pos.equals(accept) && !pos.equals(ear) && wall(world, pos)) walls[0]++;
            return null;
        }, world -> null);
        return walls[0];
    }

    private static boolean wall(Level level, BlockPos pos) {
        var state = level.getBlockState(pos);
        if (state.is(BlockTags.LEAVES)) return false; // foliage lets a voice through
        return state.isCollisionShapeFullBlock(level, pos) || state.is(Tags.Blocks.GLASS_PANES) || state.getBlock() instanceof DoorBlock && !state.getValue(DoorBlock.OPEN);
    }
}
