package io.github.longshou.mcyukkuri.interaction;

import io.github.longshou.mcyukkuri.body.WoundPlacement;
import io.github.longshou.mcyukkuri.body.WoundSurface;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.family.FamilyGeometry;
import io.github.longshou.mcyukkuri.family.FertilityRules;
import io.github.longshou.mcyukkuri.family.SterilizationSite;
import io.github.longshou.mcyukkuri.family.SterilizationSite.Site;
import io.github.longshou.mcyukkuri.pose.Belly;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Shared client+server crosshair pick against the target's forehead stalk root and navel birth opening. */
public final class SterilizationTarget {
    private SterilizationTarget() {}

    public static FertilityRules.Way wayOf(FamilyData.BirthKind kind) {
        if (kind == null) return null;
        return switch (kind) {
            case STEM -> FertilityRules.Way.STEM;
            case LIVE -> FertilityRules.Way.LIVE;
            case EGG -> FertilityRules.Way.EGG;
        };
    }

    public static FertilityRules.Way wayOf(YukkuriEntity target) {
        return wayOf(target.profile().birth());
    }

    /** Which anatomical sterilization site the player's crosshair meets on {@code target}. */
    public static Site pick(Player player, YukkuriEntity target) {
        if (player == null || target == null) return Site.NONE;
        return pick(player.getEyePosition(), player.getViewVector(1f), target);
    }

    public static Site pick(Vec3 eye, Vec3 look, YukkuriEntity target) {
        if (eye == null || look == null || look.lengthSqr() < 1e-8) return Site.NONE;
        var assetId = target.assetId();
        var mesh = WoundSurface.get(assetId);
        var bounds = mesh.bounds();
        var toWorld = WoundPlacement.transform(target);
        var inv = new Matrix4f(toWorld).invert();
        var origin = inv.transformPosition(eye.subtract(target.position()).toVector3f());
        var direction = inv.transformDirection(look.toVector3f()).normalize();
        float pregnancy = target.livePregnancyProgress();
        var pose = WoundPlacement.pose(target);
        var wounds = target.level().isClientSide ? target.visibleWounds() : target.body().wounds();
        var hit = mesh.ray(origin, direction, pose, wounds, pregnancy);
        var rootMat = WoundPlacement.posedRoot(target);
        var stalkRoot = modelPoint(target, Site.STALK, pregnancy, rootMat);
        var birthOpening = modelPoint(target, Site.BELLY, pregnancy, rootMat);
        boolean hasStalk = FertilityRules.hasStalkWay(wayOf(target));
        if (hit != null) {
            var point = new Vector3f(origin).fma(hit.distance(), direction);
            return SterilizationSite.classifyHit(point, stalkRoot, birthOpening, hasStalk, bounds[2], bounds[5]);
        }
        return SterilizationSite.classifyRay(origin, direction, stalkRoot, birthOpening, hasStalk, bounds[2], bounds[5],
                bounds[4] - bounds[1]);
    }

    /** World position of the forehead stalk root or navel birth opening on {@code target}'s current pose. */
    public static Vec3 worldPoint(YukkuriEntity target, Site site) {
        var point = modelPoint(target, site, target.livePregnancyProgress(), WoundPlacement.posedRoot(target));
        WoundPlacement.transform(target).transformPosition(point);
        return target.position().add(point.x, point.y, point.z);
    }

    private static Vector3f modelPoint(YukkuriEntity target, Site site, float pregnancy, Matrix4f rootMat) {
        var belly = Belly.of(target.assetId());
        Vector3f point;
        if (site == Site.STALK) {
            var root = FamilyGeometry.root(target.getVariant());
            point = new Vector3f((float) root.x * 16f, (float) root.y * 16f, (float) root.z * 16f);
            if (pregnancy > 0.001f) belly.swell(point, pregnancy, 0f, Belly.Layer.WORN);
        } else {
            point = belly.opening(pregnancy, 0f);
        }
        return rootMat.transformPosition(point);
    }
}
