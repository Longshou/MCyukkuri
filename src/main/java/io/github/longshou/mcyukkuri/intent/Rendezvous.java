package io.github.longshou.mcyukkuri.intent;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.motor.action.Await;
import java.util.function.BooleanSupplier;
import net.minecraft.world.phys.Vec3;

/** The meeting of two bodies on one deadline: each gets a {@link GoTo} to its stand and yaw, around the other, and waits; satisfied when both stand turned and see each other. */
public final class Rendezvous {
    /** Where the two bodies stand and which way each faces. */
    public record Site(Vec3 a, float yawA, Vec3 b, float yawB) {}

    private final YukkuriEntity a;
    private final YukkuriEntity b;
    private final Site site;
    private final long deadline;

    public Rendezvous(YukkuriEntity a, YukkuriEntity b, Site site, long deadline) {
        this.a = a;
        this.b = b;
        this.site = site;
        this.deadline = deadline;
    }

    public Site site() { return site; }

    public Intent forA() { return side(a, b, site.a(), site.yawA()); }

    public Intent forB() { return side(b, a, site.b(), site.yawB()); }

    public boolean satisfied() {
        return GoTo.at(a, site.a(), site.yawA()) && GoTo.at(b, site.b(), site.yawB()) && a.hasLineOfSight(b) && b.hasLineOfSight(a);
    }

    /** One participant joins a ring around a centre which need not turn or move for it. */
    public static Intent attend(YukkuriEntity self, YukkuriEntity centre, Vec3 stand, long deadline) {
        return new GoTo("attend", self, stand, deadline).around(centre).speed(.9)
                .facing(io.github.longshou.mcyukkuri.life.SurfaceApproach.yaw(stand, centre.position()));
    }

    /** One participant walks to a contact stand pressed against {@code partner}'s body (keeping only its core off the route). */
    public static Intent contact(String id, YukkuriEntity self, YukkuriEntity partner, Vec3 stand, double speed, long deadline,
                                 BooleanSupplier until) {
        return new GoTo(id, self, stand, deadline).against(partner).speed(speed).until(until);
    }

    private Intent side(YukkuriEntity self, YukkuriEntity other, Vec3 stand, float yaw) {
        return new GoTo("rendezvous", self, stand, deadline).around(other).facing(yaw).until(this::satisfied)
                .then(() -> new Await(() -> satisfied() || !GoTo.at(self, stand, yaw), (int) Math.max(1, deadline - self.level().getGameTime()), ""));
    }
}
