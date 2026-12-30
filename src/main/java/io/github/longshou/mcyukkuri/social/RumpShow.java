package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.Participation;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.pet.rules.HouseRule;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;

/**
 * One rump dance being shown, wherever the dancer stands (a daily-life session on the ground, a seat in its hull): the house rule it
 * breaks, its audience by sight, the roll that lets a body without self-control go, and what dancing it to its end earns. Who moves
 * the body and plays the clip is the caller's.
 */
public final class RumpShow {
    /** How far a dance is seen and answered by the bodies about it. */
    private static final double WATCH_RANGE = 8;

    private final YukkuriEntity dancer;
    private final Entity companion;
    /** The house rule this dance breaks and the owner it was broken against, until the breach is on record (its first shake). */
    private HouseRule rule;
    private UUID ruleOwner;
    /** Acquainted watchers that saw the dance (one affinity bump each when it is over). */
    private final Set<UUID> watchers = new HashSet<>();
    private int shakes;

    RumpShow(YukkuriEntity dancer, Entity companion) {
        this.dancer = dancer;
        this.companion = companion;
    }

    /** The dance breaks {@code rule} against its owner: put on record at the first shake. */
    void breaks(HouseRule rule, UUID owner) { this.rule = rule; this.ruleOwner = owner; }

    /** The one it shows its rump to (an owner who asked, a companion), or null alone. */
    public Entity companion() { return companion; }

    public int shakes() { return shakes; }

    /** One tick of shaking: the first puts a broken rule on record, every 40th shows it to its audience. False when it ends here (a shy
     *  dancer saw a stranger watching). */
    public boolean shake() {
        shakes++;
        if (shakes == 1 && rule != null && dancer.pet().ownedBy(ruleOwner) && !dancer.pet().conscience().breach(rule)) ruleOwner = null;
        return shakes % 40 != 1 || !watched();
    }

    /**
     * The audience, by sight: the companion answers every beat by how well it knows the dancer (as at a song), and any other body that
     * sees it and is acquainted smiles and is remembered for the small fondness the dance earns at its end. A shy dancer that sees a
     * stranger watching flushes (true: it stops).
     */
    private boolean watched() {
        var level = (ServerLevel) dancer.level();
        var data = YukkuriWorldData.get(level);
        level.sendParticles(ParticleTypes.NOTE, dancer.getX(), dancer.getEyeY() + .2, dancer.getZ(), 1, .15, .05, .15, 0);
        for (var watcher : level.getEntitiesOfClass(YukkuriEntity.class, dancer.getBoundingBox().inflate(WATCH_RANGE),
                w -> w != dancer && Participation.seesAsObserver(w))) {
            if (!Senses.sees(watcher, dancer)) continue;
            if (RumpDancer.shy(dancer) && watcher != companion && Senses.sees(dancer, watcher) && !Bonds.comfortFamily(dancer, watcher)
                    && data.affinity(dancer.getUUID(), watcher.getUUID()) < BondLevels.AFFINITY_ACQUAINTED) {
                GameplayLog.event(dancer, "daily", "rump dance shy stranger={} contact={}", watcher.getUUID(), shakes);
                Performances.play(dancer, "joy.shy_rump", Facts.of(""));
                return true;
            }
            if (!Participation.audience(watcher, true) || watcher.expedition().active()) continue;
            boolean known = data.affinity(watcher.getUUID(), dancer.getUUID()) >= BondLevels.AFFINITY_ACQUAINTED;
            if (watcher != companion && !known) continue;
            // It smiles at every beat and says its word once a dance.
            if (known) Performances.play(watcher, "joy.known_rump", Facts.of(watchers.add(watcher.getUUID()) ? "audience_cheer_dance" : ""));
            else Performances.play(watcher, "neutral.peer_answer", Facts.of(watchers.add(watcher.getUUID()) ? "audience_cheer_dance" : ""));
            level.sendParticles(ParticleTypes.NOTE, watcher.getX(), watcher.getEyeY() + .1, watcher.getZ(), 1, .05, .05, .05, 0);
        }
        return false;
    }

    /** Every {@link RumpDance#LOOSEN_INTERVAL} shakes, a body without self-control that carries a load may let it go: whether it does now.
     *  The release itself is the caller's (where it stands, or over its hull's rim). */
    public boolean loosens() {
        if (shakes % RumpDance.LOOSEN_INTERVAL != 0) return false;
        double chance = RumpDance.loosenChance(dancer.life().personality().selfControl(), dancer.life().bowel());
        return chance > 0 && dancer.getRandom().nextDouble() < chance;
    }

    /** The chance its last {@link #loosens} rolled against, for the log. */
    public double loosenChance() { return RumpDance.loosenChance(dancer.life().personality().selfControl(), dancer.life().bowel()); }

    /** Danced to its end: the leisure is had (boredom, a little energy), the dancer is lighter (stress relief) and each acquainted body
     *  that watched likes it a little more. */
    public void finished() {
        DailyLife.complete(dancer, DailyLife.Kind.DANCE, 0, true);
        float before = dancer.mind().unease();
        dancer.mind().add(-3, "rump_dance");
        int fond = 0;
        for (var id : watchers) {
            if (!(((ServerLevel) dancer.level()).getEntity(id) instanceof YukkuriEntity watcher) || !watcher.isAlive()) continue;
            watcher.life().personality().relationshipChanged(dancer.getUUID(), 1, 0);
            fond++;
        }
        GameplayLog.event(dancer, "daily", "rump dance done stress={} -> {} watchers={} fond={}", Math.round(before),
                Math.round(dancer.mind().unease()), watchers.size(), fond);
    }
}
