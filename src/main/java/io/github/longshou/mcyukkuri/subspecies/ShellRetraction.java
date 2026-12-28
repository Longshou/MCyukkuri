package io.github.longshou.mcyukkuri.subspecies;

import io.github.longshou.mcyukkuri.body.BodyHit;
import io.github.longshou.mcyukkuri.body.InjuryModel;
import io.github.longshou.mcyukkuri.body.WoundPlacement;
import io.github.longshou.mcyukkuri.body.WoundSurface;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.headwear.ShellHitGeometry;
import io.github.longshou.mcyukkuri.headwear.ShellLife;
import io.github.longshou.mcyukkuri.life.YukkuriLife;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Server-owned clock of the shell clip, whose markers time it: shut from {@code inside} (held there for as long as the shell stays
 * shut), peeking from {@code out}, up again from {@code rise}. Also owns the one posed ray test deciding whether a blow,
 * projectile or shove meets the shell or the body first (replacing the earlier halved-damage rule).
 */
public final class ShellRetraction {
    private static final String SHELL_PROP = "accessory_marisa_tsumuri";
    private static final ClipMarkers.Clip CLIP = ClipMarkers.of(YukkuriAction.SHELL_RETRACT.id());
    private static final int INSIDE = CLIP.ticks("inside"), OUT = CLIP.ticks("out"), RISE = CLIP.ticks("rise"), END = CLIP.length();
    /** Fright left when the shell opens: the peek and the look round belong to its tail, the rise comes after it. */
    private static final int OPENS = 46;
    private final YukkuriEntity entity;
    private int frame = -1;
    private long lastTick = Long.MIN_VALUE;

    /** World-space result of testing a blow/shove ray against the posed shell and body meshes. */
    public record ShellHit(ShellHitGeometry.Target target, Vec3 point, Vec3 normal) {
        public static final ShellHit MISS = new ShellHit(ShellHitGeometry.Target.MISS, null, null);
    }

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

    /** Directional physical blows, projectiles and contacts tested against the shell vs body geometry. */
    public boolean isDirectionalBlow(DamageSource source, BodyHit.Kind kind) {
        if (kind == BodyHit.Kind.INTERNAL || kind == BodyHit.Kind.TERMINAL || kind == BodyHit.Kind.ATTACHMENT) return false;
        if (InjuryModel.attrition(source) || InjuryModel.underfoot(source) || YukkuriLife.isWaterDamage(source)) return false;
        if (source.is(DamageTypeTags.IS_DROWNING) || source.is(DamageTypeTags.IS_FIRE) || source.is(DamageTypeTags.IS_FALL)) return false;
        return source.is(DamageTypeTags.IS_PROJECTILE) || source.is(DamageTypeTags.IS_EXPLOSION)
                || source.is(DamageTypes.PLAYER_ATTACK) || source.is(DamageTypes.MOB_ATTACK) || source.is(DamageTypes.MOB_ATTACK_NO_AGGRO)
                || source.is(DamageTypes.FLY_INTO_WALL) || source.is(DamageTypes.FALLING_BLOCK)
                || source.is(DamageTypes.FALLING_ANVIL) || source.is(DamageTypes.FALLING_STALACTITE)
                || source.is(DamageTypes.STALAGMITE) || source.is(DamageTypes.CACTUS)
                || source.is(DamageTypes.SWEET_BERRY_BUSH);
    }

    /** Test a damage source's ray against the posed shell and body skin meshes. */
    public ShellHit hitTest(DamageSource source) {
        if (!hasShell()) return ShellHit.MISS;
        var ray = WoundPlacement.sourceRay(entity, source);
        var toWorld = WoundPlacement.transform(entity);
        return castModelRay(ray.origin(), ray.direction(), ray.pose(), toWorld, true);
    }

    /** Test a shove coming from {@code pusher} toward this body against the posed shell and body skin meshes. */
    public ShellHit hitTestShove(LivingEntity pusher) {
        if (!hasShell() || pusher == null) return ShellHit.MISS;
        Vec3 from = pusher.getEyePosition();
        Vec3 dir = entity.getBoundingBox().getCenter().subtract(from);
        if (dir.lengthSqr() < 1e-8) return ShellHit.MISS;
        dir = dir.normalize();
        var toWorld = WoundPlacement.transform(entity);
        var inv = new Matrix4f(toWorld).invert();
        var o = inv.transformPosition(from.subtract(entity.position()).toVector3f());
        var d = inv.transformDirection(dir.toVector3f()).normalize();
        return castModelRay(o, d, WoundPlacement.pose(entity), toWorld, false);
    }

