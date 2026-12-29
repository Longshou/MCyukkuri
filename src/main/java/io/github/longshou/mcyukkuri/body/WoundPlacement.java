package io.github.longshou.mcyukkuri.body;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.headwear.ShellLife;
import io.github.longshou.mcyukkuri.interaction.HandArmMath;
import io.github.longshou.mcyukkuri.pose.Clips;
import io.github.longshou.mcyukkuri.pose.SqueezeDeform;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Server-authoritative inverse posed-skin picking and physical release coordinates. */
public final class WoundPlacement {
    public static float angle(YukkuriEntity e){return switch(e.contactPose()){case "SUPINE","FIXED","HOOK"->90;case "ROLL"->e.contactTurn();case "RUMP","ASSIST"->-12;default->0;};}
    public static float lift(YukkuriEntity e){
        return angle(e)==0?0:WoundSurface.get(e.subspecies().assetId()).contactLift(angle(e),e.hasVisibleAccessory(),e.visibleHairLoss());
    }
    public static float tableDepth(String asset) {
        var bounds=WoundSurface.get(asset).bounds();
        return -(bounds[1]+bounds[4])/32;
    }
    /** Model units to an entity-relative world vector; keep world translation in double precision. */
    private static float bodyYaw(YukkuriEntity e) {
        return e.yBodyRot;
    }
    public static Matrix4f transform(YukkuriEntity e){float scale=e.getScale()*e.growthScale();var m=new Matrix4f().rotateY((float)Math.toRadians(180-bodyYaw(e))).scale(scale);
        if(angle(e)!=0)m.translate(0,lift(e),e.contactPose().equals("FIXED")?tableDepth(e.assetId()):0).rotateX((float)Math.toRadians(angle(e)));
        boolean open=!e.profile().houseBody()&&e.body()!=null&&e.body().wounds().stream().anyMatch(BodySigns::open);
        float health=e.getMaxHealth()<=0?1:e.getHealth()/e.getMaxHealth();
        m.scale(BodySigns.sagWidth(health,open),BodySigns.sagHeight(health,open),BodySigns.sagWidth(health,open));
        String behavior=e.getBehaviorId();
        float y=1;
        if ((behavior.equals(Behaviors.SLEEP_ENTER) || behavior.equals(Behaviors.SLEEP) || behavior.equals(Behaviors.WAKE))
                && !WoundSurface.get(e.subspecies().assetId()).hasClip("sleep")) {
            float t=Math.max(0,e.level().getGameTime()-e.getBehaviorStartTick());
            y = switch (behavior) {
                case Behaviors.SLEEP_ENTER -> 1-Math.min(1,t/20)*.04f;
                case Behaviors.SLEEP -> .96f;
                default -> .96f+Math.min(1,t/20)*.04f;
            };
        }
        return m.scale(1,y,1).scale(1f/16);
    }
    private static Clips.Frame poseFrame(YukkuriEntity e) {
        boolean operated=!e.contactPose().equals("NONE")&&!e.contactPose().equals("SLIDE");
        if(operated)return new Clips.Frame("idle",0);
        return e.bodyFrame(Math.max(0,(e.level().getGameTime()-e.getAnimationStartTick())/20f));
    }
    public static Matrix4f[] pose(YukkuriEntity e){
        return WoundSurface.get(e.subspecies().assetId()).pose(poseFrame(e));
    }
    public static Matrix4f posedRoot(YukkuriEntity e) {
        return WoundSurface.get(e.assetId()).rootAt(poseFrame(e));
    }
    /** The first posed skin hit between a world contact point and a point inside this body. */
    public static Vec3 skinBetween(YukkuriEntity e, Vec3 from, Vec3 toward) {
        var toWorld = transform(e);
        var toModel = new Matrix4f(toWorld).invert();
        var origin = toModel.transformPosition(from.subtract(e.position()).toVector3f());
        var direction = toModel.transformPosition(toward.subtract(e.position()).toVector3f()).sub(origin);
        float length = direction.length();
        if (length == 0) return null;
        direction.div(length);
        var hit = WoundSurface.get(e.assetId()).ray(origin, direction, pose(e), e.body().wounds(), e.livePregnancyProgress());
        return hit == null || hit.distance() > length ? null : from.lerp(toward, hit.distance() / length);
    }
    public static WoundSurface.Hit hit(YukkuriEntity e,DamageSource source){return hit(e,source,true);}
    /** Lowest posed tissue touching the supporting floor, including the body's actual rolling angle. */
    public static WoundSurface.Hit groundContact(YukkuriEntity e) {
        if(!e.onGround())return null;
        var mesh=WoundSurface.get(e.subspecies().assetId());var world=pose(e);var transform=transform(e);var wounds=e.body().wounds();
        int lowest=-1;float height=Float.POSITIVE_INFINITY,pregnancy=e.livePregnancyProgress();
        var unroot=mesh.unroot(world,pregnancy);
        for(int i=0;i<mesh.skinCount;i+=3){
            var a=mesh.posed(i,world,wounds);var b=mesh.posed(i+1,world,wounds);var c=mesh.posed(i+2,world,wounds);
            mesh.swell(a,mesh.rest(i),world,unroot,pregnancy,0,null);mesh.swell(b,mesh.rest(i+1),world,unroot,pregnancy,0,null);mesh.swell(c,mesh.rest(i+2),world,unroot,pregnancy,0,null);
            var center=a.add(b).add(c).div(3);
            transform.transformPosition(center);
            if(center.y<height){height=center.y;lowest=i;}
        }
        return lowest<0?null:new WoundSurface.Hit(lowest,1f/3,1f/3,0);
    }
    /** A collision callback without a source entity can still supply the actual contacting block's direction. */
    public static WoundSurface.Hit contact(YukkuriEntity e,Vec3 contact) {
        var center=e.getBoundingBox().getCenter();var outward=contact.subtract(center);
        if(outward.lengthSqr()<1e-8)outward=e.getDeltaMovement().scale(-1);
        if(outward.lengthSqr()<1e-8)return null;
        outward=outward.normalize();
        var inverse=transform(e).invert();var origin=inverse.transformPosition(center.add(outward.scale(3)).subtract(e.position()).toVector3f());
        var direction=inverse.transformDirection(outward.scale(-1).toVector3f()).normalize();
        return WoundSurface.get(e.subspecies().assetId()).ray(origin,direction,pose(e),e.body().wounds(),e.livePregnancyProgress());
    }
    /**
     * Resolves the rest-skin sites where the player's actual hand pose presses this body, using the same rays as
     * {@link HandArmMath#squeezeContactRays}. Returns up to two valid skin sites (thumb + finger for GRIP, right + left palm for CLAMP).
     */
    public static List<BodyWound.Site> handContactSites(YukkuriEntity e, boolean leftMain, float pitchRad) {
        var mesh = WoundSurface.get(e.subspecies().assetId());
        var b = mesh.bounds();
        float halfW = (b[3] - b[0]) * 0.5f;
        float halfH = (b[4] - b[1]) * 0.5f;
        float halfD = Math.max(Math.abs(b[2]), Math.abs(b[5]));
        var mode = SqueezeDeform.modeFor(e.growthScale() * e.getScale());
        var rays = HandArmMath.squeezeContactRays(mode, halfW, halfH, halfD, leftMain, pitchRad);
        var out = new ArrayList<BodyWound.Site>(rays.size());
        for (var r : rays) {
            var origin = new Vector3f(r.origin().x(), r.origin().y(), r.origin().z());
            var dir = new Vector3f(r.target().x(), r.target().y(), r.target().z()).sub(origin);
            if (dir.lengthSquared() < 1e-6f) continue;
            dir.normalize();
            var hit = mesh.ray(origin, dir, null, List.of());
            if (hit != null && mesh.valid(new BodyWound.Site(hit.triangle(), hit.u(), hit.v())))
                out.add(new BodyWound.Site(hit.triangle(), hit.u(), hit.v()));
        }
        return out;
    }
    /** The actual source ray in posed model space, without centre-aim correction. */
    public record SourceRay(Vector3f origin,Vector3f direction,Matrix4f[] pose){}
    public static SourceRay sourceRay(YukkuriEntity e,DamageSource source){var inverse=transform(e).invert();
        var direct=source.getDirectEntity();
        var srcPos=source.getSourcePosition();
        Vec3 origin,direction;
        switch(ShellLife.pickRayOrigin(direct instanceof Projectile,source.is(DamageTypeTags.IS_EXPLOSION),srcPos!=null,source.getEntity() instanceof LivingEntity)){
            case PROJECTILE -> {direction=direct.getDeltaMovement().normalize();origin=direct.position().subtract(direction.scale(2));}
            case SOURCE_POSITION -> {origin=srcPos;direction=e.getBoundingBox().getCenter().subtract(origin).normalize();}
            case ATTACKER_EYE -> {var attacker=(LivingEntity)source.getEntity();origin=attacker.getEyePosition();direction=attacker.getLookAngle();}
            default -> {origin=srcPos!=null?srcPos:e.position().add(0,source.is(DamageTypeTags.IS_FALL)?-2:2,0);direction=e.getBoundingBox().getCenter().subtract(origin).normalize();}
        }
        var o=inverse.transformPosition(origin.subtract(e.position()).toVector3f());var d=inverse.transformDirection(direction.toVector3f()).normalize();
        return new SourceRay(o,d,pose(e));
    }
    /** Centre-aim fallback may place a broad-box wound, but must never manufacture a precise core hit. */
    public static WoundSurface.Hit hit(YukkuriEntity e,DamageSource source,boolean fallback){var mesh=WoundSurface.get(e.subspecies().assetId());
        var ray=sourceRay(e,source);var o=ray.origin();var d=ray.direction();var world=ray.pose();var hit=mesh.ray(o,d,world,e.body().wounds(),e.livePregnancyProgress());
        // Vanilla can accept broad-box hits outside the visible skin (e.g. a mob's melee aim).
        if(hit==null&&fallback){var center=transform(e).invert().transformPosition(e.getBoundingBox().getCenter().subtract(e.position()).toVector3f());hit=mesh.ray(o,center.sub(o).normalize(),world,e.body().wounds(),e.livePregnancyProgress());}
        return hit;
    }
    public static Vec3 outlet(YukkuriEntity e,BodyWound wound){var mesh=WoundSurface.get(e.subspecies().assetId());var p=mesh.pointDisplay(wound,
            pose(e),e.body().wounds());transform(e).transformPosition(p);return e.position().add(new Vec3(p));}
    public static Vec3 shearContact(YukkuriEntity e,int cut){
        var mesh=WoundSurface.get(e.assetId());
        var point=mesh.headContact(cut,e.body().hairLoss(),cut==0);
        transform(e).transformPosition(point);
        return e.position().add(new Vec3(point));
    }
    public static Vec3 outward(YukkuriEntity e, BodyWound wound) {
        var mesh = WoundSurface.get(e.subspecies().assetId());
        var pose = pose(e);
        var wounds = e.body().wounds();
        int triangle = mesh.displaySite(wound).triangle();
        var a = mesh.posedDisplay(triangle, pose, wounds);
        var b = mesh.posedDisplay(triangle + 1, pose, wounds);
        var c = mesh.posedDisplay(triangle + 2, pose, wounds);
        var normal = b.sub(a).cross(c.sub(a));
        return new Vec3(transform(e).normal().transformDirection(normal).normalize());
    }
    private WoundPlacement(){}
}
