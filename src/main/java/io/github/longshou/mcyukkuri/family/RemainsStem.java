package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.body.RemainsRot;
import io.github.longshou.mcyukkuri.body.RemainsWater;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** An inert view of an attached stalk on a dead mother. The remains stack owns it after death. */
public record RemainsStem(UUID brood, float progress, float variation, YukkuriVariant mother, float growthScale,
                          float entityScale, int absentMask, int types, int[] sizes, int slot, int total) {
    public static final String KEY = "Stems";
    public static final String FOLDED = "StemFolded";
    private static final YukkuriVariant[] VARIANTS = YukkuriVariant.values();

    public static List<RemainsStem> captureAll(YukkuriEntity mother) {
        var stalks = mother.family().stemBroods();
        if (stalks.isEmpty()) return List.of();
        var out = new ArrayList<RemainsStem>(stalks.size());
        int total = stalks.size();
        for (int slot = 0; slot < total; slot++) {
            var brood = stalks.get(slot);
            if (brood.cancelled || brood.complete()) continue;
            int absent = 0, types = 0;
            int[] sizes = new int[brood.children.size()];
            for (int i = 0; i < sizes.length; i++) {
                var child = brood.children.get(i);
                if (child.born || child.eggLost) absent |= 1 << i;
                types |= child.variant.ordinal() << (4 * i);
                sizes[i] = Math.round(10000 * GrowthSize.physicalBirth(brood.kind, child));
            }
            out.add(new RemainsStem(brood.id, brood.progress(), brood.variation, mother.getVariant(),
                    mother.growthScale(), mother.getScale(), absent, types, sizes, slot, total));
        }
        return List.copyOf(out);
    }

    public CompoundTag save() {
        var tag = new CompoundTag();
        tag.putUUID("Brood", brood);
        tag.putFloat("Progress", progress);
        tag.putFloat("Variation", variation);
        tag.putInt("Mother", mother.ordinal());
        tag.putFloat("Scale", growthScale);
        tag.putFloat("EntityScale", entityScale);
        tag.putInt("Absent", absentMask);
        tag.putInt("Types", types);
        tag.putIntArray("Sizes", sizes);
        tag.putInt("Slot", slot);
        tag.putInt("Total", total);
        return tag;
    }

    public static ListTag saveAll(List<RemainsStem> stems) {
        var list = new ListTag();
        for (var stem : stems) list.add(stem.save());
        return list;
    }

    public static RemainsStem visible(CompoundTag remains) {
        var all = visibleAll(remains);
        return all.isEmpty() ? null : all.getFirst();
    }

    public static List<RemainsStem> visibleAll(CompoundTag remains) {
        if (!remains.contains(KEY, Tag.TAG_LIST) || RemainsRot.stage(remains) == RemainsRot.ROTTEN
                || RemainsWater.stage(remains) >= RemainsWater.DISSOLVING) return List.of();
        var out = new ArrayList<RemainsStem>();
        for (Tag raw : remains.getList(KEY, Tag.TAG_COMPOUND)) {
            var tag = (CompoundTag) raw;
            int[] sizes = tag.getIntArray("Sizes");
            int parent = tag.getInt("Mother");
            float p = tag.getFloat("Progress");
            if (!tag.hasUUID("Brood") || sizes.length < 1 || sizes.length > 5 || parent < 0 || parent >= VARIANTS.length
                    || !(p > 0 && p <= 1)) continue;
            int total = Math.clamp(tag.contains("Total") ? tag.getInt("Total") : 1, 1, StalkRules.MAX_STALKS);
            int slot = Math.clamp(tag.getInt("Slot"), 0, total - 1);
            out.add(new RemainsStem(tag.getUUID("Brood"), p, tag.getFloat("Variation"), VARIANTS[parent],
                    tag.getFloat("Scale"), tag.getFloat("EntityScale"), tag.getInt("Absent"), tag.getInt("Types"), sizes, slot, total));
        }
        return List.copyOf(out);
    }

    public FamilyGeometry.Seat seat() { return FamilyGeometry.seat(total, slot); }
    public int count() { return sizes.length; }
    public boolean attached(int index) { return (absentMask & 1 << index) == 0; }
    public YukkuriVariant child(int index) { return VARIANTS[Math.min(VARIANTS.length - 1, (types >> (4 * index)) & 15)]; }
    public float birthScale(int index) { return sizes[index] / 10000f; }

    /** Conservative envelope used only at placement and by frustum culling. */
    public AABB extent(Vec3 at, float yaw) {
        var seat = seat();
        var arc = FamilyGeometry.arc(count(), growthScale, variation, mother, seat);
        double length = 0;
        for (int i = 1; i < arc.size(); i++) length += arc.get(i).distanceTo(arc.get(i - 1));
        var root = arc.getFirst();
        AABB bounds = new AABB(at, at);
        var reach = new ArrayList<>(arc);
        reach.add(root.add(seat.turn(new Vec3(0, -root.y, -length))));
        for (Vec3 point : reach) {
            Vec3 world = FamilyGeometry.toWorld(at, yaw, entityScale, point);
            bounds = bounds.minmax(new AABB(world, world));
        }
        double radius = .04;
        for (int i = 0; i < count(); i++) {
            if (attached(i)) radius = Math.max(radius, FamilyGeometry.fruitScale(progress, count(), i, birthScale(i)));
        }
        double slack = 0;
        for (int i = 0; i < count(); i++) slack = Math.max(slack, FamilyGeometry.pendant(count(), i, growthScale) + FamilyGeometry.hangOffset(count(), i, growthScale, seat).length());
        radius += 2 * slack * entityScale;
        return new AABB(bounds.minX - radius, at.y + .01, bounds.minZ - radius,
                bounds.maxX + radius, bounds.maxY + radius, bounds.maxZ + radius);
    }
}
