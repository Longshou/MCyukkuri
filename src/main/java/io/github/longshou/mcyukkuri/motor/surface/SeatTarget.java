package io.github.longshou.mcyukkuri.motor.surface;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.perception.CompanionMemory;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.motor.geom.TakeoffLip;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.util.Mth;

/** A transient destination on a moving host, never a reservation or another rider table. */
public record SeatTarget(SurfaceHost host, Vec3 local, Kind kind) {
    public enum Kind { CABIN, HEAD, BRIM }
    public SeatTarget(SurfaceHost host, Vec3 local) { this(host, local, host.insideFloor(local) ? Kind.CABIN : Kind.BRIM); }
    public Vec3 world() { return kind == Kind.HEAD ? ParentCarry.headWorld(host.placeCarrier(), local, 1) : host.frame().toWorld(local); }
    public boolean available(YukkuriEntity body) { return host.steady() && unavailable(body) == null; }
    /** As {@link #available(YukkuriEntity)} for a body that arrives turned to {@code yaw} (degrees, relative to the host). */
    public boolean available(YukkuriEntity body, float yaw) { return host.steady() && unavailable(body, yaw) == null; }
    /** The first actual failed check, shared by the boolean query and a running action's refusal. */
    public String unavailable(YukkuriEntity body) { return unavailable(body, Floor.yaw(host, body)); }
    /** The same with the body's footprint turned to {@code yaw} (relative to the host). */
    public String unavailable(YukkuriEntity body, float yaw) {
        if (host.entity().isRemoved()) return "host_removed";
        if (host.capsized()) return "host_capsized";
        if (!host.bears(body)) return "not_borne";
        if (kind == Kind.HEAD) {
            if (host.placeCarrier() == null || !ParentCarry.headRoom(host.placeCarrier(), body, local)) return "head_room";
        } else {
            if (host.support(local, body).isEmpty()) return "no_support";
            if (!host.room(body, local, local.y + body.getBbHeight() / host.frame().unit(), yaw)) return "room";
        }
        // A stand beside a bank may sit a hair into the block it rises out of, and the body's first rise leaves it at once (the
        // hop's lip); only a deeper intrusion is an obstruction.
        var at = world();
        var box = body.getDimensions(body.getPose()).makeBoundingBox(at);
        double lift = TakeoffLip.lift(l -> body.level().noCollision(body, box.move(0, l, 0)));
        if (lift < 0) return "world";
        // A tiny young whose eye sits below the lifted lip must still keep vanilla's isInWall eye box clear of blocks.
        if (lift >= body.getEyeHeight() && !body.level().noCollision(body,
                AABB.ofSize(at.add(0, body.getEyeHeight(), 0), body.getBbWidth() * .8F, 1.0E-6, body.getBbWidth() * .8F)))
            return "world";
        return null;
    }
    /** Attach only after movement has visibly reached the live destination. */
    public boolean land(YukkuriEntity body, String cause) {
        if (!available(body) || body.position().distanceTo(world()) > .05) return false;
        if (kind == Kind.HEAD) {
            var carrier = host.placeCarrier();
            ParentCarry.seatedHead(carrier, body, local);
            if (body.getVehicle() != carrier && !Motor.mount(body, carrier, cause)) {
                ParentCarry.released(carrier, body, cause);
                return false;
            }
            Motor.velocity(body, Vec3.ZERO, cause);
            CompanionMemory.changedCompany(body, false);
            return true;
        }
        if (body.getVehicle() != host.entity() && !Motor.mount(body, host.entity(), cause)) return false;
        Motor.spot(host, body, local, Mth.wrapDegrees(body.getYRot() - host.entity().getYRot()), cause);
        Motor.velocity(body, Vec3.ZERO, cause);
        return true;
    }
}
