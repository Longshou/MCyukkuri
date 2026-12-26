package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.intent.Conductor;
import io.github.longshou.mcyukkuri.life.Participation;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.social.Temperament;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/**
 * Shared one-time reaction for a mate that sees its brood's young for the first time without having perceived the birth
 * (land and water alike). Evidence is actually seeing at least one living, landed baby of the brood; it runs once per
 * brood (persisted on {@link FamilyData.Brood#fatherMetLate}).
 *
 * <p>Sequence: surprise on spotting the first newborn -> looks at each visible sibling in turn -> goes to the mother
 * (walk on land, paddle in {@code aquatic/LateBirthBoat}) -> reacts by temperament (overjoyed, sorry to have missed
 * it, or careless boast pretending it was there all along).</p>
 */
public final class LateFather {
    public enum Feeling { OVERJOYED, SORRY, BOAST }
    public enum Phase { NONE, SURPRISE, LOOK_EACH, TO_MOTHER, GREET_MOTHER, DONE }

    /** Pure temperament decision kept in its own nested class so unit tests never load {@link YukkuriEntity}. */
    static final class Rules {
        private Rules() {}

        /** Continuous temperament pick: careless/impulsive boasts, clever/timid/caring apologises, warm/attached rejoices. */
        static Feeling feeling(Temperament t) {
            double boast = .50 * (1 - t.patient()) + .30 * t.cocky() + .20 * (1 - t.attached());
            double sorry = .45 * t.clever() + .35 * t.timid() + .20 * t.caring();
            double joy = .45 * t.attached() + .35 * Temperament.ramp(t.friendliness(), 20, 80) + .20 * (1 - t.timid());
            if (boast > sorry && boast > joy) return Feeling.BOAST;
            return sorry > joy ? Feeling.SORRY : Feeling.OVERJOYED;
        }
    }

    private static final int SURPRISE_TICKS = 30, LOOK_TICKS = 22, APPROACH_LIMIT = 200, GREET_MIN = 35, GREET_MAX = 55;
    private static final double MOTHER_RANGE = 24.0;

    private UUID broodId, motherId;
    private List<UUID> children = List.of();
    private Feeling feeling;
    private Phase phase = Phase.NONE;
    private int phaseTicks, lookIndex;
    private boolean playedPhase;

    public LateFather() {}

    /**
     * Completed brood whose mate is {@code father}, that he neither perceived at birth nor already discovered late,
     * with at least one living landed baby currently seen by him. Pure read.
     */
    public static FamilyData.Brood findBrood(YukkuriEntity father) {
        if (!(father.level() instanceof ServerLevel level) || !father.family().adult() || !Senses.awake(father)
                || father.inert() || father.life().hasUrgentNeedBesidesWet() || Conductor.roleOf(father) != null) {
            return null;
        }
        long now = level.getGameTime();
        for (var brood : FamilyData.get(level).unseenCompletedBroodsFor(father.getUUID())) {
            if (level.getEntity(brood.mother) instanceof YukkuriEntity mother && mother.isAlive()) {
                var running = mother.family().liveBirth();
                if (running != null && running.welcome(now) != null) continue;
            }
            if (seenBabies(father, brood).isEmpty()) continue;
            return brood;
        }
        return null;
    }

    /** Living, landed babies of {@code brood} that {@code father} actually sees now, nearest first. */
    private static List<YukkuriEntity> seenBabies(YukkuriEntity father, FamilyData.Brood brood) {
        var level = (ServerLevel) father.level();
        var seen = new ArrayList<YukkuriEntity>();
        for (var c : brood.children) {
            if (!c.born || !c.landed) continue;
            if (!(level.getEntity(c.id) instanceof YukkuriEntity kid) || !kid.isAlive()) continue;
            if (kid.family().stage() != FamilyLife.Stage.BABY) continue;
            if (Senses.sees(father, kid)) seen.add(kid);
        }
        seen.sort(Comparator.comparingDouble(father::distanceToSqr));
        return seen;
    }

    /** Living, landed babies of {@code brood} that are alive in the same level within range, nearest first. */
    private static List<UUID> collectSiblings(YukkuriEntity father, FamilyData.Brood brood) {
        var level = (ServerLevel) father.level();
        var list = new ArrayList<YukkuriEntity>();
        for (var c : brood.children) {
            if (!c.born || !c.landed) continue;
            if (!(level.getEntity(c.id) instanceof YukkuriEntity kid) || !kid.isAlive()) continue;
            if (kid.family().stage() != FamilyLife.Stage.BABY) continue;
            if (Senses.sees(father, kid) || father.distanceTo(kid) <= 12 && father.hasLineOfSight(kid)) list.add(kid);
        }
        list.sort(Comparator.comparingDouble(father::distanceToSqr));
        return list.stream().map(YukkuriEntity::getUUID).toList();
    }

