package io.github.longshou.mcyukkuri.subspecies;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.level.biome.Biome;

/**
 * Server-owned clock of the shell clip, whose markers time it: shut from {@code inside} (held there for as long as the shell stays
 * shut), peeking from {@code out}, up again from {@code rise}. Rain avoidance and the damage multiplier are project design.
 */
public final class ShellRetraction {
    private static final ClipMarkers.Clip CLIP = ClipMarkers.of(YukkuriAction.SHELL_RETRACT.id());
    private static final int INSIDE = CLIP.ticks("inside"), OUT = CLIP.ticks("out"), RISE = CLIP.ticks("rise"), END = CLIP.length();
    /** Fright left when the shell opens: the peek and the look round belong to its tail, the rise comes after it. */
    private static final int OPENS = 46;
    private final YukkuriEntity entity;
    private int frame = -1;
    private long lastTick = Long.MIN_VALUE;

    public ShellRetraction(YukkuriEntity entity) { this.entity = entity; }
    public boolean hasShell() {
        return entity.subspecies().kind() == SubspeciesLife.Kind.SHELL_MARISA && entity.life().hasAccessory();
    }
    public boolean available() {
        return hasShell() && entity.isAlive() && !entity.inert() && !entity.isInWaterOrBubble() && !entity.isOnFire()
                && !entity.isPassenger() && !entity.operations().active() && !entity.isCommandPlaying();
    }
    public boolean exposedRain() {
        var pos = entity.blockPosition();
        return entity.level().isRainingAt(pos)
                && entity.level().getBiome(pos).value().getPrecipitationAt(pos) == Biome.Precipitation.RAIN;
    }
    private boolean rainWanted() {
        var life = entity.life();
        return exposedRain() && !life.hasUrgentNeed() && life.nutrition() >= 45 && life.energy() >= 35
                && life.toiletPressure() < 70 && life.dryness() < 40 && !life.isSleeping() && life.mealTicks() == 0
                && !life.temperature().cold() && !life.temperature().hot()
                && life.activity().equals(Behaviors.IDLE) && !entity.family().active();
    }
    public boolean active() { return frame >= 0; }
    /** Whether it looks out or rises: from here the clip's own faces show, while the shell shuts it keeps the face of what startled it. */
    public boolean emerging() { return frame >= OUT; }
    public boolean controlsMovement() {
        return available() && (active() || entity.isPanicking() || rainWanted());
    }
    public void reset() { frame = -1; lastTick = Long.MIN_VALUE; }

    /** Rain itself never extends the fright timer. */
    public void tick(int frightTicks) {
        if (entity.level().isClientSide) return;
        if (!available()) {
            if(active())GameplayLog.limited(entity,"shell","interrupted",1200,
                    "retraction interrupted frame={} water={} fire={} passenger={}", () -> new Object[]{frame,entity.isInWaterOrBubble(),entity.isOnFire(),entity.isPassenger()});
            reset(); return;
        }
        boolean wasActive=active();
        long now = entity.level().getGameTime();
        int step = now == lastTick ? 0 : 1; lastTick = now;
        boolean hold = frightTicks > OPENS || rainWanted();
        if (frame < 0) { if (hold) frame = 0; }
        else if (frame < INSIDE) frame += step;  // a snap already under way always shuts
        else if (hold) frame = frame < OUT ? INSIDE : snapFrame(frame);
        else {
            frame = Math.max(OUT, frame+step);
            if (frame >= END) frame = -1;
        }
        if (active()) { entity.getNavigation().stop(); entity.poseShellRetraction(frame); }
        if(wasActive!=active())GameplayLog.limited(entity,"shell",active()?"started":"ended",1200,
                "retraction active={} reason={} frightTicks={}",active(),active()?(frightTicks>OPENS?"fright":"rain"):"emerged",frightTicks);
    }

    /** Startled again on its way out: the snap goes on from about as far as the shell stands open, half way while it peeks. */
    private static int snapFrame(int outward) {
        return outward < RISE ? INSIDE/2 : Math.round((END-outward)*INSIDE/2f/(END-RISE));
    }
    public boolean protects(DamageSource source) {
        if (!hasShell() || entity.isInWaterOrBubble() || entity.isOnFire()
                || source.is(DamageTypeTags.IS_FIRE) || source.is(DamageTypeTags.IS_DROWNING)
                || !externalBlow(source)
                || !(active() || entity.isCommandPlaying())
                || !entity.getAnimationId().equals(YukkuriAction.SHELL_RETRACT.id())) return false;
        long elapsed = entity.level().getGameTime()-entity.getAnimationStartTick();
        if (elapsed < 0) return false;
        if (!active()) elapsed %= YukkuriAction.SHELL_RETRACT.durationTicks();
        return elapsed >= INSIDE && elapsed <= RISE;  // the body stays under the shell until it rises
    }

    /** A shell absorbs external blows, never internal physiology or unknown generic damage. */
    private static boolean externalBlow(DamageSource source) {
        return source.is(DamageTypeTags.IS_PROJECTILE) || source.is(DamageTypeTags.IS_EXPLOSION)
                || source.is(DamageTypeTags.IS_FALL) || source.is(DamageTypes.PLAYER_ATTACK)
                || source.is(DamageTypes.MOB_ATTACK) || source.is(DamageTypes.MOB_ATTACK_NO_AGGRO)
                || source.is(DamageTypes.FLY_INTO_WALL) || source.is(DamageTypes.FALLING_BLOCK)
                || source.is(DamageTypes.FALLING_ANVIL) || source.is(DamageTypes.FALLING_STALACTITE)
                || source.is(DamageTypes.STALAGMITE) || source.is(DamageTypes.CACTUS)
                || source.is(DamageTypes.SWEET_BERRY_BUSH);
    }
}