    private ShellHit castModelRay(Vector3f origin, Vector3f direction, Matrix4f[] pose, Matrix4f toWorld, boolean centerFallback) {
        var mesh = WoundSurface.get(entity.subspecies().assetId());
        int shellBone = mesh.boneIndex("shell");
        if (shellBone < 0 || shellBone >= pose.length) return ShellHit.MISS;
        var shell = ShellHitGeometry.prop(SHELL_PROP);
        var wounds = entity.body().wounds();
        float pregnancy = entity.livePregnancyProgress();
        ShellHitGeometry.Hit sHit = shell.ray(origin, direction, pose[shellBone]);
        WoundSurface.Hit bHit = mesh.ray(origin, direction, pose, wounds, pregnancy);
        var pick = ShellHitGeometry.pick(sHit == null ? Float.POSITIVE_INFINITY : sHit.distance(),
                bHit == null ? Float.POSITIVE_INFINITY : bHit.distance());
        if (pick == ShellHitGeometry.Target.MISS && centerFallback) {
            var center = new Matrix4f(toWorld).invert()
                    .transformPosition(entity.getBoundingBox().getCenter().subtract(entity.position()).toVector3f());
            var aimed = center.sub(origin);
            if (aimed.lengthSquared() > 1e-8f) {
                aimed.normalize();
                sHit = shell.ray(origin, aimed, pose[shellBone]);
                bHit = mesh.ray(origin, aimed, pose, wounds, pregnancy);
                pick = ShellHitGeometry.pick(sHit == null ? Float.POSITIVE_INFINITY : sHit.distance(),
                        bHit == null ? Float.POSITIVE_INFINITY : bHit.distance());
            }
        }
        if (pick == ShellHitGeometry.Target.SHELL && sHit != null) {
            var pt = toWorld.transformPosition(new Vector3f(sHit.x(), sHit.y(), sHit.z()));
            var n = toWorld.normal().transformDirection(new Vector3f(sHit.nx(), sHit.ny(), sHit.nz()));
            if (n.lengthSquared() > 1e-12f) n.normalize();
            return new ShellHit(ShellHitGeometry.Target.SHELL, entity.position().add(pt.x, pt.y, pt.z), new Vec3(n.x, n.y, n.z));
        }
        return new ShellHit(pick, null, null);
    }

    /** Called when a shove lands against this individual: damages only the shell if the shove meets the shell first. */
    public boolean shoved(LivingEntity pusher, double strength) {
        if (entity.level().isClientSide || !hasShell() || pusher == null || pusher == entity || !Double.isFinite(strength) || strength <= 0) return false;
        var hit = hitTestShove(pusher);
        if (hit.target() != ShellHitGeometry.Target.SHELL) return false;
        float amount = ShellLife.shoveDamage(strength);
        if (!entity.headwear().damageShell(amount, pusher, hit.point(), hit.normal(), null)) return false;
        if (entity.life().hasAccessory()) knocked(pusher, amount, entity.headwear().damage());
        return true;
    }

    /**
     * She inside was NOT hurt, only her shell was struck: startle, wake if asleep, shake the shell and draw in
     * for a length shaped by her boldness, self-control, blow force and shell crack grade.
     */
    public void knocked(LivingEntity attacker, float amount, int grade) {
        if (entity.level().isClientSide || !hasShell() || !entity.isAlive()) return;
        entity.mind().startle();
        if (attacker != null) entity.setLastHurtByMob(attacker);
        entity.life().wakeForStrike(attacker, amount, entity.getMaxHealth());
        var p = entity.life().personality();
        entity.triggerShellShake(ShellLife.shakeTicks(p.boldness(), p.selfControl(), amount));
        int fright = ShellLife.retractTicks(p.boldness(), p.selfControl(), amount, grade);
        entity.setPanicTicks(Math.max(entity.panicTicks(), fright));
        if (available()) tick(entity.panicTicks());
    }
}