    public Phase phase() { return phase; }
    public boolean active() { return phase != Phase.NONE && phase != Phase.DONE; }
    public UUID motherId() { return motherId; }

    /** Target entity to look at or turn toward during the current non-travel phase, or null. */
    public YukkuriEntity currentFocus(YukkuriEntity father) {
        if (!(father.level() instanceof ServerLevel level)) return null;
        if (phase == Phase.SURPRISE || phase == Phase.LOOK_EACH) {
            while (lookIndex < children.size()) {
                if (level.getEntity(children.get(lookIndex)) instanceof YukkuriEntity kid && kid.isAlive()) return kid;
                lookIndex++;
            }
            return null;
        }
        if (phase == Phase.TO_MOTHER || phase == Phase.GREET_MOTHER) {
            if (motherId != null && level.getEntity(motherId) instanceof YukkuriEntity m && m.isAlive()) return m;
            if (!children.isEmpty() && level.getEntity(children.getFirst()) instanceof YukkuriEntity k && k.isAlive()) return k;
        }
        return null;
    }

    /** Commits the one-time late discovery occasion for {@code brood}. */
    public boolean begin(YukkuriEntity father, FamilyData.Brood brood) {
        if (!(father.level() instanceof ServerLevel level) || brood == null || brood.fatherMetLate || brood.fatherAtBirth) {
            return false;
        }
        var siblings = collectSiblings(father, brood);
        if (siblings.isEmpty()) return false;
        FamilyData.get(level).markFatherMetLate(brood);
        broodId = brood.id;
        motherId = brood.mother;
        children = siblings;
        feeling = Rules.feeling(father.life().personality().temperament());
        phase = Phase.SURPRISE;
        phaseTicks = 0;
        lookIndex = 0;
        playedPhase = false;
        GameplayLog.event(father, "family", "late birth discovered brood={} mother={} seen={} feeling={} aboard={}",
                broodId, motherId, children.size(), feeling, father.isPassenger());
        return true;
    }

    /**
     * Advances non-travel phases ({@code SURPRISE}, {@code LOOK_EACH}, {@code GREET_MOTHER}) and decides when to move past
     * {@code TO_MOTHER}. Returns the desired yaw to turn to (or {@code Float.NaN} when none is requested), and transitions
     * to {@link Phase#DONE} when complete. Callers handle {@link Phase#TO_MOTHER} with their own locomotion (walk or paddle).
     */
    public float step(YukkuriEntity father) {
        if (!active() || !(father.level() instanceof ServerLevel level)) return Float.NaN;
        if (!playedPhase) {
            playedPhase = true;
            switch (phase) {
                case SURPRISE -> Performances.play(father, "fear.late_birth_surprise", Facts.of("late_birth_surprise"));
                case LOOK_EACH -> Performances.play(father, "neutral.newborn_curious", Facts.of(""));
                case GREET_MOTHER -> {
                    var target = currentFocus(father);
                    switch (feeling) {
                        case OVERJOYED -> {
                            Performances.play(father, "joy.late_birth_overjoyed", Facts.of("late_birth_overjoyed").to(target));
                            BirthStaging.affection(father);
                        }
                        case SORRY -> Performances.play(father, "sad.late_birth_sorry", Facts.of("late_birth_sorry").to(target));
                        case BOAST -> Performances.play(father, "joy.late_birth_boast", Facts.of("late_birth_boast").to(target));
                    }
                    for (var id : children) {
                        if (level.getEntity(id) instanceof YukkuriEntity kid && kid.isAlive()) {
                            father.family().headcount().memory().look(kid);
                        }
                    }
                    GameplayLog.event(father, "family", "late birth reacted brood={} mother={} feeling={} aboard={}",
                            broodId, motherId, feeling, father.isPassenger());
                }
                default -> { }
            }
        }
        phaseTicks++;
        switch (phase) {
            case SURPRISE -> {
                var kid = currentFocus(father);
                float yaw = look(father, kid);
                if (phaseTicks >= SURPRISE_TICKS) enter(Phase.LOOK_EACH);
                return yaw;
            }
            case LOOK_EACH -> {
                var kid = currentFocus(father);
                if (kid == null) { enterMotherOrGreet(father); return Float.NaN; }
                float yaw = look(father, kid);
                if (phaseTicks == 1) {
                    GameplayLog.event(father, "family", "late birth looked brood={} child={} index={}",
                            broodId, kid.getUUID(), lookIndex);
                }
                if (phaseTicks >= LOOK_TICKS) {
                    lookIndex++;
                    phaseTicks = 0;
                    if (lookIndex >= children.size()) enterMotherOrGreet(father);
                }
                return yaw;
            }
            case TO_MOTHER -> {
                var m = mother(level);
                if (m == null || father.distanceTo(m) > MOTHER_RANGE || phaseTicks >= APPROACH_LIMIT) {
                    enter(Phase.GREET_MOTHER);
                }
                return Float.NaN;
            }
            case GREET_MOTHER -> {
                var target = currentFocus(father);
                float yaw = look(father, target);
                if (phaseTicks >= GREET_MAX || phaseTicks >= GREET_MIN && !father.hasReaction()) {
                    phase = Phase.DONE;
                }
                return yaw;
            }
            default -> { return Float.NaN; }
        }
    }

    /** Marks the {@code TO_MOTHER} approach complete once the caller has brought the mate close enough to the mother. */
    public void arrivedAtMother() {
        if (phase == Phase.TO_MOTHER) enter(Phase.GREET_MOTHER);
    }

    private void enterMotherOrGreet(YukkuriEntity father) {
        var m = motherId != null && father.level() instanceof ServerLevel level ? mother(level) : null;
        if (m == null || father.distanceTo(m) > MOTHER_RANGE) {
            enter(Phase.GREET_MOTHER);
        } else {
            enter(Phase.TO_MOTHER);
        }
    }

    private YukkuriEntity mother(ServerLevel level) {
        return motherId != null && level.getEntity(motherId) instanceof YukkuriEntity m && m.isAlive() ? m : null;
    }

    private void enter(Phase next) {
        phase = next;
        phaseTicks = 0;
        playedPhase = false;
    }

    private static float look(YukkuriEntity father, YukkuriEntity target) {
        if (target == null) return Float.NaN;
        Vec3 eye = target.getEyePosition();
        father.getLookControl().setLookAt(eye.x, eye.y, eye.z, 25, 25);
        return SurfaceApproach.yaw(father.position(), target.position());
    }

    public void clear() {
        broodId = motherId = null;
        children = List.of();
        feeling = null;
        phase = Phase.NONE;
        phaseTicks = lookIndex = 0;
        playedPhase = false;
    }

    /** Land {@link TableauAttendee} wrapper driven by {@link FamilyLife.Task#ATTEND}. */
    static final class LandAttendance implements TableauAttendee {
        private final FamilyLife o;
        private final LateFather state = new LateFather();
        private FamilyData.Brood pending;
        private Vec3 stand;
        private YukkuriEntity standFor;

        LandAttendance(FamilyLife owner) { o = owner; }

        @Override public Vec3 standingAt() { return o.task() == FamilyLife.Task.ATTEND ? stand : null; }

        @Override public YukkuriEntity pick() {
            var e = o.entity();
            if (e.level().isClientSide || o.laboring() || e.isPassenger() || !Participation.physicallyPresent(e)
                    || e.offering().active() || !FamilyLife.ordinaryLandFree(e) || o.carry().carrying()) {
                pending = null;
                return null;
            }
            pending = findBrood(e);
            if (pending == null) return null;
            if (o.level().getEntity(pending.mother) instanceof YukkuriEntity m && m.isAlive()) return m;
            var babies = seenBabies(e, pending);
            return babies.isEmpty() ? null : babies.getFirst();
        }

        @Override public void begin(YukkuriEntity centre) {
            stand = null;
            standFor = null;
            var brood = pending != null ? pending : findBrood(o.entity());
            pending = null;
            if (!state.begin(o.entity(), brood)) o.stop();
        }

        @Override public boolean canContinue() {
            var e = o.entity();
            return state.active() && !e.isPassenger() && Participation.physicallyPresent(e)
                    && !e.offering().active() && FamilyLife.ordinaryLandFree(e);
        }

        @Override public void tick() {
            var e = o.entity();
            float yaw = state.step(e);
            if (!state.active()) { o.stop(); return; }
            if (state.phase() == Phase.TO_MOTHER) {
                var m = state.motherId() != null && o.level().getEntity(state.motherId()) instanceof YukkuriEntity found && found.isAlive() ? found : null;
                if (m == null || e.distanceTo(m) <= 2.2) {
                    SurfaceApproach.stopWalking(e);
                    state.arrivedAtMother();
                    return;
                }
                if (stand == null || standFor != m || stand.distanceTo(m.position()) > 1.5) {
                    standFor = m;
                    stand = SurfaceApproach.beside(e, m.position(),
                            Math.max(1.4, (e.getBbWidth() + m.getBbWidth()) / 2.0 + 0.6), m, at -> true);
                }
                if (stand == null) { state.arrivedAtMother(); return; }
                var res = SurfaceApproach.walkResult(e, stand, m, 1.0);
                if (res == SurfaceApproach.Result.ARRIVED || res == SurfaceApproach.Result.BLOCKED) {
                    SurfaceApproach.stopWalking(e);
                    state.arrivedAtMother();
                }
                return;
            }
            SurfaceApproach.stopWalking(e);
            if (Float.isFinite(yaw)) o.face(yaw);
        }

        @Override public void stop() {
            SurfaceApproach.stopWalking(o.entity());
            state.clear();
            pending = null;
            stand = null;
            standFor = null;
        }
    }
}
